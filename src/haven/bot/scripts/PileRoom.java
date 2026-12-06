package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * How many more of an item its stockpile storage takes, for order runs: per
 * Storage area listing the item, free space in its piles plus new piles up to
 * its most stockpiles and only as many as fit on the free ground, and no more
 * than its Limit, whichever is less. Piles that look full are not opened.
 */
public class PileRoom {
    /*
     * what: shown in the log (Boards, Stone); names: item names to test the
     * Put lists with; pileres: the pile object; oneload: room counted for new
     * piles while a pile's size is still unknown. MAX_VALUE when nothing caps
     * it (an area listing the item without either setting, or not a Storage
     * area). Reads the piles' windows, so it walks there.
     */
    public static int room(BotContext ctx, String what, List<String> names, String pileres, int oneload) {
	long total = 0;
	boolean any = false;
	for(Areas.Area a : ctx.areas.all()) {
	    String e = null;
	    for(String nm : names) {
		if((e = a.putentry(nm)) != null)
		    break;
	    }
	    if(e == null)
		continue;
	    any = true;
	    int most = Areas.maxpiles(e), lim = Areas.limit(e);
	    if((Areas.storagekind(a) == null) || ((most <= 0) && (lim <= 0))) {
		ctx.note("%s: %s takes them without a most-stockpiles or limit setting; no cap", what, a.name);
		return(Integer.MAX_VALUE);
	    }
	    Area tiles;
	    try {
		tiles = ctx.arrive(a);
	    } catch(RuntimeException ex) {
		if(ex instanceof BotContext.Stopped)
		    throw(ex);
		ctx.log("%s: can't reach %s to see how much room is left: %s", what, a.name, ex.getMessage());
		continue;
	    }
	    List<PileRoom.Pile> ps = piles(ctx, tiles, pileres, what);
	    int held = 0, free = 0, cap = 0;
	    for(PileRoom.Pile p : ps) {
		held += p.count;
		free += Math.max(0, p.cap - p.count);
		cap = Math.max(cap, p.cap);
	    }
	    /* New piles: up to the most, and only as many as fit on the free ground (piles fill whole). */
	    int newpiles = (most > 0) ? Math.max(0, most - ps.size()) : Integer.MAX_VALUE;
	    Packing.Box fp = footprint(ctx, names, ps);
	    int fits = -1;
	    if(fp != null) {
		fits = fitpiles(ctx, tiles, fp, Math.min(newpiles, 100));
		newpiles = Math.min(newpiles, fits);
	    }
	    long r = Long.MAX_VALUE;
	    if((most > 0) || (fits >= 0)) {
		/* No pile seen yet: its size is unknown, so room for one load until one is made. */
		r = free + ((cap > 0) ? ((long)newpiles * cap) : ((newpiles > 0) ? oneload : 0));
	    }
	    if(lim > 0)
		r = Math.min(r, Math.max(0, lim - held));
	    ctx.log("%s: %s holds %d in %d pile(s)%s%s%s: room for %d more", what, a.name, held, ps.size(),
		    (most > 0) ? (", most " + most + " piles") : "", (fits >= 0) ? (", ground for " + fits + " more") : "",
		    (lim > 0) ? (", limit " + lim) : "", r);
	    total += r;
	}
	if(!any)
	    return(Integer.MAX_VALUE);
	return((int)Math.min(Integer.MAX_VALUE, total));
    }

    /* How many a pile of each kind holds, from the last of its windows read. */
    static final Map<String, Integer> caps = new HashMap<>();

    /*
     * The area's piles of one kind (every kind of the item shares it), known by
     * the pile object: those that don't look full are opened and read (count and
     * capacity); full-looking ones count as full. With no other pile read, one
     * full one is opened for the capacity.
     */
    static List<PileRoom.Pile> piles(BotContext ctx, Area tiles, String pileres, String what) {
	List<PileRoom.Pile> ret = new ArrayList<>();
	List<Gob> full = new ArrayList<>(), open = new ArrayList<>();
	for(Gob p : ctx.gobs(BotContext.inarea(tiles).and(g -> pileres.equals(GobView.resname(g)))))
	    (FullLooks.looksfull(p) ? full : open).add(p);
	for(Gob p : open) {
	    PileRoom.Pile r = readpile(ctx, p, what);
	    if(r != null)
		ret.add(r);
	}
	int cap = caps.getOrDefault(pileres, 0);
	if((cap <= 0) && !full.isEmpty()) {
	    PileRoom.Pile r = readpile(ctx, full.get(0), what);
	    if(r != null)
		cap = r.cap;
	}
	for(Gob p : full)
	    ret.add(new PileRoom.Pile(p.id, p.rc, Math.max(0, cap), Math.max(0, cap)));
	if(!full.isEmpty())
	    ctx.note("%s: %d pile(s) look full (%d each), not opened", what, full.size(), cap);
	return(ret);
    }

