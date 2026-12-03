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
 */
public class FullLooks {
    private static final String FILE = "fulllooks.txt";
    private static final Set<String> full = new HashSet<>(), room = new HashSet<>();
    /* Looks seen this client run (by opening an object that had it). */
    private static final Set<String> seen = new HashSet<>();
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
	}
    }

    private static synchronized void save() {
	List<String> out = new ArrayList<>();
	for(String k : new TreeSet<>(full))
	    out.add("full\t" + k);
	for(String k : new TreeSet<>(room))
	    out.add("room\t" + k);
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

    /** Known looks, a first guess only (see the class comment). */
    private static boolean guess(Gob g) {
	return(BotContext.pilefull(g) || BotContext.containerfull(g));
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
