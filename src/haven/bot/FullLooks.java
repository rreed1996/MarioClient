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
 * Owner's rule (2026-12-05) for skipping an object unopened: the client
 * decides what a look means the way a person would: one sighting proves
 * nothing. Every sighting is counted, and a look is "confirmed" for a
 * state once it has been seen in it `need` times (3 unless changed) and
 * never in another state.
 *  - skipped as full: the kind has a confirmed full look, a confirmed
 *    partly full look and a confirmed empty look, and this object's look is
 *    one of the confirmed full ones;
 *  - skipped as empty (when taking things out): the same, and its look is
 *    a confirmed empty one.
 * A kind missing any of the three is never skipped (a "full" look could as
 * well be the only look it has), and a look seen in two states, even once,
 * is never skipped: such an object is opened every time and judged by its
 * window, so it still counts as full when it is. After a game update the
 * calibrate bot re-learns everything.
 *
 * Shared by all characters, in ~/.haven-bot/fulllooks.txt:
 *   full|part|empty|room<TAB>resource<TAB>marker<TAB>times seen
 *   pile<TAB>item resource<TAB>pile resource
 * Lines without a count are from before sightings were counted: the bots
 * had run on them and the owner had checked the result in game, so they
 * are read as confirmed.
 */
public class FullLooks {
    private static final String FILE = "fulllooks.txt";
    private static final Map<String, Integer> full = new HashMap<>(), part = new HashMap<>(), empty = new HashMap<>(), room = new HashMap<>();
    /* Sightings are not counted past this (it only matters that there are enough). */
    private static final int MAXSEEN = 50;

    /** How many sightings confirm what a look means (pref mc-looks-need, 1-10). */
    public static int need = Utils.clip(Utils.getprefi("mc-looks-need", 3), 1, 10);
    public static void setneed(int n) {need = Utils.clip(n, 1, 10); Utils.setprefi("mc-looks-need", need);}
    /* Item resource -> the pile object it makes. */
    private static final Map<String, String> piles = new HashMap<>();
    private static boolean loaded = false;

