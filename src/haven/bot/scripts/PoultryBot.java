package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.Predicate;

/*
 * poultry process=butcher breedhens=9 layhens=8 dry=no
 * Looks after the chickens and ducks in the coops given a type (Coops; set from the Swill consumers
 * area's role settings). Each run:
 *  1. Egg laying and Growing coops: every egg is taken and stored.
 *  2. Breeding coops: the eggs stay to hatch; chicks and ducklings are moved to a Growing coop.
 *  3. An Egg laying coop's hens better than those of a Breeding coop (by SWAPGAIN or more) trade
 *     places with its worst ones.
 *  4. Growing coops: each grown bird is compared with the birds of its kind in the other coops. A
 *     better female takes the place of the worst female of a Breeding coop, the one pushed out (or
 *     the grown one) that of the worst layer of an Egg laying coop; a better male takes the place of
 *     a Breeding coop's male, which is killed only once the better one is at the coop. Coops short of birds are filled first.
 *  5. What is left over is processed: butchered (Wring neck, Pluck, Clean, Butcher) and every part
 *     stored, or only killed and the body stored or dropped.
 * Chickens and ducks are never mixed: each coop is set for one of them. Menus and items as the owner
 * recorded them by hand on 2026-12-27.
 */
public class PoultryBot extends Bot {
    static final String COOP = GameFacts.s("obj.chickencoop"), COOPWND = GameFacts.s("win.chickencoop");
    static final Coord BIRD = Coord.of(2, 2), BODY = Coord.of(1, 2);
    /* Free inventory squares wanted before a bird is butchered (feathers, entrails, brain, bone, meat, wishbone). */
    static final int ROOM = 6;
    /*
     * How much better a layer must be than a breeding hen to trade places with it: hens' qualities
     * drift a little from day to day, and they would trade back and forth every run otherwise.
     */
    static final double SWAPGAIN = 1.0;
    /*
     * The layout of an Egg laying coop (owner's picture, 2026-12-27): a hen on each of these squares of
     * the 8x8 grid, two rows of four, each with the 2x2 squares under it left free for its eggs. Only
     * for Egg laying coops.
     */
    static final Coord[] SPOTS = {Coord.of(0, 0), Coord.of(2, 0), Coord.of(4, 0), Coord.of(6, 0), Coord.of(0, 4), Coord.of(2, 4), Coord.of(4, 4), Coord.of(6, 4)};
    /*
     * The layout of a Breeding coop (owner's picture, 2026-12-27): nine hens staggered so each has a
     * free square right under it for its egg, and the male at the bottom.
     */
    static final Coord[] BREEDSPOTS = {Coord.of(0, 0), Coord.of(2, 0), Coord.of(4, 0), Coord.of(6, 0), Coord.of(1, 2), Coord.of(5, 2), Coord.of(0, 4), Coord.of(3, 4), Coord.of(6, 4)};
    /* The male: bottom rows, right of the middle (4,6 in the chicken picture, 5,6 in the duck one; either counts as in place). */
    static final Coord[] MALESPOT = {Coord.of(4, 6), Coord.of(5, 6)};

    /* The layout spots of coop s for a female or a male; none for a Growing coop. */
    private static Coord[] spots(State s, boolean male) {
	if(s.is(Coops.LAY))
	    return(male ? new Coord[0] : SPOTS);
	if(s.is(Coops.BREED))
	    return(male ? MALESPOT : BREEDSPOTS);
	return(new Coord[0]);
    }

    static class Kind {
	final String label, hen, cock, baby, egg;
	Kind(String label, String hen, String cock, String baby, String egg) {
	    this.label = label; this.hen = hen; this.cock = cock; this.baby = baby; this.egg = egg;
	}
    }

    static class Bird {
	final Kind k;
	final boolean male;
	final double q;
	final State from;
	/* Where it ends up (from: it stays), unless processed. */
	State dest;
	boolean process = false;
	/* The Breeding coop's male this one takes the place of: killed only once this one stands ready at the coop. */
	Bird replaces = null;
	boolean replaced = false;
	Bird(Kind k, boolean male, double q, State from) {this.k = k; this.male = male; this.q = q; this.from = from; this.dest = from;}
    }

    /* One coop as read this run. */
    static class State {
	final Coops.Coop coop;
	/* The bird the coop is set for. */
	final Kind kind;
	boolean read = false;
	final List<Bird> hens = new ArrayList<>(), cocks = new ArrayList<>();
	int babies = 0, eggs = 0, free = 0;
	/* Females and males this coop is to hold once the plan is carried out. */
	final List<Bird> fem = new ArrayList<>(), mal = new ArrayList<>();
	State(Coops.Coop coop, Kind kind) {this.coop = coop; this.kind = kind;}
	boolean is(String type) {return(coop.type.equals(type));}
	String name() {return(kind.label + " " + Coops.pretty(coop.type) + " coop in " + coop.area.name);}
    }

    private final List<Kind> kinds = new ArrayList<>();
    private final List<State> coops = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final Set<String> startnames = new HashSet<>();
    private String wring, pluck, clean, butcher;
    private Window wnd = null;
    private Inventory cinv = null;
    private State at = null;
    private Areas.Area arrived = null;
    private int eggsout = 0, babiesmoved = 0, moved = 0, killed = 0, traded = 0, tradesplanned = 0;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	String mode = arg(args, "process", "butcher").toLowerCase();
	int breedhens = num(args, "breedhens", 9), layhens = num(args, "layhens", 8);
	kinds.add(new Kind("chicken", GameFacts.s("item.hen"), GameFacts.s("item.rooster"), GameFacts.s("item.chick"), GameFacts.s("item.egg.chicken")));
	kinds.add(new Kind("duck", GameFacts.s("item.duckhen"), GameFacts.s("item.duckdrake"), GameFacts.s("item.duckling"), GameFacts.s("item.egg.duck")));
	wring = GameFacts.s("menu.wringneck");
	List<String> steps = GameFacts.list("menu.poultry");
	pluck = (steps.size() > 0) ? steps.get(0) : "Pluck";
	clean = (steps.size() > 1) ? steps.get(1) : "Clean";
	butcher = (steps.size() > 2) ? steps.get(2) : "Butcher";

