package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/* What areas hold beyond what they should: counting it, taking it out lowest quality first, sending it on. Quality chests. */
public class Surplus {

    /* Total swill in every Swill area's cisterns, a line for the Manage inventory post: read from every cistern. */
    public static String swillinfo(BotContext ctx) {
	try {
	    List<Swill.Cistern> cs = new ArrayList<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Swill.ROLE, null))
		    cs.addAll(Swill.survey(ctx, ctx.arrive(a)));
	    }
	    double sum = 0;
	    List<String> each = new ArrayList<>();
	    for(Swill.Cistern c : cs) {
		sum += c.litres;
		each.add(c.toString());
	    }
	    ctx.log("Cisterns %.0f l in %d (%s)", sum, cs.size(), String.join(", ", each));
	    /* For the swill report (Scheduler). */
	    History.add(History.CISTERN, "swill", History.num(sum), Integer.toString(cs.size()), History.num(cs.size() * GameFacts.d("num.cistern.litres")), "");
	    return(String.format("🪣 Swill: %.0f l in %d cistern%s", sum, cs.size(), (cs.size() == 1) ? "" : "s"));
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    return("⚠ Swill cisterns not read (" + e.getMessage() + ")");
	}
    }

    /* Amount of the item in the area: containers, barrels and stockpiles. combine: loose items in the containers are combined first. */
    static int stock(BotContext ctx, Area tiles, Predicate<String> isit, String pat, Map<Long, List<double[]>> seen, boolean combine) {
	int n = 0;
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    ctx.check();
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    Storing.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    if(combine)
		StackUp.run(ctx, inv);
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
	    ctx.closewait(inv);
	}
	/* Every barrel with anything in it is opened, and its window says
	 * what it holds (never miss one by guessing from its look). */
	String title = itemtitle(pat);
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.check();
	    if(!Barrels.filled(b))
		continue;	/* Empty: nothing to count. */
	    if(!ctx.approach(b, 1.5 * MCache.tilesz.x))
		continue;
	    ctx.rclick(b);
	    if(!ctx.waitfor(() -> ctx.window(GameFacts.s("win.barrel")) != null, 5000)) {
		ctx.log("InvMan: the barrel at %s didn't open; not counted", b.rc);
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
		ctx.log("InvMan: the barrel window at %s doesn't name %s in its text (%s); it is made of: %s", b.rc, title, String.join(" / ", tx), ctx.layout(w));
	    ctx.note("Barrel at %s: %s -> %s", b.rc, String.join(" / ", tx),
		     (amt >= 0) ? (String.format("%.0f ", amt) + title) : ("not " + title));
	    if(amt > 0)
		n += (int)amt;
	    ctx.closewait(w);
	}
	int missed = 0;
	for(Gob p : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES)))) {
	    ctx.check();
	    ISBox box = Reach.openpile(ctx, p, "InvMan");
	    if(box == null) {
		missed++;
		continue;
	    }
	    try {
		if(isit.test(box.itemres().get().name))
		    n += Math.max(0, box.count);
	    } catch(Loading l) {
	    }
	    ctx.closewait(box);
	}
	if(missed > 0)
	    ctx.log("InvMan: %d pile(s) not reached; not counted", missed);
	return(n);
    }

    /* Display name of the item from its resource, else the pattern's last part. */
    static String itemtitle(String pat) {
	if(Areas.isgroup(pat))
	    return(Areas.grouplabel(pat));
	if(ItemKind.kind(pat))
	    return(ItemList.catalogname(pat));
	if(pat.contains("/")) {
	    try {
		Resource.Tooltip tt = Resource.remote().loadwait(pat).layer(Resource.tooltip);
		if((tt != null) && (tt.t != null) && !tt.t.isEmpty())
		    return(tt.t);
	    } catch(RuntimeException e) {
	    }
	}
	return(Inv.shortname(pat));
    }

    /*
     * The amount in a barrel window's texts if they name the item (e.g.
     * "500 of Flax Seeds" for "Flax Seed": the number on the line that
     * names it, or else the first number), or -1 if they don't name it.
     */
    static double barrelamount(List<String> texts, String title) {
	/* Every word of the name, in any order and singular or plural: the
	 * barrel says "3730 seeds of Wheat" for "Wheat Seeds". */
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

    /* Does a barrel whose contents overlay is res hold the item pat? (By the item's short name.) */
    static boolean barrelholds(String res, String pat) {
	String s = Inv.shortname(pat).toLowerCase(), r = res.toLowerCase();
	return(r.contains(s) || s.contains(Inv.shortname(r)));
    }

    /*
     * Takes need of the item out of area a, in inventory loads, lowest
     * quality first from containers (barrels and piles after), and sends
     * each load to swill (below every Swill area's cut-off: to the Dumping zone).
     * Returns how many went.
     */
    static int takeout(BotContext ctx, Areas.Area a, Predicate<String> isit, String pat, int need, Map<Long, List<double[]>> seen) {
	return(takeout(ctx, a, isit, pat, need, seen, w -> send(ctx, w)));
    }

    /* takeout, with each load handed to deliver. */
    static int takeout(BotContext ctx, Areas.Area a, Predicate<String> isit, String pat, int need, Map<Long, List<double[]>> seen, Consumer<Predicate<WItem>> deliver) {
	Predicate<WItem> want = w -> isit.test(BotContext.itemname(w));
	/*
	 * Lowest quality first across the whole area: pick from what each
	 * container was seen to hold.
	 */
	Map<Long, double[]> plan = plan(seen, need, false);
	int done = 0;
	for(int load = 0; (load < 100) && (done < need); load++) {
	    ctx.check();
	    Area tiles = ctx.arrive(a);
	    int left = need - done;
	    /* Copies already carried (e.g. some the trough refused) aren't the area's. */
	    int base = Inv.units(ctx, want);
	    IntSupplier more = () -> left - (Inv.units(ctx, want) - base);
	    fromcontainers(ctx, tiles, want, more, plan, false);
	    if(more.getAsInt() > 0)
		if(a.has(SeedSort.ROLE, null))
		    SeedSort.take(ctx, tiles, want, pat, more.getAsInt(), false);	/* the lowest barrel first */
		else
		    Barrels.take(ctx, tiles, want, more.getAsInt());
	    if(more.getAsInt() > 0)
		Taking.frompiles(ctx, tiles, isit, more);
	    int got = Inv.units(ctx, want) - base;
	    if(got <= 0) {
		ctx.log("InvMan: nothing more could be taken out of %s (%d of %d)", a.name, done, need);
		break;
	    }
	    deliver.accept(want);
	    done += got;
	}
	return(done);
    }

    /*
     * Plan for taking need units, lowest quality first (best: highest): per
     * container id, {items to take, highest quality to take}. A pile larger
     * than what is still needed is skipped. Empty if nothing was seen.
     */
    static Map<Long, double[]> plan(Map<Long, List<double[]>> seen, int need) {return(plan(seen, need, false));}

    /* What every container in the area holds of the item: per container id, {quality, units} per item. */
    static Map<Long, List<double[]>> survey(BotContext ctx, Area tiles, Predicate<WItem> want) {return(survey(ctx, tiles, want, false));}

    /* combine: loose items in the containers are combined before they are read. */
    static Map<Long, List<double[]>> survey(BotContext ctx, Area tiles, Predicate<WItem> want, boolean combine) {
	Map<Long, List<double[]>> seen = new HashMap<>();
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    ctx.check();
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    Storing.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
	    if(combine)
		StackUp.run(ctx, inv);
	    List<double[]> here = new ArrayList<>();
	    for(WItem w : ctx.items(inv)) {
		if(want.test(w))
		    here.add(new double[] {BotContext.q(w), BotContext.units(w)});
	    }
	    seen.put(c.id, here);
	    ctx.closewait(inv);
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

    /*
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
	    Gob c = ctx.nearest(ctx.gobs(BotContext.inarea(a).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !done.contains(g.id))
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
	    Storing.waitloaded(ctx, inv);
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
	    ctx.closewait(inv);
	}
    }

    /* Carried items matching want: to swill, or to the Dumping zone if below every Swill area's cut-off. */
    static void send(BotContext ctx, Predicate<WItem> want) {
	Predicate<WItem> low = w -> want.test(w) && Swill.toolow(ctx.areas, BotContext.itemname(w), BotContext.q(w));
	Predicate<WItem> ok = w -> want.test(w) && Swill.swills(ctx.areas, BotContext.itemname(w), BotContext.q(w));
	if(Inv.units(ctx, low) > 0) {
	    Set<Integer> dumps = new LinkedHashSet<>();
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("dump", null))
		    dumps.add(z.id);
	    }
	    if(dumps.isEmpty())
		ctx.log("Swill: items below every Swill area's cut-off stay in the inventory (no Dumping zone)");
	    else
		Storing.dump(ctx, Storing.nearest(ctx, dumps), low);
	}
	/* Low copies are dropped first so the Shift+Ctrl pour can take
	 * the rest in one go; that pour takes every item of the kind, so a kind
	 * whose low copies are still carried (no Dumping zone, or dumping
	 * failed) isn't poured at all. */
	Set<String> lowleft = new HashSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(low.test(w))
		lowleft.add(BotContext.itemname(w));
	}
	for(String nm : lowleft)
	    ctx.log("Swill: low-quality %s still carried, so none of it is poured (the trough would take those too)", Inv.shortname(nm));
	Predicate<WItem> pour = w -> ok.test(w) && !lowleft.contains(BotContext.itemname(w));
	int left = Swill.pour(ctx, pour);
	if(left > 0)
	    ctx.log("Swill: %d item(s) couldn't go into the trough", left);
    }

    /*
     * Carried items matching what that have an Excess quality seeds area
     * (role excess, item in its Put and Take lists) go into its chests,
     * nearest area first (they go to the bulk fields, not swill).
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
		if(Inv.units(ctx, it) == 0)
		    break;
		int n = Inv.units(ctx, it);
		Storing.deposit(ctx, ctx.arrive(x), it, Storing.DEFCONTAINERS, null);
		ctx.log("InvMan: %d %s to the excess area %s%s", n - Inv.units(ctx, it), Inv.shortname(nm), x.name, (Inv.units(ctx, it) > 0) ? " (full)" : "");
	    }
	}
    }

    /*
     * Packs what is left in a quality chest to the top-left with InvSort.
     * Dropping a pile on another's square swaps them, it does not merge.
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
	    ctx.log("InvMan: merged %d seed pile(s) in the quality chest at %s into piles of close quality (within %.1f)", merged, c.rc, CLOSEQ);
	if(moves > 0)
	    ctx.log("InvMan: packed the quality chest at %s to the top, best first (%d moved)", c.rc, moves);
	else if(moves < 0)
	    ctx.log("InvMan: couldn't finish packing the quality chest at %s", c.rc);
	if(ctx.holding())
	    ctx.putback();
    }

    /* Piles whose qualities are at most this far apart are merged. */
    static final double CLOSEQ = 0.5;
    /* The most a seed pile holds. */
    static final int MAXPILE = 50;

    /* A pile with an amount (seeds), not a stack of single items or a single item. */
    static boolean ispile(WItem w) {
	if(w.item.contents != null)
	    return(false);
	try {
	    return(ItemInfo.find(GItem.NumberInfo.class, w.item.info()) != null);
	} catch(Loading l) {
	    return(false);
	}
    }

    /* A pile planned for merging: its square, quality and amount. */
    static class Pl {
	final Coord sq;
	final double q;
	final int n;
	Pl(Coord sq, double q, int n) {this.sq = sq; this.q = q; this.n = n;}
    }

    /*
     * Merge plan per item: a group starts at the best pile and takes every
     * pile within CLOSEQ below it. Piles are poured best first onto a target
     * up to 50, then the next pile becomes the target. Pairs {source, target}.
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

    /*
     * Merges the open quality chest's seed piles of close quality:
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
		ctx.log("InvMan: a seed pile at %s didn't merge onto the one at %s; stopping the merging", m[0].sq, m[1].sq);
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

    /*
     * Quality seed chests: merge close piles, then move the lowest-quality
     * Swill-list items out until the area's fill percentage (half by default). Returns how many went.
     */
    static int halve(BotContext ctx, Areas.Area a, boolean dry) {
	boolean was = Mill.quality(true);
	try {
	    return(halve0(ctx, a, dry));
	} finally {
	    Mill.quality(was);
	}
    }

    /*
     * What came out of the quality chests and is still carried: item name -> the area it came from.
     * A chest's few lowest piles were walked to their excess area and back one chest at a time (four
     * round trips of about 2.4 minutes in a nightly run); now the whole row is gone through first and
     * everything is delivered in one round (owner, 2026-12-28), or sooner when the inventory fills.
     */
    private static final Map<String, Areas.Area> carriedout = new LinkedHashMap<>();

    /* The run's quality chests are done (or a new run starts): what is still carried from them is delivered. */
    static void delivered(BotContext ctx) {
	boolean was = Mill.quality(true);
	try {
	    deliver(ctx);
	} finally {
	    Mill.quality(was);
	}
    }

    /* A new run: nothing is carried from an earlier one's chests. */
    static void forgetcarried() {
	carriedout.clear();
    }

    /*
     * Delivers what was taken out of the quality chests: excess areas first, then swill; what has
     * neither goes back to the area it came from. Returns the areas that got items back.
     */
    private static Set<Areas.Area> deliver(BotContext ctx) {
	Set<Areas.Area> back = new LinkedHashSet<>();
	if(carriedout.isEmpty())
	    return(back);
	Map<String, Areas.Area> from = new LinkedHashMap<>(carriedout);
	carriedout.clear();
	SwillList sl = SwillList.get();
	Predicate<WItem> these = w -> from.containsKey(BotContext.itemname(w));
	if(Inv.units(ctx, these) == 0)
	    return(back);
	toexcess(ctx, these);
	Predicate<WItem> swillable = w -> these.test(w) && sl.listed(BotContext.itemname(w));
	if(Inv.units(ctx, swillable) > 0)
	    send(ctx, swillable);
	/* Neither excess room nor swill: back to the quality chests. */
	if(Inv.units(ctx, these) > 0) {
	    for(Areas.Area a : new LinkedHashSet<>(from.values())) {
		Predicate<WItem> its = w -> (from.get(BotContext.itemname(w)) == a);
		if(Inv.units(ctx, its) == 0)
		    continue;
		ctx.log("InvMan: %d item(s) had nowhere to go; back to %s", Inv.units(ctx, its), a.name);
		Storing.deposit(ctx, ctx.arrive(a), its, Storing.DEFCONTAINERS, null);
		back.add(a);
	    }
	}
	return(back);
    }

    private static int halve0(BotContext ctx, Areas.Area a, boolean dry) {
	SwillList sl = SwillList.get();
	/* Swill-listed, or kept in an Excess quality seeds area (those
	 * go to the bulk fields instead of swill). */
	Predicate<WItem> listed = w -> {
	    String nm = BotContext.itemname(w);
	    return((nm != null) && (sl.listed(nm) || !ctx.areas.excessfor(ctx.lc, nm).isEmpty()));
	};
	int sent = 0, pct = FieldLinks.qpct(a);
	Area tiles = ctx.arrive(a);
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g)))) {
	    for(int round = 0; round < 20; round++) {
		ctx.check();
		tiles = ctx.arrive(a);
		if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		    break;
		Inventory inv = ctx.opencontainer(c, 5000);
		if(inv == null)
		    break;
		Storing.waitloaded(ctx, inv);
		FullLooks.sawcontents(c, ctx.items(inv).isEmpty());	/* found empty: not opened again this task to take from */
		/* Close piles are merged first, so fewer squares
		 * are taken and less goes to swill; only what is still over half
		 * full goes. */
		if((round == 0) && !dry) {
		    int m = mergeclose(ctx, inv);
		    if(m > 0)
			ctx.log("InvMan: merged %d seed pile(s) in the quality chest at %s into piles of close quality (within %.1f) before counting", m, c.rc, CLOSEQ);
		    StackUp.run(ctx, inv);
		}
		int squares = inv.isz.x * inv.isz.y, items = ctx.items(inv).size();
		int over = items - (squares * pct / 100);
		if(round == 0)
		    ctx.log("InvMan: quality chest at %s in %s holds %d item(s) in %d squares, keeps %d%%%s", c.rc, a.name, items, squares, pct,
			    (over > 0) ? (": " + over + " lowest to swill") : "");
		if((over <= 0) || dry) {
		    if(!dry)
			repack(ctx, inv, c);
		    ctx.closewait(inv);
		    break;
		}
		List<WItem> cand = new ArrayList<>();
		for(WItem w : ctx.items(inv)) {
		    if(listed.test(w))
			cand.add(w);
		}
		cand.sort(Comparator.comparingDouble(BotContext::q));
		/* No room left for this chest's piles beside what earlier chests gave: those are delivered first. */
		if(!cand.isEmpty() && !carriedout.isEmpty() && (ctx.freeslots(ctx.maininv()) < Math.min(over, cand.size()))) {
		    ctx.closewait(inv);
		    if(deliver(ctx).contains(a))
			break;
		    continue;
		}
		int moved = 0;
		for(WItem w : cand) {
		    if((moved >= over) || (ctx.freeslots(ctx.maininv()) == 0))
			break;
		    String nm = BotContext.itemname(w);
		    /* Judged by the chest losing it, not the inventory gaining a square:
		     * seeds moved out can join a carried stack (as straw did from piles). */
		    ctx.transfer(w);
		    if(ctx.waitfor(() -> !ctx.items(inv).contains(w), 2000)) {
			moved++;
			carriedout.put(nm, a);
		    }
		}
		ctx.sleep(300);
		/* Down to its share (or nothing could go): packed now, while it is open. */
		if((moved == 0) || (moved >= over))
		    repack(ctx, inv, c);
		ctx.closewait(inv);
		if(moved == 0) {
		    if(cand.isEmpty())
			ctx.log("InvMan: nothing in the quality chest at %s is on the Swill list or has an Excess quality seeds area", c.rc);
		    break;
		}
		sent += moved;
		/* Its share is reached: what came out is carried along to the next chest and delivered with the rest. */
		if(moved >= over)
		    break;
		/* More has to come out than could be carried: delivered now, then this chest again. */
		if(deliver(ctx).contains(a))
		    break;
	    }
	}
	return(sent);
    }

    /* One container stack or barrel of bulk storage: its quality, units and area. chest: never dumped. */
    private static class Low {
	final double q;
	final int n;
	final Areas.Area a;
	boolean chest;
	Low(double q, int n, Areas.Area a) {this.q = q; this.n = n; this.a = a;}
    }

    /* Chests of a bulk area with a keep amount hold the best: never taken from to make room. */
    private static boolean keptchests(BotContext ctx, Areas.Area a, String item) {
	return(KeepBest.keep(ctx.areas, a, item) > 0);
    }

    /* Every container stack and barrel of item in the bulk storage areas, read now, lowest first. */
    private static List<Low> bulkstock(BotContext ctx, String item) {
	List<Low> ret = new ArrayList<>();
	for(Areas.Area a : BulkSource.areas(ctx, item)) {
	    BulkSource.Reading r = BulkSource.survey(ctx, a, item);
	    if(r == null)
		continue;
	    boolean kc = keptchests(ctx, a, item);
	    for(BulkSource.Src s : r.srcs) {
		for(double[] st : s.stacks) {
		    Low l = new Low(st[0], (int)st[1], a);
		    l.chest = kc && "c".equals(s.kind);
		    ret.add(l);
		}
	    }
	}
	ret.sort(Comparator.comparingDouble((Low l) -> l.q));
	return(ret);
    }

    private static int units(List<Low> ls) {
	int n = 0;
	for(Low l : ls)
	    n += l.n;
	return(n);
    }

    private static Areas.Area dumpzone(BotContext ctx) {
	Set<Integer> dz = new LinkedHashSet<>();
	for(Areas.Area z : ctx.areas.all()) {
	    if(z.has("dump", null))
		dz.add(z.id);
	}
	return(dz.isEmpty() ? null : Storing.nearest(ctx, dz));
    }

    /*
     * Storage is full and copies of item are still carried: that many units,
     * the lowest of carried and stored together, leave (Storing.away). Chests
     * that keep the best are left alone. Returns how many went.
     */
    public static int makeroom(BotContext ctx, String item) {
	try(Timing.Span t = Timing.begin("making room in storage")) {
	    List<WItem> carried = new ArrayList<>();
	    int c = 0;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(item.equals(BotContext.itemname(w))) {
		    c += Math.max(1, BotContext.units(w));
		    carried.add(w);
		}
	    }
	    if(c == 0)
		return(0);
	    List<Low> st = bulkstock(ctx, item);
	    /* The lowest c units of carried and stored together. */
	    carried.sort(Comparator.comparingDouble(BotContext::q));
	    List<double[]> cq = new ArrayList<>(), sq = new ArrayList<>();
	    for(WItem w : carried)
		cq.add(new double[] {BotContext.q(w), Math.max(1, BotContext.units(w))});
	    for(Low l : st) {
		if(!l.chest)
		    sq.add(new double[] {l.q, l.n});
	    }
	    int[] pick = lowest(cq, sq, c);
	    Set<WItem> go = Collections.newSetFromMap(new IdentityHashMap<>());
	    go.addAll(carried.subList(0, pick[0]));
	    int fromstore = pick[1];
	    ctx.log("Storage is full with %d %s still carried: the lowest leave (%d carried stacks, %d units from storage)",
		    c, Inv.shortname(item), go.size(), fromstore);
	    int done = 0;
	    if(!go.isEmpty()) {
		Predicate<WItem> mine = w -> go.contains(w);
		int u0 = Inv.units(ctx, mine);
		Storing.away(ctx, mine, true);
		done += u0 - Inv.units(ctx, mine);
	    }
	    if(fromstore > 0)
		done += sendlowest(ctx, item, st, fromstore);
	    return(done);
	}
    }

    /*
     * Of n units, the lowest among carried and stored ({quality, units}, each
     * lowest first): {carried stacks from the start, stored units}. Ties go to carried.
     */
    static int[] lowest(List<double[]> carried, List<double[]> stored, int n) {
	int ci = 0, si = 0, fromstore = 0, left = n;
	while(left > 0) {
	    double[] w = (ci < carried.size()) ? carried.get(ci) : null;
	    double[] l = (si < stored.size()) ? stored.get(si) : null;
	    if((w == null) && (l == null))
		break;
	    if((l == null) || ((w != null) && (w[0] <= l[0]))) {
		left -= (int)w[1];
		ci++;
	    } else {
		int k = Math.min(left, (int)l[1]);
		fromstore += k;
		left -= k;
		si++;
	    }
	}
	return(new int[] {ci, fromstore});
    }

    /* n units of item out of bulk storage, lowest first as read in st, sent away. Returns how many went. */
    private static int sendlowest(BotContext ctx, String item, List<Low> st, int n) {
	/* Units per area, lowest first. */
	Map<Areas.Area, Integer> per = new LinkedHashMap<>();
	int left = n;
	for(Low l : st) {
	    if(l.chest)
		continue;
	    if(left <= 0)
		break;
	    int k = Math.min(left, l.n);
	    per.merge(l.a, k, Integer::sum);
	    left -= k;
	}
	/* Copies carried before this aren't storage's. */
	Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	before.addAll(ctx.items(ctx.maininv()));
	Predicate<String> isit = item::equals;
	Predicate<WItem> fresh = w -> item.equals(BotContext.itemname(w)) && !before.contains(w);
	int[] sent = {0};
	Consumer<Predicate<WItem>> deliver = got -> {
	    Predicate<WItem> mine = w -> got.test(w) && fresh.test(w);
	    int u0 = Inv.units(ctx, mine);
	    Storing.away(ctx, mine, true);
	    sent[0] += u0 - Inv.units(ctx, mine);
	};
	for(Map.Entry<Areas.Area, Integer> e : per.entrySet()) {
	    ctx.check();
	    Areas.Area a = e.getKey();
	    if(keptchests(ctx, a, item)) {
		/* Barrels only, the lowest first, in inventory loads. */
		int left2 = e.getValue();
		for(int load = 0; (load < 100) && (left2 > 0); load++) {
		    ctx.check();
		    int got = SeedSort.take(ctx, ctx.arrive(a), fresh, item, left2, false);
		    if(got <= 0)
			break;
		    deliver.accept(fresh);
		    left2 -= got;
		}
		continue;
	    }
	    Map<Long, List<double[]>> seen = survey(ctx, ctx.arrive(a), w -> item.equals(BotContext.itemname(w)));
	    takeout(ctx, a, isit, item, e.getValue(), seen, deliver);
	}
	ctx.log("Sent the lowest %d %s out of bulk storage", sent[0], Inv.shortname(item));
	return(sent[0]);
    }
}
