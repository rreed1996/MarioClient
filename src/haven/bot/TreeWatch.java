package haven.bot;

import haven.*;
import java.util.*;

/*
 * Learns from the pots on screen, in bot runs and the player's own play: which item makes a pot
 * read "Planted X", which tree stands where a pot reading "Sprouted X" was planted, and the kinds of
 * tree and bush in view, and which tree menu option gave seeds when picked by hand.
 */
public class TreeWatch {
    private static final Map<GItem, String> lines = new WeakHashMap<>();
    private static String held = null;
    private static double heldat = -100, t = 0, last = 0;
    /* Tree and bush names already noted this session, and when the world was last looked over. */
    private static final Set<String> noted = new HashSet<>();
    private static double scanned = 0;
    /* A tree option picked by hand: the tree, the option, the inventory before, and when (UI time t). */
    private static String picktree = null, pickopt = null;
    private static Map<String, Integer> pickbefore = null;
    private static double pickat = -100;

    /* From UI.wdgmsg: an option chosen from a menu on a tree. Only by hand, the bots learn in Felling. */
    public static void sent(Widget sender, String msg, Object[] args) {
	if(!(sender instanceof FlowerMenu) || !msg.equals("cl") || (args.length == 0) || !(args[0] instanceof Integer))
	    return;
	GameUI gui = sender.getparent(GameUI.class);
	if((gui == null) || (gui.map == null) || (gui.maininv == null) || BotManager.get(gui).running())
	    return;
	FlowerMenu m = (FlowerMenu)sender;
	String opt = null;
	for(FlowerMenu.Petal p : (m.opts == null) ? new FlowerMenu.Petal[0] : m.opts) {
	    if(p.num == (Integer)args[0])
		opt = p.name;
	}
	Gob g = gui.ui.sess.glob.oc.getgob(Ledger.lastgob());
	String res = (g == null) ? null : GobView.resname(g);
	if((opt == null) || (res == null) || !Trees.istree(res) || opt.equals(GameFacts.s("menu.chop")))
	    return;
	picktree = res;
	pickopt = opt;
	pickbefore = carried(gui);
	pickat = t;
    }

    private static Map<String, Integer> carried(GameUI gui) {
	Map<String, Integer> ret = new HashMap<>();
	for(WItem w : gui.maininv.children(WItem.class)) {
	    String nm = BotContext.itemname(w);
	    if(nm != null)
		ret.merge(nm, BotContext.units(w), Integer::sum);
	}
	return(ret);
    }

    /* Within 30 s of a hand-picked tree option: a seed coming into the inventory teaches that option. */
    private static void pickcheck(BotManager m, GameUI gui) {
	if(pickopt == null)
	    return;
	if(t - pickat > 30) {
	    pickopt = null;
	    return;
	}
	for(Map.Entry<String, Integer> e : carried(gui).entrySet()) {
	    if((e.getValue() > pickbefore.getOrDefault(e.getKey(), 0)) && Trees.isseed(e.getKey(), null)) {
		if(Trees.learnpick(picktree, pickopt))
		    m.log(String.format("Learned: \"%s\" gives seeds on %s", pickopt, Inv.shortname(picktree)));
		pickopt = null;
		return;
	    }
	}
    }

    /* From BotManager.tick on the UI thread. */
    static void tick(BotManager m, double dt) {
	t += dt;
	GameUI gui = m.gui;
	/* The item on the cursor, kept a few seconds after it leaves (it is used up going into a pot). */
	if(gui.vhand != null) {
	    String h = BotContext.itemname(gui.vhand);
	    if((h != null) && !Pots.ispot(h)) {
		held = h;
		heldat = t;
	    }
	}
	if(t - last < 0.25)
	    return;
	last = t;
	if(t - scanned >= 5) {
	    scanned = t;
	    notekinds(gui);
	}
	pickcheck(m, gui);
	for(WItem wi : gui.children(WItem.class)) {
	    String res = BotContext.itemname(wi);
	    if(!Pots.ispot(res))
		continue;
	    String now = Pots.line(wi.item);
	    if(now.isEmpty())
		continue;
	    String was = lines.put(wi.item, now);
	    if((was == null) || was.equals(now))
		continue;
	    Pots.State a = Pots.state(was), b = Pots.state(now);
	    if((b == Pots.State.PLANTED) && (a == Pots.State.FILLING) && (held != null) && (t - heldat < 5)) {
		if(Trees.learnseed(Pots.tree(now), held))
		    m.log(String.format("Learned: %s plants %s", Inv.shortname(held), Pots.tree(now)));
	    } else if((a == Pots.State.SPROUTED) && (b == Pots.State.EMPTY)) {
		String tree = planted(gui);
		if((tree != null) && Trees.learntree(Pots.tree(was), tree))
		    m.log(String.format("Learned: a pot reading %s grows the tree %s", Pots.tree(was), tree));
	    }
	}
    }

    /* Notes every kind of tree, bush and log in view, for the kind menus of the Areas window. */
    private static void notekinds(GameUI gui) {
	List<String> fresh = new ArrayList<>();
	OCache oc = gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob g : oc) {
		String nm = GobView.resname(g);
		if((nm != null) && !noted.contains(nm) && (Trees.istree(nm) || Trees.islog(nm)))
		    fresh.add(nm);
	    }
	}
	for(String nm : fresh) {
	    noted.add(nm);
	    Trees.seen(nm);
	}
    }

    /* The young tree standing on the player's own tile, where a pot was just planted; null if none. */
    private static String planted(GameUI gui) {
	Gob pl = gui.map.player();
	if(pl == null)
	    return(null);
	Gob best = null;
	OCache oc = gui.ui.sess.glob.oc;
	synchronized(oc) {
	    for(Gob g : oc) {
		String nm = GobView.resname(g);
		if(!Trees.istree(nm) || Trees.grown(g) || (g.rc.dist(pl.rc) > MCache.tilesz.x))
		    continue;
		if((best == null) || (g.rc.dist(pl.rc) < best.rc.dist(pl.rc)))
		    best = g;
	    }
	}
	return((best == null) ? null : Trees.treeof(GobView.resname(best)));
    }
}
