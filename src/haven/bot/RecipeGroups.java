package haven.bot;

import java.util.*;

/*
 * Item groups learned from craft windows: an input named by a resource that is
 * not the item's own ("String", gfx/invobjs/string) takes every item the game
 * marks for it. File recipegroups.txt, one group a line: RES<TAB>NAME<TAB>MEMBER,MEMBER...
 */
public class RecipeGroups {
    public static final String FILE = "recipegroups.txt";
    /* List entry for a recipe group: "%gfx/invobjs/string". */
    public static final String PREFIX = "%";

    public static class Group {
	public final String res;
	public String name;
	public final Set<String> members = new TreeSet<>();

	Group(String res, String name) {this.res = res; this.name = name;}
    }

    private static Map<String, Group> groups = null;
    private static long filetime = 0;

    private static long mtime() {
	try {
	    java.nio.file.Path p = Store.dir().resolve(FILE);
	    return(java.nio.file.Files.exists(p) ? java.nio.file.Files.getLastModifiedTime(p).toMillis() : 0);
	} catch(java.io.IOException e) {
	    return(0);
	}
    }

    /* The groups, read again when the file changed (another program or computer). */
    private static long checked = 0;

    private static synchronized Map<String, Group> groups() {
	long now = System.currentTimeMillis();
	if((groups != null) && (now - checked < 2000))
	    return(groups);
	checked = now;
	long t = mtime();
	if((groups == null) || (t != filetime)) {
	    Map<String, Group> n = new LinkedHashMap<>();
	    try {
		for(String ln : Store.read(FILE)) {
		    String[] f = ln.split("\t", -1);
		    if((f.length < 2) || f[0].isEmpty())
			continue;
		    Group g = new Group(f[0], f[1]);
		    if(f.length > 2) {
			for(String m : f[2].split(","))
			    if(!m.trim().isEmpty()) g.members.add(m.trim());
		    }
		    n.put(g.res, g);
		}
	    } catch(RuntimeException e) {
	    }
	    groups = n;
	    filetime = t;
	}
	return(groups);
    }

    private static void save() {
	List<String> out = new ArrayList<>();
	for(Group g : groups.values())
	    out.add(g.res + "\t" + g.name.replace('\t', ' ') + "\t" + String.join(",", g.members));
	Store.write(FILE, out);
	filetime = mtime();
    }

    /* Every group, in the order learned. */
    public static synchronized List<Group> all() {
	List<Group> ret = new ArrayList<>();
	for(Group g : groups().values()) {
	    Group c = new Group(g.res, g.name);
	    c.members.addAll(g.members);
	    ret.add(c);
	}
	return(ret);
    }

    public static synchronized Group get(String res) {
	Group g = groups().get(res);
	if(g == null)
	    return(null);
	Group c = new Group(g.res, g.name);
	c.members.addAll(g.members);
	return(c);
    }

    /* Records item as a member of the group res (named name). True if it was new. */
    public static synchronized boolean learn(String res, String name, String item) {
	Map<String, Group> m = groups();
	Group g = m.get(res);
	boolean changed = false;
	if(g == null) {
	    m.put(res, g = new Group(res, name));
	    changed = true;
	} else if(!g.name.equals(name) && !name.isEmpty()) {
	    g.name = name;
	    changed = true;
	}
	boolean added = g.members.add(item);
	if(added || changed)
	    save();
	return(added);
    }

    /* Removes a member wrongly learned. */
    public static synchronized void remove(String res, String item) {
	Group g = groups().get(res);
	if((g != null) && g.members.remove(item))
	    save();
    }

    /* Removes a whole group. */
    public static synchronized void forget(String res) {
	if(groups().remove(res) != null)
	    save();
    }

    /* "Any String" for the group res; its resource's short name if not learned. */
    public static String label(String res) {
	Group g = get(res);
	return("Any " + ((g != null) ? g.name : res.substring(res.lastIndexOf('/') + 1)));
    }

    /*
     * Does the group res take item? Its learned members, and the members of the pile group
     * with the same label ("Any stone" from piles and from recipes are one group).
     */
    public static synchronized boolean takes(String res, String item) {
	String wg = Areas.wordgroupof(res);
	if((wg != null) && Areas.matchpat(wg, item))
	    return(true);
	Group g = groups().get(res);
	if(g == null)
	    return(false);
	if(ItemKind.in(g.members, item))
	    return(true);
	String pile = pilefor(g.name);
	return((pile != null) && Areas.inpilegroup(pile, item));
    }

    /* Is item a learned member of a recipe group labelled label ("Any stone")? */
    public static synchronized boolean takeslabel(String label, String item) {
	for(Group g : groups().values()) {
	    if(("Any " + g.name).equalsIgnoreCase(label) && ItemKind.in(g.members, item))
		return(true);
	}
	return(false);
    }

    /* The recipe group labelled label, as a list entry; null if none. */
    public static String bylabel(String label) {
	for(Group g : all()) {
	    if(("Any " + g.name).equalsIgnoreCase(label.trim()))
		return(PREFIX + g.res);
	}
	return(null);
    }

    /* The pile kind (stockpile-stone) whose group carries the same label as a recipe group named name. */
    private static String pilefor(String name) {
	for(String k : GameFacts.keys()) {
	    if(k.startsWith("pilegroup.") && Areas.grouplabel(Areas.PILEGROUP + k.substring("pilegroup.".length())).equalsIgnoreCase("Any " + name))
		return(k.substring("pilegroup.".length()));
	}
	return(null);
    }
}
