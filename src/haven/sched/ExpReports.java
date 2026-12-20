package haven.sched;

import haven.bot.ExpWatch;
import haven.bot.History;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.*;
import java.util.*;
import java.util.List;

/*
 * Experience from encounters (haven.bot.ExpWatch): how much each character
 * got, and per hour logged in, from hist-exp.txt and hist-online.txt.
 */
public class ExpReports {
    private static final Font MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12);

    static class Char {
	final String name;
	long exp = 0, online = 0;
	int events = 0;
	Char(String name) {this.name = name;}
	double perhour() {return((online <= 0) ? Double.NaN : exp / (online / 3600000.0));}
    }

    static class Event {
	final String name;
	long exp = 0;
	int times = 0;
	Event(String name) {this.name = name;}
    }

    static class Data {
	final Map<String, Char> chars = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	final Map<String, Event> events = new HashMap<>();
	final Map<LocalDate, Long> days = new TreeMap<>();
	final List<String[]> recent = new ArrayList<>();
	long exp = 0, online = 0;
	int count = 0;
	double perhour() {return((online <= 0) ? Double.NaN : exp / (online / 3600000.0));}
    }

    /* Does a character name match what (empty or "all": every one; else names separated by commas, or parts of them)? */
    static boolean wanted(String chr, String what) {
	if((what == null) || what.trim().isEmpty() || what.trim().equalsIgnoreCase("all"))
	    return(true);
	for(String w : what.split(",")) {
	    String n = w.trim().toLowerCase();
	    if(!n.isEmpty() && chr.toLowerCase().contains(n))
		return(true);
	}
	return(false);
    }

    static long num(String[] r, int i) {
	try {
	    return((i < r.length) ? Long.parseLong(r[i].trim()) : 0);
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    static Data data(String what, long from, long to) {
	Data d = new Data();
	ZoneId z = ZoneId.systemDefault();
	/* time, character, resource, name, gain, score, how */
	for(String[] r : History.read(ExpWatch.FILE)) {
	    long t = num(r, 0);
	    if((t < from) || (t > to) || (r.length < 5) || !wanted(r[1], what))
		continue;
	    long g = Math.max(0, num(r, 4));
	    Char c = d.chars.computeIfAbsent(r[1], Char::new);
	    c.exp += g; c.events++;
	    Event e = d.events.computeIfAbsent(r[3], Event::new);
	    e.exp += g; e.times++;
	    d.exp += g; d.count++;
	    d.days.merge(Instant.ofEpochMilli(t).atZone(z).toLocalDate(), g, Long::sum);
	    d.recent.add(r);
	}
	/* login, character, last seen online */
	for(String[] r : History.read(ExpWatch.ONLINE)) {
	    if((r.length < 3) || !wanted(r[1], what))
		continue;
	    long a = Math.max(from, num(r, 0)), b = Math.min(to, num(r, 2));
	    if(b <= a)
		continue;
	    d.chars.computeIfAbsent(r[1], Char::new).online += b - a;
	    d.online += b - a;
	}
	return(d);
    }

    static String n(long v) {return(String.format(Locale.ROOT, "%,d", v));}
    static String rate(double v) {return(Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%,.0f", v));}
    static String hours(long ms) {return(String.format(Locale.ROOT, "%.1f h", ms / 3600000.0));}

    static List<Event> top(Data d) {
	List<Event> ev = new ArrayList<>(d.events.values());
	ev.sort((a, b) -> (a.exp != b.exp) ? Long.compare(b.exp, a.exp) : Integer.compare(b.times, a.times));
	return(ev);
    }

    /* !exp: the text report. */
    public static String text(String what, int days) {
	long to = System.currentTimeMillis(), from = to - days * 86400000L;
	Data d = data(what, from, to);
	String span = "last " + ((days == 1) ? "day" : (days + " days"));
	if(d.chars.isEmpty())
	    return("No experience from encounters recorded in the " + span + (wanted("", what) ? "" : (" for \"" + what.trim() + "\""))
		   + ". Games record it from now on while a character is logged in (the Lore list in the Character sheet).");
	StringBuilder b = new StringBuilder();
	b.append("✨ **Experience from encounters**, ").append(span).append(": ").append(n(d.exp)).append(" from ")
	    .append(d.count).append(" encounter").append((d.count == 1) ? "" : "s").append(", ")
	    .append(rate(d.perhour())).append(" an hour over ").append(hours(d.online)).append(" logged in\n");
	for(Char c : d.chars.values())
	    b.append("• **").append(c.name).append("**: ").append(n(c.exp)).append(" (").append(c.events).append(" encounters), ")
		.append(rate(c.perhour())).append("/h over ").append(hours(c.online)).append("\n");
	List<Event> ev = top(d);
	if(!ev.isEmpty()) {
	    b.append("Most from: ");
	    List<String> l = new ArrayList<>();
	    for(Event e : ev.subList(0, Math.min(8, ev.size())))
		l.add(e.name + " " + n(e.exp) + ((e.times > 1) ? (" (" + e.times + "×)") : ""));
	    b.append(String.join(", ", l)).append("\n");
	}
	List<String[]> rec = d.recent;
	if(!rec.isEmpty()) {
	    b.append("Latest: ");
	    List<String> l = new ArrayList<>();
	    java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE HH:mm");
	    for(int i = rec.size() - 1; (i >= 0) && (i >= rec.size() - 5); i--) {
		String[] r = rec.get(i);
		l.add(f.format(new Date(num(r, 0))) + " " + r[1] + " " + r[3] + " +" + n(num(r, 4)));
	    }
	    b.append(String.join("; ", l)).append("\n");
	}
	b.append("`!report exp` charts it per day.");
	return(b.toString());
    }

    /* !report exp: experience per day, per character, and what gave the most. */
    static BufferedImage chart(String what, long from, long to, String span) {
	Data d = data(what, from, to);
	if(d.chars.isEmpty())
	    throw(new IllegalArgumentException("Experience: nothing recorded in the " + span
					       + "; games record it from now on while a character is logged in"));
	Reports.Series s = new Reports.Series();
	s.name = "Experience"; s.pre = ""; s.dec = 0; s.bars = true; s.per = "";
	s.ptitle = "Experience from encounters per day";
	s.keys.add(new Reports.Key(Reports.BAR, Reports.BLUE, "Experience points"));
	ZoneId z = ZoneId.systemDefault();
	for(Map.Entry<LocalDate, Long> e : d.days.entrySet()) {
	    Reports.Pt p = new Reports.Pt(e.getKey().atTime(12, 0).atZone(z).toInstant().toEpochMilli());
	    p.v = e.getValue();
	    s.pts.add(p);
	}
	List<Event> ev = top(d);
	int crows = Math.min(d.chars.size(), 10), erows = Math.min(ev.size(), 12);
	int ph = 280, ch = 40 + 22 * (crows + 1), eh = 40 + 22 * (erows + 1);
	int H = 16 + 80 + ph + 10 + ch + 10 + eh + 8;
	BufferedImage img = new BufferedImage(Reports.W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = Reports.start(img);
	int x = 18, w = Reports.W - 36, y = 16;
	Reports.header(g, "Experience from encounters", span + "  ·  " + d.count + " encounter" + ((d.count == 1) ? "" : "s") + "  ·  " + hours(d.online) + " logged in",
		       n(d.exp), new Object[] {rate(d.perhour()) + " an hour logged in", Reports.UP}, x, y, w);
	y += 80;
	int cy = CharCard.panel(g, s.ptitle, x, y, w, ph);
	Reports.plot(g, s, x + 4, cy + 4, w - 8, ph - (cy - y) - 40, from, to, false);
	Reports.legend(g, s.keys, x + 66, y + ph - 14);
	y += ph + 10;
	List<String[]> rows = new ArrayList<>();
	for(Char c : d.chars.values())
	    rows.add(new String[] {c.name, Integer.toString(c.events), n(c.exp), hours(c.online), rate(c.perhour())});
	table(g, "Per character", new String[] {"Character", "Encounters", "Experience", "Logged in", "Per hour"}, rows, x, y, w, ch);
	y += ch + 10;
	rows = new ArrayList<>();
	for(Event e : ev)
	    rows.add(new String[] {e.name, Integer.toString(e.times), n(e.exp)});
	table(g, "What gave it", new String[] {"Encounter", "Times", "Experience"}, rows, x, y, w, eh);
	g.dispose();
	return(img);
    }

    private static void table(Graphics2D g, String title, String[] cols, List<String[]> rows, int x, int y, int w, int h) {
	int sy = CharCard.panel(g, title, x, y, w, h);
	int[] cx = (cols.length == 5) ? new int[] {x + 14, x + 260, x + 370, x + 490, x + 600} : new int[] {x + 14, x + 420, x + 520};
	g.setFont(MED);
	g.setColor(SteelLaf.TEXTDIM);
	for(int i = 0; i < cols.length; i++)
	    g.drawString(cols[i], cx[i], sy + 12);
	g.setFont(SMALL);
	g.setColor(SteelLaf.TEXT);
	int ry = sy + 12 + 22, max = (h - 40) / 22 - 1;
	for(int r = 0; (r < rows.size()) && (r < max); r++) {
	    String[] row = rows.get(r);
	    for(int i = 0; i < row.length; i++) {
		int cw = ((i + 1 < cx.length) ? cx[i + 1] : (x + w - 10)) - cx[i] - 10;
		g.drawString(CharCard.fit(g, row[i], cw), cx[i], ry);
	    }
	    ry += 22;
	}
    }
}
