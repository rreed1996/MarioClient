package haven.bot;

import haven.*;
import java.util.*;

/**
 * Sorts one inventory (owner's design, 2026-12-03; the Sort button on
 * inventory windows): one-square items and stacks grouped by name, best
 * quality first, filled from the top-left; bigger items stay where they
 * are. An item is moved by taking it and dropping it on its square; what
 * was there comes onto the cursor (owner's garlic recording) and goes to
 * the square the first one left.
 *
 * First step only (owner, 2026-12-05): whole items and whole stacks are
 * sorted, a stack by its average quality. Moving single items between
 * stacks, so the first stack holds the best, comes after this is seen
 * working. Dropping a held pile on another pile's square (a left click) swaps
 * them and never merges (owner, 2026-12-05: only a right-click with a held
 * pile merges), so quality seed piles are safe to sort; the layout is
 * still read again after every move.
 */
public class InvSort {
    private static class It {
	final WItem w;
	final Coord pos;
	final String name, kind, key;
	final double q;
	final int units;

	It(WItem w) {
	    this.w = w;
	    this.pos = w.c.sub(1, 1).div(Inventory.sqsz);
	    this.name = name(w);
	    this.kind = kind(w);
	    this.q = BotContext.q(w);
	    this.units = BotContext.units(w);
	    this.key = kind + "|" + Math.round(q * 10) + "|" + units;
	}
    }

    /** The name shown in the item's tooltip, else its resource name. Throws Loading until known. */
    public static String name(WItem w) {
	ItemInfo.Name n = ItemInfo.find(ItemInfo.Name.class, w.item.info());
	if((n != null) && (n.str != null) && (n.str.text != null))
	    return(n.str.text);
	return(w.item.resource().name);
    }

    /**
     * What kind of item w is, for grouping: the resource of the item (of the
     * items inside, for a stack). Not the tooltip name: a seed pile's says
     * its amount ("18 seeds of Lettuce"), so piles of one seed sorted by
     * their amounts and never grouped (seen in the swill run, 2026-12-05).
     * Throws Loading until known.
     */
    public static String kind(WItem w) {
	return(BotContext.single(w).resource().name);
    }

    private static final Comparator<It> order = (a, b) -> {
	int c = a.kind.compareToIgnoreCase(b.kind);
	if(c != 0)
	    return(c);
	c = Double.compare(b.q, a.q);
	if(c != 0)
	    return(c);
	return(Integer.compare(b.units, a.units));
    };

    /** Starts sorting inv (from its Sort button). */
    public static void start(GameUI gui, Inventory inv) {
	BotManager.get(gui).quick("Sort", ctx -> {
		int moves = run(ctx, inv);
		if(moves >= 0)
		    gui.ui.msg((moves == 0) ? "Already sorted." : ("Sorted (" + moves + " moved)."));
	    });
    }

    private static GItem held(BotContext ctx) {
	WItem v = ctx.gui.vhand;
	return((v == null) ? null : v.item);
    }

    /* The cursor's item is settled: what the game says is held is what is shown held. */
    private static boolean settled(BotContext ctx) {
	return(ctx.holding() == (held(ctx) != null));
    }

    /** Sorts inv; returns the number of items moved, or -1 if it had to give up. */
    public static int run(BotContext ctx, Inventory inv) {
	if(ctx.holding()) {
	    ctx.gui.ui.msg("Sort: put down the item on the cursor first.");
	    return(-1);
	}
	int moves = 0;
	for(int guard = 0; guard < 400; guard++) {
	    ctx.check();
	    if((inv.parent == null) || (inv.isz == null))
		return(moves);
	    /* The layout now: one-square items, and the squares they may use. */
	    List<It> singles = new ArrayList<>();
	    boolean[][] taken = new boolean[inv.isz.x][inv.isz.y];
	    boolean ready = ctx.waitfor(() -> {
		    singles.clear();
		    for(boolean[] col : taken)
			Arrays.fill(col, false);
		    synchronized(ctx.ui) {
			for(WItem w : ctx.items(inv)) {
			    Coord sz = BotContext.itemsize(w);
			    Coord p = w.c.sub(1, 1).div(Inventory.sqsz);
			    if((sz.x == 1) && (sz.y == 1)) {
				singles.add(new It(w));
			    } else {
				for(int x = p.x; (x < p.x + sz.x) && (x < inv.isz.x); x++) {
				    for(int y = p.y; (y < p.y + sz.y) && (y < inv.isz.y); y++)
					taken[x][y] = true;
				}
			    }
			}
		    }
		    return(true);
		}, 5000);
	    if(!ready) {
		ctx.gui.ui.msg("Sort: the items' names did not load.");
		return(-1);
	    }
	    List<Coord> squares = new ArrayList<>();
	    for(int y = 0; y < inv.isz.y; y++) {
		for(int x = 0; x < inv.isz.x; x++) {
		    boolean masked = (inv.sqmask != null) && inv.sqmask[(y * inv.isz.x) + x];
		    if(!masked && !taken[x][y])
			squares.add(Coord.of(x, y));
		}
	    }
	    List<It> sorted = new ArrayList<>(singles);
	    sorted.sort(order);
	    Map<Coord, It> at = new HashMap<>();
	    for(It it : singles)
		at.put(it.pos, it);
	    /* The first square that doesn't hold what belongs there. */
	    int n = Math.min(sorted.size(), squares.size());
	    int i = 0;
	    for(; i < n; i++) {
		It cur = at.get(squares.get(i));
		if((cur == null) || !cur.key.equals(sorted.get(i).key))
		    break;
	    }
	    if(i >= n)
		return(moves);
	    /* An item of the wanted kind that is not already in place before it. */
	    String want = sorted.get(i).key;
	    Set<Coord> done = new HashSet<>(squares.subList(0, i));
	    It src = null;
	    for(It it : singles) {
		if(it.key.equals(want) && !done.contains(it.pos)) {
		    src = it;
		    break;
		}
	    }
	    if(src == null)
		return(moves);
	    Coord from = src.pos, to = squares.get(i);
	    ctx.note("Sorting: %s to square %d,%d", src.name, to.x + 1, to.y + 1);
	    ctx.take(src.w);
	    if(!ctx.waitfor(() -> ctx.holding() && (held(ctx) != null), 3000)) {
		ctx.gui.ui.msg("Sort: could not pick up " + src.name + ".");
		return(-1);
	    }
	    GItem h = held(ctx);
	    ctx.putheld(inv, to);
	    if(!ctx.waitfor(() -> settled(ctx) && (held(ctx) != h), 3000)) {
		/* It would not go there: back where it came from. */
		ctx.putheld(inv, from);
		ctx.waitfor(() -> !ctx.holding(), 3000);
		ctx.gui.ui.msg("Sort: " + src.name + " would not go into its square; stopped.");
		return(-1);
	    }
	    moves++;
	    if(ctx.holding()) {
		/* What was in that square is on the cursor now: into the square just left. */
		ctx.putheld(inv, from);
		if(!ctx.waitfor(() -> settled(ctx) && !ctx.holding(), 3000)) {
		    Coord fs = ctx.freeslot(inv);
		    if(fs != null) {
			ctx.putheld(inv, fs);
			ctx.waitfor(() -> !ctx.holding(), 3000);
		    }
		    if(ctx.holding()) {
			ctx.gui.ui.msg("Sort: an item is left on the cursor; stopped.");
			return(-1);
		    }
		}
	    }
	    ctx.sleep(60);
	}
	return(moves);
    }
}
