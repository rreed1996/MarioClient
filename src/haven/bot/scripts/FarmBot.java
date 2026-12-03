package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * farm area=NAME crop=NAME mode=bulk item=RES
 *
 * The farming engine (owner's design, CROPS.md "Crop groups"). For now the
 * single-harvest produce group (onions, garlic) and the seeds-plus-ground-
 * item group (wheat, barley, millet, flax, pipeweed), bulk:
 *  1. the area: one with a crop role; the crop from crop= or the role;
 *  2. go there;
 *  3. harvest the ripe plants ("Harvest"), nearest first;
 *  4. when the inventory is close to full, store what was harvested in its
 *     storage areas (deposit only=...; other items stay), and come back;
 *     as many trips as it takes;
 *  5. when all ripe plants are done, keep the crop's item to replant with;
 *     seed crops: pick up what the harvest dropped on the ground (straw,
 *     fibres) and store it, in trips;
 *  6. count the plowed tiles in the area with no plant on them;
 *  7. fetch what is missing: tiles x items per tile (5 seeds, 1 onion),
 *     as many as fit (fetch count=N, counted by amount for seed stacks);
 *  8. replant: Shift+right-click the item, select the area, in passes
 *     (a 50-seed stack plants 10 tiles); tiles the planting walk missed
 *     are planted one at a time;
 *     repeat 6-8 until the field is full (a big field takes several trips);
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
	/* An item given here wins for this run; else the remembered one, which
	 * the first harvest of this run confirms or corrects (below). */
	boolean given = !item.isEmpty();
	if(!given)
	    item = Crops.item(crop);
	boolean confirmed = given;
	ctx.log("Farm: %s in %s (bulk)", crop.title, area.name);

	/* 2-5: harvest, storing in trips. */
	Area tiles = ctx.arrive(area);
	Set<String> got = new LinkedHashSet<>();
	if(item != null)
	    got.add(item);
	Set<Long> skip = new HashSet<>();
	/* Ripe plants seen; those gone at the end were harvested (one Harvest
	 * can take several: the game carries on to neighbouring ripe ones). */
	Set<Long> seenripe = new HashSet<>();
	final Crops.Crop fc = crop;
	while(true) {
	    ctx.check();
	    final Area ft = tiles;
	    List<Gob> ripe = ctx.gobs(BotContext.inarea(ft).and(g -> fc.gob().equals(BotContext.resname(g)))
				      .and(g -> !skip.contains(g.id) && (CropMarker.stage(g) >= fc.stage)));
	    for(Gob g : ripe)
		seenripe.add(g.id);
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
	    /* The game may go on harvesting the neighbouring ripe plants by
	     * itself (owner: one Harvest took a whole 2x2 field); let it finish
	     * rather than interrupt it with the next right-click. */
	    /* ...but stop it at 5 free squares, so nothing is ever left over
	     * for lack of room (owner: carry to storage, never drop). */
	    long since = System.currentTimeMillis(), end = since + (10 * 60 * 1000);
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(200);
		if(ctx.freeslots(ctx.maininv()) <= RESERVE) {
		    if(ctx.busy())
			ctx.stopaction();
		    break;
		}
		if(ctx.busy())
		    since = System.currentTimeMillis();
		else if(System.currentTimeMillis() - since >= 500)	/* owner: 1.5 s was far too long a wait */
		    break;
	    }
	    /* What came into the inventory is the harvest. */
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    got.add(e.getKey());
		    /* What the plant really gives is what is remembered: a harvest
		     * always sets it, so an item guessed from the areas' lists
		     * can't stay wrong. */
		    if(!confirmed) {
			confirmed = true;
			if(!e.getKey().equals(item)) {
			    if(item == null)
				ctx.log("Farm: %s gives %s (remembered)", crop.title, e.getKey());
			    else
				ctx.log("Farm: %s gives %s, not %s as remembered; remembering %s now", crop.title, e.getKey(), item, e.getKey());
			    item = e.getKey();
			    Crops.learnitem(crop, item);
			}
		    }
		}
	    }
	}
	/* The crop's own item is kept to replant with (owner: a mostly empty
	 * field fills up over runs: 1 plant -> its 1-4 onions all replanted);
	 * anything else harvested is stored now. Leftovers are stored after
	 * replanting. */
	Set<String> other = new LinkedHashSet<>(got);
	if(item != null)
	    other.remove(item);
	if(!other.isEmpty() && (count(ctx, other) > 0)) {
	    ctx.note("Storing the rest of the harvest");
	    store(ctx, other);
	}
	int harvested = 0;
	for(long gid : seenripe) {
	    if(ctx.gobs(g -> g.id == gid).isEmpty())
		harvested++;
	}
	if(harvested == 0) {
	    ctx.log("Farm: nothing ripe in %s; going straight to planting", area.name);
	    /* None of this crop's plants at all, but other plants: say which, in
	     * case the crop's plant name is wrong (e.g. one not yet confirmed). */
	    Area ft = ctx.arrive(area);
	    if(ctx.gobs(BotContext.inarea(ft).and(g -> fc.gob().equals(BotContext.resname(g)))).isEmpty()) {
		Map<String, Integer> seen = new TreeMap<>();
		for(Gob g : ctx.gobs(BotContext.inarea(ft).and(BotContext.named("gfx/terobjs/plants/")))) {
		    String r = BotContext.resname(g);
		    if(r != null)
			seen.merge(r + " (stage " + CropMarker.stage(g) + ")", 1, Integer::sum);
		}
		if(!seen.isEmpty())
		    ctx.log("Farm: no %s plants (%s) in %s, but these: %s", crop.title, crop.gob(), area.name, seen);
	    }
	} else
	    ctx.log("Farm: harvested %d %s", harvested, crop.title);

	/*
	 * 6-9: replant, in as many trips as it takes (owner: a big field may
	 * need more than the inventory holds): count the free plowed tiles,
	 * fetch as many as fit (exactly the number still needed at most),
	 * plant them, and repeat until the field is full or nothing more can
	 * be fetched or planted.
	 */
	/* Never harvested (e.g. a freshly plowed, empty field; owner): the
	 * crop's item from the areas' item lists, so it can be fetched from
	 * storage and planted. */
	if(item == null) {
	    item = Crops.guessitem(crop, ctx.areas);
	    if(item != null) {
		Crops.learnitem(crop, item);
		ctx.log("Farm: replanting %s with %s (from your areas' item lists)", crop.title, item);
	    }
	}
	Set<String> it = (item == null) ? Collections.emptySet() : Collections.singleton(item);

	int per = crop.pertile;
	int planted = 0;
	for(int trip = 1; trip <= 50; trip++) {
	    ctx.check();
	    tiles = ctx.arrive(area);
	    int free = freetiles(ctx, tiles);
	    if(free == 0) {
		ctx.log((planted == 0) ? "Farm: no free plowed tiles to replant" : "Farm: the field is fully planted");
		break;
	    }
	    if(item == null)
		throw(new IllegalStateException("Don't know which item to replant " + crop.title + " with: put it in an area's Put or Take list (Bots > Areas), harvest it once, or give item=..."));
	    /* Seeds: 5 a tile; produce: 1 a tile. Counted by amount (stacks). */
	    int need = free * per, have = count(ctx, it);
	    if(have < need) {
		ctx.log("Farm: %d tiles to replant (trip %d), %d %s carried; fetching up to %d more", free, trip, have, short_(item), need - have);
		/* Not fatal: with nothing (or no area) to fetch from, plant what is carried. */
		try {
		    for(BotManager.Step st : ctx.mgr().parsejob("fetch item=" + item + " count=" + (need - have)))
			ctx.mgr().runstep(st);
		} catch(BotContext.Stopped e) {
		    throw(e);
		} catch(Exception e) {
		    ctx.log("Farm: couldn't fetch more %s (%s); planting what there is", short_(item), e.getMessage());
		}
		have = count(ctx, it);
	    }
	    if(have < per) {
		if(planted == 0)
		    throw(new IllegalStateException("Not enough " + short_(item) + " to replant with (none fetched)"));
		ctx.log("Farm: no more %s to fetch; %d tiles stay empty", short_(item), free);
		break;
	    }
	    tiles = ctx.arrive(area);
	    ctx.note("Replanting up to %d of %d tiles (trip %d)", Math.min(have / per, free), free, trip);
	    /* Planting passes: each plants the field from one stack (a seed stack
	     * of 50 does 10 tiles), so go again while seeds and tiles remain. */
	    for(int pass = 0; pass < 30; pass++) {
		ctx.check();
		int f0 = freetiles(ctx, tiles);
		if((f0 == 0) || (count(ctx, it) < per))
		    break;
		if(!plantpass(ctx, tiles, item, pass == 0))
		    break;
		if(freetiles(ctx, tiles) >= f0)
		    break;	/* No progress: blocked tiles, done below one by one. */
	    }
	    /* Tiles left over while we still carry enough: the game's walk got
	     * stuck (e.g. on an object); plant those one at a time. */
	    if((count(ctx, it) >= per) && (freetiles(ctx, tiles) > 0)) {
		int extra = plantsingly(ctx, tiles, item, per);
		if(extra > 0)
		    ctx.log("Farm: planted %d more one at a time (the planting walk didn't reach them)", extra);
	    }
	    int done = free - freetiles(ctx, tiles);
	    planted += done;
	    ctx.log("Farm: planted %d this trip, %d in all", done, planted);
	    if(done == 0) {
		ctx.log("Farm: nothing was planted this trip; stopping (tiles blocked?)");
		break;
	    }
	}

	/* Whatever is left goes back. */
	if(!it.isEmpty() && (count(ctx, it) > 0))
	    store(ctx, it);

	/* Seed crops drop an item on the ground (straw, fibres...): picked up
	 * and stored last (owner: valuable, either order works), once the
	 * seeds kept for replanting are planted or stored: before that the
	 * inventory was too full to pick anything up. */
	if(crop.ground != null)
	    collect(ctx, area, crop);
    }

    /**
     * One planting pass over the field: Shift+right-click the item (for
     * produce stacks, a single one from inside the stack, owner's way; the
     * stack itself if that gives no cursor, Nurgling's way; seed stacks work
     * directly), then the field with Shift. False if planting didn't start.
     */
    private static boolean plantpass(BotContext ctx, Area tiles, String item, boolean first) {
	WItem w = null;
	for(WItem o : ctx.items(ctx.maininv())) {
	    if(item.equals(BotContext.itemname(o)) && ((w == null) || (BotContext.units(o) > BotContext.units(w))))
		w = o;
	}
	if(w == null)
	    return(false);
	GItem one = BotContext.single(w);
	ctx.iactshift(one);
	boolean ok = ctx.selectarea(tiles, UI.MOD_SHIFT, 3000);
	if(!ok && (one != w.item)) {
	    ctx.log("Farm: no planting cursor from a single %s; trying the stack itself", short_(item));
	    ctx.iactshift(w.item);
	    ok = ctx.selectarea(tiles, UI.MOD_SHIFT, 3000);
	}
	if(!ok) {
	    if(first)
		throw(new IllegalStateException("Planting didn't start: no planting cursor after Shift+right-clicking " + short_(item)));
	    return(false);
	}
	ctx.sleep(1500);
	ctx.waitquiet(3000, 20 * 60 * 1000);
	return(true);
    }

    /**
     * Picks up the items the harvest dropped on the ground in the field
     * (straw, fibres...; owner: valuable, hours before they despawn) and
     * stores them, in trips at 5 free squares like the harvest.
     */
    private static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop) throws Exception {
	Set<String> names = new LinkedHashSet<>();
	Set<Long> skip = new HashSet<>();
	int picked = 0;
	for(int i = 0; i < 5000; i++) {
	    ctx.check();
	    Area t = ctx.arrive(area);
	    List<Gob> items = ctx.gobs(BotContext.inarea(t).and(g -> !skip.contains(g.id) && ground(g, crop)));
	    if(items.isEmpty())
		break;
	    if(ctx.freeslots(ctx.maininv()) <= RESERVE) {
		ctx.note("Inventory nearly full: storing what was picked up");
		store(ctx, names);
		if(ctx.freeslots(ctx.maininv()) <= RESERVE) {
		    ctx.log("Farm: the inventory is still full after storing; leaving the rest on the ground");
		    break;
		}
		continue;
	    }
	    Gob g = ctx.nearest(items);
	    ctx.note("Picking up %s from the field (%d left)", short_(BotContext.resname(g)), items.size());
	    if(!ctx.approach(g, 1.0 * MCache.tilesz.x)) {
		skip.add(g.id);
		continue;
	    }
	    Map<String, Integer> before = counts(ctx);
	    ctx.rclick(g);
	    long id = g.id;
	    if(!ctx.waitfor(() -> ctx.gobs(x -> x.id == id).isEmpty(), 4000)) {
		skip.add(id);
		continue;
	    }
	    ctx.sleep(200);
	    picked++;
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0))
		    names.add(e.getKey());
	    }
	}
	if(picked > 0)
	    ctx.log("Farm: picked up %d item(s) from the field (%s)", picked, String.join(", ", shorts(names)));
	if(!names.isEmpty() && (count(ctx, names) > 0))
	    store(ctx, names);
    }

    /** Is g an item the crop's harvest dropped on the ground? */
    private static boolean ground(Gob g, Crops.Crop crop) {
	String r = BotContext.resname(g);
	if((r == null) || r.contains("stockpile") || r.contains("barrel") || r.startsWith("gfx/terobjs/plants/"))
	    return(false);
	if(!crop.ground.isEmpty())
	    return(r.contains(crop.ground));
	return(r.startsWith("gfx/invobjs/") || r.contains("/items/"));
    }

    private static List<String> shorts(Collection<String> rs) {
	List<String> ret = new ArrayList<>();
	for(String r : rs)
	    ret.add(short_(r));
	return(ret);
    }

    /** Plowed tiles in the area with no plant on them. */
    private static int freetiles(BotContext ctx, Area tiles) {
	return(freelist(ctx, tiles).size());
    }

    /** The plowed tiles in the area with no plant on them. */
    private static List<Coord> freelist(BotContext ctx, Area tiles) {
	Set<Coord> taken = new HashSet<>();
	for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named("gfx/terobjs/plants/"))))
	    taken.add(g.rc.floor(MCache.tilesz));
	List<Coord> free = new ArrayList<>();
	for(Coord t : tiles) {
	    if(ctx.plowed(t) && !taken.contains(t))
		free.add(t);
	}
	return(free);
    }

    /**
     * Plants the free tiles the game's planting walk didn't reach (owner: it
     * got stuck on an object, as it walks straight): one at a time, walking
     * next to each with our pathfinder (around objects), then planting just
     * that tile. Returns how many were planted.
     */
    private static int plantsingly(BotContext ctx, Area tiles, String item, int per) {
	Set<String> it = Collections.singleton(item);
	List<Coord> free = freelist(ctx, tiles);
	Coord2d me = ctx.mypos();
	if(me != null)
	    free.sort(Comparator.comparingDouble(t -> BotContext.tilecenter(t).dist(me)));
	int n = 0;
	for(Coord t : free) {
	    ctx.check();
	    if(count(ctx, it) < per)
		break;
	    ctx.note("Planting the tile at %s that the game's planting walk didn't reach", t);
	    if(!ctx.walk(BotContext.tilecenter(t), 1.2 * MCache.tilesz.x)) {
		ctx.log("Farm: can't get to the free tile at %s; leaving it", t);
		continue;
	    }
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(item.equals(BotContext.itemname(o))) {
		    w = o;
		    break;
		}
	    }
	    if(w == null)
		break;
	    ctx.iactshift(BotContext.single(w));
	    if(!ctx.selectarea(Area.sized(t, Coord.of(1, 1)), UI.MOD_SHIFT, 3000))
		continue;
	    ctx.sleep(800);
	    ctx.waitquiet(1000, 30000);
	    if(!freelist(ctx, tiles).contains(t))
		n++;
	}
	return(n);
    }

    private static String short_(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    /** How many of each item the main inventory holds (a stack counts what is in it). */
    private static Map<String, Integer> counts(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, BotContext.units(w), Integer::sum);
	}
	return(ret);
    }

    private static int count(BotContext ctx, Set<String> names) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(names.contains(BotContext.itemname(w)))
		n += BotContext.units(w);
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
