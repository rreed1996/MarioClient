package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * clay area=AREA count=N
 * Digs ball clay on every shallow water tile of a Ball Clay area and stores it
 * in the nearest Storage area whose Put list takes it (stockpiles where its
 * badge allows). The clay and the storage may be in other route networks: to
 * store, the bot travels home to its hearth fire and goes on from there; back
 * to the clay it goes by walk links, roads or a thingwall trip. A shovel must be in the belt or hands.
 *
 * Dig (recording 2026-12-18): the Dig action, a Shift-click on a tile; the game
 * digs that tile (2-3 clay) and goes on to the next ones near it by itself
 * while the Dig cursor is up. A tile dug once says "This spot has already been
 * dug out." Anything else that comes up is dropped. Dug tiles are remembered (claydug.txt) and dug again only after
 * num.clay.regrow hours.
 */
public class ClayBot extends Bot {
    public static final String ROLE = "ballclay";
    static final String DUG = "claydug.txt";
    /* Stop digging to store at this many free squares. */
    static final int KEEPFREE = 4;
    /* Within this many tiles of the area's edge, the next tile is walked to straight. */
    static final int NEAREDGE = 10;
    /* The network of the Ball Clay area being dug (when no waypoint is near the character). */
    static volatile String claynet = null;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	/* store=only: the clay carried goes to storage, nothing is dug (before bed, after a job that ended early). */
	if(arg(args, "store", "").equalsIgnoreCase("only")) {
	    store(ctx);
	    return;
	}
	/* A milk refill that travels home to the hearth fire stores the clay carried while there. */
	try(Needs.Held h = Needs.athome(c -> {if(carried(c) > 0) store(c, true);})) {
	    run0(ctx, args);
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(Exception | Error e) {
	    /*
	     * Ended early (an animal, knocked out, ...) with clay on the character: it is stored before
	     * going to bed (owner, 2026-12-18: "always empty the clay before going to bed").
	     */
	    if(carried(ctx) > 0)
		ctx.mgr().beforebed.addAll(ctx.mgr().parsejob("clay store=only"));
	    throw(e);
	}
    }

