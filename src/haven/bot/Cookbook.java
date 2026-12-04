package haven.bot;

import haven.*;
import haven.resutil.FoodInfo;
import haven.sched.Json;
import java.util.*;

/**
 * The cookbook (owner's design, CLAUDE.md "Cookbook"; the idea is
 * Nurgling's, the code our own): every food recipe seen, recorded
 * automatically whenever a food item's information is shown or read (in
 * the inventory, a container, a hand), only items that give FEPs.
 *
 * A recipe is the food's name and every ingredient with its percentage
 * (smoking wood counts as one); the same mix seen again is the same
 * recipe. Kept per recipe: energy, hunger and each FEP scaled back to
 * quality 10 (FEPs grow with the square root of quality, hunger falls as
 * (1 + sqrt(q/10)) / 2), so recipes compare fairly whatever quality they
 * were made at. Favourites and notes are kept apart (cookbook-notes.txt),
 * so recording never touches them. Both files are synced (Sync), so every
 * computer and bot run adds to one cookbook.
 */
public class Cookbook {
    public static final String FILE = "cookbook.txt", NOTES = "cookbook-notes.txt";

    public static class Recipe {
	public final String id, name, res;
	public final double energy, hunger;
	public final LinkedHashMap<String, Double> feps = new LinkedHashMap<>();
	public final LinkedHashMap<String, Double> ings = new LinkedHashMap<>();
	public long seen;
	public boolean fav;
	public String note = "";

	Recipe(String id, String name, String res, double energy, double hunger) {
	    this.id = id; this.name = name; this.res = res; this.energy = energy; this.hunger = hunger;
	}

	public double total() {
	    double t = 0;
	    for(double v : feps.values()) t += v;
	    return(t);
	}

	/** FEP name abbreviations as players write them: str, agi, int, con, per, cha, dex, wil, psy; +1/+2 by suffix. */
	public double fep(String abbr) {
	    String a = abbr.toLowerCase();
	    String lvl = a.endsWith("2") ? "+2" : "+1";
	    String stat = a.replaceAll("[12]$", "");
	    for(Map.Entry<String, Double> e : feps.entrySet()) {
		String k = e.getKey().toLowerCase();
		if(k.startsWith(stat) && k.endsWith(lvl))
		    return(e.getValue());
	    }
	    return(0);
	}

	/** A stat's weight in the bar graph (owner): its +1 FEPs plus twice its +2 FEPs. */
	public double statsum(String stat) {
	    return(fep(stat + "1") + 2 * fep(stat + "2"));
	}

	String json() {
	    return(Json.write(Json.map("name", name, "res", res, "energy", energy, "hunger", hunger, "feps", feps, "ings", ings, "seen", (double)seen)));
	}

	static Recipe parse(String id, String js) {
	    Map<String, Object> m = Json.obj(Json.parse(js));
	    Recipe r = new Recipe(id, Json.str(m.get("name")), Json.str(m.get("res")), num(m.get("energy")), num(m.get("hunger")));
	    for(Map.Entry<String, Object> e : Json.obj(m.get("feps")).entrySet())
		r.feps.put(e.getKey(), num(e.getValue()));
	    for(Map.Entry<String, Object> e : Json.obj(m.get("ings")).entrySet())
		r.ings.put(e.getKey(), num(e.getValue()));
	    r.seen = (long)num(m.get("seen"));
	    return(r);
	}

	public String ingline() {
	    List<String> l = new ArrayList<>();
	    for(Map.Entry<String, Double> e : ings.entrySet())
		l.add(e.getKey() + ((e.getValue() > 0) ? String.format(" %.0f%%", e.getValue()) : ""));
	    return(l.isEmpty() ? "(no ingredients listed)" : String.join(", ", l));
	}

	public String fepline() {
	    List<String> l = new ArrayList<>();
	    for(Map.Entry<String, Double> e : feps.entrySet())
		l.add(String.format("%s %.2f", e.getKey(), e.getValue()));
	    return(String.join(", ", l));
	}
    }

    /* ---- Stats, for the per-FEP columns and the bar graph ---- */

    public static final String[] STATS = {"str", "agi", "int", "con", "per", "cha", "dex", "wil", "psy"};
    public static final String[] STATNAMES = {"Strength", "Agility", "Intelligence", "Constitution", "Perception", "Charisma", "Dexterity", "Will", "Psyche"};

    /** The stat abbreviation of a FEP name ("Strength +2" -> "str"). */
    public static String stat(String fepname) {
	String n = fepname.toLowerCase();
	return((n.length() >= 3) ? n.substring(0, 3) : n);
    }

