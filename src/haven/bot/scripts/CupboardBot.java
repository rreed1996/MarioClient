package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * cupboards houses=AREA plan=yes|no quality=lowest|highest|any qmin=N qmax=N
 * Fills a house with cupboards: the player Shift+left-clicks the house from
 * outside (or starts the job on its ground floor) and every floor, the cellar included, is filled.
 *
 * The rules: a cupboard takes one tile; the tiles in front of the house's door, the cellar
 * door's tile and the tiles the stairs are used from stay free, joined by a walkway one tile wide;
 * every cupboard has at least one free side the character can reach (it is opened from the side, not
 * across a corner); as many cupboards as fit. The layout is worked out per room (CupboardLayout) from
 * the room as it stands: its floor tiles, what already stands on them, cupboards already built.
 *
 * The bot first walks the whole house once (cellar, then up every flight of stairs and down again):
 * where it lands on each floor is where the stairs are used from. Then each cupboard's sign is placed
 * facing its free side and built as any sign, its boards fetched from storage by leaving the house.
 */
public class CupboardBot extends Bot {
    /* Search steps per starting pattern: about two seconds for the biggest room seen (8 by 12). */
    static final int SEARCH = 300000;
    /* A room is at most this many tiles across. */
    static final int MAXROOM = 30;

    private House house;
    private int built = 0, placed = 0, planned = 0, there = 0;
    /* Cupboard signs from before with boards in them (part of planned), and the boards they still need, all together. */
    private int started = 0;
    private final Map<String, Integer> begunleft = new LinkedHashMap<>();
    /* Cupboards whose boards are still to be counted in storage (once, at the first sign). */
    private int tocount = 0;
    private BuildBot.Quality quality = BuildBot.Quality.ANY;

    /* One cupboard to build: its tile's middle and the way it faces, kept by place. */
    private static class Spot {
	final Locator.Loc at;
	final double ang;
	Spot(Locator.Loc at, double ang) {this.at = at; this.ang = ang;}
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean only = arg(args, "plan", "no").trim().toLowerCase().startsWith("y");
	quality = BuildBot.Quality.of(arg(args, "quality", "lowest"), arg(args, "qmin", ""), arg(args, "qmax", ""));
	if(ctx.holding()) {
	    ctx.putback();
	    if(ctx.holding())
		throw(new IllegalStateException("Something is on the cursor and doesn't fit back in the inventory: put it away and start again"));
	}
	/* Carrying something (a log left from another job), the character can't use signs or storage. */
	Gob load = House.carried(ctx);
	if(load != null)
	    throw(new IllegalStateException("The character is carrying " + BotContext.resname(load) + ": put it down and start again"));
	String hn = arg(args, "houses", "").trim();
	String why = null;
	try {
	    if(!hn.isEmpty()) {
		why = all(ctx, hn, only);
	    } else {
		house = House.here(ctx);
		if(house == null) {
		    house = House.pick(ctx, "Cupboards", "to fill with cupboards");
		    house.enter(ctx);
		}
		Map<Integer, List<Spot>> plans = survey(ctx, false);
		tocount = planned;
		for(int f : plans.keySet()) {
		    if(only)
			break;
		    ctx.check();
		    why = fill(ctx, f, plans.get(f));
		    if(why != null)
			break;
		}
		if(house.in)
		    house.exit(ctx);
	    }
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    why = e.getMessage();
	    throw(e);
	} finally {
	    AutoRun.setmade(built);
	    String line = only ? String.format("Cupboards: plan only: room for %d more cupboard(s), %d already there (the layouts are in the bot log)", planned, there)
		: String.format("Cupboards: %d built, %d sign(s) placed, of %d planned (%d were already there)", built, placed, planned, there);
	    if(skipped > 0)
		line += String.format("; %d house(s) left out (cellar not dug, or not entered: see the bot log)", skipped);
	    ctx.log("%s%s", line, (why != null) ? ("; stopped: " + why) : "");
	    Notify.info("%s%s", line, (why != null) ? ("; stopped: " + why) : "");
	}
	if(why != null)
	    throw(new IllegalStateException("Built " + built + " of " + planned + ": " + why));
    }

    /* Houses of an area left out of this run. */
    private int skipped = 0;

