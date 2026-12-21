package haven.bot;

import haven.*;
import haven.bot.scripts.*;
import java.util.*;
import java.util.function.*;

/*
 * Per-character bot state: the running job, areas, route graph, recorder
 * and scheduler. One job at a time.
 */
public class BotManager {
    private static final Map<GameUI, BotManager> managers = new WeakHashMap<>();
    private static Hitboxes hitboxes;

    /* Bots available by name. Add new scripts here. */
    public static final Map<String, Supplier<Bot>> registry = new LinkedHashMap<>();
    static {
	registry.put("goto", GotoBot::new);
	registry.put("store", StoreBot::new);
	registry.put("sortq", SortQualityBot::new);
	registry.put("deposit", DepositBot::new);
	registry.put("fetch", FetchBot::new);
	registry.put("calibrate", CalibrateBot::new);
	registry.put("plow", PlowBot::new);
	registry.put("farm", FarmBot::new);
	registry.put("farmall", FarmAllBot::new);
	registry.put("farmq", QualityFarmBot::new);
	registry.put("trellisq", TrellisQualityBot::new);
	/* Manage inventory replaces Surplus to swill; old jobs naming swill run it. */
	registry.put("swill", ManageBot::new);
	registry.put("manage", ManageBot::new);
	registry.put("tidy", TidyBot::new);
	registry.put("boards", SawBot::new);
	registry.put("blocks", BlockBot::new);
	registry.put("build", BuildBot::new);
	registry.put("construct", ConstructBot::new);
	registry.put("market", MarketBot::new);
	registry.put("forage", ForageBot::new);
	registry.put("stone", StoneBot::new);
	registry.put("clay", ClayBot::new);
	registry.put("cellar", CellarBot::new);
	registry.put("cupboards", CupboardBot::new);
	registry.put("clear", ClearBot::new);
	registry.put("liftdump", LiftDump::new);
	registry.put("pickitems", PickItems::new);
	registry.put("landscape", LandscapeBot::new);
	registry.put("pave", PaveBot::new);
	registry.put("feed", FeedBot::new);
	registry.put("herd", HerdBot::new);
	registry.put("plants", PlantScanBot::new);
	registry.put("walktest", WalkTestBot::new);
	registry.put("pathtest", PathTestBot::new);
	registry.put("approach", ApproachBot::new);
	registry.put("piletest", PileTestBot::new);
	registry.put("conttest", ContainerTestBot::new);
	registry.put("gamecheck", GameCheckBot::new);
	registry.put("selftest", SelfTestBot::new);
	registry.put("footprint", FootprintBot::new);
	registry.put("trees", TreeBot::new);
	registry.put("scenario", ScenarioBot::new);
	registry.put("bed", BedBot::new);
	if(!Unfinished.on())
	    registry.keySet().removeAll(Unfinished.BOTS);
    }

    /* Hard time limit per job step, and how long a step may go without doing anything. */
    public static long steplimit = 90 * 60000L;
    public static long stalllimit = 5 * 60000L;

    public final GameUI gui;
    private final WindowLog winlog = new WindowLog();
    public final Locator lc;
    public final Areas areas;
    public final AreaOverlays overlays;
    public final NavGraph graph;
    public final Recorder recorder;
    public final Scheduler scheduler;
    private Thread thread = null;
    private String current = null;
    /* The job running now, or null. */
    public synchronized String currentjob() {return(running() ? current : null);}
    private volatile BotContext curctx = null;
    private volatile long stepstart = 0;
    private BotWindow wnd = null;

    private BotManager(GameUI gui) {
	Footprints.load();
	this.gui = gui;
	if((gui.chrid != null) && !gui.chrid.isEmpty())
	    logwho = gui.chrid;
	this.lc = new Locator(gui);
	this.areas = new Areas(gui.chrid);
	Swill.migrate(areas);
	this.overlays = new AreaOverlays(gui, areas, lc);
	this.graph = new NavGraph(gui.chrid);
	this.recorder = new Recorder(gui, lc, graph, this);
	this.scheduler = new Scheduler(gui.chrid, this);
	scheduler.start();
	/* Are the names the bots use still in the game? Once a day, in the background. */
	GameCheckBot.quick();
    }

