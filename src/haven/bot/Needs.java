package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * Drinking while a bot runs (from BotContext.check()) and while the character is played by hand
 * (handtick). Skipped while an item is held or a ghost is up. Milk first, water only for stamina.
 */
public class Needs {
    public static boolean drinkon, water;
    public static int drinkat;
    /* Stamina to drink up to; drinking is stopped there (milk never stops by itself). */
    public static int drinkto;
    /* Energy to start drinking milk at, and to drink up to (milk raises energy too). */
    public static int energyat, energyto;
    /* Drinking with no job running, at the same levels. */
    public static boolean handon;
    static {reload();}

    /* Also read again by the Scheduler, a separate program, before it shows them. */
    public static void reload() {
	drinkon = Utils.getprefb("mc-drink-on", true);
	drinkat = Utils.clip(Utils.getprefi("mc-drink-at", 50), 5, 95);
	water = Utils.getprefb("mc-drink-water", true);
	drinkto = Utils.clip(Utils.getprefi("mc-drink-to", 95), 10, 100);
	energyat = Utils.clip(Utils.getprefi("mc-energy-at", 50), 5, 95);
	energyto = Utils.clip(Utils.getprefi("mc-energy-to", 90), 10, 100);
	handon = Utils.getprefb("mc-drink-hand", true);
    }

    public static void setdrinkon(boolean on) {drinkon = on; Utils.setprefb("mc-drink-on", on);}
    public static void setdrinkat(int pct) {drinkat = Utils.clip(pct, 5, 95); Utils.setprefi("mc-drink-at", drinkat);}
    public static void setwater(boolean on) {water = on; Utils.setprefb("mc-drink-water", on);}
    public static void setdrinkto(int pct) {drinkto = Utils.clip(pct, 10, 100); Utils.setprefi("mc-drink-to", drinkto);}
    public static void setenergyat(int pct) {energyat = Utils.clip(pct, 5, 95); Utils.setprefi("mc-energy-at", energyat);}
    public static void setenergyto(int pct) {energyto = Utils.clip(pct, 10, 100); Utils.setprefi("mc-energy-to", energyto);}
    public static void sethandon(boolean on) {handon = on; Utils.setprefb("mc-drink-hand", on);}

    /* Per bot context: busy (re-entry from checks inside drinking), and timing. */
    private static final Map<BotContext, long[]> state = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> busy = ThreadLocal.withInitial(() -> false);

    /* Called from BotContext.check(): drinks if stamina or energy is low. */
    /* Steps that must not be cut by a drink (a tool swap) hold it off. */
    private static final ThreadLocal<int[]> held = ThreadLocal.withInitial(() -> new int[1]);

    public static AutoCloseable hold() {
	held.get()[0]++;
	return(() -> held.get()[0]--);
    }

    /* Work that goes on while drinking (building at a sign): no step aside first. */
    private static final ThreadLocal<int[]> inplace = ThreadLocal.withInitial(() -> new int[1]);

    public interface Held extends AutoCloseable {
	public void close();
    }

    /* Run while a drink goes on in place, for work that must keep watching (the room left while a survey digs). */
    private static final ThreadLocal<Runnable> during = new ThreadLocal<>();

    private static final ThreadLocal<boolean[]> induring = ThreadLocal.withInitial(() -> new boolean[1]);

    /* Runs the watch, if one is set, from every wait of the job's thread (menus, the drink, its end). */
    static void tick() {
	Runnable w = during.get();
	boolean[] in = induring.get();
	if((w == null) || in[0])
	    return;
	in[0] = true;
	try {
	    w.run();
	} finally {
	    in[0] = false;
	}
    }

    public static Held inplace(Runnable watch) {
	Runnable was = during.get();
	during.set(watch);
	Held h = inplace();
	return(() -> {h.close(); during.set(was);});
    }

    public static Held inplace() {
	inplace.get()[0]++;
	return(() -> inplace.get()[0]--);
    }

    public static void tick(BotContext ctx) {
	if(!drinkon || busy.get() || (held.get()[0] > 0))
	    return;
	long now = System.currentTimeMillis();
	/* An item just picked up may not show on the cursor yet: holding() can't see it. */
	if(now - ctx.lasttake < 2000)
	    return;
	long[] st = state.computeIfAbsent(ctx, k -> new long[] {0, 0});
	/* Look at most twice a second; after a failed try, wait a minute. */
	if((now < st[0]) || (now < st[1]))
	    return;
	st[0] = now + 500;
	double stam = ctx.stamina(), en = ctx.energy();
	boolean stamlow = (stam >= 0) && (stam * 100 < drinkat);
	boolean enlow = (en >= 0) && (en * 100 < energyat);
	if(!stamlow && !enlow)
	    return;
	if(ctx.holding() || ctx.placing())
	    return;
	busy.set(true);
	try {
	    /* Stop whatever the character is doing first: drinking doesn't start mid-action. */
	    if(inplace.get()[0] == 0)
		stepaside(ctx);
	    else
		ctx.note("Drinking without stopping the work");
	    if(!drink(ctx, stamlow, enlow))
		st[1] = now + 60000;
	} finally {
	    busy.set(false);
	}
    }