    /*
     * Every house of an area: each is walked and laid out first, so the boards for all of them are
     * counted in storage at once (what is missing is ordered); then they are filled one after another
     * as far as the boards go. A house whose cellar isn't dug is left out and told.
     * A reason the job stopped, or null.
     */
    private String all(BotContext ctx, String name, boolean only) {
	Areas.Area a = ctx.areas.byname(name);
	if(a == null)
	    throw(new IllegalArgumentException("No area named \"" + name + "\" (houses=)"));
	List<House> houses = House.inarea(ctx, a);
	if(houses.isEmpty())
	    throw(new IllegalStateException("No house the bot knows the door of stands in " + a.name));
	ctx.log("Cupboards: %d house(s) in %s", houses.size(), a.name);
	Map<House, Map<Integer, List<Spot>>> plans = new LinkedHashMap<>();
	for(House h : houses) {
	    ctx.check();
	    house = h;
	    try {
		h.enter(ctx);
		Map<Integer, List<Spot>> p = survey(ctx, true);
		if(p != null)
		    plans.put(h, p);
		else
		    skipped++;
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Cupboards: a %s is left out: %s", h.kind, e.getMessage());
		skipped++;
	    }
	    if(h.in)
		h.exit(ctx);
	}
	tocount = planned;
	if(only)
	    return(null);
	for(Map.Entry<House, Map<Integer, List<Spot>>> e : plans.entrySet()) {
	    ctx.check();
	    house = e.getKey();
	    String why = null;
	    for(int f : e.getValue().keySet()) {
		ctx.check();
		why = fill(ctx, f, e.getValue().get(f));
		if(why != null)
		    break;
	    }
	    if(house.in)
		house.exit(ctx);
	    if(why != null)
		return(why);
	}
	return(null);
    }

    /*
     * The walk through the house the character is in (the cellar, then every floor up) and the layout
     * of each of its rooms, from the top floor down, the cellar last. A cellar not dug out: with
     * skipundug the house is left (null), else the job ends there.
     */
    private Map<Integer, List<Spot>> survey(BotContext ctx, boolean skipundug) {
	int top = 0;
	boolean cellar = House.cellardoor(ctx) != null;
	if(cellar) {
	    try {
		house.go(ctx, -1);
	    } catch(House.Undug e) {
		/* A boulder came instead: set down, it waits for the cellar job (which chips it first). */
		Gob b = House.carried(ctx), cd = House.cellardoor(ctx);
		if((b != null) && (cd != null))
		    CellarBot.setdown(ctx, b, cd.rc, cd.id);
		if(!skipundug)
		    throw(e);
		ctx.log("Cupboards: a %s is left out: its cellar isn't dug out yet (run Dig a cellar first)", house.kind);
		return(null);
	    }
	    house.go(ctx, 0);
	} else {
	    ctx.log("Cupboards: this %s has no cellar door; its cellar is left out", house.kind);
	}
	while(house.hasup(ctx) && (top < 8))
	    house.go(ctx, ++top);
	ctx.log("Cupboards: the %s has %d floor(s)%s", house.kind, top + 1, cellar ? " and a cellar" : "");
	List<Integer> floors = new ArrayList<>();
	for(int f = top; f >= 0; f--)
	    floors.add(f);
	if(cellar)
	    floors.add(-1);
	Map<Integer, List<Spot>> plans = new LinkedHashMap<>();
	for(int f : floors) {
	    ctx.check();
	    house.go(ctx, f);
	    plans.put(f, plan(ctx, f));
	}
	return(plans);
    }

    private static String floorname(int f) {
	return((f < 0) ? "cellar" : (f == 0) ? "ground floor" : ("floor " + (f + 1)));
    }

