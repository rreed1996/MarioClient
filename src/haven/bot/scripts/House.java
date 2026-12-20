package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * A house the character works in: going in through its door from outside, out
 * again, and between its floors and its cellar. Every move through a door or stairs is a right-click
 * on it, and the cue that it worked is the character landing somewhere else (a jump in its position,
 * or another map segment), then the new floor's own door or stairs coming into view.
 *
 * Floors are counted from the ground floor, 0: upper floors 1, 2..., the cellar -1.
 * Where the character lands on each floor is remembered (arrivals): those tiles must stay free.
 */
public class House {
    public final String kind;
    /* Fact house.KIND: stand x,y outside (from the house's middle, turned with it), door part, cellar x,y,facing inside. */
    public final double[] fact;
    /* Where the character stands outside the door, once known. */
    public Locator.Loc outside = null;
    public boolean in = false;
    public int floor = 0;
    public final Map<Integer, List<Locator.Loc>> arrivals = new HashMap<>();

    private House(String kind, double[] fact) {
	this.kind = kind; this.fact = fact;
    }

    /*
     * A house's floors lie on one map, a hundred tiles apart (the stairs up at
     * y 11588, the floor above at y 10488), so another floor's stairs can be in view: only what is
     * this near the character is on its own floor.
     */
    static final double FLOOR = 45 * MCache.tilesz.x;

    static boolean near(BotContext ctx, Gob g) {
	Coord2d me = ctx.mypos();
	return((me != null) && (g.rc.dist(me) < FLOOR));
    }

    /* A house's door seen from inside (gfx/terobjs/arch/KIND-door), nearest first, or null when outside or off the ground floor. */
    static Gob insidedoor(BotContext ctx) {
	String dir = GameFacts.s("dir.arch"), end = GameFacts.s("name.housedoor"), cellar = GameFacts.s("obj.cellardoor");
	return(ctx.nearest(ctx.gobs(g -> {
		    String r = BotContext.resname(g);
		    return((r != null) && r.startsWith(dir) && r.endsWith(end) && !r.equals(cellar) && near(ctx, g));
		})));
    }

