package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * clear area=NAME drop=no
 * Empties a Clearing area of boulders, bushes, logs, trees and stumps, without replanting. When it
 * stops, finished or not, the area and the fallen logs area it made for itself are deleted.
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
    private int ncaches, nboulders, nbushes, ntrees, nstumps, nstacked, nsawn, nboards, nblocked;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String an = arg(args, "area", "");
	Areas.Area z = an.isEmpty() ? ctx.role(Trees.CLEARING, null) : ctx.areas.byname(an);
	if(z == null)
	    throw(new IllegalStateException("No area named " + an));
	Trees.Farm side = Trees.clearing(z);
	if(side == null)
	    throw(new IllegalStateException(z.name + " doesn't have the Clearing role"));
	drop = arg(args, "drop", "no").toLowerCase().startsWith("y");
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		atstart.add(nm);
	}
	haven.Area tiles = ctx.arrive(z);
	Coord2d mid = BotContext.tilecenter(tiles.ul.add(tiles.sz().div(2)));
	fall = Trees.fallarea(ctx, z, tiles, side, "");
	boolean done = false;
	try {
	    for(int round = 1; round <= ROUNDS; round++) {
		ctx.check();
		ctx.note("Clearing %s: round %d", z.name, round);
		thisround.clear();
		waiting.clear();
		int before = progress();
		caches(ctx, z);
		boulders(ctx, z);
		trees(ctx, z, side, true);
		logs(ctx, z, mid);
		trees(ctx, z, side, false);
		stumps(ctx, z);
		logs(ctx, z, mid);
		putaway(ctx);
		if(left(ctx, z) == 0) {
		    done = true;
		    break;
		}
		/* Nothing moved and nothing failed: only trees with no clear strip are left. */
		if((progress() == before) && thisround.isEmpty())
		    break;
	    }
	} finally {
	    /* Its own areas go whenever the job stops. */
	    ctx.areas.remove(fall);
	    ctx.areas.remove(z);
	    String s = String.format("Clearing %s%s: %d caches, %d boulders, %d bushes, %d trees, %d stumps removed; %d logs stacked, %d sawn into %d boards (dropped), %d chopped into blocks%s%s",
				     z.name, done ? " done" : " stopped", ncaches, nboulders, nbushes, ntrees, nstumps, nstacked, nsawn, nboards, nblocked,
				     (givenup.isEmpty() ? "" : ("; given up: " + String.join(", ", givenup))) +
				     (blocked.isEmpty() ? "" : ("; not felled, landing strip blocked: " + String.join(", ", blocked.values()))),
				     notes.isEmpty() ? "" : ("; " + String.join("; ", new LinkedHashSet<>(notes))));
	    ctx.log("%s", s);
	    Notify.info("%s", s);
	}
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
    /* Logs that fell from trees this job felled, wherever they came to lie. */
    private final Set<Long> felledlogs = new HashSet<>();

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

    /* What is still to clear in the area, given-up objects not counted. */
    private int left(BotContext ctx, Areas.Area z) {
	haven.Area tiles = ctx.arrive(z);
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
	    haven.Area tiles = ctx.arrive(z);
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
	    ctx.closewindow(inv);
	    ctx.sleep(250);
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
	    haven.Area tiles = ctx.arrive(z);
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
	    String err = EquipSets.wear(ctx, Felling::ispickaxe, "pickaxe");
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
		ctx.sleep(500);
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

    /*
     * Every bush (bushes=true) or tree in the area, the ones nearest the falling side first: every
     * option but Chop taken, then felled from the area's side, its stump removed and what it dropped
     * picked up.
     */
    private void trees(BotContext ctx, Areas.Area z, Trees.Farm side, boolean bushes) throws Exception {
	Coord fall = side.fallstep();
	while(true) {
	    ctx.check();
	    haven.Area tiles = ctx.arrive(z);
	    List<Gob> ts = ctx.gobs(BotContext.inarea(tiles).and(g -> {
		    String r = BotContext.resname(g);
		    return(Trees.istree(r) && (isbush(r) == bushes) && !skipped(g));
		}));
	    if(ts.isEmpty())
		return;
	    ts.sort((a, b) -> {
		    Coord ta = BotContext.tileof(a.rc), tb = BotContext.tileof(b.rc);
		    return(Integer.compare((tb.x * fall.x) + (tb.y * fall.y), (ta.x * fall.x) + (ta.y * fall.y)));
		});
	    Gob t = ts.get(0);
	    Felling.Fell r = fell(ctx, z, t, side, bushes);
	    if(r == Felling.Fell.FELLED) {
		blocked.remove(t.id);
		if(bushes)
		    nbushes++;
		else
		    ntrees++;
	    } else if(r == Felling.Fell.BLOCKED) {
		waiting.add(t.id);
	    } else {
		failed(t);
	    }
	}
    }

    /*
     * A tree falls the first way, from the area's set side on, whose landing strip is clear; with none it
     * waits for the next round. A bush is chopped from the set side.
     */
    private Felling.Fell fell(BotContext ctx, Areas.Area z, Gob t, Trees.Farm side, boolean bush) throws Exception {
	long id = t.id;
	Coord tc = BotContext.tileof(t.rc);
	roomfor(ctx, 6);
	if(!bush) {
	    /* Checked before gathering too, so a blocked tree isn't walked to for nothing. */
	    if(!anyclear(ctx, t, side)) {
		blocked.put(id, String.format("%s at %s", Inv.shortname(BotContext.resname(t)), BotContext.tileof(t.rc)));
		return(Felling.Fell.BLOCKED);
	    }
	}
	if(!ctx.approach(t, 1.5 * MCache.tilesz.x))
	    return(Felling.Fell.FAILED);
	Felling.Gathered got = Felling.gather(ctx, t, Collections.emptySet());
	mine.addAll(got.got.keySet());
	mine.removeAll(atstart);
	if(got.full) {
	    putaway(ctx);
	    Gob again = ctx.ui.sess.glob.oc.getgob(id);
	    if(again != null) {
		got = Felling.gather(ctx, again, Collections.emptySet());
		mine.addAll(got.got.keySet());
		mine.removeAll(atstart);
	    }
	}
	putaway(ctx);
	ctx.arrive(z);
	Gob tree = ctx.ui.sess.glob.oc.getgob(id);
	if(tree == null)
	    return(Felling.Fell.FELLED);
	Set<Long> lying = ground(ctx, tc);
	ctx.note("Felling the %s at %s", Inv.shortname(BotContext.resname(tree)), tc);
	if(bush) {
	    if(!Felling.chop(ctx, tree, Felling.fellspot(tree, side.fromstep())))
		return(Felling.Fell.FAILED);
	    ctx.sleep(1500);
	} else {
	    Set<Long> logs0 = logids(ctx);
	    List<String> why = new ArrayList<>();
	    Felling.Fell r = Felling.fellsafe(ctx, tree, Felling.sides(side.fromstep()), null, why);
	    if(r != Felling.Fell.FELLED) {
		if(r == Felling.Fell.BLOCKED) {
		    ctx.note("The %s at %s waits: %s", Inv.shortname(BotContext.resname(tree)), tc, String.join("; ", why));
		    blocked.put(id, String.format("%s at %s", Inv.shortname(BotContext.resname(tree)), tc));
		}
		return(r);
	    }
	    for(long l : logids(ctx)) {
		if(!logs0.contains(l))
		    felledlogs.add(l);
	    }
	}
	for(Gob st : ctx.gobs(g -> Trees.isstump(BotContext.resname(g)) && BotContext.tileof(g.rc).equals(tc))) {
	    if(Felling.destroy(ctx, st))
		nstumps++;
	}
	pickup(ctx, tc, lying);
	return(Felling.Fell.FELLED);
    }

    /* Is any side's landing strip of tree t clear now (nothing walked or chopped). */
    private static boolean anyclear(BotContext ctx, Gob t, Trees.Farm side) {
	for(Coord step : Felling.sides(side.fromstep())) {
	    if(TreeFall.blockers(ctx, t, step.inv(), null).isEmpty())
		return(true);
	}
	return(false);
    }

    private static Set<Long> logids(BotContext ctx) {
	Set<Long> ret = new HashSet<>();
	for(Gob g : ctx.gobs(o -> Trees.islog(BotContext.resname(o))))
	    ret.add(g.id);
	return(ret);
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
	/* With drop=yes what falls is left lying: it would only be dropped again. */
	if(drop)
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

    /* Stumps standing alone in the area. */
    private void stumps(BotContext ctx, Areas.Area z) throws Exception {
	while(true) {
	    ctx.check();
	    haven.Area tiles = ctx.arrive(z);
	    Gob s = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> Trees.isstump(BotContext.resname(g)) && !skipped(g))));
	    if(s == null)
		return;
	    Coord tc = BotContext.tileof(s.rc);
	    Set<Long> lying = ground(ctx, tc);
	    if(Felling.destroy(ctx, s)) {
		nstumps++;
		pickup(ctx, tc, lying);
	    } else {
		failed(s);
	    }
	}
    }

    /* Logs */

    /*
     * The logs lying in the area and in the Log recovery areas whose wood takes them: each carried
     * to a Logs area for its wood, else sawn into boards where it lies (always with drop=yes).
     */
    /* The fallen logs area this job made for itself. */
    private Areas.Area fall;

    /* Logs in the area and in its own fallen logs area only: other Log recovery areas belong to other jobs. */
    private void logs(BotContext ctx, Areas.Area z, Coord2d from) throws Exception {
	List<Areas.Area> srcs = new ArrayList<>(Collections.singletonList(z));
	if(fall != null)
	    srcs.add(fall);
	for(Areas.Area a : srcs) {
	    String wood = (a == z) ? "" : Trees.wood(a, Trees.RECOVERY);
	    while(true) {
		ctx.check();
		haven.Area tiles = ctx.arrive(a);
		Gob l = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> {
			String r = BotContext.resname(g);
			return((Trees.islog(r) || (Trees.mirk(r) && wood.isEmpty())) && Trees.iskind(r, wood) && !BotContext.carried(g) && !skipped(g));
		    })));
		if(l == null)
		    break;
		onelog(ctx, l, from);
	    }
	}
	/* Logs of felled trees that came to lie outside both areas. */
	while(true) {
	    ctx.check();
	    felledlogs.removeIf(id -> ctx.ui.sess.glob.oc.getgob(id) == null);
	    Gob l = ctx.nearest(ctx.gobs(g -> felledlogs.contains(g.id) && !BotContext.carried(g) && !skipped(g)));
	    if(l == null)
		break;
	    onelog(ctx, l, from);
	}
    }

    /* Log l carried to a Logs area for its wood, else sawn into boards or chopped into blocks where it lies. */
    private void onelog(BotContext ctx, Gob l, Coord2d from) throws Exception {
	if(!drop && stack(ctx, l, from)) {
	    /* Stacked in a Logs area: never taken out again. */
	    felledlogs.remove(l.id);
	    nstacked++;
	    return;
	}
	Gob still = ctx.ui.sess.glob.oc.getgob(l.id);
	if(still == null)
	    return;
	roomfor(ctx, 8);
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
	    pickup(ctx, tc, lying);
	    if(gone)
		return(true);
	    if((Inv.unitsbyname(ctx).equals(before)) && ground(ctx, tc).equals(lying))
		return(false);
	}
	return(ctx.ui.sess.glob.oc.getgob(id) == null);
    }

    private static boolean stack(BotContext ctx, Gob l, Coord2d from) {
	String res = BotContext.resname(l);
	if(Felling.footprint(ctx, res) == null)
	    return(false);
	List<Areas.Area> zs = Felling.logareas(ctx, Trees.treeof(res));
	if(zs.isEmpty())
	    return(false);
	return(Felling.stack(ctx, l, zs, from));
    }
}
