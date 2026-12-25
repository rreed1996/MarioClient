package haven.bot;

import haven.*;
import java.util.*;

/*
 * Checks that every waypoint and area is joined to the routes both ways (owner, 2026-12-25). Walking
 * links go both ways, door, stairs, ladder, mine-hole and road links one way, so a part of the routes can
 * be reached with no way back, or left with no way in. The connected part is the largest group of Home's
 * waypoints that can all reach each other; a network with a Charter Secret is reached by thingwall when a
 * Thingwall area is on the routes, and its own largest group is then judged the same way.
 * Works from the saved routes and areas alone: no game is needed (the Scheduler's !connections).
 */
public class NavCheck {
    public static class Result {
	/* What is wrong, one line each; then what is only worth knowing. */
	public final List<String> problems = new ArrayList<>(), notes = new ArrayList<>();
	/* Waypoints cut off or with no links (drawn red), and those joined one way only (orange). */
	public final Set<Integer> cut = new HashSet<>(), oneway = new HashSet<>();
	public int waypoints, areas;

	public String summary() {
	    if(problems.isEmpty())
		return(String.format("All %d waypoints and %d areas are connected both ways", waypoints, areas));
	    return(String.format("%d connection problem%s in %d waypoints and %d areas", problems.size(), (problems.size() == 1) ? "" : "s", waypoints, areas));
	}
    }

    public static Result run(NavGraph g, Areas areas) {
	Map<String, String> secrets = new HashMap<>();
	for(String k : g.networks()) {
	    if(g.secret(k) != null)
		secrets.put(k, g.secret(k));
	}
	return(run(g.nodes(), g.edges(), secrets.keySet(), areas.allunscoped()));
    }

    /* From the saved files, with no game open. */
    public static Result fromfiles() {
	List<String> lines = Store.rawread(NavGraph.SHARED);
	Map<Integer, NavGraph.Node> nodes = new LinkedHashMap<>();
	List<NavGraph.Edge> edges = new ArrayList<>();
	NavGraph.parse(lines, nodes, edges);
	Map<String, String> secrets = new LinkedHashMap<>();
	NavGraph.readsecrets(lines, secrets);
	return(run(nodes.values(), edges, secrets.keySet(), new Areas("").allunscoped()));
    }

