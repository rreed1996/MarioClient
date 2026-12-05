package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * swill quality=AREA,AREA dry=yes
 *
 * Turns farming surplus into swill (owner's design, CROPS.md "Swill"); a
 * bot of its own, to be scheduled:
 *  1. every area's Put items that are on the Swill list and have a keep
 *     amount (the number set on the item in the Areas window): what the
 *     area holds above that amount, counted per area (containers, barrels
 *     and stockpiles), is taken out, lowest quality first where it shows,
 *     and poured into the trough of the nearest Swill area;
 *  2. quality seed areas (quality=, by name, owner: parameters): each
 *     container there more than half full gives its lowest-quality items
 *     on the Swill list until it is half full (as Nurgling does).
 * Copies below an item's minimum quality on the Swill list go to the
 * nearest Dumping zone instead (owner: low-quality feed lowers the
 * animals' quality). Carried in the inventory in loads; the trough is
 * emptied into the cisterns as needed (Swill.pour).
 */
public class SwillBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	SwillList sl = SwillList.get();
	if(sl.items.isEmpty())
	    throw(new IllegalStateException("The Swill list is empty (Options > Custom settings > Swill list)"));
	Swill.area(ctx);	/* Fails early without a Swill area. */
	int total = 0;

	/* 1: areas with keep amounts. */
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(Areas.QSEEDS, null))
		continue;	/* Quality seed areas: kept half full in step 2, not by keep amounts. */
	    for(String e : new ArrayList<>(a.put)) {
		ctx.check();
		int keep = Areas.keep(e);
		String pat = Areas.itempat(e);
		if((keep <= 0) || !sl.listed(pat))
		    continue;
		Area tiles = ctx.arrive(a);
		Predicate<String> isit = nm -> (nm != null) && nm.toLowerCase().contains(pat.toLowerCase());
		Map<Long, List<double[]>> seen = new HashMap<>();
		int have = stock(ctx, tiles, isit, pat, seen);
		int extra = have - keep;
		ctx.log("Swill: %s holds %d %s, keeps %d%s", a.name, have, short_(pat), keep, (extra > 0) ? (": " + extra + " to swill") : "");
		if((extra <= 0) || dry)
		    continue;
		total += takeout(ctx, a, isit, pat, extra, seen);
	    }
	}

	/* 2: quality seed chests, down to half full. */
	List<String> qnames = new ArrayList<>(Arrays.asList(StoreBot.split(arg(args, "quality", ""))));
	if(qnames.isEmpty()) {
	    /* Owner: none named = every area with the Quality seeds role. */
	    for(Areas.Area a : ctx.areas.all())
		if(a.has(Areas.QSEEDS, null)) qnames.add(a.name);
	}
	for(String qn : qnames) {
	    ctx.check();
	    Areas.Area a = ctx.areas.byname(qn);
	    if(a == null) {
		ctx.log("Swill: no area called \"%s\" (quality seeds)", qn);
		continue;
	    }
	    total += halve(ctx, a, dry);
	}
	ctx.log(dry ? "Swill: plan only, nothing moved" : "Swill: done, %d item(s) to swill", total);
	if(!dry)
	    swillinfo(ctx, "Swill run: " + total + " item(s) to swill");
    }


    /** Total swill in the Swill area's cisterns, for the Information channel (owner): read from every cistern. */
    public static void swillinfo(BotContext ctx, String what) {
	try {
	    Area t = ctx.arrive(Swill.area(ctx));
	    List<Swill.Cistern> cs = Swill.survey(ctx, t);
	    double sum = 0;
	    List<String> each = new ArrayList<>();
	    for(Swill.Cistern c : cs) {
		sum += c.litres;
		each.add(c.toString());
	    }
	    Notify.info("%s; cisterns %.0f l in %d (%s)", what, sum, cs.size(), String.join(", ", each));
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    Notify.info("%s; cisterns not read (%s)", what, e.getMessage());
	}
    }

    private static String short_(String nm) {
	return(nm.substring(nm.lastIndexOf('/') + 1));
    }

    private static int count(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n += BotContext.units(w);
	return(n);
    }

    /** How many of the item the area holds: containers (by units), barrels (the number in their window) and stockpiles. */
    static int stock(BotContext ctx, Area tiles, Predicate<String> isit, String pat, Map<Long, List<double[]>> seen) {
	int n = 0;
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    ctx.check();
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    List<double[]> here = new ArrayList<>();
	    for(WItem w : ctx.items(inv)) {
		if(isit.test(BotContext.itemname(w))) {
		    n += BotContext.units(w);
		    here.add(new double[] {BotContext.q(w), BotContext.units(w)});
		}
	    }
	    /* What each container holds, for taking the area's lowest quality first. */
	    if(seen != null)
		seen.put(c.id, here);
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
	/* Every barrel with anything in it is opened, and its window says
	 * what it holds (owner: never miss one by guessing from its look). */
	String title = itemtitle(pat);
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.check();
	    if(!Barrels.filled(b))
		continue;	/* Empty: nothing to count. */
	    if(!ctx.approach(b, 1.5 * MCache.tilesz.x))
		continue;
	    ctx.rclick(b);
	    if(!ctx.waitfor(() -> ctx.window(GameFacts.s("win.barrel")) != null, 5000)) {
		ctx.log("Swill: the barrel at %s didn't open; not counted", b.rc);
		continue;
	    }
	    Window w = ctx.window(GameFacts.s("win.barrel"));
	    ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
	    ctx.sleep(200);
	    List<String> tx = ctx.texts(w);
	    double amt = barrelamount(tx, title);
	    String in = Barrels.contents(b);
	    if((amt < 0) && (in != null) && barrelholds(in, pat))
		amt = firstnumber(tx);
	    if(amt < 0)
		ctx.log("Swill: the barrel window at %s doesn't name %s in its text (%s); it is made of: %s", b.rc, title, String.join(" / ", tx), ctx.layout(w));
	    ctx.note("Barrel at %s: %s -> %s", b.rc, String.join(" / ", tx),
		     (amt >= 0) ? (String.format("%.0f ", amt) + title) : ("not " + title));
	    if(amt > 0)
		n += (int)amt;
	    ctx.closewindow(w);
	    ctx.sleep(300);
	}
	for(Gob p : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES)))) {
	    ctx.check();
	    if(ctx.holding())
		ctx.putback();
	    if(!ctx.approach(p, 1.5 * MCache.tilesz.x))
		continue;
	    ctx.rclick(p);
	    if(!ctx.waitfor(() -> {ISBox x = ctx.pilewnd(); return((x != null) && (x.capacity > 0));}, 5000))
		continue;
	    ISBox box = ctx.pilewnd();
	    try {
		if(isit.test(box.itemres().get().name))
		    n += Math.max(0, box.count);
	    } catch(Loading l) {
	    }
	    ctx.closewindow(box);
	    ctx.sleep(300);
	}
	return(n);
    }

    /** The item's name as the game shows it ("Flax Seed"), from its resource; else the pattern's last part. */
    static String itemtitle(String pat) {
	if(pat.contains("/")) {
	    try {
		Resource.Tooltip tt = Resource.remote().loadwait(pat).layer(Resource.tooltip);
		if((tt != null) && (tt.t != null) && !tt.t.isEmpty())
		    return(tt.t);
	    } catch(RuntimeException e) {
	    }
	}
	return(short_(pat));
    }

    /**
     * The amount in a barrel window's texts if they name the item (e.g.
     * "500 of Flax Seeds" for "Flax Seed": the number on the line that
     * names it, or else the first number), or -1 if they don't name it.
     */
    static double barrelamount(List<String> texts, String title) {
	/* Every word of the name, in any order and singular or plural: the
	 * barrel says "3730 seeds of Wheat" for "Wheat Seeds" (owner). */
	List<String> words = new ArrayList<>();
	for(String wd : title.toLowerCase().split("[^a-z]+")) {
	    if(wd.length() > 1)
		words.add(wd.endsWith("s") ? wd.substring(0, wd.length() - 1) : wd);
	}
	if(words.isEmpty())
	    return(-1);
	for(String t : texts) {
	    String tl = t.toLowerCase();
	    boolean all = true;
	    for(String wd : words)
		all &= tl.contains(wd);
	    if(all) {
		double v = Swill.number(t);
		return((v >= 0) ? v : firstnumber(texts));
	    }
	}
	return(-1);
    }

    static double firstnumber(List<String> texts) {
	for(String t : texts) {
	    double v = Swill.number(t);
	    if(v >= 0)
		return(v);
	}
	return(-1);
    }

    /** Does a barrel whose contents overlay is res hold the item pat? (By the item's short name.) */
    static boolean barrelholds(String res, String pat) {
	String s = short_(pat).toLowerCase(), r = res.toLowerCase();
	return(r.contains(s) || s.contains(short_(r)));
    }

    /**
     * Takes need of the item out of area a, in inventory loads, lowest
     * quality first from containers (barrels and piles after), and sends
     * each load to swill (below the minimum quality: to the Dumping zone).
     * Returns how many went.
     */
    static int takeout(BotContext ctx, Areas.Area a, Predicate<String> isit, String pat, int need, Map<Long, List<double[]>> seen) {
	Predicate<WItem> want = w -> isit.test(BotContext.itemname(w));
	/* Owner: newer harvests are better than the oldest in storage, so the
	 * area's lowest quality goes first, wherever it is: from what every
	 * container was seen to hold, pick the lowest copies across the area
	 * and note per container how many and up to which quality. */
	Map<Long, double[]> plan = plan(seen, need, false);
	int done = 0;
	for(int load = 0; (load < 100) && (done < need); load++) {
	    ctx.check();
	    Area tiles = ctx.arrive(a);
	    int left = need - done;
	    /* Copies already carried (e.g. some the trough refused) aren't the area's. */
	    int base = count(ctx, want);
	    IntSupplier more = () -> left - (count(ctx, want) - base);
	    fromcontainers(ctx, tiles, want, more, plan, false);
	    if(more.getAsInt() > 0)
		if(a.has(SeedSort.ROLE, null))
		    SeedSort.take(ctx, tiles, want, pat, more.getAsInt(), false);	/* the lowest barrel first (owner) */
		else
		    Barrels.take(ctx, tiles, want, more.getAsInt());
	    if(more.getAsInt() > 0)
		FetchBot.frompiles(ctx, tiles, isit, more);
	    int got = count(ctx, want) - base;
	    if(got <= 0) {
		ctx.log("Swill: nothing more could be taken out of %s (%d of %d)", a.name, done, need);
		break;
	    }
	    send(ctx, want);
	    done += got;
	}
	return(done);
    }

    /**
     * The area's lowest-quality copies (best: highest) making up need units, from what each
     * container was seen to hold: per container id, {items to take, highest
     * quality to take}. A pile bigger than what is still needed is skipped
     * (it would go below the keep amount). Empty if nothing was seen.
     */
    static Map<Long, double[]> plan(Map<Long, List<double[]>> seen, int need) {return(plan(seen, need, false));}

    /** What every container in the area holds of the item: per container id, {quality, units} per item. */
    static Map<Long, List<double[]>> survey(BotContext ctx, Area tiles, Predicate<WItem> want) {
	Map<Long, List<double[]>> seen = new HashMap<>();
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    ctx.check();
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    List<double[]> here = new ArrayList<>();
	    for(WItem w : ctx.items(inv)) {
		if(want.test(w))
		    here.add(new double[] {BotContext.q(w), BotContext.units(w)});
	    }
	    seen.put(c.id, here);
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
	return(seen);
    }

    static Map<Long, double[]> plan(Map<Long, List<double[]>> seen, int need, boolean best) {
	List<double[]> all = new ArrayList<>();	/* {q, units, container id} */
	for(Map.Entry<Long, List<double[]>> e : seen.entrySet()) {
	    for(double[] it : e.getValue())
		all.add(new double[] {it[0], it[1], e.getKey()});
	}
	all.sort(best ? Comparator.comparingDouble((double[] x) -> x[0]).reversed() : Comparator.comparingDouble((double[] x) -> x[0]));
	Map<Long, double[]> plan = new HashMap<>();
	int left = need;
	for(double[] it : all) {
	    if(left <= 0)
		break;
	    if(!best && (it[1] > 1) && (it[1] > left))
		continue;
	    double[] p = plan.computeIfAbsent((long)it[2], k -> new double[] {0, best ? Double.MAX_VALUE : -Double.MAX_VALUE});
	    p[0]++;
	    p[1] = best ? Math.min(p[1], it[0]) : Math.max(p[1], it[0]);
	    left -= (int)it[1];
	}
	return(plan);
    }

    /**
     * Moves matching items out of the area's containers, lowest quality
     * first: with a plan (see plan()), only from the containers in it, up to
     * its count and quality each; without one (or once it is used up),
     * nearest container first.
     */
    static void fromcontainers(BotContext ctx, Area a, Predicate<WItem> want, IntSupplier need, Map<Long, double[]> plan, boolean best) {
	Set<Long> done = new HashSet<>();
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    boolean planned = (plan != null) && plan.values().stream().anyMatch(p -> p[0] > 0);
	    Gob c = ctx.nearest(ctx.gobs(BotContext.inarea(a).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !done.contains(g.id))
					 .and(g -> !planned || ((plan.get(g.id) != null) && (plan.get(g.id)[0] > 0)))));
	    if(c == null)
		return;
	    done.add(c.id);
	    double[] p = planned ? plan.get(c.id) : null;
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    List<WItem> inside = new ArrayList<>();
	    for(WItem w : ctx.items(inv)) {
		if(want.test(w))
		    inside.add(w);
	    }
	    inside.sort(best ? Comparator.comparingDouble((WItem x) -> BotContext.q(x)).reversed() : Comparator.comparingDouble(BotContext::q));
	    for(WItem w : inside) {
		if((need.getAsInt() <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		if((p != null) && ((p[0] <= 0) || (best ? (BotContext.q(w) < p[1]) : (BotContext.q(w) > p[1]))))
		    break;
		/* A pile bigger than what is left to take would go below the keep amount. */
		if(!best && (BotContext.units(w) > 1) && (BotContext.units(w) > need.getAsInt()))
		    continue;
		int before = ctx.items(ctx.maininv()).size();
		ctx.transfer(w);
		if(ctx.waitfor(() -> ctx.items(ctx.maininv()).size() != before, 2000) && (p != null))
		    p[0]--;
	    }
	    ctx.sleep(300);
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
    }

    /** Carried items matching want: to swill, or to the Dumping zone if below their minimum quality. */
    static void send(BotContext ctx, Predicate<WItem> want) {
	SwillList sl = SwillList.get();
	Predicate<WItem> low = w -> want.test(w) && sl.toolow(BotContext.itemname(w), BotContext.q(w));
	Predicate<WItem> ok = w -> want.test(w) && sl.swills(BotContext.itemname(w), BotContext.q(w));
	if(count(ctx, low) > 0) {
	    Set<Integer> dumps = new LinkedHashSet<>();
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("dump", null))
		    dumps.add(z.id);
	    }
	    if(dumps.isEmpty())
		ctx.log("Swill: items below their minimum quality stay in the inventory (no Dumping zone)");
	    else
		DepositBot.dump(ctx, DepositBot.nearest(ctx, dumps), low);
	}
	/* Owner: low copies are dropped first so the Shift+Ctrl pour can take
	 * the rest in one go; that pour takes every item of the kind, so a kind
	 * whose low copies are still carried (no Dumping zone, or dumping
	 * failed) isn't poured at all. */
	Set<String> lowleft = new HashSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(low.test(w))
		lowleft.add(BotContext.itemname(w));
	}
	for(String nm : lowleft)
	    ctx.log("Swill: low-quality %s still carried, so none of it is poured (the trough would take those too)", short_(nm));
	Predicate<WItem> pour = w -> ok.test(w) && !lowleft.contains(BotContext.itemname(w));
	int left = Swill.pour(ctx, pour);
	if(left > 0)
	    ctx.log("Swill: %d item(s) couldn't go into the trough", left);
    }

    /**
     * Carried items matching what that have an Excess quality seeds area
     * (role excess, item in its Put and Take lists) go into its chests,
     * nearest area first (owner: they go to the bulk fields, not swill).
     */
    static void toexcess(BotContext ctx, Predicate<WItem> what) {
	Set<String> names = new LinkedHashSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w) && (BotContext.itemname(w) != null))
		names.add(BotContext.itemname(w));
	}
	for(String nm : names) {
	    Predicate<WItem> it = w -> nm.equals(BotContext.itemname(w));
	    for(Areas.Area x : ctx.areas.excessfor(ctx.lc, nm)) {
		ctx.check();
		if(count(ctx, it) == 0)
		    break;
		int n = count(ctx, it);
		StoreBot.deposit(ctx, ctx.arrive(x), it, StoreBot.DEFCONTAINERS, null);
		ctx.log("Swill: %d %s to the excess area %s%s", n - count(ctx, it), short_(nm), x.name, (count(ctx, it) > 0) ? " (full)" : "");
	    }
	}
    }

    /**
     * Owner (2026-12-05): once a quality chest is down to half full (or was
     * already), what is left is packed to the top-left, by name and then the
     * best quality first, so it looks half full instead of having gaps: the
     * Sort button's code. A pile is moved by dropping it on its square with
     * a left click, which swaps with a pile there and never merges (owner:
     * only a right-click with a held pile merges).
     */
    private static void repack(BotContext ctx, Inventory inv, Gob c) {
	int moves = InvSort.run(ctx, inv);
	int merged = 0;
	if(moves >= 0) {
	    merged = mergeclose(ctx, inv);
	    if(merged > 0) {
		int again = InvSort.run(ctx, inv);
		moves = (again < 0) ? -1 : moves + again;
	    }
	}
	if(merged > 0)
	    ctx.log("Swill: merged %d seed pile(s) in the quality chest at %s into piles of close quality (within %.1f)", merged, c.rc, CLOSEQ);
	if(moves > 0)
	    ctx.log("Swill: packed the quality chest at %s to the top, best first (%d moved)", c.rc, moves);
	else if(moves < 0)
	    ctx.log("Swill: couldn't finish packing the quality chest at %s", c.rc);
	if(ctx.holding())
	    ctx.putback();
    }

    /** Piles whose qualities are at most this far apart are merged (owner, 2026-12-05). */
    static final double CLOSEQ = 0.5;
    /** The most a seed pile holds. */
    static final int MAXPILE = 50;

    /** A pile with an amount (seeds), not a stack of single items or a single item. */
    static boolean ispile(WItem w) {
	if(w.item.contents != null)
	    return(false);
	try {
	    return(ItemInfo.find(GItem.NumberInfo.class, w.item.info()) != null);
	} catch(Loading l) {
	    return(false);
	}
    }

    /** A pile planned for merging: its square, quality and amount. */
    static class Pl {
	final Coord sq;
	final double q;
	final int n;
	Pl(Coord sq, double q, int n) {this.sq = sq; this.q = q; this.n = n;}
    }

    /**
     * Which piles go onto which (owner, 2026-12-05): of each item, a group
     * starts at the best pile left and takes every pile within CLOSEQ below
     * it, so no two merged piles are further apart than that; the next group
     * starts at the best pile left after it. In a group the piles are poured
     * best first onto a target until it would go over 50, then the next pile
     * becomes the target. Pairs {source, target}, in order. Piles of unknown
     * quality are left alone.
     */
    static List<Pl[]> mergeplan(Map<String, List<Pl>> byname) {
	List<Pl[]> plan = new ArrayList<>();
	for(List<Pl> all : byname.values()) {
	    List<Pl> ps = new ArrayList<>(all);
	    ps.removeIf(p -> p.q < 0);
	    ps.sort((a, b) -> Double.compare(b.q, a.q));
	    int i = 0;
	    while(i < ps.size()) {
		double top = ps.get(i).q;
		int j = i;
		while((j < ps.size()) && (top - ps.get(j).q <= CLOSEQ + 1e-9))
		    j++;
		Pl target = ps.get(i);
		int tn = target.n;
		for(int k = i + 1; k < j; k++) {
		    Pl p = ps.get(k);
		    if(tn >= MAXPILE) {
			target = p;
			tn = p.n;
		    } else if(tn + p.n <= MAXPILE) {
			plan.add(new Pl[] {p, target});
			tn += p.n;
		    } else {
			/* Wouldn't fit whole: it starts the next pile instead (no part merges). */
			target = p;
			tn = p.n;
		    }
		}
		i = j;
	    }
	}
	return(plan);
    }

    private static WItem at(BotContext ctx, Inventory inv, Coord sq) {
	for(WItem w : ctx.items(inv)) {
	    if(w.c.sub(1, 1).div(Inventory.sqsz).equals(sq))
		return(w);
	}
	return(null);
    }

    /**
     * Merges the open quality chest's seed piles of close quality (owner):
     * pick a pile up and right-click the other with it. Returns how many
     * piles went onto another; stops at the first that doesn't merge (the
     * held pile goes back to its square).
     */
    static int mergeclose(BotContext ctx, Inventory inv) {
	Map<String, List<Pl>> byname = new LinkedHashMap<>();
	for(WItem w : ctx.items(inv)) {
	    if(!ispile(w))
		continue;
	    String nm;
	    try {
		nm = InvSort.kind(w);	/* not the tooltip name: it carries the amount */
	    } catch(Loading l) {
		continue;
	    }
	    byname.computeIfAbsent(nm, k -> new ArrayList<>())
		.add(new Pl(w.c.sub(1, 1).div(Inventory.sqsz), BotContext.q(w), BotContext.units(w)));
	}
	int done = 0;
	for(Pl[] m : mergeplan(byname)) {
	    ctx.check();
	    WItem src = at(ctx, inv, m[0].sq), tgt = at(ctx, inv, m[1].sq);
	    if((src == null) || (tgt == null) || (src == tgt))
		break;
	    int tn = BotContext.units(tgt);
	    ctx.take(src);
	    if(!ctx.waitfor(ctx::holding, 3000))
		break;
	    ctx.itemact(tgt);
	    final WItem ft = tgt;
	    if(!ctx.waitfor(() -> !ctx.holding() && (BotContext.units(ft) > tn), 3000)) {
		ctx.log("Swill: a seed pile at %s didn't merge onto the one at %s; stopping the merging", m[0].sq, m[1].sq);
		if(ctx.holding()) {
		    ctx.putheld(inv, m[0].sq);
		    ctx.waitfor(() -> !ctx.holding(), 3000);
		}
		break;
	    }
	    ctx.sleep(200);
	    done++;
	}
	return(done);
    }

    /**
     * Quality seed chests (owner, like Nurgling): each container's close
     * piles are merged first (mergeclose), then one still more than half
     * full gives its lowest-quality items on the Swill list until it is
     * half full. Returns how many went.
     */
    static int halve(BotContext ctx, Areas.Area a, boolean dry) {
	SwillList sl = SwillList.get();
	/* Swill-listed, or kept in an Excess quality seeds area (owner: those
	 * go to the bulk fields instead of swill). */
	Predicate<WItem> listed = w -> {
	    String nm = BotContext.itemname(w);
	    return((nm != null) && (sl.listed(nm) || !ctx.areas.excessfor(ctx.lc, nm).isEmpty()));
	};
	int sent = 0;
	Area tiles = ctx.arrive(a);
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    for(int round = 0; round < 20; round++) {
		ctx.check();
		tiles = ctx.arrive(a);
		if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		    break;
		Inventory inv = ctx.opencontainer(c, 5000);
		if(inv == null)
		    break;
		StoreBot.waitloaded(ctx, inv);
		FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
		/* Owner (2026-12-05): close piles are merged first, so fewer squares
		 * are taken and less goes to swill; only what is still over half
		 * full goes. */
		if((round == 0) && !dry) {
		    int m = mergeclose(ctx, inv);
		    if(m > 0)
			ctx.log("Swill: merged %d seed pile(s) in the quality chest at %s into piles of close quality (within %.1f) before counting", m, c.rc, CLOSEQ);
		}
		int squares = inv.isz.x * inv.isz.y, items = ctx.items(inv).size();
		int over = items - squares / 2;
		if(round == 0)
		    ctx.log("Swill: quality chest at %s in %s holds %d item(s) in %d squares%s", c.rc, a.name, items, squares,
			    (over > 0) ? (": " + over + " lowest to swill") : "");
		if((over <= 0) || dry) {
		    if(!dry)
			repack(ctx, inv, c);
		    ctx.closewindow(inv);
		    ctx.sleep(300);
		    break;
		}
		List<WItem> cand = new ArrayList<>();
		for(WItem w : ctx.items(inv)) {
		    if(listed.test(w))
			cand.add(w);
		}
		cand.sort(Comparator.comparingDouble(BotContext::q));
		int moved = 0;
		Set<String> names = new HashSet<>();
		for(WItem w : cand) {
		    if((moved >= over) || (ctx.freeslots(ctx.maininv()) == 0))
			break;
		    names.add(BotContext.itemname(w));
		    /* Judged by the chest losing it, not the inventory gaining a square:
		     * seeds moved out can join a carried stack (as straw did from piles). */
		    ctx.transfer(w);
		    if(ctx.waitfor(() -> !ctx.items(inv).contains(w), 2000))
			moved++;
		}
		ctx.sleep(300);
		if(moved == 0)
		    repack(ctx, inv, c);
		ctx.closewindow(inv);
		ctx.sleep(300);
		if(moved == 0) {
		    if(cand.isEmpty())
			ctx.log("Swill: nothing in the quality chest at %s is on the Swill list or has an Excess quality seeds area", c.rc);
		    break;
		}
		Predicate<WItem> these = w -> names.contains(BotContext.itemname(w));
		sent += moved;
		toexcess(ctx, these);
		Predicate<WItem> swillable = w -> these.test(w) && sl.listed(BotContext.itemname(w));
		if(count(ctx, swillable) > 0)
		    send(ctx, swillable);
		/* Neither excess room nor swill: back to the quality chests. */
		if(count(ctx, these) > 0) {
		    ctx.log("Swill: %d item(s) had nowhere to go; back to %s", count(ctx, these), a.name);
		    StoreBot.deposit(ctx, ctx.arrive(a), these, StoreBot.DEFCONTAINERS, null);
		    break;
		}
	    }
	}
	return(sent);
    }
}
