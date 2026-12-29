package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/* Putting carried items into containers, areas and dumping zones, shared by the bots. */
public class Storing {
    public static final String[] DEFCONTAINERS = {"chest", "crate", "cupboard", "coffer", "box", "basket", "cabinet"};

    public static final String[] DEFKEEP = {"waterskin", "waterflask", "kuksa", "bucket"};

    public static String[] split(String s) {
	if(s.isEmpty())
	    return(new String[0]);
	return(s.split(","));
    }

    public static Predicate<WItem> filter(String[] items, String[] keep) {
	return(w -> {
		String nm = BotContext.itemname(w);
		if(nm == null)
		    return(false);
		for(String k : keep) {
		    if(nm.contains(k))
			return(false);
		}
		if(items.length == 0)
		    return(true);
		for(String i : items) {
		    if(nm.contains(i))
			return(true);
		}
		return(false);
	    });
    }

    /* Moves matching main-inventory items into containers in the zone. Returns how many are left. */
    public static int deposit(BotContext ctx, String zone, Predicate<WItem> what, String[] conts) {
	return(deposit(ctx, ctx.zone(zone), what, conts, null));
    }

    /*
     * Moves matching main-inventory items into containers inside tile area
     * a (where the player already is), in the given order if any (e.g.
     * lowest quality first). Returns how many are left.
     */
    public static int deposit(BotContext ctx, Area a, Predicate<WItem> what, String[] conts, Comparator<WItem> order) {
	return(deposit(ctx, a, what, conts, order, true));
    }

    /* combine: loose items and part stacks in each container opened are combined (StackUp). */
    public static int deposit(BotContext ctx, Area a, Predicate<WItem> what, String[] conts, Comparator<WItem> order, boolean combine) {
    	try(Timing.Span t = Timing.begin("storing in containers")) {
    	    return(deposit0(ctx, a, what, conts, order, combine));
    	}
    }