    static Result run(Collection<NavGraph.Node> nodelist, List<NavGraph.Edge> edgelist, Set<String> secretnets, List<Areas.Area> areas) {
	Result r = new Result();
	Map<Integer, NavGraph.Node> nodes = new LinkedHashMap<>();
	for(NavGraph.Node n : nodelist)
	    nodes.put(n.id, n);
	r.waypoints = nodes.size();
	r.areas = areas.size();
	Map<Integer, List<Integer>> out = new HashMap<>(), in = new HashMap<>();
	/* The one-way links, for saying how a part is entered or left. */
	List<NavGraph.Edge> doors = new ArrayList<>();
	for(NavGraph.Edge e : edgelist) {
	    if(!nodes.containsKey(e.a) || !nodes.containsKey(e.b) || (e.a == e.b))
		continue;
	    link(out, in, e.a, e.b);
	    if(e.portal)
		doors.add(e);
	    else
		link(out, in, e.b, e.a);
	}
	if(nodes.isEmpty()) {
	    r.notes.add("There are no waypoints yet");
	    areachecks(r, areas, nodes, new HashMap<>());
	    return(r);
	}

	/* Groups of waypoints that can all reach each other. */
	Map<Integer, Integer> comp = new HashMap<>();
	List<List<Integer>> comps = groups(nodes.keySet(), out, in, comp);

	/* The connected part: Home's largest group (any network's when Home is empty). */
	int base = -1;
	for(int pass = 0; (pass < 2) && (base < 0); pass++) {
	    int bn = 0;
	    for(int i = 0; i < comps.size(); i++) {
		int cnt = 0;
		for(int id : comps.get(i)) {
		    if((pass == 1) || nodes.get(id).net().equals(NavGraph.HOME))
			cnt++;
		}
		/* Two as large: the one holding the lowest waypoint number, so every computer and the phone agree. */
		if((cnt > bn) || ((cnt > 0) && (cnt == bn) && (comps.get(i).get(0) < comps.get(base).get(0)))) {
		    bn = cnt;
		    base = i;
		}
	    }
	}
	Set<Integer> anchors = new LinkedHashSet<>();
	anchors.add(base);
	Set<Integer> fw = reach(comps.get(base), out);

	/* Thingwall trips: from a Thingwall area on the routes to every network with a Charter Secret. */
	Map<Integer, String> landing = new HashMap<>();
	boolean tw = false;
	for(Areas.Area a : areas) {
	    if(a.has(Networks.THINGWALL, null) && fw.contains(Arrival.node(a)))
		tw = true;
	}
	for(String net : new TreeSet<>(secretnets)) {
	    int best = -1, bn = 0;
	    for(int i = 0; i < comps.size(); i++) {
		int cnt = 0;
		for(int id : comps.get(i)) {
		    if(nodes.get(id).net().equals(net))
			cnt++;
		}
		if((cnt > bn) || ((cnt > 0) && (cnt == bn) && (comps.get(i).get(0) < comps.get(best).get(0)))) {
		    bn = cnt;
		    best = i;
		}
	    }
	    if(best < 0) {
		r.problems.add(String.format("Network %s has a Charter Secret but no waypoints", net));
	    } else if(!tw) {
		if(!fw.contains(comps.get(best).get(0)))
		    r.problems.add(String.format("Network %s is reached by thingwall, but no Thingwall area is on the connected routes", net));
	    } else if(anchors.add(best)) {
		landing.put(best, net);
		fw.addAll(reach(comps.get(best), out));
		if(!reach(comps.get(best), out).containsAll(comps.get(base)))
		    r.notes.add(String.format("%s (%d waypoints) is reached by thingwall; the way back is travelling home", net, comps.get(best).size()));
	    }
	}
	Set<Integer> start = new HashSet<>();
	for(int a : anchors)
	    start.addAll(comps.get(a));
	Set<Integer> bw = reach(start, in);

	Map<Integer, String> state = new HashMap<>();
	List<Integer> order = new ArrayList<>();
	for(int i = 0; i < comps.size(); i++) {
	    if(!anchors.contains(i))
		order.add(i);
	}
	order.sort((x, y) -> comps.get(y).size() - comps.get(x).size());
	for(int i : order) {
	    List<Integer> c = comps.get(i);
	    Set<Integer> cs = new HashSet<>(c);
	    int first = c.get(0);
	    boolean to = fw.contains(first), from = bw.contains(first);
	    boolean lone = (c.size() == 1) && out.getOrDefault(first, Collections.emptyList()).isEmpty() && in.getOrDefault(first, Collections.emptyList()).isEmpty();
	    String what = (c.size() == 1) ? ("waypoint " + first) : (c.size() + " waypoints");
	    String where = " in " + nets(c, nodes) + near(c, nodes, areas);
	    String ids = (c.size() == 1) ? "" : (" (waypoints " + ids(c) + ")");
	    String st, line;
	    if(lone) {
		st = "has no links";
		line = String.format("No links at all: %s%s", what, where);
	    } else if(to && from) {
		st = "is joined one way only";
		line = String.format("One way through: %s%s can be reached and left, but not by the same way back%s. In: %s. Out: %s", what, where, ids,
				     doorlist(doors, cs, true, nodes), doorlist(doors, cs, false, nodes));
	    } else if(to) {
		st = "can be reached but has no way back";
		line = String.format("No way back: %s%s can be reached, but nothing leads back%s. Way in: %s", what, where, ids, doorlist(doors, cs, true, nodes));
	    } else if(from) {
		st = "can be left but has no way in";
		line = String.format("No way in: %s%s can be left, but nothing leads there%s. Way out: %s", what, where, ids, doorlist(doors, cs, false, nodes));
	    } else {
		st = "is cut off from the routes";
		line = String.format("Cut off: %s%s, no way there or back%s", what, where, ids);
	    }
	    List<String> an = new ArrayList<>();
	    for(Areas.Area a : areas) {
		if(cs.contains(Arrival.node(a)))
		    an.add(a.name);
	    }
	    if(!an.isEmpty())
		line += ". Areas there: " + list(an, 8);
	    r.problems.add(line);
	    ((to || from) && !lone ? r.oneway : r.cut).addAll(c);
	    for(int id : c)
		state.put(id, st);
	}
	areachecks(r, areas, nodes, state);
	return(r);
    }

    /* Areas with no arrival waypoint, or one that is gone. Those on a problem part are named with that part. */
    private static void areachecks(Result r, List<Areas.Area> areas, Map<Integer, NavGraph.Node> nodes, Map<Integer, String> state) {
	List<String> none = new ArrayList<>();
	for(Areas.Area a : areas) {
	    int id = Arrival.node(a);
	    String nm = a.name + (a.folder.isEmpty() ? "" : (" (" + a.folder + ")"));
	    if(id < 0)
		none.add(nm);
	    else if(!nodes.containsKey(id))
		r.problems.add(String.format("Area %s: its arrival waypoint %d is gone. Set it again (Areas window, Set waypoint)", nm, id));
	}
	if(!none.isEmpty())
	    r.problems.add(String.format("No arrival waypoint saved for %d area%s: %s. One is saved when a character is next near, or with Set waypoint",
					 none.size(), (none.size() == 1) ? "" : "s", list(none, 12)));
    }

    private static void link(Map<Integer, List<Integer>> out, Map<Integer, List<Integer>> in, int a, int b) {
	out.computeIfAbsent(a, k -> new ArrayList<>()).add(b);
	in.computeIfAbsent(b, k -> new ArrayList<>()).add(a);
    }

