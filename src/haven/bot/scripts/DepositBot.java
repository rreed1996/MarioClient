package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;
import static haven.bot.scripts.Storing.*;

/*
 * deposit mode=bulk|quality keep=a,b only=a,b dry=yes reserve=N|all away=no
 * Empties the inventory into the areas whose Put list matches each item:
 * containers first, then stockpiles where allowed, then Overflow areas.
 * Quality mode stores lowest first and skips barrels.
 * away=no (the Tidy job): only the items' own areas are used; nothing goes to
 * swill, a Dumping zone or Overflow, and what has no room stays carried.
 */
public class DepositBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	boolean quality = arg(args, "mode", "bulk").equalsIgnoreCase("quality");
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	List<String> keep = new ArrayList<>(Arrays.asList(Storing.DEFKEEP));
	keep.addAll(Arrays.asList(Storing.split(arg(args, "keep", ""))));
	/* only=a,b: store just these (e.g. what a farming bot harvested), keep the rest. */
	List<String> only = Arrays.asList(Storing.split(arg(args, "only", "")));

	/* A house Storage area that takes something carried is walked through first, once, to find its floors. */
	{
	    Set<String> carried = new HashSet<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if(nm != null)
		    carried.add(nm);
	    }
	    HouseStore.ensure(ctx, h -> {
		    for(String nm : carried) {
			if(h.puts(nm))
			    return(true);
		    }
		    return(false);
		});
	}
	Areas.Area fown = FieldLinks.cursource(ctx.areas);
	boolean fswill = FieldLinks.toswill();
	Set<String> fswillset = new LinkedHashSet<>();	/* a Swill field's items with no seed area: to swill */
	/* Work out where everything goes, once, from where we stand. */
	Map<String, Areas.Area> dest = new HashMap<>();	/* item resource name -> area */
	Map<Integer, Set<String>> byarea = new LinkedHashMap<>();
	Set<String> nowhere = new TreeSet<>();	/* short names, for messages */
	Set<String> unassigned = new HashSet<>();	/* resource names with no area of their own */
	/* A Put entry may take only a quality range, so
	 * each copy goes to the areas whose range takes its quality (priority
	 * first, nearest among equals, the next one when full); copies no area
	 * takes are handled like items with no area. */
	Map<String, Integer> outside = new TreeMap<>();	/* short name -> copies no range takes */
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm == null) || kept(nm, keep) || (!only.isEmpty() && !kept(nm, only)))
		continue;
	    List<Areas.Area> as = ctx.areas.putareas(ctx.lc, nm, BotContext.q(w));
	    /* A farm run keeps to its field's own seed area; a Swill field's surplus skips the Storage areas. */
	    if(fown != null)
		as.removeIf(x -> (x != fown) && (x.has(Areas.BULKSEED, null) || x.has(SeedSort.ROLE, null)));
	    if(fswill) {
		as.removeIf(x -> x.has(Areas.STORAGE, null));
		if(as.isEmpty()) {
		    fswillset.add(nm);
		    continue;
		}
	    }
	    if(as.isEmpty()) {
		if(!unassigned.contains(nm) && !dest.containsKey(nm))
		    nowhere.add(Inv.shortname(nm));
		boolean listed = false;
		for(Areas.Area x : ctx.areas.all())
		    listed |= x.puts(nm);
		if(listed)
		    outside.merge(Inv.shortname(nm), Math.max(1, BotContext.units(w)), Integer::sum);
		unassigned.add(nm);
		continue;
	    }
	    nowhere.remove(Inv.shortname(nm));
	    dest.putIfAbsent(nm, as.get(0));
	    for(Areas.Area a : as)
		byarea.computeIfAbsent(a.id, k -> new TreeSet<>()).add(nm);
	}
	if(!outside.isEmpty()) {
	    List<String> l = new ArrayList<>();
	    for(Map.Entry<String, Integer> e : outside.entrySet())
		l.add(e.getValue() + " " + e.getKey());
	    ctx.log("No area's quality range takes %s; handled like items with no area", String.join(", ", l));
	}
	/* Overflow areas take items that have no area of their own. */
	Set<Integer> overflow = new LinkedHashSet<>();
	/* Order runs (and overflow=no) never use Overflow: what its own area can't take stays carried. */
	boolean noaway = arg(args, "away", "yes").toLowerCase().startsWith("n");
	boolean nooverflow = noaway || !AutoRun.order.isEmpty() || arg(args, "overflow", "yes").toLowerCase().startsWith("n");
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has("overflow", null) && !nooverflow)
		overflow.add(a.id);
	}
	boolean anydump = false;
	for(Areas.Area a : ctx.areas.all())
	    anydump |= a.has("dump", null);
	boolean anyswill = false;
	for(Areas.Area a : ctx.areas.all())
	    anyswill |= a.has("swill", null);
	if(!fswillset.isEmpty()) {
	    List<String> l = new ArrayList<>();
	    for(String nm : fswillset) l.add(Inv.shortname(nm));
	    ctx.log("Swill field: to swill instead of storage: %s", String.join(", ", l));
	}
	if(byarea.isEmpty() && fswillset.isEmpty() && (unassigned.isEmpty() || (overflow.isEmpty() && !anydump && !anyswill))) {
	    ctx.log("Nothing to deposit: no item in the inventory has an area to go to%s",
		    nowhere.isEmpty() ? "" : " (no area for: " + String.join(", ", nowhere) +
		    "; give an area the Overflow role to take such items)");
	    return;
	}
	for(Map.Entry<Integer, Set<String>> e : byarea.entrySet()) {
	    Areas.Area a = ctx.areas.get(e.getKey());
	    List<String> what = new ArrayList<>();
	    for(String nm : e.getValue())
		what.add(Inv.shortname(nm) + (Areas.STOCKPILE.equals(a.putmode(nm)) ? " (stockpiles allowed)" : ""));
	    ctx.log("Deposit to %s: %s", a.name, String.join(", ", what));
	}
	/* Items with no area: dump-list ones to a dumping zone, the rest to overflow. */
	Set<String> todump = new TreeSet<>(), toover = new TreeSet<>();
	for(String nm : unassigned)
	    (DumpList.get().dumps(nm) ? todump : toover).add(Inv.shortname(nm));
	if(!todump.isEmpty())
	    ctx.log("To the nearest Dumping zone (dropped on the ground): %s", String.join(", ", todump));
	if(!toover.isEmpty()) {
	    if(overflow.isEmpty()) {
		ctx.log("No area for (staying in the inventory): %s. %s",
			String.join(", ", toover), nooverflow ? "An order run doesn't use Overflow." : "Give an area the Overflow role to take such items.");
	    } else {
		ctx.log("To overflow (nearest first, next if full): %s, and anything that does not fit its own area", String.join(", ", toover));
	    }
	}
	/* Copies below a dump-list quality cut-off are dumped, never stored. */
	DumpList dl = DumpList.get();
	Predicate<WItem> lowq = w -> dl.dumpslow(BotContext.itemname(w), BotContext.q(w));
	/*
	 * reserve=N: of the copies below a cut-off, the best N units are stored
	 * instead of dumped. reserve=all stores every one (bulk farming dumps the
	 * lowest later).
	 */
	int reserve = 0;
	boolean keepall = arg(args, "reserve", "0").trim().equalsIgnoreCase("all");
	try {
	    reserve = keepall ? Integer.MAX_VALUE : Integer.parseInt(arg(args, "reserve", "0"));
	} catch(NumberFormatException e) {
	}
	Set<WItem> reserved = Collections.newSetFromMap(new IdentityHashMap<>());
	if(reserve > 0) {
	    List<WItem> lows0 = new ArrayList<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if((nm != null) && !kept(nm, keep) && (only.isEmpty() || kept(nm, only)) && lowq.test(w))
		    lows0.add(w);
	    }
	    lows0.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed());
	    int u = 0;
	    for(WItem w : lows0) {
		if(u >= reserve)
		    break;
		reserved.add(w);
		u += Math.max(1, BotContext.units(w));
	    }
	    if((u > 0) && keepall)
		ctx.log("Storing %d below the quality cut-off too; storage keeps the best and sends the rest on", u);
	    else if(u > 0)
		ctx.log("Storing %d below the quality cut-off too, to replant with (storage hasn't enough seeds for the field)", u);
	}
	Predicate<WItem> low = w -> !reserved.contains(w) && lowq.test(w);
	Map<String, Integer> lows = new TreeMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && !kept(nm, keep) && (only.isEmpty() || kept(nm, only)) && low.test(w))
		lows.merge(Inv.shortname(nm), Math.max(1, BotContext.units(w)), Integer::sum);	/* items, not squares: a straw stack holds 5 */
	}
	if(!lows.isEmpty()) {
	    List<String> l = new ArrayList<>();
	    for(Map.Entry<String, Integer> e : lows.entrySet())
		l.add(e.getValue() + " " + e.getKey());
	    ctx.log("Below their quality cut-off, to the Dumping zone instead of storage: %s", String.join(", ", l));
	}
	if(dry)
	    return;

	/* The low copies go to the Dumping zone first, so
	 * storing never carries them along (3 straw below the cut-off went into
	 * a pile with the others), and storing can use the fast "move all"
	 * shortcuts. */
	if(!lows.isEmpty() && !noaway) {
	    Predicate<WItem> lowmine = w -> {
		String nm = BotContext.itemname(w);
		return((nm != null) && !kept(nm, keep) && (only.isEmpty() || kept(nm, only)) && low.test(w));
	    };
	    Set<Integer> dz = new LinkedHashSet<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has("dump", null))
		    dz.add(a.id);
	    }
	    if(dz.isEmpty())
		ctx.log("No Dumping zone: the copies below their cut-off stay in the inventory, and storing moves the others one by one");
	    else
		dump(ctx, nearest(ctx, dz), lowmine);
	}

	/*
	 * Visit the areas. Priority only settles which area gets a copy that
	 * several areas take (same item, the copy's quality in each range):
	 * such a copy is the highest-priority one's while that area is still to
	 * be visited. The order is by how many carried copies are each area's:
	 * the fewest first, so after that smaller group is stored one by one,
	 * the rest all go to the next area and can move in at once
	 * (Shift+Ctrl). Nearest first among equals; a copy left over (full)
	 * goes on to the next area whose range takes it.
	 */
	Set<Integer> left = new LinkedHashSet<>(byarea.keySet());
	BiPredicate<Areas.Area, WItem> owns = (x, w) -> {
	    String nm = BotContext.itemname(w);
	    if(!mine(w, byarea.get(x.id)) || low.test(w))
		return(false);
	    double q = BotContext.q(w);
	    if(!x.putsq(nm, q))
		return(false);
	    for(int id : left) {
		if(id == x.id)
		    continue;
		Areas.Area o = ctx.areas.get(id);
		if(byarea.get(id).contains(nm) && o.putsq(nm, q) && (o.putpri(nm) > x.putpri(nm)))
		    return(false);
	    }
	    return(true);
	};
	int notstored = 0;
	while(!left.isEmpty()) {
	    ctx.check();
	    Map<Integer, Integer> takes = new HashMap<>();
	    for(int id : left) {
		Areas.Area x = ctx.areas.get(id);
		int n = 0;
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(owns.test(x, w))
			n += Math.max(1, BotContext.units(w));
		}
		takes.put(id, n);
	    }
	    /* Storage areas only after every other area
	     * (they take what the bulk areas have no room for). */
	    Set<Integer> pool = new LinkedHashSet<>();
	    for(int id : left) {
		if(!ctx.areas.get(id).has(Areas.STORAGE, null) && (takes.get(id) > 0))
		    pool.add(id);
	    }
	    if(pool.isEmpty()) {
		for(int id : left) {
		    if(takes.get(id) > 0)
			pool.add(id);
		}
	    }
	    if(pool.isEmpty())
		pool = left;
	    int least = Integer.MAX_VALUE;
	    for(int id : pool)
		least = Math.min(least, takes.get(id));
	    Set<Integer> best = new LinkedHashSet<>();
	    for(int id : pool) {
		if(takes.get(id) == least)
		    best.add(id);
	    }
	    Areas.Area a = nearest(ctx, best);
	    left.remove(a.id);
	    Set<String> names = byarea.get(a.id);
	    /* Nothing carried any more that this area takes: skip the walk. */
	    if(!any(ctx, w -> owns.test(a, w)))
		continue;
	    Area tiles;
	    try {
		ctx.note("Going to %s", a.name);
		BulkSource.touched(a);
		tiles = ctx.arrive(a);
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		ctx.log("Can't reach %s: %s", a.name, e.getMessage());
		notstored++;
		continue;
	    }
	    /*
	     * Containers first, then stockpiles if allowed:
	     *  1. if the area has containers, fill them with everything for it;
	     *  2. what's left, of items allowed to be stockpiled here (the heap
	     *     badge in Areas), goes into stockpiles;
	     *  3. anything still left stays in the inventory and is reported.
	     */
	    /* Only copies within this area's quality range; low excludes the reserved ones. */
	    /* Copies that are this area's: in its range, and no area still to come with a higher priority takes them. */
	    Predicate<WItem> all = w -> owns.test(a, w);
	    Predicate<WItem> pileok = w -> all.test(w) && Areas.STOCKPILE.equals(a.putmode(BotContext.itemname(w)));
	    Set<String> kept = new HashSet<>();
	    Predicate<WItem> rest = w -> all.test(w) && !kept.contains(BotContext.itemname(w));
	    Predicate<WItem> restpile = w -> pileok.test(w) && rest.test(w);
	    Comparator<WItem> order = quality ? Comparator.comparingDouble(BotContext::q) : null;
	    /* Barrels (for bulk items such as seeds) and chests and the like count as containers. */
	    /* Quality mode never uses barrels: seeds poured in are averaged with the barrel's contents. */
	    String kind = Areas.storagekind(a);
	    boolean conts = true;
	    if(kind != null) {
		/* A Storage area holds one kind of storage only. */
		storein(ctx, a, tiles, all, kind, quality, order);
	    } else {
		boolean barrels = !quality && !Barrels.inarea(ctx, tiles).isEmpty();
		conts = barrels || !ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS))).isEmpty();
		/* A bulk area with chests and a keep amount: the chests keep the best, the rest leaves the area. */
		if(KeepBest.chests(ctx, tiles)) {
		    for(String nm : names) {
			int k = KeepBest.keep(ctx.areas, a, nm);
			if((k <= 0) || !any(ctx, w -> all.test(w) && nm.equals(BotContext.itemname(w))))
			    continue;
			kept.add(nm);
			Predicate<WItem> these = w -> all.test(w) && nm.equals(BotContext.itemname(w));
			/* A farm run stores everything while it harvests; which to keep
			 * is settled once, after the harvest (one trip for what leaves).
			 * Only when the chests are full does it settle now, to make room. */
			if(FieldLinks.current() != null) {
			    Storing.deposit(ctx, tiles, these, Storing.DEFCONTAINERS, null);
			    if(!any(ctx, these))
				continue;
			    ctx.log("%s: the chests are full; keeping the best now to make room", a.name);
			}
			KeepBest.settle(ctx, a, nm, k, these, false, false);
			tiles = ctx.arrive(a);
		    }
		}
		if(a.has(SeedSort.ROLE, null) && barrels)
		    SeedSort.put(ctx, tiles, rest);	/* Barrels kept apart by quality. */
		else if(barrels)
		    Barrels.put(ctx, tiles, rest);
		if(conts)
		    Storing.deposit(ctx, tiles, rest, Storing.DEFCONTAINERS, order);
		if(any(ctx, restpile))
		    new Stockpiles(ctx, tiles, quality).open(a).store(restpile);
	    }
	    List<String> remain = new ArrayList<>();
	    int n = 0;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(rest.test(w)) {
		    n++;
		    String s = Inv.shortname(BotContext.itemname(w));
		    if(!remain.contains(s)) remain.add(s);
		}
	    }
	    if(n == 0) {
		ctx.log("%s: done", a.name);
	    } else {
		/* Say why: no containers or full, and stockpiles not allowed or full. */
		List<String> nopile = new ArrayList<>();
		for(String nm : names)
		    if(!Areas.STOCKPILE.equals(a.putmode(nm)) && remain.contains(Inv.shortname(nm))) nopile.add(Inv.shortname(nm));
		String why = (kind != null) ? ("its " + kind + " are full or missing (a " + kind + " Storage area)") : conts ? "the containers are full" : "there are no containers";
		if(!nopile.isEmpty())
		    why += ", and " + String.join(", ", nopile) + ((nopile.size() == 1) ? " is" : " are") +
			" not allowed in stockpiles (click the box badge on the item in Areas to allow it)";
		else
		    why += ", and there was no room for more stockpiles";
		ctx.log("%s: %d item%s left over (%s): %s", a.name, n, (n == 1) ? "" : "s", String.join(", ", remain), why);
	    }
	    notstored += n;
	}
	/* A Swill field's surplus: swill (the Dumping zone below every Swill area's cut-off). */
	if(!fswillset.isEmpty()) {
	    Predicate<WItem> sw = w -> fswillset.contains(BotContext.itemname(w));
	    if(Inv.units(ctx, sw) > 0)
		Storing.away(ctx, sw, false);
	}
	/*
	 * Overflow: everything from the plan still in the inventory, i.e. items
	 * with no area of their own and items whose area was full (or out of
	 * reach), goes to the nearest overflow area's containers, then the next
	 * nearest while any are left.
	 */
	Set<String> planned = new HashSet<>(unassigned);
	planned.addAll(dest.keySet());
	Predicate<WItem> fromplan = w -> {
	    String nm = BotContext.itemname(w);
	    return((nm != null) && planned.contains(nm));
	};

	/*
	 * Swill-list items left over go to the trough before the Dumping zone and
	 * overflow; copies below every Swill area's cut-off are dumped.
	 */
	Predicate<WItem> toswill = w -> fromplan.test(w) && !lowq.test(w) && Swill.swills(ctx.areas, BotContext.itemname(w), BotContext.q(w));
	Predicate<WItem> swlow = w -> fromplan.test(w) && Swill.toolow(ctx.areas, BotContext.itemname(w), BotContext.q(w));
	if(!noaway && any(ctx, toswill)) {
	    /* The Shift+Ctrl pour takes every item of a kind: the low
	     * copies of the kinds about to be poured are dropped in the Dumping
	     * zone first; a kind whose low copies stay carried isn't poured. */
	    Set<String> kinds = new HashSet<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(toswill.test(w))
		    kinds.add(BotContext.itemname(w));
	    }
	    Predicate<WItem> lowkind = w -> kinds.contains(BotContext.itemname(w)) && (low.test(w) || swlow.test(w));
	    if(any(ctx, lowkind)) {
		Set<Integer> dz = new LinkedHashSet<>();
		for(Areas.Area a : ctx.areas.all()) {
		    if(a.has("dump", null))
			dz.add(a.id);
		}
		if(!dz.isEmpty())
		    dump(ctx, nearest(ctx, dz), lowkind);
	    }
	    Set<String> held = new HashSet<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(lowkind.test(w))
		    held.add(BotContext.itemname(w));
	    }
	    for(String nm : held)
		ctx.log("Swill: low-quality %s still carried (no Dumping zone?), so none of it is poured", nm.substring(nm.lastIndexOf('/') + 1));
	    Predicate<WItem> pourable = w -> toswill.test(w) && !held.contains(BotContext.itemname(w));
	    try {
		if(any(ctx, pourable))
		    Swill.pour(ctx, pourable);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Swill: %s; trying the usual places instead", e.getMessage());
	    }
	}

	/*
	 * Dump: what's left of items on the dump list is dropped on the ground
	 * in the nearest Dumping zone instead of going to overflow.
	 */
	Predicate<WItem> junk = w -> fromplan.test(w) && !reserved.contains(w) && (dl.dumps(BotContext.itemname(w)) || low.test(w) || swlow.test(w));
	if(!noaway && any(ctx, junk)) {
	    Set<Integer> dumps = new LinkedHashSet<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has("dump", null))
		    dumps.add(a.id);
	    }
	    if(dumps.isEmpty()) {
		ctx.log("No Dumping zone: keeping the dump-list items (give an area the Dumping zone role in Areas)");
	    } else {
		dump(ctx, nearest(ctx, dumps), junk);
	    }
	}

	/* Overflow takes the rest, but never dump-list items, nor with reserve=all the copies below the cut-off. */
	Predicate<WItem> spare = w -> fromplan.test(w) && !dl.dumps(BotContext.itemname(w)) && !low.test(w) && !swlow.test(w) && !(keepall && lowq.test(w));
	if(!overflow.isEmpty() && any(ctx, spare)) {
	    Comparator<WItem> order = quality ? Comparator.comparingDouble(BotContext::q) : null;
	    Set<Integer> ovl = new LinkedHashSet<>(overflow);
	    boolean full = false;
	    while(!ovl.isEmpty() && any(ctx, spare)) {
		ctx.check();
		Areas.Area a = nearest(ctx, ovl);
		ovl.remove(a.id);
		Area tiles;
		try {
		    ctx.note("Going to overflow area %s", a.name);
		    tiles = ctx.arrive(a);
		} catch(RuntimeException e) {
		    if(e instanceof BotContext.Stopped)
			throw(e);
		    ctx.log("Can't reach overflow area %s: %s", a.name, e.getMessage());
		    continue;
		}
		boolean obarrels = !quality && !Barrels.inarea(ctx, tiles).isEmpty();
		if(!obarrels && ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS))).isEmpty()) {
		    ctx.log("Overflow area %s has no containers; trying the next one", a.name);
		    full = true;
		    continue;
		}
		if(obarrels)
		    Barrels.put(ctx, tiles, spare);
		Storing.deposit(ctx, tiles, spare, Storing.DEFCONTAINERS, order);
		ctx.log(any(ctx, spare) ? "Overflow area %s is full; trying the next one" : "Overflow area %s: done", a.name);
		full |= any(ctx, spare);
	    }
	    /* No room in any Overflow area reached: the rest is dumped, whatever the item (tools and gear stay). */
	    if(full)
		Storing.overflowfull(ctx, spare);
	}
	/* What's still here from the plan. */
	Set<String> still = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(fromplan.test(w))
		still.add(Inv.shortname(BotContext.itemname(w)));
	}
	if(still.isEmpty())
	    ctx.log("Inventory deposited.");
	else
	    ctx.log("Deposit finished; still in the inventory: %s%s", String.join(", ", still),
		    noaway ? " (no room in their areas)" : nooverflow ? " (an order run: Overflow is not used)" : overflow.isEmpty() ? " (give an area the Overflow role to take what doesn't fit)" : " (no overflow room left, and not dumped: no Dumping zone in reach, or tools)");
    }

    private static boolean kept(String nm, List<String> keep) {
	for(String k : keep) {
	    if(!k.isEmpty() && nm.contains(k))
		return(true);
	}
	return(false);
    }

    private static boolean mine(WItem w, Set<String> names) {
	String nm = BotContext.itemname(w);
	return((nm != null) && names.contains(nm));
    }

}
