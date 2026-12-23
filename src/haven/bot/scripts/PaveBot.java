package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * pave [area=NAME] [stone=KIND]
 * Paves every Paving area (or one) with the stone chosen in its role settings: every tile not already paved
 * with it, unpaved ground first, then paving of other stone. Stone comes from Storage areas whose Take list
 * names that stone (not Any stone); what they lack is ordered from the Scheduler at the end.
 * Tiles that won't pave as they are (forest floor) are hand-plowed once the rest is paved, then paved.
 * Tiles that change neither way (under objects) are left alone without a word.
 */
public class PaveBot extends Bot {
    /* Selections in a row that laid nothing before the run gives up. */
    static final int STUCK = 3;

    private String kind;
    private Areas.Area area;
    private final Set<Coord> skip = new HashSet<>();
    /* Tiles a rectangle laid nothing on: hand-plowed once nothing else is left, then paved. */
    private final Set<Coord> plow = new HashSet<>();
    private int plowed = 0;
    private boolean noplow = false;
    /* Stamina (0-1) a plowed tile costs, learned like the paving cost. */
    private double plowcost = 0.02;
    private int laid = 0, fetched = 0;
    /* Stamina (0-1) a tile costs, learned from each rectangle; laying never stops for a drink, so a rectangle is sized to it. */
    private double cost = 0.02;