    static Set<Integer> reach(Collection<Integer> from, Map<Integer, List<Integer>> adj) {
	Set<Integer> seen = new HashSet<>(from);
	Deque<Integer> q = new ArrayDeque<>(from);
	while(!q.isEmpty()) {
	    for(int w : adj.getOrDefault(q.poll(), Collections.emptyList())) {
		if(seen.add(w))
		    q.add(w);
	    }
	}
	return(seen);
    }

    /* Strongly connected groups (Kosaraju, no recursion: routes run to thousands of waypoints). */
    static List<List<Integer>> groups(Collection<Integer> ids, Map<Integer, List<Integer>> out, Map<Integer, List<Integer>> in, Map<Integer, Integer> comp) {
	List<Integer> order = new ArrayList<>();
	Set<Integer> seen = new HashSet<>();
	for(int s : ids) {
	    if(!seen.add(s))
		continue;
	    Deque<Integer> st = new ArrayDeque<>();
	    Deque<Iterator<Integer>> its = new ArrayDeque<>();
	    st.push(s);
	    its.push(out.getOrDefault(s, Collections.emptyList()).iterator());
	    while(!st.isEmpty()) {
		Iterator<Integer> it = its.peek();
		boolean down = false;
		while(it.hasNext()) {
		    int w = it.next();
		    if(seen.add(w)) {
			st.push(w);
			its.push(out.getOrDefault(w, Collections.emptyList()).iterator());
			down = true;
			break;
		    }
		}
		if(!down) {
		    order.add(st.pop());
		    its.pop();
		}
	    }
	}
	List<List<Integer>> comps = new ArrayList<>();
	for(int i = order.size() - 1; i >= 0; i--) {
	    int s = order.get(i);
	    if(comp.containsKey(s))
		continue;
	    List<Integer> c = new ArrayList<>();
	    Deque<Integer> st = new ArrayDeque<>();
	    comp.put(s, comps.size());
	    st.push(s);
	    while(!st.isEmpty()) {
		int v = st.pop();
		c.add(v);
		for(int w : in.getOrDefault(v, Collections.emptyList())) {
		    if(!comp.containsKey(w)) {
			comp.put(w, comps.size());
			st.push(w);
		    }
		}
	    }
	    Collections.sort(c);
	    comps.add(c);
	}
	return(comps);
    }

    private static String nets(List<Integer> c, Map<Integer, NavGraph.Node> nodes) {
	Set<String> ns = new LinkedHashSet<>();
	for(int id : c)
	    ns.add(nodes.get(id).net());
	return(String.join(", ", ns));
    }

    private static String ids(List<Integer> c) {
	List<String> l = new ArrayList<>();
	for(int id : c)
	    l.add(String.valueOf(id));
	return(list(l, 4));
    }

    private static String list(List<String> l, int max) {
	if(l.size() <= max)
	    return(String.join(", ", l));
	return(String.join(", ", l.subList(0, max)) + " and " + (l.size() - max) + " more");
    }

    /* The area closest to any of the waypoints, on the same map piece (saved places have no other measure with no game open). */
    private static String near(List<Integer> c, Map<Integer, NavGraph.Node> nodes, List<Areas.Area> areas) {
	Areas.Area best = null;
	double bd = Double.MAX_VALUE;
	for(int id : c) {
	    Locator.Loc l = nodes.get(id).loc;
	    for(Areas.Area a : areas) {
		Locator.Loc ac = a.center();
		if(ac.grid != l.grid)
		    continue;
		double d = ac.off.dist(l.off);
		if(d < bd) {
		    bd = d;
		    best = a;
		}
	    }
	}
	if(best == null)
	    return("");
	return(String.format(" (nearest area: %s, %d tiles)", best.name, Math.round(bd / MCache.tilesz.x)));
    }

    /* The one-way links into (or out of) a group, by what they go through. */
    private static String doorlist(List<NavGraph.Edge> doors, Set<Integer> group, boolean into, Map<Integer, NavGraph.Node> nodes) {
	List<String> l = new ArrayList<>();
	for(NavGraph.Edge e : doors) {
	    if(into ? (group.contains(e.b) && !group.contains(e.a)) : (group.contains(e.a) && !group.contains(e.b)))
		l.add(String.format("%s from waypoint %d (%s) to %d (%s)", Recorder.shortname(e.gobres), e.a, nodes.get(e.a).net(), e.b, nodes.get(e.b).net()));
	}
	return(l.isEmpty() ? "none found" : list(l, 3));
    }

    /* The whole report as lines, problems first. */
    public static List<String> lines(Result r) {
	List<String> ret = new ArrayList<>();
	ret.add(r.summary());
	ret.addAll(r.problems);
	for(String n : r.notes)
	    ret.add("Note: " + n);
	return(ret);
    }
}
