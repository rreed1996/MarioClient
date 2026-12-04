package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/**
 * Route graph for a character, saved in ~/.haven-bot/nav-CHR.txt.
 *
 * Nodes are persistent locations (optionally named, e.g. "home", "kiln").
 * Edges are either WALK (the two nodes can be walked between; always both
 * ways) or PORTAL (right-click a gob of a given type at a given place,
 * optionally pick a flower-menu option, and you end up at the other node:
 * doors, stairs, ladders, cellar doors, mine holes). Portal edges are
 * one-way; going back through records the reverse edge.
 *
 * File format, one record per line:
 *   N <id> <loc> [name]
 *   W <a> <b>
 *   P <a> <b> <gobres> <gobloc> [option]
 */
public class NavGraph {
    public static class Node {
	public final int id;
	public final Loc loc;
	public String name;
	Node(int id, Loc loc, String name) {this.id = id; this.loc = loc; this.name = name;}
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

    private final String file;
    private final Map<Integer, Node> nodes = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private int nextid = 1;

    public NavGraph(String chrid) {
	this.file = "nav-" + Store.safe(chrid) + ".txt";
	for(String ln : Store.read(file)) {
	    String[] p = ln.split(" ", -1);
	    try {
		switch(p[0]) {
		case "N": {
		    int id = Integer.parseInt(p[1]);
		    String name = (p.length > 3) ? String.join(" ", Arrays.copyOfRange(p, 3, p.length)) : null;
		    nodes.put(id, new Node(id, Loc.decode(p[2]), name));
		    nextid = Math.max(nextid, id + 1);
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
		}
	    } catch(RuntimeException e) {
		/* Skip malformed line. */
	    }
	}
    }

    public synchronized void save() {
	List<String> out = new ArrayList<>();
	for(Node n : nodes.values())
	    out.add("N " + n.id + " " + n.loc.encode() + ((n.name != null) ? (" " + n.name) : ""));
	for(Edge e : edges) {
	    if(e.portal && (e.clickoff != null))
		out.add(String.format(Locale.ROOT, "Q %d %d %s %s %d %d %d %.2f %.2f%s", e.a, e.b, e.gobres, e.gobloc.encode(),
				      e.ovflag, e.olid, e.mesh, e.clickoff.x, e.clickoff.y, (e.opt != null) ? (" " + e.opt) : ""));
	    else if(e.portal)
		out.add("P " + e.a + " " + e.b + " " + e.gobres + " " + e.gobloc.encode() + ((e.opt != null) ? (" " + e.opt) : ""));
	    else
		out.add("W " + e.a + " " + e.b);
	}
	Store.write(file, out);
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

    /** Existing node within r of loc (same segment), or a new one. */
    public synchronized Node nearoradd(Locator lc, Loc loc, double r) {
	Node best = null;
	double bd = r;
	for(Node n : nodes.values()) {
	    double d = lc.dist(n.loc, loc);
	    if(d < bd) {bd = d; best = n;}
	}
	if(best != null)
	    return(best);
	int nid = nextid + new Random().nextInt(10000);	/* unlikely to clash with another computer's new node (shared setup) */
	nextid = nid + 1;
	Node n = new Node(nid, loc, null);
	nodes.put(n.id, n);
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
    }

    /** Adds (or replaces) the portal edge a -> b. */
    public synchronized Edge portal(Node a, Node b, String gobres, Loc gobloc, String opt) {
	edges.removeIf(e -> e.portal && (e.a == a.id) && (e.b == b.id));
	Edge e = new Edge(a.id, b.id, true, gobres, gobloc, opt);
	edges.add(e);
	return(e);
    }

    public synchronized void removeedge(Edge e) {
	edges.remove(e);
	save();
    }

    public synchronized void clear() {
	nodes.clear();
	edges.clear();
	nextid = 1;
	save();
    }
}
