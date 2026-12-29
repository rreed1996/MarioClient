package haven.bot;

import haven.*;
import java.util.*;

/*
 * Logs player actions to the bot log: outgoing widget messages, inventory
 * changes, the cursor item, items appearing on the ground nearby, and how
 * clicked objects look and change.
 */
public class ActionLog {
    public static boolean on = false;
    private static BotManager mgr = null;

    public static void set(BotManager m, boolean v) {
	mgr = m;
	on = v;
	m.log(v ? "Recording your actions and the windows that open (Tools > Record my actions again to stop); paste Copy log when done"
	      : "Stopped recording actions");
	/* Played by hand: pictures too (scheduled runs record themselves). */
	if(!haven.AutoRun.on) {
	    if(v)
		ManualRec.start(m);
	    else
		ManualRec.stop(m);
	}
	synchronized(watched) {
	    watched.clear();
	}
	last = null;
	hgfrom = -1;
	msgat = (m.gui != null) ? m.gui.lastmsgat : 0;
	soundat = System.currentTimeMillis();
	ground = null;
	hand = null;
	looks.clear();
	primed = false;
	plast = null;
	pmoving = false;
    }

    /* Every item on screen (inventories, open containers, cursor) -> its look when last seen. */
    private static final Map<GItem, String> looks = new WeakHashMap<>();
    private static boolean primed = false;

    /* An item's name, its state bytes and the names in its tooltip (pots, flasks: what is inside). */
    static String itemlook(GItem it) {
	String r;
	try {
	    r = it.resource().name;
	} catch(Loading l) {
	    return(null);
	}
	StringBuilder sb = new StringBuilder(Inv.shortname(r)).append(" (").append(r);
	byte[] b = (it.sdt == null) ? new byte[0] : it.sdt.clone().bytes();
	if(b.length > 0) {
	    sb.append(", state");
	    for(byte x : b)
		sb.append(String.format(" %02x", x & 0xff));
	}
	sb.append(")");
	try {
	    List<String> tx = new ArrayList<>();
	    tiptexts(it.info(), tx);
	    if(!tx.isEmpty())
		sb.append(" ").append(tx);
	} catch(Loading l) {
	    return(null);
	} catch(RuntimeException e) {
	}
	if(it.meter > 0)
	    sb.append(" meter ").append(it.meter).append("%");
	String raw = rawinfo(it);
	if(raw != null)
	    sb.append(" raw ").append(raw);
	return(sb.toString());
    }

    /*
     * An item's progress for a window line: its meter and the info entries that hold only numbers
     * (a firing pot's "ui/tt/drying 0.55"), the quality line left out. Empty if it has none.
     */
    static String progress(GItem it) {
	StringBuilder sb = new StringBuilder();
	if(it.meter > 0)
	    sb.append(" meter ").append(it.meter).append("%");
	try {
	    java.lang.reflect.Field f = GItem.class.getDeclaredField("rawinfo");
	    f.setAccessible(true);
	    ItemInfo.Raw r = (ItemInfo.Raw)f.get(it);
	    Session sess = (it.ui == null) ? null : it.ui.sess;
	    if((r == null) || (sess == null))
		return(sb.toString());
	    String skip = GameFacts.s("info.qline");
	    int n = 0;
	    for(Object o : r.data) {
		if(!(o instanceof Object[]))
		    continue;
		Object[] a = (Object[])o;
		if((a.length < 2) || !(a[0] instanceof Integer))
		    continue;
		boolean nums = true;
		for(int j = 1; j < a.length; j++)
		    nums &= (a[j] instanceof Number);
		String nm = resname(sess, (Integer)a[0]);
		if(!nums || (nm == null) || nm.equals(skip))
		    continue;
		sb.append(" [").append(nm);
		for(int j = 1; j < a.length; j++) {
		    sb.append(" ");
		    rawtext(a[j], sb);
		}
		sb.append("]");
		if(++n >= 4)
		    break;
	    }
	} catch(Exception e) {
	}
	return(sb.toString());
    }

