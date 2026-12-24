package haven.bot;

import haven.*;
import java.util.*;

/*
 * Clear path from the character to a target: a rectangle as wide as the character plus 5%,
 * from the character's middle to the near edge of the target's hitbox. Blocked when any hitbox
 * but the character's and the target's overlaps it. Real shapes, the same ones the pathfinder uses.
 */
public class ClearPath {
    /* The character's width as the pathfinder counts a person (Pathfinder.creaturer), plus 5%. */
    public static final double WIDTH = 2 * 3.0 * 1.05;

    /* The rectangle's corners, from a to b. */
    public static Coord2d[] rect(Coord2d a, Coord2d b) {
	return(rect(a, b, WIDTH));
    }

    /* The same with another width (a narrower strip for fixed objects, see Reach). */
    public static Coord2d[] rect(Coord2d a, Coord2d b, double width) {
	Coord2d d = b.sub(a);
	double len = d.abs();
	Coord2d n = (len > 0) ? Coord2d.of(-d.y / len, d.x / len).mul(width / 2) : Coord2d.of(0, width / 2);
	return(new Coord2d[] {a.add(n), b.add(n), b.sub(n), a.sub(n)});
    }

    /* Where the straight way to target first meets its hitbox; its middle when it has none. */
    public static Coord2d end(Gob pl, Gob target) {
	Coord2d a = pl.rc, b = target.rc, best = b;
	double bd = a.dist(b);
	for(Coord2d[] p : hitboxes(target)) {
	    for(int i = 0; i < p.length; i++) {
		Coord2d hit = meet(a, b, p[i], p[(i + 1) % p.length]);
		if((hit != null) && (a.dist(hit) < bd)) {
		    best = hit;
		    bd = a.dist(hit);
		}
	    }
	}
	return(best);
    }

    /* Where the straight way from a to mid first meets polygon poly (a footprint to be placed); mid without one. */
    public static Coord2d edge(Coord2d a, Coord2d mid, Coord2d[] poly) {
	Coord2d best = mid;
	if(poly == null)
	    return(best);
	double bd = a.dist(mid);
	for(int i = 0; i < poly.length; i++) {
	    Coord2d hit = meet(a, mid, poly[i], poly[(i + 1) % poly.length]);
	    if((hit != null) && (a.dist(hit) < bd)) {
		best = hit;
		bd = a.dist(hit);
	    }
	}
	return(best);
    }

    /* Where segment a-b crosses segment c-d, or null. */
    private static Coord2d meet(Coord2d a, Coord2d b, Coord2d c, Coord2d d) {
	double rx = b.x - a.x, ry = b.y - a.y, sx = d.x - c.x, sy = d.y - c.y;
	double den = (rx * sy) - (ry * sx);
	if(den == 0)
	    return(null);
	double t = (((c.x - a.x) * sy) - ((c.y - a.y) * sx)) / den;
	double u = (((c.x - a.x) * ry) - ((c.y - a.y) * rx)) / den;
	if((t < 0) || (t > 1) || (u < 0) || (u > 1))
	    return(null);
	return(Coord2d.of(a.x + (t * rx), a.y + (t * ry)));
    }

    /* The path rectangle from the character's middle to the near edge of target's hitbox. */
    public static Coord2d[] path(Gob pl, Gob target) {
	return(path(pl, target, WIDTH));
    }

    public static Coord2d[] path(Gob pl, Gob target, double width) {
	return(rect(pl.rc, end(pl, target), width));
    }

    /* g's hitboxes in world coordinates; none for ground items, open gates and carried things. */
    public static List<Coord2d[]> hitboxes(Gob g) {
	List<Coord2d[]> ret = new ArrayList<>();
	if(g.getattr(Following.class) != null)
	    return(ret);
	Resource res = Pathfinder.gobres(g);
	String nm = (res == null) ? null : res.name;
	if(Pathfinder.opengate(g, nm) || Pathfinder.grounditem(nm))
	    return(ret);
	List<Coord2d[]> local = new ArrayList<>();
	if(Pathfinder.creature(nm)) {
	    Coord2d[] fp = GobBox.creature(nm);
	    if(fp != null)
		local.add(fp);
	    else
		local.add(circle(Pathfinder.creaturer(nm)));
	} else {
	    if(res != null) {
		try {
		    local.addAll(Sites.shapes(g, res));
		} catch(Loading l) {
		}
	    }
	    if(local.isEmpty() && (nm != null)) {
		Coord2d[] fb = GobBox.fallback(nm);
		if(fb != null) {
		    local.add(fb);
		} else {
		    double r = BotManager.hitboxes().radius(nm);
		    if(r > 0)
			local.add(circle(r));
		}
	    }
	}
	for(Coord2d[] p : local) {
	    if(p.length < 3)
		continue;
	    Coord2d[] w = new Coord2d[p.length];
	    for(int i = 0; i < p.length; i++)
		w[i] = p[i].rot(g.a).add(g.rc);
	    ret.add(w);
	}
	return(ret);
    }

