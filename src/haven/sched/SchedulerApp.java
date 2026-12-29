package haven.sched;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;
import haven.bot.*;

/*
 * Scheduler main window and loop. Run with Scheduler.bat or
 *   java -cp bin\hafen.jar haven.sched.SchedulerApp
 */
public class SchedulerApp extends JFrame {
    private final SchedData data = new SchedData();
    private final SchedTable stable = new SchedTable();
    private final DefaultListModel<SchedData.Account> amodel = new DefaultListModel<>();
    private final DefaultTableModel hmodel = new DefaultTableModel(new String[] {"Started", "Took", "Schedule", "Account / character", "Result", "Message"}, 0) {
	    public boolean isCellEditable(int r, int c) {return(false);}
	};
    private final List<String> hfiles = new ArrayList<>();
    private final JLabel status = new JLabel(" ");
    /* Runs in progress by schedule id. One per account, at most data.maxruns(). */
    private final Map<Integer, SchedData.Schedule> runs = new java.util.concurrent.ConcurrentHashMap<>();
    final DiscordHub hub;
    final PhoneRemote phone;
    private final ScenarioTab scentab;

    /* Scenarios changed from the phone: refresh their tab. */
    void scenarioschanged() {SwingUtilities.invokeLater(scentab::again);}
    final ServerStatus server = new ServerStatus();

    /* Setting "holddown" (on unless "off"): nothing starts while the game server is down. */
    boolean held(SchedData.Schedule s) {
	return(!"off".equals(data.settings.getProperty("holddown", "on").trim()) && ServerStatus.isdown(server.state(serverof(s))));
    }

    /* The server a schedule's character is on; the main one until the character list has said. */
    String serverof(SchedData.Schedule s) {
	SchedData.Account a = data.account(s.account);
	return(ServerStatus.server((a == null) ? "" : CharWorlds.of(a.user, s.chr)));
    }

    /* "World 16 is down" */
    private String downtext(SchedData.Schedule s) {
	String srv = serverof(s);
	return(ServerStatus.worldname(srv) + " is " + ServerStatus.text(server.state(srv)));
    }

    /* The schedules that are due and wait for the server to be back. */
    volatile List<Integer> waiting = Collections.emptyList();

    /* The runs going on now. */
    List<SchedData.Schedule> runs() {return(new ArrayList<>(runs.values()));}

    boolean isrunning(SchedData.Schedule s) {return(runs.containsKey(s.id));}

    /* The run going on with this account, or null. */
    SchedData.Schedule runningon(String account) {
	for(SchedData.Schedule r : runs.values()) {
	    if(r.account.equals(account))
		return(r);
	}
	return(null);
    }

    /* The run going on with an account that logs in as this user name, or null. */
    SchedData.Schedule runninguser(String user) {
	for(SchedData.Schedule r : runs.values()) {
	    SchedData.Account a = data.account(r.account);
	    if((a != null) && a.user.equalsIgnoreCase(user))
		return(r);
	}
	return(null);
    }

    /* Why s can't start now, or null if it can. */
    synchronized String cantstart(SchedData.Schedule s) {
	if(runs.containsKey(s.id))
	    return("#" + s.id + " is running already");
	if(syncing)
	    return("the shared setup is syncing; try again in a moment");
	if(held(s))
	    return("its game server isn't up (" + downtext(s) + ")");
	SchedData.Schedule b = runningon(s.account);
	if(b != null)
	    return("account " + s.account + " is busy with #" + b.id);
	if(runs.size() >= data.maxruns())
	    return(runs.size() + " runs are going on (most at once: " + data.maxruns() + ", Settings)");
	return(null);
    }

    /*
     * Long jobs (Schedule.longjob) asked to step aside, by run: what they make way for. The game gets
     * yield-N.req (Notify), ends at its next stopping point, and the schedule starts again once nothing
     * else is due for its account and a slot is free.
     */
    private final Map<Integer, String> aside = new java.util.concurrent.ConcurrentHashMap<>();

    private void askaside(SchedData.Schedule lng, String forwhat) {
	if(aside.putIfAbsent(lng.id, forwhat) != null)
	    return;
	try {
	    java.nio.file.Files.write(haven.bot.Store.dir().resolve(haven.bot.Notify.forrun(haven.bot.Notify.YIELDREQ, Integer.toString(lng.id))), new byte[0]);
	} catch(java.io.IOException e) {
	    aside.remove(lng.id);
	    return;
	}
	hub.servernote(String.format("⏸ #%d: %s (%s / %s) is asked to get clear for %s.", lng.id, lng.job, lng.account, lng.chr, forwhat));
    }

    /* The long job to end for a run that has no slot: the one started last that isn't stepping aside already. */
    private SchedData.Schedule asidefor() {
	SchedData.Schedule best = null;
	for(SchedData.Schedule r : runs.values()) {
	    if(r.longjob && !aside.containsKey(r.id) && ((best == null) || (r.last > best.last)))
		best = r;
	}
	return(best);
    }

    private static String named(SchedData.Schedule s) {
	return(String.format("#%d: %s (%s / %s)", s.id, s.job, s.account, s.chr));
    }

    /* Starts s now on a thread of its own if it can; null, or why not. */
    synchronized String start(SchedData.Schedule s) {
	String why = cantstart(s);
	if(why != null)
	    return(why);
	runs.put(s.id, s);
	new Thread(() -> runone(s), "Run #" + s.id).start();
	return(null);
    }


    /* Sync now: the shared setup's sync, asked for in the window or on the phone. */
    volatile boolean syncing = false, syncwait = false;
    volatile String syncsaid = "";
    volatile long syncedat = 0;

    boolean gamesopen() {
	if(!runs.isEmpty())
	    return(true);
	for(DiscordHub.Game g : DiscordHub.gamelist()) {
	    if(ProcessHandle.of(g.pid).map(ProcessHandle::isAlive).orElse(false))
		return(true);
	}
	return(false);
    }

    static boolean cansync() {
	java.util.Properties p = Sync.settings();
	return(!p.getProperty("url", "").trim().isEmpty() && !p.getProperty("secret", "").trim().isEmpty());
    }

    /*
     * Gets the other computers' changes and sends this one's; returns what came of it. An open game
     * holds the files in memory and would save its old copy over what was fetched, so then it waits.
     */
    String sync() {
	if(!cansync())
	    throw(new IllegalStateException("The shared setup isn't set up on this computer (game: Custom settings > Shared setup)"));
	synchronized(this) {
	    if(syncing)
		return("Syncing already");
	    /* Open games share the files and the sync state under a lock, and read again what changes. */
	    syncing = true;
	    syncwait = false;
	}
	String st;
	try {
	    st = Sync.pull();
	    Sync.reread();
	    syncsaid = st;
	    if(!st.startsWith("offline"))
		syncedat = System.currentTimeMillis();
	} finally {
	    syncing = false;
	}
	scenarioschanged();
	changed();
	if(st.startsWith("offline"))
	    throw(new IllegalStateException("Not synced: " + st));
	return("Synced with the shared setup");
    }

    /* Live sync: when the shared setup was last checked, for the window and the phone. */
    private void syncdue() {
	if(Sync.live() && (Sync.checkedat() > 0)) {
	    syncedat = Sync.checkedat();
	    syncsaid = Sync.status();
	}
    }

    /* Schedules changed from elsewhere (Discord): refresh the window. */
    void changed() {SwingUtilities.invokeLater(this::refresh);}
    private static final SimpleDateFormat DF = new SimpleDateFormat("EEE d MMM HH:mm");

    public static void main(String[] args) {
	/* javaw has no console: errors go to scheduler-err.txt, so a Scheduler that ends at once can be traced. */
	try {
	    Files.createDirectories(SchedData.dir());
	    java.io.PrintStream err = new java.io.PrintStream(new java.io.FileOutputStream(SchedData.dir().resolve("scheduler-err.txt").toFile()), true, "UTF-8");
	    System.setErr(err);
	    System.setOut(err);
	    Thread.setDefaultUncaughtExceptionHandler((t, e) -> {e.printStackTrace(err);});
	} catch(Exception e) {
	}
	try {
	    SteelLaf.install();	/* the client's steel look */
	} catch(Exception e) {
	}
	boolean min = Arrays.asList(args).contains("--minimized");
	/* One Scheduler at a time: a second one would start every run twice. */
	if(!Autostart.lock(30)) {
	    if(!min)
		JOptionPane.showMessageDialog(null, "The Scheduler is already running (its icon is in the system tray).");
	    System.exit(0);
	}
	/* Areas, scenarios and lists changed on another computer, before the lists are read. */
	System.out.println("Shared setup: " + haven.bot.Sync.pull());
	SwingUtilities.invokeLater(() -> {
		SchedulerApp app = new SchedulerApp();
		app.setVisible(!min || !SystemTray.isSupported());
	    });
    }

