package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.bot.Locator.Loc;
import java.util.*;

/*
 * honey dry=yes
 * Takes the honey of the beehives into barrels. Fields with "Beehives here" set are visited; a hive
 * in the field or within a few tiles of it that shows honey is right-clicked with a barrel carried
 * (5 l a hive; the hive's look changing is the cue). The barrel comes from a liquids Storage area
 * whose content names honey: one part full of honey first, then empty ones. A hive that doesn't
 * change means the barrel is full: it goes back where it stood and the next one is fetched.
 * Hives still filling are passed over. Wax is left alone.
 */
public class HoneyBot extends Bot {
    static final double HIVE_L = 5, BARREL_L = 100;
    static final int NEAR = 3;

    static class Bar {
	final Areas.Area area;
	final long id;
	final Loc at;
	final double a;
	double l;
	Bar(Areas.Area area, Gob g, Loc at, double l) {this.area = area; this.id = g.id; this.at = at; this.a = g.a; this.l = l;}
    }

    private final List<Bar> bars = new ArrayList<>();
    private Bar cur = null;
    private int taken = 0, back = 0;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	if(ctx.holding())
	    ctx.putback();
	List<Areas.Area> fields = new ArrayList<>(), stores = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has("crop", null) && FieldLinks.hives(a))
		fields.add(a);
	    if(Areas.KLIQ.equals(Areas.storagekind(a)) && Areas.liquid(a).toLowerCase().contains("honey"))
		stores.add(a);
	}
	if(fields.isEmpty())
	    throw(new IllegalStateException("No field has \"Beehives here\" ticked (the field's role settings)"));
	if(stores.isEmpty())
	    throw(new IllegalStateException("No liquids Storage area holds Domestic Honey (its \"Holds\" setting)"));
	if(!dry)
	    findbarrels(ctx, stores);
	int mask = GameFacts.i("mark.beehive.honey", 33);
	int ready = 0, skipped = 0;
	boolean out = false;
	try {
	    while(!fields.isEmpty() && !out) {
		ctx.check();
		Areas.Area f = ctx.areas.nearest(ctx.lc, fields);
		if(f == null)
		    f = fields.get(0);
		fields.remove(f);
		Area tiles = ctx.arrive(f);
		List<Long> hives = hives(ctx, tiles, mask);
		ctx.log("Honey: %s has %d hive(s) with honey", f.name, hives.size());
		ready += hives.size();
		if(dry || hives.isEmpty())
		    continue;
		for(long hid : hives) {
		    ctx.check();
		    if((cur == null) && !fetch(ctx, f)) {
			out = true;
			break;
		    }
		    int r = take(ctx, hid, mask);
		    if(r == 0) {
			/* Nothing came: the barrel is full. The next one gets one try at this hive. */
			boolean fresh = cur.l < 0.5;
			putback(ctx);
			if(fresh) {
			    skipped++;
			    continue;
			}
			if(!fetch(ctx, f)) {
			    out = true;
			    break;
			}
			r = take(ctx, hid, mask);
			if(r == 0) {
			    skipped++;
			    continue;
			}
		    }
		    if(r < 0) {
			skipped++;
			continue;
		    }
		    if(cur.l >= BARREL_L - 0.5)
			putback(ctx);
		}
	    }
	} finally {
	    if(cur != null)
		putback(ctx);
	}
	if(dry) {
	    ctx.log("Honey: plan only; %d hive(s) have honey, about %.0f l", ready, ready * HIVE_L);
	    return;
	}
	ctx.log("Honey: done; %d hive(s) emptied, about %.0f l", taken, taken * HIVE_L);
	List<String> lines = new ArrayList<>();
	lines.add(String.format("🍯 **Honey**: %d hive%s emptied, about %.0f l", taken, (taken == 1) ? "" : "s", taken * HIVE_L));
	if(out)
	    lines.add("No barrel with room is left in the honey storage: " + Math.max(0, ready - taken - skipped) + " hive(s) keep their honey. Add empty barrels there");
	if(skipped > 0)
	    lines.add(skipped + " hive(s) gave nothing or couldn't be reached");
	if((taken > 0) || out || (skipped > 0))
	    Notify.post("honey", lines);
    }

    /* Hives in or within NEAR tiles of the field that show honey, nearest first. */
    private static List<Long> hives(BotContext ctx, Area tiles, int mask) {
	List<Gob> gs = ctx.gobs(BotContext.inarea(tiles.margin(NEAR)).and(BotContext.named(GameFacts.s("obj.beehive"))));
	Coord2d me = ctx.mypos();
	if(me != null)
	    gs.sort(Comparator.comparingDouble(g -> g.rc.dist(me)));
	List<Long> ret = new ArrayList<>();
	for(Gob g : gs) {
	    long mk = BotContext.marker(g);
	    if((mk > 0) && ((mk & mask) != 0))
		ret.add(g.id);
	}
	return(ret);
    }

    /* The honey storage's barrels with room: part full of honey (fullest first), then empty. */
    private void findbarrels(BotContext ctx, List<Areas.Area> stores) {
	for(Areas.Area s : stores) {
	    ctx.check();
	    Area tiles = ctx.arrive(s);
	    for(Gob b : Barrels.inarea(ctx, tiles)) {
		ctx.waitfor(() -> Barrels.loaded(b), 2000);
		double l = 0;
		if(Barrels.filled(b)) {
		    String c = Barrels.contents(b);
		    if((c == null) || !c.toLowerCase().contains("honey"))
			continue;
		    l = HubFill.readbarrel(ctx, b);
		    if((l < 0) || (l >= BARREL_L - 0.5))
			continue;
		}
		bars.add(new Bar(s, b, ctx.lc.loc(b.rc), l));
	    }
	}
	bars.sort((x, y) -> Double.compare(y.l, x.l));
	ctx.log("Honey: %d barrel(s) with room in the honey storage", bars.size());
    }

    /* Lifts the next barrel with room and returns to field f. False when none is left. */
    private boolean fetch(BotContext ctx, Areas.Area f) {
	while(!bars.isEmpty()) {
	    ctx.check();
	    Bar b = bars.remove(0);
	    ctx.arrive(b.area);
	    Gob g = Animals.byid(ctx, b.id);
	    if((g == null) || !Swill.lift(ctx, g)) {
		ctx.log("Honey: couldn't lift a barrel in %s; trying the next", b.area.name);
		continue;
	    }
	    cur = b;
	    ctx.log("Honey: carrying a barrel from %s (%.0f l in it)", b.area.name, b.l);
	    ctx.arrive(f);
	    return(true);
	}
	ctx.log("Honey: no barrel with room is left in the honey storage");
	return(false);
    }

    /* Right-clicks hive hid with the carried barrel. 1 honey taken, 0 the hive kept it, -1 not reached or gone. */
    private int take(BotContext ctx, long hid, int mask) {
	Gob h = Animals.byid(ctx, hid);
	if(h == null)
	    return(-1);
	final long mk0 = BotContext.marker(h);
	if((mk0 & mask) == 0)
	    return(-1);
	/* The click walks the character there itself; a failed approach only means a longer walk from here. */
	ctx.approach(h, 2 * MCache.tilesz.x);
	ctx.rclick(h);
	final Gob fh = h;
	/* Walking to the hive means it will give honey. Standing still with the hive unchanged means the barrel is full. */
	Coord2d last = ctx.mypos();
	long still = System.currentTimeMillis();
	while(BotContext.marker(fh) == mk0) {
	    ctx.check();
	    ctx.waitfor(() -> BotContext.marker(fh) != mk0, 250);
	    Coord2d me = ctx.mypos();
	    long now = System.currentTimeMillis();
	    if((me != null) && ((last == null) || (me.dist(last) > 0.5))) {
		last = me;
		still = now;
	    }
	    if(now - still > 3000)
		return(0);
	}
	cur.l += HIVE_L;
	taken++;
	return(1);
    }

    /* Sets the carried barrel down where it stood. */
    private void putback(BotContext ctx) {
	Bar b = cur;
	cur = null;
	if(b == null)
	    return;
	ctx.arrive(b.area);
	Gob g = Animals.byid(ctx, b.id);
	if((g == null) || !BotContext.carried(g))
	    return;
	Coord2d at = ctx.lc.resolve(b.at);
	if((at == null) || !Swill.putdown(ctx, g, at, b.a)) {
	    ctx.log("Honey: couldn't put the barrel back where it stood in %s; setting it down here", b.area.name);
	    LiftDump.downhere(ctx, b.id);
	}
	back++;
	ctx.log("Honey: barrel back in %s with about %.0f l", b.area.name, b.l);
    }
}
