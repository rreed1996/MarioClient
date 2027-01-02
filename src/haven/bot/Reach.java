package haven.bot;

import haven.*;
import java.util.*;

/*
 * Reaching fixed objects (not crops, ground items or animals): stand on a free spot near the
 * target with a clear path to it, right-click and let the game walk the rest, sliding along
 * packed neighbours.
 * The path strip is half the target's smallest side wide.
 */
public class Reach {
    /* Spots are up to this far from the target's edge, at three distances in 16 directions. */
    public static final double EDGE = MCache.tilesz.x;
    /* Two spots this close count as the same one. */
    public static final double SPOTSAME = MCache.tilesz.x / 2;
    /* How close the walk to a spot has to come. */
    public static final double SPOTTOL = MCache.tilesz.x * 0.4;
    /* Time for one target, every spot included. */
    public static final long TIMEOUT = 60000;
    /* The character must stand this close to the target's edge when its window opens. */
    public static final double OPENREACH = 1.5 * MCache.tilesz.x;

    /* The point dist beyond the edge of a footprint with half sizes h, in direction ang from its middle. */
    public static Coord2d offedge(Gob g, double[] h, double ang, double dist) {
	double cx = Math.cos(ang), cy = Math.sin(ang);
	double tx = (cx == 0) ? Double.MAX_VALUE : h[0] / Math.abs(cx);
	double ty = (cy == 0) ? Double.MAX_VALUE : h[1] / Math.abs(cy);
	double t = Math.min(tx, ty);
	double lx = cx * (t + dist), ly = cy * (t + dist);
	double c = Math.cos(g.a), s = Math.sin(g.a);
	return(g.rc.add(lx * c - ly * s, lx * s + ly * c));
    }

    /*
     * A free spot within EDGE of the footprint's edge (half sizes h) that the character fits on,
     * inside the area if given, not near one tried yet; the nearest to the character first.
     */
    public static Coord2d spot(BotContext ctx, Gob g, double[] h, List<Coord2d> tried, Area inside) {
	Coord2d me = ctx.mypos();
	Coord2d best = null;
	double bd = Double.MAX_VALUE;
	for(double r : new double[] {EDGE * 0.4, EDGE * 0.7, EDGE}) {
	    for(int i = 0; i < 16; i++) {
		Coord2d s = offedge(g, h, i * Math.PI / 8, r);
		if(near(s, tried) || ((inside != null) && !inside.contains(s.floor(MCache.tilesz))) || !ctx.spotclear(s))
		    continue;
		double d = (me == null) ? 0 : me.dist(s);
		if(d < bd) {
		    best = s;
		    bd = d;
		}
	    }
	}
	return(best);
    }

    /*
     * Stands where the box test (ClearPath) finds nothing between the character and point t, within
     * reach of it, before an action the game walks the rest of. For an object about to be placed,
     * poly is its footprint there and the test ends at its edge nearest the character.
     */
    public static boolean clearto(BotContext ctx, Coord2d t, double reach) {
	return(clearto(ctx, t, null, reach));
    }

    public static boolean clearto(BotContext ctx, Coord2d t, Coord2d[] poly, double reach) {
	try(Timing.Span sp = Timing.begin("walking up to objects")) {
	    Coord2d me = ctx.mypos();
	    if((me != null) && (me.dist(t) <= reach) && ctx.clearpath(me, ClearPath.edge(me, t, poly)))
		return(true);
	    List<Coord2d> tried = new ArrayList<>();
	    for(int n = 0; n < 4; n++) {
		Coord2d s = linespot(ctx, t, poly, reach, tried);
		if(s == null)
		    return(false);
		tried.add(s);
		if(ctx.walk(s, SPOTTOL)) {
		    Coord2d now = ctx.mypos();
		    if((now != null) && ctx.clearpath(now, ClearPath.edge(now, t, poly)))
			return(true);
		}
	    }
	    return(false);
	}
    }

