package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * liftdump: moves liftable objects out of a rectangle dragged on the map into Liftable Object Dump areas
 * (owner, 2026-12-18).
 *
 * The rectangle is not saved as an area: it is dragged when the job starts and outlined while it runs.
 * A big rectangle is worked in sections of up to 31x31 tiles, as clearing does, because the client only
 * knows the objects near the character. First the character walks to every section and counts the kinds
 * of object there; then a window lists them and the player unticks the kinds to leave alone (not
 * remembered between runs). Start: section by section, nearest object first, each object is lifted,
 * carried to the closest Liftable Object Dump area with room and set down as tightly as it fits, filled
 * from the side away from the area's open side (or the side the character comes in from). A kind the
 * lift fails on twice with none lifted is given up for the run. With every dump area full the object
 * goes back where it was and the job ends.
 */
public class LiftDump extends Bot {
    public static final String ROLE = "liftdump";
    /* Kinds never listed: they can't be lifted (owner: players, live animals, trees, bushes, stumps,
     * stockpiles, buildings, signs, crops). Logs lie in the trees folder too and are kept. */
    private static final String[] NEVER = {
	"gfx/borka/", "gfx/terobjs/bushes/", "gfx/terobjs/plants/", "gfx/terobjs/arch/", "gfx/terobjs/stockpile",
	"gfx/terobjs/consobj", "gfx/terobjs/items/", "gfx/tiles/", "gfx/fx/",
    };
    /* Tries for one object before it is passed over. */
    private static final int TRIES = 2;

    /* The rectangle dragged by the player, absolute tiles; null until dragged. */
    private volatile Area rect = null;
    /* The window's answer: null while open, true for Start, false for Cancel. */
    private volatile Boolean go = null;
    private final Set<String> leave = new HashSet<>();
    private MCache.RectOverlay ol = null;

