package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/*
 * Route graph, shared by every character in nav-shared.txt. WALK edges go both ways, PORTAL edges
 * (doors, stairs, mine holes) one way. Waypoints are grouped in networks; one with no M line is in Home.
 *   N <id> <loc> [name]
 *   W <a> <b>
 *   P <a> <b> <gobres> <gobloc> [option]
 *   K <network>
 *   M <id> <network>
 *   S<TAB><network><TAB><Charter Secret>    (the secret a thingwall takes to reach that network)
 *   D<TAB><network>                         (flagged for dangerous animals: jobs there watch for them, Danger)
 */
public class NavGraph {
    public static class Node {
	public final int id;
	public final Loc loc;
	public String name;
	/* Its network; null is Home. */
	public String net;
	Node(int id, Loc loc, String name) {this.id = id; this.loc = loc; this.name = name;}
	public String net() {return((net == null) ? HOME : net);}
    }

    public static class Edge {
	public final int a, b;
	public final boolean portal;
	public final String gobres;
	public final Loc gobloc;
	public final String opt;
	/* Which part of the gob to click (e.g. a house's door): overlay flag,
	 * overlay id and mesh id from the recorded click, and where the click
	 * landed relative to the gob, in the gob's own rotated frame. */
	public int ovflag = 0, olid = 0, mesh = -1;
	public Coord2d clickoff = null;
	Edge(int a, int b) {this(a, b, false, null, null, null);}
	Edge(int a, int b, boolean portal, String gobres, Loc gobloc, String opt) {
	    this.a = a; this.b = b; this.portal = portal;
	    this.gobres = gobres; this.gobloc = gobloc; this.opt = opt;
	}
	public boolean equals(Object o) {
	    if(!(o instanceof Edge)) return(false);
	    Edge e = (Edge)o;
	    return((e.a == a) && (e.b == b) && (e.portal == portal));
	}
	public int hashCode() {return(Objects.hash(a, b, portal));}
    }

    /* One route graph for every character: they share the world. */
    public static final String SHARED = "nav-shared.txt";
    /* The network every waypoint belongs to until another is made. */
    public static final String HOME = "Home";
    private final String file;
    private final Map<Integer, Node> nodes = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<String> nets = new ArrayList<>();
    private final Set<String> gonenets = new HashSet<>();
    private final Map<String, String> secrets = new LinkedHashMap<>();
    private final Set<String> danger = new LinkedHashSet<>();
    private final Set<String> gonedanger = new HashSet<>();
    private int nextid = 1;
    /* The network the Waypoints window works on: new waypoints go into it. */
    public volatile String cur = HOME;
    /* Taken out this session: not brought back from the file when saving. */
    private final Set<Edge> goneedges = new HashSet<>();
    private final Set<Integer> gonenodes = new HashSet<>();
    private boolean cleared = false;

    public NavGraph(String chrid) {
	this.file = SHARED;
	List<String> lines = Store.read(file);
	if(lines.isEmpty())
	    lines = migrate();
	nextid = parse(lines, nodes, edges, nets) + 1;
	readsecrets(lines, secrets);
	readdanger(lines, danger);
	/* Routes from before networks: all of them are Home. */
	if(nets.isEmpty())
	    nets.add(HOME);
	cur = Utils.getpref("mc-navnet", HOME);
	if(!networks().contains(cur))
	    cur = HOME;
	synchronized(open) {
	    open.add(this);
	}
    }

    /* The graphs of the games open in this program. */
    private static final Set<NavGraph> open = Collections.newSetFromMap(new WeakHashMap<>());
    /* Waypoints or links added and not saved yet; the file changed meanwhile. */
    private boolean dirty = false, behind = false;

    /* The routes file was changed by a sync or another program. */
    static void reloadall() {
	List<NavGraph> all;
	synchronized(open) {
	    all = new ArrayList<>(open);
	}
	for(NavGraph g : all)
	    g.reload();
    }

    private static String line(Node n) {
	return(String.join("\n", lines(Collections.singletonList(n), new ArrayList<>(), new ArrayList<>())));
    }

