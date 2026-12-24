package haven.bot;

import haven.*;
import java.util.*;

/*
 * Building sites: the roped-off ground round a building sign, which can't be walked into, and
 * getting to a place beside one. The sign's own state data starts with the outline of the ropes.
 */
public class Sites {
    /* Travel to a site ends at most this far from its middle, more for a big one (past its edge by EDGE). */
    static final double NEAR = 8 * MCache.tilesz.x, EDGE = 4 * MCache.tilesz.x;
    /* Beside a site: standing within this of its ropes, with a walk to them no longer than DETOUR times the straight way. */
    static final double BESIDE = 3 * MCache.tilesz.x, DETOUR = 1.5;
    /* Spots to walk to lie this far from the footprint; the second only when none at the first is free. */
    static final double[] OUT = {1.5 * MCache.tilesz.x, 0.75 * MCache.tilesz.x};
    /* Clear of the footprint by this, a building can be placed on it. */
    public static final double CLEAR = MCache.tilesz.x;

    /* The ropes of a building sign in its own frame; empty for anything else, or when it has none. */
    public static List<Coord2d[]> ropes(Gob g, Resource res) {
	if((res == null) || !res.name.equals(GameFacts.s("obj.consobj")))
	    return(Collections.emptyList());
	try {
	    ResDrawable d = g.getattr(ResDrawable.class);
	    return((d == null) ? Collections.emptyList() : outline(d.sdt()));
	} catch(RuntimeException e) {
	    return(Collections.emptyList());
	}
    }

    /*
     * An outline as the game sends it: a byte with the kind (high half) and the scale (low half, a power
     * of two times a tile), then corners as signed fractions of that. Kinds: 0 several polygons, 1 none,
     * 2 one polygon, 3 a rectangle.
     */
    static List<Coord2d[]> outline(Message m) {
	int h = m.uint8();
	double s = MCache.tilesz.x * (1 << (h & 0xf));
	int[] n;
	switch(h >> 4) {
	case 0:
	    n = new int[m.uint8()];
	    for(int i = 0; i < n.length; i++)
		n[i] = m.uint8();
	    break;
	case 2:
	    n = new int[] {m.uint8()};
	    break;
	case 3: {
	    double x1 = m.snorm8() * s, y1 = m.snorm8() * s, x2 = m.snorm8() * s, y2 = m.snorm8() * s;
	    return(Collections.singletonList(GobBox.rect(x1, y1, x2, y2)));
	}
	default:
	    return(Collections.emptyList());
	}
	List<Coord2d[]> ret = new ArrayList<>();
	for(int c : n) {
	    Coord2d[] p = new Coord2d[c];
	    for(int i = 0; i < c; i++) {
		double x = m.snorm8() * s, y = m.snorm8() * s;
		p[i] = Coord2d.of(x, y);
	    }
	    ret.add(p);
	}
	return(ret);
    }

    /* An object's shape in its own frame: a building sign's ropes, else its resource's (GobBox.shapes). */
    public static List<Coord2d[]> shapes(Gob g, Resource res) {
	List<Coord2d[]> r = ropes(g, res);
	return(r.isEmpty() ? GobBox.shapes(res) : r);
    }

    /* The box {x1, y1, x2, y2} round the ropes of the sign standing at c, from c, or null when none is in view. */
    private static double[] boxat(BotContext ctx, Coord2d c) {
	Gob g = ctx.nearest(ctx.gobs(o -> (o.rc.dist(c) < MCache.tilesz.x) && GameFacts.s("obj.consobj").equals(BotContext.resname(o))));
	if(g == null)
	    return(null);
	double[] b = null;
	for(Coord2d[] p : ropes(g, Pathfinder.gobres(g))) {
	    for(Coord2d v : p) {
		Coord2d w = v.rot(g.a).add(g.rc).sub(c);
		b = (b == null) ? new double[] {w.x, w.y, w.x, w.y}
		    : new double[] {Math.min(b[0], w.x), Math.min(b[1], w.y), Math.max(b[2], w.x), Math.max(b[3], w.y)};
	    }
	}
	return(b);
    }

    /* The tiles of a site and the ground just outside it: travel ends where this edge can be walked to. */
    private static haven.Area tiles(BotContext ctx, Locator.Loc at, double[] box) {
	Coord2d c = ctx.lc.resolve(at);
	double[] b = (c == null) ? null : (box != null) ? box : boxat(ctx, c);
	if(b == null)
	    return(null);
	double t = MCache.tilesz.x, m = GobBox.PLAYERHALF + Pathfinder.CELL;
	return(new haven.Area(Coord.of((int)Math.floor((c.x + b[0] - m) / t), (int)Math.floor((c.y + b[1] - m) / t)),
			      Coord.of((int)Math.ceil((c.x + b[2] + m) / t), (int)Math.ceil((c.y + b[3] + m) / t))));
    }

    /*
     * Travels to the site at a place and stands beside it. box: the footprint from its middle, as it
     * stands on the map (null: read off the sign there). False when it can't be walked up to.
     */
    public static boolean go(BotContext ctx, Locator.Loc at, double[] box) {
	return(go(ctx, at, box, -1));
    }

