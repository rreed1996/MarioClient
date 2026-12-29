package haven.sched;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import haven.bot.*;
import haven.bot.Areas.Area;

/*
 * The Areas window for the phone app: everything it changes except an area's tiles and waypoints.
 * Role settings go to the phone as a list (SETTINGS), so a new one here needs no new app.
 */
class PhoneAreas {
    private final SchedData data;
    private Object memo = null;
    private long memotime = -1;

    PhoneAreas(SchedData data) {
	this.data = data;
    }

    /* Role settings */

    /*
     * One setting of an area with any of roles (and of storage kind when, if given). kind: choice (one
     * of list), number, decimal, check ("1" or empty) or names (comma separated, list to pick from).
     */
    private static class Setting {
	final String key, label, desc, kind, list;
	final List<String> roles;
	String when = "";
	int max = 1000000;
	Function<Area, String> get;
	BiFunction<Area, String, List<String>> with;

	Setting(String key, String label, String kind, String list, String desc, List<String> roles, Function<Area, String> get, BiFunction<Area, String, List<String>> with) {
	    this.key = key; this.label = label; this.kind = kind; this.list = list; this.desc = desc; this.roles = roles; this.get = get; this.with = with;
	}
	Setting when(String k) {when = k; return(this);}
	Setting max(int m) {max = m; return(this);}

	boolean applies(Area a) {
	    return(roles.stream().anyMatch(r -> a.has(r, null)) && (when.isEmpty() || when.equals(Areas.storagekind(a))));
	}
    }

    private static final List<Setting> SETTINGS = new ArrayList<>();

    private static Setting add(String key, String label, String kind, String list, String desc, String role, Function<Area, String> get, BiFunction<Area, String, List<String>> with) {
	return(add(key, label, kind, list, desc, Collections.singletonList(role), get, with));
    }
    private static Setting add(String key, String label, String kind, String list, String desc, List<String> roles, Function<Area, String> get, BiFunction<Area, String, List<String>> with) {
	Setting s = new Setting(key, label, kind, list, desc, roles, get, with);
	SETTINGS.add(s);
	return(s);
    }

    private static int num(String v) {return(v.isEmpty() ? 0 : Integer.parseInt(v));}
    private static String text(int n) {return((n > 0) ? Integer.toString(n) : "");}
    private static double dec(String v) {return(v.isEmpty() ? Double.NaN : Double.parseDouble(v));}
    private static String text(double v) {return(Double.isNaN(v) ? "" : Construction.num(v).replaceFirst("(\\.\\d)0$", "$1"));}
    private static String id(Area a) {return((a == null) ? "" : Integer.toString(a.id));}

    private static final String SIDEDESC = "The side each tree is felled from; it falls the other way. Another side is used when that way is blocked";

