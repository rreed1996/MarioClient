package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.Predicate;
import static haven.bot.scripts.Farming.*;

/*
 * farm area=NAME crop=NAME mode=bulk stage=N replant=any|seeds|produce item=RES extras=store|leave
 * Bulk farming: harvest, store in trips, pick up ground items, replant
 * until the field is full, store the rest. See CROPS.md.
 */
public class FarmBot extends Bot {
    /* Store when this few free squares are left. */
    private static final int RESERVE = 5;

    /* An item to replant with and how many of it make one tile. */
    private static class Seed {
	final String item;
	final int per;
	Seed(String item, int per) {this.item = item; this.per = per;}
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	field(ctx, args, BOTH, new Result());
    }

    /* Parts of a field's run: farmall harvests every field before it replants any. */
    public static final int HARVEST = 1, REPLANT = 2, BOTH = HARVEST | REPLANT;

    /* What a field's harvest gave, kept for its replant part's summary line. */
    public static class Result {
	int harvested;
	Map<String, double[]> hq = new TreeMap<>();
    }

    /* This field's run started the stored/swilled count, so its post carries it. */
    private static boolean ownpost = false;

    static void field(BotContext ctx, Map<String, String> args, int phase, Result res) throws Exception {
	/* Storing and fetching keep to this field's own Seeds from area; a Swill field's surplus goes to swill. */
	/* The run's post says what was stored, swilled and dropped (farmall's fields: in its own post). */
	boolean own = Tally.startstore();
	boolean was = ownpost;
	ownpost = own;
	try(FieldLinks.Scope sc = FieldLinks.field(ctx.areas.byname(arg(args, "area", "")))) {
	    field0(ctx, args, phase, res);
	} finally {
	    ownpost = was;
	    if(own)
		Tally.stopstore();
	}
    }

