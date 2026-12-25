package haven.bot;

import java.util.*;

/*
 * Items to drop in a Dumping zone instead of sending to overflow. Entries
 * are resource paths or name fragments, in dumplist.txt.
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

    /* Read again at the next use: a game, a separate program, may have changed the file. */
    public static synchronized void reload() {instance = null;}

    public synchronized void save() {
	Store.write(FILE, new ArrayList<>(items));
    }

    /*
     * An entry may carry a quality cut-off, "pattern|q10": copies below it
     * are dumped first, even when the item has an area of its own; copies
     * at or above it are stored as usual. Without a cut-off the item is
     * dumped only when it would otherwise go to overflow.
     */

    /* The entry's quality cut-off, or 0 if it has none. */
    public static int cutoff(String entry) {
	int i = entry.indexOf("|q");
	if(i < 0)
	    return(0);
	int e = entry.indexOf('|', i + 2);
	try {
	    return(Math.max(0, Integer.parseInt(entry.substring(i + 2, (e < 0) ? entry.length() : e).trim())));
	} catch(NumberFormatException ex) {
	    return(0);
	}
    }

    /* The entry with cut-off q (0 removes it); other options (an item group's "from") are kept. */
    public static String withcutoff(String entry, int q) {
	StringBuilder sb = new StringBuilder(Areas.itempat(entry));
	if(q > 0)
	    sb.append("|q").append(q);
	String[] p = entry.split("[|]");
	for(int i = 1; i < p.length; i++) {
	    if(!p[i].trim().isEmpty() && !p[i].trim().matches("q[0-9]*"))
		sb.append('|').append(p[i].trim());
	}
	return(sb.toString());
    }

    private static boolean matches(String entry, String resname) {
	return(Areas.matchpat(Areas.itempat(entry), resname));
    }

    /*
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

    /*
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
