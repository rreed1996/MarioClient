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
