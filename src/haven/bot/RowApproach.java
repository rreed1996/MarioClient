package haven.bot;

import haven.*;
import java.util.*;

/**
 * Approaching objects that stand in rows (owner, 2026-12-05: containers are
 * mostly lined up side by side, north-south or east-west; the side approach
 * judged each object on its own with circles as big as its farthest corner,
 * which is too wide for long cabinets). Tried in the pathtest bot first, so
 * it can be tuned against the old way before other bots use it:
 *
 *  1. Rows: neighbours of the same kind, in line along one of the object's
 *     axes and close together, make a row; only the two sides across the
 *     row (front and back) are candidates.
 *  2. Side memory: the side that worked for one object of a row is tried
 *     first for the rest of that row (this session).
 *  3. Order: objects are visited line by line, each line end to end,
 *     starting with the nearest end (instead of nearest-first zig-zag).
 *  4. Real footprints: each side spot is just clear of the object's own
 *     rectangle on that side, and room is judged against the other
 *     objects' real footprints (turned rectangles), not corner circles.
 */
public class RowApproach {
    /** Gap between the object's edge and the character's box. */
    public static double GAP = 1.5;
    /** Room the character's centre needs from every other footprint. */
    public static double ROOM = GobBox.PLAYERHALF + 0.5;
    /** Neighbours this far apart (edge to edge) still count as one row. */
    public static double ROWGAP = 4.0;
    /** How far off the row's line a neighbour's centre may be. */
    public static double LINETOL = 2.0;

    /** Session memory: a row's key -> the world direction (unit) of the side that worked. */
    private static final Map<String, Coord2d> rowside = new HashMap<>();

    public static void forget() {rowside.clear();}

    /* ---------------------------------------------------------------- */
    /* Footprints                                                       */
    /* ---------------------------------------------------------------- */

