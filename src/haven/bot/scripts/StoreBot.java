package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * store storage=ZONE items=a,b keep=x,y containers=chest,crate
 *
 * Takes items from the main inventory to containers inside a zone,
 * travelling there first if needed. items: resource-name fragments to
 * store (default: everything not kept). keep: fragments never to store
 * (default: waterskin, waterflask, kuksa, bucket).
 */
public class StoreBot extends Bot {
    public static final String[] DEFCONTAINERS = {"chest", "crate", "cupboard", "coffer", "box", "basket", "cabinet"};
    public static final String[] DEFKEEP = {"waterskin", "waterflask", "kuksa", "bucket"};

    public void run(BotContext ctx, Map<String, String> args) {
	String zone = arg(args, "storage", "storage");
	String[] items = split(arg(args, "items", ""));
	String[] keep = args.containsKey("keep") ? split(args.get("keep")) : DEFKEEP;
	String[] conts = args.containsKey("containers") ? split(args.get("containers")) : DEFCONTAINERS;
	int left = deposit(ctx, zone, filter(items, keep), conts);
	if(left > 0)
	    ctx.log("%d items could not be stored (containers full?)", left);
    }

    public static String[] split(String s) {
	if(s.isEmpty())
	    return(new String[0]);
	return(s.split(","));
    }

    public static Predicate<WItem> filter(String[] items, String[] keep) {
	return(w -> {
		String nm = BotContext.itemname(w);
		if(nm == null)
		    return(false);
		for(String k : keep) {
		    if(nm.contains(k))
			return(false);
		}
		if(items.length == 0)
		    return(true);
		for(String i : items) {
		    if(nm.contains(i))
			return(true);
		}
		return(false);
	    });
    }

    /** Moves matching main-inventory items into containers in the zone. Returns how many are left. */
    public static int deposit(BotContext ctx, String zone, Predicate<WItem> what, String[] conts) {
	return(deposit(ctx, ctx.zone(zone), what, conts, null));
    }

    /**
     * Moves matching main-inventory items into containers inside tile area
     * a (where the player already is), in the given order if any (e.g.
     * lowest quality first). Returns how many are left.
     */
    public static int deposit(BotContext ctx, Area a, Predicate<WItem> what, String[] conts, Comparator<WItem> order) {
	Set<Long> full = new HashSet<>();
	while(true) {
	    ctx.check();
	    List<WItem> todo = new ArrayList<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(what.test(w))
		    todo.add(w);
	    }
	    if(todo.isEmpty())
		return(0);
	    if(order != null)
		todo.sort(order);
	    /* Containers that look full from outside (learned, see FullLooks)
	     * are skipped without opening, except that each such look is
	     * re-checked once per client start when nothing else is left. */
	    if(full.isEmpty()) {
		int lf = ctx.gobs(BotContext.inarea(a).and(BotContext.named(conts)).and(FullLooks::looksfull)).size();
		if(lf > 0)
		    ctx.note("Skipping %d container(s) that look full without opening them", lf);
	    }
	    List<Gob> cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(conts)).and(g -> !full.contains(g.id) && !FullLooks.looksfull(g)));
	    if(cands.isEmpty()) {
		cands = ctx.gobs(BotContext.inarea(a).and(BotContext.named(conts)).and(g -> !full.contains(g.id) && FullLooks.unchecked(g)));
		if(!cands.isEmpty())
		    ctx.note("All containers look full; opening one to make sure the look still means full");
	    }
	    Gob c = ctx.nearest(cands);
	    if(c == null)
		return(todo.size());
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x)) {
		full.add(c.id); /* Unreachable: skip it this run. */
		continue;
	    }
	    /* Its look before we touch it, to learn what full and not-full look like. */
	    String rn = BotContext.resname(c);
	    long mk = BotContext.marker(c);
	    ctx.note("Opening the container at %s (%d item(s) to store, marker %d)", c.rc, todo.size(), mk);
	    ctx.rclick(c);
	    if(!ctx.waitfor(() -> !ctx.otherinvs().isEmpty(), 5000)) {
		full.add(c.id);
		continue;
	    }
	    ctx.sleep(300);
	    Inventory inv = ctx.otherinvs().get(0);
	    /* One item first: if it doesn't leave the inventory quickly, the
	     * container is full (whatever our count of its free squares says),
	     * so don't spend seconds trying every item. */
	    int have = todo.size();
	    ctx.transfer(todo.get(0));
	    if(!ctx.waitfor(() -> count(ctx, what) < have, 1000)) {
		full.add(c.id);
		FullLooks.learnfull(rn, mk);
		ctx.log("The container at %s is full; trying the next one", c.rc);
		ctx.closewindow(inv);
		ctx.sleep(200);
		continue;
	    }
	    FullLooks.learnroom(rn, mk);
	    for(WItem w : todo.subList(1, todo.size())) {
		if(ctx.freeslots(inv) == 0)
		    break;
		ctx.transfer(w);
		ctx.sleep(120);
	    }
	    ctx.sleep(400);
	    int left = 0;
	    for(WItem w : ctx.items(ctx.maininv()))
		if(what.test(w)) left++;
	    /* Full, or it took nothing (free squares but our items don't fit, or
	     * it won't take them): don't come back to it this run. Without this
	     * a container with a free square but no room kept being retried. */
	    if((ctx.freeslots(inv) == 0) || (left >= todo.size())) {
		full.add(c.id);
		if(left >= todo.size())
		    ctx.log("The container at %s took nothing; trying the next one", c.rc);
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	}
    }

    private static int count(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n++;
	return(n);
    }
}
