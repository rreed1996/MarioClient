package haven.sched;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;

/*
 * Scheduler data, in ~/.haven-bot/scheduler/:
 *   accounts.txt   name<TAB>login user<TAB>token (hex)<TAB>characters
 *   schedules.txt  id<TAB>on<TAB>account<TAB>character<TAB>when<TAB>job<TAB>last run<TAB>limit (min)<TAB>record
 *   history.txt    start<TAB>end<TAB>schedule id<TAB>account/character<TAB>OK|FAILED<TAB>message<TAB>run log file
 *   reports.txt    id<TAB>on<TAB>when<TAB>kind<TAB>what<TAB>days<TAB>channel<TAB>last made
 *   owned.txt      day<TAB>item resource<TAB>count
 *   settings.txt   key=value
 * When: daily HH:MM | days Mon,Wed HH:MM | every N (hours) | once YYYY-MM-DD HH:MM
 */
public class SchedData {
    public static Path dir() {
	Path d = Paths.get(System.getProperty("user.home"), ".haven-bot", "scheduler");
	try {
	    Files.createDirectories(d.resolve("runs"));
	} catch(IOException e) {
	}
	return(d);
    }

    public static class Account {
	public String name, user, token;
	public final List<String> chars = new ArrayList<>();
	public String toString() {return(name);}
    }

    public static class Schedule {
	public int id;
	public boolean on = true;
	public String account = "", chr = "", when = "daily 06:00", job = "";
	public long last = 0;
	public int limit = 120;
	/* Keep each run's full log and screenshot; failures are always kept. */
	public boolean record = true;
	/* Account busy: wait for that run (true) or skip to the next time. */
	public boolean waitbusy = true;
	/* One-time re-check, deleted once run. tag is e.g. "recheck:AREAID". */
	public boolean temp = false;
	public String tag = "";
	/* Order runs: the end of the order window (epoch ms), passed to the client; 0 for none. */
	public long until = 0;
	/*
	 * Other characters that run the same job at the same time ("Account/Character, ..."): when this
	 * schedule starts, each gets a one-time run of its own, and jobs that can be shared split the work.
	 */
	public String helpers = "";
	/*
	 * A default job (owner, 2026-12-28: landscaping or a scenario): what its character does whenever nothing
	 * else is going on with it; "when" isn't used. When a scheduled job of the character is coming up (setting
	 * asidelead, minutes), an order is to be run, or no run slot is free, the running game is asked to get clear
	 * (a landscaper dumps its soil, a scenario ends after its step) and ends; it starts again once the character
	 * is free. resume: not started again before this time (after an end that wasn't a step aside).
	 */
	public boolean longjob = false;
	public long resume = 0;
    }

    /* A schedule's helpers as account and character pairs. */
    public static List<String[]> helpers(String text) {
	List<String[]> ret = new ArrayList<>();
	for(String h : text.split(",")) {
	    h = h.trim();
	    if(h.isEmpty())
		continue;
	    int sl = h.indexOf('/');
	    ret.add((sl < 0) ? new String[] {h, ""} : new String[] {h.substring(0, sl).trim(), h.substring(sl + 1).trim()});
	}
	return(ret);
    }

    /* What is wrong with these helpers for a schedule of this account; empty if nothing. */
    public List<String> checkhelpers(String account, String text) {
	List<String> problems = new ArrayList<>();
	Set<String> accs = new HashSet<>();
	if(account != null)
	    accs.add(account);
	for(String[] h : helpers(text)) {
	    if(account(h[0]) == null)
		problems.add("give helpers as Account/Character (no account called " + h[0] + ")");
	    else if(h[1].isEmpty())
		problems.add("give each helper's character (" + h[0] + "/Character)");
	    else if(!accs.add(h[0]))
		problems.add("use another account for each helper (" + h[0] + " is in twice; one account plays one character at a time)");
	}
	return(problems);
    }

