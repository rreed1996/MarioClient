package haven.bot;

import java.util.*;

/*
 * Per-run numbers for the Scheduler's reports:
 *   hist-quality.txt   farmq
 *   hist-bulkfarm.txt  farm
 *   hist-cistern.txt   feed and swill
 *   hist-herd.txt      herd: per kind, after each run, the living animals' averages
 * Each line: id TAB time (epoch ms) TAB fields.
 */
public class History {
    public static final String QUALITY = "hist-quality.txt", BULK = "hist-bulkfarm.txt", CISTERN = "hist-cistern.txt";
    public static final String HERD = "hist-herd.txt";
    private static final Random rnd = new Random();

    /* A number as written (empty: unknown, i.e. negative or NaN). */
    public static String num(double v) {
	if(Double.isNaN(v) || (v < 0))
	    return("");
	return(String.format(Locale.ROOT, "%.2f", v));
    }

    private static String clean(String s) {return((s == null) ? "" : s.replace('\t', ' ').replace('\n', ' ').trim());}

    public static void add(String file, String... fields) {
	addat(file, System.currentTimeMillis(), fields);
    }

    /* A record of something that happened at time now. */
    public static synchronized void addat(String file, long now, String... fields) {
	try {
	    StringBuilder b = new StringBuilder();
	    b.append(now).append('-').append(Integer.toHexString(rnd.nextInt(0x10000))).append('\t').append(now);
	    for(String f : fields)
		b.append('\t').append(clean(f));
	    List<String> lines = Store.read(file);
	    lines.add(b.toString());
	    Store.write(file, lines);
	} catch(RuntimeException e) {
	    /* A report missing a point is better than a bot failing over it. */
	}
    }

    /* Adds record id, or replaces it: id TAB fields. */
    public static synchronized void put(String file, String id, String... fields) {
	try {
	    StringBuilder b = new StringBuilder(id);
	    for(String f : fields)
		b.append('\t').append(clean(f));
	    List<String> lines = Store.read(file);
	    boolean had = false;
	    for(ListIterator<String> i = lines.listIterator(); i.hasNext();) {
		if(i.next().startsWith(id + "\t")) {
		    i.set(b.toString());
		    had = true;
		}
	    }
	    if(!had)
		lines.add(b.toString());
	    Store.write(file, lines);
	} catch(RuntimeException e) {
	}
    }

    /* Every record: fields after the id (time first). */
    public static List<String[]> read(String file) {
	List<String[]> ret = new ArrayList<>();
	for(String ln : Store.read(file)) {
	    String[] p = ln.split("\t", -1);
	    if(p.length >= 2)
		ret.add(Arrays.copyOfRange(p, 1, p.length));
	}
	ret.sort(Comparator.comparingLong(p -> parselong(p[0])));
	return(ret);
    }

    public static long parselong(String s) {
	try {
	    return(Long.parseLong(s.trim()));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    /* A recorded number, NaN if unknown. */
    public static double d(String[] p, int i) {
	if((i >= p.length) || p[i].trim().isEmpty())
	    return(Double.NaN);
	try {
	    return(Double.parseDouble(p[i].trim()));
	} catch(NumberFormatException e) {
	    return(Double.NaN);
	}
    }
}