    void run0(BotContext ctx, Map<String, String> args) throws Exception {
	int want = 0;
	String cs = arg(args, "count", "").trim();
	if(!cs.isEmpty() && !cs.equalsIgnoreCase("all")) {
	    try {
		want = Integer.parseInt(cs);
	    } catch(NumberFormatException e) {
		throw(new IllegalArgumentException("count= must be a number of clay (or empty for every tile)"));
	    }
	}
	if(AutoRun.fill)
	    want = 0;
	List<Areas.Area> das = digareas(ctx, arg(args, "area", ""));
	/* Home first, then the weariness: the trip home may change it (owner, 2026-12-22). */
	homestart(ctx);
	if(tooweary(ctx, das))
	    return;
	String err = Tools.put(ctx, Felling::isshovel, "shovel");
	if(err != null)
	    throw(new IllegalStateException("Can't dig clay: " + err));
	/* Clay already carried goes to storage first, so the count is only what this run digs. */
	store(ctx);
	/* Room left in the Ball Clay storage (owner, 2026-12-18): full, nothing is dug. */
	int sroom = storeroom(ctx);

	int made = 0;
	double qlo = Double.MAX_VALUE, qhi = -Double.MAX_VALUE;
	String why = null;
	boolean full = false;
	int tiles = 0;
	outer:
	for(Areas.Area da : das) {
	    /* This run: dug, dug out, or not diggable. Kept as places within the area, not map tiles: the
	     * map's tile numbers change after the trip home to the hearth fire (owner: it retried dug tiles). */
	    Set<Coord> done = new HashSet<>();
	    claynet = Networks.of(da, ctx.graph, ctx.lc);
	    int fails = 0;
	    while((want <= 0) || (made < want)) {
		if(sroom - carried(ctx) <= 0) {
		    if(carried(ctx) > 0) {
			store(ctx);
			sroom = storeroom(ctx);
		    }
		    if(sroom <= 0) {
			why = "the Ball Clay storage is full";
			full = true;
			break outer;
		    }
		}
		if(milkout(ctx)) {
		    milkrun(ctx, da);
		    sroom = storeroom(ctx);
		    continue;
		}
		ctx.check();
		if(ctx.freeslots(ctx.maininv()) <= KEEPFREE) {
		    store(ctx);
		    sroom = storeroom(ctx);
		    if(ctx.freeslots(ctx.maininv()) <= KEEPFREE) {
			why = "no room in the inventory for clay, even after storing";
			break outer;
		    }
		    continue;
		}
		Area ta = goto_(ctx, da);
		Coord t = picktile(ctx, da, ta, done);
		if(t == null)
		    break;
		Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
		before.addAll(ctx.items(ctx.maininv()));
		int room = (want <= 0) ? Integer.MAX_VALUE : (want - made);
		room = Math.min(room, sroom - carried(ctx));
		ctx.note("Digging clay from tile %s", t);
		Set<Coord> dug = new HashSet<>();
		boolean[] drank = {false};
		int got = dig(ctx, t, before, room, dug, drank);
		if(!drank[0])
		    dug.add(t);
		for(Coord d : dug) {
		    done.add(d.sub(ta.ul));
		    markdug(da, ta, d);
		}
		if(got < 0) {
		    /* Dug out already (by hand, or a run before): not a failure, the next tile. */
		    ctx.log("Clay: tile %s is dug out already", t);
		    continue;
		}
		if((got == 0) && drank[0])
		    continue;
		if(got == 0) {
		    /* Nothing came and the game said nothing: the next tile. */
		    if(++fails >= 8) {
			why = "8 tiles in a row in " + da.name + " gave no clay";
			break outer;
		    }
		    continue;
		}
		fails = 0;
		tiles += Math.max(1, dug.size());
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(before.contains(w) || !isclay(BotContext.itemname(w)))
			continue;
		    double q = BotContext.q(w);
		    if(q >= 0) {
			qlo = Math.min(qlo, q);
			qhi = Math.max(qhi, q);
		    }
		}
		made += got;
		ctx.log("Clay: %d from %d tile(s) near %s (%d%s)", got, Math.max(1, dug.size()), t, made, (want > 0) ? (" of " + want) : "");
	    }
	}
	store(ctx);
	AutoRun.setmade(made);
	String qs = (qlo <= qhi) ? (" · q" + Notify.range(qlo, qhi)) : "";
	String line = String.format("Clay: dug and stored %d ball clay from %d tile(s)%s", made, tiles, (want > 0) ? (" (wanted " + want + ")") : "");
	String tail = (why != null) ? ("; stopped: " + why) : "";
	ctx.log("%s%s", line, tail);
	Notify.post("clay", String.format("🟤 **Clay: %d ball clay dug and stored**", made),
		    String.format("%d tile(s) dug%s", tiles, qs),
		    (why != null) ? ("⚠ Stopped: " + why) : ((want <= 0) ? "Every shallow water tile is dug out" : ""));
	if((why != null) && !(full && PileRoom.filled()))
	    throw(new IllegalStateException("Dug " + made + " clay: " + why));
    }

    /*
     * Before any work, once home (owner, 2026-12-22: "it should have just went to bed"): without the Travel
     * Weariness for the road to any of the clay areas, nothing is dug and the character goes straight to
     * bed, which clears it. Not a failure.
     */
    static boolean tooweary(BotContext ctx, List<Areas.Area> das) {
	double used = Travel.weariness(ctx), least = Double.MAX_VALUE;
	for(Areas.Area da : das)
	    least = Math.min(least, ctx.nav.roadneed(da));
	if(das.isEmpty() || (least <= 0) || (used + least < 100))
	    return(false);
	String m = String.format("%.1f%% Travel Weariness used, the road to the clay costs %.1f%%", used, least);
	ctx.log("Clay: %s; going to bed instead", m);
	Notify.post("clay", "🟤 **Clay: went to bed instead of digging**", m);
	AutoRun.setmade(0);
	if(carried(ctx) > 0)
	    ctx.mgr().beforebed.addAll(ctx.mgr().parsejob("clay store=only"));
	ctx.mgr().weary = true;
	return(true);
    }

    /*
     * Starting in another network than the clay's storage (a run cut off on the way leaves the character
     * there): home to the hearth fire first, as on every trip back to the storage. The storage is looked at
     * before digging, and there may be no route to it from here.
     */
    static void homestart(BotContext ctx) {
	String here = Networks.here(ctx, 30 * MCache.tilesz.x), other = null;
	if(here == null)
	    return;
	for(Areas.Area a : ctx.areas.all()) {
	    boolean takes = false;
	    for(String nm : GameFacts.list("item.ballclay"))
		takes |= (a.putentry(nm) != null);
	    String net = takes ? Networks.of(a, ctx.graph, ctx.lc) : null;
	    if(here.equals(net))
		return;
	    if(net != null)
		other = net;
	}
	if(other != null) {
	    hearth(ctx, "starting in " + here + ", the storage is in " + other);
	    /* The new place and the character's meters come in. */
	    ctx.waitquiet(1000, 5000);
	}
    }

    /*
     * One dig from tile t: the Dig action and a Shift-click on the tile. The game digs on to the tiles near
     * it by itself; each tile the character stands on while clay comes goes into dug. Ends when nothing new
     * has come and the character is neither walking nor digging, or at room clay or KEEPFREE squares. The
     * Dig cursor is dropped at the end. Returns how much clay came.
     */
    static int dig(BotContext ctx, Coord t, Set<WItem> before, int room, Set<Coord> dug, boolean[] drank) throws Exception {
	if(ctx.holding())
	    ctx.putback();
	int got = dig0(ctx, t, before, room, dug, drank);
	/*
	 * Thirsty (owner, 2026-12-18): the digging was stopped first, with the Dig cursor dropped and a click on
	 * the ground (a click with the cursor up digs); the drink now, then the digging goes on.
	 */
	if(drank[0]) {
	    ctx.log("Clay: stopped digging to drink");
	    /* An empty, plain cursor to drink with. */
	    dropcursor(ctx);
	    clearhand(ctx);
	    Needs.drink(ctx);
	}
	return(got);
    }

    /* Stamina or energy under the drink settings. */
    static boolean thirsty(BotContext ctx) {
	if(!Needs.drinkon)
	    return(false);
	double st = ctx.stamina(), en = ctx.energy();
	return(((st >= 0) && (st * 100 < Needs.drinkat)) || ((en >= 0) && (en * 100 < Needs.energyat)));
    }

    /* The dig itself; drinking held off (it would click with the Dig cursor up), drank[0] set when thirsty. */
    static int dig0(BotContext ctx, Coord t, Set<WItem> before, int room, Set<Coord> dug, boolean[] drank) throws Exception {
	try(AutoCloseable h = Needs.hold()) {
	    long msg0 = ctx.gui.lastmsgat;
	    if(!ctx.menuact(GameFacts.s("act.dig"))) {
		synchronized(ctx.ui) {ctx.gui.wdgmsg("act", "dig", 0);}
	    }
	    /* Cue: the Dig cursor is up. */
	    ctx.waitfor(() -> digcursor(ctx), 2000);
	    ctx.clickmap(BotContext.tilecenter(t), UI.MOD_SHIFT);
	    /* Started (clay came, or walking/digging), or the game said this spot is dug out. */
	    ctx.waitfor(() -> (newclay(ctx, before) > 0) || ctx.busy() || dugout(ctx, msg0), 10000);
	    long last = System.currentTimeMillis();
	    int n = newclay(ctx, before);
	    if((n == 0) && dugout(ctx, msg0)) {
		dropcursor(ctx);
		return(-1);
	    }
	    long start = System.currentTimeMillis();
	    while(System.currentTimeMillis() - start < 15 * 60000L) {
		/* Out of milk: this trip ends before the drinking would walk off for more (owner). */
		if(milkout(ctx)) {
		    dropcursor(ctx);
		    ctx.stopaction();
		    ctx.waitstopped(3000);
		    break;
		}
		if(thirsty(ctx)) {
		    dropcursor(ctx);
		    ctx.stopaction();
		    ctx.waitstopped(3000);
		    drank[0] = true;
		    /* The tile stood on isn't finished: dug again after the drink. */
		    Coord me = mytile(ctx);
		    if(me != null)
			dug.remove(me);
		    break;
		}
		ctx.check();
		dropother(ctx, before);
		/* Every tile the character digs on (hourglass up) is dug out after. */
		if(ctx.gui.prog != null) {
		    Coord me = mytile(ctx);
		    if(me != null)
			dug.add(me);
		}
		int c = newclay(ctx, before);
		if(c != n) {
		    n = c;
		    last = System.currentTimeMillis();
		    Coord me = mytile(ctx);
		    if(me != null)
			dug.add(me);
		}
		/* Walking to the tile or digging: not stopped yet. */
		if(ctx.busy())
		    last = Math.max(last, System.currentTimeMillis());
		/* The game said the tile is dug out (it can say so once the walk there ends). */
		if((n == 0) && dugout(ctx, msg0)) {
		    dropcursor(ctx);
		    return(-1);
		}
		if((n >= room) || (ctx.freeslots(ctx.maininv()) <= KEEPFREE)) {
		    /* The Dig cursor first: a click at the feet with it up digs there instead of stopping (owner:
		     * the inventory filled and clay came onto the cursor). */
		    dropcursor(ctx);
		    ctx.stopaction();
		    ctx.waitstopped(3000);
		    break;
		}
		/* Nothing new and not walking or digging: done here (all near dug out, tired, refused). */
		if(!ctx.busy() && (System.currentTimeMillis() - last > 3000))
		    break;
		ctx.sleep(200);
	    }
	    dropcursor(ctx);
	    /* The last clay can show a moment after the hourglass goes. */
	    final int seen = n;
	    ctx.waitfor(() -> newclay(ctx, before) > seen, 1000);
	    dropother(ctx, before);
	    clearhand(ctx);
	    return(newclay(ctx, before));
	}
    }

    /* Clay that came onto the cursor (the inventory was full): back in if there is room, else dropped. */
    static void clearhand(BotContext ctx) {
	if(!ctx.holding())
	    return;
	ctx.putback();
	if(ctx.waitfor(() -> !ctx.holding(), 1000))
	    return;
	ctx.log("Clay: no room for what is on the cursor; dropping it");
	ctx.dropheld();
	ctx.waitfor(() -> !ctx.holding(), 2000);
    }

    static boolean digcursor(BotContext ctx) {
	return(ctx.cursoris(GameFacts.s("curs.dig")));
    }

    static void dropcursor(BotContext ctx) {
	Coord2d me = ctx.mypos();
	if(me != null)
	    ctx.rclickmap(me);
    }

    static boolean dugout(BotContext ctx, long since) {
	String m = ctx.gui.lastmsgtext;
	return((ctx.gui.lastmsgat != since) && (m != null) && m.contains(GameFacts.s("msg.dugout")));
    }

    /* Drops everything that came while digging but isn't clay (owner: anything else dug up goes on the ground). */
    static void dropother(BotContext ctx, Set<WItem> before) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(before.contains(w) || (nm == null) || isclay(nm))
		continue;
	    ctx.log("Clay: dropping %s that came up with the clay", Inv.shortname(nm));
	    ctx.drop(w);
	    before.add(w);
	    ctx.waitfor(() -> w.parent != ctx.maininv(), 1000);
	}
    }

    static Coord mytile(BotContext ctx) {
	Coord2d me = ctx.mypos();
	return((me == null) ? null : me.floor(MCache.tilesz));
    }

    static boolean isclay(String nm) {
	if(nm == null)
	    return(false);
	for(String c : GameFacts.list("item.ballclay"))
	    if(nm.equals(c) || Inv.shortname(nm).equalsIgnoreCase(Inv.shortname(c))) return(true);
	return(false);
    }

    static int newclay(BotContext ctx, Set<WItem> before) {
	int b = 0;
	for(WItem w : before) {
	    if(isclay(BotContext.itemname(w)) && (w.parent == ctx.maininv()))
		b += Math.max(1, BotContext.units(w));
	}
	return(Math.max(0, carried(ctx) - b));
    }

    static int carried(BotContext ctx) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(isclay(BotContext.itemname(w))) n += Math.max(1, BotContext.units(w));
	return(n);
    }

    /* Is tile tc shallow water (where ball clay is dug)? */
    static boolean shallow(BotContext ctx, Coord tc) {
	String t = ctx.tilename(tc);
	if(t == null)
	    return(false);
	for(String s : GameFacts.list("tile.ballclay"))
	    if(t.equals(s) || t.startsWith(s + "-")) return(true);
	return(false);
    }

    /* The nearest shallow water tile of the area not dug lately and not tried this run. */
    static Coord picktile(BotContext ctx, Areas.Area da, Area tiles, Set<Coord> done) {
	Set<Coord> dug = dug(da, tiles);
	Coord2d me = ctx.mypos();
	Coord best = null;
	double bd = Double.MAX_VALUE;
	for(int y = tiles.ul.y; y < tiles.br.y; y++) {
	    for(int x = tiles.ul.x; x < tiles.br.x; x++) {
		Coord tc = Coord.of(x, y);
		if(!tiles.contains(tc) || done.contains(tc.sub(tiles.ul)) || dug.contains(tc) || !shallow(ctx, tc))
		    continue;
		double d = (me == null) ? 0 : me.dist(BotContext.tilecenter(tc));
		if(d < bd) {bd = d; best = tc;}
	    }
	}
	return(best);
    }

    static long regrow() {
	double h = 24;
	try {
	    h = Double.parseDouble(GameFacts.s("num.clay.regrow").trim());
	} catch(RuntimeException e) {
	}
	return((long)(h * 3600000L));
    }

    /* Tiles of area da dug within the regrow time. Kept by area and tile within it. */
    static Set<Coord> dug(Areas.Area da, Area tiles) {
	Set<Coord> ret = new HashSet<>();
	long now = System.currentTimeMillis(), keep = regrow();
	for(String ln : Store.read(DUG)) {
	    String[] p = ln.split("\t", -1);
	    if((p.length < 4) || !p[0].equals(Integer.toString(da.id)))
		continue;
	    try {
		if(now - Long.parseLong(p[3]) < keep)
		    ret.add(tiles.ul.add(Integer.parseInt(p[1]), Integer.parseInt(p[2])));
	    } catch(NumberFormatException e) {
	    }
	}
	return(ret);
    }

    static synchronized void markdug(Areas.Area da, Area tiles, Coord t) {
	Coord o = t.sub(tiles.ul);
	String key = da.id + "\t" + o.x + "\t" + o.y + "\t";
	long now = System.currentTimeMillis(), keep = regrow();
	List<String> lines = new ArrayList<>();
	for(String ln : Store.read(DUG)) {
	    if(ln.startsWith(key))
		continue;
	    String[] p = ln.split("\t", -1);
	    try {
		if((p.length >= 4) && (now - Long.parseLong(p[3]) >= keep))
		    continue;
	    } catch(NumberFormatException e) {
		continue;
	    }
	    lines.add(ln);
	}
	lines.add(key + now);
	Store.write(DUG, lines);
    }

    /*
     * Goes to area a, which may be in another route network: walking when the routes link up, else onto
     * its network first by the client's chain (roads, thingwall trips). The job's own network limits are
     * put back afterwards so the way back works too.
     */
    static Area goto_(BotContext ctx, Areas.Area a) {
	Area t = a.tiles(ctx.lc);
	Coord2d me = ctx.mypos();
	/* Standing in the area already: no walk back to its edge between tiles. */
	if((t != null) && (me != null) && t.contains(me.floor(MCache.tilesz)))
	    return(t);
	/*
	 * Just outside it (a step aside to drink, digging on past its edge): the next tile is walked to
	 * straight, not by the route graph from the area's waypoint (owner run 2026-12-18: the walk back to
	 * the waypoint after a drink met an animal and ended the job).
	 */
	if((t != null) && (me != null) && (edgedist(t, me) <= NEAREDGE * MCache.tilesz.x))
	    return(t);
	if((t != null) && (me != null) && (me.dist(BotContext.tilecenter(t.ul.add(t.sz().div(2)))) <= 20 * MCache.tilesz.x))
	    return(ctx.arrive(a));
	Set<String> keep = new LinkedHashSet<>(ctx.nets);
	try {
	    String to = Networks.of(a, ctx.graph, ctx.lc);
	    String here = Networks.here(ctx, 30 * MCache.tilesz.x);
	    ctx.nets.clear();
	    if((to != null) && (here != null) && !to.equals(here)) {
		List<Networks.Hop> chain = Networks.chain(here, to, ctx.graph, ctx.areas, ctx.lc);
		boolean trip = false;
		if(chain != null) {
		    for(Networks.Hop h : chain)
			trip |= h.thingwall;
		}
		if((chain == null) || trip) {
		    ctx.log("Clay: travelling from %s to %s for %s", here, to, a.name);
		    Networks.go(ctx, to, "");
		    ctx.nets.clear();
		}
	    }
	    return(ctx.arrive(a));
	} finally {
	    ctx.nets.clear();
	    ctx.nets.addAll(keep);
	}
    }

    /*
     * Stores every carried clay in the nearest Storage area whose Put list takes it (going there first,
     * across networks if need be), with the deposit job.
     */
    static void store(BotContext ctx) throws Exception {
	store(ctx, false);
    }

    /* The trip home to the hearth fire; when it doesn't move the character the job ends with an alert (no long walk). */
    static void hearth(BotContext ctx, String why) {
	ctx.log("Clay: %s; travelling home to the hearth fire", why);
	if(!Travel.home(ctx)) {
	    String m = "the trip home to the hearth fire didn't move the character (" + why + ")";
	    Notify.alert("clayhome", "Clay: %s; the job ended where it was", m);
	    throw(new IllegalStateException(m));
	}
    }

    /* Is there no milk left on the character (inventory, belt, hands)? */
    static boolean milkout(BotContext ctx) {
	for(GItem it : Needs.drinks(ctx))
	    if(Needs.ismilk(Needs.liquid(it))) return(false);
	return(true);
    }

    /*
     * Out of milk: the shared refill walks to a Drinking hub in the clay's network, or with none there travels
     * home to the hearth fire, stores the clay (the athome step in run), tops up at the hubs and comes back.
     */
    static void milkrun(BotContext ctx, Areas.Area da) throws Exception {
	ctx.log("Clay: out of milk; ending this trip");
	ctx.note("Topping up milk");
	Needs.refill(ctx);
	if(milkout(ctx))
	    throw(new IllegalStateException("out of milk, and the Drinking hubs gave none"));
	ctx.log("Clay: milk topped up; back to the clay");
    }

    /* home: the character is home already (no hearth fire trip for the storage). */
    static void store(BotContext ctx, boolean home) throws Exception {
	clearhand(ctx);
	Set<String> names = new TreeSet<>();
	WItem one = null;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(isclay(nm)) {
		names.add(nm);
		one = w;
	    }
	}
	if(names.isEmpty())
	    return;
	String nm = names.iterator().next();
	List<Areas.Area> as = ctx.areas.putareas(ctx.lc, nm, BotContext.q(one));
	if(as.isEmpty())
	    throw(new IllegalStateException("No Storage area takes " + Inv.shortname(nm) + ": add Ball Clay to a Storage area's Put list (allow stockpiles with the badge)"));
	Areas.Area dest = nearest(ctx, as, one);
	ctx.note("Taking the clay to %s", dest.name);
	/* Storage in another network than the clay: the trip home to the hearth fire first, the way on from there (owner). */
	String to = Networks.of(dest, ctx.graph, ctx.lc), here = Networks.here(ctx, 30 * MCache.tilesz.x);
	/* Out in the clay area far from its waypoints: still the clay's network (owner: it walked instead of the hearth fire). */
	if(here == null)
	    here = claynet;
	if(!home && (to != null) && (here != null) && !to.equals(here))
	    hearth(ctx, "storage " + dest.name + " is in " + to + ", the clay in " + here);
	goto_(ctx, dest);
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
	int left = carried(ctx);
	if(left > 0)
	    throw(new IllegalStateException(left + " clay couldn't be stored: the Storage areas that take Ball Clay are full"));
    }

    /*
     * How much more ball clay the Storage areas that take it hold (PileRoom: free space in their piles, new
     * piles up to Most stockpiles and the free ground, their Limit). MAX_VALUE when no area caps it. Walks
     * to them to read the piles.
     */
    static int storeroom(BotContext ctx) {
	List<String> names = GameFacts.list("item.ballclay");
	int load = Math.max(1, ctx.freeslots(ctx.maininv()) - KEEPFREE) * 3;
	int r = PileRoom.room(ctx, "Ball clay", names, GameFacts.s("obj.claypile"), load);
	/* Not seen is not full. */
	if((r <= 0) && (PileRoom.unreached != null))
	    throw(new IllegalStateException("can't reach " + PileRoom.unreached + " to see how much room is left"));
	if(r <= 0)
	    ctx.log("Clay: the Ball Clay storage is full (make room, or raise the area's Limit or Most stockpiles)");
	else if(r < Integer.MAX_VALUE) {
	    ctx.log("Clay: the storage takes %d more", r);
	}
	return(r);
    }

    /* Distance from c to the nearest point of the tile rectangle t (0 inside). */
    static double edgedist(Area t, Coord2d c) {
	double x0 = t.ul.x * MCache.tilesz.x, y0 = t.ul.y * MCache.tilesz.y;
	double x1 = t.br.x * MCache.tilesz.x, y1 = t.br.y * MCache.tilesz.y;
	double dx = Math.max(0, Math.max(x0 - c.x, c.x - x1)), dy = Math.max(0, Math.max(y0 - c.y, c.y - y1));
	return(Math.sqrt(dx * dx + dy * dy));
    }

    /* Of the areas that take it, the highest priority ones (putareas puts them first), nearest among those. */
    static Areas.Area nearest(BotContext ctx, List<Areas.Area> as, WItem one) {
	Set<Integer> ids = new LinkedHashSet<>();
	String nm = BotContext.itemname(one);
	for(Areas.Area a : as)
	    if(a.putpri(nm) == as.get(0).putpri(nm)) ids.add(a.id);
	Areas.Area n = Storing.nearest(ctx, ids);
	return((n != null) ? n : as.get(0));
    }

    /* The named Ball Clay area, else every one (nearest first). */
    static List<Areas.Area> digareas(BotContext ctx, String name) {
	List<Areas.Area> ret = new ArrayList<>();
	if(!name.isEmpty()) {
	    Areas.Area a = ctx.areas.byname(name);
	    if(a == null)
		throw(new IllegalArgumentException("No area called \"" + name + "\""));
	    ret.add(a);
	    return(ret);
	}
	Set<Integer> ids = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(ROLE, null))
		ids.add(a.id);
	}
	if(ids.isEmpty())
	    throw(new IllegalStateException("No area has the Ball Clay role (Bots > Areas)"));
	while(!ids.isEmpty()) {
	    Areas.Area n = Storing.nearest(ctx, ids);
	    if(n == null)
		break;
	    ret.add(n);
	    ids.remove(n.id);
	}
	return(ret);
    }
}
