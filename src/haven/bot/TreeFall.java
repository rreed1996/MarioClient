package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.*;

/*
 * Where a felled tree's logs land: a strip from the trunk's middle, away from the chopping side.
 * The furthest a tree kind's logs were seen is kept in treefall.txt, one line per tree:
 * "resname far lateral logs" (far and lateral in world units from the trunk's middle).
 * Where felled logs came to lie is kept in fallenlogs.txt, "x y resname", until each is taken.
 */
public class TreeFall {
    private static final String FILE = "treefall.txt";
    /* Kept beyond the furthest seen, along and across the strip. */
    static final double MARGIN = 2.0;
    private static Map<String, double[]> seen = null;

    private static synchronized Map<String, double[]> seen() {
	if(seen == null) {
	    seen = new TreeMap<>();
	    for(String ln : Store.read(FILE)) {
		String[] p = ln.trim().split("\\s+");
		if(p.length < 4)
		    continue;
		try {
		    seen.put(p[0], new double[] {Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])});
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(seen);
    }

    /* The measured stand-in log's length and width (log.standin); two tiles by one unit when not measured. */
    public static double[] logsize() {
	Coord2d[] m = GobBox.mapped.get(GameFacts.s("log.standin"));
	if(m == null)
	    return(new double[] {2 * MCache.tilesz.x, 4.0});
	double lx = Double.MAX_VALUE, ly = Double.MAX_VALUE, hx = -Double.MAX_VALUE, hy = -Double.MAX_VALUE;
	for(Coord2d c : m) {
	    lx = Math.min(lx, c.x); ly = Math.min(ly, c.y);
	    hx = Math.max(hx, c.x); hy = Math.max(hy, c.y);
	}
	return(new double[] {Math.max(hx - lx, hy - ly), Math.min(hx - lx, hy - ly)});
    }

    /* How far g's hitbox reaches from its middle along unit direction d (half a tile when it has none). */
    public static double extent(Gob g, Coord2d d) {
	double ret = 0;
	for(Coord2d[] p : ClearPath.hitboxes(g)) {
	    for(Coord2d c : p)
		ret = Math.max(ret, dot(c.sub(g.rc), d));
	}
	return((ret > 0) ? ret : MCache.tilesz.x / 2);
    }

    private static double dot(Coord2d a, Coord2d b) {
	return((a.x * b.x) + (a.y * b.y));
    }

    public static Coord2d unit(Coord step) {
	return(Coord2d.of(step.x, step.y).norm());
    }

    /* Length and half width of tree g's landing strip: the furthest seen for its kind, else num.fall.logs logs. */
    public static double[] size(Gob g, Coord fallstep) {
	double[] s = seen().get(BotContext.resname(g));
	double[] log = logsize();
	if(s != null)
	    return(new double[] {s[0] + MARGIN, Math.max(s[1], log[1] / 2) + MARGIN});
	double len = extent(g, unit(fallstep)) + (GameFacts.i("num.fall.logs") * log[0]) + MARGIN;
	return(new double[] {len, Math.max(ClearPath.WIDTH / 2, (log[1] / 2) + MARGIN)});
    }

    /*
     * For a tree kind not yet standing (a farm's planting spots): {furthest along, half width, logs, 1 if
     * learned from a fall of that kind else 0}, from the trunk's middle. Unlearned kinds get
     * num.fall.logs logs from a half-tile trunk.
     */
    public static double[] forkind(String kind) {
	double[] log = logsize();
	double[] s = null;
	if(!Trees.norm(kind).isEmpty()) {
	    synchronized(TreeFall.class) {
		for(Map.Entry<String, double[]> e : seen().entrySet()) {
		    if(Trees.iskind(e.getKey(), kind)) {
			s = e.getValue();
			break;
		    }
		}
	    }
	}
	if(s != null)
	    return(new double[] {s[0] + MARGIN, Math.max(s[1], log[1] / 2) + MARGIN, Math.max(1, s[2]), 1});
	long n = GameFacts.i("num.fall.logs");
	double len = (MCache.tilesz.x / 2) + (n * log[0]) + MARGIN;
	return(new double[] {len, Math.max(ClearPath.WIDTH / 2, (log[1] / 2) + MARGIN), n, 0});
    }

    public static Coord2d[] strip(Gob g, Coord fallstep) {
	double[] sz = size(g, fallstep);
	return(ClearPath.rect(g.rc, g.rc.add(unit(fallstep).mul(sz[0])), 2 * sz[1]));
    }

    /*
     * What stands in tree g's landing strip when it falls the way fallstep points: anything with a hitbox,
     * but the tree itself, people and animals (they move off), and what ignore accepts.
     */
    public static List<Gob> blockers(BotContext ctx, Gob g, Coord fallstep, Predicate<Gob> ignore) {
	Set<Long> skip = new HashSet<>();
	skip.add(g.id);
	Gob pl = ctx.player();
	if(pl != null)
	    skip.add(pl.id);
	List<Gob> ret = new ArrayList<>();
	for(Gob b : ClearPath.blockers(ctx.ui.sess.glob.oc, strip(g, fallstep), skip)) {
	    if(Pathfinder.creature(BotContext.resname(b)))
		continue;
	    if((ignore != null) && ignore.test(b))
		continue;
	    ret.add(b);
	}
	return(ret);
    }

    /*
     * Notes where the logs of tree res, felled from trunk to fall the way fallstep points, came to lie.
     * False when they lie mostly another way (the fall side didn't hold); nothing is noted then.
     */
    public static boolean learn(String res, Coord2d trunk, Coord fallstep, Collection<Gob> logs) {
	if(logs.isEmpty())
	    return(true);
	Coord2d d = unit(fallstep), n = Coord2d.of(-d.y, d.x);
	double far = 0, lat = 0, along = 0, across = 0;
	for(Gob l : logs) {
	    along += dot(l.rc.sub(trunk), d);
	    across += Math.abs(dot(l.rc.sub(trunk), n));
	    List<Coord2d[]> hb = ClearPath.hitboxes(l);
	    if(hb.isEmpty())
		hb = Collections.singletonList(new Coord2d[] {l.rc});
	    for(Coord2d[] p : hb) {
		for(Coord2d c : p) {
		    Coord2d r = c.sub(trunk);
		    far = Math.max(far, dot(r, d));
		    lat = Math.max(lat, Math.abs(dot(r, n)));
		}
	    }
	}
	/* Logs that went another way say nothing about this side's strip. */
	if(along <= across)
	    return(false);
	synchronized(TreeFall.class) {
	    double[] s = seen().get(res);
	    double[] nw = (s == null) ? new double[] {far, lat, logs.size()} :
		new double[] {Math.max(s[0], far), Math.max(s[1], lat), Math.max(s[2], logs.size())};
	    if((s == null) || !Arrays.equals(s, nw)) {
		seen().put(res, nw);
		List<String> out = new ArrayList<>();
		for(Map.Entry<String, double[]> e : seen().entrySet())
		    out.add(String.format(Locale.ROOT, "%s %.2f %.2f %d", e.getKey(), e.getValue()[0], e.getValue()[1], (int)e.getValue()[2]));
		Store.write(FILE, out);
	    }
	}
	return(true);
    }

    /* Fallen logs */

    private static final String LOGFILE = "fallenlogs.txt";
    /* A remembered log is the log of its name lying within this of its spot. */
    private static final double SAME = MCache.tilesz.x;
    private static List<Object[]> fallen = null;

    private static List<Object[]> fallen() {
	if(fallen == null) {
	    fallen = new ArrayList<>();
	    for(String ln : Store.read(LOGFILE)) {
		String[] p = ln.trim().split("\\s+");
		if(p.length < 3)
		    continue;
		try {
		    fallen.add(new Object[] {Coord2d.of(Double.parseDouble(p[0]), Double.parseDouble(p[1])), p[2]});
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(fallen);
    }

    private static void savefallen() {
	List<String> out = new ArrayList<>();
	for(Object[] e : fallen()) {
	    Coord2d c = (Coord2d)e[0];
	    out.add(String.format(Locale.ROOT, "%.1f %.1f %s", c.x, c.y, e[1]));
	}
	Store.write(LOGFILE, out);
    }

    /* Notes where the logs of a fall lie. */
    public static synchronized void remember(Collection<Gob> logs) {
	if(logs.isEmpty())
	    return;
	for(Gob l : logs)
	    fallen().add(new Object[] {l.rc, BotContext.resname(l)});
	savefallen();
    }

    /* Forgets the remembered log lying at rc (taken, stacked). */
    public static synchronized void forget(Coord2d rc) {
	if(fallen().removeIf(e -> ((Coord2d)e[0]).dist(rc) <= SAME))
	    savefallen();
    }

    /* Is log g one whose fall was noted (a tree a job felled), not one that was lying there already? */
    public static synchronized boolean remembered(Gob g) {
	String r = BotContext.resname(g);
	for(Object[] e : fallen()) {
	    if(e[1].equals(r) && (((Coord2d)e[0]).dist(g.rc) <= SAME))
		return(true);
	}
	return(false);
    }

    private static Gob at(BotContext ctx, Object[] e, Set<Long> skip) {
	Coord2d c = (Coord2d)e[0];
	for(Gob g : ctx.gobs(o -> e[1].equals(BotContext.resname(o)) && (o.rc.dist(c) <= SAME) && !skip.contains(o.id) && !BotContext.carried(o)))
	    return(g);
	return(null);
    }

    /* How far around a job's area its trees' logs are looked for, in tiles. */
    public static final int AROUND = 15;

    /*
     * The nearest remembered log whose name wanted accepts, lying within AROUND tiles of area tiles, walking
     * to remembered spots out of view. Spots seen with no log on them are forgotten. Null when none is left.
     */
    public static Gob nextlog(BotContext ctx, Predicate<String> wanted, haven.Area tiles, Set<Long> skip) {
	haven.Area near = haven.Area.corn(tiles.ul.sub(AROUND, AROUND), tiles.br.add(AROUND, AROUND));
	for(int tries = 0; tries < 20; tries++) {
	    ctx.check();
	    Gob pl = ctx.player();
	    if(pl == null)
		return(null);
	    List<Object[]> mine = new ArrayList<>();
	    synchronized(TreeFall.class) {
		for(Object[] e : fallen()) {
		    if(wanted.test((String)e[1]) && near.contains(BotContext.tileof((Coord2d)e[0])))
			mine.add(e);
		}
	    }
	    if(mine.isEmpty())
		return(null);
	    Gob best = null;
	    Object[] far = null;
	    boolean gone = false;
	    for(Object[] e : mine) {
		Coord2d c = (Coord2d)e[0];
		Gob g = at(ctx, e, skip);
		if(g != null) {
		    if((best == null) || (pl.rc.dist(g.rc) < pl.rc.dist(best.rc)))
			best = g;
		} else if(pl.rc.dist(c) <= 10 * MCache.tilesz.x) {
		    /* In plain view and not there: taken by someone, or sawn. */
		    synchronized(TreeFall.class) {
			fallen().remove(e);
		    }
		    gone = true;
		} else if((far == null) || (pl.rc.dist(c) < pl.rc.dist((Coord2d)far[0]))) {
		    far = e;
		}
	    }
	    if(gone) {
		synchronized(TreeFall.class) {
		    savefallen();
		}
	    }
	    if(best != null)
		return(best);
	    if(far == null)
		return(null);
	    if(!ctx.walk((Coord2d)far[0], 5 * MCache.tilesz.x)) {
		/* Out of reach: left for a later run. */
		return(null);
	    }
	}
	return(null);
    }
}
