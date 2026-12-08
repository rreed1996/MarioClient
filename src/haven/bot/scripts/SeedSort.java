package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * Seed barrels sorted by quality (role seedsort). A stack goes into the
 * best barrel not better than it; better than all: an empty one, else the
 * top; worse than all: the lowest.
 */
public class SeedSort {
    public static final String ROLE = "seedsort";

    /* A barrel as last read: what it holds of the item (-1: something else), its quality (NaN: empty). */
    static class Bar {
	final Gob g;
	double amount = 0, q = Double.NaN;
	boolean other = false, full = false;
	Bar(Gob g) {this.g = g;}
	boolean empty() {return(!other && Double.isNaN(q));}
	public String toString() {return(empty() ? "empty" : other ? "other" : String.format("%.0f at q%.1f", amount, q));}
    }

    private static Window wnd(BotContext ctx) {return(ctx.window(GameFacts.s("win.barrel")));}

    /* Opens barrel b and reads it into r. False if it didn't open. */
    static boolean read(BotContext ctx, Bar r, String item) {
	Gob b = r.g;
	if(!Barrels.filled(b)) {
	    r.amount = 0; r.q = Double.NaN; r.other = false;
	    return(true);
	}
	if(ctx.holding())
	    ctx.putback();
	if(!ctx.approach(b, 1.5 * MCache.tilesz.x))
	    return(false);
	ctx.rclick(b);
	if(!ctx.waitfor(() -> wnd(ctx) != null, 5000)) {
	    ctx.log("Seed sorting: the barrel at %s didn't open", b.rc);
	    return(false);
	}
	Window w = wnd(ctx);
	ctx.waitfor(() -> !ctx.texts(w).isEmpty() && (ctx.quality(w) >= 0), 2000);
	ctx.sleep(200);
	List<String> tx = ctx.texts(w);
	double amt = Surplus.barrelamount(tx, Surplus.itemtitle(item));
	if(amt < 0) {
	    String in = Barrels.contents(b);
	    if((in != null) && Surplus.barrelholds(in, item))
		amt = Surplus.firstnumber(tx);
	}
	if(amt < 0) {
	    r.other = true;
	} else {
	    r.other = false;
	    r.amount = amt;
	    double q = ctx.quality(w);
	    r.q = (q >= 0) ? q : Double.NaN;
	    if(q < 0)
		ctx.log("Seed sorting: no quality shown for the barrel at %s (%s)", b.rc, String.join(" / ", tx));
	}
	ctx.closewindow(w);
	ctx.sleep(300);
	return(true);
    }

