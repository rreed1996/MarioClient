package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.sched.Json;
import java.util.*;
import java.util.function.*;

/**
 * Where the bulk farm's replanting seeds/produce come from (owner's design,
 * CROPS.md "Where replanting seeds/produce come from"): after the excess
 * quality areas, every bulk storage area that lists the item under Take
 * (role "Normal bulk seeds/produce" or "Bulk seed sorting"; Quality seeds
 * and Excess areas left out, areas with neither role ignored). The best
 * quality among all of them is taken first, wherever it is; stockpiles,
 * whose quality can't be read, only when containers and barrels run short.
 *
 * Readings of each area's containers and barrels (quality and amount per
 * stack or barrel) are kept in readings.txt and reused for an hour (owner):
 * scheduled runs start a fresh client, so they are kept on disk. Taking
 * from a source updates its reading.
 */
public class BulkSource {
    static final String FILE = "readings.txt";
    static final long FRESH = 60L * 60 * 1000;

    /** One container or barrel as last read: what it holds of the item. */
    static class Src {
	String loc, res, kind;		/* kind: "c" container, "b" barrel */
	List<double[]> stacks = new ArrayList<>();	/* {quality, units} */
	Gob gob = null;			/* when just read */
    }

    static class Reading {
	long at;
	List<Src> srcs = new ArrayList<>();
    }

    private static Map<String, String> recs = null;

    private static synchronized Map<String, String> recs() {
	if(recs == null) {
	    recs = new LinkedHashMap<>();
	    for(String ln : Store.read(FILE)) {
		int t = ln.indexOf('\t');
		if(t > 0)
		    recs.put(ln.substring(0, t), ln.substring(t + 1));
	    }
	}
	return(recs);
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	long now = System.currentTimeMillis();
	for(Iterator<Map.Entry<String, String>> it = recs().entrySet().iterator(); it.hasNext();) {
	    Map.Entry<String, String> e = it.next();
	    Reading r = decode(e.getValue());
	    if((r == null) || (now - r.at > 7 * 24 * FRESH)) {
		it.remove();	/* A week old: of no use any more. */
		continue;
	    }
	    out.add(e.getKey() + "\t" + e.getValue());
	}
	Store.write(FILE, out);
    }

    static String key(Areas.Area a, String item) {return(a.id + "|" + item);}

    static Reading get(Areas.Area a, String item) {
	String s;
	synchronized(BulkSource.class) {s = recs().get(key(a, item));}
	return((s == null) ? null : decode(s));
    }

    static void put(Areas.Area a, String item, Reading r) {
	synchronized(BulkSource.class) {
	    recs().put(key(a, item), encode(r));
	    save();
	}
    }

    /** Forget an area's reading (it didn't match what was there): read again next time. */
    static void forget(Areas.Area a, String item) {
	synchronized(BulkSource.class) {
	    if(recs().remove(key(a, item)) != null)
		save();
	}
    }

    @SuppressWarnings("unchecked")
    static Reading decode(String s) {
	try {
	    Map<String, Object> m = (Map<String, Object>)Json.parse(s);
	    Reading r = new Reading();
	    r.at = ((Number)m.get("at")).longValue();
	    for(Object o : (List<Object>)m.get("srcs")) {
		Map<String, Object> sm = (Map<String, Object>)o;
		Src src = new Src();
		src.loc = (String)sm.get("loc");
		src.res = (String)sm.get("res");
		src.kind = (String)sm.get("kind");
		for(Object so : (List<Object>)sm.get("stacks")) {
		    List<Object> st = (List<Object>)so;
		    src.stacks.add(new double[] {((Number)st.get(0)).doubleValue(), ((Number)st.get(1)).doubleValue()});
		}
		r.srcs.add(src);
	    }
	    return(r);
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    static String encode(Reading r) {
	List<Object> srcs = new ArrayList<>();
	for(Src s : r.srcs) {
	    List<Object> st = new ArrayList<>();
	    for(double[] d : s.stacks)
		st.add(Arrays.asList(d[0], d[1]));
	    Map<String, Object> m = new LinkedHashMap<>();
	    m.put("loc", s.loc);
	    m.put("res", s.res);
	    m.put("kind", s.kind);
	    m.put("stacks", st);
	    srcs.add(m);
	}
	Map<String, Object> m = new LinkedHashMap<>();
	m.put("at", (double)r.at);
	m.put("srcs", srcs);
	return(Json.write(m));
    }

    /** The bulk storage areas for item (owner): roles bulkseed or seedsort, item under Take; not quality or excess areas. */
    static List<Areas.Area> areas(BotContext ctx, String item) {
	List<Areas.Area> ret = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!(a.has(Areas.BULKSEED, null) || a.has(SeedSort.ROLE, null)))
		continue;
	    if(a.has(Areas.QSEEDS, null) || a.has(Areas.EXCESS, null))
		continue;
	    if(a.takes(item))
		ret.add(a);
	}
	return(ret);
    }

