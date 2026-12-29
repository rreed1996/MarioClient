package haven.sched;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.time.*;
import java.util.*;
import haven.bot.*;

/* The Scheduler's Discord channels and commands. */
public class DiscordHub {
    private final SchedulerApp app;
    private final SchedData data;
    private Discord dc = null;
    private final Map<String, Long> offsets = new HashMap<>();
    private static final SimpleDateFormat DF = new SimpleDateFormat("EEE d MMM HH:mm");

    public DiscordHub(SchedulerApp app, SchedData data) {
	this.app = app;
	this.data = data;
	String v;
	try {
	    v = Updater.version(data);
	} catch(RuntimeException e) {
	    v = "?";
	}
	this.startbuild = v;
    }

    private String set(String k) {return(data.settings.getProperty("discord." + k, "").trim());}
    private String chan(String k) {return(set(k + "-channel"));}

    public boolean enabled() {return(!set("token").isEmpty() && "1".equals(set("on")));}

    public String state() {
	if(!enabled())
	    return("off");
	String s = (dc == null) ? "starting" : dc.state();
	return((setupfail == null) ? s : (s + "; channels not made: " + setupfail));
    }

    /* (Re)connects with the current settings. */
    public synchronized void restart() {
	if(dc != null)
	    dc.stop();
	dc = null;
	if(!enabled())
	    return;
	dc = new Discord(set("token"), this::onmsg);
	dc.onguild = this::guild;
	dc.oninteraction = this::interaction;
	dc.onready = this::register;
	dc.start();
	/* Start reading the client's files where they are now: no old news. */
	for(String f : new String[] {Notify.INFO, Notify.ALERTS})
	    offsets.put(f, size(Store.dir().resolve(f)));
	if(watcher == null) {
	    watcher = new Thread(this::watch, "Discord watcher");
	    watcher.setDaemon(true);
	    watcher.start();
	}
    }

    private Thread watcher = null;

    /* The channels it makes in a "Haven" category: setting key, channel name. */
    private static final String[][] CHANNELS = {{"notify", "scheduler-notifications"}, {"commands", "commands"}, {"info", "information"}, {"videos", "run-videos"}};
    public static final String CATEGORY = "Haven";

    /*
     * Server setup: the first server seen is used, its owner may give commands
     * unless an ID is set, and the "Haven" category and channels are created.
     */
    private void guild(Map<String, Object> g) {
	String gid = Json.str(g.get("id"));
	synchronized(data) {
	    String have = set("guild");
	    if(!have.isEmpty() && !have.equals(gid))
		return;
	}
	Discord d = dc;
	if(d == null)
	    return;
	List<Map<String, Object>> chans = new ArrayList<>();
	if(g.get("channels") instanceof List) {
	    for(Object o : (List<?>)g.get("channels"))
		chans.add(Json.obj(o));
	}
	Set<String> ids = new HashSet<>();
	String cat = null;
	for(Map<String, Object> c : chans) {
	    ids.add(Json.str(c.get("id")));
	    if((c.get("type") instanceof Double) && (((Double)c.get("type")).intValue() == 4) && CATEGORY.equalsIgnoreCase(Json.str(c.get("name"))))
		cat = Json.str(c.get("id"));
	}
	List<String> made = new ArrayList<>();
	try {
	    for(String[] ch : CHANNELS) {
		String id = chan(ch[0]);
		if(!id.isEmpty() && ids.contains(id))
		    continue;	/* Set and still there. */
		if(cat == null) {
		    cat = Json.str(Json.obj(d.api("POST", "/guilds/" + gid + "/channels", Json.map("name", CATEGORY, "type", 4))).get("id"));
		    made.add("the " + CATEGORY + " category");
		}
		String found = null;
		for(Map<String, Object> c : chans) {
		    if(ch[1].equals(Json.str(c.get("name"))) && cat.equals(Json.str(c.get("parent_id"))))
			found = Json.str(c.get("id"));
		}
		if(found == null) {
		    found = Json.str(Json.obj(d.api("POST", "/guilds/" + gid + "/channels", Json.map("name", ch[1], "type", 0, "parent_id", cat))).get("id"));
		    made.add("#" + ch[1]);
		}
		synchronized(data) {
		    data.settings.setProperty("discord." + ch[0] + "-channel", found);
		}
	    }
	} catch(RuntimeException e) {
	    System.err.println("Discord: setting up the channels failed: " + e.getMessage());
	    setupfail = e.getMessage() + " (the bot needs the Manage Channels permission)";
	    return;
	}
	setupfail = null;
	synchronized(data) {
	    data.settings.setProperty("discord.guild", gid);
	    if(set("owner").isEmpty() && (g.get("owner_id") != null))
		data.settings.setProperty("discord.owner", Json.str(g.get("owner_id")));
	    data.save();
	}
	app.changed();
	if(!made.isEmpty())
	    reply("MarioClient Scheduler set up in " + Json.str(g.get("name")) + ": made " + String.join(", ", made) + ". Type `!help` here for the commands.");
    }

    private volatile String setupfail = null;

    /* !update during a run: done when the run ends (SchedulerApp.runone). */
    private volatile boolean updateafter = false;

    /* After a run: a waiting !update. */
    /* A re-check of a partly ripe field was scheduled: said in the notifications. */
    public void rechecked(SchedData.Schedule s, String field) {
	post("notify", String.format("🔁 Re-check of %s scheduled (#%d, %s, %s / %s); it deletes itself after running.", field, s.id, s.when, s.account, s.chr));
    }

    private String orderlist() {
	StringBuilder b = new StringBuilder("**Orders**\n");
	int done = 0;
	synchronized(data) {
	    for(SchedData.Order o : data.orders) {
		if(!o.status.equals("open"))
		    continue;
		SchedData.Maker m = data.makerfor(o.item);
		b.append(String.format("#%d %s: %s gathered, %s%s\n", o.id, o.title(), o.gotext(), o.togotext(),
				       (m == null) ? " (no order script)" : !o.shortwin.isEmpty() ? " (short; next window)" : (" (" + m.chr + ")")));
		if(o.spent > 0)
		    b.append("    so far: ").append(o.costtext()).append("\n");
	    }
	    List<SchedData.Order> fin = new ArrayList<>();
	    for(SchedData.Order o : data.orders)
		if(!o.status.equals("open")) fin.add(o);
	    for(int i = Math.max(0, fin.size() - 5); i < fin.size(); i++) {
		SchedData.Order o = fin.get(i);
		if(done++ == 0)
		    b.append("**Finished**\n");
		b.append(String.format("#%d %s: %s, %d gathered\n", o.id, o.title(), o.status, o.got));
	    }
	    for(SchedData.OrderWindow w : data.windows)
		b.append(String.format("Window: %s / %s, %s %s-%s%s\n", w.account, w.chr, w.days, w.from, w.to,
				       (SchedData.windowat(w, System.currentTimeMillis()) != null) ? " (open now)" : ""));
	}
	return(b.toString().equals("**Orders**\n") ? "No orders. `!order 50 any board` places one." : b.toString());
    }

    /* Places an order for item (or group) res; says so, and who makes it. */
    String placeorder(String res, int amt) {
	SchedData.Order o = data.addorder(res, LedgerTabs.itemname(res), amt);
	app.changed();
	SchedData.Maker m = data.makerfor(res);
	return(String.format("Order #%d placed: %d %s. %s", o.id, amt, o.label,
			     (m == null) ? "No order script makes it yet (Scheduler, Orders tab): it waits." : ("Made by " + m.account + " / " + m.chr + " in its order window.")));
    }

    /* Places an order to fill the storage of item (or group) res; says so, and who makes it. */
    String placefill(String res) {
	String label = LedgerTabs.itemname(res);
	List<Areas.Area> as = SchedulerApp.fillareas(res);
	if(as.isEmpty())
	    throw(new IllegalArgumentException("Not placed: no Storage area for stockpiles has " + label + " in its Put list, so there is nothing to fill."));
	SchedData.Maker m = data.makerfor(res);
	if((m != null) && !SchedData.canfill(m.job))
	    throw(new IllegalArgumentException("Not placed: " + SchedulerApp.NOFILL + "."));
	SchedData.Order o;
	synchronized(data) {
	    o = data.fillorder(res);
	    if(o != null)
		throw(new IllegalArgumentException("Order #" + o.id + " is filling the " + label + " storage already."));
	    o = data.addfill(res, label);
	}
	app.changed();
	List<String> names = new ArrayList<>();
	for(Areas.Area a : as)
	    names.add(a.name);
	return(String.format("Order #%d placed: %s until %s %s full. %s", o.id, label, String.join(" and ", names), (names.size() == 1) ? "is" : "are",
			     (m == null) ? "No order script makes it yet (Scheduler, Orders tab): it waits." : ("Made by " + m.account + " / " + m.chr + " in its order window.")));
    }

    /* What "!order fill NAME" fills: a stockpile Storage area by its name, else an item or group ("boards" is Any board). */
    private String fillitem(String name) {
	for(Areas.Area a : new Areas("").all()) {
	    if(a.name.equalsIgnoreCase(name) && Areas.KPILES.equals(Areas.storagekind(a)) && !a.put.isEmpty()) {
		if(a.put.size() > 1)
		    throw(new IllegalArgumentException(a.name + " takes several items: name the item to fill it with."));
		return(Areas.itempat(a.put.get(0)));
	    }
	}
	String res = finditem(name);
	if((res != null) && !SchedulerApp.fillareas(res).isEmpty())
	    return(res);
	String any = finditem("any " + name.toLowerCase().replaceFirst("^any ", "").replaceFirst("s$", ""));
	if((any != null) && !SchedulerApp.fillareas(any).isEmpty())
	    return(any);
	if(res == null)
	    throw(new IllegalArgumentException("Several items match \"" + name + "\": be more precise (`!item " + name + "` lists them)."));
	return(res);
    }

    /* A finished order and its cost, in #information (kind "orders", !mute orders). */
    public void orderinfo(String title, String text) {
	if(!Notify.muted("orders"))
	    post("info", "✅ **" + title + "**" + (text.isEmpty() ? "" : ("\n" + text)));
    }

    /* A game server down or back up, when runs wait for it. */
    public void servernote(String text) {post("notify", text);}

    /* Orders: said in the notifications. */
    public void ordernote(String text) {
	post("notify", "📦 " + text);
    }

    /* An !update is waiting for the runs to end: the Scheduler starts nothing new meanwhile. */
    public boolean updating() {return(updateafter);}

    /* A schedule whose account was busy, set to skip: said in the notifications. */
    public void skipped(SchedData.Schedule s, SchedData.Schedule busy) {
	post("notify", String.format("⏭ Skipped #%d: %s (%s / %s): the account is busy with #%d; next time as scheduled.", s.id, s.job, s.account, s.chr, busy.id));
    }

    private static String ids(List<SchedData.Schedule> rs) {
	List<String> l = new ArrayList<>();
	for(SchedData.Schedule r : rs)
	    l.add("#" + r.id + " " + r.account + " / " + r.chr);
	return(String.join(", ", l));
    }

    /* Called when the last run going on has ended. */
    public void afterrun() {
	boolean go;
	Path to;
	synchronized(this) {
	    go = updateafter;
	    to = switchafter;
	    updateafter = false;
	    switchafter = null;
	    if(go)
		updnow = "Building the " + ((to == null) ? "update" : ((switchbeta ? "beta" : "stable") + " version"));
	}
	if(go) {
	    reply("The run ended; updating now...");
	    if(to != null)
		doswitch(to, switchbeta);
	    else
		doupdate();
	}
    }

    /* !betaupdate or !stableupdate waiting for the runs to end: the folder, and which of the two. */
    private volatile Path switchafter = null;
    private volatile boolean switchbeta;

    /* Asked from the phone: a build without the phone remote isn't switched to. */
    private volatile boolean keepphone = false;
    /* One build at a time; not the hub's own lock, so commands are answered meanwhile. */
    private final Object building = new Object();

    /* The update for the phone: what is going on ("" when nothing), and how the last one went. */
    volatile String updnow = "", updlast = "";
    volatile boolean updfailed = false;

    private void updended(String failed) {
	updnow = "";
	updfailed = true;
	updlast = failed;
    }

    /* Updates now, or once the runs going on have ended. Says which. */
    synchronized String startupdate() {
	if(updnow.startsWith("Building"))
	    return("An update is being built already.");
	List<SchedData.Schedule> rs = app.runs();
	if(!rs.isEmpty()) {
	    switchafter = null;
	    updateafter = true;
	    updfailed = false;
	    updlast = "";
	    updnow = "Waiting for the runs to end, then updating";
	    return(rs.size() + " run(s) going on (" + ids(rs) + "): no new runs start; I'll update when they have ended (or stop them first).");
	}
	updfailed = false;
	updlast = "";
	updnow = "Building the update";
	new Thread(this::doupdate, "Update").start();
	return("Updating: pulling the latest code and building (a minute or two)...");
    }

    /* The same for a switch to the beta or stable folder; folder "" is the one remembered. */
    synchronized String startswitch(boolean beta, String folder, boolean phone) {
	String name = beta ? "beta" : "stable", key = name + "client";
	if(updnow.startsWith("Building"))
	    return("An update is being built already.");
	String f = folder.isEmpty() ? data.settings.getProperty(key, "") : folder;
	if(f.isEmpty())
	    throw(new IllegalArgumentException(beta ? "Which folder is the beta one? `!betaupdate FOLDER` (a git checkout on the beta branch); it is remembered."
					       : "Which folder is the stable one? `!stableupdate FOLDER` (the client folder made by MarioClient.exe); it is remembered."));
	Path dir = Paths.get(f);
	if(!Files.exists(dir.resolve("Scheduler.bat")))
	    throw(new IllegalArgumentException(dir + " has no Scheduler.bat; is it the client folder?"));
	synchronized(data) {
	    data.settings.setProperty(key, f);
	    /* The folder in use, so the other version can switch back to it. */
	    String here = beta ? "stable" : "beta";
	    if(Updater.kind(data).equals(here) && data.settings.getProperty(here + "client", "").isEmpty())
		data.settings.setProperty(here + "client", Launcher.clientdir(data).toAbsolutePath().normalize().toString());
	    data.save();
	}
	keepphone = phone;
	List<SchedData.Schedule> rs = app.runs();
	if(!rs.isEmpty()) {
	    switchafter = dir;
	    switchbeta = beta;
	    updateafter = true;
	    updfailed = false;
	    updlast = "";
	    updnow = "Waiting for the runs to end, then switching to " + name;
	    return(rs.size() + " run(s) going on (" + ids(rs) + "): no new runs start; I'll switch to " + name + " when they have ended (or stop them first).");
	}
	updfailed = false;
	updlast = "";
	updnow = "Building the " + name + " version";
	new Thread(() -> doswitch(dir, beta), beta ? "Beta update" : "Stable update").start();
	return("Updating the " + name + " folder " + dir + ": building its latest version (a minute or two)...");
    }

    /* Drops an update that is still waiting for the runs; false if none is. */
    synchronized boolean cancelupdate() {
	if(!updateafter)
	    return(false);
	updateafter = false;
	switchafter = null;
	updnow = "";
	return(true);
    }

    private void doswitch(Path dir, boolean beta) {
	synchronized(building) {
	    doswitch0(dir, beta);
	}
    }

    private void doswitch0(Path dir, boolean beta) {
	String name = beta ? "beta" : "stable";
	Updater.Result r = beta ? Updater.betaupdate(dir) : Updater.stableupdate(dir);
	if(!r.ok) {
	    reply("❌ Update of the " + name + " folder failed; nothing changed, this Scheduler keeps running.\n```\n" + r.msg.replace("```", "'''") + "\n```");
	    updended("The " + name + " version couldn't be built; nothing changed.\n" + r.msg);
	    return;
	}
	if(keepphone && !Updater.hasphone(dir)) {
	    reply("The " + name + " version can't talk to the phone app yet, so this Scheduler keeps running.");
	    updended("The " + name + " version can't talk to this app yet, so nothing was switched.");
	    return;
	}
	reply("✅ " + r.msg + "\nClosing every Scheduler and starting the " + name + " one from " + dir + "...");
	/* Moved here as well, so sign-in follows the switch even to a build without Autostart. */
	String err = Autostart.pointto(data, dir);
	if(err != null)
	    reply("Starting at Windows sign-in couldn't be moved to " + dir + ": " + err);
	String note = (beta ? "Beta" : "Stable") + " Scheduler started after `!" + name + "update`, from " + dir + ". Build: " + Updater.version(dir);
	if(!Updater.switchto(dir, note))
	    couldntstart(name, dir);
    }

