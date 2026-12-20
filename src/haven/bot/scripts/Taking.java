package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/* Taking items out of containers and stockpiles, shared by the bots. */
public class Taking {
    public static int n(BotContext ctx, Predicate<WItem> want) {
	int n = 0;
	/* Single items: a stack counts what is in it (taken items may stack up). */
	for(WItem w : ctx.items(ctx.maininv()))
	    if(want.test(w)) n += BotContext.units(w);
	return(n);
    }

    /* Opens each container in the area and moves matching items out (Shift-click). */
    public static void fromcontainers(BotContext ctx, Area a, Predicate<WItem> want, IntSupplier need, boolean quality) {
	fromcontainers(ctx, a, want, need, quality ? 1 : 0);
    }

    /* order: 1 takes the best quality first, -1 the lowest first, 0 as the items lie. */
    public static void fromcontainers(BotContext ctx, Area a, Predicate<WItem> want, IntSupplier need, int order) {
    	try(Timing.Span t = Timing.begin("taking from containers")) {
    	    fromcontainers0(ctx, a, want, need, order);
    	}
    }

    private static void fromcontainers0(BotContext ctx, Area a, Predicate<WItem> want, IntSupplier need, int order) {
	Set<Long> done = new HashSet<>();
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !done.contains(g.id)).and(ctx::usable)
					.and(g -> !FullLooks.looksempty(g)));	/* confirmed empty by its look: not opened */
	    Gob c = ctx.nearest(cands);
	    if(c == null)
		return;
	    done.add(c.id);
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    Storing.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    List<WItem> inside = ctx.items(inv);
	    if(order > 0)
		inside.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed());	/* best first */
	    else if(order < 0)
		inside.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)));	/* lowest first */
	    for(WItem w : inside) {
		if((need.getAsInt() <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		if(want.test(w)) {
		    ctx.transfer(w);
		    ctx.sleep(150);
		}
	    }
	    ctx.sleep(400);
	    ctx.closewait(inv);
	}
    }

    /* Takes from the area's stockpiles of the item. */
    /* Carried items (stack contents counted) whose resource name wantname takes. */
    public static int carried(BotContext ctx, Predicate<String> wantname) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && (wantname.test(nm) || wantname.test(nm.toLowerCase())))
		n += Math.max(1, BotContext.units(w));
	}
	return(n);
    }

    /* Waits until the carried count of the kind stops changing (takes land over a moment). */
    public static void settle(BotContext ctx, Predicate<String> wantname) {
	int last = carried(ctx, wantname);
	long still = System.currentTimeMillis(), end = still + 6000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(120);
	    int c = carried(ctx, wantname);
	    if(c != last) {
		last = c;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 500) {
		break;
	    }
	}
    }

    /* The last frompiles stopped because a pile with the item gave nothing: no room left for it. */
    private static final ThreadLocal<Boolean> noroom = ThreadLocal.withInitial(() -> false);

    public static boolean noroom() {return(noroom.get());}

    public static void frompiles(BotContext ctx, Area a, Predicate<String> wantname, IntSupplier need) {
	frompiles(ctx, a, wantname, need, g -> true);
    }

    /* frompiles, only from the piles only accepts (the inventory bot: one chosen pile). */
    public static void frompiles(BotContext ctx, Area a, Predicate<String> wantname, IntSupplier need, Predicate<Gob> only) {
	frompiles(ctx, a, wantname, need, only, null);
    }

    /*
     * trust: the wanted item, when the area's Take (or Put) list names it itself rather than an Any group:
     * a pile there whose window only shows the item's material (Stone, Board) holds it (owner). Null: no trust.
     */
    public static void frompiles(BotContext ctx, Area a, Predicate<String> wantname, IntSupplier need, String trust) {
	frompiles(ctx, a, wantname, need, g -> true, trust);
    }

    public static void frompiles(BotContext ctx, Area a, Predicate<String> wantname, IntSupplier need, Predicate<Gob> only, String trust) {
    	try(Timing.Span t = Timing.begin("taking from stockpiles")) {
    	    frompiles0(ctx, a, wantname, need, only, trust);
    	}
    }

    private static void frompiles0(BotContext ctx, Area a, Predicate<String> wantname, IntSupplier need, Predicate<Gob> only, String trust) {
	noroom.set(false);
	Set<Long> done = new HashSet<>();
	/* An area with an open side is taken from front to back, from that side (OpenSide). */
	Coord2d open = OpenSide.dir(ctx, a);
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(Stockpiles.PILES)).and(g -> !done.contains(g.id)).and(ctx::usable).and(only));
	    Gob p = OpenSide.front(ctx, cands, open);
	    if(p == null)
		return;
	    done.add(p.id);
	    OpenSide.goentry(ctx, a, open);
	    ISBox box = Reach.openpile(ctx, p, "Taking");
	    if(box == null) {
		ctx.log("Taking: the pile at %s not reached", p.rc);
		continue;
	    }
	    String kind;
	    try {
		kind = box.itemres().get().name.toLowerCase();
	    } catch(Loading l) {
		ctx.closewindow(box);
		continue;
	    }
	    /* Only piles of the wanted item. */
	    boolean ok = wantname.test(kind) || ((trust != null) && (BuildGroups.any(kind) != null) && Areas.matchpat(BuildGroups.any(kind), trust));
	    if(!ok || (box.count <= 0)) {
		ctx.closewindow(box);
		continue;
	    }
	    int n = Math.min(box.count, need.getAsInt());
	    /* Count items, not squares: a taken item may join a carried stack. */
	    if((n >= box.count) && (n > 5)) {
		/*
		 * Whole pile wanted: Shift+right-click it with the window closed. The game
		 * takes as many as fit.
		 */
		ctx.closewait(box);
		int c0 = carried(ctx, wantname);
		ctx.clickgob(p, 3, UI.MOD_SHIFT);
		if(ctx.waitfor(() -> carried(ctx, wantname) > c0, 4000)) {
		    settle(ctx, wantname);
		} else {
		    /* A pile with the item gave nothing: the bag has no space this item fits in. */
		    ctx.log("Taking: the pile at %s gave nothing; no room left for it", p.rc);
		    noroom.set(true);
		    return;
		}
		continue;
	    }
	    /* Part of a pile (e.g. down to a keep amount): exactly n through
	     * the window, sent in batches without waiting for each. */
	    int got = 0;
	    boolean stalled = false;
	    while((got < n) && (ctx.freeslots(ctx.maininv()) > 0) && (box.parent != null)) {
		ctx.check();
		int c0 = carried(ctx, wantname), k = Math.min(20, n - got);
		for(int i = 0; i < k; i++) {
		    synchronized(ctx.ui) {box.wdgmsg("xfer2", -1, 1);}
		    ctx.sleep(30);
		}
		if(!ctx.waitfor(() -> carried(ctx, wantname) > c0, 3000)) {
		    stalled = true;
		    break;
		}
		settle(ctx, wantname);
		got += carried(ctx, wantname) - c0;
	    }
	    ctx.closewait(box);
	    /* None came through the window: the bag has no space this item fits in. */
	    if(got == 0) {
		ctx.log("Taking: the pile at %s gave nothing; no room left for it", p.rc);
		noroom.set(true);
		return;
	    }
	    /* The pile held more than was asked of it and stopped giving: the bag is full for this item, storage isn't out of it. */
	    if(stalled && (got < n)) {
		ctx.log("Taking: the pile at %s gave %d of %d; no room left for more", p.rc, got, n);
		noroom.set(true);
		return;
	    }
	}
    }
}
