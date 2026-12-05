package haven.bot;

import haven.*;
import java.util.*;

/**
 * Which piles and containers can be told full, or empty, from the outside,
 * by their "marker" (BotContext.marker: the sprite data number that also
 * changes their look). No guesses (owner): everything is learned by opening
 * them: by the bots, and by the player's own opening (LookWatch).
 *
 * What is kept, per kind (resource) and look: every state that look has
 * been seen in:
 *  - full: a pile at x/x; a container with no free squares;
 *  - part: partly full: something in it and room left;
 *  - empty: a container with nothing in it; for piles (an empty pile
 *    disappears) the smallest there is: one just placed with only the held
 *    item, or one holding a single item;
 *  - room: "not full", from before part and empty were told apart, and
 *    where a bot only knows it had room.
 *
 * Owner's rule (2026-12-05) for skipping an object unopened: only when the
 * looks of its kind are confirmed to tell the states apart:
 *  - as full: the kind has a look seen full, one seen partly full and one
 *    seen empty, and this object's look has only ever been seen full;
 *  - as empty (when taking things out): the same three are known, and this
 *    look has only ever been seen empty.
 * A kind missing any of the three is never skipped (a "full" look could as
 * well be the only look it has), and a look seen in two states is never
 * skipped: such an object is opened every time and judged by its window,
 * so it still counts as full when it is. After a game update the calibrate
 * bot re-learns everything.
 *
 * Shared by all characters, in ~/.haven-bot/fulllooks.txt:
 *   full|part|empty|room<TAB>resource<TAB>marker
 *   pile<TAB>item resource<TAB>pile resource
 */
public class FullLooks {
    private static final String FILE = "fulllooks.txt";
    private static final Set<String> full = new HashSet<>(), part = new HashSet<>(), empty = new HashSet<>(), room = new HashSet<>();
    /* Item resource -> the pile object it makes. */
    private static final Map<String, String> piles = new HashMap<>();
    private static boolean loaded = false;

