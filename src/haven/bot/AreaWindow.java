package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;
import java.util.function.*;

/**
 * Manage saved areas: a folder tree on the left, and an editor for the
 * selected area or folder on the right.
 *
 *  - Create areas (drawn on the map) and folders from the toolbar.
 *  - Organize: drag an area onto a folder (or onto the empty space below
 *    the list to take it out of its folder), or use "Move to folder".
 *    Folders can be renamed, reordered and deleted (their areas stay).
 *  - Edit an area's name, color, roles (with the crop they are for), and
 *    the items that should be put in or taken from it: type a name, or
 *    drop an item you are holding onto the list.
 *  - Show/hide areas on the map, redraw them, walk there, or delete them.
 *
 * Everything is saved as you change it. Opened from the bot menu's
 * "Areas" button or ":bot areas".
 */
public class AreaWindow extends Window {
    private static final Text.Foundry rowf = new Text.Foundry(Theme.uifont, 12, Theme.TEXT).aa(true);
    private static final Text.Foundry dimf = new Text.Foundry(Theme.uifont, 11, Theme.TEXTDIM).aa(true);
    private static final Text.Foundry headf = new Text.Foundry(Theme.uifont, 14, Theme.TEXT).aa(true);
    public static final String[] ROLES = {"crop", "seed", "trough", "storage", "water"};
    private static final String[] ROLETIPS = {
	"Field where this crop grows", "Where seeds for replanting this crop are kept",
	"Where surplus seeds go", "General storage", "Water source",
    };

    private final BotManager mgr;
    private final Areas areas;
    private final AreaList list;
    private Widget detail = null;
    private final Coord detc;
    private final int DW = UI.scale(340), DH = UI.scale(400);

    /* Selection: an area id, or a folder name. */
    private int selarea = -1;
    private String selfolder = null;
    private boolean dirty = false;
    private double dirtyat = 0;

    public AreaWindow(BotManager mgr) {
	super(Coord.z, "Areas", true);
	this.mgr = mgr;
	this.areas = mgr.areas;
	int LW = UI.scale(250), gap = UI.scale(10), bw = (LW - UI.scale(4)) / 2;
	add(new Button(bw, "New area", this::newarea), 0, 0).settip("Draw a new area on the map");
	add(new Button(bw, "New folder", this::newfolder), bw + UI.scale(4), 0);
	list = add(new AreaList(Coord.of(LW, DH - UI.scale(58))), 0, UI.scale(30));
	CheckBox show = new CheckBox("Show areas on the map");
	show.a = mgr.overlays.enabled;
	show.changed(on -> mgr.overlays.setenabled(on));
	add(show, 0, list.c.y + list.sz.y + UI.scale(8));
	detc = Coord.of(LW + gap, 0);
	rebuild();
    }

    /* ---------------------------------------------------------------- */
    /* Selection and the right-hand pane                                */
    /* ---------------------------------------------------------------- */

    private Areas.Area selected() {
	return((selarea < 0) ? null : areas.get(selarea));
    }

    void select(Areas.Area a) {
	flush();
	selarea = a.id;
	selfolder = null;
	rebuild();
    }

    void select(String folder) {
	flush();
	selarea = -1;
	selfolder = folder;
	rebuild();
    }

    private void rebuild() {
	if(detail != null)
	    detail.destroy();
	detail = add(new Widget(Coord.of(DW, DH)), detc);
	Areas.Area a = selected();
	if(a != null)
	    areaeditor(detail, a);
	else if((selfolder != null) && areas.folders().contains(selfolder))
	    foldereditor(detail, selfolder);
	else
	    emptyeditor(detail);
	pack();
    }

    /** Marks the data changed; it is saved shortly after the last change. */
    private void touch() {
	dirty = true;
	dirtyat = Utils.rtime();
    }

    private void flush() {
	if(dirty) {
	    dirty = false;
	    areas.save();
	}
    }

    private static Label hint(Widget p, String text, int x, int y) {
	Label l = p.add(new Label(text), x, y);
	l.setcolor(Theme.TEXTDIM);
	return(l);
    }

