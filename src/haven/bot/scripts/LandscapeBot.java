package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * landscape area=NAME clear=yes, or landscape ref=NAME clear=yes
 * Levels a Landscaping area to the height of its Height reference area, piece by piece with the
 * game's land survey: clears it first, digs each piece, and carries the soil left over into surveys
 * over low ground, or to a Dumping zone for soil when nothing is low any more. With ref= every
 * Landscaping area on that reference is one shape: all cleared first, then levelled in one snake.
 */
public class LandscapeBot extends Bot {
    /* Surveys over the target height: more than this many tries without progress gives a piece up. */
    static final int TRIES = 3;

    private final List<String> notes = new ArrayList<>();
    private int dumped = 0, fills = 0;
    private float gran = Float.NaN;
    private int target;
    private double[] refz;
    /* The area of the piece being worked. */
    private Areas.Area area;
    /* The areas levelled as one, and each one's corner relative to the first one's. */
    private final List<Areas.Area> group = new ArrayList<>();
    private final List<Coord> offs = new ArrayList<>();

    /* One survey piece: the area it lies in and its tiles relative to that area's corner. */
    private static class Piece {
	final int ai;
	final haven.Area rel;
	Piece(int ai, haven.Area rel) {this.ai = ai; this.rel = rel;}
    }

