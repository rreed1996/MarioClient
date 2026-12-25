package haven.sched;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import haven.bot.*;
import haven.bot.scripts.ScenarioBot;

/*
 * The phone app's side of the Scheduler, through the shared setup's Supabase project
 * (etc/phone/setup.sql). Asks for commands every 10 s, every 2 s while a phone is looking,
 * and sends what the phone shows when it changes. Only outgoing connections.
 */
public class PhoneRemote {
    private final SchedulerApp app;
    private final SchedData data;
    private final DiscordHub hub;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ExecutorService work = Executors.newCachedThreadPool(r -> {
	    Thread t = new Thread(r, "Phone command");
	    t.setDaemon(true);
	    return(t);
	});
    private final PhoneItems items;
    private final PhoneOrders orders;
    private final PhoneAreas areas;
    private final PhoneSettings settings;
    private final PhoneLearned learned;
    private final Map<String, String> sent = new HashMap<>();
    private volatile String state = "starting";
    private String url = "", key = "";
    private final String computer = computer();

    PhoneRemote(SchedulerApp app, SchedData data, DiscordHub hub) {
	this.app = app;
	this.data = data;
	this.hub = hub;
	this.items = new PhoneItems(data);
	this.orders = new PhoneOrders(app, data, hub);
	this.areas = new PhoneAreas(data);
	this.learned = new PhoneLearned(app);
	this.settings = new PhoneSettings(app, data, hub);
    }

    String state() {return(state);}

    private static String computer() {
	String n = System.getenv("COMPUTERNAME");
	if((n != null) && !n.isEmpty())
	    return(n);
	try {
	    return(java.net.InetAddress.getLocalHost().getHostName());
	} catch(IOException e) {
	    return("computer");
	}
    }

    void start() {
	Thread t = new Thread(this::loop, "Phone remote");
	t.setDaemon(true);
	t.start();
    }

    /* The database */

    private static class Refused extends IOException {
	final int code;
	Refused(int code, String msg) {super(msg); this.code = code;}
    }

    private boolean setup() {
	Properties p = Sync.settings();
	url = p.getProperty("url", "").trim();
	key = p.getProperty("secret", "").trim();
	return(!url.isEmpty() && !key.isEmpty());
    }

