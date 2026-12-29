package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * API for bot scripts. Runs on the bot's thread; every wait checks for
 * interruption.
 */
public class BotContext {
    public final GameUI gui;
    public final UI ui;
    private final BotManager mgr;
    public final Locator lc;
    public final Areas areas;
    public final NavGraph graph;
    public final Pathfinder pf;
    public final Walker walker;
    public final Navigator nav;
    /* The route networks this job keeps to (net=NAME); empty for every network. */
    public final Set<String> nets = new LinkedHashSet<>();
    /* With the job's Choose tools on: the tool library kind for each kind of tool ("axe" -> "Stone Axe"). */
    public final Map<String, String> toolpicks = new HashMap<>();
    /* Travelling between networks: a route that doesn't connect fails rather than walking straight across the map. */
    public boolean routesonly = false;
    /* Set for job steps: what the danger watch saw and is doing. */
    public Danger.Watch watch = null;

    /* The waypoints this job may plan over. */
    public Collection<NavGraph.Node> navnodes() {
	if(nets.isEmpty())
	    return(graph.nodes());
	List<NavGraph.Node> ret = new ArrayList<>();
	for(NavGraph.Node n : graph.nodes()) {
	    if(nets.contains(n.net()))
		ret.add(n);
	}
	return(ret);
    }
    private volatile long lastaction = System.currentTimeMillis();

    /* The bot manager running this bot (to run further steps, e.g. scenarios). */
    public BotManager mgr() {return(mgr);}

    BotContext(GameUI gui, BotManager mgr) {
	this.gui = gui;
	this.ui = gui.ui;
	this.mgr = mgr;
	this.lc = mgr.lc;
	this.areas = mgr.areas;
	this.graph = mgr.graph;
	this.pf = new Pathfinder(gui, BotManager.hitboxes());
	this.walker = new Walker(this, pf, BotManager.hitboxes());
	this.nav = new Navigator(this, lc, graph, walker);
    }

    /* Time of the last action sent to the server, for the stall watchdog. */
    public long lastaction() {return(lastaction);}

    /* Marks progress for the watchdog without sending anything (e.g. long waits). */
    public void touch() {
	lastaction = System.currentTimeMillis();
	/* Menus the game opens for a bot's click show where the last click was: the middle of the window, not its corner. */
	if((ui != null) && (ui.root != null))
	    ui.lcc = ui.root.sz.div(2);
    }

    /* When the server last showed or moved the hourglass (GameUI): a short one may come and go between two looks. */
    public static volatile long progseen = 0;

    /* Navigation */

    /* Goes to a saved place or the center of an area, from anywhere the route graph reaches. */
    public boolean go(String name) {
	if(graph.named(name) != null)
	    return(nav.go(name, MCache.tilesz.x));
	Areas.Area a = areas.byname(name);
	if(a != null)
	    return(nav.go(a.center(), 2 * MCache.tilesz.x));
	log("No place or area named \"%s\"", name);
	return(false);
    }

    /*
     * Current tile rectangle of a saved area, travelling there first if it
     * is far away or in another map area (house, cellar...). Throws if it
     * can't be reached.
     */
    /*
     * Walks that keep failing around one spot (within 5 tiles): after STUCKHOME, home to the
     * hearth fire, then back to the work area by its routes (owner, 2026-12-18).
     */
    public static final long STUCKHOME = 2 * 60 * 1000;
    private long stucksince = 0;
    private Coord2d stuckat = null;
    private boolean unsticking = false;

    /* A walk arrived: not stuck. */
    void walkok() {
	stucksince = 0;
	stuckat = null;
    }

    /*
     * A walk failed or got stuck. True if that made the character go home and back,
     * so the walk's goal is out of date and the walk should give up.
     */
    boolean walkstuck() {
	if(unsticking)
	    return(false);
	Coord2d me = mypos();
	long now = System.currentTimeMillis();
	if((me == null) || (stuckat == null) || (me.dist(stuckat) > 5 * MCache.tilesz.x)) {
	    stucksince = now;
	    stuckat = me;
	    return(false);
	}
	if(now - stucksince < STUCKHOME)
	    return(false);
	unsticking = true;
	try {
	    log("Stuck here for %d minutes: travelling home to the hearth fire", STUCKHOME / 60000);
	    if(!Travel.home(this)) {
		log("Travelling home didn't move the character");
		return(false);
	    }
	    Areas.Area wa = workarea;
	    Area wt = worktiles;
	    if(wa != null) {
		log("Going back to %s by its routes", wa.name);
		if(!nav.go(wa.center(), reach(wt), () -> wa.tiles(lc), Arrival.node(wa)))
		    log("Couldn't get back to %s from home", wa.name);
	    }
	    return(true);
	} finally {
	    unsticking = false;
	    walkok();
	}
    }

    /* The area last arrived at and its tiles then: a trip away (a refill) comes back through its arrival waypoint. */
    public Areas.Area workarea;
    public Area worktiles;

    public Area arrive(Areas.Area z) {
    	try(Timing.Span t = Timing.begin("travelling")) {
    	    Area ret = arrive0(z);
    	    /* A farm run's report counts what is put in or taken out while at a storage area. */
    	    Tally.arrived(this, z);
    	    return(ret);
    	}
    }

    /* How near an area's middle counts as arrived: its near edge, at least 3 tiles (owner). */
    public static double reach(Area a) {
	double tol = 3 * MCache.tilesz.x;
	if(a != null)
	    tol = Math.max(tol, ((Math.min(a.sz().x, a.sz().y) / 2.0) + 2) * MCache.tilesz.x);
	return(tol);
    }

    private Area arrive0(Areas.Area z) {
	Area a = z.tiles(lc);
	Coord2d me = mypos();
	boolean far = (a == null) || (me == null) || (me.dist(tilecenter(a.ul.add(a.sz().div(2)))) > 20 * MCache.tilesz.x);
	/* Storage and the like: one character at a time, in the order they reach the arrival waypoint (Team). */
	Team.checkin(this, z, far);
	a = z.tiles(lc);
	me = mypos();
	/* Objects farther than about a screen away aren't loaded, so an area
	 * judged from 30+ tiles off looked empty (a new pile was put on top of
	 * a full one). Go there unless close, then let objects load. */
	if((a == null) || (me == null) || (me.dist(tilecenter(a.ul.add(a.sz().div(2)))) > 20 * MCache.tilesz.x)) {
	    /* Arrived at the area's near edge, not its middle: the middle of a full area has no free
	     * spot to stand on (owner). Only loading its objects needs the trip. */
	    if(!nav.go(z.center(), reach(a), () -> z.tiles(lc), Arrival.node(z)))
		throw(new IllegalStateException("Can't reach area " + z.name));
	    a = z.tiles(lc);
	    if(a == null)
		throw(new IllegalStateException("Area " + z.name + " not found after arriving"));
	    sleep(800);
	}
	/* Loaded now: the yellow line's waypoint becomes the area's arrival waypoint, once (Arrival). */
	if((a != null) && (graph.node(Arrival.node(z)) == null))
	    learnarrival(z, a);
	if(a != null) {
	    workarea = z;
	    worktiles = a;
	}
	return(a);
    }

    private void learnarrival(Areas.Area z, Area a) {
	try {
	    Map<Integer, Double> ends = Navigator.ends(lc, navnodes(), z.center(), pf, null, reach(a), a);
	    int best = -1;
	    double bd = Double.MAX_VALUE;
	    for(Map.Entry<Integer, Double> e : ends.entrySet()) {
		if(e.getValue() < bd) {
		    bd = e.getValue();
		    best = e.getKey();
		}
	    }
	    Arrival.auto(areas, graph, z, best);
	} catch(RuntimeException e) {
	}
    }

    /* Tile rectangle of the area named name (see arrive). */
    public Area zone(String name) {
	Areas.Area z = areas.byname(name);
	if(z == null)
	    throw(new IllegalStateException("No area named " + name));
	return(arrive(z));
    }

    /* The nearest area with a role, e.g. role("crop", "Carrot"). Throws with a clear message if none. */
    public Areas.Area role(String spec, String sub) {
	Areas.Area a = areas.spec(lc, spec, sub);
	if(a == null)
	    throw(new IllegalStateException("No area with role " + spec + ((sub != null) ? (":" + sub) : "") +
					    ". Open Bots > Areas and give an area that role."));
	return(a);
    }

    /* Hooks for the test bots: an alternative approach, and objects to skip. */
    public BiPredicate<Gob, Double> approacher = null;
    public Predicate<Gob> unreachable = null;

    /* False for objects the test bots' unreachable test passes over. */
    public boolean usable(Gob g) {
	return((unreachable == null) || !unreachable.test(g));
    }

    /* Walks next to a gob with the pathfinder (the gob itself is not an obstacle). */
    public boolean approach(Gob g, double tol) {
    	try(Timing.Span t = Timing.begin("walking up to objects")) {
    	    return(approach0(g, tol));
    	}
    }

    private boolean approach0(Gob g, double tol) {
	if(approacher != null)
	    return(approacher.test(g, tol));
	return(stdapproach(g, tol));
    }

    /* Farthest a right-click is left to walk by itself: window waits are a few seconds. */
    public static final double DIRECTMAX = 3 * MCache.tilesz.x;