    /** Colours by stat: the game's own once a food with it has been seen this session, else these. */
    public static final Map<String, java.awt.Color> colors = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, java.awt.Color> DEFCOL = new HashMap<>();
    static {
	DEFCOL.put("str", new java.awt.Color(214, 72, 64));
	DEFCOL.put("agi", new java.awt.Color(86, 184, 78));
	DEFCOL.put("int", new java.awt.Color(80, 128, 220));
	DEFCOL.put("con", new java.awt.Color(222, 146, 60));
	DEFCOL.put("per", new java.awt.Color(226, 210, 80));
	DEFCOL.put("cha", new java.awt.Color(210, 90, 200));
	DEFCOL.put("dex", new java.awt.Color(70, 200, 200));
	DEFCOL.put("wil", new java.awt.Color(170, 170, 176));
	DEFCOL.put("psy", new java.awt.Color(150, 100, 230));
    }

    public static java.awt.Color color(String stat) {
	java.awt.Color c = colors.get(stat);
	return((c != null) ? c : DEFCOL.getOrDefault(stat, java.awt.Color.GRAY));
    }

    static double num(Object o) {return((o instanceof Number) ? ((Number)o).doubleValue() : 0);}

    private static Map<String, Recipe> book = null;

    /** Every recipe (read from the files, which the shared setup keeps up to date). */
    public static synchronized List<Recipe> all() {
	load();
	return(new ArrayList<>(book.values()));
    }

    private static void load() {
	if(book != null)
	    return;
	book = new LinkedHashMap<>();
	for(String ln : Store.read(FILE)) {
	    int t = ln.indexOf('\t');
	    if(t <= 0)
		continue;
	    try {
		Recipe r = Recipe.parse(ln.substring(0, t), ln.substring(t + 1));
		book.put(r.id, r);
	    } catch(RuntimeException e) {
	    }
	}
	for(String ln : Store.read(NOTES)) {
	    int t = ln.indexOf('\t');
	    if(t <= 0)
		continue;
	    Recipe r = book.get(ln.substring(0, t));
	    if(r == null)
		continue;
	    try {
		Map<String, Object> m = Json.obj(Json.parse(ln.substring(t + 1)));
		r.fav = Boolean.TRUE.equals(m.get("fav"));
		r.note = (m.get("note") == null) ? "" : Json.str(m.get("note"));
	    } catch(RuntimeException e) {
	    }
	}
    }

    /** Re-reads the files (after a sync brought others' recipes). */
    public static synchronized void reload() {book = null;}

    private static void save() {
	List<String> out = new ArrayList<>();
	for(Recipe r : book.values())
	    out.add(r.id + "\t" + r.json());
	Store.write(FILE, out);
    }

    private static void savenotes() {
	List<String> out = new ArrayList<>();
	for(Recipe r : book.values()) {
	    if(r.fav || !r.note.isEmpty())
		out.add(r.id + "\t" + Json.write(Json.map("fav", r.fav, "note", r.note)));
	}
	Store.write(NOTES, out);
    }

    public static synchronized void setfav(Recipe r, boolean fav) {
	load();
	r.fav = fav;
	savenotes();
    }

    public static synchronized void setnote(Recipe r, String note) {
	load();
	r.note = (note == null) ? "" : note.replace('\t', ' ').replace('\n', ' ').trim();
	savenotes();
    }

    /* ---- Recording ---- */

    /** Recipes checked this session (by id), so each is looked at once. */
    private static final Set<String> checked = new HashSet<>();

