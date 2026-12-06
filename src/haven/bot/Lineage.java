package haven.bot;

import java.text.SimpleDateFormat;
import java.util.*;

/*
 * Herd lineage: each animal's last roster stats, the name database, and a log of every newborn
 * with its parents' stats.
 * herdnames.txt (shared), one name per line, tab separated: name, kind, roster id, date given.
 * herdstats.txt, one animal per line, tab separated: kind, id, name, first seen, last seen,
 *   last birth (when its pregnant flag went off, 0 if never), then the values in COLS order.
 * herdbirths.txt, comma separated with a header line: date, kind, the young, its father, its mother.
 */
public class Lineage {
    public static final String STATS = "herdstats.txt", BIRTHS = "herdbirths.txt", NAMES = "herdnames.txt";
    /* Name letters, in Herds.KINDS order. */
    static final String[] LETTERS = {"S", "G", "C", "P", "H"};
    /* A mother found by her pregnant flag went off at most this long before her young was first seen. */
    static final long BIRTHWIN = 2L * 24 * 3600 * 1000;
    /* A male seen in the roster this recently counts as still in the herd. */
    static final long ALIVE = 24L * 3600 * 1000;
    static final String[] COLS = {"q", "seedq", "meat", "milk", "wool", "meatq", "milkq", "woolq", "hideq",
				  "prc", "stam", "end", "mb", "male", "young", "dead", "pregnant"};

    public static class Rec {
	public String kind, id, name;
	public long first, last, birth;
	public String[] v = new String[COLS.length];

	public String get(String col) {
	    return(v[Arrays.asList(COLS).indexOf(col)]);
	}

	public boolean flag(String col) {
	    return("1".equals(get(col)));
	}

	String line() {
	    return(String.join("\t", kind, id, name, Long.toString(first), Long.toString(last), Long.toString(birth))
		   + "\t" + String.join("\t", v));
	}

	static Rec parse(String l) {
	    String[] p = l.split("\t", -1);
	    if(p.length != 6 + COLS.length)
		return(null);
	    Rec r = new Rec();
	    r.kind = p[0]; r.id = p[1]; r.name = p[2];
	    try {
		r.first = Long.parseLong(p[3]); r.last = Long.parseLong(p[4]); r.birth = Long.parseLong(p[5]);
	    } catch(NumberFormatException e) {
		return(null);
	    }
	    System.arraycopy(p, 6, r.v, 0, COLS.length);
	    return(r);
	}
    }

    private static Map<String, Rec> recs = null;

    private static Map<String, Rec> recs() {
	if(recs == null) {
	    recs = new LinkedHashMap<>();
	    for(String l : Store.read(STATS)) {
		Rec r = Rec.parse(l);
		if(r != null)
		    recs.put(r.kind + " " + r.id, r);
	    }
	}
	return(recs);
    }

    private static String b(boolean f) {
	return(f ? "1" : "0");
    }

    static String[] values(Herds.Animal a) {
	return(new String[] {
		String.valueOf(a.q), String.valueOf(a.seedq), String.valueOf(a.meat), String.valueOf(a.milk),
		String.valueOf(a.wool), String.valueOf(a.meatq), String.valueOf(a.milkq), String.valueOf(a.woolq),
		String.valueOf(a.hideq), String.valueOf(a.prc), String.valueOf(a.stam), String.valueOf(a.end),
		String.valueOf(a.mb), b(a.male), b(a.young), b(a.dead), b(a.pregnant)});
    }

    /* Takes in a roster read: new animals are added, the rest updated, a pregnant flag going off is a birth. */
    public static synchronized void seen(List<Herds.Animal> as) {
	long now = System.currentTimeMillis();
	boolean changed = false;
	for(Herds.Animal a : as) {
	    String key = a.kind + " " + a.id;
	    Rec r = recs().get(key);
	    if(r == null) {
		r = new Rec();
		r.kind = a.kind; r.id = a.id.toString(); r.first = now;
		recs().put(key, r);
		changed = true;
	    }
	    String[] v = values(a);
	    if(r.flag("pregnant") && !a.pregnant && !a.young) {
		r.birth = now;
		changed = true;
	    }
	    if(!Arrays.equals(v, r.v) || !a.name.equals(r.name))
		changed = true;
	    r.v = v;
	    r.name = clean(a.name);
	    /* The last-seen time alone is saved at most every 10 minutes. */
	    if(now - r.last > 600000)
		changed = true;
	    r.last = now;
	}
	if(changed) {
	    List<String> out = new ArrayList<>();
	    for(Rec r : recs().values())
		out.add(r.line());
	    Store.write(STATS, out);
	}
    }

    private static String clean(String s) {
	return(s.replaceAll("[\t\r\n,]", " "));
    }

    /* Names */

    /* The name database: name -> "kind<TAB>id", every name the herd bot has given. */
    private static Map<String, String[]> names() {
	Map<String, String[]> ret = new LinkedHashMap<>();
	for(String l : Store.read(NAMES)) {
	    String[] p = l.split("\t", -1);
	    if(p.length >= 3)
		ret.put(p[0], new String[] {p[1], p[2]});
	}
	return(ret);
    }

    /* The letter in front of a kind's names (S0, G0). */
    static String letter(String kind) {
	int i = Arrays.asList(Herds.KINDS).indexOf(kind);
	return((i < 0) ? "X" : LETTERS[i]);
    }