    /* Is the character's path to target clear: no hitbox but theirs in the path rectangle (ClearPath)? */
    public boolean clearpath(Gob target) {
	return(clearpath(target, ClearPath.WIDTH));
    }

    /* The same with a strip of another width. */
    public boolean clearpath(Gob target, double width) {
	Gob pl = player();
	try {
	    return((pl != null) && ClearPath.blockers(gui.ui.sess.glob.oc, pl, target, width).isEmpty());
	} catch(Loading l) {
	    return(false);
	}
    }

    /* Is the strip from a to a spot b on the ground clear: no hitbox but the character's in it (ClearPath)? */
    public boolean clearpath(Coord2d a, Coord2d b) {
	Gob pl = player();
	try {
	    return((a != null) && ClearPath.blockers(gui.ui.sess.glob.oc, a, b, (pl == null) ? Collections.emptySet() : Collections.singleton(pl.id)).isEmpty());
	} catch(Loading l) {
	    return(false);
	}
    }

    /* Is the straight line from the character to b clear (objects in ignore aside)? */
    public boolean clearline(Coord2d b, Set<Long> ignore) {
	Coord2d me = mypos();
	if(me == null)
	    return(false);
	try {
	    return(pf.clearline(me, b, ignore, pf.clearance));
	} catch(Loading l) {
	    return(false);
	}
    }

    /*
     * The game walks the character to an object it right-clicks and starts
     * the interaction once it touches it; it only gets stuck when something is
     * in between. So with a clear straight line no walk is needed first.
     */
    private long directgob = 0;
    /* Clearance kept from other objects on a straight walk to an object. */
    static final double DIRECTCLR = 1.0;

    /*
     * Where the character stops on a straight walk from me to g: just short of
     * the first point of g's footprint on the way (its middle if the shape is
     * unknown, or the edge by its farthest corner).
     */
    Coord2d touchpoint(Gob g, Coord2d me) {
	List<Coord2d[]> polys = new ArrayList<>();
	try {
	    Resource res = Pathfinder.gobres(g);
	    if(res != null) {
		for(Coord2d[] p : GobBox.shapes(res)) {
		    if(p.length < 3)
			continue;
		    Coord2d[] wp = new Coord2d[p.length];
		    for(int i = 0; i < p.length; i++)
			wp[i] = p[i].rot(g.a).add(g.rc);
		    polys.add(wp);
		}
	    }
	} catch(Loading l) {
	}
	double d = me.dist(g.rc);
	if(polys.isEmpty()) {
	    double r = radius(g);
	    return((d > r + 1) ? g.rc.add(me.sub(g.rc).norm().mul(r)) : g.rc);
	}
	Coord2d dir = g.rc.sub(me).norm();
	for(double t = 0; t < d; t += 0.5) {
	    Coord2d p = me.add(dir.mul(t));
	    for(Coord2d[] poly : polys) {
		if(Pathfinder.inside(p, poly))
		    return(me.add(dir.mul(Math.max(0, t - GobBox.PLAYERHALF))));
	    }
	}
	return(g.rc);
    }
    private boolean direct(Gob g) {
	Coord2d me = mypos();
	if((me == null) || Pathfinder.grounditem(GobView.resname(g)) || (me.dist(g.rc) > DIRECTMAX + radius(g)))
	    return(false);
	/* Up to where the character's body first touches its footprint on the straight way, not its middle. */
	Coord2d edge = touchpoint(g, me);
	/* The game's walk squeezes past neighbours closer than our planned paths do. */
	try {
	    if(!pf.clearline(me, edge, Collections.singleton(g.id), DIRECTCLR))
		return(false);
	} catch(Loading l) {
	    return(false);
	}
	directgob = g.id;
	lastside = null;
	return(true);
    }

    /* The usual approach, whatever approacher says. */
    public boolean stdapproach(Gob g, double tol) {
	directgob = 0;
	/* Fixed objects (not crops): a spot with a clear path, the game walks the rest (Reach). */
	if(Reach.fixed(g)) {
	    lastside = null;
	    return(Reach.nearobj(this, g));
	}
	if(direct(g))
	    return(true);
	/* Objects with a footprint: from a side when one is within tol (see reach). */
	if(!Pathfinder.grounditem(GobView.resname(g)) && (radius(g) > 0) && viaside(g, tol))
	    return(true);
	if(walker.walk(g.rc, tol, Collections.singleton(g.id), 120000) == Walker.Outcome.ARRIVED)
	    return(true);
	return(letgame(g));
    }

    /*
     * Our walk found no way, but the game's own walk on a right-click often
     * does: close by, it is left to try (a container that then doesn't open is
     * tried from a side again by opencontainer).
     */
    private boolean letgame(Gob g) {
	Coord2d me = mypos();
	if((me == null) || Pathfinder.grounditem(GobView.resname(g)) || (me.dist(g.rc) > DIRECTMAX + radius(g)))
	    return(false);
	note("No way found to %s; right-clicking it and letting the game walk there", g.rc);
	lastside = null;
	return(true);
    }

    /*
     * Approach from a side: tries the four spots straight out from the
     * object's sides, clear of other objects and within maxdist, nearest
     * first. False if none can be reached.
     */
    /* Tolerance for reaching a side spot; the pathfinder's margin covers the last unit. */
    public static final double SIDETOL = 3.0;

    private boolean viaside(Gob g, double maxdist) {
	double self = Math.max(radius(g), 2.0), off = self + GobBox.PLAYERHALF + 2.0;
	if(off > maxdist)
	    return(false);
	Gob pl = player();
	List<Gob> others = gobs(x -> (x.rc.dist(g.rc) < off + 30) && ((pl == null) || (x.id != pl.id)) && (x.id != g.id)
				&& !Pathfinder.grounditem(GobView.resname(x)) && !carried(x));
	List<Coord2d> sides = new ArrayList<>();
	for(int k = 0; k < 4; k++) {
	    double ang = g.a + k * (Math.PI / 2);
	    Coord2d s = g.rc.add(Math.cos(ang) * off, Math.sin(ang) * off);
	    double clr = Double.MAX_VALUE;
	    for(Gob o : others)
		clr = Math.min(clr, s.dist(o.rc) - Math.max(radius(o), 2.0));
	    if(clr > GobBox.PLAYERHALF + 1.0)
		sides.add(s);
	}
	Coord2d me = mypos();
	if(me != null) {
	    /* Already beside it on a clear side: nothing to do. */
	    for(Coord2d s : sides) {
		if(me.dist(s) <= SIDETOL) {
		    lastside = s;
		    return(true);
		}
	    }
	    /* By the length of the walk there, not the straight distance: the nearest spot as the crow flies
	     * can be round the far side, passing another side on the way. */
	    Map<Coord2d, Double> walk = new IdentityHashMap<>();
	    for(Coord2d s : sides)
		walk.put(s, walklen(me, s, g.id));
	    sides.sort(Comparator.comparingDouble(walk::get));
	}
	for(Coord2d s : sides) {
	    check();
	    /* After a side that failed, the straight way may be open from here. */
	    if(direct(g))
		return(true);
	    if(walker.walk(s, SIDETOL, Collections.singleton(g.id), 60000) == Walker.Outcome.ARRIVED) {
		lastside = s;
		return(true);
	    }
	}
	return(false);
    }

    /* Length of a walk the pathfinder finds from a to b, or infinity when it finds none. */
    public double pathlen(Coord2d a, Coord2d b) {
	return(pf.length(a, b, SIDETOL));
    }

    /* Length of the planned walk from a to b (g not an obstacle); a long way when there is none. */
    private double walklen(Coord2d a, Coord2d b, long g) {
	try {
	    Pathfinder.Result r = pf.find(a, b, SIDETOL, Collections.singleton(g));
	    if((r == null) || r.partial || r.path.isEmpty())
		return(1e9 + a.dist(b));
	    double len = 0;
	    Coord2d p = a;
	    for(Coord2d c : r.path) {
		len += p.dist(c);
		p = c;
	    }
	    return(len);
	} catch(Loading l) {
	    return(1e8 + a.dist(b));
	}
    }

    /* How far g's footprint reaches from its centre (its farthest corner), or 0 if unknown. */
    public static double radius(Gob g) {
	try {
	    Resource r = Pathfinder.gobres(g);
	    if(r == null)
		return(0);
	    double m = 0;
	    for(Coord2d[] s : GobBox.shapes(r)) {
		for(Coord2d p : s)
		    m = Math.max(m, p.abs());
	    }
	    return(m);
	} catch(Loading l) {
	    return(0);
	} catch(RuntimeException e) {
	    return(0);
	}
    }

    /* Walks next to g, just outside its footprint. */
    public boolean reach(Gob g) {
    	try(Timing.Span t = Timing.begin("walking up to objects")) {
    	    return(reach0(g));
    	}
    }

    private boolean reach0(Gob g) {
	if(approacher != null)
	    return(approacher.test(g, Double.MAX_VALUE));
	return(stdreach(g));
    }

