package haven.sched;

import haven.bot.TileLog;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/* The rolls and growth reports, from the quality tile records (TileLog). */
public class TileReports {
    private static final Font MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    private static final Font TINY = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
    /* Tiles from a hive or mound bed that count as in its reach, for the growth notes. */
    static final int HIVETILES = 14, MOUNDTILES = 20;

    static boolean wanted(String crop, String what) {
	if((what == null) || what.trim().isEmpty() || what.trim().equalsIgnoreCase("all"))
	    return(true);
	for(String w : what.split(",")) {
	    if(!w.trim().isEmpty() && crop.toLowerCase().contains(w.trim().toLowerCase()))
		return(true);
	}
	return(false);
    }

    /* Interval minutes as written in a record, -1 for a run started by hand. */
    static int interval(TileLog.Rec r) {
	try {
	    return(Integer.parseInt(r.get("interval").trim()));
	} catch(NumberFormatException e) {
	    return(-1);
	}
    }

    static String intervalname(int min) {
	if(min < 0)
	    return("by hand");
	if(min % 60 == 0)
	    return("every " + (min / 60) + " h");
	return("every " + min + " min");
    }

    static String pct(int a, int n) {return((n == 0) ? "-" : (Math.round(100.0 * a / n) + "%"));}

    /* Rolls */

    /* Per crop, per interval: {tiles, higher, lower, same}. */
    static Map<String, TreeMap<Integer, int[]>> rolldata(Predicate<String> crops, long from, long to) {
	Map<String, TreeMap<Integer, int[]>> by = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	for(TileLog.Rec r : TileLog.read()) {
	    String res = r.get("result");
	    if(!res.equals("higher") && !res.equals("lower") && !res.equals("same"))
		continue;
	    long t = r.time("harvested");
	    if((t < from) || (t > to) || !crops.test(r.get("crop")))
		continue;
	    /* By hand sorts last. */
	    int iv = interval(r);
	    int[] c = by.computeIfAbsent(r.get("crop"), k -> new TreeMap<>()).computeIfAbsent((iv < 0) ? Integer.MAX_VALUE : iv, k -> new int[4]);
	    c[0]++;
	    if(res.equals("higher")) c[1]++;
	    if(res.equals("lower")) c[2]++;
	    if(res.equals("same")) c[3]++;
	}
	return(by);
    }

    static BufferedImage rolls(String what, long from, long to, String span) {
	return(rolls(c -> wanted(c, what), from, to, span, "Quality rolls", null));
    }

