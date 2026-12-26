package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.bot.Locator.Loc;
import java.util.*;
import java.util.function.*;

/*
 * tidy net=NAME dry=yes
 * Walks every waypoint of one route network (net=NAME, else the network the character stands in) and
 * finds a home for what is out of place around each (owner, 2026-12-26):
 *  1. Containers first. In a containers Storage area: the items that don't belong there (not on its
 *     Put list, or outside the quality range). In containers outside every area: every item. An item
 *     is taken out only when an area of the network takes it at its quality, and is stored there by
 *     the deposit rules. Containers inside other areas are left alone.
 *  2. Then liftable objects: an empty one of a known kind (Liftables; empty barrels) standing outside
 *     every area is carried to the nearest "liftable objects" Storage area that lists its kind and set
 *     down there as tightly as it fits. Filled ones, and those inside any area, stay.
 * Nothing is ever dumped: no Dumping zone, Dump list, swill or Overflow. What has no home stays where
 * it is; what turns out to have no room goes back where it came from. Loose items on the ground are
 * ignored. Filled barrels that don't belong in a Storage area are only reported.
 */
public class TidyBot extends Bot {
    /* How far round a waypoint things are tidied from it, in tiles. */
    private static final double R = 40;

    private boolean dry;
    private final Map<String, Integer> plan = new TreeMap<>();
    /* Counts for the summary. */
    private int stored = 0, returned = 0, stops = 0, unreached = 0;
    private final Map<String, Integer> lifted = new TreeMap<>();
    /* Containers and objects dealt with (or given up) this run. */
    private final Set<Long> clean = new HashSet<>(), passed = new HashSet<>();
    /* Items whose areas had no room, liftable kinds no area has room for, and areas found full. */
    private final Set<String> noroom = new TreeSet<>(), nolift = new TreeSet<>();
    private final Set<Integer> fullareas = new HashSet<>(), barrelsread = new HashSet<>();
    private final Set<String> nokeeper = new TreeSet<>();
    private final List<String> wrong = new ArrayList<>();

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	if(ctx.holding()) {
	    ctx.putback();
	    if(ctx.holding())
		throw(new IllegalStateException("Something is on the cursor and doesn't fit back in the inventory: put it away and start again"));
	}
	/* Its network: the job's (net=NAME), else the one the character stands in. */
	boolean scoped = false;
	String net;
	if(!ctx.nets.isEmpty()) {
	    net = ctx.nets.iterator().next();
	} else {
	    net = herenet(ctx);
	    if(net == null)
		throw(new IllegalStateException("No waypoints here: Tidy walks a route network's waypoints (Waypoints window)"));
	    ctx.nets.add(net);
	    scoped = true;
	}
	java.util.function.Predicate<Areas.Area> prevscope = ctx.areas.scope();
	if(scoped)
	    ctx.areas.scope(Networks.scope(ctx.nets, ctx.graph, ctx.lc));
	try {
	    List<NavGraph.Node> left = new ArrayList<>(ctx.graph.nodes(net));
	    if(left.isEmpty())
		throw(new IllegalStateException("Route network " + net + " has no waypoints"));
	    int total = left.size();
	    ctx.log("Tidy: network %s, %d waypoint%s%s", net, total, (total == 1) ? "" : "s", dry ? " (plan only)" : "");
	    while(!left.isEmpty()) {
		ctx.check();
		NavGraph.Node n = next(ctx, left);
		left.remove(n);
		ctx.note("Tidy: waypoint %d of %d%s", total - left.size(), total, ((n.name == null) || n.name.isEmpty()) ? "" : (" (" + n.name + ")"));
		if(!gonode(ctx, n)) {
		    unreached++;
		    ctx.log("Tidy: couldn't get to the waypoint at %s; going on with the next", name(n));
		    continue;
		}
		stops++;
		containers(ctx, n);
		/* Back at the waypoint: the walk to the containers may have ended far from it. */
		if(gonode(ctx, n))
		    liftables(ctx, n);
	    }
	} finally {
	    if(scoped) {
		ctx.areas.scope(prevscope);
		ctx.nets.remove(net);
	    }
	    summary(ctx, net);
	}
    }

    /* Walking the network */

    /* The network of the waypoint nearest the character, or null without waypoints on this map. */
    private static String herenet(BotContext ctx) {
	Loc me = ctx.lc.here();
	NavGraph.Node best = null;
	double bd = Double.POSITIVE_INFINITY;
	for(NavGraph.Node n : ctx.graph.nodes()) {
	    double d = dist(ctx, me, n.loc);
	    if(d < bd) {
		bd = d;
		best = n;
	    }
	}
	return((best == null) ? null : best.net());
    }

    private static double dist(BotContext ctx, Loc a, Loc b) {
	try {
	    return((a == null) ? Double.POSITIVE_INFINITY : ctx.lc.dist(a, b));
	} catch(RuntimeException e) {
	    return(Double.POSITIVE_INFINITY);
	}
    }

    /* The nearest waypoint still to visit; one on another map (through a door) when none is on this one. */
    private static NavGraph.Node next(BotContext ctx, List<NavGraph.Node> left) {
	Loc me;
	try {
	    me = ctx.lc.here();
	} catch(RuntimeException e) {
	    me = null;
	}
	NavGraph.Node best = left.get(0);
	double bd = Double.POSITIVE_INFINITY;
	for(NavGraph.Node n : left) {
	    double d = dist(ctx, me, n.loc);
	    if(d < bd) {
		bd = d;
		best = n;
	    }
	}
	return(best);
    }

    private static String name(NavGraph.Node n) {
	return(((n.name == null) || n.name.isEmpty()) ? ("#" + n.id) : n.name);
    }

    /* To waypoint n over the routes; then waits for the objects round it to come in. */
    private boolean gonode(BotContext ctx, NavGraph.Node n) {
	boolean ok;
	try {
	    ok = ctx.nav.go(n.loc, 2 * MCache.tilesz.x);
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    ctx.note("Tidy: %s", e.getMessage());
	    ok = false;
	}
	if(ok)
	    settle(ctx);
	return(ok);
    }

    /* The objects round the character have come in: their count holds still. */
    private static void settle(BotContext ctx) {
	int[] last = {-1};
	ctx.waitfor(() -> {
		int k = ctx.gobs(near(ctx)).size();
		boolean same = (k == last[0]);
		last[0] = k;
		return(same);
	    }, 3000);
    }

    /* Within R tiles of the character. */
    private static Predicate<Gob> near(BotContext ctx) {
	Coord2d me = ctx.mypos();
	return(g -> (me != null) && (g.rc.dist(me) <= R * MCache.tilesz.x));
    }

    /* The areas on this map with their tiles, whatever network they are in: "outside every area" means all of them. */
    private static Map<Areas.Area, Area> areatiles(BotContext ctx) {
	Map<Areas.Area, Area> ret = new LinkedHashMap<>();
	for(Areas.Area a : ctx.areas.allunscoped()) {
	    try {
		Area t = a.tiles(ctx.lc);
		if(t != null)
		    ret.put(a, t);
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	}
	return(ret);
    }

    /* The areas object g stands in. */
    private static List<Areas.Area> areasof(Map<Areas.Area, Area> tiles, Gob g) {
	List<Areas.Area> ret = new ArrayList<>();
	Coord tc = BotContext.tileof(g.rc);
	for(Map.Entry<Areas.Area, Area> e : tiles.entrySet()) {
	    if(e.getValue().contains(tc))
		ret.add(e.getKey());
	}
	return(ret);
    }

    /* Containers */

    /*
     * Doesn't belong in s: its Put list doesn't take it at its quality.
     * Water skins and the like are never moved.
     */
    static boolean stray(BotContext ctx, Areas.Area s, WItem w) {
	String nm = BotContext.itemname(w);
	if((nm == null) || keeper(nm))
	    return(false);
	return(!s.putsq(nm, BotContext.q(w)));
    }

    private static boolean keeper(String nm) {
	for(String k : Storing.DEFKEEP) {
	    if(nm.contains(k))
		return(true);
	}
	return(false);
    }

    /*
     * Has the item a home: an area of the network stores it at its quality. Dump-list items and copies
     * below a dump cut-off have none (storing would drop them in a Dumping zone; Tidy never dumps).
     */
    static boolean home(BotContext ctx, String nm, double q) {
	if(DumpList.get().dumps(nm) || DumpList.get().dumpslow(nm, q))
	    return(false);
	return(!ctx.areas.putareas(ctx.lc, nm, q).isEmpty());
    }

    /* The containers round waypoint n, by where they stand: a containers Storage area, or outside every area (key 0). */
    private void containers(BotContext ctx, NavGraph.Node n) throws Exception {
	Map<Areas.Area, Area> tiles = areatiles(ctx);
	Map<Integer, List<Gob>> groups = new LinkedHashMap<>();
	for(Gob g : ctx.gobs(near(ctx).and(BotContext.named(Storing.DEFCONTAINERS)).and(ctx::usable).and(g -> !clean.contains(g.id) && !BotContext.carried(g)))) {
	    List<Areas.Area> in = areasof(tiles, g);
	    if(in.isEmpty()) {
		groups.computeIfAbsent(0, k -> new ArrayList<>()).add(g);
		continue;
	    }
	    for(Areas.Area a : in) {
		if(Areas.KCONTAINERS.equals(Areas.storagekind(a))) {
		    groups.computeIfAbsent(a.id, k -> new ArrayList<>()).add(g);
		    break;
		}
	    }
	}
	/* Filled barrels that don't belong in a Storage area seen from here: reported, never moved. */
	for(Map.Entry<Areas.Area, Area> e : tiles.entrySet()) {
	    if((Areas.storagekind(e.getKey()) != null) && !Areas.KLIFT.equals(Areas.storagekind(e.getKey())) && !Areas.KLIQ.equals(Areas.storagekind(e.getKey())) && barrelsread.add(e.getKey().id))
		wrongbarrels(ctx, e.getKey(), e.getValue());
	}
	for(Map.Entry<Integer, List<Gob>> e : groups.entrySet()) {
	    ctx.check();
	    Areas.Area s = (e.getKey() == 0) ? null : ctx.areas.get(e.getKey());
	    Set<Long> ids = new LinkedHashSet<>();
	    for(Gob g : e.getValue())
		ids.add(g.id);
	    group(ctx, n, s, ids);
	}
    }

    /*
     * One group of containers (those of Storage area s, or with s null those outside every area): takes
     * out what has a home elsewhere, an inventory at a time, and stores it; what had no room after all
     * goes back into the containers it came from and its kind is left alone for the rest of the run.
     */
    private void group(BotContext ctx, NavGraph.Node n, Areas.Area s, Set<Long> ids) throws Exception {
	String where = (s == null) ? "containers outside every area" : s.name;
	Predicate<WItem> wanted = w -> {
	    String nm = BotContext.itemname(w);
	    if((nm == null) || keeper(nm) || noroom.contains(nm))
		return(false);
	    if((s != null) && !stray(ctx, s, w))
		return(false);
	    return(home(ctx, nm, BotContext.q(w)));
	};
	for(int trip = 0; trip < 100; trip++) {
	    ctx.check();
	    /* Items carried before the trip are not the containers'. */
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    Predicate<WItem> taken = w -> !before.contains(w) && (BotContext.itemname(w) != null);
	    /* Where the containers taken from stand, to bring back what found no room. */
	    Map<Long, Loc> from = new LinkedHashMap<>();
	    boolean more = takeout(ctx, ids, wanted, from);
	    if(dry)
		return;
	    int got = units(ctx, taken);
	    if(got <= 0) {
		if(more)
		    ctx.log("Tidy: nothing more could be taken out of %s (inventory full, or the move failed)", where);
		return;
	    }
	    Set<String> names = new TreeSet<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(taken.test(w))
		    names.add(BotContext.itemname(w));
	    }
	    ctx.log("Tidy: taking %d item(s) from %s where they belong: %s", got, where, shorts(names));
	    /* Their own areas only: away=no keeps deposit from swill, the Dumping zone and Overflow. */
	    for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk away=no only=" + String.join(",", names)))
		ctx.mgr().runstep(st);
	    int left = units(ctx, taken);
	    stored += got - left;
	    if(left > 0) {
		Set<String> back = new TreeSet<>();
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(taken.test(w))
			back.add(BotContext.itemname(w));
		}
		noroom.addAll(back);
		ctx.log("Tidy: no room where %s belong%s; putting %d back and leaving the rest of that kind alone", shorts(back), (back.size() == 1) ? "s" : "", left);
		putback(ctx, from, taken);
		int still = units(ctx, taken);
		returned += left - still;
		if(still > 0) {
		    ctx.log("Tidy: %d item(s) didn't fit back and are still carried; stopping this group of containers", still);
		    gonode(ctx, n);
		    return;
		}
	    }
	    /* Back where the containers are in view. */
	    if(!gonode(ctx, n) || !more)
		return;
	}
    }

    /*
     * Moves wanted items from the group's containers into the inventory, nearest container first, until
     * the inventory is full. In a plan-only run only counts them. Returns whether any are left behind.
     */
    private boolean takeout(BotContext ctx, Set<Long> ids, Predicate<WItem> wanted, Map<Long, Loc> from) {
	Set<Long> done = new HashSet<>();
	while(true) {
	    ctx.check();
	    Gob c = ctx.nearest(ctx.gobs(g -> ids.contains(g.id) && !done.contains(g.id) && !clean.contains(g.id) && !FullLooks.looksempty(g)));
	    if(c == null)
		return(false);
	    done.add(c.id);
	    if(!dry && (ctx.freeslots(ctx.maininv()) == 0))
		return(true);
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x)) {
		ctx.log("Tidy: can't get to the container at %s; skipped", c.rc);
		clean.add(c.id);
		continue;
	    }
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		clean.add(c.id);
		continue;
	    }
	    Storing.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());
	    boolean left = false, took = false;
	    for(WItem w : ctx.items(inv)) {
		if(!wanted.test(w))
		    continue;
		if(dry) {
		    String nm = BotContext.itemname(w);
		    plan.merge(Inv.shortname(nm) + "\t-> " + ctx.areas.putareas(ctx.lc, nm, BotContext.q(w)).get(0).name, Math.max(1, BotContext.units(w)), Integer::sum);
		    continue;
		}
		if(ctx.freeslots(ctx.maininv()) == 0) {
		    left = true;
		    break;
		}
		int n0 = ctx.items(ctx.maininv()).size();
		ctx.transfer(w);
		took |= ctx.waitfor(() -> ctx.items(ctx.maininv()).size() != n0, 2000);
	    }
	    if(took)
		from.put(c.id, ctx.lc.loc(c.rc));
	    if(!dry) {
		ctx.sleep(300);
		/* Anything wanted still inside (no room, or the move failed) brings us back. */
		for(WItem w : ctx.items(inv))
		    left |= wanted.test(w);
	    }
	    if(!left) {
		clean.add(c.id);
		/* Only once what doesn't belong is out: a stack is judged by its average quality. */
		if(!dry)
		    StackUp.run(ctx, inv);
	    }
	    ctx.closewait(inv);
	    if(left)
		return(true);
	}
    }

    /* Puts the taken items still carried back into the containers they came out of. */
    private void putback(BotContext ctx, Map<Long, Loc> from, Predicate<WItem> taken) {
	for(Map.Entry<Long, Loc> e : from.entrySet()) {
	    ctx.check();
	    if(units(ctx, taken) <= 0)
		return;
	    Coord2d at = ctx.lc.resolve(e.getValue());
	    Coord2d me = ctx.mypos();
	    if((at == null) || (me == null) || (me.dist(at) > R * MCache.tilesz.x)) {
		if(!ctx.nav.go(e.getValue(), 3 * MCache.tilesz.x))
		    continue;
		settle(ctx);
		at = ctx.lc.resolve(e.getValue());
	    }
	    if(at == null)
		continue;
	    Coord tc = BotContext.tileof(at);
	    Storing.deposit(ctx, Area.sized(tc, Coord.of(1, 1)), taken, Storing.DEFCONTAINERS, null, false);
	}
    }

    /* Filled barrels holding something not on the area's Put list; reported only. */
    private void wrongbarrels(BotContext ctx, Areas.Area s, Area tiles) {
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    if(!Barrels.filled(b))
		continue;
	    String in = Barrels.contents(b);
	    if(in == null)
		continue;
	    boolean ok = false;
	    for(String e : s.put)
		ok |= Surplus.barrelholds(in, Areas.itempat(e));
	    if(!ok) {
		String what = "barrel of " + Inv.shortname(in).replaceFirst("^barrel-", "") + " in " + s.name;
		wrong.add(what);
		ctx.log("Tidy: a %s doesn't belong there (filled barrels are only reported)", what);
	    }
	}
    }

    /* Liftable objects */

    /* The liftable objects Storage areas keeping kind k that still have room, nearest first. */
    private List<Areas.Area> keepers(BotContext ctx, Liftables.Kind k) {
	List<Areas.Area> c = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(Liftables.keeps(a, k) && !fullareas.contains(a.id))
		c.add(a);
	}
	List<Areas.Area> ret = new ArrayList<>();
	while(!c.isEmpty()) {
	    Areas.Area a = ctx.areas.nearest(ctx.lc, c);
	    if(a == null)
		a = c.get(0);
	    ret.add(a);
	    c.remove(a);
	}
	return(ret);
    }

    /* Does any area of the network keep kind k at all? */
    private static boolean kept(BotContext ctx, Liftables.Kind k) {
	for(Areas.Area a : ctx.areas.all()) {
	    if(Liftables.keeps(a, k))
		return(true);
	}
	return(false);
    }

    /* Empty liftable objects of a known kind round waypoint n that stand outside every area: each to its Storage area. */
    private void liftables(BotContext ctx, NavGraph.Node n) {
	while(true) {
	    ctx.check();
	    Map<Areas.Area, Area> tiles = areatiles(ctx);
	    List<Gob> todo = new ArrayList<>();
	    for(Gob g : ctx.gobs(near(ctx).and(ctx::usable).and(g -> !passed.contains(g.id) && !BotContext.carried(g)))) {
		Liftables.Kind k = Liftables.of(g);
		if((k == null) || !areasof(tiles, g).isEmpty())
		    continue;
		if(!kept(ctx, k)) {
		    if(nokeeper.add(k.label))
			ctx.log("Tidy: no liftable objects Storage area in this network keeps %s; they stay where they are", k.label.toLowerCase());
		    continue;
		}
		if(nolift.contains(k.key))
		    continue;
		todo.add(g);
	    }
	    if(todo.isEmpty())
		return;
	    if(dry) {
		for(Gob g : todo) {
		    passed.add(g.id);
		    Liftables.Kind k = Liftables.of(g);
		    plan.merge(k.label + "\t-> " + keepers(ctx, k).get(0).name, 1, Integer::sum);
		}
		return;
	    }
	    Gob g = ctx.nearest(todo);
	    passed.add(g.id);
	    move(ctx, g);
	    /* Back where the others are in view. */
	    if(!gonode(ctx, n))
		return;
	}
    }

    /* Lifts g, carries it to the nearest area keeping its kind and sets it down there; back where it was when none has room. */
    private void move(BotContext ctx, Gob g) {
	Liftables.Kind k = Liftables.of(g);
	String res = BotContext.resname(g);
	long id = g.id;
	Loc was = ctx.lc.loc(g.rc);
	double wasa = g.a;
	double[] fp = LiftDump.footprint(g, res);
	/* Seen from close by: what it holds is drawn on it, so look again before lifting. */
	if(!ctx.approach(g, 2 * MCache.tilesz.x)) {
	    ctx.log("Tidy: can't get to the %s at %s; left", LiftDump.pretty(res), g.rc);
	    return;
	}
	ctx.waitfor(() -> Barrels.loaded(g), 2000);
	if((Liftables.of(g) != k) || BotContext.carried(g)) {
	    ctx.note("Tidy: the %s at %s is in use after all; left", LiftDump.pretty(res), g.rc);
	    return;
	}
	if(!Swill.lift(ctx, g)) {
	    ctx.log("Tidy: couldn't lift the %s at %s; left", LiftDump.pretty(res), g.rc);
	    if(ctx.placing())
		ctx.cancelplace();
	    return;
	}
	for(Areas.Area z : keepers(ctx, k)) {
	    ctx.check();
	    if(ctx.ui.sess.glob.oc.getgob(id) == null)
		return;
	    ctx.note("Tidy: carrying the %s to %s", LiftDump.pretty(res), z.name);
	    boolean ok;
	    try {
		ok = LiftDump.putin(ctx, z, id, res, fp);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Tidy: can't reach %s: %s", z.name, e.getMessage());
		continue;
	    }
	    if(ok) {
		lifted.merge(k.label, 1, Integer::sum);
		return;
	    }
	    ctx.log("Tidy: %s has no room for more", z.name);
	    fullareas.add(z.id);
	}
	/* No room anywhere: back where it was, and that kind is left alone from here on. */
	nolift.add(k.key);
	ctx.log("Tidy: no liftable objects Storage area has room for %s; putting this one back", k.label.toLowerCase());
	Gob o = ctx.ui.sess.glob.oc.getgob(id);
	if((o == null) || !BotContext.carried(o))
	    return;
	Coord2d at = ctx.lc.resolve(was);
	Coord2d me = ctx.mypos();
	if((at == null) || (me == null) || (me.dist(at) > 40 * MCache.tilesz.x)) {
	    ctx.nav.go(was, 3 * MCache.tilesz.x);
	    at = ctx.lc.resolve(was);
	}
	if((at == null) || !Swill.putdown(ctx, o, at, wasa)) {
	    ctx.note("Tidy: couldn't put it back exactly; setting it down here");
	    LiftDump.downhere(ctx, id);
	}
    }

    /* Reports */

    private void summary(BotContext ctx, String net) {
	if(dry) {
	    if(plan.isEmpty())
		ctx.log("Tidy: nothing to move in network %s", net);
	    for(Map.Entry<String, Integer> e : plan.entrySet())
		ctx.log("Tidy: would move %s", e.getKey().replace("\t", " x" + e.getValue() + " "));
	    ctx.log("Tidy: plan only, nothing moved (%d waypoint%s visited%s)", stops, (stops == 1) ? "" : "s", (unreached > 0) ? (", " + unreached + " not reached") : "");
	    return;
	}
	int nl = 0;
	List<String> lp = new ArrayList<>();
	for(Map.Entry<String, Integer> e : lifted.entrySet()) {
	    nl += e.getValue();
	    lp.add(e.getValue() + " " + e.getKey().toLowerCase());
	}
	List<String> lines = new ArrayList<>();
	lines.add(String.format("🧹 **Tidy, network %s**: %d item%s stored where they belong, %d object%s moved to liftable storage%s", net,
				stored, (stored == 1) ? "" : "s", nl, (nl == 1) ? "" : "s", lp.isEmpty() ? "" : (" (" + String.join(", ", lp) + ")")));
	if(unreached > 0)
	    lines.add(unreached + " waypoint" + ((unreached == 1) ? "" : "s") + " couldn't be reached");
	if(!noroom.isEmpty())
	    lines.add("No room where they belong, left in place: " + shorts(noroom));
	if(!nolift.isEmpty() || !nokeeper.isEmpty()) {
	    List<String> l = new ArrayList<>(nokeeper);
	    for(String key : nolift)
		l.add(Liftables.bykey(key).label + " (areas full)");
	    lines.add("Liftable objects left in place: " + String.join(", ", l));
	}
	if(!wrong.isEmpty())
	    lines.add("Filled barrels that don't belong where they stand (not moved): " + String.join(", ", wrong));
	ctx.log("%s", String.join("; ", lines));
	if((stored > 0) || (nl > 0) || (lines.size() > 1))
	    Notify.post("tidy", lines);
    }

    private static int units(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n += Math.max(1, BotContext.units(w));
	return(n);
    }

    private static String shorts(Collection<String> names) {
	List<String> l = new ArrayList<>();
	for(String nm : names)
	    l.add(Inv.shortname(nm));
	return(String.join(", ", l));
    }
}