    /*
     * Reads the room the character stands in and lays it out: the floor is every tile joined to the
     * character's that has the same ground; a tile with something standing on it is no floor.
     */
    private List<Spot> plan(BotContext ctx, int f) {
	MCache map = ctx.ui.sess.glob.map;
	Coord2d me = ctx.mypos();
	Coord t0 = BotContext.tileof(me);
	int id0 = map.gettile(t0);
	Set<Coord> room = new LinkedHashSet<>();
	Deque<Coord> q = new ArrayDeque<>();
	room.add(t0);
	q.add(t0);
	Coord[] nb = {Coord.of(1, 0), Coord.of(-1, 0), Coord.of(0, 1), Coord.of(0, -1)};
	while(!q.isEmpty()) {
	    Coord c = q.poll();
	    for(Coord d : nb) {
		Coord n = c.add(d);
		if(room.contains(n))
		    continue;
		if((Math.abs(n.x - t0.x) > MAXROOM) || (Math.abs(n.y - t0.y) > MAXROOM))
		    throw(new IllegalStateException("Can't make out the room on the " + floorname(f) + ": its floor has no end (ground " + ctx.tilename(t0) + ")"));
		int id;
		try {
		    id = map.gettile(n);
		} catch(Loading l) {
		    continue;
		}
		if(id == id0) {
		    room.add(n);
		    q.add(n);
		}
	    }
	}
	int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
	for(Coord c : room) {
	    x0 = Math.min(x0, c.x); y0 = Math.min(y0, c.y);
	    x1 = Math.max(x1, c.x); y1 = Math.max(y1, c.y);
	}
	int w = x1 - x0 + 1, h = y1 - y0 + 1;
	int[] cell = new int[w * h];
	for(Coord c : room)
	    cell[((c.y - y0) * w) + (c.x - x0)] = CupboardLayout.FLOOR;

	/* What stands in the room. */
	String cup = GameFacts.s("obj.cupboard"), sign = GameFacts.s("obj.consobj"), cdoor = GameFacts.s("obj.cellardoor");
	Gob pl = ctx.player();
	Gob hd = House.insidedoor(ctx);
	List<Coord> keep = new ArrayList<>();
	List<Coord> fixed = new ArrayList<>();
	List<Gob> signs = new ArrayList<>();
	double s = 3.0;
	double[][] probe = {{0, 0}, {s, s}, {-s, s}, {s, -s}, {-s, -s}};
	for(Gob g : ctx.gobs(g -> true)) {
	    if(((pl != null) && (g.id == pl.id)) || (g.getattr(Following.class) != null))
		continue;
	    String r = BotContext.resname(g);
	    if((r == null) || ((hd != null) && (g.id == hd.id)))
		continue;
	    Coord gt = BotContext.tileof(g.rc);
	    if(r.equals(cdoor)) {
		/* It can lie across two tiles (on the line between them). */
		for(double[] d : new double[][] {{2, 2}, {-2, 2}, {2, -2}, {-2, -2}})
		    keep.add(BotContext.tileof(Coord2d.of(g.rc.x + d[0], g.rc.y + d[1])));
		continue;
	    }
	    if(r.equals(cup) || r.equals(sign)) {
		fixed.add(gt);
		if(r.equals(sign) && room.contains(gt))
		    signs.add(g);
		continue;
	    }
	    List<Coord2d[]> boxes;
	    try {
		boxes = ClearPath.hitboxes(g);
	    } catch(Loading l) {
		boxes = Collections.emptyList();
	    }
	    List<Integer> hit = new ArrayList<>();
	    for(Coord c : room) {
		Coord2d m = BotContext.tilecenter(c);
		boolean in = false;
		for(Coord2d[] p : boxes) {
		    if(p.length < 3)
			continue;
		    for(double[] d : probe) {
			if(inside(Coord2d.of(m.x + d[0], m.y + d[1]), p)) {
			    in = true;
			    break;
			}
		    }
		    if(in)
			break;
		}
		if(in)
		    hit.add(((c.y - y0) * w) + (c.x - x0));
	    }
	    if(hit.isEmpty())
		continue;
	    /* The house's own shell can reach across the whole room: it is no furniture. */
	    if(hit.size() > room.size() / 2) {
		ctx.log("Cupboards: %s covers %d of the room's %d tiles; not counted as standing on them", r, hit.size(), room.size());
		continue;
	    }
	    for(int i : hit)
		cell[i] = CupboardLayout.WALL;
	}
	/* Kept free: in front of the house's door, the cellar door, where the character landed on this floor. */
	if(hd != null) {
	    for(Coord c : room) {
		if(BotContext.tilecenter(c).dist(hd.rc) < 0.75 * MCache.tilesz.x)
		    keep.add(c);
	    }
	}
	for(Locator.Loc l : house.arrivals.getOrDefault(f, Collections.emptyList())) {
	    Coord2d c = ctx.lc.resolve(l);
	    if(c != null) {
		for(double[] d : new double[][] {{1, 1}, {-1, 1}, {1, -1}, {-1, -1}})
		    keep.add(BotContext.tileof(Coord2d.of(c.x + d[0], c.y + d[1])));
	    }
	}
	keep.add(t0);
	for(Coord c : fixed) {
	    if(room.contains(c))
		cell[((c.y - y0) * w) + (c.x - x0)] = CupboardLayout.FIXED;
	}
	for(Coord c : keep) {
	    if(room.contains(c))
		cell[((c.y - y0) * w) + (c.x - x0)] = CupboardLayout.KEEP;
	}
	CupboardLayout lay = new CupboardLayout(w, h, cell, 20261218L + f).solve(SEARCH);
	int old = 0;
	for(int i = 0; i < w * h; i++) {
	    if(cell[i] == CupboardLayout.FIXED)
		old++;
	}
	ctx.log("Cupboards: %s, %d by %d tiles: %d new cupboard(s), %d already there (C new, c there, . walkway, X kept free, # not floor; top row is north)", floorname(f), w, h, lay.count, old);
	for(String ln : lay.lines())
	    ctx.log("Cupboards:   %s", ln);
	/* Cupboard signs from before: what each still needs is read and counted, and they are finished first. */
	List<Spot> ret = new ArrayList<>();
	String title = GameFacts.s("win.cupboard");
	for(Gob g : signs) {
	    ctx.check();
	    Map<String, Integer> l = BuildBot.left(ctx, g, title);
	    if(l == null)
		continue;
	    started++;
	    planned++;
	    old--;
	    for(Map.Entry<String, Integer> e : l.entrySet())
		begunleft.merge(e.getKey(), e.getValue(), Integer::sum);
	    ctx.log("Cupboards: a cupboard sign on the %s is started; it still needs %s", floorname(f), BuildBot.text(l));
	    ret.add(new Spot(ctx.lc.loc(g.rc), g.a));
	}
	planned += lay.count;
	there += Math.max(0, old);
	List<double[]> order = new ArrayList<>();
	for(int i = 0; i < w * h; i++) {
	    if(!lay.cup[i])
		continue;
	    int a = lay.access(i);
	    if(a < 0)
		continue;
	    Coord c = Coord.of(x0 + (i % w), y0 + (i / w)), ac = Coord.of(x0 + (a % w), y0 + (a / w));
	    Coord2d m = BotContext.tilecenter(c);
	    /* A cupboard's front is the way it faces (facing 270 degrees opens to the north). */
	    order.add(new double[] {m.x, m.y, Math.atan2(ac.y - c.y, ac.x - c.x), m.dist(me)});
	}
	/* Furthest from where the character came in first. */
	order.sort(Comparator.comparingDouble((double[] o) -> -o[3]));
	for(double[] o : order)
	    ret.add(new Spot(ctx.lc.loc(Coord2d.of(o[0], o[1])), o[2]));
	return(ret);
    }

