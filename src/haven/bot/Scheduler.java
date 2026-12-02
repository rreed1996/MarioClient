package haven.bot;

import java.time.*;
import java.util.*;

/**
 * Runs jobs on a schedule while you are away. Saved per character in
 * ~/.haven-bot/schedule-CHR.txt, so the schedule survives restarts.
 *
 * A job is one or more bot steps run in order, separated by ";", e.g.
 *   harvest field=carrots storage=cellar ; sortq
 *
 * Schedule kinds:
 *   every N      every N minutes (from the last run's start)
 *   daily HH:MM  once a day at that local time
 *
 * If a bot is already running when a job comes due, the job waits and
 * starts as soon as the bot finishes. Each step has a time limit and the
 * manager's watchdog stops a step that stops doing anything, so a stuck
 * step can't block later jobs.
 *
 * File format: <id> <on|off> <every N|daily HH:MM> <lastrun-epoch-ms> <job...>
 */
public class Scheduler {
    public static class Entry {
	public final int id;
	public boolean enabled;
	public final String kind, spec, job;
	public long lastrun;

	Entry(int id, boolean enabled, String kind, String spec, long lastrun, String job) {
	    this.id = id; this.enabled = enabled; this.kind = kind; this.spec = spec;
	    this.lastrun = lastrun; this.job = job;
	}

	public boolean due(long now) {
	    if(!enabled)
		return(false);
	    if(kind.equals("every")) {
		long iv = Long.parseLong(spec) * 60000L;
		return(now - lastrun >= iv);
	    } else if(kind.equals("daily")) {
		LocalTime at = LocalTime.parse(spec);
		ZonedDateTime n = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault());
		ZonedDateTime today = n.with(at);
		ZonedDateTime last = Instant.ofEpochMilli(lastrun).atZone(ZoneId.systemDefault());
		return(!n.isBefore(today) && last.isBefore(today));
	    }
	    return(false);
	}

	public String describe() {
	    return(String.format("#%d %s %s %s: %s", id, enabled ? "on" : "off", kind, spec, job));
	}
    }

    private final String file;
    private final BotManager mgr;
    private final List<Entry> entries = new ArrayList<>();
    private final Deque<Entry> pending = new ArrayDeque<>();
    private int nextid = 1;
    private Thread thread;

    public Scheduler(String chrid, BotManager mgr) {
	this.file = "schedule-" + Store.safe(chrid) + ".txt";
	this.mgr = mgr;
	for(String ln : Store.read(file)) {
	    String[] p = ln.split(" ", 6);
	    try {
		Entry e = new Entry(Integer.parseInt(p[0]), p[1].equals("on"), p[2], p[3], Long.parseLong(p[4]), p[5]);
		entries.add(e);
		nextid = Math.max(nextid, e.id + 1);
	    } catch(RuntimeException ex) {
	    }
	}
    }

    private synchronized void save() {
	List<String> out = new ArrayList<>();
	for(Entry e : entries)
	    out.add(String.format("%d %s %s %s %d %s", e.id, e.enabled ? "on" : "off", e.kind, e.spec, e.lastrun, e.job));
	Store.write(file, out);
    }

    /** Parses "every 60 harvest ; store" or "daily 06:30 sortq". */
    public synchronized Entry add(String line) {
	String[] p = line.trim().split("\\s+", 3);
	if(p.length < 3)
	    throw(new IllegalArgumentException("Use: every MINUTES job  or  daily HH:MM job"));
	if(p[0].equals("every")) {
	    if(Long.parseLong(p[1]) < 1)
		throw(new IllegalArgumentException("Interval must be at least 1 minute"));
	} else if(p[0].equals("daily")) {
	    LocalTime.parse(p[1]);
	} else {
	    throw(new IllegalArgumentException("Schedule must start with \"every\" or \"daily\""));
	}
	mgr.parsejob(p[2]); /* validate bot names */
	/* lastrun = now for "every", so the first run is one interval away. */
	long last = p[0].equals("every") ? System.currentTimeMillis() : 0;
	Entry e = new Entry(nextid++, true, p[0], p[1], last, p[2]);
	entries.add(e);
	save();
	return(e);
    }

    public synchronized void remove(int id) {
	entries.removeIf(e -> e.id == id);
	pending.removeIf(e -> e.id == id);
	save();
    }

    public synchronized void toggle(int id) {
	for(Entry e : entries) {
	    if(e.id == id)
		e.enabled = !e.enabled;
	}
	save();
    }

    /** Runs an entry's job right now (or as soon as the current bot finishes). */
    public synchronized void runnow(int id) {
	for(Entry e : entries) {
	    if((e.id == id) && !pending.contains(e))
		pending.add(e);
	}
    }

    public synchronized List<Entry> entries() {
	return(new ArrayList<>(entries));
    }

    public synchronized void start() {
	if(thread != null)
	    return;
	thread = new haven.HackThread(this::loop, "Bot scheduler");
	thread.setDaemon(true);
	thread.start();
    }

    public synchronized void stop() {
	if(thread != null) {
	    thread.interrupt();
	    thread = null;
	}
    }

    private void loop() {
	try {
	    while(!Thread.currentThread().isInterrupted()) {
		Thread.sleep(10000);
		long now = System.currentTimeMillis();
		Entry next = null;
		synchronized(this) {
		    for(Entry e : entries) {
			if(e.due(now) && !pending.contains(e))
			    pending.add(e);
		    }
		    if(!mgr.running() && !pending.isEmpty())
			next = pending.poll();
		    if(next != null) {
			next.lastrun = now;
			save();
		    }
		}
		if(next != null) {
		    mgr.log("Scheduled job #" + next.id + ": " + next.job);
		    mgr.startjob(next.job);
		}
		mgr.watchdog();
	    }
	} catch(InterruptedException e) {
	}
    }
}
