package haven.bot;

import haven.sched.Json;
import java.util.*;

/*
 * Every craft recipe a character could open, read from its craft window
 * (recipes.txt, a line per recipe: menu action, tab, json), and what in storage
 * fits each ingredient (recipefits.txt: ingredient resource, tab, its name, tab,
 * the kinds that fit, comma separated). recipeseen.txt remembers which
 * ingredients each kind in storage was already shown to. All three are written
 * by the Recipes job (scripts/RecipeBot).
 */
public class Recipes {
    public static final String FILE = "recipes.txt", FITS = "recipefits.txt", TESTED = "recipeseen.txt", LIQUIDS = "recipeliquids.txt";
    /* A fitting kind that is the contents of a barrel, not an item: "~Barley Flour". */
    public static final String LIQUID = "~";

    public static class Part {
	public final String res, name;
	public final int num;
	public final boolean opt;

	public Part(String res, String name, int num, boolean opt) {
	    this.res = res; this.name = name; this.num = num; this.opt = opt;
	}

	Map<String, Object> map() {
	    return(Json.map("res", res, "name", name, "n", (double)num, "opt", opt));
	}

	static Part parse(Object o) {
	    Map<String, Object> m = Json.obj(o);
	    return(new Part(str(m.get("res")), str(m.get("name")), (int)num(m.get("n")), Boolean.TRUE.equals(m.get("opt"))));
	}

	public String toString() {
	    return(((num > 1) ? (num + " ") : "") + name + (opt ? " (optional)" : ""));
	}
    }

    public static class Recipe {
	/* The menu action's last word ("breadub"): the recipe's key. */
	public final String id;
	public String name = "", menu = "", who = "";
	public String[] act = {};
	public final List<Part> in = new ArrayList<>(), out = new ArrayList<>();
	public final List<String> tools = new ArrayList<>(), qmod = new ArrayList<>();
	public long seen;

	public Recipe(String id) {this.id = id;}

	String json() {
	    List<Object> i = new ArrayList<>(), o = new ArrayList<>();
	    for(Part p : in) i.add(p.map());
	    for(Part p : out) o.add(p.map());
	    return(Json.write(Json.map("name", name, "menu", menu, "who", who, "act", Arrays.asList(act), "in", i, "out", o,
				       "tools", tools, "qmod", qmod, "seen", (double)seen)));
	}

	static Recipe parse(String id, String js) {
	    Map<String, Object> m = Json.obj(Json.parse(js));
	    Recipe r = new Recipe(id);
	    r.name = str(m.get("name"));
	    r.menu = str(m.get("menu"));
	    r.who = str(m.get("who"));
	    List<String> a = new ArrayList<>();
	    for(Object o : list(m.get("act"))) a.add(str(o));
	    r.act = a.toArray(new String[0]);
	    for(Object o : list(m.get("in"))) r.in.add(Part.parse(o));
	    for(Object o : list(m.get("out"))) r.out.add(Part.parse(o));
	    for(Object o : list(m.get("tools"))) r.tools.add(str(o));
	    for(Object o : list(m.get("qmod"))) r.qmod.add(str(o));
	    r.seen = (long)num(m.get("seen"));
	    return(r);
	}

	public String inline() {
	    List<String> l = new ArrayList<>();
	    for(Part p : in) l.add(p.toString());
	    return(String.join(", ", l));
	}

	public String outline() {
	    List<String> l = new ArrayList<>();
	    for(Part p : out) l.add(p.toString());
	    return(String.join(", ", l));
	}
    }

    static String str(Object o) {return((o == null) ? "" : o.toString());}
    static double num(Object o) {return((o instanceof Number) ? ((Number)o).doubleValue() : 0);}
    static List<?> list(Object o) {return((o instanceof List) ? (List<?>)o : Collections.emptyList());}

    /* Recipes */

    public static synchronized Map<String, Recipe> all() {
	Map<String, Recipe> ret = new LinkedHashMap<>();
	for(String ln : Store.read(FILE)) {
	    int t = ln.indexOf('\t');
	    if(t <= 0)
		continue;
	    try {
		ret.put(ln.substring(0, t), Recipe.parse(ln.substring(0, t), ln.substring(t + 1)));
	    } catch(RuntimeException e) {
	    }
	}
	return(ret);
    }

    /* Adds or replaces recipes; those of other characters and computers are kept. */
    public static synchronized void put(Collection<Recipe> rs) {
	Map<String, Recipe> m = all();
	for(Recipe r : rs)
	    m.put(r.id, r);
	List<String> out = new ArrayList<>();
	for(Recipe r : m.values())
	    out.add(r.id + "\t" + r.json());
	Store.write(FILE, out);
    }

    /* What fits each ingredient */

    public static class Fit {
	public final String res;
	public String name;
	public final Set<String> kinds = new TreeSet<>();
	public Fit(String res, String name) {this.res = res; this.name = name;}
    }

