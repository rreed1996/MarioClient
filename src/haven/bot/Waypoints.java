package haven.bot;

import haven.*;

/*
 * Waypoints placed and linked by hand (Waypoints window): add one where the character stands,
 * link or unlink two (the closest to the character at each end), remove the closest. A link made
 * after going through a door, stairs, ladder or mine hole is a portal link, one way. Only links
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
	if(!unlink)
	    watch(mgr, n.id);
	return((unlink ? "Unlinking from" : "Linking from") + " waypoint " + n.id + " (blue): go to the other one" +
	       (unlink ? "" : "; right-click a door, ladder or mine hole yourself to link through it"));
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
	Trip t = trip;
	if(unlinking) {
	    boolean door = mgr.graph.portal(a, b);
	    ret = mgr.graph.unlink(a, b) ? ("Unlinked " + a.id + " and " + b.id + (door ? " (a door, stairs, ladder or mine-hole link)" : "")) :
		("Waypoints " + a.id + " and " + b.id + " weren't linked");
	} else if((t != null) && (t.from == a.id) && (t.jumps > 1)) {
	    return("You went through " + t.jumps + " doors, ladders or mine holes: link them one at a time. Press \"Link from here\" again");
	} else if((t != null) && (t.from == a.id) && (t.jumps == 1) && (t.res == null)) {
	    return("You went through something that wasn't right-clicked: press \"Link from here\" again and right-click it yourself");
	} else if((t != null) && (t.from == a.id) && (t.jumps == 1)) {
	    NavGraph.Edge e = mgr.graph.portal(a, b, t.res, t.loc, t.opt);
	    if(t.clickoff != null) {
		e.ovflag = t.ovflag;
		e.olid = t.olid;
		e.mesh = t.mesh;
		e.clickoff = t.clickoff;
	    }
	    mgr.graph.save();
	    ret = "Linked " + a.id + " to " + b.id + " through " + Recorder.shortname(t.res) + ((t.opt != null) ? (" (" + t.opt + ")") : "") +
		", this way only";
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

    /* What the character went through since "Link from here": how many jumps, and the object right-clicked before the one. */
    private static class Trip {
	final int from;
	int jumps = 0;
	String res, opt;
	Locator.Loc loc;
	int ovflag, olid, mesh;
	Coord2d clickoff;
	Trip(int from) {this.from = from;}
    }
    private static volatile Trip trip = null;

    /*
     * Watches the character while the waypoint `from` stays picked for linking: a jump (the position
     * leaps or the map segment changes, as the recorder judges it) is counted, with the object
     * right-clicked shortly before it.
     */
    private static void watch(BotManager mgr, int from) {
	Trip t = new Trip(from);
	trip = t;
	GameUI gui = mgr.gui;
	double start = Utils.rtime();
	Thread th = new HackThread(() -> {
		Coord2d prevrc = null;
		long prevseg = -1;
		MapView.GobClickRec seen = null;
		String cres = null;
		Locator.Loc cloc = null;
		double ca = 0;
		try {
		    while((trip == t) && (picked == from) && !unlinking) {
			Thread.sleep(250);
			Gob pl = gui.map.player();
			if(pl == null)
			    continue;
			Coord2d rc = pl.rc;
			long seg;
			try {
			    seg = mgr.lc.segment(mgr.lc.loc(rc).grid);
			} catch(Loading l) {
			    continue;
			}
			boolean jumped = (prevrc != null) &&
			    ((rc.dist(prevrc) > Recorder.JUMP) || ((seg >= 0) && (prevseg >= 0) && (seg != prevseg)));
			if(jumped) {
			    t.jumps++;
			    if((t.jumps == 1) && (seen != null) && (cres != null) && (Utils.rtime() - seen.time < 15)) {
				t.res = cres;
				t.loc = cloc;
				if(Utils.rtime() - FlowerMenu.lastchoicetime < 8)
				    t.opt = FlowerMenu.lastchoice;
				if((seen.args != null) && (seen.args.length >= 5)) {
				    t.ovflag = ((Number)seen.args[0]).intValue();
				    t.olid = ((Number)seen.args[3]).intValue();
				    t.mesh = ((Number)seen.args[4]).intValue();
				    t.clickoff = seen.mc.sub(seen.rc).rot(-ca);
				}
			    }
			} else {
			    /* The object's place is read while its side of the jump is still the loaded one. */
			    MapView.GobClickRec cl = gui.map.lastclick;
			    if((cl != null) && (cl != seen) && (cl.button == 3) && (cl.time >= start)) {
				try {
				    Resource r = Pathfinder.gobres(cl.gob);
				    if(r != null) {
					cloc = mgr.lc.loc(cl.rc);
					cres = r.name;
					ca = cl.gob.a;
					seen = cl;
				    }
				} catch(Loading l) {
				}
			    }
			}
			prevrc = rc;
			prevseg = seg;
		    }
		} catch(InterruptedException e) {
		}
	}, "Waypoint link watch");
	th.setDaemon(true);
	th.start();
    }

    public static String remove(BotManager mgr) {
	NavGraph.Node n = closest(mgr);
	if(n == null)
	    return("No waypoint within 5 tiles");
	if(mgr.graph.portal(n))
	    return("Waypoint " + n.id + " has a door, stairs, ladder or mine-hole link: unlink that first");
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
