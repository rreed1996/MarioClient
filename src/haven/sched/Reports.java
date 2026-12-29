package haven.sched;

import haven.bot.History;
import haven.bot.Ledger;
import haven.bot.Store;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.regex.*;
import javax.imageio.ImageIO;

/* Chart images from haven.bot.History, the Ledger and the run history. */
public class Reports {
    /* kind, title, what it shows. */
    public static final String[][] KINDS = {
	{"quality", "Quality farming", "Per crop: the best quality left in the quality seed storage after each quality farm run, each harvest's low to high, and the quality planted."},
	{"bulk", "Bulk farming", "Per crop: each bulk farm run's average harvest quality with its low to high, and the average quality replanted."},
	{"swill", "Swill", "The swill in all the cisterns after each feed or swill run, and the swill each feeding used."},
	{"milk", "Milk", "The milk in the Drinking hub areas (barrels and cisterns) at each reading: every order run starts with one, and every refill makes one; the line across is what orders need."},
	{"items", "Items owned", "How many of each item you own, day by day (what containers held when last opened, plus what characters carry). `all`: the 12 you have most of."},
	{"runs", "Scheduled runs", "Runs per day, OK and failed, and per schedule how many ran, failed and how long they took."},
	{"rolls", "Quality rolls", "Per crop: of the tiles the quality farm bot planted and later harvested, the share whose harvest differed from the seed that planted them, came out higher, or lower (0.1 or more apart), grouped by the schedule interval of the run that planted them."},
	{"growth", "Growth", "Per crop and field: hours from planting until each stage was first seen on a quality farm run, the median with the fastest and slowest tile, and the seasons and nearby bee hives and mound beds."},
	{"trees", "Tree growth", "Per tree kind: days from planting until each tree the tree farm bot planted was first seen fully grown, the median with the fastest and slowest tree, how many are growing now, and the seasons they were planted in."},
	{"compare", "Bulk vs quality", "Per crop with both a bulk and a quality field: each run's average harvest quality on each, as its change since that field's first run in the span (both start at 0), and how much each rose, in all and per day."},
	{"exp", "Experience", "Experience points and learning points the characters gained per day (every change of the totals is recorded), per character with the hours logged in and both per hour, and the encounters seen (the Lore list: a clay pit and the like). WHAT: a character, several with commas, or all."},
	{"herd", "Herds", "Per kind of animal: the average herd score (the KEEP / CULL number) of the living animals after each herd run, for the whole herd, adults, males and females (young in both), and how each stat changed over the span. `all`: every kind. A stat after the kind charts that stat for the same four groups: `sheep quality`, `all milk#` (quality, breeding, meatq, meat#, milkq, milk#, woolq, wool#, hide, truffle, endurance, stamina, metabolism)."},
    };

    /* The kind meant by a word, or null. */
    public static String kind(String s) {
	s = s.trim().toLowerCase();
	switch(s) {
	case "quality": case "farmq": case "trellisq": case "qualityfarm": return("quality");
	case "bulk": case "farm": case "bulkfarm": return("bulk");
	case "swill": case "cistern": case "cisterns": case "feed": return("swill");
	case "milk": return("milk");
	case "exp": case "xp": case "experience": case "lore": case "encounters": return("exp");
	case "items": case "item": case "owned": return("items");
	case "runs": case "run": case "schedules": return("runs");
	case "herd": case "herds": case "animals": case "animal": return("herd");
	case "rolls": case "roll": case "rerolls": case "reroll": return("rolls");
	case "growth": case "grow": case "growing": return("growth");
	case "trees": case "tree": case "treegrowth": return("trees");
	case "compare": case "vs": case "versus": case "rise": return("compare");
	}
	return(null);
    }

    public static String title(String kind) {
	for(String[] k : KINDS)
	    if(k[0].equals(kind)) return(k[1]);
	return(kind);
    }

    /* A made report: the picture and a line to post with it. */
    public static class Made {
	public final Path png;
	public final String caption;
	Made(Path png, String caption) {this.png = png; this.caption = caption;}
    }

    /* Data */

    static class Pt {
	long t;
	double v = Double.NaN, lo = Double.NaN, hi = Double.NaN, dot = Double.NaN, v2 = Double.NaN;
	/* More lines (Series.excol), and stats by name for their change over the span. */
	double[] ex = null;
	Map<String, Double> st = null;
	/* Herds: each stat for all, adults, males, females. */
	Map<String, double[]> sg = null;
	Pt(long t) {this.t = t;}
    }

    static final int LINE = 0, RANGE = 1, DOT = 2, BAR = 3, BAR2 = 4, REF = 5;

    static class Key {
	final int type;
	final Color c;
	final String label;
	Key(int type, Color c, String label) {this.type = type; this.c = c; this.label = label;}
    }

    static class Series {
	String name, ptitle, sub = "";
	final List<Pt> pts = new ArrayList<>();
	String pre = "q", suf = "";
	int dec = 1;
	boolean bars = false;
	double ref = Double.NaN;
	String reflabel = "";
	String foot = null;
	String per = "since last run";
	List<Key> keys = new ArrayList<>();
	Color[] excol = new Color[0];
	List<String> stnames = new ArrayList<>();
	/* The stat this chart shows, marked in the stat changes. */
	String hl = null;
	/* Text for a small chart's title plate in place of the latest value and change (compare). */
	String plate = null;

	String fmt(double v) {return(pre + String.format(Locale.ROOT, "%." + dec + "f", v) + suf);}

	List<Pt> in(long from, long to) {
	    List<Pt> r = new ArrayList<>();
	    for(Pt p : pts)
		if((p.t >= from) && (p.t <= to)) r.add(p);
	    return(r);
	}
    }

    static final Color BLUE = new Color(0x6a, 0xa7, 0xe8), BAND = new Color(0x6a, 0xa7, 0xe8, 95), AMBER = new Color(0xe0, 0xa0, 0x40);
    static final Color GOOD = new Color(110, 180, 110), BAD = new Color(220, 100, 90);
    static final Color UP = new Color(130, 200, 130), DOWN = new Color(230, 120, 110);

    private static final Pattern QLINE = Pattern.compile("^Quality farm (.+?) \\((.+?)\\): harvested (\\d+) tile\\(s\\)(?: \\(q([\\d.]+)-q([\\d.]+)\\))?; (?:planted 1 tile with (.+?) q([\\d.]+)|[^;]*)(?:; best left in storage q([\\d.]+))?");
    private static final Pattern QOLD = Pattern.compile("^Quality farm (.+?): planting from \\[.*?\\]; best (.+?) in storage q([\\d.]+)");
    private static final Pattern BLINE = Pattern.compile("^Bulk farming completed for (.+?)\\. Quality of harvest was (?:([\\d.]+) \\(([\\d.]+) / ([\\d.]+)\\)|- \\(.*?\\))\\. Total tiles harvested was (\\d+)\\. Quality of replanted field was (?:([\\d.]+) \\(([\\d.]+) / ([\\d.]+)\\)|- \\(.*?\\))\\. Total tiles replanted was (\\d+)\\.");
    private static final Pattern FLINE = Pattern.compile("^Feed: (?:([\\d.]+) l of swill used|no swill needed).*?; cisterns now ([\\d.]+) l \\((.*)\\)$");
    private static final Pattern SLINE = Pattern.compile("; cisterns ([\\d.]+) l in (\\d+) \\(");

    static double num(String s) {
	if((s == null) || s.isEmpty())
	    return(Double.NaN);
	try {
	    return(Double.parseDouble(s));
	} catch(NumberFormatException e) {
	    return(Double.NaN);
	}
    }

