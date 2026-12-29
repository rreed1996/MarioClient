package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.Predicate;

/*
 * House Storage areas (Areas.KHOUSE): one area drawn outside around a house, holding every container on every
 * floor of it, the cellar included (owner). Each Put item can have a share, in percent of all the house's
 * container squares; what the shares leave over is free room for new harvest.
 *
 * Bots work in the house through its floors (Areas.floors): each is found here by walking through the house
 * once (learn), and from then on a job sees it as a containers Storage area, reached over the routes through
 * the door and the stairs like any area inside a house. So storing and taking need nothing of their own.
 *
 * Manage inventory (trim) reads every container on every floor and, for each item over its share, takes its
 * lowest quality out until it is at or just under the share. Storing is never refused by a share; an item
 * under its share is left alone; what isn't on the Put list is left alone and simply uses up free room.
 */
public class HouseStore {
    /* A room is at most this many tiles across (as the cupboard bot reads it). */
    static final int MAXROOM = 30;

    /* The room the character stands in: every tile joined to its own with the same ground, as one rectangle. */
    private static haven.Area room(BotContext ctx) {
	MCache map = ctx.ui.sess.glob.map;
	Coord t0 = BotContext.tileof(ctx.mypos());
	int id0 = map.gettile(t0);
	Set<Coord> room = new HashSet<>();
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
		    throw(new IllegalStateException("can't make out the room: its floor has no end (ground " + ctx.tilename(t0) + ")"));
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
	return(haven.Area.corn(Coord.of(x0, y0), Coord.of(x1 + 1, y1 + 1)));
    }

    /*
     * Walks through the house standing in a house Storage area and saves its floors: the ground floor, each
     * floor above, and the cellar when it is dug out. A house without waypoints gets them first, and its cellar
     * is joined to them. The character ends outside again. False when no house was found there.
     */
    static boolean learn(BotContext ctx, Areas.Area h) {
	List<House> hs = House.inarea(ctx, h);
	if(hs.isEmpty()) {
	    ctx.log("House storage: no house the bot knows the door of stands in %s; draw the area around the house", h.name);
	    return(false);
	}
	House pick = hs.get(0);
	if(hs.size() > 1) {
	    /* One house per area: the one nearest the area's middle. */
	    double bd = Double.MAX_VALUE;
	    for(House x : hs) {
		double d;
		try {
		    d = ctx.lc.dist(x.outside, h.center());
		} catch(RuntimeException e) {
		    d = Double.MAX_VALUE;
		}
		if(d < bd) {
		    bd = d;
		    pick = x;
		}
	    }
	    ctx.log("House storage: %d houses stand in %s; only the %s nearest its middle is used (one area per house)", hs.size(), h.name, pick.kind);
	}
	final House ho = pick;
	ctx.log("House storage: walking through the %s in %s once, to find its floors", ho.kind, h.name);
	String made = ho.ensurelinks(ctx);
	if(made != null)
	    ctx.log("House storage: %s", made);
	List<Integer> nums = new ArrayList<>();
	List<Locator.Loc> uls = new ArrayList<>();
	List<Coord> szs = new ArrayList<>();
	Runnable rec = () -> {
	    haven.Area r = room(ctx);
	    nums.add(ho.floor);
	    uls.add(ctx.lc.loc(Coord2d.of(r.ul).mul(MCache.tilesz)));
	    szs.add(r.sz());
	    ctx.log("House storage: %s of %s is %d by %d tiles", Areas.floorname(ho.floor), h.name, r.sz().x, r.sz().y);
	};
	ho.enter(ctx);
	try {
	    rec.run();
	    int top = 0;
	    while(ho.hasup(ctx) && (top < 7)) {
		ho.go(ctx, ++top);
		rec.run();
	    }
	    ho.go(ctx, 0);
	    Gob cd = House.cellardoor(ctx);
	    if(cd != null) {
		Locator.Loc doorat = ctx.lc.loc(cd.rc);
		try {
		    ho.go(ctx, -1);
		    String cl = House.linkcellar(ctx, doorat);
		    if(cl != null)
			ctx.log("House storage: %s", cl);
		    rec.run();
		    ho.go(ctx, 0);
		} catch(House.Undug e) {
		    /* A boulder came instead: set down, it waits for the cellar job. */
		    Gob b = House.carried(ctx), d2 = House.cellardoor(ctx);
		    if((b != null) && (d2 != null))
			CellarBot.setdown(ctx, b, d2.rc, d2.id);
		    ctx.log("House storage: the cellar of %s isn't dug out yet; it is left out", h.name);
		}
	    }
	} finally {
	    try {
		ho.exit(ctx);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("House storage: couldn't walk back out of the %s: %s", ho.kind, e.getMessage());
	    }
	}
	if(nums.isEmpty())
	    return(false);
	ctx.areas.setfloors(h, nums, uls, szs);
	ctx.log("House storage: %s has %d floor(s); bots store and take there from now on", h.name, nums.size());
	return(true);
    }

