package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;
import static haven.bot.scripts.PileRoom.*;

/*
 * manage quality=AREA,AREA dry=yes   (alias: swill)
 *  1. Put items over their keep amount go to Storage, swill, dump or overflow.
 *  2. Storage areas over their limit are trimmed, lowest quality first.
 *  3. Quality seed chests are merged, halved and packed.
 */
public class ManageBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	/* A summary of what went to swill and the dump, also when the run stops early. */
	Tally.start();
	try {
	    run0(ctx, args);
	} finally {
	    List<String> sum = Tally.stop();
	    List<String> post = new ArrayList<>();
	    post.add("Manage inventory:");
	    for(String ln : sum) {
		ctx.log("%s", ln);
		post.add(ln.startsWith("  ") ? ("- " + ln.trim()) : ("**" + ln + "**"));
	    }
	    if(!sum.isEmpty())
		Notify.infoblock(post);
	}
    }

    private void run0(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	int moved = 0, trimmed = 0, barrels = 0, piles = 0;

	/* 1: above keep amounts, into Storage. */
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(Areas.QSEEDS, null) || a.has(Areas.EXCESS, null) || a.has(Areas.STORAGE, null))
		continue;
	    for(String e : new ArrayList<>(a.put)) {
		ctx.check();
		int keep = Areas.keep(e);
		if(keep <= 0)
		    continue;
		String pat = Areas.itempat(e);
		Area tiles = ctx.arrive(a);
		Predicate<String> isit = nm -> Areas.matchpat(pat, nm);
		Map<Long, List<double[]>> seen = new HashMap<>();
		int have = Surplus.stock(ctx, tiles, isit, pat, seen);
		int extra = have - keep;
		ctx.log("InvMan: %s holds %d %s, keeps %d%s", a.name, have, Inv.shortname(pat), keep, (extra > 0) ? (": " + extra + " to move out") : "");
		if(extra <= 0)
		    continue;
		if(dry) {
		    List<String> to = new ArrayList<>();
		    for(Areas.Area s : ctx.areas.storageareas(ctx.lc, pat, -1))
			to.add(s.name + " (" + Areas.storagekind(s) + ")");
		    ctx.log("InvMan: would go to %s", to.isEmpty() ? ("no Storage area lists it, so " + rest(pat)) : (String.join(", ", to) + ", then " + rest(pat)));
		    continue;
		}
		moved += Surplus.takeout(ctx, a, isit, pat, extra, seen, w -> deliver(ctx, w, true));
	    }
	}

	/* 2: Storage areas over their limits. */
	for(Areas.Area s : ctx.areas.all()) {
	    String kind = Areas.storagekind(s);
	    if(kind == null)
		continue;
	    String prob = Areas.kindproblem(kind, s.put, s.take);
	    if(prob != null) {
		ctx.log("InvMan: skipping %s: %s (fix it in Bots > Areas)", s.name, prob);
		continue;
	    }
	    for(String e : new ArrayList<>(s.put)) {
		ctx.check();
		String pat = Areas.itempat(e);
		int keep = Areas.keep(e);
		Predicate<String> isit = nm -> Areas.matchpat(pat, nm);
		if(Areas.KBARRELS.equals(kind)) {
		    if(Areas.limit(e) > 0)
			barrels += barrels(ctx, s, pat, Areas.limit(e), keep, dry);
		} else if(Areas.KPILES.equals(kind)) {
		    if(Areas.maxpiles(e) > 0)
			piles += piles(ctx, s, pat, isit, Areas.maxpiles(e), keep, dry);
		} else if(Areas.limit(e) > 0) {
		    int lim = Areas.limit(e);
		    Area tiles = ctx.arrive(s);
		    Map<Long, List<double[]>> seen = new HashMap<>();
		    int have = Surplus.stock(ctx, tiles, isit, pat, seen);
		    int over = have - Math.max(lim, keep);
		    ctx.log("InvMan: %s holds %d %s, limit %d%s%s", s.name, have, Inv.shortname(pat), lim, (keep > lim) ? (", keeps " + keep) : "",
			    (over > 0) ? (": " + over + " lowest to " + rest(pat)) : "");
		    if((over > 0) && !dry)
			trimmed += Surplus.takeout(ctx, s, isit, pat, over, seen, w -> deliver(ctx, w, false));
		}
	    }
	}
	/*
	 * 3: quality seed chests: merge close piles, bring each down to half
	 * (excess area first, then swill), pack. quality= names the areas; empty
	 * means every Quality seeds area.
	 */
	int qchest = 0;
	List<String> qnames = new ArrayList<>(Arrays.asList(Storing.split(arg(args, "quality", ""))));
	if(qnames.isEmpty()) {
	    for(Areas.Area a : ctx.areas.all())
		if(a.has(Areas.QSEEDS, null)) qnames.add(a.name);
	}
	for(String qn : qnames) {
	    ctx.check();
	    Areas.Area a = ctx.areas.byname(qn);
	    if(a == null) {
		ctx.log("InvMan: no area called \"%s\" (quality seeds)", qn);
		continue;
	    }
	    qchest += Surplus.halve(ctx, a, dry);
	}
	if(dry) {
	    ctx.log("InvMan: plan only, nothing moved");
	} else {
	    ctx.log("InvMan: done; %d moved out above keep amounts, %d trimmed from Storage, %d barrel(s) emptied, %d pile(s) cleared, %d taken from quality chests", moved, trimmed, barrels, piles, qchest);
	    /* The #information line the swill bot posted (swill totals over time). */
	    boolean swillarea = false;
	    for(Areas.Area a : ctx.areas.all())
		swillarea |= a.has("swill", null);
	    if(swillarea)
		Surplus.swillinfo(ctx, "Manage inventory: " + (moved + trimmed + qchest) + " item(s) moved out");
	}
    }

    /* Destination after Storage: swill, Dumping zone or Overflow. */
    private static String rest(String pat) {
	if(SwillList.get().listed(pat))
	    return("swill (the Dumping zone below every Swill area's cut-off)");
	if(DumpList.get().dumps(pat))
	    return("the Dumping zone (on the Dump list)");
	return("an Overflow area (not on the Swill or Dump list)");
    }

    /*
     * Carried items matching want go to Storage areas (when tostorage), then
     * swill, then the Dumping zone. Stops if a Swill-list item can't be
     * poured or there is no Dumping zone.
     */
    static void deliver(BotContext ctx, Predicate<WItem> want, boolean tostorage) {
	if(tostorage) {
	    Set<String> names = new LinkedHashSet<>();
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(want.test(w) && (BotContext.itemname(w) != null))
		    names.add(BotContext.itemname(w));
	    }
	    for(String nm : names) {
		for(Areas.Area s : ctx.areas.storageareas(ctx.lc, nm, -1)) {
		    ctx.check();
		    Predicate<WItem> here = w -> want.test(w) && nm.equals(BotContext.itemname(w)) && s.putsq(nm, BotContext.q(w));
		    int n0 = Inv.units(ctx, here);
		    if(n0 == 0)
			continue;
		    Area tiles;
		    try {
			tiles = ctx.arrive(s);
		    } catch(RuntimeException e) {
			if(e instanceof BotContext.Stopped)
			    throw(e);
			ctx.log("InvMan: can't reach %s: %s", s.name, e.getMessage());
			continue;
		    }
		    Storing.storein(ctx, s, tiles, here, Areas.storagekind(s), false, null);
		    int n1 = Inv.units(ctx, here);
		    ctx.log("InvMan: %d %s into %s%s", n0 - n1, Inv.shortname(nm), s.name, (n1 > 0) ? " (no room for the rest)" : "");
		}
	    }
	}
	SwillList sl = SwillList.get();
	Predicate<WItem> listed = w -> want.test(w) && sl.listed(BotContext.itemname(w));
	if(Inv.units(ctx, listed) > 0) {
	    try {
		Surplus.send(ctx, want);
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		ctx.log("InvMan: swill: %s", e.getMessage());
	    }
	    /* Still carried and on the Swill list: it couldn't be poured. */
	    Predicate<WItem> stuck = w -> listed.test(w) && Swill.swills(ctx.areas, BotContext.itemname(w), BotContext.q(w));
	    if(Inv.units(ctx, stuck) > 0)
		throw(new IllegalStateException(Inv.units(ctx, stuck) + " item(s) on the Swill list couldn't be poured (swill full or missing?); stopping rather than dump them"));
	}
	/* Only what is on the Dump list is dumped (also
	 * copies below a Dump list cut-off); the rest goes to the Overflow
	 * areas' containers ("unhoused items"), nearest first. */
	DumpList dl = DumpList.get();
	Predicate<WItem> todump = w -> want.test(w) && (dl.dumps(BotContext.itemname(w)) || dl.dumpslow(BotContext.itemname(w), BotContext.q(w)));
	if(Inv.units(ctx, todump) > 0) {
	    Set<Integer> dz = new LinkedHashSet<>();
	    for(Areas.Area z : ctx.areas.all()) {
		if(z.has("dump", null))
		    dz.add(z.id);
	    }
	    if(dz.isEmpty())
		throw(new IllegalStateException("No Dumping zone for " + Inv.units(ctx, todump) + " Dump-list item(s); they stay in the inventory"));
	    Storing.dump(ctx, Storing.nearest(ctx, dz), todump);
	}
	if(Inv.units(ctx, want) > 0) {
	    Set<Integer> ovl = new LinkedHashSet<>();
	    for(Areas.Area o : ctx.areas.all()) {
		if(o.has("overflow", null))
		    ovl.add(o.id);
	    }
	    while(!ovl.isEmpty() && (Inv.units(ctx, want) > 0)) {
		ctx.check();
		Areas.Area o = Storing.nearest(ctx, ovl);
		ovl.remove(o.id);
		Area tiles;
		try {
		    tiles = ctx.arrive(o);
		} catch(RuntimeException e) {
		    if(e instanceof BotContext.Stopped)
			throw(e);
		    ctx.log("InvMan: can't reach the Overflow area %s: %s", o.name, e.getMessage());
		    continue;
		}
		int n0 = Inv.units(ctx, want);
		Storing.deposit(ctx, tiles, want, Storing.DEFCONTAINERS, null);
		ctx.log("InvMan: %d item(s) into the Overflow area %s%s", n0 - Inv.units(ctx, want), o.name, (Inv.units(ctx, want) > 0) ? " (full)" : "");
	    }
	    if(Inv.units(ctx, want) > 0) {
		Set<String> left = new TreeSet<>();
		for(WItem w : ctx.items(ctx.maininv())) {
		    if(want.test(w))
			left.add(Inv.shortname(BotContext.itemname(w)));
		}
		throw(new IllegalStateException("Nowhere for " + Inv.units(ctx, want) + " item(s) (" + String.join(", ", left) + "): no Storage area, not on the Swill or Dump list, and no Overflow area with room; they stay in the inventory"));
	    }
	}
    }

    /* Barrel Storage area: empties the lowest-quality barrel while over the limit. Returns how many. */
    static int barrels(BotContext ctx, Areas.Area s, String pat, int lim, int keep, boolean dry) {
	Area tiles = ctx.arrive(s);
	List<SeedSort.Bar> bars = SeedSort.survey(ctx, tiles, pat);
	double total = 0;
	for(SeedSort.Bar b : bars) {
	    if(!b.other && !b.empty())
		total += b.amount;
	}
	ctx.log("InvMan: %s holds %.0f %s in barrels, limit %d%s", s.name, total, Inv.shortname(pat), lim, (keep > 0) ? (", keeps " + keep) : "");
	int n = 0;
	Set<SeedSort.Bar> done = new HashSet<>();
	while(total > lim) {
	    ctx.check();
	    SeedSort.Bar low = null;
	    for(SeedSort.Bar b : bars) {
		if(!b.other && !b.empty() && !done.contains(b) && ((low == null) || (b.q < low.q)))
		    low = b;
	    }
	    if(low == null)
		break;
	    done.add(low);
	    if(total - low.amount < keep) {
		ctx.log("InvMan: emptying the lowest barrel (%s) would leave %.0f, under the keep amount %d; left as it is", low, total - low.amount, keep);
		break;
	    }
	    if(dry) {
		ctx.log("InvMan: would empty the barrel at %s (%s) with its Empty button", low.g.rc, low);
		total -= low.amount;
		n++;
		continue;
	    }
	    ctx.note("Emptying the barrel at %s (%s)", low.g.rc, low);
	    Swill.emptywindow(ctx, low.g, GameFacts.s("win.barrel"));
	    double was = low.amount;
	    SeedSort.read(ctx, low, pat);
	    if(!low.empty() && (low.amount > 0)) {
		ctx.log("InvMan: the barrel at %s still holds %.0f after Empty; stopping here", low.g.rc, low.amount);
		break;
	    }
	    ctx.log("InvMan: emptied the barrel at %s (%.0f %s thrown away)", low.g.rc, was, Inv.shortname(pat));
	    total -= was;
	    n++;
	}
	return(n);
    }

    /*
     * Stockpile Storage area: more piles than most: piles that
     * aren't full are emptied first, smallest first, then full ones, until
     * the number is down to most; what comes out goes to swill, then the
     * Dumping zone. Never below keep. Returns how many piles were cleared.
     */
    static int piles(BotContext ctx, Areas.Area s, String pat, Predicate<String> isit, int most, int keep, boolean dry) {
	Area tiles = ctx.arrive(s);
	PileRoom.Count cnt = PileRoom.count(ctx, tiles, pat, "InvMan");
	String tx = cnt.text(PileRoom.word(pat));
	ctx.log("InvMan: %s has %s, most %d piles%s", s.name, tx, most, (keep > 0) ? (", keeps " + keep) : "");
	Notify.info("Manage inventory: %s holds %s", s.name, tx);
	List<Pile> ps = new ArrayList<>(cnt.piles);
	/* Never below keep, going by the least the area may hold. */
	long total = cnt.least;
	/* Not full first, piles read from their window (reachable) before ones judged by look, smallest first. */
	ps.sort(Comparator.comparing((Pile p) -> p.full()).thenComparing(p -> !p.opened).thenComparingInt(p -> p.count));
	int n = 0;
	Predicate<WItem> want = w -> isit.test(BotContext.itemname(w));
	while(ps.size() > most) {
	    ctx.check();
	    Pile p = ps.remove(0);
	    if((keep > 0) && (total < 0)) {
		ctx.log("InvMan: how much %s holds is unknown, so a pile can't be cleared without risking the keep amount %d; left as it is", s.name, keep);
		break;
	    }
	    if((keep > 0) && (total - p.most < keep)) {
		ctx.log("InvMan: clearing the pile at %s (%s) could leave %d, under the keep amount %d; left as it is", p.rc, p, total - p.most, keep);
		break;
	    }
	    if(dry) {
		ctx.log("InvMan: would clear the %s pile at %s (%s) to %s", p.full() ? "full" : "partly full", p.rc, p, rest(pat));
		total -= p.most;
		n++;
		continue;
	    }
	    ctx.note("Clearing the pile at %s (%s)", p.rc, p);
	    int out = 0;
	    for(int trip = 0; trip < 50; trip++) {
		ctx.check();
		tiles = ctx.arrive(s);
		final Area ft = tiles;
		if(ctx.gobs(g -> g.id == p.id).isEmpty())
		    break;
		int c0 = Inv.units(ctx, want);
		Taking.frompiles(ctx, ft, isit, () -> Integer.MAX_VALUE / 2, g -> g.id == p.id);
		int got = Inv.units(ctx, want) - c0;
		out += Math.max(0, got);
		if(Inv.units(ctx, want) > 0)
		    deliver(ctx, want, false);
		if((got <= 0) && !ctx.gobs(g -> g.id == p.id).isEmpty())
		    break;
	    }
	    if(!ctx.gobs(g -> g.id == p.id).isEmpty()) {
		ctx.log("InvMan: nothing more came out of the pile at %s (not reached, or the rest has nowhere to go); on to the next", p.rc);
		total -= out;
		continue;
	    }
	    total -= p.most;
	    n++;
	    ctx.log("InvMan: cleared the pile at %s (%s)", p.rc, p);
	}
	return(n);
    }
}
