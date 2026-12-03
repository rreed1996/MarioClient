package haven;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.*;

/**
 * MarioClient: the numbers drawn on items in inventories (owner: choose
 * where the stack count and quality go, their look, and quality colors by
 * level, like Nurgling offers). Replaces the stock count overlay while on.
 *
 * Two labels, "count" and "q", each: shown, corner, text size, color, a dark
 * backing. Quality also: decimals, a color for contents' quality (a bucket
 * of water), and color rules: from quality N upward, use color C (highest
 * matching rule wins). Saved as preferences "mc-il-...".
 */
public class ItemLabels {
    /** Master switch: off = the stock count, and quality as the game draws it. */
    public static boolean on = Utils.getprefb("mc-il-on", true);
    public static void seton(boolean v) {on = v; Utils.setprefb("mc-il-on", v); changed();}

    public static final int TL = 0, TR = 1, BL = 2, BR = 3;
    public static final String[] CORNERS = {"Top left", "Top right", "Bottom left", "Bottom right"};

    public static class Label {
	public final String id;
	public boolean show;
	public int corner, size;
	public Color color;
	public boolean back;

	Label(String id, boolean show, int corner, int size, Color color, boolean back) {
	    this.id = id;
	    this.show = Utils.getprefb("mc-il-" + id + "-show", show);
	    this.corner = Utils.clip(Utils.getprefi("mc-il-" + id + "-corner", corner), 0, 3);
	    this.size = Utils.clip(Utils.getprefi("mc-il-" + id + "-size", size), 8, 18);
	    this.color = parse(Utils.getpref("mc-il-" + id + "-color", null), color);
	    this.back = Utils.getprefb("mc-il-" + id + "-back", back);
	}

	public void save() {
	    Utils.setprefb("mc-il-" + id + "-show", show);
	    Utils.setprefi("mc-il-" + id + "-corner", corner);
	    Utils.setprefi("mc-il-" + id + "-size", size);
	    Utils.setpref("mc-il-" + id + "-color", hex(color));
	    Utils.setprefb("mc-il-" + id + "-back", back);
	    changed();
	}
    }

    /** From quality min upward, color c. */
    public static class Rule {
	public int min;
	public Color c;
	public Rule(int min, Color c) {this.min = min; this.c = c;}
    }

    public static final Label count = new Label("count", true, BR, 10, Color.WHITE, false);
    public static final Label q = new Label("q", true, TR, 10, new Color(120, 220, 240), true);
    public static boolean qdec = Utils.getprefb("mc-il-q-dec", false);
    public static Color qcont = parse(Utils.getpref("mc-il-q-cont", null), new Color(130, 150, 240));
    public static boolean qrules = Utils.getprefb("mc-il-q-rules", true);
    public static final List<Rule> rules = loadrules();
    private static int version = 0;

    private static List<Rule> loadrules() {
	List<Rule> ret = new ArrayList<>();
	String s = Utils.getpref("mc-il-q-rulelist", null);
	if(s == null) {
	    ret.add(new Rule(0, new Color(190, 190, 190)));
	    ret.add(new Rule(10, Color.WHITE));
	    ret.add(new Rule(30, new Color(90, 220, 90)));
	    ret.add(new Rule(60, new Color(80, 160, 255)));
	    ret.add(new Rule(100, new Color(200, 110, 255)));
	    ret.add(new Rule(150, new Color(255, 200, 40)));
	} else {
	    for(String p : s.split(",")) {
		String[] kv = p.split(":");
		if(kv.length != 2)
		    continue;
		try {
		    ret.add(new Rule(Integer.parseInt(kv[0].trim()), parse(kv[1], Color.WHITE)));
		} catch(NumberFormatException e) {
		}
	    }
	}
	ret.sort(Comparator.comparingInt(r -> r.min));
	return(ret);
    }

    public static void saverules() {
	rules.sort(Comparator.comparingInt(r -> r.min));
	List<String> out = new ArrayList<>();
	for(Rule r : rules)
	    out.add(r.min + ":" + hex(r.c));
	Utils.setpref("mc-il-q-rulelist", String.join(",", out));
	Utils.setprefb("mc-il-q-dec", qdec);
	Utils.setpref("mc-il-q-cont", hex(qcont));
	Utils.setprefb("mc-il-q-rules", qrules);
	changed();
    }

    static void changed() {
	version++;
	cache.clear();
    }

    public static String hex(Color c) {
	return(String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue()));
    }

    public static Color parse(String s, Color def) {
	if(s == null)
	    return(def);
	try {
	    return(new Color(Integer.parseInt(s.trim().replace("#", ""), 16)));
	} catch(NumberFormatException e) {
	    return(def);
	}
    }

    /** The color for quality v: the highest rule at or below it, else the label color. */
    public static Color qcolor(double v, boolean contents) {
	if(contents)
	    return(qcont);
	if(!qrules)
	    return(q.color);
	Color ret = q.color;
	for(Rule r : rules) {
	    if(v >= r.min)
		ret = r.c;
	}
	return(ret);
    }

    /* Rendered texts, by text, size, color and backing. */
    private static final Map<String, Tex> cache = new LinkedHashMap<String, Tex>(64, 0.75f, true) {
	    protected boolean removeEldestEntry(Map.Entry<String, Tex> e) {return(size() > 400);}
	};

    private static Tex render(String text, int size, Color c, boolean back) {
	String key = text + "|" + size + "|" + c.getRGB() + "|" + back;
	synchronized(cache) {
	    Tex t = cache.get(key);
	    if(t != null)
		return(t);
	}
	Text.Foundry f = new Text.Foundry(Text.sans.deriveFont(java.awt.Font.BOLD, (float)UI.scale(size)));
	BufferedImage img = Utils.outline2(f.render(text, c).img, Utils.contrast(c));
	if(back) {
	    int px = UI.scale(1);
	    BufferedImage b = TexI.mkbuf(Coord.of(img.getWidth() + 2 * px, img.getHeight()));
	    java.awt.Graphics2D g = b.createGraphics();
	    g.setColor(new Color(0, 0, 0, 140));
	    g.fillRect(0, 0, b.getWidth(), b.getHeight());
	    g.drawImage(img, px, 0, null);
	    g.dispose();
	    img = b;
	}
	Tex t = new TexI(img);
	synchronized(cache) {cache.put(key, t);}
	return(t);
    }

    private static void place(GOut g, Coord sz, Tex t, int corner) {
	double ax = ((corner == TR) || (corner == BR)) ? 1 : 0;
	double ay = ((corner == BL) || (corner == BR)) ? 1 : 0;
	g.aimage(t, Coord.of((int)Math.round(sz.x * ax), (int)Math.round(sz.y * ay)), ax, ay);
    }

    public static String qtext(double v) {
	return(qdec ? String.format(Locale.ROOT, "%.1f", v) : Integer.toString((int)Math.round(v)));
    }

    /**
     * Draws the labels on an item of size sz: count num (< 0: none) and
     * quality v (< 0: none; contents: it is the contents' quality). When both
     * want the same corner, quality moves to the next corner along the top or
     * bottom so they don't overlap.
     */
    public static void draw(GOut g, Coord sz, int num, double v, boolean contents) {
	int qc = q.corner;
	boolean shownum = count.show && (num >= 0);
	if(shownum && q.show && (v >= 0) && (qc == count.corner))
	    qc = qc ^ 1;
	if(shownum)
	    place(g, sz, render(Integer.toString(num), count.size, count.color, count.back), count.corner);
	if(q.show && (v >= 0))
	    place(g, sz, render(qtext(v), q.size, qcolor(v, contents), q.back), qc);
    }
}
