package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * farm area=NAME crop=NAME mode=bulk item=RES
 *
 * The farming engine (owner's design, CROPS.md "Crop groups"). For now the
 * single-harvest produce group (red onion, yellow onion, garlic), bulk:
 *  1. the area: one with a crop role; the crop from crop= or the role;
 *  2. go there;
 *  3. harvest the ripe plants ("Harvest"), nearest first;
 *  4. when the inventory is close to full, store what was harvested in its
 *     storage areas (deposit only=...; other items stay), and come back;
 *     as many trips as it takes;
 *  5. when all ripe plants are done, store the rest of the harvest;
 *  6. count the plowed tiles in the area with no plant on them;
 *  7. fetch exactly that many of the crop's item (fetch count=N);
 *  8. replant: right-click the item, select the area (1 per tile);
 *  9. store any left over.
 * The crop's item is learned at its first harvest (Crops.learnitem); before
 * that, item= gives it. Quality mode is not written yet.
 */
public class FarmBot extends Bot {
    /** Store when this few free squares are left (owner: 5). */
    private static final int RESERVE = 5;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String an = arg(args, "area", "");
	Areas.Area area = ctx.areas.byname(an);
	if(area == null)
	    throw(new IllegalArgumentException("No area called \"" + an + "\""));
	Crops.Crop crop = Crops.find(arg(args, "crop", ""));
	if(crop == null) {
	    for(String s : area.specs) {
		if(s.toLowerCase().startsWith("crop:") && (crop == null))
		    crop = Crops.find(s.substring(5));
	    }
	}
	if(crop == null)
	    throw(new IllegalArgumentException("Which crop? Give the area a Crop role with the crop's name, or crop= one of: " + String.join(", ", Crops.names())));
	if(arg(args, "mode", "bulk").equalsIgnoreCase("quality"))
	    throw(new IllegalArgumentException("Quality farming isn't written yet; use mode=bulk"));
	String item = arg(args, "item", "");
	if(item.isEmpty())
	    item = Crops.item(crop);
	ctx.log("Farm: %s in %s (bulk)", crop.title, area.name);

	/* 2-5: harvest, storing in trips. */
	Area tiles = ctx.arrive(area);
	Set<String> got = new LinkedHashSet<>();
	if(item != null)
	    got.add(item);
	Set<Long> skip = new HashSet<>();
	int harvested = 0;
	final Crops.Crop fc = crop;
	while(true) {
	    ctx.check();
	    final Area ft = tiles;
	    List<Gob> ripe = ctx.gobs(BotContext.inarea(ft).and(g -> fc.gob().equals(BotContext.resname(g)))
				      .and(g -> !skip.contains(g.id) && (CropMarker.stage(g) >= fc.stage)));
	    if(ripe.isEmpty())
		break;
	    if(ctx.freeslots(ctx.maininv()) <= RESERVE) {
		ctx.note("Inventory nearly full: storing the harvest");
		store(ctx, got);
		tiles = ctx.arrive(area);
		if(ctx.freeslots(ctx.maininv()) <= RESERVE) {
		    ctx.log("Farm: the inventory is still full after storing (no room in storage?); stopping the harvest");
		    break;
		}
		continue;
	    }
	    Gob p = ctx.nearest(ripe);
	    ctx.note("Harvesting %s (%d ripe left)", crop.title, ripe.size());
	    Map<String, Integer> before = counts(ctx);
	    if(!ctx.approach(p, 1.5 * MCache.tilesz.x)) {
		skip.add(p.id);
		continue;
	    }
	    ctx.rclick(p);
	    if(!ctx.choose("Harvest", 2500)) {
		skip.add(p.id);
		continue;
	    }
	    long id = p.id;
	    ctx.waitfor(() -> ctx.gobs(g -> g.id == id).isEmpty(), 15000);
	    ctx.sleep(300);
	    harvested++;
	    /* What came into the inventory is the harvest. */
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    got.add(e.getKey());
		    if(item == null) {
			item = e.getKey();
			Crops.learnitem(crop, item);
			ctx.log("Farm: %s gives %s (remembered)", crop.title, item);
		    }
		}
	    }
	}
	if(!got.isEmpty() && (count(ctx, got) > 0)) {
	    ctx.note("Storing the rest of the harvest");
	    store(ctx, got);
	}
	ctx.log("Farm: harvested %d %s", harvested, crop.title);

	/* 6: plowed tiles with no plant on them. */
	tiles = ctx.arrive(area);
	int free = 0;
	List<Gob> plants = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named("gfx/terobjs/plants/")));
	Set<Coord> taken = new HashSet<>();
	for(Gob g : plants)
	    taken.add(g.rc.floor(MCache.tilesz));
	for(Coord t : tiles) {
	    if(ctx.plowed(t) && !taken.contains(t))
		free++;
	}
	if(free == 0) {
	    ctx.log("Farm: no free plowed tiles to replant");
	    return;
	}
	if(item == null)
	    throw(new IllegalStateException("Don't know which item to replant " + crop.title + " with yet: harvest it once, or give item=..."));

	/* 7: exactly as many as there are tiles. */
	Set<String> it = Collections.singleton(item);
	int have = count(ctx, it);
	if(have < free) {
	    ctx.log("Farm: %d tiles to replant; fetching %d %s", free, free - have, short_(item));
	    for(BotManager.Step st : ctx.mgr().parsejob("fetch item=" + item + " count=" + (free - have)))
		ctx.mgr().runstep(st);
	    have = count(ctx, it);
	}
	if(have == 0)
	    throw(new IllegalStateException("No " + short_(item) + " to replant with (none fetched)"));
	if(have < free)
	    ctx.log("Farm: only %d of %d %s; planting those", have, free, short_(item));

	/* 8: replant the area. */
	tiles = ctx.arrive(area);
	WItem w = null;
	for(WItem o : ctx.items(ctx.maininv())) {
	    if(item.equals(BotContext.itemname(o))) {
		w = o;
		break;
	    }
	}
	if(w == null)
	    throw(new IllegalStateException("The " + short_(item) + " to plant isn't in the inventory"));
	ctx.note("Replanting %d tiles", Math.min(have, free));
	ctx.iact(w);
	if(!ctx.selectarea(tiles))
	    throw(new IllegalStateException("Planting didn't ask for an area (right-clicking " + short_(item) + " should)"));
	ctx.sleep(1500);
	ctx.waitquiet(3000, 20 * 60 * 1000);
	int left = count(ctx, it);
	ctx.log("Farm: replanted %d tiles", have - left);

	/* 9: whatever is left goes back. */
	if(left > 0)
	    store(ctx, it);
    }

    private static String short_(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    /** How many of each item the main inventory holds. */
    private static Map<String, Integer> counts(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, 1, Integer::sum);
	}
	return(ret);
    }

    private static int count(BotContext ctx, Set<String> names) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(names.contains(BotContext.itemname(w)))
		n++;
	}
	return(n);
    }

    /** Stores just these items in their areas (deposit only=...). */
    private static void store(BotContext ctx, Set<String> names) throws Exception {
	if(names.isEmpty())
	    return;
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
    }
}