    /* sub: shown before the span under the title (the field after a harvest). */
    static BufferedImage rolls(Predicate<String> pick, long from, long to, String span, String title, String sub) {
	Map<String, TreeMap<Integer, int[]>> by = rolldata(pick, from, to);
	if(by.isEmpty())
	    throw(new IllegalArgumentException("Quality rolls: no recorded tile was harvested in the " + span
					       + "; records start when the quality farm bot plants a tile"));
	/* Every crop, however many: a cap here silently left crops off the end of the list. */
	List<String> crops = new ArrayList<>(by.keySet());
	int ph = 250, gap = 10;
	int H = 16 + 80 + 30 + crops.size() * (ph + gap) + 8;
	BufferedImage img = new BufferedImage(Reports.W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = Reports.start(img);
	int x = 18, w = Reports.W - 36, y = 16;
	int all = 0;
	for(String c : crops)
	    for(int[] v : by.get(c).values()) all += v[0];
	Reports.header(g, title, ((sub == null) ? "" : (sub + "  ·  ")) + span + "  ·  " + all + " harvested tile(s) against the seed that planted them", null, null, x, y, w);
	y += 80;
	Color[] cols = {Reports.BLUE, Reports.GOOD, Reports.BAD, Reports.AMBER};
	Reports.legend(g, Arrays.asList(new Reports.Key(Reports.BAR, cols[0], "Different"), new Reports.Key(Reports.BAR, cols[1], "Higher"),
					new Reports.Key(Reports.BAR, cols[2], "Lower"), new Reports.Key(Reports.BAR, cols[3], "Same")), x + 6, y + 14);
	y += 30;
	for(String crop : crops) {
	    TreeMap<Integer, int[]> ivs = by.get(crop);
	    int cy = CharCard.panel(g, crop, x, y, w, ph);
	    /* Plot area: 0-100% up the side, a group of four bars per interval. */
	    int px = x + 50, pw = w - 70, top = cy + 22, bot = y + ph - 44;
	    g.setFont(TINY);
	    for(int p = 0; p <= 100; p += 25) {
		int ly = bot - (bot - top) * p / 100;
		g.setColor(SteelLaf.GRID);
		g.drawLine(px, ly, px + pw, ly);
		g.setColor(SteelLaf.TEXTDIM);
		String l = p + "%";
		g.drawString(l, px - 8 - g.getFontMetrics().stringWidth(l), ly + 4);
	    }
	    int gw = pw / Math.max(ivs.size(), 1), bw = Math.min(34, (gw - 30) / 4);
	    int i = 0;
	    for(Map.Entry<Integer, int[]> e : ivs.entrySet()) {
		int[] v = e.getValue();
		int[] num = {v[1] + v[2], v[1], v[2], v[3]};
		int gx = px + i * gw + (gw - 4 * bw - 12) / 2;
		for(int b = 0; b < 4; b++) {
		    int bh = (v[0] == 0) ? 0 : (int)Math.round((bot - top) * (double)num[b] / v[0]);
		    int bx = gx + b * (bw + 4);
		    g.setColor(cols[b]);
		    g.fillRoundRect(bx, bot - bh, bw, Math.max(bh, 1), 3, 3);
		    g.setFont(MED);
		    g.setColor(SteelLaf.TEXT);
		    String l = pct(num[b], v[0]);
		    g.drawString(l, bx + (bw - g.getFontMetrics().stringWidth(l)) / 2, bot - bh - 5);
		}
		int key = e.getKey();
		String name = intervalname((key == Integer.MAX_VALUE) ? -1 : key);
		String n = v[0] + " tile" + ((v[0] == 1) ? "" : "s") + ", " + v[1] + " up, " + v[2] + " down, " + v[3] + " same";
		int cx = px + i * gw + gw / 2;
		g.setFont(MED);
		g.setColor(SteelLaf.TEXT);
		g.drawString(name, cx - g.getFontMetrics().stringWidth(name) / 2, bot + 18);
		g.setFont(TINY);
		g.setColor(SteelLaf.TEXTDIM);
		n = CharCard.fit(g, n, gw - 6);
		g.drawString(n, cx - g.getFontMetrics().stringWidth(n) / 2, bot + 34);
		i++;
	    }
	    y += ph + gap;
	}
	g.dispose();
	return(img);
    }

    /* Growth */

    static class Grow {
	String crop, field;
	/* Stage -> hours from planting to first seen. */
	final TreeMap<Integer, List<Double>> st = new TreeMap<>();
	final Set<String> seasons = new TreeSet<>();
	int tiles, hive, mound;
    }

    static int tiles(String s) {
	try {
	    return(Integer.parseInt(s.trim()));
	} catch(NumberFormatException e) {
	    return(Integer.MAX_VALUE);
	}
    }

    static List<Grow> growdata(String what, long from, long to) {
	Map<String, Grow> by = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	for(TileLog.Rec r : TileLog.read()) {
	    long pl = r.time("planted");
	    LinkedHashMap<Integer, Long> ss = r.stages();
	    if((pl <= 0) || ss.isEmpty() || (pl < from) || (pl > to) || !wanted(r.get("crop"), what))
		continue;
	    Grow gr = by.computeIfAbsent(r.get("crop") + "\t" + r.get("field"), k -> new Grow());
	    gr.crop = r.get("crop");
	    gr.field = r.get("field");
	    gr.tiles++;
	    if(!r.get("season").isEmpty())
		gr.seasons.add(r.get("season"));
	    if(tiles(r.get("hive")) <= HIVETILES) gr.hive++;
	    if(tiles(r.get("mound")) <= MOUNDTILES) gr.mound++;
	    for(Map.Entry<Integer, Long> e : ss.entrySet()) {
		if(e.getValue() > pl)
		    gr.st.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add((e.getValue() - pl) / 3600000.0);
	    }
	}
	return(new ArrayList<>(by.values()));
    }

    static double median(List<Double> l) {
	List<Double> s = new ArrayList<>(l);
	Collections.sort(s);
	int n = s.size();
	return((n % 2 == 1) ? s.get(n / 2) : ((s.get(n / 2 - 1) + s.get(n / 2)) / 2));
    }

    static String hours(double h) {return(String.format(Locale.ROOT, "%.1f h", h));}

    static BufferedImage growth(String what, long from, long to, String span) {
	List<Grow> gs = growdata(what, from, to);
	if(gs.isEmpty())
	    throw(new IllegalArgumentException("Growth: no recorded tile planted in the " + span
					       + " has a stage seen yet; records start when the quality farm bot plants a tile"));
	/* Every crop and field, however many (it used to stop at 12, dropping the rest without a word). */
	int rh = 24, gap = 10;
	int H = 16 + 80 + 30 + 8;
	for(Grow gr : gs)
	    H += 30 + gr.st.size() * rh + 44 + gap;
	BufferedImage img = new BufferedImage(Reports.W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = Reports.start(img);
	int x = 18, w = Reports.W - 36, y = 16;
	Reports.header(g, "Growth", span + "  ·  hours from planting until each stage was first seen on a run", null, null, x, y, w);
	y += 80;
	Reports.legend(g, Arrays.asList(new Reports.Key(Reports.BAR, Reports.BLUE, "Median"), new Reports.Key(Reports.LINE, Reports.AMBER, "Fastest to slowest")),
		       x + 6, y + 14);
	y += 30;
	for(Grow gr : gs) {
	    int ph = 30 + gr.st.size() * rh + 44;
	    int cy = CharCard.panel(g, gr.crop + "  ·  " + gr.field, x, y, w, ph);
	    double max = 1;
	    for(List<Double> l : gr.st.values())
		for(double h : l) max = Math.max(max, h);
	    int lx = x + 14, bx = x + 90, bw = w - 330, tx = bx + bw + 16;
	    int ry = cy + 18;
	    for(Map.Entry<Integer, List<Double>> e : gr.st.entrySet()) {
		List<Double> l = e.getValue();
		double md = median(l), lo = Collections.min(l), hi = Collections.max(l);
		g.setFont(MED);
		g.setColor(SteelLaf.TEXT);
		g.drawString("Stage " + e.getKey(), lx, ry);
		g.setColor(SteelLaf.GRID);
		g.fillRect(bx, ry - 11, bw, 12);
		g.setColor(Reports.BLUE);
		g.fillRect(bx, ry - 11, (int)Math.round(bw * md / max), 12);
		g.setColor(Reports.AMBER);
		int x0 = bx + (int)Math.round(bw * lo / max), x1 = bx + (int)Math.round(bw * hi / max);
		g.fillRect(x0, ry - 6, Math.max(x1 - x0, 2), 2);
		g.setFont(SMALL);
		g.setColor(SteelLaf.TEXT);
		g.drawString(hours(md) + "  (" + hours(lo) + " - " + hours(hi) + ")  " + l.size() + " tile" + ((l.size() == 1) ? "" : "s"), tx, ry);
		ry += rh;
	    }
	    g.setFont(TINY);
	    g.setColor(SteelLaf.TEXTDIM);
	    String note = gr.tiles + " tile(s)"
		+ (gr.seasons.isEmpty() ? "" : ("  ·  season " + String.join(", ", gr.seasons)))
		+ "  ·  bee hive within " + HIVETILES + " tiles: " + gr.hive + "  ·  mound bed within " + MOUNDTILES + " tiles: " + gr.mound;
	    g.drawString(CharCard.fit(g, note, w - 28), lx, ry + 4);
	    g.drawString("A stage is seen on a run, so it was reached up to one run interval earlier.", lx, ry + 20);
	    y += ph + gap;
	}
	g.dispose();
	return(img);
    }
}