    static {
	final String CROP = "crop", FARM = Trees.FARM, BUILD = Construction.ROLE;
	add("crop", "Crop", "choice", "crop", "Which crop the Crop and Seed roles are for", Arrays.asList(CROP, "seed"), a -> {
		String c = Areas.croptype(a.specs);
		return((Crops.find(c) != null) ? Crops.find(c).title : c);
	    }, (a, v) -> Areas.withcrop(a.specs, v));
	add("seedsfrom", "Seeds from", "choice", "seedarea", "The seed area this field replants from", CROP, a -> text(link(a, FieldLinks.LINK)), (a, v) -> FieldLinks.withsource(a.specs, num(v)));
	add("swillfield", "Swill field", "check", "", "A field grown for swill: what its seed area doesn't keep, and its other harvest, go to swill instead of Storage areas", CROP,
	    a -> FieldLinks.swill(a) ? "1" : "", (a, v) -> FieldLinks.withswill(a.specs, !v.isEmpty()));
	add("beehives", "Beehives here", "check", "", "Beehives stand in or right beside this field: the Collect honey job comes here for their honey", CROP,
	    a -> FieldLinks.hives(a) ? "1" : "", (a, v) -> FieldLinks.withhives(a.specs, !v.isEmpty()));
	add("troughat", "Swill trough", "choice", "swilltrough", "Troughs next to this field, where the farm bot pours its swill instead of walking to the Swill area", CROP,
	    a -> text(link(a, FieldLinks.TROUGH)), (a, v) -> FieldLinks.withtrough(a.specs, num(v)));
	add("storagekind", "Storage kind", "choice", "storagekind", "Which kind of storage this area uses. Barrels and stockpiles hold one item, the same in Put and Take", Areas.STORAGE,
	    a -> Areas.storagekind(a), (a, v) -> Areas.withkind(a.specs, v));
	add("storefill", "Fill %", "number", "", "How full Manage inventory keeps the containers here, in percent of their squares; over it the lowest quality goes out. Empty: no limit", Areas.STORAGE,
	    a -> text(Areas.storefill(a)), (a, v) -> Areas.withstorefill(a.specs, num(v))).when(Areas.KCONTAINERS).max(100);
	/* A liftable objects Storage area: one switch per kind of object it keeps. */
	for(Liftables.Kind lk : Liftables.KINDS) {
	    add("lift" + lk.key, lk.label, "check", "", "Kept in this area: " + lk.tip, Areas.STORAGE,
		a -> Liftables.kinds(a).contains(lk.key) ? "1" : "", (a, v) -> {
		    List<String> ks = Liftables.kinds(a);
		    ks.remove(lk.key);
		    if(!v.isEmpty())
			ks.add(lk.key);
		    return(Liftables.withkinds(a.specs, ks));
		}).when(Areas.KLIFT);
	}
	add("liquid", "Holds", "choice", "liquid", "The one liquid or flour this area's barrels and cisterns hold. The list is what the Learn recipes job has read from barrels so far", Areas.STORAGE,
	    a -> Areas.liquid(a), (a, v) -> Areas.withliquid(a.specs, v)).when(Areas.KLIQ);
	add("millfeed", "Feeds the mill", "check", "", "A queue of wheat, barley or millet seed for the Flour mill job (the Put item says which); quality seed runs never store here", Areas.STORAGE,
	    a -> Mill.feed(a) ? "1" : "", (a, v) -> Mill.withfeed(a.specs, !v.isEmpty())).when(Areas.KBARRELS);
	for(Mill.Grain mg : Mill.GRAINS) {
	    add("flour" + mg.key, mg.flour + " (barrels)", "number", "", "How many barrels (100 kg each) of " + mg.flour + " the Flour mill job keeps in this granary; " + Mill.TOTAL + " barrels in all. Empty: none is made", Mill.GRANARY,
		a -> text(Mill.amount(a, mg)), (a, v) -> Mill.withamount(a, mg, num(v))).max(Mill.TOTAL);
	}
	add("milk", "Milk", "choice", "milk", "Which milk this Milk source holds; the herd bot pours each kind only where it belongs", Areas.MILK,
	    a -> Areas.milkkind(a.specs), (a, v) -> Areas.withmilk(a.specs, v));
	add("tree", "Tree", "choice", "tree", "The kind of tree or bush grown here", FARM, a -> Trees.farm(a).kind, (a, v) -> farm(a, f -> new Trees.Farm(v, f.ew, f.ns, f.from, f.logs)));
	add("treefrom", "Felled from", "choice", "side", SIDEDESC, FARM, a -> Trees.farm(a).from, (a, v) -> farm(a, f -> new Trees.Farm(f.kind, f.ew, f.ns, v, f.logs)));
	add("treeew", "Gap east-west", "number", "", "Empty tiles between two trees in a row (at least 1 when felled from the east or west)", FARM,
	    a -> Integer.toString(Trees.farm(a).ew), (a, v) -> farm(a, f -> new Trees.Farm(f.kind, num(v), f.ns, f.from, f.logs))).max(100);
	add("treens", "Gap north-south", "number", "", "Empty tiles between two rows (at least 1 when felled from the north or south)", FARM,
	    a -> Integer.toString(Trees.farm(a).ns), (a, v) -> farm(a, f -> new Trees.Farm(f.kind, f.ew, num(v), f.from, f.logs))).max(100);
	add("treelogs", "Logs", "choice", "logs", "What happens to a felled tree's logs", FARM, a -> Trees.farm(a).logs, (a, v) -> farm(a, f -> new Trees.Farm(f.kind, f.ew, f.ns, f.from, v)));
	add("clearfrom", "Felled from", "choice", "side", SIDEDESC, Trees.CLEARING, a -> Trees.clearing(a).from, (a, v) -> Trees.withdetail(a.specs, Trees.CLEARING, v));
	add("worms", "Worms", "number", "", "Earthworms left in each compost bin; the tree farm takes out the rest. Empty: worms are left alone", Trees.COMPOST,
	    a -> (Trees.wormkeep(a) < 0) ? "" : Integer.toString(Trees.wormkeep(a)), (a, v) -> {
		int l = Swill.linkid(a, Swill.COMPOST);
		return(Trees.withdetail(a.specs, Trees.COMPOST, (l > 0) ? (v + "," + l) : v));
	    });
	for(String r : Arrays.asList(Swill.CONSUMER, Swill.COMPOST))
	    add(r + "from", "Swill from", "choice", "swill", "The Swill area the feeding bot takes swill from for this area. None: it isn't fed", r,
		a -> text(Swill.linkid(a, r)), (a, v) -> Swill.withlink(a.specs, r, num(v)));
	add("troughinto", "Swill into", "choice", "swill", "The Swill area these troughs are emptied into. None: the nearest", Swill.FTROUGH,
	    a -> text(Swill.linkid(a, Swill.FTROUGH)), (a, v) -> Swill.withlink(a.specs, Swill.FTROUGH, num(v)));
	add("minq", "Lowest quality", "number", "", "Lowest quality poured into this Swill area. Items go to the Swill area with the highest one they meet, and are dumped below every one. Empty: any", Swill.ROLE,
	    a -> text(Swill.cutoff(a)), (a, v) -> Swill.withcutoff(a.specs, num(v)));
	for(String r : Trees.WOODROLES)
	    add("wood-" + r, "Wood", "choice", "wood", "Which wood's logs this area is for", r, a -> Trees.wood(a, r), (a, v) -> Trees.withdetail(a.specs, r, v));
	add("levelto", "Level to", "choice", "heightref", "The Height reference area this ground is levelled to", Landscape.ROLE,
	    a -> text(Landscape.refid(a)), (a, v) -> Trees.withdetail(a.specs, Landscape.ROLE, v));
	add("pavestone", "Stone", "choice", "pavestone", "The stone this area is paved with", Paving.ROLE, a -> Paving.stoneof(a), (a, v) -> Trees.withdetail(a.specs, Paving.ROLE, v));
	add("digstone", "Stone", "choice", "digstone", "The stone dug here when the digging job names none", "stonedig",
	    a -> Paving.stoneof(a, "stonedig"), (a, v) -> Trees.withdetail(a.specs, "stonedig", v));
	String unit = ", edge to edge. 1 tile is " + Construction.num(Construction.UNITS) + " units";
	add("building", "Building", "choice", "building", "What is built here. A building is listed once it has been chosen in the game, which reads its size", BUILD,
	    a -> Construction.plan(a).build, (a, v) -> plan(a, 0, v));
	add("buildew", "Gap east-west", "decimal", "", "Space between two buildings in a row" + unit, BUILD, a -> text(Construction.plan(a).gew), (a, v) -> plan(a, 1, v));
	add("buildns", "Gap north-south", "decimal", "", "Space between two rows" + unit, BUILD, a -> text(Construction.plan(a).gns), (a, v) -> plan(a, 2, v));
	add("builde", "Offset from east", "decimal", "", "Space between the area's east side and the first building, in units", BUILD, a -> text(Construction.plan(a).oe), (a, v) -> plan(a, 3, v));
	add("builds", "Offset from south", "decimal", "", "Space between the area's south side and the first row, in units", BUILD, a -> text(Construction.plan(a).os), (a, v) -> plan(a, 4, v));
	add("facing", "Facing", "choice", "facing", "The way every building here faces", BUILD, a -> Integer.toString(Construction.plan(a).ang), (a, v) -> plan(a, 5, v));
	add("buildq", "Material quality", "choice", "quality", "Which materials the buildings get: the lowest quality first (houses), the highest first (an oven), or the nearest", BUILD,
	    a -> Integer.toString(Construction.plan(a).qorder), (a, v) -> plan(a, 6, v));
	add("buildqmin", "Min quality", "decimal", "", "Only material of this quality or better is used. Empty: no limit", BUILD, a -> text(Construction.plan(a).qmin), (a, v) -> plan(a, 7, v));
	add("buildqmax", "Max quality", "decimal", "", "Only material of this quality or lower is used. Empty: no limit", BUILD, a -> text(Construction.plan(a).qmax), (a, v) -> plan(a, 8, v));
	add("soildump", "For soil from landscaping", "check", "", "The landscaping job drops the soil it has left over here, once no low ground is left to fill", "dump",
	    a -> Landscape.soildump(a) ? "1" : "", (a, v) -> Landscape.withsoildump(a.specs, !v.isEmpty()));
	add("bedfor", "Characters", "names", "character", "Whose bed this is. Empty: shared by any character that has none of its own", Bed.ROLE,
	    a -> String.join(", ", Bed.chars(a)), (a, v) -> Bed.withchars(a.specs, v));
	add("qfill", "Fill %", "number", "", "How full Manage inventory keeps the chests here, in percent of their squares; the lowest quality goes first. Empty: " + FieldLinks.QPCT, Areas.QSEEDS,
	    a -> (FieldLinks.qpct(a) == FieldLinks.QPCT) ? "" : Integer.toString(FieldLinks.qpct(a)), (a, v) -> FieldLinks.withqpct(a.specs, num(v))).max(100);
	add("openside", "Open side", "choice", "openside", "The edge things are brought in from. New piles and logs fill the area from the far side toward it", OpenSide.ROLES,
	    a -> OpenSide.get(a), (a, v) -> OpenSide.with(a.specs, v));
    }