    private void couldntstart(String name, Path dir) {
	reply("❌ Couldn't start the Scheduler in " + dir + "; this one keeps running.");
	updended("The " + name + " Scheduler couldn't be started; this one keeps running.");
    }

    private void doupdate() {
	synchronized(building) {
	    doupdate0();
	}
    }

    private void doupdate0() {
	Updater.Result r = Updater.update(data);
	if(!r.ok) {
	    reply("❌ Update failed; nothing changed, the Scheduler keeps the build it has.\n```\n" + r.msg.replace("```", "'''") + "\n```");
	    updended("The update failed; nothing changed.\n" + r.msg);
	    return;
	}
	reply("✅ " + r.msg + "\nRestarting the Scheduler on the new build...");
	Updater.restart(data, "Scheduler restarted after `!update`. Build: " + Updater.version(data));
	updended("The update is built, but the Scheduler couldn't restart itself.");
    }

    /* The previous Scheduler's note (after !update), posted once connected. */
    private String hello = Updater.restarted();
    {
	if(hello != null)
	    updlast = hello.replace("`", "");
    }

    private static long size(Path p) {
	try {
	    return(Files.exists(p) ? Files.size(p) : 0);
	} catch(Exception e) {
	    return(0);
	}
    }

    private void post(String which, String text) {
	Discord d = dc;
	if((d != null) && enabled())
	    d.send(chan(which), text);
    }

    private void postfile(String which, String text, Path file) {
	Discord d = dc;
	if((d != null) && enabled())
	    d.sendfile(chan(which), text, file);
    }

    /* Reports */

    /* A quality harvest's charts (crop|field) to #information, pictures only. */
    private void harvestcharts(String spec) {
	String[] p = spec.split("\\|", 2);
	String crop = p[0].trim(), field = (p.length > 1) ? p[1].trim() : "";
	try {
	    String cap = "📈 **" + crop + (field.isEmpty() ? "" : (": " + field)) + "** harvest charts";
	    for(Reports.Made m : Reports.harvestcharts(crop, field)) {
		postfile("info", cap, m.png);
		cap = "";
	    }
	} catch(RuntimeException e) {
	    post("notify", String.format("⚠ Quality charts for %s (%s) not posted: %s", crop, field, e.getMessage()));
	}
    }

    /* Channels a report can go to: setting key and name shown. */
    public static final String[][] REPORTCHANS = {{"info", "#information"}, {"commands", "#commands"}, {"notify", "#scheduler-notifications"}};

    static String channame(String key) {
	for(String[] c : REPORTCHANS)
	    if(c[0].equals(key)) return(c[1]);
	return(key);
    }

    static String chankey(String s) {
	String n = s.trim().toLowerCase().replaceFirst("^#", "");
	for(String[] c : REPORTCHANS) {
	    if(c[0].equals(n) || c[1].substring(1).equals(n) || c[1].substring(1).startsWith(n))
		return(c[0]);
	}
	throw(new IllegalArgumentException("No channel \"" + s.trim() + "\" (information, commands or scheduler-notifications)"));
    }

    /* Makes a report and posts it; null when posted, else why not. */
    public String postreport(String kind, String what, int days, String channel) {
	Reports.Made m;
	try {
	    m = Reports.make(kind, what, days, data);
	} catch(IllegalArgumentException e) {
	    return(e.getMessage());
	}
	if((dc == null) || !enabled())
	    return("Discord isn't connected (Discord tab)");
	if(chan(channel).isEmpty())
	    return("No channel set for " + channame(channel) + " (Discord tab)");
	postfile(channel, m.caption, m.png);
	return(null);
    }

    /* Makes and posts a due report. */
    public void report(SchedData.Report r) {
	String why = postreport(r.kind, r.what, r.days, r.channel);
	if(why != null)
	    post("notify", String.format("⚠ Report #%d (%s) not posted: %s", r.id, Reports.title(Reports.kind(r.kind)), why));
    }

    /* KIND [WHAT] [DAYS]: kind, what ("all" if none), days (30 if none). */
    static Object[] reportspec(String s) {
	List<String> w = new ArrayList<>(Arrays.asList(s.trim().split("\\s+")));
	if(w.get(0).isEmpty())
	    throw(new IllegalArgumentException("Which report? quality, bulk, compare, rolls, growth, trees, swill, milk, items, runs or herd (`!report` lists them)"));
	String k = Reports.kind(w.remove(0));
	if(k == null)
	    throw(new IllegalArgumentException("No report called \"" + s.trim().split("\\s+")[0] + "\" (quality, bulk, compare, rolls, growth, trees, swill, milk, items, runs or herd)"));
	int days = 30;
	if(!w.isEmpty() && w.get(w.size() - 1).toLowerCase().matches("\\d+d?")) {
	    days = Integer.parseInt(w.remove(w.size() - 1).replaceAll("[^0-9]", ""));
	    if((days < 1) || (days > 3650))
		throw(new IllegalArgumentException("days: 1 to 3650"));
	}
	String what = String.join(" ", w).trim();
	return(new Object[] {k, what.isEmpty() ? "all" : what, days});
    }

    String describe(SchedData.Report r) {
	String nx;
	try {
	    long t = SchedData.next(r.when, r.last, System.currentTimeMillis());
	    nx = (t == Long.MAX_VALUE) ? "never again" : DF.format(new Date(Math.max(t, System.currentTimeMillis())));
	} catch(RuntimeException e) {
	    nx = "?";
	}
	return(String.format("**#%d** %s · 📈 report · %s · `%s %s %d` (%s, %s, last %d days) · to %s · next %s", r.id, r.on ? "on" : "paused", r.when,
			     r.kind, r.what, r.days, Reports.title(Reports.kind(r.kind)), r.what, r.days, channame(r.channel), nx));
    }

    private SchedData.Report reportbyid(String n) {
	int id;
	try {
	    id = Integer.parseInt(n.trim().replaceFirst("^#", ""));
	} catch(NumberFormatException e) {
	    return(null);
	}
	synchronized(data) {
	    for(SchedData.Report r : data.reports)
		if(r.id == id) return(r);
	}
	return(null);
    }

    private String reportcommand(String cmd, SchedData.Report r, String args) {
	switch(cmd) {
	case "edit": {
	    SchedData.Report c = new SchedData.Report();
	    c.when = r.when; c.kind = r.kind; c.what = r.what; c.days = r.days; c.channel = r.channel;
	    for(String kv : args.split("\\|")) {
		int eq = kv.indexOf('=');
		if(eq < 0)
		    throw(new IllegalArgumentException("\"" + kv.trim() + "\": use what=value"));
		String k = kv.substring(0, eq).trim().toLowerCase(), v = kv.substring(eq + 1).trim();
		switch(k) {
		case "when": {
		    String err = SchedData.checkwhen(v);
		    if(err != null)
			throw(new IllegalArgumentException("when: " + err));
		    c.when = v;
		    break;
		}
		case "report": case "job": {
		    Object[] sp = reportspec(v);
		    c.kind = (String)sp[0]; c.what = (String)sp[1]; c.days = (Integer)sp[2];
		    break;
		}
		case "what": c.what = v.isEmpty() ? "all" : v; break;
		case "days": c.days = Math.max(1, Math.min(3650, Integer.parseInt(v.replaceAll("[^0-9]", "")))); break;
		case "channel": c.channel = chankey(v); break;
		default: throw(new IllegalArgumentException("Can't change \"" + k + "\" of a report: use when, report, what, days or channel"));
		}
	    }
	    synchronized(data) {
		r.when = c.when; r.kind = c.kind; r.what = c.what; r.days = c.days; r.channel = c.channel;
		data.save();
	    }
	    app.changed();
	    return("Changed: " + describe(r));
	}
	case "delete": {
	    if(!args.trim().equalsIgnoreCase("yes"))
		return("Delete " + describe(r) + "?\nConfirm with `!delete " + r.id + " yes`");
	    synchronized(data) {
		data.reports.remove(r);
		data.save();
	    }
	    app.changed();
	    return("Deleted report #" + r.id + ".");
	}
	case "pause":
	case "resume": {
	    synchronized(data) {
		r.on = cmd.equals("resume");
		data.save();
	    }
	    app.changed();
	    return((r.on ? "Resumed: " : "Paused: ") + describe(r));
	}
	default: {	/* run */
	    String why = postreport(r.kind, r.what, r.days, r.channel);
	    return((why == null) ? ("Report #" + r.id + " posted in " + channame(r.channel) + ".") : ("Not posted: " + why));
	}
	}
    }

    /* !market ITEM: matching offers, in stock first, then by price amount. */
    static String marketlist(String q) {
	Map<String, Map<String, Object>> all = haven.bot.Market.all();
	if(q.equalsIgnoreCase("unreachable")) {
	    List<String> l = new ArrayList<>();
	    for(Map<String, Object> st : all.values()) {
		if(Boolean.TRUE.equals(st.get("unreachable")))
		    l.add(Json.str(st.get("market")) + " - stand at " + Json.str(st.get("loc")));
	    }
	    return(l.isEmpty() ? "Every stand could be reached on the last runs." : ("🏪 **Stands not reachable**\n" + String.join("\n", l)));
	}
	if(q.isEmpty())
	    return("Usage: !market ITEM (part of the name), or !market unreachable");
	String lq = q.toLowerCase();
	List<Object[]> hits = new ArrayList<>();
	for(Map<String, Object> st : all.values()) {
	    Object sl = st.get("slots");
	    if(!(sl instanceof List))
		continue;
	    for(Object o : (List<?>)sl) {
		Map<String, Object> s = Json.obj(o);
		String name = Json.str(s.get("name"));
		if(name == null)
		    continue;
		String hay = (name + " " + s.get("lines") + " " + s.get("res")).toLowerCase();
		if(!hay.contains(lq))
		    continue;
		boolean out = Boolean.TRUE.equals(s.get("soldout"));
		String line = Json.str(st.get("market")) + ": " + haven.bot.Market.offer(s) + (Boolean.TRUE.equals(st.get("unreachable")) ? " (Not able to reach for updated information)" : "");
		hits.add(new Object[] {out ? 1 : 0, haven.bot.Market.num(s.get("pnum")), line});
	    }
	}
	if(hits.isEmpty())
	    return("No offer for \"" + q + "\" at the markets read so far.");
	hits.sort(Comparator.comparingInt((Object[] h) -> (Integer)h[0]).thenComparingInt(h -> (Integer)h[1]));
	StringBuilder b = new StringBuilder("🏪 **Market: " + q + "**");
	int n = 0;
	for(Object[] h : hits) {
	    if(++n > 15) {
		b.append("\n... and ").append(hits.size() - 15).append(" more");
		break;
	    }
	    b.append("\n").append(h[2]);
	}
	return(b.toString());
    }

    /* Notifications */

    public void runstarted(SchedData.Schedule s) {
	post("notify", String.format("▶ Started #%d: %s (%s / %s)", s.id, s.job, s.account, s.chr));
    }

    public void runended(SchedData.Schedule s, long start, long end, Launcher.Result r) {
	String text = String.format("%s #%d: %s (%s / %s), %s%s", r.yielded ? "⏸ Stepped aside" : r.ok ? "✅ OK" : "❌ FAILED", s.id, s.job, s.account, s.chr,
				    duration(end - start), r.yielded ? ("\n" + r.msg) : r.ok ? "" : ("\nWhy: " + r.msg));
	Path png = null;
	if((r.file != null) && !r.file.isEmpty())
	    png = SchedData.dir().resolve("runs").resolve(r.file.replaceFirst("\\.txt$", "") + ".png");
	postfile("notify", text, png);
	if((r.file != null) && !r.file.isEmpty()) {
	    Path result = SchedData.dir().resolve("runs").resolve(r.file);
	    String title = String.format("#%d %s, %s", s.id, s.job, DF.format(new Date(start)));
	    String head = String.format("%s %s (%s / %s), %s. Reply in the thread with what you see (e.g. \"1:20 it walked past the chest\"); I keep the replies with the run.",
					r.ok ? "✅" : "❌", title, s.account, s.chr, duration(end - start));
	    boolean ok = r.ok;
	    new Thread(() -> video(result, title, head, ok), "Run video").start();
	}
    }

