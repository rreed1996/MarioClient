package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * While a Tree farm's role settings are open and its "Show fallen logs" button is on: for each
 * planting spot of the farm, where a tree there would lie once felled from the farm's chopping side.
 * The logs are drawn in a row along the fall line (orange when the tree kind has been seen falling,
 * grey when it is the num.fall.logs guess), inside the landing strip the bots keep clear (thin
 * outline), with a small square on the trunk's tile. Drawn over the map view each frame from
 * positions worked out every half second, so changed gaps, side or kind show at once.
 */
public class FallPreview {
    static final Color LEARNED = new Color(235, 150, 50, 230), GUESS = new Color(200, 200, 200, 210),
	STRIP = new Color(255, 255, 255, 90), TRUNK = new Color(90, 220, 90, 220);
    static final double RANGE = 60 * MCache.tilesz.x;

    private static volatile Areas.Area shown = null;
    private static double last = 0;
    private static volatile List<Seg> segs = new ArrayList<>();

    private static class Seg {
	final Coord3f a, b;
	final Color col;
	final int w;
	Seg(Coord3f a, Coord3f b, Color col, int w) {this.a = a; this.b = b; this.col = col; this.w = w;}
    }

    public static boolean shown(Areas.Area a) {
	Areas.Area s = shown;
	return((s != null) && (a != null) && (s.id == a.id));
    }

    public static void show(Areas.Area a) {
	shown = a;
	last = 0;
    }

    /* Hides the preview; with an area, only if it is that area's. */
    public static void hide(Areas.Area a) {
	if((a == null) || shown(a)) {
	    shown = null;
	    segs = new ArrayList<>();
	}
    }

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	Areas.Area a = shown;
	if(a == null)
	    return;
	GameUI gui = map.getparent(GameUI.class);
	if(gui == null)
	    return;
	BotManager mgr = BotManager.get(gui);
	if(mgr == null)
	    return;
	double now = Utils.rtime();
	if(now - last > 0.5) {
	    last = now;
	    try {
		refresh(mgr, map, a);
	    } catch(RuntimeException e) {
		/* Map not ready: next time. */
	    }
	}
	for(Seg sg : segs) {
	    Coord3f p = map.screenxf(sg.a), q = map.screenxf(sg.b);
	    if((p == null) || (q == null))
		continue;
	    g.chcolor(sg.col);
	    g.line(p.round2(), q.round2(), sg.w);
	}
	g.chcolor();
    }

    private static void refresh(BotManager mgr, MapView map, Areas.Area a) {
	MCache mc = map.ui.sess.glob.map;
	Gob pl = map.player();
	if(pl == null)
	    return;
	Trees.Farm f = Trees.farm(a);
	if(f == null)
	    return;
	haven.Area r;
	try {
	    r = a.tiles(mgr.lc);
	} catch(Loading l) {
	    return;
	}
	if(r == null)
	    return;
	List<Seg> ns = new ArrayList<>();
	double t = MCache.tilesz.x;
	double[] fall = TreeFall.forkind(f.kind);
	double[] log = TreeFall.logsize();
	boolean learned = fall[3] > 0;
	int n = (int)fall[2];
	Coord2d d = TreeFall.unit(f.fallstep());
	/* The logs lie end to end from the trunk's edge out to the furthest seen. */
	double start = t / 2, end = Math.max(start + log[0], fall[0] - TreeFall.MARGIN);
	double step = (n > 1) ? Math.max(0, (end - start - log[0]) / (n - 1)) : 0;
	Color lc = learned ? LEARNED : GUESS;
	for(Coord tc : Trees.spots(r, f.ew, f.ns)) {
	    Coord2d mid = Coord2d.of((tc.x + 0.5) * t, (tc.y + 0.5) * t);
	    if(mid.dist(pl.rc) > RANGE)
		continue;
	    try {
		/* The trunk's tile, a small square. */
		Coord2d[] sq = ClearPath.rect(mid.sub(d.mul(t * 0.2)), mid.add(d.mul(t * 0.2)), t * 0.4);
		poly(mc, sq, TRUNK, 2, ns);
		/* The landing strip the bots keep clear. */
		poly(mc, ClearPath.rect(mid, mid.add(d.mul(fall[0])), 2 * fall[1]), STRIP, 1, ns);
		for(int i = 0; i < n; i++) {
		    double a0 = start + (i * step);
		    Coord2d[] lg = ClearPath.rect(mid.add(d.mul(a0)), mid.add(d.mul(a0 + log[0])), Math.max(log[1], 2.0));
		    poly(mc, lg, lc, 2, ns);
		    /* A line down the middle, so a log reads as one. */
		    ns.add(new Seg(p3(mc, mid.add(d.mul(a0))), p3(mc, mid.add(d.mul(a0 + log[0]))), lc, 2));
		}
	    } catch(Loading l) {
	    }
	}
	/* Hidden while this was worked out: stays hidden. */
	if(shown == a)
	    segs = ns;
    }

    private static void poly(MCache mc, Coord2d[] p, Color c, int w, List<Seg> ns) {
	for(int i = 0; i < p.length; i++)
	    ns.add(new Seg(p3(mc, p[i]), p3(mc, p[(i + 1) % p.length]), c, w));
    }

    private static Coord3f p3(MCache mc, Coord2d c) {
	return(new Coord3f((float)c.x, (float)c.y, (float)mc.getcz(c) + 1f));
    }
}
