package haven.bot;

import haven.*;
import java.util.*;

/*
 * Equip sets, per character, in equipsets-CHR.txt:
 *   number TAB name TAB item 1 resource TAB its name TAB item 2 resource TAB its name
 */
public class EquipSets {
    public static final int SETS = 6, ITEMS = 2;

    public static class Set {
	public String name;
	public final String[] res = new String[ITEMS], title = new String[ITEMS];

	public Set(String name) {this.name = name;}

	public boolean empty() {
	    for(String r : res) {
		if(r != null)
		    return(false);
	    }
	    return(true);
	}
    }

    private static String file(String chr) {
	return("equipsets-" + chr.replaceAll("[^A-Za-z0-9_-]", "_") + ".txt");
    }

    private static String nn(String s) {return((s == null) ? "" : s);}
    private static String en(String s) {return(((s == null) || s.isEmpty()) ? null : s);}

    public static Set[] load(String chr) {
	Set[] ret = new Set[SETS];
	for(int i = 0; i < SETS; i++)
	    ret[i] = new Set("Set " + (i + 1));
	for(String ln : Store.read(file(chr))) {
	    String[] p = ln.split("\t", -1);
	    try {
		int i = Integer.parseInt(p[0]);
		if((i < 0) || (i >= SETS) || (p.length < 2))
		    continue;
		if(!p[1].isEmpty())
		    ret[i].name = p[1];
		for(int k = 0; k < ITEMS; k++) {
		    if(p.length > 3 + (k * 2)) {
			ret[i].res[k] = en(p[2 + (k * 2)]);
			ret[i].title[k] = en(p[3 + (k * 2)]);
		    }
		}
	    } catch(NumberFormatException e) {
	    }
	}
	return(ret);
    }

    public static void save(String chr, Set[] sets) {
	List<String> out = new ArrayList<>();
	for(int i = 0; i < sets.length; i++) {
	    StringBuilder b = new StringBuilder();
	    b.append(i).append('\t').append(nn(sets[i].name).replace('\t', ' '));
	    for(int k = 0; k < ITEMS; k++)
		b.append('\t').append(nn(sets[i].res[k])).append('\t').append(nn(sets[i].title[k]).replace('\t', ' '));
	    out.add(b.toString());
	}
	Store.write(file(chr), out);
    }

    /* The character's own equipment (not another player's being looked at). */
    public static Equipory own(GameUI gui) {
	for(Equipory e : gui.children(Equipory.class)) {
	    if(e.parent instanceof GameUI.Hidewnd)
		return(e);
	}
	return(null);
    }

