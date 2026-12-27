package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.Predicate;
import static haven.bot.scripts.TrellisQualityBot.Kind;

/*
 * Bulk farming for trellis plants that stay after a harvest (grapes, hops, peppercorn), run by the
 * farm bot for a field whose crop is one of them. Seen in the owner's recording, 2026-12-17: the
 * scythe goes in the hands, then a Shift+right-click on a ripe plant and an area selected over one
 * column of trellises; the game walks the free side of the column and harvests it, 3 rows a swing.
 * The harvest is stored by the normal bulk rules. The plants stay, so nothing is replanted; an empty
 * trellis is planted with one item from bulk storage. What the hands held at the start goes back on.
 * Design: notes ideas/trellis-quality.md, "Bulk trellis farming".
 */
public class TrellisFarm {
    /* Stop harvesting and store when this few free squares are left (owner: 8). */
    private static final int RESERVE = 8;

    /* The trellis crop called s, or null. */
    static Kind kind(String s) {
	return(((s == null) || s.isEmpty()) ? null : TrellisQualityBot.kind(s));
    }

    /* Peas, cucumber, wild gourd: they go when harvested, and aren't farmed yet. */
    static boolean gone(String s) {
	String n = (s == null) ? "" : s.toLowerCase().replaceAll("[^a-z]", "");
	return(n.startsWith("pea") || n.startsWith("cucumber") || n.contains("gourd"));
    }

    /* The columns of trellises: one tile wide, along the trellises' long side, unbroken. */
    static List<List<Gob>> columns(List<Gob> trs) {
	Map<String, List<Gob>> lines = new TreeMap<>();
	for(Gob t : trs) {
	    Coord tc = BotContext.tileof(t.rc);
	    /* The sides are along the angle; the column runs across it. */
	    boolean sidesx = Math.abs(Math.cos(t.a)) >= Math.abs(Math.sin(t.a));
	    String key = sidesx ? ("x" + tc.x) : ("y" + tc.y);
	    lines.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
	}
	List<List<Gob>> ret = new ArrayList<>();
	for(Map.Entry<String, List<Gob>> e : lines.entrySet()) {
	    boolean alongy = e.getKey().startsWith("x");
	    List<Gob> l = e.getValue();
	    l.sort(Comparator.comparingInt(g -> alongy ? BotContext.tileof(g.rc).y : BotContext.tileof(g.rc).x));
	    List<Gob> cur = new ArrayList<>();
	    int last = Integer.MIN_VALUE;
	    for(Gob g : l) {
		int at = alongy ? BotContext.tileof(g.rc).y : BotContext.tileof(g.rc).x;
		if(!cur.isEmpty() && (at > last + 1)) {
		    ret.add(cur);
		    cur = new ArrayList<>();
		}
		cur.add(g);
		last = at;
	    }
	    if(!cur.isEmpty())
		ret.add(cur);
	}
	return(ret);
    }

    /* The tiles a column stands on. */
    static Area tiles(List<Gob> col) {
	Coord ul = null, br = null;
	for(Gob g : col) {
	    Coord tc = BotContext.tileof(g.rc);
	    ul = (ul == null) ? tc : Coord.of(Math.min(ul.x, tc.x), Math.min(ul.y, tc.y));
	    br = (br == null) ? tc : Coord.of(Math.max(br.x, tc.x), Math.max(br.y, tc.y));
	}
	return(Area.corni(ul, br));
    }

    /* Ripe plants of the crop on a column's trellises. */
    static List<Gob> ripe(BotContext ctx, List<Gob> col, Kind k) {
	List<Gob> ret = new ArrayList<>();
	for(Gob t : col) {
	    Gob p = TrellisQualityBot.planton(ctx, t, k.gob());
	    if((p != null) && (CropMarker.stage(p) >= k.ripe))
		ret.add(p);
	}
	return(ret);
    }

    static boolean full(BotContext ctx) {
	return(ctx.freeslots(ctx.maininv()) <= RESERVE);
    }

    static void store(BotContext ctx, Kind k, Map<String, double[]> hq) throws Exception {
	Set<String> it = Collections.singleton(k.item);
	if(Inv.units(ctx, it) == 0)
	    return;
	FarmBot.tally(ctx, it, hq);
	ctx.note("Storing the %s", k.title.toLowerCase());
	Farming.store(ctx, it);
    }

