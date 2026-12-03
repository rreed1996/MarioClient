package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/**
 * Putting items into stockpiles inside an area, the way the owner
 * described (see CLAUDE.md, "Stockpiles"):
 *
 *  - Existing piles in the area are filled first. A pile only takes the
 *    item it already holds, which its window shows, so each pile is
 *    opened and checked before anything goes in.
 *  - Bulk: hold one of the items and Shift+Ctrl+right-click the pile; the
 *    game moves every item of exactly that kind in until the pile is full
 *    (plain Shift would also move other kinds a shared pile accepts).
 *  - Quality: with the pile's window open, drop the items in one at a
 *    time, lowest quality first, only as many as fit.
 *  - When no pile has room, a new one is started: hold the item, right-click
 *    an unplowed tile of the area to get the placement ghost, and place it
 *    (with Shift+Ctrl in bulk mode, which fills it at once with that one
 *    kind). New piles are packed tightly: the ghost's footprint goes at the
 *    first spot from the area's top-left corner where it fits beside every
 *    other object's footprint (Packing), so the area fills edge to edge.
 *
 * Nothing is ever item-acted onto plowed ground, and new piles never cover
 * it: right-clicking plowed ground with a plantable item would plant it.
 */
public class Stockpiles {
    public static final String[] PILES = {"stockpile"};

    private final BotContext ctx;
    private final Area a;
    private final boolean quality;
    private final Set<Long> skip = new HashSet<>();
    /* Spots where placing a pile failed this run. */
    private final List<Packing.Box> badspots = new ArrayList<>();

    public Stockpiles(BotContext ctx, Area a, boolean quality) {
	this.ctx = ctx;
	this.a = a;
	this.quality = quality;
    }