	/* A coop is for the bird set on it; what it holds of the other kind is left alone. */
	for(Coops.Coop c : Coops.all(ctx.areas))
	    coops.add(new State(c, kinds.get(Coops.DUCK.equals(c.bird) ? 1 : 0)));
	if(coops.isEmpty())
	    throw(new IllegalStateException("No chicken coop has a type yet: open the Areas window, the role settings of the area your coops stand in (role Coop), and use \"Set coop types...\""));
	/* Growing coops first, so the Breeding coops' young know where to go; Breeding last. */
	coops.sort(Comparator.comparingInt(s -> s.is(Coops.GROW) ? 0 : (s.is(Coops.LAY) ? 1 : 2)));
	if(ctx.holding())
	    ctx.putback();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		startnames.add(nm);
	}
	RuntimeException failed = null;
	try {
	    for(State s : coops) {
		ctx.check();
		visit(ctx, s, dry);
	    }
	    if(!mode.equals("leave"))
		promote(ctx, dry);
	    close(ctx);
	    plan(ctx, breedhens, layhens, mode);
	    /* Leave them: nothing is killed, so nothing is swapped either (a swap needs the place of the one pushed out). */
	    if(!dry && !mode.equals("leave")) {
		process(ctx, mode);
		move(ctx, breedhens, layhens, mode);
	    }
	} catch(BotContext.Stopped e) {
	    throw(e);
	} catch(RuntimeException e) {
	    if(Thread.currentThread().isInterrupted())
		throw(e);
	    failed = e;
	    problems.add("Stopped early: " + e.getMessage());
	} finally {
	    try {
		close(ctx);
	    } catch(RuntimeException e) {
	    }
	}
	if(!dry && (failed == null)) {
	    try {
		putaway(ctx);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		failed = e;
		problems.add(e.getMessage());
	    }
	}
	report(ctx, dry, mode);
	if(failed != null)
	    throw(failed);
    }

    private static int num(Map<String, String> args, String key, int def) {
	try {
	    return(Math.max(0, Integer.parseInt(arg(args, key, Integer.toString(def)).trim())));
	} catch(NumberFormatException e) {
	    return(def);
	}
    }

    /* Opening and reading coops */

    private Gob find(BotContext ctx, State s) {
	for(Gob g : ctx.gobs(BotContext.named(COOP))) {
	    if(s.coop.is(ctx.lc, g))
		return(g);
	}
	return(null);
    }

    /* The coop's inventory, its window opened (the one open before is closed). null when it can't be opened. */
    private Inventory open(BotContext ctx, State s) {
	if((at == s) && (wnd != null) && (wnd.parent != null) && (cinv != null))
	    return(cinv);
	close(ctx);
	if(arrived != s.coop.area) {
	    ctx.arrive(s.coop.area);
	    arrived = s.coop.area;
	}
	ctx.waitfor(() -> find(ctx, s) != null, 3000);
	Gob g = find(ctx, s);
	if(g == null) {
	    problem(ctx, "The " + s.name() + " isn't where it was set (moved or destroyed?); set the coop types again");
	    return(null);
	}
	Window first = Reach.openwnd(ctx, g, COOPWND);
	Window w = ((first == null) && Reach.menuinstead) ? Reach.openwnd(ctx, g, COOPWND) : first;
	if(w == null) {
	    problem(ctx, "The " + s.name() + " couldn't be opened");
	    return(null);
	}
	Inventory inv = null;
	for(Inventory i : w.children(Inventory.class))
	    inv = i;
	if(inv == null) {
	    ctx.waitfor(() -> !w.children(Inventory.class).isEmpty(), 2000);
	    for(Inventory i : w.children(Inventory.class))
		inv = i;
	}
	if(inv == null) {
	    ctx.closewait(w);
	    problem(ctx, "The " + s.name() + " showed no inventory");
	    return(null);
	}
	Storing.waitloaded(ctx, inv);
	wnd = w;
	cinv = inv;
	at = s;
	return(inv);
    }

    private void close(BotContext ctx) {
	if((wnd != null) && (wnd.parent != null))
	    ctx.closewait(wnd);
	wnd = null;
	cinv = null;
	at = null;
    }

    private void problem(BotContext ctx, String text) {
	ctx.log("Poultry: %s", text);
	if(!problems.contains(text))
	    problems.add(text);
    }

    private Kind kindof(String nm) {
	for(Kind k : kinds) {
	    if(nm.equals(k.hen) || nm.equals(k.cock) || nm.equals(k.baby) || nm.equals(k.egg))
		return(k);
	}
	return(null);
    }

    private void read(BotContext ctx, State s, Inventory inv) {
	s.hens.clear();
	s.cocks.clear();
	s.babies = s.eggs = 0;
	for(WItem w : ctx.items(inv)) {
	    String nm = BotContext.itemname(w);
	    Kind k = (nm == null) ? null : kindof(nm);
	    if(k == null)
		continue;
	    if(k != s.kind) {
		problem(ctx, "The " + s.name() + " also holds " + k.label + "s; they are left alone (set the coop's bird under Set coop types)");
		continue;
	    }
	    if(nm.equals(k.hen))
		s.hens.add(new Bird(k, false, BotContext.q(w), s));
	    else if(nm.equals(k.cock))
		s.cocks.add(new Bird(k, true, BotContext.q(w), s));
	    else if(nm.equals(k.baby))
		s.babies += BotContext.units(w);
	    else
		s.eggs += BotContext.units(w);
	}
	s.free = ctx.freeslots(inv);
	s.read = true;
    }

    /* A first look at a coop: its eggs taken (not a Breeding coop's), its young sent on (a Breeding coop's), then read. */
    private void visit(BotContext ctx, State s, boolean dry) {
	Inventory inv = open(ctx, s);
	if(inv == null)
	    return;
	read(ctx, s, inv);
	ctx.log("Poultry: %s: %d hen(s), %d male(s), %d young, %d egg(s)", s.name(), s.hens.size(), s.cocks.size(), s.babies, s.eggs);
	if(dry)
	    return;
	if(!s.is(Coops.BREED) && (s.eggs > 0))
	    takeeggs(ctx, s);
	if(s.is(Coops.BREED) && (s.babies > 0))
	    sendyoung(ctx, s);
	arrange(ctx, s);
    }

    /* The default layout */

    private static Coord slotof(WItem w) {
	return(w.c.sub(1, 1).div(Inventory.sqsz));
    }

    private static boolean onspot(WItem w, Coord[] spots) {
	Coord c = slotof(w);
	for(Coord sp : spots) {
	    if(sp.equals(c))
		return(true);
	}
	return(false);
    }

    /* The first of spots in inv whose 2x2 squares are free (not counting item but). null: none, or not an 8x8 coop. */
    private Coord freespot(BotContext ctx, Inventory inv, WItem but, Coord[] spots) {
	if((inv.isz.x < 8) || (inv.isz.y < 8))
	    return(null);
	boolean[][] used = new boolean[inv.isz.x][inv.isz.y];
	for(WItem w : ctx.items(inv)) {
	    if(w == but)
		continue;
	    Coord ul = slotof(w), sz = BotContext.itemsize(w);
	    for(int x = Math.max(0, ul.x); (x < ul.x + sz.x) && (x < inv.isz.x); x++) {
		for(int y = Math.max(0, ul.y); (y < ul.y + sz.y) && (y < inv.isz.y); y++)
		    used[x][y] = true;
	    }
	}
	for(Coord sp : spots) {
	    if(!used[sp.x][sp.y] && !used[sp.x + 1][sp.y] && !used[sp.x][sp.y + 1] && !used[sp.x + 1][sp.y + 1])
		return(sp);
	}
	return(null);
    }

    /* Picks w up and sets it down on square sp of inv; true once it lies there. */
    private boolean setdown(BotContext ctx, Inventory inv, WItem w, Coord sp) {
	ctx.take(w);
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(false);
	ctx.putheld(inv, sp);
	if(ctx.waitfor(() -> !ctx.holding(), 3000))
	    return(true);
	ctx.putback();
	return(false);
    }

    /* A carried bird into a coop: onto a free spot of the coop's layout, else wherever the game puts it. */
    private boolean putin(BotContext ctx, State s, Inventory inv, WItem w, boolean male) {
	if(!s.is(Coops.GROW)) {
	    Coord sp = freespot(ctx, inv, null, spots(s, male));
	    if((sp != null) && setdown(ctx, inv, w, sp))
		return(true);
	    if(w.parent == null)
		return(false);
	}
	return(xfer(ctx, ctx.maininv(), w));
    }

    /*
     * The birds of an Egg laying or Breeding coop that sit off its layout are moved onto its free spots.
     * A laying coop after its eggs were taken; a Breeding coop only while it holds no egg at all, as an
     * egg has to keep its hen over it to hatch.
     */
    private void arrange(BotContext ctx, State s) {
	if(s.is(Coops.GROW))
	    return;
	Inventory inv = open(ctx, s);
	if(inv == null)
	    return;
	if(s.is(Coops.BREED) && !named(ctx, inv, s.kind.egg).isEmpty()) {
	    ctx.note("The %s holds eggs: its birds are not rearranged", s.name());
	    return;
	}
	int n = 0;
	Set<WItem> skip = Collections.newSetFromMap(new IdentityHashMap<>());
	for(int i = 0; i < 12; i++) {
	    ctx.check();
	    WItem off = null;
	    Coord sp = null;
	    for(WItem w : ctx.items(inv)) {
		String nm = BotContext.itemname(w);
		if((nm == null) || skip.contains(w) || !(nm.equals(s.kind.hen) || nm.equals(s.kind.cock)))
		    continue;
		Coord[] sps = spots(s, nm.equals(s.kind.cock));
		if((sps.length == 0) || onspot(w, sps))
		    continue;
		sp = freespot(ctx, inv, w, sps);
		if(sp == null) {
		    /* No free spot for this one (something in the way, or more birds than spots). */
		    skip.add(w);
		    continue;
		}
		off = w;
		break;
	    }
	    if(off == null)
		break;
	    WItem w = off;
	    if(!setdown(ctx, inv, w, sp))
		break;
	    ctx.waitfor(() -> w.parent == null, 2000);
	    n++;
	}
	if(n > 0)
	    ctx.log("Poultry: %d bird(s) of the %s moved onto its layout", n, s.name());
    }

    /* Moving things between a coop and the inventory */

    private List<WItem> named(BotContext ctx, Inventory inv, String nm) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(inv)) {
	    if(nm.equals(BotContext.itemname(w)))
		ret.add(w);
	}
	return(ret);
    }

    private static boolean gone(BotContext ctx, Inventory inv, WItem w) {
	return((w.parent == null) || !ctx.items(inv).contains(w));
    }

    /* Shift-clicks w out of inv into the other inventory open; true once it has left. */
    private boolean xfer(BotContext ctx, Inventory inv, WItem w) {
	ctx.transfer(w);
	return(ctx.waitfor(() -> gone(ctx, inv, w), 3000));
    }

    private void takeeggs(BotContext ctx, State s) {
	String egg = s.kind.egg;
	for(int trip = 0; trip < 20; trip++) {
	    ctx.check();
	    Inventory inv = open(ctx, s);
	    if(inv == null)
		return;
	    List<WItem> eggs = named(ctx, inv, egg);
	    if(eggs.isEmpty())
		break;
	    int before = Inv.units(ctx, w -> egg.equals(BotContext.itemname(w)));
	    /* Shift+Ctrl-click: every egg at once, as far as the inventory has room. */
	    ctx.transferall(eggs.get(0));
	    int n0 = eggs.size();
	    ctx.waitfor(() -> named(ctx, inv, egg).size() < n0, 3000);
	    settle(ctx, inv, egg);
	    int got = Inv.units(ctx, w -> egg.equals(BotContext.itemname(w))) - before;
	    eggsout += Math.max(0, got);
	    if(named(ctx, inv, egg).isEmpty())
		break;
	    if(got <= 0) {
		/* Nothing came: no room. With nothing of ours carried either, it won't get better. */
		if(Inv.units(ctx, this::product) == 0) {
		    problem(ctx, "No room in the inventory for the eggs of the " + s.name());
		    break;
		}
	    }
	    putaway(ctx);
	}
	shed(ctx);
	Inventory inv = open(ctx, s);
	if(inv != null)
	    read(ctx, s, inv);
    }

    /* Waits until items named nm stop leaving inv (at most 5 s). */
    private void settle(BotContext ctx, Inventory inv, String nm) {
	int last = named(ctx, inv, nm).size();
	long still = System.currentTimeMillis(), end = still + 5000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(150);
	    int n = named(ctx, inv, nm).size();
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 600) {
		break;
	    }
	}
    }

    /* A Growing coop for kind k with a free square. */
    private State growfor(Kind k) {
	for(State g : coops) {
	    if(g.is(Coops.GROW) && g.read && (g.free > 0) && (g.kind == k))
		return(g);
	}
	return(null);
    }

    /* A Breeding coop's chicks or ducklings go to a Growing coop, as many a trip as the inventory and that coop hold. */
    private void sendyoung(BotContext ctx, State s) {
	String baby = s.kind.baby;
	Predicate<WItem> isbaby = w -> baby.equals(BotContext.itemname(w));
	for(int trip = 0; trip < 20; trip++) {
	    ctx.check();
	    State g = growfor(s.kind);
	    if(g == null) {
		problem(ctx, "No Growing coop has room for the " + s.kind.label + " young of the " + s.name() + "; they stay");
		break;
	    }
	    Inventory inv = open(ctx, s);
	    if(inv == null)
		return;
	    int taken = 0;
	    for(WItem w : named(ctx, inv, baby)) {
		if((taken >= g.free) || (ctx.freeslots(ctx.maininv()) == 0))
		    break;
		if(xfer(ctx, inv, w))
		    taken++;
	    }
	    boolean more = !named(ctx, inv, baby).isEmpty();
	    if(Inv.items(ctx, isbaby) == 0) {
		if(more)
		    problem(ctx, "No room in the inventory for the young of the " + s.name());
		break;
	    }
	    Inventory ginv = open(ctx, g);
	    if(ginv == null)
		break;
	    int put = 0;
	    for(WItem w : named(ctx, ctx.maininv(), baby)) {
		if(xfer(ctx, ctx.maininv(), w))
		    put++;
	    }
	    babiesmoved += put;
	    read(ctx, g, ginv);
	    if(Inv.items(ctx, isbaby) > 0) {
		/* The coop took fewer than it seemed to have room for: the rest go back. */
		g.free = 0;
		Inventory back = open(ctx, s);
		if(back != null) {
		    for(WItem w : named(ctx, ctx.maininv(), baby))
			xfer(ctx, ctx.maininv(), w);
		}
		continue;
	    }
	    if(!more)
		break;
	}
	Inventory inv = open(ctx, s);
	if(inv != null)
	    read(ctx, s, inv);
    }

    /* The plan */

    private static Bird worst(List<State> cs) {
	Bird w = null;
	for(State c : cs) {
	    for(Bird b : c.fem) {
		if((w == null) || (b.q < w.q))
		    w = b;
	    }
	}
	return(w);
    }

    /* A coop of cs with fewer than cap females assigned. */
    private static State vacancy(List<State> cs, Kind k, int cap) {
	for(State c : cs) {
	    if((c.kind == k) && (c.fem.size() < cap))
		return(c);
	}
	return(null);
    }

    private static List<State> ofkind(List<State> cs, Kind k) {
	List<State> ret = new ArrayList<>();
	for(State c : cs) {
	    if(c.kind == k)
		ret.add(c);
	}
	return(ret);
    }

    /*
     * The trades that bring the best hens of layers and breeders into the breeders' places: the best
     * layer for the worst breeder, the next best for the next worst, while it is worth it. {layer, breeder} each.
     */
    static List<Bird[]> trades(List<Bird> layers, List<Bird> breeders) {
	List<Bird> up = new ArrayList<>(layers), down = new ArrayList<>(breeders);
	up.sort(Comparator.comparingDouble((Bird b) -> -b.q));
	down.sort(Comparator.comparingDouble((Bird b) -> b.q));
	List<Bird[]> ret = new ArrayList<>();
	for(int i = 0; (i < up.size()) && (i < down.size()); i++) {
	    if(up.get(i).q - down.get(i).q < SWAPGAIN - 0.001)
		break;
	    ret.add(new Bird[] {up.get(i), down.get(i)});
	}
	return(ret);
    }

    /*
     * Layers better than the breeding hens trade places with them (owner, 2026-12-30: his best hens sat
     * in the Egg laying coops, as only grown birds of the Growing coops were ever moved up). Done before
     * the plan, which then goes by the coops as they are after it.
     */
    private void promote(BotContext ctx, boolean dry) {
	for(Kind k : kinds) {
	    List<Bird> lay = new ArrayList<>(), breed = new ArrayList<>();
	    for(State s : coops) {
		if(!s.read || (s.kind != k))
		    continue;
		if(s.is(Coops.LAY))
		    lay.addAll(s.hens);
		else if(s.is(Coops.BREED))
		    breed.addAll(s.hens);
	    }
	    List<Bird[]> todo = trades(lay, breed);
	    for(Bird[] t : todo)
		ctx.log("Poultry plan: %s q%.1f from the %s trades places with q%.1f from the %s", name(t[0]), t[0].q, t[0].from.name(), t[1].q, t[1].from.name());
	    tradesplanned += todo.size();
	    if(dry) {
		/* The plan goes on as if they had traded. */
		for(Bird[] t : todo) {
		    State l = t[0].from, b = t[1].from;
		    l.hens.remove(t[0]);
		    b.hens.remove(t[1]);
		    b.hens.add(new Bird(k, false, t[0].q, b));
		    l.hens.add(new Bird(k, false, t[1].q, l));
		}
		continue;
	    }
	    while(!todo.isEmpty()) {
		Bird[] first = todo.get(0);
		List<Bird[]> same = new ArrayList<>();
		for(Bird[] t : todo) {
		    if((t[0].from == first[0].from) && (t[1].from == first[1].from))
			same.add(t);
		}
		todo.removeAll(same);
		while(!same.isEmpty()) {
		    ctx.check();
		    if(ctx.fitcount(ctx.maininv(), BIRD) < 2)
			putaway(ctx);
		    /* One place is kept free for the breeding hen taken out before each layer goes in. */
		    int n = Math.min(same.size(), ctx.fitcount(ctx.maininv(), BIRD) - 1);
		    if(n < 1) {
			problem(ctx, "The inventory has no room for two birds, so no layer was moved up to the Breeding coop");
			return;
		    }
		    List<Bird[]> load = new ArrayList<>(same.subList(0, n));
		    same.removeAll(load);
		    if(!trade(ctx, first[0].from, first[1].from, load))
			return;
		}
	    }
	}
    }

    /* Bird b out of the open coop into the inventory. */
    private boolean pickout(BotContext ctx, Inventory inv, Bird b) {
	WItem w = itemof(ctx, inv, b);
	if(w == null) {
	    problem(ctx, "A " + name(b) + " of quality " + String.format("%.1f", b.q) + " was no longer in the " + b.from.name());
	    return(false);
	}
	String nm = BotContext.itemname(w);
	int n0 = named(ctx, ctx.maininv(), nm).size();
	return(xfer(ctx, inv, w) && ctx.waitfor(() -> named(ctx, ctx.maininv(), nm).size() > n0, 3000));
    }

    /* The carried bird b into the open coop s. */
    private boolean putback(BotContext ctx, State s, Inventory inv, Bird b) {
	WItem w = itemof(ctx, ctx.maininv(), b);
	return((w != null) && putin(ctx, s, inv, w, b.male));
    }

    /*
     * One trip: the layers of load out of l, each into the place of its breeding hen in b, those hens
     * into l. Both coops are read again. False when a bird couldn't be put anywhere (it is still carried)
     * or a coop didn't open: no more trades this run.
     */
    private boolean trade(BotContext ctx, State l, State b, List<Bird[]> load) {
	Inventory inv = open(ctx, l);
	if(inv == null)
	    return(false);
	List<Bird[]> held = new ArrayList<>();
	for(Bird[] t : load) {
	    if(pickout(ctx, inv, t[0]))
		held.add(t);
	}
	if(held.isEmpty()) {
	    read(ctx, l, inv);
	    return(true);
	}
	/* What goes into l at the end: the breeding hens, and layers that found no place. */
	List<Bird> back = new ArrayList<>();
	List<Bird[]> done = new ArrayList<>();
	boolean ok = true;
	Inventory binv = open(ctx, b);
	if(binv == null)
	    ok = false;
	for(Bird[] t : held) {
	    if((binv == null) || !pickout(ctx, binv, t[1])) {
		back.add(t[0]);
	    } else if(putback(ctx, b, binv, t[0])) {
		back.add(t[1]);
		done.add(t);
	    } else {
		problem(ctx, "A " + name(t[0]) + " didn't fit into the " + b.name());
		back.add(t[0]);
		if(!putback(ctx, b, binv, t[1]))
		    back.add(t[1]);
	    }
	}
	if(binv != null)
	    read(ctx, b, binv);
	inv = open(ctx, l);
	if(inv == null)
	    inv = open(ctx, l);
	for(Bird x : back) {
	    if((inv == null) || !putback(ctx, l, inv, x)) {
		problem(ctx, "A live " + name(x) + " is left in the inventory");
		ok = false;
	    }
	}
	if(inv != null)
	    read(ctx, l, inv);
	else
	    l.read = false;
	for(Bird[] t : done) {
	    traded++;
	    ctx.log("Poultry: %s q%.1f moved up from the %s to the %s, in place of q%.1f", name(t[0]), t[0].q, l.name(), b.name(), t[1].q);
	}
	return(ok);
    }

    /* A hen with no place in a Breeding coop: into an Egg laying coop short of hens, else in place of the worst layer if better, else processed. */
    private static void tolay(Bird cand, List<State> lay, Kind k, int layhens) {
	State v = vacancy(lay, k, layhens);
	if(v != null) {
	    cand.dest = v;
	    v.fem.add(cand);
	    return;
	}
	Bird l = worst(ofkind(lay, k));
	if((l != null) && (cand.q > l.q)) {
	    cand.dest = l.dest;
	    l.dest.fem.remove(l);
	    l.dest.fem.add(cand);
	    l.dest = null;
	    l.process = true;
	} else {
	    cand.dest = null;
	    cand.process = true;
	}
    }

    private void plan(BotContext ctx, int breedhens, int layhens, String mode) {
	List<State> breed = new ArrayList<>(), lay = new ArrayList<>(), grow = new ArrayList<>();
	for(State s : coops) {
	    if(!s.read)
		continue;
	    (s.is(Coops.BREED) ? breed : (s.is(Coops.LAY) ? lay : grow)).add(s);
	    if(!s.is(Coops.GROW)) {
		s.fem.addAll(s.hens);
		s.mal.addAll(s.cocks);
	    }
	}
	for(Kind k : kinds) {
	    List<Bird> fem = new ArrayList<>(), mal = new ArrayList<>();
	    for(State g : ofkind(grow, k)) {
		fem.addAll(g.hens);
		mal.addAll(g.cocks);
	    }
	    fem.sort(Comparator.comparingDouble((Bird b) -> -b.q));
	    mal.sort(Comparator.comparingDouble((Bird b) -> -b.q));
	    /* Nothing is killed for a kind that has no Breeding coop: a setup still half done. */
	    boolean hasbreed = !ofkind(breed, k).isEmpty();
	    if(!hasbreed && (!fem.isEmpty() || !mal.isEmpty())) {
		problem(ctx, "No Breeding coop is set for " + k.label + "s: the grown " + k.label + "s in the Growing coop are left alone");
		continue;
	    }
	    /*
	     * More hens than the layout holds leave no room for the male (owner's duck coop, 2027-01-01: ten
	     * hens and no drake): the worst go to another Breeding coop short of hens, else to Egg laying.
	     */
	    for(State b : ofkind(breed, k)) {
		while((breedhens > 0) && (b.fem.size() > breedhens)) {
		    Bird x = worst(Collections.singletonList(b));
		    b.fem.remove(x);
		    State v = vacancy(breed, k, breedhens);
		    if(v != null) {
			x.dest = v;
			v.fem.add(x);
		    } else {
			tolay(x, lay, k, layhens);
		    }
		}
	    }
	    for(Bird f : fem) {
		Bird cand = f;
		State v = vacancy(breed, k, breedhens);
		if(v != null) {
		    cand.dest = v;
		    v.fem.add(cand);
		    continue;
		}
		Bird w = worst(ofkind(breed, k));
		if((w != null) && (cand.q > w.q)) {
		    cand.dest = w.dest;
		    w.dest.fem.remove(w);
		    w.dest.fem.add(cand);
		    w.dest = null;
		    cand = w;
		}
		tolay(cand, lay, k, layhens);
	    }
	    /* One male a Breeding coop: the best. */
	    for(State b : ofkind(breed, k)) {
		b.mal.sort(Comparator.comparingDouble((Bird x) -> -x.q));
		while(b.mal.size() > 1) {
		    Bird x = b.mal.remove(b.mal.size() - 1);
		    x.dest = null;
		    x.process = true;
		}
	    }
	    for(Bird m : mal) {
		State to = null;
		for(State b : ofkind(breed, k)) {
		    if(b.mal.isEmpty()) {
			to = b;
			break;
		    }
		}
		if(to == null) {
		    Bird low = null;
		    for(State b : ofkind(breed, k)) {
			Bird x = b.mal.get(0);
			if((low == null) || (x.q < low.q))
			    low = x;
		    }
		    if((low != null) && (m.q > low.q)) {
			to = low.dest;
			to.mal.remove(low);
			low.dest = null;
			low.process = true;
			low.replaced = true;
			m.replaces = low;
		    }
		}
		if(to != null) {
		    m.dest = to;
		    to.mal.add(m);
		} else {
		    m.dest = null;
		    m.process = true;
		}
	    }
	}
	for(Bird b : birds()) {
	    if(b.process)
		ctx.log("Poultry plan: %s q%.1f in the %s: %s", name(b), b.q, b.from.name(), mode.equals("leave") ? "left over (Leave them is set: nothing is swapped or killed)" : "processed");
	    else if((b.dest != b.from) && !mode.equals("leave"))
		ctx.log("Poultry plan: %s q%.1f from the %s to the %s", name(b), b.q, b.from.name(), b.dest.name());
	}
    }

    private List<Bird> birds() {
	List<Bird> ret = new ArrayList<>();
	for(State s : coops) {
	    ret.addAll(s.hens);
	    ret.addAll(s.cocks);
	}
	return(ret);
    }

    private static String name(Bird b) {
	return(Inv.shortname(b.male ? b.k.cock : b.k.hen));
    }

    /* The item in inv that is bird b: its kind and its quality. */
    private WItem itemof(BotContext ctx, Inventory inv, Bird b) {
	String nm = b.male ? b.k.cock : b.k.hen;
	WItem best = null;
	double d = 0.05;
	for(WItem w : named(ctx, inv, nm)) {
	    double x = Math.abs(BotContext.q(w) - b.q);
	    if(x < d) {
		d = x;
		best = w;
	    }
	}
	return(best);
    }

    /* Processing */

    private static boolean ends(WItem w, String suffix) {
	String nm = BotContext.itemname(w);
	return((nm != null) && Inv.shortname(nm).endsWith(suffix));
    }

    private WItem carried(BotContext ctx, String suffix, Set<WItem> not) {
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(ends(w, suffix) && !not.contains(w))
		return(w);
	}
	return(null);
    }

    private void process(BotContext ctx, String mode) {
	boolean cut = mode.equals("butcher");
	for(State s : coops) {
	    List<Bird> todo = new ArrayList<>();
	    for(Bird b : birds()) {
		/* A Breeding coop's male goes only when the better one is there to take its place (move). */
		if(b.process && !b.replaced && (b.from == s))
		    todo.add(b);
	    }
	    for(Bird b : todo) {
		ctx.check();
		shed(ctx);
		if((ctx.fitslot(ctx.maininv(), BODY) == null) || (cut && (ctx.freeslots(ctx.maininv()) < ROOM))) {
		    putaway(ctx);
		    if((ctx.fitslot(ctx.maininv(), BODY) == null) || (cut && (ctx.freeslots(ctx.maininv()) < ROOM)))
			throw(new IllegalStateException("The inventory has no room to process the birds (it needs " + ROOM + " free squares)"));
		}
		Inventory inv = open(ctx, s);
		if(inv == null)
		    break;
		WItem body = kill(ctx, s, inv, b);
		if(body != null)
		    cutup(ctx, body, mode);
	    }
	}
	close(ctx);
    }

    /* Bird b of the open coop s is killed and its body taken into the inventory; the body, or null. */
    private WItem kill(BotContext ctx, State s, Inventory inv, Bird b) {
	WItem w = itemof(ctx, inv, b);
	if(w == null) {
	    problem(ctx, "A " + name(b) + " of quality " + String.format("%.1f", b.q) + " was no longer in the " + s.name());
	    return(null);
	}
	/* Its neck is wrung where it sits: the body is half the size to carry. */
	Set<WItem> had = Collections.newSetFromMap(new IdentityHashMap<>());
	for(WItem x : ctx.items(inv)) {
	    if(ends(x, "-dead"))
		had.add(x);
	}
	if(!ctx.itemmenu(w, wring)) {
	    problem(ctx, "The menu of a " + name(b) + " didn't offer \"" + wring + "\"");
	    return(null);
	}
	WItem[] dead = {null};
	ctx.waitfor(() -> {
		for(WItem x : ctx.items(inv)) {
		    if(ends(x, "-dead") && !had.contains(x)) {
			dead[0] = x;
			return(true);
		    }
		}
		return(false);
	    }, 5000);
	if(dead[0] == null) {
	    problem(ctx, "A " + name(b) + " didn't die after \"" + wring + "\"");
	    return(null);
	}
	killed++;
	Set<WItem> mine = Collections.newSetFromMap(new IdentityHashMap<>());
	for(WItem x : ctx.items(ctx.maininv())) {
	    if(ends(x, "-dead"))
		mine.add(x);
	}
	if(!xfer(ctx, inv, dead[0])) {
	    problem(ctx, "A dead " + name(b) + " couldn't be taken out of the " + s.name());
	    return(null);
	}
	ctx.waitfor(() -> carried(ctx, "-dead", mine) != null, 3000);
	WItem body = carried(ctx, "-dead", mine);
	if(body == null)
	    return(null);
	return(body);
    }

    /* A carried body: dropped, kept whole, or plucked, cleaned and butchered. */
    private void cutup(BotContext ctx, WItem body, String mode) {
	if(mode.equals("drop")) {
	    ctx.drop(body);
	    WItem fb = body;
	    ctx.waitfor(() -> gone(ctx, ctx.maininv(), fb), 3000);
	    return;
	}
	if(!mode.equals("butcher"))
	    return;
	String[][] steps = {{pluck, "-plucked"}, {clean, "-cleaned"}, {butcher, null}};
	for(String[] st : steps) {
	    ctx.check();
	    WItem cur = body;
	    Set<WItem> pre = Collections.newSetFromMap(new IdentityHashMap<>());
	    pre.addAll(ctx.items(ctx.maininv()));
	    if(!ctx.itemmenu(cur, st[0])) {
		problem(ctx, "The menu of " + Inv.shortname(BotContext.itemname(cur)) + " didn't offer \"" + st[0] + "\"; the body is stored as it is");
		break;
	    }
	    if(!ctx.waitfor(() -> gone(ctx, ctx.maininv(), cur), 8000)) {
		problem(ctx, "\"" + st[0] + "\" did nothing to " + Inv.shortname(BotContext.itemname(cur)) + "; the body is stored as it is");
		break;
	    }
	    if(st[1] == null)
		break;
	    ctx.waitfor(() -> carried(ctx, st[1], pre) != null, 3000);
	    body = carried(ctx, st[1], pre);
	    if(body == null) {
		problem(ctx, "After \"" + st[0] + "\" no " + st[1].substring(1) + " body showed in the inventory");
		break;
	    }
	}
    }

    /* Moving birds to their new coops */

    /*
     * Is there a place for carried bird b in the open coop s? Judged by the birds in it now, not by the
     * plan: one that was to leave may still be there, and a hen too many takes the male's place.
     */
    private boolean hasplace(BotContext ctx, State s, Inventory inv, Bird b, int breedhens, int layhens) {
	if(s.is(Coops.GROW))
	    return(true);
	if(b.male)
	    return(named(ctx, inv, b.k.cock).isEmpty());
	int cap = Math.max(s.is(Coops.BREED) ? breedhens : layhens, s.fem.size());
	return(named(ctx, inv, b.k.hen).size() < cap);
    }

    private void move(BotContext ctx, int breedhens, int layhens, String mode) {
	List<Bird> todo = new ArrayList<>();
	for(Bird b : birds()) {
	    if(!b.process && (b.dest != null) && (b.dest != b.from))
		todo.add(b);
	}
	/* Those pushed out of a Breeding coop leave before the better ones arrive. */
	todo.sort(Comparator.comparingInt((Bird b) -> b.from.is(Coops.BREED) ? 0 : 1));
	while(!todo.isEmpty()) {
	    ctx.check();
	    Bird first = todo.get(0);
	    List<Bird> load = new ArrayList<>();
	    for(Bird b : todo) {
		if((b == first) || ((b.from == first.from) && (b.dest == first.dest) && (b.replaces == null) && (first.replaces == null)))
		    load.add(b);
	    }
	    todo.removeAll(load);
	    while(!load.isEmpty()) {
		ctx.check();
		/* Taking a male's place: also room for the old one's body and its parts. */
		if((first.replaces != null) && ((ctx.fitcount(ctx.maininv(), BIRD) < 2) || (ctx.freeslots(ctx.maininv()) < 4 + ROOM)))
		    putaway(ctx);
		if(ctx.fitslot(ctx.maininv(), BIRD) == null) {
		    putaway(ctx);
		    if(ctx.fitslot(ctx.maininv(), BIRD) == null)
			throw(new IllegalStateException("The inventory has no free 2x2 squares to carry a bird"));
		}
		Inventory inv = open(ctx, first.from);
		if(inv == null)
		    break;
		List<Bird> held = new ArrayList<>();
		for(Iterator<Bird> i = load.iterator(); i.hasNext();) {
		    Bird b = i.next();
		    if(ctx.fitslot(ctx.maininv(), BIRD) == null)
			break;
		    WItem w = itemof(ctx, inv, b);
		    i.remove();
		    if(w == null) {
			problem(ctx, "A " + name(b) + " of quality " + String.format("%.1f", b.q) + " was no longer in the " + first.from.name());
			continue;
		    }
		    String nm = BotContext.itemname(w);
		    int n0 = named(ctx, ctx.maininv(), nm).size();
		    if(xfer(ctx, inv, w) && ctx.waitfor(() -> named(ctx, ctx.maininv(), nm).size() > n0, 3000))
			held.add(b);
		}
		if(held.isEmpty())
		    continue;
		Inventory dinv = open(ctx, first.dest);
		List<Bird> stuck = new ArrayList<>();
		WItem body = null;
		if((dinv != null) && (first.replaces != null))
		    body = kill(ctx, first.dest, dinv, first.replaces);
		for(Bird b : held) {
		    WItem w = (dinv == null) ? null : itemof(ctx, ctx.maininv(), b);
		    if((w != null) && hasplace(ctx, first.dest, dinv, b, breedhens, layhens) && putin(ctx, first.dest, dinv, w, b.male)) {
			moved++;
			ctx.log("Poultry: %s q%.1f moved from the %s to the %s", name(b), b.q, b.from.name(), b.dest.name());
		    } else {
			stuck.add(b);
		    }
		}
		if(!stuck.isEmpty()) {
		    /* No room where they were to go: back where they came from. */
		    problem(ctx, stuck.size() + " bird(s) didn't fit into the " + first.dest.name() + " and went back to the " + first.from.name());
		    Inventory back = open(ctx, first.from);
		    for(Bird b : stuck) {
			WItem w = (back == null) ? null : itemof(ctx, ctx.maininv(), b);
			if((w == null) || !xfer(ctx, ctx.maininv(), w))
			    problem(ctx, "A live " + name(b) + " is left in the inventory");
		    }
		    load.clear();
		}
		if(body != null)
		    cutup(ctx, body, mode);
	    }
	}
	close(ctx);
    }

    /* Storing */

    /* What this job takes or makes: eggs, bodies at every step, feathers, and whatever else butchering added. */
    private boolean product(WItem w) {
	String nm = BotContext.itemname(w);
	if(nm == null)
	    return(false);
	for(Kind k : kinds) {
	    if(nm.equals(k.egg))
		return(true);
	    if(nm.equals(k.hen) || nm.equals(k.cock) || nm.equals(k.baby))
		return(false);
	}
	String s = Inv.shortname(nm);
	for(String p : GameFacts.list("item.poultry.parts")) {
	    /* "-dead": how the name ends; "meat-duck-": how it begins; else the whole name. */
	    if(!p.isEmpty() && (p.startsWith("-") ? s.endsWith(p) : (p.endsWith("-") ? s.startsWith(p) : s.equals(p))))
		return(true);
	}
	/* Anything of a kind not carried when the job started (a wishbone). */
	return(!startnames.contains(nm));
    }

    /* Products storage had no room for in this run (item names): these are dropped, the rest is still stored. */
    private final Set<String> noroom = new HashSet<>();

    /*
     * The eggs and bird products carried are stored. What storing can't place (its Storage areas and
     * the Overflow are full) is dropped at the feet, and that kind of product is dropped without another
     * storage trip for the rest of the run; every other kind is still stored, so full chicken egg
     * cabinets don't cost the duck eggs (owner, 2026-12-27). The next run tries storing everything again.
     */
    /* Products of a kind storage had no room for are dropped as soon as they are carried, not kept until the next storage trip. */
    private void shed(BotContext ctx) {
	if(noroom.isEmpty())
	    return;
	Predicate<WItem> known = w -> product(w) && noroom.contains(BotContext.itemname(w));
	if(Inv.units(ctx, known) == 0)
	    return;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(known.test(w))
		ctx.drop(w);
	}
	ctx.waitfor(() -> Inv.units(ctx, known) == 0, 5000);
    }

    private void putaway(BotContext ctx) {
	if(Inv.units(ctx, this::product) == 0)
	    return;
	close(ctx);
	Predicate<WItem> storable = w -> product(w) && !noroom.contains(BotContext.itemname(w));
	if(Inv.units(ctx, storable) > 0) {
	    arrived = null;
	    try {
		Storing.away(ctx, storable, true);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		if(Thread.currentThread().isInterrupted())
		    throw(e);
		ctx.log("Poultry: %s", e.getMessage());
	    }
	    for(WItem w : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(w);
		if(storable.test(w) && (nm != null) && noroom.add(nm))
		    problem(ctx, String.format("Storage full for %s: dropped on the ground for the rest of the run", nm.substring(nm.lastIndexOf('/') + 1)));
	    }
	}
	if(Inv.units(ctx, this::product) == 0)
	    return;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(product(w))
		ctx.drop(w);
	}
	ctx.waitfor(() -> Inv.units(ctx, this::product) == 0, 5000);
    }

    private void report(BotContext ctx, boolean dry, String mode) {
	int nb = 0, nl = 0, ng = 0, toproc = 0, tomove = 0;
	for(State s : coops) {
	    if(s.is(Coops.BREED)) nb++; else if(s.is(Coops.LAY)) nl++; else ng++;
	}
	for(Bird b : birds()) {
	    if(b.process) toproc++;
	    else if((b.dest != null) && (b.dest != b.from)) tomove++;
	}
	ctx.log("Poultry: %s; %d egg(s) taken, %d young moved to a Growing coop, %d layer(s) traded into Breeding (%d planned), %d bird(s) moved (%d planned), %d processed (%d planned)",
		dry ? "plan only" : "done", eggsout, babiesmoved, traded, tradesplanned, moved, tomove, killed, toproc);
	List<String> lines = new ArrayList<>();
	if(dry) {
	    lines.add(String.format("🐔 **Poultry** (plan only): %d egg laying, %d breeding, %d growing coop(s). %d layer(s) would trade places with breeding hens, %d bird(s) would move, %d would be processed", nl, nb, ng, tradesplanned, tomove, toproc));
	} else {
	    lines.add(String.format("🐔 **Poultry**: %d egg%s stored, %d young moved to a Growing coop", eggsout, (eggsout == 1) ? "" : "s", babiesmoved));
	    if(traded > 0)
		lines.add(String.format("%d better layer(s) moved up to Breeding, the weaker breeding hens to Egg laying", traded));
	    if((moved > 0) || (killed > 0) || (toproc > 0))
		lines.add(String.format("%d better bird(s) moved up, %d %s", moved, mode.equals("leave") ? toproc : killed,
					mode.equals("leave") ? "left over (not processed: Leave them)" : (mode.equals("butcher") ? "butchered" : (mode.equals("drop") ? "killed and dropped" : "killed and stored whole"))));
	}
	for(int i = 0; i < Math.min(problems.size(), 6); i++)
	    lines.add("⚠ " + problems.get(i));
	if(dry || (eggsout > 0) || (babiesmoved > 0) || (traded > 0) || (moved > 0) || (killed > 0) || !problems.isEmpty())
	    Notify.post("poultry", lines);
    }
}
