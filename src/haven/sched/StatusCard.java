package haven.sched;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/**
 * !status as a picture (owner, 2026-12-04: "send it as a photo like the
 * character page"): the same riveted steel look as CharCard. Header with
 * the time and the Scheduler's build; a "Now" panel (runs going on, games
 * open); a "Storage" panel (total, a bar split by part with a legend, free
 * space); a "Next scheduled" table (ID, Event, Starts).
 */
public class StatusCard {
    public static final int W = 760;
    private static final Font NAME = new Font(Font.SANS_SERIF, Font.BOLD, 24), BIG = new Font(Font.SANS_SERIF, Font.BOLD, 20);
    private static final Font MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    private static final Font MONO = new Font(Font.MONOSPACED, Font.BOLD, 13);

    /** What the card shows. */
    public static class Data {
	public String build = "?", newer = null;
	/** Runs going on: {"#1", job, "Main / Mario", now line or ""}. */
	public final List<String[]> runs = new ArrayList<>();
	public final List<String> games = new ArrayList<>();
	/** Storage parts: label, bytes. */
	public final List<Object[]> parts = new ArrayList<>();
	public long free = -1;
	/** Next schedules: {"#4", event, starts}. */
	public final List<String[]> next = new ArrayList<>();
    }

    private static final Color[] PARTCOL = {new Color(214, 120, 60), new Color(90, 150, 220), new Color(150, 110, 200), new Color(110, 180, 110), new Color(200, 180, 80), new Color(160, 160, 160)};

    public static BufferedImage draw(Data d) {
	int nowh = 40 + 22 * Math.max(1, d.runs.size() * 2) + 24;
	int storh = 118;
	int nexth = 40 + 24 + 26 * Math.max(1, d.next.size());
	int H = 16 + 64 + 12 + nowh + 10 + storh + 10 + nexth + 18;
	BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = img.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	g.setColor(SteelLaf.BODY);
	g.fillRect(0, 0, W, H);
	new SteelLaf.Riveted(0).paintBorder(null, g, 0, 0, W, H);
	int x = 18, w = W - 36, y = 16;
	header(g, d, x, y, w);
	y += 64 + 12;
	now(g, d, x, y, w, nowh);
	y += nowh + 10;
	storage(g, d, x, y, w, storh);
	y += storh + 10;
	next(g, d, x, y, w, nexth);
	g.dispose();
	return(img);
    }

