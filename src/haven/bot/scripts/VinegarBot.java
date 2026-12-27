package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.bot.Locator.Loc;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

/*
 * vinegar dry=yes
 * Grape juice kept in a bucket turns to vinegar. The buckets lie in the containers of the areas with
 * the Vinegar fermentation role. Each run opens those containers and reads every bucket. Buckets of
 * vinegar are poured into the barrels of the liquids Storage areas holding Vinegar: a barrel with room
 * (fullest first) is carried over and set down, each bucket is taken on the cursor, used on the barrel,
 * and laid back where it was. Buckets holding anything else are left alone and their litres count as
 * vinegar on its way. Then, for every 10 l of room the vinegar barrels have beyond what is on its way,
 * an empty bucket is filled from a grape juice barrel carried over the same way (the least full one
 * with 10 l or more first) and laid back to age.
 * A filled bucket can't lie in the character's inventory, so between the barrel and the container it
 * is worn in a hand; both hands are emptied into the belt first.
 */
public class VinegarBot extends Bot {
    public static final String ROLE = "vinegarferm";
    static final double BARREL_L = 100;
    static final Pattern LIT = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*l of ");

    static class Bar {
	final Areas.Area area;
	final long id;
	final Loc at;
	final double a;
	double l;
	Bar(Areas.Area area, Gob g, Loc at, double l) {this.area = area; this.id = g.id; this.at = at; this.a = g.a; this.l = l;}
    }

    /* One container of buckets: how many are empty, the litres of each bucket of vinegar, and what is still aging. */
    static class Cab {
	final Areas.Area area;
	final long id;
	int empty = 0, agingn = 0;
	double aging = 0;
	final List<Double> vin = new ArrayList<>();
	Cab(Areas.Area area, long id) {this.area = area; this.id = id;}
    }

    private final List<Cab> cabs = new ArrayList<>();
    private final List<Bar> vbars = new ArrayList<>(), jbars = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private double bucketl;
    private Bar cur = null;
    private Coord2d spot = null;
    private boolean stuck = false;
    private int poured = 0, filled = 0;
    private double pouredl = 0, filledl = 0;

    private static String letters(String s) {
	return((s == null) ? "" : s.toLowerCase().replaceAll("[^a-z]", ""));
    }

    private static boolean isjuice(String s) {return(letters(s).contains("grapejuice"));}
    private static boolean isvin(String s) {return(letters(s).contains("vinegar"));}

    private static String res(GItem it) {
	try {
	    return(it.resource().name.replace("/small/", "/"));
	} catch(Loading l) {
	    return(null);
	}
    }

    static boolean isbucket(String r) {
	String b = GameFacts.s("item.bucket");
	if(r == null)
	    return(false);
	r = r.replace("/small/", "/");
	return(r.equals(b) || r.startsWith(b + "-"));
    }

    static boolean isempty(String r) {
	return((r != null) && r.replace("/small/", "/").equals(GameFacts.s("item.bucket")));
    }

    static boolean isvinbucket(String r) {
	return((r != null) && r.replace("/small/", "/").equals(GameFacts.s("item.bucket.vinegar")));
    }

