package haven.bot;

import haven.*;
import java.util.*;

/*
 * Combines the loose items and part stacks in an open inventory into as few squares as the game
 * allows. Items in a stack keep their own quality. Seeds are left alone (their amounts average), and
 * so is everything in a Quality seeds area.
 */
public class StackUp {
    /* The most a stack of each item holds, once an attempt showed it (1: doesn't stack). Kept while the client runs. */
    private static final Map<String, Integer> limits = new HashMap<>();
    /* The largest stack of each item seen so far. */
    private static final Map<String, Integer> seen = new HashMap<>();
    /* Attempts in a row that should have joined an item's stacks and didn't. At 3 it is left alone. */
    private static final Map<String, Integer> misses = new HashMap<>();

    /* Never combined: anything with an amount, vessels and other things with contents, or not loaded yet. */
    private static boolean leave(WItem w, String nm) {
	String s = Inv.shortname(nm);
	if(s.startsWith("seed") || Arrays.asList(Needs.VESSELS).contains(s))
	    return(true);
	if(w.item.contents != null)
	    return(false);
	try {
	    List<ItemInfo> info = w.item.info();
	    return((ItemInfo.find(GItem.NumberInfo.class, info) != null) || (ItemInfo.find(ItemInfo.Contents.class, info) != null));
	} catch(Loading l) {
	    return(true);
	}
    }

    /* The squares of each kind, smallest first. A kind with one that must be left alone is left out. */
    private static Map<String, List<WItem>> read(BotContext ctx, Inventory inv) {
	Map<String, List<WItem>> ret = new LinkedHashMap<>();
	Set<String> out = new HashSet<>();
	for(WItem w : ctx.items(inv)) {
	    String nm = BotContext.itemname(w);
	    if(nm == null)
		continue;
	    if(leave(w, nm))
		out.add(nm);
	    ret.computeIfAbsent(nm, k -> new ArrayList<>()).add(w);
	}
	ret.keySet().removeAll(out);
	for(List<WItem> l : ret.values())
	    l.sort(Comparator.comparingInt(BotContext::units));
	return(ret);
    }

    /*
     * Would combining stacks of these sizes free a square? limit is the most one holds, 0 if not known:
     * then the largest seen counts, and stacks all of that size are worth one try.
     */
    public static boolean gains(int[] sizes, int limit, int largest) {
	if(sizes.length < 2)
	    return(false);
	int total = 0, max = Math.max(1, largest);
	for(int n : sizes) {
	    total += n;
	    max = Math.max(max, n);
	}
	if(limit > 0)
	    max = Math.max(max, limit);
	int need = (total + max - 1) / max;
	return((need < sizes.length) || ((limit <= 0) && (total == max * sizes.length)));
    }

    private static int[] sizes(List<WItem> l) {
	int[] ret = new int[l.size()];
	for(int i = 0; i < ret.length; i++)
	    ret[i] = BotContext.units(l.get(i));
	return(ret);
    }

    private static boolean gains(String nm, List<WItem> l) {
	int[] n = sizes(l);
	synchronized(limits) {
	    for(int s : n)
		seen.merge(nm, s, Math::max);
	    if(misses.getOrDefault(nm, 0) >= 3)
		return(false);
	    return(gains(n, limits.getOrDefault(nm, 0), seen.getOrDefault(nm, 1)));
	}
    }

