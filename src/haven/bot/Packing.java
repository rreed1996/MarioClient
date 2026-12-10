package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * First-fit placement of a footprint inside an area, scanning rows from the
 * top-left. Footprints are axis-aligned boxes in world units.
 */
public class Packing {
    /* Space kept between footprints, in world units. */
    public static final double GAP = 0.25;
    /* Scan step, in world units. */
    public static final double STEP = 0.5;

    /* An axis-aligned box. */
    public static class Box {
	public final double x1, y1, x2, y2;

	public Box(double x1, double y1, double x2, double y2) {
	    this.x1 = Math.min(x1, x2); this.y1 = Math.min(y1, y2);
	    this.x2 = Math.max(x1, x2); this.y2 = Math.max(y1, y2);
	}

	/* The bounding box of a polygon. */
	public static Box of(Coord2d[] p) {
	    double x1 = Double.MAX_VALUE, y1 = Double.MAX_VALUE, x2 = -Double.MAX_VALUE, y2 = -Double.MAX_VALUE;
	    for(Coord2d c : p) {
		x1 = Math.min(x1, c.x); y1 = Math.min(y1, c.y);
		x2 = Math.max(x2, c.x); y2 = Math.max(y2, c.y);
	    }
	    return(new Box(x1, y1, x2, y2));
	}

	boolean overlaps(Box o, double gap) {
	    return((x1 < o.x2 + gap) && (o.x1 < x2 + gap) && (y1 < o.y2 + gap) && (o.y1 < y2 + gap));
	}

	public String toString() {return(String.format(Locale.ROOT, "(%.2f,%.2f)-(%.2f,%.2f)", x1, y1, x2, y2));}
    }

    /*
     * The center for a new object with footprint fp (relative to its
     * center) inside area (world units), avoiding taken boxes and blocked
     * tiles; null if there is no room.
     */
    public static Coord2d find(Box area, Box fp, List<Box> taken, Predicate<Coord> blocked) {
	double cy0 = area.y1 - fp.y1, cy1 = area.y2 - fp.y2;
	double cx0 = area.x1 - fp.x1, cx1 = area.x2 - fp.x2;
	for(double cy = cy0; cy <= cy1 + 1e-9; cy += STEP) {
	    for(double cx = cx0; cx <= cx1 + 1e-9; cx += STEP) {
		Box at = new Box(cx + fp.x1, cy + fp.y1, cx + fp.x2, cy + fp.y2);
		boolean ok = true;
		for(Box t : taken) {
		    if(at.overlaps(t, GAP)) {
			ok = false;
			/* Skip past this obstacle along the row. */
			cx = Math.max(cx, t.x2 + GAP - fp.x1 - STEP);
			break;
		    }
		}
		if(ok && (blocked != null) && covers(at, blocked))
		    ok = false;
		if(ok)
		    return(Coord2d.of(cx, cy));
	    }
	}
	return(null);
    }

    /*
     * The same, filled from the side farthest from open (the unit direction the character comes
     * from, one of the four), row by row as log stacks are, so a new object never stands between
     * the character and the open side's free room. A null open is the plain order above.
     */
    public static Coord2d find(Box area, Box fp, List<Box> taken, Predicate<Coord> blocked, Coord2d open) {
	if(open == null)
	    return(find(area, fp, taken, blocked));
	boolean ns = Math.abs(open.y) >= Math.abs(open.x);
	double cy0 = area.y1 - fp.y1, cy1 = area.y2 - fp.y2;
	double cx0 = area.x1 - fp.x1, cx1 = area.x2 - fp.x2;
	/* Rows along the open axis, the far one first; along each row, low to high. */
	double r0 = ns ? cy0 : cx0, r1 = ns ? cy1 : cx1, c0 = ns ? cx0 : cy0, c1 = ns ? cx1 : cy1;
	boolean up = ns ? (open.y > 0) : (open.x > 0);
	/* Along a row: left to right as seen from outside the open side looking in (OpenSide.right). */
	boolean fwd = ns ? (open.y > 0) : (open.x < 0);
	int nrows = (int)Math.floor((r1 - r0) / STEP + 1e-9) + 1;
	int ncols = (int)Math.floor((c1 - c0) / STEP + 1e-9) + 1;
	for(int ri = 0; ri < nrows; ri++) {
	    double r = up ? (r0 + ri * STEP) : (r1 - ri * STEP);
	    for(int ci = 0; ci < ncols; ci++) {
		double c = fwd ? (c0 + ci * STEP) : (c1 - ci * STEP);
		double cx = ns ? c : r, cy = ns ? r : c;
		Box at = new Box(cx + fp.x1, cy + fp.y1, cx + fp.x2, cy + fp.y2);
		boolean ok = true;
		for(Box t : taken) {
		    if(at.overlaps(t, GAP)) {
			ok = false;
			/* Skip past this obstacle along the row. */
			double past = fwd ? ((ns ? (t.x2 + GAP - fp.x1) : (t.y2 + GAP - fp.y1)) - c0)
			                  : (c1 - (ns ? (t.x1 - GAP - fp.x2) : (t.y1 - GAP - fp.y2)));
			ci = Math.max(ci, (int)Math.ceil(past / STEP - 1e-9) - 1);
			break;
		    }
		}
		if(ok && (blocked != null) && covers(at, blocked))
		    ok = false;
		if(ok)
		    return(Coord2d.of(cx, cy));
	    }
	}
	return(null);
    }

    /* Does box b cover any blocked tile? */
    private static boolean covers(Box b, Predicate<Coord> blocked) {
	int tx1 = (int)Math.floor(b.x1 / MCache.tilesz.x), tx2 = (int)Math.floor((b.x2 - 1e-6) / MCache.tilesz.x);
	int ty1 = (int)Math.floor(b.y1 / MCache.tilesz.y), ty2 = (int)Math.floor((b.y2 - 1e-6) / MCache.tilesz.y);
	for(int y = ty1; y <= ty2; y++) {
	    for(int x = tx1; x <= tx2; x++) {
		if(blocked.test(Coord.of(x, y)))
		    return(true);
	    }
	}
	return(false);
    }
}
