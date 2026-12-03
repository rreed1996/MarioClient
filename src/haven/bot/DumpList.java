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

    /** Is the item with this resource name on the dump list? */
    public synchronized boolean dumps(String resname) {
	if(resname == null)
	    return(false);
	String il = resname.toLowerCase();
	for(String e : items) {
	    String p = Areas.itempat(e).toLowerCase();
	    if(!p.isEmpty() && il.contains(p))
		return(true);
	}
	return(false);
    }
}
