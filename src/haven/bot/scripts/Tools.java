package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.*;

/*
 * The tool a step's setting names, put on before the step. One on the character is used first,
 * else the best one in a Tool storage area is taken, and put back there when the job ends.
 * One hand is freed at a time, so a sack in the other stays on. What the hands held at the
 * start is put back on at the end.
 */
public class Tools {
    /* Runs a step that can fail (storing to make room). */
    public interface Step {
	void run() throws Exception;
    }

    static class Borrowed {
	final String res, title;
	final double q;
	final Areas.Area area;
	final long cont;
	Borrowed(String res, String title, double q, Areas.Area area, long cont) {
	    this.res = res; this.title = title; this.q = q; this.area = area; this.cont = cont;
	}
    }

    /* One job's tools: what the hands held at the start, and what was taken from storage. */
    public static class Run {
	final List<String> hands;
	final List<Borrowed> borrowed = new ArrayList<>();
	/* Resource names seen under each setting's text (the text may match the item's name only). */
	final Map<String, Set<String>> seen = new HashMap<>();
	/* Tools that couldn't be put on: not tried again this job. */
	final Set<String> failed = new HashSet<>();
	boolean used = false;
	public Run(BotContext ctx) {
	    hands = EquipSets.inhands(ctx);
	}
	boolean original(String res) {return(hands.contains(res));}

	public boolean failed(String text) {return((text != null) && failed.contains(norm(text)));}

	/* An item the job's tool handling moved: not a product to store. */
	public boolean mine(String res) {
	    if(original(res))
		return(true);
	    for(Set<String> rs : seen.values()) {
		if(rs.contains(res))
		    return(true);
	    }
	    for(Borrowed b : borrowed) {
		if(b.res.equals(res))
		    return(true);
	    }
	    return(false);
	}
    }

    /* Letters and digits only, lower case: "Stone Axe" and "stoneaxe" compare equal. */
    static String norm(String s) {
	return(s.toLowerCase().replaceAll("[^a-z0-9]", ""));
    }

