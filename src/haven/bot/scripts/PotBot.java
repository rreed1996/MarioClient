package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.bot.Locator.Loc;
import java.util.*;
import java.util.function.*;

/*
 * pots count=N dry=no
 * Garden pots: brings count garden pots to the Garden areas; with no count, as many as the Garden areas
 * have free spots (counted at each area at the start of every run). One run never waits for a kiln:
 *  1. Every kiln of the Kiln areas is opened and read: finished pots, unfired pots, free room, fuel, fire.
 *     At each Garden area walked to, pots standing off its pattern are first moved onto free spots.
 *  2. Finished pots are carried to a Garden area one at a time (taking one out of the kiln lifts it) and set
 *     down on a free spot of its grid; areas with pots ordered from their settings come first. With no free
 *     spot anywhere they stay in the kiln and the owner is told.
 *  3. What is still missing after the pots already in the kilns is shaped at the Potter area's wheel (10 clay
 *     each) and put into kilns that aren't burning, 4 to a kiln.
 *  4. Each loaded kiln is fuelled from the Fuel area (with no branches left, blocks are fetched and split
 *     into the missing branches by the branches job) and lit with the Lighting area's torch, lit on its
 *     brazier (a firebrand only when the brazier is out). The torch is put out in the inventory, then hung back.
 *  5. A follow-up run is asked for when the firing should be over; it brings those pots and fills the kilns
 *     again, until count pots stand in the gardens. count is always the pots still to bring.
 */
public class PotBot extends Bot {
    static final Coord POTSZ = Coord.of(2, 2);
    static final int MAXTRIES = 6;

    private final List<String> notes = new ArrayList<>();
    private final Map<Integer, Integer> room = new HashMap<>();

    static class Kiln {
	long id;
	Areas.Area area;
	Loc at;
	int done, raw, other, free;
	boolean burning, read;
	/* Loaded by this run: its pots start their firing now. */
	boolean fresh;
	double fuel = -1, dry = -1;
    }

