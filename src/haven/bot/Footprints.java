package haven.bot;

import haven.*;
import java.util.*;

/*
 * Footprints measured in game for objects whose resource has no collision shape, and the
 * character's own half-width. One line each in footprints.txt: "NAME x1 y1 x2 y2" (a rectangle
 * in the object's own frame, world units), and "player R".
 */
public class Footprints {
    public static final String FILE = "footprints.txt";
    private static final String PLAYER = "player";
    private static final Map<String, double[]> rects = new TreeMap<>();
    private static double player = 0;
    private static boolean loaded = false;

    /* Reads the file and hands every rectangle to GobBox, which draws and paths by them. */
    public static synchronized void load() {
	rects.clear();
	player = 0;
	for(String ln : Store.read(FILE)) {
	    String[] f = ln.trim().split(" +");
	    try {
		if(f[0].equals(PLAYER) && (f.length >= 2))
		    player = Double.parseDouble(f[1]);
		else if(f.length >= 5)
		    rects.put(f[0], new double[] {Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), Double.parseDouble(f[4])});
	    } catch(NumberFormatException e) {
	    }
	}
	GobBox.mapped.clear();
	for(Map.Entry<String, double[]> e : rects.entrySet()) {
	    double[] r = e.getValue();
	    GobBox.mapped.put(e.getKey(), GobBox.rect(r[0], r[1], r[2], r[3]));
	}
	usewidth();
	loaded = true;
    }

    /* The measured width is what the walking code keeps from obstacles; 2.0 until it is measured. */
    private static void usewidth() {
	GobBox.PLAYERHALF = (player > 0) ? player : 2.0;
	RowApproach.ROOM = GobBox.PLAYERHALF + 0.5;
    }

    private static void ensure() {
	if(!loaded)
	    load();
    }

    private static void save() {
	List<String> out = new ArrayList<>();
	if(player > 0)
	    out.add(String.format(Locale.ROOT, "%s %.2f", PLAYER, player));
	for(Map.Entry<String, double[]> e : rects.entrySet()) {
	    double[] r = e.getValue();
	    out.add(String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.2f", e.getKey(), r[0], r[1], r[2], r[3]));
	}
	Store.write(FILE, out);
    }

    /* The measured rectangle for resname as {x1, y1, x2, y2}, or null. */
    public static synchronized double[] get(String resname) {
	ensure();
	return(rects.get(resname));
    }

    public static synchronized void put(String resname, double x1, double y1, double x2, double y2) {
	ensure();
	rects.put(resname, new double[] {x1, y1, x2, y2});
	GobBox.mapped.put(resname, GobBox.rect(x1, y1, x2, y2));
	save();
    }

    /* The character's measured half-width, 0 if not measured. */
    public static synchronized double player() {
	ensure();
	return(player);
    }

    public static synchronized void setplayer(double r) {
	ensure();
	player = r;
	usewidth();
	save();
    }

    /*
     * The rectangle that fits stop distances measured from an object's centre: each array holds
     * the distances seen walking in from +x, -x, +y, -y of its frame (NaN: nothing hit), less the
     * character's half-width r. null if a side was never hit.
     */
    public static double[] fit(double[] px, double[] nx, double[] py, double[] ny, double r) {
	double a = max(px), b = max(nx), c = max(py), d = max(ny);
	if(Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(c) || Double.isNaN(d))
	    return(null);
	return(new double[] {-(b - r), -(d - r), a - r, c - r});
    }

    private static double max(double[] v) {
	double m = Double.NaN;
	for(double x : v) {
	    if(!Double.isNaN(x) && (Double.isNaN(m) || (x > m)))
		m = x;
	}
	return(m);
    }

    /*
     * How far a convex shape reaches from its origin along unit direction d, counting only the
     * part within half of the line through the origin (what a body of that half-width meets).
     */
    public static double reach(List<Coord2d[]> polys, Coord2d d, double half) {
	Coord2d perp = Coord2d.of(-d.y, d.x);
	double best = Double.NaN;
	for(Coord2d[] p : polys) {
	    for(int i = 0; i < p.length; i++) {
		Coord2d a = p[i], b = p[(i + 1) % p.length];
		for(int k = 0; k <= 40; k++) {
		    Coord2d q = a.add(b.sub(a).mul(k / 40.0));
		    double lat = (q.x * perp.x) + (q.y * perp.y);
		    if(Math.abs(lat) > half)
			continue;
		    double al = (q.x * d.x) + (q.y * d.y);
		    if(Double.isNaN(best) || (al > best))
			best = al;
		}
	    }
	}
	return(best);
    }
}
