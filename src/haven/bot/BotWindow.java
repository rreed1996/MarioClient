package haven.bot;

import haven.*;
import java.util.*;

/* Bot menu: run a job, areas, places, route recording, schedules. */
public class BotWindow extends Window {
    /* Job templates the bot buttons fill in. */
    public static final Map<String, String> templates = new LinkedHashMap<>();
    static {
	templates.put("goto", "goto to=home");
	templates.put("store", "store storage=storage");
	templates.put("sortq", "sortq item=seed- keep=1 storage=storage");
	templates.put("deposit", "deposit mode=bulk");
	templates.put("fetch", "fetch item=flax count=10");
	templates.put("calibrate", "calibrate reset=yes");
	templates.put("plow", "plow area=field times=0");
    }

    private final BotManager mgr;
    private final Label status, activity, zonelbl, placelbl, routelbl;
    private Button clearrt, showrt, apptest;
    private long clearask = 0;
    private final TextEntry job, name, sched;
    private final Button rec;
    private Widget schedrows;
    private final Coord schedc;
    private String schedsig = null;
    private final int W = UI.scale(330);

    public BotWindow(BotManager mgr) {
	super(Coord.z, "Bot Menu", true);
	this.mgr = mgr;
	int pad = UI.scale(4), bw = UI.scale(78);
	int y = 0;

	status = add(new Label("Idle"), 0, y);
	add(new Button(bw, "Stop", mgr::stop), W - bw, y);
	y += UI.scale(24);
	/* What the bot is doing right now, and the recent log to paste for troubleshooting. */
	activity = add(new Label(""), 0, y + UI.scale(3));
	activity.setcolor(Theme.TEXTDIM);
	add(new Button(bw, "Copy log", () -> {
		    try {
			java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
			    .setContents(new java.awt.datatransfer.StringSelection(mgr.recentlog()), null);
			mgr.gui.ui.msg("Bot log copied: paste it into a message (also in .haven-bot\\botlog.txt)");
		    } catch(Exception e) {
			mgr.gui.ui.msg("Could not copy the log; it is in .haven-bot\\botlog.txt");
		    }
		}), W - bw, y).settip("Copy the recent bot log (last 1000 lines) to the clipboard");
	y += UI.scale(28);

	add(new Label("Run a job:"), 0, y);
	y += UI.scale(16);
	int x = 0;
	for(String b : BotManager.registry.keySet()) {
	    String tmpl = templates.getOrDefault(b, b);
	    add(new Button(bw, b, () -> settemplate(tmpl)), x, y);
	    x += bw + pad;
	    if(x + bw > W) {x = 0; y += UI.scale(24);}
	}
	if(x > 0) y += UI.scale(24);
	job = add(new TextEntry(W - bw - pad, ""), 0, y);
	add(new Button(bw, "Run", () -> mgr.startjob(job.text())), W - bw, y - UI.scale(2));
	y += UI.scale(30);

	add(new Button(UI.scale(160), "Areas...", mgr::openareas), 0, y);
	add(new Button(UI.scale(160), "Edit HUD", () -> mgr.gui.mc.edithud(true)), UI.scale(170), y);
	y += UI.scale(28);
	add(new Button(UI.scale(160), "Empty inventory", () -> mgr.startjob("deposit mode=bulk")), 0, y)
	    .settip("Take every item to the area set up for it (Areas > Put), fast. Job: deposit mode=bulk");
	add(new Button(UI.scale(160), "Empty (by quality)", () -> mgr.startjob("deposit mode=quality")), UI.scale(170), y)
	    .settip("Same, but lowest quality first and exact counts, so the best are what's left over. Job: deposit mode=quality");
	y += UI.scale(28);
	add(new Button(UI.scale(160), "Display...", mgr.gui.mc::viewwindow), 0, y)
	    .settip("Options > Custom settings: night vision, object boxes, hiding houses and walls (also :view)");
	add(new Button(UI.scale(160), "Scenarios...", () -> ScenarioWindow.open(mgr)), UI.scale(170), y)
	    .settip("Create and run scenarios: lists of bot steps run in order");
	y += UI.scale(28);
	add(new Label("Places (name):"), 0, y);
	y += UI.scale(16);
	name = add(new TextEntry(W, ""), 0, y);
	y += UI.scale(22);
	add(new Button(bw, "Save place", () -> mgr.saveplace(name.text().trim())), 0, y);
	add(new Button(bw, "Go to", () -> mgr.startjob("goto to=" + name.text().trim())), bw + pad, y);
	y += UI.scale(26);
	zonelbl = add(new Label(""), 0, y);
	y += UI.scale(16);
	placelbl = add(new Label(""), 0, y);
	y += UI.scale(22);

	rec = add(new Button(UI.scale(160), "Record routes: off", () -> {
		    if(mgr.recorder.running()) mgr.recorder.stop(); else mgr.recorder.start();
	    }), 0, y);
	routelbl = add(new Label(""), UI.scale(170), y + UI.scale(4));
	y += UI.scale(30);
	/* Two clicks within a few seconds: every recorded route and place is gone for all characters. */
	clearrt = add(new Button(UI.scale(160), "Clear routes", () -> {
		    long now = System.currentTimeMillis();
		    if(now - clearask > 5000) {
			clearask = now;
			clearrt.change("Click again to clear");
			return;
		    }
		    clearask = 0;
		    if(mgr.recorder.running())
			mgr.recorder.stop();
		    int n = mgr.graph.nodes().size();
		    mgr.graph.clearall();
		    mgr.log(String.format("Routes cleared (%d waypoints and the saved places); record them again with Record routes", n));
		    clearrt.change("Clear routes");
	    }), 0, y);
	showrt = add(new Button(UI.scale(160), RouteView.on ? "Show routes: ON" : "Show routes: off", () -> {
		    RouteView.seton(!RouteView.on);
		    showrt.change(RouteView.on ? "Show routes: ON" : "Show routes: off");
	    }), UI.scale(170), y);
	y += UI.scale(30);
	apptest = add(new Button(UI.scale(160), ApproachTest.on ? "Approach test: ON" : "Approach test: off", () -> {
		    ApproachTest.seton(!ApproachTest.on);
		    apptest.change(ApproachTest.on ? "Approach test: ON" : "Approach test: off");
	    }), 0, y);
	apptest.settip("While on, Shift+right-click an animal: the character reaches it the way the herd bots do and Inspects it");
	y += UI.scale(30);

	add(new Label("Schedule (every MIN job | daily HH:MM job):"), 0, y);
	y += UI.scale(16);
	sched = add(new TextEntry(W - bw - pad, "every 60 farm area=field"), 0, y);
	add(new Button(bw, "Add", () -> {
		    try {
			mgr.scheduler.add(sched.text());
		    } catch(RuntimeException e) {
			mgr.log("Schedule: " + e.getMessage());
		    }
	    }), W - bw, y - UI.scale(2));
	y += UI.scale(28);
	schedc = Coord.of(0, y);
	rebuildsched();
    }