    private static boolean inside(Coord2d c, Coord2d[] p) {
	boolean in = false;
	for(int i = 0, j = p.length - 1; i < p.length; j = i++) {
	    if(((p[i].y > c.y) != (p[j].y > c.y)) &&
	       (c.x < (p[j].x - p[i].x) * (c.y - p[i].y) / (p[j].y - p[i].y) + p[i].x))
		in = !in;
	}
	return(in);
    }

    private static Gob at(BotContext ctx, String res, Coord2d c) {
	return(ctx.nearest(ctx.gobs(g -> res.equals(BotContext.resname(g)) && (g.rc.dist(c) < MCache.tilesz.x * 0.45))));
    }

    /* Builds the cupboards planned for floor f; a reason to stop the job, or null. */
    private String fill(BotContext ctx, int f, List<Spot> spots) {
	String cup = GameFacts.s("obj.cupboard"), sign = GameFacts.s("obj.consobj"), title = GameFacts.s("win.cupboard");
	int failed = 0;
	for(Spot sp : spots) {
	    ctx.check();
	    house.go(ctx, f);
	    Coord2d c = ctx.lc.resolve(sp.at);
	    if(c == null)
		return("lost the place of a cupboard on the " + floorname(f));
	    if(at(ctx, cup, c) != null)
		continue;
	    Gob sg = at(ctx, sign, c);
	    if(sg == null) {
		sg = place(ctx, c, sp.ang);
		if(sg == null) {
		    if(++failed >= 3)
			return("three cupboard signs in a row couldn't be placed on the " + floorname(f));
		    continue;
		}
		placed++;
	    }
	    BuildBot.Opts o = new BuildBot.Opts();
	    o.only = title;
	    o.trip = house.trip(f, sp.at);
	    /* An empty sign is gone when the character leaves the house for boards: it is placed again on the way back. */
	    o.replace = () -> {
		Coord2d c2 = ctx.lc.resolve(sp.at);
		return((c2 == null) ? null : place(ctx, c2, sp.ang));
	    };
	    o.quality = quality;
	    o.total = tocount;
	    o.what = "cupboard(s)";
	    /* Storage is counted for the signs started before by what they still need, and whole cupboards for the rest. */
	    o.left = (tocount > 0) ? begunleft : null;
	    o.fresh = planned - started;
	    /* Boards for the cupboards still to come are brought too, as many as the bag holds. */
	    o.carry = Math.max(1, planned - built);
	    tocount = 0;
	    BuildBot.Result r = BuildBot.buildsign(ctx, sg, o);
	    if(r == BuildBot.Result.DONE) {
		failed = 0;
		AutoRun.setmade(++built);
		ctx.note("Cupboards: %d of %d built", built, planned);
	    } else if(r == BuildBot.Result.SHORT) {
		return("storage ran out of boards");
	    } else if(r == BuildBot.Result.SKIPPED) {
		return("a material has no items chosen (Scheduler, Orders tab, Construction groups)");
	    } else {
		ctx.log("Cupboards: the sign at %s couldn't be built; going on", BotContext.tileof(c));
		if(++failed >= 3)
		    return("three cupboard signs in a row couldn't be built on the " + floorname(f));
	    }
	}
	return(null);
    }