    private void emptyeditor(Widget p) {
	p.add(new Img(headf.render("Areas").tex()), 0, 0);
	int y = UI.scale(30);
	for(String s : new String[] {
		"Areas tell the bots where things are: fields,",
		"seed storage, troughs, where to put the harvest.",
		"",
		"Pick an area on the left to edit it, or click",
		"\"New area\" and drag a rectangle on the map.",
		"",
		"Drag areas onto a folder to file them; drag one",
		"below the list to take it out of its folder.",
	    }) {
	    hint(p, s, 0, y);
	    y += UI.scale(16);
	}
    }

    private void foldereditor(Widget p, String folder) {
	int y = 0, lw = UI.scale(70);
	p.add(new Img(headf.render("Folder").tex()), 0, y);
	y += UI.scale(30);
	p.add(new Label("Name:"), 0, y + UI.scale(3));
	p.add(new TextEntry(DW - lw, folder) {
		protected void changed() {
		    super.changed();
		    String nm = text().trim();
		    if(!nm.isEmpty() && !nm.equals(selfolder) && areas.renamefolder(selfolder, nm))
			selfolder = nm;
		}
	    }, lw, y);
	y += UI.scale(30);
	int n = 0;
	for(Areas.Area a : areas.all())
	    if(a.folder.equals(folder)) n++;
	hint(p, String.format("%d area%s in this folder.", n, (n == 1) ? "" : "s"), 0, y);
	y += UI.scale(26);
	int bw = (DW - UI.scale(8)) / 3;
	p.add(new Button(bw, "Move up", () -> areas.movefolder(selfolder, -1)), 0, y);
	p.add(new Button(bw, "Move down", () -> areas.movefolder(selfolder, 1)), bw + UI.scale(4), y);
	p.add(new Button(bw, "New area here", this::newarea), (bw + UI.scale(4)) * 2, y);
	y += UI.scale(34);
	confirmbutton(p, DW, "Delete folder", "Really delete? (areas are kept)", () -> {
		areas.removefolder(selfolder);
		select((String)null);
	    }, 0, y);
    }

    private void areaeditor(Widget p, Areas.Area a) {
	int y = 0, lw = UI.scale(70), ew = DW - lw;
	/* Name */
	p.add(new Label("Name:"), 0, y + UI.scale(3));
	p.add(new TextEntry(ew, a.name) {
		protected void changed() {
		    super.changed();
		    String nm = text().trim();
		    Areas.Area o = areas.byname(nm);
		    if(!nm.isEmpty() && ((o == null) || (o == a))) {
			a.name = nm;
			touch();
		    }
		}
	    }, lw, y);
	y += UI.scale(28);
	/* Folder */
	p.add(new Label("Folder:"), 0, y + UI.scale(4));
	Button fb = p.add(new Button(ew, a.folder.isEmpty() ? "(none)" : a.folder, (Runnable)null), lw, y);
	fb.action(() -> folderpopup(a, fb));
	fb.settip("Move this area to another folder");
	y += UI.scale(30);
	/* Color */
	p.add(new Label("Color:"), 0, y + UI.scale(3));
	p.add(new Swatches(a), lw, y);
	y += UI.scale(30);
	/* Roles */
	p.add(new Label("Roles:"), 0, y + UI.scale(4));
	RoleChips roles = p.add(new RoleChips(a, ew), lw, y);
	y += roles.sz.y + UI.scale(4);
	p.add(new Label("Crop:"), 0, y + UI.scale(3));
	p.add(new TextEntry(UI.scale(120), roles.croptype()) {
		protected void changed() {
		    super.changed();
		    roles.setcroptype(text().trim());
		}
	    }, lw, y).settip("Which crop the crop and seed roles are for, e.g. Carrot");
	hint(p, "for crop / seed", lw + UI.scale(126), y + UI.scale(3));
	y += UI.scale(30);
	/* Put and take */
	y = itemsection(p, a, a.put, "Put here", "Items bots should bring to this area", y);
	y = itemsection(p, a, a.take, "Take from", "Items bots may fetch from this area", y);
	/* Size and actions */
	p.add(new Label("") {
		public void tick(double dt) {
		    settext(String.format("Size: %d x %d tiles%s", a.sz.x, a.sz.y, a.hidden ? ", hidden on the map" : ""));
		}
	    }, 0, y + UI.scale(2)).setcolor(Theme.TEXTDIM);
	y += UI.scale(22);
	int bw = (DW - UI.scale(12)) / 4, x = 0;
	p.add(new Button(bw, "Redraw", () -> mgr.redrawarea(a)), x, y).settip("Drag a new rectangle on the map for this area");
	x += bw + UI.scale(4);
	p.add(new Button(bw, "Go there", () -> mgr.startjob("goto area=" + a.id)), x, y);
	x += bw + UI.scale(4);
	Button hb = p.add(new Button(bw, a.hidden ? "Show" : "Hide", (Runnable)null), x, y);
	hb.action(() -> {a.hidden = !a.hidden; hb.change(a.hidden ? "Show" : "Hide"); areas.save();});
	hb.settip("Show or hide this area on the map");
	x += bw + UI.scale(4);
	confirmbutton(p, bw, "Delete", "Sure?", () -> {
		areas.remove(a);
		selarea = -1;
		rebuild();
	    }, x, y);
    }

