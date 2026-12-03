package haven.bot;

import haven.*;
import java.util.*;

/**
 * Which piles and containers can be told full from the outside, by their
 * "marker" (BotContext.marker: the sprite data number that also changes
 * their look). Learned while the bots run, for every kind, so new kinds and
 * game updates are picked up without code changes:
 *  - whenever a bot opens one, the look it had is remembered as "full" (a
 *    pile at count = capacity, a container that took nothing) or "room" (it
 *    took items); "room" always wins;
 *  - a learned "full" look is trusted only once the same kind has also been
 *    seen with room under a different look, so a kind that looks the same
 *    full or empty is never skipped;
 *  - known looks (pile marker 31, chest/cupboard bits from Nurgling) are only
 *    a first guess until the bot has seen that look itself, and are dropped
 *    as soon as one turns out to have room;
 *  - each look that would be skipped is re-checked once per client start
 *    (verify/checked), by opening one such object when nothing else is
 *    left, so a stale "full" can't hide room for ever.
 *
 * Shared by all characters, in ~/.haven-bot/fulllooks.txt:
 *   full|room<TAB>resource<TAB>marker
 *   pile<TAB>item resource<TAB>pile resource
 *
 * Piles of a kind not calibrated yet are calibrated by Stockpiles while
 * depositing (one item, look = room, fill, open to confirm x/x, look =
 * full); the calibrate bot re-checks every kind in the storage areas.
 */
public class FullLooks {
    private static final String FILE = "fulllooks.txt";
    private static final Set<String> full = new HashSet<>(), room = new HashSet<>();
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
	    else if(p[0].equals("pile"))
		piles.put(p[1], p[2]);
	}
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	for(String k : new TreeSet<>(full))
	    out.add("full\t" + k);
	for(String k : new TreeSet<>(room))
	    out.add("room\t" + k);
	for(Map.Entry<String, String> e : new TreeMap<>(piles).entrySet())
	    out.add("pile\t" + e.getKey() + "\t" + e.getValue());
	Store.write(FILE, out);
    }

    private static String key(Gob g) {
	String res = BotContext.resname(g);
	long m = BotContext.marker(g);
	return(((res == null) || (m < 0)) ? null : (res + "\t" + m));
    }

    /** Remember that this kind showing this marker was full. */
    public static synchronized void learnfull(String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	String k = res + "\t" + marker;
	seen.add(k);
	if(!room.contains(k) && full.add(k))
	    save();
    }

    /** Remember that this kind showing this marker had room. */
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

    /**
     * Known looks, a first guess only (see the class comment). Chests and
     * cupboards only: piles must be calibrated (owner), since a pile's look
     * was read wrongly once and the bot then can't tell full from not full.
     */
    private static boolean guess(Gob g) {
	return(BotContext.containerfull(g));
    }

    /**
     * Has this kind been seen both full and with room, under different
     * looks? Only then can its look be trusted.
     */
    public static synchronized boolean calibrated(String res) {
	if(res == null)
	    return(false);
	load();
	String pre = res + "\t";
	for(String f : full) {
	    if(f.startsWith(pre) && !room.contains(f)) {
		for(String r : room) {
		    if(r.startsWith(pre))
			return(true);
		}
		return(false);
	    }
	}
	return(false);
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
	seen.clear();
	piles.clear();
	save();
    }

    /** One line per kind: its full and room looks, and whether it is calibrated. */
    public static synchronized List<String> summary() {
	load();
	Map<String, String[]> kinds = new TreeMap<>();
	for(String k : full)
	    kinds.computeIfAbsent(k.substring(0, k.indexOf('\t')), x -> new String[] {"", ""})[0] += " " + k.substring(k.indexOf('\t') + 1);
	for(String k : room)
	    kinds.computeIfAbsent(k.substring(0, k.indexOf('\t')), x -> new String[] {"", ""})[1] += " " + k.substring(k.indexOf('\t') + 1);
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, String[]> e : kinds.entrySet()) {
	    String res = e.getKey();
	    out.add(String.format("%s: full look%s, room look%s: %s", res.substring(res.lastIndexOf('/') + 1),
				  e.getValue()[0].isEmpty() ? " none" : e.getValue()[0],
				  e.getValue()[1].isEmpty() ? " none" : e.getValue()[1],
				  calibrated(res) ? "calibrated" : "not calibrated yet"));
	}
	return(out);
    }

    /** Does g look full (and may be skipped without opening)? */
    public static synchronized boolean looksfull(Gob g) {
	String k = key(g);
	if(k == null)
	    return(false);
	load();
	if(room.contains(k))
	    return(false);
	if(full.contains(k)) {
	    String pre = k.substring(0, k.indexOf('\t') + 1);
	    for(String r : room) {
		if(r.startsWith(pre))
		    return(true);
	    }
	}
	return(guess(g));
    }

    /**
     * g looks full, but its look hasn't been seen this client run: worth
     * opening one such object once to make sure, when nothing else is left.
     */
    public static synchronized boolean unchecked(Gob g) {
	String k = key(g);
	return((k != null) && looksfull(g) && !seen.contains(k));
    }
}