    static void field(BotContext ctx, Map<String, String> args, Areas.Area area, Kind k, boolean doharvest, boolean doreplant, FarmBot.Result res) throws Exception {
	String trellis = GameFacts.s("obj.trellis");
	ctx.log("Farm: %s in %s (bulk, trellises, ripe at stage %d)", k.title, area.name, k.ripe);
	Area tiles = ctx.arrive(area);
	final Area ft = tiles;
	ctx.waitfor(() -> !ctx.gobs(BotContext.inarea(ft).and(g -> trellis.equals(BotContext.resname(g)))).isEmpty(), 5000);
	Map<String, double[]> hq = new TreeMap<>();
	int harvested = 0;
	if(doharvest) {
	    List<Gob> plants = ctx.gobs(BotContext.inarea(tiles).and(g -> k.gob().equals(BotContext.resname(g))));
	    int ripen = 0;
	    for(Gob g : plants) {
		if(CropMarker.stage(g) >= k.ripe)
		    ripen++;
	    }
	    boolean ok = ripen > 0;
	    if(ok && (ripen < plants.size()) && !FarmBot.arg(args, "whole", "yes").toLowerCase().startsWith("n")) {
		if(FarmBot.unfinished(area)) {
		    ctx.log("Farm: %d of %d plants ripe in %s, but a harvest here was left half done: finishing it", ripen, plants.size(), area.name);
		} else {
		    ctx.log("Farm: %d of %d plants ripe in %s; waiting until all are ripe (Only harvest when the whole field is ripe)", ripen, plants.size(), area.name);
		    ok = false;
		    FarmBot.recheck(ctx, args, area, area.name, ripen, plants.size(), "farm");
		}
	    }
	    if(ok)
		harvested = harvest(ctx, area, k, hq);
	    else if(ripen == 0)
		ctx.log("Farm: nothing ripe in %s", area.name);
	} else {
	    harvested = res.harvested;
	    hq = res.hq;
	}
	res.harvested = harvested;
	res.hq = hq;
	int planted = 0;
	if(doreplant)
	    planted = plantempty(ctx, area, k);
	if(doharvest || doreplant) {
	    double[] h = hq.get(k.item);
	    if((h != null) && (h[0] <= 0))
		h = null;
	    Notify.post("farm", FarmBot.post(k.title, area.name, h, harvested, null, planted));
	    boolean hh = h != null;
	    History.add(History.BULK, k.title, area.name,
			hh ? History.num(h[1] / h[0]) : "", hh ? History.num(h[2]) : "", hh ? History.num(h[3]) : "", Integer.toString(harvested),
			"", "", "", Integer.toString(planted));
	}
	if(doharvest)
	    FarmBot.unfinished(area, false);
    }

    /* Harvests every column with a ripe plant, the scythe in the hands. Returns the plants harvested. */
    private static int harvest(BotContext ctx, Areas.Area area, Kind k, Map<String, double[]> hq) throws Exception {
	String trellis = GameFacts.s("obj.trellis");
	Predicate<String> scythe = r -> Inv.shortname(r).contains(GameFacts.s("item.scythe"));
	List<String> hands = EquipSets.inhands(ctx);
	FarmBot.unfinished(area, true);
	int harvested = 0;
	try {
	    String err = EquipSets.wear(ctx, scythe, "scythe");
	    if(err != null)
		ctx.log("Farm: harvesting without a scythe (%s)", err);
	    Area tiles = ctx.arrive(area);
	    Set<Long> skip = new HashSet<>();
	    /* The column being worked: after a trip to store, the harvest goes on there. */
	    long last = -1;
	    /* Where ripe plants were last seen, and the plants of columns given up on. */
	    List<Coord2d> seen = new ArrayList<>();
	    Set<Long> left = new HashSet<>();
	    while(true) {
		ctx.check();
		final Area ft = tiles;
		List<List<Gob>> cols = columns(ctx.gobs(BotContext.inarea(ft).and(g -> trellis.equals(BotContext.resname(g)))));
		List<Gob> col = null;
		List<Gob> rp = null;
		double best = Double.MAX_VALUE;
		Coord2d me = ctx.mypos();
		/* Every plant in sight settles what is remembered about its spot: ripe, or not any more. */
		for(Gob g : ctx.gobs(BotContext.inarea(ft).and(g -> k.gob().equals(BotContext.resname(g))))) {
		    seen.removeIf(c -> c.dist(g.rc) <= TrellisQualityBot.SAME);
		    if((CropMarker.stage(g) >= k.ripe) && !left.contains(g.id))
			seen.add(g.rc);
		}
		for(List<Gob> c : cols) {
		    if(skip.contains(c.get(0).id))
			continue;
		    List<Gob> r = ripe(ctx, c, k);
		    if(r.isEmpty())
			continue;
		    double d = (c.get(0).id == last) ? -1 : (me == null) ? 0 : Math.min(c.get(0).rc.dist(me), c.get(c.size() - 1).rc.dist(me));
		    if(d < best) {
			best = d;
			col = c;
			rp = r;
		    }
		}
		/*
		 * Ripe plants seen earlier that have gone out of sight aren't harvested (seen 2026-12-27: two
		 * left at the far end of a 55 tile column): go and look before finishing.
		 */
		Coord2d away = null;
		if(col == null) {
		    for(Coord2d c : seen) {
			if((me == null) || (away == null) || (c.dist(me) < away.dist(me)))
			    away = c;
		    }
		    if(away == null)
			break;
		} else {
		    last = col.get(0).id;
		}
		if(full(ctx)) {
		    ctx.note("Inventory nearly full: storing the harvest");
		    store(ctx, k, hq);
		    tiles = ctx.arrive(area);
		    if(full(ctx)) {
			ctx.log("Farm: the inventory is still full after storing (no room in storage?); stopping the harvest");
			break;
		    }
		    continue;
		}
		if(away != null) {
		    ctx.note("A ripe plant at %s is out of sight: going back to look", BotContext.tileof(away));
		    final Coord2d fa = away;
		    Predicate<Gob> there = g -> k.gob().equals(BotContext.resname(g)) && (g.rc.dist(fa) <= TrellisQualityBot.SAME);
		    ctx.walk(away, 3 * MCache.tilesz.x);
		    ctx.waitfor(() -> !ctx.gobs(there).isEmpty(), 3000);
		    if(ctx.gobs(there).isEmpty()) {
			ctx.log("Farm: the ripe plant seen at %s can't be found again; leaving it", BotContext.tileof(away));
			seen.remove(away);
		    }
		    continue;
		}
		int got = column(ctx, col, rp, k);
		if(got <= 0) {
		    ctx.log("Farm: the column of %d trellises at %s wasn't harvested; leaving it", col.size(), BotContext.tileof(col.get(0).rc));
		    skip.add(col.get(0).id);
		    for(Gob g : rp)
			left.add(g.id);
		}
		harvested += Math.max(0, got);
	    }
	    ctx.log("Farm: harvested %d %s plant(s)", harvested, k.title);
	    store(ctx, k, hq);
	} finally {
	    /* What the hands held at the start goes back on. */
	    List<String> want = new ArrayList<>(hands);
	    for(String r : EquipSets.inhands(ctx))
		want.remove(r);
	    for(String r : want) {
		String err = EquipSets.wearone(ctx, r::equals, hands::contains, Inv.shortname(r), true);
		if(err != null)
		    ctx.log("Farm: couldn't put the %s back on: %s", Inv.shortname(r), err);
	    }
	}
	return(harvested);
    }

