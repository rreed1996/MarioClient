package haven.sched;

import java.util.*;
import java.util.function.*;
import haven.Utils;
import haven.bot.*;

/*
 * The settings bots go by, for the phone app: the Bots tab of Custom settings, the construction
 * groups and what feeding leaves for compost. Sent as sections, so a new one here needs no new app.
 */
class PhoneSettings {
    private final SchedulerApp app;
    private final SchedData data;
    private final DiscordHub hub;

    PhoneSettings(SchedulerApp app, SchedData data, DiscordHub hub) {
	this.app = app;
	this.data = data;
	this.hub = hub;
    }

    /* kind: number, decimal or check ("1" or empty). def: what the computer starts with. */
    private static class Field {
	final String key, label, desc, kind, def, val;
	double min = 0, max = 1000000;
	Consumer<String> set;

	Field(String key, String label, String desc, String kind, String def, String val, Consumer<String> set) {
	    this.key = key; this.label = label; this.desc = desc; this.kind = kind; this.def = def; this.val = val; this.set = set;
	}
	Field range(double min, double max) {this.min = min; this.max = max; return(this);}

	/* The value a phone gave, checked. */
	String check(String v) {
	    v = v.trim().replace(',', '.');
	    if(kind.equals("check"))
		return(v.isEmpty() ? "" : "1");
	    if(!v.matches(kind.equals("decimal") ? "\\d{1,7}(\\.\\d+)?" : "\\d{1,7}") || (Double.parseDouble(v) < min) || (Double.parseDouble(v) > max))
		throw(new IllegalArgumentException(label + ": " + (kind.equals("decimal") ? "a number" : "a whole number") + ", " + (long)min + " to " + (long)max));
	    return(v);
	}
    }

    /* One screen: fields, a list of entries, or both. */
    private static class Section {
	final String id, group, title, desc;
	final List<Field> fields = new ArrayList<>();
	/* The entries (null: no list) and how they may be changed (listed). */
	List<String> items = null;
	/* How entries are added: "items" (the item list), "options" (those below) or "" (never). */
	String add = "", empty = "", forget = "";
	List<Object> options = new ArrayList<>();
	/* Item groups can be picked, and an entry switched between the item and its group. */
	boolean groups = false, ordered = false;
	/* Each entry's number, if it has one; total: what they add up to (0: anything). */
	String number = "", numberdesc = "";
	int total = 0;
	Function<String, String> num = e -> "";
	BiFunction<String, String, String> withnum = (e, n) -> e;
	Function<String, String> name = e -> LedgerTabs.itemname(Areas.itempat(e));
	Consumer<List<String>> save;
	Runnable drop = null;

	Section(String id, String group, String title, String desc) {this.id = id; this.group = group; this.title = title; this.desc = desc;}

	String rev() {
	    List<String> l = new ArrayList<>();
	    for(Field f : fields)
		l.add(f.key + "=" + f.val);
	    return(Integer.toHexString(Objects.hash(l, items)));
	}
    }

    private static String yes(boolean b) {return(b ? "1" : "");}
    private static Field check(String key, String label, String desc, boolean def, boolean val, Consumer<Boolean> set) {
	return(new Field(key, label, desc, "check", yes(def), yes(val), v -> set.accept(!v.isEmpty())));
    }
    private static Field number(String key, String label, String desc, int def, int val, int min, int max, IntConsumer set) {
	return(new Field(key, label, desc, "number", Integer.toString(def), Integer.toString(val), v -> set.accept(Integer.parseInt(v))).range(min, max));
    }
    private static Object opt(String value, String label) {return(Json.map("value", value, "label", label, "hint", ""));}

