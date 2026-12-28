package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.bot.Locator.Loc;
import java.util.*;
import java.util.function.*;

/*
 * press dry=yes
 * Fills the barrels of the liquids Storage areas holding grape juice. A barrel with room (one part
 * full of juice first, then empty ones) is carried to the Wine press area and set down there. Grapes
 * come from Storage areas with the Grape juice feed role. Up to 25 go into the press at a time and
 * are pressed with its Press button; each leaves a seed item, taken out before the next load. After
 * two loads (10 l, all the press holds) the barrel is lifted and the press right-clicked with it,
 * which draws the juice off. Only as many grapes are pressed as the barrel has room for (0.2 l each).
 * A barrel at 100 l goes back where it stood and the next one is fetched, until every barrel is full
 * or the feed areas give no more grapes. Seeds go to storage, swill or the ground.
 */
public class PressBot extends Bot {
    public static final String ROLE = "winepress", FEED = "pressfeed";
    static final double BARREL_L = 100, GRAPE_L = 0.2;
    static final int LOAD = 25, PRESS_GRAPES = 50;

    static class Bar {
	final Areas.Area area;
	final long id;
	final Loc at;
	final double a;
	double l;
	Bar(Areas.Area area, Gob g, Loc at, double l) {this.area = area; this.id = g.id; this.at = at; this.a = g.a; this.l = l;}
    }

    private final List<Bar> bars = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private Areas.Area parea;
    private List<Areas.Area> feeds;
    private long pid;
    private Bar cur = null;
    private Coord2d spot = null;
    private boolean nograpes = false, stuck = false, lastgrapes = false, seedhome = true;
    private int pressed = 0, full = 0, nodraw = 0;
    /* Grapes pressed since the juice was last drawn off. */
    private int inpress = 0;

    private static boolean isjuice(String s) {
	return((s != null) && s.toLowerCase().replaceAll("[^a-z]", "").contains("grapejuice"));
    }

    private static boolean grape(WItem w) {
	String nm = BotContext.itemname(w);
	return((nm != null) && nm.equals(GameFacts.s("item.grapes")));
    }

