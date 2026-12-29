package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * Herd steps shared by the herd bots: the roster, catching a moving animal, memorizing,
 * shearing, milking with the Milking barrel, slaughtering and butchering.
 * One Herd per run holds the kind, the pen and what was gained.
 */
public class Animals {
    /* An animal is chased this long before it is skipped for the run. */
    static final long CHASE = 120000;
    /* The pen's tiles, to keep approach spots inside it; null for no pen. */
    static Area pentiles(BotContext ctx, Herd h) {
	return((h.pen == null) ? null : h.pen.tiles(ctx.lc));
    }

    /* Spots to act on an animal (or a cistern) from are up to this far from the edge of its footprint. */
    static final double EDGE = MCache.tilesz.x;

    /* Half the length and width of the footprint along its facing (box, shape, or half a tile). */
    static double[] half(Gob g) {
	double hx = 0, hy = 0;
	Coord2d[] box = GobBox.creature(GobView.resname(g));
	if(box != null) {
	    for(Coord2d p : box) {
		hx = Math.max(hx, Math.abs(p.x));
		hy = Math.max(hy, Math.abs(p.y));
	    }
	} else {
	    hx = hy = BotContext.radius(g);
	}
	double min = MCache.tilesz.x / 2;
	return(new double[] {(hx > 0) ? hx : min, (hy > 0) ? hy : min});
    }

    /* The point dist beyond the edge of g's footprint, in direction ang from its middle (along its facing). */
    static Coord2d offedge(Gob g, double ang, double dist) {
	return(Reach.offedge(g, half(g), ang, dist));
    }
    /* How close the walk to a spot near an animal has to come. */
    static final double SPOTTOL = MCache.tilesz.x * 0.4;
    /* Shearing stops at this many free squares to store; butchering when no 2x2 space is left. */
    static final int KEEPFREE = 1;
    /* Milkings per barrel trip: an animal holds at most 25 l, a barrel 100 l. */
    static final int PERTRIP = 4;

    /* Results of act(). */
    static final int STARTED = 0, NOOPTION = 1, GONE = 2, TIMEOUT = 3;
    /* Results of watch(). */
    static final int DONE = 0, FULL = 1, IDLE = 2;

    public static class Herd {
	public final String kind;
	public final Areas.Area pen;
	/* Units of each item carried at the start; more of a name than this is gained. */
	final Map<String, Integer> start = new HashMap<>();
	public int memorized, named, logged, milked, shorn, culled, butchered, skipped;
	/* Storage was full: animal products are dropped at the feet for the rest of this run. */
	public boolean dropping;
	/* Problems this run, posted together after the run (kind herdwarn). */
	public final List<String> warns = new ArrayList<>();
	public double poured;
	/* The job's tools for slaughtering, butchering and shearing (tslaughter, tbutcher, tshear). */
	public final Map<String, String> toolset = new HashMap<>();
	public final Tools.Run tools;
	public Herd(BotContext ctx, String kind, Areas.Area pen) {
	    this.kind = kind;
	    this.pen = pen;
	    this.tools = new Tools.Run(ctx);
	    start.putAll(counts(ctx));
	}
    }