    /* Is name one the herd bot gave to an animal of kind? */
    public static synchronized boolean known(String kind, String name) {
	String[] e = names().get(name);
	return((e != null) && e[0].equals(kind));
    }

    /* The name database's name for animal id, or null. */
    public static synchronized String nameof(String kind, Object id) {
	for(Map.Entry<String, String[]> e : names().entrySet()) {
	    if(e.getValue()[0].equals(kind) && e.getValue()[1].equals(id.toString()))
		return(e.getKey());
	}
	return(null);
    }

    /*
     * A new name for animal id: the kind's letter and the next number (one past the highest given),
     * saved at once so it is never handed out twice. An id already named gets its name back.
     */
    public static synchronized String assign(String kind, Object id) {
	String old = nameof(kind, id);
	if(old != null)
	    return(old);
	String pre = letter(kind);
	int next = 0;
	Map<String, String[]> all = names();
	for(String n : all.keySet()) {
	    if(n.startsWith(pre)) {
		try {
		    next = Math.max(next, Integer.parseInt(n.substring(pre.length())) + 1);
		} catch(NumberFormatException e) {
		}
	    }
	}
	String name = pre + next;
	List<String> lines = Store.read(NAMES);
	lines.add(String.join("\t", name, kind, id.toString(), new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date())));
	Store.write(NAMES, lines);
	return(name);
    }

    /* Is the newborn id already in the birth log? */
    public static synchronized boolean logged(String kind, Object id) {
	String k = "," + kind + "," + id + ",";
	for(String l : Store.read(BIRTHS)) {
	    if(l.contains(k))
		return(true);
	}
	return(false);
    }

    /* A parent found for a newborn, and how it was found. */
    static class Found {
	final Rec rec;
	final String how;
	Found(Rec rec, String how) {this.rec = rec; this.how = how;}
    }

    /*
     * The parent named name: the animal of the kind that has that name from the name database
     * (the latest seen, if its roster id changed). Failing that, the father is the only grown male
     * seen lately, the mother the only female whose pregnant flag went off shortly before the
     * young was first seen.
     */
    static Found parent(Rec young, String name, boolean male) {
	List<Rec> cands = new ArrayList<>();
	for(Rec r : recs().values()) {
	    if(r.kind.equals(young.kind) && !r.id.equals(young.id) && (r.flag("male") == male))
		cands.add(r);
	}
	if((name != null) && known(young.kind, name)) {
	    Rec best = null;
	    for(Rec r : cands) {
		if(r.name.equals(name) && ((best == null) || (r.last > best.last)))
		    best = r;
	    }
	    if(best != null)
		return(new Found(best, "name"));
	}
	List<Rec> back = new ArrayList<>();
	for(Rec r : cands) {
	    if(r.flag("young"))
		continue;
	    if(male ? (!r.flag("dead") && (young.first - r.last < ALIVE))
	       : ((r.birth > 0) && (r.birth >= young.first - BIRTHWIN) && (r.birth <= young.first + 60000)))
		back.add(r);
	}
	if(back.size() == 1)
	    return(new Found(back.get(0), male ? "only male" : "pregnant flag"));
	return(new Found(null, "unknown"));
    }

    private static String header() {
	List<String> h = new ArrayList<>(Arrays.asList("date", "kind"));
	for(String who : new String[] {"", "father ", "mother "}) {
	    h.add(who + "id");
	    h.add(who + "name");
	    if(!who.isEmpty())
		h.add(who + "found by");
	    for(String c : COLS)
		h.add(who + c);
	}
	return(String.join(",", h));
    }

    private static void cells(List<String> out, Rec r) {
	if(r == null) {
	    out.add(""); out.add("");
	    for(int i = 0; i < COLS.length; i++)
		out.add("");
	} else {
	    out.add(r.id); out.add(r.name);
	    out.addAll(Arrays.asList(r.v));
	}
    }

    /*
     * Logs a newborn with the parents named in its "Born to" line (father, mother; null if none).
     * Returns a short line saying how each parent was found.
     */
    public static synchronized String birth(Herds.Animal a, String father, String mother) {
	Rec y = recs().get(a.kind + " " + a.id);
	if(y == null)
	    return("not in the stats yet; left for the next run");
	String yn = nameof(a.kind, a.id);
	if(yn != null)
	    y.name = yn;
	Found f = parent(y, father, true), m = parent(y, mother, false);
	List<String> row = new ArrayList<>();
	row.add(new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date()));
	row.add(a.kind);
	cells(row, y);
	List<String> fc = new ArrayList<>(), mc = new ArrayList<>();
	cells(fc, f.rec);
	cells(mc, m.rec);
	if(f.rec == null)
	    fc.set(1, clean((father == null) ? "" : father));
	if(m.rec == null)
	    mc.set(1, clean((mother == null) ? "" : mother));
	fc.add(2, f.how);
	mc.add(2, m.how);
	row.addAll(fc);
	row.addAll(mc);
	List<String> lines = Store.read(BIRTHS);
	if(lines.isEmpty())
	    lines.add(header());
	lines.add(String.join(",", row));
	Store.write(BIRTHS, lines);
	return(String.format("father %s (%s), mother %s (%s)",
			     (f.rec == null) ? father : f.rec.name, f.how, (m.rec == null) ? mother : m.rec.name, m.how));
    }
}
