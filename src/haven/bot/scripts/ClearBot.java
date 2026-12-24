package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * clear area=NAME drop=no logsonly=no
 * Empties a Clearing area of boulders, bushes, logs, trees and stumps, without replanting. When it
 * has cleared everything, the area is deleted; stopped early, it is kept.
 */
public class ClearBot extends Bot {
    /* Tries before an object is given up, and rounds at most. */
    static final int GIVEUP = 5, ROUNDS = 12;

    private final Map<Long, Integer> fails = new HashMap<>();
    private final Set<String> givenup = new LinkedHashSet<>();
    /* Item names this job brought into the inventory; what was carried at the start is never touched. */
    private final Set<String> mine = new TreeSet<>(), atstart = new HashSet<>();
    /* Stone names chipped off boulders, dropped at once with drop=yes. */
    private final Set<String> stone = new TreeSet<>();
    /* Item names taken out of squirrel caches, also dropped at once with drop=yes. */
    private final Set<String> cached = new TreeSet<>();
    private final List<String> notes = new ArrayList<>();
    private boolean drop;
    /* Nothing gathered from trees and bushes, and what they drop left lying; logs still stored (logsonly=yes). */
    private boolean leave;
    private int ncaches, nboulders, nbushes, ntrees, nstumps, nstacked, nsawn, nboards, nblocked;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String an = arg(args, "area", "");
	prepare(ctx, arg(args, "drop", "no").toLowerCase().startsWith("y"), arg(args, "logsonly", "no").toLowerCase().startsWith("y"));
	if(!an.isEmpty()) {
	    Areas.Area z = ctx.areas.byname(an);
	    if(z == null)
		throw(new IllegalStateException("No area named " + an));
	    try {
		clearone(ctx, z, false);
	    } catch(LogsFull e) {
	    }
	    return;
	}
	/* No area named: every Clearing area, the nearest first, each once (one stopped early stays for the next run). */
	ctx.role(Trees.CLEARING, null);
	Set<Integer> tried = new HashSet<>();
	while(true) {
	    ctx.check();
	    List<Areas.Area> left = new ArrayList<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if((Trees.clearing(a) != null) && !tried.contains(a.id))
		    left.add(a);
	    }
	    if(left.isEmpty())
		break;
	    Areas.Area z = ctx.areas.nearest(ctx.lc, left);
	    if(z == null)
		z = left.get(0);
	    tried.add(z.id);
	    try {
		clearone(ctx, z, true);
	    } catch(LogsFull e) {
		/* The summary already said so: no more areas until the Logs area has room. */
		return;
	    }
	    reset();
	}
    }

    /* The counts and notes of one area, cleared for the next. */
    private void reset() {
	ncaches = nboulders = nbushes = ntrees = nstumps = nstacked = nsawn = nboards = nblocked = ndestroyed = 0;
	fails.clear();
	givenup.clear();
	blocked.clear();
	notes.clear();
	drops.clear();
    }

    /*
     * Clears Clearing area z; deleted once everything is cleared. Characters running this on the same
     * area at the same time on this computer work it together (Team): each takes the nearest free
     * 31x31 section. Alone, the list is just its own. A section is passed over once it has had ROUNDS
     * tries (a pass where nothing moved counts as 4).
     */
    /*
     * moveon (no area named, every Clearing area to do): with no free section left and the rest held by
     * others, the character leaves this area to them and goes on to the next (Robert, 2026-12-23).
     */
    private void clearone(BotContext ctx, Areas.Area z, boolean moveon) throws Exception {
	if(Trees.clearing(z) == null)
	    throw(new IllegalStateException(z.name + " doesn't have the Clearing role"));
	haven.Area tiles = ctx.arrive(z);
	area = z;
	/* Sections kept relative to the area's corner: its tiles are read again each time. */
	List<haven.Area> secs = Sections.snake(haven.Area.sized(Coord.z, tiles.sz()), Sections.SIZE);
	Map<String, haven.Area> byid = new LinkedHashMap<>();
	for(haven.Area rel : secs)
	    byid.put("C " + rel.ul + " " + rel.sz(), rel);
	List<String> ids = new ArrayList<>(byid.keySet());
	Team t = Team.join(ctx, "clear-area-" + z.id);
	team(t);
	boolean finished = false, handed = false;
	boolean[] all = {false};
	try {
	    while(true) {
		ctx.check();
		String id = t.take(ids, secdist(ctx, z, byid, ids), null, ROUNDS);
		if(id != null) {
		    haven.Area rel = byid.get(id);
		    if(ids.size() > 1)
			ctx.note("Clearing %s: section %d of %d%s", z.name, ids.indexOf(id) + 1, ids.size(), others(t));
		    boolean[] moved = {false};
		    int left = section(ctx, z, rel, moved);
		    if(left == 0)
			t.finish(id, Team.DONE, "cleared");
		    else
			t.finish(id, Team.RETRY, null, moved[0] ? 1 : 4);
		    continue;
		}
		/* Nothing free: finished when nothing is held either, else wait for the others. */
		if(settled(t.look(), ids))
		    break;
		if(moveon) {
		    ctx.note("Clearing %s: the sections left are being worked%s; going on to the next Clearing area", z.name, others(t));
		    handed = true;
		    break;
		}
		ctx.note("Clearing %s: every free section is taken; waiting for the others%s", z.name, others(t));
		t.waitchange(ctx);
	    }
	    finished = true;
	    /* Questions still open: up to 5 minutes from each question for its answer, then the kinds answered yes are destroyed (by one character). */
	    if(!handed && waitanswers(ctx) && t.once("destroy")) {
		for(haven.Area rel : secs)
		    destroyin(ctx, z, rel);
	    }
	} finally {
	    boolean last = t.leave(st -> {
		    all[0] = cleared(st, ids);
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
	    team = null;
	    /* Its area goes only once everything is cleared; a run stopped early leaves it for the next. */
	    if(last && all[0]) {
		ctx.areas.remove(z);
		t.forget();
	    }
	    String s = summary(handed ? (z.name + " (the rest left to the others)") : z.name, finished && !handed && (last ? all[0] : cleared(t.look(), ids)));
	    ctx.log("%s", s);
	    /* Handed on without doing anything there: nothing to say. */
	    if(!handed || any())
		Notify.info("%s", s);
	    forgetquestions();
	}
    }

    /* Every section finished or out of tries, and none held. */
    private static boolean settled(Team.State st, List<String> ids) {
	for(String id : ids) {
	    Team.Piece p = st.get(id);
	    if((p == null) || p.held() || (!p.finished() && (p.tries < ROUNDS)))
		return(false);
	}
	return(true);
    }

    /* Every section cleared. */
    private static boolean cleared(Team.State st, List<String> ids) {
	for(String id : ids) {
	    if(!st.state(id).equals(Team.DONE))
		return(false);
	}
	return(true);
    }

    /* " (with NAME, ...)" for the other characters working the same area, else "". */
    private static String others(Team t) {
	List<String> o = t.look().active();
	o.remove(t.who);
	return(o.isEmpty() ? "" : (" (with " + String.join(", ", o) + ")"));
    }

    /* How far each section's middle is from the character, in tiles (the list's order when the area isn't loaded). */
    private static java.util.function.ToDoubleFunction<String> secdist(BotContext ctx, Areas.Area z, Map<String, haven.Area> byid, List<String> ids) {
	haven.Area tiles = z.tiles(ctx.lc);
	Gob pl = ctx.player();
	if((tiles == null) || (pl == null))
	    return(id -> ids.indexOf(id));
	Coord me = BotContext.tileof(pl.rc);
	return(id -> {
		haven.Area rel = byid.get(id);
		return(tiles.ul.add(rel.ul).add(rel.sz().div(2)).dist(me));
	    });
    }

    /* What is carried at the start is noted and kept; the cursor and the tool swap room are checked. */
    public void prepare(BotContext ctx, boolean drop) {
	prepare(ctx, drop, false);
    }

    /* With logsonly, nothing is taken from trees and bushes and what they drop is left lying; logs still go to a Logs area. */
    public void prepare(BotContext ctx, boolean drop, boolean logsonly) {
	this.drop = drop;
	this.leave = drop || logsonly;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		atstart.add(nm);
	}
	/* Something left on the cursor (a run closed mid-work) blocks every tool swap. */
	if(ctx.holding()) {
	    ctx.putback();
	    if(ctx.holding())
		throw(new IllegalStateException("Something is on the cursor and doesn't fit back in the inventory: put it away and start again"));
	}
	/*
	 * The axe, saw, pickaxe and shovel are swapped through the belt or the inventory: with no room for the
	 * one in the hands every chop fails, so the run doesn't start. What was carried at the start is never dropped.
	 */
	if(!EquipSets.swaproom(ctx))
	    throw(new IllegalStateException("No room to swap tools (axe, saw, shovel): free a belt slot or some inventory space and start again"));
    }

    /* One pass over the section sec of area z: every step, in order. */
    private void work(BotContext ctx, Areas.Area z, Trees.Farm side, Coord2d mid) throws Exception {
	gatherall(ctx);
	felltrees(ctx, z, side, mid);
	stumpsandbushes(ctx, side);
	/*
	 * Trees whose landing strip was blocked by a stump, bush or log that is gone now: tried again
	 * here, while something still comes down, rather than a whole round later.
	 */
	for(int again = 0; (again < 5) && !waiting.isEmpty(); again++) {
	    int was = progress();
	    waiting.clear();
	    felltrees(ctx, z, side, mid);
	    stumpsandbushes(ctx, side);
	    if(progress() == was)
		break;
	}
	boulders(ctx, z);
	caches(ctx, z);
	unhandled(ctx);
	logs(ctx, z, mid);
	putaway(ctx);
    }

    /* Several characters clearing together: questions are shared, one per kind for the whole team. */
    private Team team = null;

    public void team(Team t) {this.team = t;}

    /*
     * One pass over one section of Clearing area z (rel: its tiles relative to the area's corner), for
     * a team that hands out sections. Returns what is still to clear there (0: cleared), and in moved
     * whether anything was removed or failed on this pass.
     */
    public int section(BotContext ctx, Areas.Area z, haven.Area rel, boolean[] moved) throws Exception {
	Trees.Farm side = Trees.clearing(z);
	if(side == null)
	    throw(new IllegalStateException(z.name + " doesn't have the Clearing role"));
	area = z;
	sec = rel;
	seen = false;
	thisround.clear();
	waiting.clear();
	haven.Area tiles = z.tiles(ctx.lc);
	if(tiles == null)
	    tiles = ctx.arrive(z);
	if(ShapedArea.clip(rel.xl(tiles.ul), tiles).area() == 0)
	    return(0);
	Coord2d mid = BotContext.tilecenter(tiles.ul.add(tiles.sz().div(2)));
	int before = progress();
	work(ctx, z, side, mid);
	if(moved != null)
	    moved[0] = (progress() != before) || !thisround.isEmpty();
	return(left(ctx, z));
    }

    /* Kinds answered yes destroyed in a section of z (rel to its corner); new kinds are asked about. */
    public void destroyin(BotContext ctx, Areas.Area z, haven.Area rel) throws Exception {
	area = z;
	sec = rel;
	seen = false;
	unhandled(ctx);
    }

    /* What this character did, for the job's summary. */
    public String summary(String name, boolean done) {
	return(String.format("Clearing %s%s: %d caches, %d boulders, %d bushes, %d trees, %d stumps removed; %d logs stacked, %d sawn into %d boards (dropped), %d chopped into blocks%s%s",
			     name, done ? " done" : " stopped", ncaches, nboulders, nbushes, ntrees, nstumps, nstacked, nsawn, nboards, nblocked,
			     (givenup.isEmpty() ? "" : ("; given up: " + String.join(", ", givenup))) +
			     (blocked.isEmpty() ? "" : ("; not felled, landing strip blocked: " + String.join(", ", blocked.values()))) +
			     ((ndestroyed == 0) ? "" : ("; " + ndestroyed + " other objects destroyed")) +
			     (no.isEmpty() ? "" : ("; left as answered: " + String.join(", ", shortnames(no)))) +
			     (unanswered().isEmpty() ? "" : ("; no answer, left: " + String.join(", ", unanswered()))),
			     notes.isEmpty() ? "" : ("; " + String.join("; ", new LinkedHashSet<>(notes)))));
    }

    /* Something was cleared by this character. */
    public boolean any() {return(progress() + ndestroyed > 0);}

    /* The Discord questions asked, given up once the job is over. */
    public void forgetquestions() {
	for(int n : asked.values())
	    Notify.forget(n);
    }

    /* Objects it doesn't handle: asked about in Discord, one question per kind and run */

    /* Kinds asked about (resource name -> question number), and the answers come in. */
    private final Map<String, Integer> asked = new LinkedHashMap<>();
    /* When each kind was asked: no answer in NOANSWER ms counts as no, and a later answer is ignored. */
    private final Map<String, Long> askedat = new HashMap<>();
    static final long NOANSWER = 5 * 60000L;
    private final Set<String> yes = new LinkedHashSet<>(), no = new LinkedHashSet<>();

    /* Kinds answered in an earlier clearing of the same run (several areas levelled as one): not asked again. */
    public void answered(Set<String> y, Set<String> n) {
	yes.addAll(y);
	no.addAll(n);
    }

    public Set<String> yes() {return(yes);}
    public Set<String> no() {return(no);}
    private int ndestroyed;

    private static List<String> shortnames(Collection<String> res) {
	List<String> ret = new ArrayList<>();
	for(String r : res)
	    ret.add(Inv.shortname(r));
	return(ret);
    }

    private List<String> unanswered() {
	List<String> ret = new ArrayList<>();
	for(String k : asked.keySet()) {
	    if(!yes.contains(k) && !no.contains(k))
		ret.add(Inv.shortname(k));
	}
	return(ret);
    }

    private void answers(BotContext ctx) {
	for(Map.Entry<String, Integer> e : asked.entrySet()) {
	    if(yes.contains(e.getKey()) || no.contains(e.getKey()))
		continue;
	    String a = Notify.answer(e.getValue());
	    if("yes".equals(a)) {
		yes.add(e.getKey());
	    } else if("no".equals(a)) {
		no.add(e.getKey());
	    } else {
		Long at = askedat.get(e.getKey());
		if((at != null) && (System.currentTimeMillis() - at >= NOANSWER)) {
		    no.add(e.getKey());
		    ctx.log("Clearing: no answer about %s (#%d) in 5 minutes; counted as no", Inv.shortname(e.getKey()), e.getValue());
		}
	    }
	}
    }

    /* Something solid the job has no step for: not a creature, a carried thing, a survey flag or the character. */
    private boolean other(BotContext ctx, Gob g) {
	String r = BotContext.resname(g);
	if((r == null) || clearable(r) || (GobBox.creature(r) != null) || BotContext.carried(g))
	    return(false);
	if(r.equals(GameFacts.s("obj.survobj")))
	    return(false);
	Gob pl = ctx.player();
	if((pl != null) && (pl.id == g.id))
	    return(false);
	return(!ClearPath.hitboxes(g).isEmpty());
    }

    /*
     * In the section: kinds answered yes are destroyed (Destroy, the pickaxe worn); a kind not asked
     * about yet gets its question with a picture, taken standing near one of them. The job goes on meanwhile.
     */
    private void unhandled(BotContext ctx) throws Exception {
	answers(ctx);
	haven.Area tiles = here(ctx);
	Map<String, List<Gob>> kinds = new LinkedHashMap<>();
	for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(g -> other(ctx, g) && !skipped(g))))
	    kinds.computeIfAbsent(BotContext.resname(g), k -> new ArrayList<>()).add(g);
	for(Map.Entry<String, List<Gob>> e : kinds.entrySet()) {
	    ctx.check();
	    String k = e.getKey();
	    if(yes.contains(k)) {
		for(Gob g : e.getValue()) {
		    if(Felling.destroyobj(ctx, g, Felling::ispickaxe, "pickaxe"))
			ndestroyed++;
		    else
			failed(g);
		}
	    } else if(!asked.containsKey(k) && !no.contains(k)) {
		/* In a team the question about a kind is asked once: the others use its number. */
		if(team != null) {
		    String v = team.get("ask|" + k);
		    if(v != null) {
			String[] p = v.split(",");
			try {
			    asked.put(k, Integer.parseInt(p[0]));
			    askedat.put(k, Long.parseLong(p[1]));
			} catch(RuntimeException ex) {
			}
			continue;
		    }
		    if(!team.once("ask|" + k))
			continue;
		}
		Gob g = ctx.nearest(e.getValue());
		ctx.approach(g, 3 * MCache.tilesz.x);
		ctx.sleep(1000);
		java.nio.file.Path png = Store.dir().resolve("question.png");
		AutoRun.grab(ctx.ui, png);
		String name = Inv.shortname(k);
		int n = Notify.ask(String.format("Clearing %s: should this object be destroyed? **%s** (%d here, at %s). A yes destroys this kind for the rest of the run.",
						   area.name, name, e.getValue().size(), BotContext.tileof(g.rc)),
				   java.nio.file.Files.exists(png) ? png : null);
		if(n > 0) {
		    asked.put(k, n);
		    askedat.put(k, System.currentTimeMillis());
		    if(team != null)
			team.put("ask|" + k, n + "," + System.currentTimeMillis());
		    ctx.note("Asked in Discord (#%d) whether to destroy %s", n, name);
		}
	    }
	}
    }

    /* Until every open question is answered or has passed its 5 minutes. True when a kind was answered yes. */
    private boolean waitanswers(BotContext ctx) {
	long end = System.currentTimeMillis() + NOANSWER + 60000L;
	answers(ctx);
	if(!unanswered().isEmpty())
	    ctx.log("Clearing done but for the questions in Discord: waiting up to 5 minutes for answers about %s", String.join(", ", unanswered()));
	while(!unanswered().isEmpty() && (System.currentTimeMillis() < end)) {
	    ctx.check();
	    /* Waiting for an answer is the step's work: the stall check mustn't end the job. */
	    ctx.touch();
	    ctx.sleep(5000);
	    answers(ctx);
	}
	return(!yes.isEmpty());
    }

    /* Skipping */

    private int progress() {
	return(ncaches + nboulders + nbushes + ntrees + nstumps + nstacked + nsawn + nblocked);
    }

    /* Objects that failed this round: left until the next round (owner), given up after GIVEUP rounds. */
    private final Set<Long> thisround = new HashSet<>();
    /* Trees with no clear landing strip this round: tried next round, not counted as failures. */
    private final Set<Long> waiting = new HashSet<>();
    /* The last blocked reason of each tree still waiting, for the summary. */
    private final Map<Long, String> blocked = new LinkedHashMap<>();

    private boolean gaveup(Gob g) {
	return(fails.getOrDefault(g.id, 0) >= GIVEUP);
    }

    private boolean skipped(Gob g) {
	return(gaveup(g) || thisround.contains(g.id) || waiting.contains(g.id));
    }

    private void failed(Gob g) {
	if(!thisround.add(g.id))
	    return;
	int n = fails.merge(g.id, 1, Integer::sum);
	if(n == GIVEUP)
	    givenup.add(Inv.shortname(BotContext.resname(g)) + " at " + BotContext.tileof(g.rc));
    }

    /* The area, and the section worked now, relative to the area's north-west corner. */
    private Areas.Area area;
    private haven.Area sec;

    /* The section's middle has been reached since it became the one worked (its objects loaded). */
    private boolean seen;

    /*
     * The character in the section worked now; its tiles. Its middle the first time, and for judging it
     * done (left); after that anywhere in it, so the next object is walked to straight.
     */
    private haven.Area here(BotContext ctx) {
	/*
	 * Where the area lies is read again every time: read while its map wasn't loaded yet it can be a
	 * whole map grid off, and a section kept from then would send the character there.
	 */
	haven.Area tiles = area.tiles(ctx.lc);
	if(tiles == null)
	    tiles = ctx.arrive(area);
	haven.Area abs = haven.Area.corn(sec.ul.add(tiles.ul), sec.br.add(tiles.ul));
	haven.Area ret = Sections.enter(ctx, area, abs, !seen);
	/* Read again once there, now that its map is loaded. */
	haven.Area now = area.tiles(ctx.lc);
	if((now != null) && !now.ul.equals(tiles.ul))
	    ret = haven.Area.corn(sec.ul.add(now.ul), sec.br.add(now.ul));
	seen = true;
	/* A painted area: only its painted tiles are cleared. */
	return(ShapedArea.clip(ret, (now != null) ? now : tiles));
    }

    /* What is still to clear in the section, given-up objects not counted. */
    private int left(BotContext ctx, Areas.Area z) {
	seen = false;
	haven.Area tiles = here(ctx);
	return(ctx.gobs(BotContext.inarea(tiles).and(g -> !gaveup(g) && clearable(BotContext.resname(g)))).size());
    }

    private static boolean isboulder(String r) {
	return((r != null) && r.startsWith(GameFacts.s("dir.boulders")));
    }

    private static boolean isbush(String r) {
	return((r != null) && r.startsWith(GameFacts.s("dir.bushes")) && !Trees.isstump(r));
    }

    private static boolean clearable(String r) {
	return(iscache(r) || isboulder(r) || Trees.istree(r) || Trees.isstump(r) || Trees.islog(r) || Trees.mirk(r));
    }

    /* Carried items */

    /* Notes the item names that came into the inventory since before. */
    private void gained(BotContext ctx, Map<String, Integer> before, Set<String> also) {
	for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
	    if((e.getValue() > before.getOrDefault(e.getKey(), 0)) && !atstart.contains(e.getKey())) {
		mine.add(e.getKey());
		if(also != null)
		    also.add(e.getKey());
	    }
	}
    }

    /*
     * Stores what this job carries, else drops it where the character stands. With drop=yes
     * everything it gathered is dropped without trying storage.
     */
    private void putaway(BotContext ctx) throws Exception {
	if(drop) {
	    /* Everything this job gathered, chipped or chopped is dropped where the character stands (owner). */
	    for(String n : new TreeSet<>(mine))
		Felling.dropall(ctx, n);
	    return;
	}
	Felling.putaway(ctx, new TreeSet<>(mine), Collections.emptySet(), false, notes);
    }

    private void roomfor(BotContext ctx, int slots) throws Exception {
	if(ctx.freeslots(ctx.maininv()) < slots)
	    putaway(ctx);
    }

    /* Squirrel caches */

    private static boolean iscache(String r) {
	return((r != null) && r.equals(GameFacts.s("obj.squirrelcache")));
    }

    private void caches(BotContext ctx, Areas.Area z) throws Exception {
	while(true) {
	    ctx.check();
	    haven.Area tiles = here(ctx);
	    Gob c = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> iscache(BotContext.resname(g)) && !skipped(g))));
	    if(c == null)
		return;
	    if(emptycache(ctx, c) && Felling.destroyobj(ctx, c, Felling::isaxe, "axe"))
		ncaches++;
	    else
		failed(c);
	}
    }

    /*
     * Takes everything out of cache c, putting it away between trips when the inventory fills. Not
     * known whether a full cache can be destroyed, so it is always emptied first. True when empty.
     */
    private boolean emptycache(BotContext ctx, Gob c) throws Exception {
	long id = c.id;
	for(int trip = 0; trip < 5; trip++) {
	    ctx.check();
	    Gob g = ctx.ui.sess.glob.oc.getgob(id);
	    if(g == null)
		return(true);
	    Inventory inv = ctx.opencontainer(g, 8000);
	    if(inv == null)
		return(false);
	    Storing.waitloaded(ctx, inv);
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    for(WItem w : ctx.items(inv)) {
		if(ctx.freeslots(ctx.maininv()) < 1)
		    break;
		ctx.transfer(w);
		ctx.sleep(150);
	    }
	    ctx.sleep(400);
	    boolean empty = ctx.items(inv).isEmpty();
	    ctx.closewait(inv);
	    gained(ctx, before, cached);
	    putaway(ctx);
	    if(empty)
		return(true);
	}
	return(false);
    }

    /* Boulders */

    private void boulders(BotContext ctx, Areas.Area z) throws Exception {
	while(true) {
	    ctx.check();
	    haven.Area tiles = here(ctx);
	    Gob b = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> isboulder(BotContext.resname(g)) && !skipped(g))));
	    if(b == null)
		return;
	    if(chip(ctx, b))
		nboulders++;
	    else
		failed(b);
	}
    }

    /*
     * Chips boulder b until it is gone: "Chip stone", the pickaxe from the belt, stones one by one
     * until the hourglass ends. With drop=yes the stone is dropped as it comes in; otherwise a pass stops
     * before the inventory fills and the stone is stored before chipping on.
     */
    private boolean chip(BotContext ctx, Gob b) throws Exception {
	try(Timing.Span t = Timing.begin("chipping")) {
	    return(chip0(ctx, b));
	}
    }

    private boolean chip0(BotContext ctx, Gob b) throws Exception {
	long id = b.id;
	String opt = GameFacts.s("menu.chipstone");
	for(int tries = 0; tries < 30; tries++) {
	    ctx.check();
	    Gob g = ctx.ui.sess.glob.oc.getgob(id);
	    if(g == null)
		return(true);
	    roomfor(ctx, 3);
	    if(ctx.freeslots(ctx.maininv()) < 1)
		return(false);
	    String err = Tools.put(ctx, Felling::ispickaxe, "pickaxe");
	    if(err != null) {
		ctx.log("Boulder: %s", err);
		return(false);
	    }
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    if(!ctx.interact(g, opt))
		return(false);
	    if(!ctx.workstarted(30000)) {
		ctx.log("Clearing: can't get to the boulder at %s; trying it next round", BotContext.tileof(g.rc));
		return(false);
	    }
	    chipping(ctx, id, before);
	    gained(ctx, before, stone);
	}
	return(ctx.ui.sess.glob.oc.getgob(id) == null);
    }

    /*
     * Watches one "Chip stone" pass. With drop=yes the stone is dropped as it comes in, which doesn't
     * stop the chipping. Otherwise the pass is stopped while one square is still free, so no stone
     * falls to the ground, and the caller stores it before chipping on. Ends 1.5 s after the work stops.
     */
    private void chipping(BotContext ctx, long id, Map<String, Integer> before) {
	/* Drinking doesn't stop this work: no step aside first. */
	/* The same watch during a drink: stones dropped, or the pass stopped with one square free. */
	Runnable watch = () -> {
	    if(drop) {
		gained(ctx, before, stone);
		for(String n : new TreeSet<>(stone)) {
		    if(mine.contains(n) && (Inv.units(ctx, w -> n.equals(BotContext.itemname(w))) > 0))
			Felling.dropall(ctx, n);
		}
	    } else if(ctx.freeslots(ctx.maininv()) <= 1) {
		ctx.stopaction();
	    }
	};
	try(Needs.Held h = Needs.inplace(watch)) {
	    chipping0(ctx, id, before);
	}
    }

    private void chipping0(BotContext ctx, long id, Map<String, Integer> before) {
	long quiet = System.currentTimeMillis();
	while(true) {
	    ctx.check();
	    long now = System.currentTimeMillis();
	    if(drop) {
		gained(ctx, before, stone);
		for(String n : new TreeSet<>(stone)) {
		    if(mine.contains(n) && (Inv.units(ctx, w -> n.equals(BotContext.itemname(w))) > 0))
			Felling.dropall(ctx, n);
		}
	    } else if(ctx.freeslots(ctx.maininv()) <= 1) {
		ctx.stopaction();
		ctx.waitstopped(500);
		return;
	    }
	    if(ctx.busy())
		quiet = now;
	    else if((now - quiet > 1500) || (ctx.ui.sess.glob.oc.getgob(id) == null))
		return;
	    ctx.sleep(250);
	}
    }

    /* Trees and bushes */

    /* Too little room left to go on: one 2x2 space or less. */
    private static boolean low(BotContext ctx) {
	return(ctx.fitcount(ctx.maininv(), Coord.of(2, 2)) <= 1);
    }

    /*
     * Stores everything when the room is low and comes back. False when storing made no room (the
     * inventory full of what was carried at the start): the phase stops.
     */
    private boolean room(BotContext ctx) throws Exception {
	if(!low(ctx))
	    return(true);
	putaway(ctx);
	here(ctx);
	if(low(ctx)) {
	    notes.add("no room left in the inventory after storing");
	    return(false);
	}
	return(true);
    }

    /* Trees and bushes whose menu has been emptied (all but Chop). */
    private final Set<Long> gathered = new HashSet<>();

    /*
     * Phase 1: every option but Chop from all trees and bushes in the section. Stores when the room is low,
     * then comes back to the same one. Nothing with drop=yes: it would only be dropped.
     */
    private void gatherall(BotContext ctx) throws Exception {
	if(leave)
	    return;
	while(true) {
	    ctx.check();
	    haven.Area tiles = here(ctx);
	    Gob t = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> Trees.istree(BotContext.resname(g)) && !gathered.contains(g.id) && !skipped(g))));
	    if(t == null)
		break;
	    if(!room(ctx))
		return;
	    if(!ctx.approach(t, 1.5 * MCache.tilesz.x)) {
		failed(t);
		continue;
	    }
	    Felling.Gathered got = Felling.gather(ctx, t, Collections.emptySet(), () -> low(ctx));
	    mine.addAll(got.got.keySet());
	    mine.removeAll(atstart);
	    if(got.full)
		putaway(ctx);
	    else
		gathered.add(t.id);
	}
	putaway(ctx);
    }

    /*
     * Phase 2: every tree (not bush) in the section, the ones nearest the falling side first. Each falls the
     * first way, from the area's set side on, whose landing strip is clear; with none it waits for the next
     * round. Its logs are taken to storage before the next tree. Stumps are left for phase 3.
     */
    private void felltrees(BotContext ctx, Areas.Area z, Trees.Farm side, Coord2d from) throws Exception {
	Coord fall = side.fallstep();
	while(true) {
	    ctx.check();
	    haven.Area tiles = here(ctx);
	    List<Gob> ts = ctx.gobs(BotContext.inarea(tiles).and(g -> {
		    String r = BotContext.resname(g);
		    return(Trees.istree(r) && !isbush(r) && !skipped(g));
		}));
	    if(ts.isEmpty())
		return;
	    ts.sort((a, b) -> {
		    Coord ta = BotContext.tileof(a.rc), tb = BotContext.tileof(b.rc);
		    return(Integer.compare((tb.x * fall.x) + (tb.y * fall.y), (ta.x * fall.x) + (ta.y * fall.y)));
		});
	    Gob t = ts.get(0);
	    String name = Inv.shortname(BotContext.resname(t));
	    Coord tc = BotContext.tileof(t.rc);
	    if(!anyclear(ctx, t, side)) {
		List<String> why = new ArrayList<>();
		for(Coord step : Felling.sides(side.fromstep())) {
		    List<Gob> bl = TreeFall.blockers(ctx, t, step.inv(), null);
		    if(!bl.isEmpty())
			why.add(Felling.sidename(step.inv()) + ": " + Inv.shortname(BotContext.resname(bl.get(0))));
		}
		ctx.note("The %s at %s waits, every landing strip blocked (%s)", name, tc, String.join(", ", why));
		waiting.add(t.id);
		blocked.put(t.id, String.format("%s at %s", name, tc));
		continue;
	    }
	    Set<Long> lying = ground(ctx, tc);
	    ctx.note("Felling the %s at %s", name, tc);
	    List<String> why = new ArrayList<>();
	    Felling.Fell r = Felling.fellsafe(ctx, t, Felling.sides(side.fromstep()), null, why);
	    if(r == Felling.Fell.FELLED) {
		blocked.remove(t.id);
		ntrees++;
		dropsat(ctx, tc, lying);
		fallenlogs(ctx, from);
	    } else if(r == Felling.Fell.BLOCKED) {
		ctx.note("The %s at %s waits: %s", name, tc, String.join("; ", why));
		waiting.add(t.id);
		blocked.put(t.id, String.format("%s at %s", name, tc));
	    } else {
		failed(t);
	    }
	}
    }

    /* Spots where something dropped that is still to be picked up, with the names that dropped there. */
    private final Map<Coord, Set<String>> drops = new LinkedHashMap<>();

    /* Notes what dropped near tile tc since lying was noted. Nothing with drop=yes: it is left lying. */
    private void dropsat(BotContext ctx, Coord tc, Set<Long> lying) {
	if(leave)
	    return;
	Set<Long> now = ground(ctx, tc);
	now.removeAll(lying);
	Set<String> names = new HashSet<>();
	for(Gob g : ctx.gobs(g -> now.contains(g.id)))
	    names.add(BotContext.resname(g));
	if(!names.isEmpty())
	    drops.computeIfAbsent(tc, k -> new HashSet<>()).addAll(names);
    }

    /* Picks up what is noted as dropped, spot by spot, until the room is low. A spot left empty is forgotten. */
    private void pickdrops(BotContext ctx) throws Exception {
	for(Iterator<Map.Entry<Coord, Set<String>>> it = drops.entrySet().iterator(); it.hasNext();) {
	    ctx.check();
	    if(low(ctx))
		return;
	    Map.Entry<Coord, Set<String>> e = it.next();
	    Coord tc = e.getKey();
	    Set<String> names = e.getValue();
	    haven.Area near = haven.Area.corn(tc.sub(3, 3), tc.add(4, 4));
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    Felling.pickground(ctx, near, names::contains, Coord.of(2, 1));
	    gained(ctx, before, null);
	    boolean left = false;
	    for(Gob g : ctx.gobs(BotContext.inarea(near))) {
		if(names.contains(BotContext.resname(g)))
		    left = true;
	    }
	    if(!left)
		it.remove();
	}
    }

    /*
     * Phase 3: stumps and bushes, one after another, without storing in between. A bush has no stump: it
     * drops items like one. What drops is picked up; when the room is low everything is stored, and back
     * here what couldn't be carried is picked up first.
     */
    private void stumpsandbushes(BotContext ctx, Trees.Farm side) throws Exception {
	while(true) {
	    ctx.check();
	    if(!room(ctx))
		return;
	    pickdrops(ctx);
	    if(low(ctx))
		continue;
	    haven.Area tiles = here(ctx);
	    Gob s = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> {
		    String r = BotContext.resname(g);
		    return((Trees.isstump(r) || isbush(r)) && !skipped(g));
		})));
	    if(s == null)
		break;
	    Coord tc = BotContext.tileof(s.rc);
	    Set<Long> lying = ground(ctx, tc);
	    if(Trees.isstump(BotContext.resname(s))) {
		if(Felling.destroy(ctx, s))
		    nstumps++;
		else
		    failed(s);
	    } else {
		ctx.note("Chopping the %s at %s", Inv.shortname(BotContext.resname(s)), tc);
		if(Felling.chop(ctx, s, Felling.fellspot(s, side.fromstep()))) {
		    nbushes++;
		    ctx.sleep(1500);
		} else {
		    failed(s);
		}
	    }
	    dropsat(ctx, tc, lying);
	}
	/* What still lies about, then everything carried is stored. */
	for(int i = 0; (i < 10) && !drops.isEmpty(); i++) {
	    int had = drops.size();
	    pickdrops(ctx);
	    putaway(ctx);
	    if(!drops.isEmpty() && (drops.size() == had) && !low(ctx))
		break;
	    here(ctx);
	}
	putaway(ctx);
    }

    /* The logs of felled trees (TreeFall remembers where they lie), each stored or sawn. */
    private void fallenlogs(BotContext ctx, Coord2d from) throws Exception {
	while(true) {
	    ctx.check();
	    haven.Area tiles = area.tiles(ctx.lc);
	    if(tiles == null)
		break;
	    Set<Long> skip = new HashSet<>(thisround);
	    for(Map.Entry<Long, Integer> e : fails.entrySet()) {
		if(e.getValue() >= GIVEUP)
		    skip.add(e.getKey());
	    }
	    Gob l = TreeFall.nextlog(ctx, Trees::islog, tiles, skip);
	    if(l == null)
		break;
	    onelog(ctx, l, from);
	}
    }

    /* Is any side's landing strip of tree t clear now (nothing walked or chopped). */
    private static boolean anyclear(BotContext ctx, Gob t, Trees.Farm side) {
	for(Coord step : Felling.sides(side.fromstep())) {
	    if(TreeFall.blockers(ctx, t, step.inv(), null).isEmpty())
		return(true);
	}
	return(false);
    }

    /* Ground items within 3 tiles of tile tc. */
    private static Set<Long> ground(BotContext ctx, Coord tc) {
	Set<Long> ret = new HashSet<>();
	String dir = GameFacts.s("dir.grounditems");
	haven.Area near = haven.Area.corn(tc.sub(3, 3), tc.add(4, 4));
	for(Gob g : ctx.gobs(BotContext.inarea(near))) {
	    String r = BotContext.resname(g);
	    if((r != null) && r.startsWith(dir))
		ret.add(g.id);
	}
	return(ret);
    }

    /* Picks up what fell near tile tc since lying was noted (blocks, branches), and puts it away. */
    private void pickup(BotContext ctx, Coord tc, Set<Long> lying) throws Exception {
	/* With drop=yes or logsonly=yes, what falls is left lying. */
	if(leave)
	    return;
	haven.Area near = haven.Area.corn(tc.sub(3, 3), tc.add(4, 4));
	for(int i = 0; i < 4; i++) {
	    ctx.check();
	    Set<Long> now = ground(ctx, tc);
	    now.removeAll(lying);
	    Set<String> fresh = new HashSet<>();
	    for(Gob g : ctx.gobs(g -> now.contains(g.id)))
		fresh.add(BotContext.resname(g));
	    if(fresh.isEmpty())
		return;
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    int n = Felling.pickground(ctx, near, fresh::contains, Coord.of(2, 1));
	    gained(ctx, before, null);
	    putaway(ctx);
	    if(n == 0)
		return;
	}
    }

    /* Logs */

    /* Logs in the area, then the logs its trees dropped outside it (TreeFall remembers where). */
    private void logs(BotContext ctx, Areas.Area z, Coord2d from) throws Exception {
	while(true) {
	    ctx.check();
	    haven.Area tiles = here(ctx);
	    Gob l = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> {
		    String r = BotContext.resname(g);
		    return((Trees.islog(r) || Trees.mirk(r)) && !BotContext.carried(g) && !skipped(g));
		})));
	    if(l == null)
		break;
	    onelog(ctx, l, from);
	}
	fallenlogs(ctx, from);
    }

    /*
     * Log l carried to a Logs area for its wood, else sawn into boards or chopped into blocks where it lies.
     * A Mirkwood old trunk is never carried: it is chopped into blocks that are dropped (Robert, 2026-12-20).
     */
    private void onelog(BotContext ctx, Gob l, Coord2d from) throws Exception {
	boolean mirk = Felling.mirk(BotContext.resname(l));
	if(!drop && !mirk && stack(ctx, l, from)) {
	    nstacked++;
	    return;
	}
	Gob still = ctx.ui.sess.glob.oc.getgob(l.id);
	if(still == null)
	    return;
	/* A log for a Logs area that couldn't be lifted this time: tried again next pass, not sawn. */
	if(!drop && !mirk && notlifted) {
	    ctx.log("Clearing: couldn't lift the %s at %s; trying it again later", Inv.shortname(BotContext.resname(still)), BotContext.tileof(still.rc));
	    failed(still);
	    return;
	}
	roomfor(ctx, 8);
	if(mirk) {
	    if(blocks(ctx, still, true))
		nblocked++;
	    else
		failed(still);
	    return;
	}
	/* A Mirkwood log can't be sawn: it is chopped into blocks, as is any log that gave no boards. */
	Map<String, Integer> had = Inv.unitsbyname(ctx);
	int b = Felling.mirk(BotContext.resname(still)) ? -1 : Sawing.sawdrop(ctx, still);
	/* What else came in while sawing (a woodshaving) is put away like the rest. */
	gained(ctx, had, null);
	/* Still there after sawing stopped (out of reach, a log in the way): next round. */
	if((b >= 0) && (ctx.ui.sess.glob.oc.getgob(still.id) != null)) {
	    nboards += b;
	    ctx.log("Clearing: the %s at %s couldn't be sawn up; trying it next round", Inv.shortname(BotContext.resname(still)), BotContext.tileof(still.rc));
	    failed(still);
	} else if(b >= 0) {
	    nsawn++;
	    nboards += b;
	} else if(blocks(ctx, still)) {
	    nblocked++;
	} else {
	    failed(still);
	}
    }

    /* Chops log g into blocks where it lies, putting the blocks away as they come. True once it is gone. */
    private boolean blocks(BotContext ctx, Gob g) throws Exception {
	return(blocks(ctx, g, leave));
    }

    /* With drop, the blocks are dropped as they come and left lying. */
    private boolean blocks(BotContext ctx, Gob g, boolean drop) throws Exception {
	long id = g.id;
	Coord tc = BotContext.tileof(g.rc);
	for(int i = 0; i < 30; i++) {
	    ctx.check();
	    Gob l = ctx.ui.sess.glob.oc.getgob(id);
	    if(l == null)
		return(true);
	    roomfor(ctx, 8);
	    if(ctx.fitcount(ctx.maininv(), Coord.of(2, 1)) == 0)
		return(false);
	    Set<Long> lying = ground(ctx, tc);
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    boolean gone = Felling.chopblocks(ctx, l, drop);
	    gained(ctx, before, null);
	    if(!drop)
		pickup(ctx, tc, lying);
	    if(gone)
		return(true);
	    if((Inv.unitsbyname(ctx).equals(before)) && ground(ctx, tc).equals(lying))
		return(false);
	}
	return(ctx.ui.sess.glob.oc.getgob(id) == null);
    }

    /* Thrown when a log is to be stored and no Logs area for it has room: the clearing stops there. */
    public static class LogsFull extends RuntimeException {
	public LogsFull(String msg) {super(msg);}
    }

    /*
     * Log l carried to a Logs area. With Logs areas for its wood that are all full, the clearing stops
     * (Robert, 2026-12-20): the area is kept and the log left lying for the next run.
     */
    /* The last stack() couldn't lift its log. */
    private boolean notlifted;

    private boolean stack(BotContext ctx, Gob l, Coord2d from) {
	notlifted = false;
	String res = BotContext.resname(l);
	double[] fp = Felling.footprint(ctx, res);
	if(fp == null)
	    return(false);
	List<Areas.Area> zs = Felling.logareas(ctx, Trees.treeof(res));
	if(zs.isEmpty())
	    return(false);
	long id = l.id;
	Coord2d was = l.rc;
	if(Felling.stack(ctx, l, zs, from))
	    return(true);
	/* Never lifted (couldn't get to it): not a matter of room, tried again later rather than sawn. */
	Gob now = ctx.ui.sess.glob.oc.getgob(id);
	if((now == null) || (now.rc.dist(was) < 1.0)) {
	    notlifted = true;
	    return(false);
	}
	/* Carried to the Logs areas and put down outside: they are full. */
	if(Felling.room(ctx, zs, fp, from) == 0) {
	    String m = "the Logs areas for " + Inv.shortname(res) + " are full";
	    notes.add(m + ": clearing stopped");
	    throw(new LogsFull(m));
	}
	return(false);
    }
}
