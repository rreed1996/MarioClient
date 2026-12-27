package haven.bot;

import haven.*;
import java.util.*;

/*
 * Waypoints window: the network chosen at the top (+ makes a new one), and for it recording, showing and
 * clearing routes, and waypoints placed and linked by hand.
 */
public class WaypointWindow extends Window {
    private static WaypointWindow open = null;
    private final BotManager mgr;
    private CheckBox rec, show, all;
    private Button clear, remove, del;
    private final Label count, msg;
    private long clearask = 0, removeask = 0, delask = 0;
    private final SDropBox<String, Widget> netbox;
    private TextEntry secret;
    private CheckBox danger;
    private String secretfor = null;
    private List<String> netlist;

    private WaypointWindow(BotManager mgr) {
	super(Coord.z, "Waypoints", true);
	this.mgr = mgr;
	int bw = UI.scale(160), x2 = bw + UI.scale(10), y = 0;
	netlist = new ArrayList<>(mgr.graph.networks());
	netbox = add(new SDropBox<String, Widget>(bw, UI.scale(160), UI.scale(20)) {
		{super.change(mgr.graph.cur);}
		protected List<String> items() {return(netlist);}
		protected Widget makeitem(String item, int idx, Coord sz) {return(SListWidget.TextItem.of(sz, Text.std, () -> item));}
		public void change(String item) {
		    super.change(item);
		    /* Recording goes on: what is recorded from here goes into the new network (the far side of a road). */
		    mgr.graph.setcur(item);
		    /* The blue waypoint stays picked: Link to here in another network joins the two (across a gate). */
		}
	    }, 0, y);
	netbox.settip("The network every button below works on");
	add(new Button(UI.scale(24), "+", () -> NewNet.open(this, mgr, null)), bw + UI.scale(4), y)
	    .settip("Make a new network");
	add(new Button(UI.scale(70), "Rename", () -> NewNet.open(this, mgr, mgr.graph.cur)), bw + UI.scale(32), y)
	    .settip("Rename this network");
	del = add(new Button(UI.scale(70), "Delete", () -> {
		    long now = System.currentTimeMillis();
		    if(now - delask > 5000) {
			delask = now;
			this.del.change("Sure?");
			return;
		    }
		    delask = 0;
		    this.del.change("Delete");
		    String nm = mgr.graph.cur;
		    int n = mgr.graph.nodes(nm).size();
		    String why = mgr.graph.deletenet(nm);
		    say((why != null) ? why : String.format("Network %s deleted, with its %d waypoints", nm, n));
		    refresh();
	    }), bw + UI.scale(106), y);
	del.settip("Two clicks: deletes this network and everything in it (waypoints, links, places)");
	y += UI.scale(30);
	add(new Label("Charter Secret:"), 0, y + UI.scale(4));
	secret = add(new TextEntry(UI.scale(170), "") {
		public void activate(String text) {savesecret(text);}
	    }, UI.scale(100), y);
	secret.settip("What a thingwall takes to reach this network (its village's Charter Secret). Empty: not reached by thingwall");
	add(new Button(UI.scale(50), "Set", () -> savesecret(secret.text())), UI.scale(276), y - UI.scale(1));
	y += UI.scale(30);
	danger = add(new CheckBox("Dangerous animals here") {
		public void set(boolean on) {
		    mgr.graph.setdangerous(mgr.graph.cur, on);
		    a = mgr.graph.dangerous(mgr.graph.cur);
		    say(a ? ("Jobs in " + mgr.graph.cur + " watch for dangerous animals and strangers") : ("Jobs in " + mgr.graph.cur + " don't watch for danger"));
		}
	    }, 0, y + UI.scale(4));
	danger.settip("Jobs in this network keep away from the animals on the Dangerous animals list, and run from strangers");
	add(new Button(UI.scale(160), "Dangerous animals...", () -> DangerWindow.open(mgr.gui)), x2, y);
	y += UI.scale(30);
	rec = add(new CheckBox("Record a route") {
		public void set(boolean on) {
		    if(on != mgr.recorder.running()) {
			if(on) mgr.recorder.start(); else mgr.recorder.stop();
		    }
		    a = mgr.recorder.running();
		}
	    }, 0, y + UI.scale(4));
	rec.settip("A new waypoint every 5 tiles as you walk, each linked to the one before, in the chosen network");
	show = add(new CheckBox("Show routes") {
		{a = RouteView.on;}
		public void set(boolean on) {
		    RouteView.seton(on);
		    a = RouteView.on;
		}
	    }, x2, y + UI.scale(4));
	all = add(new CheckBox("all") {
		{a = RouteView.all;}
		public void set(boolean on) {
		    RouteView.setall(on);
		    a = RouteView.all;
		}
	    }, x2 + UI.scale(110), y + UI.scale(4));
	all.settip("Also draw the other networks, dimmer");
	y += UI.scale(28);
	/* Two clicks within a few seconds: the chosen network's waypoints and places are gone for all characters. */
	clear = add(new Button(bw, "Clear routes", () -> {
		    long now = System.currentTimeMillis();
		    if(now - clearask > 5000) {
			clearask = now;
			this.clear.change("Click again to clear");
			return;
		    }
		    clearask = 0;
		    if(mgr.recorder.running())
			mgr.recorder.stop();
		    String nm = mgr.graph.cur;
		    int n = mgr.graph.clearnet(nm);
		    Waypoints.picked = -1;
		    say(String.format("Routes of %s cleared (%d waypoints and their places)", nm, n));
		    this.clear.change("Clear routes");
	    }), 0, y);
	count = add(new Label(""), x2, y + UI.scale(4));
	y += UI.scale(34);
	add(new Button(bw, "Add waypoint", () -> act(() -> Waypoints.add(mgr))), 0, y)
	    .settip("A new waypoint where you stand, with no links");
	remove = add(new Button(bw, "Remove closest", () -> {
		    long now = System.currentTimeMillis();
		    if(now - removeask > 5000) {
			removeask = now;
			this.remove.change("Click again to remove");
			return;
		    }
		    removeask = 0;
		    this.remove.change("Remove closest");
		    act(() -> Waypoints.remove(mgr));
	    }), x2, y);
	remove.settip("Removes the waypoint closest to you (within 5 tiles) and its links; one with a door, stairs, ladder or mine-hole link is kept until that is unlinked");
	y += UI.scale(28);
	add(new Button(bw, "Link from here", () -> act(() -> Waypoints.from(mgr, false))), 0, y)
	    .settip("Picks the waypoint closest to you (blue on the map)");
	add(new Button(bw, "Link to here", () -> act(() -> Waypoints.to(mgr))), x2, y)
	    .settip("Links the blue waypoint to the waypoint closest to you. If you right-clicked a door, stairs, ladder or mine hole and went through it since, the link goes through that, this way only");
	y += UI.scale(28);
	add(new Button(bw, "Unlink from here", () -> act(() -> Waypoints.from(mgr, true))), 0, y)
	    .settip("Picks the waypoint closest to you (blue on the map)");
	add(new Button(bw, "Unlink to here", () -> act(() -> Waypoints.to(mgr))), x2, y)
	    .settip("Takes away the link between the blue waypoint and the waypoint closest to you, also one through a door, stairs, ladder or mine hole");
	y += UI.scale(28);
	add(new Button(bw, "Cancel", () -> {Waypoints.picked = -1; say("");}), 0, y)
	    .settip("Forgets the blue waypoint");
	add(new Button(bw, "Check connections", () -> {
		    NavCheck.Result r = NavCheck.run(mgr.graph, mgr.areas);
		    for(String ln : r.problems)
			mgr.log("Connections: " + ln);
		    say(r.summary());
		    RouteView.recheck();
		    CheckWnd.open(this, r);
	    }), x2, y)
	    .settip("Lists every waypoint and area not joined to the routes both ways: no links, cut off, or reached with no way back. With Show routes on those have a red (cut off) or orange (one way) ring");
	y += UI.scale(30);
	msg = add(new Label(""), 0, y);
	y += UI.scale(18);
	add(new Label(""), 0, y).resize(Coord.of(2 * bw + UI.scale(10), 1));
	pack();
    }

