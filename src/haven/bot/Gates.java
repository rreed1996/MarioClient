package haven.bot;

import haven.*;
import java.util.*;

/*
 * Gates on a route leg: each closed gate between two waypoints is opened with the key the character
 * carries, walked through and closed behind, in order along the leg (two for an airlock).
 * Only gates near the leg are touched, and only while there is no way past them.
 */
public class Gates {
    /* How far a gate may stand from the straight leg and still be across it (a leg recorded before the gate was built). */
    static final double NEAR = 2.5 * MCache.tilesz.x;
    /* Where the character stands on either side of the gate. */
    static final double SIDE = 1.5 * MCache.tilesz.x;
    /* Most gates passed on one leg. */
    static final int MAX = 4;

    /* The closed gate ahead on the leg a -> b nearest a, or null. */
    public static Gob across(BotContext ctx, Coord2d a, Coord2d b) {
	long closed = GameFacts.i("mark.gate.closed");
	Coord2d ab = b.sub(a);
	double len = Math.hypot(ab.x, ab.y);
	if(len == 0)
	    return(null);
	Coord2d dir = ab.div(len);
	Gob best = null;
	double bt = Double.MAX_VALUE;
	for(Gob g : ctx.gobs(g -> Pathfinder.isgate(BotContext.resname(g)) && (BotContext.marker(g) == closed))) {
	    Coord2d ag = g.rc.sub(a);
	    double t = ag.x * dir.x + ag.y * dir.y;
	    /* A gate behind (the one just closed) or past the end is not on this leg. */
	    if((t <= 0) || (t > len + NEAR))
		continue;
	    if(segdist(g.rc, a, b) > NEAR)
		continue;
	    if(t < bt) {
		bt = t;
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
     * The way through a gate, pointing from a's side to b's: its facing or square to it, whichever lies
     * closer to the leg, so the standing spots are in the gateway and not in the wall beside it.
     */
    static Coord2d passage(double ga, Coord2d a, Coord2d b) {
	Coord2d ab = b.sub(a);
	double len = Math.hypot(ab.x, ab.y);
	Coord2d dir = (len == 0) ? Coord2d.of(1, 0) : ab.div(len);
	Coord2d f = Coord2d.sc(ga, 1), s = Coord2d.sc(ga + Math.PI / 2, 1);
	double df = f.x * dir.x + f.y * dir.y, ds = s.x * dir.x + s.y * dir.y;
	Coord2d ax = (Math.abs(df) >= Math.abs(ds)) ? f : s;
	double d = (ax == f) ? df : ds;
	return((d < 0) ? ax.inv() : ax);
    }

    /*
     * Opens each closed gate across a -> b in turn, walks through and closes it behind. Null when done or
     * when no gate is in the way, else why not ("You lack the key" stops the job: retrying can't help).
     */
    public static String through(BotContext ctx, Coord2d a, Coord2d b) {
	Coord2d from = a;
	for(int n = 0; n < MAX; n++) {
	    Gob g = across(ctx, from, b);
	    if(g == null)
		return(null);
	    /* Only when there is no way past without it: a leg along the wall near a gate leaves it shut. */
	    if(!Double.isInfinite(ctx.pf.length(from, b, MCache.tilesz.x)))
		return(null);
	    String why = pass(ctx, g, from, b);
	    if(why != null)
		return(why);
	    Coord2d me = ctx.mypos();
	    if(me != null)
		from = me;
	}
	return(null);
    }

    /* How long a gate waits for a dangerous animal or stranger in view to go before the job ends. */
    static final long WAIT = 60000;

    /*
     * Never opened while a dangerous animal or a stranger is in view (owner, 2026-12-18): waits up to WAIT
     * for them to go; still there, the character travels home and the job ends with a Discord notice.
     */
    static void shut(BotContext ctx, Gob g) {
	String who = Danger.around(ctx, null, 0);
	if(who == null)
	    return;
	ctx.log("Gates: not opening the gate at %s while a %s is in view; waiting for it to go", g.rc, who);
	long end = System.currentTimeMillis() + WAIT;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(2000);
	    if((who = Danger.around(ctx, null, 0)) == null) {
		ctx.log("Gates: nothing dangerous in view now; opening the gate");
		return;
	    }
	}
	String msg = "didn't open the gate at " + g.rc + ": a " + who + " stayed in view";
	ctx.log("Gates: %s; travelling home", msg);
	Travel.home(ctx);
	String job = ctx.mgr().currentjob();
	Notify.post("danger", "⚠️ **" + ((job == null) ? "Job" : job) + "**", "Cancelled: " + msg + ". The character travelled home.");
	throw(new Danger.Cancelled(msg));
    }

    static String pass(BotContext ctx, Gob g, Coord2d a, Coord2d b) {
	try(Timing.Span t = Timing.begin("gates")) {
	    Coord2d dir = passage(g.a, a, b);
	    Coord2d near = g.rc.sub(dir.mul(SIDE)), far = g.rc.add(dir.mul(SIDE));
	    if(!ctx.walk(near, 3.0))
		return("couldn't get to the gate at " + g.rc);
	    shut(ctx, g);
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