    /* Most tiles one selection covers: a long one was seen to stop after the first swing. */
    static final int MAXSEL = 10;

    /* Does the column run along y (its trellises' sides face east and west)? */
    static boolean alongy(List<Gob> col) {
	Area a = tiles(col);
	if(a.sz().y != a.sz().x)
	    return(a.sz().y > a.sz().x);
	Gob g = col.get(0);
	return(Math.abs(Math.cos(g.a)) >= Math.abs(Math.sin(g.a)));
    }

    /*
     * One column. Each pass: stand beside the trellis of the nearest ripe plant, Shift+right-click
     * it, and select up to MAXSEL tiles of the column from its tile, toward the side with more ripe
     * plants. The game harvests and stops by itself (seen: after one swing in a long column with
     * some plants unripe); once the character is at rest the next pass starts. Done when no plant
     * in the column is ripe, the inventory is short of room, or two passes in a row harvest nothing.
     * Returns the plants harvested, -1 if none.
     */
    private static int column(BotContext ctx, List<Gob> col, List<Gob> rp0, Kind k) {
	int start = rp0.size();
	Area all = tiles(col);
	boolean ay = alongy(col);
	ctx.note("Harvesting a column of %d trellises (%d ripe)", col.size(), start);
	int fails = 0, left = start;
	for(int pass = 0; (pass < start + 5) && (fails < 2); pass++) {
	    ctx.check();
	    List<Gob> rp = ripe(ctx, col, k);
	    if(rp.isEmpty() || full(ctx))
		break;
	    Coord2d me = ctx.mypos();
	    Gob p = rp.get(0);
	    for(Gob g : rp) {
		if((me != null) && (g.rc.dist(me) < p.rc.dist(me)))
		    p = g;
	    }
	    Gob t = TrellisQualityBot.trellisof(ctx, p);
	    if(!TrellisQualityBot.toside(ctx, (t != null) ? t : p))
		ctx.note("Couldn't stand beside a long side of the trellis at %s; letting the game walk there", p.rc);
	    p = TrellisQualityBot.byid(ctx, p.id);
	    if((p == null) || (CropMarker.stage(p) < k.ripe))
		continue;
	    /* From the plant's tile, toward the end with more ripe plants. */
	    Coord pt = BotContext.tileof(p.rc);
	    int at = ay ? pt.y : pt.x, lo = ay ? all.ul.y : all.ul.x, hi = (ay ? all.br.y : all.br.x) - 1;
	    int up = 0, down = 0;
	    for(Gob g : rp) {
		Coord gt = BotContext.tileof(g.rc);
		int v = ay ? gt.y : gt.x;
		if(v > at) up++;
		if(v < at) down++;
	    }
	    int a0 = (up >= down) ? at : Math.max(lo, at - MAXSEL + 1);
	    int a1 = (up >= down) ? Math.min(hi, at + MAXSEL - 1) : at;
	    Area sel = ay ? Area.corni(Coord.of(pt.x, a0), Coord.of(pt.x, a1)) : Area.corni(Coord.of(a0, pt.y), Coord.of(a1, pt.y));
	    ctx.clickgob(p, 3, UI.MOD_SHIFT);
	    if(!ctx.selectarea(sel, UI.MOD_SHIFT, 3000)) {
		ctx.closemenu();
		ctx.log("Farm: no area cursor after Shift+right-clicking the plant at %s", pt);
		fails++;
		continue;
	    }
	    /*
	     * Until the character has been at rest 1.5 s after starting (3 s if it never starts); stopped
	     * at once when the inventory is down to RESERVE free, watched from the click on (seen: a swing
	     * gives several squares' worth, so the start isn't waited out unwatched).
	     */
	    long t0 = System.currentTimeMillis(), end = t0 + 120000, since = t0;
	    boolean started = false;
	    while(System.currentTimeMillis() < end) {
		ctx.check();
		if(full(ctx)) {
		    ctx.note("%d free squares left: stopping the harvest to store", ctx.freeslots(ctx.maininv()));
		    ctx.stopaction();
		    ctx.waitfor(() -> !ctx.moving() && !ctx.busy(), 5000);
		    break;
		}
		if(ctx.busy()) {
		    ctx.touch();
		    started = true;
		    since = System.currentTimeMillis();
		} else if(System.currentTimeMillis() - since >= (started ? 1500 : 3000)) {
		    break;
		}
		ctx.sleep(100);
	    }
	    int now = ripe(ctx, col, k).size();
	    if(now < left)
		fails = 0;
	    else
		fails++;
	    left = now;
	}
	/* Only a plant seen below ripe counts: one out of sight may not have been harvested. */
	int got = 0;
	for(Gob g : rp0) {
	    Gob p = TrellisQualityBot.byid(ctx, g.id);
	    if((p != null) && (CropMarker.stage(p) < k.ripe))
		got++;
	}
	return((got > 0) ? got : -1);
    }