    private static synchronized void load() {
	if(loaded)
	    return;
	loaded = true;
	Set<String> oldroom = new HashSet<>();
	boolean haspart = false;
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t");
	    if(p.length < 3)
		continue;
	    String k = p[1] + "\t" + p[2];
	    if(p[0].equals("full"))
		full.add(k);
	    else if(p[0].equals("part")) {
		part.add(k);
		haspart = true;
	    } else if(p[0].equals("room"))
		oldroom.add(k);
	    else if(p[0].equals("empty"))
		empty.add(k);
	    else if(p[0].equals("pile"))
		piles.put(p[1], p[2]);
	}
	/* A file from before "part": its room looks that were not also empty
	 * ones were seen with something in them (empty ones were always noted
	 * as empty first), so they are partly-full looks. */
	if(!haspart) {
	    for(String k : oldroom) {
		if(!empty.contains(k))
		    part.add(k);
	    }
	} else {
	    room.addAll(oldroom);
	}
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	for(String k : new TreeSet<>(full))
	    out.add("full\t" + k);
	for(String k : new TreeSet<>(part))
	    out.add("part\t" + k);
	for(String k : new TreeSet<>(empty))
	    out.add("empty\t" + k);
	for(String k : new TreeSet<>(room)) {
	    if(!part.contains(k) && !empty.contains(k))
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

    private static void learn(Set<String> set, String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	if(set.add(res + "\t" + marker))
	    save();
    }

    /** Seen completely full with this look. */
    public static synchronized void learnfull(String res, long marker) {learn(full, res, marker);}

    /** Seen partly full with this look: something in it, and room left. */
    public static synchronized void learnpart(String res, long marker) {learn(part, res, marker);}

    /** Seen completely empty (piles: just placed with the held item only, or holding one item) with this look. */
    public static synchronized void learnempty(String res, long marker) {learn(empty, res, marker);}

    /** Seen with room with this look, not known whether empty or partly full. */
    public static synchronized void learnroom(String res, long marker) {learn(room, res, marker);}

    private static boolean has(Set<String> set, String res) {
	String pre = res + "\t";
	for(String k : set) {
	    if(k.startsWith(pre))
		return(true);
	}
	return(false);
    }

    /* The kind's looks are confirmed for all three states. */
    private static boolean threeknown(String res) {
	return(has(full, res) && has(part, res) && has(empty, res));
    }

    private static boolean onlyfull(String k) {
	return(full.contains(k) && !part.contains(k) && !empty.contains(k) && !room.contains(k));
    }

    private static boolean onlyempty(String k) {
	return(empty.contains(k) && !part.contains(k) && !full.contains(k));
    }

    /**
     * Calibrated: a full, a partly full and an empty look are known for the
     * kind, and at least one full look has never been seen in another
     * state. Only then can a full one be skipped unopened.
     */
    public static synchronized boolean calibrated(String res) {
	if(res == null)
	    return(false);
	load();
	if(!threeknown(res))
	    return(false);
	String pre = res + "\t";
	for(String k : full) {
	    if(k.startsWith(pre) && onlyfull(k))
		return(true);
	}
	return(false);
    }

    /** What this look has been seen as: "full", "part", "empty", "room", several joined by "+", or null. */
    public static synchronized String known(String res, long marker) {
	if((res == null) || (marker < 0))
	    return(null);
	load();
	String k = res + "\t" + marker;
	List<String> st = new ArrayList<>();
	if(full.contains(k)) st.add("full");
	if(part.contains(k)) st.add("part");
	if(empty.contains(k)) st.add("empty");
	if(room.contains(k) && !part.contains(k) && !empty.contains(k)) st.add("room");
	return(st.isEmpty() ? null : String.join("+", st));
    }

    /**
     * Can g be passed over as full without opening it? Its kind's looks
     * are confirmed for full, partly full and empty, and its own look has
     * only ever been seen full.
     */
    public static synchronized boolean looksfull(Gob g) {
	String k = key(g);
	if(k == null)
	    return(false);
	load();
	/* Opened and seen full this session, and its look unchanged since:
	 * not opened again (owner: a new computer reopened the same full
	 * cabinets on every trip), unless that look has also been seen not
	 * full: then the look doesn't show it, and it is opened again. */
	Long seen = seenfull.get(g.id);
	if((seen != null) && (seen == BotContext.marker(g)) && onlyfull(k))
	    return(true);
	return(onlyfull(k) && threeknown(k.substring(0, k.indexOf('\t'))));
    }

    /**
     * Can g be passed over as empty without opening it (when taking things
     * out)? The same confirmation, and its look has only ever been seen
     * empty.
     */
    public static synchronized boolean looksempty(Gob g) {
	String k = key(g);
	if(k == null)
	    return(false);
	load();
	return(onlyempty(k) && !room.contains(k) && threeknown(k.substring(0, k.indexOf('\t'))));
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
	part.clear();
	room.clear();
	empty.clear();
	seenfull.clear();
	piles.clear();
	save();
    }

    private static String looks(Set<String> set, String res) {
	String pre = res + "\t";
	StringBuilder b = new StringBuilder();
	for(String k : new TreeSet<>(set)) {
	    if(k.startsWith(pre))
		b.append(' ').append(k.substring(pre.length()));
	}
	return((b.length() == 0) ? " none" : b.toString());
    }

    /** One line per kind: its empty, partly full and full looks, and whether full or empty ones can be skipped. */
    public static synchronized List<String> summary() {
	load();
	Set<String> kinds = new TreeSet<>();
	for(Set<String> set : Arrays.asList(full, part, empty, room)) {
	    for(String k : set)
		kinds.add(k.substring(0, k.indexOf('\t')));
	}
	List<String> out = new ArrayList<>();
	for(String res : kinds) {
	    String pre = res + "\t";
	    List<String> miss = new ArrayList<>();
	    if(!has(empty, res)) miss.add("an empty one");
	    if(!has(part, res)) miss.add("a partly full one");
	    if(!has(full, res)) miss.add("a full one");
	    String why;
	    if(!miss.isEmpty()) {
		why = "not calibrated: still to be seen: " + String.join(", ", miss);
	    } else {
		boolean f = false, e = false;
		for(String k : full)
		    f |= k.startsWith(pre) && onlyfull(k);
		for(String k : empty)
		    e |= k.startsWith(pre) && onlyempty(k) && !room.contains(k);
		if(f && e)
		    why = "calibrated: full ones and empty ones are told by their look";
		else if(f)
		    why = "calibrated for full ones; an empty one looks like a partly full one, so those are always opened";
		else if(e)
		    why = "a full one looks like one with room, so these are always opened when storing; empty ones are told by their look";
		else
		    why = "its look doesn't show how full it is: always opened";
	    }
	    out.add(String.format("%s: empty look%s, partly full look%s, full look%s: %s", res.substring(res.lastIndexOf('/') + 1),
				  looks(empty, res), looks(part, res), looks(full, res), why));
	}
	return(out);
    }
}
