package haven.bot;

import haven.*;
import java.util.*;

/*
 * Learns item groups while the game is played. An open craft window marks each fitting
 * item with its input's place (info.craftprep): an input named by another item's resource
 * is a group, and the marked item joins it. A building sign's window adds its materials to
 * the construction groups.
 */
public class GroupWatch {
    private static double t = 0;
    private static final Set<Window> signsseen = Collections.newSetFromMap(new WeakHashMap<>());

    public static void tick(BotManager mgr, double dt) {
	t += dt;
	if(t < 0.5)
	    return;
	t = 0;
	GameUI gui = mgr.gui;
	Collection<Makewindow> mw = gui.children(Makewindow.class);
	if(!mw.isEmpty())
	    recipes(mgr, mw);
	signs(mgr, gui);
    }

    /* Input place -> {resource, name} of the open craft windows (the last one wins a clash). */
    private static void recipes(BotManager mgr, Collection<Makewindow> mw) {
	Map<Integer, String[]> inputs = new HashMap<>();
	for(Makewindow m : mw) {
	    for(Makewindow.Input in : m.children(Makewindow.Input.class)) {
		String[] d = input(in.spec);
		if(d != null)
		    inputs.put(in.idx, d);
	    }
	}
	if(inputs.isEmpty())
	    return;
	String key = GameFacts.s("info.craftprep");
	boolean learned = false;
	for(WItem w : mgr.gui.children(WItem.class)) {
	    for(Object[] e : ActionLog.rawentries(w.item)) {
		if(!key.equals(e[0]) || (e.length < 2) || !(e[1] instanceof Number))
		    continue;
		String[] in = inputs.get(((Number)e[1]).intValue());
		String item = BotContext.itemname(w);
		if((in == null) || (item == null) || same(in[0], item) || in[0].equals(ItemKind.base(item)))
		    continue;
		if(RecipeGroups.learn(in[0], in[1], item)) {
		    learned = true;
		    mgr.log(String.format("Learned: %s is one of %s", Inv.shortname(item), RecipeGroups.label(in[0])));
		}
	    }
	}
	if(learned)
	    mgr.areas.tidyall();
    }

    /* An input's resource and name, or null while they load. */
    private static String[] input(Makewindow.Spec sp) {
	try {
	    ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, sp.info());
	    if((sp.item == null) || (nm == null))
		return(null);
	    return(new String[] {sp.item.res.get().name, nm.str.text});
	} catch(Loading l) {
	    return(null);
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    /* The input names the item itself (gfx/invobjs/straw, or a small/ copy of it), not a group. */
    private static boolean same(String input, String item) {
	return(input.substring(input.lastIndexOf('/') + 1).equalsIgnoreCase(item.substring(item.lastIndexOf('/') + 1)));
    }

    /* Building sign windows: a Build button and slots. Each material is learned once per window. */
    private static void signs(BotManager mgr, GameUI gui) {
	for(Window w : gui.children(Window.class)) {
	    if(signsseen.contains(w) || !issign(w))
		continue;
	    List<String[]> sl = slots(w);
	    if(sl == null)
		continue;
	    signsseen.add(w);
	    for(String[] s : sl) {
		if(BuildGroups.learn(s[0], s[1]))
		    mgr.log(String.format("New building material: %s (choose its items in the Scheduler's Orders tab, Construction groups)", s[1]));
	    }
	}
    }

    /* A building sign's window: a Build button and at least one slot. */
    public static boolean issign(Window w) {
	if(w.children(ISBox.class).isEmpty())
	    return(false);
	String b = GameFacts.s("btn.build");
	for(Button x : w.children(Button.class)) {
	    if((x.text != null) && b.equals(x.text.text))
		return(true);
	}
	return(false);
    }

    /* The sign's materials in order: {resource, name, put in, needed}; null while one loads. */
    public static List<String[]> slots(Window w) {
	List<String[]> ret = new ArrayList<>();
	try {
	    for(ISBox b : w.children(ISBox.class)) {
		Resource r = b.itemres().get();
		Resource.Tooltip tt = r.layer(Resource.tooltip);
		ret.add(new String[] {r.name, (tt != null) ? tt.t : r.name.substring(r.name.lastIndexOf('/') + 1),
				      Integer.toString(b.count), Integer.toString(b.capacity)});
	    }
	} catch(Loading l) {
	    return(null);
	}
	return(ret);
    }
}
