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
    public static final List<String> ROLES = Arrays.asList(Areas.STORAGE, "overflow", "dump", "logs", Areas.BUTCHER, "liftdump");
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

    /* Left to right as seen from outside the open side looking in (owner): the right hand of that view. */
    public static Coord2d right(Coord2d d) {
	return(Coord2d.of(d.y, -d.x));
    }

    /* A place's number in the fill order (owner's sketch): far row first, each row left to right. */
    public static double rank(Coord2d p, Coord2d d) {
	double row = Math.floor((p.x * d.x + p.y * d.y) / MCache.tilesz.x);
	Coord2d r = right(d);
	return((row * 1e6) + (p.x * r.x + p.y * r.y));
    }

    /* The next to fill: the lowest number. Without d: the nearest. */
    public static Gob first(BotContext ctx, List<Gob> cands, Coord2d d) {
	if(d == null)
	    return(ctx.nearest(cands));
	Gob best = null;
	for(Gob g : cands) {
	    if((best == null) || (rank(g.rc, d) < rank(best.rc, d)))
		best = g;
	}
	return(best);
    }

    /* The next to take: the highest number, the reverse of filling (owner). Without d: the nearest. */
    public static Gob front(BotContext ctx, List<Gob> cands, Coord2d d) {
	if(d == null)
	    return(ctx.nearest(cands));
	Gob best = null;
	for(Gob g : cands) {
	    if((best == null) || (rank(g.rc, d) > rank(best.rc, d)))
		best = g;
	}
	return(best);
    }

    /*
     * The entry tile X (owner): just outside the open edge of area r, at its right-hand end as seen from
     * outside looking in (open south: south-east). World coordinates of its middle.
     */
    public static Coord2d entry(haven.Area r, Coord2d d) {
	double t = MCache.tilesz.x;
	Coord[] corners = {r.ul, Coord.of(r.br.x - 1, r.ul.y), Coord.of(r.ul.x, r.br.y - 1), r.br.sub(1, 1)};
	Coord2d rt = right(d), best = null;
	double bk = 0;
	for(Coord c : corners) {
	    Coord2d m = Coord2d.of((c.x + 0.5) * t, (c.y + 0.5) * t);
	    double k = ((m.x * d.x + m.y * d.y) * 1e6) + (m.x * rt.x + m.y * rt.y);
	    if((best == null) || (k > bk)) {
		best = m;
		bk = k;
	    }
	}
	return(best.add(d.mul(t)));
    }

    /*
     * Every time the character goes into the area it starts from X (owner): with the area filled in
     * order, nothing lies in its way from there. Nothing when d is null, or when it is in the area
     * already (it just placed a pile there and fills it next).
     */
    public static void goentry(BotContext ctx, haven.Area r, Coord2d d) {
	if((d == null) || (r == null))
	    return;
	Coord2d x = entry(r, d);
	Coord2d me = ctx.mypos();
	if((me != null) && ((me.dist(x) < 3.0) || r.contains(BotContext.tileof(me))))
	    return;
	if(!ctx.walk(x, 2.0))
	    ctx.note("Couldn't get to the area's entry tile at %s; going in from here", x);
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