    /* A free spot one or two tiles out from t (beyond poly) with a clear strip to it, not near one tried; the nearest first. */
    private static Coord2d linespot(BotContext ctx, Coord2d t, Coord2d[] poly, double reach, List<Coord2d> tried) {
	Coord2d me = ctx.mypos();
	double out = 0;
	if(poly != null) {
	    for(Coord2d p : poly)
		out = Math.max(out, p.dist(t));
	}
	Coord2d best = null;
	double bd = Double.MAX_VALUE;
	for(double r = out + MCache.tilesz.x; r <= out + Math.min(reach, 2 * MCache.tilesz.x) + 0.01; r += MCache.tilesz.x / 2) {
	    for(int i = 0; i < 16; i++) {
		double a = i * Math.PI / 8;
		Coord2d s = t.add(Math.cos(a) * r, Math.sin(a) * r);
		if(near(s, tried) || !ctx.spotclear(s) || !ctx.clearpath(s, ClearPath.edge(s, t, poly)))
		    continue;
		double d = (me == null) ? 0 : me.dist(s);
		if(d < bd) {
		    best = s;
		    bd = d;
		}
	    }
	}
	return(best);
    }

    private static boolean near(Coord2d s, List<Coord2d> tried) {
	for(Coord2d t : tried) {
	    if(t.dist(s) < SPOTSAME)
		return(true);
	}
	return(false);
    }

    /* The footprint's box in its own frame {x1, y1, x2, y2}, or null when unknown. */
    private static double[] box(Gob g) {
	List<Coord2d[]> sh;
	try {
	    Resource res = Pathfinder.gobres(g);
	    if(res == null)
		return(null);
	    sh = Sites.shapes(g, res);
	    if(sh.isEmpty()) {
		Coord2d[] fb = GobBox.fallback(res.name);
		if(fb == null)
		    return(null);
		sh = Collections.singletonList(fb);
	    }
	} catch(Loading l) {
	    return(null);
	}
	double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
	for(Coord2d[] p : sh) {
	    for(Coord2d c : p) {
		b[0] = Math.min(b[0], c.x); b[1] = Math.min(b[1], c.y);
		b[2] = Math.max(b[2], c.x); b[3] = Math.max(b[3], c.y);
	    }
	}
	return((b[2] > b[0]) && (b[3] > b[1]) ? b : null);
    }

    /* Half the footprint's length and width along its facing; half a tile when unknown. */
    public static double[] half(Gob g) {
	double[] b = box(g);
	if(b == null)
	    return(new double[] {MCache.tilesz.x / 2, MCache.tilesz.x / 2});
	return(new double[] {Math.max(Math.abs(b[0]), Math.abs(b[2])), Math.max(Math.abs(b[1]), Math.abs(b[3]))});
    }

    /*
     * Width of the clear-path strip to g: half its smallest side, rounded up to a whole unit,
     * at least 1, at most the character's strip (ClearPath.WIDTH, also when the size is unknown).
     */
    public static double width(Gob g) {
	double[] b = box(g);
	if(b == null)
	    return(ClearPath.WIDTH);
	double small = Math.min(b[2] - b[0], b[3] - b[1]);
	return(Math.min(ClearPath.WIDTH, Math.max(1, Math.ceil(small / 2))));
    }

    /* Distance from the character to where the straight way first meets g's footprint. */
    /*
     * Is the window just opened g's: the character within OPENREACH of its edge. For a
     * building sign also from further off, when no other sign is nearer the character.
     */
    static boolean own(BotContext ctx, Gob g) {
	if(edgedist(ctx, g) <= OPENREACH)
	    return(true);
	String sign = GameFacts.s("obj.consobj");
	Gob pl = ctx.player();
	if((pl == null) || !sign.equals(BotContext.resname(g)))
	    return(false);
	double d = pl.rc.dist(g.rc);
	return(ctx.gobs(o -> (o.id != g.id) && sign.equals(BotContext.resname(o)) && (pl.rc.dist(o.rc) < d)).isEmpty());
    }

    public static double edgedist(BotContext ctx, Gob g) {
	Gob pl = ctx.player();
	if(pl == null)
	    return(Double.MAX_VALUE);
	return(pl.rc.dist(ClearPath.end(pl, g)));
    }

