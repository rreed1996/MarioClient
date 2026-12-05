package haven.bot;

import haven.*;
import java.util.*;

/**
 * Records what the player does, to teach bots new jobs (owner: "records
 * all my actions and what items I get in my inventory and what items I
 * pick up off the ground"). While on, the bot log gets:
 *  - every message the client sends: clicks on the map and on objects
 *    (named, with their marker), items taken, moved, dropped or used,
 *    menu options chosen by name, menu actions, buttons pressed;
 *  - inventory changes: items gained and lost, with amounts and sizes;
 *  - what is on the cursor;
 *  - items appearing on or vanishing from the ground near the player.
 * Switched from the bot bar (Tools > Record my actions) or Options >
 * Custom settings > Bots. Bots' own actions are recorded too.
 */
public class ActionLog {
    public static boolean on = false;
    private static BotManager mgr = null;

    public static void set(BotManager m, boolean v) {
	mgr = m;
	on = v;
	m.log(v ? "Recording your actions (Tools > Record my actions again to stop); paste Copy log when done" : "Stopped recording actions");
	last = null;
	ground = null;
	hand = null;
    }

    public static void toggle(BotManager m) {set(m, !on);}

    private static void out(String s) {
	if(mgr != null)
	    mgr.note("REC " + s);
    }

    private static String short_(String r) {
	return((r == null) ? "?" : r.substring(r.lastIndexOf('/') + 1));
    }

    private static String gobdesc(Gob g) {
	String r = GobView.resname(g);
	return(short_(r) + " (" + r + ", marker " + BotContext.marker(g) + ")");
    }

    /** From UI.wdgmsg: a message the client is about to send. */
    public static void sent(UI ui, Widget sender, String msg, Object... args) {
	if(!on || (mgr == null))
	    return;
	try {
	    out(describe(ui, sender, msg, args));
	} catch(RuntimeException e) {
	    out(sender.getClass().getSimpleName() + " " + msg);
	}
    }

    private static String describe(UI ui, Widget sender, String msg, Object[] args) {
	if(sender instanceof MapView) {
	    /* Any argument that is a loaded object's id: name it. */
	    String on = "";
	    OCache oc = ui.sess.glob.oc;
	    for(Object a : args) {
		if(a instanceof Integer) {
		    Gob g = oc.getgob(((Integer)a).longValue());
		    if((g != null) && ((Integer)a != 0)) {
			on = " on " + gobdesc(g);
			break;
		    }
		}
	    }
	    String btn = "";
	    if(msg.equals("click") && (args.length > 3))
		btn = " button " + args[2] + mods(args[3]);
	    else if(msg.equals("itemact") && (args.length > 2))
		btn = mods(args[2]);
	    else if(msg.equals("place") && (args.length > 3))
		btn = " button " + args[2] + mods(args[3]);
	    String where = "";
	    if((args.length > 1) && (args[1] instanceof Coord))
		where = " at tile " + Coord2d.of((Coord)args[1]).mul(OCache.posres).floor(MCache.tilesz);
	    if(msg.equals("sel") && (args.length > 1))
		return("Selected area " + args[0] + " to " + args[1]);
	    return("Map " + msg + btn + on + where);
	}
	if(sender instanceof GItem) {
	    GItem it = (GItem)sender;
	    String nm;
	    try {
		nm = it.resource().name;
	    } catch(Loading l) {
		nm = "?";
	    }
	    String what = msg.equals("take") ? "Picked up from inventory" : msg.equals("transfer") ? "Shift-moved" :
		msg.equals("drop") ? "Dropped" : msg.equals("iact") ? "Right-clicked item" : msg.equals("itemact") ? "Used held item on" : ("Item " + msg);
	    /* transfer and drop carry a count, not modifiers (WItem.mousedown): 1 one, -1 every one of the kind. */
	    if(msg.equals("transfer") || msg.equals("drop")) {
		boolean all = (args.length > 1) && (args[1] instanceof Integer) && ((Integer)args[1] < 0);
		String keys = msg.equals("transfer") ? (all ? "Shift+Ctrl+click: every one of this kind" : "Shift+click: one")
		    : (all ? "Ctrl+Alt+click: every one of this kind" : "Ctrl+click: one");
		return((msg.equals("transfer") ? "Moved to the other window" : "Dropped on the ground") + " " + short_(nm) + " (" + nm + ") with " + keys);
	    }
	    return(what + " " + short_(nm) + " (" + nm + ")" + ((args.length > 1) ? mods(args[args.length - 1]) : ""));
	}
	if(sender instanceof FlowerMenu) {
	    FlowerMenu m = (FlowerMenu)sender;
	    if(msg.equals("cl") && (args.length > 0) && (args[0] instanceof Integer)) {
		int n = (Integer)args[0];
		if(m.opts != null) {
		    for(FlowerMenu.Petal p : m.opts) {
			if(p.num == n)
			    return("Chose \"" + p.name + "\" from the menu");
		    }
		}
		return("Closed the menu");
	    }
	}
	if(sender instanceof Button) {
	    Button b = (Button)sender;
	    Window w = b.getparent(Window.class);
	    return("Pressed \"" + ((b.text != null) ? b.text.text : "?") + "\"" + ((w != null) ? (" in " + w.cap) : ""));
	}
	if(sender instanceof Inventory) {
	    Window w = sender.getparent(Window.class);
	    return("Inventory " + msg + " " + Arrays.toString(args) + ((w != null) ? (" in " + w.cap) : ""));
	}
	if(msg.equals("act"))
	    return("Menu action " + Arrays.toString(args));
	if((sender instanceof Window) && msg.equals("close"))
	    return("Closed window " + ((Window)sender).cap);
	return(sender.getClass().getSimpleName() + " " + msg + " " + Arrays.toString(args));
    }

