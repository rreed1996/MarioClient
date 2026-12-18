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
    static final double TILE = MCache.tilesz.x;

    /* The job ended by the watch: the character went home. */
    public static class Cancelled extends RuntimeException {
	public Cancelled(String msg) {super(msg);}
    }

    /* A patrol's waypoint that can't be reached for animals (the forager goes on with the rest). */
    public static class Blocked extends RuntimeException {
	public Blocked(String msg) {super(msg);}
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
	/* The animals tracked this step (Keepaway), in sight or remembered. */
	final Map<Long, Keepaway.Track> tracks = new HashMap<>();
	/* Inside Navigator.go: legs keep away (Keepaway.leg), and no work reaction between them. */
	int travel = 0;
	/* Time spent running from animals this step. */
	long ran = 0;
	/* Keeping away, walking away or running: no new reaction meanwhile. */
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

    /* Whether route legs keep away from animals now: the watch on, in a flagged network, not already busy. */
    public static boolean active(BotContext ctx) {
	Watch w = ctx.watch;
	return((w != null) && !w.busy && flagged(ctx, w));
    }

    /* Listed animals the client sees, not dead. */
    public static List<Gob> threats(BotContext ctx) {
	List<String> l = animals();
	return(ctx.gobs(g -> {String nm = BotContext.resname(g); return((nm != null) && l.contains(nm) && !BotContext.dead(g));}));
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
     * run, travel home and end the job. The animals are tracked (Keepaway). One within the distance while
     * working: out of its way until it moves off (Keepaway.work). Route legs keep away themselves.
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
	List<Keepaway.Track> tr = Keepaway.update(ctx);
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
	/* Travelling, or a patrol job (it only travels): the legs keep away themselves. */
	if((w.travel > 0) || w.skip)
	    return;
	Keepaway.Track near = Keepaway.near(tr, me, dist());
	if(near == null)
	    near = Keepaway.charging(tr, me);
	if(near != null)
	    Keepaway.work(ctx, near);
    }

    /*
     * A living animal on the Dangerous animals list, or a player not on the kin list, within r of c (c null:
     * anywhere the client has loaded): what it is ("boar", "stranger (not kin)"), null if none. Kin marks come
     * late, so players are looked at again after KINWAIT. Any network, flagged or not (owner, 2026-12-18:
     * trips and gates).
     */
    public static String around(BotContext ctx, Coord2d c, double r) {
	for(Gob g : threats(ctx)) {
	    if((c == null) || (g.rc.dist(c) <= r))
		return(kind(BotContext.resname(g)));
	}
	String dir = GameFacts.s("dir.players");
	Gob pl = ctx.player();
	java.util.function.Predicate<Gob> person = g -> {
	    String nm = BotContext.resname(g);
	    return((nm != null) && nm.startsWith(dir) && ((pl == null) || (g.id != pl.id)) &&
		   (g.getattr(Following.class) == null) && ((c == null) || (g.rc.dist(c) <= r)));
	};
	if(!ctx.gobs(person).isEmpty()) {
	    ctx.sleep(KINWAIT);
	    for(Gob g : ctx.gobs(person)) {
		if(!Kin.kin(g))
		    return("stranger (not kin)");
	    }
	}
	return(null);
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

    /* The character's speed setting, -1 when unknown; setspeed puts one back. */
    static int speed(BotContext ctx) {
	Speedget sg = speedget(ctx.gui);
	return((sg == null) ? -1 : sg.cur);
    }

    static void setspeed(BotContext ctx, int s) {
	Speedget sg = speedget(ctx.gui);
	if((sg != null) && (s >= 0) && (sg.cur != s)) {
	    synchronized(ctx.ui) {
		sg.set(s);
	    }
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
