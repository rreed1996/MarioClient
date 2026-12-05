package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.io.*;
import java.net.URI;
import java.util.*;

/**
 * gamecheck open=yes range=40 fix=no
 *
 * The game check (owner, 2026-12-05): after a game update, finds which of
 * the game facts the bots rely on (GameFacts) no longer hold, before the
 * scheduled runs run into them. Nothing is changed in the game: objects are
 * opened and closed, menus opened and cancelled.
 *  - Every object and crop name is asked of the game's server (never the
 *    local cache, which keeps old files).
 *  - Menu actions: in the character's action menu.
 *  - Item infos: the quality info on the items carried.
 *  - open=yes: the nearest barrel, cistern, trough, compost bin and chicken
 *    coop within range are opened: window titles, buttons, bars, and the
 *    state numbers against what the window says (a full trough must show
 *    the full number, and the other way round); a drink container's menu
 *    (Drink), a ripe crop's menu (Harvest); crop stages above the known
 *    final stage are reported.
 * Each fact comes out OK, CHANGED (with the fix, e.g. `!fact win.cistern
 * Water Cistern`), or "not checked" with why. fix=yes writes the clear fixes
 * (window titles, menu options, crop stages) to gamefacts.txt; they take
 * effect at the next start. Problems go to #scheduler-notifications and
 * make the run fail; the summary goes to #information; the whole report to
 * ~/.haven-bot/gamecheck.txt and the bot log.
 */
public class GameCheckBot extends Bot {
    enum St {
	OK("OK"), BAD("CHANGED"), FIXED("FIXED"), SKIP("not checked");
	final String title;
	St(String title) {this.title = title;}
    }

    static class Line {
	final St st;
	final String key, msg, fix;
	Line(St st, String key, String msg, String fix) {this.st = st; this.key = key; this.msg = msg; this.fix = fix;}
	public String toString() {
	    return(String.format("%-11s %-22s %s%s", st.title, key, msg, (fix == null) ? "" : ("  -> !fact " + key + " " + fix)));
	}
    }

    private final Map<String, Line> lines = new LinkedHashMap<>();
    private BotContext ctx;
    private boolean fix;

    private void put(St st, String key, String fix, String fmt, Object... args) {
	Line l = lines.get(key);
	/* A problem found once stays a problem; OK beats "not checked". */
	if((l != null) && ((l.st == St.BAD) || (l.st == St.FIXED) || ((l.st == St.OK) && (st == St.SKIP))))
	    return;
	lines.put(key, new Line(st, key, (args.length == 0) ? fmt : String.format(fmt, args), fix));
    }
    private void ok(String key, String fmt, Object... args) {put(St.OK, key, null, fmt, args);}
    private void skip(String key, String fmt, Object... args) {put(St.SKIP, key, null, fmt, args);}

    /** A fact that no longer holds; fix is its new value when known, autofix: clear enough to write with fix=yes. */
    private void bad(String key, String fix, boolean autofix, String fmt, Object... args) {
	if(this.fix && autofix && (fix != null)) {
	    GameFacts.set(key, fix);
	    put(St.FIXED, key, fix, fmt + " (written to gamefacts.txt; takes effect at the next start)", args);
	} else {
	    put(St.BAD, key, fix, fmt, args);
	}
    }

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	this.ctx = ctx;
	boolean open = !arg(args, "open", "yes").toLowerCase().startsWith("n");
	fix = arg(args, "fix", "no").toLowerCase().startsWith("y");
	double range = Math.max(1, Math.min(100, Double.parseDouble(arg(args, "range", "40")))) * MCache.tilesz.x;
	ctx.log("Game check: %s", open ? "names on the server, then nearby objects and menus" : "names on the server only");