    /*
     * The way to g is clear: the narrow strip w right up to its edge (neighbours packed beside it
     * don't count), and a strip as wide as the character up to WIDTH short of that edge, so nothing
     * the body would hit on the way (a tree trunk) is missed.
     */
    public static boolean clear(BotContext ctx, Gob g, double w) {
	return(clear(ctx, g, w, true));
    }

    /*
     * body: also the strip as wide as the character. It starts a step ahead of the character, so what
     * the character stands right beside (a fence, the next container) doesn't count.
     */
    public static boolean clear(BotContext ctx, Gob g, double w, boolean body) {
	if(!ctx.clearpath(g, w))
	    return(false);
	if(!body)
	    return(true);
	Gob pl = ctx.player();
	if(pl == null)
	    return(false);
	Coord2d e = ClearPath.end(pl, g);
	double d = pl.rc.dist(e), from = GobBox.PLAYERHALF + 1.0;
	if(d - ClearPath.WIDTH <= from)
	    return(true);
	Coord2d dir = e.sub(pl.rc).norm();
	Coord2d a = pl.rc.add(dir.mul(from)), pre = pl.rc.add(dir.mul(d - ClearPath.WIDTH));
	try {
	    return(ClearPath.blockers(ctx.ui.sess.glob.oc, a, pre, new HashSet<>(Arrays.asList(pl.id, g.id))).isEmpty());
	} catch(Loading l) {
	    return(false);
	}
    }

    /*
     * Gets the character standing still with a clear path (strip w) to g. Spots near one in
     * tried are passed over, the spot it stands on included. The spot used goes into tried.
     * False when every free spot is tried, g is gone, or the time is up.
     */
    public static boolean near(BotContext ctx, Gob g, double w, long end, List<Coord2d> tried) {
	try(Timing.Span t = Timing.begin("walking up to objects")) {
	    Set<Long> self = Collections.singleton(g.id);
	    double[] h = half(g);
	    /* After two spots, the narrow strip alone: the wide one must never leave a reachable object unreached. */
	    int spots = 0;
	    while(System.currentTimeMillis() < end) {
		ctx.check();
		if(ctx.gobs(x -> x.id == g.id).isEmpty())
		    return(false);
		boolean body = (spots < 2);
		Coord2d me = ctx.mypos();
		if((me != null) && !ctx.moving() && !near(me, tried) && clear(ctx, g, w, body)) {
		    tried.add(me);
		    return(true);
		}
		Coord2d s = spot(ctx, g, h, tried, null);
		if(s == null)
		    return(false);
		tried.add(s);
		spots++;
		long left = Math.min(15000, Math.max(1000, end - System.currentTimeMillis()));
		ctx.walker.walk(s, SPOTTOL, self, left, () -> clear(ctx, g, w, body));
		if(clear(ctx, g, w, body)) {
		    if(ctx.moving())
			ctx.stopaction();
		    ctx.waitfor(() -> !ctx.moving(), 3000);
		    Coord2d at = ctx.mypos();
		    if(at != null)
			tried.add(at);
		    return(true);
		}
		ctx.waitfor(() -> !ctx.moving(), 3000);
	    }
	    return(false);
	}
    }

    /* After a right-click: until a new window is open with the character standing, else until it has
     * stood still for 0.5 s, from 1 s after the click. */
    public static void settle(BotContext ctx, java.util.function.BooleanSupplier opened) {
	long at = System.currentTimeMillis(), still = -1, cap = at + 20000;
	while(System.currentTimeMillis() < cap) {
	    ctx.check();
	    /* The window is already open and the character stands: no need to wait longer. */
	    if(!ctx.moving() && opened.getAsBoolean())
		return;
	    long now = System.currentTimeMillis();
	    if(ctx.moving() || (now - at < 1000))
		still = -1;
	    else if(still < 0)
		still = now;
	    else if(now - still >= 500)
		return;
	    ctx.sleep(100);
	}
    }

