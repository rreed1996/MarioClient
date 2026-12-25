package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * Making a number of boards or blocks from the logs in a Logs area and storing them: the boards and
 * blocks jobs. Each trip makes at most what fits in the inventory, one less as a margin for lag.
 */
public class LogWork {
    /* What a job makes from a log, and how. */
    public static class Product {
	final String title, one, many, verb, ing, done, menu, item, pile, tool, notify, icon;
	final Coord size;
	final Predicate<String> istool;

	Product(String title, String one, String many, String verb, String ing, String done, String menu, String item,
		String pile, Coord size, Predicate<String> istool, String tool, String notify, String icon) {
	    this.title = title; this.one = one; this.many = many; this.verb = verb; this.ing = ing; this.done = done;
	    this.menu = menu; this.item = item; this.pile = pile; this.size = size; this.istool = istool; this.tool = tool;
	    this.notify = notify; this.icon = icon;
	}

	public boolean is(String nm) {
	    return((nm != null) && nm.contains(GameFacts.s(item)));
	}

	/* The wood after the dash: board-larch -> larch. */
	public String wood(String nm) {
	    String b = GameFacts.s(item);
	    int i = nm.indexOf(b);
	    return((i < 0) ? Inv.shortname(nm) : nm.substring(i + b.length()));
	}
    }

    public static final Product BOARDS = new Product("Boards", "board", "boards", "saw", "Sawing", "sawed", "menu.makeboards", "item.board",
						     "obj.boardpile", Sawing.BOARD, Sawing::issaw, "saw", "boards", "🪵");
    public static final Product BLOCKS = new Product("Blocks", "block", "blocks", "chop", "Chopping", "chopped", "menu.chopblocks", "item.wblock",
						     "obj.blockpile", Coord.of(2, 1), Felling::isaxe, "axe", "blocks", "🧱");

    /* boards|blocks count=N wood=any|NAME logs=AREA */
    public static void run(BotContext ctx, Map<String, String> args, Product p) throws Exception {
	new LogWork(p).go(ctx, args);
    }

    private final Product p;
    /* The log being worked (gob id), 0 for none yet. */
    private long current = 0;
    /* Other items that came in from the logs (a splinter, a woodshaving and the like). */
    private final Set<String> extras = new TreeSet<>();
    /* Logs passed over: the character couldn't get to them. */
    private final Set<Long> unreachable = new HashSet<>();
    /* Has a log given something since those were last tried again? */
    private boolean cleared = false;

    /* Logs used up this run, each counted once for the order's cost. */
    private final Set<Long> usedlogs = new HashSet<>();

    /* An order to fill the storage: how many the last deposit had no room for, -1 while there was room. */
    private int leftover = -1;

    private LogWork(Product p) {this.p = p;}

    /* " of 50", or nothing for an order to fill the storage. */
    private static String of(int want) {return(AutoRun.fill ? "" : (" of " + want));}

    private void go(BotContext ctx, Map<String, String> args) throws Exception {
	int want;
	try {
	    want = Integer.parseInt(Bot.arg(args, "count", "0").trim());
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("count= must be a number of " + p.many));
	}
	if(want <= 0)
	    throw(new IllegalArgumentException("count= must be 1 or more"));
	if(AutoRun.fill)
	    want = Integer.MAX_VALUE / 2;
	boolean filled = false;
	String wood = woodname(Bot.arg(args, "wood", "any"));
	Areas.Area la = logsarea(ctx, Bot.arg(args, "logs", ""));
	String err = Tools.put(ctx, p.istool, p.tool);
	if(err != null)
	    throw(new IllegalStateException("Can't " + p.verb + " " + p.many + ": " + err));
	/* Order runs: enough milk in the Drinking hubs first, or the order waits. */
	String mc = Milk.ordercheck(ctx);
	if(mc != null) {
	    AutoRun.setmade(0);
	    throw(new IllegalStateException(mc));
	}
	ctx.log("%s: %s %s from %s logs in %s", p.title, p.ing.toLowerCase(), AutoRun.fill ? "until the storage is full" : Integer.toString(want), wood.isEmpty() ? "any" : wood, la.name);