    private static int link(Area a, String key) {
	for(String s : a.specs) {
	    if(Areas.rolename(s).equals(key) && s.substring(s.indexOf(':') + 1).trim().matches("\\d{1,9}"))
		return(Integer.parseInt(s.substring(s.indexOf(':') + 1).trim()));
	}
	return(0);
    }

    private static List<String> farm(Area a, UnaryOperator<Trees.Farm> ch) {
	return(Trees.withdetail(a.specs, Trees.FARM, ch.apply(Trees.farm(a)).detail()));
    }

    /* The Construction settings with field i set to v, in the order Plan takes them. */
    private static List<String> plan(Area a, int i, String v) {
	Construction.Plan p = Construction.plan(a);
	double[] d = {0, p.gew, p.gns, p.oe, p.os, p.ang, p.qorder, p.qmin, p.qmax};
	if(i > 0)
	    d[i] = (v.isEmpty() && (i < 7)) ? 0 : dec(v);
	Construction.Plan n = new Construction.Plan((i == 0) ? v : p.build, d[1], d[2], d[3], d[4], (int)d[5], (int)d[6], d[7], d[8]);
	return(Trees.withdetail(a.specs, Construction.ROLE, n.detail()));
    }

    /* The lists settings are chosen from */

    private static Object opt(String value, String label, String hint) {return(Json.map("value", value, "label", label, "hint", hint));}

