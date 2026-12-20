package haven.bot;

import haven.*;
import java.util.*;

/*
 * Records the experience a character gets from encounters: the game's Lore
 * entries (Character sheet, Lore & Skills), each worth experience points the
 * first time and again on later encounters. The server sends the whole list
 * at login (taken as it is, not as gains) and again whenever an entry is
 * added or changes; each new entry, raised score or newer encounter time
 * is a gain.
 *
 * The amount is the entry's score rise. An encounter that leaves the score
 * as it was (only its time changes) takes the rise of the character's
 * experience points seen within a few seconds of it instead.
 *
 * hist-exp.txt:    id TAB time TAB character TAB resource TAB name TAB gain TAB entry score TAB how
 *                  (how: "new", "score" or "points")
 * hist-online.txt: id TAB login time TAB character TAB last seen online (ms)
 *                  (one record per session, rewritten while it lasts)
 */
public class ExpWatch {
    public static final String FILE = "hist-exp.txt", ONLINE = "hist-online.txt";
    /* How long an encounter waits for its experience points. */
    private static final double MATCH = 5;
    /* How often the session's last-seen time is written. */
    private static final long ONLINEMS = 5 * 60 * 1000;

    private static class Entry {
	final Indir<Resource> res;
	final int mtime, score;
	Entry(Indir<Resource> res, int mtime, int score) {this.res = res; this.mtime = mtime; this.score = score;}
    }

    private static class Gain {
	final Indir<Resource> res;
	final long t;
	final double at;
	final int score;
	int gain;
	String how;
	Gain(Indir<Resource> res, long t, double at, int gain, int score, String how) {
	    this.res = res; this.t = t; this.at = at; this.gain = gain; this.score = score; this.how = how;
	}
    }

    private Map<Indir<Resource>, Entry> known = null;
    private final List<Gain> pending = new ArrayList<>();
    /* Experience point rises not yet given to an encounter: {when (rtime), amount}. */
    private final List<double[]> rises = new ArrayList<>();
    private int exp = -1;
    private double now = 0;
    private String chr = null, session = null;
    private long login = 0, lastonline = 0;

    /* The Lore list as the server sent it. */
    public void lore(List<Indir<Resource>> res, int[] mtime, int[] score) {
	Map<Indir<Resource>, Entry> cur = new HashMap<>();
	for(int i = 0; i < res.size(); i++)
	    cur.put(res.get(i), new Entry(res.get(i), mtime[i], score[i]));
	if(known != null) {
	    long t = System.currentTimeMillis();
	    for(Entry e : cur.values()) {
		Entry o = known.get(e.res);
		if(o == null)
		    pending.add(new Gain(e.res, t, now, e.score, e.score, "new"));
		else if(e.score > o.score)
		    pending.add(new Gain(e.res, t, now, e.score - o.score, e.score, "score"));
		else if(e.mtime != o.mtime)
		    pending.add(new Gain(e.res, t, now, 0, e.score, "points"));
	    }
	}
	known = cur;
    }

    /* The character's experience points (Character sheet). */
    public void points(int v) {
	if((exp >= 0) && (v > exp))
	    rises.add(new double[] {now, v - exp});
	exp = v;
    }

    public void tick(double dt, GameUI gui) {
	now += dt;
	try {
	    if(chr == null) {
		if((gui == null) || (gui.chrid == null) || gui.chrid.isEmpty())
		    return;
		chr = gui.chrid;
		login = System.currentTimeMillis();
		session = login + "-" + Integer.toHexString(new Random().nextInt(0x10000));
	    }
	    /* A rise that came with a score's rise is that encounter's, not another's. */
	    for(Gain g : pending) {
		if(g.how.equals("points"))
		    continue;
		int left = g.gain;
		for(Iterator<double[]> r = rises.iterator(); r.hasNext();) {
		    double[] x = r.next();
		    if((Math.abs(x[0] - g.at) <= MATCH) && (x[1] <= left)) {
			left -= (int)x[1];
			r.remove();
		    }
		}
	    }
	    for(Iterator<Gain> i = pending.iterator(); i.hasNext();) {
		Gain g = i.next();
		if(g.how.equals("points")) {
		    for(Iterator<double[]> r = rises.iterator(); r.hasNext();) {
			double[] x = r.next();
			if(Math.abs(x[0] - g.at) <= MATCH) {
			    g.gain += (int)x[1];
			    r.remove();
			}
		    }
		    if(now - g.at < MATCH)
			continue;
		}
		Resource res;
		try {
		    res = g.res.get();
		} catch(Loading l) {
		    continue;
		}
		i.remove();
		History.addat(FILE, g.t, chr, res.name, BuffWatch.name(res), Integer.toString(g.gain), Integer.toString(g.score), g.how);
	    }
	    /* Rises no encounter claimed (curiosities, quests) are not counted here. */
	    rises.removeIf(x -> now - x[0] > MATCH * 2);
	    long t = System.currentTimeMillis();
	    if(t - lastonline > ONLINEMS)
		online(t);
	} catch(RuntimeException e) {
	    /* Missing a record is better than the game failing over it. */
	}
    }

    /* Logging out: the session's end. */
    public void done() {
	if(session != null)
	    online(System.currentTimeMillis());
    }

    private void online(long t) {
	lastonline = t;
	History.put(ONLINE, session, Long.toString(login), chr, Long.toString(t));
    }
}
