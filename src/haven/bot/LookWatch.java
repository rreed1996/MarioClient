package haven.bot;

import haven.*;
import java.util.*;

/**
 * Learns how full and not-full objects look from what the player opens by
 * hand (owner, 2026-12-05): right-click a cupboard, and when its window
 * opens the client sees whether it is full, has room or is empty, and
 * saves the look it had (its marker) as that, in FullLooks, where the bots
 * read it. A look seen both full and with room doesn't show fullness
 * ("room wins" in FullLooks), so bots always open that kind.
 *
 *  - Containers (a window with an inventory): the look at the click, before
 *    it opened (an open chest looks different), with the contents once they
 *    have arrived; and again after the window closes, the look it then has
 *    with the contents it had last.
 *  - Stockpiles: full at count = capacity, the smallest (one item) counts
 *    as empty, else room; their look follows the contents while open.
 *  - Troughs and cisterns (litres against their full amount) and compost
 *    bins (the fill bar): the same (owner: a trough or bin has one look
 *    for full, one for empty and several for partly full).
 *  - Chicken coops are NOT learned (owner): a coop's state number says two
 *    things at once (fodder and water), and other objects work like it, so
 *    what those numbers mean is a setting (the game facts: coop flags 2
 *    and 1; changed in MarkerWindow or with !fact).
 *  - For troughs, bins and coops, what the window shows is also held
 *    against the state numbers in the game facts (a full trough 7, a full
 *    bin 31, the coop flags): a mismatch is said in the bot log and as an
 *    alert, with how to put it right.
 *
 * Which object a window belongs to: the one clicked last (Ledger.clicked),
 * within 8 seconds before the window opened and within reach. Only while
 * no bot job runs: bots record what they open themselves (one opening, one
 * sighting). Switch: Custom settings >
 * Bots (pref mc-lookwatch, on by default). Called from BotManager.tick.
 */
public class LookWatch {
    public static boolean on = Utils.getprefb("mc-lookwatch", true);
    public static void seton(boolean v) {on = v; Utils.setprefb("mc-lookwatch", v);}

    private static final int CONT = 0, PILE = 1, TROUGH = 2, CISTERN = 3, BIN = 4, COOP = 5;
    private static final String[] KINDS = {"container", "stockpile", "trough", "cistern", "compost bin", "chicken coop"};

    private static class Track {
	long gobid, clickmarker;
	String res;
	int kind;
	double opened;
	String state = null, pending = null;	/* settled state; one waiting to settle */
	long pendmarker = -1;
	double pendsince = 0;
	boolean learnedopen = false;
    }

    private static class Closed {
	Track tr;
	double at;
    }

    private static final Map<Window, Track> open = new IdentityHashMap<>();
    private static final List<Closed> closed = new ArrayList<>();
    private static final Set<String> said = new HashSet<>();
    private static final Map<Long, Double> lastclosed = new HashMap<>();
    private static double t = 0, at = 0;
    private static long seenclick = 0, clickgob = -1, clickmarker = -1;

    static void tick(BotManager m, double dt) {
	/* While a bot job runs it records what it opens itself; counting its
	 * windows here too made one opening two sightings. */
	if(!on || m.running())
	    return;
	t += dt;
	try {
	    GameUI gui = m.gui;
	    /* A new click: remember how the object looks now, before anything opens. */
	    long ca = Ledger.lastgobat();
	    if(ca != seenclick) {
		seenclick = ca;
		clickgob = Ledger.lastgob();
		Gob g = gui.ui.sess.glob.oc.getgob(clickgob);
		clickmarker = (g == null) ? -1 : BotContext.marker(g);
	    }
	    if(t - at < 0.5)
		return;
	    at = t;
	    scan(m, gui);
	} catch(Loading l) {
	} catch(RuntimeException e) {
	    /* Never let this break the game. */
	}
    }