    /** From GItem.tick once its information is there: records it if it is food that gives FEPs. */
    public static void seen(GItem it, List<ItemInfo> info) {
	FoodInfo fi = null;
	for(ItemInfo i : info) {
	    if(i instanceof FoodInfo)
		fi = (FoodInfo)i;
	}
	if((fi == null) || (fi.evs.length == 0))
	    return;	/* Not food, or gives no FEPs (owner: only those). */
	/* The game's own colour for each stat, for the cookbook's bar graph. */
	for(FoodInfo.Event ev : fi.evs)
	    colors.put(stat(ev.ev.nm), ev.ev.col);
	double q = Quality.of(it);
	if(q <= 0)
	    return;	/* Quality not known yet: values can't be scaled. */
	String name;
	try {
	    ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, info);
	    name = (nm != null) ? nm.str.text : it.resource().name;
	} catch(Loading l) {
	    return;
	}
	String res;
	try {
	    res = it.resource().name;
	} catch(Loading l) {
	    return;
	}
	LinkedHashMap<String, Double> ings = new LinkedHashMap<>();
	for(ItemInfo i : info) {
	    String cn = i.getClass().getName().toLowerCase();
	    if(cn.contains("ingred")) {
		String n = field(i, "name");
		Object v = rawfield(i, "val");
		if(n != null)
		    ings.put(n, (v instanceof Number) ? Math.round(((Number)v).doubleValue() * 1000) / 10.0 : 0.0);
	    } else if(cn.contains("smoke")) {
		String n = field(i, "name");
		if(n != null)
		    ings.put("Smoked with " + n, 100.0);
	    }
	}
	StringBuilder key = new StringBuilder(name).append('|').append(Math.round(fi.end * 100));
	for(Map.Entry<String, Double> e : new TreeMap<>(ings).entrySet())
	    key.append('|').append(e.getKey()).append('=').append(e.getValue());
	String id = Sync.hash(key.toString());
	synchronized(Cookbook.class) {
	    if(!checked.add(id))
		return;
	    load();
	    if(book.containsKey(id)) {
		return;
	    }
	    double m = Math.sqrt(q / 10.0);
	    Recipe r = new Recipe(id, name, res, Math.round(fi.end * 10000) / 100.0,
				  Math.round(2 * fi.glut / (1 + m) * 1000 * 100) / 100.0);
	    for(FoodInfo.Event ev : fi.evs)
		r.feps.put(ev.ev.nm, Math.round(ev.a / m * 100) / 100.0);
	    r.ings.putAll(ings);
	    r.seen = System.currentTimeMillis();
	    book.put(id, r);
	    save();
	}
    }

    private static Object rawfield(Object o, String f) {
	for(Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
	    try {
		java.lang.reflect.Field fl = c.getDeclaredField(f);
		fl.setAccessible(true);
		return(fl.get(o));
	    } catch(NoSuchFieldException e) {
	    } catch(Exception e) {
		return(null);
	    }
	}
	return(null);
    }

    private static String field(Object o, String f) {
	Object v = rawfield(o, f);
	return((v == null) ? null : v.toString());
    }

    /* ---- Searching (window, Scheduler, Discord) ---- */

    /**
     * Recipes matching a search: words match the name or an ingredient;
     * "from:WORD" an ingredient only; FEP filters like "str2>3" (value) or
     * "int>50%" (share of the total); "fav" favourites only. Separated by
     * spaces or semicolons; all must match.
     */
    public static List<Recipe> search(String q) {
	List<Recipe> ret = new ArrayList<>();
	String[] parts = (q == null) ? new String[0] : q.trim().toLowerCase().split("[;\\s]+");
	outer: for(Recipe r : all()) {
	    for(String p : parts) {
		if(p.isEmpty())
		    continue;
		if(p.equals("fav")) {
		    if(!r.fav) continue outer;
		    continue;
		}
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(str|agi|int|con|per|cha|dex|wil|psy)([12]?)(>=|<=|>|<|=)([0-9.]+)(%?)").matcher(p);
		if(m.matches()) {
		    String f = m.group(1) + (m.group(2).isEmpty() ? "1" : m.group(2));
		    double v = r.fep(f), lim = Double.parseDouble(m.group(4));
		    if(!m.group(5).isEmpty())
			v = (r.total() > 0) ? (v / r.total() * 100) : 0;
		    boolean ok;
		    switch(m.group(3)) {
		    case ">": ok = v > lim; break;
		    case "<": ok = v < lim; break;
		    case ">=": ok = v >= lim; break;
		    case "<=": ok = v <= lim; break;
		    default: ok = Math.abs(v - lim) < 0.005;
		    }
		    if(!ok) continue outer;
		    continue;
		}
		boolean onlying = p.startsWith("from:");
		String w = onlying ? p.substring(5) : p;
		boolean hit = !onlying && r.name.toLowerCase().contains(w);
		for(String i : r.ings.keySet())
		    hit |= i.toLowerCase().contains(w);
		if(!hit) continue outer;
	    }
	    ret.add(r);
	}
	return(ret);
    }

    /** Sorts by a FEP ("str2"), "total", "hunger" (FEPs per hunger), "energy" or "name"; biggest first except name. */
    public static void sort(List<Recipe> l, String by) {
	String b = (by == null) ? "total" : by.toLowerCase();
	Comparator<Recipe> c;
	switch(b) {
	case "name": c = Comparator.comparing(r -> r.name.toLowerCase()); break;
	case "energy": c = Comparator.comparingDouble((Recipe r) -> r.energy).reversed(); break;
	case "hunger": c = Comparator.comparingDouble((Recipe r) -> (r.hunger > 0) ? (r.total() / r.hunger) : 0).reversed(); break;
	case "total": c = Comparator.comparingDouble(Recipe::total).reversed(); break;
	default:
	    /* "sum:str": the stat's +1 plus twice its +2 (combined columns, owner). */
	    if(b.startsWith("sum:"))
		c = Comparator.comparingDouble((Recipe r) -> r.statsum(b.substring(4))).reversed();
	    else
		c = Comparator.comparingDouble((Recipe r) -> r.fep(b)).reversed();
	}
	l.sort(c);
    }
}
