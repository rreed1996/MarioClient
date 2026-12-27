package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Construction areas: an area with the Construction role names one building of
 * the build menu and a grid to repeat it in, kept on the role as
 * "construction:NAME,GAPEW,GAPNS,OFFEAST,OFFSOUTH,ANGLE,QUALITY,QMIN,QMAX" (QUALITY: -1 the lowest
 * quality material first, 1 the highest, 0 any; QMIN and QMAX the allowed range, empty for no limit). The grid starts at the area's south-east
 * corner, moved in by the offsets, and runs west and north with the gaps between the buildings'
 * footprints. Gaps and offsets are in the game's own units, the ones positions are placed in
 * (UNITS to a tile, decimals allowed). There is no margin to the area's edge; a
 * building is only placed where its footprint lies wholly inside the area.
 *
 * What a building looks like on the ground is learned the first time it is chosen: the game's own
 * placement ghost is brought up, its object and footprint read, and put away again. File
 * buildings.txt, one a line: NAME<TAB>TITLE<TAB>RES<TAB>x1 y1 x2 y2.
 *
 * While the area's role settings are open the planned buildings are drawn on the map: each one's
 * footprint and an arrow the way it faces.
 */
public class Construction {
    public static final String ROLE = "construction";
    public static final String FILE = "buildings.txt";
    public static final String[] FACING = {"East", "South", "West", "North"};
    /* The game's units to a tile. */
    public static final double UNITS = MCache.tilesz.x;

    /* An area's settings. ang: the building's facing in degrees, a multiple of 90 (0 east, 90 south). */
    public static class Plan {
	public final String build;
	public final double gew, gns, oe, os;
	public final int ang;
	/* Material quality: -1 lowest first, 1 highest first, 0 any; and the range allowed (NaN: no limit). */
	public final int qorder;
	public final double qmin, qmax;
	/* A footprint that isn't a learned building's (a Garden area's pots): {x1, y1, x2, y2}. Null: the building's. */
	public double[] fixed = null;

	public Plan(String build, double gew, double gns, double oe, double os, int ang) {
	    this(build, gew, gns, oe, os, ang, 0, Double.NaN, Double.NaN);
	}

	public Plan(String build, double gew, double gns, double oe, double os, int ang, int qorder, double qmin, double qmax) {
	    this.qorder = Integer.signum(qorder); this.qmin = qmin; this.qmax = qmax;
	    this.build = (build == null) ? "" : build.trim();
	    this.gew = Math.max(0, gew); this.gns = Math.max(0, gns);
	    this.oe = Math.max(0, oe); this.os = Math.max(0, os);
	    this.ang = ((((ang / 90) * 90) % 360) + 360) % 360;
	}

	public static final String[] QUALITY = {"Lowest", "Any", "Highest"};
	public String quality() {return(QUALITY[qorder + 1]);}


	public String detail() {
	    return(build + "," + num(gew) + "," + num(gns) + "," + num(oe) + "," + num(os) + "," + ang + "," + qorder + "," +
		   (Double.isNaN(qmin) ? "" : num(qmin)) + "," + (Double.isNaN(qmax) ? "" : num(qmax)));
	}
	public String facing() {return(FACING[ang / 90]);}
	public double rad() {return(Math.toRadians(ang));}
    }

    /* A setting as text: no decimals when it has none. */
    public static String num(double v) {
	return((v == Math.rint(v)) ? Long.toString((long)v) : String.format(Locale.ROOT, "%.2f", v));
    }

