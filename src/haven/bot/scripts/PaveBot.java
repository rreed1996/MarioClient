package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * pave stone=KIND area=NAME
 * Lays stone paving of one kind over a Paving area: every tile not already paved with that stone, unpaved
 * ground first, then paving of other stone. Stone comes from Storage areas whose Take list has it.
 * Tiles the game won't pave (forest, under objects) are left alone without a word.
 */
public class PaveBot extends Bot {
    /* Selections in a row that laid nothing before the run gives up. */
    static final int STUCK = 3;

    private String kind;
    private Areas.Area area;
    private final Set<Coord> skip = new HashSet<>();
    private int laid = 0, fetched = 0;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	kind = StoneBot.stonename(arg(args, "stone", ""));
	if(kind.isEmpty())
	    throw(new IllegalArgumentException("stone= must name one kind of stone (granite, basalt...)"));
	String an = rest(args, "area");
	Areas.Area z = an.isEmpty() ? ctx.role(Paving.ROLE, null) : ctx.areas.byname(an);
	if((z == null) || !z.has(Paving.ROLE, null))
	    throw(new IllegalStateException("No Paving area named " + an));
	area = z;
	ctx.log("Paving %s with %s", z.name, kind);
	/* Only the chosen stone is carried, so the game can't lay another kind. */
	if(StoneBot.carried(ctx, "") > StoneBot.carried(ctx, kind))
	    StoneBot.store(ctx, "");
	String why = null;
	int left = 0, stuck = 0;
	try {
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
		    if(u == null)
			break;
		    Sections.enter(ctx, area, u);
		    if(unloaded(ctx, u) != null) {
			for(Coord c : u)
			    skip.add(c);
		    }
		    continue;
		}
		if(StoneBot.carried(ctx, kind) == 0) {
		    if(!fetch(ctx, left)) {
			why = "out of " + kind;
			break;
		    }
		    continue;
		}
		int n = lay(ctx, r, todo, tiles);
		if(n > 0) {
		    stuck = 0;
		} else if(n == 0) {
		    /* Nothing laid with stone carried: the game won't pave these. */
		    for(Coord c : r) {
			if(todo[idx(tiles, c)])
			    skip.add(c);
		    }
		} else if(++stuck >= STUCK) {
		    why = "too tired to go on, and drinking didn't help";
		    break;
		}
	    }
	    haven.Area ft = area.tiles(ctx.lc);
	    if(ft != null)
		left = count(todo(ctx, ft));
	    if(StoneBot.carried(ctx, kind) > 0) {
		try {
		    StoneBot.store(ctx, kind);
		} catch(IllegalStateException e) {
		    ctx.note("The stone left over couldn't be stored: %s", e.getMessage());
		}
	    }
	} finally {
	    String s = String.format("Paving %s with %s: %d tiles laid, %d stone fetched, %s", z.name, kind, laid, fetched,
				     (left == 0) ? "all done" : (left + " tiles left" + ((why == null) ? "" : (" (" + why + ")"))));
	    ctx.log("%s", s);
	    Notify.info("%s", s);
	}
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
	    ret[idx(tiles, c)] = (t != null) && !skip.contains(c) && !Paving.paved(t, kind);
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
	long start = System.currentTimeMillis(), quiet = 0;
	String tired = GameFacts.s("msg.tired");
	boolean wastired = false;
	ctx.note("Paving %s: %dx%d tiles at %s", area.name, r.sz().x, r.sz().y, r.ul);
	Paving.lay(ctx, r);
	try(Timing.Span t = Timing.begin("paving")) {
	    while(true) {
		/* A drink here stops the paving first: drinking while paving doesn't take (owner). */
		ctx.check();
		int n = c0 - StoneBot.carried(ctx, kind);
		if(n >= want) {
		    ctx.stopaction();
		    break;
		}
		String m = ctx.gui.lastmsgtext;
		if((ctx.gui.lastmsgat > start) && (m != null) && m.contains(tired)) {
		    wastired = true;
		    ctx.stopaction();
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
	}
	ctx.sleep(600);
	int n = Math.max(0, c0 - StoneBot.carried(ctx, kind));
	laid += n;
	learn(ctx, before);
	if(wastired) {
	    Needs.drink(ctx);
	    if(n == 0)
		return(-1);
	}
	return(n);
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
	for(Map.Entry<String, Integer> e : to.entrySet()) {
	    if((best == null) || (e.getValue() > to.get(best)))
		best = e.getKey();
	}
	if((best != null) && !best.equals(Paving.learned(kind))) {
	    Paving.learn(kind, best);
	    ctx.log("Paving: %s paves to %s", kind, best);
	}
    }

    /* What each stone pile was found to hold (pile id to stone kind), for the client's session. */
    private static final Map<Long, String> pilekind = Collections.synchronizedMap(new HashMap<>());

    /*
     * Stone piles only say "Stone" (gfx/invobjs/stone), not the kind. A pile not known yet gives one stone
     * to see its kind; the wrong kind goes straight back. Piles known to hold the kind are taken from first,
     * piles known to hold another kind are passed by.
     */
    private void frompiles(BotContext ctx, haven.Area a, java.util.function.IntSupplier need) {
	Set<Long> done = new HashSet<>();
	while((need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(Stockpiles.PILES)).and(g -> !done.contains(g.id)).and(ctx::usable)
					.and(g -> {String k = pilekind.get(g.id); return((k == null) || k.equals(kind));}));
	    List<Gob> known = new ArrayList<>();
	    for(Gob g : cands) {
		if(kind.equals(pilekind.get(g.id)))
		    known.add(g);
	    }
	    Gob p = ctx.nearest(known.isEmpty() ? cands : known);
	    if(p == null)
		return;
	    done.add(p.id);
	    ISBox box = Reach.openpile(ctx, p, "Taking");
	    if(box == null)
		continue;
	    String res;
	    try {
		res = box.itemres().get().name;
	    } catch(Loading l) {
		ctx.closewindow(box);
		continue;
	    }
	    if(StoneBot.isstone(res, kind)) {
		pilekind.put(p.id, kind);
	    } else if(!(StoneBot.isstone(res, "") || res.equals(GameFacts.s("item.pilestone"))) || (box.count <= 0)) {
		ctx.closewindow(box);
		continue;
	    } else if(!kind.equals(pilekind.get(p.id))) {
		/* One stone to see the kind. */
		Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
		before.addAll(ctx.items(ctx.maininv()));
		synchronized(ctx.ui) {box.wdgmsg("xfer2", -1, 1);}
		ctx.waitfor(() -> ctx.items(ctx.maininv()).stream().anyMatch(w -> !before.contains(w) && (BotContext.itemname(w) != null)), 3000);
		ctx.sleep(300);
		WItem got = null;
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(!before.contains(w) && (BotContext.itemname(w) != null))
			got = w;
		}
		String gk = (got == null) ? null : Inv.shortname(BotContext.itemname(got)).toLowerCase();
		if(gk == null) {
		    /* Taken onto a carried stack: count it if it is the kind, else nothing is known. */
		    ctx.closewindow(box);
		    continue;
		}
		pilekind.put(p.id, gk);
		if(!gk.equals(kind)) {
		    ctx.log("Paving: the pile at %s holds %s", p.rc, gk);
		    ctx.transfer(got);
		    ctx.sleep(500);
		    ctx.closewindow(box);
		    ctx.sleep(300);
		    continue;
		}
		ctx.log("Paving: the pile at %s holds %s", p.rc, gk);
	    }
	    int got = 0, n = Math.min(box.count, need.getAsInt());
	    while((got < n) && (ctx.freeslots(ctx.maininv()) > 0) && (box.parent != null)) {
		ctx.check();
		int c0 = StoneBot.carried(ctx, kind), k = Math.min(20, n - got);
		for(int i = 0; i < k; i++) {
		    synchronized(ctx.ui) {box.wdgmsg("xfer2", -1, 1);}
		    ctx.sleep(30);
		}
		if(!ctx.waitfor(() -> StoneBot.carried(ctx, kind) > c0, 3000))
		    break;
		Taking.settle(ctx, nm -> StoneBot.isstone(nm, kind));
		got += StoneBot.carried(ctx, kind) - c0;
	    }
	    ctx.closewindow(box);
	    ctx.sleep(300);
	}
    }

    /* Stone of the kind from the Storage areas whose Take list has it, up to what is left to pave. False when none came. */
    private boolean fetch(BotContext ctx, int left) {
	String sn = "gfx/invobjs/" + kind;
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.takes(sn) && !a.takes(kind))
		continue;
	    int c0 = StoneBot.carried(ctx, kind);
	    haven.Area t = ctx.arrive(a);
	    java.util.function.IntSupplier need = () -> left - StoneBot.carried(ctx, kind);
	    Taking.fromcontainers(ctx, t, w -> StoneBot.isstone(BotContext.itemname(w), kind), need, false);
	    frompiles(ctx, t, need);
	    Taking.settle(ctx, nm -> StoneBot.isstone(nm, kind));
	    fetched += Math.max(0, StoneBot.carried(ctx, kind) - c0);
	    if(StoneBot.carried(ctx, kind) > 0) {
		ctx.arrive(area);
		return(true);
	    }
	}
	return(false);
    }
}
