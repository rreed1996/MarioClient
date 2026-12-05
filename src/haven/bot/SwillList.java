package haven.bot;

import java.util.*;

/*
 * Items that may be turned into swill, in swilllist.txt. "pattern|q100"
 * sets a minimum quality; copies below it are dumped.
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

    public synchronized void save() {
	Store.write(FILE, new ArrayList<>(items));
    }

    /* The entry's minimum quality, or 0 if any quality goes. */
    public static int minq(String entry) {
	return(DumpList.cutoff(entry));
    }

    /* The entry with minimum quality q (0 removes it). */
    public static String withminq(String entry, int q) {
	return(DumpList.withcutoff(entry, q));
    }

    private static boolean matches(String entry, String resname) {
	String p = Areas.itempat(entry).toLowerCase();
	return(!p.isEmpty() && resname.toLowerCase().contains(p));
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

    /*
     * May this copy go to swill: on the list, and not below its minimum
     * quality. Unknown quality (q < 0) only passes when there is no minimum.
     */
    public boolean swills(String resname, double q) {
	String e = entry(resname);
	if(e == null)
	    return(false);
	int m = minq(e);
	return((m == 0) || (q >= m));
    }

    /* On the list but below its minimum quality: dumped instead. */
    public boolean toolow(String resname, double q) {
	return(listed(resname) && !swills(resname, q));
    }
}
