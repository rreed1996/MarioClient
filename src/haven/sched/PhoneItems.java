package haven.sched;

import java.util.*;
import haven.bot.*;

/* Characters with their items, and what the areas store, for the phone app: from the files the games keep (Ledger, PileWatch, Milk). */
class PhoneItems {
    private final SchedData data;
    private Map<String, Map<String, Object>> cat = new HashMap<>();

    PhoneItems(SchedData data) {
	this.data = data;
    }

    /* Reads the files again. */
    void reload() {
	Ledger.reload();
	cat = LedgerTabs.cat = Ledger.items();
    }

    private static double num(Object v) {return((v instanceof Double) ? (Double)v : -1);}
    private static String str(Object v) {return((v == null) ? "" : String.valueOf(v));}

    private String name(String res) {
	Object n = cat.getOrDefault(res, Collections.emptyMap()).get("name");
	return((n != null) ? str(n) : res.substring(res.lastIndexOf('/') + 1));
    }

    private static List<?> list(Object v) {return((v instanceof List) ? (List<?>)v : Collections.emptyList());}

    /* Characters */

    Object characters() {
	List<Object> ret = new ArrayList<>();
	for(Map.Entry<String, Map<String, Object>> e : Ledger.chars().entrySet()) {
	    Map<String, Object> c = e.getValue();
	    String account = "", server = "";
	    synchronized(data) {
		for(SchedData.Account a : data.accounts) {
		    if(account.isEmpty() && a.chars.stream().anyMatch(e.getKey()::equalsIgnoreCase)) {
			account = a.name;
			server = ServerStatus.server(CharWorlds.of(a.user, e.getKey()));
		    }
		}
	    }
	    List<Object> meters = new ArrayList<>();
	    for(String[] m : new String[][] {{"hp", "Health"}, {"stam", "Stamina"}, {"nrj", "Energy"}}) {
		for(Map.Entry<String, Object> v : Json.obj(c.get("meters")).entrySet()) {
		    if(v.getKey().contains(m[0]) && (v.getValue() instanceof Double))
			meters.add(Json.map("name", m[1], "value", v.getValue()));
		}
	    }
	    ret.add(Json.map("name", e.getKey(), "account", account, "server", server, "at", c.get("at"),
			     "portrait", (c.get("portrait") == null) ? "" : Integer.toHexString(str(c.get("portrait")).hashCode()),
			     "meters", meters, "attrs", stats(c, CharCard.ATTRS), "skills", stats(c, CharCard.SKILLS), "size", list(c.get("invsz")),
			     "equip", items(c.get("equip")), "inv", items(c.get("inv")), "carried", items(c.get("carried"))));
	}
	return(ret);
    }

    /* The character's values of these attributes: without and with what is worn and eaten. */
    private static List<Object> stats(Map<String, Object> c, String[][] which) {
	List<Object> ret = new ArrayList<>();
	Map<String, Object> a = Json.obj(c.get("attrs"));
	for(String[] w : which) {
	    List<?> v = list(a.get(w[0]));
	    if(v.size() > 1)
		ret.add(Json.map("name", w[1], "base", v.get(0), "now", v.get(1)));
	}
	return(ret);
    }

    private List<Object> items(Object l) {
	List<Object> ret = new ArrayList<>();
	for(Object o : list(l)) {
	    Map<String, Object> it = Json.obj(o);
	    String res = str(it.get("res"));
	    if(res.isEmpty())
		continue;
	    Map<String, Object> k = cat.getOrDefault(res, Collections.emptyMap());
	    Map<String, Object> r = Json.map("res", res, "name", name(res), "n", Math.max(1, num(it.get("n"))), "x", num(it.get("x")), "y", num(it.get("y")),
					     "w", Math.max(1, num(k.get("w"))), "h", Math.max(1, num(k.get("h"))), "in", str(it.get("in")));
	    if(it.get("q") instanceof Double)
		r.put("q", it.get("q"));
	    ret.add(r);
	}
	return(ret);
    }

    /* A character's portrait, a PNG in base64. */
    String portrait(String chr) {
	Ledger.reload();
	Object p = Ledger.chars().getOrDefault(chr, Collections.emptyMap()).get("portrait");
	if(p == null)
	    throw(new IllegalStateException("No portrait of " + chr + " yet"));
	return(str(p));
    }