    /* Counts for the summary. */
    private final Map<String, Integer> moved = new TreeMap<>();
    private final Map<String, Integer> fails = new HashMap<>();
    private final Set<String> notliftable = new TreeSet<>();
    private final Set<Long> passed = new HashSet<>();
    private final Map<Long, Integer> tries = new HashMap<>();
    /* Dump areas found full this run. */
    private final Set<Integer> full = new HashSet<>();
    private boolean noroom = false;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	if(dumps(ctx).isEmpty())
	    throw(new IllegalStateException("No area has the Liftable Object Dump role: give one that role in Bots > Areas first"));
	if(ctx.holding()) {
	    ctx.putback();
	    if(ctx.holding())
		throw(new IllegalStateException("Something is on the cursor and doesn't fit back in the inventory: put it away and start again"));
	}
	try {
	    drag(ctx);
	    Area r = rect;
	    List<Area> secs = Sections.snake(r, Sections.SIZE);
	    ctx.log("Liftable objects: %dx%d tiles, %d section%s; walking through them to see what is there",
		    r.sz().x, r.sz().y, secs.size(), (secs.size() == 1) ? "" : "s");
	    Map<String, Set<Long>> kinds = survey(ctx, secs);
	    if(kinds.isEmpty()) {
		ctx.log("Liftable objects: nothing to move in the rectangle");
		return;
	    }
	    if(!choose(ctx, kinds)) {
		ctx.log("Liftable objects: cancelled");
		return;
	    }
	    if(leave.size() == kinds.size()) {
		ctx.log("Liftable objects: every kind was left alone; nothing to do");
		return;
	    }
	    work(ctx, secs);
	} finally {
	    unoutline(ctx);
	    summary(ctx);
	}
    }

    /* Choosing */

    /* Asks for the rectangle and waits up to 10 minutes for the drag. */
    private void drag(BotContext ctx) {
	ctx.log("Liftable objects: drag a rectangle on the map over the objects to move");
	synchronized(ctx.ui) {
	    ctx.gui.map.localselect(a -> rect = a);
	}
	long end = System.currentTimeMillis() + 10 * 60000L;
	while((rect == null) && (System.currentTimeMillis() < end)) {
	    ctx.check();
	    ctx.touch();
	    ctx.sleep(100);
	}
	if(rect == null)
	    throw(new IllegalStateException("No rectangle was dragged in 10 minutes"));
	outline(ctx, rect);
    }

    private void outline(BotContext ctx, Area a) {
	synchronized(ctx.ui) {
	    MCache map = ctx.ui.sess.glob.map;
	    ol = map.new RectOverlay(MapView.selol, a);
	    map.add(ol);
	}
    }

    private void unoutline(BotContext ctx) {
	if(ol == null)
	    return;
	synchronized(ctx.ui) {
	    ctx.ui.sess.glob.map.remove(ol);
	}
	ol = null;
    }

    /* Can this object be in the list at all? */
    static boolean candidate(BotContext ctx, Gob g, String res) {
	if((res == null) || BotContext.carried(g))
	    return(false);
	Gob pl = ctx.player();
	if((pl != null) && (pl.id == g.id))
	    return(false);
	for(String p : NEVER) {
	    if(res.startsWith(p))
		return(false);
	}
	if(res.startsWith("gfx/kritter/"))
	    return(BotContext.dead(g));
	if(res.startsWith(GameFacts.s("dir.logs")))
	    return(res.endsWith(GameFacts.s("item.logend")));
	return(res.startsWith("gfx/terobjs/"));
    }

    /* The objects to look at in tiles: candidates not inside a dump area. */
    private List<Gob> objects(BotContext ctx, Area tiles) {
	List<Area> dumpt = new ArrayList<>();
	for(Areas.Area z : dumps(ctx)) {
	    try {
		Area t = z.tiles(ctx.lc);
		if(t != null)
		    dumpt.add(t);
	    } catch(Loading l) {
	    }
	}
	List<Gob> ret = new ArrayList<>();
	for(Gob g : ctx.gobs(BotContext.inarea(tiles))) {
	    if(!candidate(ctx, g, BotContext.resname(g)))
		continue;
	    boolean indump = false;
	    for(Area t : dumpt) {
		if(t.contains(BotContext.tileof(g.rc)))
		    indump = true;
	    }
	    if(!indump)
		ret.add(g);
	}
	return(ret);
    }

    /* Walks into every section and collects the kinds there (each object once). */
    private Map<String, Set<Long>> survey(BotContext ctx, List<Area> secs) {
	Map<String, Set<Long>> ret = new TreeMap<>();
	for(int i = 0; i < secs.size(); i++) {
	    ctx.check();
	    if(secs.size() > 1)
		ctx.note("Looking at section %d of %d", i + 1, secs.size());
	    enter(ctx, secs.get(i));
	    for(Gob g : objects(ctx, secs.get(i)))
		ret.computeIfAbsent(BotContext.resname(g), k -> new HashSet<>()).add(g.id);
	}
	return(ret);
    }

    /* The character near the middle of section s, so its objects are loaded. */
    private void enter(BotContext ctx, Area s) {
	Coord2d mid = BotContext.tilecenter(s.ul.add(s.sz().div(2)));
	double tol = Math.max(2.0, Math.min(s.sz().x, s.sz().y) / 4.0) * MCache.tilesz.x;
	Coord2d me = ctx.mypos();
	if((me != null) && (me.dist(mid) <= tol))
	    return;
	boolean ok;
	if((me != null) && (me.dist(mid) <= 40 * MCache.tilesz.x))
	    ok = ctx.walk(mid, tol);
	else
	    ok = ctx.nav.go(ctx.lc.loc(mid), tol);
	if(!ok)
	    ctx.note("Couldn't walk into the section at %s; judging it from where I stand", s.ul);
	/* Its objects come in as the character arrives: wait till the count holds still. */
	int[] last = {-1};
	ctx.waitfor(() -> {
		int n = ctx.gobs(BotContext.inarea(s)).size();
		boolean same = (n == last[0]);
		last[0] = n;
		return(same);
	    }, 3000);
    }

    /* A kind's name for the player: "gfx/terobjs/chest" -> "Chest". */
    public static String pretty(String res) {
	String s = Inv.shortname(res);
	return(s.isEmpty() ? s : (Character.toUpperCase(s.charAt(0)) + s.substring(1)));
    }

    /* Opens the list and waits for Start (true) or Cancel (false). */
    private boolean choose(BotContext ctx, Map<String, Set<Long>> kinds) {
	Map<String, Integer> counts = new LinkedHashMap<>();
	List<Map.Entry<String, Set<Long>>> es = new ArrayList<>(kinds.entrySet());
	es.sort((a, b) -> (b.getValue().size() != a.getValue().size()) ? (b.getValue().size() - a.getValue().size()) : pretty(a.getKey()).compareTo(pretty(b.getKey())));
	for(Map.Entry<String, Set<Long>> e : es)
	    counts.put(e.getKey(), e.getValue().size());
	ListWindow[] w = {null};
	synchronized(ctx.ui) {
	    w[0] = Fit.fit(ctx.gui.add(new ListWindow(counts), Utils.getprefc("wndc-liftdump", UI.scale(300, 150))));
	}
	ctx.log("Liftable objects: untick the kinds to leave alone in the window, then press Start");
	try {
	    while(go == null) {
		ctx.check();
		ctx.touch();
		ctx.sleep(100);
	    }
	} finally {
	    synchronized(ctx.ui) {
		if(w[0].parent != null) {
		    Utils.setprefc("wndc-liftdump", w[0].c);
		    w[0].reqdestroy();
		}
	    }
	}
	if(go) {
	    for(Map.Entry<String, Boolean> e : w[0].ticks.entrySet()) {
		if(!e.getValue())
		    leave.add(e.getKey());
	    }
	    if(!leave.isEmpty()) {
		List<String> nl = new ArrayList<>();
		for(String k : leave)
		    nl.add(pretty(k));
		ctx.log("Leaving alone: %s", String.join(", ", nl));
	    }
	}
	return(go);
    }

    /* The kinds in the rectangle, each ticked (moved) until unticked. */
    private class ListWindow extends Window {
	final Map<String, Boolean> ticks = new LinkedHashMap<>();

	ListWindow(Map<String, Integer> counts) {
	    super(Coord.z, "Move objects to dump", true);
	    Widget prev = add(new Label("Untick what to leave alone, then press Start."), 0, 0);
	    int total = 0;
	    for(Map.Entry<String, Integer> e : counts.entrySet()) {
		String k = e.getKey();
		ticks.put(k, true);
		total += e.getValue();
		CheckBox cb = new CheckBox(String.format("%s (%d)", pretty(k), e.getValue()));
		cb.a = true;
		cb.changed(on -> ticks.put(k, on));
		cb.settip(k);
		prev = add(cb, prev.pos("bl").adds(0, 6));
	    }
	    prev = add(new Label(String.format("%d objects of %d kinds", total, counts.size())), prev.pos("bl").adds(0, 10));
	    ((Label)prev).setcolor(Theme.TEXTDIM);
	    Widget b = add(new Button(UI.scale(90), "Start", () -> go = true), prev.pos("bl").adds(0, 10));
	    add(new Button(UI.scale(90), "Cancel", () -> go = false), b.pos("ur").adds(10, 0));
	    pack();
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		go = false;
		return;
	    }
	    super.wdgmsg(sender, msg, args);
	}
    }

    /* Moving */

    private void work(BotContext ctx, List<Area> secs) {
	for(int i = 0; i < secs.size(); i++) {
	    Area s = secs.get(i);
	    while(true) {
		ctx.check();
		enter(ctx, s);
		List<Gob> todo = new ArrayList<>();
		for(Gob g : objects(ctx, s)) {
		    String k = BotContext.resname(g);
		    if(!leave.contains(k) && !notliftable.contains(k) && !passed.contains(g.id))
			todo.add(g);
		}
		if(todo.isEmpty())
		    break;
		if(secs.size() > 1)
		    ctx.note("Section %d of %d: %d object%s to move", i + 1, secs.size(), todo.size(), (todo.size() == 1) ? "" : "s");
		Gob g = ctx.nearest(todo);
		move(ctx, g);
		if(noroom)
		    return;
	    }
	}
    }

    /* Lifts g, carries it to a dump area and sets it down there. */
    private void move(BotContext ctx, Gob g) {
	String k = BotContext.resname(g);
	long id = g.id;
	Coord2d was = g.rc;
	double wasa = g.a;
	double[] fp = footprint(g, k);
	if(!Swill.lift(ctx, g)) {
	    tries.merge(id, 1, Integer::sum);
	    if(tries.get(id) >= TRIES)
		passed.add(id);
	    int f = fails.merge(k, 1, Integer::sum);
	    if((f >= 2) && !moved.containsKey(k)) {
		notliftable.add(k);
		ctx.log("%s: couldn't lift one twice and none lifted yet; leaving that kind alone", pretty(k));
	    }
	    if(ctx.placing())
		ctx.cancelplace();
	    return;
	}
	if(put(ctx, id, k, fp)) {
	    moved.merge(k, 1, Integer::sum);
	    return;
	}
	/* No room anywhere: back where it was, and the job ends. */
	noroom = true;
	ctx.log("Every Liftable Object Dump area is full; putting the %s back", pretty(k));
	Gob o = ctx.ui.sess.glob.oc.getgob(id);
	if((o != null) && BotContext.carried(o)) {
	    Coord2d me = ctx.mypos();
	    if((me != null) && (me.dist(was) > 40 * MCache.tilesz.x))
		ctx.nav.go(ctx.lc.loc(was), 3 * MCache.tilesz.x);
	    if(!Swill.putdown(ctx, o, was, wasa)) {
		ctx.note("Couldn't put it back exactly; setting it down here");
		downhere(ctx, id);
	    }
	}
    }

    /* The dump areas, closest first, without those found full. */
    private List<Areas.Area> dumps(BotContext ctx) {
	List<Areas.Area> c = new ArrayList<>();
	for(Areas.Area z : ctx.areas.all()) {
	    if(z.has(ROLE, null) && !full.contains(z.id))
		c.add(z);
	}
	/* Closest by the nearest edge where the area is on this map (a long area's middle can be far off), else by its middle. */
	Coord2d me = ctx.mypos();
	List<Areas.Area> ret = new ArrayList<>(), far = new ArrayList<>();
	Map<Areas.Area, Double> d = new HashMap<>();
	for(Areas.Area z : c) {
	    Area t = tiles(ctx, z);
	    if((t != null) && (me != null)) {
		d.put(z, me.dist(edge(t, me)));
		ret.add(z);
	    } else {
		far.add(z);
	    }
	}
	ret.sort(Comparator.comparingDouble(d::get));
	while(!far.isEmpty()) {
	    Areas.Area n = ctx.areas.nearest(ctx.lc, far);
	    ret.add(n);
	    far.remove(n);
	}
	return(ret);
    }

    /* A dump area within this many tiles is walked to straight, not over the route graph. */
    private static final double NEAR = 50;

    static Area tiles(BotContext ctx, Areas.Area z) {
	try {
	    return(z.tiles(ctx.lc));
	} catch(Loading l) {
	    return(null);
	}
    }

    /* The point of tiles t nearest p, in world units. */
    static Coord2d edge(Area t, Coord2d p) {
	double w = MCache.tilesz.x;
	return(Coord2d.of(Math.max(t.ul.x * w, Math.min(t.br.x * w, p.x)), Math.max(t.ul.y * w, Math.min(t.br.y * w, p.y))));
    }

    /*
     * Into dump area z, returning its tiles. A near one is walked to straight: to its entry tile when it
     * has an open side, else its nearest edge (owner 2026-12-19: going by the route graph to the area's
     * arrival waypoint made long detours). Far off, or when the straight walk fails: over the routes.
     */
    private static Area into(BotContext ctx, Areas.Area z) {
	Area t = tiles(ctx, z);
	Coord2d me = ctx.mypos();
	if((t != null) && (me != null)) {
	    Coord2d d = OpenSide.dir(z);
	    Coord2d to = (d != null) ? OpenSide.entry(t, d) : edge(t, me);
	    if(me.dist(to) <= NEAR * MCache.tilesz.x) {
		if((me.dist(to) < 1.5 * MCache.tilesz.x) || ctx.walk(to, 1.5 * MCache.tilesz.x)) {
		    /* Its objects come in as the character arrives: wait till the count holds still. */
		    int[] last = {-1};
		    ctx.waitfor(() -> {
			    int n = ctx.gobs(BotContext.inarea(t)).size();
			    boolean same = (n == last[0]);
			    last[0] = n;
			    return(same);
			}, 3000);
		    return(t);
		}
		ctx.note("Couldn't walk straight to %s; going by the routes", z.name);
	    }
	}
	return(ctx.arrive(z));
    }

    /* Sets the carried object down in the closest dump area with room. False when none has room. */
    private boolean put(BotContext ctx, long id, String k, double[] fp) {
	for(Areas.Area z : dumps(ctx)) {
	    ctx.check();
	    if(ctx.ui.sess.glob.oc.getgob(id) == null)
		return(false);
	    if(putin(ctx, z, id, k, fp))
		return(true);
	    ctx.log("Liftable Object Dump %s is full", z.name);
	    full.add(z.id);
	}
	return(false);
    }

    /*
     * Carries the lifted object into area z and sets it down as tightly as it fits, filled from the side
     * away from the area's open side (or the side the character comes in from). False when it has no room
     * there. Shared with the Tidy job's liftable objects Storage areas.
     */
    public static boolean putin(BotContext ctx, Areas.Area z, long id, String k, double[] fp) {
	Area tiles = into(ctx, z);
	Coord2d mid = BotContext.tilecenter(tiles.ul.add(tiles.sz().div(2)));
	Coord2d open = OpenSide.dir(z);
	if(open == null) {
	    Coord2d me = ctx.mypos();
	    open = LogStack.cardinal(((me == null) ? mid.add(0, 1) : me).sub(mid));
	}
	List<Packing.Box> bad = new ArrayList<>();
	for(int n = 0; n < 6; n++) {
	    Gob o = ctx.ui.sess.glob.oc.getgob(id);
	    if(o == null)
		return(false);
	    double[] at = spot(ctx, tiles, fp, open, o, bad);
	    if(at == null)
		break;
	    Coord2d c = Coord2d.of(at[0], at[1]);
	    OpenSide.goentry(ctx, tiles, OpenSide.dir(z));
	    if(Swill.putdown(ctx, o, c, at[2]))
		return(true);
	    ctx.note("The %s didn't go down at %s; trying the next spot", pretty(k), c);
	    Packing.Box fb = box(fp, at[2]);
	    bad.add(new Packing.Box(c.x + fb.x1, c.y + fb.y1, c.x + fb.x2, c.y + fb.y2));
	}
	return(false);
    }

    /*
     * The next free spot for footprint fp in tiles: {x, y, facing}. Both facings are tried and the one
     * deeper in (further from the open side) wins; null when neither fits.
     */
    private static double[] spot(BotContext ctx, Area tiles, double[] fp, Coord2d open, Gob carried, List<Packing.Box> bad) {
	Packing.Box ab = new Packing.Box(tiles.ul.x * MCache.tilesz.x + LogStack.EDGE, tiles.ul.y * MCache.tilesz.y + LogStack.EDGE,
					 tiles.br.x * MCache.tilesz.x - LogStack.EDGE, tiles.br.y * MCache.tilesz.y - LogStack.EDGE);
	List<Packing.Box> taken = new ArrayList<>(bad);
	Area near = Area.corn(tiles.ul.sub(2, 2), tiles.br.add(2, 2));
	Gob pl = ctx.player();
	for(Gob g : ctx.gobs(BotContext.inarea(near))) {
	    if((g == carried) || (g == pl) || BotContext.carried(g))
		continue;
	    for(Coord2d[] p : ClearPath.hitboxes(g))
		taken.add(Packing.Box.of(p));
	}
	double[] best = null;
	double across = LogStack.across(fp, open);
	for(double a : new double[] {across, (across == 0) ? (Math.PI / 2) : 0}) {
	    Coord2d c = Packing.find(ab, box(fp, a), taken, null, open);
	    if(c == null)
		continue;
	    if((best == null) || (OpenSide.rank(c, open) < OpenSide.rank(Coord2d.of(best[0], best[1]), open) - 1e-6))
		best = new double[] {c.x, c.y, a};
	}
	return(best);
    }

    /* Footprint fp turned to facing a, around the object's middle. */
    private static Packing.Box box(double[] fp, double a) {
	return(Packing.Box.of(LogStack.place(fp, Coord2d.z, a)));
    }

    /* The object's footprint in its own frame (x1, y1, x2, y2): measured, else from the game, else a 1-tile square. */
    public static double[] footprint(Gob g, String res) {
	double[] fp = Footprints.get(res);
	if(fp != null)
	    return(fp);
	List<Coord2d[]> sh = new ArrayList<>();
	try {
	    Drawable d = g.getattr(Drawable.class);
	    Resource r = (d == null) ? null : d.getres();
	    if(r != null)
		sh.addAll(GobBox.shapes(r));
	} catch(Loading l) {
	}
	if(sh.isEmpty()) {
	    Coord2d[] f = GobBox.fallback(res);
	    if(f != null)
		sh.add(f);
	}
	if(sh.isEmpty()) {
	    double h = MCache.tilesz.x / 2;
	    return(new double[] {-h, -h, h, h});
	}
	double x1 = Double.MAX_VALUE, y1 = Double.MAX_VALUE, x2 = -Double.MAX_VALUE, y2 = -Double.MAX_VALUE;
	for(Coord2d[] p : sh) {
	    for(Coord2d c : p) {
		x1 = Math.min(x1, c.x); y1 = Math.min(y1, c.y);
		x2 = Math.max(x2, c.x); y2 = Math.max(y2, c.y);
	    }
	}
	return(new double[] {x1, y1, x2, y2});
    }

    /* Sets the carried object down where the character stands. */
    public static void downhere(BotContext ctx, long id) {
	Gob o = ctx.ui.sess.glob.oc.getgob(id);
	if((o == null) || !BotContext.carried(o))
	    return;
	ctx.clickgob(o, 3, 0);
	if(ctx.waitfor(ctx::placing, 4000)) {
	    ctx.place(ctx.mypos(), 0);
	    ctx.waitfor(() -> {
		    Gob x = ctx.ui.sess.glob.oc.getgob(id);
		    return((x == null) || !BotContext.carried(x));
		}, 5000);
	}
    }

    /* One line to the bot log, and to #information when anything was moved or the dumps filled up. */
    private void summary(BotContext ctx) {
	int n = 0;
	List<String> parts = new ArrayList<>();
	for(Map.Entry<String, Integer> e : moved.entrySet()) {
	    n += e.getValue();
	    parts.add(e.getValue() + " " + pretty(e.getKey()));
	}
	if((n == 0) && !noroom && notliftable.isEmpty())
	    return;
	List<String> lines = new ArrayList<>();
	lines.add(String.format("📦 **Moved %d object%s to the Liftable Object Dump**%s", n, (n == 1) ? "" : "s",
				parts.isEmpty() ? "" : (": " + String.join(", ", parts))));
	if(noroom)
	    lines.add("Stopped: every Liftable Object Dump area is full");
	if(!notliftable.isEmpty()) {
	    List<String> nl = new ArrayList<>();
	    for(String k : notliftable)
		nl.add(pretty(k));
	    lines.add("Couldn't lift: " + String.join(", ", nl));
	}
	ctx.log("%s", String.join("; ", lines));
	Notify.post("liftdump", lines);
    }
}
