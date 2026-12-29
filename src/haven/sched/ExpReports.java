package haven.sched;

import haven.bot.ExpWatch;
import haven.bot.History;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.*;
import java.util.*;
import java.util.List;

/*
 * Experience and learning points (haven.bot.ExpWatch): how much each
 * character gained, and per hour logged in, from every recorded change of
 * the totals (hist-points.txt) and the time logged in (hist-online.txt);
 * the encounters behind the experience from hist-exp.txt. A character with
 * no total recorded in the span (records from before totals were kept)
 * counts its encounters' experience instead.
 */
public class ExpReports {
    private static final Font MED = new Font(Font.SANS_SERIF, Font.BOLD, 12), SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12);

    static class Char {
	final String name;
	/* Gained while logged in, gained between sessions, spent; the latest total (-1: none). */
	long exp = 0, lp = 0, awayexp = 0, awaylp = 0, spentexp = 0, spentlp = 0, online = 0;
	long totexp = -1, totlp = -1;
	/* The experience total before the span's first record, and the first and last record's times. */
	long firstexp = -1, firstt = 0, lastt = 0;

	/* Experience points per day over the recorded time, used ones taken off; NaN when under six hours are recorded. */
	double netday() {
	    if((firstexp < 0) || (lastt - firstt < 6 * 3600000L))
		return(Double.NaN);
	    return((totexp - firstexp) / ((lastt - firstt) / 86400000.0));
	}

	/* How the experience is holding up, for the report. */
	String outlook() {
	    double nd = netday();
	    if(Double.isNaN(nd))
		return("");
	    if(nd >= 0)
		return(String.format(Locale.ROOT, "　Balance: gaining %,.0f a day more than curiosities use", nd));
	    return(String.format(Locale.ROOT, "　⚠️ Balance: losing %,.0f a day; at this rate it runs out in %.1f days", -nd, totexp / -nd));
	}
	long lore = 0;
	int events = 0;
	boolean points = false;
	Char(String name) {this.name = name;}
	long exp() {return(points ? exp : lore);}
	double perhour(long v) {return((online <= 0) ? Double.NaN : v / (online / 3600000.0));}
    }

    static class Event {
	final String name;
	long exp = 0;
	int times = 0;
	/* When each character had it, for the time between repeats. */
	final Map<String, List<Long>> at = new HashMap<>();
	Event(String name) {this.name = name;}

	/* The gaps between one character's repeats, shortest first (ms). */
	List<Long> gaps() {
	    List<Long> g = new ArrayList<>();
	    for(List<Long> l : at.values()) {
		Collections.sort(l);
		for(int i = 1; i < l.size(); i++)
		    g.add(l.get(i) - l.get(i - 1));
	    }
	    Collections.sort(g);
	    return(g);
	}

	String shortest() {List<Long> g = gaps(); return(g.isEmpty() ? "-" : span(g.get(0)));}
	String usual() {List<Long> g = gaps(); return(g.isEmpty() ? "-" : span(g.get(g.size() / 2)));}
    }

    /* A length of time in words: 45 s, 12 min, 3.5 h, 2.1 d. */
    static String span(long ms) {
	if(ms < 90000L) return(Math.round(ms / 1000.0) + " s");
	if(ms < 90 * 60000L) return(Math.round(ms / 60000.0) + " min");
	if(ms < 48 * 3600000L) return(String.format(Locale.ROOT, "%.1f h", ms / 3600000.0));
	return(String.format(Locale.ROOT, "%.1f d", ms / 86400000.0));
    }

    static class Data {
	final Map<String, Char> chars = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	final Map<String, Event> events = new HashMap<>();
	final Map<LocalDate, long[]> days = new TreeMap<>();	/* experience, learning points */
	final List<String[]> recent = new ArrayList<>();
	long exp = 0, lp = 0, online = 0;
	int count = 0;
	double perhour(long v) {return((online <= 0) ? Double.NaN : v / (online / 3600000.0));}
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
	/* time, character, kind, event, total, change */
	for(String[] r : History.read(ExpWatch.POINTS)) {
	    long t = num(r, 0);
	    if((t < from) || (t > to) || (r.length < 5) || !wanted(r[1], what))
		continue;
	    Char c = d.chars.computeIfAbsent(r[1], Char::new);
	    boolean lp = r[2].equals(ExpWatch.LP);
	    long ch = num(r, 5);
	    c.points = true;
	    if(lp) {
		c.totlp = num(r, 4);
	    } else {
		c.totexp = num(r, 4);
		if(c.firstexp < 0) {
		    c.firstexp = c.totexp - ch;
		    c.firstt = t;
		}
		c.lastt = t;
	    }
	    if(r[3].equals("login")) {
		if(ch > 0) {
		    if(lp) c.awaylp += ch; else c.awayexp += ch;
		}
	    } else if(ch > 0) {
		if(lp) c.lp += ch; else c.exp += ch;
		d.days.computeIfAbsent(Instant.ofEpochMilli(t).atZone(z).toLocalDate(), k -> new long[2])[lp ? 1 : 0] += ch;
	    } else if(ch < 0) {
		if(lp) c.spentlp -= ch; else c.spentexp -= ch;
	    }
	}
	/* time, character, resource, name, gain, score, how */
	for(String[] r : History.read(ExpWatch.FILE)) {
	    long t = num(r, 0);
	    if((t < from) || (t > to) || (r.length < 5) || !wanted(r[1], what))
		continue;
	    long g = Math.max(0, num(r, 4));
	    /* Early records of a repeated event hold its amount as the Lore entry's score, with no gain. */
	    if((g == 0) && (r.length > 6) && r[6].equals("points"))
		g = Math.max(0, num(r, 5));
	    Char c = d.chars.computeIfAbsent(r[1], Char::new);
	    c.lore += g; c.events++;
	    Event e = d.events.computeIfAbsent(r[3], Event::new);
	    e.exp += g; e.times++;
	    e.at.computeIfAbsent(r[1], k -> new ArrayList<>()).add(t);
	    d.count++;
	    if(!c.points)
		d.days.computeIfAbsent(Instant.ofEpochMilli(t).atZone(z).toLocalDate(), k -> new long[2])[0] += g;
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
	for(Char c : d.chars.values()) {
	    d.exp += c.exp();
	    d.lp += c.lp;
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

    private static String extra(long away, long spent, String how) {
	List<String> l = new ArrayList<>();
	if(away > 0) l.add("+" + n(away) + " between sessions");
	if(spent > 0) l.add(n(spent) + " " + how);
	return(l.isEmpty() ? "" : (" (" + String.join(", ", l) + ")"));
    }

    /* !exp events: every experience event with what it gives and the time between its repeats. */
    public static String events(String what, int days) {
	long to = System.currentTimeMillis(), from = to - days * 86400000L;
	Data d = data(what, from, to);
	String span = "last " + ((days == 1) ? "day" : (days + " days"));
	List<Event> ev = top(d);
	if(ev.isEmpty())
	    return("No experience events recorded in the " + span + ". Games record one whenever the experience points rise or a window telling of experience pops up.");
	StringBuilder b = new StringBuilder("✨ **Experience events**, " + span + " (gap: the time between one character getting the same event twice; the shortest seen is the most its cooldown can be)\n");
	for(Event e : ev) {
	    String ln = "• **" + e.name + "**: " + e.times + "×, " + n(e.exp) + " in all, " + n(Math.round(e.exp / (double)e.times)) + " each"
		+ (e.gaps().isEmpty() ? "" : (", shortest gap " + e.shortest() + ", usual " + e.usual())) + "\n";
	    if(b.length() + ln.length() > 1900) {
		b.append("…");
		break;
	    }
	    b.append(ln);
	}
	return(b.toString());
    }

    /* !exp: the text report. */
    public static String text(String what, int days) {
	long to = System.currentTimeMillis(), from = to - days * 86400000L;
	Data d = data(what, from, to);
	String span = "last " + ((days == 1) ? "day" : (days + " days"));
	if(d.chars.isEmpty())
	    return("No experience or learning points recorded in the " + span + (wanted("", what) ? "" : (" for \"" + what.trim() + "\""))
		   + ". Games record both totals at every login and logout and every change in between.");
	StringBuilder b = new StringBuilder();
	b.append("✨ **Experience and learning points**, ").append(span).append(", over ").append(hours(d.online)).append(" logged in: ")
	    .append(n(d.exp)).append(" experience (").append(rate(d.perhour(d.exp))).append("/h), ")
	    .append(n(d.lp)).append(" learning points (").append(rate(d.perhour(d.lp))).append("/h)\n");
	for(Char c : d.chars.values()) {
	    b.append("• **").append(c.name).append("**, ").append(hours(c.online)).append(" logged in\n");
	    b.append("　Experience: +").append(n(c.exp())).append(", ").append(rate(c.perhour(c.exp()))).append("/h")
		.append(extra(c.awayexp, c.spentexp, "used (curiosities finishing)")).append((c.totexp >= 0) ? (", now " + n(c.totexp)) : "")
		.append(c.points ? "" : " (from encounters only; no total recorded yet)").append("\n");
	    if(!c.outlook().isEmpty())
		b.append(c.outlook()).append("\n");
	    if(c.points)
		b.append("　Learning points: +").append(n(c.lp)).append(", ").append(rate(c.perhour(c.lp))).append("/h")
		    .append(extra(c.awaylp, c.spentlp, "spent")).append((c.totlp >= 0) ? (", now " + n(c.totlp)) : "").append("\n");
	}
	List<Event> ev = top(d);
	if(!ev.isEmpty()) {
	    b.append("Experience events (" + d.count + "), most from: ");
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
		long g = num(r, 4);
		if((g == 0) && (r.length > 6) && r[6].equals("points"))
		    g = num(r, 5);
		l.add(f.format(new Date(num(r, 0))) + " " + r[1] + " " + r[3] + " +" + n(g));
	    }
	    b.append(String.join("; ", l)).append("\n");
	}
	b.append("`!exp events` lists every event with the time between repeats; `!report exp` charts it per day.");
	String ret = b.toString();
	return((ret.length() > 1900) ? (ret.substring(0, 1900) + "…") : ret);
    }

    /* !report exp: experience and learning points per day, per character, and the encounters seen. */
    static BufferedImage chart(String what, long from, long to, String span) {
	Data d = data(what, from, to);
	if(d.chars.isEmpty())
	    throw(new IllegalArgumentException("Experience: nothing recorded in the " + span
					       + "; games record the totals at every login and logout and every change in between"));
	Reports.Series s = series("Experience gained per day", "Experience points", Reports.BLUE, d, 0);
	Reports.Series l = series("Learning points gained per day", "Learning points", Reports.AMBER, d, 1);
	ZoneId z = ZoneId.systemDefault();
	List<Event> ev = top(d);
	int crows = Math.min(d.chars.size(), 10), erows = Math.min(ev.size(), 12);
	int ph = 220, ch = 40 + 22 * (crows + 1), eh = ev.isEmpty() ? 0 : (40 + 22 * (erows + 1) + 10);
	int H = 16 + 80 + 2 * (ph + 10) + ch + 10 + eh + 8;
	BufferedImage img = new BufferedImage(Reports.W, H, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = Reports.start(img);
	int x = 18, w = Reports.W - 36, y = 16;
	Reports.header(g, "Experience and learning", span + "  ·  " + hours(d.online) + " logged in  ·  " + n(d.lp) + " learning points, " + rate(d.perhour(d.lp)) + " an hour",
		       n(d.exp), new Object[] {rate(d.perhour(d.exp)) + " experience an hour", Reports.UP}, x, y, w);
	y += 80;
	for(Reports.Series p : new Reports.Series[] {s, l}) {
	    int cy = CharCard.panel(g, p.ptitle, x, y, w, ph);
	    Reports.plot(g, p, x + 4, cy + 4, w - 8, ph - (cy - y) - 40, from, to, false);
	    Reports.legend(g, p.keys, x + 66, y + ph - 14);
	    y += ph + 10;
	}
	List<String[]> rows = new ArrayList<>();
	for(Char c : d.chars.values())
	    rows.add(new String[] {c.name, hours(c.online), n(c.exp()), rate(c.perhour(c.exp())), n(c.lp), rate(c.perhour(c.lp))});
	table(g, "Per character, gained while logged in", new String[] {"Character", "Logged in", "Experience", "Per hour", "Learning pts", "Per hour"}, rows, x, y, w, ch);
	y += ch + 10;
	if(!ev.isEmpty()) {
	    rows = new ArrayList<>();
	    for(Event e : ev)
		rows.add(new String[] {e.name, Integer.toString(e.times), n(e.exp), e.shortest(), e.usual()});
	    table(g, "Experience events (the window that popped up) and the time between repeats", new String[] {"Event", "Times", "Experience", "Shortest gap", "Usual gap"}, rows, x, y, w, eh - 10);
	}
	g.dispose();
	return(img);
    }

    private static Reports.Series series(String title, String key, Color col, Data d, int i) {
	Reports.Series s = new Reports.Series();
	s.name = key; s.pre = ""; s.dec = 0; s.bars = true; s.per = "";
	s.ptitle = title;
	s.keys.add(new Reports.Key(Reports.BAR, col, key));
	ZoneId z = ZoneId.systemDefault();
	for(Map.Entry<LocalDate, long[]> e : d.days.entrySet()) {
	    Reports.Pt p = new Reports.Pt(e.getKey().atTime(12, 0).atZone(z).toInstant().toEpochMilli());
	    p.v = e.getValue()[i];
	    s.pts.add(p);
	}
	return(s);
    }

    private static void table(Graphics2D g, String title, String[] cols, List<String[]> rows, int x, int y, int w, int h) {
	int sy = CharCard.panel(g, title, x, y, w, h);
	int[] cx = (cols.length == 6) ? new int[] {x + 14, x + 200, x + 300, x + 410, x + 510, x + 630} : new int[] {x + 14, x + 330, x + 400, x + 500, x + 610};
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
