package haven.bot;

import haven.*;
import java.util.*;

/*
 * Records a character's experience points and learning points (Character
 * sheet): both totals at every login and logout, and every change in
 * between, whatever caused it. A total that differs at login from the last
 * one recorded changed while this computer wasn't watching.
 *
 * Every rise of the experience points is also recorded as an event with
 * what was going on, for finding out what gives experience: the windows
 * that popped up within a few seconds of it (the game shows one for each
 * experience event, titled differently per event) with their text, the
 * Lore entry (Lore & Skills) that was added or changed with it, the job
 * running, what the character was doing and where it stood.
 *
 * hist-points.txt: id TAB time TAB character TAB kind TAB event TAB total TAB change
 *                  (kind: "exp" experience points, "lp" learning points;
 *                  event: "login", "logout" or "change")
 * hist-exp.txt:    id TAB time TAB character TAB resource TAB name TAB gain TAB total TAB how
 *                  TAB windows TAB lore TAB job TAB state TAB place
 *                  (name: the pop-up window's title, else the Lore entry's name, else "?";
 *                  resource: the Lore entry's, if any; how: "window", "lore" or "none";
 *                  windows: every window that popped up, "Title: its text" joined with " || ")
 * hist-online.txt: id TAB login time TAB character TAB last seen online (ms)
 *                  (one record per session, rewritten while it lasts)
 */
public class ExpWatch {
    public static final String FILE = "hist-exp.txt", ONLINE = "hist-online.txt", POINTS = "hist-points.txt";
    public static final String EXP = "exp", LP = "lp";
    /* Windows and Lore changes this long before or after a rise belong to it. */
    private static final double MATCH = 6;
    /* Rises this close together are one event. */
    private static final double MERGE = 2;
    /* How often the windows are looked over. */
    private static final double LOOK = 0.25;
    /* A new window's text is read this long after it appears (its contents come after it). */
    private static final double SETTLE = 0.75;
    /* How often the session's last-seen time is written. */
    private static final long ONLINEMS = 5 * 60 * 1000;

    private static class Entry {
	final Indir<Resource> res;
	final int mtime, score;
	Entry(Indir<Resource> res, int mtime, int score) {this.res = res; this.mtime = mtime; this.score = score;}
    }

    /* A Lore entry added or changed. */
    private static class Lore {
	final Indir<Resource> res;
	final double at;
	boolean used = false;
	Lore(Indir<Resource> res, double at) {this.res = res; this.at = at;}
    }

    /* A window that popped up. */
    private static class Popup {
	final Window wnd;
	final double at;
	String cap, text = null;
	boolean used = false;
	Popup(Window wnd, double at) {this.wnd = wnd; this.at = at; this.cap = wnd.cap;}
    }

    /* A rise of the experience points. */
    private static class Rise {
	final long t;
	final double at;
	int gain, total;
	final String job, state, place;
	Rise(long t, double at, int gain, int total, String job, String state, String place) {
	    this.t = t; this.at = at; this.gain = gain; this.total = total; this.job = job; this.state = state; this.place = place;
	}
    }

    private Map<Indir<Resource>, Entry> known = null;
    private final List<Lore> lores = new ArrayList<>();
    private final List<Popup> popups = new ArrayList<>();
    private final List<Rise> rises = new ArrayList<>();
    private Set<Window> seen = null;
    /* Totals as last told by the server, and as last recorded. */
    private final Map<String, Integer> told = new HashMap<>(), rec = new HashMap<>();
    private double now = 0, looked = 0;
    private String chr = null, session = null;
    private long login = 0, lastonline = 0;
    private GameUI gui = null;

    /* The Lore list as the server sent it: whole at login (taken as it is), and again when an entry is added or changes. */
    public void lore(List<Indir<Resource>> res, int[] mtime, int[] score) {
	Map<Indir<Resource>, Entry> cur = new HashMap<>();
	for(int i = 0; i < res.size(); i++)
	    cur.put(res.get(i), new Entry(res.get(i), mtime[i], score[i]));
	if(known != null) {
	    for(Entry e : cur.values()) {
		Entry o = known.get(e.res);
		if((o == null) || (e.score != o.score) || (e.mtime != o.mtime))
		    lores.add(new Lore(e.res, now));
	    }
	}
	known = cur;
    }

    /* A total from the server: kind EXP or LP. Recorded on the next tick, once the character is known. */
    public void points(String kind, int v) {
	told.put(kind, v);
    }