    /*
     * The info the game sent for the item, texts and numbers only (a pot's "Sprouted ..."), cut at 500 characters.
     * Each entry starts with the name of its resource, as the numbers change every session.
     */
    private static String rawinfo(GItem it) {
	try {
	    java.lang.reflect.Field f = GItem.class.getDeclaredField("rawinfo");
	    f.setAccessible(true);
	    ItemInfo.Raw r = (ItemInfo.Raw)f.get(it);
	    if((r == null) || (r.data.length == 0))
		return(null);
	    Session sess = (it.ui == null) ? null : it.ui.sess;
	    StringBuilder sb = new StringBuilder("[");
	    for(int i = 0; i < r.data.length; i++) {
		if(i > 0)
		    sb.append(" ");
		Object o = r.data[i];
		if((o instanceof Object[]) && (((Object[])o).length > 0) && (((Object[])o)[0] instanceof Integer) && (sess != null)) {
		    Object[] a = (Object[])o;
		    sb.append("[").append(resname(sess, (Integer)a[0]));
		    for(int j = 1; j < a.length; j++) {
			sb.append(" ");
			rawtext(a[j], sb);
		    }
		    sb.append("]");
		} else {
		    rawtext(o, sb);
		}
	    }
	    sb.append("]");
	    return((sb.length() > 500) ? (sb.substring(0, 500) + "...") : sb.toString());
	} catch(Exception e) {
	    return(null);
	}
    }

