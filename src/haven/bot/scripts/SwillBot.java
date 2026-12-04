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
	    for(String e : new ArrayList<>(a.put)) {
		ctx.check();
		int keep = Areas.keep(e);
		String pat = Areas.itempat(e);
		if((keep <= 0) || !sl.listed(pat))
		    continue;
		Area tiles = ctx.arrive(a);
		Predicate<String> isit = nm -> (nm != null) && nm.toLowerCase().contains(pat.toLowerCase());
		int have = stock(ctx, tiles, isit, pat);
		int extra = have - keep;
		ctx.log("Swill: %s holds %d %s, keeps %d%s", a.name, have, short_(pat), keep, (extra > 0) ? (": " + extra + " to swill") : "");
		if((extra <= 0) || dry)
		    continue;
		total += takeout(ctx, a, isit, extra);
	    }
	}

	/* 2: quality seed chests, down to half full. */
	for(String qn : StoreBot.split(arg(args, "quality", ""))) {
	    ctx.check();
	    Areas.Area a = ctx.areas.byname(qn);
	    if(a == null) {
		ctx.log("Swill: no area called \"%s\" (quality seeds)", qn);
		continue;
	    }
	    total += halve(ctx, a, dry);
	}
	ctx.log(dry ? "Swill: plan only, nothing moved" : "Swill: done, %d item(s) to swill", total);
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
    static int stock(BotContext ctx, Area tiles, Predicate<String> isit, String pat) {
	int n = 0;
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)))) {
	    ctx.check();
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    for(WItem w : ctx.items(inv)) {
		if(isit.test(BotContext.itemname(w)))
		    n += BotContext.units(w);
	    }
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
	    if(!ctx.waitfor(() -> ctx.window("Barrel") != null, 5000)) {
		ctx.log("Swill: the barrel at %s didn't open; not counted", b.rc);
		continue;
	    }
	    Window w = ctx.window("Barrel");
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
    static int takeout(BotContext ctx, Areas.Area a, Predicate<String> isit, int need) {
	Predicate<WItem> want = w -> isit.test(BotContext.itemname(w));
	int done = 0;
	for(int load = 0; (load < 100) && (done < need); load++) {
	    ctx.check();
	    Area tiles = ctx.arrive(a);
	    int left = need - done;
	    /* Copies already carried (e.g. some the trough refused) aren't the area's. */
	    int base = count(ctx, want);
	    IntSupplier more = () -> left - (count(ctx, want) - base);
	    fromcontainers(ctx, tiles, want, more);
	    if(more.getAsInt() > 0)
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

    /** Moves matching items out of the area's containers, lowest quality first. */
    static void fromcontainers(BotContext ctx, Area a, Predicate<WItem> want, IntSupplier need) {
	Set<Long> done = new HashSet<>();
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    Gob c = ctx.nearest(ctx.gobs(BotContext.inarea(a).and(BotContext.named(StoreBot.DEFCONTAINERS)).and(g -> !done.contains(g.id))));
	    if(c == null)
		return;
	    done.add(c.id);
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		continue;
	    StoreBot.waitloaded(ctx, inv);
	    List<WItem> inside = new ArrayList<>();
	    for(WItem w : ctx.items(inv)) {
		if(want.test(w))
		    inside.add(w);
	    }
	    inside.sort(Comparator.comparingDouble(BotContext::q));
	    for(WItem w : inside) {
		if((need.getAsInt() <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		/* A pile bigger than what is left to take would go below the keep amount. */
		if((BotContext.units(w) > 1) && (BotContext.units(w) > need.getAsInt()))
		    continue;
		int before = ctx.items(ctx.maininv()).size();
		ctx.transfer(w);
		ctx.waitfor(() -> ctx.items(ctx.maininv()).size() != before, 2000);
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
	int left = Swill.pour(ctx, ok);
	if(left > 0)
	    ctx.log("Swill: %d item(s) couldn't go into the trough", left);
    }

    /**
     * Quality seed chests (owner, like Nurgling): each container more than
     * half full gives its lowest-quality items on the Swill list until it
     * is half full. Returns how many went.
     */
    static int halve(BotContext ctx, Areas.Area a, boolean dry) {
	SwillList sl = SwillList.get();
	Predicate<WItem> listed = w -> sl.listed(BotContext.itemname(w));
	int sent = 0;
	Area tiles = ctx.arrive(a);
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS)))) {
	    for(int round = 0; round < 20; round++) {
		ctx.check();
		tiles = ctx.arrive(a);
		if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
		    break;
		Inventory inv = ctx.opencontainer(c, 5000);
		if(inv == null)
		    break;
		StoreBot.waitloaded(ctx, inv);
		int squares = inv.isz.x * inv.isz.y, items = ctx.items(inv).size();
		int over = items - squares / 2;
		if(round == 0)
		    ctx.log("Swill: quality chest at %s in %s holds %d item(s) in %d squares%s", c.rc, a.name, items, squares,
			    (over > 0) ? (": " + over + " lowest to swill") : "");
		if((over <= 0) || dry) {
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
		    int before = ctx.items(ctx.maininv()).size();
		    ctx.transfer(w);
		    if(ctx.waitfor(() -> ctx.items(ctx.maininv()).size() > before, 2000))
			moved++;
		}
		ctx.sleep(300);
		ctx.closewindow(inv);
		ctx.sleep(300);
		if(moved == 0) {
		    if(cand.isEmpty())
			ctx.log("Swill: nothing in the quality chest at %s is on the Swill list", c.rc);
		    break;
		}
		Predicate<WItem> these = w -> names.contains(BotContext.itemname(w));
		sent += moved;
		send(ctx, these);
	    }
	}
	return(sent);
    }
}
