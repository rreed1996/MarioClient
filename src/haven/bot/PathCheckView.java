package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Shows the bots' clear-path check while on (pref mc-pathcheck): holding Shift over an object
 * draws the path rectangle from the character to it (ClearPath), green when clear, red when
 * another hitbox is in it; the hitboxes in the way are outlined in red.
 */
public class PathCheckView {
    public static boolean on = Utils.getprefb("mc-pathcheck", false);
    static final Color CLEAR = new Color(60, 220, 80), BLOCKED = new Color(230, 50, 40);

    public static void seton(boolean v) {
	on = v;
	Utils.setprefb("mc-pathcheck", v);
	target = 0;
    }

    private static volatile long target = 0;
    private static double lasthit = 0, lastcheck = 0;
    private static Coord lastc = null;
    private static List<Coord2d[]> inway = new ArrayList<>();
    private static boolean clear = true;

    /* Called from MapView.tooltip with the mouse position: finds the object under it. */
    public static void hover(MapView map, Coord c) {
	if(!on || !map.ui.modshift) {
	    target = 0;
	    return;
	}
	double now = Utils.rtime();
	if((lastc != null) && lastc.equals(c) && (now - lasthit < 0.5))
	    return;
	if(now - lasthit < 0.1)
	    return;
	lasthit = now;
	lastc = c;
	map.new Hittest(c) {
	    protected void hit(Coord pc, Coord2d mc, ClickData inf) {
		Gob g = null;
		if((inf != null) && (inf.ci instanceof Gob.GobClick))
		    g = ((Gob.GobClick)inf.ci).gob;
		else if((inf != null) && (inf.ci instanceof Composited.CompositeClick))
		    g = ((Composited.CompositeClick)inf.ci).gi.gob;
		target = (g == null) ? 0 : g.id;
	    }
	    protected void nohit(Coord pc) {target = 0;}
	}.run();
    }

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	if(!on || !map.ui.modshift || (target == 0))
	    return;
	Gob pl = map.player();
	Gob t = map.ui.sess.glob.oc.getgob(target);
	if((pl == null) || (t == null) || (t.id == pl.id))
	    return;
	double now = Utils.rtime();
	if(now - lastcheck > 0.1) {
	    lastcheck = now;
	    try {
		List<Coord2d[]> boxes = new ArrayList<>();
		for(Gob b : ClearPath.blockers(map.ui.sess.glob.oc, pl, t))
		    boxes.addAll(ClearPath.hitboxes(b));
		inway = boxes;
		clear = boxes.isEmpty();
	    } catch(Loading l) {
		return;
	    }
	}
	poly(map, g, ClearPath.rect(pl.rc, t.rc), clear ? CLEAR : BLOCKED, 2);
	for(Coord2d[] p : inway)
	    poly(map, g, p, BLOCKED, 1);
	g.chcolor();
    }

    private static void poly(MapView map, GOut g, Coord2d[] p, Color col, double w) {
	g.chcolor(col);
	for(int i = 0; i < p.length; i++) {
	    Coord3f a = map.screenxf(p[i]), b = map.screenxf(p[(i + 1) % p.length]);
	    if((a != null) && (b != null))
		g.line(a.round2(), b.round2(), UI.scale(w));
	}
    }
}