    /* A pile window with its size known that wasn't open before, or null. */
    private static ISBox newbox(BotContext ctx, Set<ISBox> before) {
	for(ISBox x : pileboxes(ctx)) {
	    if(!before.contains(x) && (x.capacity > 0))
		return(x);
	}
	return(null);
    }

    /* A container window that wasn't open before, or null. */
    private static Inventory newinv(BotContext ctx, Set<Inventory> before) {
	for(Inventory x : ctx.otherinvs()) {
	    if(!before.contains(x))
		return(x);
	}
	return(null);
    }

    /* A window titled cap that wasn't open before, or null. */
    private static Window newwnd(BotContext ctx, java.util.function.Predicate<Window> which, Set<Window> before) {
	for(Window x : windows(ctx, which)) {
	    if(!before.contains(x))
		return(x);
	}
	return(null);
    }

    /* Pile windows open now. */
    private static Set<ISBox> pileboxes(BotContext ctx) {
	Set<ISBox> ret = Collections.newSetFromMap(new IdentityHashMap<>());
	synchronized(ctx.ui) {
	    for(ISBox b : ctx.gui.children(ISBox.class)) {
		if(b.visible())
		    ret.add(b);
	    }
	}
	return(ret);
    }

    private static String title(ISBox b) {
	Window w = b.getparent(Window.class);
	return(((w == null) || (w.cap == null)) ? "" : w.cap);
    }