    /** A button that asks once more before doing something. */
    private void confirmbutton(Widget p, int w, String text, String confirm, Runnable action, int x, int y) {
	Button b = p.add(new Button(w, text, (Runnable)null), x, y);
	boolean[] armed = {false};
	b.action(() -> {
		if(armed[0]) {
		    action.run();
		} else {
		    armed[0] = true;
		    b.change(confirm, new Color(255, 140, 120));
		}
	    });
    }

    private int itemsection(Widget p, Areas.Area a, List<String> items, String title, String tip, int y) {
	int lw = UI.scale(70), ew = DW - lw;
	p.add(new Label(title + ":"), 0, y + UI.scale(3)).settip(tip);
	ItemChips chips = p.add(new ItemChips(items, ew), lw, y);
	y += chips.sz.y + UI.scale(4);
	TextEntry in = p.add(new TextEntry(ew - UI.scale(54), "") {
		public void activate(String text) {
		    chips.addname(text);
		    settext("");
		}
	    }, lw, y);
	in.settip("Type part of an item name (e.g. straw) and press Enter, or drop a held item on the list");
	p.add(new Button(UI.scale(50), "Add", () -> {chips.addname(in.text()); in.settext("");}), lw + ew - UI.scale(50), y - UI.scale(1));
	return(y + UI.scale(30));
    }

    /* ---------------------------------------------------------------- */
    /* Actions                                                          */
    /* ---------------------------------------------------------------- */

    /** The folder new things go in: the selected folder, or the selected area's folder. */
    private String curfolder() {
	Areas.Area a = selected();
	if(a != null)
	    return(a.folder);
	return((selfolder != null) ? selfolder : "");
    }

    private void newarea() {
	String folder = curfolder();
	mgr.newarea(areas.freename("Area"), a -> {
		if(!folder.isEmpty())
		    areas.setfolder(a, folder);
		select(a);
	    });
    }

    private void newfolder() {
	select(areas.newfolder("New folder"));
	list.expand(selfolder, true);
    }

    private Widget popup = null;

    /** A little menu under the folder button: (none), each folder, or a new one. */
    private void folderpopup(Areas.Area a, Button under) {
	if(popup != null) {
	    popup.destroy();
	    popup = null;
	    return;
	}
	List<String> fs = areas.folders();
	List<String> opts = new ArrayList<>();
	opts.add("(none)");
	opts.addAll(fs);
	opts.add("+ New folder");
	int w = under.sz.x, bh = UI.scale(24);
	Widget m = new Widget(Coord.of(w, opts.size() * bh)) {
		public void draw(GOut g) {
		    Theme.panel(g, Coord.z, sz, Theme.BODY);
		    super.draw(g);
		}
	    };
	int y = 0;
	for(String o : opts) {
	    m.add(new Button(w - UI.scale(8), o, () -> {
			if(o.equals("(none)"))
			    areas.setfolder(a, "");
			else if(o.equals("+ New folder"))
			    areas.setfolder(a, areas.newfolder("New folder"));
			else
			    areas.setfolder(a, o);
			popup.destroy();
			popup = null;
			list.expand(a.folder, true);
			rebuild();
		    }), UI.scale(4), y + UI.scale(1));
	    y += bh;
	}
	m.resize(Coord.of(w, y + UI.scale(4)));
	popup = add(m, under.parentpos(this).add(0, under.sz.y));
    }

    /* ---------------------------------------------------------------- */
    /* Colors                                                           */
    /* ---------------------------------------------------------------- */

    private class Swatches extends Widget {
	final Areas.Area a;
	final int S = UI.scale(22), G = UI.scale(5);