    /* Set on the thread of a hand-play drink: no refill trip, and the drink is left alone once the character walks. */
    private static final ThreadLocal<Boolean> hand = ThreadLocal.withInitial(() -> false);
    private static double handt = 0;
    private static volatile long handwait = 0;

    /*
     * From BotManager.tick on the UI thread. With no job or quick action running, a low meter starts
     * a drink in place on a quick thread, also while an hourglass runs. Looks once a second.
     */
    public static void handtick(BotManager mgr, double dt) {
	handt += dt;
	if(handt < 1)
	    return;
	handt = 0;
	long now = System.currentTimeMillis();
	if(!drinkon || !handon || (now < handwait) || !mgr.idle())
	    return;
	GameUI gui = mgr.gui;
	double stam = BotContext.meter(gui, "stam"), en = BotContext.meter(gui, "nrj");
	boolean stamlow = (stam >= 0) && (stam * 100 < drinkat);
	boolean enlow = (en >= 0) && (en * 100 < energyat);
	if(!stamlow && !enlow)
	    return;
	/* Not while something is on the cursor, a ghost is up or a menu is open: those are the player's. */
	if(!gui.hand.isEmpty() || ((gui.map != null) && gui.map.placingready()) || !gui.ui.root.children(FlowerMenu.class).isEmpty())
	    return;
	/* Not within a second of a click or key. Walking is fine if the walk is long enough to drink on. */
	if(Utils.rtime() - gui.ui.lastevent < 1.0)
	    return;
	double left = walkleft(gui);
	if((left >= 0) && (left <= WALKTILES * MCache.tilesz.x))
	    return;
	handwait = now + 5000;
	mgr.quick("Drinking", ctx -> {
		hand.set(true);
		busy.set(true);
		inplace.get()[0]++;
		try {
		    /* The same flask can offer Drink a moment later: soon again, not a minute. */
		    if(!drink(ctx, stamlow, enlow))
			handwait = System.currentTimeMillis() + 10000;
		} finally {
		    inplace.get()[0]--;
		    busy.set(false);
		    hand.set(false);
		}
	    });
    }

    /* A walk shorter than this (to the clicked spot) ends too soon to drink on. */
    public static final double WALKTILES = 10;

    /* The player's last left click on the map: the walk's end, as the server rarely sends one. */
    private static volatile Coord2d walkto = null;

    public static void mapclick(Coord2d mc, int button) {
	if(button == 1)
	    walkto = mc;
    }

    /* How far the character still has to walk to where it was sent. -1 standing, 0 unknown. */
    static double walkleft(GameUI gui) {
	Gob pl = (gui.map == null) ? null : gui.map.player();
	if(pl == null)
	    return(-1);
	Moving m = pl.getattr(Moving.class);
	if(m == null)
	    return(-1);
	Coord2d to = walkto;
	if(to != null)
	    return(pl.rc.dist(to));
	if(m instanceof LinMove) {
	    LinMove lm = (LinMove)m;
	    if(Double.isNaN(lm.e) || (lm.e < 0))
		return(0);
	    return(lm.v.abs() * Math.max(0, lm.e - lm.t));
	}
	if(m instanceof Homing)
	    return(pl.rc.dist(((Homing)m).tc));
	return(0);
    }

    /* Played by hand: a click or key since t (the player's new click ends a drink). */
    private static boolean clicked(BotContext ctx, double t) {
	return(hand.get() && (ctx.ui.lastevent > t));
    }

    /*
     * While a drink's own menu is on its way and picked, it is not drawn and takes no clicks
     * (FlowerMenu hook), so a click meant for the map can't land on Empty.
     */
    private static volatile long guarduntil = 0;

    public static boolean menuguard() {
	return(System.currentTimeMillis() < guarduntil);
    }

