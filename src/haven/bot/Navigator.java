package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/*
 * Long-range travel: Dijkstra over the route graph, Walker for walk edges,
 * a right-click and a wait for the map change on portal edges. A failed
 * edge is excluded and the route replanned.
 */
public class Navigator {
    public static final double NEAR = 30 * MCache.tilesz.x;
    /* Waypoints this close count as joined. */
    public static final double JOIN = 4 * MCache.tilesz.x;
    /* How many of the nearest waypoints are tried as the way onto the routes. */
    public static final int STARTS = 8;
    public static final double PORTALCOST = 100;
    public static final int MAXREPLANS = 3;

    /*
     * Portal steps that led somewhere else than recorded. Not used again this
     * session.
     */
    private static final Set<NavGraph.Edge> distrusted = Collections.synchronizedSet(new HashSet<>());

    private final BotContext ctx;
    private final Locator lc;
    private final NavGraph graph;
    private final Walker walker;

    public Navigator(BotContext ctx, Locator lc, NavGraph graph, Walker walker) {
	this.ctx = ctx; this.lc = lc; this.graph = graph; this.walker = walker;
    }

    public boolean go(String placename, double tol) {
	NavGraph.Node n = graph.named(placename);
	if(n == null) {
	    ctx.log("No saved place named \"%s\"", placename);
	    return(false);
	}
	return(go(n.loc, tol));
    }

    public boolean go(Loc target, double tol) {
	return(go(target, tol, null));
    }

    /*
     * The same into an area (its tiles, when loaded): arrived, and a waypoint ending a route, only when
     * the pathfinder can walk to the area's own edge from there, not just near it in a straight line
     * (owner: a palisade wall between the last waypoint and the area).
     */
    public boolean go(Loc target, double tol, java.util.function.Supplier<haven.Area> area) {
	return(go(target, tol, area, -1));
    }

    /* arrival: the area's arrival waypoint (Arrival), where the route ends when it can; -1 for none. */
    public boolean go(Loc target, double tol, java.util.function.Supplier<haven.Area> area, int arrival) {
    	try(Timing.Span t = Timing.begin("travelling")) {
    	    this.area = area;
    	    this.arrival = arrival;
	    Danger.Watch w = ctx.watch;
	    if(w != null)
		w.travel++;
    	    try {
    		boolean ok = go0(target, tol);
		if(!ok)
		    gaveup();
		return(ok);
    	    } finally {
		if(w != null)
		    w.travel--;
    		this.area = null;
    		this.arrival = -1;
    	    }
    	}
    }

    private int arrival = -1;

    /*
     * The Travel Weariness (percent) the roads on the way from here to area z cost, as far as known; 0 with
     * no road on the way or no route from here. Only plans, walks nowhere.
     */
    public double roadneed(Areas.Area z) {
	int prev = arrival;
	arrival = Arrival.node(z);
	try {
	    List<NavGraph.Edge> route = plan(z.center(), Collections.emptySet(), 3 * MCache.tilesz.x);
	    return((route == null) ? 0 : Travel.roadneed(route));
	} finally {
	    arrival = prev;
	}
    }

    private java.util.function.Supplier<haven.Area> area = null;

    /* Close enough to step from here onto the area's edge: within this of the edge point nearest. */
    static final double EDGEREACH = MCache.tilesz.x / 2;

    /* The arrival waypoint of the area the character is in or at the edge of (within 2 tiles), the nearest such area. */
    private NavGraph.Node departure(Coord2d me) {
	return(departure(me, 2 * MCache.tilesz.x));
    }

