package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * deposit mode=bulk|quality keep=a,b only=a,b dry=yes
 * Empties the inventory into the areas whose Put list matches each item:
 * containers first, then stockpiles where allowed, then Overflow areas.
 * Quality mode stores lowest first and skips barrels.
 */
public class DepositBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	boolean quality = arg(args, "mode", "bulk").equalsIgnoreCase("quality");
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	List<String> keep = new ArrayList<>(Arrays.asList(StoreBot.DEFKEEP));
	keep.addAll(Arrays.asList(StoreBot.split(arg(args, "keep", ""))));
	/* only=a,b: store just these (e.g. what a farming bot harvested), keep the rest. */
	List<String> only = Arrays.asList(StoreBot.split(arg(args, "only", "")));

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
	    if(as.isEmpty()) {
		if(!unassigned.contains(nm) && !dest.containsKey(nm))
		    nowhere.add(short_(nm));
		boolean listed = false;
		for(Areas.Area x : ctx.areas.all())
		    listed |= x.puts(nm);
		if(listed)
		    outside.merge(short_(nm), Math.max(1, BotContext.units(w)), Integer::sum);
		unassigned.add(nm);
		continue;
	    }
	    nowhere.remove(short_(nm));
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
	boolean nooverflow = !AutoRun.order.isEmpty() || arg(args, "overflow", "yes").toLowerCase().startsWith("n");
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
	if(byarea.isEmpty() && (unassigned.isEmpty() || (overflow.isEmpty() && !anydump && !anyswill))) {
	    ctx.log("Nothing to deposit: no item in the inventory has an area to go to%s",
		    nowhere.isEmpty() ? "" : " (no area for: " + String.join(", ", nowhere) +
		    "; give an area the Overflow role to take such items)");
	    return;
	}
	for(Map.Entry<Integer, Set<String>> e : byarea.entrySet()) {
	    Areas.Area a = ctx.areas.get(e.getKey());
	    List<String> what = new ArrayList<>();
	    for(String nm : e.getValue())
		what.add(short_(nm) + (Areas.STOCKPILE.equals(a.putmode(nm)) ? " (stockpiles allowed)" : ""));
	    ctx.log("Deposit to %s: %s", a.name, String.join(", ", what));
	}
	/* Items with no area: dump-list ones to a dumping zone, the rest to overflow. */
	Set<String> todump = new TreeSet<>(), toover = new TreeSet<>();
	for(String nm : unassigned)
	    (DumpList.get().dumps(nm) ? todump : toover).add(short_(nm));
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
	 * instead of dumped, for when storage can't replant the field.
	 */
	int reserve = 0;
	try {
	    reserve = Integer.parseInt(arg(args, "reserve", "0"));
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
	    if(u > 0)
		ctx.log("Storing %d below the quality cut-off too, to replant with (storage hasn't enough seeds for the field)", u);
	}
	Predicate<WItem> low = w -> !reserved.contains(w) && lowq.test(w);
	Map<String, Integer> lows = new TreeMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && !kept(nm, keep) && (only.isEmpty() || kept(nm, only)) && low.test(w))
		lows.merge(short_(nm), Math.max(1, BotContext.units(w)), Integer::sum);	/* items, not squares: a straw stack holds 5 */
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
	if(!lows.isEmpty()) {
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

	/* Visit the areas: the highest priority (of the items it takes) first,
	 * nearest first among equals; a copy left over (full) goes on to the
	 * next area whose range takes it. */
	Set<Integer> left = new LinkedHashSet<>(byarea.keySet());
	int notstored = 0;
	while(!left.isEmpty()) {
	    ctx.check();
	    /* Storage areas only after every other area
	     * (they take what the bulk areas have no room for). */
	    Set<Integer> pool = new LinkedHashSet<>();
	    for(int id : left) {
		if(!ctx.areas.get(id).has(Areas.STORAGE, null))
		    pool.add(id);
	    }
	    if(pool.isEmpty())
		pool = left;
	    int top = Integer.MIN_VALUE;
	    for(int id : pool) {
		Areas.Area x = ctx.areas.get(id);
		for(String nm : byarea.get(id))
		    top = Math.max(top, x.putpri(nm));
	    }
	    Set<Integer> best = new LinkedHashSet<>();
	    for(int id : pool) {
		Areas.Area x = ctx.areas.get(id);
		for(String nm : byarea.get(id)) {
		    if(x.putpri(nm) == top)
			best.add(id);
		}
	    }
	    Areas.Area a = nearest(ctx, best);
	    left.remove(a.id);
	    Set<String> names = byarea.get(a.id);
	    /* Nothing carried any more that this area takes: skip the walk. */
	    if(!any(ctx, w -> mine(w, names) && a.putsq(BotContext.itemname(w), BotContext.q(w)) && !low.test(w)))
		continue;
	    Area tiles;
	    try {
		ctx.note("Going to %s", a.name);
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
	    Predicate<WItem> all = w -> mine(w, names) && a.putsq(BotContext.itemname(w), BotContext.q(w)) && !low.test(w);
	    Predicate<WItem> pileok = w -> all.test(w) && Areas.STOCKPILE.equals(a.putmode(BotContext.itemname(w)));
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
		conts = barrels || !ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).isEmpty();
		if(a.has(SeedSort.ROLE, null) && barrels)
		    SeedSort.put(ctx, tiles, all);	/* Barrels kept apart by quality. */
		else if(barrels)
		    Barrels.put(ctx, tiles, all);
		if(conts)
		    StoreBot.deposit(ctx, tiles, all, StoreBot.DEFCONTAINERS, order);
		if(any(ctx, pileok))
		    new Stockpiles(ctx, tiles, quality).store(pileok);
	    }
	    List<String> remain = new ArrayList<>();
	    int n = 0;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(all.test(w)) {
		    n++;
		    String s = short_(BotContext.itemname(w));
		    if(!remain.contains(s)) remain.add(s);
		}
	    }
	    if(n == 0) {
		ctx.log("%s: done", a.name);
	    } else {
		/* Say why: no containers or full, and stockpiles not allowed or full. */
		List<String> nopile = new ArrayList<>();
		for(String nm : names)
		    if(!Areas.STOCKPILE.equals(a.putmode(nm)) && remain.contains(short_(nm))) nopile.add(short_(nm));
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
	 * overflow; copies below the minimum quality are dumped.
	 */
	SwillList sl = SwillList.get();
	Predicate<WItem> toswill = w -> fromplan.test(w) && !lowq.test(w) && sl.swills(BotContext.itemname(w), BotContext.q(w));
	Predicate<WItem> swlow = w -> fromplan.test(w) && sl.toolow(BotContext.itemname(w), BotContext.q(w));
	if(any(ctx, toswill)) {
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
	if(any(ctx, junk)) {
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

	/* Overflow takes the rest, but never dump-list items. */
	Predicate<WItem> spare = w -> fromplan.test(w) && !dl.dumps(BotContext.itemname(w)) && !low.test(w) && !swlow.test(w);
	if(!overflow.isEmpty() && any(ctx, spare)) {
	    Comparator<WItem> order = quality ? Comparator.comparingDouble(BotContext::q) : null;
	    Set<Integer> ovl = new LinkedHashSet<>(overflow);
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
		if(!obarrels && ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).isEmpty()) {
		    ctx.log("Overflow area %s has no containers; trying the next one", a.name);
		    continue;
		}
		if(obarrels)
		    Barrels.put(ctx, tiles, spare);
		StoreBot.deposit(ctx, tiles, spare, StoreBot.DEFCONTAINERS, order);
		ctx.log(any(ctx, spare) ? "Overflow area %s is full; trying the next one" : "Overflow area %s: done", a.name);
	    }
	}
	/* What's still here from the plan. */
	Set<String> still = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(fromplan.test(w))
		still.add(short_(BotContext.itemname(w)));
	}
	if(still.isEmpty())
	    ctx.log("Inventory deposited.");
	else
	    ctx.log("Deposit finished; still in the inventory: %s%s", String.join(", ", still),
		    nooverflow ? " (an order run: Overflow is not used)" : overflow.isEmpty() ? " (give an area the Overflow role to take what doesn't fit)" : " (no overflow room left)");
    }

    /*
     * Drops the junk items on the ground inside dumping zone z: walk onto
     * the zone's tile nearest the player, then drop them at the feet.
     */
    static void dump(BotContext ctx, Areas.Area z, Predicate<WItem> junk) {
	Area tiles;
	try {
	    tiles = ctx.arrive(z);
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    ctx.log("Can't reach dumping zone %s: %s", z.name, e.getMessage());
	    return;
	}
	Coord2d here = ctx.mypos(), spot = null;
	double bd = Double.MAX_VALUE;
	for(int y = tiles.ul.y; y < tiles.br.y; y++) {
	    for(int x = tiles.ul.x; x < tiles.br.x; x++) {
		Coord2d c = BotContext.tilecenter(Coord.of(x, y));
		double d = (here == null) ? 0 : here.dist(c);
		if(d < bd) {
		    bd = d;
		    spot = c;
		}
	    }
	}
	if((spot == null) || !ctx.walk(spot, MCache.tilesz.x * 0.4)) {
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
    static void storein(BotContext ctx, Areas.Area a, Area tiles, Predicate<WItem> what, String kind, boolean quality, Comparator<WItem> order) {
	int other = 0;
	if(Areas.KBARRELS.equals(kind)) {
	    if(quality)
		ctx.log("%s is a barrel Storage area; quality storing never uses barrels", a.name);
	    else if(!Barrels.inarea(ctx, tiles).isEmpty())
		Barrels.put(ctx, tiles, what);
	    other = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).size() +
		ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))).size();
	} else if(Areas.KPILES.equals(kind)) {
	    new Stockpiles(ctx, tiles, quality).store(what);
	    other = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).size() + Barrels.inarea(ctx, tiles).size();
	} else {
	    StoreBot.deposit(ctx, tiles, what, StoreBot.DEFCONTAINERS, order);
	    other = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))).size();
	}
	if(other > 0)
	    kindalert(a, kind, other);
    }

    private static final Set<Integer> kindwarned = new HashSet<>();

    /* Alerts once per area when a Storage area holds another kind of storage. */
    static void kindalert(Areas.Area a, String kind, int n) {
	synchronized(kindwarned) {
	    if(!kindwarned.add(a.id))
		return;
	}
	Notify.alert("storagekind-" + a.id, "%s is a %s Storage area but has %d other storage object(s) in it; bots only use its %s", a.name, kind, n, kind);
    }

    private static boolean kept(String nm, List<String> keep) {
	for(String k : keep) {
	    if(!k.isEmpty() && nm.contains(k))
		return(true);
	}
	return(false);
    }

    private static String short_(String nm) {
	return(nm.substring(nm.lastIndexOf('/') + 1));
    }

    private static boolean mine(WItem w, Set<String> names) {
	String nm = BotContext.itemname(w);
	return((nm != null) && names.contains(nm));
    }

    private static boolean any(BotContext ctx, Predicate<WItem> what) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w))
		return(true);
	}
	return(false);
    }

    static Areas.Area nearest(BotContext ctx, Set<Integer> ids) {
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
}
