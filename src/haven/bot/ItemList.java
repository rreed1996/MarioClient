package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Panel with a list of items shown as icons. Entries are resource paths or
 * name fragments (Areas.itempat). onchange runs after every edit.
 */
public class ItemList extends Widget implements DTarget {
    private static final Text.Foundry rowf = new Text.Foundry(Theme.uifont, 12, Theme.TEXT).aa(true);
    private static final Text.Foundry dimf = new Text.Foundry(Theme.uifont, 11, Theme.TEXTDIM).aa(true);
    private static final Text.Foundry headf = new Text.Foundry(Theme.uifont, 13, Theme.TEXT).aa(true);

    public final List<String> items;
    public final String title;
    private final Runnable onchange;
    private final int CS = UI.scale(36), CG = UI.scale(4), TOP = UI.scale(24), BOT = UI.scale(30);
    private final Map<String, View> views = new HashMap<>();
    private final Map<String, Tex> tcache = new HashMap<>();
    private final TextEntry in;
    private Coord mc = Coord.of(-1, -1);

    /* Icon and proper name for an entry, loaded when its resource is ready. */
    private static class View {
	final Indir<Resource> res;
	String name;
	Tex icon;

	final boolean group;

	View(String entry) {
	    String p = Areas.itempat(entry);
	    String ir = Areas.iconres(entry);
	    this.group = Areas.isgroup(entry);
	    this.res = ((ir != null) && ir.contains("/") && !ItemKind.kind(ir)) ? Resource.remote().load(ir) : null;
	    this.name = group ? Areas.grouplabel(entry) : catalogname(p);
	    if(ItemKind.kind(ir))
		this.icon = catalogicon(ir);
	}

	void update() {
	    if((res == null) || (icon != null))
		return;
	    try {
		Resource r = res.get();
		Resource.Image img = r.layer(Resource.imgc);
		if(img != null)
		    icon = img.tex();
		Resource.Tooltip tt = r.layer(Resource.tooltip);
		if((tt != null) && !group)
		    name = tt.t;
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	}
    }

    /* A kind of meat has no resource to ask: its name and picture are those the item catalog keeps. */
    public static String catalogname(String p) {
	Map<String, Object> e = ItemKind.kind(p) ? Ledger.items().get(p) : null;
	return(((e != null) && (e.get("name") instanceof String)) ? (String)e.get("name") : Inv.shortname(p));
    }

