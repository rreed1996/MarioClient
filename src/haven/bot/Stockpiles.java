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

    /** Fills pile p with items of its kind. False if it took nothing (wrong kind, full or unreachable). */
    private boolean fill(Gob p, List<WItem> todo) {
	if(ctx.holding())
	    putback();
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x))
	    return(false);
	ISBox box = openwnd(p);
	if(box == null)
	    return(false);
	ctx.waitfor(() -> resname(box) != null, 3000);
	String kind = resname(box);
	int free = box.capacity - box.count;
	if(free <= 0) {
	    ctx.closewindow(box);
	    return(false);
	}
	List<WItem> mine = new ArrayList<>();
	for(WItem w : todo) {
	    if((kind != null) && kind.equals(BotContext.itemname(w)))
		mine.add(w);
	}
	if(mine.isEmpty()) {
	    /*
	     * The pile window may name its contents differently from our items
	     * (shared piles such as entrails and intestines, for one), so rather
	     * than give up on the pile, offer it one item: if it takes it, this
	     * pile is for that kind of item.
	     */
	    WItem t = todo.get(0);
	    String tn = BotContext.itemname(t);
	    int before = ctx.items(ctx.maininv()).size();
	    ctx.take(t);
	    if(ctx.waitfor(ctx::holding, 3000)) {
		synchronized(ctx.ui) {box.wdgmsg("drop");}
		ctx.waitfor(() -> !ctx.holding(), 3000);
	    }
	    if(ctx.holding() || (ctx.items(ctx.maininv()).size() >= before)) {
		putback();
		ctx.log("Stockpiles: the pile at %s holds %s, not %s; leaving it", p.rc, shortname(kind), shortname(tn));
		ctx.closewindow(box);
		return(false);
	    }
	    free--;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if((tn != null) && tn.equals(BotContext.itemname(w)))
		    mine.add(w);
	    }
	    if(quality)
		mine.sort(Comparator.comparingDouble(BotContext::q));
	    if(mine.isEmpty() || (free <= 0)) {
		ctx.closewindow(box);
		return(true);
	    }
	}
	int before = ctx.items(ctx.maininv()).size();
	if(quality) {
	    /* One at a time, lowest quality first, only as many as fit. */
	    for(int i = 0; (i < mine.size()) && (i < free); i++) {
		ctx.check();
		ctx.take(mine.get(i));
		if(!ctx.waitfor(ctx::holding, 3000))
		    break;
		synchronized(ctx.ui) {box.wdgmsg("drop");}
		if(!ctx.waitfor(() -> !ctx.holding(), 3000)) {
		    putback();
		    break;
		}
	    }
	} else {
	    /* Bulk: Shift+Ctrl+right-click with one held moves in every item of exactly this kind (plain Shift would also move other kinds a shared pile takes, e.g. entrails with intestines). */
	    ctx.take(mine.get(0));
	    if(ctx.waitfor(ctx::holding, 3000)) {
		ctx.itemactgob(p, UI.MOD_SHIFT | UI.MOD_CTRL);
		ctx.waitfor(() -> !ctx.holding(), 5000);
		ctx.sleep(600);
		if(ctx.holding())
		    putback();
	    }
	}
	ctx.closewindow(box);
	ctx.sleep(300);
	return(ctx.items(ctx.maininv()).size() < before);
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
	/* Walk next to the spot with the ghost still up (as Nurgling does), then place it. */
	ctx.walk(spot, 2 * MCache.tilesz.x);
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
