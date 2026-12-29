package haven.bot;

import haven.*;
import haven.sched.Json;
import java.nio.file.*;
import java.util.*;

/*
 * Periodic scan of open windows: item catalog (items.txt, icons.txt),
 * container contents by map position (stock.txt), characters (chars.txt).
 */
public class Ledger {
    public static final String ITEMS = "items.txt", ICONS = "icons.txt", STOCK = "stock.txt", CHARS = "chars.txt";

    /* The last object clicked: the container a window belongs to */

    private static volatile long lastgob = -1, lastgobat = 0;

    /* The object last clicked on the map and when (ms), for LookWatch. */
    public static long lastgob() {return(lastgob);}
    public static long lastgobat() {return(lastgobat);}

    /* From UI.wdgmsg: a map click on an object. */
    public static void clicked(long gobid) {
	lastgob = gobid;
	lastgobat = System.currentTimeMillis();
    }

    /* Files: key TAB json */

    static Map<String, String> load(String file) {
	Map<String, String> m = new LinkedHashMap<>();
	for(String ln : Store.read(file)) {
	    int t = ln.indexOf('\t');
	    if(t > 0)
		m.put(ln.substring(0, t), ln.substring(t + 1));
	}
	return(m);
    }

    static void save(String file, Map<String, String> m) {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, String> e : m.entrySet())
	    out.add(e.getKey() + "\t" + e.getValue());
	Store.write(file, out);
    }

    private static Map<String, String> items = null, icons = null, stock = null, chars = null;

    private static synchronized void loadall() {
	if(items != null)
	    return;
	items = load(ITEMS);
	icons = load(ICONS);
	stock = load(STOCK);
	chars = load(CHARS);
    }

    /* Re-reads everything (another computer's data after a sync; the Scheduler). */
    public static synchronized void reload() {items = null;}

    /* Scanning (BotManager.tick) */

    private static double t = 0, at = 0, charat = -1000;
    private static double winat = 0;

    /* An open container window: whose it is, and what it held when last looked at. */
    private static class Open {
	double first, still, saved = -100;
	int n = -1;
	String key = null, area = "";
	boolean loaded = false;
	Map<String, Object> rec = null;
    }
    private static final Map<Window, Open> open = new IdentityHashMap<>();

    static void tick(BotManager m, double dt) {
	t += dt;
	if(t - winat >= 0.2) {
	    winat = t;
	    try {
		containers(m);
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	}
	if(t - at < 3)
	    return;
	at = t;
	try {
	    scan(m);
	} catch(Loading l) {
	} catch(RuntimeException e) {
	    /* Never let bookkeeping break the game. */
	}
    }

    private static void scan(BotManager m) {
	GameUI gui = m.gui;
	loadall();
	boolean itemschanged = false;
	/* Every item showing anywhere: the catalog. */
	List<WItem> all = new ArrayList<>();
	for(Widget w = gui.child; w != null; w = w.next)
	    collect(w, all);
	/*
	 * Two items showing under one internal name but differing in name, size or amount took turns
	 * being "changed" on every look, so both files (megabytes, with the pictures) were written
	 * again every 3 s. Only what is different once every item has been looked at is saved.
	 */
	Map<String, String> before;
	int iconsbefore;
	synchronized(Ledger.class) {
	    before = new HashMap<>(items);
	    iconsbefore = icons.size();
	}
	for(WItem wi : all)
	    itemschanged |= catalog(wi);
	if(itemschanged) {
	    synchronized(Ledger.class) {
		boolean itemsdiff = (items.size() != before.size());
		for(Map.Entry<String, String> e : items.entrySet()) {
		    String was = before.get(e.getKey());
		    if((was == null) || was.equals(e.getValue()))
			continue;
		    if(sameitem(was, e.getValue()))
			e.setValue(was);	/* Only "seen" moved: the saved line stands. */
		    else
			itemsdiff = true;
		}
		if(itemsdiff)
		    save(ITEMS, items);
		if(icons.size() != iconsbefore)
		    save(ICONS, icons);
	    }
	}
	/* The character, at most once a minute when something changed. */
	if(t - charat >= 60) {
	    charat = t;
	    snapshot(m, false);
	}
    }

    /* Two catalog lines saying the same but for when the item was seen. */
    private static boolean sameitem(String a, String b) {
	Map<String, Object> x = new LinkedHashMap<>(Json.obj(Json.parse(a))), y = new LinkedHashMap<>(Json.obj(Json.parse(b)));
	x.remove("seen");
	y.remove("seen");
	return(x.equals(y));
    }

    /* The object clicked just before a window opened, or null. */
    static Gob clickedgob(BotManager m) {
	return(((System.currentTimeMillis() - lastgobat) < 8000) ? m.gui.ui.sess.glob.oc.getgob(lastgob) : null);
    }

    /*
     * Containers: windows holding an inventory that isn't the character's. Looked at often, since
     * the bots open and close them quickly; saved while open and once more when closed.
     */
    private static void containers(BotManager m) {
	GameUI gui = m.gui;
	Set<Window> now = Collections.newSetFromMap(new IdentityHashMap<>());
	for(Window w : gui.children(Window.class)) {
	    if(!w.visible() || (w instanceof GItem.ContentsWindow))
		continue;
	    Inventory inv = null;
	    for(Widget c = w.child; c != null; c = c.next) {
		if(c instanceof Inventory)
		    inv = (Inventory)c;
	    }
	    if((inv == null) || (inv == gui.maininv))
		continue;
	    now.add(w);
	    Open o = open.get(w);
	    if(o == null) {
		o = new Open();
		o.first = o.still = t;
		Gob g = clickedgob(m);
		if(g != null) {
		    try {
			String key = m.lc.loc(g.rc).encode() + "|" + GobView.resname(g);
			o.area = areaof(m, g);
			o.key = key;
		    } catch(Loading l) {
		    }
		}
		open.put(w, o);
	    }
	    if(o.key == null)
		continue;
	    Map<String, Object> rec = contents(inv);
	    int n = (int)Math.round((Double)rec.get("used"));
	    if(n != o.n) {
		o.n = n;
		o.still = t;
	    }
	    /* Contents arrive after the window; an empty one is given longer (as Storing.waitloaded). */
	    o.loaded |= (t - o.still >= ((n == 0) ? 1.2 : 0.4));
	    rec.put("window", w.cap);
	    rec.put("area", o.area);
	    o.rec = rec;
	    if(o.loaded && (t - o.saved >= 3)) {
		o.saved = t;
		putstock(o);
	    }
	}
	for(Iterator<Map.Entry<Window, Open>> i = open.entrySet().iterator(); i.hasNext();) {
	    Map.Entry<Window, Open> e = i.next();
	    if(now.contains(e.getKey()))
		continue;
	    i.remove();
	    if(e.getValue().loaded)
		putstock(e.getValue());
	}
    }

    /* A record is written again unchanged once it is this old, so its time says when it was last seen. */
    public static final long FRESH = 3 * 3600000L;

    static boolean old(Map<String, Object> rec) {
	return(!(rec.get("at") instanceof Double) || (System.currentTimeMillis() - (Double)rec.get("at") > FRESH));
    }

    private static synchronized void putstock(Open o) {
	loadall();
	String js = Json.write(o.rec), was = stock.get(o.key);
	if((was != null) && samecontents(was, js) && !old(Json.obj(Json.parse(was))))
	    return;
	o.rec.put("at", (double)System.currentTimeMillis());
	/* Another client on this computer may have saved since: its records are kept. */
	stock = load(STOCK);
	stock.put(o.key, Json.write(o.rec));
	save(STOCK, stock);
    }

    private static void collect(Widget w, List<WItem> out) {
	if(w instanceof WItem)
	    out.add((WItem)w);
	for(Widget c = w.child; c != null; c = c.next)
	    collect(c, out);
    }

    /* The areas' tiles here, by name. */
    static Map<String, haven.Area> tiles(BotManager m) {
	Map<String, haven.Area> ret = new LinkedHashMap<>();
	for(Areas.Area a : m.areas.all()) {
	    haven.Area ta = a.tiles(m.lc);
	    if(ta != null)
		ret.putIfAbsent(a.name, ta);
	}
	return(ret);
    }

    static String areaof(BotManager m, Gob g) {return(areaof(tiles(m), g));}

    static String areaof(Map<String, haven.Area> tiles, Gob g) {
	Coord tc = g.rc.floor(MCache.tilesz);
	for(Map.Entry<String, haven.Area> a : tiles.entrySet()) {
	    if(a.getValue().contains(tc))
		return(a.getKey());
	}
	return("");
    }

    /* Updates an item's catalog entry. True if anything changed. */
    private static boolean catalog(WItem wi) {
	String res = BotContext.itemname(wi);
	if(res == null)
	    return(false);
	String name;
	try {
	    ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, wi.item.info());
	    name = (nm != null) ? nm.str.text : res.substring(res.lastIndexOf('/') + 1);
	} catch(Loading l) {
	    return(false);
	}
	double q = BotContext.q(wi);
	Coord sz = BotContext.itemsize(wi);
	boolean amount = Barrels.bulk(wi);
	boolean changed = false;
	synchronized(Ledger.class) {
	    Map<String, Object> e = items.containsKey(res) ? new LinkedHashMap<>(Json.obj(Json.parse(items.get(res)))) : new LinkedHashMap<>();
	    if(!name.equals(e.get("name"))) {e.put("name", name); changed = true;}
	    if(!Double.valueOf(sz.x).equals(e.get("w")) || !Double.valueOf(sz.y).equals(e.get("h"))) {e.put("w", (double)sz.x); e.put("h", (double)sz.y); changed = true;}
	    if(!Boolean.valueOf(amount).equals(e.get("amount"))) {e.put("amount", amount); changed = true;}
	    if(q > 0) {
		double lo = (e.get("qmin") instanceof Double) ? (Double)e.get("qmin") : Double.MAX_VALUE;
		double hi = (e.get("qmax") instanceof Double) ? (Double)e.get("qmax") : -1;
		double rq = Math.round(q * 10) / 10.0;
		if(rq < lo) {e.put("qmin", rq); changed = true;}
		if(rq > hi) {e.put("qmax", rq); changed = true;}
	    }
	    if(changed) {
		e.put("seen", (double)System.currentTimeMillis());
		items.put(res, Json.write(e));
	    }
	    if(!icons.containsKey(res)) {
		String png = icon(wi);
		if(png != null) {
		    icons.put(res, png);
		    changed = true;
		}
	    }
	}
	return(changed);
    }

    /* The item's picture as a small PNG, base64; null if not loaded yet. */
    private static String icon(WItem wi) {
	try {
	    java.awt.image.BufferedImage bi;
	    if(ItemKind.kind(BotContext.itemname(wi))) {
		GSprite spr = BotContext.single(wi).sprite();
		bi = (spr instanceof GSprite.ImageSprite) ? ((GSprite.ImageSprite)spr).image() : null;
	    } else {
		Resource.Image img = wi.item.resource().layer(Resource.imgc);
		bi = (img == null) ? null : img.img;
	    }
	    if(bi == null)
		return(null);
	    int w = bi.getWidth(), h = bi.getHeight();
	    if(Math.max(w, h) > 64) {
		double s = 64.0 / Math.max(w, h);
		java.awt.image.BufferedImage sc = new java.awt.image.BufferedImage(Math.max(1, (int)(w * s)), Math.max(1, (int)(h * s)), java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = sc.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(bi, 0, 0, sc.getWidth(), sc.getHeight(), null);
		g.dispose();
		bi = sc;
	    }
	    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
	    javax.imageio.ImageIO.write(bi, "png", out);
	    return(Base64.getEncoder().encodeToString(out.toByteArray()));
	} catch(Loading l) {
	    return(null);
	} catch(Exception e) {
	    return(null);
	}
    }

    /* An inventory's contents: {items: {res: units}, q: {res: [min, max]}, used, size}. */
    private static Map<String, Object> contents(Inventory inv) {
	Map<String, Double> n = new TreeMap<>();
	Map<String, double[]> qr = new TreeMap<>();
	int used = 0;
	for(Widget c = inv.child; c != null; c = c.next) {
	    if(!(c instanceof WItem))
		continue;
	    WItem wi = (WItem)c;
	    String res = BotContext.itemname(wi);
	    if(res == null)
		continue;
	    used++;
	    n.merge(res, (double)BotContext.units(wi), Double::sum);
	    double q = BotContext.q(wi);
	    if(q > 0) {
		double[] r = qr.computeIfAbsent(res, k -> new double[] {Double.MAX_VALUE, -1});
		r[0] = Math.min(r[0], q);
		r[1] = Math.max(r[1], q);
	    }
	}
	Map<String, Object> q = new TreeMap<>();
	for(Map.Entry<String, double[]> e : qr.entrySet())
	    q.put(e.getKey(), Arrays.asList(Math.round(e.getValue()[0] * 10) / 10.0, Math.round(e.getValue()[1] * 10) / 10.0));
	Map<String, Object> rec = new LinkedHashMap<>();
	rec.put("items", n);
	rec.put("q", q);
	rec.put("used", (double)used);
	rec.put("size", (double)(inv.isz.x * inv.isz.y));
	return(rec);
    }

    private static boolean samecontents(String a, String b) {
	Map<String, Object> x = Json.obj(Json.parse(a)), y = Json.obj(Json.parse(b));
	return(Objects.equals(Json.write(x.get("items")), Json.write(y.get("items"))) && Objects.equals(Json.write(x.get("q")), Json.write(y.get("q")))
	       && Objects.equals(x.get("area"), y.get("area")));
    }

    /* Characters */

    /* Writes the character's record if it changed, or always with force. */
    public static void snapshot(BotManager m, boolean force) {
	GameUI gui = m.gui;
	loadall();
	Map<String, Object> c = new LinkedHashMap<>();
	c.put("name", gui.chrid);
	BotContext ctx = null;
	Map<String, Object> meters = new LinkedHashMap<>();
	for(IMeter im : allmeters(gui)) {
	    try {
		String rn = im.bg.get().name;
		meters.put(rn.substring(rn.lastIndexOf('/') + 1), Math.round(im.fill() * 1000) / 10.0);
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	}
	c.put("meters", meters);
	Map<String, Object> attrs = new TreeMap<>();
	for(String an : new String[] {"str", "agi", "int", "con", "prc", "csm", "dex", "wil", "psy",
				      "unarmed", "melee", "ranged", "explore", "stealth", "sewing", "smithing", "masonry", "carpentry",
				      "cooking", "farming", "survive", "lore"}) {
	    Glob.CAttr a = gui.ui.sess.glob.getcattr(an);
	    if((a != null) && (a.base > 0))
		attrs.put(an, Arrays.asList((double)a.base, (double)a.comp));
	}
	c.put("attrs", attrs);
	List<Object> eq = new ArrayList<>();
	for(Equipory e : gui.children(Equipory.class)) {
	    for(Widget w = e.child; w != null; w = w.next) {
		if(!(w instanceof WItem))
		    continue;
		WItem wi = (WItem)w;
		Map<String, Object> r = itemrec(wi, slotname(wi));
		r.put("slot", (double)slotindex(wi));
		eq.add(r);
	    }
	}
	c.put("equip", eq);
	List<Object> inv = new ArrayList<>();
	if(gui.maininv != null) {
	    for(Widget w = gui.maininv.child; w != null; w = w.next) {
		if(w instanceof WItem)
		    inv.add(itemrec((WItem)w, null));
	    }
	    c.put("invsz", Arrays.asList((double)gui.maininv.isz.x, (double)gui.maininv.isz.y));
	}
	c.put("inv", inv);
	/* Belt and bags: their contents windows that are the character's. */
	List<Object> carried = new ArrayList<>();
	for(GItem.ContentsWindow cw : gui.children(GItem.ContentsWindow.class)) {
	    GItem holder = cw.cont;
	    if((holder == null) || ((holder.parent != gui.maininv) && (holder.getparent(Equipory.class) == null)))
		continue;
	    for(Inventory ci : cw.children(Inventory.class)) {
		for(Widget w = ci.child; w != null; w = w.next) {
		    if(w instanceof WItem)
			carried.add(itemrec((WItem)w, cw.cap));
		}
	    }
	}
	c.put("carried", carried);
	String body = Json.write(c);
	boolean changed;
	synchronized(Ledger.class) {
	    String was = chars.get(gui.chrid);
	    String wasbody = null;
	    if(was != null) {
		Map<String, Object> w = new LinkedHashMap<>(Json.obj(Json.parse(was)));
		w.remove("at");
		w.remove("portrait");
		wasbody = Json.write(w);
	    }
	    changed = force || !body.equals(wasbody);
	    if(!changed)
		return;
	    Map<String, Object> full = new LinkedHashMap<>(c);
	    full.put("at", (double)System.currentTimeMillis());
	    if(was != null) {
		Object p = Json.obj(Json.parse(was)).get("portrait");
		if(p != null)
		    full.put("portrait", p);
	    }
	    chars = load(CHARS);
	    chars.put(gui.chrid, Json.write(full));
	    save(CHARS, chars);
	}
	portrait(gui);
    }

    private static List<IMeter> allmeters(Widget w) {
	List<IMeter> ret = new ArrayList<>();
	if(w instanceof IMeter)
	    ret.add((IMeter)w);
	for(Widget c = w.child; c != null; c = c.next)
	    ret.addAll(allmeters(c));
	return(ret);
    }

    private static Map<String, Object> itemrec(WItem wi, String where) {
	Map<String, Object> r = new LinkedHashMap<>();
	String res = BotContext.itemname(wi);
	r.put("res", res);
	double q = BotContext.q(wi);
	if(q > 0)
	    r.put("q", Math.round(q * 10) / 10.0);
	int u = BotContext.units(wi);
	if(u > 1)
	    r.put("n", (double)u);
	Coord sq = wi.c.div(Inventory.sqsz);
	r.put("x", (double)sq.x);
	r.put("y", (double)sq.y);
	if(where != null)
	    r.put("in", where);
	return(r);
    }

    /* The equipment slot number (as Equipory.ecoords), or -1. */
    private static int slotindex(WItem wi) {
	for(int i = 0; i < Equipory.ecoords.length; i++) {
	    if(wi.c.equals(Equipory.ecoords[i].add(1, 1)))
		return(i);
	}
	return(-1);
    }

    private static String slotname(WItem wi) {
	for(int i = 0; i < Equipory.ecoords.length; i++) {
	    if(wi.c.equals(Equipory.ecoords[i].add(1, 1)))
		return(((i < Equipory.etts.length) && (Equipory.etts[i] != null)) ? Equipory.etts[i].text : ("slot " + i));
	}
	return("");
    }

    private static volatile boolean grabbing = false;

    /* The portrait, cut from a picture of the client, into the character's record (base64 PNG). */
    private static void portrait(GameUI gui) {
	if(grabbing || (gui.portrait == null) || !gui.portrait.visible())
	    return;
	grabbing = true;
	Coord ul = gui.portrait.rootpos(), sz = gui.portrait.sz;
	String chr = gui.chrid;
	UI ui = gui.ui;
	new HackThread(() -> {
		try {
		    java.awt.image.BufferedImage img = AutoRun.image(ui, 4000);
		    if((img == null) || (ul.x < 0) || (ul.y < 0) || (ul.x + sz.x > img.getWidth()) || (ul.y + sz.y > img.getHeight()))
			return;
		    java.awt.image.BufferedImage p = img.getSubimage(ul.x, ul.y, sz.x, sz.y);
		    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		    javax.imageio.ImageIO.write(p, "png", out);
		    String b64 = Base64.getEncoder().encodeToString(out.toByteArray());
		    synchronized(Ledger.class) {
			loadall();
			String was = chars.get(chr);
			if(was == null)
			    return;
			Map<String, Object> rec = new LinkedHashMap<>(Json.obj(Json.parse(was)));
			if(b64.equals(rec.get("portrait")))
			    return;
			rec.put("portrait", b64);
			chars = load(CHARS);
			chars.put(chr, Json.write(rec));
			save(CHARS, chars);
		    }
		} catch(Exception e) {
		} finally {
		    grabbing = false;
		}
	    }, "Portrait").start();
    }

    /* Reading (Scheduler, Discord) */

    public static synchronized Map<String, Map<String, Object>> items() {
	loadall();
	Map<String, Map<String, Object>> ret = new TreeMap<>();
	for(Map.Entry<String, String> e : items.entrySet())
	    ret.put(e.getKey(), Json.obj(Json.parse(e.getValue())));
	return(ret);
    }

    public static synchronized String icon(String res) {loadall(); return(icons.get(res));}

    public static synchronized Map<String, Map<String, Object>> stock() {
	loadall();
	Map<String, Map<String, Object>> ret = new LinkedHashMap<>();
	for(Map.Entry<String, String> e : stock.entrySet())
	    ret.put(e.getKey(), Json.obj(Json.parse(e.getValue())));
	return(ret);
    }

    public static synchronized Map<String, Map<String, Object>> chars() {
	loadall();
	Map<String, Map<String, Object>> ret = new TreeMap<>();
	for(Map.Entry<String, String> e : chars.entrySet())
	    ret.put(e.getKey(), Json.obj(Json.parse(e.getValue())));
	return(ret);
    }

    /* Count of an item owned, in containers and on characters, with where. */
    public static Map<String, Double> where(String res) {
	Map<String, Double> ret = new LinkedHashMap<>();
	for(Map.Entry<String, Map<String, Object>> e : stock().entrySet()) {
	    Object n = Json.obj(e.getValue().get("items")).get(res);
	    if(n instanceof Double) {
		String area = Json.str(e.getValue().get("area"));
		String k = ((area == null) || area.isEmpty()) ? ("container " + Json.str(e.getValue().get("window"))) : area;
		ret.merge(k, (Double)n, Double::sum);
	    }
	}
	for(Map.Entry<String, Map<String, Object>> e : chars().entrySet()) {
	    double n = 0;
	    for(String part : new String[] {"inv", "equip", "carried"}) {
		Object l = e.getValue().get(part);
		if(!(l instanceof List))
		    continue;
		for(Object o : (List<?>)l) {
		    Map<String, Object> it = Json.obj(o);
		    if(res.equals(Json.str(it.get("res"))))
			n += (it.get("n") instanceof Double) ? (Double)it.get("n") : 1;
		}
	    }
	    if(n > 0)
		ret.put("on " + e.getKey(), n);
	}
	return(ret);
    }
}