    private static List<Object> opts(String none, Collection<String> l) {
	List<Object> ret = new ArrayList<>();
	if(none != null)
	    ret.add(opt("", none, ""));
	for(String s : l)
	    ret.add(opt(s, s, ""));
	return(ret);
    }

    private static List<Object> sides(String none) {
	List<Object> ret = opts(none, Collections.emptyList());
	String[] names = {"North", "East", "South", "West"};
	for(int i = 0; i < names.length; i++)
	    ret.add(opt(OpenSide.SIDES.get(i), names[i], ""));
	return(ret);
    }

    /* Lists of areas, by their number. */
    private static Map<String, Object> links(Areas ar) {
	List<Area> all = ar.all();
	all.sort(Comparator.comparing(a -> a.name.toLowerCase()));
	Map<String, Object> ret = new TreeMap<>();
	ret.put("seedarea", links(all, "None", FieldLinks::seedarea, a -> a.has(Areas.QSEEDS, null) ? "Quality seeds" : "Bulk seeds"));
	ret.put("swilltrough", links(all, "None", a -> a.has(Swill.FTROUGH, null), a -> ""));
	ret.put("swill", links(all, "None", a -> a.has(Swill.ROLE, null), a -> (Swill.cutoff(a) > 0) ? ("Lowest quality " + Swill.cutoff(a)) : ""));
	ret.put("heightref", links(all, "The only one", a -> a.has(Landscape.REF, null), a -> ""));
	return(ret);
    }

    private static List<Object> links(List<Area> all, String none, Predicate<Area> which, Function<Area, String> hint) {
	List<Object> ret = opts(none, Collections.emptyList());
	for(Area a : all) {
	    if(which.test(a))
		ret.add(opt(id(a), a.name, hint.apply(a)));
	}
	return(ret);
    }

