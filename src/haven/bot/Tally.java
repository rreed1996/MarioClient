package haven.bot;

import haven.*;
import java.util.*;

/*
 * Counts the items a job sends to swill or the Dumping zone, by kind, with
 * their lowest and highest quality. Counts only between start() and stop().
 */
public class Tally {
    public static final String SWILL = "Items taken to swill", DUMP = "Items taken to the dump", FIELD = "Left on the field";

    private static class Kind {
	String name;
	int n;
	double lo = Double.MAX_VALUE, hi = -1;
    }

    /* One inventory square read ahead: each item inside a stack, or the item with its amount. */
    public static class Rec {
	final String res, name;
	final double q;
	final int n;
	Rec(String res, String name, double q, int n) {this.res = res; this.name = name; this.q = q; this.n = n;}
    }

    private static Map<String, Map<String, Kind>> by = null;

    /*
     * Farm runs also count what is stored: the carried items are read on
     * arriving at a storage area and again on leaving it, and the
     * difference (by kind and quality) is what was put in or taken out
     * there. Per area name, kind, quality (x10) -> items.
     */
    private static volatile Map<String, Map<String, Net>> net = null;
    private static volatile Areas.Area visit = null;
    private static Map<String, Rec> vsnap = null;

    private static class Net {
	String name;
	final TreeMap<Long, Integer> byq = new TreeMap<>();
    }

    /* Starts a farm run's count, unless one is going (farmall's fields add to the outer run). True if this started it. */
    public static synchronized boolean startstore() {
	if(net != null)
	    return(false);
	by = new LinkedHashMap<>();
	net = new LinkedHashMap<>();
	visit = null;
	vsnap = null;
	return(true);
    }

    /* Ends a farm run's count. */
    public static synchronized void stopstore() {
	by = null;
	net = null;
	visit = null;
	vsnap = null;
    }

    /* Forgets what went to dest (extras dropped on the field and picked up again). */
    public static synchronized void forget(String dest) {
	if(by != null)
	    by.remove(dest);
    }

    private static boolean storing(Areas.Area a) {
	return(a.has(Areas.STORAGE, null) || a.has(Areas.BULKSEED, null) || a.has(Areas.EXCESS, null) || a.has(Areas.QSEEDS, null)
	       || a.has("overflow", null) || a.has("seed", null) || a.has("seedsort", null));
    }

    /* Arrived at an area: the last visit ends, and a storage area's begins. */
    public static void arrived(BotContext ctx, Areas.Area a) {
	if(net == null)
	    return;
	synchronized(Tally.class) {
	    leave(ctx);
	    if((net != null) && (a != null) && storing(a)) {
		visit = a;
		vsnap = carried(ctx);
	    }
	}
    }

    /* Work elsewhere begins (harvesting, planting, pouring, dropping): the storage visit ends. */
    public static void leave(BotContext ctx) {
	if((net == null) || (visit == null))
	    return;
	synchronized(Tally.class) {
	    if((net == null) || (visit == null))
		return;
	    Map<String, Rec> now;
	    try {
		now = carried(ctx);
	    } catch(RuntimeException e) {
		visit = null;
		return;
	    }
	    Set<String> keys = new LinkedHashSet<>(vsnap.keySet());
	    keys.addAll(now.keySet());
	    for(String k : keys) {
		Rec b = vsnap.get(k), n = now.get(k);
		int d = ((b == null) ? 0 : b.n) - ((n == null) ? 0 : n.n);
		if(d == 0)
		    continue;
		Rec r = (b != null) ? b : n;
		Net nt = net.computeIfAbsent(visit.name, x -> new LinkedHashMap<>()).computeIfAbsent(r.res, x -> new Net());
		nt.name = r.name;
		nt.byq.merge(Math.round(r.q * 10), d, Integer::sum);
	    }
	    visit = null;
	    vsnap = null;
	}
    }

