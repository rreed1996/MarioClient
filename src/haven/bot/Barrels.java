package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/**
 * Barrels: where bulk items such as seeds are kept. They work differently
 * from chests (see CROPS.md, "Barrels"; mechanics from Nurgling's
 * TransferToBarrel and TakeFromBarrel):
 *
 *  - a barrel holds one kind of thing; one that holds something shows
 *    an extra overlay (its contents);
 *  - pouring in: hold the item and item-act on the barrel with Shift (the
 *    held stack), or with Shift+Ctrl (every matching stack at once);
 *  - taking out: Shift+Ctrl right-click with an empty hand takes as much
 *    as fits; to take an exact number, open the barrel and click its
 *    "Take" button once per item; anything left on the cursor goes back
 *    with a plain item-act on the barrel.
 *
 * Barrels average the quality of what is poured in with what is already
 * there, so they are for bulk only: quality-minded bots must not use them.
 *
 * Only bulk items (ones with an amount, like a stack of seeds) are tried,
 * since a barrel refuses anything else.
 */
public class Barrels {
    public static final String[] BARRELS = {GameFacts.s("obj.barrel")};

    /** Is this a bulk item (it carries an amount, like a stack of seeds)? */
    public static boolean bulk(WItem w) {
	try {
	    for(ItemInfo inf : w.item.info()) {
		if(inf instanceof GItem.Amount)
		    return(true);
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	}
	return(false);
    }

    /** What barrel b holds: its contents overlay's resource name (e.g. one with "milk" in it), or null. */
    public static String contents(Gob b) {
	synchronized(b) {
	    for(Gob.Overlay ol : b.ols) {
		if((ol.spr != null) && (ol.spr.res != null))
		    return(ol.spr.res.name);
	    }
	}
	return(null);
    }

    /** Does barrel b hold anything? */
    public static boolean filled(Gob b) {
	synchronized(b) {
	    for(Gob.Overlay ol : b.ols) {
		if((ol.spr != null) && (ol.spr.res != null))
		    return(true);
	    }
	}
	return(false);
    }

    public static List<Gob> inarea(BotContext ctx, Area a) {
	return(ctx.gobs(BotContext.inarea(a).and(BotContext.named(BARRELS))));
    }

    private static List<WItem> matching(BotContext ctx, Predicate<WItem> what) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w) && bulk(w))
		ret.add(w);
	}
	return(ret);
    }

    /**
     * Pours the matching bulk items of the main inventory into barrels in
     * area a (where the player already is), one kind at a time, nearest
     * barrel first. A barrel that refuses a kind (it holds another, or is
     * full) is skipped for that kind. Returns how many items are left.
     */
    public static int put(BotContext ctx, Area a, Predicate<WItem> what) {
	Set<String> refused = new HashSet<>();	/* barrel id + kind */
	Set<String> nowhere = new HashSet<>();	/* kinds no barrel here takes */
	while(true) {
	    ctx.check();
	    List<WItem> todo = matching(ctx, w -> what.test(w) && !nowhere.contains(BotContext.itemname(w)));
	    if(todo.isEmpty())
		return(matching(ctx, what).size());
	    String kind = BotContext.itemname(todo.get(0));
	    List<Gob> cands = new ArrayList<>();
	    for(Gob b : inarea(ctx, a)) {
		if(!refused.contains(b.id + " " + kind))
		    cands.add(b);
	    }
	    Gob b = ctx.nearest(cands);
	    if(b == null) {
		/* No barrel takes this kind: go on with the other kinds. */
		nowhere.add(kind);
		continue;
	    }
	    ctx.note("Pouring %s into the barrel at %s", kind, b.rc);
	    if(!ctx.approach(b, 1.5 * MCache.tilesz.x)) {
		refused.add(b.id + " " + kind);
		continue;
	    }
	    final String k = kind;
	    Predicate<WItem> same = w -> k.equals(BotContext.itemname(w)) && what.test(w);
	    int before = matching(ctx, same).size();
	    /* Hold one stack and Shift+Ctrl right-click the barrel: that pours
	     * every stack of that kind in at once (owner, for seeds). */
	    ctx.take(todo.get(0));
	    if(!ctx.waitfor(ctx::holding, 3000))
		continue;
	    /* Owner: Shift+Ctrl pours every copy of the kind, so only when all
	     * carried copies are to go in (none below a dump cut-off); else this
	     * stack alone, plainly. */
	    boolean allin = true;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(k.equals(BotContext.itemname(w)) && !what.test(w))
		    allin = false;
	    }
	    ctx.itemactgob(b, allin ? (UI.MOD_SHIFT | UI.MOD_CTRL) : 0);
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    settle(ctx, same);
	    if(ctx.holding()) {
		/* Full, or it holds something else: what didn't go in goes back. */
		ctx.putback();
		refused.add(b.id + " " + kind);
		continue;
	    }
	    /* Judge only once the pouring is over: checked too early, stacks
	     * still on their way in looked refused, and the last ones were left
	     * in the inventory (owner's flax run). */
	    settle(ctx, same);
	    if(matching(ctx, same).size() >= before)
		refused.add(b.id + " " + kind);
	}
    }

    /** Waits until the number of matching items stops changing (at most 6 s). */
    /** Waits until the matching carried items stop changing (a Shift+Ctrl pour goes on for a while). */
    public static void settle(BotContext ctx, Predicate<WItem> what) {
	int last = matching(ctx, what).size();
	long still = System.currentTimeMillis(), end = still + 6000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(150);
	    int n = matching(ctx, what).size();
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 800) {
		break;
	    }
	}
    }

    /** The open barrel window, or null. */
    private static Window barrelwnd(BotContext ctx) {
	synchronized(ctx.ui) {
	    for(Window w : ctx.gui.children(Window.class)) {
		if(GameFacts.s("win.barrel").equals(w.cap) && w.visible())
		    return(w);
	    }
	}
	return(null);
    }

    private static Button takebutton(BotContext ctx, Window w) {
	synchronized(ctx.ui) {
	    for(Button b : w.children(Button.class)) {
		if((b.text != null) && GameFacts.s("btn.take").equals(b.text.text))
		    return(b);
	    }
	}
	return(null);
    }

    private static int count(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n += BotContext.units(w);
	return(n);
    }

    /**
     * Takes items matching want from the barrels in area a (where the
     * player already is) into the main inventory: count of them, or as
     * many as fit when count <= 0. Barrels are tried nearest first; one
     * that gives something else gets it back. Returns how many matching
     * items were gained.
     */
    public static int take(BotContext ctx, Area a, Predicate<WItem> want, int count) {
	return(take(ctx, a, want, count, null));
    }

    /** As take(), but trying the barrels in the given order (SeedSort: top or lowest quality first) instead of nearest first. */
    public static int take(BotContext ctx, Area a, Predicate<WItem> want, int count, List<Gob> order) {
	int start = count(ctx, want);
	Set<Long> tried = new HashSet<>();
	while(true) {
	    ctx.check();
	    int got = count(ctx, want) - start;
	    if((count > 0) && (got >= count))
		return(got);
	    if(ctx.freeslots(ctx.maininv()) == 0)
		return(got);
	    List<Gob> cands = new ArrayList<>();
	    for(Gob b : inarea(ctx, a)) {
		if(filled(b) && !tried.contains(b.id))
		    cands.add(b);
	    }
	    Gob pick = null;
	    if(order != null) {
		for(Gob o : order) {
		    if(cands.contains(o)) {pick = o; break;}
		}
	    } else {
		pick = ctx.nearest(cands);
	    }
	    final Gob b = pick;
	    if(b == null)
		return(got);
	    tried.add(b.id);
	    if(ctx.holding())
		ctx.putback();
	    if(!ctx.approach(b, 1.5 * MCache.tilesz.x))
		continue;
	    /* One first, to see what this barrel holds. */
	    ctx.rclick(b);
	    if(!ctx.waitfor(() -> barrelwnd(ctx) != null, 5000))
		continue;
	    Window w = barrelwnd(ctx);
	    Button tb = ctx.waitfor(() -> takebutton(ctx, w) != null, 3000) ? takebutton(ctx, w) : null;
	    if(tb == null) {
		ctx.closewindow(w);
		continue;
	    }
	    int before = count(ctx, want), all = ctx.items(ctx.maininv()).size();
	    synchronized(ctx.ui) {tb.click();}
	    ctx.waitfor(() -> (ctx.items(ctx.maininv()).size() > all) || ctx.holding(), 3000);
	    if(ctx.holding() || (count(ctx, want) <= before)) {
		/* Not what we want: give it back. */
		if(ctx.holding()) {
		    ctx.itemactgob(b, 0);
		    ctx.waitfor(() -> !ctx.holding(), 3000);
		} else {
		    for(WItem x : ctx.items(ctx.maininv())) {
			if(!want.test(x) && (ctx.items(ctx.maininv()).size() > all)) {
			    ctx.take(x);
			    if(ctx.waitfor(ctx::holding, 3000)) {
				ctx.itemactgob(b, 0);
				ctx.waitfor(() -> !ctx.holding(), 3000);
			    }
			    break;
			}
		    }
		}
		ctx.closewindow(w);
		continue;
	    }
	    /* The right barrel: the rest, one click each, or all at once. */
	    if(count > 0) {
		while((count(ctx, want) - start < count) && (ctx.freeslots(ctx.maininv()) > 0) && filled(b)) {
		    ctx.check();
		    int n = count(ctx, want);
		    synchronized(ctx.ui) {tb.click();}
		    if(!ctx.waitfor(() -> count(ctx, want) > n, 3000))
			break;
		}
		ctx.closewindow(w);
	    } else {
		ctx.closewindow(w);
		ctx.sleep(300);
		ctx.clickgob(b, 3, UI.MOD_SHIFT | UI.MOD_CTRL);
		ctx.waitfor(() -> !filled(b) || (ctx.freeslots(ctx.maininv()) == 0), 5000);
		ctx.sleep(500);
	    }
	    if(ctx.holding()) {
		ctx.itemactgob(b, 0);
		ctx.waitfor(() -> !ctx.holding(), 3000);
	    }
	}
    }
}