    /* The area's Construction settings (nothing chosen, no gaps, facing east until set), or null if it isn't one. */
    public static Plan plan(Areas.Area a) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if(!((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(ROLE))
		continue;
	    String[] p = ((c < 0) ? "" : s.substring(c + 1)).split(",", -1);
	    double[] n = new double[5];
	    for(int i = 0; i < 5; i++) {
		try {
		    if(p.length > i + 1)
			n[i] = Double.parseDouble(p[i + 1].trim());
		} catch(NumberFormatException e) {
		}
	    }
	    double[] q = {0, Double.NaN, Double.NaN};
	    for(int i = 0; i < 3; i++) {
		try {
		    if((p.length > i + 6) && !p[i + 6].trim().isEmpty())
			q[i] = Double.parseDouble(p[i + 6].trim());
		} catch(NumberFormatException e) {
		}
	    }
	    return(new Plan(p[0], n[0], n[1], n[2], n[3], (int)n[4], (int)q[0], q[1], q[2]));
	}
	return(null);
    }

    /* A building of the build menu as learned: its menu name, title, object and footprint in its own frame. */
    public static class Kind {
	public final String name, title, res;
	public final double x1, y1, x2, y2;

	Kind(String name, String title, String res, double x1, double y1, double x2, double y2) {
	    this.name = name; this.title = title; this.res = res;
	    this.x1 = Math.min(x1, x2); this.y1 = Math.min(y1, y2); this.x2 = Math.max(x1, x2); this.y2 = Math.max(y1, y2);
	}
    }

    private static final Map<String, Kind> kinds = new TreeMap<>();
    private static boolean loaded = false;

    private static void ensure() {
	if(loaded)
	    return;
	loaded = true;
	for(String ln : Store.read(FILE)) {
	    String[] f = ln.split("\t");
	    if(f.length < 4)
		continue;
	    String[] b = f[3].trim().split(" +");
	    try {
		kinds.put(f[0], new Kind(f[0], f[1], f[2], Double.parseDouble(b[0]), Double.parseDouble(b[1]), Double.parseDouble(b[2]), Double.parseDouble(b[3])));
	    } catch(RuntimeException e) {
	    }
	}
    }

    /* What is known of the building named name in the build menu, or null until it has been learned. */
    public static synchronized Kind known(String name) {
	ensure();
	return(kinds.get(name));
    }

    /* Every building learned so far, read again from the file. */
    public static synchronized List<Kind> learned() {
	loaded = false;
	kinds.clear();
	ensure();
	return(new ArrayList<>(kinds.values()));
    }

    private static synchronized void put(Kind k) {
	ensure();
	kinds.put(k.name, k);
	List<String> out = new ArrayList<>();
	for(Kind x : kinds.values())
	    out.add(String.format(Locale.ROOT, "%s\t%s\t%s\t%.2f %.2f %.2f %.2f", x.name, x.title, x.res, x.x1, x.y1, x.x2, x.y2));
	Store.write(FILE, out);
    }