    /* What is known of a kind of house (fact house.KIND), or null. */
    static double[] housefact(String kind) {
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

    /* The nearest object in view whose name has part in it, among the buildings' own (dir.arch), or null. */
    static Gob arch(BotContext ctx, String part) {
	String dir = GameFacts.s("dir.arch");
	return(ctx.nearest(ctx.gobs(g -> {
		    String r = BotContext.resname(g);
		    return((r != null) && r.startsWith(dir) && r.substring(dir.length()).contains(part) && near(ctx, g));
		})));
    }

    static Gob upstairs(BotContext ctx) {return(arch(ctx, GameFacts.s("name.upstairs")));}
    static Gob downstairs(BotContext ctx) {return(arch(ctx, GameFacts.s("name.downstairs")));}
    static Gob cellarstairs(BotContext ctx) {return(arch(ctx, GameFacts.s("name.cellarstairs")));}
    static Gob cellardoor(BotContext ctx) {
	String r = GameFacts.s("obj.cellardoor");
	return(ctx.nearest(ctx.gobs(g -> r.equals(BotContext.resname(g)) && near(ctx, g))));
    }

    /* The object the character carries (a boulder just dug), or null. */
    static Gob carried(BotContext ctx) {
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
     * The house the player points at: asks for a Shift+left-click on it (what: what will be done to it)
     * and waits two minutes for it.
     */
    static House pick(BotContext ctx, String job, String what) {
	String dir = GameFacts.s("dir.arch");
	ctx.note("%s: Shift+left-click the house %s", job, what);
	Notify.info("%s: Shift+left-click the house %s (waiting 2 minutes).", job, what);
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
	House h = new House(kind, hf);
	h.outside = ctx.lc.loc(house.rc.add(Coord2d.of(hf[0], hf[1]).rot(house.a)));
	return(h);
    }

    /* The house the character is in, on its ground floor (its door in view); null when there is none. */
    static House here(BotContext ctx) {
	Gob hd = insidedoor(ctx);
	if(hd == null)
	    return(null);
	String res = BotContext.resname(hd), dir = GameFacts.s("dir.arch"), end = GameFacts.s("name.housedoor");
	String kind = res.substring(dir.length(), res.length() - end.length());
	House h = new House(kind, housefact(kind));
	h.in = true;
	h.floor = 0;
	return(h);
    }

    /* The house itself seen from outside, nearest to c, or null. */
    private Gob shell(BotContext ctx, Coord2d c) {
	String res = GameFacts.s("dir.arch") + kind;
	Gob best = null;
	for(Gob g : ctx.gobs(g -> res.equals(BotContext.resname(g)))) {
	    if((best == null) || (g.rc.dist(c) < best.rc.dist(c)))
		best = g;
	}
	return(best);
    }

    private void landed(BotContext ctx) {
	try {
	    arrivals.computeIfAbsent(floor, k -> new ArrayList<>()).add(ctx.lc.here());
	} catch(Loading l) {
	}
    }

    /*
     * One move through a door or stairs: click (the right-click, given so the caller can aim at a part
     * of the house), then the jump. other: something else the click may give instead (a boulder from
     * an undug cellar); true once the character has landed and the map there is loaded.
     */
    private static boolean hop(BotContext ctx, Runnable click, java.util.function.BooleanSupplier other) {
	try(Timing.Span t = Timing.begin("travelling")) {
	    for(int tries = 0; tries < 3; tries++) {
		ctx.check();
		Coord2d before = ctx.mypos();
		long segbefore = ctx.lc.cursegment();
		click.run();
		java.util.function.BooleanSupplier jumped = () -> {
		    Coord2d now = ctx.mypos();
		    long sg = ctx.lc.cursegment();
		    return((now != null) && (before != null) && ((now.dist(before) > Recorder.JUMP) || ((sg >= 0) && (segbefore >= 0) && (sg != segbefore))));
		};
		ctx.waitfor(() -> jumped.getAsBoolean() || ((other != null) && other.getAsBoolean()), 25000);
		if(jumped.getAsBoolean()) {
		    ctx.waitfor(() -> {Coord2d now = ctx.mypos(); return((now != null) && ctx.lc.loaded(now));}, 15000);
		    return(true);
		}
		if((other != null) && other.getAsBoolean())
		    return(false);
	    }
	    return(false);
	}
    }

    /* Set when the character left for storage: the way back is over the routes, however near the house is. */
    private boolean away = false;

    /*
     * To where the character stands outside the door; null when that place can't be found. Back from
     * storage, and from far off, over the routes; a house nearby (the next one of an area) is walked
     * to straight, and over the routes when no straight path is found.
     */
    private Coord2d approach(BotContext ctx) {
	Coord2d st = ctx.lc.resolve(outside), me = ctx.mypos();
	boolean routes = away || (st == null) || (me == null) || (me.dist(st) > 60 * MCache.tilesz.x);
	away = false;
	if(routes) {
	    ctx.nav.go(outside, 2 * MCache.tilesz.x);
	    st = ctx.lc.resolve(outside);
	}
	if(st == null)
	    return(null);
	if(!ctx.walk(st, 1.5 * MCache.tilesz.x) && !routes) {
	    ctx.nav.go(outside, 2 * MCache.tilesz.x);
	    st = ctx.lc.resolve(outside);
	    if(st == null)
		return(null);
	    ctx.walk(st, 1.5 * MCache.tilesz.x);
	}
	return(st);
    }

    /* Goes in through the house's door from outside (travelling back to it first when away). */
    void enter(BotContext ctx) {
	if(in)
	    return;
	if((outside == null) || (fact == null))
	    throw(new IllegalStateException("The bot doesn't know the door of a " + kind + " yet"));
	Coord2d st = approach(ctx);
	if(st == null)
	    throw(new IllegalStateException("Couldn't get back to the " + kind));
	Coord2d at = st;
	ctx.waitfor(() -> shell(ctx, at) != null, 5000);
	Gob house = shell(ctx, st);
	if(house == null)
	    throw(new IllegalStateException("The " + kind + " isn't in view from where its door should be"));
	Gob hs = house;
	if(!hop(ctx, () -> ctx.clickgobpart(hs, 3, hs.rc, 0, 0, (int)fact[2]), null))
	    throw(new IllegalStateException("Couldn't get in through the door of the " + kind));
	/* The inside map and its objects arrive: the house's door seen from inside. */
	if(!ctx.waitfor(() -> insidedoor(ctx) != null, 15000))
	    throw(new IllegalStateException("Went through the door of the " + kind + " but this doesn't look like the inside of a house"));
	in = true;
	floor = 0;
	landed(ctx);
    }

    /*
     * A house without waypoints gets them (link) before it is worked in: none when a waypoint with a
     * door, stairs or ladder link already lies by where the character stands outside its door. The
     * character must be outside; it ends outside. Returns what was made, or null.
     */
    String ensurelinks(BotContext ctx) {
	if(in || (outside == null) || (fact == null))
	    return(null);
	double by = 3 * MCache.tilesz.x;
	for(NavGraph.Node n : ctx.graph.nodes()) {
	    try {
		if((ctx.lc.dist(n.loc, outside) < by) && ctx.graph.portal(n))
		    return(null);
	    } catch(Loading l) {
	    }
	}
	Coord2d st = approach(ctx);
	if(st == null)
	    return(null);
	Coord2d at = st;
	ctx.waitfor(() -> shell(ctx, at) != null, 5000);
	Gob house = shell(ctx, st);
	if(house == null)
	    return(null);
	return(link(ctx, house));
    }

    /* Leaves the house from whatever floor: down or up to the ground floor, then out of the door. */
    void exit(BotContext ctx) {
	if(!in)
	    return;
	go(ctx, 0);
	if((insidedoor(ctx) == null) && (cellarstairs(ctx) != null)) {
	    /* In the cellar after all: up its stairs first. */
	    floor = -1;
	    go(ctx, 0);
	}
	Gob d = insidedoor(ctx);
	if(d == null)
	    throw(new IllegalStateException("The door of the " + kind + " isn't in view from inside"));
	/* First to the spot the door lets the character in at, by the bot's own path (else up beside the door): from
	 * further off the game walks to the door in a straight line and stops at whatever stands in the way. Doors,
	 * stairs and the cellar door are all walked up to the same way before they are used. */
	Coord2d by = null;
	for(Locator.Loc l : arrivals.getOrDefault(0, Collections.emptyList())) {
	    Coord2d c = ctx.lc.resolve(l);
	    if((c != null) && (c.dist(d.rc) < 1.5 * MCache.tilesz.x) && ((by == null) || (c.dist(d.rc) < by.dist(d.rc))))
		by = c;
	}
	if((by == null) || !ctx.walk(by, 0.3 * MCache.tilesz.x))
	    ctx.reach(d);
	if(!hop(ctx, () -> ctx.rclick(d), null))
	    throw(new IllegalStateException("Couldn't get out through the door of the " + kind));
	in = false;
	Coord2d me = ctx.mypos();
	ctx.waitfor(() -> shell(ctx, me) != null, 10000);
	if(outside == null) {
	    /* Started inside: the house is the one of its kind nearest to where the character came out. */
	    Gob house = shell(ctx, me);
	    if((house != null) && (fact != null))
		outside = ctx.lc.loc(house.rc.add(Coord2d.of(fact[0], fact[1]).rot(house.a)));
	    else
		outside = ctx.lc.loc(me);
	}
    }

    /* Thrown by go when the cellar door gives a boulder: the cellar isn't dug out. */
    static class Undug extends IllegalStateException {
	Undug() {super("The cellar isn't dug out yet: run Dig a cellar on this house first");}
    }

    /* Is there a floor above this one? */
    boolean hasup(BotContext ctx) {
	return(upstairs(ctx) != null);
    }

    /* Goes to floor f of the house (0 the ground floor, -1 the cellar). */
    void go(BotContext ctx, int f) {
	if(!in)
	    enter(ctx);
	int guard = 0;
	while(floor != f) {
	    ctx.check();
	    if(guard++ > 12)
		throw(new IllegalStateException("Lost between the floors of the " + kind));
	    if(floor == -1) {
		Gob st = cellarstairs(ctx);
		if(st == null)
		    throw(new IllegalStateException("The cellar's stairs aren't in view"));
		ctx.reach(st);
		if(!hop(ctx, () -> ctx.rclick(st), null) || !ctx.waitfor(() -> insidedoor(ctx) != null, 15000))
		    throw(new IllegalStateException("Couldn't get up out of the cellar"));
		floor = 0;
	    } else if(f > floor) {
		Gob st = upstairs(ctx);
		if(st == null)
		    throw(new IllegalStateException("No stairs up from floor " + (floor + 1) + " of the " + kind));
		ctx.reach(st);
		if(!hop(ctx, () -> ctx.rclick(st), null) || !ctx.waitfor(() -> downstairs(ctx) != null, 15000))
		    throw(new IllegalStateException("Couldn't get up the stairs"));
		floor++;
	    } else if(floor > 0) {
		Gob st = downstairs(ctx);
		if(st == null)
		    throw(new IllegalStateException("No stairs down from floor " + (floor + 1) + " of the " + kind));
		int to = floor - 1;
		ctx.reach(st);
		if(!hop(ctx, () -> ctx.rclick(st), null) || !ctx.waitfor(() -> (to == 0) ? (insidedoor(ctx) != null) : (downstairs(ctx) != null), 15000))
		    throw(new IllegalStateException("Couldn't get down the stairs"));
		floor = to;
	    } else {
		Gob cd = cellardoor(ctx);
		if(cd == null)
		    throw(new IllegalStateException("This " + kind + " has no cellar door"));
		ctx.reach(cd);
		/* A boulder only counts when it is new: something carried before the click (a log) says nothing. */
		Gob had = carried(ctx);
		long hid = (had == null) ? -1 : had.id;
		java.util.function.BooleanSupplier dug = () -> {Gob c = carried(ctx); return((c != null) && (c.id != hid));};
		if(!hop(ctx, () -> ctx.rclick(cd), dug)) {
		    if(dug.getAsBoolean())
			throw(new Undug());
		    throw(new IllegalStateException("Couldn't get down into the cellar"));
		}
		if(!ctx.waitfor(() -> cellarstairs(ctx) != null, 15000))
		    throw(new IllegalStateException("Went down the cellar door but the cellar's stairs aren't in view"));
		floor = -1;
	    }
	    landed(ctx);
	}
    }

    /* For building a sign inside: out to fetch materials, and back to floor f and the sign at spot at. */
    BuildBot.Trip trip(int f, Locator.Loc at) {
	House h = this;
	return(new BuildBot.Trip() {
		public void out(BotContext ctx) {
		    h.exit(ctx);
		    h.away = true;
		}

		public Gob back(BotContext ctx) {
		    h.enter(ctx);
		    h.go(ctx, f);
		    Coord2d c = ctx.lc.resolve(at);
		    if(c == null)
			return(null);
		    String sign = GameFacts.s("obj.consobj");
		    ctx.waitfor(() -> !ctx.gobs(g -> sign.equals(BotContext.resname(g)) && (g.rc.dist(c) < MCache.tilesz.x / 2)).isEmpty(), 5000);
		    return(ctx.nearest(ctx.gobs(g -> sign.equals(BotContext.resname(g)) && (g.rc.dist(c) < MCache.tilesz.x / 2))));
		}
	    });
    }

    /*
     * Waypoints for a house just built: one outside by its door, joined to the
     * closest waypoint there is and put in that waypoint's network; one where the character lands
     * inside; one on every floor above. The door and each flight of stairs become steps both ways, as
     * if recorded by walking through them. The character ends outside again.
     * Returns what was made, for the log.
     */
    static String link(BotContext ctx, Gob shell) {
	String res = BotContext.resname(shell), dir = GameFacts.s("dir.arch");
	if((res == null) || !res.startsWith(dir))
	    return(null);
	String kind = res.substring(dir.length());
	double[] hf = housefact(kind);
	if(hf == null)
	    return(null);
	House h = new House(kind, hf);
	Coord2d stand = shell.rc.add(Coord2d.of(hf[0], hf[1]).rot(shell.a));
	h.outside = ctx.lc.loc(stand);
	Locator.Loc shellat = ctx.lc.loc(shell.rc);
	ctx.walk(stand, 1.0 * MCache.tilesz.x);
	NavGraph g = ctx.graph;
	Locator.Loc oloc = ctx.lc.here();
	NavGraph.Node near = null;
	double bd = Double.POSITIVE_INFINITY;
	for(NavGraph.Node n : g.nodes()) {
	    double d = ctx.lc.dist(n.loc, oloc);
	    if(d < bd) {bd = d; near = n;}
	}
	String saved = g.cur;
	int made = 0, floors = 1;
	try {
	    if(near != null)
		g.cur = near.net();
	    NavGraph.Node out = g.nearoradd(ctx.lc, oloc, 2 * MCache.tilesz.x);
	    if((near != null) && (near.id != out.id))
		g.walk(out, near);
	    g.save();
	    h.enter(ctx);
	    NavGraph.Node in = g.add(ctx.lc, ctx.lc.here());
	    NavGraph.Edge e = g.portal(out, in, res, shellat, null);
	    e.mesh = (int)hf[2];
	    e.clickoff = Coord2d.of(hf[0], hf[1]);
	    Gob door = insidedoor(ctx);
	    if(door != null)
		g.portal(in, out, BotContext.resname(door), ctx.lc.loc(door.rc), null);
	    made = 2;
	    g.save();
	    NavGraph.Node prev = in;
	    while(h.hasup(ctx) && (floors < 9)) {
		Gob up = upstairs(ctx);
		String upres = BotContext.resname(up);
		Locator.Loc uploc = ctx.lc.loc(up.rc);
		h.go(ctx, h.floor + 1);
		NavGraph.Node n = g.add(ctx.lc, ctx.lc.here());
		g.portal(prev, n, upres, uploc, null);
		Gob dn = downstairs(ctx);
		if(dn != null)
		    g.portal(n, prev, BotContext.resname(dn), ctx.lc.loc(dn.rc), null);
		prev = n;
		floors++;
		made++;
		g.save();
	    }
	    h.exit(ctx);
	} finally {
	    g.cur = saved;
	    g.save();
	}
	return(String.format("%d waypoint(s) for the %s: outside its door%s, inside, %d floor(s) joined", made, kind,
			     (near != null) ? (", joined to the closest waypoint in " + near.net() + " (" + Math.round(bd / MCache.tilesz.x) + " tiles away)") : " (no other waypoint to join it to)", floors));
    }

    /*
     * A cellar just dug, the character standing in it: when the ground floor has a waypoint (near the
     * cellar door, doorat), the cellar gets one too and the cellar door and the cellar's stairs become
     * the steps between them. Nothing when the house has no waypoints, or its cellar is joined already.
     */
    static String linkcellar(BotContext ctx, Locator.Loc doorat) {
	NavGraph g = ctx.graph;
	/* Just landed: the cellar's map arrives a moment after the character does. */
	ctx.waitfor(() -> {
		try {
		    Gob s = cellarstairs(ctx);
		    ctx.lc.here();
		    if(s == null)
			return(false);
		    ctx.lc.loc(s.rc);
		    return(true);
		} catch(Loading l) {
		    return(false);
		}
	    }, 15000);
	NavGraph.Node up = null;
	double bd = 15 * MCache.tilesz.x;
	for(NavGraph.Node n : g.nodes()) {
	    double d = ctx.lc.dist(n.loc, doorat);
	    if(d < bd) {bd = d; up = n;}
	}
	Gob st = cellarstairs(ctx);
	if((up == null) || (st == null))
	    return(null);
	/* Joined before: nothing more to make. */
	String cd = GameFacts.s("obj.cellardoor");
	for(NavGraph.Edge e : g.edges()) {
	    if(e.portal && (e.a == up.id) && cd.equals(e.gobres))
		return(null);
	}
	String saved = g.cur;
	try {
	    g.cur = up.net();
	    NavGraph.Node c = g.add(ctx.lc, ctx.lc.here());
	    g.portal(up, c, GameFacts.s("obj.cellardoor"), doorat, null);
	    g.portal(c, up, BotContext.resname(st), ctx.lc.loc(st.rc), null);
	} finally {
	    g.cur = saved;
	    g.save();
	}
	return("the cellar has a waypoint now, joined to the house's ground floor");
    }

    /*
     * Every house standing in an area, nearest first: the buildings there whose kind has a known door
     * (fact house.KIND). A big area is walked over once, so houses out of view are found too.
     */
    static List<House> inarea(BotContext ctx, Areas.Area a) {
	haven.Area tiles = ctx.arrive(a);
	String dir = GameFacts.s("dir.arch");
	double step = 30 * MCache.tilesz.x;
	Coord2d ul = Coord2d.of(tiles.ul.x, tiles.ul.y).mul(MCache.tilesz.x), br = Coord2d.of(tiles.br.x, tiles.br.y).mul(MCache.tilesz.x);
	List<Coord2d> points = new ArrayList<>();
	for(double y = ul.y + (step / 2); y < br.y + (step / 2); y += step) {
	    for(double x = ul.x + (step / 2); x < br.x + (step / 2); x += step)
		points.add(Coord2d.of(Math.min(x, Math.max(ul.x, br.x - MCache.tilesz.x)), Math.min(y, Math.max(ul.y, br.y - MCache.tilesz.x))));
	}
	List<House> ret = new ArrayList<>();
	List<Coord2d> found = new ArrayList<>();
	Runnable look = () -> {
	    for(Gob g : ctx.gobs(x -> {String r = BotContext.resname(x); return((r != null) && r.startsWith(dir));})) {
		if((g.rc.x < ul.x) || (g.rc.x > br.x) || (g.rc.y < ul.y) || (g.rc.y > br.y))
		    continue;
		String kind = BotContext.resname(g).substring(dir.length());
		double[] hf = housefact(kind);
		if(hf == null)
		    continue;
		boolean dup = false;
		for(Coord2d f : found)
		    dup |= (f.dist(g.rc) < MCache.tilesz.x);
		if(dup)
		    continue;
		found.add(g.rc);
		House h = new House(kind, hf);
		h.outside = ctx.lc.loc(g.rc.add(Coord2d.of(hf[0], hf[1]).rot(g.a)));
		ret.add(h);
	    }
	};
	look.run();
	Coord2d me = ctx.mypos();
	while(!points.isEmpty()) {
	    ctx.check();
	    Coord2d now = ctx.mypos(), base = (now != null) ? now : me;
	    Coord2d pt = Collections.min(points, Comparator.comparingDouble((Coord2d x) -> x.dist(base)));
	    points.remove(pt);
	    if(pt.dist(base) > 20 * MCache.tilesz.x) {
		ctx.walk(pt, 8 * MCache.tilesz.x);
		ctx.waitfor(() -> ctx.lc.loaded(pt), 3000);
	    }
	    look.run();
	}
	return(ret);
    }
}