    /*
     * The info entries the game sent for an item, each with its resource name first
     * (ui/tt/craftprep) and its values after it. Empty if there are none.
     */
    public static List<Object[]> rawentries(GItem it) {
	List<Object[]> ret = new ArrayList<>();
	try {
	    java.lang.reflect.Field f = GItem.class.getDeclaredField("rawinfo");
	    f.setAccessible(true);
	    ItemInfo.Raw r = (ItemInfo.Raw)f.get(it);
	    Session sess = (it.ui == null) ? null : it.ui.sess;
	    if((r == null) || (sess == null))
		return(ret);
	    for(Object o : r.data) {
		if(!(o instanceof Object[]) || (((Object[])o).length == 0) || !(((Object[])o)[0] instanceof Integer))
		    continue;
		Object[] a = ((Object[])o).clone();
		a[0] = resname(sess, (Integer)a[0]);
		ret.add(a);
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    /* Raw item info (an item asked in payment) as text, each entry's resource by name. */
    public static String rawdesc(Session sess, Object[] data) {
	StringBuilder sb = new StringBuilder("[");
	for(int i = 0; i < data.length; i++) {
	    if(i > 0)
		sb.append(" ");
	    Object o = data[i];
	    if((o instanceof Object[]) && (((Object[])o).length > 0) && (((Object[])o)[0] instanceof Integer) && (sess != null)) {
		Object[] e = (Object[])o;
		sb.append("[").append(resname(sess, (Integer)e[0]));
		for(int j = 1; j < e.length; j++) {
		    sb.append(" ");
		    rawtext(e[j], sb);
		}
		sb.append("]");
	    } else {
		rawtext(o, sb);
	    }
	}
	return(sb.append("]").toString());
    }

    /* The resource name behind a session resource number, or the number while it loads. */
    private static String resname(Session sess, int id) {
	try {
	    return(sess.getres(id).get().name);
	} catch(Loading l) {
	    return(Integer.toString(id));
	} catch(RuntimeException e) {
	    return(Integer.toString(id));
	}
    }

    private static void rawtext(Object o, StringBuilder sb) {
	if(o instanceof Object[]) {
	    sb.append("[");
	    Object[] a = (Object[])o;
	    for(int i = 0; i < a.length; i++) {
		if(i > 0)
		    sb.append(" ");
		rawtext(a[i], sb);
	    }
	    sb.append("]");
	} else if(o instanceof String) {
	    sb.append('"').append(o).append('"');
	} else if(o instanceof Number) {
	    sb.append(o);
	} else {
	    sb.append((o == null) ? "-" : "#");
	}
    }

    private static void tiptexts(List<ItemInfo> info, List<String> out) {
	for(ItemInfo inf : info) {
	    if(inf instanceof ItemInfo.Name)
		out.add(((ItemInfo.Name)inf).str.text);
	    else if(inf instanceof ItemInfo.Contents) {
		List<String> sub = new ArrayList<>();
		tiptexts(((ItemInfo.Contents)inf).sub, sub);
		out.add("contents " + sub);
	    }
	}
    }

    /* Logs an item whose look changed, and items first seen in a container window or on the cursor. */
    private static void itemlooks(GameUI gui) {
	Map<String, Map<String, Integer>> fresh = new LinkedHashMap<>();
	for(WItem wi : gui.children(WItem.class)) {
	    String lk = itemlook(wi.item);
	    if(lk == null)
		continue;
	    String was = looks.put(wi.item, lk);
	    if(!primed)
		continue;
	    if(was == null) {
		String where;
		if(wi == gui.vhand)
		    where = "on the cursor";
		else if(wi.parent == gui.maininv) {
		    /* The inventory lines already name plain items. */
		    if(!lk.contains(", state") && !lk.contains("contents"))
			continue;
		    where = "in the inventory";
		} else {
		    Window w = wi.getparent(Window.class);
		    where = "in window \"" + ((w == null) ? "?" : w.cap) + "\"";
		}
		fresh.computeIfAbsent(where, k -> new TreeMap<>()).merge(lk, 1, Integer::sum);
	    } else if(!was.equals(lk)) {
		out("Item changed: " + was + " -> " + lk);
	    }
	}
	primed = true;
	for(Map.Entry<String, Map<String, Integer>> e : fresh.entrySet()) {
	    for(Map.Entry<String, Integer> c : e.getValue().entrySet())
		out("Item seen " + e.getKey() + ": " + c.getValue() + " x " + c.getKey());
	}
    }

    public static void toggle(BotManager m) {set(m, !on);}

    private static void out(String s) {
	/* Soil comes and goes by the hundred while landscaping: one line each would fill the run record. */
	if(s.contains("(gfx/invobjs/soil") || s.contains("(gfx/terobjs/items/soil"))
	    return;
	if(mgr != null)
	    mgr.note("REC " + s);
    }

    private static String gobdesc(Gob g) {
	String r = GobView.resname(g);
	/* The player: named only. Its poses change with every step. */
	Gob pl = ((mgr != null) && (mgr.gui != null) && (mgr.gui.map != null)) ? mgr.gui.map.player() : null;
	if(g == pl)
	    return("yourself");
	watch(g);
	return(Inv.shortname(r) + " (" + r + ", " + BotContext.looks(g) + ", " + where(g) + ")");
    }

    /* An object's exact place and facing, in world units (a tile is 11) and degrees. */
    private static String where(Gob g) {
	return(String.format(Locale.ROOT, "at %.2f, %.2f facing %.0f", g.rc.x, g.rc.y, Math.toDegrees(g.a)));
    }

    /* The player's place each time it comes to a stop, for measuring where objects block. */
    private static Coord2d plast = null;
    private static boolean pmoving = false;

    private static void stops(Gob pl) {
	if((plast != null) && (pl.rc.dist(plast) > 0.01)) {
	    pmoving = true;
	} else if(pmoving) {
	    pmoving = false;
	    out(String.format(Locale.ROOT, "Stopped at %.2f, %.2f", pl.rc.x, pl.rc.y));
	}
	plast = pl.rc;
    }

    /* The hourglass: when it shows after the last action sent, each time it starts over, and how long it ran. */
    private static double sentat = 0, hgfrom = -1, hglast = 0;
    private static long msgat = 0, soundat = Long.MAX_VALUE;
    private static int hgrounds = 0;

    private static void hourglass(GameUI gui) {
	GameUI.Progress p = gui.prog;
	if((p != null) && (hgfrom < 0)) {
	    hgfrom = t;
	    hgrounds = 1;
	    out(String.format("Hourglass shown, %.1f s after the last action", t - sentat));
	} else if((p != null) && (p.prog < hglast - 0.2)) {
	    hgrounds++;
	    out(String.format("Hourglass started over (round %d) after %.1f s", hgrounds, t - hgfrom));
	} else if((p == null) && (hgfrom >= 0)) {
	    out(String.format("Hourglass gone after %.1f s, %d round%s", t - hgfrom, hgrounds, (hgrounds == 1) ? "" : "s"));
	    hgfrom = -1;
	}
	hglast = (p != null) ? p.prog : 0;
    }

    /* Objects clicked lately, watched for a minute so a change in their look is logged. */
    private static final int WATCHN = 6;
    private static final double WATCHT = 60;
    private static final Map<Long, Object[]> watched = new LinkedHashMap<>();	/* id -> {last look, until} */

    private static void watch(Gob g) {
	synchronized(watched) {
	    watched.remove(g.id);
	    watched.put(g.id, new Object[] {BotContext.looks(g), t + WATCHT});
	    while(watched.size() > WATCHN)
		watched.remove(watched.keySet().iterator().next());
	}
    }

    private static void checkwatched(OCache oc) {
	synchronized(watched) {
	    for(Iterator<Map.Entry<Long, Object[]>> i = watched.entrySet().iterator(); i.hasNext();) {
		Map.Entry<Long, Object[]> e = i.next();
		Gob g = oc.getgob(e.getKey());
		if((g == null) || ((Double)e.getValue()[1] < t)) {
		    i.remove();
		    continue;
		}
		String now = BotContext.looks(g);
		if(!now.equals(e.getValue()[0])) {
		    String r = GobView.resname(g);
		    out("Look changed: " + Inv.shortname(r) + " (" + r + ") was " + e.getValue()[0] + ", now " + now);
		    e.getValue()[0] = now;
		}
	    }
	}
    }

    /* From UI.wdgmsg: a message the client is about to send. */
    public static void sent(UI ui, Widget sender, String msg, Object... args) {
	if(!on || (mgr == null))
	    return;
	sentat = t;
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
	    /* Placing a carried or built object: the exact spot and the facing sent. */
	    if(msg.equals("place") && (args.length > 1) && (args[0] instanceof Coord) && (args[1] instanceof Integer)) {
		Coord2d p = Coord2d.of((Coord)args[0]).mul(OCache.posres);
		where = String.format(Locale.ROOT, " at %.2f, %.2f facing %.0f (angle %d)", p.x, p.y,
				      ((Integer)args[1]) * 180.0 / 32768, (Integer)args[1]);
	    }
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
		return((msg.equals("transfer") ? "Moved to the other window" : "Dropped on the ground") + " " + Inv.shortname(nm) + " (" + nm + ") with " + keys);
	    }
	    return(what + " " + Inv.shortname(nm) + " (" + nm + ")" + ((args.length > 1) ? mods(args[args.length - 1]) : ""));
	}
	if(sender instanceof FlowerMenu) {
	    FlowerMenu m = (FlowerMenu)sender;
	    if(msg.equals("cl") && (args.length > 0) && (args[0] instanceof Integer)) {
		int n = (Integer)args[0];
		/* Every option the menu offered, so a recording shows what is left on an object. */
		List<String> all = new ArrayList<>();
		String chose = null;
		if(m.opts != null) {
		    for(FlowerMenu.Petal p : m.opts) {
			all.add(p.name);
			if(p.num == n)
			    chose = p.name;
		    }
		}
		String offered = all.isEmpty() ? "" : (" (offered: " + String.join(", ", all) + ")");
		return(((chose != null) ? ("Chose \"" + chose + "\" from the menu") : "Closed the menu") + offered);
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

    /* Watching the inventory, the cursor and the ground (BotManager.tick) */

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
		    out(String.format("Inventory %s%d %s (%s, %dx%d), now %d", (b > a) ? "+" : "", b - a, Inv.shortname(nm), nm, s[1], s[2], b));
		}
	    }
	}
	last = now;
	itemlooks(gui);
	hourglass(gui);
	/* Sounds played on objects since the last look (milking, pouring...). */
	long snow = System.currentTimeMillis();
	String steps = GameFacts.s("dir.footsteps");
	for(Sounds.Heard s : Sounds.since(soundat)) {
	    if(s.res.startsWith(steps))
		continue;
	    Gob g = (s.gob < 0) ? null : gui.ui.sess.glob.oc.getgob(s.gob);
	    String on = (g == null) ? "" : (" on " + Inv.shortname(GobView.resname(g)) + " (" + GobView.resname(g) + ")");
	    out("Sound: " + s.res + on);
	}
	soundat = snow;
	/* The game's own messages (refusals, "you have no..."). */
	long ma = gui.lastmsgat;
	if((ma != msgat) && (gui.lastmsgtext != null)) {
	    if(ma != 0)
		out("Game message: " + gui.lastmsgtext);
	    msgat = ma;
	}
	/* Cursor. */
	String h = (gui.vhand != null) ? BotContext.itemname(gui.vhand) : null;
	if((gui.vhand != null) && (h == null))
	    h = hand;	/* Still loading. */
	if(!Objects.equals(h, hand))
	    out((h == null) ? "Cursor empty" : ("Holding on cursor: " + Inv.shortname(h) + " (" + h + ")"));
	hand = h;
	/* Items on the ground near the player. */
	Gob pl = gui.map.player();
	if(pl == null)
	    return;
	stops(pl);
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
		    out("Appeared on the ground near you: " + Inv.shortname(e.getValue()) + " (" + e.getValue() + ")");
	    }
	    for(Map.Entry<Long, String> e : ground.entrySet()) {
		if(!g.containsKey(e.getKey()) && (oc.getgob(e.getKey()) == null))
		    out("Gone from the ground near you (picked up?): " + Inv.shortname(e.getValue()) + " (" + e.getValue() + ")");
	    }
	}
	ground = g;
	checkwatched(oc);
    }
}