    /* Every section as it is on the computer now. */
    private List<Section> all() {
	List<Section> ret = new ArrayList<>();
	ret.add(swill());
	ret.add(compost());
	ret.add(dump());
	ret.add(drinking());
	ret.add(danger());
	Herds.reload();
	for(int i = 0; i < Herds.KINDS.length; i++)
	    ret.add(herd(Herds.KINDS[i], Herds.KINDNAMES[i]));
	for(BuildGroups.Group g : BuildGroups.all())
	    ret.add(material(g));
	for(RecipeGroups.Group g : RecipeGroups.all())
	    ret.add(recipe(g));
	ret.add(looks());
	ret.add(states());
	return(ret);
    }

    private static Section list(String id, String title, String desc, List<String> items, Consumer<List<String>> save) {
	Section s = new Section(id, "", title, desc);
	s.items = items;
	s.add = "items";
	s.groups = true;
	s.save = save;
	return(s);
    }

    private static Section swill() {
	SwillList.reload();
	SwillList l = SwillList.get();
	Section s = list("swill", "Swill list", "Surplus of these items goes to swill: what is above an area's keep amount, and what no longer fits its area. " +
			 "Each Swill area's Min q, under Areas, says which copies it takes.", new ArrayList<>(l.items), n -> {l.items.clear(); l.items.addAll(n); l.save();});
	s.empty = "Nothing goes to swill.";
	return(s);
    }

    private static Section dump() {
	DumpList.reload();
	DumpList l = DumpList.get();
	Section s = list("dump", "Dump list", "Items dropped in the nearest Dumping zone instead of going to overflow storage, when they have no area of their own or it is full.",
			 new ArrayList<>(l.items), n -> {l.items.clear(); l.items.addAll(n); l.save();});
	s.empty = "Nothing is dumped.";
	s.number = "Always dump below quality";
	s.numberdesc = "Copies below it are always dumped, better ones are stored as usual. Empty: dumped only when it would go to overflow";
	s.num = e -> (DumpList.cutoff(e) > 0) ? Integer.toString(DumpList.cutoff(e)) : "";
	s.withnum = (e, n) -> DumpList.withcutoff(e, n.isEmpty() ? 0 : Integer.parseInt(n));
	return(s);
    }

    /* The feed job's setting, once for every schedule and scenario step that feeds. */
    private Section compost() {
	Section s = new Section("compost", "", "Compost", "Feeding fills the troughs and coops first. Compost bins are filled only while all the cisterns together hold more swill than this.");
	synchronized(data) {
	    for(SchedData.Schedule c : data.schedules) {
		feeds(s, "schedule:" + c.id, "Schedule #" + c.id + ", " + c.chr, BotManager.splitjob(c.job), n -> {
			SchedData.Schedule y = DiscordHub.copy(c);
			y.job = String.join(";", n);
			hub.change(c, y);
		    });
	    }
	}
	Scenarios all = Scenarios.current();
	for(Scenarios.Scenario c : all.all()) {
	    feeds(s, "scenario:" + c.id, "Scenario " + c.name, c.steps, n -> {
		    c.steps.clear();
		    c.steps.addAll(n);
		    all.save();
		    app.scenarioschanged();
		});
	}
	if(s.fields.isEmpty())
	    s.empty = "No schedule or scenario on this computer feeds swill, so there is nothing to set.";
	return(s);
    }

    private static void feeds(Section s, String key, String label, List<String> steps, Consumer<List<String>> save) {
	List<String> now = new ArrayList<>(steps);
	for(int i = 0; i < steps.size(); i++) {
	    List<String> w = BotManager.words(steps.get(i));
	    if(w.isEmpty() || !w.get(0).equals("feed"))
		continue;
	    Map<String, String> v = BotParams.values(steps.get(i));
	    String def = BotParams.get("feed").params.stream().filter(p -> p.name.equals("threshold")).findFirst().get().def;
	    String cur = ((v == null) || v.getOrDefault("threshold", "").isEmpty()) ? def : v.get("threshold");
	    /* A scenario's variable is filled in by what runs it. */
	    if((v == null) || !cur.matches("\\d+(\\.\\d+)?"))
		continue;
	    int at = i;
	    s.fields.add(new Field(key + ":" + i, label, "Litres of swill stored before compost bins are filled", "decimal", def, cur, n -> {
			Map<String, String> nv = new LinkedHashMap<>(v);
			nv.put("threshold", n);
			now.set(at, (steps.get(at).startsWith(" ") ? " " : "") + BotParams.job("feed", nv));
			save.accept(new ArrayList<>(now));
		    }));
	}
    }