    static synchronized Hitboxes hitboxes() {
	if(hitboxes == null)
	    hitboxes = new Hitboxes();
	return(hitboxes);
    }

    public static synchronized BotManager get(GameUI gui) {
	return(managers.computeIfAbsent(gui, BotManager::new));
    }

    /* Called when the GameUI goes away (logout, disconnect). */
    public static synchronized void shutdown(GameUI gui) {
	BotManager m = managers.remove(gui);
	if(m != null) {
	    m.gone = true;
	    m.stop();
	    try {m.overlays.clear();} catch(RuntimeException e) {}
	    m.recorder.stop();
	    m.scheduler.stop();
	}
    }

    /* Activity and log, for troubleshooting */

    private static final int LOGKEEP = 1000;	/* Long enough for a recording session (ActionLog). */
    private static final long LOGFILEMAX = 8 * 1024 * 1024;
    private final LinkedList<String> recent = new LinkedList<>();
    /* Scheduled runs keep the whole session's log for the run file. */
    private final List<String> session = new ArrayList<>();
    private static final int SESSIONMAX = 50000;
    private volatile String activity = null;
    private volatile long activityat = 0;

    /*
     * Records a line for the bot menu's activity line, its "Copy log" and
     * ~/.haven-bot/botlog.txt, without showing it in chat: for progress
     * steps such as "walking to ..." that would be noise in chat.
     */
    public void note(String msg) {
	String line = String.format("%tT %s", new Date(), msg);
	synchronized(recent) {
	    recent.add(line);
	    /* Past the cap the recorder's lines go, the job's own lines (summary, stops) are still kept. */
	    if(haven.AutoRun.on && (haven.AutoRun.record || haven.AutoRun.beta) &&
	       ((session.size() < SESSIONMAX) || (!msg.startsWith("REC ") && (session.size() < 2 * SESSIONMAX))))
		session.add(line);
	    while(recent.size() > LOGKEEP)
		recent.removeFirst();
	}
	activity = msg;
	activityat = System.currentTimeMillis();
	tofile(line);
	ManualRec.line(line);
    }

    /* Appends to botlog.txt without a bot manager (e.g. from Sync before login). */
    public static void filelog(String msg) {
	tofile(String.format("%tT %s", new Date(), msg));
    }

    /*
     * The character this client plays, put after the time on each botlog.txt
     * line ("18:27:25 [Mario] ..."): several clients on one computer write the
     * same file. Null before the first login.
     */
    private static volatile String logwho = null;

    /* The character this client plays, or null before the first login. */
    public static String logwho() {return(logwho);}

