package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.bot.Locator.Loc;
import java.util.*;
import java.util.function.*;

/*
 * mill dry=yes
 * Keeps the granary's flour at its set amounts (Mill). One run never waits for the mill:
 *  1. Mill still grinding: nothing is touched; a follow-up run is asked for.
 *  2. Mill holding finished flour: the Mill area's barrel is filled at the mill (a right-click while
 *     carried), carried to the granary and put into the slot naming that flour, else the first empty
 *     slot, until the mill is empty. The barrel goes back where it stood.
 *  3. Mill empty: the granary is read, and for the flour furthest below its amount that has seed in
 *     its queue, just the seed that is missing is taken from the queue barrel and put into the mill
 *     one stack at a time (50 seeds, 5 kg), rounded down. A follow-up run is asked for when that load
 *     should be ground.
 * A different grain never goes in while the mill holds anything: that would destroy its flour.
 */
public class MillBot extends Bot {
    /* Minutes before looking again at a mill found grinding, and how many follow-ups in a row may find it so. */
    static final int RETRY = 15, MAXTRIES = 8;

    private final List<String> notes = new ArrayList<>();
    private boolean granfull = false;

    /*
     * After a click: true once done() holds. It is waited for as long as the character walks, and for
     * 6 s more once it stands still: the mill and the granary answer a second or so after the click.
     */
    static boolean cue(BotContext ctx, java.util.function.BooleanSupplier done) {
	long at = System.currentTimeMillis(), still = -1;
	while(System.currentTimeMillis() < at + 120000) {
	    ctx.check();
	    if(done.getAsBoolean())
		return(true);
	    long now = System.currentTimeMillis();
	    if(ctx.moving())
		still = -1;
	    else if(still < 0)
		still = now;
	    else if(now - still >= 6000)
		break;
	    ctx.sleep(100);
	}
	return(done.getAsBoolean());
    }

