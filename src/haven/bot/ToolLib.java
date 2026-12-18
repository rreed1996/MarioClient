package haven.bot;

import haven.*;
import java.util.*;

/*
 * The tool library: every kind of item seen in the character's hands, learned in bot runs and
 * the player's own play. Job settings pick from it by name.
 * File toollib.txt, one kind per line: name TAB resource TAB hands (1 or 2).
 */
public class ToolLib {
    public static final String FILE = "toollib.txt";

    public static class Tool {
	public final String name, res;
	public final int hands;
	Tool(String name, String res, int hands) {this.name = name; this.res = res; this.hands = hands;}
    }

    /* By resource name. */
    private static final Map<String, Tool> tools = new LinkedHashMap<>();
    private static boolean loaded = false;

    private static void ensure() {
	if(loaded)
	    return;
	loaded = true;
	for(String ln : Store.read(FILE)) {
	    String[] f = ln.split("\t", -1);
	    if((f.length < 3) || f[0].isEmpty() || f[1].isEmpty())
		continue;
	    int h = f[2].equals("2") ? 2 : 1;
	    tools.put(f[1], new Tool(f[0], f[1], h));
	}
    }

    private static void save() {
	List<String> out = new ArrayList<>();
	for(Tool t : tools.values())
	    out.add(t.name + "\t" + t.res + "\t" + t.hands);
	Store.write(FILE, out);
    }

    /* Reads the file again: the Scheduler, a separate program, sees what the client added since. */
    public static synchronized void reload() {
	tools.clear();
	loaded = false;
    }

    /* Every kind's name, sorted. */
    public static synchronized List<String> names() {
	ensure();
	Set<String> ret = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	for(Tool t : tools.values())
	    ret.add(t.name);
	return(new ArrayList<>(ret));
    }

    /* The kind with this name (any case), or null. */
    public static synchronized Tool byname(String name) {
	ensure();
	for(Tool t : tools.values()) {
	    if(t.name.equalsIgnoreCase(name.trim()))
		return(t);
	}
	return(null);
    }

    public static synchronized Tool byres(String res) {
	ensure();
	return(tools.get(res));
    }

    /* Notes a kind seen in the hands. A kind seen in both hands at once takes two. */
    static synchronized void learn(String name, String res, int hands) {
	ensure();
	Tool t = tools.get(res);
	if((t != null) && t.name.equals(name) && (t.hands >= hands))
	    return;
	tools.put(res, new Tool(name, res, (t == null) ? hands : Math.max(t.hands, hands)));
	save();
    }

    private static double t = 0, last = 0;

    /* From BotManager.tick on the UI thread: looks at the hands once a second. */
    static void tick(BotManager m, double dt) {
	t += dt;
	if(t - last < 1)
	    return;
	last = t;
	Equipory equ = EquipSets.own(m.gui);
	if(equ == null)
	    return;
	Map<GItem, Integer> slots = new HashMap<>();
	for(WItem w : equ.children(WItem.class)) {
	    int ep = equ.epat(w.c);
	    if((ep == EquipSets.HANDS[0]) || (ep == EquipSets.HANDS[1]))
		slots.merge(w.item, 1, Integer::sum);
	}
	for(Map.Entry<GItem, Integer> e : slots.entrySet()) {
	    String res, name;
	    try {
		res = e.getKey().resource().name;
		ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, e.getKey().info());
		if(nm == null)
		    continue;
		name = nm.str.text;
	    } catch(RuntimeException l) {
		continue;
	    }
	    learn(name, res, e.getValue());
	}
    }
}
