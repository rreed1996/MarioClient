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
}
