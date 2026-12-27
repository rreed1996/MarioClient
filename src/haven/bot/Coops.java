package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/*
 * What each chicken coop is for, set by the player (the game knows no such thing): egg laying
 * (hens only, every egg is taken), breeding (hens and one male; the eggs stay to hatch) and growing
 * (the young, and the grown ones waiting to be judged). Kept with the roles of the area the coop
 * stands in, one setting a coop ("cooptype:breed@GRID_X_Y"), not shown as a role. Chickens and ducks
 * live in the same coops; which a coop holds is read from what is in it.
 */
public class Coops {
    public static final String ROLE = "coops", SPEC = "cooptype", LAY = "lay", BREED = "breed", GROW = "grow";
    public static final String[] TYPES = {LAY, BREED, GROW};
    /* Which bird a coop is for. */
    public static final String CHICKEN = "chicken", DUCK = "duck";
    /* How far apart (map units, 11 a tile) a saved place and a coop may be and still be the same coop. */
    private static final double SAME = 4;

    public static String pretty(String type) {
	if(LAY.equals(type))
	    return("Egg laying");
	if(BREED.equals(type))
	    return("Breeding");
	if(GROW.equals(type))
	    return("Growing");
	return("Not set");
    }

    public static boolean isspec(String spec) {
	int c = spec.indexOf(':');
	return(((c < 0) ? spec : spec.substring(0, c)).equalsIgnoreCase(SPEC));
    }

    public static class Coop {
	public final Areas.Area area;
	public final String type, bird;
	public final Loc loc;

	Coop(Areas.Area area, String type, String bird, Loc loc) {this.area = area; this.type = type; this.bird = bird; this.loc = loc;}

	/* Is g this coop? */
	public boolean is(Locator lc, Gob g) {
	    try {
		Loc gl = lc.loc(g.rc);
		if(gl.grid == loc.grid)
		    return(gl.off.dist(loc.off) < SAME);
	    } catch(Loading l) {
	    }
	    Coord2d c = lc.resolve(loc);
	    return((c != null) && (c.dist(g.rc) < SAME));
	}
    }

