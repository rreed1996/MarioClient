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
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		full.add(c.id);
		ctx.log("The container at %s didn't open; trying the next one", c.rc);
		continue;
	    }
	    /* Let its contents arrive before judging it: items come in one by
	     * one after the window opens, and starting at once made a cabinet
	     * with room look full (owner). Wait until the count stops changing. */
	    waitloaded(ctx, inv);
	    /* Completely empty: its look is the "empty" one (needed, with a
	     * full one, for this kind to count as calibrated). */
	    if(ctx.items(inv).isEmpty())
		FullLooks.learnempty(rn, mk);
	    /* Loaded: no free squares means full, no need to try an item. */
	    if(ctx.freeslots(inv) == 0) {
		full.add(c.id);
		FullLooks.learnfull(rn, mk);
		ctx.log("The container at %s has no free squares; trying the next one", c.rc);
		ctx.closewindow(inv);
		ctx.sleep(200);
		continue;
	    }
	    /* Free squares, but maybe not in a shape our items fit (a 2x2 item
	     * needs a free 2x2 block): only items with a place go, as Nurgling
	     * does. None fits: full for this job, though not "looks full",
	     * since smaller items may still go in. */
	    WItem first = null;
	    for(WItem w : todo) {
		if(ctx.fitcount(inv, BotContext.itemsize(w)) > 0) {
		    first = w;
		    break;
		}
	    }
	    if(first == null) {
		full.add(c.id);
		FullLooks.learnroom(rn, mk);
		ctx.log("The container at %s has %d free square(s), but none of our items fits there; trying the next one", c.rc, ctx.freeslots(inv));
		ctx.closewindow(inv);
		ctx.sleep(200);
		continue;
	    }
	    /* One item first: if it doesn't leave the inventory quickly, the
	     * container is full (whatever our count of its free squares says),
	     * so don't spend seconds trying every item. */
	    int have = todo.size();
	    ctx.transfer(first);
	    if(!ctx.waitfor(() -> count(ctx, what) < have, 2500)) {
		/* Not "completely full" (it had free squares), so its look
		 * isn't recorded as full; just skip it this run. */
		full.add(c.id);
		ctx.log("The container at %s took nothing; trying the next one", c.rc);
		ctx.closewindow(inv);
		ctx.sleep(200);
		continue;
	    }
	    FullLooks.learnroom(rn, mk);
	    if(order == null) {
		/* Bulk: Shift+Ctrl-click one item per kind, which moves all of
		 * that kind at once (one item at a time took ~14 s for 42). Only
		 * for kinds whose every copy is to be stored, so it can't carry
		 * along copies the job leaves out (e.g. below a dump cut-off). */
		Set<String> done = new HashSet<>();
		for(WItem w : todo) {
		    if(w == first)
			continue;
		    String nm = BotContext.itemname(w);
		    if((nm == null) || done.contains(nm))
			continue;
		    if(ctx.freeslots(inv) == 0)
			break;
		    if(ctx.fitcount(inv, BotContext.itemsize(w)) == 0)
			continue;
		    done.add(nm);
		    boolean allofit = true;
		    for(WItem o : ctx.items(ctx.maininv())) {
			if(nm.equals(BotContext.itemname(o)) && !what.test(o)) {
			    allofit = false;
			    break;
			}
		    }
		    if(allofit) {
			/* Again while it keeps taking some and has free squares:
			 * one Shift+Ctrl click sometimes stops short. */
			for(int tries = 0; tries < 3; tries++) {
			    int b = count(ctx, what);
			    WItem one = null;
			    for(WItem o : ctx.items(ctx.maininv())) {
				if(nm.equals(BotContext.itemname(o)) && what.test(o)) {
				    one = o;
				    break;
				}
			    }
			    if((one == null) || (ctx.fitcount(inv, BotContext.itemsize(one)) == 0))
				break;
			    ctx.transferall(one);
			    settle(ctx, what);
			    if(count(ctx, what) >= b)
				break;
			}
		    } else {
			for(WItem o : ctx.items(ctx.maininv())) {
			    if(nm.equals(BotContext.itemname(o)) && what.test(o)) {
				if(ctx.fitcount(inv, BotContext.itemsize(o)) == 0)
				    break;
				ctx.transfer(o);
				ctx.sleep(120);
			    }
			}
		    }
		}
	    } else {
		for(WItem w : todo) {
		    if(w == first)
			continue;
		    if(ctx.freeslots(inv) == 0)
			break;
		    /* Too big for what's left: skip it, smaller ones may still go. */
		    if(ctx.fitcount(inv, BotContext.itemsize(w)) == 0)
			continue;
		    ctx.transfer(w);
		    ctx.sleep(120);
		}
	    }
	    ctx.sleep(400);
	    int left = count(ctx, what);
	    boolean nofree = (ctx.freeslots(inv) == 0);
	    /* Every item was tried, so anything left didn't fit: don't come back
	     * to this container this run (it used to be walked to and reopened
	     * just to find that out). */
	    if(nofree || (left > 0)) {
		full.add(c.id);
		if(left >= todo.size())
		    ctx.log("The container at %s took nothing; trying the next one", c.rc);
		else if(left > 0)
		    ctx.note("The container at %s is full now; trying the next one", c.rc);
	    }
	    ctx.closewindow(inv);
	    ctx.sleep(300);
	    /* Filled to the last square: remember how it looks now (its look
	     * changes as it fills), so the next run skips it without opening. */
	    if(nofree)
		FullLooks.learnfull(rn, BotContext.marker(c));
	}
    }

    /** Waits until an opened container's contents stop arriving (at most 3 s). */
    static void waitloaded(BotContext ctx, Inventory inv) {
	ctx.sleep(300);
	int last = ctx.items(inv).size();
	long still = System.currentTimeMillis(), end = still + 3000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(100);
	    int n = ctx.items(inv).size();
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= ((n == 0) ? 1200 : 400)) {
		/* Nothing shown yet: wait longer before calling it empty, the
		 * contents can arrive late (a full cabinet once read as empty). */
		break;
	    }
	}
    }

    /** Waits until items stop leaving the inventory (at most 5 s). */
    private static void settle(BotContext ctx, Predicate<WItem> what) {
	int last = count(ctx, what);
	long still = System.currentTimeMillis(), end = still + 5000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(150);
	    int n = count(ctx, what);
	    if(n != last) {
		last = n;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 600) {
		break;
	    }
	}
    }

    private static int count(BotContext ctx, Predicate<WItem> what) {
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv()))
	    if(what.test(w)) n++;
	return(n);
    }
}
