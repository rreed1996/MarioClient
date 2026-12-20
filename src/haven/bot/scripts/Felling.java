package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * Taking what a tree or bush gives, felling it, removing its stump, picking up its blocks and
 * carrying logs to a Logs area. Shared by tree farming and clearing.
 */
public class Felling {
    /* What a gathering pass gave: units by item name. */
    public static class Gathered {
	public final Map<String, Integer> got = new TreeMap<>();
	public int seeds = 0;
	public boolean full = false;
	/* Seed options only, and none was offered: nothing was taken. */
	public boolean noseed = false;
	/* The options that gave seeds. */
	public final Set<String> seedopts = new TreeSet<>();
	public int units() {
	    int n = 0;
	    for(int v : got.values())
		n += v;
	    return(n);
	}
    }

    /* The options a menu offers, null if none opened. */
    private static List<String> options(BotContext ctx, Gob g) {
	if(ctx.holding())
	    ctx.putback();
	ctx.closemenu();
	ctx.rclick(g);
	if(!ctx.waitfor(() -> {FlowerMenu m = ctx.flowermenu(); return((m != null) && (m.opts != null));}, 6000))
	    return(null);
	List<String> ret = new ArrayList<>();
	FlowerMenu m = ctx.flowermenu();
	synchronized(ctx.ui) {
	    for(FlowerMenu.Petal p : m.opts)
		ret.add(p.name);
	}
	return(ret);
    }

    private static void closemenu(BotContext ctx) {
	FlowerMenu m = ctx.flowermenu();
	if(m != null) {
	    synchronized(ctx.ui) {m.wdgmsg("cl", -1);}
	    ctx.waitfor(() -> ctx.flowermenu() == null, 1500);
	}
    }

    /* Waits for the hourglass to show and go (an action that gives items one by one). */
    private static void waitwork(BotContext ctx, long max) {
	ctx.waitfor(ctx::busy, 2500);
	ctx.waitfor(() -> !ctx.busy(), max);
	ctx.sleep(400);
    }

    /*
     * Takes every option tree g offers but Chop, until only Chop is left. An option that gives
     * nothing is not taken again. Stops when the inventory is full (full is set). plants: the items
     * that count as seeds.
     */
    public static Gathered gather(BotContext ctx, Gob g, Set<String> plants) {
	return(gather(ctx, g, plants, () -> ctx.freeslots(ctx.maininv()) == 0));
    }

    /* The same, stopping (full set) once low says the inventory has too little room left. */
    public static Gathered gather(BotContext ctx, Gob g, Set<String> plants, BooleanSupplier low) {
	return(gather(ctx, g, plants, low, null));
    }

    /*
     * The same, but while no seed has come in only the options in seedfirst are taken. None offered:
     * nothing is taken and noseed is set. Null: every option.
     */
    public static Gathered gather(BotContext ctx, Gob g, Set<String> plants, BooleanSupplier low, Set<String> seedfirst) {
	Gathered ret = new Gathered();
	String chop = GameFacts.s("menu.chop");
	Set<String> skip = new HashSet<>();
	for(int round = 0; round < 20; round++) {
	    ctx.check();
	    if(ctx.ui.sess.glob.oc.getgob(g.id) == null)
		break;
	    if(low.getAsBoolean()) {
		ret.full = true;
		break;
	    }
	    List<String> opts = options(ctx, g);
	    if(opts == null)
		break;
	    boolean seedonly = (seedfirst != null) && (ret.seeds == 0);
	    String take = null;
	    for(String o : opts) {
		if(!o.equals(chop) && !skip.contains(o) && (!seedonly || seedfirst.contains(o))) {
		    take = o;
		    break;
		}
	    }
	    if(take == null) {
		closemenu(ctx);
		if(seedonly)
		    ret.noseed = true;
		break;
	    }
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    ctx.choose(take, 3000);
	    waitwork(ctx, 60000);
	    Map<String, Integer> after = Inv.unitsbyname(ctx);
	    int gained = 0;
	    for(Map.Entry<String, Integer> e : after.entrySet()) {
		int d = e.getValue() - before.getOrDefault(e.getKey(), 0);
		if(d <= 0)
		    continue;
		gained += d;
		ret.got.merge(e.getKey(), d, Integer::sum);
		if(Trees.isseed(e.getKey(), plants)) {
		    ret.seeds += d;
		    ret.seedopts.add(take);
		}
	    }
	    if(gained == 0)
		skip.add(take);
	    ctx.note("%s: %s gave %d", Inv.shortname(BotContext.resname(g)), take, gained);
	}
	return(ret);
    }