    /** The object's own outline in its own frame (not turned, centred on 0), or null. */
    static List<Coord2d[]> local(Gob g) {
	String nm = GobView.resname(g);
	if(nm != null && Pathfinder.creature(nm)) {
	    Coord2d[] c = GobBox.creature(nm);
	    return((c == null) ? null : Collections.singletonList(c));
	}
	try {
	    Resource r = Pathfinder.gobres(g);
	    if(r != null) {
		List<Coord2d[]> s = GobBox.shapes(r);
		if(!s.isEmpty())
		    return(s);
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	}
	if(nm != null) {
	    Coord2d[] fb = GobBox.fallback(nm);
	    if(fb != null)
		return(Collections.singletonList(fb));
	}
	return(null);
    }

    /** Half extents of g's footprint along its own x and y axes: {minx, maxx, miny, maxy}; a 4x4 box if unknown. */
    static double[] extent(Gob g) {
	List<Coord2d[]> s = local(g);
	if(s == null)
	    return(new double[] {-2, 2, -2, 2});
	double[] e = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
	for(Coord2d[] p : s) {
	    for(Coord2d c : p) {
		e[0] = Math.min(e[0], c.x); e[1] = Math.max(e[1], c.x);
		e[2] = Math.min(e[2], c.y); e[3] = Math.max(e[3], c.y);
	    }
	}
	if(e[0] > e[1])
	    return(new double[] {-2, 2, -2, 2});
	return(e);
    }

    /** g's footprint in the world (turned and placed); a 2-unit square if unknown. */
    static List<Coord2d[]> world(Gob g) {
	List<Coord2d[]> s = local(g);
	if(s == null)
	    s = Collections.singletonList(new Coord2d[] {Coord2d.of(-2, -2), Coord2d.of(2, -2), Coord2d.of(2, 2), Coord2d.of(-2, 2)});
	List<Coord2d[]> ret = new ArrayList<>();
	for(Coord2d[] p : s) {
	    Coord2d[] w = new Coord2d[p.length];
	    for(int i = 0; i < p.length; i++)
		w[i] = p[i].rot(g.a).add(g.rc);
	    ret.add(w);
	}
	return(ret);
    }

    /** Distance from p to a polygon (0 inside). */
    static double dist(Coord2d p, Coord2d[] poly) {
	if(poly.length == 0)
	    return(Double.MAX_VALUE);
	if(poly.length == 1)
	    return(p.dist(poly[0]));
	boolean in = false;
	double m = Double.MAX_VALUE;
	for(int i = 0, j = poly.length - 1; i < poly.length; j = i++) {
	    Coord2d a = poly[j], b = poly[i];
	    if(((a.y > p.y) != (b.y > p.y)) && (p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x))
		in = !in;
	    m = Math.min(m, segdist(p, a, b));
	}
	return((in && (poly.length >= 3)) ? 0 : m);
    }

    static double segdist(Coord2d p, Coord2d a, Coord2d b) {
	double dx = b.x - a.x, dy = b.y - a.y, l = dx * dx + dy * dy;
	double t = (l == 0) ? 0 : Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l));
	return(p.dist(Coord2d.of(a.x + t * dx, a.y + t * dy)));
    }

    /* ---------------------------------------------------------------- */
    /* Rows                                                             */
    /* ---------------------------------------------------------------- */

    /** Same kind and turned the same way (or a quarter turn off). */
    static boolean samekind(Gob a, Gob b) {
	String na = GobView.resname(a), nb = GobView.resname(b);
	if((na == null) || !na.equals(nb))
	    return(false);
	double d = Math.abs(Math.IEEEremainder(a.a - b.a, Math.PI / 2));
	return(d < 0.1);
    }

    /** o's centre in g's frame. */
    static Coord2d rel(Gob g, Gob o) {
	return(o.rc.sub(g.rc).rot(-g.a));
    }

    /**
     * The axis of g's row: 0 = its own x axis (neighbours left and right
     * along x), 1 = its y axis, -1 = none or both (a lone object, or a block).
     */
    static int axis(Gob g, List<Gob> kin) {
	double[] e = extent(g);
	double w = e[1] - e[0], h = e[3] - e[2];
	boolean ax = false, ay = false;
	for(Gob o : kin) {
	    if((o.id == g.id) || !samekind(g, o))
		continue;
	    Coord2d r = rel(g, o);
	    if((Math.abs(r.y) < LINETOL) && (Math.abs(r.x) < w + ROWGAP))
		ax = true;
	    if((Math.abs(r.x) < LINETOL) && (Math.abs(r.y) < h + ROWGAP))
		ay = true;
	}
	if(ax == ay)
	    return(-1);
	return(ax ? 0 : 1);
    }

    /** A key for the line g stands on: kind, world direction of the line, and where the line lies across it. */
    static String rowkey(Gob g, int axis) {
	double ang = g.a + ((axis == 1) ? Math.PI / 2 : 0);
	ang = ((ang % Math.PI) + Math.PI) % Math.PI;
	Coord2d dir = Coord2d.of(Math.cos(ang), Math.sin(ang));
	Coord2d nrm = Coord2d.of(-dir.y, dir.x);
	double across = g.rc.x * nrm.x + g.rc.y * nrm.y;
	return(GobView.resname(g) + "|" + Math.round(ang * 100) + "|" + Math.round(across / LINETOL));
    }

    /* ---------------------------------------------------------------- */
    /* Choosing and walking to a side                                   */
    /* ---------------------------------------------------------------- */

    public static class Side {
	public final Coord2d spot, dir;
	public final int k;
	public final double room;
	Side(int k, Coord2d spot, Coord2d dir, double room) {this.k = k; this.spot = spot; this.dir = dir; this.room = room;}
    }

    /** The result of an approach, for the test log. */
    public static class Result {
	public boolean ok;
	public String how = "";
	public int tries = 0;
    }

    /** g's four side spots (k = 0..3: +x, +y, -x, -y in its own frame), with the room each has. */
    public static List<Side> sides(BotContext ctx, Gob g) {
	double[] e = extent(g);
	double off = GobBox.PLAYERHALF + GAP;
	Coord2d[] loc = {Coord2d.of(e[1] + off, 0), Coord2d.of(0, e[3] + off), Coord2d.of(e[0] - off, 0), Coord2d.of(0, e[2] - off)};
	Coord2d[] dirs = {Coord2d.of(1, 0), Coord2d.of(0, 1), Coord2d.of(-1, 0), Coord2d.of(0, -1)};
	Gob pl = ctx.player();
	List<Gob> others = ctx.gobs(x -> (x.rc.dist(g.rc) < 40) && ((pl == null) || (x.id != pl.id)) && (x.id != g.id)
				    && !Pathfinder.grounditem(GobView.resname(x)) && !BotContext.carried(x)
				    && !Pathfinder.opengate(x, GobView.resname(x)));
	List<List<Coord2d[]>> fps = new ArrayList<>();
	for(Gob o : others)
	    fps.add(world(o));
	List<Side> ret = new ArrayList<>();
	for(int k = 0; k < 4; k++) {
	    Coord2d s = loc[k].rot(g.a).add(g.rc);
	    double room = Double.MAX_VALUE;
	    for(List<Coord2d[]> fp : fps) {
		for(Coord2d[] p : fp)
		    room = Math.min(room, dist(s, p));
	    }
	    ret.add(new Side(k, s, dirs[k].rot(g.a), room));
	}
	return(ret);
    }

    /**
     * Walks to g from the best side. kin: the other objects of the job
     * (for rows). Falls back to BotContext.reach if no side works.
     */
    public static Result reach(BotContext ctx, Gob g, List<Gob> kin) {
	Result res = new Result();
	List<Side> all = sides(ctx, g);
	int ax = axis(g, kin);
	List<Side> cands = new ArrayList<>();
	for(Side s : all) {
	    if(s.room <= ROOM)
		continue;
	    /* In a row along x, only the +y / -y sides (k 1, 3); along y, only k 0, 2. */
	    if((ax == 0) && ((s.k % 2) == 0))
		continue;
	    if((ax == 1) && ((s.k % 2) == 1))
		continue;
	    cands.add(s);
	}
	String rk = (ax >= 0) ? rowkey(g, ax) : null;
	if(cands.isEmpty()) {
	    /* Row sides blocked: any clear side. */
	    for(Side s : all) {
		if(s.room > ROOM)
		    cands.add(s);
	    }
	    res.how = "no clear row side; ";
	}
	Coord2d me = ctx.mypos();
	Coord2d mem = (rk == null) ? null : rowside.get(rk);
	cands.sort(Comparator.comparingDouble((Side s) -> ((mem != null) && (s.dir.x * mem.x + s.dir.y * mem.y > 0.9)) ? 0 : 1)
		   .thenComparingDouble(s -> (me == null) ? 0 : s.spot.dist(me)));
	if(me != null) {
	    for(Side s : cands) {
		if(me.dist(s.spot) <= BotContext.SIDETOL) {
		    ctx.setside(s.spot);
		    res.ok = true;
		    res.how += "already at side " + name(s.k) + ((ax >= 0) ? " (row)" : "");
		    return(res);
		}
	    }
	}
	for(Side s : cands) {
	    ctx.check();
	    res.tries++;
	    if(ctx.walker.walk(s.spot, BotContext.SIDETOL, Collections.singleton(g.id), 60000) == Walker.Outcome.ARRIVED) {
		ctx.setside(s.spot);
		if(rk != null)
		    rowside.put(rk, s.dir);
		res.ok = true;
		res.how += "side " + name(s.k) + ((ax >= 0) ? " (row" + ((mem != null) ? ", remembered" : "") + ")" : "") + String.format(", room %.1f", s.room);
		return(res);
	    }
	}
	res.tries++;
	res.ok = ctx.stdreach(g);
	res.how += "fallback to the old approach";
	return(res);
    }

    /*
     * Owner (2026-12-05): piles are packed tightly, some in the middle of 8
     * others, and the game only starts an interaction once the character
     * touches the object, so a pile with no side to stand at can't be used
     * until a neighbour is emptied and disappears. Such a pile is passed
     * over at once (never dug out: owner can't think of a case needing a
     * particular buried pile); taking nearest-first among the rest then
     * works from the outside in, each emptied pile uncovering the next.
     */
    public static boolean buried(BotContext ctx, Gob g) {
	for(Side s : sides(ctx, g)) {
	    if(s.room > ROOM)
		return(false);
	}
	return(true);
    }

    /** RowApproach.reach with the same kind of objects around g as the row. */
    public static Result approach(BotContext ctx, Gob g) {
	List<Gob> kin = ctx.gobs(x -> (x.rc.dist(g.rc) < 60) && samekind(x, g));
	return(reach(ctx, g, kin));
    }

    static String name(int k) {
	return(new String[] {"+x", "+y", "-x", "-y"}[k]);
    }

    /* ---------------------------------------------------------------- */
    /* Visiting order                                                   */
    /* ---------------------------------------------------------------- */

    /**
     * Objects in visiting order: grouped into lines (row neighbours), each
     * line walked end to end, starting each time with the line end nearest
     * to where the last one finished.
     */
    public static List<Gob> order(List<Gob> objs, Coord2d from) {
	int n = objs.size();
	int[] par = new int[n];
	for(int i = 0; i < n; i++)
	    par[i] = i;
	int[] axes = new int[n];
	for(int i = 0; i < n; i++)
	    axes[i] = axis(objs.get(i), objs);
	for(int i = 0; i < n; i++) {
	    Gob g = objs.get(i);
	    if(axes[i] < 0)
		continue;
	    double[] e = extent(g);
	    double len = (axes[i] == 0) ? (e[1] - e[0]) : (e[3] - e[2]);
	    for(int j = 0; j < n; j++) {
		if((i == j) || (axes[j] != axes[i]) || !samekind(g, objs.get(j)))
		    continue;
		Coord2d r = rel(g, objs.get(j));
		double along = (axes[i] == 0) ? r.x : r.y, across = (axes[i] == 0) ? r.y : r.x;
		if((Math.abs(across) < LINETOL) && (Math.abs(along) < len + ROWGAP))
		    union(par, i, j);
	    }
	}
	Map<Integer, List<Gob>> lines = new LinkedHashMap<>();
	for(int i = 0; i < n; i++)
	    lines.computeIfAbsent(find(par, i), x -> new ArrayList<>()).add(objs.get(i));
	/* Sort each line along its direction. */
	List<List<Gob>> ls = new ArrayList<>();
	for(List<Gob> l : lines.values()) {
	    if(l.size() > 1) {
		Gob a = l.get(0);
		int ax = Math.max(0, axis(a, l));
		double ang = a.a + ((ax == 1) ? Math.PI / 2 : 0);
		Coord2d dir = Coord2d.of(Math.cos(ang), Math.sin(ang));
		l.sort(Comparator.comparingDouble(g -> g.rc.x * dir.x + g.rc.y * dir.y));
	    }
	    ls.add(l);
	}
	List<Gob> ret = new ArrayList<>();
	Coord2d at = from;
	while(!ls.isEmpty()) {
	    List<Gob> best = null;
	    boolean rev = false;
	    double bd = Double.MAX_VALUE;
	    for(List<Gob> l : ls) {
		double d0 = (at == null) ? 0 : at.dist(l.get(0).rc), d1 = (at == null) ? 0 : at.dist(l.get(l.size() - 1).rc);
		if(d0 < bd) {bd = d0; best = l; rev = false;}
		if(d1 < bd) {bd = d1; best = l; rev = true;}
	    }
	    ls.remove(best);
	    List<Gob> l = new ArrayList<>(best);
	    if(rev)
		Collections.reverse(l);
	    ret.addAll(l);
	    at = l.get(l.size() - 1).rc;
	}
	return(ret);
    }

    /** Nearest-first from where the character stands, each time from the last one (the old way). */
    public static List<Gob> nearest(List<Gob> objs, Coord2d from) {
	List<Gob> left = new ArrayList<>(objs), ret = new ArrayList<>();
	Coord2d at = from;
	while(!left.isEmpty()) {
	    Coord2d a = at;
	    Gob b = Collections.min(left, Comparator.comparingDouble(g -> (a == null) ? 0 : a.dist(g.rc)));
	    left.remove(b);
	    ret.add(b);
	    at = b.rc;
	}
	return(ret);
    }

    private static int find(int[] p, int i) {
	while(p[i] != i)
	    i = p[i] = p[p[i]];
	return(i);
    }

    private static void union(int[] p, int a, int b) {
	p[find(p, a)] = find(p, b);
    }
}