    /*
     * Takes over the file as another program or computer left it. Waypoints that are the same
     * stay the same objects. While something added here isn't saved yet, it waits for that save.
     */
    public synchronized void reload() {
	if(dirty) {
	    behind = true;
	    return;
	}
	behind = false;
	List<String> lines = Store.read(file);
	if(lines.isEmpty())
	    return;
	Map<Integer, Node> n = new LinkedHashMap<>();
	List<Edge> e = new ArrayList<>();
	List<String> k = new ArrayList<>();
	int max = parse(lines, n, e, k);
	for(Map.Entry<Integer, Node> x : n.entrySet()) {
	    Node o = nodes.get(x.getKey());
	    if((o != null) && line(o).equals(line(x.getValue())))
		x.setValue(o);
	}
	nodes.clear(); nodes.putAll(n);
	edges.clear(); edges.addAll(e);
	nets.clear(); nets.addAll(k);
	if(nets.isEmpty())
	    nets.add(HOME);
	secrets.clear(); readsecrets(lines, secrets);
	danger.clear(); readdanger(lines, danger);
	nextid = Math.max(nextid, max + 1);
	goneedges.clear(); gonenodes.clear(); gonenets.clear(); gonedanger.clear(); gonesecrets.clear();
	cleared = false;
	if(!networks().contains(cur))
	    cur = HOME;
    }

    /* Reads route lines into nodes and edges; returns the highest node id. */
    static int parse(List<String> lines, Map<Integer, Node> nodes, List<Edge> edges) {
	return(parse(lines, nodes, edges, new ArrayList<>()));
    }

    static int parse(List<String> lines, Map<Integer, Node> nodes, List<Edge> edges, List<String> nets) {
	int max = 0;
	Map<Integer, String> member = new HashMap<>();
	for(String ln : lines) {
	    String[] p = ln.split(" ", -1);
	    try {
		switch(p[0]) {
		case "N": {
		    int id = Integer.parseInt(p[1]);
		    String name = (p.length > 3) ? String.join(" ", Arrays.copyOfRange(p, 3, p.length)) : null;
		    nodes.put(id, new Node(id, Loc.decode(p[2]), name));
		    max = Math.max(max, id);
		    break;
		}
		case "W":
		    edges.add(new Edge(Integer.parseInt(p[1]), Integer.parseInt(p[2])));
		    break;
		case "Q": {
		    Edge e = new Edge(Integer.parseInt(p[1]), Integer.parseInt(p[2]), true, p[3], Loc.decode(p[4]),
				      (p.length > 10) ? String.join(" ", Arrays.copyOfRange(p, 10, p.length)) : null);
		    e.ovflag = Integer.parseInt(p[5]);
		    e.olid = Integer.parseInt(p[6]);
		    e.mesh = Integer.parseInt(p[7]);
		    e.clickoff = Coord2d.of(Double.parseDouble(p[8]), Double.parseDouble(p[9]));
		    edges.add(e);
		    break;
		}
		case "P":
		    edges.add(new Edge(Integer.parseInt(p[1]), Integer.parseInt(p[2]), true, p[3], Loc.decode(p[4]),
				       (p.length > 5) ? String.join(" ", Arrays.copyOfRange(p, 5, p.length)) : null));
		    break;
		case "K": {
		    String nm = String.join(" ", Arrays.copyOfRange(p, 1, p.length)).trim();
		    if(!nm.isEmpty() && !nets.contains(nm))
			nets.add(nm);
		    break;
		}
		case "M":
		    member.put(Integer.parseInt(p[1]), String.join(" ", Arrays.copyOfRange(p, 2, p.length)).trim());
		    break;
		}
	    } catch(RuntimeException e) {
		/* Skip malformed line. */
	    }
	}
	for(Map.Entry<Integer, String> m : member.entrySet()) {
	    Node n = nodes.get(m.getKey());
	    if(n != null)
		n.net = m.getValue().equals(HOME) ? null : m.getValue();
	}
	return(max);
    }

