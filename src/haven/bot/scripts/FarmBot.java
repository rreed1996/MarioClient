package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.Predicate;

/**
 * farm area=NAME crop=NAME mode=bulk stage=N replant=any|seeds|produce item=RES extras=store|leave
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
	/* Multi-stage crops (owner, 2026-12-05: like farmq): the stage to
	 * harvest at is a number typed in (stage=); fully grown plants are
	 * always harvested, plants in between wait. Old jobs' harvest=seeds|any
	 * mean the crop's seed stage, harvest=produce fully grown only. What to
	 * replant with stays a setting: seeds, produce or any. */
	int pref = -1;
	if(multi) {
	    String st = arg(args, "stage", "").trim();
	    if(!st.isEmpty()) {
		try {
		    pref = Integer.parseInt(st);
		} catch(NumberFormatException e) {
		    throw(new IllegalArgumentException("Harvest at stage: \"" + st + "\" isn't a number"));
		}
	    } else if(args.containsKey("harvest") && !arg(args, "harvest", "").toLowerCase().startsWith("prod")) {
		pref = crop.seedstage;
	    }
	}
	String rmode = multi ? arg(args, "replant", "any").toLowerCase() : "any";
	String crying = GameFacts.s("item.crying");
	/* Straw, fibres, leaves: store them (default) or leave them on the field to decay (owner, as farmq extras=leave). */
	boolean keepextras = !arg(args, "extras", "store").equalsIgnoreCase("leave");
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
	ctx.log("Farm: %s in %s (bulk%s)", crop.title, area.name, !multi ? "" : (((pref >= 0) ? (", harvested at stage " + pref + " or fully grown (stage " + crop.stage + ")") : (", harvested fully grown (stage " + crop.stage + ")")) + ", replant with " + rmode));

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
	/* Quality of what was harvested, per item, for the Information channel (owner). */
	Map<String, double[]> hq = new TreeMap<>();
	final Crops.Crop fc = crop;
	final int fh = pref;
	/*
	 * Owner (2026-12-04): "Only harvest when the whole field is ripe"
	 * (default on): any of the crop's plants in the field not ripe yet,
	 * no harvest this time. Except a harvest a run left half done (the
	 * field's mark from starting a harvest is still there): finish it.
	 */
	boolean harvestok = true;
	if(!arg(args, "whole", "yes").toLowerCase().startsWith("n")) {
	    final Area wt = tiles;
	    List<Gob> plants = ctx.gobs(BotContext.inarea(wt).and(g -> fc.gob().equals(BotContext.resname(g))));
	    int ripen = 0;
	    for(Gob g : plants) {
		if(harvestable(fc, fh, CropMarker.stage(g)))
		    ripen++;
	    }
	    if((ripen > 0) && (ripen < plants.size())) {
		if(unfinished(area)) {
		    ctx.log("Farm: %d of %d plants ripe in %s, but a harvest here was left half done: finishing it", ripen, plants.size(), area.name);
		} else {
		    ctx.log("Farm: %d of %d plants ripe in %s; waiting until all are ripe (Only harvest when the whole field is ripe)", ripen, plants.size(), area.name);
		    harvestok = false;
		    recheck(ctx, args, area, ripen, plants.size());
		}
	    }
	}
	if(harvestok)
	    unfinished(area, true);
	while(harvestok) {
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
		tally(ctx, got, hq);
		store(ctx, got, reserve(ctx, area, items.get(multi || seedmain), multi ? crop.pertile(true) : crop.pertile));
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
	    if(!ctx.choose(GameFacts.s("menu.harvest"), 2500)) {
		skip.add(p.id);
		continue;
	    }
	    long id = p.id;
	    /* Wait for the plant to go, but not 15 s for a Harvest the game
	     * ignored (owner's millet run: the character was still finishing the
	     * plants the first Harvest took): once the character has stood idle
	     * for 2 s with the plant still there, the next round tries again. */
	    {
		long t0 = System.currentTimeMillis(), idle = t0;
		while(System.currentTimeMillis() - t0 < 15000) {
		    if(ctx.gobs(g -> g.id == id).isEmpty())
			break;
		    ctx.sleep(150);
		    long now = System.currentTimeMillis();
		    if(ctx.busy())
			idle = now;
		    else if((now - idle >= 2000) && (now - t0 >= 2000))
			break;
		}
	    }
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
		/* Owner: any onion can come out "crying"; never learned as the
		 * crop's item (it could be the first one a harvest gives), never
		 * replanted. */
		if(e.getKey().contains(crying))
		    continue;
		boolean seed = multi ? e.getKey().contains("seed") : seedmain;
		/* Seed crops: only the seeds are what is replanted. A radish
		 * harvest also gives radishes (owner); those are stored, or
		 * dropped with extras=leave. */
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
	    /* Owner (as farmq): with extras left, what isn't replanted (radishes,
	     * crying onions) goes on the ground right after each harvest, so it
	     * never takes room in the inventory. */
	    if(!keepextras) {
		Set<String> drop = new LinkedHashSet<>(got);
		drop.removeAll(items.values());
		drop.removeIf(nm -> seedmain && nm.contains("seed"));
		dropall(ctx, drop);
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
		for(Gob g : ctx.gobs(BotContext.inarea(ft).and(BotContext.named(GameFacts.s("dir.plants"))))) {
		    String r = BotContext.resname(g);
		    if(r != null)
			seen.merge(r + " (stage " + CropMarker.stage(g) + ")", 1, Integer::sum);
		}
		if(!seen.isEmpty())
		    ctx.log("Farm: no %s plants (%s) in %s, but these: %s", crop.title, crop.gob(), area.name, seen);
	    }
	} else {
	    ctx.log("Farm: harvested %d %s", harvested, crop.title);
	    tally(ctx, got, hq);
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
	    collect(ctx, area, crop, true, keepextras);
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

	/* Owner: always replant with the best there is, so the fresh harvest
	 * goes into storage too, and the replanting fetches the best of all of
	 * it (excess quality seeds first, then fetch mode=best). */
	if(!keep.isEmpty() && (count(ctx, keep) > 0)) {
	    ctx.note("Storing the harvested %s, to replant with the best in storage", String.join(", ", keep));
	    store(ctx, keep, reserve(ctx, area, items.get(multi || seedmain), multi ? crop.pertile(true) : crop.pertile));
	}
	int planted = 0;
	failed.clear();
	/* Quality of what was planted: {seeds, quality x seeds, lowest, highest} (owner: posted at the end). */
	double[] pq = {0, 0, Double.MAX_VALUE, -1};
	/* Excess quality seeds/produce (owner): used up before the bulk ones.
	 * Items whose excess areas are empty (or that have none) are listed here. */
	Set<String> noexcess = new HashSet<>();
	for(int trip = 1; trip <= 50; trip++) {
	    ctx.check();
	    tiles = ctx.arrive(area);
	    int free = freetiles(ctx, tiles);
	    if(free == 0) {
		if(failed.isEmpty())
		    ctx.log((planted == 0) ? "Farm: no free plowed tiles to replant" : "Farm: the field is fully planted");
		else
		    ctx.log("Farm: planted all it could; %d tile(s) the game wouldn't plant, left empty: %s (see why above)", failed.size(), failed);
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
		int need = free * s.per;
		if(!noexcess.contains(s.item) && !fromexcess(ctx, s.item, need))
		    noexcess.add(s.item);
		/* Only seeds above the Dump list cut-off count: low ones carried to replant with are used after the better ones from storage (owner). */
		int have = countok(ctx, s.item);
		if(have < need) {
		    ctx.log("Farm: %d tiles to replant (trip %d), %d %s carried; fetching up to %d more", free, trip, have, short_(s.item), need - have);
		    /* Not fatal: plant what there is, or try the next item.
		     * Owner: the best of all bulk storage (BulkSource), not the nearest area. */
		    try {
			BulkSource.fetch(ctx, s.item, need - have);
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
	    Map<Double, Integer> qbefore = qunits(ctx, use.item);
	    int failed0 = failed.size();
	    tiles = ctx.arrive(area);
	    ctx.note("Replanting up to %d of %d tiles with %s (trip %d)", Math.min(count(ctx, it) / use.per, free), free, short_(use.item), trip);
	    /* Planting passes: each plants the field from one stack (a seed stack
	     * of 50 does 10 tiles), so go again while it lasts and tiles remain. */
	    for(int pass = 0; pass < 30; pass++) {
		ctx.check();
		int f0 = freetiles(ctx, tiles);
		if((f0 == 0) || (count(ctx, it) < use.per))
		    break;
		gather(ctx, use.item, use.per);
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
	    plantedq(qbefore, qunits(ctx, use.item), pq);
	    int done = free - freetiles(ctx, tiles) - (failed.size() - failed0);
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
	if((crop.ground != null) && !crop.collectfirst) {
	    if(keepextras)
		collect(ctx, area, crop);
	    else
		ctx.log("Farm: leaving the %s on the field (extras=leave)", crop.ground.isEmpty() ? "dropped items" : crop.ground);
	}

	/* Owner: one line in #information for every bulk run. */
	double[] h = null;
	for(String nm : new String[] {items.get(multi ? false : seedmain), items.get(multi ? true : !seedmain)}) {
	    if((h == null) && (nm != null) && hq.containsKey(nm) && (hq.get(nm)[0] > 0))
		h = hq.get(nm);
	}
	Notify.info("%s", summary(crop.title, h, harvested, pq, planted));
	/* The whole job is done: no half-done harvest left here. */
	unfinished(area, false);
    }

    /** Is a plant at this stage to be harvested? Multi-stage: per the setting (seeds, produce or any). */
    /*
     * Owner (2026-12-04): a partly ripe field posts its percentage in
     * #information and, in a scheduled run, asks the Scheduler for a
     * one-time re-check of just this farm step (same settings) after
     * "Check again after (minutes)" (recheck=, default 60; 0: only post).
     * The re-check job carries since= (when the field was first found
     * partly ripe); after 24 h without ripening: an alert, no more.
     * The request: a line in recheck.req (schedule id, minutes, field id,
     * field name, job line), read by the Scheduler (SchedulerApp).
     */
    public static final String RECHECKREQ = "recheck.req";
    static final long RECHECKMAX = 24L * 60 * 60 * 1000;

    private static void recheck(BotContext ctx, Map<String, String> args, Areas.Area area, int ripen, int total) {
	int pct = (int)Math.floor(100.0 * ripen / Math.max(1, total));
	int mins;
	try {
	    mins = Math.max(0, Integer.parseInt(arg(args, "recheck", "60").trim()));
	} catch(NumberFormatException e) {
	    mins = 60;
	}
	long now = System.currentTimeMillis(), since;
	try {
	    since = Long.parseLong(arg(args, "since", Long.toString(now)));
	} catch(NumberFormatException e) {
	    since = now;
	}
	String head = String.format("%s: %d%% ripe (%d of %d)", area.name, pct, ripen, total);
	if(mins == 0) {
	    Notify.info("%s; not harvested (whole field not ripe)", head);
	    return;
	}
	if(now - since > RECHECKMAX) {
	    Notify.info("%s; still not all ripe after 24 h of re-checks, so no more re-checks", head);
	    Notify.alert("recheck" + area.id, "%s has been partly ripe for over 24 hours (%d%%): check the field (a dead row? the right crop?)", area.name, pct);
	    return;
	}
	if(Notify.RUN.isEmpty()) {
	    Notify.info("%s; not harvested (started by hand, so no re-check is scheduled)", head);
	    return;
	}
	/* The same step again, its settings kept, carrying when this began. */
	Map<String, String> vals = new LinkedHashMap<>();
	for(Map.Entry<String, String> e : args.entrySet()) {
	    if(!e.getKey().equals("since"))
		vals.put(e.getKey(), e.getValue());
	}
	vals.put("since", Long.toString(since));
	String job = BotParams.job("farm", vals);
	String when = new java.text.SimpleDateFormat("HH:mm").format(new Date(now + mins * 60000L));
	try {
	    java.nio.file.Path f = Store.dir().resolve(RECHECKREQ);
	    String ln = String.join("\t", Notify.RUN, Integer.toString(mins), Integer.toString(area.id), area.name.replace('\t', ' '), job.replace('\t', ' ')) + "\n";
	    java.nio.file.Files.write(f, ln.getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
	    Notify.info("%s; checking again at %s", head, when);
	} catch(java.io.IOException e) {
	    ctx.log("Farm: couldn't ask for a re-check (%s)", e.getMessage());
	    Notify.info("%s; not harvested", head);
	}
    }

    /* Fields whose harvest was started and not yet finished (farmunfinished.txt, area ids; this computer). */
    private static final String UNFINISHED = "farmunfinished.txt";

    static boolean unfinished(Areas.Area a) {
	return(Store.read(UNFINISHED).contains(Integer.toString(a.id)));
    }

    static void unfinished(Areas.Area a, boolean on) {
	List<String> l = new ArrayList<>(Store.read(UNFINISHED));
	String id = Integer.toString(a.id);
	l.remove(id);
	if(on)
	    l.add(id);
	Store.write(UNFINISHED, l);
    }

    /** Harvest now? Fully grown always; multi-stage crops also at exactly the stage typed in (pref; -1: none). Same rule as farmq. */
    private static boolean harvestable(Crops.Crop c, int pref, int stage) {
	return(QualityFarmBot.ripe(c, c.group.equals(Crops.MULTI) ? pref : -1, stage));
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
    /**
     * Owner: a tile takes 5 seeds from one stack, so stacks of 3 or 4 left
     * over plant nothing even when together they'd do. While the biggest
     * stack is under a tile's worth and there are enough in all, the
     * smallest is picked up and dropped on the biggest, which merges them.
     * Returns whether the biggest stack now holds a tile's worth.
     */
    static boolean gather(BotContext ctx, String item, int per) {
	for(int tries = 0; tries < 20; tries++) {
	    WItem big = null, small = null;
	    int total = 0;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(!item.equals(BotContext.itemname(o)))
		    continue;
		int u = BotContext.units(o);
		total += u;
		if((big == null) || (u > BotContext.units(big)))
		    big = o;
	    }
	    if(big == null)
		return(false);
	    if(BotContext.units(big) >= per)
		return(true);
	    if(total < per)
		return(false);
	    for(WItem o : ctx.items(ctx.maininv())) {
		if((o != big) && item.equals(BotContext.itemname(o)) && ((small == null) || (BotContext.units(o) < BotContext.units(small))))
		    small = o;
	    }
	    if(small == null)
		return(false);
	    final WItem target = big;
	    final int tn = BotContext.units(big);
	    ctx.note("Merging a stack of %d %s onto the stack of %d (a tile takes %d from one stack)", BotContext.units(small), short_(item), tn, per);
	    ctx.take(small);
	    if(!ctx.waitfor(ctx::holding, 3000))
		return(false);
	    ctx.itemact(target);
	    if(!ctx.waitfor(() -> !ctx.holding() && (BotContext.units(target) > tn), 3000)) {
		ctx.putback();
		ctx.log("Farm: couldn't merge the small %s stacks", short_(item));
		return(false);
	    }
	}
	return(false);
    }

    private static boolean plantpass(BotContext ctx, Area tiles, String item, boolean first) {
	/* The best stack first (owner: seeds below the cut-off, kept to fill a
	 * gap, go in only after the better ones), then the bigger one. */
	WItem w = null, big = null;
	for(WItem o : ctx.items(ctx.maininv())) {
	    if(!item.equals(BotContext.itemname(o)))
		continue;
	    if((big == null) || (BotContext.units(o) > BotContext.units(big)))
		big = o;
	    /* A stack under a tile's worth (5 seeds) can't plant one (owner): not chosen for being best. */
	    if(BotContext.units(o) < 5)
		continue;
	    if((w == null) || (BotContext.q(o) > BotContext.q(w)) || ((BotContext.q(o) == BotContext.q(w)) && (BotContext.units(o) > BotContext.units(w))))
		w = o;
	}
	if(w == null)
	    w = big;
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
	collect(ctx, area, crop, false, true);
    }

    static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepseeds) throws Exception {
	collect(ctx, area, crop, keepseeds, true);
    }

    /**
     * Drops every carried item named in names on the ground where the
     * character stands (extras=leave: they decay there). Returns how many.
     */
    static int dropall(BotContext ctx, Set<String> names) {
	int n = 0;
	if(names.isEmpty())
	    return(0);
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(names.contains(BotContext.itemname(w))) {
		ctx.drop(w);
		ctx.sleep(150);
		n++;
	    }
	}
	if(n > 0)
	    ctx.note("Dropped %d item(s) that aren't replanted (extras=leave)", n);
	return(n);
    }

    /** What opening gave that isn't seeds (leaves, slices), dropped with extras=leave. */
    private static Set<String> notseeds(Set<String> got) {
	Set<String> ret = new LinkedHashSet<>();
	for(String nm : got) {
	    if(!nm.contains("seed"))
		ret.add(nm);
	}
	return(ret);
    }

    /**
     * Picks up the items the harvest dropped on the ground in the field
     * (straw, fibres...; owner: valuable, hours before they despawn) and
     * stores them, in trips at 5 free squares like the harvest. Crops whose
     * ground item must be opened for its seeds (owner: Split a head of
     * lettuce; Slice a watermelon or pumpkin) have each one opened as soon
     * as it is picked up, and the seeds it gives are learned. keepseeds:
     * seeds stay in the inventory for replanting (stored only when the
     * inventory is still full after storing the rest). keepextras false
     * (extras=leave): what opening gives besides seeds (leaves, slices) is
     * dropped right after each opening (owner, as farmq).
     */
    static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepseeds, boolean keepextras) throws Exception {
	Set<String> names = new LinkedHashSet<>(), picked = new LinkedHashSet<>(), noproc = new HashSet<>();
	Set<Long> skip = new HashSet<>();
	int n = 0;
	for(int i = 0; i < 5000; i++) {
	    ctx.check();
	    Area t = ctx.arrive(area);
	    List<Gob> items = ctx.gobs(BotContext.inarea(t).and(g -> !skip.contains(g.id) && ground(g, crop)));
	    if(items.isEmpty())
		break;
	    Gob g = ctx.nearest(items);
	    ctx.note("Picking up %s from the field with Shift+right-click (%d left)", short_(BotContext.resname(g)), items.size());
	    if(!ctx.approach(g, 1.0 * MCache.tilesz.x)) {
		skip.add(g.id);
		continue;
	    }
	    Map<String, Integer> before = counts(ctx);
	    Set<Long> was = new HashSet<>();
	    for(Gob x : items)
		was.add(x.id);
	    int free0 = ctx.freeslots(ctx.maininv());
	    /*
	     * Owner (2026-12-04): Shift+right-click picks up the nearby items of
	     * the kind in one go, much faster than one by one. It can stop short
	     * of the farther ones on a large field, and the character can wander
	     * out of the field after items: so once the character has stopped,
	     * whatever is left in the field is picked up the same way again
	     * (the loop), and if it leaves the field it is stopped, walked back
	     * (arrive, next round) and the field looked over again.
	     */
	    ctx.clickgob(g, 3, UI.MOD_SHIFT);
	    Area near = t.margin(1);
	    boolean left = false;
	    long since = System.currentTimeMillis(), end = since + (10 * 60 * 1000);
	    ctx.waitfor(ctx::busy, 2000);
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(200);
		if(ctx.holding())
		    break;
		Coord2d me = ctx.mypos();
		if((me != null) && !near.contains(BotContext.tileof(me))) {
		    ctx.stopaction();
		    left = true;
		    break;
		}
		if(ctx.busy())
		    since = System.currentTimeMillis();
		else if(System.currentTimeMillis() - since >= 700)
		    break;
	    }
	    if(left)
		ctx.note("Left the field while picking up; going back to look for what is left");
	    ctx.sleep(200);
	    int got = 0;
	    for(long id : was) {
		if(ctx.gobs(x -> x.id == id).isEmpty())
		    got++;
	    }
	    if((got == 0) && !ctx.holding()) {
		/* Nothing picked up: no room left (the game stops picking up when
		 * the inventory is full), else this one can't be had. */
		if(ctx.freeslots(ctx.maininv()) == 0) {
		    ctx.note("The inventory is full: storing first");
		    store(ctx, names);
		    if(ctx.freeslots(ctx.maininv()) <= free0) {
			ctx.log("Farm: storing made no room; leaving the rest on the ground");
			break;
		    }
		} else {
		    skip.add(g.id);
		}
		continue;
	    }
	    /* Owner: no checking for room first. An item that doesn't fit lands
	     * on the cursor: drop it back on the ground, empty the inventory,
	     * and come back for it. */
	    if(ctx.holding()) {
		ctx.dropheld();
		ctx.waitfor(() -> !ctx.holding(), 3000);
		ctx.note("No room for %s: dropped it again, storing first", short_(BotContext.resname(g)));
		n += got;
		for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		    if(e.getValue() > before.getOrDefault(e.getKey(), 0))
			names.add(e.getKey());
		}
		int free = ctx.freeslots(ctx.maininv());
		/* Owner: every storage trip takes the seeds too, so there is room
		 * for the big items (pumpkins, melons); replanting fetches seeds
		 * back from storage as needed. */
		store(ctx, names);
		if(ctx.freeslots(ctx.maininv()) <= free) {
		    ctx.log("Farm: storing made no room; leaving the rest on the ground");
		    break;
		}
		continue;
	    }
	    n += got;
	    for(Map.Entry<String, Integer> e : counts(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    names.add(e.getKey());
		    picked.add(e.getKey());
		}
	    }
	    if(crop.proc != null) {
		Set<String> out = process(ctx, crop, picked, noproc);
		names.addAll(out);
		if(!keepextras)
		    dropall(ctx, notseeds(out));
	    }
	}
	if(n > 0)
	    ctx.log("Farm: picked up %d item(s) from the field (%s)", n, String.join(", ", shorts(names)));
	if(crop.proc != null) {
	    Set<String> out = process(ctx, crop, picked, noproc);
	    names.addAll(out);
	    if(!keepextras)
		dropall(ctx, notseeds(out));
	}
	storepicked(ctx, names, keepseeds);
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
    static Set<String> process(BotContext ctx, Crops.Crop crop, Set<String> picked, Set<String> noproc) {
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
	if((r == null) || r.contains("stockpile") || r.contains("barrel") || r.startsWith(GameFacts.s("dir.plants")))
	    return(false);
	/* Lettuce, watermelon, pumpkin (owner, as farmq): only the thing to
	 * open, by its exact name; leaves and slices lie there too. */
	if((crop.proc != null) && (crop.procgob != null))
	    return(r.equals(crop.procgob));
	if(!crop.ground.isEmpty())
	    return(r.contains(crop.ground));
	return(r.startsWith(GameFacts.s("dir.invitems")) || r.contains("/items/"));
    }

    private static List<String> shorts(Collection<String> rs) {
	List<String> ret = new ArrayList<>();
	for(String r : rs)
	    ret.add(short_(r));
	return(ret);
    }

    /** Plowed tiles in the area with no plant on them, less those the game refused this run. */
    private static int freetiles(BotContext ctx, Area tiles) {
	List<Coord> l = freelist(ctx, tiles);
	l.removeAll(failed);
	return(l.size());
    }

    /* Tiles the game wouldn't plant this run (owner: said why once, not retried every trip). Bots run one at a time. */
    private static final Set<Coord> failed = new HashSet<>();

    /** The plowed tiles in the area with no plant on them. */
    static List<Coord> freelist(BotContext ctx, Area tiles) {
	Set<Coord> taken = new HashSet<>();
	for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(GameFacts.s("dir.plants")))))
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
	free.removeAll(failed);
	Coord2d me = ctx.mypos();
	if(me != null)
	    free.sort(Comparator.comparingDouble(t -> BotContext.tilecenter(t).dist(me)));
	int n = 0;
	for(Coord t : free) {
	    ctx.check();
	    if(count(ctx, it) < per)
		break;
	    gather(ctx, item, per);
	    ctx.note("Planting the tile at %s that the game's planting walk didn't reach", t);
	    if(!ctx.walk(BotContext.tilecenter(t), 1.2 * MCache.tilesz.x)) {
		ctx.log("Farm: can't get to the free tile at %s; leaving it", t);
		continue;
	    }
	    /* The biggest stack: a small leftover stack (under a tile's worth of seeds) plants nothing. */
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(item.equals(BotContext.itemname(o)) && ((w == null) || (BotContext.units(o) > BotContext.units(w))))
		    w = o;
	    }
	    if(w == null)
		break;
	    long t0 = System.currentTimeMillis();
	    ctx.iactshift(BotContext.single(w));
	    if(!ctx.selectarea(Area.sized(t, Coord.of(1, 1)), UI.MOD_SHIFT, 3000)) {
		ctx.log("Farm: no planting cursor for the tile at %s (from a stack of %d)", t, BotContext.units(w));
		continue;
	    }
	    ctx.sleep(800);
	    ctx.waitquiet(1000, 30000);
	    if(!freelist(ctx, tiles).contains(t)) {
		n++;
	    } else {
		/* Owner: say why, so a blocked tile can be found and cleared. */
		String why = (ctx.gui.lastmsgat >= t0) ? ctx.gui.lastmsgtext : null;
		List<String> on = new ArrayList<>();
		for(Gob g : ctx.gobs(BotContext.inarea(Area.sized(t, Coord.of(1, 1))))) {
		    String r = BotContext.resname(g);
		    if(r != null)
			on.add(short_(r));
		}
		ctx.log("Farm: the tile at %s wasn't planted%s%s", t,
			(why != null) ? ("; the game said: \"" + why + "\"") : "; the game gave no message",
			on.isEmpty() ? "" : ("; on it: " + String.join(", ", on)));
		failed.add(t);
	    }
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

    /** Adds the carried items named in names to the harvest quality tally: per item {units, quality x units, min, max}. */
    static void tally(BotContext ctx, Set<String> names, Map<String, double[]> hq) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    double q = BotContext.q(w);
	    if((nm == null) || !names.contains(nm) || (q < 0))
		continue;
	    int u = Math.max(1, BotContext.units(w));
	    double[] s = hq.computeIfAbsent(nm, k -> new double[] {0, 0, Double.MAX_VALUE, -1});
	    s[0] += u;
	    s[1] += q * u;
	    s[2] = Math.min(s[2], q);
	    s[3] = Math.max(s[3], q);
	}
    }

    /** The carried units of item by quality (a stack counts at its quality, the average of what is in it). */
    static Map<Double, Integer> qunits(BotContext ctx, String item) {
	Map<Double, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    double q = BotContext.q(w);
	    if(item.equals(BotContext.itemname(w)) && (q >= 0))
		ret.merge(q, Math.max(1, BotContext.units(w)), Integer::sum);
	}
	return(ret);
    }

    /*
     * Adds what a planting trip used to acc {units, quality x units, lowest,
     * highest}: the units that left, per quality. Merging small stacks
     * during the trip moves units between qualities, so the per-quality
     * losses are scaled to the net number that left.
     */
    static void plantedq(Map<Double, Integer> before, Map<Double, Integer> after, double[] acc) {
	int net = 0, pos = 0;
	Map<Double, Integer> lost = new HashMap<>();
	for(Map.Entry<Double, Integer> e : before.entrySet()) {
	    int d = e.getValue() - after.getOrDefault(e.getKey(), 0);
	    net += d;
	    if(d > 0) {
		lost.put(e.getKey(), d);
		pos += d;
	    }
	}
	for(Map.Entry<Double, Integer> e : after.entrySet()) {
	    if(!before.containsKey(e.getKey()))
		net -= e.getValue();
	}
	if((net <= 0) || (pos <= 0))
	    return;
	double scale = (double)net / pos;
	for(Map.Entry<Double, Integer> e : lost.entrySet()) {
	    double u = e.getValue() * scale;
	    acc[0] += u;
	    acc[1] += e.getKey() * u;
	    acc[2] = Math.min(acc[2], e.getKey());
	    acc[3] = Math.max(acc[3], e.getKey());
	}
    }

    /**
     * The owner's end-of-run line (2026-12-04): "Bulk farming completed for
     * Wheat. Quality of harvest was 516.4 (498.0 / 530.2). Total tiles
     * harvested was 72. Quality of replanted field was 521.3 (516.0 /
     * 530.2). Total tiles replanted was 72." Average (lowest / highest).
     */
    static String summary(String crop, double[] h, int harvested, double[] p, int planted) {
	return(String.format("Bulk farming completed for %s. Quality of harvest was %s. Total tiles harvested was %d. Quality of replanted field was %s. Total tiles replanted was %d.",
			     crop, qtext(h, "nothing harvested"), harvested, qtext(p, "nothing replanted"), planted));
    }

    private static String qtext(double[] s, String none) {
	if((s == null) || (s[0] <= 0))
	    return("- (" + none + ")");
	return(String.format(Locale.ROOT, "%.1f (%.1f / %.1f)", s[1] / s[0], s[2], s[3]));
    }

    /** "; seed-flax q24.1 (q20.0-q27.5, 140)" for each tallied item. */
    static String qline(Map<String, double[]> hq) {
	StringBuilder b = new StringBuilder();
	for(Map.Entry<String, double[]> e : hq.entrySet()) {
	    double[] s = e.getValue();
	    if(s[0] <= 0)
		continue;
	    b.append(String.format("; %s q%.1f (q%.1f-q%.1f, %.0f)", short_(e.getKey()), s[1] / s[0], s[2], s[3], s[0]));
	}
	return(b.toString());
    }

    /**
     * Owner: excess quality seeds/produce (areas with the excess role that
     * list the item under Put and Take) are planted before the bulk ones.
     * The carried bulk copies go back to storage first, then up to need are
     * taken from the excess areas, nearest first. Returns false once the
     * excess areas have no more of it (or there are none).
     */
    static boolean fromexcess(BotContext ctx, String item, int need) throws Exception {
	List<Areas.Area> xs = ctx.areas.excessfor(ctx.lc, item);
	if(xs.isEmpty())
	    return(false);
	Set<String> si = Collections.singleton(item);
	Predicate<WItem> want = w -> item.equals(BotContext.itemname(w));
	/* Only excess in the inventory: bulk copies carried (the harvest) go back. */
	if(count(ctx, si) > 0) {
	    ctx.note("Storing the carried %s, to plant with excess quality ones first", short_(item));
	    store(ctx, si);
	}
	int base = count(ctx, si);
	for(Areas.Area x : xs) {
	    ctx.check();
	    if((count(ctx, si) >= need) || (ctx.freeslots(ctx.maininv()) == 0))
		break;
	    ctx.note("Taking excess quality %s from %s", short_(item), x.name);
	    FetchBot.fromcontainers(ctx, ctx.arrive(x), want, () -> need - count(ctx, si), true);
	}
	int got = count(ctx, si) - base;
	ctx.log("Farm: %d excess quality %s taken%s", got, short_(item), (count(ctx, si) < need) && (ctx.freeslots(ctx.maininv()) > 0) ? " (no more there; the rest comes from bulk storage)" : "");
	/* Room left and still short: the excess areas are empty. */
	return((count(ctx, si) >= need) || (ctx.freeslots(ctx.maininv()) == 0));
    }

    /** Stores just these items in their areas (deposit only=...). */
    static void store(BotContext ctx, Set<String> names) throws Exception {
	store(ctx, names, 0);
    }

    /** Stores names; reserve: units of the replant item below the Dump list cut-off to keep carried (see reserve). */
    static void store(BotContext ctx, Set<String> names, int reserve) throws Exception {
	if(names.isEmpty())
	    return;
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names) + ((reserve > 0) ? (" reserve=" + reserve) : "")))
	    ctx.mgr().runstep(st);
    }

    /** Carried units of item not below its Dump list cut-off. */
    static int countok(BotContext ctx, String item) {
	DumpList dl = DumpList.get();
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(item.equals(BotContext.itemname(w)) && !dl.dumpslow(item, BotContext.q(w)))
		n += Math.max(1, BotContext.units(w));
	}
	return(n);
    }

    /*
     * Owner (2026-12-04): seeds below the Dump list cut-off are dumped only
     * when storage holds enough better ones to replant the whole field;
     * else the best of them are stored with the good ones (not carried: that
     * filled the inventory), enough to make up the difference, and only the
     * rest is dumped. Returns how many: the field's plowed tiles x per tile,
     * less the good ones carried and every seed in the bulk storage areas
     * (read now). Replanting takes the best from storage and plants the best
     * stack first.
     */
    static int reserve(BotContext ctx, Areas.Area field, String item, int per) {
	if(item == null)
	    return(0);
	DumpList dl = DumpList.get();
	int low = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(item.equals(BotContext.itemname(w)) && dl.dumpslow(item, BotContext.q(w)))
		low += Math.max(1, BotContext.units(w));
	}
	if(low == 0)
	    return(0);
	Area t = field.tiles(ctx.lc);
	if(t == null)
	    return(low);	/* Can't tell the field's size: keep them all. */
	int plowed = 0;
	for(Coord c : t) {
	    if(ctx.plowed(c))
		plowed++;
	}
	int need = (plowed * per) - countok(ctx, item);
	if(need <= 0)
	    return(0);
	/* Every seed in storage counts, whatever its quality (the ones stored
	 * below the cut-off on earlier trips are there to replant with too); read
	 * now, since this run's own storing changes the barrels. */
	int avail = 0;
	for(Areas.Area a : BulkSource.areas(ctx, item)) {
	    BulkSource.Reading r = BulkSource.survey(ctx, a, item);
	    if(r == null)
		continue;
	    for(BulkSource.Src s : r.srcs) {
		for(double[] st : s.stacks)
		    avail += (int)st[1];
	    }
	}
	int keep = Math.max(0, need - avail);
	if(keep > 0)
	    ctx.log("Farm: the field takes %d %s; storage has %d and %d good ones are carried: storing up to %d below the cut-off too, to replant with",
		    plowed * per, short_(item), avail, countok(ctx, item), keep);
	return(keep);
    }
}