    private static int deposit0(BotContext ctx, Area a, Predicate<WItem> what, String[] conts, Comparator<WItem> order, boolean combine) {
	Set<Long> full = new HashSet<>();
	while(true) {
	    ctx.check();
	    List<WItem> todo = new ArrayList<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(what.test(w))
		    todo.add(w);
	    }
	    if(todo.isEmpty())
		return(0);
	    if(order != null)
		todo.sort(order);
	    /* Containers that look full from outside (calibrated, see FullLooks)
	     * are skipped without opening; after a game update, run calibrate. */
	    if(full.isEmpty()) {
		int lf = ctx.gobs(BotContext.inarea(a).and(BotContext.named(conts)).and(FullLooks::looksfull)).size();
		if(lf > 0)
		    ctx.note("Skipping %d container(s) that look full without opening them", lf);
	    }
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(conts)).and(g -> !full.contains(g.id) && !FullLooks.looksfull(g)).and(ctx::usable));
	    Gob c = ctx.nearest(cands);
	    if(c == null)
		return(todo.size());
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x)) {
		full.add(c.id); /* Unreachable: skip it this run. */
		continue;
	    }
	    /* Its look before we touch it, to learn what full and not-full look like. */
	    String rn = BotContext.resname(c);
	    long mk = BotContext.marker(c);
	    ctx.note("Opening the container at %s (%d item(s) to store, marker %d)", c.rc, todo.size(), mk);
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		full.add(c.id);
		ctx.log("The container at %s didn't open; trying the next one", c.rc);
		continue;
	    }
	    /*
	     * Items arrive one by one after the window opens. Wait until the count
	     * stops changing.
	     */
	    waitloaded(ctx, inv);
	    /* Completely empty: its look is the "empty" one (needed, with a
	     * full one, for this kind to count as calibrated). */
	    boolean wasempty = ctx.items(inv).isEmpty();
	    if(wasempty)
		FullLooks.learnempty(rn, mk);
	    /* Full until its loose items were combined: the look from before is a full one. */
	    boolean wasfull = !wasempty && (ctx.freeslots(inv) == 0);
	    if(combine && !wasempty && (StackUp.run(ctx, inv) > 0) && wasfull)
		FullLooks.learnfull(rn, mk);
	    /* Loaded: no free squares means full, no need to try an item. */
	    if(ctx.freeslots(inv) == 0) {
		full.add(c.id);
		FullLooks.learnfull(rn, mk);
		FullLooks.sawfull(c);
		ctx.log("The container at %s has no free squares; trying the next one", c.rc);
		ctx.closewait(inv);
		continue;
	    }
	    /*
	     * Free squares may not fit the items' shapes. If nothing fits, the
	     * container is full for this job only.
	     */
	    WItem first = null;
	    for(WItem w : todo) {
		if(ctx.fitcount(inv, BotContext.itemsize(w)) > 0) {
		    first = w;
		    break;
		}
	    }
	    if(first == null) {
		full.add(c.id);
		if(!wasempty && !wasfull)
		    FullLooks.learnpart(rn, mk);
		ctx.log("The container at %s has %d free square(s), but none of our items fits there; trying the next one", c.rc, ctx.freeslots(inv));
		ctx.closewait(inv);
		continue;
	    }
	    /* One item first: if it doesn't leave the inventory quickly, the
	     * container is full (whatever our count of its free squares says),
	     * so don't spend seconds trying every item. */
	    int have = todo.size();
	    ctx.transfer(first);
	    if(!ctx.waitfor(() -> Inv.items(ctx, what) < have, 2500)) {
		/* Not "completely full" (it had free squares), so its look
		 * isn't recorded as full; just skip it this run. */
		full.add(c.id);
		ctx.log("The container at %s took nothing; trying the next one", c.rc);
		ctx.closewait(inv);
		continue;
	    }
	    if(!wasempty && !wasfull)
		FullLooks.learnpart(rn, mk);
	    FullLooks.sawroom(c);
	    if(order == null) {
		/* Bulk: Shift+Ctrl-click one item per kind, which moves all of
		 * that kind at once (one item at a time took ~14 s for 42). Only
		 * for kinds whose every copy is to be stored, so it can't carry
		 * along copies the job leaves out (e.g. below a dump cut-off). */
		Set<String> done = new HashSet<>();
		for(WItem w : todo) {
		    if(w == first)
			continue;
		    String nm = BotContext.itemname(w);
		    if((nm == null) || done.contains(nm))
			continue;
		    if(ctx.freeslots(inv) == 0)
			break;
		    if(ctx.fitcount(inv, BotContext.itemsize(w)) == 0)
			continue;
		    done.add(nm);
		    boolean allofit = true;
		    for(WItem o : ctx.items(ctx.maininv())) {
			if(ItemKind.sameitem(nm, BotContext.itemname(o)) && !what.test(o)) {
			    allofit = false;
			    break;
			}
		    }
		    if(allofit) {
			/* Again while it keeps taking some and has free squares:
			 * one Shift+Ctrl click sometimes stops short. */
			for(int tries = 0; tries < 3; tries++) {
			    int b = Inv.items(ctx, what);
			    WItem one = null;
			    for(WItem o : ctx.items(ctx.maininv())) {
				if(nm.equals(BotContext.itemname(o)) && what.test(o)) {
				    one = o;
				    break;
				}
			    }
			    if((one == null) || (ctx.fitcount(inv, BotContext.itemsize(one)) == 0))
				break;
			    ctx.transferall(one);
			    settle(ctx, what);
			    if(Inv.items(ctx, what) >= b)
				break;
			}
		    } else {
			for(WItem o : ctx.items(ctx.maininv())) {
			    if(nm.equals(BotContext.itemname(o)) && what.test(o)) {
				if(ctx.fitcount(inv, BotContext.itemsize(o)) == 0)
				    break;
				ctx.transfer(o);
				ctx.sleep(120);
			    }
			}
		    }
		}
	    } else {
		for(WItem w : todo) {
		    if(w == first)
			continue;
		    if(ctx.freeslots(inv) == 0)
			break;
		    /* Too big for what's left: skip it, smaller ones may still go. */
		    if(ctx.fitcount(inv, BotContext.itemsize(w)) == 0)
			continue;
		    ctx.transfer(w);
		    ctx.sleep(120);
		}
	    }
	    ctx.sleep(400);
	    int left = Inv.items(ctx, what);
	    /* What went in is combined with what was there; with squares freed, the rest gets another try here. */
	    if(combine && (StackUp.run(ctx, inv) > 0) && (left > 0) && (left < todo.size())) {
		ctx.closewait(inv);
		continue;
	    }
	    boolean nofree = (ctx.freeslots(inv) == 0);
	    /*
	     * Everything was tried, so what is left doesn't fit: skip this container
	     * for the rest of the run.
	     */
	    if(nofree || (left > 0)) {
		full.add(c.id);
		if(left >= todo.size())
		    ctx.log("The container at %s took nothing; trying the next one", c.rc);
		else if(left > 0)
		    ctx.note("The container at %s is full now; trying the next one", c.rc);
	    }
	    ctx.closewait(inv);
	    /* Filled to the last square: remember how it looks now (its look
	     * changes as it fills), so the next run skips it without opening. */
	    if(nofree) {
		FullLooks.learnfull(rn, BotContext.marker(c));
		FullLooks.sawfull(c);
	    }
	}
    }

    /* Waits until an opened container's contents stop arriving (at most 3 s). */
    public static void waitloaded(BotContext ctx, Inventory inv) {
	ctx.sleep(300);
	int last = ctx.items(inv).size();
	long still = System.currentTimeMillis(), end = still + 3000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = ctx.items(inv).size();
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= ((n == 0) ? 1200 : 400)) {
		/* Nothing shown yet: wait longer before calling it empty, the
		 * contents can arrive late (a full cabinet once read as empty). */
		break;
	    }
	}
    }

    /* Waits until items stop leaving the inventory (at most 5 s). */
    public static void settle(BotContext ctx, Predicate<WItem> what) {
	int last = Inv.items(ctx, what);
	long still = System.currentTimeMillis(), end = still + 5000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(150);
	    int n = Inv.items(ctx, what);
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 600) {
		break;
	    }
	}
    }

    /*
     * Drops the junk items on the ground inside dumping zone z: walk onto
     * the zone's middle tile, then drop them at the feet.
     */
    public static void dump(BotContext ctx, Areas.Area z, Predicate<WItem> junk) {
    	try(Timing.Span t = Timing.begin("dumping")) {
    	    dump0(ctx, z, junk);
    	}
    }

    private static void dump0(BotContext ctx, Areas.Area z, Predicate<WItem> junk) {
	Tally.leave(ctx);
	Area tiles;
	try {
	    tiles = ctx.arrive(z);
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    ctx.log("Can't reach dumping zone %s: %s", z.name, e.getMessage());
	    return;
	}
	/* The zone's middle tile (owner), else the free tile nearest it. */
	Coord2d mid = BotContext.tilecenter(tiles.ul.add(tiles.sz().div(2)));
	List<Coord2d> spots = new ArrayList<>();
	for(int y = tiles.ul.y; y < tiles.br.y; y++) {
	    for(int x = tiles.ul.x; x < tiles.br.x; x++) {
		if(tiles.contains(Coord.of(x, y)))
		    spots.add(BotContext.tilecenter(Coord.of(x, y)));
	    }
	}
	spots.sort(Comparator.comparingDouble(c -> c.dist(mid)));
	boolean in = false;
	for(int i = 0; (i < spots.size()) && (i < 5); i++) {
	    if(ctx.walk(spots.get(i), MCache.tilesz.x * 0.4)) {
		in = true;
		break;
	    }
	}
	if(!in) {
	    ctx.log("Can't get into dumping zone %s", z.name);
	    return;
	}
	Coord2d me = ctx.mypos();
	if((me == null) || !tiles.contains(BotContext.tileof(me))) {
	    ctx.log("Not inside dumping zone %s; not dropping anything", z.name);
	    return;
	}
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(junk.test(w)) {
		n += Math.max(1, BotContext.units(w));	/* items, not squares (stacks) */
		Tally.add(Tally.DUMP, w);
		ctx.drop(w);
		ctx.sleep(120);
	    }
	}
	ctx.waitfor(() -> !any(ctx, junk), 5000);
	ctx.log("Dropped %d item%s in dumping zone %s", n, (n == 1) ? "" : "s", z.name);
    }

    /*
     * Stores matching items in Storage area a using only its storage kind.
     * Barrels are skipped in quality mode.
     */
    public static void storein(BotContext ctx, Areas.Area a, Area tiles, Predicate<WItem> what, String kind, boolean quality, Comparator<WItem> order) {
	int other = 0;
	if(Areas.KBARRELS.equals(kind)) {
	    if(quality)
		ctx.log("%s is a barrel Storage area; quality storing never uses barrels", a.name);
	    else if(!Barrels.inarea(ctx, tiles).isEmpty())
		Barrels.put(ctx, tiles, what);
	    other = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS))).size() +
		ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))).size();
	} else if(Areas.KPILES.equals(kind)) {
	    new Stockpiles(ctx, tiles, quality).open(a).store(what);
	    other = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS))).size() + Barrels.inarea(ctx, tiles).size();
	} else {
	    Storing.deposit(ctx, tiles, what, Storing.DEFCONTAINERS, order);
	    other = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))).size();
	}
	if(other > 0)
	    kindalert(a, kind, other);
    }

    public static final Set<Integer> kindwarned = new HashSet<>();

    /* Alerts once per area when a Storage area holds another kind of storage. */
    public static void kindalert(Areas.Area a, String kind, int n) {
	synchronized(kindwarned) {
	    if(!kindwarned.add(a.id))
		return;
	}
	Notify.alert("storagekind-" + a.id, "%s is a %s Storage area but has %d other storage object(s) in it; bots only use its %s", a.name, kind, n, kind);
    }

    public static Areas.Area nearest(BotContext ctx, Set<Integer> ids) {
	Areas.Area best = null;
	double bd = Double.MAX_VALUE;
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	for(int id : ids) {
	    Areas.Area a = ctx.areas.get(id);
	    double d = (here == null) ? 0 : ctx.lc.dist(here, a.center());
	    if((best == null) || (d < bd)) {
		best = a;
		bd = d;
	    }
	}
	return(best);
    }

    public static boolean any(BotContext ctx, Predicate<WItem> what) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w))
		return(true);
	}
	return(false);
    }

    /*
     * Carried items matching want go to Storage areas (when tostorage), then
     * swill, then the Dumping zone. Stops if a Swill-list item can't be
     * poured or there is no Dumping zone.
     */
    public static void away(BotContext ctx, Predicate<WItem> want, boolean tostorage) {
	/* A Swill field's surplus skips the Storage areas, except the mill's queues: grain is ground before it is swilled. */
	boolean feedonly = tostorage && FieldLinks.toswill();
	if(tostorage) {
	    Set<String> names = new LinkedHashSet<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(want.test(w) && (BotContext.itemname(w) != null))
		    names.add(BotContext.itemname(w));
	    }
	    for(String nm : names) {
		for(Areas.Area s : ctx.areas.storageareas(ctx.lc, nm, -1)) {
		    ctx.check();
		    /* Quality seeds are never ground: they pass the mill's queues by. */
		    if(Mill.quality() && Mill.feed(s))
			continue;
		    if(feedonly && !Mill.feed(s))
			continue;
		    Predicate<WItem> here = w -> want.test(w) && nm.equals(BotContext.itemname(w)) && s.putsq(nm, BotContext.q(w));
		    int n0 = Inv.units(ctx, here);
		    if(n0 == 0)
			continue;
		    Area tiles;
		    try {
			tiles = ctx.arrive(s);
		    } catch(RuntimeException e) {
			if(e instanceof BotContext.Stopped)
			    throw(e);
			ctx.log("can't reach %s: %s", s.name, e.getMessage());
			continue;
		    }
		    Storing.storein(ctx, s, tiles, here, Areas.storagekind(s), false, null);
		    int n1 = Inv.units(ctx, here);
		    ctx.log("%d %s into %s%s", n0 - n1, Inv.shortname(nm), s.name, (n1 > 0) ? " (no room for the rest)" : "");
		}
	    }
	}
	SwillList sl = SwillList.get();
	Predicate<WItem> listed = w -> want.test(w) && sl.listed(BotContext.itemname(w));
	if(Inv.units(ctx, listed) > 0) {
	    try {
		Surplus.send(ctx, want);
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		ctx.log("swill: %s", e.getMessage());
	    }
	    /* Still carried and on the Swill list: it couldn't be poured. */
	    Predicate<WItem> stuck = w -> listed.test(w) && Swill.swills(ctx.areas, BotContext.itemname(w), BotContext.q(w));
	    if(Inv.units(ctx, stuck) > 0)
		throw(new IllegalStateException(Inv.units(ctx, stuck) + " item(s) on the Swill list couldn't be poured (swill full or missing?); stopping rather than dump them"));
	}
	/* What is on the Dump list is dumped (also
	 * copies below a Dump list cut-off); the rest goes to the Overflow
	 * areas' containers ("unhoused items"), nearest first, and is dumped
	 * too when those are full (overflowfull). */
	DumpList dl = DumpList.get();
	Predicate<WItem> todump = w -> want.test(w) && (dl.dumps(BotContext.itemname(w)) || dl.dumpslow(BotContext.itemname(w), BotContext.q(w)));
	if(Inv.units(ctx, todump) > 0) {
	    Set<Integer> dz = new LinkedHashSet<>();
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("dump", null))
		    dz.add(z.id);
	    }
	    if(dz.isEmpty())
		throw(new IllegalStateException("No Dumping zone for " + Inv.units(ctx, todump) + " Dump-list item(s); they stay in the inventory"));
	    Storing.dump(ctx, Storing.nearest(ctx, dz), todump);
	}
	if(Inv.units(ctx, want) > 0) {
	    Set<Integer> ovl = new LinkedHashSet<>();
	    for(Areas.Area o : ctx.areas.all()) {
		if(o.has("overflow", null))
		    ovl.add(o.id);
	    }
	    boolean full = false;
	    while(!ovl.isEmpty() && (Inv.units(ctx, want) > 0)) {
		ctx.check();
		Areas.Area o = Storing.nearest(ctx, ovl);
		ovl.remove(o.id);
		Area tiles;
		try {
		    tiles = ctx.arrive(o);
		} catch(RuntimeException e) {
		    if(e instanceof BotContext.Stopped)
			throw(e);
		    ctx.log("can't reach the Overflow area %s: %s", o.name, e.getMessage());
		    continue;
		}
		int n0 = Inv.units(ctx, want);
		Storing.deposit(ctx, tiles, want, Storing.DEFCONTAINERS, null);
		ctx.log("%d item(s) into the Overflow area %s%s", n0 - Inv.units(ctx, want), o.name, (Inv.units(ctx, want) > 0) ? " (full)" : "");
		full |= Inv.units(ctx, want) > 0;
	    }
	    if(full)
		Storing.overflowfull(ctx, want);
	    if(Inv.units(ctx, want) > 0) {
		Set<String> left = new TreeSet<>();
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(want.test(w))
			left.add(Inv.shortname(BotContext.itemname(w)));
		}
		throw(new IllegalStateException("Nowhere for " + Inv.units(ctx, want) + " item(s) (" + String.join(", ", left) + "): no Storage area, not on the Swill or Dump list, no Overflow area with room, and nothing dumped them (no Dumping zone in reach, or tools); they stay in the inventory"));
	    }
	}
    }

    /* Tools and gear (every kind the tool library has seen in the hands, and sacks) are never dumped for want of room. */
    public static boolean nodump(String res) {
	return((res == null) || (ToolLib.byres(res) != null) || Tools.issack(res));
    }

    /*
     * The Overflow areas reached were full: what is still carried of want is dropped in the nearest
     * Dumping zone, whatever the item, on the Dump list or not (owner, 2026-12-28). Only in a Dumping
     * zone, never on the ground elsewhere; tools and gear stay carried. Returns how many units went.
     */
    public static int overflowfull(BotContext ctx, Predicate<WItem> want) {
	Predicate<WItem> out = w -> want.test(w) && !nodump(BotContext.itemname(w));
	int n0 = Inv.units(ctx, out);
	if(n0 == 0)
	    return(0);
	Set<Integer> dz = new LinkedHashSet<>();
	for(Areas.Area z : ctx.areas.all()) {
	    if(z.has("dump", null))
		dz.add(z.id);
	}
	if(dz.isEmpty()) {
	    ctx.log("Overflow is full and there is no Dumping zone: %d item(s) stay in the inventory (give an area the Dumping zone role in Areas)", n0);
	    return(0);
	}
	Set<String> kinds = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(out.test(w))
		kinds.add(Inv.shortname(BotContext.itemname(w)));
	}
	ctx.log("Overflow is full: %d item(s) (%s) go to the Dumping zone instead", n0, String.join(", ", kinds));
	while(!dz.isEmpty() && (Inv.units(ctx, out) > 0)) {
	    ctx.check();
	    Areas.Area z = Storing.nearest(ctx, dz);
	    dz.remove(z.id);
	    Storing.dump(ctx, z, out);
	}
	return(n0 - Inv.units(ctx, out));
    }
}
