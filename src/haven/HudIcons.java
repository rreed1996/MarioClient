package haven;

import java.awt.*;
import java.awt.geom.*;
import java.awt.geom.Area;
import java.awt.image.BufferedImage;

/* HUD button icons, drawn in code on a 32x32 grid and scaled. */
public class HudIcons {
    static final Color OUTLINE = new Color(8, 8, 10, 235);
    static final Color STEEL = new Color(196, 202, 212);
    static final Color STEELDK = new Color(120, 127, 137);
    static final Color WHITE = new Color(236, 238, 242);

    public static final String[] NAMES = {
	"claim", "village", "realm", "map", "icons",
	"inventory", "equipment", "character", "kin", "options", "search", "chat",
	"newfolder", "newarea",
    };

    /*
     * Pixel art pictures for icons, in boticons/NAME.png beside this class
     * (made with PixelLab, cut to their outline). An icon with no picture
     * is drawn in code as before.
     */
    private static final java.util.Map<String, BufferedImage> pictures = new java.util.HashMap<>();
    private static final BufferedImage NONE = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

    private static synchronized BufferedImage picture(String name) {
	BufferedImage ret = pictures.get(name);
	if(ret == null) {
	    ret = NONE;
	    if(name.matches("[a-z0-9-]+")) {
		try(java.io.InputStream in = HudIcons.class.getResourceAsStream("boticons/" + name + ".png")) {
		    if(in != null) {
			BufferedImage im = javax.imageio.ImageIO.read(in);
			if(im != null)
			    ret = im;
		    }
		} catch(java.io.IOException e) {
		}
	    }
	    pictures.put(name, ret);
	}
	return((ret == NONE) ? null : ret);
    }

