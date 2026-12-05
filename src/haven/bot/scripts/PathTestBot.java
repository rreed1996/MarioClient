package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * pathtest area= approach=new|old|both order=rows|nearest rounds=1
 *
 * Owner (2026-12-05): a test bench for approaching objects. Opens every
 * container in the areas with the "Pathing testing" role (or the one area
 * named), one after another, and times each: walking to it, and its window
 * opening. The new way (RowApproach: rows, side memory, row order, real
 * footprints) is tried here first, against the old one (BotContext.reach,
 * nearest first), so the logic can be tuned for the lowest time with
 * different layouts before other bots use it. Results in the bot log, one
 * line per container, and a summary in #information.
 */
public class PathTestBot extends Bot {
    static class Pass {
	final String name;
	int n = 0, failed = 0, fallbacks = 0;
	long reach = 0, open = 0, total = 0;
	Pass(String name) {this.name = name;}
    }

    public void run(BotContext ctx, Map<String, String> args) {
	String an = arg(args, "area", "");
	String how = arg(args, "approach", "new");
	String ord = arg(args, "order", "rows");
	int rounds = Math.max(1, Math.min(20, Integer.parseInt(arg(args, "rounds", "1"))));
	String[] conts = args.containsKey("containers") ? args.get("containers").split("\\s*,\\s*") : StoreBot.DEFCONTAINERS;
	List<Areas.Area> zs = new ArrayList<>();
	if(!an.isEmpty()) {
	    Areas.Area z = ctx.areas.byname(an);
	    if(z == null)
		throw(new IllegalStateException("No area named " + an));
	    zs.add(z);
	} else {
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("pathtest", null))
		    zs.add(z);
	    }
	    if(zs.isEmpty())
		throw(new IllegalStateException("No area with the Pathing testing role. Open Bots > Areas and give an area that role."));
	}
	for(Areas.Area z : zs) {
	    haven.Area tiles = ctx.arrive(z);
	    Coord2d home = ctx.mypos();
	    List<Gob> objs = ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(conts)));
	    if(objs.isEmpty()) {
		ctx.log("Pathing test %s: no containers there", z.name);
		continue;
	    }
	    List<String> ways = how.equals("both") ? Arrays.asList("old", "new") : Collections.singletonList(how);
	    List<Pass> done = new ArrayList<>();
	    for(int r = 0; r < rounds; r++) {
		for(String w : ways) {
		    /* Each pass starts from the same spot. */
		    if((home != null) && (ctx.mypos() != null) && (ctx.mypos().dist(home) > 3))
			ctx.walk(home, 2);
		    boolean nw = w.equals("new");
		    String o = how.equals("both") ? (nw ? ord : "nearest") : ord;
		    RowApproach.forget();
		    Pass p = new Pass(w + " approach, " + o + " order" + ((rounds > 1) ? (", round " + (r + 1)) : ""));
		    pass(ctx, z, objs, nw, o.equals("rows"), p);
		    done.add(p);
		}
	    }
	    for(Pass p : done) {
		String s = String.format("Pathing test %s (%s): %d containers in %.1f s (each %.1f s: walking %.1f s, opening %.1f s)%s%s",
					 z.name, p.name, p.n, p.total / 1000.0, p.total / 1000.0 / Math.max(1, p.n),
					 p.reach / 1000.0 / Math.max(1, p.n), p.open / 1000.0 / Math.max(1, p.n),
					 (p.failed > 0) ? (", " + p.failed + " failed") : "",
					 (p.fallbacks > 0) ? (", " + p.fallbacks + " fell back to the old approach") : "");
		ctx.log("%s", s);
		Notify.info("%s", s);
	    }
	}
    }

    private void pass(BotContext ctx, Areas.Area z, List<Gob> objs, boolean nw, boolean rows, Pass p) {
	List<Gob> list = rows ? RowApproach.order(objs, ctx.mypos()) : RowApproach.nearest(objs, ctx.mypos());
	ctx.log("Pathing test %s: %s, %d containers", z.name, p.name, list.size());
	long start = System.currentTimeMillis();
	int i = 0;
	for(Gob g : list) {
	    ctx.check();
	    i++;
	    String nm = GobView.resname(g);
	    nm = (nm == null) ? "?" : nm.substring(nm.lastIndexOf('/') + 1);
	    ctx.note("Pathing test: %d of %d, %s", i, list.size(), nm);
	    long t0 = System.currentTimeMillis();
	    boolean ok;
	    String how;
	    if(nw) {
		RowApproach.Result r = RowApproach.reach(ctx, g, objs);
		ok = r.ok;
		how = r.how + ((r.tries > 1) ? (", " + r.tries + " tries") : "");
		if(r.how.contains("fallback"))
		    p.fallbacks++;
	    } else {
		ok = ctx.reach(g);
		how = "old approach";
	    }
	    long t1 = System.currentTimeMillis();
	    p.reach += t1 - t0;
	    p.n++;
	    if(!ok) {
		p.failed++;
		ctx.log("  #%d %s: couldn't get there (%.1f s; %s)", i, nm, (t1 - t0) / 1000.0, how);
		continue;
	    }
	    Inventory inv = ctx.opencontainer(g, 10000);
	    long t2 = System.currentTimeMillis();
	    p.open += t2 - t1;
	    if(inv == null) {
		p.failed++;
		ctx.log("  #%d %s: reached in %.1f s (%s), but it didn't open (%.1f s)", i, nm, (t1 - t0) / 1000.0, how, (t2 - t1) / 1000.0);
		ctx.backout();
		continue;
	    }
	    ctx.closewindow(inv);
	    ctx.log("  #%d %s: walking %.1f s (%s), opening %.1f s", i, nm, (t1 - t0) / 1000.0, how, (t2 - t1) / 1000.0);
	}
	p.total = System.currentTimeMillis() - start;
    }
}