    /* The name the game shows for an item, or null while it loads. */
    static String title(GItem it) {
	try {
	    ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, it.info());
	    return((nm == null) ? null : nm.str.text);
	} catch(Loading l) {
	    return(null);
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    static String res(WItem w) {
	return(BotContext.itemname(w));
    }

    /*
     * Whether item w is the tool text names. A kind in the tool library: that kind exactly.
     * Else its shown name or its resource name contains the text.
     */
    static boolean matches(WItem w, String text) {
	String t = norm(text);
	if(t.isEmpty())
	    return(false);
	String r = res(w);
	ToolLib.Tool lt = ToolLib.byname(text);
	if(lt != null) {
	    String nm = title(w.item);
	    return(lt.res.equals(r) || ((nm != null) && nm.equalsIgnoreCase(lt.name)));
	}
	if((r != null) && norm(Inv.shortname(r)).contains(t))
	    return(true);
	String nm = title(w.item);
	return((nm != null) && norm(nm).contains(t));
    }

    /* The items in the hands, the belt and the inventory. */
    static List<WItem> oncharacter(BotContext ctx) {
	List<WItem> ret = new ArrayList<>();
	Equipory equ = EquipSets.own(ctx.gui);
	if(equ != null) {
	    synchronized(ctx.ui) {
		ret.addAll(equ.children(WItem.class));
	    }
	}
	synchronized(ctx.ui) {
	    for(GItem.ContentsWindow cw : ctx.gui.children(GItem.ContentsWindow.class)) {
		if((cw.inv instanceof Inventory) && (cw.cont.getparent(Equipory.class) != null))
		    ret.addAll(ctx.items((Inventory)cw.inv));
	    }
	}
	if(ctx.maininv() != null)
	    ret.addAll(ctx.items(ctx.maininv()));
	return(ret);
    }

    /* Resource names text stands for: those of matching items on the character, and seen before. */
    static Predicate<String> isit(BotContext ctx, Run run, String text) {
	Set<String> rs = run.seen.computeIfAbsent(norm(text), k -> new HashSet<>());
	for(WItem w : oncharacter(ctx)) {
	    if(matches(w, text) && (res(w) != null))
		rs.add(res(w));
	}
	ToolLib.Tool lt = ToolLib.byname(text);
	if(lt != null)
	    return(r -> rs.contains(r) || r.equals(lt.res));
	String t = norm(text);
	return(r -> rs.contains(r) || norm(Inv.shortname(r)).contains(t));
    }

    /*
     * Puts on the tool text names for a step. Empty text: nothing is done. Not on the character:
     * fetched from a Tool storage area. Room is made once if the swap fails (a full sack can't
     * come off). False, with the reason logged, when it can't be put on.
     */
    public static boolean wear(BotContext ctx, Run run, String text, String step, Step makeroom) throws Exception {
	if((text == null) || text.trim().isEmpty())
	    return(true);
	text = text.trim();
	if(run.failed(text))
	    return(false);
	run.used = true;
	boolean ok = wear0(ctx, run, text, step, makeroom);
	if(!ok)
	    run.failed.add(norm(text));
	return(ok);
    }

    private static boolean wear0(BotContext ctx, Run run, String text, String step, Step makeroom) throws Exception {
	Predicate<String> isit = isit(ctx, run, text);
	if(EquipSets.worn(ctx, isit) != null)
	    return(true);
	if(!carried(ctx, isit)) {
	    String err = fetch(ctx, run, text);
	    if(err != null) {
		ctx.log("%s: %s", step, err);
		return(false);
	    }
	    isit = isit(ctx, run, text);
	}
	/* A kind the library knows takes both hands: both are freed at once. */
	ToolLib.Tool lt = ToolLib.byname(text);
	boolean two = (lt != null) && (lt.hands == 2);
	Predicate<String> fisit = isit;
	String title = text;
	Callable<String> put = () -> two ? EquipSets.wear(ctx, fisit, title) : EquipSets.wearone(ctx, fisit, run::original, title);
	String err = put.call();
	if((err != null) && (makeroom != null)) {
	    ctx.log("%s: %s; making room and trying again", step, err);
	    makeroom.run();
	    err = put.call();
	}
	if(err != null) {
	    ctx.log("%s: %s", step, err);
	    return(false);
	}
	return(true);
    }

    static boolean carried(BotContext ctx, Predicate<String> isit) {
	for(WItem w : oncharacter(ctx)) {
	    String r = res(w);
	    if((r != null) && isit.test(r))
		return(true);
	}
	return(false);
    }

    static List<Gob> containers(BotContext ctx, Area tiles) {
	return(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)).and(ctx::usable)));
    }

    /* The best matching item in an open container, or null. */
    static WItem best(BotContext ctx, Inventory inv, String text) {
	WItem ret = null;
	for(WItem w : ctx.items(inv)) {
	    if(matches(w, text) && ((ret == null) || (BotContext.q(w) > BotContext.q(ret))))
		ret = w;
	}
	return(ret);
    }

    /*
     * Takes the best tool text names from the Tool storage areas into the inventory.
     * Null when taken, else why not.
     */
    static String fetch(BotContext ctx, Run run, String text) throws Exception {
	try(Timing.Span t = Timing.begin("fetching a tool")) {
	    Areas.Area barea = null;
	    long bcont = -1;
	    double bq = -2;
	    boolean any = false;
	    for(Areas.Area a : ctx.areas.all()) {
		if(!a.has(Areas.TOOLS, null))
		    continue;
		any = true;
		Area tiles = ctx.arrive(a);
		List<Gob> todo = new ArrayList<>(containers(ctx, tiles));
		while(!todo.isEmpty()) {
		    ctx.check();
		    Gob c = ctx.nearest(todo);
		    todo.remove(c);
		    if(!ctx.approach(c, 1.5 * MCache.tilesz.x))
			continue;
		    Inventory inv = ctx.opencontainer(c, 5000);
		    if(inv == null)
			continue;
		    Storing.waitloaded(ctx, inv);
		    WItem w = best(ctx, inv, text);
		    if((w != null) && (BotContext.q(w) > bq)) {
			bq = BotContext.q(w);
			barea = a;
			bcont = c.id;
		    }
		    ctx.closewait(inv);
		}
	    }
	    if(!any)
		return("no " + text + " on the character, and no area with the Tool storage role");
	    if(barea == null)
		return("no " + text + " on the character or in Tool storage");
	    ctx.arrive(barea);
	    Gob c = ctx.ui.sess.glob.oc.getgob(bcont);
	    if((c == null) || !ctx.approach(c, 1.5 * MCache.tilesz.x))
		return("couldn't get back to the container holding the " + text);
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null)
		return("couldn't open the container holding the " + text);
	    Storing.waitloaded(ctx, inv);
	    WItem w = best(ctx, inv, text);
	    if(w == null) {
		ctx.closewindow(inv);
		return("the " + text + " was gone from its container");
	    }
	    String r = res(w);
	    double q = BotContext.q(w);
	    if(ctx.fitcount(ctx.maininv(), BotContext.itemsize(w)) < 1) {
		ctx.closewindow(inv);
		return("no room in the inventory for the " + text);
	    }
	    ctx.note("Taking the %s (q%s) from Tool storage", text, History.num(q));
	    ctx.transfer(w);
	    boolean got = ctx.waitfor(() -> carried(ctx, x -> x.equals(r)), 3000);
	    ctx.closewait(inv);
	    if(!got)
		return("couldn't take the " + text + " out of its container");
	    run.borrowed.add(new Borrowed(r, text, q, barea, bcont));
	    return(null);
	}
    }

    /* The borrowed tool b on the character (worn first), or null. */
    static WItem find(BotContext ctx, Borrowed b) {
	WItem ret = null;
	for(WItem w : oncharacter(ctx)) {
	    if(b.res.equals(res(w)) && ((ret == null) || (Math.abs(BotContext.q(w) - b.q) < Math.abs(BotContext.q(ret) - b.q))))
		ret = w;
	}
	return(ret);
    }

    /* Puts borrowed tool b back into its container (or another in its area). */
    static void putback(BotContext ctx, Borrowed b) throws Exception {
	WItem w = find(ctx, b);
	if(w == null) {
	    ctx.log("Tools: the %s taken from %s isn't on the character any more", b.title, b.area.name);
	    return;
	}
	Area tiles = ctx.arrive(b.area);
	Gob c = ctx.ui.sess.glob.oc.getgob(b.cont);
	List<Gob> conts = new ArrayList<>();
	if(c != null)
	    conts.add(c);
	for(Gob g : containers(ctx, tiles)) {
	    if(g.id != b.cont)
		conts.add(g);
	}
	for(Gob g : conts) {
	    ctx.check();
	    if(!ctx.approach(g, 1.5 * MCache.tilesz.x))
		continue;
	    Inventory inv = ctx.opencontainer(g, 5000);
	    if(inv == null)
		continue;
	    Storing.waitloaded(ctx, inv);
	    w = find(ctx, b);
	    if(w == null) {
		ctx.closewindow(inv);
		return;
	    }
	    Coord sq = ctx.fitslot(inv, BotContext.itemsize(w));
	    if(sq == null) {
		ctx.closewindow(inv);
		continue;
	    }
	    /* A worn sack with items in its squares would drop them. */
	    if(issack(b.res) && (w.parent instanceof Equipory) && !EquipSets.clearsacks(ctx, sacksworn(ctx))) {
		ctx.closewindow(inv);
		ctx.log("Tools: the %s stays on: the inventory has items in the squares it adds", b.title);
		return;
	    }
	    boolean ok;
	    try(AutoCloseable h = Needs.hold()) {
		ctx.take(w);
		ctx.waitfor(ctx::holding, 3000);
		ctx.putheld(inv, sq);
		ok = ctx.waitfor(() -> !ctx.holding(), 3000);
		if(!ok)
		    ctx.putback();
	    }
	    ctx.closewait(inv);
	    if(ok) {
		ctx.note("Put the %s back in %s", b.title, b.area.name);
		return;
	    }
	}
	ctx.log("Tools: no room in %s for the %s; it stays on the character", b.area.name, b.title);
    }

    /* A traveller's sack (fact item.travsack), wherever it is. */
    public static boolean issack(String res) {
	return(EquipSets.issack(res));
    }

    /*
     * Before sacks come off: building materials carried are put back in storage where they can be
     * (whatever is left is moved out of the sacks' squares when one comes off, EquipSets.takeoff).
     */
    public static void storeleft(BotContext ctx) {
	if(sacksworn(ctx) == 0)
	    return;
	java.util.function.Predicate<WItem> mat = w -> BuildBot.material(BotContext.itemname(w));
	int n = Inv.units(ctx, mat);
	if(n == 0)
	    return;
	ctx.log("Tools: putting %d leftover material(s) back in storage before the sacks come off", n);
	try {
	    Storing.away(ctx, mat, true);
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    ctx.log("Tools: couldn't store the leftovers: %s", e.getMessage());
	}
    }

    /* How many sacks the hands hold. */
    public static int sacksworn(BotContext ctx) {
	return(EquipSets.sacksworn(ctx));
    }

    /*
     * A traveller's sack in each hand, for carrying materials: from the belt or the inventory, else
     * the best in a Tool storage area (put back when the job ends, with what the hands held at the
     * start). What the hands held goes to the belt or the inventory. When none can be had it is
     * logged once in the job, and the job carries on with what it has.
     */
    public static void sacks(BotContext ctx) {
	Run run = runs.computeIfAbsent(ctx, Run::new);
	String text = "traveller's sack";
	if(run.failed(text) || (sacksworn(ctx) >= 2))
	    return;
	run.used = true;
	try {
	    while(sacksworn(ctx) < 2) {
		ctx.check();
		int have = 0;
		for(WItem w : oncharacter(ctx)) {
		    if(issack(res(w)))
			have++;
		}
		if(have <= sacksworn(ctx)) {
		    String err = fetch(ctx, run, "Traveller's Sack");
		    if(err != null) {
			ctx.log("Tools: %s; carrying on with %d sack(s) in hand", err, sacksworn(ctx));
			run.failed.add(norm(text));
			return;
		    }
		}
		int n0 = sacksworn(ctx);
		String err = EquipSets.wearone(ctx, Tools::issack, Tools::issack, text, true);
		if((err != null) || (sacksworn(ctx) <= n0)) {
		    ctx.log("Tools: couldn't put on a traveller's sack%s; carrying on with %d in hand", (err != null) ? (": " + err) : "", sacksworn(ctx));
		    run.failed.add(norm(text));
		    return;
		}
	    }
	    ctx.note("Traveller's sacks in both hands for carrying materials");
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
    }

    /* The runs of jobs whose tools were picked (Choose tools), until the job ends. */
    private static final Map<BotContext, Run> runs = Collections.synchronizedMap(new WeakHashMap<>());

    /*
     * Puts on a tool of a kind (an EquipSets title: axe, shovel, pickaxe, saw). With the job's Choose
     * tools on and a tool picked for the kind, that one, as wear does. Else isit's, as EquipSets.wear.
     * Null when it is on, else why not.
     */
    public static String put(BotContext ctx, Predicate<String> isit, String kind) {
	String pick = ctx.toolpicks.get(kind);
	if((pick == null) || pick.trim().isEmpty())
	    return(EquipSets.wear(ctx, isit, kind));
	Run run = runs.computeIfAbsent(ctx, Run::new);
	try {
	    if(wear(ctx, run, pick, kind, null))
		return(null);
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
	return("couldn't put on the " + pick.trim() + " (the bot log says why)");
    }

    /* After a job whose tools were picked: as finish(ctx, run). */
    public static void finish(BotContext ctx) throws Exception {
	Run run = runs.remove(ctx);
	if(run != null)
	    finish(ctx, run);
    }

    /* After the job: borrowed tools back to Tool storage, and what the hands held at the start back on. */
    public static void finish(BotContext ctx, Run run) throws Exception {
	if(!run.used)
	    return;
	/* Sacks coming off (borrowed ones going back, or the start's hands going back on): leftover building materials are stored first. */
	boolean off = false;
	for(Borrowed b : run.borrowed)
	    off |= issack(b.res);
	for(String r : run.hands)
	    off |= !issack(r);
	if(off)
	    storeleft(ctx);
	for(Borrowed b : run.borrowed)
	    putback(ctx, b);
	run.borrowed.clear();
	List<String> want = new ArrayList<>(run.hands);
	for(String r : EquipSets.inhands(ctx))
	    want.remove(r);
	for(String r : want) {
	    String err = EquipSets.wearone(ctx, r::equals, run::original, Inv.shortname(r), true);
	    if(err != null)
		ctx.log("Tools: couldn't put the %s back on: %s", Inv.shortname(r), err);
	}
    }
}
