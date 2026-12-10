package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import static haven.bot.scripts.Farming.*;

/*
 * farmq field=AREA seeds=AREA crop=NAME extras=store|leave stage=N
 * Quality farming: harvest the ripe tiles, store seeds unmerged in
 * containers, plant one tile from the best. See CROPS.md, "Quality run".
 */
public class QualityFarmBot extends Bot {
    /* Seeds a tile takes. */
    static final int PERTILE = 5;
    /* Most seeds a pile holds. */
    static final int MAXPILE = 50;

    /* A seed pile in a container: where, its quality and size. */
    static class Pile {
	final long cont;
	final double q;
	final int n;
	Pile(long cont, double q, int n) {this.cont = cont; this.q = q; this.n = n;}
	public String toString() {return(n + " at q" + ((q < 0) ? "?" : String.format("%.1f", q)));}
    }

    /* One single produce item (an onion, a carrot) in a container, maybe inside a stack. */
    static class Single {
	final long cont;
	final double q;
	Single(long cont, double q) {this.cont = cont; this.q = q;}
    }

    /* The crop's items: seeds and produce (either may be unknown or not apply). */
    private static class Items {
	String seed, prod;
	Set<String> repl() {
	    Set<String> r = new LinkedHashSet<>();
	    if(prod != null) r.add(prod);	/* Produce before seeds (a carrot mustn't try to go onto carrot seeds). */
	    if(seed != null) r.add(seed);
	    return(r);
	}
    }

    /* What a run planted with, and the best left in storage after it (-1: unknown / nothing). */
    static class Planted {
	String what = null;
	double q = -1, bestleft = -1;
	String why = "nothing planted";
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	Farming.dropped.clear();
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
	boolean multi = crop.group.equals(Crops.MULTI), seedgroup = crop.group.equals(Crops.SEEDS);
	/* The preferred harvest stage is a number typed in, saved per field (this job's setting). */
	int pref = -1;
	String st = arg(args, "stage", "").trim();
	if(!st.isEmpty()) {
	    try {
		pref = Integer.parseInt(st);
	    } catch(NumberFormatException e) {
		throw(new IllegalArgumentException("Harvest at stage: \"" + st + "\" isn't a number"));
	    }
	    if(!multi) {
		ctx.log("Quality farm: Harvest at stage is only for carrots, turnips and leeks; %s is harvested when ripe (stage %d)", crop.title, crop.stage);
		pref = -1;
	    }
	}
	/* No seeds area named: use the Quality seeds area. */
	/* Not named in the job: the field's Seeds from, else found by the crop. */
	Areas.Area linked = FieldLinks.source(ctx.areas, field);
	Areas.Area seeds = !seedname.isEmpty() ? area(ctx, seedname, "seeds") :
	    ((linked != null) && linked.has(Areas.QSEEDS, null)) ? linked : qseedsfor(ctx, crop);
	boolean keepextras = !arg(args, "extras", "store").equalsIgnoreCase("leave");
	Items items = new Items();
	if(seedgroup || multi)
	    items.seed = Crops.item(crop, true);
	if(!seedgroup)
	    items.prod = Crops.item(crop, false);
	ctx.log("Quality farm: %s in %s, kept in %s%s", crop.title, field.name, seeds.name,
		!multi ? "" : ((pref >= 0) ? (", harvested at stage " + pref + " or fully grown (stage " + crop.stage + ")") : (", harvested fully grown (stage " + crop.stage + ")")));

