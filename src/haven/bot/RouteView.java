package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Shows the recorded routes on the map while on (pref mc-showroutes): a pink
 * dot per waypoint (doors and stairs: a bigger one with a red rim), a thin
 * white line between waypoints joined into a route (recorded links, and pairs
 * within Navigator.JOIN). Drawn over the map view each frame from positions
 * worked out once a second.
 */
public class RouteView {
    public static boolean on = Utils.getprefb("mc-showroutes", false);
    static final Color DOT = new Color(255, 105, 180), LINE = new Color(255, 255, 255, 200), RIM = new Color(220, 30, 30);
    /* Only waypoints this close to the character are shown. */
    static final double RANGE = 60 * MCache.tilesz.x;

    public static void seton(boolean v) {
	on = v;
	Utils.setprefb("mc-showroutes", v);
	last = 0;
    }

    private static double last = 0;
    private static List<Coord3f> dots = new ArrayList<>();
    private static List<Coord3f> portals = new ArrayList<>();
    private static List<Coord3f[]> lines = new ArrayList<>();

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	if(!on)
	    return;
	GameUI gui = map.getparent(GameUI.class);
	if(gui == null)
	    return;
	double now = Utils.rtime();
	if(now - last > 1.0) {
	    last = now;
	    try {
		refresh(BotManager.get(gui), map);
	    } catch(RuntimeException e) {
		/* Map or graph not ready: try again next second. */
	    }
	}
	g.chcolor(LINE);
	for(Coord3f[] l : lines) {
	    Coord3f a = map.screenxf(l[0]), b = map.screenxf(l[1]);
	    if((a != null) && (b != null))
		g.line(a.round2(), b.round2(), 1);
	}
	int r = UI.scale(5);
	g.chcolor(DOT);
	for(Coord3f d : dots) {
	    Coord3f s = map.screenxf(d);
	    if(s != null)
		g.fellipse(s.round2(), Coord.of(r, r));
	}
	/* Door and stairs waypoints: a bigger pink circle with a red rim. */
	int rr = UI.scale(8), ri = UI.scale(6);
	for(Coord3f d : portals) {
	    Coord3f s = map.screenxf(d);
	    if(s == null)
		continue;
	    g.chcolor(RIM);
	    g.fellipse(s.round2(), Coord.of(rr, rr));
	    g.chcolor(DOT);
	    g.fellipse(s.round2(), Coord.of(ri, ri));
	}
	g.chcolor();
    }

    private static void refresh(BotManager mgr, MapView map) {
	Locator lc = mgr.lc;
	MCache mc = map.ui.sess.glob.map;
	Gob pl = map.player();
	if(pl == null)
	    return;
	Map<Integer, Coord3f> pos = new HashMap<>();
	Map<Integer, Coord2d> flat = new HashMap<>();
	for(NavGraph.Node n : mgr.graph.nodes()) {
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
	List<Coord3f[]> ls = new ArrayList<>();
	Set<Long> seen = new HashSet<>();
	for(NavGraph.Edge e : mgr.graph.edges()) {
	    if(e.portal)
		continue;
	    Coord3f a = pos.get(e.a), b = pos.get(e.b);
	    if((a != null) && (b != null) && seen.add(key(e.a, e.b)))
		ls.add(new Coord3f[] {a, b});
	}
	List<Integer> ids = new ArrayList<>(flat.keySet());
	for(int i = 0; i < ids.size(); i++) {
	    for(int j = i + 1; j < ids.size(); j++) {
		int a = ids.get(i), b = ids.get(j);
		if((flat.get(a).dist(flat.get(b)) <= Navigator.JOIN) && seen.add(key(a, b)))
		    ls.add(new Coord3f[] {pos.get(a), pos.get(b)});
	    }
	}
	List<Coord3f> ps = new ArrayList<>();
	Set<Integer> pid = new HashSet<>();
	for(NavGraph.Edge e : mgr.graph.edges()) {
	    if(e.portal) {
		pid.add(e.a);
		pid.add(e.b);
	    }
	}
	List<Coord3f> ds = new ArrayList<>();
	for(Map.Entry<Integer, Coord3f> e : pos.entrySet())
	    (pid.contains(e.getKey()) ? ps : ds).add(e.getValue());
	dots = ds;
	portals = ps;
	lines = ls;
    }

    private static long key(int a, int b) {
	int lo = Math.min(a, b), hi = Math.max(a, b);
	return(((long)lo << 32) | (hi & 0xffffffffL));
    }
}
