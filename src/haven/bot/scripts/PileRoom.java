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
    /* An area the last room() call couldn't get to (its room wasn't counted); null if it saw them all. */
    static volatile String unreached = null;

    /*
     * what: shown in the log (Boards, Stone); names: item names to test the
     * Put lists with; pileres: the pile object; oneload: room counted for new
     * piles while a pile's size is still unknown. MAX_VALUE when nothing caps
     * it (an area listing the item without either setting, or not a Storage
     * area). Reads the piles' windows, so it walks there. Orders to fill the
     * storage go by the free ground without either setting, and count only
     * Storage areas for stockpiles.
     */
    public static int room(BotContext ctx, String what, List<String> names, String pileres, int oneload) {
	long total = 0;
	boolean any = false, fill = AutoRun.fill;
	unreached = null;
	for(Areas.Area a : ctx.areas.all()) {
	    String e = null;
	    for(String nm : names) {
		if((e = a.putentry(nm)) != null)
		    break;
	    }
	    if(e == null)
		continue;
	    if(fill && !Areas.KPILES.equals(Areas.storagekind(a)))
		continue;
	    any = true;
	    int most = Areas.maxpiles(e), lim = Areas.limit(e);
	    if(!fill && ((Areas.storagekind(a) == null) || ((most <= 0) && (lim <= 0)))) {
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
		unreached = a.name;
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
	    /* The ground can't be judged yet: one more load, then it is read again. */
	    else if(fill)
		r = free + oneload;
	    if(lim > 0)
		r = Math.min(r, Math.max(0, lim - held));
	    ctx.log("%s: %s holds %d in %d pile(s)%s%s%s: room for %d more", what, a.name, held, ps.size(),
		    (most > 0) ? (", most " + most + " piles") : "", (fits >= 0) ? (", ground for " + fits + " more") : "",
		    (lim > 0) ? (", limit " + lim) : "", r);
	    total += r;
	}
	if(!any && fill)
	    throw(new IllegalStateException("an order to fill the storage needs a Storage area for stockpiles that takes " + what.toLowerCase()));
	if(!any)
	    return(Integer.MAX_VALUE);
	int ret = (int)Math.min(Integer.MAX_VALUE, total);
	/* A storage not seen is not full. */
	if(ret < Integer.MAX_VALUE)
	    AutoRun.setroom((unreached == null) ? ret : ((ret > 0) ? ret : -1));
	return(ret);
    }

    /* The run found no room left: an order to fill the storage is done, unless an area wasn't seen. */
    static boolean filled() {
	if(!AutoRun.fill || (unreached != null))
	    return(false);
	AutoRun.setroom(0);
	return(true);
    }

    /* Items a deposit left over because no ground was left for another pile: an order to fill the storage is done. */
    static boolean leftover(BotContext ctx, String what, int left) {
	if(!AutoRun.fill || !Stockpiles.outofroom || !filled())
	    return(false);
	ctx.log("%s: the storage is full; %d stay in the inventory", what, left);
	return(true);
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
	ISBox box = Reach.openpile(ctx, p, what);
	if(box == null) {
	    ctx.log("%s: the pile at %s not reached; not counted", what, p.rc);
	    return(null);
	}
	PileRoom.Pile r = new PileRoom.Pile(p.id, p.rc, Math.max(0, box.count), box.capacity);
	caps.put(GobView.resname(p), box.capacity);
	ctx.note("%s: pile at %s holds %d/%d", what, p.rc, box.count, box.capacity);
	ctx.closewait(box);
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

    /* A pile as read from its window, or judged by its look (count the least it may hold, most the most). */
    public static class Pile {
	final long id;
	final Coord2d rc;
	final int count, cap, most;
	final boolean opened;
	Pile(long id, Coord2d rc, int count, int cap) {this(id, rc, count, cap, count, true);}
	Pile(long id, Coord2d rc, int count, int cap, int most, boolean opened) {
	    this.id = id; this.rc = rc; this.count = count; this.cap = cap; this.most = most; this.opened = opened;
	}
	boolean full() {return((cap > 0) && (count >= cap));}
	public String toString() {return((count == most) ? (count + "/" + cap) : (count + "-" + most + "/" + cap));}
    }

    /* The plain word for what an area's piles hold: "boards" for Any board, else the item's name. */
    public static String word(String pat) {
	String g = Areas.grouplabel(pat);
	if(g != null) {
	    String w = g.replaceFirst("^Any ", "").toLowerCase();
	    return(w.endsWith("s") ? w : (w + "s"));
	}
	return(Surplus.itemtitle(pat).toLowerCase());
    }

    /* A stockpile area counted by look (see count). least and most are -1 when only the piles are known. */
    public static class Count {
	public final List<Pile> piles = new ArrayList<>();
	public int full, empty, other, opened, missed, cap;
	public long least = -1, most = -1;

	/* "120-140 boards in 12 piles (8 full, 1 empty, 3 other)", or the number of piles alone. */
	/* "400–450 stone in 9 piles (8 full)", for posts. */
	public String posttext(String word) {
	    String ps = piles.size() + " pile" + ((piles.size() == 1) ? "" : "s") + ((full > 0) ? (" (" + full + " full)") : "");
	    if(least < 0)
		return(ps + ", amount not known yet");
	    return(((least == most) ? Long.toString(least) : (least + "–" + most)) + " " + word + " in " + ps);
	}

	public String text(String word) {
	    String ps = piles.size() + " pile(s) (" + full + " full, " + empty + " empty, " + other + " other)";
	    if(least < 0)
		return(ps + "; how much they hold is unknown (pile looks or size not learned yet)");
	    return(((least == most) ? Long.toString(least) : (least + "-" + most)) + " " + word + " in " + ps);
	}
    }

    /*
     * An area's piles of the item pat names, counted without opening every one. Piles whose
     * kind is calibrated are judged by look (full, empty, other); only edge piles that don't
     * look full or empty are opened, and one full one when the pile size isn't known yet.
     * Not calibrated: every edge pile is opened, to learn the looks. Inner piles are never
     * opened. Full x size + empty + other piles give the least (others 1) and the most
     * (others size - 1).
     */
    public static Count count(BotContext ctx, Area tiles, String pat, String what) {
	return(count(ctx, tiles, nm -> Areas.matchpat(pat, nm), what));
    }

    /* The same for the piles whose item isit takes (a pile's window may name only the material: Board, Stone). */
    public static Count count(BotContext ctx, Area tiles, Predicate<String> isit, String what) {
	Set<String> kinds = FullLooks.pilesof(isit);
	Count c = new Count();
	List<Gob> all = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))
				 .and(g -> kinds.isEmpty() || kinds.contains(GobView.resname(g))));
	if(all.isEmpty()) {
	    c.least = c.most = 0;
	    return(c);
	}
	Map<String, Integer> byres = new HashMap<>();
	for(Gob g : all)
	    byres.merge(GobView.resname(g), 1, Integer::sum);
	String pres = Collections.max(byres.entrySet(), Map.Entry.comparingByValue()).getKey();
	boolean looks = FullLooks.calibrated(pres);
	int cap = FullLooks.cap(pres);
	List<Gob> edge = new ArrayList<>();
	for(Gob g : all) {
	    if(!RowApproach.buried(ctx, g))
		edge.add(g);
	}
	Map<Long, Pile> read = new HashMap<>();
	Set<Long> missed = new HashSet<>(), wrong = new HashSet<>();
	boolean wantfull = (cap <= 0);
	for(Gob g : edge) {
	    ctx.check();
	    boolean lfull = looks && FullLooks.looksfull(g), lempty = looks && FullLooks.looksempty(g);
	    if(lempty || (lfull && !wantfull))
		continue;
	    ISBox box = Reach.openpile(ctx, g, what);
	    if(box == null) {
		missed.add(g.id);
		continue;
	    }
	    int n = Math.max(0, box.count), bc = box.capacity;
	    String item = null;
	    try {
		item = box.itemres().get().name;
	    } catch(Loading l) {
	    }
	    ctx.closewait(box);
	    if(bc > 0)
		cap = bc;
	    if(n >= bc) {
		wantfull = false;
		FullLooks.learnfull(pres, BotContext.marker(g));
		FullLooks.sawfull(g);
	    } else if(n > 1) {
		FullLooks.learnpart(pres, BotContext.marker(g));
		FullLooks.sawroom(g);
	    }
	    if((item != null) && !isit.test(item))
		wrong.add(g.id);
	    else
		read.put(g.id, new Pile(g.id, g.rc, n, bc));
	}
	looks = FullLooks.calibrated(pres);
	c.cap = cap;
	c.opened = read.size();
	c.missed = missed.size();
	long least = 0, most = 0;
	boolean known = true;
	for(Gob g : all) {
	    if(wrong.contains(g.id))
		continue;
	    Pile r = read.get(g.id);
	    if(r != null) {
		c.piles.add(r);
		if(r.full()) c.full++; else if(r.count <= 1) c.empty++; else c.other++;
		least += r.count;
		most += r.count;
		continue;
	    }
	    if(looks && FullLooks.looksfull(g)) {
		c.full++;
		c.piles.add(new Pile(g.id, g.rc, cap, cap, cap, false));
		least += cap;
		most += cap;
		known &= (cap > 0);
	    } else if(looks && FullLooks.looksempty(g)) {
		c.empty++;
		c.piles.add(new Pile(g.id, g.rc, 1, cap, 1, false));
		least += 1;
		most += 1;
	    } else {
		c.other++;
		c.piles.add(new Pile(g.id, g.rc, 1, cap, Math.max(1, cap - 1), false));
		least += 1;
		most += Math.max(1, cap - 1);
		known &= looks && (cap > 0);
	    }
	}
	if(known) {
	    c.least = least;
	    c.most = most;
	}
	if(c.missed > 0)
	    ctx.log("%s: %d pile(s) not reached; judged by look", what, c.missed);
	return(c);
    }

    /* The area's piles of the item, each opened and read (count/capacity). */
    public static List<Pile> readpiles(BotContext ctx, Area tiles, Predicate<String> isit) {
	List<Pile> ret = new ArrayList<>();
	int missed = 0;
	for(Gob p : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES)))) {
	    ctx.check();
	    ISBox box = Reach.openpile(ctx, p, "InvMan");
	    if(box == null) {
		missed++;
		continue;
	    }
	    try {
		if(isit.test(box.itemres().get().name))
		    ret.add(new Pile(p.id, p.rc, Math.max(0, box.count), box.capacity));
	    } catch(Loading l) {
		ctx.log("InvMan: couldn't see what the pile at %s holds; not counted", p.rc);
	    }
	    ctx.closewait(box);
	}
	if(missed > 0)
	    ctx.log("InvMan: %d pile(s) not reached; not counted", missed);
	return(ret);
    }
}
