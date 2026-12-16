package haven.bot;

import haven.*;
import haven.sched.Json;
import java.util.*;

/*
 * Barter stand offers recorded by the market bot. File market.txt, one stand a line:
 *   MARKET|LOC<TAB>JSON
 * JSON: market, loc, read (ms), unreachable (bool), slots: [{name, res, q, left, lines, stats, price, pres, pmint,
 * pnum, pq, soldout, instock (ms last seen with some left)}]. Synced like the shared setup.
 */
public class Market {
    public static final String FILE = "market.txt";

    public static String key(String market, String loc) {return(market + "|" + loc);}

    /* Every stand: key -> its record. */
    public static synchronized LinkedHashMap<String, Map<String, Object>> all() {
	LinkedHashMap<String, Map<String, Object>> ret = new LinkedHashMap<>();
	for(String ln : Store.read(FILE)) {
	    int t = ln.indexOf('\t');
	    if(t <= 0)
		continue;
	    try {
		ret.put(ln.substring(0, t), Json.obj(Json.parse(ln.substring(t + 1))));
	    } catch(RuntimeException e) {
	    }
	}
	return(ret);
    }

    /* Saves a stand, and sends it to the website when one is set up. */
    public static void put(String key, Map<String, Object> rec) {
	synchronized(Market.class) {
	    LinkedHashMap<String, Map<String, Object>> m = all();
	    m.put(key, rec);
	    write(m);
	}
	MarketSite.put(key, rec);
    }

    public static void remove(String key) {
	boolean had;
	synchronized(Market.class) {
	    LinkedHashMap<String, Map<String, Object>> m = all();
	    had = (m.remove(key) != null);
	    if(had)
		write(m);
	}
	MarketSite.remove(key);
    }

