package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * boards count=N wood=any|NAME logs=AREA
 * Saws N boards from the logs in a Logs area and stores them where boards
 * go. Each trip saws at most what fits in the inventory (boards are 1x4),
 * one less as a margin for lag, then stores them.
 */
public class SawBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	int want;
	try {
	    want = Integer.parseInt(arg(args, "count", "0").trim());
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("count= must be a number of boards"));
	}
	if(want <= 0)
	    throw(new IllegalArgumentException("count= must be 1 or more"));
	String wood = woodname(arg(args, "wood", "any"));
	Areas.Area la = logsarea(ctx, arg(args, "logs", ""));
	String err = EquipSets.wear(ctx, SawBot::issaw, "saw");
	if(err != null)
	    throw(new IllegalStateException("Can't saw boards: " + err));
	/* Order runs: enough milk in the Drinking hubs first, or the order waits. */
	String mc = Milk.ordercheck(ctx);
	if(mc != null) {
	    AutoRun.setmade(0);
	    throw(new IllegalStateException(mc));
	}
	ctx.log("Boards: sawing %d from %s logs in %s", want, wood.isEmpty() ? "any" : wood, la.name);

	Map<String, Integer> bywood = new TreeMap<>();
	double qlo = Double.MAX_VALUE, qhi = -Double.MAX_VALUE;
	int made = 0;
	Set<Long> skip = new HashSet<>();
	int fails = 0;
	String why = null;
	boolean windowend = false;
	/* How long filling the inventory and storing took last time, to stop before an order window ends. */
	long cyclestart = System.currentTimeMillis(), cycle = 5 * 60000L;
	/* Order runs plan by the room left in the board storage, read at the start and after each storing. */
	boolean order = !AutoRun.order.isEmpty();
	long sroom = Long.MIN_VALUE;
	/* The logs left in the Logs area as last seen there, for the end-of-run line. */
	String logsleft = null;
	while(made < want) {
	    ctx.check();
	    /* A refill on the way found the milk under the orders' setpoint. */
	    if(!AutoRun.order.isEmpty() && Milk.low) {
		why = "milk is low (under " + Milk.min + " l) after a refill";
		break;
	    }
	    if((AutoRun.until > 0) && (AutoRun.until - System.currentTimeMillis() < cycle + 60000L)) {
		windowend = true;
		break;
	    }
	    /* Order runs: never saw more than the board storage takes (one less, for lag). */
	    if(order && (sroom == Long.MIN_VALUE))
		sroom = room(ctx, wood);
	    long sleft = order ? (sroom - 1 - carried(ctx)) : Long.MAX_VALUE;
	    int room = ctx.fitcount(ctx.maininv(), BOARD) - 1;
	    if((room <= 0) || ((sleft <= 0) && (carried(ctx) > 0))) {
		store(ctx);
		AutoRun.setmade(made);
		cycle = Math.max(60000L, System.currentTimeMillis() - cyclestart);
		cyclestart = System.currentTimeMillis();
		if(order) {
		    sroom = room(ctx, wood);
		    sleft = sroom - 1 - carried(ctx);
		}
		room = ctx.fitcount(ctx.maininv(), BOARD) - 1;
		if(room <= 0) {
		    why = "no room in the inventory for boards, even after storing";
		    break;
		}
	    }
	    if(sleft <= 0) {
		why = "the board storage is full (its most stockpiles or limit)";
		break;
	    }
	    int trip = (int)Math.min(Math.min(want - made, room), sleft);
	    Area tiles = ctx.arrive(la);
	    /* The log being sawn is finished first: another one only once it is gone. */
	    final long cur = current;
	    Gob log = null;
	    if(cur != 0) {
		List<Gob> same = ctx.gobs(g -> (g.id == cur) && !skip.contains(g.id));
		if(!same.isEmpty())
		    log = same.get(0);
		else
		    sawnup(cur);	/* Gone since the last trip: sawn up. */
	    }
	    if(log == null)
		log = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> islog(GobView.resname(g), wood)).and(g -> !skip.contains(g.id))));
	    current = (log == null) ? 0 : log.id;
	    logsleft = logcount(ctx, tiles, wood);
	    if(log == null) {
		why = "no more " + (wood.isEmpty() ? "" : (wood + " ")) + "logs in " + la.name;
		break;
	    }
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    ctx.note("Sawing the %s at %s (up to %d boards)", Inv.shortname(GobView.resname(log)), log.rc, trip);
	    /* Every log has "Make boards": a missing option or no boards is a hiccup
	     * (menu too slow, sawing interrupted), so the same log is tried again;
	     * three times in a row and the run stops. */
	    if(!ctx.interact(log, GameFacts.s("menu.makeboards"))) {
		ctx.reset();
		if(++fails >= 3) {
		    why = "the " + Inv.shortname(GobView.resname(log)) + " at " + log.rc + " gave no \"" + GameFacts.s("menu.makeboards") + "\" option 3 times";
		    break;
		}
		ctx.log("Boards: no \"%s\" option on the %s yet; trying again", GameFacts.s("menu.makeboards"), Inv.shortname(GobView.resname(log)));
		ctx.sleep(1000);
		continue;
	    }
	    int got = sawn(ctx, log, before, trip);
	    logsleft = logcount(ctx, tiles, wood);
	    if(got <= 0) {
		if(++fails >= 3) {
		    why = "nothing came from the " + Inv.shortname(GobView.resname(log)) + " at " + log.rc + " 3 times";
		    break;
		}
		ctx.log("Boards: nothing came from the %s; trying again", Inv.shortname(GobView.resname(log)));
		continue;
	    }
	    fails = 0;
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if(before.contains(w) || !isboard(nm))
		    continue;
		bywood.merge(boardwood(nm), 1, Integer::sum);
		double q = BotContext.q(w);
		if(q >= 0) {
		    qlo = Math.min(qlo, q);
		    qhi = Math.max(qhi, q);
		}
	    }
	    made += got;
	    ctx.log("Boards: %d from the %s (%d of %d)", got, Inv.shortname(GobView.resname(log)), made, want);
	    if((made < want) && (ctx.fitcount(ctx.maininv(), BOARD) - 1 <= 0)) {
		store(ctx);
		AutoRun.setmade(made);
		cycle = Math.max(60000L, System.currentTimeMillis() - cyclestart);
		cyclestart = System.currentTimeMillis();
		sroom = Long.MIN_VALUE;	/* read again: the piles just took them */
	    }
	}
	store(ctx);
	AutoRun.setmade(made);
	if(windowend)
	    ctx.log("Boards: stopping for the end of the order window (a trip and storing take about %d min)", cycle / 60000);
	List<String> l = new ArrayList<>();
	for(Map.Entry<String, Integer> e : bywood.entrySet())
	    l.add(e.getValue() + " " + e.getKey());
	String qs = (qlo <= qhi) ? String.format(", q%.1f-q%.1f", qlo, qhi) : "";
	String line = String.format("Boards: sawed and stored %d of %d (%s%s)", made, want, l.isEmpty() ? "none" : String.join(", ", l), qs);
	String logs = (logsleft == null) ? "" : ("; logs left in " + la.name + ": " + logsleft);
	String tail = (why != null) ? ("; stopped: " + why) : windowend ? "; stopped for the end of the order window" : "";
	ctx.log("%s%s", line, tail + logs);
	Notify.post("boards", String.format("🪵 **Boards: %d of %d sawn and stored**", made, want),
		    (l.isEmpty() ? "None" : String.join(", ", l)) + ((qlo <= qhi) ? (" · q" + Notify.range(qlo, qhi)) : ""),
		    (logsleft == null) ? "" : ("Logs left in " + la.name + ": " + logsleft),
		    (why != null) ? ("⚠ Stopped: " + why) : windowend ? "Stopped for the end of the order window" : "");
	if((made < want) && (why != null))
	    throw(new IllegalStateException("Sawed " + made + " of " + want + " boards: " + why));
    }

    static final Coord BOARD = Coord.of(1, 4);

    /* Board names to test the areas' Put lists with: the ones seen, of the wood asked for. */
    static List<String> boardnames(String wood) {
	List<String> ret = new ArrayList<>();
	for(String k : Ledger.items().keySet()) {
	    if(isboard(k) && (wood.isEmpty() || Trees.iskind(boardwood(k), wood)))
		ret.add(k);
	}
	if(ret.isEmpty())
	    ret.add("gfx/invobjs" + GameFacts.s("item.board") + (wood.isEmpty() ? "wood" : wood));
	return(ret);
    }

    /* Order runs: how many more boards the board storage takes (see PileRoom). */
    static int room(BotContext ctx, String wood) {
	return(PileRoom.room(ctx, "Boards", boardnames(wood), GameFacts.s("obj.boardpile"), ctx.fitcount(ctx.maininv(), BOARD)));
    }

    /* Logs sawn up this run, each counted once for the order's cost. */
    static final Set<Long> usedlogs = new HashSet<>();

    static void sawnup(long id) {
	if(usedlogs.add(id))
	    AutoRun.use("logs", 1);
    }

    /* The log being sawn (gob id), 0 for none yet. */
    private long current = 0;

    /*
     * Waits while the character saws log; stops it once trip boards have come.
     * Returns how many boards arrived.
     */
    static int sawn(BotContext ctx, Gob log, Set<WItem> before, int trip) {
	long start = System.currentTimeMillis(), last = start;
	int n = 0;
	while(System.currentTimeMillis() - start < 15 * 60000L) {
	    ctx.check();
	    int c = newboards(ctx, before);
	    if(c != n) {
		n = c;
		last = System.currentTimeMillis();
	    }
	    if(n >= trip) {
		ctx.stopaction();
		break;
	    }
	    if(ctx.gobs(g -> g.id == log.id).isEmpty()) {
		sawnup(log.id);
		break;
	    }
	    /* Nothing for a while and not walking or working: done or refused. */
	    if((System.currentTimeMillis() - last > 5000) && !ctx.busy())
		break;
	    ctx.sleep(200);
	}
	/* A board still on its way when the sawing stopped. */
	ctx.sleep(1500);
	return(newboards(ctx, before));
    }

    /* "6 (4 pine, 2 larch)": the logs of the wood asked for lying in the area, by wood. */
    static String logcount(BotContext ctx, Area tiles, String wood) {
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

    /* Boards in the main inventory. */
    static int carried(BotContext ctx) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(isboard(BotContext.itemname(w))) n++;
	return(n);
    }

    static int newboards(BotContext ctx, Set<WItem> before) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(!before.contains(w) && isboard(BotContext.itemname(w)))
		n++;
	}
	return(n);
    }

    /* Stores every carried board where boards go. */
    static void store(BotContext ctx) throws Exception {
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(isboard(nm))
		names.add(nm);
	}
	if(names.isEmpty())
	    return;
	ctx.note("Storing the boards");
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
	int left = 0;
	Set<String> listed = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(!isboard(nm))
		continue;
	    left++;
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.puts(nm))
		    listed.add(a.name + (Areas.STOCKPILE.equals(a.putmode(nm)) ? "" : " (containers only)"));
	    }
	}
	if(left > 0) {
	    if(listed.isEmpty())
		throw(new IllegalStateException(left + " board(s) couldn't be stored: no area has boards in its Put list (drop a board there; double-click it for Any board)"));
	    throw(new IllegalStateException(left + " board(s) couldn't be stored in " + String.join(", ", listed) +
					    ": the line above says why (to use stockpiles, click the box badge on the board in that area's Put list)"));
	}
    }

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

    public static final String ROLE = "logs";

    /* "Larch log", "larch", "any" -> "larch" or "" for any. "plane" also matches planetree (Trees.iskind). */
    static String woodname(String s) {
	String w = s.trim().toLowerCase().replace(" ", "");
	if(w.equals("any") || w.equals("anywood") || w.isEmpty())
	    return("");
	String end = GameFacts.s("item.logend");
	if(w.endsWith(end) && (w.length() > end.length()))
	    w = w.substring(0, w.length() - end.length());
	return(w);
    }

    static boolean islog(String res, String wood) {
	if((res == null) || !res.startsWith(GameFacts.s("dir.logs")))
	    return(false);
	String sh = Inv.shortname(res), end = GameFacts.s("item.logend");
	if(!sh.endsWith(end) || (sh.length() <= end.length()))
	    return(false);
	return(wood.isEmpty() || Trees.iskind(sh, wood));
    }

    static boolean isboard(String nm) {
	return((nm != null) && nm.contains(GameFacts.s("item.board")));
    }

    static String boardwood(String nm) {
	String b = GameFacts.s("item.board");
	int i = nm.indexOf(b);
	return((i < 0) ? Inv.shortname(nm) : nm.substring(i + b.length()));
    }

    static boolean issaw(String res) {
	String sh = Inv.shortname(res).toLowerCase();
	return(sh.contains(GameFacts.s("item.saw")) && !sh.contains("sawdust"));
    }

}
