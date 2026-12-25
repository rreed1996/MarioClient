package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * Bulk areas with chests and a keep amount for an item: the chests hold the
 * best of it, the keep amount in whole stacks. The rest leaves the area.
 */
public class KeepBest {
    /* Plan entry sources, in the order they win among equal qualities. */
    static final int CHEST = 0, CARRIED = 1, BARREL = 2;

    public static boolean bulk(Areas.Area a) {
	return(a.has(Areas.BULKSEED, null) || a.has(SeedSort.ROLE, null));
    }

    /*
     * The keep amount of item in a bulk area: typed on its Put entry, else what
     * the fields linked to it take (FieldLinks.need). 0 if none or not a bulk area.
     */
    public static int keep(Areas areas, Areas.Area a, String item) {
	if(!bulk(a))
	    return(0);
	int k = SeedSort.keep(a, item);
	return((k > 0) ? k : FieldLinks.need(areas, a, item));
    }

    public static boolean chests(BotContext ctx, Area tiles) {
	return(!ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS))).isEmpty());
    }

    /*
     * Entries {quality, units, source}. Best first, then by source, until keep
     * units are covered. Chest and carried stacks go whole, a barrel gives only
     * what is still needed. Returns the units each entry keeps in the chests.
     */
    static int[] plan(List<double[]> e, int keep) {
	Integer[] ord = new Integer[e.size()];
	for(int i = 0; i < ord.length; i++)
	    ord[i] = i;
	Arrays.sort(ord, (x, y) -> (e.get(x)[0] != e.get(y)[0]) ? Double.compare(e.get(y)[0], e.get(x)[0]) : Double.compare(e.get(x)[2], e.get(y)[2]));
	int[] ret = new int[e.size()];
	int left = keep;
	for(int i : ord) {
	    if(left <= 0)
		break;
	    int n = (int)e.get(i)[1];
	    int k = ((int)e.get(i)[2] == BARREL) ? Math.min(n, left) : n;
	    ret[i] = k;
	    left -= k;
	}
	return(ret);
    }

    /*
     * Brings the chests of area a to the best keep units of item: carried
     * copies matching what, the chests and (trim) the barrels together. What is
     * not kept leaves (Storing.away). dry: the plan is logged, nothing moves.
     * Returns how many units left the area.
     */
    public static int settle(BotContext ctx, Areas.Area a, String item, int keep, Predicate<WItem> what, boolean trim, boolean dry) {
	try(Timing.Span t = Timing.begin("keeping the best in chests")) {
	    if(!dry)
		BulkSource.touched(a);
	    return(settle0(ctx, a, item, keep, what, trim, dry));
	}
    }

    private static int settle0(BotContext ctx, Areas.Area a, String item, int keep, Predicate<WItem> what, boolean trim, boolean dry) {
	Area tiles = ctx.arrive(a);
	Predicate<WItem> isit = w -> Areas.matchpat(item, BotContext.itemname(w));
	Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	before.addAll(ctx.items(ctx.maininv()));
	/* Carried copies of the run, and anything of the item taken out here. */
	Predicate<WItem> ours = w -> isit.test(w) && (what.test(w) || !before.contains(w));

	Map<Long, List<double[]>> seen = Surplus.survey(ctx, tiles, isit, !dry);
	List<WItem> carried = new ArrayList<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(isit.test(w) && what.test(w))
		carried.add(w);
	}
	List<SeedSort.Bar> bars = new ArrayList<>();
	if(trim && !Barrels.inarea(ctx, tiles).isEmpty()) {
	    for(SeedSort.Bar b : SeedSort.survey(ctx, tiles, item)) {
		if(!b.other && !b.empty() && (b.amount > 0))
		    bars.add(b);
	    }
	}

	List<double[]> e = new ArrayList<>();
	int inchests = 0;
	for(List<double[]> l : seen.values()) {
	    for(double[] st : l) {
		e.add(new double[] {st[0], Math.max(1, st[1]), CHEST});
		inchests += (int)Math.max(1, st[1]);
	    }
	}
	int c0 = e.size();
	for(WItem w : carried)
	    e.add(new double[] {BotContext.q(w), Math.max(1, BotContext.units(w)), CARRIED});
	int b0 = e.size();
	for(SeedSort.Bar b : bars)
	    e.add(new double[] {b.q, (int)Math.floor(b.amount), BARREL});
	int[] k = plan(e, keep);

	/* Chest stacks to take out, counted by quality: before a chest is opened only the quality is known. */
	Map<String, Integer> out = new HashMap<>();
	int outn = 0, kept = 0;
	double low = Double.MAX_VALUE;
	for(int i = 0; i < e.size(); i++) {
	    if(k[i] > 0) {
		kept += k[i];
		low = Math.min(low, e.get(i)[0]);
	    }
	    if((i < c0) && (k[i] == 0)) {
		out.merge(stkey(e.get(i)[0], (int)e.get(i)[1]), 1, Integer::sum);
		outn++;
	    }
	}
	Set<WItem> in = Collections.newSetFromMap(new IdentityHashMap<>());
	for(int i = c0; i < b0; i++) {
	    if(k[i] > 0)
		in.add(carried.get(i - c0));
	}
	int barin = 0, barout = 0;
	for(int i = b0; i < e.size(); i++) {
	    barin += k[i];
	    barout += (int)e.get(i)[1] - k[i];
	}
	ctx.log("Keep best: %s keeps the best %d %s in its chests%s; the chests hold %d. %d chest stack(s) out, %d carried stack(s) in%s",
		a.name, keep, Inv.shortname(item), (kept > 0) ? String.format(" (q%.1f and up)", low) : "", inchests, outn, in.size(),
		bars.isEmpty() ? "" : String.format(", %d from the barrels in and %d out", barin, barout));
	if(dry)
	    return(0);

	int gone = 0;
	/* The chests' loose items are combined only once nothing is to come out: out goes by stack quality and size. */
	/* Rounds: make room in the chests, put the best in, send the rest away when the inventory is full. */
	for(int round = 0; round < 50; round++) {
	    ctx.check();
	    boolean moved = false;
	    /* The better ones go in first while the chests have room, so the
	     * inventory frees up before anything is taken out. */
	    {
		int c = Inv.units(ctx, w -> in.contains(w));
		if(c > 0) {
		    Storing.deposit(ctx, tiles, w -> in.contains(w), Storing.DEFCONTAINERS, null, outn == 0);
		    moved |= Inv.units(ctx, w -> in.contains(w)) < c;
		}
	    }
	    if(outn > 0) {
		if(ctx.freeslots(ctx.maininv()) == 0) {
		    gone += away(ctx, ours.and(w -> !in.contains(w)));
		    tiles = ctx.arrive(a);
		}
		int n = takeout(ctx, tiles, isit, out);
		outn -= n;
		moved |= n > 0;
	    }
	    int c = Inv.units(ctx, w -> in.contains(w));
	    if(c > 0) {
		Storing.deposit(ctx, tiles, w -> in.contains(w), Storing.DEFCONTAINERS, null, outn == 0);
		moved |= Inv.units(ctx, w -> in.contains(w)) < c;
	    }
	    if(((outn == 0) && (Inv.units(ctx, w -> in.contains(w)) == 0)) || !moved)
		break;
	}

	/* Barrel seeds better than the chests' worst: into the chests, best barrel first. */
	for(int i = b0; i < e.size(); i++) {
	    SeedSort.Bar b = bars.get(i - b0);
	    int need = k[i];
	    for(int load = 0; (load < 20) && (need > 0); load++) {
		ctx.check();
		if(ctx.freeslots(ctx.maininv()) == 0) {
		    gone += away(ctx, ours.and(w -> !in.contains(w)));
		    tiles = ctx.arrive(a);
		}
		Set<WItem> pre = Collections.newSetFromMap(new IdentityHashMap<>());
		pre.addAll(ctx.items(ctx.maininv()));
		Predicate<WItem> fresh = w -> isit.test(w) && !pre.contains(w);
		int got = Barrels.take(ctx, tiles, fresh, need, Collections.singletonList(b.g));
		if(got <= 0)
		    break;
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(fresh.test(w))
			in.add(w);
		}
		Storing.deposit(ctx, tiles, w -> in.contains(w), Storing.DEFCONTAINERS, null);
		need -= got;
	    }
	}

	/* Everything carried that the chests don't keep leaves, then the barrels are emptied, lowest first. */
	gone += away(ctx, w -> ours.test(w) || in.contains(w));
	if(barout > 0) {
	    List<SeedSort.Bar> rest = new ArrayList<>(bars);
	    rest.sort(Comparator.comparingDouble((SeedSort.Bar b) -> b.q));
	    for(SeedSort.Bar b : rest) {
		for(int load = 0; load < 100; load++) {
		    ctx.check();
		    tiles = ctx.arrive(a);
		    Set<WItem> pre = Collections.newSetFromMap(new IdentityHashMap<>());
		    pre.addAll(ctx.items(ctx.maininv()));
		    Predicate<WItem> fresh = w -> isit.test(w) && !pre.contains(w);
		    int got = Barrels.take(ctx, tiles, fresh, 0, Collections.singletonList(b.g));
		    if(got <= 0)
			break;
		    gone += away(ctx, fresh);
		}
	    }
	}
	return(gone);
    }

    /* Takes chest stacks whose quality is in out (that many of each) into the inventory. Returns how many. */
    /* A chest stack by quality and size: two stacks of one quality but different sizes (a kept 50 and an unkept 3) are never mixed up. */
    private static String stkey(double q, int units) {
	return(String.format("%.1f/%d", q, Math.max(1, units)));
    }

    private static int takeout(BotContext ctx, Area tiles, Predicate<WItem> isit, Map<String, Integer> out) {
	int n = 0;
	Set<Long> done = new HashSet<>();
	while(ctx.freeslots(ctx.maininv()) > 0) {
	    ctx.check();
	    if(out.values().stream().allMatch(v -> v <= 0))
		break;
	    Gob c = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !done.contains(g.id))));
	    if(c == null)
		break;
	    done.add(c.id);
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    Storing.waitloaded(ctx, inv);
	    for(WItem w : ctx.items(inv)) {
		if(ctx.freeslots(ctx.maininv()) == 0)
		    break;
		String q = stkey(BotContext.q(w), BotContext.units(w));
		if(!isit.test(w) || (out.getOrDefault(q, 0) <= 0))
		    continue;
		int before = ctx.items(ctx.maininv()).size();
		ctx.transfer(w);
		if(ctx.waitfor(() -> ctx.items(ctx.maininv()).size() != before, 2000)) {
		    out.merge(q, -1, Integer::sum);
		    n++;
		}
	    }
	    ctx.sleep(300);
	    ctx.closewait(inv);
	}
	return(n);
    }

    /* Carried items matching want leave: Storage, swill, the Dumping zone. Returns how many units went. */
    private static int away(BotContext ctx, Predicate<WItem> want) {
	int n0 = Inv.units(ctx, want);
	if(n0 == 0)
	    return(0);
	Storing.away(ctx, want, true);
	return(n0 - Inv.units(ctx, want));
    }
}
