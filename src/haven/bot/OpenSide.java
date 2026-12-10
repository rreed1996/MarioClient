package haven.bot;

import haven.*;
import java.util.*;

/*
 * An area's open side ("open:s"): the edge things are brought in from. New piles and logs fill the
 * area back to front from it, placed from that side, long way across the way in. Empty: the side the
 * character comes in from at that moment.
 */
public class OpenSide {
    public static final String ROLE = "open";
    /* The roles whose areas take things placed on the ground: piles, logs, carcasses. */
    public static final List<String> ROLES = Arrays.asList(Areas.STORAGE, "overflow", "dump", "logs", Areas.BUTCHER);
    public static final List<String> SIDES = Arrays.asList("n", "e", "s", "w");
    private static final Coord2d[] DIRS = {Coord2d.of(0, -1), Coord2d.of(1, 0), Coord2d.of(0, 1), Coord2d.of(-1, 0)};

    /* "n", "e", "s", "w", or "" when not set. */
    public static String get(List<String> specs) {
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && s.substring(0, c).equalsIgnoreCase(ROLE)) {
		String d = s.substring(c + 1).trim().toLowerCase();
		return(SIDES.contains(d) ? d : "");
	    }
	}
	return("");
    }

    public static String get(Areas.Area a) {return(get(a.specs));}

    /* The unit direction from the area's middle to its open side, or null when not set. */
    public static Coord2d dir(Areas.Area a) {
	String s = (a == null) ? "" : get(a);
	return(s.isEmpty() ? null : DIRS[SIDES.indexOf(s)]);
    }

    /* The open side of the area whose tiles are t, or null (callers that only hold the tiles). */
    public static Coord2d dir(BotContext ctx, haven.Area t) {
	for(Areas.Area z : ctx.areas.all()) {
	    try {
		Coord2d d = dir(z);
		if((d != null) && t.equals(z.tiles(ctx.lc)))
		    return(d);
	    } catch(Loading l) {
	    }
	}
	return(null);
    }

    /*
     * The one to take first with open side d (owner): the row nearest the open edge, working back,
     * the reverse of filling; within a row the nearest to the character. Without d: the nearest.
     */
    public static Gob front(BotContext ctx, List<Gob> cands, Coord2d d) {
	if(d == null)
	    return(ctx.nearest(cands));
	Coord2d me = ctx.mypos();
	Gob best = null;
	double brow = 0, bd = 0;
	for(Gob g : cands) {
	    /* Rows a tile deep along the open direction; a higher row is nearer the open edge. */
	    double row = Math.floor((g.rc.x * d.x + g.rc.y * d.y) / MCache.tilesz.x);
	    double dist = (me == null) ? 0 : me.dist(g.rc);
	    if((best == null) || (row > brow) || ((row == brow) && (dist < bd))) {
		best = g;
		brow = row;
		bd = dist;
	    }
	}
	return(best);
    }

    /* Walks to the open side of g first, so it is reached from there (owner). Nothing when d is null. */
    public static void standfront(BotContext ctx, Gob g, Coord2d d) {
	if(d == null)
	    return;
	double[] h = Reach.half(g);
	double out = Math.max(h[0], h[1]) + GobBox.PLAYERHALF + 3.0;
	Coord2d s = g.rc.add(d.mul(out));
	Coord2d me = ctx.mypos();
	if((me != null) && (me.dist(s) < 3.0))
	    return;
	if(ctx.spotclear(s))
	    ctx.walk(s, 2.0);
    }

    /* specs with the open side set to side ("" removes it). */
    public static List<String> with(List<String> specs, String side) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(!((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(ROLE))
		ret.add(s);
	}
	if(SIDES.contains(side))
	    ret.add(ROLE + ":" + side);
	return(ret);
    }

    /* Does the area have a role that takes placed things (and so the setting)? */
    public static boolean applies(Areas.Area a) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if(ROLES.contains(((c < 0) ? s : s.substring(0, c)).toLowerCase()))
		return(true);
	}
	return(false);
    }

    public static boolean isspec(String spec) {
	int c = spec.indexOf(':');
	return(((c < 0) ? spec : spec.substring(0, c)).equalsIgnoreCase(ROLE));
    }
}