    private static void tofile(String line) {
	String who = logwho;
	if(who != null) {
	    int sp = line.indexOf(' ');
	    line = (sp < 0) ? ("[" + who + "] " + line) : (line.substring(0, sp + 1) + "[" + who + "] " + line.substring(sp + 1));
	}
	try {
	    java.nio.file.Path f = Store.dir().resolve("botlog.txt");
	    java.nio.file.Files.createDirectories(f.getParent());
	    /* Full: it becomes botlog-old.txt and a new one starts, so the hours before stay readable. */
	    if(java.nio.file.Files.exists(f) && (java.nio.file.Files.size(f) > LOGFILEMAX))
		java.nio.file.Files.move(f, f.resolveSibling("botlog-old.txt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	    java.nio.file.Files.write(f, Collections.singletonList(line), java.nio.charset.StandardCharsets.UTF_8,
				      java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
	} catch(Exception e) {
	}
    }

    /* The newest bot log line (with its time), or null. */
    public String lastline() {
	synchronized(recent) {
	    return(recent.isEmpty() ? null : recent.getLast());
	}
    }

    /* When the activity line last changed (epoch ms), 0 if never. */
    public long activitysince() {return(activityat);}

    /* What the bot is doing now and how long ago that started, or null when idle. */
    public String activity() {
	if(!running() || (activity == null))
	    return(null);
	long s = (System.currentTimeMillis() - activityat) / 1000;
	return(activity + " (" + s + "s ago)");
    }

    /* The recent bot log, ready to paste into a message. */
    public String recentlog() {
	StringBuilder b = new StringBuilder();
	b.append("MarioClient bot log, ").append(status());
	String a = activity();
	if(a != null)
	    b.append(" - now: ").append(a);
	b.append('\n');
	synchronized(recent) {
	    for(String l : (haven.AutoRun.on && !session.isEmpty()) ? session : recent)
		b.append(l).append('\n');
	}
	return(b.toString());
    }

    public void log(String msg) {
	note(msg);
	try {
	    synchronized(gui.ui) {
		gui.ui.msg("[bot] " + msg);
	    }
	} catch(RuntimeException e) {
	    /* UI may be going away. */
	}
    }

    public synchronized boolean running() {
	return((thread != null) && thread.isAlive());
    }

    public synchronized String status() {
	return(running() ? ("Running: " + current) : "Idle");
    }

    /* Jobs */

    public static class Step {
	public final String bot;
	public final Map<String, String> args;
	Step(String bot, Map<String, String> args) {this.bot = bot; this.args = args;}
    }

    /* Splits a job at ";" outside quotes. */
    public static List<String> splitjob(String job) {
	List<String> ret = new ArrayList<>();
	StringBuilder cur = new StringBuilder();
	boolean q = false;
	for(char c : job.toCharArray()) {
	    if(c == '"')
		q = !q;
	    if((c == ';') && !q) {
		ret.add(cur.toString());
		cur.setLength(0);
	    } else {
		cur.append(c);
	    }
	}
	ret.add(cur.toString());
	return(ret);
    }

    /*
     * Words of one step, split at spaces outside quotes, quotes removed:
     * farm area="Pumpkin field" mode=quality -> farm, area=Pumpkin field, mode=quality.
     */
    public static List<String> words(String step) {
	List<String> ret = new ArrayList<>();
	StringBuilder cur = new StringBuilder();
	boolean q = false, any = false;
	for(char c : step.trim().toCharArray()) {
	    if(c == '"') {
		q = !q;
		any = true;
	    } else if(Character.isWhitespace(c) && !q) {
		if(any || (cur.length() > 0))
		    ret.add(cur.toString());
		cur.setLength(0);
		any = false;
	    } else {
		cur.append(c);
	    }
	}
	if(any || (cur.length() > 0))
	    ret.add(cur.toString());
	return(ret);
    }

    /* A value for a job line: quoted if it has spaces. */
    public static String quote(String v) {
	return((v.isEmpty() || v.matches(".*[\\s;].*")) ? ("\"" + v.replace("\"", "") + "\"") : v);
    }

    /* Parses "farm area=f1 ; deposit" into steps. Throws on an unknown bot. */
    public List<Step> parsejob(String job) {
	List<Step> steps = new ArrayList<>();
	for(String part : splitjob(job)) {
	    List<String> w = words(part);
	    if(w.isEmpty())
		continue;
	    if(!registry.containsKey(w.get(0)))
		throw(new IllegalArgumentException("No such bot: " + w.get(0)));
	    Map<String, String> args = new LinkedHashMap<>();
	    for(int i = 1; i < w.size(); i++) {
		int eq = w.get(i).indexOf('=');
		if(eq > 0)
		    args.put(w.get(i).substring(0, eq), w.get(i).substring(eq + 1));
		else
		    args.put(w.get(i), "");
	    }
	    if(Unfinished.hidden(w.get(0), args))
		throw(new IllegalArgumentException("No such bot: " + part.trim()));
	    steps.add(new Step(w.get(0), args));
	}
	if(steps.isEmpty())
	    throw(new IllegalArgumentException("Empty job"));
	return(steps);
    }

    public synchronized boolean startjob(String job) {
	List<Step> steps;
	try {
	    steps = parsejob(job);
	} catch(IllegalArgumentException e) {
	    log(e.getMessage());
	    return(false);
	}
	if(running()) {
	    log("Already running " + current + "; stop it first.");
	    return(false);
	}
	if(shuttingdown() != null) {
	    log("The server announced a restart: no new jobs until it is back");
	    return(false);
	}
	current = job.trim();
	note("Job started: " + current);
	FullLooks.newrun();	/* what earlier runs opened and found full is checked afresh */
	thread = new HackThread(() -> runsteps(steps), "Bot: " + current);
	thread.setDaemon(true);
	thread.start();
	return(true);
    }


    /*
     * Runs a short hand-started action (sorting an inventory, an equip set)
     * on its own thread with a BotContext; one at a time, and never while a
     * job runs, so two things never use the cursor at once.
     */
    private Thread quickthread = null;

    /* No job and no quick action running. */
    public synchronized boolean idle() {
	return(!running() && ((quickthread == null) || !quickthread.isAlive()));
    }

    public synchronized boolean quick(String what, java.util.function.Consumer<BotContext> act) {
	if(running()) {
	    gui.ui.msg(what + ": a bot is running; stop it first.");
	    return(false);
	}
	if((quickthread != null) && quickthread.isAlive()) {
	    gui.ui.msg(what + ": still busy with the last one.");
	    return(false);
	}
	quickthread = new HackThread(() -> {
		BotContext ctx = new BotContext(gui, this);
		try {
		    act.accept(ctx);
		} catch(BotContext.Stopped e) {
		} catch(Exception e) {
		    e.printStackTrace(Debug.log);
		    log(what + " failed: " + e.getMessage());
		}
	}, "Quick: " + what);
	quickthread.setDaemon(true);
	quickthread.start();
	return(true);
    }
    /*
     * Runs one step on the current thread, with logging and the watchdog's
     * timing. A failure is cleaned up after (menus closed, cursor emptied)
     * and rethrown; being stopped throws BotContext.Stopped.
     */
    public void runstep(Step st) throws Exception {
	Bot bot = registry.get(st.bot).get();
	BotContext ctx = new BotContext(gui, this);
	ctx.watch = new Danger.Watch();
	/* Inside a scenario the first step's start counts: what it gained isn't owned. */
	if(curctx != null)
	    ctx.protect.putAll(curctx.protect);
	else
	    ctx.protectowned();
	BotContext prev = curctx;
	long prevstart = stepstart;
	/* net=NAME keeps the step to that network's routes and areas; a step inside a scenario keeps the scenario's. */
	java.util.function.Predicate<Areas.Area> prevscope = areas.scope();
	String net = Bot.rest(st.args, "net").trim();
	if(!net.isEmpty()) {
	    if(!graph.networks().contains(net))
		throw(new IllegalArgumentException("No route network called " + net + " (Waypoints window)"));
	    ctx.nets.add(net);
	    areas.scope(Networks.scope(ctx.nets, graph, lc));
	} else if(prev != null) {
	    ctx.nets.addAll(prev.nets);
	}
	if(Bot.arg(st.args, "tools", "no").toLowerCase().startsWith("y") && (BotParams.TOOLKINDS.get(st.bot) != null)) {
	    for(String k : BotParams.TOOLKINDS.get(st.bot))
		ctx.toolpicks.put(k, Bot.arg(st.args, "t" + k, ""));
	}
	if(!st.bot.equals("bed") && wantsbed(st))
	    bedwanted = true;
	curctx = ctx;
	stepstart = System.currentTimeMillis();
	if(prev == null)
	    Timing.start();
	log("Started " + st.bot);
	try {
	    bot.run(ctx, st.args);
	    log("Finished " + st.bot);
	} catch(BotContext.Stopped e) {
	    log("Stopped " + st.bot);
	    throw(e);
	} catch(Exception e) {
	    e.printStackTrace(Debug.log);
	    log(st.bot + " failed: " + e.getMessage());
	    /* Get out of any half-done state before whatever comes next. */
	    ctx.cleanup = true;
	    try {ctx.reset();} catch(Throwable t2) {}
	    throw(e);
	} finally {
	    /* Tools taken from Tool storage go back, and the hands are put back as they were. */
	    ctx.cleanup = true;
	    try {
		haven.bot.scripts.Tools.finish(ctx);
	    } catch(BotContext.Stopped e) {
	    } catch(Exception e) {
		log("Putting the tools back failed: " + e.getMessage());
	    }
	    /* The step is over: a storage area it was checked in at is free for the next character. */
	    if(prev == null)
		Team.checkout();
	    if(!net.isEmpty())
		areas.scope(prevscope);
	    curctx = prev;
	    stepstart = (prev != null) ? System.currentTimeMillis() : prevstart;
	    /* Where the job's time went, once the outermost step ends. */
	    String tr = (prev == null) ? Timing.report() : null;
	    if(tr != null)
		note(tr);
	}
    }

    /* The character has logged out or been disconnected: this manager is finished. */
    public volatile boolean gone = false;

    /* Called just before the bot logs the character out (going to bed): last looks at the character. */
    public final List<Runnable> onlogout = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void beforelogout() {
	for(Runnable r : onlogout) {
	    try {
		r.run();
	    } catch(Throwable t) {
		t.printStackTrace(Debug.log);
	    }
	}
    }

    /*
     * Going to bed when the job ends: a step run with "Go to bed when finished" on (bed=yes, or its bot's
     * default), or a trip refused for want of Travel Weariness (always, owner 2026-12-18).
     */
    private volatile boolean bedwanted = false;
    /* Steps run before going to bed, e.g. storing what a job that ended early still carries (ClayBot). */
    public final List<Step> beforebed = new java.util.concurrent.CopyOnWriteArrayList<>();
    public volatile boolean weary = false;

    static boolean wantsbed(Step st) {
	String v = st.args.get("bed");
	if(v == null) {
	    BotParams.Bot b = BotParams.get(st.bot);
	    if(b != null) {
		for(BotParams.P p : b.params) {
		    if(p.name.equals("bed"))
			v = p.def;
		}
	    }
	}
	return((v != null) && v.toLowerCase().startsWith("y"));
    }

    /* How the last job ended (null while running or before any), and who wants to know. */
    public volatile Boolean lastok = null;
    public final List<java.util.function.Consumer<Boolean>> onjobend = new java.util.concurrent.CopyOnWriteArrayList<>();

    private void runsteps(List<Step> steps) {
	boolean ok = true, stopped = false;
	lastok = null;
	bedwanted = false;
	weary = false;
	beforebed.clear();
	try {
	    for(Step st : steps) {
		/* A server restart was announced: no further steps, and no going to bed. */
		if(shuttingdown() != null) {
		    ok = false;
		    stopped = true;
		    break;
		}
		try {
		    runstep(st);
		} catch(BotContext.Stopped e) {
		    ok = false;
		    stopped = true;
		    break;
		} catch(Throwable t) {
		    ok = false;
		    if(shuttingdown() != null) {
			stopped = true;
			break;
		    }
		    if(!st.args.containsKey("continue"))
			break;
		}
		/* Gone to bed (a bed step): logged out, nothing more can run. */
		if(gone)
		    break;
		if(Thread.currentThread().isInterrupted()) {
		    ok = false;
		    stopped = true;
		    break;
		}
	    }
	    /* Not after a stop by hand or a logout: the character goes to bed once the work is over. */
	    if(!stopped && !gone && (bedwanted || weary)) {
		if(weary && !bedwanted)
		    log("Not enough Travel Weariness left: going to bed to clear it");
		for(Step b : new ArrayList<>(beforebed)) {
		    try {
			runstep(b);
		    } catch(Throwable t) {
			log("Before bed, " + b.bot + " failed: " + t.getMessage());
		    }
		}
		try {
		    runstep(new Step("bed", new LinkedHashMap<>()));
		} catch(Throwable t) {
		}
	    }
	} finally {
	    lastok = ok;
	    note("Job " + (ok ? "finished" : "ended with a failure or stop") + ": " + current);
	    for(java.util.function.Consumer<Boolean> cb : onjobend) {
		try {
		    cb.accept(ok);
		} catch(Throwable t) {
		    t.printStackTrace(Debug.log);
		}
	    }
	}
    }

    public synchronized void stop() {
	if(thread != null)
	    thread.interrupt();
	if(quickthread != null)
	    quickthread.interrupt();
    }

    /* Stops a step that has run too long or stopped acting. Called periodically by the scheduler. */
    void watchdog() {
	BotContext ctx = curctx;
	if((ctx == null) || !running())
	    return;
	long now = System.currentTimeMillis();
	/* Started by hand (no schedule): no time limit, only the check for a step that stopped acting. */
	if(!Notify.RUN.isEmpty() && (now - stepstart > steplimit)) {
	    log("Step exceeded time limit; stopping it");
	    stop();
	} else if(now - ctx.lastaction() > stalllimit) {
	    log("Step has done nothing for a while; stopping it");
	    stop();
	}
    }

    /* Server restarts */

    /*
     * The server's "Shutdown" window (owner, 2026-12-21: the devs post one before a restart, and every bot
     * must stop what it is doing and get to a stopping point). Kept once seen, also after it is dismissed:
     * the running job ends at its next check (BotContext.serverdown), no new job starts, and the client's
     * own schedule waits. The game session closes with the restart, which ends this manager; the notice
     * lapses after SHUTDOWNHOLD in case the restart never came.
     */
    private volatile String shutdown = null;
    private volatile long shutdownat = 0;
    private Window shutdownwin = null;
    static final long SHUTDOWNHOLD = 30 * 60000L;

    /* Why the server is restarting ("" when the window gave no reason) while a restart is announced, else null. */
    public String shuttingdown() {
	String s = shutdown;
	if((s == null) || (System.currentTimeMillis() - shutdownat > SHUTDOWNHOLD))
	    return(null);
	return(s);
    }

    /* On the UI thread: a new Shutdown window sets the notice. */
    private void shutdowntick() {
	String cap = GameFacts.s("win.shutdown");
	Window w = null;
	for(Window c : gui.children(Window.class)) {
	    if(cap.equals(c.cap) && c.visible())
		w = c;
	}
	if((w == null) || (w == shutdownwin))
	    return;
	shutdownwin = w;
	List<String> parts = new ArrayList<>();
	for(Label l : w.children(Label.class)) {
	    String t = (l.texts == null) ? "" : l.texts.trim();
	    /* The countdown's own caption says nothing on its own. */
	    if(!t.isEmpty() && !t.toLowerCase().startsWith("time remaining"))
		parts.add(t);
	}
	String why = String.join(" ", parts);
	boolean first = (shuttingdown() == null);
	shutdown = why;
	shutdownat = System.currentTimeMillis();
	haven.AutoRun.shutdown = why;
	note("Server restart announced" + (why.isEmpty() ? "" : ": " + why));
	if(first && running()) {
	    log("The server announced a restart: ending " + current + " at a safe point; no new jobs until it is back");
	    Notify.post("shutdown", "🔌 **" + current + ": server restart**",
			"The server announced a restart" + (why.isEmpty() ? "" : " (" + why + ")") + ". The job ends at a safe point: whatever is on the cursor goes back in the inventory and tools go back. Nothing new starts until the server is back.");
	}
    }

    /* Areas and places */

    /* Called from GameUI.tick on the UI thread. */
    private double areat = 0;

    /* Every few seconds: areas changed elsewhere (the Scheduler's Areas tab) are read again. */
    private void areatick(double dt) {
	areat += dt;
	if(areat < 4)
	    return;
	areat = 0;
	areas.refresh();
    }

    public void tick(double dt) {
	try {
	    overlays.tick(dt);
	    shutdowntick();
	    winlog.tick(this, dt);
	    ActionLog.tick(this, dt);
	    RosterMarks.tick(gui, dt);
	    Notify.tick(this, dt);
	    Ledger.tick(this, dt);
	    LookWatch.tick(this, dt);
	    TreeWatch.tick(this, dt);
	    ToolLib.tick(this, dt);
	    GroupWatch.tick(this, dt);
	    Needs.handtick(this, dt);
	    areatick(dt);
	} catch(RuntimeException e) {
	    /* Never let bot drawing break the game UI. */
	}
    }

    /* Lets the user drag out a tile rectangle on the map and saves it as a new area. */
    public void newarea(String name, java.util.function.Consumer<Areas.Area> done) {
	if(name.isEmpty()) {
	    log("Type a name for the new area first");
	    return;
	}
	if(areas.byname(name) != null) {
	    log("There is already an area named \"" + name + "\"");
	    return;
	}
	log("Drag on the map to draw area \"" + name + "\"");
	gui.map.localselect(t -> {
		try {
		    Areas.Area a = areas.create(lc, name, t);
		    log(String.format("Area \"%s\" created: %dx%d tiles", name, t.sz().x, t.sz().y));
		    if(done != null)
			done.accept(a);
		} catch(Loading l) {
		    log("Map not loaded there yet; try again.");
		}
	    });
    }

    /* Lets the user drag out a new rectangle for an existing area. */
    public void redrawarea(Areas.Area a) {
	log("Drag on the map to redraw area \"" + a.name + "\"");
	gui.map.localselect(t -> {
		try {
		    areas.redraw(lc, a, t);
		    log(String.format("Area \"%s\" redrawn: %dx%d tiles", a.name, t.sz().x, t.sz().y));
		} catch(Loading l) {
		    log("Map not loaded there yet; try again.");
		}
	    });
    }

    /* Painting an area tile by tile (Paint tiles in the Areas window). */
    private TilePainter painter = null;
    private Areas.Area painting = null;

    /* The area being painted, or null. */
    public Areas.Area painting() {
	if((painter != null) && !painter.active()) {
	    painter.stop();
	    painter = null;
	    painting = null;
	}
	return(painting);
    }

    public void paintarea(Areas.Area a) {
	stoppaint();
	painting = a;
	painter = new TilePainter(gui.map, (tiles, add) -> {
		try {
		    if(!areas.paint(lc, a, tiles, add)) {
			log(add ? "Area \"" + a.name + "\" isn't on the loaded map; go nearer and try again."
			    : "That would leave area \"" + a.name + "\" with no tiles; delete it instead.");
			return;
		    }
		    overlays.refresh();
		} catch(Loading l) {
		    log("Map not loaded there yet; try again.");
		}
	    });
	log("Painting area \"" + a.name + "\": left-drag adds tiles, right-drag removes them, Shift+drag fills a rectangle. Press Done painting to stop.");
    }

    public void stoppaint() {
	if(painter != null)
	    painter.stop();
	painter = null;
	painting = null;
    }

    private AreaWindow awnd = null;
    public void openareas() {
	synchronized(gui.ui) {
	    if((awnd == null) || (awnd.parent == null))
		awnd = Fit.place(gui.add(new AreaWindow(this), Utils.getprefc("wndc-botareas", UI.scale(250, 150))));
	    else
		awnd.raise();
	}
    }

    /* Saves the player's current position as a named place in the route graph. */
    public void saveplace(String name) {
	if(name.isEmpty()) {
	    log("Give the place a name");
	    return;
	}
	try {
	    NavGraph.Node n = graph.nearoradd(lc, lc.here(), 0.5);
	    graph.name(n, name);
	    log("Saved place \"" + name + "\"");
	} catch(Loading l) {
	    log("Map not loaded yet; try again.");
	}
    }

    public void openwindow() {
	synchronized(gui.ui) {
	    if((wnd == null) || (wnd.parent == null)) {
		wnd = Fit.place(gui.add(new BotWindow(this), Utils.getprefc("wndc-bot", UI.scale(200, 200))));
	    } else {
		wnd.raise();
	    }
	}
    }

    /* Console */

    /* :bot                     open the menu
     * :bot run JOB             e.g. :bot run farm area=f1 ; deposit
     * :bot stop
     * :bot area NAME          draw a new area
     * :bot areas              open the areas window
     * :bot place NAME          save current position as a place
     * :bot goto NAME           walk to a place or area
     * :bot record on|off
     * :bot sched every 60 JOB | sched daily 06:30 JOB | unsched ID
     * :bot list
     * :bot near [TILES]        objects around the character: names and stages */
    /*
     * :bot near [TILES]: logs objects within TILES tiles (default 2) with
     * resource name and stage, and the cursor item.
     */
    private void near(String rest) {
	double r = 2;
	try {
	    if(!rest.trim().isEmpty())
		r = Double.parseDouble(rest.trim());
	} catch(NumberFormatException e) {
	}
	Gob pl = gui.map.player();
	if(pl == null) {
	    log("Not in the world yet");
	    return;
	}
	List<Gob> near = new ArrayList<>();
	synchronized(gui.ui.sess.glob.oc) {
	    for(Gob g : gui.ui.sess.glob.oc) {
		if((g != pl) && (g.rc.dist(pl.rc) <= r * MCache.tilesz.x))
		    near.add(g);
	    }
	}
	near.sort(Comparator.comparingDouble(g -> g.rc.dist(pl.rc)));
	log(String.format("Within %s tiles: %d object(s)", (r == Math.floor(r)) ? Integer.toString((int)r) : Double.toString(r), near.size()));
	for(Gob g : near.subList(0, Math.min(near.size(), 25))) {
	    String res = BotContext.resname(g);
	    log(String.format("  %s  stage/marker %d  (%.1f tiles away)", (res == null) ? "(still loading)" : res,
			      BotContext.marker(g), g.rc.dist(pl.rc) / MCache.tilesz.x));
	}
	if(near.size() > 25)
	    log("  ... and " + (near.size() - 25) + " more");
	WItem h = gui.vhand;
	if(h != null)
	    log("Holding: " + BotContext.itemname(h));
    }

    public void console(String[] args) {
	String cmd = (args.length > 1) ? args[1] : "";
	String rest = (args.length > 2) ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "";
	try {
	    switch(cmd) {
	    case "": openwindow(); break;
	    case "run": startjob(rest); break;
	    case "stop": stop(); break;
	    case "area": newarea(rest, null); break;
	    case "areas": openareas(); break;
	    case "place": saveplace(rest); break;
	    case "goto": startjob("goto to=" + rest); break;
	    case "record":
		if(rest.equals("off")) recorder.stop(); else recorder.start();
		break;
	    case "sched":
		log("Scheduled " + scheduler.add(rest).describe());
		break;
	    case "unsched": scheduler.remove(Integer.parseInt(rest)); break;
	    case "near": near(rest); break;
	    case "list":
		log("Bots: " + String.join(", ", registry.keySet()));
		for(Areas.Area a : areas.all())
		    log("Area " + a.describe());
		log("Places: " + String.join(", ", graph.names()));
		for(Scheduler.Entry e : scheduler.entries())
		    log(e.describe());
		break;
	    default:
		log("Usage: :bot [run JOB | stop | area N | areas | place N | goto N | record on|off | sched ... | list | near [TILES]]");
	    }
	} catch(RuntimeException e) {
	    log("Error: " + e.getMessage());
	}
    }
}
