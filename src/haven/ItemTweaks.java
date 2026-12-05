package haven;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.*;

/**
 * MarioClient: small inventory and item changes chosen by the owner from
 * the other clients (CLIENT-SURVEY.md, "Inventory and items", 2026-12-05),
 * each with its own switch on Options > Custom settings > Items:
 *
 *  - a stack's contents pop open only while Shift is held (stackshift);
 *  - an item's progress as a number (meternum), and a curiosity's study
 *    time in real hours and minutes (studytime);
 *  - container windows that would open on top of another open beside it
 *    (spread);
 *  - the held item is not dropped into water (nodropwater), or anywhere
 *    (nodrop), unless Ctrl is held.
 *
 * The stock files only call the hooks here.
 */
public class ItemTweaks {
    public static boolean stackshift = Utils.getprefb("mc-stackshift", false);
    public static boolean meternum = Utils.getprefb("mc-meternum", false);
    public static boolean studytime = Utils.getprefb("mc-studytime", false);
    public static boolean spread = Utils.getprefb("mc-wndspread", false);
    public static boolean nodropwater = Utils.getprefb("mc-nodropwater", false);
    public static boolean nodrop = Utils.getprefb("mc-nodrop", false);
    public static boolean sortbtn = Utils.getprefb("mc-sortbtn", true);

    public static void setstackshift(boolean v) {stackshift = v; Utils.setprefb("mc-stackshift", v);}
    public static void setmeternum(boolean v) {meternum = v; Utils.setprefb("mc-meternum", v);}
    public static void setstudytime(boolean v) {studytime = v; Utils.setprefb("mc-studytime", v);}
    public static void setspread(boolean v) {spread = v; Utils.setprefb("mc-wndspread", v);}
    public static void setnodropwater(boolean v) {nodropwater = v; Utils.setprefb("mc-nodropwater", v);}
    public static void setnodrop(boolean v) {nodrop = v; Utils.setprefb("mc-nodrop", v);}
    public static void setsortbtn(boolean v) {sortbtn = v; Utils.setprefb("mc-sortbtn", v);}

    /* ---- Stack contents only with Shift (WItem.mousehover) ---- */

    public static boolean hoverok(UI ui) {
	return(!stackshift || ui.modshift);
    }

    /* ---- Progress number and study time (WItem.draw) ---- */

    private static final Map<String, Tex> cache = new LinkedHashMap<String, Tex>(64, 0.75f, true) {
	    protected boolean removeEldestEntry(Map.Entry<String, Tex> e) {return(size() > 300);}
	};
    private static final Color METERC = new Color(255, 255, 255), TIMEC = new Color(150, 220, 255);

    private static Tex text(String s, Color c) {
	String key = s + "|" + c.getRGB();
	synchronized(cache) {
	    Tex t = cache.get(key);
	    if(t == null) {
		Text.Foundry f = new Text.Foundry(Text.sans.deriveFont(java.awt.Font.BOLD, (float)UI.scale(10)));
		BufferedImage img = Utils.outline2(f.render(s, c).img, Utils.contrast(c));
		cache.put(key, t = new TexI(img));
	    }
	    return(t);
	}
    }

    /**
     * A curiosity's study time in game seconds, or -1: the number field
     * named by fact info.curio.time of the item info whose class name has
     * fact info.curio (read by name, as the info comes from the server).
     */
    private static int curiotime(List<ItemInfo> info) {
	String cls = haven.bot.GameFacts.s("info.curio"), fld = haven.bot.GameFacts.s("info.curio.time");
	for(ItemInfo inf : info) {
	    if(!inf.getClass().getSimpleName().contains(cls))
		continue;
	    try {
		Object v = inf.getClass().getField(fld).get(inf);
		if(v instanceof Number)
		    return(((Number)v).intValue());
	    } catch(Exception e) {
	    }
	}
	return(-1);
    }

    /** "2d 3h", "5h 12m", "42m": a time in real seconds, short. */
    public static String timetext(double s) {
	long m = Math.max(1, Math.round(s / 60));
	if(m >= 2880)
	    return(String.format("%dd %dh", m / 1440, (m % 1440) / 60));
	if(m >= 60)
	    return(String.format("%dh %dm", m / 60, m % 60));
	return(m + "m");
    }

    /** Called at the end of WItem.draw: meter is the item's progress 0-1, or null. */
    public static void drawitem(GOut g, WItem w, Coord sz, Double meter) {
	if(!meternum && !studytime)
	    return;
	try {
	    if(meternum && (meter != null) && (meter > 0))
		g.aimage(text((int)Math.floor(meter * 100) + "%", METERC), sz.div(2), 0.5, 0.5);
	    if(studytime) {
		int t = curiotime(w.item.info());
		if(t > 0) {
		    double left = t * (((meter != null) && (meter > 0)) ? (1 - meter) : 1.0);
		    double ratio = haven.bot.GameFacts.d("num.timeratio");
		    g.aimage(text(timetext(left / ratio), TIMEC), Coord.of(sz.x / 2, sz.y), 0.5, 1.0);
		}
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	}
    }

    /* ---- Container windows spread out (GameUI's "misc" windows) ---- */

    /**
     * Where to put window wnd that the game wants at c: there, unless
     * another window already sits at that spot; then beside the windows in
     * the way (to the right, then a new row below), kept on screen.
     */
    public static Coord spreadpos(GameUI gui, Widget wnd, Coord c) {
	if(!spread || !(wnd instanceof Window))
	    return(c);
	int tol = UI.scale(12), gap = UI.scale(4);
	Coord p = c;
	for(int tries = 0; tries < 30; tries++) {
	    Window hit = null;
	    for(Window o : gui.children(Window.class)) {
		if((o == wnd) || !o.visible())
		    continue;
		if((Math.abs(o.c.x - p.x) < tol) && (Math.abs(o.c.y - p.y) < tol)) {
		    hit = o;
		    break;
		}
	    }
	    if(hit == null)
		return(p);
	    p = Coord.of(hit.c.x + hit.sz.x + gap, hit.c.y);
	    if(p.x + wnd.sz.x > gui.sz.x)
		p = Coord.of(c.x, hit.c.y + hit.sz.y + gap);
	    if(p.y + wnd.sz.y > gui.sz.y)
		return(c);
	}
	return(c);
    }

    /* ---- Item drop protection (MapView.drop) ---- */

    /**
     * Should a click on the map with an item held NOT drop it? Ctrl always
     * drops. The item lands where the character stands, so "water" is
     * judged by the tile under the character (fact tile.water).
     */
    public static boolean blockdrop(MapView mv) {
	if(mv.ui.modctrl || (!nodrop && !nodropwater))
	    return(false);
	if(nodrop) {
	    mv.ui.msg("Hold Ctrl to drop the held item (item drop protection).");
	    return(true);
	}
	try {
	    Gob pl = mv.player();
	    if(pl == null)
		return(false);
	    MCache map = mv.ui.sess.glob.map;
	    Resource r = map.tilesetr(map.gettile(pl.rc.floor(MCache.tilesz)));
	    if(r == null)
		return(false);
	    for(String wname : haven.bot.GameFacts.list("tile.water")) {
		if(r.name.equals(wname) || r.name.startsWith(wname + "-")) {
		    mv.ui.msg("Not dropping the held item into water; hold Ctrl to drop it anyway.");
		    return(true);
		}
	    }
	} catch(Loading l) {
	}
	return(false);
    }
}