    /* The other lists. */
    private Map<String, Object> lists(Areas ar) {
	Map<String, Object> ret = new TreeMap<>();
	List<String> crops = new ArrayList<>();
	for(Crops.Crop c : Crops.all)
	    crops.add(c.title);
	crops.addAll(Crops.TRELLIS);
	ret.put("crop", opts("Not set", crops));
	ret.put("storagekind", Arrays.asList(opt(Areas.KCONTAINERS, "Containers", "Chests, cupboards and the like; any number of items"),
					     opt(Areas.KBARRELS, "Barrels", "One item, the same in Put and Take"), opt(Areas.KPILES, "Stockpiles", "One item, the same in Put and Take"),
					     opt(Areas.KLIFT, "Liftable objects", "Liftable objects themselves, such as empty barrels; the Tidy job brings them here"),
					     opt(Areas.KLIQ, "Liquids", "Barrels and cisterns of one liquid or flour; moved by carrying the barrel"),
					     opt(Areas.KHOUSE, "House", "Drawn outside around a house; every container on every floor and in the cellar is this area's. Each Put item can have a share of all its squares")));
	ret.put("liquid", opts("Not set", ar.liquidnames()));
	ret.put("milk", opts("Any kind", GameFacts.list("milk.kinds")));
	Trees.reload();
	ret.put("tree", opts("Not chosen", Trees.kindnames()));
	ret.put("wood", opts("Any wood", Trees.kindnames()));
	ret.put("side", sides(null));
	ret.put("openside", sides("The side the character comes from"));
	List<Object> l = new ArrayList<>();
	for(int i = 0; i < Trees.LOGMODES.size(); i++)
	    l.add(opt(Trees.LOGMODES.get(i), Trees.LOGNAMES[i], ""));
	ret.put("logs", l);
	List<String> stones = Paving.stonenames(ar.all());
	ret.put("pavestone", opts("Not chosen", stones));
	ret.put("digstone", opts("Any stone", stones));
	List<Object> b = opts("Not chosen", Collections.emptyList());
	List<Construction.Kind> ks = Construction.learned();
	ks.sort(Comparator.comparing(k -> k.title.toLowerCase()));
	for(Construction.Kind k : ks)
	    b.add(opt(k.name, k.title, ""));
	ret.put("building", b);
	List<Object> f = new ArrayList<>(), q = new ArrayList<>();
	for(int i = 0; i < Construction.FACING.length; i++)
	    f.add(opt(Integer.toString(i * 90), Construction.FACING[i], ""));
	for(int i = 0; i < Construction.Plan.QUALITY.length; i++)
	    q.add(opt(Integer.toString(i - 1), Construction.Plan.QUALITY[i], ""));
	ret.put("facing", f);
	ret.put("quality", q);
	Set<String> chrs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	synchronized(data) {
	    for(SchedData.Account a : data.accounts)
		chrs.addAll(a.chars);
	}
	ret.put("character", opts(null, chrs));
	return(ret);
    }

    /* What the phone shows */

    private static Areas load() {return(new Areas(""));}

    private static long mtime() {
	try {
	    return(Files.getLastModifiedTime(Store.dir().resolve("areas.txt")).toMillis());
	} catch(IOException e) {
	    return(0);
	}
    }

    /* Names of items and what uses an area can change without the areas' file. */
    synchronized void reload() {memotime = -1;}

    synchronized Object areas() {
	long t = mtime();
	if((memo == null) || (t != memotime)) {
	    memo = areas0();
	    memotime = t;
	}
	return(memo);
    }

    private Object areas0() {
	Areas ar = load();
	Map<String, List<String>> uses = uses();
	List<Object> ret = new ArrayList<>();
	for(Area a : ar.all()) {
	    Map<String, Object> vals = new TreeMap<>();
	    for(Setting s : SETTINGS) {
		if(s.applies(a))
		    vals.put(s.key, s.get.apply(a));
	    }
	    ret.add(Json.map("id", a.id, "rev", rev(a), "name", a.name, "folder", a.folder, "color", color(a.color), "hidden", a.hidden,
			     "w", a.sz.x, "h", a.sz.y, "tiles", a.ntiles(), "waypoint", Arrival.node(a) >= 0, "roles", roles(a), "settings", vals,
			     "put", entries(a.put), "take", entries(a.take), "uses", uses.getOrDefault(a.name.toLowerCase(), Collections.emptyList())));
	}
	return(Json.map("folders", ar.folders(), "areas", ret, "lists", links(ar)));
    }

    Object forms() {
	List<Object> rs = new ArrayList<>(), ss = new ArrayList<>(), cs = new ArrayList<>();
	for(String r : Areas.ROLES)
	    rs.add(Json.map("id", r, "name", Areas.pretty(r), "tip", Areas.roletip(r)));
	for(Setting s : SETTINGS)
	    ss.add(Json.map("key", s.key, "label", s.label, "desc", s.desc, "kind", s.kind, "list", s.list, "roles", s.roles, "storagekind", s.when, "max", s.max));
	for(Color c : Areas.PALETTE)
	    cs.add(color(c));
	return(Json.map("roles", rs, "settings", ss, "colors", cs, "lists", lists(load())));
    }

