package haven.bot;

import haven.*;

/*
 * Waypoints placed and linked by hand (Waypoints window): add one where the character stands,
 * link or unlink two (the closest to the character at each end), remove the closest. Only links
 * join waypoints; a one-time step saved the old 4-tile joins as links.
 */
public class Waypoints {
    /* Link, Unlink and Remove act on the closest waypoint within this. */
    public static final double RANGE = 5 * MCache.tilesz.x;

    /* The waypoint picked by "Link from here" or "Unlink from here" (drawn blue), -1 for none. */
    public static volatile int picked = -1;
    public static volatile boolean unlinking = false;

    /* The chosen network's waypoint closest to the character, within RANGE. */
    public static NavGraph.Node closest(BotManager mgr) {
	Locator.Loc here = mgr.lc.here();
	NavGraph.Node best = null;
	double bd = RANGE;
	for(NavGraph.Node n : mgr.graph.nodes(mgr.graph.cur)) {
	    double d;
	    try {
		d = mgr.lc.dist(here, n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(d <= bd) {
		bd = d;
		best = n;
	    }
	}
	return(best);
    }

    public static String add(BotManager mgr) {
	NavGraph.Node n = mgr.graph.add(mgr.lc, mgr.lc.here());
	mgr.graph.save();
	return("Waypoint " + n.id + " added, with no links");
    }

    public static String from(BotManager mgr, boolean unlink) {
	NavGraph.Node n = closest(mgr);
	if(n == null)
	    return("No waypoint within 5 tiles");
	picked = n.id;
	unlinking = unlink;
	return((unlink ? "Unlinking from" : "Linking from") + " waypoint " + n.id + " (blue): go to the other one");
    }

    public static String to(BotManager mgr) {
	NavGraph.Node a = mgr.graph.node(picked);
	if(a == null) {
	    picked = -1;
	    return("Pick the first waypoint with \"from here\" first");
	}
	NavGraph.Node b = closest(mgr);
	if(b == null)
	    return("No waypoint within 5 tiles");
	if(b.id == a.id)
	    return("That is the same waypoint: go to the other one");
	String ret;
	if(unlinking) {
	    ret = mgr.graph.unlink(a, b) ? ("Unlinked " + a.id + " and " + b.id) : ("Waypoints " + a.id + " and " + b.id + " weren't linked");
	} else if(mgr.graph.linked(a, b)) {
	    ret = "Waypoints " + a.id + " and " + b.id + " are already linked";
	} else {
	    mgr.graph.walk(a, b);
	    mgr.graph.save();
	    ret = "Linked " + a.id + " and " + b.id;
	}
	picked = -1;
	return(ret);
    }

    public static String remove(BotManager mgr) {
	NavGraph.Node n = closest(mgr);
	if(n == null)
	    return("No waypoint within 5 tiles");
	if(mgr.graph.portal(n))
	    return("Waypoint " + n.id + " is at a door, stairs or ladder: kept");
	mgr.graph.remove(n);
	if(picked == n.id)
	    picked = -1;
	return("Waypoint " + n.id + " removed, with its links");
    }

    /* Once: every pair of waypoints within Navigator.JOIN, which planning used to join, saved as a link. */
    public static void joinonce(Locator lc, NavGraph graph) {
	if(Utils.getprefb("mc-navjoined", false) || graph.nodes().isEmpty())
	    return;
	Utils.setprefb("mc-navjoined", true);
	int n = graph.joinnear(lc, Navigator.JOIN);
	BotManager.filelog(String.format("Routes: %d links saved between waypoints within 4 tiles (only links join waypoints now)", n));
    }
}