    private static String itemres(ISBox b) {
	try {
	    return(b.itemres().get().name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /*
     * The pile window that opened for p, or null: new since the click, the stockpile window
     * title, an item that goes in this pile kind, and the character within OPENREACH. The
     * title and the item's pile kind are learned the first time they are seen.
     */
    private static ISBox check(BotContext ctx, Gob p, Set<ISBox> before, String what) {
	ISBox[] got = {null};
	ctx.waitfor(() -> {
		for(ISBox b : pileboxes(ctx)) {
		    if(!before.contains(b) && (b.capacity > 0)) {
			got[0] = b;
			return(true);
		    }
		}
		return(false);
	    }, 1500);
	ISBox b = got[0];
	if(b == null)
	    return(null);
	ctx.waitfor(() -> itemres(b) != null, 2500);
	String why = null, item = itemres(b), pres = GobView.resname(p), tl = title(b), known = GameFacts.s("win.stockpile");
	if(edgedist(ctx, p) > OPENREACH)
	    why = String.format("opened %.0f units from the pile", edgedist(ctx, p));
	else if(!known.isEmpty() && !known.equals(tl))
	    why = "its title is \"" + tl + "\", not \"" + known + "\"";
	else if(item == null)
	    why = "what it holds didn't load";
	else if((FullLooks.pileres(item) != null) && (pres != null) && !FullLooks.pileres(item).equals(pres))
	    why = "it holds " + item + ", which goes in " + FullLooks.pileres(item) + ", not " + pres;
	if(why != null) {
	    ctx.log("%s: a window opened at the pile at %s but isn't its own (%s)", what, p.rc, why);
	    ctx.closewait(b);
	    return(null);
	}
	if(known.isEmpty() && !tl.isEmpty()) {
	    GameFacts.set("win.stockpile", tl);
	    ctx.log("%s: learned the stockpile window title \"%s\"", what, tl);
	}
	if(pres != null) {
	    FullLooks.learnpile(item, pres);
	    FullLooks.learncap(pres, b.capacity);
	}
	return(b);
    }

    /*
     * Opens pile p: near(), right-click, wait until the character stands still, check the
     * window. No window, or the wrong one: the next spot. Null once every spot is tried or
     * TIMEOUT has passed; the caller logs it as not reached.
     */
    public static ISBox openpile(BotContext ctx, Gob p, String what) {
	ctx.setside(null);
	long end = System.currentTimeMillis() + TIMEOUT;
	double w = width(p);
	List<Coord2d> tried = new ArrayList<>();
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    if(ctx.holding())
		ctx.putback();
	    if(!near(ctx, p, w, end, tried))
		return(null);
	    Set<ISBox> before = pileboxes(ctx);
	    ctx.rclick(p);
	    settle(ctx, () -> newbox(ctx, before) != null);
	    ISBox b = check(ctx, p, before, what);
	    if(b != null)
		return(b);
	    ctx.note("%s: the pile at %s didn't open from here; trying another spot", what, p.rc);
	}
	return(null);
    }


    /* Approach when nothing is opened by it (Shift+Ctrl fill, pouring, filling at a well): near() with g's strip. */
    public static boolean nearobj(BotContext ctx, Gob g) {
	return(near(ctx, g, width(g), System.currentTimeMillis() + TIMEOUT, new ArrayList<>()));
    }

    public static boolean ispile(Gob g) {
	return(BotContext.named(Stockpiles.PILES).test(g));
    }

    /* A fixed object this approach is for: not a ground item, creature, carried thing or crop in a field. */
    public static boolean fixed(Gob g) {
	String nm = GobView.resname(g);
	if((nm == null) || Pathfinder.grounditem(nm) || Pathfinder.creature(nm) || nm.startsWith(GameFacts.s("dir.plants")))
	    return(false);
	return(g.getattr(Following.class) == null);
    }

    /* Game fact key for the window title learned for g's kind: win.of.chest. */
    private static String titlekey(String res) {
	String sh = res.substring(res.lastIndexOf('/') + 1).toLowerCase().replaceAll("[^a-z0-9_-]", "");
	return("win.of." + sh);
    }

    private static String cap(Widget w) {
	Window wnd = (w instanceof Window) ? (Window)w : w.getparent(Window.class);
	return(((wnd == null) || (wnd.cap == null)) ? "" : wnd.cap);
    }

    /*
     * The container window that opened for g, or null: new since the click, the title and grid
     * learned for g's kind (learned the first time), and the character within OPENREACH.
     */
    private static Inventory checkinv(BotContext ctx, Gob g, Set<Inventory> before, long wait) {
	Inventory[] got = {null};
	ctx.waitfor(() -> {
		for(Inventory inv : ctx.otherinvs()) {
		    if(!before.contains(inv)) {
			got[0] = inv;
			return(true);
		    }
		}
		return(false);
	    }, wait);
	Inventory inv = got[0];
	if(inv == null)
	    return(null);
	String res = GobView.resname(g), tl = cap(inv), wh = inv.isz.x + "x" + inv.isz.y;
	String key = (res == null) ? null : titlekey(res);
	String known = (key == null) ? "" : GameFacts.s(key, ""), kgrid = (res == null) ? null : FullLooks.grid(res);
	String why = null;
	if(edgedist(ctx, g) > OPENREACH)
	    why = String.format("opened %.0f units from it", edgedist(ctx, g));
	else if(!known.isEmpty() && !known.equals(tl))
	    why = "its title is \"" + tl + "\", not \"" + known + "\"";
	else if((kgrid != null) && !kgrid.equals(wh))
	    why = "its grid is " + wh + ", not " + kgrid;
	if(why != null) {
	    ctx.log("A window opened at the %s at %s but isn't its own (%s)", Inv.shortname(res), g.rc, why);
	    ctx.closewait(inv);
	    return(null);
	}
	if((key != null) && known.isEmpty() && !tl.isEmpty()) {
	    GameFacts.set(key, tl);
	    ctx.log("Learned the %s window title \"%s\"", Inv.shortname(res), tl);
	}
	FullLooks.learngrid(res, wh);
	return(inv);
    }

    /*
     * Opens container g: near(), right-click, wait until the character stands still, check the
     * window. No window, or the wrong one: the next spot. Null once every spot is tried or
     * TIMEOUT has passed.
     */
    public static Inventory opencontainer(BotContext ctx, Gob g, int timeout) {
	ctx.setside(null);
	long end = System.currentTimeMillis() + TIMEOUT;
	double w = width(g);
	List<Coord2d> tried = new ArrayList<>();
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    if(!near(ctx, g, w, end, tried))
		return(null);
	    Set<Inventory> before = new HashSet<>(ctx.otherinvs());
	    ctx.rclick(g);
	    settle(ctx, () -> newinv(ctx, before) != null);
	    Inventory inv = checkinv(ctx, g, before, Math.min(timeout, 1500));
	    if(inv != null)
		return(inv);
	    ctx.note("The %s at %s didn't open from here; trying another spot", Inv.shortname(GobView.resname(g)), g.rc);
	}
	return(null);
    }

    /*
     * A right-click on g from wherever the character stands, the game walking there itself, and its
     * new window picked by which. For objects too big to approach by spots (a building sign covers its
     * whole site). Null if none opened within timeout.
     */
    public static Window clickopen(BotContext ctx, Gob g, java.util.function.Predicate<Window> which, long timeout) {
	Set<Window> before = windows(ctx, which);
	ctx.rclick(g);
	Window[] got = {null};
	ctx.waitfor(() -> (got[0] = newwnd(ctx, which, before)) != null, timeout);
	return(got[0]);
    }

    private static Set<Window> windows(BotContext ctx, java.util.function.Predicate<Window> which) {
	Set<Window> ret = Collections.newSetFromMap(new IdentityHashMap<>());
	synchronized(ctx.ui) {
	    for(Window w : ctx.gui.children(Window.class)) {
		if(which.test(w) && w.visible())
		    ret.add(w);
	    }
	}
	return(ret);
    }

    /*
     * Opens g's window titled cap (barrel, cistern, trough, coop): near(), right-click, wait until
     * the character stands still; the window must be new and the character within OPENREACH.
     * Otherwise the next spot. Null once every spot is tried or TIMEOUT has passed.
     */
    public static Window openwnd(BotContext ctx, Gob g, String cap) {
	return(openwnd(ctx, g, w -> cap.equals(w.cap), cap));
    }

    /* The same for a window picked by which (a building sign's, titled with the building); what names it in the log. */
    /* The last openwnd found a flower menu where the window should be (set until the next call). */
    public static boolean menuinstead = false;

    public static Window openwnd(BotContext ctx, Gob g, java.util.function.Predicate<Window> which, String cap) {
	ctx.setside(null);
	menuinstead = false;
	long end = System.currentTimeMillis() + TIMEOUT;
	double w = width(g);
	List<Coord2d> tried = new ArrayList<>();
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    if(!near(ctx, g, w, end, tried))
		return(null);
	    /* The menu of the last item worked on (Butcher) can still be showing for a moment: it isn't g's. */
	    if(!ctx.waitfor(() -> ctx.flowermenu() == null, 1500))
		ctx.closemenu();
	    Set<Window> before = windows(ctx, which);
	    ctx.rclick(g);
	    settle(ctx, () -> (newwnd(ctx, which, before) != null) || (ctx.flowermenu() != null));
	    /* A menu instead of the window (an unclaimed barter stand): closed, and no window to wait for. */
	    FlowerMenu fm = ctx.flowermenu();
	    if((fm != null) && (newwnd(ctx, which, before) == null)) {
		synchronized(ctx.ui) {fm.wdgmsg("cl", -1);}
		ctx.sleep(300);
		menuinstead = true;
		ctx.log("A menu came up instead of the \"%s\" window (object at %s); closed it", cap, g.rc);
		return(null);
	    }
	    Window[] got = {null};
	    ctx.waitfor(() -> {
		    for(Window x : windows(ctx, which)) {
			if(!before.contains(x)) {
			    got[0] = x;
			    return(true);
			}
		    }
		    return(false);
		}, 1500);
	    Window wnd = got[0];
	    if((wnd != null) && !own(ctx, g)) {
		ctx.log("A \"%s\" window opened %.0f units from the object at %s; not its own", cap, edgedist(ctx, g), g.rc);
		ctx.closewait(wnd);
		wnd = null;
	    }
	    if(wnd != null)
		return(wnd);
	    ctx.note("The \"%s\" window didn't open from here (object at %s); trying another spot", cap, g.rc);
	}
	return(null);
    }
}
