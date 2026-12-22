package haven.bot;

import haven.*;
import java.util.*;
import java.util.regex.*;

/*
 * Fast travel: a road (milestone, Travel), a thingwall (Charter Secret, Travel!) and the trip home.
 * After the hourglass the game shows the other side with a "Travel" window naming the weariness cost:
 * a left-click goes, a right-click stays. A trip that would take the weariness to its maximum is cancelled.
 * Costs seen are kept in travelcosts.txt (KEY<TAB>PERCENT) for checking a whole journey before setting out.
 */
public class Travel {
    public static final String COSTS = "travelcosts.txt";
    static final Pattern COST = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)%");

    /* Travel Weariness used, in percent of the maximum; -1 if not readable. */
    public static double weariness(BotContext ctx) {
	String key = GameFacts.s("buff.travelwear");
	synchronized(ctx.ui) {
	    for(Buff b : ctx.gui.children(Buff.class)) {
		try {
		    if(!b.res.get().name.contains(key))
			continue;
		    for(ItemInfo inf : b.info()) {
			if(inf instanceof Buff.AMeterInfo)
			    return(((Buff.AMeterInfo)inf).ameter() * 100);
		    }
		    for(String t : BotContext.fieldtexts(b)) {
			Matcher m = COST.matcher(t);
			if(m.find())
			    return(Double.parseDouble(m.group(1)));
		    }
		} catch(Loading l) {
		} catch(RuntimeException e) {
		}
	    }
	}
	/* No such buff: none used. */
	return(0);
    }

    public static synchronized double cost(String key) {
	for(String ln : Store.read(COSTS)) {
	    String[] f = ln.split("\t");
	    if((f.length == 2) && f[0].equals(key)) {
		try {
		    return(Double.parseDouble(f[1]));
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(-1);
    }

    static synchronized void savecost(String key, double c) {
	List<String> out = new ArrayList<>();
	for(String ln : Store.read(COSTS)) {
	    if(!ln.startsWith(key + "\t"))
		out.add(ln);
	}
	out.add(key + "\t" + c);
	Store.write(COSTS, out);
    }

    /*
     * After a trip was asked for: waits for the "Travel" window, reads the cost, and goes (left-click)
     * if it fits under the maximum, else cancels (right-click) and fails. key names the crossing for COSTS.
     */
    static void confirm(BotContext ctx, String key) {
	String cap = GameFacts.s("win.travel");
	Window[] w = {null};
	/* The trip's hourglass first: the other side and its cost come only once it is gone. */
	ctx.workstarted(3000);
	ctx.waitquiet(1000, 30000);
	if(!ctx.waitfor(() -> (w[0] = ctx.window(cap)) != null, 30000))
	    throw(new IllegalStateException("The \"" + cap + "\" window with the trip's cost didn't come up"));
	ctx.waitquiet(800, 15000);
	double c = -1;
	for(String t : ctx.texts(w[0])) {
	    Matcher m = COST.matcher(t);
	    if(m.find())
		c = Double.parseDouble(m.group(1));
	}
	double used = weariness(ctx);
	/* While the other side is shown the character isn't on the map: the click goes to the middle of the view. */
	Coord2d[] at = {null};
	if(!ctx.waitfor(() -> (at[0] = (ctx.mypos() != null) ? ctx.mypos() : ctx.gui.map.cc) != null, 10000))
	    throw(new IllegalStateException("No place on the map to click to confirm the trip"));
	Coord2d me = at[0];
	/* An animal on the Dangerous animals list near the other side's view: stay (owner, 2026-12-18). */
	String near = dangernear(ctx);
	if(near != null) {
	    stay(ctx, me, w[0]);
	    String msg = "Didn't travel (" + key + "): " + (near.startsWith("stranger") ? "a " : "a dangerous ") + near + " is on the other side, within " + GameFacts.i("num.travel.eye", 30) + " tiles of where it lands";
	    ctx.log("Travel: %s", msg);
	    String job = ctx.mgr().currentjob();
	    Notify.post("danger", "⚠️ **" + ((job == null) ? "Job" : job) + "**", "Cancelled: " + msg + ".");
	    throw(new Danger.Cancelled(msg));
	}
	if((c >= 0) && (used + c >= 100)) {
	    stay(ctx, me, w[0]);
	    /* The job then ends in bed, which clears it (owner, 2026-12-18). */
	    ctx.mgr().weary = true;
	    throw(new IllegalStateException(String.format("Not enough Travel Weariness left: %.1f%% used, the trip costs %.1f%%", used, c)));
	}
	if(c >= 0)
	    savecost(key, c);
	ctx.clickmap(me);
	ctx.log("Travel: %s, %.1f%% weariness (%.1f%% used before)", key, c, used);
	ctx.waitfor(() -> ctx.window(cap) == null, 5000);
	ctx.waitfor(() -> {Coord2d now = ctx.mypos(); return((now != null) && ctx.lc.loaded(now));}, 15000);
	ctx.sleep(1000);
    }

    /*
     * Turns the trip down (right-click) and waits until the character is back on the map: while the other
     * side shows there is none, and whatever runs next (going to bed) failed with "No player".
     */
    static void stay(BotContext ctx, Coord2d me, Window w) {
	ctx.rclickmap(me);
	if(!ctx.waitfor(() -> (ctx.window(GameFacts.s("win.travel")) != w) && onmap(ctx), 15000))
	    ctx.log("Travel: the character isn't back on the map 15 s after turning the trip down");
    }

    /* The character is on the map and the map around it is loaded. */
    static boolean onmap(BotContext ctx) {
	Coord2d me = ctx.mypos();
	return((me != null) && ctx.lc.loaded(me));
    }

    /*
     * While the other side is shown (the floating eye): a living animal on the Dangerous animals list, or a
     * player not on the kin list (owner), within num.travel.eye tiles of the view's middle; what it is, null if
     * none. The other side's objects get a moment to load first, and kin marks (they come late) KINWAIT.
     */
    static String dangernear(BotContext ctx) {
	double r = GameFacts.i("num.travel.eye", 30) * MCache.tilesz.x;
	Coord2d[] eye = {null};
	ctx.waitfor(() -> (eye[0] = ctx.gui.map.cc) != null, 2000);
	if(eye[0] == null)
	    return(null);
	ctx.waitquiet(500, 3000);
	return(Danger.around(ctx, eye[0], r));

    }

    /* The COSTS key of the road from the milestone at l. */
    static String roadkey(Locator.Loc l) {
	return("road " + l.encode());
    }

    /* What the roads on a route cost together, in percent, as far as known. */
    static double roadneed(List<NavGraph.Edge> route) {
	double need = 0;
	for(NavGraph.Edge e : route) {
	    if(e.portal && (e.gobloc != null) && e.gobres.startsWith(GameFacts.s("dir.milestone")))
		need += Math.max(0, cost(roadkey(e.gobloc)));
	}
	return(need);
    }

    /*
     * Before setting out on a route: the known costs of its roads must fit under the maximum, so the
     * character doesn't walk to a milestone it can't use (owner, 2026-12-22). A road not travelled yet has
     * no known cost; confirm checks that one at the milestone.
     */
    static void checkroads(BotContext ctx, List<NavGraph.Edge> route) {
	double need = roadneed(route);
	if(need <= 0)
	    return;
	double used = weariness(ctx);
	if(used + need >= 100) {
	    ctx.mgr().weary = true;
	    throw(new IllegalStateException(String.format("Not enough Travel Weariness left, so not setting out: %.1f%% used, the way there costs %.1f%%", used, need)));
	}
    }

    /* Travels a road from milestone m: right-click, Travel, then the cost check. */
    public static void road(BotContext ctx, Gob m) {
	try(Timing.Span t = Timing.begin("fast travel")) {
	    String cap = GameFacts.s("win.milestone");
	    ctx.rclick(m);
	    Window[] w = {null};
	    if(!ctx.waitfor(() -> (w[0] = ctx.window(cap)) != null, 15000))
		throw(new IllegalStateException("The milestone's window didn't open"));
	    Button b = ctx.button(w[0], GameFacts.s("btn.travel"));
	    if(b == null)
		throw(new IllegalStateException("The milestone's window has no " + GameFacts.s("btn.travel") + " button"));
	    synchronized(ctx.ui) {b.click();}
	    confirm(ctx, roadkey(ctx.lc.loc(m.rc)));
	}
    }

    /* Travels by the thingwall g to the village of secret: types it, Travel!, then the cost check. */
    public static void thingwall(BotContext ctx, Gob g, String secret) {
	try(Timing.Span t = Timing.begin("fast travel")) {
	    String cap = GameFacts.s("win.charter");
	    Window w = Reach.openwnd(ctx, g, cap);
	    if(w == null)
		throw(new IllegalStateException("The thingwall's window didn't open"));
	    TextEntry te = null;
	    synchronized(ctx.ui) {
		for(TextEntry x : w.children(TextEntry.class))
		    te = x;
	    }
	    Button b = ctx.button(w, GameFacts.s("btn.charter"));
	    if((te == null) || (b == null))
		throw(new IllegalStateException("The thingwall's window has no destination box or Travel! button"));
	    final TextEntry fte = te;
	    long before = ctx.gui.lastmsgat;
	    synchronized(ctx.ui) {
		fte.settext(secret);
		b.click();
	    }
	    ctx.sleep(1500);
	    String m = ctx.gui.lastmsgtext;
	    if((ctx.gui.lastmsgat != before) && (m != null) && m.contains(GameFacts.s("msg.inactive")))
		throw(new IllegalStateException("The Charter Secret \"" + secret + "\" didn't work: " + m));
	    confirm(ctx, "thingwall " + secret);
	}
    }

    /*
     * The trip home to the hearth fire. The cast only starts once the character stands still with no
     * hourglass (a click that just stopped digging or walking cuts a cast short, seen 2026-12-19), and
     * a cast that doesn't move the character is tried once more before giving up.
     */
    public static boolean home(BotContext ctx) {
	try(Timing.Span t = Timing.begin("fast travel")) {
	    String[] a = GameFacts.s("act.home").split(",");
	    for(int i = 0; i < 2; i++) {
		if(!ctx.waitstopped(15000))
		    ctx.log("Trip home: the character is still busy after 15 s; casting anyway");
		Coord2d before = ctx.mypos();
		ctx.act(a);
		boolean moved = ctx.waitfor(() -> {Coord2d now = ctx.mypos(); return((now != null) && (before != null) && (now.dist(before) > Recorder.JUMP));}, 30000);
		if(moved) {
		    ctx.waitfor(() -> onmap(ctx), 15000);
		    ctx.mgr().homeat = ctx.mypos();
		    return(true);
		}
		if(i == 0)
		    ctx.log("Trip home: the cast didn't move the character; trying once more");
	    }
	    return(false);
	}
    }

    /*
     * After a job that failed, before going to bed (owner, 2026-12-22): home to the hearth fire, wherever it
     * failed. Not when it stands where its last trip home put it (the job already ran home). Knocked out,
     * it wakes up first (the Out cold window goes).
     */
    public static void homeafterfail(BotContext ctx) throws Exception {
	long start = System.currentTimeMillis();
	/* No waitfor here: its check would report the knockout a second time. */
	while((ctx.window(GameFacts.s("win.outcold")) != null) && (System.currentTimeMillis() - start < 300000))
	    Thread.sleep(500);
	try(AutoCloseable h = Needs.hold()) {
	    if(!ctx.waitfor(() -> onmap(ctx), 15000))
		throw(new IllegalStateException("the character isn't on the map"));
	    Coord2d me = ctx.mypos(), at = ctx.mgr().homeat;
	    if((me != null) && (at != null) && (me.dist(at) <= 3 * MCache.tilesz.x))
		return;
	    ctx.log("The job failed: travelling home to the hearth fire, then to bed");
	    if(!home(ctx))
		ctx.log("The trip home didn't move the character; trying for a bed from here");
	}
    }
}
