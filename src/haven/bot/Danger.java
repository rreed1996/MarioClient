package haven.bot;

import haven.*;
import java.util.*;

/*
 * Dangerous animals and strangers. In a network flagged in the Waypoints window every job step watches for
 * the animals on the list and for players not on the kin list. File danger.txt:
 *   dist <tiles>
 *   animal <resource name>
 */
public class Danger {
    public static final String FILE = "danger.txt";
    /* Players are taken for strangers only after this long without kin marks: the marks arrive late. */
    static final long KINWAIT = 2000;
    /* Walking away along the route, or running from a stranger, ends after this even if still in sight. */
    static final long AWAYMAX = 120000;
    /* A circle round an animal gives up after this. */
    static final long AROUNDMAX = 300000;
    /* An animal that has moved less than a tile for this long has stopped. */
    static final long STILL = 2000;
    static final double TILE = MCache.tilesz.x;

    /* The job ended by the watch: the character went home. */
    public static class Cancelled extends RuntimeException {
	public Cancelled(String msg) {super(msg);}
    }

    /* A patrol's waypoint that can't be reached for animals (the forager goes on with the rest). */
    public static class Blocked extends RuntimeException {
	public Blocked(String msg) {super(msg);}
    }

    /* An animal came close while a route leg was walked: Navigator goes round it. */
    public static class Spotted extends RuntimeException {
	public final Gob gob;
	Spotted(Gob gob) {super("dangerous animal near"); this.gob = gob;}
    }

    /* The list */

    private static List<String> animals = null;
    private static int tiles = 20;

    private static synchronized void load() {
	if(animals != null)
	    return;
	animals = new ArrayList<>();
	List<String> lines = Store.read(FILE);
	if(lines.isEmpty()) {
	    for(GameFacts.Fact f : GameFacts.all()) {
		if(f.key.startsWith("danger."))
		    animals.add(f.value());
	    }
	    return;
	}
	for(String ln : lines) {
	    String[] p = ln.trim().split("\\s+", 2);
	    if(p.length < 2)
		continue;
	    if(p[0].equals("dist")) {
		try {
		    tiles = Math.max(1, Integer.parseInt(p[1].trim()));
		} catch(NumberFormatException e) {
		}
	    } else if(p[0].equals("animal") && !animals.contains(p[1].trim())) {
		animals.add(p[1].trim());
	    }
	}
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	out.add("dist " + tiles);
	for(String a : animals)
	    out.add("animal " + a);
	Store.write(FILE, out);
    }

    /* Read again when another computer changed it (Sync). */
    public static synchronized void reload() {animals = null;}

    public static synchronized List<String> animals() {load(); return(new ArrayList<>(animals));}
    public static synchronized int tiles() {load(); return(tiles);}
    public static double dist() {return(tiles() * TILE);}

    public static synchronized boolean add(String res) {
	load();
	if((res == null) || animals.contains(res))
	    return(false);
	animals.add(res);
	save();
	return(true);
    }

    public static synchronized void remove(String res) {
	load();
	if(animals.remove(res))
	    save();
    }

    public static synchronized void settiles(int t) {
	load();
	tiles = Math.max(1, Math.min(60, t));
	save();
    }

    public static boolean listed(Gob g) {
	String nm = BotContext.resname(g);
	return((nm != null) && animals().contains(nm));
    }

    /* A listed animal that can still hurt: not dead or knocked out. */
    public static boolean threat(Gob g) {
	return(listed(g) && !BotContext.dead(g));
    }