    /* Stone still needed per kind, after storage ran out: ordered at the end of the run. */
    private final Map<String, Integer> short_ = new TreeMap<>();

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String over = StoneBot.stonename(arg(args, "stone", ""));
	String an = rest(args, "area");
	List<Areas.Area> zs = new ArrayList<>();
	if(an.isEmpty()) {
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Paving.ROLE, null))
		    zs.add(a);
	    }
	    if(zs.isEmpty())
		throw(new IllegalStateException("No area has the Paving role: give one that role in Bots > Areas"));
	} else {
	    Areas.Area z = ctx.areas.byname(an);
	    if((z == null) || !z.has(Paving.ROLE, null))
		throw(new IllegalStateException("No Paving area named " + an));
	    zs.add(z);
	}
	List<String> lines = new ArrayList<>();
	try {
	    for(Areas.Area z : zs) {
		ctx.check();
		String k = over.isEmpty() ? Paving.stoneof(z) : over;
		if(k.isEmpty()) {
		    lines.add(z.name + ": no stone chosen in its role settings");
		    continue;
		}
		lines.add(pave(ctx, z, k));
	    }
	    if(StoneBot.carried(ctx, "") > 0) {
		try {
		    StoneBot.store(ctx, "");
		} catch(IllegalStateException e) {
		    ctx.note("The stone left over couldn't be stored: %s", e.getMessage());
		}
	    }
	    /* What storage didn't have becomes an order (the Scheduler raises an open one instead of adding another). */
	    for(Map.Entry<String, Integer> e : short_.entrySet()) {
		Paving.requestorder("gfx/invobjs/" + e.getKey(), e.getValue(), "paving");
		lines.add(String.format("Ordered %d %s", e.getValue(), e.getKey()));
	    }
	} finally {
	    for(String l : lines)
		ctx.log("%s", l);
	    if(!lines.isEmpty())
		Notify.infoblock(lines);
	}
    }

    /* Paves one area with stone k. The summary line. */
    private String pave(BotContext ctx, Areas.Area z, String k) throws Exception {
	kind = k;
	area = z;
	skip.clear();
	plow.clear();
	laid = fetched = plowed = 0;
	ctx.log("Paving %s with %s", z.name, kind);
	/* Only the chosen stone is carried, so the game can't lay another kind. */
	if(StoneBot.carried(ctx, "") > StoneBot.carried(ctx, kind))
	    StoneBot.store(ctx, "");
	String why = null;
	int left = -1, stuck = 0;
	{
	    ctx.arrive(z);
	    for(int round = 0; round < 500; round++) {
		ctx.check();
		haven.Area tiles = area.tiles(ctx.lc);
		if(tiles == null)
		    tiles = ctx.arrive(area);
		boolean[] todo = todo(ctx, tiles);
		left = count(todo);
		haven.Area r = Paving.nextrect(todo, tiles, Sections.SIZE);
		if(r == null) {
		    haven.Area u = unloaded(ctx, tiles);
		    if(u != null) {
			Sections.enter(ctx, area, u);
			if(unloaded(ctx, u) != null) {
			    for(Coord c : u)
				skip.add(c);
			}
			continue;
		    }
		    /* Everything pavable is done: plow what wouldn't pave, and pave it next round. */
		    if(!plow.isEmpty()) {
			plowpass(ctx, tiles);
			continue;
		    }
		    break;
		}
		if(StoneBot.carried(ctx, kind) == 0) {
		    if(!fetch(ctx, left)) {
			why = "out of " + kind;
			short_.merge(kind, left, Integer::sum);
			break;
		    }
		    continue;
		}
		/*
		 * Stepping aside doesn't stop the paving and drinking while paving doesn't take (owner): with
		 * stone in hand, drink up right before laying, then lay only what the stamina left pays for.
		 */
		double st = ctx.stamina();
		if((st >= 0) && (st < Needs.drinkto / 100.0) && (st < 0.9))
		    Needs.drink(ctx);
		st = ctx.stamina();
		int most = (st < 0) ? 25 : (int)Math.floor((st - GameFacts.i("num.pave.floor") / 100.0) / cost);
		r = Paving.nextrect(todo, tiles, Sections.SIZE, Math.max(1, most));
		int n = lay(ctx, r, todo, tiles);
		if(n > 0) {
		    stuck = 0;
		} else if(n == 0) {
		    /* Nothing laid with stone carried: the game won't pave these as they are; plowed later. */
		    for(Coord c : r) {
			if(todo[idx(tiles, c)])
			    (noplow ? skip : plow).add(c);
		    }
		} else if(++stuck >= STUCK) {
		    why = "too tired to go on, and drinking didn't help";
		    break;
		}
	    }
	    haven.Area ft = area.tiles(ctx.lc);
	    if(ft != null)
		left = count(todo(ctx, ft));
	}
	return(String.format("Paving %s with %s: %d tiles laid%s, %d stone fetched, %s", z.name, kind, laid,
			     (plowed > 0) ? String.format(" (%d plowed first)", plowed) : "", fetched,
			     (left == 0) ? "all done" : (((left < 0) ? "?" : Integer.toString(left)) + " tiles left" + ((why == null) ? "" : (" (" + why + ")")))));
    }

    private static int idx(haven.Area tiles, Coord c) {
	return(((c.y - tiles.ul.y) * tiles.sz().x) + (c.x - tiles.ul.x));
    }

    private static int count(boolean[] todo) {
	int n = 0;
	for(boolean b : todo)
	    if(b) n++;
	return(n);
    }

    /* Tiles still to pave: loaded, not paved with the chosen stone, not given up on. */
    private boolean[] todo(BotContext ctx, haven.Area tiles) {
	if(tiles == null)
	    return(new boolean[0]);
	boolean[] ret = new boolean[tiles.sz().x * tiles.sz().y];
	for(Coord c : tiles) {
	    String t = ctx.tilename(c);
	    ret[idx(tiles, c)] = (t != null) && !skip.contains(c) && !plow.contains(c) && !Paving.paved(t, kind);
	}
	return(ret);
    }

    /* A section of up to 31x31 holding a tile whose map isn't loaded yet (not given up on), or null. */
    private haven.Area unloaded(BotContext ctx, haven.Area tiles) {
	for(Coord c : tiles) {
	    if(!skip.contains(c) && (ctx.tilename(c) == null)) {
		Coord ul = c.sub(c.sub(tiles.ul).x % Sections.SIZE, c.sub(tiles.ul).y % Sections.SIZE);
		Coord br = Coord.of(Math.min(ul.x + Sections.SIZE, tiles.br.x), Math.min(ul.y + Sections.SIZE, tiles.br.y));
		return(haven.Area.corn(ul, br));
	    }
	}
	return(null);
    }

    /*
     * Lays stone over r and watches until the character stops. Stone laid, or -1 when the game said
     * too tired (a drink is had before the next try). Stops the game once every tile to do in r is laid,
     * so it never starts over on tiles just paved. What the laid tiles turned into is learned.
     */
    private int lay(BotContext ctx, haven.Area r, boolean[] todo, haven.Area tiles) {
	int want = 0;
	Map<Coord, String> before = new HashMap<>();
	for(Coord c : r) {
	    before.put(c, ctx.tilename(c));
	    if(todo[idx(tiles, c)])
		want++;
	}
	int c0 = StoneBot.carried(ctx, kind);
	double s0 = ctx.stamina();
	long start = System.currentTimeMillis(), quiet = 0;
	String tired = GameFacts.s("msg.tired");
	boolean wastired = false;
	ctx.note("Paving %s: %dx%d tiles at %s", area.name, r.sz().x, r.sz().y, r.ul);
	Paving.lay(ctx, r);
	try(Timing.Span t = Timing.begin("paving"); AutoCloseable nodrink = Needs.hold()) {
	    while(true) {
		/* Drinks are held off: the rectangle was sized to the stamina left. */
		ctx.check();
		int n = c0 - StoneBot.carried(ctx, kind);
		if(n >= want)
		    break;
		String m = ctx.gui.lastmsgtext;
		if((ctx.gui.lastmsgat > start) && (m != null) && m.contains(tired)) {
		    wastired = true;
		    break;
		}
		long now = System.currentTimeMillis();
		if(ctx.busy())
		    quiet = 0;
		else if(quiet == 0)
		    quiet = now;
		else if(now - quiet >= 3000)
		    break;
		ctx.sleep(200);
	    }
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
	/* The paving cursor stays after the rectangle: a right-click drops it, or the next walk's clicks start a new rectangle. */
	Coord2d me = ctx.mypos();
	if(me != null)
	    ctx.rclickmap(me);
	ctx.sleep(600);
	int n = Math.max(0, c0 - StoneBot.carried(ctx, kind));
	double s1 = ctx.stamina();
	if((n >= 3) && (s0 >= 0) && (s1 >= 0) && (s0 > s1)) {
	    cost = Math.max(0.002, (s0 - s1) / n);
	    ctx.log("Paving: %.1f%% stamina a tile", cost * 100);
	}
	laid += n;
	learn(ctx, before);
	samestone(ctx, r, todo, tiles, before, n);
	if(wastired) {
	    Needs.drink(ctx);
	    if(n == 0)
		return(-1);
	}
	return(n);
    }

    /*
     * Hand-plows a rectangle of the tiles that wouldn't pave, sized to the stamina left like paving. Tiles
     * that changed go back to paving; tiles that didn't (under objects, water) are left alone for the run.
     */
    private void plowpass(BotContext ctx, haven.Area tiles) {
	boolean[] cand = new boolean[tiles.sz().x * tiles.sz().y];
	for(Coord c : plow) {
	    if(tiles.contains(c))
		cand[idx(tiles, c)] = true;
	}
	/* Tiles of the plow set outside the area as it lies now: nothing to do with them. */
	plow.removeIf(c -> !tiles.contains(c));
	double st = ctx.stamina();
	if((st >= 0) && (st < Needs.drinkto / 100.0) && (st < 0.9))
	    Needs.drink(ctx);
	st = ctx.stamina();
	int most = (st < 0) ? 25 : (int)Math.floor((st - GameFacts.i("num.pave.floor") / 100.0) / plowcost);
	haven.Area r = Paving.nextrect(cand, tiles, Sections.SIZE, Math.max(1, most));
	if(r == null) {
	    plow.clear();
	    return;
	}
	Map<Coord, String> before = new HashMap<>();
	for(Coord c : r) {
	    if(cand[idx(tiles, c)])
		before.put(c, ctx.tilename(c));
	}
	double s0 = ctx.stamina();
	ctx.note("Plowing %s: %dx%d tiles at %s that wouldn't pave", area.name, r.sz().x, r.sz().y, r.ul);
	boolean ok = ctx.menuact(GameFacts.s("act.handplow")) && ctx.selectarea(r);
	if(ok) {
	    try(Timing.Span t = Timing.begin("plowing"); AutoCloseable nodrink = Needs.hold()) {
		ctx.sleep(1500);
		ctx.waitquiet(3000, 10 * 60 * 1000);
	    } catch(RuntimeException e) {
		throw(e);
	    } catch(Exception e) {
		throw(new RuntimeException(e));
	    }
	} else {
	    ctx.log("Paving: couldn't start Hand plow; tiles that won't pave are left alone");
	    noplow = true;
	}
	/* The plow cursor stays after the rectangle, like the paving one. */
	Coord2d me = ctx.mypos();
	if(me != null)
	    ctx.rclickmap(me);
	ctx.sleep(600);
	int n = 0;
	for(Map.Entry<Coord, String> e : before.entrySet()) {
	    String now = ctx.tilename(e.getKey());
	    plow.remove(e.getKey());
	    if(ok && (now != null) && !now.equals(e.getValue()))
		n++;
	    else
		skip.add(e.getKey());
	}
	plowed += n;
	if(noplow) {
	    skip.addAll(plow);
	    plow.clear();
	}
	double s1 = ctx.stamina();
	if((n >= 3) && (s0 >= 0) && (s1 >= 0) && (s0 > s1)) {
	    plowcost = Math.max(0.002, (s0 - s1) / n);
	    ctx.log("Paving: plowing %.1f%% stamina a tile", plowcost * 100);
	}
    }

    /*
     * Stone was used but no tile to do changed: they already were this stone, so what was learned for it is
     * wrong. The tile they show is learned instead (when it's not named after another stone), and they're left.
     */
    private void samestone(BotContext ctx, haven.Area r, boolean[] todo, haven.Area tiles, Map<Coord, String> before, int used) {
	if(used < 3)
	    return;
	Map<String, Integer> same = new HashMap<>();
	List<Coord> left = new ArrayList<>();
	for(Coord c : r) {
	    if(!todo[idx(tiles, c)])
		continue;
	    String now = ctx.tilename(c);
	    if((now == null) || !now.equals(before.get(c)))
		return;
	    same.merge(now, 1, Integer::sum);
	    left.add(c);
	}
	if(left.isEmpty())
	    return;
	String t = null;
	for(Map.Entry<String, Integer> e : same.entrySet())
	    if((t == null) || (e.getValue() > same.get(t))) t = e.getKey();
	if(Paving.othertile(t, kind) || !t.startsWith(GameFacts.s("dir.paving"))) {
	    ctx.log("Paving: %d %s laid changed none of %d tiles (%s); leaving them", used, kind, left.size(), t);
	} else {
	    Paving.learn(kind, t);
	    ctx.log("Paving: %d %s laid changed nothing, so these tiles already were %s; %s paves to %s", used, kind, kind, kind, t);
	}
	skip.addAll(left);
    }

    /* The tile most of the laid tiles turned into is what this stone paves to. */
    private void learn(BotContext ctx, Map<Coord, String> before) {
	Map<String, Integer> to = new HashMap<>();
	for(Map.Entry<Coord, String> e : before.entrySet()) {
	    String now = ctx.tilename(e.getKey());
	    if((now != null) && !now.equals(e.getValue()))
		to.merge(now, 1, Integer::sum);
	}
	String best = null;
	int all = 0;
	for(Map.Entry<String, Integer> e : to.entrySet()) {
	    all += e.getValue();
	    if((best == null) || (e.getValue() > to.get(best)))
		best = e.getKey();
	}
	/* Only a clear majority, and never a tile named after another stone (mixed stone in a pile). */
	if((best == null) || (to.get(best) * 2 <= all) || Paving.othertile(best, kind))
	    return;
	if(!best.equals(Paving.learned(kind))) {
	    Paving.learn(kind, best);
	    ctx.log("Paving: %s paves to %s", kind, best);
	}
    }

    /* A trusted pile can still hold other stone; the game would lay it too, so it goes where stone goes, or on the ground. */
    private void putothers(BotContext ctx) {
	try {
	    putothers0(ctx);
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
    }

    private void putothers0(BotContext ctx) throws Exception {
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(StoneBot.isstone(nm, "") && !StoneBot.isstone(nm, kind))
		names.add(nm);
	}
	if(names.isEmpty())
	    return;
	ctx.log("Paving: other stone came with the %s (%s), putting it away", kind, String.join(", ", names));
	try {
	    for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
		ctx.mgr().runstep(st);
	} catch(InterruptedException | BotContext.Stopped | Danger.Cancelled e) {
	    throw(e);
	} catch(Exception e) {
	    ctx.check();
	    ctx.log("Paving: couldn't store it (%s)", e.getMessage());
	}
	int dropped = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(StoneBot.isstone(nm, "") && !StoneBot.isstone(nm, kind)) {
		ctx.drop(w);
		dropped++;
	    }
	}
	if(dropped > 0) {
	    ctx.log("Paving: dropped %d other stone on the ground", dropped);
	    ctx.sleep(300);
	}
    }

    /* Stone of the kind from the Storage areas whose Take list has it, up to what is left to pave. False when none came. */
    private boolean fetch(BotContext ctx, int left) {
	String sn = "gfx/invobjs/" + kind;
	for(Areas.Area a : ctx.areas.all()) {
	    /* Only areas naming this stone under Take, never Any stone; their piles are trusted to hold it (owner). */
	    if(!a.takesexact(sn))
		continue;
	    int c0 = StoneBot.carried(ctx, kind);
	    haven.Area t = ctx.arrive(a);
	    java.util.function.IntSupplier need = () -> left - StoneBot.carried(ctx, kind);
	    Taking.fromcontainers(ctx, t, w -> StoneBot.isstone(BotContext.itemname(w), kind), need, false);
	    Taking.frompiles(ctx, t, nm -> StoneBot.isstone(nm, kind), need, sn);
	    Taking.settle(ctx, nm -> StoneBot.isstone(nm, kind));
	    fetched += Math.max(0, StoneBot.carried(ctx, kind) - c0);
	    putothers(ctx);
	    if(StoneBot.carried(ctx, kind) > 0) {
		ctx.arrive(area);
		return(true);
	    }
	}
	return(false);
    }
}