    /* Whether something that takes room stands on the tile centred at m (not the character, nothing carried). */
    private static boolean taken(BotContext ctx, Coord2d m) {
	String cup = GameFacts.s("obj.cupboard"), sign = GameFacts.s("obj.consobj");
	Gob pl = ctx.player();
	double r = MCache.tilesz.x * 0.45;
	for(Gob g : ctx.gobs(g -> g.rc.dist(m) < 2 * MCache.tilesz.x)) {
	    if(((pl != null) && (g.id == pl.id)) || (g.getattr(Following.class) != null))
		continue;
	    String res = BotContext.resname(g);
	    /* Walked over, such as the cellar door: no room taken. */
	    if(Pathfinder.grounditem(res))
		continue;
	    if((res != null) && (res.equals(cup) || res.equals(sign))) {
		if(g.rc.dist(m) < r)
		    return(true);
		continue;
	    }
	    List<Coord2d[]> boxes;
	    try {
		boxes = ClearPath.hitboxes(g);
	    } catch(Loading l) {
		boxes = Collections.emptyList();
	    }
	    for(Coord2d[] p : boxes) {
		/* The house's own shell reaches across the whole room: it is no furniture. */
		if((p.length < 3) || (area(p) > 4 * MCache.tilesz.x * MCache.tilesz.y))
		    continue;
		if(inside(m, p))
		    return(true);
	    }
	}
	return(false);
    }

    private static double area(Coord2d[] p) {
	double a = 0;
	for(int i = 0, j = p.length - 1; i < p.length; j = i++)
	    a += (p[j].x * p[i].y) - (p[i].x * p[j].y);
	return(Math.abs(a) / 2);
    }

    /*
     * Walks onto a free square next to the tile at c (the cupboard's front first, then its sides, then
     * its back), so the character is clear of the spot when the sign goes down: where it stands, or null.
     */
    private static Coord2d standby(BotContext ctx, Coord2d c, double ang) {
	double t = MCache.tilesz.x;
	for(double turn : new double[] {0, Math.PI / 2, -Math.PI / 2, Math.PI}) {
	    ctx.check();
	    Coord2d n = c.add(Coord2d.of(t, 0).rot(ang + turn));
	    if(taken(ctx, n))
		continue;
	    Coord2d me = ctx.mypos();
	    if((me != null) && (me.dist(n) < 0.25 * t))
		return(n);
	    if(ctx.walk(n, 0.2 * t)) {
		me = ctx.mypos();
		if((me != null) && (me.dist(n) < 0.5 * t))
		    return(n);
	    }
	}
	return(null);
    }

    /* Places a cupboard's sign on the tile at c, facing ang: the sign once it stands, else null. */
    private Gob place(BotContext ctx, Coord2d c, double ang) {
	String sign = GameFacts.s("obj.consobj");
	try(Timing.Span t = Timing.begin("placing signs")) {
	    if(ctx.placing())
		ctx.cancelplace();
	    /* Onto a free square next to the spot first (its front first), by the bot's own path. */
	    if(standby(ctx, c, ang) == null) {
		ctx.log("Cupboards: no free square next to %s to stand on", BotContext.tileof(c));
		return(null);
	    }
	    synchronized(ctx.ui) {ctx.gui.menu.wdgmsg("act", GameFacts.s("act.build"), Inv.shortname(GameFacts.s("obj.cupboard")), 0);}
	    if(!ctx.waitfor(ctx::placing, 5000))
		throw(new IllegalStateException("Cupboard can't be picked from the build menu (is it learned by this character?)"));
	    ctx.placeat(c, ang, 0);
	    /* The cue: a sign standing on the tile. */
	    boolean up = ctx.waitfor(() -> at(ctx, sign, c) != null, 30000);
	    if(ctx.placing())
		ctx.cancelplace();
	    ctx.waitfor(() -> !ctx.placing(), 2000);
	    if(!up) {
		ctx.log("Cupboards: the game didn't put the sign down at %s", BotContext.tileof(c));
		return(null);
	    }
	    ctx.waitstopped(3000);
	    return(at(ctx, sign, c));
	}
    }
}
