package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * branches count=N wood=any|NAME
 * Takes wooden blocks from storage, splits each into branches in the inventory and stores the
 * branches in the Fuel areas set to branches, then where branches go. Each trip takes only as
 * many blocks as its branches have room for.
 */
public class BranchBot extends Bot {
    private static final String TITLE = "Branches";
    private static final Coord BLOCK = Coord.of(2, 1);

    public static boolean isbranch(String nm) {
	return((nm != null) && nm.equals(GameFacts.s("item.branch")));
    }

    public static boolean isblock(String nm, String wood) {
	return(LogWork.BLOCKS.is(nm) && (wood.isEmpty() || Trees.iskind(LogWork.BLOCKS.wood(nm), wood)));
    }

    /*
     * Blocks to take on a trip: free squares in the inventory (a block's branches take per
     * squares, one kept free), blocks of 2x1 that fit, branches still wanted, and the room left
     * in the branch storage. One block at least while a branch is wanted and all have room.
     */
    public static int load(int free, int fit, int wanted, long room, int per) {
	if((wanted <= 0) || (per <= 0))
	    return(0);
	long n = Math.min(Math.min((free - 1) / per, fit), (wanted + per - 1) / per);
	return((int)Math.max(0, Math.min(n, room / per)));
    }

    /* An area's entries that hold blocks of the wood: any wood by a group or any block, one wood only where it is named. */
    private static String entry(List<String> entries, String wood) {
	for(String e : entries) {
	    String p = Areas.itempat(e);
	    if(!LogWork.BLOCKS.is(p))
		continue;
	    if(wood.isEmpty() || (!Areas.isgroup(e) && Trees.iskind(LogWork.BLOCKS.wood(p), wood)))
		return(p);
	}
	return(null);
    }

