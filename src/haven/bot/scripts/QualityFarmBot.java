package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * farmq field=AREA seeds=AREA crop=NAME extras=store|leave
 *
 * Quality farming for the seeds-plus-ground-item group (wheat, barley,
 * millet, flax, hemp, pipeweed), the owner's design (CROPS.md "Decided quality
 * run"). One run, meant to be started by the Scheduler every 2-4 hours (a
 * new quality roll for the crop only comes after about 3 hours):
 *  1. go to the quality field (1x1 plowed tiles between paved ones);
 *  2. harvest every ripe plant there;
 *  3. put the seeds in the quality seed area's containers, each pile in its
 *     own square: Shift+click, which never merges (owner, confirmed), never
 *     barrels (they average quality). Harvests of different quality don't
 *     merge in the inventory (owner), so this is one trip at the end;
 *  4. pick the best pile with at least 5 seeds; if the best has fewer than
 *     5 (owner), it goes onto the next-best pile with room (50 at most),
 *     and so on until there are 5; plant one empty tile of the field with
 *     it, and put the rest back;
 *  5. the rest of the harvest (straw, fibres, leaves on the ground; other
 *     items carried) is stored like deposit does, or left on the ground to
 *     decay (extras=leave).
 * Areas are given by name (owner: parameters, no extra roles); the crop
 * comes from crop= or the field's Crop role.
 */
public class QualityFarmBot extends Bot {
    /** Seeds a tile takes. */
    static final int PERTILE = 5;
    /** Most seeds a pile holds (owner). */
    static final int MAXPILE = 50;

    /** A seed pile in a container: where, its quality and size. */
    static class Pile {
	final long cont;
	final double q;
	final int n;
	Pile(long cont, double q, int n) {this.cont = cont; this.q = q; this.n = n;}
	public String toString() {return(n + " at q" + ((q < 0) ? "?" : String.format("%.1f", q)));}
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	Areas.Area field = area(ctx, arg(args, "field", arg(args, "area", "")), "field");
	String seedname = arg(args, "seeds", "");
	Crops.Crop crop = Crops.find(arg(args, "crop", ""));
	if(crop == null) {
	    for(String s : field.specs) {
		if(s.toLowerCase().startsWith("crop:") && (crop == null))
		    crop = Crops.find(s.substring(5));
	    }
	}
	if(crop == null)
	    throw(new IllegalArgumentException("Which crop? Give crop= or the field a Crop role with the crop's name"));
	if(crop.proc != null)
	    throw(new IllegalArgumentException(crop.title + "'s seeds come from opening what lies on the ground (" + crop.proc + "); quality farming isn't written for that yet"));
	if(!crop.group.equals(Crops.SEEDS))
	    throw(new IllegalArgumentException("Quality farming is only for wheat, barley, millet, flax, hemp, pipeweed, green kale, poppy and radish so far; " + crop.title + " isn't one of them"));
	/* Owner: with no seeds area named, the Quality seeds area (the one listing this crop's seeds, if there are several). */
	Areas.Area seeds = seedname.isEmpty() ? qseedsfor(ctx, crop) : area(ctx, seedname, "seeds");
	boolean keepextras = !arg(args, "extras", "store").equalsIgnoreCase("leave");
	String seed = Crops.item(crop);
	ctx.log("Quality farm: %s in %s, seeds kept in %s", crop.title, field.name, seeds.name);

