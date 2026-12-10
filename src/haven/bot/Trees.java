package haven.bot;

import haven.*;
import java.util.*;

/*
 * Tree farm areas: their roles, the tree kind and gap settings kept on the role
 * ("treefarm:plane,1,7"), and the planting grid.
 */
public class Trees {
    public static final String FARM = "treefarm", POTS = "treepots", SOIL = "treesoil", WATER = "treewater",
	TABLES = "htable", RECOVERY = "logrecovery", LOGS = "logs", COMPOST = "compost", CLEARING = "clearing";
    /* The roles whose detail is a wood ("" = any). */
    public static final List<String> WOODROLES = Arrays.asList(RECOVERY, LOGS);

    /* The four sides a tree can be felled from, and the way to the tile on that side. */
    public static final List<String> SIDES = Arrays.asList("n", "e", "s", "w");
    private static final Coord[] SIDESTEP = {Coord.of(0, -1), Coord.of(1, 0), Coord.of(0, 1), Coord.of(-1, 0)};
    public static final String[] SIDENAMES = {"north", "east", "south", "west"};

    /* A Tree farm area's settings. from: the side of each tree the character chops from; it falls the other way. */
    public static class Farm {
	public final String kind, from;
	public final int ew, ns;
	public Farm(String kind, int ew, int ns, String from) {
	    this.kind = kind;
	    this.from = SIDES.contains(from) ? from : "n";
	    /* The tile on the chopping side must stay free: at least one empty tile that way. */
	    boolean along = this.from.equals("e") || this.from.equals("w");
	    this.ew = Math.max(along ? 1 : 0, ew);
	    this.ns = Math.max(along ? 0 : 1, ns);
	}
	public Farm(String kind, int ew, int ns) {this(kind, ew, ns, "n");}
	public String detail() {return(kind + "," + ew + "," + ns + "," + from);}
	/* The step from a tree's tile to the tile it is chopped from. */
	public Coord fromstep() {return(SIDESTEP[SIDES.indexOf(from)]);}
	/* The step the way it falls. */
	public Coord fallstep() {return(fromstep().inv());}
	public String fromname() {return(SIDENAMES[SIDES.indexOf(from)]);}
	public String fallname() {return(SIDENAMES[(SIDES.indexOf(from) + 2) % 4]);}
    }

