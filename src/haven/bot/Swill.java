package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

/*
 * Swill area handling: pour items into the trough, carry a full trough to a
 * cistern and put it back. Cisterns are full at 2000 l; when all are full
 * the lowest-quality one is emptied.
 */
public class Swill {
    public static final String TROUGH = GameFacts.s("obj.trough"), CISTERN = GameFacts.s("obj.cistern");
    /* A cistern is full at this many litres. */
    public static final double CISTERNFULL = GameFacts.d("num.cistern.litres");
    /* A full trough's sprite-data number. */
    public static final long TROUGHFULL = GameFacts.i("mark.trough.full");

    /*
     * Whether g (trough, compost bin) looks full: by FullLooks once the kind
     * is calibrated, else by the state number setfull.
     */
    public static boolean fullbylook(Gob g, long setfull) {
	String res = BotContext.resname(g);
	if((res != null) && FullLooks.calibrated(res))
	    return(FullLooks.looksfull(res, BotContext.marker(g)));
	return(BotContext.marker(g) == setfull);
    }

    public static boolean troughfull(Gob g) {
	return(fullbylook(g, TROUGHFULL));
    }

    /* Records one sighting: g had marker mk at this fill share (0-1). */
    public static void learnlevel(Gob g, long mk, double share) {
	String res = BotContext.resname(g);
	if((res == null) || (mk < 0) || (share < 0))
	    return;
	if(share >= 0.999)
	    FullLooks.learnfull(res, mk);
	else if(share <= 0.001)
	    FullLooks.learnempty(res, mk);
	else
	    FullLooks.learnpart(res, mk);
    }

    /* What a cistern holds, read from its window. */
    public static class Cistern {
	public final Gob g;
	public final double litres, q;
	public Cistern(Gob g, double litres, double q) {this.g = g; this.litres = litres; this.q = q;}
	public boolean room() {return(litres < CISTERNFULL - 0.5);}
	public String toString() {return(String.format("%.0f l%s", litres, (q >= 0) ? String.format(" q%.1f", q) : ""));}
    }

    private static final Pattern NUM = Pattern.compile("(\\d+(?:[.,]\\d+)?)");

    /* The first number in s, or -1. */
    public static double number(String s) {
	Matcher m = NUM.matcher(s);
	return(m.find() ? Double.parseDouble(m.group(1).replace(',', '.')) : -1);
    }

    /* Litres and quality from a cistern window's texts, -1 if not shown. */
    public static double[] readcistern(List<String> texts) {
	double l = -1, q = -1;
	for(String t : texts) {
	    String lt = t.toLowerCase();
	    if(lt.contains("quality"))
		q = number(t);
	    else if((l < 0) && lt.matches(".*\\d.*\\bl\\b.*"))
		l = number(t);
	}
	/* Empty cistern: no "l of" line at all. */
	if(l < 0)
	    l = 0;
	return(new double[] {l, q});
    }

    /* The nearest Swill area, or an error saying to make one. */
    public static Areas.Area area(BotContext ctx) {
	return(ctx.role(ROLE, null));
    }

    public static final String ROLE = "swill", CONSUMER = "consumer", COMPOST = "compost";
    /* A Swill trough area next to a field ("swilltrough:ID", ID: the Swill area it is emptied into). */
    public static final String FTROUGH = "swilltrough";

