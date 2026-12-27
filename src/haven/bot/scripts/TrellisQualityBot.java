package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;
import static haven.bot.scripts.QualityFarmBot.Single;

/*
 * trellisq field=AREA seeds=AREA crop=grapes|hops|peppercorn
 * Quality farming for trellis plants that stay after a harvest. Each ripe plant is harvested on its
 * own from the tile beside a long side of its trellis, with the scythe kept in the main inventory
 * (owner: on the belt it is put on by itself, and then one harvest takes 3 rows). Each plant's
 * harvest quality is recorded, as Inspect only shows the quality it was planted with (seen: a vine
 * inspected 447 gave grapes q463, hops 443 gave q440). The harvest goes into the quality
 * containers. Then one empty trellis is planted with the best there is, or, with none empty, the
 * plant whose harvests are the worst is destroyed and replanted when the best stored item is
 * better. The grape, hop cone or peppercorn itself is planted, one to a trellis.
 * Design: notes ideas/trellis-quality.md.
 */
public class TrellisQualityBot extends Bot {
    /* A trellis crop: its plant, the item it gives (also planted), and its ripe stage. */
    static class Kind {
	final String title, plant, item;
	final int ripe;
	Kind(String title, String plant, String item, int ripe) {
	    this.title = title; this.plant = plant; this.item = item;
	    this.ripe = GameFacts.i("crop." + plant + ".stage", ripe);
	}
	String gob() {return(GameFacts.s("dir.plants") + plant);}
    }

    /* Seen in the owner's recordings, 2026-12-17. Peas, cucumber, wild gourd: none grown yet (they go when harvested). */
    static final List<Kind> KINDS = Arrays.asList(
	new Kind("Grapes", "wine", "gfx/invobjs/grapes", 6),
	new Kind("Hops", "hops", "gfx/invobjs/hopcones", 6),
	new Kind("Peppercorn", "pepper", "gfx/invobjs/peppercorn", 6));

    static Kind kind(String s) {
	String n = s.toLowerCase().replaceAll("[^a-z]", "");
	if(n.isEmpty())
	    return(null);
	for(Kind k : KINDS) {
	    if(k.title.toLowerCase().equals(n) || k.plant.equals(n) || Inv.shortname(k.item).equals(n))
		return(k);
	}
	if(n.equals("grape") || n.equals("vine"))
	    return(KINDS.get(0));
	if(n.equals("hop"))
	    return(KINDS.get(1));
	if(n.equals("pepper"))
	    return(KINDS.get(2));
	return(null);
    }

    /* Same spot as a plant: a trellis and its plant stand at one position. */
    static final double SAME = 1.0;

    /* One plant's record, by its lasting position. */
    static class Vine {
	final String crop, field, grid, tile, off;
	/* Planting quality (Inspect), -1 unknown. */
	double planted = -1;
	/* Harvests recorded since planting, the sum of their average quality, the last one's. */
	int n = 0;
	double sum = 0, last = -1;
	Vine(String crop, String field, String grid, String tile, String off) {
	    this.crop = crop; this.field = field; this.grid = grid; this.tile = tile; this.off = off;
	}
	String key() {return(grid + "/" + tile + "/" + off);}
	/* What the plant is judged by: its harvests' average, else its planting quality. */
	double score() {return((n > 0) ? (sum / n) : planted);}
	void replanted(double q) {planted = q; n = 0; sum = 0; last = -1;}
	String line() {
	    return(String.join("\t", crop, field, grid, tile, off, History.num(planted), Integer.toString(n),
			       String.format(Locale.ROOT, "%.2f", sum), History.num(last)));
	}
	String where() {return("tile " + tile + " (" + off + ")");}
    }

    static final String FILE = "trellis-vines.txt";

