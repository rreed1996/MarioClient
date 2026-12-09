package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * footprint
 * Measures the footprint of the object the player Shift+left-clicks in a Hitbox measuring area,
 * by walking into it from every side. An object with a known shape measures the character instead.
 */
public class FootprintBot extends Bot {
    public static final String ROLE = "hitbox";
    /* How far from the object's centre each walk starts, and the least room that needs. */
    private static final double RING = 3.5 * 11, MINRING = 2.0 * 11;
    /* A walk has left its line when it is this far to the side of it. */
    private static final double OFFLINE = 0.3;
    private static final Coord2d[] DIRS = {Coord2d.of(1, 0), Coord2d.of(-1, 0), Coord2d.of(0, 1), Coord2d.of(0, -1)};
    private static final String[] SIDES = {"front", "back", "right", "left"};

    public void run(BotContext ctx, Map<String, String> args) {
	Areas.Area z = ctx.role(ROLE, null);
	haven.Area tiles = ctx.arrive(z);
	ctx.log("Footprint: Shift+left-click the object to map, in %s", z.name);
	Gob g = ClickPick.await(ctx, 120000);
	if(g == null)
	    throw(new IllegalStateException("No object was Shift+left-clicked within two minutes"));
	String nm = BotContext.resname(g);
	if(nm == null)
	    throw(new IllegalStateException("That object isn't loaded yet, try again"));
	if(!tiles.contains(BotContext.tileof(g.rc)))
	    throw(new IllegalStateException("That object isn't in the Hitbox measuring area " + z.name));
	/* Items on the ground and crops are walked over, so they may stay. */
	String ground = GameFacts.s("dir.grounditems"), plants = GameFacts.s("dir.plants");
	for(Gob o : ctx.gobs(BotContext.inarea(tiles))) {
	    String on = BotContext.resname(o);
	    if((o == g) || (o == ctx.player()) || (on == null) || on.startsWith(ground) || on.startsWith(plants))
		continue;
	    throw(new IllegalStateException("Clear the area first: it also holds " + Inv.shortname(on)));
	}
	Coord2d ul = Coord2d.of(tiles.ul).mul(MCache.tilesz), br = Coord2d.of(tiles.br).mul(MCache.tilesz);
	double room = Math.min(Math.min(g.rc.x - ul.x, br.x - g.rc.x), Math.min(g.rc.y - ul.y, br.y - g.rc.y)) - 2;
	double ring = Math.min(RING, room);
	if(ring < MINRING)
	    throw(new IllegalStateException("Put the object nearer the middle of the area: it needs 2 clear tiles on every side"));
	List<Coord2d[]> known = new ArrayList<>();
	try {
	    Drawable dr = g.getattr(Drawable.class);
	    Resource res = (dr == null) ? null : dr.getres();
	    if(res != null)
		known.addAll(GobBox.shapes(res));
	} catch(Loading l) {
	}
	String shortnm = Inv.shortname(nm);
	double deg = Math.toDegrees(g.a) % 90;
	if(Math.min(Math.abs(deg), 90 - Math.abs(deg)) > 1)
	    ctx.log("Footprint: %s is not facing square to the map; the result is more exact when it is", shortnm);
	/* Straight at the centre from the four sides. */
	double[] centre = new double[4];
	for(int i = 0; i < 4; i++) {
	    centre[i] = probe(ctx, g, DIRS[i], 0, ring);
	    ctx.log("Footprint: %s, from the %s: %s", shortnm, SIDES[i], Double.isNaN(centre[i]) ? "nothing in the way" : String.format("stopped %.2f from its centre", centre[i]));
	}
	if(!known.isEmpty()) {
	    measureplayer(ctx, shortnm, known, centre);
	    return;
	}
	double r = Footprints.player();
	if(r <= 0)
	    throw(new IllegalStateException("The character's own width isn't measured yet: run this once on an object with a box (a chest) first"));
	for(int i = 0; i < 4; i++) {
	    if(Double.isNaN(centre[i]))
		throw(new IllegalStateException("Nothing stopped the character from the " + SIDES[i] + " of " + shortnm + ": it may have no footprint"));
	}
	/* Two more walks at each side, off centre, to see that the side is straight. */
	double[][] all = new double[4][3];
	for(int i = 0; i < 4; i++) {
	    all[i][0] = centre[i];
	    int pa = (i < 2) ? 2 : 0;
	    double hi = centre[pa] - r, lo = centre[pa + 1] - r;
	    /* Which way along the side "to the left of the walk" points, in the object's frame. */
	    double sgn = dot(DIRS[pa], Coord2d.of(-DIRS[i].y, DIRS[i].x));
	    all[i][1] = (hi > 1.5) ? probe(ctx, g, DIRS[i], sgn * 0.6 * hi, ring) : Double.NaN;
	    all[i][2] = (lo > 1.5) ? probe(ctx, g, DIRS[i], sgn * -0.6 * lo, ring) : Double.NaN;
	}
	double[] rect = Footprints.fit(all[0], all[1], all[2], all[3], r);
	if(rect == null)
	    throw(new IllegalStateException("Couldn't measure every side of " + shortnm));
	boolean uneven = false;
	for(int i = 0; i < 4; i++) {
	    for(int k = 1; k < 3; k++) {
		if(!Double.isNaN(all[i][k]) && (Math.abs(all[i][k] - all[i][0]) > 0.6))
		    uneven = true;
	    }
	}
	Footprints.put(nm, rect[0], rect[1], rect[2], rect[3]);
	double w = rect[2] - rect[0], h = rect[3] - rect[1];
	String s = String.format("Footprint of %s: %.1f x %.1f units (%.2f x %.2f tiles)%s. Saved; its box is drawn from now on.",
				 shortnm, w, h, w / MCache.tilesz.x, h / MCache.tilesz.y,
				 uneven ? ", its sides are not straight, so this is the box around it" : "");
	ctx.log("%s", s);
	Notify.post("tests", Notify.titled("🧪", s));
    }