    private static Section drinking() {
	Needs.reload();
	Section s = new Section("drinking", "", "Drinking", "Milk first, from the inventory, belt or hands. Levels are in percent.");
	s.fields.add(check("on", "Bots drink when stamina or energy is low", "", true, Needs.drinkon, Needs::setdrinkon));
	s.fields.add(number("at", "Drink below stamina", "", 50, Needs.drinkat, 5, 95, Needs::setdrinkat));
	s.fields.add(number("to", "Drink up to stamina", "", 95, Needs.drinkto, 10, 100, Needs::setdrinkto));
	s.fields.add(number("energyat", "Drink milk below energy", "", 50, Needs.energyat, 5, 95, Needs::setenergyat));
	s.fields.add(number("energyto", "Drink milk up to energy", "", 90, Needs.energyto, 10, 100, Needs::setenergyto));
	s.fields.add(check("water", "Drink water when there is no milk", "", true, Needs.water, Needs::setwater));
	s.fields.add(check("hand", "Drink while playing by hand", "The same levels, with no bot running", true, Needs.handon, Needs::sethandon));
	return(s);
    }

    private static Section danger() {
	Danger.reload();
	List<String> had = Danger.animals();
	Section s = new Section("danger", "", "Dangerous animals", "Jobs in a network flagged in the Waypoints window keep this far from these animals. " +
				"An animal that can't be chosen here is added in the game, by Shift+click.");
	s.fields.add(number("tiles", "Keep away (tiles)", "", 20, Danger.tiles(), 1, 60, Danger::settiles));
	s.items = had;
	s.add = "options";
	s.empty = "No animals: none are watched for.";
	s.name = Danger::kind;
	for(GameFacts.Fact f : GameFacts.all()) {
	    if(f.key.startsWith("danger."))
		s.options.add(opt(f.value(), Danger.kind(f.value())));
	}
	s.save = n -> {
	    for(String a : had) {
		if(!n.contains(a))
		    Danger.remove(a);
	    }
	    n.forEach(Danger::add);
	};
	return(s);
    }

    private static Section herd(String kind, String title) {
	Section s = new Section("herd:" + kind, "Herds", title, "How each animal is scored, how many are kept, and what the herd bot leaves out.");
	for(Herds.Setting h : Herds.SETTINGS) {
	    if(!h.applies(kind))
		continue;
	    if(h.yesno)
		s.fields.add(check(h.key, h.label, h.tip, h.def.equals("yes"), Herds.yes(kind, h.key), v -> Herds.set(kind, Collections.singletonMap(h.key, v ? "yes" : "no"))));
	    else
		s.fields.add(new Field(h.key, h.label, h.tip, "decimal", h.def, Herds.get(kind, h.key), v -> Herds.set(kind, Collections.singletonMap(h.key, v))));
	}
	return(s);
    }

    /* A material building signs ask for. Entries are "item|share" here. */
    private static Section material(BuildGroups.Group g) {
	Section s = new Section("material:" + g.res, "Construction materials", g.name, "The items the build bot uses for this material, in this order, with their shares. " +
				"They add up to 100%. A sign is skipped while one of its materials has nothing chosen.");
	s.items = new ArrayList<>();
	g.items.forEach((k, v) -> s.items.add(k + "|" + v));
	s.add = "items";
	s.ordered = true;
	s.empty = "Nothing chosen.";
	s.number = "Share %";
	s.total = 100;
	s.num = e -> (e.indexOf('|') < 0) ? "" : e.substring(e.lastIndexOf('|') + 1);
	s.withnum = (e, n) -> Areas.itempat(e) + "|" + n;
	String any = BuildGroups.any(g.res);
	if(any != null)
	    s.options.add(opt(any, LedgerTabs.itemname(any)));
	s.save = n -> {
	    BuildGroups.Group ng = new BuildGroups.Group(g.res, g.name);
	    for(String e : n)
		ng.items.put(Areas.itempat(e), Integer.parseInt(s.num.apply(e)));
	    BuildGroups.set(ng);
	};
	s.forget = "Forget this material? Signs add it again when opened.";
	s.drop = () -> BuildGroups.forget(g.res);
	return(s);
    }

