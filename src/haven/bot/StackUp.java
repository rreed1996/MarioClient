package haven.bot;

import haven.*;
import java.nio.file.*;
import java.util.*;

/*
 * Combines the loose items and part stacks in an open inventory into as few squares as the game
 * allows. Items in a stack keep their own quality. Seeds are left alone: their amounts average.
 * File stacksizes.txt: item<TAB>most a stack of it holds (1: doesn't stack).
 */
public class StackUp {
    public static final String FILE = "stacksizes.txt";
    /* The most a stack of each item holds, once an attempt showed it (1: doesn't stack). As in the file. */
    private static final Map<String, Integer> limits = new HashMap<>();
    private static long stamp = -1;

    /* The file's lines as item -> size. Lines that don't read are left out. */
    public static Map<String, Integer> parse(List<String> lines) {
	Map<String, Integer> ret = new TreeMap<>();
	for(String ln : lines) {
	    String[] p = ln.split("\t");
	    if(p.length < 2)
		continue;
	    try {
		int n = Integer.parseInt(p[1].trim());
		if(!p[0].isEmpty() && (n > 0))
		    ret.put(p[0], n);
	    } catch(NumberFormatException e) {
	    }
	}
	return(ret);
    }

    private static long filetime() {
	try {
	    return(Files.getLastModifiedTime(Store.dir().resolve(FILE)).toMillis());
	} catch(Exception e) {
	    return(0);
	}
    }

    /* Reads the file again when it changed: every client on the computer writes what it learns there. */
    private static void load() {
	long t = filetime();
	if(t == stamp)
	    return;
	stamp = t;
	limits.clear();
	limits.putAll(parse(Store.read(FILE)));
    }

    /* Sets (n > 0) or forgets an item's size, in the file too. */
    private static void learn(String nm, int n) {
	synchronized(limits) {
	    load();
	    if(n > 0)
		limits.put(nm, n);
	    else
		limits.remove(nm);
	    List<String> out = new ArrayList<>();
	    for(Map.Entry<String, Integer> e : new TreeMap<>(limits).entrySet())
		out.add(e.getKey() + "\t" + e.getValue());
	    Store.write(FILE, out);
	    stamp = filetime();
	}
    }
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
	    load();
	    for(int s : n)
		seen.merge(nm, s, Math::max);
	    /* A larger stack than the size remembered: that size was wrong, and is learned again. */
	    int lim = limits.getOrDefault(nm, 0);
	    if((lim > 0) && (seen.get(nm) > lim)) {
		learn(nm, 0);
		lim = 0;
	    }
	    if(misses.getOrDefault(nm, 0) >= 3)
		return(false);
	    return(gains(n, lim, seen.getOrDefault(nm, 1)));
	}
    }

    /* Combines what can be combined in inv. Returns how many squares that freed. */
    public static int run(BotContext ctx, Inventory inv) {
	if(ctx.holding())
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
		int most;
		synchronized(limits) {
		    most = seen.getOrDefault(nm, 1);
		    learn(nm, most);
		    misses.merge(nm, 1, Integer::sum);
		}
		ctx.note((most > 1) ? "A stack of %s holds %d at most; remembered, not tried again" : "%s doesn't stack; remembered, not tried again", Inv.shortname(nm), most);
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