    /* Every building of the build menu as {name, title}, by title: the menu entries whose action is act.build. */
    public static List<String[]> menu(GameUI gui) {
	List<String[]> ret = new ArrayList<>();
	if((gui == null) || (gui.menu == null))
	    return(ret);
	String bp = GameFacts.s("act.build");
	List<MenuGrid.Pagina> ps;
	synchronized(gui.menu.paginae) {
	    ps = new ArrayList<>(gui.menu.paginae);
	}
	Set<String> seen = new HashSet<>();
	for(MenuGrid.Pagina p : ps) {
	    try {
		Resource.AButton ab = p.res().layer(Resource.action);
		if((ab == null) || (ab.ad.length < 2) || !ab.ad[0].equals(bp) || !seen.add(ab.ad[1]))
		    continue;
		ret.add(new String[] {ab.ad[1], ab.name});
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	}
	ret.sort(Comparator.comparing(s -> s[1].toLowerCase(Locale.ROOT)));
	return(ret);
    }

    /*
     * Learns building name: the game's placement ghost is brought up, its object and footprint read,
     * and the ghost put away. Runs on its own thread; done is called (with the kind, or null) at the end.
     */
    public static void learn(GameUI gui, String name, String title, java.util.function.Consumer<Kind> done) {
	Thread t = new Thread(() -> {
		Kind k = null;
		try {
		    synchronized(gui.ui) {gui.menu.wdgmsg("act", GameFacts.s("act.build"), name, 0);}
		    long end = System.currentTimeMillis() + 5000;
		    Gob pg = null;
		    while((System.currentTimeMillis() < end) && ((pg = gui.map.placingob()) == null))
			Thread.sleep(100);
		    if(pg != null) {
			Resource res = null;
			while((System.currentTimeMillis() < end) && (res == null)) {
			    try {
				Drawable d = pg.getattr(Drawable.class);
				res = (d == null) ? null : d.getres();
			    } catch(Loading l) {
			    }
			    if(res == null)
				Thread.sleep(100);
			}
			if(res != null) {
			    double h = MCache.tilesz.x / 2;
			    double x1 = -h, y1 = -h, x2 = h, y2 = h;
			    List<Coord2d[]> sh = GobBox.shapes(res);
			    if(!sh.isEmpty()) {
				x1 = y1 = Double.MAX_VALUE;
				x2 = y2 = -Double.MAX_VALUE;
				for(Coord2d[] poly : sh) {
				    for(Coord2d c : poly) {
					x1 = Math.min(x1, c.x); y1 = Math.min(y1, c.y);
					x2 = Math.max(x2, c.x); y2 = Math.max(y2, c.y);
				    }
				}
			    }
			    k = new Kind(name, title, res.name, x1, y1, x2, y2);
			    put(k);
			}
			Gob pl = gui.map.player();
			Coord2d at = (pl == null) ? Coord2d.z : pl.rc;
			synchronized(gui.ui) {gui.map.wdgmsg("place", at.floor(OCache.posres), 0, 3, 0);}
		    }
		} catch(InterruptedException e) {
		} catch(RuntimeException e) {
		}
		if(done != null)
		    done.accept(k);
	    }, "Construction learn");
	t.setDaemon(true);
	t.start();
    }

    /* The building's footprint turned to the plan's facing, about its own middle: {x1, y1, x2, y2}. One tile until learned. */
    public static double[] box(Plan p) {
	Kind k = known(p.build);
	double h = MCache.tilesz.x / 2;
	double[] b = (p.fixed != null) ? p.fixed.clone() : (k == null) ? new double[] {-h, -h, h, h} : new double[] {k.x1, k.y1, k.x2, k.y2};
	for(int i = 0; i < p.ang / 90; i++)
	    b = new double[] {-b[3], b[0], -b[1], b[2]};	/* a quarter turn: (x, y) -> (-y, x) */
	return(b);
    }

    /*
     * Where the buildings stand (their own middles, world units), from the south-east corner west and
     * north: the first footprint's east and south edges lie the offsets in from the area's, and the
     * gaps lie between footprints. Only those wholly inside the area.
     */
    public static List<Coord2d> spots(haven.Area tiles, Plan p) {
	List<Coord2d> ret = new ArrayList<>();
	double[] b = box(p);
	double t = MCache.tilesz.x, eps = 0.01;
	double bw = b[2] - b[0], bh = b[3] - b[1];
	double west = tiles.ul.x * t, north = tiles.ul.y * t, east = tiles.br.x * t, south = tiles.br.y * t;
	for(double y2 = south - p.os; y2 - bh >= north - eps; y2 -= bh + p.gns) {
	    for(double x2 = east - p.oe; x2 - bw >= west - eps; x2 -= bw + p.gew)
		ret.add(Coord2d.of(x2 - b[2], y2 - b[3]));
	    if(ret.size() > 5000)
		break;
	}
	return(ret);
    }

    /* The preview */

    static final Color BOX = new Color(120, 200, 255, 230), FRONT = new Color(255, 220, 90, 240);
    static final double RANGE = 60 * MCache.tilesz.x;
    private static volatile Areas.Area shown = null;
    private static double last = 0;
    private static volatile List<Object[]> segs = new ArrayList<>();

    public static void show(Areas.Area a) {
	shown = a;
	last = 0;
    }

    /* Hides the preview; with an area, only if it is that area's. */
    public static void hide(Areas.Area a) {
	Areas.Area s = shown;
	if((a == null) || ((s != null) && (s.id == a.id))) {
	    shown = null;
	    segs = new ArrayList<>();
	}
    }

    /* Settings changed: drawn anew at once. */
    public static void refresh() {last = 0;}

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	Areas.Area a = shown;
	if(a == null)
	    return;
	GameUI gui = map.getparent(GameUI.class);
	BotManager mgr = (gui == null) ? null : BotManager.get(gui);
	if(mgr == null)
	    return;
	double now = Utils.rtime();
	if(now - last > 0.5) {
	    last = now;
	    try {
		rebuild(mgr, map, a);
	    } catch(RuntimeException e) {
		/* Map not ready: next time. */
	    }
	}
	for(Object[] sg : segs) {
	    Coord3f p = map.screenxf((Coord3f)sg[0]), q = map.screenxf((Coord3f)sg[1]);
	    if((p == null) || (q == null))
		continue;
	    g.chcolor((Color)sg[2]);
	    g.line(p.round2(), q.round2(), (Integer)sg[3]);
	}
	g.chcolor();
    }