    private static Section recipe(RecipeGroups.Group g) {
	Section s = new Section("recipe:" + g.res, "Item groups", "Any " + g.name, "The items this group takes, learned from craft windows in the game. Take out one learned by mistake.");
	s.items = new ArrayList<>(g.members);
	s.save = n -> {
	    for(String m : g.members) {
		if(!n.contains(m))
		    RecipeGroups.remove(g.res, m);
	    }
	};
	s.forget = "Forget this group? It is learned again from craft windows.";
	s.drop = () -> RecipeGroups.forget(g.res);
	return(s);
    }

    private static Section looks() {
	Section s = new Section("looks", "Advanced", "Full and empty looks", "How bots tell a full, partly full or empty container, pile, trough, cistern, compost bin or coop by its look.");
	s.fields.add(check("learn", "Learn them from what is opened", "", true, Utils.getprefb("mc-lookwatch", true), LookWatch::seton));
	s.fields.add(number("need", "Sightings to rely on a look", "It is trusted only after being seen this many times in one state and never in another", 3,
			    Utils.clip(Utils.getprefi("mc-looks-need", 3), 1, 10), 1, 10, FullLooks::setneed));
	return(s);
    }

    private static Section states() {
	Section s = new Section("states", "Advanced", "State numbers and amounts", "What the bots take each object's state number to mean. Change one only if a game update changed it.");
	for(GameFacts.Fact f : GameFacts.all()) {
	    if((f.kind == GameFacts.Kind.MARKER) || (f.kind == GameFacts.Kind.NUMBER))
		s.fields.add(new Field(f.key, f.note.replaceAll(" ?\\(owner[^)]*\\)", ""), "", "decimal", f.def, f.value(), v -> GameFacts.set(f.key, v)));
	}
	return(s);
    }

    /* What the phone shows */

    synchronized Object sections() {
	List<Object> ret = new ArrayList<>();
	for(Section s : all()) {
	    List<Object> fs = new ArrayList<>(), es = new ArrayList<>();
	    for(Field f : s.fields)
		fs.add(Json.map("key", f.key, "label", f.label, "desc", f.desc, "kind", f.kind, "def", f.def, "value", f.val, "min", f.min, "max", f.max));
	    if(s.items != null) {
		for(String e : s.items)
		    es.add(entry(s, e));
	    }
	    ret.add(Json.map("id", s.id, "group", s.group, "title", s.title, "desc", s.desc, "rev", s.rev(), "fields", fs, "haslist", s.items != null, "items", es,
			     "add", s.add, "groups", s.groups, "options", s.options, "ordered", s.ordered, "number", s.number, "numberdesc", s.numberdesc, "total", s.total,
			     "empty", s.empty, "forget", s.forget));
	}
	return(ret);
    }

    private static Object entry(Section s, String e) {
	String res = Areas.itempat(e), icon = s.add.equals("options") ? null : Areas.iconres(e), flip = s.groups ? Areas.togglegroup(e) : null;
	return(Json.map("entry", e, "res", res, "name", s.name.apply(e), "icon", ((icon == null) || !icon.contains("/")) ? "" : icon,
			"any", s.groups && Areas.isgroup(e), "flip", (flip == null) ? "" : LedgerTabs.itemname(Areas.itempat(flip)), "number", s.num.apply(e)));
    }

    /* Commands */

