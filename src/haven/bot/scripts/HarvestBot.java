package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * harvest field=ZONE storage=ZONE crop=NAME replant=yes|no seed=NAME
 *
 * Travels to the field zone, harvests every mature crop in it, and
 * replants each tile straight away with the highest-quality seed in the
 * inventory. Always planting the best seed you have is what raises crop
 * quality from one harvest to the next. When the inventory gets full it
 * stores produce in the storage zone (keeping the seeds it needs) and
 * comes back.
 *
 * crop: only harvest plants whose resource name contains this.
 * seed: item-name fragment used to replant; by default it looks for
 *       "seed-<crop>" and then the crop's own item (e.g. carrots).
 */
public class HarvestBot extends Bot {
    public static final String PLANTS = GameFacts.s("dir.plants");

    public void run(BotContext ctx, Map<String, String> args) {
	String field = arg(args, "field", "field");
	String storage = arg(args, "storage", null);
	String crop = arg(args, "crop", "");
	boolean replant = !arg(args, "replant", "yes").equals("no");
	String seedarg = arg(args, "seed", null);

	Area area = ctx.zone(field);
	Set<Long> skip = new HashSet<>();
	int done = 0;
	while(true) {
	    ctx.check();
	    ctx.drinkif(0.4);
	    if(ctx.freeslots(ctx.maininv()) < 3) {
		if(storage == null) {
		    ctx.log("Inventory full and no storage= zone given");
		    break;
		}
		String keepseed = (seedarg != null) ? seedarg : "seed-";
		String[] keep = Arrays.copyOf(StoreBot.DEFKEEP, StoreBot.DEFKEEP.length + 1);
		keep[keep.length - 1] = keepseed;
		StoreBot.deposit(ctx, storage, StoreBot.filter(new String[0], keep), StoreBot.DEFCONTAINERS);
		area = ctx.zone(field);
		if(ctx.freeslots(ctx.maininv()) < 3) {
		    ctx.log("Still full after storing; stopping");
		    break;
		}
	    }
	    final Area a = area;
	    List<Gob> ripe = ctx.gobs(g -> {
		    if(skip.contains(g.id) || !a.contains(BotContext.tileof(g.rc)))
			return(false);
		    String nm = BotContext.resname(g);
		    return((nm != null) && nm.startsWith(PLANTS) && nm.contains(crop) && BotContext.mature(g));
		});
	    Gob g = ctx.nearest(ripe);
	    if(g == null)
		break;
	    String cropname = BotContext.resname(g);
	    cropname = cropname.substring(cropname.lastIndexOf('/') + 1);
	    Coord tile = BotContext.tileof(g.rc);
	    if(!ctx.interact(g, "Harvest")) {
		skip.add(g.id);
		continue;
	    }
	    ctx.waitidle(60000);
	    done++;
	    if(replant)
		plant(ctx, tile, (seedarg != null) ? seedarg : null, cropname);
	}
	ctx.log("Harvested %d crops", done);
    }

    /** Plants the best available seed on a tile. */
    static boolean plant(BotContext ctx, Coord tile, String seedarg, String cropname) {
	List<WItem> seeds;
	if(seedarg != null) {
	    seeds = ctx.items(ctx.maininv(), seedarg);
	} else {
	    seeds = ctx.items(ctx.maininv(), "seed-" + cropname);
	    if(seeds.isEmpty())
		seeds = ctx.items(ctx.maininv(), "/" + cropname);
	}
	if(seeds.isEmpty()) {
	    ctx.log("No seed to replant %s", cropname);
	    return(false);
	}
	WItem best = Collections.max(seeds, Comparator.comparingDouble(BotContext::q));
	ctx.take(best);
	if(!ctx.waitfor(ctx::holding, 2000))
	    return(false);
	ctx.itemactmap(BotContext.tilecenter(tile), 0);
	ctx.waitidle(15000);
	if(ctx.holding()) {
	    /* Put back whatever is left of the stack. */
	    Coord sl = ctx.freeslot(ctx.maininv());
	    if(sl != null)
		ctx.putheld(ctx.maininv(), sl);
	    ctx.waitfor(() -> !ctx.holding(), 2000);
	}
	return(true);
    }
}