    /* An order: an item (or item group pattern) and how many to gather, or to fill its storage. */
    public static class Order {
	public int id;
	public String item = "", label = "";
	public int amount, got;
	public long placed;
	/* open, done or cancelled. */
	public String status = "open";
	/* The window (its key) in which a run came up short: not tried again in it. */
	public String shortwin = "";
	/* No amount: gathered until the Storage areas that take the item are full. */
	public boolean fill = false;
	/* Fill orders: how many more the storage takes, as last read by a run; -1 while not known. */
	public int space = -1;
	/* A fill order's count for its bot: more than any storage holds. */
	public static final int FILLCOUNT = 1000000;
	public int left() {return(fill ? FILLCOUNT : Math.max(0, amount - got));}
	/* "50 Any board" or "Any board until the storage is full". */
	public String title() {return(fill ? (label + " until the storage is full") : (amount + " " + label));}
	/* "35 of 50 gathered" or "35 gathered". */
	public String oftext() {return(fill ? (got + " gathered") : (got + " of " + amount + " gathered"));}
	/* "15 to go", "room for about 1200 more" or "room not read yet". */
	public String togotext() {
	    if(!fill)
		return(togo() + " to go");
	    return((space < 0) ? "room not read yet" : ("room for about " + space + " more"));
	}
	/* Cost so far, over all its runs: time in runs (ms) and what they used up (milk litres, logs...). */
	public long spent = 0;
	public final Map<String, Double> used = new TreeMap<>();

	/* Adds "logs=9 milk=12.40" (spaces or semicolons between) to into. */
	public static void parseused(String s, Map<String, Double> into) {
	    for(String kv : s.trim().split("[ ;]+")) {
		int i = kv.indexOf('=');
		if(i <= 0)
		    continue;
		try {
		    into.merge(kv.substring(0, i).trim(), Double.parseDouble(kv.substring(i + 1).trim()), Double::sum);
		} catch(NumberFormatException e) {
		}
	    }
	}

	public String usedtext() {
	    StringBuilder b = new StringBuilder();
	    for(Map.Entry<String, Double> e : used.entrySet())
		b.append((b.length() > 0) ? ";" : "").append(e.getKey()).append('=').append(String.format(Locale.ROOT, "%.2f", e.getValue()));
	    return(b.toString());
	}

	/* "74 min · 12.4 l milk · 9 logs", for the order-done post. */
	public String costshort() {
	    List<String> l = new ArrayList<>();
	    l.add(Math.round(spent / 60000.0) + " min");
	    if(used.getOrDefault("milk", 0.0) > 0)
		l.add(String.format(Locale.ROOT, "%.1f", used.get("milk")) + " l milk");
	    for(Map.Entry<String, Double> e : used.entrySet())
		if(!e.getKey().equals("milk")) l.add(Math.round(e.getValue()) + " " + e.getKey());
	    return(String.join(" · ", l));
	}

	/* "Total time spent collecting was 74 minutes | Total milk consumed was 12.4 liters | Total logs consumed was 9". */
	public String costtext() {
	    StringBuilder b = new StringBuilder();
	    b.append("Total time spent collecting was ").append(Math.round(spent / 60000.0)).append(" minutes");
	    b.append(" | Total milk consumed was ").append(String.format(Locale.ROOT, "%.1f", used.getOrDefault("milk", 0.0))).append(" liters");
	    for(Map.Entry<String, Double> e : used.entrySet()) {
		if(!e.getKey().equals("milk"))
		    b.append(" | Total ").append(e.getKey()).append(" consumed was ").append(Math.round(e.getValue()));
	    }
	    return(b.toString());
	}
	/* Stored so far by the run going on now (from its progress file), -1 when none; not saved. */
	public volatile int running = -1;
	/* "35 (+14 this run)" or "35". */
	public String gotext() {return(got + ((running > 0) ? (" (+" + running + " this run)") : ""));}
	/* Still to go, counting what the run going on has stored. */
	public int togo() {return(fill ? Math.max(0, space) : Math.max(0, left() - Math.max(0, running)));}
    }

    /* An order script: the bot job that gathers an item, and who runs it. */
    public static class Maker {
	public int id;
	public String item = "", label = "", account = "", chr = "", job = "";
	public boolean record = false;
    }

    /* When a character works on orders: days and a time span. Other schedules for it wait meanwhile. */
    public static class OrderWindow {
	public String account = "", chr = "", days = "daily", from = "18:00", to = "22:00";
    }

    public final List<Order> orders = new ArrayList<>();
    public final List<Maker> makers = new ArrayList<>();
    public final List<OrderWindow> windows = new ArrayList<>();

    /* A scheduled report. Shares the id series with run schedules. */
    public static class Report {
	public int id;
	public boolean on = true;
	public String when = "daily 20:00", kind = "quality", what = "all", channel = "info";
	public int days = 30;
	public long last = 0;
    }

