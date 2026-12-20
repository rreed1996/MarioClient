package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * pickitems: picks up the items lying on the ground in a rectangle dragged on the map and stores them
 * where they belong (owner, 2026-12-20).
 *
 * The rectangle is dragged when the job starts, as for liftdump, and is not saved as an area. A big
 * rectangle is worked in sections of up to 31x31 tiles: the character first walks to every section and
 * counts the kinds of item lying there. A window then lists them with their counts; clicking one picks
 * up every item of that kind in the rectangle, section by section (Shift+right-click, which takes the
 * ones near of that kind), and stores them like deposit whenever the inventory fills and at the end.
 * The list then comes back with the kinds left, until Done. Where several kinds of one group lie
 * there (boards of different woods), an "Any board" button picks up all of them at once. What no
 * area takes stays carried: the job never drops what it picked up.
 */
public class PickItems extends Bot {
    /* The rectangle dragged by the player, absolute tiles; null until dragged. */
    private volatile Area rect = null;
    /* The window's answer: null while open, empty for Done, else the kinds clicked (one, or a group's). */
    private volatile Set<String> pick = null;
    private MCache.RectOverlay ol = null;

    /* Inventory size of an item, learned from the first copy picked up (ground kind -> squares). */
    private final Map<String, Coord> sizes = new HashMap<>();
    /* Items that couldn't be reached, passed over for the run. */
    private final Set<Long> passed = new HashSet<>();
    /* Counts for the summary (ground kind -> picked up). */
    private final Map<String, Integer> picked = new TreeMap<>();
    /* Inventory names this job picked up, stored at the end of each kind. */
    private final Set<String> got = new TreeSet<>();
    /* Inventory names no area had room for: they stay carried. */
    private final Set<String> nowhere = new TreeSet<>();

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	if(ctx.holding()) {
	    ctx.putback();
	    if(ctx.holding())
		throw(new IllegalStateException("Something is on the cursor and doesn't fit back in the inventory: put it away and start again"));
	}
	try {
	    drag(ctx);
	    Area r = rect;
	    List<Area> secs = Sections.snake(r, Sections.SIZE);
	    ctx.log("Pick up items: %dx%d tiles, %d section%s; walking through them to see what lies there",
		    r.sz().x, r.sz().y, secs.size(), (secs.size() == 1) ? "" : "s");
	    Map<String, Set<Long>> kinds = survey(ctx, secs);
	    while(true) {
		kinds.values().removeIf(Set::isEmpty);
		if(kinds.isEmpty()) {
		    ctx.log("Pick up items: nothing (more) lying in the rectangle");
		    break;
		}
		Set<String> k = choose(ctx, kinds);
		if(k == null)
		    break;
		ctx.log("Pick up items: picking up %s", names(k));
		boolean ok = work(ctx, secs, k);
		kinds.keySet().removeAll(k);
		if(!ok)
		    break;
	    }
	} finally {
	    unoutline(ctx);
	    summary(ctx);
	}
    }

    /* Choosing */

    /* Asks for the rectangle and waits up to 10 minutes for the drag. */
    private void drag(BotContext ctx) {
	ctx.log("Pick up items: drag a rectangle on the map over the items to pick up");
	synchronized(ctx.ui) {
	    ctx.gui.map.localselect(a -> rect = a);
	}
	long end = System.currentTimeMillis() + 10 * 60000L;
	while((rect == null) && (System.currentTimeMillis() < end)) {
	    ctx.check();
	    ctx.touch();
	    ctx.sleep(100);
	}
	if(rect == null)
	    throw(new IllegalStateException("No rectangle was dragged in 10 minutes"));
	synchronized(ctx.ui) {
	    MCache map = ctx.ui.sess.glob.map;
	    ol = map.new RectOverlay(MapView.selol, rect);
	    map.add(ol);
	}
    }

    private void unoutline(BotContext ctx) {
	if(ol == null)
	    return;
	synchronized(ctx.ui) {
	    ctx.ui.sess.glob.map.remove(ol);
	}
	ol = null;
    }

    /* Is this an item lying on the ground? */
    static boolean item(Gob g, String res) {
	return((res != null) && res.startsWith(GameFacts.s("dir.grounditems")) && !BotContext.carried(g));
    }

    /* The items of kinds k (any kind if null) lying in tiles, without those passed over. */
    private List<Gob> items(BotContext ctx, Area tiles, Set<String> k) {
	return(ctx.gobs(BotContext.inarea(tiles).and(g -> {
		    String r = BotContext.resname(g);
		    return(item(g, r) && ((k == null) || k.contains(r)) && !passed.contains(g.id));
		})));
    }

    /* Walks into every section and collects the kinds lying there (each item once). */
    private Map<String, Set<Long>> survey(BotContext ctx, List<Area> secs) {
	Map<String, Set<Long>> ret = new TreeMap<>();
	for(int i = 0; i < secs.size(); i++) {
	    ctx.check();
	    if(secs.size() > 1)
		ctx.note("Looking at section %d of %d", i + 1, secs.size());
	    enter(ctx, secs.get(i));
	    for(Gob g : items(ctx, secs.get(i), null))
		ret.computeIfAbsent(BotContext.resname(g), x -> new HashSet<>()).add(g.id);
	}
	return(ret);
    }

    /* The character near the middle of section s, so its items are loaded. */
    private void enter(BotContext ctx, Area s) {
	Coord2d mid = BotContext.tilecenter(s.ul.add(s.sz().div(2)));
	double tol = Math.max(2.0, Math.min(s.sz().x, s.sz().y) / 4.0) * MCache.tilesz.x;
	Coord2d me = ctx.mypos();
	if((me != null) && (me.dist(mid) <= tol))
	    return;
	boolean ok;
	if((me != null) && (me.dist(mid) <= 40 * MCache.tilesz.x))
	    ok = ctx.walk(mid, tol);
	else
	    ok = ctx.nav.go(ctx.lc.loc(mid), tol);
	if(!ok)
	    ctx.note("Couldn't walk into the section at %s; judging it from where I stand", s.ul);
	/* Its objects come in as the character arrives: wait till the count holds still. */
	int[] last = {-1};
	ctx.waitfor(() -> {
		int n = ctx.gobs(BotContext.inarea(s)).size();
		boolean same = (n == last[0]);
		last[0] = n;
		return(same);
	    }, 3000);
    }

    /* The kinds' names for the log: "Board-pine, Board-oak". */
    private static String names(Set<String> ks) {
	List<String> l = new ArrayList<>();
	for(String k : ks)
	    l.add(LiftDump.pretty(k));
	return(String.join(", ", l));
    }

    /*
     * The group a ground item belongs to, as the Areas window's Put lists know them ("Any board" takes
     * board-pine, board-oak...), or null. Found from the item's inventory name.
     */
    static String group(String k) {
	String ground = GameFacts.s("dir.grounditems");
	if(!k.startsWith(ground))
	    return(null);
	String inv = GameFacts.s("dir.invitems") + k.substring(ground.length());
	try {
	    return(Areas.groupof(inv));
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    /* Opens the list and waits for kinds to be clicked (returned) or Done (null). */
    private Set<String> choose(BotContext ctx, Map<String, Set<Long>> kinds) {
	List<Map.Entry<String, Set<Long>>> es = new ArrayList<>(kinds.entrySet());
	es.sort((a, b) -> (b.getValue().size() != a.getValue().size()) ? (b.getValue().size() - a.getValue().size())
		: LiftDump.pretty(a.getKey()).compareTo(LiftDump.pretty(b.getKey())));
	Map<String, Integer> counts = new LinkedHashMap<>();
	for(Map.Entry<String, Set<Long>> e : es)
	    counts.put(e.getKey(), e.getValue().size());
	pick = null;
	ListWindow[] w = {null};
	/* Groups with two kinds or more lying there get a button of their own. */
	Map<String, Set<String>> groups = new TreeMap<>();
	for(String k : counts.keySet()) {
	    String gr = group(k);
	    if(gr != null)
		groups.computeIfAbsent(gr, x -> new TreeSet<>()).add(k);
	}
	groups.values().removeIf(m -> m.size() < 2);
	Map<String, Set<String>> anys = new LinkedHashMap<>();
	Map<String, Integer> anyn = new HashMap<>();
	for(Map.Entry<String, Set<String>> e : groups.entrySet()) {
	    String lbl = Areas.grouplabel(e.getKey());
	    if(lbl == null)
		continue;
	    int n = 0;
	    for(String k : e.getValue())
		n += counts.get(k);
	    anys.put(lbl, e.getValue());
	    anyn.put(lbl, n);
	}
	synchronized(ctx.ui) {
	    w[0] = Fit.fit(ctx.gui.add(new ListWindow(counts, anys, anyn), Utils.getprefc("wndc-pickitems", UI.scale(300, 150))));
	}
	ctx.log("Pick up items: click the item to pick up in the window");
	try {
	    while(pick == null) {
		ctx.check();
		ctx.touch();
		ctx.sleep(100);
	    }
	} finally {
	    synchronized(ctx.ui) {
		if(w[0].parent != null) {
		    Utils.setprefc("wndc-pickitems", w[0].c);
		    w[0].reqdestroy();
		}
	    }
	}
	return(pick.isEmpty() ? null : pick);
    }

    /* The kinds lying in the rectangle, one button each. */
    private class ListWindow extends Window {
	ListWindow(Map<String, Integer> counts, Map<String, Set<String>> anys, Map<String, Integer> anyn) {
	    super(Coord.z, "Pick up items", true);
	    Widget prev = add(new Label("Click an item to pick it all up and store it."), 0, 0);
	    for(Map.Entry<String, Set<String>> e : anys.entrySet()) {
		Set<String> ks = e.getValue();
		Button b = new Button(UI.scale(240), String.format("%s (%d)", e.getKey(), anyn.get(e.getKey())), () -> pick = ks);
		b.settip(names(ks));
		prev = add(b, prev.pos("bl").adds(0, 4));
	    }
	    int total = 0;
	    for(Map.Entry<String, Integer> e : counts.entrySet()) {
		String k = e.getKey();
		total += e.getValue();
		Button b = new Button(UI.scale(240), String.format("%s (%d)", LiftDump.pretty(k), e.getValue()), () -> pick = Collections.singleton(k));
		b.settip(k);
		prev = add(b, prev.pos("bl").adds(0, 4));
	    }
	    prev = add(new Label(String.format("%d items of %d kinds", total, counts.size())), prev.pos("bl").adds(0, 10));
	    ((Label)prev).setcolor(Theme.TEXTDIM);
	    add(new Button(UI.scale(90), "Done", () -> pick = Collections.emptySet()), prev.pos("bl").adds(0, 10));
	    pack();
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		pick = Collections.emptySet();
		return;
	    }
	    super.wdgmsg(sender, msg, args);
	}
    }

    /* Picking up */

    /* Free squares an item of kinds ks needs: the largest learned from copies picked up, else one. */
    private Coord size(Set<String> ks) {
	Coord ret = Coord.of(1, 1);
	for(String k : ks) {
	    Coord c = sizes.get(k);
	    if(c != null)
		ret = Coord.of(Math.max(ret.x, c.x), Math.max(ret.y, c.y));
	}
	return(ret);
    }

    /*
     * Picks up every item of kinds k in the rectangle, section by section, storing whenever no more fits
     * and at the end. False when the inventory can't be emptied (no area has room), which ends the job.
     */
    private boolean work(BotContext ctx, List<Area> secs, Set<String> k) throws Exception {
	for(int i = 0; i < secs.size(); i++) {
	    Area s = secs.get(i);
	    while(true) {
		ctx.check();
		enter(ctx, s);
		List<Gob> left = items(ctx, s, k);
		if(left.isEmpty())
		    break;
		if(secs.size() > 1)
		    ctx.note("Section %d of %d: %d %s to pick up", i + 1, secs.size(), left.size(), names(k));
		if(ctx.fitcount(ctx.maininv(), size(k)) == 0) {
		    if(!store(ctx))
			return(false);
		    continue;
		}
		Map<String, Integer> before = Inv.unitsbyname(ctx);
		Map<String, Integer> gbefore = counts(ctx, s, k);
		int n = Felling.pickground(ctx, s, k::contains, size(k));
		clearhand(ctx);
		learn(ctx, k, before);
		if(n > 0) {
		    /* Credited to the kinds that left the ground. */
		    Map<String, Integer> gafter = counts(ctx, s, k);
		    boolean any = false;
		    for(Map.Entry<String, Integer> e : gbefore.entrySet()) {
			int d = e.getValue() - gafter.getOrDefault(e.getKey(), 0);
			if(d > 0) {
			    picked.merge(e.getKey(), d, Integer::sum);
			    any = true;
			}
		    }
		    if(!any)
			picked.merge(k.iterator().next(), n, Integer::sum);
		    continue;
		}
		/* Nothing came in though there was room: what is left can't be reached. */
		if(ctx.fitcount(ctx.maininv(), size(k)) > 0) {
		    List<Gob> still = items(ctx, s, k);
		    for(Gob g : still)
			passed.add(g.id);
		    if(!still.isEmpty())
			ctx.log("%d %s in this section couldn't be picked up; passing them over", still.size(), names(k));
		    break;
		}
	    }
	}
	return(store(ctx));
    }

    /* How many of each kind in ks lie in tiles. */
    private Map<String, Integer> counts(BotContext ctx, Area tiles, Set<String> ks) {
	Map<String, Integer> ret = new HashMap<>();
	for(Gob g : items(ctx, tiles, ks))
	    ret.merge(BotContext.resname(g), 1, Integer::sum);
	return(ret);
    }

    /* Notes the inventory names that came in since before, and the size of copies of kinds ks not yet known. */
    private void learn(BotContext ctx, Set<String> ks, Map<String, Integer> before) {
	Map<String, Integer> now = Inv.unitsbyname(ctx);
	for(Map.Entry<String, Integer> e : now.entrySet()) {
	    if(e.getValue() > before.getOrDefault(e.getKey(), 0))
		got.add(e.getKey());
	}
	Coord big = null;
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if((nm != null) && (now.getOrDefault(nm, 0) > before.getOrDefault(nm, 0))) {
		Coord c = BotContext.itemsize(w);
		big = (big == null) ? c : Coord.of(Math.max(big.x, c.x), Math.max(big.y, c.y));
	    }
	}
	if(big != null) {
	    for(String k : ks)
		sizes.putIfAbsent(k, big);
	}
    }

    /*
     * With the inventory full, the last copy picked up lands on the cursor (owner 2026-12-20): it is
     * dropped at the character's feet, to be picked up again after the storage trip.
     */
    private static void clearhand(BotContext ctx) {
	if(!ctx.holding())
	    return;
	ctx.dropheld();
	if(!ctx.waitfor(() -> !ctx.holding(), 3000))
	    ctx.note("Couldn't drop the item on the cursor");
    }

    /* Stores what was picked up, like deposit. False when some of it found no room anywhere. */
    private boolean store(BotContext ctx) throws Exception {
	clearhand(ctx);
	got.removeIf(n -> Inv.units(ctx, w -> n.equals(BotContext.itemname(w))) == 0);
	if(got.isEmpty())
	    return(true);
	List<String> left = Felling.store(ctx, new TreeSet<>(got), Collections.emptySet());
	if(left.isEmpty())
	    return(true);
	List<String> nl = new ArrayList<>();
	for(String n : left)
	    nl.add(Inv.shortname(n));
	nowhere.addAll(nl);
	ctx.log("Pick up items: no area has room for %s; it stays in the inventory and the job ends", String.join(", ", nl));
	return(false);
    }

    /* One line to the bot log, and to #information when anything was picked up. */
    private void summary(BotContext ctx) {
	int n = 0;
	List<String> parts = new ArrayList<>();
	for(Map.Entry<String, Integer> e : picked.entrySet()) {
	    n += e.getValue();
	    parts.add(e.getValue() + " " + LiftDump.pretty(e.getKey()));
	}
	if((n == 0) && nowhere.isEmpty())
	    return;
	List<String> lines = new ArrayList<>();
	lines.add(String.format("🧺 **Picked up and stored %d item%s**%s", n, (n == 1) ? "" : "s",
				parts.isEmpty() ? "" : (": " + String.join(", ", parts))));
	if(!nowhere.isEmpty())
	    lines.add("No area had room for (still carried): " + String.join(", ", nowhere));
	ctx.log("%s", String.join("; ", lines));
	Notify.post("pickitems", lines);
    }
}
