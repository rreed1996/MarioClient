package haven.bot;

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
}
