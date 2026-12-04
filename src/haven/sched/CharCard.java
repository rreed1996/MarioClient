package haven.sched;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import haven.bot.*;

/**
 * A character drawn as one card (owner: the Characters tab and Discord
 * !char), in the client's steel look: a header with the name and meters; an
 * Equipment panel laid out like the game's (slots down both sides of the
 * portrait, empty slots dim); attributes in their stat colours with the
 * gear-and-buffs bonus; skills; the inventory grid; belt and bags. Each
 * section is a riveted steel panel with a title plate. Always the same
 * size, so it reads the same on a phone.
 */
public class CharCard {
    public static final int W = 920, H = 600;
    private static final Font NAME = new Font(Font.SANS_SERIF, Font.BOLD, 24), TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 13);
    private static final Font BIG = new Font(Font.SANS_SERIF, Font.BOLD, 20), MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

    /* The game's equipment slots (Equipory.ecoords order): column (0 left, 1 right, 2 middle) and row. */
    private static final int[][] SLOTS = {
	{0, 0}, {0, 1}, {0, 3}, {1, 3}, {0, 4}, {1, 4}, {0, 5}, {1, 5}, {0, 6}, {1, 6}, {0, 7}, {1, 7},
	{0, 9}, {1, 9}, {0, 10}, {1, 10}, {2, 0}, {1, 1}, {1, 2}, {0, 8}, {1, 8}, {1, 0}, {0, 2},
    };

    static final String[][] ATTRS = {{"str", "Strength", "str"}, {"agi", "Agility", "agi"}, {"int", "Intelligence", "int"},
				     {"con", "Constitution", "con"}, {"prc", "Perception", "per"}, {"csm", "Charisma", "cha"},
				     {"dex", "Dexterity", "dex"}, {"wil", "Will", "wil"}, {"psy", "Psyche", "psy"}};

    public static BufferedImage draw(Map<String, Object> c) {
	BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = img.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
	g.setColor(SteelLaf.BODY);
	g.fillRect(0, 0, W, H);
	new SteelLaf.Riveted(0).paintBorder(null, g, 0, 0, W, H);
	header(g, c, 18, 16, W - 36, 64);
	equipment(g, c, 18, 92, 290, H - 110);
	attributes(g, c, 320, 92, W - 338, 132);
	skills(g, c, 320, 234, W - 338, 108);
	inventory(g, c, 320, 352, 380, H - 370);
	belt(g, c, 712, 352, W - 730, H - 370);
	g.dispose();
	return(img);
    }

    /* ---- Parts ---- */

    /** A steel panel with a title plate; returns the content's top. */
    private static int panel(Graphics2D g, String title, int x, int y, int w, int h) {
	g.setColor(SteelLaf.BODY2);
	g.fillRect(x, y, w, h);
	g.setColor(SteelLaf.EDGEOUT);
	g.drawRect(x, y, w - 1, h - 1);
	g.setColor(SteelLaf.EDGE);
	g.drawRect(x + 1, y + 1, w - 3, h - 3);
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x + 2, y + h - 2, x + w - 2, y + h - 2);
	/* Title plate. */
	int th = 22;
	g.setPaint(new GradientPaint(x, y + 2, SteelLaf.TABHI, x, y + 2 + th, SteelLaf.TABLO));
	g.fillRect(x + 2, y + 2, w - 4, th);
	g.setColor(new Color(255, 255, 255, 12));
	for(int yy = y + 5; yy < y + th; yy += 2)
	    g.drawLine(x + 4, yy, x + w - 5, yy);
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x + 2, y + 2 + th, x + w - 3, y + 2 + th);
	g.setFont(TITLE);
	g.setColor(SteelLaf.TEXT);
	g.drawString(title, x + 26, y + 18);
	rivet(g, x + 13, y + 13);
	rivet(g, x + w - 13, y + 13);
	return(y + th + 8);
    }

    private static void rivet(Graphics2D g, int x, int y) {
	g.setColor(SteelLaf.EDGEOUT);
	g.fill(new Ellipse2D.Double(x - 3, y - 3, 6, 6));
	g.setColor(SteelLaf.RIVET);
	g.fill(new Ellipse2D.Double(x - 2.5, y - 2.5, 5, 5));
	g.setColor(SteelLaf.RIVETHI);
	g.fill(new Ellipse2D.Double(x - 1.8, y - 1.8, 2, 2));
    }

    private static void slot(Graphics2D g, int x, int y, int s) {
	g.setColor(SteelLaf.FIELD);
	g.fillRect(x, y, s, s);
	g.setColor(SteelLaf.EDGEOUT);
	g.drawRect(x, y, s - 1, s - 1);
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x + 1, y + 1, x + s - 2, y + 1);
	g.drawLine(x + 1, y + 1, x + 1, y + s - 2);
	g.setColor(new Color(60, 64, 70));
	g.drawLine(x + 1, y + s - 2, x + s - 2, y + s - 2);
	g.drawLine(x + s - 2, y + 1, x + s - 2, y + s - 2);
    }

    private static Image icon(String res) {
	javax.swing.ImageIcon ic = LedgerTabs.icon(res, 0);
	return((ic == null) ? null : ic.getImage());
    }

    /** An item's picture in a box, with its quality top-right and a count bottom-left. */
    private static void item(Graphics2D g, Map<String, Object> it, int x, int y, int w, int h) {
	String res = Json.str(it.get("res"));
	Image im = (res == null) ? null : icon(res);
	if(im != null)
	    g.drawImage(im, x + 2, y + 2, w - 4, h - 4, null);
	else if(res != null) {
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXTDIM);
	    String n = LedgerTabs.itemname(res);
	    g.drawString(n.substring(0, Math.min(4, n.length())), x + 3, y + h / 2 + 4);
	}
	g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
	FontMetrics fm = g.getFontMetrics();
	if(it.get("q") instanceof Double) {
	    String q = String.valueOf(Math.round((Double)it.get("q")));
	    int tw = fm.stringWidth(q);
	    g.setColor(new Color(0, 0, 0, 190));
	    g.fillRect(x + w - tw - 5, y + 1, tw + 4, 12);
	    g.setColor(Color.WHITE);
	    g.drawString(q, x + w - tw - 3, y + 11);
	}
	if((it.get("n") instanceof Double) && ((Double)it.get("n") > 1)) {
	    String n = String.valueOf(Math.round((Double)it.get("n")));
	    int tw = fm.stringWidth(n);
	    g.setColor(new Color(0, 0, 0, 190));
	    g.fillRect(x + 1, y + h - 13, tw + 4, 12);
	    g.setColor(Color.WHITE);
	    g.drawString(n, x + 3, y + h - 3);
	}
    }

    private static void header(Graphics2D g, Map<String, Object> c, int x, int y, int w, int h) {
	g.setFont(NAME);
	g.setColor(SteelLaf.TEXT);
	g.drawString(String.valueOf(c.get("name")), x + 4, y + 30);
	g.setFont(SMALL);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString("Updated " + LedgerTabs.ago(c.get("at")), x + 6, y + 50);
	/* Meters, right-aligned, one above the other. */
	Map<String, Object> m = Json.obj(c.get("meters"));
	String[][] order = {{"hp", "Health", "200,60,52"}, {"stam", "Stamina", "70,130,220"}, {"nrj", "Energy", "220,190,70"}};
	int my = y + 2;
	for(String[] o : order) {
	    Double v = null;
	    for(Map.Entry<String, Object> e : m.entrySet()) {
		if(e.getKey().contains(o[0]) && (e.getValue() instanceof Double))
		    v = (Double)e.getValue();
	    }
	    if(v == null)
		continue;
	    String[] rgb = o[2].split(",");
	    meter(g, o[1], v, new Color(Integer.parseInt(rgb[0]), Integer.parseInt(rgb[1]), Integer.parseInt(rgb[2])), x + w - 330, my, 330, 16);
	    my += 21;
	}
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x, y + h + 4, x + w, y + h + 4);
    }

    private static void meter(Graphics2D g, String label, double pct, Color col, int x, int y, int w, int h) {
	g.setFont(MED);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString(label, x, y + h - 3);
	int bx = x + 70, bw = w - 70 - 46;
	g.setColor(SteelLaf.EDGEOUT);
	g.fillRect(bx, y + 2, bw, h - 4);
	g.setPaint(new GradientPaint(bx, y + 2, col.brighter(), bx, y + h - 2, col.darker()));
	g.fillRect(bx + 1, y + 3, (int)((bw - 2) * Math.max(0, Math.min(100, pct)) / 100), h - 6);
	g.setColor(SteelLaf.EDGE);
	g.drawRect(bx, y + 2, bw - 1, h - 5);
	g.setColor(SteelLaf.TEXT);
	String t = String.format("%.0f%%", pct);
	g.drawString(t, x + w - g.getFontMetrics().stringWidth(t), y + h - 3);
    }

    private static void equipment(Graphics2D g, Map<String, Object> c, int x, int y, int w, int h) {
	int top = panel(g, "Equipment", x, y, w, h);
	int s = 38, gap = 2, rows = 11;
	int lx = x + 12, rx = x + w - 12 - s, mx = x + (w - s) / 2;
	Map<Integer, Map<String, Object>> by = new HashMap<>();
	List<Map<String, Object>> unplaced = new ArrayList<>();
	if(c.get("equip") instanceof List) {
	    for(Object o : (List<?>)c.get("equip")) {
		Map<String, Object> it = Json.obj(o);
		if(it.get("slot") instanceof Double)
		    by.put((int)Math.round((Double)it.get("slot")), it);
		else
		    unplaced.add(it);
	    }
	}
	/* The portrait between the two columns, under the middle slot. */
	int px = lx + s + 10, pw = rx - px - 10, py = top + s + 10;
	Object pb = c.get("portrait");
	BufferedImage por = null;
	if(pb != null) {
	    try {
		por = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(Json.str(pb))));
	    } catch(Exception e) {
	    }
	}
	g.setColor(SteelLaf.EDGEOUT);
	g.fillRect(px - 2, py - 2, pw + 4, pw + 4);
	if(por != null) {
	    g.drawImage(por, px, py, pw, pw, null);
	} else {
	    g.setColor(SteelLaf.FIELD);
	    g.fillRect(px, py, pw, pw);
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString("no portrait yet", px + pw / 2 - 34, py + pw / 2);
	}
	g.setColor(SteelLaf.EDGE);
	g.drawRect(px - 2, py - 2, pw + 3, pw + 3);
	for(int i = 0; i < SLOTS.length; i++) {
	    int sx = (SLOTS[i][0] == 0) ? lx : (SLOTS[i][0] == 1) ? rx : mx;
	    int sy = top + SLOTS[i][1] * (s + gap);
	    if(sy + s > y + h - 6)
		continue;
	    slot(g, sx, sy, s);
	    Map<String, Object> it = by.get(i);
	    if(it != null)
		item(g, it, sx, sy, s, s);
	}
	/* Equipment names under the portrait. */
	int ny = py + pw + 18;
	g.setFont(SMALL);
	List<Map<String, Object>> all = new ArrayList<>(by.values());
	all.addAll(unplaced);
	for(Map<String, Object> it : all) {
	    if(ny > y + h - 8)
		break;
	    String res = Json.str(it.get("res"));
	    String t = LedgerTabs.itemname(res) + ((it.get("q") instanceof Double) ? String.format("  q%.0f", (Double)it.get("q")) : "");
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString(fit(g, t, pw), px, ny);
	    ny += 14;
	}
    }

    private static String fit(Graphics2D g, String s, int w) {
	FontMetrics fm = g.getFontMetrics();
	if(fm.stringWidth(s) <= w)
	    return(s);
	while((s.length() > 1) && (fm.stringWidth(s + "...") > w))
	    s = s.substring(0, s.length() - 1);
	return(s + "...");
    }

    private static void attributes(Graphics2D g, Map<String, Object> c, int x, int y, int w, int h) {
	int top = panel(g, "Attributes", x, y, w, h);
	Map<String, Object> a = Json.obj(c.get("attrs"));
	int cw = (w - 24) / 3, rh = 32;
	for(int i = 0; i < ATTRS.length; i++) {
	    int cx = x + 12 + (i % 3) * cw, cy = top + (i / 3) * rh;
	    Color col = Cookbook.color(ATTRS[i][2]);
	    g.setColor(col);
	    g.fillRect(cx, cy + 4, 4, 22);
	    g.setFont(MED);
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString(ATTRS[i][1], cx + 10, cy + 13);
	    Object v = a.get(ATTRS[i][0]);
	    if(!(v instanceof List))
		continue;
	    long base = Math.round((Double)((List<?>)v).get(0)), comp = Math.round((Double)((List<?>)v).get(1));
	    g.setFont(BIG);
	    g.setColor(SteelLaf.TEXT);
	    String bs = String.valueOf(base);
	    int bx = cx + cw - 70;
	    g.drawString(bs, bx, cy + 24);
	    if(comp != base) {
		g.setFont(MED);
		g.setColor((comp > base) ? new Color(120, 200, 120) : new Color(220, 110, 100));
		g.drawString(((comp > base) ? "+" : "") + (comp - base), bx + g.getFontMetrics(BIG).stringWidth(bs) + 4, cy + 24);
	    }
	}
    }

    private static final String[][] SKILLS = {{"unarmed", "Unarmed"}, {"melee", "Melee"}, {"ranged", "Marksmanship"}, {"explore", "Exploration"},
					      {"stealth", "Stealth"}, {"sewing", "Sewing"}, {"smithing", "Smithing"}, {"masonry", "Masonry"},
					      {"carpentry", "Carpentry"}, {"cooking", "Cooking"}, {"farming", "Farming"}, {"survive", "Survival"}, {"lore", "Lore"}};

    private static void skills(Graphics2D g, Map<String, Object> c, int x, int y, int w, int h) {
	int top = panel(g, "Skills", x, y, w, h);
	Map<String, Object> a = Json.obj(c.get("attrs"));
	int cw = (w - 24) / 4, rh = 18, n = 0;
	for(String[] s : SKILLS) {
	    Object v = a.get(s[0]);
	    if(!(v instanceof List))
		continue;
	    long base = Math.round((Double)((List<?>)v).get(0)), comp = Math.round((Double)((List<?>)v).get(1));
	    int cx = x + 12 + (n % 4) * cw, cy = top + (n / 4) * rh;
	    if(cy + rh > y + h)
		break;
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString(s[1], cx, cy + 12);
	    g.setFont(MED);
	    g.setColor(SteelLaf.TEXT);
	    String t = base + ((comp != base) ? (" (" + comp + ")") : "");
	    g.drawString(t, cx + cw - 16 - g.getFontMetrics().stringWidth(t), cy + 12);
	    n++;
	}
	if(n == 0) {
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString("No skills recorded yet.", x + 12, top + 12);
	}
    }

    private static void inventory(Graphics2D g, Map<String, Object> c, int x, int y, int w, int h) {
	int top = panel(g, "Inventory", x, y, w, h);
	List<?> isz = (c.get("invsz") instanceof List) ? (List<?>)c.get("invsz") : Arrays.asList(4.0, 4.0);
	int iw = (int)Math.round((Double)isz.get(0)), ih = (int)Math.round((Double)isz.get(1));
	int cs = Math.min(40, Math.min((w - 24) / Math.max(1, iw), (y + h - 10 - top) / Math.max(1, ih)));
	int gx = x + (w - iw * cs) / 2, gy = top + 2;
	for(int ix = 0; ix < iw; ix++)
	    for(int iy = 0; iy < ih; iy++)
		slot(g, gx + ix * cs, gy + iy * cs, cs);
	if(c.get("inv") instanceof List) {
	    for(Object o : (List<?>)c.get("inv")) {
		Map<String, Object> it = Json.obj(o);
		String res = Json.str(it.get("res"));
		if(res == null)
		    continue;
		Map<String, Object> e = LedgerTabs.cat().get(res);
		int w2 = ((e != null) && (e.get("w") instanceof Double)) ? (int)Math.round((Double)e.get("w")) : 1;
		int h2 = ((e != null) && (e.get("h") instanceof Double)) ? (int)Math.round((Double)e.get("h")) : 1;
		int ix = (int)Math.round((Double)it.get("x")), iy = (int)Math.round((Double)it.get("y"));
		item(g, it, gx + ix * cs, gy + iy * cs, w2 * cs, h2 * cs);
	    }
	}
    }

    private static void belt(Graphics2D g, Map<String, Object> c, int x, int y, int w, int h) {
	int top = panel(g, "Belt and bags", x, y, w, h);
	List<?> l = (c.get("carried") instanceof List) ? (List<?>)c.get("carried") : new ArrayList<>();
	if(l.isEmpty()) {
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString("Nothing, or the belt isn't open.", x + 12, top + 14);
	    return;
	}
	int s = 34, cy = top;
	for(Object o : l) {
	    if(cy + s > y + h - 6)
		break;
	    Map<String, Object> it = Json.obj(o);
	    slot(g, x + 12, cy, s);
	    item(g, it, x + 12, cy, s, s);
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(fit(g, LedgerTabs.itemname(Json.str(it.get("res"))), w - s - 34), x + 12 + s + 8, cy + 21);
	    cy += s + 4;
	}
    }

    /** The card as a PNG file in the Scheduler's folder (for Discord). */
    public static java.nio.file.Path png(Map<String, Object> c) {
	try {
	    java.nio.file.Path f = SchedData.dir().resolve("char-" + String.valueOf(c.get("name")).replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
	    javax.imageio.ImageIO.write(draw(c), "png", f.toFile());
	    return(f);
	} catch(Exception e) {
	    return(null);
	}
    }
}