    /* Litres in a bucket from the texts of its info ("8.40 l of Grapejuice"); -1 when it names none. */
    private static double litres(GItem it) {
	for(String t : Inv.texts(it)) {
	    Matcher m = LIT.matcher(t);
	    if(m.find())
		return(Double.parseDouble(m.group(1).replace(',', '.')));
	}
	return(-1);
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	bucketl = GameFacts.d("num.bucket.litres");
	if(ctx.holding())
	    ctx.putback();
	List<Areas.Area> ferms = new ArrayList<>(), vstores = new ArrayList<>(), jstores = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(ROLE, null))
		ferms.add(a);
	    if(Areas.KLIQ.equals(Areas.storagekind(a))) {
		if(isvin(Areas.liquid(a)))
		    vstores.add(a);
		else if(isjuice(Areas.liquid(a)))
		    jstores.add(a);
	    }
	}
	if(ferms.isEmpty())
	    throw(new IllegalStateException("No area with the Vinegar fermentation role. Draw one round the containers the buckets are kept in (Bots > Areas)"));
	if(vstores.isEmpty())
	    throw(new IllegalStateException("No liquids Storage area holds Vinegar (its \"Holds\" setting)"));
	for(Areas.Area f : ferms)
	    scan(ctx, f);
	int empties = 0, vinn = 0, agingn = 0;
	double vinl = 0, agingl = 0;
	for(Cab c : cabs) {
	    empties += c.empty;
	    vinn += c.vin.size();
	    agingn += c.agingn;
	    agingl += c.aging;
	    for(double l : c.vin)
		vinl += l;
	}
	ctx.log("Vinegar: buckets in %s: %d of vinegar (%.1f l), %d still aging (%.1f l), %d empty", names(ferms), vinn, vinl, agingn, agingl, empties);
	if(empties + vinn + agingn == 0) {
	    ctx.log("Vinegar: no buckets in the containers there; nothing to do");
	    return;
	}
	findbarrels(ctx, vstores, vbars, VinegarBot::isvin, 0.05);
	vbars.sort((x, y) -> Double.compare(y.l, x.l));
	double room = 0;
	for(Bar b : vbars)
	    room += BARREL_L - b.l;
	/* Vinegar poured now and juice aging both end up in the barrels: only room beyond them is filled for. */
	int want = (int)Math.floor((room - vinl - agingl + 0.001) / bucketl);
	want = Math.max(0, Math.min(want, empties));
	ctx.log("Vinegar: the vinegar barrels have room for %.1f l; %.1f l is on its way; room for %d more bucket(s) of juice", room, vinl + agingl, Math.max(0, (int)Math.floor((room - vinl - agingl + 0.001) / bucketl)));
	if(want > 0) {
	    if(jstores.isEmpty()) {
		notes.add("no liquids Storage area holds Grapejuice, so no bucket was filled");
		want = 0;
	    } else {
		findbarrels(ctx, jstores, jbars, VinegarBot::isjuice, -1);
		jbars.removeIf(b -> b.l < bucketl - 0.001);
		jbars.sort((x, y) -> Double.compare(x.l, y.l));
		int cap = 0;
		for(Bar b : jbars)
		    cap += (int)Math.floor((b.l + 0.001) / bucketl);
		if(cap < want) {
		    notes.add(String.format("grape juice for %d bucket(s) only (%d wanted): no other juice barrel holds a whole %.0f l", cap, want, bucketl));
		    want = cap;
		}
	    }
	}
	if(dry) {
	    ctx.log("Vinegar: plan only; would pour %d bucket(s) of vinegar into the barrels and fill %d empty bucket(s) with juice", (room > 0.05) ? vinn : 0, want);
	    for(String n : notes)
		ctx.log("Vinegar: %s", n);
	    return;
	}
	if(((vinn > 0) && !vbars.isEmpty()) || (want > 0)) {
	    String err = EquipSets.freehands(ctx);
	    if(err != null)
		throw(new IllegalStateException("The hands couldn't be emptied for the buckets: " + err));
	    try {
		for(Areas.Area f : ferms) {
		    if(!stuck)
			pour(ctx, f);
		}
		int left = want;
		for(Areas.Area f : ferms) {
		    if(!stuck && (left > 0))
			left = fill(ctx, f, left);
		}
	    } finally {
		if(cur != null)
		    putback(ctx);
	    }
	    if(EquipSets.inhand(ctx, VinegarBot::isbucket) != null)
		notes.add("a bucket is still in the character's hand");
	}
	int waiting = 0;
	for(Cab c : cabs)
	    waiting += c.vin.size();
	if(waiting > 0)
	    notes.add(waiting + " bucket(s) of vinegar wait in " + names(ferms) + ": the vinegar barrels have no room for them");
	ctx.log("Vinegar: done; %d bucket(s) of vinegar poured (%.1f l), %d bucket(s) filled with juice (%.1f l)", poured, pouredl, filled, filledl);
	for(String n : notes)
	    ctx.log("Vinegar: %s", n);
	if((poured > 0) || (filled > 0) || !notes.isEmpty()) {
	    List<String> lines = new ArrayList<>();
	    lines.add(String.format("🧪 **Vinegar**: %d bucket%s poured into the barrels (%.1f l), %d bucket%s of juice set to age (%.1f l)", poured, (poured == 1) ? "" : "s", pouredl, filled, (filled == 1) ? "" : "s", filledl));
	    lines.addAll(notes);
	    Notify.post("vinegar", lines);
	}
    }

    private static String names(List<Areas.Area> as) {
	List<String> n = new ArrayList<>();
	for(Areas.Area a : as)
	    n.add(a.name);
	return(String.join(", ", n));
    }

    private Inventory open(BotContext ctx, Gob c) {
	if((c == null) || !ctx.approach(c, 1.5 * MCache.tilesz.x))
	    return(null);
	Inventory inv = ctx.opencontainer(c, 5000);
	if(inv != null)
	    Storing.waitloaded(ctx, inv);
	return(inv);
    }

    private static List<WItem> buckets(BotContext ctx, Inventory inv) {
	List<WItem> ret = new ArrayList<>();
	for(WItem w : ctx.items(inv)) {
	    if(isbucket(res(w.item)))
		ret.add(w);
	}
	return(ret);
    }

    /* Opens every container of a fermentation area and counts its buckets. */
    private void scan(BotContext ctx, Areas.Area f) {
	Area tiles = ctx.arrive(f);
	for(Gob g : Tools.containers(ctx, tiles)) {
	    ctx.check();
	    Inventory inv = open(ctx, g);
	    if(inv == null) {
		ctx.log("Vinegar: a container in %s didn't open; passed over", f.name);
		continue;
	    }
	    /* A filled bucket names its litres once its info has come. */
	    ctx.waitfor(() -> {
		    for(WItem w : ctx.items(inv)) {
			String r = res(w.item);
			if(r == null)
			    return(false);
			if(isbucket(r) && !isempty(r) && (litres(w.item) < 0))
			    return(false);
		    }
		    return(true);
		}, 2000);
	    Cab c = new Cab(f, g.id);
	    for(WItem w : buckets(ctx, inv)) {
		String r = res(w.item);
		if(isempty(r)) {
		    c.empty++;
		    continue;
		}
		double l = litres(w.item);
		if(l < 0)
		    l = bucketl;
		if(isvinbucket(r)) {
		    c.vin.add(l);
		} else {
		    c.agingn++;
		    c.aging += l;
		}
	    }
	    ctx.closewait(inv);
	    if(c.empty + c.vin.size() + c.agingn > 0)
		cabs.add(c);
	}
    }

    /*
     * The barrels of the liquids areas holding what is takes. With minroom at 0 or more: empty barrels and
     * those with that much room. Below 0: only barrels with some of the liquid in them.
     */
    private void findbarrels(BotContext ctx, List<Areas.Area> stores, List<Bar> out, Predicate<String> is, double minroom) {
	for(Areas.Area s : stores) {
	    ctx.check();
	    Area tiles;
	    try {
		tiles = ctx.arrive(s);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(RuntimeException e) {
		ctx.log("Vinegar: can't reach %s: %s", s.name, e.getMessage());
		continue;
	    }
	    for(Gob b : Barrels.inarea(ctx, tiles)) {
		ctx.waitfor(() -> Barrels.loaded(b), 2000);
		double l = 0;
		if(Barrels.filled(b)) {
		    if(!is.test(Barrels.contents(b))) {
			ctx.log("Vinegar: a barrel in %s holds %s; passed over", s.name, Barrels.contents(b));
			continue;
		    }
		    l = HubFill.readbarrel(ctx, b);
		    if(l < 0)
			continue;
		}
		if((minroom >= 0) ? (BARREL_L - l < minroom) : (l <= 0))
		    continue;
		out.add(new Bar(s, b, ctx.lc.loc(b.rc), l));
	    }
	}
    }

    private static List<Cab> of(List<Cab> all, Areas.Area f) {
	List<Cab> ret = new ArrayList<>();
	for(Cab c : all) {
	    if(c.area == f)
		ret.add(c);
	}
	return(ret);
    }

    /* Pours the vinegar buckets of one fermentation area into vinegar barrels brought there one at a time. */
    private void pour(BotContext ctx, Areas.Area f) {
	List<Cab> mine = of(cabs, f);
	Set<Bar> tried = new HashSet<>();
	while(!stuck) {
	    ctx.check();
	    double min = Double.MAX_VALUE;
	    Cab first = null;
	    for(Cab c : mine) {
		for(double l : c.vin) {
		    if(l < min) {
			min = l;
			first = c;
		    }
		}
	    }
	    if(first == null)
		return;
	    Bar b = null;
	    for(Bar x : vbars) {
		if(!tried.contains(x) && (BARREL_L - x.l >= min - 0.001)) {
		    b = x;
		    break;
		}
	    }
	    if(b == null)
		return;
	    tried.add(b);
	    if(!carry(ctx, b, f, first.id))
		continue;
	    for(Cab c : mine) {
		while(!stuck && !c.vin.isEmpty()) {
		    double l = shuttle(ctx, c, true);
		    if(l <= 0)
			break;
		    cur.l += l;
		    poured++;
		    pouredl += l;
		    c.empty++;
		    ctx.log("Vinegar: %.1f l of vinegar poured; the barrel holds %.1f l", l, cur.l);
		}
	    }
	    putback(ctx);
	}
    }

    /* Fills up to left empty buckets of one fermentation area from juice barrels brought there. Returns what is left to fill. */
    private int fill(BotContext ctx, Areas.Area f, int left) {
	List<Cab> mine = of(cabs, f);
	while(!stuck && (left > 0)) {
	    ctx.check();
	    Cab first = null;
	    for(Cab c : mine) {
		if(c.empty > 0) {
		    first = c;
		    break;
		}
	    }
	    if((first == null) || jbars.isEmpty())
		return(left);
	    Bar b = jbars.remove(0);
	    if(!carry(ctx, b, f, first.id))
		continue;
	    for(Cab c : mine) {
		while(!stuck && (left > 0) && (c.empty > 0) && (cur.l >= bucketl - 0.001)) {
		    double l = shuttle(ctx, c, false);
		    if(l <= 0)
			break;
		    cur.l -= l;
		    c.empty--;
		    c.agingn++;
		    c.aging += l;
		    left--;
		    filled++;
		    filledl += l;
		    ctx.log("Vinegar: a bucket filled with %.1f l of juice and laid back to age; %.1f l left in the barrel", l, Math.max(0, cur.l));
		}
	    }
	    putback(ctx);
	}
	return(left);
    }

    private static String heldres(BotContext ctx) {
	WItem v = ctx.gui.vhand;
	return((v == null) ? null : res(v.item));
    }

    /* Waits for the item on the cursor to become one ok takes. Walking there counts as on its way; standing still 4 s unchanged doesn't. */
    private boolean waitheld(BotContext ctx, Predicate<String> ok) {
	Coord2d last = ctx.mypos();
	long still = System.currentTimeMillis();
	while(true) {
	    ctx.check();
	    String r = heldres(ctx);
	    if((r != null) && ok.test(r))
		return(true);
	    ctx.sleep(150);
	    Coord2d me = ctx.mypos();
	    long now = System.currentTimeMillis();
	    if((me != null) && ((last == null) || (me.dist(last) > 0.5))) {
		last = me;
		still = now;
	    }
	    if(now - still > 4000)
		return(false);
	}
    }

    /*
     * One bucket of the container (of vinegar to pour, else an empty one to fill) is taken on the cursor,
     * used on the barrel standing by, worn in a hand for the walk back and laid where it was.
     * Returns the litres moved; 0 when no bucket there can be used; -1 when it went wrong (the job stops).
     */
    private double shuttle(BotContext ctx, Cab c, boolean pouring) {
	Gob cg = Animals.byid(ctx, c.id);
	Inventory inv = open(ctx, cg);
	if(inv == null) {
	    notes.add("a container in " + c.area.name + " didn't open again");
	    stuck = true;
	    return(-1);
	}
	WItem pick = null;
	double l = 0;
	for(WItem w : buckets(ctx, inv)) {
	    String r = res(w.item);
	    if(pouring) {
		if(!isvinbucket(r))
		    continue;
		double wl = litres(w.item);
		if(wl < 0)
		    wl = bucketl;
		if(wl > BARREL_L - cur.l + 0.001)
		    continue;
		pick = w;
		l = wl;
		break;
	    } else if(isempty(r)) {
		pick = w;
		break;
	    }
	}
	if(pick == null) {
	    ctx.closewait(inv);
	    return(0);
	}
	if(pouring)
	    c.vin.remove(Double.valueOf(nearest(c.vin, l)));
	Coord slot = pick.c.sub(1, 1).div(Inventory.sqsz);
	ctx.take(pick);
	if(!ctx.waitfor(ctx::holding, 3000)) {
	    notes.add("a bucket couldn't be picked up in " + c.area.name);
	    stuck = true;
	    ctx.closewait(inv);
	    return(-1);
	}
	Gob b = Animals.byid(ctx, cur.id);
	if(b == null)
	    throw(new IllegalStateException("The barrel set down in " + c.area.name + " is gone"));
	ctx.itemactgob(b, 0);
	boolean ok = waitheld(ctx, pouring ? VinegarBot::isempty : (r -> isbucket(r) && !isempty(r)));
	if(ok && !pouring) {
	    ctx.waitfor(() -> {
		    WItem v = ctx.gui.vhand;
		    return((v != null) && (litres(v.item) >= 0));
		}, 2000);
	    WItem v = ctx.gui.vhand;
	    l = (v == null) ? -1 : litres(v.item);
	    if(l < 0)
		l = bucketl;
	}
	if(!ok) {
	    notes.add(pouring ? "the vinegar barrel didn't take a bucket's vinegar; the job stopped" : "a bucket took no juice from the barrel; the job stopped");
	    stuck = true;
	    if(pouring)
		c.vin.add(l);
	}
	if(!layback(ctx, c, cg, slot)) {
	    stuck = true;
	    return(-1);
	}
	return(ok ? l : -1);
    }

    private static double nearest(List<Double> ls, double l) {
	double best = l, bd = Double.MAX_VALUE;
	for(double x : ls) {
	    if(Math.abs(x - l) < bd) {
		bd = Math.abs(x - l);
		best = x;
	    }
	}
	return(best);
    }

    /* The bucket on the cursor goes into a hand, the container is opened and the bucket laid in its square. */
    private boolean layback(BotContext ctx, Cab c, Gob cg, Coord slot) {
	Equipory equ = EquipSets.own(ctx.gui);
	if(equ == null) {
	    notes.add("the equipment isn't loaded; a bucket is left on the cursor");
	    return(false);
	}
	ctx.touch();
	synchronized(ctx.ui) {equ.wdgmsg("drop", EquipSets.HANDS[0]);}
	if(!ctx.waitfor(() -> !ctx.holding() && (EquipSets.inhand(ctx, VinegarBot::isbucket) != null), 3000)) {
	    notes.add("the bucket couldn't be put in a hand; it is left on the cursor");
	    return(false);
	}
	Inventory inv = open(ctx, cg);
	if(inv == null) {
	    notes.add("a container in " + c.area.name + " didn't open again; a bucket is left in the character's hand");
	    return(false);
	}
	GItem g = EquipSets.inhand(ctx, VinegarBot::isbucket);
	if(g == null) {
	    ctx.closewait(inv);
	    return(false);
	}
	ctx.take(g);
	if(!ctx.waitfor(ctx::holding, 3000)) {
	    notes.add("the bucket couldn't be taken out of the hand");
	    ctx.closewait(inv);
	    return(false);
	}
	ctx.putheld(inv, slot);
	boolean in = ctx.waitfor(() -> !ctx.holding(), 3000);
	if(!in) {
	    /* Its square taken meanwhile: any free place its size. */
	    Coord fs = ctx.fitslot(inv, Coord.of(2, 2));
	    if(fs != null) {
		ctx.putheld(inv, fs);
		in = ctx.waitfor(() -> !ctx.holding(), 3000);
	    }
	}
	if(!in)
	    notes.add("a bucket couldn't be laid back in its container in " + c.area.name + "; it is left on the cursor");
	ctx.closewait(inv);
	return(in);
    }

    /* Lifts barrel b, carries it to the fermentation area and sets it down by the container. */
    private boolean carry(BotContext ctx, Bar b, Areas.Area to, long cabid) {
	ctx.arrive(b.area);
	Gob g = Animals.byid(ctx, b.id);
	if((g == null) || !Swill.lift(ctx, g)) {
	    ctx.log("Vinegar: couldn't lift a barrel in %s; trying the next", b.area.name);
	    return(false);
	}
	cur = b;
	ctx.log("Vinegar: carrying a barrel from %s (%.1f l in it) to %s", b.area.name, b.l, to.name);
	Area tiles = ctx.arrive(to);
	Gob cab = Animals.byid(ctx, cabid);
	spot = freespot(ctx, tiles, (cab != null) ? cab.rc : ctx.mypos());
	setdown(ctx);
	return(true);
    }

    /* A tile of the area with nothing on it, two tiles or more from near and nearest to it. */
    private Coord2d freespot(BotContext ctx, Area tiles, Coord2d near) {
	if(near == null)
	    return(null);
	Gob me = ctx.player();
	List<Gob> all = ctx.gobs(g -> (g.id != cur.id) && ((me == null) || (g.id != me.id)));
	Coord2d best = null;
	double bd = Double.MAX_VALUE;
	for(Coord tc : tiles) {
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
	return(best);
    }

    private void setdown(BotContext ctx) {
	Gob g = Animals.byid(ctx, cur.id);
	if((g == null) || !BotContext.carried(g))
	    return;
	if((spot == null) || !Swill.putdown(ctx, g, spot, cur.a)) {
	    LiftDump.downhere(ctx, cur.id);
	    spot = null;
	}
	Gob d = Animals.byid(ctx, cur.id);
	if((d != null) && BotContext.carried(d))
	    throw(new IllegalStateException("The barrel couldn't be set down by the buckets"));
    }

    /* Carries the barrel standing by the buckets back to where it stood in its storage area. */
    private void putback(BotContext ctx) {
	Bar b = cur;
	if(b == null)
	    return;
	if(ctx.holding())
	    ctx.putback();
	Gob g = Animals.byid(ctx, b.id);
	if((g != null) && !BotContext.carried(g) && !Swill.lift(ctx, g)) {
	    cur = null;
	    notes.add("couldn't lift the barrel set down by the buckets; it stays there");
	    return;
	}
	cur = null;
	ctx.arrive(b.area);
	g = Animals.byid(ctx, b.id);
	if((g == null) || !BotContext.carried(g))
	    return;
	Coord2d at = ctx.lc.resolve(b.at);
	if((at == null) || !Swill.putdown(ctx, g, at, b.a)) {
	    ctx.log("Vinegar: couldn't put the barrel back where it stood in %s; setting it down here", b.area.name);
	    LiftDump.downhere(ctx, b.id);
	}
	ctx.log("Vinegar: barrel back in %s with %.1f l", b.area.name, Math.max(0, b.l));
    }
}