    /* Areas blocks are taken from, with the entry found: listed under Take first, then under Put, nearest first. */
    private static LinkedHashMap<Areas.Area, String> sources(BotContext ctx, String wood) {
	LinkedHashMap<Areas.Area, String> ret = new LinkedHashMap<>();
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	final Locator.Loc h = here;
	for(int pass = 0; pass < 2; pass++) {
	    List<Areas.Area> l = new ArrayList<>();
	    Map<Areas.Area, String> found = new HashMap<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Areas.EXCESS, null) || a.has(Areas.QSEEDS, null) || ret.containsKey(a))
		    continue;
		String e = entry((pass == 0) ? a.take : a.put, wood);
		if(e == null)
		    continue;
		l.add(a);
		found.put(a, e);
	    }
	    if(h != null)
		l.sort(Comparator.comparingDouble(a -> ctx.lc.dist(h, a.center())));
	    for(Areas.Area a : l)
		ret.put(a, found.get(a));
	}
	return(ret);
    }

    private static int branches(BotContext ctx) {
	return(Inv.units(ctx, w -> isbranch(BotContext.itemname(w))));
    }

    private static int blocks(BotContext ctx, String wood) {
	return(Inv.units(ctx, w -> isblock(BotContext.itemname(w), wood)));
    }

    /* Out of blocks, or the reason the last trip took none. */
    private String short_ = null;
    /* An order to fill the storage: branches the last deposit had no room for, -1 while there was room. */
    private int leftover = -1;

    /* Takes up to n blocks; returns how many are carried after. */
    private int fetch(BotContext ctx, String wood, int n) {
	Predicate<WItem> want = w -> isblock(BotContext.itemname(w), wood);
	String any = GameFacts.s("build.any.wblock");
	IntSupplier need = () -> n - Inv.units(ctx, want);
	Map<Areas.Area, String> src = sources(ctx, wood);
	if(src.isEmpty()) {
	    short_ = "no area lists " + (wood.isEmpty() ? "" : (wood + " ")) + "blocks under Take or Put";
	    return(Inv.units(ctx, want));
	}
	boolean reached = false;
	for(Map.Entry<Areas.Area, String> s : src.entrySet()) {
	    if((need.getAsInt() <= 0) || (ctx.freeslots(ctx.maininv()) == 0))
		break;
	    ctx.check();
	    haven.Area tiles;
	    try {
		tiles = ctx.arrive(s.getKey());
	    } catch(RuntimeException ex) {
		if(ex instanceof BotContext.Stopped)
		    throw(ex);
		ctx.log("%s: can't reach %s: %s", TITLE, s.getKey().name, ex.getMessage());
		continue;
	    }
	    reached = true;
	    Taking.fromcontainers(ctx, tiles, want, need, 0);
	    if(need.getAsInt() > 0) {
		/* A pile's window shows the material, not the wood: any wood takes it, one wood trusts the area's entry. */
		Predicate<String> wantname = nm -> isblock(nm, wood) || (wood.isEmpty() && any.equals(BuildGroups.any(nm)));
		Taking.frompiles(ctx, tiles, wantname, need, Areas.isgroup(s.getValue()) ? null : s.getValue());
	    }
	    if(Taking.noroom())
		break;
	}
	int got = Inv.units(ctx, want);
	if(got == 0)
	    short_ = Taking.noroom() ? "no room in the inventory for a block" : !reached ? "couldn't get to the block storage" :
		("no more " + (wood.isEmpty() ? "" : (wood + " ")) + "blocks in storage");
	return(got);
    }

    /*
     * Splits carried blocks one by one while their branches have room. Returns the blocks split;
     * -1 when a block's menu had no Split, or nothing came of it, three times in a row.
     */
    private int split(BotContext ctx, String wood, int per) {
	String opt = GameFacts.s("menu.split");
	int done = 0, fails = 0;
	Set<GItem> tried = Collections.newSetFromMap(new IdentityHashMap<>());
	while(true) {
	    ctx.check();
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(isblock(BotContext.itemname(o), wood) && !tried.contains(BotContext.single(o))) {
		    w = o;
		    break;
		}
	    }
	    if(w == null)
		break;
	    /* A block frees its own two squares. */
	    if(ctx.freeslots(ctx.maininv()) < per - 2)
		break;
	    GItem one = BotContext.single(w);
	    int b0 = branches(ctx);
	    ctx.note("Splitting a %s", Inv.shortname(BotContext.itemname(w)));
	    boolean ok;
	    try(Timing.Span t = Timing.begin("splitting blocks")) {
		ok = ctx.itemmenu(one, opt) && ctx.waitfor(() -> branches(ctx) > b0, 15000);
		if(ok)
		    Taking.settle(ctx, BranchBot::isbranch);
	    }
	    if(!ok) {
		ctx.closemenu();
		tried.add(one);
		if(++fails >= 3)
		    return(-1);
		ctx.log("%s: no \"%s\" on the %s, or no branches came; trying another", TITLE, opt, Inv.shortname(BotContext.itemname(w)));
		continue;
	    }
	    fails = 0;
	    done++;
	}
	return(done);
    }

    /* Stores every carried item is takes, like deposit. Returns how many units stay carried. */
    private int deposit(BotContext ctx, Predicate<String> is) throws Exception {
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(is.test(nm))
		names.add(nm);
	}
	if(names.isEmpty())
	    return(0);
	Stockpiles.outofroom = false;
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
	return(Inv.units(ctx, w -> is.test(BotContext.itemname(w))));
    }

    /* Fuel areas set to branches, nearest first. */
    private static List<Areas.Area> fuelareas(BotContext ctx) {
	List<Areas.Area> c = new ArrayList<>(), ret = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    Pottery.Fuel f = Pottery.fuelof(a);
	    if((f != null) && f.is(GameFacts.s("item.branch")))
		c.add(a);
	}
	while(!c.isEmpty()) {
	    Areas.Area n = ctx.areas.nearest(ctx.lc, c);
	    if(n == null)
		n = c.get(0);
	    ret.add(n);
	    c.remove(n);
	}
	return(ret);
    }

    /* Branches go to the Fuel areas set to branches first, as stockpiles; what they have no ground for is stored like deposit. */
    private void store(BotContext ctx) throws Exception {
	if(branches(ctx) == 0)
	    return;
	ctx.note("Storing the branches");
	Predicate<WItem> isw = w -> isbranch(BotContext.itemname(w));
	List<Areas.Area> fuel = fuelareas(ctx);
	for(Areas.Area a : fuel) {
	    ctx.check();
	    int n0 = branches(ctx);
	    if(n0 == 0)
		return;
	    haven.Area tiles;
	    try {
		tiles = ctx.arrive(a);
	    } catch(RuntimeException ex) {
		if(ex instanceof BotContext.Stopped)
		    throw(ex);
		ctx.log("%s: can't reach %s: %s", TITLE, a.name, ex.getMessage());
		continue;
	    }
	    new Stockpiles(ctx, tiles, false).open(a).store(isw);
	    int n1 = branches(ctx);
	    ctx.log("%s: %d into %s%s", TITLE, n0 - n1, a.name, (n1 > 0) ? " (no room for the rest)" : "");
	}
	if(branches(ctx) == 0)
	    return;
	int left = deposit(ctx, BranchBot::isbranch);
	if(left == 0)
	    return;
	if(PileRoom.leftover(ctx, TITLE, left)) {
	    leftover = left;
	    return;
	}
	String br = GameFacts.s("item.branch");
	Set<String> listed = new TreeSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.puts(br))
		listed.add(a.name + (Areas.STOCKPILE.equals(a.putmode(br)) ? "" : " (containers only)"));
	}
	/* Only Fuel areas take branches and they are full: the run ends there. */
	if(listed.isEmpty() && !fuel.isEmpty()) {
	    ctx.log("%s: the Fuel area(s) are full; %d stay in the inventory", TITLE, left);
	    leftover = left;
	    return;
	}
	if(listed.isEmpty())
	    throw(new IllegalStateException(left + " branch(es) couldn't be stored: no Fuel area is set to branches and no area has branches in its Put list"));
	throw(new IllegalStateException(left + " branch(es) couldn't be stored in " + String.join(", ", listed) +
					": the line above says why (to use stockpiles, click the box badge on the branch in that area's Put list)"));
    }

    private int room(BotContext ctx) {
	return(PileRoom.room(ctx, TITLE, Collections.singletonList(GameFacts.s("item.branch")), GameFacts.s("obj.branchpile"),
			     ctx.freeslots(ctx.maininv())));
    }

    private static String of(int want) {return(AutoRun.fill ? "" : (" of " + want));}

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	int want;
	try {
	    want = Integer.parseInt(arg(args, "count", "0").trim());
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("count= must be a number of branches"));
	}
	if(want <= 0)
	    throw(new IllegalArgumentException("count= must be 1 or more"));
	if(AutoRun.fill)
	    want = Integer.MAX_VALUE / 2;
	String wood = LogWork.woodname(arg(args, "wood", "any"));
	int per = (int)GameFacts.i("branch.perblock");
	/* Order runs: enough milk in the Drinking hubs first, or the order waits. */
	String mc = Milk.ordercheck(ctx);
	if(mc != null) {
	    AutoRun.setmade(0);
	    throw(new IllegalStateException(mc));
	}
	ctx.log("%s: making %s from %s blocks", TITLE, AutoRun.fill ? "them until the storage is full" : Integer.toString(want), wood.isEmpty() ? "any" : wood);

	boolean order = !AutoRun.order.isEmpty();
	int made = 0, used = 0;
	String why = null;
	boolean windowend = false, filled = false;
	long cyclestart = System.currentTimeMillis(), cycle = 5 * 60000L;
	while((made < want) && (leftover < 0)) {
	    ctx.check();
	    /* A refill on the way found the milk under the orders' setpoint. */
	    if(order && Milk.low) {
		why = "milk is low (under " + Milk.min + " l) after a refill";
		break;
	    }
	    if((AutoRun.until > 0) && (AutoRun.until - System.currentTimeMillis() < cycle + 60000L)) {
		windowend = true;
		break;
	    }
	    /* Branches carried from before the trip are stored first. */
	    store(ctx);
	    if(leftover >= 0)
		break;
	    /* Order runs: never make more than the storage takes (one less, for lag). */
	    long sleft = order ? ((long)room(ctx) - 1) : Long.MAX_VALUE;
	    int have = blocks(ctx, wood);
	    int n = load(ctx.freeslots(ctx.maininv()) + 2 * have, ctx.fitcount(ctx.maininv(), BLOCK) + have, want - made, sleft, per);
	    if(n <= 0) {
		if(sleft < per) {
		    filled = PileRoom.filled();
		    why = "the branch storage is full" + (AutoRun.fill ? "" : " (its most stockpiles or limit)");
		} else {
		    why = "no room in the inventory for a block and its branches";
		}
		break;
	    }
	    if(have < n) {
		ctx.note("Fetching %d block(s)", n - have);
		have = fetch(ctx, wood, n);
	    }
	    if(have <= 0) {
		why = short_;
		break;
	    }
	    int b0 = branches(ctx);
	    int done = split(ctx, wood, per);
	    int got = branches(ctx) - b0;
	    if(done > 0) {
		used += done;
		AutoRun.use("blocks", done);
	    }
	    made += Math.max(0, got);
	    if(done < 0) {
		why = "the blocks gave no \"" + GameFacts.s("menu.split") + "\" option, or no branches, 3 times";
		break;
	    }
	    if(done == 0) {
		why = "no room in the inventory to split a block";
		break;
	    }
	    ctx.log("%s: %d from %d block(s) (%d%s)", TITLE, got, done, made, of(want));
	    store(ctx);
	    if(leftover >= 0)
		break;
	    AutoRun.setmade(made);
	    cycle = Math.max(60000L, System.currentTimeMillis() - cyclestart);
	    cyclestart = System.currentTimeMillis();
	}
	if(leftover < 0)
	    store(ctx);
	if(leftover >= 0) {
	    filled = true;
	    why = "the Fuel areas and the branch storage are full" + ((leftover > 0) ? ("; " + leftover + " stay in the inventory") : "");
	    made = Math.max(0, made - leftover);
	}
	/* Blocks not split go back where blocks go; with no room they stay carried. */
	int back = blocks(ctx, wood);
	if(back > 0) {
	    ctx.note("Putting %d block(s) back", back);
	    int kept = deposit(ctx, nm -> isblock(nm, wood));
	    if(kept > 0)
		ctx.log("%s: %d block(s) not split found no room in storage and stay in the inventory", TITLE, kept);
	}
	AutoRun.setmade(made);
	if(windowend)
	    ctx.log("%s: stopping for the end of the order window (a trip and storing take about %d min)", TITLE, cycle / 60000);
	String tail = (why != null) ? ("; stopped: " + why) : windowend ? "; stopped for the end of the order window" : "";
	ctx.log("%s: made and stored %d%s from %d block(s)%s", TITLE, made, of(want), used, tail);
	Notify.post("branches", String.format("🌿 **%s: %d%s made and stored**", TITLE, made, of(want)),
		    used + " block(s) split",
		    filled ? ("Done: " + why) : (why != null) ? ("⚠ Stopped: " + why) : windowend ? "Stopped for the end of the order window" : "");
	if((made < want) && (why != null) && !filled)
	    throw(new IllegalStateException(TITLE + ": made " + made + of(want) + ": " + why));
    }
}
