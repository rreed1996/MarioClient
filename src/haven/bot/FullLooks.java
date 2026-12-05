package haven.bot;

import haven.*;
import java.util.*;

/**
 * Which piles and containers can be told full from the outside, by their
 * "marker" (BotContext.marker: the sprite data number that also changes
 * their look). No guesses (owner): everything is learned by opening them.
 *
 * Owner's rule: a kind is calibrated only when the bot has seen a
 * completely empty one and a completely full one, and the two looks
 * differ. Only then are its full looks trusted to skip one unopened.
 *  - full: a pile at x/x; a container with no free squares (or one that
 *    took nothing);
 *  - empty: a container with nothing in it; for piles (an empty pile
 *    disappears) the smallest there is: one the bot has just placed with
 *    only the item on the cursor;
 *  - room: any other look seen with room (empty counts as room). A look
 *    ever seen with room is never treated as full ("room wins"), so a kind
 *    whose look doesn't show fullness is never skipped.
 *  - after a game update, the calibrate bot re-learns everything.
 *
 * Shared by all characters, in ~/.haven-bot/fulllooks.txt:
 *   full|room|empty<TAB>resource<TAB>marker
 *   pile<TAB>item resource<TAB>pile resource
 *
 * Piles of a kind not calibrated yet are calibrated by Stockpiles while
 * depositing (place with the held item only and open it = empty, fill
 * with Shift+Ctrl and open it again, full only at x/x); the calibrate bot
 * re-checks every pile and container in the storage areas.
 */
public class FullLooks {
    private static final String FILE = "fulllooks.txt";
    private static final Set<String> full = new HashSet<>(), room = new HashSet<>(), empty = new HashSet<>();
    /* Looks seen this client run (by opening an object that had it). */
    private static final Set<String> seen = new HashSet<>();
    /* Item resource -> the pile object it makes. */
    private static final Map<String, String> piles = new HashMap<>();
    private static boolean loaded = false;

