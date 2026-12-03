package haven.bot;

import java.util.*;

/**
 * Items the owner is happy to throw away: instead of going to overflow
 * storage (no area of their own, or their area full), the deposit bot
 * drops them on the ground in the nearest area with the "dump" role,
 * where they despawn after a while.
 *
 * Entries work like an area's Put list: an item's resource path (when
 * added by dropping the item) or part of its name. Shared by all
 * characters, in ~/.haven-bot/dumplist.txt.
 */
public class DumpList {
    private static final String FILE = "dumplist.txt";
    private static DumpList instance = null;
    public final List<String> items = new ArrayList<>();

    private DumpList() {
	for(String ln : Store.read(FILE)) {
	    if(!ln.trim().isEmpty())
		items.add(ln.trim());
	}
    }

    public static synchronized DumpList get() {
	if(instance == null)
	    instance = new DumpList();
	return(instance);
    }

    public synchronized void save() {
	Store.write(FILE, new ArrayList<>(items));
    }

    /*
     * An entry may carry a quality cut-off, "pattern|q10": copies below it
     * are dumped first, even when the item has an area of its own; copies
     * at or above it are stored as usual. Without a cut-off the item is
     * dumped only when it would otherwise go to overflow.
     */

    /** The entry's quality cut-off, or 0 if it has none. */
    public static int cutoff(String entry) {
	int i = entry.indexOf("|q");
	if(i < 0)
	    return(0);
	try {
	    return(Math.max(0, Integer.parseInt(entry.substring(i + 2).trim())));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    /** The entry with cut-off q (0 removes it). */
    public static String withcutoff(String entry, int q) {
	return(Areas.itempat(entry) + ((q > 0) ? ("|q" + q) : ""));
    }

    private static boolean matches(String entry, String resname) {
	String p = Areas.itempat(entry).toLowerCase();
	return(!p.isEmpty() && resname.toLowerCase().contains(p));
    }

    /**
     * Is the item with this resource name on the dump list without a
     * cut-off (dumped whenever it would go to overflow)?
     */
    public synchronized boolean dumps(String resname) {
	if(resname == null)
	    return(false);
	for(String e : items) {
	    if((cutoff(e) == 0) && matches(e, resname))
		return(true);
	}
	return(false);
    }

    /**
     * Is this copy below a quality cut-off on the dump list (so it is
     * dumped first)? Copies of unknown quality (q < 0) never are.
     */
    public synchronized boolean dumpslow(String resname, double q) {
	if((resname == null) || (q < 0))
	    return(false);
	for(String e : items) {
	    int c = cutoff(e);
	    if((c > 0) && (q < c) && matches(e, resname))
		return(true);
	}
	return(false);
    }
}
