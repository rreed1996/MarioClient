package haven;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/**
 * MarioClient UI theme: a black and steel-grey "machine" look, compact
 * like Nurgling's windows, drawn in code
 * (no image files), so it scales cleanly with the interface scale.
 *
 * Turned on by default; Options > Interface settings > "MarioClient UI
 * theme" switches back to the stock look. Changes apply after restart,
 * since window layouts are computed when windows are created.
 */
public class Theme {
    public static final boolean on = Utils.getprefb("ui-theme", true);

    /* Palette: black and steel grey, machined. */
    public static final Color BODY     = new Color(16, 17, 19, 244);   /* window background */
    public static final Color BODYHI   = new Color(255, 255, 255, 9);  /* top sheen */
    public static final Color EDGEOUT  = new Color(0, 0, 0, 240);      /* outer frame line */
    public static final Color EDGE     = new Color(104, 110, 118);     /* steel frame */
    public static final Color EDGEHI   = new Color(176, 182, 190);     /* steel bevel highlight */
    public static final Color EDGELO   = new Color(54, 58, 63);        /* steel bevel shadow */
    public static final Color EDGEIN   = new Color(6, 6, 8, 230);      /* inner frame line */
    public static final Color TAB      = new Color(62, 66, 72, 248);   /* title plate, top */
    public static final Color TABLO    = new Color(34, 36, 40, 248);   /* title plate, bottom */
    public static final Color TABHI    = new Color(82, 87, 94, 248);   /* title plate, focused top */
    public static final Color TEXT     = new Color(222, 226, 232);     /* captions, focused */
    public static final Color TEXTDIM  = new Color(140, 146, 154);     /* captions, unfocused */
    public static final Color ACCENT   = new Color(214, 220, 228);     /* close X, checkmarks */
    public static final Color CTRL     = new Color(58, 62, 68, 245);   /* buttons, top */
    public static final Color CTRLLO   = new Color(30, 32, 36, 245);   /* buttons, bottom */
    public static final Color CTRLHI   = new Color(80, 85, 92, 248);   /* buttons, hover top */
    public static final Color CTRLDN   = new Color(24, 26, 29, 248);   /* buttons, pressed */
    public static final Color RIVET    = new Color(128, 134, 142);
    public static final Color RIVETHI  = new Color(210, 215, 222);

    /* Metrics */
    public static final int BORDER = UI.scale(3);
    public static final int TITLEH = UI.scale(22);
    public static final Coord SMRGN = UI.scale(6, 6);   /* content margin, small windows */
    public static final Coord LMRGN = UI.scale(10, 8);  /* content margin, large windows */
    public static final int CBTN = UI.scale(18);

    /* Fonts */
    public static final Font uifont = Text.sans.deriveFont(Font.BOLD);
    public static final Text.Foundry capf = new Text.Foundry(uifont, 13, TEXT).aa(true);
    public static final Text.Foundry capfdim = new Text.Foundry(uifont, 13, TEXTDIM).aa(true);

    /* ---------------------------------------------------------------- */
    /* Drawing helpers                                                   */
    /* ---------------------------------------------------------------- */

    /** Machined steel frame inside the rectangle (ul, sz), with rivets at the corners. */
    public static void frame(GOut g, Coord ul, Coord sz) {
	int b = BORDER;
	g.chcolor(EDGEOUT);
	g.rect(ul, sz);
	g.chcolor(EDGE);
	for(int i = 1; i < b; i++)
	    g.rect(ul.add(i, i), sz.sub(2 * i, 2 * i));
	/* Bevel: light on top/left, dark on bottom/right. */
	g.chcolor(EDGEHI);
	g.line(ul.add(1, 1), ul.add(sz.x - 2, 1), 1);
	g.line(ul.add(1, 1), ul.add(1, sz.y - 2), 1);
	g.chcolor(EDGELO);
	g.line(ul.add(1, sz.y - 2), ul.add(sz.x - 2, sz.y - 2), 1);
	g.line(ul.add(sz.x - 2, 1), ul.add(sz.x - 2, sz.y - 2), 1);
	g.chcolor(EDGEIN);
	g.rect(ul.add(b, b), sz.sub(2 * b, 2 * b));
	if((sz.x > UI.scale(40)) && (sz.y > UI.scale(40))) {
	    int o = b + UI.scale(4);
	    rivet(g, ul.add(o, o));
	    rivet(g, ul.add(sz.x - o - 1, o));
	    rivet(g, ul.add(o, sz.y - o - 1));
	    rivet(g, ul.add(sz.x - o - 1, sz.y - o - 1));
	}
	g.chcolor();
    }