    /* The usual reach, whatever approacher says. */
    public boolean stdreach(Gob g) {
	directgob = 0;
	if(Reach.fixed(g)) {
	    lastside = null;
	    return(Reach.nearobj(this, g));
	}
	if(direct(g))
	    return(true);
	/* From a side, at any distance (approach from a side, not the middle; see viaside). */
	if(viaside(g, Double.MAX_VALUE))
	    return(true);
	if(walker.walk(g.rc, Math.max(1.5 * MCache.tilesz.x, radius(g) + MCache.tilesz.x), Collections.singleton(g.id), 120000) == Walker.Outcome.ARRIVED)
	    return(true);
	return(letgame(g));
    }

    /* Walks to a position with the pathfinder. */
    public boolean walk(Coord2d c, double tol) {
	return(walker.walk(c, tol, Collections.emptySet(), 300000) == Walker.Outcome.ARRIVED);
    }

    /*
     * Walks to a position treating extra as obstacles too, e.g. the spot a new
     * stockpile will take.
     */
    public boolean walk(Coord2d c, double tol, List<Coord2d[]> extra) {
	pf.extra = extra;
	try {
	    return(walker.walk(c, tol, Collections.emptySet(), 120000) == Walker.Outcome.ARRIVED);
	} finally {
	    pf.extra = Collections.emptyList();
	}
    }

    /* Puts away anything on the cursor and closes menus, after a failure. */
    public void reset() {
	FlowerMenu m = flowermenu();
	if(m != null) {
	    synchronized(ui) {m.wdgmsg("cl", -1);}
	}
	if(holding()) {
	    /* One try, without waiting (this runs after a stop): the slot the
	     * item came from, which fits it, else any free slot. */
	    Coord sl = (takenfrom != null) ? takenfrom : freeslot(maininv());
	    if(sl != null)
		putheld(maininv(), sl);
	}
    }

    /* Control flow */

    public static class Stopped extends RuntimeException {
	public Stopped() {super("bot stopped");}
    }

    /*
     * Stepping aside (owner, 2026-12-28): the Scheduler asks a long job to make way for another job that is
     * due. A bot that can (yieldable) looks at its safe points, where it carries nothing half done, and
     * ends there after putting away what is its own; the Scheduler starts it again once the other job is over.
     */
    public static class Yield extends RuntimeException {
	public Yield() {super("stepping aside for another job");}
    }
    public boolean yieldable = false;

    public boolean yieldasked() {return(yieldable && mgr.yieldasked);}

    /* A safe point of a bot that can step aside: ends its work here when asked to. */
    public void yieldpoint() {
	if(yieldasked())
	    throw(new Yield());
    }

    public void check() {
	if(Thread.currentThread().isInterrupted())
	    throw(new Stopped());
	/* A job step in a flagged network: dangerous animals and strangers (Danger). */
	Danger.tick(this);
	/* Knocked out: home to the hearth fire on waking, the job ends and its schedule pauses (owner). */
	outcold();
	/* Any bot, at any step: pause to drink when stamina is low (Needs). */
	Needs.tick(this);
	/* Checked in at a storage area and gone from it: the next character's turn. */
	Team.tick(this);
	straymenu();
    }

    /* Set once the character was knocked out: every later check ends the job with it. */
    private volatile RuntimeException knockedout = null;

    /*
     * The game's "Out cold" window (the character fainted, e.g. a boar): picks "Travel back to your hearth
     * fire" for when it wakes, tells Discord, asks the Scheduler to pause the job's schedule, and ends the job
     * (owner, 2026-12-18: hearthing is blocked in combat, and a knocked out bot must not go on).
     */
    private void outcold() {
	if(knockedout != null)
	    throw(knockedout);
	Window w = window(GameFacts.s("win.outcold"));
	if(w == null)
	    return;
	String home = GameFacts.s("win.outcold.home").toLowerCase();
	boolean picked = false;
	synchronized(ui) {
	    for(RadioGroup.RadioButton rb : w.children(RadioGroup.RadioButton.class)) {
		String t = rb.text();
		if((t != null) && t.toLowerCase().contains(home)) {
		    rb.pick();
		    picked = true;
		}
	    }
	}
	String job = mgr.currentjob();
	String msg = "the character was knocked out" + (picked ? "; it travels home to the hearth fire on waking" : " (no hearth fire choice found in the Out cold window)");
	log("Knocked out: %s", msg);
	Notify.post("danger", "🩸 **" + ((job == null) ? "Job" : job) + ": knocked out**", "Cancelled: " + msg + ". The job's schedule is paused until you resume it.");
	AutoRun.pause = "the character was knocked out";
	knockedout = new IllegalStateException("Knocked out: " + msg);
	throw(knockedout);
    }

    /* A menu open this long was never answered (it came after its wait ended): the game ignores item clicks while it is. */
    private static final long STRAY = 4000;
    private FlowerMenu menuseen = null;
    private long menuat = 0;

    private boolean closing = false;

    private void straymenu() {
	/* closemenu waits through check: not again from inside it. */
	if(closing)
	    return;
	FlowerMenu m = flowermenu();
	long now = System.currentTimeMillis();
	if(m != menuseen) {
	    menuseen = m;
	    menuat = now;
	} else if((m != null) && (now - menuat > STRAY)) {
	    log("Closing a menu left open");
	    /* Once per STRAY at most, also when the game is slow to close it. */
	    menuat = now;
	    closing = true;
	    try {
		closemenu();
	    } finally {
		closing = false;
	    }
	}
    }

    /* Closes the open menu, if any. */
    public void closemenu() {
	FlowerMenu m = flowermenu();
	if(m == null)
	    return;
	synchronized(ui) {m.wdgmsg("cl", -1);}
	waitfor(() -> flowermenu() == null, 1500);
    }

    public void sleep(long ms) {
	Needs.tick();
	try {
	    Thread.sleep(ms);
	} catch(InterruptedException e) {
	    Thread.currentThread().interrupt();
	    throw(new Stopped());
	}
    }

    /* Waits until cond is true, or until timeout ms pass. Returns cond's final value. */
    public boolean waitfor(BooleanSupplier cond, long timeout) {
	long end = System.currentTimeMillis() + timeout;
	while(true) {
	    check();
	    try {
		if(cond.getAsBoolean())
		    return(true);
	    } catch(Loading l) {
		/* Resource still loading; try again shortly. */
	    }
	    if(System.currentTimeMillis() >= end)
		return(false);
	    sleep(50);
	}
    }

    /* A progress step for the bot menu's activity line and log, not shown in chat. */
    public void note(String fmt, Object... args) {
	mgr.note(String.format(fmt, args));
    }

    public void log(String fmt, Object... args) {
	mgr.log(String.format(fmt, args));
    }

    /* World queries */

    public Gob player() {
	MapView map = gui.map;
	return((map == null) ? null : map.player());
    }

    public Coord2d mypos() {
	Gob pl = player();
	return((pl == null) ? null : pl.rc);
    }

    /* Resource name of a gob, e.g. "gfx/terobjs/plants/carrot", or null if unknown/loading. */
    /* An animal is dead or knocked out when its pose ends in pose.dead. */
    public static boolean dead(Gob g) {
	return(posed(g, "pose.dead"));
    }

    /*
     * After Carry and a click on object id: waits until the character holds it over its head (Robert,
     * 2026-12-20). Waited for while it walks there and while it is in the lifting pose; given up when the
     * game says no (any game message but the bots' own) or once it stands still without lifting. Standing
     * still counts after a second without moving, so the pose has come in when it stops right at the object.
     * True when carried.
     */
    public boolean waitlifted(long id) {
	long[] last = {System.currentTimeMillis()};
	long msgat = gui.lastmsgat;
	String[] said = {null};
	waitfor(() -> {
		if(carried(ui.sess.glob.oc.getgob(id)))
		    return(true);
		String m = gui.lastmsgtext;
		if((gui.lastmsgat != msgat) && (m != null) && !m.startsWith("[bot]")) {
		    said[0] = m;
		    return(true);
		}
		long now = System.currentTimeMillis();
		if(moving() || posed(player(), "pose.lift"))
		    last[0] = now;
		return(now - last[0] > 1000);
	    }, 120000);
	boolean ok = carried(ui.sess.glob.oc.getgob(id));
	if(!ok && (said[0] != null))
	    log("Lifting: the game said \"%s\"", said[0]);
	return(ok);
    }

    /* Does g show a pose ending in one of the endings of the GameFacts list fact? */
    public static boolean posed(Gob g, String fact) {
	if(g == null)
	    return(false);
	Drawable d = g.getattr(Drawable.class);
	if(!(d instanceof Composite))
	    return(false);
	List<String> ps = GameFacts.list(fact);
	for(ResData r : new ArrayList<>(((Composite)d).seenposes)) {
	    String nm = resname(r.res);
	    if(nm == null)
		continue;
	    for(String p : ps)
		if(nm.endsWith(p)) return(true);
	}
	return(false);
    }

    public static String resname(Gob gob) {
	try {
	    Drawable d = gob.getattr(Drawable.class);
	    if(d == null)
		return(null);
	    Resource res = d.getres();
	    return((res == null) ? null : res.name);
	} catch(Loading l) {
	    return(null);
	}
    }