    static synchronized Map<String, Vine> load(String crop, String field) {
	Map<String, Vine> ret = new LinkedHashMap<>();
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t", -1);
	    if((p.length < 9) || !p[0].equals(crop) || !p[1].equals(field))
		continue;
	    Vine v = new Vine(p[0], p[1], p[2], p[3], p[4]);
	    try {
		v.planted = p[5].isEmpty() ? -1 : Double.parseDouble(p[5]);
		v.n = Integer.parseInt(p[6]);
		v.sum = Double.parseDouble(p[7]);
		v.last = p[8].isEmpty() ? -1 : Double.parseDouble(p[8]);
	    } catch(NumberFormatException e) {
		continue;
	    }
	    ret.put(v.key(), v);
	}
	return(ret);
    }

    static synchronized void save(String crop, String field, Map<String, Vine> vines) {
	List<String> out = new ArrayList<>();
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t", -1);
	    if((p.length >= 2) && p[0].equals(crop) && p[1].equals(field))
		continue;
	    out.add(ln);
	}
	for(Vine v : vines.values())
	    out.add(v.line());
	Store.write(FILE, out);
    }

    /* The record for the plant or trellis at g's position (made if new). */
    static Vine vine(BotContext ctx, Map<String, Vine> vines, String crop, String field, Gob g) {
	Coord tc = BotContext.tileof(g.rc);
	String[] a = TileLog.address(ctx, tc);
	Coord2d d = g.rc.sub(BotContext.tilecenter(tc));
	String off = Math.round(d.x) + "," + Math.round(d.y);
	Vine v = new Vine(crop, field, a[0], a[1], off);
	return(vines.computeIfAbsent(v.key(), k -> v));
    }

    /* The two spots to harvest or plant g from: the middle of the tile beside each long side. */
    static List<Coord2d> spots(Gob g) {
	Coord2d d = Coord2d.sc(g.a, MCache.tilesz.x);
	return(new ArrayList<>(Arrays.asList(g.rc.add(d), g.rc.sub(d))));
    }

    /*
     * Walks to the nearer spot beside g that can be reached (owner: the player has to stand at a
     * long side; between two trellises on neighbouring tiles doesn't work, another trellis does).
     * False when neither is reached.
     */
    static boolean toside(BotContext ctx, Gob g) {
	List<Coord2d> sp = spots(g);
	Coord2d me0 = ctx.mypos();
	if(me0 != null)
	    sp.sort(Comparator.comparingDouble(me0::dist));
	for(Coord2d c : sp) {
	    ctx.check();
	    Coord2d me = ctx.mypos();
	    if((me != null) && (me.dist(c) <= Farming.SIDENEAR))
		return(true);
	    for(int i = 0; i < 3; i++) {
		boolean ok = ctx.walk(c, Farming.SIDENEAR);
		ctx.waitfor(() -> !ctx.moving(), 5000);
		me = ctx.mypos();
		if((me != null) && (me.dist(c) <= Farming.SIDENEAR))
		    return(true);
		if(!ok)
		    break;
	    }
	}
	return(false);
    }

    static Gob byid(BotContext ctx, long id) {
	return(ctx.ui.sess.glob.oc.getgob(id));
    }

    /* The plant of this crop standing on trellis t, or null. */
    static Gob planton(BotContext ctx, Gob t, String plantres) {
	List<Gob> ps = ctx.gobs(g -> plantres.equals(BotContext.resname(g)) && (g.rc.dist(t.rc) <= SAME));
	return(ps.isEmpty() ? null : ps.get(0));
    }

    /* The trellis under plant p, or null. */
    static Gob trellisof(BotContext ctx, Gob p) {
	String tr = GameFacts.s("obj.trellis");
	List<Gob> ts = ctx.gobs(g -> tr.equals(BotContext.resname(g)) && (g.rc.dist(p.rc) <= SAME));
	return(ts.isEmpty() ? null : ts.get(0));
    }

    /* Qualities of the units of item gained since before (one entry per unit). */
    static List<Double> gained(BotContext ctx, Map<String, Integer> before, String item) {
	QualityFarmBot.waitq(ctx, ctx.maininv(), Collections.singleton(item));
	List<Double> ret = new ArrayList<>();
	for(Map.Entry<String, Integer> e : QualityFarmBot.qunits(ctx).entrySet()) {
	    int at = e.getKey().lastIndexOf('@');
	    if(!e.getKey().substring(0, at).equals(item))
		continue;
	    double q = Double.parseDouble(e.getKey().substring(at + 1));
	    int d = e.getValue() - before.getOrDefault(e.getKey(), 0);
	    for(int i = 0; (i < d) && (q >= 0); i++)
		ret.add(q);
	}
	return(ret);
    }

    /* Ripe plants of the crop within 2 tiles of p, other than p: their ids. */
    static Set<Long> ripenear(BotContext ctx, Gob p, Kind k) {
	Set<Long> ret = new HashSet<>();
	for(Gob g : ctx.gobs(g -> k.gob().equals(BotContext.resname(g)) && (g.id != p.id) && (g.rc.dist(p.rc) <= 2.5 * MCache.tilesz.x)))
	    if(CropMarker.stage(g) >= k.ripe)
		ret.add(g.id);
	return(ret);
    }

    /*
     * Harvests plant p from beside its trellis. The cue it is done: the plant drops back from ripe
     * (6 to 3 seen) or goes, then the character comes to rest. Null if Harvest wasn't offered.
     */
    static List<Double> harvest(BotContext ctx, Gob p, Kind k) {
	Map<String, Integer> before = QualityFarmBot.qunits(ctx);
	if(!toside(ctx, p))
	    ctx.note("Couldn't stand beside a long side of the trellis at %s; letting the game walk there", p.rc);
	long id = p.id;
	ctx.rclick(p);
	if(!ctx.choose(GameFacts.s("menu.harvest"), 2500))
	    return(null);
	ctx.waitfor(() -> {
		Gob g = byid(ctx, id);
		return((g == null) || (CropMarker.stage(g) < k.ripe));
	    }, 15000);
	ctx.waitquiet(500, 10000);
	return(gained(ctx, before, k.item));
    }

    /*
     * Destroys plant p, never the trellis: the target is checked to be the plant right before.
     * No tool (seen: nothing put on). True once it is gone.
     */
    static boolean destroy(BotContext ctx, Gob p, Kind k) {
	long id = p.id;
	for(int i = 0; i < 3; i++) {
	    ctx.check();
	    Gob t = byid(ctx, id);
	    if(t == null)
		return(true);
	    if(!k.gob().equals(BotContext.resname(t)))
		throw(new IllegalStateException("The object to destroy at " + t.rc + " is " + BotContext.resname(t) + ", not the " + k.title + " plant"));
	    toside(ctx, t);
	    ctx.act(GameFacts.s("act.destroy"));
	    ctx.sleep(300);
	    ctx.clickgob(t, 1, 0);
	    if(!ctx.workstarted(15000)) {
		ctx.rclickmap(ctx.mypos());
		continue;
	    }
	    Felling.idle(ctx, id);
	    ctx.rclickmap(ctx.mypos());
	    if(byid(ctx, id) == null)
		return(true);
	}
	return(byid(ctx, id) == null);
    }

    /*
     * Plants trellis t with the best carried item: held on the cursor and used on the trellis. The
     * cue: the cursor empties and the plant shows on the trellis. True once it does.
     */
    static boolean plant(BotContext ctx, Gob t, Kind k) {
	toside(ctx, t);
	WItem w = null;
	for(WItem o : ctx.items(ctx.maininv())) {
	    if(k.item.equals(BotContext.itemname(o)) && ((w == null) || (BotContext.q(o) > BotContext.q(w))))
		w = o;
	}
	if(w == null)
	    return(false);
	List<GItem> in = QualityFarmBot.inside(w);
	if(in.isEmpty())
	    ctx.take(w);
	else
	    ctx.take(in.get(0));
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(false);
	ctx.itemactgob(t, 0);
	boolean ok = ctx.waitfor(() -> !ctx.holding() && (planton(ctx, t, k.gob()) != null), 10000);
	if(ctx.holding()) {
	    ctx.putback();
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	}
	if(ok)
	    ctx.waitquiet(300, 5000);
	return(ok);
    }

    /* The Quality seeds area listing this crop's item, or the only one there is. */
    static Areas.Area qseedsfor(BotContext ctx, Kind k) {
	List<Areas.Area> all = new ArrayList<>(), mine = new ArrayList<>();
	String key = Inv.shortname(k.item).toLowerCase();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has(Areas.QSEEDS, null))
		continue;
	    all.add(a);
	    List<String> es = new ArrayList<>(a.put);
	    es.addAll(a.take);
	    for(String e : es) {
		if(Areas.itempat(e).toLowerCase().contains(key)) {
		    mine.add(a);
		    break;
		}
	    }
	}
	if(mine.size() == 1)
	    return(mine.get(0));
	if(mine.isEmpty() && (all.size() == 1))
	    return(all.get(0));
	if(all.isEmpty())
	    throw(new IllegalArgumentException("Which area holds the quality " + k.title.toLowerCase() + "? Give seeds=NAME, or give an area the Quality seeds role"));
	throw(new IllegalArgumentException("Several Quality seeds areas could hold " + k.title.toLowerCase() + "; pick one (seeds=NAME), or list " + Inv.shortname(k.item) + " under one area's Put or Take"));
    }

    /* Every single item of the crop in the quality containers. */
    static List<Single> stored(BotContext ctx, Areas.Area seeds, Kind k, List<Gob> conts) {
	List<Single> ret = new ArrayList<>();
	Set<String> si = Collections.singleton(k.item);
	for(Gob c : conts) {
	    ctx.check();
	    Inventory inv = QualityFarmBot.open(ctx, c);
	    if(inv == null) {
		ctx.log("Trellis quality: couldn't open the container at %s", c.rc);
		continue;
	    }
	    QualityFarmBot.waitq(ctx, inv, si);
	    for(WItem w : ctx.items(inv)) {
		if(k.item.equals(BotContext.itemname(w))) {
		    for(double q : QualityFarmBot.singleqs(w))
			ret.add(new Single(c.id, q));
		}
	    }
	    ctx.closewait(inv);
	}
	return(ret);
    }

    static String q(double q) {return((q < 0) ? "?" : String.format(Locale.ROOT, "q%.1f", q));}

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	Mill.quality(true);
	Areas.Area field = QualityFarmBot.area(ctx, arg(args, "field", arg(args, "area", "")), "field");
	Kind k = kind(arg(args, "crop", ""));
	if(k == null) {
	    for(String s : field.specs) {
		if(s.toLowerCase().startsWith("crop:") && (k == null))
		    k = kind(s.substring(5));
	    }
	}
	if(k == null)
	    throw(new IllegalArgumentException("Which crop? Give crop=grapes, hops or peppercorn, or the field a Crop role with one of those"));
	final Kind fk = k;
	String seedname = arg(args, "seeds", "");
	Areas.Area linked = FieldLinks.source(ctx.areas, field);
	Areas.Area seeds = !seedname.isEmpty() ? QualityFarmBot.area(ctx, seedname, "seeds") :
	    ((linked != null) && linked.has(Areas.QSEEDS, null)) ? linked : qseedsfor(ctx, k);
	String trellis = GameFacts.s("obj.trellis");
	Set<String> repl = Collections.singleton(k.item);
	ctx.log("Trellis quality: %s in %s, kept in %s, ripe at stage %d", k.title, field.name, seeds.name, k.ripe);

	Map<String, Vine> vines = load(k.title, field.name);
	double[] hq = {Double.MAX_VALUE, -1, 0};
	int harvested = 0;
	QualityFarmBot.Planted pl = new QualityFarmBot.Planted();
	Predicate<String> scythe = r -> Inv.shortname(r).contains(GameFacts.s("item.scythe"));
	int[] moved = {0, 0};
	try {
	    String err = EquipSets.toinv(ctx, scythe, "scythe", moved);
	    if(err != null)
		throw(new IllegalStateException("The scythe has to come out of the hands and belt first (with it on, one harvest takes 3 rows): " + err));

	    /* 1: every plant, nearest first: harvested if ripe, then inspected for its planting quality. */
	    Area tiles = ctx.arrive(field);
	    final Area ft = tiles;
	    ctx.waitfor(() -> !ctx.gobs(BotContext.inarea(ft).and(g -> trellis.equals(BotContext.resname(g)))).isEmpty(), 5000);
	    Set<Long> done = new HashSet<>();
	    while(true) {
		ctx.check();
		List<Gob> left = ctx.gobs(BotContext.inarea(tiles).and(g -> fk.gob().equals(BotContext.resname(g)) && !done.contains(g.id)));
		if(left.isEmpty())
		    break;
		Gob p = ctx.nearest(left);
		done.add(p.id);
		Vine v = vine(ctx, vines, k.title, field.name, p);
		if(CropMarker.stage(p) >= k.ripe) {
		    if(ctx.freeslots(ctx.maininv()) < 4) {
			QualityFarmBot.storerepl(ctx, seeds, repl, hq);
			tiles = ctx.arrive(field);
			p = byid(ctx, p.id);
			if(p == null)
			    continue;
		    }
		    ctx.note("Harvesting the %s plant at %s", k.title, v.where());
		    Set<Long> near = ripenear(ctx, p, k);
		    List<Double> got = harvest(ctx, p, k);
		    if(got == null) {
			ctx.log("Trellis quality: Harvest wasn't offered on the plant at %s", v.where());
		    } else if(!got.isEmpty()) {
			harvested++;
			double sum = 0, lo = Double.MAX_VALUE, hi = -1;
			for(double x : got) {sum += x; lo = Math.min(lo, x); hi = Math.max(hi, x);}
			double avg = sum / got.size();
			v.n++;
			v.sum += avg;
			v.last = avg;
			ctx.log("Trellis quality: the plant at %s gave %d %s, %s (%s-%s); its harvests average %s over %d",
				v.where(), got.size(), Inv.shortname(k.item), q(avg), q(lo), q(hi), q(v.score()), v.n);
			History.add("hist-trellis.txt", k.title, field.name, v.key(), History.num(v.planted), History.num(avg), History.num(lo), History.num(hi), Integer.toString(got.size()));
			int took = 0;
			for(long nid : near) {
			    Gob g = byid(ctx, nid);
			    if((g != null) && (CropMarker.stage(g) < k.ripe))
				took++;
			}
			if(took > 0)
			    ctx.log("Trellis quality: that harvest also took %d plant(s) next to it, so its record mixes them in. Is a scythe on? Are the trellises too close?", took);
		    }
		}
		Gob now = byid(ctx, p.id);
		if(now != null) {
		    /* Inspect from beside the trellis: the game would walk there, slower than its answer is waited for. */
		    toside(ctx, now);
		    double iq = ctx.objquality(now);
		    if(iq >= 0) {
			if((v.planted >= 0) && (Math.abs(v.planted - iq) >= 0.5)) {
			    ctx.log("Trellis quality: the plant at %s was planted at %s, now %s: replanted by hand? Its harvest record starts over", v.where(), q(v.planted), q(iq));
			    v.replanted(iq);
			} else {
			    v.planted = iq;
			}
		    }
		}
		save(k.title, field.name, vines);
	    }

	    /* 2: the harvest into the quality containers. */
	    QualityFarmBot.storerepl(ctx, seeds, repl, hq);
	    if(harvested == 0)
		ctx.log("Trellis quality: nothing ripe in %s", field.name);

	    /* 3: one trellis replanted. */
	    pl = replant(ctx, field, seeds, k, vines);
	} finally {
	    save(k.title, field.name, vines);
	    /* The scythe goes back where it was. */
	    if(moved[0] > 0) {
		String e = EquipSets.wear(ctx, scythe, "scythe");
		if(e != null)
		    ctx.log("Trellis quality: the scythe didn't go back on: %s", e);
	    } else if(moved[1] > 0) {
		String e = EquipSets.inbelt(ctx, scythe, "scythe");
		if(e != null)
		    ctx.log("Trellis quality: the scythe didn't go back in the belt: %s", e);
	    }
	    ctx.log("%s", QualityFarmBot.summary(k.title, field.name, harvested, hq, pl).replace("Quality farm", "Trellis quality").replace("tile(s)", "plant(s)").replace("1 tile", "1 trellis"));
	    History.add(History.QUALITY, k.title, field.name, History.num(pl.bestleft), (hq[2] > 0) ? History.num(hq[0]) : "",
			(hq[2] > 0) ? History.num(hq[1]) : "", Integer.toString(harvested), History.num(pl.q), (pl.what == null) ? "" : pl.what);
	    if(harvested > 0)
		Notify.harvestcharts(k.title, field.name);
	}
    }

    /*
     * An empty trellis is planted first, and nothing is destroyed that run. Else the plant judged
     * worst (its harvests' average, else its planting quality) is destroyed and replanted when the
     * best stored item is better. The item is in the inventory before anything is destroyed.
     */
    private QualityFarmBot.Planted replant(BotContext ctx, Areas.Area field, Areas.Area seeds, Kind k, Map<String, Vine> vines) throws Exception {
	QualityFarmBot.Planted res = new QualityFarmBot.Planted();
	Set<String> repl = Collections.singleton(k.item);
	String trellis = GameFacts.s("obj.trellis");
	Area st = ctx.arrive(seeds);
	List<Gob> conts = QualityFarmBot.containers(ctx, st);
	if(conts.isEmpty())
	    throw(new IllegalStateException("No containers in " + seeds.name));
	List<Single> all = stored(ctx, seeds, k, conts);
	Single best = null;
	for(Single s : all) {
	    if((s.q >= 0) && ((best == null) || (s.q > best.q)))
		best = s;
	}
	for(Single s : all) {
	    if(s != best)
		res.bestleft = Math.max(res.bestleft, s.q);
	}
	if(best == null) {
	    ctx.log("Trellis quality: no %s in %s to plant with", Inv.shortname(k.item), seeds.name);
	    res.why = "nothing to plant with";
	    return(res);
	}

	Area ft = ctx.arrive(field);
	List<Gob> trs = ctx.gobs(BotContext.inarea(ft).and(g -> trellis.equals(BotContext.resname(g))));
	List<Gob> empty = new ArrayList<>();
	for(Gob t : trs) {
	    boolean taken = false;
	    for(Gob g : ctx.gobs(g -> (g.id != t.id) && (g.rc.dist(t.rc) <= SAME)))
		taken |= BotContext.resname(g) != null && BotContext.resname(g).startsWith(GameFacts.s("dir.plants"));
	    if(!taken)
		empty.add(t);
	}
	Gob target = null, victim = null;
	Vine tv = null;
	if(!empty.isEmpty()) {
	    target = ctx.nearest(empty);
	    tv = vine(ctx, vines, k.title, field.name, target);
	    ctx.log("Trellis quality: the trellis at %s is empty: planting it with the best %s, %s", tv.where(), Inv.shortname(k.item), q(best.q));
	} else {
	    Vine worst = null;
	    for(Gob p : ctx.gobs(BotContext.inarea(ft).and(g -> k.gob().equals(BotContext.resname(g))))) {
		Vine v = vine(ctx, vines, k.title, field.name, p);
		if((v.score() >= 0) && ((worst == null) || (v.score() < worst.score()))) {
		    worst = v;
		    victim = p;
		}
	    }
	    if(worst == null) {
		res.why = "no plant with a known quality to replace";
		res.bestleft = Math.max(res.bestleft, best.q);
		return(res);
	    }
	    String by = (worst.n > 0) ? ("its " + worst.n + " harvest(s) average " + q(worst.score())) : ("planted at " + q(worst.planted) + ", no harvest recorded yet");
	    if(best.q <= worst.score()) {
		ctx.log("Trellis quality: the worst plant, at %s (%s), is no worse than the best stored %s, %s: nothing replaced", worst.where(), by, Inv.shortname(k.item), q(best.q));
		res.why = "nothing better to replant with";
		res.bestleft = Math.max(res.bestleft, best.q);
		return(res);
	    }
	    tv = worst;
	    ctx.log("Trellis quality: replacing the plant at %s (%s) with %s %s", worst.where(), by, Inv.shortname(k.item), q(best.q));
	}

	/* The item first, so nothing is destroyed without it. */
	st = ctx.arrive(seeds);
	QualityFarmBot.takesingle(ctx, QualityFarmBot.containers(ctx, st), best, k.item);
	boolean ok = false;
	try {
	    ft = ctx.arrive(field);
	    if(victim != null) {
		Gob p = byid(ctx, victim.id);
		if(p == null)
		    throw(new IllegalStateException("The plant to replace is gone"));
		target = trellisof(ctx, p);
		if(target == null)
		    throw(new IllegalStateException("No trellis found under the plant at " + tv.where()));
		ctx.note("Destroying the %s plant at %s (not the trellis)", k.title, tv.where());
		if(!destroy(ctx, p, k))
		    throw(new IllegalStateException("The plant at " + tv.where() + " wasn't destroyed"));
		ctx.log("Trellis quality: destroyed the plant at %s", tv.where());
	    }
	    Gob t = byid(ctx, target.id);
	    if(t == null)
		throw(new IllegalStateException("The trellis at " + tv.where() + " is gone"));
	    ok = plant(ctx, t, k);
	    if(!ok)
		throw(new IllegalStateException("The trellis at " + tv.where() + " wasn't planted"));
	    tv.replanted(best.q);
	    res.what = "one " + Inv.shortname(k.item);
	    res.q = best.q;
	    ctx.log("Trellis quality: planted the trellis at %s with %s %s", tv.where(), Inv.shortname(k.item), q(best.q));
	} finally {
	    if(!ok) {
		res.why = "couldn't plant";
		res.bestleft = Math.max(res.bestleft, best.q);
	    }
	    /* Whatever is still carried goes back. */
	    QualityFarmBot.storerepl(ctx, seeds, repl, null);
	}
	return(res);
    }
}