    /*
     * Before a job stores or takes: every house Storage area not walked through yet, that lists something the
     * job cares about (null: any), is walked through now. A house that can't be is left out, with the reason.
     */
    static void ensure(BotContext ctx, Predicate<Areas.Area> cares) {
	for(Areas.Area h : ctx.areas.houses()) {
	    if(!ctx.areas.floors(h).isEmpty() || ((cares != null) && !cares.test(h)))
		continue;
	    ctx.check();
	    try {
		learn(ctx, h);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("House storage: %s is left out for now: %s", h.name, e.getMessage());
	    }
	}
    }

    /*
     * Manage inventory's step for one house: counts the squares of every container on every floor, and for each
     * Put item with a share takes its lowest-quality stacks out (swill, Dumping zone or Overflow) until it
     * uses at most its share of all the squares. Returns how many units went.
     */
    static int trim(BotContext ctx, Areas.Area h, boolean dry) {
	List<String> pats = new ArrayList<>();
	List<Integer> shares = new ArrayList<>();
	for(String e : h.put) {
	    String p = Areas.itempat(e);
	    if((Areas.share(e) > 0) && !pats.contains(p)) {
		pats.add(p);
		shares.add(Areas.share(e));
	    }
	}
	if(pats.isEmpty()) {
		ctx.log("InvMan: %s (house) has no shares set on its Put items; nothing to trim", h.name);
	    return(0);
	}
	List<Areas.Area> fls = ctx.areas.floors(h);
	if(fls.isEmpty()) {
	    ctx.log("InvMan: %s (house) couldn't be walked through, so its shares aren't checked", h.name);
	    return(0);
	}
	/* Per floor, per item: what each container was seen to hold. Each stack: {quality, units, squares, item, floor}. */
	List<List<Map<Long, List<double[]>>>> seen = new ArrayList<>();
	List<double[]> stacks = new ArrayList<>();
	int total = 0, used = 0, missed = 0;
	for(int f = 0; f < fls.size(); f++) {
	    List<Map<Long, List<double[]>>> fs = new ArrayList<>();
	    for(int i = 0; i < pats.size(); i++)
		fs.add(new HashMap<>());
	    seen.add(fs);
	    /* A floor that can't be reached would make the house look smaller than it is, and every share with it. */
	    int[] r;
	    try {
		r = ManageBot.scan(ctx, fls.get(f), pats, fs, stacks, f, dry);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("InvMan: the %s of %s couldn't be read (%s); its shares aren't trimmed this run", Areas.floorname(fls.get(f).floor), h.name, e.getMessage());
		return(0);
	    }
	    total += r[0]; used += r[1]; missed += r[2];
	}
	if(total == 0) {
	    ctx.log("InvMan: %s (house) has no containers that could be read; shares not checked", h.name);
	    return(0);
	}
	ctx.log("InvMan: %s's containers use %d of %d squares (%d%%) on %d floor(s)%s", h.name, used, total, used * 100 / total, fls.size(),
		(missed > 0) ? (" (" + missed + " container(s) couldn't be opened, not counted)") : "");
	stacks.sort(Comparator.comparingDouble(st -> st[0]));
	int sent = 0;
	List<String> lines = new ArrayList<>();
	for(int i = 0; i < pats.size(); i++) {
	    String pat = pats.get(i);
	    int max = total * shares.get(i) / 100, has = 0;
	    for(double[] st : stacks) {
		if((int)st[3] == i)
		    has += (int)st[2];
	    }
	    int over = has - max;
	    ctx.log("InvMan: %s holds %d square(s) of %s (%d%%), share %d%% = %d%s", h.name, has, Inv.shortname(pat), has * 100 / total, shares.get(i), max,
		    (over > 0) ? (": " + over + " square(s) of the lowest quality to " + ManageBot.rest(pat)) : "");
	    if(over <= 0)
		continue;
	    int[] need = new int[fls.size()];
	    int freed = 0, units = 0;
	    for(double[] st : stacks) {
		if(freed >= over)
		    break;
		if((int)st[3] != i)
		    continue;
		need[(int)st[4]] += (int)st[1];
		units += (int)st[1];
		freed += (int)st[2];
	    }
	    if(dry) {
		ctx.log("InvMan: would take the lowest %d %s out of %s", units, Inv.shortname(pat), h.name);
		continue;
	    }
	    Predicate<String> isit = nm -> Areas.matchpat(pat, nm);
	    int went = 0;
	    for(int f = 0; f < fls.size(); f++) {
		if(need[f] > 0)
		    went += Surplus.takeout(ctx, fls.get(f), isit, pat, need[f], seen.get(f).get(i), w -> Storing.away(ctx, w, false));
	    }
	    sent += went;
	    if(went > 0)
		lines.add(went + " " + Inv.shortname(pat));
	}
	if(!lines.isEmpty())
	    ManageBot.notes.add("🏠 " + h.name + ": lowest quality out to keep the shares: " + String.join(", ", lines));
	return(sent);
    }
}
