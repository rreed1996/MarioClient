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
 *  - skipped as full (when putting in): all three states have been seen
 *    for the kind (each `need` times, on whatever looks), and this
 *    object's look is a confirmed full one;
 *  - skipped as empty (when taking out): all three states have been seen,
 *    and its look is a confirmed empty one.
 * The owner's cases: a kind with one look, or with none, is never skipped.
 * Full and empty looks known but no partly full one seen yet: never
 * skipped (when one is opened partly full, that gets recorded). Partly
 * full sharing its look with full: full ones are not skipped when putting
 * in, empty ones still are when taking out; sharing with empty: the other
 * way round. All three with looks of their own: both are skipped. A look
 * seen in two states, even once, is never relied on: such an object is
 * opened and judged by its window, so it still counts as full when it is.
 *
 * Apart from looks (owner): within one task (bot job), an object a bot
 * opened and found full is not opened again to put things in, and one it
 * opened and found empty is not opened again to take things out, whatever
 * is known of its looks: unless its look has changed since, or the bot
 * itself has since opened it in a state that ends that (sawfull, sawempty,
 * sawroom; all forgotten by newrun at each job start).
 *
 * Containers, stockpiles, troughs, cisterns and compost bins are learned
 * here. Objects whose state number says several things at once (a chicken coop: fodder and
 * water) are not (owner): what their numbers mean is a setting, in the
 * game facts (MarkerWindow). After a game update the calibrate bot
 * re-learns everything.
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

    private static boolean enough(String k, Map<String, Integer> set) {
	return(set.getOrDefault(k, 0) >= need);
    }

    /* Each of the three states has been seen often enough for the kind, on whatever looks. */
    private static boolean threeseen(String res) {
	return(any(full, res, k -> enough(k, full)) && any(part, res, k -> enough(k, part)) && any(empty, res, k -> enough(k, empty)));
    }

    /**
     * Calibrated: full ones of the kind can be skipped unopened: all three
     * states have been seen, and a full look is confirmed (seen often
     * enough, never in another state).
     */
    public static synchronized boolean calibrated(String res) {
	if(res == null)
	    return(false);
	load();
	return(threeseen(res) && any(full, res, FullLooks::onlyfull));
    }

    /** The same for empty ones of the kind (when taking things out). */
    public static synchronized boolean calibratedempty(String res) {
	if(res == null)
	    return(false);
	load();
	return(threeseen(res) && any(empty, res, FullLooks::onlyempty));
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
     * Can g be passed over as full without opening it? All three states
     * have been seen for its kind and its own look is a confirmed full one;
     * or a bot opened it and found it full earlier in this run and it
     * looks the same since.
     */
    public static synchronized boolean looksfull(Gob g) {
	String k = key(g);
	if(k == null)
	    return(false);
	load();
	Long seen = seenfull.get(g.id);
	if((seen != null) && (seen == BotContext.marker(g)))
	    return(true);
	return(looksfull(k.substring(0, k.indexOf('\t')), BotContext.marker(g)));
    }

    /** The same by kind and look (kinds with two needs: "resource#fodder"). */
    public static synchronized boolean looksfull(String res, long marker) {
	if((res == null) || (marker < 0))
	    return(false);
	load();
	return(onlyfull(res + "\t" + marker) && threeseen(res));
    }

    /**
     * Can g be passed over as empty without opening it (when taking things
     * out)? All three states have been seen for its kind and its own look
     * is a confirmed empty one.
     */
    public static synchronized boolean looksempty(Gob g) {
	String k = key(g);
	if(k == null)
	    return(false);
	load();
	Long seen = seenempty.get(g.id);
	if((seen != null) && (seen == BotContext.marker(g)))
	    return(true);
	return(onlyempty(k) && threeseen(k.substring(0, k.indexOf('\t'))));
    }

    /* Objects opened and found full, or empty, in this task: gob id -> its look then. */
    private static final Map<Long, Long> seenfull = new HashMap<>(), seenempty = new HashMap<>();

    /** A task (bot job) starts: what earlier ones found full or empty is forgotten. */
    public static synchronized void newrun() {
	seenfull.clear();
	seenempty.clear();
    }

    /** g was just opened and is full: not opened again in this task to put things in. */
    public static synchronized void sawfull(Gob g) {
	long m = BotContext.marker(g);
	seenempty.remove(g.id);
	if(m >= 0)
	    seenfull.put(g.id, m);
    }

    /** g was just opened and is empty: not opened again in this task to take things out. */
    public static synchronized void sawempty(Gob g) {
	long m = BotContext.marker(g);
	seenfull.remove(g.id);
	if(m >= 0)
	    seenempty.put(g.id, m);
    }

    /** g was just opened and is neither known full nor empty any more (it has room; something was put in or may have been taken). */
    public static synchronized void sawroom(Gob g) {
	seenfull.remove(g.id);
	seenempty.remove(g.id);
    }

    /** A bot taking things out has opened g: empty, or not (it may take from it, so it is no longer known full). */
    public static synchronized void sawcontents(Gob g, boolean empty) {
	if(empty)
	    sawempty(g);
	else
	    sawroom(g);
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
	    if(!any(empty, res, k -> enough(k, empty))) miss.add("an empty one seen " + need + " times");
	    if(!any(part, res, k -> enough(k, part))) miss.add("a partly full one seen " + need + " times");
	    if(!any(full, res, k -> enough(k, full))) miss.add("a full one seen " + need + " times");
	    boolean f = any(full, res, FullLooks::onlyfull), e = any(empty, res, FullLooks::onlyempty);
	    String why;
	    if(!miss.isEmpty())
		why = "never skipped; still needed: " + String.join("; ", miss);
	    else if(f && e)
		why = "full ones are skipped when putting in, empty ones when taking out";
	    else if(f)
		why = "full ones are skipped when putting in; an empty one looks like another state, so all are opened when taking out";
	    else if(e)
		why = "empty ones are skipped when taking out; a full one looks like another state, so all are opened when putting in";
	    else
		why = "its looks don't tell the states apart: always opened";
	    out.add(String.format("%s: empty look%s, partly full look%s, full look%s: %s", res.substring(res.lastIndexOf('/') + 1),
				  looks(empty, res), looks(part, res), looks(full, res), why));
	}
	return(out);
    }
}
