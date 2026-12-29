package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;
import static haven.bot.scripts.PileRoom.*;

/*
 * manage quality=AREA,AREA dry=yes   (alias: swill)
 *  1. Put items over their keep amount go to Storage, swill, dump or overflow.
 *  2. Storage areas over their limit or Fill % are trimmed, lowest quality first.
 *  3. Quality seed chests are merged, halved and packed.
 *  4. Empty Drinking hub barrels are filled with milk.
 */
public class ManageBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	/* A summary of what went to swill and the dump, also when the run stops early. */
	Tally.start();
	notes.clear();
	movedout = -1;
	try {
	    run0(ctx, args);
	} finally {
	    List<String> sum = Tally.stop();
	    List<String> post = new ArrayList<>();
	    post.add((movedout >= 0) ? String.format("📦 **Manage inventory: %d item%s moved out**", movedout, (movedout == 1) ? "" : "s")
		     : "📦 **Manage inventory**");
	    /* The season, its day out of its length, and the game time. */
	    String cal = TileLog.calendar(ctx);
	    if(!cal.isEmpty()) {
		ctx.log("%s", cal);
		post.add("📅 " + cal);
	    }
	    /* "Swill:" then "  30 carrots with a quality spread of 10-14": "**Swill:** 30 carrots (q10–14), ...". */
	    String dest = null;
	    List<String> items = new ArrayList<>();
	    for(String ln : sum) {
		ctx.log("%s", ln);
		if(ln.startsWith("  ")) {
		    java.util.regex.Matcher m = TALLY.matcher(ln.trim());
		    items.add(m.matches() ? (m.group(1) + (m.group(2).equals("unknown") ? "" : (" (q" + m.group(2).replace("-", "–") + ")"))) : ln.trim());
		} else {
		    if(dest != null)
			post.add("**" + dest + "** " + String.join(", ", items));
		    dest = ln;
		    items.clear();
		}
	    }
	    if(dest != null)
		post.add("**" + dest + "** " + String.join(", ", items));
	    post.addAll(notes);
	    if((post.size() > 1) || (movedout > 0))
		Notify.post("manage", post);
	    notes.clear();
	    movedout = -1;
	}
    }

    private static final java.util.regex.Pattern TALLY = java.util.regex.Pattern.compile("(.+) with a quality spread of (.+)");
    /* This run's lines for the #information post (pile counts, cisterns) and the items moved out (-1: not finished). */
    static final List<String> notes = new ArrayList<>();
    private static int movedout = -1;

    private void run0(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	int moved = 0, trimmed = 0, barrels = 0, piles = 0;
	/* House Storage areas not walked through yet: once now, to find their floors. */
	HouseStore.ensure(ctx, null);

	/* 1: above keep amounts, into Storage. */
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(Areas.QSEEDS, null) || a.has(Areas.EXCESS, null) || a.has(Areas.STORAGE, null))
		continue;
	    /* A seed area that feeds only Swill fields sends what it doesn't keep to swill. */
	    try(FieldLinks.Scope sc = FieldLinks.swillonly(KeepBest.bulk(a) && FieldLinks.swillseeds(ctx.areas, a))) {
	    for(String e : new ArrayList<>(a.put)) {
		ctx.check();
		String pat = Areas.itempat(e);
		int keep = Areas.keep(e);
		/* A bulk area without a typed amount keeps what its linked fields take. */
		if((keep <= 0) && KeepBest.bulk(a))
		    keep = FieldLinks.need(ctx.areas, a, pat);
		if(keep <= 0)
		    continue;
		Area tiles = ctx.arrive(a);
		/* A bulk area with chests keeps the best in them; the barrels empty. */
		if(KeepBest.bulk(a) && !pat.startsWith(Areas.PILEGROUP) && KeepBest.chests(ctx, tiles)) {
		    moved += KeepBest.settle(ctx, a, pat, keep, w -> false, true, dry);
		    continue;
		}
		Predicate<String> isit = nm -> Areas.matchpat(pat, nm);
		Map<Long, List<double[]>> seen = new HashMap<>();
		int have = Surplus.stock(ctx, tiles, isit, pat, seen, !dry);
		int extra = have - keep;
		ctx.log("InvMan: %s holds %d %s, keeps %d%s", a.name, have, Inv.shortname(pat), keep, (extra > 0) ? (": " + extra + " to move out") : "");
		if(extra <= 0)
		    continue;
		if(dry) {
		    List<String> to = new ArrayList<>();
		    for(Areas.Area s : FieldLinks.toswill() ? Collections.<Areas.Area>emptyList() : ctx.areas.storageareas(ctx.lc, pat, -1))
			to.add(s.name + " (" + Areas.storagekind(s) + ")");
		    ctx.log("InvMan: would go to %s", to.isEmpty() ? ("no Storage area lists it, so " + rest(pat)) : (String.join(", ", to) + ", then " + rest(pat)));
		    continue;
		}
		moved += Surplus.takeout(ctx, a, isit, pat, extra, seen, w -> Storing.away(ctx, w, true));
	    }
	    }
	}

	/* House Storage areas: every item brought down to its share of the house's squares. */
	for(Areas.Area h : ctx.areas.houses()) {
	    ctx.check();
	    trimmed += HouseStore.trim(ctx, h, dry);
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
	    /* Containers kept at most their Fill % full, lowest quality out. */
	    if(Areas.KCONTAINERS.equals(kind) && (Areas.storefill(s) > 0))
		trimmed += fill(ctx, s, Areas.storefill(s), dry);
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
		    int have = Surplus.stock(ctx, tiles, isit, pat, seen, !dry);
		    int over = have - Math.max(lim, keep);
		    ctx.log("InvMan: %s holds %d %s, limit %d%s%s", s.name, have, Inv.shortname(pat), lim, (keep > lim) ? (", keeps " + keep) : "",
			    (over > 0) ? (": " + over + " lowest to " + rest(pat)) : "");
		    if((over > 0) && !dry)
			trimmed += Surplus.takeout(ctx, s, isit, pat, over, seen, w -> Storing.away(ctx, w, false));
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
	Surplus.forgetcarried();
	for(String qn : qnames) {
	    ctx.check();
	    Areas.Area a = ctx.areas.byname(qn);
	    if(a == null) {
		ctx.log("InvMan: no area called \"%s\" (quality seeds)", qn);
		continue;
	    }
	    qchest += Surplus.halve(ctx, a, dry);
	}
	/* What the chests gave up is carried along the row and delivered in one round. */
	Surplus.delivered(ctx);

	/* 4: troughs in the Swill trough areas by the fields: carried to their Swill area, emptied, put back. */
	int ftr = Swill.collect(ctx, dry);
	/* 5: empty Drinking hub barrels filled from the fullest Milk source cistern. */
	int hub = HubFill.run(ctx, dry);
	if(dry) {
	    ctx.log("InvMan: plan only, nothing moved");
	} else {
	    ctx.log("InvMan: done; %d moved out above keep amounts, %d trimmed from Storage, %d barrel(s) emptied, %d pile(s) cleared, %d taken from quality chests, %d field swill trough(s) emptied, %d hub barrel(s) filled with milk", moved, trimmed, barrels, piles, qchest, ftr, hub);
	    /* The #information line the swill bot posted (swill totals over time). */
	    boolean swillarea = false;
	    for(Areas.Area a : ctx.areas.all())
		swillarea |= a.has("swill", null);
	    movedout = moved + trimmed + qchest;
	    if(swillarea)
		notes.add(Surplus.swillinfo(ctx));
	}
    }

    /* Inventory squares an item takes. */
    private static int squares(WItem w) {
	Coord sz = w.sz.add(Inventory.sqsz).sub(1, 1).div(Inventory.sqsz);
	return(Math.max(1, sz.x * sz.y));
    }

    /*
     * Opens every container in area s and counts: {squares in all, squares used, containers that couldn't be
     * opened}. Each stack of the items pats is added to stacks as {quality, units, squares, which item, tag},
     * and to seen (per item: container, its stacks) for taking out afterwards.
     */
    static int[] scan(BotContext ctx, Areas.Area s, List<String> pats, List<Map<Long, List<double[]>>> seen, List<double[]> stacks, int tag, boolean dry) {
	int total = 0, used = 0, missed = 0, unopened = 0;
	Area tiles = ctx.arrive(s);
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)))) {
	    ctx.check();
	    /* Empty by its look and of a known size: counted as that many free squares without opening it
	     * (about 200 empty cupboards were opened each night, 3.5 s apiece; owner, 2026-12-28). */
	    int known = FullLooks.looksempty(c) ? FullLooks.squares(BotContext.resname(c)) : 0;
	    if(known > 0) {
		total += known;
		unopened++;
		continue;
	    }
	    if(!ctx.approach(c, 1.5 * MCache.tilesz.x)) {
		missed++;
		continue;
	    }
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		missed++;
		continue;
	    }
	    Storing.waitloaded(ctx, inv);
	    FullLooks.sawcontents(c, ctx.items(inv).isEmpty());
	    if(!dry)
		StackUp.run(ctx, inv);
	    total += inv.isz.x * inv.isz.y;
	    for(WItem w : ctx.items(inv)) {
		int sq = squares(w);
		used += sq;
		String nm = BotContext.itemname(w);
		if(nm == null)
		    continue;
		for(int i = 0; i < pats.size(); i++) {
		    if(Areas.matchpat(pats.get(i), nm)) {
			double[] st = {BotContext.q(w), BotContext.units(w)};
			stacks.add(new double[] {st[0], st[1], sq, i, tag});
			seen.get(i).computeIfAbsent(c.id, k -> new ArrayList<>()).add(st);
			break;
		    }
		}
	    }
	    ctx.closewait(inv);
	}
	if(unopened > 0)
	    ctx.log("InvMan: %d container(s) in %s look empty and were counted without opening", unopened, s.name);
	return(new int[] {total, used, missed});
    }

    /*
     * A containers Storage area over its Fill %: the squares of all its
     * containers are counted, and the lowest-quality stacks of its Put items,
     * across the whole area, go out (swill, Dumping zone or Overflow) until
     * it is at or just below. Returns how many units went.
     */
    static int fill(BotContext ctx, Areas.Area s, int pct, boolean dry) {
	List<String> pats = new ArrayList<>();
	for(String e : s.put) {
	    String p = Areas.itempat(e);
	    if(!pats.contains(p))
		pats.add(p);
	}
	List<Map<Long, List<double[]>>> seen = new ArrayList<>();
	for(int i = 0; i < pats.size(); i++)
	    seen.add(new HashMap<>());
	/* Each stack of a Put item: {quality, units, squares, which Put item}. */
	List<double[]> stacks = new ArrayList<>();
	int[] r = scan(ctx, s, pats, seen, stacks, 0, dry);
	int total = r[0], used = r[1], missed = r[2];
	if(total == 0) {
	    ctx.log("InvMan: %s has no containers that could be read; Fill %% not checked", s.name);
	    return(0);
	}
	int max = total * pct / 100, over = used - max;
	ctx.log("InvMan: %s's containers use %d of %d squares (%d%%), keeps %d%%%s%s", s.name, used, total, used * 100 / total, pct,
		(over > 0) ? (": " + over + " square(s) of the lowest quality to go") : "",
		(missed > 0) ? (" (" + missed + " container(s) couldn't be opened, not counted)") : "");
	if(over <= 0)
	    return(0);
	stacks.sort(Comparator.comparingDouble(st -> st[0]));
	int[] need = new int[pats.size()];
	int freed = 0;
	for(double[] st : stacks) {
	    if(freed >= over)
		break;
	    need[(int)st[3]] += (int)st[1];
	    freed += (int)st[2];
	}
	if(freed < over)
	    ctx.log("InvMan: only %s's Put items go out; %d square(s) are held by other things, so it stays over %d%%", s.name, over - freed, pct);
	int sent = 0;
	for(int i = 0; i < pats.size(); i++) {
	    if(need[i] <= 0)
		continue;
	    String pat = pats.get(i);
	    if(dry) {
		ctx.log("InvMan: would take the lowest %d %s out of %s, to %s", need[i], Inv.shortname(pat), s.name, rest(pat));
		continue;
	    }
	    Predicate<String> isit = nm -> Areas.matchpat(pat, nm);
	    sent += Surplus.takeout(ctx, s, isit, pat, need[i], seen.get(i), w -> Storing.away(ctx, w, false));
	}
	return(sent);
    }

    /* Destination after Storage: swill, Dumping zone or Overflow. */
    static String rest(String pat) {
	if(SwillList.get().listed(pat))
	    return("swill (the Dumping zone below every Swill area's cut-off)");
	if(DumpList.get().dumps(pat))
	    return("the Dumping zone (on the Dump list)");
	return("an Overflow area (not on the Swill or Dump list)");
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
	notes.add(s.name + ": " + cnt.posttext(PileRoom.word(pat)));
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
		    Storing.away(ctx, want, false);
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
