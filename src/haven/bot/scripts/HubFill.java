package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * Fills the empty barrels of the Drinking hubs with milk, nearest hub first.
 * Each barrel is carried to the fullest Milk source cistern and filled there.
 * A barrel holding anything is never taken to a cistern, as it would pour in.
 */
public class HubFill {
    static final double BARREL_L = 100;
    /* Whose log lines these are: the liquid storage job borrows the carrying. */
    static String TAG = "HubFill";

    static class Src {
	final Areas.Area area;
	final long id;
	final Coord2d rc;
	double l;
	/* What the cistern's window calls its content ("Cowsmilk"). */
	String name = "";
	Src(Areas.Area area, Gob g, double l) {this.area = area; this.id = g.id; this.rc = g.rc; this.l = l;}
    }

    /* Returns how many barrels were filled. dry: the plan only. */
    public static int run(BotContext ctx, boolean dry) {
	try(Timing.Span t = Timing.begin("filling hub barrels")) {
	    return(run0(ctx, dry));
	}
    }

    private static int run0(BotContext ctx, boolean dry) {
	List<Areas.Area> hubs = Needs.hubs(ctx);
	if(hubs.isEmpty())
	    return(0);
	List<Src> srcs = null;
	int filled = 0, skipped = 0, joined = 0, nbar = 0;
	double milk = 0;
	for(Areas.Area hub : hubs) {
	    ctx.check();
	    if(!dry)
		joined += consolidate(ctx, hub);
	    Area tiles = ctx.arrive(hub);
	    List<Long> empty = new ArrayList<>();
	    for(Gob b : Barrels.inarea(ctx, tiles)) {
		if(!Barrels.filled(b))
		    empty.add(b.id);
	    }
	    ctx.log(TAG + ": %s has %d empty barrel(s)", hub.name, empty.size());
	    if(!empty.isEmpty() && (srcs == null)) {
		srcs = sources(ctx);
		if(srcs.isEmpty())
		    ctx.log(TAG + ": no Milk source cistern holds milk; nothing to fill with");
		ctx.arrive(hub);
	    }
	    if(dry) {
		if(!empty.isEmpty())
		    ctx.log(TAG + ": would fill %d barrel(s) in %s", empty.size(), hub.name);
		continue;
	    }
	    for(long id : empty) {
		ctx.check();
		if(fullest(ctx, srcs) == null) {
		    ctx.log(TAG + ": the Milk source cisterns are empty; stopping");
		    break;
		}
		int r = fillone(ctx, hub, id, srcs);
		if(r > 0)
		    filled++;
		else if(r < 0)
		    skipped++;
	    }
	    /* What the hub holds now, for the post. */
	    for(Milk.Src s : Milk.read(ctx, hub)) {
		milk += Math.max(0, s.l);
		nbar++;
	    }
	}
	if(!dry) {
	    String line = String.format("🥛 Milk: %.0f l in %d barrel%s and cistern%s in the Drinking hub%s", milk, nbar,
					(nbar == 1) ? "" : "s", (nbar == 1) ? "" : "s", (hubs.size() == 1) ? "" : "s");
	    List<String> did = new ArrayList<>();
	    if(joined > 0)
		did.add(String.format("%d emptied into others", joined));
	    if(filled > 0)
		did.add(String.format("%d filled from the Milk sources", filled));
	    if(skipped > 0)
		did.add(String.format("%d skipped (not empty)", skipped));
	    if(!did.isEmpty())
		line += " (" + String.join(", ", did) + ")";
	    ManageBot.notes.add(line);
	}
	return(filled);
    }

