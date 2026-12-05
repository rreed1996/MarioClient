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
    /* Set once a new pile was found not to fit: no more attempts this run. */
    private boolean noroom = false;
    private boolean fullnoted = false;
    /* Calibration: place new piles with just the held item, whatever the kind. */
    private boolean one = false;
    /* The last ghost footprint seen per item, to check for room before making a ghost. */
    private static final Map<String, Packing.Box> lastfp = new HashMap<>();

    public Stockpiles(BotContext ctx, Area a, boolean quality) {
	this.ctx = ctx;
	this.a = a;
	this.quality = quality;
    }

    /**
     * Calibration: places a new pile holding only item w (one item, not
     * Shift+Ctrl) on free ground in this area, opens it to record its look
     * as the kind's "empty" one, and returns it; null if it couldn't.
     */
    public Gob placeone(WItem w) {
	Set<Long> before = new HashSet<>();
	for(Gob g : ctx.gobs(BotContext.named(PILES)))
	    before.add(g.id);
	one = true;
	try {
	    for(int i = 0; (i < 3) && !noroom; i++) {
		if(newpile(w)) {
		    for(Gob g : ctx.gobs(BotContext.named(PILES))) {
			if(!before.contains(g.id))
			    return(g);
		    }
		    return(null);
		}
		/* The item went back to the inventory: take it again. */
		String kn = BotContext.itemname(w);
		w = null;
		for(WItem o : ctx.items(ctx.maininv())) {
		    if((kn != null) && kn.equals(BotContext.itemname(o))) {
			w = o;
			break;
		    }
		}
		if(w == null)
		    return(null);
	    }
	    return(null);
	} finally {
	    one = false;
	}
    }

    /**
     * Takes one item out of pile g (player next to it) through its window
     * ("xfer2 -1"). Returns the item's resource name, or null if nothing
     * came out.
     */
    public static String takeone(BotContext ctx, Gob g) {
	if(ctx.holding())
	    ctx.putback();
	ISBox old = ctx.pilewnd();
	if(old != null) {
	    ctx.closewindow(old);
	    ctx.sleep(300);
	}
	ctx.rclick(g);
	if(!ctx.waitfor(() -> {ISBox b = ctx.pilewnd(); return((b != null) && (b != old) && (b.capacity > 0));}, 6000)) {
	    ctx.log("Stockpiles: the pile at %s didn't open to take an item out", g.rc);
	    return(null);
	}
	ISBox b = ctx.pilewnd();
	/* The item is told by what newly appears in the inventory, not by the
	 * window's icon: a shared pile (e.g. trash) shows its own icon while
	 * what comes out is entrails or intestines. */
	Set<WItem> before = new HashSet<>(ctx.items(ctx.maininv()));
	synchronized(ctx.ui) {b.wdgmsg("xfer2", -1, 1);}
	WItem[] got = {null};
	ctx.waitfor(() -> {
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(!before.contains(w)) {
			got[0] = w;
			return(true);
		    }
		}
		return(false);
	    }, 3000);
	if(ctx.pilewnd() == b)
	    ctx.closewindow(b);
	ctx.sleep(300);
	if(got[0] == null)
	    return(null);
	ctx.waitfor(() -> BotContext.itemname(got[0]) != null, 1500);
	return(BotContext.itemname(got[0]));
    }

    /** Puts one item of the pile's kind from the inventory into pile g (player next to it) through its window. */
    public static boolean putone(BotContext ctx, Gob g, String item) {
	if(ctx.holding())
	    ctx.putback();
	/* A window still up from another pile (e.g. the one-item pile that
	 * just vanished) must not be mistaken for this one's: close it and
	 * wait for a new window. */
	ISBox old = ctx.pilewnd();
	if(old != null) {
	    ctx.closewindow(old);
	    ctx.sleep(300);
	}
	ctx.rclick(g);
	if(!ctx.waitfor(() -> {ISBox b = ctx.pilewnd(); return((b != null) && (b != old) && (b.capacity > 0));}, 6000)) {
	    ctx.log("Stockpiles: the pile at %s didn't open to take the item back", g.rc);
	    return(false);
	}
	ISBox b = ctx.pilewnd();
	int c = b.count;
	synchronized(ctx.ui) {b.wdgmsg("xfer2", 1, UI.MOD_SHIFT);}
	boolean ok = ctx.waitfor(() -> b.count > c, 2500);
	if(!ok && (item != null)) {
	    /* Second way: hold the item and drop it on the pile's window. */
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(item.equals(BotContext.itemname(w))) {
		    ctx.take(w);
		    if(ctx.waitfor(ctx::holding, 2000)) {
			synchronized(ctx.ui) {b.wdgmsg("drop");}
			ok = ctx.waitfor(() -> b.count > c, 2500);
		    }
		    if(ctx.holding())
			ctx.putback();
		    break;
		}
	    }
	}
	if(!ok)
	    ctx.log("Stockpiles: the pile at %s (%d/%d) didn't take the item back", g.rc, c, b.capacity);
	if(ctx.pilewnd() == b)
	    ctx.closewindow(b);
	ctx.sleep(300);
	return(ok);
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
	this.what = what;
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
	    if(!fullnoted) {
		fullnoted = true;
		List<Gob> fulls = ctx.gobs(BotContext.inarea(a).and(BotContext.named(PILES)).and(FullLooks::looksfull));
		if(!fulls.isEmpty())
		    ctx.note("Skipping %d pile(s) that look full without walking over", fulls.size());
	    }
	    /* Piles that look full (calibrated, see FullLooks) are skipped without
	     * walking over; after a game update, run the calibrate bot. */
	    List<Gob> piles = ctx.gobs(BotContext.inarea(a).and(BotContext.named(PILES)).and(g -> !skip.contains(g.id) && !FullLooks.looksfull(g)).and(ctx::usable));
	    Gob p = ctx.nearest(piles);
	    if(p != null) {
		if(!fill(p, todo))
		    skip.add(p.id);
		continue;
	    }
	    if(noroom) {
		/* Deterministic: retrying won't make room. */
		return(todo.size());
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
     * Fills pile p with items of its kind through the pile's own window, as
     * Nurgling does: open it, then move items in with the window's commands,
     * judging every move by the window's count (items stack, e.g. three
     * intestines in one, so the cursor says little):
     *  - bulk: the window's "move one in" (xfer2, like Shift+scrolling over
     *    it), one item per command, as many as fit;
     *  - quality: hold one item at a time, lowest quality first, and drop
     *    it on the window.
     * If the window's commands move nothing, the owner's way is tried once
     * (hold the item and right-click the pile). A pile only takes its own
     * kind, so a first move that doesn't count means "not this pile".
     * False if the pile took nothing (wrong kind, full, unreachable).
     */
    private boolean fill(Gob p, List<WItem> todo) {
	if(ctx.holding())
	    putback();
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x)) {
	    ctx.log("Stockpiles: can't get next to the pile at %s", p.rc);
	    return(false);
	}
	/* Its look before we touch it, to learn what full and not-full look like. */
	String prn = BotContext.resname(p);
	long pmk = BotContext.marker(p);
	ctx.note("Filling the pile at %s (marker %d)", p.rc, pmk);
	if(!quality && quickfill(p, todo, prn, pmk))
	    return(true);
	ISBox box = openwnd(p);
	if(box == null) {
	    ctx.log("Stockpiles: the pile at %s didn't open", p.rc);
	    return(false);
	}
	ctx.waitfor(() -> resname(box) != null, 2000);
	String kind = resname(box);
	int start = box.count;
	if(box.capacity > 0) {
	    if(box.count >= box.capacity) {
		FullLooks.learnfull(prn, pmk);
		FullLooks.sawfull(p);
	    } else {
		FullLooks.learnpart(prn, pmk);
		FullLooks.sawroom(p);
	    }
	}
	if((box.capacity > 0) && (box.capacity - box.count <= 0)) {
	    ctx.closewindow(box);
	    return(false);
	}
	/* Which of our items go here: the pile's kind if we have it, else try the first. */
	String tn = null;
	for(WItem w : todo) {
	    if((kind != null) && kind.equals(BotContext.itemname(w))) {
		tn = kind;
		break;
	    }
	}
	if(tn == null)
	    tn = BotContext.itemname(todo.get(0));
	final String k = tn;
	Supplier<List<WItem>> mine = () -> {
	    List<WItem> l = new ArrayList<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if((k != null) && k.equals(BotContext.itemname(w)) && what.test(w))
		    l.add(w);
	    }
	    if(quality)
		l.sort(Comparator.comparingDouble(BotContext::q));
	    return(l);
	};
	/* Copies not to be stored are carried too: exact moves only. */
	boolean exact = quality || !allwanted(k);
	if(exact) {
	    /* Hold one at a time and drop it on the window, until it stops counting. */
	    for(WItem w : mine.get()) {
		ctx.check();
		if(!isopen(box))
		    break;
		int c = box.count;
		ctx.take(w);
		if(!ctx.waitfor(ctx::holding, 3000))
		    break;
		synchronized(ctx.ui) {box.wdgmsg("drop");}
		if(!ctx.waitfor(() -> box.count > c, 3000))
		    break;
		/* What is still held (the rest of a stack) goes the same way. */
		while(ctx.holding() && isopen(box)) {
		    int c2 = box.count;
		    synchronized(ctx.ui) {box.wdgmsg("drop");}
		    if(!ctx.waitfor(() -> box.count > c2, 3000))
			break;
		}
		if(ctx.holding())
		    break;
	    }
	} else {
	    /* "Move one in", as many times as there are items and room, sent
	     * in batches without waiting for each answer (one at a time with a
	     * wait was ~0.3 s per item: 14 s for 46). A move with nothing left
	     * or no room just does nothing, so overshooting is harmless. */
	    while(!mine.get().isEmpty() && isopen(box) && ((box.capacity <= 0) || (box.count < box.capacity))) {
		ctx.check();
		int c = box.count;
		int n = 20;
		if(box.capacity > 0)
		    n = Math.min(n, box.capacity - c);
		for(int i = 0; i < n; i++) {
		    synchronized(ctx.ui) {box.wdgmsg("xfer2", 1, UI.MOD_SHIFT);}
		    ctx.sleep(30);
		}
		if(!ctx.waitfor(() -> box.count > c, 3000))
		    break;
		/* Let the rest of the batch land: wait until the count stops moving. */
		int last = box.count;
		long still = System.currentTimeMillis(), end = still + 4000;
		while((box.count < c + n) && (System.currentTimeMillis() < end)) {
		    ctx.sleep(100);
		    if(box.count != last) {
			last = box.count;
			still = System.currentTimeMillis();
		    } else if(System.currentTimeMillis() - still >= 500) {
			break;
		    }
		}
	    }
	}
	if(ctx.holding())
	    putback();
	if((box.count == start) && !mine.get().isEmpty()) {
	    /* The window moved nothing: the owner's way, once, as a last try. */
	    ctx.take(mine.get().get(0));
	    if(ctx.waitfor(ctx::holding, 3000)) {
		ctx.itemactgob(p, exact ? 0 : (UI.MOD_SHIFT | UI.MOD_CTRL));
		ctx.sleep(2500);
		if(ctx.holding())
		    putback();
	    }
	    ISBox nb = ctx.pilewnd();
	    boolean took = (nb != null) ? (nb.count > start) : (mine.get().size() < todo.size());
	    if(!took) {
		ctx.log("Stockpiles: the pile at %s won't take %s (it holds %s, or it's full); leaving it",
			p.rc, shortname(k), shortname(kind));
		if(nb != null)
		    ctx.closewindow(nb);
		return(false);
	    }
	}
	int added = box.count - start;
	ctx.log("Stockpiles: put %d %s in the pile at %s", Math.max(added, 0), shortname(k), p.rc);
	boolean filled = (box.capacity > 0) && (box.count >= box.capacity);
	ISBox w = ctx.pilewnd();
	if(w != null)
	    ctx.closewindow(w);
	ctx.sleep(300);
	if(filled) {
	    /* We just saw it fill up: don't walk back to check it, and
	     * remember how a full pile of this kind looks. */
	    skip.add(p.id);
	    FullLooks.learnfull(prn, BotContext.marker(p));
	    FullLooks.sawfull(p);
	}
	return(true);
    }

    /**
     * Bulk: hold one item and Shift+Ctrl right-click the pile (window
     * closed), the owner's shortcut that moves every item of that exact
     * kind in at once. Judged by how many of that kind leave the inventory,
     * not by the cursor (a stack may stay partly held). False if nothing
     * moved (another kind's pile, or full): the window way then finds out
     * which, and learns the pile's look from its count.
     */
    private boolean quickfill(Gob p, List<WItem> todo, String prn, long pmk) {
	String kn = BotContext.itemname(todo.get(0));
	if(kn == null)
	    return(false);
	int before = countkind(kn);
	/* Only when every copy of that kind is to go in (the shortcut takes
	 * them all, e.g. also copies below a dump cut-off). */
	int want = 0;
	for(WItem w : todo) {
	    if(kn.equals(BotContext.itemname(w)))
		want++;
	}
	if(want < before)
	    return(false);
	ctx.take(todo.get(0));
	if(!ctx.waitfor(ctx::holding, 2000))
	    return(false);
	ctx.itemactgob(p, UI.MOD_SHIFT | UI.MOD_CTRL);
	/* Wait for items to start going, then until they stop. */
	/* We stand next to it already, so items start moving quickly; a pile
	 * that takes nothing (full, other kind) cost 4 s with a 3 s wait. */
	ctx.waitfor(() -> countkind(kn) < before, 1500);
	int last = countkind(kn);
	long still = System.currentTimeMillis(), end = still + 8000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = countkind(kn);
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 600) {
		break;
	    }
	}
	if(ctx.holding())
	    putback();
	int after = countkind(kn);
	if(after >= before)
	    return(false);
	FullLooks.learnpart(prn, pmk);
	FullLooks.learnpile(kn, prn);
	ctx.log("Stockpiles: put %d %s in the pile at %s (Shift+Ctrl)", before - after, shortname(kn), p.rc);
	if(FullLooks.calibrated(prn)) {
	    if(after > 0) {
		/* Some of that exact kind stayed behind: the pile is full now.
		 * Don't come back to it this run (its look is only recorded
		 * as full when the window reads x/x). */
		skip.add(p.id);
		ctx.sleep(300);
	    }
	} else {
	    /* Not calibrated: don't assume, open it and read x/x (owner);
	     * the items may have run out before it filled. */
	    int[] r = check(ctx, p, false);
	    if(r != null) {
		ctx.log("Stockpiles: calibrating %s: after filling it holds %d/%d, look %d = %s",
			shortname(prn), r[0], r[1], BotContext.marker(p), (r[0] >= r[1]) ? "full" : "not full");
		if(r[0] >= r[1])
		    skip.add(p.id);
	    }
	}
	return(true);
    }

    /**
     * Opens pile g (the player should be next to it), reads its count and
     * capacity, closes the window again and records how it looks: full at
     * x/x, "empty" if the bot has just placed it with only the held item
     * (placed: an empty pile disappears, so that is the emptiest there is),
     * else not full. Also which item makes this kind of pile. Returns
     * {count, capacity}, or null if the window didn't open.
     */
    public static int[] check(BotContext ctx, Gob g, boolean placed) {
	if(ctx.holding())
	    ctx.putback();
	String res = BotContext.resname(g);
	ctx.rclick(g);
	if(!ctx.waitfor(() -> {ISBox b = ctx.pilewnd(); return((b != null) && (b.capacity > 0));}, 6000))
	    return(null);
	ISBox b = ctx.pilewnd();
	ctx.waitfor(() -> resname(b) != null, 1500);
	int n = b.count, cap = b.capacity;
	String item = resname(b);
	long mk = BotContext.marker(g);
	ctx.closewindow(b);
	ctx.sleep(300);
	if(n >= cap) {
	    FullLooks.learnfull(res, mk);
	    FullLooks.sawfull(g);
	} else {
	    if(placed)
		FullLooks.learnempty(res, mk);
	    else
		FullLooks.learnpart(res, mk);
	    FullLooks.sawroom(g);
	}
	return(new int[] {n, cap});
    }

    /** Waits until items of this kind stop leaving the inventory (at most 10 s). */
    private void settlekind(String kn) {
	int last = countkind(kn);
	long still = System.currentTimeMillis(), end = still + 10000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = countkind(kn);
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 800) {
		break;
	    }
	}
    }

    /*
     * Safety (owner, 2026-12-04): the "move all" shortcuts (Shift+Ctrl on a
     * pile or when placing one, and the window's move-one-in, which the
     * game feeds from any copy) only when every copy of the kind carried is
     * to be stored. Deposit dumps the copies below a cut-off first; if any
     * are still carried (no Dumping zone), the items are moved one by one.
     */
    private Predicate<WItem> what = w -> true;

    private boolean allwanted(String kn) {
	if(kn == null)
	    return(false);
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(kn.equals(BotContext.itemname(w)) && !what.test(w))
		return(false);
	}
	return(true);
    }

    /** Items of this exact kind in the main inventory and on the cursor. */
    private int countkind(String kn) {
	int n = ctx.holding() ? 1 : 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(kn.equals(BotContext.itemname(w)))
		n++;
	}
	return(n);
    }

    /** Is this pile window still open? */
    private boolean isopen(ISBox box) {
	return((box.parent != null) && (ctx.pilewnd() == box));
    }


    /**
     * Walks to a place right beside box at (where a new pile goes), on a
     * side the player can reach and stand on: outside the pile's footprint
     * by the player's own half-size plus a margin, and not inside any other
     * object's footprint. Sides nearest the player are tried first. True
     * once standing there, clear of the spot.
     */
    private boolean standby(Packing.Box at, List<Packing.Box> taken) {
	/* Far enough out that the walk's own clearance around the spot (now an
	 * obstacle) still leaves the stand point reachable. */
	/* With room to spare: at +3 the character still stood partly in the
	 * spot and the game refused the pile (owner). */
	double half = GobBox.PLAYERHALF + 6.0;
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
	/* The four straight sides first, corners last: from a side the game's own
	 * last step onto the placement goes straight, not across a corner. */
	List<Coord2d> sides = new ArrayList<>(), corners = new ArrayList<>();
	for(Coord2d c : cands)
	    (((Math.abs(c.x - cx) < 1e-6) || (Math.abs(c.y - cy) < 1e-6)) ? sides : corners).add(c);
	cands = new ArrayList<>(sides);
	cands.addAll(corners);
	/* The spot itself is an obstacle on the way there. */
	List<Coord2d[]> spotpoly = Collections.singletonList(new Coord2d[] {
		Coord2d.of(at.x1, at.y1), Coord2d.of(at.x2, at.y1), Coord2d.of(at.x2, at.y2), Coord2d.of(at.x1, at.y2)});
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
	    /* Get right to the stand point (a loose finish could end up short,
	     * toward the spot), then check the character is clear of the spot
	     * with a margin: its real body is bigger than our player box. */
	    if(!ctx.walk(c, 1.0, spotpoly))
		continue;
	    Coord2d now = ctx.mypos();
	    double m = GobBox.PLAYERHALF + 2.0;
	    if((now != null) && !overlaps(new Packing.Box(now.x - m, now.y - m, now.x + m, now.y + m), at))
		return(true);
	}
	return(false);
    }

    private static boolean overlaps(Packing.Box a, Packing.Box b) {
	return((a.x1 < b.x2) && (b.x1 < a.x2) && (a.y1 < b.y2) && (b.y1 < a.y2));
    }

    /** The area in world units. */
    private Packing.Box areabox() {
	return(new Packing.Box(a.ul.x * MCache.tilesz.x, a.ul.y * MCache.tilesz.y,
			       a.br.x * MCache.tilesz.x, a.br.y * MCache.tilesz.y));
    }

    /** Footprints in and around the area, plus spots that failed this run. */
    private List<Packing.Box> takenboxes() {
	List<Packing.Box> taken = new ArrayList<>(ctx.footprints(a, 30));
	taken.addAll(badspots);
	return(taken);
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
	ctx.note("Starting a new pile");
	{
	    /* Room for one at all? Checked with the size last seen for this item (or a
	     * usual pile) before picking anything up or making a ghost. */
	    Packing.Box est;
	    synchronized(lastfp) {est = lastfp.getOrDefault(BotContext.itemname(w), DEFPILE);}
	    if(Packing.find(areabox(), est, takenboxes(), ctx::plowed) == null) {
		ctx.log("Stockpiles: no room left in the area for another pile");
		noroom = true;
		return(false);
	    }
	}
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
	synchronized(lastfp) {lastfp.put(BotContext.itemname(w), fp);}
	Packing.Box area = areabox();
	List<Packing.Box> taken = takenboxes();
	Coord2d spot = Packing.find(area, fp, taken, ctx::plowed);
	if(spot == null) {
	    ctx.log("Stockpiles: no room left in the area for another pile");
	    noroom = true;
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
	ctx.note("New pile goes at %s; walking beside it", spot);
	if(!standby(at, taken)) {
	    ctx.log("Stockpiles: can't get to a place beside %s to put the pile down; trying another spot", spot);
	    badspots.add(at);
	    ctx.cancelplace();
	    ctx.sleep(300);
	    putback();
	    return(false);
	}
	String kn = BotContext.itemname(w);
	int before = (kn == null) ? 0 : countkind(kn);
	/*
	 * A kind of pile whose full and not-full looks aren't both known yet
	 * is calibrated first (owner): place it with just what is held (no
	 * Shift+Ctrl), open it to record the not-full look, close it; the
	 * next fill (Shift+Ctrl) then opens it again and records the full
	 * look only when it reads x/x.
	 */
	String pres = (kn == null) ? null : FullLooks.pileres(kn);
	boolean calib = one || (!quality && (kn != null) && ((pres == null) || !FullLooks.calibrated(pres)));
	/* Only a pile that wasn't there before counts as placed (a pile already
	 * standing at the spot once passed for the new one: 20 s, "took 0"). */
	Set<Long> had = new HashSet<>();
	for(Gob g : ctx.gobs(BotContext.named(PILES)))
	    had.add(g.id);
	java.util.function.Predicate<Gob> isnew = g -> !had.contains(g.id) && (g.rc.dist(spot) < MCache.tilesz.x);
	/* Placing with Shift+Ctrl moves every copy in: only when all are to be stored. */
	boolean bulkplace = !quality && !calib && allwanted(kn);
	ctx.place(spot, bulkplace ? (UI.MOD_SHIFT | UI.MOD_CTRL) : 0);
	boolean made = ctx.waitfor(() -> !ctx.gobs(BotContext.named(PILES).and(isnew)).isEmpty(), 6000);
	ctx.waitfor(() -> !ctx.holding(), 3000);
	if(made && calib) {
	    if(ctx.holding())
		putback();
	    ctx.sleep(300);
	    for(Gob g : ctx.gobs(BotContext.named(PILES).and(isnew))) {
		int[] r = check(ctx, g, true);
		/* Which pile this item makes, by the item itself: the window's
		 * icon of a shared pile (trash) is not the item. */
		FullLooks.learnpile(kn, BotContext.resname(g));
		if(r != null)
		    ctx.log("Stockpiles: calibrating %s: new pile holds %d/%d, look %d = %s",
			    shortname(BotContext.resname(g)), r[0], r[1], BotContext.marker(g), (r[0] >= r[1]) ? "full" : "not full");
		break;
	    }
	} else if(made && (kn != null) && bulkplace) {
	    /* Shift+Ctrl placement keeps moving items in for a while after the
	     * pile appears: wait until it stops. Moving on early made the next
	     * fill count those items as its own ("put 25" into a pile that was
	     * already full), and taught the bot a wrong "has room" look. */
	    settlekind(kn);
	    int left = countkind(kn);
	    ctx.log("Stockpiles: the new pile at %s took %d %s", spot, before - left, shortname(kn));
	    if(!quality && (left > 0)) {
		/* Some of that kind stayed behind: it filled up. Don't walk back
		 * to check it this run (its look is only recorded as full when
		 * the window reads x/x). */
		for(Gob g : ctx.gobs(BotContext.named(PILES).and(isnew))) {
		    skip.add(g.id);
		    FullLooks.learnpile(kn, BotContext.resname(g));
		}
	    }
	}
	if(!made && ctx.placing()) {
	    /* The game refused the spot (e.g. the character stood partly in
	     * it): the ghost is still up. Cancel it, or the bot hangs with it
	     * (owner had to clear it by hand). */
	    ctx.cancelplace();
	    ctx.waitfor(() -> !ctx.placing(), 3000);
	    ctx.sleep(300);
	}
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