    /** A small domed rivet centered at c. */
    public static void rivet(GOut g, Coord c) {
	int r = Math.max(2, UI.scale(2));
	g.chcolor(EDGEOUT);
	g.fellipse(c, Coord.of(r + 1, r + 1));
	g.chcolor(RIVET);
	g.fellipse(c, Coord.of(r, r));
	g.chcolor(RIVETHI);
	g.fellipse(c.sub(Math.max(1, r / 2), Math.max(1, r / 2)), Coord.of(Math.max(1, r / 2), Math.max(1, r / 2)));
	g.chcolor();
    }

    /** Filled panel: background plus frame. */
    public static void panel(GOut g, Coord ul, Coord sz, Color fill) {
	g.chcolor(fill);
	g.frect(ul, sz);
	g.chcolor(BODYHI);
	g.frect(ul.add(BORDER, BORDER), Coord.of(sz.x - 2 * BORDER, Math.min(UI.scale(24), sz.y / 3)));
	g.chcolor();
	frame(g, ul, sz);
    }

    /**
     * Brushed-steel plate image (title tabs, buttons): vertical gradient,
     * faint horizontal brush lines, beveled edge.
     */
    public static BufferedImage plate(int w, int h, Color top, Color bot, Color edge) {
	BufferedImage img = img(Math.max(1, w), Math.max(1, h));
	Graphics2D g = gfx(img);
	g.setPaint(new GradientPaint(0, 0, top, 0, h, bot));
	g.fillRect(0, 0, w, h);
	g.setColor(new Color(255, 255, 255, 10));
	for(int y = 3; y < h - 2; y += 2)
	    g.drawLine(2, y, w - 3, y);
	g.setColor(EDGEOUT);
	g.drawRect(0, 0, w - 1, h - 1);
	g.setColor(edge);
	g.drawRect(1, 1, w - 3, h - 3);
	g.setColor(EDGEHI);
	g.drawLine(2, 1, w - 3, 1);
	g.setColor(EDGELO);
	g.drawLine(2, h - 2, w - 3, h - 2);
	g.dispose();
	return(img);
    }

    /* ---------------------------------------------------------------- */
    /* Generated images                                                  */
    /* ---------------------------------------------------------------- */

    private static BufferedImage img(int w, int h) {
	return(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB));
    }

    private static Graphics2D gfx(BufferedImage img) {
	Graphics2D g = img.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
	return(g);
    }

    /** Close button images: up, down, hover. */
    public static BufferedImage[] closebtn() {
	BufferedImage[] ret = new BufferedImage[3];
	for(int st = 0; st < 3; st++) {
	    int s = CBTN;
	    BufferedImage img = (st == 1) ? plate(s, s, CTRLDN, CTRLDN, EDGE) :
		plate(s, s, (st == 2) ? CTRLHI : CTRL, CTRLLO, (st == 2) ? EDGEHI : EDGE);
	    Graphics2D g = gfx(img);
	    float m = s * 0.3f, w = Math.max(1.5f, s / 9f);
	    g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	    g.setColor((st == 2) ? Color.WHITE : ACCENT);
	    float o = (st == 1) ? 1 : 0;
	    g.draw(new Line2D.Float(m + o, m + o, s - m + o, s - m + o));
	    g.draw(new Line2D.Float(s - m + o, m + o, m + o, s - m + o));
	    g.dispose();
	    ret[st] = img;
	}
	return(ret);
    }

    /** Resize grip (three diagonal lines). */
    public static void sizer(GOut g, Coord br) {
	int s = UI.scale(12);
	g.chcolor(EDGEHI);
	for(int i = 0; i < 3; i++) {
	    int d = UI.scale(4) * i;
	    g.line(Coord.of(br.x - s + d, br.y - 1), Coord.of(br.x - 1, br.y - s + d), 1);
	}
	g.chcolor();
    }
}
