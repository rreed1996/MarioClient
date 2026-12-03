package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * calibrate reset=yes/no quick=yes/no
 *
 * Re-learns how full and not-full piles and containers look (FullLooks),
 * e.g. after a game update (owner). Visits every storage area (one with
 * Put or Take items, or the Storage, Overflow or Seed role), and opens
 * every pile and container there (quick=yes: one per kind and look): a
 * pile is full at x/x, a container when it has no free squares. Nothing
 * is moved. reset=yes (default) forgets everything learned first.
 */
public class CalibrateBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	if(!arg(args, "reset", "yes").toLowerCase().startsWith("n")) {
	    FullLooks.reset();
	    ctx.log("Calibrate: forgot every learned look; checking again");
	}
	boolean quick = arg(args, "quick", "no").toLowerCase().startsWith("y");
	Set<Integer> left = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.put.isEmpty() || !a.take.isEmpty() || a.has("storage", null) || a.has("overflow", null) || a.has("seed", null))
		left.add(a.id);
	}
	if(left.isEmpty()) {
	    ctx.log("Calibrate: no storage areas (areas with Put or Take items, or the Storage, Overflow or Seed role)");
	    return;
	}
	Set<String> done = new HashSet<>();	/* kind + look already opened */
	int opened = 0;
	while(!left.isEmpty()) {
	    ctx.check();
	    Areas.Area a = DepositBot.nearest(ctx, left);
	    left.remove(a.id);
	    Area tiles;
	    try {
		ctx.note("Going to %s", a.name);
		tiles = ctx.arrive(a);
	    } catch(RuntimeException e) {
		ctx.log("Calibrate: can't reach %s: %s", a.name, e.getMessage());
		continue;
	    }
	    while(true) {
		ctx.check();
		/* Nearest object not opened yet (quick: of a kind and look not
		 * opened yet). By default every one is opened: a look that shows
		 * up on a full one and on one with room is then caught ("room"
		 * wins), so a kind whose look doesn't really show fullness never
		 * ends up trusted. */
		List<Gob> todo = new ArrayList<>();
		for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES).or(BotContext.named(StoreBot.DEFCONTAINERS))))) {
		    if((BotContext.resname(g) != null) && !done.contains(key(g, quick)))
			todo.add(g);
		}
		Gob g = ctx.nearest(todo);
		if(g == null)
		    break;
		String res = BotContext.resname(g);
		long mk = BotContext.marker(g);
		done.add(key(g, quick));
		String nm = res.substring(res.lastIndexOf('/') + 1);
		if(!ctx.approach(g, 1.5 * MCache.tilesz.x)) {
			ctx.log("Calibrate: can't get to the %s at %s", nm, g.rc);
			continue;
		}
		opened++;
		if(BotContext.named(Stockpiles.PILES).test(g)) {
		    int[] r = Stockpiles.check(ctx, g, false);
		    if(r == null)
			ctx.log("Calibrate: the %s at %s didn't open", nm, g.rc);
		    else
			ctx.log("Calibrate: %s, look %d: %d/%d, %s", nm, mk, r[0], r[1], (r[0] >= r[1]) ? "full" : "not full");
		} else {
		    if(!container(ctx, g, res, mk, nm))
			ctx.log("Calibrate: the %s at %s didn't open", nm, g.rc);
		}
	    }
	}
	ctx.log("Calibrate: opened %d object(s). What is known now:", opened);
	List<String> sum = FullLooks.summary();
	if(sum.isEmpty())
	    ctx.log("  nothing (no piles or containers in the storage areas)");
	for(String s : sum)
	    ctx.log("  %s", s);
	ctx.log("A kind is calibrated once a completely empty one and a completely full one have been seen, looking different. Until then its objects are always opened. Piles get their empty look when deposit makes a new one.");
    }

    private static String key(Gob g, boolean quick) {
	return(quick ? (BotContext.resname(g) + "\t" + BotContext.marker(g)) : ("#" + g.id));
    }

    /** Opens container g, waits for its contents, and records its look: full with no free squares. */
    private static boolean container(BotContext ctx, Gob g, String res, long mk, String nm) {
	if(ctx.holding())
	    ctx.putback();
	ctx.rclick(g);
	if(!ctx.waitfor(() -> !ctx.otherinvs().isEmpty(), 5000))
	    return(false);
	Inventory inv = ctx.otherinvs().get(0);
	StoreBot.waitloaded(ctx, inv);
	int free = ctx.freeslots(inv);
	boolean none = ctx.items(inv).isEmpty();
	ctx.closewindow(inv);
	ctx.sleep(300);
	if(free == 0)
	    FullLooks.learnfull(res, mk);
	else if(none)
	    FullLooks.learnempty(res, mk);
	else
	    FullLooks.learnroom(res, mk);
	ctx.log("Calibrate: %s, look %d: %s", nm, mk, (free == 0) ? "completely full" : none ? "completely empty" : ("partly full, " + free + " free square(s)"));
	return(true);
    }
}