    public static boolean ispickaxe(String res) {
	return(Inv.shortname(res).toLowerCase().contains(GameFacts.s("item.pickaxe")));
    }

    /* Is the tool named res an axe (not a pickaxe)? */
    public static boolean isaxe(String res) {
	String sh = Inv.shortname(res).toLowerCase();
	return(sh.contains(GameFacts.s("item.axe")) && !sh.contains("pickaxe"));
    }

    public static boolean isshovel(String res) {
	return(Inv.shortname(res).toLowerCase().contains(GameFacts.s("item.shovel")));
    }

    /*
     * Waits until the character has stayed idle for 1.5 s or object id is gone. The walk up and the
     * action's hourglass can leave a short gap. Drinking is left to Needs, in place.
     */
    public static void idle(BotContext ctx, long id) {
	idle(ctx, id, null);
    }

    /* The same, running tick (if given) every round, e.g. to drop what comes in. */
    public static void idle(BotContext ctx, long id, Runnable tick) {
	/* Drinking doesn't stop this work: no step aside first. */
	try(Needs.Held h = (tick == null) ? Needs.inplace() : Needs.inplace(tick)) {
	    idle0(ctx, id, tick);
	}
    }

    private static void idle0(BotContext ctx, long id, Runnable tick) {
	long end = System.currentTimeMillis() + 5 * 60000, quiet = 0;
	while((System.currentTimeMillis() < end) && (ctx.ui.sess.glob.oc.getgob(id) != null)) {
	    /* Drinking at its stamina level during long work, not only between steps (Needs). */
	    ctx.check();
	    if(tick != null)
		tick.run();
	    long now = System.currentTimeMillis();
	    if(ctx.busy())
		quiet = 0;
	    else if(quiet == 0)
		quiet = now;
	    else if(now - quiet >= 1500)
		return;
	    ctx.sleep(100);
	}
    }

    /*
     * Where to stand to fell tree g from the side step points to: touching its trunk, in line with its
     * middle, so Chop starts without the game walking the character round to another side.
     */
    public static Coord2d fellspot(Gob g, Coord step) {
	Coord2d d = TreeFall.unit(step);
	return(g.rc.add(d.mul(TreeFall.extent(g, d) + GobBox.PLAYERHALF + 1.0)));
    }

    public enum Fell {FELLED, BLOCKED, FAILED}