    private static String color(Color c) {return(String.format("%06x", c.getRGB() & 0xffffff));}

    private static List<String> roles(Area a) {
	Set<String> ret = new LinkedHashSet<>();
	for(String s : a.specs) {
	    if(!FieldLinks.hidden(s))
		ret.add(Areas.rolename(s));
	}
	return(new ArrayList<>(ret));
    }

    /* Put or Take entries with their options; flip is the entry's name as its group, or as the item again. */
    private static List<Object> entries(List<String> l) {
	List<Object> ret = new ArrayList<>();
	for(String e : l) {
	    String flip = Areas.togglegroup(e), icon = Areas.iconres(e), res = Areas.itempat(e);
	    ret.add(Json.map("entry", e, "res", res, "name", LedgerTabs.itemname(res), "icon", ((icon == null) || !icon.contains("/")) ? "" : icon, "any", Areas.isgroup(e),
			     "flip", (flip == null) ? "" : LedgerTabs.itemname(Areas.itempat(flip)), "pile", Areas.storemode(e).equals(Areas.STOCKPILE),
			     "keep", text(Areas.keep(e)), "qmin", text(Areas.qmin(e)), "qmax", text(Areas.qmax(e)), "pri", (Areas.pri(e) == 0) ? "" : Integer.toString(Areas.pri(e)),
			     "limit", text(Areas.limit(e)), "maxpiles", text(Areas.maxpiles(e)), "share", text(Areas.share(e))));
	}
	return(ret);
    }

    /* Changes when the area does, so a phone can't save over a change it hasn't seen. What bots note on it doesn't count. */
    private static String rev(Area a) {
	List<String> sp = new ArrayList<>(a.specs);
	sp.removeIf(s -> Arrival.isspec(s) || Areas.rolename(s).equals(FieldLinks.PLOWED));
	return(Integer.toHexString(Objects.hash(a.name, a.folder, a.color.getRGB(), a.hidden, sp, a.put, a.take)));
    }

    /* Schedules and scenarios that name an area, by its name in lower case. */
    private Map<String, List<String>> uses() {
	Map<String, List<String>> ret = new HashMap<>();
	synchronized(data) {
	    for(SchedData.Schedule s : data.schedules)
		uses(ret, s.job, "schedule #" + s.id);
	}
	for(Scenarios.Scenario s : Scenarios.current().all()) {
	    for(String st : s.steps)
		uses(ret, st, "scenario " + s.name);
	}
	return(ret);
    }

    private static void uses(Map<String, List<String>> ret, String job, String by) {
	for(String j : BotManager.splitjob(job)) {
	    List<String> w = BotManager.words(j);
	    BotParams.Bot b = w.isEmpty() ? null : BotParams.get(w.get(0));
	    if(b == null)
		continue;
	    Map<String, String> v = BotParams.values(j);
	    for(BotParams.P p : b.params) {
		String n = v.getOrDefault(p.name, "").trim().toLowerCase();
		if((p.kind != BotParams.Kind.AREA) || n.isEmpty())
		    continue;
		List<String> l = ret.computeIfAbsent(n, k -> new ArrayList<>());
		if(!l.contains(by))
		    l.add(by);
	    }
	}
    }

    /* Commands */

    private static String str(Map<String, Object> a, String k) {
	Object v = a.get(k);
	if((v instanceof Double) && ((Double)v == Math.rint((Double)v)))
	    return(Long.toString(((Double)v).longValue()));
	return((v == null) ? "" : v.toString().replaceAll("[\\t\\r\\n]+", " ").trim());
    }

    /* A whole number, or a decimal one, as the area keeps it; "" for none. */
    private static String number(String v, String what, int max, boolean decimal) {
	v = v.replace(',', '.');
	if(v.isEmpty())
	    return("");
	if(!v.matches(decimal ? "\\d{1,7}(\\.\\d+)?" : "\\d{1,7}") || (Double.parseDouble(v) > max))
	    throw(new IllegalArgumentException(what + " is a " + (decimal ? "" : "whole ") + "number, 0 to " + max));
	return(decimal ? text(Double.parseDouble(v)) : Integer.toString(Integer.parseInt(v)));
    }

    private static Area area(Areas ar, Map<String, Object> a) {
	Area ret = ar.get(Integer.parseInt(str(a, "id")));
	if(ret == null)
	    throw(new IllegalStateException("That area is gone: it was deleted on the computer"));
	if(!rev(ret).equals(str(a, "rev")))
	    throw(new IllegalStateException("This area was changed on the computer meanwhile. Nothing was saved: open it again"));
	return(ret);
    }

