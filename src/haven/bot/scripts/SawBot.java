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
	    ctx.note("Sawing the %s at %s (up to %d boards)", short_(GobView.resname(log)), log.rc, trip);
	    /* Every log has "Make boards": a missing option or no boards is a hiccup
	     * (menu too slow, sawing interrupted), so the same log is tried again;
	     * three times in a row and the run stops. */
	    if(!ctx.interact(log, GameFacts.s("menu.makeboards"))) {
		ctx.reset();
		if(++fails >= 3) {
		    why = "the " + short_(GobView.resname(log)) + " at " + log.rc + " gave no \"" + GameFacts.s("menu.makeboards") + "\" option 3 times";
		    break;
		}
		ctx.log("Boards: no \"%s\" option on the %s yet; trying again", GameFacts.s("menu.makeboards"), short_(GobView.resname(log)));
		ctx.sleep(1000);
		continue;
	    }
	    int got = sawn(ctx, log, before, trip);
	    logsleft = logcount(ctx, tiles, wood);
	    if(got <= 0) {
		if(++fails >= 3) {
		    why = "nothing came from the " + short_(GobView.resname(log)) + " at " + log.rc + " 3 times";
		    break;
		}
		ctx.log("Boards: nothing came from the %s; trying again", short_(GobView.resname(log)));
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
	    ctx.log("Boards: %d from the %s (%d of %d)", got, short_(GobView.resname(log)), made, want);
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
	Notify.info("%s%s", line, tail + logs);
	if((made < want) && (why != null))
	    throw(new IllegalStateException("Sawed " + made + " of " + want + " boards: " + why));
    }

    static final Coord BOARD = Coord.of(1, 4);

    /* Board names to test the areas' Put lists with: the ones seen, of the wood asked for. */
    static List<String> boardnames(String wood) {
	List<String> ret = new ArrayList<>();
	for(String k : Ledger.items().keySet()) {
	    if(isboard(k) && (wood.isEmpty() || boardwood(k).equals(wood)))
		ret.add(k);
	}
	if(ret.isEmpty())
	    ret.add("gfx/invobjs" + GameFacts.s("item.board") + (wood.isEmpty() ? "wood" : wood));
	return(ret);
    }

    /*
     * Order runs: how many more boards the storage takes. Per Storage area that
     * lists boards: free space in its board piles plus new piles up to its most
     * stockpiles, and no more than its Limit, whichever is less. MAX_VALUE when
     * nothing caps it (an area listing boards without either setting, or not a
     * Storage area). Reads the piles' windows, so it walks there.
     */
    static int room(BotContext ctx, String wood) {
	List<String> names = boardnames(wood);
	long total = 0;
	boolean any = false;
	for(Areas.Area a : ctx.areas.all()) {
	    String e = null;
	    for(String nm : names) {
		if((e = a.putentry(nm)) != null)
		    break;
	    }
	    if(e == null)
		continue;
	    any = true;
	    int most = Areas.maxpiles(e), lim = Areas.limit(e);
	    if((Areas.storagekind(a) == null) || ((most <= 0) && (lim <= 0))) {
		ctx.note("Boards: %s takes boards without a most-stockpiles or limit setting; no cap", a.name);
		return(Integer.MAX_VALUE);
	    }
	    Area tiles;
	    try {
		tiles = ctx.arrive(a);
	    } catch(RuntimeException ex) {
		if(ex instanceof BotContext.Stopped)
		    throw(ex);
		ctx.log("Boards: can't reach %s to see how much room is left: %s", a.name, ex.getMessage());
		continue;
	    }
	    List<ManageBot.Pile> ps = boardpiles(ctx, tiles);
	    int held = 0, free = 0, cap = 0;
	    for(ManageBot.Pile p : ps) {
		held += p.count;
		free += Math.max(0, p.cap - p.count);
		cap = Math.max(cap, p.cap);
	    }
	    /* New piles: up to the most, and only as many as fit on the free ground (piles fill whole). */
	    int newpiles = (most > 0) ? Math.max(0, most - ps.size()) : Integer.MAX_VALUE;
	    Packing.Box fp = pilefootprint(ctx, names, ps);
	    int fits = -1;
	    if(fp != null) {
		fits = fitpiles(ctx, tiles, fp, Math.min(newpiles, 100));
		newpiles = Math.min(newpiles, fits);
	    }
	    long r = Long.MAX_VALUE;
	    if((most > 0) || (fits >= 0)) {
		/* No pile seen yet: its size is unknown, so room for one inventory load until one is made. */
		r = free + ((cap > 0) ? ((long)newpiles * cap) : ((newpiles > 0) ? ctx.fitcount(ctx.maininv(), BOARD) : 0));
	    }
	    if(lim > 0)
		r = Math.min(r, Math.max(0, lim - held));
	    ctx.log("Boards: %s has %d board(s) in %d pile(s)%s%s%s: room for %d more", a.name, held, ps.size(),
		    (most > 0) ? (", most " + most + " piles") : "", (fits >= 0) ? (", ground for " + fits + " more") : "",
		    (lim > 0) ? (", limit " + lim) : "", r);
	    total += r;
	}
	if(!any)
	    return(Integer.MAX_VALUE);
	return((int)Math.min(Integer.MAX_VALUE, total));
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
	    if(ctx.gobs(g -> g.id == log.id).isEmpty())
		break;	/* Sawn up. */
	    /* Nothing for a while and not walking or working: done or refused. */
	    if((System.currentTimeMillis() - last > 5000) && !ctx.busy())
		break;
	    ctx.sleep(200);
	}
	/* A board still on its way when the sawing stopped. */
	ctx.sleep(1500);
	return(newboards(ctx, before));
    }

    /*
     * The area's board piles, known by the pile object (every wood shares it),
     * each opened and read: count and capacity. A mixed pile's window shows
     * one of its items, so the window is not used to tell what it holds.
     */
    static List<ManageBot.Pile> boardpiles(BotContext ctx, Area tiles) {
	List<ManageBot.Pile> ret = new ArrayList<>();
	String pr = GameFacts.s("obj.boardpile");
	List<Gob> full = new ArrayList<>(), open = new ArrayList<>();
	/* Piles that look full are not opened: only the others are read. */
	for(Gob p : ctx.gobs(BotContext.inarea(tiles).and(g -> pr.equals(GobView.resname(g)))))
	    (FullLooks.looksfull(p) ? full : open).add(p);
	for(Gob p : open) {
	    ManageBot.Pile r = readpile(ctx, p);
	    if(r != null)
		ret.add(r);
	}
	/* A full pile holds as many as the window says a pile can; with no other pile read, one full one is opened for it. */
	int cap = pilecap;
	if((cap <= 0) && !full.isEmpty()) {
	    ManageBot.Pile r = readpile(ctx, full.get(0));
	    if(r != null)
		cap = r.cap;
	}
	for(Gob p : full)
	    ret.add(new ManageBot.Pile(p.id, p.rc, Math.max(0, cap), Math.max(0, cap)));
	if(!full.isEmpty())
	    ctx.note("Boards: %d pile(s) look full (%d each), not opened", full.size(), cap);
	return(ret);
    }

    /* How many a board pile holds, from the last pile window read. */
    static int pilecap = 0;

    static ManageBot.Pile readpile(BotContext ctx, Gob p) {
	ctx.check();
	if(ctx.holding())
	    ctx.putback();
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x)) {
	    ctx.log("Boards: can't get to the pile at %s; not counted", p.rc);
	    return(null);
	}
	ctx.rclick(p);
	if(!ctx.waitfor(() -> {ISBox x = ctx.pilewnd(); return((x != null) && (x.capacity > 0));}, 6000)) {
	    ctx.log("Boards: the pile at %s didn't open; not counted", p.rc);
	    return(null);
	}
	ISBox box = ctx.pilewnd();
	ManageBot.Pile r = new ManageBot.Pile(p.id, p.rc, Math.max(0, box.count), box.capacity);
	pilecap = box.capacity;
	ctx.note("Boards: pile at %s holds %d/%d", p.rc, box.count, box.capacity);
	ctx.closewindow(box);
	ctx.sleep(300);
	return(r);
    }

    /* A board pile's footprint (relative to its center): from the last ghost, else a standing pile; null if unknown. */
    static Packing.Box pilefootprint(BotContext ctx, List<String> names, List<ManageBot.Pile> ps) {
	for(String nm : names) {
	    Packing.Box b = Stockpiles.footprint(nm);
	    if(b != null)
		return(b);
	}
	for(ManageBot.Pile p : ps) {
	    for(Gob g : ctx.gobs(x -> x.id == p.id)) {
		try {
		    Drawable d = g.getattr(Drawable.class);
		    Resource res = (d == null) ? null : d.getres();
		    if(res == null)
			continue;
		    List<Coord2d[]> sh = GobBox.shapes(res);
		    if(sh.isEmpty())
			continue;
		    Packing.Box b = null;
		    for(Coord2d[] s : sh) {
			Packing.Box pb = Packing.Box.of(s);
			b = (b == null) ? pb : new Packing.Box(Math.min(b.x1, pb.x1), Math.min(b.y1, pb.y1), Math.max(b.x2, pb.x2), Math.max(b.y2, pb.y2));
		    }
		    return(b);
		} catch(Loading l) {
		}
	    }
	}
	return(null);
    }

    /* How many more piles of footprint fp fit in the area's free ground (not plowed), up to max. */
    static int fitpiles(BotContext ctx, Area tiles, Packing.Box fp, int max) {
	Packing.Box ab = new Packing.Box(tiles.ul.x * MCache.tilesz.x, tiles.ul.y * MCache.tilesz.y,
					 tiles.br.x * MCache.tilesz.x, tiles.br.y * MCache.tilesz.y);
	List<Packing.Box> taken = new ArrayList<>(ctx.footprints(tiles, 30));
	int n = 0;
	while(n < max) {
	    Coord2d c = Packing.find(ab, fp, taken, ctx::plowed);
	    if(c == null)
		break;
	    taken.add(new Packing.Box(c.x + fp.x1, c.y + fp.y1, c.x + fp.x2, c.y + fp.y2));
	    n++;
	}
	return(n);
    }

    /* "6 (4 pine, 2 larch)": the logs of the wood asked for lying in the area, by wood. */
    static String logcount(BotContext ctx, Area tiles, String wood) {
	Map<String, Integer> by = new TreeMap<>();
	int n = 0;
	String end = GameFacts.s("item.logend");
	for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(g -> islog(GobView.resname(g), wood)))) {
	    String sh = short_(GobView.resname(g));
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
	return(DepositBot.nearest(ctx, ids));
    }

    public static final String ROLE = "logs";

    /* "Larch log", "larch", "any" -> "larch" or "" for any. */
    static String woodname(String s) {
	String w = s.trim().toLowerCase().replace(" ", "");
	if(w.equals("any") || w.isEmpty())
	    return("");
	String end = GameFacts.s("item.logend");
	if(w.endsWith(end) && (w.length() > end.length()))
	    w = w.substring(0, w.length() - end.length());
	return(w);
    }

    static boolean islog(String res, String wood) {
	if((res == null) || !res.startsWith(GameFacts.s("dir.logs")))
	    return(false);
	String sh = short_(res), end = GameFacts.s("item.logend");
	if(!sh.endsWith(end) || (sh.length() <= end.length()))
	    return(false);
	return(wood.isEmpty() || sh.substring(0, sh.length() - end.length()).equals(wood));
    }

    static boolean isboard(String nm) {
	return((nm != null) && nm.contains(GameFacts.s("item.board")));
    }

    static String boardwood(String nm) {
	String b = GameFacts.s("item.board");
	int i = nm.indexOf(b);
	return((i < 0) ? short_(nm) : nm.substring(i + b.length()));
    }

    static boolean issaw(String res) {
	String sh = short_(res).toLowerCase();
	return(sh.contains(GameFacts.s("item.saw")) && !sh.contains("sawdust"));
    }

    private static String short_(String nm) {
	return((nm == null) ? "?" : nm.substring(nm.lastIndexOf('/') + 1));
    }
}
