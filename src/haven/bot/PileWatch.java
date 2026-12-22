package haven.bot;

import haven.*;
import haven.sched.Json;
import java.util.*;

/*
 * What the stockpiles and barrels in the areas hold, for the phone app. Amounts come from their
 * windows when one is open; a pile whose look is learned (FullLooks) is told full or down to one
 * item without opening it. File piles.txt: place|object TAB json {area, n, cap, item, name, look, at}.
 * n is -1 while the amount isn't known; at is when n was last seen to be so.
 */
public class PileWatch {
    public static final String FILE = "piles.txt";
    private static final double SURVEY = 5, NEAR = 15;

    private static double t = 0, winat = 0, at = 0;

    /* An open pile or barrel window: whose it is, and what it said when last looked at. */
    private static class Open {
	String key, area = "";
	long gob;
	Map<String, Object> rec = null;
    }
    private static final Map<Window, Open> open = new IdentityHashMap<>();
    /* Changes to save (null: the pile is gone). */
    private static final Map<String, Map<String, Object>> todo = new LinkedHashMap<>();
    /* Surveys in a row in which a recorded pile nearby wasn't there. */
    private static final Map<String, Integer> missing = new HashMap<>();

    static void tick(BotManager m, double dt) {
	t += dt;
	try {
	    if(t - winat >= 0.2) {
		winat = t;
		windows(m);
	    }
	    if(t - at >= SURVEY) {
		at = t;
		survey(m);
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	    /* Never let bookkeeping break the game. */
	}
    }

    private static boolean pile(String res) {return((res != null) && res.contains("stockpile"));}
    private static boolean barrel(String res) {return((res != null) && res.startsWith(GameFacts.s("obj.barrel")));}

    private static String key(BotManager m, Gob g, String res) {return(m.lc.loc(g.rc).encode() + "|" + res);}

    private static Map<String, Object> rec(String area, double n, double cap, String item, String name, Gob g) {
	Map<String, Object> r = new LinkedHashMap<>();
	r.put("area", area);
	r.put("n", n);
	r.put("cap", cap);
	r.put("item", item);
	r.put("name", name);
	r.put("look", (double)BotContext.marker(g));
	r.put("at", (double)System.currentTimeMillis());
	return(r);
    }

    private static void windows(BotManager m) {
	Set<Window> now = Collections.newSetFromMap(new IdentityHashMap<>());
	for(Window w : m.gui.children(Window.class)) {
	    if(!w.visible())
		continue;
	    ISBox box = null;
	    for(ISBox b : w.children(ISBox.class))
		box = b;
	    boolean isbarrel = GameFacts.s("win.barrel").equals(w.cap);
	    if((box == null) && !isbarrel)
		continue;
	    now.add(w);
	    Open o = open.get(w);
	    if(o == null) {
		o = new Open();
		Gob g = Ledger.clickedgob(m);
		String res = (g == null) ? null : BotContext.resname(g);
		if((box != null) ? pile(res) : barrel(res)) {
		    o.key = key(m, g, res);
		    o.gob = g.id;
		    o.area = Ledger.areaof(m, g);
		}
		open.put(w, o);
	    }
	    Gob g = (o.key == null) ? null : m.gui.ui.sess.glob.oc.getgob(o.gob);
	    if((g == null) || o.area.isEmpty())
		continue;
	    Map<String, Object> r = (box != null) ? readpile(o.area, g, box) : readbarrel(o.area, g, w);
	    if(r != null)
		o.rec = r;
	}
	for(Iterator<Map.Entry<Window, Open>> i = open.entrySet().iterator(); i.hasNext();) {
	    Map.Entry<Window, Open> e = i.next();
	    if(now.contains(e.getKey()))
		continue;
	    i.remove();
	    if(e.getValue().rec != null)
		todo.put(e.getValue().key, e.getValue().rec);
	}
    }

    private static Map<String, Object> readpile(String area, Gob g, ISBox box) {
	if(box.count < 0)
	    return(null);
	String item = "", name = "";
	try {
	    Resource r = box.itemres().get();
	    item = r.name;
	    Resource.Tooltip tt = r.layer(Resource.tooltip);
	    if((tt != null) && (tt.t != null))
		name = tt.t;
	} catch(Loading l) {
	    return(null);
	}
	return(rec(area, box.count, box.capacity, item, name, g));
    }

    /* A barrel's window says "3730 seeds of Wheat" or "80 l of Water". */
    private static Map<String, Object> readbarrel(String area, Gob g, Window w) {
	for(String s : LookWatch.texts(w)) {
	    double n = Swill.number(s);
	    if((n >= 0) && s.contains(" of "))
		return(rec(area, n, -1, or(Barrels.contents(g)), s.trim(), g));
	}
	return(null);
    }

    private static String or(String s) {return((s == null) ? "" : s);}

    /* Every pile and barrel in sight that stands in an area. */
    private static void survey(BotManager m) {
	Gob pl = m.gui.map.player();
	if(pl == null)
	    return;
	Map<String, Map<String, Object>> had = all();
	List<Gob> gobs = new ArrayList<>();
	OCache oc = m.gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob g : oc)
		gobs.add(g);
	}
	Map<String, haven.Area> areas = Ledger.tiles(m);
	Set<String> here = new HashSet<>();
	for(Gob g : gobs) {
	    String res = BotContext.resname(g);
	    if(!(pile(res) || barrel(res)) || (g.getattr(Following.class) != null))
		continue;
	    String key;
	    try {
		key = key(m, g, res);
	    } catch(Loading l) {
		continue;
	    }
	    boolean b = barrel(res);
	    if(b && !Barrels.loaded(g)) {
		here.add(key);
		continue;
	    }
	    if(b && !Barrels.filled(g))
		continue;	/* Empty: not kept. */
	    here.add(key);
	    if(todo.containsKey(key))
		continue;
	    Map<String, Object> was = had.get(key);
	    String area = Ledger.areaof(areas, g);
	    if(area.isEmpty()) {
		if(was != null)
		    todo.put(key, null);
		continue;
	    }
	    Map<String, Object> r = b ? lookbarrel(g, area, was) : lookpile(g, res, area, was);
	    if((was == null) || !same(was, r) || (num(r.get("at")) - num(was.get("at")) > Ledger.FRESH))
		todo.put(key, r);
	}
	/* Recorded ones that should be in sight and aren't: used up or moved away. */
	for(String key : had.keySet()) {
	    if(here.contains(key)) {
		missing.remove(key);
		continue;
	    }
	    Locator.Loc l = Locator.Loc.decode(key.substring(0, key.indexOf('|')));
	    MCache.Grid own = m.lc.map().findgrid(l.grid);
	    Coord2d c = (own == null) ? null : m.lc.resolve(l);
	    if((c == null) || (c.dist(pl.rc) > NEAR * MCache.tilesz.x)) {
		missing.remove(key);
	    } else if(missing.merge(key, 1, Integer::sum) >= 3) {
		missing.remove(key);
		todo.put(key, null);
	    }
	}
	flush();
    }

    private static Map<String, Object> lookpile(Gob g, String res, String area, Map<String, Object> was) {
	double cap = FullLooks.cap(res), n = -1;
	boolean kept = false;
	String item = "", name = "";
	if(was != null) {
	    item = Json.str(was.get("item"));
	    name = Json.str(was.get("name"));
	    if(cap <= 0)
		cap = num(was.get("cap"));
	    /* Looks as it did when it was read. */
	    if(num(was.get("look")) == BotContext.marker(g)) {
		n = num(was.get("n"));
		kept = (n >= 0);
	    }
	}
	if(FullLooks.looksfull(g) && (cap > 0)) {
	    n = cap;
	    kept = false;
	} else if(FullLooks.looksempty(g)) {
	    n = 1;
	    kept = false;
	}
	Map<String, Object> r = rec(area, n, cap, or(item), or(name), g);
	if(kept)
	    r.put("at", was.get("at"));
	return(r);
    }

    private static Map<String, Object> lookbarrel(Gob g, String area, Map<String, Object> was) {
	String in = or(Barrels.contents(g));
	boolean same = (was != null) && in.equals(Json.str(was.get("item")));
	Map<String, Object> r = rec(area, same ? num(was.get("n")) : -1, -1, in, same ? or(Json.str(was.get("name"))) : "", g);
	if(same && (num(was.get("n")) >= 0))
	    r.put("at", was.get("at"));
	return(r);
    }

    static double num(Object v) {return((v instanceof Double) ? (Double)v : -1);}

    private static boolean same(Map<String, Object> a, Map<String, Object> b) {
	Map<String, Object> x = new LinkedHashMap<>(a), y = new LinkedHashMap<>(b);
	x.remove("at");
	y.remove("at");
	return(x.equals(y));
    }

    /* Saves what changed onto the file as it is now (another client may have written it). */
    private static void flush() {
	if(todo.isEmpty())
	    return;
	Map<String, String> f = Ledger.load(FILE);
	for(Map.Entry<String, Map<String, Object>> e : todo.entrySet()) {
	    if(e.getValue() == null)
		f.remove(e.getKey());
	    else
		f.put(e.getKey(), Json.write(e.getValue()));
	}
	todo.clear();
	Ledger.save(FILE, f);
    }

    /* Every recorded pile and barrel by place and object. */
    public static Map<String, Map<String, Object>> all() {
	Map<String, Map<String, Object>> ret = new LinkedHashMap<>();
	for(Map.Entry<String, String> e : Ledger.load(FILE).entrySet())
	    ret.put(e.getKey(), Json.obj(Json.parse(e.getValue())));
	return(ret);
    }
}
