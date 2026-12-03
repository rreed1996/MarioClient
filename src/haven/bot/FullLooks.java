package haven.bot;

import haven.*;
import java.util.*;

/**
 * Which containers can be told full from the outside, by their "marker"
 * (BotContext.marker: the sprite data number that also changes their look).
 *
 * Chests and cupboards use known bits (from Nurgling). For other kinds, e.g.
 * cabinets, the bot learns: when a container takes nothing, its kind and
 * marker are remembered as "looks full"; when it takes items, the marker it
 * had is remembered as "has room", which always wins. A container of that
 * kind showing a known full marker is skipped without opening, but only
 * once the kind has also been seen with room under a different marker
 * (so a look that never changes is never taken as "full").
 *
 * Shared by all characters, in ~/.haven-bot/fulllooks.txt:
 *   full|room<TAB>resource<TAB>marker
 */
public class FullLooks {
    private static final String FILE = "fulllooks.txt";
    private static final Set<String> full = new HashSet<>(), room = new HashSet<>();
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

    /** Remember that this kind of container showing this marker was full. */
    public static synchronized void learnfull(String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	String k = res + "\t" + marker;
	if(!room.contains(k) && full.add(k))
	    save();
    }

    /** Remember that this kind of container showing this marker had room. */
    public static synchronized void learnroom(String res, long marker) {
	if((res == null) || (marker < 0))
	    return;
	load();
	String k = res + "\t" + marker;
	boolean ch = room.add(k);
	ch |= full.remove(k);
	if(ch)
	    save();
    }

    /** Does container g look full (known bits for chests and cupboards, else learned)? */
    public static boolean looksfull(Gob g) {
	if(BotContext.containerfull(g))
	    return(true);
	String res = BotContext.resname(g);
	long m = BotContext.marker(g);
	if((res == null) || (m < 0))
	    return(false);
	synchronized(FullLooks.class) {
	    load();
	    String k = res + "\t" + m;
	    if(!full.contains(k) || room.contains(k))
		return(false);
	    /* Trust it only once this kind has also been seen with room under a
	     * different marker: proof that its look really changes when full.
	     * Otherwise a kind that looks the same full or empty would have every
	     * one of its containers skipped after the first full one. */
	    String pre = res + "\t";
	    for(String r : room) {
		if(r.startsWith(pre))
		    return(true);
	    }
	    return(false);
	}
    }
}
