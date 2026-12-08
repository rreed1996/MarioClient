package haven.sched;

import haven.bot.TreeLog;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/* The tree growth report, from the tree records (TreeLog): days from planting until first seen fully grown. */
public class TreeReports {
    private static final Font MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    private static final Font TINY = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
    static final double DAY = 86400000.0;

    static class Kind {
	final String kind;
	final List<Double> days = new ArrayList<>();
	final List<Double> growing = new ArrayList<>();
	final Set<String> seasons = new TreeSet<>();
	Kind(String kind) {this.kind = kind;}
    }

    static String days(double d) {return(String.format(Locale.ROOT, "%.1f d", d));}

    static List<Kind> data(String what, long from, long to) {
	Map<String, Kind> by = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	long now = System.currentTimeMillis();
	Set<String> current = new HashSet<>();
	for(TreeLog.Rec r : TreeLog.read())
	    current.add(r.grid + "/" + r.tile + "/" + r.planted);
	for(TreeLog.Rec r : TreeLog.all()) {
	    if((r.planted <= 0) || (r.planted < from) || (r.planted > to) || !TileReports.wanted(r.kind, what))
		continue;
	    Kind k = by.computeIfAbsent(r.kind, Kind::new);
	    if(!r.season.isEmpty())
		k.seasons.add(r.season);
	    if(r.grown > r.planted)
		k.days.add((r.grown - r.planted) / DAY);
	    else if((r.grown == 0) && current.contains(r.grid + "/" + r.tile + "/" + r.planted))
		k.growing.add((now - r.planted) / DAY);
	}
	return(new ArrayList<>(by.values()));
    }

    static BufferedImage growth(String what, long from, long to, String span) {
	List<Kind> ks = data(what, from, to);
	if(ks.isEmpty())
	    throw(new IllegalArgumentException("Trees: no tree planted by the tree farm bot in the " + span
					       + "; records start when it plants a sapling"));
	if(ks.size() > 12)
	    ks = ks.subList(0, 12);
	int ph = 30 + 24 + 44, gap = 10;
	int H = 16 + 80 + 30 + 8 + ks.size() * (ph + gap);
	BufferedImage img = new BufferedImage(Reports.W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = Reports.start(img);
	int x = 18, w = Reports.W - 36, y = 16;
	Reports.header(g, "Tree growth", span + "  ·  days from planting until a tree was first seen fully grown on a run", null, null, x, y, w);
	y += 80;
	Reports.legend(g, Arrays.asList(new Reports.Key(Reports.BAR, Reports.BLUE, "Median"), new Reports.Key(Reports.LINE, Reports.AMBER, "Fastest to slowest")),
		       x + 6, y + 14);
	y += 30;
	double max = 1;
	for(Kind k : ks) {
	    for(double d : k.days) max = Math.max(max, d);
	    for(double d : k.growing) max = Math.max(max, d);
	}
	for(Kind k : ks) {
	    int cy = CharCard.panel(g, k.kind, x, y, w, ph);
	    int lx = x + 14, bx = x + 90, bw = w - 330, tx = bx + bw + 16;
	    int ry = cy + 18;
	    g.setFont(MED);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString("Grown", lx, ry);
	    g.setColor(SteelLaf.GRID);
	    g.fillRect(bx, ry - 11, bw, 12);
	    g.setFont(SMALL);
	    if(k.days.isEmpty()) {
		g.setColor(SteelLaf.TEXTDIM);
		g.drawString("none seen grown yet", tx, ry);
	    } else {
		double md = TileReports.median(k.days), lo = Collections.min(k.days), hi = Collections.max(k.days);
		g.setColor(Reports.BLUE);
		g.fillRect(bx, ry - 11, (int)Math.round(bw * md / max), 12);
		g.setColor(Reports.AMBER);
		int x0 = bx + (int)Math.round(bw * lo / max), x1 = bx + (int)Math.round(bw * hi / max);
		g.fillRect(x0, ry - 6, Math.max(x1 - x0, 2), 2);
		g.setColor(SteelLaf.TEXT);
		g.drawString(days(md) + "  (" + days(lo) + " - " + days(hi) + ")  " + k.days.size() + " tree" + ((k.days.size() == 1) ? "" : "s"), tx, ry);
	    }
	    ry += 24;
	    g.setFont(TINY);
	    g.setColor(SteelLaf.TEXTDIM);
	    String note = (k.growing.isEmpty() ? "none growing now" : (k.growing.size() + " growing now, the oldest planted " + days(Collections.max(k.growing)) + " ago"))
		+ (k.seasons.isEmpty() ? "" : ("  ·  planted in " + String.join(", ", k.seasons)));
	    g.drawString(CharCard.fit(g, note, w - 28), lx, ry + 4);
	    g.drawString("A tree is seen grown on a run, so it was grown up to one run interval earlier.", lx, ry + 20);
	    y += ph + gap;
	}
	g.dispose();
	return(img);
    }
}
