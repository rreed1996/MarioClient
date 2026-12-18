package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.BiPredicate;

/*
 * Keeping the Keep away distance from every dangerous animal (Danger) in a flagged network. The animals in
 * sight are tracked, with where they are heading, and remembered for a while when out of sight. A route
 * leg is walked by a way clear of all of them, within BAND of the waypoints, planned again when one moves
 * into the rest of the way.
 */
public class Keepaway {
    static final double TILE = MCache.tilesz.x;
    /* How far the way may leave the waypoints. */
    static final double BAND = 50 * TILE;
    /* Ways are planned this much wider than the distance, so a small move doesn't plan again at once. */
    static final double PAD = 2 * TILE;
    /* An animal walking toward the character this near makes it run, out to SPRINT. */
    static final double CHARGE = 15 * TILE;
    static final double SPRINT = 30 * TILE;
    /* Seconds of a moving animal's walk kept clear as well as where it stands. */
    static final double AHEAD = 5;
    /* A remembered spot is dropped after this, or when the character is this near it and the animal isn't there. */
    static final long REMEMBER = 300000;
    static final double ONSCREEN = 25 * TILE;
    /* Waiting for a wandering animal to clear the way. */
    static final long WAIT = 30000;
    /* Running from animals in all, then home and the job ends. */
    static final long RUNMAX = 120000;
    /* One leg in all. */
    static final long LEGMAX = 300000;
    /* Grid size limit, in tiles per side. */
    static final int SPAN = 300;

    public static class Track {
	public final long id;
	public final String res;
	/* Where it stands and where its next AHEAD seconds take it (the same when still or out of sight). */
	public Coord2d rc, to;
	public long seen;
	public boolean insight, coming;

	Track(long id, String res) {this.id = id; this.res = res;}

	public String kind() {return(Danger.kind(res));}

	/* How near p comes to it, its walk ahead included. */
	public double dist(Coord2d p) {return(segdist(p, rc, to));}

	public boolean moving() {return(insight && (rc.dist(to) > TILE));}
    }

    /* Tracking */

    /* The tracked animals, brought up to date: in sight, heading, remembered, dropped. */
    public static List<Track> update(BotContext ctx) {
	Danger.Watch w = ctx.watch;
	long now = System.currentTimeMillis();
	Coord2d me = ctx.mypos();
	Set<Long> here = new HashSet<>();
	for(Gob g : Danger.threats(ctx)) {
	    Track t = w.tracks.get(g.id);
	    if(t == null)
		w.tracks.put(g.id, t = new Track(g.id, BotContext.resname(g)));
	    Coord2d p = Pathfinder.predict(g, AHEAD);
	    t.rc = g.rc;
	    t.to = (p == null) ? g.rc : p;
	    t.seen = now;
	    t.insight = true;
	    t.coming = (me != null) && (p != null) && (p.dist(me) < g.rc.dist(me) - TILE);
	    here.add(g.id);
	}
	for(Iterator<Track> i = w.tracks.values().iterator(); i.hasNext();) {
	    Track t = i.next();
	    if(here.contains(t.id))
		continue;
	    t.insight = t.coming = false;
	    t.to = t.rc;
	    boolean dead = !ctx.gobs(g -> (g.id == t.id) && BotContext.dead(g)).isEmpty();
	    if(dead || (now - t.seen > REMEMBER) || ((me != null) && (t.rc.dist(me) < ONSCREEN)))
		i.remove();
	}
	return(new ArrayList<>(w.tracks.values()));
    }

    /* The tracked animal p comes within d of, nearest first; null for none. */
    public static Track near(List<Track> tr, Coord2d p, double d) {
	Track best = null;
	double bd = d;
	for(Track t : tr) {
	    double x = t.dist(p);
	    if(x < bd) {
		bd = x;
		best = t;
	    }
	}
	return(best);
    }

    /* A tracked animal near enough to waypoint n to keep the patrol off it, when the watch is on here. */
    public static Track near(BotContext ctx, NavGraph.Node n) {
	Danger.Watch w = ctx.watch;
	if((w == null) || !Danger.flagged(ctx, w))
	    return(null);
	Coord2d c = pos(ctx, n);
	return((c == null) ? null : near(update(ctx), c, Danger.dist() + PAD));
    }

    /* Planning */