    static class Slot {
	final Widget w;
	String label = "";
	Slot(Widget w) {this.w = w;}
	boolean empty() {return(label.isEmpty() || label.equalsIgnoreCase("Empty"));}
	double kg() {
	    java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9][0-9.,]*)\\s*kg").matcher(label);
	    if(!m.find())
		return(0);
	    try {
		return(Double.parseDouble(m.group(1).replace(",", "")));
	    } catch(NumberFormatException e) {
		return(0);
	    }
	}
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	int tries = 0;
	try {
	    tries = Integer.parseInt(arg(args, "tries", "0"));
	} catch(NumberFormatException e) {
	}
	if(ctx.holding())
	    ctx.putback();
	Areas.Area mill = role(ctx, Mill.ROLE), gran = role(ctx, Mill.GRANARY);
	if(mill == null)
	    throw(new IllegalStateException("No area with the Flour mill role. Draw one round the milling machine and its barrel (Bots > Areas)"));
	if(gran == null)
	    throw(new IllegalStateException("No area with the Granary role. Draw one round the granary and set its flour amounts (Bots > Areas)"));
	if(Mill.total(gran) == 0)
	    throw(new IllegalStateException(gran.name + " has no flour amounts set (its Granary settings)"));
	Area mt = ctx.arrive(mill);
	Gob m = millgob(ctx, mt);
	if(m == null)
	    throw(new IllegalStateException("No milling machine in " + mill.name));
	long mk = BotContext.marker(m);
	int fb = GameFacts.i("mark.mill.flour", 4), gb = GameFacts.i("mark.mill.grain", 3);
	ctx.log("Mill: the mill in %s shows state %d (%s)", mill.name, mk,
		((mk & gb) != 0) ? "grinding" : ((mk & fb) != 0) ? "flour ready" : "empty");
	if((mk < 0) || ((mk & gb) != 0)) {
	    /* Flour taken now would leave a part-full barrel and the rest behind. */
	    if(dry) {
		ctx.log("Mill: still grinding; a run would come back in %d minutes", RETRY);
		return;
	    }
	    if(tries >= MAXTRIES) {
		Notify.alert("mill-stuck", "The mill in %s was still grinding after %d follow-up runs; no more are set. Check it and run the Flour mill job again", mill.name, tries);
		notes.add("still grinding after " + tries + " follow-up runs: no more are set");
	    } else {
		followup(ctx, RETRY, tries + 1);
	    }
	    post(ctx);
	    return;
	}
	if((mk & fb) != 0) {
	    if(dry) {
		ctx.log("Mill: would carry the finished flour to %s by barrel", gran.name);
		return;
	    }
	    if(!carryflour(ctx, mill, gran)) {
		/* Flour left behind is come back for, unless the granary has no room for it. */
		if(!granfull) {
		    if(tries >= MAXTRIES) {
			Notify.alert("mill-stuck", "The flour in the mill in %s couldn't be carried to the granary in %d follow-up runs; no more are set. Check it and run the Flour mill job again", mill.name, tries);
			notes.add("the flour couldn't be carried in " + tries + " follow-up runs: no more are set");
		    } else {
			followup(ctx, RETRY, tries + 1);
		    }
		}
		post(ctx);
		return;
	    }
	}
	/* The mill is empty: what is missing, and which queue can give it. */
	Map<String, Double> have = readgranary(ctx, gran);
	if(have == null) {
	    notes.add("the granary in " + gran.name + " didn't open");
	    post(ctx);
	    return;
	}
	/* Flours short of their amount, furthest short first; the first whose queue holds seed is ground. */
	List<Object[]> cand = new ArrayList<>();
	for(Mill.Grain g : Mill.GRAINS) {
	    int want = Mill.amount(gran, g);
	    if(want == 0)
		continue;
	    double got = have.getOrDefault(g.key, 0.0), miss = (want * Mill.BARRELKG) - got;
	    int n = (int)Math.floor((miss + 0.001) / (Mill.STACK * Mill.KGPERSEED));
	    ctx.log("Mill: %s %.1f of %.0f kg%s", g.flour, got, want * Mill.BARRELKG, (n > 0) ? String.format(", %d seed stack(s) short", n) : "");
	    if(n <= 0)
		continue;
	    Areas.Area q = queue(ctx, g);
	    if(q == null) {
		notes.add(g.flour + " is short but no barrels Storage area with \"Feeds the mill\" holds " + g.key + " seed");
		continue;
	    }
	    cand.add(new Object[] {g, q, n});
	}
	cand.sort((x, y) -> ((Integer)y[2]) - ((Integer)x[2]));
	if(cand.isEmpty()) {
	    notes.add("every flour is at its amount, or its queue is missing: nothing to grind");
	    post(ctx);
	    return;
	}
	boolean loaded = false;
	for(Object[] c : cand) {
	    ctx.check();
	    Mill.Grain pick = (Mill.Grain)c[0];
	    Areas.Area from = (Areas.Area)c[1];
	    int stacks = (Integer)c[2];
	    if(!hasseed(ctx, from)) {
		notes.add("no " + pick.key + " seed in " + from.name + ": " + pick.flour + " waits");
		continue;
	    }
	    if(dry) {
		ctx.log("Mill: would put %d stack(s) of %s seed from %s into the mill (%.0f kg of %s)", stacks, pick.key, from.name, stacks * Mill.STACK * Mill.KGPERSEED, pick.flour);
		loaded = true;
		break;
	    }
	    int seeds = load(ctx, mill, from, pick, stacks);
	    if(seeds > 0) {
		double kg = seeds * Mill.KGPERSEED;
		notes.add(String.format("%d %s seeds into the mill for %.0f kg of %s", seeds, pick.key, kg, pick.flour));
		followup(ctx, (int)Math.ceil(kg / Mill.BARRELKG * Mill.MINPER100) + 5, 0);
		loaded = true;
		break;
	    }
	    notes.add("no " + pick.key + " seed could be taken from " + from.name);
	}
	if(dry) {
	    for(String n : notes)
		ctx.log("Mill: %s", n);
	    if(!loaded)
		ctx.log("Mill: no queue holds seed for a flour that is short: nothing to grind");
	    return;
	}
	post(ctx);
    }

    private void post(BotContext ctx) {
	for(String n : notes)
	    ctx.log("Mill: %s", n);
	if(!notes.isEmpty()) {
	    List<String> lines = new ArrayList<>(notes);
	    lines.set(0, "🌾 **Flour mill**: " + lines.get(0));
	    Notify.post("mill", lines);
	}
    }

    private static Areas.Area role(BotContext ctx, String role) {
	List<Areas.Area> c = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(role, null))
		c.add(a);
	}
	if(c.isEmpty())
	    return(null);
	Areas.Area n = ctx.areas.nearest(ctx.lc, c);
	return((n != null) ? n : c.get(0));
    }

    /* The queue area of grain g that has a barrel holding something, else any queue of g. */
    private static Areas.Area queue(BotContext ctx, Mill.Grain g) {
	for(Areas.Area a : ctx.areas.all()) {
	    if(Mill.feed(a) && (Mill.grainof(a) == g))
		return(a);
	}
	return(null);
    }

    /* Whether a barrel of queue area q holds anything. */
    private static boolean hasseed(BotContext ctx, Areas.Area q) {
	Area tiles = ctx.arrive(q);
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.waitfor(() -> Barrels.loaded(b), 2000);
	    if(Barrels.filled(b))
		return(true);
	}
	return(false);
    }

    private static Gob millgob(BotContext ctx, Area tiles) {
	Predicate<Gob> is = BotContext.named(GameFacts.s("obj.mill"));
	Gob m = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(is)));
	return((m != null) ? m : ctx.nearest(ctx.gobs(is)));
    }

    /* Granary window */

    private static void walk(Widget w, List<Widget> out) {
	for(Widget c = w.child; c != null; c = c.next) {
	    out.add(c);
	    walk(c, out);
	}
    }

    /* The slots of granary window w in order, each with the text beside it. */
    static List<Slot> slots(BotContext ctx, Window w) {
	List<Slot> ret = new ArrayList<>();
	synchronized(ctx.ui) {
	    List<Widget> all = new ArrayList<>();
	    walk(w, all);
	    Slot cur = null;
	    for(Widget c : all) {
		if(c.getClass().getSimpleName().equals("Grainslot")) {
		    cur = new Slot(c);
		    ret.add(cur);
		} else if((c instanceof Label) && (cur != null) && cur.label.isEmpty() && (((Label)c).texts != null)) {
		    cur.label = ((Label)c).texts.trim();
		}
	    }
	}
	return(ret);
    }

    private static Window granwnd(BotContext ctx) {
	synchronized(ctx.ui) {
	    for(Window w : ctx.gui.children(Window.class)) {
		if(GameFacts.s("win.granary").equals(w.cap) && w.visible() && !slots(ctx, w).isEmpty())
		    return(w);
	    }
	}
	return(null);
    }

    /* Right-clicks the granary (also with a barrel carried) and returns its window once every slot has its text. */
    static Window opengranary(BotContext ctx, Area tiles) {
	Gob g = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(GameFacts.s("obj.granary")))));
	if(g == null)
	    throw(new IllegalStateException("No granary in the Granary area"));
	for(int i = 0; i < 3; i++) {
	    ctx.check();
	    Window old = granwnd(ctx);
	    if(old != null)
		ctx.closewait(old);
	    if(!ctx.approach(g, 2 * MCache.tilesz.x))
		continue;
	    ctx.rclick(g);
	    if(!cue(ctx, () -> granwnd(ctx) != null))
		continue;
	    Window w = granwnd(ctx);
	    ctx.waitfor(() -> {
		    for(Slot s : slots(ctx, w)) {
			if(s.label.isEmpty())
			    return(false);
		    }
		    return(true);
		}, 3000);
	    return(w);
	}
	return(null);
    }

    /* Kilograms of each flour in the granary by grain key, or null if its window won't open. */
    private Map<String, Double> readgranary(BotContext ctx, Areas.Area gran) {
	Area tiles = ctx.arrive(gran);
	Window w = opengranary(ctx, tiles);
	if(w == null)
	    return(null);
	Map<String, Double> ret = new HashMap<>();
	for(Slot s : slots(ctx, w)) {
	    Mill.Grain g = Mill.flourin(s.label);
	    if(g != null)
		ret.merge(g.key, s.kg(), Double::sum);
	}
	ctx.closewait(w);
	return(ret);
    }

    /* Flour from the mill to the granary */

    /*
     * What the barrel with this id holds now, by its look; null if nothing. The object is looked up
     * each time: a carried barrel is a new object after a walk through a door, and the old one's look
     * never changes again.
     */
    private static String holds(BotContext ctx, long id) {
	Gob b = Animals.byid(ctx, id);
	return((b == null) ? null : Barrels.contents(b));
    }

    /* Carries every barrel of finished flour to the granary. False if the mill couldn't be emptied. */
    private boolean carryflour(BotContext ctx, Areas.Area mill, Areas.Area gran) {
	Area mt = ctx.arrive(mill);
	Gob b = null;
	for(Gob c : Barrels.inarea(ctx, mt)) {
	    ctx.waitfor(() -> Barrels.loaded(c), 2000);
	    if(!Barrels.filled(c)) {
		b = c;
		break;
	    }
	    /* Flour left in the barrel by a run that was cut short goes on first. */
	    if((Mill.flourin(Barrels.contents(c)) != null) && (b == null))
		b = c;
	}
	if(b == null) {
	    notes.add("no empty barrel in " + mill.name + " to carry the flour with; the flour stays in the mill");
	    return(false);
	}
	final long id = b.id;
	Loc was = ctx.lc.loc(b.rc);
	double ang = b.a;
	int fb = GameFacts.i("mark.mill.flour", 4);
	int trips = 0;
	double moved = 0;
	boolean ok = true;
	if(!Swill.lift(ctx, b)) {
	    notes.add("couldn't lift the barrel in " + mill.name);
	    return(false);
	}
	/* Whether the carried barrel holds flour is kept here: its look can lag behind a pour into the granary. */
	boolean full = Barrels.filled(b);
	try {
	    while(true) {
		ctx.check();
		Gob cb = Animals.byid(ctx, id);
		if((cb == null) || !BotContext.carried(cb))
		    throw(new IllegalStateException("The flour barrel is no longer carried"));
		if(!full) {
		    Gob m = millgob(ctx, ctx.arrive(mill));
		    if((m == null) || ((BotContext.marker(m) & fb) == 0))
			break;
		    if(!ctx.approach(m, 2 * MCache.tilesz.x)) {
			notes.add("couldn't get to the mill with the barrel");
			ok = false;
			break;
		    }
		    ctx.rclick(m);
		    final Gob fm = m;
		    final long mk0 = BotContext.marker(m);
		    if(!cue(ctx, () -> (Mill.flourin(holds(ctx, id)) != null) || (BotContext.marker(fm) != mk0))) {
			notes.add("the mill gave the barrel nothing");
			ok = false;
			break;
		    }
		    ctx.waitfor(() -> Mill.flourin(holds(ctx, id)) != null, 3000);
		    full = true;
		}
		Mill.Grain g = Mill.flourin(holds(ctx, id));
		if(g == null) {
		    notes.add("the barrel holds " + holds(ctx, id) + ", not a flour; it isn't put in the granary");
		    ok = false;
		    break;
		}
		Area gt = ctx.arrive(gran);
		Window w = opengranary(ctx, gt);
		if(w == null) {
		    notes.add("the granary in " + gran.name + " didn't open");
		    ok = false;
		    break;
		}
		/* Read with the barrel in hand, right before pouring: the slot naming this flour, else the first empty one. */
		Slot to = null;
		double before = 0;
		for(Slot s : slots(ctx, w)) {
		    if(Mill.flourin(s.label) == g) {
			to = s;
			before = s.kg();
			break;
		    }
		}
		if(to == null) {
		    for(Slot s : slots(ctx, w)) {
			if(s.empty()) {
			    to = s;
			    break;
			}
		    }
		}
		if(to == null) {
		    notes.add("no slot of the granary holds " + g.flour + " and none is empty");
		    ctx.closewait(w);
		    ok = false;
		    break;
		}
		final Slot fto = to;
		synchronized(ctx.ui) {fto.w.wdgmsg("put");}
		/* The slot's amount rising is the sign that the flour went in; the barrel's look may follow later. */
		final double fbefore = before;
		final Window fw = w;
		final Mill.Grain fg = g;
		ctx.waitfor(() -> {
			if(holds(ctx, id) == null)
			    return(true);
			for(Slot s : slots(ctx, fw)) {
			    if((Mill.flourin(s.label) == fg) && (s.kg() > fbefore + 0.001))
				return(true);
			}
			return(false);
		    }, 8000);
		double after = 0;
		for(Slot s : slots(ctx, w)) {
		    if(Mill.flourin(s.label) == g)
			after = Math.max(after, s.kg());
		}
		boolean poured = (after > before + 0.001) || (holds(ctx, id) == null);
		ctx.closewait(w);
		if(after > before)
		    moved += after - before;
		if(!poured) {
		    notes.add("the granary took no more " + g.flour + " (it holds " + Mill.TOTAL + " barrels in all); the rest stays in the barrel");
		    granfull = true;
		    Notify.alert("mill-granary-full", "The granary in %s took no more %s. Lower the flour amounts or make room; the Flour mill job stopped", gran.name, g.flour);
		    ok = false;
		    break;
		}
		trips++;
		full = false;
		ctx.log("Mill: a barrel of %s put into the granary (%.1f kg there now)", g.flour, after);
	    }
	} finally {
	    ctx.arrive(mill);
	    Gob back = Animals.byid(ctx, id);
	    if((back != null) && BotContext.carried(back)) {
		Coord2d at = ctx.lc.resolve(was);
		if((at == null) || !Swill.putdown(ctx, back, at, ang)) {
		    ctx.log("Mill: couldn't put the barrel back where it stood; setting it down here");
		    LiftDump.downhere(ctx, id);
		}
	    }
	}
	if(trips > 0)
	    notes.add(String.format("%d barrel%s of flour carried to the granary (%.0f kg)", trips, (trips == 1) ? "" : "s", moved));
	return(ok);
    }

    /* Seed into the mill */

    /* Puts up to stacks seed stacks of g from queue area q into the mill. Returns the seeds that went in. */
    private int load(BotContext ctx, Areas.Area mill, Areas.Area q, Mill.Grain g, int stacks) {
	int need = stacks * Mill.STACK, in = 0;
	Predicate<WItem> seed = w -> {
	    String nm = BotContext.itemname(w);
	    return((nm != null) && q.puts(nm));
	};
	/* Seed carried before this isn't the queue's. */
	Set<WItem> mine = Collections.newSetFromMap(new IdentityHashMap<>());
	mine.addAll(ctx.items(ctx.maininv()));
	Predicate<WItem> fresh = w -> seed.test(w) && !mine.contains(w);
	int fb = GameFacts.i("mark.mill.flour", 4);
	boolean more = true;
	while(more && (in < need)) {
	    ctx.check();
	    Area qt = ctx.arrive(q);
	    int free = ctx.freeslots(ctx.maininv());
	    if(free == 0) {
		notes.add("the inventory is full: no seed could be carried to the mill");
		break;
	    }
	    int ask = Math.min((need - in) / Mill.STACK, free) * Mill.STACK;
	    if(ask <= 0)
		break;
	    int got = Barrels.take(ctx, qt, fresh, ask);
	    if(got <= 0)
		break;
	    if(got < ask)
		more = false;
	    Gob m = millgob(ctx, ctx.arrive(mill));
	    /* Flour appearing in the meantime is this grain's own; anything else was ruled out before loading. */
	    boolean go = (m != null) && !(((BotContext.marker(m) & fb) != 0) && (in == 0));
	    if(!go) {
		notes.add("the mill holds flour again; no seed was put in");
		more = false;
	    }
	    for(WItem w : go ? new ArrayList<>(ctx.items(ctx.maininv())) : Collections.<WItem>emptyList()) {
		ctx.check();
		if(!fresh.test(w))
		    continue;
		int u = Math.max(1, BotContext.units(w));
		if(in + u > need)
		    continue;
		if(!ctx.approach(m, 2 * MCache.tilesz.x))
		    break;
		ctx.take(w);
		if(!ctx.waitfor(ctx::holding, 3000))
		    continue;
		ctx.itemactgob(m, 0);
		if(!cue(ctx, () -> !ctx.holding())) {
		    ctx.putback();
		    notes.add("the mill took no more seed");
		    more = false;
		    break;
		}
		in += u;
	    }
	    /* What didn't go in returns to its queue. */
	    if(Inv.units(ctx, fresh) > 0) {
		Area back = ctx.arrive(q);
		Barrels.put(ctx, back, fresh);
		if(Inv.units(ctx, fresh) > 0)
		    more = false;
	    }
	}
	ctx.log("Mill: %d of %d %s seeds went into the mill", in, need, g.key);
	return(in);
    }

    /* Asks for another "mill" run in mins minutes: a one-time Scheduler run when this one was scheduled, else the bot menu's schedule. */
    private void followup(BotContext ctx, int mins, int tries) {
	Map<String, String> vals = new LinkedHashMap<>();
	if(tries > 0)
	    vals.put("tries", Integer.toString(tries));
	String job = BotParams.job("mill", vals);
	long now = System.currentTimeMillis();
	String when = new java.text.SimpleDateFormat("HH:mm").format(new Date(now + mins * 60000L));
	if(!Notify.RUN.isEmpty()) {
	    try {
		java.nio.file.Path f = Store.dir().resolve(FarmBot.RECHECKREQ);
		String ln = String.join("\t", Notify.RUN, Integer.toString(mins), "mill", "Flour mill", job) + "\n";
		java.nio.file.Files.write(f, ln.getBytes(java.nio.charset.StandardCharsets.UTF_8),
					  java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		notes.add("next mill run asked of the Scheduler for " + when);
	    } catch(java.io.IOException e) {
		notes.add("couldn't ask the Scheduler for the next mill run (" + e.getMessage() + "): run mill at " + when);
	    }
	} else {
	    ctx.mgr().scheduler.once(now + mins * 60000L, job, "mill");
	    notes.add("next mill run set for " + when + " in the bot menu's schedule (the client must stay on)");
	}
    }
}
