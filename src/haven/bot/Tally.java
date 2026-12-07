package haven.bot;

import haven.*;
import java.util.*;

/*
 * Counts the items a job sends to swill or the Dumping zone, by kind, with
 * their lowest and highest quality. Counts only between start() and stop().
 */
public class Tally {
    public static final String SWILL = "Items taken to swill", DUMP = "Items taken to the dump";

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