    static List<String> lines(Collection<Node> nodes, List<Edge> edges) {
	return(lines(nodes, edges, Collections.emptyList()));
    }

    static void readsecrets(List<String> lines, Map<String, String> into) {
	for(String ln : lines) {
	    if(!ln.startsWith("S\t"))
		continue;
	    String[] f = ln.split("\t", -1);
	    if((f.length >= 3) && !f[1].isEmpty())
		into.put(f[1], f[2]);
	}
    }

    static void readdanger(List<String> lines, Set<String> into) {
	for(String ln : lines) {
	    if(ln.startsWith("D\t") && (ln.length() > 2))
		into.add(ln.substring(2));
	}
    }

    static List<String> lines(Collection<Node> nodes, List<Edge> edges, List<String> nets) {
	List<String> out = new ArrayList<>();
	for(String k : nets)
	    out.add("K " + k);
	for(Node n : nodes)
	    out.add("N " + n.id + " " + n.loc.encode() + ((n.name != null) ? (" " + n.name) : ""));
	for(Node n : nodes) {
	    if(n.net != null)
		out.add("M " + n.id + " " + n.net);
	}
	for(Edge e : edges) {
	    if(e.portal && (e.clickoff != null))
		out.add(String.format(Locale.ROOT, "Q %d %d %s %s %d %d %d %.2f %.2f%s", e.a, e.b, e.gobres, e.gobloc.encode(),
				      e.ovflag, e.olid, e.mesh, e.clickoff.x, e.clickoff.y, (e.opt != null) ? (" " + e.opt) : ""));
	    else if(e.portal)
		out.add("P " + e.a + " " + e.b + " " + e.gobres + " " + e.gobloc.encode() + ((e.opt != null) ? (" " + e.opt) : ""));
	    else
		out.add("W " + e.a + " " + e.b);
	}
	return(out);
    }

    /*
     * The first time: every character's own route file (nav-NAME.txt, kept as
     * it is) merged into the shared one, each with its node numbers moved
     * past the others so none clash.
     */
    private static List<String> migrate() {
	Map<Integer, Node> all = new LinkedHashMap<>();
	List<Edge> alle = new ArrayList<>();
	Set<String> names = new HashSet<>();
	List<String> files = new ArrayList<>();
	try(java.nio.file.DirectoryStream<java.nio.file.Path> ds = java.nio.file.Files.newDirectoryStream(Store.dir(), "nav-*.txt")) {
	    for(java.nio.file.Path p : ds) {
		String f = p.getFileName().toString();
		if(!f.equals(SHARED))
		    files.add(f);
	    }
	} catch(java.io.IOException e) {
	}
	Collections.sort(files);
	int base = 0;
	for(String f : files) {
	    Map<Integer, Node> n = new LinkedHashMap<>();
	    List<Edge> e = new ArrayList<>();
	    int max = parse(Store.read(f), n, e);
	    int off = base;
	    for(Node x : n.values()) {
		/* A place name already taken by another character's file: the first keeps it. */
		String nm = ((x.name != null) && names.add(x.name)) ? x.name : null;
		all.put(x.id + off, new Node(x.id + off, x.loc, nm));
	    }
	    for(Edge x : e) {
		Edge y = new Edge(x.a + off, x.b + off, x.portal, x.gobres, x.gobloc, x.opt);
		y.ovflag = x.ovflag; y.olid = x.olid; y.mesh = x.mesh; y.clickoff = x.clickoff;
		alle.add(y);
	    }
	    base = off + max + 1000;
	}
	List<String> out = lines(all.values(), alle);
	if(!out.isEmpty())
	    Store.write(SHARED, out);
	return(out);
    }