    /*
     * Fells tree g from the first side in sides (steps from the trunk to the chopping side) whose landing
     * strip is clear (TreeFall, what ignore accepts left out) and whose spot can be reached. Never chops
     * from anywhere else. why gets what blocked each side. After the fall, how far the logs went is learned
     * and where they lie is remembered (TreeFall).
     */
    public static Fell fellsafe(BotContext ctx, Gob g, List<Coord> sides, Predicate<Gob> ignore, List<String> why) {
	String res = BotContext.resname(g);
	Coord2d trunk = g.rc;
	for(Coord step : sides) {
	    ctx.check();
	    Coord fall = step.inv();
	    List<Gob> bl = TreeFall.blockers(ctx, g, fall, ignore);
	    if(!bl.isEmpty()) {
		why.add(String.format("%s side: %s in the way", sidename(fall), Inv.shortname(BotContext.resname(bl.get(0)))));
		continue;
	    }
	    Coord2d from = fellspot(g, step);
	    if(!ctx.walk(from, 1.5)) {
		why.add(String.format("%s side: couldn't stand at the trunk", sidename(fall)));
		continue;
	    }
	    double r = TreeFall.size(g, fall)[0] + MCache.tilesz.x;
	    Set<Long> lying = new HashSet<>();
	    for(Gob l : ctx.gobs(o -> Trees.islog(BotContext.resname(o)) && (o.rc.dist(trunk) <= r)))
		lying.add(l.id);
	    if(!chop(ctx, g, from, true))
		return(Fell.FAILED);
	    /* The logs land a moment after the tree goes: until their count holds for 0.6 s, 3 s at most. */
	    List<Gob> fresh = Collections.emptyList();
	    long end = System.currentTimeMillis() + 3000, still = System.currentTimeMillis();
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(200);
		List<Gob> now = ctx.gobs(o -> Trees.islog(BotContext.resname(o)) && (o.rc.dist(trunk) <= r) && !lying.contains(o.id));
		if(now.size() != fresh.size()) {
		    fresh = now;
		    still = System.currentTimeMillis();
		} else if(!fresh.isEmpty() && (System.currentTimeMillis() - still >= 600)) {
		    break;
		}
	    }
	    if(!TreeFall.learn(res, trunk, fall, fresh))
		ctx.log("Felling: the %s's logs didn't fall %s", Inv.shortname(res), sidename(fall));
	    TreeFall.remember(fresh);
	    return(Fell.FELLED);
	}
	return(Fell.BLOCKED);
    }

    /* The compass name of a step: north, east, south, west. */
    public static String sidename(Coord step) {
	if(step.y < 0)
	    return("north");
	if(step.x > 0)
	    return("east");
	if(step.y > 0)
	    return("south");
	return("west");
    }

    /* The four sides, first the one given, then the rest clockwise. */
    public static List<Coord> sides(Coord first) {
	Coord[] all = {Coord.of(0, -1), Coord.of(1, 0), Coord.of(0, 1), Coord.of(-1, 0)};
	List<Coord> ret = new ArrayList<>();
	int i = Arrays.asList(all).indexOf(first);
	for(int k = 0; k < 4; k++)
	    ret.add(all[(Math.max(i, 0) + k) % 4]);
	return(ret);
    }

    /*
     * Fells tree g, standing at from (null: wherever the game puts the character). The axe is put on
     * first, never left to the game's own swap (owner). Low stamina stops it; it is started again after drinking.
     * True once the tree is gone.
     */
    public static boolean chop(BotContext ctx, Gob g, Coord2d from) {
	return(chop(ctx, g, from, false));
    }

    /*
     * Is me as good as from for the fall: on the same line from the trunk within 10 degrees, and no more
     * than 4 units nearer or farther. Saves a walk of a step or two that the pathfinder often refuses.
     */
    private static boolean inline(Coord2d trunk, Coord2d from, Coord2d me) {
	Coord2d a = from.sub(trunk), b = me.sub(trunk);
	if((a.abs() == 0) || (b.abs() == 0) || (Math.abs(a.abs() - b.abs()) > 4.0))
	    return(false);
	double cos = ((a.x * b.x) + (a.y * b.y)) / (a.abs() * b.abs());
	return(cos >= Math.cos(Math.toRadians(10)));
    }

    /* strict: when the spot from can't be reached, no chop at all (the fall side would not hold). */
    public static boolean chop(BotContext ctx, Gob g, Coord2d from, boolean strict) {
	long id = g.id;
	String chop = GameFacts.s("menu.chop");
	long end = System.currentTimeMillis() + 10 * 60000;
	int tries = 0;
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    Gob t = ctx.ui.sess.glob.oc.getgob(id);
	    if(t == null)
		return(true);
	    if(tries++ >= 8)
		return(false);
	    String err = Tools.put(ctx, Felling::isaxe, "axe");
	    if(err != null) {
		ctx.log("Chop: %s", err);
		return(false);
	    }
	    /* Back on the felling side each time: drinking steps the character aside. */
	    if(from != null) {
		Coord2d me = ctx.mypos();
		if((me == null) || ((me.dist(from) > 2.0) && !inline(t.rc, from, me))) {
		    if(!ctx.walk(from, 1.5)) {
			if(strict) {
			    ctx.note("Couldn't stand at %s to chop; not chopping from elsewhere", from);
			    return(false);
			}
			ctx.note("Couldn't stand at %s to chop; chopping from where I am", from);
		    }
		}
	    }
	    if(!ctx.interact(t, chop))
		return(false);
	    if(!ctx.workstarted(30000)) {
		ctx.log("Chop: can't get to the %s at %s", Inv.shortname(BotContext.resname(t)), BotContext.tileof(t.rc));
		return(false);
	    }
	    idle(ctx, id);
	    if(ctx.ui.sess.glob.oc.getgob(id) == null)
		return(true);
	}
	return(ctx.ui.sess.glob.oc.getgob(id) == null);
    }

    /* Removes stump s with a shovel (put on first). Its blocks drop on the ground. True once it is gone. */
    public static boolean destroy(BotContext ctx, Gob s) {
	return(destroyobj(ctx, s, Felling::isshovel, "shovel"));
    }

    /* The Destroy action on object s with the tool istool takes put on first. True once it is gone. */
    public static boolean destroyobj(BotContext ctx, Gob s, Predicate<String> istool, String title) {
	long id = s.id;
	for(int i = 0; i < 4; i++) {
	    ctx.check();
	    String err = Tools.put(ctx, istool, title);
	    if(err != null) {
		ctx.log("Destroy: %s", err);
		return(false);
	    }
	    Gob t = ctx.ui.sess.glob.oc.getgob(id);
	    if(t == null)
		return(true);
	    if(!ctx.approach(t, 1.5 * MCache.tilesz.x))
		return(false);
	    ctx.act(GameFacts.s("act.destroy"));
	    ctx.sleep(300);
	    ctx.clickgob(t, 1, 0);
	    if(!ctx.workstarted(30000)) {
		ctx.log("Destroy: can't get to the %s at %s", Inv.shortname(BotContext.resname(t)), BotContext.tileof(t.rc));
		break;
	    }
	    idle(ctx, id);
	    if(ctx.ui.sess.glob.oc.getgob(id) == null) {
		ctx.rclickmap(ctx.mypos());
		return(true);
	    }
	}
	ctx.rclickmap(ctx.mypos());
	return(ctx.ui.sess.glob.oc.getgob(id) == null);
    }

    /* The wood of a block on the ground or carried ("wblock-planetree" -> "planetree"), or null. */
    public static String blockwood(String res) {
	if(res == null)
	    return(null);
	String sh = Inv.shortname(res), b = GameFacts.s("item.block");
	return(sh.startsWith(b) ? sh.substring(b.length()) : null);
    }

    /*
     * Picks up the blocks lying in tiles whose wood ok takes (Shift+right-click takes the ones
     * near of that kind). Stops when the inventory is full. Returns how many were picked up.
     */
    public static int pickblocks(BotContext ctx, haven.Area tiles, Predicate<String> ok) {
	return(pickground(ctx, tiles, r -> (blockwood(r) != null) && ok.test(blockwood(r)), Coord.of(2, 1)));
    }

    /*
     * Picks up the items lying in tiles whose ground name ok takes, with Shift+right-click (it takes
     * the ones near of that kind). Stops when no item of size sz fits. Returns how many came in.
     */
    public static int pickground(BotContext ctx, haven.Area tiles, Predicate<String> ok, Coord sz) {
	try(Timing.Span t = Timing.begin("picking up")) {
	    return(pickground0(ctx, tiles, ok, sz));
	}
    }

    private static int pickground0(BotContext ctx, haven.Area tiles, Predicate<String> ok, Coord sz) {
	String ground = GameFacts.s("dir.grounditems");
	int got = 0;
	Set<Long> tried = new HashSet<>();
	while(true) {
	    ctx.check();
	    List<Gob> bs = ctx.gobs(BotContext.inarea(tiles).and(g -> {
		    String r = BotContext.resname(g);
		    return((r != null) && r.startsWith(ground) && ok.test(r) && !tried.contains(g.id));
		}));
	    Gob b = ctx.nearest(bs);
	    if(b == null)
		break;
	    if(ctx.fitcount(ctx.maininv(), sz) == 0)
		break;
	    tried.add(b.id);
	    int before = Inv.units(ctx, w -> true);
	    if(!ctx.approach(b, 1.0 * MCache.tilesz.x))
		continue;
	    ctx.clickgob(b, 3, UI.MOD_SHIFT);
	    ctx.waitfor(() -> Inv.units(ctx, w -> true) > before, 3000);
	    Taking.settle(ctx, n -> true);
	    got += Math.max(0, Inv.units(ctx, w -> true) - before);
	    /* A copy that didn't fit lands on the cursor: the inventory is full. */
	    if(ctx.holding())
		break;
	}
	return(got);
    }

    /* Logs */

    /* The Logs areas that take wood (one kind first, then those set to any wood), nearest first within each. */
    public static List<Areas.Area> logareas(BotContext ctx, String wood) {
	List<Areas.Area> mine = new ArrayList<>(), any = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    String w = Trees.wood(a, Trees.LOGS);
	    if(w == null)
		continue;
	    if(w.isEmpty())
		any.add(a);
	    else if(Trees.iskind(wood, w))
		mine.add(a);
	}
	bynearest(ctx, mine);
	bynearest(ctx, any);
	mine.addAll(any);
	return(mine);
    }

    private static void bynearest(BotContext ctx, List<Areas.Area> zs) {
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    return;
	}
	if(here == null)
	    return;
	Locator.Loc h = here;
	zs.sort(Comparator.comparingDouble(a -> ctx.lc.dist(h, a.center())));
    }

    /* Everything solid in a tile rectangle, as world polygons (logs by their measured footprint). */
    private static List<Coord2d[]> solid(BotContext ctx, haven.Area tiles, Gob except) {
	List<Coord2d[]> ret = new ArrayList<>();
	haven.Area near = haven.Area.corn(tiles.ul.sub(2, 2), tiles.br.add(2, 2));
	Gob pl = ctx.player();
	for(Gob g : ctx.gobs(BotContext.inarea(near))) {
	    if((g == except) || (g == pl) || BotContext.carried(g))
		continue;
	    ret.addAll(ClearPath.hitboxes(g));
	}
	return(ret);
    }

    /* Log kinds already said to take the stand-in size this session. */
    private static final Set<String> standin = new HashSet<>();

    /* Is it the old Mirkwood trunk, never sawn nor given the stand-in size? */
    public static boolean mirk(String logres) {
	return(Trees.mirk(logres));
    }

    /*
     * The log's footprint: its own measurement, else that of log.standin (logs share one size), said
     * once in the log. A Mirkwood log only ever has its own. null when there is none.
     */
    public static double[] footprint(BotContext ctx, String logres) {
	double[] own = Footprints.get(logres);
	if((own != null) || mirk(logres))
	    return(own);
	String si = GameFacts.s("log.standin");
	double[] fp = Footprints.get(si);
	if((fp != null) && (ctx != null) && standin.add(logres))
	    ctx.log("%s: using the measured size of the %s (map one with the footprint job to give it its own)", Inv.shortname(logres), Inv.shortname(si));
	return(fp);
    }

    /*
     * One pass of "Chop into blocks" on log g, the axe worn first. The blocks come into the
     * inventory or fall near the log. True once the log is gone.
     */
    public static boolean chopblocks(BotContext ctx, Gob g) {
	return(chopblocks(ctx, g, false));
    }

    /* With drop, each block is dropped as it comes in: dropping doesn't stop the chopping (owner). */
    public static boolean chopblocks(BotContext ctx, Gob g, boolean drop) {
	try(Timing.Span t = Timing.begin("chopping blocks")) {
	    long id = g.id;
	    String err = Tools.put(ctx, Felling::isaxe, "axe");
	    if(err != null) {
		ctx.log("Blocks: %s", err);
		return(false);
	    }
	    Gob l = ctx.ui.sess.glob.oc.getgob(id);
	    if(l == null)
		return(true);
	    if(!ctx.interact(l, GameFacts.s("menu.chopblocks")))
		return(false);
	    Set<WItem> had = Collections.newSetFromMap(new IdentityHashMap<>());
	    had.addAll(ctx.items(ctx.maininv()));
	    String blk = GameFacts.s("item.wblock");
	    Runnable tick = !drop ? null : () -> {
		for(WItem w : ctx.items(ctx.maininv())) {
		    String nm = BotContext.itemname(w);
		    /* Once each: the drop takes a moment to show. */
		    if(!had.contains(w) && (nm != null) && nm.contains(blk) && had.add(w))
			ctx.drop(w);
		}
	    };
	    if(!ctx.workstarted(30000)) {
		ctx.log("Blocks: can't get to the %s at %s", Inv.shortname(BotContext.resname(l)), BotContext.tileof(l.rc));
		return(false);
	    }
	    idle(ctx, id, tick);
	    if(tick != null) {
		ctx.sleep(1000);
		tick.run();
	    }
	    return(ctx.ui.sess.glob.oc.getgob(id) == null);
	}
    }

    private static List<LogStack.Slot> slotsof(BotContext ctx, Areas.Area z, haven.Area tiles, double[] fp, Coord2d from) {
	Coord2d ul = Coord2d.of(tiles.ul).mul(MCache.tilesz), br = Coord2d.of(tiles.br).mul(MCache.tilesz);
	Coord2d mid = ul.add(br).div(2);
	Coord2d open = OpenSide.dir(z);
	if(open == null)
	    open = LogStack.cardinal(((from == null) ? mid.add(0, 1) : from).sub(mid));
	return(LogStack.slots(fp, ul, br, open));
    }

    /*
     * How many more logs of footprint fp the first area with room takes, in the order given (its own
     * wood first, nearest first). Areas further down are only walked to while none has room.
     */
    public static int room(BotContext ctx, List<Areas.Area> zs, double[] fp, Coord2d from) {
	for(Areas.Area z : zs) {
	    haven.Area tiles = ctx.arrive(z);
	    int n = LogStack.free(slotsof(ctx, z, tiles, fp, from), solid(ctx, tiles, null));
	    ctx.log("Logs area %s: room for %d more logs", z.name, n);
	    if(n > 0)
		return(n);
	}
	return(0);
    }

    /*
     * Lifts log g and lays it in the first free spot of the first Logs area with one. from: where the
     * logs come from (sets the open side). False when no area has room or it went wrong; the log is
     * then put back down where the character stands.
     */
    public static boolean stack(BotContext ctx, Gob g, List<Areas.Area> zs, Coord2d from) {
	String res = BotContext.resname(g);
	double[] fp = footprint(ctx, res);
	if(fp == null)
	    throw(new IllegalStateException(Inv.shortname(res) + " has no measured footprint: map one with the footprint job first"));
	long id = g.id;
	Coord2d was = g.rc;
	if(!ctx.approach(g, 1.0 * MCache.tilesz.x))
	    return(false);
	ctx.act(GameFacts.s("act.carry"));
	ctx.sleep(300);
	ctx.clickgob(g, 1, 0);
	/*
	 * Lifted once the character has walked up to it (Robert, 2026-12-20): waited for while it walks and while
	 * it is in the lifting pose; given up once it stands still and isn't lifting. Standing still counts after a
	 * second without moving, so the pose has come in from the server when it stops right at the log.
	 */
	long[] last = {System.currentTimeMillis()};
	long msgat = ctx.gui.lastmsgat;
	ctx.waitfor(() -> {
		if(BotContext.carried(ctx.ui.sess.glob.oc.getgob(id)))
		    return(true);
		/* The game said no (something in the way, can't reach it): a sure sign it won't be lifted. */
		String m = ctx.gui.lastmsgtext;
		if((ctx.gui.lastmsgat != msgat) && (m != null) && !m.startsWith("[bot]")) {
		    ctx.log("Lifting the %s: the game said \"%s\"", Inv.shortname(res), m);
		    return(true);
		}
		long now = System.currentTimeMillis();
		if(ctx.moving() || BotContext.posed(ctx.player(), "pose.lift"))
		    last[0] = now;
		return(now - last[0] > 1000);
	    }, 120000);
	if(!BotContext.carried(ctx.ui.sess.glob.oc.getgob(id))) {
	    ctx.rclickmap(ctx.mypos());
	    return(false);
	}
	TreeFall.forget(was);
	for(Areas.Area z : zs) {
	    ctx.check();
	    haven.Area tiles = ctx.arrive(z);
	    List<LogStack.Slot> slots = slotsof(ctx, z, tiles, fp, from);
	    Set<Integer> tried = new HashSet<>();
	    while(true) {
		List<Coord2d[]> obst = solid(ctx, tiles, ctx.ui.sess.glob.oc.getgob(id));
		LogStack.Slot s = null;
		for(int i = 0; i < slots.size(); i++) {
		    if(!tried.contains(i) && LogStack.clear(slots.get(i).poly, obst)) {
			s = slots.get(i);
			tried.add(i);
			break;
		    }
		}
		if(s == null)
		    break;
		/* In from the area's entry tile (OpenSide), then beside the spot with nothing between
		 * (the carried log doesn't count), else its usual stand. */
		OpenSide.goentry(ctx, tiles, OpenSide.dir(z));
		if(!Reach.clearto(ctx, s.c, s.poly, 2 * MCache.tilesz.x) && !ctx.walk(s.stand, 1.5)) {
		    ctx.note("Couldn't stand beside the spot at %s; trying the next one", s.c);
		    continue;
		}
		Gob log = ctx.ui.sess.glob.oc.getgob(id);
		if(log == null)
		    return(false);
		ctx.clickgob(log, 3, 0);
		if(!ctx.waitfor(ctx::placing, 4000))
		    continue;
		ctx.placeat(s.c, s.a, 0);
		LogStack.Slot fs = s;
		if(ctx.waitfor(() -> {
			Gob l = ctx.ui.sess.glob.oc.getgob(id);
			return((l != null) && !BotContext.carried(l) && (l.rc.dist(fs.c) < 1.0));
		    }, 8000))
		    return(true);
		if(ctx.placing())
		    ctx.cancelplace();
		ctx.note("The log didn't go down at %s; trying the next spot", s.c);
	    }
	}
	/* Nowhere: down where the character stands. */
	Gob log = ctx.ui.sess.glob.oc.getgob(id);
	if((log != null) && BotContext.carried(log)) {
	    ctx.clickgob(log, 3, 0);
	    if(ctx.waitfor(ctx::placing, 4000)) {
		ctx.place(ctx.mypos(), 0);
		ctx.waitfor(() -> !BotContext.carried(ctx.ui.sess.glob.oc.getgob(id)), 5000);
	    }
	}
	return(false);
    }

    /* Drops every carried item named name where the character stands. Returns how many units went. */
    public static int dropall(BotContext ctx, String name) {
	Predicate<WItem> is = w -> name.equals(BotContext.itemname(w));
	int before = Inv.units(ctx, is);
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(is.test(w)) {
		ctx.drop(w);
		ctx.sleep(80);
	    }
	}
	ctx.waitfor(() -> Inv.units(ctx, is) == 0, 3000);
	return(before - Inv.units(ctx, is));
    }

    /*
     * Stores what a gathering gave: seeds into the Quality seeds areas that list them, the rest like
     * deposit. Returns the names left over.
     */
    public static List<String> store(BotContext ctx, Set<String> names, Set<String> plants) throws Exception {
	List<String> left = new ArrayList<>();
	Set<String> seeds = new TreeSet<>(), rest = new TreeSet<>();
	for(String n : names)
	    (Trees.isseed(n, plants) ? seeds : rest).add(n);
	for(String s : seeds) {
	    for(Areas.Area a : ctx.areas.all()) {
		if(!a.has(Areas.QSEEDS, null) || !(a.puts(s) || a.puts(Inv.shortname(s))))
		    continue;
		if(Inv.units(ctx, w -> s.equals(BotContext.itemname(w))) == 0)
		    break;
		haven.Area tiles = ctx.arrive(a);
		Storing.storein(ctx, a, tiles, w -> s.equals(BotContext.itemname(w)), Areas.KCONTAINERS, true, null);
	    }
	    if(Inv.units(ctx, w -> s.equals(BotContext.itemname(w))) > 0)
		rest.add(s);
	}
	if(!rest.isEmpty()) {
	    for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=quality only=" + String.join(",", rest)))
		ctx.mgr().runstep(st);
	}
	for(String n : names) {
	    if(Inv.units(ctx, w -> n.equals(BotContext.itemname(w))) > 0)
		left.add(n);
	}
	return(left);
    }

    /*
     * Stores the carried items named in names (store), then drops where the character stands what
     * nothing took, Overflow included. With keepseeds, seeds are kept and make it return false.
     * Notes say what was dropped or kept.
     */
    public static boolean putaway(BotContext ctx, Set<String> names, Set<String> plants, boolean keepseeds, List<String> notes) throws Exception {
	names.removeIf(n -> Inv.units(ctx, w -> n.equals(BotContext.itemname(w))) == 0);
	if(names.isEmpty())
	    return(true);
	List<String> left = store(ctx, names, plants);
	List<String> seeds = new ArrayList<>(), dropped = new ArrayList<>();
	for(String n : left) {
	    if(keepseeds && Trees.isseed(n, plants)) {
		seeds.add(Inv.shortname(n));
		continue;
	    }
	    int k = dropall(ctx, n);
	    if(k > 0)
		dropped.add(k + " " + Inv.shortname(n));
	}
	if(!dropped.isEmpty())
	    notes.add("dropped " + String.join(", ", dropped) + ": no area or Overflow had room");
	if(!seeds.isEmpty()) {
	    notes.add("couldn't store the seeds " + String.join(", ", seeds) + " (give a Quality seeds area them in its Put list)");
	    return(false);
	}
	return(true);
    }
}