    private void act(java.util.function.Supplier<String> f) {
	try {
	    say(f.get());
	} catch(Loading l) {
	    say("The character's place isn't known yet; try again");
	}
    }

    private void say(String s) {
	msg.settext(s);
	if(!s.isEmpty())
	    mgr.log(s);
    }

    private double lastupd = 0;
    public void tick(double dt) {
	super.tick(dt);
	if((lastupd += dt) < 0.5)
	    return;
	lastupd = 0;
	rec.a = mgr.recorder.running();
	show.a = RouteView.on;
	long now = System.currentTimeMillis();
	if((clearask > 0) && (now - clearask > 5000)) {
	    clearask = 0;
	    clear.change("Clear routes");
	}
	if((removeask > 0) && (now - removeask > 5000)) {
	    removeask = 0;
	    remove.change("Remove closest");
	}
	if((delask > 0) && (now - delask > 5000)) {
	    delask = 0;
	    del.change("Delete");
	}
	all.a = RouteView.all;
	danger.a = mgr.graph.dangerous(mgr.graph.cur);
	if(!mgr.graph.cur.equals(secretfor)) {
	    secretfor = mgr.graph.cur;
	    String sc = mgr.graph.secret(secretfor);
	    secret.settext((sc == null) ? "" : sc);
	}
	if(!netlist.equals(mgr.graph.networks()))
	    refresh();
	count.settext(String.format("%d waypoints in %s", mgr.graph.nodes(mgr.graph.cur).size(), mgr.graph.cur));
    }

