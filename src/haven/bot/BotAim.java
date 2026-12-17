package haven.bot;

import haven.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.*;

/*
 * What the bot is aiming at, for recordings: the object it last clicked
 * or used an item on, the ground spot it last clicked, and the path it is
 * walking (Walker). While a run is recorded (or pref mc-showaim is on) it
 * is drawn over the map view, so the video and its stills show it: the
 * path as a cyan line with dots, its end as a yellow X, and a yellow
 * line from the character to the object with its name. inset() draws a
 * small top-down map for the stills' corner: saved areas, the path, the
 * target and the character.
 */
public class BotAim {
    public static boolean pref = Utils.getprefb("mc-showaim", false);
    /* Old aims stop showing after this long. */
    static final long KEEP = 30_000;
    static final Color PATH = new Color(40, 220, 255), GOAL = new Color(255, 220, 40), TARGET = new Color(255, 220, 40);

    private static volatile List<Coord2d> path = Collections.emptyList();
    private static volatile Coord2d goal = null, spot = null;
    private static volatile long pathat = 0, gobid = -1, gobat = 0, spotat = 0;
    private static volatile String what = null;

    public static boolean shown() {return(pref || (AutoRun.on && AutoRun.record) || ActionLog.on);}

    /* Walker: the path it is about to follow to goal. */
    public static void path(Coord2d goal, List<Coord2d> path) {
	BotAim.goal = goal;
	BotAim.path = new ArrayList<>(path);
	pathat = System.currentTimeMillis();
    }

    /* Walker: walking ended. */
    public static void walked() {
	path = Collections.emptyList();
    }

    /* A click or item use on an object. */
    public static void gob(Gob g, String how) {
	if(g == null)
	    return;
	gobid = g.id;
	gobat = System.currentTimeMillis();
	String nm = GobView.resname(g);
	what = how + " " + ((nm == null) ? ("object " + g.id) : nm.substring(nm.lastIndexOf('/') + 1));
    }

    /* A click or item use on the ground. */
    public static void spot(Coord2d mc) {
	spot = mc;
	spotat = System.currentTimeMillis();
    }

    private static boolean fresh(long at) {return(System.currentTimeMillis() - at < KEEP);}

    /* One line for captions: "aim: right-click stockpile, 3.2 tiles away; walking 14 tiles", or "". */
    public static String line(GameUI gui) {
	StringBuilder b = new StringBuilder();
	try {
	    Gob pl = (gui.map == null) ? null : gui.map.player();
	    if(fresh(gobat) && (what != null)) {
		Gob g = gui.ui.sess.glob.oc.getgob(gobid);
		b.append(what);
		if(g == null)
		    b.append(" (gone)");
		else if(pl != null)
		    b.append(String.format(Locale.ROOT, ", %.1f tiles away", pl.rc.dist(g.rc) / MCache.tilesz.x));
	    }
	    List<Coord2d> p = path;
	    if(!p.isEmpty() && (pl != null) && (goal != null))
		b.append(b.length() > 0 ? "; " : "").append(String.format(Locale.ROOT, "walking, %.0f tiles to go", pl.rc.dist(goal) / MCache.tilesz.x));
	} catch(RuntimeException e) {
	}
	return(b.toString());
    }

