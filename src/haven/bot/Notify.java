package haven.bot;

import haven.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/*
 * Files shared with the Scheduler: info.txt and alerts.txt (epoch-ms TAB
 * text), shot.req (screenshot to shot.png), stop.req (stop the bot).
 */
public class Notify {
    public static final String INFO = "info.txt", ALERTS = "alerts.txt", SHOTREQ = "shot.req", SHOT = "shot.png", STOPREQ = "stop.req";
    /*
     * A scheduled run uses stop-N.req / shot-N.req / shot-N.png for schedule N
     * (mario.sched); a client started by hand uses the plain names.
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

    /* A number to follow over time, for the Information channel. */
    public static void info(String fmt, Object... args) {
	append(INFO, (args.length == 0) ? fmt : String.format(fmt, args));
    }

    /* Line break kept inside one info.txt line, turned back into a break when posted. */
    public static final String NL = "\\n";

    /* Several lines posted as one Information message. */
    public static void infoblock(List<String> lines) {
	append(INFO, String.join(NL, lines));
    }

    /* An info.txt line asking the Scheduler to post a crop's quality and rolls charts: prefix crop|field. */
    public static final String CHARTS = "@harvestcharts ";

    public static void harvestcharts(String crop, String field) {
	append(INFO, CHARTS + crop.replace('|', ' ') + "|" + field.replace('|', ' '));
    }

    private static final Map<String, Long> lastalert = new HashMap<>();

    /* Alert for the notifications channel. The same key at most once per 30 minutes. */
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

    /* From BotManager.tick: answers the Scheduler's requests and watches for a stuck bot. */
    /*
     * Heartbeat for !status: clients/alive-PID.txt (character, schedule id,
     * time) every 30 s, deleted on exit.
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