	/* 2: harvest. */
	Area tiles = ctx.arrive(field);
	/* Stages of the recorded tiles (TileLog), once the plants have loaded. */
	ctx.sleep(1000);
	TileLog.observe(ctx, crop.title, crop.gob(), field.name, tiles);
	FieldLinks.count(ctx, field, tiles);
	Set<String> got = new LinkedHashSet<>();
	Set<Long> skip = new HashSet<>();
	Set<Boolean> confirmed = new HashSet<>();
	double[] hq = {Double.MAX_VALUE, -1, 0};
	String crying = GameFacts.s("item.crying");
	int harvested = 0;
	final Crops.Crop fc = crop;
	final int fpref = pref;
	while(true) {
	    ctx.check();
	    final Area ft = tiles;
	    List<Gob> ripe = ctx.gobs(BotContext.inarea(ft).and(g -> fc.gob().equals(BotContext.resname(g)))
				      .and(g -> !skip.contains(g.id) && ripe(fc, fpref, CropMarker.stage(g))));
	    if(ripe.isEmpty())
		break;
	    /* Harvests of different quality don't merge in the inventory,
	     * so things are only stored when room runs short. */
	    if(ctx.freeslots(ctx.maininv()) < 2) {
		storerepl(ctx, seeds, items.repl(), hq);
		storeextras(ctx, got, items.repl(), keepextras);
		if(ctx.freeslots(ctx.maininv()) < 2)
		    throw(new IllegalStateException("No room in the inventory to harvest into"));
		tiles = ctx.arrive(field);
		continue;
	    }
	    Gob p = ctx.nearest(ripe);
	    ctx.note("Harvesting %s for quality (%d ripe)", crop.title, ripe.size());
	    Coord ptile = BotContext.tileof(p.rc);
	    int pstage = CropMarker.stage(p);
	    Map<String, Integer> qbefore = qunits(ctx);
	    Farming.Harvested hv = Farming.harvest(ctx, p, null, true);
	    if(!hv.started) {
		skip.add(p.id);
		continue;
	    }
	    harvested++;
	    for(String k : hv.gained) {
		got.add(k);
		/* Every onion can give a "crying" one; never planted or kept with the quality ones. */
		if(k.contains(crying))
		    continue;
		boolean isseed = k.contains("seed");
		/* Seed crops replant with seeds only, produce crops with produce only. */
		if(isseed ? !(seedgroup || multi) : seedgroup)
		    continue;
		if(confirmed.add(isseed)) {
		    String was = isseed ? items.seed : items.prod;
		    if(!k.equals(was)) {
			if(was == null)
			    ctx.log("Quality farm: %s gives %s (remembered)", crop.title, k);
			else
			    ctx.log("Quality farm: %s gives %s, not %s as remembered; remembering %s now", crop.title, k, was, k);
			Crops.learnitem(crop, isseed, k);
			if(isseed) items.seed = k; else items.prod = k;
		    }
		}
	    }
	    /* A head lying on the ground gives its quality once opened (openground). */
	    TileLog.harvested(ctx, crop.title, field.name, ptile, pstage, gainedq(ctx, qbefore, items.repl()));
	    /* What can't be replanted (radishes, crying onions) is dropped
	     * right after each harvest, as lettuce leaves and melon slices are
	     * after each split, so it never takes up room in the inventory. */
	    storeextras(ctx, got, items.repl(), keepextras);
	}

	/* 3: seeds that come from opening what lies on the ground. */
	if((crop.proc != null) && (crop.procgob != null))
	    openground(ctx, field, seeds, crop, items, got, keepextras, hq);

	/* 4: everything replantable into the quality containers. */
	storerepl(ctx, seeds, items.repl(), hq);
	if(harvested == 0)
	    ctx.log("Quality farm: nothing ripe in %s", field.name);
	else
	    ctx.log("Quality farm: harvested %d tile(s), the harvest stored in %s", harvested, seeds.name);
	storeextras(ctx, got, items.repl(), keepextras);

