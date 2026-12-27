package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;
import static haven.bot.scripts.Taking.*;

/*
 * fetch item=NAME count=N mode=bulk|quality|best
 * Takes an item from the nearest area listing it: barrels, containers,
 * then stockpiles. quality skips barrels and takes the best first.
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
	 * (Put), e.g. farming fetches its seed crop from storage. */
	/* A house Storage area that lists it is walked through first, once, to find its floors. */
	HouseStore.ensure(ctx, h -> {
		for(String e : h.take) {
		    String p = Areas.itempat(e).toLowerCase();
		    if(!p.isEmpty() && (p.contains(q) || q.contains(p.substring(p.lastIndexOf('/') + 1))))
			return(true);
		}
		for(String e : h.put) {
		    String p = Areas.itempat(e).toLowerCase();
		    if(!p.isEmpty() && (p.contains(q) || q.contains(p.substring(p.lastIndexOf('/') + 1))))
			return(true);
		}
		return(false);
	    });
	for(int pass = 0; (pass < 2) && (from == null); pass++) {
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Areas.EXCESS, null) || a.has(Areas.QSEEDS, null))
		    continue;	/* Excess: only the bulk farm (FarmBot.fromexcess); quality seeds: only farmq and swill. */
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
	/* A Bulk seed sorting area: from its top barrel down. */
	boolean sorted = from.has(SeedSort.ROLE, null) && !quality;
	if(sorted && (need.getAsInt() > 0))
	    SeedSort.take(ctx, tiles, want, q, (count > 0) ? need.getAsInt() : 0, true);
	if(!sorted && !quality && !best && !Barrels.inarea(ctx, tiles).isEmpty() && (need.getAsInt() > 0))
	    Barrels.take(ctx, tiles, want, (count > 0) ? need.getAsInt() : 0);
	if((quality || best) && (need.getAsInt() > 0)) {
	    /* The area's best copies, wherever they are: every
	     * container is read first, then the best are taken. */
	    Map<Long, List<double[]>> seen = Surplus.survey(ctx, tiles, want);
	    Surplus.fromcontainers(ctx, tiles, want, need, Surplus.plan(seen, (count > 0) ? need.getAsInt() : Integer.MAX_VALUE, true), true);
	} else if(need.getAsInt() > 0) {
	    fromcontainers(ctx, tiles, want, need, false);
	}
	/* best: barrels after the containers (bulk seeds are often kept there). */
	if(best && !sorted && !Barrels.inarea(ctx, tiles).isEmpty() && (need.getAsInt() > 0))
	    Barrels.take(ctx, tiles, want, (count > 0) ? need.getAsInt() : 0);
	if(need.getAsInt() > 0)
	    frompiles(ctx, tiles, wantname, need, Areas.isgroup(pat) ? null : pat);

	int got = n(ctx, want) - start;
	if((count > 0) && (got < count))
	    ctx.log("Fetched %d of %d %s from %s (no more there, or the inventory is full)", got, count, q, from.name);
	else
	    ctx.log("Fetched %d %s from %s", got, q, from.name);
    }

}
