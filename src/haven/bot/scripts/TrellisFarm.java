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
    /* Store when this few free squares are left. */
    private static final int RESERVE = 5;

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
	    while(true) {
		ctx.check();
		final Area ft = tiles;
		List<List<Gob>> cols = columns(ctx.gobs(BotContext.inarea(ft).and(g -> trellis.equals(BotContext.resname(g)))));
		List<Gob> col = null;
		List<Gob> rp = null;
		double best = Double.MAX_VALUE;
		Coord2d me = ctx.mypos();
		for(List<Gob> c : cols) {
		    if(skip.contains(c.get(0).id))
			continue;
		    List<Gob> r = ripe(ctx, c, k);
		    if(r.isEmpty())
			continue;
		    double d = (me == null) ? 0 : Math.min(c.get(0).rc.dist(me), c.get(c.size() - 1).rc.dist(me));
		    if(d < best) {
			best = d;
			col = c;
			rp = r;
		    }
		}
		if(col == null)
		    break;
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
		int got = column(ctx, col, rp, k);
		if(got <= 0) {
		    ctx.log("Farm: the column of %d trellises at %s wasn't harvested; leaving it", col.size(), BotContext.tileof(col.get(0).rc));
		    skip.add(col.get(0).id);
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

    /*
     * One column: stand at a long side of its nearer end, Shift+right-click a ripe plant, and select
     * the column's tiles. The cue it is done: no ripe plant left in the column (or the inventory
     * short of room), then the character at rest. Returns the plants harvested, -1 if it didn't start.
     */
    private static int column(BotContext ctx, List<Gob> col, List<Gob> rp, Kind k) {
	Coord2d me = ctx.mypos();
	Gob end = col.get(0);
	if((me != null) && (col.get(col.size() - 1).rc.dist(me) < end.rc.dist(me)))
	    end = col.get(col.size() - 1);
	ctx.note("Harvesting a column of %d trellises (%d ripe)", col.size(), rp.size());
	if(!TrellisQualityBot.toside(ctx, end))
	    ctx.note("Couldn't stand beside a long side of the trellis at %s; letting the game walk there", end.rc);
	Gob p = rp.get(0);
	me = ctx.mypos();
	for(Gob g : rp) {
	    if((me != null) && (g.rc.dist(me) < p.rc.dist(me)))
		p = g;
	}
	Area at = tiles(col);
	ctx.clickgob(p, 3, UI.MOD_SHIFT);
	if(!ctx.selectarea(at, UI.MOD_SHIFT, 3000)) {
	    ctx.closemenu();
	    return(-1);
	}
	ctx.waitstart(1500);
	long cap = 10000 + 5000L * col.size();
	ctx.waitfor(() -> {
		if(ctx.moving() || ctx.busy())
		    ctx.touch();
		return(ripe(ctx, col, k).isEmpty() || full(ctx));
	    }, cap);
	ctx.waitquiet(800, 30000);
	return(rp.size() - ripe(ctx, col, k).size());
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