    /* The icon called name, sz pixels square. */
    public static BufferedImage get(String name, int sz) {
	BufferedImage img = new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB);
	Graphics2D g = img.createGraphics();
	BufferedImage pic = picture(name);
	if(pic != null) {
	    /* Scaled to fit, keeping its shape, in the middle. */
	    double f = Math.min((double)sz / pic.getWidth(), (double)sz / pic.getHeight());
	    int w = Math.max(1, (int)Math.round(pic.getWidth() * f)), h = Math.max(1, (int)Math.round(pic.getHeight() * f));
	    boolean whole = (f >= 1) && (Math.abs(f - Math.rint(f)) < 0.01);
	    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, whole ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BICUBIC);
	    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
	    g.drawImage(pic, (sz - w) / 2, (sz - h) / 2, w, h, null);
	    g.dispose();
	    return(img);
	}
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
	g.scale(sz / 32.0, sz / 32.0);
	g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	switch(name) {
	case "claim":     claim(g); break;
	case "village":   village(g); break;
	case "realm":     realm(g); break;
	case "map":       map(g); break;
	case "icons":     icons(g); break;
	case "inventory": inventory(g); break;
	case "equipment": equipment(g); break;
	case "character": character(g); break;
	case "kin":       kin(g); break;
	case "options":   options(g); break;
	case "search":    search(g); break;
	case "chat":      chat(g); break;
	case "newfolder": newfolder(g); break;
	case "newarea":   newarea(g); break;
	default:
	    if(!BotIcons.draw(name, g))
		throw(new IllegalArgumentException("no HUD icon " + name));
	}
	g.dispose();
	return(img);
    }

    /* Fills s with c and outlines it. */
    static void shape(Graphics2D g, Shape s, Color c) {
	g.setColor(c);
	g.fill(s);
	g.setColor(OUTLINE);
	g.draw(s);
    }

    static void line(Graphics2D g, Color c, float w, double x1, double y1, double x2, double y2) {
	Stroke o = g.getStroke();
	Line2D l = new Line2D.Double(x1, y1, x2, y2);
	g.setColor(OUTLINE);
	g.setStroke(new BasicStroke(w + 2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.draw(l);
	g.setColor(c);
	g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.draw(l);
	g.setStroke(o);
    }

    static Path2D poly(double... xy) {
	Path2D p = new Path2D.Double();
	p.moveTo(xy[0], xy[1]);
	for(int i = 2; i < xy.length; i += 2)
	    p.lineTo(xy[i], xy[i + 1]);
	p.closePath();
	return(p);
    }

    /* Personal claims: a staked-out plot of grass. */
    private static void claim(Graphics2D g) {
	shape(g, new Rectangle2D.Double(6, 8, 20, 18), new Color(92, 158, 74));
	Stroke o = g.getStroke();
	g.setColor(new Color(236, 230, 200));
	g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] {3f, 2f}, 0f));
	g.draw(new Rectangle2D.Double(9, 11, 14, 12));
	g.setStroke(o);
	Color post = new Color(168, 120, 72);
	for(double[] p : new double[][] {{4, 6}, {24, 6}, {4, 24}, {24, 24}})
	    shape(g, new Rectangle2D.Double(p[0], p[1], 4, 4), post);
    }

    /* Village claims: a red banner on a pole. */
    private static void village(Graphics2D g) {
	line(g, STEEL, 2f, 9, 4, 9, 28);
	shape(g, poly(10, 5, 27, 5, 23, 10.5, 27, 16, 10, 16), new Color(208, 52, 46));
	shape(g, new Ellipse2D.Double(7, 2, 4, 4), STEEL);
    }

    /* Provinces: a crown. */
    private static void realm(Graphics2D g) {
	Color gold = new Color(232, 186, 58);
	shape(g, poly(4, 11, 10, 17, 16, 7, 22, 17, 28, 11, 26, 24, 6, 24), gold);
	shape(g, new Rectangle2D.Double(6, 23, 20, 4), gold);
	shape(g, new Ellipse2D.Double(14, 18, 4, 4), new Color(206, 40, 52));
	for(double x : new double[] {4, 16, 28})
	    shape(g, new Ellipse2D.Double(x - 2, (x == 16) ? 3.5 : 7.5, 4, 4), gold);
    }

    /* Map: a folded sheet with land and a river. */
    private static void map(Graphics2D g) {
	Path2D sheet = poly(3, 7, 11, 4, 21, 7, 29, 4, 29, 25, 21, 28, 11, 25, 3, 28);
	shape(g, sheet, new Color(222, 210, 168));
	Shape clip = g.getClip();
	g.clip(sheet);
	g.setColor(new Color(104, 168, 80));
	g.fill(poly(3, 16, 12, 12, 20, 15, 29, 11, 29, 28, 3, 28));
	g.setColor(new Color(70, 136, 214));
	g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.draw(new QuadCurve2D.Double(14, 28, 13, 19, 23, 14));
	g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.setClip(clip);
	g.setColor(new Color(0, 0, 0, 70));
	g.draw(new Line2D.Double(11, 4, 11, 25));
	g.draw(new Line2D.Double(21, 7, 21, 28));
	g.setColor(OUTLINE);
	g.draw(sheet);
    }

    /* Icon settings: a map pin. */
    private static void icons(Graphics2D g) {
	Path2D pin = new Path2D.Double();
	pin.moveTo(16, 29);
	pin.curveTo(11, 21, 6, 17, 6, 12);
	pin.curveTo(6, 6, 10.5, 3, 16, 3);
	pin.curveTo(21.5, 3, 26, 6, 26, 12);
	pin.curveTo(26, 17, 21, 21, 16, 29);
	pin.closePath();
	shape(g, pin, new Color(62, 138, 226));
	shape(g, new Ellipse2D.Double(12, 8, 8, 8), WHITE);
    }

    /* Inventory: a tied sack. */
    private static void inventory(Graphics2D g) {
	Color leather = new Color(176, 116, 64);
	Path2D sack = new Path2D.Double();
	sack.moveTo(12, 10);
	sack.curveTo(5, 14, 4, 22, 6, 26);
	sack.quadTo(16, 30, 26, 26);
	sack.curveTo(28, 22, 27, 14, 20, 10);
	sack.closePath();
	shape(g, sack, leather);
	shape(g, poly(11, 4, 16, 7, 21, 4, 20, 10, 12, 10), leather);
	line(g, new Color(226, 196, 120), 2f, 11, 10.5, 21, 10.5);
    }

    /* Equipment: a breastplate. */
    private static void equipment(Graphics2D g) {
	Path2D p = poly(9, 4, 13, 6, 19, 6, 23, 4, 28, 8, 25, 13, 24, 26, 16, 29, 8, 26, 7, 13, 4, 8);
	shape(g, p, STEEL);
	g.setColor(STEELDK);
	g.draw(new Line2D.Double(16, 9, 16, 26));
	g.draw(new QuadCurve2D.Double(10, 16, 16, 19, 22, 16));
    }

    /* Character sheet: a person on a page. */
    private static void character(Graphics2D g) {
	shape(g, new Rectangle2D.Double(6, 3, 20, 26), new Color(226, 216, 186));
	Color body = new Color(84, 104, 140);
	shape(g, new Ellipse2D.Double(12, 7, 8, 8), body);
	shape(g, new Arc2D.Double(9, 16, 14, 14, 0, 180, Arc2D.CHORD), body);
	g.setColor(new Color(0, 0, 0, 90));
	g.draw(new Line2D.Double(10, 26, 22, 26));
    }

    /* Kith & kin: a heart. */
    private static void kin(Graphics2D g) {
	Path2D h = new Path2D.Double();
	h.moveTo(16, 28);
	h.curveTo(8, 22, 3, 17, 3, 11);
	h.curveTo(3, 6, 7, 3.5, 10.5, 3.5);
	h.curveTo(13, 3.5, 15, 5, 16, 7.5);
	h.curveTo(17, 5, 19, 3.5, 21.5, 3.5);
	h.curveTo(25, 3.5, 29, 6, 29, 11);
	h.curveTo(29, 17, 24, 22, 16, 28);
	h.closePath();
	shape(g, h, new Color(216, 56, 72));
	g.setColor(new Color(255, 255, 255, 120));
	g.fill(new Ellipse2D.Double(7, 7, 5, 4));
    }

    /* Options: a gear. */
    private static void options(Graphics2D g) {
	int teeth = 8;
	Path2D gear = new Path2D.Double();
	for(int i = 0; i < teeth * 4; i++) {
	    double a = (Math.PI * 2 * i) / (teeth * 4) - (Math.PI / (teeth * 4));
	    double r = ((i % 4) < 2) ? 13.5 : 10;
	    double x = 16 + Math.cos(a) * r, y = 16 + Math.sin(a) * r;
	    if(i == 0) gear.moveTo(x, y); else gear.lineTo(x, y);
	}
	gear.closePath();
	Area a = new Area(gear);
	a.subtract(new Area(new Ellipse2D.Double(11, 11, 10, 10)));
	shape(g, a, STEEL);
    }

    /* Search: a magnifying glass. */
    private static void search(Graphics2D g) {
	line(g, STEELDK, 4f, 19, 19, 27, 27);
	Area ring = new Area(new Ellipse2D.Double(4, 4, 18, 18));
	shape(g, new Ellipse2D.Double(7, 7, 12, 12), new Color(150, 200, 236));
	ring.subtract(new Area(new Ellipse2D.Double(7, 7, 12, 12)));
	shape(g, ring, STEEL);
    }

    /* Chat: a speech bubble. */
    private static void chat(Graphics2D g) {
	RoundRectangle2D b = new RoundRectangle2D.Double(3, 5, 26, 17, 7, 7);
	Area a = new Area(b);
	a.add(new Area(poly(8, 20, 8, 28, 15, 21)));
	shape(g, a, WHITE);
	g.setColor(new Color(70, 78, 90));
	for(double x : new double[] {10, 16, 22})
	    g.fill(new Ellipse2D.Double(x - 1.8, 11.7, 3.6, 3.6));
    }

    /* A small green plus badge in the bottom-right corner. */
    private static void plus(Graphics2D g) {
	shape(g, new Ellipse2D.Double(18, 18, 13, 13), new Color(72, 170, 84));
	line(g, WHITE, 2.2f, 24.5, 21, 24.5, 28);
	line(g, WHITE, 2.2f, 21, 24.5, 28, 24.5);
    }

    /* New folder: a folder with a plus. */
    private static void newfolder(Graphics2D g) {
	Color f = new Color(206, 176, 104);
	shape(g, poly(3, 8, 12, 8, 15, 11, 27, 11, 27, 26, 3, 26), f);
	g.setColor(new Color(255, 255, 255, 60));
	g.fill(new Rectangle2D.Double(4, 12, 22, 3));
	plus(g);
    }

    /* New area: a dashed marked-out rectangle with a plus. */
    private static void newarea(Graphics2D g) {
	shape(g, new Rectangle2D.Double(3, 5, 22, 19), new Color(70, 96, 70, 200));
	Stroke o = g.getStroke();
	g.setColor(new Color(236, 230, 200));
	g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] {3f, 2f}, 0f));
	g.draw(new Rectangle2D.Double(6, 8, 16, 13));
	g.setStroke(o);
	plus(g);
    }

    /*
     * Steel button images {up, down, hover} of size s showing icon name,
     * for IButton: the same plates as the HUD buttons.
     */
    public static BufferedImage[] button(String name, int s) {
	int m = Math.max(UI.scale(4), s / 6);
	BufferedImage ic = get(name, s - m);
	Color[][] st = {
	    {Theme.CTRL, Theme.CTRLLO, Theme.EDGE},
	    {Theme.CTRL, Theme.CTRLDN, Color.WHITE},
	    {Theme.CTRLHI, Theme.CTRLLO, Theme.EDGEHI},
	};
	BufferedImage[] ret = new BufferedImage[3];
	for(int i = 0; i < 3; i++) {
	    BufferedImage p = Theme.plate(s, s, st[i][0], st[i][1], st[i][2]);
	    Graphics2D g = p.createGraphics();
	    int o = (i == 1) ? 1 : 0;
	    g.drawImage(ic, (m / 2) + o, (m / 2) + o, null);
	    g.dispose();
	    ret[i] = p;
	}
	return(ret);
    }
}
