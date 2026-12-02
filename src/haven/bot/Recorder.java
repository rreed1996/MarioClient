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
 *  - detect when you go through a portal (your position jumps or the map
 *    segment changes) and record a portal edge using the gob you clicked
 *    just before, or else the nearest door-like gob, plus the flower-menu
 *    option you picked if any.
 */
public class Recorder {
    public static final double STEP = 5 * MCache.tilesz.x;
    public static final double SNAP = 2 * MCache.tilesz.x;
    public static final double JUMP = 33;

    /** Gob names that are likely portals, used if you didn't click one. */
    public static final List<String> portalhints = new ArrayList<>(Arrays.asList(
	"door", "stairs", "ladder", "minehole", "cellar", "gate", "upstairs", "downstairs"));

    private final GameUI gui;
    private final Locator lc;
    private final NavGraph graph;
    private final BotManager mgr;
    private Thread thread;

    private static class Cand {
	final String res; final Loc loc; final Coord2d rc;
	Cand(String res, Loc loc, Coord2d rc) {this.res = res; this.loc = loc; this.rc = rc;}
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
	mgr.log("Route recording on");
    }

    public synchronized void stop() {
	if(thread != null) {
	    thread.interrupt();
	    thread = null;
	    mgr.log("Route recording off");
	}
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
		long seg;
		try {
		    loc = lc.loc(rc);
		    seg = lc.segment(loc.grid);
		} catch(Loading l) {
		    continue;
		}
		if(seg < 0)
		    continue; /* Minimap hasn't placed this grid yet. */
		boolean jumped = (prevrc != null) && ((rc.dist(prevrc) > JUMP) || (seg != prevseg));
		if(jumped && (last != null)) {
		    Cand portal = portalgob(prevrc, prevcands);
		    NavGraph.Node to = graph.nearoradd(lc, loc, SNAP);
		    if(portal != null) {
			String opt = null;
			if(Utils.rtime() - FlowerMenu.lastchoicetime < 5)
			    opt = FlowerMenu.lastchoice;
			graph.portal(last, to, portal.res, portal.loc, opt);
			mgr.log("Recorded portal via " + portal.res + ((opt != null) ? (" (" + opt + ")") : ""));
		    } else {
			mgr.log("Position jumped but no portal gob found; not linked");
		    }
		    last = to;
		    graph.save();
		} else if((last == null) || (lc.dist(last.loc, loc) >= STEP)) {
		    NavGraph.Node n = graph.nearoradd(lc, loc, SNAP);
		    if((last != null) && (lc.dist(last.loc, n.loc) < 3 * STEP))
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

    private List<Cand> candidates(Coord2d rc) {
	List<Cand> ret = new ArrayList<>();
	Gob pl = gui.map.player();
	OCache oc = gui.ui.sess.glob.oc;
	List<Gob> near = new ArrayList<>();
	synchronized(oc) {
	    for(Gob g : oc) {
		if((g.rc.dist(rc) < 25) && ((pl == null) || (g.id != pl.id)))
		    near.add(g);
	    }
	}
	for(Gob g : near) {
	    Resource r = Pathfinder.gobres(g);
	    if(r == null)
		continue;
	    try {
		ret.add(new Cand(r.name, lc.loc(g.rc), g.rc));
	    } catch(Loading l) {
	    }
	}
	return(ret);
    }

    private Cand portalgob(Coord2d prevrc, List<Cand> cands) {
	/* Prefer the gob the user clicked just before the jump. */
	MapView.GobClickRec cl = gui.map.lastclick;
	if((cl != null) && (Utils.rtime() - cl.time < 8) && (cl.rc.dist(prevrc) < 25)) {
	    for(Cand c : cands) {
		if(c.rc.dist(cl.rc) < 0.5)
		    return(c);
	    }
	}
	Cand best = null;
	double bd = Double.MAX_VALUE;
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
