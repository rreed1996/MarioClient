package haven.bot;

import haven.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * The client's side of the Discord channels (owner's Discord design): the
 * Scheduler, which holds the Discord connection, reads what the client
 * writes here and posts it, and asks the client for things through
 * request files, all in ~/.haven-bot:
 *  - info.txt: numbers to follow over long periods (Information channel),
 *    one "epoch-ms TAB text" line each; kept for good, for charts later;
 *  - alerts.txt: things that need the owner (a bot stuck, nothing to
 *    drink), same format (Scheduler notifications channel);
 *  - shot.req: the Scheduler wants a picture of the client now
 *    (written to shot.png);
 *  - stop.req: the Scheduler wants the running bot stopped.
 * Works whether the client was started by the Scheduler or by hand.
 */
public class Notify {
    public static final String INFO = "info.txt", ALERTS = "alerts.txt", SHOTREQ = "shot.req", SHOT = "shot.png", STOPREQ = "stop.req";
    /*
     * Several scheduled runs can go on at once (one per account, owner): each
     * answers only its own requests, stop-N.req / shot-N.req -> shot-N.png
     * for schedule N (mario.sched); a client started by hand answers the plain
     * names.
     */
    public static final String RUN = haven.Utils.getprop("mario.sched", "");

    public static String forrun(String file, String id) {
	if((id == null) || id.isEmpty())
	    return(file);
	int dot = file.lastIndexOf('.');
	return(file.substring(0, dot) + "-" + id + file.substring(dot));
    }
    /* No progress for this long while a bot runs: an alert. */
    public static final long STUCKMS = 10 * 60 * 1000;

    private static synchronized void append(String file, String text) {
	try {
	    Path f = Store.dir().resolve(file);
	    Files.createDirectories(f.getParent());
	    String ln = System.currentTimeMillis() + "\t" + text.replace('\n', ' ').replace('\t', ' ') + "\n";
	    Files.write(f, ln.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	} catch(Exception e) {
	}
    }

    /** A number to follow over time, for the Information channel. */
    public static void info(String fmt, Object... args) {
	append(INFO, (args.length == 0) ? fmt : String.format(fmt, args));
    }

    private static final Map<String, Long> lastalert = new HashMap<>();

    /** Something that needs the owner, for the notifications channel; the same key at most once per 30 minutes. */
    public static void alert(String key, String fmt, Object... args) {
	synchronized(lastalert) {
	    Long l = lastalert.get(key);
	    if((l != null) && (System.currentTimeMillis() - l < 30 * 60 * 1000))
		return;
	    lastalert.put(key, System.currentTimeMillis());
	}
	append(ALERTS, (args.length == 0) ? fmt : String.format(fmt, args));
    }

    private static double t = 0, at = 0;
    private static long stuckfor = -1;

    /** From BotManager.tick: answers the Scheduler's requests and watches for a stuck bot. */
    /*
     * Owner (2026-12-04): !status says which games are open. Each game
     * writes clients/alive-PID.txt (character, schedule id or "", time)
     * every 30 s and deletes it on exit; the Scheduler counts files
     * touched in the last 90 s.
     */
    public static final String CLIENTS = "clients";
    private static double beat = -1000;
    private static boolean hooked = false;

    private static void heartbeat(BotManager m) {
	if(t - beat < 30)
	    return;
	beat = t;
	try {
	    Path d = Store.dir().resolve(CLIENTS);
	    Files.createDirectories(d);
	    Path f = d.resolve("alive-" + ProcessHandle.current().pid() + ".txt");
	    String chr = (m.gui != null) ? m.gui.chrid : "";
	    Files.write(f, (chr + "\t" + RUN + "\t" + System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
	    if(!hooked) {
		hooked = true;
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {Files.deleteIfExists(f);} catch(Exception e) {}
		}, "Heartbeat off"));
	    }
	} catch(Exception e) {
	}
    }

    static void tick(BotManager m, double dt) {
	t += dt;
	if(t - at < 2)
	    return;
	at = t;
	Path dir = Store.dir();
	heartbeat(m);
	try {
	    if(Files.exists(dir.resolve(forrun(STOPREQ, RUN)))) {
		Files.deleteIfExists(dir.resolve(forrun(STOPREQ, RUN)));
		if(m.running()) {
		    m.log("Stopped from Discord");
		    m.stop();
		}
	    }
	    if(Files.exists(dir.resolve(forrun(SHOTREQ, RUN)))) {
		Files.deleteIfExists(dir.resolve(forrun(SHOTREQ, RUN)));
		Path png = dir.resolve(forrun(SHOT, RUN)), tmp = dir.resolve(forrun(SHOT, RUN) + ".tmp");
		UI ui = m.gui.ui;
		new HackThread(() -> {
			AutoRun.grab(ui, tmp);
			try {
			    Files.move(tmp, png, StandardCopyOption.REPLACE_EXISTING);
			} catch(Exception e) {
			}
		    }, "Discord screenshot").start();
	    }
	} catch(Exception e) {
	}
	/* Stuck: running, and the activity line hasn't changed for 10 minutes. */
	long since = m.activitysince();
	if(m.running() && (since > 0) && (System.currentTimeMillis() - since > STUCKMS)) {
	    if(stuckfor != since) {
		stuckfor = since;
		String a = m.activity();
		alert("stuck" + since, "A bot may be stuck: no progress for %d minutes (%s)", STUCKMS / 60000, (a == null) ? "?" : a);
	    }
	}
    }
}
