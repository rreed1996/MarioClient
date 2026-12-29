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
    /* yield-N.req: the Scheduler asks run N, a long job, to make way for another job (BotContext.yieldpoint). */
    public static final String YIELDREQ = "yield.req";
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

    /*
     * Kinds of #information post. Each is written to info.txt as
     * "@kind:KIND text"; the Scheduler drops the kinds named in
     * postmute.txt (!mute KIND / !unmute KIND / !mutes) and posts the rest
     * without the tag.
     */
    public static final String[][] KINDS = {
	{"farm", "Bulk farm done"},
	{"ripe", "Field not ripe yet"},
	{"charts", "Quality harvest charts"},
	{"stone", "Stone dug"},
	{"clay", "Ball clay dug"},
	{"cellar", "Cellar digging"},
	{"boards", "Boards sawn"},
	{"blocks", "Blocks chopped"},
	{"branches", "Branches made"},
	{"feed", "Feeding"},
	{"manage", "Manage inventory"},
	{"herd", "Herd run"},
	{"herdwarn", "Herd problems (storage full, animal or carcass skipped)"},
	{"trees", "Tree farm run and survey"},
	{"forage", "Forage run (waypoints visited, dangerous animals seen)"},
	{"danger", "A job cancelled for a dangerous animal or a stranger"},
	{"orders", "Order done"},
	{"milk", "Milk left in the Drinking hubs after a refill"},
	{"recipes", "Recipes read and storage walked for ingredients"},
	{"liquids", "Liquid storage barrels filled"},
	{"honey", "Honey collected from the beehives"},
	{"press", "Grapes pressed into grape juice"},
	{"vinegar", "Vinegar poured into storage and juice set to age"},
	{"poultry", "Chicken and duck coops (eggs stored, birds swapped and processed)"},
	{"mill", "Flour carried to the granary and seed put into the mill"},
	{"pots", "Garden pots brought to the garden, shaped, and kilns lit"},
	{"lighting", "Braziers checked and refilled with coal"},
	{"tests", "Tests and setup tools (game check, self test, footprint, pathing, storage)"},
    };
    public static final String KIND = "@kind:", MUTE = "postmute.txt";

    /* One #information post of a kind: a title line and the lines under it (empty ones left out). */
    public static void post(String kind, List<String> lines) {
	List<String> l = new ArrayList<>();
	for(String s : lines) {
	    if((s != null) && !s.isEmpty())
		l.add(s);
	}
	if(!l.isEmpty())
	    append(INFO, KIND + kind + " " + String.join(NL, l));
    }

    public static void post(String kind, String... lines) {
	post(kind, Arrays.asList(lines));
    }

    /* Splits "@kind:KIND text" into {KIND, text}; an untagged line is {"", line}. */
    public static String[] kindof(String ln) {
	if(!ln.startsWith(KIND))
	    return(new String[] {"", ln});
	int sp = ln.indexOf(' ');
	if(sp < 0)
	    return(new String[] {ln.substring(KIND.length()), ""});
	return(new String[] {ln.substring(KIND.length(), sp), ln.substring(sp + 1)});
    }

    public static boolean iskind(String k) {
	for(String[] r : KINDS) {
	    if(r[0].equals(k))
		return(true);
	}
	return(false);
    }

    public static Set<String> mutes() {
	Set<String> ret = new LinkedHashSet<>();
	try {
	    Path f = Store.dir().resolve(MUTE);
	    if(Files.exists(f)) {
		for(String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
		    l = l.trim().toLowerCase();
		    if(!l.isEmpty() && !l.startsWith("#"))
			ret.add(l);
		}
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    public static void setmutes(Collection<String> m) throws java.io.IOException {
	StringBuilder buf = new StringBuilder("# #information post kinds not posted, one per line. Set with !mute / !unmute.\n");
	for(String s : m)
	    buf.append(s).append('\n');
	Files.createDirectories(Store.dir());
	Files.write(Store.dir().resolve(MUTE), buf.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static boolean muted(String kind) {
	return(!kind.isEmpty() && mutes().contains(kind.toLowerCase()));
    }

    /* "Title: the rest" as a post: emoji and bold title, the rest on line 2. */
    public static List<String> titled(String emoji, String s) {
	int c = s.indexOf(": ");
	if(c < 0)
	    return(Arrays.asList(emoji + " " + s));
	return(Arrays.asList(emoji + " **" + s.substring(0, c) + "**", s.substring(c + 2)));
    }

    /* "q20.0-q27.5" style ranges for posts: "20.0–27.5". */
    public static String range(double lo, double hi) {
	return(String.format(Locale.ROOT, "%.1f–%.1f", lo, hi));
    }

    /* "3 milked · 1 culled": the non-zero counts, or "" when all are zero. Pairs of (count, words). */
    public static String counts(Object... pairs) {
	List<String> l = new ArrayList<>();
	for(int i = 0; i + 1 < pairs.length; i += 2) {
	    int n = ((Number)pairs[i]).intValue();
	    if(n != 0)
		l.add(n + " " + pairs[i + 1]);
	}
	return(String.join(" · ", l));
    }

    /* An info.txt line asking the Scheduler to post a crop's quality and rolls charts: prefix crop|field. */
    public static final String CHARTS = "@harvestcharts ";

    public static void harvestcharts(String crop, String field) {
	append(INFO, CHARTS + crop.replace('|', ' ') + "|" + field.replace('|', ' '));
    }

    /*
     * Questions a run asks in Discord, in the folder questions: q-N.txt (the text), q-N.png (a picture,
     * optional), q-N.sent (posted by the Scheduler), q-N.ans ("yes" or "no", from !yes N / !no N).
     */
    public static final String QUESTIONS = "questions";

    /* Asks text in Discord, with the picture png if not null. Its number, or -1. */
    public static synchronized int ask(String text, Path png) {
	try {
	    Path d = Store.dir().resolve(QUESTIONS);
	    Files.createDirectories(d);
	    int n = 1;
	    while(Files.exists(d.resolve("q-" + n + ".txt")))
		n++;
	    if(png != null)
		Files.move(png, d.resolve("q-" + n + ".png"), StandardCopyOption.REPLACE_EXISTING);
	    Files.write(d.resolve("q-" + n + ".txt"), text.getBytes(StandardCharsets.UTF_8));
	    return(n);
	} catch(Exception e) {
	    return(-1);
	}
    }

    /* The answer to question n, "yes" or "no", or null while none came. */
    public static String answer(int n) {
	try {
	    Path a = Store.dir().resolve(QUESTIONS).resolve("q-" + n + ".ans");
	    return(Files.exists(a) ? new String(Files.readAllBytes(a), StandardCharsets.UTF_8).trim().toLowerCase() : null);
	} catch(Exception e) {
	    return(null);
	}
    }

    /* Deletes question n's files. */
    public static void forget(int n) {
	Path d = Store.dir().resolve(QUESTIONS);
	for(String ext : new String[] {".txt", ".png", ".sent", ".ans"}) {
	    try {
		Files.deleteIfExists(d.resolve("q-" + n + ext));
	    } catch(Exception e) {
	    }
	}
    }

    private static final Map<String, Long> lastalert = new HashMap<>();

    /* True if an alert with this key may go now (at most once per 30 minutes), and notes it. */
    private static boolean claim(String key) {
	synchronized(lastalert) {
	    Long l = lastalert.get(key);
	    if((l != null) && (System.currentTimeMillis() - l < 30 * 60 * 1000))
		return(false);
	    lastalert.put(key, System.currentTimeMillis());
	    return(true);
	}
    }

    /* Alert for the notifications channel. The same key at most once per 30 minutes. */
    public static void alert(String key, String fmt, Object... args) {
	if(!claim(key))
	    return;
	append(ALERTS, (args.length == 0) ? fmt : String.format(fmt, args));
    }

    /*
     * Pictures sent with alerts: alertpics/a-TIME.png, named at the end of
     * the alerts.txt line after PIC; the Scheduler posts the line with the
     * picture and deletes it.
     */
    public static final String PICS = "alertpics", PIC = " @pic:";

    /*
     * An alert with a picture of the game as it is now (a bot that gave up
     * or seems stuck), named for the character. The same key at most once
     * per 30 minutes. The picture is taken in the background.
     */
    public static void alertpic(String key, UI ui, String fmt, Object... args) {
	if(!claim(key))
	    return;
	String who = BotManager.logwho();
	String text = ((who != null) ? (who + ": ") : "") + ((args.length == 0) ? fmt : String.format(fmt, args));
	new HackThread(() -> {
		String name = null;
		try {
		    Path d = Store.dir().resolve(PICS);
		    Files.createDirectories(d);
		    String n = "a-" + System.currentTimeMillis();
		    Path tmp = d.resolve(n + ".tmp"), png = d.resolve(n + ".png");
		    AutoRun.grab(ui, tmp);
		    if(Files.exists(tmp)) {
			Files.move(tmp, png, StandardCopyOption.REPLACE_EXISTING);
			name = png.getFileName().toString();
		    }
		} catch(Exception e) {
		}
		append(ALERTS, text + ((name != null) ? (PIC + name) : ""));
	    }, "Alert picture").start();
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
	    /* Kept until a job is running: asked for while the game was still logging in, it counts once the job starts. */
	    if(!RUN.isEmpty() && m.running() && !m.yieldasked && Files.exists(dir.resolve(forrun(YIELDREQ, RUN)))) {
		Files.deleteIfExists(dir.resolve(forrun(YIELDREQ, RUN)));
		m.log("Asked by the Scheduler to step aside for another job");
		m.yieldasked = true;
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
		alertpic("stuck" + since, m.gui.ui, "A bot may be stuck: no progress for %d minutes (%s)", STUCKMS / 60000, (a == null) ? "?" : a);
	    }
	}
    }
}