    private static void write(LinkedHashMap<String, Map<String, Object>> m) {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Map<String, Object>> e : m.entrySet())
	    out.add(e.getKey() + "\t" + Json.write(e.getValue()));
	Store.write(FILE, out);
    }

    /* Reading a stand's window */

    /* A slot widget's field, or null. */
    private static Object field(Object o, String name) {
	for(Class<?> cl = o.getClass(); (cl != null) && (cl != Widget.class); cl = cl.getSuperclass()) {
	    try {
		java.lang.reflect.Field f = cl.getDeclaredField(name);
		f.setAccessible(true);
		return(f.get(o));
	    } catch(NoSuchFieldException e) {
	    } catch(Exception e) {
		return(null);
	    }
	}
	return(null);
    }

    /* The resource name behind a field's value (Indir, ResData, Resource, ItemSpec), or null. */
    static String resof(Object o) {
	try {
	    if(o instanceof Resource)
		return(((Resource)o).name);
	    if(o instanceof Indir) {
		Object x = ((Indir<?>)o).get();
		return((x instanceof Resource) ? ((Resource)x).name : null);
	    }
	    if(o instanceof ResData)
		return(resof(((ResData)o).res));
	    if(o instanceof ItemSpec)
		return(resof(((ItemSpec)o).res));
	} catch(Loading l) {
	    throw(l);
	} catch(RuntimeException e) {
	}
	return(null);
    }

    public static int num(Object o) {
	if(o instanceof Number)
	    return(((Number)o).intValue());
	String s = (o instanceof Text) ? ((Text)o).text : (o == null) ? "" : o.toString();
	java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?[0-9]+").matcher(s);
	return(m.find() ? Integer.parseInt(m.group()) : -1);
    }

    /* Raw item info entries with each entry's resource by name, and attribute changes as "name value" pairs. */
    static List<String> rawlines(Session sess, Object[] raw, List<String> written) {
	List<String> ret = new ArrayList<>();
	if(raw == null)
	    return(ret);
	for(Object o : raw) {
	    if(!(o instanceof Object[]) || (((Object[])o).length == 0))
		continue;
	    Object[] e = (Object[])o;
	    String r = (e[0] instanceof Integer) ? resname(sess, (Integer)e[0]) : String.valueOf(e[0]);
	    List<String> parts = new ArrayList<>();
	    parts.add(r);
	    boolean attr = r.endsWith(GameFacts.s("info.attrmod"));
	    for(int i = 1; i < e.length; i++) {
		if(attr && (i % 2 == 1) && (e[i] instanceof Integer)) {
		    String an = resname(sess, (Integer)e[i]);
		    parts.add(an.substring(an.lastIndexOf('/') + 1));
		} else {
		    parts.add(String.valueOf((e[i] instanceof Object[]) ? Arrays.deepToString((Object[])e[i]) : e[i]));
		}
	    }
	    /* The seller's written lines: a present's label, a bill's line. */
	    for(String w : GameFacts.list("info.written")) {
		if(r.endsWith(w) && (e.length > 1) && (e[1] instanceof String))
		    written.add((String)e[1]);
	    }
	    ret.add(String.join(" ", parts));
	}
	return(ret);
    }

    private static String resname(Session sess, int id) {
	try {
	    return(sess.getres(id).get().name);
	} catch(RuntimeException e) {
	    return(Integer.toString(id));
	}
    }

    /* Names shown for items: gametime is called "Token" by players (fact market.names, RES=NAME). */
    public static String shown(String res, String name) {
	for(String p : GameFacts.list("market.names")) {
	    int i = p.indexOf('=');
	    if((i > 0) && res.endsWith(p.substring(0, i).trim()))
		return(p.substring(i + 1).trim());
	}
	return(name);
    }

    /*
     * Has the stand sent everything: each filled slot's item with its name as the slot shows it, and each
     * price with its name built? Read only then, so no offer is saved half known.
     */
    public static boolean ready(Window w) {
	String sb = GameFacts.s("widget.shopbox");
	List<Widget> boxes = new ArrayList<>();
	for(Widget c = w.child; c != null; c = c.next)
	    collect(c, sb, boxes);
	if(boxes.isEmpty())
	    return(false);
	try {
	    for(Widget b : boxes) {
		String res = resof(field(b, "res"));
		if(res != null) {
		    Object ci = field(b, "cinfo");
		    boolean named = false;
		    if(ci instanceof List) {
			for(Object x : (List<?>)ci)
			    named |= (x instanceof ItemInfo.Name);
		    }
		    if(!named)
			return(false);
		    itemname(res);
		}
		Object price = field(b, "price");
		if(price instanceof ItemSpec) {
		    boolean pn = false;
		    for(ItemInfo inf : ((ItemSpec)price).info())
			pn |= (inf instanceof ItemInfo.Name);
		    if(!pn)
			return(false);
		}
	    }
	} catch(Loading l) {
	    return(false);
	} catch(RuntimeException e) {
	    return(false);
	}
	return(true);
    }

    /* A barter stand window's slots as records; throws Loading while something loads. */
    public static List<Map<String, Object>> slots(Window w, Session sess) {
	List<Map<String, Object>> ret = new ArrayList<>();
	String sb = GameFacts.s("widget.shopbox");
	List<Widget> boxes = new ArrayList<>();
	for(Widget c = w.child; c != null; c = c.next)
	    collect(c, sb, boxes);
	for(Widget b : boxes) {
	    Map<String, Object> s = new LinkedHashMap<>();
	    String res = resof(field(b, "res"));
	    int left = num(field(b, "num"));
	    Object price = field(b, "price");
	    s.put("left", left);
	    if(res != null) {
		List<String> names = new ArrayList<>();
		Object ci = field(b, "cinfo");
		if(ci instanceof List) {
		    for(Object x : (List<?>)ci) {
			if(x instanceof ItemInfo.Name)
			    names.add(((ItemInfo.Name)x).str.text);
		    }
		}
		List<String> written = new ArrayList<>();
		Object raw = field(b, "info");
		s.put("res", res);
		List<String> rl = rawlines(sess, (raw instanceof Object[]) ? (Object[])raw : null, written);
		/* The name: as the slot shows it, else the item's own name from its resource (the slot's may still be building). */
		String nm = names.isEmpty() ? itemname(res) : names.get(0);
		s.put("name", shown(res, nm));
		/* The quality straight from what the game sent (ui/tt/q/quality N), else as the slot shows it. */
		double q = -1;
		for(String l : rl) {
		    if(l.startsWith(GameFacts.s("info.qline") + " ")) {
			try {
			    q = Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
			} catch(NumberFormatException e) {
			}
		    }
		}
		if(q < 0) {
		    for(List<ItemInfo> inf : BotContext.infolists(b)) {
			double x = Quality.find(inf);
			if(x >= 0)
			    q = x;
		    }
		}
		if(q >= 0)
		    s.put("q", q);
		s.put("stats", rl);
		s.put("lines", written);
	    }
	    if(price instanceof ItemSpec) {
		ItemSpec sp = (ItemSpec)price;
		String pres = resof(sp);
		String pname = null;
		for(ItemInfo inf : sp.info()) {
		    if(inf instanceof ItemInfo.Name)
			pname = ((ItemInfo.Name)inf).str.text;
		}
		List<String> pw = new ArrayList<>();
		List<String> praw = rawlines(sess, sp.info, pw);
		String mint = null;
		for(String l : praw) {
		    if(l.startsWith(GameFacts.s("info.coin") + " "))
			mint = l.substring(l.indexOf(' ') + 1);
		}
		s.put("pres", pres);
		s.put("price", shown(pres, (pname != null) ? pname : pres.substring(pres.lastIndexOf('/') + 1)));
		if(mint != null)
		    s.put("pmint", mint);
		s.put("pnum", num(field(b, "pnum")));
		s.put("pq", num(field(b, "pq")));
	    }
	    s.put("soldout", (left == 0) && (price != null));
	    ret.add(s);
	}
	return(ret);
    }

    /* An item's name from its resource's tooltip ("Stone Axe"); waits for the resource. */
    static String itemname(String res) {
	Resource r = Resource.remote().load(res).get();
	Resource.Tooltip tt = r.layer(Resource.tooltip);
	return((tt != null) ? tt.t : res.substring(res.lastIndexOf('/') + 1));
    }

    private static void collect(Widget c, String cls, List<Widget> into) {
	if(c.getClass().getName().endsWith(cls))
	    into.add(c);
	for(Widget x = c.child; x != null; x = x.next)
	    collect(x, cls, into);
    }

    /* One line per offer, for a summary or !market: "36 seeds of Turnip q454 - 12 left - 10 Gold Coins (Leaf)". */
    public static String offer(Map<String, Object> s) {
	StringBuilder b = new StringBuilder();
	b.append(Json.str(s.get("name")));
	Object q = s.get("q");
	if(q instanceof Number)
	    b.append(String.format(Locale.ROOT, " q%.0f", ((Number)q).doubleValue()));
	List<?> lines = (s.get("lines") instanceof List) ? (List<?>)s.get("lines") : Collections.emptyList();
	for(Object l : lines) {
	    if(!String.valueOf(l).equals(s.get("name")))
		b.append(" \"").append(l).append('"');
	}
	b.append(Boolean.TRUE.equals(s.get("soldout")) ? " - sold out" : (" - " + num(s.get("left")) + " left"));
	if(s.get("price") != null) {
	    b.append(" - ").append(num(s.get("pnum"))).append(' ').append(s.get("price"));
	    if(s.get("pmint") != null)
		b.append(" (").append(s.get("pmint")).append(')');
	    int pq = num(s.get("pq"));
	    if(pq > 0)
		b.append(" q").append(pq).append('+');
	}
	return(b.toString());
    }
}
