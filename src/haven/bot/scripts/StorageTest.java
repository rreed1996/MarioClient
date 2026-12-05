package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/**
 * The shared part of the storage test benches (owner, 2026-12-05: "we can
 * improve on how we put and take items out of stockpiles and cabinets"):
 * piletest (Stockpile testing) and conttest (Container testing).
 *
 * In the areas with the bench's role (or the one area named), each pass
 * takes the item out (as many as fit, or count=) with the same code the
 * fetch bot uses, then puts everything it took back with the same code
 * the deposit bot uses, and times both. approach=new swaps in RowApproach
 * (rows, side memory, real footprints) and passes over buried objects (no
 * side to stand at); old is what the other bots do now; both runs old then
 * new from the same start. The swap lives only in this job's BotContext,
 * so other bots are untouched until the new way proves better.
 */
public abstract class StorageTest extends Bot {
    /** The bench's area role, its name for messages, and what one object is called. */
    abstract String role();
    abstract String title();
    abstract String noun();
    /** The objects the bench works on in the area. */
    abstract Predicate<Gob> objects();
    /** Takes from the area (where the player stands). */
    abstract void take(BotContext ctx, haven.Area tiles, Predicate<String> wantname, Predicate<WItem> want, IntSupplier need);
    /** Puts the matching carried items back; returns how many are left over. */
    abstract int put(BotContext ctx, haven.Area tiles, Predicate<WItem> want);

    /** Walking counted per phase by the approach wrapper. */
    static class Meter {
	int visits = 0, failed = 0, fallbacks = 0;
	long walk = 0;
    }

    public void run(BotContext ctx, Map<String, String> args) {
	String an = arg(args, "area", "");
	String q = arg(args, "item", "").toLowerCase().trim();
	if(q.isEmpty())
	    throw(new IllegalArgumentException(title() + " needs item=NAME"));
	int count = Integer.parseInt(arg(args, "count", "0"));
	String how = arg(args, "approach", "new");
	int rounds = Math.max(1, Math.min(20, Integer.parseInt(arg(args, "rounds", "1"))));
	List<Areas.Area> zs = new ArrayList<>();
	if(!an.isEmpty()) {
	    Areas.Area z = ctx.areas.byname(an);
	    if(z == null)
		throw(new IllegalStateException("No area named " + an));
	    zs.add(z);
	} else {
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has(role(), null))
		    zs.add(z);
	    }
	    if(zs.isEmpty())
		throw(new IllegalStateException("No area with the " + title() + " role. Open Bots > Areas and give an area that role."));
	}
	Predicate<String> wantname = nm -> (nm != null) && nm.toLowerCase().contains(q);
	Predicate<WItem> want = w -> wantname.test(BotContext.itemname(w));
	int before = FetchBot.n(ctx, want);
	if(before > 0)
	    ctx.log("%s: %d %s already carried; they will be put in too", title(), before, q);
	List<String> ways = how.equals("both") ? Arrays.asList("old", "new") : Collections.singletonList(how);
	try {
	    for(Areas.Area z : zs) {
		haven.Area tiles = ctx.arrive(z);
		Coord2d home = ctx.mypos();
		for(int r = 0; r < rounds; r++) {
		    for(String w : ways) {
			if((home != null) && (ctx.mypos() != null) && (ctx.mypos().dist(home) > 3))
			    ctx.walk(home, 2);
			pass(ctx, z, tiles, w.equals("new"), q, count, wantname, want,
			     w + " approach" + ((rounds > 1) ? (", round " + (r + 1)) : ""));
		    }
		}
	    }
	} finally {
	    ctx.approacher = null;
	    ctx.unreachable = null;
	}
    }

    private void pass(BotContext ctx, Areas.Area z, haven.Area tiles, boolean nw, String q, int count,
		      Predicate<String> wantname, Predicate<WItem> want, String name) {
	RowApproach.forget();
	Meter[] cur = {new Meter()};
	ctx.approacher = (g, tol) -> {
	    Meter m = cur[0];
	    long t0 = System.currentTimeMillis();
	    boolean ok;
	    if(nw) {
		RowApproach.Result r = RowApproach.approach(ctx, g);
		ok = r.ok;
		if(r.how.contains("fallback"))
		    m.fallbacks++;
	    } else {
		ok = (tol == Double.MAX_VALUE) ? ctx.stdreach(g) : ctx.stdapproach(g, tol);
	    }
	    m.walk += System.currentTimeMillis() - t0;
	    m.visits++;
	    if(!ok)
		m.failed++;
	    return(ok);
	};
	ctx.unreachable = nw ? (g -> RowApproach.buried(ctx, g)) : null;
	int buried = 0;
	if(nw) {
	    for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(objects()))) {
		if(RowApproach.buried(ctx, g))
		    buried++;
	    }
	}
	ctx.log("%s %s: %s", title(), z.name, name);
	/* Take. */
	int start = FetchBot.n(ctx, want);
	IntSupplier need = () -> (count > 0) ? (count - (FetchBot.n(ctx, want) - start)) : Integer.MAX_VALUE;
	ctx.note("%s: taking %s", title(), q);
	long t0 = System.currentTimeMillis();
	take(ctx, tiles, wantname, want, need);
	long t1 = System.currentTimeMillis();
	int took = FetchBot.n(ctx, want) - start;
	Meter mt = cur[0];
	/* Put back. */
	cur[0] = new Meter();
	ctx.note("%s: putting %s back", title(), q);
	int carried = FetchBot.n(ctx, want);
	int left = put(ctx, tiles, want);
	long t2 = System.currentTimeMillis();
	int putn = carried - FetchBot.n(ctx, want);
	Meter mp = cur[0];
	ctx.approacher = null;
	ctx.unreachable = null;
	String s = String.format("%s %s (%s): took %d %s in %.1f s (%s), put %d back in %.1f s (%s)%s%s",
				 title(), z.name, name, took, q, (t1 - t0) / 1000.0, meter(mt), putn, (t2 - t1) / 1000.0, meter(mp),
				 (left > 0) ? (", " + left + " left over") : "",
				 (buried > 0) ? (", " + buried + " buried " + noun() + "(s) passed over") : "");
	ctx.log("%s", s);
	Notify.info("%s", s);
    }

    private String meter(Meter m) {
	StringBuilder sb = new StringBuilder();
	sb.append(m.visits).append(' ').append(noun()).append(m.visits == 1 ? "" : "s");
	sb.append(String.format(", walking %.1f s", m.walk / 1000.0));
	if(m.failed > 0)
	    sb.append(", ").append(m.failed).append(" not reached");
	if(m.fallbacks > 0)
	    sb.append(", ").append(m.fallbacks).append(" by the old approach");
	return(sb.toString());
    }
}