    static Tex catalogicon(String res) {
	String png = Ledger.icon(res);
	if(png == null)
	    return(null);
	try {
	    return(new TexI(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(png)))));
	} catch(java.io.IOException | RuntimeException e) {
	    return(null);
	}
    }

    /* Group entries keep their view per pattern and "from", so the icon follows the item. */
    static String viewkey(String e) {
	return(Areas.isgroup(e) ? (Areas.itempat(e) + "\0" + Areas.groupfrom(e)) : Areas.itempat(e));
    }

    /* Tooltip for an item group: what it takes so far. */
    static String grouptip(String entry) {
	List<String> m = Areas.members(Areas.itempat(entry));
	String seen = m.isEmpty() ? "none seen yet" : ((m.size() > 8) ? (String.join(", ", m.subList(0, 8)) + " and " + (m.size() - 8) + " more") : String.join(", ", m));
	String p = Areas.itempat(entry);
	String what = p.startsWith(RecipeGroups.PREFIX) ? "every item a craft window took as " + Areas.grouplabel(entry).substring(4)
	    : p.startsWith(Areas.PILEGROUP) ? ("every item that goes into " + p.substring(Areas.PILEGROUP.length()) + " piles") : ("every item named " + p + "...");
	return(Areas.grouplabel(entry) + " (" + what + "; seen: " + seen + ")");
    }

    private static final Text.Foundry anyf = new Text.Foundry(Theme.uifont, 10, Color.BLACK).aa(true);
    private static Tex anytex = null;

    /* "ANY" in the bottom-right corner of an item group's icon (cell at c, cs wide). */
    static void anybadge(GOut g, Coord c, int cs) {
	if(anytex == null)
	    anytex = anyf.render("ANY", Color.BLACK).tex();
	Coord sz = anytex.sz().add(UI.scale(4), UI.scale(1));
	Coord at = c.add(cs - sz.x, cs - sz.y);
	g.chcolor(205, 215, 225, 240);
	g.frect(at, sz);
	g.chcolor();
	g.image(anytex, at.add(UI.scale(2), 0));
    }

    /* Double-click on the same entry within this many ms. */
    static final long DOUBLE = 400;
    private long lastclick = 0;
    private int lastidx = -1;

    /* Is this click the second of a double-click on entry i? */
    boolean dbl(int i) {
	long now = System.currentTimeMillis();
	boolean ret = (i == lastidx) && (now - lastclick < DOUBLE);
	lastclick = ret ? 0 : now;
	lastidx = i;
	return(ret);
    }

    public ItemList(List<String> items, String title, Coord sz, Runnable onchange) {
	super(sz);
	this.items = items;
	this.title = title;
	this.onchange = onchange;
	in = add(new TextEntry(sz.x - UI.scale(64), "") {
		public void activate(String text) {
		    additem(text);
		    settext("");
		}
	    }, UI.scale(4), sz.y - BOT + UI.scale(4));
	in.settip("Type part of an item name (e.g. entrails) and press Enter");
	add(new Button(UI.scale(52), "Add", () -> {additem(in.text()); in.settext("");}), sz.x - UI.scale(56), sz.y - BOT + UI.scale(3));
    }

    private View view(String e) {
	return(views.computeIfAbsent(viewkey(e), k -> new View(e)));
    }

    private Tex text(Text.Foundry f, String s, Color c) {
	if(tcache.size() > 200)
	    tcache.clear();
	return(tcache.computeIfAbsent(c.getRGB() + "\0" + f.hashCode() + "\0" + s, k -> f.render(s, c).tex()));
    }

    private Coord cellc(int i) {
	int c = Math.max(1, (sz.x - UI.scale(8) + CG) / (CS + CG));
	return(Coord.of(UI.scale(4) + (i % c) * (CS + CG), TOP + UI.scale(4) + (i / c) * (CS + CG)));
    }

    private int cellat(Coord c) {
	for(int i = 0; i < items.size(); i++) {
	    if(c.isect(cellc(i), Coord.of(CS, CS)))
		return(i);
	}
	return(-1);
    }

    /* Adds an entry (unless already there). */
    public void additem(String entry) {
	entry = entry.trim();
	if(entry.isEmpty())
	    return;
	/* "any string": a group learned from craft windows. */
	if(entry.toLowerCase().startsWith("any ") && (RecipeGroups.bylabel(entry) != null))
	    entry = RecipeGroups.bylabel(entry);
	for(String s : items) {
	    if(Areas.itempat(s).equalsIgnoreCase(entry))
		return;
	}
	items.add(entry);
	Areas.tidygroups(items);
	onchange.run();
    }

    public void draw(GOut g) {
	g.chcolor(10, 11, 13, 210);
	g.frect(Coord.z, sz);
	g.chcolor(Theme.TAB);
	g.frect(Coord.of(1, 1), Coord.of(sz.x - 2, TOP - 2));
	g.chcolor();
	g.image(text(headf, title, Theme.TEXT), Coord.of(UI.scale(8), UI.scale(4)));
	Tex n = text(dimf, items.size() + ((items.size() == 1) ? " item" : " items"), Theme.TEXTDIM);
	g.image(n, Coord.of(sz.x - n.sz().x - UI.scale(8), UI.scale(5)));
	int hov = cellat(mc);
	for(int i = 0; i < items.size(); i++) {
	    Coord c = cellc(i);
	    if(c.y + CS > sz.y - BOT)
		break;
	    View v = view(items.get(i));
	    v.update();
	    g.image(Inventory.invsq, c, Coord.of(CS, CS));
	    if(v.icon != null) {
		g.image(v.icon, c.add(UI.scale(2), UI.scale(2)), Coord.of(CS - UI.scale(4), CS - UI.scale(4)));
	    } else {
		String ab = (v.name.length() > 4) ? v.name.substring(0, 4) : v.name;
		Tex t = text(dimf, ab, Theme.TEXT);
		g.image(t, c.add((CS - t.sz().x) / 2, (CS - t.sz().y) / 2));
	    }
	    String bd = badge(items.get(i));
	    if(bd != null) {
		Tex t = text(dimf, bd, new Color(255, 215, 120));
		g.chcolor(0, 0, 0, 200);
		g.frect(c.add(0, CS - t.sz().y - UI.scale(2)), t.sz().add(UI.scale(4), UI.scale(2)));
		g.chcolor();
		g.image(t, c.add(UI.scale(2), CS - t.sz().y - UI.scale(1)));
	    }
	    if(Areas.isgroup(items.get(i)))
		anybadge(g, c, CS);
	    if(i == sel) {
		g.chcolor(Color.WHITE);
		g.rect(c, Coord.of(CS, CS));
		g.chcolor();
	    }
	    if(i == hov) {
		g.chcolor(255, 255, 255, 30);
		g.frect(c, Coord.of(CS, CS));
		g.chcolor(0, 0, 0, 190);
		g.frect(c.add(CS - UI.scale(12), 0), Coord.of(UI.scale(12), UI.scale(12)));
		g.chcolor(240, 120, 110, 255);
		Coord x = c.add(CS - UI.scale(10), UI.scale(2));
		int s = UI.scale(8);
		g.line(x, x.add(s, s), 2);
		g.line(x.add(s, 0), x.add(0, s), 2);
		g.chcolor();
	    }
	}
	if(items.isEmpty()) {
	    g.image(text(dimf, "Drop items here", Theme.TEXTDIM), Coord.of(UI.scale(8), TOP + UI.scale(8)));
	    g.image(text(dimf, "or type a name below", Theme.TEXTDIM), Coord.of(UI.scale(8), TOP + UI.scale(24)));
	}
	g.chcolor(Theme.EDGELO);
	g.rect(Coord.z, sz);
	g.line(Coord.of(1, sz.y - BOT), Coord.of(sz.x - 2, sz.y - BOT), 1);
	g.chcolor();
	super.draw(g);
    }

    public void mousemove(MouseMoveEvent ev) {
	mc = ev.c;
	super.mousemove(ev);
    }

    public boolean mousedown(MouseDownEvent ev) {
	if(super.mousedown(ev))
	    return(true);
	int i = cellat(ev.c);
	if((i >= 0) && ((ev.b == 3) || ((ev.b == 1) && (ev.c.x >= cellc(i).x + CS - UI.scale(12)) && (ev.c.y <= cellc(i).y + UI.scale(12))))) {
	    items.remove(i);
	    sel = -1;
	    selected(-1);
	    onchange.run();
	} else if((i >= 0) && (ev.b == 1)) {
	    if(dbl(i)) {
		/* Double-click: the item becomes its group, or the group its item again. */
		String t = Areas.togglegroup(items.get(i));
		if(t == null) {
		    ui.error(Areas.isgroup(items.get(i)) ? "This group wasn't made from an item, so there's nothing to turn it back into." : "This item has no group (no dash in its name).");
		} else {
		    items.set(i, t);
		    onchange.run();
		}
	    }
	    sel = i;
	    selected(i);
	}
	return(true);
    }

    /* The clicked (selected) entry's index, or -1. */
    public int sel = -1;

    /* Called when an entry is clicked (i) or the selection goes away (-1). */
    protected void selected(int i) {}

    /* A short label drawn in the bottom-left corner of an entry's icon, or null. */
    protected String badge(String entry) {return(null);}

    /* Drop an item held on the cursor here to add it. */
    public boolean drop(Drop ev) {
	try {
	    additem(ItemKind.of(ev.src.item));
	} catch(Loading l) {
	}
	return(true);
    }

    public boolean iteminteract(Interact ev) {
	return(drop(new Drop(ev.c, ev.src)));
    }

    public Object tooltip(Coord c, Widget prev) {
	int i = cellat(c);
	if(i >= 0) {
	    String e = items.get(i);
	    return((Areas.isgroup(e) ? grouptip(e) : view(e).name) + " - double-click to switch between the item and its group; right-click or click the x to remove");
	}
	return(super.tooltip(c, prev));
    }
}