    /* An area with whatever the phone changed. All is checked before anything is saved. */
    synchronized String save(Map<String, Object> a) {
	Areas ar = load();
	Area z = area(ar, a);
	String was = z.name, name = a.containsKey("name") ? str(a, "name") : z.name;
	if(name.isEmpty())
	    throw(new IllegalArgumentException("Give the area a name"));
	Area other = ar.byname(name);
	if((other != null) && (other != z))
	    throw(new IllegalArgumentException("There is an area called " + other.name + " already"));
	if(a.containsKey("color")) {
	    if(!str(a, "color").matches("[0-9a-fA-F]{6}"))
		throw(new IllegalArgumentException("Choose a color"));
	    z.color = new Color(Integer.parseInt(str(a, "color"), 16));
	}
	if(a.containsKey("hidden"))
	    z.hidden = Boolean.TRUE.equals(a.get("hidden"));
	if(a.get("roles") instanceof List)
	    setroles(z, (List<?>)a.get("roles"));
	if(a.containsKey("settings"))
	    settings(ar, z, Json.obj(a.get("settings")));
	List<String> put = (a.get("put") instanceof List) ? entries(z.put, (List<?>)a.get("put"), true) : new ArrayList<>(z.put);
	List<String> take = (a.get("take") instanceof List) ? entries(z.take, (List<?>)a.get("take"), false) : new ArrayList<>(z.take);
	String kind = Areas.storagekind(z);
	if((Areas.KBARRELS.equals(kind) || Areas.KPILES.equals(kind)) && !put.equals(z.put) && (put.size() == 1) && (Areas.kindproblem(kind, put, take) != null)) {
	    /* One item, the same in both: Put sets Take. */
	    take = new ArrayList<>(Collections.singletonList(Areas.itempat(put.get(0))));
	}
	String prob = Areas.kindproblem(kind, put, take);
	if(prob != null)
	    throw(new IllegalArgumentException("Not saved: " + prob));
	ar.edit(z, name, z.specs, put, take);
	if(a.containsKey("folder") && !str(a, "folder").equals(z.folder))
	    ar.setfolder(z, str(a, "folder"));
	/* Saving takes out what a group in the same list covers. */
	Set<String> gone = new LinkedHashSet<>(put);
	gone.addAll(take);
	gone.removeAll(z.put);
	gone.removeAll(z.take);
	List<String> covered = new ArrayList<>();
	for(String e : gone)
	    covered.add(LedgerTabs.itemname(Areas.itempat(e)));
	List<String> by = z.name.equalsIgnoreCase(was) ? null : uses().get(was.toLowerCase());
	return("Saved " + z.name + (covered.isEmpty() ? "" : ("; left out " + String.join(", ", covered) + ", which an Any item in the same list already takes")) + ((by == null) ? "" : ("; " + String.join(", ", by) + " still " + ((by.size() == 1) ? "names" : "name") + " it " + was)));
    }

    /* The area's roles as listed; settings of those that stay are kept. */
    private static void setroles(Area z, List<?> to) {
	List<String> had = roles(z), want = new ArrayList<>();
	for(Object o : to) {
	    String r = String.valueOf(o);
	    if(!had.contains(r) && !Areas.KNOWNSPECS.contains(r))
		throw(new IllegalArgumentException("This Scheduler doesn't know the role " + r + ": update it"));
	    want.add(r);
	}
	List<String> sp = new ArrayList<>(z.specs);
	sp.removeIf(s -> !FieldLinks.hidden(s) && !want.contains(Areas.rolename(s)));
	for(String r : want)
	    sp = Areas.withrole(sp, r);
	z.setspecs(sp);
    }

    private void settings(Areas ar, Area z, Map<String, Object> vals) {
	Map<String, Object> lists = null;
	for(Setting s : SETTINGS) {
	    if(!vals.containsKey(s.key) || !s.applies(z))
		continue;
	    String v = str(vals, s.key), old = s.get.apply(z);
	    if(s.kind.equals("number") || s.kind.equals("decimal"))
		v = number(v, s.label, s.max, s.kind.equals("decimal"));
	    if(v.equals(old))
		continue;
	    if(s.kind.equals("check"))
		v = (v.equals("1") || v.equals("true")) ? "1" : "";
	    if(s.kind.equals("choice")) {
		if(lists == null) {
		    lists = lists(ar);
		    lists.putAll(links(ar));
		}
		boolean ok = false;
		for(Object o : (List<?>)lists.get(s.list))
		    ok |= Json.obj(o).get("value").equals(v);
		if(!ok)
		    throw(new IllegalArgumentException("\"" + v + "\" can't be chosen as " + s.label + " on this computer"));
	    }
	    z.setspecs(s.with.apply(z, v));
	}
    }

