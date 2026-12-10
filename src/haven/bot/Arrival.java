package haven.bot;

import haven.*;
import java.util.*;

/*
 * An area's arrival waypoint ("arrive:ID", or "arrive:ID:hand" when set by hand): where every route
 * into the area ends. Saved from the area's yellow line when the area is loaded, or made by hand where
 * the character stands with "Set waypoint" (owner). A hand-set one is never replaced.
 */
public class Arrival {
    public static final String ROLE = "arrive";

    private static String[] parts(Areas.Area a) {return(parts(a.specs));}

    private static String[] parts(List<String> specs) {
	for(String s : specs) {
	    if(isspec(s)) {
		int c = s.indexOf(':');
		return((c < 0) ? new String[0] : s.substring(c + 1).split(":"));
	    }
	}
	return(null);
    }

    /* The waypoint id, or -1 when none is saved. */
    public static int node(Areas.Area a) {return(node(a.specs));}

    public static int node(List<String> specs) {
	String[] p = parts(specs);
	try {
	    return(((p == null) || (p.length == 0)) ? -1 : Integer.parseInt(p[0].trim()));
	} catch(NumberFormatException e) {
	    return(-1);
	}
    }

    public static boolean hand(Areas.Area a) {return(hand(a.specs));}

    public static boolean hand(List<String> specs) {
	String[] p = parts(specs);
	return((p != null) && (p.length > 1) && p[1].trim().equalsIgnoreCase("hand"));
    }

    public static boolean isspec(String s) {
	int c = s.indexOf(':');
	return(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(ROLE));
    }

    static List<String> with(List<String> specs, int id, boolean hand) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    if(!isspec(s))
		ret.add(s);
	}
	if(id >= 0)
	    ret.add(ROLE + ":" + id + (hand ? ":hand" : ""));
	return(ret);
    }

    private static void set(Areas areas, Areas.Area a, int id, boolean hand) {
	List<String> ns = with(a.specs, id, hand);
	a.specs.clear();
	a.specs.addAll(ns);
	areas.save();
    }

    /* The yellow line's waypoint, worked out with the area loaded, kept unless one was set by hand. */
    public static void auto(Areas areas, NavGraph graph, Areas.Area a, int id) {
	if((id < 0) || hand(a) && (graph.node(node(a)) != null))
	    return;
	if(node(a) == id)
	    return;
	set(areas, a, id, false);
    }

    /*
     * "Set waypoint": a waypoint where the character stands becomes the area's arrival waypoint, joined
     * by walking links to the waypoints within Navigator.JOIN. Returns how many it joined; 0 means
     * it isn't connected to the routes (it is kept all the same, owner).
     */
    public static int sethere(BotManager mgr, Areas.Area a) {
	Locator.Loc here = mgr.lc.here();
	NavGraph g = mgr.graph;
	NavGraph.Node n = g.nearoradd(mgr.lc, here, 1.0);
	int joined = 0;
	for(NavGraph.Node o : g.nodes()) {
	    if(o.id == n.id)
		continue;
	    double d;
	    try {
		d = mgr.lc.dist(o.loc, n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(d <= Navigator.JOIN) {
		g.walk(n, o);
		joined++;
	    }
	}
	g.save();
	set(mgr.areas, a, n.id, true);
	return(joined);
    }

    /* Is the area's arrival waypoint joined to the routes: a link, or another waypoint within JOIN? */
    public static boolean connected(BotManager mgr, Areas.Area a) {
	NavGraph.Node n = mgr.graph.node(node(a));
	if(n == null)
	    return(false);
	for(NavGraph.Edge e : mgr.graph.edges()) {
	    if((e.a == n.id) || (e.b == n.id))
		return(true);
	}
	for(NavGraph.Node o : mgr.graph.nodes()) {
	    try {
		if((o.id != n.id) && (mgr.lc.dist(o.loc, n.loc) <= Navigator.JOIN))
		    return(true);
	    } catch(RuntimeException e) {
	    }
	}
	return(false);
    }
}
