package haven.bot;

import haven.*;
import java.util.*;

/*
 * Where the next log goes in a Logs area: rows filled from the side away from where the logs come
 * in, as close as they fit, all facing the way that fits more of them. The character puts each log
 * down standing on the open side of its spot, so it never crosses a log already laid.
 */
public class LogStack {
    /* Kept between two logs, and from the area's edge. */
    public static final double GAP = 0.2, EDGE = 0.3;

    public static class Slot {
	public final Coord2d c, stand;
	public final double a;
	public final Coord2d[] poly;
	Slot(Coord2d c, double a, Coord2d[] poly, Coord2d stand) {this.c = c; this.a = a; this.poly = poly; this.stand = stand;}
    }

    /* The log's footprint at c facing a, in world units. */
    public static Coord2d[] place(double[] r, Coord2d c, double a) {
	Coord2d[] l = GobBox.rect(r[0], r[1], r[2], r[3]);
	Coord2d[] w = new Coord2d[l.length];
	for(int i = 0; i < l.length; i++)
	    w[i] = l[i].rot(a).add(c);
	return(w);
    }

    /*
     * Every spot for a log of footprint r in the area (world corners ul, br), in filling order.
     * open: the unit direction the logs come in from (one of the four). The long way lies across
     * the way in (owner).
     */
    public static List<Slot> slots(double[] r, Coord2d ul, Coord2d br, Coord2d open) {
	return(slots(r, ul, br, open, across(r, open)));
    }

    /* The facing (0 or a quarter turn) that lays the log's long way across the way in (owner). */
    public static double across(double[] r, Coord2d open) {
	boolean ns = Math.abs(open.y) > Math.abs(open.x);
	boolean longx = (r[2] - r[0]) >= (r[3] - r[1]);
	/* Coming from north or south the long way runs east-west (along x), else north-south. */
	return((ns == longx) ? 0 : (Math.PI / 2));
    }

    static List<Slot> slots(double[] r, Coord2d ul, Coord2d br, Coord2d open, double a) {
	List<Slot> ret = new ArrayList<>();
	/* The footprint's extent around its origin once turned. */
	Coord2d[] at0 = place(r, Coord2d.z, a);
	double minx = Double.MAX_VALUE, maxx = -Double.MAX_VALUE, miny = Double.MAX_VALUE, maxy = -Double.MAX_VALUE;
	for(Coord2d p : at0) {
	    minx = Math.min(minx, p.x); maxx = Math.max(maxx, p.x);
	    miny = Math.min(miny, p.y); maxy = Math.max(maxy, p.y);
	}
	double w = maxx - minx, h = maxy - miny;
	double x0 = ul.x + EDGE, y0 = ul.y + EDGE, x1 = br.x - EDGE, y1 = br.y - EDGE;
	int nx = (int)Math.floor(((x1 - x0) + GAP) / (w + GAP)), ny = (int)Math.floor(((y1 - y0) + GAP) / (h + GAP));
	if((nx <= 0) || (ny <= 0))
	    return(ret);
	/* Rows across the open direction, the far one first. */
	boolean ns = Math.abs(open.y) > Math.abs(open.x);
	int rows = ns ? ny : nx, cols = ns ? nx : ny;
	double half = (ns ? h : w) / 2;
	for(int ri = 0; ri < rows; ri++) {
	    /* ri = 0 is the row farthest from the open side. */
	    int row = ns ? ((open.y > 0) ? ri : (rows - 1 - ri)) : ((open.x > 0) ? ri : (rows - 1 - ri));
	    for(int cj = 0; cj < cols; cj++) {
		/* Along a row: left to right as seen from outside the open side (OpenSide.right). */
		boolean fwd = ns ? (open.y > 0) : (open.x < 0);
		int ci = fwd ? cj : (cols - 1 - cj);
		int ix = ns ? ci : row, iy = ns ? row : ci;
		double lx = x0 + (ix * (w + GAP)), ly = y0 + (iy * (h + GAP));
		Coord2d c = Coord2d.of(lx - minx, ly - miny);
		Coord2d mid = Coord2d.of(lx + (w / 2), ly + (h / 2));
		Coord2d stand = mid.add(open.mul(half + GobBox.PLAYERHALF + 1.5));
		ret.add(new Slot(c, a, place(r, c, a), stand));
	    }
	}
	return(ret);
    }

    /* The first slot whose footprint is clear of every obstacle (world polygons), or null. */
    public static Slot next(List<Slot> slots, List<Coord2d[]> obst) {
	for(Slot s : slots) {
	    if(clear(s.poly, obst))
		return(s);
	}
	return(null);
    }

    /* How many slots are clear. */
    public static int free(List<Slot> slots, List<Coord2d[]> obst) {
	int n = 0;
	for(Slot s : slots) {
	    if(clear(s.poly, obst))
		n++;
	}
	return(n);
    }

    public static boolean clear(Coord2d[] p, List<Coord2d[]> obst) {
	for(Coord2d[] o : obst) {
	    if(overlap(p, o))
		return(false);
	}
	return(true);
    }

    /* Do two convex polygons overlap (touching edges don't)? */
    public static boolean overlap(Coord2d[] a, Coord2d[] b) {
	return(!apart(a, b) && !apart(b, a));
    }

    private static boolean apart(Coord2d[] a, Coord2d[] b) {
	for(int i = 0; i < a.length; i++) {
	    Coord2d e = a[(i + 1) % a.length].sub(a[i]);
	    Coord2d n = Coord2d.of(-e.y, e.x);
	    double amin = Double.MAX_VALUE, amax = -Double.MAX_VALUE, bmin = Double.MAX_VALUE, bmax = -Double.MAX_VALUE;
	    for(Coord2d p : a) {
		double d = (p.x * n.x) + (p.y * n.y);
		amin = Math.min(amin, d); amax = Math.max(amax, d);
	    }
	    for(Coord2d p : b) {
		double d = (p.x * n.x) + (p.y * n.y);
		bmin = Math.min(bmin, d); bmax = Math.max(bmax, d);
	    }
	    double eps = 1e-6 * Math.max(1, Math.hypot(n.x, n.y));
	    if((amax <= bmin + eps) || (bmax <= amin + eps))
		return(true);
	}
	return(false);
    }

    /* The one of the four directions nearest to d. */
    public static Coord2d cardinal(Coord2d d) {
	if(Math.abs(d.x) >= Math.abs(d.y))
	    return(Coord2d.of(Math.signum(d.x) == 0 ? 1 : Math.signum(d.x), 0));
	return(Coord2d.of(0, Math.signum(d.y)));
    }
}