    /*
     * The same within r of an area's edge (owner: an area's edge counts like waypoints for finding the way back).
     * Only the area the job works in (owner, 2026-12-19): the arrival waypoint is for getting back onto the
     * network from a big area while working it, never for routes that only pass near some other area.
     */
    private NavGraph.Node departure(Coord2d me, double r) {
	if((me == null) || (ctx.workarea == null))
	    return(null);
	NavGraph.Node best = null;
	double bd = r;
	for(Areas.Area z : Collections.singletonList(ctx.workarea)) {
	    NavGraph.Node n = graph.node(Arrival.node(z));
	    if(n == null)
		continue;
	    haven.Area t;
	    try {
		t = z.tiles(lc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(t == null)
		continue;
	    double d = me.dist(edgepoint(t, me));
	    if(d <= bd) {
		bd = d;
		best = n;
	    }
	}
	return(best);
    }

    /* The point of area a's rectangle nearest p, in world units. */
    static Coord2d edgepoint(haven.Area a, Coord2d p) {
	double t = MCache.tilesz.x;
	return(Coord2d.of(Math.max(a.ul.x * t, Math.min(a.br.x * t, p.x)), Math.max(a.ul.y * t, Math.min(a.br.y * t, p.y))));
    }

    private haven.Area areanow() {
	try {
	    return((area == null) ? null : area.get());
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    /* Within tol of tc, and, going into an area, with a walk from here to its edge. */
    /* At the destination area's arrival waypoint (within a tile). */
    private boolean atarrival(Coord2d me) {
	NavGraph.Node n = (arrival < 0) ? null : graph.node(arrival);
	if((n == null) || (me == null))
	    return(false);
	try {
	    Coord2d c = lc.resolve(n.loc);
	    return((c != null) && (me.dist(c) <= MCache.tilesz.x));
	} catch(RuntimeException e) {
	    return(false);
	}
    }

    private boolean arrived(Coord2d me, Coord2d tc, double tol) {
	if(atarrival(me))
	    return(true);
	if((tc == null) || (me == null) || (me.dist(tc) > tol))
	    return(false);
	haven.Area a = areanow();
	if(a == null)
	    return(true);
	return(!Double.isInfinite(ctx.pf.length(me, edgepoint(a, me), EDGEREACH)));
    }

    /* Set by plan: waypoints were near, but none could be walked to. */
    private boolean walledin = false;

    /*
     * Gave up getting somewhere: a picture of the game to Discord, so what
     * blocked it can be seen (owner, 2026-12-18). At most once per 30 minutes.
     */
    private void gaveup() {
	try {
	    BotManager m = ctx.mgr();
	    String job = (m == null) ? null : m.currentjob();
	    String ln = (m == null) ? null : m.lastline();
	    Notify.alertpic("gaveup-route", ctx.gui.ui, "A bot gave up getting somewhere%s. Last log line: %s",
			    (job == null) ? "" : (" (job: " + job + ")"), (ln == null) ? "?" : ln);
	} catch(RuntimeException e) {
	}
    }

    private boolean go0(Loc target, double tol) {
	ctx.note("Travelling to %s over the route graph", target);
	Set<NavGraph.Edge> bad = new HashSet<>();
	boolean homed = false;
	for(int attempt = 0; attempt <= MAXREPLANS; attempt++) {
	    ctx.check();
	    Coord2d tc = lc.resolve(target);
	    Coord2d me = ctx.mypos();
	    if(arrived(me, tc, tol))
		return(true);
	    walledin = false;
	    List<NavGraph.Edge> route = plan(target, bad, tol);
	    if(route == null) {
		boolean ok;
		if(tc == null) {
		    ctx.log("Destination is in another area (house, cellar, mine...) and there's no recorded route to it.");
		    ok = false;
		} else if(ctx.routesonly) {
		    ctx.log("Route: the recorded routes don't connect to the destination; not walking straight there");
		    ok = false;
		} else {
		    ok = walker.walk(tc, tol, Collections.emptySet(), 600000) == Walker.Outcome.ARRIVED;
		}
		/*
		 * Walled in: waypoints were near but none could be walked to (a wall going on past what
		 * is loaded). Travel home, where waypoints ring the hearth fire, and plan again from there,
		 * once (owner, 2026-12-11).
		 */
		if(!ok && walledin && !homed) {
		    homed = true;
		    ctx.log("No waypoint can be walked to from here; travelling home to plan again from there");
		    if(Travel.home(ctx)) {
			attempt--;
			continue;
		    }
		    ctx.log("Travelling home didn't move the character");
		}
		return(ok);
	    }
	    Travel.checkroads(ctx, route);
	    NavGraph.Edge failed = follow(route, target, tol);
	    /* At the end, but with no walk onto the area (a wall between): that last leg is out; plan again. */
	    if((failed == null) && !arrived(ctx.mypos(), lc.resolve(target), tol))
		failed = route.get(route.size() - 1);
	    if(failed == null)
		return(true);
	    bad.add(failed);
	    if(attempt < MAXREPLANS)
		ctx.log("Route step failed; replanning (%d/%d)", attempt + 1, MAXREPLANS);
	}
	return(false);
    }

    /* Edges to follow; the first entry is a pseudo-edge (a = -1) to the first node. Null if none. */
    private List<NavGraph.Edge> plan(Loc target, Set<NavGraph.Edge> bad, double tol) {
	List<NavGraph.Edge> route = plan(target, bad, tol, true);
	/*
	 * The work area's arrival waypoint leads nowhere (a waypoint set by hand that no link joins to
	 * the routes): the way is looked for from the waypoints near the character instead.
	 */
	if((route == null) && (departure(ctx.mypos()) != null)) {
	    route = plan(target, bad, tol, false);
	    if(route != null)
		ctx.log("Routes: no way on from this area's arrival waypoint; going by the waypoints nearby instead");
	}
	return(route);
    }

    private List<NavGraph.Edge> plan(Loc target, Set<NavGraph.Edge> bad, double tol, boolean usedep) {
	Loc here;
	try {
	    here = lc.here();
	} catch(Loading l) {
	    return(null);
	}
	Waypoints.joinonce(lc, graph);
	Collection<NavGraph.Node> nodes = ctx.navnodes();
	Set<Integer> usable = new HashSet<>();
	for(NavGraph.Node n : nodes)
	    usable.add(n.id);
	List<NavGraph.Edge> edges = graph.edges();
	Map<Integer, List<NavGraph.Edge>> adj = new HashMap<>();
	for(NavGraph.Edge e : edges) {
	    if(bad.contains(e) || distrusted.contains(e))
		continue;
	    /* A job kept to its networks walks only their waypoints. */
	    if(!usable.contains(e.a) || !usable.contains(e.b))
		continue;
	    adj.computeIfAbsent(e.a, k -> new ArrayList<>()).add(e);
	    if(!e.portal)
		adj.computeIfAbsent(e.b, k -> new ArrayList<>()).add(new NavGraph.Edge(e.b, e.a));
	}
	Map<Integer, Double> dist = new HashMap<>();
	Map<Integer, NavGraph.Edge> via = new HashMap<>();
	PriorityQueue<Object[]> q = new PriorityQueue<>(Comparator.comparingDouble(o -> (Double)o[0]));
	/*
	 * Where to join the routes: the nearest loaded waypoints (up to STARTS)
	 * the pathfinder can really walk to, by that walk's length; one behind a
	 * fence or wall is passed over. With none loaded, the straight distance.
	 */
	/* Leaving an area (inside it or at its edge): its arrival waypoint first, when it can be walked to (owner). */
	Coord2d me0 = ctx.mypos();
	NavGraph.Node dep = usedep ? departure(me0) : null;
	if(dep != null) {
	    try {
		Coord2d rc = lc.resolve(dep.loc);
		double d = (rc == null) ? Double.POSITIVE_INFINITY : ctx.pathlen(me0, rc);
		if(!Double.isInfinite(d)) {
		    dist.put(dep.id, d);
		    via.put(dep.id, new NavGraph.Edge(-1, dep.id));
		    q.add(new Object[] {d, dep.id});
		}
	    } catch(RuntimeException e) {
	    }
	}
	List<NavGraph.Node> near = new ArrayList<>();
	Map<Integer, Double> sd = new HashMap<>();
	for(NavGraph.Node n : (q.isEmpty() ? nodes : Collections.<NavGraph.Node>emptyList())) {
	    double d = lc.dist(here, n.loc);
	    if(d <= NEAR) {
		near.add(n);
		sd.put(n.id, d);
	    }
	}
	/*
	 * No waypoint near, but in or near an area (a big one, its middle far from any waypoint): its arrival
	 * waypoint is where the routes are joined (owner, 2026-12-18).
	 */
	if(q.isEmpty() && near.isEmpty()) {
	    NavGraph.Node far = usedep ? departure(me0, NEAR) : null;
	    if(far != null) {
		try {
		    Coord2d rc = lc.resolve(far.loc);
		    double d = (rc == null) ? Double.POSITIVE_INFINITY : ctx.pathlen(me0, rc);
		    if(Double.isInfinite(d) && (rc != null))
			d = me0.dist(rc);
		    if(!Double.isInfinite(d)) {
			ctx.log("Route: no waypoint near; joining the routes at the arrival waypoint of the area here");
			dist.put(far.id, d);
			via.put(far.id, new NavGraph.Edge(-1, far.id));
			q.add(new Object[] {d, far.id});
		    }
		} catch(RuntimeException e) {
		}
	    }
	}
	near.sort(Comparator.comparingDouble(n -> sd.get(n.id)));
	Coord2d me = ctx.mypos();
	int checked = 0;
	for(NavGraph.Node n : near) {
	    Coord2d rc = (me == null) ? null : lc.resolve(n.loc);
	    if(rc == null)
		continue;
	    if(checked++ >= STARTS)
		break;
	    double d = ctx.pathlen(me, rc);
	    if(Double.isInfinite(d))
		continue;
	    dist.put(n.id, d);
	    via.put(n.id, new NavGraph.Edge(-1, n.id));
	    q.add(new Object[] {d, n.id});
	}
	if(q.isEmpty() && (checked > 0)) {
	    walledin = true;
	    ctx.log("No recorded waypoint can be walked to from here (fences or walls in the way)");
	    return(null);
	}
	if(checked == 0) {
	    for(NavGraph.Node n : near) {
		dist.put(n.id, sd.get(n.id));
		via.put(n.id, new NavGraph.Edge(-1, n.id));
		q.add(new Object[] {sd.get(n.id), n.id});
	    }
	}
	if(q.isEmpty()) {
	    /* Not an error: go() walks straight there when it can (a quiet note, no chat line). */
	    ctx.note("No recorded waypoints near here; walking straight there");
	    return(null);
	}
	boolean[] walled = {false};
	haven.Area ar = areanow();
	Map<Integer, Double> goalcost = ends(lc, nodes, target, ctx.pf, walled, tol, ar);
	/* No waypoint walks onto the area's edge (a fenced pen, gates are never opened): as before, near it. */
	if(goalcost.isEmpty() && (ar != null)) {
	    walled[0] = false;
	    goalcost = ends(lc, nodes, target, ctx.pf, walled, tol, null);
	    area = null;
	}
	/* The area's arrival waypoint first, whenever a route reaches it; the others only when none does. */
	if((arrival >= 0) && (graph.node(arrival) != null)) {
	    Map<Integer, Double> g2 = new HashMap<>();
	    for(Map.Entry<Integer, Double> e : goalcost.entrySet())
		g2.put(e.getKey(), e.getValue() + 100000);
	    g2.put(arrival, 0.0);
	    goalcost = g2;
	}
	if(goalcost.isEmpty()) {
	    ctx.log(walled[0] ? "No recorded waypoint near the destination can walk into it (fences or walls in the way). Record a leg that ends inside."
		    : "No recorded waypoints near the destination. Record a route that ends there.");
	    return(null);
	}
	int bestgoal = -1;
	double bestcost = Double.MAX_VALUE;
	Set<Integer> done = new HashSet<>();
	while(!q.isEmpty()) {
	    Object[] cur = q.poll();
	    double cd = (Double)cur[0];
	    int id = (Integer)cur[1];
	    if(!done.add(id))
		continue;
	    if(cd >= bestcost)
		break;
	    Double gc = goalcost.get(id);
	    if((gc != null) && (cd + gc < bestcost)) {
		bestcost = cd + gc;
		bestgoal = id;
	    }
	    for(NavGraph.Edge e : adj.getOrDefault(id, Collections.emptyList())) {
		double w;
		if(e.portal) {
		    w = PORTALCOST;
		} else {
		    NavGraph.Node a = graph.node(e.a), b = graph.node(e.b);
		    if((a == null) || (b == null))
			continue;
		    w = lc.dist(a.loc, b.loc);
		    if(Double.isInfinite(w))
			w = 500; /* Segments not linked in the minimap; still walkable as recorded. */
		}
		double nd = cd + w;
		if(nd < dist.getOrDefault(e.b, Double.MAX_VALUE)) {
		    dist.put(e.b, nd);
		    via.put(e.b, e);
		    q.add(new Object[] {nd, e.b});
		}
	    }
	}
	if(bestgoal < 0) {
	    ctx.log("Recorded routes don't connect here to the destination (missing a door/stairs crossing?).");
	    gap(done, goalcost.keySet(), adj);
	    return(null);
	}
	LinkedList<NavGraph.Edge> route = new LinkedList<>();
	for(NavGraph.Edge e = via.get(bestgoal); ; e = via.get(e.a)) {
	    route.addFirst(e);
	    if(e.a < 0)
		break;
	}
	return(route);
    }

    /*
     * Says where the routes break: the closest pair of waypoints between the
     * part reached from here and the part around the destination, so a leg
     * recorded between them joins the two.
     */
    private void gap(Set<Integer> reached, Set<Integer> goals, Map<Integer, List<NavGraph.Edge>> adj) {
	Set<Integer> far = new HashSet<>();
	Deque<Integer> todo = new ArrayDeque<>(goals);
	while(!todo.isEmpty()) {
	    int id = todo.poll();
	    if(!far.add(id))
		continue;
	    for(NavGraph.Edge e : adj.getOrDefault(id, Collections.emptyList()))
		todo.add(e.b);
	}
	NavGraph.Node ba = null, bb = null;
	double bd = Double.MAX_VALUE;
	for(int a : reached) {
	    NavGraph.Node na = graph.node(a);
	    if(na == null)
		continue;
	    for(int b : far) {
		NavGraph.Node nb = graph.node(b);
		if(nb == null)
		    continue;
		double d;
		try {
		    d = lc.dist(na.loc, nb.loc);
		} catch(RuntimeException e) {
		    continue;
		}
		if(d < bd) {
		    bd = d;
		    ba = na;
		    bb = nb;
		}
	    }
	}
	if(ba == null) {
	    ctx.log("Routes: the waypoints near here (%d) and near the destination (%d) can't be measured against each other (another place, or the map isn't loaded there)", reached.size(), far.size());
	    return;
	}
	ctx.log("Routes: the part reached from here (%d waypoints) and the part around the destination (%d) come closest at %s and %s, %.0f tiles apart: record a leg between those two spots",
		reached.size(), far.size(), where(ba.loc), where(bb.loc), bd / MCache.tilesz.x);
    }

    /* A waypoint's place for the log: world coordinates if loaded, else its saved location. */
    private String where(Loc l) {
	try {
	    Coord2d c = lc.resolve(l);
	    if(c != null)
		return(String.format("(%.0f, %.0f)", c.x, c.y));
	} catch(RuntimeException e) {
	}
	return(l.encode());
    }

    /*
     * The waypoints a route to target may end at, with what the rest of the
     * way costs: when the destination and the waypoints near it are loaded, the
     * nearest (up to STARTS) the pathfinder can walk from into it, by that
     * walk; else every waypoint within NEAR by the straight distance. walled[0]
     * is set when some were tried and none could walk there.
     */
    public static Map<Integer, Double> ends(Locator lc, Collection<NavGraph.Node> nodes, Loc target, Pathfinder pf, boolean[] walled) {
	return(ends(lc, nodes, target, pf, walled, 3 * MCache.tilesz.x));
    }

    /* The same, a waypoint counting when its walk comes within reach of target (an area's near edge, see BotContext.arrive). */
    public static Map<Integer, Double> ends(Locator lc, Collection<NavGraph.Node> nodes, Loc target, Pathfinder pf, boolean[] walled, double reach) {
	return(ends(lc, nodes, target, pf, walled, reach, null));
    }

    /* With the area's tiles: a waypoint counts only when its walk reaches the area's edge (see go). */
    public static Map<Integer, Double> ends(Locator lc, Collection<NavGraph.Node> nodes, Loc target, Pathfinder pf, boolean[] walled, double reach, haven.Area area) {
	Map<Integer, Double> ret = new HashMap<>();
	List<NavGraph.Node> near = new ArrayList<>();
	Map<Integer, Double> sd = new HashMap<>();
	for(NavGraph.Node n : nodes) {
	    double d;
	    try {
		d = lc.dist(n.loc, target);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(d <= NEAR) {
		near.add(n);
		sd.put(n.id, d);
	    }
	}
	near.sort(Comparator.comparingDouble(n -> sd.get(n.id)));
	Coord2d tc = null;
	try {
	    tc = lc.resolve(target);
	} catch(RuntimeException e) {
	}
	int checked = 0;
	if((tc != null) && (pf != null)) {
	    for(NavGraph.Node n : near) {
		Coord2d rc;
		try {
		    rc = lc.resolve(n.loc);
		} catch(RuntimeException e) {
		    rc = null;
		}
		if(rc == null)
		    continue;
		if(checked++ >= STARTS)
		    break;
		double d = (area != null) ? pf.length(rc, edgepoint(area, rc), EDGEREACH) : pf.length(rc, tc, Math.max(3 * MCache.tilesz.x, reach));
		if(!Double.isInfinite(d))
		    ret.put(n.id, d);
	    }
	}
	if(checked == 0) {
	    for(NavGraph.Node n : near)
		ret.put(n.id, sd.get(n.id));
	} else if(ret.isEmpty() && (walled != null)) {
	    walled[0] = true;
	}
	return(ret);
    }

    /*
     * Follows a route; returns the edge that failed, or null on success. In a network flagged for dangerous
     * animals each leg keeps away from them (Keepaway.leg), and goes on from the waypoint it got to.
     */
    private NavGraph.Edge follow(List<NavGraph.Edge> route, Loc target, double tol) {
	for(int i = 0; i < route.size(); i++) {
	    NavGraph.Edge e = route.get(i);
	    ctx.check();
	    if(e.portal) {
		if(!portal(e))
		    return(e);
		continue;
	    }
	    NavGraph.Node n = graph.node(e.b);
	    if(Danger.active(ctx)) {
		List<Coord2d> ahead = ahead(route, i, target);
		if(!ahead.isEmpty()) {
		    boolean end = last(route, i, ahead);
		    int k = Keepaway.leg(ctx, ahead, end ? tol : MCache.tilesz.x);
		    if(k < 0)
			return(e);
		    if((k >= ahead.size() - 1) && end)
			return(null);	/* past the animals at the destination itself */
		    i += k;
		    continue;
		}
	    }
	    if(!walkto(n.loc, MCache.tilesz.x))
		return(e);
	}
	/* The area's arrival waypoint is where travel ends (owner); a fenced pen's middle can't be walked to. */
	if(atarrival(ctx.mypos()))
	    return(null);
	if(Danger.active(ctx)) {
	    Coord2d tc = lc.resolve(target);
	    if(tc == null)
		return(route.get(route.size() - 1));
	    return((Keepaway.leg(ctx, Collections.singletonList(tc), tol) >= 0) ? null : route.get(route.size() - 1));
	}
	return(walkto(target, tol) ? null : route.get(route.size() - 1));
    }

    /*
     * Where a circle may rejoin the route from leg i: the waypoints of the walked legs from i on, up to a
     * door or stairs step, then the destination when no such step comes first.
     */
    private List<Coord2d> ahead(List<NavGraph.Edge> route, int i, Loc target) {
	List<Coord2d> ret = new ArrayList<>();
	for(int j = i; j < route.size(); j++) {
	    NavGraph.Edge e = route.get(j);
	    if(e.portal)
		return(ret);
	    NavGraph.Node n = graph.node(e.b);
	    Coord2d c = (n == null) ? null : lc.resolve(n.loc);
	    if(c == null)
		return(ret);
	    ret.add(c);
	}
	Coord2d tc = lc.resolve(target);
	if(tc != null)
	    ret.add(tc);
	return(ret);
    }

    /* Is the last point of ahead the destination (no door step or unloaded waypoint cut it short)? */
    private boolean last(List<NavGraph.Edge> route, int i, List<Coord2d> ahead) {
	return(ahead.size() == route.size() - i + 1);
    }

    private boolean walkto(Loc l, double tol) {
	Coord2d c = lc.resolve(l);
	if(c == null) {
	    ctx.log("Waypoint not in current area");
	    return(false);
	}
	/* A closed gate across the leg (also the last bit to the destination): opened, walked through, closed behind. */
	Coord2d me = ctx.mypos();
	if(me != null) {
	    String why = Gates.through(ctx, me, c);
	    if(why != null) {
		ctx.log("Route: %s", why);
		return(false);
	    }
	}
	return(walker.walk(c, tol, Collections.emptySet(), 300000) == Walker.Outcome.ARRIVED);
    }

    private boolean portal(NavGraph.Edge e) {
	Coord2d pc = lc.resolve(e.gobloc);
	if(pc == null)
	    return(false);
	Gob door = null;
	double bd = 15;
	for(Gob g : ctx.gobs(BotContext.named(e.gobres))) {
	    double d = g.rc.dist(pc);
	    if(d < bd) {bd = d; door = g;}
	}
	if(door == null) {
	    /* Walk closer so it loads, then look again. */
	    walker.walk(pc, 3 * MCache.tilesz.x, Collections.emptySet(), 120000);
	    for(Gob g : ctx.gobs(BotContext.named(e.gobres))) {
		double d = g.rc.dist(pc);
		if(d < bd) {bd = d; door = g;}
	    }
	    if(door == null) {
		ctx.log("Portal %s not found", e.gobres);
		return(false);
	    }
	}
	/* A road: the milestone's Travel, then the cost check (Travel.road). */
	if(e.gobres.startsWith(GameFacts.s("dir.milestone"))) {
	    walker.walk(door.rc, 2.5 * MCache.tilesz.x, Collections.emptySet(), 120000);
	    Travel.road(ctx, door);
	    if(!arrived(e)) {
		ctx.log("Route: the road from %s did not lead to waypoint %d", e.gobloc, e.b);
		return(false);
	    }
	    return(true);
	}
	/* A gate clicked while recording: gates across a leg are handled by Gates, not as steps. */
	if(Pathfinder.isgate(e.gobres)) {
	    ctx.log("Route: %s is a gate; bots never open or close gates (re-record this route without clicking it)", e.gobres);
	    return(false);
	}
	final Gob dg = door;
	/* Where to click: the recorded spot on the gob (a house's door), else its center. */
	Coord2d clickc = (e.clickoff != null) ? dg.rc.add(e.clickoff.rot(dg.a)) : dg.rc;
	/* Get close; the server walks the last bit itself when we click. */
	walker.walk(clickc, 2.5 * MCache.tilesz.x, Collections.emptySet(), 120000);
	for(int tries = 0; tries < 3; tries++) {
	    Coord2d before = ctx.mypos();
	    long segbefore = lc.cursegment();
	    if(e.clickoff != null)
		ctx.clickgobpart(dg, 3, clickc, e.ovflag, e.olid, e.mesh);
	    else
		ctx.rclick(dg);
	    if((e.opt != null) && !ctx.choose(e.opt, 3000))
		continue;
	    boolean jumped = ctx.waitfor(() -> {
		    Coord2d now = ctx.mypos();
		    long sg = lc.cursegment();
		    return((now != null) && (before != null) &&
			   ((now.dist(before) > Recorder.JUMP) || ((sg >= 0) && (segbefore >= 0) && (sg != segbefore))));
		}, 20000);
	    if(jumped) {
		/* Let the new area load before planning in it. */
		ctx.waitfor(() -> {Coord2d now = ctx.mypos(); return((now != null) && lc.loaded(now));}, 15000);
		ctx.sleep(1000);
		/* Is this where the route says the step leads? If not, the route
		 * data is wrong: don't wander on from an unknown place; go back
		 * out the way we came and never use this step again. */
		if(!arrived(e)) {
		    distrusted.add(e);
		    String msg = String.format("Route: going through %s did not lead where the recorded route says (waypoint %d). That step is not used again this session; the route data needs fixing (re-record it, or remove the wrong step)", e.gobres, e.b);
		    ctx.log("%s", msg);
		    Notify.alert("route-" + e.a + "-" + e.b, "%s", msg);
		    if(backout(before))
			ctx.log("Route: went back out; planning another way");
		    else
			ctx.log("Route: could not get back out; the character is inside");
		    return(false);
		}
		return(true);
	    }
	}
	ctx.log("Going through %s did not work", e.gobres);
	return(false);
    }

    /* After a jump through e: is the waypoint it leads to in this place, and near? */
    private boolean arrived(NavGraph.Edge e) {
	NavGraph.Node nb = graph.node(e.b);
	if(nb == null)
	    return(false);
	for(int i = 0; i < 6; i++) {
	    Coord2d c = lc.resolve(nb.loc), me = ctx.mypos();
	    if((c != null) && (me != null))
		return(me.dist(c) <= NEAR);
	    ctx.sleep(500);	/* the map of the new place may still be arriving */
	}
	return(false);
    }

    /*
     * Goes back out through the nearest door, stairs or ladder and waits for
     * the jump. from: position before going in.
     */
    private boolean backout(Coord2d from) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(false);
	Gob exit = null;
	double bd = 8 * MCache.tilesz.x;
	for(Gob g : ctx.gobs(g -> {String n = BotContext.resname(g); return((n != null) && GobView.isdoor(n) && !Pathfinder.isgate(n));})) {
	    double d = g.rc.dist(me);
	    if(d < bd) {bd = d; exit = g;}
	}
	if(exit == null)
	    return(false);
	final Gob eg = exit;
	for(int tries = 0; tries < 2; tries++) {
	    Coord2d before = ctx.mypos();
	    long segbefore = lc.cursegment();
	    ctx.rclick(eg);
	    boolean jumped = ctx.waitfor(() -> {
		    Coord2d now = ctx.mypos();
		    long sg = lc.cursegment();
		    return((now != null) && (before != null) &&
			   ((now.dist(before) > Recorder.JUMP) || ((sg >= 0) && (segbefore >= 0) && (sg != segbefore))));
		}, 20000);
	    if(jumped) {
		ctx.waitfor(() -> {Coord2d now = ctx.mypos(); return((now != null) && lc.loaded(now));}, 15000);
		ctx.sleep(1000);
		return(true);
	    }
	}
	return(false);
    }
}