    public final List<Account> accounts = new ArrayList<>();
    public final List<Report> reports = new ArrayList<>();
    public final List<Schedule> schedules = new ArrayList<>();
    public final Properties settings = new Properties();

    static List<String> read(String f) {
	try {
	    return(Files.readAllLines(dir().resolve(f)));
	} catch(IOException e) {
	    return(new ArrayList<>());
	}
    }

    static void write(String f, List<String> lines) {
	try {
	    Path p = dir().resolve(f), tmp = dir().resolve(f + ".tmp");
	    Files.write(tmp, lines);
	    Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	    e.printStackTrace();
	}
    }

    private static String clean(String s) {return((s == null) ? "" : s.replace('\t', ' ').replace('\n', ' ').trim());}

    public void load() {
	accounts.clear();
	for(String ln : read("accounts.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 3)
		continue;
	    Account a = new Account();
	    a.name = p[0]; a.user = p[1]; a.token = p[2];
	    if((p.length > 3) && !p[3].isEmpty())
		a.chars.addAll(Arrays.asList(p[3].split(",")));
	    accounts.add(a);
	}
	schedules.clear();
	for(String ln : read("schedules.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 7)
		continue;
	    try {
		Schedule s = new Schedule();
		s.id = Integer.parseInt(p[0]);
		s.on = p[1].equals("1");
		s.account = p[2]; s.chr = p[3]; s.when = p[4]; s.job = p[5];
		s.last = Long.parseLong(p[6]);
		if(p.length > 7)
		    s.limit = Integer.parseInt(p[7]);
		if(p.length > 8)
		    s.record = !p[8].equals("0");
		if(p.length > 9)
		    s.waitbusy = !p[9].equals("skip");
		if(p.length > 10)
		    s.tag = p[10];
		if(p.length > 11)
		    s.temp = p[11].equals("1");
		if(p.length > 12)
		    s.until = Long.parseLong(p[12]);
		if(p.length > 13)
		    s.helpers = p[13];
		if(p.length > 14)
		    s.longjob = p[14].equals("1");
		if(p.length > 15)
		    s.resume = Long.parseLong(p[15]);
		schedules.add(s);
	    } catch(RuntimeException e) {
	    }
	}
	reports.clear();
	for(String ln : read("reports.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 8)
		continue;
	    try {
		Report r = new Report();
		r.id = Integer.parseInt(p[0]);
		r.on = p[1].equals("1");
		r.when = p[2]; r.kind = p[3]; r.what = p[4];
		r.days = Integer.parseInt(p[5]);
		r.channel = p[6];
		r.last = Long.parseLong(p[7]);
		reports.add(r);
	    } catch(RuntimeException e) {
	    }
	}
	orders.clear();
	for(String ln : read("orders.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 8)
		continue;
	    try {
		Order o = new Order();
		o.id = Integer.parseInt(p[0]);
		o.item = p[1]; o.label = p[2];
		o.amount = Integer.parseInt(p[3]);
		o.got = Integer.parseInt(p[4]);
		o.placed = Long.parseLong(p[5]);
		o.status = p[6]; o.shortwin = p[7];
		if(p.length > 8)
		    o.spent = Long.parseLong(p[8]);
		if(p.length > 9)
		    Order.parseused(p[9], o.used);
		if((p.length > 10) && p[10].startsWith("fill:")) {
		    o.fill = true;
		    o.space = Integer.parseInt(p[10].substring(5));
		}
		orders.add(o);
	    } catch(RuntimeException e) {
	    }
	}
	makers.clear();
	for(String ln : read("makers.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 7)
		continue;
	    try {
		Maker m = new Maker();
		m.id = Integer.parseInt(p[0]);
		m.item = p[1]; m.label = p[2]; m.account = p[3]; m.chr = p[4]; m.job = p[5];
		m.record = p[6].equals("1");
		makers.add(m);
	    } catch(RuntimeException e) {
	    }
	}
	windows.clear();
	for(String ln : read("orderwin.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 5)
		continue;
	    OrderWindow w = new OrderWindow();
	    w.account = p[0]; w.chr = p[1]; w.days = p[2]; w.from = p[3]; w.to = p[4];
	    windows.add(w);
	}
	settings.clear();
	try(Reader r = Files.newBufferedReader(dir().resolve("settings.txt"))) {
	    settings.load(r);
	} catch(IOException e) {
	}
    }

    public synchronized void save() {
	List<String> out = new ArrayList<>();
	for(Account a : accounts)
	    out.add(String.join("\t", clean(a.name), clean(a.user), clean(a.token), clean(String.join(",", a.chars))));
	write("accounts.txt", out);
	out = new ArrayList<>();
	for(Schedule s : schedules)
	    out.add(String.join("\t", Integer.toString(s.id), s.on ? "1" : "0", clean(s.account), clean(s.chr), clean(s.when), clean(s.job),
				Long.toString(s.last), Integer.toString(s.limit), s.record ? "1" : "0", s.waitbusy ? "wait" : "skip", clean(s.tag), s.temp ? "1" : "0",
				Long.toString(s.until), clean(s.helpers), s.longjob ? "1" : "0", Long.toString(s.resume)));
	write("schedules.txt", out);
	out = new ArrayList<>();
	for(Order o : orders)
	    out.add(String.join("\t", Integer.toString(o.id), clean(o.item), clean(o.label), Integer.toString(o.amount), Integer.toString(o.got),
				Long.toString(o.placed), clean(o.status), clean(o.shortwin), Long.toString(o.spent), clean(o.usedtext()), o.fill ? ("fill:" + o.space) : ""));
	write("orders.txt", out);
	out = new ArrayList<>();
	for(Maker m : makers)
	    out.add(String.join("\t", Integer.toString(m.id), clean(m.item), clean(m.label), clean(m.account), clean(m.chr), clean(m.job), m.record ? "1" : "0"));
	write("makers.txt", out);
	out = new ArrayList<>();
	for(OrderWindow w : windows)
	    out.add(String.join("\t", clean(w.account), clean(w.chr), clean(w.days), clean(w.from), clean(w.to)));
	write("orderwin.txt", out);
	out = new ArrayList<>();
	for(Report r : reports)
	    out.add(String.join("\t", Integer.toString(r.id), r.on ? "1" : "0", clean(r.when), clean(r.kind), clean(r.what), Integer.toString(r.days),
				clean(r.channel), Long.toString(r.last)));
	write("reports.txt", out);
	try(Writer w = Files.newBufferedWriter(dir().resolve("settings.txt"))) {
	    settings.store(w, "MarioClient Scheduler");
	} catch(IOException e) {
	}
    }

    /* Most runs at once. Setting "maxruns", default 2. */
    public int maxruns() {
	try {
	    return(Math.max(1, Integer.parseInt(settings.getProperty("maxruns", "2").trim())));
	} catch(NumberFormatException e) {
	    return(2);
	}
    }

    public Account account(String name) {
	for(Account a : accounts) {
	    if(a.name.equals(name))
		return(a);
	}
	return(null);
    }

    public int newid() {
	int id = 1;
	for(Schedule s : schedules)
	    id = Math.max(id, s.id + 1);
	for(Report r : reports)
	    id = Math.max(id, r.id + 1);
	return(id);
    }

    public int neworderid() {
	int id = 1;
	for(Order o : orders)
	    id = Math.max(id, o.id + 1);
	return(id);
    }

    /* A new open order, saved. */
    public synchronized Order addorder(String item, String label, int amount) {
	Order o = new Order();
	o.id = neworderid();
	o.item = item;
	o.label = label;
	o.amount = amount;
	o.placed = System.currentTimeMillis();
	orders.add(o);
	save();
	return(o);
    }

    /* A new order to fill the item's storage, saved. */
    public synchronized Order addfill(String item, String label) {
	Order o = addorder(item, label, 0);
	o.fill = true;
	save();
	return(o);
    }

    /* The open order to fill the item's storage, or null. */
    public synchronized Order fillorder(String item) {
	for(Order o : orders)
	    if(o.status.equals("open") && o.fill && o.item.equalsIgnoreCase(item)) return(o);
	return(null);
    }

    /* Can this job's bot go on until the storage is full? */
    public static boolean canfill(String job) {
	return(job.trim().matches("(?s)(boards|blocks|branches|stone|clay)(\\s.*)?"));
    }

    /* Cancels open order id; what was gathered stays on it. */
    public synchronized Order cancelorder(int id) {
	Order o = order(id);
	if((o == null) || !o.status.equals("open"))
	    throw(new IllegalArgumentException("No open order #" + id));
	o.status = "cancelled";
	save();
	return(o);
    }

    public synchronized void clearorders() {
	orders.removeIf(o -> !o.status.equals("open"));
	save();
    }

    public int newmakerid() {
	int id = 1;
	for(Maker m : makers)
	    id = Math.max(id, m.id + 1);
	return(id);
    }

    public Order order(int id) {
	for(Order o : orders)
	    if(o.id == id) return(o);
	return(null);
    }

    /* The order script for an item: the same pattern, or a group that takes it. */
    public Maker makerfor(String item) {
	for(Maker m : makers)
	    if(m.item.equalsIgnoreCase(item)) return(m);
	for(Maker m : makers)
	    if(!m.item.isEmpty() && haven.bot.Areas.matchpat(m.item, item)) return(m);
	/* A group typed without its folder ("/board-", from Discord). */
	for(Maker m : makers)
	    if(item.startsWith("/") && m.item.toLowerCase().endsWith(item.toLowerCase())) return(m);
	return(null);
    }

    /* The job with count=N set (added if missing). */
    public static String withcount(String job, int n) {
	if(job.matches("(?s).*\\bcount=\\S*.*"))
	    return(job.replaceFirst("\\bcount=\\S*", "count=" + n));
	return(job.trim() + " count=" + n);
    }

    /*
     * Order windows. A window "from" later than "to" runs past midnight. Its key
     * is the date it started on, so a short order waits for the next one.
     */
    private static Set<DayOfWeek> days(String spec) {
	Set<DayOfWeek> ds = new HashSet<>();
	String s = spec.trim().toLowerCase();
	if(s.isEmpty() || s.equals("daily")) {
	    ds.addAll(Arrays.asList(DayOfWeek.values()));
	    return(ds);
	}
	for(String d : s.split("[, ]+")) {
	    int i = Arrays.asList(DAYS).indexOf(d.length() >= 3 ? d.substring(0, 3) : d);
	    if(i < 0)
		throw(new IllegalArgumentException("unknown day: " + d + " (use daily, or Mon,Tue,Wed,Thu,Fri,Sat,Sun)"));
	    ds.add(DayOfWeek.of(i + 1));
	}
	return(ds);
    }

    /* Checks a window; null if fine, else what is wrong. */
    public static String checkwindow(OrderWindow w) {
	try {
	    days(w.days);
	    time(w.from);
	    time(w.to);
	    if(time(w.from).equals(time(w.to)))
		return("the window starts and ends at the same time");
	    return(null);
	} catch(RuntimeException e) {
	    return(e.getMessage());
	}
    }

    /* {start, end} in epoch ms of w's window going on at time t, or null if none is. */
    public static long[] windowat(OrderWindow w, long t) {
	try {
	    ZoneId z = ZoneId.systemDefault();
	    Set<DayOfWeek> ds = days(w.days);
	    LocalTime f = time(w.from), to = time(w.to);
	    LocalDateTime at = LocalDateTime.ofInstant(Instant.ofEpochMilli(t), z);
	    /* Started today, or (past midnight) yesterday. */
	    for(int back = 0; back <= 1; back++) {
		LocalDate d = at.toLocalDate().minusDays(back);
		if(!ds.contains(d.getDayOfWeek()))
		    continue;
		LocalDateTime s = d.atTime(f), e = to.isAfter(f) ? d.atTime(to) : d.plusDays(1).atTime(to);
		if(!at.isBefore(s) && at.isBefore(e))
		    return(new long[] {s.atZone(z).toInstant().toEpochMilli(), e.atZone(z).toInstant().toEpochMilli()});
	    }
	} catch(RuntimeException e) {
	}
	return(null);
    }

    /* The order window of this character going on at time t, or null. */
    public OrderWindow windowof(String account, String chr, long t) {
	for(OrderWindow w : windows) {
	    if(w.account.equals(account) && w.chr.equalsIgnoreCase(chr) && (windowat(w, t) != null))
		return(w);
	}
	return(null);
    }

    public static void history(long start, long end, Schedule s, boolean ok, String msg, String file) {
	try {
	    String ln = String.join("\t", Long.toString(start), Long.toString(end), Integer.toString(s.id),
				    clean(s.account + " / " + s.chr), ok ? "OK" : "FAILED", clean(msg), clean(file)) + "\n";
	    Files.write(dir().resolve("history.txt"), ln.getBytes("UTF-8"), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	} catch(IOException e) {
	}
    }

    public static List<String[]> history() {
	List<String[]> ret = new ArrayList<>();
	for(String ln : read("history.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p.length >= 6)
		ret.add(p);
	}
	Collections.reverse(ret);
	return(ret);
    }

    /* When */

    private static final String[] DAYS = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};

    /* Checks a "when" text; null if fine, else what is wrong. */
    public static String checkwhen(String when) {
	try {
	    next(when, 0, System.currentTimeMillis());
	    return(null);
	} catch(RuntimeException e) {
	    return(e.getMessage());
	}
    }

    private static LocalTime time(String s) {
	try {
	    return(LocalTime.parse(s.length() == 4 ? "0" + s : s));
	} catch(DateTimeParseException e) {
	    throw(new IllegalArgumentException("time should be HH:MM, e.g. 06:30"));
	}
    }

    /* Minutes between a schedule's next two runs, 0 if it runs once. */
    public static long everymin(String when) {
	try {
	    long now = System.currentTimeMillis();
	    long a = next(when, now, now), b = (a == Long.MAX_VALUE) ? a : next(when, a, a);
	    return((b == Long.MAX_VALUE) ? 0 : Math.round((b - a) / 60000.0));
	} catch(RuntimeException e) {
	    return(0);
	}
    }

    /*
     * When a schedule is next due, in epoch ms, given its last run; Long.MAX_VALUE
     * if never again (a past "once" that already ran).
     */
    public static long next(String when, long last, long now) {
	String[] w = when.trim().split("\\s+");
	ZoneId z = ZoneId.systemDefault();
	switch(w[0].toLowerCase()) {
	case "daily": {
	    if(w.length < 2)
		throw(new IllegalArgumentException("daily needs a time: daily 06:30"));
	    LocalTime t = time(w[1]);
	    LocalDateTime from = LocalDateTime.ofInstant(Instant.ofEpochMilli(Math.max(last + 60000, 0)), z);
	    LocalDateTime cand = from.toLocalDate().atTime(t);
	    if(cand.isBefore(from))
		cand = cand.plusDays(1);
	    return(cand.atZone(z).toInstant().toEpochMilli());
	}
	case "days": {
	    if(w.length < 3)
		throw(new IllegalArgumentException("days needs days and a time: days Mon,Wed 06:30"));
	    Set<DayOfWeek> ds = new HashSet<>();
	    for(String d : w[1].toLowerCase().split(",")) {
		int i = Arrays.asList(DAYS).indexOf(d.length() >= 3 ? d.substring(0, 3) : d);
		if(i < 0)
		    throw(new IllegalArgumentException("unknown day: " + d + " (use Mon,Tue,Wed,Thu,Fri,Sat,Sun)"));
		ds.add(DayOfWeek.of(i + 1));
	    }
	    LocalTime t = time(w[2]);
	    LocalDateTime from = LocalDateTime.ofInstant(Instant.ofEpochMilli(Math.max(last + 60000, 0)), z);
	    LocalDateTime cand = from.toLocalDate().atTime(t);
	    for(int i = 0; i < 8; i++) {
		if(!cand.isBefore(from) && ds.contains(cand.getDayOfWeek()))
		    return(cand.atZone(z).toInstant().toEpochMilli());
		cand = cand.plusDays(1);
	    }
	    throw(new IllegalArgumentException("no day given"));
	}
	case "every": {
	    double h;
	    try {
		h = Double.parseDouble(w[1]);
	    } catch(RuntimeException e) {
		throw(new IllegalArgumentException("every needs hours: every 3"));
	    }
	    if(h <= 0)
		throw(new IllegalArgumentException("every needs a positive number of hours"));
	    return((last <= 0) ? now : last + (long)(h * 3600000));
	}
	case "once": {
	    if(w.length < 3)
		throw(new IllegalArgumentException("once needs a date and time: once 2026-12-24 06:30"));
	    LocalDateTime at;
	    try {
		at = LocalDate.parse(w[1]).atTime(time(w[2]));
	    } catch(DateTimeParseException e) {
		throw(new IllegalArgumentException("date should be YYYY-MM-DD"));
	    }
	    long t = at.atZone(z).toInstant().toEpochMilli();
	    return((last >= t) ? Long.MAX_VALUE : t);
	}
	default:
	    throw(new IllegalArgumentException("start with daily, days, every or once"));
	}
    }
}
