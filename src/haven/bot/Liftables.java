package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * Liftable objects a "liftable objects" Storage area keeps (owner, 2026-12-26): the area's setting
 * "liftkinds:emptybarrel,..." lists the kinds it takes. The Tidy job carries objects of those kinds that
 * stand outside every area into the nearest such area. Empty barrels are the first kind; a new kind is
 * one more line in KINDS (which objects it is, and when one counts as not in use).
 */
public class Liftables {
    /* A setting on the area, not a role. */
    public static final String SETTING = "liftkinds";

    public static class Kind {
	public final String key, label, tip;
	/* Is this object one of the kind, and free to be moved (empty)? */
	public final Predicate<Gob> is;

	Kind(String key, String label, String tip, Predicate<Gob> is) {
	    this.key = key; this.label = label; this.tip = tip; this.is = is;
	}
    }

    public static final List<Kind> KINDS = Collections.unmodifiableList(Arrays.asList(
	new Kind("emptybarrel", "Empty barrels", "Barrels holding nothing. A barrel with anything in it is never moved",
		 g -> BotContext.named(Barrels.BARRELS).test(g) && Barrels.loaded(g) && !Barrels.filled(g))
    ));

    public static Kind bykey(String key) {
	for(Kind k : KINDS) {
	    if(k.key.equalsIgnoreCase(key))
		return(k);
	}
	return(null);
    }

    /* The kind of g if it is a known liftable that is free to move, else null. */
    public static Kind of(Gob g) {
	for(Kind k : KINDS) {
	    if(k.is.test(g))
		return(k);
	}
	return(null);
    }

    public static boolean isspec(String spec) {
	int c = spec.indexOf(':');
	return(((c < 0) ? spec : spec.substring(0, c)).equalsIgnoreCase(SETTING));
    }

    /* The kinds' keys set on area a (known ones only). */
    public static List<String> kinds(Areas.Area a) {
	List<String> ret = new ArrayList<>();
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c <= 0) || !s.substring(0, c).equalsIgnoreCase(SETTING))
		continue;
	    for(String k : s.substring(c + 1).split(",")) {
		Kind kd = bykey(k.trim());
		if((kd != null) && !ret.contains(kd.key))
		    ret.add(kd.key);
	    }
	}
	return(ret);
    }

    /* Does area a keep objects of kind k: a liftable objects Storage area listing it? */
    public static boolean keeps(Areas.Area a, Kind k) {
	return(Areas.KLIFT.equals(Areas.storagekind(a)) && kinds(a).contains(k.key));
    }

    /* specs with the kinds set (none removes the setting). */
    public static List<String> withkinds(List<String> specs, Collection<String> keys) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    if(!isspec(s))
		ret.add(s);
	}
	if(!keys.isEmpty())
	    ret.add(SETTING + ":" + String.join(",", keys));
	return(ret);
    }

    /* "Empty barrels, ..." for messages; "nothing yet" when none is set. */
    public static String text(Areas.Area a) {
	List<String> l = new ArrayList<>();
	for(String k : kinds(a))
	    l.add(bykey(k).label);
	return(l.isEmpty() ? "nothing yet" : String.join(", ", l));
    }
}