    public static synchronized Map<String, Fit> fits() {
	Map<String, Fit> ret = new LinkedHashMap<>();
	for(String ln : Store.read(FITS)) {
	    String[] f = ln.split("\t", -1);
	    if((f.length < 2) || f[0].isEmpty())
		continue;
	    Fit g = new Fit(f[0], f[1]);
	    if(f.length > 2) {
		for(String k : f[2].split(",")) {
		    if(!k.trim().isEmpty())
			g.kinds.add(k.trim());
		}
	    }
	    ret.put(g.res, g);
	}
	return(ret);
    }

    public static synchronized void savefits(Map<String, Fit> m) {
	List<String> out = new ArrayList<>();
	for(Fit g : m.values())
	    out.add(g.res + "\t" + g.name.replace('\t', ' ') + "\t" + String.join(",", g.kinds));
	Store.write(FITS, out);
    }

    /* The liquids and flours the storage walk has read from barrel and cistern windows. */
    public static synchronized List<String> liquids() {
	Set<String> ret = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	for(String k : tested().keySet()) {
	    if(k.startsWith(LIQUID) && !k.equals(LIQUID + "?") && (k.length() > LIQUID.length()))
		ret.add(k.substring(LIQUID.length()));
	}
	return(new ArrayList<>(ret));
    }

    /* Kind in storage -> the ingredient resources it was shown to with a craft window open. */
    public static synchronized Map<String, Set<String>> tested() {
	Map<String, Set<String>> ret = new LinkedHashMap<>();
	for(String ln : Store.read(TESTED)) {
	    int t = ln.indexOf('\t');
	    if(t <= 0)
		continue;
	    Set<String> s = new TreeSet<>();
	    for(String k : ln.substring(t + 1).split(",")) {
		if(!k.trim().isEmpty())
		    s.add(k.trim());
	    }
	    ret.put(ln.substring(0, t), s);
	}
	return(ret);
    }

    public static synchronized void savetested(Map<String, Set<String>> m) {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Set<String>> e : m.entrySet())
	    out.add(e.getKey() + "\t" + String.join(",", e.getValue()));
	Store.write(TESTED, out);
    }

    /*
     * Kinds of item the game has shown that no craft window has been shown to yet, each with the
     * areas whose containers held it when last opened (none: not seen in storage).
     */
    public static Map<String, Set<String>> unchecked() {
	Map<String, Set<String>> t = tested();
	Map<String, Set<String>> ret = new TreeMap<>();
	for(String k : Ledger.items().keySet()) {
	    if(!t.containsKey(k))
		ret.put(k, new TreeSet<>());
	}
	for(Map<String, Object> rec : Ledger.stock().values()) {
	    String area = str(rec.get("area"));
	    for(String k : Json.obj(rec.get("items")).keySet()) {
		Set<String> s = ret.get(k);
		if((s != null) && !area.isEmpty())
		    s.add(area);
	    }
	}
	return(ret);
    }

    /* A kind as shown to the player: a barrel's contents by its name, an item by its catalog name. */
    public static String kindname(String kind) {
	if(kind.startsWith(LIQUID))
	    return(kind.substring(LIQUID.length()));
	Map<String, Object> e = Ledger.items().get(kind);
	if((e != null) && (e.get("name") instanceof String))
	    return((String)e.get("name"));
	return(Inv.shortname(kind));
    }

    /*
     * How many different versions of r storage could make: for each ingredient the number of
     * kinds seen in storage that fit it, multiplied; an optional one adds "left out". 0 when
     * an ingredient has nothing that fits. -1 when no ingredient has been checked yet.
     */
    public static long versions(Recipe r, Map<String, Fit> fits) {
	long n = 1;
	boolean any = false;
	for(Part p : r.in) {
	    Fit f = fits.get(p.res);
	    int k = (f == null) ? 0 : f.kinds.size();
	    any |= (f != null);
	    n *= p.opt ? (k + 1) : k;
	    if(n > 1000000000L)
		return(1000000000L);
	}
	return(any ? n : -1);
    }

    /* The ingredients of r nothing in storage fits (optional ones left out). */
    public static List<String> missing(Recipe r, Map<String, Fit> fits) {
	List<String> ret = new ArrayList<>();
	for(Part p : r.in) {
	    Fit f = fits.get(p.res);
	    if(!p.opt && ((f == null) || f.kinds.isEmpty()))
		ret.add(p.name);
	}
	return(ret);
    }

    /* The number of cookbook entries (versions already seen) for what r makes. */
    public static int incookbook(Recipe r, List<Cookbook.Recipe> book) {
	int n = 0;
	for(Cookbook.Recipe c : book) {
	    for(Part p : r.out) {
		if(p.name.equalsIgnoreCase(c.name)) {
		    n++;
		    break;
		}
	    }
	}
	return(n);
    }

    /* Recipes whose name, menu, ingredients, results or tools hold every word of q. */
    public static List<Recipe> search(String q) {
	String[] words = q.trim().toLowerCase().split("\\s+");
	List<Recipe> ret = new ArrayList<>();
	for(Recipe r : all().values()) {
	    String hay = (r.name + " " + r.menu + " " + r.inline() + " " + r.outline() + " " + String.join(" ", r.tools)).toLowerCase();
	    boolean ok = true;
	    for(String w : words)
		ok &= w.isEmpty() || hay.contains(w);
	    if(ok)
		ret.add(r);
	}
	return(ret);
    }
}
