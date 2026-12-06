package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * Drinking while a bot runs. Called from BotContext.check(); skipped while
 * an item is held or a ghost is up. Milk first, water only for stamina.
 */
public class Needs {
    public static boolean drinkon = Utils.getprefb("mc-drink-on", true);
    public static int drinkat = Utils.clip(Utils.getprefi("mc-drink-at", 50), 5, 95);
    public static boolean water = Utils.getprefb("mc-drink-water", true);
    /* Stamina to drink up to; drinking is stopped there (milk never stops by itself). */
    public static int drinkto = Utils.clip(Utils.getprefi("mc-drink-to", 95), 10, 100);
    /* Energy to start drinking milk at, and to drink up to (milk raises energy too). */
    public static int energyat = Utils.clip(Utils.getprefi("mc-energy-at", 50), 5, 95);
    public static int energyto = Utils.clip(Utils.getprefi("mc-energy-to", 90), 10, 100);

    public static void setdrinkon(boolean on) {drinkon = on; Utils.setprefb("mc-drink-on", on);}
    public static void setdrinkat(int pct) {drinkat = Utils.clip(pct, 5, 95); Utils.setprefi("mc-drink-at", drinkat);}
    public static void setwater(boolean on) {water = on; Utils.setprefb("mc-drink-water", on);}
    public static void setdrinkto(int pct) {drinkto = Utils.clip(pct, 10, 100); Utils.setprefi("mc-drink-to", drinkto);}
    public static void setenergyat(int pct) {energyat = Utils.clip(pct, 5, 95); Utils.setprefi("mc-energy-at", energyat);}
    public static void setenergyto(int pct) {energyto = Utils.clip(pct, 10, 100); Utils.setprefi("mc-energy-to", energyto);}

    /* Per bot context: busy (re-entry from checks inside drinking), and timing. */
    private static final Map<BotContext, long[]> state = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> busy = ThreadLocal.withInitial(() -> false);

    /* Called from BotContext.check(): drinks if stamina or energy is low. */
    public static void tick(BotContext ctx) {
	if(!drinkon || busy.get())
	    return;
	long now = System.currentTimeMillis();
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
	    stepaside(ctx);
	    if(!drink(ctx, stamlow, enlow))
		st[1] = now + 60000;
	} finally {
	    busy.set(false);
	}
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

    /* Our drinking containers that can take milk: empty ones, and ones already holding milk. */
    public static List<GItem> vessels(BotContext ctx) {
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
		if(v && ((l == null) || ismilk(l)))
		    ret.add(it);
	    }
	}
	return(ret);
    }

    /* Nearest area with the Milk source role, or null. */
    public static Areas.Area milksource(BotContext ctx) {
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	Areas.Area best = null;
	double bd = Double.MAX_VALUE;
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has("milk", null))
		continue;
	    double d = (here == null) ? 0 : ctx.lc.dist(here, a.center());
	    if((best == null) || (d < bd)) {
		best = a;
		bd = d;
	    }
	}
	return(best);
    }

    /*
     * Refills empty or part-milk vessels from a milk barrel at the nearest Milk
     * source, puts each back where it was and walks back. False if nothing
     * was filled.
     */
    public static boolean refill(BotContext ctx) {
    	try(Timing.Span t = Timing.begin("refilling drinks")) {
    	    return(refill0(ctx));
    	}
    }

    private static boolean refill0(BotContext ctx) {
	Areas.Area src = milksource(ctx);
	if(src == null)
	    return(false);
	if(vessels(ctx).isEmpty()) {
	    ctx.log("Out of milk, but no waterskin, jug or bucket to fill at %s", src.name);
	    return(false);
	}
	Locator.Loc back;
	try {
	    back = ctx.lc.here();
	} catch(Loading l) {
	    back = null;
	}
	ctx.log("Out of milk: getting more from %s", src.name);
	int filled = 0;
	try {
	    /* Every barrel and cistern of milk there, read (also recorded for !milk and the setpoint). */
	    List<Milk.Src> srcs = Milk.read(ctx);
	    List<Gob> full = new ArrayList<>();
	    if(srcs != null) {
		for(Milk.Src s : srcs)
		    if(s.l > 0.5) full.add(s.g);
	    }
	    for(GItem v : vessels(ctx)) {
		ctx.check();
		Gob b = ctx.nearest(full);
		if(b == null)
		    break;
		if(!ctx.approach(b, 1.5 * MCache.tilesz.x)) {
		    ctx.log("Can't get to the milk at %s", b.rc);
		    full.remove(b);
		    continue;
		}
		if(fill(ctx, v, b)) {
		    filled++;
		} else {
		    full.remove(b);	/* Ran dry, or won't fill from it: the next one. */
		    if(!full.isEmpty() && fill(ctx, v, ctx.nearest(full)))
			filled++;
		}
	    }
	    if((srcs != null) && srcs.isEmpty())
		ctx.log("No barrel or cistern with milk in %s", src.name);
	    else
		ctx.log("Filled %d container(s) with milk", filled);
	    /* What is left, for the order setpoint. */
	    if(filled > 0)
		Milk.read(ctx);
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    ctx.log("Couldn't get milk from %s: %s", src.name, e.getMessage());
	}
	if(back != null) {
	    ctx.note("Going back to where the bot was");
	    ctx.nav.go(back, 2 * MCache.tilesz.x);
	}
	return(filled > 0);
    }

    /* Fills container v from barrel or cistern b (player next to it) and puts it back where it was. */
    private static boolean fill(BotContext ctx, GItem v, Gob b) {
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
	boolean ok = ctx.waitfor(() -> {WItem h = ctx.gui.vhand; return((h != null) && ismilk(liquid(h.item)));}, 4000);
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
	/* No milk on us: fetch more from a Milk source first, if there is one. */
	boolean anymilk = false;
	for(GItem it : drinks(ctx))
	    anymilk |= ismilk(liquid(it));
	boolean refilled = false;
	if(!anymilk && (milksource(ctx) != null)) {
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
		if(!refilled && (milksource(ctx) != null)) {
		    refilled = true;
		    if(refill(ctx))
			continue;
		}
		break;
	    }
	    String l = liquid(it);
	    double sb = ctx.stamina(), eb = ctx.energy();
	    ctx.log("%s: drinking %s", levels(ctx), (l == null) ? "?" : l.toLowerCase());
	    synchronized(ctx.ui) {it.wdgmsg("iact", Coord.z, 0);}
	    if(!ctx.choose(GameFacts.s("menu.drink"), 2500)) {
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
		if(done.getAsBoolean())
		    break;
		double s = ctx.stamina(), e = ctx.energy();
		if((s > ls + 0.001) || (e > le + 0.001)) {
		    ls = Math.max(ls, s);
		    le = Math.max(le, e);
		    still = System.currentTimeMillis();
		} else if(System.currentTimeMillis() - still > 3000) {
		    break;
		}
	    }
	    /* Milk can be drunk on and on: always end the drinking here. */
	    ctx.stopaction();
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
