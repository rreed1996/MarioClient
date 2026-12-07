package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

/*
 * Swill area handling: pour items into the trough, carry a full trough to a
 * cistern and put it back. Cisterns are full at 2000 l; when all are full
 * the lowest-quality one is emptied.
 */
public class Swill {
    public static final String TROUGH = GameFacts.s("obj.trough"), CISTERN = GameFacts.s("obj.cistern");
    /* A cistern is full at this many litres. */
    public static final double CISTERNFULL = GameFacts.d("num.cistern.litres");
    /* A full trough's sprite-data number. */
    public static final long TROUGHFULL = GameFacts.i("mark.trough.full");

    /*
     * Whether g (trough, compost bin) looks full: by FullLooks once the kind
     * is calibrated, else by the state number setfull.
     */
    public static boolean fullbylook(Gob g, long setfull) {
	String res = BotContext.resname(g);
	if((res != null) && FullLooks.calibrated(res))
	    return(FullLooks.looksfull(res, BotContext.marker(g)));
	return(BotContext.marker(g) == setfull);
    }

    public static boolean troughfull(Gob g) {
	return(fullbylook(g, TROUGHFULL));
    }

    /* Records one sighting: g had marker mk at this fill share (0-1). */
    public static void learnlevel(Gob g, long mk, double share) {
	String res = BotContext.resname(g);
	if((res == null) || (mk < 0) || (share < 0))
	    return;
	if(share >= 0.999)
	    FullLooks.learnfull(res, mk);
	else if(share <= 0.001)
	    FullLooks.learnempty(res, mk);
	else
	    FullLooks.learnpart(res, mk);
    }

    /* What a cistern holds, read from its window. */
    public static class Cistern {
	public final Gob g;
	public final double litres, q;
	public Cistern(Gob g, double litres, double q) {this.g = g; this.litres = litres; this.q = q;}
	public boolean room() {return(litres < CISTERNFULL - 0.5);}
	public String toString() {return(String.format("%.0f l%s", litres, (q >= 0) ? String.format(" q%.1f", q) : ""));}
    }

    private static final Pattern NUM = Pattern.compile("(\\d+(?:[.,]\\d+)?)");

    /* The first number in s, or -1. */
    public static double number(String s) {
	Matcher m = NUM.matcher(s);
	return(m.find() ? Double.parseDouble(m.group(1).replace(',', '.')) : -1);
    }

    /* Litres and quality from a cistern window's texts, -1 if not shown. */
    public static double[] readcistern(List<String> texts) {
	double l = -1, q = -1;
	for(String t : texts) {
	    String lt = t.toLowerCase();
	    if(lt.contains("quality"))
		q = number(t);
	    else if((l < 0) && lt.matches(".*\\d.*\\bl\\b.*"))
		l = number(t);
	}
	/* Empty cistern: no "l of" line at all. */
	if(l < 0)
	    l = 0;
	return(new double[] {l, q});
    }

    /* The nearest Swill area, or an error saying to make one. */
    public static Areas.Area area(BotContext ctx) {
	return(ctx.role("swill", null));
    }

    /*
     * Pours every carried item matching what into the swill area's trough,
     * emptying the trough into the cisterns as often as needed. Kinds the
     * trough won't take at all are left in the inventory and reported.
     * Returns how many matching items are left.
     */
    public static int pour(BotContext ctx, Predicate<WItem> what) {
    	try(Timing.Span t = Timing.begin("pouring swill")) {
    	    return(pour0(ctx, what));
    	}
    }

