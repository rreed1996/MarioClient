package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * stone count=N stone=any|NAME area=AREA
 * Digs N stone in a Stone digging area and stores it where stone goes. A
 * pickaxe must be in the belt or hands. Dig: the Dig action, a click on a
 * tile, a right-click to drop the cursor; it stops at 5 free squares (a click
 * at the feet). Which stone each tile gives is learned (digtiles.txt).
 */
public class StoneBot extends Bot {
    public static final String ROLE = "stonedig";
    static final String TILES = "digtiles.txt";
    /* Stop digging when this many squares are left. */
    static final int KEEPFREE = 5;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	int want;
	try {
	    want = Integer.parseInt(arg(args, "count", "0").trim());
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("count= must be a number of stones"));
	}
	if(want <= 0)
	    throw(new IllegalArgumentException("count= must be 1 or more"));
	if(AutoRun.fill)
	    want = Integer.MAX_VALUE / 2;
	/* " of 50", or nothing for an order to fill the storage. */
	String of = AutoRun.fill ? "" : (" of " + want);
	/* An order to fill the storage: how many the last deposit had no room for, -1 while there was room. */
	int leftover = -1;
	boolean filled = false;
	String sarg = arg(args, "stone", "").trim();
	Areas.Area da = digarea(ctx, arg(args, "area", ""), stonename(sarg));
	/* No stone given: the one set on the area (any when none is). */
	String kind = stonename(sarg.isEmpty() ? Paving.stoneof(da, ROLE) : sarg);
	/* Put on, never left to the game's own swap (owner). */
	String err = Tools.put(ctx, StoneBot::ispickaxe, "pickaxe");
	if(err != null)
	    throw(new IllegalStateException("Can't dig: " + err));
	/* Order runs: enough milk in the Drinking hubs first, or the order waits. */
	String mc = Milk.ordercheck(ctx);
	if(mc != null) {
	    AutoRun.setmade(0);
	    throw(new IllegalStateException(mc));
	}
	ctx.log("Stone: digging %s in %s", (AutoRun.fill ? "" : (want + " ")) + (kind.isEmpty() ? "stone of any kind" : kind) +
		(AutoRun.fill ? " until the storage is full" : ""), da.name);
	/* What digging gives that isn't stone never counts as stone, even if learned as one before. */
	for(String j : GameFacts.list("item.dig.drop"))
	    FullLooks.forgetpile(j);

	Map<String, Integer> bykind = new TreeMap<>();
	double qlo = Double.MAX_VALUE, qhi = -Double.MAX_VALUE;
	int made = 0, fails = 0, junkonly = 0;
	String why = null;
	boolean windowend = false;
	long cyclestart = System.currentTimeMillis(), cycle = 5 * 60000L;
	boolean order = !AutoRun.order.isEmpty();
	long sroom = Long.MIN_VALUE;
	Set<Coord> empty = new HashSet<>();
	Coord cur = null;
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
	    if(order && (sroom == Long.MIN_VALUE))
		sroom = room(ctx, kind);
	    long sleft = order ? (sroom - 1 - carried(ctx, kind)) : Long.MAX_VALUE;
	    if((ctx.freeslots(ctx.maininv()) <= KEEPFREE) || ((sleft <= 0) && (carried(ctx, kind) > 0))) {
		if((leftover = store(ctx, kind)) >= 0)
		    break;
		AutoRun.setmade(made);
		cycle = Math.max(60000L, System.currentTimeMillis() - cyclestart);
		cyclestart = System.currentTimeMillis();
		if(order) {
		    sroom = room(ctx, kind);
		    sleft = sroom - 1 - carried(ctx, kind);
		}
		if(ctx.freeslots(ctx.maininv()) <= KEEPFREE) {
		    why = "no room in the inventory for stone, even after storing";
		    break;
		}
	    }
	    if(sleft <= 0) {
		filled = PileRoom.filled();
		why = "the stone storage is full" + (AutoRun.fill ? "" : " (its most stockpiles or limit)");
		break;
	    }
	    int trip = (int)Math.min(want - made, sleft);
	    Area tiles = ctx.arrive(da);
	    /* The tile dug last goes on while it gives; else one that gives the stone wanted. */
	    Coord t = ((cur != null) && !empty.contains(cur)) ? cur : picktile(ctx, da, tiles, kind, empty);
	    if(t == null) {
		why = "no tile left in " + da.name + " that gives " + (kind.isEmpty() ? "stone" : kind);
		break;
	    }
	    cur = t;
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    ctx.note("Digging at tile %s (up to %d)", t, trip);
	    int got = dig(ctx, t, before, trip, kind);
	    String gave = gotkind(ctx, before);
	    int junk = dropjunk(ctx);
	    if((got <= 0) && (junk > 0) && (++junkonly < 5)) {
		/* Only snow (or the like) so far: the stone is under it, the same tile again. */
		ctx.log("Stone: only %s from tile %s, dropped; digging on", String.join(", ", GameFacts.list("item.dig.drop")), t);
		continue;
	    }
	    junkonly = 0;
	    if(got <= 0) {
		/* Nothing came: that tile gives none (or wouldn't dig); another one. */
		empty.add(t);
		learn(da, tiles, t, "");
		if(++fails >= 6) {
		    why = "6 tiles in a row gave no stone";
		    break;
		}
		ctx.log("Stone: nothing came from tile %s; trying another", t);
		continue;
	    }
	    fails = 0;
	    if(gave != null)
		learn(da, tiles, t, gave);
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if(before.contains(w) || !isstone(nm, kind))
		    continue;
		bykind.merge(Inv.shortname(nm), Math.max(1, BotContext.units(w)), Integer::sum);
		double q = BotContext.q(w);
		if(q >= 0) {
		    qlo = Math.min(qlo, q);
		    qhi = Math.max(qhi, q);
		}
	    }
	    made += got;
	    ctx.log("Stone: %d %s from tile %s (%d%s)", got, (gave == null) ? "stone" : gave, t, made, of);
	}
	if(leftover < 0)
	    leftover = store(ctx, kind);
	if(leftover >= 0) {
	    filled = true;
	    why = "the stone storage is full; " + leftover + " stay in the inventory";
	    made = Math.max(0, made - leftover);
	}
	AutoRun.setmade(made);
	List<String> l = new ArrayList<>();
	for(Map.Entry<String, Integer> e : bykind.entrySet())
	    l.add(e.getValue() + " " + e.getKey());
	String qs = (qlo <= qhi) ? String.format(", q%.1f-q%.1f", qlo, qhi) : "";
	String line = String.format("Stone: dug and stored %d%s (%s%s)", made, of, l.isEmpty() ? "none" : String.join(", ", l), qs);
	String tail = (why != null) ? ("; stopped: " + why) : windowend ? "; stopped for the end of the order window" : "";
	ctx.log("%s%s", line, tail);
	Notify.post("stone", String.format("🪨 **Stone: %d%s dug and stored**", made, of),
		    (l.isEmpty() ? "None" : String.join(", ", l)) + ((qlo <= qhi) ? (" · q" + Notify.range(qlo, qhi)) : ""),
		    filled ? ("Done: " + why) : (why != null) ? ("⚠ Stopped: " + why) : windowend ? "Stopped for the end of the order window" : "");
	if((made < want) && (why != null) && !filled)
	    throw(new IllegalStateException("Dug " + made + of + " stone: " + why));
    }

    /*
     * One dig at tile t: the Dig action, a click on the tile, then a right-click
     * once it has started (drops the Dig cursor, the digging goes on). Stops with
     * a click at the feet at 5 free squares or once trip stones have come.
     * Returns how many came.
     */
    static int dig(BotContext ctx, Coord t, Set<WItem> before, int trip, String kind) {
	if(ctx.holding())
	    ctx.putback();
	if(!ctx.menuact(GameFacts.s("act.dig"))) {
	    /* Not in the menu by that name: the command the menu sends. */
	    synchronized(ctx.ui) {ctx.gui.wdgmsg("act", "dig", 0);}
	}
	ctx.sleep(300);
	ctx.clickmap(BotContext.tilecenter(t));
	/* Started: a stone came, or the progress bar is up. */
	ctx.waitfor(() -> (newstones(ctx, before, kind) > 0) || (ctx.gui.prog != null), 10000);
	Coord2d me = ctx.mypos();
	if(me != null)
	    ctx.rclickmap(me);
	long start = System.currentTimeMillis(), last = start;
	int n = newstones(ctx, before, kind);
	while(System.currentTimeMillis() - start < 15 * 60000L) {
	    ctx.check();
	    /* What digging brings is stone: a kind not known yet joins Any stone. */
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if((nm != null) && !before.contains(w) && !isstone(nm, "") && !junk(nm)) {
		    FullLooks.learnpile(nm, GameFacts.s("obj.stonepile"));
		    ctx.log("Stone: %s is new; it counts as stone from now on", Inv.shortname(nm));
		}
	    }
	    int c = newstones(ctx, before, kind);
	    if(c != n) {
		n = c;
		last = System.currentTimeMillis();
	    }
	    if((n >= trip) || (ctx.freeslots(ctx.maininv()) <= KEEPFREE)) {
		ctx.stopaction();
		break;
	    }
	    /* Nothing for a while and not walking or working: stopped (out, drinking, refused). */
	    if((System.currentTimeMillis() - last > 6000) && !ctx.busy())
		break;
	    ctx.sleep(200);
	}
	ctx.sleep(1500);
	return(newstones(ctx, before, kind));
    }

    /* Dug items that aren't stone (snow): never stored. */
    static boolean junk(String nm) {
	if(nm == null)
	    return(false);
	String s = Inv.shortname(nm);
	for(String j : GameFacts.list("item.dig.drop"))
	    if(s.equalsIgnoreCase(j)) return(true);
	return(false);
    }

    /* Drops every carried item that isn't stone but came from digging. Returns how many. */
    static int dropjunk(BotContext ctx) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(junk(BotContext.itemname(w))) {
		ctx.drop(w);
		ctx.sleep(150);
		n++;
	    }
	}
	return(n);
    }

    /* Stone units that came since before (stacks counted by what is in them). */
    static int newstones(BotContext ctx, Set<WItem> before, String kind) {
	int n = 0, b = 0;
	for(WItem w : before) {
	    if(isstone(BotContext.itemname(w), kind) && (w.parent == ctx.maininv()))
		b += Math.max(1, BotContext.units(w));
	}
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(isstone(BotContext.itemname(w), kind))
		n += Math.max(1, BotContext.units(w));
	}
	return(Math.max(0, n - b));
    }

    /* The kind of stone that came since before (the most of), or null. */
    static String gotkind(BotContext ctx, Set<WItem> before) {
	Map<String, Integer> c = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && !before.contains(w) && isstone(nm, ""))
		c.merge(Inv.shortname(nm), Math.max(1, BotContext.units(w)), Integer::sum);
	}
	String best = null;
	for(Map.Entry<String, Integer> e : c.entrySet())
	    if((best == null) || (e.getValue() > c.get(best))) best = e.getKey();
	return(best);
    }

    /* Stone units carried. */
    static int carried(BotContext ctx, String kind) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(isstone(BotContext.itemname(w), kind)) n += Math.max(1, BotContext.units(w));
	return(n);
    }

    /* Stores every carried stone where stone goes. Returns -1, or how many an order to fill the storage found no room for. */
    static int store(BotContext ctx, String kind) throws Exception {
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(isstone(nm, ""))
		names.add(nm);
	}
	if(names.isEmpty())
	    return(-1);
	ctx.note("Storing the stone");
	Stockpiles.outofroom = false;
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
	int left = carried(ctx, "");
	if((left > 0) && PileRoom.leftover(ctx, "Stone", left))
	    return(left);
	if(left > 0)
	    throw(new IllegalStateException(left + " stone couldn't be stored: give an area stone in its Put list (double-click a stone there for Any stone; allow stockpiles with the badge)"));
	return(-1);
    }

    /* Order runs: how many more stones the stone storage takes (see PileRoom). */
    static int room(BotContext ctx, String kind) {
	List<String> names = new ArrayList<>();
	for(String k : Ledger.items().keySet())
	    if(isstone(k, kind)) names.add(k);
	if(names.isEmpty())
	    names.add("gfx/invobjs/" + (kind.isEmpty() ? "granite" : kind));
	int load = Math.max(0, ctx.freeslots(ctx.maininv()) - KEEPFREE) * 3;
	return(PileRoom.room(ctx, "Stone", names, GameFacts.s("obj.stonepile"), load));
    }

    /*
     * Which tile to dig: one known to give the stone wanted (any stone: any
     * known to give some), nearest first; else one not tried yet. Not the ones
     * that gave nothing this run.
     */
    static Coord picktile(BotContext ctx, Areas.Area da, Area tiles, String kind, Set<Coord> empty) {
	Map<Coord, String> known = learned(da, tiles);
	Coord2d me = ctx.mypos();
	Coord best = null, untried = null;
	double bd = Double.MAX_VALUE, ud = Double.MAX_VALUE;
	for(int y = tiles.ul.y; y < tiles.br.y; y++) {
	    for(int x = tiles.ul.x; x < tiles.br.x; x++) {
		Coord tc = Coord.of(x, y);
		if(!tiles.contains(tc) || empty.contains(tc))
		    continue;
		double d = (me == null) ? 0 : me.dist(BotContext.tilecenter(tc));
		String k = known.get(tc);
		if(k == null) {
		    if(d < ud) {ud = d; untried = tc;}
		} else if(!k.isEmpty() && (kind.isEmpty() || k.equals(kind))) {
		    if(d < bd) {bd = d; best = tc;}
		}
	    }
	}
	return((best != null) ? best : untried);
    }

    /* Learned tiles of area da: tile -> stone it gave ("" = none). Kept by area and tile within it. */
    static Map<Coord, String> learned(Areas.Area da, Area tiles) {
	Map<Coord, String> ret = new HashMap<>();
	for(String ln : Store.read(TILES)) {
	    String[] p = ln.split("\t", -1);
	    if((p.length < 4) || !p[0].equals(Integer.toString(da.id)))
		continue;
	    try {
		ret.put(tiles.ul.add(Integer.parseInt(p[1]), Integer.parseInt(p[2])), p[3]);
	    } catch(NumberFormatException e) {
	    }
	}
	return(ret);
    }

    static synchronized void learn(Areas.Area da, Area tiles, Coord t, String stone) {
	Coord o = t.sub(tiles.ul);
	String key = da.id + "\t" + o.x + "\t" + o.y + "\t";
	List<String> lines = new ArrayList<>();
	for(String ln : Store.read(TILES))
	    if(!ln.startsWith(key)) lines.add(ln);
	lines.add(key + stone);
	Store.write(TILES, lines);
    }

    /* The named Stone digging area, else the nearest one. */
    /* With a kind and no name: the nearest area set to that stone, else the nearest set to none. */
    static Areas.Area digarea(BotContext ctx, String name, String kind) {
	if(name.isEmpty() && !kind.isEmpty()) {
	    for(boolean exact : new boolean[] {true, false}) {
		Set<Integer> ids = new LinkedHashSet<>();
		for(Areas.Area a : ctx.areas.all()) {
		    String k = a.has(ROLE, null) ? Paving.stoneof(a, ROLE) : null;
		    if((k != null) && (exact ? k.equals(kind) : k.isEmpty()))
			ids.add(a.id);
		}
		if(!ids.isEmpty())
		    return(Storing.nearest(ctx, ids));
	    }
	}
	return(digarea(ctx, name));
    }

    static Areas.Area digarea(BotContext ctx, String name) {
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
	    throw(new IllegalStateException("No area has the Stone digging role (Bots > Areas)"));
	return(Storing.nearest(ctx, ids));
    }

    /* "Granite", "any" -> "granite" or "" for any. */
    static String stonename(String s) {
	String w = s.trim().toLowerCase().replace(" ", "");
	return((w.equals("any") || w.equals("anystone")) ? "" : w);
    }

    /* A stone (goes into stone piles); with a kind, only that one. */
    static boolean isstone(String nm, String kind) {
	if((nm == null) || junk(nm))
	    return(false);
	if(!kind.isEmpty())
	    return(Inv.shortname(nm).equalsIgnoreCase(kind));
	return(Areas.matchpat(Areas.PILEGROUP + Inv.shortname(GameFacts.s("obj.stonepile")), nm));
    }

    static boolean ispickaxe(String res) {return(Felling.ispickaxe(res));}

}