    /*
     * Run videos: a message in #run-videos with a thread listing the events.
     * Other replies in the thread are saved to run-....comments.txt.
     * threads.txt maps threads to runs.
     */
    private void video(Path result, String title, String head, boolean ok) {
	boolean rec = Files.isRegularFile(Video.recording(result));
	if(!rec && !Files.isDirectory(Video.frames(result)))
	    return;	/* Not recorded. */
	/* Review sheets: built for every recorded run (kept in the client folder), posted in the thread for failed runs. */
	List<Path> sheets = Review.build(data, result, title);
	Discord d = dc;
	if((d == null) || !enabled())
	    return;
	String why = rec ? "" : ("\n(No recording: " + ((Video.ffmpeg(data) == null) ? "ffmpeg isn't installed on the PC" : "ffmpeg didn't record, see runs\\" + Video.reclog(result).getFileName()) + ")");
	String mid = d.postid(chan("videos"), head + why, null);
	if(mid == null)
	    return;
	try {
	    Object th = d.api("POST", "/channels/" + chan("videos") + "/messages/" + mid + "/threads",
			      Json.map("name", title.length() > 95 ? title.substring(0, 95) : title, "auto_archive_duration", 10080));
	    String tid = Json.str(Json.obj(th).get("id"));
	    /* thread id (= the video message's id), run file, when, title */
	    String ln = tid + "\t" + result.getFileName() + "\t" + System.currentTimeMillis() + "\t" + title.replace('\t', ' ') + "\n";
	    Files.write(SchedData.dir().resolve("threads.txt"), ln.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	    StringBuilder b = new StringBuilder();
	    if(rec) {
		String ff = Video.ffmpeg(data);
		double len = (ff != null) ? Video.length(ff, Video.recording(result)) : -1;
		b.append("**Recording" + ((len > 0) ? (", " + Video.time(len)) : "") + ".** Type `!clip 3:20` here for a normal-speed clip from 3:20, as long as Discord allows (`!clip 3:20 5:00` to end at 5:00).\n");
	    }
	    List<String> ev = Video.eventlines(result);
	    if(!ev.isEmpty()) {
		b.append("**What the bot did:**\n");
		for(String e : ev)
		    b.append('`').append(e.substring(0, e.indexOf(' '))).append('`').append(e.substring(e.indexOf(' '))).append('\n');
	    }
	    if(!sheets.isEmpty())
		b.append(ok ? "Type `!sheets` here for the run's stills as " + sheets.size() + " picture(s).\n" : "");
	    if(b.length() > 0)
		d.send(tid, b.toString());
	    if(!ok && !sheets.isEmpty())
		postsheets(d, tid, sheets);
	} catch(Exception e) {
	    System.err.println("Discord: no thread for the video: " + e.getMessage());
	}
    }

    /* A run's review sheets, one message each, into its thread. */
    private static void postsheets(Discord d, String tid, List<Path> sheets) {
	for(int i = 0; i < sheets.size(); i++)
	    d.sendfile(tid, (i == 0) ? ("**The run in " + sheets.size() + " picture(s)** (numbered stills; say e.g. \"#14 it clicked the wrong pile\")") : "", sheets.get(i));
    }

    /* /login: adding a game account from Discord */

    /* Once connected: registers the /login command (usable in the server and in a DM with the bot). */
    private void register() {
	Discord d = dc;
	if((d == null) || (d.appid == null))
	    return;
	try {
	    d.api("PUT", "/applications/" + d.appid + "/commands", Arrays.asList(
		      Json.map("name", "login", "type", 1, "description", "Add a game account to the Scheduler (asks for its user name and password in a private form)",
			       "contexts", Arrays.asList(0, 1), "integration_types", Arrays.asList(0))));
	} catch(RuntimeException e) {
	    System.err.println("Discord: couldn't register /login: " + e.getMessage());
	}
    }

    private static String userof(Map<String, Object> it) {
	Map<String, Object> u = Json.obj(Json.obj(it.get("member")).get("user"));
	if(u.isEmpty())
	    u = Json.obj(it.get("user"));
	return(Json.str(u.get("id")));
    }

    private void respond(Map<String, Object> it, Object body) {
	dc.api("POST", "/interactions/" + Json.str(it.get("id")) + "/" + Json.str(it.get("token")) + "/callback", body);
    }

    private static Map<String, Object> input(String id, String label, String hint) {
	return(Json.map("type", 1, "components", Arrays.asList(
			    Json.map("type", 4, "custom_id", id, "label", label, "style", 1, "required", true, "max_length", 100, "placeholder", hint))));
    }

    /*
     * Interactions: /login answers with a modal (user name, password). On
     * submit the client logs in once and saves its token; the reply is ephemeral.
     */
    private void interaction(Map<String, Object> it) {
	Discord d = dc;
	if(d == null)
	    return;
	int type = ((Double)it.get("type")).intValue();
	Map<String, Object> data = Json.obj(it.get("data"));
	boolean owner = userof(it).equals(set("owner"));
	if((type == 2) && "login".equals(Json.str(data.get("name")))) {
	    if(!owner) {
		respond(it, Json.map("type", 4, "data", Json.map("content", "Only the owner's account can add game accounts.", "flags", 64)));
		return;
	    }
	    respond(it, Json.map("type", 9, "data", Json.map("custom_id", "login", "title", "Add a game account", "components", Arrays.asList(
				     input("user", "Game user name", "as on the login screen"),
				     input("pass", "Password", "used once to log in; not kept")))));
	    return;
	}
	if((type == 5) && "login".equals(Json.str(data.get("custom_id")))) {
	    if(!owner)
		return;
	    String user = null, pass = null;
	    for(Object row : (List<?>)data.get("components")) {
		for(Object c : (List<?>)Json.obj(row).get("components")) {
		    Map<String, Object> cm = Json.obj(c);
		    if("user".equals(Json.str(cm.get("custom_id")))) user = Json.str(cm.get("value"));
		    if("pass".equals(Json.str(cm.get("custom_id")))) pass = Json.str(cm.get("value"));
		}
	    }
	    /* Answer within Discord's 3 seconds ("thinking..."), privately; the result follows. */
	    respond(it, Json.map("type", 5, "data", Json.map("flags", 64)));
	    String msg = addaccount((user == null) ? "" : user.trim(), (pass == null) ? "" : pass);
	    pass = null;
	    try {
		d.api("PATCH", "/webhooks/" + d.appid + "/" + Json.str(it.get("token")) + "/messages/@original", Json.map("content", msg));
	    } catch(RuntimeException e) {
		System.err.println("Discord: couldn't answer /login: " + e.getMessage());
	    }
	}
    }

    private String addaccount(String user, String pass) {
	if(user.isEmpty() || pass.isEmpty())
	    return("❌ Both the user name and the password are needed.");
	Launcher.Result r = Launcher.login(data, user, pass);
	if(!r.ok)
	    return("❌ Couldn't log in as " + user + ": " + r.msg);
	String token = null;
	for(Map.Entry<String, String> e : SchedulerApp.savedlogins().entrySet()) {
	    if(e.getKey().equalsIgnoreCase(user))
		token = e.getValue();
	}
	if(token == null)
	    return("❌ Logged in as " + user + ", but the client saved no login token (try again, or add it in the Scheduler).");
	List<String> chars = new ArrayList<>();
	for(String c : r.msg.replaceFirst("^characters: ?", "").split(",")) {
	    if(!c.trim().isEmpty())
		chars.add(c.trim());
	}
	boolean isnew;
	synchronized(data) {
	    SchedData.Account a = null;
	    for(SchedData.Account x : data.accounts) {
		if(x.user.equalsIgnoreCase(user))
		    a = x;
	    }
	    isnew = (a == null);
	    if(isnew) {
		a = new SchedData.Account();
		a.name = user;
		data.accounts.add(a);
	    }
	    a.user = user;
	    a.token = token;
	    if(!chars.isEmpty()) {
		a.chars.clear();
		a.chars.addAll(chars);
	    }
	    data.save();
	}
	app.changed();
	return(String.format("✅ %s account %s; characters: %s. Use them in `!add CHARACTER | WHEN | JOB`.", isnew ? "Added" : "Renewed the login of",
			     user, chars.isEmpty() ? "none found" : String.join(", ", chars)));
    }

    /* threads.txt: {thread id, run file, when (ms or ""), title}, oldest first. */
    private static List<String[]> videos() {
	List<String[]> ret = new ArrayList<>();
	try {
	    for(String ln : Files.readAllLines(SchedData.dir().resolve("threads.txt"), StandardCharsets.UTF_8)) {
		String[] p = ln.split("\t", -1);
		if(p.length >= 2)
		    ret.add(new String[] {p[0], p[1], (p.length > 2) ? p[2] : "", (p.length > 3) ? p[3] : p[1]});
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    private static synchronized void forget(Set<String> tids) {
	List<String> keep = new ArrayList<>();
	for(String[] v : videos()) {
	    if(!tids.contains(v[0]))
		keep.add(String.join("\t", v));
	}
	try {
	    Files.write(SchedData.dir().resolve("threads.txt"), keep, StandardCharsets.UTF_8);
	} catch(Exception e) {
	}
    }

    /*
     * Deletes a run video from Discord: its thread and the message
     * with the video (the thread's id is the message's). everything: the
     * run's video files, frames and comments on this PC too (the run log
     * and screenshot stay). Returns null, or why it failed.
     */
    private String delvideo(String tid, boolean everything) {
	Discord d = dc;
	if(d == null)
	    return("Discord isn't connected");
	String run = threadrun(tid);
	try {
	    d.api("DELETE", "/channels/" + tid, null);
	} catch(RuntimeException e) {
	    if(!e.getMessage().contains("404"))
		return(e.getMessage() + " (the bot needs Manage Threads)");
	}
	try {
	    d.api("DELETE", "/channels/" + chan("videos") + "/messages/" + tid, null);
	} catch(RuntimeException e) {
	    if(!e.getMessage().contains("404"))
		return(e.getMessage());
	}
	forget(Collections.singleton(tid));
	if(everything && (run != null)) {
	    try {
		delfiles(run.replaceFirst("[.]txt$", ""));
	    } catch(Exception e) {
		return("deleted from Discord, but not all files on the PC: " + e.getMessage());
	    }
	}
	return(null);
    }

    /* A run's recording files on this PC (the run log and screenshot stay); true if there were any. */
    private boolean delfiles(String base) throws java.io.IOException {
	Path runs = SchedData.dir().resolve("runs");
	boolean any = false;
	for(String ext : new String[] {".mp4", ".discord.mp4", ".mkv", ".clip.mp4", ".events.txt", ".rec-log.txt", ".comments.txt"})
	    any |= Files.deleteIfExists(runs.resolve(base + ext));
	Path fr = runs.resolve(base + ".frames");
	if(Files.isDirectory(fr)) {
	    try(DirectoryStream<Path> ds = Files.newDirectoryStream(fr)) {
		for(Path p : ds)
		    Files.deleteIfExists(p);
	    }
	    Files.deleteIfExists(fr);
	    any = true;
	}
	try {
	    any |= Review.delete(Review.root(data).resolve(base));
	} catch(java.io.IOException e) {
	}
	return(any);
    }

    /*
     * Removes recordings whose thread no longer exists, started before
     * `before`. Returns how many runs were cleaned.
     */
    private int delorphans(long before) {
	Set<String> threaded = new HashSet<>();
	for(String[] v : videos())
	    threaded.add(v[1].replaceFirst("[.]txt$", ""));
	Set<String> bases = new TreeSet<>();
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(SchedData.dir().resolve("runs"), "run-*")) {
	    for(Path p : ds) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(run-([0-9]+))[.](mkv|mp4|discord[.]mp4|clip[.]mp4|events[.]txt|rec-log[.]txt|comments[.]txt|frames)$").matcher(p.getFileName().toString());
		if(m.matches() && !threaded.contains(m.group(1)) && (Long.parseLong(m.group(2)) < before))
		    bases.add(m.group(1));
	    }
	} catch(Exception e) {
	}
	int n = 0;
	for(String b : bases) {
	    try {
		if(delfiles(b))
		    n++;
	    } catch(Exception e) {
	    }
	}
	return(n);
    }

    private static long[] delpath(Path p, boolean dry) {
	long[] ret = {0, 0};
	try {
	    if(Files.isDirectory(p)) {
		try(DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
		    for(Path c : ds) {
			long[] g = delpath(c, dry);
			ret[0] += g[0]; ret[1] += g[1];
		    }
		}
		if(!dry)
		    Files.deleteIfExists(p);
	    } else if(Files.isRegularFile(p)) {
		long sz = Files.size(p);
		if(dry || Files.deleteIfExists(p)) {
		    ret[0]++; ret[1] += sz;
		}
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    /*
     * Every video and picture of runs started before `before` (videos,
     * clips, stills, end screenshots, event lists, recorder logs), and
     * every review sheet folder, those of hand-played recordings too
     * (unless written to in the last 10 minutes: one may be going on).
     * Run logs, the logs of hand-played recordings and thread replies stay. {files, bytes} deleted, or with
     * dry, that would be.
     */
    private long[] clearmedia(long before, boolean dry) {
	long[] ret = {0, 0};
	java.util.regex.Pattern media = java.util.regex.Pattern.compile("^run-([0-9]+)[.](mkv|mp4|discord[.]mp4|clip[.]mp4|png|events[.]txt|rec-log[.]txt|frames)$");
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(SchedData.dir().resolve("runs"), "run-*")) {
	    for(Path p : ds) {
		java.util.regex.Matcher m = media.matcher(p.getFileName().toString());
		if(m.matches() && (Long.parseLong(m.group(1)) < before)) {
		    long[] g = delpath(p, dry);
		    ret[0] += g[0]; ret[1] += g[1];
		}
	    }
	} catch(Exception e) {
	}
	Path rv = Review.root(data);
	if(Files.isDirectory(rv)) {
	    try(DirectoryStream<Path> ds = Files.newDirectoryStream(rv)) {
		for(Path p : ds) {
		    String nm = p.getFileName().toString();
		    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^run-([0-9]+)$").matcher(nm);
		    boolean old;
		    if(m.matches())
			old = Long.parseLong(m.group(1)) < before;
		    else
			old = nm.startsWith("manual-") && (System.currentTimeMillis() - newest(p) > 600_000);
		    if(old && nm.startsWith("manual-")) {
			/* Its pictures; the text (log.txt, review.txt) stays, like run logs. */
			try(DirectoryStream<Path> cs = Files.newDirectoryStream(p)) {
			    for(Path c : cs) {
				if(c.getFileName().toString().endsWith(".txt"))
				    continue;
				long[] g = delpath(c, dry);
				ret[0] += g[0]; ret[1] += g[1];
			    }
			}
		    } else if(old) {
			long[] g = delpath(p, dry);
			ret[0] += g[0]; ret[1] += g[1];
		    }
		}
	    } catch(Exception e) {
	    }
	}
	return(ret);
    }

    /* The newest modification time in a folder (one level down too). */
    private static long newest(Path dir) {
	long t = 0;
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
	    for(Path p : ds)
		t = Math.max(t, Files.isDirectory(p) ? Math.max(Files.getLastModifiedTime(p).toMillis(), newest(p)) : Files.getLastModifiedTime(p).toMillis());
	} catch(Exception e) {
	}
	return(t);
    }

    /* The run file a video thread belongs to, or null. */
    private static String threadrun(String channel) {
	try {
	    for(String ln : Files.readAllLines(SchedData.dir().resolve("threads.txt"), StandardCharsets.UTF_8)) {
		String[] p = ln.split("\t");
		if((p.length >= 2) && p[0].equals(channel))
		    return(p[1]);
	    }
	} catch(Exception e) {
	}
	return(null);
    }

    public static String duration(long ms) {
	long s = ms / 1000;
	if(s < 60)
	    return(s + " s");
	if(s < 3600)
	    return((s / 60) + " min " + (s % 60) + " s");
	return((s / 3600) + " h " + ((s % 3600) / 60) + " min");
    }

    /* Every 5 s: new info and alert lines, and the daily summary. */
    private void watch() {
	String lastday = null;
	while(true) {
	    try {
		Thread.sleep(5000);
		if(!enabled())
		    continue;
		if((hello != null) && (dc != null) && dc.state().startsWith("connected")) {
		    reply(hello);
		    hello = null;
		}
		for(String l : newlines(Notify.ALERTS))
		    alert(l);
		questions();
		for(String l : newlines(Notify.INFO)) {
		    if(l.startsWith(Notify.CHARTS)) {
			if(!Notify.muted("charts"))
			    harvestcharts(l.substring(Notify.CHARTS.length()));
		    } else {
			/* "@kind:KIND text": not posted while that kind is muted (!mute). */
			String[] k = Notify.kindof(l);
			if(!Notify.muted(k[0]) && !k[1].isEmpty())
			    post("info", k[1].replace(Notify.NL, "\n"));
		    }
		}
		String at = set("daily");
		if(at.matches("\\d{1,2}:\\d{2}")) {
		    LocalTime t = LocalTime.parse((at.length() == 4) ? "0" + at : at);
		    LocalDateTime now = LocalDateTime.now();
		    String day = now.toLocalDate().toString();
		    if(!day.equals(lastday) && !now.toLocalTime().isBefore(t) && now.toLocalTime().isBefore(t.plusMinutes(5))) {
			lastday = day;
			post("notify", summary(24));
		    }
		}
	    } catch(InterruptedException e) {
		return;
	    } catch(RuntimeException e) {
		e.printStackTrace();
	    }
	}
    }

    /* An alerts.txt line to #scheduler-notifications, with its picture when it names one (then deleted). */
    private void alert(String l) {
	int p = l.indexOf(Notify.PIC);
	if(p < 0) {
	    post("notify", "⚠ " + l);
	    return;
	}
	String text = "⚠ " + l.substring(0, p);
	Path png = Store.dir().resolve(Notify.PICS).resolve(l.substring(p + Notify.PIC.length()).trim()).normalize();
	if(png.startsWith(Store.dir().resolve(Notify.PICS)) && Files.exists(png)) {
	    postfile("notify", text, png);
	    try {
		Files.deleteIfExists(png);
	    } catch(Exception e) {
	    }
	} else {
	    post("notify", text);
	}
    }

    /* Questions from a run not posted yet: to #scheduler-notifications, with their picture. */
    private void questions() {
	Path d = Store.dir().resolve(Notify.QUESTIONS);
	if(!Files.isDirectory(d) || (dc == null) || !dc.state().startsWith("connected"))
	    return;
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(d, "q-*.txt")) {
	    for(Path f : ds) {
		String nm = f.getFileName().toString();
		String n = nm.substring(2, nm.length() - 4);
		Path sent = d.resolve("q-" + n + ".sent"), png = d.resolve("q-" + n + ".png");
		if(Files.exists(sent))
		    continue;
		String text = "❓ **#" + n + "** " + new String(Files.readAllBytes(f), StandardCharsets.UTF_8).trim() + "\nAnswer `!yes " + n + "` or `!no " + n + "`";
		if(Files.exists(png))
		    postfile("notify", text, png);
		else
		    post("notify", text);
		Files.write(sent, new byte[0]);
	    }
	} catch(Exception e) {
	}
    }

    /* !yes N / !no N: the answer to a run's question N. */
    private String answer(String rest, String yn) {
	String n = rest.trim().replace("#", "");
	Path d = Store.dir().resolve(Notify.QUESTIONS);
	if(!n.matches("\\d+") || !Files.exists(d.resolve("q-" + n + ".txt")))
	    return("No open question #" + n + ".");
	try {
	    Files.write(d.resolve("q-" + n + ".ans"), yn.getBytes(StandardCharsets.UTF_8));
	} catch(Exception e) {
	    return("Couldn't save the answer: " + e.getMessage());
	}
	return("#" + n + ": " + yn + ". The run picks it up within a few seconds.");
    }

    private List<String> newlines(String file) {
	List<String> ret = new ArrayList<>();
	Path p = Store.dir().resolve(file);
	long sz = size(p), off = offsets.getOrDefault(file, sz);
	if(sz < off)
	    off = 0;	/* Started over. */
	if(sz == off)
	    return(ret);
	try(java.io.RandomAccessFile f = new java.io.RandomAccessFile(p.toFile(), "r")) {
	    f.seek(off);
	    byte[] b = new byte[(int)Math.min(sz - off, 1 << 20)];
	    f.readFully(b);
	    String s = new String(b, StandardCharsets.UTF_8);
	    int end = s.lastIndexOf('\n');
	    if(end < 0)
		return(ret);	/* A line still being written. */
	    off += s.substring(0, end + 1).getBytes(StandardCharsets.UTF_8).length;
	    for(String ln : s.substring(0, end).split("\n")) {
		int tab = ln.indexOf('\t');
		ret.add((tab >= 0) ? ln.substring(tab + 1) : ln);
	    }
	} catch(Exception e) {
	}
	offsets.put(file, off);
	return(ret);
    }

    private String summary(int hours) {
	long since = System.currentTimeMillis() - hours * 3600000L;
	int ok = 0, bad = 0;
	long took = 0;
	List<String> fails = new ArrayList<>();
	for(String[] h : SchedData.history()) {
	    long st = Long.parseLong(h[0]);
	    if(st < since)
		continue;
	    took += Long.parseLong(h[1]) - st;
	    if(h[4].equals("OK")) {
		ok++;
	    } else {
		bad++;
		fails.add(String.format("  #%s %s: %s", h[2], DF.format(new Date(st)), h[5]));
	    }
	}
	StringBuilder b = new StringBuilder(String.format("📋 Last %d hours: %d run(s) OK, %d failed, %s in all", hours, ok, bad, duration(took)));
	for(String f : fails)
	    b.append('\n').append(f);
	b.append('\n').append(next(3));
	return(b.toString());
    }

    /* Commands */

    private void onmsg(Discord.Msg m) {
	if(m.bot || (m.content == null))
	    return;
	/* A reply in a run video's thread: kept with the run. */
	String run = threadrun(m.channel);
	if(run != null) {
	    /* "!clip 3:20 [5:00]" in a run's thread: a normal-speed clip of the recording from then. */
	    if(m.content.trim().toLowerCase().startsWith("!clip") && m.author.equals(set("owner"))) {
		String[] w = m.content.trim().split("\\s+");
		double from = (w.length > 1) ? Video.parsetime(w[1]) : -1, to = (w.length > 2) ? Video.parsetime(w[2]) : -1;
		String tid = m.channel;
		Discord d = dc;
		if(d == null)
		    return;
		if(from < 0) {
		    d.send(tid, "Give a start time: `!clip 3:20` (or `!clip 3:20 5:00`).");
		    return;
		}
		Path result = SchedData.dir().resolve("runs").resolve(run);
		new Thread(() -> {
			d.send(tid, "Cutting the recording from " + Video.time(from) + "...");
			Video.Clip c = Video.clip(data, result, from, to);
			if(c.file == null) {
			    d.send(tid, "No clip: " + c.error + ".");
			    return;
			}
			String txt = String.format("%s to %s%s", Video.time(c.from), Video.time(c.to),
						   ((c.length > 0) && (c.to < c.length - 1)) ? String.format(" (of %s; next: `!clip %s`)", Video.time(c.length), Video.time(c.to)) : "");
			d.sendfile(tid, txt, c.file);
			try {Files.deleteIfExists(c.file);} catch(java.io.IOException e) {}
		}, "Run clip").start();
		return;
	    }
	    /* "!sheets" in a run's thread: its review sheets, built again so that comments' times are in them. */
	    if(m.content.trim().toLowerCase().startsWith("!sheets") && m.author.equals(set("owner"))) {
		String tid = m.channel;
		Discord d = dc;
		if(d == null)
		    return;
		Path result = SchedData.dir().resolve("runs").resolve(run);
		new Thread(() -> {
			List<Path> sheets = Review.build(data, result, run.replaceFirst("\\.txt$", ""));
			if(sheets.isEmpty())
			    d.send(tid, "This run has no stills to show.");
			else
			    postsheets(d, tid, sheets);
		}, "Run sheets").start();
		return;
	    }
	    /* "!delete" in a video's own thread deletes that video. */
	    if(m.content.trim().toLowerCase().startsWith("!delete") && m.author.equals(set("owner"))) {
		/* !delete in the thread also deletes the recording on the PC (the run log and screenshot stay). */
		String why = delvideo(m.channel, true);
		if(why != null)
		    post("videos", "Couldn't delete that video: " + why);
		return;
	    }
	    try {
		Path f = SchedData.dir().resolve("runs").resolve(run.replaceFirst("\\.txt$", "") + ".comments.txt");
		String ln = String.format("%s %s: %s\n", m.time, m.authorname, m.content);
		Files.write(f, ln.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		/* The sheets again, with the stills at the times the comment names and the comment in review.txt. */
		Path result = SchedData.dir().resolve("runs").resolve(run);
		new Thread(() -> Review.build(data, result, run.replaceFirst("\\.txt$", "")), "Run sheets").start();
	    } catch(Exception e) {
	    }
	    return;
	}
	if(!m.content.startsWith("!"))
	    return;
	if(!m.channel.equals(chan("commands")))
	    return;
	if(!m.author.equals(set("owner"))) {
	    reply("Only the owner's account can give commands.");
	    return;
	}
	String line = m.content.trim();
	int sp = line.indexOf(' ');
	String cmd = ((sp < 0) ? line.substring(1) : line.substring(1, sp)).toLowerCase();
	String rest = (sp < 0) ? "" : line.substring(sp + 1).trim();
	try {
	    reply(command(cmd, rest));
	} catch(RuntimeException e) {
	    reply("❌ " + e.getMessage());
	}
    }

    private void reply(String text) {post("commands", text);}

    private static final String[][] HELP = {
	{"status", "!status", "What is running, what the bot is doing now, and the next runs."},
	{"runs", "!runs [N]", "The last N runs (default 10) with their results and how long they took."},
	{"schedules", "!schedules", "Every schedule with its number."},
	{"add", "!add CHARACTER | WHEN | JOB", "Adds a schedule. WHEN: daily 06:00 / days Mon,Wed 06:00 / every 3 (hours) / once 2026-12-24 06:30. "
	 + "JOB: a bot and its settings, as in the Scheduler, e.g. farmq field=\"Flax Q\" seeds=\"Q seeds\". CHARACTER may be ACCOUNT/CHARACTER. "
	 + "Example: !add Mario | every 3 | farmq field=\"Flax Q\" seeds=\"Q seeds\""},
	{"edit", "!edit N what=value | what=value", "Changes schedule N. what: when, job, limit (minutes), record (on/off), char,busy (wait or skip: when its account is already running something, wait for that run to end or skip until the next time),default (on/off: a default job runs whenever its character is free, gets clear before the character's scheduled jobs and starts again after). Example: !edit 3 when=every 4 | limit=90 | busy=skip. A report schedule: when, report (KIND WHAT DAYS), what, days, channel, e.g. !edit 7 days=90 | channel=information"},
	{"report", "!report [KIND] [WHAT] [DAYS]", "A report as a picture, here and now. KIND: quality (quality farming: best in storage per crop), bulk (bulk farming harvest quality), compare (how fast quality rises on the bulk field and the quality field of a crop, as the change since each one's first run), swill (cisterns and swill used), exp (experience and learning points gained per day, per character and per hour logged in), items (items owned), runs (scheduled runs). WHAT: a crop or item, several with commas, or all (the default: a small chart each). DAYS: how far back, default 30. Examples: `!report quality flax`, `!report compare grapes 60`, `!report quality all 90`, `!report items straw, flax fibres`, `!report runs 7`. `!report` alone lists the kinds and the scheduled reports."},
	{"addreport", "!addreport WHEN | KIND [WHAT] [DAYS] [| CHANNEL]", "Schedules a report. WHEN as for !add. CHANNEL: information (default), commands or scheduler-notifications. Example: `!addreport daily 20:00 | quality all 30`. `!schedules` lists it; !edit, !pause, !resume, !delete and !run (post now) work on it by its number."},
	{"order", "!order AMOUNT ITEM", "Places an order, e.g. `!order 50 any board`: in its order window the character with an order script for it gathers what is still needed. `!order fill any board, any block` has no amount: it goes on until their Storage areas are full (an area's name works too). `!order cancel N` cancels order N, `!order run N` runs it now, outside the window. Order scripts and windows are set on the Scheduler's Orders tab."},
	{"milk", "!milk", "The milk in the Drinking hubs at the last reading (every order run starts with one, every refill makes one), per barrel and cistern, and what orders need; then each kind of milk stored outside the hubs (Milk source cisterns, as last read by milking or hub top-ups). `!report milk` charts it."},
	{"connections", "!connections", "Checks that every waypoint and area is joined to the routes both ways, from the saved routes (no game needed): waypoints with no links, parts that are cut off, parts that can be reached with no way back (or left with no way in) and through which door, ladder, mine hole or road, and areas with no arrival waypoint. In the game: Waypoints window, Check connections; with Show routes on, cut-off waypoints have a red ring and one-way ones an orange ring."},
	{"exp", "!exp [DAYS] [CHARACTER]", "Experience points and learning points per character: how much each gained while logged in and per hour (every change of the totals is recorded, and both totals at every login and logout), what changed between sessions, what was spent, the totals now, and the encounters seen (the Lore list: a clay pit and the like). DAYS: how far back, default 1. Examples: `!exp`, `!exp 7`, `!exp 7 Mario`. `!exp events [DAYS] [CHARACTER]` (default 30 days) lists every experience event with how often it came, what it gave, and the shortest and usual time between one character's repeats of it (its cooldown is at most the shortest). `!report exp` charts it per day."},
	{"market", "!market ITEM", "Offers at the markets read by the market bot for items whose name holds ITEM, in stock first, cheapest first. `!market unreachable` lists the stands it couldn't get to."},
	{"orders", "!orders", "Open orders with how many are gathered and still to go, and the last few finished ones."},
	{"delete", "!delete N", "Deletes schedule N (asks you to confirm with !delete N yes)."},
	{"pause", "!pause N", "Turns schedule N off."},
	{"resume", "!resume N", "Turns schedule N on again."},
	{"run", "!run N", "Runs schedule N now, if its account is free and there is a free slot (Settings: most runs at once)."},
	{"yes", "!yes N", "Answers yes to a run's question N (posted in #scheduler-notifications), e.g. whether the clearing job may destroy a kind of object."},
	{"no", "!no N", "Answers no to a run's question N."},
	{"close", "!close [N|CHARACTER]", "Lists the games open on this PC, numbered; `!close 2` or `!close Mario` closes that game's program at once, also one opened by hand, with no log out first. One still open after 10 s is ended by force."},
	{"pair", "!pair", "A code to pair the phone app with your computers: type it in the app within 10 minutes. It works once."},
	{"phones", "!phones [remove N]", "The paired phones; `!phones remove 2` shuts one out (a lost phone, for example)."},
	{"stop", "!stop N", "Stops run N (`!stop` alone when only one is going on); it ends and logs out."},
	{"videos", "!videos", "The recorded runs in #run-videos, numbered, newest first."},
	{"delvideo", "!delvideo N", "Deletes run videos from Discord: `!delvideo 3`, `!delvideo 2-5`, `!delvideo 1,4`, `!delvideo older 7` (days), `!delvideo all`. Add `everything` to also delete the PC's recordings, frames and comments for those runs (the run log and screenshot stay); `!delvideo everything` (or `all everything`) also deletes recordings whose threads are already gone. Typing `!delete` inside a run's thread deletes that thread and the recording on the PC."},
	{"clearmedia", "!clearmedia", "Frees space on the PC: shows what it would delete, then `!clearmedia yes` deletes every run video, clip, still and screenshot, and every review sheet (hand-played recordings' too), except those of runs going on. Run logs stay, and so do videos already posted in Discord (`!delvideo all` removes those). Also `!deleteall`."},
	{"sheets", "!sheets", "Inside a run's thread in #run-videos: the run's stills as a few numbered pictures (every change of what the bot was doing, the times your replies name, and its last minute). Failed runs get them on their own. They're also saved in the client folder's run-reviews."},
	{"clip", "!clip 3:20", "Inside a run's thread in #run-videos: a normal-speed clip of the run's recording from 3:20, as long as Discord allows; `!clip 3:20 5:00` ends at 5:00. The thread lists what the bot did and when."},
	{"update", "!update", "Pulls the latest code, builds it and restarts the Scheduler on it; the next runs use it. Waits for the runs going on to end, starting no new ones meanwhile. A failed build changes nothing and says why."},
	{"stableupdate", "!stableupdate [FOLDER]", "The way back from `!betaupdate`: closes every Scheduler on the PC, updates and builds the stable folder (the client folder made by MarioClient.exe, or a git checkout on the bot branch), and starts the Scheduler from it. Give the folder the first time (`!stableupdate C:\\Games\\Haven\\client`); it is remembered. Waits for the runs going on to end. A failed build changes nothing."},
	{"betaupdate", "!betaupdate [FOLDER]", "Closes every Scheduler on the PC, pulls and builds the beta folder (a git checkout on the beta branch), and starts the Scheduler from it; the next runs use the beta build. Give the folder the first time (`!betaupdate C:\\MarioClient`); it is remembered. Waits for the runs going on to end, like `!update`. A failed build changes nothing."},
	{"version", "!version", "Which build is in use (its last change)."},
	{"bots", "!bots [NAME]", "The bots a JOB can use; with a name, its settings."},
	{"shot", "!shot N", "A picture of run N's game as it is now (`!shot` alone when only one is going on)."},
	{"log", "!log [N]", "The last N lines of the bot log (default 30)."},
	{"recipe", "!recipe SEARCH", "Cookbook recipes matching a name or ingredient, best first. Also `from:carrot`, `str2>3`, `int>50%`, `fav`, combined with spaces."},
	{"best", "!best FEP [N]", "The top recipes for one FEP at q10: `!best str2`, `!best int1 5`, `!best total`, `!best hunger` (FEPs per hunger)."},
	{"fav", "!fav", "Your favourite recipes (mark them in the game's Cookbook or the Scheduler's Cookbook tab)."},
	{"char", "!char [NAME]", "Your characters with health, stamina and energy; with a name, a picture of the character sheet (portrait, attributes and skills, equipment, inventory, belt)."},
	{"item", "!item NAME", "Items seen whose name has NAME: how many you own and where, the quality range seen, which areas put or take them."},
	{"area", "!area [NAME] [| CHANGE | CHANGE]", "Areas by folder; with a name, its roles and Put/Take items. Changes, separated by |: `put add ITEM [pile] [keep 500] [min 420] [max 600] [priority 2] [limit 3000] [piles 4]` (min/max: the qualities stored here, either may be left out; priority: higher first when several areas take a copy; limit and piles: Storage areas, the most kept here and the most stockpiles, trimmed by Manage inventory), `put remove ITEM`, `take add ITEM`, `take remove ITEM`, `role add ROLE` (e.g. crop:Flax, storage), `role remove ROLE`, `storage containers|barrels|piles` (a Storage area's kind; barrels and piles hold one item, the same in Put and Take), `rename NEW`, `folder NEW`. Example: `!area Flax storage | put add flax fibres pile keep 500`. Areas are added, deleted and drawn in the game."},
	{"buffs", "!buffs", "Buffs seen on your characters with their text, and which are muted. #scheduler-notifications is alerted when a buff appears (at login or while playing) that wasn't there before, and when a buff's text changes (numbers ignored, so a percentage ticking doesn't count), e.g. a broken Thingpeace."},
	{"mutebuff", "!mutebuff NAME [all]", "Stops alerts for a buff appearing (its name or resource, or part of it, as in `!buffs`); its text changes are still alerted. Add `all` to silence those too. `!unmutebuff NAME` turns both back on."},
	{"unmutebuff", "!unmutebuff NAME", "Alerts a muted buff again when it appears and when its text changes."},
	{"mute", "!mute KIND", "Stops one kind of #information post, e.g. `!mute ripe`. `!mutes` lists the kinds; `!unmute KIND` turns it back on."},
	{"unmute", "!unmute KIND", "Posts a muted kind of #information post again."},
	{"mutes", "!mutes", "The kinds of #information post, with 🔇 by the muted ones (`!mute KIND`, `!unmute KIND`)."},
	{"facts", "!facts [WORD|all]", "The last game check's changes and the game facts changed from their defaults; with a word, the facts (names, window titles, buttons, menu options, state numbers the bots rely on) whose key, value or note has it; `all` lists every one."},
	{"fact", "!fact KEY VALUE", "Changes a game fact after a game update, e.g. `!fact win.cistern Water Cistern` or `!fact crop.wheat.stage 4` (the game check suggests these); `!fact KEY default` puts it back. Games use it from their next start."},
	{"accounts", "!accounts", "The game accounts and their characters. Add one with /login (a private form for the user name and password; also works in a DM with the bot)."},
	{"help", "!help [COMMAND]", "This list, or one command in detail."},
    };

    private String command(String cmd, String rest) {
	/* Report schedules share the numbers with run schedules. */
	if(cmd.matches("edit|delete|pause|resume|run") && !rest.isEmpty()) {
	    String[] w = rest.trim().split("\\s+", 2);
	    SchedData.Report r = reportbyid(w[0]);
	    if(r != null) {
		if(cmd.equals("edit") && (w.length < 2))
		    throw(new IllegalArgumentException("Use: !edit N what=value | what=value (`!help edit`)"));
		return(reportcommand(cmd, r, (w.length > 1) ? w[1] : ""));
	    }
	}
	switch(cmd) {
	case "milk": {
	    List<String[]> recs = History.read(Milk.HIST);
	    if(recs.isEmpty())
		return("No milk reading yet: order runs and milk refills read the Drinking hubs.");
	    String[] r = recs.get(recs.size() - 1);
	    /* time, litres, containers, area, details */
	    long t = Long.parseLong(r[0]);
	    String min = data.settings.getProperty("milkmin", "0").trim();
	    double l = History.d(r, 1);
	    boolean low = !min.equals("0") && !Double.isNaN(l) && (l < Double.parseDouble(min));
	    return(String.format("🥛 **Milk** in %s: %s l%s\n%s\nRead %s%s", (r.length > 3) ? r[3] : "the Drinking hubs",
				 Double.isNaN(l) ? "?" : String.format("%.0f", l), low ? (" ⚠️ under the " + min + " l orders need") : "",
				 (r.length > 4) && !r[4].isEmpty() ? r[4] : "no barrels or cisterns of milk",
				 new SimpleDateFormat("EEE d MMM HH:mm").format(new Date(t)),
				 min.equals("0") ? "" : (". Orders need " + min + " l (Scheduler, Orders tab)"))
		   + ((Milk.day() != null) ? ("\n" + Milk.day()) : "")
		   + "\n" + String.join("\n", Milk.storelines(null)));
	}
	case "connections": case "connection": case "connected": {
	    NavCheck.Result r = NavCheck.fromfiles();
	    StringBuilder b = new StringBuilder((r.problems.isEmpty() ? "✅ " : "⚠️ ") + "**" + r.summary() + "**");
	    for(String ln : r.problems)
		b.append("\n• ").append(ln);
	    for(String ln : r.notes)
		b.append("\n_Note: ").append(ln).append('_');
	    return(b.toString());
	}
	case "exp": case "xp": {
	    boolean events = rest.trim().toLowerCase().matches("events?(\\s.*)?");
	    if(events)
		rest = rest.trim().replaceFirst("(?i)^events?\\s*", "");
	    String[] w = rest.trim().split("\\s+", 2);
	    int days = events ? 30 : 1;
	    String who = rest.trim();
	    if(w[0].matches("\\d+")) {
		days = Math.max(1, Math.min(3650, Integer.parseInt(w[0])));
		who = (w.length > 1) ? w[1] : "";
	    }
	    return(events ? ExpReports.events(who, days) : ExpReports.text(who, days));
	}
	case "market":
	    return(marketlist(rest.trim()));
	case "orders":
	    return(orderlist());
	case "order": {
	    String[] w = rest.trim().split("\\s+", 2);
	    if((w.length == 2) && w[0].equalsIgnoreCase("cancel")) {
		SchedData.Order o = data.cancelorder(Integer.parseInt(w[1].replaceFirst("^#", "").trim()));
		app.changed();
		return("Cancelled order #" + o.id + ": " + o.title() + " (" + o.oftext() + ").");
	    }
	    if((w.length == 2) && w[0].equalsIgnoreCase("run")) {
		String why = app.runorder(Integer.parseInt(w[1].replaceFirst("^#", "").trim()));
		return((why == null) ? "Started." : ("Not started: " + why));
	    }
	    if((w.length == 2) && w[0].equalsIgnoreCase("fill")) {
		List<String> said = new ArrayList<>();
		for(String nm : w[1].trim().split("(?i)\\s*,\\s*(and\\s+)?|\\s+and\\s+")) {
		    try {
			said.add(placefill(fillitem(nm.trim())));
		    } catch(IllegalArgumentException e) {
			said.add(nm + ": " + e.getMessage());
		    }
		}
		return(String.join("\n", said));
	    }
	    int amt;
	    try {
		amt = Integer.parseInt(w[0]);
	    } catch(NumberFormatException e) {
		throw(new IllegalArgumentException("Use: !order AMOUNT ITEM, e.g. !order 50 any board (`!help order`)"));
	    }
	    if((w.length < 2) || (amt <= 0))
		throw(new IllegalArgumentException("Use: !order AMOUNT ITEM, e.g. !order 50 any board"));
	    String res = finditem(w[1]);
	    if(res == null)
		return("Several items match \"" + w[1] + "\": be more precise (`!item " + w[1] + "` lists them).");
	    return(placeorder(res, amt));
	}
	case "report":
	case "reports": {
	    if(rest.isEmpty()) {
		StringBuilder b = new StringBuilder("**Reports** (`!report KIND [WHAT] [DAYS]`, e.g. `!report quality flax 90`)\n");
		for(String[] k : Reports.KINDS)
		    b.append("`").append(k[0]).append("` ").append(k[1]).append(": ").append(k[2]).append('\n');
		synchronized(data) {
		    if(!data.reports.isEmpty())
			b.append("\n**Scheduled**\n");
		    for(SchedData.Report r : data.reports)
			b.append(describe(r)).append('\n');
		}
		return(b.toString());
	    }
	    Object[] sp = reportspec(rest);
	    String why = postreport((String)sp[0], (String)sp[1], (Integer)sp[2], "commands");
	    return(why);
	}
	case "addreport": {
	    String[] p = rest.split("\\|", 3);
	    if(p.length < 2)
		throw(new IllegalArgumentException("Use: !addreport WHEN | KIND [WHAT] [DAYS] [| CHANNEL] (`!help addreport`)"));
	    String err = SchedData.checkwhen(p[0].trim());
	    if(err != null)
		throw(new IllegalArgumentException("when: " + err));
	    Object[] sp = reportspec(p[1]);
	    SchedData.Report r = new SchedData.Report();
	    r.when = p[0].trim();
	    r.kind = (String)sp[0]; r.what = (String)sp[1]; r.days = (Integer)sp[2];
	    if(p.length > 2)
		r.channel = chankey(p[2]);
	    synchronized(data) {
		r.id = data.newid();
		r.last = System.currentTimeMillis();	/* due at the next time, not at once */
		data.reports.add(r);
		data.save();
	    }
	    app.changed();
	    return("Added: " + describe(r));
	}
	case "help": {
	    StringBuilder b = new StringBuilder();
	    for(String[] h : HELP) {
		if(rest.isEmpty())
		    b.append('`').append(h[1]).append("` ").append(h[2].split("\\. ")[0].replaceFirst("\\.$", "")).append('\n');
		else if(h[0].equalsIgnoreCase(rest.replaceFirst("^!", "")))
		    return("`" + h[1] + "`\n" + h[2]);
	    }
	    if(!rest.isEmpty())
		return("No command called " + rest + ". `!help` lists them.");
	    return("**Commands** (`!help add` for one in detail)\n" + b);
	}
	case "status": {
	    /* As a picture, like the character card; the text if that fails. */
	    Path png = StatusCard.png(statusdata());
	    if(png == null)
		return(status());
	    postfile("commands", "📊 Status", png);
	    return(null);
	}
	case "runs": {
	    int n = rest.isEmpty() ? 10 : Integer.parseInt(rest.trim());
	    StringBuilder b = new StringBuilder();
	    int i = 0;
	    for(String[] h : SchedData.history()) {
		if(i++ >= n)
		    break;
		long st = Long.parseLong(h[0]), en = Long.parseLong(h[1]);
		b.append(String.format("%s #%s %s, %s (%s): %s\n", h[4].equals("OK") ? "✅" : "❌", h[2], DF.format(new Date(st)), duration(en - st), h[3], h[5]));
	    }
	    return((b.length() == 0) ? "No runs yet." : b.toString());
	}
	case "schedules": {
	    StringBuilder b = new StringBuilder();
	    synchronized(data) {
		for(SchedData.Schedule s : data.schedules)
		    b.append(describe(s)).append('\n');
		for(SchedData.Report r : data.reports)
		    b.append(describe(r)).append('\n');
	    }
	    return((b.length() == 0) ? "No schedules. `!help add` shows how to add one." : b.toString());
	}
	case "add": {
	    String[] p = rest.split("\\|", 3);
	    if(p.length < 3)
		throw(new IllegalArgumentException("Use: !add CHARACTER | WHEN | JOB (`!help add`)"));
	    SchedData.Schedule s = new SchedData.Schedule();
	    setchar(s, p[0].trim());
	    setwhen(s, p[1].trim());
	    setjob(s, p[2].trim());
	    add(s);
	    return("Added: " + describe(s));
	}
	case "edit": {
	    int sp = rest.indexOf(' ');
	    if(sp < 0)
		throw(new IllegalArgumentException("Use: !edit N what=value | what=value (`!help edit`)"));
	    SchedData.Schedule s = byid(rest.substring(0, sp));
	    SchedData.Schedule c = copy(s);
	    for(String kv : rest.substring(sp + 1).split("\\|")) {
		int eq = kv.indexOf('=');
		if(eq < 0)
		    throw(new IllegalArgumentException("\"" + kv.trim() + "\": use what=value"));
		String k = kv.substring(0, eq).trim().toLowerCase(), v = kv.substring(eq + 1).trim();
		switch(k) {
		case "when": setwhen(c, v); break;
		case "job": setjob(c, v); break;
		case "char": case "character": setchar(c, v); break;
		case "limit": {
		    int l = Integer.parseInt(v.replaceAll("[^0-9]", ""));
		    if((l < 5) || (l > 24 * 60))
			throw(new IllegalArgumentException("limit is in minutes, 5 to 1440"));
		    c.limit = l;
		    break;
		}
		case "record": c.record = v.toLowerCase().matches("on|yes|1|true"); break;
		case "busy": c.waitbusy = busy(v); break;
		case "long": case "default": c.longjob = v.toLowerCase().matches("on|yes|1|true"); break;
		default: throw(new IllegalArgumentException("Can't change \"" + k + "\":use when, job, limit, record, busy, default or char"));
		}
	    }
	    change(s, c);
	    return("Changed: " + describe(s));
	}
	case "delete": {
	    String[] w = rest.split("\\s+");
	    SchedData.Schedule s = byid(w[0]);
	    if((w.length < 2) || !w[1].equalsIgnoreCase("yes")) {
		return("Delete " + describe(s) + "?\nConfirm with `!delete " + s.id + " yes`");
	    }
	    delete(s);
	    return("Deleted #" + s.id + ".");
	}
	case "pause":
	case "resume": {
	    SchedData.Schedule s = byid(rest);
	    turn(s, cmd.equals("resume"));
	    return((s.on ? "Resumed: " : "Paused: ") + describe(s));
	}
	case "run": {
	    SchedData.Schedule s = byid(rest);
	    String why = app.start(s);
	    if(why != null)
		return("Not started: " + why + ". `!status` shows what is running.");
	    return("Starting #" + s.id + " now.");
	}
	case "recipe":
	case "recipes":
	case "best":
	case "fav": {
	    haven.bot.Cookbook.reload();
	    String q = cmd.equals("fav") ? "fav" : cmd.equals("best") ? "" : rest;
	    String by = "total";
	    int n = 10;
	    if(cmd.equals("best")) {
		String[] w = rest.trim().split("\\s+");
		if(w[0].isEmpty())
		    return("Use: `!best str2` (or agi, int, con, per, cha, dex, wil, psy with 1 or 2; total; hunger for FEPs per hunger) and optionally how many, e.g. `!best int1 5`.");
		by = w[0].toLowerCase();
		if(by.matches("[a-z]{3}"))
		    by += "1";
		if(w.length > 1)
		    n = Math.max(1, Math.min(25, Integer.parseInt(w[1])));
	    }
	    List<haven.bot.Cookbook.Recipe> l = haven.bot.Cookbook.search(q);
	    haven.bot.Cookbook.sort(l, by);
	    if(cmd.equals("best")) {
		String b = by;
		l.removeIf(r -> !b.equals("total") && !b.equals("hunger") && (r.fep(b) <= 0));
	    }
	    if(l.isEmpty())
		return(haven.bot.Cookbook.all().isEmpty() ? "The cookbook is empty: recipes are recorded as food is seen in the game." : "No recipe matches.");
	    StringBuilder b = new StringBuilder(String.format("**%d recipe(s)**%s (values at q10)\n", l.size(), (l.size() > n) ? (", first " + n) : ""));
	    for(int i = 0; (i < n) && (i < l.size()); i++) {
		haven.bot.Cookbook.Recipe r = l.get(i);
		b.append(String.format("%s**%s**: %.2f FEPs, %.2f per ‰ hunger, %.0f%% energy\n  %s\n  _%s_%s\n", r.fav ? "★ " : "", r.name, r.total(),
				       (r.hunger > 0) ? (r.total() / r.hunger) : 0, r.energy, r.fepline(), r.ingline(), r.note.isEmpty() ? "" : ("\n  Note: " + r.note)));
	    }
	    return(b.toString());
	}
	case "char":
	case "chars": {
	    Ledger.reload();
	    Map<String, Map<String, Object>> cs = Ledger.chars();
	    if(cs.isEmpty())
		return("No characters recorded yet: they appear after playing with this client.");
	    if(rest.isEmpty()) {
		StringBuilder b = new StringBuilder("**Characters** (`!char NAME` for one)\n");
		for(Map.Entry<String, Map<String, Object>> e : cs.entrySet())
		    b.append("**").append(e.getKey()).append("**: ").append(meterline(e.getValue())).append(" (").append(LedgerTabs.ago(e.getValue().get("at"))).append(")\n");
		return(b.toString());
	    }
	    Map<String, Object> c = null;
	    for(Map.Entry<String, Map<String, Object>> e : cs.entrySet()) {
		if(e.getKey().equalsIgnoreCase(rest.trim()) || ((c == null) && e.getKey().toLowerCase().contains(rest.trim().toLowerCase())))
		    c = e.getValue();
	    }
	    if(c == null)
		return("No character called " + rest + ". `!char` lists them.");
	    java.nio.file.Path png = LedgerTabs.charpng(c);
	    String text = "**" + Json.str(c.get("name")) + "**: " + meterline(c) + ", updated " + LedgerTabs.ago(c.get("at"));
	    if(png == null)
		return(text);
	    postfile("commands", text, png);
	    return(null);
	}
	case "item":
	case "items": {
	    if(rest.isEmpty())
		return("Use: `!item NAME` (part of the name), e.g. `!item flax`.");
	    Ledger.reload();
	    List<String> hits = new ArrayList<>();
	    String s = rest.trim().toLowerCase();
	    for(Map.Entry<String, Map<String, Object>> e : Ledger.items().entrySet()) {
		String nm = (e.getValue().get("name") != null) ? Json.str(e.getValue().get("name")) : e.getKey();
		if(nm.toLowerCase().contains(s) || e.getKey().toLowerCase().contains(s))
		    hits.add(e.getKey());
	    }
	    if(hits.isEmpty())
		return("No item seen matches \"" + rest + "\".");
	    Areas ar = new Areas("");
	    StringBuilder b = new StringBuilder();
	    for(int i = 0; (i < 8) && (i < hits.size()); i++) {
		String res = hits.get(i);
		Map<String, Object> it = Ledger.items().get(res);
		Map<String, Double> wh = Ledger.where(res);
		double total = 0;
		List<String> ws = new ArrayList<>();
		for(Map.Entry<String, Double> w : wh.entrySet()) {
		    total += w.getValue();
		    ws.add(w.getKey() + " " + Math.round(w.getValue()));
		}
		List<String> put = new ArrayList<>(), take = new ArrayList<>();
		for(Areas.Area a : ar.all()) {
		    if(a.puts(res)) put.add(a.name);
		    if(a.takes(res)) take.add(a.name);
		}
		b.append(String.format("**%s**: %d owned%s%s\n  %s\n  Put in: %s; take from: %s\n", LedgerTabs.itemname(res), Math.round(total),
				       ws.isEmpty() ? "" : (" (" + String.join(", ", ws) + ")"),
				       (it.get("qmin") instanceof Double) ? String.format(", quality seen q%.1f to q%.1f", (Double)it.get("qmin"), (Double)it.get("qmax")) : "",
				       res, put.isEmpty() ? "none" : String.join(", ", put), take.isEmpty() ? "none" : String.join(", ", take)));
	    }
	    if(hits.size() > 8)
		b.append("... and ").append(hits.size() - 8).append(" more; be more precise.");
	    return(b.toString());
	}
	case "area":
	case "areas":
	    return(area(rest));
	case "accounts": {
	    StringBuilder b = new StringBuilder();
	    synchronized(data) {
		for(SchedData.Account a : data.accounts)
		    b.append("**").append(a.name).append("** (").append(a.user).append("): ").append(a.chars.isEmpty() ? "no characters" : String.join(", ", a.chars)).append('\n');
	    }
	    return((b.length() == 0) ? "No accounts. Type `/login` to add one." : (b + "Add one with `/login`."));
	}
	case "videos": {
	    List<String[]> vs = videos();
	    Collections.reverse(vs);
	    if(vs.isEmpty())
		return("No run videos in Discord.");
	    StringBuilder b = new StringBuilder("**Run videos** (newest first; `!delvideo N` deletes one)\n");
	    for(int i = 0; i < vs.size(); i++)
		b.append(i + 1).append(". <#").append(vs.get(i)[0]).append("> ").append(vs.get(i)[3]).append('\n');
	    return(b.toString());
	}
	case "clearmedia":
	case "deletemedia":
	case "deleteall": {
	    /* Runs going on keep their files. */
	    long safe = System.currentTimeMillis();
	    for(SchedData.Schedule r : app.runs())
		safe = Math.min(safe, System.currentTimeMillis() - (r.limit + 15) * 60000L);
	    boolean yes = rest.trim().equalsIgnoreCase("yes");
	    long[] got = clearmedia(safe, !yes);
	    if(got[0] == 0)
		return("No videos or pictures to delete on the PC.");
	    if(!yes)
		return(String.format("That would delete %d video and picture file(s) on the PC, %.1f GB: run videos, clips, stills, screenshots and review sheets, yours from playing by hand too (not those of runs going on). Run logs and the logs of your hand-played recordings stay, and so do videos already posted in Discord. It can't be undone: type `!%s yes` to go ahead.", got[0], got[1] / 1e9, cmd));
	    return(String.format("Deleted %d video and picture file(s) on the PC, %.1f GB. Run logs stay, and so do the videos already posted in Discord (`!delvideo all` removes those).", got[0], got[1] / 1e9));
	}
	case "delvideo":
	case "delvideos": {
	    List<String[]> vs = videos();
	    Collections.reverse(vs);
	    boolean everything = rest.toLowerCase().contains("everything");
	    String spec = rest.toLowerCase().replace("everything", "").trim();
	    /* "!delvideo everything" alone means all of them. */
	    if(spec.isEmpty() && everything)
		spec = "all";
	    List<String[]> pick = new ArrayList<>();
	    /* With everything, all / older N also clean recordings whose thread is already gone. */
	    long orphansbefore = -1;
	    if(spec.startsWith("older")) {
		double days = Double.parseDouble(spec.substring(5).replaceAll("[^0-9.]", ""));
		long before = System.currentTimeMillis() - (long)(days * 86400000);
		orphansbefore = before;
		for(String[] v : vs) {
		    if(!v[2].isEmpty() && (Long.parseLong(v[2]) < before))
			pick.add(v);
		}
	    } else if(spec.equals("all")) {
		pick.addAll(vs);
		orphansbefore = Long.MAX_VALUE;
	    } else {
		for(String part : spec.split("[,\\s]+")) {
		    if(part.isEmpty())
			continue;
		    String[] ab = part.split("-");
		    int a = Integer.parseInt(ab[0]), z = (ab.length > 1) ? Integer.parseInt(ab[1]) : a;
		    for(int i = a; i <= z; i++) {
			if((i < 1) || (i > vs.size()))
			    throw(new IllegalArgumentException("No video " + i + " (`!videos` lists " + vs.size() + ")"));
			pick.add(vs.get(i - 1));
		    }
		}
	    }
	    /* Runs going on keep their files: only recordings older than the oldest of them could have started. */
	    long safe = orphansbefore;
	    for(SchedData.Schedule r : app.runs())
		safe = Math.min(safe, System.currentTimeMillis() - (r.limit + 15) * 60000L);
	    int orphans = (everything && (orphansbefore >= 0)) ? delorphans(safe) : 0;
	    if(pick.isEmpty() && (orphans > 0))
		return(String.format("Deleted the recordings of %d run(s) on the PC whose threads were already gone (their logs and screenshots stay).", orphans));
	    if(pick.isEmpty())
		return("Nothing to delete. Use: `!delvideo N`, `!delvideo 2-5`, `!delvideo older 7`, `!delvideo all`; add `everything` to delete the PC's copies too.");
	    int ok = 0;
	    List<String> bad = new ArrayList<>();
	    for(String[] v : pick) {
		String why = delvideo(v[0], everything);
		if(why == null)
		    ok++;
		else
		    bad.add(v[3] + ": " + why);
	    }
	    return(String.format("Deleted %d video(s) from Discord%s.", ok, everything ? " and their files on the PC" : " (the PC keeps its copies and frames)")
		   + ((orphans > 0) ? String.format("\nAlso deleted the recordings of %d run(s) whose threads were already gone.", orphans) : "")
		   + (bad.isEmpty() ? "" : "\nNot deleted:\n" + String.join("\n", bad)));
	}
	case "update": {
	    return(startupdate());
	}
	case "betaupdate":
	case "stableupdate": {
	    return(startswitch(cmd.equals("betaupdate"), rest.trim(), false));
	}
	case "version":
	    return("Build: " + Updater.version(data));
	case "close":
	    return(close(rest.trim()));
	case "pair":
	    return(app.phone.pairtext());
	case "phones":
	    return(app.phone.phones(rest.trim()));
	case "yes":
	case "no":
	    return(answer(rest, cmd));
	case "stop": {
	    /* !stop N for one run; plain !stop when only one is running. */
	    List<SchedData.Schedule> rs = app.runs();
	    SchedData.Schedule r = null;
	    if(!rest.trim().isEmpty()) {
		r = byid(rest);
		if(!app.isrunning(r))
		    return("#" + r.id + " isn't running." + (rs.isEmpty() ? "" : " Going on: " + ids(rs) + "."));
	    } else if(rs.size() == 1) {
		r = rs.get(0);
	    } else if(rs.size() > 1) {
		return("Several runs are going on: " + ids(rs) + ". Say which, e.g. `!stop " + rs.get(0).id + "`.");
	    }
	    try {
		askstop((r == null) ? "" : Integer.toString(r.id));
	    } catch(java.io.IOException e) {
		return("Couldn't ask the client to stop: " + e.getMessage());
	    }
	    return((r == null) ? "Asked a client started by hand to stop its bot (no scheduled run is going on)." : ("Stopping #" + r.id + "; it will log out."));
	}
	case "bots": {
	    if(!rest.isEmpty()) {
		BotParams.Bot b = BotParams.get(rest.trim());
		if(b == null)
		    return("No bot called " + rest + ". `!bots` lists them.");
		StringBuilder sb = new StringBuilder("**" + b.id + "**: " + b.title + ". " + b.desc + "\n");
		for(BotParams.P p : b.params)
		    sb.append(String.format("`%s=` %s%s%s\n", p.name, p.label, p.required ? " (needed)" : "",
					    ((p.def != null) && !p.def.isEmpty()) ? (", default " + p.def) : ""));
		return(sb.toString());
	    }
	    StringBuilder sb = new StringBuilder("**Bots** (`!bots NAME` for its settings)\n");
	    for(BotParams.Bot b : BotParams.all())
		sb.append('`').append(b.id).append("` ").append(b.title).append('\n');
	    return(sb.toString());
	}
	case "buffs": {
	    /* Buffs seen on the characters, and which are muted. */
	    Set<String> m = BuffWatch.mutes();
	    Map<String, String[]> byres = new TreeMap<>();
	    for(String[] r : BuffWatch.seenlines()) {
		if(r[1].equals("*"))
		    continue;
		String[] o = byres.get(r[1]);
		if((o == null) || (Long.parseLong(r[3]) > Long.parseLong(o[3])))
		    byres.put(r[1], r);
	    }
	    if(byres.isEmpty() && m.isEmpty())
		return("No buffs seen yet: a game notes them when it logs in.");
	    StringBuilder sb = new StringBuilder("**Buffs seen** (🔇 not alerted when it appears, 🔕 nor when its text changes; `!mutebuff NAME [all]`, `!unmutebuff NAME`)\n");
	    SimpleDateFormat df = new SimpleDateFormat("EEE d MMM HH:mm");
	    for(String[] r : byres.values()) {
		boolean mu = BuffWatch.muted(r[1], r[2]), tm = BuffWatch.textmuted(r[1], r[2]);
		sb.append(tm ? "🔕 " : mu ? "🔇 " : "• ").append(r[2]).append(" `").append(r[1]).append("` last on ").append(r[0])
		    .append(", ").append(df.format(new Date(Long.parseLong(r[3]))));
		if(!r[4].isEmpty())
		    sb.append(": ").append((r[4].length() > 120) ? (r[4].substring(0, 117) + "...") : r[4]);
		sb.append('\n');
	    }
	    for(String s2 : m) {
		String bare = s2.startsWith(BuffWatch.TEXTMUTE) ? s2.substring(BuffWatch.TEXTMUTE.length()) : s2;
		boolean shown = false;
		for(String[] r : byres.values())
		    shown |= bare.equals(r[1].toLowerCase()) || bare.equals(r[2].toLowerCase());
		if(!shown && !(s2.startsWith(BuffWatch.TEXTMUTE) && m.contains(bare)))
		    sb.append(s2.startsWith(BuffWatch.TEXTMUTE) ? "🔕 " : "🔇 ").append(bare).append(" (not seen yet)\n");
	    }
	    return(sb.toString());
	}
	case "mutebuff": case "unmutebuff": {
	    String q = rest.trim().replaceAll("^`|`$", "").trim();
	    /* "all": also its text changes. */
	    boolean all = false;
	    if(q.toLowerCase().endsWith(" all")) {
		all = true;
		q = q.substring(0, q.length() - 4).trim().replaceAll("^`|`$", "").trim();
	    }
	    if(q.isEmpty())
		return("Use: `!" + cmd + " NAME` (a buff name or resource from `!buffs`).");
	    /* A seen buff whose name or resource is or contains it; several: ask to be more precise. */
	    String ql = q.toLowerCase();
	    Set<String> hits = new TreeSet<>();
	    String exact = null;
	    for(String[] r : BuffWatch.seenlines()) {
		if(r[1].equals("*"))
		    continue;
		if(r[2].equalsIgnoreCase(q) || r[1].equalsIgnoreCase(q))
		    exact = r[2];
		else if(r[2].toLowerCase().contains(ql) || r[1].toLowerCase().contains(ql))
		    hits.add(r[2]);
	    }
	    String name = (exact != null) ? exact : (hits.size() == 1) ? hits.iterator().next() : q;
	    if((exact == null) && (hits.size() > 1))
		return("Several buffs match \"" + q + "\": " + String.join(", ", hits) + ". Give the whole name.");
	    Set<String> m = BuffWatch.mutes();
	    try {
		if(cmd.equals("mutebuff")) {
		    boolean a = m.add(name.toLowerCase());
		    boolean b = all && m.add(BuffWatch.TEXTMUTE + name.toLowerCase());
		    if(!a && !b)
			return("🔇 " + name + " is already muted.");
		    BuffWatch.setmutes(m);
		    return((all ? "🔕 Muted **" + name + "**: it won't be alerted when it appears or when its text changes."
			    : "🔇 Muted **" + name + "**: it won't be alerted when it appears; a change in its text still is (`!mutebuff " + name + " all` silences that too).")
			   + ((exact == null) && hits.isEmpty() ? " (Not seen yet; muted by that name.)" : ""));
		} else {
		    boolean a = m.remove(name.toLowerCase());
		    boolean b = m.remove(BuffWatch.TEXTMUTE + name.toLowerCase());
		    if(!a && !b)
			return(name + " isn't muted (`!buffs` lists the muted ones).");
		    BuffWatch.setmutes(m);
		    return("🔔 Unmuted **" + name + "**: it is alerted again when it appears.");
		}
	    } catch(java.io.IOException e) {
		throw(new RuntimeException("Couldn't save the mute list: " + e.getMessage()));
	    }
	}
	case "mutes": {
	    Set<String> m = Notify.mutes();
	    StringBuilder sb = new StringBuilder("**#information posts** (🔇 muted; `!mute KIND`, `!unmute KIND`)\n");
	    for(String[] k : Notify.KINDS)
		sb.append(m.contains(k[0]) ? "🔇 `" : "🔔 `").append(k[0]).append("` ").append(k[1]).append('\n');
	    return(sb.toString());
	}
	case "mute": case "unmute": {
	    String k = rest.trim().replaceAll("^`|`$", "").trim().toLowerCase();
	    if(k.isEmpty() || !Notify.iskind(k))
		return((k.isEmpty() ? "" : ("No post kind \"" + k + "\". ")) + "Use: `!" + cmd + " KIND`, one of: " +
		       String.join(", ", Arrays.stream(Notify.KINDS).map(r -> r[0]).toArray(String[]::new)) + " (`!mutes` lists them).");
	    Set<String> m = Notify.mutes();
	    try {
		if(cmd.equals("mute")) {
		    if(!m.add(k))
			return("🔇 `" + k + "` posts are already muted.");
		    Notify.setmutes(m);
		    return("🔇 Muted `" + k + "` posts in #information. `!unmute " + k + "` brings them back.");
		} else {
		    if(!m.remove(k))
			return("`" + k + "` posts aren't muted.");
		    Notify.setmutes(m);
		    return("🔔 `" + k + "` posts are back on in #information.");
		}
	    } catch(java.io.IOException e) {
		throw(new RuntimeException("Couldn't save the mute list: " + e.getMessage()));
	    }
	}
	case "facts": {
	    /* The game facts the bots rely on, and the last game check. */
	    GameFacts.reload();	/* a game may have changed the file */
	    String s = rest.trim().toLowerCase();
	    StringBuilder sb = new StringBuilder();
	    if(s.isEmpty()) {
		List<String> rep = new ArrayList<>();
		try {
		    rep = Files.readAllLines(Store.dir().resolve("gamecheck.txt"), StandardCharsets.UTF_8);
		} catch(Exception e) {
		}
		if(rep.isEmpty()) {
		    sb.append("No game check yet: run the Game check bot (`gamecheck`) in the game.\n");
		} else {
		    sb.append("**").append(rep.get(0)).append("**\n");
		    int n = 0;
		    for(String ln : rep) {
			if(ln.startsWith("CHANGED") || ln.startsWith("FIXED"))
			    n++;
		    }
		    sb.append((n == 0) ? "Nothing changed.\n" : (n + " changed:\n```\n"));
		    for(String ln : rep) {
			if(ln.startsWith("CHANGED") || ln.startsWith("FIXED"))
			    sb.append(ln.replace("```", "'''")).append('\n');
		    }
		    if(n > 0)
			sb.append("```\n");
		}
		Map<String, String> ov = GameFacts.overrides();
		sb.append(ov.isEmpty() ? "No fact changed from its default." : "**Changed from the defaults:**\n");
		for(Map.Entry<String, String> e : ov.entrySet())
		    sb.append('`').append(e.getKey()).append("` = ").append(e.getValue()).append('\n');
		sb.append("\n`!facts all` or `!facts WORD` lists the facts.");
		return(sb.toString());
	    }
	    for(GameFacts.Fact f : GameFacts.all()) {
		if(!s.equals("all") && !(f.key.toLowerCase().contains(s) || f.note.toLowerCase().contains(s) || f.value().toLowerCase().contains(s)))
		    continue;
		sb.append('`').append(f.key).append("` ").append(f.value());
		if(f.changed())
		    sb.append(" (default ").append(f.def).append(')');
		sb.append(" — ").append(f.note).append('\n');
	    }
	    return(sb.length() == 0 ? ("No fact matches " + rest + ". `!facts all` lists them.") : sb.toString());
	}
	case "fact": {
	    String[] p = rest.trim().split("\\s+", 2);
	    if(p[0].isEmpty() || (p.length < 2))
		return("`!fact KEY VALUE` changes a game fact (`!fact KEY default` puts it back). `!facts all` lists them.");
	    String key = p[0], v = p[1].trim();
	    if(v.length() > 1 && v.startsWith("\"") && v.endsWith("\""))
		v = v.substring(1, v.length() - 1);
	    boolean def = v.equalsIgnoreCase("default");
	    GameFacts.set(key, def ? null : v);
	    return("✅ `" + key + "` is now " + GameFacts.s(key, def ? "its default" : v)
		   + ". Running games use it from their next start; scheduled runs start fresh, so they use it at once.");
	}
	case "shot": {
	    /* !shot N for one run; plain !shot for the only run or a hand-started client. */
	    List<SchedData.Schedule> rs = app.runs();
	    String id = "";
	    if(!rest.trim().isEmpty())
		id = Integer.toString(byid(rest).id);
	    else if(rs.size() == 1)
		id = Integer.toString(rs.get(0).id);
	    else if(rs.size() > 1)
		return("Several runs are going on: " + ids(rs) + ". Say which, e.g. `!shot " + rs.get(0).id + "`.");
	    Path png = shot(id);
	    if(png == null)
		return("No picture came back: is " + (id.isEmpty() ? "a client" : ("#" + id)) + " running?");
	    postfile("commands", id.isEmpty() ? "The game now:" : ("#" + id + " now:"), png);
	    return(null);
	}
	case "log": {
	    int n = rest.isEmpty() ? 30 : Math.min(200, Integer.parseInt(rest.trim()));
	    List<String> l = tail(Store.dir().resolve("botlog.txt"), n);
	    return(l.isEmpty() ? "The bot log is empty." : ("```\n" + String.join("\n", l).replace("```", "'''") + "\n```"));
	}
	default:
	    return("Unknown command !" + cmd + ". `!help` lists them.");
	}
    }

    /* Asks run id's game ("": one started by hand) to stop its bot. */
    static void askstop(String id) throws java.io.IOException {
	Files.write(Store.dir().resolve(Notify.forrun(Notify.STOPREQ, id)), new byte[0]);
    }

    /* A picture of run id's game as it is now ("": a game started by hand); null if none comes within 20 s. */
    static Path shot(String id) {
	Path png = Store.dir().resolve(Notify.forrun(Notify.SHOT, id)), req = Store.dir().resolve(Notify.forrun(Notify.SHOTREQ, id));
	long before = png.toFile().lastModified();
	try {
	    Files.write(req, new byte[0]);
	    long end = System.currentTimeMillis() + 20000;
	    while((png.toFile().lastModified() == before) && (System.currentTimeMillis() < end))
		Thread.sleep(500);
	    Files.deleteIfExists(req);
	} catch(Exception e) {
	}
	return((png.toFile().lastModified() == before) ? null : png);
    }

    private static String meterline(Map<String, Object> c) {
	List<String> l = new ArrayList<>();
	for(Map.Entry<String, Object> e : Json.obj(c.get("meters")).entrySet()) {
	    String k = e.getKey();
	    String nm = k.contains("hp") ? "health" : k.contains("stam") ? "stamina" : k.contains("nrj") ? "energy" : k;
	    if(e.getValue() instanceof Double)
		l.add(String.format("%s %.0f%%", nm, (Double)e.getValue()));
	}
	return(l.isEmpty() ? "no meters recorded" : String.join(", ", l));
    }

    /*
     * !area: list the areas; show one; or change it (settings and
     * Put/Take items; not adding, deleting or redrawing). Changes are
     * written to the areas file, which a running game reads within seconds.
     *   !area NAME
     *   !area NAME | put add ITEM [pile] [keep 500] | take remove ITEM | role add crop:Flax | rename NEW | folder NEW
     */
    private String area(String rest) {
	Areas ar = new Areas("");
	if(rest.trim().isEmpty()) {
	    StringBuilder b = new StringBuilder("**Areas** (`!area NAME` for one, `!help area` to change one)\n");
	    Map<String, List<String>> byf = new TreeMap<>();
	    for(Areas.Area a : ar.all())
		byf.computeIfAbsent(a.folder.isEmpty() ? "(no folder)" : a.folder, k -> new ArrayList<>()).add(a.name);
	    for(Map.Entry<String, List<String>> e : byf.entrySet())
		b.append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append('\n');
	    return(b.toString());
	}
	String[] parts = rest.split("\\|");
	String an = parts[0].trim();
	Areas.Area a = null;
	List<Areas.Area> near = new ArrayList<>();
	for(Areas.Area x : ar.all()) {
	    if(x.name.equalsIgnoreCase(an))
		a = x;
	    else if(x.name.toLowerCase().contains(an.toLowerCase()))
		near.add(x);
	}
	if((a == null) && (near.size() == 1))
	    a = near.get(0);
	if(a == null) {
	    if(near.isEmpty())
		return("No area called \"" + an + "\". `!area` lists them.");
	    List<String> ns = new ArrayList<>();
	    for(Areas.Area x : near) ns.add(x.name);
	    return("Several areas match \"" + an + "\": " + String.join(", ", ns) + ". Write the full name.");
	}
	List<String> done = new ArrayList<>();
	for(int i = 1; i < parts.length; i++) {
	    String act = parts[i].trim();
	    if(act.isEmpty())
		continue;
	    String[] w = act.split("\\s+", 3);
	    String verb = w[0].toLowerCase();
	    if(verb.equals("rename") && (w.length > 1)) {
		ar.edit(a, act.substring(6).trim(), a.specs, a.put, a.take);
		done.add("renamed to " + a.name);
	    } else if(verb.equals("folder")) {
		ar.setfolder(a, act.substring(6).trim());
		done.add("moved to folder \"" + a.folder + "\"");
	    } else if(verb.equals("role") && (w.length > 2)) {
		List<String> specs = new ArrayList<>(a.specs);
		String role = w[2].trim();
		if(w[1].equalsIgnoreCase("add")) {
		    if(!Areas.KNOWNSPECS.contains(role.contains(":") ? role.substring(0, role.indexOf(':')) : role))
			return("Unknown role \"" + role + "\". Roles: " + String.join(", ", Areas.KNOWNSPECS) + " (crop and seed take :CROP, e.g. crop:Flax).");
		    if(!specs.contains(role)) specs.add(role);
		    done.add("role " + role + " added");
		} else {
		    specs.removeIf(s -> s.equalsIgnoreCase(role) || s.toLowerCase().startsWith(role.toLowerCase() + ":"));
		    done.add("role " + role + " removed");
		}
		ar.edit(a, a.name, specs, a.put, a.take);
	    } else if(verb.equals("storage") && (w.length > 1)) {
		String k = w[1].toLowerCase();
		if(k.equals("pile") || k.equals("stockpiles")) k = Areas.KPILES;
		if(k.equals("container") || k.equals("chests")) k = Areas.KCONTAINERS;
		if(k.equals("barrel")) k = Areas.KBARRELS;
		if(k.equals("liftable") || k.equals("objects")) k = Areas.KLIFT;
		if(k.equals("liquid") || k.equals("flour")) k = Areas.KLIQ;
		if(!Areas.KINDS.contains(k))
		    return("Storage kinds: containers, barrels, piles, liftables, liquids.");
		String prob = Areas.kindproblem(k, a.put, a.take);
		if(prob != null)
		    return("Not changed: " + prob + ".");
		ar.edit(a, a.name, Areas.withkind(a.specs, k), a.put, a.take);
		done.add("Storage area of " + k);
	    } else if((verb.equals("put") || verb.equals("take")) && (w.length > 2)) {
		List<String> list = new ArrayList<>(verb.equals("put") ? a.put : a.take);
		String spec = w[2].trim();
		boolean pile = false;
		int keep = 0, pri = 0, lim = 0, mpl = 0;
		double qlo = Double.NaN, qhi = Double.NaN;
		/* Options after the item, in any order: pile, keep N, min Q, max Q, priority N. */
		java.util.regex.Pattern op = java.util.regex.Pattern.compile("(?i)\\s+(keep|min|max|pri|priority|limit|piles)\\s*([0-9]+(?:\\.[0-9]+)?)\\s*$");
		while(true) {
		    java.util.regex.Matcher km = op.matcher(spec);
		    if(km.find()) {
			String k = km.group(1).toLowerCase();
			double v = Double.parseDouble(km.group(2));
			if(k.equals("keep")) keep = (int)v;
			else if(k.equals("min")) qlo = v;
			else if(k.equals("max")) qhi = v;
			else if(k.equals("limit")) lim = (int)v;
			else if(k.equals("piles")) mpl = (int)v;
			else pri = (int)v;
			spec = spec.substring(0, km.start()).trim();
		    } else if(spec.toLowerCase().endsWith(" pile")) {
			pile = true;
			spec = spec.substring(0, spec.length() - 5).trim();
		    } else {
			break;
		    }
		}
		if(!Double.isNaN(qlo) && !Double.isNaN(qhi) && (qlo > qhi))
		    return("min " + qlo + " is above max " + qhi + ".");
		String res = finditem(spec);
		if(res == null)
		    return("Several items match \"" + spec + "\": be more precise (`!item " + spec + "` lists them).");
		if(w[1].equalsIgnoreCase("add")) {
		    list.removeIf(e -> Areas.itempat(e).equalsIgnoreCase(res));
		    String e = Areas.withmode(res, pile ? Areas.STOCKPILE : Areas.CONTAINER);
		    if(verb.equals("put") && (keep > 0))
			e = Areas.withkeep(e, keep);
		    if(verb.equals("put"))
			e = Areas.withpri(Areas.withrange(e, qlo, qhi), pri);
		    if(verb.equals("put"))
			e = Areas.withmaxpiles(Areas.withlimit(e, lim), mpl);
		    list.add(e);
		    done.add(verb + " " + LedgerTabs.entrytext(e) + " added");
		} else if(w[1].equalsIgnoreCase("remove")) {
		    if(!list.removeIf(e -> Areas.itempat(e).equalsIgnoreCase(res)))
			return(LedgerTabs.itemname(res) + " isn't in " + a.name + "'s " + verb + " list.");
		    done.add(verb + " " + LedgerTabs.itemname(res) + " removed");
		} else {
		    return("Use `" + verb + " add ITEM` or `" + verb + " remove ITEM`.");
		}
		List<String> np = verb.equals("put") ? list : new ArrayList<>(a.put), nt = verb.equals("take") ? list : new ArrayList<>(a.take);
		String kind = Areas.storagekind(a);
		if((kind != null) && verb.equals("put") && w[1].equalsIgnoreCase("add") && (Areas.KBARRELS.equals(kind) || Areas.KPILES.equals(kind))) {
		    /* One item, the same in Put and Take: Put sets Take. */
		    nt = new ArrayList<>(Collections.singletonList(res));
		}
		String prob = (kind == null) ? null : Areas.kindproblem(kind, np, nt);
		if(prob != null)
		    return("Not changed: " + prob + ".");
		ar.edit(a, a.name, a.specs, np, nt);
	    } else {
		return("Don't understand \"" + act + "\". `!help area` shows the changes.");
	    }
	}
	StringBuilder b = new StringBuilder();
	if(!done.isEmpty())
	    b.append("✅ ").append(String.join("; ", done)).append(". A running game picks it up within seconds.\n");
	b.append("**").append(a.name).append("**").append(a.folder.isEmpty() ? "" : (" (folder " + a.folder + ")")).append('\n');
	b.append("Roles: ").append(a.specs.isEmpty() ? "none" : String.join(", ", a.specs)).append('\n');
	b.append("Put: ");
	List<String> pl = new ArrayList<>();
	for(String e : a.put) pl.add(LedgerTabs.entrytext(e));
	b.append(pl.isEmpty() ? "nothing" : String.join("; ", pl)).append('\n');
	b.append("Take: ");
	List<String> tl = new ArrayList<>();
	for(String e : a.take) tl.add(LedgerTabs.entrytext(e));
	b.append(tl.isEmpty() ? "nothing" : String.join("; ", tl)).append('\n');
	return(b.toString());
    }

    /* Catalog item for the typed text; null if ambiguous. */
    private static String finditem(String spec) {
	String s = spec.trim().toLowerCase();
	/* "any board": the item group of that name (see Areas.groupof). */
	if(s.startsWith("any ") && (s.length() > 4)) {
	    String kind = s.substring(4).trim();
	    for(String g : Areas.wordgroups()) {
		if(Areas.grouplabel(g).equalsIgnoreCase("any " + kind))
		    return(g);
	    }
	    /* A group learned from craft windows ("any string"). */
	    String rg = haven.bot.RecipeGroups.bylabel("any " + kind);
	    if(rg != null)
		return(rg);
	    for(String k : Ledger.items().keySet()) {
		String g = Areas.groupof(k);
		if((g != null) && Areas.grouplabel(g).equalsIgnoreCase("any " + kind))
		    return(g);
	    }
	    /* Not seen yet: a pile group if the facts name one (any stone), else a name group. */
	    if(!haven.bot.GameFacts.list("pilegroup.stockpile-" + kind).isEmpty())
		return(Areas.PILEGROUP + "stockpile-" + kind);
	    return("/" + kind + "-");
	}
	List<String> hits = new ArrayList<>();
	for(Map.Entry<String, Map<String, Object>> e : Ledger.items().entrySet()) {
	    String nm = (e.getValue().get("name") != null) ? Json.str(e.getValue().get("name")).toLowerCase() : "";
	    if(nm.equals(s) || e.getKey().equalsIgnoreCase(s))
		return(e.getKey());
	    if(nm.contains(s))
		hits.add(e.getKey());
	}
	if(hits.size() == 1)
	    return(hits.get(0));
	if(hits.isEmpty())
	    return(spec.trim());
	return(null);
    }

    /* The Scheduler's own build, as it started (!status shows the version actually running). */
    final String startbuild;

    /* !status card: build, runs, open games, storage, next 5 schedules. */
    private String status() {
	StringBuilder b = new StringBuilder("📊 **MarioClient status**\n");
	/* Version. */
	String now = Updater.version(data);
	/* Compared by the commit only: the text ends in a relative time ("5 minutes ago"). */
	String h0 = startbuild.split(" ", 2)[0], h1 = now.split(" ", 2)[0];
	String shown = h0.equals(h1) ? now : startbuild.replaceFirst(" \\([^()]*ago\\)$", "");
	b.append("🔧 Scheduler build: `").append(shown.replace("`", "'")).append('`');
	if(!h0.equals(h1) && !now.equals("?"))
	    b.append("\n    newer build pulled: `").append(now.replace("`", "'")).append("` (`!update` restarts on it)");
	b.append('\n');
	/* Runs and games. */
	List<SchedData.Schedule> rs = app.runs();
	if(rs.isEmpty()) {
	    b.append("⏸ No scheduled run going on\n");
	} else {
	    for(SchedData.Schedule r : rs)
		b.append(String.format("▶ Running #%d: `%s` (%s / %s)\n", r.id, shortjob(r.job, 60), r.account, r.chr));
	    List<String> log = tail(Store.dir().resolve("botlog.txt"), 1);
	    if((rs.size() == 1) && !log.isEmpty())
		b.append("    Now: ").append(log.get(0)).append('\n');
	}
	List<String> games = games();
	b.append("🖥 Games open: ").append(games.isEmpty() ? "none" : String.join(", ", games)).append('\n');
	/* Storage. */
	b.append("💾 ").append(storage()).append('\n');
	/* Next 5, as a table. */
	List<long[]> due = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Schedule s : data.schedules) {
		if(!s.on)
		    continue;
		try {
		    long t = SchedData.next(s.when, s.last, System.currentTimeMillis());
		    if(t != Long.MAX_VALUE)
			due.add(new long[] {t, s.id});
		} catch(RuntimeException e) {
		}
	    }
	}
	due.sort(Comparator.comparingLong(x -> x[0]));
	b.append("\n🗓 **Next scheduled**\n");
	if(due.isEmpty()) {
	    b.append("Nothing scheduled.");
	} else {
	    /* Narrow enough for a phone (about 40 characters): "Sat 05:10" within the week. */
	    java.text.SimpleDateFormat dw = new java.text.SimpleDateFormat("EEE HH:mm"), dl = new java.text.SimpleDateFormat("d MMM HH:mm");
	    StringBuilder t = new StringBuilder();
	    t.append(String.format("%-4s %-20s %s\n", "ID", "Event", "Starts"));
	    t.append(String.format("%-4s %-20s %s\n", "----", "--------------------", "---------"));
	    for(int i = 0; (i < 5) && (i < due.size()); i++) {
		SchedData.Schedule s = byid(Long.toString(due.get(i)[1]));
		String name = shortjob(s.job, 20);
		long at = Math.max(due.get(i)[0], System.currentTimeMillis());
		String when = ((at - System.currentTimeMillis()) < 6L * 24 * 3600 * 1000) ? dw.format(new Date(at)) : dl.format(new Date(at));
		t.append(String.format("%-4s %-20s %s\n", "#" + s.id, name, when));
	    }
	    b.append("```\n").append(t.toString().replace("`", "'")).append("```");
	}
	return(b.toString());
    }

    /* What the status card shows (StatusCard). */
    private StatusCard.Data statusdata() {
	StatusCard.Data d = new StatusCard.Data();
	String now = Updater.version(data);
	String h0 = startbuild.split(" ", 2)[0], h1 = now.split(" ", 2)[0];
	d.build = h0.equals(h1) ? now : startbuild.replaceFirst(" \\([^()]*ago\\)$", "");
	if(!h0.equals(h1) && !now.equals("?"))
	    d.newer = now;
	List<SchedData.Schedule> rs = app.runs();
	List<String> log = tail(Store.dir().resolve("botlog.txt"), 1);
	for(SchedData.Schedule r : rs) {
	    String nl = ((rs.size() == 1) && !log.isEmpty()) ? log.get(0) : "";
	    d.runs.add(new String[] {"#" + r.id, shortjob(r.job, 60), r.account + " / " + r.chr, nl});
	}
	d.games.addAll(games());
	Path bot = Store.dir(), sched = SchedData.dir(), runs = sched.resolve("runs");
	long runsz = dirsize(runs), schedsz = dirsize(sched), botsz = dirsize(bot);
	String appdata = System.getenv("APPDATA");
	d.parts.add(new Object[] {"Recordings & screenshots", runsz});
	d.parts.add(new Object[] {"Bot data", Math.max(0, botsz - schedsz)});
	d.parts.add(new Object[] {"Scheduler", Math.max(0, schedsz - runsz)});
	d.parts.add(new Object[] {"Client program", dirsize(Launcher.clientdir(data))});
	d.parts.add(new Object[] {"Game cache", (appdata == null) ? 0L : dirsize(Paths.get(appdata, "Haven and Hearth"))});
	try {
	    d.free = Files.getFileStore(bot).getUsableSpace();
	} catch(Exception e) {
	}
	List<long[]> due = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Schedule s : data.schedules) {
		if(!s.on)
		    continue;
		try {
		    long t = SchedData.next(s.when, s.last, System.currentTimeMillis());
		    if(t != Long.MAX_VALUE)
			due.add(new long[] {t, s.id});
		} catch(RuntimeException e) {
		}
	    }
	}
	due.sort(Comparator.comparingLong(x -> x[0]));
	java.text.SimpleDateFormat dw = new java.text.SimpleDateFormat("EEE HH:mm"), dl = new java.text.SimpleDateFormat("EEE d MMM HH:mm");
	for(int i = 0; (i < 5) && (i < due.size()); i++) {
	    SchedData.Schedule s = byid(Long.toString(due.get(i)[1]));
	    long at = Math.max(due.get(i)[0], System.currentTimeMillis());
	    String when = ((at - System.currentTimeMillis()) < 6L * 24 * 3600 * 1000) ? dw.format(new Date(at)) : dl.format(new Date(at));
	    d.next.add(new String[] {"#" + s.id, shortjob(s.job, 60), when});
	}
	return(d);
    }

    /* Short name of a job, at most n characters. */
    static String shortjob(String job, int n) {
	List<String> w = BotManager.words(job);
	Map<String, String> v = BotParams.values(job);
	String s = job;
	if(!w.isEmpty() && (v != null)) {
	    String bot = w.get(0);
	    if(bot.equals("scenario") && v.containsKey("name"))
		s = "scenario " + v.get("name");
	    else if((bot.equals("farm") || bot.equals("farmq") || bot.equals("trellisq")) && (v.containsKey("area") || v.containsKey("field")))
		s = (v.containsKey("since") ? "re-check " : (bot + " ")) + (v.containsKey("area") ? v.get("area") : v.get("field"));
	    else if(bot.equals("farmall") && v.containsKey("seeds"))
		s = (v.containsKey("since") ? "re-check " : "farmall ") + v.get("seeds");
	}
	return((s.length() > n) ? (s.substring(0, n - 1) + "…") : s);
    }

    /* A game open on this PC: its process, character ("" at the login screen), run number ("" by hand), last heartbeat. */
    static class Game {
	long pid, seen;
	String chr, run;
	Path file;
	String desc() {
	    return((chr.isEmpty() ? "at the login screen" : chr) + (run.isEmpty() ? " (played by hand)" : (" (run #" + run + ")")));
	}
    }

    static List<Game> gamelist() {
	List<Game> ret = new ArrayList<>();
	Path d = Store.dir().resolve(Notify.CLIENTS);
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(d, "alive-*.txt")) {
	    for(Path f : ds) {
		try {
		    String nm = f.getFileName().toString();
		    Game g = new Game();
		    g.pid = Long.parseLong(nm.substring(6, nm.length() - 4));
		    g.file = f;
		    g.seen = Files.getLastModifiedTime(f).toMillis();
		    String[] p = new String(Files.readAllBytes(f), StandardCharsets.UTF_8).split("\t", -1);
		    g.chr = p[0];
		    g.run = (p.length > 1) ? p[1] : "";
		    ret.add(g);
		} catch(Exception e) {
		}
	    }
	} catch(Exception e) {
	}
	ret.sort(Comparator.comparingLong(g -> g.pid));
	return(ret);
    }

    /*
     * !close: lists the open games; with a number or character name, ends that game's process at once
     * (no log out), by force after 10 s. A Scheduler run closed so is logged as closed from Discord.
     */
    private String close(String which) {
	List<Game> gs = new ArrayList<>();
	for(Game g : gamelist()) {
	    if(ProcessHandle.of(g.pid).map(ProcessHandle::isAlive).orElse(false))
		gs.add(g);
	    else
		try {Files.deleteIfExists(g.file);} catch(Exception e) {}
	}
	if(gs.isEmpty())
	    return("No game is open on this PC.");
	if(which.isEmpty()) {
	    StringBuilder sb = new StringBuilder("**Games open** (`!close N` closes one)\n");
	    for(int i = 0; i < gs.size(); i++)
		sb.append(i + 1).append(". ").append(gs.get(i).desc())
		    .append(String.format(", seen %d s ago", (System.currentTimeMillis() - gs.get(i).seen) / 1000)).append('\n');
	    return(sb.toString());
	}
	Game g = null;
	if(which.matches("\\d+")) {
	    int n = Integer.parseInt(which);
	    if((n < 1) || (n > gs.size()))
		return("There are " + gs.size() + " games open. `!close` lists them.");
	    g = gs.get(n - 1);
	} else {
	    for(Game c : gs) {
		if(c.chr.equalsIgnoreCase(which))
		    g = c;
	    }
	    if(g == null)
		return("No open game plays " + which + ". `!close` lists them.");
	}
	return(close(g));
    }

    static String close(Game t) {
	if(!t.run.isEmpty()) {
	    try {
		Path runs = SchedData.dir().resolve("runs");
		Files.createDirectories(runs);
		Files.write(runs.resolve("closed-" + t.run + ".txt"), new byte[0]);
	    } catch(Exception e) {
	    }
	}
	ProcessHandle ph = ProcessHandle.of(t.pid).orElse(null);
	if(ph == null)
	    return(t.desc() + " is already closed.");
	ph.destroy();
	boolean forced = false;
	try {
	    ph.onExit().get(10, java.util.concurrent.TimeUnit.SECONDS);
	} catch(Exception e) {
	    ph.destroyForcibly();
	    forced = true;
	    try {ph.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);} catch(Exception e2) {}
	}
	try {Files.deleteIfExists(t.file);} catch(Exception e) {}
	if(ph.isAlive())
	    return("Couldn't close " + t.desc() + ": it is still running.");
	return("Closed " + t.desc() + (forced ? " (it didn't close by itself, so it was ended by force)." : "."));
    }

    /* Games open on this PC, from their heartbeat files (Notify.heartbeat). */
    private static List<String> games() {
	List<String> ret = new ArrayList<>();
	Path d = Store.dir().resolve(Notify.CLIENTS);
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(d, "alive-*.txt")) {
	    for(Path f : ds) {
		if(System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() > 90000) {
		    Files.deleteIfExists(f);	/* A game that ended without cleaning up. */
		    continue;
		}
		String[] p = new String(Files.readAllBytes(f), StandardCharsets.UTF_8).split("\t", -1);
		String chr = p[0].isEmpty() ? "at the login screen" : p[0];
		ret.add(chr + (((p.length > 1) && !p[1].isEmpty()) ? (" (run #" + p[1] + ")") : " (played by hand)"));
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    /* Storage the client and Scheduler use on this PC. */
    private String storage() {
	Path bot = Store.dir(), sched = SchedData.dir(), runs = sched.resolve("runs");
	long runsz = dirsize(runs), schedsz = dirsize(sched), botsz = dirsize(bot);
	long client = dirsize(Launcher.clientdir(data));
	String appdata = System.getenv("APPDATA");
	long cache = (appdata == null) ? 0 : dirsize(Paths.get(appdata, "Haven and Hearth"));
	long total = botsz + client + cache;
	String free = "";
	try {
	    free = String.format(" · %s free on the drive", size(Files.getFileStore(bot).getUsableSpace()));
	} catch(Exception e) {
	}
	return(String.format("Storage used: **%s** — recordings, screenshots & run logs %s · bot data %s · Scheduler %s · client program %s · game cache %s%s",
			     size(total), size(runsz), size(botsz - schedsz), size(schedsz - runsz), size(client), size(cache), free));
    }

    private static long dirsize(Path d) {
	if(!Files.isDirectory(d))
	    return(0);
	long[] n = {0};
	try {
	    Files.walkFileTree(d, new SimpleFileVisitor<Path>() {
		    public FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes a) {
			n[0] += a.size();
			return(FileVisitResult.CONTINUE);
		    }
		    public FileVisitResult visitFileFailed(Path f, java.io.IOException e) {
			return(FileVisitResult.CONTINUE);
		    }
		});
	} catch(java.io.IOException e) {
	}
	return(n[0]);
    }

    private static String size(long b) {
	if(b >= (1L << 30))
	    return(String.format("%.1f GB", b / (double)(1L << 30)));
	if(b >= (1L << 20))
	    return(String.format("%.0f MB", b / (double)(1L << 20)));
	return(String.format("%.0f KB", b / 1024.0));
    }

    private String next(int n) {
	List<long[]> due = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Schedule s : data.schedules) {
		if(!s.on)
		    continue;
		try {
		    long t = SchedData.next(s.when, s.last, System.currentTimeMillis());
		    if(t != Long.MAX_VALUE)
			due.add(new long[] {t, s.id});
		} catch(RuntimeException e) {
		}
	    }
	}
	due.sort(Comparator.comparingLong(a -> a[0]));
	StringBuilder b = new StringBuilder("Next:");
	if(due.isEmpty())
	    b.append(" nothing scheduled");
	for(int i = 0; (i < n) && (i < due.size()); i++) {
	    SchedData.Schedule s = byid(Long.toString(due.get(i)[1]));
	    b.append(String.format("\n  %s #%d %s (%s)", DF.format(new Date(Math.max(due.get(i)[0], System.currentTimeMillis()))), s.id, s.job, s.chr));
	}
	return(b.toString());
    }

    private String describe(SchedData.Schedule s) {
	String nx;
	try {
	    long t = SchedData.next(s.when, s.last, System.currentTimeMillis());
	    nx = (t == Long.MAX_VALUE) ? "never again" : DF.format(new Date(Math.max(t, System.currentTimeMillis())));
	} catch(RuntimeException e) {
	    nx = "?";
	}
	return(String.format("**#%d** %s · %s / %s · %s · `%s` · limit %d min · record %s · if its account is busy: %s · next %s", s.id, s.on ? "on" : "paused",
			     s.account, s.chr, s.when, s.job, s.limit,s.record ? "on" : "off", s.waitbusy ? "wait" : "skip", nx) +(s.longjob ? " · default job: runs whenever the character is free" : "") + (s.temp ? " · re-check, deletes itself after running" : ""));
    }

    SchedData.Schedule byid(String n) {
	int id;
	try {
	    id = Integer.parseInt(n.trim().replaceFirst("^#", ""));
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("\"" + n.trim() + "\" isn't a schedule number (`!schedules` lists them)"));
	}
	synchronized(data) {
	    for(SchedData.Schedule s : data.schedules) {
		if(s.id == id)
		    return(s);
	    }
	}
	throw(new IllegalArgumentException("No schedule #" + id + " (`!schedules` lists them)"));
    }

    static SchedData.Schedule copy(SchedData.Schedule s) {
	SchedData.Schedule c = new SchedData.Schedule();
	c.id = s.id; c.on = s.on; c.account = s.account; c.chr = s.chr; c.when = s.when; c.job = s.job; c.last = s.last; c.limit = s.limit; c.record = s.record;
	c.waitbusy = s.waitbusy;
	c.temp = s.temp;
	c.tag = s.tag;
	c.until = s.until;
	c.helpers = s.helpers;
	c.longjob = s.longjob;
	c.resume = s.resume;
	return(c);
    }

    /* Changes to the schedules, saved and shown in the window (Discord and the phone). */

    void add(SchedData.Schedule s) {
	synchronized(data) {
	    s.id = data.newid();
	    s.last = System.currentTimeMillis();	/* due at the next time, not at once */
	    data.schedules.add(s);
	    data.save();
	}
	app.changed();
    }

    /* Gives s what was changed on its copy c. */
    void change(SchedData.Schedule s, SchedData.Schedule c) {
	synchronized(data) {
	    s.when = c.when; s.job = c.job; s.account = c.account; s.chr = c.chr; s.limit = c.limit; s.record = c.record; s.waitbusy = c.waitbusy;
	    s.helpers = c.helpers;
	    s.longjob = c.longjob;
	    data.save();
	}
	app.changed();
    }

    void delete(SchedData.Schedule s) {
	synchronized(data) {
	    data.schedules.remove(s);
	    data.save();
	}
	app.changed();
    }

    void turn(SchedData.Schedule s, boolean on) {
	synchronized(data) {
	    s.on = on;
	    data.save();
	}
	app.changed();
    }

    /* busy=wait or busy=skip (for a schedule whose account is already running something). */
    private static boolean busy(String v) {
	v = v.trim().toLowerCase();
	if(v.startsWith("wait"))
	    return(true);
	if(v.startsWith("skip"))
	    return(false);
	throw(new IllegalArgumentException("busy is wait (until the account's run ends) or skip (until the next scheduled time)"));
    }

    /* The same checks as the Scheduler's window. */

    void setwhen(SchedData.Schedule s, String when) {
	String bad = SchedData.checkwhen(when);
	if(bad != null)
	    throw(new IllegalArgumentException("When \"" + when + "\": " + bad));
	s.when = when;
    }

    void setjob(SchedData.Schedule s, String job) {
	List<String> w = BotManager.words(job);
	if(w.isEmpty())
	    throw(new IllegalArgumentException("The job is empty"));
	String id = w.get(0);
	if(!BotManager.registry.containsKey(id))
	    throw(new IllegalArgumentException("No bot called \"" + id + "\" (`!bots` lists them)"));
	Map<String, String> vals = BotParams.values(job);
	if(Unfinished.hidden(id, vals))
	    throw(new IllegalArgumentException("No bot called \"" + id + "\" (`!bots` lists them)"));
	List<String> miss = BotParams.missing(id, (vals == null) ? new HashMap<>() : vals);
	if(!miss.isEmpty())
	    throw(new IllegalArgumentException(id + " needs: " + String.join(", ", miss) + " (`!bots " + id + "`)"));
	s.job = job;
    }

    void setchar(SchedData.Schedule s, String spec) {
	String acct = null, chr = spec;
	int sl = spec.indexOf('/');
	if(sl >= 0) {
	    acct = spec.substring(0, sl).trim();
	    chr = spec.substring(sl + 1).trim();
	}
	List<SchedData.Account> hits = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Account a : data.accounts) {
		if((acct != null) && !a.name.equalsIgnoreCase(acct))
		    continue;
		for(String c : a.chars) {
		    if(c.equalsIgnoreCase(chr)) {
			hits.add(a);
			chr = c;
		    }
		}
	    }
	}
	if(hits.isEmpty())
	    throw(new IllegalArgumentException("No account has a character called \"" + chr + "\" (Scheduler > Accounts)"));
	if(hits.size() > 1)
	    throw(new IllegalArgumentException("Several accounts have \"" + chr + "\": write ACCOUNT/" + chr));
	s.account = hits.get(0).name;
	s.chr = chr;
    }

    static List<String> tail(Path p, int n) {
	try {
	    List<String> all = Files.readAllLines(p, StandardCharsets.UTF_8);
	    return(all.subList(Math.max(0, all.size() - n), all.size()));
	} catch(Exception e) {
	    return(new ArrayList<>());
	}
    }

    /* Posts a test line to each channel; returns what happened. */
    public String test() {
	Discord d = dc;
	if(d == null)
	    return("Discord is off: fill in the token, tick On and save.");
	StringBuilder b = new StringBuilder("Connection: " + d.state() + "\n");
	for(String[] c : new String[][] {{"notify", "Notifications"}, {"info", "Information"}, {"commands", "Commands"}}) {
	    String id = chan(c[0]);
	    b.append(c[1]).append(": ").append(id.isEmpty() ? "no channel set" : d.send(id, "MarioClient Scheduler: test message for the " + c[1] + " channel") ? "sent" : "failed (wrong id, or the bot can't post there)").append('\n');
	}
	return(b.toString());
    }
}