    private static boolean seed(WItem w) {
	String nm = BotContext.itemname(w);
	return((nm != null) && nm.equals(GameFacts.s("item.grapeseed")));
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	if(ctx.holding())
	    ctx.putback();
	List<Areas.Area> presses = new ArrayList<>(), stores = new ArrayList<>();
	feeds = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(ROLE, null))
		presses.add(a);
	    if(a.has(FEED, null))
		feeds.add(a);
	    if(Areas.KLIQ.equals(Areas.storagekind(a)) && isjuice(Areas.liquid(a)))
		stores.add(a);
	}
	if(presses.isEmpty())
	    throw(new IllegalStateException("No area with the Wine press role. Draw one round the wine press (Bots > Areas)"));
	if(stores.isEmpty())
	    throw(new IllegalStateException("No liquids Storage area holds Grapejuice (its \"Holds\" setting)"));
	if(feeds.isEmpty())
	    throw(new IllegalStateException("No area has the Grape juice feed role. Give it to the Storage area the grapes are kept in"));
	parea = ctx.areas.nearest(ctx.lc, presses);
	findbarrels(ctx, stores);
	double room = 0;
	for(Bar b : bars)
	    room += BARREL_L - b.l;
	if(bars.isEmpty()) {
	    ctx.log("Press: every juice barrel is full; nothing to do");
	    return;
	}
	Gob p = pressgob(ctx, ctx.arrive(parea));
	if(p == null)
	    throw(new IllegalStateException("No wine press in " + parea.name));
	pid = p.id;
	long mk = BotContext.marker(p);
	ctx.log("Press: %d barrel(s) with room for %.1f l (%d grapes); the press in %s shows state %d", bars.size(), room, grapesfor(room), parea.name, mk);
	if(dry) {
	    ctx.log("Press: plan only; would press up to %d grapes from %s", grapesfor(room), names(feeds));
	    return;
	}
	try {
	    while(!bars.isEmpty() && !stuck) {
		ctx.check();
		if(!fetch(ctx))
		    break;
		fillcur(ctx);
		boolean more = !nograpes || hasjuice(ctx);
		putback(ctx);
		if(!more)
		    break;
	    }
	} finally {
	    if(cur != null)
		putback(ctx);
	}
	grapesback(ctx);
	try {
	    seedsaway(ctx);
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    ctx.log("Press: the seeds couldn't be sent away: %s", e.getMessage());
	}
	if(hasjuice(ctx))
	    notes.add("juice is left in the press: no barrel had room for it");
	if(nograpes && !bars.isEmpty())
	    notes.add("the feed areas (" + names(feeds) + ") have no more grapes");
	ctx.log("Press: done; %d grapes pressed (%.1f l), %d barrel(s) filled to the top", pressed, pressed * GRAPE_L, full);
	for(String n : notes)
	    ctx.log("Press: %s", n);
	if((pressed > 0) || !notes.isEmpty()) {
	    List<String> lines = new ArrayList<>();
	    lines.add(String.format("🍇 **Grape juice**: %d grapes pressed (%.1f l), %d barrel%s full", pressed, pressed * GRAPE_L, full, (full == 1) ? "" : "s"));
	    lines.addAll(notes);
	    Notify.post("press", lines);
	}
    }

    private static int grapesfor(double room) {
	return((int)Math.floor((room + 0.001) / GRAPE_L));
    }

    private static String names(List<Areas.Area> as) {
	List<String> n = new ArrayList<>();
	for(Areas.Area a : as)
	    n.add(a.name);
	return(String.join(", ", n));
    }

    private static Gob pressgob(BotContext ctx, Area tiles) {
	return(ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(GameFacts.s("obj.winepress"))))));
    }

    private Gob press(BotContext ctx) {
	Gob p = Animals.byid(ctx, pid);
	if(p == null)
	    throw(new IllegalStateException("The wine press is no longer in sight"));
	return(p);
    }

    private boolean hasjuice(BotContext ctx) {
	Gob p = Animals.byid(ctx, pid);
	long mk = (p == null) ? -1 : BotContext.marker(p);
	return((mk > 0) && ((mk & GameFacts.i("mark.winepress.juice", 2)) != 0));
    }

    /* The juice storage's barrels with room: part full of juice (fullest first), then empty. */
    private void findbarrels(BotContext ctx, List<Areas.Area> stores) {
	for(Areas.Area s : stores) {
	    ctx.check();
	    Area tiles = ctx.arrive(s);
	    for(Gob b : Barrels.inarea(ctx, tiles)) {
		ctx.waitfor(() -> Barrels.loaded(b), 2000);
		double l = 0;
		if(Barrels.filled(b)) {
		    if(!isjuice(Barrels.contents(b)))
			continue;
		    l = HubFill.readbarrel(ctx, b);
		    if((l < 0) || (l > BARREL_L - GRAPE_L + 0.001))
			continue;
		}
		bars.add(new Bar(s, b, ctx.lc.loc(b.rc), l));
	    }
	}
	bars.sort((x, y) -> Double.compare(y.l, x.l));
    }

    /* Lifts the next barrel with room, carries it to the press, draws off juice waiting there and sets it down. */
    private boolean fetch(BotContext ctx) {
	while(!bars.isEmpty()) {
	    ctx.check();
	    Bar b = bars.remove(0);
	    ctx.arrive(b.area);
	    Gob g = Animals.byid(ctx, b.id);
	    if((g == null) || !Swill.lift(ctx, g)) {
		ctx.log("Press: couldn't lift a barrel in %s; trying the next", b.area.name);
		continue;
	    }
	    cur = b;
	    ctx.log("Press: carrying a barrel from %s (%.1f l in it)", b.area.name, b.l);
	    Area pt = ctx.arrive(parea);
	    if(hasjuice(ctx))
		draw(ctx);
	    spot = freespot(ctx, pt);
	    setdown(ctx);
	    return(true);
	}
	return(false);
    }

    private Coord2d freespot(BotContext ctx, Area tiles) {
	return(freespot(ctx, tiles, press(ctx).rc, cur.id));
    }

    /*
     * A tile with nothing on it for the carried object id, nearest to near: one of the area two tiles
     * or more from near, else any tile within five tiles of near.
     */
    static Coord2d freespot(BotContext ctx, Area tiles, Coord2d near, long id) {
	Gob me = ctx.player();
	List<Gob> all = ctx.gobs(g -> (g.id != id) && ((me == null) || (g.id != me.id)));
	List<Coord> inside = new ArrayList<>(), round = new ArrayList<>();
	for(Coord tc : tiles)
	    inside.add(tc);
	Coord nt = near.floor(MCache.tilesz);
	for(int dx = -5; dx <= 5; dx++) {
	    for(int dy = -5; dy <= 5; dy++)
		round.add(nt.add(dx, dy));
	}
	for(List<Coord> cands : Arrays.asList(inside, round)) {
	    Coord2d best = null;
	    double bd = Double.MAX_VALUE;
	    for(Coord tc : cands) {
		Coord2d c = BotContext.tilecenter(tc);
		double d = c.dist(near);
		if((d < 2 * MCache.tilesz.x) || (d >= bd))
		    continue;
		boolean free = true;
		for(Gob g : all) {
		    if(c.dist(g.rc) - BotContext.radius(g) < MCache.tilesz.x * 0.75) {
			free = false;
			break;
		    }
		}
		if(free) {
		    best = c;
		    bd = d;
		}
	    }
	    if(best != null)
		return(best);
	}
	return(null);
    }

    /*
     * Sets carried object id down at spot facing a, else where the character stands. The character is
     * stopped first: a walk the game still has under way (to the press just clicked) keeps the
     * placing from coming up. Returns where it stands now, null while still carried.
     */
    static Coord2d down(BotContext ctx, long id, Coord2d spot, double a) {
	Gob g = Animals.byid(ctx, id);
	if(g == null)
	    return(null);
	if(!BotContext.carried(g))
	    return(g.rc);
	if(ctx.moving()) {
	    ctx.stopaction();
	    ctx.waitfor(() -> !ctx.moving(), 2000);
	}
	if((spot == null) || !Swill.putdown(ctx, g, spot, a)) {
	    for(int i = 0; i < 2; i++) {
		Gob x = Animals.byid(ctx, id);
		if((x == null) || !BotContext.carried(x))
		    break;
		if(ctx.placing())
		    ctx.cancelplace();
		ctx.stopaction();
		ctx.waitfor(() -> !ctx.moving(), 2000);
		LiftDump.downhere(ctx, id);
	    }
	}
	/* A placing left up would set the object down at the next click on the ground. */
	if(ctx.placing())
	    ctx.cancelplace();
	Gob d = Animals.byid(ctx, id);
	return(((d == null) || BotContext.carried(d)) ? null : d.rc);
    }

    /* Sets the carried barrel down at the spot by the press, else where the character stands. */
    private void setdown(BotContext ctx) {
	Gob g = Animals.byid(ctx, cur.id);
	if((g == null) || !BotContext.carried(g))
	    return;
	Coord2d at = down(ctx, cur.id, spot, cur.a);
	if(at == null)
	    throw(new IllegalStateException("The juice barrel couldn't be set down by the press"));
	/* Where it stood once it can stand again. */
	spot = at;
    }

    /*
     * Right-clicks the press with the barrel (lifted first if it stands). True when the press gave up
     * all its juice; false when it kept some (the barrel is full) or couldn't be reached.
     */
    private boolean draw(BotContext ctx) {
	Gob g = Animals.byid(ctx, cur.id);
	if(g == null)
	    throw(new IllegalStateException("The juice barrel is gone"));
	if(!BotContext.carried(g) && !Swill.lift(ctx, g))
	    throw(new IllegalStateException("Couldn't lift the juice barrel by the press"));
	Gob p = press(ctx);
	int jb = GameFacts.i("mark.winepress.juice", 2);
	ctx.approach(p, 2 * MCache.tilesz.x);
	/*
	 * A press that isn't full takes juice from a barrel holding some instead of giving its own; full, or
	 * with the barrel empty, it gives. So a click that leaves juice in the press is followed by another.
	 */
	/*
	 * Seen: 94 l in the barrel and 6 l in the press; the barrel gave 4 l to fill the press, and a second
	 * use would have taken all 10. So what counts is the juice of both fitting the barrel; with the
	 * press's amount unknown (juice found waiting), a full press must fit.
	 */
	boolean room = (BARREL_L - cur.l) >= ((inpress > 0) ? inpress : PRESS_GRAPES) * GRAPE_L - 0.001;
	for(int tries = 0; tries < 3; tries++) {
	    final long mk0 = BotContext.marker(p);
	    final long t0 = System.currentTimeMillis();
	    final String snd = GameFacts.s("sfx.liquid");
	    ctx.rclick(p);
	    /*
	     * The pouring sound says juice moved. Still walking there means the click is on its way; standing
	     * still with no sound and the press unchanged, the barrel is full.
	     */
	    Coord2d last = ctx.mypos();
	    long still = System.currentTimeMillis();
	    while((BotContext.marker(p) == mk0) && !Sounds.heard(t0, snd)) {
		ctx.check();
		ctx.waitfor(() -> (BotContext.marker(p) != mk0) || Sounds.heard(t0, snd), 250);
		Coord2d me = ctx.mypos();
		long now = System.currentTimeMillis();
		if((me != null) && ((last == null) || (me.dist(last) > 0.5))) {
		    last = me;
		    still = now;
		}
		if(now - still > 3000)
		    break;
	    }
	    boolean poured = Sounds.heard(t0, snd);
	    /* The press's look follows the sound. */
	    if(poured)
		ctx.waitfor(() -> (BotContext.marker(p) & jb) == 0, 1000);
	    if(((BotContext.marker(p) & jb) == 0) || !room)
		break;
	    if(!poured && (BotContext.marker(p) == mk0)) {
		ctx.log("Press: no pouring sound; the barrel takes no more");
		break;
	    }
	    ctx.log("Press: juice is still in the press after the barrel was used on it; using it again");
	}
	boolean all = (BotContext.marker(p) & jb) == 0;
	if(all)
	    inpress = 0;
	return(all);
    }

    /* Presses and draws until the barrel standing by the press is full or the grapes are gone. */
    private void fillcur(BotContext ctx) {
	Gob g = Animals.byid(ctx, cur.id);
	if(g == null)
	    throw(new IllegalStateException("The juice barrel is gone"));
	double l = HubFill.readbarrel(ctx, g);
	if(l >= 0)
	    cur.l = l;
	while(true) {
	    ctx.check();
	    g = Animals.byid(ctx, cur.id);
	    if((g != null) && Barrels.filled(g) && !isjuice(Barrels.contents(g))) {
		notes.add("a barrel from " + cur.area.name + " holds " + Barrels.contents(g) + ", not grape juice; the job stopped");
		stuck = true;
		return;
	    }
	    if(grapesfor(BARREL_L - cur.l) <= 0) {
		full++;
		ctx.log("Press: the barrel holds %.1f l; it goes back", cur.l);
		return;
	    }
	    int want = Math.min(PRESS_GRAPES, grapesfor(BARREL_L - cur.l)) - inpress;
	    if(want > 0)
		pressloads(ctx, want);
	    /* Nothing pressed and nothing waiting: out of grapes, or the press won't work. */
	    if((inpress == 0) && !hasjuice(ctx))
		return;
	    double before = cur.l;
	    int had = inpress;
	    boolean all = draw(ctx);
	    setdown(ctx);
	    Gob b = Animals.byid(ctx, cur.id);
	    double now = (b == null) ? -1 : HubFill.readbarrel(ctx, b);
	    if(now >= 0)
		cur.l = now;
	    ctx.log("Press: juice drawn off; the barrel holds %.1f l", cur.l);
	    if((had > 0) && (now >= 0) && (now < before + 0.05)) {
		/* The juice stays in the press for the next barrel, which takes it first; twice in a row ends the job. */
		if(hasjuice(ctx) && !bars.isEmpty() && (++nodraw < 2)) {
		    ctx.log("Press: this barrel took no juice from the press; it goes back and the next one is fetched");
		    return;
		}
		notes.add("the barrel took no juice from the press; the job stopped");
		stuck = true;
		return;
	    }
	    nodraw = 0;
	    if(!all) {
		if(grapesfor(BARREL_L - cur.l) > 0) {
		    notes.add("the press kept its juice though the barrel had room; the job stopped");
		    stuck = true;
		} else {
		    full++;
		    ctx.log("Press: the barrel is full and the press keeps the rest for the next one");
		}
		return;
	    }
	    if(stuck || nograpes)
		return;
	}
    }

    private Window presswnd(BotContext ctx) {
	if(ctx.holding() && !ctx.emptyhand(null))
	    return(null);
	Gob p = press(ctx);
	/*
	 * A right-click and the window, the game walking the last step: the character can go on reading
	 * as walking beside the press, which the usual opening waits out.
	 */
	String cap = GameFacts.s("win.winepress");
	Window ow = ctx.window(cap);
	if(ow == null) {
	    ctx.approach(p, 2 * MCache.tilesz.x);
	    ctx.rclick(p);
	    ctx.waitfor(() -> ctx.window(cap) != null, 8000);
	    ow = ctx.window(cap);
	}
	Window w = (ow != null) ? ow : Reach.openwnd(ctx, p, cap);
	if(w == null)
	    return(null);
	ctx.waitfor(() -> pressinv(ctx, w) != null, 2000);
	Inventory inv = pressinv(ctx, w);
	if(inv == null) {
	    ctx.closewait(w);
	    return(null);
	}
	/* A press showing items inside: until they have come. One showing none has nothing to wait for. */
	long mk = BotContext.marker(p);
	if((mk > 0) && ((mk & GameFacts.i("mark.winepress.items", 4)) != 0))
	    Storing.waitloaded(ctx, inv);
	else
	    ctx.sleep(250);
	return(w);
    }

    private static Inventory pressinv(BotContext ctx, Window w) {
	synchronized(ctx.ui) {
	    for(Inventory inv : w.children(Inventory.class))
		return(inv);
	}
	return(null);
    }

    /* Items of inv matching what; grapes are counted one by one should they lie stacked. */
    private static int count(BotContext ctx, Inventory inv, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(inv)) {
	    if(what.test(w))
		n += grape(w) ? Math.max(1, BotContext.units(w)) : 1;
	}
	return(n);
    }

    /* Moves everything but grapes out of the press. False when some is left because the inventory is full. */
    private boolean seedsout(BotContext ctx, Inventory inv) {
	Predicate<WItem> other = w -> !grape(w);
	for(int round = 0; round < 3; round++) {
	    if(count(ctx, inv, other) == 0)
		return(true);
	    for(WItem w : ctx.items(inv)) {
		ctx.check();
		if(!other.test(w))
		    continue;
		if(ctx.freeslots(ctx.maininv()) == 0)
		    break;
		ctx.transfer(w);
		ctx.sleep(100);
	    }
	    final int before = count(ctx, inv, other);
	    ctx.waitfor(() -> count(ctx, inv, other) == 0, 3000);
	    if((count(ctx, inv, other) >= before) && (ctx.freeslots(ctx.maininv()) == 0))
		return(false);
	}
	return(count(ctx, inv, other) == 0);
    }

    /*
     * Presses up to want grapes, at most 25 a load, fetching grapes and sending seeds away as needed.
     * Returns the grapes pressed.
     */
    private int pressloads(BotContext ctx, int want) {
	int done = 0, idle = 0;
	while((done < want) && !stuck) {
	    ctx.check();
	    /* Room for a load's seeds before it is pressed. */
	    if((Inv.units(ctx, PressBot::seed) > 0) && (ctx.freeslots(ctx.maininv()) < LOAD + 1)) {
		seedsaway(ctx);
		ctx.arrive(parea);
	    }
	    /* Grapes first: the press is only opened with some to put in, or to press what it still holds. */
	    if((Inv.units(ctx, PressBot::grape) == 0) && !nograpes) {
		fetchgrapes(ctx, grapesneeded(want - done));
		ctx.arrive(parea);
	    }
	    Window w = presswnd(ctx);
	    if(w == null) {
		notes.add("the wine press in " + parea.name + " didn't open");
		stuck = true;
		break;
	    }
	    Inventory inv = pressinv(ctx, w);
	    if(!seedsout(ctx, inv)) {
		ctx.closewait(w);
		if(Inv.units(ctx, PressBot::seed) == 0) {
		    notes.add("the inventory is full: the seeds couldn't be taken out of the press");
		    stuck = true;
		    break;
		}
		seedsaway(ctx);
		ctx.arrive(parea);
		continue;
	    }
	    int there = count(ctx, inv, PressBot::grape);
	    int n = Math.min(LOAD, want - done) - there;
	    if((n > 0) && (Inv.units(ctx, PressBot::grape) == 0) && !nograpes) {
		ctx.closewait(w);
		fetchgrapes(ctx, grapesneeded(want - done));
		ctx.arrive(parea);
		continue;
	    }
	    n = Math.min(n, Inv.units(ctx, PressBot::grape));
	    if(n > 0) {
		/* One grape for each message, as the game's own Shift+scroll sends them. */
		Inventory main = ctx.maininv();
		final int target = there + n;
		for(int i = 0; i < n; i++) {
		    ctx.check();
		    ctx.touch();
		    synchronized(ctx.ui) {main.wdgmsg("invxf", inv.wdgid(), 1);}
		    ctx.sleep(60);
		}
		ctx.waitfor(() -> count(ctx, inv, PressBot::grape) >= target, 4000);
		ctx.sleep(300);
		/* Anything else that went along comes back out. */
		seedsout(ctx, inv);
		there = count(ctx, inv, PressBot::grape);
		ctx.log("Press: %d grape(s) in the press; pressing", there);
	    }
	    if(there == 0) {
		ctx.closewait(w);
		if(nograpes || (++idle >= 2)) {
		    if(!nograpes) {
			notes.add("the press took no grapes");
			stuck = true;
		    }
		    break;
		}
		continue;
	    }
	    int got = pressnow(ctx, w, inv, there);
	    done += got;
	    inpress += got;
	    pressed += got;
	    double bar = Swill.fill(ctx, w);
	    ctx.log("Press: %d grape(s) pressed; %d in the press since the last draw%s", got, inpress, (bar >= 0) ? String.format(", Pressed bar at %.0f%%", bar * 100) : "");
	    boolean clear = seedsout(ctx, inv);
	    ctx.closewait(w);
	    /* Pressing cut short (a drink, a full press): the grapes left count toward the next load. */
	    if(got == 0) {
		if(++idle >= 2) {
		    notes.add(there + " grape(s) in the press wouldn't press");
		    stuck = true;
		    break;
		}
	    } else {
		idle = 0;
	    }
	    if(!clear) {
		seedsaway(ctx);
		ctx.arrive(parea);
	    }
	    if(inpress >= PRESS_GRAPES)
		break;
	}
	return(done);
    }

    /* Clicks Press and waits until the grapes are gone from the press. Returns how many were pressed. */
    private int pressnow(BotContext ctx, Window w, Inventory inv, int there) {
	Button b = ctx.button(w, GameFacts.s("btn.press"));
	if(b == null) {
	    notes.add("the press window has no Press button");
	    stuck = true;
	    return(0);
	}
	ctx.touch();
	synchronized(ctx.ui) {b.click();}
	/* One hourglass round a grape, with a gap between rounds: over when no grape is left, or no hourglass for 4 s. */
	long quiet = System.currentTimeMillis(), end = quiet + (there * 4000L) + 20000;
	int last = there;
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    int left = count(ctx, inv, PressBot::grape);
	    if(left == 0)
		break;
	    long now = System.currentTimeMillis();
	    if((ctx.gui.prog != null) || (left != last)) {
		quiet = now;
		last = left;
		ctx.touch();
	    } else if(now - quiet > 4000) {
		break;
	    }
	    ctx.sleep(150);
	}
	ctx.waitfor(() -> ctx.gui.prog == null, 3000);
	return(there - count(ctx, inv, PressBot::grape));
    }

    /* Grapes worth fetching in one trip: what all the barrels still have room for, leaving squares for a load's seeds. */
    private int grapesneeded(int now) {
	double room = BARREL_L - cur.l - (inpress * GRAPE_L);
	for(Bar b : bars)
	    room += BARREL_L - b.l;
	return(Math.max(now, grapesfor(room)));
    }

    /* Takes grapes from the feed areas, nearest first. Sets nograpes when none could be had. */
    private void fetchgrapes(BotContext ctx, int n) {
	if(lastgrapes) {
	    nograpes = true;
	    return;
	}
	String it = GameFacts.s("item.grapes");
	/* Squares kept free for the seeds of one load (grapes come three to a square). */
	int free = ctx.freeslots(ctx.maininv());
	int cap = Math.max(LOAD, (free - LOAD - 1) * 3);
	final int goal = Math.min(n, cap);
	IntSupplier need = () -> goal - Inv.units(ctx, PressBot::grape);
	List<Areas.Area> left = new ArrayList<>(feeds);
	while(!left.isEmpty() && (need.getAsInt() > 0) && (ctx.freeslots(ctx.maininv()) > 0)) {
	    ctx.check();
	    Areas.Area f = ctx.areas.nearest(ctx.lc, left);
	    left.remove(f);
	    if(!f.takes(it)) {
		ctx.log("Press: %s has the Grape juice feed role but no Grapes under Take; skipped", f.name);
		continue;
	    }
	    Area tiles;
	    try {
		tiles = ctx.arrive(f);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Press: can't reach %s: %s", f.name, e.getMessage());
		continue;
	    }
	    String kind = Areas.storagekind(f);
	    if(!Areas.KPILES.equals(kind))
		Taking.fromcontainers(ctx, tiles, PressBot::grape, need, 0);
	    if((need.getAsInt() > 0) && ((kind == null) || Areas.KPILES.equals(kind)))
		Taking.frompiles(ctx, tiles, nm -> it.equals(nm), need, it);
	    Taking.settle(ctx, nm -> it.equals(nm));
	}
	int got = Inv.units(ctx, PressBot::grape);
	ctx.log("Press: %d grape(s) carried from the feed areas", got);
	/* Fewer than asked for with room left to carry more: every feed area is empty, and no trip is made to look again. */
	if((got == 0) || ((got < goal) && left.isEmpty() && (ctx.freeslots(ctx.maininv()) > 0))) {
	    if(got > 0)
		ctx.log("Press: those were the last grapes in the feed areas");
	    lastgrapes = true;
	}
	if(got == 0)
	    nograpes = true;
    }

    /* Grapes still carried when the job ends go back to the Storage areas that take them; never to swill or the ground. */
    private void grapesback(BotContext ctx) {
	String nm = GameFacts.s("item.grapes");
	if(Inv.units(ctx, PressBot::grape) == 0)
	    return;
	try {
	    for(Areas.Area s : ctx.areas.storageareas(ctx.lc, nm, -1)) {
		ctx.check();
		Predicate<WItem> here = w -> grape(w) && s.putsq(nm, BotContext.q(w));
		int n0 = Inv.units(ctx, here);
		if(n0 == 0)
		    continue;
		Area tiles = ctx.arrive(s);
		Storing.storein(ctx, s, tiles, here, Areas.storagekind(s), false, null);
		ctx.log("Press: %d grape(s) left over put back in %s", n0 - Inv.units(ctx, here), s.name);
	    }
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    ctx.log("Press: the grapes left over couldn't be put back: %s", e.getMessage());
	}
	int left = Inv.units(ctx, PressBot::grape);
	if(left > 0)
	    notes.add(left + " grape(s) left over stay in the inventory: no Storage area took them");
    }

    /* Carried grape seeds: storage, swill, the dump; what nothing takes is dropped. */
    private void seedsaway(BotContext ctx) {
	if(Inv.units(ctx, PressBot::seed) == 0)
	    return;
	/* Once nothing took the seeds, no further trip is made for them: they are dropped where the character stands. */
	if(seedhome) {
	    try {
		Storing.away(ctx, PressBot::seed, true);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Press: %s", e.getMessage());
	    }
	    if(Inv.units(ctx, PressBot::seed) > 0)
		seedhome = false;
	}
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(seed(w)) {
		ctx.drop(w);
		n++;
		ctx.sleep(60);
	    }
	}
	if(n > 0) {
	    ctx.waitfor(() -> Inv.units(ctx, PressBot::seed) == 0, 3000);
	    ctx.log("Press: %d pile(s) of grape seed that nothing takes dropped on the ground", n);
	}
    }

    /* Carries the barrel by the press back to where it stood in its storage area. */
    private void putback(BotContext ctx) {
	Bar b = cur;
	if(b == null)
	    return;
	Gob g = Animals.byid(ctx, b.id);
	if((g != null) && !BotContext.carried(g) && !Swill.lift(ctx, g)) {
	    cur = null;
	    notes.add("couldn't lift the juice barrel by the press; it stays in " + parea.name);
	    return;
	}
	cur = null;
	ctx.arrive(b.area);
	g = Animals.byid(ctx, b.id);
	if((g == null) || !BotContext.carried(g))
	    return;
	Coord2d at = ctx.lc.resolve(b.at);
	if((at == null) || !Swill.putdown(ctx, g, at, b.a)) {
	    ctx.log("Press: couldn't put the barrel back where it stood in %s; setting it down here", b.area.name);
	    LiftDump.downhere(ctx, b.id);
	}
	ctx.log("Press: barrel back in %s with %.1f l", b.area.name, b.l);
    }
}