    private static String str(Map<String, Object> a, String k) {
	Object v = a.get(k);
	if((v instanceof Double) && ((Double)v == Math.rint((Double)v)))
	    return(Long.toString(((Double)v).longValue()));
	return((v == null) ? "" : v.toString().trim());
    }

    private Section section(Map<String, Object> a) {
	for(Section s : all()) {
	    if(s.id.equals(str(a, "id"))) {
		if(!s.rev().equals(str(a, "rev")))
		    throw(new IllegalStateException(s.title + " was changed on the computer meanwhile. Nothing was saved: open it again"));
		return(s);
	    }
	}
	throw(new IllegalStateException("These settings are no longer on the computer"));
    }

    /* A section with what the phone changed. All is checked before anything is saved. */
    synchronized String save(Map<String, Object> a) {
	GameFacts.reload();
	Section s = section(a);
	Map<String, Object> vals = Json.obj(a.get("values"));
	List<Runnable> todo = new ArrayList<>();
	Set<String> known = new HashSet<>();
	for(Field f : s.fields) {
	    known.add(f.key);
	    if((vals == null) || !vals.containsKey(f.key))
		continue;
	    String v = f.check(str(vals, f.key));
	    if(!v.equals(f.val))
		todo.add(() -> f.set.accept(v));
	}
	if((vals != null) && !known.containsAll(vals.keySet()))
	    throw(new IllegalArgumentException("This Scheduler doesn't know one of these settings: update it"));
	if((a.get("items") instanceof List) && (s.items != null)) {
	    List<String> n = entries(s, (List<?>)a.get("items"));
	    if(!n.equals(s.items))
		todo.add(() -> s.save.accept(n));
	}
	todo.forEach(Runnable::run);
	return(todo.isEmpty() ? "Nothing changed" : ("Saved " + s.title + ". Bots use it from their next run"));
    }

    private static List<String> entries(Section s, List<?> l) {
	List<String> ret = new ArrayList<>();
	Set<String> seen = new HashSet<>();
	int sum = 0;
	for(Object o : l) {
	    Map<String, Object> m = Json.obj(o);
	    String e = str(m, "entry");
	    if(!s.items.contains(e)) {
		e = str(m, "res");
		String r = e;
		if(s.add.isEmpty() || e.isEmpty() || e.matches("(?s).*[;|\\t\\r\\n].*") ||
		   (s.add.equals("options") && s.options.stream().noneMatch(x -> Json.obj(x).get("value").equals(r))))
		    throw(new IllegalArgumentException("Choose from the list what to add to " + s.title));
	    }
	    if(s.groups && Boolean.TRUE.equals(m.get("flip"))) {
		String was = s.name.apply(e);
		e = Areas.togglegroup(e);
		if(e == null)
		    throw(new IllegalArgumentException(was + " can't be switched between the item and its group"));
	    }
	    if(!s.number.isEmpty()) {
		String n = m.containsKey("number") ? str(m, "number") : s.num.apply(e);
		if(!n.matches((s.total > 0) ? "\\d{1,3}" : "\\d{0,6}"))
		    throw(new IllegalArgumentException(s.name.apply(e) + ": " + s.number + " is a whole number"));
		e = s.withnum.apply(e, n);
		sum += n.isEmpty() ? 0 : Integer.parseInt(n);
	    }
	    if(seen.add(Areas.itempat(e).toLowerCase()))
		ret.add(e);
	    else if(s.total > 0)
		throw(new IllegalArgumentException(s.name.apply(e) + " is listed twice"));
	}
	if((s.total > 0) && !ret.isEmpty() && (sum != s.total))
	    throw(new IllegalArgumentException("The shares add up to " + sum + "%; they must add up to " + s.total + "%"));
	return(ret);
    }

    synchronized String forget(Map<String, Object> a) {
	Section s = section(a);
	if(s.drop == null)
	    throw(new IllegalArgumentException(s.title + " can't be forgotten"));
	s.drop.run();
	return("Forgot " + s.title);
    }
}