	Swatches(Areas.Area a) {
	    super(Coord.z);
	    this.a = a;
	    resize(Coord.of(Areas.PALETTE.length * (S + G) - G, S));
	}

	public void draw(GOut g) {
	    for(int i = 0; i < Areas.PALETTE.length; i++) {
		Coord c = Coord.of(i * (S + G), 0);
		Color col = Areas.PALETTE[i];
		boolean on = col.getRGB() == a.color.getRGB();
		g.chcolor(on ? Color.WHITE : Theme.EDGELO);
		g.frect(c, Coord.of(S, S));
		g.chcolor(col);
		g.frect(c.add(2, 2), Coord.of(S - 4, S - 4));
	    }
	    g.chcolor();
	}

	public boolean mousedown(MouseDownEvent ev) {
	    int i = ev.c.x / (S + G);
	    if((ev.b == 1) && (i >= 0) && (i < Areas.PALETTE.length) && (ev.c.x - i * (S + G) < S)) {
		a.color = Areas.PALETTE[i];
		areas.save();
		return(true);
	    }
	    return(super.mousedown(ev));
	}
    }

    /* ---------------------------------------------------------------- */
    /* Chips: small steel tags                                          */
    /* ---------------------------------------------------------------- */

    private static final int CHIPH = UI.scale(20), CHIPGAP = UI.scale(4);

    private static void chip(GOut g, Coord c, int w, boolean on, Tex txt) {
	g.chcolor(on ? Theme.CTRLHI : Theme.CTRL);
	g.frect(c, Coord.of(w, CHIPH));
	g.chcolor(on ? Color.WHITE : Theme.EDGE);
	g.rect(c, Coord.of(w, CHIPH));
	g.chcolor();
	g.image(txt, c.add(UI.scale(6), (CHIPH - txt.sz().y) / 2));
    }

    /** Role toggles. Crop and seed roles carry the crop name ("crop:Carrot"). */
    private class RoleChips extends Widget {
	final Areas.Area a;
	final Tex[] on = new Tex[ROLES.length], off = new Tex[ROLES.length];
	final Coord[] pos = new Coord[ROLES.length];
	final int[] wid = new int[ROLES.length];

	RoleChips(Areas.Area a, int w) {
	    super(Coord.z);
	    this.a = a;
	    int x = 0, y = 0;
	    for(int i = 0; i < ROLES.length; i++) {
		String nm = Character.toUpperCase(ROLES[i].charAt(0)) + ROLES[i].substring(1);
		on[i] = rowf.render(nm, Color.WHITE).tex();
		off[i] = rowf.render(nm, Theme.TEXTDIM).tex();
		wid[i] = on[i].sz().x + UI.scale(12);
		if((x > 0) && (x + wid[i] > w)) {
		    x = 0;
		    y += CHIPH + CHIPGAP;
		}
		pos[i] = Coord.of(x, y);
		x += wid[i] + CHIPGAP;
	    }
	    resize(Coord.of(w, y + CHIPH));
	}

	String croptype() {
	    for(String s : a.specs) {
		int c = s.indexOf(':');
		if(c > 0)
		    return(s.substring(c + 1));
	    }
	    return("");
	}

	boolean has(String role) {
	    for(String s : a.specs) {
		if(s.equalsIgnoreCase(role) || s.toLowerCase().startsWith(role + ":"))
		    return(true);
	    }
	    return(false);
	}

	private String spec(String role, String type) {
	    return(((role.equals("crop") || role.equals("seed")) && !type.isEmpty()) ? (role + ":" + type) : role);
	}

	void toggle(String role) {
	    String type = croptype();
	    if(has(role)) {
		a.specs.removeIf(s -> s.equalsIgnoreCase(role) || s.toLowerCase().startsWith(role + ":"));
	    } else {
		a.specs.add(spec(role, type));
	    }
	    touch();
	}

	void setcroptype(String type) {
	    for(int i = 0; i < a.specs.size(); i++) {
		String s = a.specs.get(i);
		String r = s.contains(":") ? s.substring(0, s.indexOf(':')) : s;
		if(r.equalsIgnoreCase("crop") || r.equalsIgnoreCase("seed"))
		    a.specs.set(i, spec(r.toLowerCase(), type));
	    }
	    touch();
	}

