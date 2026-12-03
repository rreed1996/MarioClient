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
 *  - When no pile has room, a new one is started: hold the item,
 *    right-click a free tile of the area to get the placement ghost, and
 *    place it (with Shift+Ctrl in bulk mode, which fills it at once with
 *    that one kind).
 *
 * New piles only ever go on free tiles that are not plowed: right-clicking
 * plowed ground with a plantable item would plant it instead.
 */
public class Stockpiles {
    public static final String[] PILES = {"stockpile"};

    private final BotContext ctx;
    private final Area a;
    private final boolean quality;
    private final Set<Long> skip = new HashSet<>();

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
	List<WItem> mine = new ArrayList<>();
	for(WItem w : todo) {
	    if((kind != null) && kind.equals(BotContext.itemname(w)))
		mine.add(w);
	}
	int free = box.capacity - box.count;
	if(mine.isEmpty() || (free <= 0)) {
	    ctx.closewindow(box);
	    return(false);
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

    /** A free tile in the area for a new pile: not plowed, nothing standing on or next to it. */
    private Coord2d freespot() {
	Gob me = ctx.player();
	List<Gob> near = ctx.gobs(g -> (me == null) || (g.id != me.id));
	Coord2d best = null;
	double bd = Double.MAX_VALUE;
	Coord2d here = ctx.mypos();
	for(int y = a.ul.y; y < a.br.y; y++) {
	    for(int x = a.ul.x; x < a.br.x; x++) {
		Coord tc = Coord.of(x, y);
		if(ctx.plowed(tc))
		    continue;
		Coord2d c = BotContext.tilecenter(tc);
		boolean blocked = false;
		for(Gob g : near) {
		    if(g.rc.dist(c) < MCache.tilesz.x * 1.2) {
			blocked = true;
			break;
		    }
		}
		if(blocked)
		    continue;
		double d = (here == null) ? 0 : here.dist(c);
		if(d < bd) {
		    bd = d;
		    best = c;
		}
	    }
	}
	return(best);
    }

    /** Starts a new pile with item w. False if it couldn't. */
    private boolean newpile(WItem w) {
	if(ctx.holding())
	    putback();
	Coord2d spot = freespot();
	if(spot == null) {
	    ctx.log("Stockpiles: no free unplowed tile left in the area for a new pile");
	    return(false);
	}
	if(!ctx.walk(spot, 1.5 * MCache.tilesz.x))
	    return(false);
	ctx.take(w);
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(false);
	/* Last check right before the right-click: never on plowed ground. */
	if(ctx.plowed(BotContext.tileof(spot))) {
	    putback();
	    return(false);
	}
	ctx.itemactmap(spot, 0);
	if(!ctx.waitfor(ctx::placing, 4000)) {
	    /* This item can't be stockpiled (or not here). */
	    ctx.log("Stockpiles: %s can't be stockpiled here", BotContext.itemname(w));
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
	return(made);
    }

    /** Puts whatever is on the cursor back into the main inventory. */
    private void putback() {
	Coord sc = ctx.freeslot(ctx.maininv());
	if(sc != null) {
	    ctx.putheld(ctx.maininv(), sc);
	    ctx.waitfor(() -> !ctx.holding(), 3000);
	}
    }
}