    private static Image icon(int s) {
	try {
	    return(haven.HudIcons.get("bot-running", s));
	} catch(Throwable t) {
	    return(new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB));
	}
    }

    public SchedulerApp() {
	super("MarioClient Scheduler");
	data.load();
	Autostart.apply(data);
	hub = new DiscordHub(this, data);
	phone = new PhoneRemote(this, data, hub);
	/* Live sync: what other computers changed shows without Sync now. */
	Sync.onchange(file -> {
		if(file.equals("scenarios.txt"))
		    scenarioschanged();
		changed();
	    });
	setIconImage(icon(32));
	JTabbedPane tabs = new JTabbedPane();
	tabs.add("Schedules", schedtab());
	/* Make and change scenarios here too, steps with the schedule form. */
	tabs.add("Scenarios", scentab = new ScenarioTab());
	/* Charts and reports for #information, scheduled here. */
	tabs.add("Reports", reporttab = new ReportTab(this, data, hub));
	/* Orders: an item and an amount, gathered by order scripts in each character's order window. */
	tabs.add("Orders", ordertab = new OrderTab(this, data));
	tabs.add("Accounts", accttab());
	tabs.add("History", histtab());
	tabs.add("Characters", LedgerTabs.characters());
	tabs.add("Areas", LedgerTabs.areas(this));
	tabs.add("Items", LedgerTabs.items());
	tabs.add("Cookbook", cooktab());
	tabs.add("Recipes", recipetab());
	tabs.add("Discord", discordtab());
	tabs.add("Settings", settab());
	/* A riveted steel frame around everything, as the client's windows. */
	JPanel root = new JPanel(new BorderLayout());
	root.setBorder(new javax.swing.border.CompoundBorder(new SteelLaf.Riveted(0), BorderFactory.createEmptyBorder(14, 16, 6, 16)));
	/* A Launch button at the top right, on the tab row. */
	JButton launch = button("Launch game", () -> {
		String err = Launcher.play(data);
		if(err != null)
		    JOptionPane.showMessageDialog(this, "Couldn't launch the game: " + err);
		else
		    status.setText("Game started.");
	    });
	launch.setToolTipText("Start MarioClient to play (the latest build)");
	launch.setMargin(new Insets(1, 10, 1, 10));
	/* Its own row above the tabs, so it never covers them, whatever the width. */
	JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
	bar.setOpaque(false);
	JButton sync = button("Sync now", () -> {
		status.setText("Syncing...");
		new Thread(() -> {
			String r;
			try {
			    r = sync();
			} catch(RuntimeException e) {
			    r = e.getMessage();
			}
			String fr = r;
			SwingUtilities.invokeLater(() -> status.setText(fr + "."));
		    }, "Sync now").start();
	    });
	sync.setToolTipText("Get the areas, scenarios and lists changed on the other computers, and send this one's");
	sync.setMargin(new Insets(1, 10, 1, 10));
	bar.add(sync);
	bar.add(Box.createHorizontalStrut(6));
	bar.add(launch);
	JPanel top = new JPanel(new BorderLayout(0, 4));
	top.setOpaque(false);
	top.add(bar, BorderLayout.NORTH);
	top.add(tabs, BorderLayout.CENTER);
	root.add(top, BorderLayout.CENTER);
	setContentPane(root);
	status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
	status.setForeground(SteelLaf.TEXTDIM);
	getContentPane().add(status, BorderLayout.SOUTH);
	setLocationByPlatform(true);
	Sizes.fit(this, 980, 560);
	tray();
	refresh();
	hub.restart();
	server.start();
	phone.start();
	Thread t = new Thread(this::loop, "Scheduler");
	t.setDaemon(true);
	t.start();
	new javax.swing.Timer(15000, e -> {stable.fire(); updstatus(); orderrequests();}).start();
    }

    /*
     * Orders the bots ask for (Paving.ORDERREQ: item TAB amount TAB why). An open order for the item is
     * raised to cover the amount instead of a second one being placed.
     */
    private void orderrequests() {
	Path f = Store.dir().resolve(Paving.ORDERREQ), tk = Store.dir().resolve(Paving.ORDERREQ + ".taking");
	List<String> lines;
	try {
	    if(!Files.exists(f))
		return;
	    Files.move(f, tk, StandardCopyOption.REPLACE_EXISTING);
	    lines = Files.readAllLines(tk, java.nio.charset.StandardCharsets.UTF_8);
	    Files.deleteIfExists(tk);
	} catch(java.io.IOException e) {
	    return;
	}
	for(String ln : lines) {
	    String[] p = ln.split("\t", -1);
	    if(p.length < 2)
		continue;
	    int amt;
	    try {
		amt = Integer.parseInt(p[1].trim());
	    } catch(NumberFormatException e) {
		continue;
	    }
	    if(amt <= 0)
		continue;
	    String item = p[0].trim(), why = (p.length > 2) ? p[2].trim() : "";
	    String note;
	    synchronized(data) {
		SchedData.Order o = null;
		for(SchedData.Order x : data.orders) {
		    if(x.status.equals("open") && !x.fill && x.item.equals(item))
			o = x;
		}
		if(o != null) {
		    if(o.left() >= amt)
			continue;
		    o.amount = o.got + amt;
		    note = String.format("Order #%d raised to %d %s (%s ran short)", o.id, o.amount, o.label, why);
		} else {
		    o = data.addorder(item, LedgerTabs.itemname(item), amt);
		    SchedData.Maker m = data.makerfor(item);
		    note = String.format("Order #%d placed: %d %s (%s ran short). %s", o.id, amt, o.label, why,
					 (m == null) ? "No order script makes it yet (Orders tab): it waits." : ("Made by " + m.account + " / " + m.chr + " in its order window."));
		}
		data.save();
	    }
	    hub.ordernote(note);
	    changed();
	}
    }

    /* Running */

    private static long nextof(SchedData.Schedule s) {
	try {
	    return(SchedData.next(s.when, s.last, System.currentTimeMillis()));
	} catch(RuntimeException e) {
	    return(Long.MAX_VALUE);
	}
    }

    /*
     * Every 20 seconds: a due schedule starts if its account and a slot are
     * free. Busy account: wait, or skip to the next time. Nothing starts while
     * an update is pending.
     */
    private void loop() {
	while(true) {
	    try {
		Thread.sleep(20000);
		rechecks();
		reportsdue();
		syncdue();
		if(hub.updating()) {
		    /* The update waits for the runs to end: default jobs would never end by themselves. */
		    for(SchedData.Schedule r : runs())
			if(r.longjob)
			    askaside(r, "the update");
		    continue;
		}
		ordersdue();
		orderprogress();
		long now = System.currentTimeMillis();
		List<SchedData.Schedule> due = new ArrayList<>();
		Map<SchedData.Schedule, Long> at = new HashMap<>();
		/* Default jobs free to start, the jobs coming up within the lead time, and the accounts with something due or near. */
		List<SchedData.Schedule> defaults = new ArrayList<>(), soon = new ArrayList<>();
		Set<String> near = new HashSet<>();
		long lead = minutes("asidelead", 10) * 60000L;
		synchronized(data) {
		    if(defaulthelpers())
			data.save();
		    for(SchedData.Schedule s : data.schedules) {
			long n = nextof(s);
			/* A default job has no time of its own: it starts whenever its character is free (below). */
			if(s.longjob) {
			    if(s.on && !runs.containsKey(s.id) && (s.resume <= now))
				defaults.add(s);
			    continue;
			}
			/* A character's order window is kept for orders: its other schedules wait until it ends. */
			if(!s.tag.startsWith("order:") && (data.windowof(s.account, s.chr, now) != null))
			    continue;
			/* What is due or coming up for an account keeps its default job from starting just before. */
			if(s.on && (n <= now + 2 * lead))
			    near.add(s.account);
			if(s.on && (n <= now) && !runs.containsKey(s.id)) {
			    due.add(s);
			    at.put(s, n);
			} else if(s.on && (n <= now + lead) && !runs.containsKey(s.id)) {
			    soon.add(s);
			}
		    }
		}
		/* The one due longest goes first. */
		due.sort(Comparator.comparingLong(at::get));
		holdruns(due);
		boolean changed = false;
		for(SchedData.Schedule s : due) {
		    SchedData.Schedule b = runningon(s.account);
		    /* Its account is busy with a long job: that one makes way, and this one waits for it. */
		    if((b != null) && b.longjob && !s.longjob) {
			askaside(b, named(s));
			continue;
		    }
		    if((b != null) && !s.waitbusy) {
			synchronized(data) {
			    s.last = now;
			    data.save();
			}
			hub.skipped(s, b);
			changed = true;
			continue;
		    }
		    /* Every slot taken and long jobs among the runs: one of them makes way. */
		    if((start(s) != null) && !s.longjob && (b == null) && !syncing && (runs.size() >= data.maxruns())) {
			SchedData.Schedule l = asidefor();
			if((l != null) && (aside.size() < slotwait(due)))
			    askaside(l, named(s));
		    }
		}
		/* A job coming up for a character on its default job: that one gets clear ahead of time. */
		for(SchedData.Schedule s : soon) {
		    SchedData.Schedule b = runningon(s.account);
		    if((b != null) && b.longjob)
			askaside(b, named(s) + ", due " + DF.format(new Date(at(s))));
		}
		/* A default job near its time limit ends the clean way and starts again, instead of being cut off. */
		for(SchedData.Schedule r : runs()) {
		    if(r.longjob && (now - r.last > (r.limit - 15) * 60000L))
			askaside(r, "its time limit");
		}
		/* Last, the default jobs of the characters with nothing else to do. */
		for(SchedData.Schedule s : defaults) {
		    if(!held(s) && !near.contains(s.account) && (runningon(s.account) == null))
			start(s);
		}
		if(changed)
		    SwingUtilities.invokeLater(this::refresh);
	    } catch(InterruptedException e) {
		return;
	    } catch(RuntimeException e) {
		e.printStackTrace();
	    }
	}
    }

    private static long at(SchedData.Schedule s) {return(nextof(s));}

    /* A setting in minutes. */
    private long minutes(String key, long def) {
	try {
	    return(Math.max(0, Long.parseLong(data.settings.getProperty(key, Long.toString(def)).trim())));
	} catch(NumberFormatException e) {
	    return(def);
	}
    }

    /*
     * The characters ticked under "Also run by" of a default job get the same default job: a schedule of
     * their own (tagged helper:ID) kept for as long as the job lists them. True when something changed.
     */
    private boolean defaulthelpers() {
	boolean changed = false;
	Map<String, SchedData.Schedule> want = new LinkedHashMap<>();
	for(SchedData.Schedule s : data.schedules) {
	    if(!s.longjob || !s.on || s.temp)
		continue;
	    for(String[] h : SchedData.helpers(s.helpers)) {
		if((data.account(h[0]) != null) && !h[1].isEmpty())
		    want.put(s.id + "\t" + h[0] + "\t" + h[1], s);
	    }
	}
	Set<String> have = new HashSet<>();
	for(Iterator<SchedData.Schedule> i = data.schedules.iterator(); i.hasNext();) {
	    SchedData.Schedule x = i.next();
	    if(!x.temp || !x.longjob || !x.tag.startsWith("helper:"))
		continue;
	    String key = x.tag.substring(7) + "\t" + x.account + "\t" + x.chr;
	    SchedData.Schedule p = want.get(key);
	    if((p != null) && have.add(key)) {
		if(!x.job.equals(p.job) || (x.limit != p.limit) || (x.record != p.record)) {
		    x.job = p.job; x.limit = p.limit; x.record = p.record;
		    changed = true;
		}
	    } else if(!runs.containsKey(x.id)) {
		i.remove();
		changed = true;
	    }
	}
	long now = System.currentTimeMillis();
	for(Map.Entry<String, SchedData.Schedule> e : want.entrySet()) {
	    if(have.contains(e.getKey()))
		continue;
	    String[] k = e.getKey().split("\t");
	    SchedData.Schedule p = e.getValue(), c = new SchedData.Schedule();
	    c.id = data.newid();
	    c.account = k[1];
	    c.chr = k[2];
	    c.job = p.job;
	    c.limit = p.limit;
	    c.record = p.record;
	    c.temp = true;
	    c.tag = "helper:" + p.id;
	    c.longjob = true;
	    c.when = p.when;
	    c.last = now;
	    data.schedules.add(c);
	    changed = true;
	}
	if(changed)
	    SwingUtilities.invokeLater(this::refresh);
	return(changed);
    }

    /* How many of the due schedules wait only for a run slot (their account is free). */
    private int slotwait(List<SchedData.Schedule> due) {
	int n = 0;
	for(SchedData.Schedule s : due) {
	    if(!s.longjob && !runs.containsKey(s.id) && (runningon(s.account) == null))
		n++;
	}
	return(n);
    }

    private String heldsaid = "";

    /* Takes the runs whose server is down out of due: they stay due and start once it is back up. */
    private void holdruns(List<SchedData.Schedule> due) {
	List<Integer> ids = new ArrayList<>();
	Set<String> why = new TreeSet<>();
	for(Iterator<SchedData.Schedule> i = due.iterator(); i.hasNext();) {
	    SchedData.Schedule s = i.next();
	    if(held(s)) {
		ids.add(s.id);
		why.add(downtext(s));
		i.remove();
	    }
	}
	waiting = ids;
	String now = String.join(", ", why);
	if(!now.isEmpty() && heldsaid.isEmpty())
	    hub.servernote("⏸ " + now + ": runs that are due there wait until it is back up.");
	else if(now.isEmpty() && !heldsaid.isEmpty())
	    hub.servernote("▶ The runs that waited for the game server go on. " + server.text() + ".");
	heldsaid = now;
    }

    /*
     * recheck.req (FarmBot.recheck) becomes a one-time schedule copying the
     * account, character, limit and recording of the schedule it came from.
     * One pending re-check per field; finished ones are deleted.
     */
    private void rechecks() {
	boolean changed = false;
	java.nio.file.Path f = haven.bot.Store.dir().resolve(haven.bot.scripts.FarmBot.RECHECKREQ);
	List<String> lines = new ArrayList<>();
	try {
	    if(java.nio.file.Files.exists(f)) {
		lines = java.nio.file.Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8);
		java.nio.file.Files.deleteIfExists(f);
	    }
	} catch(java.io.IOException e) {
	    return;
	}
	long now = System.currentTimeMillis();
	synchronized(data) {
	    for(String ln : lines) {
		String[] p = ln.split("\t", -1);
		if(p.length < 5)
		    continue;
		try {
		    int sid = Integer.parseInt(p[0].trim()), mins = Integer.parseInt(p[1].trim());
		    SchedData.Schedule o = null;
		    for(SchedData.Schedule x : data.schedules) {
			if(x.id == sid)
			    o = x;
		    }
		    if(o == null)
			continue;
		    /* A follow-up of an order run (a sixth column: the order) runs as that order, so what it brings counts. */
		    String oid = (p.length > 5) ? p[5].trim() : "";
		    if(!oid.isEmpty()) {
			SchedData.Order ord = null;
			try {
			    ord = data.order(Integer.parseInt(oid));
			} catch(NumberFormatException e) {
			}
			if((ord == null) || !ord.status.equals("open"))
			    oid = "";
		    }
		    String tag = oid.isEmpty() ? ("recheck:" + p[2].trim()) : ("order:" + oid + ":follow");
		    data.schedules.removeIf(x -> x.temp && tag.equals(x.tag) && !runs.containsKey(x.id));
		    SchedData.Schedule s = new SchedData.Schedule();
		    s.id = data.newid();
		    s.account = o.account;
		    s.chr = o.chr;
		    s.job = p[4].trim();
		    s.limit = o.limit;
		    s.record = o.record;
		    s.waitbusy = true;
		    s.temp = true;
		    s.tag = tag;
		    s.when = "once " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(now + mins * 60000L));
		    s.last = now;
		    data.schedules.add(s);
		    hub.rechecked(s, p[3]);
		    changed = true;
		} catch(RuntimeException e) {
		}
	    }
	    if(data.schedules.removeIf(x -> x.temp && !x.longjob && !runs.containsKey(x.id) && (nextof(x) == Long.MAX_VALUE)))
		changed = true;
	    if(changed)
		data.save();
	}
	if(changed)
	    SwingUtilities.invokeLater(this::refresh);
    }

    /*
     * Orders: in each character's order window, the oldest open order it has an
     * order script for runs for what is still needed, until the window ends. An
     * order that came up short waits for the next window. Orders to fill a
     * storage come after the ones with an amount.
     */
    private void ordersdue() {
	long now = System.currentTimeMillis();
	List<SchedData.Schedule> start = new ArrayList<>();
	Map<SchedData.Schedule, String> asides = new LinkedHashMap<>();
	synchronized(data) {
	    for(SchedData.OrderWindow w : data.windows) {
		long[] span = SchedData.windowat(w, now);
		SchedData.Schedule busy = runningon(w.account);
		if((span == null) || ((busy != null) && !busy.longjob))
		    continue;
		/* Not worth starting a game in the last 10 minutes. */
		if(span[1] - now < 10 * 60000L)
		    continue;
		String key = w.account + "/" + w.chr + "@" + span[0];
		SchedData.Order o = null;
		SchedData.Maker m = null;
		for(SchedData.Order x : data.orders) {
		    if(!x.status.equals("open") || (x.left() <= 0) || key.equals(x.shortwin))
			continue;
		    SchedData.Maker xm = data.makerfor(x.item);
		    if((xm == null) || !xm.account.equals(w.account) || !xm.chr.equalsIgnoreCase(w.chr))
			continue;
		    if(x.fill && !SchedData.canfill(xm.job))
			continue;
		    if((o == null) || ((x.fill == o.fill) ? (x.placed < o.placed) : o.fill)) {
			o = x;
			m = xm;
		    }
		}
		if(o == null)
		    continue;
		/* The account is on a long job: that one makes way, and the order starts at a later look. */
		if(busy != null) {
		    asides.put(busy, "order #" + o.id + " (" + o.item + ")");
		    continue;
		}
		SchedData.Schedule s = orderrun(o, m, span[1]);
		s.tag = "order:" + o.id + ":" + key;
		start.add(s);
	    }
	    if(!start.isEmpty())
		data.save();
	}
	for(Map.Entry<SchedData.Schedule, String> e : asides.entrySet())
	    askaside(e.getKey(), e.getValue());
	for(SchedData.Schedule s : start) {
	    String why = start(s);
	    if(why != null) {
		synchronized(data) {
		    data.schedules.remove(s);
		    data.save();
		}
	    } else {
		startnote(s);
	    }
	}
	if(!start.isEmpty())
	    SwingUtilities.invokeLater(this::refresh);
    }

    /* A one-time run of order o by its script m, ending by until (0: the usual limit). Added to the schedules. */
    SchedData.Schedule orderrun(SchedData.Order o, SchedData.Maker m, long until) {
	long now = System.currentTimeMillis();
	/* A progress file left from an earlier run would show as this one's. */
	try {
	    java.nio.file.Files.deleteIfExists(progressfile(o.id));
	} catch(java.io.IOException e) {
	}
	SchedData.Schedule s = new SchedData.Schedule();
	s.id = data.newid();
	s.account = m.account;
	s.chr = m.chr;
	s.job = SchedData.withcount(m.job, o.left());
	/* An order for one stone made by a Dig stone script that names none (Any stone): dig that stone, at the area set to it. */
	if(s.job.trim().matches("stone(\\s.*)?") && !s.job.matches("(?s).*\\bstone=(?!any\\b)\\S.*") && !haven.bot.Areas.isgroup(o.item))
	    s.job = s.job.replaceFirst("\\s*\\bstone=\\S*", "").trim() + " stone=" + o.item.substring(o.item.lastIndexOf('/') + 1);
	s.record = m.record;
	s.waitbusy = true;
	s.temp = true;
	s.tag = "order:" + o.id + ":now";
	s.until = until;
	s.limit = (until > 0) ? (int)Math.max(5, (until - now) / 60000) : 120;
	s.when = "once " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(now));
	s.last = now;
	data.schedules.add(s);
	return(s);
    }

    static final String NOFILL = "only the boards, blocks, branches, stone and clay bots can go on until the storage is full";

    /* The stockpile Storage areas an order for item fills. */
    static List<haven.bot.Areas.Area> fillareas(String item) {return(fillareas(item, new haven.bot.Areas("").all()));}

    static List<haven.bot.Areas.Area> fillareas(String item, Collection<haven.bot.Areas.Area> all) {
	List<haven.bot.Areas.Area> ret = new ArrayList<>();
	for(haven.bot.Areas.Area a : all) {
	    if(!haven.bot.Areas.KPILES.equals(haven.bot.Areas.storagekind(a)))
		continue;
	    boolean takes = a.puts(item);
	    for(String e : a.put)
		takes |= haven.bot.Areas.itempat(e).equalsIgnoreCase(item) || (haven.bot.Areas.isgroup(item) && haven.bot.Areas.matchpat(item, haven.bot.Areas.itempat(e)));
	    if(takes)
		ret.add(a);
	}
	return(ret);
    }

    /* Runs order id now, outside its window (Run now, !order run). Null, or why not. */
    String runorder(int id) {
	SchedData.Schedule s;
	synchronized(data) {
	    SchedData.Order o = data.order(id);
	    if((o == null) || !o.status.equals("open"))
		return("no open order #" + id);
	    SchedData.Maker m = data.makerfor(o.item);
	    if(m == null)
		return("no order script makes " + o.label);
	    if(o.fill && !SchedData.canfill(m.job))
		return(NOFILL);
	    s = orderrun(o, m, 0);
	    data.save();
	}
	String why = start(s);
	if(why != null) {
	    synchronized(data) {
		data.schedules.remove(s);
		data.save();
	    }
	} else {
	    startnote(s);
	}
	SwingUtilities.invokeLater(this::refresh);
	return(why);
    }

    private void startnote(SchedData.Schedule s) {
	try {
	    SchedData.Order o = data.order(Integer.parseInt(s.tag.split(":")[1]));
	    if(o != null)
		hub.ordernote(String.format("Order #%d: %s / %s starts on %s (%s)%s.", o.id, s.account, s.chr, o.fill ? o.title() : (o.left() + " " + o.label), o.oftext(),
					    (s.until > 0) ? (", until " + new java.text.SimpleDateFormat("HH:mm").format(new Date(s.until))) : ""));
	} catch(RuntimeException e) {
	}
    }

    private static java.nio.file.Path progressfile(int order) {
	return(haven.bot.Store.dir().resolve(haven.AutoRun.PROGRESS + order + ".txt"));
    }

    /* Order runs going on: what each has stored so far, from the file the client writes after each storing. */
    private void orderprogress() {
	boolean changed = false;
	synchronized(data) {
	    for(SchedData.Order o : data.orders) {
		int now = -1, space = o.space;
		for(SchedData.Schedule r : runs.values()) {
		    if(r.tag.startsWith("order:" + o.id + ":")) {
			try {
			    String ln = new String(java.nio.file.Files.readAllBytes(progressfile(o.id)), "UTF-8").trim();
			    String[] pf = ln.split("\t");
			    now = Integer.parseInt(pf[1].trim());
			    if(pf.length > 3)
				space = Math.max(Integer.parseInt(pf[3].trim()), -1);
			} catch(Exception e) {
			    now = 0;
			}
		    }
		}
		if((now != o.running) || (o.fill && (space >= 0) && (space != o.space))) {
		    o.running = now;
		    if(o.fill && (space >= 0))
			o.space = space;
		    changed = true;
		}
	    }
	}
	if(changed)
	    SwingUtilities.invokeLater(this::refresh);
    }

    /* After an order run: what it gathered goes on the order. */
    private void orderended(SchedData.Schedule s, Launcher.Result r, long took) {
	String[] t = s.tag.split(":", 3);
	int id;
	try {
	    id = Integer.parseInt(t[1]);
	} catch(RuntimeException e) {
	    return;
	}
	String note;
	synchronized(data) {
	    SchedData.Order o = data.order(id);
	    if(o == null)
		return;
	    o.running = -1;
	    try {
		/* No count in the result (the game was ended or crashed): what its last storing said. */
		if(((r.made < 0) || r.used.isEmpty() || (r.room < 0)) && java.nio.file.Files.exists(progressfile(id))) {
		    String[] pf = new String(java.nio.file.Files.readAllBytes(progressfile(id)), "UTF-8").trim().split("\t");
		    if(r.made < 0)
			r.made = Integer.parseInt(pf[1].trim());
		    if(r.used.isEmpty() && (pf.length > 2))
			SchedData.Order.parseused(pf[2], r.used);
		    if((r.room < 0) && (pf.length > 3))
			r.room = Integer.parseInt(pf[3].trim());
		}
		java.nio.file.Files.deleteIfExists(progressfile(id));
	    } catch(Exception e) {
	    }
	    int asked = o.left();
	    int made = Math.max(0, r.made);
	    o.got += made;
	    /* The cost over all its runs. */
	    o.spent += Math.max(0, took);
	    for(Map.Entry<String, Double> e : r.used.entrySet())
		o.used.merge(e.getKey(), e.getValue(), Double::sum);
	    if(o.fill && (r.room >= 0))
		o.space = r.room;
	    if(o.fill && (r.room == 0)) {
		o.status = "done";
		note = String.format("Order #%d done: the %s storage is full, %d gathered.", o.id, o.label, o.got);
		hub.orderinfo(String.format("Order #%d done: %s storage full, %d gathered", o.id, o.label, o.got), o.costshort());
	    } else if(o.left() <= 0) {
		o.status = "done";
		note = String.format("Order #%d done: %d %s gathered.", o.id, o.got, o.label);
		hub.orderinfo(String.format("Order #%d done: %d %s", o.id, o.got, o.label), o.costshort());
	    } else {
		/* Came up short (materials ran out, or it failed): not again in this window. */
		if((made < asked) && (t.length > 2) && !t[2].equals("now") && !t[2].equals("follow"))
		    o.shortwin = t[2];
		note = String.format("Order #%d: %d %s this run (%s); %s, %s%s.", o.id, made, o.label,
				     r.ok ? "OK" : ("failed: " + r.msg), o.oftext(), o.togotext(),
				     (r.made < 0) ? " (the bot didn't say how many it made)" : "");
	    }
	    data.save();
	}
	hub.ordernote(note);
    }

    /* Reports need no game, so they don't wait for a slot or account. */
    private String snapday = "";

    private void reportsdue() {
	String day = java.time.LocalDate.now().toString();
	if(!day.equals(snapday)) {
	    try {
		Reports.snapshot(false);
		snapday = day;
	    } catch(RuntimeException e) {
		e.printStackTrace();
	    }
	}
	long now = System.currentTimeMillis();
	List<SchedData.Report> due = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Report r : data.reports) {
		long n;
		try {
		    n = SchedData.next(r.when, r.last, now);
		} catch(RuntimeException e) {
		    continue;
		}
		if(r.on && (n <= now)) {
		    r.last = now;
		    due.add(r);
		}
	    }
	    if(!due.isEmpty())
		data.save();
	}
	for(SchedData.Report r : due)
	    new Thread(() -> hub.report(r), "Report #" + r.id).start();
	if(!due.isEmpty())
	    SwingUtilities.invokeLater(this::refresh);
    }

    private void runone(SchedData.Schedule s) {
	try {
	    long start = System.currentTimeMillis();
	    synchronized(data) {
		s.last = start;
		/* A default job's helpers have the default job themselves (defaulthelpers). */
		if(!s.longjob)
		    addhelpers(s, start);
		data.save();
	    }
	    SwingUtilities.invokeLater(this::refresh);
	    hub.runstarted(s);
	    Launcher.Result r = Launcher.run(data, s);
	    long end = System.currentTimeMillis();
	    String forwhat = aside.remove(s.id);
	    if(r.yielded)
		r.msg = "stepped aside" + ((forwhat == null) ? "" : (" for " + forwhat)) + "; starts again when the character is free";
	    /*
	     * A default job starts again as soon as its character is free after stepping aside. Ended any other
	     * way (finished, failed, stopped, the graphics lost), it waits "defaultgap" minutes (30) first, so a
	     * job with nothing left to do, or one that can't work, isn't started over and over.
	     */
	    if(s.longjob) {
		synchronized(data) {
		    s.resume = r.yielded ? 0 : (end + minutes("defaultgap", 30) * 60000L);
		    data.save();
		}
	    }
	    SchedData.history(start, end, s, r.ok, r.msg, r.file);
	    hub.runended(s, start, end, r);
	    /* The bot asked to be paused until looked into: the schedule is turned off. */
	    if(r.pause != null) {
		synchronized(data) {
		    if(data.schedules.contains(s))
			s.on = false;
		    data.save();
		}
		hub.ordernote(String.format("Schedule #%d (%s) paused until looked into: %s. Turn it back on with !resume %d.", s.id, s.job, r.pause, s.id));
	    }
	    if(s.tag.startsWith("order:"))
		orderended(s, r, end - start);
	    SwingUtilities.invokeLater(() -> {
		    if(trayicon != null)
			trayicon.displayMessage("MarioClient Scheduler", (r.ok ? "Done: " : "Failed: ") + s.job + "\n" + r.msg,
						r.ok ? TrayIcon.MessageType.INFO : TrayIcon.MessageType.WARNING);
		});
	} finally {
	    runs.remove(s.id);
	    if(runs.isEmpty())
		hub.afterrun();
	    SwingUtilities.invokeLater(this::refresh);
	}
    }

    /*
     * The schedule's helpers: a one-time run each, due now, of the same job, which deletes itself after.
     * The game sessions on one computer find each other and share the job's work (haven.bot.Team).
     */
    private void addhelpers(SchedData.Schedule s, long now) {
	if(s.helpers.trim().isEmpty() || s.tag.startsWith("helper:"))
	    return;
	String tag = "helper:" + s.id;
	data.schedules.removeIf(x -> x.temp && tag.equals(x.tag) && !runs.containsKey(x.id));
	for(String[] h : SchedData.helpers(s.helpers)) {
	    if((data.account(h[0]) == null) || h[1].isEmpty())
		continue;
	    SchedData.Schedule c = new SchedData.Schedule();
	    c.id = data.newid();
	    c.account = h[0];
	    c.chr = h[1];
	    c.job = s.job;
	    c.limit = s.limit;
	    c.record = s.record;
	    c.waitbusy = true;
	    c.temp = true;
	    c.tag = tag;
	    c.longjob = s.longjob;
	    c.when = "once " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(now));
	    c.last = now - 60000;
	    data.schedules.add(c);
	}
	SwingUtilities.invokeLater(this::refresh);
    }

    private void updstatus() {
	List<SchedData.Schedule> rs = runs();
	if(!rs.isEmpty()) {
	    StringBuilder b = new StringBuilder("Running: ");
	    for(int i = 0; i < rs.size(); i++) {
		SchedData.Schedule r = rs.get(i);
		b.append((i > 0) ? "; " : "").append("#").append(r.id).append(" ").append(r.account).append(" / ").append(r.chr).append(": ").append(r.job);
	    }
	    status.setText(b.toString());
	    return;
	}
	SchedData.Schedule nx = null;
	long best = Long.MAX_VALUE;
	for(SchedData.Schedule s : data.schedules) {
	    long n = nextof(s);
	    if(s.on && !s.longjob && (n < best)) {
		best = n;
		nx = s;
	    }
	}
	if(!waiting.isEmpty()) {
	    status.setText("Waiting for the game server (" + server.text() + ")");
	    return;
	}
	status.setText((nx == null) ? "Nothing scheduled" : ("Next: " + DF.format(new Date(Math.max(best, System.currentTimeMillis()))) +
							   ": " + nx.account + " / " + nx.chr + ": " + nx.job));
    }

    private ReportTab reporttab = null;
    private OrderTab ordertab = null;

    private void refresh() {
	stable.fire();
	if(reporttab != null)
	    reporttab.fire();
	if(ordertab != null)
	    ordertab.fire();
	amodel.clear();
	for(SchedData.Account a : data.accounts)
	    amodel.addElement(a);
	hmodel.setRowCount(0);
	hfiles.clear();
	for(String[] h : SchedData.history()) {
	    long st = Long.parseLong(h[0]), en = Long.parseLong(h[1]);
	    hmodel.addRow(new Object[] {DF.format(new Date(st)), ((en - st) / 60000) + " min", "#" + h[2], h[3], h[4], h[5]});
	    hfiles.add((h.length > 6) ? h[6] : "");
	}
	updstatus();
    }

    /* Tray */

    private TrayIcon trayicon = null;

    private void tray() {
	if(!SystemTray.isSupported()) {
	    setDefaultCloseOperation(EXIT_ON_CLOSE);
	    return;
	}
	setDefaultCloseOperation(HIDE_ON_CLOSE);
	PopupMenu m = new PopupMenu();
	MenuItem open = new MenuItem("Open");
	open.addActionListener(e -> {setVisible(true); toFront();});
	MenuItem quit = new MenuItem("Quit the Scheduler");
	quit.addActionListener(e -> System.exit(0));
	m.add(open);
	m.add(quit);
	trayicon = new TrayIcon(icon(16), "MarioClient Scheduler", m);
	trayicon.addActionListener(e -> {setVisible(true); toFront();});
	try {
	    SystemTray.getSystemTray().add(trayicon);
	} catch(AWTException e) {
	    setDefaultCloseOperation(EXIT_ON_CLOSE);
	}
    }

    /* Schedules */

    private class SchedTable extends AbstractTableModel {
	final String[] cols = {"On", "Account", "Character", "What", "When", "Next", "Last"};
	public int getRowCount() {return(data.schedules.size());}
	public int getColumnCount() {return(cols.length);}
	public String getColumnName(int c) {return(cols[c]);}
	public Class<?> getColumnClass(int c) {return((c == 0) ? Boolean.class : String.class);}
	public boolean isCellEditable(int r, int c) {return(c == 0);}
	public Object getValueAt(int r, int c) {
	    SchedData.Schedule s = data.schedules.get(r);
	    switch(c) {
	    case 0: return(s.on);
	    case 1: return(s.account);
	    case 2: return(s.chr);
	    case 3: return(s.job);
	    case 4: return(s.longjob ? "default job" : s.when);
	    case 5: {
		if(isrunning(s))
		    return(aside.containsKey(s.id) ? "running now, stepping aside" : "running now");
		if(s.longjob)
		    return(!s.on ? "-" : (s.resume > System.currentTimeMillis()) ? ("when free, from " + DF.format(new Date(s.resume))) : "when the character is free");
		long n = nextof(s);
		if(s.on && (n <= System.currentTimeMillis()) && (runningon(s.account) != null))
		    return(s.waitbusy ? ("waiting for #" + runningon(s.account).id) : "skipped: account busy");
		return((n == Long.MAX_VALUE) ? "-" : DF.format(new Date(Math.max(n, System.currentTimeMillis()))));
	    }
	    default: return((s.last <= 0) ? "never" : DF.format(new Date(s.last)));
	    }
	}
	public void setValueAt(Object v, int r, int c) {
	    if(c == 0) {
		synchronized(data) {
		    data.schedules.get(r).on = (Boolean)v;
		    data.save();
		}
		updstatus();
	    }
	}
	void fire() {fireTableDataChanged();}
    }

    private JComponent schedtab() {
	JTable t = new JTable(stable);
	SteelLaf.header(t);
	t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
	t.getColumnModel().getColumn(0).setMaxWidth(40);
	t.getColumnModel().getColumn(3).setPreferredWidth(330);
	t.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    if((e.getClickCount() == 2) && (t.getSelectedRow() >= 0))
			editsched(data.schedules.get(t.getSelectedRow()));
		}
	    });
	JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
	btns.add(button("Add...", () -> editsched(null)));
	btns.add(button("Edit...", () -> {if(t.getSelectedRow() >= 0) editsched(data.schedules.get(t.getSelectedRow()));}));
	btns.add(button("Delete", () -> {
		    int r = t.getSelectedRow();
		    if((r >= 0) && (JOptionPane.showConfirmDialog(this, "Delete this schedule?", "Delete", JOptionPane.YES_NO_OPTION) == 0)) {
			synchronized(data) {
			    data.schedules.remove(r);
			    data.save();
			}
			refresh();
		    }
		}));
	btns.add(button("Run now", () -> {
		    int r = t.getSelectedRow();
		    if(r < 0)
			return;
		    SchedData.Schedule s = data.schedules.get(r);
		    String why = start(s);
		    if(why != null)
			JOptionPane.showMessageDialog(this, "Not started: " + why + ".");
		}));
	JPanel p = new JPanel(new BorderLayout());
	p.add(new JScrollPane(t), BorderLayout.CENTER);
	p.add(btns, BorderLayout.SOUTH);
	return(p);
    }

    private static JButton button(String text, Runnable r) {
	JButton b = new JButton(text);
	b.addActionListener(e -> r.run());
	return(b);
    }

    private void editsched(SchedData.Schedule s) {
	if(data.accounts.isEmpty()) {
	    JOptionPane.showMessageDialog(this, "Add an account first (Accounts tab).");
	    return;
	}
	SchedDialog d = new SchedDialog(this, data, s);
	d.setVisible(true);
	if(d.result != null) {
	    synchronized(data) {
		if(s == null) {
		    d.result.id = data.newid();
		    d.result.last = System.currentTimeMillis();	/* due at the next time, not at once */
		    data.schedules.add(d.result);
		}
		data.save();
	    }
	    refresh();
	    String w = windowclash(s != null ? s : d.result);
	    if(w != null)
		JOptionPane.showMessageDialog(this, w);
	}
    }

    /* A warning when schedule s is next due inside its character's order window, else null. */
    String windowclash(SchedData.Schedule s) {
	long n = nextof(s);
	if(n == Long.MAX_VALUE)
	    return(null);
	SchedData.OrderWindow w = data.windowof(s.account, s.chr, Math.max(n, System.currentTimeMillis()));
	if(w == null)
	    return(null);
	return(String.format("#%d is due at %s, inside %s's order window (%s %s-%s): it will wait until the window ends.",
			     s.id, DF.format(new Date(Math.max(n, System.currentTimeMillis()))), s.chr, w.days, w.from, w.to));
    }

    /* Accounts */

    private JComponent accttab() {
	JList<SchedData.Account> l = new JList<>(amodel);
	l.setCellRenderer(new DefaultListCellRenderer() {
		public Component getListCellRendererComponent(JList<?> list, Object v, int i, boolean sel, boolean foc) {
		    SchedData.Account a = (SchedData.Account)v;
		    return(super.getListCellRendererComponent(list, a.name + "   (" + a.user + "; characters: " + String.join(", ", a.chars) + ")", i, sel, foc));
		}
	    });
	JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
	btns.add(button("Add...", () -> editacct(null)));
	btns.add(button("Edit...", () -> {if(l.getSelectedValue() != null) editacct(l.getSelectedValue());}));
	btns.add(button("Delete", () -> {
		    SchedData.Account a = l.getSelectedValue();
		    if((a != null) && (JOptionPane.showConfirmDialog(this, "Delete account " + a.name + " and its token?", "Delete", JOptionPane.YES_NO_OPTION) == 0)) {
			synchronized(data) {
			    data.accounts.remove(a);
			    data.save();
			}
			refresh();
		    }
		}));
	JLabel note = new JLabel("<html>Each account needs its login user name and a login token for it; the token is kept only in this "
				 + "computer's Scheduler files and given to the client for one run at a time.</html>");
	note.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
	JPanel p = new JPanel(new BorderLayout());
	p.add(note, BorderLayout.NORTH);
	p.add(new JScrollPane(l), BorderLayout.CENTER);
	p.add(btns, BorderLayout.SOUTH);
	return(p);
    }

    private void editacct(SchedData.Account a) {
	JTextField name = new JTextField((a == null) ? "" : a.name, 20);
	JTextField user = new JTextField((a == null) ? "" : a.user, 20);
	JPasswordField tok = new JPasswordField(30);
	JTextField chars = new JTextField((a == null) ? "" : String.join(", ", a.chars), 30);
	JPanel p = new JPanel(new GridLayout(0, 1, 4, 2));
	p.add(new JLabel("Name (for you):"));
	p.add(name);
	p.add(new JLabel("Login user name:"));
	p.add(user);
	p.add(new JLabel((a == null) ? "Login token:" : "Login token (leave empty to keep the saved one):"));
	p.add(tok);
	p.add(new JLabel("Characters (comma separated, as named in game):"));
	p.add(chars);
	/* The client keeps a login token for a login saved at its login screen
	 * ("Login saved"), and renews it at each login; auto-run follows that. */
	p.add(button("Use a login saved in the client...", () -> {
		    Map<String, String> saved = savedlogins();
		    if(saved.isEmpty()) {
			JOptionPane.showMessageDialog(this, "No saved login found. Log in once in the client with the login saved, then try again.");
			return;
		    }
		    Object pick = JOptionPane.showInputDialog(this, "Saved logins:", "Use a saved login", JOptionPane.PLAIN_MESSAGE, null,
							      saved.keySet().toArray(), saved.keySet().iterator().next());
		    if(pick != null) {
			user.setText(pick.toString());
			tok.setText(saved.get(pick.toString()));
			if(name.getText().trim().isEmpty())
			    name.setText(pick.toString());
		    }
		}));
	/* Fill the characters in from the game (the client logs in with the token, lists them and closes). */
	final String oldtok = (a == null) ? null : a.token;
	JButton find = new JButton("Find characters (logs in once, about a minute)");
	find.addActionListener(ev -> {
		String u = user.getText().trim();
		String t = new String(tok.getPassword()).trim().replaceAll("\\s", "");
		if(t.isEmpty() && (oldtok != null))
		    t = oldtok;
		if(u.isEmpty() || t.isEmpty()) {
		    JOptionPane.showMessageDialog(p, "Fill in the user name and token first (or use a saved login).");
		    return;
		}
		if(runninguser(u) != null) {
		    JOptionPane.showMessageDialog(p, "This account is in run #" + runninguser(u).id + "; logging in now would throw its character out. Try again when it has ended.");
		    return;
		}
		final String fu = u, ft = t;
		find.setEnabled(false);
		find.setText("Logging in to list the characters...");
		new Thread(() -> {
			Launcher.Result r = Launcher.listchars(data, fu, ft);
			SwingUtilities.invokeLater(() -> {
				find.setEnabled(true);
				find.setText("Find characters (logs in once, about a minute)");
				if(r.ok)
				    chars.setText(r.msg.replaceFirst("^characters: ?", ""));
				else
				    JOptionPane.showMessageDialog(p, "Couldn't list the characters: " + r.msg);
			    });
		}, "Find characters").start();
	    });
	p.add(find);
	if(JOptionPane.showConfirmDialog(this, p, (a == null) ? "Add account" : "Edit account", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
	    return;
	String t = new String(tok.getPassword()).trim().replaceAll("\\s", "");
	if(name.getText().trim().isEmpty() || user.getText().trim().isEmpty() || ((a == null) && t.isEmpty())) {
	    JOptionPane.showMessageDialog(this, "Name, user name and token are needed.");
	    return;
	}
	if(!t.isEmpty() && !t.matches("[0-9a-fA-F]+")) {
	    JOptionPane.showMessageDialog(this, "The token should be hexadecimal (0-9, a-f).");
	    return;
	}
	synchronized(data) {
	    if(a == null) {
		a = new SchedData.Account();
		data.accounts.add(a);
	    }
	    a.name = name.getText().trim();
	    a.user = user.getText().trim();
	    if(!t.isEmpty())
		a.token = t;
	    a.chars.clear();
	    for(String c : chars.getText().split(",")) {
		if(!c.trim().isEmpty())
		    a.chars.add(c.trim());
	    }
	    data.save();
	}
	refresh();
    }

    /* Logins the client saved (user -> token), from its preferences (savedtoken-USER@server). */
    static Map<String, String> savedlogins() {
	Map<String, String> ret = new TreeMap<>();
	try {
	    for(String k : haven.Utils.prefs().keys()) {
		if(!k.startsWith("savedtoken-") || !k.contains("@"))
		    continue;
		String user = k.substring("savedtoken-".length(), k.lastIndexOf('@'));
		String tok = haven.Utils.prefs().get(k, null);
		if((tok != null) && !tok.isEmpty())
		    ret.put(user, tok);
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    /* History and settings */

    private JComponent histtab() {
	JTable t = new JTable(hmodel);
	SteelLaf.header(t);
	t.getColumnModel().getColumn(5).setPreferredWidth(380);
	t.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    int r = t.getSelectedRow();
		    if((e.getClickCount() == 2) && (r >= 0) && (r < hfiles.size()) && !hfiles.get(r).isEmpty()) {
			try {
			    Path runlog = SchedData.dir().resolve("runs").resolve(hfiles.get(r));
			    String log = new String(Files.readAllBytes(runlog), "UTF-8");
			    JTextArea ta = new JTextArea(log, 30, 100);
			    ta.setEditable(false);
			    /* Every run also has a screenshot of the client (AutoRun). */
			    Path png = runlog.resolveSibling(hfiles.get(r).replaceFirst("\\.txt$", "") + ".png");
			    if(Files.exists(png)) {
				Object[] opts = {"Open screenshot", "Close"};
				int c = JOptionPane.showOptionDialog(SchedulerApp.this, new JScrollPane(ta), "Run log", JOptionPane.DEFAULT_OPTION,
								     JOptionPane.PLAIN_MESSAGE, null, opts, opts[1]);
				if(c == 0)
				    Desktop.getDesktop().open(png.toFile());
			    } else {
				JOptionPane.showMessageDialog(SchedulerApp.this, new JScrollPane(ta), "Run log", JOptionPane.PLAIN_MESSAGE);
			    }
			} catch(Exception ex) {
			    JOptionPane.showMessageDialog(SchedulerApp.this, "That run's log isn't there any more.");
			}
		    }
		}
	    });
	JPanel p = new JPanel(new BorderLayout());
	JLabel note = new JLabel("Double-click a run to see its bot log and its screenshot.");
	note.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
	p.add(note, BorderLayout.NORTH);
	p.add(new JScrollPane(t), BorderLayout.CENTER);
	p.add(button("Refresh", this::refresh), BorderLayout.SOUTH);
	return(p);
    }

    /* Recipes tab: every craft recipe the Learn recipes job has read, with what storage could make of it. */
    private JComponent recipetab() {
	String[] cols = {"Recipe", "Menu", "Makes", "Ingredients", "Tools", "Versions", "In cookbook", "Nothing in storage for"};
	DefaultTableModel m = new DefaultTableModel(cols, 0) {
		public boolean isCellEditable(int r, int c) {return(false);}
		public Class<?> getColumnClass(int c) {return(((c == 5) || (c == 6)) ? Long.class : String.class);}
	    };
	JTable t = new JTable(m);
	SteelLaf.header(t);
	t.setAutoCreateRowSorter(true);
	t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
	int[] widths = {150, 170, 150, 330, 150, 65, 80, 220};
	for(int i = 0; i < widths.length; i++)
	    t.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
	t.setDefaultRenderer(Long.class, new javax.swing.table.DefaultTableCellRenderer() {
		{setHorizontalAlignment(RIGHT);}
		protected void setValue(Object v) {setText(((v instanceof Long) && ((Long)v >= 0)) ? (((Long)v >= 1000000000L) ? "1,000,000,000+" : String.format("%,d", (Long)v)) : "");}
	    });
	JTextField q = new JTextField(30);
	q.setToolTipText("Words from the recipe's name, menu page, ingredients, results or tools");
	JLabel n = new JLabel(" ");
	List<haven.bot.Recipes.Recipe> rows = new ArrayList<>();
	Map<String, haven.bot.Recipes.Fit> fits = new HashMap<>();
	Runnable fill = () -> {
	    haven.bot.Cookbook.reload();
	    List<haven.bot.Cookbook.Recipe> book = haven.bot.Cookbook.all();
	    fits.clear();
	    fits.putAll(haven.bot.Recipes.fits());
	    List<haven.bot.Recipes.Recipe> l = haven.bot.Recipes.search(q.getText());
	    l.sort(Comparator.comparing((haven.bot.Recipes.Recipe r) -> r.menu).thenComparing(r -> r.name));
	    rows.clear();
	    rows.addAll(l);
	    m.setRowCount(0);
	    long total = 0;
	    for(haven.bot.Recipes.Recipe r : l) {
		long v = haven.bot.Recipes.versions(r, fits);
		if(v > 0)
		    total += v;
		m.addRow(new Object[] {r.name, r.menu, r.outline(), r.inline(), String.join(", ", r.tools), v,
				       (long)haven.bot.Recipes.incookbook(r, book), (v < 0) ? "" : String.join(", ", haven.bot.Recipes.missing(r, fits))});
	    }
	    n.setText(String.format("%d recipe(s), %,d version(s) storage could make", l.size(), total));
	};
	q.addActionListener(e -> fill.run());
	t.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    int v = t.getSelectedRow();
		    if((e.getClickCount() != 2) || (v < 0))
			return;
		    haven.bot.Recipes.Recipe r = rows.get(t.convertRowIndexToModel(v));
		    StringBuilder sb = new StringBuilder("<html><b>" + r.name + "</b> makes " + r.outline());
		    if(!r.tools.isEmpty())
			sb.append("<br>Tools: ").append(String.join(", ", r.tools));
		    if(!r.qmod.isEmpty())
			sb.append("<br>Quality from: ").append(String.join(", ", r.qmod));
		    sb.append("<br><br>What storage has for each ingredient:");
		    for(haven.bot.Recipes.Part p : r.in) {
			haven.bot.Recipes.Fit f = fits.get(p.res);
			List<String> names = new ArrayList<>();
			if(f != null) {
			    for(String k : f.kinds)
				names.add(haven.bot.Recipes.kindname(k));
			}
			sb.append("<br>").append(p).append(": ").append(names.isEmpty() ? ((f == null) ? "not checked yet" : "nothing") : String.join(", ", names));
		    }
		    sb.append("</html>");
		    JOptionPane.showMessageDialog(SchedulerApp.this, new JLabel(sb.toString()), "Recipe", JOptionPane.PLAIN_MESSAGE);
		}
	    });
	JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
	top.add(new JLabel("Search:"));
	top.add(q);
	top.add(button("Search", fill));
	top.add(button("Items to check...", () -> {
		    Map<String, Set<String>> un = haven.bot.Recipes.unchecked();
		    DefaultTableModel um = new DefaultTableModel(new String[] {"Item", "Seen in storage at"}, 0) {
			    public boolean isCellEditable(int r, int c) {return(false);}
			};
		    for(Map.Entry<String, Set<String>> e : un.entrySet())
			um.addRow(new Object[] {haven.bot.Recipes.kindname(e.getKey()), e.getValue().isEmpty() ? "" : String.join(", ", e.getValue())});
		    JTable ut = new JTable(um);
		    SteelLaf.header(ut);
		    ut.setAutoCreateRowSorter(true);
		    JScrollPane sp = new JScrollPane(ut);
		    sp.setPreferredSize(new Dimension(620, 420));
		    JPanel up = new JPanel(new BorderLayout(0, 6));
		    up.add(new JLabel(un.size() + " kind(s) of item the game has shown that haven't been shown to the recipes. Learn recipes with What to do = new checks those in storage."), BorderLayout.NORTH);
		    up.add(sp, BorderLayout.CENTER);
		    JOptionPane.showMessageDialog(SchedulerApp.this, up, "Items to check", JOptionPane.PLAIN_MESSAGE);
		}));
	top.add(n);
	JLabel note = new JLabel("Filled by the Learn recipes job. Versions: the different ingredient mixes storage could make; In cookbook: those already seen. Double-click a recipe for what fits each ingredient.");
	note.setForeground(SteelLaf.TEXTDIM);
	JPanel p = new JPanel(new BorderLayout());
	p.add(top, BorderLayout.NORTH);
	p.add(new JScrollPane(t), BorderLayout.CENTER);
	p.add(note, BorderLayout.SOUTH);
	fill.run();
	return(p);
    }

    /* Cookbook tab: same search and filters as the in-game window. */
    private JComponent cooktab() {
	/* FEP columns, split or combined, then the mix bar. */
	List<String> cl = new ArrayList<>(Arrays.asList("★", "Food"));
	for(String s : haven.bot.Cookbook.STATS) {
	    String h = s.substring(0, 1).toUpperCase() + s.substring(1);
	    cl.add(h + "+1");
	    cl.add(h + "+2");
	}
	for(String s : haven.bot.Cookbook.STATS)
	    cl.add(s.substring(0, 1).toUpperCase() + s.substring(1));
	int nf = 3 * haven.bot.Cookbook.STATS.length, nsplit = 2 * haven.bot.Cookbook.STATS.length;
	cl.addAll(Arrays.asList("Total", "/Hunger", "Energy %", "Mix by stat", "Ingredients", "Note"));
	int ctot = 2 + nf, cmix = ctot + 3;
	DefaultTableModel m = new DefaultTableModel(cl.toArray(new String[0]), 0) {
		public boolean isCellEditable(int r, int c) {return(false);}
		public Class<?> getColumnClass(int c) {
		    if((c >= 2) && (c < cmix)) return(Double.class);
		    if(c == cmix) return(haven.bot.Cookbook.Recipe.class);
		    return(String.class);
		}
	    };
	JTable t = new JTable(m);
	SteelLaf.header(t);
	t.setAutoCreateRowSorter(true);
	t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
	t.getColumnModel().getColumn(0).setPreferredWidth(22);
	t.getColumnModel().getColumn(1).setPreferredWidth(130);
	for(int i = 2; i < cmix; i++)
	    t.getColumnModel().getColumn(i).setPreferredWidth((i < ctot) ? 42 : 52);
	t.getColumnModel().getColumn(cmix).setPreferredWidth(150);
	t.getColumnModel().getColumn(cmix + 1).setPreferredWidth(260);
	t.getColumnModel().getColumn(cmix + 2).setPreferredWidth(160);
	/* Empty cells for FEPs a recipe hasn't; the mix as coloured pieces. */
	t.setDefaultRenderer(Double.class, new javax.swing.table.DefaultTableCellRenderer() {
		{setHorizontalAlignment(RIGHT);}
		protected void setValue(Object v) {setText(((v instanceof Double) && ((Double)v != 0)) ? String.format("%.2f", (Double)v) : "");}
	    });
	t.setDefaultRenderer(haven.bot.Cookbook.Recipe.class, (tb, v, sel, foc, r, c) -> new JComponent() {
		protected void paintComponent(Graphics g) {
		    haven.bot.Cookbook.Recipe rc = (haven.bot.Cookbook.Recipe)v;
		    int x = 4, y = 4, w = getWidth() - 8, h = getHeight() - 8;
		    g.setColor(Color.BLACK);
		    g.fillRect(x - 1, y - 1, w + 2, h + 2);
		    double sum = 0;
		    for(String s : haven.bot.Cookbook.STATS) sum += rc.statsum(s);
		    if(sum <= 0) return;
		    double acc = 0;
		    for(String s : haven.bot.Cookbook.STATS) {
			double sv = rc.statsum(s);
			if(sv <= 0) continue;
			int x0 = (int)Math.round(acc / sum * w);
			acc += sv;
			int x1 = (int)Math.round(acc / sum * w);
			g.setColor(haven.bot.Cookbook.color(s));
			g.fillRect(x + x0, y, x1 - x0, h);
		    }
		}
	    });
	{
	    javax.swing.table.TableRowSorter<DefaultTableModel> rs = new javax.swing.table.TableRowSorter<>(m);
	    rs.setComparator(cmix, Comparator.comparingDouble((haven.bot.Cookbook.Recipe r) -> r.total()));
	    t.setRowSorter(rs);
	}
	/* Both column sets are in the model; only one is shown. */
	List<javax.swing.table.TableColumn> allcols = new ArrayList<>();
	for(int i = 0; i < t.getColumnModel().getColumnCount(); i++)
	    allcols.add(t.getColumnModel().getColumn(i));
	for(int i = 2 + nsplit; i < 2 + nf; i++)
	    allcols.get(i).setPreferredWidth(56);
	java.util.function.Consumer<Boolean> showcols = comb -> {
	    javax.swing.table.TableColumnModel cm = t.getColumnModel();
	    while(cm.getColumnCount() > 0)
		cm.removeColumn(cm.getColumn(0));
	    for(int i = 0; i < allcols.size(); i++) {
		boolean split = (i >= 2) && (i < 2 + nsplit), combined = (i >= 2 + nsplit) && (i < 2 + nf);
		if((split && comb) || (combined && !comb))
		    continue;
		cm.addColumn(allcols.get(i));
	    }
	};
	JCheckBox combine = new JCheckBox("Combine +1/+2", haven.Utils.getprefb("mc-cookbook-combined", false));
	combine.setToolTipText("One column per stat: its +1 FEPs plus twice its +2 FEPs");
	combine.addActionListener(e -> {
		haven.Utils.setprefb("mc-cookbook-combined", combine.isSelected());
		showcols.accept(combine.isSelected());
	    });
	showcols.accept(combine.isSelected());
	JTextField q = new JTextField(30);
	q.setToolTipText("Name or ingredient; from:carrot; str2>3 (FEP value); int>50% (share of all FEPs); fav");
	JLabel n = new JLabel(" ");
	List<haven.bot.Cookbook.Recipe> rows = new ArrayList<>();
	Runnable fill = () -> {
	    haven.bot.Cookbook.reload();
	    List<haven.bot.Cookbook.Recipe> l = haven.bot.Cookbook.search(q.getText());
	    haven.bot.Cookbook.sort(l, "total");
	    rows.clear();
	    rows.addAll(l);
	    m.setRowCount(0);
	    for(haven.bot.Cookbook.Recipe r : l) {
		List<Object> row = new ArrayList<>(Arrays.asList(r.fav ? "★" : "", r.name));
		for(String s : haven.bot.Cookbook.STATS) {
		    row.add(r.fep(s + "1"));
		    row.add(r.fep(s + "2"));
		}
		for(String s : haven.bot.Cookbook.STATS)
		    row.add(r.statsum(s));
		row.addAll(Arrays.asList(Math.round(r.total() * 100) / 100.0, (r.hunger > 0) ? Math.round(r.total() / r.hunger * 100) / 100.0 : 0.0,
					 r.energy, r, r.ingline(), r.note));
		m.addRow(row.toArray());
	    }
	    n.setText(l.size() + " recipe(s)");
	};
	q.addActionListener(e -> fill.run());
	t.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    int v = t.getSelectedRow();
		    if((e.getClickCount() != 2) || (v < 0))
			return;
		    haven.bot.Cookbook.Recipe r = rows.get(t.convertRowIndexToModel(v));
		    JCheckBox fav = new JCheckBox("Favourite", r.fav);
		    JTextField note = new JTextField(r.note, 40);
		    JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
		    p.add(new JLabel(r.name + ": " + r.ingline()));
		    p.add(new JLabel("FEPs at q10: " + r.fepline()));
		    p.add(fav);
		    p.add(new JLabel("Note:"));
		    p.add(note);
		    if(JOptionPane.showConfirmDialog(SchedulerApp.this, p, "Recipe", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == 0) {
			haven.bot.Cookbook.setfav(r, fav.isSelected());
			haven.bot.Cookbook.setnote(r, note.getText());
			fill.run();
		    }
		}
	    });
	JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
	top.add(new JLabel("Search:"));
	top.add(q);
	top.add(button("Search", fill));
	top.add(combine);
	top.add(n);
	JLabel note = new JLabel("Click a column to sort; double-click a recipe for its favourite mark and note. Values are at quality 10.");
	note.setForeground(SteelLaf.TEXTDIM);
	JPanel p = new JPanel(new BorderLayout());
	p.add(top, BorderLayout.NORTH);
	p.add(new JScrollPane(t), BorderLayout.CENTER);
	p.add(note, BorderLayout.SOUTH);
	fill.run();
	return(p);
    }

    private void fill(JTextField f, String key) {
	String v = data.settings.getProperty(key, "");
	if(f.getText().trim().isEmpty() && !v.isEmpty() && !f.hasFocus())
	    f.setText(v);
    }

    /* A field left empty keeps what the bot set itself. */
    private void keep(String key, JTextField f) {
	if(!f.getText().trim().isEmpty())
	    data.settings.setProperty(key, f.getText().trim());
    }

    /*
     * Discord settings. Only the token is required; the rest is filled in
     * when the bot joins a server.
     */
    private JComponent discordtab() {
	JCheckBox on = new JCheckBox("On", "1".equals(data.settings.getProperty("discord.on", "")));
	JPasswordField token = new JPasswordField(24);
	JTextField owner = new JTextField(data.settings.getProperty("discord.owner", ""), 22);
	JTextField notify = new JTextField(data.settings.getProperty("discord.notify-channel", ""), 22);
	JTextField info = new JTextField(data.settings.getProperty("discord.info-channel", ""), 22);
	JTextField cmds = new JTextField(data.settings.getProperty("discord.commands-channel", ""), 22);
	JTextField daily = new JTextField(data.settings.getProperty("discord.daily", ""), 6);
	JLabel state = new JLabel(hub.state());
	new javax.swing.Timer(3000, e -> {
		state.setText(hub.state());
		fill(owner, "discord.owner");
		fill(notify, "discord.notify-channel");
		fill(info, "discord.info-channel");
		fill(cmds, "discord.commands-channel");
	}).start();
	/* A form: label, field, note per row. */
	JPanel p = new JPanel(new GridBagLayout());
	int[] row = {0};
	java.util.function.BiConsumer<String, JComponent[]> line = (label, rest) -> {
	    GridBagConstraints c = new GridBagConstraints();
	    c.gridy = row[0]++;
	    c.insets = new Insets(3, 0, 3, 8);
	    c.anchor = GridBagConstraints.WEST;
	    c.gridx = 0;
	    p.add(new JLabel(label), c);
	    for(int i = 0; i < rest.length; i++) {
		c.gridx = i + 1;
		c.fill = (i == 0) ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
		c.weightx = (i == rest.length - 1) ? 1 : 0;
		p.add(rest[i], c);
	    }
	};
	java.util.function.Function<String, JLabel> note = s -> {
	    JLabel l = new JLabel(s);
	    l.setForeground(Color.GRAY);
	    return(l);
	};
	line.accept("Discord:", new JComponent[] {on});
	line.accept("Bot token:", new JComponent[] {token, note.apply(data.settings.getProperty("discord.token", "").isEmpty()
								      ? "from the Discord developer portal, Bot page" : "saved; leave empty to keep it")});
	line.accept("Commands from:", new JComponent[] {owner, note.apply("your Discord user ID (empty: the server's owner)")});
	line.accept("Notifications channel:", new JComponent[] {notify, note.apply("runs, failures, alerts, daily summary")});
	line.accept("Information channel:", new JComponent[] {info, note.apply("harvest quality, swill totals...")});
	line.accept("Commands channel:", new JComponent[] {cmds, note.apply("type !help there")});
	line.accept("Daily summary at:", new JComponent[] {daily, note.apply("HH:MM; empty: none")});
	line.accept("", new JComponent[] {note.apply("The channels are made by the bot in a \"Haven\" category when it joins your server; change them only to use others.")});
	JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
	btns.add(button("Save and connect", () -> {
		    String t = new String(token.getPassword()).trim();
		    synchronized(data) {
			if(!t.isEmpty())
			    data.settings.setProperty("discord.token", t);
			data.settings.setProperty("discord.on", on.isSelected() ? "1" : "0");
			keep("discord.owner", owner);
			keep("discord.notify-channel", notify);
			keep("discord.info-channel", info);
			keep("discord.commands-channel", cmds);
			data.settings.setProperty("discord.daily", daily.getText().trim());
			data.save();
		    }
		    token.setText("");
		    hub.restart();
		}));
	btns.add(button("Send test messages", () -> new Thread(() -> {
		    String r = hub.test();
		    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, r));
		}).start()));
	line.accept("", new JComponent[] {btns});
	line.accept("Connection:", new JComponent[] {state});
	JLabel help = new JLabel("<html><div style='width:700px'>Setting up: in the Discord developer portal make an application, add a Bot, and switch on "
				 + "<b>Message Content Intent</b> on the Bot page. Invite it to your server (OAuth2 > URL Generator: scope <i>bot</i>; "
				 + "permissions <i>Manage Channels, View Channels, Send Messages, Attach Files, Read Message History, Create Public Threads, Send Messages in Threads, Manage Threads</i>). "
				 + "Paste the bot's token above, tick On, Save and connect: the bot makes its channels in a \"Haven\" category "
				 + "and says hello in #commands.</div></html>");
	JPanel outer = new JPanel(new BorderLayout(0, 8));
	outer.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
	outer.add(p, BorderLayout.NORTH);
	outer.add(help, BorderLayout.CENTER);
	JScrollPane sp = new JScrollPane(outer, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
	sp.setBorder(BorderFactory.createEmptyBorder());
	return(sp);
    }

    private JComponent settab() {
	JTextField client = new JTextField(data.settings.getProperty("client", ""), 40);
	JTextField java = new JTextField(data.settings.getProperty("java", ""), 40);
	JSpinner maxruns = new JSpinner(new SpinnerNumberModel(data.maxruns(), 1, 10, 1));
	JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
	p.add(new JLabel("Client folder (the one with bin\\hafen.jar). Empty: " + Launcher.clientdir(data)));
	p.add(client);
	p.add(new JLabel("Java to run the client with. Empty: " + Launcher.java(data)));
	p.add(java);
	p.add(new JLabel("Most runs at once (different accounts side by side; each game takes about 2 GB of memory):"));
	JPanel mr = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
	mr.add(maxruns);
	p.add(mr);
	JCheckBox auto = new JCheckBox("Start the Scheduler when signing in to Windows (in the tray)", Autostart.wanted(data));
	p.add(auto);
	JCheckBox hidden = new JCheckBox("Hidden runs: scheduled runs open no game window and play no sound (videos still recorded)", Launcher.hidden(data));
	p.add(hidden);
	JCheckBox hold = new JCheckBox("Wait while a character's game server is down: its runs that are due start once it is back up", !"off".equals(data.settings.getProperty("holddown", "on").trim()));
	p.add(hold);
	JLabel gs = new JLabel("Game servers: " + server.text());
	new javax.swing.Timer(3000, e -> gs.setText("Game servers: " + server.text())).start();
	p.add(gs);
	p.add(button("Save settings", () -> {
		    String err;
		    synchronized(data) {
			data.settings.setProperty("client", client.getText().trim());
			data.settings.setProperty("java", java.getText().trim());
			data.settings.setProperty("maxruns", maxruns.getValue().toString());
			data.settings.setProperty("autostart", auto.isSelected() ? "on" : "off");
			data.settings.setProperty("hidden", hidden.isSelected() ? "on" : "off");
			data.settings.setProperty("holddown", hold.isSelected() ? "on" : "off");
			data.save();
			err = Autostart.apply(data);
		    }
		    JOptionPane.showMessageDialog(this, (err == null) ? "Saved." : "Saved, but starting with Windows couldn't be set: " + err);
		}));
	JLabel ph = new JLabel("Phone app: " + phone.state());
	new javax.swing.Timer(3000, e -> ph.setText("Phone app: " + phone.state())).start();
	p.add(ph);
	JPanel pb = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
	pb.add(button("Pair a phone", () -> new Thread(() -> {
		    String r = phone.pairtext().replaceAll("[*`]", "");
		    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, r));
		}, "Pair phone").start()));
	p.add(pb);
	p.add(new JLabel("Data, tokens and run logs: " + SchedData.dir()));
	JPanel outer = new JPanel(new BorderLayout());
	outer.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
	outer.add(p, BorderLayout.NORTH);
	return(outer);
    }
}