    static double segdist(Coord2d p, Coord2d a, Coord2d b) {
	Coord2d ab = b.sub(a);
	double l2 = ab.x * ab.x + ab.y * ab.y;
	double t = (l2 == 0) ? 0 : Math.max(0, Math.min(1, ((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / l2));
	return(p.dist(a.add(ab.mul(t))));
    }

    /* Whether the straight walk a -> b stays on cells ok allows (sampled every half tile). */
    static boolean line(Coord2d a, Coord2d b, java.util.function.Predicate<Coord2d> ok) {
	int n = Math.max(1, (int)Math.ceil(a.dist(b) / (TILE / 2)));
	for(int i = 1; i <= n; i++) {
	    if(!ok.test(a.add(b.sub(a).mul((double)i / n))))
		return(false);
	}
	return(true);
    }

    /*
     * A way from a to b over tile cells that ok allows (the cell's middle and the tile it lies on), as the
     * points to walk, b last; null when there is none. The cell a stands on is always allowed.
     * Pure, for the self test: ok holds the animals, the band and the ground.
     */
    public static List<Coord2d> plan(Coord2d a, Coord2d b, double margin, BiPredicate<Coord2d, Coord> ok) {
	java.util.function.Predicate<Coord2d> okp = p -> ok.test(p, p.floor(MCache.tilesz));
	if(line(a, b, okp))
	    return(new ArrayList<>(Collections.singletonList(b)));
	Coord lo = Coord2d.of(Math.min(a.x, b.x) - margin, Math.min(a.y, b.y) - margin).floor(MCache.tilesz);
	Coord hi = Coord2d.of(Math.max(a.x, b.x) + margin, Math.max(a.y, b.y) + margin).floor(MCache.tilesz);
	int w = Math.min(SPAN, hi.x - lo.x + 1), h = Math.min(SPAN, hi.y - lo.y + 1);
	Coord at = a.floor(MCache.tilesz), bt = b.floor(MCache.tilesz);
	if((bt.x < lo.x) || (bt.y < lo.y) || (bt.x >= lo.x + w) || (bt.y >= lo.y + h))
	    return(null);
	byte[] cell = new byte[w * h];	/* 0 not looked at, 1 allowed, 2 not */
	int s = (at.x - lo.x) + (at.y - lo.y) * w, goal = (bt.x - lo.x) + (bt.y - lo.y) * w;
	cell[s] = 1;
	double[] g = new double[w * h];
	int[] from = new int[w * h];
	Arrays.fill(g, Double.MAX_VALUE);
	g[s] = 0;
	from[s] = -1;
	PriorityQueue<double[]> open = new PriorityQueue<>(Comparator.comparingDouble(x -> x[0]));
	open.add(new double[] {0, s});
	int[] dx = {1, -1, 0, 0, 1, 1, -1, -1}, dy = {0, 0, 1, -1, 1, -1, 1, -1};
	boolean found = false;
	while(!open.isEmpty()) {
	    double[] o = open.poll();
	    int cur = (int)o[1];
	    if(cur == goal) {
		found = true;
		break;
	    }
	    int x = cur % w, y = cur / w;
	    for(int d = 0; d < 8; d++) {
		int nx = x + dx[d], ny = y + dy[d];
		if(!allowed(cell, w, h, lo, nx, ny, ok))
		    continue;
		if((d >= 4) && (!allowed(cell, w, h, lo, x + dx[d], y, ok) || !allowed(cell, w, h, lo, x, y + dy[d], ok)))
		    continue;
		int ni = nx + ny * w;
		double ng = g[cur] + ((d >= 4) ? Math.sqrt(2) : 1);
		if(ng < g[ni]) {
		    g[ni] = ng;
		    from[ni] = cur;
		    open.add(new double[] {ng + Math.hypot((ni % w) - (goal % w), (ni / w) - (goal / w)), ni});
		}
	    }
	}
	if(!found)
	    return(null);
	List<Coord2d> pts = new ArrayList<>();
	for(int c = from[goal]; (c >= 0) && (c != s); c = from[c])
	    pts.add(Coord2d.of(lo.x + (c % w) + 0.5, lo.y + (c / w) + 0.5).mul(MCache.tilesz));
	Collections.reverse(pts);
	pts.add(b);
	/* Only the turns needed for a clear straight walk. */
	List<Coord2d> ret = new ArrayList<>();
	Coord2d anchor = a;
	int i = 0;
	while(i < pts.size()) {
	    int j = i;
	    while((j + 1 < pts.size()) && line(anchor, pts.get(j + 1), okp))
		j++;
	    ret.add(pts.get(j));
	    anchor = pts.get(j);
	    i = j + 1;
	}
	return(ret);
    }

    private static boolean allowed(byte[] cell, int w, int h, Coord lo, int x, int y, BiPredicate<Coord2d, Coord> ok) {
	if((x < 0) || (y < 0) || (x >= w) || (y >= h))
	    return(false);
	int i = x + y * w;
	if(cell[i] == 0) {
	    Coord t = Coord.of(lo.x + x, lo.y + y);
	    cell[i] = (byte)(ok.test(Coord2d.of(t).add(0.5, 0.5).mul(MCache.tilesz), t) ? 1 : 2);
	}
	return(cell[i] == 1);
    }

    /* The cell test in the game: no tracked animal within d, within BAND of a waypoint, ground that can be walked. */
    static BiPredicate<Coord2d, Coord> ok(BotContext ctx, List<Track> tr, double d) {
	List<Coord2d> nodes = new ArrayList<>();
	for(NavGraph.Node n : ctx.graph.nodes()) {
	    Coord2d c = pos(ctx, n);
	    if(c != null)
		nodes.add(c);
	}
	MCache map = ctx.gui.ui.sess.glob.map;
	Map<Integer, Boolean> tiles = new HashMap<>();
	return((p, t) -> {
		if(near(tr, p, d) != null)
		    return(false);
		boolean in = false;
		for(Coord2d n : nodes) {
		    if(n.dist(p) <= BAND) {
			in = true;
			break;
		    }
		}
		if(!in)
		    return(false);
		try {
		    int id = map.gettile(t);
		    Boolean bad = tiles.get(id);
		    if(bad == null) {
			String nm = map.tilesetr(id).name;
			bad = false;
			for(String b : Pathfinder.blocktiles)
			    bad |= nm.startsWith(b);
			tiles.put(id, bad);
		    }
		    return(!bad);
		} catch(Loading l) {
		    return(false);
		}
	    });
    }

    /* Walking a leg */

    /*
     * Walks to the first point of ahead it can keep the distance on the way to (waypoints of the route,
     * then the destination), last with tol. Returns the index reached; -1 when the walk itself failed.
     * No way: a patrol gets Danger.Blocked; any other job travels home and ends.
     */
    public static int leg(BotContext ctx, List<Coord2d> ahead, double lasttol) {
	Danger.Watch w = ctx.watch;
	boolean was = w.busy;
	w.busy = true;
	try {
	    return(leg0(ctx, ahead, lasttol));
	} finally {
	    w.busy = was;
	}
    }

    private static int leg0(BotContext ctx, List<Coord2d> ahead, double lasttol) {
	Danger.Watch w = ctx.watch;
	double d = Danger.dist();
	long end = System.currentTimeMillis() + LEGMAX, waiting = 0;
	int fails = 0;
	String going = null;
	while(true) {
	    ctx.check();
	    long now = System.currentTimeMillis();
	    List<Track> tr = update(ctx);
	    Coord2d me = ctx.mypos();
	    if(me == null) {
		ctx.sleep(200);
		continue;
	    }
	    if(now > end)
		giveup(ctx, near(tr, me, Double.MAX_VALUE), "getting past the animals took too long");
	    Track c = charging(tr, me);
	    if(c != null) {
		sprint(ctx, c, ahead.get(0));
		continue;
	    }
	    /* Within the planning width: out of it first, or no way can start here. */
	    Track z = near(tr, me, d + PAD);
	    if(z != null) {
		if(!stepout(ctx, z, ahead.get(0), d + PAD + TILE, false))
		    giveup(ctx, z, "no room to keep away from a " + z.kind());
		continue;
	    }
	    BiPredicate<Coord2d, Coord> ok = ok(ctx, tr, d + PAD);
	    List<Coord2d> way = null;
	    int k = -1;
	    for(int i = 0; i < ahead.size(); i++) {
		if(near(tr, ahead.get(i), d + PAD) != null)
		    continue;
		way = plan(me, ahead.get(i), BAND, ok);
		if(way != null) {
		    k = i;
		    break;
		}
	    }
	    if(way == null) {
		Track b = near(tr, ahead.get(0), Double.MAX_VALUE);
		String what = (b == null) ? "animal" : b.kind();
		boolean wander = false;
		for(Track t : tr)
		    wander |= t.moving();
		if(waiting == 0)
		    waiting = now;
		if(wander && (now - waiting < WAIT)) {
		    if(going == null || !going.equals("wait"))
			ctx.log("Danger: no way past the %s yet; waiting for it to move off", what);
		    going = "wait";
		    ctx.sleep(500);
		    continue;
		}
		giveup(ctx, b, String.format("no way round the %s within %d tiles of the route, keeping %d tiles from it",
					     what, Math.round(BAND / TILE), Danger.tiles()));
	    }
	    waiting = 0;
	    String now2 = (way.size() > 1) ? ("round:" + k) : ("on:" + k);
	    if(!now2.equals(going)) {
		if(way.size() > 1) {
		    Track b = near(tr, me, Double.MAX_VALUE);
		    ctx.log("Danger: going round the %s, %d turns%s", (b == null) ? "animals" : b.kind(), way.size() - 1,
			    (k > 0) ? (", " + k + " waypoints passed over") : "");
		} else if(k > 0) {
		    ctx.log("Danger: %d waypoints near the animals passed over", k);
		}
	    }
	    going = now2;
	    double tol = (k == ahead.size() - 1) ? lasttol : TILE;
	    int r;
	    try(Timing.Span t = (way.size() > 1) ? Timing.begin("going round animals") : null) {
		r = walk(ctx, way, tol, d);
	    }
	    if(r == 0)
		return(k);
	    if((r == 2) && (++fails >= 3))
		return(-1);
	}
    }

    /* A tracked animal in sight walking toward the character within CHARGE. */
    static Track charging(List<Track> tr, Coord2d me) {
	for(Track t : tr) {
	    if(t.insight && t.coming && (t.rc.dist(me) < CHARGE))
		return(t);
	}
	return(null);
    }

    /*
     * Walks way's points, the last within tol. 0: there; 1: stopped to plan again (an animal came at the
     * character or near the rest of the way); 2: the walk failed.
     */
    static int walk(BotContext ctx, List<Coord2d> way, double tol, double d) {
	boolean[] stopped = {false};
	for(int i = 0; i < way.size(); i++) {
	    List<Coord2d> rest = way.subList(i, way.size());
	    Coord2d me = ctx.mypos();
	    if((i == way.size() - 1) && (me != null)) {
		String why = Gates.through(ctx, me, way.get(i));
		if(why != null) {
		    ctx.log("Route: %s", why);
		    return(2);
		}
	    }
	    double wt = (i == way.size() - 1) ? tol : TILE;
	    Walker.Outcome o = ctx.walker.walk(way.get(i), wt, Collections.emptySet(), 120000, () -> {
		    List<Track> tr = update(ctx);
		    Coord2d p = ctx.mypos();
		    if(p == null)
			return(false);
		    if((charging(tr, p) != null) || (near(tr, p, d) != null) || blocks(tr, p, rest, d)) {
			stopped[0] = true;
			return(true);
		    }
		    return(false);
		});
	    if(stopped[0])
		return(1);
	    if(o != Walker.Outcome.ARRIVED)
		return(2);
	}
	return(0);
    }

    /* Whether a tracked animal comes within d of the rest of the way from p. */
    static boolean blocks(List<Track> tr, Coord2d p, List<Coord2d> rest, double d) {
	Coord2d a = p;
	for(Coord2d b : rest) {
	    for(Track t : tr) {
		/* Two segments: sample the way every half tile against the animal's own segment. */
		int n = Math.max(1, (int)Math.ceil(a.dist(b) / (TILE / 2)));
		for(int i = 0; i <= n; i++) {
		    if(t.dist(a.add(b.sub(a).mul((double)i / n))) < d)
			return(true);
		}
	    }
	    a = b;
	}
	return(false);
    }

    /* Out of the way, sideways */

    /*
     * A spot r from animal t, never back toward it (within 100 degrees of straight away), clear of the
     * other animals and on walkable ground in the band, nearest to aim: sideways along the way on.
     */
    static Coord2d spot(BotContext ctx, Track t, Coord2d me, Coord2d aim, double r, List<Track> tr) {
	List<Track> others = new ArrayList<>(tr);
	others.remove(t);
	BiPredicate<Coord2d, Coord> ok = ok(ctx, others, Danger.dist());
	Coord2d v = me.sub(t.rc);
	double base = (v.abs() < 0.01) ? 0 : Math.atan2(v.y, v.x);
	Coord2d best = null;
	double bd = Double.MAX_VALUE;
	for(int deg = -100; deg <= 100; deg += 10) {
	    double a = base + Math.toRadians(deg);
	    Coord2d p = t.rc.add(Coord2d.sc(a, r));
	    if(!ok.test(p, p.floor(MCache.tilesz)))
		continue;
	    double x = p.dist(aim);
	    if(x < bd) {
		bd = x;
		best = p;
	    }
	}
	return(best);
    }

    /* To a spot r from t (spot), at the fastest speed when run. False when there is none. */
    static boolean stepout(BotContext ctx, Track t, Coord2d aim, double r, boolean run) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(true);
	Coord2d to = spot(ctx, t, me, aim, r, update(ctx));
	if(to == null)
	    return(false);
	Coord2d from = t.rc;
	ctx.walker.walk(to, TILE, Collections.emptySet(), 60000, () -> {
		update(ctx);
		Track x = ctx.watch.tracks.get(t.id);
		/* It moved a good way: a new spot. */
		return((x != null) && x.insight && (x.rc.dist(from) > 3 * TILE) && !run);
	    });
	return(true);
    }

    /*
     * An animal coming at the character: the fastest speed out to SPRINT from it, sideways toward aim
     * where the ground lets, then the speed it had. Over RUNMAX of running in all: home, and the job ends.
     */
    static void sprint(BotContext ctx, Track t, Coord2d aim) {
	Danger.Watch w = ctx.watch;
	ctx.log("Danger: a %s is coming at the character; running out to %d tiles", t.kind(), Math.round(SPRINT / TILE));
	long start = System.currentTimeMillis();
	int was = Danger.speed(ctx);
	try(Timing.Span s = Timing.begin("running away")) {
	    Danger.fastest(ctx);
	    if(!stepout(ctx, t, aim, SPRINT, true)) {
		Gob g = gob(ctx, t.id);
		if(g != null)
		    Danger.flee(ctx, g, System.currentTimeMillis() + 30000);
	    }
	} finally {
	    Danger.setspeed(ctx, was);
	    w.ran += System.currentTimeMillis() - start;
	}
	if(w.ran > RUNMAX) {
	    ctx.log("Danger: ran from animals for over %d minutes; travelling home", RUNMAX / 60000);
	    Travel.home(ctx);
	    Danger.cancel(ctx, w, "animals kept coming at the character");
	}
    }

    /*
     * Working (not on a route leg): out to the distance, sideways, then back to the spot once no animal is
     * within the distance of it. Not clear within WAIT: the job ends as before (Danger.giveup).
     */
    public static void work(BotContext ctx, Track t) {
	Danger.Watch w = ctx.watch;
	Coord2d spot = ctx.mypos();
	if(spot == null)
	    return;
	double d = Danger.dist();
	ctx.log("Danger: a %s within %d tiles while working; stepping out until it moves off", t.kind(), Danger.tiles());
	w.busy = true;
	try(Timing.Span s = Timing.begin("keeping away from animals")) {
	    long end = System.currentTimeMillis() + WAIT;
	    while(true) {
		ctx.check();
		List<Track> tr = update(ctx);
		Coord2d me = ctx.mypos();
		if(me == null) {
		    ctx.sleep(200);
		    continue;
		}
		Track c = charging(tr, me);
		if(c != null) {
		    sprint(ctx, c, spot);
		    continue;
		}
		Track z = near(tr, me, d);
		if(z != null) {
		    if(!stepout(ctx, z, spot, d + PAD, false))
			giveup(ctx, z, "no room to keep away from a " + z.kind() + " while working");
		    continue;
		}
		if(near(tr, spot, d + PAD) == null) {
		    ctx.log("Danger: the animals moved off; back to work");
		    ctx.walker.walk(spot, TILE, Collections.emptySet(), 60000);
		    return;
		}
		if(System.currentTimeMillis() > end)
		    giveup(ctx, near(tr, spot, Double.MAX_VALUE), "a " + t.kind() + " stayed near where the character was working");
		ctx.sleep(500);
	    }
	} finally {
	    w.busy = false;
	}
    }

    /* Giving up: a patrol's waypoint is blocked; any other job walks away along the route, goes home and ends. */
    static void giveup(BotContext ctx, Track t, String why) {
	Danger.Watch w = ctx.watch;
	ctx.log("Danger: %s", why);
	if(w.skip)
	    throw(new Danger.Blocked(why));
	Gob g = (t == null) ? null : gob(ctx, t.id);
	if(g != null)
	    Danger.retreat(ctx, g);
	Travel.home(ctx);
	Danger.cancel(ctx, w, why);
    }

    static Gob gob(BotContext ctx, long id) {
	return(ctx.gobs(x -> x.id == id).stream().findFirst().orElse(null));
    }

    static Coord2d pos(BotContext ctx, NavGraph.Node n) {
	try {
	    return(ctx.lc.resolve(n.loc));
	} catch(RuntimeException e) {
	    return(null);
	}
    }
}
