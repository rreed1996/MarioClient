package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/**
 * Builds the route graph while you play. Turn it on, walk your usual
 * routes (into houses, down mine holes, up stairs), and it will:
 *
 *  - drop a waypoint every few tiles and link consecutive waypoints;
 *  - reuse an existing waypoint when you pass close to one, so routes
 *    join into a network rather than a set of separate lines;
 *  - detect when you go through a portal (your position jumps, or the
 *    minimap says you are in a different map segment) and record a portal
 *    edge. The portal is the object you right-clicked just before, with
 *    the exact part you clicked (for houses the door is part of the house
 *    object), or else the nearest door-like object.
 *
 * It does not depend on the minimap having placed the area you are in:
 * inside buildings the minimap may never do that, so positions are
 * compared directly within the current area instead.
 */
public class Recorder {
    public static final double STEP = 5 * MCache.tilesz.x;
    public static final double SNAP = 2 * MCache.tilesz.x;
    public static final double JUMP = 33;
    public static final double CANDRANGE = 60;

    /**
     * Gob names that are likely portals, used if you didn't click one.
     * Never gates (owner: bots must never open or close a gate; one is
     * walked through only when already open, Pathfinder.opengate).
     */
    public static final List<String> portalhints = new ArrayList<>(Arrays.asList(
	"door", "stairs", "ladder", "minehole", "cellar", "upstairs", "downstairs"));

    private final GameUI gui;
    private final Locator lc;
    private final NavGraph graph;
    private final BotManager mgr;
    private Thread thread;

    private static class Cand {
	final long id; final String res; final Loc loc; final Coord2d rc; final double a;
	Cand(long id, String res, Loc loc, Coord2d rc, double a) {
	    this.id = id; this.res = res; this.loc = loc; this.rc = rc; this.a = a;
	}
    }

    public Recorder(GameUI gui, Locator lc, NavGraph graph, BotManager mgr) {
	this.gui = gui; this.lc = lc; this.graph = graph; this.mgr = mgr;
    }

    public synchronized boolean running() {
	return((thread != null) && thread.isAlive());
    }

    public synchronized void start() {
	if(running())
	    return;
	thread = new HackThread(this::loop, "Route recorder");
	thread.setDaemon(true);
	thread.start();
	mgr.log("Route recording on. Right-click doors/stairs yourself to go through them.");
    }

    public synchronized void stop() {
	if(thread != null) {
	    thread.interrupt();
	    thread = null;
	    mgr.log(String.format("Route recording off (%d waypoints, %d links)", graph.nodes().size(), graph.edges().size()));
	}
    }

    /* Session positions of waypoints seen since the last portal, so
     * distances work even where the minimap hasn't placed the area. */
    private final Map<Integer, Coord2d> seen = new HashMap<>();

    private double dist(NavGraph.Node n, Loc loc, Coord2d rc) {
	double d = lc.dist(n.loc, loc);
	if(Double.isInfinite(d)) {
	    Coord2d s = seen.get(n.id);
	    if(s != null)
		d = s.dist(rc);
	}
	return(d);
    }

    private NavGraph.Node node(Loc loc, Coord2d rc) {
	NavGraph.Node n = graph.nearoradd(lc, loc, SNAP);
	seen.putIfAbsent(n.id, rc);
	return(n);
    }

    private void loop() {
	Coord2d prevrc = null;
	long prevseg = -1;
	NavGraph.Node last = null;
	List<Cand> prevcands = Collections.emptyList();
	int sincesave = 0;
	try {
	    while(!Thread.currentThread().isInterrupted()) {
		Thread.sleep(250);
		Gob pl = gui.map.player();
		if(pl == null)
		    continue;
		Coord2d rc = pl.rc;
		Loc loc;
		try {
		    loc = lc.loc(rc);
		} catch(Loading l) {
		    continue; /* Map around us not loaded yet (e.g. just went through a door). */
		}
		long seg = lc.segment(loc.grid);
		boolean jumped = (prevrc != null) &&
		    ((rc.dist(prevrc) > JUMP) || ((seg >= 0) && (prevseg >= 0) && (seg != prevseg)));
		if(jumped) {
		    seen.clear();
		    NavGraph.Node to = node(loc, rc);
		    Cand portal = (last != null) ? portalgob(prevrc, prevcands) : null;
		    if(portal != null) {
			String opt = null;
			if(Utils.rtime() - FlowerMenu.lastchoicetime < 8)
			    opt = FlowerMenu.lastchoice;
			NavGraph.Edge e = graph.portal(last, to, portal.res, portal.loc, opt);
			MapView.GobClickRec cl = gui.map.lastclick;
			if((cl != null) && (cl.gob.id == portal.id) && (cl.args != null) && (cl.args.length >= 5)) {
			    e.ovflag = ((Number)cl.args[0]).intValue();
			    e.olid = ((Number)cl.args[3]).intValue();
			    e.mesh = ((Number)cl.args[4]).intValue();
			    e.clickoff = cl.mc.sub(portal.rc).rot(-portal.a);
			}
			mgr.log("Recorded portal: " + shortname(portal.res) + ((opt != null) ? (" (" + opt + ")") : ""));
		    } else if(last != null) {
			mgr.log("You went through something but I couldn't tell what. " +
				"Right-click the door/stairs yourself (don't use a hotkey) and try again.");
		    }
		    last = to;
		    graph.save();
		} else if((last == null) || (dist(last, loc, rc) >= STEP)) {
		    NavGraph.Node n = node(loc, rc);
		    if((last != null) && (dist(last, n.loc, rc) < 3 * STEP))
			graph.walk(last, n);
		    last = n;
		    if(++sincesave >= 5) {
			graph.save();
			sincesave = 0;
		    }
		}
		prevrc = rc;
		prevseg = seg;
		prevcands = candidates(rc);
	    }
	} catch(InterruptedException e) {
	} finally {
	    graph.save();
	}
    }

    static String shortname(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    private List<Cand> candidates(Coord2d rc) {
	List<Cand> ret = new ArrayList<>();
	Gob pl = gui.map.player();
	OCache oc = gui.ui.sess.glob.oc;
	List<Gob> near = new ArrayList<>();
	synchronized(oc) {
	    for(Gob g : oc) {
		if((g.rc.dist(rc) < CANDRANGE) && ((pl == null) || (g.id != pl.id)))
		    near.add(g);
	    }
	}
	for(Gob g : near) {
	    Resource r = Pathfinder.gobres(g);
	    if(r == null)
		continue;
	    try {
		ret.add(new Cand(g.id, r.name, lc.loc(g.rc), g.rc, g.a));
	    } catch(Loading l) {
	    }
	}
	return(ret);
    }

    private Cand portalgob(Coord2d prevrc, List<Cand> cands) {
	/* Prefer the gob the user clicked just before the jump. */
	MapView.GobClickRec cl = gui.map.lastclick;
	if((cl != null) && (Utils.rtime() - cl.time < 15)) {
	    for(Cand c : cands) {
		if(c.id == cl.gob.id)
		    return(c);
	    }
	}
	Cand best = null;
	double bd = 30;
	for(Cand c : cands) {
	    boolean hint = false;
	    for(String h : portalhints)
		hint |= c.res.contains(h);
	    double d = c.rc.dist(prevrc);
	    if(hint && (d < bd)) {bd = d; best = c;}
	}
	return(best);
    }
}