    /* Plants each empty trellis with one item from bulk storage. Returns how many. */
    private static int plantempty(BotContext ctx, Areas.Area area, Kind k) throws Exception {
	String trellis = GameFacts.s("obj.trellis");
	Area ft = ctx.arrive(area);
	List<Gob> empty = new ArrayList<>();
	for(Gob t : ctx.gobs(BotContext.inarea(ft).and(g -> trellis.equals(BotContext.resname(g))))) {
	    boolean taken = false;
	    for(Gob g : ctx.gobs(g -> (g.id != t.id) && (g.rc.dist(t.rc) <= TrellisQualityBot.SAME))) {
		String r = BotContext.resname(g);
		taken |= (r != null) && r.startsWith(GameFacts.s("dir.plants"));
	    }
	    if(!taken)
		empty.add(t);
	}
	if(empty.isEmpty())
	    return(0);
	Set<String> it = Collections.singleton(k.item);
	int have = Inv.units(ctx, it);
	if(have < empty.size()) {
	    ctx.log("Farm: %d empty trellis(es) in %s; fetching %s to plant them", empty.size(), area.name, Inv.shortname(k.item));
	    try {
		BulkSource.fetch(ctx, k.item, empty.size() - have);
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(Exception e) {
		ctx.log("Farm: couldn't fetch %s (%s)", Inv.shortname(k.item), e.getMessage());
	    }
	}
	int planted = 0;
	ft = ctx.arrive(area);
	for(Gob t0 : empty) {
	    ctx.check();
	    if(Inv.units(ctx, it) == 0) {
		ctx.log("Farm: nothing more to plant with; %d empty trellis(es) stay empty", empty.size() - planted);
		break;
	    }
	    Gob t = TrellisQualityBot.byid(ctx, t0.id);
	    if(t == null)
		continue;
	    ctx.note("Planting the empty trellis at %s", BotContext.tileof(t.rc));
	    if(TrellisQualityBot.plant(ctx, t, k))
		planted++;
	    else
		ctx.log("Farm: the trellis at %s wasn't planted", BotContext.tileof(t.rc));
	}
	if(planted > 0)
	    ctx.log("Farm: planted %d empty trellis(es)", planted);
	if(Inv.units(ctx, it) > 0)
	    Farming.store(ctx, it, Farming.KEEPALL);
	return(planted);
    }
}