    private static int kindof(GameUI gui, Window w, String res) {
	String cap = (w.cap == null) ? "" : w.cap;
	if(cap.equals(GameFacts.s("win.trough")) && res.startsWith(GameFacts.s("obj.trough")))
	    return(TROUGH);
	if(cap.equals(GameFacts.s("win.cistern")) && res.startsWith(GameFacts.s("obj.cistern")))
	    return(CISTERN);
	if(cap.equals(GameFacts.s("win.compostbin")) && res.startsWith(GameFacts.s("obj.compostbin")))
	    return(BIN);
	if(cap.equals(GameFacts.s("win.chickencoop")) && res.startsWith(GameFacts.s("obj.chickencoop")))
	    return(COOP);
	for(Widget c = w.child; c != null; c = c.next) {
	    if((c instanceof ISBox) && res.contains("stockpile"))
		return(PILE);
	}
	if(w instanceof GItem.ContentsWindow)
	    return(-1);
	/* A barrel's window has no inventory; its full amount differs by what it holds: not learned here. */
	for(Widget c = w.child; c != null; c = c.next) {
	    if((c instanceof Inventory) && (c != gui.maininv))
		return(CONT);
	}
	return(-1);
    }

    private static List<String> texts(Window w) {
	List<String> ret = new ArrayList<>();
	for(Widget c : w.children(Widget.class)) {
	    if(c instanceof Label) {
		if(((Label)c).texts != null)
		    ret.add(((Label)c).texts);
	    } else if(!(c instanceof Button)) {
		ret.addAll(BotContext.fieldtexts(c));
	    }
	}
	return(ret);
    }

    private static double bar(Window w, String name) {
	for(LayerMeter m : w.children(LayerMeter.class)) {
	    if(name == null)
		return(m.fill());
	    try {
		m.info();
	    } catch(RuntimeException e) {
		continue;
	    }
	    for(String s : BotContext.fieldtexts(m)) {
		if(s.toLowerCase().contains(name))
		    return(m.fill());
	    }
	}
	return(-1);
    }

    private static String bystate(double fill) {
	return((fill >= 0.999) ? "full" : (fill <= 0.001) ? "empty" : "room");
    }

    private static String byamount(double have, double fullat) {
	if(have < 0)
	    return(null);
	/* Full means full: a trough at 199.6 of 200 l still has room (and looks it). */
	if(have >= fullat - 0.05)
	    return("full");
	return((have <= 0.001) ? "empty" : "room");
    }

    /* The state window w shows now: "full", "room", "empty", or null if it can't be told (yet). */
    private static String state(GameUI gui, Window w, Track tr) {
	switch(tr.kind) {
	case CONT: {
	    Inventory inv = null;
	    for(Widget c = w.child; c != null; c = c.next) {
		if((c instanceof Inventory) && (c != gui.maininv))
		    inv = (Inventory)c;
	    }
	    if((inv == null) || (inv.isz == null))
		return(null);
	    boolean[][] used = new boolean[inv.isz.x][inv.isz.y];
	    if(inv.sqmask != null) {
		for(int i = 0; i < inv.sqmask.length; i++) {
		    if(inv.sqmask[i])
			used[i % inv.isz.x][i / inv.isz.x] = true;
		}
	    }
	    int items = 0;
	    for(Widget c = inv.child; c != null; c = c.next) {
		if(!(c instanceof WItem))
		    continue;
		items++;
		Coord ul = c.c.sub(1, 1).div(Inventory.sqsz), sz = c.sz.add(Inventory.sqsz).sub(1, 1).div(Inventory.sqsz);
		for(int x = ul.x; x < ul.x + sz.x; x++) {
		    for(int y = ul.y; y < ul.y + sz.y; y++) {
			if((x >= 0) && (y >= 0) && (x < inv.isz.x) && (y < inv.isz.y))
			    used[x][y] = true;
		    }
		}
	    }
	    if(items == 0)
		return("empty");
	    for(boolean[] col : used) {
		for(boolean u : col) {
		    if(!u)
			return("room");
		}
	    }
	    return("full");
	}
	case PILE: {
	    for(Widget c = w.child; c != null; c = c.next) {
		if(c instanceof ISBox) {
		    ISBox b = (ISBox)c;
		    if(b.capacity <= 0)
			return(null);
		    return((b.count >= b.capacity) ? "full" : (b.count <= 1) ? "empty" : "room");
		}
	    }
	    return(null);
	}
	case TROUGH:
	    return(byamount(Swill.readcistern(texts(w))[0], GameFacts.d("num.trough.litres")));
	case CISTERN:
	    return(byamount(Swill.readcistern(texts(w))[0], GameFacts.d("num.cistern.litres")));
	case BIN: {
	    double f = bar(w, null);
	    return((f < 0) ? null : (f >= 0.999) ? "full" : (f <= 0.001) ? "empty" : "room");
	}
	case COOP: {
	    double fo = bar(w, GameFacts.s("bar.fodder")), dr = bar(w, GameFacts.s("bar.drink"));
	    if((fo < 0) || (dr < 0))
		return(null);
	    /* Two needs in one look: told as "fodder state/water state" and learned as two kinds. */
	    return(bystate(fo) + "/" + bystate(dr));
	}
	}
	return(null);
    }

