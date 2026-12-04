package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * farm area=NAME crop=NAME mode=bulk harvest=any|seeds|produce replant=any|seeds|produce item=RES
 *
 * The farming engine (owner's design, CROPS.md "Crop groups"). For now the
 * single-harvest produce group (onions, garlic) and the seeds-plus-ground-
 * item group (wheat, barley, millet, flax, hemp, pipeweed) and the multi-stage
 * group (carrot, turnip, leek: harvest at the seed stage, the produce
 * stage or any; replant with seeds, produce or any), bulk:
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
 * that, item= gives it. Quality farming is QualityFarmBot (farmq).
 */
public class FarmBot extends Bot {
    /** Store when this few free squares are left (owner: 5). */
    private static final int RESERVE = 5;

    /** An item to replant with and how many of it make one tile. */
    private static class Seed {
	final String item;
	final int per;
	Seed(String item, int per) {this.item = item; this.per = per;}
    }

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
	    throw(new IllegalArgumentException("For quality use the farmq bot (Farm for quality)"));
	boolean multi = crop.group.equals(Crops.MULTI);
	/* Multi-stage crops (owner): which stage to harvest and what to replant
	 * with are settings: seeds, produce or any. */
	String hmode = multi ? arg(args, "harvest", "any").toLowerCase() : "any";
	String rmode = multi ? arg(args, "replant", "any").toLowerCase() : "any";
	/* The crop's items: seeds and produce (one of them for the other groups).
	 * An item given here wins for this run; else the remembered ones, which
	 * a harvest confirms or corrects. */
	boolean seedmain = crop.group.equals(Crops.SEEDS);
	String given = arg(args, "item", "");
	Map<Boolean, String> items = new HashMap<>();
	Set<Boolean> confirmed = new HashSet<>();
	for(boolean seed : multi ? new boolean[] {true, false} : new boolean[] {seedmain}) {
	    String it = Crops.item(crop, seed);
	    if(!given.isEmpty() && (given.contains("seed") == seed)) {
		it = given;
		confirmed.add(seed);
	    }
	    items.put(seed, it);
	}
	ctx.log("Farm: %s in %s (bulk%s)", crop.title, area.name, multi ? (", harvest " + hmode + ", replant with " + rmode) : "");

	/* 2-5: harvest, storing in trips. */
	Area tiles = ctx.arrive(area);
	Set<String> got = new LinkedHashSet<>();
	for(String it : items.values()) {
	    if(it != null)
		got.add(it);
	}
	Set<Long> skip = new HashSet<>();
	/* Ripe plants seen; those gone at the end were harvested (one Harvest
	 * can take several: the game carries on to neighbouring ripe ones). */
	Set<Long> seenripe = new HashSet<>();
	final Crops.Crop fc = crop;
	final String fh = hmode;
	while(true) {
	    ctx.check();
	    final Area ft = tiles;
	    List<Gob> ripe = ctx.gobs(BotContext.inarea(ft).and(g -> fc.gob().equals(BotContext.resname(g)))
				      .and(g -> !skip.contains(g.id) && harvestable(fc, fh, CropMarker.stage(g))));
	    for(Gob g : ripe)
		seenripe.add(g.id);
	    if(ripe.isEmpty())
		break;
	    if(full(ctx, got)) {
		ctx.note("Inventory nearly full: storing the harvest");
		store(ctx, got);
		tiles = ctx.arrive(area);
		if(full(ctx, got)) {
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
	     * rather than interrupt it with the next right-click, but stop it
	     * when room runs short, so nothing is ever left over (owner: carry
	     * to storage, never drop). */
	    long since = System.currentTimeMillis(), end = since + (10 * 60 * 1000);
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(200);
		if(full(ctx, got)) {
		    if(ctx.busy())
			ctx.stopaction();
		    break;
		}
		if(ctx.busy())
		    since = System.currentTimeMillis();
		else if(System.currentTimeMillis() - since >= 500)	/* owner: 1.5 s was far too long a wait */
		    break;
	    }
	    /* What came into the inventory is the harvest; a harvest always
	     * sets the remembered item of its kind (seeds if "seed" is in the
	     * name), so a guessed item can't stay wrong. */
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() <= before.getOrDefault(e.getKey(), 0))
		    continue;
		got.add(e.getKey());
		boolean seed = multi ? e.getKey().contains("seed") : seedmain;
		/* Seed crops: only the seeds are what is replanted. A radish
		 * harvest also gives radishes (owner); those are just stored. */
		if(seedmain && !e.getKey().contains("seed"))
		    continue;
		if(!confirmed.contains(seed)) {
		    confirmed.add(seed);
		    String was = items.get(seed);
		    if(!e.getKey().equals(was)) {
			if(was == null)
			    ctx.log("Farm: %s gives %s (remembered)", crop.title, e.getKey());
			else
			    ctx.log("Farm: %s gives %s, not %s as remembered; remembering %s now", crop.title, e.getKey(), was, e.getKey());
			items.put(seed, e.getKey());
			Crops.learnitem(crop, seed, e.getKey());
		    }
		}
	    }
	}
	int harvested = 0;
	for(long gid : seenripe) {
	    if(ctx.gobs(g -> g.id == gid).isEmpty())
		harvested++;
	}
	if(harvested == 0) {
	    ctx.log("Farm: nothing to harvest in %s; going straight to planting", area.name);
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
	} else {
	    ctx.log("Farm: harvested %d %s", harvested, crop.title);
	}

	/*
	 * 6-9: replant, in as many trips as it takes. What with: the crop's
	 * item (onions; seeds for seed crops), or for multi-stage crops the
	 * seeds (5 a tile) and/or the produce (1 a tile), per the setting.
	 * Never harvested (e.g. a freshly plowed, empty field; owner): the item
	 * comes from the areas' Put/Take lists by the crop's name.
	 */
	/* Lettuce, watermelon, pumpkin (owner): the seeds come from what lies
	 * on the ground, opened in the inventory, so pick that up first. */
	if(crop.collectfirst && (crop.ground != null)) {
	    collect(ctx, area, crop, true);
	    String s = Crops.item(crop, true);
	    if(s != null)
		items.put(true, s);
	}
	List<Seed> order = new ArrayList<>();
	for(boolean seed : multi ? new boolean[] {true, false} : new boolean[] {seedmain}) {
	    if(multi && (rmode.equals("seeds") != seed) && !rmode.equals("any"))
		continue;
	    String it = items.get(seed);
	    if(it == null) {
		it = Crops.guessitem(crop, ctx.areas, seed);
		if(it != null) {
		    Crops.learnitem(crop, seed, it);
		    items.put(seed, it);
		    ctx.log("Farm: replanting %s with %s (from your areas' item lists)", crop.title, it);
		}
	    }
	    if(it != null)
		order.add(new Seed(it, multi ? crop.pertile(seed) : crop.pertile));
	}
	/* The replant items are kept; anything else harvested is stored now. */
	Set<String> keep = new HashSet<>();
	for(Seed s : order)
	    keep.add(s.item);
	Set<String> other = new LinkedHashSet<>(got);
	other.removeAll(keep);
	if(!other.isEmpty() && (count(ctx, other) > 0)) {
	    ctx.note("Storing the rest of the harvest");
	    store(ctx, other);
	}

	int planted = 0;
	for(int trip = 1; trip <= 50; trip++) {
	    ctx.check();
	    tiles = ctx.arrive(area);
	    int free = freetiles(ctx, tiles);
	    if(free == 0) {
		ctx.log((planted == 0) ? "Farm: no free plowed tiles to replant" : "Farm: the field is fully planted");
		break;
	    }
	    if(order.isEmpty())
		throw(new IllegalStateException("Don't know which item to replant " + crop.title + " with: put it in an area's Put or Take list (Bots > Areas), harvest it once, or give item=..."));
	    /* Seeds first (owner: produce has other uses, seeds few), then the
	     * produce: for each in that order, top up from storage what is short
	     * of the tiles left, and use the first one there is enough of. */
	    Seed use = null;
	    for(Seed s : order) {
		Set<String> si = Collections.singleton(s.item);
		int have = count(ctx, si), need = free * s.per;
		if(have < need) {
		    ctx.log("Farm: %d tiles to replant (trip %d), %d %s carried; fetching up to %d more", free, trip, have, short_(s.item), need - have);
		    /* Not fatal: plant what there is, or try the next item. */
		    try {
			for(BotManager.Step st : ctx.mgr().parsejob("fetch item=" + s.item + " count=" + (need - have)))
			    ctx.mgr().runstep(st);
		    } catch(BotContext.Stopped e) {
			throw(e);
		    } catch(Exception e) {
			ctx.log("Farm: couldn't fetch %s (%s)", short_(s.item), e.getMessage());
		    }
		}
		if(count(ctx, si) >= s.per) {
		    use = s;
		    break;
		}
	    }
	    if(use == null) {
		if(planted == 0)
		    throw(new IllegalStateException("Nothing to replant " + crop.title + " with (none carried or fetched)"));
		ctx.log("Farm: nothing more to replant with; %d tiles stay empty", free);
		break;
	    }
	    Set<String> it = Collections.singleton(use.item);
	    tiles = ctx.arrive(area);
	    ctx.note("Replanting up to %d of %d tiles with %s (trip %d)", Math.min(count(ctx, it) / use.per, free), free, short_(use.item), trip);
	    /* Planting passes: each plants the field from one stack (a seed stack
	     * of 50 does 10 tiles), so go again while it lasts and tiles remain. */
	    for(int pass = 0; pass < 30; pass++) {
		ctx.check();
		int f0 = freetiles(ctx, tiles);
		if((f0 == 0) || (count(ctx, it) < use.per))
		    break;
		if(!plantpass(ctx, tiles, use.item, pass == 0))
		    break;
		if(freetiles(ctx, tiles) >= f0)
		    break;	/* No progress: blocked tiles, done below one by one. */
	    }
	    /* Tiles left over while we still carry enough: the game's walk got
	     * stuck (e.g. on an object); plant those one at a time. */
	    if((count(ctx, it) >= use.per) && (freetiles(ctx, tiles) > 0)) {
		int extra = plantsingly(ctx, tiles, use.item, use.per);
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
	if(!keep.isEmpty() && (count(ctx, keep) > 0))
	    store(ctx, keep);

	/* Seed crops drop an item on the ground (straw, fibres...): picked up
	 * and stored last (owner: valuable, either order works), once the
	 * seeds kept for replanting are planted or stored: before that the
	 * inventory was too full to pick anything up. */
	if((crop.ground != null) && !crop.collectfirst)
	    collect(ctx, area, crop);
    }

    /** Is a plant at this stage to be harvested? Multi-stage: per the setting (seeds, produce or any). */
    private static boolean harvestable(Crops.Crop c, String mode, int stage) {
	if(!c.group.equals(Crops.MULTI))
	    return(stage >= c.stage);
	boolean seeds = (stage == c.seedstage), produce = (stage >= c.stage);
	if(mode.startsWith("seed"))
	    return(seeds);
	if(mode.startsWith("prod"))
	    return(produce);
	return(seeds || produce);
    }

    /**
     * Time to store: 5 or fewer free squares (owner), or no room left for
     * two more of the biggest item being carried (a leek is 1x3: five free
     * squares scattered about don't hold one).
     */
    private static boolean full(BotContext ctx, Set<String> got) {
	Inventory inv = ctx.maininv();
	if(ctx.freeslots(inv) <= RESERVE)
	    return(true);
	for(WItem w : ctx.items(inv)) {
	    if(got.contains(BotContext.itemname(w))) {
		Coord sz = BotContext.itemsize(w);
		if(((sz.x > 1) || (sz.y > 1)) && (ctx.fitcount(inv, sz) < 2))
		    return(true);
	    }
	}
	return(false);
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
    static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop) throws Exception {
	collect(ctx, area, crop, false);
    }

    /**
     * Picks up the items the harvest dropped on the ground in the field
     * (straw, fibres...; owner: valuable, hours before they despawn) and
     * stores them, in trips at 5 free squares like the harvest. Crops whose
     * ground item must be opened for its seeds (owner: Split a head of
     * lettuce; Slice a watermelon or pumpkin) have each one opened as soon
     * as it is picked up, and the seeds it gives are learned. keepseeds:
     * seeds stay in the inventory for replanting (stored only when the
     * inventory is still full after storing the rest).
     */
    static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepseeds) throws Exception {
	Set<String> names = new LinkedHashSet<>(), picked = new LinkedHashSet<>(), noproc = new HashSet<>();
	Set<Long> skip = new HashSet<>();
	int n = 0;
	for(int i = 0; i < 5000; i++) {
	    ctx.check();
	    Area t = ctx.arrive(area);
	    List<Gob> items = ctx.gobs(BotContext.inarea(t).and(g -> !skip.contains(g.id) && ground(g, crop)));
	    if(items.isEmpty())
		break;
	    if(noroom(ctx, crop)) {
		ctx.note("Inventory nearly full: storing what was picked up");
		storepicked(ctx, names, keepseeds);
		if(noroom(ctx, crop) && keepseeds)
		    store(ctx, names);
		if(noroom(ctx, crop)) {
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
	    /* Shift+right-click picks up every nearby item of the kind at once
	     * (owner's recording: lettuce heads came in 3+1+1 from single
	     * clicks); let the game go on until the inventory stops changing. */
	    ctx.clickgob(g, 3, UI.MOD_SHIFT);
	    long id = g.id;
	    if(!ctx.waitfor(() -> ctx.gobs(x -> x.id == id).isEmpty(), 4000)) {
		skip.add(id);
		continue;
	    }
	    ctx.sleep(300);
	    ctx.waitquiet(800, 15000);
	    /* A big item with no room went to the cursor: put it in, or store first. */
	    if(ctx.holding() && !ctx.putback()) {
		ctx.log("Farm: no room for %s; it is on the cursor", short_(BotContext.resname(g)));
		break;
	    }
	    n++;
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    names.add(e.getKey());
		    picked.add(e.getKey());
		}
	    }
	    if(crop.proc != null)
		names.addAll(process(ctx, crop, picked, noproc));
	}
	if(n > 0)
	    ctx.log("Farm: picked up %d item(s) from the field (%s)", n, String.join(", ", shorts(names)));
	if(crop.proc != null)
	    names.addAll(process(ctx, crop, picked, noproc));
	storepicked(ctx, names, keepseeds);
    }

    /** No room to pick up another: 5 free squares or fewer, or no space the size of the crop's ground item. */
    private static boolean noroom(BotContext ctx, Crops.Crop crop) {
	Inventory inv = ctx.maininv();
	if(ctx.freeslots(inv) <= RESERVE)
	    return(true);
	return((crop.proc != null) && (ctx.fitcount(inv, crop.procsz) < 1));
    }

    /** Stores what was picked up (and what opening it gave); seeds stay when keepseeds. */
    private static void storepicked(BotContext ctx, Set<String> names, boolean keepseeds) throws Exception {
	Set<String> s = new LinkedHashSet<>();
	for(String nm : names) {
	    if(!(keepseeds && nm.contains("seed")))
		s.add(nm);
	}
	if(!s.isEmpty() && (count(ctx, s) > 0))
	    store(ctx, s);
    }

    /**
     * Opens every picked-up item that offers the crop's option ("Split",
     * "Slice") in its menu, one by one. Items whose menu lacks it (a slice,
     * the seeds) are remembered in noproc and left alone. Returns what the
     * opening gave; seeds among it are learned as the crop's seeds.
     */
    private static Set<String> process(BotContext ctx, Crops.Crop crop, Set<String> picked, Set<String> noproc) {
	Set<String> got = new LinkedHashSet<>();
	for(int i = 0; i < 100; i++) {
	    ctx.check();
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(o);
		if((nm != null) && picked.contains(nm) && !noproc.contains(nm) && !nm.contains("seed")) {
		    w = o;
		    break;
		}
	    }
	    if(w == null)
		break;
	    String nm = BotContext.itemname(w);
	    Map<String, Integer> before = counts(ctx);
	    ctx.iact(w);
	    if(!ctx.choose(crop.proc, 2500)) {
		noproc.add(nm);
		continue;
	    }
	    final GItem gi = w.item;
	    ctx.waitfor(() -> {
		    for(WItem o : ctx.items(ctx.maininv()))
			if(o.item == gi) return(false);
		    return(true);
		}, 6000);
	    ctx.sleep(400);
	    ctx.note("%s: %s", crop.proc, short_(nm));
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    got.add(e.getKey());
		    if(e.getKey().contains("seed") && !e.getKey().equals(Crops.item(crop, true))) {
			ctx.log("Farm: %s gives %s (remembered)", crop.title, e.getKey());
			Crops.learnitem(crop, true, e.getKey());
		    }
		}
	    }
	}
	return(got);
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
    static List<Coord> freelist(BotContext ctx, Area tiles) {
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

    static String short_(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    /** How many of each item the main inventory holds (a stack counts what is in it). */
    static Map<String, Integer> counts(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, BotContext.units(w), Integer::sum);
	}
	return(ret);
    }

    static int count(BotContext ctx, Set<String> names) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(names.contains(BotContext.itemname(w)))
		n += BotContext.units(w);
	}
	return(n);
    }

    /** Stores just these items in their areas (deposit only=...). */
    static void store(BotContext ctx, Set<String> names) throws Exception {
	if(names.isEmpty())
	    return;
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
    }
}