    /* A known shape: what is left of each stop distance beyond the shape is the character's half-width. */
    private void measureplayer(BotContext ctx, String shortnm, List<Coord2d[]> known, double[] centre) {
	double sum = 0, lo = Double.MAX_VALUE, hi = 0;
	int n = 0;
	for(int i = 0; i < 4; i++) {
	    double e = Footprints.reach(known, DIRS[i], GobBox.PLAYERHALF);
	    if(Double.isNaN(centre[i]) || Double.isNaN(e))
		continue;
	    double r = centre[i] - e;
	    ctx.log("Footprint: %s reaches %.2f to its %s, so the character is %.2f wide from its middle", shortnm, e, SIDES[i], r);
	    sum += r;
	    lo = Math.min(lo, r);
	    hi = Math.max(hi, r);
	    n++;
	}
	if(n < 2)
	    throw(new IllegalStateException("Couldn't measure the character against " + shortnm));
	double r = sum / n;
	if((r < 0.5) || (r > 6))
	    throw(new IllegalStateException(String.format("Measured %.2f for the character's half-width, which can't be right; nothing saved", r)));
	Footprints.setplayer(r);
	String s = String.format("Character measured against %s: %.2f units from its middle to its edge (%d sides, %.2f to %.2f). Saved. Now map the objects without a box.",
				 shortnm, r, n, lo, hi);
	ctx.log("%s", s);
	Notify.post("tests", Notify.titled("🧪", s));
    }

    /*
     * Walks at g along dl (a direction in g's own frame), side units off its centre line, from ring
     * away. Returns how far from g's centre, along that line, the walk stopped or left the line; NaN
     * if it went straight through.
     */
    private double probe(BotContext ctx, Gob g, Coord2d dl, double side, double ring) {
	Coord2d d = dl.rot(g.a), perp = Coord2d.of(-d.y, d.x);
	Coord2d rc = g.rc;
	Coord2d from = rc.add(d.mul(ring)).add(perp.mul(side)), to = rc.sub(d.mul(ring)).add(perp.mul(side));
	around(ctx, rc, from, ring);
	ctx.clickmap(to);
	List<Coord2d> path = track(ctx, 20000);
	if(path.isEmpty())
	    return(Double.NaN);
	double lat0 = dot(path.get(0).sub(rc), perp), last = Double.NaN;
	for(Coord2d p : path) {
	    if(Math.abs(dot(p.sub(rc), perp) - lat0) > OFFLINE)
		break;
	    last = dot(p.sub(rc), d);
	}
	return((Double.isNaN(last) || (last <= 0)) ? Double.NaN : last);
    }

    private static double dot(Coord2d a, Coord2d b) {
	return((a.x * b.x) + (a.y * b.y));
    }

    /* The character's positions from now until it has stood still for half a second. */
    private List<Coord2d> track(BotContext ctx, long timeout) {
	List<Coord2d> ret = new ArrayList<>();
	long end = System.currentTimeMillis() + timeout, still = System.currentTimeMillis();
	Coord2d prev = null;
	boolean moved = false;
	while(System.currentTimeMillis() < end) {
	    ctx.check();
	    Coord2d p = ctx.mypos();
	    if(p == null)
		break;
	    ret.add(p);
	    /* Pressed against a rounded end the character creeps a little: that counts as stopped. */
	    if((prev == null) || (p.dist(prev) > (moved ? 0.1 : 0.01))) {
		still = System.currentTimeMillis();
		if(prev != null)
		    moved = true;
	    }
	    prev = p;
	    /* Not yet moving: give the click a second and a half to take. */
	    if(System.currentTimeMillis() - still > (moved ? 500 : 1500))
		break;
	    ctx.sleep(30);
	}
	return(ret);
    }

    /* Walks to a point by a straight click and waits until the character stands. */
    private Coord2d go(BotContext ctx, Coord2d to) {
	ctx.clickmap(to);
	List<Coord2d> p = track(ctx, 20000);
	return(p.isEmpty() ? ctx.mypos() : p.get(p.size() - 1));
    }

    /* Goes to a point on the ring around c without crossing the object: out to the ring, then round it. */
    private void around(BotContext ctx, Coord2d c, Coord2d to, double ring) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    throw(new IllegalStateException("The character isn't on the map"));
	double rr = to.dist(c);
	double a0 = Math.atan2(me.y - c.y, me.x - c.x), a1 = Math.atan2(to.y - c.y, to.x - c.x);
	if(Math.abs(me.dist(c) - rr) > 2)
	    go(ctx, c.add(Coord2d.of(Math.cos(a0), Math.sin(a0)).mul(rr)));
	double da = a1 - a0;
	while(da > Math.PI) da -= 2 * Math.PI;
	while(da < -Math.PI) da += 2 * Math.PI;
	int steps = (int)Math.ceil(Math.abs(da) / (Math.PI / 6));
	for(int i = 1; i < steps; i++) {
	    double a = a0 + (da * i / steps);
	    go(ctx, c.add(Coord2d.of(Math.cos(a), Math.sin(a)).mul(rr)));
	}
	Coord2d at = go(ctx, to);
	if((at == null) || (at.dist(to) > 1.5)) {
	    /* Something was in the way: once more with the pathfinder. */
	    if(!ctx.walk(to, 0.5))
		throw(new IllegalStateException("Couldn't get to the starting point of a walk; is the area clear?"));
	    go(ctx, to);
	}
    }
}