	/* 2-3: harvest, storing the seeds after every harvest. */
	Area tiles = ctx.arrive(field);
	Set<String> got = new LinkedHashSet<>();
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
	    /* Harvests of different quality don't merge in the inventory
	     * (owner), so the seeds are only stored when room runs short. */
	    if(ctx.freeslots(ctx.maininv()) < 2) {
		if((seed != null) && (FarmBot.count(ctx, Collections.singleton(seed)) > 0))
		    storeseeds(ctx, seeds, seed);
		if(!got.isEmpty())
		    storeextras(ctx, got, seed, keepextras);
		if(ctx.freeslots(ctx.maininv()) < 2)
		    throw(new IllegalStateException("No room in the inventory to harvest into"));
		tiles = ctx.arrive(field);
		continue;
	    }
	    Gob p = ctx.nearest(ripe);
	    ctx.note("Harvesting %s for quality (%d ripe)", crop.title, ripe.size());
	    Map<String, Integer> before = FarmBot.counts(ctx);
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
	    ctx.waitfor(() -> ctx.gobs(g -> g.id == id).isEmpty(), 15000);
	    ctx.sleep(300);
	    ctx.waitquiet(500, 15000);
	    harvested++;
	    for(Map.Entry<String, Integer> e : FarmBot.counts(ctx).entrySet()) {
		if(e.getValue() <= before.getOrDefault(e.getKey(), 0))
		    continue;
		got.add(e.getKey());
		if(e.getKey().contains("seed") && !e.getKey().equals(seed)) {
		    if(seed != null)
			ctx.log("Quality farm: %s gives %s, not %s as remembered; remembering %s now", crop.title, e.getKey(), seed, e.getKey());
		    seed = e.getKey();
		    Crops.learnitem(crop, seed);
		}
	    }
	}
	/* Each harvested pile's quality, for the Information channel (owner). */
	if((harvested > 0) && (seed != null)) {
	    List<String> qs = new ArrayList<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(seed.equals(BotContext.itemname(w)))
		    qs.add(String.format("q%.1f (%d)", BotContext.q(w), BotContext.units(w)));
	    }
	    Notify.info("Quality farm %s: harvested %d tile(s) of %s, seeds %s", field.name, harvested, crop.title, String.join(", ", qs));
	}
	if((seed != null) && (FarmBot.count(ctx, Collections.singleton(seed)) > 0))
	    storeseeds(ctx, seeds, seed);
	ctx.log((harvested == 0) ? "Quality farm: nothing ripe in %s" : "Quality farm: harvested %d tile(s), seeds stored apart", field.name, harvested);
	storeextras(ctx, got, seed, keepextras);

	/* 4: plant one empty tile with the best seeds. */
	plant(ctx, field, seeds, crop, seed);

	/* 5: what the harvest dropped on the ground. */
	if(keepextras && (crop.ground != null) && (harvested > 0))
	    FarmBot.collect(ctx, field, crop);
    }

    /** The area with the Quality seeds role for this crop: the only one, or the one whose Put/Take lists name the crop. */
    private static Areas.Area qseedsfor(BotContext ctx, Crops.Crop crop) {
	List<Areas.Area> all = new ArrayList<>(), mine = new ArrayList<>();
	String key = crop.plant.toLowerCase();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has(Areas.QSEEDS, null))
		continue;
	    all.add(a);
	    for(String e : a.put)
		if(Areas.itempat(e).toLowerCase().contains(key)) {mine.add(a); break;}
	    if(!mine.contains(a)) {
		for(String e : a.take)
		    if(Areas.itempat(e).toLowerCase().contains(key)) {mine.add(a); break;}
	    }
	}
	if(mine.size() == 1)
	    return(mine.get(0));
	if((mine.isEmpty()) && (all.size() == 1))
	    return(all.get(0));
	if(all.isEmpty())
	    throw(new IllegalArgumentException("Which area holds the quality seeds? Give seeds=NAME, or give an area the Quality seeds role"));
	throw(new IllegalArgumentException("Several Quality seeds areas could hold " + crop.title + "'s seeds; pick one under Quality seeds (seeds=NAME), or list the seeds under one area's Put or Take"));
    }

    private static Areas.Area area(BotContext ctx, String name, String what) {
	if(name.isEmpty())
	    throw(new IllegalArgumentException("Which area for the " + what + "? Give " + what + "=NAME"));
	Areas.Area a = ctx.areas.byname(name);
	if(a == null)
	    throw(new IllegalArgumentException("No area called \"" + name + "\" (" + what + ")"));
	return(a);
    }

    /** The seed containers of the area, nearest first. */
    private static List<Gob> containers(BotContext ctx, Area tiles) {
	List<Gob> ret = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)));
	Coord2d me = ctx.mypos();
	if(me != null)
	    ret.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	return(ret);
    }

    /** Shift+clicks every carried pile of the seed into the seed area's containers, each in its own square. */
    private static void storeseeds(BotContext ctx, Areas.Area seeds, String seed) {
	ctx.note("Storing the carried seed piles (harvested, or left from planting), each pile apart");
	Area t = ctx.arrive(seeds);
	/* A non-null order makes deposit Shift+click one pile at a time
	 * (Shift+Ctrl would move every pile; the piles still never merge). */
	int left = StoreBot.deposit(ctx, t, w -> seed.equals(BotContext.itemname(w)), StoreBot.DEFCONTAINERS,
				    Comparator.comparingDouble(w -> -BotContext.q(w)));
	if(left > 0)
	    throw(new IllegalStateException("The quality seed containers in " + seeds.name + " are full (" + left + " pile(s) left over)"));
    }

    /** Harvested items other than the seeds: stored like deposit does, or dropped on the ground to decay. */
    private static void storeextras(BotContext ctx, Set<String> got, String seed, boolean store) throws Exception {
	Set<String> other = new LinkedHashSet<>(got);
	if(seed != null)
	    other.remove(seed);
	if(other.isEmpty() || (FarmBot.count(ctx, other) == 0))
	    return;
	if(store) {
	    ctx.note("Storing the rest of the harvest");
	    FarmBot.store(ctx, other);
	} else {
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(other.contains(BotContext.itemname(w))) {
		    ctx.drop(w);
		    ctx.sleep(150);
		}
	    }
	}
    }

    /**
     * Which piles to plant from: the best pile with at least 5; or, when the
     * best has fewer (owner), it and the next-best piles with room (the
     * merged pile can't go over 50), in quality order, until there are 5.
     * Indices into piles; null if 5 can't be reached. Unknown quality counts
     * as worst.
     */
    static List<Integer> choose(List<Pile> piles) {
	List<Integer> order = new ArrayList<>();
	for(int i = 0; i < piles.size(); i++)
	    order.add(i);
	order.sort((a, b) -> Double.compare(piles.get(b).q, piles.get(a).q));
	if(order.isEmpty())
	    return(null);
	List<Integer> pick = new ArrayList<>();
	pick.add(order.get(0));
	int total = piles.get(order.get(0)).n;
	for(int k = 1; (k < order.size()) && (total < PERTILE); k++) {
	    Pile p = piles.get(order.get(k));
	    if(total + p.n <= MAXPILE) {
		pick.add(order.get(k));
		total += p.n;
	    }
	}
	return((total >= PERTILE) ? pick : null);
    }

    /** Waits until every item of the seed in inv shows its quality (at most 5 s). */
    private static void waitq(BotContext ctx, Inventory inv, String seed) {
	ctx.waitfor(() -> {
		for(WItem w : ctx.items(inv)) {
		    if(seed.equals(BotContext.itemname(w)) && (BotContext.q(w) < 0))
			return(false);
		}
		return(true);
	    }, 5000);
    }

    private static Inventory open(BotContext ctx, Gob c) {
	if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
	    return(null);
	Inventory inv = ctx.opencontainer(c, 5000);
	if(inv != null)
	    StoreBot.waitloaded(ctx, inv);
	return(inv);
    }

    private void plant(BotContext ctx, Areas.Area field, Areas.Area seeds, Crops.Crop crop, String seed) throws Exception {
	Area ft = ctx.arrive(field);
	if(FarmBot.freelist(ctx, ft).isEmpty()) {
	    ctx.log("Quality farm: no empty plowed tile in %s; nothing planted this run", field.name);
	    return;
	}
	/* Look at every pile in the seed area's containers. */
	Area st = ctx.arrive(seeds);
	List<Gob> conts = containers(ctx, st);
	if(conts.isEmpty())
	    throw(new IllegalStateException("No containers in " + seeds.name));
	List<Pile> piles = new ArrayList<>();
	for(Gob c : conts) {
	    ctx.check();
	    Inventory inv = open(ctx, c);
	    if(inv == null) {
		ctx.log("Quality farm: couldn't open the container at %s", c.rc);
		continue;
	    }
	    if(seed == null) {
		/* Never harvested: the seed is whatever in here is named after the crop. */
		for(WItem w : ctx.items(inv)) {
		    String nm = BotContext.itemname(w);
		    if((nm != null) && nm.contains("seed") && nm.contains(crop.plant)) {
			seed = nm;
			Crops.learnitem(crop, seed);
			break;
		    }
		}
	    }
	    if(seed != null) {
		waitq(ctx, inv, seed);
		for(WItem w : ctx.items(inv)) {
		    if(seed.equals(BotContext.itemname(w)))
			piles.add(new Pile(c.id, BotContext.q(w), BotContext.units(w)));
		}
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
	if(seed == null)
	    throw(new IllegalStateException("No " + crop.title + " seeds in " + seeds.name));
	List<Integer> pick = choose(piles);
	if(pick == null) {
	    ctx.log("Quality farm: not enough %s seeds in %s for a tile (%d pile(s): %s); nothing planted", crop.title, seeds.name, piles.size(), piles);
	    return;
	}
	List<Pile> use = new ArrayList<>();
	for(int i : pick)
	    use.add(piles.get(i));
	ctx.log("Quality farm: planting from %s", use);
	double bestq = -1;
	for(Pile pl : piles)
	    bestq = Math.max(bestq, pl.q);
	Notify.info("Quality farm %s: planting from %s; best %s in storage q%.1f, %d pile(s)", field.name, use, crop.title, bestq, piles.size());

	/* Take the chosen piles out (found again by quality and size). */
	if(ctx.freeslots(ctx.maininv()) < use.size())
	    throw(new IllegalStateException("No room in the inventory for the seed piles"));
	final String fs = seed;
	List<Pile> todo = new ArrayList<>(use);
	for(Gob c : conts) {
	    boolean here = false;
	    for(Pile p : todo)
		here |= (p.cont == c.id);
	    if(!here)
		continue;
	    Inventory inv = open(ctx, c);
	    if(inv == null)
		throw(new IllegalStateException("The container at " + c.rc + " didn't open again"));
	    waitq(ctx, inv, seed);
	    for(Iterator<Pile> it = todo.iterator(); it.hasNext();) {
		Pile p = it.next();
		if(p.cont != c.id)
		    continue;
		WItem w = null;
		for(WItem o : ctx.items(inv)) {
		    if(fs.equals(BotContext.itemname(o)) && (BotContext.units(o) == p.n) && (BotContext.q(o) == p.q)) {
			w = o;
			break;
		    }
		}
		if(w == null)
		    throw(new IllegalStateException("The seed pile " + p + " is no longer in the container"));
		int was = FarmBot.count(ctx, Collections.singleton(fs));
		ctx.transfer(w);
		if(!ctx.waitfor(() -> FarmBot.count(ctx, Collections.singleton(fs)) > was, 3000))
		    throw(new IllegalStateException("Couldn't take the seed pile " + p + " out"));
		it.remove();
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}

	/* Merge (owner): the small best pile onto the next-best one. */
	WItem target = carried(ctx, fs, use.get(Math.min(1, use.size() - 1)));
	for(int k = 0; k < use.size(); k++) {
	    if(use.size() == 1)
		break;
	    if(k == 1)
		continue;
	    WItem src = carried(ctx, fs, use.get(k), target);
	    if((src == null) || (target == null))
		throw(new IllegalStateException("Lost track of the seed piles to merge"));
	    int tn = BotContext.units(target);
	    ctx.take(src);
	    if(!ctx.waitfor(ctx::holding, 3000))
		throw(new IllegalStateException("Couldn't pick up the seed pile " + use.get(k)));
	    ctx.itemact(target);
	    final WItem ftg = target;
	    if(!ctx.waitfor(() -> !ctx.holding() && (BotContext.units(ftg) > tn), 3000)) {
		ctx.putback();
		throw(new IllegalStateException("The seed piles didn't merge"));
	    }
	}
	WItem pile = (use.size() == 1) ? carried(ctx, fs, use.get(0)) : target;
	if(pile == null)
	    throw(new IllegalStateException("Lost track of the seed pile to plant"));
	ctx.log("Quality farm: planting with %d seeds at q%.1f", BotContext.units(pile), BotContext.q(pile));

	/* Plant the nearest empty tile with it. */
	ft = ctx.arrive(field);
	List<Coord> free = FarmBot.freelist(ctx, ft);
	Coord2d me = ctx.mypos();
	if(me != null)
	    free.sort(Comparator.comparingDouble(t -> BotContext.tilecenter(t).dist(me)));
	boolean done = false;
	for(Coord t : free) {
	    ctx.check();
	    if(!ctx.walk(BotContext.tilecenter(t), 1.2 * MCache.tilesz.x))
		continue;
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(fs.equals(BotContext.itemname(o)) && ((w == null) || (BotContext.units(o) > BotContext.units(w))))
		    w = o;
	    }
	    if((w == null) || (BotContext.units(w) < PERTILE))
		break;
	    ctx.iactshift(w.item);
	    if(!ctx.selectarea(Area.sized(t, Coord.of(1, 1)), UI.MOD_SHIFT, 3000))
		continue;
	    final Area fa = ft;
	    if(ctx.waitfor(() -> !FarmBot.freelist(ctx, fa).contains(t), 15000)) {
		ctx.waitquiet(500, 10000);
		ctx.log("Quality farm: planted the tile at %s", t);
		done = true;
		break;
	    }
	}
	if(!done)
	    ctx.log("Quality farm: couldn't plant any empty tile in %s", field.name);

	/* The rest goes back, each pile apart. */
	if(FarmBot.count(ctx, Collections.singleton(fs)) > 0)
	    storeseeds(ctx, seeds, fs);
	if(!done)
	    throw(new IllegalStateException("No tile planted"));
    }

    /** The carried pile of the seed with this pile's size and quality. */
    private static WItem carried(BotContext ctx, String seed, Pile p) {
	return(carried(ctx, seed, p, null));
    }

    /** The same, other than not (two piles alike). */
    private static WItem carried(BotContext ctx, String seed, Pile p, WItem not) {
	for(WItem o : ctx.items(ctx.maininv())) {
	    if((o != not) && seed.equals(BotContext.itemname(o)) && (BotContext.units(o) == p.n) && (BotContext.q(o) == p.q))
		return(o);
	}
	return(null);
    }
}