    /*
     * Writes the graph. Another game (another character) may have added to the
     * shared file meanwhile: what it holds that this one doesn't, and didn't
     * take out, is kept.
     */
    public synchronized void save() {
	/* Read without counting as this program's view of the file: what it holds unchanged since it
	 * last read or saved follows the file when saving (Store.write). */
	List<String> disk = Store.rawread(file);
	disk.removeIf(ln -> ln.indexOf('\0') >= 0);
	if(!cleared) {
	    Map<Integer, Node> dn = new LinkedHashMap<>();
	    List<Edge> de = new ArrayList<>();
	    List<String> dk = new ArrayList<>();
	    parse(disk, dn, de, dk);
	    for(Node n : dn.values()) {
		if(!gonenodes.contains(n.id) && !gonenets.contains(n.net()))
		    nodes.putIfAbsent(n.id, n);
	    }
	    for(String k : dk) {
		if(!nets.contains(k) && !gonenets.contains(k))
		    nets.add(k);
	    }
	    for(Edge e : de) {
		if(!edges.contains(e) && !goneedges.contains(e) && nodes.containsKey(e.a) && nodes.containsKey(e.b))
		    edges.add(e);
	    }
	    for(Node n : nodes.values())
		nextid = Math.max(nextid, n.id + 1);
	}
	if(!cleared) {
	    Map<String, String> ds = new LinkedHashMap<>();
	    readsecrets(disk, ds);
	    for(Map.Entry<String, String> e : ds.entrySet()) {
		if(!gonenets.contains(e.getKey()) && !gonesecrets.contains(e.getKey()))
		    secrets.putIfAbsent(e.getKey(), e.getValue());
	    }
	}
	if(!cleared) {
	    Set<String> dd = new LinkedHashSet<>();
	    readdanger(disk, dd);
	    for(String k : dd) {
		if(!gonenets.contains(k) && !gonedanger.contains(k))
		    danger.add(k);
	    }
	}
	List<String> out = lines(nodes.values(), edges, nets);
	for(Map.Entry<String, String> e : secrets.entrySet())
	    out.add("S\t" + e.getKey() + "\t" + e.getValue());
	for(String k : danger)
	    out.add("D\t" + k);
	Store.write(file, out);
	dirty = false;
	/* What others changed or removed in the file was kept by that save: taken over here too. */
	if(behind || !cleared)
	    reload();
    }

    private final Set<String> gonesecrets = new HashSet<>();

    /* The Charter Secret a thingwall takes to reach net, or null. */
    public synchronized String secret(String net) {return(secrets.get(net));}

    public synchronized void setsecret(String net, String secret) {
	secret = (secret == null) ? "" : secret.trim();
	if(secret.isEmpty()) {
	    secrets.remove(net);
	    gonesecrets.add(net);
	} else {
	    secrets.put(net, secret);
	    gonesecrets.remove(net);
	}
	save();
    }

    /* Is the network flagged for dangerous animals? */
    public synchronized boolean dangerous(String net) {return(danger.contains(net));}

    public synchronized void setdangerous(String net, boolean on) {
	if(on) {
	    danger.add(net);
	    gonedanger.remove(net);
	} else {
	    danger.remove(net);
	    gonedanger.add(net);
	}
	save();
    }

    /* Networks */

    /* Every network, in the order made. */
    public synchronized List<String> networks() {
	List<String> ret = new ArrayList<>();
	for(String k : nets) {
	    if(!ret.contains(k))
		ret.add(k);
	}
	for(Node n : nodes.values()) {
	    if(!ret.contains(n.net()))
		ret.add(n.net());
	}
	if(ret.isEmpty())
	    ret.add(HOME);
	return(ret);
    }

    public synchronized List<Node> nodes(String net) {
	List<Node> ret = new ArrayList<>();
	for(Node n : nodes.values()) {
	    if(n.net().equals(net))
		ret.add(n);
	}
	return(ret);
    }

    /* The network the Waypoints window works on, remembered on this computer. */
    public void setcur(String net) {
	cur = net;
	Utils.setpref("mc-navnet", net);
    }

    /* A new, empty network. Null if made, else why not. */
    public synchronized String addnet(String name) {
	name = name.trim();
	if(name.isEmpty())
	    return("Type a name for the network");
	if(networks().contains(name))
	    return("There is already a network called " + name);
	nets.add(name);
	gonenets.remove(name);
	save();
	return(null);
    }