    private static void header(Graphics2D g, Data d, int x, int y, int w) {
	g.setFont(NAME);
	g.setColor(SteelLaf.TEXT);
	g.drawString("MarioClient status", x + 4, y + 30);
	g.setFont(SMALL);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString(new java.text.SimpleDateFormat("EEEE d MMMM, HH:mm").format(new Date()), x + 6, y + 50);
	/* Build, right. */
	g.setFont(MED);
	FontMetrics fm = g.getFontMetrics();
	String b = "Scheduler build " + d.build.split(" ", 2)[0];
	g.setColor(SteelLaf.TEXT);
	g.drawString(b, x + w - fm.stringWidth(b), y + 22);
	g.setFont(SMALL);
	g.setColor(SteelLaf.TEXTDIM);
	String rest = d.build.contains(" ") ? d.build.split(" ", 2)[1] : "";
	rest = CharCard.fit(g, rest, 400);
	g.drawString(rest, x + w - g.getFontMetrics().stringWidth(rest), y + 40);
	if(d.newer != null) {
	    String n = CharCard.fit(g, "Newer build pulled: " + d.newer.split(" ", 2)[0] + "  (!update restarts on it)", 420);
	    g.setColor(new Color(230, 190, 90));
	    g.drawString(n, x + w - g.getFontMetrics().stringWidth(n), y + 57);
	}
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x, y + 64 + 4, x + w, y + 64 + 4);
    }

    private static void dot(Graphics2D g, int x, int y, Color c) {
	g.setColor(SteelLaf.EDGEOUT);
	g.fillOval(x - 1, y - 1, 12, 12);
	g.setColor(c);
	g.fillOval(x, y, 10, 10);
    }

    private static void now(Graphics2D g, Data d, int x, int y, int w, int h) {
	int cy = CharCard.panel(g, "Now", x, y, w, h);
	int ty = cy + 14;
	g.setFont(MED);
	if(d.runs.isEmpty()) {
	    dot(g, x + 14, ty - 10, new Color(120, 120, 120));
	    g.setColor(SteelLaf.TEXT);
	    g.drawString("No scheduled run going on", x + 32, ty);
	    ty += 22;
	} else {
	    for(String[] r : d.runs) {
		dot(g, x + 14, ty - 10, new Color(90, 190, 90));
		g.setFont(MED);
		g.setColor(SteelLaf.TEXT);
		g.drawString(CharCard.fit(g, "Running " + r[0] + "  " + r[1] + "  (" + r[2] + ")", w - 50), x + 32, ty);
		ty += 22;
		if(!r[3].isEmpty()) {
		    g.setFont(SMALL);
		    g.setColor(SteelLaf.TEXTDIM);
		    g.drawString(CharCard.fit(g, "Now: " + r[3], w - 50), x + 32, ty);
		    ty += 22;
		}
	    }
	}
	g.setFont(MED);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString("Games open:", x + 14, ty);
	g.setColor(SteelLaf.TEXT);
	g.drawString(CharCard.fit(g, d.games.isEmpty() ? "none" : String.join(",  ", d.games), w - 130), x + 104, ty);
    }

    static String size(long b) {
	if(b >= (1L << 30))
	    return(String.format("%.1f GB", b / (double)(1L << 30)));
	if(b >= (1L << 20))
	    return(String.format("%.0f MB", b / (double)(1L << 20)));
	return(String.format("%.0f KB", b / 1024.0));
    }

    private static void storage(Graphics2D g, Data d, int x, int y, int w, int h) {
	int cy = CharCard.panel(g, "Storage on this PC", x, y, w, h);
	long total = 0;
	for(Object[] p : d.parts)
	    total += (Long)p[1];
	g.setFont(BIG);
	g.setColor(SteelLaf.TEXT);
	String t = size(total) + " used";
	g.drawString(t, x + 14, cy + 20);
	if(d.free >= 0) {
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXTDIM);
	    String f = size(d.free) + " free on the drive";
	    g.drawString(f, x + w - 14 - g.getFontMetrics().stringWidth(f), cy + 18);
	}
	/* The bar, split by part. */
	int bx = x + 14, by = cy + 30, bw = w - 28, bh = 16;
	g.setColor(SteelLaf.EDGEOUT);
	g.fillRect(bx, by, bw, bh);
	int px = bx + 1;
	for(int i = 0; i < d.parts.size(); i++) {
	    long v = (Long)d.parts.get(i)[1];
	    int pw = (total <= 0) ? 0 : (int)Math.round((bw - 2) * (v / (double)total));
	    if(i == d.parts.size() - 1)
		pw = bx + bw - 1 - px;
	    Color c = PARTCOL[i % PARTCOL.length];
	    g.setPaint(new GradientPaint(px, by, c.brighter(), px, by + bh, c.darker()));
	    g.fillRect(px, by + 1, Math.max(0, pw), bh - 2);
	    px += pw;
	}
	g.setColor(SteelLaf.EDGE);
	g.drawRect(bx, by, bw - 1, bh - 1);
	/* Legend, two per line. */
	g.setFont(SMALL);
	int lx = bx, ly = by + bh + 18, col = 0;
	for(int i = 0; i < d.parts.size(); i++) {
	    Color c = PARTCOL[i % PARTCOL.length];
	    g.setColor(c);
	    g.fillRect(lx, ly - 9, 10, 10);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(d.parts.get(i)[0] + "  " + size((Long)d.parts.get(i)[1]), lx + 16, ly);
	    col++;
	    if(col % 3 == 0) {
		lx = bx;
		ly += 18;
	    } else {
		lx += bw / 3;
	    }
	}
    }

    private static void next(Graphics2D g, Data d, int x, int y, int w, int h) {
	int cy = CharCard.panel(g, "Next scheduled", x, y, w, h);
	int c1 = x + 14, c2 = x + 80, c3 = x + w - 190;
	g.setFont(MED);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString("ID", c1, cy + 12);
	g.drawString("Event", c2, cy + 12);
	g.drawString("Starts", c3, cy + 12);
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x + 10, cy + 18, x + w - 10, cy + 18);
	int ry = cy + 22;
	if(d.next.isEmpty()) {
	    g.setFont(MED);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString("Nothing scheduled", c2, ry + 17);
	    return;
	}
	for(int i = 0; i < d.next.size(); i++) {
	    String[] r = d.next.get(i);
	    if(i % 2 == 0) {
		g.setColor(new Color(255, 255, 255, 10));
		g.fillRect(x + 8, ry, w - 16, 26);
	    }
	    g.setFont(MONO);
	    g.setColor(new Color(150, 190, 235));
	    g.drawString(r[0], c1, ry + 18);
	    g.setFont(MED);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(CharCard.fit(g, r[1], c3 - c2 - 12), c2, ry + 18);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(r[2], c3, ry + 18);
	    ry += 26;
	}
    }

    public static java.nio.file.Path png(Data d) {
	try {
	    java.nio.file.Path f = SchedData.dir().resolve("status.png");
	    javax.imageio.ImageIO.write(draw(d), "png", f.toFile());
	    return(f);
	} catch(Exception e) {
	    return(null);
	}
    }
}