    static PileRoom.Pile readpile(BotContext ctx, Gob p, String what) {
	ctx.check();
	if(ctx.holding())
	    ctx.putback();
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x)) {
	    ctx.log("%s: can't get to the pile at %s; not counted", what, p.rc);
	    return(null);
	}
	ctx.rclick(p);
	if(!ctx.waitfor(() -> {ISBox x = ctx.pilewnd(); return((x != null) && (x.capacity > 0));}, 6000)) {
	    ctx.log("%s: the pile at %s didn't open; not counted", what, p.rc);
	    return(null);
	}
	ISBox box = ctx.pilewnd();
	PileRoom.Pile r = new PileRoom.Pile(p.id, p.rc, Math.max(0, box.count), box.capacity);
	caps.put(GobView.resname(p), box.capacity);
	ctx.note("%s: pile at %s holds %d/%d", what, p.rc, box.count, box.capacity);
	ctx.closewindow(box);
	ctx.sleep(300);
	return(r);
    }

    /* A pile's footprint (relative to its center): from the last ghost of one of the items, else a standing pile; null if unknown. */
    static Packing.Box footprint(BotContext ctx, List<String> names, List<PileRoom.Pile> ps) {
	for(String nm : names) {
	    Packing.Box b = Stockpiles.footprint(nm);
	    if(b != null)
		return(b);
	}
	for(PileRoom.Pile p : ps) {
	    for(Gob g : ctx.gobs(x -> x.id == p.id)) {
		try {
		    Drawable d = g.getattr(Drawable.class);
		    Resource res = (d == null) ? null : d.getres();
		    if(res == null)
			continue;
		    List<Coord2d[]> sh = GobBox.shapes(res);
		    if(sh.isEmpty())
			continue;
		    Packing.Box b = null;
		    for(Coord2d[] s : sh) {
			Packing.Box pb = Packing.Box.of(s);
			b = (b == null) ? pb : new Packing.Box(Math.min(b.x1, pb.x1), Math.min(b.y1, pb.y1), Math.max(b.x2, pb.x2), Math.max(b.y2, pb.y2));
		    }
		    return(b);
		} catch(Loading l) {
		}
	    }
	}
	return(null);
    }

    /* How many more piles of footprint fp fit in the area's free ground (not plowed), up to max. */
    static int fitpiles(BotContext ctx, Area tiles, Packing.Box fp, int max) {
	Packing.Box ab = new Packing.Box(tiles.ul.x * MCache.tilesz.x, tiles.ul.y * MCache.tilesz.y,
					 tiles.br.x * MCache.tilesz.x, tiles.br.y * MCache.tilesz.y);
	List<Packing.Box> taken = new ArrayList<>(ctx.footprints(tiles, 30));
	int n = 0;
	while(n < max) {
	    Coord2d c = Packing.find(ab, fp, taken, ctx::plowed);
	    if(c == null)
		break;
	    taken.add(new Packing.Box(c.x + fp.x1, c.y + fp.y1, c.x + fp.x2, c.y + fp.y2));
	    n++;
	}
	return(n);
    }

    /* A pile as read from its window. */
    public static class Pile {
	final long id;
	final Coord2d rc;
	final int count, cap;
	Pile(long id, Coord2d rc, int count, int cap) {this.id = id; this.rc = rc; this.count = count; this.cap = cap;}
	boolean full() {return((cap > 0) && (count >= cap));}
	public String toString() {return(count + "/" + cap);}
    }

    /* The area's piles of the item, each opened and read (count/capacity). */
    public static List<Pile> readpiles(BotContext ctx, Area tiles, Predicate<String> isit) {
	List<Pile> ret = new ArrayList<>();
	for(Gob p : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES)))) {
	    ctx.check();
	    if(ctx.holding())
		ctx.putback();
	    if(!ctx.approach(p, 1.5 * MCache.tilesz.x))
		continue;
	    ctx.rclick(p);
	    if(!ctx.waitfor(() -> {ISBox x = ctx.pilewnd(); return((x != null) && (x.capacity > 0));}, 5000))
		continue;
	    ISBox box = ctx.pilewnd();
	    /* What the pile holds loads a moment after the window opens: a pile read too early was missed. */
	    ctx.waitfor(() -> {
		    try {
			box.itemres().get();
			return(true);
		    } catch(Loading l) {
			return(false);
		    }
		}, 2500);
	    try {
		if(isit.test(box.itemres().get().name))
		    ret.add(new Pile(p.id, p.rc, Math.max(0, box.count), box.capacity));
	    } catch(Loading l) {
		ctx.log("InvMan: couldn't see what the pile at %s holds; not counted", p.rc);
	    }
	    ctx.closewindow(box);
	    ctx.sleep(300);
	}
	return(ret);
    }
}