    /* The short name of an animal for reports: bear from gfx/kritter/bear/bear. */
    public static String kind(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    /* Per job step */

    public static class Watch {
	/* Every listed animal seen this step, by object number. */
	public final Map<Long, String> seen = new LinkedHashMap<>();
	final Map<Long, Long> players = new HashMap<>();
	/* Inside Navigator.go: animals are only reacted to while a leg is walked (leg). */
	int travel = 0;
	boolean leg = false;
	/* Going round, walking away or running: no new reaction meanwhile. */
	boolean busy = false, fleeing = false;
	/* Patrol jobs (the forager): a waypoint blocked by animals is skipped, not a reason to go home. */
	public boolean skip = false;
	Cancelled cancelled = null;
	long last = 0, nett = 0;
	boolean flagged = false;

	/* "5 (2 boar, 2 badger, 1 bear)" */
	public String tally() {
	    Map<String, Integer> n = new TreeMap<>();
	    for(String r : seen.values())
		n.merge(kind(r), 1, Integer::sum);
	    List<Map.Entry<String, Integer>> l = new ArrayList<>(n.entrySet());
	    l.sort((a, b) -> b.getValue() - a.getValue());
	    List<String> parts = new ArrayList<>();
	    for(Map.Entry<String, Integer> e : l)
		parts.add(e.getValue() + " " + e.getKey());
	    return(seen.size() + (parts.isEmpty() ? "" : (" (" + String.join(", ", parts) + ")")));
	}
    }

    /* Is the character in a flagged network: the nearest waypoint's, else the job's own networks. */
    static boolean flagged(BotContext ctx, Watch w) {
	long now = System.currentTimeMillis();
	if(now - w.nett < 2000)
	    return(w.flagged);
	w.nett = now;
	String n = null;
	try {
	    n = Networks.here(ctx, Navigator.NEAR);
	} catch(RuntimeException e) {
	}
	boolean f = false;
	if(n != null) {
	    f = ctx.graph.dangerous(n);
	} else {
	    for(String x : ctx.nets)
		f |= ctx.graph.dangerous(x);
	}
	return(w.flagged = f);
    }

    /* Listed animals the client sees, not dead. */
    public static List<Gob> threats(BotContext ctx) {
	List<String> l = animals();
	return(ctx.gobs(g -> {String nm = BotContext.resname(g); return((nm != null) && l.contains(nm) && !BotContext.dead(g));}));
    }

    /* A listed animal in sight within the distance of waypoint n, when the watch is on here; else null. */
    public static Gob near(BotContext ctx, NavGraph.Node n) {
	Watch w = ctx.watch;
	if((w == null) || !flagged(ctx, w))
	    return(null);
	Coord2d c = pos(ctx, n);
	return((c == null) ? null : nearest(threats(ctx), c, dist()));
    }

    static Gob nearest(List<Gob> l, Coord2d c, double within) {
	Gob best = null;
	double bd = within;
	for(Gob g : l) {
	    double d = g.rc.dist(c);
	    if(d <= bd) {
		bd = d;
		best = g;
	    }
	}
	return(best);
    }

    /* A player other than the character with no kin marks, seen for KINWAIT. */
    static Gob stranger(BotContext ctx, Watch w) {
	Gob pl = ctx.player();
	if(pl == null)
	    return(null);
	String dir = GameFacts.s("dir.players");
	long now = System.currentTimeMillis();
	Set<Long> here = new HashSet<>();
	Gob ret = null;
	for(Gob g : ctx.gobs(g -> {String nm = BotContext.resname(g); return((nm != null) && nm.startsWith(dir));})) {
	    if((g.id == pl.id) || (g.getattr(Following.class) != null))
		continue;
	    here.add(g.id);
	    if(Kin.kin(g)) {
		w.players.remove(g.id);
		continue;
	    }
	    long t0 = w.players.computeIfAbsent(g.id, k -> now);
	    if((now - t0 >= KINWAIT) && (ret == null))
		ret = g;
	}
	w.players.keySet().retainAll(here);
	return(ret);
    }

    /*
     * Called from every BotContext.check of a job step. In a flagged network: a stranger makes the character
     * run, travel home and end the job. An animal within the distance: round it on a route leg (Spotted),
     * else away from it, then home and the job ends.
     */
    public static void tick(BotContext ctx) {
	Watch w = ctx.watch;
	if(w == null)
	    return;
	if(w.cancelled != null)
	    throw(w.cancelled);
	long now = System.currentTimeMillis();
	if(now - w.last < 300)
	    return;
	w.last = now;
	if(!flagged(ctx, w))
	    return;
	Coord2d me = ctx.mypos();
	if(me == null)
	    return;
	List<Gob> th = threats(ctx);
	for(Gob g : th)
	    w.seen.putIfAbsent(g.id, BotContext.resname(g));
	if(!w.fleeing) {
	    Gob s = stranger(ctx, w);
	    if(s != null) {
		ctx.log("Danger: a stranger (not kin) is in sight; running away");
		w.fleeing = w.busy = true;
		try {
		    flee(ctx, s);
		    Travel.home(ctx);
		} finally {
		    w.fleeing = w.busy = false;
		}
		cancel(ctx, w, "a stranger came in sight");
	    }
	}
	if(w.busy)
	    return;
	Gob near = nearest(th, me, dist());
	if(near == null)
	    return;
	if(w.leg)
	    throw(new Spotted(near));
	/* Between legs, or a patrol job (it only travels): the next leg goes round it. */
	if((w.travel > 0) || w.skip)
	    return;
	ctx.log("Danger: %s within %d tiles while working; walking away", kind(BotContext.resname(near)), tiles());
	w.busy = true;
	try {
	    away(ctx, near);
	    retreat(ctx, near);
	    Travel.home(ctx);
	} finally {
	    w.busy = false;
	}
	cancel(ctx, w, "a " + kind(BotContext.resname(near)) + " came within " + tiles() + " tiles while working");
    }

    /* Ends the job: Discord is told, and every later check throws the same again. */
    static void cancel(BotContext ctx, Watch w, String why) {
	String job = ctx.mgr().currentjob();
	String msg = "Cancelled: " + why + ". The character travelled home.";
	ctx.log("Danger: %s", msg);
	Notify.post("danger", "⚠️ **" + ((job == null) ? "Job" : job) + "**", msg);
	w.cancelled = new Cancelled(msg);
	throw(w.cancelled);
    }

    /* The circle */

    /*
     * The points of a circle of radius r round a, from the angle of from to the angle of to, going
     * counter-clockwise (side 1) or clockwise (side -1), about every step units. The first point is
     * from's angle, the last to's.
     */
    public static List<Coord2d> arc(Coord2d a, Coord2d from, Coord2d to, double r, int side, double step) {
	double t0 = Math.atan2(from.y - a.y, from.x - a.x), t1 = Math.atan2(to.y - a.y, to.x - a.x);
	double d = t1 - t0;
	while(d < 0)
	    d += 2 * Math.PI;
	while(d >= 2 * Math.PI)
	    d -= 2 * Math.PI;
	/* Both on one line from the animal: no circle, straight out. */
	if((d < 1e-6) || (d > 2 * Math.PI - 1e-6))
	    d = 0;
	if((side < 0) && (d > 0))
	    d -= 2 * Math.PI;
	int n = Math.max(1, (int)Math.ceil(Math.abs(d) * r / step));
	List<Coord2d> ret = new ArrayList<>();
	for(int i = 0; i <= n; i++) {
	    double t = t0 + d * i / n;
	    ret.add(Coord2d.of(a.x + r * Math.cos(t), a.y + r * Math.sin(t)));
	}
	return(ret);
    }

    /* The circle's length along its points. */
    public static double length(List<Coord2d> pts) {
	double l = 0;
	for(int i = 1; i < pts.size(); i++)
	    l += pts.get(i).dist(pts.get(i - 1));
	return(l);
    }

    /* Every point farther than d from every other animal. */
    public static boolean clear(List<Coord2d> pts, List<Coord2d> others, double d) {
	for(Coord2d p : pts) {
	    for(Coord2d o : others) {
		if(p.dist(o) <= d)
		    return(false);
	    }
	}
	return(true);
    }

    /* The first point ahead farther than d from every animal, -1 if none. */
    public static int rejoin(List<Coord2d> ahead, List<Coord2d> animals, double d) {
	for(int i = 0; i < ahead.size(); i++) {
	    if(clear(Collections.singletonList(ahead.get(i)), animals, d))
		return(i);
	}
	return(-1);
    }

    /*
     * Goes round animal g on a circle at the distance, to the first point ahead (route waypoints, then the
     * destination) clear of every animal. The shorter side clear of the others is taken; an animal that
     * turns up on it turns the character back to the other side. Returns the index of the point reached.
     * Neither side clear, or nothing ahead clear: the patrol's Blocked, else away, home and the job ends.
     */
    public static int around(BotContext ctx, Gob g, List<Coord2d> ahead) {
	Watch w = ctx.watch;
	String what = kind(BotContext.resname(g));
	double d = dist(), r = d + TILE;
	long end = System.currentTimeMillis() + AROUNDMAX;
	Set<Integer> failed = new HashSet<>();
	int side = 0;
	w.busy = true;
	try(Timing.Span t = Timing.begin("going round animals")) {
	    while(true) {
		ctx.check();
		if(System.currentTimeMillis() > end)
		    giveup(ctx, g, "going round a " + what + " took too long");
		Gob cur = ctx.gobs(x -> x.id == g.id).stream().findFirst().orElse(null);
		Coord2d me = ctx.mypos();
		if(me == null) {
		    ctx.sleep(200);
		    continue;
		}
		/* Gone from sight, or dead: back to the route where it was left. */
		if((cur == null) || BotContext.dead(cur)) {
		    ctx.log("Danger: the %s is gone; back to the route", what);
		    return(-1);
		}
		Coord2d a = cur.rc;
		List<Coord2d> others = new ArrayList<>(), all = new ArrayList<>();
		for(Gob o : threats(ctx)) {
		    all.add(o.rc);
		    if(o.id != g.id)
			others.add(o.rc);
		}
		int k = rejoin(ahead, all, d);
		if(k < 0)
		    giveup(ctx, cur, "a " + what + " is within " + tiles() + " tiles of where the character was going");
		/* Both sides, the shorter first; one already failed is passed over. */
		List<Coord2d> best = null;
		int bs = 0;
		for(int s : new int[] {1, -1}) {
		    if(failed.contains(s))
			continue;
		    List<Coord2d> pts = arc(a, me, ahead.get(k), r, s, 3 * TILE);
		    if(!clear(pts, others, d))
			continue;
		    if((best == null) || (side == s) || ((side == 0) && (length(pts) < length(best)))) {
			best = pts;
			bs = s;
		    }
		}
		if(best == null)
		    giveup(ctx, cur, "other animals on both sides of a " + what);
		if((side != 0) && (bs != side))
		    ctx.log("Danger: the other side of the %s", what);
		side = bs;
		ctx.log("Danger: going round a %s, %s, %d tiles from it", what, (side > 0) ? "one side" : "the other side", Math.round(r / TILE));
		switch(walkarc(ctx, g.id, a, best, ahead.get(k), d)) {
		case 0:
		    return(k);
		case 1:	/* it moved: keep the distance until it stops, then the circle again, same side */
		    if(!keepaway(ctx, g, r, end, what)) {
			ctx.log("Danger: the %s is gone; back to the route", what);
			return(-1);
		    }
		    break;
		case 2:	/* another animal on this side, or the way failed: the other side */
		    failed.add(side);
		    side = 0;
		    break;
		}
	    }
	} finally {
	    w.busy = false;
	}
    }

    /*
     * While animal g moves: straight away from it whenever it comes within r, until it has stood still for
     * STILL. False when it is gone from sight or dead.
     */
    private static boolean keepaway(BotContext ctx, Gob g, double r, long end, String what) {
	ctx.log("Danger: the %s is moving; keeping %d tiles from it until it stops", what, Math.round(r / TILE));
	Coord2d last = null;
	long since = System.currentTimeMillis();
	while(true) {
	    ctx.check();
	    long now = System.currentTimeMillis();
	    if(now > end)
		giveup(ctx, g, "going round a " + what + " took too long");
	    Gob cur = ctx.gobs(x -> x.id == g.id).stream().findFirst().orElse(null);
	    if((cur == null) || BotContext.dead(cur))
		return(false);
	    if((last == null) || (cur.rc.dist(last) > TILE)) {
		last = cur.rc;
		since = now;
	    } else if(now - since >= STILL) {
		ctx.log("Danger: the %s stopped", what);
		return(true);
	    }
	    Coord2d me = ctx.mypos();
	    Coord2d v = (me == null) ? null : me.sub(cur.rc);
	    if((v == null) || (v.abs() >= r - TILE)) {
		ctx.sleep(200);
		continue;
	    }
	    if(v.abs() < 0.01)
		v = Coord2d.of(1, 0);
	    Coord2d from = cur.rc, to = from.add(v.norm().mul(r));
	    ctx.walker.walk(to, TILE, Collections.emptySet(), 10000, () -> {
		    Gob x = ctx.gobs(y -> y.id == g.id).stream().findFirst().orElse(null);
		    return((x == null) || (x.rc.dist(from) > TILE));
		});
	}
    }

    /*
     * Walks the circle's points, then out to the rejoin point. 0: there; 1: the animal moved over 2 tiles
     * (the circle is planned again); 2: another animal within the distance of the rest, or a point
     * couldn't be walked to.
     */
    private static int walkarc(BotContext ctx, long id, Coord2d a, List<Coord2d> pts, Coord2d to, double d) {
	int[] why = {0};
	List<Coord2d> rest = new ArrayList<>(pts);
	rest.add(to);
	for(int i = 0; i < rest.size(); i++) {
	    List<Coord2d> left = rest.subList(i, rest.size());
	    Walker.Outcome o = ctx.walker.walk(rest.get(i), TILE, Collections.emptySet(), 60000, () -> {
		    for(Gob x : threats(ctx)) {
			if(x.id == id) {
			    if(x.rc.dist(a) > 2 * TILE) {
				why[0] = 1;
				return(true);
			    }
			} else if(!clear(left, Collections.singletonList(x.rc), d)) {
			    why[0] = 2;
			    return(true);
			}
		    }
		    return(false);
		});
	    if(why[0] != 0)
		return(why[0]);
	    if(o != Walker.Outcome.ARRIVED)
		return(2);
	}
	return(0);
    }

    /* Out of the circle: a patrol's waypoint is blocked; any other job goes home and ends. */
    static void giveup(BotContext ctx, Gob g, String why) {
	Watch w = ctx.watch;
	ctx.log("Danger: %s", why);
	away(ctx, g);
	if(w.skip)
	    throw(new Blocked(why));
	retreat(ctx, g);
	Travel.home(ctx);
	w.busy = false;
	cancel(ctx, w, why);
    }

    /* Walking away */

    /* Away from the nearest animal in sight and along the route out of its sight, then home. */
    public static void backoff(BotContext ctx) {
	Watch w = ctx.watch;
	boolean was = (w != null) && w.busy;
	if(w != null)
	    w.busy = true;
	try {
	    Coord2d me = ctx.mypos();
	    Gob g = (me == null) ? null : nearest(threats(ctx), me, Double.MAX_VALUE);
	    if(g != null) {
		away(ctx, g);
		retreat(ctx, g);
	    }
	    Travel.home(ctx);
	} finally {
	    if(w != null)
		w.busy = was;
	}
    }

    /* Straight away from g to the distance (and a tile), when closer. */
    public static void away(BotContext ctx, Gob g) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return;
	Coord2d v = me.sub(g.rc);
	double r = dist() + TILE;
	if(v.abs() >= r)
	    return;
	if(v.abs() < 0.01)
	    v = Coord2d.of(1, 0);
	Coord2d to = g.rc.add(v.norm().mul(r));
	ctx.walker.walk(to, TILE, Collections.emptySet(), 60000);
    }

