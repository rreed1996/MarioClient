package haven.bot;

import haven.*;
import java.util.*;

/*
 * Grid A* over the loaded map. Obstacles: obst polygons inflated by the
 * player's clearance, learned hitboxes, creatures, predicted paths of
 * moving gobs, blocked tiles, temporary blocks from the walker.
 * A start inside an inflated obstacle may leave through the clearance but
 * not the obstacle's core. An unreachable goal gives a partial path.
 */
public class Pathfinder {
    public static final double CELL = MCache.tilesz.x / 4;
    /* The part of the clearance that is never crossed, even escaping from next
     * to something: about the character's own body, so it can't catch on it. */
    public static final double COREMARGIN = 1.5;
    public static final int MAXSPAN = 480;      /* cells per side: ~120 tiles */
    public static final int MAXEXPAND = 400000;
    public static final double PREDICT = 1.5;   /* seconds to project moving gobs ahead */
    public static final double AVOIDCOST = 1000; /* cost factor inside a Low traffic area */

    /* Tilesets (by resource name substring) that can't be walked on. */
    public static final List<String> blocktiles = new ArrayList<>(GameFacts.list("tile.blocked"));

    public static class Circle {
	public final Coord2d c;
	public final double r;
	public final double expires;
	public Circle(Coord2d c, double r, double expires) {this.c = c; this.r = r; this.expires = expires;}
    }

    public static class Result {
	public final List<Coord2d> path;
	public final boolean partial;
	Result(List<Coord2d> path, boolean partial) {this.path = path; this.partial = partial;}
    }

    /* A moving gob's predicted sweep, for checking a path that's being walked. */
    public static class Sweep {
	public final long id;
	public final Coord2d a, b;
	public final double r;
	/* Its resource name, for the log ("" when not known). */
	public String nm = "";
	Sweep(long id, Coord2d a, Coord2d b, double r) {this.id = id; this.a = a; this.b = b; this.r = r;}
    }

    private final GameUI gui;
    private final Hitboxes learned;
    /* Kept between the character's middle and an obstacle: its half-width and half a unit. */
    public double clearance = GobBox.PLAYERHALF + 0.5;
    /* Extra obstacles for the next searches (set around one walk by BotContext.walk). */
    public volatile List<Coord2d[]> extra = Collections.emptyList();
    public final List<Circle> tempblocks = new ArrayList<>();

    public Pathfinder(GameUI gui, Hitboxes learned) {
	this.gui = gui;
	this.learned = learned;
    }

    MCache map() {return(gui.ui.sess.glob.map);}

    /* Gob classification */

    static Resource gobres(Gob g) {
	try {
	    Drawable d = g.getattr(Drawable.class);
	    return((d == null) ? null : d.getres());
	} catch(Loading l) {
	    return(null);
	}
    }

    static boolean creature(String nm) {
	return((nm != null) && (nm.startsWith(GameFacts.s("dir.animals")) || nm.startsWith(GameFacts.s("dir.players"))));
    }

    static double creaturer(String nm) {
	if(nm.startsWith(GameFacts.s("dir.players")))
	    return(3.0);
	return(5.0);
    }

    /* Where a moving gob is predicted to be in dt seconds, or null if it isn't moving. */
    public static Coord2d predict(Gob g, double dt) {
	Moving m = g.getattr(Moving.class);
	if(m instanceof LinMove) {
	    LinMove lm = (LinMove)m;
	    return(g.rc.add(lm.v.mul(dt)));
	} else if(m instanceof Homing) {
	    Homing h = (Homing)m;
	    Coord2d tc = h.tc;
	    if(tc == null)
		return(g.rc);
	    double d = Math.min(g.rc.dist(tc), h.v * dt);
	    return((d <= 0) ? g.rc : g.rc.add(tc.sub(g.rc).norm(d)));
	} else if(m != null) {
	    return(g.rc);
	}
	return(null);
    }