    private static synchronized void load() {
	if(loaded)
	    return;
	loaded = true;
	Map<String, Integer> oldroom = new HashMap<>();
	boolean haspart = false;
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t");
	    if(p.length < 3)
		continue;
	    if(p[0].equals("pile")) {
		piles.put(p[1], p[2]);
		continue;
	    }
	    String k = p[1] + "\t" + p[2];
	    int n = need;	/* no count: from before counting, read as confirmed */
	    if(p.length > 3) {
		try {
		    n = Integer.parseInt(p[3].trim());
		} catch(NumberFormatException e) {
		}
	    }
	    Map<String, Integer> set = p[0].equals("full") ? full : p[0].equals("part") ? part : p[0].equals("empty") ? empty : p[0].equals("room") ? oldroom : null;
	    if(set == null)
		continue;
	    haspart |= (set == part);
	    /* The same look on two lines (two computers): the larger count. */
	    set.merge(k, n, Math::max);
	}
	/* A file from before "part": its room looks that were not also empty
	 * ones were seen with something in them (empty ones were always noted
	 * as empty first), so they are partly-full looks. */
	if(!haspart) {
	    for(Map.Entry<String, Integer> e : oldroom.entrySet()) {
		if(!empty.containsKey(e.getKey()))
		    part.put(e.getKey(), e.getValue());
	    }
	} else {
	    room.putAll(oldroom);
	}
    }

    private static void lines(List<String> out, String state, Map<String, Integer> set) {
	for(String k : new TreeSet<>(set.keySet()))
	    out.add(state + "\t" + k + "\t" + set.get(k));
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	lines(out, "full", full);
	lines(out, "part", part);
	lines(out, "empty", empty);
	lines(out, "room", room);
	for(Map.Entry<String, String> e : new TreeMap<>(piles).entrySet())
	    out.add("pile\t" + e.getKey() + "\t" + e.getValue());
	Store.write(FILE, out);
    }

    private static String key(Gob g) {
	String res = BotContext.resname(g);
	long m = BotContext.marker(g);
	return(((res == null) || (m < 0)) ? null : (res + "\t" + m));
    }

    /* One more sighting of this look in this state. */
    private static void learn(Map<String, Integer> set, String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	String k = res + "\t" + marker;
	int n = set.getOrDefault(k, 0);
	if(n >= MAXSEEN)
	    return;
	set.put(k, n + 1);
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

    /* The look has been seen in this state often enough, and never in another. */
    private static boolean onlyfull(String k) {
	return((full.getOrDefault(k, 0) >= need) && !part.containsKey(k) && !empty.containsKey(k) && !room.containsKey(k));
    }

    private static boolean onlypart(String k) {
	return((part.getOrDefault(k, 0) >= need) && !full.containsKey(k) && !empty.containsKey(k));
    }

    private static boolean onlyempty(String k) {
	return((empty.getOrDefault(k, 0) >= need) && !part.containsKey(k) && !full.containsKey(k) && !room.containsKey(k));
    }

    private static boolean any(Map<String, Integer> set, String res, java.util.function.Predicate<String> ok) {
	String pre = res + "\t";
	for(String k : set.keySet()) {
	    if(k.startsWith(pre) && ok.test(k))
		return(true);
	}
	return(false);
    }

    /* The kind has a confirmed look for each of the three states. */
    private static boolean threeknown(String res) {
	return(any(full, res, FullLooks::onlyfull) && any(part, res, FullLooks::onlypart) && any(empty, res, FullLooks::onlyempty));
    }

    /**
     * Calibrated: the kind has a confirmed full look, a confirmed partly
     * full look and a confirmed empty look (each seen often enough, and
     * never in another state). Only then is one skipped unopened.
     */
    public static synchronized boolean calibrated(String res) {
	if(res == null)
	    return(false);
	load();
	return(threeknown(res));
    }

    /** How many times this look has been seen in a state ("full", "part", "empty"). */
    public static synchronized int times(String res, long marker, String state) {
	load();
	Map<String, Integer> set = state.equals("full") ? full : state.equals("part") ? part : state.equals("empty") ? empty : room;
	return(set.getOrDefault(res + "\t" + marker, 0));
    }

    /** What this look has been seen as: "full", "part", "empty", "room", several joined by "+", or null. */
    public static synchronized String known(String res, long marker) {
	if((res == null) || (marker < 0))
	    return(null);
	load();
	String k = res + "\t" + marker;
	List<String> st = new ArrayList<>();
	if(full.containsKey(k)) st.add("full");
	if(part.containsKey(k)) st.add("part");
	if(empty.containsKey(k)) st.add("empty");
	if(room.containsKey(k) && !part.containsKey(k) && !empty.containsKey(k)) st.add("room");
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
	if((seen != null) && (seen == BotContext.marker(g)) && !part.containsKey(k) && !empty.containsKey(k) && !room.containsKey(k))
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
	return(onlyempty(k) && threeknown(k.substring(0, k.indexOf('\t'))));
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

    private static String looks(Map<String, Integer> set, String res) {
	String pre = res + "\t";
	StringBuilder b = new StringBuilder();
	for(String k : new TreeSet<>(set.keySet())) {
	    if(k.startsWith(pre))
		b.append(' ').append(k.substring(pre.length())).append(" (seen ").append(set.get(k)).append("x)");
	}
	return((b.length() == 0) ? " none" : b.toString());
    }

    /** One line per kind: its empty, partly full and full looks with the times seen, and whether full or empty ones can be skipped. */
    public static synchronized List<String> summary() {
	load();
	Set<String> kinds = new TreeSet<>();
	for(Map<String, Integer> set : Arrays.asList(full, part, empty, room)) {
	    for(String k : set.keySet())
		kinds.add(k.substring(0, k.indexOf('\t')));
	}
	List<String> out = new ArrayList<>();
	for(String res : kinds) {
	    List<String> miss = new ArrayList<>();
	    if(!any(empty, res, FullLooks::onlyempty)) miss.add(any(empty, res, k -> true) ? "an empty look seen " + need + " times and in no other state" : "an empty one");
	    if(!any(part, res, FullLooks::onlypart)) miss.add(any(part, res, k -> true) ? "a partly full look seen " + need + " times and in no other state" : "a partly full one");
	    if(!any(full, res, FullLooks::onlyfull)) miss.add(any(full, res, k -> true) ? "a full look seen " + need + " times and in no other state" : "a full one");
	    String why = miss.isEmpty() ? "confirmed: full ones and empty ones are told by their look" : ("not confirmed, always opened; still needed: " + String.join("; ", miss));
	    out.add(String.format("%s: empty look%s, partly full look%s, full look%s: %s", res.substring(res.lastIndexOf('/') + 1),
				  looks(empty, res), looks(part, res), looks(full, res), why));
	}
	return(out);
    }
}