    /* Opens the item's menu and picks opt, guarded. A miss logs the options the menu had. */
    static boolean pick(BotContext ctx, GItem it, String opt) {
	guarduntil = System.currentTimeMillis() + 3000;
	try {
	    /* A menu still closing from the last container would be read as this one's. */
	    FlowerMenu stale = ctx.flowermenu();
	    if(stale != null)
		ctx.closemenu();
	    /* A right-click with something held would use it on the container instead of opening its menu. */
	    ctx.emptyhand(null);
	    ctx.touch();
	    synchronized(ctx.ui) {it.wdgmsg("iact", Coord.z, 0);}
	    String[] seen = {null};
	    ctx.waitfor(() -> {
		    FlowerMenu m = ctx.flowermenu();
		    if((m == null) || (m == stale) || (m.opts == null))
			return(false);
		    List<String> nm = new ArrayList<>();
		    for(FlowerMenu.Petal p : m.opts)
			nm.add(p.name);
		    seen[0] = String.join(", ", nm);
		    return(true);
		}, 2500);
	    if(ctx.choose(opt, 100))
		return(true);
	    ctx.log("No \"%s\" on %s: %s", opt, name(it), (seen[0] == null) ? "no menu came" : ("menu had " + seen[0]));
	    return(false);
	} finally {
	    guarduntil = 0;
	}
    }

    private static String name(GItem it) {
	String nm = resname(it);
	return((nm == null) ? "?" : nm.substring(nm.lastIndexOf('/') + 1));
    }

    /* Litres below which a container no longer offers Drink (one mouthful is 0.05 l). */
    private static final double DREGS = 0.045;

    private static double amount(GItem it) {
	String l = liquid(it);
	return((l == null) ? 0 : Swill.number(l));
    }

    /*
     * Ends a drink and, played by hand, checks it ended: the container still going down 1.5 s on
     * means it didn't, and it is ended again. Working on: Sip first. Walking by hand: a click on the spot walked to,
     * which keeps the walk. Else a ground click where the character stands.
     */
    static void enddrink(BotContext ctx, GItem it) {
	/* A bot's own clicks don't cancel a drink by surprise: ended once, not checked. */
	if(!hand.get()) {
	    /* An emptied container has ended the drink itself, and offers no Sip: nothing to end. */
	    if((liquid(it) == null) || (amount(it) <= 0.001))
		return;
	    if((inplace.get()[0] == 0) || !sip(ctx, it))
		ctx.stopaction();
	    return;
	}
	for(int i = 0; i < 3; i++) {
	    Coord2d to = walkto;
	    boolean sipped = (i == 0) && (inplace.get()[0] > 0) && sip(ctx, it);
	    if(!sipped && hand.get() && ctx.moving() && (to != null))
		ctx.clickmap(to);
	    else if(!sipped)
		ctx.stopaction();
	    ctx.sleep(1500);
	    double a = amount(it);
	    ctx.sleep(1500);
	    if(amount(it) >= a - 0.001)
		return;
	    ctx.log("Still drinking at %s; ending it again", levels(ctx));
	}
    }

    /* Sip from it: the drink going on ends with one mouthful. False when Sip wasn't offered. */
    static boolean sip(BotContext ctx, GItem it) {
	return(pick(ctx, it, GameFacts.s("menu.sip")));
    }