    private static Coop parse(Areas.Area a, String spec) {
	if(!isspec(spec))
	    return(null);
	String v = spec.substring(spec.indexOf(':') + 1);
	int at = v.indexOf('@');
	if(at <= 0)
	    return(null);
	/* "breed.duck"; one saved without a bird is for chickens. */
	String type = v.substring(0, at).toLowerCase(Locale.ROOT), bird = CHICKEN;
	int dot = type.indexOf('.');
	if(dot > 0) {
	    bird = type.substring(dot + 1).equals(DUCK) ? DUCK : CHICKEN;
	    type = type.substring(0, dot);
	}
	if(!Arrays.asList(TYPES).contains(type))
	    return(null);
	try {
	    /* The grid id may be negative; the two offsets are the last two parts. */
	    String p = v.substring(at + 1);
	    int b = p.lastIndexOf('_'), m = p.lastIndexOf('_', b - 1);
	    return(new Coop(a, type, bird, new Loc(Long.parseLong(p.substring(0, m)), Coord2d.of(Double.parseDouble(p.substring(m + 1, b)), Double.parseDouble(p.substring(b + 1))))));
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    private static String spec(String type, String bird, Loc l) {
	return(String.format(Locale.ROOT, "%s:%s.%s@%d_%.2f_%.2f", SPEC, type, DUCK.equals(bird) ? DUCK : CHICKEN, l.grid, l.off.x, l.off.y));
    }

    /* The coops of area a that have a type. */
    public static List<Coop> of(Areas.Area a) {
	List<Coop> ret = new ArrayList<>();
	for(String s : a.specs) {
	    Coop c = parse(a, s);
	    if(c != null)
		ret.add(c);
	}
	return(ret);
    }

    /* Every coop with a type, in every area. */
    public static List<Coop> all(Areas areas) {
	List<Coop> ret = new ArrayList<>();
	for(Areas.Area a : areas.all())
	    ret.addAll(of(a));
	return(ret);
    }

    public static boolean iscoop(Gob g) {
	String nm = BotContext.resname(g);
	return((nm != null) && nm.startsWith(GameFacts.s("obj.chickencoop")));
    }

    /* The type set for coop g in area a; "" for none. */
    public static String typeof(Areas.Area a, Locator lc, Gob g) {
	for(Coop c : of(a)) {
	    if(c.is(lc, g))
		return(c.type);
	}
	return("");
    }

    /* a's specs with coop g set to type (null or "": the coop's setting removed). */
    public static List<String> with(Areas.Area a, Locator lc, Gob g, String type, String bird) {
	List<String> ret = new ArrayList<>();
	for(String s : a.specs) {
	    Coop c = parse(a, s);
	    if((c == null) || !c.is(lc, g))
		ret.add(s);
	}
	if((type != null) && !type.isEmpty())
	    ret.add(spec(type, bird, lc.loc(g.rc)));
	return(ret);
    }

    /* For the map's hover text: "Coop type: Breeding (area Chicken Coops)", or null when g is no coop with a type. */
    public static String hover(GameUI gui, Gob g) {
	try {
	    if((gui == null) || !iscoop(g))
		return(null);
	    BotManager m = BotManager.get(gui);
	    for(Coop c : all(m.areas)) {
		if(c.is(m.lc, g))
		    return("Coop: " + c.bird + "s, " + pretty(c.type) + " (area " + c.area.name + ")");
	    }
	} catch(RuntimeException e) {
	}
	return(null);
    }

    /* Labels over the coops on the map: bird and type. Shown while switched on in the role settings, or while types are being set. */
    public static boolean show = Utils.getprefb("mc-showcoops", false);
    private static final java.awt.Color CLAY = new java.awt.Color(255, 225, 90), CBREED = new java.awt.Color(255, 140, 170), CGROW = new java.awt.Color(140, 230, 140),
	CNONE = new java.awt.Color(200, 200, 200), BACK = new java.awt.Color(0, 0, 0, 170);
    private static final Map<String, Tex> labels = new HashMap<>();
    /* Coops in sight and what each is set to (null: nothing), looked up again every second. */
    private static volatile List<Object[]> seen = Collections.emptyList();
    private static double seenat = 0;

    public static void setshow(boolean on) {
	show = on;
	Utils.setprefb("mc-showcoops", on);
    }

    private static boolean setting() {
	return((TypeWindow.open != null) && (TypeWindow.open.parent != null));
    }

    private static final Map<String, Tex> pics = new HashMap<>();

    /* An item's inventory picture; null while it is still loading. */
    private static Tex pic(String res) {
	Tex t = pics.get(res);
	if(t == null) {
	    try {
		Resource.Image img = Resource.remote().load(res).get().layer(Resource.imgc);
		if(img != null)
		    pics.put(res, t = img.tex());
	    } catch(Loading l) {
	    }
	}
	return(t);
    }

    /* Called from MapView.draw. */
    public static void draw(MapView map, GOut g) {
	if(!show && !setting())
	    return;
	try {
	    GameUI gui = map.getparent(GameUI.class);
	    if(gui == null)
		return;
	    double now = Utils.rtime();
	    if(now - seenat > 1.0) {
		seenat = now;
		BotManager m = BotManager.get(gui);
		List<Coop> all = all(m.areas);
		List<Gob> gobs = new ArrayList<>();
		OCache oc = map.ui.sess.glob.oc;
		synchronized(oc) {
		    for(Gob gob : oc) {
			if(iscoop(gob))
			    gobs.add(gob);
		    }
		}
		List<Object[]> ns = new ArrayList<>();
		for(Gob gob : gobs) {
		    Coop mine = null;
		    for(Coop c : all) {
			if(c.is(m.lc, gob)) {
			    mine = c;
			    break;
			}
		    }
		    ns.add(new Object[] {gob, mine});
		}
		seen = ns;
	    }
	    for(Object[] e : seen) {
		Gob gob = (Gob)e[0];
		Coop c = (Coop)e[1];
		Coord3f sc = map.screenxf(gob.rc);
		if(sc == null)
		    continue;
		/* Small pictures from the game: the bird, then what the coop is for (an egg, the male, the young). */
		if(c == null) {
		    Tex t = labels.get("Not set");
		    if(t == null)
			labels.put("Not set", t = Text.std.render("Not set", CNONE).tex());
		    Coord at = sc.round2().sub(t.sz().x / 2, UI.scale(40) + t.sz().y);
		    g.chcolor(BACK);
		    g.frect(at.sub(UI.scale(4), UI.scale(2)), t.sz().add(UI.scale(8), UI.scale(4)));
		    g.chcolor();
		    g.image(t, at);
		    continue;
		}
		boolean dk = DUCK.equals(c.bird);
		Tex bird = pic(GameFacts.s(dk ? "item.duckhen" : "item.hen"));
		Tex what = pic(GameFacts.s(c.type.equals(LAY) ? (dk ? "item.egg.duck" : "item.egg.chicken") : (c.type.equals(BREED) ? (dk ? "item.duckdrake" : "item.rooster") : (dk ? "item.duckling" : "item.chick"))));
		if((bird == null) || (what == null))
		    continue;
		int ps = UI.scale(26), pad = UI.scale(3);
		Coord at = sc.round2().sub(ps + pad, UI.scale(40) + ps);
		g.chcolor(BACK);
		g.frect(at.sub(pad, pad), Coord.of(2 * ps + 3 * pad, ps + 2 * pad));
		g.chcolor(c.type.equals(LAY) ? CLAY : (c.type.equals(BREED) ? CBREED : CGROW));
		g.frect(at.add(-pad, ps + pad), Coord.of(2 * ps + 3 * pad, UI.scale(3)));
		g.chcolor();
		g.image(bird, at, Coord.of(ps, ps));
		g.image(what, at.add(ps + pad, 0), Coord.of(ps, ps));
	    }
	} catch(Loading l) {
	} catch(RuntimeException e) {
	    /* Never let a label break the map. */
	}
    }

    /*
     * The window behind "Set coop types" in an area's role settings: pick a type, then Shift+click
     * each coop of that type inside the area. Saved at once with the area.
     */
    public static class TypeWindow extends Window {
	private static TypeWindow open = null;
	private final BotManager m;
	private final Areas.Area a;
	private final Label picking, counts, msg;
	private final Map<String, Button> btns = new LinkedHashMap<>();
	private String cur = LAY, bird = CHICKEN;
	private Button chick, duck;
	private String shown = null;

	public static void open(Widget from, BotManager m, Areas.Area a) {
	    if((open != null) && (open.parent != null)) {
		ClickPick.disarm();
		open.reqdestroy();
	    }
	    open = Fit.fit(from.ui.root.add(new TypeWindow(m, a), Utils.getprefc("wndc-cooptypes", UI.scale(360, 160))));
	}

	private TypeWindow(BotManager m, Areas.Area a) {
	    super(Coord.z, "Coop types: " + a.name, true);
	    this.m = m;
	    this.a = a;
	    Widget prev = add(new Label("Pick what the coops you click are for, then Shift+left-click"), 0, 0);
	    prev = add(new Label("each coop of that kind inside this area. It is saved at once."), prev.pos("bl").adds(0, 2));
	    int y = prev.pos("bl").adds(0, 10).y, x = 0, bw = UI.scale(92);
	    add(new Label("Birds:"), 0, y + UI.scale(4));
	    chick = add(new Button(bw, "Chickens", false).action(() -> bird(CHICKEN)), bw + UI.scale(4), y);
	    duck = add(new Button(bw, "Ducks", false).action(() -> bird(DUCK)), 2 * (bw + UI.scale(4)), y);
	    chick.settip("The coops you click next are for chickens");
	    duck.settip("The coops you click next are for ducks");
	    y += UI.scale(30);
	    String[] keys = {LAY, BREED, GROW, ""};
	    String[] tips = {
		"Egg laying: hens (or duck hens) only. The Poultry job takes every egg and stores it",
		"Breeding: hens and one male. The eggs are left to hatch; chicks and ducklings are moved to a Growing coop",
		"Growing: the young grow up here. Grown birds better than those in the other coops take their place, the rest are processed; eggs laid here are stored",
		"Not set: the Poultry job leaves the coop alone (it is still fed and watered)"};
	    for(int i = 0; i < keys.length; i++) {
		final String k = keys[i];
		Button b = add(new Button(bw, pretty(k), false).action(() -> pick(k)), x, y);
		b.settip(tips[i]);
		btns.put(k, b);
		x += bw + UI.scale(4);
	    }
	    y += UI.scale(34);
	    picking = add(new Label(""), 0, y);
	    counts = add(new Label(""), 0, y + UI.scale(18));
	    msg = add(new Label(""), 0, y + UI.scale(36));
	    msg.setcolor(Theme.TEXTDIM);
	    pick(LAY);
	    resize(Coord.of(Math.max(contentsz().x, 4 * bw + UI.scale(12)), y + UI.scale(56)));
	}

	private void pick(String type) {
	    cur = type;
	    showpick();
	    ClickPick.arm();
	}

	private void bird(String b) {
	    bird = b;
	    showpick();
	    ClickPick.arm();
	}

	private void showpick() {
	    picking.settext("Clicked coops become: " + (cur.isEmpty() ? "Not set" : (pretty(cur) + ", " + bird + "s")));
	}

	private String countstext() {
	    Map<String, Integer> n = new LinkedHashMap<>();
	    for(String t : TYPES)
		n.put(t, 0);
	    for(Coop c : of(a))
		n.merge(c.type, 1, Integer::sum);
	    int ducks = 0;
	    for(Coop c : of(a)) {
		if(DUCK.equals(c.bird))
		    ducks++;
	    }
	    return(String.format("This area: %d egg laying, %d breeding, %d growing (%d of them for ducks)", n.get(LAY), n.get(BREED), n.get(GROW), ducks));
	}

	public void tick(double dt) {
	    super.tick(dt);
	    Gob g = ClickPick.take();
	    if(g != null) {
		try {
		    picked(g);
		} catch(Loading l) {
		    msg.settext("The map there isn't loaded yet; click it again.");
		}
		ClickPick.arm();
	    } else if(!ClickPick.armed()) {
		ClickPick.arm();
	    }
	    String ct = countstext();
	    if(!ct.equals(shown)) {
		shown = ct;
		counts.settext(ct);
	    }
	}

	private void picked(Gob g) {
	    if(!iscoop(g)) {
		msg.settext("That is not a chicken coop.");
		return;
	    }
	    haven.Area tiles = a.tiles(m.lc);
	    if((tiles == null) || !tiles.contains(BotContext.tileof(g.rc))) {
		msg.settext("That coop is not inside " + a.name + ".");
		return;
	    }
	    a.setspecs(with(a, m.lc, g, cur, bird));
	    m.areas.save();
	    msg.settext(cur.isEmpty() ? "Coop cleared: the Poultry job leaves it alone." : ("Coop set to " + pretty(cur) + ", " + bird + "s."));
	    m.log("Coop types: the coop at " + m.lc.loc(g.rc).encode() + " in " + a.name + " is now " + pretty(cur) + (cur.isEmpty() ? "" : (", " + bird + "s")));
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		ClickPick.disarm();
		Utils.setprefc("wndc-cooptypes", this.c);
		reqdestroy();
		open = null;
		return;
	    }
	    super.wdgmsg(sender, msg, args);
	}
    }
}