	Map<String, Integer> bywood = new TreeMap<>();
	double qlo = Double.MAX_VALUE, qhi = -Double.MAX_VALUE;
	int made = 0;
	int fails = 0;
	String why = null;
	boolean windowend = false;
	/* How long filling the inventory and storing took last time, to stop before an order window ends. */
	long cyclestart = System.currentTimeMillis(), cycle = 5 * 60000L;
	/* Order runs plan by the room left in the storage, read at the start and after each storing. */
	boolean order = !AutoRun.order.isEmpty();
	long sroom = Long.MIN_VALUE;
	/* The logs left in the Logs area as last seen there, for the end-of-run line. */
	String logsleft = null;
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
	    /* Order runs: never make more than the storage takes (one less, for lag). */
	    if(order && (sroom == Long.MIN_VALUE))
		sroom = room(ctx, wood);
	    long sleft = order ? (sroom - 1 - carried(ctx)) : Long.MAX_VALUE;
	    int room = ctx.fitcount(ctx.maininv(), p.size) - 1;
	    if((room <= 0) || ((sleft <= 0) && (carried(ctx) > 0))) {
		storeall(ctx);
		if(leftover >= 0)
		    break;
		AutoRun.setmade(made);
		cycle = Math.max(60000L, System.currentTimeMillis() - cyclestart);
		cyclestart = System.currentTimeMillis();
		if(order) {
		    sroom = room(ctx, wood);
		    sleft = sroom - 1 - carried(ctx);
		}
		room = ctx.fitcount(ctx.maininv(), p.size) - 1;
		if(room <= 0) {
		    why = "no room in the inventory for " + p.many + ", even after storing";
		    break;
		}
	    }
	    if(sleft <= 0) {
		filled = PileRoom.filled();
		why = "the " + p.one + " storage is full" + (AutoRun.fill ? "" : " (its most stockpiles or limit)");
		break;
	    }
	    int trip = (int)Math.min(Math.min(want - made, room), sleft);
	    haven.Area tiles = ctx.arrive(la);
	    /* The log being worked is finished first: another one only once it is gone. */
	    final long cur = current;
	    Gob log = null;
	    if((cur != 0) && !unreachable.contains(cur)) {
		List<Gob> same = ctx.gobs(g -> g.id == cur);
		if(!same.isEmpty())
		    log = same.get(0);
		else
		    usedup(cur);
	    }
	    if(log == null)
		log = OpenSide.front(ctx, ctx.gobs(BotContext.inarea(tiles).and(g -> islog(GobView.resname(g), wood) && !unreachable.contains(g.id))), OpenSide.dir(la));
	    /* Only logs passed over are left: with others gone since, the way to them may be open now. */
	    if((log == null) && !unreachable.isEmpty() && cleared) {
		ctx.log("%s: trying the %d log(s) passed over again", p.title, unreachable.size());
		unreachable.clear();
		cleared = false;
		continue;
	    }
	    current = (log == null) ? 0 : log.id;
	    logsleft = logcount(ctx, tiles, wood);
	    if(log == null) {
		why = unreachable.isEmpty() ? ("no more " + (wood.isEmpty() ? "" : (wood + " ")) + "logs in " + la.name)
		    : ("can't get to the logs left in " + la.name);
		break;
	    }
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    String menu = GameFacts.s(p.menu);
	    ctx.note("%s the %s at %s (up to %d %s)", p.ing, Inv.shortname(GobView.resname(log)), log.rc, trip, p.many);
	    /* Every log has the option: a missing option or nothing made is a hiccup (menu too slow,
	     * work interrupted), so the same log is tried again; three times in a row and the run stops. */
	    OpenSide.goentry(ctx, tiles, OpenSide.dir(la));
	    if(!ctx.interact(log, menu)) {
		ctx.reset();
		if(++fails >= 3) {
		    why = "the " + Inv.shortname(GobView.resname(log)) + " at " + log.rc + " gave no \"" + menu + "\" option 3 times";
		    break;
		}
		ctx.log("%s: no \"%s\" option on the %s yet; trying again", p.title, menu, Inv.shortname(GobView.resname(log)));
		ctx.sleep(1000);
		continue;
	    }
	    /* The character stopped with no hourglass: it can't get to this log; the next one this run. */
	    if(!ctx.workstarted(30000)) {
		ctx.log("%s: can't get to the %s at %s; going on with the next log", p.title, Inv.shortname(GobView.resname(log)), log.rc);
		unreachable.add(log.id);
		continue;
	    }
	    Map<String, Integer> had = Inv.unitsbyname(ctx);
	    int got;
	    try(Timing.Span t = Timing.begin(p.ing.toLowerCase())) {
		got = made(ctx, log, before, trip, p::is);
	    }
	    final long lid = log.id;
	    if(ctx.gobs(g -> g.id == lid).isEmpty())
		usedup(lid);
	    for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
		if(!p.is(e.getKey()) && (e.getValue() > had.getOrDefault(e.getKey(), 0)))
		    extras.add(e.getKey());
	    }
	    logsleft = logcount(ctx, tiles, wood);
	    if(got <= 0) {
		if(++fails >= 3) {
		    why = "nothing came from the " + Inv.shortname(GobView.resname(log)) + " at " + log.rc + " 3 times";
		    break;
		}
		ctx.log("%s: nothing came from the %s; trying again", p.title, Inv.shortname(GobView.resname(log)));
		continue;
	    }
	    fails = 0;
	    cleared = true;
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if(before.contains(w) || !p.is(nm))
		    continue;
		bywood.merge(p.wood(nm), 1, Integer::sum);
		double q = BotContext.q(w);
		if(q >= 0) {
		    qlo = Math.min(qlo, q);
		    qhi = Math.max(qhi, q);
		}
	    }
	    made += got;
	    ctx.log("%s: %d from the %s (%d%s)", p.title, got, Inv.shortname(GobView.resname(log)), made, of(want));
	    if((made < want) && (ctx.fitcount(ctx.maininv(), p.size) - 1 <= 0)) {
		storeall(ctx);
		AutoRun.setmade(made);
		cycle = Math.max(60000L, System.currentTimeMillis() - cyclestart);
		cyclestart = System.currentTimeMillis();
		sroom = Long.MIN_VALUE;	/* read again: the piles just took them */
	    }
	}
	if(leftover < 0)
	    storeall(ctx);
	if(leftover >= 0) {
	    filled = true;
	    why = "the " + p.one + " storage is full" + ((leftover > 0) ? ("; " + leftover + " stay in the inventory") : "");
	    made = Math.max(0, made - leftover);
	}
	AutoRun.setmade(made);
	if(windowend)
	    ctx.log("%s: stopping for the end of the order window (a trip and storing take about %d min)", p.title, cycle / 60000);
	List<String> l = new ArrayList<>();
	for(Map.Entry<String, Integer> e : bywood.entrySet())
	    l.add(e.getValue() + " " + e.getKey());
	String qs = (qlo <= qhi) ? String.format(", q%.1f-q%.1f", qlo, qhi) : "";
	String line = String.format("%s: %s and stored %d%s (%s%s)", p.title, p.done, made, of(want), l.isEmpty() ? "none" : String.join(", ", l), qs);
	String logs = (logsleft == null) ? "" : ("; logs left in " + la.name + ": " + logsleft);
	String tail = (why != null) ? ("; stopped: " + why) : windowend ? "; stopped for the end of the order window" : "";
	ctx.log("%s%s", line, tail + logs);
	Notify.post(p.notify, String.format("%s **%s: %d%s %s and stored**", p.icon, p.title, made, of(want), p.done),
		    (l.isEmpty() ? "None" : String.join(", ", l)) + ((qlo <= qhi) ? (" · q" + Notify.range(qlo, qhi)) : ""),
		    (logsleft == null) ? "" : ("Logs left in " + la.name + ": " + logsleft),
		    filled ? ("Done: " + why) : (why != null) ? ("⚠ Stopped: " + why) : windowend ? "Stopped for the end of the order window" : "");
	if((made < want) && (why != null) && !filled)
	    throw(new IllegalStateException(p.title + ": " + p.done + " " + made + of(want) + ": " + why));
    }

    private void usedup(long id) {
	if(usedlogs.add(id))
	    AutoRun.use("logs", 1);
    }

    /* The extras first (stored like everything else, else dropped), then the products. */
    private void storeall(BotContext ctx) throws Exception {
	if(!extras.isEmpty()) {
	    List<String> notes = new ArrayList<>();
	    Felling.putaway(ctx, new TreeSet<>(extras), Collections.emptySet(), false, notes);
	    for(String n : notes)
		ctx.log("%s: %s", p.title, n);
	}
	store(ctx);
    }

    /* Names to test the areas' Put lists with: the ones seen, of the wood asked for. */
    private List<String> names(String wood) {
	List<String> ret = new ArrayList<>();
	for(String k : Ledger.items().keySet()) {
	    if(p.is(k) && (wood.isEmpty() || Trees.iskind(p.wood(k), wood)))
		ret.add(k);
	}
	if(ret.isEmpty())
	    ret.add("gfx/invobjs" + GameFacts.s(p.item) + (wood.isEmpty() ? "wood" : wood));
	return(ret);
    }

    /* Order runs: how many more the storage takes (see PileRoom). */
    private int room(BotContext ctx, String wood) {
	return(PileRoom.room(ctx, p.title, names(wood), GameFacts.s(p.pile), ctx.fitcount(ctx.maininv(), p.size)));
    }

    /* Products in the main inventory. */
    private int carried(BotContext ctx) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(p.is(BotContext.itemname(w))) n++;
	return(n);
    }

    /* Stores every carried product where it goes. */
    private void store(BotContext ctx) throws Exception {
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(p.is(nm))
		names.add(nm);
	}
	if(names.isEmpty())
	    return;
	ctx.note("Storing the %s", p.many);
	Stockpiles.outofroom = false;
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
	int left = 0;
	Set<String> listed = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(!p.is(nm))
		continue;
	    left++;
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.puts(nm))
		    listed.add(a.name + (Areas.STOCKPILE.equals(a.putmode(nm)) ? "" : " (containers only)"));
	    }
	}
	String any = Areas.grouplabel(Areas.groupof("gfx/invobjs" + GameFacts.s(p.item) + "x"));
	if((left > 0) && PileRoom.leftover(ctx, p.title, left)) {
	    leftover = left;
	    return;
	}
	if(left > 0) {
	    if(listed.isEmpty())
		throw(new IllegalStateException(left + " " + p.one + "(s) couldn't be stored: no area has " + p.many + " in its Put list (drop a " + p.one + " there; double-click it for " + any + ")"));
	    throw(new IllegalStateException(left + " " + p.one + "(s) couldn't be stored in " + String.join(", ", listed) +
					    ": the line above says why (to use stockpiles, click the box badge on the " + p.one + " in that area's Put list)"));
	}
    }

    /*
     * Waits while the character works log; stops it once trip items accepted by is have come, or
     * when the log is gone or nothing has come for a while. Returns how many arrived.
     */
    public static int made(BotContext ctx, Gob log, Set<WItem> before, int trip, Predicate<String> is) {
	/* Drinking doesn't stop this work: no step aside first. */
	/* The trip's count is watched during a drink too, so the work stops there. */
	boolean[] stopped = {false};
	Runnable watch = () -> {
	    if(!stopped[0] && (newitems(ctx, before, is) >= trip)) {
		stopped[0] = true;
		ctx.stopaction();
	    }
	};
	try(Needs.Held h = Needs.inplace(watch)) {
	    return(made0(ctx, log, before, trip, is));
	}
    }

    private static int made0(BotContext ctx, Gob log, Set<WItem> before, int trip, Predicate<String> is) {
	long start = System.currentTimeMillis(), last = start;
	int n = 0;
	while(System.currentTimeMillis() - start < 15 * 60000L) {
	    ctx.check();
	    int c = newitems(ctx, before, is);
	    if(c != n) {
		n = c;
		last = System.currentTimeMillis();
	    }
	    if(n >= trip) {
		ctx.stopaction();
		break;
	    }
	    if(ctx.gobs(g -> g.id == log.id).isEmpty())
		break;
	    /* Nothing for a while and not walking or working: done or refused. */
	    if((System.currentTimeMillis() - last > 5000) && !ctx.busy())
		break;
	    ctx.sleep(200);
	}
	/* One still on its way when the work stopped. */
	ctx.sleep(1500);
	return(newitems(ctx, before, is));
    }

    /* Items accepted by is in the inventory that weren't in before. */
    public static int newitems(BotContext ctx, Set<WItem> before, Predicate<String> is) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(!before.contains(w) && is.test(BotContext.itemname(w)))
		n++;
	}
	return(n);
    }

    /* "6 (4 pine, 2 larch)": the logs of the wood asked for lying in the area, by wood. */
    static String logcount(BotContext ctx, haven.Area tiles, String wood) {
	Map<String, Integer> by = new TreeMap<>();
	int n = 0;
	String end = GameFacts.s("item.logend");
	for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(g -> islog(GobView.resname(g), wood)))) {
	    String sh = Inv.shortname(GobView.resname(g));
	    by.merge(sh.substring(0, sh.length() - end.length()), 1, Integer::sum);
	    n++;
	}
	if(n == 0)
	    return("0");
	List<String> l = new ArrayList<>();
	for(Map.Entry<String, Integer> e : by.entrySet())
	    l.add(e.getValue() + " " + e.getKey());
	return(n + " (" + String.join(", ", l) + ")");
    }

    public static final String ROLE = "logs";

    /* The named Logs area, else the nearest one. */
    static Areas.Area logsarea(BotContext ctx, String name) {
	if(!name.isEmpty()) {
	    Areas.Area a = ctx.areas.byname(name);
	    if(a == null)
		throw(new IllegalArgumentException("No area called \"" + name + "\""));
	    return(a);
	}
	Set<Integer> ids = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(ROLE, null))
		ids.add(a.id);
	}
	if(ids.isEmpty())
	    throw(new IllegalStateException("No area has the Logs role (Bots > Areas)"));
	return(Storing.nearest(ctx, ids));
    }

    /* "Larch log", "larch", "any" -> "larch" or "" for any. "plane" also matches planetree (Trees.iskind). */
    public static String woodname(String s) {
	String w = s.trim().toLowerCase().replace(" ", "");
	if(w.equals("any") || w.equals("anywood") || w.isEmpty())
	    return("");
	String end = GameFacts.s("item.logend");
	if(w.endsWith(end) && (w.length() > end.length()))
	    w = w.substring(0, w.length() - end.length());
	return(w);
    }

    public static boolean islog(String res, String wood) {
	if((res == null) || !res.startsWith(GameFacts.s("dir.logs")))
	    return(false);
	String sh = Inv.shortname(res), end = GameFacts.s("item.logend");
	if(!sh.endsWith(end) || (sh.length() <= end.length()))
	    return(false);
	return(wood.isEmpty() || Trees.iskind(sh, wood));
    }
}
