package haven.bot;

import java.util.*;

/*
 * Materials of building signs and the items chosen for each, with their shares.
 * A slot learned from a sign is kept even with nothing chosen. File buildgroups.txt,
 * one material a line: RES<TAB>NAME<TAB>ITEM=PCT,ITEM=PCT... (shares add up to 100).
 */
public class BuildGroups {
    public static final String FILE = "buildgroups.txt";

    public static class Group {
	public final String res;
	public String name;
	/* Item resource -> its share in percent, in the order chosen. */
	public final LinkedHashMap<String, Integer> items = new LinkedHashMap<>();

	public Group(String res, String name) {this.res = res; this.name = name;}

	public int total() {
	    int t = 0;
	    for(int p : items.values())
		t += p;
	    return(t);
	}

	/* Chosen and adding up to 100%. */
	public boolean ready() {return(!items.isEmpty() && (total() == 100));}
    }

    /* What "Any" takes for material res (an item group pattern), or null when none is known. */
    public static String any(String res) {
	String k = "build.any." + res.substring(res.lastIndexOf('/') + 1);
	if(GameFacts.get(k) == null)
	    return(null);
	String v = GameFacts.s(k).trim();
	return(v.isEmpty() ? null : v);
    }

    public static synchronized List<Group> all() {
	List<Group> ret = new ArrayList<>();
	for(String ln : read()) {
	    Group g = parse(ln);
	    if(g != null)
		ret.add(g);
	}
	return(ret);
    }

    public static synchronized Group get(String res) {
	for(Group g : all()) {
	    if(g.res.equals(res))
		return(g);
	}
	return(null);
    }

    /* Adds a material seen on a sign; true if it was new. */
    public static synchronized boolean learn(String res, String name) {
	List<Group> l = all();
	for(Group g : l) {
	    if(g.res.equals(res)) {
		if(name.isEmpty() || g.name.equals(name))
		    return(false);
		g.name = name;
		write(l);
		return(false);
	    }
	}
	l.add(new Group(res, name));
	write(l);
	return(true);
    }

    /* Replaces a material's chosen items. */
    public static synchronized void set(Group ng) {
	List<Group> l = all();
	boolean found = false;
	for(int i = 0; i < l.size(); i++) {
	    if(l.get(i).res.equals(ng.res)) {
		l.set(i, ng);
		found = true;
	    }
	}
	if(!found)
	    l.add(ng);
	write(l);
    }

    public static synchronized void forget(String res) {
	List<Group> l = all();
	if(l.removeIf(g -> g.res.equals(res)))
	    write(l);
    }

    /*
     * How many of each chosen item make up n of the material: by share, rounded down,
     * what is left over going to the items first in the list.
     */
    public static LinkedHashMap<String, Integer> split(Group g, int n) {
	LinkedHashMap<String, Integer> ret = new LinkedHashMap<>();
	int t = g.total(), used = 0;
	if(t <= 0)
	    return(ret);
	for(Map.Entry<String, Integer> e : g.items.entrySet()) {
	    int k = (n * e.getValue()) / t;
	    ret.put(e.getKey(), k);
	    used += k;
	}
	for(String k : ret.keySet()) {
	    if(used >= n)
		break;
	    if(g.items.get(k) > 0) {
		ret.put(k, ret.get(k) + 1);
		used++;
	    }
	}
	return(ret);
    }

    static Group parse(String ln) {
	String[] f = ln.split("\t", -1);
	if((f.length < 2) || f[0].isEmpty())
	    return(null);
	Group g = new Group(f[0], f[1]);
	if(f.length > 2) {
	    for(String p : f[2].split(",")) {
		int i = p.lastIndexOf('=');
		if(i <= 0)
		    continue;
		try {
		    g.items.put(p.substring(0, i).trim(), Integer.parseInt(p.substring(i + 1).trim()));
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(g);
    }

    static String line(Group g) {
	List<String> it = new ArrayList<>();
	for(Map.Entry<String, Integer> e : g.items.entrySet())
	    it.add(e.getKey() + "=" + e.getValue());
	return(g.res + "\t" + g.name.replace('\t', ' ') + "\t" + String.join(",", it));
    }

    private static List<String> read() {
	try {
	    return(Store.read(FILE));
	} catch(RuntimeException e) {
	    return(new ArrayList<>());
	}
    }

    private static void write(List<Group> l) {
	List<String> out = new ArrayList<>();
	for(Group g : l)
	    out.add(line(g));
	Store.write(FILE, out);
    }
}