    private Object call(String method, String path, Object body, String prefer) throws IOException, InterruptedException {
	HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url + "/rest/v1/" + path)).timeout(Duration.ofSeconds(30))
	    .header("apikey", key).header("Content-Type", "application/json");
	if(prefer != null)
	    b.header("Prefer", prefer);
	b.method(method, (body == null) ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8));
	HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
	if(r.statusCode() / 100 != 2)
	    throw(new Refused(r.statusCode(), "the database said " + r.statusCode() + ": " + r.body()));
	return(r.body().trim().isEmpty() ? null : Json.parse(r.body()));
    }

    private volatile long fullat = 0;

    private void loop() {
	int fails = 0;
	while(true) {
	    long wait = 10000;
	    try {
		if(!setup()) {
		    state = "needs the shared setup (game: Custom settings > Shared setup)";
		    wait = 60000;
		} else {
		    Map<String, Object> r = Json.obj(call("POST", "rpc/remote_beat", Json.map("p_computer", computer), null));
		    boolean looking = Boolean.TRUE.equals(r.get("looking"));
		    Object cmds = r.get("commands");
		    if(cmds instanceof List) {
			for(Object c : (List<?>)cmds)
			    take(Json.obj(c));
		    }
		    /* Nobody looking: kept fresh once a minute, for the first look. */
		    long now = System.currentTimeMillis();
		    if(looking || (now - fullat > 60000)) {
			push("status", this::status);
			push("schedules", this::schedules);
			push("runs", this::runs);
			push("scenarios", this::scenarios);
			push("orders", orders::orders);
			push("areas", areas::areas);
			push("botsettings", settings::sections);
			if(now - fullat > 60000) {
			    areas.reload();
			    GameFacts.reload();
			    push("areaforms", areas::forms);
			    push("forms", this::forms);
			    items.reload();
			    push("characters", items::characters);
			    push("storage", items::storage);
			    push("orderitems", orders::items);
			    push("learned", learned::kinds);
			    fullat = now;
			}
		    }
		    state = "ready (this computer is \"" + computer + "\")" + (looking ? ", a phone is connected" : "");
		    fails = 0;
		    wait = looking ? 2000 : 10000;
		}
	    } catch(InterruptedException e) {
		return;
	    } catch(Refused e) {
		state = (e.code == 404) ? "the database isn't set up for the phone yet (etc/phone/setup.sql in Supabase's SQL Editor)" : e.getMessage();
		wait = 60000;
	    } catch(Exception e) {
		state = "offline: " + ((e.getMessage() == null) ? e.getClass().getSimpleName() : e.getMessage());
		wait = Math.min(60000, 5000L << Math.min(4, fails++));
	    }
	    try {
		Thread.sleep(wait);
	    } catch(InterruptedException e) {
		return;
	    }
	}
    }

    private void push(String part, Callable<Object> what) throws IOException, InterruptedException {
	Object v;
	try {
	    v = what.call();
	} catch(Exception e) {
	    e.printStackTrace();
	    return;
	}
	String text = Json.write(v);
	if(text.equals(sent.get(part)))
	    return;
	call("POST", "remote_state?on_conflict=computer,part",
	     Json.map("computer", computer, "part", part, "value", v, "changed", "now"), "resolution=merge-duplicates,return=minimal");
	sent.put(part, text);
    }

    /* What the phone shows */

    private Object status() {
	List<Object> rs = new ArrayList<>(), gs = new ArrayList<>();
	List<SchedData.Schedule> going = app.runs();
	List<String> log = (going.size() == 1) ? DiscordHub.tail(Store.dir().resolve("botlog.txt"), 1) : Collections.emptyList();
	for(SchedData.Schedule s : going)
	    rs.add(Json.map("id", s.id, "title", DiscordHub.shortjob(s.job, 60), "account", s.account, "chr", s.chr, "started", s.last,
			    "now", log.isEmpty() ? "" : log.get(0)));
	for(DiscordHub.Game g : DiscordHub.gamelist()) {
	    if(System.currentTimeMillis() - g.seen < 90000)
		gs.add(Json.map("pid", g.pid, "chr", g.chr, "run", g.run));
	}
	return(Json.map("build", hub.startbuild.replaceFirst(" \\([^()]*ago\\)$", ""), "updating", hub.updating(), "maxruns", data.maxruns(), "runs", rs, "games", gs,
			"version", Updater.kind(data), "beta", version("beta"), "stable", version("stable"),
			"sync", Json.map("can", SchedulerApp.cansync(), "now", app.syncing, "waiting", app.syncwait, "at", app.syncedat, "last", app.syncsaid),
			"servers", servers(), "players", app.server.users(), "waiting", app.waiting,
			"update", Json.map("now", hub.updnow, "waiting", hub.updating(), "last", hub.updlast, "failed", hub.updfailed)));
    }

    private final Map<String, Object[]> phoned = new HashMap<>();

    /* A version's folder ("" if none is remembered), and whether its build can talk to the phone (looked up again when rebuilt). */
    private Map<String, Object> version(String name) {
	String f = data.settings.getProperty(name + "client", "");
	boolean has = false;
	if(!f.isEmpty()) {
	    try {
		Path jar = Paths.get(f).resolve("bin").resolve("hafen.jar");
		String k = jar + " " + jar.toFile().lastModified();
		Object[] c = phoned.get(name);
		if((c == null) || !c[0].equals(k))
		    phoned.put(name, c = new Object[] {k, Updater.hasphone(Paths.get(f))});
		has = (Boolean)c[1];
	    } catch(InvalidPathException e) {
	    }
	}
	return(Json.map("folder", f, "phone", has));
    }

    /* The game servers: the world's name, the state as the feed says it and in words. */
    private List<Object> servers() {
	List<Object> ret = new ArrayList<>();
	for(String s : app.server.servers())
	    ret.add(Json.map("id", s, "name", ServerStatus.worldname(s), "state", app.server.state(s), "text", ServerStatus.text(app.server.state(s))));
	return(ret);
    }

    private Object schedules() {
	List<Object> ret = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Schedule s : data.schedules) {
		List<String> w = BotManager.words(s.job);
		Map<String, String> v = BotParams.values(s.job);
		long next = 0;
		try {
		    long n = SchedData.next(s.when, s.last, System.currentTimeMillis());
		    next = (n == Long.MAX_VALUE) ? 0 : n;
		} catch(RuntimeException e) {
		}
		List<Object> helpers = new ArrayList<>();
		for(String[] h : SchedData.helpers(s.helpers))
		    helpers.add(Json.map("account", h[0], "chr", h[1]));
		ret.add(Json.map("id", s.id, "on", s.on, "account", s.account, "chr", s.chr, "when", s.when, "job", s.job,
				 "title", DiscordHub.shortjob(s.job, 60), "bot", w.isEmpty() ? "" : w.get(0), "values", (v == null) ? new HashMap<>() : v,
				 "limit", s.limit, "record", s.record, "wait", s.waitbusy, "temp", s.temp, "next", next, "running", app.isrunning(s),
				 "server", app.serverof(s), "held", app.held(s), "helpers", helpers));
	    }
	}
	return(ret);
    }

    private Object runs() {
	List<Object> ret = new ArrayList<>();
	Path dir = SchedData.dir().resolve("runs");
	for(String[] h : SchedData.history()) {
	    if(ret.size() >= 40)
		break;
	    String file = (h.length > 6) ? h[6] : "";
	    try {
		ret.add(Json.map("start", Long.parseLong(h[0]), "end", Long.parseLong(h[1]), "id", Integer.parseInt(h[2]), "who", h[3],
				 "ok", h[4].equals("OK"), "msg", h[5], "file", file, "picture", !file.isEmpty() && Files.exists(dir.resolve(picof(file)))));
	    } catch(RuntimeException e) {
	    }
	}
	return(ret);
    }

    private static String picof(String file) {return(file.replaceFirst("\\.txt$", "") + ".png");}

    /* Every scenario with its steps. A step is its line, and its bot and values when it is one plain job. */
    private Object scenarios() {
	List<Object> ret = new ArrayList<>();
	for(Scenarios.Scenario s : Scenarios.current().all()) {
	    List<Object> steps = new ArrayList<>();
	    for(String st : s.steps) {
		List<String> w = BotManager.words(st);
		String bot = w.isEmpty() ? "" : w.get(0);
		boolean plain = (BotParams.get(bot) != null) && (BotManager.splitjob(st).size() == 1);
		steps.add(Json.map("line", st, "bot", plain ? bot : "", "values", plain ? BotParams.values(st) : new HashMap<>()));
	    }
	    List<Object> used = new ArrayList<>();
	    synchronized(data) {
		for(SchedData.Schedule sc : data.schedules) {
		    if(runs(sc.job, s))
			used.add(sc.id);
		}
	    }
	    ret.add(Json.map("id", s.id, "rev", rev(s), "name", s.name, "stop", s.stoponfail, "steps", steps, "vars", new ArrayList<>(vars(s)), "schedules", used));
	}
	return(ret);
    }

    /* Changes when the scenario does, so a phone can't save over a change it hasn't seen. */
    private static String rev(Scenarios.Scenario s) {
	return(Integer.toHexString(Objects.hash(s.name, s.stoponfail, s.steps)));
    }

    private static Set<String> vars(Scenarios.Scenario s) {
	Set<String> ret = new TreeSet<>();
	for(String st : s.steps)
	    ret.addAll(ScenarioBot.variables(st));
	return(ret);
    }

    /* Does this job run scenario s? */
    private static boolean runs(String job, Scenarios.Scenario s) {
	List<String> w = BotManager.words(job);
	if(w.isEmpty() || !w.get(0).equals("scenario"))
	    return(false);
	Map<String, String> v = BotParams.values(job);
	return(v.containsKey("id") ? v.get("id").equals(Integer.toString(s.id)) : v.getOrDefault("name", "").trim().equalsIgnoreCase(s.name));
    }

    /* What the schedule form needs: bots with their settings, scenarios with their variables, characters, and the lists to pick from. */
    private Object forms() {
	List<Areas.Area> areas;
	try {
	    areas = new Areas("Scheduler").all();
	} catch(RuntimeException e) {
	    areas = new ArrayList<>();
	}
	Map<String, Object> lists = new TreeMap<>();
	lists.put("area", areanames(areas, null));
	List<Object> bots = new ArrayList<>();
	for(BotParams.Bot b : BotParams.all()) {
	    if(Unfinished.hidden(b.id, null))
		continue;
	    List<Object> ps = new ArrayList<>();
	    for(BotParams.P p : b.params) {
		String list = "";
		switch(p.kind) {
		case AREA:
		    list = (p.role == null) ? "area" : ("area:" + p.role);
		    if(!lists.containsKey(list))
			lists.put(list, areanames(areas, p.role));
		    break;
		case SCENARIO:
		    list = "scenario";
		    break;
		case STONE:
		    list = "stone";
		    if(!lists.containsKey(list))
			lists.put(list, new ArrayList<>(Paving.stonenames(areas)));
		    break;
		case WOOD:
		    list = "wood";
		    if(!lists.containsKey(list)) {
			Trees.reload();
			lists.put(list, new ArrayList<>(Trees.kindnames()));
		    }
		    break;
		case TOOL:
		    list = "tool";
		    if(!lists.containsKey(list)) {
			ToolLib.reload();
			lists.put(list, new ArrayList<>(ToolLib.names()));
		    }
		    break;
		default:
		}
		ps.add(Json.map("name", p.name, "label", p.label, "desc", p.desc, "kind", p.kind.name().toLowerCase(Locale.ROOT), "def", p.def,
				"required", p.required, "choices", Arrays.asList(p.choices), "list", list));
	    }
	    bots.add(Json.map("id", b.id, "title", b.title, "desc", b.desc, "params", ps));
	}
	List<Object> scens = new ArrayList<>();
	List<String> names = new ArrayList<>();
	for(Scenarios.Scenario s : Scenarios.current().all()) {
	    Set<String> vars = new TreeSet<>();
	    for(String st : s.steps)
		vars.addAll(ScenarioBot.variables(st));
	    names.add(s.name);
	    scens.add(Json.map("name", s.name, "vars", new ArrayList<>(vars)));
	}
	lists.put("scenario", names);
	List<Object> accts = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Account a : data.accounts) {
		Map<String, Object> worlds = new TreeMap<>();
		for(String c : a.chars) {
		    String w = CharWorlds.of(a.user, c);
		    if(!w.isEmpty())
			worlds.put(c, ServerStatus.server(w));
		}
		accts.add(Json.map("name", a.name, "chars", new ArrayList<>(a.chars), "servers", worlds));
	    }
	}
	return(Json.map("bots", bots, "scenarios", scens, "accounts", accts, "lists", lists));
    }

    private static List<String> areanames(List<Areas.Area> areas, String role) {
	Set<String> ret = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	for(Areas.Area a : areas) {
	    if((role == null) || a.has(role, null))
		ret.add(a.name);
	}
	return(new ArrayList<>(ret));
    }

    /* Commands */

    private static class Answer {
	final String text, picture;
	Answer(String text, String picture) {this.text = text; this.picture = picture;}
    }

    private void take(Map<String, Object> c) {
	String id = Json.str(c.get("id"));
	work.execute(() -> {
		boolean ok = true;
		Answer a;
		try {
		    a = run(Json.str(c.get("action")), Json.obj(c.get("args")));
		} catch(Exception e) {
		    ok = false;
		    a = new Answer((e.getMessage() == null) ? e.toString() : e.getMessage().replaceAll(" \\(`![^)]*\\)", "").replace("`", ""), null);
		}
		answer(id, ok, a);
	    });
    }

    private void answer(String id, boolean ok, Answer a) {
	Map<String, Object> row = Json.map("state", ok ? "done" : "failed", "answer", a.text, "picture", a.picture, "ended", "now");
	for(int i = 0; i < 4; i++) {
	    try {
		call("PATCH", "remote_commands?id=eq." + id, row, "return=minimal");
		return;
	    } catch(InterruptedException e) {
		return;
	    } catch(IOException e) {
		try {
		    Thread.sleep(2000L << i);
		} catch(InterruptedException e2) {
		    return;
		}
	    }
	}
	System.err.println("Phone: the answer to a command couldn't be sent");
    }

    private static String plain(String s) {return(s.replaceAll("[*`]", ""));}

    private static String arg(Map<String, Object> a, String k) {
	Object v = a.get(k);
	if(v instanceof Double)
	    return(Long.toString(((Double)v).longValue()));
	return((v == null) ? "" : v.toString().trim());
    }

    private Answer run(String action, Map<String, Object> a) throws Exception {
	switch(action) {
	case "run": {
	    SchedData.Schedule s = hub.byid(arg(a, "id"));
	    if(hub.updating())
		throw(new IllegalStateException("Not started: an update is waiting for the runs to end"));
	    String why = app.start(s);
	    if(why != null)
		throw(new IllegalStateException("Not started: " + why));
	    return(new Answer("Starting #" + s.id, null));
	}
	case "stop": {
	    SchedData.Schedule s = hub.byid(arg(a, "id"));
	    if(!app.isrunning(s))
		throw(new IllegalStateException("#" + s.id + " isn't running"));
	    DiscordHub.askstop(Integer.toString(s.id));
	    return(new Answer("Stopping #" + s.id + "; it will log out", null));
	}
	case "pause":
	case "resume": {
	    SchedData.Schedule s = hub.byid(arg(a, "id"));
	    hub.turn(s, action.equals("resume"));
	    return(new Answer((s.on ? "Resumed #" : "Paused #") + s.id, null));
	}
	case "delete": {
	    SchedData.Schedule s = hub.byid(arg(a, "id"));
	    hub.delete(s);
	    return(new Answer("Deleted #" + s.id, null));
	}
	case "add": {
	    SchedData.Schedule s = new SchedData.Schedule();
	    fill(s, a);
	    if(s.chr.isEmpty())
		throw(new IllegalArgumentException("Choose a character"));
	    hub.add(s);
	    return(new Answer("Added #" + s.id, null));
	}
	case "edit": {
	    SchedData.Schedule s = hub.byid(arg(a, "id")), c = DiscordHub.copy(s);
	    fill(c, a);
	    hub.change(s, c);
	    return(new Answer("Changed #" + s.id, null));
	}
	case "shot": {
	    Path png = DiscordHub.shot(arg(a, "id"));
	    if(png == null)
		throw(new IllegalStateException("No picture came back: is the game running?"));
	    return(new Answer("", picture(png)));
	}
	case "log": {
	    Path f = runfile(arg(a, "file"));
	    if(!Files.exists(f))
		throw(new IllegalStateException("This run's log is no longer on the computer"));
	    return(new Answer(clip(DiscordHub.tail(f, 600)), null));
	}
	case "runpicture": {
	    String file = arg(a, "file");
	    Path f = runfile(file).resolveSibling(picof(file));
	    if(!Files.exists(f))
		throw(new IllegalStateException("This run has no picture"));
	    return(new Answer("", picture(f)));
	}
	case "botlog":
	    return(new Answer(clip(DiscordHub.tail(Store.dir().resolve("botlog.txt"), 200)), null));
	case "icons":
	    return(new Answer(items.icons((a.get("res") instanceof List) ? (List<?>)a.get("res") : new ArrayList<>()), null));
	case "portrait":
	    return(new Answer("", items.portrait(arg(a, "name"))));
	case "savescenario":
	    return(new Answer(savescenario(a), null));
	case "deletescenario": {
	    Scenarios all = Scenarios.reload();
	    Scenarios.Scenario s = scenario(all, a);
	    all.remove(s);
	    app.scenarioschanged();
	    return(new Answer("Deleted " + s.name, null));
	}
	case "placeorder":
	    return(new Answer(orders.place(arg(a, "item"), arg(a, "amount")), null));
	case "changeorder":
	    return(new Answer(orders.change(num(a, "id"), arg(a, "amount")), null));
	case "cancelorder":
	    return(new Answer(orders.cancel(num(a, "id")), null));
	case "runorder":
	    return(new Answer(orders.run(num(a, "id")), null));
	case "clearorders":
	    return(new Answer(orders.clear(), null));
	case "savescript": {
	    SchedData.Schedule s = orders.scriptrun(num(a, "id"));
	    if(a.containsKey("bot"))
		a.put("values", PhoneOrders.counted(arg(a, "bot"), Json.obj(a.get("values"))));
	    fill(s, a);
	    return(new Answer(orders.savescript(num(a, "id"), arg(a, "item"), s), null));
	}
	case "deletescript":
	    return(new Answer(orders.deletescript(num(a, "id")), null));
	case "savewindow": {
	    SchedData.Schedule s = new SchedData.Schedule();
	    hub.setchar(s, arg(a, "account") + "/" + arg(a, "chr"));
	    SchedData.OrderWindow w = new SchedData.OrderWindow();
	    w.account = s.account; w.chr = s.chr; w.days = line(arg(a, "days")); w.from = line(arg(a, "from")); w.to = line(arg(a, "to"));
	    return(new Answer(orders.savewindow(arg(a, "key"), w), null));
	}
	case "deletewindow":
	    return(new Answer(orders.deletewindow(arg(a, "key")), null));
	case "savearea":
	    return(new Answer(areas.save(a), null));
	case "deletearea":
	    return(new Answer(areas.delete(a), null));
	case "newfolder":
	case "renamefolder":
	case "movefolder":
	case "deletefolder":
	    return(new Answer(areas.folder(action, a), null));
	case "savesettings":
	    return(new Answer(settings.save(a), null));
	case "forgetsettings":
	    return(new Answer(settings.forget(a), null));
	case "learnedlist":
	    return(new Answer(learned.list(arg(a, "id")), null));
	case "forgetlearned":
	    try {
		return(new Answer(learned.forget(arg(a, "id"), (a.get("keys") instanceof List) ? (List<?>)a.get("keys") : new ArrayList<>()), null));
	    } finally {
		fullat = 0;
	    }
	case "ordermilk":
	    return(new Answer(orders.setmilk(arg(a, "litres")), null));
	case "sync":
	    /* All parts are read again and sent at once, whatever becomes of the sync itself. */
	    try {
		return(new Answer(SchedulerApp.cansync() ? app.sync() : "Refreshed. The shared setup isn't set up on this computer", null));
	    } finally {
		fullat = 0;
	    }
	case "update":
	    return(new Answer(plain(hub.startupdate()), null));
	case "switch": {
	    String to = arg(a, "to");
	    if(!to.equals("beta") && !to.equals("stable"))
		throw(new IllegalArgumentException("Switch to beta or stable"));
	    if(arg(a, "folder").isEmpty() && data.settings.getProperty(to + "client", "").isEmpty())
		throw(new IllegalArgumentException("This computer has no " + to + " folder set: give its folder"));
	    return(new Answer(plain(hub.startswitch(to.equals("beta"), arg(a, "folder"), !Boolean.TRUE.equals(a.get("force")))), null));
	}
	case "cancelupdate":
	    if(!hub.cancelupdate())
		throw(new IllegalStateException("No update is waiting"));
	    return(new Answer("The update is called off", null));
	case "launch": {
	    String err = Launcher.play(data);
	    if(err != null)
		throw(new IllegalStateException("Couldn't launch the game: " + err));
	    return(new Answer("Game started", null));
	}
	case "close": {
	    for(DiscordHub.Game g : DiscordHub.gamelist()) {
		if(Long.toString(g.pid).equals(arg(a, "pid")))
		    return(new Answer(DiscordHub.close(g), null));
	    }
	    throw(new IllegalStateException("That game is already closed"));
	}
	default:
	    throw(new IllegalArgumentException("This Scheduler doesn't know \"" + action + "\": update it"));
	}
    }

    /* The scenario a phone names, if it is as the phone last saw it. */
    private static Scenarios.Scenario scenario(Scenarios all, Map<String, Object> a) {
	Scenarios.Scenario s = all.get(Integer.parseInt(arg(a, "id")));
	if(s == null)
	    throw(new IllegalStateException("That scenario is gone: it was deleted on the computer"));
	if(!rev(s).equals(arg(a, "rev")))
	    throw(new IllegalStateException("This scenario was changed on the computer meanwhile. Nothing was saved: open it again"));
	return(s);
    }

    /* A number, 0 when left out. */
    private static int num(Map<String, Object> a, String k) {return(arg(a, k).isEmpty() ? 0 : Integer.parseInt(arg(a, k)));}

    private static String line(String s) {return(s.replaceAll("[\\r\\n\\t]+", " ").trim());}

    /* A whole scenario, new (no id) or changed. All is checked before anything is saved. */
    private synchronized String savescenario(Map<String, Object> a) {
	Scenarios all = Scenarios.reload();
	Scenarios.Scenario s = arg(a, "id").isEmpty() ? null : scenario(all, a);
	String name = line(arg(a, "name")).replace("\"", "");
	if(name.isEmpty())
	    throw(new IllegalArgumentException("Give the scenario a name"));
	Scenarios.Scenario other = all.byname(name);
	if((other != null) && (other != s))
	    throw(new IllegalArgumentException("There is a scenario called " + other.name + " already"));
	Set<String> lines = new HashSet<>();
	for(Scenarios.Scenario o : all.all())
	    lines.addAll(o.steps);
	List<String> steps = new ArrayList<>();
	if(a.get("steps") instanceof List) {
	    for(Object o : (List<?>)a.get("steps"))
		steps.add(step(Json.obj(o), steps.size() + 1, lines));
	}
	List<String> notes = new ArrayList<>();
	Set<String> had = (s == null) ? new TreeSet<>() : vars(s);
	List<SchedData.Schedule> used = new ArrayList<>();
	if(s == null) {
	    s = all.create(name);
	} else {
	    synchronized(data) {
		boolean renamed = false;
		for(SchedData.Schedule sc : data.schedules) {
		    if(!runs(sc.job, s))
			continue;
		    used.add(sc);
		    if(!s.name.equals(name) && !BotParams.values(sc.job).containsKey("id")) {
			sc.job = withname(sc.job, name);
			renamed = true;
		    }
		}
		for(SchedData.Maker m : data.makers) {
		    if(!s.name.equals(name) && runs(m.job, s) && !BotParams.values(m.job).containsKey("id")) {
			m.job = withname(m.job, name);
			renamed = true;
		    }
		}
		if(renamed) {
		    data.save();
		    notes.add("this computer's schedules use the new name");
		}
	    }
	    s.name = name;
	}
	s.stoponfail = !Boolean.FALSE.equals(a.get("stop"));
	s.steps.clear();
	s.steps.addAll(steps);
	all.save();
	app.scenarioschanged();
	app.changed();
	/* A variable that is new needs a value in each schedule. */
	for(SchedData.Schedule sc : used) {
	    Set<String> miss = vars(s);
	    miss.removeAll(had);
	    miss.removeAll(BotParams.values(sc.job).keySet());
	    if(!miss.isEmpty())
		notes.add("schedule #" + sc.id + " now needs a value for " + String.join(", ", miss));
	}
	return("Saved " + name + (notes.isEmpty() ? "" : ("; " + String.join("; ", notes))));
    }

    private static String withname(String job, String name) {
	Map<String, String> v = BotParams.values(job);
	v.put("name", name);
	return(BotParams.job("scenario", v));
    }

    /* A step's line: one kept as it was, or a bot with its values, checked as the step window does. */
    private static String step(Map<String, Object> o, int n, Set<String> lines) {
	String bot = arg(o, "bot");
	if(bot.isEmpty()) {
	    String ln = arg(o, "line");
	    if(!lines.contains(ln))
		throw(new IllegalArgumentException("Step " + n + ": choose what to run"));
	    return(ln);
	}
	Map<String, String> v = new LinkedHashMap<>();
	Map<String, Object> vals = Json.obj(o.get("values"));
	for(String k : vals.keySet())
	    v.put(k, line(arg(vals, k)));
	if(bot.equals("scenario"))
	    throw(new IllegalArgumentException("Step " + n + ": a scenario can't run another scenario"));
	if((BotParams.get(bot) == null) || Unfinished.hidden(bot, v))
	    throw(new IllegalArgumentException("Step " + n + ": no bot called " + bot));
	List<String> miss = BotParams.missing(bot, v);
	if(!miss.isEmpty())
	    throw(new IllegalArgumentException("Step " + n + " (" + BotParams.get(bot).title + ") needs: " + String.join(", ", miss)));
	return(BotParams.job(bot, v));
    }

    /* Only the files the run history names. */
    private static Path runfile(String file) {
	for(String[] h : SchedData.history()) {
	    if((h.length > 6) && !file.isEmpty() && h[6].equals(file))
		return(SchedData.dir().resolve("runs").resolve(file));
	}
	throw(new IllegalArgumentException("No such run"));
    }

    /* The schedule fields a phone gave, with the same checks as the window's. */
    private void fill(SchedData.Schedule s, Map<String, Object> a) {
	if(a.containsKey("chr"))
	    hub.setchar(s, arg(a, "account") + "/" + arg(a, "chr"));
	if(a.get("helpers") instanceof List) {
	    List<String> hs = new ArrayList<>();
	    for(Object o : (List<?>)a.get("helpers")) {
		SchedData.Schedule h = new SchedData.Schedule();
		hub.setchar(h, arg(Json.obj(o), "account") + "/" + arg(Json.obj(o), "chr"));
		hs.add(h.account + "/" + h.chr);
	    }
	    s.helpers = String.join(", ", hs);
	}
	if(a.containsKey("chr") || a.containsKey("helpers")) {
	    List<String> bad = data.checkhelpers(s.account, s.helpers);
	    if(!bad.isEmpty())
		throw(new IllegalArgumentException("Please " + String.join(", ", bad)));
	}
	if(a.containsKey("when"))
	    hub.setwhen(s, arg(a, "when"));
	if(a.containsKey("bot")) {
	    Map<String, String> v = new LinkedHashMap<>();
	    for(Map.Entry<String, Object> e : Json.obj(a.get("values")).entrySet())
		v.put(e.getKey(), arg(Json.obj(a.get("values")), e.getKey()));
	    String bot = arg(a, "bot");
	    if(bot.equals("scenario")) {
		Scenarios.Scenario sc = Scenarios.current().byname(v.getOrDefault("name", ""));
		if(sc == null)
		    throw(new IllegalArgumentException("Choose a scenario"));
		for(String st : sc.steps) {
		    for(String var : ScenarioBot.variables(st)) {
			if(v.getOrDefault(var, "").isEmpty())
			    throw(new IllegalArgumentException("Fill in $" + var));
		    }
		}
	    }
	    hub.setjob(s, BotParams.job(bot, v));
	}
	if(a.containsKey("limit")) {
	    int l = Integer.parseInt(arg(a, "limit"));
	    if((l < 5) || (l > 24 * 60))
		throw(new IllegalArgumentException("The limit is in minutes, 5 to 1440"));
	    s.limit = l;
	}
	if(a.containsKey("record"))
	    s.record = Boolean.TRUE.equals(a.get("record"));
	if(a.containsKey("wait"))
	    s.waitbusy = Boolean.TRUE.equals(a.get("wait"));
    }

    /* The last 100,000 characters. */
    private static String clip(List<String> lines) {
	String s = String.join("\n", lines);
	return((s.length() > 100000) ? s.substring(s.length() - 100000) : s);
    }

    /* A picture as base64 JPEG, at most 1600 wide. */
    private static String picture(Path png) throws IOException {
	BufferedImage in = javax.imageio.ImageIO.read(png.toFile());
	if(in == null)
	    throw(new IOException("The picture couldn't be read"));
	double k = Math.min(1.0, 1600.0 / in.getWidth());
	int w = (int)Math.round(in.getWidth() * k), h = (int)Math.round(in.getHeight() * k);
	BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = out.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
	g.drawImage(in, 0, 0, w, h, null);
	g.dispose();
	ByteArrayOutputStream b = new ByteArrayOutputStream();
	javax.imageio.ImageIO.write(out, "jpg", b);
	return(Base64.getEncoder().encodeToString(b.toByteArray()));
    }

    /* Pairing */

    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    String pairtext() {
	if(!setup())
	    return("The phone app needs the shared setup first (game: Custom settings > Shared setup).");
	java.security.SecureRandom rnd = new java.security.SecureRandom();
	StringBuilder b = new StringBuilder();
	for(int i = 0; i < 10; i++)
	    b.append(LETTERS.charAt(rnd.nextInt(LETTERS.length())));
	try {
	    byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8));
	    call("POST", "remote_pairs", Json.map("code_hash", haven.Utils.hex.enc(d).toLowerCase(Locale.ROOT)), "return=minimal");
	} catch(Refused e) {
	    return((e.code == 404) ? "The database isn't set up for the phone yet: run etc/phone/setup.sql in Supabase's SQL Editor." : ("No code: " + e.getMessage()));
	} catch(Exception e) {
	    return("No code: " + e.getMessage());
	}
	return("Pairing code: **" + b.substring(0, 5) + "-" + b.substring(5) + "**\nType it in the phone app within 10 minutes. It works once, for all your computers.\nProject URL: " + url);
    }

    /* The paired phones, or "remove N". */
    String phones(String rest) {
	try {
	    if(!setup())
		return("The phone app needs the shared setup first.");
	    Object r = call("GET", "remote_phones?select=id,name,seen&order=paired", null, null);
	    List<?> l = (r instanceof List) ? (List<?>)r : new ArrayList<>();
	    if(rest.toLowerCase(Locale.ROOT).startsWith("remove")) {
		String n = rest.substring(6).trim();
		if(!n.matches("\\d{1,4}") || (Integer.parseInt(n) < 1) || (Integer.parseInt(n) > l.size()))
		    return("Use `!phones remove N` with a number from `!phones`.");
		Map<String, Object> p = Json.obj(l.get(Integer.parseInt(n) - 1));
		call("DELETE", "remote_phones?id=eq." + Json.str(p.get("id")), null, "return=minimal");
		return("Removed " + Json.str(p.get("name")) + ". It can no longer see or do anything.");
	    }
	    StringBuilder b = new StringBuilder();
	    int i = 1;
	    for(Object o : l) {
		Map<String, Object> p = Json.obj(o);
		long at = java.time.OffsetDateTime.parse(Json.str(p.get("seen"))).toInstant().toEpochMilli();
		b.append(i++).append(". ").append(Json.str(p.get("name"))).append(", last seen ")
		    .append(new java.text.SimpleDateFormat("EEE d MMM HH:mm").format(new Date(at))).append('\n');
	    }
	    return((b.length() == 0) ? "No phone is paired. `!pair` gives a code." : b.toString());
	} catch(Exception e) {
	    return("Couldn't read the phones: " + e.getMessage());
	}
    }
}
