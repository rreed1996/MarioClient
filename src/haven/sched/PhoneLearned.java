package haven.sched;

import java.util.*;
import java.util.function.*;
import haven.bot.*;

/*
 * What the client learned from play, for the phone app to look through and delete from. The kinds
 * go to the phone with their counts; a kind's entries only when asked for (they can be many).
 */
class PhoneLearned {
    private final SchedulerApp app;

    PhoneLearned(SchedulerApp app) {this.app = app;}

    /* One learned thing. key names it when it is to be deleted. fixed: comes with the client. */
    private static class Entry {
	final String key, name, detail, icon;
	boolean fixed = false;
	Entry(String key, String name, String detail, String icon) {this.key = key; this.name = name; this.detail = detail; this.icon = icon;}
    }

    private static class Kind {
	final String id, title, desc;
	final Supplier<List<Entry>> all;
	final Consumer<Set<String>> drop;
	Kind(String id, String title, String desc, Supplier<List<Entry>> all, Consumer<Set<String>> drop) {
	    this.id = id; this.title = title; this.desc = desc; this.all = all; this.drop = drop;
	}
    }

    private static final List<Kind> KINDS = new ArrayList<>();

    /* A kind kept as lines of file: of makes a line's entry, null for a line of another kind. */
    private static void lines(String id, String title, String desc, String file, Function<String, Entry> of) {
	Function<String, Entry> safe = ln -> {
	    try {
		return(of.apply(ln));
	    } catch(RuntimeException e) {
		return(null);
	    }
	};
	KINDS.add(new Kind(id, title, desc, () -> {
		    List<Entry> ret = new ArrayList<>();
		    for(String ln : Store.read(file)) {
			Entry e = safe.apply(ln);
			if(e != null)
			    ret.add(e);
		    }
		    return(ret);
		}, keys -> {
		    List<String> ls = Store.read(file);
		    ls.removeIf(ln -> {
			    Entry e = safe.apply(ln);
			    return((e != null) && keys.contains(e.key));
			});
		    Store.write(file, ls);
		}));
    }

    private static void tree(String id, String title, String desc, String pre, BiFunction<String, String, Entry> of) {
	lines(id, title, desc, Trees.FILE, ln -> {
		String[] f = ln.split("\t", -1);
		if(!f[0].startsWith(pre))
		    return(null);
		Entry e = of.apply(f[0].substring(pre.length()), ln);
		e.fixed = Trees.builtin().contains(ln);
		return(e);
	    });
    }

    private static String sh(String res) {return(res.substring(res.lastIndexOf('/') + 1));}
    private static String tiles(double units) {return(Construction.num(Math.round(units / 11 * 100) / 100.0));}
    private static String size(String[] f, int i) {
	return(tiles(Math.abs(Double.parseDouble(f[i + 2]) - Double.parseDouble(f[i]))) + " x " + tiles(Math.abs(Double.parseDouble(f[i + 3]) - Double.parseDouble(f[i + 1]))) + " tiles");
    }
    private static Entry item(String key, String res, String detail) {
	return(new Entry(key, LedgerTabs.itemname(res), detail, Areas.isgroup(res) ? "" : res));
    }

