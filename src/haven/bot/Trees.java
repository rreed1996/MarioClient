package haven.bot;

import haven.*;
import java.util.*;

/*
 * Tree farm areas: their roles, the tree kind and gap settings kept on the role
 * ("treefarm:plane,1,7"), and the planting grid.
 */
public class Trees {
    public static final String FARM = "treefarm", POTS = "treepots", SOIL = "treesoil", WATER = "treewater",
	TABLES = "htable", RECOVERY = "logrecovery", LOGS = "logs";
    /* The roles whose detail is a wood ("" = any). */
    public static final List<String> WOODROLES = Arrays.asList(RECOVERY, LOGS);

    /* A Tree farm area's settings. */
    public static class Farm {
	public final String kind;
	public final int ew, ns;
	public Farm(String kind, int ew, int ns) {
	    this.kind = kind; this.ew = Math.max(0, ew); this.ns = Math.max(1, ns);
	}
	public String detail() {return(kind + "," + ew + "," + ns);}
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
	return(new Farm(p[0].trim(), ew, ns));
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
	for(int y : line(sz.y, Math.max(1, ns))) {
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

    /* A standing tree or bush (not a log or stump). */
    public static boolean istree(String res) {
	if((res == null) || islog(res) || isstump(res))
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
}