    public synchronized String renamenet(String from, String to) {
	to = to.trim();
	if(to.isEmpty())
	    return("Type the new name");
	if(networks().contains(to))
	    return("There is already a network called " + to);
	for(Node n : nodes.values()) {
	    if(n.net().equals(from))
		n.net = to.equals(HOME) ? null : to;
	}
	int i = nets.indexOf(from);
	if(i >= 0)
	    nets.set(i, to);
	else
	    nets.add(to);
	gonenets.add(from);
	gonenets.remove(to);
	String sc = secrets.remove(from);
	if(sc != null)
	    secrets.put(to, sc);
	gonesecrets.add(from);
	if(danger.remove(from))
	    danger.add(to);
	gonedanger.add(from);
	gonedanger.remove(to);
	if(cur.equals(from))
	    setcur(to);
	save();
	return(null);
    }

    /* The network and everything in it gone: its waypoints, their links, places and door steps. The last one stays. */
    public synchronized String deletenet(String name) {
	if(networks().size() <= 1)
	    return("The last network can't be deleted");
	for(Node n : nodes(name)) {
	    nodes.remove(n.id);
	    gonenodes.add(n.id);
	}
	for(Iterator<Edge> i = edges.iterator(); i.hasNext();) {
	    Edge e = i.next();
	    if(!nodes.containsKey(e.a) || !nodes.containsKey(e.b)) {
		i.remove();
		goneedges.add(e);
	    }
	}
	nets.remove(name);
	gonenets.add(name);
	secrets.remove(name);
	gonesecrets.add(name);
	danger.remove(name);
	gonedanger.add(name);
	if(cur.equals(name))
	    setcur(networks().get(0));
	save();
	return(null);
    }

    /* Empties a network: its waypoints and links go, the network stays. */
    public synchronized int clearnet(String name) {
	List<Node> l = nodes(name);
	for(Node n : l) {
	    nodes.remove(n.id);
	    gonenodes.add(n.id);
	}
	for(Iterator<Edge> i = edges.iterator(); i.hasNext();) {
	    Edge e = i.next();
	    if(!nodes.containsKey(e.a) || !nodes.containsKey(e.b)) {
		i.remove();
		goneedges.add(e);
	    }
	}
	if(!nets.contains(name) && !name.equals(HOME))
	    nets.add(name);
	save();
	return(l.size());
    }

    public synchronized Collection<Node> nodes() {return(new ArrayList<>(nodes.values()));}
    public synchronized List<Edge> edges() {return(new ArrayList<>(edges));}
    public synchronized Node node(int id) {return(nodes.get(id));}

    public synchronized Node named(String name) {
	for(Node n : nodes.values()) {
	    if(name.equals(n.name))
		return(n);
	}
	return(null);
    }

    public synchronized List<String> names() {
	List<String> ret = new ArrayList<>();
	for(Node n : nodes.values()) {
	    if(n.name != null)
		ret.add(n.name);
	}
	Collections.sort(ret);
	return(ret);
    }

    /* Existing node within r of loc (same segment), or a new one. */
    public synchronized Node nearoradd(Locator lc, Loc loc, double r) {
	Node best = null;
	double bd = r;
	for(Node n : nodes.values()) {
	    if(!n.net().equals(cur))
		continue;
	    double d = lc.dist(n.loc, loc);
	    if(d < bd) {bd = d; best = n;}
	}
	if(best != null)
	    return(best);
	int nid = nextid + new Random().nextInt(10000);	/* unlikely to clash with another computer's new node (shared setup) */
	nextid = nid + 1;
	Node n = new Node(nid, loc, null);
	n.net = cur.equals(HOME) ? null : cur;
	nodes.put(n.id, n);
	dirty = true;
	return(n);
    }

    public synchronized void name(Node n, String name) {
	for(Node o : nodes.values()) {
	    if(name.equals(o.name))
		o.name = null;
	}
	n.name = name;
	save();
    }

    public synchronized void walk(Node a, Node b) {
	if(a.id == b.id)
	    return;
	for(Edge e : edges) {
	    if(!e.portal && (((e.a == a.id) && (e.b == b.id)) || ((e.a == b.id) && (e.b == a.id))))
		return;
	}
	edges.add(new Edge(a.id, b.id));
	dirty = true;
    }