    /* The carried items by kind and quality. */
    private static Map<String, Rec> carried(BotContext ctx) {
	Map<String, Rec> ret = new HashMap<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    for(Rec r : read(w)) {
		String k = r.res + "|" + Math.round(r.q * 10);
		Rec o = ret.get(k);
		ret.put(k, new Rec(r.res, r.name, r.q, r.n + ((o == null) ? 0 : o.n)));
	    }
	}
	return(ret);
    }

    /*
     * A farm run's lines for its post so far: "**Stored in X:** 120 turnip (q12–30)", then
     * taken from, swill, dump and left on the field. Empty when nothing moved.
     */
    public static List<String> postlines(BotContext ctx) {
	leave(ctx);
	List<String> ret = new ArrayList<>();
	synchronized(Tally.class) {
	    if(net != null) {
		for(boolean in : new boolean[] {true, false}) {
		    for(Map.Entry<String, Map<String, Net>> a : net.entrySet()) {
			List<String> items = new ArrayList<>();
			for(Net nt : a.getValue().values()) {
			    int n = 0;
			    long lo = Long.MAX_VALUE, hi = -1;
			    for(Map.Entry<Long, Integer> e : nt.byq.entrySet()) {
				int c = e.getValue();
				if(in ? (c <= 0) : (c >= 0))
				    continue;
				n += Math.abs(c);
				if(e.getKey() > 0) {
				    lo = Math.min(lo, e.getKey());
				    hi = Math.max(hi, e.getKey());
				}
			    }
			    if(n > 0)
				items.add(n + " " + nt.name + range(lo, hi));
			}
			if(!items.isEmpty())
			    ret.add("**" + (in ? "Stored in " : "Taken from ") + a.getKey() + ":** " + String.join(", ", items));
		    }
		}
	    }
	    if(by != null) {
		for(String dest : new String[] {SWILL, DUMP, FIELD}) {
		    Map<String, Kind> ks = by.get(dest);
		    if((ks == null) || ks.isEmpty())
			continue;
		    List<String> items = new ArrayList<>();
		    for(Kind k : ks.values())
			items.add(k.n + " " + k.name + ((k.hi < 0) ? "" : range(Math.round(k.lo * 10), Math.round(k.hi * 10))));
		    String head = dest.equals(SWILL) ? "Swilled" : dest.equals(DUMP) ? "Dropped in the Dumping zone" : "Left on the field";
		    ret.add("**" + head + ":** " + String.join(", ", items));
		}
	    }
	}
	return(ret);
    }

    /* " (q12–30)" from qualities x10; "" if unknown. */
    private static String range(long lo, long hi) {
	if(hi < 0)
	    return("");
	String l = String.format(Locale.ROOT, "%.0f", lo / 10.0), h = String.format(Locale.ROOT, "%.0f", hi / 10.0);
	return(" (q" + (l.equals(h) ? l : (l + "–" + h)) + ")");
    }

    public static synchronized void start() {
	by = new LinkedHashMap<>();
    }

    /* Ends the count and returns the summary lines, empty if nothing went. */
    public static synchronized List<String> stop() {
	List<String> ret = new ArrayList<>();
	if(by != null) {
	    for(Map.Entry<String, Map<String, Kind>> d : by.entrySet()) {
		ret.add(d.getKey() + ":");
		for(Kind k : d.getValue().values())
		    ret.add(String.format("  %d %s with a quality spread of %s", k.n, k.name,
					  (k.hi < 0) ? "unknown" : (qs(k.lo) + "-" + qs(k.hi))));
	    }
	}
	by = null;
	return(ret);
    }

    /* An item about to leave for dest. */
    public static synchronized void add(String dest, WItem w) {
	if(by == null)
	    return;
	for(Rec r : read(w))
	    add(dest, r);
    }

    /* The items as they are now, to compare with the inventory after they may have gone. */
    public static Map<WItem, List<Rec>> snap(List<WItem> ws) {
	Map<WItem, List<Rec>> ret = new LinkedHashMap<>();
	if(by == null)
	    return(ret);
	for(WItem w : ws)
	    ret.put(w, read(w));
	return(ret);
    }

    /*
     * Items of a snap missing from now went to dest. An item put back after
     * a failed attempt is a new widget, so a new one with the same contents
     * cancels one missing one.
     */
    public static synchronized void gone(String dest, Map<WItem, List<Rec>> snap, List<WItem> now) {
	if((by == null) || snap.isEmpty())
	    return;
	Map<String, Integer> back = new HashMap<>();
	for(WItem w : now) {
	    if(!snap.containsKey(w))
		back.merge(key(read(w)), 1, Integer::sum);
	}
	for(Map.Entry<WItem, List<Rec>> e : snap.entrySet()) {
	    if(now.contains(e.getKey()))
		continue;
	    String k = key(e.getValue());
	    if(back.getOrDefault(k, 0) > 0) {
		back.merge(k, -1, Integer::sum);
		continue;
	    }
	    for(Rec r : e.getValue())
		add(dest, r);
	}
    }

    private static List<Rec> read(WItem w) {
	List<Rec> ret = new ArrayList<>();
	Widget c = w.item.contents;
	if(c != null) {
	    for(Widget ch = c.child; ch != null; ch = ch.next) {
		if(ch instanceof GItem)
		    ret.add(read((GItem)ch, 1));
	    }
	}
	if(ret.isEmpty())
	    ret.add(read(w.item, Math.max(1, BotContext.units(w))));
	return(ret);
    }

    private static Rec read(GItem it, int n) {
	String res, name;
	try {
	    res = it.resource().name;
	    name = name(it, res);
	} catch(Loading l) {
	    res = name = "unknown item";
	}
	return(new Rec(res, name, Quality.of(it), n));
    }

    private static String key(List<Rec> rs) {
	StringBuilder b = new StringBuilder();
	for(Rec r : rs)
	    b.append(r.res).append('|').append(Math.round(r.q * 10)).append('|').append(r.n).append(';');
	return(b.toString());
    }

    private static void add(String dest, Rec r) {
	Kind k = by.computeIfAbsent(dest, d -> new LinkedHashMap<>()).computeIfAbsent(r.res, x -> new Kind());
	k.name = r.name;
	k.n += r.n;
	if(r.q > 0) {
	    k.lo = Math.min(k.lo, r.q);
	    k.hi = Math.max(k.hi, r.q);
	}
    }

    /* The tooltip name without a seed pile's amount, else the resource's last part. */
    private static String name(GItem it, String res) {
	ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, it.info());
	if((nm != null) && (nm.str != null) && (nm.str.text != null))
	    return(nm.str.text.replaceFirst("^[0-9]+ ", ""));
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    private static String qs(double q) {
	return(String.format("q%.0f", q));
    }
}