    public List<Gob> gobs(Predicate<Gob> filter) {
	List<Gob> ret = new ArrayList<>();
	OCache oc = gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob g : oc) {
		if(filter.test(g))
		    ret.add(g);
	    }
	}
	return(ret);
    }

    public static Predicate<Gob> named(String... patterns) {
	return(g -> {
		String nm = resname(g);
		if(nm == null)
		    return(false);
		for(String p : patterns) {
		    if(nm.contains(p))
			return(true);
		}
		return(false);
	    });
    }

    public static Coord tileof(Coord2d c) {
	return(c.floor(MCache.tilesz));
    }

    public static Predicate<Gob> inarea(Area a) {
	return(g -> a.contains(tileof(g.rc)));
    }

    public static Coord2d tilecenter(Coord tc) {
	return(tc.mul(MCache.tilesz).add(MCache.tilesz.div(2)));
    }

    public Gob nearest(Collection<Gob> gobs) {
	Coord2d me = mypos();
	if(me == null)
	    return(null);
	return(gobs.stream().min(Comparator.comparingDouble(g -> g.rc.dist(me))).orElse(null));
    }

    /*
     * Crop growth stage stored in the gob's sprite data, or -1 if
     * unknown. Most crops store it in the first byte.
     */
    public static int stage(Gob gob) {
	ResDrawable rd = gob.getattr(ResDrawable.class);
	if(rd == null)
	    return(-1);
	MessageBuf buf = rd.sdt();
	return(buf.eom() ? -1 : buf.uint8());
    }

    /* Final growth stage of a crop, taken as the highest mesh ID in its resource. */
    public static int maxstage(Gob gob) {
	try {
	    ResDrawable rd = gob.getattr(ResDrawable.class);
	    if(rd == null)
		return(-1);
	    int max = -1;
	    for(FastMesh.MeshRes m : rd.rres.layers(FastMesh.MeshRes.class))
		max = Math.max(max, m.id);
	    return(max);
	} catch(Loading l) {
	    return(-1);
	}
    }

    public static boolean mature(Gob gob) {
	int s = stage(gob), m = maxstage(gob);
	return((s >= 0) && (m > 0) && (s >= m));
    }

    /* Movement and clicking */

    /* Stops what the character is doing (e.g. drinking): a click on the ground where it stands. */
    public void stopaction() {
	Coord2d me = mypos();
	if(me != null)
	    mapmsg("click", Coord.z, me.floor(OCache.posres), 1, 0);
    }

    private void mapmsg(String msg, Object... args) {
	touch();
	synchronized(ui) {
	    gui.map.wdgmsg(msg, args);
	}
    }

    /* Left-clicks the ground: walks toward mc in a straight line. */
    public void clickmap(Coord2d mc) {
	if(placing()) {
	    /* While a placement ghost is up (a new stockpile...), the client sends
	     * every map click as "place" (MapView.mousedown); with Ctrl the server
	     * walks there instead of placing (the player's Ctrl+left-click). A
	     * plain "click" is ignored in placement mode, so walking stalled. */
	    mapmsg("place", mc.floor(OCache.posres), 0, 1, UI.MOD_CTRL);
	} else {
	    mapmsg("click", Coord.z, mc.floor(OCache.posres), 1, 0);
	}
    }

    /* Clicks a gob with the given button (1 = left, 3 = right) and modifier flags. */
    public void clickgob(Gob gob, int button, int mods) {
	BotAim.gob(gob, (button == 3) ? "right-click" : "click");
	mapmsg("click", Coord.z, gob.rc.floor(OCache.posres), button, mods,
	       0, (int)gob.id, gob.rc.floor(OCache.posres), 0, -1);
    }

    public void rclick(Gob gob) {clickgob(gob, 3, 0);}

    /* A right-click on the ground, e.g. to drop an action cursor (Dig) and keep the action going. */
    public void rclickmap(Coord2d mc) {
	BotAim.spot(mc);
	mapmsg("click", Coord.z, mc.floor(OCache.posres), 3, 0);
    }

    /* Left-clicks the ground with modifier flags (UI.MOD_SHIFT...), e.g. a Shift-click with an action's cursor. */
    public void clickmap(Coord2d mc, int mods) {
	BotAim.spot(mc);
	mapmsg("click", Coord.z, mc.floor(OCache.posres), 1, mods);
    }

    /*
     * Clicks a specific part of a gob, e.g. a house's door: mc is where on
     * the map the click lands; ovflag/olid/mesh say which overlay/mesh
     * of the gob was hit (as recorded from a real click).
     */
    public void clickgobpart(Gob gob, int button, Coord2d mc, int ovflag, int olid, int mesh) {
	BotAim.gob(gob, (button == 3) ? "right-click" : "click");
	mapmsg("click", Coord.z, mc.floor(OCache.posres), button, 0,
	       ovflag, (int)gob.id, gob.rc.floor(OCache.posres), olid, mesh);
    }

    /* Uses the item held on the cursor on a map position (e.g. planting seeds). */
    public void itemactmap(Coord2d mc, int mods) {
	BotAim.spot(mc);
	mapmsg("itemact", Coord.z, mc.floor(OCache.posres), mods);
    }

    /* Uses the item held on the cursor on a gob. */
    public void itemactgob(Gob gob, int mods) {
	BotAim.gob(gob, "use item on");
	mapmsg("itemact", Coord.z, gob.rc.floor(OCache.posres), mods,
	       0, (int)gob.id, gob.rc.floor(OCache.posres), 0, -1);
    }

    /*
     * Sprite data as a little-endian number (up to 4 bytes). It reflects the
     * state of stockpiles, chests and the like. -1 if unknown.
     */
    public static long marker(Gob g) {
	try {
	    ResDrawable d = g.getattr(ResDrawable.class);
	    if(d == null)
		return(-1);
	    MessageBuf m = d.sdt();
	    long v = 0;
	    int n = 0;
	    while(!m.eom() && (n < 4)) {
		v |= ((long)m.uint8()) << (8 * n);
		n++;
	    }
	    return((n == 0) ? -1 : v);
	} catch(RuntimeException e) {
	    return(-1);
	}
    }

    private static String resname(Indir<Resource> r) {
	try {
	    return((r == null) ? "?" : r.get().name);
	} catch(Loading l) {
	    return("?");
	}
    }

    /* Everything that can show an object's state, one line each: marker, overlays (a barrel's
     * contents plaque), and for animals and people the body parts, gear and poses drawn. */
    public static List<String> looklines(Gob g) {
	List<String> ret = new ArrayList<>();
	ret.add("marker " + marker(g));
	List<String> ols = new ArrayList<>();
	synchronized(g) {
	    for(Gob.Overlay ol : g.ols) {
		if((ol.spr != null) && (ol.spr.res != null))
		    ols.add(ol.spr.res.name);
	    }
	}
	if(!ols.isEmpty())
	    ret.add("overlays " + ols);
	Drawable d = g.getattr(Drawable.class);
	if(d instanceof Composite) {
	    Composite cp = (Composite)d;
	    List<String> mods = new ArrayList<>(), equ = new ArrayList<>(), poses = new ArrayList<>();
	    for(Composited.MD md : new ArrayList<>(cp.comp.cmod)) {
		List<String> tex = new ArrayList<>();
		if(md.tex != null) {
		    for(ResData t : md.tex)
			tex.add(resname(t.res));
		}
		mods.add(resname(md.mod) + (tex.isEmpty() ? "" : (" " + tex)));
	    }
	    for(Composited.ED ed : new ArrayList<>(cp.comp.cequ))
		equ.add((ed.res == null) ? "?" : resname(ed.res.res));
	    for(ResData p : new ArrayList<>(cp.seenposes))
		poses.add(resname(p.res));
	    ret.add("parts " + mods);
	    if(!equ.isEmpty())
		ret.add("gear " + equ);
	    if(!poses.isEmpty())
		ret.add("poses " + poses);
	}
	return(ret);
    }

    public static String looks(Gob g) {
	return(String.join(", ", looklines(g)));
    }

    /* Does this stockpile look full (marker 31), so it needn't be visited? */
    public static boolean pilefull(Gob g) {
	return(marker(g) == GameFacts.i("mark.pile.full"));
    }

    /*
     * Whether a chest or cupboard looks full (marker bits 4+8+16). False for
     * other containers and when unknown.
     */
    public static boolean containerfull(Gob g) {
	String nm = resname(g);
	if((nm == null) || !(nm.equals(GameFacts.s("obj.chest")) || nm.equals(GameFacts.s("obj.cupboard"))))
	    return(false);
	long m = marker(g);
	return((m >= 0) && ((m & 28) == 28));
    }

    /* Is a placement ghost waiting (after item-acting on the ground with a pile-able item)? */
    public boolean placing() {
	return(gui.map.placingready());
    }

    /* Places the current placement ghost at mc (mods: UI.MOD_SHIFT to fill a new pile at once). */
    public void place(Coord2d mc, int mods) {
	mapmsg("place", mc.floor(OCache.posres), 0, 1, mods);
    }

    /* Places the ghost of a carried object at mc facing angle a (radians). */
    public void placeat(Coord2d mc, double a, int mods) {
	mapmsg("place", mc.floor(OCache.posres), (int)Math.round(a * 32768 / Math.PI), 1, mods);
    }

    /* Is the player carrying gob g (lifted, it follows the player)? */
    public static boolean carried(Gob g) {
	return((g != null) && (g.getattr(Following.class) != null));
    }

    /* The open window titled cap, or null. */
    public Window window(String cap) {
	synchronized(ui) {
	    for(Window w : gui.children(Window.class)) {
		if(cap.equals(w.cap) && w.visible())
		    return(w);
	    }
	}
	return(null);
    }

    /* Every label text inside widget w (e.g. a cistern window's "1050.46 l of Swill"). */
    public List<String> texts(Widget w) {
	List<String> ret = new ArrayList<>();
	synchronized(ui) {
	    for(Widget c : w.children(Widget.class)) {
		if(c instanceof Label) {
		    if(((Label)c).texts != null)
			ret.add(((Label)c).texts);
		} else if(!(c instanceof Button)) {
		    /* Other widgets (barrel and cistern contents are drawn by
		     * widgets of their own, not Labels): any text they hold. */
		    ret.addAll(fieldtexts(c));
		}
	    }
	}
	return(ret);
    }

    /* Strings and Texts held in the fields of a widget's own class (not Widget's). */
    public static List<String> fieldtexts(Widget c) {
	List<String> ret = new ArrayList<>();
	digtexts(c, ret, 0, Collections.newSetFromMap(new IdentityHashMap<>()));
	return(ret);
    }

    /*
     * Text found in an object's fields, a few levels deep. Needed for widgets
     * whose code comes from the server, such as the barrel window.
     */
    private static void digtexts(Object o, List<String> ret, int depth, Set<Object> seen) {
	if((o == null) || (depth > 4) || !seen.add(o))
	    return;
	if(o instanceof String) {
	    String s = (String)o;
	    if(!s.trim().isEmpty() && !ret.contains(s))
		ret.add(s);
	    return;
	}
	if(o instanceof Text) {
	    digtexts(((Text)o).text, ret, depth + 1, seen);
	    return;
	}
	if(o instanceof Collection) {
	    for(Object x : (Collection<?>)o)
		digtexts(x, ret, depth + 1, seen);
	    return;
	}
	if(o instanceof Object[]) {
	    for(Object x : (Object[])o)
		digtexts(x, ret, depth + 1, seen);
	    return;
	}
	/* Only look inside the widget itself and item infos, not the whole UI. */
	if(!((o instanceof Widget) || (o instanceof ItemInfo)) || ((depth > 0) && (o instanceof Widget)))
	    return;
	for(Class<?> cl = o.getClass(); (cl != null) && (cl != Widget.class) && (cl != Object.class); cl = cl.getSuperclass()) {
	    for(java.lang.reflect.Field f : cl.getDeclaredFields()) {
		if(java.lang.reflect.Modifier.isStatic(f.getModifiers()))
		    continue;
		try {
		    f.setAccessible(true);
		    digtexts(f.get(o), ret, depth + 1, seen);
		} catch(Exception e) {
		}
	    }
	}
    }

    /* Classes and field types of widget w's parts, for the log. */
    public String layout(Widget w) {
	List<String> ret = new ArrayList<>();
	synchronized(ui) {
	    for(Widget c : w.children(Widget.class)) {
		List<String> fs = new ArrayList<>();
		for(Class<?> cl = c.getClass(); (cl != null) && (cl != Widget.class) && (cl != Object.class); cl = cl.getSuperclass()) {
		    for(java.lang.reflect.Field f : cl.getDeclaredFields()) {
			if(!java.lang.reflect.Modifier.isStatic(f.getModifiers()))
			    fs.add(f.getName() + ":" + f.getType().getSimpleName());
		    }
		}
		ret.add(c.getClass().getName() + fs);
	    }
	}
	return(String.join("; ", ret));
    }

    /* Quality shown in widget w, or -1. Read from the item infos its parts hold. */
    public double quality(Widget w) {
	synchronized(ui) {
	    for(Widget c : w.children(Widget.class)) {
		for(List<ItemInfo> info : infolists(c)) {
		    double q = Quality.find(info);
		    if(q >= 0)
			return(q);
		}
	    }
	}
	return(-1);
    }

    /* Lists of item infos kept in a widget's own fields. */
    @SuppressWarnings("unchecked")
    static List<List<ItemInfo>> infolists(Widget c) {
	List<List<ItemInfo>> ret = new ArrayList<>();
	for(Class<?> cl = c.getClass(); (cl != null) && (cl != Widget.class) && (cl != Object.class); cl = cl.getSuperclass()) {
	    for(java.lang.reflect.Field f : cl.getDeclaredFields()) {
		if(java.lang.reflect.Modifier.isStatic(f.getModifiers()))
		    continue;
		try {
		    f.setAccessible(true);
		    Object v = f.get(c);
		    List<ItemInfo> l = new ArrayList<>();
		    if(v instanceof Collection) {
			for(Object x : (Collection<?>)v) {
			    if(x instanceof ItemInfo)
				l.add((ItemInfo)x);
			}
		    } else if(v instanceof ItemInfo[]) {
			l.addAll(Arrays.asList((ItemInfo[])v));
		    } else if(v instanceof ItemInfo) {
			l.add((ItemInfo)v);
		    }
		    if(!l.isEmpty())
			ret.add(l);
		} catch(Exception e) {
		}
	    }
	}
	return(ret);
    }

    /* The button labelled text inside widget w, or null. */
    public Button button(Widget w, String text) {
	synchronized(ui) {
	    for(Button b : w.children(Button.class)) {
		if((b.text != null) && text.equals(b.text.text))
		    return(b);
	    }
	}
	return(null);
    }

    /* Cancels the current placement (as a right-click would). */
    public void cancelplace() {
	Coord2d me = mypos();
	mapmsg("place", ((me == null) ? Coord2d.z : me).floor(OCache.posres), 0, 3, 0);
    }

    /* Footprint box of the placement ghost relative to its center, or null if unknown. */
    public Packing.Box placingfootprint() {
	Gob pg = gui.map.placingob();
	if(pg == null)
	    return(null);
	try {
	    Drawable d = pg.getattr(Drawable.class);
	    Resource res = (d == null) ? null : d.getres();
	    if(res == null)
		return(null);
	    List<Coord2d[]> sh = GobBox.shapes(res);
	    if(sh.isEmpty())
		return(null);
	    Packing.Box b = null;
	    for(Coord2d[] p : sh) {
		Packing.Box pb = Packing.Box.of(p);
		b = (b == null) ? pb : new Packing.Box(Math.min(b.x1, pb.x1), Math.min(b.y1, pb.y1), Math.max(b.x2, pb.x2), Math.max(b.y2, pb.y2));
	    }
	    return(b);
	} catch(Loading l) {
	    return(null);
	}
    }

    /*
     * World footprint boxes of the objects around tile area a (grown by a
     * margin): collision shapes, or players'/animals' approximate ones,
     * turned the way each faces. The player is left out (it moves).
     */
    public List<Packing.Box> footprints(Area a, double margin) {
	List<Packing.Box> ret = new ArrayList<>();
	Gob me = player();
	double x1 = a.ul.x * MCache.tilesz.x - margin, y1 = a.ul.y * MCache.tilesz.y - margin;
	double x2 = a.br.x * MCache.tilesz.x + margin, y2 = a.br.y * MCache.tilesz.y + margin;
	for(Gob g : gobs(g -> (me == null) || (g.id != me.id))) {
	    if((g.rc.x < x1) || (g.rc.x > x2) || (g.rc.y < y1) || (g.rc.y > y2))
		continue;
	    List<Coord2d[]> sh;
	    try {
		Drawable d = g.getattr(Drawable.class);
		Resource res = (d == null) ? null : d.getres();
		if(res == null)
		    continue;
		sh = Sites.shapes(g, res);
		if(sh.isEmpty()) {
		    Coord2d[] cr = GobBox.fallback(res.name);
		    if(cr != null)
			sh = Collections.singletonList(cr);
		}
	    } catch(Loading l) {
		continue;
	    }
	    for(Coord2d[] p : sh) {
		Coord2d[] wp = new Coord2d[p.length];
		for(int i = 0; i < p.length; i++)
		    wp[i] = p[i].rot(g.a).add(g.rc);
		ret.add(Packing.Box.of(wp));
	    }
	}
	return(ret);
    }

    /* The open stockpile window, or null. */
    public ISBox pilewnd() {
	synchronized(ui) {
	    for(ISBox b : gui.children(ISBox.class)) {
		if(b.visible())
		    return(b);
	    }
	}
	return(null);
    }

    /* Resource name of tile tc, e.g. "gfx/tiles/field"; null if not loaded. */
    public String tilename(Coord tc) {
	try {
	    MCache map = ui.sess.glob.map;
	    Resource r = map.tilesetr(map.gettile(tc));
	    return((r == null) ? null : r.name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /*
     * Plowed (or unknown) ground. Right-clicking it with a plantable item
     * plants it, so items are never item-acted onto such tiles.
     */
    public boolean plowed(Coord tc) {
	String t = tilename(tc);
	return((t == null) || t.contains(GameFacts.s("tile.field")));
    }

    /*
     * How many of each kind the character had on when the job started. Never dropped by any job: a kind
     * is dropped only while more of it are carried than that (one dug up or gathered on top).
     */
    public final Map<String, Integer> protect = new HashMap<>();
    private final Set<String> refused = new HashSet<>();

    public void protectowned() {
	protect.putAll(EquipSets.owned(this));
    }

    /* True (and logged once per kind) when dropping item res would take one of those carried at the start. */
    public boolean isprotected(String res) {
	if(res == null)
	    return(false);
	int had = protect.getOrDefault(Inv.shortname(res), 0);
	if((had == 0) || (EquipSets.owned(this).getOrDefault(Inv.shortname(res), 0) > had))
	    return(false);
	if(refused.add(Inv.shortname(res)))
	    log("Not dropping %s: it was worn or carried when the job started", Inv.shortname(res));
	return(true);
    }

    /* Drops the item held on the cursor onto the ground at the player's feet. */
    public void dropheld() {
	WItem v = gui.vhand;
	if((v != null) && isprotected(itemname(v)))
	    return;
	Coord2d me = mypos();
	if(me != null)
	    mapmsg("drop", Coord.z, me.floor(OCache.posres), 0);
    }

    /* Runs a menu action by name, e.g. act("dig") or act("craft", "...") */
    public void act(String... args) {
	synchronized(ui) {
	    gui.act(args);
	}
    }

    public boolean moving() {
	Gob pl = player();
	return((pl != null) && (pl.getattr(Moving.class) != null));
    }

    public boolean busy() {
	return(moving() || (gui.prog != null));
    }

    /* After a click that starts walking or work: until the character is busy, at most cap ms. */
    public boolean waitstart(long cap) {
	return(waitfor(this::busy, cap));
    }

    /* After stopaction: until the character is neither walking nor working, at most cap ms. */
    public boolean waitstopped(long cap) {
	return(waitfor(() -> !busy(), cap));
    }

    /*
     * After an action chosen on an object: true once the hourglass shows. False when the character
     * stopped moving and no hourglass came within 0.25 s (owner: it can't get to the object), or,
     * never having moved, none came within 1.5 s (seen: up to 0.9 s standing beside it).
     */
    public boolean workstarted(long timeout) {
	long start = System.currentTimeMillis(), still = 0, sent = lastaction;
	boolean moved = false;
	try(AutoCloseable h = Needs.hold()) {
	    while(System.currentTimeMillis() - start < timeout) {
		check();
		long now = System.currentTimeMillis();
		/* An hourglass at any moment since the action counts, even one already gone (owner: some
		 * interactions last less than 0.25 s). */
		if((gui.prog != null) || (progseen >= sent))
		    return(true);
		if(moving()) {
		    moved = true;
		    still = 0;
		} else if(moved) {
		    if(still == 0)
			still = now;
		    else if(now - still >= 250)
			return(progseen >= sent);
		} else if(now - start >= 1500) {
		    return(progseen >= sent);
		}
		sleep(50);
	    }
	} catch(Stopped e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
	return((gui.prog != null) || (progseen >= sent));
    }

    /*
     * Uses a menu action as its menu button would, by resource name (e.g.
     * "paginae/act/handplow"). False if the character has no such action.
     */
    public boolean menuact(String resname) {
	synchronized(ui) {
	    if(gui.menu == null)
		return(false);
	    for(MenuGrid.Pagina p : gui.menu.paginae) {
		try {
		    if(resname.equals(p.res().name) && (p.button() != null)) {
			touch();
			p.button().use(new MenuGrid.Interaction(1, 0));
			return(true);
		    }
		} catch(Loading l) {
		}
	    }
	}
	return(false);
    }

    /* Answers the map's area-select cursor (after an action like Hand plow) with tile area a. */
    public boolean selectarea(Area a) {
	return(selectarea(a, 0, 3000));
    }

    /*
     * Answers an area-select step with tile area a. Planting may only change
     * the cursor without a selection box, so either counts.
     */
    public boolean selectarea(Area a, int mods, long timeout) {
	if(!waitfor(() -> gui.map.selecting() || areacursor(), timeout))
	    return(false);
	mapmsg("sel", a.ul, a.br.sub(1, 1), mods);
	return(true);
    }

    /* Is the cursor the area cursor ("harvest", e.g. after right-clicking seeds to plant)? */
    public boolean areacursor() {
	return(cursoris("harvest"));
    }

    /*
     * An action's cursor (Destroy, Dig, Carry...) still on the map: a click on the ground then doesn't walk.
     * Dropped with a right-click where the character stands (Mario Demoerez stuck 2026-12-23 after a
     * Destroy cut short by a milk run). An item held on the cursor is left alone.
     */
    public void dropactioncursor() {
	if((gui == null) || (gui.map == null) || holding())
	    return;
	String nm = null;
	try {
	    if(gui.map.cursor != null)
		nm = gui.map.cursor.get().name;
	} catch(Loading l) {
	    return;
	}
	if((nm == null) || nm.equals("gfx/hud/curs/arw"))
	    return;
	Coord2d me = mypos();
	if(me == null)
	    return;
	log("Dropping the %s cursor before walking", nm.substring(nm.lastIndexOf('/') + 1));
	rclickmap(me);
	waitfor(() -> {
		try {
		    return((gui.map.cursor == null) || gui.map.cursor.get().name.equals("gfx/hud/curs/arw"));
		} catch(Loading l) {
		    return(false);
		}
	    }, 2000);
    }

    /* Is the cursor one whose resource name contains part (an action's cursor, "dig")? */
    public boolean cursoris(String part) {
	for(Widget w : new Widget[] {gui.map, gui, ui.root}) {
	    try {
		if((w != null) && (w.cursor != null) && w.cursor.get().name.contains(part))
		    return(true);
	    } catch(Loading l) {
	    }
	}
	return(false);
    }

    /* Waits until the player has been idle (not moving, no progress bar) for quiet ms; false on timeout. */
    public boolean waitquiet(long quiet, long timeout) {
	long end = System.currentTimeMillis() + timeout;
	long since = System.currentTimeMillis();
	while(System.currentTimeMillis() < end) {
	    check();
	    if(busy()) {
		touch();
		since = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - since >= quiet) {
		return(true);
	    }
	    sleep(200);
	}
	return(false);
    }

    /* Waits until the player has stopped moving and no progress bar is shown. */
    public boolean waitidle(long timeout) {
	sleep(200); /* Give the server time to start the action. */
	return(waitfor(() -> {
		    if(busy()) {
			touch(); /* Long actions (crafting, harvesting) are progress, not stalls. */
			return(false);
		    }
		    return(true);
		}, timeout));
    }

    /* Flower (right-click) menus */

    public FlowerMenu flowermenu() {
	for(FlowerMenu m : ui.root.children(FlowerMenu.class))
	    return(m);
	return(null);
    }

    /* Waits for a flower menu and picks the option named opt. Closes the menu if it is missing. */
    public boolean choose(String opt, long timeout) {
	/* A late menu is still taken: 2 s more before giving up, so none is left open behind. */
	if(!waitfor(() -> {FlowerMenu m = flowermenu(); return((m != null) && (m.opts != null));}, timeout + 2000))
	    return(false);
	FlowerMenu m = flowermenu();
	synchronized(ui) {
	    for(FlowerMenu.Petal p : m.opts) {
		if(p.name.equals(opt)) {
		    touch();
		    m.wdgmsg("cl", p.num, 0);
		    return(true);
		}
	    }
	    m.wdgmsg("cl", -1);
	}
	return(false);
    }

    /* Qualities of placed objects read this session, by object id. */
    private static final Map<Long, Double> objqs = new HashMap<>();

    /*
     * The quality of placed object g: the Inspect action and a click on it, and the game's message
     * "Quality: N". Read once a session per object. -1 when no answer came.
     */
    public double objquality(Gob g) {
	synchronized(objqs) {
	    Double k = objqs.get(g.id);
	    if(k != null)
		return(k);
	}
	try(Timing.Span t = Timing.begin("inspecting")) {
	    String pre = GameFacts.s("msg.quality");
	    long before = gui.lastmsgat;
	    act(GameFacts.s("act.inspect"));
	    sleep(300);
	    clickgob(g, 1, 0);
	    double[] q = {-1};
	    waitfor(() -> {
		    String m = gui.lastmsgtext;
		    if((gui.lastmsgat == before) || (m == null) || !m.startsWith(pre))
			return(false);
		    try {
			q[0] = Double.parseDouble(m.substring(pre.length()).trim());
		    } catch(NumberFormatException e) {
		    }
		    return(true);
		}, 4000);
	    rclickmap(mypos());
	    sleep(200);
	    if(q[0] >= 0) {
		synchronized(objqs) {objqs.put(g.id, q[0]);}
	    }
	    return(q[0]);
	}
    }

    /*
     * Right-clicks inventory item w and picks opt from its menu. The menu can be slow while the last
     * action finishes, so the character is let finish first, and a menu that hasn't come in 0.25 s is
     * asked for again (3 tries). False only when no menu came or it lacks opt.
     */
    public boolean itemmenu(WItem w, String opt) {
	return(itemmenu(w.item, opt));
    }

    /* The same for one item of a stack (single). */
    public boolean itemmenu(GItem it, String opt) {
	for(int a = 0; a < 3; a++) {
	    waitquiet(300, 8000);
	    /* A menu still showing from the option picked just before (it takes a moment to go) would be
	     * taken for this item's and lack opt: dead ducks went unplucked that way (2026-12-27). */
	    if(!waitfor(() -> flowermenu() == null, 1500))
		closemenu();
	    touch(); synchronized(ui) {it.wdgmsg("iact", Coord.z, 0);}
	    if(waitfor(() -> {FlowerMenu m = flowermenu(); return((m != null) && (m.opts != null));}, 250))
		return(choose(opt, 500));
	    String nm;
	    try {
		nm = ItemKind.of(it);
	    } catch(Loading l) {
		nm = null;
	    }
	    note("No menu on %s yet; trying again", Inv.shortname(nm));
	}
	return(false);
    }

    /* Right-clicks a gob and picks a flower-menu option, e.g. ("Harvest"). */
    public boolean interact(Gob gob, String opt) {
	approach(gob, 1.5 * MCache.tilesz.x);
	/* The walk up to it ends first: workstarted takes a stop after the action as not getting there. */
	waitstopped(10000);
	/* A menu still open from before would take this click's place. */
	closemenu();
	emptyhand(null);
	rclick(gob);
	return(choose(opt, 3000));
    }

    /* Inventory */

    public Inventory maininv() {return(gui.maininv);}

    public List<WItem> items(Inventory inv) {
	List<WItem> ret = new ArrayList<>();
	if(inv == null)
	    return(ret);
	synchronized(ui) {
	    for(Widget w = inv.child; w != null; w = w.next) {
		if(w instanceof WItem)
		    ret.add((WItem)w);
	    }
	}
	return(ret);
    }

    /*
     * How many single items w is: a stack (e.g. harvested onions, one
     * inventory item holding several) counts the items inside it.
     */
    public static int units(WItem w) {
	Widget c = w.item.contents;
	if(c != null) {
	    int n = 0;
	    for(Widget ch = c.child; ch != null; ch = ch.next) {
		if(ch instanceof GItem)
		    n++;
	    }
	    if(n > 0)
		return(n);
	}
	/* Seeds and the like: one item with an amount (up to 50 seeds). */
	try {
	    for(ItemInfo inf : w.item.info()) {
		if(inf instanceof GItem.NumberInfo) {
		    int n = ((GItem.NumberInfo)inf).itemnum();
		    if(n > 0)
			return(n);
		}
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	}
	return(1);
    }

    /* One single item to act on: one from inside a stack, else w's own item. */
    public static GItem single(WItem w) {
	Widget c = w.item.contents;
	if(c != null) {
	    for(Widget ch = c.child; ch != null; ch = ch.next) {
		if(ch instanceof GItem)
		    return((GItem)ch);
	    }
	}
	return(w.item);
    }

    /* Shift+right-click on an item (e.g. a single onion from a stack, to plant it). */
    public void iactshift(GItem it) {
	touch(); synchronized(ui) {it.wdgmsg("iact", Coord.z, UI.MOD_SHIFT);}
    }

    public static String itemname(WItem w) {
	try {
	    String nm = ItemKind.of(w.item);
	    /* A stack that doesn't say its kind itself: that of the items in it. */
	    return((ItemKind.any(nm) && (single(w) != w.item)) ? ItemKind.of(single(w)) : nm);
	} catch(Loading l) {
	    return(null);
	}
    }

    public List<WItem> items(Inventory inv, String... patterns) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : items(inv)) {
	    String nm = itemname(w);
	    if(nm == null)
		continue;
	    for(String p : patterns) {
		if(nm.contains(p)) {
		    ret.add(w);
		    break;
		}
	    }
	}
	return(ret);
    }

    private boolean[][] occupancy(Inventory inv) {
	boolean[][] used = new boolean[inv.isz.x][inv.isz.y];
	boolean[] mask = inv.sqmask;
	if(mask != null) {
	    for(int i = 0; i < mask.length; i++) {
		if(mask[i])
		    used[i % inv.isz.x][i / inv.isz.x] = true;
	    }
	}
	for(WItem w : items(inv)) {
	    Coord ul = w.c.sub(1, 1).div(Inventory.sqsz);
	    Coord sz = w.sz.add(Inventory.sqsz).sub(1, 1).div(Inventory.sqsz);
	    for(int x = ul.x; x < ul.x + sz.x; x++) {
		for(int y = ul.y; y < ul.y + sz.y; y++) {
		    if((x >= 0) && (y >= 0) && (x < inv.isz.x) && (y < inv.isz.y))
			used[x][y] = true;
		}
	    }
	}
	return(used);
    }

    /* Free single-tile slots in an inventory, accounting for item sizes. */
    public int freeslots(Inventory inv) {
	int n = 0;
	for(boolean[] col : occupancy(inv)) {
	    for(boolean u : col) {
		if(!u)
		    n++;
	    }
	}
	return(n);
    }

    /* An item's size in inventory squares. */
    public static Coord itemsize(WItem w) {
	return(w.sz.add(Inventory.sqsz).sub(1, 1).div(Inventory.sqsz));
    }

    /*
     * How many items of this size fit into the free squares, filling the
     * grid in order (an item needs a free rectangle its size, not just that
     * many free squares).
     */
    public int fitcount(Inventory inv, Coord sz) {
	if((sz.x < 1) || (sz.y < 1))
	    return(0);
	boolean[][] used = occupancy(inv);
	int n = 0;
	for(int y = 0; y + sz.y <= inv.isz.y; y++) {
	    for(int x = 0; x + sz.x <= inv.isz.x; x++) {
		boolean free = true;
		for(int i = x; free && (i < x + sz.x); i++) {
		    for(int j = y; j < y + sz.y; j++) {
			if(used[i][j]) {
			    free = false;
			    break;
			}
		    }
		}
		if(free) {
		    n++;
		    for(int i = x; i < x + sz.x; i++) {
			for(int j = y; j < y + sz.y; j++)
			    used[i][j] = true;
		    }
		}
	    }
	}
	return(n);
    }

    /* The first free rectangle of size sz in an inventory (its top-left square), or null. */
    public Coord fitslot(Inventory inv, Coord sz) {
	boolean[][] used = occupancy(inv);
	for(int y = 0; y + sz.y <= inv.isz.y; y++) {
	    for(int x = 0; x + sz.x <= inv.isz.x; x++) {
		boolean free = true;
		for(int i = x; free && (i < x + sz.x); i++) {
		    for(int j = y; j < y + sz.y; j++) {
			if(used[i][j]) {
			    free = false;
			    break;
			}
		    }
		}
		if(free)
		    return(Coord.of(x, y));
	    }
	}
	return(null);
    }

    /* First free slot in an inventory, or null. */
    public Coord freeslot(Inventory inv) {
	boolean[][] used = occupancy(inv);
	for(int y = 0; y < inv.isz.y; y++) {
	    for(int x = 0; x < inv.isz.x; x++) {
		if(!used[x][y])
		    return(Coord.of(x, y));
	    }
	}
	return(null);
    }

    /* Item quality, or -1 if unknown. See {@link Quality}. */
    public static double q(WItem w) {
	return(Quality.of(w.item));
    }

    /* The main-inventory slot the last taken item came from, so it can go back there. */
    private Coord takenfrom = null;

    /* When an item was last picked up: drinking waits for it to show on the cursor (Needs). */
    public volatile long lasttake = 0;

    public void take(WItem w) {
	lasttake = System.currentTimeMillis();
	if(w.parent == gui.maininv)
	    takenfrom = w.c.sub(1, 1).div(Inventory.sqsz);
	touch(); synchronized(ui) {w.item.wdgmsg("take", Coord.z);}
    }

    /* Picks up one item by itself, e.g. a single onion out of a stack's contents. */
    public void take(GItem it) {
	lasttake = System.currentTimeMillis();
	takenfrom = null;
	touch(); synchronized(ui) {it.wdgmsg("take", Coord.z);}
    }

    /*
     * Empties the cursor into the main inventory: first into the slot the
     * held item was taken from (which fits it, whatever its size), else any
     * free slot. Returns whether the cursor is empty afterwards.
     */
    /*
     * Nothing on the cursor before a right-click that opens a menu or window, or a held item would be
     * used on the object instead. Put back in the inventory; what doesn't fit and drop accepts is dropped.
     * True when the cursor is empty.
     */
    /* What the running job throws away (dug-up junk): dropped from the cursor when it won't fit back. */
    public java.util.function.Predicate<String> junk = null;

    public boolean emptyhand(java.util.function.Predicate<String> drop) {
	if(!holding())
	    return(true);
	if(putback())
	    return(true);
	WItem v = gui.vhand;
	String nm = (v == null) ? null : itemname(v);
	/* A drinking vessel is never junk. */
	boolean vessel = (nm != null) && Arrays.asList(Needs.VESSELS).contains(Inv.shortname(nm).toLowerCase());
	if((v != null) && (((drop != null) && drop.test(nm)) || ((junk != null) && (nm != null) && !vessel && junk.test(nm)))) {
	    dropheld();
	    waitfor(() -> !holding(), 2000);
	} else if((v != null) && !vessel) {
	    /*
	     * Anything else with no room in the inventory (a sawn board that came onto the cursor) goes on the
	     * ground too: held, it would block every tool change and menu from here on. dropheld keeps what was
	     * worn or carried when the job started.
	     */
	    dropheld();
	    if(waitfor(() -> !holding(), 2000))
		log("Dropped the held %s on the ground: no room for it in the inventory", (nm == null) ? "item" : Inv.shortname(nm));
	}
	return(!holding());
    }

    public boolean putback() {
	if(!holding())
	    return(true);
	List<Coord> tries = new ArrayList<>();
	if(takenfrom != null)
	    tries.add(takenfrom);
	Coord fs = freeslot(maininv());
	if(fs != null)
	    tries.add(fs);
	for(Coord sc : tries) {
	    putheld(maininv(), sc);
	    if(waitfor(() -> !holding(), 3000))
		return(true);
	}
	WItem hv = gui.vhand;
	log("Could not put the held item back into the inventory; it is still on the cursor (%s)", (hv == null) ? "?" : itemname(hv));
	return(false);
    }

    /* Shift-click: moves the item to the other open inventory (container <-> main). */
    public void transfer(WItem w) {
	touch(); synchronized(ui) {w.item.wdgmsg("transfer", Coord.z);}
    }

    /* Shift+Ctrl-click: moves every item of this kind to the other open inventory, as far as they fit. */
    public void transferall(WItem w) {
	touch(); synchronized(ui) {w.item.wdgmsg("transfer", Coord.z, -1);}
    }

    /* Ctrl-click: drops the item on the ground. */
    public void drop(WItem w) {
	if(isprotected(itemname(w)))
	    return;
	touch(); synchronized(ui) {w.item.wdgmsg("drop", Coord.z);}
    }

    /* Right-clicks an inventory item (opens its flower menu, e.g. "Drink"). */
    public void iact(WItem w) {
	touch(); synchronized(ui) {w.item.wdgmsg("iact", Coord.z, 0);}
    }

    /* Uses the held item on inventory item w (a held seed pile onto another merges them). */
    public void itemact(WItem w) {
	touch(); synchronized(ui) {w.item.wdgmsg("itemact", 0);}
    }

    /* The same with keys held: Shift+Ctrl combines every item of the kind in w's inventory into full stacks. */
    public void itemact(WItem w, int mods) {
	touch(); synchronized(ui) {w.item.wdgmsg("itemact", mods);}
    }

    /* Puts the held item into an inventory at slot sc. */
    public void putheld(Inventory inv, Coord sc) {
	touch(); synchronized(ui) {inv.wdgmsg("drop", sc);}
    }

    public boolean holding() {
	return(!gui.hand.isEmpty());
    }

    /* Inventories in open windows other than the player's own. */
    public List<Inventory> otherinvs() {
	List<Inventory> ret = new ArrayList<>();
	synchronized(ui) {
	    for(Inventory inv : gui.children(Inventory.class)) {
		if((inv != gui.maininv) && (inv.getparent(Window.class) != null) && inv.visible())
		    ret.add(inv);
	    }
	}
	return(ret);
    }

    /*
     * Right-clicks container g and returns the inventory that opens for it,
     * ignoring inventories that were already open (belt, purse). Null on timeout.
     */
    public Inventory opencontainer(Gob g, int timeout) {
    	try(Timing.Span t = Timing.begin("opening containers")) {
    	    return(opencontainer0(g, timeout));
    	}
    }

    private Inventory opencontainer0(Gob g, int timeout) {
	/* Fixed containers go through Reach; the test benches' approacher keeps the old way. */
	if((approacher == null) && Reach.fixed(g))
	    return(Reach.opencontainer(this, g, timeout));
	Set<Inventory> before = new HashSet<>(otherinvs());
	rclick(g);
	Inventory[] got = {null};
	BooleanSupplier opened = () -> {
	    for(Inventory inv : otherinvs()) {
		if(!before.contains(inv)) {
		    got[0] = inv;
		    return(true);
		}
	    }
	    return(false);
	};
	/* Still walking there by itself: give it until it stops. */
	if(!waitfor(opened, timeout) && moving()) {
	    waitfor(() -> !moving(), 10000);
	    waitfor(opened, 1500);
	}
	if((got[0] == null) && (directgob == g.id)) {
	    /* The game's own walk got stuck on something: walk around to a side and try again. */
	    directgob = 0;
	    note("The way to %s was blocked; walking round to a side", g.rc);
	    if(viaside(g, Double.MAX_VALUE)) {
		rclick(g);
		waitfor(opened, timeout);
	    }
	}
	return(got[0]);
    }

    public void closewindow(Widget w) {
	Window wnd = (w instanceof Window) ? (Window)w : w.getparent(Window.class);
	if(wnd != null) {
	    synchronized(ui) {wnd.wdgmsg("close");}
	}
	backout();
    }

    /* As closewindow, but goes on once the game has taken the window away (at most CLOSEWAIT ms). */
    public static final long CLOSEWAIT = 3000;
    public boolean closewait(Widget w) {
	Window wnd = (w instanceof Window) ? (Window)w : w.getparent(Window.class);
	boolean gone = true;
	if(wnd != null) {
	    synchronized(ui) {wnd.wdgmsg("close");}
	    gone = waitfor(() -> wnd.parent == null, CLOSEWAIT);
	    if(!gone)
		note("The %s window was still open after %d ms; going on", wnd.cap, CLOSEWAIT);
	}
	backout();
	return(gone);
    }

    /* As closewindow, but returns once the game has taken the window away (false if still there after timeout). */
    public boolean closewait(Widget w, long timeout) {
	Window wnd = (w instanceof Window) ? (Window)w : w.getparent(Window.class);
	boolean gone = true;
	if(wnd != null) {
	    synchronized(ui) {wnd.wdgmsg("close");}
	    gone = waitfor(() -> wnd.parent == null, timeout);
	}
	backout();
	return(gone);
    }

    /*
     * The side spot an approach reached is remembered, and after the window
     * closes the character steps back to it if the game's walk moved it. Only
     * within 3 tiles.
     */
    private Coord2d lastside = null;

    /* For other approach logic (RowApproach): the spot to step back to after closewindow. */
    public void setside(Coord2d s) {lastside = s;}

    public void backout() {
	Coord2d s = lastside, me = mypos();
	lastside = null;
	if((s == null) || (me == null))
	    return;
	double d = me.dist(s);
	/* Something may have been put down there meanwhile (a new pile, a trough): then stay. */
	if((d > SIDETOL) && (d < 3 * MCache.tilesz.x) && spotclear(s))
	    walker.walk(s, SIDETOL, Collections.emptySet(), 15000);
    }

    /* Is there room for the character at s: no object's footprint within its reach? */
    public boolean spotclear(Coord2d s) {
	Coord tc = tileof(s);
	double m = GobBox.PLAYERHALF + 1.0;
	for(Packing.Box b : footprints(Area.sized(tc.sub(2, 2), Coord.of(5, 5)), 0)) {
	    if((s.x > b.x1 - m) && (s.x < b.x2 + m) && (s.y > b.y1 - m) && (s.y < b.y2 + m))
		return(false);
	}
	/* A building site reaches further from its middle than the tiles looked at above. */
	for(Gob g : gobs(g -> g.rc.dist(s) < 7 * MCache.tilesz.x)) {
	    for(Coord2d[] p : Sites.ropes(g, Pathfinder.gobres(g))) {
		Coord2d[] w = new Coord2d[p.length];
		for(int i = 0; i < p.length; i++)
		    w[i] = p[i].rot(g.a).add(g.rc);
		Packing.Box b = Packing.Box.of(w);
		if((s.x > b.x1 - m) && (s.x < b.x2 + m) && (s.y > b.y1 - m) && (s.y < b.y2 + m))
		    return(false);
	    }
	}
	return(true);
    }

    /* Character state */

    /* Fill (0..1) of the HUD meter whose resource name contains key, or -1. */
    public double meter(String key) {
	return(meter(gui, key));
    }

    public static double meter(GameUI gui, String key) {
	synchronized(gui.ui) {
	    for(IMeter m : gui.children(IMeter.class)) {
		try {
		    if(m.bg.get().name.contains(key))
			return(m.fill());
		} catch(Loading l) {
		}
	    }
	}
	return(-1);
    }

    public double stamina() {return(meter("stam"));}
    public double energy() {return(meter("nrj"));}

    /*
     * Drinks from the first waterskin/flask/etc. in the main inventory if
     * stamina is below the threshold. Returns false if it could not drink.
     */
    public boolean drinkif(double threshold) {
	double st = stamina();
	if((st < 0) || (st >= threshold))
	    return(true);
	for(WItem w : items(maininv(), "waterskin", "waterflask", "kuksa", "glassjug", "bucket")) {
	    iact(w);
	    if(choose(GameFacts.s("menu.drink"), 2000)) {
		waitidle(15000);
		return(true);
	    }
	}
	log("Stamina low (%.0f%%) and nothing to drink", st * 100);
	return(false);
    }
}
