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
    }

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
				Long.toString(s.last), Integer.toString(s.limit), s.record ? "1" : "0", s.waitbusy ? "wait" : "skip", clean(s.tag), s.temp ? "1" : "0"));
	write("schedules.txt", out);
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
