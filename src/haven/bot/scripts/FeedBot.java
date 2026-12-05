package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * feed threshold=LITRES
 *
 * Feeds swill from the cisterns (owner's design, CROPS.md "Feeding
 * swill"):
 *  1. every feeding trough in the areas with the Swill consumers role is
 *     read (its window: "N l of Swill"; full at 200 l, owner);
 *  2. trips: the trough of the Swill area is put down at its own spot
 *     between trips and read there; if it still holds swill that is
 *     carried on, else it is lifted and filled from the lowest-quality
 *     cistern holding any (right-click the cistern while carrying it,
 *     owner). It is carried to the troughs that need swill, nearest area
 *     first, and poured into each (right-click it while carrying, owner)
 *     until it runs dry, then back to refill; at the end it is put back
 *     where it stood, facing the same way;
 *  3. compost bins (areas with the Compost role) are filled only when every
 *     consumer trough is full and the cisterns hold more than threshold
 *     litres in all, checked again on every trip back (owner). A bin's
 *     fill is the bar in its window (its units aren't litres, owner): full
 *     at the top.
 * If the cisterns run dry, the trough goes back and the troughs left
 * unfilled are reported (owner). Chicken coops and rabbit hutches come
 * later.
 */
public class FeedBot extends Bot {
    static final String BIN = GameFacts.s("obj.compostbin"), BINWND = GameFacts.s("win.compostbin");
    /** A full compost bin's marker (owner). */
    static final long BINFULL = GameFacts.i("mark.bin.full");
    static final String COOP = GameFacts.s("obj.chickencoop"), COOPWND = GameFacts.s("win.chickencoop");
    /** Coop marker flags (owner): food full, water full. */
    static final long COOPFOOD = GameFacts.i("mark.coop.fodder"), COOPWATER = GameFacts.i("mark.coop.water");

    /** A trough or bin to fill: where, and how much it still takes (bins: 1 until visited). */
    static class Target {
	final int area;
	final long id;
	final Coord2d rc;
	double need;
	/** A chicken coop: shows a Fodder bar, not litres; poured into once per round. */
	boolean coop;
	Target(int area, long id, Coord2d rc, double need) {this.area = area; this.id = id; this.rc = rc; this.need = need;}
    }

    private long troughid;
    /* For the #information line (owner): the cisterns as first read this run, and what got filled. */
    private List<Swill.Cistern> firstread = null;
    private int fedtroughs = 0, fedcoops = 0, fedbins = 0, wateredcoops = 0;
    /** Troughs and coops read as full this run, and the areas that still needed swill last round (null: first round). */
    private final Set<Long> full = new HashSet<>();
    private Set<Integer> needed = null;
    /** Consumer areas the swill rounds looked at, and those of them with chicken coops: the water
     *  step skips an area seen without coops (owner, 2026-12-05: it walked back to the troughs for nothing). */
    private final Set<Integer> surveyed = new HashSet<>(), coopareas = new HashSet<>();
    private Coord2d tpos;
    private double tang;
    private Areas.Area sa;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	double threshold;
	try {
	    threshold = Double.parseDouble(arg(args, "threshold", "1000"));
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("threshold= must be a number of litres"));
	}
	boolean water = !arg(args, "water", "yes").toLowerCase().startsWith("n");
	sa = Swill.area(ctx);
	List<Areas.Area> consumers = new ArrayList<>(), composts = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has("consumer", null))
		consumers.add(a);
	    if(a.has("compost", null))
		composts.add(a);
	}
	if(consumers.isEmpty() && composts.isEmpty())
	    throw(new IllegalStateException("No area has the Swill consumers or Compost role (Bots > Areas)"));

	/* The Swill area's trough, and where it stands. */
	Area st = ctx.arrive(sa);
	Gob trough = ctx.nearest(ctx.gobs(BotContext.inarea(st).and(BotContext.named(Swill.TROUGH))));
	if(trough == null)
	    throw(new IllegalStateException("No trough in swill area " + sa.name));
	troughid = trough.id;
	tpos = trough.rc;
	tang = trough.a;

	try {
	    /*
	     * 1-2: the consumer troughs and chicken coops, in rounds: read them
	     * all, deliver, read again. A coop shows only a bar (its Fodder
	     * bar), not litres, so how much it takes isn't known: each coop
	     * not full is poured into once per round, and the next round's
	     * reading says whether it needs more.
	     */
	    boolean dry = false;
	    List<Target> todo = new ArrayList<>();
	    for(int round = 1; round <= 6; round++) {
		ctx.check();
		todo = consumers(ctx, consumers);
		if(todo.isEmpty())
		    break;
		if(round == 6)
		    break;	/* Read a sixth time only to report. */
		for(int trip = 1; (trip <= 60) && open(todo); trip++) {
		    ctx.check();
		    ctx.note("Feeding round %d, trip %d: %d trough(s)/coop(s) still need swill", round, trip, count(todo));
		    if(!trip(ctx, todo, false)) {
			dry = true;
			break;
		    }
		}
		if(dry)
		    break;
		/* Next round: only areas with something not known to be full. */
		needed = new HashSet<>();
		for(Target x : todo) {
		    if(!full.contains(x.id))
			needed.add(x.area);
		}
	    }
	    List<String> left = new ArrayList<>();
	    for(Target t : todo) {
		if(t.need > 0.5)
		    left.add(t.coop ? String.format("coop in %s at %s", ctx.areas.get(t.area).name, t.rc)
			     : String.format("%s at %s (%.0f l short)", ctx.areas.get(t.area).name, t.rc, t.need));
	    }
	    boolean fed = false;
	    if(dry && !left.isEmpty())
		ctx.log("Feed: the cisterns ran dry; not filled: %s", String.join(", ", left));
	    else if(!todo.isEmpty())
		ctx.log("Feed: some troughs or coops still aren't full after 5 rounds; no compost this time");
	    else
		fed = true;
	    if(fed)
		ctx.log("Feed: every consumer trough and coop is full");

	    /* 3: compost, only above the threshold, checked every trip. */
	    for(int trip = 1; fed && (trip <= 30) && !composts.isEmpty(); trip++) {
		ctx.check();
		double total = stored(ctx);
		if(total <= threshold) {
		    ctx.log("Feed: %.0f l of swill stored, not above the compost threshold of %.0f l; no compost this time", total, threshold);
		    break;
		}
		List<Target> bins = bins(ctx, composts);
		if(bins.isEmpty()) {
		    ctx.log("Feed: every compost bin is full");
		    break;
		}
		ctx.note("Compost trip %d: %.0f l stored, %d bin(s) not full", trip, total, bins.size());
		if(!trip(ctx, bins, true)) {
		    ctx.log("Feed: the cisterns ran dry while filling compost bins");
		    break;
		}
	    }

	    /* Owner: at the end of the swill, what is left in the trough goes
	     * back into a cistern: the lowest-quality one with room (it came
	     * from there), so a better cistern isn't watered down. */
	    Area st2 = ctx.arrive(sa);
	    Gob tr = trough(ctx);
	    double[] left2 = (tr == null) ? null : Swill.readtrough(ctx, tr);
	    if((left2 != null) && (left2[0] >= 1)) {
		ctx.log("Feed: %.0f l of swill left in the trough; pouring it back into a cistern", left2[0]);
		Swill.empty(ctx, sa, st2, tr, true);
	    }

	    /* Water for the chicken coops, from the Water source area (owner). */
	    if(water)
		water(ctx, consumers);

	    /* Owner: what the feeding used and what the cisterns hold now, in #information. */
	    try {
		List<Swill.Cistern> now = Swill.survey(ctx, ctx.arrive(sa));
		double end = 0, start = 0;
		List<String> each = new ArrayList<>();
		for(Swill.Cistern c : now) {
		    end += c.litres;
		    each.add(c.toString());
		}
		if(firstread != null) {
		    for(Swill.Cistern c : firstread)
			start += c.litres;
		}
		String done = String.format("%d trough(s), %d coop(s) filled%s%s", fedtroughs, fedcoops,
					   (fedbins > 0) ? String.format(", %d compost bin(s)", fedbins) : "",
					   (wateredcoops > 0) ? String.format("; %d coop(s) watered", wateredcoops) : "");
		String used = (firstread == null) ? ("no swill needed (" + done + ")") : String.format("%.0f l of swill used (%s)", Math.max(0, start - end), done);
		Notify.info("Feed: %s; cisterns now %.0f l (%s)", used, end, String.join(", ", each));
	    } catch(RuntimeException e) {
		ctx.log("Feed: couldn't read the cisterns for the summary (%s)", e.getMessage());
	    }
	} finally {
	    /* Never leave the trough on the character's head. */
	    Gob t = trough(ctx);
	    if(BotContext.carried(t)) {
		try {
		    ctx.arrive(sa);
		    Swill.putdown(ctx, t, tpos, tang);
		} catch(RuntimeException e) {
		    ctx.log("Feed: couldn't put the trough back (%s)", e.getMessage());
		}
	    }
	}
    }

    private static boolean open(List<Target> ts) {
	return(count(ts) > 0);
    }

    private static int count(List<Target> ts) {
	int n = 0;
	for(Target t : ts) {
	    if(t.need > 0.5)
		n++;
	}
	return(n);
    }

    private Gob trough(BotContext ctx) {
	List<Gob> g = ctx.gobs(x -> x.id == troughid);
	return(g.isEmpty() ? null : g.get(0));
    }

    /** Reads every feeding trough in the consumer areas; those below 200 l need swill. */
    private List<Target> consumers(BotContext ctx, List<Areas.Area> consumers) {
	List<Target> ret = new ArrayList<>();
	for(Areas.Area a : consumers) {
	    ctx.check();
	    /* After the first round: only areas that still needed swill, and
	     * not what was already read as full (owner: round 2 re-read every
	     * full trough). */
	    if((needed != null) && !needed.contains(a.id))
		continue;
	    Area t = ctx.arrive(a);
	    surveyed.add(a.id);
	    if(!ctx.gobs(BotContext.inarea(t).and(BotContext.named(COOP))).isEmpty())
		coopareas.add(a.id);
	    for(Gob g : ctx.gobs(BotContext.inarea(t).and(BotContext.named(Swill.TROUGH)).and(x -> (x.id != troughid) && !full.contains(x.id)))) {
		/* Full by its look (learned; the set number 7 until the looks are confirmed): no need to open it. */
		if(Swill.troughfull(g)) {
		    full.add(g.id);
		    ctx.note("Trough at %s in %s: full by its look (marker %d)", g.rc, a.name, BotContext.marker(g));
		    continue;
		}
		double[] lq = Swill.readtrough(ctx, g);
		if(lq == null) {
		    /* Owner: the second of two troughs side by side never opened and
		     * was skipped run after run. Closer, once more; still not: its
		     * marker isn't 7, so it isn't full: it gets swill anyway. */
		    clearside(ctx, g);
		    lq = Swill.readtrough(ctx, g);
		}
		if(lq == null) {
		    ctx.log("Feed: the trough at %s in %s didn't open; not full by its marker (%d), so it gets swill", g.rc, a.name, BotContext.marker(g));
		    ret.add(new Target(a.id, g.id, g.rc, Swill.TROUGHFULL_L));
		    continue;
		}
		ctx.note("Trough at %s in %s: %.0f l", g.rc, a.name, lq[0]);
		if(lq[0] < Swill.TROUGHFULL_L - 0.5)
		    ret.add(new Target(a.id, g.id, g.rc, Swill.TROUGHFULL_L - lq[0]));
		else
		    full.add(g.id);
	    }
	    /* Chicken coops: the Fodder bar (owner's window log; the Drink bar
	     * is water, for later). */
	    for(Gob g : ctx.gobs(BotContext.inarea(t).and(BotContext.named(COOP)).and(x -> !full.contains(x.id)))) {
		ctx.check();
		/* Owner: a coop whose marker includes 2 (2 or 3) has its fodder full; no need to open it. */
		if(coopfed(g)) {
		    full.add(g.id);
		    ctx.note("Chicken coop at %s in %s: fodder full (marker %d)", g.rc, a.name, BotContext.marker(g));
		    continue;
		}
		Window w = Swill.openwnd(ctx, g, COOPWND);
		if(w == null) {
		    clearside(ctx, g);
		    w = Swill.openwnd(ctx, g, COOPWND);
		}
		if(w == null) {
		    /* Not fodder-full by its marker: it gets swill anyway (as troughs). */
		    ctx.log("Feed: the chicken coop at %s in %s didn't open; not fodder-full by its marker (%d), so it gets swill", g.rc, a.name, BotContext.marker(g));
		    Target c = new Target(a.id, g.id, g.rc, 1);
		    c.coop = true;
		    ret.add(c);
		    continue;
		}
		final Window fw = w;
		ctx.waitfor(() -> fodder(ctx, fw) >= 0, 2000);
		double f = fodder(ctx, w);
		ctx.closewindow(w);
		ctx.sleep(300);
		ctx.note("Chicken coop at %s in %s: fodder %s", g.rc, a.name, (f < 0) ? "unreadable" : String.format("%.0f%%", f * 100));
		if(f < 0) {
		    ctx.log("Feed: couldn't read the Fodder bar of the coop at %s; skipping it", g.rc);
		    continue;
		}
		if(f < 0.99) {
		    Target c = new Target(a.id, g.id, g.rc, 1);
		    c.coop = true;
		    ret.add(c);
		} else {
		    full.add(g.id);
		}
	    }
	}
	int coops = 0;
	for(Target x : ret)
	    if(x.coop) coops++;
	ctx.log("Feed: %d consumer trough(s) and %d chicken coop(s) need swill", ret.size() - coops, coops);
	return(ret);
    }

    /** Compost bins whose bar isn't at the top. */
    private List<Target> bins(BotContext ctx, List<Areas.Area> composts) {
	List<Target> ret = new ArrayList<>();
	for(Areas.Area a : composts) {
	    ctx.check();
	    Area t = ctx.arrive(a);
	    for(Gob g : ctx.gobs(BotContext.inarea(t).and(BotContext.named(BIN)).and(x -> !full.contains(x.id)))) {
		/* Full by its look (learned; the set number 31 until the looks are confirmed): no need to open it. */
		if(Swill.fullbylook(g, BINFULL)) {
		    full.add(g.id);
		    ctx.note("Compost bin at %s: full by its look (marker %d)", g.rc, BotContext.marker(g));
		    continue;
		}
		long mk = BotContext.marker(g);
		Window w = Swill.openwnd(ctx, g, BINWND);
		if(w == null) {
		    ctx.log("Feed: the compost bin at %s didn't open", g.rc);
		    continue;
		}
		ctx.waitfor(() -> fill(ctx, w) >= 0, 2000);
		double f = fill(ctx, w);
		ctx.closewindow(w);
		ctx.sleep(300);
		if(mk == BotContext.marker(g))
		    Swill.learnlevel(g, mk, f);
		ctx.note("Compost bin at %s: %.0f%% full", g.rc, f * 100);
		if((f >= 0) && (f < 0.99))
		    ret.add(new Target(a.id, g.id, g.rc, 1));
	    }
	}
	return(ret);
    }

    /** The first fill bar's level in window w (0-1), or -1. */
    static double fill(BotContext ctx, Window w) {
	synchronized(ctx.ui) {
	    for(LayerMeter m : w.children(LayerMeter.class))
		return(m.fill());
	}
	return(-1);
    }

    /**
     * Is a chicken coop's fodder full by its marker? The owner checked 3
     * (fodder and water full) and 2 (fodder full, no water); Nurgling reads
     * the marker as flags, fodder full adding 2, water full adding 1.
     */
    /** Walks to a clear side of g (not behind a neighbouring trough; owner: troughs side by side). */
    static void clearside(BotContext ctx, Gob g) {
	Coord2d me = ctx.mypos();
	double a0 = (me == null) ? 0 : Math.atan2(me.y - g.rc.y, me.x - g.rc.x);
	double self = Math.max(BotContext.radius(g), 4.0);
	for(Coord2d s : Swill.standspots(ctx, g.rc, self, self + GobBox.PLAYERHALF + 2.0, g.id, a0)) {
	    if(ctx.walk(s, BotContext.SIDETOL))
		return;
	}
	ctx.approach(g, 1.0 * MCache.tilesz.x);
    }

    /** Is a chicken coop's water full by its marker (flag 1)? */
    static boolean coopwatered(Gob g) {
	long m = BotContext.marker(g);
	return((m >= 0) && ((m & COOPWATER) != 0));
    }

    static boolean coopfed(Gob g) {
	long m = BotContext.marker(g);
	return((m >= 0) && ((m & COOPFOOD) != 0));
    }

    static final String WELL = GameFacts.s("obj.well"), BARRELWND = GameFacts.s("win.barrel");
    /** Well markers (owner): 2 = ready, 1 = filling the barrel held against it. */
    static final long WELLREADY = GameFacts.i("mark.well.ready"), WELLFILLING = GameFacts.i("mark.well.filling");

    /** Does a barrel hold water? Its contents plaque (overlay) names it. */
    static boolean watery(Gob b) {
	String c = Barrels.contents(b);
	return((c != null) && c.toLowerCase().contains("water"));
    }

    /**
     * Water for the chicken coops in the consumer areas (owner's design):
     *  1. coops at marker 3 have water (owner checked); the others are
     *     opened and their Drink bar read; those not full are logged;
     *  2. at the Water source area: the barrel there is emptied first if it
     *     holds anything but water (its window's Empty), lifted, and held
     *     against the well: the well's marker goes from 2 to 1 while it
     *     fills the barrel and back to 2 when done (owner); the barrel then
     *     shows a water plaque;
     *  3. it is carried to the coops and poured into each (right-click);
     *     the plaque still there after a pour means the coop took all it
     *     could (full); gone means the barrel is empty: back to the well,
     *     then on with the coops left;
     *  4. the barrel goes back where it stood, facing the same way.
     */
    private void water(BotContext ctx, List<Areas.Area> consumers) {
	Areas.Area wa = null;
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has("water", null))
		wa = a;
	}
	if(wa == null) {
	    ctx.log("Feed: no Water source area (Bots > Areas); the coops get no water");
	    return;
	}
	/* 1: which coops need water. */
	List<Target> need = new ArrayList<>();
	for(Areas.Area a : consumers) {
	    ctx.check();
	    if(surveyed.contains(a.id) && !coopareas.contains(a.id))
		continue;
	    Area t = ctx.arrive(a);
	    for(Gob g : ctx.gobs(BotContext.inarea(t).and(BotContext.named(COOP)))) {
		if(BotContext.marker(g) == (COOPFOOD | COOPWATER)) {
		    ctx.note("Chicken coop at %s in %s: water full (marker 3)", g.rc, a.name);
		    continue;
		}
		Window w = Swill.openwnd(ctx, g, COOPWND);
		if(w == null) {
		    ctx.log("Feed: the chicken coop at %s didn't open", g.rc);
		    continue;
		}
		ctx.waitfor(() -> bar(ctx, w, GameFacts.s("bar.drink")) >= 0, 2000);
		double d = bar(ctx, w, GameFacts.s("bar.drink"));
		ctx.closewindow(w);
		ctx.sleep(300);
		ctx.note("Chicken coop at %s in %s: water %s", g.rc, a.name, (d < 0) ? "unreadable" : String.format("%.0f%%", d * 100));
		if((d >= 0) && (d < 0.99)) {
		    Target c = new Target(a.id, g.id, g.rc, 1);
		    c.coop = true;
		    need.add(c);
		}
	    }
	}
	if(need.isEmpty()) {
	    ctx.log("Feed: every chicken coop has water");
	    return;
	}
	List<String> which = new ArrayList<>();
	for(Target t : need)
	    which.add(ctx.areas.get(t.area).name + " at " + t.rc);
	ctx.log("Feed: %d chicken coop(s) need water: %s", need.size(), String.join(", ", which));

	/* 2-4. */
	Area wt = ctx.arrive(wa);
	Gob barrel = ctx.nearest(Barrels.inarea(ctx, wt));
	Gob well = ctx.nearest(ctx.gobs(BotContext.inarea(wt).and(BotContext.named(WELL))));
	if((barrel == null) || (well == null)) {
	    ctx.log("Feed: the Water source area %s needs a well and a barrel; the coops get no water", wa.name);
	    return;
	}
	long bid = barrel.id, wid = well.id;
	Coord2d bpos = barrel.rc;
	double bang = barrel.a;
	try {
	    for(int trip = 1; (trip <= 40) && open(need); trip++) {
		ctx.check();
		ctx.arrive(wa);
		Gob b = byid(ctx, bid), wl = byid(ctx, wid);
		if((b == null) || (wl == null))
		    throw(new IllegalStateException("The barrel or the well is gone from " + wa.name));
		if(!watery(b)) {
		    /* Anything else in it is emptied first (owner). */
		    if(Barrels.filled(b)) {
			ctx.log("Feed: emptying the barrel in %s first (it holds %s)", wa.name, Barrels.contents(b));
			if(!Swill.emptywindow(ctx, b, BARRELWND) || !ctx.waitfor(() -> !Barrels.filled(b), 10000))
			    throw(new IllegalStateException("Couldn't empty the barrel in " + wa.name));
		    }
		    if(!Swill.lift(ctx, b))
			throw(new IllegalStateException("Couldn't lift the barrel"));
		    if(!ctx.reach(wl))
			ctx.note("Couldn't walk next to the well; right-clicking it so the game walks there");
		    if(!ctx.waitfor(() -> BotContext.marker(wl) == WELLREADY, 5000))
			ctx.log("Feed: the well's marker is %d, not 2 (ready); trying anyway", BotContext.marker(wl));
		    ctx.rclick(wl);
		    /* 2 -> 1 while filling, back to 2 when done (owner). */
		    boolean began = ctx.waitfor(() -> BotContext.marker(wl) == WELLFILLING, 8000);
		    if(began)
			ctx.waitfor(() -> BotContext.marker(wl) == WELLREADY, 120000);
		    ctx.waitfor(() -> watery(b), 3000);
		    if(!watery(b)) {
			ctx.log("Feed: the barrel got no water at the well (contents: %s); stopping the water run", Barrels.contents(b));
			break;
		    }
		    ctx.note("The barrel is full of water (%s)", Barrels.contents(b));
		} else {
		    ctx.note("The barrel still holds water; taking that first");
		    if(!Swill.lift(ctx, b))
			throw(new IllegalStateException("Couldn't lift the barrel"));
		}
		/* Pour into the coops, nearest first. */
		List<Target> order = new ArrayList<>();
		for(Target t : need) {
		    if(t.need > 0.5)
			order.add(t);
		}
		Coord2d me = ctx.mypos();
		if(me != null)
		    order.sort(Comparator.comparingDouble(t -> t.rc.dist(me)));
		for(Target t : order) {
		    ctx.check();
		    Areas.Area a = ctx.areas.get(t.area);
		    ctx.arrive(a);
		    Gob g = byid(ctx, t.id);
		    if(g == null) {
			ctx.log("Feed: the chicken coop at %s is gone", t.rc);
			t.need = 0;
			continue;
		    }
		    boolean near = ctx.reach(g);
		    if(!near)
			ctx.note("Couldn't walk next to the chicken coop at %s; right-clicking it so the game walks there", g.rc);
		    ctx.rclick(g);
		    ctx.sleep(1500);
		    ctx.waitidle(near ? 5000 : 20000);
		    /* The plaque gone: the barrel ran dry here; this coop may
		     * want more, so it stays on the list. Still there: the coop
		     * took all it could. */
		    if(ctx.waitfor(() -> !watery(b), 1500)) {
			if(BotContext.marker(g) == (COOPFOOD | COOPWATER))
			    t.need = 0;
			ctx.note("Watered the chicken coop at %s; the barrel is empty now, going back to the well", g.rc);
			break;
		    }
		    /* Owner (2026-12-04): ticked off only when the coop's own marker
		     * says water full (flag 1; 3 = fodder and water full), not because
		     * water is left in the barrel: the pour may not have happened.
		     * Not full: walk up and pour again, twice; else next round. */
		    for(int tries = 0; tries < 2; tries++) {
			if(ctx.waitfor(() -> coopwatered(g), 2000))
			    break;
			if(!watery(b))
			    break;
			ctx.note("The chicken coop at %s isn't full of water yet (marker %d); pouring again", g.rc, BotContext.marker(g));
			clearside(ctx, g);
			ctx.rclick(g);
			ctx.sleep(1500);
			ctx.waitidle(8000);
		    }
		    if(coopwatered(g)) {
			t.need = 0;
			wateredcoops++;
			ctx.note("Watered the chicken coop at %s; it reads water full (marker %d)", g.rc, BotContext.marker(g));
		    } else if(!watery(b)) {
			ctx.note("Watered the chicken coop at %s; the barrel is empty now, going back to the well", g.rc);
			break;
		    } else {
			ctx.log("Feed: the chicken coop at %s didn't take water (marker %d); trying it again next round", g.rc, BotContext.marker(g));
		    }
		}
		ctx.arrive(wa);
		Gob back = byid(ctx, bid);
		if((back == null) || !Swill.putdown(ctx, back, bpos, bang))
		    throw(new IllegalStateException("Couldn't put the barrel back down (it may still be carried)"));
	    }
	} finally {
	    Gob b = byid(ctx, bid);
	    if(BotContext.carried(b)) {
		try {
		    ctx.arrive(wa);
		    Swill.putdown(ctx, b, bpos, bang);
		} catch(RuntimeException e) {
		    ctx.log("Feed: couldn't put the barrel back (%s)", e.getMessage());
		}
	    }
	}
	List<String> left = new ArrayList<>();
	for(Target t : need) {
	    if(t.need > 0.5)
		left.add(ctx.areas.get(t.area).name + " at " + t.rc);
	}
	ctx.log(left.isEmpty() ? "Feed: every chicken coop that needed water got it" : "Feed: coops still short of water: " + String.join(", ", left));
    }

    private static Gob byid(BotContext ctx, long id) {
	List<Gob> g = ctx.gobs(x -> x.id == id);
	return(g.isEmpty() ? null : g.get(0));
    }

    /** A chicken coop window's Fodder bar (0-1), found by its name; -1 if not there. */
    static double fodder(BotContext ctx, Window w) {
	return(bar(ctx, w, GameFacts.s("bar.fodder")));
    }

    /** A coop window's bar whose name has name in it ("fodder", "drink"), 0-1; -1 if not there. */
    static double bar(BotContext ctx, Window w, String name) {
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

    /** Litres in all the Swill area's cisterns. */
    private double stored(BotContext ctx) {
	Area st = ctx.arrive(sa);
	List<Swill.Cistern> cs0 = Swill.survey(ctx, st);
	if(firstread == null)
	    firstread = cs0;
	double n = 0;
	for(Swill.Cistern c : cs0)
	    n += c.litres;
	return(n);
    }

    /**
     * One trip: at the Swill area the trough stands at its spot; read it.
     * Still holding swill: carry that. Empty: lift it and fill it at the
     * lowest-quality cistern with swill in it. Then pour into the targets
     * in turn until it is (by our count) dry, and put it back at its spot.
     * Bins: each not-full bin is visited once (how much a bin takes isn't
     * known in litres). False if there was no swill to be had.
     */
    private boolean trip(BotContext ctx, List<Target> targets, boolean bins) {
	Area st = ctx.arrive(sa);
	Gob tr = trough(ctx);
	if(tr == null)
	    throw(new IllegalStateException("The swill trough is gone from " + sa.name));
	double[] lq = Swill.readtrough(ctx, tr);
	double carried = (lq == null) ? 0 : lq[0];
	if(carried >= 1) {
	    ctx.note("The trough still holds %.0f l; taking that first", carried);
	    if(!Swill.lift(ctx, tr))
		throw(new IllegalStateException("Couldn't lift the trough"));
	} else {
	    Swill.Cistern from = null;
	    List<Swill.Cistern> cs0 = Swill.survey(ctx, st);
	    if(firstread == null)
		firstread = cs0;
	    for(Swill.Cistern c : cs0) {
		if((c.litres >= 1) && ((from == null) || (c.q < from.q)))
		    from = c;
	    }
	    if(from == null)
		return(false);
	    ctx.log("Feed: filling the trough from the cistern at %s (%s)", from.g.rc, from);
	    if(!Swill.lift(ctx, tr))
		throw(new IllegalStateException("Couldn't lift the trough"));
	    if(!ctx.approach(from.g, 1.5 * MCache.tilesz.x))
		throw(new IllegalStateException("Can't get to the cistern at " + from.g.rc));
	    ctx.rclick(from.g);
	    ctx.sleep(1500);
	    ctx.waitidle(5000);
	    /* Marker 0 = empty (owner): the cistern gave nothing. */
	    Gob ct = trough(ctx);
	    if((ct != null) && !ctx.waitfor(() -> BotContext.marker(ct) != 0, 3000)) {
		ctx.log("Feed: the trough is still empty after the cistern at %s; putting it back", from.g.rc);
		ctx.arrive(sa);
		if(!Swill.putdown(ctx, ct, tpos, tang))
		    throw(new IllegalStateException("Couldn't put the trough back down (it may still be carried)"));
		return(false);
	    }
	    carried = Math.min(Swill.TROUGHFULL_L, from.litres);
	}

	/* Pour, nearest area first. */
	Set<Long> poured = new HashSet<>();
	List<Target> order = new ArrayList<>();
	for(Target t : targets) {
	    if(t.need > 0.5)
		order.add(t);
	}
	Coord2d me = ctx.mypos();
	if(me != null)
	    order.sort(Comparator.comparingInt((Target t) -> t.coop ? 1 : 0).thenComparingDouble(t -> t.rc.dist(me)));
	for(Target t : order) {
	    ctx.check();
	    if(carried < 0.5)
		break;
	    Areas.Area a = ctx.areas.get(t.area);
	    ctx.arrive(a);
	    List<Gob> gs = ctx.gobs(x -> x.id == t.id);
	    if(gs.isEmpty()) {
		ctx.log("Feed: the %s at %s in %s is gone", bins ? "compost bin" : "trough", t.rc, a.name);
		t.need = 0;
		continue;
	    }
	    Gob g = gs.get(0);
	    /* Our walk first; if it can't get there, the right-click makes the
	     * game walk the character up to it. */
	    boolean near = ctx.reach(g);
	    if(!near)
		ctx.note("Couldn't walk next to the %s at %s; right-clicking it so the game walks there", bins ? "compost bin" : (t.coop ? "chicken coop" : "trough"), g.rc);
	    ctx.rclick(g);
	    ctx.sleep(1500);
	    ctx.waitidle(near ? 5000 : 20000);
	    String what = bins ? "compost bin" : (t.coop ? "chicken coop" : "trough");
	    if(!bins && !t.coop) {
		/*
		 * Owner (2026-12-04): a feeding trough is ticked off only when its
		 * own marker reads full. Swill left in the carried trough with the
		 * target not full means the pour didn't happen (the second of two
		 * troughs side by side got nothing and was called full): walk up
		 * and pour again, twice; still not: read it again next round.
		 */
		for(int tries = 0; tries < 2; tries++) {
		    if(ctx.waitfor(() -> Swill.troughfull(g), 2000))
			break;
		    Gob ct0 = trough(ctx);
		    if((ct0 == null) || (BotContext.marker(ct0) == 0))
			break;	/* The carried trough ran dry: handled below. */
		    ctx.note("The trough at %s isn't full yet (marker %d); pouring again", g.rc, BotContext.marker(g));
		    clearside(ctx, g);
		    ctx.rclick(g);
		    ctx.sleep(1500);
		    ctx.waitidle(8000);
		}
		Gob ct = trough(ctx);
		boolean empty = (ct != null) && (BotContext.marker(ct) == 0);
		if(Swill.troughfull(g)) {
		    double x = Math.min(carried, t.need);
		    carried = empty ? 0 : Math.max(carried - x, 1);
		    t.need = 0;
		    full.add(t.id);
		    fedtroughs++;
		    ctx.note("Poured into the trough at %s; it looks full (marker %d)", g.rc, BotContext.marker(g));
		} else if(empty) {
		    carried = 0;
		    if(t.need <= 0.5)
			t.need = 1;	/* Not known to be full: read it again next round. */
		    ctx.note("Poured into the trough at %s; the carried trough is empty now, going back to refill", g.rc);
		} else {
		    if(t.need <= 0.5)
			t.need = 1;
		    ctx.log("Feed: the trough at %s didn't take swill (marker %d, not full); trying it again next round", g.rc, BotContext.marker(g));
		}
		if(empty)
		    break;
		continue;
	    }
	    /* Owner: the carried trough's marker is 0 when it is empty. Not 0
	     * after a pour: swill is left, so this one took all it could and
	     * is full. 0: the trough ran dry here; go back to refill, and this
	     * one may want more (read again next round). */
	    Gob ct = trough(ctx);
	    boolean empty = (ct != null) && (BotContext.marker(ct) == 0);
	    if(t.coop && !bins) {
		/* Owner: a coop's fodder is ticked off only when its own marker
		 * says fodder full (flag 2), not because swill is left in the
		 * carried trough. Not full: pour again, twice; else next round. */
		for(int tries = 0; tries < 2; tries++) {
		    if(ctx.waitfor(() -> coopfed(g), 2000))
			break;
		    Gob ct0 = trough(ctx);
		    if((ct0 == null) || (BotContext.marker(ct0) == 0))
			break;
		    ctx.note("The chicken coop at %s isn't fodder-full yet (marker %d); pouring again", g.rc, BotContext.marker(g));
		    clearside(ctx, g);
		    ctx.rclick(g);
		    ctx.sleep(1500);
		    ctx.waitidle(8000);
		}
		Gob ctc = trough(ctx);
		boolean dry = (ctc != null) && (BotContext.marker(ctc) == 0);
		poured.add(t.id);
		if(coopfed(g)) {
		    t.need = 0;
		    full.add(t.id);
		    if(!dry)
			carried = Math.max(carried, 1);
		    fedcoops++;
		    ctx.note("Poured into the chicken coop at %s; it reads fodder full (marker %d)", g.rc, BotContext.marker(g));
		} else if(dry) {
		    carried = 0;
		    ctx.note("Poured into the chicken coop at %s; the trough is empty now, going back to refill", g.rc);
		} else {
		    ctx.log("Feed: the chicken coop at %s didn't take swill (marker %d); trying it again next round", g.rc, BotContext.marker(g));
		}
		if(dry)
		    break;
		continue;
	    }
	    if(bins || t.coop) {
		t.need = 0;
		poured.add(t.id);
		if(bins)
		    fedbins++;
	    } else {
		double x = Math.min(carried, t.need);
		carried -= x;
		t.need -= x;
	    }
	    if(!empty) {
		t.need = 0;
		full.add(t.id);
		carried = Math.max(carried, 1);	/* Our count was low: there is still swill. */
		ctx.note("Poured into the %s at %s; swill left in the trough, so it is full", what, g.rc);
	    } else {
		carried = 0;
		ctx.note("Poured into the %s at %s; the trough is empty now (marker 0), going back to refill", what, g.rc);
		if(!bins && !t.coop && (t.need <= 0.5))
		    t.need = 1;	/* Not known to be full: read it again next round. */
		/* The trough ran dry, but a coop whose fodder flag came on is full anyway. */
		if(t.coop && ctx.waitfor(() -> coopfed(g), 1500)) {
		    full.add(t.id);
		    ctx.note("The chicken coop at %s shows its fodder full (marker %d)", g.rc, BotContext.marker(g));
		}
	    }
	}

	/* Back to its spot; what is left in it is read there next trip. */
	ctx.arrive(sa);
	Gob back = trough(ctx);
	if((back == null) || !Swill.putdown(ctx, back, tpos, tang))
	    throw(new IllegalStateException("Couldn't put the trough back down (it may still be carried)"));
	/* Swill still in the trough after the trip means every bin it was poured
	 * into took all it could. Coops are judged by their own marker instead
	 * (owner, 2026-12-04: fodder full only when it reads so). */
	if(bins && !poured.isEmpty()) {
	    double[] left = Swill.readtrough(ctx, back);
	    if((left != null) && (left[0] >= 1)) {
		full.addAll(poured);
		ctx.log("Feed: %.0f l came back in the trough, so the %d %s poured into this trip are full", left[0], poured.size(), bins ? "compost bin(s)" : "coop(s)");
	    }
	}
	return(true);
    }
}