    private static Coord scr(MapView map, Coord2d c) {
	Coord3f s = map.screenxf(c);
	return((s == null) ? null : s.round2());
    }

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	if(!shown())
	    return;
	try {
	    Gob pl = map.player();
	    Coord me = (pl == null) ? null : scr(map, pl.rc);
	    List<Coord2d> p = path;
	    if(!p.isEmpty() && fresh(pathat)) {
		g.chcolor(PATH);
		Coord prev = me;
		for(Coord2d c : p) {
		    Coord s = scr(map, c);
		    if(s == null)
			continue;
		    if(prev != null)
			g.line(prev, s, 2);
		    g.frect(s.sub(3, 3), Coord.of(6, 6));
		    prev = s;
		}
		Coord c = (goal == null) ? null : scr(map, goal);
		if(c != null) {
		    g.chcolor(GOAL);
		    g.line(c.add(-8, -8), c.add(8, 8), 3);
		    g.line(c.add(-8, 8), c.add(8, -8), 3);
		}
	    }
	    if(fresh(gobat)) {
		Gob t = map.ui.sess.glob.oc.getgob(gobid);
		Coord c = (t == null) ? null : scr(map, t.rc);
		if(c != null) {
		    g.chcolor(TARGET);
		    if(me != null)
			g.line(me, c, 2);
		    g.rect(c.sub(10, 10), Coord.of(21, 21));
		    g.chcolor();
		    if(what != null)
			g.atext(what, c.add(0, 18), 0.5, 0);
		}
	    }
	    Coord c = (fresh(spotat) && (spot != null)) ? scr(map, spot) : null;
	    if(c != null) {
		g.chcolor(GOAL);
		g.rect(c.sub(5, 5), Coord.of(11, 11));
	    }
	} catch(RuntimeException e) {
	    /* Loading, or the camera not ready. */
	}
	g.chcolor();
    }

    /*
     * A top-down map of the character's surroundings, size x size pixels,
     * `radius` tiles each way: saved areas (outlined, named), the path,
     * its end, the target and the character (white dot, north up).
     * Null if the character isn't known.
     */
    public static BufferedImage inset(GameUI gui, int size, int radius) {
	Gob pl;
	try {
	    pl = (gui.map == null) ? null : gui.map.player();
	} catch(RuntimeException e) {
	    pl = null;
	}
	if(pl == null)
	    return(null);
	Coord2d me = pl.rc;
	double scale = size / (2.0 * radius * MCache.tilesz.x);
	BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
	java.awt.Graphics2D g = img.createGraphics();
	g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	g.setColor(new Color(10, 20, 10, 200));
	g.fillRect(0, 0, size, size);
	java.util.function.Function<Coord2d, java.awt.Point> at = c -> new java.awt.Point((int)Math.round(size / 2.0 + (c.x - me.x) * scale), (int)Math.round(size / 2.0 + (c.y - me.y) * scale));
	g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 11));
	try {
	    BotManager m = BotManager.get(gui);
	    for(Areas.Area a : m.areas.all()) {
		if(a.hidden)
		    continue;
		haven.Area t;
		try {
		    t = a.tiles(m.lc);
		} catch(Loading l) {
		    continue;
		}
		if(t == null)
		    continue;
		java.awt.Point ul = at.apply(t.ul.mul(MCache.tilesz)), br = at.apply(t.br.mul(MCache.tilesz));
		if((br.x < 0) || (br.y < 0) || (ul.x > size) || (ul.y > size))
		    continue;
		Color c = (a.color == null) ? Color.LIGHT_GRAY : a.color;
		g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 60));
		g.fillRect(ul.x, ul.y, br.x - ul.x, br.y - ul.y);
		g.setColor(c);
		g.drawRect(ul.x, ul.y, br.x - ul.x, br.y - ul.y);
		if(a.name != null)
		    g.drawString(a.name, Math.max(2, ul.x + 2), Math.max(11, ul.y + 11));
	    }
	} catch(RuntimeException e) {
	}
	List<Coord2d> p = path;
	if(!p.isEmpty() && fresh(pathat)) {
	    g.setColor(PATH);
	    g.setStroke(new java.awt.BasicStroke(2));
	    java.awt.Point prev = at.apply(me);
	    for(Coord2d c : p) {
		java.awt.Point s = at.apply(c);
		g.drawLine(prev.x, prev.y, s.x, s.y);
		prev = s;
	    }
	    if(goal != null) {
		java.awt.Point s = at.apply(goal);
		g.setColor(GOAL);
		g.drawLine(s.x - 5, s.y - 5, s.x + 5, s.y + 5);
		g.drawLine(s.x - 5, s.y + 5, s.x + 5, s.y - 5);
	    }
	}
	if(fresh(gobat)) {
	    try {
		Gob t = gui.ui.sess.glob.oc.getgob(gobid);
		if(t != null) {
		    java.awt.Point s = at.apply(t.rc);
		    g.setColor(TARGET);
		    g.drawOval(s.x - 5, s.y - 5, 10, 10);
		}
	    } catch(RuntimeException e) {
	    }
	}
	g.setColor(Color.WHITE);
	g.fillOval(size / 2 - 4, size / 2 - 4, 8, 8);
	g.setColor(new Color(255, 255, 255, 160));
	g.drawRect(0, 0, size - 1, size - 1);
	g.drawString(radius * 2 + " tiles across", 4, size - 4);
	g.dispose();
	return(img);
    }
}