    private static void field0(BotContext ctx, Map<String, String> args, int phase, Result res) throws Exception {
	boolean doharvest = (phase & HARVEST) != 0, doreplant = (phase & REPLANT) != 0;
	dropped.clear();
	String an = arg(args, "area", "");
	Areas.Area area = ctx.areas.byname(an);
	if(area == null)
	    throw(new IllegalArgumentException("No area called \"" + an + "\""));
	if(arg(args, "mode", "bulk").equalsIgnoreCase("quality"))
	    throw(new IllegalArgumentException("For quality use the farmq bot (Farm for quality)"));
	String cname = arg(args, "crop", "");
	if(cname.isEmpty()) {
	    for(String s : area.specs) {
		if(s.toLowerCase().startsWith("crop:") && cname.isEmpty())
		    cname = s.substring(5);
	    }
	}
	Crops.Crop crop = Crops.find(cname);
	/* Grapes, hops, peppercorn: trellis plants, harvested a column at a time and not replanted. */
	if(crop == null) {
	    TrellisQualityBot.Kind tk = TrellisFarm.kind(cname);
	    if(tk != null) {
		TrellisFarm.field(ctx, args, area, tk, doharvest, doreplant, res);
		return;
	    }
	    if(TrellisFarm.gone(cname))
		throw(new IllegalArgumentException(cname + " isn't farmed by the bots yet (trellis plants that go when harvested)"));
	}
	if(crop == null)
	    throw(new IllegalArgumentException("Which crop? Give the area a Crop role with the crop's name, or crop= one of: " + String.join(", ", Crops.names()) + ", grapes, hops, peppercorn"));
	boolean multi = crop.group.equals(Crops.MULTI);
	/*
	 * Multi-stage crops: stage= is an extra stage to harvest at. Old
	 * harvest=seeds|any means the seed stage, harvest=produce fully grown.
	 */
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
	/* Ground items: store them (default) or leave them on the field. */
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
	/* The plowed tiles set what the linked seed area keeps. */
	FieldLinks.count(ctx, area, tiles);
	Set<String> got = new LinkedHashSet<>();
	for(String it : items.values()) {
	    if(it != null)
		got.add(it);
	}
	Set<Long> skip = new HashSet<>();
	/* Ripe plants seen; those gone at the end were harvested (one Harvest
	 * can take several: the game carries on to neighbouring ripe ones). */
	Set<Long> seenripe = new HashSet<>();
	/* Quality of what was harvested, per item, for the Information channel. */
	Map<String, double[]> hq = new TreeMap<>();
	final Crops.Crop fc = crop;
	final int fh = pref;
	/*
	 * whole=yes: no harvest while any plant is unripe, unless a harvest was
	 * left unfinished.
	 */
	boolean harvestok = doharvest;
	if(doharvest && !arg(args, "whole", "yes").toLowerCase().startsWith("n")) {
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
		    recheck(ctx, args, area, area.name, ripen, plants.size(), "farm");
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
		Set<String> rp = replants(items, multi, seedmain, rmode);
		storeharvest(ctx, got, rp);
		if(full(ctx, got)) {
		    /* Storage is full: the lowest there are, carried or stored, leave to make room. */
		    int made = 0;
		    for(String r : rp)
			made += Surplus.makeroom(ctx, r);
		    if(made > 0)
			storeharvest(ctx, got, rp);
		}
		tiles = ctx.arrive(area);
		if(full(ctx, got)) {
		    ctx.log("Farm: the inventory is still full after storing (no room in storage?); stopping the harvest");
		    break;
		}
		continue;
	    }
	    Gob p = ctx.nearest(ripe);
	    ctx.note("Harvesting %s (%d ripe left)", crop.title, ripe.size());
	    Farming.Harvested hv = Farming.harvest(ctx, p, () -> full(ctx, got));
	    if(!hv.started) {
		skip.add(p.id);
		continue;
	    }
	    /* What came into the inventory is the harvest; a harvest always
	     * sets the remembered item of its kind (seeds if "seed" is in the
	     * name), so a guessed item can't stay wrong. */
	    for(String k : hv.gained) {
		got.add(k);
		/* Any onion can come out "crying"; never learned as the
		 * crop's item (it could be the first one a harvest gives), never
		 * replanted. */
		if(k.contains(crying))
		    continue;
		boolean seed = multi ? k.contains("seed") : seedmain;
		/* Seed crops: only the seeds are what is replanted. A radish
		 * harvest also gives radishes; those are stored, or
		 * dropped with extras=leave. */
		if(seedmain && !k.contains("seed"))
		    continue;
		if(!confirmed.contains(seed)) {
		    confirmed.add(seed);
		    String was = items.get(seed);
		    if(!k.equals(was)) {
			if(was == null)
			    ctx.log("Farm: %s gives %s (remembered)", crop.title, k);
			else
			    ctx.log("Farm: %s gives %s, not %s as remembered; remembering %s now", crop.title, k, was, k);
			items.put(seed, k);
			Crops.learnitem(crop, seed, k);
		    }
		}
	    }
	    /* What isn't replanted (radishes, crying onions) goes on the
	     * ground right after each harvest, so it never takes room in the
	     * inventory. With extras=store it is picked up at the end. */
	    {
		Set<String> drop = new LinkedHashSet<>(got);
		drop.removeAll(items.values());
		drop.removeIf(nm -> nm.contains("seed"));
		dropextras(ctx, drop);
	    }
	}
	int harvested = 0;
	for(long gid : seenripe) {
	    if(ctx.gobs(g -> g.id == gid).isEmpty())
		harvested++;
	}
	if(!doharvest) {
	    harvested = res.harvested;
	    hq = res.hq;
	} else if(harvested == 0) {
	    ctx.log("Farm: nothing to harvest in %s%s", area.name, doreplant ? "; going straight to planting" : "");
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
	 * Replant, in trips. Never harvested before: the item comes from the
	 * areas' Put/Take lists by the crop's name.
	 */
	/* Lettuce, watermelon, pumpkin: the seeds come from what lies on the ground, opened in the
	 * inventory, so it is all picked up, opened and stored in trips before replanting. */
	if(doharvest && crop.collectfirst && (crop.ground != null)) {
	    opentrips(ctx, area, crop, keepextras);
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
	if(!other.isEmpty() && (Inv.units(ctx, other) > 0)) {
	    ctx.note("Storing the rest of the harvest");
	    store(ctx, other);
	}

	/* Always replant with the best there is, so the fresh harvest
	 * goes into storage too, and the replanting fetches the best of all of
	 * it (excess quality seeds first, then fetch mode=best). */
	if(!keep.isEmpty() && (Inv.units(ctx, keep) > 0)) {
	    ctx.note("Storing the harvested %s, to replant with the best in storage", String.join(", ", keep));
	    store(ctx, keep, KEEPALL);
	}
	res.harvested = harvested;
	res.hq = hq;
	/* Harvest only (farmall): the field's ground items and extras are stored now, before the next field. */
	if(!doreplant) {
	    collectground(ctx, area, crop, keepextras);
	    return;
	}
	/* The harvest was all stored; now the seed area keeps the best and the
	 * rest leaves in one go (Storage, swill or the Dumping zone), then back to replant. */
	Areas.Area own = FieldLinks.cursource(ctx.areas);
	if((own != null) && !own.has(Areas.QSEEDS, null)) {
	    for(String it : keep) {
		int k = KeepBest.keep(ctx.areas, own, it);
		if((k > 0) && KeepBest.chests(ctx, ctx.arrive(own))) {
		    ctx.note("Keeping the best %d %s in %s; the rest leaves", k, Inv.shortname(it), own.name);
		    KeepBest.settle(ctx, own, it, k, w -> false, false, false);
		}
	    }
	}
	int planted = 0;
	String noseeds = null;
	failed.clear();
	excessq.clear();
	mixed.clear();
	/* Quality of what was planted: {seeds, quality x seeds, lowest, highest} (posted at the end). */
	double[] pq = {0, 0, Double.MAX_VALUE, -1};
	/* Excess quality seeds/produce: used up before the bulk ones.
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
	    /* Seeds first (produce has other uses, seeds few), then the
	     * produce: for each in that order, top up from storage what is short
	     * of the tiles left, and use the first one there is enough of. */
	    Seed use = null;
	    for(Seed s : order) {
		Set<String> si = Collections.singleton(s.item);
		int need = free * s.per;
		if(!noexcess.contains(s.item) && !fromexcess(ctx, s.item, need))
		    noexcess.add(s.item);
		/* Only seeds above the Dump list cut-off count. */
		int have = countok(ctx, s.item);
		if(have < need) {
		    ctx.log("Farm: %d tiles to replant (trip %d), %d %s carried; fetching up to %d more", free, trip, have, Inv.shortname(s.item), need - have);
		    /* Not fatal: plant what there is, or try the next item.
		     * The best of all bulk storage (BulkSource), not the nearest area. */
		    int c0 = Inv.units(ctx, si);
		    try {
			BulkSource.fetch(ctx, s.item, need - have);
		    } catch(BotContext.Stopped e) {
			throw(e);
		    } catch(Exception e) {
			ctx.log("Farm: couldn't fetch %s (%s)", Inv.shortname(s.item), e.getMessage());
		    }
		    if(Inv.units(ctx, si) > c0)
			mixed.add(s.item);
		}
		if(Inv.units(ctx, si) >= s.per) {
		    use = s;
		    break;
		}
	    }
	    if(use == null) {
		/* A warning, not a failure: the scenario goes on with the next field. */
		String sa = (own != null) ? own.name : "bulk storage";
		noseeds = String.format("⚠️ No %s to replant with in %s: %d tile%s left empty", (order.size() == 1) ? Inv.shortname(order.get(0).item) : (crop.title + " seeds"), sa, free, (free == 1) ? "" : "s");
		Notify.alert("noseeds" + area.id, "%s: %s", area.name, noseeds.substring(3));
		ctx.log("Farm: nothing %sto replant %s with; %d tiles stay empty (warning, the job goes on)", (planted == 0) ? "" : "more ", crop.title, free);
		break;
	    }
	    Set<String> it = Collections.singleton(use.item);
	    Map<Double, Integer> qbefore = qunits(ctx, use.item);
	    int failed0 = failed.size();
	    tiles = ctx.arrive(area);
	    ctx.note("Replanting up to %d of %d tiles with %s (trip %d)", Math.min(Inv.units(ctx, it) / use.per, free), free, Inv.shortname(use.item), trip);
	    /* Planting passes: each plants the field from one stack (a seed stack
	     * of 50 does 10 tiles), so go again while it lasts and tiles remain. */
	    /* The game's planting walk goes in straight lines, so it starts from inside the field. */
	    intofield(ctx, tiles);
	    boolean retried = false;
	    for(int pass = 0; pass < 30; pass++) {
		ctx.check();
		int f0 = freetiles(ctx, tiles);
		if((f0 == 0) || (Inv.units(ctx, it) < use.per))
		    break;
		gather(ctx, use.item, use.per);
		if(!plantpass(ctx, tiles, use.item, pass == 0))
		    break;
		if(freetiles(ctx, tiles) >= f0) {
		    /* Nothing planted: once more from the nearest free tile, then blocked tiles one by one below. */
		    if(retried)
			break;
		    retried = true;
		    ctx.log("Farm: the planting walk planted nothing; trying again from inside the field");
		    intofield(ctx, tiles);
		}
	    }
	    /* Tiles left over while we still carry enough: the game's walk got
	     * stuck (e.g. on an object); plant those one at a time. */
	    if((Inv.units(ctx, it) >= use.per) && (freetiles(ctx, tiles) > 0)) {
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

	/* Whatever is left goes back: unused excess copies to their excess area, the rest to bulk storage. */
	for(String nm : keep)
	    backtoexcess(ctx, nm);
	if(!keep.isEmpty() && (Inv.units(ctx, keep) > 0))
	    store(ctx, keep, KEEPALL);
	/* Seed crops drop an item on the ground (straw, fibres...): picked up
	 * and stored last (either order works), once the
	 * seeds kept for replanting are planted or stored: before that the
	 * inventory was too full to pick anything up. */
	if(doharvest)
	    collectground(ctx, area, crop, keepextras);

	/* One line in #information for every bulk run. */
	double[] h = null;
	for(String nm : new String[] {items.get(multi ? false : seedmain), items.get(multi ? true : !seedmain)}) {
	    if((h == null) && (nm != null) && hq.containsKey(nm) && (hq.get(nm)[0] > 0))
		h = hq.get(nm);
	}
	List<String> fp = new ArrayList<>(post(crop.title, area.name, h, harvested, pq, planted));
	if(noseeds != null)
	    fp.add(noseeds);
	if(ownpost) {
	    /* Extras dropped while harvesting were picked up again with extras=store. */
	    if(keepextras)
		Tally.forget(Tally.FIELD);
	    fp.addAll(Tally.postlines(ctx));
	}
	Notify.post("farm", fp);
	/* Harvest and replant quality totals for the report. */
	boolean hh = (h != null) && (h[0] > 0), ph = (pq != null) && (pq[0] > 0);
	History.add(History.BULK, crop.title, area.name,
		    hh ? History.num(h[1] / h[0]) : "", hh ? History.num(h[2]) : "", hh ? History.num(h[3]) : "", Integer.toString(harvested),
		    ph ? History.num(pq[1] / pq[0]) : "", ph ? History.num(pq[2]) : "", ph ? History.num(pq[3]) : "", Integer.toString(planted));
	/* The whole job is done: no half-done harvest left here. */
	unfinished(area, false);
    }

    /* Ground items (straw, fibres) and the extras dropped during the run: picked up and stored, or left. */
    private static void collectground(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepextras) throws Exception {
	if((crop.ground != null) && !crop.collectfirst) {
	    if(keepextras)
		collect(ctx, area, crop);
	    else
		ctx.log("Farm: leaving the %s on the field (extras=leave)", crop.ground.isEmpty() ? "dropped items" : crop.ground);
	}
	if(keepextras)
	    pickextras(ctx, area, crop);
    }

    /* Is a plant at this stage to be harvested? Multi-stage: per the setting (seeds, produce or any). */
    /*
     * Partly ripe field: posts the percentage and, in a scheduled run, writes
     * recheck.req (schedule id, minutes, field id, field name, job line) for
     * the Scheduler. since= carries the first time; after 24 h only an alert.
     */
    public static final String RECHECKREQ = "recheck.req";
    static final long RECHECKMAX = 24L * 60 * 60 * 1000;

    static void recheck(BotContext ctx, Map<String, String> args, Areas.Area area, String label, int ripen, int total, String bot) {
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
	String head = String.format("🌱 **%s: %d%% ripe** (%d/%d)", label, pct, ripen, total);
	if(mins == 0) {
	    Notify.post("ripe", head, "Not harvested: the whole field isn't ripe");
	    return;
	}
	if(now - since > RECHECKMAX) {
	    Notify.post("ripe", head, "Still not all ripe after 24 h of re-checks, so no more re-checks");
	    Notify.alert("recheck" + area.id, "%s has been partly ripe for over 24 hours (%d%%): check the field (a dead row? the right crop?)", label, pct);
	    return;
	}
	if(Notify.RUN.isEmpty()) {
	    Notify.post("ripe", head, "Not harvested (started by hand, so no re-check is scheduled)");
	    return;
	}
	/* The same step again, its settings kept, carrying when this began. */
	Map<String, String> vals = new LinkedHashMap<>();
	for(Map.Entry<String, String> e : args.entrySet()) {
	    if(!e.getKey().equals("since"))
		vals.put(e.getKey(), e.getValue());
	}
	vals.put("since", Long.toString(since));
	String job = BotParams.job(bot, vals);
	String when = new java.text.SimpleDateFormat("HH:mm").format(new Date(now + mins * 60000L));
	try {
	    java.nio.file.Path f = Store.dir().resolve(RECHECKREQ);
	    String ln = String.join("\t", Notify.RUN, Integer.toString(mins), Integer.toString(area.id), label.replace('\t', ' '), job.replace('\t', ' ')) + "\n";
	    java.nio.file.Files.write(f, ln.getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
	    Notify.post("ripe", head, "Checking again at " + when);
	} catch(java.io.IOException e) {
	    ctx.log("Farm: couldn't ask for a re-check (%s)", e.getMessage());
	    Notify.post("ripe", head, "Not harvested");
	}
    }

    /* Fields with an unfinished harvest (farmunfinished.txt, area ids). */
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

    /* Fully grown, or for multi-stage crops exactly at the set stage (-1: none). */
    private static boolean harvestable(Crops.Crop c, int pref, int stage) {
	return(Farming.ripe(c, c.group.equals(Crops.MULTI) ? pref : -1, stage));
    }

    /*
     * Time to store: 5 or fewer free squares, or no room for two more of the
     * largest carried item.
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

    /*
     * One planting pass: Shift+right-click the item (a single one from inside
     * a produce stack), then select the field. False if it didn't start.
     */
    /*
     * A tile takes its 5 seeds from one stack. Merge the smallest stacks onto
     * the largest until it holds 5. Returns whether it does.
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
	    ctx.note("Merging a stack of %d %s onto the stack of %d (a tile takes %d from one stack)", BotContext.units(small), Inv.shortname(item), tn, per);
	    ctx.take(small);
	    if(!ctx.waitfor(ctx::holding, 3000))
		return(false);
	    ctx.itemact(target);
	    if(!ctx.waitfor(() -> !ctx.holding() && (BotContext.units(target) > tn), 3000)) {
		ctx.putback();
		ctx.log("Farm: couldn't merge the small %s stacks", Inv.shortname(item));
		return(false);
	    }
	}
	return(false);
    }

    /* Walks to the center of the nearest free plowed tile, so a straight walk from here stays in the field. */
    private static void intofield(BotContext ctx, Area tiles) {
	List<Coord> free = freelist(ctx, tiles);
	free.removeAll(failed);
	Coord2d me = ctx.mypos();
	if(free.isEmpty() || (me == null))
	    return;
	Coord t = Collections.min(free, Comparator.comparingDouble(c -> BotContext.tilecenter(c).dist(me)));
	if(BotContext.tilecenter(t).dist(me) <= MCache.tilesz.x)
	    return;
	ctx.note("Stepping into the field before planting");
	ctx.walk(BotContext.tilecenter(t), 0.5 * MCache.tilesz.x);
	ctx.waitfor(() -> !ctx.moving(), 5000);
    }

    private static boolean plantpass(BotContext ctx, Area tiles, String item, boolean first) {
	Tally.leave(ctx);
    	try(Timing.Span t = Timing.begin("planting")) {
    	    return(plantpass0(ctx, tiles, item, first));
    	}
    }

    private static boolean plantpass0(BotContext ctx, Area tiles, String item, boolean first) {
	/* The best stack first (seeds below the cut-off, kept to fill a
	 * gap, go in only after the better ones), then the bigger one. */
	WItem w = null, big = null;
	for(WItem o : ctx.items(ctx.maininv())) {
	    if(!item.equals(BotContext.itemname(o)))
		continue;
	    if((big == null) || (BotContext.units(o) > BotContext.units(big)))
		big = o;
	    /* A stack under a tile's worth (5 seeds) can't plant one: not chosen for being best. */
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
	    ctx.log("Farm: no planting cursor from a single %s; trying the stack itself", Inv.shortname(item));
	    ctx.iactshift(w.item);
	    ok = ctx.selectarea(tiles, UI.MOD_SHIFT, 3000);
	}
	if(!ok) {
	    if(first)
		throw(new IllegalStateException("Planting didn't start: no planting cursor after Shift+right-clicking " + Inv.shortname(item)));
	    return(false);
	}
	ctx.sleep(1500);
	ctx.waitquiet(3000, 20 * 60 * 1000);
	return(true);
    }

    /*
     * Plants the tiles the game's planting walk missed, one at a time. Returns
     * how many.
     */
    private static int plantsingly(BotContext ctx, Area tiles, String item, int per) {
	Tally.leave(ctx);
    	try(Timing.Span t = Timing.begin("planting")) {
    	    return(plantsingly0(ctx, tiles, item, per));
    	}
    }

    private static int plantsingly0(BotContext ctx, Area tiles, String item, int per) {
	Set<String> it = Collections.singleton(item);
	List<Coord> free = freelist(ctx, tiles);
	free.removeAll(failed);
	Coord2d me = ctx.mypos();
	if(me != null)
	    free.sort(Comparator.comparingDouble(t -> BotContext.tilecenter(t).dist(me)));
	int n = 0;
	for(Coord t : free) {
	    ctx.check();
	    if(Inv.units(ctx, it) < per)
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
	    ctx.waitstart(800);
	    ctx.waitquiet(1000, 30000);
	    if(!freelist(ctx, tiles).contains(t)) {
		n++;
	    } else {
		/* Say why, so a blocked tile can be found and cleared. */
		String why = (ctx.gui.lastmsgat >= t0) ? ctx.gui.lastmsgtext : null;
		List<String> on = new ArrayList<>();
		for(Gob g : ctx.gobs(BotContext.inarea(Area.sized(t, Coord.of(1, 1))))) {
		    String r = BotContext.resname(g);
		    if(r != null)
			on.add(Inv.shortname(r));
		}
		ctx.log("Farm: the tile at %s wasn't planted%s%s", t,
			(why != null) ? ("; the game said: \"" + why + "\"") : "; the game gave no message",
			on.isEmpty() ? "" : ("; on it: " + String.join(", ", on)));
		failed.add(t);
	    }
	}
	return(n);
    }

    /* Adds carried items in names to the tally: {units, quality x units, min, max}. */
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

    /* The carried units of item by quality (a stack counts at its quality, the average of what is in it). */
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

    /* The #information post: title, then harvest and replant tiles with quality as average (lowest–highest). */
    static List<String> post(String crop, String field, double[] h, int harvested, double[] p, int planted) {
	return(Arrays.asList("🌾 **" + crop + ": " + field + " done**",
			     postline("Harvested", h, harvested, "nothing harvested"),
			     postline("Replanted", p, planted, "nothing replanted")));
    }

    private static String postline(String verb, double[] s, int tiles, String none) {
	if((s == null) || (s[0] <= 0))
	    return((tiles > 0) ? String.format("%s %d tiles", verb, tiles) : (none.substring(0, 1).toUpperCase() + none.substring(1)));
	return(String.format(Locale.ROOT, "%s %d tiles · q%.1f (%s)", verb, tiles, s[1] / s[0], Notify.range(s[2], s[3])));
    }

    /* "; seed-flax q24.1 (q20.0-q27.5, 140)" for each tallied item. */
    static String qline(Map<String, double[]> hq) {
	StringBuilder b = new StringBuilder();
	for(Map.Entry<String, double[]> e : hq.entrySet()) {
	    double[] s = e.getValue();
	    if(s[0] <= 0)
		continue;
	    b.append(String.format("; %s q%.1f (q%.1f-q%.1f, %.0f)", Inv.shortname(e.getKey()), s[1] / s[0], s[2], s[3], s[0]));
	}
	return(b.toString());
    }

    /*
     * Excess quality seeds/produce (areas with the excess role that
     * list the item under Put and Take) are planted before the bulk ones.
     * The carried bulk copies go back to storage first, then up to need are
     * taken from the excess areas, nearest first. Returns false once the
     * excess areas have no more of it (or there are none).
     */
    static boolean fromexcess(BotContext ctx, String item, int need) throws Exception {
	/* A Swill field never takes the excess quality ones: they are kept for the food fields. */
	if(FieldLinks.toswill())
	    return(false);
	List<Areas.Area> xs = ctx.areas.excessfor(ctx.lc, item);
	if(xs.isEmpty())
	    return(false);
	Set<String> si = Collections.singleton(item);
	Predicate<WItem> want = w -> item.equals(BotContext.itemname(w));
	/* Only excess in the inventory: bulk copies carried (the harvest) go back. */
	if((Inv.units(ctx, si) > 0) && !allexcess(ctx, item)) {
	    backtoexcess(ctx, item);
	    if(Inv.units(ctx, si) > 0) {
		ctx.note("Storing the carried %s, to plant with excess quality ones first", Inv.shortname(item));
		store(ctx, si, KEEPALL);
	    }
	    /* What storage couldn't take stays carried, among the excess ones. */
	    if(Inv.units(ctx, si) > 0)
		mixed.add(item);
	}
	int base = Inv.units(ctx, si);
	Map<Double, Integer> q0 = qunits(ctx, item);
	for(Areas.Area x : xs) {
	    ctx.check();
	    if((Inv.units(ctx, si) >= need) || (ctx.freeslots(ctx.maininv()) == 0))
		break;
	    ctx.note("Taking excess quality %s from %s", Inv.shortname(item), x.name);
	    Taking.fromcontainers(ctx, ctx.arrive(x), want, () -> need - Inv.units(ctx, si), true);
	}
	int got = Inv.units(ctx, si) - base;
	if(got > 0) {
	    Set<Long> xq = excessq.computeIfAbsent(item, k -> new HashSet<>());
	    for(Map.Entry<Double, Integer> e : qunits(ctx, item).entrySet()) {
		if(e.getValue() > q0.getOrDefault(e.getKey(), 0))
		    xq.add(qkey(e.getKey()));
	    }
	}
	ctx.log("Farm: %d excess quality %s taken%s", got, Inv.shortname(item), (Inv.units(ctx, si) < need) && (ctx.freeslots(ctx.maininv()) > 0) ? " (no more there; the rest comes from bulk storage)" : "");
	/* Room left and still short: the excess areas are empty. */
	return((Inv.units(ctx, si) >= need) || (ctx.freeslots(ctx.maininv()) == 0));
    }

    /* Qualities of the copies taken from excess areas this run, per item, and items that also got bulk copies. */
    private static final Map<String, Set<Long>> excessq = new HashMap<>();
    private static final Set<String> mixed = new HashSet<>();

    private static long qkey(double q) {
	return(Math.round(q * 10));
    }

    /* Is this carried copy one that came from an excess area? Told by quality once bulk copies are carried too. */
    private static boolean isexcess(WItem w, String item) {
	Set<Long> xq = excessq.get(item);
	if((xq == null) || !item.equals(BotContext.itemname(w)))
	    return(false);
	return(!mixed.contains(item) || xq.contains(qkey(BotContext.q(w))));
    }

    private static boolean allexcess(BotContext ctx, String item) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(item.equals(BotContext.itemname(w)) && !isexcess(w, item))
		return(false);
	}
	return(true);
    }

    /* Unused copies taken from excess areas go back into them, nearest first. */
    static void backtoexcess(BotContext ctx, String item) throws Exception {
	if(!excessq.containsKey(item))
	    return;
	Predicate<WItem> it = w -> isexcess(w, item);
	for(Areas.Area x : ctx.areas.excessfor(ctx.lc, item)) {
	    ctx.check();
	    int n = Inv.units(ctx, it);
	    if(n == 0)
		break;
	    ctx.note("Putting unused excess quality %s back in %s", Inv.shortname(item), x.name);
	    Storing.deposit(ctx, ctx.arrive(x), it, Storing.DEFCONTAINERS, null);
	    ctx.log("Farm: %d unused excess quality %s back to %s%s", n - Inv.units(ctx, it), Inv.shortname(item), x.name, (Inv.units(ctx, it) > 0) ? " (full)" : "");
	}
    }

    /* Carried units of item not below its Dump list cut-off. */
    static int countok(BotContext ctx, String item) {
	DumpList dl = DumpList.get();
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(item.equals(BotContext.itemname(w)) && !dl.dumpslow(item, BotContext.q(w)))
		n += Math.max(1, BotContext.units(w));
	}
	return(n);
    }

    /* The items replanted with, as items stands now (replant= for multi-stage crops). */
    private static Set<String> replants(Map<Boolean, String> items, boolean multi, boolean seedmain, String rmode) {
	Set<String> ret = new HashSet<>();
	for(boolean seed : multi ? new boolean[] {true, false} : new boolean[] {seedmain}) {
	    if(multi && !rmode.equals("any") && (rmode.equals("seeds") != seed))
		continue;
	    if(items.get(seed) != null)
		ret.add(items.get(seed));
	}
	return(ret);
    }

    /* Stores the harvest: every copy of the replant items (the lowest go after replanting), the rest as usual. */
    private static void storeharvest(BotContext ctx, Set<String> got, Set<String> rp) throws Exception {
	Set<String> a = new LinkedHashSet<>(), b = new LinkedHashSet<>();
	for(String nm : got)
	    (rp.contains(nm) ? a : b).add(nm);
	store(ctx, a, KEEPALL);
	store(ctx, b);
    }
}