    private static synchronized void load() {
	if(loaded)
	    return;
	loaded = true;
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t");
	    if(p.length < 3)
		continue;
	    String k = p[1] + "\t" + p[2];
	    if(p[0].equals("full"))
		full.add(k);
	    else if(p[0].equals("room"))
		room.add(k);
	    else if(p[0].equals("empty"))
		empty.add(k);
	    else if(p[0].equals("pile"))
		piles.put(p[1], p[2]);
	}
	room.addAll(empty);
	full.removeAll(room);
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	for(String k : new TreeSet<>(full))
	    out.add("full\t" + k);
	for(String k : new TreeSet<>(empty))
	    out.add("empty\t" + k);
	for(String k : new TreeSet<>(room)) {
	    if(!empty.contains(k))
		out.add("room\t" + k);
	}
	for(Map.Entry<String, String> e : new TreeMap<>(piles).entrySet())
	    out.add("pile\t" + e.getKey() + "\t" + e.getValue());
	Store.write(FILE, out);
    }

    private static String key(Gob g) {
	String res = BotContext.resname(g);
	long m = BotContext.marker(g);
	return(((res == null) || (m < 0)) ? null : (res + "\t" + m));
    }

    /** Seen completely full with this look. */
    public static synchronized void learnfull(String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	String k = res + "\t" + marker;
	seen.add(k);
	if(!room.contains(k) && full.add(k))
	    save();
    }

    /** Seen with room with this look. */
    public static synchronized void learnroom(String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	String k = res + "\t" + marker;
	seen.add(k);
	boolean ch = room.add(k);
	ch |= full.remove(k);
	if(ch)
	    save();
    }

    /** Seen completely empty (piles: just placed with the held item only) with this look. */
    public static synchronized void learnempty(String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	learnroom(res, marker);
	if(empty.add(res + "\t" + marker))
	    save();
    }

    /**
     * Calibrated: seen completely empty and completely full, with different
     * looks (a look seen with room is never a full look, so they differ).
     */
    public static synchronized boolean calibrated(String res) {
	if(res == null)
	    return(false);
	load();
	String pre = res + "\t";
	boolean f = false, e = false;
	for(String k : full)
	    f |= k.startsWith(pre);
	for(String k : empty)
	    e |= k.startsWith(pre);
	return(f && e);
    }

    /** What is known of this look: "full", "room", "empty" (empty implies room) or null. */
    public static synchronized String known(String res, long marker) {
	if((res == null) || (marker < 0))
	    return(null);
	load();
	String k = res + "\t" + marker;
	if(empty.contains(k))
	    return("empty");
	if(room.contains(k))
	    return("room");
	if(full.contains(k))
	    return("full");
	return(null);
    }

    /** Does g look full: its kind is calibrated and it shows a look only ever seen full? */
    public static synchronized boolean looksfull(Gob g) {
	String k = key(g);
	if(k == null)
	    return(false);
	load();
	/* Seen full this session and its look unchanged since: skip it, even
	 * before its kind is calibrated (owner: a new computer reopened the
	 * same full cabinets on every trip). Not if that look was ever seen
	 * with room: then the look doesn't show fullness. */
	Long seen = seenfull.get(g.id);
	if((seen != null) && (seen == BotContext.marker(g)) && !room.contains(k))
	    return(true);
	if(!full.contains(k) || room.contains(k))
	    return(false);
	return(calibrated(k.substring(0, k.indexOf('\t'))));
    }

    /* Objects opened and seen full this session: gob id -> its look then. */
    private static final Map<Long, Long> seenfull = new HashMap<>();

    /** g was just opened and is full. */
    public static synchronized void sawfull(Gob g) {
	long m = BotContext.marker(g);
	if(m >= 0)
	    seenfull.put(g.id, m);
    }

    /** g was just opened and has room. */
    public static synchronized void sawroom(Gob g) {
	seenfull.remove(g.id);
    }

    /** Which pile object an item makes (e.g. intestines -> stockpile-...), learned; null if not yet seen. */
    public static synchronized String pileres(String item) {
	load();
	return(piles.get(item));
    }

    public static synchronized void learnpile(String item, String res) {
	if((item == null) || (res == null))
	    return;
	load();
	if(!res.equals(piles.put(item, res)))
	    save();
    }

    /** Forgets everything learned (e.g. after a game update), to calibrate again. */
    public static synchronized void reset() {
	load();
	full.clear();
	room.clear();
	empty.clear();
	seen.clear();
	piles.clear();
	save();
    }

    /** One line per kind: its empty, full and other looks, and whether it is calibrated. */
    public static synchronized List<String> summary() {
	load();
	Map<String, String[]> kinds = new TreeMap<>();
	for(String k : empty)
	    kinds.computeIfAbsent(k.substring(0, k.indexOf('\t')), x -> new String[] {"", "", ""})[0] += " " + k.substring(k.indexOf('\t') + 1);
	for(String k : full)
	    kinds.computeIfAbsent(k.substring(0, k.indexOf('\t')), x -> new String[] {"", "", ""})[1] += " " + k.substring(k.indexOf('\t') + 1);
	for(String k : room) {
	    if(!empty.contains(k))
		kinds.computeIfAbsent(k.substring(0, k.indexOf('\t')), x -> new String[] {"", "", ""})[2] += " " + k.substring(k.indexOf('\t') + 1);
	}
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, String[]> e : kinds.entrySet()) {
	    String res = e.getKey();
	    String[] v = e.getValue();
	    String why;
	    if(calibrated(res))
		why = "calibrated";
	    else if(v[0].isEmpty() && v[1].isEmpty())
		why = "not calibrated: no empty and no full one seen";
	    else if(v[0].isEmpty())
		why = "not calibrated: no empty one seen";
	    else if(v[1].isEmpty())
		why = "not calibrated: no full one seen, or it looks like one with room";
	    else
		why = "not calibrated";
	    out.add(String.format("%s: empty look%s, full look%s, partly full look%s: %s", res.substring(res.lastIndexOf('/') + 1),
				  v[0].isEmpty() ? " none" : v[0], v[1].isEmpty() ? " none" : v[1], v[2].isEmpty() ? " none" : v[2], why));
	}
	return(out);
    }
}