    /* A Swill area's cut-off quality ("swill:500"), 0 when it takes any quality. */
    public static int cutoff(Areas.Area a) {
	String d = detail(a.specs, ROLE);
	try {
	    return(((d == null) || d.isEmpty()) ? 0 : Math.max(0, Integer.parseInt(d)));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    /* The specs with the Swill role's cut-off set (0: none). */
    public static List<String> withcutoff(List<String> specs, int q) {
	return(withdetail(specs, ROLE, (q > 0) ? Integer.toString(q) : ""));
    }

    /*
     * The id of the Swill area a consumer or compost area takes from, 0 if
     * none. Stored as "consumer:ID", and "compost:WORMS,ID".
     */
    public static int linkid(Areas.Area a, String role) {
	String d = detail(a.specs, role);
	if(d == null)
	    return(0);
	if(role.equals(COMPOST))
	    d = (d.indexOf(',') < 0) ? "" : d.substring(d.indexOf(',') + 1);
	try {
	    return(d.trim().isEmpty() ? 0 : Integer.parseInt(d.trim()));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    /* The Swill area a consumer or compost area takes from, or null if none is set or it is gone. */
    public static Areas.Area source(Areas areas, Areas.Area a, String role) {
	int id = linkid(a, role);
	Areas.Area s = (id > 0) ? areas.get(id) : null;
	return(((s != null) && s.has(ROLE, null)) ? s : null);
    }

    /* The specs with the link to Swill area id (0: none) on each consumer and compost role present. */
    public static List<String> withlink(List<String> specs, int id) {
	List<String> ret = new ArrayList<>(specs);
	String l = (id > 0) ? Integer.toString(id) : "";
	if(detail(ret, CONSUMER) != null)
	    ret = withdetail(ret, CONSUMER, l);
	String c = detail(ret, COMPOST);
	if(c != null) {
	    String worms = (c.indexOf(',') < 0) ? c : c.substring(0, c.indexOf(','));
	    ret = withdetail(ret, COMPOST, l.isEmpty() ? worms : (worms + "," + l));
	}
	return(ret);
    }

    /* The specs with role's link (consumer or compost) set to Swill area id (0: none). */
    public static List<String> withlink(List<String> specs, String role, int id) {
	String d = detail(specs, role);
	if(d == null)
	    return(new ArrayList<>(specs));
	String l = (id > 0) ? Integer.toString(id) : "";
	if(role.equals(COMPOST)) {
	    String worms = (d.indexOf(',') < 0) ? d : d.substring(0, d.indexOf(','));
	    return(withdetail(specs, COMPOST, l.isEmpty() ? worms : (worms + "," + l)));
	}
	return(withdetail(specs, role, l));
    }

    /* The detail of role in specs ("" with none), or null when the role isn't there. */
    static String detail(List<String> specs, String role) {
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(role))
		return((c < 0) ? "" : s.substring(c + 1).trim());
	}
	return(null);
    }

    /* The specs with role's detail set to d (the role kept where it is). */
    static List<String> withdetail(List<String> specs, String role, String d) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(role))
		ret.add(d.isEmpty() ? role : (role + ":" + d));
	    else
		ret.add(s);
	}
	return(ret);
    }

    /*
     * The Swill areas a copy of quality q may go to: those whose cut-off it
     * meets, the highest cut-off first. Unknown quality (q < 0) only meets no cut-off.
     */
    public static List<Areas.Area> takers(Areas areas, double q) {
	List<Areas.Area> ret = new ArrayList<>();
	for(Areas.Area a : areas.all()) {
	    if(!a.has(ROLE, null))
		continue;
	    int c = cutoff(a);
	    if((c == 0) || ((q >= 0) && (q >= c)))
		ret.add(a);
	}
	ret.sort(Comparator.comparingInt((Areas.Area a) -> cutoff(a)).reversed());
	return(ret);
    }

    /* May this copy go to swill: on the Swill list, and a Swill area's cut-off takes it. */
    public static boolean swills(Areas areas, String res, double q) {
	return(SwillList.get().listed(res) && !takers(areas, q).isEmpty());
    }

    /* On the Swill list but below every Swill area's cut-off: dumped instead. */
    public static boolean toolow(Areas areas, String res, double q) {
	return(SwillList.get().listed(res) && takers(areas, q).isEmpty());
    }

    /* The Swill area a copy of quality q goes to: the highest cut-off it meets, nearest among equals. */
    public static Areas.Area target(BotContext ctx, double q) {
	List<Areas.Area> t = takers(ctx.areas, q);
	if(t.isEmpty())
	    return(null);
	int top = cutoff(t.get(0));
	t.removeIf(a -> cutoff(a) != top);
	return(ctx.areas.nearest(ctx.lc, t));
    }

    /*
     * Once: the minimum qualities of the old Swill list move to the Swill
     * areas (the highest, to each area without a cut-off), and with a single
     * Swill area, every consumer and compost area without a link is linked to it.
     */
    public static void migrate(Areas areas) {
	final String DONE = "swillareas.txt";
	if(!Store.read(DONE).isEmpty())
	    return;
	SwillList sl = SwillList.get();
	int q = 0;
	synchronized(sl) {
	    for(int i = 0; i < sl.items.size(); i++) {
		String e = sl.items.get(i);
		q = Math.max(q, SwillList.minq(e));
		sl.items.set(i, SwillList.withminq(e, 0));
	    }
	}
	List<Areas.Area> sws = new ArrayList<>();
	for(Areas.Area a : areas.all()) {
	    if(a.has(ROLE, null))
		sws.add(a);
	}
	boolean changed = false;
	for(Areas.Area a : sws) {
	    if((q > 0) && (cutoff(a) == 0)) {
		List<String> ns = withcutoff(a.specs, q);
		a.specs.clear();
		a.specs.addAll(ns);
		changed = true;
	    }
	}
	if(sws.size() == 1) {
	    for(Areas.Area a : areas.all()) {
		for(String r : new String[] {CONSUMER, COMPOST}) {
		    if(a.has(r, null) && (linkid(a, r) == 0)) {
			List<String> ns = withlink(a.specs, sws.get(0).id);
			a.specs.clear();
			a.specs.addAll(ns);
			changed = true;
		    }
		}
	    }
	}
	if(changed)
	    areas.save();
	sl.save();
	Store.write(DONE, Collections.singletonList("done"));
    }

    /*
     * Pours every carried item matching what into the swill area's trough,
     * emptying the trough into the cisterns as often as needed. Kinds the
     * trough won't take at all are left in the inventory and reported.
     * Returns how many matching items are left.
     */
    public static int pour(BotContext ctx, Predicate<WItem> what) {
    	try(Timing.Span t = Timing.begin("pouring swill")) {
    	    return(pour0(ctx, what));
    	}
    }

    /* Each copy goes to the Swill area with the highest cut-off it meets; copies none takes stay. */
    private static int pour0(BotContext ctx, Predicate<WItem> what) {
	Tally.leave(ctx);
	if(Inv.units(ctx, what) == 0)
	    return(0);
	Map<Integer, Areas.Area> to = new LinkedHashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(!what.test(w))
		continue;
	    Areas.Area a = target(ctx, BotContext.q(w));
	    if(a != null)
		to.putIfAbsent(a.id, a);
	}
	if(to.isEmpty()) {
	    if(takers(ctx.areas, -1).isEmpty() && areaslist(ctx).isEmpty())
		area(ctx);	/* No Swill area at all: says to make one. */
	    ctx.log("Swill: no Swill area's cut-off takes what is carried");
	    return(Inv.units(ctx, what));
	}
	List<Areas.Area> order = new ArrayList<>(to.values());
	order.sort(Comparator.comparingInt((Areas.Area a) -> cutoff(a)).reversed());
	/* A farm run on a field with a Swill trough area pours there first (the copies its Swill area takes). */
	Areas.Area ft = (FieldLinks.current() == null) ? null : FieldLinks.trough(ctx.areas, FieldLinks.current());
	Areas.Area ftsa = (ft == null) ? null : sink(ctx, ft);
	for(Areas.Area sa : order) {
	    ctx.check();
	    Predicate<WItem> mine = w -> what.test(w) && (target(ctx, BotContext.q(w)) == sa);
	    if((ft != null) && (ftsa == sa))
		pourfield(ctx, ft, mine);
	    pourto(ctx, sa, mine);
	}
	return(Inv.units(ctx, what));
    }

    /* The Swill area a Swill trough area is emptied into: its link, else the nearest Swill area. */
    public static Areas.Area sink(BotContext ctx, Areas.Area t) {
	Areas.Area s = source(ctx.areas, t, FTROUGH);
	if(s != null)
	    return(s);
	List<Areas.Area> l = areaslist(ctx);
	return(l.isEmpty() ? null : ctx.areas.nearest(ctx.lc, l));
    }

    /*
     * Pours into the troughs of a Swill trough area by the field: the
     * fullest trough that isn't full first, then the next. What doesn't fit
     * stays carried (it goes to the Swill area as usual).
     */
    private static void pourfield(BotContext ctx, Areas.Area t, Predicate<WItem> what) {
	if(Inv.units(ctx, what) == 0)
	    return;
	ctx.note("Pouring swill into the troughs in %s", t.name);
	Area tiles = ctx.arrive(t);
	List<Gob> trs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(TROUGH)));
	if(trs.isEmpty()) {
	    ctx.log("Swill: no trough in %s; taking the swill to the Swill area", t.name);
	    return;
	}
	Map<Gob, Double> lit = new HashMap<>();
	for(Gob g : trs) {
	    double[] lq = readtrough(ctx, g);
	    lit.put(g, (lq == null) ? 0.0 : lq[0]);
	}
	trs.removeIf(g -> lit.get(g) >= TROUGHFULL_L - 0.05);
	trs.sort(Comparator.comparingDouble((Gob g) -> lit.get(g)).reversed());
	int poured = 0;
	for(Gob g : trs) {
	    if(Inv.units(ctx, what) == 0)
		break;
	    poured += pourone(ctx, g, what);
	}
	ctx.log("Swill: poured %d item(s) into the troughs in %s%s", poured, t.name,
		(Inv.units(ctx, what) > 0) ? String.format("; %d didn't fit, to the Swill area", Inv.units(ctx, what)) : "");
    }

    /* Pours into one trough until it is full or nothing more goes in. Returns how many went in. */
    private static int pourone(BotContext ctx, Gob trough, Predicate<WItem> what) {
	int poured = 0;
	SwillList sl = SwillList.get();
	for(int i = 0; i < 200; i++) {
	    ctx.check();
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(what.test(o)) {
		    w = o;
		    break;
		}
	    }
	    if((w == null) || troughfull(trough))
		break;
	    if(!ctx.approach(trough, 1.5 * MCache.tilesz.x))
		break;
	    String kind = BotContext.itemname(w);
	    Predicate<WItem> k = o -> kind.equals(BotContext.itemname(o)) && what.test(o);
	    int before = Inv.units(ctx, k);
	    List<WItem> had = new ArrayList<>();
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(k.test(o))
		    had.add(o);
	    }
	    Map<WItem, List<Tally.Rec>> snap = Tally.snap(had);
	    ctx.take(w);
	    if(!ctx.waitfor(ctx::holding, 3000))
		continue;
	    boolean others = false;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(o == w)
		    continue;
		String on = BotContext.itemname(o);
		others |= kind.equals(on) && !what.test(o);
		others |= (on != null) && !kind.equals(on) && !what.test(o) && sl.listed(on);
	    }
	    ctx.itemactgob(trough, others ? 0 : (UI.MOD_SHIFT | UI.MOD_CTRL));
	    settle(ctx, k);
	    if(ctx.holding()) {
		ctx.itemactgob(trough, 0);
		ctx.waitfor(() -> !ctx.holding(), 2000);
	    }
	    if(ctx.holding())
		ctx.putback();
	    int after = Inv.units(ctx, k);
	    if(after >= before)
		break;	/* Nothing went in: full (or it won't take this kind). */
	    poured += before - after;
	    Tally.gone(Tally.SWILL, snap, ctx.items(ctx.maininv()));
	}
	return(poured);
    }

    /*
     * Manage inventory: every trough in the Swill trough areas with anything
     * in it is carried to its Swill area, emptied into the cisterns (most
     * room first) and put back where it stood, facing the same way.
     * Returns how many were emptied.
     */
    public static int collect(BotContext ctx, boolean dry) {
	int n = 0;
	for(Areas.Area t : ctx.areas.all()) {
	    if(!t.has(FTROUGH, null))
		continue;
	    ctx.check();
	    Areas.Area sa = sink(ctx, t);
	    if(sa == null) {
		ctx.log("Swill: no Swill area to empty the troughs in %s into", t.name);
		continue;
	    }
	    Area tiles;
	    try {
		tiles = ctx.arrive(t);
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		ctx.log("Swill: can't reach %s: %s", t.name, e.getMessage());
		continue;
	    }
	    List<Gob> trs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(TROUGH)));
	    if(trs.isEmpty())
		ctx.log("Swill: no trough in %s", t.name);
	    for(Gob g : trs) {
		ctx.check();
		ctx.arrive(t);
		double[] lq = readtrough(ctx, g);
		if(lq == null) {
		    ctx.log("Swill: the trough at %s in %s didn't open; left", g.rc, t.name);
		    continue;
		}
		if(lq[0] < 0.05)
		    continue;
		if(dry) {
		    ctx.log("Swill: would carry the trough at %s in %s (%.0f l) to %s and empty it", g.rc, t.name, lq[0], sa.name);
		    continue;
		}
		if(carryempty(ctx, t, sa, g, lq[0]))
		    n++;
	    }
	}
	return(n);
    }

    /*
     * Carries a field trough to its Swill area and pours it into that area's
     * trough; puts it down nearby, empties the area's trough the usual way
     * (into the cisterns, the worst one emptied when all are full), pours
     * again while anything is left, then takes it back to where it stood.
     */
    private static boolean carryempty(BotContext ctx, Areas.Area t, Areas.Area sa, Gob g, double litres) {
	Coord2d pos = g.rc;
	double a = g.a;
	long id = g.id;
	/* The Swill area's own trough empty first, so the field trough's swill fits in it. */
	Area stiles = ctx.arrive(sa);
	Gob main = ctx.nearest(ctx.gobs(BotContext.inarea(stiles).and(BotContext.named(TROUGH))));
	if(main == null)
	    throw(new IllegalStateException("No trough in swill area " + sa.name));
	double[] ml = readtrough(ctx, main);
	if((ml != null) && (ml[0] > 0.05))
	    main = empty(ctx, sa, stiles, main);
	ctx.arrive(t);
	Gob tr = null;
	for(Gob o : ctx.gobs(o -> o.id == id))
	    tr = o;
	if(tr == null) {
	    ctx.log("Swill: the trough at %s in %s is gone; skipped", pos, t.name);
	    return(false);
	}
	ctx.note("Carrying the trough from %s to %s", t.name, sa.name);
	if(!lift(ctx, tr))
	    throw(new IllegalStateException("Couldn't lift the trough at " + pos + " in " + t.name));
	double left = litres;
	for(int round = 0; (round < 5) && (left > 0.05); round++) {
	    ctx.check();
	    stiles = ctx.arrive(sa);
	    final long mid = main.id;
	    for(Gob o : ctx.gobs(o -> o.id == mid))
		main = o;
	    if(!BotContext.carried(tr) && !lift(ctx, tr))
		throw(new IllegalStateException("Couldn't lift the trough from " + t.name + " again"));
	    /* Poured into the area's trough: a right-click with the carried one. */
	    if(ctx.approach(main, 1.5 * MCache.tilesz.x)) {
		ctx.rclick(main);
		ctx.waitstart(1500);
		ctx.waitidle(5000);
	    }
	    /* Down close by, out of the way, so the area's trough can be carried. */
	    if(!setaside(ctx, tr, main))
		throw(new IllegalStateException("Couldn't put the trough from " + t.name + " down in " + sa.name + " (it may still be carried)"));
	    double[] tl = readtrough(ctx, tr);
	    double now = (tl == null) ? 0 : tl[0];
	    ctx.log("Swill: poured the trough from %s into the trough in %s (%.0f l -> %.0f l)", t.name, sa.name, left, now);
	    boolean poured = now < left - 0.05;
	    left = now;
	    /* The area's trough the usual way: into the cisterns. */
	    main = empty(ctx, sa, stiles, main);
	    if(!poured)
		break;
	}
	if(left > 0.05)
	    ctx.log("Swill: %.0f l stayed in the trough from %s (the Swill area's trough took no more)", left, t.name);
	ctx.note("Taking the trough back to %s", t.name);
	if(!BotContext.carried(tr) && !lift(ctx, tr))
	    throw(new IllegalStateException("Couldn't lift the trough from " + t.name + " to take it back"));
	ctx.arrive(t);
	if(!putdown(ctx, tr, pos, a))
	    throw(new IllegalStateException("Couldn't put the trough back in " + t.name + " (it may still be carried)"));
	ctx.log("Swill: emptied the trough from %s through %s (%.0f l) and put it back", t.name, sa.name, litres);
	return(true);
    }

    /* Puts the carried trough down on a clear spot near the Swill area's trough. */
    private static boolean setaside(BotContext ctx, Gob tr, Gob main) {
	double self = Math.max(BotContext.radius(tr), 4.0);
	Gob pl = ctx.player();
	List<Gob> near = ctx.gobs(o -> (o.rc.dist(main.rc) < 10 * MCache.tilesz.x) && ((pl == null) || (o.id != pl.id)) && (o.id != tr.id)
				  && !Pathfinder.grounditem(GobView.resname(o)) && !BotContext.carried(o));
	List<Coord2d> spots = new ArrayList<>();
	for(double d : new double[] {2.5, 3.5, 5, 7}) {
	    for(int k = 0; k < 16; k++) {
		double ang = k * (Math.PI / 8);
		Coord2d s = main.rc.add(Math.cos(ang) * d * MCache.tilesz.x, Math.sin(ang) * d * MCache.tilesz.x);
		double clr = Double.MAX_VALUE;
		for(Gob o : near)
		    clr = Math.min(clr, s.dist(o.rc) - Math.max(BotContext.radius(o), 2.0));
		/* Room for the trough and for the character beside it. */
		if(clr > self + 2 * GobBox.PLAYERHALF + 6)
		    spots.add(s);
	    }
	}
	for(int i = 0; i < Math.min(spots.size(), 6); i++) {
	    ctx.check();
	    if(putdown(ctx, tr, spots.get(i), main.a))
		return(true);
	}
	return(false);
    }

    private static List<Areas.Area> areaslist(BotContext ctx) {
	List<Areas.Area> ret = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(ROLE, null))
		ret.add(a);
	}
	return(ret);
    }

    private static int pourto(BotContext ctx, Areas.Area sa, Predicate<WItem> what) {
	if(Inv.units(ctx, what) == 0)
	    return(0);
	ctx.note("Taking surplus to the swill trough in %s", sa.name);
	Area tiles = ctx.arrive(sa);
	Gob trough = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(TROUGH))));
	if(trough == null)
	    throw(new IllegalStateException("No trough in swill area " + sa.name));
	if(ctx.holding())
	    ctx.putback();
	Set<String> refused = new HashSet<>();
	Map<String, Integer> tries = new HashMap<>();
	int poured = 0;
	while(true) {
	    ctx.check();
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(what.test(o) && !refused.contains(BotContext.itemname(o))) {
		    w = o;
		    break;
		}
	    }
	    if(w == null)
		break;
	    String kind = BotContext.itemname(w);
	    if(troughfull(trough)) {
		ctx.note("The trough is full: emptying it into a cistern");
		trough = empty(ctx, sa, tiles, trough);
		continue;
	    }
	    if(!ctx.approach(trough, 1.5 * MCache.tilesz.x))
		throw(new IllegalStateException("Can't get to the trough in " + sa.name));
	    Predicate<WItem> k = o -> kind.equals(BotContext.itemname(o)) && what.test(o);
	    int before = Inv.units(ctx, k);
	    List<WItem> had = new ArrayList<>();
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(k.test(o))
		    had.add(o);
	    }
	    Map<WItem, List<Tally.Rec>> snap = Tally.snap(had);
	    ctx.take(w);
	    if(!ctx.waitfor(ctx::holding, 3000))
		continue;
	    /* Shift+Ctrl: every item of this kind goes in. Not while some are for another Swill area: one stack. */
	    boolean others = false;
	    /* The trough's Shift+Ctrl also takes other swillable kinds carried (pumpkin
	     * flesh went in with a seed stack): only when nothing else on the Swill list
	     * is carried that isn't meant for it. */
	    SwillList sl = SwillList.get();
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(o == w)
		    continue;
		String on = BotContext.itemname(o);
		others |= kind.equals(on) && !what.test(o);
		others |= (on != null) && !kind.equals(on) && !what.test(o) && sl.listed(on);
	    }
	    ctx.itemactgob(trough, others ? 0 : (UI.MOD_SHIFT | UI.MOD_CTRL));
	    settle(ctx, k);
	    if(ctx.holding()) {
		ctx.itemactgob(trough, 0);
		ctx.waitfor(() -> !ctx.holding(), 2000);
	    }
	    if(ctx.holding())
		ctx.putback();
	    int after = Inv.units(ctx, k);
	    if(after < before) {
		poured += before - after;
		Tally.gone(Tally.SWILL, snap, ctx.items(ctx.maininv()));
		tries.remove(kind);
		continue;
	    }
	    /* Nothing went in: the trough is full, or it doesn't take this kind. */
	    int t = tries.merge(kind, 1, Integer::sum);
	    if(t >= 2) {
		refused.add(kind);
		ctx.log("Swill: the trough won't take %s; it stays in the inventory", kind.substring(kind.lastIndexOf('/') + 1));
		continue;
	    }
	    ctx.note("The trough took nothing: emptying it into a cistern");
	    trough = empty(ctx, sa, tiles, trough);
	}
	if(poured > 0) {
	    ctx.log("Swill: poured %d item(s) into the trough in %s", poured, sa.name);
	    /* Empty the trough into a cistern after every trip. */
	    empty(ctx, sa, tiles, trough);
	}
	return(Inv.units(ctx, what));
    }

    /* Opens each cistern in the area and reads it. */
    public static List<Cistern> survey(BotContext ctx, Area tiles) {
	List<Cistern> ret = new ArrayList<>();
	List<Gob> cs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(CISTERN)));
	Coord2d me = ctx.mypos();
	if(me != null)
	    cs.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	for(Gob c : cs) {
	    ctx.check();
	    Window w = opencistern(ctx, c);
	    if(w == null) {
		ctx.log("Swill: the cistern at %s didn't open", c.rc);
		continue;
	    }
	    List<String> tx = ctx.texts(w);
	    double[] lq = readcistern(tx);
	    if(lq[1] < 0)
		lq[1] = ctx.quality(w);
	    ctx.note("Cistern at %s: %s", c.rc, String.join(" / ", tx));
	    ret.add(new Cistern(c, lq[0], lq[1]));
	    ctx.closewait(w);
	}
	return(ret);
    }

    /* Window titles (from the window log). */
    public static final String CISTERNWND = GameFacts.s("win.cistern"), TROUGHWND = GameFacts.s("win.trough");
    /* A feeding trough is full at this many litres. */
    public static final double TROUGHFULL_L = GameFacts.d("num.trough.litres");

    private static Window opencistern(BotContext ctx, Gob c) {
	return(openwnd(ctx, c, CISTERNWND));
    }

    /* Right-clicks g and returns its window titled cap once its text has arrived, or null. */
    /*
     * Places to stand beside pos with room from every other object, most room
     * first; 16 around it, the side towards a0 first among equals.
     */
    public static List<Coord2d> standspots(BotContext ctx, Coord2d pos, double self, double off, long ignore, double a0) {
	List<Coord2d> spots = new ArrayList<>();
	Map<Coord2d, Double> room = new HashMap<>();
	Gob pl = ctx.player();
	List<Gob> near = ctx.gobs(g -> (g.rc.dist(pos) < off + 30) && ((pl == null) || (g.id != pl.id)) && (g.id != ignore)
				  && !Pathfinder.grounditem(GobView.resname(g)) && !BotContext.carried(g));
	for(int k = 0; k < 16; k++) {
	    double ang = a0 + ((k % 2 == 0) ? 1 : -1) * ((k + 1) / 2) * (Math.PI / 8);
	    Coord2d s = pos.add(Math.cos(ang) * off, Math.sin(ang) * off);
	    double clr = s.dist(pos) - self;
	    for(Gob g : near)
		clr = Math.min(clr, s.dist(g.rc) - Math.max(BotContext.radius(g), 2.0));
	    if(clr > GobBox.PLAYERHALF + 1.5) {
		room.put(s, clr);
		spots.add(s);
	    }
	}
	spots.sort((x, y) -> Double.compare(room.get(y), room.get(x)));
	return(spots);
    }

    public static Window openwnd(BotContext ctx, Gob g, String cap) {
	/* With something on the cursor a right-click uses it on the object and no window comes. */
	if(ctx.holding() && !ctx.emptyhand(null)) {
	    ctx.log("Can't open %s: something is on the cursor and won't fit in the inventory", cap);
	    return(null);
	}
	/* Fixed objects: spots, a new window within reach, other spots (Reach). */
	if((ctx.approacher == null) && Reach.fixed(g)) {
	    Window w = Reach.openwnd(ctx, g, cap);
	    if(w != null) {
		ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
		ctx.sleep(200);
	    }
	    return(w);
	}
	/* If our walk can't get there, a right-click still makes the
	 * character walk up to it by the game's own route. */
	boolean near = ctx.reach(g);
	if(!near)
	    ctx.note("Couldn't walk next to the object at %s; right-clicking it so the game walks there", g.rc);
	ctx.rclick(g);
	if(!ctx.waitfor(() -> ctx.window(cap) != null, near ? 5000 : 20000)) {
	    /* The second of two troughs side by side never opened: the
	     * game's walk to it got stuck on the first. Stand on a clear side of
	     * it and open it from there. */
	    Coord2d me = ctx.mypos();
	    double a0 = (me == null) ? 0 : Math.atan2(me.y - g.rc.y, me.x - g.rc.x);
	    double self = Math.max(BotContext.radius(g), 4.0);
	    boolean opened = false;
	    for(Coord2d s : standspots(ctx, g.rc, self, self + GobBox.PLAYERHALF + 2.0, g.id, a0)) {
		ctx.check();
		if(!ctx.walk(s, BotContext.SIDETOL))
		    continue;
		ctx.note("Opening the object at %s from a clear side", g.rc);
		ctx.rclick(g);
		if(ctx.waitfor(() -> ctx.window(cap) != null, 5000)) {
		    opened = true;
		    break;
		}
	    }
	    if(!opened)
		return(null);
	}
	Window w = ctx.window(cap);
	/* Let its text arrive. */
	ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
	ctx.sleep(200);
	return(w);
    }

    /* The trough's {litres, quality} from its window, or null if it won't open. */
    public static double[] readtrough(BotContext ctx, Gob trough) {
	long mk = BotContext.marker(trough);
	Window w = openwnd(ctx, trough, TROUGHWND);
	if(w == null)
	    return(null);
	double[] lq = readcistern(ctx.texts(w));
	if(lq[1] < 0)
	    lq[1] = ctx.quality(w);
	/* What it holds and how it looks, for the learned looks (unless its look changed meanwhile). */
	if(mk == BotContext.marker(trough))
	    learnlevel(trough, mk, (lq[0] >= TROUGHFULL_L - 0.05) ? 1 : (lq[0] / TROUGHFULL_L));
	ctx.closewait(w);
	return(lq);
    }

    /* Presses Empty on cistern c (the swill disappears). */
    static boolean emptycistern(BotContext ctx, Gob c) {
	return(emptywindow(ctx, c, CISTERNWND));
    }

    /*
     * Presses the Empty button in g's window (a cistern, or the trough when
     * its swill is the worst), answers a confirmation if one comes,
     * and checks by reopening that it holds nothing now.
     */
    public static boolean emptywindow(BotContext ctx, Gob g, String cap) {
	Window w = openwnd(ctx, g, cap);
	if(w == null)
	    return(false);
	Button b = ctx.waitfor(() -> ctx.button(w, GameFacts.s("btn.empty")) != null, 2000) ? ctx.button(w, GameFacts.s("btn.empty")) : null;
	if(b == null) {
	    ctx.closewindow(w);
	    return(false);
	}
	synchronized(ctx.ui) {b.click();}
	/* Emptying is a timed action (the hourglass): closing the window or clicking the object
	 * before it ends stops it. Wait for it to start here and to end below. */
	ctx.waitfor(() -> ctx.gui.prog != null, 1500);
	/* Should it ask to confirm, say yes. */
	for(String y : new String[] {"Yes", "OK", GameFacts.s("btn.empty")}) {
	    Window cw = null;
	    synchronized(ctx.ui) {
		for(Window x : ctx.gui.children(Window.class)) {
		    if((x != w) && x.visible() && (ctx.button(x, y) != null) && !cap.equals(x.cap))
			cw = x;
		}
	    }
	    if(cw != null) {
		Button cb = ctx.button(cw, y);
		synchronized(ctx.ui) {cb.click();}
		ctx.waitfor(() -> ctx.gui.prog != null, 1500);
		break;
	    }
	}
	if(!ctx.waitfor(() -> ctx.gui.prog == null, 60000))
	    ctx.log("Emptying the %s at %s still going after 60 s", cap, g.rc);
	ctx.sleep(300);
	ctx.closewait(w);
	Window again = openwnd(ctx, g, cap);
	if(again == null)
	    return(true);
	double l = readcistern(ctx.texts(again))[0];
	ctx.closewait(again);
	return(l < 0.5);
    }

    /* Lifts the trough: the carry action, then a click on it. */
    public static boolean lift(BotContext ctx, Gob trough) {
    	try(Timing.Span t = Timing.begin("lifting and putting down")) {
    	    return(lift0(ctx, trough));
    	}
    }

    private static boolean lift0(BotContext ctx, Gob trough) {
	if(ctx.holding())
	    ctx.putback();
	/* The game walks the rest after the click. A walk cut short (an animal in the way) is tried again. */
	for(int i = 0; i < 3; i++) {
	    ctx.check();
	    if(!ctx.approach(trough, 1.5 * MCache.tilesz.x))
		return(false);
	    ctx.act(GameFacts.s("act.carry"));
	    ctx.sleep(300);
	    ctx.clickgob(trough, 1, 0);
	    if(ctx.waitlifted(trough.id))
		return(true);
	    Coord2d me = ctx.mypos();
	    ctx.note("Couldn't lift the object at %s%s; trying again", trough.rc,
		     (me == null) ? "" : String.format(" from %.0f tiles away", me.dist(trough.rc) / MCache.tilesz.x));
	    if(ctx.placing() || ctx.holding())
		break;
	    ctx.stopaction();
	    ctx.sleep(300);
	}
	return(BotContext.carried(trough));
    }

    /* Puts the carried trough back at pos facing a. */
    public static boolean putdown(BotContext ctx, Gob trough, Coord2d pos, double a) {
    	try(Timing.Span t = Timing.begin("lifting and putting down")) {
    	    return(putdown0(ctx, trough, pos, a));
    	}
    }

    private static boolean putdown0(BotContext ctx, Gob trough, Coord2d pos, double a) {
	/*
	 * Stand clear of the spot; the game refuses to place an object where the
	 * character stands. On refusal cancel the ghost and try the next side.
	 */
	double off = Math.max(BotContext.radius(trough), 4.0) + GobBox.PLAYERHALF + 4.0;
	Coord2d me = ctx.mypos();
	double a0 = (me == null) ? 0 : Math.atan2(me.y - pos.y, me.x - pos.x);
	/*
	 * Standing places are scored by distance from every object's edge, most
	 * room first. The object always goes back to pos.
	 */
	List<Coord2d> clear = standspots(ctx, pos, Math.max(BotContext.radius(trough), 4.0), off, trough.id, a0);
	if(clear.isEmpty()) {
	    ctx.note("No clear place to stand round the spot; trying every side");
	    for(int k = 0; k < 16; k++) {
		double ang = a0 + ((k % 2 == 0) ? 1 : -1) * ((k + 1) / 2) * (Math.PI / 8);
		clear.add(pos.add(Math.cos(ang) * off, Math.sin(ang) * off));
	    }
	}
	for(int k = 0; k < Math.min(clear.size(), 8); k++) {
	    ctx.check();
	    Coord2d spot = clear.get(k);
	    if(!ctx.walk(spot, BotContext.SIDETOL) && (k < Math.min(clear.size(), 8) - 1))
		continue;
	    /* Something between here and the spot (the carried object itself doesn't count): another side. */
	    Coord2d now = ctx.mypos();
	    double rr = Math.max(BotContext.radius(trough), 4.0);
	    Coord2d near = (now == null) ? pos : pos.add(now.sub(pos).norm(rr));
	    if((now != null) && !ctx.clearpath(now, near) && (k < Math.min(clear.size(), 8) - 1))
		continue;
	    ctx.clickgob(trough, 3, 0);
	    if(!ctx.waitfor(ctx::placing, 4000))
		continue;
	    ctx.placeat(pos, a, 1);
	    if(ctx.waitfor(() -> placed(ctx, trough, pos), 6000))
		return(true);
	    ctx.note("The game wouldn't put it down from this side; trying another");
	    if(ctx.placing())
		ctx.cancelplace();
	    ctx.waitfor(() -> !ctx.placing(), 500);
	}
	if(ctx.placing())
	    ctx.cancelplace();
	return(placed(ctx, trough, pos));
    }

    /*
     * Down means: no ghost, not carried, and standing at the spot. With the
     * ghost up the object doesn't read as carried.
     */
    private static boolean placed(BotContext ctx, Gob g, Coord2d pos) {
	return(!ctx.placing() && !BotContext.carried(g) && (g.rc.dist(pos) < 3.0));
    }

    /*
     * Empties the trough into the cisterns, most room first, and puts it back.
     * A pour counts only if the cistern's litres rose. When every cistern is
     * full the lowest-quality one is emptied and used. Returns the trough.
     */
    public static Gob empty(BotContext ctx, Areas.Area sa, Area tiles, Gob trough) {
	return(empty(ctx, sa, tiles, trough, false));
    }

    /* The same; lowq: the lowest-quality cistern with room first. */
    public static Gob empty(BotContext ctx, Areas.Area sa, Area tiles, Gob trough, boolean lowq) {
    	try(Timing.Span t = Timing.begin("emptying the trough")) {
    	    return(empty0(ctx, sa, tiles, trough, lowq));
    	}
    }

    private static Gob empty0(BotContext ctx, Areas.Area sa, Area tiles, Gob trough, boolean lowq) {
	List<Cistern> cs = survey(ctx, tiles);
	if(cs.isEmpty())
	    throw(new IllegalStateException("No cistern in swill area " + sa.name + " to empty the trough into"));
	ctx.log("Swill: cisterns in %s: %s", sa.name, cs);
	Coord2d pos = trough.rc;
	double a = trough.a;
	Map<Gob, Double> litres = new LinkedHashMap<>();
	for(Cistern c : cs)
	    litres.put(c.g, c.litres);
	List<Cistern> room = new ArrayList<>();
	for(Cistern c : cs) {
	    if(c.room())
		room.add(c);
	}
	if(lowq)
	    room.sort(Comparator.comparingDouble(c -> c.q));
	else
	    room.sort(Comparator.comparingDouble(c -> c.litres));
	for(Cistern c : room) {
	    ctx.check();
	    double before = litres.get(c.g);
	    double after = tryone(ctx, trough, pos, a, c.g);
	    if(after < 0) {
		ctx.log("Swill: couldn't read the cistern at %s after pouring; stopping here", c.g.rc);
		return(trough);
	    }
	    litres.put(c.g, after);
	    if(after > before + 0.01) {
		ctx.log("Swill: emptied the trough into the cistern at %s (%.0f l -> %.0f l)", c.g.rc, before, after);
		if(after < CISTERNFULL - 0.5)
		    return(trough);	/* It had room left over: the trough is empty. */
		continue;	/* It filled up: the rest goes in the next one. */
	    }
	    /* A cistern with room that took nothing: nothing was in the trough. */
	    ctx.log("Swill: the cistern at %s took nothing; the trough must be empty", c.g.rc);
	    return(trough);
	}
	/* Every cistern is full now: empty the one with the worst swill and use it. */
	for(double l : litres.values()) {
	    if(l < CISTERNFULL - 0.5)
		return(trough);
	}
	Cistern worst = null;
	for(Cistern c : cs) {
	    if((worst == null) || (c.q < worst.q))
		worst = c;
	}
	/* If the trough's swill is worse than the worst cistern's,
	 * throw the trough's away instead (its own Empty button). */
	double[] tr = readtrough(ctx, trough);
	/* The worst cistern is only emptied for swill of higher quality: without a reading of both, nothing is thrown away. */
	if((tr == null) || (tr[1] < 0) || (worst.q < 0)) {
	    ctx.log("Swill: every cistern is full and the trough's or the worst cistern's quality couldn't be read (trough %s, worst %s); leaving the trough as it is",
		    (tr == null) ? "?" : String.format("%.0f l q%.1f", tr[0], tr[1]), worst);
	    return(trough);
	}
	if(tr[1] <= worst.q) {
	    ctx.log("Swill: every cistern is full and the trough's swill (%.0f l q%.1f) is no better than the worst cistern (%s): emptying the trough", tr[0], tr[1], worst);
	    if(!emptywindow(ctx, trough, TROUGHWND))
		throw(new IllegalStateException("Every cistern in " + sa.name + " is full and the trough couldn't be emptied"));
	    return(trough);
	}
	ctx.log("Swill: every cistern is full; emptying the one with the lowest quality (%s)", worst);
	if(!emptycistern(ctx, worst.g))
	    throw(new IllegalStateException("Every cistern in " + sa.name + " is full and the lowest-quality one couldn't be emptied"));
	double after = tryone(ctx, trough, pos, a, worst.g);
	ctx.log("Swill: emptied the trough into the emptied cistern at %s (now %.0f l)", worst.g.rc, after);
	return(trough);
    }

    /* One pour into cistern c; returns its litres afterwards (-1 if it won't open). */
    private static double tryone(BotContext ctx, Gob trough, Coord2d pos, double a, Gob c) {
	if(!lift(ctx, trough))
	    throw(new IllegalStateException("Couldn't lift the trough"));
	if(ctx.approach(c, 1.5 * MCache.tilesz.x)) {
	    ctx.rclick(c);
	    ctx.waitstart(1500);
	    ctx.waitidle(5000);
	}
	if(!putdown(ctx, trough, pos, a))
	    throw(new IllegalStateException("Couldn't put the trough back down (it may still be carried)"));
	ctx.sleep(300);
	Window w = opencistern(ctx, c);
	if(w == null)
	    return(-1);
	double l = readcistern(ctx.texts(w))[0];
	ctx.closewait(w);
	return(l);
    }

    private static void settle(BotContext ctx, Predicate<WItem> what) {
	int last = Inv.units(ctx, what);
	long still = System.currentTimeMillis(), end = still + 6000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = Inv.units(ctx, what);
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 800) {
		break;
	    }
	}
    }

    /* The first fill bar's level in window w (0-1), or -1. */
    public static double fill(BotContext ctx, Window w) {
	synchronized(ctx.ui) {
	    for(LayerMeter m : w.children(LayerMeter.class))
		return(m.fill());
	}
	return(-1);
    }

    /* A coop window's bar whose name has name in it ("fodder", "drink"), 0-1; -1 if not there. */
    public static double bar(BotContext ctx, Window w, String name) {
	synchronized(ctx.ui) {
	    for(LayerMeter m : w.children(LayerMeter.class)) {
		try {
		    m.info();
		} catch(RuntimeException e) {
		    continue;
		}
		for(String s : BotContext.fieldtexts(m)) {
		    if(s.toLowerCase().contains(name))
			return(m.fill());
		}
	    }
	}
	return(-1);
    }
}