    private static String detail(Areas.Area a, String role) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    String sn = (c < 0) ? s : s.substring(0, c);
	    if(sn.equalsIgnoreCase(role))
		return((c < 0) ? "" : s.substring(c + 1).trim());
	}
	return(null);
    }

    /* A Clearing area's felling side ("clearing:e"), as a Farm with no kind: "n" until set. */
    public static Farm clearing(Areas.Area a) {
	return(clearing(a.specs));
    }

    public static Farm clearing(List<String> specs) {
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(CLEARING))
		return(new Farm("", 1, 1, (c < 0) ? "n" : s.substring(c + 1).trim().toLowerCase()));
	}
	return(null);
    }

    /* The earthworms a Compost area keeps in each bin ("compost:16"), -1 when not set: worms left alone. */
    public static int wormkeep(Areas.Area a) {
	return(wormkeep(a.specs));
    }

    public static int wormkeep(List<String> specs) {
	String d = null;
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(COMPOST))
		d = (c < 0) ? "" : s.substring(c + 1).trim();
	}
	/* "16,ID": the part after the comma is the Swill area it takes from. */
	if((d != null) && (d.indexOf(',') >= 0))
	    d = d.substring(0, d.indexOf(','));
	if((d == null) || d.trim().isEmpty())
	    return(-1);
	try {
	    return(Math.max(0, Integer.parseInt(d.trim())));
	} catch(NumberFormatException e) {
	    return(-1);
	}
    }

    /* The area's Tree farm settings (kind "", gaps 1 and 1 until set), or null if it isn't one. */
    public static Farm farm(Areas.Area a) {
	String d = detail(a, FARM);
	if(d == null)
	    return(null);
	String[] p = d.split(",", -1);
	int ew = 1, ns = 1;
	try {
	    if(p.length > 1) ew = Integer.parseInt(p[1].trim());
	    if(p.length > 2) ns = Integer.parseInt(p[2].trim());
	} catch(NumberFormatException e) {
	}
	return(new Farm(p[0].trim(), ew, ns, (p.length > 3) ? p[3].trim().toLowerCase() : "n"));
    }

    /* The wood a Log recovery or Logs area is for; "" for any, null if it has no such role. */
    public static String wood(Areas.Area a, String role) {
	return(detail(a, role));
    }

    /* The area's specs with role's detail set (the role added if missing). */
    public static List<String> withdetail(List<String> specs, String role, String d) {
	List<String> ret = new ArrayList<>();
	boolean done = false;
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(role)) {
		if(!done)
		    ret.add(d.isEmpty() ? role : (role + ":" + d));
		done = true;
	    } else {
		ret.add(s);
	    }
	}
	if(!done)
	    ret.add(d.isEmpty() ? role : (role + ":" + d));
	return(ret);
    }

    /*
     * The tiles trees are planted on, in rows from the north-west. A gap is the number of empty
     * tiles between two trees. No tree stands on the area's edge tiles, except across a
     * direction in which the area is one tile wide.
     */
    public static List<Coord> spots(haven.Area tiles, int ew, int ns) {
	List<Coord> ret = new ArrayList<>();
	Coord sz = tiles.sz();
	for(int y : line(sz.y, Math.max(0, ns))) {
	    for(int x : line(sz.x, Math.max(0, ew)))
		ret.add(tiles.ul.add(x, y));
	}
	return(ret);
    }

    private static List<Integer> line(int n, int gap) {
	List<Integer> ret = new ArrayList<>();
	if(n == 1) {
	    ret.add(0);
	    return(ret);
	}
	for(int i = 1; i <= n - 2; i += gap + 1)
	    ret.add(i);
	return(ret);
    }

    /* Letters and digits of s, lower case: how kinds and names are compared. */
    public static String norm(String s) {
	return((s == null) ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""));
    }

    /*
     * Is the tree, stump or log named res of kind (a setting such as "plane")? "" matches any.
     * A kind matches the object's own name with or without "tree" on the end.
     */
    public static boolean iskind(String res, String kind) {
	String k = norm(kind);
	if(k.isEmpty())
	    return(true);
	String t = treeof(res);
	return(t.equals(k) || t.equals(k + "tree") || (t + "tree").equals(k));
    }

    /* The tree's own name from a tree, stump or log resource ("gfx/terobjs/trees/planetreelog" -> "planetree"). */
    public static String treeof(String res) {
	if(res == null)
	    return("");
	String n = res.substring(res.lastIndexOf('/') + 1);
	for(String end : new String[] {GameFacts.s("item.logend"), GameFacts.s("item.stumpend")}) {
	    if(!end.isEmpty() && n.endsWith(end) && (n.length() > end.length()))
		return(n.substring(0, n.length() - end.length()));
	}
	return(n);
    }

    public static boolean islog(String res) {
	return((res != null) && res.startsWith(GameFacts.s("dir.logs")) && res.endsWith(GameFacts.s("item.logend")));
    }

    public static boolean isstump(String res) {
	return((res != null) && res.startsWith(GameFacts.s("dir.trees")) && res.endsWith(GameFacts.s("item.stumpend")));
    }

    /* The old Mirkwood trunk (log.mirk): neither a tree nor a log, only chopped into blocks. */
    public static boolean mirk(String res) {
	return((res != null) && res.equals(GameFacts.s("log.mirk")));
    }

    /* A standing tree or bush (not a log or stump). */
    public static boolean istree(String res) {
	if((res == null) || islog(res) || isstump(res) || mirk(res))
	    return(false);
	return(res.startsWith(GameFacts.s("dir.trees")) || res.startsWith(GameFacts.s("dir.bushes")));
    }

    /*
     * A tree's size from its state bytes: the second byte, 10 just planted; -1 when it has none,
     * which is a fully grown tree.
     */
    public static int size(Gob g) {
	long m = BotContext.marker(g);
	if(m < 0)
	    return(-1);
	return((m > 0xff) ? (int)((m >> 8) & 0xff) : -1);
    }

    public static boolean grown(Gob g) {
	int s = size(g);
	return((s < 0) || (s >= GameFacts.i("tree.grownsize", 100)));
    }

    /*
     * What the client has learned from pots, in treekinds.txt: "seed:POT NAME:ITEM" for an item
     * that made a pot read "Planted POT NAME", "tree:POT NAME" + tab + the tree's own name, "kind:NAME" for
     * a tree or bush seen in the game.
     */
    public static final String FILE = "treekinds.txt";
    private static final Map<String, Set<String>> seeds = new TreeMap<>();
    private static final Map<String, String> potof = new TreeMap<>();
    private static boolean loaded = false;

    private static void ensure() {
	if(loaded)
	    return;
	loaded = true;
	for(String e : GameFacts.list("tree.seen"))
	    take(e.trim().replaceFirst(":(?=[^:]*$)", "\t"));
	for(String ln : Store.read(FILE))
	    take(ln);
    }

    private static void take(String ln) {
	String[] f = ln.split("\t", -1);
	String[] k = f[0].split(":", 3);
	if(k[0].equals("seed") && (k.length == 3))
	    seeds.computeIfAbsent(k[1], x -> new TreeSet<>()).add(k[2]);
	else if(k[0].equals("seed") && (k.length == 2) && (f.length > 1))
	    seeds.computeIfAbsent(k[1], x -> new TreeSet<>()).add(f[1]);
	else if(k[0].equals("tree") && (k.length >= 2) && (f.length > 1))
	    potof.put(f[1], k[1]);
	else if(k[0].equals("kind") && (k.length == 2))
	    kinds.add(k[1]);
    }

    /* Tree and bush names seen in the game ("planetree", "juniper"), for the kind menus. */
    private static final Set<String> kinds = new TreeSet<>();

    /* A tree, bush or log was seen: its kind is noted. Not stumps: a wild "oldstump" is no kind. */
    public static synchronized void seen(String res) {
	if(!istree(res) && !islog(res))
	    return;
	ensure();
	String t = treeof(res);
	if(!t.isEmpty() && kinds.add(t))
	    save();
    }

    /* A kind as shown in the menus: the tree's name without "tree" on the end ("planetree" -> "plane"). */
    public static String kindname(String t) {
	return((t.endsWith("tree") && (t.length() > 4)) ? t.substring(0, t.length() - 4) : t);
    }

    /* Reads treekinds.txt again: the Scheduler, a separate program, sees what the client added since. */
    public static synchronized void reload() {
	seeds.clear();
	potof.clear();
	kinds.clear();
	loaded = false;
    }

    /* Every kind seen or learned from pots, as menu names, sorted. */
    public static synchronized List<String> kindnames() {
	ensure();
	Set<String> ret = new TreeSet<>();
	for(String t : kinds)
	    ret.add(kindname(t));
	for(String t : potof.keySet())
	    ret.add(kindname(t));
	return(new ArrayList<>(ret));
    }

    private static void save() {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Set<String>> e : seeds.entrySet()) {
	    for(String item : e.getValue())
		out.add("seed:" + e.getKey() + ":" + item + "\t1");
	}
	for(Map.Entry<String, String> e : potof.entrySet())
	    out.add("tree:" + e.getValue() + "\t" + e.getKey());
	for(String t : kinds)
	    out.add("kind:" + t + "\t1");
	Store.write(FILE, out);
    }

    /* An item put in a pot made it read "Planted pot". True if that was new. */
    public static synchronized boolean learnseed(String pot, String item) {
	ensure();
	if(!seeds.computeIfAbsent(pot, x -> new TreeSet<>()).add(item))
	    return(false);
	save();
	return(true);
    }

    /* A pot reading "Sprouted pot" was planted and the tree named tree stood there. True if that was new. */
    public static synchronized boolean learntree(String pot, String tree) {
	ensure();
	if(pot.equals(potof.put(tree, pot)))
	    return(false);
	save();
	return(true);
    }

    /* Does a pot naming pot ("Plane") hold the kind of tree a setting asks for ("plane")? */
    public static synchronized boolean potiskind(String pot, String kind) {
	ensure();
	String k = norm(kind);
	if(k.isEmpty() || norm(pot).equals(k))
	    return(true);
	for(Map.Entry<String, String> e : potof.entrySet()) {
	    if(e.getValue().equals(pot) && iskind(e.getKey(), kind))
		return(true);
	}
	return(false);
    }

    /* The items known to plant a kind of tree; empty when none has been learned. */
    public static synchronized Set<String> plants(String kind) {
	ensure();
	Set<String> ret = new TreeSet<>();
	for(Map.Entry<String, Set<String>> e : seeds.entrySet()) {
	    if(potiskind(e.getKey(), kind))
		ret.addAll(e.getValue());
	}
	return(ret);
    }

    /*
     * The tiles where a farm's felled trees land: beside the farm on the side they fall to, as wide as
     * the farm on that side and 10 tiles out.
     */
    public static haven.Area fallzone(haven.Area farm, Farm f) {
	int d = 10;
	Coord sz = farm.sz();
	switch(f.from) {
	case "n": return(haven.Area.sized(Coord.of(farm.ul.x, farm.br.y), Coord.of(sz.x, d)));
	case "s": return(haven.Area.sized(Coord.of(farm.ul.x, farm.ul.y - d), Coord.of(sz.x, d)));
	case "w": return(haven.Area.sized(Coord.of(farm.br.x, farm.ul.y), Coord.of(d, sz.y)));
	default:  return(haven.Area.sized(Coord.of(farm.ul.x - d, farm.ul.y), Coord.of(d, sz.y)));
	}
    }

    /* The name of the Log recovery area a farm makes for itself. */
    public static String fallname(Areas.Area farm) {
	return(farm.name + " - fallen logs");
    }

    /*
     * Makes or moves the farm's own Log recovery area to its fall zone, for the farm's wood. The farm
     * must be in view. Returns it.
     */
    public static Areas.Area fallarea(BotContext ctx, Areas.Area farm, haven.Area tiles) {
	Farm f = farm(farm);
	return(fallarea(ctx, farm, tiles, f, f.kind));
    }

    /* The same for any area felled from side f.from (a Clearing area), its logs of wood ("" any). */
    public static Areas.Area fallarea(BotContext ctx, Areas.Area farm, haven.Area tiles, Farm f, String wood) {
	haven.Area want = fallzone(tiles, f);
	String nm = fallname(farm);
	Areas.Area a = ctx.areas.byname(nm);
	if(a == null) {
	    a = ctx.areas.create(ctx.lc, nm, want);
	    ctx.log("Made the area %s (Log recovery, %s) %s of %s, where its trees fall", nm, wood.isEmpty() ? "any wood" : wood, f.fallname(), farm.name);
	} else {
	    haven.Area now = a.tiles(ctx.lc);
	    if((now == null) || !now.equals(want)) {
		ctx.areas.redraw(ctx.lc, a, want);
		ctx.log("Moved the area %s %s of %s, where its trees fall now", nm, f.fallname(), farm.name);
	    }
	}
	List<String> sp = withdetail(a.specs, RECOVERY, wood);
	if(!sp.equals(a.specs)) {
	    a.specs.clear();
	    a.specs.addAll(sp);
	    ctx.areas.save();
	}
	if(!farm.folder.isEmpty() && a.folder.isEmpty()) {
	    a.folder = farm.folder;
	    ctx.areas.save();
	}
	return(a);
    }

    /*
     * Is item res a seed of a tree or bush: one learned to plant a tree (plants: the kind's own), any
     * tree's winter fruit ("-yester"), or named like a seed ("seed-"). Seeds are never dropped.
     */
    public static boolean isseed(String res, Set<String> plants) {
	if(res == null)
	    return(false);
	if(((plants != null) && plants.contains(res)) || allplants().contains(res))
	    return(true);
	String sh = res.substring(res.lastIndexOf('/') + 1);
	return(sh.contains(GameFacts.s("item.yester")) || sh.startsWith(GameFacts.s("item.seed")));
    }

    private static synchronized Set<String> allplants() {
	ensure();
	Set<String> ret = new HashSet<>();
	for(Set<String> s : seeds.values())
	    ret.addAll(s);
	return(ret);
    }
}
