package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * selftest only= pause=3 area=
 * Runs feature checks on a test character, PASS/FAIL/SKIP each. Report in
 * selftest.txt.
 */
public class SelfTestBot extends Bot {
    private BotContext ctx;
    private GameUI gui;
    private long pause, t0;
    private String[] only;
    private Areas.Area zone;
    private final List<String> report = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();
    private int pass = 0, fail = 0, skip = 0;

    private static class Skip extends RuntimeException {
	Skip(String why) {super(why);}
    }
    private static class Fail extends RuntimeException {
	Fail(String why) {super(why);}
    }
    private interface Check {
	String run() throws Exception;
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	this.ctx = ctx;
	this.gui = ctx.gui;
	this.pause = Math.max(0, Math.min(30, Integer.parseInt(arg(args, "pause", "3")))) * 1000L;
	String o = arg(args, "only", "").trim().toLowerCase();
	this.only = o.isEmpty() ? null : o.split("\\s*,\\s*");
	this.t0 = System.currentTimeMillis();
	String an = arg(args, "area", "");
	if(!an.isEmpty()) {
	    zone = ctx.areas.byname(an);
	    if(zone == null)
		throw(new IllegalStateException("No area named " + an));
	} else {
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("selftest", null)) {
		    zone = z;
		    break;
		}
	    }
	}
	if(ctx.holding())
	    throw(new IllegalStateException("There is an item on the cursor; put it down first"));
	Map<String, Integer> carried = count(gui.maininv);

	test("Settings tabs", this::settings);
	test("HUD pieces", this::hud);
	test("Sort button on the inventory", this::sortbutton);
	test("Sort the inventory", () -> sort(gui.maininv, "inventory"));
	test("Sort a container", this::sortcontainer);
	test("Container windows beside each other", this::spread);
	test("Looks learned from opening a container", this::looks);
	test("Study time and progress on items", this::labels);
	test("Quick slots", this::quickslots);
	test("Equip set", this::equip);
	test("Item drop protection", this::dropguard);
	test("World overlays", this::overlays);
	test("Herd roster read and ranked", this::herd);
	test("Herd unique names", this::herdnames);
	test("Stockpile path strip and count word", this::pilereach);
	test("Fixed objects for the new approach", this::fixedkinds);
	test("Tile addresses for the quality records", this::tileaddr);
	test("Footprint fitted from stop distances", this::footprintfit);
	test("Tree farm grid", this::treegrid);
	test("Log stacking spots", this::logstack);
	test("Compost worm setting", this::wormsetting);
	test("Tree seed options", this::treeseedopts);
	test("Tree farm logs setting", this::treelogs);
	test("Clearing side and the sides tried", this::clearside);
	test("Large areas in sections", this::sections);
	test("Landscaping: ground to fill", this::lowground);
	test("Paving: rectangles of tiles to do", this::paverects);
	test("Boards wood from the menu", this::boardwood);
	test("Blocks: names and group", this::blocknames);
	test("Branches: blocks taken on a trip", this::branchload);
	test("Open side and logs across", this::openside);
	test("Arrival waypoint kept with the area", this::arrival);
	test("Best in chests plan", this::keepbest);
	test("Combining loose items: when it frees a square", this::stackup);
	test("Field link and fill settings", this::fieldlinks);
	test("Farm all fields: ripeness choices", this::farmall);
	test("Item groups and building shares", this::groups);
	test("Danger: way round an animal within the band", this::keepaway);
	test("Nothing lost from the inventory", () -> {
		Map<String, Integer> now = count(gui.maininv);
		if(!now.equals(carried))
		    throw(new Fail("before: " + carried + "; after: " + now));
		return(total(now) + " item(s), the same as at the start");
	    });

	String sum = String.format("Self test: %d passed, %d failed, %d skipped%s (report in selftest.txt)",
				   pass, fail, skip, failed.isEmpty() ? "" : (" - failed: " + String.join("; ", failed)));
	List<String> out = new ArrayList<>();
	out.add("Self test, " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date()) + ", character " + gui.chrid);
	out.add("Times are from the start of the test.");
	out.add("");
	out.addAll(report);
	out.add("");
	out.add(sum);
	try {
	    java.nio.file.Files.write(Store.dir().resolve("selftest.txt"), out, java.nio.charset.StandardCharsets.UTF_8);
	} catch(java.io.IOException e) {
	    ctx.log("Could not write selftest.txt: %s", e.getMessage());
	}
	ctx.log("%s", sum);
	Notify.post("tests", Notify.titled("🧪", sum));
	if(fail > 0)
	    throw(new IllegalStateException(fail + " check(s) failed: " + String.join("; ", failed)));
    }

    /* Running one check */

    private String stamp() {
	long s = (System.currentTimeMillis() - t0) / 1000;
	return(String.format("%d:%02d", s / 60, s % 60));
    }

    private void test(String name, Check c) {
	if(only != null) {
	    boolean hit = false;
	    for(String w : only)
		hit |= name.toLowerCase().contains(w);
	    if(!hit)
		return;
	}
	ctx.check();
	String at = stamp();
	ctx.note("TEST start: %s", name);
	String res, detail;
	try {
	    detail = c.run();
	    res = "PASS";
	    pass++;
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(Skip e) {
	    res = "SKIP";
	    detail = e.getMessage();
	    skip++;
	} catch(Fail e) {
	    res = "FAIL";
	    detail = e.getMessage();
	    fail++;
	} catch(Exception e) {
	    e.printStackTrace(Debug.log);
	    res = "FAIL";
	    detail = "the check broke: " + e.getClass().getSimpleName() + ": " + e.getMessage();
	    fail++;
	}
	if(res.equals("FAIL"))
	    failed.add(name);
	/* Whatever happened: nothing left on the cursor, no menu open. */
	try {
	    FlowerMenu m = ctx.flowermenu();
	    if(m != null) {
		synchronized(ctx.ui) {m.wdgmsg("cl", -1);}
	    }
	    if(ctx.holding())
		ctx.putback();
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	}
	String line = String.format("%5s  %-4s  %s: %s", at, res, name, detail);
	report.add(line);
	ctx.log("TEST %s  %s: %s", res, name, detail);
	ctx.note("TEST %s: %s", res, name);
	ctx.sleep(400);
    }

    private void look() {
	ctx.sleep(pause);
    }

    /* Helpers */

    /* Units by item name in an inventory. */
    private Map<String, Integer> count(Inventory inv) {
	Map<String, Integer> ret = new TreeMap<>();
	if(!ctx.waitfor(() -> {
		    ret.clear();
		    synchronized(ctx.ui) {
			for(WItem w : ctx.items(inv))
			    ret.merge(InvSort.kind(w), BotContext.units(w), Integer::sum);
		    }
		    return(true);
		}, 5000))
	    throw(new Fail("the items' names did not load"));
	return(ret);
    }

    private static int total(Map<String, Integer> m) {
	int n = 0;
	for(int v : m.values())
	    n += v;
	return(n);
    }

    private static Coord square(WItem w) {
	return(w.c.sub(1, 1).div(Inventory.sqsz));
    }

    private static boolean single(WItem w) {
	Coord sz = BotContext.itemsize(w);
	return((sz.x == 1) && (sz.y == 1));
    }

    private GItem held() {
	WItem v = gui.vhand;
	return((v == null) ? null : v.item);
    }

    private boolean settled() {
	return(ctx.holding() == (held() != null));
    }

    /* The test containers, nearest first. */
    private List<Gob> containers() {
	java.util.function.Predicate<Gob> kind = BotContext.named(Storing.DEFCONTAINERS);
	List<Gob> ret;
	Coord2d me = ctx.mypos();
	if(zone != null) {
	    haven.Area tiles = ctx.arrive(zone);
	    ret = ctx.gobs(BotContext.inarea(tiles).and(kind));
	} else {
	    ret = ctx.gobs(kind.and(g -> (me != null) && (g.rc.dist(me) <= 15 * MCache.tilesz.x)));
	}
	if(me != null)
	    ret.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	return(ret);
    }

    private Inventory open(Gob g) {
	Inventory inv = ctx.opencontainer(g, 15000);
	if(inv == null)
	    throw(new Fail("the container (" + BotContext.resname(g) + ") did not open"));
	ctx.sleep(500);
	return(inv);
    }

    private static boolean onscreen(Widget w, Coord scr) {
	return((w.c.x + w.sz.x > 0) && (w.c.y + w.sz.y > 0) && (w.c.x < scr.x) && (w.c.y < scr.y));
    }

    /* The checks */

    /* Shares split as set (the extra to the first item), a group drops its members' lines, the groups window opens. */
    private String groups() {
	BuildGroups.Group g = new BuildGroups.Group("test", "test");
	g.items.put("a", 50);
	g.items.put("b", 50);
	Map<String, Integer> sp = BuildGroups.split(g, 25);
	if((sp.get("a") != 13) || (sp.get("b") != 12))
	    throw(new Fail("50/50 of 25 split as " + sp));
	List<String> l = new ArrayList<>(Arrays.asList("gfx/invobjs/board-larch|qmin10", "/board-", "gfx/invobjs/straw"));
	Areas.tidygroups(l);
	if(!l.equals(Arrays.asList("/board-", "gfx/invobjs/straw")))
	    throw(new Fail("a list with Any board kept " + l));
	synchronized(ctx.ui) {ItemGroupsWindow.open(gui);}
	ctx.sleep(Math.max(800, pause / 2));
	Window w = null;
	synchronized(ctx.ui) {
	    for(ItemGroupsWindow x : ctx.ui.root.children(ItemGroupsWindow.class))
		w = x;
	}
	if(w == null)
	    throw(new Fail("the Item groups window did not open"));
	ctx.closewindow(w);
	return(RecipeGroups.all().size() + " learned group(s), " + BuildGroups.all().size() + " building material(s)");
    }

    private String settings() {
	if(gui.opts == null)
	    throw(new Skip("no Options window"));
	synchronized(ctx.ui) {gui.opts.showcustom();}
	ctx.sleep(500);
	CustomSettings cs = null;
	synchronized(ctx.ui) {
	    for(CustomSettings c : gui.opts.children(CustomSettings.class)) {
		if(c.visible() && (c.parent != null) && c.parent.visible())
		    cs = c;
	    }
	}
	if(cs == null) {
	    synchronized(ctx.ui) {gui.opts.hide();}
	    throw(new Fail("Custom settings did not open (:view / the Display button's way in)"));
	}
	List<String> names = new ArrayList<>();
	Coord first = gui.opts.sz;
	boolean samesize = true;
	for(int i = 0; i < cs.tabs(); i++) {
	    final int idx = i;
	    final CustomSettings c = cs;
	    synchronized(ctx.ui) {c.show(idx);}
	    names.add(cs.tabname(i));
	    ctx.sleep(Math.max(800, pause / 2));
	    samesize &= gui.opts.sz.equals(first);
	}
	synchronized(ctx.ui) {
	    cs.show(0);
	    gui.opts.hide();
	}
	if(!samesize)
	    throw(new Fail("the window changed size between tabs"));
	return(names.size() + " tabs shown (" + String.join(", ", names) + "); window " + first.x + "x" + first.y + " on every tab. Look: nothing cut off?");
    }

    private String hud() {
	if(!gui.themedhud)
	    throw(new Skip("the UI theme is off"));
	List<String> off = new ArrayList<>();
	int n = 0;
	for(HudModule m : gui.mc.hudmods) {
	    if(!m.enabled || !m.visible())
		continue;
	    n++;
	    if(!onscreen(m, gui.sz))
		off.add(m.title);
	}
	synchronized(ctx.ui) {gui.mc.edithud(true);}
	look();
	synchronized(ctx.ui) {gui.mc.edithud(false);}
	if(!off.isEmpty())
	    throw(new Fail("off the screen: " + String.join(", ", off)));
	return(n + " pieces shown, all on screen (" + gui.sz.x + "x" + gui.sz.y + "); Edit HUD opened and closed. Look: every piece in its frame?");
    }

    private InvSortButton sortbtn(Inventory inv) {
	Window w = inv.getparent(Window.class);
	if(w == null)
	    return(null);
	synchronized(ctx.ui) {
	    for(InvSortButton b : w.children(InvSortButton.class)) {
		if(b.visible())
		    return(b);
	    }
	}
	return(null);
    }

    private String sortbutton() {
	Window w = gui.mc.wnd("inv");
	if((w == null) || (gui.maininv == null))
	    throw(new Skip("no inventory window"));
	synchronized(ctx.ui) {
	    w.show();
	    w.raise();
	}
	ctx.sleep(800);
	if(!ItemTweaks.sortbtn)
	    throw(new Skip("the Sort button is switched off in Custom settings > Items"));
	InvSortButton b = sortbtn(gui.maininv);
	if(b == null)
	    throw(new Fail("the inventory window has no Sort button"));
	Coord in = w.csz();
	if((b.c.x + b.sz.x > in.x) || (b.c.y + b.sz.y > in.y))
	    throw(new Fail("the Sort button sticks out of the window (button at " + b.c + ", window inside " + in + ")"));
	look();
	return("Sort button at " + b.c.x + "," + b.c.y + ", inside the window. Look: is it in a sensible place?");
    }

    /* Swaps two one-square items (to mix an inventory up before sorting it). */
    private boolean swap(Inventory inv, WItem a, WItem b) {
	Coord pa = square(a), pb = square(b);
	ctx.take(a);
	if(!ctx.waitfor(() -> ctx.holding() && (held() != null), 3000))
	    return(false);
	GItem h = held();
	ctx.putheld(inv, pb);
	if(!ctx.waitfor(() -> settled() && (held() != h), 3000)) {
	    ctx.putheld(inv, pa);
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    return(false);
	}
	if(ctx.holding()) {
	    ctx.putheld(inv, pa);
	    if(!ctx.waitfor(() -> settled() && !ctx.holding(), 3000))
		return(false);
	}
	ctx.sleep(100);
	return(true);
    }

    /* What is wrong with the order of inv's one-square items, or null. */
    private String misordered(Inventory inv) {
	List<WItem> singles = new ArrayList<>();
	boolean[][] big = new boolean[inv.isz.x][inv.isz.y];
	synchronized(ctx.ui) {
	    for(WItem w : ctx.items(inv)) {
		if(single(w)) {
		    singles.add(w);
		} else {
		    Coord p = square(w), sz = BotContext.itemsize(w);
		    for(int x = p.x; (x < p.x + sz.x) && (x < inv.isz.x); x++) {
			for(int y = p.y; (y < p.y + sz.y) && (y < inv.isz.y); y++)
			    big[x][y] = true;
		    }
		}
	    }
	}
	singles.sort(Comparator.comparingInt(w -> (square(w).y * 1000) + square(w).x));
	/* They fill the first free squares... */
	List<Coord> squares = new ArrayList<>();
	for(int y = 0; y < inv.isz.y; y++) {
	    for(int x = 0; x < inv.isz.x; x++) {
		boolean masked = (inv.sqmask != null) && inv.sqmask[(y * inv.isz.x) + x];
		if(!masked && !big[x][y])
		    squares.add(Coord.of(x, y));
	    }
	}
	for(int i = 0; (i < singles.size()) && (i < squares.size()); i++) {
	    if(!square(singles.get(i)).equals(squares.get(i)))
		return("a gap: square " + (squares.get(i).x + 1) + "," + (squares.get(i).y + 1) + " is empty but later ones are not");
	}
	/* ...by resource, then best quality first. */
	for(int i = 1; i < singles.size(); i++) {
	    WItem a = singles.get(i - 1), b = singles.get(i);
	    String na = InvSort.kind(a), nb = InvSort.kind(b);
	    int c = na.compareToIgnoreCase(nb);
	    if(c > 0)
		return(na + " comes before " + nb);
	    if((c == 0) && (BotContext.q(a) < BotContext.q(b) - 0.05))
		return(na + " q" + BotContext.q(a) + " comes before q" + BotContext.q(b));
	}
	return(null);
    }

    private String sort(Inventory inv, String what) {
	List<WItem> singles = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(WItem w : ctx.items(inv)) {
		if(single(w))
		    singles.add(w);
	    }
	}
	if(singles.size() < 2)
	    throw(new Skip("the " + what + " has fewer than two one-square items"));
	Map<String, Integer> before = count(inv);
	/* Mix it up first, so there is something to sort: a few swaps of unlike items. */
	int mixed = 0;
	Random rnd = new Random();
	for(int tries = 0; (tries < 12) && (mixed < 3); tries++) {
	    List<WItem> now = new ArrayList<>();
	    synchronized(ctx.ui) {
		for(WItem w : ctx.items(inv)) {
		    if(single(w))
			now.add(w);
		}
	    }
	    if(now.size() < 2)
		break;
	    WItem a = now.get(rnd.nextInt(now.size())), b = now.get(rnd.nextInt(now.size()));
	    if((a == b) || (InvSort.name(a).equals(InvSort.name(b)) && (Math.abs(BotContext.q(a) - BotContext.q(b)) < 0.05)))
		continue;
	    if(swap(inv, a, b))
		mixed++;
	}
	if(ctx.holding())
	    throw(new Fail("an item was left on the cursor while mixing the " + what + " up"));
	look();
	int moves = InvSort.run(ctx, inv);
	if(moves < 0)
	    throw(new Fail("the sort gave up (see the message in the log)"));
	ctx.sleep(500);
	if(ctx.holding())
	    throw(new Fail("the sort left an item on the cursor"));
	Map<String, Integer> after = count(inv);
	if(!after.equals(before))
	    throw(new Fail("the items changed. Before: " + before + "; after: " + after));
	String bad = misordered(inv);
	look();
	if(bad != null)
	    throw(new Fail("not in order after sorting: " + bad));
	return(singles.size() + " one-square items, " + mixed + " swaps to mix them up, sorted in " + moves + " moves; order checked (name, then best quality); " + total(after) + " item(s) before and after");
    }

    private String sortcontainer() {
	List<Gob> cs = containers();
	if(cs.isEmpty())
	    throw(new Skip("no chest, cupboard or other container " + ((zone != null) ? ("in " + zone.name) : "within 15 tiles")));
	Inventory inv = open(cs.get(0));
	try {
	    String btn = (sortbtn(inv) != null) ? "its window has a Sort button; " : "its window has NO Sort button; ";
	    if((sortbtn(inv) == null) && ItemTweaks.sortbtn)
		throw(new Fail("the container's window has no Sort button"));
	    return(btn + sort(inv, "container"));
	} finally {
	    ctx.closewindow(inv);
	}
    }

    private String spread() {
	List<Gob> cs = containers();
	if(cs.size() < 2)
	    throw(new Skip("needs two containers next to each other"));
	boolean old = ItemTweaks.spread;
	ItemTweaks.setspread(true);
	Inventory a = null, b = null;
	try {
	    a = open(cs.get(0));
	    b = open(cs.get(1));
	    if(a.parent == null)
		throw(new Skip("the first window closed when the second container was opened (too far apart?)"));
	    Window wa = a.getparent(Window.class), wb = b.getparent(Window.class);
	    look();
	    boolean overlap = (wa.c.x < wb.c.x + wb.sz.x) && (wb.c.x < wa.c.x + wa.sz.x) && (wa.c.y < wb.c.y + wb.sz.y) && (wb.c.y < wa.c.y + wa.sz.y);
	    if(overlap)
		throw(new Fail("the two windows overlap (at " + wa.c + " and " + wb.c + ")"));
	    return("two container windows at " + wa.c.x + "," + wa.c.y + " and " + wb.c.x + "," + wb.c.y + ", not overlapping");
	} finally {
	    ItemTweaks.setspread(old);
	    if((b != null) && (b.parent != null))
		ctx.closewindow(b);
	    if((a != null) && (a.parent != null))
		ctx.closewindow(a);
	}
    }

    private String looks() {
	if(!LookWatch.on)
	    throw(new Skip("\"Learn them from what I open\" is switched off in Custom settings > Bots"));
	List<Gob> cs = containers();
	if(cs.isEmpty())
	    throw(new Skip("no container to open"));
	Gob g = cs.get(0);
	String res = BotContext.resname(g);
	long mk = BotContext.marker(g);
	Inventory inv = open(g);
	String shows;
	try {
	    shows = ctx.items(inv).isEmpty() ? "empty" : (ctx.freeslots(inv) == 0) ? "full" : "room";
	    ctx.sleep(5500);
	} finally {
	    ctx.closewindow(inv);
	}
	String k = FullLooks.known(res, mk);
	if(k == null)
	    throw(new Fail("opening the " + res + " (look " + mk + ", " + shows + ") taught nothing"));
	String want = shows.equals("room") ? "part" : shows;
	if(!k.contains(want))
	    throw(new Fail("the container is " + shows + " but its look " + mk + " is kept as \"" + k + "\""));
	return("the container is " + shows + "; its look " + mk + " is kept as \"" + k + "\"" + (k.contains("+") ? " (seen in more than one state: always opened)" : "")
	       + (FullLooks.calibrated(res) ? "; the kind is calibrated" : "; the kind is not calibrated yet (needs a full, a partly full and an empty look each seen " + FullLooks.need + " times)"));
    }

    /* A curiosity in inv: {name, study time in game seconds}, or null. */
    private Object[] curio(Inventory inv) {
	Object[] ret = {null, 0};
	ctx.waitfor(() -> {
		synchronized(ctx.ui) {
		    for(WItem w : ctx.items(inv)) {
			int t = ItemTweaks.curiotime(w.item.info());
			if(t > 0) {
			    ret[0] = InvSort.name(w);
			    ret[1] = t;
			    break;
			}
		    }
		}
		return(true);
	    }, 3000);
	return((ret[0] == null) ? null : ret);
    }

    private String labels() {
	boolean om = ItemTweaks.meternum, os = ItemTweaks.studytime;
	ItemTweaks.setmeternum(true);
	ItemTweaks.setstudytime(true);
	Inventory cont = null;
	try {
	    Window w = gui.mc.wnd("inv");
	    if(w != null) {
		synchronized(ctx.ui) {
		    w.show();
		    w.raise();
		}
	    }
	    Object[] c = curio(gui.maininv);
	    String where = "the inventory";
	    if(c == null) {
		List<Gob> cs = containers();
		if(!cs.isEmpty()) {
		    cont = open(cs.get(0));
		    c = curio(cont);
		    where = "the first test container";
		}
	    }
	    look();
	    if(c == null)
		throw(new Skip("no curiosity in the inventory or the first test container; or the game names that item info differently (facts info.curio, info.curio.time)"));
	    double real = ((Integer)c[1]) / GameFacts.d("num.timeratio");
	    return("study time read for " + c[0] + " in " + where + ": " + c[1] + " game seconds = " + ItemTweaks.timetext(real) + " real time. Look: is that what the game says, and is the label readable?");
	} finally {
	    ItemTweaks.setmeternum(om);
	    ItemTweaks.setstudytime(os);
	    if((cont != null) && (cont.parent != null))
		ctx.closewindow(cont);
	}
    }

    private String quickslots() {
	if(!gui.themedhud || (gui.mc.heq == null))
	    throw(new Skip("the UI theme is off"));
	List<Integer> eps = new ArrayList<>();
	for(int i = 0; i < gui.mc.heq.length; i++) {
	    String n = QuickSlot.name(i);
	    if(n.equals("Left Hand") || n.equals("Right Hand") || n.equals("Belt"))
		eps.add(i);
	}
	if(eps.isEmpty())
	    throw(new Skip("no slot called Left Hand, Right Hand or Belt"));
	Map<Integer, Boolean> old = new HashMap<>();
	List<String> shown = new ArrayList<>(), bad = new ArrayList<>();
	try {
	    for(int ep : eps) {
		old.put(ep, MarioHud.eqslot(ep));
		synchronized(ctx.ui) {MarioHud.seteqslot(gui, ep, true);}
	    }
	    ctx.sleep(600);
	    for(int ep : eps) {
		HudModule m = gui.mc.heq[ep];
		if(m.visible() && onscreen(m, gui.sz))
		    shown.add(QuickSlot.name(ep) + " at " + m.c.x + "," + m.c.y);
		else
		    bad.add(QuickSlot.name(ep));
	    }
	    look();
	} finally {
	    for(Map.Entry<Integer, Boolean> e : old.entrySet()) {
		synchronized(ctx.ui) {MarioHud.seteqslot(gui, e.getKey(), e.getValue());}
	    }
	}
	if(!bad.isEmpty())
	    throw(new Fail("not shown: " + String.join(", ", bad)));
	return("shown: " + String.join("; ", shown) + ". Look: do they show what is worn there?");
    }

    private int worn(Equipory equ, String res) {
	int n = 0;
	synchronized(ctx.ui) {
	    Set<GItem> seen = new HashSet<>();
	    for(WItem w : equ.children(WItem.class)) {
		if(res.equals(BotContext.itemname(w)) && seen.add(w.item))
		    n++;
	    }
	}
	return(n);
    }

    private String equip() {
	Equipory equ = EquipSets.own(gui);
	if(equ == null)
	    throw(new Skip("the equipment is not loaded"));
	/* Something worn that holds nothing: a hand first. */
	WItem pick = null;
	int slot = -1;
	synchronized(ctx.ui) {
	    for(WItem w : equ.children(WItem.class)) {
		if((w.item.contents != null) || (BotContext.itemname(w) == null))
		    continue;
		int ep = -1;
		for(int i = 0; i < Equipory.ecoords.length; i++) {
		    if(w.c.equals(Equipory.ecoords[i].add(1, 1)))
			ep = i;
		}
		if(ep < 0)
		    continue;
		boolean hand = QuickSlot.name(ep).endsWith("Hand");
		if((pick == null) || hand) {
		    pick = w;
		    slot = ep;
		}
		if(hand)
		    break;
	    }
	}
	if(pick == null)
	    throw(new Skip("the character wears nothing that can be taken off for the test"));
	String res = BotContext.itemname(pick), title = InvSort.name(pick);
	int had = worn(equ, res);
	Coord fs = ctx.freeslot(gui.maininv);
	if(fs == null)
	    throw(new Skip("no free square in the inventory to take " + title + " off into"));
	ctx.take(pick);
	if(!ctx.waitfor(() -> ctx.holding() && (held() != null), 3000))
	    throw(new Fail("could not take " + title + " off"));
	ctx.putheld(gui.maininv, fs);
	if(!ctx.waitfor(() -> settled() && !ctx.holding(), 3000)) {
	    final int ep = slot;
	    synchronized(ctx.ui) {equ.wdgmsg("drop", ep);}
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	    throw(new Skip(title + " does not fit the inventory's free square; put back on"));
	}
	ctx.sleep(300);
	if(worn(equ, res) != had - 1)
	    throw(new Fail(title + " still counts as worn after taking it off"));
	look();
	EquipSets.Set set = new EquipSets.Set("Self test");
	set.res[0] = res;
	set.title[0] = title;
	EquipSets.run(ctx, set);
	boolean back = ctx.waitfor(() -> worn(equ, res) == had, 3000);
	look();
	if(!back)
	    throw(new Fail("the equip set did not put " + title + " back on (it should be in the inventory)"));
	if(ctx.holding())
	    throw(new Fail(title + " is on again, but something was left on the cursor"));
	return("took " + title + " off (" + QuickSlot.name(slot) + "), and an equip set holding it put it back on from the inventory");
    }

    private String dropguard() {
	WItem it = null;
	synchronized(ctx.ui) {
	    for(WItem w : ctx.items(gui.maininv)) {
		if(single(w)) {
		    it = w;
		    break;
		}
	    }
	}
	if(it == null)
	    throw(new Skip("no one-square item in the inventory to hold"));
	if(gui.map == null)
	    throw(new Skip("no map"));
	String title = InvSort.name(it);
	boolean on = ItemTweaks.nodrop;
	ItemTweaks.setnodrop(true);
	try {
	    ctx.take(it);
	    if(!ctx.waitfor(() -> ctx.holding() && (held() != null), 3000))
		throw(new Fail("could not pick up " + title));
	    /* A click on the ground with the item held, as the mouse would do it. */
	    synchronized(ctx.ui) {gui.map.drop(gui.map.sz.div(2), gui.map.sz.div(2));}
	    ctx.sleep(1500);
	    if(!ctx.holding())
		throw(new Fail(title + " left the cursor on a ground click with \"never drop anywhere\" on (it should be at the character's feet)"));
	    if(!ctx.putback())
		throw(new Fail("could not put " + title + " back into the inventory"));
	    return("with \"never drop the held item anywhere\" on, a ground click kept " + title + " on the cursor; put back. (The water-only switch and Ctrl are not tested by the script.)");
	} finally {
	    ItemTweaks.setnodrop(on);
	}
    }

    private int near(String fact) {
	String res = GameFacts.s(fact);
	return(ctx.gobs(g -> {
		    String n = BotContext.resname(g);
		    return((n != null) && n.startsWith(res));
		}).size());
    }

    /* The sheep rows of the Cattle Roster read and ranked (the herd scores and the herd bot use this). */
    private String herd() {
	List<Herds.Animal> all = Animals.ranked(ctx, "sheep");
	if(all.isEmpty())
	    throw(new Skip("no sheep in the roster"));
	Map<Herds.Verdict, Integer> n = new EnumMap<>(Herds.Verdict.class);
	for(Herds.Animal a : all)
	    n.merge(a.verdict, 1, Integer::sum);
	return(String.format("%d sheep read: %s", all.size(), n));
    }

    /* The nearest pile's clear-path strip is 1 unit to the character's strip; group words read plainly. */
    private String pilereach() {
	if(!PileRoom.word("gfx/invobjs/board-").equals("boards"))
	    throw(new Fail("Any board reads as \"" + PileRoom.word("gfx/invobjs/board-") + "\", not \"boards\""));
	Gob p = ctx.nearest(ctx.gobs(BotContext.named(Stockpiles.PILES)));
	if(p == null)
	    throw(new Skip("no stockpile in view"));
	double w = Reach.width(p);
	if((w < 1) || (w > ClearPath.WIDTH))
	    throw(new Fail(String.format("strip %.1f for the pile at %s, outside 1-%.1f", w, p.rc, ClearPath.WIDTH)));
	return(String.format("pile at %s: strip %.0f units, half sizes %s, clear path now %s", p.rc, w,
			     Arrays.toString(Reach.half(p)), ctx.clearpath(p, w) ? "yes" : "no"));
    }

    /* Containers count as fixed objects for Reach; the character and crops don't. */
    /* The tile underfoot and one beside it: address and back again, and the season's name. */
    private String tileaddr() {
	Coord2d me = ctx.mypos();
	if(me == null)
	    throw(new Skip("no player position"));
	StringBuilder b = new StringBuilder();
	for(Coord tc : new Coord[] {BotContext.tileof(me), BotContext.tileof(me).add(3, -2)}) {
	    String[] ad = TileLog.address(ctx, tc);
	    Coord back = TileLog.tileat(ctx, ad[0], ad[1]);
	    if(!tc.equals(back))
		throw(new Fail("tile " + tc + " -> grid " + ad[0] + " tile " + ad[1] + " -> " + back));
	    b.append(tc).append(" = grid ").append(ad[0]).append(" tile ").append(ad[1]).append("; ");
	}
	String s = TileLog.season(ctx);
	if(s.isEmpty() || s.matches("\\d+"))
	    throw(new Fail("season not named: \"" + s + "\""));
	return(b + "season " + s);
    }

    /* A 5x3 tile Logs area and a 18.8 x 3.8 log: every spot clear of the ones before it, filled from the far side. */
    private String logstack() {
	double[] log = {-9.4, -1.9, 9.4, 1.9};
	Coord2d ul = Coord2d.z, br = Coord2d.of(55, 33);
	List<LogStack.Slot> s = LogStack.slots(log, ul, br, Coord2d.of(0, 1));
	if(s.size() != 16)
	    throw(new Fail(s.size() + " spots, wanted 16"));
	List<Coord2d[]> laid = new ArrayList<>();
	for(int i = 0; i < s.size(); i++) {
	    if(LogStack.next(s, laid) != s.get(i))
		throw(new Fail("spot " + i + " not next in order"));
	    laid.add(s.get(i).poly);
	}
	if(LogStack.next(s, laid) != null)
	    throw(new Fail("a spot left after all were filled"));
	if(s.get(0).c.y > s.get(s.size() - 1).c.y)
	    throw(new Fail("filled from the open side"));
	return("16 logs in 5x3 tiles, far side first");
    }

    /* The planting grid: edge tiles empty, gaps counted as empty tiles between trees. */
    private String treegrid() {
	int[][] cases = {{10, 10, 2, 2, 9}, {10, 10, 3, 3, 4}, {20, 30, 1, 7, 36}, {1, 10, 1, 1, 4}, {10, 1, 0, 1, 8}};
	for(int[] c : cases) {
	    haven.Area a = haven.Area.sized(Coord.of(5, 5), Coord.of(c[0], c[1]));
	    List<Coord> s = Trees.spots(a, c[2], c[3]);
	    if(s.size() != c[4])
		throw(new Fail(c[0] + "x" + c[1] + " gaps " + c[2] + "," + c[3] + ": " + s.size() + " spots, wanted " + c[4]));
	    for(Coord t : s) {
		boolean xedge = (c[0] > 1) && ((t.x == a.ul.x) || (t.x == a.br.x - 1));
		boolean yedge = (c[1] > 1) && ((t.y == a.ul.y) || (t.y == a.br.y - 1));
		if(xedge || yedge)
		    throw(new Fail("a spot on the edge of a " + c[0] + "x" + c[1] + " area"));
	    }
	}
	if(!Trees.iskind("gfx/terobjs/trees/planetreelog", "Plane") || Trees.iskind("gfx/terobjs/trees/poplarlog", "plane") || !Trees.iskind("gfx/terobjs/trees/juniper", ""))
	    throw(new Fail("tree kinds not matched by name"));
	return(cases.length + " grids and the kind names");
    }

    /* Seeds from and the plowed count sit beside the Crop role, out of the role list. Fill % on Quality seeds. */
    /* Pure geometry: an animal at the origin, the character 30 tiles west, the way on 30 tiles east. */
    private String keepaway() {
	double t = MCache.tilesz.x, d = 20 * t;
	Coord2d a = Coord2d.of(0, 0), me = Coord2d.of(-30 * t, 0), to = Coord2d.of(30 * t, 0);
	java.util.function.BiFunction<Double, Double, List<Coord2d>> way = (dd, band) -> Keepaway.plan(me, to, 50 * t,
		(p, tile) -> (p.dist(a) >= dd) && (Math.abs(p.y) <= band));
	List<Coord2d> w = way.apply(d, 50 * t);
	if(w == null)
	    throw(new Fail("no way round with 50 tiles of room"));
	if(w.get(w.size() - 1).dist(to) > 0.01)
	    throw(new Fail("the way doesn't end at the waypoint"));
	Coord2d p = me;
	double len = 0;
	for(Coord2d c : w) {
	    for(int i = 0; i <= 20; i++) {
		Coord2d x = p.add(c.sub(p).mul(i / 20.0));
		if(x.dist(a) < d - t)
		    throw(new Fail("the way comes " + Math.round(x.dist(a) / t) + " tiles from the animal"));
	    }
	    len += p.dist(c);
	    p = c;
	}
	if(way.apply(d, 15 * t) != null)
	    throw(new Fail("a way found with only 15 tiles of room each side"));
	return(String.format("round in %d turns, %.0f tiles long; none with 15 tiles of room", w.size() - 1, len / t));
    }

    private String fieldlinks() {
	List<String> sp = FieldLinks.withsource(new ArrayList<>(Arrays.asList("crop:Barley")), 12);
	if(!sp.contains("crop:Barley") || !sp.contains("seedsfrom:12"))
	    throw(new Fail("link not added: " + sp));
	if(!FieldLinks.hidden("seedsfrom:12") || !FieldLinks.hidden("plowed:360") || FieldLinks.hidden("crop:Barley"))
	    throw(new Fail("hidden settings not told from roles"));
	if(FieldLinks.withsource(sp, 0).contains("seedsfrom:12"))
	    throw(new Fail("link not removed"));
	List<String> q = FieldLinks.withqpct(new ArrayList<>(Arrays.asList("qseeds", "storage")), 60);
	if(!q.contains("qseeds:60") || !q.contains("storage"))
	    throw(new Fail("fill % not set: " + q));
	if(!FieldLinks.withqpct(q, FieldLinks.QPCT).contains("qseeds"))
	    throw(new Fail("the default fill % is written out"));
	List<String> sf = Areas.withstorefill(new ArrayList<>(Arrays.asList("storage:containers")), 80);
	if(!sf.contains("storefill:80") || !FieldLinks.hidden("storefill:80") || (Areas.withstorefill(sf, 0).size() != 1))
	    throw(new Fail("Storage fill % not set or cleared: " + sf));
	/* A house Storage area's shares: kept beside the other options, added up, cleared by 0; a pile entry stays one. */
	String she = Areas.withshare("gfx/invobjs/chives|pile|keep5", 20);
	if((Areas.share(she) != 20) || (Areas.keep(she) != 5) || !Areas.STOCKPILE.equals(Areas.storemode(she)) || (Areas.share(Areas.withshare(she, 0)) != 0)
	   || (Areas.shares(Arrays.asList(she, "gfx/invobjs/blueberry|pct30", "gfx/invobjs/x"), null) != 50) || (Areas.shares(Arrays.asList(she, "gfx/invobjs/blueberry|pct30"), "gfx/invobjs/chives") != 30)
	   || (Areas.pri(she) != 0) || (Areas.maxpiles(she) != 0) || !"house".equals(Areas.storagekind0(Arrays.asList("storage:house"))))
	    throw(new Fail("house share not set, added up or cleared: " + she));
	List<String> sw = FieldLinks.withswill(new ArrayList<>(Arrays.asList("crop:Pumpkin")), true);
	if(!sw.contains("swillfield:1") || !FieldLinks.hidden("swillfield:1") || FieldLinks.withswill(sw, false).contains("swillfield:1"))
	    throw(new Fail("Swill field not set or cleared: " + sw));
	return("link, hidden settings and fill %");
    }

    /* farmall is registered, and each ripeness choice gives the field jobs the right whole= and no re-check. */
    private String farmall() {
	if(!BotManager.registry.containsKey("farmall") || (BotCatalog.byid("farmall") == null))
	    throw(new Fail("not registered or not in the bot menu"));
	String f = "Test field";
	String[][] cases = {{"all", "no"}, {"field", "yes"}, {"any", "no"}};
	for(String[] c : cases) {
	    Map<String, String> a = FarmAllBot.fieldargs(f, c[0], true);
	    if(!c[1].equals(a.get("whole")) || !"0".equals(a.get("recheck")) || !f.equals(a.get("area")))
		throw(new Fail("ripe=" + c[0] + " gave " + a));
	}
	if(!"leave".equals(FarmAllBot.fieldargs(f, "all", false).get("extras")))
	    throw(new Fail("extras=leave not passed on"));
	return(cases.length + " choices");
    }

    /* Chest stacks win ties over carried ones, stacks go whole, a barrel gives only what is missing. */
    private String keepbest() {
	int C = KeepBest.CHEST, K = KeepBest.CARRIED, B = KeepBest.BARREL;
	Object[][] cases = {
	    {100, new double[][] {{516, 50, C}, {516, 50, K}, {516, 50, K}, {510, 50, K}}, new int[] {50, 50, 0, 0}},
	    {120, new double[][] {{500, 50, C}, {520, 50, K}, {510, 1000, B}}, new int[] {0, 50, 70}},
	    {90, new double[][] {{505, 50, K}, {505, 50, K}}, new int[] {50, 50}},
	    {500, new double[][] {{505, 50, C}}, new int[] {50}},
	};
	for(Object[] c : cases) {
	    int[] got = KeepBest.plan(Arrays.asList((double[][])c[1]), (Integer)c[0]);
	    if(!Arrays.equals(got, (int[])c[2]))
		throw(new Fail("keep " + c[0] + ": " + Arrays.toString(got) + ", expected " + Arrays.toString((int[])c[2])));
	}
	return(cases.length + " plans");
    }

    /* {sizes}, limit (0 unknown), largest seen, whether combining is worth a try. */
    private String stackup() {
	Object[][] cases = {
	    {new int[] {1, 1}, 0, 1, true},
	    {new int[] {1, 1}, 1, 1, false},
	    {new int[] {1, 1, 3}, 3, 3, true},
	    {new int[] {1, 3, 3}, 3, 3, false},
	    {new int[] {2, 2}, 3, 3, false},
	    {new int[] {2, 2, 2}, 3, 3, true},
	    {new int[] {3, 3}, 0, 3, true},
	    {new int[] {3, 3}, 3, 3, false},
	    {new int[] {1}, 0, 3, false},
	};
	for(Object[] c : cases) {
	    if(StackUp.gains((int[])c[0], (Integer)c[1], (Integer)c[2]) != (Boolean)c[3])
		throw(new Fail(Arrays.toString((int[])c[0]) + ", limit " + c[1] + ", largest " + c[2] + ": expected " + c[3]));
	}
	Map<String, Integer> m = StackUp.parse(Arrays.asList("gfx/invobjs/leek\t3", "gfx/invobjs/suckmaw\t1", "bad line", "gfx/invobjs/bone\tx"));
	if((m.size() != 2) || (m.get("gfx/invobjs/leek") != 3) || (m.get("gfx/invobjs/suckmaw") != 1))
	    throw(new Fail("stack sizes file read as " + m));
	return(cases.length + " cases, sizes file read");
    }

    /* wood=plane from the menu takes planetree logs and boards, not other woods; "Any wood" is any. */
    private String boardwood() {
	String w = LogWork.woodname("plane");
	if(!LogWork.islog("gfx/terobjs/trees/planetreelog", w))
	    throw(new Fail("wood=plane doesn't take a planetreelog"));
	if(LogWork.islog("gfx/terobjs/trees/pinelog", w))
	    throw(new Fail("wood=plane takes a pinelog"));
	if(!Trees.iskind(Sawing.boardwood("gfx/invobjs/board-planetree"), w))
	    throw(new Fail("wood=plane doesn't take board-planetree"));
	if(!LogWork.woodname("Any wood").isEmpty() || !LogWork.woodname("any").isEmpty())
	    throw(new Fail("\"Any wood\" isn't read as any"));
	return("plane takes planetree logs and boards, not pine");
    }

    /* A trip's blocks: by inventory room for the branches, the count wanted and the storage room. */
    private String branchload() {
	int[][] cases = {
	    /* free, fit, wanted, room, per -> blocks */
	    {64, 32, 1000, 100000, 5, 12},
	    {64, 32, 7, 100000, 5, 2},
	    {64, 32, 1000, 23, 5, 4},
	    {5, 2, 1000, 100000, 5, 0},
	    {6, 1, 1000, 100000, 5, 1},
	    {64, 32, 1000, 4, 5, 0},
	    {64, 32, 0, 100000, 5, 0},
	};
	for(int[] c : cases) {
	    int n = BranchBot.load(c[0], c[1], c[2], c[3], c[4]);
	    if(n != c[5])
		throw(new Fail(Arrays.toString(c) + ": got " + n));
	}
	if(!BranchBot.isbranch("gfx/invobjs/branch") || BranchBot.isbranch("gfx/invobjs/wblock-maple"))
	    throw(new Fail("a branch and a block aren't told apart"));
	if(!BranchBot.isblock("gfx/invobjs/wblock-maple", "maple") || BranchBot.isblock("gfx/invobjs/wblock-pine", "maple") || !BranchBot.isblock("gfx/invobjs/wblock-pine", ""))
	    throw(new Fail("wood=maple doesn't pick only maple blocks"));
	return(cases.length + " cases");
    }

    /* Blocks are told from boards, their wood read after the dash, and their group reads Any block. */
    private String blocknames() {
	if(!LogWork.BLOCKS.is("gfx/invobjs/wblock-maple") || LogWork.BLOCKS.is("gfx/invobjs/board-maple"))
	    throw(new Fail("wblock-maple and board-maple aren't told apart"));
	if(LogWork.BOARDS.is("gfx/invobjs/wblock-maple"))
	    throw(new Fail("a block counts as a board"));
	if(!LogWork.BLOCKS.wood("gfx/invobjs/wblock-maple").equals("maple"))
	    throw(new Fail("the wood of wblock-maple reads \"" + LogWork.BLOCKS.wood("gfx/invobjs/wblock-maple") + "\""));
	String g = Areas.grouplabel(Areas.groupof("gfx/invobjs/wblock-maple"));
	if(!"Any block".equals(g))
	    throw(new Fail("the blocks group reads \"" + g + "\", not Any block"));
	if(!PileRoom.word("gfx/invobjs/wblock-").equals("blocks"))
	    throw(new Fail("Any block reads as \"" + PileRoom.word("gfx/invobjs/wblock-") + "\", not \"blocks\""));
	return("wblock-maple is a maple block, Any block");
    }

    /* An area's arrival waypoint is a hidden spec; a hand-set one says so. */
    private String arrival() {
	List<String> t = Arrays.asList("storage", "arrive:42:hand");
	if((Arrival.node(t) != 42) || !Arrival.hand(t) || !FieldLinks.hidden("arrive:42"))
	    throw(new Fail("arrive:42:hand isn't read as a hidden, hand-set waypoint 42"));
	return("arrive:42:hand read");
    }

    /* An area's open side is kept as a hidden spec, and logs lie with their long way across the way in. */
    private String openside() {
	List<String> sp = OpenSide.with(new ArrayList<>(Arrays.asList("storage")), "s");
	if(!OpenSide.get(sp).equals("s") || !FieldLinks.hidden("open:s"))
	    throw(new Fail("the open side isn't kept as a hidden open:s"));
	if(!OpenSide.get(OpenSide.with(sp, "")).isEmpty())
	    throw(new Fail("clearing the open side left it set"));
	double[] log = {-15, -3, 15, 3};
	if(LogStack.across(log, Coord2d.of(0, 1)) != 0)
	    throw(new Fail("coming from the south, a log isn't laid east-west"));
	if(LogStack.across(log, Coord2d.of(1, 0)) == 0)
	    throw(new Fail("coming from the east, a log isn't laid north-south"));
	/* The owner's sketch: a 4 x 13 area open to the south fills 1, 2, 3 along the north row from the
	 * west, and is entered from the tile below its last column. */
	double t = MCache.tilesz.x;
	Packing.Box area = new Packing.Box(0, 0, 4 * t, 13 * t), fp = new Packing.Box(-t / 2 + 0.2, -t / 2 + 0.2, t / 2 - 0.2, t / 2 - 0.2);
	Coord2d c = Packing.find(area, fp, new ArrayList<>(), null, Coord2d.of(0, 1));
	if((c == null) || (Math.floor(c.x / t) != 0) || (Math.floor(c.y / t) != 0))
	    throw(new Fail("open south: the first pile isn't in the north-west tile"));
	Coord2d e = OpenSide.entry(haven.Area.sized(Coord.of(0, 0), Coord.of(4, 13)), Coord2d.of(0, 1));
	if((Math.floor(e.x / t) != 3) || (Math.floor(e.y / t) != 13))
	    throw(new Fail("open south: the entry tile isn't below the last column"));
	return("open:s kept; logs across the way in; fill order and entry tile as sketched");
    }

    /* The Clearing role's felling side, north until set, and the sides a tree is tried from. */
    private String clearside() {
	if((Trees.clearing(Arrays.asList("clearing")) == null) || !Trees.clearing(Arrays.asList("clearing")).from.equals("n"))
	    throw(new Fail("a Clearing area with no side isn't felled from the north"));
	List<String> sp = Trees.withdetail(new ArrayList<>(Arrays.asList("storage", "clearing")), Trees.CLEARING, "e");
	Trees.Farm f = Trees.clearing(sp);
	if((f == null) || !f.from.equals("e") || !sp.contains("storage"))
	    throw(new Fail("clearing:e read as " + ((f == null) ? "nothing" : f.from) + ", roles " + sp));
	List<Coord> sides = Felling.sides(f.fromstep());
	if((sides.size() != 4) || !sides.get(0).equals(Coord.of(1, 0)) || !sides.get(1).equals(Coord.of(0, 1)) || (new HashSet<>(sides).size() != 4))
	    throw(new Fail("felled from the east, the sides tried are " + sides));
	if(!Felling.sidename(f.fallstep()).equals("west"))
	    throw(new Fail("felled from the east, it falls " + Felling.sidename(f.fallstep())));
	if(Trees.clearing(Arrays.asList("treefarm")) != null)
	    throw(new Fail("an area without the Clearing role has a felling side"));
	return("north by default, east set, east first then south, west and north; falls west");
    }

    /* A 70x40 area: 31-tile sections, smaller at the far edges, walked as a snake with no gaps or overlaps. */
    private String sections() {
	haven.Area a = haven.Area.sized(Coord.of(100, 200), Coord.of(70, 40));
	List<haven.Area> sn = Sections.snake(a, 31);
	if(sn.size() != 6)
	    throw(new Fail("70x40 gave " + sn.size() + " sections, wanted 6"));
	int tiles = 0;
	for(haven.Area s : sn) {
	    tiles += s.area();
	    if((s.sz().x > 31) || (s.sz().y > 31) || !a.contains(s.ul) || !a.contains(s.br.sub(1, 1)))
		throw(new Fail("section " + s.ul + " " + s.sz() + " is too big or outside the area"));
	}
	if(tiles != a.area())
	    throw(new Fail("the sections cover " + tiles + " tiles, the area " + a.area()));
	if(!sn.get(2).ul.equals(Coord.of(162, 200)) || !sn.get(3).ul.equals(Coord.of(162, 231)))
	    throw(new Fail("the snake doesn't turn at the east edge: " + sn.get(2).ul + " then " + sn.get(3).ul));
	return("6 sections, edges 8 and 9 tiles, the second row walked back west");
    }

    /* A 4x4-tile patch at target 10 with one high corner: the fill survey keeps off it and covers the low corners. */
    private String lowground() {
	int w = 5;
	int[] g = new int[w * w];
	Arrays.fill(g, 10);
	g[4] = 12;
	g[(3 * w) + 1] = 7;
	g[(4 * w) + 1] = 9;
	haven.Area in = haven.Area.sized(Coord.of(100, 200), Coord.of(4, 4));
	haven.Area r = Landscape.fillrect(g, in, 10, 31);
	if(r == null)
	    throw(new Fail("no ground to fill found"));
	if(r.contains(Coord.of(103, 200)) || !r.contains(Coord.of(101, 203)))
	    throw(new Fail("the fill survey " + r + " takes in the high corner or misses the low ones"));
	Arrays.fill(g, 10);
	if(Landscape.fillrect(g, in, 10, 31) != null)
	    throw(new Fail("level ground gave ground to fill"));
	return("fill survey " + r.ul + " to " + r.br + ", nothing on level ground");
    }

    /* A 5x3 patch, its middle column already paved: the first rectangle stops at it, the next starts past it. */
    private String paverects() {
	haven.Area in = haven.Area.sized(Coord.of(100, 200), Coord.of(5, 3));
	boolean[] t = new boolean[15];
	Arrays.fill(t, true);
	for(int y = 0; y < 3; y++)
	    t[(y * 5) + 2] = false;
	haven.Area r = Paving.nextrect(t, in, 31);
	if((r == null) || !r.ul.equals(Coord.of(100, 200)) || !r.br.equals(Coord.of(102, 203)))
	    throw(new Fail("first rectangle " + r + ", wanted (100, 200) to (102, 203)"));
	for(int y = 0; y < 3; y++)
	    t[y * 5] = t[(y * 5) + 1] = false;
	r = Paving.nextrect(t, in, 31);
	if((r == null) || !r.ul.equals(Coord.of(103, 200)) || !r.br.equals(Coord.of(105, 203)))
	    throw(new Fail("second rectangle " + r + ", wanted (103, 200) to (105, 203)"));
	Arrays.fill(t, false);
	if(Paving.nextrect(t, in, 31) != null)
	    throw(new Fail("a paved patch gave a rectangle"));
	Arrays.fill(t, true);
	r = Paving.nextrect(t, in, 31, 7);
	if((r == null) || (r.sz().x * r.sz().y > 7) || !r.sz().equals(Coord.of(5, 1)))
	    throw(new Fail("7 tiles at most gave " + r + ", wanted one row of 5"));
	return("rectangles " + Coord.of(100, 200) + " and " + r.ul + ", none once paved");
    }

    /* The worm count rides on the Compost role and survives other roles beside it. */
    private String treelogs() {
	Trees.Farm old = new Trees.Farm("plane", 1, 1, "e");
	if(!old.logs.equals("room"))
	    throw(new Fail("a farm with no logs setting reads as " + old.logs));
	Trees.Farm d = new Trees.Farm("mulberry", 4, 1, "e", "drop");
	if(!d.detail().equals("mulberry,4,1,e,drop"))
	    throw(new Fail("a drop farm is saved as " + d.detail()));
	if(!new Trees.Farm("plane", 1, 1, "e", "nonsense").logs.equals("room"))
	    throw(new Fail("an unknown logs setting isn't read as the default"));
	return("default " + old.logsname() + ", drop saved as " + d.detail());
    }

    private String treeseedopts() {
	Set<String> o = Trees.seedopts("gfx/terobjs/trees/planetree");
	if(!o.contains("Pick seedpods"))
	    throw(new Fail("a plane tree's seed options read as " + o));
	return("plane: " + o);
    }

    private String wormsetting() {
	List<String> sp = Trees.withdetail(new ArrayList<>(Arrays.asList("storage", "compost", "treesoil")), Trees.COMPOST, "16");
	if(Trees.wormkeep(sp) != 16)
	    throw(new Fail("compost:16 read as " + Trees.wormkeep(sp)));
	if(!sp.contains("storage") || !sp.contains("treesoil"))
	    throw(new Fail("other roles lost: " + sp));
	if(Trees.wormkeep(Trees.withdetail(sp, Trees.COMPOST, "")) != -1)
	    throw(new Fail("an empty worm setting isn't read as unset"));
	if(Trees.wormkeep(Arrays.asList("treesoil")) != -1)
	    throw(new Fail("an area without the Compost role has a worm setting"));
	return("compost:16, unset, and no Compost role");
    }

    /* A 20 x 5 box, the stop distances a 2-wide character would see, and the box fitted back from them. */
    private String footprintfit() {
	double[] want = {-10, -2.5, 10, 2.5};
	List<Coord2d[]> box = Collections.singletonList(GobBox.rect(want[0], want[1], want[2], want[3]));
	Coord2d[] dirs = {Coord2d.of(1, 0), Coord2d.of(-1, 0), Coord2d.of(0, 1), Coord2d.of(0, -1)};
	double r = 2.0;
	double[][] stops = new double[4][];
	for(int i = 0; i < 4; i++)
	    stops[i] = new double[] {Footprints.reach(box, dirs[i], r) + r, Double.NaN, Footprints.reach(box, dirs[i], r) + r - 0.1};
	double[] got = Footprints.fit(stops[0], stops[1], stops[2], stops[3], r);
	if(got == null)
	    throw(new Fail("no rectangle fitted"));
	for(int i = 0; i < 4; i++) {
	    if(Math.abs(got[i] - want[i]) > 0.01)
		throw(new Fail("fitted " + Arrays.toString(got) + ", wanted " + Arrays.toString(want)));
	}
	if(Footprints.fit(stops[0], new double[] {Double.NaN}, stops[2], stops[3], r) != null)
	    throw(new Fail("a side never hit still gave a rectangle"));
	return("20 x 5 box fitted back from its stop distances");
    }

    private String fixedkinds() {
	Gob c = ctx.nearest(ctx.gobs(BotContext.named(Storing.DEFCONTAINERS)));
	if(c == null)
	    throw(new Skip("no container in view"));
	if(!Reach.fixed(c))
	    throw(new Fail("the " + GobView.resname(c) + " at " + c.rc + " isn't taken as a fixed object"));
	if(Reach.fixed(ctx.player()))
	    throw(new Fail("the character is taken as a fixed object"));
	Gob crop = ctx.nearest(ctx.gobs(g -> {String n = GobView.resname(g); return((n != null) && n.startsWith(GameFacts.s("dir.plants")));}));
	if((crop != null) && Reach.fixed(crop))
	    throw(new Fail("the crop at " + crop.rc + " is taken as a fixed object"));
	return(String.format("%s fixed (strip %.0f, title learned: \"%s\", grid %s)%s", GobView.resname(c), Reach.width(c),
			     GameFacts.s("win.of." + GobView.resname(c).substring(GobView.resname(c).lastIndexOf('/') + 1), ""),
			     FullLooks.grid(GobView.resname(c)), (crop == null) ? "; no crop in view" : "; crop not fixed"));
    }

    private String herdnames() {
	List<Herds.Animal> all = Animals.ranked(ctx, "sheep");
	if(all.isEmpty())
	    throw(new Skip("no sheep in the roster"));
	Set<String> seen = new HashSet<>();
	int named = 0;
	for(Herds.Animal a : all) {
	    if(a.dead || !Lineage.known("sheep", a.name))
		continue;
	    named++;
	    if(!seen.add(a.name))
		throw(new Fail("two living sheep are both named " + a.name));
	}
	return(String.format("%d sheep, %d with a name from the name database, no name used twice", all.size(), named));
    }

    private String overlays() {
	boolean night = GobView.night, boxes = GobView.boxes, hide = GobView.hide, crop = GobView.cropstage,
	    barrels = GobView.barrellabels, bee = GobView.beeradius, mound = GobView.moundradius;
	List<String> shown = new ArrayList<>();
	try {
	    ctx.note("TEST showing: night vision on");
	    GobView.setnight(true); look(); shown.add("night vision " + stamp());
	    ctx.note("TEST showing: night vision off");
	    GobView.setnight(false); look();
	    ctx.note("TEST showing: object boxes");
	    GobView.setboxes(true); look(); shown.add("object boxes " + stamp());
	    GobView.setboxes(false);
	    ctx.note("TEST showing: objects hidden as boxes");
	    GobView.sethide(true); look(); shown.add("hidden objects " + stamp());
	    GobView.sethide(false); ctx.sleep(1000);
	    ctx.note("TEST showing: crop stages, barrel labels, bee hive and mound bed reach");
	    GobView.setcropstage(true); GobView.setbarrellabels(true); GobView.setbeeradius(true); GobView.setmoundradius(true);
	    look(); look();
	    shown.add("crop stages, barrel labels and reach " + stamp());
	} finally {
	    GobView.setnight(night); GobView.setboxes(boxes); GobView.sethide(hide); GobView.setcropstage(crop);
	    GobView.setbarrellabels(barrels); GobView.setbeeradius(bee); GobView.setmoundradius(mound);
	}
	return("for you to judge in the video, shown until: " + String.join("; ", shown) + ". In view: " + near("obj.barrel") + " barrel(s), "
	       + near("dir.plants") + " crop plant(s), " + near("obj.beehive") + " bee hive(s), " + near("obj.moundbed") + " mound bed(s)");
    }
}