    /** Reads every container and barrel of the area for item (walking there), and keeps the reading. */
    static Reading survey(BotContext ctx, Areas.Area a, String item) {
	ctx.note("Reading the %s in %s", short_(item), a.name);
	haven.Area tiles = ctx.arrive(a);
	Predicate<WItem> want = w -> item.equals(BotContext.itemname(w));
	Reading r = new Reading();
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    ctx.check();
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    Src s = src(ctx, c, "c");
	    for(WItem w : ctx.items(inv)) {
		if(want.test(w))
		    s.stacks.add(new double[] {BotContext.q(w), BotContext.units(w)});
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	    if(!s.stacks.isEmpty())
		r.srcs.add(s);
	}
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.check();
	    if(!Barrels.filled(b))
		continue;
	    SeedSort.Bar bar = new SeedSort.Bar(b);
	    if(!SeedSort.read(ctx, bar, item) || bar.other || bar.empty() || (bar.amount <= 0))
		continue;
	    Src s = src(ctx, b, "b");
	    s.stacks.add(new double[] {bar.q, bar.amount});
	    r.srcs.add(s);
	}
	r.at = System.currentTimeMillis();
	put(a, item, r);
	return(r);
    }

    private static Src src(BotContext ctx, Gob g, String kind) {
	Src s = new Src();
	s.loc = ctx.lc.loc(g.rc).encode();
	s.res = BotContext.resname(g);
	s.kind = kind;
	s.gob = g;
	return(s);
    }

    /** The gob a reading is about, if it is in view: the object of its kind nearest the saved spot. */
    static Gob find(BotContext ctx, Src s) {
	if(s.gob != null)
	    return(s.gob);
	Coord2d p;
	try {
	    p = ctx.lc.resolve(Locator.Loc.decode(s.loc));
	} catch(RuntimeException e) {
	    return(null);
	}
	if(p == null)
	    return(null);
	Gob best = null;
	for(Gob g : ctx.gobs(g -> s.res.equals(BotContext.resname(g)))) {
	    if((g.rc.dist(p) < 3) && ((best == null) || (g.rc.dist(p) < best.rc.dist(p))))
		best = g;
	}
	return(best);
    }

    /** A planned take: from this source, stacks of quality at least minq, this many units in all. */
    static class Take {
	final Areas.Area area;
	final Src src;
	double minq = Double.MAX_VALUE, units = 0;
	Take(Areas.Area area, Src src) {this.area = area; this.src = src;}
    }

    /**
     * Takes up to need units of item (a full resource name) into the
     * inventory from bulk storage, best quality first across every bulk
     * area, then stockpiles. Returns how many were gained.
     */
    public static int fetch(BotContext ctx, String item, int need) {
	Predicate<WItem> want = w -> item.equals(BotContext.itemname(w));
	int start = FetchBot.n(ctx, want);
	List<Areas.Area> as = areas(ctx, item);
	if(as.isEmpty()) {
	    ctx.log("Farm: no bulk storage lists %s under Take (give the area the Normal bulk seeds/produce or Bulk seed sorting role)", short_(item));
	    return(0);
	}
	/* Every area's reading: from the last hour, else read now. */
	Map<Areas.Area, Reading> rd = new LinkedHashMap<>();
	long now = System.currentTimeMillis();
	for(Areas.Area a : as) {
	    ctx.check();
	    Reading r = get(a, item);
	    if((r == null) || (now - r.at > FRESH))
		r = survey(ctx, a, item);
	    else
		ctx.note("Using the reading of %s from %d min ago", a.name, (now - r.at) / 60000);
	    rd.put(a, r);
	}
	/* Every stack and barrel, best first; between equals, the nearer area. */
	List<Object[]> all = new ArrayList<>();	/* {Areas.Area, Src, double[] stack} */
	for(Map.Entry<Areas.Area, Reading> e : rd.entrySet())
	    for(Src s : e.getValue().srcs)
		for(double[] st : s.stacks)
		    all.add(new Object[] {e.getKey(), s, st});
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	final Locator.Loc fhere = here;
	ToDoubleFunction<Areas.Area> dist = a -> {
	    try {
		return((fhere == null) ? 0 : ctx.lc.dist(fhere, a.center()));
	    } catch(RuntimeException ex) {
		return(Double.MAX_VALUE);
	    }
	};
	all.sort((x, y) -> {
		int c = Double.compare(((double[])y[2])[0], ((double[])x[2])[0]);
		return((c != 0) ? c : Double.compare(dist.applyAsDouble((Areas.Area)x[0]), dist.applyAsDouble((Areas.Area)y[0])));
	    });
	/* The plan: the best until there are enough. */
	Map<Src, Take> plan = new LinkedHashMap<>();
	double left = need;
	for(Object[] o : all) {
	    if(left <= 0)
		break;
	    double[] st = (double[])o[2];
	    Take t = plan.computeIfAbsent((Src)o[1], k -> new Take((Areas.Area)o[0], (Src)o[1]));
	    double u = Math.min(st[1], left);
	    t.units += u;
	    t.minq = Math.min(t.minq, st[0]);
	    left -= st[1];
	}
	if(!plan.isEmpty()) {
	    Take first = plan.values().iterator().next();
	    ctx.log("Farm: the best %s in bulk storage: q%.1f in %s; taking from %d place(s)", short_(item),
		    ((double[])all.get(0)[2])[0], first.area.name, plan.size());
	}
	/* Areas in the order of their best planned source. */
	Map<Areas.Area, List<Take>> byarea = new LinkedHashMap<>();
	for(Take t : plan.values())
	    byarea.computeIfAbsent(t.area, k -> new ArrayList<>()).add(t);
	for(Map.Entry<Areas.Area, List<Take>> e : byarea.entrySet()) {
	    Areas.Area a = e.getKey();
	    if((FetchBot.n(ctx, want) - start >= need) || (ctx.freeslots(ctx.maininv()) == 0))
		break;
	    haven.Area tiles = ctx.arrive(a);
	    Reading r = rd.get(a);
	    boolean wrong = false;
	    for(Take t : e.getValue()) {
		ctx.check();
		int still = need - (FetchBot.n(ctx, want) - start);
		if((still <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		Gob g = find(ctx, t.src);
		if(g == null) {
		    wrong = true;
		    continue;
		}
		int want_ = (int)Math.min(Math.ceil(t.units), still);
		if(t.src.kind.equals("b")) {
		    int got = Barrels.take(ctx, tiles, want, want_, Collections.singletonList(g));
		    SeedSort.Bar bar = new SeedSort.Bar(g);
		    t.src.stacks.clear();
		    if(SeedSort.read(ctx, bar, item) && !bar.other && !bar.empty() && (bar.amount > 0))
			t.src.stacks.add(new double[] {bar.q, bar.amount});
		    if(got <= 0)
			wrong = true;
		} else {
		    if(!fromcontainer(ctx, g, want, t, want_, start, need))
			wrong = true;
		}
		if(t.src.stacks.isEmpty())
		    r.srcs.remove(t.src);
	    }
	    if(wrong) {
		ctx.log("Farm: %s didn't hold what it did when last read; reading it again next time", a.name);
		forget(a, item);
	    } else {
		put(a, item, r);
	    }
	}
	/* Short still: stockpiles (quality unknown), nearest area first. */
	if((FetchBot.n(ctx, want) - start < need) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    String sh = short_(item).toLowerCase();
	    Predicate<String> wantname = nm -> (nm != null) && nm.toLowerCase().contains(sh);
	    List<Areas.Area> near = new ArrayList<>(as);
	    near.sort(Comparator.comparingDouble(dist));
	    for(Areas.Area a : near) {
		if((FetchBot.n(ctx, want) - start >= need) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		haven.Area tiles = ctx.arrive(a);
		if(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))).isEmpty())
		    continue;
		ctx.note("Not enough in containers and barrels: taking %s from the stockpiles in %s", short_(item), a.name);
		FetchBot.frompiles(ctx, tiles, wantname, () -> need - (FetchBot.n(ctx, want) - start));
	    }
	}
	int got = FetchBot.n(ctx, want) - start;
	ctx.log("Farm: took %d %s from bulk storage%s", got, short_(item), (got < need) ? (" (wanted " + need + ")") : "");
	return(got);
    }

    /** Takes the planned stacks (best first, not below the plan's quality) from one container; updates its reading. */
    private static boolean fromcontainer(BotContext ctx, Gob c, Predicate<WItem> want, Take t, int units, int start, int need) {
	if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
	    return(false);
	Inventory inv = ctx.opencontainer(c, 5000);
	if(inv == null)
	    return(false);
	StoreBot.waitloaded(ctx, inv);
	FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	List<WItem> inside = new ArrayList<>();
	for(WItem w : ctx.items(inv))
	    if(want.test(w)) inside.add(w);
	inside.sort(Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed());
	int base = FetchBot.n(ctx, want);
	for(WItem w : inside) {
	    if((FetchBot.n(ctx, want) - base >= units) || (FetchBot.n(ctx, want) - start >= need) || (ctx.freeslots(ctx.maininv()) == 0))
		break;
	    if(BotContext.q(w) < t.minq)
		break;
	    int before = ctx.items(ctx.maininv()).size();
	    ctx.transfer(w);
	    ctx.waitfor(() -> ctx.items(ctx.maininv()).size() != before, 2000);
	}
	ctx.sleep(400);
	/* What it holds now. */
	t.src.stacks.clear();
	for(WItem w : ctx.items(inv))
	    if(want.test(w)) t.src.stacks.add(new double[] {BotContext.q(w), BotContext.units(w)});
	boolean got = FetchBot.n(ctx, want) > base;
	ctx.closewindow(inv);
	ctx.sleep(300);
	return(got);
    }

    private static String short_(String nm) {
	return(nm.substring(nm.lastIndexOf('/') + 1));
    }
}