    static Map<String, Integer> counts(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, Math.max(1, BotContext.units(w)), Integer::sum);
	}
	return(ret);
    }

    /* Item names the run has gained (more carried than at the start). */
    static Set<String> gained(BotContext ctx, Herd h) {
	Set<String> ret = new TreeSet<>();
	for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
	    if(e.getValue() > h.start.getOrDefault(e.getKey(), 0))
		ret.add(e.getKey());
	}
	return(ret);
    }

    /* Products learned from earlier runs (items a herd job brought), in herdproducts.txt. */
    public static final String PRODUCTS = "herdproducts.txt";

    static Set<String> products() {
	Set<String> ret = new TreeSet<>(GameFacts.list("herd.products"));
	for(String ln : Store.read(PRODUCTS)) {
	    if(!ln.trim().isEmpty())
		ret.add(ln.trim());
	}
	return(ret);
    }

    /*
     * Stores what the run gained, and every animal product carried from earlier runs,
     * where each item goes. What the run gained is remembered as a product.
     */
    /* What storing takes: items gained this run, plus carried animal products (learned ones too). */
    static Set<String> tostore(BotContext ctx, Herd h) {
	Set<String> g = gained(ctx, h);
	g.removeIf(h.tools::mine);
	Set<String> known = products();
	if(!known.containsAll(g)) {
	    Set<String> learned = new TreeSet<>(Store.read(PRODUCTS));
	    learned.addAll(g);
	    Store.write(PRODUCTS, new ArrayList<>(learned));
	    known.addAll(g);
	}
	for(String nm : counts(ctx).keySet()) {
	    if(ItemKind.in(known, nm))
		g.add(nm);
	}
	return(g);
    }

    public static void store(BotContext ctx, Herd h) throws Exception {
	Set<String> g = tostore(ctx, h);
	if(g.isEmpty())
	    return;
	ctx.note("Storing %s", String.join(", ", g));
	try(Timing.Span t = Timing.begin("storing")) {
	    Farming.store(ctx, g);
	}
    }

    /*
     * Room again during a herd job (shearing, butchering), roomy() saying when there is enough:
     * storing first. When storing leaves no room (the Overflow is full), what has nowhere to go is
     * dropped at the feet instead, for the rest of the run, so the herd is still looked after.
     * The next run stores again.
     */
    static void makeroom(BotContext ctx, Herd h, BooleanSupplier roomy) throws Exception {
	if(!h.dropping) {
	    store(ctx, h);
	    if(roomy.getAsBoolean())
		return;
	    startdropping(ctx, h);
	}
	dropproducts(ctx, h);
	ctx.waitfor(roomy, 5000);
	if(!roomy.getAsBoolean())
	    throw(new IllegalStateException("No room in the inventory, even after dropping the animal products"));
    }

    /*
     * The herd's numbers after a run, for the Herds report (History.HERD): the living animals'
     * average score, whole herd, adults, males and females (young in both), and the herd's
     * average of each stat as "name=value" pairs. Returns a line for the run summary.
     */
    public static String record(BotContext ctx, Herd h) {
	List<Herds.Animal> all = new ArrayList<>();
	for(Herds.Animal a : ranked(ctx, h.kind)) {
	    if(!a.dead)
		all.add(a);
	}
	if(all.isEmpty())
	    return("");
	double[] sum = new double[4];
	int[] n = new int[4];
	for(Herds.Animal a : all) {
	    boolean[] in = {true, !a.young, a.male, !a.male};
	    for(int i = 0; i < 4; i++) {
		if(in[i]) {
		    sum[i] += a.score;
		    n[i]++;
		}
	    }
	}
	String[] avg = new String[4];
	for(int i = 0; i < 4; i++)
	    avg[i] = (n[i] == 0) ? "" : History.num(sum[i] / n[i]);
	/* Each stat as name=all,adults,males,females. */
	List<String> st = new ArrayList<>();
	for(Herds.Stat s : Herds.stats(h.kind)) {
	    double[] t = new double[4];
	    for(Herds.Animal a : all) {
		boolean[] in = {true, !a.young, a.male, !a.male};
		for(int i = 0; i < 4; i++)
		    if(in[i]) t[i] += s.f.applyAsDouble(a);
	    }
	    String[] v = new String[4];
	    for(int i = 0; i < 4; i++)
		v[i] = (n[i] == 0) ? "" : History.num(t[i] / n[i]);
	    st.add(s.name + "=" + String.join(",", v));
	}
	History.add(History.HERD, h.kind, h.pen.name, Integer.toString(all.size()), avg[0], avg[1], avg[2], avg[3], String.join(";", st));
	return(String.format("%d living · average score %s (adults %s, males %s, females %s)", all.size(),
			     avg[0], avg[1].isEmpty() ? "-" : avg[1], avg[2].isEmpty() ? "-" : avg[2], avg[3].isEmpty() ? "-" : avg[3]));
    }

    /* The end of a run: storing, and what storing couldn't place is dropped too. */
    public static void endrun(BotContext ctx, Herd h) throws Exception {
	if(!h.dropping)
	    store(ctx, h);
	Set<String> left = tostore(ctx, h);
	left.retainAll(counts(ctx).keySet());
	if(left.isEmpty())
	    return;
	if(!h.dropping) {
	    /* Items that reached the inventory after the trip was planned are not "no room": once more. */
	    store(ctx, h);
	    left = tostore(ctx, h);
	    left.retainAll(counts(ctx).keySet());
	    if(left.isEmpty())
		return;
	}
	if(!h.dropping)
	    startdropping(ctx, h);
	dropproducts(ctx, h);
    }

    private static void startdropping(BotContext ctx, Herd h) {
	h.dropping = true;
	/* What storing left in the inventory: the items that found no room. */
	Set<String> left = tostore(ctx, h);
	left.retainAll(counts(ctx).keySet());
	String what = left.isEmpty() ? "the animal products" : String.join(", ", left);
	String s = String.format("%s: no room in storage for %s, so the animal products are dropped on the ground for the rest of"
				 + " this run; the herd is still being looked after", h.pen.name, what);
	ctx.log("%s", s);
	h.warns.add("⚠ No room in storage for " + what + ": animal products dropped on the ground for the rest of the run");
    }

    /* Drops at the feet what storing would take. */
    private static void dropproducts(BotContext ctx, Herd h) {
	Set<String> drop = tostore(ctx, h);
	try(Timing.Span t = Timing.begin("dropping")) {
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(drop.contains(BotContext.itemname(w))) {
		    ctx.drop(w);
		    ctx.sleep(80);
		}
	    }
	    ctx.sleep(500);
	}
    }

    /* Objects */

    static Gob byid(BotContext ctx, long id) {
	List<Gob> g = ctx.gobs(x -> x.id == id);
	return(g.isEmpty() ? null : g.get(0));
    }

    /* Animals of the kind in the pen (adults and young). */
    static List<Gob> inpen(BotContext ctx, Area tiles, String kind) {
	String dir = GameFacts.s("dir." + kind);
	return(ctx.gobs(BotContext.inarea(tiles).and(g -> {String r = GobView.resname(g); return((r != null) && r.startsWith(dir));})));
    }

    private static String resname(Indir<Resource> r) {
	try {
	    return((r == null) ? "" : r.get().name);
	} catch(Loading l) {
	    return("");
	}
    }

    private static Composite comp(Gob g) {
	Drawable d = g.getattr(Drawable.class);
	return((d instanceof Composite) ? (Composite)d : null);
    }

    /* Has the animal wool on it (a fleece body part)? */
    static boolean fleece(Gob g) {
	Composite c = comp(g);
	if(c == null)
	    return(false);
	String f = GameFacts.s("part.fleece");
	for(Composited.MD md : new ArrayList<>(c.comp.cmod)) {
	    if(resname(md.mod).endsWith(f))
		return(true);
	}
	return(false);
    }

    /* Is the animal dead (its pose)? */
    static boolean dead(Gob g) {
	return(BotContext.dead(g));
    }

    /* The animal in the pen whose roster tag carries id, or null. */
    static Gob byrosterid(BotContext ctx, Area tiles, String kind, Object id) {
	for(Gob g : inpen(ctx, tiles, kind)) {
	    if(id.equals(HerdLabel.tagid(g)))
		return(g);
	}
	return(null);
    }

    /* Roster */

    /* The Cattle Roster, opened if it isn't. */
    static Window roster(BotContext ctx) {
	String cap = GameFacts.s("win.roster");
	Window w = ctx.window(cap);
	if(w == null) {
	    /* Closing the roster only hides it, and asking for it again doesn't bring it back: show it. */
	    synchronized(ctx.ui) {
		for(Window x : ctx.gui.children(Window.class)) {
		    if(cap.equals(x.cap) && (x.parent != null) && !x.visible()) {
			x.show();
			x.raise();
			w = x;
			break;
		    }
		}
	    }
	    if(w != null) {
		ctx.sleep(500);
		return(w);
	    }
	}
	if(w == null) {
	    /* The game sends the whole roster first, which can take several seconds. */
	    ctx.act(GameFacts.s("act.roster"));
	    if(!ctx.waitfor(() -> ctx.window(cap) != null, 8000)) {
		ctx.note("The Cattle Roster hasn't opened yet; asking again");
		ctx.act(GameFacts.s("act.roster"));
		if(!ctx.waitfor(() -> ctx.window(cap) != null, 20000))
		    throw(new IllegalStateException("The Cattle Roster didn't open"));
	    }
	    w = ctx.window(cap);
	    /* Rows arrive after the window: wait until their count stops changing. */
	    int last = -1;
	    for(int i = 0; i < 20; i++) {
		ctx.sleep(500);
		int n;
		synchronized(ctx.ui) {
		    n = w.children(Widget.class).size();
		}
		if((n == last) && (n > 0))
		    break;
		last = n;
	    }
	}
	return(w);
    }

    /* The kind's roster rows by animal id. */
    static Map<Object, Widget> rows(BotContext ctx, String kind) {
	Window w = roster(ctx);
	Map<Object, Widget> ret = new LinkedHashMap<>();
	List<Herds.Animal> read = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(Widget c : w.children(Widget.class)) {
		if(kind.equals(Herds.kindof(c))) {
		    Herds.Animal a = Herds.read(c);
		    if(a != null) {
			ret.put(a.id, c);
			read.add(a);
		    }
		}
	    }
	}
	Lineage.seen(read);
	return(ret);
    }

    /* The kind's animals as the roster has them, scored and given a verdict. */
    static List<Herds.Animal> ranked(BotContext ctx, String kind) {
	List<Herds.Animal> all = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(Widget c : rows(ctx, kind).values()) {
		Herds.Animal a = Herds.read(c);
		if(a != null)
		    all.add(a);
	    }
	}
	Herds.rank(all);
	return(all);
    }

    /* Removes an animal from the roster: its tab gets the rm message with its id. */
    static void unroster(BotContext ctx, String kind, Object id) {
	Widget row = rows(ctx, kind).get(id);
	if(row == null)
	    return;
	String tab = GameFacts.s("roster." + kind + ".tab");
	synchronized(ctx.ui) {
	    for(Widget p = row.parent; p != null; p = p.parent) {
		if(p.getClass().getSimpleName().equals(tab)) {
		    ctx.touch();
		    p.wdgmsg(GameFacts.s("roster.rm"), id);
		    return;
		}
	    }
	}
    }

    /* Acting on animals */

    /* The flower menu's option names, or null if no menu came. */
    static List<String> options(BotContext ctx, long timeout) {
	if(!ctx.waitfor(() -> {FlowerMenu m = ctx.flowermenu(); return((m != null) && (m.opts != null));}, timeout))
	    return(null);
	List<String> ret = new ArrayList<>();
	synchronized(ctx.ui) {
	    FlowerMenu m = ctx.flowermenu();
	    if((m == null) || (m.opts == null))
		return(null);
	    for(FlowerMenu.Petal p : m.opts)
		ret.add(p.name);
	}
	return(ret);
    }

    static void closemenu(BotContext ctx) {
	synchronized(ctx.ui) {
	    FlowerMenu m = ctx.flowermenu();
	    if(m != null)
		m.wdgmsg("cl", -1);
	}
    }

    /* Spots tried this approach are this close to a new one at most before it counts as the same. */
    static final double SPOTSAME = MCache.tilesz.x / 2;

    /*
     * A free spot within EDGE of the footprint's edge that the character fits on, inside the pen
     * (inside, if given), not tried yet this approach; the nearest to the character first. Null if none.
     */
    static Coord2d spot(BotContext ctx, Gob g, List<Coord2d> tried, Area inside) {
	return(Reach.spot(ctx, g, half(g), tried, inside));
    }

    /*
     * Gets the character standing still with a clear path to the animal (ClearPath), at any distance.
     * Otherwise it walks to a free spot within EDGE of its edge (inside the pen, if given) and, once
     * stopped, checks the path again; blocked, another spot. False if gone or the time is up.
     */
    static boolean near(BotContext ctx, long id, long end, List<Coord2d> tried, Area inside) {
	try(Timing.Span t = Timing.begin("walking up to objects")) {
	    Set<Long> self = Collections.singleton(id);
	    while(System.currentTimeMillis() < end) {
		ctx.check();
		Gob g = byid(ctx, id);
		if(g == null)
		    return(false);
		Coord2d me = ctx.mypos();
		/* Stopped, wherever the walk ended: a clear path to it is enough, the game walks the rest. */
		if((me != null) && !ctx.moving() && ctx.clearpath(g))
		    return(true);
		Coord2d s = spot(ctx, g, tried, inside);
		if(s == null) {
		    /* Every spot tried: the animals have moved since, so all may be worth a new try. */
		    tried.clear();
		    ctx.sleep(500);
		    continue;
		}
		tried.add(s);
		/* The path is checked all the way: as soon as it is clear the walk stops and the target is acted on. */
		long left = Math.min(15000, Math.max(1000, end - System.currentTimeMillis()));
		ctx.walker.walk(s, SPOTTOL, self, left, () -> {Gob x = byid(ctx, id); return((x != null) && ctx.clearpath(x));});
		Gob x = byid(ctx, id);
		if((x != null) && ctx.clearpath(x)) {
		    /* A left-click at the feet ends the walk first; blocked after all, the caller tries again. */
		    if(ctx.moving())
			ctx.stopaction();
		    return(true);
		}
		ctx.waitfor(() -> !ctx.moving(), 3000);
	    }
	    return(false);
	}
    }

    /*
     * After a click or menu choice: true once started() holds. False when the character has stood
     * still for 0.5 s, counted from 1 s after the click (the game starts a step up to about a
     * second later), or after wait ms: then the caller tries another spot.
     */
    static boolean began(BotContext ctx, BooleanSupplier started, long wait) {
	long at = System.currentTimeMillis(), still = -1;
	while(System.currentTimeMillis() < at + wait) {
	    ctx.check();
	    if(started.getAsBoolean())
		return(true);
	    long now = System.currentTimeMillis();
	    if(ctx.moving() || (now - at < 1000))
		still = -1;
	    else if(still < 0)
		still = now;
	    else if(now - still >= 500)
		break;
	    ctx.sleep(100);
	}
	return(started.getAsBoolean());
    }

    /* Distance from p to the edge of g's footprint (0 inside it). */
    static double edgedist(Gob g, Coord2d p) {
	double[] h = half(g);
	Coord2d d = p.sub(g.rc);
	double c = Math.cos(-g.a), s = Math.sin(-g.a);
	double lx = (d.x * c) - (d.y * s), ly = (d.x * s) + (d.y * c);
	return(Math.hypot(Math.max(Math.abs(lx) - h[0], 0), Math.max(Math.abs(ly) - h[1], 0)));
    }

    /*
     * Right-clicks an animal and picks opt, until started() holds: first near(), then the click;
     * not started (began), another spot. Up to 2 minutes for one animal (TIMEOUT).
     */
    static int act(BotContext ctx, Herd h, long id, String opt, BooleanSupplier started, long wait) {
	long end = System.currentTimeMillis() + CHASE;
	int missing = 0;
	List<Coord2d> tried = new ArrayList<>();
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    if(!near(ctx, id, end, tried, pentiles(ctx, h)))
		return((byid(ctx, id) == null) ? GONE : TIMEOUT);
	    Gob g = byid(ctx, id);
	    if(g == null)
		return(GONE);
	    ctx.rclick(g);
	    List<String> o = options(ctx, 2500);
	    if(o == null)
		continue;
	    if(!o.contains(opt)) {
		closemenu(ctx);
		/* Once more before giving up: the menu may have come up before the game was ready. */
		if(++missing < 2) {
		    ctx.note("The animal's menu had no \"%s\" (%s); trying again", opt, String.join(", ", o));
		    ctx.sleep(1500);
		    continue;
		}
		ctx.log("The animal at %s offers no \"%s\" (its menu: %s)", g.rc, opt, String.join(", ", o));
		return(NOOPTION);
	    }
	    ctx.choose(opt, 1000);
	    if(began(ctx, started, Math.min(wait, end - System.currentTimeMillis())))
		return(STARTED);
	    ctx.note("\"%s\" on the animal at %s didn't start; another spot", opt, g.rc);
	}
	return(TIMEOUT);
    }

    /*
     * Waits while a timed step runs (shearing, butchering): DONE once done() holds, FULL
     * once full() holds (the step is stopped with a click at the feet), IDLE when nothing
     * has happened for quiet ms (the step ended on its own).
     */
    static int watch(BotContext ctx, BooleanSupplier done, BooleanSupplier full, long max, long quiet) {
	long start = System.currentTimeMillis(), last = start;
	while(System.currentTimeMillis() - start < max) {
	    ctx.check();
	    if(done.getAsBoolean())
		return(DONE);
	    if(full.getAsBoolean()) {
		ctx.stopaction();
		ctx.waitstopped(1000);
		return(done.getAsBoolean() ? DONE : FULL);
	    }
	    if(ctx.busy())
		last = System.currentTimeMillis();
	    else if(System.currentTimeMillis() - last > quiet)
		return(done.getAsBoolean() ? DONE : IDLE);
	    ctx.sleep(200);
	}
	return(IDLE);
    }

    static void skipped(BotContext ctx, Herd h, String what, Gob g) {
	h.skipped++;
	String s = String.format("%s: couldn't get to the animal at %s for 2 minutes; skipped it for this run (%s)",
				 h.pen.name, (g == null) ? "?" : g.rc, what);
	ctx.log("%s", s);
	h.warns.add(String.format("⚠ Couldn't reach an animal for 2 minutes, skipped it (%s)", what));
    }

    /* Memorizing */

    /* Adds every animal of the kind in the pen that isn't in the roster (it has no roster tag). */
    public static void memorize(BotContext ctx, Herd h) {
	try(Timing.Span t = Timing.begin("memorizing animals")) {
	    Area tiles = ctx.arrive(h.pen);
	    Set<Long> tried = new HashSet<>();
	    while(true) {
		ctx.check();
		Gob g = ctx.nearest(inpen(ctx, tiles, h.kind).stream()
				    .filter(x -> !tried.contains(x.id) && (HerdLabel.tagid(x) == null) && !dead(x)).collect(java.util.stream.Collectors.toList()));
		if(g == null)
		    break;
		tried.add(g.id);
		long id = g.id;
		int r = act(ctx, h, id, GameFacts.s("menu.memorize"), () -> {Gob x = byid(ctx, id); return((x != null) && (HerdLabel.tagid(x) != null));}, 8000);
		if(r == STARTED) {
		    h.memorized++;
		    ctx.note("Memorized the animal at %s", g.rc);
		} else if(r == TIMEOUT) {
		    skipped(ctx, h, "memorizing", g);
		} else if(r == NOOPTION) {
		    ctx.log("%s: the animal at %s offers no Memorize", h.pen.name, g.rc);
		}
	    }
	}
    }

    /* Naming and the birth log */

    /* The kind's animals as the roster has them, by id. */
    static Map<Object, Herds.Animal> animals(BotContext ctx, String kind) {
	Map<Object, Herds.Animal> ret = new HashMap<>();
	Collection<Widget> rs = rows(ctx, kind).values();
	synchronized(ctx.ui) {
	    for(Widget c : rs) {
		Herds.Animal a = Herds.read(c);
		if(a != null)
		    ret.put(a.id, a);
	    }
	}
	return(ret);
    }

    /* Visible windows with a name box (Inspect windows). */
    static Set<Window> namewnds(BotContext ctx) {
	Set<Window> ret = new HashSet<>();
	synchronized(ctx.ui) {
	    for(Window w : ctx.gui.children(Window.class)) {
		if(w.visible() && !w.children(TextEntry.class).isEmpty())
		    ret.add(w);
	    }
	}
	return(ret);
    }

    static Window newwnd(BotContext ctx, Set<Window> before) {
	for(Window w : namewnds(ctx)) {
	    if(!before.contains(w))
		return(w);
	}
	return(null);
    }

    /* The father's and mother's names from an Inspect window's "Born to" line, or null if it has none. */
    static String[] bornto(BotContext ctx, Window w) {
	String pre = GameFacts.s("insp.born"), and = GameFacts.s("insp.and");
	for(String t : ctx.texts(w)) {
	    if(t.startsWith(pre)) {
		String r = t.substring(pre.length());
		int i = r.indexOf(and);
		if(i < 0)
		    return(null);
		return(new String[] {r.substring(0, i), r.substring(i + and.length())});
	    }
	}
	return(null);
    }

    /*
     * Gives every animal of the kind in the pen whose name isn't in the name database a new one
     * (Lineage.assign), and also one of two animals sharing a name. Logs each
     * young one not in the birth log yet. Both come from the animal's Inspect window.
     */
    /* Does the animal need a new name: not in the name database, or another living animal has it too? */
    static boolean rename(Herd h, Herds.Animal a, Map<String, Integer> uses) {
	if(!Lineage.known(h.kind, a.name))
	    return(true);
	return((uses.getOrDefault(a.name, 0) > 1) && !a.name.equals(Lineage.nameof(h.kind, a.id)));
    }

    public static void names(BotContext ctx, Herd h) {
	try(Timing.Span t = Timing.begin("naming animals")) {
	    Area tiles = ctx.arrive(h.pen);
	    Set<Long> tried = new HashSet<>();
	    while(true) {
		ctx.check();
		Map<Object, Herds.Animal> ros = animals(ctx, h.kind);
		Map<String, Integer> uses = new HashMap<>();
		for(Herds.Animal x : ros.values()) {
		    if(!x.dead)
			uses.merge(x.name, 1, Integer::sum);
		}
		List<Gob> todo = new ArrayList<>();
		for(Gob g : inpen(ctx, tiles, h.kind)) {
		    Object tid = HerdLabel.tagid(g);
		    Herds.Animal a = (tid == null) ? null : ros.get(tid);
		    if((a == null) || tried.contains(g.id) || a.dead || dead(g))
			continue;
		    if(rename(h, a, uses) || (a.young && !Lineage.logged(h.kind, a.id)))
			todo.add(g);
		}
		Gob g = ctx.nearest(todo);
		if(g == null)
		    break;
		tried.add(g.id);
		Herds.Animal a = ros.get(HerdLabel.tagid(g));
		for(Window w : namewnds(ctx))
		    ctx.closewindow(w);
		Set<Window> before = namewnds(ctx);
		int r = act(ctx, h, g.id, GameFacts.s("menu.inspect"), () -> newwnd(ctx, before) != null, 5000);
		if(r == TIMEOUT) {
		    skipped(ctx, h, "naming", g);
		    continue;
		} else if(r != STARTED) {
		    continue;
		}
		Window w = newwnd(ctx, before);
		ctx.sleep(500);
		if(rename(h, a, uses)) {
		    String want = Lineage.assign(h.kind, a.id);
		    synchronized(ctx.ui) {
			List<TextEntry> te = new ArrayList<>(w.children(TextEntry.class));
			if(!te.isEmpty()) {
			    ctx.touch();
			    te.get(0).settext(want);
			    te.get(0).activate(want);
			}
		    }
		    Object id = a.id;
		    if(ctx.waitfor(() -> {Herds.Animal x = animals(ctx, h.kind).get(id); return((x != null) && want.equals(x.name));}, 4000))
			h.named++;
		    else
			ctx.note("Named the animal at %s \"%s\"; the roster doesn't show it yet", g.rc, want);
		}
		if(a.young && !Lineage.logged(h.kind, a.id)) {
		    String[] p = bornto(ctx, w);
		    String s = Lineage.birth(a, (p == null) ? null : p[0], (p == null) ? null : p[1]);
		    if(Lineage.logged(h.kind, a.id))
			h.logged++;
		    ctx.note("Birth log: %s %s, %s", h.kind, Lineage.nameof(h.kind, a.id), s);
		}
		ctx.closewindow(w);
	    }
	}
    }

    /*
     * Puts on the tool the job setting key names. False when it can't (none on the character or in
     * Tool storage): the step is skipped, with a warning after the run. Back in the pen after.
     */
    static boolean tool(BotContext ctx, Herd h, String key, String step, Areas.Area back) throws Exception {
	String text = h.toolset.getOrDefault(key, "");
	if(text.trim().isEmpty())
	    return(true);
	boolean ok = Tools.wear(ctx, h.tools, text, step, () -> makeroom(ctx, h, () -> true));
	if(!ok)
	    h.warns.add(String.format("⚠ Couldn't put on the %s; %s skipped", text.trim(), step));
	ctx.arrive(back);
	return(ok);
    }

    /* Shearing */

    /* Shears one animal; stores and comes back when the inventory fills. True if it is shorn. */
    static boolean shearone(BotContext ctx, Herd h, long id) throws Exception {
	if(!tool(ctx, h, "tshear", "shearing", h.pen))
	    return(false);
	for(int tries = 0; tries < 6; tries++) {
	    ctx.check();
	    if(ctx.freeslots(ctx.maininv()) < 2) {
		makeroom(ctx, h, () -> ctx.freeslots(ctx.maininv()) >= 2);
		ctx.arrive(h.pen);
	    }
	    Gob g0 = byid(ctx, id);
	    if(g0 == null)
		return(false);
	    if(!fleece(g0))
		return(true);
	    int r = act(ctx, h, id, GameFacts.s("menu.shear"), () -> {Gob x = byid(ctx, id); return((ctx.gui.prog != null) || (x == null) || !fleece(x));}, 8000);
	    if(r == TIMEOUT) {
		skipped(ctx, h, "shearing", g0);
		return(false);
	    }
	    if(r != STARTED)
		return(false);
	    int w = watch(ctx, () -> {Gob x = byid(ctx, id); return((x == null) || !fleece(x));}, () -> ctx.freeslots(ctx.maininv()) <= KEEPFREE, 180000, 6000);
	    if(w == DONE)
		return(true);
	    if(w == FULL)
		makeroom(ctx, h, () -> ctx.freeslots(ctx.maininv()) >= 2);
	}
	return(false);
    }

    /* Shears every animal of the kind in the pen that has wool. */
    public static void shear(BotContext ctx, Herd h) throws Exception {
	try(Timing.Span t = Timing.begin("shearing")) {
	    Set<Long> tried = new HashSet<>();
	    while(true) {
		ctx.check();
		Area tiles = ctx.arrive(h.pen);
		Gob g = ctx.nearest(inpen(ctx, tiles, h.kind).stream()
				    .filter(x -> !tried.contains(x.id) && fleece(x) && !dead(x)).collect(java.util.stream.Collectors.toList()));
		if(g == null)
		    break;
		tried.add(g.id);
		if(shearone(ctx, h, g.id))
		    h.shorn++;
	    }
	}
    }

    /* Milking */

    static class Cis {
	final Areas.Area area;
	final long id;
	boolean full;
	/* Milk went in this run: read again once milking ends. */
	boolean poured;
	Cis(Areas.Area area, long id, boolean full) {this.area = area; this.id = id; this.full = full;}
    }

    /*
     * The cisterns the kind's milk may go to: Milk sources set to that kind first, then
     * those taking any kind. Each is read once; one holding another kind is passed over
     * in a kind area.
     */
    static List<Cis> cisterns(BotContext ctx, String milk) {
	List<Areas.Area> mine = new ArrayList<>(), any = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(Areas.MILK, milk))
		mine.add(a);
	    else if(a.has(Areas.MILK, null) && !kinded(a))
		any.add(a);
	}
	List<Cis> ret = new ArrayList<>();
	for(List<Areas.Area> l : Arrays.asList(mine, any)) {
	    for(Areas.Area a : l) {
		Area tiles = ctx.arrive(a);
		List<Object[]> seen = new ArrayList<>();
		boolean all = true;
		for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Swill.CISTERN)))) {
		    ctx.check();
		    Window w = Swill.openwnd(ctx, c, Swill.CISTERNWND);
		    if(w == null) {
			ctx.log("Milk: the cistern at %s in %s didn't open; passed over", c.rc, a.name);
			all = false;
			continue;
		    }
		    List<String> tx = ctx.texts(w);
		    double lt = Swill.readcistern(tx)[0];
		    ctx.closewait(w);
		    seen.add(new Object[] {c.id, haven.bot.Milk.kind(tx), lt});
		    boolean other = false;
		    for(String k : GameFacts.list("milk.kinds")) {
			for(String s : tx) {
			    if(!k.equals(milk) && s.contains(k))
				other = true;
			}
		    }
		    if(other && (lt > 0.5) && kinded(a)) {
			ctx.log("Milk: the cistern at %s in %s holds another kind of milk; passed over", c.rc, a.name);
			continue;
		    }
		    boolean full = lt >= Swill.CISTERNFULL - 0.5;
		    ctx.note("Milk cistern at %s in %s: %.0f l%s", c.rc, a.name, lt, full ? " (full)" : "");
		    ret.add(new Cis(a, c.id, full));
		}
		/* For the milk stored outside the hubs (refill posts, !milk). */
		if(all)
		    haven.bot.Milk.storedarea(a.name, seen);
		else
		    for(Object[] o : seen)
			haven.bot.Milk.stored(a.name, (Long)o[0], (String)o[1], (Double)o[2], false);
	    }
	}
	return(ret);
    }

    /* Is a Milk source set to one kind? */
    static boolean kinded(Areas.Area a) {
	for(String s : a.specs) {
	    if(s.toLowerCase().startsWith(Areas.MILK + ":"))
		return(true);
	}
	return(false);
    }

    static boolean anyroom(List<Cis> cs) {
	for(Cis c : cs) {
	    if(!c.full)
		return(true);
	}
	return(false);
    }

    /* Pours the carried barrel into cisterns with room until it is empty. False when all are full. */
    static boolean pour(BotContext ctx, Gob barrel, List<Cis> cs) {
	for(Cis c : cs) {
	    if(c.full)
		continue;
	    ctx.check();
	    ctx.arrive(c.area);
	    Gob cg = byid(ctx, c.id);
	    if(cg == null) {
		c.full = true;
		continue;
	    }
	    /*
	     * As for animals, which crowd round a cistern in a pen: a clear path, the click, and another
	     * spot if nothing happened. Full only when nothing happened with the character at it.
	     */
	    String sound = GameFacts.s("sfx.liquid");
	    long end = System.currentTimeMillis() + CHASE;
	    List<Coord2d> tried = new ArrayList<>();
	    boolean reached = false;
	    while(System.currentTimeMillis() < end) {
		if(!near(ctx, c.id, end, tried, null))
		    break;
		cg = byid(ctx, c.id);
		if(cg == null)
		    break;
		long t = System.currentTimeMillis();
		ctx.rclick(cg);
		if(began(ctx, () -> !Barrels.filled(barrel) || Sounds.heard(t, sound), 8000)) {
		    c.poured = true;
		    if(ctx.waitfor(() -> !Barrels.filled(barrel), 8000))
			return(true);
		}
		Coord2d me = ctx.mypos();
		if((me != null) && (edgedist(cg, me) <= MCache.tilesz.x / 2)) {
		    reached = true;
		    break;
		}
		ctx.note("Pouring into the cistern at %s didn't start; another spot", cg.rc);
	    }
	    c.full = true;
	    if(reached)
		ctx.note("The cistern at %s took no more; it is full", cg.rc);
	    else
		ctx.log("Milk: couldn't get to the cistern at %s for 2 minutes; passed over for now", cg.rc);
	}
	return(!Barrels.filled(barrel));
    }

    /*
     * Milks the kind's animals in milk (the roster's lactate flag), each once, with the
     * Milking barrel: up to 4 per trip, then pours into the cisterns. Stops when every
     * cistern is full. The barrel goes back empty to its spot.
     */
    public static void milk(BotContext ctx, Herd h) throws Exception {
	try(Timing.Span t = Timing.begin("milking")) {
	    milk0(ctx, h);
	}
    }

    /* The area with role spec nearest the pen (one Milking barrel can serve several pens). */
    static Areas.Area nearpen(BotContext ctx, Herd h, String spec) {
	Coord2d pc = ctx.lc.resolve(h.pen.center());
	Areas.Area best = null;
	double bd = Double.MAX_VALUE;
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has(spec, null))
		continue;
	    Coord2d c = (pc == null) ? null : ctx.lc.resolve(a.center());
	    double d = (c == null) ? (Double.MAX_VALUE / 2) : c.dist(pc);
	    if((best == null) || (d < bd)) {
		best = a;
		bd = d;
	    }
	}
	return((best == null) ? null : (pc == null) ? ctx.areas.spec(ctx.lc, spec, null) : best);
    }

    private static void milk0(BotContext ctx, Herd h) throws Exception {
	String milk = GameFacts.s("milk." + h.kind);
	Areas.Area ba = nearpen(ctx, h, Areas.MILKBARREL);
	if(ba == null) {
	    ctx.log("Milk: no Milking barrel area (Bots > Areas); no milking");
	    return;
	}
	/* Which animals are in milk. */
	List<Object> want = new ArrayList<>();
	for(Herds.Animal a : ranked(ctx, h.kind)) {
	    if(!a.male && !a.young && !a.dead && a.lactate)
		want.add(a.id);
	}
	if(want.isEmpty()) {
	    ctx.log("Milk: no %s in milk in the roster", h.kind);
	    return;
	}
	List<Cis> cs = cisterns(ctx, milk);
	if(cs.isEmpty()) {
	    ctx.log("Milk: no Milk source area with cisterns for %s (one set to %s, or to any kind); no milking", milk, milk);
	    return;
	}
	if(!anyroom(cs)) {
	    ctx.log("Milk: every cistern for %s is full; no milking", milk);
	    return;
	}
	Area bt = ctx.arrive(ba);
	Gob barrel = ctx.nearest(Barrels.inarea(ctx, bt));
	if(barrel == null) {
	    ctx.log("Milk: no barrel in the Milking barrel area %s; no milking", ba.name);
	    return;
	}
	long bid = barrel.id;
	Coord2d bpos = barrel.rc;
	double bang = barrel.a;
	String bwnd = GameFacts.s("win.barrel");
	if(Barrels.filled(barrel)) {
	    ctx.log("Milk: emptying the Milking barrel first (it holds %s)", Barrels.contents(barrel));
	    if(!Swill.emptywindow(ctx, barrel, bwnd) || !ctx.waitfor(() -> !Barrels.filled(barrel), 10000))
		throw(new IllegalStateException("Couldn't empty the Milking barrel in " + ba.name));
	}
	if(!Swill.lift(ctx, barrel))
	    throw(new IllegalStateException("Couldn't lift the Milking barrel"));
	Set<Object> done = new HashSet<>();
	boolean roomleft = true;
	try {
	    while(roomleft && (done.size() < want.size())) {
		ctx.check();
		int milkings = 0;
		while((milkings < PERTRIP) && (done.size() < want.size())) {
		    ctx.check();
		    Area tiles = ctx.arrive(h.pen);
		    Gob b = byid(ctx, bid);
		    if((b == null) || !BotContext.carried(b))
			throw(new IllegalStateException("The Milking barrel is no longer carried"));
		    /* The nearest animal in milk not milked yet. */
		    Gob g = null;
		    Object gid = null;
		    Coord2d me = ctx.mypos();
		    for(Object id : want) {
			if(done.contains(id))
			    continue;
			Gob x = byrosterid(ctx, tiles, h.kind, id);
			if(x == null)
			    continue;
			if((g == null) || ((me != null) && (x.rc.dist(me) < g.rc.dist(me)))) {
			    g = x;
			    gid = id;
			}
		    }
		    if(g == null) {
			/* The rest aren't in the pen (or not loaded). */
			for(Object id : want)
			    done.add(id);
			break;
		    }
		    done.add(gid);
		    if(milkone(ctx, h, b, g.id)) {
			h.milked++;
			milkings++;
		    }
		}
		Gob b = byid(ctx, bid);
		if((b == null) || !Barrels.filled(b))
		    continue;	/* nothing to pour */
		if(!pour(ctx, b, cs)) {
		    ctx.log("Milk: every cistern for %s is full now; milking stops", milk);
		    roomleft = false;
		}
	    }
	} finally {
	    /* Back to its spot, and emptied so nothing mixes into the next run. */
	    ctx.arrive(ba);
	    Gob b = byid(ctx, bid);
	    if((b != null) && BotContext.carried(b)) {
		if(!Swill.putdown(ctx, b, bpos, bang))
		    ctx.log("Milk: couldn't put the Milking barrel back where it stood");
	    }
	    Gob b2 = byid(ctx, bid);
	    if((b2 != null) && !BotContext.carried(b2) && Barrels.filled(b2)) {
		ctx.log("Milk: emptying what is left in the Milking barrel");
		Swill.emptywindow(ctx, b2, bwnd);
	    }
	}
	reread(ctx, cs);
    }

    /* The cisterns milk was poured into, read again for the milk stored outside the hubs (refill posts, !milk). */
    static void reread(BotContext ctx, List<Cis> cs) {
	for(Cis c : cs) {
	    if(!c.poured)
		continue;
	    ctx.check();
	    try {
		ctx.arrive(c.area);
		Gob cg = byid(ctx, c.id);
		if(cg == null)
		    continue;
		Window w = Swill.openwnd(ctx, cg, Swill.CISTERNWND);
		if(w == null)
		    continue;
		List<String> tx = ctx.texts(w);
		double lt = Swill.readcistern(tx)[0];
		ctx.closewait(w);
		ctx.note("Milk cistern at %s in %s after milking: %.0f l", cg.rc, c.area.name, lt);
		haven.bot.Milk.stored(c.area.name, c.id, haven.bot.Milk.kind(tx), lt, false);
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		ctx.log("Milk: couldn't read the cistern in %s again after milking: %s", c.area.name, e.getMessage());
	    }
	}
    }

    /*
     * One animal milked with the carried barrel: the right-click walks up and milks on
     * touch, and the liquid sound plays. No walk and no sound: dry (or the barrel is full).
     */
    static boolean milkone(BotContext ctx, Herd h, Gob barrel, long id) {
	String sound = GameFacts.s("sfx.liquid");
	long end = System.currentTimeMillis() + CHASE;
	List<Coord2d> tried = new ArrayList<>();
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    if(!near(ctx, id, end, tried, pentiles(ctx, h))) {
		if(byid(ctx, id) == null)
		    return(false);
		break;
	    }
	    Gob g = byid(ctx, id);
	    if(g == null)
		return(false);
	    long t = System.currentTimeMillis();
	    ctx.rclick(g);
	    /* An animal with milk makes the character walk to it (owner); a dry one, or a full barrel, doesn't. */
	    boolean moved = ctx.waitfor(() -> ctx.moving() || Sounds.heard(t, sound), 4000);
	    if(Sounds.heard(t, sound))
		return(true);
	    if(!moved)
		return(false);
	    ctx.waitidle(8000);
	    if(ctx.waitfor(() -> Sounds.heard(t, sound), 3000))
		return(true);
	    /* Walked but no milk: it moved off before the touch; again. */
	    ctx.sleep(500);
	}
	skipped(ctx, h, "milking", byid(ctx, id));
	return(false);
    }

    /* Culling and butchering */

    /* A free spot in the Butcher area to put a carcass down. */
    static Coord2d butcherspot(BotContext ctx, Area tiles) {
	List<Gob> there = ctx.gobs(BotContext.inarea(tiles));
	Coord2d best = null;
	double bestd = -1;
	for(int y = tiles.ul.y; y < tiles.br.y; y++) {
	    for(int x = tiles.ul.x; x < tiles.br.x; x++) {
		if(!tiles.contains(Coord.of(x, y)))
		    continue;
		Coord2d c = BotContext.tilecenter(Coord.of(x, y));
		double d = Double.MAX_VALUE;
		for(Gob g : there)
		    d = Math.min(d, g.rc.dist(c));
		if(d > bestd) {
		    bestd = d;
		    best = c;
		}
	    }
	}
	return(best);
    }

    /*
     * Butchers a carcass: each step the menu offers, in order. Room is checked first
     * (Skin a 1x2 space, Collect bones 3 squares, the others 2); at 1 free square a step
     * is stopped, the products stored, and the same step chosen again, carrying on.
     * A step is done when the carcass changes. True when it is gone.
     */
    static boolean butcher(BotContext ctx, Herd h, long id, Areas.Area at) throws Exception {
	List<String> order = GameFacts.list("menu.butcher");
	String bones = order.get(order.size() - 1);
	int fails = 0;
	/*
	 * Reaching the carcass, as for animals: up to 2 minutes, then it is left for the next run.
	 * 0 starts the 2 minutes again, after a step that ran or a trip to storage.
	 */
	long reachend = 0;
	List<Coord2d> tried = new ArrayList<>();
	if(!tool(ctx, h, "tbutcher", "butchering", at))
	    return(false);
	try(Timing.Span t = Timing.begin("butchering")) {
	    for(int round = 0; round < 40; round++) {
		ctx.check();
		Area tiles = ctx.arrive(at);
		if(byid(ctx, id) == null)
		    return(true);
		if(reachend == 0) {
		    reachend = System.currentTimeMillis() + CHASE;
		    tried.clear();
		}
		/* Spots stay inside a pen; a Butcher area may be drawn small round its spot. */
		if(!near(ctx, id, reachend, tried, at.has(Areas.BUTCHER, null) ? null : tiles)) {
		    if(byid(ctx, id) == null)
			return(true);
		    Gob c = byid(ctx, id);
		    ctx.log("%s: couldn't get to the carcass at %s for 2 minutes; left for the next run", at.name, c.rc);
		    h.warns.add("⚠ Couldn't reach a carcass" + ((at != h.pen) ? (" in " + at.name) : "") + " for 2 minutes; left for the next run");
		    return(false);
		}
		Gob c = byid(ctx, id);
		if(c == null)
		    return(true);
		String before = BotContext.looks(c);
		ctx.rclick(c);
		List<String> o = options(ctx, 3000);
		if(o == null) {
		    if(++fails >= 3)
			break;
		    continue;
		}
		String step = null;
		for(String s : order) {
		    if(o.contains(s)) {
			step = s;
			break;
		    }
		}
		if(step == null) {
		    closemenu(ctx);
		    ctx.log("%s: the carcass at %s offers no butchering step (%s)", h.pen.name, c.rc, String.join(", ", o));
		    return(false);
		}
		if(!room(ctx)) {
		    closemenu(ctx);
		    makeroom(ctx, h, () -> room(ctx));
		    reachend = 0;
		    continue;
		}
		if(step.equals(bones)) {
		    /* The carcass goes before the bones arrive: wait for them too, so storing sees them. */
		    int had = total(ctx);
		    ctx.choose(step, 1000);
		    if(ctx.waitfor(() -> byid(ctx, id) == null, 8000))
			ctx.waitfor(() -> total(ctx) > had, 5000);
		    continue;
		}
		ctx.choose(step, 1000);
		/* Clean leaves the carcass looking the same: progress is then what came. */
		int units = total(ctx);
		if(!began(ctx, () -> (ctx.gui.prog != null) || (total(ctx) > units), 8000)) {
		    /* Not started, as with an animal: something stands in the way; another spot. */
		    ctx.note("\"%s\" on the carcass at %s didn't start; another spot", step, c.rc);
		    continue;
		}
		int w = watch(ctx, () -> {Gob x = byid(ctx, id); return((x == null) || !BotContext.looks(x).equals(before));}, () -> !room(ctx), 300000, 1500);
		reachend = 0;
		if(w == FULL) {
		    makeroom(ctx, h, () -> room(ctx));
		} else if((w == IDLE) && (total(ctx) > units)) {
		    fails = 0;
		} else if(w == IDLE) {
		    if(++fails >= 2) {
			ctx.log("%s: \"%s\" on the carcass at %s gave nothing twice; left it", h.pen.name, step, c.rc);
			h.warns.add(String.format("⚠ A carcass couldn't be butchered (%s gave nothing); it was left", step));
			return(false);
		    }
		} else {
		    fails = 0;
		}
	    }
	}
	return(byid(ctx, id) == null);
    }

    /* Every unit carried, to see whether a step brought anything. */
    static int total(BotContext ctx) {
	int n = 0;
	for(int v : counts(ctx).values())
	    n += v;
	return(n);
    }

    /* Room for any butchering step: a free 2x2 space (the biggest hides). */
    static boolean room(BotContext ctx) {
	int n = (int)GameFacts.i("num.hidesize");
	return(ctx.fitcount(ctx.maininv(), Coord.of(n, n)) >= 1);
    }

    /* Carries a carcass to the nearest Butcher area and puts it down there. Its id stays. */
    static Areas.Area tobutcher(BotContext ctx, Herd h, long id) {
	Areas.Area ba = ctx.areas.spec(ctx.lc, Areas.BUTCHER, null);
	if(ba == null) {
	    ctx.log("Cull: no Butcher area (Bots > Areas); butchering where it fell");
	    return(h.pen);
	}
	Gob c = byid(ctx, id);
	if((c == null) || !Swill.lift(ctx, c)) {
	    ctx.log("Cull: couldn't lift the carcass; butchering where it fell");
	    return(h.pen);
	}
	Area bt = ctx.arrive(ba);
	Coord2d spot = butcherspot(ctx, bt);
	Gob c2 = byid(ctx, id);
	if((spot == null) || (c2 == null) || !Swill.putdown(ctx, c2, spot, 0))
	    throw(new IllegalStateException("Couldn't put the carcass down in the Butcher area " + ba.name));
	return(ba);
    }

    /* Butchers a dead animal (carried to the Butcher area if set) and takes it off the roster. */
    static void finish(BotContext ctx, Herd h, long gid, Object rid) throws Exception {
	Areas.Area at = Herds.yes(h.kind, "atbutcher") ? tobutcher(ctx, h, gid) : h.pen;
	if(butcher(ctx, h, gid, at)) {
	    h.butchered++;
	    unroster(ctx, h.kind, rid);
	}
    }

    /*
     * Slaughters every animal the herd ranking marks CULL (shorn first, as skinning loses
     * the wool), butchers it, and takes it off the roster. Animals already dead in the pen
     * are butchered too.
     */
    public static void cull(BotContext ctx, Herd h) throws Exception {
	List<Herds.Animal> all = ranked(ctx, h.kind);
	List<Object> cull = new ArrayList<>(), dead = new ArrayList<>();
	for(Herds.Animal a : all) {
	    if(a.dead)
		dead.add(a.id);
	    else if(a.verdict == Herds.Verdict.CULL)
		cull.add(a.id);
	}
	for(Object rid : dead) {
	    ctx.check();
	    Area tiles = ctx.arrive(h.pen);
	    Gob g = byrosterid(ctx, tiles, h.kind, rid);
	    if(g != null)
		finish(ctx, h, g.id, rid);
	}
	if(cull.isEmpty()) {
	    ctx.log("Cull: no %s to cull", h.kind);
	    return;
	}
	ctx.log("Cull: %d %s to cull", cull.size(), h.kind);
	for(Object rid : cull) {
	    ctx.check();
	    Area tiles = ctx.arrive(h.pen);
	    Gob g = byrosterid(ctx, tiles, h.kind, rid);
	    if(g == null) {
		ctx.log("Cull: an animal to cull isn't in %s; passed over", h.pen.name);
		continue;
	    }
	    long gid = g.id;
	    if(fleece(g) && shearone(ctx, h, gid))
		h.shorn++;
	    /* No shears to be had: slaughtering now would lose the wool. */
	    if(fleece(g) && h.tools.failed(h.toolset.get("tshear"))) {
		ctx.log("Cull: the animal at %s still has its wool and no shearing tool; passed over", g.rc);
		continue;
	    }
	    if(!tool(ctx, h, "tslaughter", "slaughtering", h.pen))
		break;
	    int r;
	    try(Timing.Span t = Timing.begin("slaughtering")) {
		r = act(ctx, h, gid, GameFacts.s("menu.slaughter"), () -> {Gob x = byid(ctx, gid); return((ctx.gui.prog != null) || (x == null) || dead(x));}, 8000);
		if(r == STARTED)
		    ctx.waitfor(() -> {Gob x = byid(ctx, gid); return((x == null) || dead(x));}, 60000);
	    }
	    Gob x = byid(ctx, gid);
	    if(r == TIMEOUT) {
		skipped(ctx, h, "culling", g);
		continue;
	    }
	    if((x == null) || !dead(x)) {
		ctx.log("Cull: the animal at %s didn't die (%s); passed over", g.rc, (r == NOOPTION) ? "no Slaughter in its menu" : "no change");
		continue;
	    }
	    h.culled++;
	    finish(ctx, h, gid, rid);
	}
    }
}