    /* Is g still in sight (the client still has it)? */
    static boolean seen(BotContext ctx, long id) {
	return(!ctx.gobs(x -> x.id == id).isEmpty());
    }

    /*
     * Back onto the route and along it, each time to the linked waypoint farthest from g, until the client
     * no longer sees it, or AWAYMAX. Before travelling home.
     */
    public static void retreat(BotContext ctx, Gob g) {
	try(Timing.Span t = Timing.begin("walking away from animals")) {
	    retreat0(ctx, g);
	}
    }

    private static void retreat0(BotContext ctx, Gob g) {
	long end = System.currentTimeMillis() + AWAYMAX;
	ctx.log("Danger: walking away along the route until the %s is out of sight", kind(BotContext.resname(g)));
	Map<Integer, List<Integer>> adj = new HashMap<>();
	for(NavGraph.Edge e : ctx.graph.edges()) {
	    if(e.portal)
		continue;
	    adj.computeIfAbsent(e.a, k -> new ArrayList<>()).add(e.b);
	    adj.computeIfAbsent(e.b, k -> new ArrayList<>()).add(e.a);
	}
	Coord2d me = ctx.mypos();
	NavGraph.Node cur = null;
	double bf = -1;
	/* Onto the route: of the waypoints within 10 tiles, the one farthest from it; else the nearest. */
	NavGraph.Node near = null;
	double nd = Navigator.NEAR;
	for(NavGraph.Node n : ctx.graph.nodes()) {
	    Coord2d c = pos(ctx, n);
	    if((c == null) || (me == null))
		continue;
	    double dm = c.dist(me);
	    if(dm < nd) {
		nd = dm;
		near = n;
	    }
	    if((dm <= 10 * TILE) && (c.dist(g.rc) > bf)) {
		bf = c.dist(g.rc);
		cur = n;
	    }
	}
	if(cur == null)
	    cur = near;
	if(cur == null) {
	    flee(ctx, g);
	    return;
	}
	Set<Integer> been = new HashSet<>();
	while((cur != null) && seen(ctx, g.id) && (System.currentTimeMillis() < end)) {
	    ctx.check();
	    been.add(cur.id);
	    Coord2d c = pos(ctx, cur);
	    if(c == null)
		break;
	    long left = Math.max(1000, end - System.currentTimeMillis());
	    ctx.walker.walk(c, TILE, Collections.emptySet(), left, () -> !seen(ctx, g.id));
	    Coord2d gc = g.rc;
	    NavGraph.Node next = null;
	    double far = c.dist(gc);
	    for(int id : adj.getOrDefault(cur.id, Collections.emptyList())) {
		NavGraph.Node n = ctx.graph.node(id);
		Coord2d nc = (n == null) ? null : pos(ctx, n);
		if((nc == null) || been.contains(id))
		    continue;
		if(nc.dist(gc) > far) {
		    far = nc.dist(gc);
		    next = n;
		}
	    }
	    cur = next;
	}
	/* The route ran out with it still in sight: straight away for the time left. */
	if(seen(ctx, g.id) && (System.currentTimeMillis() < end))
	    flee(ctx, g, end);
    }

