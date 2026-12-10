package haven.bot;

import haven.*;

/* Waypoints window: recording, showing and clearing routes, and waypoints placed and linked by hand. */
public class WaypointWindow extends Window {
    private static WaypointWindow open = null;
    private final BotManager mgr;
    private CheckBox rec, show;
    private Button clear, remove;
    private final Label count, msg;
    private long clearask = 0, removeask = 0;

    private WaypointWindow(BotManager mgr) {
	super(Coord.z, "Waypoints", true);
	this.mgr = mgr;
	int bw = UI.scale(160), x2 = bw + UI.scale(10), y = 0;
	rec = add(new CheckBox("Record a route") {
		public void set(boolean on) {
		    if(on != mgr.recorder.running()) {
			if(on) mgr.recorder.start(); else mgr.recorder.stop();
		    }
		    a = mgr.recorder.running();
		}
	    }, 0, y + UI.scale(4));
	rec.settip("A new waypoint every 5 tiles as you walk, each linked to the one before");
	show = add(new CheckBox("Show routes") {
		{a = RouteView.on;}
		public void set(boolean on) {
		    RouteView.seton(on);
		    a = RouteView.on;
		}
	    }, x2, y + UI.scale(4));
	y += UI.scale(28);
	/* Two clicks within a few seconds: every recorded route and place is gone for all characters. */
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
		    int n = mgr.graph.nodes().size();
		    mgr.graph.clearall();
		    Waypoints.picked = -1;
		    say(String.format("Routes cleared (%d waypoints and the saved places)", n));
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
	remove.settip("Removes the waypoint closest to you (within 5 tiles) and its links; doors, stairs and ladders are kept");
	y += UI.scale(28);
	add(new Button(bw, "Link from here", () -> act(() -> Waypoints.from(mgr, false))), 0, y)
	    .settip("Picks the waypoint closest to you (blue on the map)");
	add(new Button(bw, "Link to here", () -> act(() -> Waypoints.to(mgr))), x2, y)
	    .settip("Links the blue waypoint to the waypoint closest to you");
	y += UI.scale(28);
	add(new Button(bw, "Unlink from here", () -> act(() -> Waypoints.from(mgr, true))), 0, y)
	    .settip("Picks the waypoint closest to you (blue on the map)");
	add(new Button(bw, "Unlink to here", () -> act(() -> Waypoints.to(mgr))), x2, y)
	    .settip("Takes away the link between the blue waypoint and the waypoint closest to you");
	y += UI.scale(28);
	add(new Button(bw, "Cancel", () -> {Waypoints.picked = -1; say("");}), 0, y)
	    .settip("Forgets the blue waypoint");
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
	count.settext(String.format("%d waypoints, %d links", mgr.graph.nodes().size(), mgr.graph.edges().size()));
    }

    public static void open(BotManager mgr) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.place(mgr.gui.add(new WaypointWindow(mgr), Utils.getprefc("wndc-waypoints", UI.scale(300, 160))));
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