	public void draw(GOut g) {
	    for(int i = 0; i < ROLES.length; i++) {
		boolean h = has(ROLES[i]);
		chip(g, pos[i], wid[i], h, h ? on[i] : off[i]);
	    }
	}

	private int at(Coord c) {
	    for(int i = 0; i < ROLES.length; i++) {
		if(c.isect(pos[i], Coord.of(wid[i], CHIPH)))
		    return(i);
	    }
	    return(-1);
	}

	public boolean mousedown(MouseDownEvent ev) {
	    int i = at(ev.c);
	    if((ev.b == 1) && (i >= 0)) {
		toggle(ROLES[i]);
		return(true);
	    }
	    return(super.mousedown(ev));
	}

	public Object tooltip(Coord c, Widget prev) {
	    int i = at(c);
	    return((i >= 0) ? ROLETIPS[i] : null);
	}
    }

    /**
     * Item names as removable tags (click the x to remove). Holding an item
     * and clicking or dropping it here adds its name.
     */
    private class ItemChips extends Widget implements DTarget {
	final List<String> items;
	final int w;
	final Map<String, Tex> texs = new HashMap<>();
	final List<Coord> pos = new ArrayList<>();
	final List<Integer> wid = new ArrayList<>();
	private final Tex none = dimf.render("none - type a name below or drop an item here").tex();
	private int seen = -1;

	ItemChips(List<String> items, int w) {
	    super(Coord.of(w, CHIPH));
	    this.items = items;
	    this.w = w;
	    layout();
	}

	private Tex tex(String s) {
	    return(texs.computeIfAbsent(s, k -> rowf.render(k + "  ×").tex()));
	}

	private void layout() {
	    pos.clear();
	    wid.clear();
	    int x = 0, y = 0;
	    for(String s : items) {
		int cw = Math.min(tex(s).sz().x + UI.scale(12), w);
		if((x > 0) && (x + cw > w)) {
		    x = 0;
		    y += CHIPH + CHIPGAP;
		}
		pos.add(Coord.of(x, y));
		wid.add(cw);
		x += cw + CHIPGAP;
	    }
	    seen = items.size();
	    resize(Coord.of(w, y + CHIPH));
	}

	void addname(String name) {
	    name = name.trim();
	    if(name.isEmpty())
		return;
	    for(String s : items) {
		if(s.equalsIgnoreCase(name))
		    return;
	    }
	    items.add(name);
	    areas.save();
	    rebuild();	/* the list may need more room */
	}

	public void draw(GOut g) {
	    if(items.size() != seen)
		layout();
	    if(items.isEmpty()) {
		g.image(none, Coord.of(0, (CHIPH - none.sz().y) / 2));
		return;
	    }
	    for(int i = 0; i < items.size(); i++)
		chip(g, pos.get(i), wid.get(i), false, tex(items.get(i)));
	}

	public boolean mousedown(MouseDownEvent ev) {
	    if(ev.b == 1) {
		for(int i = 0; i < items.size(); i++) {
		    if(ev.c.isect(pos.get(i), Coord.of(wid.get(i), CHIPH))) {
			items.remove(i);
			areas.save();
			rebuild();
			return(true);
		    }
		}
	    }
	    return(super.mousedown(ev));
	}

	/* An item held on the cursor and dropped here adds its name. */
	public boolean drop(Drop ev) {
	    String nm = BotContext.itemname(ev.src);
	    if(nm != null)
		addname(nm.substring(nm.lastIndexOf('/') + 1));
	    return(true);
	}

	public boolean iteminteract(Interact ev) {
	    return(drop(new Drop(ev.c, ev.src)));
	}

	public Object tooltip(Coord c, Widget prev) {
	    return("Click a tag to remove it. Hold an item and click here to add it.");
	}
    }

    /* ---------------------------------------------------------------- */
    /* The folder/area list                                             */
    /* ---------------------------------------------------------------- */

    private class AreaList extends Widget {
	final int RH = UI.scale(22), IND = UI.scale(16);
	final Scrollbar sb;
	final Set<String> collapsed = new HashSet<>();
	final Map<String, Tex> tcache = new HashMap<>();
	List<Object> rows = new ArrayList<>();	/* String folder or Areas.Area */
	private UI.Grab grab = null;
	private Areas.Area dragging = null, pressed = null;
	private Coord pressc = null, mc = Coord.z;

