package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Shows the recorded routes on the map while on (pref mc-showroutes): a running figure icon per
 * waypoint (doors, stairs, ladders, mine holes: a door icon), a thin
 * white line per link (only links join waypoints), the waypoint picked by Link or Unlink from here
 * in blue, and for each area a yellow line to the waypoint its
 * routes end at, or a red cross when none is near enough. Drawn over the map
 * view each frame from positions worked out once a second (areas: every 10 s), on a thread of
 * their own so the picture never waits for them. An area's route end is worked out again only
 * when the area or the waypoints changed (and one area per round every few minutes, for a wall
 * built since): asking the pathfinder for every area every 10 s made the game stutter.
 * Waypoints not joined to the routes both ways (NavCheck, worked out every 10 s) have a ring under
 * their icon: red when cut off or with no links, orange when joined one way only.
 * Only the network chosen in the Waypoints window, or with "all" (pref mc-showallnets) the others dimmer.
 */
public class RouteView {
    public static boolean on = Utils.getprefb("mc-showroutes", false);
    static final Color LINE = new Color(255, 255, 255, 200), RIM = new Color(220, 30, 30);
    static final Color ALINE = new Color(255, 220, 40, 220);
    /* Only waypoints this close to the character are shown. */
    static final double RANGE = 60 * MCache.tilesz.x;

    public static boolean all = Utils.getprefb("mc-showallnets", false);
    static final Color DIM = new Color(255, 255, 255, 70);

    public static void setall(boolean v) {
	all = v;
	Utils.setprefb("mc-showallnets", v);
	last = 0;
    }

    public static void seton(boolean v) {
	on = v;
	Utils.setprefb("mc-showroutes", v);
	last = 0;
	alast = 0;
    }

    private static double last = 0;
    private static volatile List<Coord3f> dots = new ArrayList<>();
    private static volatile List<Coord3f> portals = new ArrayList<>();
    private static volatile List<Coord3f[]> lines = new ArrayList<>();
    private static volatile List<Coord3f> dimdots = new ArrayList<>(), dimportals = new ArrayList<>();
    private static volatile List<Coord3f[]> dimlines = new ArrayList<>();
    private static volatile Coord3f pick = null;
    private static Tex walkicon, dooricon;

    private static Tex icon(boolean door) {
	if(walkicon == null) {
	    int sz = UI.scale(20);
	    walkicon = new TexI(HudIcons.get("wp-walk", sz));
	    dooricon = new TexI(HudIcons.get("wp-door", sz));
	}
	return(door ? dooricon : walkicon);
    }
    static final Color PICK = new Color(60, 150, 255);
    static final Color CUT = new Color(230, 40, 40), ONEWAY = new Color(255, 150, 30);
    private static volatile List<Coord3f> cutdots = new ArrayList<>(), onewaydots = new ArrayList<>();
    private static volatile NavCheck.Result check = null;
    private static double clast = 0;

