package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * fetch item=NAME count=N mode=bulk|quality|best
 *
 * Fetches an item into the main inventory from the nearest area whose
 * "Take" list includes it (or, if none does, the nearest area that stores
 * it under "Put"): from that area's barrels first, then its
 * containers (chests and the like), then its stockpiles, until it has
 * count of them or the inventory is full. Without count (or count=0) it
 * takes as many as fit. NAME is part of the item's name or resource,
 * e.g. "flax" or "seed-flax". mode=quality skips barrels (their contents
 * are averaged) and takes the highest-quality items from containers first
 * (the area's best, read from every container); mode=best does the same
 * and then uses barrels and stockpiles for the rest (the bulk farm).
 */
public class FetchBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	String q = arg(args, "item", "").toLowerCase().trim();
	if(q.isEmpty())
	    throw(new IllegalArgumentException("fetch needs item=NAME"));
	int count = Integer.parseInt(arg(args, "count", "0"));
	boolean quality = arg(args, "mode", "bulk").equalsIgnoreCase("quality");
	boolean best = arg(args, "mode", "bulk").equalsIgnoreCase("best");

	/* The nearest area that lists the item to take. */
	Areas.Area from = null;
	String pat = null;
	double bd = Double.MAX_VALUE;
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	/* Areas listing it under Take first; if none, the area it is stored in
	 * (Put): owner, e.g. farming fetches its seed crop from storage. */
	for(int pass = 0; (pass < 2) && (from == null); pass++) {
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Areas.EXCESS, null) || a.has(Areas.QSEEDS, null))
		    continue;	/* Excess: only the bulk farm (FarmBot.fromexcess); quality seeds: only farmq and swill (owner). */
		for(String e : (pass == 0) ? a.take : a.put) {
		    String p = Areas.itempat(e).toLowerCase();
		    if(p.isEmpty() || !(p.contains(q) || q.contains(p.substring(p.lastIndexOf('/') + 1))))
			continue;
		    double d = (here == null) ? 0 : ctx.lc.dist(here, a.center());
		    if(d < bd) {
			bd = d;
			from = a;
			pat = p;
		    }
		}
	    }
	    if((pass == 0) && (from == null))
		ctx.note("No area lists %s under Take; looking for where it is stored (Put)", q);
	}
	if(from == null)
	    throw(new IllegalStateException("No area lists \"" + q + "\" under Take or Put. Add it to an area's Take or Put panel in Bots > Areas."));
	String fpat = pat.substring(pat.lastIndexOf('/') + 1);
	/* What we want, as a test on resource names: works for items and for what a pile holds. */
	/* Both must match: "flax" with a Take entry for flax seeds means the seeds, not the fibres. */
	Predicate<String> wantname = nm -> (nm != null) && nm.toLowerCase().contains(q) && nm.toLowerCase().contains(fpat);
	Predicate<WItem> want = w -> wantname.test(BotContext.itemname(w));
	ctx.log("Fetching %s from %s", (count > 0) ? (count + " " + q) : ("all the " + q + " that fits"), from.name);

	Area tiles = ctx.arrive(from);
	int start = n(ctx, want);
	IntSupplier need = () -> (count > 0) ? (count - (n(ctx, want) - start)) : Integer.MAX_VALUE;

	/* Barrels average the quality of everything in them, so quality mode leaves them alone. */
	/* A Bulk seed sorting area: from its top barrel down (owner). */
	boolean sorted = from.has(SeedSort.ROLE, null) && !quality;
	if(sorted && (need.getAsInt() > 0))
	    SeedSort.take(ctx, tiles, want, q, (count > 0) ? need.getAsInt() : 0, true);
	if(!sorted && !quality && !best && !Barrels.inarea(ctx, tiles).isEmpty() && (need.getAsInt() > 0))
	    Barrels.take(ctx, tiles, want, (count > 0) ? need.getAsInt() : 0);
	if((quality || best) && (need.getAsInt() > 0)) {
	    /* The area's best copies, wherever they are (owner): every
	     * container is read first, then the best are taken. */
	    Map<Long, List<double[]>> seen = SwillBot.survey(ctx, tiles, want);
	    SwillBot.fromcontainers(ctx, tiles, want, need, SwillBot.plan(seen, (count > 0) ? need.getAsInt() : Integer.MAX_VALUE, true), true);
	} else if(need.getAsInt() > 0) {
	    fromcontainers(ctx, tiles, want, need, false);
	}
	/* best: barrels after the containers (bulk seeds are often kept there). */
	if(best && !sorted && !Barrels.inarea(ctx, tiles).isEmpty() && (need.getAsInt() > 0))
	    Barrels.take(ctx, tiles, want, (count > 0) ? need.getAsInt() : 0);
	if(need.getAsInt() > 0)
	    frompiles(ctx, tiles, wantname, need);

	int got = n(ctx, want) - start;
	if((count > 0) && (got < count))
	    ctx.log("Fetched %d of %d %s from %s (no more there, or the inventory is full)", got, count, q, from.name);
	else
	    ctx.log("Fetched %d %s from %s", got, q, from.name);
    }

    static int n(BotContext ctx, Predicate<WItem> want) {
	int n = 0;
	/* Single items: a stack counts what is in it (taken items may stack up). */
	for(WItem w : ctx.items(ctx.maininv()))
	    if(want.test(w)) n += BotContext.units(w);
	return(n);
    }

    /** Opens each container in the area and moves matching items out (Shift-click). */
    static void fromcontainers(BotContext ctx, Area a, Predicate<WItem> want, IntSupplier need, boolean quality) {
	Set<Long> done = new HashSet<>();
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !done.contains(g.id)).and(ctx::usable)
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
	    StoreBot.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    List<WItem> inside = ctx.items(inv);
	    if(quality)
		inside.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed());	/* best first */
	    for(WItem w : inside) {
		if((need.getAsInt() <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		if(want.test(w)) {
		    ctx.transfer(w);
		    ctx.sleep(150);
		}
	    }
	    ctx.sleep(400);
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
    }

    /** Takes from stockpiles of the item in the area: exactly via the pile window, or all with Shift+right-click. */
    /** Carried items (stack contents counted) whose resource name wantname takes. */
    private static int carried(BotContext ctx, Predicate<String> wantname) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && (wantname.test(nm) || wantname.test(nm.toLowerCase())))
		n += Math.max(1, BotContext.units(w));
	}
	return(n);
    }

    /** Waits until the carried count of the kind stops changing (takes land over a moment). */
    private static void settle(BotContext ctx, Predicate<String> wantname) {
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

    static void frompiles(BotContext ctx, Area a, Predicate<String> wantname, IntSupplier need) {
	Set<Long> done = new HashSet<>();
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(Stockpiles.PILES)).and(g -> !done.contains(g.id)).and(ctx::usable));
	    Gob p = ctx.nearest(cands);
	    if(p == null)
		return;
	    done.add(p.id);
	    if(ctx.holding())
		ctx.putback();
	    if(!ctx.approach(p, 1.5 * MCache.tilesz.x))
		continue;
	    ctx.rclick(p);
	    if(!ctx.waitfor(() -> {ISBox b = ctx.pilewnd(); return((b != null) && (b.capacity > 0));}, 5000))
		continue;
	    ISBox box = ctx.pilewnd();
	    String kind;
	    try {
		kind = box.itemres().get().name.toLowerCase();
	    } catch(Loading l) {
		ctx.closewindow(box);
		continue;
	    }
	    /* Only piles of the wanted item. */
	    boolean ok = wantname.test(kind);
	    if(!ok || (box.count <= 0)) {
		ctx.closewindow(box);
		continue;
	    }
	    int n = Math.min(box.count, need.getAsInt());
	    /* Counted as items, not squares: a taken straw joins a carried
	     * stack of straw (owner's swill run took one straw a pile). */
	    if((n >= box.count) && (n > 5)) {
		/* The whole pile is wanted: Shift+right-click it with the window
		 * closed, as the owner does (248 straw in one click); the game
		 * takes as many as fit, never more than the pile holds. */
		ctx.closewindow(box);
		ctx.sleep(200);
		int c0 = carried(ctx, wantname);
		ctx.clickgob(p, 3, UI.MOD_SHIFT);
		if(ctx.waitfor(() -> carried(ctx, wantname) > c0, 4000))
		    settle(ctx, wantname);
		continue;
	    }
	    /* Part of a pile (e.g. down to a keep amount): exactly n through
	     * the window, sent in batches without waiting for each. */
	    int got = 0;
	    while((got < n) && (ctx.freeslots(ctx.maininv()) > 0) && (box.parent != null)) {
		ctx.check();
		int c0 = carried(ctx, wantname), k = Math.min(20, n - got);
		for(int i = 0; i < k; i++) {
		    synchronized(ctx.ui) {box.wdgmsg("xfer2", -1, 1);}
		    ctx.sleep(30);
		}
		if(!ctx.waitfor(() -> carried(ctx, wantname) > c0, 3000))
		    break;
		settle(ctx, wantname);
		got += carried(ctx, wantname) - c0;
	    }
	    ctx.closewindow(box);
	    ctx.sleep(300);
	}
    }

}
