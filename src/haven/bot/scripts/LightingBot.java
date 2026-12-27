package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * lighting relight=yes dry=no
 * Brazier refill: goes round every Lighting area and makes sure each brazier is full of coal. A brazier
 * holds 8 coal and takes less the less it has burned, so 8 are carried to each and what it doesn't take
 * goes back to where the coal came from. Coal comes from coal stockpiles standing in the Lighting area
 * itself, else from the areas listing Coal under Take, then Put. A brazier found out is lit again with a
 * firebrand (2 branches) unless relight=no. Meant as one step of a daily scenario.
 *
 * The fire helpers here are shared with the Garden pots job.
 */
public class LightingBot extends Bot {
    static final String COAL = "gfx/invobjs/coal", BRANCH = GameFacts.s("item.branch");
    static final int ALL = UI.MOD_SHIFT | UI.MOD_CTRL;

    private final List<String> notes = new ArrayList<>();

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	boolean relight = !arg(args, "relight", "yes").toLowerCase().startsWith("n");
	if(ctx.holding())
	    ctx.putback();
	List<Areas.Area> todo = areas(ctx, Pottery.LIGHTING);
	if(todo.isEmpty())
	    throw(new IllegalStateException("No area with the Lighting role. Draw one round a brazier and its torch post (Bots > Areas)"));
	int full = 0, added = 0, lit = 0, out = 0, seen = 0;
	while(!todo.isEmpty()) {
	    ctx.check();
	    Areas.Area la = ctx.areas.nearest(ctx.lc, todo);
	    todo.remove(la);
	    Area tiles = ctx.arrive(la);
	    List<Gob> bs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Pottery.BRAZIER)));
	    if(bs.isEmpty()) {
		notes.add("no brazier in " + la.name);
		continue;
	    }
	    Areas.Area[] src = {null};
	    for(Gob b : bs) {
		ctx.check();
		seen++;
		boolean was = burning(b);
		ctx.log("Lighting: the brazier in %s shows state %d (%s)", la.name, BotContext.marker(b), was ? "burning" : (BotContext.marker(b) > 0) ? "coal, not lit" : "empty");
		if(dry) {
		    ctx.log("Lighting: would add coal until it takes no more%s", (!was && relight) ? " and light it with a firebrand" : "");
		    continue;
		}
		int n = fill(ctx, la, tiles, b, src, notes);
		if(n > 0)
		    added += n;
		else if(n == 0)
		    full++;
		if(!burning(b)) {
		    if(relight && (BotContext.marker(b) > 0) && relight(ctx, la, tiles, b, notes))
			lit++;
		    else
			out++;
		}
	    }
	    if(!dry)
		giveback(ctx, la, tiles, src[0], w -> coal(BotContext.itemname(w)), notes);
	}
	if(dry)
	    return;
	String sum = String.format("%d brazier%s checked: %d coal added", seen, (seen == 1) ? "" : "s", added);
	if(full > 0)
	    sum += ", " + full + " already full";
	if(lit > 0)
	    sum += ", " + lit + " lit again";
	if(out > 0) {
	    sum += ", " + out + " still OUT";
	    Notify.alert("brazier-out", "%d brazier%s could not be kept burning. Check the coal and branches near the Lighting areas", out, (out == 1) ? "" : "s");
	}
	notes.add(0, sum);
	for(String n : notes)
	    ctx.log("Lighting: %s", n);
	List<String> lines = new ArrayList<>(notes);
	lines.set(0, "🔥 **Brazier refill**: " + lines.get(0));
	Notify.post("lighting", lines);
    }

    /* Shared helpers */

    static boolean coal(String nm) {
	return((nm != null) && nm.toLowerCase().endsWith("/coal"));
    }

    static boolean branch(String nm) {
	return((nm != null) && nm.equalsIgnoreCase(BRANCH));
    }

    /* Every area with the role. */
    static List<Areas.Area> areas(BotContext ctx, String role) {
	List<Areas.Area> ret = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(role, null))
		ret.add(a);
	}
	return(ret);
    }

    static Areas.Area nearest(BotContext ctx, String role) {
	List<Areas.Area> c = areas(ctx, role);
	if(c.isEmpty())
	    return(null);
	Areas.Area n = ctx.areas.nearest(ctx.lc, c);
	return((n != null) ? n : c.get(0));
    }

    /* Does g show an overlay whose name has part in it? */
    static boolean overlay(Gob g, String part) {
	synchronized(g) {
	    for(Gob.Overlay ol : g.ols) {
		try {
		    if((ol.spr != null) && (ol.spr.res != null) && ol.spr.res.name.contains(part))
			return(true);
		} catch(RuntimeException e) {
		}
	    }
	}
	return(false);
    }

    /* A brazier's flame: its overlay, or the burning bits of its state (56). */
    static boolean burning(Gob brazier) {
	long mk = BotContext.marker(brazier);
	return(overlay(brazier, "fx/flight") || ((mk > 0) && ((mk & 56) != 0)));
    }

    /*
     * Waits for a cue after an action: true once done holds. Given up when the character has neither
     * walked nor shown an hourglass for 2 s (counted from a second after the action), or after cap ms.
     */
    static boolean until(BotContext ctx, BooleanSupplier done, long cap) {
	long at = System.currentTimeMillis(), idle = -1;
	while(System.currentTimeMillis() < at + cap) {
	    ctx.check();
	    if(done.getAsBoolean())
		return(true);
	    long now = System.currentTimeMillis();
	    if(ctx.busy() || (now - at < 1000))
		idle = -1;
	    else if(idle < 0)
		idle = now;
	    else if(now - idle >= 2000)
		break;
	    ctx.sleep(100);
	}
	return(done.getAsBoolean());
    }

    /*
     * Brings the carried count of an item up to n: from its stockpiles standing in the home area first,
     * then from the areas listing it under Take, then Put (stockpile rule: their piles are trusted).
     * Returns the area the last of it came from (home included), or null if nothing was taken.
     */
    static Areas.Area fetch(BotContext ctx, Areas.Area home, Predicate<String> name, String item, int n) {
	Areas.Area from = null;
	IntSupplier need = () -> n - Taking.carried(ctx, name);
	if(need.getAsInt() <= 0)
	    return(null);
	if(home != null) {
	    Area ht = ctx.arrive(home);
	    int c0 = Taking.carried(ctx, name);
	    Taking.frompiles(ctx, ht, name, need);
	    if(Taking.carried(ctx, name) > c0)
		from = home;
	}
	for(int pass = 0; (pass < 2) && (need.getAsInt() > 0) && !Taking.noroom(); pass++) {
	    List<Areas.Area> c = new ArrayList<>();
	    for(Areas.Area a : ctx.areas.all()) {
		if((a == home) || a.has(Areas.QSEEDS, null) || a.has(Areas.EXCESS, null))
		    continue;
		if((pass == 0) ? a.takesexact(item) : (a.puts(item) && !a.takesexact(item)))
		    c.add(a);
	    }
	    while(!c.isEmpty() && (need.getAsInt() > 0) && !Taking.noroom()) {
		ctx.check();
		Areas.Area a = ctx.areas.nearest(ctx.lc, c);
		c.remove(a);
		Area t = ctx.arrive(a);
		int c0 = Taking.carried(ctx, name);
		Taking.frompiles(ctx, t, name, need, item);
		if(Taking.carried(ctx, name) > c0)
		    from = a;
	    }
	}
	return(from);
    }

    /* Carried items of a kind go back onto the stockpiles of the area they came from (the home area when none is known). */
    static void giveback(BotContext ctx, Areas.Area home, Area hometiles, Areas.Area src, Predicate<WItem> what, List<String> notes) {
	if(Inv.units(ctx, what) <= 0)
	    return;
	Areas.Area to = (src != null) ? src : home;
	Area t = ctx.arrive(to);
	new Stockpiles(ctx, t, false).open(to).store(what);
	int left = Inv.units(ctx, what);
	if(left > 0)
	    notes.add(left + " left over stayed in the inventory (no room on the piles in " + to.name + ")");
    }

    /*
     * Uses a carried item of the kind on object g (mods: ALL puts every one carried in). Returns how many
     * left the inventory, 0 when g took none.
     */
    static int use(BotContext ctx, Predicate<String> name, Gob g, int mods) {
	if(ctx.holding() && !ctx.putback())
	    return(0);
	WItem pick = null;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && name.test(nm)) {
		pick = w;
		break;
	    }
	}
	if(pick == null)
	    return(0);
	int before = Taking.carried(ctx, name);
	if(!ctx.approach(g, 2 * MCache.tilesz.x))
	    return(0);
	ctx.take(pick);
	if(!ctx.waitfor(ctx::holding, 3000))
	    return(0);
	int inhand = before - Taking.carried(ctx, name);
	ctx.itemactgob(g, mods);
	/* The hand emptying or the count falling is the sign that it went in. */
	until(ctx, () -> !ctx.holding() || (Taking.carried(ctx, name) < before - inhand), 15000);
	Taking.settle(ctx, name);
	if(ctx.holding())
	    ctx.putback();
	Taking.settle(ctx, name);
	return(Math.max(0, before - Taking.carried(ctx, name)));
    }

    /*
     * Fills brazier b: 8 coal are brought and all put in at once; the brazier takes what it has room for.
     * Returns the coal that went in, 0 when it took none (full), -1 when no coal could be brought.
     * src[0] is set to the area the coal came from.
     */
    static int fill(BotContext ctx, Areas.Area la, Area tiles, Gob b, Areas.Area[] src, List<String> notes) {
	int cap = GameFacts.i("num.brazier.coal", 8);
	Predicate<String> coal = LightingBot::coal;
	if(Taking.carried(ctx, coal) < cap) {
	    Areas.Area from = fetch(ctx, la, coal, COAL, cap);
	    if(from != null)
		src[0] = from;
	    ctx.arrive(la);
	}
	if(Taking.carried(ctx, coal) <= 0) {
	    notes.add("no coal found for the brazier in " + la.name + " (a coal stockpile in the area, or an area listing Coal under Take)");
	    return(-1);
	}
	int n = use(ctx, coal, b, ALL);
	ctx.log("Lighting: the brazier in %s took %d coal", la.name, n);
	return(n);
    }

    /*
     * Lights brazier b with a firebrand: coal first if it is empty, 2 branches, the Light fire craft (the
     * firebrand lands on the cursor), used on the brazier, then dropped. True once it burns.
     */
    static boolean relight(BotContext ctx, Areas.Area la, Area tiles, Gob b, List<String> notes) {
	if(burning(b))
	    return(true);
	if(BotContext.marker(b) <= 0) {
	    Areas.Area[] src = {null};
	    fill(ctx, la, tiles, b, src, notes);
	    giveback(ctx, la, tiles, src[0], w -> coal(BotContext.itemname(w)), notes);
	    if(BotContext.marker(b) <= 0) {
		notes.add("the brazier in " + la.name + " is empty and got no coal: it can't be lit");
		return(false);
	    }
	}
	Predicate<String> br = LightingBot::branch;
	Areas.Area bsrc = null;
	if(Taking.carried(ctx, br) < 2) {
	    /* Branches standing in the Lighting area, a Fuel area of branches, then storage. */
	    Areas.Area fa = null;
	    for(Areas.Area a : areas(ctx, Pottery.FUEL)) {
		Pottery.Fuel f = Pottery.fuelof(a);
		if((f != null) && f.key.equals("branch"))
		    fa = a;
	    }
	    bsrc = fetch(ctx, la, br, BRANCH, 2);
	    if((Taking.carried(ctx, br) < 2) && (fa != null))
		bsrc = fetch(ctx, fa, br, BRANCH, 2);
	    ctx.arrive(la);
	}
	if(Taking.carried(ctx, br) < 2) {
	    notes.add("no 2 branches found to make a firebrand for the brazier in " + la.name);
	    return(false);
	}
	if(ctx.holding() && !ctx.putback())
	    return(false);
	ctx.approach(b, 2 * MCache.tilesz.x);
	RecipeBot.closecraft(ctx);
	ctx.act("craft", "firebrand");
	if(!ctx.waitfor(() -> RecipeBot.craftwnd(ctx) != null, 5000)) {
	    notes.add("the Light fire craft didn't open (is it in this character's craft menu?)");
	    return(false);
	}
	Makewindow m = RecipeBot.craftwnd(ctx);
	synchronized(ctx.ui) {m.wdgmsg("make", 0);}
	/* The firebrand lands on the cursor after its hourglass (24 s seen). */
	boolean got = until(ctx, () -> held(ctx, "firebrand"), 120000);
	RecipeBot.closecraft(ctx);
	if(!got) {
	    notes.add("no firebrand came from the Light fire craft");
	    return(false);
	}
	boolean ok = false;
	if(ctx.approach(b, 2 * MCache.tilesz.x)) {
	    ctx.itemactgob(b, 0);
	    ok = until(ctx, () -> burning(b), 20000);
	}
	/* Spent or not, the firebrand isn't kept. */
	if(ctx.holding() && held(ctx, "firebrand")) {
	    ctx.dropheld();
	    ctx.waitfor(() -> !ctx.holding(), 2000);
	}
	if(!ok)
	    notes.add("the firebrand didn't light the brazier in " + la.name);
	else
	    ctx.log("Lighting: the brazier in %s was lit with a firebrand", la.name);
	return(ok);
    }

    /* Is an item whose name has part in it on the cursor? */
    static boolean held(BotContext ctx, String part) {
	WItem v = ctx.gui.vhand;
	if(v == null)
	    return(false);
	String nm = BotContext.itemname(v);
	return((nm != null) && nm.toLowerCase().contains(part));
    }
}
