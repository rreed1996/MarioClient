package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Small arrows on the edge tiles of each shown area's open side, pointing into the area, in the
 * area's colour, a little stronger than its fill (owner). Drawn over the map view each frame from
 * positions worked out once a second, while areas are shown.
 */
public class OpenSideView {
    private static double last = 0;
    private static List<Coord3f[]> segs = new ArrayList<>();
    private static List<Color> cols = new ArrayList<>();
    static final double RANGE = 60 * MCache.tilesz.x;

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	GameUI gui = map.getparent(GameUI.class);
	if(gui == null)
	    return;
	BotManager mgr = BotManager.get(gui);
	if((mgr == null) || !mgr.overlays.enabled)
	    return;
	double now = Utils.rtime();
	if(now - last > 1.0) {
	    last = now;
	    try {
		refresh(mgr, map);
	    } catch(RuntimeException e) {
		/* Map not ready: next second. */
	    }
	}
	List<Coord3f[]> s = segs;
	List<Color> c = cols;
	for(int i = 0; i < s.size(); i++) {
	    Coord3f a = map.screenxf(s.get(i)[0]), b = map.screenxf(s.get(i)[1]);
	    if((a == null) || (b == null))
		continue;
	    g.chcolor(c.get(i));
	    g.line(a.round2(), b.round2(), 2);
	}
	g.chcolor();
    }

    private static void refresh(BotManager mgr, MapView map) {
	MCache mc = map.ui.sess.glob.map;
	Gob pl = map.player();
	if(pl == null)
	    return;
	List<Coord3f[]> ns = new ArrayList<>();
	List<Color> nc = new ArrayList<>();
	double t = MCache.tilesz.x;
	for(Areas.Area a : mgr.areas.all()) {
	    Coord2d d = OpenSide.dir(a);
	    if(a.hidden || (d == null))
		continue;
	    haven.Area r;
	    try {
		r = a.tiles(mgr.lc);
	    } catch(Loading l) {
		continue;
	    }
	    if(r == null)
		continue;
	    Color col = new Color(a.color.getRed(), a.color.getGreen(), a.color.getBlue(), 150);
	    /* The edge tiles on the open side; each arrow points the other way, into the area. */
	    boolean ns2 = (d.y != 0);
	    int n = ns2 ? r.sz().x : r.sz().y;
	    for(int i = 0; i < n; i++) {
		Coord tc;
		if(ns2)
		    tc = Coord.of(r.ul.x + i, (d.y < 0) ? r.ul.y : (r.br.y - 1));
		else
		    tc = Coord.of((d.x < 0) ? r.ul.x : (r.br.x - 1), r.ul.y + i);
		Coord2d mid = Coord2d.of((tc.x + 0.5) * t, (tc.y + 0.5) * t);
		if(mid.dist(pl.rc) > RANGE)
		    continue;
		Coord2d in = d.inv();
		Coord2d tail = mid.add(d.mul(t * 0.3)), tip = mid.add(in.mul(t * 0.3));
		Coord2d side = Coord2d.of(-in.y, in.x).mul(t * 0.18);
		Coord2d back = tip.add(d.mul(t * 0.2));
		try {
		    ns.add(new Coord3f[] {p3(mc, tail), p3(mc, tip)});
		    ns.add(new Coord3f[] {p3(mc, tip), p3(mc, back.add(side))});
		    ns.add(new Coord3f[] {p3(mc, tip), p3(mc, back.sub(side))});
		    nc.add(col); nc.add(col); nc.add(col);
		} catch(Loading l) {
		}
	    }
	}
	segs = ns;
	cols = nc;
    }

    private static Coord3f p3(MCache mc, Coord2d c) {
	return(new Coord3f((float)c.x, (float)c.y, (float)mc.getcz(c) + 1f));
    }
}