    private static int pour0(BotContext ctx, Predicate<WItem> what) {
	if(Inv.units(ctx, what) == 0)
	    return(0);
	Areas.Area sa = area(ctx);
	ctx.note("Taking surplus to the swill trough in %s", sa.name);
	Area tiles = ctx.arrive(sa);
	Gob trough = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(TROUGH))));
	if(trough == null)
	    throw(new IllegalStateException("No trough in swill area " + sa.name));
	if(ctx.holding())
	    ctx.putback();
	Set<String> refused = new HashSet<>();
	Map<String, Integer> tries = new HashMap<>();
	int poured = 0;
	while(true) {
	    ctx.check();
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(what.test(o) && !refused.contains(BotContext.itemname(o))) {
		    w = o;
		    break;
		}
	    }
	    if(w == null)
		break;
	    String kind = BotContext.itemname(w);
	    if(troughfull(trough)) {
		ctx.note("The trough is full: emptying it into a cistern");
		trough = empty(ctx, sa, tiles, trough);
		continue;
	    }
	    if(!ctx.approach(trough, 1.5 * MCache.tilesz.x))
		throw(new IllegalStateException("Can't get to the trough in " + sa.name));
	    Predicate<WItem> k = o -> kind.equals(BotContext.itemname(o)) && what.test(o);
	    int before = Inv.units(ctx, k);
	    List<WItem> had = new ArrayList<>();
	    for(WItem o : ctx.items(ctx.maininv())) {
		if(k.test(o))
		    had.add(o);
	    }
	    Map<WItem, List<Tally.Rec>> snap = Tally.snap(had);
	    ctx.take(w);
	    if(!ctx.waitfor(ctx::holding, 3000))
		continue;
	    /* Shift+Ctrl: every item of this kind goes in. */
	    ctx.itemactgob(trough, UI.MOD_SHIFT | UI.MOD_CTRL);
	    settle(ctx, k);
	    if(ctx.holding()) {
		ctx.itemactgob(trough, 0);
		ctx.waitfor(() -> !ctx.holding(), 2000);
	    }
	    if(ctx.holding())
		ctx.putback();
	    int after = Inv.units(ctx, k);
	    if(after < before) {
		poured += before - after;
		Tally.gone(Tally.SWILL, snap, ctx.items(ctx.maininv()));
		tries.remove(kind);
		continue;
	    }
	    /* Nothing went in: the trough is full, or it doesn't take this kind. */
	    int t = tries.merge(kind, 1, Integer::sum);
	    if(t >= 2) {
		refused.add(kind);
		ctx.log("Swill: the trough won't take %s; it stays in the inventory", kind.substring(kind.lastIndexOf('/') + 1));
		continue;
	    }
	    ctx.note("The trough took nothing: emptying it into a cistern");
	    trough = empty(ctx, sa, tiles, trough);
	}
	if(poured > 0) {
	    ctx.log("Swill: poured %d item(s) into the trough in %s", poured, sa.name);
	    /* Empty the trough into a cistern after every trip. */
	    empty(ctx, sa, tiles, trough);
	}
	return(Inv.units(ctx, what));
    }

    /* Opens each cistern in the area and reads it. */
    public static List<Cistern> survey(BotContext ctx, Area tiles) {
	List<Cistern> ret = new ArrayList<>();
	List<Gob> cs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(CISTERN)));
	Coord2d me = ctx.mypos();
	if(me != null)
	    cs.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	for(Gob c : cs) {
	    ctx.check();
	    Window w = opencistern(ctx, c);
	    if(w == null) {
		ctx.log("Swill: the cistern at %s didn't open", c.rc);
		continue;
	    }
	    List<String> tx = ctx.texts(w);
	    double[] lq = readcistern(tx);
	    if(lq[1] < 0)
		lq[1] = ctx.quality(w);
	    ctx.note("Cistern at %s: %s", c.rc, String.join(" / ", tx));
	    ret.add(new Cistern(c, lq[0], lq[1]));
	    ctx.closewindow(w);
	    ctx.sleep(300);
	}
	return(ret);
    }

    /* Window titles (from the window log). */
    public static final String CISTERNWND = GameFacts.s("win.cistern"), TROUGHWND = GameFacts.s("win.trough");
    /* A feeding trough is full at this many litres. */
    public static final double TROUGHFULL_L = GameFacts.d("num.trough.litres");

    private static Window opencistern(BotContext ctx, Gob c) {
	return(openwnd(ctx, c, CISTERNWND));
    }

    /* Right-clicks g and returns its window titled cap once its text has arrived, or null. */
    /*
     * Places to stand beside pos with room from every other object, most room
     * first; 16 around it, the side towards a0 first among equals.
     */
    public static List<Coord2d> standspots(BotContext ctx, Coord2d pos, double self, double off, long ignore, double a0) {
	List<Coord2d> spots = new ArrayList<>();
	Map<Coord2d, Double> room = new HashMap<>();
	Gob pl = ctx.player();
	List<Gob> near = ctx.gobs(g -> (g.rc.dist(pos) < off + 30) && ((pl == null) || (g.id != pl.id)) && (g.id != ignore)
				  && !Pathfinder.grounditem(GobView.resname(g)) && !BotContext.carried(g));
	for(int k = 0; k < 16; k++) {
	    double ang = a0 + ((k % 2 == 0) ? 1 : -1) * ((k + 1) / 2) * (Math.PI / 8);
	    Coord2d s = pos.add(Math.cos(ang) * off, Math.sin(ang) * off);
	    double clr = s.dist(pos) - self;
	    for(Gob g : near)
		clr = Math.min(clr, s.dist(g.rc) - Math.max(BotContext.radius(g), 2.0));
	    if(clr > GobBox.PLAYERHALF + 1.5) {
		room.put(s, clr);
		spots.add(s);
	    }
	}
	spots.sort((x, y) -> Double.compare(room.get(y), room.get(x)));
	return(spots);
    }

    public static Window openwnd(BotContext ctx, Gob g, String cap) {
	if(ctx.holding())
	    ctx.putback();
	/* Fixed objects: spots, a new window within reach, other spots (Reach). */
	if((ctx.approacher == null) && Reach.fixed(g)) {
	    Window w = Reach.openwnd(ctx, g, cap);
	    if(w != null) {
		ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
		ctx.sleep(200);
	    }
	    return(w);
	}
	/* If our walk can't get there, a right-click still makes the
	 * character walk up to it by the game's own route. */
	boolean near = ctx.reach(g);
	if(!near)
	    ctx.note("Couldn't walk next to the object at %s; right-clicking it so the game walks there", g.rc);
	ctx.rclick(g);
	if(!ctx.waitfor(() -> ctx.window(cap) != null, near ? 5000 : 20000)) {
	    /* The second of two troughs side by side never opened: the
	     * game's walk to it got stuck on the first. Stand on a clear side of
	     * it and open it from there. */
	    Coord2d me = ctx.mypos();
	    double a0 = (me == null) ? 0 : Math.atan2(me.y - g.rc.y, me.x - g.rc.x);
	    double self = Math.max(BotContext.radius(g), 4.0);
	    boolean opened = false;
	    for(Coord2d s : standspots(ctx, g.rc, self, self + GobBox.PLAYERHALF + 2.0, g.id, a0)) {
		ctx.check();
		if(!ctx.walk(s, BotContext.SIDETOL))
		    continue;
		ctx.note("Opening the object at %s from a clear side", g.rc);
		ctx.rclick(g);
		if(ctx.waitfor(() -> ctx.window(cap) != null, 5000)) {
		    opened = true;
		    break;
		}
	    }
	    if(!opened)
		return(null);
	}
	Window w = ctx.window(cap);
	/* Let its text arrive. */
	ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
	ctx.sleep(200);
	return(w);
    }

    /* The trough's {litres, quality} from its window, or null if it won't open. */
    public static double[] readtrough(BotContext ctx, Gob trough) {
	long mk = BotContext.marker(trough);
	Window w = openwnd(ctx, trough, TROUGHWND);
	if(w == null)
	    return(null);
	double[] lq = readcistern(ctx.texts(w));
	if(lq[1] < 0)
	    lq[1] = ctx.quality(w);
	/* What it holds and how it looks, for the learned looks (unless its look changed meanwhile). */
	if(mk == BotContext.marker(trough))
	    learnlevel(trough, mk, (lq[0] >= TROUGHFULL_L - 0.05) ? 1 : (lq[0] / TROUGHFULL_L));
	ctx.closewindow(w);
	ctx.sleep(300);
	return(lq);
    }

    /* Presses Empty on cistern c (the swill disappears). */
    static boolean emptycistern(BotContext ctx, Gob c) {
	return(emptywindow(ctx, c, CISTERNWND));
    }

    /*
     * Presses the Empty button in g's window (a cistern, or the trough when
     * its swill is the worst), answers a confirmation if one comes,
     * and checks by reopening that it holds nothing now.
     */
    public static boolean emptywindow(BotContext ctx, Gob g, String cap) {
	Window w = openwnd(ctx, g, cap);
	if(w == null)
	    return(false);
	Button b = ctx.waitfor(() -> ctx.button(w, GameFacts.s("btn.empty")) != null, 2000) ? ctx.button(w, GameFacts.s("btn.empty")) : null;
	if(b == null) {
	    ctx.closewindow(w);
	    return(false);
	}
	synchronized(ctx.ui) {b.click();}
	/* Emptying is a timed action (the hourglass): closing the window or clicking the object
	 * before it ends stops it. Wait for it to start here and to end below. */
	ctx.waitfor(() -> ctx.gui.prog != null, 1500);
	/* Should it ask to confirm, say yes. */
	for(String y : new String[] {"Yes", "OK", GameFacts.s("btn.empty")}) {
	    Window cw = null;
	    synchronized(ctx.ui) {
		for(Window x : ctx.gui.children(Window.class)) {
		    if((x != w) && x.visible() && (ctx.button(x, y) != null) && !cap.equals(x.cap))
			cw = x;
		}
	    }
	    if(cw != null) {
		Button cb = ctx.button(cw, y);
		synchronized(ctx.ui) {cb.click();}
		ctx.waitfor(() -> ctx.gui.prog != null, 1500);
		break;
	    }
	}
	if(!ctx.waitfor(() -> ctx.gui.prog == null, 60000))
	    ctx.log("Emptying the %s at %s still going after 60 s", cap, g.rc);
	ctx.sleep(300);
	ctx.closewindow(w);
	ctx.sleep(300);
	Window again = openwnd(ctx, g, cap);
	if(again == null)
	    return(true);
	double l = readcistern(ctx.texts(again))[0];
	ctx.closewindow(again);
	ctx.sleep(300);
	return(l < 0.5);
    }

    /* Lifts the trough: the carry action, then a click on it. */
    public static boolean lift(BotContext ctx, Gob trough) {
    	try(Timing.Span t = Timing.begin("lifting and putting down")) {
    	    return(lift0(ctx, trough));
    	}
    }

    private static boolean lift0(BotContext ctx, Gob trough) {
	if(ctx.holding())
	    ctx.putback();
	if(!ctx.approach(trough, 1.5 * MCache.tilesz.x))
	    return(false);
	ctx.act(GameFacts.s("act.carry"));
	ctx.sleep(300);
	ctx.clickgob(trough, 1, 0);
	return(ctx.waitfor(() -> BotContext.carried(trough), 5000));
    }

    /* Puts the carried trough back at pos facing a. */
    public static boolean putdown(BotContext ctx, Gob trough, Coord2d pos, double a) {
    	try(Timing.Span t = Timing.begin("lifting and putting down")) {
    	    return(putdown0(ctx, trough, pos, a));
    	}
    }

    private static boolean putdown0(BotContext ctx, Gob trough, Coord2d pos, double a) {
	/*
	 * Stand clear of the spot; the game refuses to place an object where the
	 * character stands. On refusal cancel the ghost and try the next side.
	 */
	double off = Math.max(BotContext.radius(trough), 4.0) + GobBox.PLAYERHALF + 4.0;
	Coord2d me = ctx.mypos();
	double a0 = (me == null) ? 0 : Math.atan2(me.y - pos.y, me.x - pos.x);
	/*
	 * Standing places are scored by distance from every object's edge, most
	 * room first. The object always goes back to pos.
	 */
	List<Coord2d> clear = standspots(ctx, pos, Math.max(BotContext.radius(trough), 4.0), off, trough.id, a0);
	if(clear.isEmpty()) {
	    ctx.note("No clear place to stand round the spot; trying every side");
	    for(int k = 0; k < 16; k++) {
		double ang = a0 + ((k % 2 == 0) ? 1 : -1) * ((k + 1) / 2) * (Math.PI / 8);
		clear.add(pos.add(Math.cos(ang) * off, Math.sin(ang) * off));
	    }
	}
	for(int k = 0; k < Math.min(clear.size(), 8); k++) {
	    ctx.check();
	    Coord2d spot = clear.get(k);
	    if(!ctx.walk(spot, BotContext.SIDETOL) && (k < Math.min(clear.size(), 8) - 1))
		continue;
	    ctx.clickgob(trough, 3, 0);
	    if(!ctx.waitfor(ctx::placing, 4000))
		continue;
	    ctx.placeat(pos, a, 1);
	    if(ctx.waitfor(() -> placed(ctx, trough, pos), 6000))
		return(true);
	    ctx.note("The game wouldn't put it down from this side; trying another");
	    if(ctx.placing())
		ctx.cancelplace();
	    ctx.sleep(500);
	}
	if(ctx.placing())
	    ctx.cancelplace();
	return(placed(ctx, trough, pos));
    }

    /*
     * Down means: no ghost, not carried, and standing at the spot. With the
     * ghost up the object doesn't read as carried.
     */
    private static boolean placed(BotContext ctx, Gob g, Coord2d pos) {
	return(!ctx.placing() && !BotContext.carried(g) && (g.rc.dist(pos) < 3.0));
    }

    /*
     * Empties the trough into the cisterns, most room first, and puts it back.
     * A pour counts only if the cistern's litres rose. When every cistern is
     * full the lowest-quality one is emptied and used. Returns the trough.
     */
    public static Gob empty(BotContext ctx, Areas.Area sa, Area tiles, Gob trough) {
	return(empty(ctx, sa, tiles, trough, false));
    }

    /* The same; lowq: the lowest-quality cistern with room first. */
    public static Gob empty(BotContext ctx, Areas.Area sa, Area tiles, Gob trough, boolean lowq) {
    	try(Timing.Span t = Timing.begin("emptying the trough")) {
    	    return(empty0(ctx, sa, tiles, trough, lowq));
    	}
    }

    private static Gob empty0(BotContext ctx, Areas.Area sa, Area tiles, Gob trough, boolean lowq) {
	List<Cistern> cs = survey(ctx, tiles);
	if(cs.isEmpty())
	    throw(new IllegalStateException("No cistern in swill area " + sa.name + " to empty the trough into"));
	ctx.log("Swill: cisterns in %s: %s", sa.name, cs);
	Coord2d pos = trough.rc;
	double a = trough.a;
	Map<Gob, Double> litres = new LinkedHashMap<>();
	for(Cistern c : cs)
	    litres.put(c.g, c.litres);
	List<Cistern> room = new ArrayList<>();
	for(Cistern c : cs) {
	    if(c.room())
		room.add(c);
	}
	if(lowq)
	    room.sort(Comparator.comparingDouble(c -> c.q));
	else
	    room.sort(Comparator.comparingDouble(c -> c.litres));
	for(Cistern c : room) {
	    ctx.check();
	    double before = litres.get(c.g);
	    double after = tryone(ctx, trough, pos, a, c.g);
	    if(after < 0) {
		ctx.log("Swill: couldn't read the cistern at %s after pouring; stopping here", c.g.rc);
		return(trough);
	    }
	    litres.put(c.g, after);
	    if(after > before + 0.01) {
		ctx.log("Swill: emptied the trough into the cistern at %s (%.0f l -> %.0f l)", c.g.rc, before, after);
		if(after < CISTERNFULL - 0.5)
		    return(trough);	/* It had room left over: the trough is empty. */
		continue;	/* It filled up: the rest goes in the next one. */
	    }
	    /* A cistern with room that took nothing: nothing was in the trough. */
	    ctx.log("Swill: the cistern at %s took nothing; the trough must be empty", c.g.rc);
	    return(trough);
	}
	/* Every cistern is full now: empty the one with the worst swill and use it. */
	for(double l : litres.values()) {
	    if(l < CISTERNFULL - 0.5)
		return(trough);
	}
	Cistern worst = null;
	for(Cistern c : cs) {
	    if((worst == null) || (c.q < worst.q))
		worst = c;
	}
	/* If the trough's swill is worse than the worst cistern's,
	 * throw the trough's away instead (its own Empty button). */
	double[] tr = readtrough(ctx, trough);
	if((tr != null) && (tr[1] >= 0) && (worst.q >= 0) && (tr[1] < worst.q)) {
	    ctx.log("Swill: every cistern is full and the trough's swill (%.0f l q%.1f) is worse than the worst cistern (%s): emptying the trough", tr[0], tr[1], worst);
	    if(!emptywindow(ctx, trough, TROUGHWND))
		throw(new IllegalStateException("Every cistern in " + sa.name + " is full and the trough couldn't be emptied"));
	    return(trough);
	}
	ctx.log("Swill: every cistern is full; emptying the one with the lowest quality (%s)", worst);
	if(!emptycistern(ctx, worst.g))
	    throw(new IllegalStateException("Every cistern in " + sa.name + " is full and the lowest-quality one couldn't be emptied"));
	double after = tryone(ctx, trough, pos, a, worst.g);
	ctx.log("Swill: emptied the trough into the emptied cistern at %s (now %.0f l)", worst.g.rc, after);
	return(trough);
    }

    /* One pour into cistern c; returns its litres afterwards (-1 if it won't open). */
    private static double tryone(BotContext ctx, Gob trough, Coord2d pos, double a, Gob c) {
	if(!lift(ctx, trough))
	    throw(new IllegalStateException("Couldn't lift the trough"));
	if(ctx.approach(c, 1.5 * MCache.tilesz.x)) {
	    ctx.rclick(c);
	    ctx.sleep(1500);
	    ctx.waitidle(5000);
	}
	if(!putdown(ctx, trough, pos, a))
	    throw(new IllegalStateException("Couldn't put the trough back down (it may still be carried)"));
	ctx.sleep(300);
	Window w = opencistern(ctx, c);
	if(w == null)
	    return(-1);
	double l = readcistern(ctx.texts(w))[0];
	ctx.closewindow(w);
	ctx.sleep(300);
	return(l);
    }

    private static void settle(BotContext ctx, Predicate<WItem> what) {
	int last = Inv.units(ctx, what);
	long still = System.currentTimeMillis(), end = still + 6000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = Inv.units(ctx, what);
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 800) {
		break;
	    }
	}
    }

    /* The first fill bar's level in window w (0-1), or -1. */
    public static double fill(BotContext ctx, Window w) {
	synchronized(ctx.ui) {
	    for(LayerMeter m : w.children(LayerMeter.class))
		return(m.fill());
	}
	return(-1);
    }

    /* A coop window's bar whose name has name in it ("fodder", "drink"), 0-1; -1 if not there. */
    public static double bar(BotContext ctx, Window w, String name) {
	synchronized(ctx.ui) {
	    for(LayerMeter m : w.children(LayerMeter.class)) {
		try {
		    m.info();
		} catch(RuntimeException e) {
		    continue;
		}
		for(String s : BotContext.fieldtexts(m)) {
		    if(s.toLowerCase().contains(name))
			return(m.fill());
		}
	    }
	}
	return(-1);
    }
}