    static boolean unfired(String nm) {return((nm != null) && nm.equalsIgnoreCase(Pottery.UNFIRED));}
    static boolean fired(String nm) {return((nm != null) && nm.equalsIgnoreCase(Pottery.POT));}
    static boolean clay(String nm) {return((nm != null) && nm.toLowerCase().contains("clay"));}

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	int count = 0, tries = 0;
	try {
	    count = Integer.parseInt(arg(args, "count", "0"));
	    tries = Integer.parseInt(arg(args, "tries", "0"));
	} catch(NumberFormatException e) {
	}
	if(ctx.holding())
	    ctx.putback();
	/* What the character starts with, for the run log: things of other jobs take room pots and clay need. */
	try {
	    Map<String, Integer> have = Inv.unitsbyname(ctx);
	    List<String> hl = new ArrayList<>();
	    for(Map.Entry<String, Integer> e : have.entrySet())
		hl.add(e.getValue() + " " + Inv.shortname(e.getKey()));
	    ctx.log("Pots: starting with %d free inventory square(s); carrying %s", ctx.freeslots(ctx.maininv()), hl.isEmpty() ? "nothing" : String.join(", ", hl));
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	}
	List<Areas.Area> kas = LightingBot.areas(ctx, Pottery.KILN);
	if(kas.isEmpty())
	    throw(new IllegalStateException("No area with the Kiln role. Draw one round the kilns (Bots > Areas)"));
	/* No number given: as many as the Garden areas have free spots, counted at each of them. */
	boolean auto = (count <= 0);
	if(auto) {
	    List<Areas.Area> gs = LightingBot.areas(ctx, Pottery.GARDEN);
	    if(gs.isEmpty())
		throw(new IllegalStateException("No area with the Garden role. Draw one where the pots go (Bots > Areas), or give the job a number"));
	    List<Areas.Area> todo = new ArrayList<>(gs);
	    while(!todo.isEmpty()) {
		ctx.check();
		Areas.Area a = ctx.areas.nearest(ctx.lc, todo);
		todo.remove(a);
		count += scout(ctx, a, dry);
	    }
	    ctx.log("Pots: %d free spot(s) in %d Garden area(s): that many pots are wanted", count, gs.size());
	}
	List<Kiln> kilns = survey(ctx, kas);
	if(kilns.isEmpty())
	    throw(new IllegalStateException("No kiln found in the Kiln area" + ((kas.size() == 1) ? "" : "s")));
	int finished = 0;
	for(Kiln k : kilns)
	    finished += k.done;
	if(dry) {
	    int firing = 0, slots = 0;
	    for(Kiln k : kilns) {
		firing += k.raw;
		if(!k.burning || (k.raw == 0))
		    slots += k.free;
	    }
	    int need = Math.max(0, count - finished - firing);
	    ctx.log("Pots: %d finished pot(s) would be carried to the Garden areas; %d still in the kilns unfired; %d more would be made (room for %d in kilns that aren't burning)",
		    finished, firing, Math.min(need, slots), slots);
	    return;
	}
	/* 2. Finished pots to the gardens. */
	int delivered = (finished > 0) ? deliver(ctx, kilns) : 0;
	AutoRun.setmade(delivered);
	brought = delivered;
	if(delivered > 0)
	    notes.add(String.format("%d garden pot%s carried to the garden", delivered, (delivered == 1) ? "" : "s"));
	int left = count - delivered, stuck = 0, firing = 0;
	for(Kiln k : kilns) {
	    stuck += k.done;
	    firing += k.raw;
	}
	if(stuck > 0) {
	    notes.add(stuck + " finished pot" + ((stuck == 1) ? " stays" : "s stay") + " in the kiln: no free spot in a Garden area");
	    Notify.alert("pots-noroom", "%d finished garden pot%s in the kilns: no Garden area has a free spot. Make room or draw another Garden area, then run Garden pots again", stuck, (stuck == 1) ? " waits" : "s wait");
	}
	/* 3. What is still missing. */
	int need = left - firing - stuck, made = 0;
	if((need > 0) && (stuck == 0))
	    made = make(ctx, kilns, need);
	else if(need > 0)
	    notes.add("no new pots are made while finished ones wait for room");
	/* 4. Fuel and fire for every kiln holding unfired pots. */
	List<Kiln> ready = new ArrayList<>(), tofeed = new ArrayList<>();
	for(Kiln k : kilns) {
	    if((k.raw > 0) && (!k.burning || k.fresh))
		tofeed.add(k);
	}
	for(int ki = 0; ki < tofeed.size(); ki++) {
	    ctx.check();
	    Kiln k = tofeed.get(ki);
	    kilnsafter = tofeed.size() - ki - 1;
	    if(!fuel(ctx, k))
		continue;
	    /* A kiln still burning the last of its old fuel needs no torch once it is fed; one that went out meanwhile does. */
	    Gob kg = gob(ctx, k);
	    k.burning = (kg != null) && kburning(kg);
	    if(k.burning)
		ctx.log("Pots: a kiln in %s was still burning: fed and left burning", k.area.name);
	    else
		ready.add(k);
	}
	int lit = ready.isEmpty() ? 0 : light(ctx, ready);
	if(lit > 0)
	    notes.add(String.format("%d kiln%s lit", lit, (lit == 1) ? "" : "s"));
	/* Clay that wasn't shaped goes back. */
	Areas.Area potter = LightingBot.nearest(ctx, Pottery.POTTER);
	if((potter != null) && (Inv.units(ctx, w -> clay(BotContext.itemname(w))) > 0))
	    LightingBot.giveback(ctx, potter, null, claysrc, w -> clay(BotContext.itemname(w)), notes);
	/* 5. The next run. */
	int mins = -1, inkilns = 0;
	for(Kiln k : kilns) {
	    if(k.burning && (k.raw > 0)) {
		double full = GameFacts.d("num.kiln.minutes");
		double rest = (k.dry >= 0) ? (full * Math.max(0, 100 - k.dry) / 100.0) : full;
		mins = Math.max(mins, (int)Math.ceil(rest) + 3);
		inkilns += k.raw;
	    }
	}
	if(left <= 0) {
	    notes.add(auto ? "every Garden spot has its pot" : "the order is complete");
	} else if(mins > 0) {
	    boolean progress = (delivered > 0) || (lit > 0);
	    if(!progress && (tries >= MAXTRIES)) {
		notes.add("nothing could be done in " + tries + " follow-up runs: no more are set");
		Notify.alert("pots-stuck", "The Garden pots job got nothing done in %d follow-up runs (%d pots still to bring); no more are set. Check the kilns and run it again", tries, left);
	    } else {
		notes.add(String.format("%d pot%s firing, %d still to bring", inkilns, (inkilns == 1) ? "" : "s", left));
		followup(ctx, mins, auto ? 0 : left, progress ? 0 : (tries + 1));
	    }
	} else {
	    notes.add(left + " pot" + ((left == 1) ? "" : "s") + " still to bring and no kiln is firing: no follow-up run is set");
	    if(stuck == 0)
		Notify.alert("pots-stopped", "Garden pots: %d still to bring, but no kiln could be loaded and lit this run. See #information for what was missing, then run it again", left);
	}
	for(String n : notes)
	    ctx.log("Pots: %s", n);
	List<String> lines = new ArrayList<>(notes);
	lines.set(0, "🏺 **Garden pots**: " + lines.get(0));
	Notify.post("pots", lines);
    }

    /* Kilns */

    static boolean kburning(Gob g) {
	return(LightingBot.overlay(g, "fx/ismoke") || (BotContext.marker(g) == 1));
    }

    /* The kiln's object: by its id while in sight, else the kiln standing where it stood (after walking to its area). */
    private static Gob gob(BotContext ctx, Kiln k) {
	Gob g = Animals.byid(ctx, k.id);
	if(g != null)
	    return(g);
	ctx.arrive(k.area);
	g = Animals.byid(ctx, k.id);
	if(g != null)
	    return(g);
	Coord2d at = ctx.lc.resolve(k.at);
	if(at == null)
	    return(null);
	for(Gob c : ctx.gobs(BotContext.named(Pottery.KILNOBJ))) {
	    if(c.rc.dist(at) < 3.0) {
		k.id = c.id;
		return(c);
	    }
	}
	return(null);
    }

    private List<Kiln> survey(BotContext ctx, List<Areas.Area> kas) {
	List<Kiln> ret = new ArrayList<>();
	List<Areas.Area> todo = new ArrayList<>(kas);
	while(!todo.isEmpty()) {
	    ctx.check();
	    Areas.Area ka = ctx.areas.nearest(ctx.lc, todo);
	    todo.remove(ka);
	    Area tiles = ctx.arrive(ka);
	    List<Gob> gs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Pottery.KILNOBJ)));
	    Coord2d me = ctx.mypos();
	    if(me != null)
		gs.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	    for(Gob g : gs) {
		ctx.check();
		Kiln k = new Kiln();
		k.id = g.id;
		k.area = ka;
		k.at = ctx.lc.loc(g.rc);
		read(ctx, k, g);
		ret.add(k);
		ctx.log("Pots: kiln in %s: %s, %d finished, %d unfired%s, room for %d, fuel %s%s", ka.name, k.burning ? "burning" : "not burning", k.done, k.raw,
			(k.other > 0) ? (", " + k.other + " other item(s)") : "", k.free, (k.fuel < 0) ? "?" : String.format("%.0f%%", k.fuel * 100),
			(k.dry >= 0) ? String.format(", fired %.0f%%", k.dry) : "");
	    }
	}
	return(ret);
    }

    /* Opens the kiln and reads what it holds. */
    private void read(BotContext ctx, Kiln k, Gob g) {
	k.burning = kburning(g);
	k.read = false;
	if(!ctx.approach(g, 2 * MCache.tilesz.x))
	    ctx.note("Couldn't walk next to the kiln at %s; opening it anyway", g.rc);
	Inventory inv = ctx.opencontainer(g, 8000);
	if(inv == null) {
	    notes.add("a kiln in " + k.area.name + " didn't open");
	    return;
	}
	Storing.waitloaded(ctx, inv);
	k.done = k.raw = k.other = 0;
	k.dry = -1;
	for(WItem w : ctx.items(inv)) {
	    String nm = BotContext.itemname(w);
	    if(fired(nm)) {
		k.done++;
	    } else if(unfired(nm)) {
		k.raw++;
		/* How far its firing has come, in percent: the pot furthest behind decides. */
		for(Object[] e : ActionLog.rawentries(w.item)) {
		    if((e.length > 1) && String.valueOf(e[0]).endsWith("tt/drying") && (e[1] instanceof Number)) {
			double v = ((Number)e[1]).doubleValue();
			k.dry = (k.dry < 0) ? v : Math.min(k.dry, v);
		    }
		}
	    } else {
		k.other++;
	    }
	}
	k.free = ctx.fitcount(inv, POTSZ);
	Window w = inv.getparent(Window.class);
	if(w != null) {
	    k.fuel = Swill.bar(ctx, w, "fuel");
	    if(k.fuel < 0)
		k.fuel = Swill.fill(ctx, w);
	}
	k.read = true;
	ctx.closewait(inv);
    }

    /* Finished pots to the gardens */

    private static Gob carriedgob(BotContext ctx) {
	Gob pl = ctx.player();
	Gob best = null;
	for(Gob g : ctx.gobs(BotContext::carried)) {
	    if(g == pl)
		continue;
	    if((best == null) || ((pl != null) && (g.rc.dist(pl.rc) < best.rc.dist(pl.rc))))
		best = g;
	}
	return(best);
    }

    /* Walks to a Garden area, puts the pots standing off its pattern onto free spots, and counts the spots still free. */
    private int scout(BotContext ctx, Areas.Area a, boolean dry) {
	Construction.Plan p = Pottery.plan(a);
	Area tiles = ctx.arrive(a);
	if(p == null)
	    return(0);
	int moved = tidy(ctx, a, tiles, p, dry);
	if(moved > 0)
	    notes.add(String.format("%d pot%s in %s moved onto the pattern", moved, (moved == 1) ? "" : "s", a.name));
	int r = Pottery.freespots(ctx, tiles, p, null).size();
	room.put(a.id, r);
	ctx.log("Pots: %s has %d free pot spot(s)", a.name, r);
	return(r);
    }

    /* How far a pot may stand from a spot's middle and still count as on it, in placement units. */
    static final double ONSPOT = 1.0;

    private static boolean onspot(Gob g, List<Coord2d> spots) {
	for(Coord2d c : spots) {
	    if(g.rc.dist(c) <= ONSPOT)
		return(true);
	}
	return(false);
    }

    /*
     * Pots standing in the area but not on a spot of its pattern are lifted and set down on the nearest
     * free spot. A pot whose every free spot is still covered by other stray pots waits for a later pass.
     * Returns how many were moved.
     */
    private int tidy(BotContext ctx, Areas.Area a, Area tiles, Construction.Plan p, boolean dry) {
	List<Coord2d> spots = Construction.spots(tiles, p);
	if(spots.isEmpty())
	    return(0);
	int moved = 0;
	Set<Long> gaveup = new HashSet<>();
	for(int pass = 0; pass < 50; pass++) {
	    ctx.check();
	    List<Gob> stray = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Pottery.POTOBJ)).and(g -> !BotContext.carried(g) && !gaveup.contains(g.id) && !onspot(g, spots)));
	    if(stray.isEmpty())
		break;
	    if(dry) {
		ctx.log("Pots: %d pot(s) in %s stand off the pattern and would be moved onto it", stray.size(), a.name);
		break;
	    }
	    Coord2d me = ctx.mypos();
	    if(me != null)
		stray.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	    boolean any = false;
	    for(Gob g : stray) {
		ctx.check();
		List<Coord2d> free = Pottery.freespots(ctx, tiles, p, g);
		if(free.isEmpty())
		    continue;
		final Coord2d from = g.rc;
		free.sort(Comparator.comparingDouble(c -> c.dist(from)));
		final long id = g.id;
		if(!Swill.lift(ctx, g)) {
		    ctx.log("Pots: a pot off the pattern in %s couldn't be lifted; it is left", a.name);
		    gaveup.add(id);
		    continue;
		}
		boolean down = false;
		for(int i = 0; (i < free.size()) && (i < 3) && !down; i++)
		    down = setdown(ctx, id, free.get(i));
		if(!down) {
		    Gob o = Animals.byid(ctx, id);
		    if((o != null) && BotContext.carried(o))
			LiftDump.downhere(ctx, id);
		    gaveup.add(id);
		    notes.add("a pot off the pattern in " + a.name + " couldn't be set down on a spot");
		    continue;
		}
		moved++;
		any = true;
		break;	/* the free spots have changed: look again */
	    }
	    if(!any)
		break;
	}
	return(moved);
    }

    /* The Garden area to bring the next pot to: one known to have a free spot, else the next one walked to and counted. Null: none has room. */
    private Areas.Area garden(BotContext ctx, List<Areas.Area> gardens) {
	List<Areas.Area> c = new ArrayList<>(gardens);
	/* Areas pots were ordered for first, then the nearest. */
	while(!c.isEmpty()) {
	    ctx.check();
	    List<Areas.Area> owed = new ArrayList<>();
	    for(Areas.Area a : c) {
		if(Pottery.owed(a) > 0)
		    owed.add(a);
	    }
	    Areas.Area a = ctx.areas.nearest(ctx.lc, owed.isEmpty() ? c : owed);
	    c.remove(a);
	    Integer r = room.get(a.id);
	    if(r == null) {
		r = scout(ctx, a, false);
	    }
	    if(r > 0)
		return(a);
	}
	return(null);
    }

    /* Carries the finished pots to the Garden areas, one at a time. Returns how many were set down there. */
    private int deliver(BotContext ctx, List<Kiln> kilns) {
	List<Areas.Area> gardens = LightingBot.areas(ctx, Pottery.GARDEN);
	if(gardens.isEmpty()) {
	    notes.add("no area with the Garden role: finished pots stay in the kilns");
	    return(0);
	}
	int n = 0;
	for(Kiln k : kilns) {
	    while(k.done > 0) {
		ctx.check();
		Areas.Area ga = garden(ctx, gardens);
		if(ga == null)
		    return(n);
		Gob pot = takeout(ctx, k);
		if(pot == null) {
		    notes.add("a finished pot couldn't be lifted out of a kiln in " + k.area.name);
		    return(n);
		}
		k.done--;
		k.free++;
		final long pid = pot.id;
		Area tiles = ctx.arrive(ga);
		Gob cp = Animals.byid(ctx, pid);
		if((cp == null) || !BotContext.carried(cp)) {
		    notes.add("the pot being carried was lost on the way to " + ga.name);
		    return(n);
		}
		List<Coord2d> spots = Pottery.freespots(ctx, tiles, Pottery.plan(ga), cp);
		/* From the far side first, so pots set down don't stand in the way of the next. */
		Coord2d me = ctx.mypos();
		if(me != null)
		    spots.sort(Comparator.comparingDouble((Coord2d c) -> c.dist(me)).reversed());
		boolean down = false;
		for(int i = 0; (i < spots.size()) && (i < 4) && !down; i++) {
		    ctx.check();
		    Gob o = Animals.byid(ctx, pid);
		    if((o == null) || !BotContext.carried(o))
			break;
		    down = setdown(ctx, pid, spots.get(i));
		    if(!down)
			ctx.note("The pot didn't go down at %s; trying the next spot", spots.get(i));
		}
		room.put(ga.id, Math.max(0, spots.size() - 1));
		if(!down) {
		    Gob o = Animals.byid(ctx, pid);
		    if((o != null) && BotContext.carried(o))
			LiftDump.downhere(ctx, pid);
		    notes.add(spots.isEmpty() ? ("no free spot was left in " + ga.name + ": the pot was set down beside it")
			      : ("a pot couldn't be set down on its spot in " + ga.name + ": it stands where the character stood"));
		    if(spots.isEmpty()) {
			room.put(ga.id, 0);
			continue;
		    }
		    return(n);
		}
		n++;
		if(Pottery.owed(ga) > 0) {
		    Pottery.setowed(ga, Pottery.owed(ga) - 1);
		    ctx.areas.save();
		}
		AutoRun.setmade(n);
	    }
	}
	return(n);
    }

    /* Sets the carried pot down at spot: through the placement ghost as a barrel is, else with a right-click on the ground there (as the owner did it). */
    private static boolean setdown(BotContext ctx, long pid, Coord2d spot) {
	Gob o = Animals.byid(ctx, pid);
	if(o == null)
	    return(false);
	if(Swill.putdown(ctx, o, spot, 0))
	    return(true);
	o = Animals.byid(ctx, pid);
	if((o == null) || !BotContext.carried(o))
	    return(o != null);
	if(ctx.placing())
	    ctx.cancelplace();
	ctx.rclickmap(spot);
	LightingBot.until(ctx, () -> {
		Gob x = Animals.byid(ctx, pid);
		return((x == null) || !BotContext.carried(x) || ctx.placing());
	    }, 10000);
	if(ctx.placing()) {
	    ctx.placeat(spot, 0, 1);
	    ctx.waitfor(() -> {
		    Gob x = Animals.byid(ctx, pid);
		    return((x != null) && !BotContext.carried(x) && !ctx.placing());
		}, 6000);
	    if(ctx.placing())
		ctx.cancelplace();
	}
	Gob x = Animals.byid(ctx, pid);
	return((x != null) && !BotContext.carried(x));
    }

    /* Takes one finished pot out of the kiln: a click on it in the kiln's window lifts it. The carried pot, or null. */
    private Gob takeout(BotContext ctx, Kiln k) {
	for(int i = 0; i < 2; i++) {
	    ctx.check();
	    Gob g = gob(ctx, k);
	    if(g == null)
		return(null);
	    if(!ctx.approach(g, 2 * MCache.tilesz.x))
		ctx.note("Couldn't walk next to the kiln at %s; opening it anyway", g.rc);
	    Inventory inv = ctx.opencontainer(g, 8000);
	    if(inv == null)
		continue;
	    Storing.waitloaded(ctx, inv);
	    WItem pot = null;
	    for(WItem w : ctx.items(inv)) {
		if(fired(BotContext.itemname(w))) {
		    pot = w;
		    break;
		}
	    }
	    if(pot == null) {
		ctx.closewait(inv);
		k.done = 0;
		return(null);
	    }
	    ctx.take(pot);
	    /* Lifted over the head, not onto the cursor (owner). */
	    LightingBot.until(ctx, () -> (carriedgob(ctx) != null) || ctx.holding(), 20000);
	    if(inv.parent != null)
		ctx.closewait(inv);
	    Gob c = carriedgob(ctx);
	    if(c != null)
		return(c);
	    if(ctx.holding()) {
		/* On the cursor after all: back into the kiln's place in the inventory is not possible, so stop here. */
		ctx.putback();
		notes.add("the pot came onto the cursor instead of being lifted; it was put into the inventory");
		return(null);
	    }
	}
	return(null);
    }

    /* Shaping and loading */

    private Areas.Area claysrc = null;

    /* Makes up to need unfired pots and loads them into kilns that aren't burning. Returns how many were loaded. */
    private int make(BotContext ctx, List<Kiln> kilns, int need) {
	Areas.Area potter = LightingBot.nearest(ctx, Pottery.POTTER);
	if(potter == null) {
	    notes.add("no area with the Potter role (round the potter's wheel): no pots were shaped");
	    return(0);
	}
	List<Kiln> use = new ArrayList<>();
	for(Kiln k : kilns) {
	    /* Not one whose pots are part-way through a firing; an emptied kiln still burning its last fuel is fine. */
	    if(k.read && (k.free > 0) && (!k.burning || (k.raw == 0)))
		use.add(k);
	}
	/* Kilns already holding unfired pots are topped up first. */
	use.sort((a, b) -> Integer.compare(b.raw, a.raw));
	if(use.isEmpty()) {
	    notes.add("every kiln is burning or full: no new pots this run");
	    return(0);
	}
	int loaded = 0;
	for(Kiln k : use) {
	    ctx.check();
	    if(need <= 0)
		break;
	    int want = Math.min(need, k.free);
	    int have = Taking.carried(ctx, PotBot::unfired);
	    if(have < want)
		shape(ctx, potter, want - have);
	    have = Taking.carried(ctx, PotBot::unfired);
	    if(have <= 0)
		break;
	    int in = load(ctx, k, Math.min(have, want));
	    loaded += in;
	    need -= in;
	    if(in <= 0) {
		notes.add("a kiln in " + k.area.name + " took no pots");
		continue;
	    }
	    if(have < want)
		break;	/* out of clay or room */
	}
	int over = Taking.carried(ctx, PotBot::unfired);
	if(over > 0)
	    notes.add(over + " unfired pot" + ((over == 1) ? "" : "s") + " left in the inventory (no kiln had room); the next run loads them");
	if(loaded > 0)
	    notes.add(String.format("%d new pot%s shaped and loaded", loaded, (loaded == 1) ? "" : "s"));
	return(loaded);
    }

    /* Shapes up to n pots at the Potter area's wheel, 10 clay each. */
    private void shape(BotContext ctx, Areas.Area potter, int n) {
	n = Math.min(n, ctx.fitcount(ctx.maininv(), POTSZ));
	if(n <= 0) {
	    notes.add("no room in the inventory for an unfired pot (2 by 2)");
	    return;
	}
	Predicate<String> clay = PotBot::clay;
	int want = n * 10;
	if(Taking.carried(ctx, clay) < want) {
	    for(String item : new String[] {GameFacts.s("item.ballclay"), "gfx/invobjs/clay"}) {
		if(Taking.carried(ctx, clay) >= want)
		    break;
		Areas.Area from = LightingBot.fetch(ctx, potter, clay, item, want);
		if(from != null)
		    claysrc = from;
	    }
	}
	int can = Math.min(n, Taking.carried(ctx, clay) / 10);
	if(can <= 0) {
	    notes.add("not enough clay for a pot (10 each): a clay stockpile in the Potter area, or an area listing clay under Take");
	    return;
	}
	Area pt = ctx.arrive(potter);
	Gob wheel = ctx.nearest(ctx.gobs(BotContext.inarea(pt).and(BotContext.named(Pottery.WHEEL))));
	if(wheel == null) {
	    notes.add("no potter's wheel in " + potter.name);
	    return;
	}
	if(ctx.holding() && !ctx.putback())
	    return;
	if(!ctx.approach(wheel, 1.5 * MCache.tilesz.x))
	    ctx.note("Couldn't walk next to the potter's wheel at %s; the game walks the rest", wheel.rc);
	/* As the owner does it: a right-click on the wheel, then the craft. */
	ctx.rclick(wheel);
	ctx.sleep(300);
	ctx.waitfor(() -> !ctx.moving(), 10000);
	RecipeBot.closecraft(ctx);
	ctx.act("craft", "gpotdough");
	if(!ctx.waitfor(() -> RecipeBot.craftwnd(ctx) != null, 5000)) {
	    notes.add("the Garden Pot craft didn't open (is it in this character's craft menu?)");
	    return;
	}
	int got = 0, fails = 0;
	while(got < can) {
	    /* Drinking happens here, between pots: a drink in the middle of a round ends it without a pot. */
	    ctx.check();
	    Makewindow m = RecipeBot.craftwnd(ctx);
	    if(m == null) {
		ctx.act("craft", "gpotdough");
		if(!ctx.waitfor(() -> RecipeBot.craftwnd(ctx) != null, 5000))
		    break;
		m = RecipeBot.craftwnd(ctx);
	    }
	    final int c0 = Taking.carried(ctx, PotBot::unfired);
	    boolean ok;
	    try(AutoCloseable h = Needs.hold()) {
		synchronized(ctx.ui) {m.wdgmsg("make", 0);}
		ok = LightingBot.until(ctx, () -> Taking.carried(ctx, PotBot::unfired) > c0, 60000);
	    } catch(RuntimeException e) {
		throw(e);
	    } catch(Exception e) {
		throw(new RuntimeException(e));
	    }
	    if(ok) {
		got++;
		fails = 0;
		continue;
	    }
	    /* A round cut short is tried again while there is clay for it. */
	    if((++fails >= 3) || (Taking.carried(ctx, clay) < 10)) {
		notes.add("the wheel gave no pot (clay, the wheel, or room in the inventory)");
		break;
	    }
	    ctx.log("Pots: no pot came from that round; trying again");
	}
	RecipeBot.closecraft(ctx);
	ctx.log("Pots: %d of %d pot(s) shaped at the wheel in %s", got, can, potter.name);
    }

    /* Moves up to n carried unfired pots into the kiln. Returns how many went in. */
    private int load(BotContext ctx, Kiln k, int n) {
	Gob g = gob(ctx, k);
	if(g == null)
	    return(0);
	if(!ctx.approach(g, 2 * MCache.tilesz.x))
	    ctx.note("Couldn't walk next to the kiln at %s; opening it anyway", g.rc);
	Inventory inv = ctx.opencontainer(g, 8000);
	if(inv == null)
	    return(0);
	Storing.waitloaded(ctx, inv);
	int in = 0;
	for(WItem w : new ArrayList<>(ctx.items(ctx.maininv()))) {
	    ctx.check();
	    if((in >= n) || (ctx.fitcount(inv, POTSZ) <= 0))
		break;
	    if(!unfired(BotContext.itemname(w)))
		continue;
	    final int c0 = ctx.items(inv).size();
	    ctx.transfer(w);
	    if(!ctx.waitfor(() -> ctx.items(inv).size() > c0, 3000))
		break;
	    in++;
	}
	k.raw += in;
	if(in > 0) {
	    k.fresh = true;
	    k.dry = 0;
	}
	k.free = ctx.fitcount(inv, POTSZ);
	ctx.closewait(inv);
	return(in);
    }

    /* Fuel */

    private boolean splitfailed = false;
    /* Kilns still to be fed after the one being fed. */
    private int kilnsafter = 0;
    private int brought = 0;

    private double fuelbar(BotContext ctx, Kiln k) {
	Gob g = gob(ctx, k);
	if(g == null)
	    return(-1);
	ctx.approach(g, 2 * MCache.tilesz.x);
	Inventory inv = ctx.opencontainer(g, 8000);
	if(inv == null)
	    return(-1);
	Window w = inv.getparent(Window.class);
	double f = -1;
	if(w != null) {
	    ctx.sleep(300);
	    f = Swill.bar(ctx, w, "fuel");
	    if(f < 0)
		f = Swill.fill(ctx, w);
	}
	ctx.closewait(inv);
	return(f);
    }

    /* Brings the kiln's fuel up to what a firing needs, from the nearest Fuel area. True when it has enough. */
    private boolean fuel(BotContext ctx, Kiln k) {
	/* Read now, not at the start of the run: the last of the old fuel burns away while pots are carried and shaped. */
	double seen = fuelbar(ctx, k);
	if(seen >= 0)
	    k.fuel = seen;
	double full = GameFacts.d("num.kiln.fuel");
	/* Pots part-way through a firing (a kiln that ran out early) only need the rest of it, with a little over. */
	double target = ((k.dry > 0) && !k.fresh) ? Math.min(full, Math.max(0.10, (full * Math.max(0, 100 - k.dry) / 100.0) + 0.05)) : full;
	double enough = target - 0.01;
	if(k.fuel >= enough)
	    return(true);
	Areas.Area fa = LightingBot.nearest(ctx, Pottery.FUEL);
	if(fa == null) {
	    notes.add("no area with the Fuel role: the kilns got no fuel and were not lit");
	    return(false);
	}
	Pottery.Fuel f = Pottery.fuelof(fa);
	Predicate<String> is = f::is;
	Predicate<WItem> isw = w -> f.is(BotContext.itemname(w));
	double level = (k.fuel < 0) ? 0 : k.fuel;
	Areas.Area src = null;
	boolean ok = false;
	for(int i = 0; i < 5; i++) {
	    ctx.check();
	    if(level >= enough) {
		ok = true;
		break;
	    }
	    /* A hair under a whole number is that number: the bar's reading is rounded (23 branches read back as 22.99 branches' worth). */
	    int want = Math.max(1, (int)Math.ceil(((target + 0.005 - level) / f.share()) - 0.3));
	    want = Math.min(want, 60);
	    if(Taking.carried(ctx, is) < want) {
		Areas.Area from = LightingBot.fetch(ctx, fa, is, "gfx/invobjs" + f.item, want);
		if(from != null)
		    src = from;
	    }
	    /*
	     * No branches left anywhere: blocks are fetched and split into what is missing (the branches job),
	     * for this kiln and the ones still to be fed, so no loaded kiln is left unlit (owner). Not tried
	     * again once a try brought nothing.
	     */
	    if((Taking.carried(ctx, is) < want) && f.key.equals("branch") && !splitfailed) {
		int before = Taking.carried(ctx, is);
		int miss = (want - before) + (kilnsafter * (int)Math.ceil(GameFacts.d("num.kiln.fuel") / f.share()));
		ctx.log("Pots: %d branches short for this kiln and the %d still to feed; making them from blocks", miss, kilnsafter);
		try {
		    for(BotManager.Step st : ctx.mgr().parsejob("branches count=" + miss))
			ctx.mgr().runstep(st);
		    if(!notes.contains("branches were short: blocks were split into more"))
			notes.add("branches were short: blocks were split into more");
		} catch(BotContext.Stopped e) {
		    throw(e);
		} catch(InterruptedException e) {
		    throw(new BotContext.Stopped());
		} catch(Exception e) {
		    notes.add("branches were short and making them from blocks stopped: " + e.getMessage());
		}
		/* The branches job counted its branches as this run's; the pots brought are what counts. */
		AutoRun.setmade(brought);
		Areas.Area from = LightingBot.fetch(ctx, fa, is, "gfx/invobjs" + f.item, want);
		if(from != null)
		    src = from;
		if(Taking.carried(ctx, is) <= before)
		    splitfailed = true;
	    }
	    int have = Taking.carried(ctx, is);
	    if(have <= 0)
		break;
	    Gob g = gob(ctx, k);
	    if(g == null)
		break;
	    int used = LightingBot.use(ctx, is, g, LightingBot.ALL);
	    double now = fuelbar(ctx, k);
	    if(now < 0)
		break;
	    ctx.log("Pots: %d %s into the kiln, fuel %.0f%% -> %.0f%%", used, f.label.toLowerCase(), level * 100, now * 100);
	    if((used > 0) && (now > level + 0.005))
		f.learn((now - level) / used);
	    if((used <= 0) || (now <= level + 0.005)) {
		level = now;
		break;
	    }
	    level = now;
	}
	k.fuel = level;
	if(level >= enough)
	    ok = true;
	LightingBot.giveback(ctx, fa, null, src, isw, notes);
	if(!ok) {
	    int shortby = Math.max(1, (int)Math.ceil((target - level) / f.share()));
	    notes.add(String.format("a kiln in %s has only %.0f%% fuel (about %d %s short): it was not lit", k.area.name, level * 100, shortby, f.label.toLowerCase()));
	    Notify.alert("pots-fuel", "Not enough %s for the kilns: a kiln holding unfired pots has %.0f%% fuel and was not lit. Fill the Fuel area (%s)", f.label.toLowerCase(), level * 100, fa.name);
	    /* Branches can be made to order (the Split blocks into branches job). */
	    if(f.key.equals("branch") && !AutoRun.order.isEmpty()) {
		try {
		    Paving.requestorder(LightingBot.BRANCH, Math.max(shortby, 23), "Fuel for the kilns (garden pots)");
		} catch(RuntimeException e) {
		}
	    }
	}
	return(ok);
    }

    /* Fire */

    private static boolean torchlit(BotContext ctx) {return(LightingBot.held(ctx, "torch-l"));}

    private static WItem invtorch(BotContext ctx, boolean lit) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && (lit ? nm.endsWith("/torch-l") : nm.endsWith("/torch")))
		return(w);
	}
	return(null);
    }

    /*
     * Lights the kilns with the nearest Lighting area's torch: taken off its post (or out of the inventory),
     * lit on the brazier, used on each kiln, put out by putting it into the inventory, then hung back.
     * Returns how many kilns burn.
     */
    private int light(BotContext ctx, List<Kiln> ready) {
	Areas.Area la = LightingBot.nearest(ctx, Pottery.LIGHTING);
	if(la == null) {
	    notes.add("no area with the Lighting role (a brazier and a torch post): the kilns were not lit");
	    Notify.alert("pots-nolight", "The kilns are loaded and fuelled but there is no Lighting area to light them from. Draw one round a brazier and its torch post");
	    return(0);
	}
	Area lt = ctx.arrive(la);
	Gob brazier = ctx.nearest(ctx.gobs(BotContext.inarea(lt).and(BotContext.named(Pottery.BRAZIER))));
	if(brazier == null) {
	    notes.add("no brazier in " + la.name + ": the kilns were not lit");
	    return(0);
	}
	if(!LightingBot.burning(brazier) && !LightingBot.relight(ctx, la, lt, brazier, notes)) {
	    Notify.alert("pots-brazier", "The brazier in %s is out and couldn't be lit: the kilns are loaded but not burning", la.name);
	    return(0);
	}
	if(ctx.holding() && !ctx.putback())
	    return(0);
	int lit = 0;
	long postid = 0;
	try(AutoCloseable h = Needs.hold()) {
	    /* The torch. */
	    WItem own = invtorch(ctx, false);
	    if(own == null)
		own = invtorch(ctx, true);
	    if(own != null) {
		ctx.take(own);
		ctx.waitfor(ctx::holding, 3000);
	    } else {
		List<Gob> posts = ctx.gobs(BotContext.inarea(lt).and(BotContext.named(Pottery.TORCHPOST)));
		Gob post = null;
		for(Gob p : posts) {
		    if(LightingBot.overlay(p, "fx/eq") && ((post == null) || (p.rc.dist(brazier.rc) < post.rc.dist(brazier.rc))))
			post = p;
		}
		if(post == null) {
		    notes.add(posts.isEmpty() ? ("no torch post in " + la.name + ": the kilns were not lit") : ("no torch on the torch post in " + la.name + ": the kilns were not lit"));
		    return(0);
		}
		postid = post.id;
		ctx.approach(post, 2 * MCache.tilesz.x);
		ctx.rclick(post);
		if(!LightingBot.until(ctx, () -> LightingBot.held(ctx, "torch"), 15000)) {
		    notes.add("the torch didn't come off its post in " + la.name);
		    return(0);
		}
	    }
	    for(Kiln k : ready) {
		ctx.check();
		/* Lit on the brazier; again if it went out on the way. */
		if(!torchlit(ctx)) {
		    if(!LightingBot.held(ctx, "torch"))
			break;
		    Gob b = Animals.byid(ctx, brazier.id);
		    if(b == null) {
			ctx.arrive(la);
			b = Animals.byid(ctx, brazier.id);
		    }
		    if((b == null) || !ctx.approach(b, 2 * MCache.tilesz.x))
			break;
		    ctx.itemactgob(b, 0);
		    if(!LightingBot.until(ctx, () -> torchlit(ctx), 15000)) {
			notes.add("the torch didn't light on the brazier in " + la.name);
			break;
		    }
		}
		Gob g = gob(ctx, k);
		if((g == null) || !ctx.approach(g, 2 * MCache.tilesz.x)) {
		    notes.add("couldn't get to a kiln in " + k.area.name + " with the torch");
		    continue;
		}
		ctx.itemactgob(g, 0);
		final Gob fg = g;
		if(LightingBot.until(ctx, () -> kburning(fg), 20000)) {
		    k.burning = true;
		    lit++;
		} else {
		    notes.add("a kiln in " + k.area.name + " didn't catch fire");
		}
	    }
	    /* Out: into the inventory first (owner), never hung back lit. */
	    if(ctx.holding()) {
		ctx.putback();
		ctx.waitfor(() -> !ctx.holding(), 3000);
	    }
	    ctx.waitfor(() -> invtorch(ctx, false) != null, 3000);
	    WItem t = invtorch(ctx, false);
	    if(t == null) {
		if(invtorch(ctx, true) != null)
		    notes.add("the torch is still lit in the inventory: it was not hung back");
		return(lit);
	    }
	    Area back = ctx.arrive(la);
	    Gob post = (postid != 0) ? Animals.byid(ctx, postid) : null;
	    if(post == null) {
		for(Gob p : ctx.gobs(BotContext.inarea(back).and(BotContext.named(Pottery.TORCHPOST)))) {
		    if(!LightingBot.overlay(p, "fx/eq"))
			post = p;
		}
	    }
	    if(post == null) {
		notes.add("no empty torch post in " + la.name + ": the torch stays in the inventory");
		return(lit);
	    }
	    ctx.approach(post, 2 * MCache.tilesz.x);
	    t = invtorch(ctx, false);
	    if(t == null)
		return(lit);
	    ctx.take(t);
	    if(ctx.waitfor(ctx::holding, 3000)) {
		ctx.itemactgob(post, 0);
		if(!LightingBot.until(ctx, () -> !ctx.holding(), 15000)) {
		    ctx.putback();
		    notes.add("the torch didn't go back on its post in " + la.name + ": it stays in the inventory");
		}
	    }
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	}
	return(lit);
    }

    /* Asks for another run in mins minutes for the pots still to bring: of the Scheduler when this run came from it (as the same order, so its pots count), else the bot menu's schedule. */
    private void followup(BotContext ctx, int mins, int left, int tries) {
	Map<String, String> vals = new LinkedHashMap<>();
	if(left > 0)
	    vals.put("count", Integer.toString(left));
	if(tries > 0)
	    vals.put("tries", Integer.toString(tries));
	String job = BotParams.job("pots", vals);
	long now = System.currentTimeMillis();
	String when = new java.text.SimpleDateFormat("HH:mm").format(new Date(now + mins * 60000L));
	if(!Notify.RUN.isEmpty()) {
	    try {
		java.nio.file.Path f = Store.dir().resolve(FarmBot.RECHECKREQ);
		String ln = String.join("\t", Notify.RUN, Integer.toString(mins), "pots", "Garden pots", job, AutoRun.order) + "\n";
		java.nio.file.Files.write(f, ln.getBytes(java.nio.charset.StandardCharsets.UTF_8),
					  java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		notes.add("next run asked of the Scheduler for " + when);
	    } catch(java.io.IOException e) {
		notes.add("couldn't ask the Scheduler for the next run (" + e.getMessage() + "): run Garden pots at " + when);
	    }
	} else {
	    ctx.mgr().scheduler.once(now + mins * 60000L, job, "pots");
	    notes.add("next run set for " + when + " in the bot menu's schedule (the client must stay on)");
	}
    }
}
