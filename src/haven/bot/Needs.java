package haven.bot;

import haven.*;
import java.util.*;

/**
 * Looks after the character while any bot runs (owner: a character can
 * starve, so stamina and energy must never run out unattended).
 *
 * Every bot calls BotContext.check() between its steps; that calls tick(),
 * which, when stamina is below the set threshold, pauses the job right
 * there and drinks, then lets the job carry on. Nothing is done while an
 * item is on the cursor or a placement ghost is up (the job is in the
 * middle of something); it is tried again at the next check.
 *
 * Drinking (owner: milk rather than water): a container holding milk, from
 * the main inventory, the belt or the hands, is right-clicked and "Drink"
 * chosen; water only if no milk is left and that is allowed. Eating, for
 * energy, comes next.
 *
 * Settings (Options > Custom settings > Bots): on/off, the stamina
 * threshold, and whether water may be drunk when there is no milk.
 */
public class Needs {
    public static boolean drinkon = Utils.getprefb("mc-drink-on", true);
    public static int drinkat = Utils.clip(Utils.getprefi("mc-drink-at", 50), 5, 95);
    public static boolean water = Utils.getprefb("mc-drink-water", true);

    public static void setdrinkon(boolean on) {drinkon = on; Utils.setprefb("mc-drink-on", on);}
    public static void setdrinkat(int pct) {drinkat = Utils.clip(pct, 5, 95); Utils.setprefi("mc-drink-at", drinkat);}
    public static void setwater(boolean on) {water = on; Utils.setprefb("mc-drink-water", on);}

    /* Per bot context: busy (re-entry from checks inside drinking), and timing. */
    private static final Map<BotContext, long[]> state = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> busy = ThreadLocal.withInitial(() -> false);

    /** Called from BotContext.check(): drinks if stamina is low. */
    public static void tick(BotContext ctx) {
	if(!drinkon || busy.get())
	    return;
	long now = System.currentTimeMillis();
	long[] st = state.computeIfAbsent(ctx, k -> new long[] {0, 0});
	/* Look at most twice a second; after a failed try, wait a minute. */
	if((now < st[0]) || (now < st[1]))
	    return;
	st[0] = now + 500;
	double stam = ctx.stamina();
	if((stam < 0) || (stam * 100 >= drinkat))
	    return;
	if(ctx.holding() || ctx.placing())
	    return;
	busy.set(true);
	try {
	    if(!drink(ctx))
		st[1] = now + 60000;
	} finally {
	    busy.set(false);
	}
    }

    /** The liquid in a container item ("Milk", "Water"...), or null if none or not known yet. */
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

    /**
     * Containers we may drink from, best first: milk, then water (if
     * allowed). From the main inventory, the belt and the hands.
     */
    public static List<GItem> drinks(BotContext ctx) {
	List<GItem> milk = new ArrayList<>(), wat = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(GItem it : ctx.gui.children(GItem.class)) {
		boolean mine = (it.parent == ctx.gui.maininv) || (it.getparent(Equipory.class) != null);
		if(!mine)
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

    /** Drinks until stamina is nearly full or the drink runs out. False if there was nothing to drink. */
    public static boolean drink(BotContext ctx) {
	double start = ctx.stamina();
	List<GItem> cands = drinks(ctx);
	if(cands.isEmpty()) {
	    ctx.log("Stamina %d%%: nothing to drink (%s). Trying again in a minute.",
		    Math.round(start * 100), water ? "no milk or water in the inventory, belt or hands" : "no milk in the inventory, belt or hands; water is turned off");
	    return(false);
	}
	for(GItem it : cands) {
	    ctx.check();
	    String l = liquid(it);
	    ctx.log("Stamina %d%%: pausing to drink %s", Math.round(ctx.stamina() * 100), (l == null) ? "?" : l.toLowerCase());
	    synchronized(ctx.ui) {it.wdgmsg("iact", Coord.z, 0);}
	    if(!ctx.choose("Drink", 2500))
		continue;
	    /* Drinking goes on by itself: wait until stamina is nearly full,
	     * or stops rising (the drink ran out, or drinking ended). */
	    double last = ctx.stamina();
	    long still = System.currentTimeMillis(), end = still + 60000;
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(300);
		double s = ctx.stamina();
		if(s >= 0.97)
		    break;
		if(s > last + 0.001) {
		    last = s;
		    still = System.currentTimeMillis();
		} else if(System.currentTimeMillis() - still > 3000) {
		    break;
		}
	    }
	    double now = ctx.stamina();
	    if(now >= 0.97 || (now * 100 >= Math.max(drinkat + 10, 60))) {
		ctx.log("Stamina back to %d%%; carrying on", Math.round(now * 100));
		return(true);
	    }
	}
	double now = ctx.stamina();
	if(now > start + 0.05) {
	    ctx.log("Stamina %d%% after drinking everything there was; carrying on", Math.round(now * 100));
	    return(true);
	}
	ctx.log("Stamina %d%%: couldn't drink (no \"Drink\" option on the containers?)", Math.round(now * 100));
	return(false);
    }
}