	/* 5: plant one empty tile with the best there is. The line for
	 * #information goes out even if planting fails. */
	Planted pl = new Planted();
	try {
	    pl = plant(ctx, field, seeds, crop, items);
	    /* 6: what the harvest dropped on the ground, and the extras dropped during the run. */
	    if(keepextras) {
		if((crop.ground != null) && (crop.proc == null) && (harvested > 0))
		    Farming.collect(ctx, field, crop);
		Farming.pickextras(ctx, field, crop);
	    } else if(harvested > 0) {
		ctx.log("Quality farm: leaving the rest of the harvest on the ground (extras=leave)");
	    }
	} finally {
	    /* 7: the run's point for the quality report, then its charts to #information if anything was harvested. */
	    ctx.log("%s", summary(crop.title, field.name, harvested, hq, pl));
	    History.add(History.QUALITY, crop.title, field.name, History.num(pl.bestleft), (hq[2] > 0) ? History.num(hq[0]) : "",
			(hq[2] > 0) ? History.num(hq[1]) : "", Integer.toString(harvested), History.num(pl.q), (pl.what == null) ? "" : pl.what);
	    if(harvested > 0)
		Notify.harvestcharts(crop.title, field.name);
	}
    }

    static String summary(String crop, String field, int harvested, double[] hq, Planted pl) {
	StringBuilder b = new StringBuilder(String.format("Quality farm %s (%s): harvested %d tile(s)", crop, field, harvested));
	if(hq[2] > 0)
	    b.append(String.format(Locale.ROOT, " (q%.1f-q%.1f)", hq[0], hq[1]));
	if(pl.what != null)
	    b.append(String.format(Locale.ROOT, "; planted 1 tile with %s q%.1f", pl.what, pl.q));
	else
	    b.append("; ").append(pl.why);
	if(pl.bestleft >= 0)
	    b.append(String.format(Locale.ROOT, "; best left in storage q%.1f", pl.bestleft));
	return(b.toString());
    }

    /* The single items in a stack (empty for an item that isn't one). */
    static List<GItem> inside(WItem w) {
	List<GItem> ret = new ArrayList<>();
	Widget c = w.item.contents;
	if(c != null) {
	    for(Widget ch = c.child; ch != null; ch = ch.next) {
		if(ch instanceof GItem)
		    ret.add((GItem)ch);
	    }
	}
	return(ret);
    }

    /* Quality of each single item in w (a stack gives one per item). */
    static List<Double> singleqs(WItem w) {
	List<Double> ret = new ArrayList<>();
	List<GItem> in = inside(w);
	if(in.isEmpty()) {
	    ret.add(BotContext.q(w));
	} else {
	    for(GItem gi : in)
		ret.add(Quality.of(gi));
	}
	return(ret);
    }