    /* Every Milk source cistern holding milk, with its litres. */
    static List<Src> sources(BotContext ctx) {
	List<Src> ret = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has(Areas.MILK, null))
		continue;
	    Area tiles = ctx.arrive(a);
	    List<Object[]> seen = new ArrayList<>();
	    boolean all = true;
	    for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Swill.CISTERN)))) {
		ctx.check();
		String[] kind = {"", ""};
		double l = readmilk(ctx, c, kind);
		if(l < 0) {
		    ctx.log(TAG + ": the cistern at %s in %s didn't open; passed over", c.rc, a.name);
		    all = false;
		    continue;
		}
		ctx.log(TAG + ": Milk source cistern at %s in %s: %.0f l", c.rc, a.name, l);
		seen.add(new Object[] {c.id, kind[0], l});
		if(l > 0.5) {
		    Src sr = new Src(a, c, l);
		    sr.name = kind[1];
		    ret.add(sr);
		}
	    }
	    /* For the milk stored outside the hubs (refill posts, !milk). */
	    if(all)
		haven.bot.Milk.storedarea(a.name, seen);
	    else
		for(Object[] o : seen)
		    haven.bot.Milk.stored(a.name, (Long)o[0], (String)o[1], (Double)o[2], false);
	}
	return(ret);
    }

    /* Litres of milk in cistern c from its window: 0 if it holds something else, -1 if it won't open. */
    static double readmilk(BotContext ctx, Gob c) {
	return(readmilk(ctx, c, new String[1]));
    }

    /* As above; kind[0] gets the kind of milk the window names ("" if none), and kind[1], if there, the content's whole name. */
    static double readmilk(BotContext ctx, Gob c, String[] kind) {
	Window w = Swill.openwnd(ctx, c, Swill.CISTERNWND);
	if(w == null)
	    return(-1);
	List<String> tx = ctx.texts(w);
	boolean milk = false;
	for(String s : tx)
	    milk |= Needs.ismilk(s);
	kind[0] = milk ? haven.bot.Milk.kind(tx) : "";
	if(kind.length > 1)
	    kind[1] = RecipeBot.liquidname(tx);
	double l = Swill.readcistern(tx)[0];
	ctx.closewait(w);
	return(milk ? l : 0);
    }

    /* The cistern holding the most milk; on a tie, the nearest. */
    static Src fullest(BotContext ctx, List<Src> srcs) {
	Coord2d me = ctx.mypos();
	Src best = null;
	for(Src s : srcs) {
	    if(s.l <= 0.5)
		continue;
	    if((best == null) || (s.l > best.l + 0.5) ||
	       ((Math.abs(s.l - best.l) <= 0.5) && (me != null) && (s.rc.dist(me) < best.rc.dist(me))))
		best = s;
	}
	return(best);
    }

    /* Litres in the barrel from its window: 0 if empty, -1 if it won't open. */
    static double readbarrel(BotContext ctx, Gob b) {
	Window w = Swill.openwnd(ctx, b, GameFacts.s("win.barrel"));
	if(w == null)
	    return(-1);
	double l = Swill.readcistern(ctx.texts(w))[0];
	ctx.closewait(w);
	return(l);
    }

    /*
     * One barrel: checked empty, lifted, checked again, filled at the fullest cistern,
     * put back where it stood. 1 filled, 0 not, -1 skipped as not empty.
     */
    static int fillone(BotContext ctx, Areas.Area hub, long id, List<Src> srcs) {
	Gob b = Animals.byid(ctx, id);
	if(b == null)
	    return(0);
	if(Barrels.filled(b) || (readbarrel(ctx, b) != 0)) {
	    ctx.log(TAG + ": the barrel at %s isn't empty (or wouldn't open); left alone", b.rc);
	    return(-1);
	}
	Coord2d pos = b.rc;
	double ang = b.a;
	if(!Swill.lift(ctx, b)) {
	    ctx.log(TAG + ": couldn't lift the barrel at %s", pos);
	    return(0);
	}
	boolean ok = false;
	try {
	    while(true) {
		ctx.check();
		Src from = fullest(ctx, srcs);
		if(from == null)
		    break;
		Gob cb = Animals.byid(ctx, id);
		if((cb == null) || !BotContext.carried(cb))
		    throw(new IllegalStateException("The hub barrel is no longer carried"));
		/* Never at a cistern with anything in the barrel: it would pour in. */
		if(Barrels.filled(cb)) {
		    ctx.log(TAG + ": the carried barrel holds %s; not taking it to a cistern", Barrels.contents(cb));
		    break;
		}
		ctx.log(TAG + ": filling the barrel from %s at %s (%.0f l)", from.area.name, from.rc, from.l);
		ok = fillat(ctx, from, cb);
		if(ok) {
		    /* A cistern window can't be opened while carrying: a barrel takes up to 100 l. */
		    from.l = Math.max(0, from.l - BARREL_L);
		    ctx.log(TAG + ": filled; the cistern at %s holds about %.0f l now", from.rc, from.l);
		    haven.bot.Milk.stored(from.area.name, from.id, "", from.l, true);
		    break;
		}
		ctx.log(TAG + ": the cistern at %s gave nothing; trying the next", from.rc);
		from.l = 0;
	    }
	} finally {
	    ctx.arrive(hub);
	    Gob back = Animals.byid(ctx, id);
	    if((back != null) && BotContext.carried(back) && !Swill.putdown(ctx, back, pos, ang))
		ctx.log(TAG + ": couldn't put the barrel back where it stood at %s", pos);
	}
	return(ok ? 1 : 0);
    }

    /* At cistern src with the carried empty barrel: right-click it until the barrel holds milk. */
    private static boolean fillat(BotContext ctx, Src src, Gob barrel) {
	ctx.arrive(src.area);
	long end = System.currentTimeMillis() + Animals.CHASE;
	List<Coord2d> tried = new ArrayList<>();
	while(System.currentTimeMillis() < end) {
	    if(!Animals.near(ctx, src.id, end, tried, null))
		break;
	    Gob cg = Animals.byid(ctx, src.id);
	    if(cg == null)
		break;
	    if(Barrels.filled(barrel))
		return(true);
	    ctx.rclick(cg);
	    if(Animals.began(ctx, () -> Barrels.filled(barrel), 8000)) {
		ctx.waitidle(5000);
		return(true);
	    }
	    Coord2d me = ctx.mypos();
	    if((me != null) && (Animals.edgedist(cg, me) <= MCache.tilesz.x / 2))
		return(false);
	    ctx.note("Filling from the cistern at %s didn't start; another spot", cg.rc);
	}
	return(false);
    }

    static class Bar {
	final long id;
	final Coord2d rc;
	final double a;
	double l;
	Bar(Gob g, double l) {this.id = g.id; this.rc = g.rc; this.a = g.a; this.l = l;}
    }

    /*
     * Puts the hub's milk into as few barrels as possible, any kind together. The
     * barrel holding least is carried to the fullest one with room and poured, the
     * rest into the next. Returns how many barrels ended empty.
     */
    static int consolidate(BotContext ctx, Areas.Area hub) {
	try(Timing.Span t = Timing.begin("joining hub milk")) {
	    List<Bar> bars = new ArrayList<>();
	    for(Milk.Src s : Milk.read(ctx, hub)) {
		if(!s.cistern && (s.l > 0.5))
		    bars.add(new Bar(s.g, s.l));
	    }
	    int emptied = 0;
	    for(int round = 0; round < 20; round++) {
		ctx.check();
		List<Bar> room = new ArrayList<>();
		for(Bar b : bars) {
		    if((b.l > 0.5) && (b.l < BARREL_L - 0.5))
			room.add(b);
		}
		if(room.size() < 2)
		    break;
		room.sort(Comparator.comparingDouble(b -> b.l));
		Bar src = room.get(0);
		List<Bar> to = new ArrayList<>(room.subList(1, room.size()));
		to.sort(Comparator.comparingDouble(b -> -b.l));
		ctx.log(TAG + ": joining the %.0f l barrel at %s into the fullest with room in %s", src.l, src.rc, hub.name);
		if(!pourout(ctx, hub, src, to))
		    break;
		if(src.l <= 0.5)
		    emptied++;
	    }
	    if(emptied > 0)
		ctx.log(TAG + ": %d barrel(s) in %s emptied into the others", emptied, hub.name);
	    return(emptied);
	}
    }

    /*
     * Lifts src and pours it into the barrels in to, in order, until it is empty, then
     * puts it back. A carried barrel is never clicked on another once empty: it would
     * take that one's milk. Litres are read again after. False if nothing moved.
     */
    private static boolean pourout(BotContext ctx, Areas.Area hub, Bar src, List<Bar> to) {
	Gob b = Animals.byid(ctx, src.id);
	if((b == null) || !Barrels.filled(b))
	    return(false);
	if(!Swill.lift(ctx, b)) {
	    ctx.log(TAG + ": couldn't lift the barrel at %s", src.rc);
	    return(false);
	}
	double start = src.l;
	List<Bar> touched = new ArrayList<>();
	try {
	    for(Bar d : to) {
		ctx.check();
		Gob cb = Animals.byid(ctx, src.id);
		if((cb == null) || !BotContext.carried(cb))
		    throw(new IllegalStateException("The hub barrel is no longer carried"));
		if(!Barrels.filled(cb))
		    break;
		Gob dg = Animals.byid(ctx, d.id);
		if((dg == null) || !ctx.approach(dg, 1.5 * MCache.tilesz.x))
		    continue;
		ctx.rclick(dg);
		ctx.waitstart(1500);
		ctx.waitidle(5000);
		touched.add(d);
		/* As the game pours: up to 100 l in the other, the rest stays carried. */
		double moved = Math.min(src.l, BARREL_L - d.l);
		d.l += moved;
		src.l -= moved;
		if(src.l <= 0.5)
		    break;
	    }
	} finally {
	    ctx.arrive(hub);
	    Gob back = Animals.byid(ctx, src.id);
	    if((back != null) && BotContext.carried(back) && !Swill.putdown(ctx, back, src.rc, src.a))
		ctx.log(TAG + ": couldn't put the barrel back where it stood at %s", src.rc);
	}
	if(touched.isEmpty())
	    return(false);
	/* The real litres, from the windows. */
	Gob sg = Animals.byid(ctx, src.id);
	double sl = (sg == null) ? -1 : readbarrel(ctx, sg);
	if(sl >= 0)
	    src.l = sl;
	for(Bar d : touched) {
	    Gob dg = Animals.byid(ctx, d.id);
	    double dl = (dg == null) ? -1 : readbarrel(ctx, dg);
	    if(dl >= 0)
		d.l = dl;
	}
	ctx.log(TAG + ": the barrel at %s now holds %.0f l", src.rc, src.l);
	if((sl >= 0) && (sl >= start - 0.5)) {
	    ctx.log(TAG + ": nothing poured out of it; joining stops here");
	    return(false);
	}
	return(true);
    }
}