    /* The pictures of these items, base64 PNG by item; one without a picture is left out. */
    String icons(List<?> res) {
	Map<String, Object> ret = new LinkedHashMap<>();
	for(Object r : res.subList(0, Math.min(80, res.size()))) {
	    String i = Ledger.icon(str(r));
	    if(i != null)
		ret.put(str(r), i);
	}
	return(Json.write(ret));
    }

    /* Storage */

    /* Every Storage area, and every other area something was seen in, with its containers, piles, barrels and cisterns. */
    Object storage() {
	Map<String, List<Object>> by = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	for(Map<String, Object> c : Ledger.stock().values()) {
	    List<Object> its = new ArrayList<>();
	    Map<String, Object> q = Json.obj(c.get("q"));
	    for(Map.Entry<String, Object> i : Json.obj(c.get("items")).entrySet()) {
		Map<String, Object> r = Json.map("res", i.getKey(), "name", name(i.getKey()), "n", i.getValue());
		List<?> lh = list(q.get(i.getKey()));
		if(lh.size() > 1)
		    r.put("q", lh);
		its.add(r);
	    }
	    put(by, c.get("area"), "container", str(c.get("window")), c.get("at"), -1, its);
	}
	for(Map.Entry<String, Map<String, Object>> e : PileWatch.all().entrySet()) {
	    Map<String, Object> p = e.getValue();
	    String obj = e.getKey().substring(e.getKey().indexOf('|') + 1), item = str(p.get("item")), nm = str(p.get("name")), unit = "";
	    boolean pile = obj.contains("stockpile");
	    if(pile) {
		if(nm.isEmpty())
		    nm = item.isEmpty() ? obj.substring(obj.lastIndexOf('/') + 1).replaceFirst("^stockpile-?", "") : name(item);
	    } else if(nm.contains(" of ")) {
		/* "3730 seeds of Wheat", "80 l of Water". */
		if(nm.matches("(?i).*\\d\\s*l of .*"))
		    unit = "l";
		nm = unit.isEmpty() ? nm.replaceFirst("^[^\\d]*[\\d.,]+\\s*(of )?", "") : nm.substring(nm.indexOf(" of ") + 4);
	    } else {
		nm = item.substring(item.lastIndexOf('/') + 1).replaceFirst("^barrel-", "");
	    }
	    put(by, p.get("area"), pile ? "pile" : "barrel", pile ? "Stockpile" : "Barrel", p.get("at"), num(p.get("cap")),
		Collections.singletonList(Json.map("res", item, "name", nm, "n", num(p.get("n")), "unit", unit)));
	}
	for(String[] r : Milk.stores()) {
	    double l = 0;
	    try {
		l = Double.parseDouble(r[3]);
	    } catch(NumberFormatException e) {
	    }
	    if(l >= 0.5)
		put(by, r[0], "cistern", "Cistern", (double)History.parselong(r[4]), -1,
		    Collections.singletonList(Json.map("res", "", "name", r[2].isEmpty() ? "Milk" : r[2], "n", l, "unit", "l")));
	}
	List<Object> ret = new ArrayList<>();
	List<Areas.Area> all = new ArrayList<>(new Areas("").all());
	all.sort(Comparator.comparing((Areas.Area a) -> a.folder.toLowerCase()).thenComparing(a -> a.name.toLowerCase()));
	for(Areas.Area a : all) {
	    List<Object> st = by.remove(a.name);
	    String kind = Areas.storagekind(a);
	    if((kind != null) || (st != null))
		ret.add(Json.map("name", a.name, "folder", a.folder, "storage", kind != null, "stores", (st == null) ? new ArrayList<>() : st));
	}
	/* Containers outside every area, or in one renamed or deleted since. */
	for(Map.Entry<String, List<Object>> e : by.entrySet())
	    ret.add(Json.map("name", e.getKey(), "folder", "", "storage", false, "stores", e.getValue()));
	return(ret);
    }

    private static void put(Map<String, List<Object>> by, Object area, String type, String title, Object at, double cap, List<Object> items) {
	by.computeIfAbsent(str(area), k -> new ArrayList<>()).add(Json.map("type", type, "title", title, "at", at, "cap", cap, "items", items));
    }
}