    private enum Stop {IDLE, FULL, NOSOIL}

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String an = rest(args, "area"), rn = rest(args, "ref");
	Areas.Area ref;
	if(!rn.isEmpty()) {
	    ref = ctx.areas.byname(rn);
	    if((ref == null) || !ref.has(Landscape.REF, null))
		throw(new IllegalStateException("No Height reference area named " + rn));
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has(Landscape.ROLE, null) && (Landscape.ref(ctx.areas, a) == ref))
		    group.add(a);
	    }
	    if(group.isEmpty())
		throw(new IllegalStateException("No Landscaping area uses the Height reference " + ref.name));
	    group.sort(Comparator.comparing(a -> a.name.toLowerCase()));
	} else {
	    Areas.Area z = an.isEmpty() ? ctx.role(Landscape.ROLE, null) : ctx.areas.byname(an);
	    if((z == null) || !z.has(Landscape.ROLE, null))
		throw(new IllegalStateException("No Landscaping area named " + an));
	    ref = Landscape.ref(ctx.areas, z);
	    if(ref == null)
		throw(new IllegalStateException(z.name + " has no Height reference: choose one in its role settings (gear button in the Areas window)"));
	    group.add(z);
	}
	String what = (group.size() == 1) ? group.get(0).name : (ref.name + " (" + group.size() + " areas)");
	area = group.get(0);
	/* What is carried now stays all run; anything else but soil that comes in is dropped. */
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		keep.add(Inv.shortname(nm));
	}
	/* The reference's heights first: far off, its map isn't loaded. */
	haven.Area rt = ctx.arrive(ref);
	ctx.sleep(1000);
	refz = Landscape.corners(ctx.ui.sess.glob.map, rt);
	ctx.note("Height reference %s read (%d corners)", ref.name, refz.length);
	boolean clear = arg(args, "clear", "yes").toLowerCase().startsWith("y");
	/* Each area in turn: where it lies next to the others, then cleared. */
	for(int i = 0; i < group.size(); i++) {
	    ctx.check();
	    Areas.Area z = group.get(i);
	    haven.Area t = ctx.arrive(z);
	    offs.add(offset(ctx, i, t));
	    if(clear)
		clear(ctx, z, arg(args, "drop", "yes"));
	}
	/*
	 * From here on what is stuck on the cursor and won't fit back is dropped (soil, dug-up kinds, stone,
	 * clay, branches, blocks, boards...), never what was carried at the start, vessels or tools.
	 */
	ctx.junk = nm -> issoil(nm) || !kept(nm);
	List<Piece> pieces = pieces();
	List<Piece> needsoil = new ArrayList<>();
	int done = 0;
	try {
	    for(int i = 0; i < pieces.size(); i++) {
		ctx.check();
		Piece pc = pieces.get(i);
		area = group.get(pc.ai);
		haven.Area piece = abs(ctx, pc.rel);
		ctx.note("Landscaping %s: piece %d of %d%s", what, i + 1, pieces.size(), (group.size() == 1) ? "" : (" (" + area.name + ")"));
		int r = level(ctx, piece);
		if(r == 0)
		    done++;
		else if(r == 1)
		    needsoil.add(pc);
	    }
	    /* Pieces that were only low: filled with what other pieces dug, then with soil from storage. */
	    for(Piece pc : needsoil) {
		area = group.get(pc.ai);
		haven.Area piece = abs(ctx, pc.rel);
		if(fillpiece(ctx, piece))
		    done++;
	    }
	    unload(ctx, true);
	} finally {
	    Window w = Landscape.window(ctx);
	    if(w != null)
		Landscape.remove(ctx, w);
	    String s = String.format("Landscaping %s: %d of %d pieces level, %d fill surveys, %d soil dumped%s", what, done, pieces.size(), fills, dumped,
				     notes.isEmpty() ? "" : ("; " + String.join("; ", new LinkedHashSet<>(notes))));
	    ctx.log("%s", s);
	    Notify.info("%s", s);
	}
    }

    /*
     * Area i's corner relative to the first area's, from an area already placed that is loaded too
     * (areas that border each other load together). t is area i's tiles now.
     */
    private Coord offset(BotContext ctx, int i, haven.Area t) {
	if(i == 0)
	    return(Coord.z);
	for(int j = 0; j < i; j++) {
	    haven.Area o = group.get(j).tiles(ctx.lc);
	    if(o != null)
		return(t.ul.sub(o.ul).add(offs.get(j)));
	}
	throw(new IllegalStateException(group.get(i).name + " is too far from the other areas on its Height reference to be levelled with them"));
    }

    /*
     * The 31x31 pieces over the whole shape, in one snake from the first area's corner. A piece over
     * a border is cut into one piece per area, so ground outside every area is left alone.
     */
    private List<Piece> pieces() {
	haven.Area box = null;
	for(int i = 0; i < group.size(); i++) {
	    haven.Area r = haven.Area.sized(offs.get(i), group.get(i).sz);
	    box = (box == null) ? r : box.include(r);
	}
	List<Piece> ret = new ArrayList<>();
	for(haven.Area c : Sections.snake(box, Sections.SIZE)) {
	    for(int i = 0; i < group.size(); i++) {
		haven.Area in = c.overlap(haven.Area.sized(offs.get(i), group.get(i).sz));
		if(in != null)
		    ret.add(new Piece(i, in.xl(offs.get(i).inv())));
	    }
	}
	return(ret);
    }

    /* A piece, kept relative to its area's corner, placed where the area lies now. */
    private haven.Area abs(BotContext ctx, haven.Area rel) {
	haven.Area t = area.tiles(ctx.lc);
	if(t == null)
	    t = ctx.arrive(area);
	return(haven.Area.corn(rel.ul.add(t.ul), rel.br.add(t.ul)));
    }

    /* Clearing */

    /* Destroy answers given while clearing one area of the run, kept for the next. */
    private final Set<String> cyes = new HashSet<>(), cno = new HashSet<>();

    /*
     * The clearing job on a Clearing area over the same tiles ("NAME - clearing"), which it deletes once
     * everything is cleared. One left by an earlier run is used again.
     */
    private void clear(BotContext ctx, Areas.Area z, String drop) throws Exception {
	haven.Area tiles = ctx.arrive(z);
	String nm = z.name + " - clearing";
	Areas.Area c = ctx.areas.byname(nm);
	if(c == null) {
	    c = ctx.areas.create(ctx.lc, nm, tiles);
	    c.specs.add(Trees.CLEARING);
	    if(!z.folder.isEmpty())
		c.folder = z.folder;
	    ctx.areas.save();
	}
	/* Routes end where they end for the Landscaping area: its arrival waypoint, not one learned for the copy. */
	List<String> sp = new ArrayList<>();
	for(String x : c.specs) {
	    if(!Arrival.isspec(x))
		sp.add(x);
	}
	for(String x : z.specs) {
	    if(Arrival.isspec(x))
		sp.add(x);
	}
	if(!sp.equals(c.specs)) {
	    c.specs.clear();
	    c.specs.addAll(sp);
	    ctx.areas.save();
	}
	ctx.note("Clearing %s first", z.name);
	Map<String, String> ca = new LinkedHashMap<>();
	ca.put("area", nm);
	ca.put("drop", drop);
	Bot cb = BotManager.registry.get("clear").get();
	if(cb instanceof ClearBot)
	    ((ClearBot)cb).answered(cyes, cno);
	cb.run(ctx, ca);
	if(cb instanceof ClearBot) {
	    cyes.addAll(((ClearBot)cb).yes());
	    cno.addAll(((ClearBot)cb).no());
	}
    }

    /* Levelling */

    /* The target in survey steps, from the reference's heights once the first window gives gran. Throws when it isn't flat. */
    private void settarget(BotContext ctx, Window w) {
	if(!Float.isNaN(gran))
	    return;
	gran = Landscape.gran(w);
	if(Float.isNaN(gran))
	    throw(new IllegalStateException("The survey window couldn't be read"));
	int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
	for(double z : refz) {
	    int s = Landscape.steps(z, gran);
	    lo = Math.min(lo, s);
	    hi = Math.max(hi, s);
	}
	if(lo != hi) {
	    Landscape.remove(ctx, w);
	    throw(new IllegalStateException(String.format("The Height reference isn't flat: its corners go from %.1f m to %.1f m. Level it first", lo / 10.0, hi / 10.0)));
	}
	target = lo;
	ctx.note("Target height: %.1f m", target / 10.0);
    }

    /* 0: the piece is level. 1: only low corners are left (it needs soil). 2: given up. */
    private int level(BotContext ctx, haven.Area piece) throws Exception {
	Sections.enter(ctx, area, piece);
	wearshovel(ctx);
	if(!Float.isNaN(gran)) {
	    int[] off = Landscape.offlevel(ctx.ui.sess.glob.map, piece, gran, target);
	    if((off[0] == 0) && (off[1] == 0))
		return(0);
	}
	Window w = Landscape.place(ctx, piece);
	if(w == null)
	    throw(new IllegalStateException("No survey window came for the piece at " + piece.ul + " (5 surveys out already?)"));
	settarget(ctx, w);
	if(!Landscape.settarget(ctx, w, target))
	    throw(new IllegalStateException("Couldn't set the survey's height"));
	Coord2d mid = BotContext.tilecenter(piece.ul.add(piece.sz().div(2)));
	Gob fg = Landscape.flag(ctx, mid);
	long[] flag = {(fg == null) ? -1 : fg.id};
	int last = Integer.MAX_VALUE, still = 0;
	try {
	    while(true) {
		ctx.check();
		w = reopen(ctx, piece, flag);
		if(w == null) {
		    notes.add("the survey at " + piece.ul + " couldn't be opened again");
		    return(2);
		}
		Landscape.dig(ctx, w);
		Stop st = watch(ctx);
		if(st == Stop.FULL) {
		    unload(ctx, false);
		    Sections.enter(ctx, area, piece);
		    continue;
		}
		int[] off = Landscape.offlevel(ctx.ui.sess.glob.map, piece, gran, target);
		if((off[0] == 0) && (off[1] == 0))
		    return(0);
		if(off[0] == 0)
		    return(1);
		/* Stopped with stamina low: nothing left to drink, not a piece that can't be dug. */
		double stam = ctx.stamina();
		if((stam >= 0) && (stam < 0.3))
		    throw(new IllegalStateException(String.format("Out of stamina (%.0f%%) with nothing to drink at the piece at %s", stam * 100, piece.ul)));
		/* Progress is the soil still to dig going down: a big piece keeps its high corners for many rounds. */
		int dig = Landscape.todig(ctx.ui.sess.glob.map, piece, gran, target);
		if(dig < last) {
		    last = dig;
		    still = 0;
		} else if(++still >= TRIES) {
		    notes.add(off[0] + " high corners (" + dig + " to dig) left at " + piece.ul + " (unreachable or under something)");
		    return(2);
		}
	    }
	} finally {
	    Window rw = reopen(ctx, null, flag);
	    if(rw != null)
		Landscape.remove(ctx, rw);
	}
    }

    /*
     * The piece's survey window: open, else a right-click on its flag. Back from a trip the flag may not
     * be loaded yet: the character goes into the piece and waits for it. Gone (expired, removed): a new
     * survey is placed at the target. With piece null (removing at the end) only an open or loaded flag counts.
     */
    private Window reopen(BotContext ctx, haven.Area piece, long[] flag) {
	Window w = Landscape.window(ctx);
	if(w != null)
	    return(w);
	Gob g = (flag[0] < 0) ? null : ctx.ui.sess.glob.oc.getgob(flag[0]);
	if((g == null) && (piece != null)) {
	    Sections.enter(ctx, area, piece);
	    Coord2d mid = BotContext.tilecenter(piece.ul.add(piece.sz().div(2)));
	    ctx.waitfor(() -> (ctx.ui.sess.glob.oc.getgob(flag[0]) != null) || inpiece(ctx, piece, mid) != null, 10000);
	    g = ctx.ui.sess.glob.oc.getgob(flag[0]);
	    if(g == null)
		g = inpiece(ctx, piece, mid);
	    if(g == null) {
		ctx.note("The survey at %s is gone; placing a new one", piece.ul);
		w = Landscape.place(ctx, piece);
		if((w != null) && Landscape.settarget(ctx, w, target)) {
		    Gob nf = Landscape.flag(ctx, mid);
		    flag[0] = (nf == null) ? -1 : nf.id;
		    return(w);
		}
		return(null);
	    }
	    flag[0] = g.id;
	}
	return((g == null) ? null : Landscape.open(ctx, g));
    }

    /* A survey flag standing inside piece, the nearest its middle, or null. */
    private static Gob inpiece(BotContext ctx, haven.Area piece, Coord2d mid) {
	Gob f = Landscape.flag(ctx, mid);
	return(((f != null) && piece.contains(BotContext.tileof(f.rc))) ? f : null);
    }

    private static void wearshovel(BotContext ctx) {
	String err = Tools.put(ctx, Felling::isshovel, "shovel");
	if(err != null)
	    throw(new IllegalStateException("Landscaping: " + err));
    }

    /*
     * Watches the survey's digging: what isn't soil is dropped as it comes in. Ends at the room left
     * (FULL, the digging stopped), the game's "need soil" message, or 3 s with the character idle.
     */
    private Stop watch(BotContext ctx) {
	digstart(ctx);
	long start = System.currentTimeMillis(), quiet = 0;
	int free = (int)GameFacts.i("num.land.free");
	String need = GameFacts.s("msg.needsoil");
	/* Drinking doesn't stop the survey's digging: no step aside. */
	/* While a drink goes on the room is still watched: the dig is stopped there, which ends the drink too. */
	boolean[] full = {false};
	Runnable during = () -> {
	    dropextras(ctx);
	    if(!full[0] && (ctx.freeslots(ctx.maininv()) <= free)) {
		full[0] = true;
		ctx.stopaction();
	    }
	};
	try(Needs.Held h = Needs.inplace(during)) {
	    while(true) {
		ctx.check();
		dropextras(ctx);
		if(full[0] || (ctx.freeslots(ctx.maininv()) <= free)) {
		    ctx.stopaction();
		    ctx.waitstopped(600);
		    return(Stop.FULL);
		}
		String m = ctx.gui.lastmsgtext;
		if((ctx.gui.lastmsgat > start) && (m != null) && m.startsWith(need))
		    return(Stop.NOSOIL);
		long now = System.currentTimeMillis();
		if(ctx.busy())
		    quiet = 0;
		else if(quiet == 0)
		    quiet = now;
		else if(now - quiet >= 3000)
		    return(Stop.IDLE);
		ctx.sleep(200);
	    }
	}
    }

    private static boolean issoil(String res) {
	return((res != null) && res.equals(GameFacts.s("item.soil")));
    }

    /* Item names carried when the run started: never dropped. */
    private final Set<String> keep = new HashSet<>();
    /* Kinds (short names) that came into the inventory or onto the cursor while a survey dug: worms, tubers, roots. */
    private final Set<String> dug = new HashSet<>();
    /* What was in the inventory and on the cursor when the current dig began. */
    private final Set<WItem> atdig = Collections.newSetFromMap(new IdentityHashMap<>());

    /* Never dropped: soil, what was carried at the start, drinking vessels, tools. */
    private boolean kept(String nm) {
	String sn = Inv.shortname(nm);
	return(issoil(nm) || keep.contains(sn) || Arrays.asList(Needs.VESSELS).contains(sn.toLowerCase()) ||
	       Felling.isaxe(nm) || Felling.ispickaxe(nm) || Felling.isshovel(nm) || Sawing.issaw(nm));
    }

    /* A kind a survey dug up this run, and not one of the kept. */
    private boolean isdug(String nm) {
	return((nm != null) && dug.contains(Inv.shortname(nm)) && !kept(nm));
    }

    private void digstart(BotContext ctx) {
	atdig.clear();
	atdig.addAll(ctx.items(ctx.maininv()));
	if(ctx.gui.vhand != null)
	    atdig.add(ctx.gui.vhand);
    }

    /*
     * From the inventory only what the digging brought is dropped: a new item since the dig began is
     * learned as dug up, and every item of a dug-up kind is dropped (the last of a stack too). What is
     * on the cursor (no room for it) is dropped unless kept. Never the belt, equipment or what was carried.
     */
    private void dropextras(BotContext ctx) {
	WItem v = ctx.gui.vhand;
	if(v != null) {
	    String nm = BotContext.itemname(v);
	    if((nm != null) && !atdig.contains(v) && !kept(nm))
		dug.add(Inv.shortname(nm));
	    /* On the cursor: put back if there is room, dropped only when there isn't. */
	    if(isdug(nm) || !ctx.putback()) {
		v = ctx.gui.vhand;
		nm = (v == null) ? null : BotContext.itemname(v);
		if((nm != null) && (isdug(nm) || !kept(nm)))
		    ctx.dropheld();
	    }
	}
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && !atdig.contains(w) && !kept(nm))
		dug.add(Inv.shortname(nm));
	    if(isdug(nm))
		ctx.drop(w);
	}
    }

    private static int soil(BotContext ctx) {
	return(Inv.units(ctx, w -> issoil(BotContext.itemname(w))));
    }

    /* Soil */

    /*
     * Carries the soil into surveys over ground that is only low, the lowest first. With no such ground
     * left (and all, or a full inventory) it goes to a Dumping zone for soil.
     */
    private void unload(BotContext ctx, boolean all) {
	for(int round = 0; (round < 20) && (soil(ctx) > 0); round++) {
	    ctx.check();
	    haven.Area fr = lowground(ctx);
	    if(fr == null)
		break;
	    fill(ctx, fr);
	}
	if(soil(ctx) == 0)
	    return;
	if(!all && (ctx.freeslots(ctx.maininv()) > (int)GameFacts.i("num.land.free")))
	    return;
	Areas.Area dz = null;
	for(Areas.Area a : ctx.areas.all()) {
	    if(Landscape.soildump(a))
		dz = a;
	}
	if(dz == null)
	    throw(new IllegalStateException("Soil left over, no low ground left, and no Dumping zone ticked For soil from landscaping"));
	int n = soil(ctx);
	Storing.dump(ctx, dz, w -> issoil(BotContext.itemname(w)));
	dumped += n - soil(ctx);
    }

    /* Ground in the area that a survey can only fill, or null. Read from where the character stands. */
    private haven.Area lowground(BotContext ctx) {
	if(Float.isNaN(gran))
	    return(null);
	haven.Area t = area.tiles(ctx.lc);
	if(t == null)
	    return(null);
	MCache map = ctx.ui.sess.glob.map;
	int w = t.sz().x + 1, h = t.sz().y + 1;
	int[] grid = new int[w * h];
	for(int y = 0; y < h; y++) {
	    for(int x = 0; x < w; x++) {
		try {
		    grid[(y * w) + x] = Landscape.steps(map.getfz(t.ul.add(x, y)), gran);
		} catch(Loading l) {
		    /* Not loaded here: left alone, as if level. */
		    grid[(y * w) + x] = target;
		}
	    }
	}
	return(Landscape.fillrect(grid, t, target, Sections.SIZE));
    }

    /* A survey over r at the target height, dug until it is full or the soil carried runs out, then removed. */
    private void fill(BotContext ctx, haven.Area r) {
	Coord2d mid = BotContext.tilecenter(r.ul.add(r.sz().div(2)));
	ctx.walk(mid, 2 * MCache.tilesz.x);
	Window w = Landscape.place(ctx, r);
	if(w == null) {
	    notes.add("no survey window for low ground at " + r.ul);
	    return;
	}
	Landscape.settarget(ctx, w, target);
	Gob fg = Landscape.flag(ctx, mid);
	long[] flag = {(fg == null) ? -1 : fg.id};
	fills++;
	try {
	    Landscape.dig(ctx, w);
	    watch(ctx);
	} finally {
	    Window rw = reopen(ctx, null, flag);
	    if(rw != null)
		Landscape.remove(ctx, rw);
	}
    }

    /* A piece that only needs soil: what is carried, then soil from Storage areas that give it. True when level. */
    private boolean fillpiece(BotContext ctx, haven.Area piece) {
	for(int round = 0; round < 10; round++) {
	    ctx.check();
	    Sections.enter(ctx, area, piece);
	    int[] off = Landscape.offlevel(ctx.ui.sess.glob.map, piece, gran, target);
	    if((off[0] == 0) && (off[1] == 0))
		return(true);
	    if((soil(ctx) == 0) && !fetchsoil(ctx)) {
		notes.add("out of soil with " + off[1] + " low corners left at " + piece.ul);
		return(false);
	    }
	    haven.Area fr = lowground(ctx);
	    if(fr == null)
		return(false);
	    fill(ctx, fr);
	}
	return(false);
    }

    /* Soil from the Storage areas whose Take list has it, until the room left. False when none came. */
    private boolean fetchsoil(BotContext ctx) {
	String sn = GameFacts.s("item.soil");
	int free = (int)GameFacts.i("num.land.free");
	for(Areas.Area a : ctx.areas.all()) {
	    if(!a.takes(sn) && !a.takes(Inv.shortname(sn)))
		continue;
	    haven.Area t = ctx.arrive(a);
	    Taking.fromcontainers(ctx, t, w -> issoil(BotContext.itemname(w)), () -> ctx.freeslots(ctx.maininv()) - free, false);
	    Taking.frompiles(ctx, t, LandscapeBot::issoil, () -> ctx.freeslots(ctx.maininv()) - free);
	    if(soil(ctx) > 0)
		return(true);
	}
	return(false);
    }
}
