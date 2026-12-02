package haven.bot;

import haven.*;
import java.util.*;

/**
 * The in-client bot menu. Opened with the "Bots" button under the
 * character portrait, Ctrl+Shift+B, or ":bot".
 *
 *  - Run: pick a bot to fill in its job line, edit, press Run.
 *  - Places & zones: type a name, then mark a zone on the map, save the
 *    current spot as a place, or go to a place/zone.
 *  - Routes: toggle the route recorder.
 *  - Schedule: add "every MIN job" or "daily HH:MM job" entries; toggle,
 *    run now, or delete them.
 */
public class BotWindow extends Window {
    /** Job templates the bot buttons fill in. */
    public static final Map<String, String> templates = new LinkedHashMap<>();
    static {
	templates.put("goto", "goto to=home");
	templates.put("harvest", "harvest field=field storage=storage");
	templates.put("store", "store storage=storage");
	templates.put("sortq", "sortq item=seed- keep=1 storage=storage");
    }

    private final BotManager mgr;
    private final Label status, zonelbl, placelbl, routelbl;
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
	y += UI.scale(26);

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

	add(new Label("Places & zones (name):"), 0, y);
	y += UI.scale(16);
	name = add(new TextEntry(W, ""), 0, y);
	y += UI.scale(22);
	add(new Button(bw, "Mark zone", () -> mgr.selectzone(name.text().trim())), 0, y);
	add(new Button(bw, "Save place", () -> mgr.saveplace(name.text().trim())), bw + pad, y);
	add(new Button(bw, "Go to", () -> mgr.startjob("goto to=" + name.text().trim())), 2 * (bw + pad), y);
	add(new Button(bw, "Del zone", () -> mgr.zones.remove(name.text().trim())), 3 * (bw + pad), y);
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

	add(new Label("Schedule (every MIN job | daily HH:MM job):"), 0, y);
	y += UI.scale(16);
	sched = add(new TextEntry(W - bw - pad, "every 60 harvest field=field storage=storage"), 0, y);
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
	StringBuilder zb = new StringBuilder();
	for(Zones.Zone z : mgr.zones.all())
	    zb.append((zb.length() > 0) ? ", " : "").append(String.format("%s %dx%d", z.name, z.sz.x, z.sz.y));
	zonelbl.settext(trunc("Zones: " + ((zb.length() == 0) ? "none" : zb), 55));
	List<String> pl = mgr.graph.names();
	placelbl.settext(trunc("Places: " + (pl.isEmpty() ? "none" : String.join(", ", pl)), 55));
	rec.change(mgr.recorder.running() ? "Record routes: ON" : "Record routes: off");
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
