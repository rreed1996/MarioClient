package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * Quality-sorted seed barrels (owner's design, CROPS.md): an area with the
 * role "seedsort" (Bulk seed sorting) holding one crop's seeds (its Put and
 * Take lists) in several barrels kept apart by quality, since a barrel
 * averages what is poured into it.
 *
 * Storing: every barrel is opened and read (what it holds, how much, its
 * quality); then each carried stack, best first, is poured on its own
 * (held, plain right-click on the barrel) into:
 *  - the best barrel that is not better than the stack (raises it, never
 *    lowers a better one);
 *  - better than every barrel: an empty barrel (a new top), else the top;
 *  - worse than every barrel: the lowest one.
 * A barrel that takes only part of a stack is full; the rest goes on by
 * the same rule. The barrel is read again after each pour.
 * Taking: from the top barrel (replanting) or the lowest (swill).
 */
public class SeedSort {
    public static final String ROLE = "seedsort";

    /** A barrel as last read: what it holds of the item (-1: something else), its quality (NaN: empty). */
    static class Bar {
	final Gob g;
	double amount = 0, q = Double.NaN;
	boolean other = false, full = false;
	Bar(Gob g) {this.g = g;}
	boolean empty() {return(!other && Double.isNaN(q));}
	public String toString() {return(empty() ? "empty" : other ? "other" : String.format("%.0f at q%.1f", amount, q));}
    }

    private static Window wnd(BotContext ctx) {return(ctx.window("Barrel"));}

    /** Opens barrel b and reads it into r. False if it didn't open. */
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
	double amt = SwillBot.barrelamount(tx, SwillBot.itemtitle(item));
	if(amt < 0) {
	    String in = Barrels.contents(b);
	    if((in != null) && SwillBot.barrelholds(in, item))
		amt = SwillBot.firstnumber(tx);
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

    /** The barrel a stack of quality q goes into by the owner's rule, or null. */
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

    /**
     * Would pouring the stacks one by one, best first, by the rule, send
     * every one of them to barrel r? Played out on copies of the barrels,
     * each pour changing its barrel's amount and quality (a barrel
     * averages what is poured in), so the result is exactly what stack by
     * stack would do, as far as room goes.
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

    /**
     * Pours the carried items matching what (one seed kind: the area's
     * crop) into the area's barrels by the rule. Returns how many stacks
     * are left (no barrel would take them).
     */
    public static int put(BotContext ctx, Area tiles, Predicate<WItem> what) {
	List<WItem> mine = stacks(ctx, what);
	if(mine.isEmpty())
	    return(0);
	String item = BotContext.itemname(mine.get(0));
	List<Bar> bars = survey(ctx, tiles, item);
	for(int i = 0; i < 200; i++) {
	    ctx.check();
	    List<WItem> todo = stacks(ctx, w -> what.test(w) && item.equals(BotContext.itemname(w)));
	    if(todo.isEmpty())
		break;
	    todo.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed());
	    WItem s = todo.get(0);
	    double q = BotContext.q(s);
	    Bar r = choose(bars, q);
	    if(r == null) {
		ctx.log("Seed sorting: no barrel left with room for %s (%d stack(s) stay)", short_(item), todo.size());
		break;
	    }
	    if(!ctx.approach(r.g, 1.5 * MCache.tilesz.x)) {
		r.full = true;	/* Unreachable: not used this time. */
		continue;
	    }
	    /* Owner: when stack by stack would send every carried stack to this
	     * same barrel, one Shift+Ctrl pour puts them all in (a 6480-seed
	     * wheat harvest took 3.5 minutes of single pours). */
	    if((todo.size() > 1) && sametarget(bars, todo, r)) {
		Predicate<WItem> kind = w -> what.test(w) && item.equals(BotContext.itemname(w));
		int n0 = stacks(ctx, kind).size();
		ctx.note("Pouring all %d stacks of %s (q%.1f-q%.1f) into the barrel at %s (%s) at once",
			 n0, short_(item), BotContext.q(todo.get(todo.size() - 1)), q, r.g.rc, r);
		ctx.take(s);
		if(!ctx.waitfor(ctx::holding, 3000))
		    continue;
		ctx.itemactgob(r.g, UI.MOD_SHIFT | UI.MOD_CTRL);
		Barrels.settle(ctx, kind);
		if(ctx.holding()) {
		    /* What the held stack left: the barrel is full. */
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
		if(n1 > 0)
		    r.full = true;	/* It stopped taking them: full; the rest goes on by the rule. */
		read(ctx, r, item);
		if(n1 >= n0)
		    ctx.log("Seed sorting: the barrel at %s took nothing; trying the others", r.g.rc);
		continue;
	    }
	    ctx.note("Pouring %s q%.1f into the barrel at %s (%s)", short_(item), q, r.g.rc, r);
	    ctx.take(s);
	    if(!ctx.waitfor(ctx::holding, 3000))
		continue;
	    ctx.itemactgob(r.g, 0);
	    /* All of it went in, or what is left stays on the cursor (full). */
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    ctx.sleep(500);
	    if(ctx.holding()) {
		r.full = true;
		ctx.putback();
		ctx.waitfor(() -> !ctx.holding(), 3000);
	    }
	    read(ctx, r, item);
	}
	return(stacks(ctx, what).size());
    }

    /**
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

    private static String short_(String nm) {
	return(nm.substring(nm.lastIndexOf('/') + 1));
    }
}