	AreaList(Coord sz) {
	    super(sz);
	    sb = add(new Scrollbar(sz.y, 0, 0), sz.x - UI.scale(2), 0);
	    for(String s : Utils.getpref("bot-areas-collapsed", "").split("\t"))
		if(!s.isEmpty()) collapsed.add(s);
	}

	void expand(String folder, boolean on) {
	    if((folder == null) || folder.isEmpty())
		return;
	    if(on) collapsed.remove(folder); else collapsed.add(folder);
	    Utils.setpref("bot-areas-collapsed", String.join("\t", collapsed));
	}

	private Tex text(Text.Foundry f, String s, Color c) {
	    return(tcache.computeIfAbsent(c.getRGB() + "\0" + f.hashCode() + "\0" + s, k -> f.render(s, c).tex()));
	}

	private void layoutrows() {
	    List<Object> r = new ArrayList<>();
	    List<Areas.Area> all = areas.all();
	    for(String f : areas.folders()) {
		r.add(f);
		if(!collapsed.contains(f)) {
		    for(Areas.Area a : all)
			if(a.folder.equals(f)) r.add(a);
		}
	    }
	    for(Areas.Area a : all)
		if(a.folder.isEmpty()) r.add(a);
	    rows = r;
	    sb.max = Math.max(0, rows.size() * RH - sz.y);
	    sb.val = Utils.clip(sb.val, 0, sb.max);
	    sb.show(sb.max > 0);
	    if(tcache.size() > 400)
		tcache.clear();
	}

	private int rowat(Coord c) {
	    if(!c.isect(Coord.z, sz))
		return(-1);
	    int i = (c.y + sb.val) / RH;
	    return((i < rows.size()) ? i : -2);	/* -2: empty space below the list */
	}

	private int count(String folder) {
	    int n = 0;
	    for(Areas.Area a : areas.all())
		if(a.folder.equals(folder)) n++;
	    return(n);
	}

	public void draw(GOut g) {
	    layoutrows();
	    g.chcolor(10, 11, 13, 200);
	    g.frect(Coord.z, sz);
	    int w = sz.x - (sb.visible() ? UI.scale(12) : 0);
	    int hover = rowat(mc);
	    int target = (dragging != null) ? hover : -3;
	    for(int i = sb.val / RH; i < rows.size(); i++) {
		int y = i * RH - sb.val;
		if(y >= sz.y)
		    break;
		Object r = rows.get(i);
		boolean sel = (r instanceof String) ? r.equals(selfolder) : (((Areas.Area)r).id == selarea);
		if(sel) {
		    g.chcolor(Theme.CTRLHI);
		    g.frect(Coord.of(0, y), Coord.of(w, RH));
		    g.chcolor(Theme.EDGEHI);
		    g.line(Coord.of(0, y), Coord.of(w - 1, y), 1);
		} else if((i == target) && (r instanceof String)) {
		    g.chcolor(90, 130, 200, 120);
		    g.frect(Coord.of(0, y), Coord.of(w, RH));
		} else if(i == hover) {
		    g.chcolor(255, 255, 255, 14);
		    g.frect(Coord.of(0, y), Coord.of(w, RH));
		}
		g.chcolor();
		if(r instanceof String) {
		    String f = (String)r;
		    boolean open = !collapsed.contains(f);
		    /* Arrow */
		    g.chcolor(Theme.EDGEHI);
		    int ax = UI.scale(6), ay = y + RH / 2;
		    for(int k = 0; k < UI.scale(4); k++) {
			if(open) g.line(Coord.of(ax + k, ay - UI.scale(2) + k), Coord.of(ax + UI.scale(8) - k, ay - UI.scale(2) + k), 1);
			else g.line(Coord.of(ax + k, ay - UI.scale(4) + k), Coord.of(ax + k, ay + UI.scale(4) - k), 1);
		    }
		    g.chcolor();
		    Tex t = text(rowf, f, Theme.TEXT);
		    g.image(t, Coord.of(UI.scale(20), y + (RH - t.sz().y) / 2));
		    Tex n = text(dimf, Integer.toString(count(f)), Theme.TEXTDIM);
		    g.image(n, Coord.of(w - n.sz().x - UI.scale(6), y + (RH - n.sz().y) / 2));
		} else {
		    Areas.Area a = (Areas.Area)r;
		    int x = a.folder.isEmpty() ? UI.scale(6) : IND + UI.scale(6);
		    int s = UI.scale(10);
		    g.chcolor(a.hidden ? Theme.EDGELO : a.color);
		    g.frect(Coord.of(x, y + (RH - s) / 2), Coord.of(s, s));
		    g.chcolor();
		    Tex t = text(rowf, a.name, a.hidden ? Theme.TEXTDIM : Theme.TEXT);
		    g.image(t, Coord.of(x + s + UI.scale(6), y + (RH - t.sz().y) / 2));
		    Tex d = text(dimf, a.sz.x + "×" + a.sz.y, Theme.TEXTDIM);
		    g.image(d, Coord.of(w - d.sz().x - UI.scale(6), y + (RH - d.sz().y) / 2));
		}
	    }
	    if((dragging != null) && (hover == -2)) {
		/* Dropping below the list takes the area out of its folder. */
		int y = rows.size() * RH - sb.val;
		g.chcolor(90, 130, 200, 90);
		g.frect(Coord.of(0, y), Coord.of(w, sz.y - y));
		g.chcolor();
	    }
	    if(rows.isEmpty()) {
		Tex t = text(dimf, "No areas yet - click \"New area\".", Theme.TEXTDIM);
		g.image(t, Coord.of(UI.scale(8), UI.scale(8)));
	    }
	    g.chcolor(Theme.EDGELO);
	    g.rect(Coord.z, sz);
	    g.chcolor();
	    super.draw(g);
	    if(dragging != null) {
		Tex t = text(rowf, dragging.name, Color.WHITE);
		g.chcolor(0, 0, 0, 170);
		g.frect(mc.add(UI.scale(10), 0), t.sz().add(UI.scale(8), UI.scale(4)));
		g.chcolor();
		g.image(t, mc.add(UI.scale(14), UI.scale(2)));
	    }
	}