    /*
     * The waypoint with the shortest walk from where the character stands beside a site, or -1. Kept before
     * a trip for the way back: from far off, walls round the site aren't loaded and the nearest waypoint
     * can be behind one.
     */
    public static int waypoint(BotContext ctx) {
	Coord2d me = ctx.mypos();
	int best = -1;
	if(me == null)
	    return(best);
	Map<Integer, Double> near = new HashMap<>();
	Map<Integer, Coord2d> pos = new HashMap<>();
	for(NavGraph.Node n : ctx.navnodes()) {
	    Coord2d c;
	    try {
		c = ctx.lc.resolve(n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if((c != null) && (me.dist(c) <= Navigator.NEAR)) {
		near.put(n.id, me.dist(c));
		pos.put(n.id, c);
	    }
	}
	List<Integer> ids = new ArrayList<>(near.keySet());
	ids.sort(Comparator.comparingDouble(near::get));
	double bd = Double.POSITIVE_INFINITY;
	for(int id : ids.subList(0, Math.min(Navigator.STARTS, ids.size()))) {
	    /* No walk is shorter than the straight way. */
	    if(near.get(id) >= bd)
		break;
	    double d = ctx.pathlen(me, pos.get(id));
	    if(d < bd) {
		bd = d;
		best = id;
	    }
	}
	return(best);
    }

    /* The same by way of waypoint by, when a route leads to it (-1: any near the site). */
    public static boolean go(BotContext ctx, Locator.Loc at, double[] box, int by) {
	double near = (box == null) ? NEAR : Math.max(NEAR, Math.max(Math.max(-box[0], box[2]), Math.max(-box[1], box[3])) + EDGE);
	ctx.nav.go(at, near, () -> tiles(ctx, at, box), by);
	Coord2d c = ctx.lc.resolve(at);
	if(c == null)
	    return(false);
	ctx.waitfor(() -> ctx.lc.loaded(c), 3000);
	double[] b = (box != null) ? box : boxat(ctx, c);
	if(b == null) {
	    Coord2d me = ctx.mypos();
	    return((me != null) && (me.dist(c) <= near));
	}
	return(beside(ctx, c, b, 0));
    }

    /* Stands beside the footprint b at c, at least gap clear of it, walking there when need be. */
    public static boolean beside(BotContext ctx, Coord2d c, double[] b, double gap) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(false);
	if(isbeside(ctx, me, c, b, gap))
	    return(true);
	for(double out : OUT) {
	    List<Coord2d> l = new ArrayList<>();
	    Map<Coord2d, Double> len = new HashMap<>();
	    for(Coord2d s : spots(c, b, out)) {
		double d = ctx.spotclear(s) ? ctx.pathlen(me, s) : Double.POSITIVE_INFINITY;
		if(!Double.isInfinite(d)) {
		    l.add(s);
		    len.put(s, d);
		}
	    }
	    l.sort(Comparator.comparingDouble(len::get));
	    for(int i = 0; i < Math.min(3, l.size()); i++) {
		ctx.check();
		if(ctx.walk(l.get(i), MCache.tilesz.x / 2))
		    return(true);
	    }
	}
	ctx.log("Building site at %s: no way to walk up to it from here", BotContext.tileof(c));
	return(false);
    }

    /* Beside it already: near the footprint, clear of it, and nothing to walk round on the way to it. */
    private static boolean isbeside(BotContext ctx, Coord2d me, Coord2d c, double[] b, double gap) {
	Coord2d e = edge(me, c, b);
	double d = me.dist(e);
	if((d <= 0) || (d < gap) || (d > BESIDE))
	    return(false);
	/* The nearest point the character can stand on, off the ropes by its own size. */
	double off = GobBox.PLAYERHALF + (2 * Pathfinder.CELL);
	if(d <= off)
	    return(true);
	Coord2d p = e.add(me.sub(e).norm().mul(off));
	return(ctx.pathlen(me, p) <= (me.dist(p) * DETOUR) + MCache.tilesz.x);
    }

    /* The point of the footprint b at c nearest p; p itself when inside. */
    static Coord2d edge(Coord2d p, Coord2d c, double[] b) {
	return(Coord2d.of(Utils.clip(p.x, c.x + b[0], c.x + b[2]), Utils.clip(p.y, c.y + b[1], c.y + b[3])));
    }

    /* Spots out from each side of the footprint b at c: its middle and towards both ends. */
    static List<Coord2d> spots(Coord2d c, double[] b, double out) {
	List<Coord2d> ret = new ArrayList<>();
	for(double f : new double[] {0.5, 0.15, 0.85}) {
	    double x = c.x + b[0] + ((b[2] - b[0]) * f), y = c.y + b[1] + ((b[3] - b[1]) * f);
	    ret.add(Coord2d.of(c.x + b[0] - out, y));
	    ret.add(Coord2d.of(c.x + b[2] + out, y));
	    ret.add(Coord2d.of(x, c.y + b[1] - out));
	    ret.add(Coord2d.of(x, c.y + b[3] + out));
	}
	return(ret);
    }
}
