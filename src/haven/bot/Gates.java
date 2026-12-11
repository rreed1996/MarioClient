package haven.bot;

import haven.*;
import java.util.*;

/*
 * Gates on a route leg: a closed gate between two waypoints is opened with the key the character
 * carries, walked through and closed behind. Only a gate standing across the leg, with no way past it, is touched.
 */
public class Gates {
    /* How far a gate may stand from the straight leg and still be across it. */
    static final double NEAR = 1.5 * MCache.tilesz.x;
    /* Where the character stands on either side of the gate. */
    static final double SIDE = 1.5 * MCache.tilesz.x;

    /* The closed gate across the leg a -> b nearest a, or null. */
    public static Gob across(BotContext ctx, Coord2d a, Coord2d b) {
	long closed = GameFacts.i("mark.gate.closed");
	Gob best = null;
	double bd = Double.MAX_VALUE;
	for(Gob g : ctx.gobs(g -> Pathfinder.isgate(BotContext.resname(g)) && (BotContext.marker(g) == closed))) {
	    if(segdist(g.rc, a, b) > NEAR)
		continue;
	    double d = g.rc.dist(a);
	    if(d < bd) {
		bd = d;
		best = g;
	    }
	}
	return(best);
    }

    static double segdist(Coord2d p, Coord2d a, Coord2d b) {
	Coord2d ab = b.sub(a);
	double l2 = ab.x * ab.x + ab.y * ab.y;
	double t = (l2 == 0) ? 0 : Math.max(0, Math.min(1, ((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / l2));
	return(p.dist(a.add(ab.mul(t))));
    }

    /*
     * Opens the closed gate across a -> b, walks through and closes it behind. Null when done or when
     * no gate is in the way, else why not ("You lack the key" stops the job: retrying can't help).
     */
    public static String through(BotContext ctx, Coord2d a, Coord2d b) {
	Gob g = across(ctx, a, b);
	if(g == null)
	    return(null);
	/* Only when there is no way past without it: a leg along the wall near a gate leaves it shut. */
	if(!Double.isInfinite(ctx.pf.length(a, b, MCache.tilesz.x)))
	    return(null);
	try(Timing.Span t = Timing.begin("gates")) {
	    Coord2d dir = b.sub(a);
	    double len = Math.hypot(dir.x, dir.y);
	    dir = (len == 0) ? Coord2d.of(1, 0) : dir.div(len);
	    Coord2d near = g.rc.sub(dir.mul(SIDE)), far = g.rc.add(dir.mul(SIDE));
	    if(!ctx.walk(near, 3.0))
		return("couldn't get to the gate at " + g.rc);
	    long open = GameFacts.i("mark.gate.open"), closed = GameFacts.i("mark.gate.closed");
	    long before = ctx.gui.lastmsgat;
	    ctx.rclick(g);
	    if(!ctx.waitfor(() -> BotContext.marker(g) == open, 4000)) {
		String m = ctx.gui.lastmsgtext;
		if((ctx.gui.lastmsgat != before) && (m != null) && m.contains(GameFacts.s("msg.nokey")))
		    throw(new IllegalStateException("The gate at " + g.rc + " won't open: " + m));
		return("the gate at " + g.rc + " didn't open");
	    }
	    ctx.log("Gates: opened the gate at %s", g.rc);
	    if(!ctx.walk(far, 3.0))
		return("couldn't get through the gate at " + g.rc);
	    ctx.rclick(g);
	    if(!ctx.waitfor(() -> BotContext.marker(g) == closed, 4000))
		throw(new IllegalStateException("The gate at " + g.rc + " didn't close behind the character"));
	    ctx.log("Gates: closed the gate at %s behind", g.rc);
	    return(null);
	}
    }
}