	ctx.note("Asking the game's server for every object and crop name");
	server();
	ctx.check();
	actions();
	iteminfos();
	if(open) {
	    for(String obj : new String[] {"obj.barrel", "obj.cistern", "obj.trough", "obj.compostbin", "obj.chickencoop"}) {
		ctx.check();
		object(obj, range);
	    }
	    ctx.check();
	    drinkmenu();
	    ctx.check();
	    crops(range);
	    ctx.check();
	    procmenus();
	}
	for(GameFacts.Fact f : GameFacts.all()) {
	    if(!lines.containsKey(f.key))
		skip(f.key, open ? "only seen in use (%s)" : "open=no (%s)", f.note);
	}
	report();
    }

    /* ---- Names on the server ---- */

    /** Does the game's server have resource name? TRUE, FALSE, or null when it couldn't be asked. */
    public static Boolean onserver(String name) {
	URI base = Resource.resurl.get();
	if(base == null)
	    return(null);
	try(InputStream in = new Resource.HttpSource(base).get(name)) {
	    return(true);
	} catch(FileNotFoundException e) {
	    return(false);
	} catch(IOException e) {
	    return(null);
	}
    }

    /** Every object/folder/ground/action fact with a name to ask for, and the bots' crops. */
    public static Map<String, String> probes() {
	Map<String, String> ret = new LinkedHashMap<>();
	for(GameFacts.Fact f : GameFacts.all()) {
	    if(f.probe != null)
		ret.put(f.key, f.changed() ? f.value() : f.probe);
	}
	for(Crops.Crop c : Crops.all)
	    ret.put("crop." + c.plant, c.gob());
	return(ret);
    }

    private void server() {
	int unreach = 0;
	for(Map.Entry<String, String> e : probes().entrySet()) {
	    ctx.check();
	    Boolean has = onserver(e.getValue());
	    String key = e.getKey();
	    if(has == null) {
		unreach++;
		skip(key, "couldn't ask the server for %s", e.getValue());
	    } else if(has) {
		ok(key, "%s is on the server", e.getValue());
	    } else if(key.startsWith("crop.")) {
		bad(key, null, false, "no plant %s on the server: the crop was renamed or removed (Crops.java)", e.getValue());
	    } else {
		bad(key, null, false, "%s is not on the server any more: find its new name (Window log / Record my actions)", e.getValue());
	    }
	}
	if(unreach > 0)
	    ctx.log("Game check: the server couldn't be asked about %d names (no connection?)", unreach);
	/* Folders without a sample: seen around? */
	for(GameFacts.Fact f : GameFacts.all()) {
	    if((f.kind != GameFacts.Kind.FOLDER) || (f.probe != null))
		continue;
	    String dir = f.value();
	    if(!ctx.gobs(BotContext.named(dir)).isEmpty() || (f.key.equals("dir.invitems") && invres(dir)))
		ok(f.key, "objects starting with %s seen", dir);
	    else
		skip(f.key, "nothing starting with %s around now", dir);
	}
    }

    private boolean invres(String dir) {
	synchronized(ctx.ui) {
	    for(GItem it : ctx.gui.children(GItem.class)) {
		try {
		    if(it.resource().name.startsWith(dir))
			return(true);
		} catch(Loading l) {
		}
	    }
	}
	return(false);
    }

    /* ---- Menu actions ---- */

    private void actions() {
	String plow = GameFacts.s("act.handplow");
	boolean menu = false, found = false;
	synchronized(ctx.ui) {
	    if(ctx.gui.menu != null) {
		menu = true;
		for(MenuGrid.Pagina p : ctx.gui.menu.paginae) {
		    try {
			if(plow.equals(p.res().name))
			    found = true;
		    } catch(Loading l) {
		    }
		}
	    }
	}
	if(found)
	    ok("act.handplow", "%s is in the action menu", plow);
	else if(menu && !lines.containsKey("act.handplow"))
	    skip("act.handplow", "not in this character's action menu (it may lack the skill)");
    }

    /* ---- Item infos ---- */

    private void iteminfos() {
	String q = GameFacts.s("info.quality");
	int items = 0, withq = 0;
	Set<String> kinds = new TreeSet<>();
	synchronized(ctx.ui) {
	    for(GItem it : ctx.gui.children(GItem.class)) {
		List<ItemInfo> info;
		try {
		    info = it.info();
		} catch(RuntimeException e) {
		    continue;
		}
		items++;
		boolean has = false;
		for(ItemInfo ii : info) {
		    String nm = ii.getClass().getSimpleName();
		    kinds.add(nm);
		    if(nm.contains(q))
			has = true;
		}
		if(has)
		    withq++;
	    }
	}
	if(items == 0)
	    skip("info.quality", "no items carried to look at");
	else if(withq > 0)
	    ok("info.quality", "%d of %d carried items have a %s info", withq, items, q);
	else
	    bad("info.quality", null, false, "none of %d carried items has an info named with \"%s\"; infos seen: %s", items, q, kinds);
    }

    /* ---- Objects ---- */

    private Gob near(String res, double range) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(null);
	List<Gob> l = ctx.gobs(g -> res.equals(BotContext.resname(g)) && !BotContext.carried(g) && (g.rc.dist(me) <= range));
	return(ctx.nearest(l));
    }

    private Window newwindow(Set<Window> before) {
	synchronized(ctx.ui) {
	    for(Window w : ctx.gui.children(Window.class)) {
		if(!before.contains(w) && w.visible())
		    return(w);
	    }
	}
	return(null);
    }

    /** Opens g and returns the window that opened (whatever its title), or null. */
    private Window opennew(Gob g, String what) {
	if(ctx.holding())
	    ctx.putback();
	Set<Window> before;
	synchronized(ctx.ui) {before = new HashSet<>(ctx.gui.children(Window.class));}
	ctx.note("Game check: opening the %s at %s", what, g.rc);
	boolean near = ctx.reach(g);
	ctx.rclick(g);
	if(!ctx.waitfor(() -> (newwindow(before) != null) || (ctx.flowermenu() != null), near ? 6000 : 20000))
	    return(null);
	FlowerMenu m = ctx.flowermenu();
	if((m != null) && (newwindow(before) == null)) {
	    ctx.log("Game check: the %s opened a menu instead of a window: %s", what, options(m));
	    synchronized(ctx.ui) {m.wdgmsg("cl", -1);}
	    return(null);
	}
	Window w = newwindow(before);
	ctx.waitfor(() -> !ctx.texts(w).isEmpty(), 1500);
	ctx.sleep(300);
	return(w);
    }

    private static List<String> buttons(BotContext ctx, Window w) {
	List<String> ret = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(Button b : w.children(Button.class)) {
		if(b.text != null)
		    ret.add(b.text.text);
	    }
	}
	return(ret);
    }

    private static List<String> barnames(BotContext ctx, Window w) {
	List<String> ret = new ArrayList<>();
	synchronized(ctx.ui) {
	    for(LayerMeter m : w.children(LayerMeter.class)) {
		try {
		    m.info();
		} catch(RuntimeException e) {
		    continue;
		}
		ret.addAll(BotContext.fieldtexts(m));
	    }
	}
	return(ret);
    }

    private static String what(String obj) {
	switch(obj) {
	case "obj.compostbin": return("compost bin");
	case "obj.chickencoop": return("chicken coop");
	default: return(obj.substring(obj.indexOf('.') + 1));
	}
    }

    private void object(String obj, double range) {
	String res = GameFacts.s(obj), what = what(obj);
	List<GameFacts.Fact> facts = new ArrayList<>();
	for(GameFacts.Fact f : GameFacts.all()) {
	    if(obj.equals(f.obj))
		facts.add(f);
	}
	Gob g = near(res, range);
	if(g == null) {
	    for(GameFacts.Fact f : facts)
		skip(f.key, "no %s within range to open", what);
	    return;
	}
	long mark = BotContext.marker(g);
	Window w = opennew(g, what);
	if(w == null) {
	    for(GameFacts.Fact f : facts)
		skip(f.key, "the %s at %s didn't open", what, g.rc);
	    return;
	}
	try {
	    for(GameFacts.Fact f : facts) {
		String v = f.value();
		switch(f.kind) {
		case WINDOW:
		    if(v.equals(w.cap))
			ok(f.key, "the %s's window is \"%s\"", what, v);
		    else
			bad(f.key, w.cap, true, "the %s's window is now called \"%s\", not \"%s\"", what, w.cap, v);
		    break;
		case BUTTON: {
		    List<String> bs = buttons(ctx, w);
		    if(bs.contains(v))
			ok(f.key, "the %s's window has a %s button", what, v);
		    else if(f.key.equals("btn.take") && !Barrels.filled(g))
			skip(f.key, "the nearest barrel is empty (a Take button shows only with something in it)");
		    else
			bad(f.key, null, false, "no \"%s\" button in the %s's window; buttons: %s", v, what, bs);
		    break;
		}
		case BAR:
		    if(FeedBot.bar(ctx, w, v) >= 0)
			ok(f.key, "the %s's window has a bar named with \"%s\"", what, v);
		    else
			bad(f.key, null, false, "no bar named with \"%s\" in the %s's window; bars: %s", v, what, barnames(ctx, w));
		    break;
		default:
		    break;
		}
	    }
	    numbers(obj, g, w, mark);
	} finally {
	    ctx.closewindow(w);
	}
    }

    /** State numbers and full levels against what the open window says. */
    private void numbers(String obj, Gob g, Window w, long mark) {
	switch(obj) {
	case "obj.cistern": {
	    double cap = GameFacts.d("num.cistern.litres");
	    double l = Swill.readcistern(ctx.texts(w))[0];
	    if(l > cap + 0.5)
		bad("num.cistern.litres", null, false, "a cistern reads %.1f l, more than %.0f", l, cap);
	    else if(l >= cap - 0.5)
		ok("num.cistern.litres", "a full cistern reads %.1f l", l);
	    else
		skip("num.cistern.litres", "the nearest cistern isn't full (%.1f l)", Math.max(l, 0));
	    break;
	}
	case "obj.trough": {
	    double cap = GameFacts.d("num.trough.litres");
	    double l = Swill.readcistern(ctx.texts(w))[0];
	    long full = GameFacts.i("mark.trough.full");
	    if(l > cap + 0.5) {
		bad("num.trough.litres", null, false, "a trough reads %.1f l, more than %.0f", l, cap);
	    } else if(l >= cap - 0.5) {
		ok("num.trough.litres", "a full trough reads %.1f l", l);
		if(mark == full)
		    ok("mark.trough.full", "a full trough shows %d", mark);
		else
		    bad("mark.trough.full", Long.toString(mark), false, "a full trough (%.1f l) shows state %d", l, mark);
	    } else {
		skip("num.trough.litres", "the nearest trough isn't full (%.1f l)", Math.max(l, 0));
		if(mark == full)
		    bad("mark.trough.full", null, false, "a trough with %.1f l shows %d, the full number", Math.max(l, 0), mark);
		else
		    skip("mark.trough.full", "the nearest trough isn't full (state %d)", mark);
	    }
	    break;
	}
	case "obj.chickencoop": {
	    flag("mark.coop.fodder", "fodder", FeedBot.bar(ctx, w, GameFacts.s("bar.fodder")), mark);
	    flag("mark.coop.water", "water", FeedBot.bar(ctx, w, GameFacts.s("bar.drink")), mark);
	    break;
	}
	case "obj.compostbin": {
	    double fl = FeedBot.fill(ctx, w);
	    long full = GameFacts.i("mark.bin.full");
	    if(fl < 0)
		skip("mark.bin.full", "no fill bar in the compost bin's window");
	    else if((fl >= 0.999) == (mark == full))
		put((fl >= 0.999) ? St.OK : St.SKIP, "mark.bin.full", null, (fl >= 0.999) ? "a full bin shows %d" : "the nearest bin isn't full (state %d)", mark);
	    else
		bad("mark.bin.full", (fl >= 0.999) ? Long.toString(mark) : null, false, "a bin %s full shows state %d", (fl >= 0.999) ? "that is" : "that isn't", mark);
	    break;
	}
	}
    }

    /** A coop flag against its bar: full bar <-> flag set. */
    private void flag(String key, String what, double bar, long mark) {
	long bit = GameFacts.i(key);
	if(bar < 0) {
	    skip(key, "no %s bar to compare with", what);
	    return;
	}
	boolean full = bar >= 0.999, set = (mark >= 0) && ((mark & bit) != 0);
	if(full && set)
	    ok(key, "a coop full of %s shows state %d (flag %d set)", what, mark, bit);
	else if(!full && !set)
	    skip(key, "the nearest coop isn't full of %s (state %d)", what, mark);
	else
	    bad(key, null, false, "a coop %s of %s (%.0f%%) shows state %d, flag %d %s", full ? "full" : "not full", what, bar * 100, mark, bit, set ? "set" : "not set");
    }

    /* ---- Menus ---- */

    private static List<String> options(FlowerMenu m) {
	List<String> ret = new ArrayList<>();
	if((m != null) && (m.opts != null)) {
	    for(FlowerMenu.Petal p : m.opts)
		ret.add(p.name);
	}
	return(ret);
    }

    /** Waits for a menu, reads its options and closes it without choosing. */
    private List<String> readmenu(long timeout) {
	if(!ctx.waitfor(() -> {FlowerMenu m = ctx.flowermenu(); return((m != null) && (m.opts != null));}, timeout))
	    return(null);
	FlowerMenu m = ctx.flowermenu();
	List<String> ret;
	synchronized(ctx.ui) {
	    ret = options(m);
	    m.wdgmsg("cl", -1);
	}
	ctx.waitfor(() -> ctx.flowermenu() == null, 1500);
	return(ret);
    }

    private void menufact(String key, List<String> opts, String what) {
	String v = GameFacts.s(key);
	if(opts == null) {
	    skip(key, "no menu came up for %s", what);
	} else if(opts.contains(v)) {
	    ok(key, "%s has \"%s\"", what, v);
	} else {
	    String cand = null;
	    for(String o : opts) {
		if(o.equalsIgnoreCase(v) || o.toLowerCase().contains(v.toLowerCase()))
		    cand = (cand == null) ? o : "";
	    }
	    boolean clear = (cand != null) && !cand.isEmpty();
	    bad(key, clear ? cand : null, clear, "%s has no \"%s\"; options: %s", what, v, opts);
	}
    }

    private void drinkmenu() {
	List<GItem> d = Needs.drinks(ctx);
	if(d.isEmpty()) {
	    skip("menu.drink", "nothing to drink carried");
	    return;
	}
	if(ctx.holding())
	    ctx.putback();
	GItem it = d.get(0);
	ctx.note("Game check: opening a drink's menu");
	synchronized(ctx.ui) {it.wdgmsg("iact", Coord.z, 0);}
	menufact("menu.drink", readmenu(3000), "a drink container's menu");
    }

    /** Lettuce, watermelon, pumpkin carried: their Split/Slice menu. */
    private void procmenus() {
	Map<String, String> done = new HashMap<>();
	for(Crops.Crop c : Crops.all) {
	    if((c.proc == null) || (c.ground == null))
		continue;
	    String key = c.proc.equals(GameFacts.s("menu.split")) ? "menu.split" : "menu.slice";
	    if(done.containsKey(key))
		continue;
	    WItem item = null;
	    for(WItem w : ctx.items(ctx.maininv())) {
		try {
		    String r = w.item.resource().name;
		    if(r.contains(c.ground) && !r.contains("seed")) {
			item = w;
			break;
		    }
		} catch(Loading l) {
		}
	    }
	    if(item == null)
		continue;
	    done.put(key, c.title);
	    if(ctx.holding())
		ctx.putback();
	    ctx.iact(item);
	    menufact(key, readmenu(3000), "a " + c.title.toLowerCase() + "'s menu");
	}
	for(String key : new String[] {"menu.split", "menu.slice"}) {
	    if(!done.containsKey(key))
		skip(key, "no lettuce, watermelon or pumpkin carried");
	}
    }

    /** Crop stages seen (none may pass its final stage), and a ripe crop's menu. */
    private void crops(double range) {
	String dir = GameFacts.s("dir.plants");
	Coord2d me = ctx.mypos();
	Map<Crops.Crop, Integer> top = new HashMap<>();
	Gob ripe = null;
	Crops.Crop ripec = null;
	for(Gob g : ctx.gobs(BotContext.named(dir))) {
	    String r = BotContext.resname(g);
	    if((r == null) || !r.startsWith(dir))
		continue;
	    Crops.Crop c = Crops.find(r.substring(dir.length()));
	    int st = CropMarker.stage(g);
	    if((c == null) || (st < 0))
		continue;
	    top.merge(c, st, Math::max);
	    if((st == c.stage) && (me != null) && (g.rc.dist(me) <= range) && ((ripe == null) || (g.rc.dist(me) < ripe.rc.dist(me)))) {
		ripe = g;
		ripec = c;
	    }
	}
	for(Map.Entry<Crops.Crop, Integer> e : top.entrySet()) {
	    Crops.Crop c = e.getKey();
	    String key = "crop." + c.plant + ".stage";
	    if(e.getValue() > c.stage)
		bad(key, Integer.toString(e.getValue()), true, "%s seen at stage %d, past its known final stage %d", c.title, e.getValue(), c.stage);
	    else if(e.getValue() == c.stage)
		ok(key, "%s seen ripe at stage %d", c.title, c.stage);
	}
	if(ripe == null) {
	    skip("menu.harvest", "no ripe crop within range");
	    return;
	}
	if(ctx.holding())
	    ctx.putback();
	ctx.note("Game check: opening a ripe %s's menu", ripec.title.toLowerCase());
	ctx.reach(ripe);
	ctx.rclick(ripe);
	menufact("menu.harvest", readmenu(8000), "a ripe " + ripec.title.toLowerCase() + "'s menu");
    }

    /* ---- Report ---- */

    private void report() {
	int ok = 0, bad = 0, fixed = 0, skip = 0;
	List<String> out = new ArrayList<>(), probs = new ArrayList<>();
	out.add("Game check " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date()));
	for(Line l : lines.values()) {
	    switch(l.st) {
	    case OK: ok++; break;
	    case BAD: bad++; probs.add(l.key + ": " + l.msg + ((l.fix == null) ? "" : (" (`!fact " + l.key + " " + l.fix + "`)"))); break;
	    case FIXED: fixed++; probs.add(l.key + ": " + l.msg); break;
	    case SKIP: skip++; break;
	    }
	}
	/* Problems first, then OK, then not checked. */
	for(St s : new St[] {St.BAD, St.FIXED, St.OK, St.SKIP}) {
	    for(Line l : lines.values()) {
		if(l.st == s)
		    out.add(l.toString());
	    }
	}
	try {
	    java.nio.file.Files.write(Store.dir().resolve("gamecheck.txt"), out, java.nio.charset.StandardCharsets.UTF_8);
	} catch(IOException e) {
	}
	for(String ln : out)
	    ctx.log("%s", ln);
	String sum = String.format("Game check: %d OK, %d changed%s, %d not checked (report in gamecheck.txt)",
				   ok, bad, (fixed > 0) ? String.format(", %d fixed", fixed) : "", skip);
	ctx.log("%s", sum);
	Notify.info("%s", sum);
	if(!probs.isEmpty()) {
	    Notify.alert("gamecheck", "Game check found %d game fact(s) changed: %s", probs.size(), String.join("; ", probs));
	    if(bad > 0)
		throw(new IllegalStateException(bad + " game fact(s) changed: " + String.join("; ", probs)));
	}
    }

    /* ---- Quick check at the game's start ---- */

    private static boolean quickstarted = false;

    /**
     * From BotManager at the game's start, at most once a day per computer:
     * the server names only, in the background; an alert if one is gone, so
     * a renamed object is known before a scheduled run needs it.
     */
    public static synchronized void quick() {
	if(quickstarted)
	    return;
	quickstarted = true;
	java.nio.file.Path f = Store.dir().resolve("gamecheck-quick.txt");
	if(f.toFile().exists() && (System.currentTimeMillis() - f.toFile().lastModified() < 20 * 3600 * 1000L))
	    return;
	Thread t = new Thread(() -> {
		List<String> gone = new ArrayList<>();
		int asked = 0;
		for(Map.Entry<String, String> e : probes().entrySet()) {
		    Boolean has = onserver(e.getValue());
		    if(has == null)
			continue;
		    asked++;
		    if(!has)
			gone.add(e.getKey() + " (" + e.getValue() + ")");
		}
		if(asked == 0)
		    return;	/* No connection: try again next start. */
		try {
		    java.nio.file.Files.write(f, Arrays.asList(new Date().toString(), "gone: " + gone),
					      java.nio.charset.StandardCharsets.UTF_8);
		} catch(IOException e) {
		}
		if(!gone.isEmpty())
		    Notify.alert("gamecheck-quick", "The game no longer has %d name(s) the bots use: %s. Run the Game check bot (gamecheck) for the whole picture.",
				 gone.size(), String.join(", ", gone));
	}, "Game facts quick check");
	t.setDaemon(true);
	t.start();
    }
}
