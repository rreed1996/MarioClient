package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * trees area= do=all|plan|plant|prepare
 * Tree farming in the areas with the Tree farm role. plan: what stands on each spot of the grid.
 * plant: sprouted pots from the herbalist tables into the empty spots. prepare: pots filled with
 * soil, water and the best seed, into the tables.
 */
public class TreeBot extends Bot {
    private static final Coord POTSZ = Coord.of(2, 2);
    /* Minutes before another planting run while pots are still sprouting, and how long that goes on. */
    static final int RETRY = 15;
    static final long FOLLOWMAX = 12L * 3600 * 1000;
    /* Planted pots of the farm's kind still sprouting, seen by the last planting step. */
    private int waiting;

    /*
     * Asks for "trees do=plant" on farm z in mins minutes: a one-time Scheduler run when this run
     * was scheduled, else a one-time entry in the bot menu's schedule. since: when the pots were
     * seeded, carried from run to run. Past FOLLOWMAX only an alert.
     */
    private static void followup(BotContext ctx, Areas.Area z, int mins, long since, List<String> notes) {
	long now = System.currentTimeMillis();
	if(now - since > FOLLOWMAX) {
	    Notify.alert("treepots" + z.id, "Tree farm %s: pots seeded %d hours ago still haven't sprouted; check the herbalist tables",
			 z.name, (now - since) / 3600000);
	    notes.add("pots still sprouting after " + ((now - since) / 3600000) + " hours: no more planting runs are set");
	    return;
	}
	Map<String, String> vals = new LinkedHashMap<>();
	vals.put("area", z.name);
	vals.put("do", "plant");
	vals.put("since", Long.toString(since));
	String job = BotParams.job("trees", vals);
	String key = job.substring(0, job.indexOf(" since="));
	String when = new java.text.SimpleDateFormat("HH:mm").format(new Date(now + mins * 60000L));
	if(!Notify.RUN.isEmpty()) {
	    try {
		java.nio.file.Path f = Store.dir().resolve(FarmBot.RECHECKREQ);
		String ln = String.join("\t", Notify.RUN, Integer.toString(mins), "tree" + z.id, (z.name + " pots").replace('\t', ' '), job.replace('\t', ' ')) + "\n";
		java.nio.file.Files.write(f, ln.getBytes(java.nio.charset.StandardCharsets.UTF_8),
					  java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		notes.add("planting run asked of the Scheduler for " + when);
	    } catch(java.io.IOException e) {
		notes.add("couldn't ask the Scheduler for a planting run (" + e.getMessage() + "): run trees do=plant at " + when);
	    }
	} else {
	    ctx.mgr().scheduler.once(now + mins * 60000L, job, key);
	    notes.add("planting run set for " + when + " in the bot menu's schedule (the client must stay on)");
	}
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String an = arg(args, "area", "");
	String what = arg(args, "do", "all");
	List<Areas.Area> farms = new ArrayList<>();
	if(!an.isEmpty()) {
	    Areas.Area z = ctx.areas.byname(an);
	    if(z == null)
		throw(new IllegalStateException("No area named " + an));
	    if(Trees.farm(z) == null)
		throw(new IllegalStateException(an + " doesn't have the Tree farm role"));
	    farms.add(z);
	} else {
	    for(Areas.Area z : ctx.areas.all()) {
		if(Trees.farm(z) != null)
		    farms.add(z);
	    }
	    if(farms.isEmpty())
		throw(new IllegalStateException("No area with the Tree farm role. Open Bots > Areas and give an area that role."));
	}
	if(!Arrays.asList("all", "plan", "harvest", "plant", "prepare").contains(what))
	    throw(new IllegalStateException("trees do=" + what + ": use all, plan, harvest, plant or prepare"));
	for(Areas.Area z : farms) {
	    ctx.check();
	    if(what.equals("plan")) {
		plan(ctx, z);
		continue;
	    }
	    if(Trees.farm(z).kind.isEmpty()) {
		ctx.log("Tree farm %s has no tree kind set (Bots > Areas); skipped", z.name);
		continue;
	    }
	    int planted = 0, prepared = 0;
	    int[] hv = new int[5];
	    List<String> notes = new ArrayList<>();
	    if(what.equals("all") || what.equals("harvest"))
		hv = harvest(ctx, z, notes);
	    waiting = 0;
	    if(what.equals("all") || what.equals("plant"))
		planted = plant(ctx, z, notes);
	    /* A planting run that freed table room and pots fills new ones for the spots still empty. */
	    if(what.equals("all") || what.equals("prepare") || (what.equals("plant") && (planted > 0)))
		prepared = prepare(ctx, z, notes);
	    if(what.equals("all") || what.equals("prepare"))
		tendbins(ctx, notes);
	    /* Pots in the tables get a planting run of their own: again soon for pots not sprouted yet, else when the new ones sprout. */
	    long now = System.currentTimeMillis();
	    if(waiting > 0) {
		long since = now;
		try {
		    since = Long.parseLong(arg(args, "since", Long.toString(now)).trim());
		} catch(NumberFormatException e) {
		}
		followup(ctx, z, RETRY, since, notes);
	    } else if(prepared > 0) {
		followup(ctx, z, GameFacts.i("num.pot.sprout", 85), now, notes);
	    }
	    String s = String.format("Tree farm %s (%s): %d trees gathered from, %d felled, %d stumps removed, %d logs stacked%s, %d planted, %d pots prepared%s",
				     z.name, Trees.farm(z).kind, hv[0], hv[1], hv[2], hv[3], (hv[4] > 0) ? (", " + hv[4] + " logs sawn up and dropped") : "", planted, prepared,
				     notes.isEmpty() ? "" : ("; " + String.join("; ", notes)));
	    ctx.log("%s", s);
	    List<String> post = new ArrayList<>();
	    post.add("🌳 **" + z.name + " (" + Trees.farm(z).kind + ")**");
	    String done = Notify.counts(hv[0], "gathered from", hv[1], "felled", hv[2], "stumps removed", hv[3], "logs stacked", hv[4], "logs sawn up and dropped", planted, "planted", prepared, "pots prepared");
	    post.add(done.isEmpty() ? "Nothing to do" : done);
	    post.addAll(notes);
	    Notify.post("trees", post);
	}
    }

    /* What stands on a spot of the grid. */
    public static class Spot {
	public final Coord tile;
	public Gob tree, stump;
	Spot(Coord tile) {this.tile = tile;}
	public boolean empty() {return((tree == null) && (stump == null));}
    }

    /* The grid of a farm with the trees and stumps standing on it. The area must be in view. */
    public static List<Spot> grid(BotContext ctx, haven.Area tiles, Trees.Farm f) {
	Map<Coord, Spot> at = new LinkedHashMap<>();
	for(Coord tc : Trees.spots(tiles, f.ew, f.ns))
	    at.put(tc, new Spot(tc));
	for(Gob g : ctx.gobs(BotContext.inarea(tiles))) {
	    String nm = BotContext.resname(g);
	    Spot s = at.get(BotContext.tileof(g.rc));
	    if(s == null)
		continue;
	    if(Trees.isstump(nm))
		s.stump = g;
	    else if(Trees.istree(nm))
		s.tree = g;
	}
	return(new ArrayList<>(at.values()));
    }

    private static List<Coord> emptyspots(BotContext ctx, haven.Area tiles, Trees.Farm f) {
	List<Coord> ret = new ArrayList<>();
	for(Spot s : grid(ctx, tiles, f)) {
	    if(s.empty())
		ret.add(s.tile);
	}
	return(ret);
    }

    private void plan(BotContext ctx, Areas.Area z) {
	Trees.Farm f = Trees.farm(z);
	haven.Area tiles = ctx.arrive(z);
	List<Spot> grid = grid(ctx, tiles, f);
	int empty = 0, grown = 0, growing = 0, other = 0, stumps = 0;
	for(Spot s : grid) {
	    if(s.stump != null)
		stumps++;
	    if(s.tree == null) {
		if(s.stump == null)
		    empty++;
	    } else if(!Trees.iskind(BotContext.resname(s.tree), f.kind)) {
		other++;
	    } else if(Trees.grown(s.tree)) {
		grown++;
		TreeLog.seengrown(ctx, s.tile, f.kind);
	    } else {
		growing++;
	    }
	}
	int off = 0, logs = 0;
	Set<Coord> spots = new HashSet<>();
	for(Spot s : grid)
	    spots.add(s.tile);
	for(Gob g : ctx.gobs(BotContext.inarea(tiles))) {
	    String nm = BotContext.resname(g);
	    if(Trees.islog(nm))
		logs++;
	    else if((Trees.istree(nm) || Trees.isstump(nm)) && !spots.contains(BotContext.tileof(g.rc)))
		off++;
	}
	String s = String.format("Tree farm %s (%s, gaps %d east-west, %d north-south, felled from the %s; %d x %d tiles): %d spots, %d empty, %d growing, %d fully grown, %d stumps%s%s%s",
				 z.name, f.kind.isEmpty() ? "no tree kind set" : f.kind, f.ew, f.ns, f.fromname(), tiles.sz().x, tiles.sz().y,
				 grid.size(), empty, growing, grown, stumps,
				 (other > 0) ? (", " + other + " of another kind") : "",
				 (off > 0) ? (", " + off + " trees or stumps off the grid") : "",
				 (logs > 0) ? (", " + logs + " logs lying there") : "");
	ctx.log("%s", s);
	Notify.post("trees", String.format("🌳 **%s survey** (%s, %d×%d, gaps %d×%d, felled from the %s)",
					   z.name, f.kind.isEmpty() ? "no tree kind set" : f.kind, tiles.sz().x, tiles.sz().y, f.ew, f.ns, f.fromname()),
		    grid.size() + " spots: " + Notify.counts(growing, "growing", grown, "grown", empty, "empty", stumps, "stumps", other, "of another kind").replace(" · ", ", "),
		    Notify.counts(off, "trees or stumps off the grid", logs, "logs lying there"));
    }

    /* Areas and containers */

    private static List<Areas.Area> withrole(BotContext ctx, String role) {
	List<Areas.Area> ret = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(role, null))
		ret.add(a);
	}
	return(ret);
    }

    /* A container (or table) and the qualities of the wanted items seen in it, best first. */
    static class Stock {
	final Areas.Area area;
	final long gob;
	final List<Double> qs = new ArrayList<>();
	Stock(Areas.Area area, long gob) {this.area = area; this.gob = gob;}
	double best() {return(qs.isEmpty() ? -1 : qs.get(0));}
    }

    /* The single items in an open inventory that want takes, stack contents one by one, best quality first. */
    private static List<GItem> singles(BotContext ctx, Inventory inv, Predicate<String> want) {
	List<GItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(inv)) {
	    String nm = BotContext.itemname(w);
	    if((nm == null) || !want.test(nm))
		continue;
	    Widget c = w.item.contents;
	    boolean stack = false;
	    if(c != null) {
		for(Widget ch = c.child; ch != null; ch = ch.next) {
		    if(ch instanceof GItem) {
			ret.add((GItem)ch);
			stack = true;
		    }
		}
	    }
	    if(!stack)
		ret.add(w.item);
	}
	ret.sort(Comparator.comparingDouble((GItem x) -> Quality.of(x)).reversed());
	return(ret);
    }

    private static Gob gob(BotContext ctx, long id) {
	return(ctx.ui.sess.glob.oc.getgob(id));
    }

    private static Inventory open(BotContext ctx, Gob g) {
	if(g == null)
	    return(null);
	Inventory inv = ctx.opencontainer(g, 8000);
	if(inv != null)
	    Storing.waitloaded(ctx, inv);
	return(inv);
    }

    /* Opens every container named by names in the areas and notes the wanted items in each. */
    private static List<Stock> survey(BotContext ctx, List<Areas.Area> zs, String[] names, Predicate<String> want) {
	List<Stock> ret = new ArrayList<>();
	for(Areas.Area z : zs) {
	    haven.Area tiles = ctx.arrive(z);
	    for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(names)))) {
		ctx.check();
		Inventory inv = open(ctx, g);
		if(inv == null) {
		    ctx.log("Trees: the %s at %s in %s didn't open; not counted", Inv.shortname(BotContext.resname(g)), g.rc, z.name);
		    continue;
		}
		Stock s = new Stock(z, g.id);
		for(GItem it : singles(ctx, inv, want))
		    s.qs.add(Quality.of(it));
		ret.add(s);
		ctx.closewait(inv);
	    }
	}
	return(ret);
    }

    private static int total(List<Stock> ss) {
	int n = 0;
	for(Stock s : ss)
	    n += s.qs.size();
	return(n);
    }

    private static Stock best(List<Stock> ss) {
	Stock b = null;
	for(Stock s : ss) {
	    if(!s.qs.isEmpty() && ((b == null) || (s.best() > b.best())))
		b = s;
	}
	return(b);
    }

    /* Pots */

    private static WItem carriedpot(BotContext ctx, Predicate<Pots.State> st) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(Pots.ispot(w) && st.test(Pots.state(w)))
		return(w);
	}
	return(null);
    }

    /* The item on the cursor, or null. */
    private static GItem held(BotContext ctx) {
	WItem h = ctx.gui.vhand;
	return((h == null) ? null : h.item);
    }

    /*
     * Uses a single item from an open container on the pot carried in the inventory, and waits
     * until done says the pot took it. What is left on the cursor goes back into the container.
     */
    private static boolean useon(BotContext ctx, Inventory from, GItem src, WItem pot, BooleanSupplier done) {
	if(!ctx.holding()) {
	    ctx.take(src);
	    if(!ctx.waitfor(ctx::holding, 3000))
		return(false);
	}
	ctx.itemact(pot);
	boolean ok = ctx.waitfor(done, 4000);
	ctx.sleep(200);
	if(ctx.holding()) {
	    Coord sl = ctx.freeslot(from);
	    if(sl != null) {
		ctx.putheld(from, sl);
		ctx.waitfor(() -> !ctx.holding(), 2000);
	    }
	    if(ctx.holding())
		ctx.putback();
	}
	return(ok);
    }

    /* Empties a dead pot carried in the inventory: about 4 s of work for the character. */
    private static boolean emptypot(BotContext ctx, WItem pot) {
	if(!ctx.itemmenu(pot, GameFacts.s("menu.emptypot")))
	    return(false);
	boolean ok = ctx.waitfor(() -> Pots.state(pot) == Pots.State.EMPTY, 10000);
	ctx.waitquiet(300, 8000);
	return(ok);
    }

    /* Puts every empty pot carried into the Tree pots containers. */
    private static void storepots(BotContext ctx) {
	if(carriedpot(ctx, s -> s == Pots.State.EMPTY) == null)
	    return;
	for(Areas.Area z : withrole(ctx, Trees.POTS)) {
	    haven.Area tiles = ctx.arrive(z);
	    for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)))) {
		ctx.check();
		if(carriedpot(ctx, s -> s == Pots.State.EMPTY) == null)
		    return;
		Inventory inv = open(ctx, g);
		if(inv == null)
		    continue;
		WItem p;
		while(((p = carriedpot(ctx, s -> s == Pots.State.EMPTY)) != null) && (ctx.fitcount(inv, POTSZ) > 0)) {
		    WItem fp = p;
		    ctx.transfer(p);
		    if(!ctx.waitfor(() -> fp.parent != ctx.maininv(), 3000))
			break;
		}
		ctx.closewait(inv);
	    }
	}
	if(carriedpot(ctx, s -> s == Pots.State.EMPTY) != null)
	    ctx.log("Trees: no room for the empty pots in the Tree pots areas; they stay in the inventory");
    }

    /* Herbalist tables */

    static class Table {
	final Areas.Area area;
	final long gob;
	int free, sprouted, planted, dead;
	/* Its quality by Inspect, -1 if unread. */
	double q = -1;
	Table(Areas.Area area, long gob) {this.area = area; this.gob = gob;}
    }

    private static final String[] TABLE = {GameFacts.s("obj.htable")};

    /*
     * Reads every herbalist table. Dead pots are taken out and emptied on the way. With take > 0,
     * sprouted pots of the kind are taken into the inventory, up to that many. Tables with room are
     * inspected for their quality, and the list is sorted best first.
     */
    private static List<Table> tables(BotContext ctx, String kind, int take, int[] taken) {
	List<Table> ret = new ArrayList<>();
	for(Areas.Area z : withrole(ctx, Trees.TABLES)) {
	    haven.Area tiles = ctx.arrive(z);
	    for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(TABLE)))) {
		ctx.check();
		Inventory inv = open(ctx, g);
		if(inv == null) {
		    ctx.log("Trees: the herbalist table at %s didn't open; not counted", g.rc);
		    continue;
		}
		Table t = new Table(z, g.id);
		for(WItem w : ctx.items(inv)) {
		    if(!Pots.ispot(w))
			continue;
		    String line = Pots.line(w.item);
		    Pots.State st = Pots.state(line);
		    boolean mine = Trees.potiskind(Pots.tree(line), kind);
		    if(st == Pots.State.DEAD) {
			if(ctx.fitcount(ctx.maininv(), POTSZ) > 0) {
			    ctx.transfer(w);
			    if(ctx.waitfor(() -> w.parent != inv, 3000)) {
				ctx.sleep(300);
				WItem d = carriedpot(ctx, s -> s == Pots.State.DEAD);
				if((d != null) && emptypot(ctx, d))
				    ctx.log("Trees: emptied a pot whose sapling had died");
				continue;
			    }
			}
			t.dead++;
		    } else if(st == Pots.State.SPROUTED) {
			if(mine && (taken != null) && (taken[0] < take) && (ctx.fitcount(ctx.maininv(), POTSZ) > 0)) {
			    ctx.transfer(w);
			    if(ctx.waitfor(() -> w.parent != inv, 3000)) {
				taken[0]++;
				continue;
			    }
			}
			if(mine)
			    t.sprouted++;
		    } else if((st == Pots.State.PLANTED) && mine) {
			t.planted++;
		    }
		}
		ctx.sleep(300);
		t.free = ctx.fitcount(inv, POTSZ);
		ret.add(t);
		ctx.closewait(inv);
		if(t.free > 0)
		    t.q = ctx.objquality(g);
	    }
	}
	/* The best table first: pots are put in that order. */
	ret.sort((a, b) -> Double.compare(b.q, a.q));
	return(ret);
    }

    /* Planting */

    /* Clicks away the game's own pop-up windows (experience gained). */
    private static void popups(BotContext ctx) {
	String ok = GameFacts.s("btn.okay");
	List<Button> bs = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(Window w : ctx.gui.children(Window.class)) {
		if(!w.visible() || !w.children(Inventory.class).isEmpty())
		    continue;
		for(Button b : w.children(Button.class)) {
		    if((b.text != null) && ok.equals(b.text.text))
			bs.add(b);
		}
	    }
	}
	for(Button b : bs) {
	    synchronized(ctx.ui) {b.click();}
	    ctx.sleep(200);
	}
    }

    /* Harvest */

    private static boolean winter(BotContext ctx) {
	List<String> s = GameFacts.list("cal.seasons");
	return(!s.isEmpty() && TileLog.season(ctx).equalsIgnoreCase(s.get(s.size() - 1)));
    }

    /* The areas logs of kind are collected from: the farm and the Log recovery areas for that wood or any. */
    private static List<Areas.Area> logsources(BotContext ctx, Areas.Area z, String kind) {
	List<Areas.Area> ret = new ArrayList<>(Collections.singletonList(z));
	for(Areas.Area a : ctx.areas.all()) {
	    String w = Trees.wood(a, Trees.RECOVERY);
	    if((w != null) && (a != z) && (w.isEmpty() || Trees.iskind(kind, w)))
		ret.add(a);
	}
	return(ret);
    }

    /* The options that gave seeds are kept for the tree's kind. */
    private static void learnpicks(BotContext ctx, String treeres, Felling.Gathered g) {
	for(String o : g.seedopts) {
	    if(Trees.learnpick(treeres, o))
		ctx.log("Learned: \"%s\" gives seeds on %s", o, Inv.shortname(treeres));
	}
    }

    /* Stores what is carried from the trees: seeds to the Quality seeds, the rest like deposit. False if something couldn't be stored. */
    private boolean storecarried(BotContext ctx, Set<String> names, Set<String> plants, List<String> notes) throws Exception {
	return(Felling.putaway(ctx, names, plants, true, notes));
    }

    /*
     * Gathers from every fully grown tree of the kind, fells the ones allowed (a seed taken from it,
     * seeds of the kind in storage, room for its logs), removes stumps, picks up blocks and stacks
     * the logs, or saws them up and drops the boards (the farm's Logs setting). Returns {trees gathered
     * from, felled, stumps removed, logs stacked, logs sawn up}.
     */
    private int[] harvest(BotContext ctx, Areas.Area z, List<String> notes) throws Exception {
	int[] ret = new int[5];
	Trees.Farm f = Trees.farm(z);
	boolean keepmode = f.logs.equals("keep"), dropmode = f.logs.equals("drop");
	Set<String> plants = Trees.plants(f.kind);
	boolean wint = winter(ctx);
	Set<String> carriednames = new TreeSet<>();
	haven.Area tiles = ctx.arrive(z);
	Coord2d farmmid = BotContext.tilecenter(tiles.ul.add(tiles.sz().div(2)));
	/* Stumps on the grid first: the spots are replanted. */
	for(Spot s : grid(ctx, tiles, f)) {
	    if((s.stump != null) && (s.tree == null)) {
		ctx.note("Removing the stump at %s", s.tile);
		if(Felling.destroy(ctx, s.stump))
		    ret[2]++;
	    }
	}
	tiles = ctx.arrive(z);
	List<Spot> grown = new ArrayList<>();
	for(Spot s : grid(ctx, tiles, f)) {
	    if((s.tree != null) && Trees.iskind(BotContext.resname(s.tree), f.kind) && Trees.grown(s.tree)) {
		grown.add(s);
		TreeLog.seengrown(ctx, s.tile, f.kind);
	    }
	}
	/* The trees nearest the side they fall to first: each falls onto ground already cleared. */
	Coord fall = f.fallstep();
	grown.sort((a, b) -> {
		int pa = (a.tile.x * fall.x) + (a.tile.y * fall.y), pb = (b.tile.x * fall.x) + (b.tile.y * fall.y);
		return((pa != pb) ? Integer.compare(pb, pa) : ((a.tile.y != b.tile.y) ? Integer.compare(a.tile.y, b.tile.y) : Integer.compare(a.tile.x, b.tile.x)));
	    });
	Boolean seedsstored = null;
	Integer logroom = null;
	List<Areas.Area> logzs = Felling.logareas(ctx, f.kind);
	List<String> nofell = new ArrayList<>();
	Set<String> noseedopt = new TreeSet<>();
	int noseeds = 0;
	for(Spot s : grown) {
	    ctx.check();
	    String treeres = BotContext.resname(s.tree);
	    /* Room in the inventory for what the tree gives. */
	    if(ctx.freeslots(ctx.maininv()) < 6) {
		if(!storecarried(ctx, carriednames, plants, notes))
		    break;
		tiles = ctx.arrive(z);
	    }
	    Gob tree = back(ctx, z, s.tree.id);
	    if(tree == null)
		continue;
	    if(!ctx.approach(tree, 1.5 * MCache.tilesz.x)) {
		ctx.log("Trees: couldn't get to the tree at %s", s.tile);
		continue;
	    }
	    /* A tree that has never given a seed: only its seed options are taken, nothing else. */
	    TreeLog.Rec rec = TreeLog.get(ctx, s.tile, f.kind);
	    Set<String> first = ((rec == null) || (rec.seeds == 0)) ? Trees.seedopts(treeres) : null;
	    if((first != null) && first.isEmpty())
		noseedopt.add(Inv.shortname(treeres));
	    Felling.Gathered g = Felling.gather(ctx, tree, plants, () -> ctx.freeslots(ctx.maininv()) == 0, first);
	    learnpicks(ctx, treeres, g);
	    carriednames.addAll(g.got.keySet());
	    if(g.noseed)
		noseeds++;
	    if(g.full) {
		if(!storecarried(ctx, carriednames, plants, notes))
		    break;
		tree = back(ctx, z, s.tree.id);
		if(tree != null) {
		    ctx.approach(tree, 1.5 * MCache.tilesz.x);
		    Felling.Gathered g2 = Felling.gather(ctx, tree, plants, () -> ctx.freeslots(ctx.maininv()) == 0, (g.seeds > 0) ? null : first);
		    learnpicks(ctx, treeres, g2);
		    carriednames.addAll(g2.got.keySet());
		    g.seeds += g2.seeds;
		}
	    }
	    if(g.units() > 0)
		ret[0]++;
	    if(rec == null)
		continue;
	    if(rec.grown == 0)
		rec.grown = System.currentTimeMillis();
	    rec.seeds += g.seeds;
	    /* Saved now: the seeds taken count on a later run even if this one stops before felling. */
	    TreeLog.put(rec);
	    if(rec.seeds == 0) {
		if(TreeLog.noseed(rec, wint))
		    Notify.alert("treenoseed-" + rec.grid + "-" + rec.tile, "Tree farm %s: the %s at tile %s has been fully grown for two weeks outside winter and has given no seed",
				 z.name, f.kind, s.tile);
		TreeLog.put(rec);
		continue;
	    }
	    /* Felling: only with a seed of the kind in storage and room for the logs. */
	    if(seedsstored == null) {
		storecarried(ctx, carriednames, plants, notes);
		List<Areas.Area> qz = new ArrayList<>();
		for(Areas.Area a : withrole(ctx, Areas.QSEEDS)) {
		    for(String p : plants) {
			if(a.puts(p) || a.takes(p) || a.puts(Inv.shortname(p)) || a.takes(Inv.shortname(p))) {
			    qz.add(a);
			    break;
			}
		    }
		}
		seedsstored = total(survey(ctx, qz, Storing.DEFCONTAINERS, plants::contains)) > 0;
		if(!seedsstored)
		    nofell.add("no seed of the kind in the Quality seeds storage");
	    }
	    String logres = GameFacts.s("dir.logs") + Trees.treeof(treeres) + GameFacts.s("item.logend");
	    if(seedsstored && !dropmode && (logroom == null)) {
		String noroom = null;
		double[] fp = Felling.footprint(ctx, logres);
		if(fp == null) {
		    logroom = 0;
		    noroom = Inv.shortname(logres) + " has no measured footprint (map one with the footprint job)";
		} else if(logzs.isEmpty()) {
		    logroom = 0;
		    noroom = "no Logs area takes " + f.kind + " logs";
		} else {
		    logroom = Felling.room(ctx, logzs, fp, farmmid);
		    if(logroom == 0)
			noroom = "the Logs areas are full";
		}
		if((noroom != null) && keepmode)
		    nofell.add(noroom);
		else if(noroom != null)
		    notes.add(noroom + ": the logs are sawn up and dropped");
	    }
	    /* No room for the logs: sawn up where they lie, unless the farm waits for room. */
	    boolean saw = dropmode || (!keepmode && (logroom != null) && (logroom <= 0));
	    if(!seedsstored || (!saw && ((logroom == null) || (logroom <= 0)))) {
		TreeLog.put(rec);
		continue;
	    }
	    /* Fell it from the tile on the farm's chopping side, so it falls the other way. */
	    if(!storecarried(ctx, carriednames, plants, notes))
		break;
	    tree = back(ctx, z, s.tree.id);
	    if(tree == null) {
		notes.add("the tree at " + s.tile + " was gone when the bot came back to fell it");
		continue;
	    }
	    ctx.note("Felling the %s at %s", Inv.shortname(treeres), s.tile);
	    /*
	     * A side whose strip is clear of everything first, the farm's side first. Else the farm's side with
	     * the farm's own trees not counted, as its rows are spaced for that side.
	     */
	    haven.Area farmtiles = tiles;
	    List<String> why = new ArrayList<>();
	    Felling.Fell fr = Felling.fellsafe(ctx, tree, Felling.sides(f.fromstep()), null, why);
	    if(fr == Felling.Fell.BLOCKED)
		fr = Felling.fellsafe(ctx, tree, Collections.singletonList(f.fromstep()),
				      g2 -> Trees.istree(BotContext.resname(g2)) && BotContext.inarea(farmtiles).test(g2), why);
	    if(fr == Felling.Fell.BLOCKED) {
		notes.add("the tree at " + s.tile + " wasn't felled: " + String.join("; ", why));
		TreeLog.put(rec);
		continue;
	    }
	    if(fr == Felling.Fell.FAILED) {
		notes.add("the tree at " + s.tile + " didn't fall (an axe on the belt?)");
		TreeLog.put(rec);
		continue;
	    }
	    ret[1]++;
	    TreeLog.felled(ctx, s.tile);
	    ctx.sleep(1500);
	    tiles = ctx.arrive(z);
	    for(Gob st : ctx.gobs(g2 -> Trees.isstump(BotContext.resname(g2)) && BotContext.tileof(g2.rc).equals(s.tile))) {
		if(Felling.destroy(ctx, st))
		    ret[2]++;
		break;
	    }
	    if(saw) {
		/* The blocks stay on the ground with the boards. */
		ret[4] += sawlogs(ctx, z, f.kind, notes);
	    } else {
		int stacked = stacklogs(ctx, z, f.kind, logzs, farmmid, notes);
		ret[3] += stacked;
		logroom -= stacked;
		blocks(ctx, z, f.kind, carriednames, plants, notes);
	    }
	}
	if(noseeds > 0)
	    notes.add(noseeds + " grown tree(s) with no seed to take yet: left alone");
	if(!noseedopt.isEmpty())
	    notes.add("no option known to give seeds on " + String.join(", ", noseedopt) + " (game fact menu.treeseed)");
	if(!nofell.isEmpty())
	    notes.add("not felling: " + String.join("; ", new LinkedHashSet<>(nofell)));
	/* Blocks and logs left from earlier runs, and what is still carried. */
	if(dropmode || (!keepmode && (logroom != null) && (logroom <= 0))) {
	    ret[4] += sawlogs(ctx, z, f.kind, notes);
	} else {
	    blocks(ctx, z, f.kind, carriednames, plants, notes);
	    ret[3] += stacklogs(ctx, z, f.kind, logzs, farmmid, notes);
	}
	storecarried(ctx, carriednames, plants, notes);
	return(ret);
    }

    /* Back at the farm (storing or counting log room may have taken the character away), and the object id once it has loaded again. */
    private static Gob back(BotContext ctx, Areas.Area z, long id) {
	ctx.arrive(z);
	ctx.waitfor(() -> ctx.ui.sess.glob.oc.getgob(id) != null, 5000);
	return(ctx.ui.sess.glob.oc.getgob(id));
    }

    /* Picks up the blocks of the kind in the farm and its Log recovery areas, and stores them. */
    private void blocks(BotContext ctx, Areas.Area z, String kind, Set<String> carriednames, Set<String> plants, List<String> notes) throws Exception {
	for(Areas.Area a : logsources(ctx, z, kind)) {
	    while(true) {
		haven.Area tiles = ctx.arrive(a);
		int n = Felling.pickblocks(ctx, tiles, w -> Trees.iskind(w, kind));
		for(WItem w : ctx.items(ctx.maininv())) {
		    String nm = BotContext.itemname(w);
		    if(Felling.blockwood(nm) != null)
			carriednames.add(nm);
		}
		if(n == 0)
		    break;
		if(!storecarried(ctx, carriednames, plants, notes))
		    return;
	    }
	}
    }

    /* Stacks the logs of the kind lying in the farm and its Log recovery areas. Returns how many. */
    /*
     * Saws up the logs of kind lying in the farm, its Log recovery areas and where its trees fell,
     * each where it lies, the boards dropped. Returns the logs sawn up.
     */
    private int sawlogs(BotContext ctx, Areas.Area z, String kind, List<String> notes) {
	int n = 0;
	Set<Long> failed = new HashSet<>();
	Predicate<String> wanted = r -> Trees.islog(r) && Trees.iskind(r, kind);
	List<Areas.Area> src = logsources(ctx, z, kind);
	for(int i = 0; i <= src.size(); i++) {
	    while(true) {
		ctx.check();
		Gob l;
		if(i < src.size()) {
		    haven.Area tiles = ctx.arrive(src.get(i));
		    l = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(g -> wanted.test(BotContext.resname(g)) && !failed.contains(g.id) && !BotContext.carried(g))));
		} else {
		    l = TreeFall.nextlog(ctx, wanted, ctx.arrive(z), failed);
		}
		if(l == null)
		    break;
		long id = l.id;
		ctx.note("Sawing up the %s at %s", Inv.shortname(BotContext.resname(l)), BotContext.tileof(l.rc));
		if(Sawing.sawdrop(ctx, l) < 0) {
		    notes.add("a log couldn't be sawn up (a saw on the belt?): logs left where they lie");
		    return(n);
		}
		if(ctx.ui.sess.glob.oc.getgob(id) != null)
		    failed.add(id);
		else
		    n++;
	    }
	}
	return(n);
    }

    private int stacklogs(BotContext ctx, Areas.Area z, String kind, List<Areas.Area> logzs, Coord2d from, List<String> notes) {
	int n = 0;
	if(logzs.isEmpty())
	    return(0);
	Set<Long> failed = new HashSet<>();
	for(Areas.Area a : logsources(ctx, z, kind)) {
	    while(true) {
		ctx.check();
		haven.Area tiles = ctx.arrive(a);
		List<Gob> logs = ctx.gobs(BotContext.inarea(tiles).and(g -> {
			String r = BotContext.resname(g);
			return(Trees.islog(r) && Trees.iskind(r, kind) && !failed.contains(g.id) && !BotContext.carried(g));
		    }));
		Gob l = ctx.nearest(logs);
		if(l == null)
		    break;
		if(Felling.footprint(ctx, BotContext.resname(l)) == null) {
		    notes.add(Inv.shortname(BotContext.resname(l)) + " has no measured footprint: logs left where they are");
		    return(n);
		}
		if(Felling.stack(ctx, l, logzs, from)) {
		    n++;
		} else {
		    failed.add(l.id);
		    notes.add("a log couldn't be stacked (no room in the Logs areas?)");
		    return(n);
		}
	    }
	}
	/* Then the logs its trees dropped outside those areas (TreeFall remembers where). */
	while(true) {
	    ctx.check();
	    haven.Area tiles = ctx.arrive(z);
	    Gob l = TreeFall.nextlog(ctx, r -> Trees.islog(r) && Trees.iskind(r, kind), tiles, failed);
	    if(l == null)
		break;
	    if(Felling.footprint(ctx, BotContext.resname(l)) == null) {
		notes.add(Inv.shortname(BotContext.resname(l)) + " has no measured footprint: logs left where they are");
		return(n);
	    }
	    if(Felling.stack(ctx, l, logzs, from)) {
		n++;
	    } else {
		failed.add(l.id);
		notes.add("a log couldn't be stacked (no room in the Logs areas?)");
		return(n);
	    }
	}
	return(n);
    }

    /* Sprouted pots of the farm's kind, from the tables into its empty spots. Returns how many were planted. */
    private int plant(BotContext ctx, Areas.Area z, List<String> notes) {
	Trees.Farm f = Trees.farm(z);
	haven.Area tiles = ctx.arrive(z);
	int planted = 0;
	while(true) {
	    ctx.check();
	    tiles = ctx.arrive(z);
	    List<Coord> spots = emptyspots(ctx, tiles, f);
	    if(spots.isEmpty())
		break;
	    int room = ctx.fitcount(ctx.maininv(), POTSZ);
	    if(room == 0) {
		notes.add("no room in the inventory for a pot");
		break;
	    }
	    int[] taken = {0};
	    int asked = Math.min(room, spots.size());
	    waiting = 0;
	    for(Table t : tables(ctx, f.kind, asked, taken))
		waiting += t.planted;
	    /* Sprouted pots still carried from a run that couldn't plant them go in too. */
	    if((taken[0] == 0) && (carriedpot(ctx, s -> s == Pots.State.SPROUTED) == null))
		break;
	    tiles = ctx.arrive(z);
	    spots = emptyspots(ctx, tiles, f);
	    for(Coord tc : spots) {
		ctx.check();
		WItem pot = carriedpot(ctx, s -> s == Pots.State.SPROUTED);
		if(pot == null)
		    break;
		if(plantone(ctx, pot, tc, f))
		    planted++;
		else
		    ctx.log("Trees: couldn't plant on tile %s; trying the next spot", tc);
	    }
	    storepots(ctx);
	    if(carriedpot(ctx, s -> s == Pots.State.SPROUTED) != null) {
		notes.add("a sprouted pot could not be planted and is still carried");
		break;
	    }
	    /* The tables gave fewer than asked: none left to plant, no need to walk back and look. */
	    if(taken[0] < asked)
		break;
	}
	return(planted);
    }

    private boolean plantone(BotContext ctx, WItem pot, Coord tc, Trees.Farm f) {
	Coord2d mc = BotContext.tilecenter(tc);
	double q = Pots.saplingq(pot.item);
	/* Nothing (a grown tree) may stand between the character and the tile: the game walks straight. */
	if(!Reach.clearto(ctx, mc, 3 * MCache.tilesz.x))
	    return(false);
	if(!ctx.itemmenu(pot, GameFacts.s("menu.planttree")))
	    return(false);
	if(!ctx.waitfor(ctx::placing, 4000))
	    return(false);
	ctx.place(mc, 0);
	boolean ok = ctx.waitfor(() -> Pots.state(pot) == Pots.State.EMPTY, 20000);
	ctx.sleep(400);
	popups(ctx);
	if(!ok) {
	    if(ctx.placing())
		ctx.cancelplace();
	    return(false);
	}
	TreeLog.planted(ctx, tc, f.kind, q);
	return(true);
    }

    /* Preparing pots */

    private static double waterlitres(BotContext ctx, Gob barrel) {
	Window w = Swill.openwnd(ctx, barrel, GameFacts.s("win.barrel"));
	if(w == null)
	    return(0);
	double l = Swill.readcistern(ctx.texts(w))[0];
	ctx.closewait(w);
	return(Math.max(0, l));
    }

    private static boolean watery(Gob b) {
	return(Barrels.watery(b));
    }

    /* Compost bins */

    private static final String[] BINS = {GameFacts.s("obj.compostbin")};
    private boolean tended;

    /* Areas with both the Compost and the Tree soil role: mulch for the pots is taken from their bins. */
    private static List<Areas.Area> mulchbins(BotContext ctx) {
	List<Areas.Area> ret = new ArrayList<>();
	for(Areas.Area a : withrole(ctx, Trees.SOIL)) {
	    if(a.has(Trees.COMPOST, null))
		ret.add(a);
	}
	return(ret);
    }

    /* Shift+click on a single item, also one inside a stack: into the inventory. */
    private static void xfer(BotContext ctx, GItem it) {
	synchronized(ctx.ui) {it.wdgmsg("transfer", Coord.z);}
    }

    /* Mulch to storage: the areas (not Overflow) whose Put takes it, and the free squares in their containers. */
    private static int mulchroom(BotContext ctx, List<Areas.Area> into) {
	int room = 0;
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has("overflow", null) || a.has(Trees.COMPOST, null))
		continue;
	    boolean takes = false;
	    for(String m : GameFacts.list("tree.soil"))
		takes |= a.puts(m) || a.puts(Inv.shortname(m));
	    if(!takes)
		continue;
	    haven.Area tiles = ctx.arrive(a);
	    int n = 0;
	    for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)))) {
		ctx.check();
		Inventory inv = open(ctx, g);
		if(inv == null)
		    continue;
		n += ctx.fitcount(inv, Coord.of(1, 1));
		ctx.closewait(inv);
	    }
	    if(n > 0) {
		into.add(a);
		room += n;
	    }
	}
	return(room);
    }

    /*
     * Tends the bins of the mulch areas, once a run: worms over the area's setting are stored like deposit
     * or dropped. Mulch left after the pots goes to the mulch storage, trip after trip, until the bins are
     * empty or the storage is full: mulch can't go back into a bin.
     */
    private void tendbins(BotContext ctx, List<String> notes) throws Exception {
	if(tended)
	    return;
	tended = true;
	List<Areas.Area> zs = mulchbins(ctx);
	if(zs.isEmpty())
	    return;
	String worm = GameFacts.s("item.earthworm");
	Set<String> soilnames = new HashSet<>(GameFacts.list("tree.soil"));
	Predicate<WItem> ismulch = w -> soilnames.contains(BotContext.itemname(w));
	List<Areas.Area> into = new ArrayList<>();
	int room = mulchroom(ctx, into);
	int worms = 0, mulch = 0, dropped = 0, trips = 0, left = 0;
	Set<Long> done = new HashSet<>();
	boolean more = true;
	while(more) {
	    more = false;
	    int tw = 0, tm = 0;
	    trip:
	    for(Areas.Area z : zs) {
		int keep = Trees.wormkeep(z);
		if((keep < 0) && (room <= 0))
		    continue;
		haven.Area tiles = ctx.arrive(z);
		for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(BINS)))) {
		    ctx.check();
		    if(done.contains(g.id))
			continue;
		    if((keep < 0) && (room <= 0))
			break;
		    if(ctx.freeslots(ctx.maininv()) <= 2) {
			more = true;
			break trip;
		    }
		    Inventory inv = open(ctx, g);
		    if(inv == null)
			continue;
		    boolean cut = false;
		    if(keep >= 0) {
			List<GItem> ws = singles(ctx, inv, worm::equals);
			for(int i = keep; i < ws.size(); i++) {
			    if(ctx.freeslots(ctx.maininv()) <= 2) {
				cut = true;
				break;
			    }
			    xfer(ctx, ws.get(i));
			    ctx.sleep(150);
			    tw++;
			}
		    }
		    for(GItem m : singles(ctx, inv, soilnames::contains)) {
			if(room <= 0)
			    break;
			if(ctx.freeslots(ctx.maininv()) <= 2) {
			    cut = true;
			    break;
			}
			xfer(ctx, m);
			ctx.sleep(150);
			room--;
			tm++;
		    }
		    ctx.closewait(inv);
		    if(cut) {
			more = true;
			break trip;
		    }
		    done.add(g.id);
		}
	    }
	    if(tm > 0) {
		trips++;
		for(Iterator<Areas.Area> it = into.iterator(); it.hasNext() && (Inv.units(ctx, ismulch) > 0);) {
		    Areas.Area a = it.next();
		    haven.Area tiles = ctx.arrive(a);
		    Storing.storein(ctx, a, tiles, ismulch, Areas.KCONTAINERS, true, null);
		    /* Something left over: this area is full. */
		    if(Inv.units(ctx, ismulch) > 0)
			it.remove();
		}
		left = Inv.units(ctx, ismulch);
	    }
	    if(tw > 0) {
		for(BotManager.Step st : ctx.mgr().parsejob("deposit only=" + worm))
		    ctx.mgr().runstep(st);
		dropped += Felling.dropall(ctx, worm);
	    }
	    mulch += tm;
	    worms += tw;
	    /* A bag that got nothing more, or that can't be emptied, ends it. */
	    if((tm + tw == 0) || (left > 0))
		more = false;
	}
	if(mulch > 0) {
	    notes.add(mulch + " mulch taken from the compost bins to storage" + ((trips > 1) ? (" in " + trips + " trips") : ""));
	    if(left > 0)
		notes.add(left + " mulch still carried: the mulch storage took less than its free squares");
	}
	if(worms > 0)
	    notes.add(worms + " worms taken from the compost bins" + ((dropped > 0) ? (", " + dropped + " dropped: nothing had room") : ""));
    }

    /* A Tree water area holding a well, and in it a barrel that is empty or holds water, or null. */
    private static Object[] wellbarrel(BotContext ctx) {
	for(Areas.Area a : withrole(ctx, Trees.WATER)) {
	    haven.Area wt = ctx.arrive(a);
	    Gob well = ctx.nearest(ctx.gobs(BotContext.inarea(wt).and(BotContext.named(GameFacts.s("obj.well")))));
	    if(well == null)
		continue;
	    Gob b = ctx.nearest(ctx.gobs(BotContext.inarea(wt).and(BotContext.named(Barrels.BARRELS)).and(g -> !Barrels.filled(g) || watery(g))));
	    if(b != null)
		return(new Object[] {a, well, b});
	}
	return(null);
    }

    /*
     * Fills a barrel at a well, as the feed bot does for coops: lifted, held to the well (ready ->
     * filling -> ready), put back where it stood. Returns the barrel's id, or null.
     */
    private static Long fillatwell(BotContext ctx) {
	Object[] wb = wellbarrel(ctx);
	if(wb == null)
	    return(null);
	Areas.Area a = (Areas.Area)wb[0];
	Gob well = (Gob)wb[1], b = (Gob)wb[2];
	long ready = GameFacts.i("mark.well.ready"), filling = GameFacts.i("mark.well.filling");
	Coord2d pos = b.rc;
	double ang = b.a;
	ctx.note("Filling the barrel at %s from the well in %s", pos, a.name);
	if(!Swill.lift(ctx, b)) {
	    ctx.log("Trees: couldn't lift the barrel at %s to fill it at the well", pos);
	    return(null);
	}
	if(!ctx.reach(well))
	    ctx.note("Couldn't walk next to the well; right-clicking it so the game walks there");
	ctx.waitfor(() -> BotContext.marker(well) == ready, 5000);
	ctx.rclick(well);
	if(ctx.waitfor(() -> BotContext.marker(well) == filling, 8000))
	    ctx.waitfor(() -> BotContext.marker(well) == ready, 120000);
	ctx.waitfor(() -> watery(b), 3000);
	boolean ok = watery(b);
	if(!Swill.putdown(ctx, b, pos, ang))
	    ctx.log("Trees: the barrel couldn't be put back at %s", pos);
	if(!ok) {
	    ctx.log("Trees: the barrel got no water at the well in %s", a.name);
	    return(null);
	}
	return(b.id);
    }

    /*
     * Fills as many pots as there are empty spots, pots, table room, soil, seeds and water for,
     * and puts them in the herbalist tables. Returns how many.
     */
    private int prepare(BotContext ctx, Areas.Area z, List<String> notes) {
	Trees.Farm f = Trees.farm(z);
	Set<String> plants = Trees.plants(f.kind);
	if(plants.isEmpty()) {
	    notes.add("no planting item is known for " + f.kind + ": fill and plant one pot by hand first");
	    return(0);
	}
	haven.Area tiles = ctx.arrive(z);
	int spots = emptyspots(ctx, tiles, f).size();
	if(spots == 0)
	    return(0);
	/* Tables: pots already on the way count against the empty spots. */
	List<Table> tabs = tables(ctx, f.kind, 0, null);
	storepots(ctx);
	int room = 0, onway = 0;
	for(Table t : tabs) {
	    room += t.free;
	    onway += t.planted + t.sprouted;
	}
	if(tabs.isEmpty()) {
	    notes.add("no herbalist table in an area with the Herbalist tables role");
	    return(0);
	}
	spots -= onway;
	if(spots <= 0)
	    return(0);
	/* Pots, soil, seeds, water. */
	List<Stock> pots = survey(ctx, withrole(ctx, Trees.POTS), Storing.DEFCONTAINERS, n -> n.equals(GameFacts.s("item.treepot")));
	Set<String> soilnames = new HashSet<>(GameFacts.list("tree.soil"));
	List<Stock> soil = survey(ctx, withrole(ctx, Trees.SOIL), Storing.DEFCONTAINERS, soilnames::contains);
	/* Mulch straight from the compost bins of areas that are Compost and Tree soil both. */
	soil.addAll(survey(ctx, mulchbins(ctx), BINS, soilnames::contains));
	List<Areas.Area> seedareas = new ArrayList<>();
	for(Areas.Area a : withrole(ctx, Areas.QSEEDS)) {
	    for(String p : plants) {
		if(a.puts(p) || a.takes(p) || a.puts(Inv.shortname(p)) || a.takes(Inv.shortname(p))) {
		    seedareas.add(a);
		    break;
		}
	    }
	}
	if(seedareas.isEmpty()) {
	    notes.add("no Quality seeds area lists " + Inv.shortnames(plants) + " in Put or Take");
	    return(0);
	}
	List<Stock> seeds = survey(ctx, seedareas, Storing.DEFCONTAINERS, plants::contains);
	int persoil = GameFacts.i("num.pot.soil", 4);
	double perwater = GameFacts.d("num.pot.water");
	List<Long> barrels = new ArrayList<>();
	double water = 0;
	boolean well = false;
	for(Areas.Area a : withrole(ctx, Trees.WATER)) {
	    haven.Area wt = ctx.arrive(a);
	    if(!ctx.gobs(BotContext.inarea(wt).and(BotContext.named(GameFacts.s("obj.well")))).isEmpty())
		well = true;
	    for(Gob b : ctx.gobs(BotContext.inarea(wt).and(BotContext.named(Barrels.BARRELS)))) {
		if(!watery(b))
		    continue;
		double l = waterlitres(ctx, b);
		if(l >= perwater) {
		    barrels.add(b.id);
		    water += Math.floor(l / perwater) * perwater;
		}
	    }
	}
	int bywater = (int)Math.floor(water / perwater);
	/* A well with a barrel to fill at it is water enough. */
	if(well) {
	    if(wellbarrel(ctx) != null)
		bywater = Math.max(bywater, spots);
	    else if(bywater < spots)
		notes.add("the Tree water area with the well has no empty barrel or barrel of water to fill at it");
	}
	int n = Math.min(Math.min(Math.min(spots, room), Math.min(total(pots), total(soil) / persoil)), Math.min(total(seeds), bywater));
	ctx.log("Trees: %s needs %d pots; tables have room for %d, %d empty pots, soil for %d, %d seeds, water for %d -> %d",
		z.name, spots, room, total(pots), total(soil) / persoil, total(seeds), bywater, n);
	if(n < spots) {
	    List<String> why = new ArrayList<>();
	    if(room < spots) why.add("table room " + room);
	    if(total(pots) < spots) why.add("empty pots " + total(pots));
	    if(total(soil) / persoil < spots) why.add("soil for " + (total(soil) / persoil));
	    if(total(seeds) < spots) why.add("seeds " + total(seeds));
	    if(bywater < spots) why.add("water for " + bywater);
	    notes.add((spots - n) + " spots wait: " + String.join(", ", why));
	}
	int done = 0;
	String[] err = {null};
	while((done < n) && (err[0] == null)) {
	    ctx.check();
	    /* As many pots each trip as the inventory holds. */
	    int k = Math.min(n - done, ctx.fitcount(ctx.maininv(), POTSZ) + carried(ctx, w -> Pots.state(w) == Pots.State.EMPTY).size());
	    if(k <= 0) {
		err[0] = "no room in the inventory for a pot";
		break;
	    }
	    int got = preparebatch(ctx, k, pots, soil, seeds, barrels, tabs, persoil, perwater, plants, err);
	    done += got;
	    if((got == 0) && (err[0] == null))
		err[0] = "no pot was finished";
	}
	if(err[0] != null)
	    notes.add("stopped after " + done + " pots: " + err[0]);
	storepots(ctx);
	return(done);
    }

    /* The pots carried that pass p, the best first. */
    private static List<WItem> carried(BotContext ctx, Predicate<WItem> p) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(Pots.ispot(w) && p.test(w))
		ret.add(w);
	}
	ret.sort((a, b) -> Double.compare(Quality.of(b.item), Quality.of(a.item)));
	return(ret);
    }

    /*
     * Up to k pots in one trip: taken out of storage, given soil, water and a seed, then put in the
     * tables. Returns how many went into a table; err[0] says why it stopped short.
     */
    private int preparebatch(BotContext ctx, int k, List<Stock> pots, List<Stock> soil, List<Stock> seeds, List<Long> barrels,
			     List<Table> tabs, int persoil, double perwater, Set<String> plants, String[] err) {
	String potname = GameFacts.s("item.treepot");
	/* The pots: the best empty ones, carried ones counted. */
	while(carried(ctx, w -> Pots.state(w) == Pots.State.EMPTY).size() < k) {
	    ctx.check();
	    Stock ps = best(pots);
	    if(ps == null)
		break;
	    ctx.arrive(ps.area);
	    Inventory inv = open(ctx, gob(ctx, ps.gob));
	    if(inv == null) {
		ps.qs.clear();
		continue;
	    }
	    while((carried(ctx, w -> Pots.state(w) == Pots.State.EMPTY).size() < k) && !ps.qs.isEmpty()
		  && (ctx.fitcount(ctx.maininv(), POTSZ) > 0)) {
		Stock b = best(pots);
		if((b != ps) && (b != null) && (b.best() > ps.best()))
		    break;
		WItem take = null;
		for(WItem w : ctx.items(inv)) {
		    if(potname.equals(BotContext.itemname(w)) && (Pots.state(w) == Pots.State.EMPTY)
		       && ((take == null) || (Quality.of(w.item) > Quality.of(take.item))))
			take = w;
		}
		ps.qs.remove(0);
		if(take == null) {
		    ps.qs.clear();
		    break;
		}
		int had = carried(ctx, w -> Pots.state(w) == Pots.State.EMPTY).size();
		ctx.transfer(take);
		ctx.waitfor(() -> carried(ctx, w -> Pots.state(w) == Pots.State.EMPTY).size() > had, 3000);
	    }
	    ctx.closewait(inv);
	}
	Predicate<WItem> needsoil = w -> ((Pots.state(w) == Pots.State.EMPTY) || (Pots.state(w) == Pots.State.FILLING))
	    && (Pots.soil(Pots.line(w.item)) < persoil);
	Predicate<WItem> needwater = w -> (Pots.state(w) == Pots.State.FILLING) && (Pots.soil(Pots.line(w.item)) >= persoil)
	    && (Pots.water(Pots.line(w.item)) < perwater);
	Predicate<WItem> needseed = w -> (Pots.state(w) == Pots.State.FILLING) && (Pots.soil(Pots.line(w.item)) >= persoil)
	    && (Pots.water(Pots.line(w.item)) >= perwater);
	if(carried(ctx, needsoil).isEmpty() && carried(ctx, needwater).isEmpty() && carried(ctx, needseed).isEmpty()) {
	    err[0] = pots.isEmpty() ? "no empty pot left" : "couldn't take an empty pot";
	    return(0);
	}
	/* Soil, the best first, wherever it is, the best pot first. */
	Set<String> soilnames = new HashSet<>(GameFacts.list("tree.soil"));
	while(!carried(ctx, needsoil).isEmpty()) {
	    ctx.check();
	    Stock ss = best(soil);
	    if(ss == null) {
		err[0] = "the soil ran out";
		break;
	    }
	    ctx.arrive(ss.area);
	    Inventory inv = open(ctx, gob(ctx, ss.gob));
	    if(inv == null) {
		ss.qs.clear();
		continue;
	    }
	    boolean bad = false;
	    while(!carried(ctx, needsoil).isEmpty() && !ss.qs.isEmpty()) {
		/* Leave this container when another holds better soil. */
		Stock b = best(soil);
		if((b != ss) && (b != null) && (b.best() > ss.best()))
		    break;
		List<GItem> have = singles(ctx, inv, soilnames::contains);
		if(have.isEmpty()) {
		    ss.qs.clear();
		    break;
		}
		WItem pot = carried(ctx, needsoil).get(0);
		int before = Pots.soil(Pots.line(pot.item));
		ss.qs.remove(0);
		if(!useon(ctx, inv, have.get(0), pot, () -> Pots.soil(Pots.line(pot.item)) > before)) {
		    bad = true;
		    break;
		}
	    }
	    ctx.closewait(inv);
	    if(bad) {
		err[0] = "the pot didn't take the soil";
		break;
	    }
	}
	/* Water: each pot on the cursor, used on a barrel. Taking it to the cursor and back makes a new item of it. */
	while(!carried(ctx, needwater).isEmpty()) {
	    ctx.check();
	    if(barrels.isEmpty()) {
		Long filled = fillatwell(ctx);
		if(filled == null) {
		    err[0] = "no barrel has water left";
		    break;
		}
		barrels.add(filled);
	    }
	    Gob b = gob(ctx, barrels.get(0));
	    if((b == null) || !watery(b) || !ctx.reach(b)) {
		barrels.remove(0);
		continue;
	    }
	    int left = carried(ctx, needwater).size();
	    ctx.take(carried(ctx, needwater).get(0));
	    if(!ctx.waitfor(ctx::holding, 3000)) {
		err[0] = "couldn't pick the pot up";
		break;
	    }
	    ctx.itemactgob(b, 0);
	    boolean ok = ctx.waitfor(() -> {GItem h = held(ctx); return((h != null) && (Pots.water(Pots.line(h)) >= perwater));}, 8000);
	    ctx.putback();
	    ctx.sleep(300);
	    if(!ok)
		barrels.remove(0);
	    if(ctx.holding() || (carried(ctx, needwater).size() + carried(ctx, needseed).size() < left)) {
		err[0] = "the pot was lost at the barrel";
		break;
	    }
	}
	/* The best seed into each pot. */
	while(!carried(ctx, needseed).isEmpty()) {
	    ctx.check();
	    Stock ss = best(seeds);
	    if(ss == null) {
		err[0] = "the seeds ran out";
		break;
	    }
	    ctx.arrive(ss.area);
	    Inventory inv = open(ctx, gob(ctx, ss.gob));
	    if(inv == null) {
		ss.qs.clear();
		continue;
	    }
	    boolean bad = false;
	    while(!carried(ctx, needseed).isEmpty()) {
		List<GItem> have = singles(ctx, inv, plants::contains);
		if(have.isEmpty()) {
		    ss.qs.clear();
		    break;
		}
		if(!ss.qs.isEmpty())
		    ss.qs.remove(0);
		WItem pot = carried(ctx, needseed).get(0);
		if(!useon(ctx, inv, have.get(0), pot, () -> Pots.state(pot) == Pots.State.PLANTED)) {
		    bad = true;
		    break;
		}
	    }
	    ctx.closewait(inv);
	    if(bad) {
		err[0] = "the pot didn't take the seed";
		break;
	    }
	}
	/* Into the tables with room. */
	int done = 0;
	for(Table t : tabs) {
	    if(carried(ctx, w -> Pots.state(w) == Pots.State.PLANTED).isEmpty())
		break;
	    if(t.free <= 0)
		continue;
	    ctx.arrive(t.area);
	    Inventory inv = open(ctx, gob(ctx, t.gob));
	    if(inv == null)
		continue;
	    while((t.free > 0) && (ctx.fitcount(inv, POTSZ) > 0)) {
		List<WItem> planted = carried(ctx, w -> Pots.state(w) == Pots.State.PLANTED);
		if(planted.isEmpty())
		    break;
		WItem pot = planted.get(0);
		ctx.transfer(pot);
		if(!ctx.waitfor(() -> pot.parent != ctx.maininv(), 3000))
		    break;
		t.free--;
		done++;
	    }
	    if(ctx.fitcount(inv, POTSZ) <= 0)
		t.free = 0;
	    ctx.closewait(inv);
	}
	if(!carried(ctx, w -> Pots.state(w) == Pots.State.PLANTED).isEmpty() && (err[0] == null))
	    err[0] = "no herbalist table had room for the planted pots (they are still carried)";
	return(done);
    }
}
