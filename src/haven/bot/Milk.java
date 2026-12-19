package haven.bot;

import haven.*;
import java.util.*;

/*
 * The milk kept in the Drinking hub areas (barrels and cisterns), read from
 * their windows. Each reading goes to hist-milk.txt (time, litres in all hubs,
 * containers, hub names, details) for !milk and the milk chart. Order runs get
 * a setpoint (mario.milkmin): below it they don't start, and stop after a refill.
 */
public class Milk {
    public static final String HIST = "hist-milk.txt";
    /* Litres order runs need in the Drinking hubs (0: no check). */
    public static final int min = parse(Utils.getprop("mario.milkmin", "0"));
    /* The last reading was below the setpoint. */
    public static volatile boolean low = false;

    private static int parse(String s) {
	try {
	    return(Math.max(0, Integer.parseInt(s.trim())));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    public static class Src {
	public final Gob g;
	public final boolean cistern;
	public final double l;
	/* Which milk (Milk, Cowsmilk, Sheepsmilk, Goatsmilk...), from the window text; "" if not shown. */
	public final String kind;
	Src(Gob g, boolean cistern, double l, String kind) {this.g = g; this.cistern = cistern; this.l = l; this.kind = kind;}
	public String toString() {return(String.format("%s %.0f l%s", cistern ? "cistern" : "barrel", l, kind.isEmpty() ? "" : (" " + kind)));}
    }

    /* The last reading of each hub, by area name: litres, container count, and its containers as text. */
    private static final Map<String, Double> lastl = new HashMap<>();
    private static final Map<String, Integer> lastn = new HashMap<>();
    private static final Map<String, String> lastd = new HashMap<>();

    /* Walks to hub and reads every barrel and cistern of milk there. */
    public static List<Src> read(BotContext ctx, Areas.Area hub) {
	Area tiles = ctx.arrive(hub);
	/*
	 * Just arrived, a barrel's contents overlay can be there before its look has loaded, and the barrel
	 * would read as empty: wait until every overlay on the hub's barrels has loaded (5 s at most).
	 */
	ctx.waitfor(() -> Barrels.inarea(ctx, tiles).stream().allMatch(Barrels::loaded), 5000);
	List<Src> ret = read0(ctx, hub, tiles);
	List<String> d = new ArrayList<>();
	for(Src s : ret)
	    d.add(s.toString());
	ctx.log("Milk: %s holds %.0f l (%s)", hub.name, total(ret), d.isEmpty() ? "no milk" : String.join(", ", d));
	record(ctx, hub, total(ret), ret.size(), String.join("; ", d));
	return(ret);
    }

    private static List<Src> read0(BotContext ctx, Areas.Area hub, Area tiles) {
	List<Src> ret = new ArrayList<>();
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.check();
	    if(!Barrels.filled(b) || !Needs.ismilk(Barrels.contents(b)))
		continue;
	    Window w = Swill.openwnd(ctx, b, GameFacts.s("win.barrel"));
	    if(w == null) {
		ctx.log("Milk: the barrel at %s didn't open; not counted", b.rc);
		continue;
	    }
	    List<String> btx = ctx.texts(w);
	    double l = Swill.readcistern(btx)[0];
	    ret.add(new Src(b, false, l, kind(btx)));
	    ctx.closewait(w);
	}
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Swill.CISTERN)))) {
	    ctx.check();
	    Window w = Swill.openwnd(ctx, c, Swill.CISTERNWND);
	    if(w == null) {
		ctx.log("Milk: the cistern at %s didn't open; not counted", c.rc);
		continue;
	    }
	    List<String> tx = ctx.texts(w);
	    boolean milk = false;
	    for(String t : tx)
		milk |= Needs.ismilk(t);
	    if(milk)
		ret.add(new Src(c, true, Swill.readcistern(tx)[0], kind(tx)));
	    ctx.closewait(w);
	}
	return(ret);
    }

    /*
     * Keeps the hub's reading and writes the total of all hubs to the history.
     * The setpoint is checked only once every hub has a reading.
     */
    private static void record(BotContext ctx, Areas.Area hub, double l, int n, String d) {
	List<Areas.Area> hubs = Needs.hubs(ctx);
	double total = 0;
	int count = 0;
	boolean all = true;
	List<String> names = new ArrayList<>(), det = new ArrayList<>();
	synchronized(lastl) {
	    lastl.put(hub.name, l);
	    lastn.put(hub.name, n);
	    lastd.put(hub.name, d);
	    for(Areas.Area a : hubs) {
		Double v = lastl.get(a.name);
		if(v == null) {
		    all = false;
		    continue;
		}
		total += Math.max(0, v);
		count += lastn.get(a.name);
		names.add(a.name);
		String ad = lastd.get(a.name);
		if(!ad.isEmpty())
		    det.add((hubs.size() > 1) ? (a.name + ": " + ad) : ad);
	    }
	}
	History.add(HIST, History.num(total), Integer.toString(count), String.join(", ", names), String.join("; ", det));
	if(!all)
	    return;
	boolean was = low;
	low = (min > 0) && (total < min);
	if(low && !was)
	    Notify.alert("milklow", "The Drinking hubs hold %.0f l of milk, below the %d l orders need: orders wait until they are topped up", total, min);
    }

    /*
     * The milk left in every Drinking hub by its last reading, for the post after a refill:
     * {total line, one line per hub}. Hubs not in fresh are marked as an earlier reading.
     */
    public static List<String> left(List<Areas.Area> hubs, Collection<String> fresh) {
	List<String> per = new ArrayList<>();
	double total = 0;
	boolean all = true;
	synchronized(lastl) {
	    for(Areas.Area a : hubs) {
		Double v = lastl.get(a.name);
		if(v == null) {
		    all = false;
		    per.add(String.format("%s: not read", a.name));
		    continue;
		}
		total += Math.max(0, v);
		String d = lastd.get(a.name);
		per.add(String.format(Locale.ROOT, "%s: %.0f l%s%s", a.name, Math.max(0, v),
				      d.isEmpty() ? "" : (" (" + d + ")"),
				      fresh.contains(a.name) ? "" : " · earlier reading"));
	    }
	}
	List<String> ret = new ArrayList<>();
	ret.add(String.format(Locale.ROOT, "%.0f l of milk left in the Drinking hub%s%s", total, (hubs.size() == 1) ? "" : "s", all ? "" : " (not every hub read)"));
	if(hubs.size() > 1)
	    ret.addAll(per);
	else if(!per.isEmpty() && !per.get(0).endsWith("not read")) {
	    String d = lastd.getOrDefault(hubs.get(0).name, "");
	    if(!d.isEmpty())
		ret.add(d);
	}
	return(ret);
    }

    /*
     * The change in the Drinking hubs over the last 24 hours: the newest reading against the
     * last one at least 24 hours older (the oldest kept if none is). Null with no older reading.
     */
    public static String day() {
	List<String[]> recs = History.read(HIST);
	if(recs.size() < 2)
	    return(null);
	String[] now = recs.get(recs.size() - 1);
	long tn = History.parselong(now[0]);
	String[] then = recs.get(0);
	for(String[] r : recs) {
	    if(History.parselong(r[0]) <= tn - 24 * 3600 * 1000L)
		then = r;
	}
	double a = History.d(then, 1), b = History.d(now, 1);
	if(Double.isNaN(a) || Double.isNaN(b))
	    return(null);
	double h = (tn - History.parselong(then[0])) / 3600000.0;
	double d = b - a;
	String ch = (Math.abs(d) < 0.5) ? "no change" : String.format(Locale.ROOT, "%s%.0f l", (d > 0) ? "+" : "−", Math.abs(d));
	if(h >= 23.5)
	    return(String.format(Locale.ROOT, "Last 24 hours: %s (%.0f l then)", ch, a));
	return(String.format(Locale.ROOT, "Since the first reading %.0f hours ago: %s (%.0f l then)", h, ch, a));
    }

    /*
     * Milk kept outside the Drinking hubs: the last reading of each Milk source cistern, in
     * milk-stores.txt (area, cistern id, kind, litres, time, "~" when estimated). Written whenever
     * a bot reads those cisterns (milking, hub top-ups); the refill post and !milk show it.
     */
    public static final String STORES = "milk-stores.txt";

    private static synchronized void storeput(String area, boolean whole, List<String[]> recs) {
	try {
	    List<String> out = new ArrayList<>();
	    Set<String> ids = new HashSet<>();
	    for(String[] r : recs)
		ids.add(r[0]);
	    for(String ln : Store.read(STORES)) {
		String[] p = ln.split("\t", -1);
		if((p.length >= 6) && p[0].equals(area) && (whole || ids.contains(p[1])))
		    continue;
		out.add(ln);
	    }
	    String now = Long.toString(System.currentTimeMillis());
	    for(String[] r : recs)
		out.add(String.join("\t", area.replace('\t', ' '), r[0], r[1], r[2], now, r[3]));
	    Store.write(STORES, out);
	} catch(RuntimeException e) {
	    /* A missing reading is better than a bot failing over it. */
	}
    }

    /* Every cistern of a Milk source area just read: {id, kind, litres} each; the area's old records go. */
    public static void storedarea(String area, List<Object[]> cisterns) {
	List<String[]> recs = new ArrayList<>();
	for(Object[] c : cisterns)
	    recs.add(new String[] {c[0].toString(), (String)c[1], History.num((Double)c[2]), ""});
	storeput(area, true, recs);
    }

    /* One Milk source cistern read again (est: worked out, not read from its window). Kind "" keeps the old one. */
    public static void stored(String area, long id, String kind, double l, boolean est) {
	if(kind.isEmpty()) {
	    for(String[] r : stores()) {
		if(r[0].equals(area) && r[1].equals(Long.toString(id)))
		    kind = r[2];
	    }
	}
	List<String[]> recs = new ArrayList<>();
	recs.add(new String[] {Long.toString(id), kind, History.num(Math.max(0, l)), est ? "~" : ""});
	storeput(area, false, recs);
    }

    /* The records: {area, id, kind, litres, time, est}. */
    public static List<String[]> stores() {
	List<String[]> ret = new ArrayList<>();
	for(String ln : Store.read(STORES)) {
	    String[] p = ln.split("\t", -1);
	    if(p.length >= 6)
		ret.add(p);
	}
	return(ret);
    }

    /*
     * Lines for the milk stored outside the hubs, one per kind: litres, cisterns, and when read
     * (the oldest reading counted). areas: the Milk source areas to count, null for every one recorded.
     */
    public static List<String> storelines(Collection<String> areas) {
	Map<String, double[]> per = new TreeMap<>();
	Map<String, Long> oldest = new HashMap<>();
	Map<String, Boolean> est = new HashMap<>();
	for(String[] r : stores()) {
	    if((areas != null) && !areas.contains(r[0]))
		continue;
	    double l;
	    try {
		l = Double.parseDouble(r[3]);
	    } catch(NumberFormatException e) {
		continue;
	    }
	    if(l < 0.5)
		continue;
	    String k = r[2].isEmpty() ? "Milk (kind not shown)" : r[2];
	    double[] v = per.computeIfAbsent(k, x -> new double[2]);
	    v[0] += l;
	    v[1]++;
	    long t = History.parselong(r[4]);
	    oldest.merge(k, t, Math::min);
	    if(r[5].equals("~"))
		est.put(k, true);
	}
	List<String> ret = new ArrayList<>();
	if(per.isEmpty()) {
	    ret.add("Stored outside the hubs: no milk recorded in the Milk source cisterns");
	    return(ret);
	}
	ret.add("Stored outside the hubs:");
	java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE HH:mm", Locale.ENGLISH);
	for(Map.Entry<String, double[]> e : per.entrySet()) {
	    double[] v = e.getValue();
	    ret.add(String.format(Locale.ROOT, "• %s: %s%.0f l in %d cistern%s (read %s)", e.getKey(), est.containsKey(e.getKey()) ? "about " : "",
				  v[0], (int)v[1], (v[1] == 1) ? "" : "s", f.format(new Date(oldest.get(e.getKey())))));
	}
	return(ret);
    }

    /* The kind of milk a window names ("300 l of Cowsmilk" -> Cowsmilk), "" if none. */
    public static String kind(List<String> tx) {
	for(String t : tx) {
	    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\bof\\s+(\\S*milk\\S*)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(t);
	    if(m.find())
		return(m.group(1));
	}
	return("");
    }

    public static double total(List<Src> s) {
	double t = 0;
	for(Src x : s)
	    t += Math.max(0, x.l);
	return(t);
    }

    /*
     * Order runs with a setpoint: reads the milk in every Drinking hub first.
     * Null if the run may go on, else why not (milk below the setpoint, or no hub).
     */
    public static String ordercheck(BotContext ctx) {
	if(AutoRun.order.isEmpty() || (min <= 0))
	    return(null);
	List<Areas.Area> hubs = Needs.hubs(ctx);
	if(hubs.isEmpty())
	    return("no area has the Drinking hub role, so the milk can't be checked (orders need " + min + " l)");
	ctx.note("Checking the milk before the order");
	double t = 0;
	for(Areas.Area hub : hubs) {
	    try {
		t += total(read(ctx, hub));
	    } catch(RuntimeException e) {
		if(e instanceof BotContext.Stopped)
		    throw(e);
		return("couldn't get to the Drinking hub " + hub.name + " to check the milk (" + e.getMessage()
		       + "); record a route there with Record a route in the Waypoints window (bot menu)");
	    }
	}
	if(t < min)
	    return(String.format("milk is low: %.0f l in the Drinking hubs, orders need %d l", t, min));
	return(null);
    }
}