    /* Stores carried replantable items; hq, if given, gets {lowest, highest, count}. */
    private static void storerepl(BotContext ctx, Areas.Area seeds, Set<String> repl, double[] hq) {
	if(repl.isEmpty() || (Inv.units(ctx, repl) == 0))
	    return;
	if(hq != null) {
	    waitq(ctx, ctx.maininv(), repl);
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(!repl.contains(BotContext.itemname(w)))
		    continue;
		for(double q : singleqs(w)) {
		    if(q < 0)
			continue;
		    hq[0] = Math.min(hq[0], q);
		    hq[1] = Math.max(hq[1], q);
		    hq[2]++;
		}
	    }
	}
	ctx.note("Storing the carried seeds / produce to replant with in %s, each pile apart", seeds.name);
	Area t = ctx.arrive(seeds);
	/* A non-null order makes deposit Shift+click one pile at a time
	 * (Shift+Ctrl would move every pile; seed piles still never merge).
	 * Produce first, the best first. */
	List<String> kinds = new ArrayList<>(repl);
	Comparator<WItem> order = Comparator.comparingInt((WItem w) -> kinds.indexOf(BotContext.itemname(w)));
	order = order.thenComparingDouble(w -> -BotContext.q(w));
	int left = Storing.deposit(ctx, t, w -> repl.contains(BotContext.itemname(w)), Storing.DEFCONTAINERS, order);
	if(left > 0)
	    throw(new IllegalStateException("The quality containers in " + seeds.name + " are full (" + left + " pile(s) left over)"));
    }

    /*
     * Lettuce, watermelon, pumpkin: pick up each one (by exact name) and open
     * it for seeds. Other outputs are dropped or kept per extras.
     */
    private static void openground(BotContext ctx, Areas.Area field, Areas.Area seeds, Crops.Crop crop, Items items, Set<String> got, boolean keepextras, double[] hq) throws Exception {
	Set<Long> skip = new HashSet<>();
	Set<String> picked = new LinkedHashSet<>(), noproc = new HashSet<>();
	String what = Inv.shortname(crop.procgob);
	int n = 0;
	for(int i = 0; i < 500; i++) {
	    ctx.check();
	    Area t = ctx.arrive(field);
	    List<Gob> heads = ctx.gobs(BotContext.inarea(t).and(g -> !skip.contains(g.id) && crop.procgob.equals(BotContext.resname(g))));
	    if(heads.isEmpty())
		break;
	    if(ctx.fitcount(ctx.maininv(), crop.procsz) < 1) {
		ctx.note("No room for a %s: storing first", what);
		storerepl(ctx, seeds, items.repl(), hq);
		storeextras(ctx, got, items.repl(), keepextras);
		if(ctx.fitcount(ctx.maininv(), crop.procsz) < 1)
		    throw(new IllegalStateException("No room in the inventory to pick up a " + what + " (" + crop.procsz.x + "x" + crop.procsz.y + ")"));
		continue;
	    }
	    Gob g = ctx.nearest(heads);
	    ctx.note("Picking up a %s to %s it (%d left)", what, crop.proc.toLowerCase(), heads.size());
	    if(!ctx.approach(g, 1.0 * MCache.tilesz.x)) {
		skip.add(g.id);
		continue;
	    }
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    Coord htile = BotContext.tileof(g.rc);
	    Map<String, Integer> qbefore = qunits(ctx);
	    long id = g.id;
	    ctx.rclick(g);
	    ctx.waitfor(() -> ctx.holding() || ctx.gobs(x -> x.id == id).isEmpty(), 8000);
	    ctx.sleep(300);
	    if(ctx.holding()) {
		ctx.dropheld();
		ctx.waitfor(() -> !ctx.holding(), 3000);
		ctx.log("Quality farm: a %s didn't fit in the inventory; left on the ground", what);
		skip.add(id);
		continue;
	    }
	    if(!ctx.gobs(x -> x.id == id).isEmpty()) {
		skip.add(id);
		continue;
	    }
	    n++;
	    for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    picked.add(e.getKey());
		    got.add(e.getKey());
		}
	    }
	    got.addAll(Farming.process(ctx, crop, picked, noproc));
	    String s = Crops.item(crop, true);
	    if(s != null)
		items.seed = s;
	    /* The recorded tile this head grew on: the waiting one under or next to it. */
	    Coord from = null;
	    for(Coord tc : TileLog.waiting(ctx, crop.title, field.name)) {
		int d = Math.max(Math.abs(tc.x - htile.x), Math.abs(tc.y - htile.y));
		if((d <= 1) && ((from == null) || (d < Math.max(Math.abs(from.x - htile.x), Math.abs(from.y - htile.y)))))
		    from = tc;
	    }
	    if(from != null)
		TileLog.gave(ctx, crop.title, field.name, from, gainedq(ctx, qbefore, items.repl()));
	    /* The leaves / slices are dropped after the split; the leave/store setting deals with them. */
	    storeextras(ctx, got, items.repl(), keepextras);
	}
	if(n > 0)
	    ctx.log("Quality farm: opened %d %s (%s)", n, what, crop.proc);
    }

    /* The Quality seeds area for this crop. */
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

    /* The seed containers of the area, nearest first. */
    private static List<Gob> containers(BotContext ctx, Area tiles) {
	List<Gob> ret = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)));
	Coord2d me = ctx.mypos();
	if(me != null)
	    ret.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	return(ret);
    }

    /*
     * Harvested items other than the replantable ones (crying onions,
     * radishes, leaves, slices) are dropped on the ground; with store they
     * are picked up at the end of the run. Seeds that aren't replanted
     * can't be told apart on the ground, so those are stored, or dropped
     * to decay, from the inventory.
     */
    private static void storeextras(BotContext ctx, Set<String> got, Set<String> repl, boolean store) throws Exception {
	Set<String> other = new LinkedHashSet<>(got), seedy = new LinkedHashSet<>();
	other.removeAll(repl);
	for(String nm : other) {
	    if(nm.contains("seed"))
		seedy.add(nm);
	}
	other.removeAll(seedy);
	Farming.dropextras(ctx, other);
	if(seedy.isEmpty() || (Inv.units(ctx, seedy) == 0))
	    return;
	if(store) {
	    ctx.note("Storing the rest of the harvest");
	    Farming.store(ctx, seedy);
	} else {
	    Farming.dropall(ctx, seedy);
	}
    }

    /*
     * Piles to plant from: the best with at least 5, or the best merged with
     * the next ones (50 max) until there are 5. Indices; null if not possible.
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

    /* Quality of the chosen piles once merged (weighted average). */
    static double mergedq(List<Pile> use) {
	double sum = 0;
	int n = 0;
	for(Pile p : use) {
	    sum += Math.max(0, p.q) * p.n;
	    n += p.n;
	}
	return((n > 0) ? (sum / n) : -1);
    }

    /*
     * Seeds or produce for multi-stage crops: the better quality, seeds on a
     * tie. Negative means not available.
     */
    static boolean useseeds(double seedq, double prodq) {
	if(seedq < 0)
	    return(false);
	return((prodq < 0) || (seedq >= prodq));
    }

    /* Units carried by name and quality ("name@q"); a stack counts each item in it. */
    static Map<String, Integer> qunits(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm == null)
		continue;
	    List<GItem> in = inside(w);
	    if(in.isEmpty()) {
		ret.merge(nm + "@" + BotContext.q(w), BotContext.units(w), Integer::sum);
	    } else {
		for(GItem gi : in)
		    ret.merge(nm + "@" + Quality.of(gi), 1, Integer::sum);
	    }
	}
	return(ret);
    }

    /* Average quality of the units of names gained since before, NaN if none. */
    private static double gainedq(BotContext ctx, Map<String, Integer> before, Set<String> names) {
	if(names.isEmpty())
	    return(Double.NaN);
	waitq(ctx, ctx.maininv(), names);
	double sum = 0;
	int n = 0;
	for(Map.Entry<String, Integer> e : qunits(ctx).entrySet()) {
	    int at = e.getKey().lastIndexOf('@');
	    double q = Double.parseDouble(e.getKey().substring(at + 1));
	    int d = e.getValue() - before.getOrDefault(e.getKey(), 0);
	    if((d <= 0) || (q < 0) || !names.contains(e.getKey().substring(0, at)))
		continue;
	    sum += q * d;
	    n += d;
	}
	return((n > 0) ? (sum / n) : Double.NaN);
    }

    /* Is every quality of w known (a stack: of each item in it)? */
    private static boolean known(WItem w) {
	for(double q : singleqs(w)) {
	    if(q < 0)
		return(false);
	}
	return(true);
    }

    /* Waits until every item of these kinds in inv shows its quality (at most 5 s). */
    private static void waitq(BotContext ctx, Inventory inv, Set<String> names) {
	ctx.waitfor(() -> {
		for(WItem w : ctx.items(inv)) {
		    if(names.contains(BotContext.itemname(w)) && !known(w))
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
	    Storing.waitloaded(ctx, inv);
	return(inv);
    }

    private Planted plant(BotContext ctx, Areas.Area field, Areas.Area seeds, Crops.Crop crop, Items items) throws Exception {
    	try(Timing.Span t = Timing.begin("planting")) {
    	    return(plant0(ctx, field, seeds, crop, items));
    	}
    }

    private Planted plant0(BotContext ctx, Areas.Area field, Areas.Area seeds, Crops.Crop crop, Items items) throws Exception {
	Planted res = new Planted();
	boolean seedgroup = crop.group.equals(Crops.SEEDS), prodgroup = crop.group.equals(Crops.PRODUCE);
	Area ft = ctx.arrive(field);
	/* The storage is read every run, planting or
	 * not, so the quality report gets a point from every run. */
	boolean nofree = Farming.freelist(ctx, ft).isEmpty();
	if(nofree)
	    ctx.log("Quality farm: no empty plowed tile in %s; nothing planted this run; reading %s for the quality report", field.name, seeds.name);
	/* Look at every seed pile and every single produce item in the quality containers. */
	Area st = ctx.arrive(seeds);
	List<Gob> conts = containers(ctx, st);
	if(conts.isEmpty())
	    throw(new IllegalStateException("No containers in " + seeds.name));
	List<Pile> piles = new ArrayList<>();
	List<Single> singles = new ArrayList<>();
	for(Gob c : conts) {
	    ctx.check();
	    Inventory inv = open(ctx, c);
	    if(inv == null) {
		ctx.log("Quality farm: couldn't open the container at %s", c.rc);
		continue;
	    }
	    /* Never harvested: the items are whatever in here is named after the crop. */
	    for(WItem w : ctx.items(inv)) {
		String nm = BotContext.itemname(w);
		if(nm == null)
		    continue;
		if(!prodgroup && (items.seed == null) && nm.contains("seed") && nm.contains(crop.plant)) {
		    items.seed = nm;
		    Crops.learnitem(crop, true, nm);
		} else if(!seedgroup && (items.prod == null) && nm.endsWith("/" + crop.plant)) {
		    items.prod = nm;	/* A guess by name: a harvest sets the remembered one. */
		}
	    }
	    waitq(ctx, inv, items.repl());
	    for(WItem w : ctx.items(inv)) {
		String nm = BotContext.itemname(w);
		if(nm == null)
		    continue;
		if(nm.equals(items.seed)) {
		    piles.add(new Pile(c.id, BotContext.q(w), BotContext.units(w)));
		} else if(nm.equals(items.prod)) {
		    for(double q : singleqs(w))
			singles.add(new Single(c.id, q));
		}
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
	if(nofree) {
	    res.why = "no empty tile, nothing planted";
	    for(Pile p : piles)
		res.bestleft = Math.max(res.bestleft, p.q);
	    for(Single s : singles)
		res.bestleft = Math.max(res.bestleft, s.q);
	    return(res);
	}
	if(seedgroup && (items.seed == null))
	    throw(new IllegalStateException("No " + crop.title + " seeds in " + seeds.name));
	List<Integer> pick = piles.isEmpty() ? null : choose(piles);
	List<Pile> use = new ArrayList<>();
	if(pick != null) {
	    for(int i : pick)
		use.add(piles.get(i));
	}
	Single best = null;
	for(Single s : singles) {
	    if((best == null) || (s.q > best.q))
		best = s;
	}
	if((pick == null) && (best == null)) {
	    ctx.log("Quality farm: nothing in %s to plant a tile of %s with (%d seed pile(s): %s; no produce); nothing planted", seeds.name, crop.title, piles.size(), piles);
	    res.why = "nothing to plant with";
	    for(Pile p : piles)
		res.bestleft = Math.max(res.bestleft, p.q);
	    return(res);
	}
	boolean byseed = useseeds((pick == null) ? -1 : mergedq(use), (best == null) ? -1 : best.q);
	if((pick != null) && (best != null))
	    ctx.log("Quality farm: seeds %s (q%.1f together) against the best %s q%.1f: planting the %s", use, mergedq(use), Inv.shortname(items.prod), best.q, byseed ? "seeds" : "produce");

	/* The best left in storage afterwards (for the #information line). */
	for(int i = 0; i < piles.size(); i++) {
	    if(!byseed || !pick.contains(i))
		res.bestleft = Math.max(res.bestleft, piles.get(i).q);
	}
	boolean skipped = false;
	for(Single s : singles) {
	    if(!byseed && !skipped && (s == best)) {
		skipped = true;
		continue;
	    }
	    res.bestleft = Math.max(res.bestleft, s.q);
	}

	String item;
	int per;
	if(byseed) {
	    item = items.seed;
	    per = PERTILE;
	    int total = 0;
	    for(Pile p : use)
		total += p.n;
	    if(total > PERTILE)
		res.bestleft = Math.max(res.bestleft, mergedq(use));
	    takepiles(ctx, conts, use, item);
	    WItem pile = merge(ctx, use, item);
	    res.what = "seeds";
	    res.q = BotContext.q(pile);
	    ctx.log("Quality farm: planting with %d seeds at q%.1f", BotContext.units(pile), res.q);
	} else {
	    item = items.prod;
	    per = 1;
	    takesingle(ctx, conts, best, item);
	    res.what = "one " + Inv.shortname(item);
	    res.q = best.q;
	    ctx.log("Quality farm: planting with the best single %s, q%.1f", Inv.shortname(item), best.q);
	}

	/* Plant the nearest empty tile with it. */
	ft = ctx.arrive(field);
	List<Coord> free = Farming.freelist(ctx, ft);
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
		if(item.equals(BotContext.itemname(o)) && ((w == null) || (BotContext.units(o) > BotContext.units(w))))
		    w = o;
	    }
	    if((w == null) || (BotContext.units(w) < per))
		break;
	    /* Produce is planted as a single item, seeds as the pile. */
	    ctx.iactshift(BotContext.single(w));
	    if(!ctx.selectarea(Area.sized(t, Coord.of(1, 1)), UI.MOD_SHIFT, 3000))
		continue;
	    final Area fa = ft;
	    if(ctx.waitfor(() -> !Farming.freelist(ctx, fa).contains(t), 15000)) {
		ctx.waitquiet(500, 10000);
		ctx.log("Quality farm: planted the tile at %s", t);
		TileLog.planted(ctx, crop.title, field.name, t, res.q);
		done = true;
		break;
	    }
	}
	if(!done)
	    ctx.log("Quality farm: couldn't plant any empty tile in %s", field.name);

	/* The rest goes back, each pile apart. */
	storerepl(ctx, seeds, items.repl(), null);
	if(!done) {
	    res.what = null;
	    res.why = "couldn't plant the empty tile";
	    throw(new IllegalStateException("No tile planted"));
	}
	return(res);
    }

    /* Takes the chosen seed piles out of their containers (found again by quality and size). */
    private static void takepiles(BotContext ctx, List<Gob> conts, List<Pile> use, String seed) {
	if(ctx.freeslots(ctx.maininv()) < use.size())
	    throw(new IllegalStateException("No room in the inventory for the seed piles"));
	ctx.log("Quality farm: planting from %s", use);
	Set<String> ss = Collections.singleton(seed);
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
	    waitq(ctx, inv, ss);
	    for(Iterator<Pile> it = todo.iterator(); it.hasNext();) {
		Pile p = it.next();
		if(p.cont != c.id)
		    continue;
		WItem w = null;
		for(WItem o : ctx.items(inv)) {
		    if(seed.equals(BotContext.itemname(o)) && (BotContext.units(o) == p.n) && (BotContext.q(o) == p.q)) {
			w = o;
			break;
		    }
		}
		if(w == null)
		    throw(new IllegalStateException("The seed pile " + p + " is no longer in the container"));
		int was = Inv.units(ctx, ss);
		ctx.transfer(w);
		if(!ctx.waitfor(() -> Inv.units(ctx, ss) > was, 3000))
		    throw(new IllegalStateException("Couldn't take the seed pile " + p + " out"));
		it.remove();
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
    }

    /* Merges the chosen piles. Returns the pile to plant from. */
    private static WItem merge(BotContext ctx, List<Pile> use, String seed) {
	WItem target = carried(ctx, seed, use.get(Math.min(1, use.size() - 1)));
	for(int k = 0; k < use.size(); k++) {
	    if(use.size() == 1)
		break;
	    if(k == 1)
		continue;
	    WItem src = carried(ctx, seed, use.get(k), target);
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
	WItem pile = (use.size() == 1) ? carried(ctx, seed, use.get(0)) : target;
	if(pile == null)
	    throw(new IllegalStateException("Lost track of the seed pile to plant"));
	return(pile);
    }

    /*
     * Takes the best single produce item out of its container. From inside a
     * stack: "take" on the item, then drop it on a free square.
     */
    private static void takesingle(BotContext ctx, List<Gob> conts, Single best, String item) {
	if(ctx.freeslots(ctx.maininv()) < 1)
	    throw(new IllegalStateException("No room in the inventory for the item to plant"));
	Set<String> si = Collections.singleton(item);
	Gob c = null;
	for(Gob g : conts) {
	    if(g.id == best.cont)
		c = g;
	}
	Inventory inv = (c == null) ? null : open(ctx, c);
	if(inv == null)
	    throw(new IllegalStateException("The container with the best " + Inv.shortname(item) + " didn't open again"));
	waitq(ctx, inv, si);
	WItem plain = null;
	GItem inner = null;
	for(WItem o : ctx.items(inv)) {
	    if(!item.equals(BotContext.itemname(o)))
		continue;
	    List<GItem> in = inside(o);
	    if(in.isEmpty()) {
		if(BotContext.q(o) == best.q)
		    plain = o;
	    } else {
		for(GItem gi : in) {
		    if(Quality.of(gi) == best.q)
			inner = gi;
		}
	    }
	}
	int was = Inv.units(ctx, si);
	if(plain != null) {
	    ctx.transfer(plain);
	} else if(inner != null) {
	    ctx.take(inner);
	    if(!ctx.waitfor(ctx::holding, 3000))
		throw(new IllegalStateException("Couldn't pick the best " + Inv.shortname(item) + " out of its stack"));
	    Coord fs = ctx.freeslot(ctx.maininv());
	    if(fs == null) {
		throw(new IllegalStateException("No free inventory square for the item to plant"));
	    }
	    ctx.putheld(ctx.maininv(), fs);
	    if(!ctx.waitfor(() -> !ctx.holding(), 3000))
		throw(new IllegalStateException("Couldn't put the item to plant into the inventory; it is on the cursor"));
	} else {
	    throw(new IllegalStateException("The best " + Inv.shortname(item) + " (q" + best.q + ") is no longer in the container"));
	}
	if(!ctx.waitfor(() -> Inv.units(ctx, si) > was, 3000))
	    throw(new IllegalStateException("Couldn't take the best " + Inv.shortname(item) + " out"));
	ctx.closewindow(inv);
	ctx.sleep(300);
    }

    /* The carried pile of the seed with this pile's size and quality. */
    private static WItem carried(BotContext ctx, String seed, Pile p) {
	return(carried(ctx, seed, p, null));
    }

    /* The same, other than not (two piles alike). */
    private static WItem carried(BotContext ctx, String seed, Pile p, WItem not) {
	for(WItem o : ctx.items(ctx.maininv())) {
	    if((o != not) && seed.equals(BotContext.itemname(o)) && (BotContext.units(o) == p.n) && (BotContext.q(o) == p.q))
		return(o);
	}
	return(null);
    }
}
