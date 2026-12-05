package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * calibrate reset=yes/no quick=yes/no cycle=yes/no
 *
 * Re-learns how full and empty piles and containers look (FullLooks),
 * e.g. after a game update (owner). Visits every storage area (one with
 * Put or Take items, or the Storage, Overflow or Seed role), and opens
 * every pile and container there (quick=yes: one per kind and look): a
 * pile is full at x/x, a container when it has no free squares, empty
 * when it holds nothing. reset=yes (default) forgets everything first.
 *
 * Then, for kinds still not calibrated (cycle=no skips this):
 *  - containers: an empty one found is filled to the last square with
 *    items from the nearest "Filling material" area, its look recorded as
 *    full, and the items taken back there;
 *  - piles: one item is taken out of a full pile found, put down as a
 *    one-item pile in the nearest "Stockpile calibration zone" (its look
 *    recorded as empty), taken out again and put back in the full pile.
 */
public class CalibrateBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	if(!arg(args, "reset", "yes").toLowerCase().startsWith("n")) {
	    FullLooks.reset();
	    ctx.log("Calibrate: forgot every learned look; checking again");
	}
	boolean quick = arg(args, "quick", "no").toLowerCase().startsWith("y");
	Set<Integer> left = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.put.isEmpty() || !a.take.isEmpty() || a.has("storage", null) || a.has("overflow", null) || a.has("seed", null))
		left.add(a.id);
	}
	if(left.isEmpty()) {
	    ctx.log("Calibrate: no storage areas (areas with Put or Take items, or the Storage, Overflow or Seed role)");
	    return;
	}
	Set<String> done = new HashSet<>();	/* kind + look already opened */
	/* Found while looking: per kind, an empty container and a full pile
	 * (gob id and the area it is in), for the calibration cycles. */
	Map<String, long[]> emptycont = new LinkedHashMap<>(), fullpile = new LinkedHashMap<>();
	int opened = 0;
	while(!left.isEmpty()) {
	    ctx.check();
	    Areas.Area a = DepositBot.nearest(ctx, left);
	    left.remove(a.id);
	    Area tiles;
	    try {
		ctx.note("Going to %s", a.name);
		tiles = ctx.arrive(a);
	    } catch(RuntimeException e) {
		ctx.log("Calibrate: can't reach %s: %s", a.name, e.getMessage());
		continue;
	    }
	    while(true) {
		ctx.check();
		/* Nearest object not opened yet (quick: of a kind and look not
		 * opened yet). By default every one is opened: a look that shows
		 * up on a full one and on one with room is then caught ("room"
		 * wins), so a kind whose look doesn't really show fullness never
		 * ends up trusted. */
		List<Gob> todo = new ArrayList<>();
		for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES).or(BotContext.named(StoreBot.DEFCONTAINERS))))) {
		    if((BotContext.resname(g) != null) && !done.contains(key(g, quick)))
			todo.add(g);
		}
		Gob g = ctx.nearest(todo);
		if(g == null)
		    break;
		String res = BotContext.resname(g);
		long mk = BotContext.marker(g);
		done.add(key(g, quick));
		String nm = res.substring(res.lastIndexOf('/') + 1);
		if(!ctx.approach(g, 1.5 * MCache.tilesz.x)) {
			ctx.log("Calibrate: can't get to the %s at %s", nm, g.rc);
			continue;
		}
		opened++;
		if(BotContext.named(Stockpiles.PILES).test(g)) {
		    int[] r = Stockpiles.check(ctx, g, false);
		    if(r == null) {
			ctx.log("Calibrate: the %s at %s didn't open", nm, g.rc);
		    } else {
			ctx.log("Calibrate: %s, look %d: %d/%d, %s", nm, mk, r[0], r[1], (r[0] >= r[1]) ? "full" : "not full");
			if(r[0] >= r[1])
			    fullpile.putIfAbsent(res, new long[] {g.id, a.id});
		    }
		} else {
		    int st = container(ctx, g, res, mk, nm);
		    if(st < 0)
			ctx.log("Calibrate: the %s at %s didn't open", nm, g.rc);
		    else if(st == 0)
			emptycont.putIfAbsent(res, new long[] {g.id, a.id});
		}
	    }
	}
	if(!arg(args, "cycle", "yes").toLowerCase().startsWith("n")) {
	    for(Map.Entry<String, long[]> e : emptycont.entrySet()) {
		if(!FullLooks.calibrated(e.getKey()))
		    fillcycle(ctx, e.getKey(), e.getValue()[0], ctx.areas.get((int)e.getValue()[1]));
	    }
	    for(Map.Entry<String, long[]> e : fullpile.entrySet()) {
		if(!FullLooks.calibrated(e.getKey()))
		    pilecycle(ctx, e.getKey(), e.getValue()[0], ctx.areas.get((int)e.getValue()[1]));
	    }
	}
	ctx.log("Calibrate: opened %d object(s). What is known now:", opened);
	List<String> sum = FullLooks.summary();
	if(sum.isEmpty())
	    ctx.log("  nothing (no piles or containers in the storage areas)");
	for(String s : sum)
	    ctx.log("  %s", s);
	ctx.log("A kind is calibrated once a completely empty one and a completely full one have been seen, looking different. Until then its objects are always opened. Missing looks are filled in with a \"Filling material\" area (containers) and a \"Stockpile calibration zone\" (piles), or by deposit making a new pile.");
    }

    private static String key(Gob g, boolean quick) {
	return(quick ? (BotContext.resname(g) + "\t" + BotContext.marker(g)) : ("#" + g.id));
    }

    private static String shortn(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    /** Nearest area with this role, or null. */
    private static Areas.Area nearestrole(BotContext ctx, String role) {
	Set<Integer> ids = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(role, null))
		ids.add(a.id);
	}
	return(ids.isEmpty() ? null : DepositBot.nearest(ctx, ids));
    }

    private static Gob byid(BotContext ctx, long id) {
	List<Gob> l = ctx.gobs(g -> g.id == id);
	return(l.isEmpty() ? null : l.get(0));
    }

    /** How many of each item the main inventory holds. */
    private static Map<String, Integer> counts(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, 1, Integer::sum);
	}
	return(ret);
    }

    /** Items in the main inventory beyond what it held at the start. */
    private static Map<String, Integer> excess(BotContext ctx, Map<String, Integer> start) {
	Map<String, Integer> ret = new HashMap<>();
	for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
	    int n = e.getValue() - start.getOrDefault(e.getKey(), 0);
	    if(n > 0)
		ret.put(e.getKey(), n);
	}
	return(ret);
    }

    /** Moves items from an open container into the main inventory while they fit; how many moved. */
    private static int takefrom(BotContext ctx, Inventory inv, Map<String, Integer> limit) {
	int n = 0;
	for(WItem w : ctx.items(inv)) {
	    ctx.check();
	    String nm = BotContext.itemname(w);
	    if((nm == null) || ((limit != null) && (limit.getOrDefault(nm, 0) <= 0)))
		continue;
	    if(ctx.fitcount(ctx.maininv(), BotContext.itemsize(w)) == 0)
		continue;
	    ctx.transfer(w);
	    ctx.sleep(150);
	    n++;
	    if(limit != null)
		limit.merge(nm, -1, Integer::sum);
	}
	ctx.sleep(400);
	return(n);
    }

    /** Moves our extra items (beyond start) from the main inventory into an open container while they fit. */
    private static void putinto(BotContext ctx, Inventory inv, Map<String, Integer> start, Map<String, Integer> moved) {
	Map<String, Integer> ex = excess(ctx, start);
	for(WItem w : ctx.items(ctx.maininv())) {
	    ctx.check();
	    String nm = BotContext.itemname(w);
	    if((nm == null) || (ex.getOrDefault(nm, 0) <= 0))
		continue;
	    if(ctx.freeslots(inv) == 0)
		break;
	    if(ctx.fitcount(inv, BotContext.itemsize(w)) == 0)
		continue;
	    ctx.transfer(w);
	    ctx.sleep(150);
	    ex.merge(nm, -1, Integer::sum);
	    if(moved != null)
		moved.merge(nm, 1, Integer::sum);
	}
	ctx.sleep(400);
    }

    /** Takes our extra items back to the filling area's containers. */
    private static void returnfiller(BotContext ctx, Areas.Area fa, Map<String, Integer> start) {
	if(excess(ctx, start).isEmpty())
	    return;
	ctx.note("Taking the filling material back to %s", fa.name);
	Area tiles = ctx.arrive(fa);
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)))) {
	    if(excess(ctx, start).isEmpty())
		return;
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    putinto(ctx, inv, start, null);
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
	if(!excess(ctx, start).isEmpty())
	    ctx.log("Calibrate: the filling area %s had no room for everything; some filling material is still in the inventory", fa.name);
    }

    /**
     * Container cycle (owner): empty container of kind res -> fill it to
     * the last square with items from the filling area, record its look as
     * full, then take the items back to the filling area.
     */
    private static void fillcycle(BotContext ctx, String res, long id, Areas.Area ta) {
	String nm = shortn(res);
	Areas.Area fa = nearestrole(ctx, "filler");
	if(fa == null) {
	    ctx.log("Calibrate: %s needs a full one: give an area the \"Filling material\" role (containers of spare items) and the bot fills an empty one to learn it", nm);
	    return;
	}
	if(ctx.holding())
	    ctx.putback();
	ctx.log("Calibrate: filling an empty %s with items from %s to learn how a full one looks", nm, fa.name);
	Map<String, Integer> start = counts(ctx);
	Map<String, Integer> putin = new HashMap<>();
	boolean full = false;
	try {
	    for(int trip = 0; (trip < 20) && !full; trip++) {
		ctx.check();
		/* Get filling material, unless some is still in the inventory. */
		if(excess(ctx, start).isEmpty()) {
		    ctx.note("Getting filling material from %s", fa.name);
		    Area ft = ctx.arrive(fa);
		    int got = 0;
		    for(Gob c : ctx.gobs(BotContext.inarea(ft).and(BotContext.named(StoreBot.DEFCONTAINERS)))) {
			if(ctx.freeslots(ctx.maininv()) == 0)
			    break;
			if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
			    continue;
			Inventory inv = ctx.opencontainer(c, 5000);
			if(inv == null)
			    continue;
			StoreBot.waitloaded(ctx, inv);
			got += takefrom(ctx, inv, null);
			ctx.closewindow(inv);
			ctx.sleep(300);
		    }
		    if(got == 0) {
			ctx.log("Calibrate: the filling area %s ran out (or the inventory is full) before the %s was full", fa.name, nm);
			break;
		    }
		}
		ctx.note("Filling the %s", nm);
		ctx.arrive(ta);
		Gob t = byid(ctx, id);
		if((t == null) || !ctx.approach(t, 1.5 * MCache.tilesz.x)) {
		    ctx.log("Calibrate: can't get back to the %s", nm);
		    break;
		}
		Inventory inv = ctx.opencontainer(t, 5000);
		if(inv == null) {
		    ctx.log("Calibrate: the %s didn't open", nm);
		    break;
		}
		StoreBot.waitloaded(ctx, inv);
		putinto(ctx, inv, start, putin);
		full = (ctx.freeslots(inv) == 0);
		int free = ctx.freeslots(inv);
		ctx.closewindow(inv);
		ctx.sleep(600);
		if(!full && !putin.isEmpty()) {
		    /* Partly filled so far: that look is needed too (owner: full, partly full and empty must all be known). */
		    FullLooks.learnpart(res, BotContext.marker(t));
		}
		if(full) {
		    long mk = BotContext.marker(t);
		    FullLooks.learnfull(res, mk);
		    ctx.log("Calibrate: %s, look %d: completely full (filled for calibration)", nm, mk);
		} else if(!excess(ctx, start).isEmpty()) {
		    /* Free squares left but our items don't fit them. */
		    ctx.log("Calibrate: the %s has %d free square(s) our filling material doesn't fit; use 1x1 items as filling material", nm, free);
		    break;
		}
	    }
	} finally {
	    /* Take back what we put in, then return it all to the filling area. */
	    int zero = 0;
	    while(!putin.isEmpty()) {
		ctx.check();
		ctx.note("Emptying the %s again", nm);
		ctx.arrive(ta);
		Gob t = byid(ctx, id);
		if((t == null) || !ctx.approach(t, 1.5 * MCache.tilesz.x))
		    break;
		Inventory inv = ctx.opencontainer(t, 5000);
		if(inv == null)
		    break;
		StoreBot.waitloaded(ctx, inv);
		Map<String, Integer> lim = new HashMap<>(putin);
		int n = takefrom(ctx, inv, lim);
		if(n == 0)
		    ctx.log("Calibrate: took nothing out of the %s (it shows %d item(s); %d free square(s) in the inventory)%s",
			    nm, ctx.items(inv).size(), ctx.freeslots(ctx.maininv()), (zero == 0) ? "; trying again" : "");
		ctx.closewindow(inv);
		ctx.sleep(300);
		for(Map.Entry<String, Integer> e : lim.entrySet()) {
		    if(e.getValue() <= 0)
			putin.remove(e.getKey());
		    else
			putin.put(e.getKey(), e.getValue());
		}
		returnfiller(ctx, fa, start);
		if((n == 0) && (++zero >= 2))
		    break;
	    }
	    returnfiller(ctx, fa, start);
	    if(!putin.isEmpty())
		ctx.log("Calibrate: some filling material is still in the %s", nm);
	}
    }

    /**
     * Pile cycle (owner): a full pile of kind res (look recorded as full)
     * -> take one item out, place a new pile with just it in the stockpile
     * calibration zone and record that look as empty, take the item out
     * again (the pile disappears) and put it back into the full pile.
     */
    private static void pilecycle(BotContext ctx, String res, long id, Areas.Area pa) {
	String nm = shortn(res);
	Areas.Area za = nearestrole(ctx, "pilecal");
	if(za == null) {
	    ctx.log("Calibrate: %s needs an empty look: give an area the \"Stockpile calibration zone\" role (free ground) and the bot puts a one-item pile there to learn it", nm);
	    return;
	}
	if(ctx.freeslots(ctx.maininv()) == 0) {
	    ctx.log("Calibrate: no free square in the inventory to take an item out of a %s", nm);
	    return;
	}
	ctx.log("Calibrate: taking one item out of a full %s to put a one-item pile in %s", nm, za.name);
	ctx.arrive(pa);
	Gob p = byid(ctx, id);
	if((p == null) || !ctx.approach(p, 1.5 * MCache.tilesz.x)) {
	    ctx.log("Calibrate: can't get to the full %s", nm);
	    return;
	}
	String item = Stockpiles.takeone(ctx, p);
	if(item == null) {
	    ctx.log("Calibrate: nothing came out of the %s", nm);
	    return;
	}
	FullLooks.learnpile(item, res);
	boolean[] stuck = {false};	/* item left in the one-item pile */
	try {
	    Area zt = ctx.arrive(za);
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(item.equals(BotContext.itemname(o))) {
		    w = o;
		    break;
		}
	    }
	    if(w == null) {
		ctx.log("Calibrate: the %s taken out of the %s isn't in the inventory", shortn(item), nm);
		return;
	    }
	    ctx.log("Calibrate: took one %s out; putting it down alone in %s", shortn(item), za.name);
	    Gob np = new Stockpiles(ctx, zt, false).placeone(w);
	    if(np == null) {
		ctx.log("Calibrate: couldn't put a pile down in %s (no free unplowed ground?)", za.name);
		return;
	    }
	    /* Take it out of the one-item pile again (the pile disappears). */
	    String back = null;
	    for(int i = 0; (i < 2) && (back == null); i++) {
		if(!ctx.approach(np, 1.5 * MCache.tilesz.x))
		    continue;
		back = Stockpiles.takeone(ctx, np);
	    }
	    if(back == null) {
		stuck[0] = true;
		ctx.log("Calibrate: couldn't take the %s back out of the one-item pile in %s; it is still there", shortn(item), za.name);
	    }
	} finally {
	    /* Put the item back where it came from (unless it stayed in the
	     * one-item pile: then there is nothing in hand to put back). */
	    if(!stuck[0]) {
		ctx.arrive(pa);
		Gob back = byid(ctx, id);
		boolean ok = false;
		if(back == null)
		    ctx.log("Calibrate: can't see the %s the item came from", nm);
		else if(!ctx.approach(back, 1.5 * MCache.tilesz.x))
		    ctx.log("Calibrate: can't get next to the %s the item came from", nm);
		else
		    ok = Stockpiles.putone(ctx, back, item);
		ctx.log(ok ? "Calibrate: put the item back into the %s" : "Calibrate: couldn't put the item back into the %s; it is in the inventory", nm);
	    }
	}
    }

    /**
     * Opens container g, waits for its contents, and records its look:
     * full with no free squares, empty with nothing in it. Returns -1 if it
     * didn't open, 0 empty, 1 partly full, 2 full.
     */
    private static int container(BotContext ctx, Gob g, String res, long mk, String nm) {
	if(ctx.holding())
	    ctx.putback();
	Inventory inv = ctx.opencontainer(g, 5000);
	if(inv == null)
	    return(-1);
	StoreBot.waitloaded(ctx, inv);
	int free = ctx.freeslots(inv);
	boolean none = ctx.items(inv).isEmpty();
	ctx.closewindow(inv);
	ctx.sleep(300);
	if(free == 0)
	    FullLooks.learnfull(res, mk);
	else if(none)
	    FullLooks.learnempty(res, mk);
	else
	    FullLooks.learnpart(res, mk);
	ctx.log("Calibrate: %s, look %d: %s", nm, mk, (free == 0) ? "completely full" : none ? "completely empty" : ("partly full, " + free + " free square(s)"));
	return((free == 0) ? 2 : none ? 0 : 1);
    }
}
