package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * deposit mode=bulk|quality keep=a,b dry=yes
 *
 * Empties the main inventory into the areas set up for each item: every
 * item goes to the nearest area whose "Put" list matches it. In each area
 * the containers are filled first; whatever is left of items allowed to be
 * stockpiled there (the heap badge in Areas) goes into stockpiles. Areas are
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
 * Items with no area of their own, and items whose own area is full, go
 * to the nearest area with the
 * Overflow role (its containers), then the next nearest while any are
 * left. Without an overflow area they stay in the inventory and are listed.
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
	Set<String> nowhere = new TreeSet<>();	/* short names, for messages */
	Set<String> unassigned = new HashSet<>();	/* resource names with no area of their own */
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm == null) || kept(nm, keep) || dest.containsKey(nm) || unassigned.contains(nm))
		continue;
	    Areas.Area a = ctx.areas.putfor(ctx.lc, nm);
	    if(a == null) {
		nowhere.add(short_(nm));
		unassigned.add(nm);
		continue;
	    }
	    dest.put(nm, a);
	    byarea.computeIfAbsent(a.id, k -> new TreeSet<>()).add(nm);
	}
	/* Overflow areas take items that have no area of their own. */
	Set<Integer> overflow = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has("overflow", null))
		overflow.add(a.id);
	}
	if(byarea.isEmpty() && (unassigned.isEmpty() || overflow.isEmpty())) {
	    ctx.log("Nothing to deposit: no item in the inventory has an area to go to%s",
		    nowhere.isEmpty() ? "" : " (no area for: " + String.join(", ", nowhere) +
		    "; give an area the Overflow role to take such items)");
	    return;
	}
	for(Map.Entry<Integer, Set<String>> e : byarea.entrySet()) {
	    Areas.Area a = ctx.areas.get(e.getKey());
	    List<String> what = new ArrayList<>();
	    for(String nm : e.getValue())
		what.add(short_(nm) + (Areas.STOCKPILE.equals(a.putmode(nm)) ? " (stockpiles allowed)" : ""));
	    ctx.log("Deposit to %s: %s", a.name, String.join(", ", what));
	}
	if(!nowhere.isEmpty()) {
	    if(overflow.isEmpty()) {
		ctx.log("No area for (staying in the inventory): %s. Give an area the Overflow role to take such items.",
			String.join(", ", nowhere));
	    } else {
		ctx.log("To overflow (nearest first, next if full): %s, and anything that does not fit its own area", String.join(", ", nowhere));
	    }
	}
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
	    /*
	     * Containers first, then stockpiles if allowed:
	     *  1. if the area has containers, fill them with everything for it;
	     *  2. what's left, of items allowed to be stockpiled here (the heap
	     *     badge in Areas), goes into stockpiles;
	     *  3. anything still left stays in the inventory and is reported.
	     */
	    Predicate<WItem> all = w -> mine(w, names);
	    Predicate<WItem> pileok = w -> mine(w, names) && Areas.STOCKPILE.equals(a.putmode(BotContext.itemname(w)));
	    Comparator<WItem> order = quality ? Comparator.comparingDouble(BotContext::q) : null;
	    boolean conts = !ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).isEmpty();
	    if(conts)
		StoreBot.deposit(ctx, tiles, all, StoreBot.DEFCONTAINERS, order);
	    if(any(ctx, pileok))
		new Stockpiles(ctx, tiles, quality).store(pileok);
	    List<String> remain = new ArrayList<>();
	    int n = 0;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(all.test(w)) {
		    n++;
		    String s = short_(BotContext.itemname(w));
		    if(!remain.contains(s)) remain.add(s);
		}
	    }
	    if(n == 0) {
		ctx.log("%s: done", a.name);
	    } else {
		/* Say why: no containers or full, and stockpiles not allowed or full. */
		List<String> nopile = new ArrayList<>();
		for(String nm : names)
		    if(!Areas.STOCKPILE.equals(a.putmode(nm)) && remain.contains(short_(nm))) nopile.add(short_(nm));
		String why = conts ? "the containers are full" : "there are no containers";
		if(!nopile.isEmpty())
		    why += ", and " + String.join(", ", nopile) + ((nopile.size() == 1) ? " is" : " are") +
			" not allowed in stockpiles (click the box badge on the item in Areas to allow it)";
		else
		    why += ", and there was no room for more stockpiles";
		ctx.log("%s: %d item%s left over (%s): %s", a.name, n, (n == 1) ? "" : "s", String.join(", ", remain), why);
	    }
	    notstored += n;
	}
	/*
	 * Overflow: everything from the plan still in the inventory, i.e. items
	 * with no area of their own and items whose area was full (or out of
	 * reach), goes to the nearest overflow area's containers, then the next
	 * nearest while any are left.
	 */
	Set<String> planned = new HashSet<>(unassigned);
	planned.addAll(dest.keySet());
	Predicate<WItem> spare = w -> {
	    String nm = BotContext.itemname(w);
	    return((nm != null) && planned.contains(nm));
	};
	if(!overflow.isEmpty() && any(ctx, spare)) {
	    Comparator<WItem> order = quality ? Comparator.comparingDouble(BotContext::q) : null;
	    Set<Integer> ovl = new LinkedHashSet<>(overflow);
	    while(!ovl.isEmpty() && any(ctx, spare)) {
		ctx.check();
		Areas.Area a = nearest(ctx, ovl);
		ovl.remove(a.id);
		Area tiles;
		try {
		    tiles = ctx.arrive(a);
		} catch(RuntimeException e) {
		    ctx.log("Can't reach overflow area %s: %s", a.name, e.getMessage());
		    continue;
		}
		if(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(StoreBot.DEFCONTAINERS))).isEmpty()) {
		    ctx.log("Overflow area %s has no containers; trying the next one", a.name);
		    continue;
		}
		StoreBot.deposit(ctx, tiles, spare, StoreBot.DEFCONTAINERS, order);
		ctx.log(any(ctx, spare) ? "Overflow area %s is full; trying the next one" : "Overflow area %s: done", a.name);
	    }
	}
	/* What's still here from the plan. */
	Set<String> still = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(spare.test(w))
		still.add(short_(BotContext.itemname(w)));
	}
	if(still.isEmpty())
	    ctx.log("Inventory deposited.");
	else
	    ctx.log("Deposit finished; still in the inventory: %s%s", String.join(", ", still),
		    overflow.isEmpty() ? " (give an area the Overflow role to take what doesn't fit)" : " (no overflow room left)");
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
