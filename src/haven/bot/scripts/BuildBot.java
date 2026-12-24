package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * build count=N stops=AREA;AREA patrol=NETWORK
 * Builds building signs: the ones found before, then those seen at every waypoint of the patrolled
 * network, and those seen on arriving at each area named. Materials come from storage as chosen in the construction groups (BuildGroups),
 * each item in its share, fetched one bag at a time. File buildsigns.txt, one sign a
 * line: LOC<TAB>ITEM=N,ITEM=N (what this bot has put in so far).
 */
public class BuildBot extends Bot {
    /* The order item for building orders. */
    public static final String ORDER = "buildings";
    static final String SIGNS = "buildsigns.txt";
    /* Build presses per sign before giving up on it (a bag a press). */
    static final int MAXROUNDS = 40;

    /* WRONG: not the kind of sign asked for (buildsign). */
    enum Result {DONE, SKIPPED, SHORT, FAILED, WRONG}

    private final LinkedHashMap<String, Map<String, Integer>> signs = new LinkedHashMap<>();

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	int want;
	try {
	    want = Integer.parseInt(arg(args, "count", "0").trim());
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("count= must be a number of buildings (0: every sign found)"));
	}
	List<Areas.Area> stops = new ArrayList<>();
	for(String n : arg(args, "stops", "").split(";")) {
	    if(n.trim().isEmpty())
		continue;
	    Areas.Area a = ctx.areas.byname(n.trim());
	    if(a == null)
		throw(new IllegalArgumentException("No area named \"" + n.trim() + "\" (stops=)"));
	    stops.add(a);
	}
	if(!AutoRun.order.isEmpty()) {
	    String mc = Milk.ordercheck(ctx);
	    if(mc != null) {
		AutoRun.setmade(0);
		throw(new IllegalStateException(mc));
	    }
	}
	readsigns();
	ctx.log("Build: %d sign(s) known, %d area(s) to visit", signs.size(), stops.size());
	int done = 0;
	Set<String> tried = new HashSet<>();
	/* Signs found before: straight to them. */
	for(String l : new ArrayList<>(signs.keySet())) {
	    if((want > 0) && (done >= want))
		break;
	    ctx.check();
	    tried.add(l);
	    Locator.Loc at = Locator.Loc.decode(l);
	    if(!gotosite(ctx, at, null, -1)) {
		ctx.log("Build: the sign at %s can't be walked up to; left for another run", l);
		continue;
	    }
	    Gob g = signat(ctx, at);
	    if(g == null) {
		ctx.log("Build: no sign at %s any more; forgotten", l);
		signs.remove(l);
		savesigns();
		continue;
	    }
	    if(work(ctx, g, l) == Result.DONE)
		AutoRun.setmade(++done);
	}
	/* The patrol: every waypoint of the network, the signs seen at each. */
	String pnet = arg(args, "patrol", "").trim();
	if(!pnet.isEmpty()) {
	    if(!ctx.graph.networks().contains(pnet))
		throw(new IllegalArgumentException("No route network called " + pnet + " (patrol=)"));
	    final int want0 = want;
	    int[] d = {done};
	    Networks.patrol(ctx, pnet, n -> {
		    if((want0 > 0) && (d[0] >= want0))
			return;
		    d[0] += buildvisible(ctx, tried, want0, d[0]);
		});
	    done = d[0];
	}
	/* The areas: signs seen on arriving at each. */
	for(Areas.Area a : stops) {
	    if((want > 0) && (done >= want))
		break;
	    ctx.check();
	    try {
		ctx.arrive(a);
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		ctx.log("Build: can't reach %s: %s", a.name, e.getMessage());
		continue;
	    }
	    for(Gob g : visible(ctx)) {
		if((want > 0) && (done >= want))
		    break;
		String l = ctx.lc.loc(g.rc).encode();
		if(known(ctx, g) != null)
		    l = known(ctx, g);
		if(!tried.add(l))
		    continue;
		if(!signs.containsKey(l)) {
		    ctx.log("Build: found a building sign at %s", l);
		    signs.put(l, new LinkedHashMap<>());
		    savesigns();
		}
		if(work(ctx, g, l) == Result.DONE)
		    AutoRun.setmade(++done);
	    }
	}
	AutoRun.setmade(done);
	ctx.log("Build: %d building(s) finished this run", done);
    }

    /* Builds the signs in view not tried yet this run; returns how many it finished. */
    private int buildvisible(BotContext ctx, Set<String> tried, int want, int done) {
	int n = 0;
	for(Gob g : visible(ctx)) {
	    if((want > 0) && (done + n >= want))
		break;
	    String l = ctx.lc.loc(g.rc).encode();
	    if(known(ctx, g) != null)
		l = known(ctx, g);
	    if(!tried.add(l))
		continue;
	    if(!signs.containsKey(l)) {
		ctx.log("Build: found a building sign at %s", l);
		signs.put(l, new LinkedHashMap<>());
		savesigns();
	    }
	    if(work(ctx, g, l) == Result.DONE) {
		n++;
		AutoRun.setmade(done + n);
	    }
	}
	return(n);
    }

    /* Building signs in view, nearest first. */
    private static List<Gob> visible(BotContext ctx) {
	String sign = GameFacts.s("obj.consobj");
	List<Gob> l = ctx.gobs(g -> sign.equals(BotContext.resname(g)));
	Coord2d me = ctx.mypos();
	l.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	return(l);
    }

    /* The remembered sign standing at g (within a tile), or null. */
    private String known(BotContext ctx, Gob g) {
	for(String l : signs.keySet()) {
	    try {
		Coord2d c = ctx.lc.resolve(Locator.Loc.decode(l));
		if((c != null) && (c.dist(g.rc) < MCache.tilesz.x))
		    return(l);
	    } catch(RuntimeException e) {
	    }
	}
	return(null);
    }

    /* Travels to a remembered sign and stands beside its site (box: its footprint, null to read it there;
     * by: the waypoint to come by, or -1); false when it can't be walked up to. */
    private static boolean gotosite(BotContext ctx, Locator.Loc at, double[] box, int by) {
	try(Timing.Span t = Timing.begin("travelling")) {
	    return(Sites.go(ctx, at, box, by));
	}
    }

    /* The sign standing at a remembered place, or null if it is gone. */
    private static Gob signat(BotContext ctx, Locator.Loc at) {
	Coord2d c = ctx.lc.resolve(at);
	if(c == null)
	    return(null);
	for(Gob g : visible(ctx)) {
	    if(g.rc.dist(c) < MCache.tilesz.x)
		return(g);
	}
	return(null);
    }

    /* Only a sign whose window has this title is built (another bot's step), or null for any. */
    private String only = null;

    /*
     * Builds the one sign g for another bot (the cellar door): materials fetched as for any sign.
     * only: the sign's window title it must have, else it is left (SKIPPED) untouched.
     */
    static Result buildsign(BotContext ctx, Gob g, String only) {
	return(buildsign(ctx, g, only, null));
    }

    /*
     * For a sign the storage can't be travelled to from (inside a house): out takes the character to
     * where the route network starts, called only when the materials carried don't cover the sign;
     * back returns it to the sign and gives the sign as it stands then (null: not found).
     */
    public interface Trip {
	void out(BotContext ctx);
	Gob back(BotContext ctx);
    }

    private Trip trip = null;

    /*
     * Places the sign again where it stood (a sign with no materials in it is gone
     * once the character leaves it, so after the first fetch it has to be put down anew).
     */
    private java.util.function.Supplier<Gob> replace = null;

    /* The same, fetching by way of trip. */
    static Result buildsign(BotContext ctx, Gob g, String only, Trip trip) {
	return(buildsign(ctx, g, only, trip, null));
    }

    /*
     * Which quality of material a building gets (a house doesn't need good
     * material, an oven needs the best). order: -1 the lowest first, 1 the highest first, 0 the nearest
     * storage as before. min, max: only material in this range (NaN: no limit that way).
     * In containers the items' own quality is read. A stockpile hands out its top item unseen, so there
     * the Storage area's own quality range for the material is trusted: Lowest visits the areas
     * with the lowest range first and moves up only when they run out; areas with no range come after
     * the ranged ones on that side and before those on the other.
     */
    public static class Quality {
	public final int order;
	public final double min, max;
	public Quality(int order, double min, double max) {this.order = order; this.min = min; this.max = max;}
	public static final Quality ANY = new Quality(0, Double.NaN, Double.NaN);

	/* From a job's settings: "lowest", "highest" or anything else for any; empty numbers for no limit. */
	public static Quality of(String order, String min, String max) {
	    String o = (order == null) ? "" : order.trim().toLowerCase();
	    return(new Quality(o.startsWith("l") ? -1 : o.startsWith("h") ? 1 : 0, num(min), num(max)));
	}

	private static double num(String s) {
	    try {
		return(((s == null) || s.trim().isEmpty()) ? Double.NaN : Double.parseDouble(s.trim()));
	    } catch(NumberFormatException e) {
		return(Double.NaN);
	    }
	}

	public boolean any() {return((order == 0) && Double.isNaN(min) && Double.isNaN(max));}

	/* Is an item of quality q allowed (unknown quality is)? */
	public boolean takes(double q) {
	    return((q < 0) || ((Double.isNaN(min) || (q >= min)) && (Double.isNaN(max) || (q <= max))));
	}

	/* Does a storage range lo..hi (NaN: open) hold anything allowed? */
	public boolean overlaps(double lo, double hi) {
	    return((Double.isNaN(max) || Double.isNaN(lo) || (lo <= max)) && (Double.isNaN(min) || Double.isNaN(hi) || (hi >= min)));
	}

	public String text() {
	    String r = Double.isNaN(min) ? (Double.isNaN(max) ? "" : ("up to q" + (long)max)) : (Double.isNaN(max) ? ("q" + (long)min + " and up") : ("q" + (long)min + "-q" + (long)max));
	    String o = (order < 0) ? "lowest quality first" : (order > 0) ? "highest quality first" : "";
	    return((o + ((!o.isEmpty() && !r.isEmpty()) ? ", " : "") + r).trim());
	}
    }

    /* Everything another bot can ask of buildsign. */
    public static class Opts {
	/* The sign's window title it must have (null: any). */
	public String only = null;
	public Trip trip = null;
	public java.util.function.Supplier<Gob> replace = null;
	/* The building's footprint from its middle, as it stands (Construction.box); null: read off the sign. */
	public double[] site = null;
	public Quality quality = Quality.ANY;
	/*
	 * How many buildings like this one are to be built in all: this sign's
	 * materials times that many are counted in storage before the first fetch, and what is missing
	 * of boards, blocks and stone is ordered. 0: no count.
	 */
	public int total = 0;
	/*
	 * Signs already started elsewhere: what they still need, all together (left), and how many
	 * buildings have no sign with anything in yet (fresh). With left set, storage is counted for
	 * left plus a whole building's materials times fresh, instead of this sign's times total.
	 */
	public Map<String, Integer> left = null;
	public int fresh = 0;
	/*
	 * How many signs like this one are still to be built, this one with them: a trip for materials
	 * brings this one's and as many whole others' as the bag holds, so the next signs need no trip.
	 */
	public int carry = 1;
	/* What is being built, for the count's notice ("12 log cabins"). */
	public String what = "";
	/*
	 * Materials storage is out of, kept from sign to sign by the caller: they aren't looked for
	 * again at the next sign, which is still started with the materials there are.
	 */
	public Set<String> isshort = new LinkedHashSet<>();
	/* Set by buildsign: how many items went into the sign. */
	public int putin = 0;
    }

    private Quality quality = Quality.ANY;
    /* Materials storage ran out of while this sign was worked on. */
    private Set<String> isshort = new LinkedHashSet<>();
    /* Items put into the sign by this call. */
    private int putcount = 0;
    private int total = 0;
    private Map<String, Integer> left = null;
    private int fresh = 0;
    private int carry = 1;
    private String what = "";
    private double[] site = null;

    static Result buildsign(BotContext ctx, Gob g, Opts o) {
	BuildBot b = new BuildBot();
	b.quality = (o.quality == null) ? Quality.ANY : o.quality;
	b.total = o.total;
	b.left = o.left;
	b.fresh = o.fresh;
	b.carry = Math.max(1, o.carry);
	b.what = o.what;
	b.site = o.site;
	if(o.isshort != null)
	    b.isshort = o.isshort;
	Result r = b.buildone(ctx, g, o.only, o.trip, o.replace);
	o.putin = b.putcount;
	return(r);
    }

    /* The same; replace puts the sign down again when it is gone on the way back (null: it is given up). */
    static Result buildsign(BotContext ctx, Gob g, String only, Trip trip, java.util.function.Supplier<Gob> replace) {
	return(new BuildBot().buildone(ctx, g, only, trip, replace));
    }

    private Result buildone(BotContext ctx, Gob g, String only, Trip trip, java.util.function.Supplier<Gob> replace) {
	BuildBot b = this;
	b.only = only;
	b.trip = trip;
	b.replace = replace;
	b.readsigns();
	String l = b.known(ctx, g);
	if(l == null)
	    l = ctx.lc.loc(g.rc).encode();
	boolean was = b.signs.containsKey(l);
	Result r = b.work(ctx, g, l);
	/* A sign of another kind, new to the Build bot, is not remembered for it. */
	if((r == Result.WRONG) && !was) {
	    b.signs.remove(l);
	    b.savesigns();
	}
	return(r);
    }

    /* Puts materials in one sign until it is done, skipped or out of materials. */
    private Result work(BotContext ctx, Gob g, String l) {
	Map<String, Integer> putin = signs.computeIfAbsent(l, k -> new LinkedHashMap<>());
	String bname = "building";
	for(int round = 0; round < MAXROUNDS; round++) {
	    ctx.check();
	    Window w = open(ctx, g);
	    if(w == null) {
		if(gone(ctx, g))
		    return(finished(ctx, l, bname));
		ctx.log("Build: the sign at %s didn't open", l);
		return(Result.FAILED);
	    }
	    bname = w.cap;
	    if((only != null) && !only.equals(bname)) {
		ctx.closewindow(w);
		return(Result.WRONG);
	    }
	    List<String[]> sl = slotsof(ctx, w);
	    if(sl == null) {
		ctx.closewindow(w);
		return(Result.FAILED);
	    }
	    /* Every material with something still to go needs its items chosen. */
	    List<String> missing = new ArrayList<>();
	    boolean full = true;
	    for(String[] s : sl) {
		BuildGroups.learn(s[0], s[1]);
		if(Integer.parseInt(s[2]) >= Integer.parseInt(s[3]))
		    continue;
		full = false;
		BuildGroups.Group grp = BuildGroups.get(s[0]);
		if((grp == null) || !grp.ready())
		    missing.add(s[1]);
	    }
	    if(full) {
		/* Every material is in: Build finishes it. */
		press(ctx, w);
		if(gone(ctx, g))
		    return(finished(ctx, l, bname));
		ctx.log("Build: every material is in the %s at %s, but the sign is still there", bname, l);
		Notify.info("Build: every material is in the %s, but its sign is still there. Look at it in game.", bname);
		return(Result.FAILED);
	    }
	    if(!missing.isEmpty()) {
		ctx.closewindow(w);
		ctx.log("Build: %s skipped, nothing chosen for %s", bname, String.join(", ", missing));
		Notify.info("Build: the %s sign was skipped. Choose items for %s in the Scheduler's Orders tab, Construction groups.", bname, String.join(", ", missing));
		return(Result.SKIPPED);
	    }
	    LinkedHashMap<String, Integer> plan = plan(sl, putin);
	    if(plan.isEmpty()) {
		ctx.closewindow(w);
		return(Result.FAILED);
	    }
	    /* By a trip: only when what is carried doesn't cover the sign; nothing is put away from inside. */
	    boolean away = false;
	    if(trip != null) {
		Map<String, Integer> have = carried(ctx, plan.keySet());
		for(Map.Entry<String, Integer> e : plan.entrySet()) {
		    if(have.getOrDefault(e.getKey(), 0) < e.getValue())
			away = true;
		}
	    }
	    /* Built straight from what is carried: the window stays open, since closing an empty sign's window takes the sign away. */
	    boolean keep = (trip != null) && !away;
	    if(!keep)
		ctx.closewindow(w);
	    /* The way back ends at the waypoint on this side of any wall round the site. */
	    int by = (trip == null) ? Sites.waypoint(ctx) : -1;
	    if(away)
		trip.out(ctx);
	    List<String> out = new ArrayList<>();
	    if((trip == null) || away) {
		/* Traveller's sacks in both hands: more room for each trip. */
		Tools.sacks(ctx);
		/* For the signs still to come too: what the bag doesn't hold is fetched on a later trip. */
		Map<String, Integer> bring = new LinkedHashMap<>(plan);
		if(carry > 1) {
		    for(Map.Entry<String, Integer> e : full(sl).entrySet())
			bring.merge(e.getKey(), e.getValue() * (carry - 1), Integer::sum);
		}
		putaway(ctx, bring);
		if(total > 0) {
		    /* Once, at storage anyway: is there enough for every building planned? */
		    Map<String, Integer> want = new LinkedHashMap<>();
		    if(left != null) {
			for(Map.Entry<String, Integer> e : full(sl).entrySet())
			    want.merge(e.getKey(), e.getValue() * fresh, Integer::sum);
			for(Map.Entry<String, Integer> e : left.entrySet())
			    want.merge(e.getKey(), e.getValue(), Integer::sum);
		    } else {
			for(Map.Entry<String, Integer> e : plan.entrySet())
			    want.put(e.getKey(), e.getValue() * total);
		    }
		    stockcheck(ctx, want, total, what.isEmpty() ? bname : what, quality);
		    total = 0;
		}
		out = fetch(ctx, bring, quality, isshort);
	    }
	    Map<String, Integer> before = carried(ctx, plan.keySet());
	    if(total(before) == 0) {
		if(out.isEmpty()) {
		    ctx.log("Build: no room in the bag for the %s's materials", bname);
		    Notify.info("Build: the %s is not finished. The bag has no room for its materials; make room in it.", bname);
		} else {
		    isshort.addAll(out);
		    short_(ctx, bname, new ArrayList<>(isshort));
		}
		return(Result.SHORT);
	    }
	    /* Back at the sign: build from the inventory only. */
	    Gob back;
	    if(trip == null) {
		Locator.Loc at = Locator.Loc.decode(l);
		if(!gotosite(ctx, at, site, by)) {
		    ctx.log("Build: the %s sign can't be walked up to on the way back with its materials", bname);
		    return(Result.FAILED);
		}
		back = signat(ctx, at);
	    } else {
		back = away ? trip.back(ctx) : g;
	    }
	    if((back == null) && (replace != null)) {
		ctx.log("Build: the %s sign is gone (an empty sign doesn't stay); placing it again", bname);
		back = replace.get();
	    }
	    if(back == null)
		return(Result.FAILED);
	    g = back;
	    closeothers(ctx);
	    if(!keep || (w.parent == null))
		w = open(ctx, g);
	    if(w == null)
		return(Result.FAILED);
	    press(ctx, w);
	    /* Building stopped with materials still carried (a drink steps aside): again, while items go in. */
	    for(int again = 0; again < 30; again++) {
		int left = total(carried(ctx, plan.keySet()));
		if((left == 0) || gone(ctx, g))
		    break;
		ctx.log("Build: building stopped with %d item(s) still carried; building again", left);
		ctx.closewindow(w);
		w = open(ctx, g);
		if(w == null)
		    break;
		press(ctx, w);
		if(total(carried(ctx, plan.keySet())) >= left)
		    break;
	    }
	    Map<String, Integer> after = carried(ctx, plan.keySet());
	    for(String k : before.keySet())
		putin.merge(k, before.get(k) - after.getOrDefault(k, 0), Integer::sum);
	    savesigns();
	    putcount += Math.max(0, total(before) - total(after));
	    ctx.log("Build: put %d item(s) into the %s", total(before) - total(after), bname);
	    if(gone(ctx, g))
		return(finished(ctx, l, bname));
	    if(w == null)
		return(Result.FAILED);
	    /*
	     * Storage is out of a material: the others are still fetched and put in,
	     * round after round, as long as a round puts something in; the short one isn't looked for again.
	     */
	    isshort.addAll(out);
	    if(!out.isEmpty() && (total(before) - total(after) <= 0)) {
		ctx.closewindow(w);
		short_(ctx, bname, new ArrayList<>(isshort));
		return(Result.SHORT);
	    }
	    ctx.closewindow(w);
	}
	ctx.log("Build: gave up on the %s after %d rounds", bname, MAXROUNDS);
	return(Result.FAILED);
    }

    /*
     * What to bring for the sign, item -> count, in the sign's order of materials: each
     * material's split by share of its whole amount, less what was put in before.
     */
    static LinkedHashMap<String, Integer> plan(List<String[]> sl, Map<String, Integer> putin) {
	LinkedHashMap<String, Integer> ret = new LinkedHashMap<>();
	for(String[] s : sl) {
	    int have = Integer.parseInt(s[2]), cap = Integer.parseInt(s[3]);
	    if(have >= cap)
		continue;
	    BuildGroups.Group grp = BuildGroups.get(s[0]);
	    if(grp == null)
		continue;
	    int left = cap - have;
	    for(Map.Entry<String, Integer> e : BuildGroups.split(grp, cap).entrySet()) {
		int n = Math.min(left, Math.max(0, e.getValue() - putin.getOrDefault(e.getKey(), 0)));
		if(n > 0) {
		    ret.merge(e.getKey(), n, Integer::sum);
		    left -= n;
		}
	    }
	}
	return(ret);
    }

    /* A whole building's materials, as if nothing were in the sign yet. */
    static LinkedHashMap<String, Integer> full(List<String[]> sl) {
	List<String[]> z = new ArrayList<>();
	for(String[] s : sl) {
	    String[] c = s.clone();
	    c[2] = "0";
	    z.add(c);
	}
	return(plan(z, Collections.emptyMap()));
    }

    /*
     * What a sign still needs, opened and read (only: the window title it must have). Null when it
     * doesn't open or is another kind of sign.
     */
    static LinkedHashMap<String, Integer> left(BotContext ctx, Gob g, String only) {
	BuildBot b = new BuildBot();
	b.readsigns();
	String l = b.known(ctx, g);
	Window w = open(ctx, g);
	if(w == null)
	    return(null);
	try {
	    if((only != null) && !only.equals(w.cap))
		return(null);
	    List<String[]> sl = slotsof(ctx, w);
	    if(sl == null)
		return(null);
	    for(String[] s : sl)
		BuildGroups.learn(s[0], s[1]);
	    return(plan(sl, (l != null) ? b.signs.getOrDefault(l, Collections.emptyMap()) : Collections.emptyMap()));
	} finally {
	    ctx.closewindow(w);
	}
    }

    /* "10 Any block, 1 bar-tin": materials for the log. */
    static String text(Map<String, Integer> m) {
	List<String> parts = new ArrayList<>();
	for(Map.Entry<String, Integer> e : m.entrySet())
	    parts.add(e.getValue() + " " + label(e.getKey()));
	return(parts.isEmpty() ? "nothing" : String.join(", ", parts));
    }

    /* The sign's window, opened by right-clicking it. */
    private static Window open(BotContext ctx, Gob g) {
	try(Timing.Span t = Timing.begin("opening the sign")) {
	    /* The game walks round the site to the sign itself; spots near its middle are inside the site. */
	    Window c = Reach.clickopen(ctx, g, GroupWatch::issign, 30000);
	    Window w = (c != null) ? c : Reach.openwnd(ctx, g, GroupWatch::issign, "building sign");
	    if(w != null)
		ctx.waitfor(() -> GroupWatch.slots(w) != null, 3000);
	    return(w);
	}
    }

    private static List<String[]> slotsof(BotContext ctx, Window w) {
	List<List<String[]>> got = new ArrayList<>(Collections.singletonList(null));
	ctx.waitfor(() -> {got.set(0, GroupWatch.slots(w)); return(got.get(0) != null);}, 3000);
	return(got.get(0));
    }

    /* Presses Build and waits until the building stops (the bag holds nothing more it takes). */
    private static void press(BotContext ctx, Window w) {
	try(Timing.Span t = Timing.begin("building")) {
	    Button b = ctx.button(w, GameFacts.s("btn.build"));
	    if(b == null)
		throw(new IllegalStateException("The sign's window has no " + GameFacts.s("btn.build") + " button"));
	    synchronized(ctx.ui) {b.click();}
	    ctx.workstarted(3000);
	    /* A drink doesn't stop building: no step aside (the drink's end still does, then it builds again). */
	    try(Needs.Held h = Needs.inplace()) {
		ctx.waitquiet(2500, 15 * 60000L);
	    }
	}
    }

    private static boolean gone(BotContext ctx, Gob g) {
	ctx.sleep(500);
	synchronized(ctx.ui.sess.glob.oc) {
	    return(ctx.ui.sess.glob.oc.getgob(g.id) == null);
	}
    }

    private Result finished(BotContext ctx, String l, String bname) {
	signs.remove(l);
	savesigns();
	ctx.log("Build: the %s at %s is finished", bname, l);
	Notify.info("Build: the %s is finished.", bname);
	return(Result.DONE);
    }

    private static void short_(BotContext ctx, String bname, List<String> out) {
	List<String> nm = new ArrayList<>();
	for(String o : out)
	    nm.add(Areas.isgroup(o) ? Areas.grouplabel(o) : Inv.shortname(o));
	ctx.log("Build: the %s is not finished, storage has no more %s", bname, String.join(", ", nm));
	Notify.info("Build: the %s is not finished. Storage ran out of %s.", bname, String.join(", ", nm));
    }

    private static Map<String, Integer> carried(BotContext ctx, Collection<String> items) {
	Map<String, Integer> ret = new LinkedHashMap<>();
	for(String it : items)
	    ret.put(it, Inv.units(ctx, w -> match(it, BotContext.itemname(w))));
	return(ret);
    }

    private static int total(Map<String, Integer> m) {
	int t = 0;
	for(int v : m.values())
	    t += v;
	return(t);
    }

    /*
     * The sign takes whatever fits a material, so before building only the planned amounts
     * are carried: more than planned of an item, and other items of a chosen item's kind
     * (spruce boards when king's oak is chosen), are put away first.
     */
    private static void putaway(BotContext ctx, Map<String, Integer> plan) {
	Map<String, Integer> have = carried(ctx, plan.keySet());
	Set<String> kinds = new HashSet<>();
	for(String it : plan.keySet()) {
	    String k = Areas.groupof(it);
	    if(k != null)
		kinds.add(k);
	}
	Predicate<WItem> extra = w -> {
	    String nm = BotContext.itemname(w);
	    if(nm == null)
		return(false);
	    for(String k : plan.keySet()) {
		if(match(k, nm))
		    return(have.get(k) > plan.get(k));
	    }
	    for(String k : kinds) {
		if(Areas.matchpat(k, nm))
		    return(true);
	    }
	    return(false);
	};
	if(Inv.units(ctx, extra) > 0) {
	    ctx.log("Build: putting away %d item(s) the sign shouldn't take", Inv.units(ctx, extra));
	    Storing.away(ctx, extra, true);
	}
    }

    /*
     * Fetches the plan from the nearest areas listing each item (Take, then Put), in order,
     * as far as the bag holds. Returns the items storage had too few of.
     */
    private static List<String> fetch(BotContext ctx, Map<String, Integer> plan, Quality ql, Set<String> skip) {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Integer> e : plan.entrySet()) {
	    String it = e.getKey();
	    /* Found short on an earlier round: not walked to again. */
	    if(skip.contains(it)) {
		out.add(it);
		continue;
	    }
	    Predicate<WItem> want = w -> match(it, BotContext.itemname(w)) && ql.takes(BotContext.q(w));
	    /* A pile's window shows the material (Board), not the kind: under Any, that matches too. */
	    Predicate<String> wantname = nm -> match(it, nm) || (Areas.isgroup(it) && it.equals(BuildGroups.any(nm)));
	    IntSupplier need = () -> e.getValue() - Inv.units(ctx, want);
	    if(need.getAsInt() <= 0)
		continue;
	    for(Areas.Area a : sources(ctx, it, ql)) {
		if((need.getAsInt() <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		ctx.check();
		haven.Area tiles;
		try {
		    tiles = ctx.arrive(a);
		} catch(RuntimeException ex) {
		    if(ex instanceof BotContext.Stopped)
			throw(ex);
		    ctx.log("Build: can't reach %s: %s", a.name, ex.getMessage());
		    continue;
		}
		Taking.fromcontainers(ctx, tiles, want, need, ql.order);
		if(need.getAsInt() > 0)
		    Taking.frompiles(ctx, tiles, wantname, need, Areas.isgroup(it) ? null : it);
		if(Taking.noroom())
		    break;
	    }
	    /* No room for it: not short; built with what is carried, fetched again next round. */
	    if(Taking.noroom())
		break;
	    if(ctx.freeslots(ctx.maininv()) == 0)
		break;
	    if(need.getAsInt() > 0)
		out.add(it);
	}
	return(out);
    }

    /* Is the item a building material: one chosen for any sign's material (Construction groups). */
    static boolean material(String item) {
	if(item == null)
	    return(false);
	for(BuildGroups.Group g : BuildGroups.all()) {
	    for(String k : g.items.keySet()) {
		if(match(k, item))
		    return(true);
	    }
	}
	return(false);
    }

    /* Does a plan entry take the item: the item itself, or any of a group's (Any board, Any stone). */
    static boolean match(String key, String item) {
	if(item == null)
	    return(false);
	return(Areas.isgroup(key) ? Areas.matchpat(key, item) : key.equals(item));
    }

    /* Do an area's entries hold key: for a group, the group itself or any item of it. */
    static boolean lists(List<String> entries, String key) {
	for(String e : entries) {
	    String p = Areas.itempat(e);
	    /* One kind is only looked for where it is named itself, never under Any. */
	    if(!Areas.isgroup(key) ? (!Areas.isgroup(e) && Areas.matchpat(p, key)) : (p.equals(key) || key.equals(Areas.groupof(p))))
		return(true);
	}
	return(false);
    }

    /* The quality range (lo, hi; NaN: open) an area keeps item in: its entry for it under Put, else under Take. */
    private static double[] rangeof(Areas.Area a, String item) {
	for(List<String> entries : Arrays.asList(a.put, a.take)) {
	    for(String e : entries) {
		if(!lists(Collections.singletonList(e), item))
		    continue;
		double lo = Areas.qmin(e), hi = Areas.qmax(e);
		if(!Double.isNaN(lo) || !Double.isNaN(hi))
		    return(new double[] {lo, hi});
	    }
	}
	return(new double[] {Double.NaN, Double.NaN});
    }

    /*
     * Areas holding the item: those listing it under Take, then under Put, nearest first. With a
     * quality choice (Quality): areas whose range holds nothing allowed are left out, and the rest go
     * by their range first, lowest or highest, then as before.
     */
    private static List<Areas.Area> sources(BotContext ctx, String item, Quality ql) {
	List<Areas.Area> ret = new ArrayList<>();
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	final Locator.Loc h = here;
	for(int pass = 0; pass < 2; pass++) {
	    List<Areas.Area> l = new ArrayList<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Areas.EXCESS, null) || a.has(Areas.QSEEDS, null) || ret.contains(a))
		    continue;
		if(!lists((pass == 0) ? a.take : a.put, item))
		    continue;
		double[] r = rangeof(a, item);
		if(!ql.overlaps(r[0], r[1]))
		    continue;
		l.add(a);
	    }
	    if(h != null)
		l.sort(Comparator.comparingDouble(a -> ctx.lc.dist(h, a.center())));
	    ret.addAll(l);
	}
	if(ql.order != 0) {
	    /* A stable sort: within one rank the order above (Take before Put, nearest first) stays. */
	    Map<Areas.Area, double[]> rank = new HashMap<>();
	    for(Areas.Area a : ret) {
		double[] r = rangeof(a, item);
		boolean lo = !Double.isNaN(r[0]), hi = !Double.isNaN(r[1]);
		double[] k;
		if(ql.order < 0)
		    k = hi ? new double[] {0, r[1]} : !lo ? new double[] {1, 0} : new double[] {2, r[0]};
		else
		    k = lo ? new double[] {0, -r[0]} : !hi ? new double[] {1, 0} : new double[] {2, -r[1]};
		rank.put(a, k);
	    }
	    ret.sort((x, y) -> {
		    double[] kx = rank.get(x), ky = rank.get(y);
		    return((kx[0] != ky[0]) ? Double.compare(kx[0], ky[0]) : Double.compare(kx[1], ky[1]));
		});
	}
	return(ret);
    }

    /* Materials a shortage of is ordered by itself (boards, blocks, stone): fact build.orderable. */
    private static boolean orderable(String key) {
	String g = Areas.isgroup(key) ? null : Areas.groupof(key), lb = Areas.isgroup(key) ? Areas.grouplabel(key) : null;
	String hay = (key + " " + ((g == null) ? "" : g) + " " + ((lb == null) ? "" : lb)).toLowerCase();
	for(String part : GameFacts.s("build.orderable").split(",")) {
	    if(!part.trim().isEmpty() && hay.contains(part.trim().toLowerCase()))
		return(true);
	}
	return(false);
    }

    private static String label(String key) {
	String lb = Areas.isgroup(key) ? Areas.grouplabel(key) : null;
	return((lb != null) ? lb : Inv.shortname(key));
    }

    /*
     * Counts storage for count buildings: one sign's materials (plan) times count,
     * against the piles of the areas the materials are fetched from (counted as Manage inventory counts
     * them, least amount) and what the last look into containers saw (Ledger). What is missing of
     * boards, blocks and stone is ordered through the Scheduler (an open order is raised instead);
     * anything else missing is only told. Building goes on with what there is.
     */
    private static void stockcheck(BotContext ctx, Map<String, Integer> plan, int count, String what, Quality ql) {
	List<String> lines = new ArrayList<>();
	lines.add(String.format("Build: materials for %d %s%s", count, what, ql.any() ? "" : (" (" + ql.text() + ")")));
	boolean shortany = false;
	for(Map.Entry<String, Integer> e : plan.entrySet()) {
	    ctx.check();
	    String it = e.getKey();
	    long need = e.getValue();
	    if(need <= 0)
		continue;
	    long have = Inv.units(ctx, w -> match(it, BotContext.itemname(w)) && ql.takes(BotContext.q(w)));
	    /* Containers, as last seen (bars and the like; boards, blocks and stone lie in piles, counted below). */
	    if(!orderable(it)) try {
		for(Map<String, Object> rec : Ledger.stock().values()) {
		    Object items = rec.get("items");
		    if(!(items instanceof Map))
			continue;
		    for(Map.Entry<?, ?> ie : ((Map<?, ?>)items).entrySet()) {
			if((ie.getValue() instanceof Double) && match(it, String.valueOf(ie.getKey())))
			    have += Math.round((Double)ie.getValue());
		    }
		}
	    } catch(RuntimeException ex) {
	    }
	    boolean unknown = false;
	    for(Areas.Area a : sources(ctx, it, ql)) {
		if(have >= need)
		    break;
		ctx.check();
		try {
		    haven.Area tiles = ctx.arrive(a);
		    /* As when fetching: a pile's window names only the material (Board, Block of Wood), which stands for its kinds. */
		    Predicate<String> isit = nm0 -> {
			String nm = (nm0 == null) ? "" : nm0.toLowerCase();
			if(match(it, nm))
			    return(true);
			String any = BuildGroups.any(nm);
			return((any != null) && (Areas.isgroup(it) ? it.equals(any) : Areas.matchpat(any, it)));
		    };
		    PileRoom.Count c = PileRoom.count(ctx, tiles, isit, "Build");
		    if(c.least < 0) {
			/* Not every pile could be judged: what the opened ones hold is the least there is. */
			unknown = true;
			for(PileRoom.Pile pl : c.piles)
			    have += Math.max(0, pl.count);
		    } else {
			have += c.least;
		    }
		} catch(RuntimeException ex) {
		    if(ex instanceof BotContext.Stopped)
			throw(ex);
		    ctx.log("Build: couldn't count %s in %s: %s", label(it), a.name, ex.getMessage());
		    unknown = true;
		}
	    }
	    if(have >= need) {
		lines.add(String.format("%s: %d needed, storage has enough", label(it), need));
		continue;
	    }
	    long miss = need - have;
	    shortany = true;
	    if(unknown) {
		lines.add(String.format("%s: %d needed, at least %d counted; some piles couldn't be counted, nothing ordered", label(it), need, have));
	    } else if(orderable(it)) {
		Paving.requestorder(Areas.itempat(it), (int)miss, "building " + count + " " + what);
		lines.add(String.format("%s: %d needed, %d in storage: ordered %d", label(it), need, have, miss));
	    } else {
		lines.add(String.format("%s: %d needed, %d in storage: %d missing (not a material the bot orders)", label(it), need, have, miss));
	    }
	}
	for(String l : lines)
	    ctx.log("%s", l);
	if(shortany)
	    Notify.infoblock(lines);
    }

    /* Craft windows and container windows hold items back or offer them: closed before building. */
    private static void closeothers(BotContext ctx) {
	List<String> keep = GameFacts.list("win.keep");
	List<Window> shut = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(Makewindow m : ctx.gui.children(Makewindow.class)) {
		Window w = m.getparent(Window.class);
		if(w != null)
		    shut.add(w);
	    }
	    for(Inventory inv : ctx.gui.children(Inventory.class)) {
		Window w = inv.getparent(Window.class);
		if((inv != ctx.gui.maininv) && (w != null) && !keep.contains(w.cap))
		    shut.add(w);
	    }
	    for(Window w : shut)
		w.wdgmsg("close");
	}
	if(!shut.isEmpty())
	    ctx.waitfor(() -> shut.stream().allMatch(w -> w.parent == null), 300);
    }

    private void readsigns() {
	signs.clear();
	try {
	    for(String ln : Store.read(SIGNS)) {
		String[] f = ln.split("\t", -1);
		if(f[0].isEmpty())
		    continue;
		Map<String, Integer> m = new LinkedHashMap<>();
		if(f.length > 1) {
		    for(String p : f[1].split(",")) {
			int i = p.lastIndexOf('=');
			if(i > 0) {
			    try {
				m.put(p.substring(0, i), Integer.parseInt(p.substring(i + 1)));
			    } catch(NumberFormatException e) {
			    }
			}
		    }
		}
		signs.put(f[0], m);
	    }
	} catch(RuntimeException e) {
	}
    }

    private void savesigns() {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Map<String, Integer>> e : signs.entrySet()) {
	    List<String> p = new ArrayList<>();
	    for(Map.Entry<String, Integer> x : e.getValue().entrySet())
		p.add(x.getKey() + "=" + x.getValue());
	    out.add(e.getKey() + "\t" + String.join(",", p));
	}
	Store.write(SIGNS, out);
    }
}