    /* The connection rings are worked out again at the next refresh (after Check connections). */
    public static void recheck() {
	clast = 0;
	last = 0;
	alast = 0;
	synchronized(ends) {
	    ends.clear();
	}
    }

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	if(!on)
	    return;
	GameUI gui = map.getparent(GameUI.class);
	if(gui == null)
	    return;
	double now = Utils.rtime();
	if((now - last > 1.0) && !working) {
	    last = now;
	    boolean areas = (now - alast > 10.0);
	    if(areas)
		alast = now;
	    working = true;
	    BotManager mgr = BotManager.get(gui);
	    new HackThread(() -> {
		    try {
			try {
			    refresh(mgr, map);
			} catch(RuntimeException e) {
			    /* Map or graph not ready: try again next second. */
			}
			if(areas) {
			    try {
				arealinks(mgr, map, gui);
			    } catch(RuntimeException e) {
			    }
			}
		    } finally {
			working = false;
		    }
	    }, "Route view").start();
	}
	/* The other networks first, faint, so the chosen one draws over them. */
	g.chcolor(DIM);
	for(Coord3f[] l : dimlines) {
	    Coord3f a = map.screenxf(l[0]), b = map.screenxf(l[1]);
	    if((a != null) && (b != null))
		g.line(a.round2(), b.round2(), 1);
	}
	int dsz = UI.scale(20);
	Coord dhalf = Coord.of(dsz / 2, dsz / 2);
	for(int k = 0; k < 2; k++) {
	    for(Coord3f d : (k == 0) ? dimdots : dimportals) {
		Coord3f s = map.screenxf(d);
		if(s != null)
		    g.image(icon(k == 1), s.round2().sub(dhalf), Coord.of(dsz, dsz));
	    }
	}
	g.chcolor(LINE);
	for(Coord3f[] l : lines) {
	    Coord3f a = map.screenxf(l[0]), b = map.screenxf(l[1]);
	    if((a != null) && (b != null))
		g.line(a.round2(), b.round2(), 1);
	}
	/* The waypoint picked by Link or Unlink from here: a blue ring under its icon. */
	int sz = UI.scale(20);
	Coord half = Coord.of(sz / 2, sz / 2);
	Coord3f pk = (Waypoints.picked < 0) ? null : pick;
	if(pk != null) {
	    Coord3f s = map.screenxf(pk);
	    if(s != null) {
		int pr = UI.scale(14);
		g.chcolor(PICK);
		g.fellipse(s.round2(), Coord.of(pr, pr));
	    }
	}
	/* Not joined to the routes both ways: red when cut off, orange when one way only. */
	for(int k = 0; k < 2; k++) {
	    g.chcolor((k == 0) ? CUT : ONEWAY);
	    int cr = UI.scale(13);
	    for(Coord3f d : (k == 0) ? cutdots : onewaydots) {
		Coord3f s = map.screenxf(d);
		if(s != null)
		    g.fellipse(s.round2(), Coord.of(cr, cr));
	    }
	}
	g.chcolor();
	/* A running figure per waypoint, a door at doors, stairs, ladders and mine holes. */
	for(Coord3f d : dots) {
	    Coord3f s = map.screenxf(d);
	    if(s != null)
		g.image(icon(false), s.round2().sub(half), Coord.of(sz, sz));
	}
	for(Coord3f d : portals) {
	    Coord3f s = map.screenxf(d);
	    if(s != null)
		g.image(icon(true), s.round2().sub(half), Coord.of(sz, sz));
	}
	/* Each area's route end: a yellow line from its middle, solid when saved as its arrival
	 * waypoint (Arrival), dashed when only worked out; none within reach: a red cross. */
	g.chcolor(ALINE);
	List<Coord3f[]> al = alines;
	List<Boolean> as = asaved;
	for(int i = 0; i < al.size(); i++) {
	    Coord3f a = map.screenxf(al.get(i)[0]), b = map.screenxf(al.get(i)[1]);
	    if((a == null) || (b == null))
		continue;
	    Coord pa = a.round2(), pb = b.round2();
	    if((i < as.size()) && as.get(i)) {
		g.line(pa, pb, 2);
	    } else {
		double len = pa.dist(pb), dash = UI.scale(6);
		for(double t = 0; t < len; t += 2 * dash) {
		    double t2 = Math.min(len, t + dash);
		    g.line(pa.add(pb.sub(pa).mul(t / len)), pa.add(pb.sub(pa).mul(t2 / len)), 2);
		}
	    }
	}
	g.chcolor(RIM);
	int cr = UI.scale(7);
	for(Coord3f c : crosses) {
	    Coord3f s = map.screenxf(c);
	    if(s == null)
		continue;
	    Coord p = s.round2();
	    g.line(p.add(-cr, -cr), p.add(cr, cr), 3);
	    g.line(p.add(-cr, cr), p.add(cr, -cr), 3);
	}
	g.chcolor();
    }

    private static void refresh(BotManager mgr, MapView map) {
	Locator lc = mgr.lc;
	MCache mc = map.ui.sess.glob.map;
	Gob pl = map.player();
	if(pl == null)
	    return;
	Waypoints.joinonce(lc, mgr.graph);
	Map<Integer, Coord3f> pos = new HashMap<>();
	Map<Integer, Coord2d> flat = new HashMap<>();
	Set<Integer> mine = new HashSet<>();
	String cur = mgr.graph.cur;
	for(NavGraph.Node n : mgr.graph.nodes()) {
	    boolean own = n.net().equals(cur);
	    if(!own && !all)
		continue;
	    if(own)
		mine.add(n.id);
	    Coord2d c;
	    try {
		c = lc.resolve(n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if((c == null) || (c.dist(pl.rc) > RANGE))
		continue;
	    try {
		pos.put(n.id, new Coord3f((float)c.x, (float)c.y, (float)mc.getcz(c) + 1f));
		flat.put(n.id, c);
	    } catch(Loading l) {
	    }
	}
	List<Coord3f[]> ls = new ArrayList<>(), dls = new ArrayList<>();
	Set<Long> seen = new HashSet<>();
	for(NavGraph.Edge e : mgr.graph.edges()) {
	    if(e.portal)
		continue;
	    Coord3f a = pos.get(e.a), b = pos.get(e.b);
	    if((a != null) && (b != null) && seen.add(key(e.a, e.b)))
		((mine.contains(e.a) && mine.contains(e.b)) ? ls : dls).add(new Coord3f[] {a, b});
	}
	List<Coord3f> ps = new ArrayList<>();
	Set<Integer> pid = new HashSet<>();
	for(NavGraph.Edge e : mgr.graph.edges()) {
	    if(e.portal) {
		pid.add(e.a);
		pid.add(e.b);
	    }
	}
	List<Coord3f> ds = new ArrayList<>(), dds = new ArrayList<>(), dps = new ArrayList<>();
	for(Map.Entry<Integer, Coord3f> e : pos.entrySet()) {
	    boolean own = mine.contains(e.getKey());
	    if(pid.contains(e.getKey()))
		(own ? ps : dps).add(e.getValue());
	    else
		(own ? ds : dds).add(e.getValue());
	}
	dots = ds;
	portals = ps;
	lines = ls;
	dimdots = dds;
	dimportals = dps;
	dimlines = dls;
	pick = pos.get(Waypoints.picked);
	double now = Utils.rtime();
	if((check == null) || (now - clast > 10.0)) {
	    clast = now;
	    check = NavCheck.run(mgr.graph, mgr.areas);
	}
	List<Coord3f> cd = new ArrayList<>(), od = new ArrayList<>();
	for(Map.Entry<Integer, Coord3f> e : pos.entrySet()) {
	    if(check.cut.contains(e.getKey()))
		cd.add(e.getValue());
	    else if(check.oneway.contains(e.getKey()))
		od.add(e.getValue());
	}
	cutdots = cd;
	onewaydots = od;
    }

    private static double alast = 0;
    private static volatile boolean working = false;
    private static volatile List<Coord3f[]> alines = new ArrayList<>();
    private static volatile List<Coord3f> crosses = new ArrayList<>();
    private static volatile List<Boolean> asaved = new ArrayList<>();
    private static Pathfinder vpf = null;

    /* An area's route end as last worked out: what it was worked out from, the waypoint (-1: none), and when. */
    private static class End {
	String from;
	int best;
	double at;
    }
    private static final Map<Integer, End> ends = new HashMap<>();
    /* Worked out again unchanged after this long (one area per round), in case of a wall or gate built since. */
    private static final double ENDAGE = 300;

    /*
     * For each area near the character: the waypoint its routes end at (as the
     * planner picks it, Navigator.ends), or a cross when none is near enough.
     * Runs off the render thread every 10 s. The pathfinder is asked only for an area not worked
     * out yet, or whose tiles or the waypoints changed since (see End).
     */
    private static void arealinks(BotManager mgr, MapView map, GameUI gui) {
	if(vpf == null)
	    vpf = new Pathfinder(gui, BotManager.hitboxes());
	Locator lc = mgr.lc;
	MCache mc = map.ui.sess.glob.map;
	Gob pl = map.player();
	if(pl == null)
	    return;
	Collection<NavGraph.Node> nodes = mgr.graph.nodes();
	/* The waypoints as they are now: an edit works every area out again. */
	long gsig = nodes.size();
	for(NavGraph.Node n : nodes)
	    gsig = (gsig * 31) + n.id + (17L * n.loc.encode().hashCode());
	double now = Utils.rtime();
	boolean aged = false;
	List<Coord3f[]> ls = new ArrayList<>();
	List<Coord3f> cs = new ArrayList<>();
	List<Boolean> sv = new ArrayList<>();
	for(Areas.Area a : mgr.areas.all()) {
	    if(a.hidden)
		continue;
	    Coord2d c;
	    try {
		c = lc.resolve(a.center());
	    } catch(RuntimeException e) {
		continue;
	    }
	    if((c == null) || (c.dist(pl.rc) > RANGE))
		continue;
	    Coord3f c3;
	    try {
		c3 = new Coord3f((float)c.x, (float)c.y, (float)mc.getcz(c) + 1f);
	    } catch(Loading l) {
		continue;
	    }
	    haven.Area at;
	    try {
		at = a.tiles(lc);
	    } catch(RuntimeException e) {
		at = null;
	    }
	    String from = gsig + "|" + a.center().encode() + "|" + ((at == null) ? "-" : (at.ul + ":" + at.br));
	    End known;
	    synchronized(ends) {
		known = ends.get(a.id);
	    }
	    int best = -1;
	    /* None found is asked again sooner: the map around it may not have been loaded yet. */
	    boolean old = (known != null) && known.from.equals(from) && (now - known.at > ((known.best < 0) ? ENDAGE / 5 : ENDAGE)) && !aged;
	    if((known != null) && known.from.equals(from) && !old) {
		best = known.best;
	    } else {
		if(old)
		    aged = true;
		Map<Integer, Double> found = Navigator.ends(lc, nodes, a.center(), vpf, null, BotContext.reach(at), at);
		double bd = Double.MAX_VALUE;
		for(Map.Entry<Integer, Double> e : found.entrySet()) {
		    if(e.getValue() < bd) {
			bd = e.getValue();
			best = e.getKey();
		    }
		}
		End ne = new End();
		ne.from = from;
		ne.best = best;
		ne.at = now;
		synchronized(ends) {
		    ends.put(a.id, ne);
		}
	    }
	    /* Worked out with the area loaded: kept as its arrival waypoint (Arrival), unless set by hand. */
	    if((at != null) && (best >= 0))
		Arrival.auto(mgr.areas, mgr.graph, a, best);
	    int arr = Arrival.node(a);
	    boolean saved = (arr >= 0) && (mgr.graph.node(arr) != null);
	    if(saved)
		best = arr;
	    NavGraph.Node n = (best < 0) ? null : mgr.graph.node(best);
	    Coord2d nc = null;
	    try {
		nc = (n == null) ? null : lc.resolve(n.loc);
	    } catch(RuntimeException e) {
	    }
	    if(nc == null) {
		cs.add(c3);
		continue;
	    }
	    try {
		ls.add(new Coord3f[] {c3, new Coord3f((float)nc.x, (float)nc.y, (float)mc.getcz(nc) + 1f)});
		sv.add(saved);
	    } catch(Loading l) {
	    }
	}
	asaved = sv;
	alines = ls;
	crosses = cs;
    }

    private static long key(int a, int b) {
	int lo = Math.min(a, b), hi = Math.max(a, b);
	return(((long)lo << 32) | (hi & 0xffffffffL));
    }
}