    /* The entries a phone listed: one of the area's own (entry) or a new item (res), with the options it gave. */
    private static List<String> entries(List<String> had, List<?> l, boolean put) {
	List<String> ret = new ArrayList<>();
	Set<String> seen = new HashSet<>();
	for(Object o : l) {
	    Map<String, Object> m = Json.obj(o);
	    String e = str(m, "entry");
	    if(!had.contains(e)) {
		e = str(m, "res");
		if(e.isEmpty() || e.matches(".*[;|].*"))
		    throw(new IllegalArgumentException("Choose an item"));
	    }
	    String name = LedgerTabs.itemname(Areas.itempat(e));
	    if(Boolean.TRUE.equals(m.get("flip"))) {
		e = Areas.togglegroup(e);
		if(e == null)
		    throw(new IllegalArgumentException(name + " can't be switched between the item and its group"));
	    }
	    if(m.containsKey("pile"))
		e = Areas.withmode(e, Boolean.TRUE.equals(m.get("pile")) ? Areas.STOCKPILE : Areas.CONTAINER);
	    if(put)
		e = options(e, name, m);
	    if(seen.add(Areas.itempat(e).toLowerCase()))
		ret.add(e);
	}
	return(ret);
    }

    private static String options(String e, String name, Map<String, Object> m) {
	if(m.containsKey("keep"))
	    e = Areas.withkeep(e, num(number(str(m, "keep"), name + ": the amount to keep", 1000000, false)));
	double lo = m.containsKey("qmin") ? dec(number(str(m, "qmin"), name + ": the lowest quality", 1000000, true)) : Areas.qmin(e);
	double hi = m.containsKey("qmax") ? dec(number(str(m, "qmax"), name + ": the highest quality", 1000000, true)) : Areas.qmax(e);
	if(!Double.isNaN(lo) && !Double.isNaN(hi) && (lo > hi))
	    throw(new IllegalArgumentException(name + ": the lowest quality is above the highest"));
	e = Areas.withrange(e, lo, hi);
	if(m.containsKey("pri")) {
	    String p = str(m, "pri");
	    if(!p.matches("(-?\\d{1,5})?"))
		throw(new IllegalArgumentException(name + ": the priority is a whole number"));
	    e = Areas.withpri(e, num(p));
	}
	if(m.containsKey("limit"))
	    e = Areas.withlimit(e, num(number(str(m, "limit"), name + ": the limit", 1000000, false)));
	if(m.containsKey("maxpiles"))
	    e = Areas.withmaxpiles(e, num(number(str(m, "maxpiles"), name + ": the most stockpiles", 1000, false)));
	if(m.containsKey("share"))
	    e = Areas.withshare(e, num(number(str(m, "share"), name + ": the share", 100, false)));
	return(e);
    }

    synchronized String delete(Map<String, Object> a) {
	Areas ar = load();
	Area z = area(ar, a);
	ar.remove(z);
	return("Deleted " + z.name);
    }

    /* Folders: new, rename (to), move (dir -1 or 1), delete (its areas are kept). */
    synchronized String folder(String what, Map<String, Object> a) {
	Areas ar = load();
	String name = str(a, "name"), to = str(a, "to");
	if(what.equals("newfolder")) {
	    if(name.isEmpty() || ar.folders().contains(name))
		throw(new IllegalArgumentException(name.isEmpty() ? "Give the folder a name" : ("There is a folder called " + name + " already")));
	    return("Made the folder " + ar.newfolder(name));
	}
	if(!ar.folders().contains(name))
	    throw(new IllegalStateException("That folder is gone: it was renamed or deleted on the computer"));
	switch(what) {
	case "renamefolder":
	    if(!ar.renamefolder(name, to))
		throw(new IllegalArgumentException(to.isEmpty() ? "Give the folder a name" : ("There is a folder called " + to + " already")));
	    return("Renamed the folder to " + to);
	case "movefolder":
	    ar.movefolder(name, str(a, "dir").equals("-1") ? -1 : 1);
	    return("Moved the folder " + name);
	default:
	    ar.removefolder(name);
	    return("Deleted the folder " + name + "; its areas are kept");
	}
    }
}