    /* Predicted sweeps of every moving gob near c (except the player). */
    public List<Sweep> sweeps(Coord2d c, double range) {
	List<Sweep> ret = new ArrayList<>();
	Gob pl = gui.map.player();
	OCache oc = gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob g : oc) {
		/* Objects being carried (a lifted trough) follow the player: never in the way. */
		if(((pl != null) && (g.id == pl.id)) || (g.getattr(Following.class) != null))
		    continue;
		if(g.rc.dist(c) > range)
		    continue;
		Coord2d p = predict(g, PREDICT);
		if(p == null)
		    continue;
		Resource res = gobres(g);
		String nm = (res == null) ? null : res.name;
		if(grounditem(nm))
		    continue;
		double r = creature(nm) ? creaturer(nm) : 4.0;
		Sweep sw = new Sweep(g.id, g.rc, p, r);
		sw.nm = (nm == null) ? "" : nm;
		ret.add(sw);
	    }
	}
	return(ret);
    }

    /* Grid */

    class Grid {
	final Coord2d origin;
	final int w, h;
	final boolean[] blocked;
	/* The obstacles themselves, without the clearance around them: the start
	 * escape may cross clearance, never this (or the path goes through the object). */
	final boolean[] core;
	/* Low traffic area cells: walkable, at AVOIDCOST times the cost. */
	final boolean[] avoid;
	final double clr;

	Grid(Coord2d a, Coord2d b, double margin, double clr) {
	    this.clr = clr;
	    Coord2d lo = Coord2d.of(Math.min(a.x, b.x) - margin, Math.min(a.y, b.y) - margin);
	    Coord2d hi = Coord2d.of(Math.max(a.x, b.x) + margin, Math.max(a.y, b.y) + margin);
	    int w = (int)Math.ceil((hi.x - lo.x) / CELL), h = (int)Math.ceil((hi.y - lo.y) / CELL);
	    /* Clamp the window around a if the request is very long. */
	    if(w > MAXSPAN) {lo = Coord2d.of(Utils.clip(lo.x, a.x - MAXSPAN * CELL / 2, a.x), lo.y); w = MAXSPAN;}
	    if(h > MAXSPAN) {lo = Coord2d.of(lo.x, Utils.clip(lo.y, a.y - MAXSPAN * CELL / 2, a.y)); h = MAXSPAN;}
	    this.origin = lo;
	    this.w = w;
	    this.h = h;
	    this.blocked = new boolean[w * h];
	    this.core = new boolean[w * h];
	    this.avoid = new boolean[w * h];
	}

	Coord2d center(int x, int y) {
	    return(origin.add((x + 0.5) * CELL, (y + 0.5) * CELL));
	}

	int cx(double x) {return((int)Math.floor((x - origin.x) / CELL));}
	int cy(double y) {return((int)Math.floor((y - origin.y) / CELL));}
	boolean in(int x, int y) {return((x >= 0) && (y >= 0) && (x < w) && (y < h));}
	boolean bl(int x, int y) {return(!in(x, y) || blocked[x + y * w]);}

	void circle(Coord2d c, double r0) {
	    double r = r0 + clr;
	    for(int y = cy(c.y - r); y <= cy(c.y + r); y++) {
		for(int x = cx(c.x - r); x <= cx(c.x + r); x++) {
		    if(!in(x, y))
			continue;
		    double d = center(x, y).dist(c);
		    if(d <= r)
			blocked[x + y * w] = true;
		    if(d <= r0 + Math.min(COREMARGIN, clr))
			core[x + y * w] = true;
		}
	    }
	}

	void capsule(Coord2d a, Coord2d b, double r0) {
	    double r = r0 + clr;
	    double lx = Math.min(a.x, b.x) - r, hx = Math.max(a.x, b.x) + r;
	    double ly = Math.min(a.y, b.y) - r, hy = Math.max(a.y, b.y) + r;
	    for(int y = cy(ly); y <= cy(hy); y++) {
		for(int x = cx(lx); x <= cx(hx); x++) {
		    if(!in(x, y))
			continue;
		    double d = segdist(center(x, y), a, b);
		    if(d <= r)
			blocked[x + y * w] = true;
		    if(d <= r0 + Math.min(COREMARGIN, clr))
			core[x + y * w] = true;
		}
	    }
	}

	void polygon(Coord2d[] p) {
	    double lx = Double.MAX_VALUE, ly = Double.MAX_VALUE, hx = -Double.MAX_VALUE, hy = -Double.MAX_VALUE;
	    for(Coord2d v : p) {
		lx = Math.min(lx, v.x); hx = Math.max(hx, v.x);
		ly = Math.min(ly, v.y); hy = Math.max(hy, v.y);
	    }
	    lx -= clr; ly -= clr; hx += clr; hy += clr;
	    for(int y = cy(ly); y <= cy(hy); y++) {
		for(int x = cx(lx); x <= cx(hx); x++) {
		    if(!in(x, y))
			continue;
		    int i = x + y * w;
		    if(blocked[i] && core[i])
			continue;
		    Coord2d c = center(x, y);
		    boolean ins = inside(c, p) || (polydist(c, p) <= Math.min(COREMARGIN, clr));
		    if(ins)
			core[i] = true;
		    if(!blocked[i] && (ins || (polydist(c, p) <= clr)))
			blocked[i] = true;
		}
	    }
	}
    }

    static double segdist(Coord2d p, Coord2d a, Coord2d b) {
	Coord2d ab = b.sub(a);
	double l2 = ab.dmul(ab);
	if(l2 == 0)
	    return(p.dist(a));
	double t = Utils.clip(p.sub(a).dmul(ab) / l2, 0, 1);
	return(p.dist(a.add(ab.mul(t))));
    }

    static double polydist(Coord2d c, Coord2d[] p) {
	double d = Double.MAX_VALUE;
	for(int i = 0; i < p.length; i++)
	    d = Math.min(d, segdist(c, p[i], p[(i + 1) % p.length]));
	return(d);
    }

    static boolean inside(Coord2d c, Coord2d[] p) {
	boolean in = false;
	for(int i = 0, j = p.length - 1; i < p.length; j = i++) {
	    if(((p[i].y > c.y) != (p[j].y > c.y)) &&
	       (c.x < (p[j].x - p[i].x) * (c.y - p[i].y) / (p[j].y - p[i].y) + p[i].x))
		in = !in;
	}
	return(in);
    }

    /*
     * Gates: marker 1 is open, 2 closed. An open one is passable, a closed one is a wall
     * (route legs open one across them first, Gates).
     */
    public static final long GATEOPEN = GameFacts.i("mark.gate.open");

    public static boolean isgate(String nm) {
	return((nm != null) && nm.startsWith(GameFacts.s("dir.arch")) && nm.contains("gate"));
    }

    /* An item lying on the ground (straw, seeds, fibres...), or a critter walked through (a worm): never an obstacle. */
    public static boolean grounditem(String nm) {
	if(nm == null)
	    return(false);
	if(nm.startsWith(GameFacts.s("dir.grounditems")))
	    return(true);
	/* By prefix: a critter's look can be a sub-resource ("gfx/kritter/earthworm/..."). */
	for(String c : GameFacts.list("walk.nohitbox")) {
	    if(!c.isEmpty() && nm.startsWith(c))
		return(true);
	}
	return(false);
    }

    public static boolean opengate(Gob g, String nm) {
	return(isgate(nm) && (BotContext.marker(g) == GATEOPEN));
    }

    private Grid build(Coord2d start, Coord2d goal, double clr, Set<Long> ignore) {
	Grid gr = new Grid(start, goal, 20 * MCache.tilesz.x, clr);
	double now = Utils.rtime();

	/* Tiles */
	MCache map = map();
	Map<Integer, Boolean> tcache = new HashMap<>();
	Coord t0 = gr.origin.floor(MCache.tilesz);
	Coord t1 = gr.origin.add(gr.w * CELL, gr.h * CELL).floor(MCache.tilesz);
	for(int ty = t0.y; ty <= t1.y; ty++) {
	    for(int tx = t0.x; tx <= t1.x; tx++) {
		boolean bad;
		try {
		    int id = map.gettile(Coord.of(tx, ty));
		    Boolean c = tcache.get(id);
		    if(c == null) {
			Resource r = map.tilesetr(id);
			c = false;
			for(String b : blocktiles) {
			    if(r.name.startsWith(b))
				c = true;
			}
			tcache.put(id, c);
		    }
		    bad = c;
		} catch(Loading l) {
		    bad = true;
		}
		if(bad) {
		    /* Inflate the tile square by the clearance. */
		    Coord2d ul = Coord2d.of(tx, ty).mul(MCache.tilesz);
		    gr.polygon(new Coord2d[] {ul, ul.add(MCache.tilesz.x, 0), ul.add(MCache.tilesz), ul.add(0, MCache.tilesz.y)});
		}
	    }
	}

	/* Gobs */
	Gob pl = gui.map.player();
	List<Gob> gobs = new ArrayList<>();
	OCache oc = gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob g : oc)
		gobs.add(g);
	}
	Coord2d lo = gr.origin, hi = gr.origin.add(gr.w * CELL, gr.h * CELL);
	for(Gob g : gobs) {
	    if(((pl != null) && (g.id == pl.id)) || ignore.contains(g.id) || (g.getattr(Following.class) != null))
		continue;
	    Coord2d rc = g.rc;
	    if((rc.x < lo.x - 50) || (rc.y < lo.y - 50) || (rc.x > hi.x + 50) || (rc.y > hi.y + 50))
		continue;
	    Resource res = gobres(g);
	    String nm = (res == null) ? null : res.name;
	    /* An open gate is a gap in the wall; a closed one stays a wall (its shape below). */
	    if(opengate(g, nm))
		continue;
	    /* Items lying on the ground don't block walking (paths bent
	     * around every straw after a harvest; straw had a learned hitbox). */
	    if(grounditem(nm))
		continue;
	    Coord2d fut = predict(g, PREDICT);
	    if(fut != null) {
		double r = creature(nm) ? creaturer(nm) : 4.0;
		gr.capsule(rc, fut, r);
		continue;
	    }
	    if(creature(nm)) {
		/* A standing animal or player: its footprint, turned the way it
		 * faces (long animals like cattle are much longer than wide). */
		Coord2d[] fp = GobBox.creature(nm);
		if(fp != null) {
		    Coord2d[] wp = new Coord2d[fp.length];
		    for(int i = 0; i < fp.length; i++)
			wp[i] = fp[i].rot(g.a).add(rc);
		    gr.polygon(wp);
		} else {
		    gr.circle(rc, creaturer(nm));
		}
		continue;
	    }
	    boolean any = false;
	    if(res != null) {
		try {
		    /* Obstacle polygons, or the "neg" footprint box (barrels, chests...). */
		    for(Coord2d[] poly : Sites.shapes(g, res)) {
			Coord2d[] wp = new Coord2d[poly.length];
			for(int i = 0; i < poly.length; i++)
			    wp[i] = poly[i].rot(g.a).add(rc);
			if(wp.length >= 3)
			    gr.polygon(wp);
			else if(wp.length > 0)
			    gr.circle(wp[0], 1);
			any = true;
		    }
		} catch(Loading l) {
		}
	    }
	    if(!any && (nm != null)) {
		/* No shape in the resource: an approximate one (stockpiles), else a learned radius. */
		Coord2d[] fb = GobBox.fallback(nm);
		if(fb != null) {
		    Coord2d[] wp = new Coord2d[fb.length];
		    for(int i = 0; i < fb.length; i++)
			wp[i] = fb[i].rot(g.a).add(rc);
		    gr.polygon(wp);
		} else {
		    double r = learned.radius(nm);
		    if(r > 0)
			gr.circle(rc, r);
		}
	    }
	}

	/* Extra obstacles a bot added for this walk (e.g. where a new stockpile will go) */
	for(Coord2d[] p : extra)
	    gr.polygon(p);

	/* Places we got stuck at */
	synchronized(tempblocks) {
	    tempblocks.removeIf(c -> c.expires < now);
	    for(Circle c : tempblocks)
		gr.circle(c.c, c.r);
	}

	lowtraffic(gr, start, goal);
	return(gr);
    }

    /* Low traffic areas the walk neither starts nor ends in, by tile rectangle. */
    private void lowtraffic(Grid gr, Coord2d start, Coord2d goal) {
	BotManager mgr = BotManager.get(gui);
	List<haven.Area> rects = new ArrayList<>();
	for(Areas.Area a : mgr.areas.all()) {
	    if(!a.has(Areas.LOWTRAFFIC, null))
		continue;
	    haven.Area t = a.tiles(mgr.lc);
	    if(t != null)
		rects.add(t);
	}
	markavoid(gr, rects, start, goal);
    }

    static void markavoid(Grid gr, List<haven.Area> rects, Coord2d start, Coord2d goal) {
	Coord st = start.floor(MCache.tilesz), gt = goal.floor(MCache.tilesz);
	for(haven.Area t : rects) {
	    if(t.contains(st) || t.contains(gt))
		continue;
	    Coord2d lo = Coord2d.of(t.ul).mul(MCache.tilesz), hi = Coord2d.of(t.br).mul(MCache.tilesz);
	    for(int y = Math.max(gr.cy(lo.y), 0); y <= Math.min(gr.cy(hi.y), gr.h - 1); y++) {
		for(int x = Math.max(gr.cx(lo.x), 0); x <= Math.min(gr.cx(hi.x), gr.w - 1); x++) {
		    if(t.contains(gr.center(x, y).floor(MCache.tilesz)))
			gr.avoid[x + y * gr.w] = true;
		}
	    }
	}
    }

    /* Search */

    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] DY = {0, 0, 1, -1, 1, -1, 1, -1};

    /*
     * Finds a path from start to within tol of goal. Gobs in ignore are
     * not obstacles (e.g. the gob being walked to). Returns null only if
     * not even a partial path exists.
     */
    public Result find(Coord2d start, Coord2d goal, double tol, Set<Long> ignore, double clr) {
	return(search(build(start, goal, clr, ignore), start, goal, tol, clr));
    }

    /* The A* search on a prepared grid (separate so it can be tested offline). */
    Result search(Grid gr, Coord2d start, Coord2d goal, double tol, double clr) {
	int sx = gr.cx(start.x), sy = gr.cy(start.y);
	if(!gr.in(sx, sy))
	    return(null);
	/* Let the search escape from inside inflated obstacles at the start. */
	double escape = clr + 2 * CELL;
	int n = gr.w * gr.h;
	double[] g = new double[n];
	Arrays.fill(g, Double.MAX_VALUE);
	int[] from = new int[n];
	boolean[] closed = new boolean[n];
	PriorityQueue<double[]> open = new PriorityQueue<>(Comparator.comparingDouble(a -> a[0]));
	int s = sx + sy * gr.w;
	boolean startcore = gr.core[s];
	g[s] = 0;
	from[s] = -1;
	open.add(new double[] {start.dist(goal), s});
	int best = s;
	double bestd = start.dist(goal);
	int found = -1, expanded = 0;
	while(!open.isEmpty() && (expanded++ < MAXEXPAND)) {
	    int cur = (int)open.poll()[1];
	    if(closed[cur])
		continue;
	    closed[cur] = true;
	    int x = cur % gr.w, y = cur / gr.w;
	    Coord2d cc = gr.center(x, y);
	    double gd = cc.dist(goal);
	    if(gd < bestd) {bestd = gd; best = cur;}
	    if(gd <= tol) {found = cur; break;}
	    for(int d = 0; d < 8; d++) {
		int nx = x + DX[d], ny = y + DY[d];
		if(!gr.in(nx, ny))
		    continue;
		int ni = nx + ny * gr.w;
		if(closed[ni])
		    continue;
		/*
		 * Near the start, blocked cells may be crossed at a cost to get out of an
		 * object's clearance: x4 for clearance, x25 for the object itself.
		 */
		double sd = gr.center(nx, ny).dist(start);
		boolean nearstart = (sd <= escape) && (!gr.core[ni] || (ni == s) || startcore);
		if(gr.blocked[ni] && !nearstart)
		    continue;
		if((d >= 4) && !nearstart && (gr.bl(x + DX[d], y) || gr.bl(x, y + DY[d])))
		    continue; /* no corner cutting */
		double ng = g[cur] + ((d >= 4) ? Math.sqrt(2) : 1) * CELL * (!gr.blocked[ni] ? 1 : gr.core[ni] ? 25 : 4)
		    * (gr.avoid[ni] ? AVOIDCOST : 1);
		if(ng < g[ni]) {
		    g[ni] = ng;
		    from[ni] = cur;
		    open.add(new double[] {ng + gr.center(nx, ny).dist(goal), ni});
		}
	    }
	}
	boolean partial = (found < 0);
	int end = partial ? best : found;
	if(end == s)
	    return(partial ? null : new Result(Collections.singletonList(goal), false));
	List<Integer> cells = new ArrayList<>();
	for(int c = end; c >= 0; c = from[c])
	    cells.add(c);
	Collections.reverse(cells);
	List<Coord2d> path = smooth(gr, start, cells);
	if(!partial && (gr.center(end % gr.w, end / gr.w).dist(goal) > 0.5) && los(gr, path.get(path.size() - 1), goal))
	    path.add(goal);
	return(new Result(path, partial));
    }

    public Result find(Coord2d start, Coord2d goal, double tol, Set<Long> ignore) {
	return(find(start, goal, tol, ignore, clearance));
    }

    /* String-pulling: keep only the waypoints needed for line of sight. */
    private List<Coord2d> smooth(Grid gr, Coord2d start, List<Integer> cells) {
	List<Coord2d> pts = new ArrayList<>();
	for(int c : cells)
	    pts.add(gr.center(c % gr.w, c / gr.w));
	List<Coord2d> ret = new ArrayList<>();
	Coord2d anchor = start;
	int i = 0;
	while(i < pts.size() - 1) {
	    int j = i + 1;
	    while((j + 1 < pts.size()) && los(gr, anchor, pts.get(j + 1)))
		j++;
	    ret.add(pts.get(j));
	    anchor = pts.get(j);
	    i = j;
	}
	if(ret.isEmpty())
	    ret.add(pts.get(pts.size() - 1));
	return(ret);
    }

    private boolean avoidat(Grid gr, Coord2d p) {
	int x = gr.cx(p.x), y = gr.cy(p.y);
	return(gr.in(x, y) && gr.avoid[x + y * gr.w]);
    }

    private boolean los(Grid gr, Coord2d a, Coord2d b) {
	double d = a.dist(b);
	int steps = (int)Math.ceil(d / (CELL / 2));
	/* A shortcut may not cut into a Low traffic area the path went around. */
	boolean inside = avoidat(gr, a) || avoidat(gr, b);
	for(int i = 1; i <= steps; i++) {
	    Coord2d p = a.add(b.sub(a).mul((double)i / steps));
	    int x = gr.cx(p.x), y = gr.cy(p.y);
	    if(!inside && gr.in(x, y) && gr.avoid[x + y * gr.w])
		return(false);
	    /* Near a waypoint the clearance may be crossed, never the object itself. */
	    if(gr.bl(x, y) && ((gr.in(x, y) && gr.core[x + y * gr.w]) || (p.dist(a) > clearance + CELL)))
		return(false);
	}
	return(true);
    }

    /*
     * Whether the straight line from a to b is free for the character: no
     * obstacle (other than those in ignore) within clr of it. The first cell
     * is skipped, as the character's own spot may touch something.
     */
    public boolean clearline(Coord2d a, Coord2d b, Set<Long> ignore, double clr) {
	Grid gr = build(a, b, clr, ignore);
	double len = a.dist(b);
	int n = Math.max(1, (int)Math.ceil(len / (CELL / 2)));
	for(int i = 1; i <= n; i++) {
	    Coord2d p = a.add(b.sub(a).mul((double)i / n));
	    /* Whatever the character already stands against doesn't stop it walking away. */
	    if(p.dist(a) < GobBox.PLAYERHALF + clr)
		continue;
	    if(gr.bl(gr.cx(p.x), gr.cy(p.y)))
		return(false);
	}
	return(true);
    }

    /* Length of a walk found from a to within tol of b, or infinity when there is none. */
    public double length(Coord2d a, Coord2d b, double tol) {
	try {
	    Result r = find(a, b, tol, Collections.emptySet());
	    if((r == null) || r.partial)
		return(Double.POSITIVE_INFINITY);
	    double len = 0;
	    Coord2d p = a;
	    for(Coord2d c : r.path) {
		len += p.dist(c);
		p = c;
	    }
	    return(len);
	} catch(Loading l) {
	    return(Double.POSITIVE_INFINITY);
	}
    }

    /* Whether any predicted sweep comes within clearance of the path segments. */
    /* The last sweep pathblocked found in the way, for the log. */
    public Sweep lastblock = null;

    public boolean pathblocked(Coord2d from, List<Coord2d> rest, List<Sweep> sweeps, Set<Long> ignore, double lookahead) {
	Coord2d a = from;
	double travelled = 0;
	for(Coord2d b : rest) {
	    for(Sweep s : sweeps) {
		if(ignore.contains(s.id))
		    continue;
		double r = s.r + clearance;
		/* Segment-to-segment distance, sampled. */
		for(int i = 0; i <= 8; i++) {
		    Coord2d p = s.a.add(s.b.sub(s.a).mul(i / 8.0));
		    if(segdist(p, a, b) < r) {
			lastblock = s;
			return(true);
		    }
		}
	    }
	    travelled += a.dist(b);
	    if(travelled > lookahead)
		break;
	    a = b;
	}
	return(false);
    }
}
