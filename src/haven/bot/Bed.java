package haven.bot;

import haven.*;
import java.util.*;

/*
 * Going to bed: the character walks to a bed in a Bed area, right-clicks it and picks Sleep. The game then
 * logs the character out to the character screen at once (recorded 2026-12-18: no hourglass, window or
 * message). Sleeping heals and clears Travel Weariness; the next login starts beside the bed.
 *
 * A Bed area's characters are kept on its role ("bed:Mario,Alt"). A character goes to the Bed areas that
 * list it; with none, to the Bed areas with an empty list (shared). No such area in the network it is in:
 * it travels home first. No free bed: #information says so and it logs out where it stands (owner).
 */
public class Bed {
    public static final String ROLE = "bed";

    /* The characters a Bed area is for; empty: shared by anyone. */
    public static List<String> chars(Areas.Area a) {
	List<String> ret = new ArrayList<>();
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c < 0) || !s.substring(0, c).equalsIgnoreCase(ROLE))
		continue;
	    for(String n : s.substring(c + 1).split(",")) {
		if(!n.trim().isEmpty())
		    ret.add(n.trim());
	    }
	}
	return(ret);
    }

    /* The Bed role with these characters, for the area's specs. */
    public static List<String> withchars(List<String> specs, String names) {
	List<String> l = new ArrayList<>();
	for(String n : names.split(",")) {
	    String t = n.replaceAll("[;:\\t]", "").trim();
	    if(!t.isEmpty())
		l.add(t);
	}
	List<String> ret = new ArrayList<>();
	boolean done = false;
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(ROLE)) {
		if(!done)
		    ret.add(l.isEmpty() ? ROLE : (ROLE + ":" + String.join(",", l)));
		done = true;
	    } else {
		ret.add(s);
	    }
	}
	return(ret);
    }

    static boolean listed(Areas.Area a, String who) {
	for(String n : chars(a)) {
	    if(n.equalsIgnoreCase(who))
		return(true);
	}
	return(false);
    }

    /* The Bed areas for character who, its own first, then the shared ones. */
    public static List<Areas.Area> areasfor(Areas areas, String who) {
	List<Areas.Area> own = new ArrayList<>(), shared = new ArrayList<>();
	for(Areas.Area a : areas.allunscoped()) {
	    if(!a.has(ROLE, null))
		continue;
	    if(listed(a, who))
		own.add(a);
	    else if(chars(a).isEmpty())
		shared.add(a);
	}
	own.addAll(shared);
	return(own);
    }

    /* Is the bot manager's character gone (logged out, disconnected)? */
    static boolean gone(BotContext ctx) {
	return(ctx.mgr().gone || (ctx.gui.parent == null));
    }

    /*
     * Goes to bed. Returns normally once the character is logged out (asleep, or no bed and logged out
     * where it stands); throws when it couldn't do either.
     */
    public static void sleep(BotContext ctx) {
	emptyhand(ctx);
	String who = ctx.gui.chrid;
	List<Areas.Area> beds = areasfor(ctx.areas, who);
	if(beds.isEmpty()) {
	    nobed(ctx, who, "there is no Bed area for " + who + " (draw one and give it the Bed role)");
	    return;
	}
	/* None of them in the network the character is in (out in the wild, at another village): home first. */
	String here = Networks.here(ctx, 30 * MCache.tilesz.x);
	if(!innet(ctx, beds, here)) {
	    ctx.log("Bed: no Bed area in %s; travelling home first", (here == null) ? "this place" : here);
	    Travel.home(ctx);
	    here = Networks.here(ctx, 30 * MCache.tilesz.x);
	}
	/* The ones in the network it is in now first, keeping own before shared. */
	List<Areas.Area> order = new ArrayList<>();
	for(Areas.Area a : beds) {
	    if((here != null) && here.equals(Networks.of(a, ctx.graph, ctx.lc)))
		order.add(a);
	}
	for(Areas.Area a : beds) {
	    if(!order.contains(a))
		order.add(a);
	}
	Set<Long> tried = new HashSet<>();
	List<String> why = new ArrayList<>();
	for(Areas.Area a : order) {
	    try {
		if(inarea(ctx, a, tried))
		    return;
		why.add(a.name + ": no free bed");
	    } catch(BotContext.Stopped e) {
		if(gone(ctx))
		    return;
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Bed: %s: %s", a.name, e.getMessage());
		why.add(a.name + ": " + e.getMessage());
	    }
	}
	nobed(ctx, who, String.join("; ", why));
    }

    /*
     * Nothing on the cursor: a held item (soil left from digging) turns the right-click on the bed
     * into putting the item down, so no Sleep menu comes (owner, 2026-12-18). Back into the
     * inventory, else dropped; a dig or area cursor is cancelled with a right-click at the feet.
     */
    static void emptyhand(BotContext ctx) {
	if(ctx.holding()) {
	    ctx.putback();
	    if(!ctx.waitfor(() -> !ctx.holding(), 1500)) {
		ctx.log("Bed: no room in the inventory for what is on the cursor; dropping it");
		ctx.dropheld();
		ctx.waitfor(() -> !ctx.holding(), 2000);
	    }
	}
	if(ctx.areacursor() || ctx.cursoris(GameFacts.s("curs.dig"))) {
	    Coord2d me = ctx.mypos();
	    if(me != null)
		ctx.rclickmap(me);
	}
    }

    static boolean innet(BotContext ctx, List<Areas.Area> beds, String net) {
	if(net == null)
	    return(false);
	for(Areas.Area a : beds) {
	    if(net.equals(Networks.of(a, ctx.graph, ctx.lc)))
		return(true);
	}
	return(false);
    }

    /* Tries the beds of area a, nearest first; true once asleep (logged out). */
    static boolean inarea(BotContext ctx, Areas.Area a, Set<Long> tried) {
	ctx.note("Bed: going to %s", a.name);
	haven.Area t = ctx.arrive(a);
	if(t == null)
	    throw(new IllegalStateException("not on this map"));
	ctx.waitquiet(500, 3000);
	String pat = GameFacts.s("dir.beds");
	while(true) {
	    List<Gob> l = ctx.gobs(g -> {
		    String n = BotContext.resname(g);
		    return((n != null) && n.startsWith(pat) && t.contains(BotContext.tileof(g.rc)) && !tried.contains(g.id));
		});
	    Gob b = ctx.nearest(l);
	    if(b == null)
		return(false);
	    tried.add(b.id);
	    if(trybed(ctx, b))
		return(true);
	}
    }

    /* Right-clicks bed b and picks Sleep; true once logged out. A bed whose menu has no Sleep is passed over. */
    static boolean trybed(BotContext ctx, Gob b) {
	String opt = GameFacts.s("menu.sleep");
	ctx.approach(b, 1.5 * MCache.tilesz.x);
	ctx.closemenu();
	emptyhand(ctx);
	ctx.rclick(b);
	if(!ctx.waitfor(() -> {FlowerMenu m = ctx.flowermenu(); return((m != null) && (m.opts != null));}, 5000)) {
	    ctx.note("Bed: no menu on %s", BotContext.resname(b));
	    return(false);
	}
	boolean has = false;
	synchronized(ctx.ui) {
	    for(FlowerMenu.Petal p : ctx.flowermenu().opts)
		has |= p.name.equals(opt);
	}
	if(!has) {
	    ctx.note("Bed: %s offers no %s (taken?)", BotContext.resname(b), opt);
	    ctx.closemenu();
	    return(false);
	}
	ctx.log("Bed: going to sleep in %s", BotContext.resname(b));
	Notify.post("bed", "🛏️ **" + ctx.gui.chrid + "** went to bed");
	ctx.mgr().beforelogout();
	ctx.choose(opt, 1000);
	return(loggedout(ctx));
    }

    /* Waits for the logout; being stopped by it counts as logged out. */
    static boolean loggedout(BotContext ctx) {
	try {
	    return(ctx.waitfor(() -> gone(ctx), 20000));
	} catch(BotContext.Stopped e) {
	    if(gone(ctx))
		return(true);
	    throw(e);
	}
    }

    /* No bed to be had: says so and logs out where the character stands (owner). */
    static void nobed(BotContext ctx, String who, String why) {
	ctx.log("Bed: no bed for %s (%s); logging out here", who, why);
	Notify.post("bed", "🛏️ **" + who + "**: no free bed", why, "Logged out where it stood.");
	ctx.mgr().beforelogout();
	synchronized(ctx.ui) {ctx.gui.act("lo", "cs");}
	if(!loggedout(ctx))
	    throw(new IllegalStateException("Logging out didn't happen"));
    }
}