    /* The last total recorded for a character on this or another computer, or -1. */
    private static int last(String chr, String kind) {
	int ret = -1;
	for(String[] r : History.read(POINTS)) {
	    if((r.length >= 5) && r[1].equals(chr) && r[2].equals(kind)) {
		try {
		    ret = Integer.parseInt(r[4].trim());
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(ret);
    }

    private void record() {
	for(Map.Entry<String, Integer> e : told.entrySet()) {
	    String kind = e.getKey();
	    int v = e.getValue();
	    Integer o = rec.get(kind);
	    if(o == null) {
		int prev = last(chr, kind);
		History.add(POINTS, chr, kind, "login", Integer.toString(v), (prev < 0) ? "" : Integer.toString(v - prev));
	    } else if(o != v) {
		History.add(POINTS, chr, kind, "change", Integer.toString(v), Integer.toString(v - o));
		if(kind.equals(EXP) && (v > o))
		    rose(v - o, v);
	    } else {
		continue;
	    }
	    rec.put(kind, v);
	}
    }

    private void rose(int gain, int total) {
	Rise last = rises.isEmpty() ? null : rises.get(rises.size() - 1);
	if((last != null) && (now - last.at <= MERGE)) {
	    last.gain += gain;
	    last.total = total;
	    return;
	}
	String job = "", state = "", place = "";
	try {
	    String j = BotManager.get(gui).currentjob();
	    job = (j == null) ? "by hand" : j;
	    state = CharState.line(gui);
	    Gob pl = (gui.map == null) ? null : gui.map.player();
	    if(pl != null) {
		Coord tc = pl.rc.floor(MCache.tilesz);
		MCache.Grid g = gui.ui.sess.glob.map.getgridt(tc);
		Coord off = tc.sub(g.ul);
		place = g.id + " " + off.x + "," + off.y;
	    }
	} catch(RuntimeException e) {
	}
	rises.add(new Rise(System.currentTimeMillis(), now, gain, total, job, state, place));
    }

    /* Every text in a window, in order, without repeats. */
    private static String text(Window w) {
	List<String> l = new ArrayList<>();
	for(Widget c : w.children(Widget.class)) {
	    List<String> t = new ArrayList<>();
	    if(c instanceof Label) {
		if(((Label)c).texts != null)
		    t.add(((Label)c).texts);
	    } else if(c instanceof Button) {
		if(((Button)c).text != null)
		    t.add("[" + ((Button)c).text.text + "]");
	    } else {
		t.addAll(BotContext.fieldtexts(c));
	    }
	    for(String x : t) {
		x = x.replaceAll("\\s+", " ").trim();
		if(!x.isEmpty() && !l.contains(x))
		    l.add(x);
	    }
	}
	String ret = String.join(" | ", l);
	return((ret.length() > 600) ? (ret.substring(0, 600) + "...") : ret);
    }

    private static final java.util.regex.Pattern AMOUNT1 = java.util.regex.Pattern.compile("(?i)experience(?: points?)?[^0-9]{0,20}?\\+?(\\d[\\d,. ]*\\d|\\d)");
    private static final java.util.regex.Pattern AMOUNT2 = java.util.regex.Pattern.compile("(?i)\\+?(\\d[\\d,. ]*\\d|\\d)[^0-9|]{0,20}?experience");

    /* The experience a window's text tells of, or 0. */
    static int amount(String text) {
	for(java.util.regex.Pattern p : new java.util.regex.Pattern[] {AMOUNT1, AMOUNT2}) {
	    java.util.regex.Matcher m = p.matcher(text);
	    if(m.find()) {
		try {
		    return(Integer.parseInt(m.group(1).replaceAll("[^0-9]", "")));
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(0);
    }

    /* Notes the windows that appeared since the last look, and reads their text once it has come. */
    private void look() {
	Set<Window> cur = Collections.newSetFromMap(new IdentityHashMap<>());
	for(Window w : gui.children(Window.class)) {
	    if(w.visible())
		cur.add(w);
	}
	/* Windows already there at the first look count too: an experience window can come with the login. */
	for(Window w : cur) {
	    if((seen == null) || !seen.contains(w))
		popups.add(new Popup(w, now));
	}
	seen = cur;
	for(Popup p : popups) {
	    if((p.text == null) && ((now - p.at >= SETTLE) || (p.wnd.parent == null))) {
		if(p.wnd.cap != null)
		    p.cap = p.wnd.cap;
		try {
		    p.text = text(p.wnd);
		} catch(RuntimeException e) {
		    p.text = "";
		}
	    }
	}
    }

    /* Reads a window's text again while it is still open: what it tells can come well after it (at login above all). */
    private void reread(Popup p) {
	if(p.wnd.parent == null)
	    return;
	try {
	    String t = text(p.wnd);
	    if((p.text == null) || (t.length() > p.text.length()))
		p.text = t;
	    if(p.wnd.cap != null)
		p.cap = p.wnd.cap;
	} catch(RuntimeException e) {
	}
    }

    /* Writes the rises whose windows and Lore changes have had time to come. */
    private void events(boolean all) {
	for(Iterator<Rise> i = rises.iterator(); i.hasNext();) {
	    Rise r = i.next();
	    if(!all && (now - r.at < MATCH))
		continue;
	    Lore lore = null;
	    for(Lore l : lores) {
		if(!l.used && (Math.abs(l.at - r.at) <= MATCH) && ((lore == null) || (Math.abs(l.at - r.at) < Math.abs(lore.at - r.at))))
		    lore = l;
	    }
	    Resource lres = null;
	    if(lore != null) {
		try {
		    lres = lore.res.get();
		} catch(Loading l) {
		    if(!all)
			continue;
		}
		lore.used = true;
	    }
	    /* The event's own window: the nearest one that is only a message (no inventory in it). */
	    Popup own = null;
	    List<String> wins = new ArrayList<>();
	    for(Popup p : popups) {
		if(p.used || (Math.abs(p.at - r.at) > MATCH))
		    continue;
		reread(p);
		if(p.text == null)
		    p.text = "";
		wins.add(((p.cap == null) ? "(untitled)" : p.cap) + ": " + p.text);
		boolean plain = p.wnd.children(Inventory.class).isEmpty();
		if(plain && ((own == null) || (Math.abs(p.at - r.at) < Math.abs(own.at - r.at))))
		    own = p;
	    }
	    if(own != null)
		own.used = true;
	    String lname = (lres == null) ? "" : BuffWatch.name(lres);
	    String name = ((own != null) && (own.cap != null) && !own.cap.trim().isEmpty()) ? own.cap : (!lname.isEmpty() ? lname : "?");
	    History.addat(FILE, r.t, chr, (lres == null) ? "" : lres.name, name, Integer.toString(r.gain), Integer.toString(r.total),
			  (own != null) ? "window" : ((lres != null) ? "lore" : "none"),
			  String.join(" || ", wins), lname, r.job, r.state, r.place);
	    i.remove();
	}
	/* A window that tells of experience with no rise seen near it is an event too, with the amount it tells. */
	for(Popup p : popups) {
	    if(p.used || (p.text == null) || (!all && (now - p.at < MATCH * 2)))
		continue;
	    reread(p);
	    p.used = true;
	    if(!p.text.toLowerCase().contains("experience") || !p.wnd.children(Inventory.class).isEmpty() || (p.wnd instanceof CharWnd))
		continue;
	    Integer told = this.told.get(EXP);
	    History.add(FILE, chr, "", ((p.cap == null) || p.cap.trim().isEmpty()) ? "?" : p.cap, Integer.toString(amount(p.text)),
			(told == null) ? "" : Integer.toString(told), "text", ((p.cap == null) ? "(untitled)" : p.cap) + ": " + p.text, "", "", "", "");
	}
	popups.removeIf(p -> now - p.at > MATCH * 3);
	lores.removeIf(l -> now - l.at > MATCH * 3);
    }

    public void tick(double dt, GameUI gui) {
	now += dt;
	try {
	    if(chr == null) {
		if((gui == null) || (gui.chrid == null) || gui.chrid.isEmpty())
		    return;
		this.gui = gui;
		chr = gui.chrid;
		login = System.currentTimeMillis();
		session = login + "-" + Integer.toHexString(new Random().nextInt(0x10000));
	    }
	    record();
	    if(now - looked >= LOOK) {
		looked = now;
		look();
	    }
	    events(false);
	    long t = System.currentTimeMillis();
	    if(t - lastonline > ONLINEMS)
		online(t);
	} catch(RuntimeException e) {
	    /* Missing a record is better than the game failing over it. */
	}
    }

    /* Logging out: the session's end and the totals then. */
    public void done() {
	if(session == null)
	    return;
	try {
	    record();
	    events(true);
	    for(Map.Entry<String, Integer> e : rec.entrySet())
		History.add(POINTS, chr, e.getKey(), "logout", Integer.toString(e.getValue()), "0");
	    online(System.currentTimeMillis());
	} catch(RuntimeException e) {
	}
    }

    private void online(long t) {
	lastonline = t;
	History.put(ONLINE, session, Long.toString(login), chr, Long.toString(t));
    }
}
