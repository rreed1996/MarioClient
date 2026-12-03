package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * deposit mode=bulk|quality keep=a,b dry=yes
 *
 * Empties the main inventory into the areas set up for each item: every
 * item goes to the nearest area whose "Put" list matches it, into
 * containers or stockpiles as that area says for the item. Areas are
 * visited nearest first, travelling between them over the route graph.
 *
 *  mode=bulk     (default) fast: Shift+Ctrl transfers (all of one exact
 *                item at once), quantity only.
 *  mode=quality  exact: lowest quality first into storage, only as many
 *                as fit, so the best are the ones left over.
 *  keep=a,b      item name fragments never to deposit, on top of the
 *                usual drinking vessels (waterskin, waterflask, kuksa, bucket).
 *  dry=yes       only list what would go where, and do nothing.
 *
 * Items with no matching area stay in the inventory and are listed.
 */
public class DepositBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	boolean quality = arg(args, "mode", "bulk").equalsIgnoreCase("quality");
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	List<String> keep = new ArrayList<>(Arrays.asList(StoreBot.DEFKEEP));
	keep.addAll(Arrays.asList(StoreBot.split(arg(args, "keep", ""))));

	/* Work out where everything goes, once, from where we stand. */
	Map<String, Areas.Area> dest = new HashMap<>();	/* item resource name -> area */
	Map<Integer, Set<String>> byarea = new LinkedHashMap<>();
	Set<String> nowhere = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm == null) || kept(nm, keep) || dest.containsKey(nm) || nowhere.contains(short_(nm)))
		continue;
	    Areas.Area a = ctx.areas.putfor(ctx.lc, nm);
	    if(a == null) {
		nowhere.add(short_(nm));
		continue;
	    }
	    dest.put(nm, a);
	    byarea.computeIfAbsent(a.id, k -> new TreeSet<>()).add(nm);
	}
	if(byarea.isEmpty()) {
	    ctx.log("Nothing to deposit: no item in the inventory has an area to go to%s",
		    nowhere.isEmpty() ? "" : " (no area for: " + String.join(", ", nowhere) + ")");
	    return;
	}
	for(Map.Entry<Integer, Set<String>> e : byarea.entrySet()) {
	    Areas.Area a = ctx.areas.get(e.getKey());
	    List<String> what = new ArrayList<>();
	    for(String nm : e.getValue())
		what.add(short_(nm) + (Areas.STOCKPILE.equals(a.putmode(nm)) ? " (stockpile)" : ""));
	    ctx.log("Deposit to %s: %s", a.name, String.join(", ", what));
	}
	if(!nowhere.isEmpty())
	    ctx.log("No area for (staying in the inventory): %s", String.join(", ", nowhere));
	if(dry)
	    return;

	/* Visit the areas, nearest first each time. */
	Set<Integer> left = new LinkedHashSet<>(byarea.keySet());
	int notstored = 0;
	while(!left.isEmpty()) {
	    ctx.check();
	    Areas.Area a = nearest(ctx, left);
	    left.remove(a.id);
	    Set<String> names = byarea.get(a.id);
	    Area tiles;
	    try {
		tiles = ctx.arrive(a);
	    } catch(RuntimeException e) {
		ctx.log("Can't reach %s: %s", a.name, e.getMessage());
		notstored++;
		continue;
	    }
	    Predicate<WItem> incont = w -> mine(w, names) && !Areas.STOCKPILE.equals(a.putmode(BotContext.itemname(w)));
	    Predicate<WItem> inpile = w -> mine(w, names) && Areas.STOCKPILE.equals(a.putmode(BotContext.itemname(w)));
	    Comparator<WItem> order = quality ? Comparator.comparingDouble(BotContext::q) : null;
	    int n = 0;
	    if(any(ctx, incont)) {
		if(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).isEmpty()) {
		    /* Say why, instead of just "did not fit". */
		    List<String> what = new ArrayList<>();
		    for(String nm : names)
			if(!Areas.STOCKPILE.equals(a.putmode(nm))) what.add(short_(nm));
		    ctx.log("%s has no containers, and %s %s set to go in containers. If %s should be stockpiled, " +
			    "open Areas, select %s and click the box in the corner of the item to switch it to a stockpile.",
			    a.name, String.join(", ", what), (what.size() == 1) ? "is" : "are",
			    (what.size() == 1) ? "it" : "they", a.name);
		    for(WItem w : ctx.items(ctx.maininv()))
			if(incont.test(w)) n++;
		} else {
		    n += StoreBot.deposit(ctx, tiles, incont, StoreBot.DEFCONTAINERS, order);
		}
	    }
	    if(any(ctx, inpile))
		n += new Stockpiles(ctx, tiles, quality).store(inpile);
	    if(n > 0)
		ctx.log("%s: %d item%s did not fit", a.name, n, (n == 1) ? "" : "s");
	    else
		ctx.log("%s: done", a.name);
	    notstored += n;
	}
	ctx.log(notstored == 0 ? "Inventory deposited." : "Deposit finished; some items are still in the inventory.");
    }

    private static boolean kept(String nm, List<String> keep) {
	for(String k : keep) {
	    if(!k.isEmpty() && nm.contains(k))
		return(true);
	}
	return(false);
    }

    private static String short_(String nm) {
	return(nm.substring(nm.lastIndexOf('/') + 1));
    }

    private static boolean mine(WItem w, Set<String> names) {
	String nm = BotContext.itemname(w);
	return((nm != null) && names.contains(nm));
    }

    private static boolean any(BotContext ctx, Predicate<WItem> what) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w))
		return(true);
	}
	return(false);
    }

    private static Areas.Area nearest(BotContext ctx, Set<Integer> ids) {
	Areas.Area best = null;
	double bd = Double.MAX_VALUE;
	Locator.Loc here;
	try {
	    here = ctx.lc.here();
	} catch(Loading l) {
	    here = null;
	}
	for(int id : ids) {
	    Areas.Area a = ctx.areas.get(id);
	    double d = (here == null) ? 0 : ctx.lc.dist(here, a.center());
	    if((best == null) || (d < bd)) {
		best = a;
		bd = d;
	    }
	}
	return(best);
    }
}