    private void savesecret(String text) {
	mgr.graph.setsecret(mgr.graph.cur, text);
	String sc = mgr.graph.secret(mgr.graph.cur);
	say((sc == null) ? (mgr.graph.cur + " has no Charter Secret: not reached by thingwall") : (mgr.graph.cur + " is reached by thingwall with \"" + sc + "\""));
    }

    /* The drop-down shows the networks as they are now, the chosen one selected. */
    void refresh() {
	netlist = new ArrayList<>(mgr.graph.networks());
	if(!netlist.contains(mgr.graph.cur))
	    mgr.graph.setcur(netlist.get(0));
	netbox.change(mgr.graph.cur);
    }

    /* What Check connections found, as a list to scroll. */
    static class CheckWnd extends Window {
	private static CheckWnd open = null;

	static void open(WaypointWindow ww, NavCheck.Result r) {
	    if((open != null) && (open.parent != null))
		open.reqdestroy();
	    open = ww.parent.add(new CheckWnd(r), ww.c.add(UI.scale(30), UI.scale(60)));
	}

	private CheckWnd(NavCheck.Result r) {
	    super(Coord.z, "Connections", true);
	    Textlog log = add(new Textlog(UI.scale(Coord.of(520, 300))), 0, 0);
	    log.append(r.summary(), r.problems.isEmpty() ? new java.awt.Color(120, 220, 120) : new java.awt.Color(255, 190, 60));
	    for(String ln : r.problems) {
		log.append(" ");
		log.append(ln);
	    }
	    for(String ln : r.notes) {
		log.append(" ");
		log.append("Note: " + ln, new java.awt.Color(170, 170, 170));
	    }
	    pack();
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		reqdestroy();
		open = null;
	    } else {
		super.wdgmsg(sender, msg, args);
	    }
	}
    }

    /* The small window naming a new network (from == null) or renaming one. */
    static class NewNet extends Window {
	private static NewNet open = null;

	static void open(WaypointWindow ww, BotManager mgr, String from) {
	    if((open != null) && (open.parent != null))
		open.reqdestroy();
	    open = ww.parent.add(new NewNet(ww, mgr, from), ww.c.add(UI.scale(20), UI.scale(40)));
	}

	private NewNet(WaypointWindow ww, BotManager mgr, String from) {
	    super(Coord.z, (from == null) ? "New network" : "Rename network", true);
	    Widget prev = add(new Label((from == null) ? "Name of the new network:" : ("New name for " + from + ":")), 0, 0);
	    Label err = new Label("");
	    TextEntry name = add(new TextEntry(UI.scale(200), (from == null) ? "" : from) {
		    public void activate(String text) {NewNet.this.done(ww, mgr, from, text, err);}
		}, prev.pos("bl").adds(0, 4));
	    Button ok = add(new Button(UI.scale(80), (from == null) ? "Create" : "Rename", false), name.pos("bl").adds(0, 6));
	    ok.action(() -> done(ww, mgr, from, name.text(), err));
	    add(err, ok.pos("bl").adds(0, 4));
	    err.setcolor(Theme.TEXTDIM);
	    pack();
	}

	private void done(WaypointWindow ww, BotManager mgr, String from, String text, Label err) {
	    String why = (from == null) ? mgr.graph.addnet(text) : mgr.graph.renamenet(from, text);
	    if(why != null) {
		err.settext(why);
		return;
	    }
	    if(from == null)
		mgr.graph.setcur(text.trim());
	    ww.refresh();
	    ww.say((from == null) ? ("Network " + text.trim() + " made; new waypoints go into it") : (from + " renamed " + text.trim()));
	    reqdestroy();
	    open = null;
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		reqdestroy();
		open = null;
	    } else {
		super.wdgmsg(sender, msg, args);
	    }
	}
    }

    public static void open(BotManager mgr) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.place(mgr.gui.add(new WaypointWindow(mgr), Utils.getprefc("wndc-waypoints", UI.scale(300, 160))));
    }

    public static boolean isopen(GameUI gui) {
	return((open != null) && (open.parent != null) && (open.mgr.gui == gui));
    }

    /* The map button: opens the window, or closes it as its own X does. */
    public static void toggle(BotManager mgr) {
	if(isopen(mgr.gui))
	    open.wdgmsg(open, "close");
	else
	    open(mgr);
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-waypoints", this.c);
	    reqdestroy();
	    open = null;
	} else {
	    super.wdgmsg(sender, msg, args);
	}
    }
}