    private static void rebuild(BotManager mgr, MapView map, Areas.Area a) {
	MCache mc = map.ui.sess.glob.map;
	Gob pl = map.player();
	Plan p = plan(a);
	/* A Garden area's pot spots are drawn the same way, without the facing arrow. */
	boolean garden = (p == null);
	if(garden)
	    p = Pottery.plan(a);
	if((pl == null) || (p == null))
	    return;
	haven.Area r;
	try {
	    r = a.tiles(mgr.lc);
	} catch(Loading l) {
	    return;
	}
	if(r == null)
	    return;
	List<Object[]> ns = new ArrayList<>();
	double[] b = box(p);
	Coord2d dir = Coord2d.of(Math.cos(p.rad()), Math.sin(p.rad()));
	for(Coord2d c : spots(r, p)) {
	    if(c.dist(pl.rc) > RANGE)
		continue;
	    try {
		Coord2d[] q = {c.add(b[0], b[1]), c.add(b[2], b[1]), c.add(b[2], b[3]), c.add(b[0], b[3])};
		for(int i = 0; i < 4; i++)
		    ns.add(new Object[] {p3(mc, q[i]), p3(mc, q[(i + 1) % 4]), BOX, 2});
		ns.add(new Object[] {p3(mc, q[0]), p3(mc, q[2]), BOX, 1});
		ns.add(new Object[] {p3(mc, q[1]), p3(mc, q[3]), BOX, 1});
		if(garden)
		    continue;
		/* The way it faces: an arrow from its middle out over its front edge. */
		Coord2d mid = c.add((b[0] + b[2]) / 2, (b[1] + b[3]) / 2);
		double len = ((Math.abs(dir.x) > 0.5) ? (b[2] - b[0]) : (b[3] - b[1])) * 0.75;
		Coord2d tip = mid.add(dir.mul(len)), side = Coord2d.of(-dir.y, dir.x).mul(len * 0.25), back = mid.add(dir.mul(len * 0.6));
		ns.add(new Object[] {p3(mc, mid), p3(mc, tip), FRONT, 3});
		ns.add(new Object[] {p3(mc, tip), p3(mc, back.add(side)), FRONT, 3});
		ns.add(new Object[] {p3(mc, tip), p3(mc, back.sub(side)), FRONT, 3});
	    } catch(Loading l) {
	    }
	}
	if(shown == a)
	    segs = ns;
    }

    private static Coord3f p3(MCache mc, Coord2d c) {
	return(new Coord3f((float)c.x, (float)c.y, (float)mc.getcz(c) + 1f));
    }
}
