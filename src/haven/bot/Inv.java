package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.Predicate;

/* Counting what the main inventory holds, shared by the bots. */
public class Inv {
    /* The last part of a resource name, for messages. */
    public static String shortname(String res) {
	return((res == null) ? "?" : res.substring(res.lastIndexOf('/') + 1));
    }

    public static List<String> shortnames(Collection<String> rs) {
	List<String> ret = new ArrayList<>();
	for(String r : rs)
	    ret.add(shortname(r));
	return(ret);
    }

    /* Carried units matching what: a stack counts what is in it, a pile its amount. */
    public static int units(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w))
		n += BotContext.units(w);
	}
	return(n);
    }

    public static int units(BotContext ctx, Set<String> names) {
	return(units(ctx, w -> names.contains(BotContext.itemname(w))));
    }

    /* Carried items matching what, each counted once. */
    public static int items(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w))
		n++;
	}
	return(n);
    }

    /* Carried units by item name. */
    public static Map<String, Integer> unitsbyname(BotContext ctx) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, BotContext.units(w), Integer::sum);
	}
	return(ret);
    }

    /*
     * The texts in the info the game sent for an item, outermost first (a pot's
     * "Soil: 2/4, Water: 0.00/1 l"). Empty if it has none or isn't loaded.
     */
    public static List<String> texts(GItem it) {
	List<String> ret = new ArrayList<>();
	try {
	    java.lang.reflect.Field f = GItem.class.getDeclaredField("rawinfo");
	    f.setAccessible(true);
	    ItemInfo.Raw r = (ItemInfo.Raw)f.get(it);
	    if(r != null)
		strings(r.data, ret);
	} catch(Exception e) {
	}
	return(ret);
    }

    private static void strings(Object o, List<String> out) {
	if(o instanceof Object[]) {
	    for(Object x : (Object[])o)
		strings(x, out);
	} else if(o instanceof String) {
	    out.add((String)o);
	}
    }

    /* The numbers in that info that follow text, in order (the quality of the sapling inside "Sprouted Plane"). */
    public static List<Double> numbersafter(GItem it, String text) {
	List<Double> ret = new ArrayList<>();
	try {
	    java.lang.reflect.Field f = GItem.class.getDeclaredField("rawinfo");
	    f.setAccessible(true);
	    ItemInfo.Raw r = (ItemInfo.Raw)f.get(it);
	    if(r != null)
		after(r.data, text, new boolean[1], ret);
	} catch(Exception e) {
	}
	return(ret);
    }

    private static void after(Object o, String text, boolean[] seen, List<Double> out) {
	if(o instanceof Object[]) {
	    for(Object x : (Object[])o)
		after(x, text, seen, out);
	} else if(o instanceof String) {
	    if(((String)o).startsWith(text))
		seen[0] = true;
	} else if(seen[0] && ((o instanceof Float) || (o instanceof Double))) {
	    out.add(((Number)o).doubleValue());
	}
    }
}
