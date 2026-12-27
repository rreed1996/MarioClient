package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import haven.sched.Json;
import java.util.*;

/*
 * recipes do=all|learn|walk|new area= only= relearn=no thorough=no
 * learn: opens every recipe of the craft menu and records what its craft window shows
 *        (ingredients, optional ones, results, tools, quality skills). Uses no materials.
 * walk:  goes through the Storage areas (containers and barrels, never stockpiles) and the Milk source and Drinking hub areas (barrels and cisterns) with
 *        craft windows open and records which kinds in storage the game accepts for each
 *        ingredient: an item by the mark the game puts on it, a barrel's contents by the
 *        ingredient's count rising while the barrel's window is open.
 * new:   reads new recipes, then walks only to the containers that held a kind of item not
 *        shown to the recipes yet when they were last opened (Ledger's stock records).
 * Data in Recipes.
 */
public class RecipeBot extends Bot {
    /* A recipe in this character's craft menu. */
    static class Entry {
	String id, name, menu;
	String[] ad;
	MenuGrid.Pagina pag;
    }

    private Map<String, Recipes.Fit> fits;
    private Map<String, Set<String>> tested;
    private final Map<String, int[]> baseline = new HashMap<>();
    /* The recipes this character can open, and per ingredient the recipe to show a liquid with where the
     * usual one is already filled by what the character carries (null: none asks for more than is carried). */
    private List<Recipes.Recipe> mine = new ArrayList<>();
    private final Map<String, Recipes.Recipe> larger = new HashMap<>();
    private boolean dirty = false;
    private final Set<Long> visited = new HashSet<>();
    /* How long after a recipe is shown its marks may still arrive. */
    private static final long LAG = 1500;
    private int newfits = 0, opened = 0, barrels = 0, skipped = 0;
    /* Ingredients something in the character's own inventory is used for first: not checkable this run. */
    private final Set<String> masked = new HashSet<>();

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String what = arg(args, "do", "all").toLowerCase();
	boolean relearn = arg(args, "relearn", "no").toLowerCase().startsWith("y");
	boolean thorough = arg(args, "thorough", "no").toLowerCase().startsWith("y");
	String only = rest(args, "only").trim().toLowerCase();
	String area = rest(args, "area").trim();
	List<String> report = new ArrayList<>();
	try {
	    List<Entry> menu = craftable(ctx);
	    if(menu.isEmpty())
		throw(new IllegalStateException("No recipes found in the craft menu"));
	    if(!what.equals("walk"))
		report.add(learn(ctx, menu, relearn));
	    if(!what.equals("learn"))
		report.add(walk(ctx, menu, area, only, thorough, what.equals("new")));
	} finally {
	    closecraft(ctx);
	    if(dirty)
		save();
	}
	List<String> post = new ArrayList<>(Notify.titled("\uD83D\uDCD6", "Recipes"));
	post.addAll(report);
	Notify.post("recipes", post);
    }

    /* The craft menu */

    /* Every recipe in the character's menu: a button whose action starts with "craft". */
    static List<Entry> craftable(BotContext ctx) {
	List<Entry> ret = new ArrayList<>();
	long end = System.currentTimeMillis() + 10000;
	while(true) {
	    ctx.check();
	    boolean loading = false;
	    ret.clear();
	    synchronized(ctx.ui) {
		MenuGrid menu = ctx.gui.menu;
		if(menu == null)
		    throw(new IllegalStateException("The action menu isn't there yet"));
		List<MenuGrid.Pagina> pags;
		synchronized(menu.paginae) {
		    pags = new ArrayList<>(menu.paginae);
		}
		for(MenuGrid.Pagina p : pags) {
		    try {
			Resource.AButton a = p.button().act();
			if((a == null) || (a.ad == null) || (a.ad.length < 2) || !a.ad[0].equals("craft"))
			    continue;
			Entry e = new Entry();
			e.pag = p;
			e.ad = a.ad;
			e.id = a.ad[a.ad.length - 1];
			e.name = a.name;
			e.menu = path(p);
			ret.add(e);
		    } catch(Loading l) {
			loading = true;
		    } catch(RuntimeException x) {
		    }
		}
	    }
	    if(!loading || (System.currentTimeMillis() > end))
		break;
	    ctx.sleep(200);
	}
	ret.sort(Comparator.comparing((Entry e) -> e.menu).thenComparing(e -> e.name));
	return(ret);
    }

    /* The menu pages above a recipe: "Craft > Food > Baking". */
    private static String path(MenuGrid.Pagina p) {
	LinkedList<String> l = new LinkedList<>();
	MenuGrid.Pagina at = p.parent();
	for(int i = 0; (at != null) && (i < 8); i++) {
	    l.addFirst(at.button().name());
	    at = at.parent();
	}
	return(String.join(" > ", l));
    }

    static Makewindow craftwnd(BotContext ctx) {
	synchronized(ctx.ui) {
	    for(Makewindow m : ctx.gui.children(Makewindow.class))
		return(m);
	}
	return(null);
    }

    /* Closes the craft window and goes on once the game has taken it away. */
    static void closecraft(BotContext ctx) {
	Makewindow m = craftwnd(ctx);
	if(m == null)
	    return;
	synchronized(ctx.ui) {
	    m.wdgmsg("close");
	}
	ctx.waitfor(() -> craftwnd(ctx) == null, 3000);
    }

    /* Every ingredient and result has its resource and name. */
    private static boolean loaded(BotContext ctx, Makewindow m) {
	synchronized(ctx.ui) {
	    if(m.outputs.isEmpty())
		return(false);
	    for(Makewindow.Input in : m.inputs) {
		if(part(in.spec) == null)
		    return(false);
	    }
	    for(Makewindow.SpecWidget out : m.outputs) {
		if(part(out.spec) == null)
		    return(false);
	    }
	}
	return(true);
    }

    /* Off once an ingredient's data didn't give its kind: the plain resource is recorded from then on. */
    private static volatile boolean kinds = true;

    /* A craft window's ingredient or result; null while its resource or name loads. */
    private static Recipes.Part part(Makewindow.Spec sp) {
	try {
	    ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, sp.info());
	    if((sp.item == null) || (nm == null) || (nm.str == null) || (nm.str.text == null) || nm.str.text.isEmpty())
		return(null);
	    /* Meat is one resource for every kind: the kind is in its data, as with items. */
	    String res = sp.item.res.get().name;
	    if(kinds)
		res = ItemKind.of(res, sp.item.sdt, sp.context(Session.class));
	    return(new Recipes.Part(res, nm.str.text.trim(), sp.num, sp.opt()));
	} catch(Loading l) {
	    return(null);
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    private static String shape(BotContext ctx, Makewindow m) {
	synchronized(ctx.ui) {
	    return(m.inputs.size() + "/" + m.outputs.size() + "/" + m.tools.size() + "/" + m.qmod.size());
	}
    }

    /*
     * Opens e's craft window: a new window, every name in it loaded, and its parts no longer
     * changing (the tools and quality skills come in messages of their own, with nothing that
     * marks the last one). Null if it didn't open.
     */
    static Makewindow open(BotContext ctx, Entry e) {
	Makewindow before = craftwnd(ctx);
	synchronized(ctx.ui) {
	    e.pag.button().use(new MenuGrid.Interaction(1, 0));
	}
	ctx.touch();
	Makewindow[] got = {null};
	ctx.waitfor(() -> {
		Makewindow m = craftwnd(ctx);
		if((m != null) && (m != before))
		    got[0] = m;
		return(got[0] != null);
	    }, 4000);
	Makewindow m = got[0];
	if(m == null)
	    return(null);
	if(!ctx.waitfor(() -> loaded(ctx, m), kinds ? 3000 : 6000)) {
	    if(!kinds)
		return(null);
	    kinds = false;
	    if(!ctx.waitfor(() -> loaded(ctx, m), 3000)) {
		kinds = true;
		return(null);
	    }
	    ctx.log("Recipes: an ingredient of %s doesn't say its kind the way items do; kinds of meat are not told apart in this run", m.rcpnm);
	}
	String last = shape(ctx, m);
	long still = System.currentTimeMillis(), end = still + 2000;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(50);
	    String now = shape(ctx, m);
	    if(!now.equals(last)) {
		last = now;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 250) {
		break;
	    }
	}
	return(m);
    }

    /*
     * Opens e's craft window for the storage walk, where only its ingredients' places matter: the new
     * window with its ingredients, without closing the one before or waiting for names and tools.
     */
    static Makewindow show(BotContext ctx, Entry e) {
	Makewindow before = craftwnd(ctx);
	synchronized(ctx.ui) {
	    e.pag.button().use(new MenuGrid.Interaction(1, 0));
	}
	ctx.touch();
	Makewindow[] got = {null};
	ctx.waitfor(() -> {
		Makewindow m = craftwnd(ctx);
		if((m != null) && (m != before) && !m.outputs.isEmpty())
		    got[0] = m;
		return(got[0] != null);
	    }, 4000);
	return(got[0]);
    }

    /* The marks on inv's items, by kind, once they have stopped changing for 200 ms (at most 1.5 s). */
    private static Map<String, Set<Integer>> settledmarks(BotContext ctx, Inventory inv) {
	Map<String, Set<Integer>> mk = marks(ctx, inv);
	long still = System.currentTimeMillis(), end = still + 1500;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(50);
	    Map<String, Set<Integer>> now = marks(ctx, inv);
	    if(!now.equals(mk)) {
		mk = now;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 200) {
		break;
	    }
	}
	return(mk);
    }

    /* The ingredient counts of m once they have stopped changing for 200 ms (at most 1.5 s). */
    private static int[] settledcounts(BotContext ctx, Makewindow m) {
	int[] c = counts(ctx, m);
	long still = System.currentTimeMillis(), end = still + 1500;
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(50);
	    int[] now = counts(ctx, m);
	    if(!Arrays.equals(now, c)) {
		c = now;
		still = System.currentTimeMillis();
	    } else if(System.currentTimeMillis() - still >= 200) {
		break;
	    }
	}
	return(c);
    }

    /* An item's resource without the small/ folder some recipes and items name it by. */
    static String plainres(String res) {
	return(res.replace("/small/", "/"));
    }

    private static List<String> names(BotContext ctx, List<Indir<Resource>> rs) {
	List<String> ret = new ArrayList<>();
	List<Indir<Resource>> l;
	synchronized(ctx.ui) {
	    l = new ArrayList<>(rs);
	}
	for(Indir<Resource> r : l) {
	    String[] nm = {null};
	    ctx.waitfor(() -> {
		    Resource res = r.get();
		    Resource.Tooltip tt = res.layer(Resource.tooltip);
		    nm[0] = ((tt != null) && (tt.t != null) && !tt.t.isEmpty()) ? tt.t : res.name;
		    return(true);
		}, 3000);
	    if(nm[0] != null)
		ret.add(nm[0]);
	}
	return(ret);
    }

    /* Learning the recipes */

    /* Recorded before ingredients made of layers (meat) were told apart: read again. */
    private static boolean plainlayered(Recipes.Recipe r) {
	for(Recipes.Part p : r.in) {
	    if(ItemKind.any(p.res))
		return(true);
	}
	for(Recipes.Part p : r.out) {
	    if(ItemKind.any(p.res))
		return(true);
	}
	return(false);
    }

    private String learn(BotContext ctx, List<Entry> menu, boolean relearn) {
	Map<String, Recipes.Recipe> have = Recipes.all();
	List<Recipes.Recipe> batch = new ArrayList<>();
	List<String> failed = new ArrayList<>();
	int done = 0, already = 0;
	ctx.log("Recipes: %d recipes in the craft menu, %d already recorded", menu.size(), have.size());
	for(Entry e : menu) {
	    ctx.check();
	    Recipes.Recipe was = have.get(e.id);
	    if(!relearn && (was != null) && !was.out.isEmpty() && !plainlayered(was)) {
		already++;
		continue;
	    }
	    ctx.note("Reading recipe %s (%d of %d)", e.name, done + already + failed.size() + 1, menu.size());
	    Makewindow m = open(ctx, e);
	    if(m == null) {
		failed.add(e.name);
		continue;
	    }
	    Recipes.Recipe r = new Recipes.Recipe(e.id);
	    r.name = e.name;
	    r.menu = e.menu;
	    r.act = e.ad;
	    r.who = (ctx.gui.chrid == null) ? "" : ctx.gui.chrid;
	    r.seen = System.currentTimeMillis();
	    boolean ok = true;
	    synchronized(ctx.ui) {
		for(Makewindow.Input in : m.inputs) {
		    Recipes.Part p = part(in.spec);
		    ok &= (p != null);
		    if(p != null) r.in.add(p);
		}
		for(Makewindow.SpecWidget out : m.outputs) {
		    Recipes.Part p = part(out.spec);
		    ok &= (p != null);
		    if(p != null) r.out.add(p);
		}
	    }
	    if(!ok) {
		failed.add(e.name);
		continue;
	    }
	    r.tools.addAll(names(ctx, m.tools));
	    r.qmod.addAll(names(ctx, m.qmod));
	    batch.add(r);
	    done++;
	    if(batch.size() >= 25) {
		Recipes.put(batch);
		batch.clear();
	    }
	}
	if(!batch.isEmpty())
	    Recipes.put(batch);
	closecraft(ctx);
	if(!failed.isEmpty())
	    ctx.log("Recipes: %d craft window(s) didn't open or load: %s", failed.size(), String.join(", ", failed));
	String s = String.format("Read %d recipe(s) from the craft menu (%d already recorded%s). %d recorded in all.", done, already,
				 failed.isEmpty() ? "" : (", " + failed.size() + " didn't open"), Recipes.all().size());
	ctx.log("Recipes: %s", s);
	return(s);
    }

    /* What fits what */

    private void save() {
	Recipes.savefits(fits);
	Recipes.savetested(tested);
	dirty = false;
    }

    private void addfit(BotContext ctx, String res, String name, String kind) {
	Recipes.Fit f = fits.get(res);
	if(f == null)
	    fits.put(res, f = new Recipes.Fit(res, name));
	if(f.kinds.add(kind)) {
	    newfits++;
	    dirty = true;
	    if(!kind.equals(res))
		ctx.log("Recipes: %s counts as %s", Recipes.kindname(kind), name);
	}
    }

    /* The name of what an item holds (a bucket of water), or null. */
    private static String contentsname(WItem w) {
	try {
	    for(ItemInfo inf : w.item.info()) {
		if(inf instanceof ItemInfo.Contents) {
		    ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, ((ItemInfo.Contents)inf).sub);
		    if((nm != null) && (nm.str != null))
			return(liquidname(Collections.singletonList(nm.str.text)));
		}
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	}
	return(null);
    }

    /* What an item in storage is, for the lists: its kind, or what it holds. */
    private static String kindof(WItem w) {
	String c = contentsname(w);
	if((c != null) && !c.isEmpty())
	    return(Recipes.LIQUID + c);
	return(BotContext.itemname(w));
    }

    /* "17.65 l of Water" -> "Water": the words after the amount. */
    static String liquidname(List<String> texts) {
	for(String t : texts) {
	    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*[0-9][0-9.,]*\\s*\\S*\\s+of\\s+(.+?)\\s*$").matcher(t);
	    if(m.find())
		return(m.group(1));
	}
	for(String t : texts) {
	    if(!t.trim().isEmpty() && !t.matches(".*[0-9].*"))
		return(t.trim());
	}
	return(texts.isEmpty() ? "" : texts.get(0).trim());
    }

    /* The marks the game put on the items of inv for the open recipe: item -> ingredient places. */
    private static Map<String, Set<Integer>> marks(BotContext ctx, Inventory inv) {
	Map<String, Set<Integer>> ret = new TreeMap<>();
	String key = GameFacts.s("info.craftprep");
	for(WItem w : ctx.items(inv)) {
	    String k = kindof(w);
	    if(k == null)
		continue;
	    /* A stack is marked on the items inside it. */
	    List<GItem> its = new ArrayList<>();
	    its.add(w.item);
	    synchronized(ctx.ui) {
		Widget c = w.item.contents;
		if(c != null) {
		    for(Widget ch = c.child; ch != null; ch = ch.next) {
			if(ch instanceof GItem)
			    its.add((GItem)ch);
		    }
		}
	    }
	    for(GItem it : its) {
		for(Object[] e : ActionLog.rawentries(it)) {
		    if(key.equals(e[0]) && (e.length >= 2) && (e[1] instanceof Number))
			ret.computeIfAbsent(k, x -> new TreeSet<>()).add(((Number)e[1]).intValue());
		}
	    }
	}
	return(ret);
    }

    private static int[] counts(BotContext ctx, Makewindow m) {
	synchronized(ctx.ui) {
	    int[] ret = new int[m.inputs.size()];
	    for(int i = 0; i < ret.length; i++)
		ret[i] = m.inputs.get(i).using;
	    return(ret);
	}
    }

    private static Set<String> resof(Recipes.Recipe r) {
	Set<String> ret = new HashSet<>();
	for(Recipes.Part p : r.in)
	    ret.add(p.res);
	return(ret);
    }

    /* The fewest recipes (greedily) whose ingredients cover every resource of want. */
    static List<Recipes.Recipe> cover(Collection<Recipes.Recipe> from, Set<String> want) {
	Set<String> left = new HashSet<>(want);
	List<Recipes.Recipe> pool = new ArrayList<>(from), ret = new ArrayList<>();
	while(!left.isEmpty()) {
	    Recipes.Recipe best = null;
	    int bn = 0;
	    for(Recipes.Recipe r : pool) {
		int n = 0;
		for(String res : resof(r)) {
		    if(left.contains(res))
			n++;
		}
		if(n > bn) {
		    bn = n;
		    best = r;
		}
	    }
	    if(best == null)
		break;
	    ret.add(best);
	    pool.remove(best);
	    left.removeAll(resof(best));
	}
	return(ret);
    }

    /* The stock record key of a container (as Ledger keeps it), or null while it loads. */
    private static String stockkey(BotContext ctx, Gob g) {
	try {
	    return(ctx.lc.loc(g.rc).encode() + "|" + BotContext.resname(g));
	} catch(Loading l) {
	    return(null);
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    /* The containers (by stock record key) that held a kind not yet shown to every ingredient of groups, and their areas. */
    private Set<String> pending(Set<String> groups, Set<String> areas) {
	Set<String> ret = new HashSet<>();
	for(Map.Entry<String, Map<String, Object>> e : Ledger.stock().entrySet()) {
	    for(String k : Json.obj(e.getValue().get("items")).keySet()) {
		Set<String> t = tested.get(k);
		if((t == null) || !t.containsAll(groups)) {
		    ret.add(e.getKey());
		    Object a = e.getValue().get("area");
		    if(a != null)
			areas.add(a.toString());
		    break;
		}
	    }
	}
	return(ret);
    }

    private String walk(BotContext ctx, List<Entry> menu, String area, String only, boolean thorough, boolean newonly) {
	Map<String, Entry> entries = new HashMap<>();
	for(Entry e : menu)
	    entries.put(e.id, e);
	/* Only recipes this character can open, and those the filter names. */
	List<Recipes.Recipe> rs = new ArrayList<>();
	for(Recipes.Recipe r : Recipes.all().values()) {
	    if(!entries.containsKey(r.id))
		continue;
	    if(!only.isEmpty() && !(r.menu + " " + r.name).toLowerCase().contains(only))
		continue;
	    rs.add(r);
	}
	if(rs.isEmpty())
	    throw(new IllegalStateException(only.isEmpty() ? "No recipes recorded yet: run the job with do=learn first" : ("No recorded recipe has \"" + only + "\" in its menu or name")));
	fits = Recipes.fits();
	tested = Recipes.tested();
	/* Every ingredient, and those that may take several kinds: an ingredient named by an item the game
	 * has shown as itself takes that item; the rest (Milk, Block of Wood) are tried against storage. */
	Set<String> known = new HashSet<>();
	for(String k : Ledger.items().keySet())
	    known.add(plainres(k));
	Map<String, String> allin = new LinkedHashMap<>();
	Set<String> groups = new TreeSet<>();
	for(Recipes.Recipe r : rs) {
	    for(Recipes.Part p : r.in) {
		allin.put(p.res, p.name);
		if(thorough || !known.contains(plainres(p.res)))
		    groups.add(p.res);
	    }
	}
	List<Recipes.Recipe> cover = cover(rs, groups);
	mine = rs;
	ctx.log("Recipes: %d recipes use %d different ingredients; %d of them may take several kinds, shown to storage with %d recipes",
		rs.size(), allin.size(), groups.size(), cover.size());
	Set<String> pendareas = new HashSet<>();
	Set<String> pend = newonly ? pending(groups, pendareas) : null;
	if(newonly && pend.isEmpty()) {
	    String s = "Storage walk: no container is known to hold an item that hasn't been checked.";
	    ctx.log("Recipes: %s", s);
	    return(s);
	}
	List<Areas.Area> todo = new ArrayList<>();
	for(Areas.Area a : ctx.mgr().areas.all()) {
	    if(newonly && !pendareas.contains(a.name))
		continue;
	    if(!area.isEmpty()) {
		if(a.name.equalsIgnoreCase(area))
		    todo.add(a);
		continue;
	    }
	    String kind = Areas.storagekind(a);
	    if(((kind != null) && !kind.equals(Areas.KPILES) && !kind.equals(Areas.KLIFT)) || liquidarea(a) || a.has(Mill.GRANARY, null))
		todo.add(a);
	}
	if(todo.isEmpty())
	    throw(new IllegalStateException(area.isEmpty() ? "No Storage areas with containers or barrels" : ("No area named " + area)));
	int visited = 0;
	List<String> unreached = new ArrayList<>();
	for(Areas.Area a : todo) {
	    ctx.check();
	    Area tiles;
	    try {
		tiles = ctx.arrive(a);
	    } catch(BotContext.Stopped s) {
		throw(s);
	    } catch(RuntimeException e) {
		ctx.log("Recipes: couldn't get to %s (%s); going on", a.name, e.getMessage());
		unreached.add(a.name);
		continue;
	    }
	    if(tiles == null) {
		unreached.add(a.name);
		continue;
	    }
	    visited++;
	    containers(ctx, a, tiles, entries, cover, groups, allin, pend);
	    barrels(ctx, a, tiles, entries, cover, groups);
	    if(a.has(Mill.GRANARY, null))
		granary(ctx, a, tiles, entries, cover, groups, allin);
	    if(dirty)
		save();
	}
	closecraft(ctx);
	int ngroups = 0;
	for(String g : groups) {
	    Recipes.Fit f = fits.get(g);
	    if((f != null) && !f.kinds.isEmpty())
		ngroups++;
	}
	String s = String.format("Storage walk: %d of %d area(s), %d container(s) and %d barrel(s) opened%s. %d new match(es); %d of %d open ingredients have something in storage.",
				 visited, todo.size(), opened, barrels, (skipped > 0) ? (", " + skipped + " didn't open") : "", newfits, ngroups, groups.size());
	if(!unreached.isEmpty())
	    s += " Not reached: " + String.join(", ", unreached) + ".";
	ctx.log("Recipes: %s", s);
	return(s);
    }

    /* The cover recipes that hold an ingredient of need. */
    private static List<Recipes.Recipe> showing(List<Recipes.Recipe> cover, Set<String> need) {
	List<Recipes.Recipe> ret = new ArrayList<>();
	for(Recipes.Recipe r : cover) {
	    for(String res : resof(r)) {
		if(need.contains(res)) {
		    ret.add(r);
		    break;
		}
	    }
	}
	return(ret);
    }

    private void containers(BotContext ctx, Areas.Area a, Area tiles, Map<String, Entry> entries, List<Recipes.Recipe> cover, Set<String> groups, Map<String, String> allin, Set<String> pend) {
	List<Gob> left = new ArrayList<>(ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Storing.DEFCONTAINERS)).and(g -> !FullLooks.looksempty(g))));
	/* Areas overlap: a container is opened once a run. */
	left.removeIf(g -> !visited.add(g.id));
	/* Only the containers that held something unchecked. */
	if(pend != null)
	    left.removeIf(g -> !pend.contains(stockkey(ctx, g)));
	while(!left.isEmpty()) {
	    ctx.check();
	    Gob c = ctx.nearest(left);
	    left.remove(c);
	    /* No craft window while walking up and opening: its marks belong to one container at a time. */
	    closecraft(ctx);
	    Inventory inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		skipped++;
		continue;
	    }
	    opened++;
	    Storing.waitloaded(ctx, inv);
	    /* A bucket of water is water to the recipes, and a bucket to the list of items still to check. */
	    Set<String> kinds = new TreeSet<>(), plain = new TreeSet<>();
	    for(WItem w : ctx.items(inv)) {
		String k = kindof(w), pk = BotContext.itemname(w);
		if(k != null)
		    kinds.add(k);
		if(pk != null)
		    plain.add(pk);
	    }
	    plain.addAll(kinds);
	    FullLooks.sawcontents(c, kinds.isEmpty());
	    /* An ingredient named by this very item. */
	    for(String k : kinds) {
		for(Map.Entry<String, String> in : allin.entrySet()) {
		    if(plainres(in.getKey()).equals(plainres(k)))
			addfit(ctx, in.getKey(), in.getValue(), k);
		}
	    }
	    Set<String> need = new HashSet<>();
	    for(String k : plain) {
		Set<String> t = tested.get(k);
		for(String g : groups) {
		    if((t == null) || !t.contains(g))
			need.add(g);
		}
	    }
	    need.removeAll(masked);
	    if(!need.isEmpty()) {
		ctx.note("Showing %d kind(s) in the %s at %s (%s) to the recipes", kinds.size(), Inv.shortname(BotContext.resname(c)), c.rc, a.name);
		inv = showto(ctx, c, inv, kinds, plain, need, cover, groups, entries);
		if(inv == null)
		    continue;
	    }
	    ctx.closewait(inv);
	    /* Kept as it goes: a run stopped midway loses nothing. */
	    if(dirty)
		save();
	}
    }

    /*
     * A granary: one stack is taken out of each slot (its Take button with nothing carried), the window
     * closed, the stack shown each recipe alone from the inventory, and put back by right-clicking the
     * slot with the stack held.
     */
    private void granary(BotContext ctx, Areas.Area a, Area tiles, Map<String, Entry> entries, List<Recipes.Recipe> cover, Set<String> groups, Map<String, String> allin) {
	closecraft(ctx);
	Window w = MillBot.opengranary(ctx, tiles);
	if(w == null) {
	    ctx.log("Recipes: the granary in %s didn't open", a.name);
	    skipped++;
	    return;
	}
	opened++;
	int n = MillBot.slots(ctx, w).size();
	Set<String> seen = new HashSet<>();
	for(int i = 0; i < n; i++) {
	    ctx.check();
	    if(w == null)
		w = MillBot.opengranary(ctx, tiles);
	    if(w == null)
		return;
	    List<MillBot.Slot> sl = MillBot.slots(ctx, w);
	    if((i >= sl.size()) || sl.get(i).empty() || !seen.add(sl.get(i).label.replaceAll("^[0-9.,]+\\s*\\S+\\s+of\\s+", "")))
		continue;
	    if(ctx.freeslots(ctx.maininv()) == 0) {
		ctx.log("Recipes: no room in the inventory to check the granary's contents");
		break;
	    }
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    final MillBot.Slot from = sl.get(i);
	    synchronized(ctx.ui) {from.w.wdgmsg("take");}
	    if(!ctx.waitfor(() -> ctx.items(ctx.maininv()).size() > before.size(), 4000)) {
		ctx.log("Recipes: the granary gave nothing from \"%s\"", from.label);
		continue;
	    }
	    WItem got = null;
	    for(WItem it : ctx.items(ctx.maininv())) {
		if(!before.contains(it))
		    got = it;
	    }
	    final WItem item = got;
	    ctx.waitfor(() -> kindof(item) != null, 2000);
	    String k = kindof(item), pk = BotContext.itemname(item);
	    ctx.closewait(w);
	    w = null;
	    if(k != null) {
		for(Map.Entry<String, String> in : allin.entrySet()) {
		    if(plainres(in.getKey()).equals(plainres(k)))
			addfit(ctx, in.getKey(), in.getValue(), k);
		}
		Set<String> need = new HashSet<>();
		Set<String> t = tested.get(k);
		for(String g : groups) {
		    if((t == null) || !t.contains(g))
			need.add(g);
		}
		need.removeAll(masked);
		if(!need.isEmpty()) {
		    ctx.note("Checking %s from the granary in %s against %d ingredient(s)", Recipes.kindname(k), a.name, need.size());
		    Set<String> shown = new HashSet<>();
		    for(Recipes.Recipe x : showing(cover, need)) {
			ctx.check();
			closecraft(ctx);
			ctx.waitfor(() -> marks(ctx, ctx.maininv()).isEmpty(), 1500);
			if(open(ctx, entries.get(x.id)) == null)
			    continue;
			ctx.waitfor(() -> !marks(ctx, ctx.maininv()).isEmpty(), LAG);
			Map<String, Set<Integer>> mine = settledmarks(ctx, ctx.maininv());
			for(int idx = 0; idx < x.in.size(); idx++) {
			    String ing = x.in.get(idx).res;
			    if(!need.contains(ing))
				continue;
			    Set<Integer> s = mine.get(k);
			    if((s != null) && s.contains(idx))
				addfit(ctx, ing, x.in.get(idx).name, k);
			    /* Something else carried took its place: left unchecked. */
			    if((s != null) && s.contains(idx) || !at(mine, idx))
				shown.add(ing);
			}
		    }
		    closecraft(ctx);
		    if(!tested.containsKey(k))
			dirty = true;
		    if(tested.computeIfAbsent(k, z -> new TreeSet<>()).addAll(shown))
			dirty = true;
		    if((pk != null) && !pk.equals(k) && tested.computeIfAbsent(pk, z -> new TreeSet<>()).addAll(shown))
			dirty = true;
		}
	    }
	    /* Back into its slot. */
	    w = MillBot.opengranary(ctx, tiles);
	    boolean back = false;
	    if(w != null) {
		List<MillBot.Slot> again = MillBot.slots(ctx, w);
		if(i < again.size()) {
		    ctx.take(item);
		    if(ctx.waitfor(ctx::holding, 3000)) {
			final MillBot.Slot to = again.get(i);
			synchronized(ctx.ui) {to.w.wdgmsg("itemiact", 0);}
			back = ctx.waitfor(() -> !ctx.holding(), 4000);
			if(!back)
			    ctx.putback();
		    }
		}
	    }
	    if(!back)
		ctx.log("Recipes: couldn't put the %s back into the granary; it stays in the inventory", (k == null) ? "stack" : Recipes.kindname(k));
	    if(dirty)
		save();
	}
	if(w != null)
	    ctx.closewait(w);
    }

    private static int numof(Recipes.Recipe r, String res) {
	int n = 0;
	for(Recipes.Part p : r.in) {
	    if(p.res.equals(res))
		n = Math.max(n, p.num);
	}
	return(n);
    }

    /* Milk source and Drinking hub areas: barrels and cisterns of milk and water. */
    private static boolean liquidarea(Areas.Area a) {
	for(String sp : a.specs) {
	    String r = Areas.rolename(sp);
	    if(r.equals(Areas.MILK) || r.equals(Areas.DRINKHUB))
		return(true);
	}
	return(false);
    }

    private boolean known(String ing, String kind) {
	Recipes.Fit f = fits.get(ing);
	return((f != null) && f.kinds.contains(kind));
    }

    private static boolean has(Map<String, Set<String>> m, String k, String v) {
	Set<String> s = m.get(k);
	return((s != null) && s.contains(v));
    }

    private static boolean at(Map<String, Set<Integer>> mk, int idx) {
	for(Set<Integer> s : mk.values()) {
	    if(s.contains(idx))
		return(true);
	}
	return(false);
    }

    /*
     * Shows the recipes to the open container inv of c and records what its kinds count as. Returns the
     * container's inventory, open (it is opened again after a kind was checked alone), or null if it
     * could not be opened again.
     *
     * The marks of a recipe come a moment after its window, often when the next recipe is already up. So
     * a mark is not taken as the shown recipe's: it names the recipes shown just before it as the ones
     * to read again, each alone, and only that reading is recorded.
     *
     * The game marks only what it would use, the first thing that fits. So where one kind is marked for
     * an ingredient, the other kinds beside it are not thereby known not to fit: each of those is taken
     * into the inventory and shown the recipe alone, the container closed, and put back.
     */
    private Inventory showto(BotContext ctx, Gob c, Inventory inv, Set<String> kinds, Set<String> plain, Set<String> need,
			     List<Recipes.Recipe> cover, Set<String> groups, Map<String, Entry> entries) {
	Map<String, Set<String>> no = new HashMap<>();
	/* Kind -> ingredient -> a recipe to check it with, alone. */
	Map<String, Map<String, Recipes.Recipe>> alone = new TreeMap<>();
	Set<String> ownno = new HashSet<>();
	Deque<Object[]> recent = new ArrayDeque<>();
	List<Recipes.Recipe> list = showing(cover, need);
	for(int i = 0; i <= list.size(); i++) {
	    ctx.check();
	    Inventory cur = inv;
	    Map<String, Set<Integer>> mk, own;
	    if(i < list.size()) {
		Recipes.Recipe r = list.get(i);
		if(show(ctx, entries.get(r.id)) == null)
		    continue;
		recent.add(new Object[] {r, System.currentTimeMillis()});
		mk = marks(ctx, cur);
	    } else {
		/* The last recipes' marks may still be on their way. */
		mk = settledmarks(ctx, cur);
	    }
	    own = marks(ctx, ctx.maininv());
	    long now = System.currentTimeMillis();
	    while(!recent.isEmpty() && (now - (Long)recent.peekFirst()[1] > LAG))
		recent.removeFirst();
	    if(mk.isEmpty() && own.isEmpty())
		continue;
	    List<Recipes.Recipe> again = new ArrayList<>();
	    for(Object[] rc : recent) {
		Recipes.Recipe x = (Recipes.Recipe)rc[0];
		boolean open = false;
		for(int idx = 0; idx < x.in.size(); idx++) {
		    String ing = x.in.get(idx).res;
		    if(at(mk, idx)) {
			/* Read alone unless every kind here is already settled for this ingredient. */
			for(String k : kinds) {
			    if(!known(ing, k) && !has(no, k, ing) && !(alone.containsKey(k) && alone.get(k).containsKey(ing)))
				open = true;
			}
		    }
		    if(at(own, idx) && !masked.contains(ing) && !ownno.contains(ing))
			open = true;
		}
		if(open)
		    again.add(x);
	    }
	    if(again.isEmpty())
		continue;
	    for(Recipes.Recipe x : again) {
		ctx.check();
		closecraft(ctx);
		ctx.waitfor(() -> marks(ctx, cur).isEmpty() && marks(ctx, ctx.maininv()).isEmpty(), 1500);
		if(open(ctx, entries.get(x.id)) == null)
		    continue;
		ctx.waitfor(() -> !marks(ctx, cur).isEmpty() || !marks(ctx, ctx.maininv()).isEmpty(), LAG);
		Map<String, Set<Integer>> got = settledmarks(ctx, cur);
		Map<String, Set<Integer>> mine = marks(ctx, ctx.maininv());
		for(int idx = 0; idx < x.in.size(); idx++) {
		    String ing = x.in.get(idx).res;
		    boolean any = at(got, idx), carried = at(mine, idx);
		    if(carried) {
			if(masked.add(ing))
			    ctx.log("Recipes: something the character carries is used first as %s, so storage can't be checked for it this run", x.in.get(idx).name);
		    } else {
			ownno.add(ing);
		    }
		    for(String k : kinds) {
			Set<Integer> s = got.get(k);
			if((s != null) && s.contains(idx))
			    addfit(ctx, ing, x.in.get(idx).name, k);
			else if(known(ing, k))
			    continue;
			else if(carried)
			    continue;
			else if(any)
			    alone.computeIfAbsent(k, z -> new TreeMap<>()).putIfAbsent(ing, x);
			else
			    no.computeIfAbsent(k, z -> new HashSet<>()).add(ing);
		    }
		}
	    }
	    closecraft(ctx);
	    ctx.waitfor(() -> marks(ctx, cur).isEmpty(), 1500);
	    recent.clear();
	}
	closecraft(ctx);
	/* Kind -> ingredients that stay unchecked for it. */
	Map<String, Set<String>> open = new HashMap<>();
	for(Map.Entry<String, Map<String, Recipes.Recipe>> e : alone.entrySet()) {
	    String k = e.getKey();
	    Map<String, Recipes.Recipe> todo = new TreeMap<>(e.getValue());
	    todo.keySet().removeIf(ing -> known(ing, k) || masked.contains(ing));
	    if(todo.isEmpty())
		continue;
	    ctx.check();
	    Inventory from = inv;
	    WItem sample = null;
	    for(WItem w : ctx.items(from)) {
		if(k.equals(kindof(w))) {
		    sample = w;
		    break;
		}
	    }
	    if((sample == null) || (ctx.fitcount(ctx.maininv(), BotContext.itemsize(sample)) == 0)) {
		if(sample != null)
		    ctx.log("Recipes: no room in the inventory to check %s alone", Recipes.kindname(k));
		open.computeIfAbsent(k, z -> new HashSet<>()).addAll(todo.keySet());
		continue;
	    }
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    ctx.transfer(sample);
	    if(!ctx.waitfor(() -> ctx.items(ctx.maininv()).size() > before.size(), 3000)) {
		open.computeIfAbsent(k, z -> new HashSet<>()).addAll(todo.keySet());
		continue;
	    }
	    ctx.closewait(from);
	    ctx.note("Checking %s alone against %d ingredient(s)", Recipes.kindname(k), todo.size());
	    Set<String> done = new HashSet<>();
	    for(Map.Entry<String, Recipes.Recipe> t : todo.entrySet()) {
		if(done.contains(t.getKey()))
		    continue;
		ctx.check();
		Recipes.Recipe x = t.getValue();
		closecraft(ctx);
		ctx.waitfor(() -> marks(ctx, ctx.maininv()).isEmpty(), 1500);
		if(open(ctx, entries.get(x.id)) == null) {
		    open.computeIfAbsent(k, z -> new HashSet<>()).add(t.getKey());
		    continue;
		}
		ctx.waitfor(() -> !marks(ctx, ctx.maininv()).isEmpty(), LAG);
		Map<String, Set<Integer>> mine = settledmarks(ctx, ctx.maininv());
		for(int idx = 0; idx < x.in.size(); idx++) {
		    String ing = x.in.get(idx).res;
		    if(!todo.containsKey(ing))
			continue;
		    Set<Integer> s = mine.get(k);
		    if((s != null) && s.contains(idx)) {
			addfit(ctx, ing, x.in.get(idx).name, k);
			done.add(ing);
		    } else if(at(mine, idx)) {
			/* Something else carried took its place. */
			open.computeIfAbsent(k, z -> new HashSet<>()).add(ing);
			done.add(ing);
		    } else if(x == todo.get(ing)) {
			done.add(ing);
		    }
		}
	    }
	    closecraft(ctx);
	    inv = ctx.opencontainer(c, 5000);
	    if(inv == null) {
		ctx.log("Recipes: couldn't open the %s again to put the %s back; it stays in the inventory", Inv.shortname(BotContext.resname(c)), Recipes.kindname(k));
		break;
	    }
	    Storing.waitloaded(ctx, inv);
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(before.contains(w))
		    continue;
		int n = ctx.items(ctx.maininv()).size();
		ctx.transfer(w);
		ctx.waitfor(() -> ctx.items(ctx.maininv()).size() < n, 3000);
	    }
	}
	/* Shown or not (a window that didn't open): not tried again for these kinds. */
	Set<String> shown = new HashSet<>(need);
	shown.retainAll(groups);
	for(String k : plain) {
	    Set<String> add = new HashSet<>(shown);
	    if(open.containsKey(k))
		add.removeAll(open.get(k));
	    if(inv == null) {
		/* The kinds still waiting to be checked alone. */
		Map<String, Recipes.Recipe> w = alone.get(k);
		if(w != null)
		    add.removeAll(w.keySet());
	    }
	    if(!tested.containsKey(k))
		dirty = true;
	    if(tested.computeIfAbsent(k, x -> new TreeSet<>()).addAll(add))
		dirty = true;
	}
	if(dirty)
	    save();
	return(inv);
    }

    /* A recipe's ingredient counts with no storage window open: what the character carries. */
    private int[] base(BotContext ctx, Recipes.Recipe r, Entry e) {
	int[] b = baseline.get(r.id);
	if(b != null)
	    return(b);
	Makewindow m = show(ctx, e);
	if(m == null)
	    return(null);
	b = settledcounts(ctx, m);
	baseline.put(r.id, b);
	return(b);
    }

    private void barrels(BotContext ctx, Areas.Area a, Area tiles, Map<String, Entry> entries, List<Recipes.Recipe> cover, Set<String> groups) {
	List<Gob> left = new ArrayList<>();
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    if(Barrels.filled(b) && visited.add(b.id))
		left.add(b);
	}
	Set<Long> cisterns = new HashSet<>();
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Swill.CISTERN)))) {
	    if(visited.add(c.id)) {
		left.add(c);
		cisterns.add(c.id);
	    }
	}
	Map<String, String> stock = new LinkedHashMap<>();
	for(String ln : Store.read(Recipes.LIQUIDS)) {
	    int t = ln.indexOf('\t');
	    if(t > 0)
		stock.put(ln.substring(0, t), ln.substring(t + 1));
	}
	boolean stockchanged = false;
	while(!left.isEmpty()) {
	    ctx.check();
	    Gob b = ctx.nearest(left);
	    left.remove(b);
	    boolean cistern = cisterns.contains(b.id);
	    String cap = GameFacts.s(cistern ? "win.cistern" : "win.barrel"), what = cistern ? "Cistern" : "Barrel";
	    String look = cistern ? null : Barrels.contents(b);
	    /* Barrels of different milks look alike and nothing on a cistern shows what it holds: the window is read once first. */
	    closecraft(ctx);
	    Window pre = Reach.openwnd(ctx, b, cap);
	    if(pre == null) {
		skipped++;
		continue;
	    }
	    ctx.waitfor(() -> !ctx.texts(pre).isEmpty(), 1500);
	    String nm = liquidname(ctx.texts(pre));
	    ctx.closewait(pre);
	    String key = Recipes.LIQUID + (nm.isEmpty() ? "?" : nm);
	    Set<String> t = tested.get(key);
	    Set<String> need = new HashSet<>();
	    for(String g : groups) {
		if((t == null) || !t.contains(g))
		    need.add(g);
	    }
	    List<Recipes.Recipe> show = new ArrayList<>(nm.isEmpty() ? Collections.<Recipes.Recipe>emptyList() : showing(cover, need));
	    /* Counts without the barrel first, while no storage window is open. */
	    Map<String, int[]> bases = new HashMap<>();
	    Set<String> carried = new HashSet<>();
	    for(Recipes.Recipe r : new ArrayList<>(show)) {
		ctx.check();
		int[] bs = base(ctx, r, entries.get(r.id));
		if(bs == null)
		    continue;
		bases.put(r.id, bs);
		/*
		 * A count stops at what the recipe asks for. Where the character's own milk or water already
		 * fills it, the barrel changes nothing: a recipe asking for more than is carried is shown too.
		 */
		for(int i = 0; (i < bs.length) && (i < r.in.size()); i++) {
		    Recipes.Part p = r.in.get(i);
		    if(!need.contains(p.res) || (bs[i] < p.num))
			continue;
		    if(!larger.containsKey(p.res)) {
			List<Recipes.Recipe> cands = new ArrayList<>();
			for(Recipes.Recipe x : mine) {
			    for(Recipes.Part xp : x.in) {
				if(xp.res.equals(p.res) && (xp.num > p.num)) {
				    cands.add(x);
				    break;
				}
			    }
			}
			cands.sort((x, y) -> Integer.compare(numof(y, p.res), numof(x, p.res)));
			Recipes.Recipe found = null;
			for(Recipes.Recipe x : cands.subList(0, Math.min(3, cands.size()))) {
			    int[] xb = base(ctx, x, entries.get(x.id));
			    if(xb == null)
				continue;
			    boolean free = false;
			    for(int j = 0; (j < xb.length) && (j < x.in.size()); j++) {
				if(x.in.get(j).res.equals(p.res) && (xb[j] < x.in.get(j).num))
				    free = true;
			    }
			    if(free) {
				found = x;
				break;
			    }
			}
			larger.put(p.res, found);
			if(found == null)
			    ctx.log("Recipes: the character carries enough %s for every recipe, so %ss can't be checked for it; put it away and run again", p.name, what.toLowerCase());
		    }
		    Recipes.Recipe x = larger.get(p.res);
		    if(x == null) {
			carried.add(p.res);
		    } else if(!bases.containsKey(x.id)) {
			show.add(x);
			bases.put(x.id, base(ctx, x, entries.get(x.id)));
		    }
		}
	    }
	    closecraft(ctx);
	    Window w = Reach.openwnd(ctx, b, cap);
	    if(w == null) {
		skipped++;
		continue;
	    }
	    barrels++;
	    ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
	    List<String> tx = ctx.texts(w);
	    String name = liquidname(tx);
	    double q = ctx.quality(w);
	    ctx.note("%s at %s (%s): %s", what, b.rc, a.name, String.join(" / ", tx));
	    try {
		String sk = ctx.lc.loc(b.rc).encode() + "|" + BotContext.resname(b);
		stock.put(sk, Json.write(Json.map("name", name, "text", String.join(" / ", tx), "q", q, "look", (look == null) ? "" : look,
						  "area", a.name, "at", (double)System.currentTimeMillis())));
		stockchanged = true;
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	    if(!name.isEmpty() && !show.isEmpty()) {
		Set<String> shown = new HashSet<>();
		for(Recipes.Recipe r : show) {
		    ctx.check();
		    int[] bs = bases.get(r.id);
		    if(bs == null)
			continue;
		    Makewindow m = show(ctx, entries.get(r.id));
		    if(m == null)
			continue;
		    int[] now = settledcounts(ctx, m);
		    for(int i = 0; (i < now.length) && (i < bs.length) && (i < r.in.size()); i++) {
			Recipes.Part p = r.in.get(i);
			if(now[i] > bs[i])
			    addfit(ctx, p.res, p.name, Recipes.LIQUID + name);
		    }
		    shown.addAll(resof(r));
		}
		shown.addAll(need);
		shown.retainAll(groups);
		/* Left to a run where the character doesn't carry it. */
		shown.removeAll(carried);
		if(tested.computeIfAbsent(key, x -> new TreeSet<>()).addAll(shown))
		    dirty = true;
		closecraft(ctx);
	    }
	    ctx.closewait(w);
	}
	if(stockchanged) {
	    List<String> out = new ArrayList<>();
	    for(Map.Entry<String, String> e : stock.entrySet())
		out.add(e.getKey() + "\t" + e.getValue());
	    Store.write(Recipes.LIQUIDS, out);
	}
    }
}