    private void settemplate(String t) {
	job.settext(t);
    }

    private void rebuildsched() {
	if(schedrows != null)
	    schedrows.destroy();
	schedrows = add(new Widget(Coord.of(W, 0)), schedc);
	int y = 0, bw = UI.scale(40);
	List<Scheduler.Entry> es = mgr.scheduler.entries();
	if(es.isEmpty()) {
	    schedrows.add(new Label("(nothing scheduled)"), 0, y);
	    y += UI.scale(16);
	}
	for(Scheduler.Entry e : es) {
	    int id = e.id;
	    String txt = e.describe();
	    if(txt.length() > 44)
		txt = txt.substring(0, 43) + "…";
	    schedrows.add(new Label(txt), 0, y + UI.scale(4));
	    schedrows.add(new Button(bw, e.enabled ? "Off" : "On", () -> mgr.scheduler.toggle(id)), W - 3 * (bw + 2), y);
	    schedrows.add(new Button(bw, "Run", () -> mgr.scheduler.runnow(id)), W - 2 * (bw + 2), y);
	    schedrows.add(new Button(bw, "Del", () -> mgr.scheduler.remove(id)), W - (bw + 2), y);
	    y += UI.scale(24);
	}
	schedrows.resize(Coord.of(W, y));
	pack();
    }

    private static String trunc(String s, int n) {
	return((s.length() > n) ? (s.substring(0, n - 1) + "…") : s);
    }

    private double lastupd = 0;
    public void tick(double dt) {
	super.tick(dt);
	if((lastupd += dt) < 0.5)
	    return;
	lastupd = 0;
	status.settext(trunc(mgr.status(), 40));
	String act = mgr.activity();
	activity.settext((act == null) ? "" : trunc("Now: " + act, 46));
	activity.settip((act == null) ? null : act);
	StringBuilder zb = new StringBuilder();
	for(Areas.Area a : mgr.areas.all())
	    zb.append((zb.length() > 0) ? ", " : "").append(a.name);
	zonelbl.settext(trunc("Areas: " + ((zb.length() == 0) ? "none" : zb), 55));
	List<String> pl = mgr.graph.names();
	placelbl.settext(trunc("Places: " + (pl.isEmpty() ? "none" : String.join(", ", pl)), 55));
	rec.change(mgr.recorder.running() ? "Record routes: ON" : "Record routes: off");
	if((clearask > 0) && (System.currentTimeMillis() - clearask > 5000)) {
	    clearask = 0;
	    clearrt.change("Clear routes");
	}
	routelbl.settext(String.format("%d waypoints, %d links", mgr.graph.nodes().size(), mgr.graph.edges().size()));
	StringBuilder sig = new StringBuilder();
	for(Scheduler.Entry e : mgr.scheduler.entries())
	    sig.append(e.describe()).append('\n');
	if(!sig.toString().equals(schedsig)) {
	    schedsig = sig.toString();
	    rebuildsched();
	}
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-bot", this.c);
	    reqdestroy();
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate")) {
	    if(sender == job)
		mgr.startjob(job.text());
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