    static List<Bar> survey(BotContext ctx, Area tiles, String item) {
	List<Bar> ret = new ArrayList<>();
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.check();
	    Bar r = new Bar(b);
	    if(read(ctx, r, item))
		ret.add(r);
	}
	StringBuilder sb = new StringBuilder();
	for(Bar r : ret)
	    sb.append((sb.length() > 0) ? "; " : "").append(r);
	ctx.log("Seed sorting: %d barrel(s): %s", ret.size(), sb);
	return(ret);
    }

    /* The barrel a stack of quality q goes into by the rule above, or null. */
    static Bar choose(List<Bar> bars, double q) {
	Bar top = null, low = null, below = null, empty = null;
	for(Bar r : bars) {
	    if(r.full || r.other)
		continue;
	    if(r.empty()) {
		if(empty == null) empty = r;
		continue;
	    }
	    if((top == null) || (r.q > top.q)) top = r;
	    if((low == null) || (r.q < low.q)) low = r;
	    if((r.q <= q) && ((below == null) || (r.q > below.q))) below = r;
	}
	if(top == null)
	    return(empty);			/* Nothing in any barrel yet. */
	if((q > top.q) && (empty != null))
	    return(empty);			/* Better than all: a new top. */
	if(below != null)
	    return(below);			/* Best not better than the stack (the top if better than all). */
	return(low);				/* Worse than all. */
    }

    /*
     * Whether pouring the stacks one by one would send them all to barrel r.
     * Simulated on copies of the barrels.
     */
    static boolean sametarget(List<Bar> bars, List<WItem> todo, Bar r) {
	List<Bar> sim = new ArrayList<>();
	Bar mine = null;
	for(Bar b : bars) {
	    Bar c = new Bar(b.g);
	    c.amount = b.amount; c.q = b.q; c.other = b.other; c.full = b.full;
	    sim.add(c);
	    if(b == r)
		mine = c;
	}
	if(mine == null)
	    return(false);
	for(WItem w : todo) {
	    double q = BotContext.q(w);
	    if(q < 0)
		return(false);
	    if(choose(sim, q) != mine)
		return(false);
	    double u = Math.max(1, BotContext.units(w));
	    mine.q = Double.isNaN(mine.q) ? q : ((mine.q * mine.amount) + (q * u)) / (mine.amount + u);
	    mine.amount += u;
	}
	return(true);
    }

    /*
     * Pours the carried items matching what (one seed kind: the area's
     * crop) into the area's barrels by the rule. Returns how many stacks
     * are left (no barrel would take them).
     */
    public static int put(BotContext ctx, Area tiles, Predicate<WItem> what) {
	List<WItem> mine = stacks(ctx, what);
	if(mine.isEmpty())
	    return(0);
	String item = BotContext.itemname(mine.get(0));
	Predicate<WItem> kind = w -> what.test(w) && item.equals(BotContext.itemname(w));
	List<Bar> bars = survey(ctx, tiles, item);
	/*
	 * All stacks of one quality, or all bound for the same barrel: one
	 * Shift+Ctrl pour. Otherwise one stack at a time, fewest-stack qualities
	 * first, until one quality is left. After a single pour the barrel's
	 * amount and quality are computed, not re-read.
	 */
	for(int i = 0; i < 200; i++) {
	    ctx.check();
	    List<WItem> todo = stacks(ctx, kind);
	    if(todo.isEmpty())
		break;
	    todo.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed());
	    /* Stacks by quality (to a tenth, as shown). */
	    Map<Double, List<WItem>> byq = new TreeMap<>();
	    for(WItem w : todo)
		byq.computeIfAbsent(Math.round(BotContext.q(w) * 10) / 10.0, k -> new ArrayList<>()).add(w);
	    WItem best = todo.get(0);
	    Bar top = choose(bars, BotContext.q(best));
	    if(top == null) {
		ctx.log("Seed sorting: no barrel left with room for %s (%d stack(s) stay)", Inv.shortname(item), todo.size());
		break;
	    }
	    /* Shift+Ctrl pours every copy, so only when all carried copies are to go in. */
	    boolean allin = true;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(item.equals(BotContext.itemname(w)) && !kind.test(w))
		    allin = false;
	    }
	    if(allin && ((byq.size() == 1) || sametarget(bars, todo, top))) {
		pourall(ctx, top, best, kind, item, todo.size(), byq);
		continue;
	    }
	    /* The quality with the fewest stacks (ties: the lower quality) goes first, one stack. */
	    List<WItem> few = null;
	    for(List<WItem> g : byq.values()) {
		if((few == null) || (g.size() < few.size()))
		    few = g;
	    }
	    WItem s = few.get(0);
	    double q = BotContext.q(s);
	    Bar r = choose(bars, q);
	    if(r == null) {
		ctx.log("Seed sorting: no barrel left with room for %s (%d stack(s) stay)", Inv.shortname(item), todo.size());
		break;
	    }
	    pourone(ctx, r, s, item);
	}
	return(stacks(ctx, what).size());
    }

    /* Pours the held stack into r and updates r's amount and quality. */
    private static void pourone(BotContext ctx, Bar r, WItem s, String item) {
	double q = BotContext.q(s), u = Math.max(1, BotContext.units(s));
	ctx.note("Pouring %s q%.1f into the barrel at %s (%s)", Inv.shortname(item), q, r.g.rc, r);
	if(!ctx.approach(r.g, 1.5 * MCache.tilesz.x)) {
	    r.full = true;	/* Unreachable: not used this time. */
	    return;
	}
	ctx.take(s);
	if(!ctx.waitfor(ctx::holding, 3000))
	    return;
	ctx.itemactgob(r.g, 0);
	/* All of it went in, or what is left stays on the cursor (full). */
	ctx.waitfor(() -> !ctx.holding(), 3000);
	ctx.sleep(300);
	if(ctx.holding()) {
	    r.full = true;
	    ctx.putback();
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    read(ctx, r, item);
	    return;
	}
	r.q = (r.empty() || (r.amount <= 0)) ? q : ((r.q * r.amount) + (q * u)) / (r.amount + u);
	r.amount += u;
	r.other = false;
    }

    /* Every carried stack of the kind into r with one Shift+Ctrl pour; false if nothing went in. */
    private static boolean pourall(BotContext ctx, Bar r, WItem s, Predicate<WItem> kind, String item, int n0, Map<Double, List<WItem>> byq) {
	double lo = Collections.min(byq.keySet()), hi = Collections.max(byq.keySet());
	ctx.note("Pouring all %d stacks of %s (%s) into the barrel at %s (%s) at once", n0, Inv.shortname(item),
		 (lo == hi) ? String.format("q%.1f", hi) : String.format("q%.1f-q%.1f", lo, hi), r.g.rc, r);
	if(!ctx.approach(r.g, 1.5 * MCache.tilesz.x)) {
	    r.full = true;
	    return(false);
	}
	/* Shift+Ctrl into an EMPTY barrel pours
	 * only the held stack; into one already holding the seed, every stack.
	 * So an empty barrel gets the first stack, and the next round (it now
	 * holds seeds) pours the rest; it is not full for having left some. */
	boolean wasempty = r.empty() || (r.amount <= 0);
	ctx.take(s);
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(false);
	ctx.itemactgob(r.g, UI.MOD_SHIFT | UI.MOD_CTRL);
	Barrels.settle(ctx, kind);
	if(ctx.holding()) {
	    /* Still on the cursor: try once more, then treat the barrel as full. */
	    ctx.itemactgob(r.g, 0);
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    ctx.sleep(300);
	    if(ctx.holding()) {
		r.full = true;
		ctx.putback();
		ctx.waitfor(() -> !ctx.holding(), 3000);
	    }
	}
	int n1 = stacks(ctx, kind).size();
	if((n1 > 0) && !(wasempty && (n1 < n0) && !r.full))
	    r.full = true;	/* It stopped taking them: full; the rest goes on by the rule. */
	read(ctx, r, item);
	if(n1 >= n0) {
	    ctx.log("Seed sorting: the barrel at %s took nothing; trying the others", r.g.rc);
	    return(false);
	}
	return(true);
    }

    /*
     * Takes count (as many as fit if <= 0) of the item from the area's top
     * barrel (best) or lowest barrel, then the next, into the inventory.
     * Returns how many were gained.
     */
    public static int take(BotContext ctx, Area tiles, Predicate<WItem> want, String item, int count, boolean best) {
	List<Bar> bars = survey(ctx, tiles, item);
	List<Gob> order = new ArrayList<>();
	bars.removeIf(r -> r.other || r.empty());
	bars.sort(Comparator.comparingDouble((Bar r) -> r.q));
	if(best)
	    Collections.reverse(bars);
	for(Bar r : bars)
	    order.add(r.g);
	if(!bars.isEmpty())
	    ctx.log("Seed sorting: taking from the %s barrel first (q%.1f)", best ? "top" : "lowest", bars.get(0).q);
	return(Barrels.take(ctx, tiles, want, count, order));
    }

    private static List<WItem> stacks(BotContext ctx, Predicate<WItem> what) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w) && Barrels.bulk(w))
		ret.add(w);
	}
	return(ret);
    }


    /* The area's keep amount for item (the Put entry's keep), 0 if none. */
    public static int keep(Areas.Area a, String item) {
	int n = 0;
	for(String e : a.put) {
	    if(Areas.matchpat(Areas.itempat(e), item))
		n += Areas.keep(e);
	}
	return(n);
    }

    /*
     * Which stacks belong in the chests: the best ({quality, units, 1 if in a
     * chest}) until keep units are covered, chest stacks first among equals.
     * Returns {cut quality, chest stacks at the cut that move out, carried
     * stacks at the cut that go in}. Cut NEGATIVE_INFINITY: all of them fit.
     */
    static double[] bestplan(List<double[]> stacks, int keep) {
	List<double[]> l = new ArrayList<>(stacks);
	l.sort((x, y) -> (x[0] != y[0]) ? Double.compare(y[0], x[0]) : Double.compare(y[2], x[2]));
	int n = 0, k = -1;
	for(int i = 0; i < l.size(); i++) {
	    n += (int)l.get(i)[1];
	    if(n >= keep) {
		k = i;
		break;
	    }
	}
	if(k < 0)
	    return(new double[] {Double.NEGATIVE_INFINITY, 0, 0});
	double cut = l.get(k)[0];
	int out = 0, in = 0;
	for(int i = 0; i < l.size(); i++) {
	    if(l.get(i)[0] != cut)
		continue;
	    if((i > k) && (l.get(i)[2] > 0))
		out++;
	    if((i <= k) && (l.get(i)[2] == 0))
		in++;
	}
	return(new double[] {cut, out, in});
    }

    /*
     * Chests in a seed sorting area hold the best seeds, up to the area's
     * keep amount, a stack per square: the lowest chest stacks move out to
     * make room for better carried ones. What isn't for the chests is left
     * carried, for the barrels.
     */
    public static void putchests(BotContext ctx, Areas.Area a, Area tiles, Predicate<WItem> what) {
	try(Timing.Span t = Timing.begin("storing the best seeds in chests")) {
	    putchests0(ctx, a, tiles, what);
	}
    }

    private static void putchests0(BotContext ctx, Areas.Area a, Area tiles, Predicate<WItem> what) {
	List<WItem> mine = stacks(ctx, what);
	if(mine.isEmpty())
	    return;
	String item = BotContext.itemname(mine.get(0));
	int keep = keep(a, item);
	if(keep <= 0)
	    return;
	Predicate<WItem> kind = w -> what.test(w) && item.equals(BotContext.itemname(w));
	Map<Long, List<double[]>> seen = Surplus.survey(ctx, tiles, w -> item.equals(BotContext.itemname(w)));
	List<double[]> pool = new ArrayList<>();
	int inchests = 0;
	for(List<double[]> l : seen.values()) {
	    for(double[] st : l) {
		pool.add(new double[] {st[0], st[1], 1});
		inchests += (int)st[1];
	    }
	}
	for(WItem w : stacks(ctx, kind))
	    pool.add(new double[] {BotContext.q(w), Math.max(1, BotContext.units(w)), 0});
	double[] plan = bestplan(pool, keep);
	double cut = plan[0];
	int atcut = (int)plan[1];
	int out = atcut;
	for(double[] st : pool) {
	    if((st[2] > 0) && (st[0] < cut))
		out++;
	}
	/* Of the carried stacks at the cut, only as many as the plan has room for go in. */
	Set<WItem> atin = Collections.newSetFromMap(new IdentityHashMap<>());
	for(WItem w : stacks(ctx, kind)) {
	    if((atin.size() < (int)plan[2]) && (BotContext.q(w) == cut))
		atin.add(w);
	}
	/* By name: stacks taken from a chest are new items. */
	Predicate<WItem> isit = w -> item.equals(BotContext.itemname(w));
	Predicate<WItem> best = w -> isit.test(w) && ((BotContext.q(w) > cut) || atin.contains(w));
	Predicate<WItem> low = w -> isit.test(w) && !best.test(w);
	/* Chest stacks only move out to make room for better carried ones. */
	if(Inv.units(ctx, best) <= 0)
	    out = 0;
	if(Double.isInfinite(cut))
	    ctx.log("Seed sorting: the chests keep the best %d %s; they hold %d, and all carried fit", keep, Inv.shortname(item), inchests);
	else
	    ctx.log("Seed sorting: the chests keep the best %d %s (q%.1f and up); they hold %d, %d stack(s) there move to the barrels",
		    keep, Inv.shortname(item), cut, inchests, out);
	/* What isn't for the chests goes to the barrels first, to make room to swap. */
	if(Inv.units(ctx, low) > 0)
	    put(ctx, tiles, low);
	Predicate<WItem> below = w -> item.equals(BotContext.itemname(w)) && (BotContext.q(w) < cut);
	Predicate<WItem> at = w -> item.equals(BotContext.itemname(w)) && (BotContext.q(w) == cut);
	int[] atleft = {atcut};
	for(int round = 0; (round < 20) && (out > 0) && (Inv.units(ctx, best) > 0); round++) {
	    ctx.check();
	    int s0 = stacks(ctx, low).size();
	    Surplus.fromcontainers(ctx, tiles, below, () -> 1000000, null, false);
	    if(atleft[0] > 0) {
		int a0 = stacks(ctx, at).size();
		Surplus.fromcontainers(ctx, tiles, at, () -> atleft[0] - (stacks(ctx, at).size() - a0), null, false);
		atleft[0] -= stacks(ctx, at).size() - a0;
	    }
	    int taken = stacks(ctx, low).size() - s0;
	    if(taken <= 0)
		break;
	    out -= taken;
	    Storing.deposit(ctx, tiles, best, Storing.DEFCONTAINERS, null);
	    put(ctx, tiles, low);
	}
	if(Inv.units(ctx, best) > 0)
	    Storing.deposit(ctx, tiles, best, Storing.DEFCONTAINERS, null);
	/* Chest stacks taken out and not yet poured go to the barrels too. */
	if(Inv.units(ctx, low) > 0)
	    put(ctx, tiles, low);
    }
}