    private static String mods(Object o) {
	if(!(o instanceof Integer))
	    return("");
	int m = (Integer)o;
	List<String> l = new ArrayList<>();
	if((m & UI.MOD_SHIFT) != 0) l.add("Shift");
	if((m & UI.MOD_CTRL) != 0) l.add("Ctrl");
	if((m & UI.MOD_META) != 0) l.add("Alt");
	return(l.isEmpty() ? "" : (" with " + String.join("+", l)));
    }

    /* ---- Watching the inventory, the cursor and the ground (BotManager.tick) ---- */

    private static Map<String, int[]> last = null;	/* name -> {units, w, h} */
    private static Map<Long, String> ground = null;
    private static String hand = null;
    private static double t = 0, at = 0;

    static void tick(BotManager m, double dt) {
	t += dt;
	if(!on || (t - at < 0.3))
	    return;
	at = t;
	GameUI gui = m.gui;
	/* Inventory. */
	Map<String, int[]> now = new TreeMap<>();
	if(gui.maininv != null) {
	    for(Widget w = gui.maininv.child; w != null; w = w.next) {
		if(!(w instanceof WItem))
		    continue;
		WItem wi = (WItem)w;
		String nm = BotContext.itemname(wi);
		if(nm == null)
		    continue;
		Coord sz = BotContext.itemsize(wi);
		int[] c = now.computeIfAbsent(nm, k -> new int[] {0, sz.x, sz.y});
		c[0] += BotContext.units(wi);
	    }
	}
	if(last != null) {
	    Set<String> all = new TreeSet<>(now.keySet());
	    all.addAll(last.keySet());
	    for(String nm : all) {
		int a = last.containsKey(nm) ? last.get(nm)[0] : 0, b = now.containsKey(nm) ? now.get(nm)[0] : 0;
		if(a != b) {
		    int[] s = now.containsKey(nm) ? now.get(nm) : last.get(nm);
		    out(String.format("Inventory %s%d %s (%s, %dx%d), now %d", (b > a) ? "+" : "", b - a, short_(nm), nm, s[1], s[2], b));
		}
	    }
	}
	last = now;
	/* Cursor. */
	String h = (gui.vhand != null) ? BotContext.itemname(gui.vhand) : null;
	if((gui.vhand != null) && (h == null))
	    h = hand;	/* Still loading. */
	if(!Objects.equals(h, hand))
	    out((h == null) ? "Cursor empty" : ("Holding on cursor: " + short_(h) + " (" + h + ")"));
	hand = h;
	/* Items on the ground near the player. */
	Gob pl = gui.map.player();
	if(pl == null)
	    return;
	Map<Long, String> g = new HashMap<>();
	OCache oc = gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob x : oc) {
		if(x.rc.dist(pl.rc) > 3 * MCache.tilesz.x)
		    continue;
		String r = GobView.resname(x);
		if((r != null) && r.startsWith(GameFacts.s("dir.grounditems")))
		    g.put(x.id, r);
	    }
	}
	if(ground != null) {
	    for(Map.Entry<Long, String> e : g.entrySet()) {
		if(!ground.containsKey(e.getKey()))
		    out("Appeared on the ground near you: " + short_(e.getValue()) + " (" + e.getValue() + ")");
	    }
	    for(Map.Entry<Long, String> e : ground.entrySet()) {
		if(!g.containsKey(e.getKey()) && (oc.getgob(e.getKey()) == null))
		    out("Gone from the ground near you (picked up?): " + short_(e.getValue()) + " (" + e.getValue() + ")");
	    }
	}
	ground = g;
    }
}