    private static void scan(BotManager m, GameUI gui) {
	OCache oc = gui.ui.sess.glob.oc;
	Set<Window> now = Collections.newSetFromMap(new IdentityHashMap<>());
	for(Window w : gui.children(Window.class)) {
	    if(!w.visible())
		continue;
	    now.add(w);
	    Track tr = open.get(w);
	    if(tr == null) {
		if(open.containsKey(w))
		    continue;	/* Seen, and not one of ours. */
		open.put(w, null);
		if((System.currentTimeMillis() - seenclick) > 8000)
		    continue;
		Gob g = oc.getgob(clickgob);
		String res = (g == null) ? null : BotContext.resname(g);
		Gob pl = gui.map.player();
		if((res == null) || (pl == null) || (g.rc.dist(pl.rc) > 6 * MCache.tilesz.x))
		    continue;
		int kind = kindof(gui, w, res);
		if(kind < 0) {
		    open.remove(w);	/* Its contents may not have arrived yet: looked at again until the click is old. */
		    continue;
		}
		tr = new Track();
		tr.gobid = g.id;
		tr.res = res;
		tr.kind = kind;
		tr.clickmarker = clickmarker;
		tr.opened = t;
		/* Reopened right after closing: its look at the click may still be the open one. */
		Double lc = lastclosed.get(g.id);
		if((lc != null) && (t - lc < 4.0))
		    tr.learnedopen = true;
		open.put(w, tr);
		continue;
	    }
	    if(t - tr.opened < 1.5)
		continue;	/* Let its contents arrive. */
	    Gob g = oc.getgob(tr.gobid);
	    if(g == null)
		continue;
	    String st = state(gui, w, tr);
	    if(st == null)
		continue;
	    /* Containers look different while open: their look at the click goes with what they held then. */
	    long mk = (tr.kind == CONT) ? tr.clickmarker : BotContext.marker(g);
	    if(!st.equals(tr.pending) || (mk != tr.pendmarker)) {
		tr.pending = st;
		tr.pendmarker = mk;
		tr.pendsince = t;
		continue;
	    }
	    if(t - tr.pendsince < 2.0)
		continue;	/* Not settled yet (items still moving, the look still catching up). */
	    if(tr.kind == CONT) {
		if(!tr.learnedopen) {
		    tr.learnedopen = true;
		    learn(m, g, tr, st, mk);
		}
		tr.state = st;
	    } else if(!st.equals(tr.state) || !tr.learnedopen) {
		tr.learnedopen = true;
		tr.state = st;
		learn(m, g, tr, st, mk);
		facts(m, gui, w, tr, mk);
	    }
	}
	/* Windows gone: a container's look once closed goes with what it held last. */
	for(Iterator<Map.Entry<Window, Track>> i = open.entrySet().iterator(); i.hasNext();) {
	    Map.Entry<Window, Track> e = i.next();
	    if(now.contains(e.getKey()))
		continue;
	    i.remove();
	    Track tr = e.getValue();
	    if(tr != null)
		lastclosed.put(tr.gobid, t);
	    if((tr != null) && (tr.kind == CONT) && (tr.state != null)) {
		Closed c = new Closed();
		c.tr = tr;
		c.at = t;
		closed.add(c);
	    }
	}
	for(Iterator<Closed> i = closed.iterator(); i.hasNext();) {
	    Closed c = i.next();
	    if(t - c.at < 2.0)
		continue;
	    i.remove();
	    Gob g = oc.getgob(c.tr.gobid);
	    if(g != null)
		learn(m, g, c.tr, c.tr.state, BotContext.marker(g));
	}
    }