	public boolean mousedown(MouseDownEvent ev) {
	    if(super.mousedown(ev))
		return(true);
	    if(ev.b != 1)
		return(false);
	    int i = rowat(ev.c);
	    if(i < 0)
		return(true);
	    Object r = rows.get(i);
	    if(r instanceof String) {
		String f = (String)r;
		if((ev.c.x < UI.scale(20)) || f.equals(selfolder))
		    expand(f, collapsed.contains(f));
		select(f);
	    } else {
		Areas.Area a = (Areas.Area)r;
		select(a);
		pressed = a;
		pressc = ev.c;
		grab = ui.grabmouse(this);
	    }
	    return(true);
	}

	public void mousemove(MouseMoveEvent ev) {
	    mc = ev.c;
	    if((pressed != null) && (dragging == null) && (pressc.dist(ev.c) > UI.scale(5)))
		dragging = pressed;
	    super.mousemove(ev);
	}

	public boolean mouseup(MouseUpEvent ev) {
	    if(grab != null) {
		grab.remove();
		grab = null;
		if(dragging != null) {
		    int i = rowat(ev.c);
		    if((i >= 0) && (rows.get(i) instanceof String)) {
			areas.setfolder(dragging, (String)rows.get(i));
			expand(dragging.folder, true);
		    } else if((i == -2) || ((i >= 0) && (rows.get(i) instanceof Areas.Area) && ((Areas.Area)rows.get(i)).folder.isEmpty())) {
			areas.setfolder(dragging, "");
		    }
		    rebuild();
		}
		dragging = pressed = null;
		return(true);
	    }
	    return(super.mouseup(ev));
	}

	public boolean mousewheel(MouseWheelEvent ev) {
	    sb.ch(ev.a * RH);
	    return(true);
	}

	public Object tooltip(Coord c, Widget prev) {
	    int i = rowat(c);
	    if((i < 0) || !(rows.get(i) instanceof Areas.Area))
		return(null);
	    return(((Areas.Area)rows.get(i)).describe());
	}
    }

    /* ---------------------------------------------------------------- */

    public void tick(double dt) {
	super.tick(dt);
	if(dirty && (Utils.rtime() - dirtyat > 0.5))
	    flush();
	if((selarea >= 0) && (areas.get(selarea) == null)) {
	    selarea = -1;
	    rebuild();
	}
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    flush();
	    Utils.setprefc("wndc-botareas", this.c);
	    reqdestroy();
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate"))
	    return;
	super.wdgmsg(sender, msg, args);
    }
}
