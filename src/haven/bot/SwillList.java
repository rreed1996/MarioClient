package haven.bot;

import java.util.*;

/*
 * Items that may be turned into swill, in swilllist.txt. The quality a copy
 * needs is set on each Swill area (Swill.cutoff).
 */
public class SwillList {
    private static final String FILE = "swilllist.txt";
    private static SwillList instance = null;
    public final List<String> items = new ArrayList<>();

    private SwillList() {
	for(String ln : Store.read(FILE)) {
	    if(!ln.trim().isEmpty())
		items.add(ln.trim());
	}
    }

    public static synchronized SwillList get() {
	if(instance == null)
	    instance = new SwillList();
	return(instance);
    }

    /* Read again at the next use: a game, a separate program, may have changed the file. */
    public static synchronized void reload() {instance = null;}

    public synchronized void save() {
	Store.write(FILE, new ArrayList<>(items));
    }

    /* An old entry's minimum quality ("pattern|q100"), 0 if none. Read once by Swill.migrate. */
    public static int minq(String entry) {
	return(DumpList.cutoff(entry));
    }

    /* The entry with minimum quality q (0 removes it). */
    public static String withminq(String entry, int q) {
	return(DumpList.withcutoff(entry, q));
    }

    private static boolean matches(String entry, String resname) {
	return(Areas.matchpat(Areas.itempat(entry), resname));
    }

    /* The entry for this item, or null if it isn't on the list. */
    public synchronized String entry(String resname) {
	if(resname == null)
	    return(null);
	for(String e : items) {
	    if(matches(e, resname))
		return(e);
	}
	return(null);
    }

    /* Is the item on the list (any quality)? */
    public boolean listed(String resname) {
	return(entry(resname) != null);
    }

}