    /* info.txt lines (time, text) from before the bots recorded History, for the first charts. */
    static List<Object[]> legacy(long before) {
	List<Object[]> r = new ArrayList<>();
	try {
	    Path f = Store.dir().resolve("info.txt");
	    if(!Files.exists(f))
		return(r);
	    for(String ln : Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8)) {
		int tab = ln.indexOf('\t');
		if(tab < 0)
		    continue;
		long t;
		try {
		    t = Long.parseLong(ln.substring(0, tab));
		} catch(NumberFormatException e) {
		    continue;
		}
		if(t < before)
		    r.add(new Object[] {t, ln.substring(tab + 1)});
	    }
	} catch(Exception e) {
	}
	return(r);
    }

    static long first(List<String[]> recs) {
	return(recs.isEmpty() ? Long.MAX_VALUE : Long.parseLong(recs.get(0)[0]));
    }

    /* Quality farming, per crop. */
    static Map<String, Series> quality() {
	Map<String, Series> by = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	List<String[]> recs = History.read(History.QUALITY);
	for(Object[] l : legacy(first(recs))) {
	    String txt = (String)l[1];
	    Matcher m = QLINE.matcher(txt);
	    if(m.find()) {
		Pt p = new Pt((Long)l[0]);
		p.lo = num(m.group(4)); p.hi = num(m.group(5)); p.dot = num(m.group(7)); p.v = num(m.group(8));
		qadd(by, m.group(1), m.group(2), p, txt.substring("Quality farm ".length()));
		continue;
	    }
	    m = QOLD.matcher(txt);
	    if(m.find()) {
		Pt p = new Pt((Long)l[0]);
		p.v = num(m.group(3));
		qadd(by, m.group(2), m.group(1), p, null);
	    }
	}
	for(String[] r : recs) {
	    /* time, crop, field, best, lo, hi, harvested, planted q, planted with */
	    Pt p = new Pt(Long.parseLong(r[0]));
	    p.v = History.d(r, 3); p.lo = History.d(r, 4); p.hi = History.d(r, 5); p.dot = History.d(r, 7);
	    String harv = (r.length > 6) ? r[6] : "0";
	    StringBuilder f = new StringBuilder("Harvested " + harv + " tile(s)");
	    if(!Double.isNaN(p.lo))
		f.append(String.format(Locale.ROOT, " (q%.1f-q%.1f)", p.lo, p.hi));
	    if(!Double.isNaN(p.dot))
		f.append(String.format(Locale.ROOT, "; planted 1 tile with %s q%.1f", (r.length > 8) ? r[8] : "", p.dot));
	    else
		f.append("; nothing planted");
	    if(!Double.isNaN(p.v))
		f.append(String.format(Locale.ROOT, "; best left in storage q%.1f", p.v));
	    qadd(by, r[1], r[2], p, f.toString());
	}
	for(Series s : by.values()) {
	    s.ptitle = "Best quality in storage, with each harvest's range";
	    s.keys.add(new Key(LINE, BLUE, "Best in storage"));
	    s.keys.add(new Key(RANGE, BAND, "Harvest low to high"));
	    s.keys.add(new Key(DOT, AMBER, "Quality planted"));
	}
	return(by);
    }

    private static void qadd(Map<String, Series> by, String crop, String field, Pt p, String foot) {
	Series s = by.computeIfAbsent(crop.trim(), k -> {Series n = new Series(); n.name = k; return(n);});
	s.pts.add(p);
	if(foot != null)
	    s.foot = foot;
	if(field != null)
	    s.sub = field.trim();
    }

    /* Bulk farming, per crop. */
    static Map<String, Series> bulk() {
	Map<String, Series> by = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	List<String[]> recs = History.read(History.BULK);
	for(Object[] l : legacy(first(recs))) {
	    Matcher m = BLINE.matcher((String)l[1]);
	    if(!m.find())
		continue;
	    Pt p = new Pt((Long)l[0]);
	    p.v = num(m.group(2)); p.lo = num(m.group(3)); p.hi = num(m.group(4)); p.dot = num(m.group(6));
	    badd(by, m.group(1), p, m.group(5), m.group(9));
	}
	for(String[] r : recs) {
	    /* time, crop, field, havg, hlo, hhi, htiles, pavg, plo, phi, ptiles */
	    Pt p = new Pt(Long.parseLong(r[0]));
	    p.v = History.d(r, 3); p.lo = History.d(r, 4); p.hi = History.d(r, 5); p.dot = History.d(r, 7);
	    badd(by, r[1], p, (r.length > 6) ? r[6] : "0", (r.length > 10) ? r[10] : "0");
	}
	for(Series s : by.values()) {
	    s.ptitle = "Average harvest quality per run, with its range";
	    s.keys.add(new Key(LINE, BLUE, "Harvest average"));
	    s.keys.add(new Key(RANGE, BAND, "Harvest low to high"));
	    s.keys.add(new Key(DOT, AMBER, "Replanted average"));
	}
	return(by);
    }

    private static void badd(Map<String, Series> by, String crop, Pt p, String ht, String pt) {
	Series s = by.computeIfAbsent(crop.trim(), k -> {Series n = new Series(); n.name = k; return(n);});
	s.pts.add(p);
	StringBuilder f = new StringBuilder("Harvested " + ht + " tile(s)");
	if(!Double.isNaN(p.v))
	    f.append(String.format(Locale.ROOT, " at q%.1f (q%.1f-q%.1f)", p.v, p.lo, p.hi));
	f.append("; replanted " + pt + " tile(s)");
	if(!Double.isNaN(p.dot))
	    f.append(String.format(Locale.ROOT, " at q%.1f", p.dot));
	s.foot = f.toString();
    }

    static final Color TEAL = new Color(110, 200, 210), PINK = new Color(225, 140, 185);
    static final String[] KINDNAMES = {"sheep", "Sheep", "goat", "Goats", "cattle", "Cattle", "pig", "Pigs", "horse", "Horses"};

    /* Herds, per kind: the average score of the living animals after each run, four lines, and the stats. */
    static Map<String, Series> herds() {
	Map<String, Series> by = new LinkedHashMap<>();
	for(String[] r : History.read(History.HERD)) {
	    /* time, kind, pen, living, all, adults, males, females, stats (name=value;...) */
	    if(r.length < 8)
		continue;
	    String name = r[1];
	    for(int i = 0; i < KINDNAMES.length; i += 2)
		if(KINDNAMES[i].equals(r[1])) name = KINDNAMES[i + 1];
	    Series s = by.computeIfAbsent(name, k -> {Series n = new Series(); n.name = k; return(n);});
	    Pt p = new Pt(Long.parseLong(r[0]));
	    p.v = History.d(r, 4);
	    p.ex = new double[] {History.d(r, 5), History.d(r, 6), History.d(r, 7)};
	    p.st = new LinkedHashMap<>();
	    if(r.length > 8) {
		for(String kv : r[8].split(";")) {
		    int e = kv.indexOf('=');
		    if(e <= 0)
			continue;
		    String sn = kv.substring(0, e);
		    /* One value (whole herd), or all,adults,males,females. */
		    String[] vs = kv.substring(e + 1).split(",", -1);
		    double[] g4 = new double[4];
		    for(int i = 0; i < 4; i++)
			g4[i] = (i < vs.length) ? History.d(vs, i) : Double.NaN;
		    p.st.put(sn, g4[0]);
		    if(vs.length >= 4) {
			if(p.sg == null)
			    p.sg = new LinkedHashMap<>();
			p.sg.put(sn, g4);
		    }
		    if(!s.stnames.contains(sn))
			s.stnames.add(sn);
		}
	    }
	    s.pts.add(p);
	    s.sub = r[2];
	    s.foot = String.format(Locale.ROOT, "%s living; average score %s (adults %s, males %s, females %s)", r[3],
				   fmt1(p.v), fmt1(p.ex[0]), fmt1(p.ex[1]), fmt1(p.ex[2]));
	}
	for(Series s : by.values()) {
	    s.pre = ""; s.dec = 1; s.per = "since last run";
	    s.ptitle = "Average herd score of the living animals";
	    s.excol = new Color[] {AMBER, TEAL, PINK};
	    s.keys.add(new Key(LINE, BLUE, "Whole herd"));
	    s.keys.add(new Key(LINE, AMBER, "Adults"));
	    s.keys.add(new Key(LINE, TEAL, "Males"));
	    s.keys.add(new Key(LINE, PINK, "Females"));
	}
	return(by);
    }

    private static String fmt1(double v) {
	return(Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.1f", v));
    }

    /* Each stat's change over the span, last reading minus first: {"Quality: +5", positive}. */
    static List<Object[]> statchanges(Series s, List<Pt> in) {
	List<Object[]> ret = new ArrayList<>();
	for(String sn : s.stnames) {
	    double first = Double.NaN, last = Double.NaN;
	    for(Pt p : in) {
		Double v = (p.st == null) ? null : p.st.get(sn);
		if((v == null) || v.isNaN())
		    continue;
		if(Double.isNaN(first))
		    first = v;
		last = v;
	    }
	    if(Double.isNaN(first))
		continue;
	    double d = last - first;
	    String t = String.format(Locale.ROOT, "%+.1f", d);
	    if(t.endsWith(".0"))
		t = t.substring(0, t.length() - 2);
	    ret.add(new Object[] {sn + ": " + t, d > 0, sn});
	}
	return(ret);
    }

    /* The stat changes in rows of cols, from (x, y); the stat named hl gets a box. Returns the height used. */
    static int statblock(Graphics2D g, List<Object[]> ch, int x, int y, int w, int cols, String hl) {
	g.setFont(MED);
	int cw = w / cols, rows = (ch.size() + cols - 1) / cols;
	for(int i = 0; i < ch.size(); i++) {
	    Color c = ((Boolean)ch.get(i)[1]) ? UP : DOWN;
	    String t = CharCard.fit(g, (String)ch.get(i)[0], cw - 8);
	    int tx = x + (i % cols) * cw, ty = y + 12 + (i / cols) * 16;
	    if(ch.get(i)[2].equals(hl)) {
		int tw = g.getFontMetrics().stringWidth(t);
		g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 45));
		g.fillRect(tx - 4, ty - 12, tw + 8, 16);
		g.setColor(c);
		g.drawRect(tx - 4, ty - 12, tw + 8, 16);
	    }
	    g.setColor(c);
	    g.drawString(t, tx, ty);
	}
	return(rows * 16);
    }

    /* Stat names for herd reports: short name, then the roster name. */
    public static final String[][] HERDSTATS = {
	{"quality", "Quality"}, {"breeding", "Breeding quality"},
	{"meatq", "Meat quality"}, {"meat#", "Meat quantity"},
	{"milkq", "Milk quality"}, {"milk#", "Milk quantity"},
	{"woolq", "Wool quality"}, {"wool#", "Wool quantity"},
	{"hide", "Hide quality"}, {"truffle", "Truffle snout"},
	{"endurance", "Endurance"}, {"stamina", "Stamina"}, {"metabolism", "Metabolism"}};

    /* Splits a herd report's what into {kinds, stat's roster name or null}; the stat comes last. */
    public static String[] herdsplit(String what) {
	String w = (what == null) ? "" : what.trim();
	String lw = w.toLowerCase();
	String best = null;
	int cut = -1;
	for(String[] s : HERDSTATS) {
	    for(String n : s) {
		String ln = n.toLowerCase();
		if((lw.equals(ln) || lw.endsWith(" " + ln)) && ((cut < 0) || (lw.length() - ln.length() < cut))) {
		    best = s[1];
		    cut = lw.length() - ln.length();
		}
	    }
	}
	if(best == null)
	    return(new String[] {w.isEmpty() ? "all" : w, null});
	String k = w.substring(0, cut).trim();
	return(new String[] {k.isEmpty() ? "all" : k, best});
    }

    /* A herd series charting one stat for the four groups instead of the score. */
    static Series herdstat(Series s, String stat) {
	Series r = new Series();
	r.name = s.name; r.sub = s.sub; r.pre = ""; r.dec = 1; r.per = s.per;
	r.ptitle = "Average " + stat.toLowerCase() + " of the living animals";
	r.excol = s.excol; r.keys = s.keys; r.stnames = s.stnames; r.hl = stat;
	for(Pt p : s.pts) {
	    Pt n = new Pt(p.t);
	    n.st = p.st;
	    double[] g4 = (p.sg == null) ? null : p.sg.get(stat);
	    if(g4 != null) {
		n.v = g4[0];
		n.ex = new double[] {g4[1], g4[2], g4[3]};
	    } else {
		/* Runs that kept only the whole herd's value. */
		Double v = (p.st == null) ? null : p.st.get(stat);
		n.v = (v == null) ? Double.NaN : v;
	    }
	    r.pts.add(n);
	}
	List<Pt> k = known(r.pts);
	if(!k.isEmpty()) {
	    Pt l = k.get(k.size() - 1);
	    r.foot = (l.ex == null) ? String.format(Locale.ROOT, "Average %s %s", stat.toLowerCase(), fmt1(l.v)) :
		String.format(Locale.ROOT, "Average %s %s (adults %s, males %s, females %s)", stat.toLowerCase(),
			      fmt1(l.v), fmt1(l.ex[0]), fmt1(l.ex[1]), fmt1(l.ex[2]));
	}
	return(r);
    }

    /* Milk: litres in the Drinking hubs at each reading; the line is the orders' setpoint. */
    static Series milk(SchedData data) {
	Series s = new Series();
	s.name = "Milk"; s.pre = ""; s.suf = " l"; s.dec = 0; s.per = "since the last reading";
	s.ptitle = "Milk in the Drinking hubs";
	s.keys.add(new Key(LINE, BLUE, "Litres in its barrels and cisterns"));
	double min = num(data.settings.getProperty("milkmin", "0"));
	if(!Double.isNaN(min) && (min > 0)) {
	    s.ref = min;
	    s.keys.add(new Key(REF, SteelLaf.TEXTDIM, "What orders need"));
	}
	for(String[] r : History.read(haven.bot.Milk.HIST)) {
	    /* time, litres, containers, area, details */
	    Pt p = new Pt(Long.parseLong(r[0]));
	    p.v = History.d(r, 1);
	    if(!Double.isNaN(p.v))
		s.pts.add(p);
	}
	return(s);
    }

    /* Swill: the cisterns' litres after each reading, and what each feeding used. */
    static Series[] swill() {
	Series held = new Series(), used = new Series();
	held.name = "Swill"; held.pre = ""; held.suf = " l"; held.dec = 0; held.per = "since the last reading";
	held.ptitle = "Swill in all the cisterns";
	held.keys.add(new Key(LINE, BLUE, "Litres in the cisterns"));
	held.keys.add(new Key(REF, SteelLaf.TEXTDIM, "What they hold when full"));
	used.name = "Used"; used.pre = ""; used.suf = " l"; used.dec = 0; used.bars = true;
	used.ptitle = "Swill used by feeding, per day";
	used.keys.add(new Key(BAR, BLUE, "Litres used"));
	List<String[]> recs = History.read(History.CISTERN);
	double full = num(haven.bot.GameFacts.s("num.cistern.litres"));
	if(Double.isNaN(full))
	    full = 2000;
	for(Object[] l : legacy(first(recs))) {
	    String txt = (String)l[1];
	    Matcher m = FLINE.matcher(txt);
	    if(m.find()) {
		Pt p = new Pt((Long)l[0]);
		p.v = num(m.group(2));
		held.pts.add(p);
		held.ref = full * (m.group(3).trim().isEmpty() ? 0 : m.group(3).split(",").length);
		Pt u = new Pt((Long)l[0]);
		u.v = (m.group(1) == null) ? 0 : num(m.group(1));
		used.pts.add(u);
		continue;
	    }
	    m = SLINE.matcher(txt);
	    if(m.find()) {
		Pt p = new Pt((Long)l[0]);
		p.v = num(m.group(1));
		held.pts.add(p);
		held.ref = full * num(m.group(2));
	    }
	}
	for(String[] r : recs) {
	    /* time, feed|swill, litres, cisterns, capacity, used */
	    Pt p = new Pt(Long.parseLong(r[0]));
	    p.v = History.d(r, 2);
	    held.pts.add(p);
	    if(!Double.isNaN(History.d(r, 4)))
		held.ref = History.d(r, 4);
	    if(r[1].equals("feed") && !Double.isNaN(History.d(r, 5))) {
		Pt u = new Pt(p.t);
		u.v = History.d(r, 5);
		used.pts.add(u);
	    }
	}
	if(!Double.isNaN(held.ref))
	    held.reflabel = String.format(Locale.ROOT, "full: %.0f l", held.ref);
	/* Several feedings a day would overlap as bars: one bar a day, their total. */
	ZoneId z = ZoneId.systemDefault();
	Map<LocalDate, Pt> days = new TreeMap<>();
	for(Pt u : used.pts) {
	    LocalDate d = Instant.ofEpochMilli(u.t).atZone(z).toLocalDate();
	    Pt s = days.computeIfAbsent(d, k -> {Pt n = new Pt(k.atTime(12, 0).atZone(z).toInstant().toEpochMilli()); n.v = 0; return(n);});
	    s.v += u.v;
	}
	used.pts.clear();
	used.pts.addAll(days.values());
	return(new Series[] {held, used});
    }

    /* Items owned */

    /* Everything owned now, by item resource. */
    static Map<String, Double> owned() {
	Map<String, Double> ret = new HashMap<>();
	for(Map<String, Object> c : Ledger.stock().values()) {
	    for(Map.Entry<String, Object> e : Json.obj(c.get("items")).entrySet()) {
		if(e.getValue() instanceof Double)
		    ret.merge(e.getKey(), (Double)e.getValue(), Double::sum);
	    }
	}
	for(Map<String, Object> c : Ledger.chars().values()) {
	    for(String part : new String[] {"inv", "equip", "carried"}) {
		Object l = c.get(part);
		if(!(l instanceof List))
		    continue;
		for(Object o : (List<?>)l) {
		    Map<String, Object> it = Json.obj(o);
		    String res = Json.str(it.get("res"));
		    if(res != null)
			ret.merge(res, (it.get("n") instanceof Double) ? (Double)it.get("n") : 1.0, Double::sum);
		}
	    }
	}
	return(ret);
    }

    /*
     * Writes today's counts to owned.txt (once a day; force: again, with
     * the counts as they are now), so the items report has a history.
     */
    public static synchronized void snapshot(boolean force) {
	String day = LocalDate.now().toString();
	List<String> lines = SchedData.read("owned.txt");
	boolean has = false;
	for(String ln : lines)
	    if(ln.startsWith(day + "\t")) has = true;
	if(has && !force)
	    return;
	lines.removeIf(ln -> ln.startsWith(day + "\t"));
	Ledger.reload();
	for(Map.Entry<String, Double> e : new TreeMap<>(owned()).entrySet()) {
	    if(e.getValue() > 0)
		lines.add(day + "\t" + e.getKey() + "\t" + Math.round(e.getValue()));
	}
	SchedData.write("owned.txt", lines);
    }

    static Map<String, Series> items() {
	Map<String, Series> by = new HashMap<>();
	ZoneId z = ZoneId.systemDefault();
	for(String ln : SchedData.read("owned.txt")) {
	    String[] p = ln.split("\t");
	    if(p.length < 3)
		continue;
	    long t;
	    try {
		t = LocalDate.parse(p[0]).atTime(12, 0).atZone(z).toInstant().toEpochMilli();
	    } catch(RuntimeException e) {
		continue;
	    }
	    Series s = by.computeIfAbsent(p[1], k -> {
		    Series n = new Series();
		    /* Bulk items are seen with their amount in the name ("18 seeds of Barley"). */
		    String nm = LedgerTabs.itemname(k).replaceFirst("^\\d+\\s+", "");
		    n.name = nm.isEmpty() ? k : (Character.toUpperCase(nm.charAt(0)) + nm.substring(1));
		    n.pre = ""; n.dec = 0; n.per = "since the day before";
		    n.ptitle = "Owned, day by day";
		    n.keys.add(new Key(LINE, BLUE, "How many you own"));
		    return(n);
		});
	    Pt pt = new Pt(t);
	    pt.v = num(p[2]);
	    s.pts.add(pt);
	}
	/* An item gone one day counts as none that day (it was in the list before). */
	return(by);
    }

    /* Runs */

    static Series runs(long from, long to, List<String[]> table, SchedData data) {
	Series s = new Series();
	s.name = "Runs"; s.pre = ""; s.dec = 0; s.bars = true; s.per = "";
	s.ptitle = "Scheduled runs per day";
	s.keys.add(new Key(BAR, GOOD, "OK"));
	s.keys.add(new Key(BAR2, BAD, "Failed"));
	ZoneId z = ZoneId.systemDefault();
	Map<LocalDate, Pt> days = new TreeMap<>();
	Map<String, long[]> per = new TreeMap<>();	/* runs, failed, total ms, last start */
	Map<String, String> last = new HashMap<>();
	for(String[] h : SchedData.history()) {
	    long st, en;
	    try {
		st = Long.parseLong(h[0]); en = Long.parseLong(h[1]);
	    } catch(NumberFormatException e) {
		continue;
	    }
	    if((st < from) || (st > to))
		continue;
	    boolean ok = h[4].equals("OK");
	    LocalDate d = Instant.ofEpochMilli(st).atZone(z).toLocalDate();
	    Pt p = days.computeIfAbsent(d, k -> {Pt n = new Pt(k.atTime(12, 0).atZone(z).toInstant().toEpochMilli()); n.v = 0; n.v2 = 0; return(n);});
	    if(ok) p.v++; else p.v2++;
	    long[] a = per.computeIfAbsent(h[2], k -> new long[4]);
	    a[0]++;
	    if(!ok) a[1]++;
	    a[2] += Math.max(0, en - st);
	    if(st >= a[3]) {
		a[3] = st;
		last.put(h[2], (ok ? "OK" : "FAILED") + ((h.length > 5) && !ok ? (": " + h[5]) : ""));
	    }
	}
	s.pts.addAll(days.values());
	for(Map.Entry<String, long[]> e : per.entrySet()) {
	    long[] a = e.getValue();
	    String job = "";
	    synchronized(data) {
		for(SchedData.Schedule x : data.schedules)
		    if(Integer.toString(x.id).equals(e.getKey())) job = x.job;
	    }
	    if(job.isEmpty())
		job = "(schedule deleted)";
	    table.add(new String[] {"#" + e.getKey(), job, Long.toString(a[0]), Long.toString(a[1]),
				    String.format(Locale.ROOT, "%.1f min", a[2] / 60000.0 / a[0]), last.getOrDefault(e.getKey(), "")});
	}
	return(s);
    }

    /* Making a report */

    /* Picks the subjects named in what ("all", or names separated by commas). */
    static List<Series> pick(Map<String, Series> by, String what, String kindtitle, int all) {
	List<Series> ret = new ArrayList<>();
	if((what == null) || what.trim().isEmpty() || what.trim().equalsIgnoreCase("all")) {
	    ret.addAll(by.values());
	    ret.sort(Comparator.comparing(s -> s.name.toLowerCase()));
	    if(ret.size() > all)
		ret = ret.subList(0, all);
	    return(ret);
	}
	for(String w : what.split(",")) {
	    String n = w.trim().toLowerCase();
	    if(n.isEmpty())
		continue;
	    Series hit = null;
	    for(Series s : by.values()) {
		if(s.name.equalsIgnoreCase(n))
		    hit = s;
	    }
	    if(hit == null) {
		for(Series s : by.values()) {
		    if((hit == null) && s.name.toLowerCase().contains(n))
			hit = s;
		}
	    }
	    if(hit == null) {
		List<String> names = new ArrayList<>();
		for(Series s : by.values())
		    names.add(s.name);
		Collections.sort(names);
		throw(new IllegalArgumentException(kindtitle + ": nothing recorded for \"" + w.trim() + "\"" +
						   (names.isEmpty() ? "" : (". Recorded: " + String.join(", ", names.subList(0, Math.min(30, names.size())))))));
	    }
	    if(!ret.contains(hit))
		ret.add(hit);
	}
	return(ret);
    }

    /* Makes a report; IllegalArgumentException says why it can't. */
    public static Made make(String kind, String what, int days, SchedData data) {
	String k = kind(kind);
	if(k == null)
	    throw(new IllegalArgumentException("No report called \"" + kind + "\" (quality, bulk, compare, rolls, growth, trees, swill, milk, exp, items, runs or herd)"));
	days = Math.max(1, Math.min(3650, days));
	long to = System.currentTimeMillis(), from = to - days * 86400000L;
	String span = "last " + days + " day" + ((days == 1) ? "" : "s");
	String t = title(k);
	BufferedImage img;
	switch(k) {
	case "quality":
	case "bulk": {
	    Map<String, Series> by = k.equals("quality") ? quality() : bulk();
	    if(by.isEmpty())
		throw(new IllegalArgumentException(t + ": nothing recorded yet; the " + (k.equals("quality") ? "quality farm" : "bulk farm") + " bot records a point every run"));
	    List<Series> ss = pick(by, what, t, 40);
	    if(ss.size() == 1) {
		Series s = ss.get(0);
		img = bigcard(s.name + (k.equals("quality") ? " quality" : " bulk farming"), s.sub, Collections.singletonList(s), from, to, span, null, null);
	    } else {
		/* Crops with no run in the span are named, not drawn empty. */
		List<String> none = new ArrayList<>();
		for(Iterator<Series> i = ss.iterator(); i.hasNext();) {
		    Series s = i.next();
		    if(s.in(from, to).isEmpty()) {
			none.add(s.name);
			i.remove();
		    }
		}
		if(ss.isEmpty())
		    throw(new IllegalArgumentException(t + ": no runs in the " + span));
		img = gridcard(t + ", " + ss.size() + " crop" + ((ss.size() == 1) ? "" : "s"),
			       span + (none.isEmpty() ? "" : ("  ·  no runs: " + String.join(", ", none))), ss, from, to);
	    }
	    break;
	}
	case "compare": {
	    Map<String, Series> by = compare();
	    if(by.isEmpty())
		throw(new IllegalArgumentException(t + ": no crop has both bulk and quality runs recorded yet"));
	    List<Series> ss = pick(by, what, t, 40);
	    List<Series> ds = new ArrayList<>();
	    List<String> none = new ArrayList<>();
	    for(Series s : ss) {
		Series d = cdelta(s, from, to);
		if(d == null)
		    none.add(s.name);
		else
		    ds.add(d);
	    }
	    if(ds.isEmpty())
		throw(new IllegalArgumentException(t + ": " + String.join(", ", none) + " had no bulk or no quality run in the " + span));
	    if(ds.size() == 1)
		img = comparecard(ds.get(0), from, to, span);
	    else
		img = gridcard(t + ", " + ds.size() + " crop" + ((ds.size() == 1) ? "" : "s"),
			       span + "  ·  change since each field's first run" + (none.isEmpty() ? "" : ("  ·  not both: " + String.join(", ", none))), ds, from, to);
	    break;
	}
	case "herd": {
	    Map<String, Series> by = herds();
	    if(by.isEmpty())
		throw(new IllegalArgumentException(t + ": nothing recorded yet; every herd run records a point"));
	    /* A stat named last charts that stat instead of the score. */
	    String[] hs = herdsplit(what);
	    String stat = hs[1];
	    List<Series> ss = pick(by, hs[0], t, 10);
	    List<String> lack = new ArrayList<>();
	    if(stat != null) {
		List<Series> st = new ArrayList<>();
		for(Series s : ss) {
		    if(s.stnames.contains(stat))
			st.add(herdstat(s, stat));
		    else
			lack.add(s.name);
		}
		if(st.isEmpty())
		    throw(new IllegalArgumentException(t + ": " + String.join(", ", lack) + " have no " + stat.toLowerCase()));
		ss = st;
	    }
	    if(ss.size() == 1) {
		Series s = ss.get(0);
		img = bigcard((stat == null) ? s.name : (s.name + ", " + stat.toLowerCase()), s.sub, Collections.singletonList(s), from, to, span, null, null);
	    } else {
		if(stat != null)
		    t = t + ", " + stat.toLowerCase();
		List<String> none = new ArrayList<>();
		for(Iterator<Series> i = ss.iterator(); i.hasNext();) {
		    Series s = i.next();
		    if(s.in(from, to).isEmpty()) {
			none.add(s.name);
			i.remove();
		    }
		}
		if(ss.isEmpty())
		    throw(new IllegalArgumentException(t + ": no herd runs in the " + span));
		img = gridcard(t + ", " + ss.size() + " kind" + ((ss.size() == 1) ? "" : "s") + " of animal",
			       span + (none.isEmpty() ? "" : ("  ·  no runs: " + String.join(", ", none)))
			       + (lack.isEmpty() ? "" : ("  ·  no " + stat.toLowerCase() + ": " + String.join(", ", lack))), ss, from, to);
	    }
	    break;
	}
	case "rolls":
	    img = TileReports.rolls(what, from, to, span);
	    break;
	case "growth":
	    img = TileReports.growth(what, from, to, span);
	    break;
	case "trees":
	    img = TreeReports.growth(what, from, to, span);
	    break;
	case "swill": {
	    Series[] s = swill();
	    if(s[0].pts.isEmpty())
		throw(new IllegalArgumentException("Swill: nothing recorded yet; feed and swill runs record the cisterns"));
	    img = bigcard("Swill", "", Arrays.asList(s), from, to, span, null, null);
	    break;
	}
	case "milk": {
	    Series s = milk(data);
	    if(s.pts.isEmpty())
		throw(new IllegalArgumentException("Milk: nothing recorded yet; order runs and milk refills read the Drinking hubs"));
	    img = bigcard("Milk", "", Collections.singletonList(s), from, to, span, null, null);
	    break;
	}
	case "exp":
	    img = ExpReports.chart(what, from, to, span);
	    break;
	case "items": {
	    snapshot(true);
	    Map<String, Series> by = items();
	    if(by.isEmpty())
		throw(new IllegalArgumentException("Items owned: nothing counted yet; items are counted as containers are opened in the game"));
	    List<Series> ss;
	    if((what == null) || what.trim().isEmpty() || what.trim().equalsIgnoreCase("all")) {
		ss = new ArrayList<>(by.values());
		ss.sort(Comparator.comparingDouble((Series s) -> -s.pts.get(s.pts.size() - 1).v));
		if(ss.size() > 12)
		    ss = new ArrayList<>(ss.subList(0, 12));
		ss.sort(Comparator.comparing(s -> s.name.toLowerCase()));
	    } else {
		ss = pick(by, what, t, 40);
	    }
	    if(ss.size() == 1)
		img = bigcard(ss.get(0).name + " owned", "Counted from what containers held when last opened, plus what characters carry", ss, from, to, span, null, null);
	    else
		img = gridcard(t + ((what == null) || what.trim().equalsIgnoreCase("all") ? ", the " + ss.size() + " you have most of" : ""), span, ss, from, to);
	    break;
	}
	default: {
	    List<String[]> table = new ArrayList<>();
	    Series s = runs(from, to, table, data);
	    if(s.pts.isEmpty())
		throw(new IllegalArgumentException("Scheduled runs: no runs in the " + span));
	    img = bigcard("Scheduled runs", "", Collections.singletonList(s), from, to, span, table,
			  new String[] {"Schedule", "Job", "Runs", "Failed", "Average", "Last"});
	}
	}
	String cap = "📈 **" + t + "**" + (((what != null) && !what.trim().isEmpty() && !what.trim().equalsIgnoreCase("all")) ? (": " + what.trim()) : "") + ", " + span;
	return(save(k, img, to, cap));
    }

    /* Runs closer together than this are one run (the records of one run's fields, plants or tiles). */
    static final long RUNGAP = 30 * 60000L;

    /* Harvest averages per run for one crop and kind: {time, quality x weight, weight}, and the fields seen. */
    static class Runs {
	final List<double[]> pts = new ArrayList<>();
	final Set<String> fields = new TreeSet<>();
	String how = null;
	void add(long t, double q, double wt, String field) {
	    if(Double.isNaN(q) || (q <= 0))
		return;
	    wt = Math.max(1, wt);
	    double[] last = pts.isEmpty() ? null : pts.get(pts.size() - 1);
	    if((last != null) && (t - (long)last[3] <= RUNGAP)) {
		last[1] += q * wt;
		last[2] += wt;
		last[3] = t;
	    } else {
		pts.add(new double[] {t, q * wt, wt, t});
	    }
	    if((field != null) && !field.isEmpty())
		fields.add(field.trim());
	}
    }

    static Runs runsof(Map<String, Runs> by, String crop) {
	return(by.computeIfAbsent(crop.trim(), k -> new Runs()));
    }

    /* hist-tiles.txt (quality planted field crops): each harvested tile's quality, by crop. */
    static void tileruns(Map<String, Runs> by) {
	SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
	List<Object[]> recs = new ArrayList<>();
	for(String ln : Store.read(haven.bot.TileLog.FILE)) {
	    Map<String, String> f = new HashMap<>();
	    for(String kv : ln.split("\t")) {
		int e = kv.indexOf('=');
		if(e > 0)
		    f.put(kv.substring(0, e), kv.substring(e + 1));
	    }
	    String crop = f.get("crop"), hv = f.get("harvested");
	    double q = num(f.get("harvest"));
	    if((crop == null) || (hv == null) || hv.isEmpty() || Double.isNaN(q) || "lost".equals(f.get("result")))
		continue;
	    try {
		recs.add(new Object[] {df.parse(hv).getTime(), crop, q, f.get("field")});
	    } catch(java.text.ParseException e) {
	    }
	}
	recs.sort(Comparator.comparingLong(r -> (Long)r[0]));
	for(Object[] r : recs)
	    runsof(by, (String)r[1]).add((Long)r[0], (Double)r[2], 1, (String)r[3]);
    }

    /*
     * Per crop with both: a series whose v is the bulk harvest average per run (hist-bulkfarm.txt,
     * weighted by tiles) and ex[0] the quality one: trellis plants' harvests (hist-trellis.txt,
     * weighted by items), else the quality tiles' harvests (hist-tiles.txt), else the middle of each
     * quality run's harvest range (hist-quality.txt keeps only its low and high).
     */
    static Map<String, Series> compare() {
	Map<String, Runs> bulk = new TreeMap<>(String.CASE_INSENSITIVE_ORDER), qual = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	for(String[] r : History.read(History.BULK))
	    runsof(bulk, r[1]).add(Long.parseLong(r[0]), History.d(r, 3), History.d(r, 6), r[2]);
	/* time, crop, field, plant, planted q, average, lo, hi, items */
	for(String[] r : History.read("hist-trellis.txt")) {
	    if(r.length < 9)
		continue;
	    Runs q = runsof(qual, r[1]);
	    q.add(Long.parseLong(r[0]), History.d(r, 5), History.d(r, 8), r[2]);
	    q.how = "each plant's harvest";
	}
	Map<String, Runs> tiles = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	tileruns(tiles);
	for(Map.Entry<String, Runs> e : tiles.entrySet()) {
	    if(!qual.containsKey(e.getKey()) && !e.getValue().pts.isEmpty()) {
		e.getValue().how = "each tile's harvest";
		qual.put(e.getKey(), e.getValue());
	    }
	}
	Map<String, Runs> mid = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	for(String[] r : History.read(History.QUALITY)) {
	    double lo = History.d(r, 4), hi = History.d(r, 5);
	    if(!Double.isNaN(lo) && !Double.isNaN(hi))
		runsof(mid, r[1]).add(Long.parseLong(r[0]), (lo + hi) / 2, 1, r[2]);
	}
	for(Map.Entry<String, Runs> e : mid.entrySet()) {
	    if(!qual.containsKey(e.getKey()) && !e.getValue().pts.isEmpty()) {
		e.getValue().how = "the middle of each run's harvest range";
		qual.put(e.getKey(), e.getValue());
	    }
	}
	Map<String, Series> ret = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	for(Map.Entry<String, Runs> e : bulk.entrySet()) {
	    Runs b = e.getValue(), q = qual.get(e.getKey());
	    if(b.pts.isEmpty() || (q == null) || q.pts.isEmpty())
		continue;
	    Series s = new Series();
	    s.name = e.getKey();
	    s.sub = "Bulk: " + String.join(", ", b.fields) + "  ·  Quality: " + String.join(", ", q.fields);
	    s.foot = "Quality field: " + q.how + ", averaged per run";
	    for(double[] p : b.pts) {
		Pt pt = new Pt((long)p[0]);
		pt.v = p[1] / p[2];
		s.pts.add(pt);
	    }
	    for(double[] p : q.pts) {
		Pt pt = new Pt((long)p[0]);
		pt.ex = new double[] {p[1] / p[2]};
		s.pts.add(pt);
	    }
	    s.pts.sort(Comparator.comparingLong(p -> p.t));
	    ret.put(s.name, s);
	}
	return(ret);
    }

    /* Each line's first value in the span, last, and the days between. */
    static double[] span(List<Pt> in, boolean ex) {
	double f = Double.NaN, l = Double.NaN;
	long ft = 0, lt = 0;
	for(Pt p : in) {
	    double v = ex ? ((p.ex == null) ? Double.NaN : p.ex[0]) : p.v;
	    if(Double.isNaN(v))
		continue;
	    if(Double.isNaN(f)) {f = v; ft = p.t;}
	    l = v; lt = p.t;
	}
	return(new double[] {f, l, (lt - ft) / 86400000.0});
    }

    /* The series as changes since each line's first run in the span; null without both. */
    static Series cdelta(Series raw, long from, long to) {
	List<Pt> in = raw.in(from, to);
	double[] b = span(in, false), q = span(in, true);
	if(Double.isNaN(b[0]) || Double.isNaN(q[0]))
	    return(null);
	Series s = new Series();
	s.name = raw.name; s.sub = raw.sub; s.foot = raw.foot;
	s.pre = ""; s.dec = 1; s.per = "";
	s.ptitle = "Change in harvest quality since each field's first run in the span";
	s.excol = new Color[] {AMBER};
	s.keys.add(new Key(LINE, BLUE, "Bulk field"));
	s.keys.add(new Key(LINE, AMBER, "Quality field"));
	for(Pt p : in) {
	    Pt d = new Pt(p.t);
	    if(!Double.isNaN(p.v))
		d.v = p.v - b[0];
	    if((p.ex != null) && !Double.isNaN(p.ex[0]))
		d.ex = new double[] {p.ex[0] - q[0]};
	    s.pts.add(d);
	}
	double[] bs = span(s.pts, false), qs = span(s.pts, true);
	s.plate = String.format(Locale.ROOT, "bulk %+.1f  ·  quality %+.1f", bs[1] - bs[0], qs[1] - qs[0]);
	return(s);
    }

    /* "+4.0 in 12 days (+0.33 a day), 6 runs, q470.0 to q474.0" for one line of a change series. */
    static String riseline(Series d, boolean ex) {
	List<Pt> in = d.pts;
	double[] sp = span(in, ex);
	int n = 0;
	for(Pt p : in)
	    if(!Double.isNaN(ex ? ((p.ex == null) ? Double.NaN : p.ex[0]) : p.v)) n++;
	if(n < 2)
	    return("one run in the span, no change yet");
	double r = sp[1] - sp[0];
	String per = (sp[2] >= 0.5) ? String.format(Locale.ROOT, " (%+.2f a day)", r / sp[2]) : "";
	return(String.format(Locale.ROOT, "%+.1f over %.1f days%s, %d runs", r, sp[2], per, n));
    }

    /* The compare chart for one crop: both lines on one change scale, and each line's rise. */
    static BufferedImage comparecard(Series s, long from, long to, String span) {
	int ph = 320, rh = 96;
	int H = 16 + 80 + ph + 10 + rh + 8;
	BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = start(img);
	int x = 18, w = W - 36, y = 16;
	header(g, s.name + ": bulk vs quality", s.sub + "  ·  " + span, null, null, x, y, w);
	y += 80;
	int cy = CharCard.panel(g, s.ptitle, x, y, w, ph);
	plot(g, s, x + 4, cy + 4, w - 8, ph - (cy - y) - 40, from, to, false);
	legend(g, s.keys, x + 66, y + ph - 14);
	y += ph + 10;
	int sy = CharCard.panel(g, "Rise in the span", x, y, w, rh - 10);
	g.setFont(MED);
	g.setColor(BLUE);
	g.drawString("Bulk", x + 14, sy + 14);
	g.setColor(AMBER);
	g.drawString("Quality", x + 14, sy + 34);
	g.setFont(SMALL);
	g.setColor(SteelLaf.TEXT);
	g.drawString(CharCard.fit(g, riseline(s, false), w - 110), x + 80, sy + 14);
	g.drawString(CharCard.fit(g, riseline(s, true), w - 110), x + 80, sy + 34);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString(CharCard.fit(g, s.foot, w - 30), x + 14, sy + 54);
	g.dispose();
	return(img);
    }

    static Made save(String k, BufferedImage img, long to, String cap) {
	try {
	    Path dir = SchedData.dir().resolve("reports");
	    Files.createDirectories(dir);
	    cleanold(dir, to);
	    Path png = dir.resolve(k + "-" + to + ".png");
	    ImageIO.write(img, "png", png.toFile());
	    return(new Made(png, cap));
	} catch(java.io.IOException e) {
	    throw(new IllegalArgumentException("Couldn't save the picture (" + e.getClass().getSimpleName() + "): " + e.getMessage()));
	}
    }

    /*
     * After a quality harvest: the crop's quality chart, and its rolls chart once
     * it has harvested tile records. Last 30 days, titled with the crop and field.
     */
    public static List<Made> harvestcharts(String crop, String field) {
	long to = System.currentTimeMillis(), from = to - 30 * 86400000L;
	String span = "last 30 days";
	List<Made> ret = new ArrayList<>();
	Series s = quality().get(crop);
	if(s != null)
	    ret.add(save("quality", bigcard(s.name + " quality", field, Collections.singletonList(s), from, to, span, null, null), to, ""));
	if(!TileReports.rolldata(c -> c.equalsIgnoreCase(crop), from, to).isEmpty())
	    ret.add(save("rolls", TileReports.rolls(c -> c.equalsIgnoreCase(crop), from, to, span, crop + " rolls", field), to, ""));
	return(ret);
    }

    /*
     * Deletes pictures older than a day (they are in Discord). Reports made at the
     * same time take turns, and a picture that can't be read or deleted is left for next time.
     */
    static synchronized void cleanold(Path dir, long now) {
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.png")) {
	    for(Path p : ds) {
		try {
		    if(Files.getLastModifiedTime(p).toMillis() < now - 86400000L)
			Files.deleteIfExists(p);
		} catch(java.io.IOException e) {
		}
	    }
	} catch(java.io.IOException e) {
	}
    }

    /* Drawing */

    static final int W = 760;
    private static final Font NAME = new Font(Font.SANS_SERIF, Font.BOLD, 24), HERO = new Font(Font.SANS_SERIF, Font.BOLD, 28);
    private static final Font MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12), TINY = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

    static Graphics2D start(BufferedImage img) {
	Graphics2D g = img.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	g.setColor(SteelLaf.BODY);
	g.fillRect(0, 0, img.getWidth(), img.getHeight());
	new SteelLaf.Riveted(0).paintBorder(null, g, 0, 0, img.getWidth(), img.getHeight());
	return(g);
    }

    /* The values a series' change is read from. */
    static List<Pt> known(List<Pt> pts) {
	List<Pt> r = new ArrayList<>();
	for(Pt p : pts)
	    if(!Double.isNaN(p.v)) r.add(p);
	return(r);
    }

    static String signed(Series s, double d) {
	return(((d >= 0) ? "+" : "-") + s.fmt(Math.abs(d)).replaceFirst("^" + Pattern.quote(s.pre), ""));
    }

    /* "+0.6 since last run   +14.0 in 30 days", and its colour (by the span's change). */
    static Object[] change(Series s, List<Pt> in, int days) {
	List<Pt> k = known(in);
	if(k.size() < 2)
	    return(new Object[] {"", SteelLaf.TEXTDIM});
	double last = k.get(k.size() - 1).v, prev = k.get(k.size() - 2).v, first = k.get(0).v;
	String t = (s.per.isEmpty() ? "" : (signed(s, last - prev) + " " + s.per + "   ")) + signed(s, last - first) + " in " + days + " days";
	double d = last - first;
	return(new Object[] {t, (Math.abs(d) < 1e-9) ? SteelLaf.TEXTDIM : ((d > 0) ? UP : DOWN)});
    }

    static void header(Graphics2D g, String title, String sub, String big, Object[] ch, int x, int y, int w) {
	g.setFont(NAME);
	g.setColor(SteelLaf.TEXT);
	g.drawString(CharCard.fit(g, title, w - 240), x + 4, y + 30);
	g.setFont(SMALL);
	g.setColor(SteelLaf.TEXTDIM);
	g.drawString(CharCard.fit(g, sub, w - 260), x + 6, y + 50);
	if(big != null) {
	    g.setFont(HERO);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(big, x + w - g.getFontMetrics().stringWidth(big), y + 30);
	}
	if((ch != null) && !((String)ch[0]).isEmpty()) {
	    g.setFont(MED);
	    g.setColor((Color)ch[1]);
	    g.drawString((String)ch[0], x + w - g.getFontMetrics().stringWidth((String)ch[0]), y + 50);
	}
	g.setColor(SteelLaf.EDGELO);
	g.drawLine(x, y + 68, x + w, y + 68);
    }

    static void legend(Graphics2D g, List<Key> keys, int x, int y) {
	g.setFont(SMALL);
	for(Key k : keys) {
	    g.setColor(k.c);
	    switch(k.type) {
	    case LINE: g.fillRect(x, y - 5, 18, 2); break;
	    case RANGE: g.fillRoundRect(x + 5, y - 12, 8, 14, 4, 4); break;
	    case DOT: g.fillOval(x + 5, y - 8, 8, 8); break;
	    case BAR: case BAR2: g.fillRoundRect(x + 3, y - 11, 12, 12, 3, 3); break;
	    case REF: {
		Stroke o = g.getStroke();
		g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {4, 3}, 0));
		g.drawLine(x, y - 4, x + 18, y - 4);
		g.setStroke(o);
		break;
	    }
	    }
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(k.label, x + 24, y);
	    x += 24 + g.getFontMetrics().stringWidth(k.label) + 26;
	}
    }

    /* Large chart for one subject, with the latest run and an optional table. */
    static BufferedImage bigcard(String title, String sub, List<Series> panels, long from, long to, String span, List<String[]> table, String[] cols) {
	int days = (int)Math.round((to - from) / 86400000.0);
	Series main = panels.get(0);
	List<Pt> in = main.in(from, to);
	int ph = (panels.size() > 1) ? 250 : 320;
	int tabh = (table == null) ? 0 : (40 + 22 * (Math.min(table.size(), 15) + 1));
	int foot = (main.foot != null) ? 66 : 0;
	/* Each stat's change over the span, above the chart (Herds). */
	List<Object[]> sc = statchanges(main, in);
	int sh = sc.isEmpty() ? 0 : (40 + ((sc.size() + 2) / 3) * 16 + 10);
	int H = 16 + 80 + sh + panels.size() * (ph + 10) + foot + ((tabh > 0) ? tabh + 10 : 0) + 8;
	BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = start(img);
	int x = 18, w = W - 36, y = 16;
	List<Pt> k = known(in);
	String big = (main.bars || k.isEmpty()) ? null : main.fmt(k.get(k.size() - 1).v);
	String subline = (sub.isEmpty() ? "" : (sub + "  ·  ")) + span + "  ·  " + in.size() + " " + (main.bars ? "day(s)" : "reading(s)");
	if(main.bars && (table != null)) {
	    int ok = 0, bad = 0;
	    for(Pt p : in) {ok += (int)p.v; bad += (int)p.v2;}
	    big = ok + " OK, " + bad + " failed";
	    subline = span;
	}
	header(g, title, subline, big, main.bars ? null : change(main, in, days), x, y, w);
	y += 80;
	if(sh > 0) {
	    int sy = CharCard.panel(g, "Change in the " + days + " days", x, y, w, sh - 10);
	    statblock(g, sc, x + 14, sy + 2, w - 28, 3, main.hl);
	    y += sh;
	}
	for(Series s : panels) {
	    int cy = CharCard.panel(g, s.ptitle, x, y, w, ph);
	    plot(g, s, x + 4, cy + 4, w - 8, ph - (cy - y) - 40, from, to, false);
	    legend(g, s.keys, x + 66, y + ph - 14);
	    y += ph + 10;
	}
	if(main.foot != null) {
	    int sy = CharCard.panel(g, "Latest run", x, y, w, foot - 10);
	    g.setFont(SMALL);
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(CharCard.fit(g, main.foot, w - 30), x + 14, sy + 14);
	    y += foot;
	}
	if(tabh > 0) {
	    int sy = CharCard.panel(g, "Per schedule", x, y, w, tabh);
	    int[] cx = {x + 14, x + 90, x + 420, x + 470, x + 530, x + 610};
	    g.setFont(MED);
	    g.setColor(SteelLaf.TEXTDIM);
	    for(int i = 0; i < cols.length; i++)
		g.drawString(cols[i], cx[i], sy + 12);
	    g.setFont(SMALL);
	    int ry = sy + 12 + 22;
	    for(int r = 0; (r < table.size()) && (r < 15); r++) {
		String[] row = table.get(r);
		for(int i = 0; i < row.length; i++) {
		    int cw = ((i + 1 < cx.length) ? cx[i + 1] : (x + w - 10)) - cx[i] - 10;
		    g.setColor((i == 5) && row[i].startsWith("FAILED") ? BAD : SteelLaf.TEXT);
		    g.drawString(CharCard.fit(g, row[i], cw), cx[i], ry);
		}
		ry += 22;
	    }
	}
	g.dispose();
	return(img);
    }

    /* Several subjects: a small chart each, two to a row. */
    static BufferedImage gridcard(String title, String span, List<Series> ss, long from, long to) {
	int days = (int)Math.round((to - from) / 86400000.0);
	int cols = 2, gap = 10, cw = (W - 36 - gap) / cols, ch = 200;
	/* Room for the most stat changes any chart has, two to a row, above its chart (Herds). */
	int srows = 0;
	for(Series s : ss)
	    srows = Math.max(srows, (statchanges(s, s.in(from, to)).size() + 1) / 2);
	int sh = (srows == 0) ? 0 : (srows * 16 + 6);
	ch += sh;
	int rows = (ss.size() + cols - 1) / cols;
	int H = 16 + 80 + 30 + rows * (ch + gap) + 8;
	BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = start(img);
	int x = 18, w = W - 36, y = 16;
	header(g, title, span + "  ·  " + ss.size() + " charts", null, null, x, y, w);
	y += 80;
	legend(g, ss.get(0).keys, x + 6, y + 14);
	y += 30;
	for(int i = 0; i < ss.size(); i++) {
	    Series s = ss.get(i);
	    int px = x + (i % cols) * (cw + gap), py = y + (i / cols) * (ch + gap);
	    int cy = CharCard.panel(g, CharCard.fit(g, s.name, cw / 2 - 30), px, py, cw, ch);
	    List<Pt> in = s.in(from, to);
	    List<Pt> k = known(in);
	    /* The latest value and the span's change on the title plate. */
	    g.setFont(MED);
	    String val = k.isEmpty() ? "-" : s.fmt(k.get(k.size() - 1).v);
	    Object[] c = change(s, in, days);
	    String chg = "";
	    if(k.size() >= 2)
		chg = signed(s, k.get(k.size() - 1).v - k.get(0).v);
	    int rx = px + cw - 26;
	    if(s.plate != null) {
		g.setColor(SteelLaf.TEXT);
		g.drawString(s.plate, rx - g.getFontMetrics().stringWidth(s.plate), py + 18);
		chg = ""; val = "";
	    }
	    if(!chg.isEmpty()) {
		g.setColor((Color)c[1]);
		g.drawString(chg, rx - g.getFontMetrics().stringWidth(chg), py + 18);
		rx -= g.getFontMetrics().stringWidth(chg) + 10;
	    }
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(val, rx - g.getFontMetrics().stringWidth(val), py + 18);
	    if(sh > 0)
		statblock(g, statchanges(s, in), px + 12, cy, cw - 24, 2, s.hl);
	    plot(g, s, px + 2, cy + 2 + sh, cw - 4, ch - (cy - py) - 8 - sh, from, to, true);
	}
	g.dispose();
	return(img);
    }

    static double nicestep(double range, int lines) {
	double raw = range / lines;
	double mag = Math.pow(10, Math.floor(Math.log10(raw)));
	double n = raw / mag;
	return(((n <= 1) ? 1 : (n <= 2) ? 2 : (n <= 5) ? 5 : 10) * mag);
    }

    /* The chart of one series in the box given. */
    static void plot(Graphics2D g, Series s, int x, int y, int w, int h, long from, long to, boolean small) {
	List<Pt> in = s.in(from, to);
	int px = x + (small ? 48 : 60), pw = w - (px - x) - (small ? 10 : 18), py = y + 8, ph = h - 8 - (small ? 18 : 24);
	double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
	for(Pt p : in) {
	    for(double v : new double[] {p.v, p.lo, p.hi, p.dot, s.bars ? (p.v + (Double.isNaN(p.v2) ? 0 : p.v2)) : Double.NaN}) {
		if(!Double.isNaN(v)) {lo = Math.min(lo, v); hi = Math.max(hi, v);}
	    }
	    if(p.ex != null) {
		for(double v : p.ex)
		    if(!Double.isNaN(v)) {lo = Math.min(lo, v); hi = Math.max(hi, v);}
	    }
	}
	if(!Double.isNaN(s.ref) && (lo != Double.MAX_VALUE)) {
	    lo = Math.min(lo, s.ref); hi = Math.max(hi, s.ref);
	}
	g.setFont(TINY);
	if(lo == Double.MAX_VALUE) {
	    g.setColor(SteelLaf.TEXTDIM);
	    String t = in.isEmpty() ? "Nothing recorded in this span" : (in.size() + " run(s) in this span, none with a number to chart");
	    List<Pt> k = known(s.pts);
	    if(!k.isEmpty())
		t += "; last " + s.fmt(k.get(k.size() - 1).v) + " on " + new SimpleDateFormat("MMM d").format(new Date(k.get(k.size() - 1).t));
	    g.drawString(t, px + (pw - g.getFontMetrics().stringWidth(t)) / 2, py + ph / 2);
	    return;
	}
	if(s.bars || (s.pre.isEmpty() && (lo >= 0) && (lo < (hi - lo))))
	    lo = Math.min(lo, 0);
	if(hi - lo < 1e-9) {
	    double pad = Math.max(1, Math.abs(hi) * 0.01);
	    lo -= pad; hi += pad;
	}
	double step = nicestep(hi - lo, small ? 3 : 5);
	double y0 = Math.floor(lo / step) * step, y1 = Math.ceil(hi / step) * step;
	if(y1 <= y0) y1 = y0 + step;
	final double fy0 = y0, fy1 = y1;
	java.util.function.DoubleUnaryOperator X = t -> px + (t - from) / (double)(to - from) * pw;
	java.util.function.DoubleUnaryOperator Y = v -> py + ph - (v - fy0) / (fy1 - fy0) * ph;
	int dec = (step < 1) ? Math.max(1, (int)Math.ceil(-Math.log10(step))) : 0;
	for(double v = y0; v <= y1 + step * 0.01; v += step) {
	    int yy = (int)Math.round(Y.applyAsDouble(v));
	    g.setColor(SteelLaf.GRID);
	    g.drawLine(px, yy, px + pw, yy);
	    g.setColor(SteelLaf.TEXTDIM);
	    String l = s.pre + String.format(Locale.ROOT, "%." + dec + "f", v) + s.suf;
	    g.drawString(l, px - 6 - g.getFontMetrics().stringWidth(l), yy + 4);
	}
	/* Dates along the bottom. */
	int days = (int)Math.max(1, Math.round((to - from) / 86400000.0));
	int every = (days <= 3) ? 1 : (days <= 14) ? 2 : (days <= 45) ? 7 : (days <= 120) ? 14 : (days <= 400) ? 30 : 90;
	if(small && (every < 7) && (days > 7)) every = 7;
	if(small && (days > 45)) every *= 2;
	ZoneId z = ZoneId.systemDefault();
	LocalDate d = Instant.ofEpochMilli(from).atZone(z).toLocalDate().plusDays(1);
	SimpleDateFormat df = new SimpleDateFormat("MMM d");
	LocalDate end = Instant.ofEpochMilli(to).atZone(z).toLocalDate();
	List<LocalDate> ticks = new ArrayList<>();
	for(LocalDate t = end; !t.isBefore(d); t = t.minusDays(every))
	    ticks.add(t);
	int lastx = Integer.MAX_VALUE;
	for(LocalDate t : ticks) {
	    long ms = t.atStartOfDay(z).toInstant().toEpochMilli();
	    int xx = (int)Math.round(X.applyAsDouble(ms));
	    String l = df.format(new Date(ms));
	    int lw = g.getFontMetrics().stringWidth(l);
	    if(xx + lw / 2 > lastx - 6)
		continue;
	    g.setColor(SteelLaf.GRID);
	    g.drawLine(xx, py + ph, xx, py + ph + 3);
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawString(l, xx - lw / 2, py + ph + (small ? 14 : 18));
	    lastx = xx - lw / 2;
	}
	/* Bars from zero (stacked: v below, v2 on top). */
	if(s.bars) {
	    double bw = Math.max(3, Math.min(small ? 8 : 16, pw / (double)days * 0.6));
	    Color c1 = s.keys.isEmpty() ? BLUE : s.keys.get(0).c, c2 = (s.keys.size() > 1) ? s.keys.get(1).c : BAD;
	    for(Pt p : in) {
		double xx = X.applyAsDouble(p.t), base = Y.applyAsDouble(0);
		double a = Double.isNaN(p.v) ? 0 : p.v, b = Double.isNaN(p.v2) ? 0 : p.v2;
		double ya = Y.applyAsDouble(a), yb = Y.applyAsDouble(a + b);
		if(a > 0) {
		    g.setColor(c1);
		    g.fill(new RoundRectangle2D.Double(xx - bw / 2, ya, bw, base - ya, 3, 3));
		}
		if(b > 0) {
		    g.setColor(c2);
		    g.fill(new RoundRectangle2D.Double(xx - bw / 2, yb, bw, ya - yb - ((a > 0) ? 2 : 0), 3, 3));
		}
	    }
	    return;
	}
	/* Reference (e.g. what the cisterns hold full). */
	if(!Double.isNaN(s.ref)) {
	    int yy = (int)Math.round(Y.applyAsDouble(s.ref));
	    Stroke o = g.getStroke();
	    g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {4, 3}, 0));
	    g.setColor(SteelLaf.TEXTDIM);
	    g.drawLine(px, yy, px + pw, yy);
	    g.setStroke(o);
	    g.drawString(s.reflabel, px + pw - g.getFontMetrics().stringWidth(s.reflabel) - 4, yy - 4);
	}
	/* Harvest ranges. */
	g.setColor(BAND);
	double rw = small ? 5 : 8;
	for(Pt p : in) {
	    if(Double.isNaN(p.lo) || Double.isNaN(p.hi))
		continue;
	    double xx = X.applyAsDouble(p.t), a = Y.applyAsDouble(p.hi), b = Y.applyAsDouble(p.lo);
	    g.fill(new RoundRectangle2D.Double(xx - rw / 2, a, rw, Math.max(3, b - a), 4, 4));
	}
	/* The line. */
	Path2D.Double line = new Path2D.Double();
	boolean st = false;
	int n = 0;
	for(Pt p : in) {
	    if(Double.isNaN(p.v))
		continue;
	    double xx = X.applyAsDouble(p.t), yy = Y.applyAsDouble(p.v);
	    if(!st) {line.moveTo(xx, yy); st = true;} else line.lineTo(xx, yy);
	    n++;
	}
	Stroke o = g.getStroke();
	g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	/* More lines in their own colours, under the main one. */
	for(int e = 0; e < s.excol.length; e++) {
	    Path2D.Double el = new Path2D.Double();
	    boolean es = false;
	    for(Pt p : in) {
		if((p.ex == null) || (e >= p.ex.length) || Double.isNaN(p.ex[e]))
		    continue;
		double xx = X.applyAsDouble(p.t), yy = Y.applyAsDouble(p.ex[e]);
		if(!es) {el.moveTo(xx, yy); es = true;} else el.lineTo(xx, yy);
		g.setColor(s.excol[e]);
		g.fill(new Ellipse2D.Double(xx - 2.5, yy - 2.5, 5, 5));
	    }
	    g.setColor(s.excol[e]);
	    g.draw(el);
	}
	g.setColor(BLUE);
	g.draw(line);
	g.setStroke(o);
	java.awt.geom.Rectangle2D lb = line.getBounds2D();
	if((n >= 1) && (lb.getWidth() < 8) && (lb.getHeight() < 8)) {
	    /* All readings at one spot (one reading, or several the same day): a line shows nothing, so a marker. */
	    for(Pt p : in) {
		if(Double.isNaN(p.v))
		    continue;
		double xx = X.applyAsDouble(p.t), yy = Y.applyAsDouble(p.v);
		g.fill(new Ellipse2D.Double(xx - 4, yy - 4, 8, 8));
	    }
	}
	/* Dots. */
	double dr = small ? 3 : 4;
	for(Pt p : in) {
	    if(Double.isNaN(p.dot))
		continue;
	    double xx = X.applyAsDouble(p.t), yy = Y.applyAsDouble(p.dot);
	    g.setColor(SteelLaf.BODY2);
	    g.fill(new Ellipse2D.Double(xx - dr - 2, yy - dr - 2, 2 * dr + 4, 2 * dr + 4));
	    g.setColor(AMBER);
	    g.fill(new Ellipse2D.Double(xx - dr, yy - dr, 2 * dr, 2 * dr));
	}
	/* The latest value, by its point (large charts). */
	List<Pt> k = known(in);
	if(!small && !k.isEmpty()) {
	    Pt lp = k.get(k.size() - 1);
	    String l = s.fmt(lp.v);
	    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
	    int lw = g.getFontMetrics().stringWidth(l);
	    int lx = (int)Math.min(X.applyAsDouble(lp.t) - lw / 2, px + pw - lw);
	    int ly = (int)Y.applyAsDouble(lp.v) - 10;
	    if(ly < py + 10) ly = (int)Y.applyAsDouble(lp.v) + 18;
	    g.setColor(SteelLaf.TEXT);
	    g.drawString(l, lx, ly);
	}
    }
}
