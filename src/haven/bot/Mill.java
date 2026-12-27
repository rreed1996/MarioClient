package haven.bot;

import haven.*;
import java.util.*;

/*
 * Flour milling: the areas and settings the mill job works from.
 *  - Mill role: the area with the milling machine and one empty barrel for carrying flour.
 *  - Granary role: the area with the granary; "flourwheat:5" and the like say how many barrels
 *    (100 kg each) of each flour it should hold. A granary holds 20 barrels in all.
 *  - A barrels Storage area with "millfeed:1" is a grain's queue: surplus seed is poured in while
 *    there is room, and the mill job takes its seed from there. Quality seed runs never store there.
 * One seed makes 0.1 kg of flour; a seed stack is 50 seeds (5 kg).
 */
public class Mill {
    public static final String ROLE = "mill", GRANARY = "granary", FEED = "millfeed", AMOUNT = "flour";
    public static final int TOTAL = 20, STACK = 50;
    public static final double BARRELKG = 100, KGPERSEED = 0.1;
    /* Minutes the mill takes for 100 kg, as measured. */
    public static final double MINPER100 = 7;

    public static class Grain {
	public final String key, flour;
	Grain(String key, String flour) {this.key = key; this.flour = flour;}
    }

    public static final List<Grain> GRAINS = Collections.unmodifiableList(Arrays.asList(
	new Grain("wheat", "Wheat Flour"), new Grain("barley", "Barley Flour"), new Grain("millet", "Millet Flour")));

    private static String name(String spec) {
	int c = spec.indexOf(':');
	return(((c < 0) ? spec : spec.substring(0, c)).toLowerCase());
    }

    /* Settings on an area, not roles. */
    public static boolean isspec(String spec) {
	String n = name(spec);
	if(n.equals(FEED))
	    return(true);
	for(Grain g : GRAINS) {
	    if(n.equals(AMOUNT + g.key))
		return(true);
	}
	return(false);
    }

    private static String value(List<String> specs, String key) {
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && s.substring(0, c).equalsIgnoreCase(key))
		return(s.substring(c + 1).trim());
	}
	return("");
    }

    private static List<String> with(List<String> specs, String key, String val) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    if(!name(s).equals(key))
		ret.add(s);
	}
	if(!val.isEmpty())
	    ret.add(key + ":" + val);
	return(ret);
    }

    /* Barrels of g's flour the granary area a should hold (0: none is made). */
    public static int amount(Areas.Area a, Grain g) {
	try {
	    return(Math.max(0, Math.min(TOTAL, Integer.parseInt(value(a.specs, AMOUNT + g.key)))));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    /* All the flour amounts set on a, in barrels. */
    public static int total(Areas.Area a) {
	int n = 0;
	for(Grain g : GRAINS)
	    n += amount(a, g);
	return(n);
    }

    /* specs with g's amount set, lowered to what the granary's 20 barrels leave room for. */
    public static List<String> withamount(Areas.Area a, Grain g, int n) {
	int others = total(a) - amount(a, g);
	n = Math.max(0, Math.min(n, TOTAL - others));
	return(with(a.specs, AMOUNT + g.key, (n > 0) ? Integer.toString(n) : ""));
    }

    /* Is a one of the mill's seed queues? */
    public static boolean feed(Areas.Area a) {
	return(Areas.KBARRELS.equals(Areas.storagekind(a)) && !value(a.specs, FEED).isEmpty());
    }

    public static List<String> withfeed(List<String> specs, boolean on) {
	return(with(specs, FEED, on ? "1" : ""));
    }

    /* The grain a queue area holds, from its Put item; null if it is none of them. */
    public static Grain grainof(Areas.Area a) {
	for(String e : a.put) {
	    String p = Areas.itempat(e).toLowerCase();
	    for(Grain g : GRAINS) {
		if(p.contains(g.key) && !p.contains("flour"))
		    return(g);
	    }
	}
	return(null);
    }

    /* The flour named by text ("26.05 kg of Barley Flour", "gfx/terobjs/barrel-barleyflour"), or null. */
    public static Grain flourin(String text) {
	if(text == null)
	    return(null);
	String t = text.toLowerCase().replaceAll("[^a-z]", "");
	for(Grain g : GRAINS) {
	    if(t.contains(g.key + "flour"))
		return(g);
	}
	return(null);
    }

    /*
     * Set while a quality seed job or the quality chest trimming runs on this thread: what they send
     * away never goes into a mill queue.
     */
    private static final ThreadLocal<Boolean> QUALITY = new ThreadLocal<>();
    public static boolean quality() {
	Boolean b = QUALITY.get();
	return((b != null) && b);
    }
    public static boolean quality(boolean on) {
	boolean was = quality();
	QUALITY.set(on);
	return(was);
    }
}
