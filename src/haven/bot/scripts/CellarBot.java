package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * cellar area=AREA
 * Digs out the cellar of a house (owner, 2026-12-18). Started outside, the player Shift+left-clicks
 * the house and the bot goes in; started in the house (or with an area drawn inside it), it works there.
 * With no cellar door and no sign for one, the sign is placed where that kind of house has it (fact house.KIND).
 *
 * From the owner's recording (2026-12-18): an unbuilt Cellar Door sign is built first, its materials
 * (5 boards, 20 blocks of wood, 1 metal bar) fetched as for any building sign. Then each dig is a plain
 * right-click on the cellar door: a short hourglass and the character carries a boulder. A right-click
 * on an empty spot of the floor sets it down; "Chip stone" on it gives stone one at a time until the
 * boulder is gone, and each stone is dropped as it comes. The cellar is done when a dig takes the
 * character down into it instead of giving a boulder; the job ends there.
 */
public class CellarBot extends Bot {
    /* Digs at most: a safety stop, far more than one cellar takes. */
    static final int MAXDIGS = 400;
    /* The boulder is set down this far from the door at least (tiles), and looked for this far out. */
    static final double FROMDOOR = 1.5, RING = 5;

    /* Item names carried when digging starts: never dropped. */
    private final Set<String> atstart = new HashSet<>();
    private int boulders = 0, stones = 0;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String an = arg(args, "area", "").trim();
	if(!an.isEmpty()) {
	    Areas.Area a = ctx.areas.byname(an);
	    if(a == null)
		throw(new IllegalArgumentException("No area named \"" + an + "\" (area=)"));
	    ctx.arrive(a);
	}
	if(ctx.holding()) {
	    ctx.putback();
	    if(ctx.holding())
		throw(new IllegalStateException("Something is on the cursor and doesn't fit back in the inventory: put it away and start again"));
	}
	/* Outside (no house door of the inside kind in view): the player points at the house and the bot goes in. */
	if((door(ctx) == null) && (insidedoor(ctx) == null))
	    enter(ctx);
	Gob door = door(ctx);
	if(door == null) {
	    buildsign(ctx);
	    door = door(ctx);
	}
	if(door == null) {
	    /* No cellar door and no sign for one: the sign goes where this kind of house has it (owner). */
	    place(ctx);
	    buildsign(ctx);
	    door = door(ctx);
	    if(door == null)
		throw(new IllegalStateException("The Cellar Door sign was placed but isn't built (see #information); the cellar can't be dug yet"));
	}
	String err = Tools.put(ctx, Felling::ispickaxe, "pickaxe");
	if(err != null)
	    throw(new IllegalStateException("Can't dig the cellar: " + err));
	/* What is carried now (after building the sign, its leftovers too) is never dropped. */
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		atstart.add(nm);
	}
	boolean done = false;
	String why = null;
	try {
	    done = dig(ctx, door);
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    why = e.getMessage();
	    throw(e);
	} finally {
	    AutoRun.setmade(boulders);
	    String line = String.format("Cellar: %s; %d boulder(s) dug and chipped, %d stone(s) dropped", done ? "dug out, the character is in the cellar" : "not finished", boulders, stones);
	    ctx.log("%s%s", line, (why != null) ? ("; stopped: " + why) : "");
	    Notify.post("cellar", done ? "🕳️ **Cellar dug out**" : "🕳️ **Cellar not finished**",
			String.format("%d boulder(s) dug and chipped, %d stone(s) dropped", boulders, stones),
			(why != null) ? ("⚠ Stopped: " + why) : "");
	}
	if(!done)
	    throw(new IllegalStateException("The cellar isn't finished after " + MAXDIGS + " digs"));
    }

    /* The built cellar door in view, nearest first, or null. */
    private static Gob door(BotContext ctx) {
	String r = GameFacts.s("obj.cellardoor");
	return(ctx.nearest(ctx.gobs(g -> r.equals(BotContext.resname(g)))));
    }

    /* A house's door seen from inside (gfx/terobjs/arch/KIND-door), nearest first, or null when outside. */
    private static Gob insidedoor(BotContext ctx) {
	String dir = GameFacts.s("dir.arch"), end = GameFacts.s("name.housedoor"), cellar = GameFacts.s("obj.cellardoor");
	return(ctx.nearest(ctx.gobs(g -> {
		    String r = BotContext.resname(g);
		    return((r != null) && r.startsWith(dir) && r.endsWith(end) && !r.equals(cellar));
		})));
    }

    /* What is known of a kind of house (fact house.KIND): where to stand outside its door, the door's part, the cellar's place. */
    private static double[] housefact(String kind) {
	String v;
	try {
	    /* The listed fact with its built-in value; a kind not listed has none. */
	    v = GameFacts.s("house." + kind).trim();
	} catch(IllegalArgumentException e) {
	    v = GameFacts.s("house." + kind, "").trim();
	}
	if(v.isEmpty())
	    return(null);
	String[] f = v.split(",");
	double[] ret = new double[f.length];
	try {
	    for(int i = 0; i < f.length; i++)
		ret[i] = Double.parseDouble(f[i].trim());
	} catch(NumberFormatException e) {
	    return(null);
	}
	return((ret.length >= 6) ? ret : null);
    }

    /*
     * Asks the player to Shift+left-click the house and goes in through its door: a right-click on the
     * door part of the house (the cue: the character lands on the inside map).
     */
    private void enter(BotContext ctx) {
	String dir = GameFacts.s("dir.arch");
	ctx.note("Cellar: Shift+left-click the house to dig the cellar in");
	Notify.info("Cellar: Shift+left-click the house whose cellar is to be dug (waiting 2 minutes).");
	Gob house = ClickPick.await(ctx, 120000);
	if(house == null)
	    throw(new IllegalStateException("No house was clicked (Shift+left-click it within 2 minutes of starting the job)"));
	String res = BotContext.resname(house);
	if((res == null) || !res.startsWith(dir))
	    throw(new IllegalStateException("That isn't a house: " + res));
	String kind = res.substring(dir.length());
	double[] hf = housefact(kind);
	if(hf == null)
	    throw(new IllegalStateException("The bot doesn't know the door of a " + kind + " yet: walk in yourself and start the job inside"));
	Coord2d stand = house.rc.add(Coord2d.of(hf[0], hf[1]).rot(house.a));
	ctx.walk(stand, 1.5 * MCache.tilesz.x);
	for(int tries = 0; tries < 3; tries++) {
	    ctx.check();
	    Coord2d before = ctx.mypos();
	    long segbefore = ctx.lc.cursegment();
	    ctx.clickgobpart(house, 3, house.rc, 0, 0, (int)hf[2]);
	    boolean in = ctx.waitfor(() -> {
		    Coord2d now = ctx.mypos();
		    long sg = ctx.lc.cursegment();
		    return((now != null) && (before != null) && ((now.dist(before) > Recorder.JUMP) || ((sg >= 0) && (segbefore >= 0) && (sg != segbefore))));
		}, 20000);
	    if(in) {
		/* The inside map and its objects arrive: the house's door seen from inside. */
		ctx.waitfor(() -> {Coord2d now = ctx.mypos(); return((now != null) && ctx.lc.loaded(now) && (insidedoor(ctx) != null));}, 15000);
		if(insidedoor(ctx) != null)
		    return;
		throw(new IllegalStateException("Went through the door of the " + kind + " but this doesn't look like the inside of a house"));
	    }
	}
	throw(new IllegalStateException("Couldn't get in through the door of the " + kind));
    }

    /* Places a Cellar Door sign where this kind of house has its cellar (fact house.KIND, measured from the door inside). */
    private void place(BotContext ctx) {
	Gob hd = insidedoor(ctx);
	if(hd == null)
	    throw(new IllegalStateException("No cellar door here: start the job in the house, or outside it and Shift+left-click the house"));
	String res = BotContext.resname(hd), dir = GameFacts.s("dir.arch"), end = GameFacts.s("name.housedoor");
	String kind = res.substring(dir.length(), res.length() - end.length());
	double[] hf = housefact(kind);
	if(hf == null)
	    throw(new IllegalStateException("The bot doesn't know where the cellar of a " + kind + " goes yet: place the Cellar Door sign yourself and start the job again"));
	Coord2d at = hd.rc.add(Coord2d.of(hf[3], hf[4]).rot(hd.a));
	double ang = hd.a + Math.toRadians(hf[5]);
	String sign = GameFacts.s("obj.consobj");
	if(ctx.placing())
	    ctx.cancelplace();
	ctx.act(GameFacts.s("act.build"), Inv.shortname(GameFacts.s("obj.cellardoor")));
	if(!ctx.waitfor(ctx::placing, 4000)) {
	    /* As the menu sends it, with its modifier number. */
	    synchronized(ctx.ui) {ctx.gui.menu.wdgmsg("act", GameFacts.s("act.build"), Inv.shortname(GameFacts.s("obj.cellardoor")), 0);}
	    if(!ctx.waitfor(ctx::placing, 4000))
		throw(new IllegalStateException("The Cellar Door can't be picked from the build menu (is it learned?)"));
	}
	ctx.log("Cellar: placing the Cellar Door sign at %s", BotContext.tileof(at));
	ctx.placeat(at, ang, 0);
	/* The cue: a sign standing on the spot. */
	boolean up = ctx.waitfor(() -> !ctx.gobs(g -> sign.equals(BotContext.resname(g)) && (g.rc.dist(at) < MCache.tilesz.x / 2)).isEmpty(), 30000);
	if(ctx.placing())
	    ctx.cancelplace();
	if(!up)
	    throw(new IllegalStateException("The game didn't put the Cellar Door sign down at " + BotContext.tileof(at) + " (something in the way?)"));
	ctx.waitstopped(3000);
    }

    /* Builds the Cellar Door sign in view (another sign is left alone). */
    private void buildsign(BotContext ctx) {
	String sign = GameFacts.s("obj.consobj"), title = GameFacts.s("win.cellardoor");
	Coord2d me = ctx.mypos();
	List<Gob> signs = ctx.gobs(g -> sign.equals(BotContext.resname(g)));
	signs.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	for(Gob g : signs) {
	    ctx.check();
	    BuildBot.Result r = BuildBot.buildsign(ctx, g, title);
	    if(r == BuildBot.Result.WRONG)
		continue;
	    if(r != BuildBot.Result.DONE)
		throw(new IllegalStateException("The " + title + " sign isn't built (see #information); the cellar can't be dug yet"));
	    /* Built: the door stands where the sign was. */
	    ctx.waitfor(() -> door(ctx) != null, 5000);
	    return;
	}
    }

    /* The object the character carries (a boulder just dug), or null. */
    private static Gob carried(BotContext ctx) {
	Gob pl = ctx.player();
	if(pl == null)
	    return(null);
	List<Gob> l = ctx.gobs(g -> {
		Following f = g.getattr(Following.class);
		return((f != null) && (f.tgt == pl.id));
	    });
	return(l.isEmpty() ? null : l.get(0));
    }

    /*
     * Down in the cellar: the door is gone from view and the character is far from it, or the map
     * segment changed (both are known only once the new map has loaded).
     */
    private static boolean below(BotContext ctx, long seg0, long doorid, Coord2d doorat) {
	long seg = ctx.lc.cursegment();
	if((seg0 != -1) && (seg != -1) && (seg != seg0))
	    return(true);
	Coord2d me = ctx.mypos();
	return((me != null) && (ctx.ui.sess.glob.oc.getgob(doorid) == null) && (me.dist(doorat) > 20 * MCache.tilesz.x));
    }

    /* Digs until a dig takes the character into the cellar: true. */
    private boolean dig(BotContext ctx, Gob door) throws Exception {
	long seg0 = ctx.lc.cursegment(), doorid = door.id;
	Coord2d doorat = door.rc;
	/* Boulders left near the door by an earlier run (stopped mid-chip) are chipped first. */
	String bdir = GameFacts.s("dir.boulders");
	while(carried(ctx) == null) {
	    ctx.check();
	    Gob left = ctx.nearest(ctx.gobs(g -> String.valueOf(BotContext.resname(g)).startsWith(bdir) && (g.getattr(Following.class) == null) && (g.rc.dist(doorat) < (RING + 3) * MCache.tilesz.x)));
	    if(left == null)
		break;
	    if(!chip(ctx, left))
		throw(new IllegalStateException("Couldn't chip the boulder at " + BotContext.tileof(left.rc)));
	    boulders++;
	}
	int miss = 0;
	for(int n = 0; n < MAXDIGS; n++) {
	    ctx.check();
	    if(below(ctx, seg0, doorid, doorat))
		return(true);
	    Gob b = carried(ctx);
	    if(b == null) {
		Gob d = ctx.ui.sess.glob.oc.getgob(doorid);
		if(d == null) {
		    /* Gone from view without the jump down: wait for the new map a moment. */
		    if(ctx.waitfor(() -> below(ctx, seg0, doorid, doorat), 10000))
			return(true);
		    throw(new IllegalStateException("The cellar door is gone from view"));
		}
		ctx.rclick(d);
		/* The cue: a boulder on the character's back, or the trip down. */
		ctx.waitfor(() -> (carried(ctx) != null) || below(ctx, seg0, doorid, doorat), 30000);
		if(below(ctx, seg0, doorid, doorat) || ctx.waitfor(() -> below(ctx, seg0, doorid, doorat), 1500))
		    return(true);
		b = carried(ctx);
		if(b == null) {
		    if(++miss >= 3)
			throw(new IllegalStateException("Three digs at the cellar door gave no boulder"));
		    ctx.log("Cellar: the dig gave no boulder; trying again");
		    continue;
		}
		miss = 0;
	    }
	    long bid = b.id;
	    if(!setdown(ctx, b, doorat, doorid))
		throw(new IllegalStateException("Couldn't find an empty spot to set the boulder down"));
	    Gob down = ctx.ui.sess.glob.oc.getgob(bid);
	    if(down == null)
		throw(new IllegalStateException("The boulder vanished after it was set down"));
	    if(!chip(ctx, down))
		throw(new IllegalStateException("Couldn't chip the boulder at " + BotContext.tileof(down.rc)));
	    boulders++;
	    ctx.note("Cellar: %d boulder(s) chipped", boulders);
	}
	return(false);
    }

    /* Empty spots near the character for the boulder, nearest first: clear of objects and away from the door. */
    private static List<Coord2d> spots(BotContext ctx, Gob b, Coord2d doorat, long doorid, boolean strict) {
	Coord2d me = ctx.mypos();
	List<Coord2d> ret = new ArrayList<>();
	if(me == null)
	    return(ret);
	Gob pl = ctx.player();
	/* The character stands on the cellar door after a dig: the door is no obstacle on the way off it. */
	Set<Long> ignore = new HashSet<>(Arrays.asList(b.id, doorid, (pl == null) ? -1L : pl.id));
	Coord mt = BotContext.tileof(me);
	int r = (int)Math.ceil(RING);
	String items = "gfx/terobjs/items/";
	List<Gob> solid = ctx.gobs(g -> !ignore.contains(g.id) && (g.getattr(Following.class) == null) && !String.valueOf(BotContext.resname(g)).startsWith(items));
	for(int dy = -r; dy <= r; dy++) {
	    for(int dx = -r; dx <= r; dx++) {
		Coord2d c = BotContext.tilecenter(mt.add(dx, dy));
		if((c.dist(doorat) < FROMDOOR * MCache.tilesz.x) || (c.dist(me) > RING * MCache.tilesz.x))
		    continue;
		boolean free = true;
		for(Gob g : solid) {
		    /* An object's reach is counted up to a tile and a half: a house's shell reaches across the whole room. */
		    double reach = strict ? (Math.min(BotContext.radius(g), 1.5 * MCache.tilesz.x) + (MCache.tilesz.x * 0.75)) : (MCache.tilesz.x * 0.9);
		    if(g.rc.dist(c) < reach) {
			free = false;
			break;
		    }
		}
		if(free && (!strict || ctx.clearline(c, ignore)))
		    ret.add(c);
	    }
	}
	ret.sort(Comparator.comparingDouble(c -> c.dist(me)));
	return(ret);
    }

    /* Sets the carried boulder b down on an empty spot: a right-click on the floor (recording). */
    private boolean setdown(BotContext ctx, Gob b, Coord2d doorat, long doorid) {
	long id = b.id;
	List<Coord2d> sp = spots(ctx, b, doorat, doorid, true);
	if(sp.isEmpty()) {
	    /* Nothing passes the careful test: any tile with no object on it, and the game finds the way. */
	    sp = spots(ctx, b, doorat, doorid, false);
	    ctx.log("Cellar: no spot passes the clear-path test; trying %d tile(s) with nothing on them", sp.size());
	}
	if(sp.isEmpty())
	    ctx.log("Cellar: no free tile within %.0f tiles of the character", RING);
	for(int k = 0; k < Math.min(sp.size(), 6); k++) {
	    ctx.check();
	    ctx.rclickmap(sp.get(k));
	    /* The cue: the boulder no longer follows the character. */
	    if(ctx.waitfor(() -> !BotContext.carried(ctx.ui.sess.glob.oc.getgob(id)), 8000)) {
		ctx.waitstopped(2000);
		return(ctx.ui.sess.glob.oc.getgob(id) != null);
	    }
	    ctx.log("Cellar: the boulder didn't go down at %s; trying another spot", BotContext.tileof(sp.get(k)));
	}
	return(false);
    }

    /* Chips boulder b until it is gone, dropping each stone as it comes. */
    private boolean chip(BotContext ctx, Gob b) throws Exception {
	try(Timing.Span t = Timing.begin("chipping")) {
	    long id = b.id;
	    String opt = GameFacts.s("menu.chipstone");
	    for(int tries = 0; tries < 30; tries++) {
		ctx.check();
		Gob g = ctx.ui.sess.glob.oc.getgob(id);
		if(g == null)
		    return(true);
		dropstones(ctx);
		if(ctx.freeslots(ctx.maininv()) < 1)
		    throw(new IllegalStateException("No room in the inventory for the chipped stone"));
		String err = Tools.put(ctx, Felling::ispickaxe, "pickaxe");
		if(err != null)
		    throw(new IllegalStateException("Can't chip: " + err));
		if(!ctx.interact(g, opt) || !ctx.workstarted(30000)) {
		    ctx.log("Cellar: chipping didn't start; trying again");
		    continue;
		}
		/* Drinking doesn't stop this work: no step aside first. */
		try(Needs.Held h = Needs.inplace()) {
		    long quiet = System.currentTimeMillis();
		    while(true) {
			ctx.check();
			dropstones(ctx);
			long now = System.currentTimeMillis();
			if(ctx.busy())
			    quiet = now;
			else if((now - quiet > 1500) || (ctx.ui.sess.glob.oc.getgob(id) == null))
			    break;
			ctx.sleep(250);
		    }
		}
	    }
	    dropstones(ctx);
	    return(ctx.ui.sess.glob.oc.getgob(id) == null);
	}
    }

    /* Drops every stone that came in: anything not carried at the start (owner: drop the stones as they come). */
    private void dropstones(BotContext ctx) {
	for(String n : new TreeSet<>(Inv.unitsbyname(ctx).keySet())) {
	    if(!atstart.contains(n))
		stones += Felling.dropall(ctx, n);
	}
    }
}