    private static Coord2d[] circle(double r) {
	Coord2d[] ret = new Coord2d[8];
	for(int i = 0; i < 8; i++)
	    ret[i] = Coord2d.of(Math.cos(i * Math.PI / 4) * r, Math.sin(i * Math.PI / 4) * r);
	return(ret);
    }

    /* Objects whose hitbox overlaps the path from pl to target (pl and target left out). */
    public static List<Gob> blockers(OCache oc, Gob pl, Gob target) {
	return(blockers(oc, pl, target, WIDTH));
    }

    public static List<Gob> blockers(OCache oc, Gob pl, Gob target, double width) {
	if((pl == null) || (target == null))
	    return(new ArrayList<>());
	return(blockers(oc, path(pl, target, width), new HashSet<>(Arrays.asList(pl.id, target.id))));
    }

    /* Objects whose hitbox overlaps the strip from point a to point b (a spot on the ground), skip left out. */
    public static List<Gob> blockers(OCache oc, Coord2d a, Coord2d b, Set<Long> skip) {
	return(blockers(oc, rect(a, b, WIDTH), skip));
    }

    public static List<Gob> blockers(OCache oc, Coord2d[] r, Set<Long> skip) {
	List<Gob> ret = new ArrayList<>();
	double lox = Double.MAX_VALUE, loy = Double.MAX_VALUE, hix = -Double.MAX_VALUE, hiy = -Double.MAX_VALUE;
	for(Coord2d c : r) {
	    lox = Math.min(lox, c.x); loy = Math.min(loy, c.y);
	    hix = Math.max(hix, c.x); hiy = Math.max(hiy, c.y);
	}
	List<Gob> gobs = new ArrayList<>();
	synchronized(oc) {
	    for(Gob g : oc)
		gobs.add(g);
	}
	/* Big objects reach this far from their middle at most. */
	double m = 7 * MCache.tilesz.x;
	for(Gob g : gobs) {
	    if(skip.contains(g.id))
		continue;
	    if((g.rc.x < lox - m) || (g.rc.x > hix + m) || (g.rc.y < loy - m) || (g.rc.y > hiy + m))
		continue;
	    for(Coord2d[] p : hitboxes(g)) {
		if(overlap(r, p)) {
		    ret.add(g);
		    break;
		}
	    }
	}
	return(ret);
    }

    /* Do polygons a and b overlap (an edge crosses, or one holds a corner of the other)? */
    static boolean overlap(Coord2d[] a, Coord2d[] b) {
	for(int i = 0; i < a.length; i++) {
	    Coord2d a1 = a[i], a2 = a[(i + 1) % a.length];
	    for(int o = 0; o < b.length; o++) {
		if(cross(a1, a2, b[o], b[(o + 1) % b.length]))
		    return(true);
	    }
	}
	return(inside(b[0], a) || inside(a[0], b));
    }

    private static double side(Coord2d o, Coord2d a, Coord2d b) {
	return(((a.x - o.x) * (b.y - o.y)) - ((a.y - o.y) * (b.x - o.x)));
    }

    private static boolean cross(Coord2d p1, Coord2d p2, Coord2d q1, Coord2d q2) {
	double d1 = side(q1, q2, p1), d2 = side(q1, q2, p2), d3 = side(p1, p2, q1), d4 = side(p1, p2, q2);
	return((((d1 > 0) && (d2 < 0)) || ((d1 < 0) && (d2 > 0))) && (((d3 > 0) && (d4 < 0)) || ((d3 < 0) && (d4 > 0))));
    }

    private static boolean inside(Coord2d p, Coord2d[] poly) {
	boolean in = false;
	for(int i = 0, o = poly.length - 1; i < poly.length; o = i++) {
	    if(((poly[i].y > p.y) != (poly[o].y > p.y))
	       && (p.x < (poly[o].x - poly[i].x) * (p.y - poly[i].y) / (poly[o].y - poly[i].y) + poly[i].x))
		in = !in;
	}
	return(in);
    }
}
