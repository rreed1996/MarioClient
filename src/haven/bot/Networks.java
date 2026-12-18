package haven.bot;

import haven.*;
import java.util.*;

/*
 * Which route network an area belongs to: that of its arrival waypoint (set by hand or saved), else that
 * of the waypoint nearest its middle. A job run with net=NAME uses only that network's routes and areas.
 */
public class Networks {
    /* The area's network, or null when there are no waypoints. */
    public static String of(Areas.Area a, NavGraph g, Locator lc) {
	int id = Arrival.node(a);
	NavGraph.Node n = (id > 0) ? g.node(id) : null;
	if(n != null)
	    return(n.net());
	NavGraph.Node best = null;
	double bd = Double.MAX_VALUE;
	for(NavGraph.Node x : g.nodes()) {
	    double d;
	    try {
		d = lc.dist(x.loc, a.center());
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(d < bd) {
		bd = d;
		best = x;
	    }
	}
	return((best == null) ? null : best.net());
    }

    /* The areas test for a job kept to the networks in nets (worked out once per area). */
    public static java.util.function.Predicate<Areas.Area> scope(Collection<String> nets, NavGraph g, Locator lc) {
	Map<Integer, String> memo = new HashMap<>();
	return(a -> nets.contains(memo.computeIfAbsent(a.id, k -> {
			String n = of(a, g, lc);
			return((n == null) ? "" : n);
		    })));
    }

    public static final String THINGWALL = "thingwall";

    /* One step between two networks: a walk link or a door or road across, or a thingwall trip. */
    public static class Hop {
	public final String from, to;
	public final boolean thingwall;
	Hop(String from, String to, boolean thingwall) {this.from = from; this.to = to; this.thingwall = thingwall;}
	public String toString() {return(from + (thingwall ? " -(thingwall)-> " : " -> ") + to);}
    }

    /* Networks holding a Thingwall area. */
    static Set<String> withthingwall(Areas areas, NavGraph g, Locator lc) {
	Set<String> ret = new HashSet<>();
	for(Areas.Area a : areas.allunscoped()) {
	    if(a.has(THINGWALL, null)) {
		String n = of(a, g, lc);
		if(n != null)
		    ret.add(n);
	    }
	}
	return(ret);
    }

    /*
     * The recommended way from network from to network to, fewest hops: links, doors and roads whose
     * two ends are in different networks, and thingwall trips from a network with a Thingwall area to any
     * network with a Charter Secret (walking is preferred). Empty when from == to; null when none.
     */
    public static List<Hop> chain(String from, String to, NavGraph g, Areas areas, Locator lc) {
	if(from.equals(to))
	    return(new ArrayList<>());
	Map<String, Set<String>> walk = new HashMap<>();
	for(NavGraph.Edge e : g.edges()) {
	    NavGraph.Node a = g.node(e.a), b = g.node(e.b);
	    if((a == null) || (b == null) || a.net().equals(b.net()))
		continue;
	    walk.computeIfAbsent(a.net(), k -> new HashSet<>()).add(b.net());
	    if(!e.portal)
		walk.computeIfAbsent(b.net(), k -> new HashSet<>()).add(a.net());
	}
	Set<String> tw = withthingwall(areas, g, lc);
	Map<String, Hop> via = new HashMap<>();
	Deque<String> q = new ArrayDeque<>();
	q.add(from);
	via.put(from, null);
	while(!q.isEmpty()) {
	    String n = q.poll();
	    if(n.equals(to))
		break;
	    for(String m : walk.getOrDefault(n, Collections.emptySet())) {
		if(!via.containsKey(m)) {
		    via.put(m, new Hop(n, m, false));
		    q.add(m);
		}
	    }
	    if(tw.contains(n)) {
		for(String m : g.networks()) {
		    if(!via.containsKey(m) && (g.secret(m) != null)) {
			via.put(m, new Hop(n, m, true));
			q.add(m);
		    }
		}
	    }
	}
	if(!via.containsKey(to))
	    return(null);
	LinkedList<Hop> ret = new LinkedList<>();
	for(String n = to; via.get(n) != null; n = via.get(n).from)
	    ret.addFirst(via.get(n));
	return(ret);
    }

    /*
     * The network of the waypoint nearest the character, within r; with none, that of the area the character
     * is in or within r of the edge of (owner, 2026-12-18: an area's edge counts like waypoints, for big
     * areas whose middle is far from any); null if neither.
     */
    public static String here(BotContext ctx, double r) {
	String w = here0(ctx, r);
	if(w != null)
	    return(w);
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(null);
	Areas.Area best = null;
	double bd = r;
	for(Areas.Area a : ctx.areas.allunscoped()) {
	    haven.Area t;
	    try {
		t = a.tiles(ctx.lc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(t == null)
		continue;
	    double d = me.dist(Navigator.edgepoint(t, me));
	    if(d <= bd) {
		bd = d;
		best = a;
	    }
	}
	return((best == null) ? null : of(best, ctx.graph, ctx.lc));
    }

    private static String here0(BotContext ctx, double r) {
	NavGraph.Node best = null;
	double bd = r;
	Locator.Loc me = ctx.lc.here();
	for(NavGraph.Node n : ctx.graph.nodes()) {
	    double d;
	    try {
		d = ctx.lc.dist(me, n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(d < bd) {
		bd = d;
		best = n;
	    }
	}
	return((best == null) ? null : best.net());
    }

    /*
     * Travels from where the character is to network to along the chain: walking over the networks up to
     * each thingwall, the trip by the destination's Charter Secret, and on. Afterwards the job keeps to to.
     */
    public static void travel(BotContext ctx, String to, List<Hop> chain) {
	boolean was = ctx.routesonly;
	ctx.routesonly = true;
	try(Timing.Span t = Timing.begin("travelling between networks")) {
	    Set<String> run = new LinkedHashSet<>();
	    String start = chain.isEmpty() ? to : chain.get(0).from;
	    run.add(start);
	    for(Hop h : chain) {
		if(!h.thingwall) {
		    run.add(h.to);
		    continue;
		}
		/* Walk to this network's thingwall, then the trip. */
		ctx.nets.clear();
		ctx.nets.addAll(run);
		Areas.Area twa = null;
		for(Areas.Area a : ctx.areas.allunscoped()) {
		    if(a.has(THINGWALL, null) && h.from.equals(of(a, ctx.graph, ctx.lc)))
			twa = a;
		}
		if(twa == null)
		    throw(new IllegalStateException("No Thingwall area in network " + h.from));
		haven.Area tiles = ctx.arrive(twa);
		Gob g = ctx.nearest(ctx.gobs(BotContext.named(GameFacts.s("obj.thingwall")).and(BotContext.inarea(tiles))));
		if(g == null)
		    throw(new IllegalStateException("No thingwall in the area " + twa.name));
		String sc = ctx.graph.secret(h.to);
		Travel.thingwall(ctx, g, sc);
		ctx.log("Travel: arrived by thingwall in %s", h.to);
		run.clear();
		run.add(h.to);
	    }
	    ctx.nets.clear();
	    ctx.nets.addAll(run);
	    /* Onto the destination network: its nearest waypoint. */
	    if(!run.contains(to) || !to.equals(here(ctx, 10 * MCache.tilesz.x))) {
		NavGraph.Node best = null;
		double bd = Double.MAX_VALUE;
		Locator.Loc me = ctx.lc.here();
		for(NavGraph.Node n : ctx.graph.nodes(to)) {
		    double d;
		    try {
			d = ctx.lc.dist(me, n.loc);
		    } catch(RuntimeException e) {
			continue;
		    }
		    if(d < bd) {
			bd = d;
			best = n;
		    }
		}
		if(best == null)
		    throw(new IllegalStateException("Network " + to + " has no waypoints"));
		if(!ctx.nav.go(best.loc, MCache.tilesz.x))
		    throw(new IllegalStateException("Couldn't get onto network " + to + " (are its routes linked to the way there? Show routes with all)"));
	    }
	    ctx.nets.clear();
	    ctx.nets.add(to);
	} finally {
	    ctx.routesonly = was;
	}
    }

    /* A hand-made way (via=A;B;C) as hops: a thingwall trip where two networks have no link between them. */
    public static List<Hop> hops(List<String> nets, NavGraph g) {
	List<Hop> ret = new ArrayList<>();
	Set<String> linked = new HashSet<>();
	for(NavGraph.Edge e : g.edges()) {
	    NavGraph.Node a = g.node(e.a), b = g.node(e.b);
	    if((a != null) && (b != null) && !a.net().equals(b.net())) {
		linked.add(a.net() + "\0" + b.net());
		if(!e.portal)
		    linked.add(b.net() + "\0" + a.net());
	    }
	}
	for(int i = 0; i + 1 < nets.size(); i++)
	    ret.add(new Hop(nets.get(i), nets.get(i + 1), !linked.contains(nets.get(i) + "\0" + nets.get(i + 1))));
	return(ret);
    }

    /*
     * Goes onto network to from wherever the character is: the client's chain, or via (A;B;C, the owner's
     * list, starting with the network the character is in). Any failure on the way: the character travels
     * home, #information says what failed, and the job ends.
     */
    public static void go(BotContext ctx, String to, String via) {
	NavGraph g = ctx.graph;
	if(!g.networks().contains(to))
	    throw(new IllegalArgumentException("No route network called " + to));
	if(to.equals(here(ctx, 10 * MCache.tilesz.x))) {
	    ctx.log("Travel: already in %s", to);
	    ctx.nets.clear();
	    ctx.nets.add(to);
	    return;
	}
	try {
	    String from = here(ctx, 30 * MCache.tilesz.x);
	    List<Hop> chain;
	    if(!via.trim().isEmpty()) {
		List<String> l = new ArrayList<>();
		for(String n : via.split(";")) {
		    if(!n.trim().isEmpty())
			l.add(n.trim());
		}
		if(l.isEmpty() || !l.get(l.size() - 1).equals(to))
		    l.add(to);
		chain = hops(l, g);
	    } else {
		if(from == null) {
		    /* Lost (not near any route): home first, then the way from there. */
		    ctx.log("Travel: no route near; travelling home first");
		    Travel.home(ctx);
		    from = here(ctx, 30 * MCache.tilesz.x);
		    if(from == null)
			throw(new IllegalStateException("No route near home either"));
		}
		chain = chain(from, to, g, ctx.areas, ctx.lc);
		if(chain == null)
		    throw(new IllegalStateException("No way from " + from + " to " + to + " (no link, road or thingwall joins them)"));
	    }
	    ctx.log("Travel: %s", chain.isEmpty() ? to : chain.toString());
	    double need = 0, used = Travel.weariness(ctx);
	    for(Hop h : chain) {
		if(h.thingwall) {
		    double c = Travel.cost("thingwall " + g.secret(h.to));
		    need += Math.max(0, c);
		}
	    }
	    if(used + need >= 100) {
		ctx.mgr().weary = true;
		throw(new IllegalStateException(String.format("Not enough Travel Weariness left for the way to %s: %.1f%% used, about %.1f%% needed", to, used, need)));
	    }
	    travel(ctx, to, chain);
	} catch(BotContext.Stopped | Danger.Cancelled | Danger.Blocked e) {
	    throw(e);
	} catch(RuntimeException e) {
	    ctx.log("Travel to %s failed: %s; travelling home", to, e.getMessage());
	    Notify.info("Travel to %s failed: %s. The character travelled home.", to, e.getMessage());
	    try {
		Travel.home(ctx);
	    } catch(RuntimeException e2) {
		if(e2 instanceof BotContext.Stopped)
		    throw(e2);
	    }
	    throw(e);
	}
    }

    /*
     * Patrol: every waypoint of network net, from the nearest, each time on to the nearest one not yet
     * visited by route length (going back over dead ends), calling at(node) at each. Waypoints that can't be
     * reached are passed over. Returns how many were visited.
     */
    public static int patrol(BotContext ctx, String net, java.util.function.Consumer<NavGraph.Node> at) {
	return(patrol(ctx, net, at, new HashSet<>()));
    }

    /* The same; waypoints dangerous animals kept the character from (Danger.Blocked) are added to blocked. */
    public static int patrol(BotContext ctx, String net, java.util.function.Consumer<NavGraph.Node> at, Set<Integer> blocked) {
	NavGraph g = ctx.graph;
	List<NavGraph.Node> all = g.nodes(net);
	Map<Integer, List<int[]>> adj = new HashMap<>();
	Map<Integer, NavGraph.Node> byid = new HashMap<>();
	for(NavGraph.Node n : all)
	    byid.put(n.id, n);
	for(NavGraph.Edge e : g.edges()) {
	    if(!byid.containsKey(e.a) || !byid.containsKey(e.b))
		continue;
	    adj.computeIfAbsent(e.a, k -> new ArrayList<>()).add(new int[] {e.b});
	    if(!e.portal)
		adj.computeIfAbsent(e.b, k -> new ArrayList<>()).add(new int[] {e.a});
	}
	Set<Integer> done = new HashSet<>(), failed = new HashSet<>();
	Set<String> keep = new LinkedHashSet<>(ctx.nets);
	ctx.nets.clear();
	ctx.nets.add(net);
	int visited = 0;
	try(Timing.Span t = Timing.begin("patrolling")) {
	    NavGraph.Node cur = null;
	    {
		double bd = Double.MAX_VALUE;
		Locator.Loc me = ctx.lc.here();
		for(NavGraph.Node n : all) {
		    double d;
		    try {
			d = ctx.lc.dist(me, n.loc);
		    } catch(RuntimeException e) {
			continue;
		    }
		    if(d < bd) {
			bd = d;
			cur = n;
		    }
		}
	    }
	    while(cur != null) {
		ctx.check();
		boolean got;
		/* A waypoint near an animal in sight is passed over without going: the next one past it is
		 * travelled to, going round the animal on the way. */
		Keepaway.Track near = Keepaway.near(ctx, cur);
		if(near != null) {
		    got = false;
		    blocked.add(cur.id);
		    ctx.log("Patrol: waypoint %d is within %d tiles of a %s; passed over", cur.id, Danger.tiles(), near.kind());
		} else try {
		    got = ctx.nav.go(cur.loc, MCache.tilesz.x);
		} catch(Danger.Blocked b) {
		    got = false;
		    blocked.add(cur.id);
		    ctx.log("Patrol: waypoint %d blocked by animals (%s); passed over", cur.id, b.getMessage());
		}
		if(got) {
		    done.add(cur.id);
		    visited++;
		    at.accept(cur);
		} else {
		    failed.add(cur.id);
		    if(!blocked.contains(cur.id))
			ctx.log("Patrol: couldn't get to waypoint %d; passed over", cur.id);
		}
		/* The nearest waypoint not yet visited, by length along the links. */
		Map<Integer, Double> dist = new HashMap<>();
		PriorityQueue<Object[]> q = new PriorityQueue<>(Comparator.comparingDouble(o -> (Double)o[0]));
		dist.put(cur.id, 0.0);
		q.add(new Object[] {0.0, cur.id});
		NavGraph.Node next = null;
		while(!q.isEmpty()) {
		    Object[] o = q.poll();
		    double d = (Double)o[0];
		    int id = (Integer)o[1];
		    if(d > dist.getOrDefault(id, Double.MAX_VALUE))
			continue;
		    if(!done.contains(id) && !failed.contains(id)) {
			next = byid.get(id);
			break;
		    }
		    for(int[] nb : adj.getOrDefault(id, Collections.emptyList())) {
			double l;
			try {
			    l = ctx.lc.dist(byid.get(id).loc, byid.get(nb[0]).loc);
			} catch(RuntimeException e) {
			    l = 10 * MCache.tilesz.x;
			}
			if(Double.isInfinite(l))
			    l = 10 * MCache.tilesz.x;
			double nd = d + l;
			if(nd < dist.getOrDefault(nb[0], Double.MAX_VALUE)) {
			    dist.put(nb[0], nd);
			    q.add(new Object[] {nd, nb[0]});
			}
		    }
		}
		/* None linked: an unlinked waypoint left, by straight distance. */
		if(next == null) {
		    for(NavGraph.Node n : all) {
			if(!done.contains(n.id) && !failed.contains(n.id)) {
			    next = n;
			    break;
			}
		    }
		}
		cur = next;
	    }
	} finally {
	    ctx.nets.clear();
	    ctx.nets.addAll(keep);
	}
	ctx.log("Patrol: %d of %d waypoints of %s visited", visited, all.size(), net);
	return(visited);
    }
}