    private static Coord2d pos(BotContext ctx, NavGraph.Node n) {
	try {
	    return(ctx.lc.resolve(n.loc));
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    /* Running */

    public static void flee(BotContext ctx, Gob g) {
	flee(ctx, g, System.currentTimeMillis() + AWAYMAX);
    }

    /*
     * At the fastest speed, straight away from g (turning up to 90 degrees either way when the ground
     * doesn't let), until the client no longer sees it or end.
     */
    static void flee(BotContext ctx, Gob g, long end) {
	try(Timing.Span t = Timing.begin("running away")) {
	    flee0(ctx, g, end);
	}
    }

    private static void flee0(BotContext ctx, Gob g, long end) {
	fastest(ctx);
	double[] turns = {0, 0.5, -0.5, 1.0, -1.0, 1.57, -1.57};
	while(seen(ctx, g.id) && (System.currentTimeMillis() < end)) {
	    ctx.check();
	    Coord2d me = ctx.mypos();
	    if(me == null) {
		ctx.sleep(200);
		continue;
	    }
	    Coord2d v = me.sub(g.rc);
	    if(v.abs() < 0.01)
		v = Coord2d.of(1, 0);
	    boolean went = false;
	    for(double t : turns) {
		Coord2d to = me.add(v.norm().rot(t).mul(25 * TILE));
		long left = Math.max(1000, Math.min(30000, end - System.currentTimeMillis()));
		Coord2d before = ctx.mypos();
		ctx.walker.walk(to, 2 * TILE, Collections.emptySet(), left, () -> !seen(ctx, g.id));
		Coord2d after = ctx.mypos();
		if((before != null) && (after != null) && (after.dist(before) > 3 * TILE)) {
		    went = true;
		    break;
		}
		if(!seen(ctx, g.id) || (System.currentTimeMillis() >= end))
		    return;
	    }
	    if(!went)
		break;
	}
    }

    /* The character's fastest speed, from the speed buttons. */
    static void fastest(BotContext ctx) {
	Speedget sg = speedget(ctx.gui);
	if((sg != null) && (sg.max >= 0) && (sg.cur != sg.max)) {
	    synchronized(ctx.ui) {
		sg.set(sg.max);
	    }
	}
    }

    private static Speedget speedget(Widget w) {
	for(Widget c = w.child; c != null; c = c.next) {
	    if(c instanceof Speedget)
		return((Speedget)c);
	    Speedget r = speedget(c);
	    if(r != null)
		return(r);
	}
	return(null);
    }
}
