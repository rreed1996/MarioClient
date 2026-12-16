package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.sched.Json;
import java.util.*;

/*
 * market market=NETWORK reach=5 via=A;B
 * Reads the barter stands of a market: there already (a waypoint of its network within 10 tiles), or travels there
 * along the chain of networks. Then every waypoint of the market's network: each stand is read from the waypoint
 * closest to it (within reach), once, and the character walks back to that waypoint after each (Market). A failure on the way pauses the schedule. The character stays at the market.
 */
public class MarketBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String net = rest(args, "market").trim();
	if(net.isEmpty() || !ctx.graph.networks().contains(net))
	    throw(new IllegalArgumentException("market= must name the market's route network (Waypoints window)"));
	double reach;
	try {
	    reach = Double.parseDouble(arg(args, "reach", "5").trim()) * MCache.tilesz.x;
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("reach= must be a number of tiles"));
	}
	/* Already there: no travelling. */
	if(!atmarket(ctx, net)) {
	    try {
		Networks.go(ctx, net, rest(args, "via"));
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		AutoRun.pause = "the way to " + net + " failed: " + e.getMessage();
		throw(e);
	    }
	}
	ctx.nets.clear();
	ctx.nets.add(net);

	Set<String> read = new HashSet<>(), unreach = new LinkedHashSet<>(), gone = new LinkedHashSet<>();
	int[] offers = {0};
	Networks.patrol(ctx, net, n -> {
		Coord2d wp = ctx.lc.resolve(n.loc);
		if(wp == null)
		    return;
		/* Only the stands whose closest waypoint this is; back to it after each one. */
		for(Gob g : stands(ctx, wp, reach)) {
		    if(closest(ctx, net, g.rc) != n.id)
			continue;
		    String loc = ctx.lc.loc(g.rc).encode();
		    String key = known(ctx, net, g);
		    if(key == null)
			key = Market.key(net, loc);
		    if(!read.add(key))
			continue;
		    offers[0] += readstand(ctx, net, key, loc, g, unreach);
		    ctx.walk(wp, MCache.tilesz.x);
		}
		vanished(ctx, net, gone);
	    });
	String sum = String.format("Market %s: %d stand(s) read, %d offer(s)%s%s", net, read.size() - unreach.size(), offers[0],
				   unreach.isEmpty() ? "" : (", " + unreach.size() + " not reachable"),
				   gone.isEmpty() ? "" : (", " + gone.size() + " gone (deleted)"));
	ctx.log("%s", sum);
	Notify.info("%s", sum);
    }

    /* A waypoint of the market's network within 10 tiles that the character can walk to. */
    static boolean atmarket(BotContext ctx, String net) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(false);
	for(NavGraph.Node n : ctx.graph.nodes(net)) {
	    Coord2d c;
	    try {
		c = ctx.lc.resolve(n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if((c != null) && (c.dist(me) <= 10 * MCache.tilesz.x) && !Double.isInfinite(ctx.pf.length(me, c, MCache.tilesz.x)))
		return(true);
	}
	return(false);
    }

    /* Barter stands within reach of the waypoint at wp, nearest first. */
    static List<Gob> stands(BotContext ctx, Coord2d wp, double reach) {
	String r = GameFacts.s("obj.barterstand");
	List<Gob> l = ctx.gobs(g -> r.equals(BotContext.resname(g)) && (g.rc.dist(wp) <= reach));
	l.sort(Comparator.comparingDouble(g -> g.rc.dist(wp)));
	return(l);
    }

    /* The id of the market network's waypoint closest to c, or -1. */
    static int closest(BotContext ctx, String net, Coord2d c) {
	int best = -1;
	double bd = Double.MAX_VALUE;
	for(NavGraph.Node n : ctx.graph.nodes(net)) {
	    Coord2d p;
	    try {
		p = ctx.lc.resolve(n.loc);
	    } catch(RuntimeException e) {
		continue;
	    }
	    if((p != null) && (p.dist(c) < bd)) {
		bd = p.dist(c);
		best = n.id;
	    }
	}
	return(best);
    }

    /* The stored stand standing at g (within a tile), or null. */
    static String known(BotContext ctx, String net, Gob g) {
	for(Map.Entry<String, Map<String, Object>> e : Market.all().entrySet()) {
	    if(!net.equals(e.getValue().get("market")))
		continue;
	    try {
		Coord2d c = ctx.lc.resolve(Locator.Loc.decode(Json.str(e.getValue().get("loc"))));
		if((c != null) && (c.dist(g.rc) < MCache.tilesz.x))
		    return(e.getKey());
	    } catch(RuntimeException ex) {
	    }
	}
	return(null);
    }

    /* Opens and reads one stand; returns its offers. One it can't get to keeps its last offers, marked unreachable. */
    static int readstand(BotContext ctx, String net, String key, String loc, Gob g, Set<String> unreach) {
	Map<String, Object> old = Market.all().get(key);
	Window w;
	try(Timing.Span t = Timing.begin("reading stands")) {
	    w = Reach.openwnd(ctx, g, GameFacts.s("win.barter"));
	}
	if((w == null) && Reach.menuinstead) {
	    /* Unclaimed: a menu instead of offers. Kept as such so it isn't listed, and isn't counted as unreachable. */
	    Market.put(key, Json.map("market", net, "loc", loc, "read", (double)System.currentTimeMillis(), "unclaimed", true, "unreachable", false, "slots", new ArrayList<>()));
	    ctx.log("Market: the stand at %s is unclaimed; passed over", loc);
	    return(0);
	}
	if(w == null) {
	    unreach.add(key);
	    Map<String, Object> rec = (old != null) ? new LinkedHashMap<>(old) : Json.map("market", net, "loc", loc, "slots", new ArrayList<>());
	    rec.put("unreachable", true);
	    Market.put(key, rec);
	    ctx.log("Market: the stand at %s couldn't be reached", loc);
	    return(0);
	}
	/* Everything the stand sends first: every item's name, quality and price. */
	final Window fw = w;
	boolean all;
	try(Timing.Span t = Timing.begin("reading stands")) {
	    all = ctx.waitfor(() -> {synchronized(ctx.ui) {return(Market.ready(fw));}}, 10000);
	}
	if(!all)
	    ctx.log("Market: the stand at %s didn't send everything within 10 s; read with what came", loc);
	List<Map<String, Object>> slots = null;
	for(int i = 0; (i < 20) && (slots == null); i++) {
	    try {
		synchronized(ctx.ui) {slots = Market.slots(w, ctx.ui.sess);}
	    } catch(Loading l) {
		ctx.sleep(250);
	    }
	}
	ctx.closewindow(w);
	if(slots == null) {
	    ctx.log("Market: the stand at %s didn't finish loading; skipped", loc);
	    return(0);
	}
	/* Sold out keeps when it was last in stock. */
	List<?> was = (old != null) && (old.get("slots") instanceof List) ? (List<?>)old.get("slots") : Collections.emptyList();
	long now = System.currentTimeMillis();
	int n = 0;
	for(int i = 0; i < slots.size(); i++) {
	    Map<String, Object> s = slots.get(i);
	    if(Market.num(s.get("left")) > 0) {
		s.put("instock", (double)now);
	    } else if(i < was.size()) {
		Object prev = Json.obj(was.get(i)).get("instock");
		if(prev != null)
		    s.put("instock", prev);
	    }
	    if((s.get("res") != null) || Boolean.TRUE.equals(s.get("soldout")))
		n++;
	}
	Market.put(key, Json.map("market", net, "loc", loc, "read", (double)now, "unreachable", false, "slots", slots));
	ctx.log("Market: read the stand at %s (%d offers)", loc, n);
	return(n);
    }

    /* Stands stored near the character whose spot now holds none: stands don't move, so they are gone. */
    static void vanished(BotContext ctx, String net, Set<String> gone) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return;
	String r = GameFacts.s("obj.barterstand");
	for(Map.Entry<String, Map<String, Object>> e : Market.all().entrySet()) {
	    if(!net.equals(e.getValue().get("market")))
		continue;
	    Coord2d c;
	    try {
		c = ctx.lc.resolve(Locator.Loc.decode(Json.str(e.getValue().get("loc"))));
	    } catch(RuntimeException ex) {
		continue;
	    }
	    if((c == null) || (c.dist(me) > 8 * MCache.tilesz.x) || !ctx.lc.loaded(c))
		continue;
	    if(ctx.gobs(g -> r.equals(BotContext.resname(g)) && (g.rc.dist(c) < MCache.tilesz.x)).isEmpty()) {
		Market.remove(e.getKey());
		gone.add(e.getKey());
		ctx.log("Market: no stand at %s any more; deleted with its offers", e.getValue().get("loc"));
	    }
	}
    }
}