    /* Does c stand in a Quality seeds area? What is planted from there stays as it was put in. */
    private static boolean planting(BotContext ctx, Gob c) {
	Coord t = BotContext.tileof(c.rc);
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.has(Areas.QSEEDS, null))
		continue;
	    Area tiles = a.tiles(ctx.lc);
	    if((tiles != null) && tiles.contains(t))
		return(true);
	}
	return(false);
    }

    /* Combines what can be combined in container c, open as inv. Returns how many squares that freed. */
    public static int run(BotContext ctx, Gob c, Inventory inv) {
	if(ctx.holding() || planting(ctx, c))
	    return(0);
	Map<String, List<WItem>> all = read(ctx, inv);
	int freed = 0;
	for(String nm : new ArrayList<>(all.keySet())) {
	    if(!gains(nm, all.get(nm)))
		continue;
	    try(Timing.Span t = Timing.begin("combining stacks")) {
		int n = combine(ctx, inv, nm);
		if(n > 0)
		    ctx.note("Combined the loose %s here: %d square(s) freed", Inv.shortname(nm), n);
		freed += Math.max(0, n);
	    }
	    if(ctx.holding())
		break;
	}
	return(freed);
    }

    /* Another kind here the game may take for the same item: only the two stacks picked are joined, never all. */
    private static boolean mixed(BotContext ctx, Inventory inv, String nm) {
	for(WItem w : ctx.items(inv)) {
	    String o = BotContext.itemname(w);
	    if((o == null) || (!o.equals(nm) && ItemKind.sameitem(o, nm)))
		return(true);
	}
	return(false);
    }

    private static int combine(BotContext ctx, Inventory inv, String nm) {
	int first = -1, last = -1;
	for(int guard = 0; guard < 60; guard++) {
	    ctx.check();
	    List<WItem> l = read(ctx, inv).getOrDefault(nm, Collections.emptyList());
	    last = l.size();
	    if(first < 0)
		first = last;
	    if(!gains(nm, l))
		break;
	    int[] before = sizes(l);
	    WItem src = l.get(0), to = l.get(1);
	    int tn = BotContext.units(to);
	    Coord sq = src.c.sub(1, 1).div(Inventory.sqsz);
	    ctx.take(src);
	    if(!ctx.waitfor(ctx::holding, 3000))
		break;
	    ctx.itemact(to, mixed(ctx, inv, nm) ? 0 : (UI.MOD_SHIFT | UI.MOD_CTRL));
	    boolean done = ctx.waitfor(() -> !ctx.holding() || !ctx.items(inv).contains(to) || (BotContext.units(to) != tn), 2500);
	    if(done)
		settle(ctx, inv);
	    /* What didn't fit in a stack goes back to the square it came from. */
	    if(ctx.holding() && !putdown(ctx, inv, sq)) {
		ctx.log("Combining the %s: one is left on the cursor", Inv.shortname(nm));
		break;
	    }
	    l = read(ctx, inv).getOrDefault(nm, Collections.emptyList());
	    int[] after = sizes(l);
	    last = after.length;
	    if(Arrays.equals(before, after)) {
		/* Nothing joined: they are as large as they get. */
		synchronized(limits) {
		    limits.put(nm, seen.getOrDefault(nm, 1));
		    misses.merge(nm, 1, Integer::sum);
		}
		break;
	    }
	    synchronized(limits) {misses.remove(nm);}
	}
	return(first - last);
    }

    private static boolean putdown(BotContext ctx, Inventory inv, Coord sq) {
	ctx.putheld(inv, sq);
	if(ctx.waitfor(() -> !ctx.holding(), 3000)) {
	    settle(ctx, inv);
	    return(true);
	}
	Coord fs = ctx.freeslot(inv);
	if(fs != null) {
	    ctx.putheld(inv, fs);
	    if(ctx.waitfor(() -> !ctx.holding(), 3000)) {
		settle(ctx, inv);
		return(true);
	    }
	}
	return(ctx.putback());
    }

    /* Waits until the stacks stop changing (at most 5 s). */
    private static void settle(BotContext ctx, Inventory inv) {
	long end = System.currentTimeMillis() + 5000, still = System.currentTimeMillis();
	String last = "";
	while(System.currentTimeMillis() < end) {
	    int units = 0, n = 0;
	    for(WItem w : ctx.items(inv)) {
		units += BotContext.units(w);
		n++;
	    }
	    String now = n + "/" + units + "/" + ctx.holding();
	    if(!now.equals(last)) {
		last = now;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 400) {
		break;
	    }
	    ctx.sleep(100);
	}
    }
}
