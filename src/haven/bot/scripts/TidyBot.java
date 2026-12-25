package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/*
 * tidy area=NAME dry=yes
 * Takes what doesn't belong out of the nearest Storage area's containers
 * (not on its Put list, or outside the quality range) and stores it where
 * it belongs, by the deposit rules; what still has nowhere to go is dropped
 * in the nearest Dumping zone. Barrels and stockpiles are only reported.
 */
public class TidyBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	Areas.Area s = pick(ctx, arg(args, "area", ""));
	ctx.log("Tidy: checking %s", s.name);
	String kind = Areas.storagekind(s);
	Area tiles = ctx.arrive(s);
	List<String> wrong = new ArrayList<>();
	wrongbarrels(ctx, s, tiles, wrong);
	wrongpiles(ctx, s, tiles, wrong);
	if(!Areas.KCONTAINERS.equals(kind))
	    ctx.log("Tidy: %s is a %s Storage area; only its containers are tidied, so nothing is moved", s.name, kind);

	/* Items carried before the start are not the area's. */
	Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	before.addAll(ctx.items(ctx.maininv()));
	Predicate<WItem> stray = w -> stray(ctx, s, w);
	Predicate<WItem> taken = w -> !before.contains(w) && stray.test(w);

	int moved = 0, dumped = 0;
	Map<String, Integer> plan = new TreeMap<>();
	if(Areas.KCONTAINERS.equals(kind)) {
	    Set<Long> clean = new HashSet<>();
	    for(int trip = 0; trip < 100; trip++) {
		ctx.check();
		tiles = ctx.arrive(s);
		int c0 = units(ctx, taken);
		boolean more = takeout(ctx, tiles, stray, clean, dry ? plan : null);
		int got = units(ctx, taken) - c0;
		if(dry) {
		    if(!more)
			break;
		    continue;
		}
		if(got <= 0) {
		    if(more)
			ctx.log("Tidy: nothing more could be taken out (inventory full, or the move failed); stopping");
		    break;
		}
		int[] r = deliver(ctx, taken);
		moved += r[0];
		dumped += r[1];
		if(units(ctx, taken) > 0) {
		    ctx.log("Tidy: %d item(s) are still carried and couldn't go anywhere; stopping", units(ctx, taken));
		    break;
		}
		if(!more)
		    break;
	    }
	}
	if(dry) {
	    if(plan.isEmpty())
		ctx.log("Tidy: nothing out of place in %s's containers", s.name);
	    for(Map.Entry<String, Integer> e : plan.entrySet())
		ctx.log("Tidy: would move %s", e.getKey().replace("\t", " x" + e.getValue() + " "));
	    ctx.log("Tidy: plan only, nothing moved");
	} else {
	    ctx.log("Tidy: %s done; %d item(s) stored where they belong, %d dumped%s", s.name, moved, dumped,
		    wrong.isEmpty() ? "" : ("; still wrong: " + String.join(", ", wrong)));
	}
	if(!wrong.isEmpty())
	    Notify.alert("tidy-" + s.id, "%s holds what doesn't belong there and wasn't moved: %s", s.name, String.join(", ", wrong));
    }

    /* The named area, else the nearest area with the Storage role. */
    static Areas.Area pick(BotContext ctx, String name) {
	if(!name.isEmpty()) {
	    Areas.Area a = ctx.areas.byname(name);
	    if(a == null)
		throw(new IllegalArgumentException("No area called \"" + name + "\""));
	    if(Areas.storagekind(a) == null)
		throw(new IllegalArgumentException(a.name + " doesn't have the Storage role"));
	    return(a);
	}
	Set<Integer> ids = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(Areas.storagekind(a) != null)
		ids.add(a.id);
	}
	if(ids.isEmpty())
	    throw(new IllegalStateException("No area has the Storage role"));
	return(Storing.nearest(ctx, ids));
    }

    /*
     * Doesn't belong in s: its Put list doesn't take it at its quality.
     * Water skins and the like are never moved.
     */
    static boolean stray(BotContext ctx, Areas.Area s, WItem w) {
	String nm = BotContext.itemname(w);
	if(nm == null)
	    return(false);
	for(String k : Storing.DEFKEEP) {
	    if(nm.contains(k))
		return(false);
	}
	double q = BotContext.q(w);
	/* In an Overflow area anything belongs that no other area takes. */
	if(s.has("overflow", null))
	    return(!s.putsq(nm, q) && !ctx.areas.putareas(ctx.lc, nm, q).isEmpty());
	return(!s.putsq(nm, q));
    }

    /*
     * Moves stray items from the area's containers into the inventory, nearest
     * container first, until the inventory is full. With a plan (dry run)
     * only counts them. Returns whether any are left behind.
     */
    static boolean takeout(BotContext ctx, Area tiles, Predicate<WItem> stray, Set<Long> clean, Map<String, Integer> plan) {
	Set<Long> done = new HashSet<>();
	while(true) {
	    ctx.check();
	    Gob c = ctx.nearest(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS))
					.and(g -> !done.contains(g.id) && !clean.contains(g.id)).and(ctx::usable)
					.and(g -> !FullLooks.looksempty(g))));
	    if(c == null)
		return(false);
	    done.add(c.id);
	    if((plan == null) && (ctx.freeslots(ctx.maininv()) == 0))
		return(true);
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x)) {
		ctx.log("Tidy: can't get to the container at %s; skipped", c.rc);
		clean.add(c.id);
		continue;
	    }
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		clean.add(c.id);
		continue;
	    }
	    Storing.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());
	    boolean left = false;
	    for(WItem w : ctx.items(inv)) {
		if(!stray.test(w))
		    continue;
		if(plan != null) {
		    String nm = BotContext.itemname(w);
		    plan.merge(Inv.shortname(nm) + "\t" + where(ctx, nm, BotContext.q(w)), Math.max(1, BotContext.units(w)), Integer::sum);
		    continue;
		}
		if(ctx.freeslots(ctx.maininv()) == 0) {
		    left = true;
		    break;
		}
		int n0 = ctx.items(ctx.maininv()).size();
		ctx.transfer(w);
		ctx.waitfor(() -> ctx.items(ctx.maininv()).size() != n0, 2000);
	    }
	    ctx.sleep(300);
	    /* Anything stray still inside (no room, or the move failed) brings us back. */
	    for(WItem w : ctx.items(inv))
		left |= stray.test(w);
	    if(!left) {
		clean.add(c.id);
		/* Only once what doesn't belong is out: a stack is judged by its average quality. */
		if(plan == null)
		    StackUp.run(ctx, c, inv);
	    }
	    ctx.closewait(inv);
	    if(left)
		return(true);
	}
    }

    /* Where storing would send the item, for the dry run. */
    static String where(BotContext ctx, String nm, double q) {
	List<Areas.Area> as = ctx.areas.putareas(ctx.lc, nm, q);
	if(!as.isEmpty())
	    return("-> " + as.get(0).name);
	if(Swill.swills(ctx.areas, nm, q))
	    return("-> swill");
	if(!DumpList.get().dumps(nm) && !DumpList.get().dumpslow(nm, q)) {
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.has("overflow", null))
		    return("-> Overflow (" + a.name + "...), else the Dumping zone");
	    }
	}
	return("-> the Dumping zone");
    }

    /*
     * Stores the carried items through the deposit step (their areas, swill,
     * Dump list, Overflow), then drops what is left of them in the nearest
     * Dumping zone. Returns {stored, dumped}.
     */
    static int[] deliver(BotContext ctx, Predicate<WItem> taken) throws Exception {
	int n0 = units(ctx, taken);
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(taken.test(w))
		names.add(BotContext.itemname(w));
	}
	ctx.log("Tidy: taking %d item(s) where they belong: %s", n0, shorts(names));
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names)))
	    ctx.mgr().runstep(st);
	int n1 = units(ctx, taken);
	int dumped = 0;
	if(n1 > 0) {
	    Set<Integer> dz = new LinkedHashSet<>();
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("dump", null))
		    dz.add(z.id);
	    }
	    if(dz.isEmpty()) {
		ctx.log("Tidy: no Dumping zone for %d item(s) with nowhere to go", n1);
	    } else {
		Storing.dump(ctx, Storing.nearest(ctx, dz), taken);
		dumped = n1 - units(ctx, taken);
	    }
	}
	return(new int[] {n0 - n1, dumped});
    }

    /* Filled barrels holding something not on the Put list; reported only. */
    static void wrongbarrels(BotContext ctx, Areas.Area s, Area tiles, List<String> wrong) {
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    if(!Barrels.filled(b))
		continue;
	    String in = Barrels.contents(b);
	    if(in == null)
		continue;
	    boolean ok = false;
	    for(String e : s.put)
		ok |= Surplus.barrelholds(in, Areas.itempat(e));
	    if(!ok) {
		String what = "barrel of " + Inv.shortname(in).replaceFirst("^barrel-", "") + " at " + b.rc;
		wrong.add(what);
		ctx.log("Tidy: %s doesn't belong in %s (barrels are only reported)", what, s.name);
	    }
	}
    }

    /* Piles of an item not on the Put list; reported only. */
    static void wrongpiles(BotContext ctx, Areas.Area s, Area tiles, List<String> wrong) {
	if(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Stockpiles.PILES))).isEmpty())
	    return;
	for(PileRoom.Pile p : PileRoom.readpiles(ctx, tiles, nm -> !s.puts(nm))) {
	    String what = "pile at " + p.rc + " (" + p + ")";
	    wrong.add(what);
	    ctx.log("Tidy: the %s doesn't belong in %s (stockpiles are only reported)", what, s.name);
	}
    }

    private static int units(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n += Math.max(1, BotContext.units(w));
	return(n);
    }

    private static String shorts(Collection<String> names) {
	List<String> l = new ArrayList<>();
	for(String nm : names)
	    l.add(Inv.shortname(nm));
	return(String.join(", ", l));
    }

}