    /* Adds (or replaces) the portal edge a -> b. */
    public synchronized Edge portal(Node a, Node b, String gobres, Loc gobloc, String opt) {
	edges.removeIf(e -> e.portal && (e.a == a.id) && (e.b == b.id));
	Edge e = new Edge(a.id, b.id, true, gobres, gobloc, opt);
	edges.add(e);
	dirty = true;
	return(e);
    }

    /* A waypoint where the character stands, with no links. */
    public synchronized Node add(Locator lc, Loc loc) {
	return(nearoradd(lc, loc, 0));
    }

    /* The waypoint and every link to it are taken out. */
    public synchronized void remove(Node n) {
	nodes.remove(n.id);
	gonenodes.add(n.id);
	for(Iterator<Edge> i = edges.iterator(); i.hasNext();) {
	    Edge e = i.next();
	    if((e.a == n.id) || (e.b == n.id)) {
		i.remove();
		goneedges.add(e);
	    }
	}
	save();
    }

    public synchronized boolean portal(Node n) {
	for(Edge e : edges) {
	    if(e.portal && ((e.a == n.id) || (e.b == n.id)))
		return(true);
	}
	return(false);
    }

    public synchronized boolean linked(Node a, Node b) {
	for(Edge e : edges) {
	    if(!e.portal && (((e.a == a.id) && (e.b == b.id)) || ((e.a == b.id) && (e.b == a.id))))
		return(true);
	}
	return(false);
    }

    /* Whether a portal edge joins a and b, either way round. */
    public synchronized boolean portal(Node a, Node b) {
	for(Edge e : edges) {
	    if(e.portal && (((e.a == a.id) && (e.b == b.id)) || ((e.a == b.id) && (e.b == a.id))))
		return(true);
	}
	return(false);
    }

    /* Every link between a and b taken out, walking and portal, either way round. Returns whether there was one. */
    public synchronized boolean unlink(Node a, Node b) {
	boolean any = false;
	for(Iterator<Edge> i = edges.iterator(); i.hasNext();) {
	    Edge e = i.next();
	    if(((e.a == a.id) && (e.b == b.id)) || ((e.a == b.id) && (e.b == a.id))) {
		i.remove();
		goneedges.add(e);
		any = true;
	    }
	}
	if(any)
	    save();
	return(any);
    }

    /* Every pair of waypoints within r of each other linked. Returns how many links were added. */
    public synchronized int joinnear(Locator lc, double r) {
	List<Node> all = new ArrayList<>(nodes.values());
	int n = 0;
	for(int i = 0; i < all.size(); i++) {
	    for(int j = i + 1; j < all.size(); j++) {
		double d;
		try {
		    d = lc.dist(all.get(i).loc, all.get(j).loc);
		} catch(RuntimeException e) {
		    continue;
		}
		if((d <= r) && !linked(all.get(i), all.get(j))) {
		    walk(all.get(i), all.get(j));
		    n++;
		}
	    }
	}
	if(n > 0)
	    save();
	return(n);
    }

    public synchronized void removeedge(Edge e) {
	edges.remove(e);
	goneedges.add(e);
	save();
    }

    /*
     * Clears every route and place, for all characters: the shared file is
     * emptied and the old per-character files are set aside (renamed .old) so
     * they aren't merged in again at the next start.
     */
    public synchronized void clearall() {
	try(java.nio.file.DirectoryStream<java.nio.file.Path> ds = java.nio.file.Files.newDirectoryStream(Store.dir(), "nav-*.txt")) {
	    for(java.nio.file.Path p : ds) {
		if(!p.getFileName().toString().equals(SHARED))
		    java.nio.file.Files.move(p, p.resolveSibling(p.getFileName() + ".old"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	    }
	} catch(java.io.IOException e) {
	}
	clear();
    }

    public synchronized void clear() {
	nodes.clear();
	edges.clear();
	nextid = 1;
	cleared = true;
	save();
    }
}