    private static String resname(WItem w) {
	try {
	    return(w.item.resource().name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /* Everything held by worn things (the belt, a quiver, bags), then the main inventory: for counting what the character has. */
    public static List<Inventory> carried(BotContext ctx) {
	List<Inventory> ret = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(GItem.ContentsWindow cw : ctx.gui.children(GItem.ContentsWindow.class)) {
		if((cw.inv instanceof Inventory) && (cw.cont.getparent(Equipory.class) != null))
		    ret.add((Inventory)cw.inv);
	    }
	}
	if(ctx.gui.maininv != null)
	    ret.add(ctx.gui.maininv);
	return(ret);
    }

    /* The Belt equipment slot (Equipory.ecoords 5). */
    public static final int BELT = 5;

    /*
     * The belt's inventory: what the item worn in the Belt slot holds, or null with no belt on.
     * Owner: the belt is that one slot; other worn containers are for one kind of item (a quiver
     * only takes arrows) and are never used for tools.
     */
    public static Inventory belt(BotContext ctx) {
	Equipory equ = own(ctx.gui);
	if(equ == null)
	    return(null);
	synchronized(ctx.ui) {
	    GItem b = null;
	    for(WItem w : equ.children(WItem.class)) {
		if(equ.epat(w.c) == BELT) {
		    b = w.item;
		    break;
		}
	    }
	    if(b == null)
		return(null);
	    for(GItem.ContentsWindow cw : ctx.gui.children(GItem.ContentsWindow.class)) {
		if((cw.cont == b) && (cw.inv instanceof Inventory))
		    return((Inventory)cw.inv);
	    }
	}
	return(null);
    }

    /* Where tools are kept and looked for: the belt first, then the main inventory. */
    public static List<Inventory> stowed(BotContext ctx) {
	List<Inventory> ret = new ArrayList<>();
	Inventory b = belt(ctx);
	if(b != null)
	    ret.add(b);
	if((ctx.gui.maininv != null) && (ctx.gui.maininv != b))
	    ret.add(ctx.gui.maininv);
	return(ret);
    }

    /* How many of each kind (short name) are worn, in the belt and bags, in the inventory and on the cursor. */
    public static Map<String, Integer> owned(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	List<WItem> all = new ArrayList<>();
	for(Inventory inv : carried(ctx))
	    all.addAll(ctx.items(inv));
	Equipory equ = own(ctx.gui);
	if(equ != null) {
	    synchronized(ctx.ui) {
		all.addAll(equ.children(WItem.class));
	    }
	}
	if(ctx.gui.vhand != null)
	    all.add(ctx.gui.vhand);
	for(WItem w : all) {
	    String nm = resname(w);
	    if(nm != null)
		ret.merge(Inv.shortname(nm), 1, Integer::sum);
	}
	return(ret);
    }

    private static GItem held(BotContext ctx) {
	WItem v = ctx.gui.vhand;
	return((v == null) ? null : v.item);
    }

    private static boolean settled(BotContext ctx) {
	return(ctx.holding() == (held(ctx) != null));
    }

    private static java.util.Set<GItem> wornitems(BotContext ctx, Equipory equ) {
	java.util.Set<GItem> ret = new HashSet<>();
	synchronized(ctx.ui) {
	    for(WItem w : equ.children(WItem.class))
		ret.add(w.item);
	}
	return(ret);
    }

    /*
     * After putting h on: if a worn item came off, it reaches the cursor in a later message than the
     * one that takes h off it. Waits for it, so it isn't left on the cursor.
     */
    private static void awaitswapped(BotContext ctx, Equipory equ, java.util.Set<GItem> before, GItem h) {
	/* The new item shows in the equipment first, then it is known what left. */
	ctx.waitfor(() -> !before.containsAll(wornitems(ctx, equ)), 3000);
	if(wornitems(ctx, equ).containsAll(before))
	    return;
	ctx.waitfor(() -> ctx.holding() && (held(ctx) != null) && (held(ctx) != h), 3000);
    }

    /* Starts putting set number i on. */
    public static void equip(GameUI gui, int i) {
	Set[] sets = load(gui.chrid);
	if((i < 0) || (i >= sets.length))
	    return;
	Set set = sets[i];
	if(set.empty()) {
	    gui.ui.msg(set.name + " has no items yet (Options > Custom settings > Items > Equip sets).");
	    return;
	}
	BotManager.get(gui).quick("Equip", ctx -> run(ctx, set));
    }

    /* The worn item whose resource name isit takes, or null. */
    public static WItem worn(BotContext ctx, java.util.function.Predicate<String> isit) {
	Equipory equ = own(ctx.gui);
	if(equ == null)
	    return(null);
	synchronized(ctx.ui) {
	    for(WItem w : equ.children(WItem.class)) {
		String r = resname(w);
		if((r != null) && isit.test(r))
		    return(w);
	    }
	}
	return(null);
    }

    /*
     * Puts on an item isit takes, from the belt or the main inventory, unless
     * one is worn already. What it replaces goes into the square it came from.
     * Returns null when worn, else why not.
     */
    public static String wear(BotContext ctx, java.util.function.Predicate<String> isit, String title) {
	if((worn(ctx, isit) != null) && others(ctx, isit).isEmpty())
	    return(null);
	/* No drinking in the middle of a swap: the tool would be left on the cursor. */
	try(AutoCloseable h = Needs.hold()) {
	    return(wear0(ctx, isit, title));
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
    }

    /*
     * wear, freeing one hand only, so what the other holds (a sack) stays on. The hand freed is one
     * whose item keep doesn't take, if there is one. The carried one of best quality is put on.
     * A tool that won't go on beside the other hand's item gets both hands, as wear does.
     */
    public static String wearone(BotContext ctx, java.util.function.Predicate<String> isit, java.util.function.Predicate<String> keep, String title) {
	return(wearone(ctx, isit, keep, title, false));
    }

    /* wearone; with another, one more is put on even when one is worn (a second sack). */
    public static String wearone(BotContext ctx, java.util.function.Predicate<String> isit, java.util.function.Predicate<String> keep, String title, boolean another) {
	if(!another && (worn(ctx, isit) != null))
	    return(null);
	try(AutoCloseable h = Needs.hold()) {
	    String err = wearone0(ctx, isit, keep, title);
	    if((err != null) || another || (worn(ctx, isit) != null))
		return(err);
	    return(wear0(ctx, isit, title));
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
    }

    private static String wearone0(BotContext ctx, java.util.function.Predicate<String> isit, java.util.function.Predicate<String> keep, String title) {
	Equipory equ = own(ctx.gui);
	if(equ == null)
	    return("the equipment is not loaded yet");
	if(ctx.holding())
	    ctx.putback();
	WItem src = null;
	Inventory from = null;
	for(Inventory inv : stowed(ctx)) {
	    for(WItem w : ctx.items(inv)) {
		String r = resname(w);
		if((r != null) && isit.test(r) && ((src == null) || (BotContext.q(w) > BotContext.q(src)))) {
		    src = w;
		    from = inv;
		}
	    }
	}
	if(src == null)
	    return("no " + title + " worn, on the belt or in the inventory");
	List<GItem> in = others(ctx, isit);
	if(handsfull(ctx, equ)) {
	    GItem off = in.get(in.size() - 1);
	    for(GItem g : in) {
		String r = resname(g);
		if((r != null) && !keep.test(r)) {
		    off = g;
		    break;
		}
	    }
	    String err = takeoff(ctx, off);
	    if(err != null)
		return(err);
	}
	return(puton(ctx, equ, src, from, isit, title));
    }

    private static String resname(GItem g) {
	try {
	    return(g.resource().name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /* Both hand slots hold something. */
    private static boolean handsfull(BotContext ctx, Equipory equ) {
	int n = 0;
	synchronized(ctx.ui) {
	    for(WItem w : equ.children(WItem.class)) {
		int ep = equ.epat(w.c);
		if((ep == HANDS[0]) || (ep == HANDS[1]))
		    n++;
	    }
	}
	return(n >= 2);
    }

    /* Resource names of what the hands hold, one entry per item (a two-handed one once). */
    public static List<String> inhands(BotContext ctx) {
	List<String> ret = new ArrayList<>();
	for(GItem g : others(ctx, r -> false)) {
	    String r = resname(g);
	    if(r != null)
		ret.add(r);
	}
	return(ret);
    }

    /* Takes g out of the hand, into the belt, else the inventory. */
    /* A traveller's sack (fact item.travsack). */
    public static boolean issack(String res) {
	return((res != null) && res.endsWith("/" + GameFacts.s("item.travsack")));
    }

    /* How many sacks the hands hold. */
    public static int sacksworn(BotContext ctx) {
	int n = 0;
	for(String r : inhands(ctx)) {
	    if(issack(r))
		n++;
	}
	return(n);
    }

    /* The squares an item takes in an inventory: upper left and size. */
    private static Coord[] squares(WItem w) {
	Coord ul = w.c.sub(1, 1).div(Inventory.sqsz);
	Coord sz = w.sz.add(Inventory.sqsz).sub(1, 1).div(Inventory.sqsz);
	return(new Coord[] {ul, sz});
    }

    /*
     * Makes ready to take n sacks off: each worn sack adds a column and a row to the inventory, and
     * what lies there falls to the ground when it comes off. Items there are moved into the rest
     * of the inventory where they fit. True when nothing lies in the last n columns and rows.
     */
    public static boolean clearsacks(BotContext ctx, int n) {
	Inventory inv = ctx.maininv();
	if(inv == null)
	    return(false);
	for(int tries = 0; tries < 60; tries++) {
	    ctx.check();
	    int w = inv.isz.x - n, h = inv.isz.y - n;
	    if((w <= 0) || (h <= 0))
		return(false);
	    boolean[][] used = new boolean[w][h];
	    WItem out = null;
	    for(WItem it : ctx.items(inv)) {
		Coord[] q = squares(it);
		if((q[0].x + q[1].x > w) || (q[0].y + q[1].y > h)) {
		    if(out == null)
			out = it;
		    continue;
		}
		for(int x = q[0].x; x < q[0].x + q[1].x; x++) {
		    for(int y = q[0].y; y < q[0].y + q[1].y; y++) {
			if((x >= 0) && (y >= 0))
			    used[x][y] = true;
		    }
		}
	    }
	    if(out == null)
		return(true);
	    Coord sz = squares(out)[1], to = null;
	    for(int y = 0; (to == null) && (y + sz.y <= h); y++) {
		for(int x = 0; (to == null) && (x + sz.x <= w); x++) {
		    boolean free = true;
		    for(int dx = 0; free && (dx < sz.x); dx++) {
			for(int dy = 0; free && (dy < sz.y); dy++)
			    free = !used[x + dx][y + dy];
		    }
		    if(free)
			to = Coord.of(x, y);
		}
	    }
	    if(to == null)
		return(false);
	    try(AutoCloseable hold = Needs.hold()) {
		ctx.take(out);
		if(!ctx.waitfor(ctx::holding, 3000))
		    return(false);
		ctx.putheld(inv, to);
		if(!ctx.waitfor(() -> !ctx.holding(), 3000)) {
		    ctx.putback();
		    return(false);
		}
	    } catch(RuntimeException e) {
		throw(e);
	    } catch(Exception e) {
		throw(new RuntimeException(e));
	    }
	}
	return(false);
    }

    private static String takeoff(BotContext ctx, GItem g) {
	ctx.check();
	String nm = Inv.shortname(resname(g));
	/* A sack with items in its squares would drop them: they are moved first, else it stays on. */
	if(issack(resname(g)) && !clearsacks(ctx, sacksworn(ctx)))
	    return("the inventory has items in the squares the " + nm + " adds, and no room for them elsewhere");
	/* Something else still held (a board off a sawn log) would be swapped into the hand slot by the take. */
	if(ctx.holding() && !ctx.emptyhand(null))
	    return("something else is held on the cursor and can't be put down");
	ctx.take(g);
	/* On the cursor the item is a new widget: only that something is held can be checked. */
	if(!ctx.waitfor(() -> ctx.holding() && (held(ctx) != null), 3000))
	    return("couldn't take the " + nm + " out of the hand");
	if(!tobelt(ctx)) {
	    ctx.putback();
	    if(!ctx.waitfor(() -> !ctx.holding(), 3000))
		return("no room in the belt or the inventory for the " + nm);
	}
	return(null);
    }

    /* The hand slots (Equipory.ecoords 6 and 7); a two-handed tool shows in both. */
    public static final int[] HANDS = {6, 7};

    /* What the hands hold other than an item isit takes. */
    private static List<GItem> others(BotContext ctx, java.util.function.Predicate<String> isit) {
	List<GItem> ret = new ArrayList<>();
	Equipory equ = own(ctx.gui);
	if(equ == null)
	    return(ret);
	synchronized(ctx.ui) {
	    for(WItem w : equ.children(WItem.class)) {
		int ep = equ.epat(w.c);
		if((ep != HANDS[0]) && (ep != HANDS[1]))
		    continue;
		String r = resname(w);
		if(((r == null) || !isit.test(r)) && !ret.contains(w.item))
		    ret.add(w.item);
	    }
	}
	return(ret);
    }

    /*
     * Takes everything else out of the hands first, into the belt, else the inventory (owner: one tool
     * in the hands at a time, so a two-handed one always fits).
     */
    private static String emptyhands(BotContext ctx, java.util.function.Predicate<String> isit) {
	/* A menu left open (a right-click that got no answer) makes the game ignore clicks on items. */
	ctx.closemenu();
	for(GItem g : others(ctx, isit)) {
	    String err = takeoff(ctx, g);
	    if(err != null)
		return(err);
	}
	return(null);
    }

    /* Both hands emptied into the belt, else the inventory. Null when done, else why not. */
    public static String freehands(BotContext ctx) {
	if(own(ctx.gui) == null)
	    return("the equipment is not loaded yet");
	if(ctx.holding() && !ctx.putback())
	    return("something is held on the cursor and can't be put down");
	return(emptyhands(ctx, r -> false));
    }

    /* The item in a hand slot whose resource isit takes, or null. */
    public static GItem inhand(BotContext ctx, java.util.function.Predicate<String> isit) {
	Equipory equ = own(ctx.gui);
	if(equ == null)
	    return(null);
	synchronized(ctx.ui) {
	    for(WItem w : equ.children(WItem.class)) {
		int ep = equ.epat(w.c);
		if((ep != HANDS[0]) && (ep != HANDS[1]))
		    continue;
		String r = resname(w);
		if((r != null) && isit.test(r))
		    return(w.item);
	    }
	}
	return(null);
    }

    private static String wear0(BotContext ctx, java.util.function.Predicate<String> isit, String title) {
	Equipory equ = own(ctx.gui);
	if(equ == null)
	    return("the equipment is not loaded yet");
	if(ctx.holding())
	    ctx.putback();
	String err = emptyhands(ctx, isit);
	if(err != null)
	    return(err);
	if(worn(ctx, isit) != null)
	    return(null);
	WItem src = null;
	Inventory from = null;
	for(Inventory inv : stowed(ctx)) {
	    for(WItem w : ctx.items(inv)) {
		String r = resname(w);
		if((r != null) && isit.test(r)) {
		    src = w;
		    from = inv;
		    break;
		}
	    }
	    if(src != null)
		break;
	}
	if(src == null)
	    return("no " + title + " worn, on the belt or in the inventory");
	return(puton(ctx, equ, src, from, isit, title));
    }

    /* Puts carried item src (from inventory from) on. What it replaces goes back as wear0 says. */
    private static String puton(BotContext ctx, Equipory equ, WItem src, Inventory from, java.util.function.Predicate<String> isit, String title) {
	Coord sq = src.c.sub(1, 1).div(Inventory.sqsz);
	ctx.note("Putting on the %s", title);
	ctx.take(src);
	if(!ctx.waitfor(() -> ctx.holding() && (held(ctx) != null), 3000))
	    return("couldn't pick up the " + title);
	GItem h = held(ctx);
	java.util.Set<GItem> before = wornitems(ctx, equ);
	synchronized(ctx.ui) {equ.wdgmsg("drop", -1);}
	if(!ctx.waitfor(() -> settled(ctx) && (held(ctx) != h), 3000)) {
	    ctx.putheld(from, sq);
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    return("the game wouldn't put the " + title + " on");
	}
	awaitswapped(ctx, equ, before, h);
	/* The tool taken off goes into the square the new one left when that was the belt (seen: a swap
	 * there is one click), into a free belt square when the new one came from the inventory (owner:
	 * tools always go back to the belt), and only then into the inventory square it left. */
	if(ctx.holding() && (from != ctx.gui.maininv)) {
	    ctx.putheld(from, sq);
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	}
	if(ctx.holding())
	    tobelt(ctx);
	if(ctx.holding()) {
	    ctx.putheld(from, sq);
	    if(!ctx.waitfor(() -> !ctx.holding(), 3000))
		ctx.putback();
	}
	return((worn(ctx, isit) != null) ? null : ("the " + title + " didn't stay on"));
    }

    /* Room to take a tool out of the hands: a free square in the belt, else room in the inventory. */
    public static boolean swaproom(BotContext ctx) {
	Inventory main = ctx.gui.maininv;
	for(Inventory i : stowed(ctx)) {
	    if((i != main) && (ctx.freeslot(i) != null))
		return(true);
	}
	return((ctx.fitcount(main, Coord.of(1, 4)) > 0) || (ctx.fitcount(main, Coord.of(2, 2)) > 0));
    }

    /* Puts the held item into a free square of the belt. True when it went. */
    private static boolean tobelt(BotContext ctx) {
	Inventory main = ctx.gui.maininv;
	for(Inventory i : stowed(ctx)) {
	    if(i == main)
		continue;
	    Coord fs = ctx.freeslot(i);
	    if(fs == null)
		continue;
	    ctx.putheld(i, fs);
	    if(ctx.waitfor(() -> !ctx.holding(), 3000))
		return(true);
	}
	return(false);
    }

    /*
     * Makes sure an item isit takes is worn or in the belt: one in the main
     * inventory is moved into the belt. Returns null
     * when it is there, else why not.
     */
    public static String inbelt(BotContext ctx, java.util.function.Predicate<String> isit, String title) {
	if(worn(ctx, isit) != null)
	    return(null);
	List<Inventory> inv = stowed(ctx);
	Inventory main = ctx.gui.maininv;
	for(Inventory i : inv) {
	    if(i == main)
		continue;
	    for(WItem w : ctx.items(i)) {
		String r = resname(w);
		if((r != null) && isit.test(r))
		    return(null);
	    }
	}
	WItem src = null;
	for(WItem w : ctx.items(main)) {
	    String r = resname(w);
	    if((r != null) && isit.test(r)) {
		src = w;
		break;
	    }
	}
	if(src == null)
	    return("no " + title + " in the hands, belt or inventory");
	for(Inventory i : inv) {
	    if(i == main)
		continue;
	    Coord fs = ctx.freeslot(i);
	    if(fs == null)
		continue;
	    if(ctx.holding())
		ctx.putback();
	    ctx.note("Putting the %s in the belt", title);
	    ctx.take(src);
	    if(!ctx.waitfor(() -> ctx.holding() && (held(ctx) != null), 3000))
		return("couldn't pick up the " + title);
	    ctx.putheld(i, fs);
	    if(ctx.waitfor(() -> !ctx.holding(), 3000))
		return(null);
	    ctx.putback();
	    return("the belt wouldn't take the " + title);
	}
	return("the " + title + " is in the inventory and " + ((belt(ctx) == null) ? "no belt is on" : "the belt has no free square"));
    }

    /*
     * Moves every item isit takes out of the hands and the belt into the main
     * inventory. Owner: a scythe on the belt is put on by itself at Harvest, and one in the hands
     * harvests 3 rows; in the main inventory it stays put. moved gets {from the hands, from the belt}.
     * Null when none is left in the hands or belt, else why not.
     */
    public static String toinv(BotContext ctx, java.util.function.Predicate<String> isit, String title, int[] moved) {
	ctx.closemenu();
	if(ctx.holding())
	    ctx.putback();
	Inventory main = ctx.gui.maininv;
	for(int round = 0; round < 6; round++) {
	    ctx.check();
	    WItem src = null;
	    boolean hand = false;
	    Equipory equ = own(ctx.gui);
	    if(equ != null) {
		synchronized(ctx.ui) {
		    for(WItem w : equ.children(WItem.class)) {
			int ep = equ.epat(w.c);
			String r = resname(w);
			if(((ep == HANDS[0]) || (ep == HANDS[1])) && (r != null) && isit.test(r)) {
			    src = w;
			    hand = true;
			    break;
			}
		    }
		}
	    }
	    if(src == null) {
		for(Inventory i : stowed(ctx)) {
		    if(i == main)
			continue;
		    for(WItem w : ctx.items(i)) {
			String r = resname(w);
			if((r != null) && isit.test(r)) {
			    src = w;
			    break;
			}
		    }
		    if(src != null)
			break;
		}
	    }
	    if(src == null)
		return(null);
	    Coord sq = ctx.fitslot(main, BotContext.itemsize(src));
	    if(sq == null)
		return("no room in the inventory for the " + title);
	    ctx.note("Moving the %s from the %s into the inventory", title, hand ? "hands" : "belt");
	    ctx.take(src.item);
	    if(!ctx.waitfor(() -> ctx.holding() && (held(ctx) != null), 3000))
		return("couldn't pick up the " + title);
	    ctx.putheld(main, sq);
	    if(!ctx.waitfor(() -> !ctx.holding(), 3000)) {
		ctx.putback();
		return("the inventory wouldn't take the " + title);
	    }
	    moved[hand ? 0 : 1]++;
	}
	return("the " + title + " kept coming back");
    }

    public static void run(BotContext ctx, Set set) {
	GameUI gui = ctx.gui;
	if(ctx.holding()) {
	    gui.ui.msg("Equip: put down the item on the cursor first.");
	    return;
	}
	Equipory equ = own(gui);
	if(equ == null) {
	    gui.ui.msg("Equip: the equipment is not loaded yet.");
	    return;
	}
	/* What is already worn, so a set asking for two of a thing counts both. */
	Map<String, Integer> worn = new HashMap<>();
	synchronized(ctx.ui) {
	    java.util.Set<GItem> seen = new HashSet<>();
	    for(WItem w : equ.children(WItem.class)) {
		String r = resname(w);
		if((r != null) && seen.add(w.item))
		    worn.merge(r, 1, Integer::sum);
	    }
	}
	int put = 0;
	List<String> missing = new ArrayList<>();
	for(int k = 0; k < ITEMS; k++) {
	    String want = set.res[k];
	    if(want == null)
		continue;
	    String title = (set.title[k] != null) ? set.title[k] : want;
	    if(worn.getOrDefault(want, 0) > 0) {
		worn.merge(want, -1, Integer::sum);
		continue;
	    }
	    WItem src = null;
	    Inventory from = null;
	    for(Inventory inv : stowed(ctx)) {
		for(WItem w : ctx.items(inv)) {
		    if(want.equals(resname(w))) {
			src = w;
			from = inv;
			break;
		    }
		}
		if(src != null)
		    break;
	    }
	    if(src == null) {
		missing.add(title);
		continue;
	    }
	    Coord sq = src.c.sub(1, 1).div(Inventory.sqsz);
	    ctx.note("Equip: putting on %s", title);
	    ctx.take(src);
	    if(!ctx.waitfor(() -> ctx.holding() && (held(ctx) != null), 3000)) {
		gui.ui.msg("Equip: could not pick up " + title + ".");
		return;
	    }
	    GItem h = held(ctx);
	    java.util.Set<GItem> before = wornitems(ctx, equ);
	    synchronized(ctx.ui) {equ.wdgmsg("drop", -1);}
	    if(!ctx.waitfor(() -> settled(ctx) && (held(ctx) != h), 3000)) {
		/* The game would not put it on: back where it was. */
		ctx.putheld(from, sq);
		ctx.waitfor(() -> !ctx.holding(), 3000);
		gui.ui.msg("Equip: " + title + " could not be put on.");
		return;
	    }
	    put++;
	    awaitswapped(ctx, equ, before, h);
	    if(ctx.holding()) {
		/* What it replaced is on the cursor: into the square just emptied, else any free one. */
		ctx.putheld(from, sq);
		if(!ctx.waitfor(() -> settled(ctx) && !ctx.holding(), 3000)) {
		    for(Inventory inv : stowed(ctx)) {
			Coord fs = ctx.freeslot(inv);
			if(fs == null)
			    continue;
			ctx.putheld(inv, fs);
			if(ctx.waitfor(() -> settled(ctx) && !ctx.holding(), 3000))
			    break;
		    }
		    if(ctx.holding()) {
			gui.ui.msg("Equip: no room for what was taken off; it is on the cursor.");
			return;
		    }
		}
	    }
	}
	if(!missing.isEmpty())
	    gui.ui.msg(set.name + ": not in the belt or inventory: " + String.join(", ", missing) + ".");
	else if(put == 0)
	    gui.ui.msg(set.name + " is already on.");
	else
	    gui.ui.msg(set.name + " equipped.");
    }
}