    private static String title(String res) {
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    /* Saves look mk of g's kind as state st, and says so when it is news. */
    private static void learn(BotManager m, Gob g, Track tr, String st, long mk) {
	if(mk < 0)
	    return;
	/* Coops are not learned (owner): a coop's state number says two things
	 * at once (fodder, water), and other objects work like it; what those
	 * numbers mean is a setting (MarkerWindow, the game facts), and what
	 * the window shows is only held against it, in facts(). Troughs and
	 * compost bins are learned like containers (owner: one look for full,
	 * one for empty, several for partly full). */
	if(tr.kind == COOP)
	    return;
	learnas(m, g, tr.res, st, mk);
    }

    private static void learnas(BotManager m, Gob g, String res, String st, long mk) {
	String was = FullLooks.known(res, mk);
	boolean wascal = FullLooks.calibrated(res);
	if(st.equals("full")) {
	    FullLooks.learnfull(res, mk);
	    if(g != null)
		FullLooks.sawfull(g);
	} else {
	    if(st.equals("empty"))
		FullLooks.learnempty(res, mk);
	    else
		FullLooks.learnpart(res, mk);
	    if(g != null)
		FullLooks.sawcontents(g, st.equals("empty"));
	}
	String is = FullLooks.known(res, mk);
	String word = st.equals("room") ? "partly full" : st;
	int n = FullLooks.times(res, mk, st.equals("room") ? "part" : st);
	if((is != null) && is.contains("+")) {
	    if(!is.equals(was))
		m.note(String.format("Looks: %s look %d has now been seen as %s: this look doesn't tell those apart, so ones looking like this are always opened",
				     title(res), mk, is.replace("part", "partly full").replace("+", " and ")));
	} else if(n <= FullLooks.need) {
	    m.note(String.format("Looks: %s look %d seen %s, %d of the %d times needed to rely on it", title(res), mk, word, n, FullLooks.need));
	}
	if(!wascal && FullLooks.calibrated(res))
	    m.log(String.format("Looks: %s: full, partly full and empty have each been seen %d times and the full look is its own: full ones are skipped unopened from now on", title(res), FullLooks.need));
    }

    private static void mismatch(BotManager m, String key, String msg) {
	if(!said.add(key))
	    return;
	m.log("Looks: " + msg);
	Notify.alert("lookwatch-" + key, "%s", msg);
    }

    /* Holds what the window shows against the state numbers the bots rely on (game facts). */
    private static void facts(BotManager m, GameUI gui, Window w, Track tr, long mk) {
	if(mk < 0)
	    return;
	if((tr.kind == TROUGH) || (tr.kind == BIN)) {
	    String fact = (tr.kind == TROUGH) ? "mark.trough.full" : "mark.bin.full";
	    long fullmk = GameFacts.i(fact);
	    boolean full = "full".equals(tr.state);
	    if(full && (mk != fullmk))
		mismatch(m, fact + "-" + mk, String.format("a full %s shows state %d, but the bots expect %d. If the game changed it: Custom settings > Bots > State numbers, or !fact %s %d", KINDS[tr.kind], mk, fullmk, fact, mk));
	    else if(!full && (mk == fullmk))
		mismatch(m, fact + "-notfull", String.format("a %s that is not full shows state %d, which the bots take for full (fact %s)", KINDS[tr.kind], mk, fact));
	} else if(tr.kind == COOP) {
	    double fo = bar(w, GameFacts.s("bar.fodder")), dr = bar(w, GameFacts.s("bar.drink"));
	    long ff = GameFacts.i("mark.coop.fodder"), wf = GameFacts.i("mark.coop.water");
	    boolean fofull = fo >= 0.999, drfull = dr >= 0.999;
	    if(fofull != ((mk & ff) != 0))
		mismatch(m, "coop-fodder-" + fofull, String.format("a chicken coop with its fodder %s shows state %d; the bots read fodder full from flag %d (fact mark.coop.fodder)", fofull ? "full" : "not full", mk, ff));
	    if(drfull != ((mk & wf) != 0))
		mismatch(m, "coop-water-" + drfull, String.format("a chicken coop with its water %s shows state %d; the bots read water full from flag %d (fact mark.coop.water)", drfull ? "full" : "not full", mk, wf));
	}
    }
}