    static {
	KINDS.add(new Kind("items", "Items", "Every item seen, with its name and picture: what the item lists offer.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    for(String r : Ledger.items().keySet())
			ret.add(item(r, r, r));
		    return(ret);
		}, keys -> {
		    for(String file : Arrays.asList(Ledger.ITEMS, Ledger.ICONS)) {
			List<String> ls = Store.read(file);
			ls.removeIf(ln -> keys.contains(ln.split("\t", 2)[0]));
			Store.write(file, ls);
		    }
		}));
	lines("tools", "Tools", "Kinds of item seen in the hands, which job settings can pick.", ToolLib.FILE, ln -> {
		String[] f = ln.split("\t", -1);
		return(new Entry(ln, f[0], f[2].equals("2") ? "Two hands" : "One hand", f[1]));
	    });
	tree("trees", "Trees and bushes", "Kinds seen in the world, which tree settings offer.", "kind:", (k, ln) -> new Entry(ln, Trees.kindname(k), k, ""));
	tree("seeds", "Seeds for pots", "Which item, planted in a pot, grows which tree.", "seed:", (k, ln) -> {
		int i = k.indexOf(':');
		return(item(ln, k.substring(i + 1), "Grows " + k.substring(0, i)));
	    });
	tree("pots", "Trees from pots", "Which tree stood there after a pot was planted out.", "tree:", (k, ln) -> new Entry(ln, k + " pot", "Grows into " + ln.split("\t")[1], ""));
	tree("picks", "Picking seeds", "The menu option that gives a tree's seeds.", "pick:", (k, ln) -> new Entry(ln, Trees.kindname(k), ln.split("\t")[1], ""));
	lines("crops", "Crop items", "What each crop gives when harvested, and what it is planted with.", Crops.FILE, ln -> {
		String[] f = ln.split("\t");
		String p = f[0].replace("#seed", "");
		Crops.Crop c = Crops.all.stream().filter(x -> x.plant.equals(sh(p))).findFirst().orElse(null);
		return(item(ln, f[1], ((c == null) ? sh(p) : c.title) + (f[0].endsWith("#seed") ? ", seeds" : "")));
	    });
	KINDS.add(new Kind("groups", "Item groups", "The items craft windows took for an \"Any ...\" input.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    for(RecipeGroups.Group g : RecipeGroups.all()) {
			for(String m : g.members)
			    ret.add(item(g.res + "\t" + m, m, "In Any " + g.name));
		    }
		    return(ret);
		}, keys -> {
		    for(String k : keys)
			RecipeGroups.remove(k.split("\t")[0], k.split("\t")[1]);
		}));
	KINDS.add(new Kind("materials", "Construction materials", "Materials building signs asked for. Deleting one also forgets the items chosen for it.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    for(BuildGroups.Group g : BuildGroups.all())
			ret.add(new Entry(g.res, g.name, g.items.isEmpty() ? "Nothing chosen" : (g.items.size() + " item" + ((g.items.size() == 1) ? "" : "s") + " chosen"), ""));
		    return(ret);
		}, keys -> keys.forEach(BuildGroups::forget)));
	lines("buildings", "Buildings", "Buildings chosen for a construction area, with the ground they take.", Construction.FILE, ln -> {
		String[] f = ln.split("\t");
		return(new Entry(ln, f[1], size(f[3].trim().split(" +"), 0), ""));
	    });
	final Map<String, String> states = new HashMap<>();
	states.put("full", "Full"); states.put("part", "Partly full"); states.put("empty", "Empty"); states.put("room", "Has room");
	lines("looks", "Full and empty looks", "How a full, partly full or empty container or pile looks. Delete a wrong one if bots skip something that has room.", FullLooks.FILE, ln -> {
		String[] f = ln.split("\t");
		return(!states.containsKey(f[0]) ? null : new Entry(String.join("\t", f[0], f[1], f[2]), sh(f[1]), states.get(f[0]) + ", look " + f[2] + ((f.length > 3) ? (", seen " + f[3] + "x") : ""), ""));
	    });
	lines("piles", "Stockpile kinds", "Which stockpile an item goes into.", FullLooks.FILE, ln -> {
		String[] f = ln.split("\t");
		return(!f[0].equals("pile") ? null : item(ln, f[1], sh(f[2])));
	    });
	lines("caps", "Sizes of storage", "How much a full stockpile holds, and the squares of a container.", FullLooks.FILE, ln -> {
		String[] f = ln.split("\t");
		return(f[0].equals("cap") ? new Entry(ln, sh(f[1]), "Holds " + f[2], "") : f[0].equals("grid") ? new Entry(ln, sh(f[1]), f[2] + " squares", "") : null);
	    });
	lines("footprints", "Measured objects", "The ground an object takes, measured in the game.", Footprints.FILE, ln -> {
		String[] f = ln.trim().split(" +");
		return((f.length < 5) ? new Entry(ln, "The character", "Half width " + tiles(Double.parseDouble(f[1])) + " tiles", "") : new Entry(ln, sh(f[0]), size(f, 1), ""));
	    });
	lines("hitboxes", "Objects bumped into", "How far to keep from an object whose size isn't known, learned by walking into it.", Hitboxes.FILE, ln -> {
		int i = ln.lastIndexOf(' ');
		return(new Entry(ln, sh(ln.substring(0, i)), tiles(Double.parseDouble(ln.substring(i + 1))) + " tiles from its middle", ""));
	    });
	lines("falls", "Where logs land", "The furthest a tree's logs were seen landing when felled.", TreeFall.FILE, ln -> {
		String[] f = ln.trim().split("\\s+");
		return(new Entry(ln, Trees.kindname(sh(f[0])), tiles(Double.parseDouble(f[1])) + " tiles out, " + f[3] + " logs", ""));
	    });
	lines("travel", "Travel costs", "Travel weariness each fast trip took.", Travel.COSTS, ln -> {
		String[] f = ln.split("\t");
		return(new Entry(ln, f[0], f[1] + "%", ""));
	    });
	lines("products", "Animal products", "Items the herd bot stores as animal products, learned from its runs.", haven.bot.scripts.Animals.PRODUCTS,
	      ln -> ln.trim().isEmpty() ? null : item(ln, ln.trim(), ln.trim()));
	KINDS.add(new Kind("windows", "Window titles", "The title of the window each kind of object opens.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    GameFacts.overrides().forEach((k, v) -> {
			    if(k.matches(GameFacts.LEARNEDWIN))
				ret.add(new Entry(k, k.substring("win.of.".length()), v, ""));
			});
		    return(ret);
		}, keys -> keys.forEach(k -> GameFacts.set(k, null))));
	KINDS.add(new Kind("craftrecipes", "Craft recipes", "Every recipe the Learn recipes job read from the craft menu, with how many versions storage could make. A deleted one is read again on the next run.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    Map<String, Recipes.Fit> fits = Recipes.fits();
		    List<Cookbook.Recipe> book = Cookbook.all();
		    for(Recipes.Recipe r : Recipes.all().values()) {
			long v = Recipes.versions(r, fits);
			List<String> miss = Recipes.missing(r, fits);
			String d = "Needs " + r.inline() + (r.tools.isEmpty() ? "" : ("; tools: " + String.join(", ", r.tools)));
			if(v >= 0)
			    d += String.format("; %,d version(s) from storage, %d in the cookbook", v, Recipes.incookbook(r, book)) + (miss.isEmpty() ? "" : ("; nothing in storage for " + String.join(", ", miss)));
			ret.add(new Entry(r.id, r.name + (r.menu.isEmpty() ? "" : (" (" + r.menu + ")")), d, r.out.isEmpty() ? "" : r.out.get(0).res));
		    }
		    return(ret);
		}, keys -> {
		    List<String> ls = Store.read(Recipes.FILE);
		    ls.removeIf(ln -> (ln.indexOf('\t') > 0) && keys.contains(ln.substring(0, ln.indexOf('\t'))));
		    Store.write(Recipes.FILE, ls);
		}));
	KINDS.add(new Kind("recipefits", "What counts as each ingredient", "The things in storage the game accepted for each recipe ingredient, found by the Learn recipes job's storage walk. A deleted one is found again on the next full walk.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    for(Recipes.Fit f : Recipes.fits().values()) {
			List<String> names = new ArrayList<>();
			for(String k : f.kinds)
			    names.add(Recipes.kindname(k));
			ret.add(new Entry(f.res, f.name, names.isEmpty() ? "nothing in storage" : String.join(", ", names), f.res));
		    }
		    return(ret);
		}, keys -> {
		    Map<String, Recipes.Fit> m = Recipes.fits();
		    m.keySet().removeAll(keys);
		    Recipes.savefits(m);
		    /* Checked again by the next walk. */
		    Map<String, Set<String>> t = Recipes.tested();
		    for(Set<String> v : t.values())
			v.removeAll(keys);
		    Recipes.savetested(t);
		}));
	KINDS.add(new Kind("tocheck", "Items to check against recipes", "Items the game has shown that haven't been shown to the recipes yet, with the areas they were last seen in. Learn recipes with What to do = new checks those in storage. Deleting one takes it off this list.", () -> {
		    List<Entry> ret = new ArrayList<>();
		    for(Map.Entry<String, Set<String>> e : Recipes.unchecked().entrySet())
			ret.add(new Entry(e.getKey(), Recipes.kindname(e.getKey()), e.getValue().isEmpty() ? "not seen in storage" : ("in " + String.join(", ", e.getValue())), e.getKey()));
		    return(ret);
		}, keys -> {
		    Map<String, Set<String>> t = Recipes.tested();
		    for(String k : keys)
			t.computeIfAbsent(k, x -> new TreeSet<>());
		    Recipes.savetested(t);
		}));
	lines("recipes", "Food recipes", "Foods in the cookbook. A deleted one is learned again when the food is seen.", Cookbook.FILE, ln -> {
		Map<String, Object> m = Json.obj(Json.parse(ln.substring(ln.indexOf('\t') + 1)));
		return(new Entry(ln.substring(0, ln.indexOf('\t')), Json.str(m.get("name")), String.join(", ", Json.obj(m.get("ings")).keySet()), Json.str(m.get("res"))));
	    });
    }

    private static Kind kind(String id) {
	for(Kind k : KINDS) {
	    if(k.id.equals(id))
		return(k);
	}
	throw(new IllegalArgumentException("This Scheduler doesn't know this list: update it"));
    }

    synchronized Object kinds() {
	List<Object> ret = new ArrayList<>();
	for(Kind k : KINDS)
	    ret.add(Json.map("id", k.id, "title", k.title, "desc", k.desc, "count", k.all.get().size()));
	return(ret);
    }

    /* A kind's entries by name, as text for the answer to a command. */
    synchronized String list(String id) {
	List<Entry> es = kind(id).all.get();
	es.sort(Comparator.comparing((Entry e) -> e.name.toLowerCase()).thenComparing(e -> e.detail));
	List<Object> ret = new ArrayList<>();
	for(Entry e : es)
	    ret.add(Json.map("key", e.key, "name", e.name, "detail", e.detail, "icon", e.icon, "fixed", e.fixed));
	return(Json.write(ret));
    }

    synchronized String forget(String id, List<?> keys) {
	Kind k = kind(id);
	Set<String> gone = new LinkedHashSet<>();
	for(Entry e : k.all.get()) {
	    if(!keys.contains(e.key))
		continue;
	    if(e.fixed)
		throw(new IllegalArgumentException(e.name + " (" + e.detail + ") comes with the client and can't be deleted"));
	    gone.add(e.key);
	}
	if(gone.isEmpty())
	    throw(new IllegalStateException("Already gone from this computer"));
	k.drop.accept(gone);
	Trees.reload();
	ToolLib.reload();
	FullLooks.reload();
	Cookbook.reload();
	Ledger.reload();
	LedgerTabs.cat = null;
	return("Deleted " + gone.size() + " from " + k.title + (!app.gamesopen() ? "" : ". A game open on this computer may use it until it is closed"));
    }
}