    private List<WItem> todo(Predicate<WItem> what) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(what.test(w))
		ret.add(w);
	}
	if(quality)
	    ret.sort(Comparator.comparingDouble(BotContext::q));
	return(ret);
    }

    /**
     * Puts the matching main-inventory items into stockpiles in the area
     * (where the player already is). Returns how many are left over.
     */
    public int store(Predicate<WItem> what) {
	int fails = 0;
	while(true) {
	    ctx.check();
	    List<WItem> todo = todo(what);
	    if(todo.isEmpty())
		return(0);
	    if(fails > 4) {
		ctx.log("Stockpiles: giving up after repeated failures");
		return(todo.size());
	    }
	    List<Gob> piles = ctx.gobs(BotContext.inarea(a).and(BotContext.named(PILES)).and(g -> !skip.contains(g.id)));
	    Gob p = ctx.nearest(piles);
	    if(p != null) {
		if(!fill(p, todo))
		    skip.add(p.id);
		continue;
	    }
	    if(!newpile(todo.get(0)))
		fails++;
	}
    }

    /** Waits for the pile window to open and know its contents; null if it doesn't. */
    private ISBox openwnd(Gob p) {
	ctx.rclick(p);
	if(!ctx.waitfor(() -> {ISBox b = ctx.pilewnd(); return((b != null) && (b.capacity > 0));}, 5000))
	    return(null);
	return(ctx.pilewnd());
    }

    private static String shortname(String res) {
	return((res == null) ? "something unknown" : res.substring(res.lastIndexOf('/') + 1));
    }

    private static String resname(ISBox b) {
	try {
	    return(b.itemres().get().name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /**
     * Fills pile p with items of its kind, the way the owner does it by
     * hand: hold the item and right-click the pile. Items stack (e.g. three
     * intestines in one), and a right-click puts in one item and leaves the
     * rest of the stack on the cursor, so success is judged by the pile's
     * own count (its window stays open meanwhile), not by an empty cursor.
     *
     * One right-click first as a test: a pile only takes its own kind,
     * which also settles shared piles like entrails and intestines. Then,
     * in bulk, Shift+Ctrl+right-click moves every item of exactly that
     * kind; in quality mode, one right-click per item, lowest quality
     * first, until the pile stops counting up (full). Whatever is left on
     * the cursor goes back where it came from. False if the pile took
     * nothing (wrong kind, full, unreachable).
     */
    private boolean fill(Gob p, List<WItem> todo) {
	if(ctx.holding())
	    putback();
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x)) {
	    ctx.log("Stockpiles: can't get next to the pile at %s", p.rc);
	    return(false);
	}
	ISBox box = openwnd(p);
	if(box == null) {
	    ctx.log("Stockpiles: the pile at %s didn't open", p.rc);
	    return(false);
	}
	ctx.waitfor(() -> resname(box) != null, 2000);
	String kind = resname(box);
	if((box.capacity > 0) && (box.capacity - box.count <= 0)) {
	    ctx.closewindow(box);
	    return(false);
	}
	int start = box.count;
	/* Test with an item of the pile's kind if we have one, else the first. */
	WItem first = todo.get(0);
	for(WItem w : todo) {
	    if((kind != null) && kind.equals(BotContext.itemname(w))) {
		first = w;
		break;
	    }
	}
	String tn = BotContext.itemname(first);
	ctx.take(first);
	if(!ctx.waitfor(ctx::holding, 3000)) {
	    ctx.closewindow(box);
	    return(false);
	}
	if(!putone(p, box)) {
	    putback();
	    ctx.log("Stockpiles: the pile at %s won't take %s (it holds %s, or it's full); leaving it",
		    p.rc, shortname(tn), shortname(kind));
	    ctx.closewindow(box);
	    return(false);
	}
	if(quality) {
	    /* One at a time: the rest of the held stack, then the other items, lowest quality first. */
	    boolean full = false;
	    while(ctx.holding() && !(full = !putone(p, box)))
		ctx.check();
	    if(!full) {
		List<WItem> mine = new ArrayList<>();
		for(WItem w : ctx.items(ctx.maininv())) {
		    if((tn != null) && tn.equals(BotContext.itemname(w)))
			mine.add(w);
		}
		mine.sort(Comparator.comparingDouble(BotContext::q));
		for(WItem w : mine) {
		    if(full)
			break;
		    ctx.check();
		    ctx.take(w);
		    if(!ctx.waitfor(ctx::holding, 3000))
			break;
		    while(ctx.holding() && !(full = !putone(p, box)))
			ctx.check();
		}
	    }
	} else {
	    /* Bulk: Shift+Ctrl+right-click with one held moves in all of exactly this kind. */
	    if(!ctx.holding()) {
		for(WItem w : ctx.items(ctx.maininv())) {
		    if((tn != null) && tn.equals(BotContext.itemname(w))) {
			ctx.take(w);
			ctx.waitfor(ctx::holding, 3000);
			break;
		    }
		}
	    }
	    if(ctx.holding()) {
		ctx.itemactgob(p, UI.MOD_SHIFT | UI.MOD_CTRL);
		settle(box, 8000);
	    }
	}
	if(ctx.holding())
	    putback();
	int added = box.count - start;
	ctx.closewindow(box);
	ctx.sleep(300);
	return(added > 0);
    }

    /** Right-clicks the pile with the held item; true if the pile's count went up. */
    private boolean putone(Gob p, ISBox box) {
	int c = box.count;
	ctx.itemactgob(p, 0);
	return(ctx.waitfor(() -> box.count > c, 4000));
    }

    /** Waits until the pile's count has stopped changing for a second (or timeout ms). */
    private void settle(ISBox box, long timeout) {
	long end = System.currentTimeMillis() + timeout;
	int last = box.count;
	long still = System.currentTimeMillis();
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(200);
	    if(box.count != last) {
		last = box.count;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still > 1000) {
		return;
	    }
	}
    }

    /**
     * Walks to a place right beside box at (where a new pile goes), on a
     * side the player can reach and stand on: outside the pile's footprint
     * by the player's own half-size plus a margin, and not inside any other
     * object's footprint. Sides nearest the player are tried first. True
     * once standing there, clear of the spot.
     */
    private boolean standby(Packing.Box at, List<Packing.Box> taken) {
	double half = GobBox.PLAYERHALF + 1.5;
	double cx = (at.x1 + at.x2) / 2, cy = (at.y1 + at.y2) / 2;
	List<Coord2d> cands = new ArrayList<>();
	for(int dx = -1; dx <= 1; dx++) {
	    for(int dy = -1; dy <= 1; dy++) {
		if((dx == 0) && (dy == 0))
		    continue;
		double x = (dx < 0) ? (at.x1 - half) : (dx > 0) ? (at.x2 + half) : cx;
		double y = (dy < 0) ? (at.y1 - half) : (dy > 0) ? (at.y2 + half) : cy;
		cands.add(Coord2d.of(x, y));
	    }
	}
	Coord2d me = ctx.mypos();
	if(me != null)
	    cands.sort(Comparator.comparingDouble(c -> c.dist(me)));
	int tries = 0;
	for(Coord2d c : cands) {
	    Packing.Box mine = new Packing.Box(c.x - GobBox.PLAYERHALF, c.y - GobBox.PLAYERHALF, c.x + GobBox.PLAYERHALF, c.y + GobBox.PLAYERHALF);
	    boolean blocked = false;
	    for(Packing.Box t : taken) {
		if(overlaps(mine, t)) {
		    blocked = true;
		    break;
		}
	    }
	    if(blocked)
		continue;
	    if(tries++ >= 3)
		break;
	    if(!ctx.walk(c, MCache.tilesz.x * 0.3))
		continue;
	    Coord2d now = ctx.mypos();
	    if((now != null) && !overlaps(new Packing.Box(now.x - GobBox.PLAYERHALF, now.y - GobBox.PLAYERHALF,
							   now.x + GobBox.PLAYERHALF, now.y + GobBox.PLAYERHALF), at))
		return(true);
	}
	return(false);
    }

    private static boolean overlaps(Packing.Box a, Packing.Box b) {
	return((a.x1 < b.x2) && (b.x1 < a.x2) && (a.y1 < b.y2) && (b.y1 < a.y2));
    }

    /** An unplowed tile of the area, nearest the player: where the placement is started. */
    private Coord2d starttile() {
	Coord2d here = ctx.mypos(), best = null;
	double bd = Double.MAX_VALUE;
	for(int y = a.ul.y; y < a.br.y; y++) {
	    for(int x = a.ul.x; x < a.br.x; x++) {
		Coord tc = Coord.of(x, y);
		if(ctx.plowed(tc))
		    continue;
		Coord2d c = BotContext.tilecenter(tc);
		double d = (here == null) ? 0 : here.dist(c);
		if(d < bd) {
		    bd = d;
		    best = c;
		}
	    }
	}
	return(best);
    }

    /* Footprint assumed for a pile whose ghost has no collision shape. */
    private static final Packing.Box DEFPILE = new Packing.Box(-5, -5, 5, 5);

    /**
     * Starts a new pile with item w, packed tightly: hold the item and
     * right-click an unplowed tile of the area to get the placement ghost,
     * read the ghost's footprint, find the first spot from the area's
     * top-left corner where it fits next to everything already there
     * (Packing), walk there and place it. False if it couldn't.
     */
    private boolean newpile(WItem w) {
	if(ctx.holding())
	    putback();
	Coord2d start = starttile();
	if(start == null) {
	    ctx.log("Stockpiles: no unplowed ground in the area for a new pile");
	    return(false);
	}
	ctx.take(w);
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(false);
	/* Last check right before the right-click: never on plowed ground. */
	if(ctx.plowed(BotContext.tileof(start))) {
	    putback();
	    return(false);
	}
	ctx.itemactmap(start, 0);
	if(!ctx.waitfor(ctx::placing, 4000)) {
	    /* This item can't be stockpiled (or not here). */
	    ctx.log("Stockpiles: %s can't be stockpiled here", BotContext.itemname(w));
	    putback();
	    return(false);
	}
	Packing.Box fp = ctx.placingfootprint();
	if(fp == null)
	    fp = DEFPILE;
	Packing.Box area = new Packing.Box(a.ul.x * MCache.tilesz.x, a.ul.y * MCache.tilesz.y,
					   a.br.x * MCache.tilesz.x, a.br.y * MCache.tilesz.y);
	List<Packing.Box> taken = new ArrayList<>(ctx.footprints(a, 30));
	taken.addAll(badspots);
	Coord2d spot = Packing.find(area, fp, taken, ctx::plowed);
	if(spot == null) {
	    ctx.log("Stockpiles: no room left in the area for another pile");
	    ctx.cancelplace();
	    ctx.sleep(300);
	    putback();
	    return(false);
	}
	/*
	 * Stand beside the spot, not on it (the player would block the pile),
	 * at a reachable place clear of everything else, with the ghost still
	 * up (as Nurgling does); then place it.
	 */
	Packing.Box at = new Packing.Box(spot.x + fp.x1, spot.y + fp.y1, spot.x + fp.x2, spot.y + fp.y2);
	if(!standby(at, taken)) {
	    ctx.log("Stockpiles: can't get to a place beside %s to put the pile down; trying another spot", spot);
	    badspots.add(at);
	    ctx.cancelplace();
	    ctx.sleep(300);
	    putback();
	    return(false);
	}
	ctx.place(spot, quality ? 0 : (UI.MOD_SHIFT | UI.MOD_CTRL));
	boolean made = ctx.waitfor(() -> !ctx.gobs(BotContext.named(PILES).and(g -> g.rc.dist(spot) < MCache.tilesz.x)).isEmpty(), 6000);
	ctx.waitfor(() -> !ctx.holding(), 3000);
	if(ctx.holding())
	    putback();
	ISBox box = ctx.pilewnd();
	if(box != null)
	    ctx.closewindow(box);
	if(!made) {
	    /* Don't try that exact spot again this run. */
	    badspots.add(new Packing.Box(spot.x + fp.x1, spot.y + fp.y1, spot.x + fp.x2, spot.y + fp.y2));
	}
	if(!made)
	    ctx.log("Stockpiles: the pile at %s was not placed", spot);
	return(made);
    }

    /** Puts whatever is on the cursor back into the main inventory, in the slot it came from. */
    private void putback() {
	ctx.putback();
    }
}
