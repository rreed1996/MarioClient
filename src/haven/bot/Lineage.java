package haven.bot;

import java.text.SimpleDateFormat;
import java.util.*;

/*
 * Herd lineage: each animal's last roster stats, unique animal names, and a log of every newborn
 * with its parents' stats.
 * herdstats.txt, one animal per line, tab separated: kind, id, name, first seen, last seen,
 *   last birth (when its pregnant flag went off, 0 if never), then the values in COLS order.
 * herdbirths.txt, comma separated with a header line: date, kind, the young, its father, its mother.
 */
public class Lineage {
    public static final String STATS = "herdstats.txt", BIRTHS = "herdbirths.txt";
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

    /* The unique name for animal id: the end of its id, longer when another known animal's id ends the same. */
    public static synchronized String uname(Object id) {
	String s = id.toString();
	for(int n = Math.min(6, s.length()); n < s.length(); n++) {
	    String c = s.substring(s.length() - n);
	    boolean shared = false;
	    for(Rec r : recs().values()) {
		if(!r.id.equals(s) && r.id.endsWith(c)) {
		    shared = true;
		    break;
		}
	    }
	    if(!shared)
		return(c);
	}
	return(s);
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
     * The parent named name: the one known animal with that name, or whose id ends in it.
     * Failing that, the father is the only grown male seen lately, the mother the only female
     * whose pregnant flag went off shortly before the young was first seen.
     */
    static Found parent(Rec young, String name, boolean male) {
	List<Rec> cands = new ArrayList<>();
	for(Rec r : recs().values()) {
	    if(r.kind.equals(young.kind) && !r.id.equals(young.id) && (r.flag("male") == male))
		cands.add(r);
	}
	if((name != null) && !name.isEmpty() && !GameFacts.list("herd.defnames").contains(name)) {
	    List<Rec> byname = new ArrayList<>(), byid = new ArrayList<>();
	    for(Rec r : cands) {
		if(r.name.equals(name))
		    byname.add(r);
		if((name.length() >= 6) && r.id.endsWith(name))
		    byid.add(r);
	    }
	    if(byid.size() == 1)
		return(new Found(byid.get(0), "id"));
	    if(byname.size() == 1)
		return(new Found(byname.get(0), "name"));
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
