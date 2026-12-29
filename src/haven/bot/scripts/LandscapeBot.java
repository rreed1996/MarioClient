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
    private int dumped = 0, fills = 0, emptytrips = 0;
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
	/*
	 * Soil is never kept (owner): a run that was stopped leaves the character holding a load of it, and kept
	 * as "carried at the start" it could never be dumped, leaving no room to dig. Everything else carried
	 * at the start stays protected.
	 */
	if(ctx.protect.remove(Inv.shortname(GameFacts.s("item.soil"))) != null)
	    ctx.note("Soil carried from before this run will be used or dumped like dug soil");
	/* The reference's heights first: far off, its map isn't loaded. */
	haven.Area rt = ctx.arrive(ref);
	ctx.sleep(1000);
	refz = Landscape.corners(ctx.ui.sess.glob.map, rt);
	ctx.note("Height reference %s read (%d corners)", ref.name, refz.length);
	boolean clear = arg(args, "clear", "yes").toLowerCase().startsWith("y");
	/*
	 * Characters running this job at the same time on this computer work it together: each takes its
	 * own 31x31 piece from the shared list (Team), the nearest free one. Alone, the list is just its own.
	 */
	team = Team.join(ctx, "landscape-" + (rn.isEmpty() ? ("area-" + group.get(0).id) : ("ref-" + ref.id)));
	boolean[] finished = {false};
	/* A long job: asked to make way for another job, it ends at the next safe point with its soil dumped. */
	ctx.yieldable = true;
	try {
	    /* Each area in turn: where it lies next to the others, and its clearing area made. */
	    List<Areas.Area> copies = new ArrayList<>();
	    for(int i = 0; i < group.size(); i++) {
		ctx.check();
		Areas.Area z = group.get(i);
		haven.Area t = ctx.arrive(z);
		offs.add(offset(ctx, i, t));
		if(clear)
		    copies.add(clearcopy(ctx, z, t));
	    }
	    List<Piece> pieces = pieces();
	    Map<String, Piece> lv = new LinkedHashMap<>();
	    for(Piece pc : pieces)
		lv.put("L " + pc.ai + " " + pc.rel.ul + " " + pc.rel.sz(), pc);
	    /* The clearing sections: 31x31 from each area's corner. */
	    Map<String, Piece> cl = new LinkedHashMap<>();
	    if(clear) {
		for(int i = 0; i < group.size(); i++) {
		    Areas.Area g = group.get(i);
		    haven.Area whole = haven.Area.sized(Coord.z, g.sz);
		    for(haven.Area sec : Sections.snake(whole, Sections.SIZE)) {
			/* A painted area's section with no painted tiles has nothing to clear. */
			if(g.shaped() && (ShapedArea.clip(sec, ShapedArea.of(whole, g.mask)).area() == 0))
			    continue;
			cl.put("C " + i + " " + sec.ul + " " + sec.sz(), new Piece(i, sec));
		    }
		}
	    }
	    /* The clearing sections under each piece: it is levelled once they are all cleared. */
	    Map<String, List<String>> under = new HashMap<>();
	    for(Map.Entry<String, Piece> e : lv.entrySet()) {
		List<String> u = new ArrayList<>();
		for(Map.Entry<String, Piece> c : cl.entrySet()) {
		    if((c.getValue().ai == e.getValue().ai) && (c.getValue().rel.overlap(e.getValue().rel) != null))
			u.add(c.getKey());
		}
		under.put(e.getKey(), u);
	    }
	    List<String> cids = new ArrayList<>(cl.keySet()), lids = new ArrayList<>(lv.keySet());
	    ClearBot cb = null;
	    if(clear) {
		Bot b = BotManager.registry.get("clear").get();
		if(b instanceof ClearBot) {
		    cb = (ClearBot)b;
		    cb.prepare(ctx, arg(args, "drop", "yes").toLowerCase().startsWith("y"), arg(args, "logsonly", "no").toLowerCase().startsWith("y"));
		    cb.team(team);
		    ClearBot fcb = cb;
		    cbsummary = () -> fcb.any() ? fcb.summary(what, true) : null;
		}
	    }
	    java.util.function.Predicate<String> junk = ctx.junk;
	    allpieces = lv;
	    while(true) {
		ctx.check();
		ctx.yieldpoint();
		/* Clearing first, every section of every area. */
		if(cb != null) {
		    String id = team.take(cids, dist(ctx, cl), null, ClearBot.ROUNDS);
		    if(id != null) {
			Piece pc = cl.get(id);
			ctx.junk = junk;
			ctx.note("Clearing %s: section %d of %d%s", group.get(pc.ai).name, cids.indexOf(id) + 1, cids.size(), others());
			boolean[] moved = {false};
			int left = cb.section(ctx, copies.get(pc.ai), pc.rel, moved);
			if(left == 0)
			    team.finish(id, Team.DONE, "cleared");
			else
			    team.finish(id, Team.RETRY, null, moved[0] ? 1 : 4);
			continue;
		    }
		}
		/*
		 * From here on what is stuck on the cursor and won't fit back is dropped (soil, dug-up things, stone,
		 * clay, branches, blocks, boards...); what was carried at the start is kept by ctx.drop itself.
		 */
		ctx.junk = nm -> true;
		/* Then levelling, a piece once the clearing under it is finished. */
		String id = team.take(lids, dist(ctx, lv), (st, l) -> {
			for(String c : under.get(l)) {
			    Team.Piece p = st.get(c);
			    if((p == null) || (!p.finished() && (p.tries < ClearBot.ROUNDS)))
				return(false);
			}
			return(!touching(st, l));
		    }, LTRIES);
		if(id != null) {
		    Piece pc = lv.get(id);
		    area = group.get(pc.ai);
		    haven.Area piece = abs(ctx, pc.rel);
		    mine = id;
		    try {
			ctx.note("Landscaping %s: piece %d of %d%s%s", what, lids.indexOf(id) + 1, lids.size(), (group.size() == 1) ? "" : (" (" + area.name + ")"), others());
			if(cb != null)
			    cb.destroyin(ctx, copies.get(pc.ai), pc.rel);
			int r;
			try {
			    r = level(ctx, piece);
			} catch(NoSurvey e) {
			    /* Handed back for a later try; the job goes on with another piece. */
			    notes.add(e.getMessage());
			    ctx.log("Landscaping: %s; the piece is handed back and another one taken", e.getMessage());
			    team.finish(id, Team.RETRY, null);
			    continue;
			}
			team.finish(id, (r == 0) ? Team.DONE : (r == 1) ? Team.LOW : Team.GAVE, (r == 0) ? "level" : null);
		    } finally {
			mine = null;
		    }
		    continue;
		}
		/* Last the pieces that were only low, once every piece has been dug: filled with what was dug, then soil from storage. */
		Team.State st = team.look();
		boolean dug = true;
		for(String l : lids) {
		    if(!lfinal(st, l) && !st.state(l).equals(Team.LOW))
			dug = false;
		}
		if(dug) {
		    String low = null;
		    for(String l : nearest(ctx, lv, lids)) {
			if(st.state(l).equals(Team.LOW) && team.takeif(l, this::touching, Team.LOW)) {
			    low = l;
			    break;
			}
		    }
		    if(low != null) {
			Piece pc = lv.get(low);
			area = group.get(pc.ai);
			haven.Area piece = abs(ctx, pc.rel);
			mine = low;
			try {
			    ctx.note("Landscaping %s: filling the low piece at %s%s", what, piece.ul, others());
			    boolean ok = fillpiece(ctx, piece);
			    team.finish(low, ok ? Team.DONE : Team.GAVE, ok ? "level" : null);
			} finally {
			    mine = null;
			}
			continue;
		    }
		}
		/* Nothing free: finished when nothing is held either, else wait for the others. */
		if(settled(team.look(), cids, lids))
		    break;
		unload(ctx, true);
		ctx.note("Landscaping %s: every free piece is taken; waiting for%s", what, others());
		team.waitchange(ctx);
	    }
	    unload(ctx, true);
	    finished[0] = true;
	} catch(BotContext.Yield e) {
	    /*
	     * Stepping aside: the piece held goes back on the list as it is (Team.leave), the survey is
	     * removed, and the soil carried goes to the Dumping zone so the next job starts with an empty
	     * inventory. Asked again meanwhile changes nothing.
	     */
	    ctx.yieldable = false;
	    ctx.note("Landscaping %s: stepping aside for another job; dumping %d soil first", what, soil(ctx));
	    mine = null;
	    Window sw = Landscape.window(ctx);
	    if(sw != null)
		Landscape.remove(ctx, sw);
	    try {
		if(soil(ctx) > 0)
		    dumpsoil(ctx);
	    } catch(IllegalStateException de) {
		notes.add("stepping aside, the soil couldn't be dumped: " + de.getMessage());
	    }
	    ctx.mgr().yielded = true;
	} finally {
	    Window w = Landscape.window(ctx);
	    if(w != null)
		Landscape.remove(ctx, w);
	    String me = team.who;
	    String mys = String.format("%s on %s: %d fill surveys, %d soil dumped%s", me, what, fills, dumped,
				       notes.isEmpty() ? "" : ("; " + String.join("; ", new LinkedHashSet<>(notes))));
	    ctx.log("Landscaping %s", mys);
	    team.change(st -> {
		    st.add("fills", fills);
		    st.add("dumped", dumped);
		    if(!notes.isEmpty())
			st.kv.put("notes|" + me, String.join("; ", new LinkedHashSet<>(notes)));
		    String cs = (cbsummary == null) ? null : cbsummary.get();
		    if(cs != null)
			st.kv.put("clearsum|" + me, cs);
		    return(null);
		});
	    List<String> post = new ArrayList<>();
	    boolean[] all = {false};
	    team.leave(st -> {
		    all[0] = finished[0] && settled(st, new ArrayList<>(cleared(st)), new ArrayList<>(allpieces.keySet()));
		    post.addAll(teamsummary(st, what, all[0]));
		    /* The Discord questions of the run, whoever asked them, are given up. */
		    for(Map.Entry<String, String> e : st.kv.entrySet()) {
			if(e.getKey().startsWith("ask|")) {
			    try {
				Notify.forget(Integer.parseInt(e.getValue().split(",")[0]));
			    } catch(RuntimeException ex) {
			    }
			}
		    }
		});
	    if(!post.isEmpty()) {
		if(all[0]) {
		    /* The clearing areas go once the job is through; stopped early they are kept for the next run. */
		    ctx.areas.refresh();
		    for(Areas.Area z : group) {
			Areas.Area c = ctx.areas.byname(z.name + " - clearing");
			if(c != null)
			    ctx.areas.remove(c);
		    }
		    team.forget();
		}
		Notify.infoblock(post);
	    }
	}
    }

    /* The team working this job, the piece this character holds, and every levelling piece by id. */
    private Team team;
    private String mine = null;
    private Map<String, Piece> allpieces = new LinkedHashMap<>();
    private java.util.function.Supplier<String> cbsummary = null;

    /* The others working the job, for notes: " (with Luigi)". */
    private String others() {
	List<String> o = team.look().active();
	o.remove(team.who);
	return(o.isEmpty() ? "" : (" (with " + String.join(", ", o) + ")"));
    }

    /* The clearing section ids in a state (from the list as it is). */
    private static Set<String> cleared(Team.State st) {
	Set<String> ret = new LinkedHashSet<>();
	for(String id : st.pieces.keySet()) {
	    if(id.startsWith("C "))
		ret.add(id);
	}
	return(ret);
    }

    /* Nothing left to do: every clearing section finished or out of tries, every piece levelled or given up, nothing held. */
    private static boolean settled(Team.State st, List<String> cids, List<String> lids) {
	for(String c : cids) {
	    Team.Piece p = st.get(c);
	    if((p == null) || p.held() || (!p.finished() && (p.tries < ClearBot.ROUNDS)))
		return(false);
	}
	for(String l : lids) {
	    if(!lfinal(st, l))
		return(false);
	}
	return(true);
    }

    /* Tries at placing a survey over a piece before it is given up. */
    static final int LTRIES = 3;

    /* A levelling piece finished with: level, given up, or out of survey tries. */
    private static boolean lfinal(Team.State st, String l) {
	String s = st.state(l);
	if(s.equals(Team.DONE) || s.equals(Team.GAVE))
	    return(true);
	Team.Piece p = st.get(l);
	return(s.isEmpty() && (p != null) && (p.tries >= LTRIES));
    }

    /* No survey could be placed over a piece (thrown by level): the piece is tried again later. */
    static class NoSurvey extends RuntimeException {
	NoSurvey(String msg) {super(msg);}
    }

    /*
     * Another character holds a levelling piece touching piece l (side or corner): surveys sharing an
     * edge count as overlapping in the game, so l waits until that one is finished.
     */
    private boolean touching(Team.State st, String l) {
	Piece me = allpieces.get(l);
	if(me == null)
	    return(false);
	haven.Area mine0 = me.rel.xl(offs.get(me.ai));
	haven.Area near = haven.Area.corn(mine0.ul.sub(1, 1), mine0.br.add(1, 1));
	for(Map.Entry<String, Piece> e : allpieces.entrySet()) {
	    if(e.getKey().equals(l))
		continue;
	    Team.Piece tp = st.get(e.getKey());
	    if((tp == null) || !tp.held() || tp.who.equals(team.who))
		continue;
	    Piece o = e.getValue();
	    if(near.overlap(o.rel.xl(offs.get(o.ai))) != null)
		return(true);
	}
	return(false);
    }


    /* The summary the last character to finish posts: pieces level, and who did how many. */
    private List<String> teamsummary(Team.State st, String what, boolean all) {
	int done = 0;
	for(String l : allpieces.keySet()) {
	    if(st.state(l).equals(Team.DONE))
		done++;
	}
	List<String> who = new ArrayList<>(st.members.keySet());
	List<String> lines = new ArrayList<>();
	lines.add(String.format("Landscaping %s%s: %d of %d pieces level, %d fill surveys, %d soil dumped",
				what, all ? "" : " stopped", done, allpieces.size(), st.count("fills"), st.count("dumped")));
	if(who.size() > 1) {
	    List<String> per = new ArrayList<>();
	    for(String w : who) {
		int c = st.count("cleared|" + w), l = st.count("level|" + w);
		per.add(String.format("%s %d levelled%s", w, l, (c > 0) ? String.format(", %d sections cleared", c) : ""));
	    }
	    lines.add("Team: " + String.join("; ", per));
	}
	for(String w : who) {
	    String c = st.kv.get("clearsum|" + w);
	    if(c != null)
		lines.add(((who.size() > 1) ? (w + ": ") : "") + c);
	    String n = st.kv.get("notes|" + w);
	    if(n != null)
		lines.add(((who.size() > 1) ? (w + ": ") : "") + n);
	}
	return(lines);
    }

    /* Where the character stands, relative to the first area's corner; null when that isn't known. */
    private Coord here(BotContext ctx) {
	try {
	    haven.Area t = group.get(0).tiles(ctx.lc);
	    Coord2d me = ctx.mypos();
	    if((t == null) || (me == null))
		return(null);
	    return(BotContext.tileof(me).sub(t.ul));
	} catch(Loading l) {
	    return(null);
	}
    }

    /* Distance from the character to each piece's middle (the snake's order when not known). */
    private java.util.function.ToDoubleFunction<String> dist(BotContext ctx, Map<String, Piece> ps) {
	Coord me = here(ctx);
	List<String> order = new ArrayList<>(ps.keySet());
	return(id -> {
		Piece pc = ps.get(id);
		if(me == null)
		    return(order.indexOf(id));
		Coord mid = pc.rel.ul.add(pc.rel.sz().div(2)).add(offs.get(pc.ai));
		return(mid.dist(me));
	    });
    }

    private List<String> nearest(BotContext ctx, Map<String, Piece> ps, List<String> ids) {
	java.util.function.ToDoubleFunction<String> d = dist(ctx, ps);
	List<String> ret = new ArrayList<>(ids);
	ret.sort(Comparator.comparingDouble(d));
	return(ret);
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
		/* A painted area: one piece per fully painted rectangle, so unpainted tiles are left alone. */
		Areas.Area g = group.get(i);
		for(haven.Area pr : ShapedArea.rects(ShapedArea.of(haven.Area.sized(offs.get(i), g.sz), g.shaped() ? g.mask : null))) {
		    haven.Area in = c.overlap(pr);
		    if(in != null)
			ret.add(new Piece(i, in.xl(offs.get(i).inv())));
		}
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

    /*
     * The Clearing area over the same tiles as z ("NAME - clearing") that the clearing works through,
     * made here when no earlier run left one. Made under the team's lock, so two characters starting
     * together make only one.
     */
    private Areas.Area clearcopy(BotContext ctx, Areas.Area z, haven.Area tiles) {
	String nm = z.name + " - clearing";
	return(team.change(st -> {
		    ctx.areas.refresh();
		    Areas.Area c = ctx.areas.byname(nm);
		    if(c == null) {
			c = ctx.areas.create(ctx.lc, nm, tiles);
			c.specs.add(Trees.CLEARING);
			if(!z.folder.isEmpty())
			    c.folder = z.folder;
			ctx.areas.save();
		    }
		    /* The clearing copy covers the same painted tiles. */
		    boolean[] zm = z.shaped() ? z.mask.clone() : null;
		    if(c.sz.equals(z.sz) && !Arrays.equals(c.mask, zm)) {
			c.mask = zm;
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
		    return(c);
		}));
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
	    throw(new NoSurvey("no survey window came for the piece at " + piece.ul + " (ground surveyed by someone else, or 5 surveys out already)"));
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
		ctx.yieldpoint();
		w = reopen(ctx, piece, flag);
		if(w == null) {
		    notes.add("the survey at " + piece.ul + " couldn't be opened again");
		    return(2);
		}
		Landscape.dig(ctx, w);
		Stop st = watch(ctx);
		ctx.yieldpoint();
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
		/* Asked to step aside: the digging is stopped as when full, and the piece's loop ends the work. */
		if(full[0] || ctx.yieldasked() || (ctx.freeslots(ctx.maininv()) <= free)) {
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

    /* Kinds (short names) that came into the inventory or onto the cursor while a survey dug: worms, tubers, roots. */
    private final Set<String> dug = new HashSet<>();
    /* What was in the inventory and on the cursor when the current dig began. */
    private final Set<WItem> atdig = Collections.newSetFromMap(new IdentityHashMap<>());

    private void digstart(BotContext ctx) {
	atdig.clear();
	atdig.addAll(ctx.items(ctx.maininv()));
	if(ctx.gui.vhand != null)
	    atdig.add(ctx.gui.vhand);
    }

    /*
     * Everything but soil that comes into the inventory or onto the cursor while a survey digs is dug
     * up, whatever it is (a lost flask too), and dropped where the character stands, as is every item
     * of a kind dug up before (the last of a stack). What was carried at the start stays: ctx.drop
     * refuses to take the number of a kind below what the job started with.
     */
    private void dropextras(BotContext ctx) {
	WItem v = ctx.gui.vhand;
	if(v != null) {
	    String nm = BotContext.itemname(v);
	    if((nm != null) && !issoil(nm) && !atdig.contains(v))
		dug.add(Inv.shortname(nm));
	    if((nm != null) && !issoil(nm) && (dug.contains(Inv.shortname(nm)) || !ctx.putback()))
		ctx.dropheld();
	}
	/* The ones that just came first, so a kind also carried from the start loses the new one. */
	List<WItem> inv = new ArrayList<>(ctx.items(ctx.maininv()));
	inv.sort(Comparator.comparing(w -> atdig.contains(w)));
	for(WItem w : inv) {
	    String nm = BotContext.itemname(w);
	    if((nm == null) || issoil(nm))
		continue;
	    if(!atdig.contains(w))
		dug.add(Inv.shortname(nm));
	    if(dug.contains(Inv.shortname(nm)))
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
	/* Low ground in the piece this character holds. */
	if(mine != null) {
	    haven.Area own = abs(ctx, allpieces.get(mine).rel);
	    for(int round = 0; (round < 20) && (soil(ctx) > 0); round++) {
		ctx.check();
		haven.Area fr = lowground(ctx, own);
		if(fr == null)
		    break;
		fill(ctx, fr);
	    }
	}
	/* Then pieces only low that nobody holds, each taken while it is filled so no other character works it then. */
	if((soil(ctx) > 0) && (all || (ctx.freeslots(ctx.maininv()) <= (int)GameFacts.i("num.land.free")))) {
	    Areas.Area was = area;
	    try {
		Team.State st = team.look();
		for(String l : nearest(ctx, allpieces, new ArrayList<>(allpieces.keySet()))) {
		    if(soil(ctx) == 0)
			break;
		    if(l.equals(mine) || !st.state(l).equals(Team.LOW) || !team.takeif(l, this::touching, Team.LOW))
			continue;
		    Piece pc = allpieces.get(l);
		    area = group.get(pc.ai);
		    boolean level = false;
		    try {
			haven.Area piece = abs(ctx, pc.rel);
			Sections.enter(ctx, area, piece);
			for(int round = 0; (round < 20) && (soil(ctx) > 0); round++) {
			    ctx.check();
			    haven.Area fr = lowground(ctx, piece);
			    if(fr == null)
				break;
			    fill(ctx, fr);
			}
			int[] off = Landscape.offlevel(ctx.ui.sess.glob.map, piece, gran, target);
			level = (off[0] == 0) && (off[1] == 0);
		    } finally {
			team.finish(l, level ? Team.DONE : Team.LOW, level ? "level" : null);
		    }
		}
	    } finally {
		area = was;
	    }
	}
	if(soil(ctx) == 0)
	    return;
	if(!all && (ctx.freeslots(ctx.maininv()) > (int)GameFacts.i("num.land.free")))
	    return;
	dumpsoil(ctx);
    }

    /* The soil carried goes to the Dumping zone for soil. */
    private void dumpsoil(BotContext ctx) {
	Areas.Area dz = null;
	for(Areas.Area a : ctx.areas.all()) {
	    if(Landscape.soildump(a))
		dz = a;
	}
	if(dz == null)
	    throw(new IllegalStateException("Soil left over, no low ground left, and no Dumping zone ticked For soil from landscaping"));
	int n = soil(ctx);
	Storing.dump(ctx, dz, w -> issoil(BotContext.itemname(w)));
	int gone = n - soil(ctx);
	dumped += gone;
	/* A trip that dropped nothing leaves no room to dig: twice running, the job stops and says so, never looping. */
	if(gone > 0)
	    emptytrips = 0;
	else if(++emptytrips >= 2)
	    throw(new IllegalStateException("Two trips to dumping zone " + dz.name + " dropped no soil (" + n + " still carried); stopping so the character doesn't walk back and forth. Check that the zone can be reached and has free ground"));
	else
	    ctx.note("The trip to dumping zone %s dropped no soil (%d still carried); trying once more", dz.name, n);
    }

    /*
     * Ground in the area that a survey can only fill, inside within (its corners all inside), or null.
     * Read from where the character stands.
     */
    private haven.Area lowground(BotContext ctx, haven.Area within) {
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
		/* A corner that touches no painted tile of a painted area counts as level: that ground is left alone. */
		if((t instanceof ShapedArea) && !t.contains(t.ul.add(x, y)) && !t.contains(t.ul.add(x - 1, y)) &&
		   !t.contains(t.ul.add(x, y - 1)) && !t.contains(t.ul.add(x - 1, y - 1))) {
		    grid[(y * w) + x] = target;
		    continue;
		}
		/* Not a corner of the piece worked: left alone, another character may be working there. */
		if((within != null) && !(within.contains(t.ul.add(x, y)) || within.contains(t.ul.add(x - 1, y)) ||
					 within.contains(t.ul.add(x, y - 1)) || within.contains(t.ul.add(x - 1, y - 1)))) {
		    grid[(y * w) + x] = target;
		    continue;
		}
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
	/* Asked to step aside: no new fill survey; the soil carried goes to the Dumping zone instead. */
	ctx.yieldpoint();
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
	    haven.Area fr = lowground(ctx, piece);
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
