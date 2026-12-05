package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/**
 * Long-range navigation: gets the character to any saved location,
 * including places outside render range and in other instances (house
 * interiors, cellars, mine levels).
 *
 * Plan: Dijkstra over the route graph from the waypoints near the player
 * to the waypoints near the target, walking edges costed by distance and
 * portal edges by a fixed amount. If the target is in the current map
 * segment and the graph has no route, it falls back to walking straight
 * at it with the pathfinder, which replans as the map loads.
 *
 * Execution: each walk edge uses Walker (local pathfinding, stuck recovery,
 * moving-gob avoidance); each portal edge walks up to the recorded door,
 * right-clicks it (and picks the recorded option), and waits for the
 * position jump and for the new map to load. If an edge fails, it is
 * excluded and the route is replanned from wherever the character is,
 * a few times, before giving up.
 */
public class Navigator {
    public static final double NEAR = 30 * MCache.tilesz.x;
    public static final double PORTALCOST = 100;
    public static final int MAXREPLANS = 3;

    /*
     * Door and stairs steps that led somewhere other than the route data
     * says, this session: never planned through again (owner's run of
     * 2026-12-05: stale records from another computer made a house by the
     * troughs look like a shortcut to the swill area; the bot went in
     * carrying the trough and could not find its way from there).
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
	ctx.note("Travelling to %s over the route graph", target);
	Set<NavGraph.Edge> bad = new HashSet<>();
	for(int attempt = 0; attempt <= MAXREPLANS; attempt++) {
	    ctx.check();
	    Coord2d tc = lc.resolve(target);
	    Coord2d me = ctx.mypos();
	    if((tc != null) && (me != null) && (me.dist(tc) <= tol))
		return(true);
	    List<NavGraph.Edge> route = plan(target, bad);
	    if(route == null) {
		if(tc == null) {
		    ctx.log("Destination is in another area (house, cellar, mine...) and there's no recorded route to it.");
		    return(false);
		}
		return(walker.walk(tc, tol, Collections.emptySet(), 600000) == Walker.Outcome.ARRIVED);
	    }
	    NavGraph.Edge failed = follow(route, target, tol);
	    if(failed == null)
		return(true);
	    bad.add(failed);
	    ctx.log("Route step failed; replanning (%d/%d)", attempt + 1, MAXREPLANS);
	}
	return(false);
    }

    /** Edges to follow; the first entry is a pseudo-edge (a = -1) to the first node. Null if none. */
    private List<NavGraph.Edge> plan(Loc target, Set<NavGraph.Edge> bad) {
	Loc here;
	try {
	    here = lc.here();
	} catch(Loading l) {
	    return(null);
	}
	Collection<NavGraph.Node> nodes = graph.nodes();
	List<NavGraph.Edge> edges = graph.edges();
	Map<Integer, List<NavGraph.Edge>> adj = new HashMap<>();
	for(NavGraph.Edge e : edges) {
	    if(bad.contains(e) || distrusted.contains(e))
		continue;
	    adj.computeIfAbsent(e.a, k -> new ArrayList<>()).add(e);
	    if(!e.portal)
		adj.computeIfAbsent(e.b, k -> new ArrayList<>()).add(new NavGraph.Edge(e.b, e.a));
	}
	Map<Integer, Double> dist = new HashMap<>();
	Map<Integer, NavGraph.Edge> via = new HashMap<>();
	PriorityQueue<Object[]> q = new PriorityQueue<>(Comparator.comparingDouble(o -> (Double)o[0]));
	for(NavGraph.Node n : nodes) {
	    double d = lc.dist(here, n.loc);
	    if(d <= NEAR) {
		dist.put(n.id, d);
		via.put(n.id, new NavGraph.Edge(-1, n.id));
		q.add(new Object[] {d, n.id});
	    }
	}
	if(q.isEmpty()) {
	    ctx.log("No recorded waypoints near you. Record a route starting from here.");
	    return(null);
	}
	Map<Integer, Double> goalcost = new HashMap<>();
	for(NavGraph.Node n : nodes) {
	    double d = lc.dist(n.loc, target);
	    if(d <= NEAR)
		goalcost.put(n.id, d);
	}
	if(goalcost.isEmpty()) {
	    ctx.log("No recorded waypoints near the destination. Record a route that ends there.");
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

    /** Follows a route; returns the edge that failed, or null on success. */
    private NavGraph.Edge follow(List<NavGraph.Edge> route, Loc target, double tol) {
	for(NavGraph.Edge e : route) {
	    ctx.check();
	    if(e.portal) {
		if(!portal(e))
		    return(e);
	    } else {
		NavGraph.Node n = graph.node(e.b);
		if(!walkto(n.loc, MCache.tilesz.x))
		    return(e);
	    }
	}
	return(walkto(target, tol) ? null : route.get(route.size() - 1));
    }

    private boolean walkto(Loc l, double tol) {
	Coord2d c = lc.resolve(l);
	if(c == null) {
	    ctx.log("Waypoint not in current area");
	    return(false);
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
	/* Owner: bots never open or close a gate (base security); an open one is simply walked through. */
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
     * Leaves the place just entered by mistake: right-clicks the nearest
     * door, stairs or ladder (we stand at the one we came through) and
     * waits for the jump back. from: where we stood before going in.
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
