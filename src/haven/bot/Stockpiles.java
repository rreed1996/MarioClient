package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * Stockpiles. Existing piles of the item are filled first, then new ones
 * are placed with Packing. Bulk mode uses Shift+Ctrl, quality mode moves
 * items through the pile window, lowest first. Never item-act plowed
 * ground: it plants.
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
    /* An area had no ground left for another pile since this was last cleared (order runs filling a storage). */
    public static volatile boolean outofroom = false;
    /* Calibration: place new piles with just the held item, whatever the kind. */
    private boolean one = false;
    /* The last ghost footprint seen per item, to check for room before making a ghost. */
    private static final Map<String, Packing.Box> lastfp = new HashMap<>();

    /* The footprint last seen on a placement ghost for this item, or null. */
    public static Packing.Box footprint(String item) {
	synchronized(lastfp) {return(lastfp.get(item));}
    }

    public Stockpiles(BotContext ctx, Area a, boolean quality) {
	this.ctx = ctx;
	this.a = a;
	this.quality = quality;
    }

    /* The area's open side (OpenSide), when it has one. */
    private Coord2d openside = null;

    public Stockpiles open(Areas.Area z) {
	openside = (z == null) ? null : OpenSide.dir(z);
	return(this);
    }

    /*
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

    /*
     * Takes one item out of pile g (player next to it) through its window
     * ("xfer2 -1"). Returns the item's resource name, or null if nothing
     * came out.
     */
    public static String takeone(BotContext ctx, Gob g) {
	if(ctx.holding())
	    ctx.putback();
	ISBox old = ctx.pilewnd();
	if(old != null) {
	    ctx.closewait(old);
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
	    ctx.closewait(b);
	if(got[0] == null)
	    return(null);
	ctx.waitfor(() -> BotContext.itemname(got[0]) != null, 1500);
	return(BotContext.itemname(got[0]));
    }

    /* Puts one item of the pile's kind into pile g through its window. */
    public static boolean putone(BotContext ctx, Gob g, String item) {
	if(ctx.holding())
	    ctx.putback();
	/* A window still up from another pile (e.g. the one-item pile that
	 * just vanished) must not be mistaken for this one's: close it and
	 * wait for a new window. */
	ISBox old = ctx.pilewnd();
	if(old != null) {
	    ctx.closewait(old);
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
	    ctx.closewait(b);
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

    /*
     * Puts the matching main-inventory items into stockpiles in the area
     * (where the player already is). Returns how many are left over.
     */
    public int store(Predicate<WItem> what) {
    	try(Timing.Span t = Timing.begin("stockpiling")) {
    	    return(store0(what));
    	}
    }

    private int store0(Predicate<WItem> what) {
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
	    Gob p = OpenSide.first(ctx, piles, openside);
	    if(p != null) {
		OpenSide.goentry(ctx, a, openside);
		if(!fill(p, todo))
		    skip.add(p.id);
		continue;
	    }
	    if(noroom) {
		/* Deterministic: retrying won't make room. */
		return(todo.size());
	    }
	    OpenSide.goentry(ctx, a, openside);
	    if(!newpile(todo.get(0)))
		fails++;
	}
    }

    /* Waits for the pile window to open and know its contents; null if it doesn't. */
    private ISBox openwnd(Gob p) {
	return(Reach.openpile(ctx, p, "Stockpiles"));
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

    /*
     * Fills pile p through its window, judged by the window's count:
     *  - bulk: xfer2, one item per command;
     *  - quality: hold one item at a time, lowest first, and drop it.
     * Falls back to a right-click with the item if that moves nothing.
     * False if the pile took nothing.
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
	/* Carried units of the kind, to see what went in even if the window closed. */
	Predicate<WItem> ofk = w2 -> (k != null) && k.equals(BotContext.itemname(w2));
	int ustart = unitsof(ofk);
	if(exact) {
	    /* Hold one at a time and drop it on the window, until it stops counting. */
	    for(WItem w : mine.get()) {
		ctx.check();
		/* Single items go through the window; stacks by right-clicking the pile. */
		if(!isopen(box) && (BotContext.units(w) <= 1))
		    break;
		int c = box.count;
		ctx.take(w);
		if(!ctx.waitfor(ctx::holding, 3000))
		    break;
		if(heldunits() > 1) {
		    /* A held stack (straw, stones...) is refused when dropped on
		     * the window: nothing happens. Right-clicking the pile with it
		     * held puts one item in per click, so click once per item. */
		    if(!stackin(p))
			break;
		    continue;
		}
		synchronized(ctx.ui) {box.wdgmsg("drop");}
		if(!ctx.waitfor(() -> box.count > c, 3000)) {
		    /* Not taken through the window: right-click the pile with it. */
		    if(!stackin(p))
			break;
		    continue;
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
	int moved = ustart - unitsof(ofk);
	if((box.count == start) && (moved <= 0) && !mine.get().isEmpty()) {
	    /* The window moved nothing: the plain way, once, as a last try. */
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
	int added = Math.max(box.count - start, moved);
	ctx.log("Stockpiles: put %d %s in the pile at %s", Math.max(added, 0), shortname(k), p.rc);
	boolean filled = (box.capacity > 0) && (box.count >= box.capacity);
	ISBox w = ctx.pilewnd();
	if(w != null)
	    ctx.closewait(w);
	if(filled) {
	    /* We just saw it fill up: don't walk back to check it, and
	     * remember how a full pile of this kind looks. */
	    skip.add(p.id);
	    FullLooks.learnfull(prn, BotContext.marker(p));
	    FullLooks.sawfull(p);
	}
	return(true);
    }

    /* Single items in what is held: a stack counts the items in it. */
    private int heldunits() {
	WItem h = ctx.gui.vhand;
	if(h == null)
	    return(0);
	return(Math.max(1, BotContext.units(h)));
    }

    /*
     * Puts what is held into pile p (next to it) by right-clicking the pile
     * with it, one item per click, in batches without waiting for each
     * answer. Judged by the held stack shrinking, not by the window (the
     * click may close it). True when the hand is empty; false when the
     * pile stopped taking (full), with the rest still held.
     */
    private boolean stackin(Gob p) {
	while(ctx.holding()) {
	    ctx.check();
	    int n = heldunits();
	    for(int i = 0; i < n; i++) {
		ctx.itemactgob(p, 0);
		ctx.sleep(30);
	    }
	    if(!ctx.waitfor(() -> heldunits() < n, 3000))
		return(false);
	    /* Let the rest of the batch land: until the hand empties or stops shrinking. */
	    int last = heldunits();
	    long still = System.currentTimeMillis(), end = still + 4000;
	    while(ctx.holding() && (System.currentTimeMillis() < end)) {
		ctx.sleep(100);
		int h = heldunits();
		if(h != last) {
		    last = h;
		    still = System.currentTimeMillis();
		} else if(System.currentTimeMillis() - still >= 500) {
		    break;
		}
	    }
	}
	return(true);
    }

    /*
     * Bulk: hold one item and Shift+Ctrl right-click the pile with its window
     * closed. Judged by how many leave the inventory. False if nothing moved.
     */
    private boolean quickfill(Gob p, List<WItem> todo, String prn, long pmk) {
	String kn = BotContext.itemname(todo.get(0));
	if(kn == null)
	    return(false);
	/*
	 * Kinds of one item group (boards of every wood) share a pile: when every
	 * carried copy of the group is to go in, plain Shift moves them all at
	 * once. Otherwise Shift+Ctrl moves only the held kind.
	 */
	String grp = Areas.groupof(kn);
	/* Fresh hides go kind by kind: plain Shift could take dried ones along. */
	if((grp != null) && ((Areas.wordgroupof(kn) != null) || !groupwanted(grp)))
	    grp = null;
	final String fg = grp;
	IntSupplier count = (fg != null) ? () -> countgroup(fg) : () -> countkind(kn);
	int before = count.getAsInt();
	/* For the log: stones, seeds... in stacks count one by one. */
	java.util.function.Predicate<WItem> umatch = w2 -> { String nm2 = BotContext.itemname(w2); return((fg != null) ? Areas.matchpat(fg, nm2) : kn.equals(nm2)); };
	int ubefore = unitsof(umatch);
	/* Only when every copy of that kind is to go in (the shortcut takes
	 * them all, e.g. also copies below a dump cut-off). */
	int want = 0;
	for(WItem w : todo) {
	    String nm = BotContext.itemname(w);
	    if((fg != null) ? Areas.matchpat(fg, nm) : kn.equals(nm))
		want++;
	}
	if(want < before)
	    return(false);
	ctx.take(todo.get(0));
	if(!ctx.waitfor(ctx::holding, 2000))
	    return(false);
	ctx.itemactgob(p, (fg != null) ? UI.MOD_SHIFT : (UI.MOD_SHIFT | UI.MOD_CTRL));
	/* Wait for items to start going, then until they stop. */
	/* We stand next to it already, so items start moving quickly; a pile
	 * that takes nothing (full, other kind) cost 4 s with a 3 s wait. */
	ctx.waitfor(() -> count.getAsInt() < before, 1500);
	int last = count.getAsInt();
	long still = System.currentTimeMillis(), end = still + 8000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = count.getAsInt();
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 600) {
		break;
	    }
	}
	if(ctx.holding())
	    putback();
	int after = count.getAsInt();
	if(after >= before)
	    return(false);
	FullLooks.learnpart(prn, pmk);
	FullLooks.learnpile(kn, prn);
	ctx.log("Stockpiles: put %d %s in the pile at %s (%s)", ubefore - unitsof(umatch), (fg != null) ? Areas.grouplabel(fg) : shortname(kn), p.rc,
		(fg != null) ? "Shift, every kind" : "Shift+Ctrl");
	if(FullLooks.calibrated(prn)) {
	    if(after > 0) {
		/* Some of that exact kind stayed behind: the pile is full now.
		 * Don't come back to it this run (its look is only recorded
		 * as full when the window reads x/x). */
		skip.add(p.id);
		ctx.sleep(300);
	    }
	} else {
	    /* Not calibrated: don't assume, open it and read x/x;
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

    /*
     * Opens pile g, reads count and capacity, closes it and records its look:
     * full at x/x, empty if just placed with one item, else not full.
     * Returns {count, capacity} or null.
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
	ctx.closewait(b);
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

    /* Waits until items of this kind stop leaving the inventory (at most 10 s). */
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
     * The move-all shortcuts are only safe when every carried copy of the kind
     * is to be stored. Otherwise items are moved one by one.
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

    /* Items of this exact kind in the main inventory and on the cursor. */
    private int countkind(String kn) {
	int n = ctx.holding() ? 1 : 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(kn.equals(BotContext.itemname(w)))
		n++;
	}
	return(n);
    }

    /* Units (stack contents counted) of matching items in the main inventory, for the log. */
    private int unitsof(java.util.function.Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n += Math.max(1, BotContext.units(w));
	return(n);
    }

    /* Items of item group g (names containing it) in the main inventory and on the cursor. */
    private int countgroup(String g) {
	int n = ctx.holding() ? 1 : 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(Areas.matchpat(g, nm))
		n++;
	}
	return(n);
    }

    /* Several kinds of group g carried, and every carried one to be stored. */
    private boolean groupwanted(String g) {
	Set<String> kinds = new HashSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(!Areas.matchpat(g, nm))
		continue;
	    if(!what.test(w))
		return(false);
	    kinds.add(nm);
	}
	return(kinds.size() > 1);
    }

    /* Is this pile window still open? */
    private boolean isopen(ISBox box) {
	return((box.parent != null) && (ctx.pilewnd() == box));
    }


    /*
     * Walks to a free spot beside box at, clear of it and of other objects,
     * nearest side first.
     */
    private boolean standby(Packing.Box at, List<Packing.Box> taken, Coord2d open) {
	/* Far enough out that the walk's own clearance around the spot (now an
	 * obstacle) still leaves the stand point reachable. */
	/* With room to spare: at +3 the character still stood partly in the
	 * spot and the game refused the pile. */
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
	/* The side facing the open side of the area first, as for logs. */
	if(open != null)
	    sides.sort(Comparator.comparingDouble(c -> -((c.x - cx) * open.x + (c.y - cy) * open.y)));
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
	    /* Within 2.5: the character tends to stop about 2 short of the point and the
	     * last bit has no path; the spot check below still keeps it clear. */
	    boolean arrived = ctx.walk(c, 2.5, spotpoly);
	    /* A failed walk that still ended within a few units of the stand point
	     * (the last bit had no path) is close enough, if clear of the spot. */
	    ctx.waitfor(() -> !ctx.moving(), 3000);
	    Coord2d now = ctx.mypos();
	    if(!arrived && ((now == null) || (now.dist(c) > 4.0)))
		continue;
	    double m = GobBox.PLAYERHALF + 2.0;
	    /* Clear of the spot, with nothing between it and the pile's nearest edge. */
	    if((now != null) && !overlaps(new Packing.Box(now.x - m, now.y - m, now.x + m, now.y + m), at) && ctx.clearpath(now, nearest(at, now)))
		return(true);
	}
	return(false);
    }

    /* The point of box b nearest p: where the new pile's edge faces the character. */
    private static Coord2d nearest(Packing.Box b, Coord2d p) {
	return(Coord2d.of(Math.max(b.x1, Math.min(b.x2, p.x)), Math.max(b.y1, Math.min(b.y2, p.y))));
    }

    private static boolean overlaps(Packing.Box a, Packing.Box b) {
	return((a.x1 < b.x2) && (b.x1 < a.x2) && (a.y1 < b.y2) && (b.y1 < a.y2));
    }

    /* The area in world units. */
    private Packing.Box areabox() {
	return(new Packing.Box(a.ul.x * MCache.tilesz.x, a.ul.y * MCache.tilesz.y,
			       a.br.x * MCache.tilesz.x, a.br.y * MCache.tilesz.y));
    }

    /* Footprints in and around the area, plus spots that failed this run. */
    private List<Packing.Box> takenboxes() {
	List<Packing.Box> taken = new ArrayList<>(ctx.footprints(a, 30));
	taken.addAll(badspots);
	/* A painted area's unpainted tiles inside its rectangle are off limits. */
	if(a instanceof ShapedArea) {
	    for(Coord tc : haven.Area.corn(a.ul, a.br)) {
		if(!a.contains(tc))
		    taken.add(new Packing.Box(tc.x * MCache.tilesz.x, tc.y * MCache.tilesz.y, (tc.x + 1) * MCache.tilesz.x, (tc.y + 1) * MCache.tilesz.y));
	    }
	}
	return(taken);
    }

    /* An unplowed tile of the area, nearest the player: where the placement is started. */
    private Coord2d starttile() {
	Coord2d here = ctx.mypos(), best = null;
	double bd = Double.MAX_VALUE;
	for(int y = a.ul.y; y < a.br.y; y++) {
	    for(int x = a.ul.x; x < a.br.x; x++) {
		Coord tc = Coord.of(x, y);
		if(!a.contains(tc) || ctx.plowed(tc))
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

    /*
     * Starts a new pile with item w: gets the ghost, finds a spot with Packing,
     * walks there and places it.
     */
    private boolean newpile(WItem w) {
    	try(Timing.Span t = Timing.begin("placing new piles")) {
    	    return(newpile0(w));
    	}
    }

    private boolean newpile0(WItem w) {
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
		outofroom = true;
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
	/* The ghost's model loads a moment after it is up: wait for its real footprint. */
	ctx.waitfor(() -> ctx.placingfootprint() != null, 2000);
	Packing.Box fp = ctx.placingfootprint();
	if(fp == null)
	    fp = DEFPILE;
	synchronized(lastfp) {lastfp.put(BotContext.itemname(w), fp);}
	Packing.Box area = areabox();
	List<Packing.Box> taken = takenboxes();
	/* Filled back to front from the area's open side, else from where the character comes in, as log stacks are. */
	Coord2d me = ctx.mypos();
	Coord2d open = openside;
	if((open == null) && (me != null))
	    open = LogStack.cardinal(me.sub(Coord2d.of((area.x1 + area.x2) / 2, (area.y1 + area.y2) / 2)));
	Coord2d spot = Packing.find(area, fp, taken, ctx::plowed, open);
	if(spot == null) {
	    ctx.log("Stockpiles: no room left in the area for another pile");
	    noroom = true;
	    outofroom = true;
	    ctx.cancelplace();
	    ctx.waitfor(() -> !ctx.placing(), 300);
	    putback();
	    return(false);
	}
	Packing.Box at = new Packing.Box(spot.x + fp.x1, spot.y + fp.y1, spot.x + fp.x2, spot.y + fp.y2);
	/* Standing clear of the spot with nothing in between: place from here and the
	 * game walks there. Otherwise stand beside the spot first, ghost still up. */
	Coord2d me0 = ctx.mypos();
	double m0 = GobBox.PLAYERHALF + 2.0;
	boolean direct = (me0 != null) && (me0.dist(spot) <= 8 * MCache.tilesz.x)
	    && !overlaps(new Packing.Box(me0.x - m0, me0.y - m0, me0.x + m0, me0.y + m0), at)
	    && ctx.clearpath(me0, nearest(at, me0));
	if(direct)
	    ctx.note("New pile goes at %s; placing from here", spot);
	else
	    ctx.note("New pile goes at %s; walking beside it", spot);
	boolean beside = direct || standby(at, taken, open);
	if(!beside) {
	    /* Placing from where it stands, the game walks the character there itself. */
	    ctx.log("Stockpiles: can't get to a place beside %s; placing from here and letting the game walk there", spot);
	    if(!ctx.placing()) {
		putback();
		return(false);
	    }
	}
	String kn = BotContext.itemname(w);
	int before = (kn == null) ? 0 : countkind(kn);
	/* The held stack goes in too: count it with the rest. */
	int ubefore = ((kn == null) ? 0 : unitsof(w2 -> kn.equals(BotContext.itemname(w2)))) + ((ctx.gui.vhand != null) ? Math.max(1, BotContext.units(ctx.gui.vhand)) : 0);
	/*
	 * An uncalibrated pile kind is placed with just the held item and opened
	 * to record that look; the next fill records the full look at x/x.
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
	boolean made = ctx.waitfor(() -> !ctx.gobs(BotContext.named(PILES).and(isnew)).isEmpty(), (beside && !direct) ? 6000 : 15000);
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
	    ctx.log("Stockpiles: the new pile at %s took %d %s", spot, ubefore - unitsof(w2 -> kn.equals(BotContext.itemname(w2))), shortname(kn));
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
	     * (it once had to be cleared by hand). */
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

    /* Puts whatever is on the cursor back into the main inventory, in the slot it came from. */
    private void putback() {
	ctx.putback();
    }
}