    /* Ends the current action with a short step to a clear spot beside the character. */
    static void stepaside(BotContext ctx) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return;
	double d = MCache.tilesz.x * 0.6;
	Coord2d to = null;
	for(Coord2d dir : new Coord2d[] {Coord2d.of(1, 0), Coord2d.of(-1, 0), Coord2d.of(0, 1), Coord2d.of(0, -1)}) {
	    Coord2d c = me.add(dir.mul(d));
	    if(ctx.clearline(c, Collections.emptySet())) {
		to = c;
		break;
	    }
	}
	if(to == null) {
	    ctx.stopaction();
	} else {
	    ctx.note("Stepping aside to drink");
	    ctx.clickmap(to);
	    ctx.waitfor(ctx::moving, 800);
	    ctx.waitfor(() -> !ctx.moving(), 3000);
	}
	ctx.waitfor(() -> ctx.gui.prog == null, 2000);
	ctx.sleep(200);
    }

    /* The liquid in a container item ("Milk", "Water"...), or null if none or not known yet. */
    public static String liquid(GItem it) {
	try {
	    for(ItemInfo inf : it.info()) {
		if(inf instanceof ItemInfo.Contents) {
		    for(ItemInfo s : ((ItemInfo.Contents)inf).sub) {
			if(s instanceof ItemInfo.Name)
			    return(((ItemInfo.Name)s).str.text);
		    }
		}
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	}
	return(null);
    }

    public static boolean ismilk(String l) {return((l != null) && l.toLowerCase().contains("milk"));}
    public static boolean iswater(String l) {return((l != null) && l.toLowerCase().contains("water"));}

    /*
     * Containers we may drink from, best first: milk, then water (if
     * allowed). From the main inventory, the belt and the hands.
     */
    public static List<GItem> drinks(BotContext ctx) {
	List<GItem> milk = new ArrayList<>(), wat = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(GItem it : ctx.gui.children(GItem.class)) {
		if(!mine(ctx, it))
		    continue;
		String l = liquid(it);
		if(ismilk(l))
		    milk.add(it);
		else if(water && iswater(l))
		    wat.add(it);
	    }
	}
	milk.addAll(wat);
	return(milk);
    }

    /* Drinking containers (resource name fragments). */
    public static final String[] VESSELS = {"waterskin", "waterflask", "kuksa", "glassjug", "jug", "bucket"};

    private static String resname(GItem it) {
	try {
	    return(it.resource().name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /*
     * Whether the item is on the character: main inventory, equipment, or
     * inside an equipped item. A belt's inventory is in its own contents
     * window, so that is followed back to its item.
     */
    private static boolean mine(BotContext ctx, GItem it) {
	for(int depth = 0; (it != null) && (depth < 4); depth++) {
	    if((it.parent == ctx.gui.maininv) || (it.getparent(Equipory.class) != null))
		return(true);
	    GItem.ContentsWindow cw = it.getparent(GItem.ContentsWindow.class);
	    it = (cw == null) ? null : cw.cont;
	}
	return(false);
    }

    /* Our drinking containers that can take milk (or water): empty ones, and ones already holding it. */
    public static List<GItem> vessels(BotContext ctx, boolean milk) {
	List<GItem> ret = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(GItem it : ctx.gui.children(GItem.class)) {
		String nm = resname(it);
		if((nm == null) || !mine(ctx, it))
		    continue;
		boolean v = false;
		for(String s : VESSELS)
		    v |= nm.contains(s);
		String l = liquid(it);
		if(v && ((l == null) || (milk ? ismilk(l) : iswater(l))))
		    ret.add(it);
	    }
	}
	return(ret);
    }

    /* Areas with the Drinking hub role, nearest first. */
    public static List<Areas.Area> hubs(BotContext ctx) {
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	List<Areas.Area> ret = new ArrayList<>();
	Map<Areas.Area, Double> dist = new HashMap<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has(Areas.DRINKHUB, null))
		continue;
	    ret.add(a);
	    dist.put(a, (here == null) ? 0 : ctx.lc.dist(here, a.center()));
	}
	ret.sort(Comparator.comparingDouble(dist::get));
	return(ret);
    }

    /* Run once the character is home after the hearth fire trip, before the hubs (the clay bot stores its clay). */
    public interface Athome {
	public void run(BotContext ctx) throws Exception;
    }

    private static final ThreadLocal<Athome> athome = new ThreadLocal<>();

    public static Held athome(Athome h) {
	Athome prev = athome.get();
	athome.set(h);
	return(() -> athome.set(prev));
    }

    /*
     * Refills drinking vessels at the Drinking hubs, nearest first (with no hub in the work's
     * network, after the trip home to the hearth fire), moving on
     * when one runs out. Milk first; water from the hubs' water barrels only
     * when no hub had milk and water is allowed. Walks back after. False if
     * nothing was filled.
     */
    public static boolean refill(BotContext ctx) {
	/*
	 * The hub is arrived at like any area, which would make it the work area: kept as it
	 * was, so every later trip back also ends at the work area's arrival waypoint (owner,
	 * 2026-12-18: the second refill of a run walked straight back and got stuck).
	 */
	Areas.Area wa = ctx.workarea;
	haven.Area wt = ctx.worktiles;
    	try(Timing.Span t = Timing.begin("refilling drinks")) {
    	    return(refill0(ctx));
    	} finally {
	    ctx.workarea = wa;
	    ctx.worktiles = wt;
	}
    }

    private static boolean refill0(BotContext ctx) {
	List<Areas.Area> hubs = hubs(ctx);
	if(hubs.isEmpty()) {
	    Notify.alert("drinkhub", "Out of milk, and no area has the Drinking hub role to refill at");
	    ctx.log("Out of milk, and no area has the Drinking hub role to refill at");
	    return(false);
	}
	if(vessels(ctx, true).isEmpty() && (!water || vessels(ctx, false).isEmpty())) {
	    ctx.log("Out of milk, but no waterskin, jug or bucket to fill at %s", hubs.get(0).name);
	    return(false);
	}
	/* Drinking in place leaves the work going: it would hold the character where it stands. */
	if(inplace.get()[0] > 0) {
	    ctx.stopaction();
	    ctx.waitfor(() -> !ctx.busy(), 2000);
	}
	Locator.Loc back;
	try {
	    back = ctx.lc.here();
	} catch(Loading l) {
	    back = null;
	}
	/* Working in an area: back by its arrival waypoint, which the routes reach, then on to the spot. */
	int arr = -1;
	Coord2d me = ctx.mypos();
	if((ctx.workarea != null) && (ctx.worktiles != null) && (me != null)) {
	    haven.Area w = ctx.worktiles;
	    if(haven.Area.corn(w.ul.sub(10, 10), w.br.add(10, 10)).contains(BotContext.tileof(me)))
		arr = Arrival.node(ctx.workarea);
	}
	/* Else the area it stands in that has an arrival waypoint (a side trip replaced the work area). */
	if((arr < 0) && (me != null)) {
	    Coord tc = BotContext.tileof(me);
	    for(Areas.Area z : ctx.areas.all()) {
		int n = Arrival.node(z);
		if((n < 0) || (ctx.graph.node(n) == null))
		    continue;
		try {
		    haven.Area t = z.tiles(ctx.lc);
		    if((t != null) && t.contains(tc)) {
			arr = n;
			break;
		    }
		} catch(Loading l) {
		}
	    }
	}
	/*
	 * No Drinking hub in the network the bot works in: home to the hearth fire first, the hubs from
	 * there, and back over the networks after. A hub in the same network is walked to.
	 */
	String worknet = (ctx.workarea != null) ? Networks.of(ctx.workarea, ctx.graph, ctx.lc) : null;
	if(worknet == null)
	    worknet = Networks.here(ctx, 30 * MCache.tilesz.x);
	String homefrom = null;
	if(worknet != null) {
	    List<Areas.Area> local = new ArrayList<>();
	    for(Areas.Area h : hubs) {
		if(worknet.equals(Networks.of(h, ctx.graph, ctx.lc)))
		    local.add(h);
	    }
	    if(local.isEmpty()) {
		ctx.log("Out of milk: no Drinking hub in %s; travelling home to the hearth fire", worknet);
		ctx.note("Travelling home for milk");
		if(!Travel.home(ctx)) {
		    Notify.alert("drinkhome", "Out of milk: the trip home to the hearth fire didn't move the character (no Drinking hub in %s)", worknet);
		    return(false);
		}
		homefrom = worknet;
		Athome h = athome.get();
		if(h != null) {
		    try {
			h.run(ctx);
		    } catch(RuntimeException e) {
			throw(e);
		    } catch(Exception e) {
			throw(new RuntimeException(e));
		    }
		}
		hubs = hubs(ctx);
	    } else {
		hubs = local;
	    }
	}
	int milk = 0, wat = 0;
	unreached.set(false);
	readhubs.get().clear();
	List<GItem> todo = vessels(ctx, true);
	for(Areas.Area hub : hubs) {
	    if(todo.isEmpty())
		break;
	    ctx.log("Out of milk: getting more from %s", hub.name);
	    int n = todo.size();
	    todo = fillat(ctx, hub, todo, true);
	    milk += n - todo.size();
	}
	/* Not reached: whether it has milk isn't known, so no water instead and no "no milk" alert. */
	if((milk == 0) && unreached.get()) {
	    ctx.log("Couldn't reach the Drinking hub%s; trying again in a minute", (hubs.size() == 1) ? "" : "s");
	    goback(ctx, back, arr, homefrom);
	    return(false);
	}
	if((milk == 0) && water) {
	    todo = vessels(ctx, false);
	    for(Areas.Area hub : hubs) {
		if(todo.isEmpty())
		    break;
		int n = todo.size();
		todo = fillat(ctx, hub, todo, false);
		wat += n - todo.size();
	    }
	}
	if(milk > 0)
	    ctx.log("Filled %d container(s) with milk", milk);
	else if(wat > 0)
	    ctx.log("No milk in the Drinking hubs: filled %d container(s) with water", wat);
	else
	    ctx.log("No milk%s in the Drinking hubs", water ? " or water" : "");
	if((milk == 0) && (wat == 0))
	    Notify.alert("drinkhub", "The Drinking hubs have no milk%s left to refill with", water ? " or water" : "");
	else
	    refillpost(ctx, hubs, milk, wat);
	goback(ctx, back, arr, homefrom);
	return((milk + wat) > 0);
    }

    /* Back to where the refill started; from home, over the networks to net first. */
    private static void goback(BotContext ctx, Locator.Loc back, int arr, String net) {
	if(net != null) {
	    ctx.note("Going back to %s", net);
	    Networks.go(ctx, net, "");
	}
	if(back != null) {
	    ctx.note("Going back to where the bot was");
	    ctx.nav.go(back, 2 * MCache.tilesz.x, null, arr);
	}
    }

    /*
     * Fills the vessels in todo at hub: milk from its barrels and cisterns
     * (read first), or water from its water barrels. Returns those not filled.
     */
    /*
     * Every refill by a bot or script posts the milk left in the Drinking hubs
     * (#information, kind "milk", !mute milk turns it off).
     */
    private static void refillpost(BotContext ctx, List<Areas.Area> hubs, int milk, int wat) {
	String job = null;
	try {
	    job = ctx.mgr().currentjob();
	} catch(RuntimeException e) {
	}
	List<String> lines = new ArrayList<>();
	lines.add("🥛 **Milk refill" + ((job == null) ? "" : (": " + job)) + "**");
	if(milk > 0)
	    lines.add(String.format("Filled %d container(s) with milk", milk));
	else
	    lines.add(String.format("No milk in the Drinking hubs: filled %d container(s) with water", wat));
	lines.addAll(Milk.left(hubs, readhubs.get()));
	/* The refill post shows the hubs only, with the change over the last 24 hours (!milk has the rest). */
	String day = Milk.day();
	if(day != null)
	    lines.add(day);
	ctx.log("Refill post: %s", String.join(" / ", lines.subList(1, lines.size())));
	Notify.post("milk", lines);
    }

    /* The hubs read during the refill going on. */
    private static final ThreadLocal<Set<String>> readhubs = ThreadLocal.withInitial(HashSet::new);

    /* Set when a hub couldn't be reached during the refill going on. */
    private static final ThreadLocal<Boolean> unreached = ThreadLocal.withInitial(() -> false);

    private static List<GItem> fillat(BotContext ctx, Areas.Area hub, List<GItem> todo, boolean milk) {
	List<GItem> left = new ArrayList<>(todo);
	try {
	    List<Gob> full = new ArrayList<>();
	    Map<Gob, Double> litres = new HashMap<>();
	    if(milk) {
		/* Every barrel and cistern of milk there, read (also recorded for !milk and the setpoint). */
		List<Milk.Src> srcs = Milk.read(ctx, hub);
		readhubs.get().add(hub.name);
		List<String> seen = new ArrayList<>();
		for(Milk.Src s : srcs)
		    seen.add(String.format(java.util.Locale.ROOT, "%s %.0f l%s", s.cistern ? "cistern" : "barrel", s.l, s.kind.isEmpty() ? "" : (" " + s.kind)));
		ctx.log("Refill at %s: %s", hub.name, seen.isEmpty() ? "no milk barrel or cistern read" : String.join(", ", seen));
		for(Milk.Src s : srcs) {
		    if(s.l > 0.5) {
			full.add(s.g);
			litres.put(s.g, s.l);
		    }
		}
		if(full.isEmpty())
		    ctx.log("No barrel or cistern with milk in %s", hub.name);
	    } else {
		for(Gob b : Barrels.inarea(ctx, ctx.arrive(hub)))
		    if(Barrels.watery(b)) full.add(b);
		if(full.isEmpty())
		    ctx.log("No barrel of water in %s", hub.name);
	    }
	    for(GItem v : todo) {
		ctx.check();
		Gob b = milk ? lowest(ctx, full, litres) : ctx.nearest(full);
		if(b == null)
		    break;
		if(!ctx.approach(b, 1.5 * MCache.tilesz.x)) {
		    ctx.log("Can't get to the %s at %s", milk ? "milk" : "water", b.rc);
		    full.remove(b);
		    continue;
		}
		boolean ok = fill(ctx, v, b, milk);
		if(!ok) {
		    ctx.log("Refill: the %s at %s didn't fill the %s", milk ? "milk" : "water", BotContext.tileof(b.rc), name(v));
		    full.remove(b);	/* Ran dry, or won't fill from it: the next one. */
		    Gob nb = milk ? lowest(ctx, full, litres) : ctx.nearest(full);
		    if((nb != null) && ctx.approach(nb, 1.5 * MCache.tilesz.x))
			ok = fill(ctx, v, nb, milk);
		}
		if(ok)
		    left.remove(v);
	    }
	    /* What is left, for the order setpoint. */
	    if(milk && (left.size() < todo.size()))
		Milk.read(ctx, hub);
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    ctx.log("Couldn't get %s from %s: %s", milk ? "milk" : "water", hub.name, e.getMessage());
	    unreached.set(true);
	}
	return(left);
    }

    /* The milk barrel or cistern holding the least, so one is emptied before the next; on a tie, the nearest. */
    private static Gob lowest(BotContext ctx, List<Gob> full, Map<Gob, Double> litres) {
	Coord2d me = ctx.mypos();
	Gob best = null;
	for(Gob g : full) {
	    if(best == null) {
		best = g;
		continue;
	    }
	    double l = litres.get(g), bl = litres.get(best);
	    if((l < bl - 0.5) || ((Math.abs(l - bl) <= 0.5) && (me != null) && (g.rc.dist(me) < best.rc.dist(me))))
		best = g;
	}
	return(best);
    }

    /* Fills container v from barrel or cistern b (player next to it) and puts it back where it was. */
    private static boolean fill(BotContext ctx, GItem v, Gob b, boolean milk) {
	/* The container is taken onto the cursor: something already there would be swapped in instead. */
	if(!ctx.emptyhand(r -> (r != null) && r.equals(GameFacts.s("item.soil")))) {
	    ctx.log("Can't fill: something is on the cursor and doesn't fit back in the inventory");
	    return(false);
	}
	Widget home = v.parent;
	Coord slot = null;
	if(home instanceof Inventory) {
	    for(WItem w : ctx.items((Inventory)home)) {
		if(w.item == v)
		    slot = w.c.sub(1, 1).div(Inventory.sqsz);
	    }
	}
	synchronized(ctx.ui) {v.wdgmsg("take", Coord.z);}
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(false);
	ctx.itemactgob(b, 0);
	boolean ok = ctx.waitfor(() -> {
		WItem h = ctx.gui.vhand;
		if(h == null)
		    return(false);
		String l = liquid(h.item);
		return(milk ? ismilk(l) : iswater(l));
	    }, 4000);
	/* Back where it came from: its inventory slot (main or belt), or the equipment (hands). */
	synchronized(ctx.ui) {
	    if((home instanceof Inventory) && (slot != null))
		home.wdgmsg("drop", slot);
	    else if(home instanceof Equipory)
		home.wdgmsg("drop", -1);
	}
	if(!ctx.waitfor(() -> !ctx.holding(), 3000))
	    ctx.putback();
	return(ok);
    }

    /* Stamina at or above its "drink up to" level? */
    private static boolean stamok(BotContext ctx) {
	double s = ctx.stamina();
	return((s < 0) || (s * 100 >= drinkto));
    }

    /* Energy at or above its "drink up to" level (or unknown)? */
    private static boolean enok(BotContext ctx) {
	double e = ctx.energy();
	return((e < 0) || (e * 100 >= energyto));
    }

    private static String levels(BotContext ctx) {
	double s = ctx.stamina(), e = ctx.energy();
	return(String.format("stamina %d%%%s", Math.round(s * 100), (e < 0) ? "" : String.format(", energy %d%%", Math.round(e * 100))));
    }

    /*
     * Drinks until stamina and energy reach their targets, going through the
     * containers and refilling once. Water only counts for stamina. False if
     * there was nothing to drink.
     */
    public static boolean drink(BotContext ctx) {
	return(drink(ctx, !stamok(ctx), !enok(ctx)));
    }

    /*
     * forstam/foren: what made it drink. Stamina only: stops once stamina is
     * back up (energy takes long and is needed less often). Energy: milk until
     * energy is back up.
     */
    public static boolean drink(BotContext ctx, boolean forstam, boolean foren) {
    	try(Timing.Span t = Timing.begin("drinking")) {
    	    return(drink0(ctx, forstam, foren));
    	}
    }

    private static boolean drink0(BotContext ctx, boolean forstam, boolean foren) {
	BooleanSupplier done = () -> (!forstam || stamok(ctx)) && (!foren || enok(ctx));
	double s0 = ctx.stamina(), e0 = ctx.energy();
	String start = levels(ctx);
	/* No milk on us: fetch more from a Drinking hub first (with none, an alert). */
	boolean anymilk = false;
	for(GItem it : drinks(ctx))
	    anymilk |= ismilk(liquid(it));
	/* Played by hand: never a trip to a hub, an alert instead. */
	boolean refilled = hand.get();
	if(!anymilk && refilled)
	    Notify.alert("drinkhand", "%s and no milk on the character: refill at a Drinking hub", start);
	if(!anymilk && !refilled) {
	    refill(ctx);
	    refilled = true;
	}
	if(drinks(ctx).isEmpty()) {
	    Notify.alert("drink", "%s and nothing to drink (no milk%s on the character)", start, water ? " or water" : "");
	    ctx.log("%s: nothing to drink (%s). Trying again in a minute.", start,
		    water ? "no milk or water in the inventory, belt or hands" : "no milk in the inventory, belt or hands; water is turned off");
	    return(false);
	}
	/* Containers that gave nothing this time (no Drink option, or nothing
	 * moved): not tried again. Empty ones drop out of drinks() by
	 * themselves, as they hold no liquid any more. */
	Set<GItem> spent = new HashSet<>();
	for(int round = 0; round < 12; round++) {
	    ctx.check();
	    if(done.getAsBoolean())
		break;
	    /* Only milk helps energy: water only while stamina is short. */
	    boolean waterok = forstam && !stamok(ctx);
	    GItem it = null;
	    for(GItem c : drinks(ctx)) {
		if(!spent.contains(c) && (waterok || ismilk(liquid(c)))) {
		    it = c;
		    break;
		}
	    }
	    if(it == null) {
		/* All milk gone and still below the levels: one more refill. */
		if(!refilled) {
		    refilled = true;
		    if(refill(ctx))
			continue;
		}
		break;
	    }
	    String l = liquid(it);
	    /*
	     * Less than one mouthful (0.05 l) offers no Drink, only Empty, and a container with a drop of
	     * another milk in it isn't topped up at the hub: poured out, so the next refill fills it.
	     */
	    double left = amount(it);
	    if((left > 0) && (left < DREGS)) {
		GItem dregs = it;
		ctx.log("Emptying the last %s out of the %s, so it is refilled on the next trip", (l == null) ? "drop" : l.toLowerCase(), name(it));
		if(!pick(ctx, it, GameFacts.s("menu.emptydrink")) || !ctx.waitfor(() -> liquid(dregs) == null, 3000))
		    spent.add(it);
		continue;
	    }
	    double sb = ctx.stamina(), eb = ctx.energy();
	    ctx.log("%s: drinking %s", levels(ctx), (l == null) ? "?" : l.toLowerCase());
	    double t0 = Utils.rtime();
	    if(!pick(ctx, it, GameFacts.s("menu.drink"))) {
		/* The player's click closed it: stop. Else the next container. */
		if(clicked(ctx, t0))
		    break;
		spent.add(it);
		continue;
	    }
	    boolean milk = ismilk(l);
	    /* Drinking goes on by itself: wait until the levels are reached, or
	     * nothing rises any more (this container ran dry, or drinking
	     * ended). Water: stamina only. */
	    double ls = ctx.stamina(), le = ctx.energy();
	    long still = System.currentTimeMillis(), end = still + 90000;
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(300);
		Runnable w = during.get();
		if(w != null)
		    w.run();
		if(done.getAsBoolean() || clicked(ctx, t0))
		    break;
		double s = ctx.stamina(), e = ctx.energy();
		if((s > ls + 0.001) || (e > le + 0.001)) {
		    ls = Math.max(ls, s);
		    le = Math.max(le, e);
		    still = System.currentTimeMillis();
		} else if(System.currentTimeMillis() - still > 2000) {
		    break;
		}
	    }
	    /* Milk can be drunk on and on: always end the drinking here. While working on, by a Sip,
	     * which takes the drink's place and ends by itself; else a click where the character stands. */
	    /*
	     * Still short and milk left: the drink ended with the action it was drunk during (an
	     * hourglass shorter than the drink). Nothing to end then, it is started again at once.
	     */
	    boolean took = clicked(ctx, t0);
	    boolean cutshort = !took && !done.getAsBoolean() && (liquid(it) != null) && (round < 11);
	    /*
	     * Played by hand: the player's click ended it already.
	     */
	    if(!took && !cutshort)
		enddrink(ctx, it);
	    if(took)
		break;
	    ctx.sleep(400);
	    /* Milk drunk, for an order's cost: what the vessel held before less what it holds now. */
	    if(milk && (l != null)) {
		String l2 = liquid(it);
		double b0 = Swill.number(l), b1 = (l2 == null) ? 0 : Math.max(0, Swill.number(l2));
		if(b0 > 0)
		    AutoRun.use("milk", b0 - b1);
	    }
	    if((ctx.stamina() <= sb + 0.005) && (ctx.energy() <= eb + 0.005))
		spent.add(it);	/* Gave nothing: don't keep trying it. */
	    else if(cutshort)
		ctx.note("The drink was cut short; drinking again");
	    else if(liquid(it) == null)
		ctx.log("That one is empty; moving on to the next");
	}
	if(done.getAsBoolean()) {
	    ctx.log("Back to %s; carrying on", levels(ctx));
	    return(true);
	}
	if((ctx.stamina() > s0 + 0.05) || (ctx.energy() > e0 + 0.05)) {
	    ctx.log("%s after drinking everything there was%s; carrying on", levels(ctx),
		    enok(ctx) ? "" : " (energy needs milk)");
	    return(true);
	}
	Notify.alert("drink", "%s: couldn't drink%s", levels(ctx), stamok(ctx) ? " (energy is low and there is no milk)" : "");
	ctx.log("%s: couldn't drink%s", levels(ctx), stamok(ctx) ? " (energy is low and there is no milk)" : " (no \"Drink\" option on the containers?)");
	return(false);
    }
}
