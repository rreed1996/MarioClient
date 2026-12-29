package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Areas window: area list with folders and roles on the left, the selected
 * area's settings and its Take and Put item panels on the right.
 */
public class AreaWindow extends Window {
    private static final Text.Foundry rowf = new Text.Foundry(Theme.uifont, 12, Theme.TEXT).aa(true);
    private static final Text.Foundry dimf = new Text.Foundry(Theme.uifont, 11, Theme.TEXTDIM).aa(true);
    private static final Text.Foundry headf = new Text.Foundry(Theme.uifont, 13, Theme.TEXT).aa(true);
    public static final String[] ROLES = Areas.ROLES;
    private static final String STONEDIG = "stonedig";
    private final BotManager mgr;
    private final Areas areas;
    private final int W = UI.scale(700), LW = UI.scale(230), GAP = UI.scale(10);
    private final int RX = LW + GAP, RW = W - RX;
    private final AreaList list;
    private final RoleList roles;
    private final TextEntry search;
    private Widget right = null;

    /* Selection: an area id, or a folder name. */
    private int selarea = -1;
    private String selfolder = null;
    private boolean dirty = false;
    private double dirtyat = 0;

    public AreaWindow(BotManager mgr) {
	super(Coord.z, "Areas", true);
	this.mgr = mgr;
	this.areas = mgr.areas;
	int bs = UI.scale(26);
	add(iconbutton("newfolder", bs, "New folder", this::newfolder), 0, 0);
	add(iconbutton("newarea", bs, "New area: drag a rectangle on the map", this::newarea), bs + UI.scale(4), 0);
	int sx = (bs + UI.scale(4)) * 2 + UI.scale(6);
	add(new Label("Search:"), sx, UI.scale(5));
	search = add(new TextEntry(W - sx - UI.scale(56), "") {
		protected void changed() {
		    super.changed();
		}
	    }, sx + UI.scale(54), UI.scale(2));
	search.settip("Find areas by name, role or item");
	int y = bs + UI.scale(8);
	list = add(new AreaList(Coord.of(LW, UI.scale(250))), 0, y);
	y += list.sz.y + UI.scale(8);
	Label rl = add(new Label("Roles"), 0, y + UI.scale(4));
	rl.setcolor(Theme.TEXT);
	add(iconbutton("plus", UI.scale(20), "Add a role", this::rolepopup), LW - UI.scale(20), y);
	y += UI.scale(24);
	roles = add(new RoleList(Coord.of(LW, UI.scale(112))), 0, y);
	y += roles.sz.y + UI.scale(8);
	CheckBox show = new CheckBox("Show areas on the map");
	show.a = mgr.overlays.enabled;
	show.changed(on -> mgr.overlays.setenabled(on));
	add(show, 0, y);
	rebuild();
    }

    private static IButton iconbutton(String icon, int s, String tip, Runnable action) {
	java.awt.image.BufferedImage[] b;
	if(icon.equals("plus")) {
	    /* A plain plus, drawn on the same plates. */
	    b = new java.awt.image.BufferedImage[3];
	    for(int i = 0; i < 3; i++) {
		b[i] = Theme.plate(s, s, (i == 2) ? Theme.CTRLHI : Theme.CTRL, (i == 1) ? Theme.CTRLDN : Theme.CTRLLO,
				   (i == 1) ? Color.WHITE : (i == 2) ? Theme.EDGEHI : Theme.EDGE);
		java.awt.Graphics2D g = b[i].createGraphics();
		g.setColor(new Color(120, 210, 120));
		int m = s / 4, t = Math.max(2, s / 8), o = (i == 1) ? 1 : 0;
		g.fillRect(m + o, (s - t) / 2 + o, s - 2 * m, t);
		g.fillRect((s - t) / 2 + o, m + o, t, s - 2 * m);
		g.dispose();
	    }
	} else {
	    b = HudIcons.button(icon, s);
	}
	IButton ret = new IButton(b[0], b[1], b[2], action);
	ret.settip(tip);
	return(ret);
    }

    /* Selection and the right-hand side */

    public void destroy() {
	mgr.stoppaint();
	super.destroy();
    }

    private Areas.Area selected() {
	return((selarea < 0) ? null : areas.get(selarea));
    }

    void select(Areas.Area a) {
	flush();
	if(a.id != selarea) {
	    closesettings();
	    if(mgr.painting() != a)
		mgr.stoppaint();
	}
	selarea = a.id;
	selfolder = null;
	rebuild();
    }

    void select(String folder) {
	flush();
	closesettings();
	mgr.stoppaint();
	selarea = -1;
	selfolder = folder;
	rebuild();
    }

    private void rebuild() {
	if(right != null)
	    right.destroy();
	if(popup != null) {
	    popup.destroy();
	    popup = null;
	}
	right = add(new Widget(Coord.of(RW, list.c.y + list.sz.y + UI.scale(8) + UI.scale(24) + roles.sz.y)), Coord.of(RX, list.c.y));
	Areas.Area a = selected();
	if(settings != null) {
	    if((a == null) || (a.id != settings.a.id))
		closesettings();
	    else
		settings.fill();
	}
	if(a != null)
	    areaeditor(right, a);
	else if((selfolder != null) && areas.folders().contains(selfolder))
	    foldereditor(right, selfolder);
	else
	    emptyeditor(right);
	pack();
    }

    /* Marks the data changed; it is saved shortly after the last change. */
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
	int y = 0;
	p.add(new Img(headf.render("No area selected").tex()), 0, y);
	y += UI.scale(28);
	for(String s : new String[] {
		"Areas tell the bots where things are: fields, seed storage,",
		"troughs, and where to take or fetch items.",
		"",
		"Click the area button at the top left and drag a rectangle",
		"on the map to make one, or pick an area on the left.",
		"",
		"Drag areas onto a folder to file them; drag one below the",
		"list to take it out of its folder.",
	    }) {
	    hint(p, s, 0, y);
	    y += UI.scale(16);
	}
    }

    private void foldereditor(Widget p, String folder) {
	int y = 0, lw = UI.scale(60);
	p.add(new Img(headf.render("Folder").tex()), 0, y);
	y += UI.scale(28);
	p.add(new Label("Name:"), 0, y + UI.scale(3));
	p.add(new TextEntry(UI.scale(260), folder) {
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
	int bw = UI.scale(110);
	p.add(new Button(bw, "Move up", () -> areas.movefolder(selfolder, -1)), 0, y);
	p.add(new Button(bw, "Move down", () -> areas.movefolder(selfolder, 1)), bw + UI.scale(4), y);
	p.add(new Button(bw, "New area here", this::newarea), (bw + UI.scale(4)) * 2, y);
	y += UI.scale(34);
	confirmbutton(p, bw * 2 + UI.scale(4), "Delete folder", "Really? (its areas are kept)", () -> {
		areas.removefolder(selfolder);
		select((String)null);
	    }, 0, y);
    }

    private void areaeditor(Widget p, Areas.Area a) {
	int y = 0, lw = UI.scale(52);
	/* Name and folder */
	p.add(new Label("Name:"), 0, y + UI.scale(3));
	p.add(new TextEntry(UI.scale(250), a.name) {
		public void tick(double dt) {
		    super.tick(dt);
		    /* Follow renames from elsewhere (e.g. named after a dropped item). */
		    if(!hasfocus && !text().equals(a.name))
			settext(a.name);
		}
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
	int fx = lw + UI.scale(260);
	p.add(new Label("Folder:"), fx, y + UI.scale(3));
	Button fb = p.add(new Button(RW - fx - UI.scale(52), a.folder.isEmpty() ? "(none)" : a.folder, (Runnable)null), fx + UI.scale(50), y - UI.scale(2));
	fb.action(() -> folderpopup(a, fb));
	fb.settip("Move this area to another folder");
	y += UI.scale(30);
	/* Color, and the role settings button */
	p.add(new Label("Color:"), 0, y + UI.scale(3));
	Swatches sw = p.add(new Swatches(a), lw, y);
	int gs = UI.scale(24);
	p.add(iconbutton("options", gs, "Role settings: what each of this area's roles needs (crop, storage kind, swill and so on)",
			 () -> opensettings(a)), RW - gs, y - UI.scale(2));
	y += UI.scale(32);
	/* Take and Put */
	int pw = (RW - UI.scale(8)) / 2, ph = UI.scale(250);
	p.add(new ItemPanel(a, a.take, "Take", "Items bots may fetch from this area", Coord.of(pw, ph)), 0, y);
	p.add(new ItemPanel(a, a.put, "Put", "Items bots should bring to this area", Coord.of(pw, ph)), pw + UI.scale(8), y);
	y += ph + UI.scale(8);
	/* Actions */
	p.add(new Label("") {
		public void tick(double dt) {
		    settext(a.shaped() ? String.format("%d tiles, %dx%d", a.ntiles(), a.sz.x, a.sz.y) : String.format("%d x %d tiles", a.sz.x, a.sz.y));
		}
	    }, 0, y + UI.scale(4)).setcolor(Theme.TEXTDIM);
	int bw = UI.scale(86), x = RW - (bw * 4) - UI.scale(12);
	p.add(new Button(bw, "Redraw", () -> mgr.redrawarea(a)), x, y).settip("Drag a new rectangle on the map for this area (painted tiles are dropped)");
	x += bw + UI.scale(4);
	Button pb = p.add(new Button(bw, "Paint tiles", (Runnable)null) {
		boolean on = false;
		public void tick(double dt) {
		    super.tick(dt);
		    boolean now = (mgr.painting() == a);
		    if(now != on) {
			on = now;
			change(on ? "Done painting" : "Paint tiles");
		    }
		}
	    }, x, y);
	pb.action(() -> {
		if(mgr.painting() == a)
		    mgr.stoppaint();
		else
		    mgr.paintarea(a);
	    });
	pb.settip("Paint this area tile by tile on the map: left-drag adds tiles, right-drag removes them, Shift+drag fills a rectangle. Click again when done.");
	x += bw + UI.scale(4);
	p.add(new Button(bw, "Go there", () -> mgr.startjob("goto area=" + a.id)), x, y);
	x += bw + UI.scale(4);
	confirmbutton(p, bw, "Delete area", "Sure?", () -> {
		areas.remove(a);
		selarea = -1;
		rebuild();
	    }, x, y);
    }

    /* A button that asks once more before doing something. */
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

    /* Roles (stored as specs; crop and seed carry the crop: "crop:Carrot") */

    static String rolename(String spec) {return(Areas.rolename(spec));}

    /* The role on a whose detail is a wood (Log recovery, Logs), or null. */
    static String woodrole(Areas.Area a) {
	for(String r : Trees.WOODROLES)
	    if(hasrole(a, r)) return(r);
	return(null);
    }

    private void setmilkkind(Areas.Area a, String kind) {
	a.setspecs(Areas.withmilk(a.specs, kind));
	areas.save();
	rebuild();
    }

    static boolean hasrole(Areas.Area a, String role) {
	return(a.has(role, null));
    }

    private void setcroptype(Areas.Area a, String type) {
	a.setspecs(Areas.withcrop(a.specs, type));
	touch();
    }

    /* Sets a Storage area's kind; refused (with the reason) if its lists don't fit it. */
    private void setkind(Areas.Area a, String kind) {
	String prob = Areas.kindproblem(kind, a.put, a.take);
	if(prob != null) {
	    ui.error("Not changed: " + prob + ".");
	    return;
	}
	List<String> ns = Areas.withkind(a.specs, kind);
	a.specs.clear();
	a.specs.addAll(ns);
	areas.save();
	rebuild();
    }

    private void addrole(Areas.Area a, String role) {
	if(!hasrole(a, role)) {
	    a.setspecs(Areas.withrole(a.specs, role));
	    areas.save();
	    if(role.equals(Areas.STORAGE) || role.equals(Areas.MILK) || role.equals(Mill.GRANARY) || role.equals(Trees.FARM) || Trees.WOODROLES.contains(role) || OpenSide.ROLES.contains(role) ||
	       role.equals(Swill.ROLE) || role.equals(Swill.CONSUMER) || role.equals(Trees.COMPOST) || role.equals(Trees.CLEARING) ||
	       role.equals(Landscape.ROLE) || role.equals(Paving.ROLE) || role.equals(STONEDIG) || role.equals(Bed.ROLE) || role.equals(Construction.ROLE) || role.equals(Swill.FTROUGH) || role.equals(Coops.ROLE) || role.equals(Pottery.FUEL) || role.equals(Pottery.GARDEN))
		rebuild();	/* show its settings row */
	}
    }

    /* A role's detail as shown in the role list: Swill links by area name. */
    private String detailtext(Areas.Area a, String spec) {
	String r = rolename(spec);
	if(r.equals(Paving.ROLE)) {
	    String st = Paving.stoneof(a);
	    return(st.isEmpty() ? "no stone chosen" : st);
	}
	if(r.equals(STONEDIG)) {
	    String st = Paving.stoneof(a, STONEDIG);
	    return(st.isEmpty() ? "any stone" : st);
	}
	if(r.equals(Pottery.FUEL)) {
	    Pottery.Fuel pf = Pottery.fuelof(a);
	    return((pf == null) ? "" : pf.label);
	}
	if(r.equals(Pottery.GARDEN)) {
	    String gp = Pottery.plantof(a);
	    return(gp.isEmpty() ? "no plant chosen" : Pottery.plantname(gp));
	}
	if(r.equals(Construction.ROLE)) {
	    Construction.Plan cp = Construction.plan(a);
	    if((cp == null) || cp.build.isEmpty())
		return("no building chosen");
	    Construction.Kind ck = Construction.known(cp.build);
	    return((ck != null) ? ck.title : cp.build);
	}
	if(r.equals(Landscape.ROLE)) {
	    Areas.Area ref = Landscape.ref(areas, a);
	    return((ref != null) ? ("to " + ref.name) : "no Height reference");
	}
	if(r.equals("dump") && Landscape.soildump(a))
	    return("soil from landscaping");
	if(r.equals(Bed.ROLE)) {
	    List<String> cs = Bed.chars(a);
	    return(cs.isEmpty() ? "shared" : String.join(", ", cs));
	}
	if(r.equals(Swill.ROLE)) {
	    int c = Swill.cutoff(a);
	    return((c > 0) ? ("Min q " + c) : null);
	}
	if(r.equals(Areas.QSEEDS))
	    return("fill " + FieldLinks.qpct(a) + "%");
	if(r.equals(Areas.STORAGE) && Areas.KCONTAINERS.equals(Areas.storagekind(a)) && (Areas.storefill(a) > 0))
	    return("fill " + Areas.storefill(a) + "%");
	if(r.equals(Areas.STORAGE) && Areas.KHOUSE.equals(Areas.storagekind(a)))
	    return("house, " + (100 - Math.min(100, Areas.shares(a.put, null))) + "% free");
	if(r.equals("crop") && (FieldLinks.source(areas, a) != null)) {
	    int c = spec.indexOf(':');
	    return(((c < 0) ? "" : spec.substring(c + 1) + ", ") + "seeds from " + FieldLinks.source(areas, a).name + (FieldLinks.swill(a) ? ", swill" : ""));
	}
	if(r.equals(Swill.FTROUGH)) {
	    Areas.Area s = Swill.source(areas, a, r);
	    return((s != null) ? ("into " + s.name) : "into the nearest Swill area");
	}
	if(r.equals(Swill.CONSUMER) || r.equals(Swill.COMPOST)) {
	    Areas.Area s = Swill.source(areas, a, r);
	    String from = (s != null) ? ("from " + s.name) : (Swill.linkid(a, r) > 0) ? "from a missing area" : "no Swill area";
	    if(r.equals(Swill.COMPOST) && (Trees.wormkeep(a) >= 0))
		return(Trees.wormkeep(a) + " worms, " + from);
	    return(from);
	}
	int c = spec.indexOf(':');
	return((c < 0) ? null : spec.substring(c + 1));
    }

    public static String pretty(String s) {
	return(Areas.pretty(s));
    }

    /* The role id for a label shown in the role picker. */
    private static String roleid(String label) {
	for(String r : ROLES)
	    if(pretty(r).equals(label)) return(r);
	return(label.toLowerCase());
    }

    /* The role settings window */

    private RoleSettings settings = null;

    private void opensettings(Areas.Area a) {
	if(settings != null) {
	    boolean same = (settings.a.id == a.id);
	    closesettings();
	    if(same)
		return;	/* The gear again: closes it. */
	}
	settings = Fit.place(parent.add(new RoleSettings(a), this.c.add(this.sz.x + UI.scale(4), 0)));
	settings.raise();
    }

    private void closesettings() {
	if(settings != null) {
	    if((popup != null) && (popup.parent == settings))
		popup = null;
	    FallPreview.hide(settings.a);
	    Construction.hide(settings.a);
	    settings.reqdestroy();
	    settings = null;
	}
    }

    /*
     * The selected area's role settings, a section per role that has any.
     * Closed when another area is selected.
     */
    private class RoleSettings extends Window {
	final Areas.Area a;
	final int CW = UI.scale(340), LX = UI.scale(96);
	private Scrollport sp = null;

	RoleSettings(Areas.Area a) {
	    super(Coord.z, "Role settings: " + a.name, true);
	    this.a = a;
	    resize(Coord.of(CW + UI.scale(16), UI.scale(380)));
	    fill();
	}

	void fill() {
	    if(sp != null) {
		if((popup != null) && (popup.parent == this))
		    closepopup();
		sp.destroy();
	    }
	    sp = add(new Scrollport(Coord.of(CW + UI.scale(12), UI.scale(380))), Coord.z);
	    Widget p = sp.cont;
	    int y = 0;
	    int cw = sp.cont.sz.x - UI.scale(4);
	    boolean any = false;
	    boolean cropdone = false;
	    for(String s : new ArrayList<>(a.specs)) {
		String r = rolename(s);
		int y0 = y;
		if(r.equals("crop") || r.equals("seed")) {
		    if(cropdone)
			continue;
		    cropdone = true;
		    y = head(p, (hasrole(a, "crop") && hasrole(a, "seed")) ? "Crop and Seed" : pretty(r), y);
		    p.add(new Label("Crop:"), 0, y + UI.scale(3));
		    /* A drop-down of the crops the bots know. */
		    final String UNSET = "(not set)";
		    Crops.Crop cc = Crops.find(Areas.croptype(a.specs));
		    String cur = (cc != null) ? cc.title : Areas.croptype(a.specs).isEmpty() ? UNSET : Areas.croptype(a.specs);
		    Button cb = p.add(new Button(cw - LX, cur, (Runnable)null), LX, y - UI.scale(2));
		    cb.action(() -> {
			    List<String> names = new ArrayList<>(Collections.singletonList(UNSET));
			    for(Crops.Crop c : Crops.all)
				names.add(c.title);
			    names.addAll(Crops.TRELLIS);
			    menuunder(this, cb, cb.sz.x, names, null, n -> {
				    setcroptype(a, n.equals(UNSET) ? "" : n);
				    cb.change(n);
				});
			});
		    cb.settip("Which crop the Crop and Seed roles are for, e.g. Carrot");
		    y += UI.scale(30);
		    if(hasrole(a, "crop")) {
			y = seedsfrom(p, cw, y);
			CheckBox sw = new CheckBox("Swill field");
			sw.a = FieldLinks.swill(a);
			sw.changed(on -> {
				List<String> nsp = FieldLinks.withswill(a.specs, on);
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    });
			p.add(sw, 0, y);
			y = troughfor(p, cw, y + UI.scale(30)) - UI.scale(30);
			sw.settip("A field grown for swill: what its seed area doesn't keep, and its produce and other harvest, go to swill (the Dumping zone below every Swill area's Min q) instead of Storage areas. It never takes excess quality seeds");
			y += UI.scale(30);
			CheckBox hv = new CheckBox("Beehives here");
			hv.a = FieldLinks.hives(a);
			hv.changed(on -> {
				List<String> nsp = FieldLinks.withhives(a.specs, on);
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    });
			p.add(hv, 0, y);
			hv.settip("Beehives stand in or right beside this field: the Collect honey job comes here and takes the honey of every hive that has some");
			y += UI.scale(30);
		    }
		} else if(r.equals(Areas.STORAGE)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Storage kind:"), 0, y + UI.scale(3));
		    Button kb = p.add(new Button(cw - LX, Areas.storagekind(a), (Runnable)null), LX, y - UI.scale(2));
		    kb.action(() -> menuunder(this, kb, kb.sz.x, Areas.KINDS,
					      Areas.KINDTIPS,
					      k -> setkind(a, k)));
		    kb.settip("Which kind of storage this Storage area uses (bots use only that kind here)");
		    y += UI.scale(30);
		    if(Areas.KCONTAINERS.equals(Areas.storagekind(a))) {
			p.add(new Label("Fill %:"), 0, y + UI.scale(3));
			int k = Areas.storefill(a);
			p.add(new TextEntry(UI.scale(60), (k > 0) ? Integer.toString(k) : "") {
				protected void changed() {
				    super.changed();
				    String v = text().trim().replaceAll("[^0-9]", "");
				    List<String> nsp = Areas.withstorefill(a.specs, v.isEmpty() ? 0 : Math.min(100, Integer.parseInt(v)));
				    a.specs.clear();
				    a.specs.addAll(nsp);
				    touch();
				}
			    }, LX, y).settip("How full Manage inventory keeps this area's containers, in percent of all their squares: over it, the lowest quality of the Put items goes out (to swill, the Dumping zone or Overflow) until it is at or just below. Empty: no fill limit");
			y += UI.scale(30);
		    } else if(Areas.KHOUSE.equals(Areas.storagekind(a))) {
			/* The house's shares at a glance, and a way to have it walked through again. */
			int sum = Areas.shares(a.put, null), nfl = areas.floors(a).size();
			Label sl = p.add(new Label("Shares: " + sum + "% set, " + Math.max(0, 100 - sum) + "% free room"), 0, y + UI.scale(3));
			sl.settip("Draw this area outside, around the house. Every container on every floor and in the cellar belongs to it. Click a Put item to set its share: a percentage of all the house's container squares. Manage inventory takes the lowest quality of an item out when it is over its share; what the shares leave over stays free for new harvest");
			y += UI.scale(24);
			p.add(new Label((nfl > 0) ? ("Floors found: " + nfl) : "Floors: found the first time a bot comes here"), 0, y + UI.scale(3));
			if(nfl > 0) {
			    Button wb = p.add(new Button(UI.scale(110), "Walk through again", () -> {
					areas.clearfloors(a);
					rebuild();
			    }), cw - UI.scale(110), y - UI.scale(2));
			    wb.settip("Forget the floors found: the next job that stores, takes or manages here walks through the house again (after a floor or a cellar was added)");
			}
			y += UI.scale(30);
		    } else if(Areas.KLIFT.equals(Areas.storagekind(a))) {
			/* Which liftable objects are kept here: one tick box per kind the bots know. */
			p.add(new Label("Objects kept here:"), 0, y + UI.scale(3));
			y += UI.scale(22);
			for(Liftables.Kind lk : Liftables.KINDS) {
			    CheckBox cb = new CheckBox(lk.label);
			    cb.a = Liftables.kinds(a).contains(lk.key);
			    cb.changed(on -> {
				    List<String> ks = Liftables.kinds(a);
				    ks.remove(lk.key);
				    if(on)
					ks.add(lk.key);
				    List<String> nsp = Liftables.withkinds(a.specs, ks);
				    a.specs.clear();
				    a.specs.addAll(nsp);
				    touch();
				});
			    cb.settip(lk.tip);
			    p.add(cb, 0, y);
			    y += UI.scale(22);
			}
			y += UI.scale(8);
		    } else if(Areas.KLIQ.equals(Areas.storagekind(a))) {
			p.add(new Label("Holds:"), 0, y + UI.scale(3));
			String none = "(not set)";
			Button lb = p.add(new Button(cw - LX, Areas.liquid(a).isEmpty() ? none : Areas.liquid(a), (Runnable)null), LX, y - UI.scale(2));
			lb.action(() -> {
				List<String> opts = new ArrayList<>();
				opts.add(none);
				opts.addAll(areas.liquidnames());
				menuunder(this, lb, lb.sz.x, opts, null, k -> {
					List<String> nsp = Areas.withliquid(a.specs, k.equals(none) ? "" : k);
					a.specs.clear();
					a.specs.addAll(nsp);
					areas.save();
					rebuild();
				    });
			    });
			lb.settip("The one liquid or flour this area's barrels and cisterns hold. Bots trust it. The list grows with what the Learn recipes job reads from barrels");
			y += UI.scale(30);
		    } else if(Areas.KBARRELS.equals(Areas.storagekind(a))) {
			CheckBox fb = new CheckBox("Feeds the mill");
			fb.a = Mill.feed(a);
			fb.changed(on -> {
				List<String> nsp = Mill.withfeed(a.specs, on);
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    });
			fb.settip("A queue of wheat, barley or millet seed for the Flour mill job (the Put item says which). Surplus seed is poured in while there is room; quality seed runs never store here");
			p.add(fb, 0, y);
			y += UI.scale(30);
		    }
		} else if(r.equals(Mill.GRANARY)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Barrels of flour to hold (" + Mill.TOTAL + " in all):"), 0, y + UI.scale(3));
		    y += UI.scale(24);
		    for(Mill.Grain mg : Mill.GRAINS) {
			p.add(new Label(mg.flour + ":"), 0, y + UI.scale(3));
			int k = Mill.amount(a, mg);
			p.add(new TextEntry(UI.scale(60), (k > 0) ? Integer.toString(k) : "") {
				protected void changed() {
				    super.changed();
				    String v = text().trim().replaceAll("[^0-9]", "");
				    int want = v.isEmpty() ? 0 : Integer.parseInt(v.substring(0, Math.min(v.length(), 3)));
				    List<String> nsp = Mill.withamount(a, mg, want);
				    a.specs.clear();
				    a.specs.addAll(nsp);
				    if(Mill.amount(a, mg) < want)
					ui.error("A granary holds " + Mill.TOTAL + " barrels in all: " + mg.flour + " is set to " + Mill.amount(a, mg) + ".");
				    touch();
				}
			    }, LX, y).settip("How many barrels (100 kg each) of " + mg.flour + " the Flour mill job keeps in this granary. It grinds only the seed that is missing, 50 seeds at a time. Empty: none is made");
			y += UI.scale(30);
		    }
		} else if(r.equals(Areas.MILK)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Milk:"), 0, y + UI.scale(3));
		    String cur = Areas.milkkind(a.specs);
		    Button mb = p.add(new Button(cw - LX, cur.isEmpty() ? "Any kind" : cur, (Runnable)null), LX, y - UI.scale(2));
		    List<String> kinds = new ArrayList<>(Collections.singletonList("Any kind"));
		    kinds.addAll(GameFacts.list("milk.kinds"));
		    List<String> tips = new ArrayList<>(Collections.singletonList("Any milk; kinds poured together become plain Milk"));
		    for(String k : GameFacts.list("milk.kinds"))
			tips.add("Only " + k);
		    mb.action(() -> menuunder(this, mb, mb.sz.x, kinds, tips, k -> setmilkkind(a, k.equals("Any kind") ? "" : k)));
		    mb.settip("Which milk this Milk source holds; the herd bot pours each kind only where it belongs");
		    y += UI.scale(30);
		} else if(r.equals(Trees.FARM)) {
		    y = head(p, pretty(r), y);
		    y = treefarm(p, cw, y);
		} else if(r.equals(Trees.CLEARING)) {
		    y = head(p, pretty(r), y);
		    String[] side = {Trees.clearing(a).from};
		    p.add(new Label("Felled from:"), 0, y + UI.scale(3));
		    Button sb = p.add(new Button(UI.scale(40), side[0].toUpperCase(), (Runnable)null), LX, y - UI.scale(2));
		    sb.action(() -> {
			    side[0] = Trees.SIDES.get((Trees.SIDES.indexOf(side[0]) + 1) % 4);
			    sb.change(side[0].toUpperCase());
			    List<String> nsp = Trees.withdetail(a.specs, Trees.CLEARING, side[0]);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    touch();
			});
		    sb.settip("The side each tree is felled from (click to turn: N, E, S, W). It falls the other way. Tried first; another side is used when its landing line is blocked");
		    y += UI.scale(30);
		} else if(r.equals(Trees.COMPOST)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Worms:"), 0, y + UI.scale(3));
		    int k = Trees.wormkeep(a);
		    p.add(new TextEntry(UI.scale(60), (k < 0) ? "" : Integer.toString(k)) {
			    protected void changed() {
				super.changed();
				String v = text().trim().replaceAll("[^0-9]", "");
				int link = Swill.linkid(a, Swill.COMPOST);
				List<String> nsp = Trees.withdetail(a.specs, Trees.COMPOST, (link > 0) ? (v + "," + link) : v);
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    }
			}, LX, y).settip("Earthworms left in each compost bin; the tree farm takes out the rest. Empty: worms are left alone");
		    y += UI.scale(30);
		    y = swillfrom(p, cw, Swill.COMPOST, y);
		} else if(Trees.WOODROLES.contains(r)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Wood:"), 0, y + UI.scale(3));
		    String cur = Trees.wood(a, r);
		    Button wb = p.add(new Button(cw - LX, cur.isEmpty() ? ANYWOOD : cur, (Runnable)null), LX, y - UI.scale(2));
		    wb.action(() -> kindmenu(wb, true, k -> {
				List<String> nsp = Trees.withdetail(a.specs, r, k.equals(ANYWOOD) ? "" : k);
				a.specs.clear();
				a.specs.addAll(nsp);
				wb.change(k);
				touch();
			    }));
		    wb.settip("Which wood's logs this area is for, or any. The list holds the kinds the client has seen in the game");
		    y += UI.scale(30);
		} else if(r.equals(Swill.ROLE)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Min q:"), 0, y + UI.scale(3));
		    int k = Swill.cutoff(a);
		    p.add(new TextEntry(UI.scale(60), (k > 0) ? Integer.toString(k) : "") {
			    protected void changed() {
				super.changed();
				String v = text().trim().replaceAll("[^0-9]", "");
				List<String> nsp = Swill.withcutoff(a.specs, v.isEmpty() ? 0 : Integer.parseInt(v));
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    }
			}, LX, y).settip("Lowest quality poured into this Swill area. Swill-list items go to the Swill area with the highest Min q they meet, and are dumped below every one. Empty: any quality");
		    y += UI.scale(30);
		} else if(r.equals(Swill.CONSUMER)) {
		    y = head(p, pretty(r), y);
		    y = swillfrom(p, cw, Swill.CONSUMER, y);
		    /* Chicken coops here without the Chicken coops role: what each one is for (Poultry job). */
		    if(!a.has(Coops.ROLE, null))
			y = coopbtn(p, cw, y);
		} else if(r.equals(Coops.ROLE)) {
		    y = head(p, pretty(r), y);
		    y = coopbtn(p, cw, y);
		} else if(r.equals(Pottery.FUEL)) {
		    y = head(p, pretty(r), y);
		    y = fueltype(p, cw, y);
		} else if(r.equals(Pottery.GARDEN)) {
		    y = head(p, pretty(r), y);
		    y = garden(p, cw, y);
		} else if(r.equals(Swill.FTROUGH)) {
		    y = head(p, pretty(r), y);
		    y = swillfrom(p, cw, Swill.FTROUGH, y);
		} else if(r.equals(Landscape.ROLE)) {
		    y = head(p, pretty(r), y);
		    y = heightref(p, cw, y);
		} else if(r.equals(Paving.ROLE)) {
		    y = head(p, pretty(r), y);
		    y = stonebtn(p, cw, y, Paving.ROLE);
		} else if(r.equals(STONEDIG)) {
		    y = head(p, pretty(r), y);
		    y = stonebtn(p, cw, y, STONEDIG);
		} else if(r.equals(Construction.ROLE)) {
		    y = head(p, pretty(r), y);
		    y = construction(p, cw, y);
		} else if(r.equals("dump")) {
		    y = head(p, pretty(r), y);
		    CheckBox sb = new CheckBox("For soil from landscaping");
		    sb.a = Landscape.soildump(a);
		    sb.changed(on -> {
			    List<String> nsp = Landscape.withsoildump(a.specs, on);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    touch();
			});
		    p.add(sb, 0, y);
		    sb.settip("The landscaping job drops the soil it has left over here, once no low ground is left to fill");
		    y += UI.scale(30);
		} else if(r.equals(Bed.ROLE)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Characters:"), 0, y + UI.scale(3));
		    p.add(new TextEntry(cw - LX, String.join(", ", Bed.chars(a))) {
			    protected void changed() {
				super.changed();
				List<String> nsp = Bed.withchars(a.specs, text());
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    }
			}, LX, y).settip("The characters whose bed this is, separated by commas, e.g. Mario, Luigi. They sleep here first. Empty: a shared bed, used by any character that has none of its own");
		    y += UI.scale(30);
		} else if(r.equals(Areas.QSEEDS)) {
		    y = head(p, pretty(r), y);
		    p.add(new Label("Fill %:"), 0, y + UI.scale(3));
		    int k = FieldLinks.qpct(a);
		    p.add(new TextEntry(UI.scale(60), (k == FieldLinks.QPCT) ? "" : Integer.toString(k)) {
			    protected void changed() {
				super.changed();
				String v = text().trim().replaceAll("[^0-9]", "");
				List<String> nsp = FieldLinks.withqpct(a.specs, v.isEmpty() ? 0 : Math.min(100, Integer.parseInt(v)));
				a.specs.clear();
				a.specs.addAll(nsp);
				touch();
			    }
			}, LX, y).settip("How full Manage inventory keeps this area's chests, in percent of their squares; the lowest quality goes first. Empty: " + FieldLinks.QPCT);
		    y += UI.scale(30);
		}
		any |= (y != y0);
	    }
	    if(OpenSide.applies(a)) {
		y = head(p, "Placing", y);
		String[] side = {OpenSide.get(a)};
		p.add(new Label("Open side:"), 0, y + UI.scale(3));
		Button ob = p.add(new Button(UI.scale(40), side[0].isEmpty() ? "-" : side[0].toUpperCase(), (Runnable)null), LX, y - UI.scale(2));
		ob.action(() -> {
			/* Turns through none, N, E, S, W. */
			int i = OpenSide.SIDES.indexOf(side[0]);
			side[0] = (i == 3) ? "" : OpenSide.SIDES.get(i + 1);
			ob.change(side[0].isEmpty() ? "-" : side[0].toUpperCase());
			List<String> nsp = OpenSide.with(a.specs, side[0]);
			a.specs.clear();
			a.specs.addAll(nsp);
			touch();
		    });
		ob.settip("The edge things are brought in from (click to turn: -, N, E, S, W). New piles and logs fill the area from the far side toward it, placed from it, logs lying across. -: the side the character comes in from");
		y += UI.scale(30);
		any = true;
	    }
	    {
		/* Every area: where routes into it end (Arrival). */
		y = head(p, "Arrival", y);
		int arr = Arrival.node(a);
		boolean has = (arr >= 0) && (mgr.graph.node(arr) != null);
		Label st = p.add(new Label(!has ? "Waypoint: not set (the nearest one is used)" : Arrival.hand(a) ? "Waypoint: set by hand" : "Waypoint: from the yellow line"), 0, y + UI.scale(3));
		y += UI.scale(22);
		Button sw = p.add(new Button(UI.scale(110), "Set waypoint", (Runnable)null), 0, y);
		Label err = p.add(new Label(""), 0, y + UI.scale(30));
		err.setcolor(new java.awt.Color(230, 90, 70));
		Runnable check = () -> err.settext((Arrival.node(a) >= 0) && !Arrival.connected(mgr, a) ? "Not connected to the routes: set it from another spot or record a route to it" : "");
		check.run();
		sw.action(() -> {
			int joined;
			try {
			    joined = Arrival.sethere(mgr, a);
			} catch(Loading l) {
			    err.settext("The character's place isn't known yet; try again");
			    return;
			}
			st.settext("Waypoint: set by hand");
			check.run();
			if(joined > 0)
			    ui.msg("Arrival waypoint for " + a.name + " set where you stand", java.awt.Color.WHITE, null);
		    });
		sw.settip("Makes a waypoint where your character stands and makes it where every route into this area ends");
		y += UI.scale(52);
		any = true;
	    }
	    if(!any)
		hint(p, "None of this area's roles has settings.", 0, y);
	    sp.cont.update();
	}

	private int coopbtn(Widget p, int cw, int y) {
	    int nc = Coops.of(a).size();
	    Button cb = p.add(new Button(cw, "Set coop types..." + ((nc > 0) ? (" (" + nc + " set)") : ""), false), 0, y);
	    cb.action(() -> Coops.TypeWindow.open(this, mgr, a));
	    cb.settip("For the Chickens and ducks job: say which chicken coops in this area are Egg laying, Breeding or Growing coops. Pick a type, then Shift+left-click each coop. Set once; scheduled runs use it. Coops with no type are left alone by that job");
	    y += UI.scale(30);
	    CheckBox sc = new CheckBox("Show coop types on the map");
	    sc.a = Coops.show;
	    sc.changed(on -> Coops.setshow(on));
	    p.add(sc, 0, y);
	    sc.settip("Two small pictures over every chicken coop in sight: the bird it is set for (a hen or a duck), then what the coop is for: an egg for Egg laying, the male for Breeding, a chick or duckling for Growing. Coops with no type say Not set. Also shown while Set coop types is open");
	    return(y + UI.scale(30));
	}

	private int head(Widget p, String title, int y) {
	    if(y > 0)
		y += UI.scale(6);
	    p.add(new Img(headf.render(title).tex()), 0, y);
	    return(y + UI.scale(26));
	}

	/*
	 * A Construction area: the building, the empty tiles between two of them each way, the offsets
	 * from the area's east and south sides, and the way they face. The planned buildings are drawn
	 * on the map while these settings are open.
	 */
	private int construction(Widget p, int cw, int y) {
	    Construction.Plan f = Construction.plan(a);
	    String[] build = {f.build};
	    int[] ang = {f.ang};
	    String[] labels = {"Gap east-west:", "Gap north-south:", "Offset from east:", "Offset from south:"};
	    String conv = String.format(". In the game's placement units: 1 tile = %s units (half a tile = %s); decimals are allowed", Construction.num(Construction.UNITS), Construction.num(Construction.UNITS / 2));
	    String[] tips = {"Space between two buildings in a row, edge to edge" + conv, "Space between two rows, edge to edge" + conv,
			     "Space between the area's east side and the first building" + conv, "Space between the area's south side and the first row" + conv};
	    double[] vals = {f.gew, f.gns, f.oe, f.os};
	    TextEntry[] te = new TextEntry[4];
	    int[] qo = {f.qorder};
	    TextEntry[] qe = new TextEntry[2];
	    Runnable save = () -> {
		double[] qr = {Double.NaN, Double.NaN};
		for(int i = 0; i < 2; i++) {
		    try {
			if((qe[i] != null) && !qe[i].text().trim().isEmpty())
			    qr[i] = Double.parseDouble(qe[i].text().trim());
		    } catch(RuntimeException e) {
		    }
		}
		double[] n = new double[4];
		for(int i = 0; i < 4; i++) {
		    try {
			n[i] = Double.parseDouble(te[i].text().trim());
		    } catch(RuntimeException e) {
		    }
		}
		Construction.Plan nf = new Construction.Plan(build[0], n[0], n[1], n[2], n[3], ang[0], qo[0], qr[0], qr[1]);
		List<String> nsp = Trees.withdetail(a.specs, Construction.ROLE, nf.detail());
		a.specs.clear();
		a.specs.addAll(nsp);
		touch();
		Construction.refresh();
	    };
	    Construction.Kind k0 = Construction.known(f.build);
	    p.add(new Label("Building:"), 0, y + UI.scale(3));
	    Button bb = p.add(new Button(cw - LX, f.build.isEmpty() ? "(choose)" : ((k0 != null) ? k0.title : f.build), (Runnable)null), LX, y - UI.scale(2));
	    bb.action(() -> {
		    List<String[]> all = Construction.menu(mgr.gui);
		    if(all.isEmpty()) {
			ui.msg("The build menu isn't loaded yet: open it once (Build) and try again.");
			return;
		    }
		    List<String> titles = new ArrayList<>();
		    for(String[] e : all)
			titles.add(e[1]);
		    menuunder(this, bb, Math.max(bb.sz.x, UI.scale(160)), titles, null, t -> {
			    for(String[] e : all) {
				if(!e[1].equals(t))
				    continue;
				build[0] = e[0];
				bb.change(e[1]);
				save.run();
				/* Its footprint, read off the game's own placement ghost the first time. */
				if(Construction.known(e[0]) == null) {
				    if(mgr.running())
					ui.msg("A bot is running: the building's size is learned the next time you choose it here.");
				    else
					Construction.learn(mgr.gui, e[0], e[1], k -> {
						if(k == null)
						    mgr.gui.ui.msg("Couldn't read the size of " + e[1] + " from the game; it is planned as one tile.");
						Construction.refresh();
					    });
				}
				break;
			    }
			});
		});
	    bb.settip("What is built here: every building in your build menu. The first time one is chosen its placement ghost flashes up while its size is read");
	    y += UI.scale(30);
	    for(int i = 0; i < 4; i++) {
		p.add(new Label(labels[i]), 0, y + UI.scale(3));
		te[i] = p.add(new TextEntry(UI.scale(50), Construction.num(vals[i])) {
			protected void changed() {super.changed(); save.run();}
		    }, LX + UI.scale(20), y);
		te[i].settip(tips[i]);
		p.add(new Label("units"), LX + UI.scale(76), y + UI.scale(3)).settip("1 tile = " + Construction.num(Construction.UNITS) + " units");
		y += UI.scale(30);
	    }
	    p.add(new Label("Facing:"), 0, y + UI.scale(3));
	    Button fb = p.add(new Button(UI.scale(80), f.facing(), (Runnable)null), LX, y - UI.scale(2));
	    fb.action(() -> {
		    ang[0] = (ang[0] + 90) % 360;
		    fb.change(Construction.FACING[ang[0] / 90]);
		    save.run();
		});
	    fb.settip("The way every building here faces (click to turn a quarter). The arrows on the map show it");
	    y += UI.scale(30);
	    p.add(new Label("Material quality:"), 0, y + UI.scale(3));
	    Button qb = p.add(new Button(UI.scale(80), f.quality(), (Runnable)null), LX + UI.scale(20), y - UI.scale(2));
	    qb.action(() -> {
		    qo[0] = (qo[0] >= 1) ? -1 : (qo[0] + 1);
		    qb.change(Construction.Plan.QUALITY[qo[0] + 1]);
		    save.run();
		});
	    qb.settip("Which materials the buildings here get (click to change). Lowest: the lowest quality first, e.g. for houses. Highest: the best first, e.g. for an oven. Any: the nearest storage. In chests the items' own quality is read; for stockpiles the Storage areas' quality ranges are trusted: Lowest goes to the area with the lowest range first and only moves up when it runs out");
	    y += UI.scale(30);
	    String[] ql = {"Min quality:", "Max quality:"};
	    double[] qv = {f.qmin, f.qmax};
	    for(int i = 0; i < 2; i++) {
		p.add(new Label(ql[i]), 0, y + UI.scale(3));
		qe[i] = p.add(new TextEntry(UI.scale(50), Double.isNaN(qv[i]) ? "" : Construction.num(qv[i])) {
			protected void changed() {super.changed(); save.run();}
		    }, LX + UI.scale(20), y);
		qe[i].settip("Only material of this quality or " + ((i == 0) ? "better" : "lower") + " is used: items in chests are checked one by one, and Storage areas whose quality range lies outside it are not visited. Empty: no limit");
		y += UI.scale(30);
	    }
	    p.add(new Label("Gaps and offsets are in units: 1 tile = " + Construction.num(Construction.UNITS) + " units."), 0, y);
	    y += UI.scale(18);
	    p.add(new Label("The outlines on the map are the buildings the Construct job will place."), 0, y);
	    y += UI.scale(22);
	    Construction.show(a);
	    return(y);
	}

	/* A Fuel area: which fuel its stockpiles hold. */
	private int fueltype(Widget p, int cw, int y) {
	    Pottery.Fuel f = Pottery.fuelof(a);
	    p.add(new Label("Fuel type:"), 0, y + UI.scale(3));
	    Button fb = p.add(new Button(cw - LX, f.label, (Runnable)null), LX, y - UI.scale(2));
	    fb.action(() -> {
		    List<String> names = new ArrayList<>();
		    for(Pottery.Fuel x : Pottery.FUELS)
			names.add(x.label);
		    menuunder(this, fb, Math.max(fb.sz.x, UI.scale(140)), names, null, t -> {
			    Pottery.Fuel nf = Pottery.fuel(t);
			    if(nf == null)
				return;
			    List<String> nsp = Trees.withdetail(a.specs, Pottery.FUEL, nf.key);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    touch();
			    fb.change(nf.label);
			});
		});
	    fb.settip("The fuel the stockpiles in this area hold. Kilns are fed from the nearest Fuel area. Branches are the tested one: 23 fill a kiln for one firing of garden pots");
	    y += UI.scale(30);
	    p.add(new Label("For bots to store this fuel here, also give the area the"), 0, y);
	    y += UI.scale(16);
	    p.add(new Label("Storage role (stockpiles) with the fuel on its Put list."), 0, y);
	    return(y + UI.scale(22));
	}

	/*
	 * A Garden area: the plant grown in its pots, and the grid the pots stand on (gaps between pots,
	 * offsets from the area's east and south sides). The spots are drawn on the map while these
	 * settings are open. Pots are ordered here.
	 */
	private int garden(Widget p, int cw, int y) {
	    Construction.Plan f = Pottery.plan(a);
	    String[] plant = {Pottery.plantof(a)};
	    String[] labels = {"Gap east-west:", "Gap north-south:", "Offset from east:", "Offset from south:"};
	    String conv = String.format(". In the game's placement units: 1 tile = %s units (half a tile = %s); decimals are allowed", Construction.num(Construction.UNITS), Construction.num(Construction.UNITS / 2));
	    String[] tips = {"Space between two pots in a row, edge to edge" + conv, "Space between two rows, edge to edge" + conv,
			     "Space between the area's east side and the first pot" + conv, "Space between the area's south side and the first row" + conv};
	    double[] vals = {f.gew, f.gns, f.oe, f.os};
	    TextEntry[] te = new TextEntry[4];
	    Runnable save = () -> {
		double[] n = new double[4];
		for(int i = 0; i < 4; i++) {
		    try {
			n[i] = Double.parseDouble(te[i].text().trim());
		    } catch(RuntimeException e) {
		    }
		}
		List<String> nsp = Trees.withdetail(a.specs, Pottery.GARDEN, Pottery.gardendetail(plant[0], n[0], n[1], n[2], n[3]));
		a.specs.clear();
		a.specs.addAll(nsp);
		touch();
		Construction.refresh();
	    };
	    final String UNSET = "(not set)";
	    p.add(new Label("Plant:"), 0, y + UI.scale(3));
	    Button pb = p.add(new Button(cw - LX, plant[0].isEmpty() ? UNSET : Pottery.plantname(plant[0]), (Runnable)null), LX, y - UI.scale(2));
	    pb.action(() -> {
		    List<String> names = new ArrayList<>(Collections.singletonList(UNSET));
		    for(String[] x : Pottery.PLANTS)
			names.add(x[1]);
		    menuunder(this, pb, Math.max(pb.sz.x, UI.scale(160)), names, null, t -> {
			    plant[0] = "";
			    for(String[] x : Pottery.PLANTS) {
				if(x[1].equals(t))
				    plant[0] = x[0];
			    }
			    pb.change(plant[0].isEmpty() ? UNSET : Pottery.plantname(plant[0]));
			    save.run();
			});
		});
	    pb.settip("The one plant grown in this area's pots, like a field's crop. The gardening job reads it; the Garden pots job only brings the pots");
	    y += UI.scale(30);
	    for(int i = 0; i < 4; i++) {
		p.add(new Label(labels[i]), 0, y + UI.scale(3));
		te[i] = p.add(new TextEntry(UI.scale(50), Construction.num(vals[i])) {
			protected void changed() {super.changed(); save.run();}
		    }, LX + UI.scale(20), y);
		te[i].settip(tips[i]);
		p.add(new Label("units"), LX + UI.scale(76), y + UI.scale(3)).settip("1 tile = " + Construction.num(Construction.UNITS) + " units");
		y += UI.scale(30);
	    }
	    p.add(new Label("Gaps and offsets are in units: 1 tile = " + Construction.num(Construction.UNITS) + " units."), 0, y);
	    y += UI.scale(18);
	    p.add(new Label("The squares on the map are where pots will stand."), 0, y);
	    y += UI.scale(26);
	    /* The order: so many pots made and brought here. */
	    p.add(new Label("Produce"), 0, y + UI.scale(3));
	    TextEntry ne = p.add(new TextEntry(UI.scale(40), ""), UI.scale(52), y);
	    p.add(new Label("garden pots"), UI.scale(98), y + UI.scale(3));
	    Button ob = p.add(new Button(UI.scale(60), "Order", false), UI.scale(170), y - UI.scale(2));
	    y += UI.scale(28);
	    int owed0 = Pottery.owed(a);
	    Label ol = p.add(new Label((owed0 > 0) ? (owed0 + " ordered pots still to come here.") : ""), 0, y);
	    ob.action(() -> {
		    int n;
		    try {
			n = Integer.parseInt(ne.text().trim());
		    } catch(NumberFormatException e) {
			n = 0;
		    }
		    if(n <= 0) {
			ui.msg("Type how many garden pots to produce first.");
			return;
		    }
		    try {
			Paving.requestorder(Pottery.ORDER, n, "Garden pots for " + a.name);
		    } catch(RuntimeException e) {
			ui.msg("Couldn't write the order: " + e.getMessage());
			return;
		    }
		    Pottery.setowed(a, Pottery.owed(a) + n);
		    touch();
		    ne.settext("");
		    ol.settext(Pottery.owed(a) + " ordered pots still to come here.");
		    ui.msg("Order for " + n + " garden pots sent to the Scheduler (Orders tab). It needs an order script for Garden pots with the job: pots");
		});
	    ob.settip("Places an order with the Scheduler for this many garden pots. The Garden pots job first brings the finished pots that are in the kilns, makes what is still missing and comes back by itself after each firing until the order is filled. Pots ordered here are brought to this area first");
	    ne.settip("How many garden pots to make and bring to this area");
	    y += UI.scale(22);
	    Construction.show(a);
	    return(y);
	}

	/* A Tree farm: its kind of tree, the empty tiles between trees each way and the side trees are felled from. */
	private int treefarm(Widget p, int cw, int y) {
	    Trees.Farm f = Trees.farm(a);
	    TextEntry[] te = new TextEntry[3];
	    String[] side = {f.from};
	    String[] kind = {f.kind};
	    String[] logs = {f.logs};
	    Runnable save = () -> {
		int ew = 1, ns = 1;
		try {
		    ew = Integer.parseInt(te[1].text().trim());
		} catch(NumberFormatException e) {
		}
		try {
		    ns = Integer.parseInt(te[2].text().trim());
		} catch(NumberFormatException e) {
		}
		Trees.Farm nf = new Trees.Farm(kind[0], ew, ns, side[0], logs[0]);
		List<String> nsp = Trees.withdetail(a.specs, Trees.FARM, nf.detail());
		a.specs.clear();
		a.specs.addAll(nsp);
		touch();
	    };
	    p.add(new Label("Tree:"), 0, y + UI.scale(3));
	    Button kb = p.add(new Button(cw - LX, f.kind.isEmpty() ? "(choose)" : f.kind, (Runnable)null), LX, y - UI.scale(2));
	    kb.action(() -> kindmenu(kb, false, k -> {kind[0] = k; kb.change(k); save.run();}));
	    kb.settip("The kind of tree or bush grown here. The list holds the kinds the client has seen in the game");
	    y += UI.scale(30);
	    p.add(new Label("Gap east-west:"), 0, y + UI.scale(3));
	    te[1] = p.add(new TextEntry(UI.scale(40), Integer.toString(f.ew)) {
		    protected void changed() {super.changed(); save.run();}
		}, LX, y);
	    te[1].settip("Empty tiles between two trees in a row (at least 1 when felling from the east or west)");
	    y += UI.scale(30);
	    p.add(new Label("Gap north-south:"), 0, y + UI.scale(3));
	    te[2] = p.add(new TextEntry(UI.scale(40), Integer.toString(f.ns)) {
		    protected void changed() {super.changed(); save.run();}
		}, LX, y);
	    te[2].settip("Empty tiles between two rows (at least 1 when felling from the north or south)");
	    y += UI.scale(30);
	    p.add(new Label("Felled from:"), 0, y + UI.scale(3));
	    Button sb = p.add(new Button(UI.scale(40), side[0].toUpperCase(), (Runnable)null), LX, y - UI.scale(2));
	    sb.action(() -> {
		    side[0] = Trees.SIDES.get((Trees.SIDES.indexOf(side[0]) + 1) % 4);
		    sb.change(side[0].toUpperCase());
		    save.run();
		});
	    sb.settip("The side each tree is felled from (click to turn: N, E, S, W). It falls the other way. A side with a clear landing line is tried first, this one first; else this side over the farm's own trees");
	    y += UI.scale(30);
	    p.add(new Label("Logs:"), 0, y + UI.scale(3));
	    Button lb = p.add(new Button(cw - LX, f.logsname(), (Runnable)null), LX, y - UI.scale(2));
	    lb.action(() -> {
		    logs[0] = Trees.LOGMODES.get((Trees.LOGMODES.indexOf(logs[0]) + 1) % Trees.LOGMODES.size());
		    lb.change(Trees.LOGNAMES[Trees.LOGMODES.indexOf(logs[0])]);
		    save.run();
		});
	    lb.settip("What happens to a felled tree's logs (click to change). Store, else drop: stacked in a Logs area while one has room, else sawn into boards and dropped. Store (wait for room): a tree is felled only when a Logs area has room. Drop: always sawn into boards and dropped where they lie, the blocks left on the ground");
	    y += UI.scale(30);
	    /* Where each planting spot's tree would lie once felled; gone when these settings close. */
	    Button fb = p.add(new Button(cw - LX, FallPreview.shown(a) ? "Hide fallen logs" : "Show fallen logs", (Runnable)null), LX, y - UI.scale(2));
	    fb.action(() -> {
		    if(FallPreview.shown(a)) {
			FallPreview.hide(a);
			fb.change("Show fallen logs");
		    } else {
			FallPreview.show(a);
			fb.change("Hide fallen logs");
		    }
		});
	    fb.settip("Draws on the map where the logs would land from each planting spot when felled from this side (orange: as seen falling for this kind; grey: a guess until one is felled), inside the strip the bots keep clear. Closing these settings hides it");
	    return(y + UI.scale(30));
	}

	/* A field's "Seeds from" button: a menu of the seed areas, or none. */
	private int seedsfrom(Widget p, int cw, int y) {
	    final String NONE = "(none)";
	    p.add(new Label("Seeds from:"), 0, y + UI.scale(3));
	    Areas.Area cur = FieldLinks.source(areas, a);
	    Button b = p.add(new Button(cw - LX, (cur == null) ? NONE : cur.name, (Runnable)null), LX, y - UI.scale(2));
	    b.action(() -> {
		    List<Areas.Area> sa = new ArrayList<>();
		    for(Areas.Area s : areas.all()) {
			if(FieldLinks.seedarea(s))
			    sa.add(s);
		    }
		    sa.sort((x, z) -> x.name.compareToIgnoreCase(z.name));
		    List<String> names = new ArrayList<>(), tips = new ArrayList<>();
		    for(Areas.Area s : sa) {
			names.add(s.name);
			tips.add(s.has(Areas.QSEEDS, null) ? "Quality seeds: the quality run keeps this field's seeds here" : "Bulk seeds: keeps what this field takes to replant");
		    }
		    names.add(NONE);
		    tips.add("No seed area linked");
		    menuunder(this, b, b.sz.x, names, tips, n -> {
			    int id = 0;
			    for(Areas.Area s : sa) {
				if(s.name.equals(n)) {
				    id = s.id;
				    break;
				}
			    }
			    List<String> nsp = FieldLinks.withsource(a.specs, id);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    b.change(n);
			    touch();
			});
		});
	    b.settip("The seed area this field replants from. A bulk area without a typed keep amount keeps what its fields take (plowed tiles x 5 seeds or 1 produce)");
	    return(y + UI.scale(30));
	}

	/*
	 * The "Stone" button of a Paving or Stone digging area: a menu of the stones known (named under Take,
	 * or seen in stone piles). Stone digging also offers any stone.
	 */
	private int stonebtn(Widget p, int cw, int y, String role) {
	    boolean dig = role.equals(STONEDIG);
	    final String NONE = dig ? "any" : "(choose)";
	    p.add(new Label("Stone:"), 0, y + UI.scale(3));
	    String cur = Paving.stoneof(a, role);
	    Button b = p.add(new Button(cw - LX, cur.isEmpty() ? NONE : cur, (Runnable)null), LX, y - UI.scale(2));
	    b.action(() -> {
		    List<String> names = new ArrayList<>(Paving.stonenames(areas.all())), tips = new ArrayList<>();
		    for(String n : names)
			tips.add(dig ? ("Dig only " + n + " here") : ("Pave this area with " + n));
		    for(String n : Paving.inventoryoffers(mgr.gui, names)) {
			names.add(n);
			tips.add("A stone in your inventory the bots don't know yet: adds it to the stone lists and picks it");
		    }
		    if(!Paving.learnedstones().isEmpty()) {
			names.add(Paving.REMOVE);
			tips.add("Take a stone that was added by mistake out of the stone lists");
		    }
		    if(names.isEmpty() && !dig) {
			mgr.log("No stone known yet: carry one in your inventory and pick it here");
			return;
		    }
		    if(dig) {
			names.add(0, NONE);
			tips.add(0, "Dig any stone here");
		    }
		    menuunder(this, b, b.sz.x, names, tips, pick -> {
			    if(pick.equals(Paving.REMOVE)) {
				List<String> ls = Paving.learnedstones(), lt = new ArrayList<>();
				for(String s : ls)
				    lt.add("Forget " + s + " as a stone");
				menuunder(this, b, b.sz.x, ls, lt, gone -> {
					Paving.forgetstone(gone);
					mgr.log(gone + " taken out of the stone lists");
				    });
				return;
			    }
			    String n = Paving.picked(mgr.gui, pick);
			    List<String> nsp = Trees.withdetail(a.specs, role, n.equals(NONE) ? "" : n);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    b.change(n);
			    touch();
			});
		});
	    b.settip(dig ? "The stone dug here when the digging job names none; a job naming a stone goes to the area set to it"
		     : "The stone this area is paved with. The paving job fetches it from areas naming it under Take, and orders it when there is none");
	    return(y + UI.scale(30));
	}

	/* The "Height reference" button of a Landscaping area: a menu of the Height reference areas. */
	private int heightref(Widget p, int cw, int y) {
	    final String NONE = "(the only one)";
	    p.add(new Label("Level to:"), 0, y + UI.scale(3));
	    Areas.Area cur = (Landscape.refid(a) > 0) ? areas.get(Landscape.refid(a)) : null;
	    Button b = p.add(new Button(cw - LX, (cur == null) ? NONE : cur.name, (Runnable)null), LX, y - UI.scale(2));
	    b.action(() -> {
		    List<Areas.Area> refs = new ArrayList<>();
		    for(Areas.Area s : areas.all()) {
			if(s.has(Landscape.REF, null))
			    refs.add(s);
		    }
		    List<String> names = new ArrayList<>(), tips = new ArrayList<>();
		    for(Areas.Area s : refs) {
			names.add(s.name);
			tips.add("Level to the height of " + s.name);
		    }
		    names.add(NONE);
		    tips.add("The only Height reference area there is (with several, the job stops and asks)");
		    menuunder(this, b, b.sz.x, names, tips, n -> {
			    int id = 0;
			    for(Areas.Area s : refs) {
				if(s.name.equals(n)) {
				    id = s.id;
				    break;
				}
			    }
			    List<String> nsp = Trees.withdetail(a.specs, Landscape.ROLE, (id > 0) ? Integer.toString(id) : "");
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    b.change(n);
			    touch();
			});
		});
	    b.settip("The Height reference area this ground is levelled to");
	    return(y + UI.scale(30));
	}

	/* The "Swill from" button for role: a menu of the Swill areas, or none. */
	/* A field's "Swill trough" button: a menu of the Swill trough areas, or none. */
	private int troughfor(Widget p, int cw, int y) {
	    final String NONE = "(none)";
	    p.add(new Label("Swill trough:"), 0, y + UI.scale(3));
	    Areas.Area cur = FieldLinks.trough(areas, a);
	    Button b = p.add(new Button(cw - LX, (cur == null) ? NONE : cur.name, (Runnable)null), LX, y - UI.scale(2));
	    b.action(() -> {
		    List<Areas.Area> ts = new ArrayList<>();
		    for(Areas.Area s : areas.all()) {
			if(s.has(Swill.FTROUGH, null))
			    ts.add(s);
		    }
		    ts.sort((x, z) -> x.name.compareToIgnoreCase(z.name));
		    List<String> names = new ArrayList<>(), tips = new ArrayList<>();
		    for(Areas.Area s : ts) {
			names.add(s.name);
			tips.add("Pour this field's swill into the troughs in " + s.name);
		    }
		    names.add(NONE);
		    tips.add("Take this field's swill to the Swill area");
		    menuunder(this, b, b.sz.x, names, tips, n -> {
			    int id = 0;
			    for(Areas.Area s : ts) {
				if(s.name.equals(n)) {
				    id = s.id;
				    break;
				}
			    }
			    List<String> nsp = FieldLinks.withtrough(a.specs, id);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    b.change(n);
			    touch();
			});
		});
	    b.settip("Troughs next to this field: the farm bot pours its swill there (fullest first) instead of walking to the Swill area; Manage inventory empties them into the cisterns");
	    return(y + UI.scale(30));
	}

	private int swillfrom(Widget p, int cw, String role, int y) {
	    final String NONE = "(none)";
	    p.add(new Label("Swill from:"), 0, y + UI.scale(3));
	    Areas.Area cur = Swill.source(areas, a, role);
	    Button b = p.add(new Button(cw - LX, (cur == null) ? NONE : cur.name, (Runnable)null), LX, y - UI.scale(2));
	    b.action(() -> {
		    List<Areas.Area> sws = new ArrayList<>();
		    for(Areas.Area s : areas.all()) {
			if(s.has(Swill.ROLE, null))
			    sws.add(s);
		    }
		    List<String> names = new ArrayList<>(), tips = new ArrayList<>();
		    for(Areas.Area s : sws) {
			names.add(s.name);
			int c = Swill.cutoff(s);
			tips.add("Swill from " + s.name + ((c > 0) ? (" (Min q " + c + ")") : ""));
		    }
		    names.add(NONE);
		    tips.add(role.equals(Swill.FTROUGH) ? "The nearest Swill area" : "No Swill area: not fed");
		    menuunder(this, b, b.sz.x, names, tips, n -> {
			    int id = 0;
			    for(Areas.Area s : sws) {
				if(s.name.equals(n)) {
				    id = s.id;
				    break;
				}
			    }
			    List<String> nsp = Swill.withlink(a.specs, role, id);
			    a.specs.clear();
			    a.specs.addAll(nsp);
			    b.change(n);
			    touch();
			});
		});
	    b.settip(role.equals(Swill.FTROUGH) ? "The Swill area whose cisterns Manage inventory empties these troughs into; the farm bot pours here only what that Swill area's Min q takes. None: the nearest Swill area"
		     : "The Swill area the feeding bot takes swill from for this area. None: it isn't fed");
	    return(y + UI.scale(30));
	}

	public void destroy() {
	    FallPreview.hide(a);
	    Construction.hide(a);
	    super.destroy();
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		closesettings();
		return;
	    }
	    if((sender instanceof TextEntry) && (msg == "activate"))
		return;
	    super.wdgmsg(sender, msg, args);
	}
    }

    /* Pop-up menus */

    private Widget popup = null;

    private void closepopup() {
	if((popup != null) && (popup.parent != null)) {
	    popup.destroy();
	    popup = null;
	}
    }

    /* A small menu of choices at c (window coordinates). */
    private static final String ANYWOOD = "Any wood";

    /* The kinds of tree and bush seen in the game, under button b; any: "Any wood" first. */
    private void kindmenu(Button b, boolean any, java.util.function.Consumer<String> pick) {
	List<String> opts = new ArrayList<>();
	if(any)
	    opts.add(ANYWOOD);
	opts.addAll(Trees.kindnames());
	if(opts.isEmpty()) {
	    ui.msg("No tree or bush seen yet: walk near one and it is added to this list.");
	    return;
	}
	menuunder((settings != null) ? settings : this, b, Math.max(b.sz.x, UI.scale(130)), opts, null, pick);
    }

    private void menu(Coord c, int w, List<String> opts, List<String> tips, java.util.function.Consumer<String> pick) {
	menu(this, c, w, opts, tips, pick);
    }

    /* A menu under button b, in window on (b may sit in a scrolled part of it). */
    private void menuunder(Widget on, Button b, int w, List<String> opts, List<String> tips, java.util.function.Consumer<String> pick) {
	Coord c = b.parentpos(on).sub(on.xlate(Coord.z, true)).add(0, b.sz.y);
	menu(on, c, w, opts, tips, pick);
    }

    /* A small menu of choices at c in on's coordinates. */
    private void menu(Widget on, Coord c, int w, List<String> opts, List<String> tips, java.util.function.Consumer<String> pick) {
	closepopup();
	int bh = UI.scale(24);
	Widget m = new Widget(Coord.z) {
		public void draw(GOut g) {
		    Theme.panel(g, Coord.z, sz, Theme.BODY);
		    super.draw(g);
		}
	    };
	/* Taller than the room below c in the window: a fixed height with a
	 * scroll bar (mouse wheel works too), so no option gets cut off. */
	int pad = UI.scale(4);
	int full = (opts.size() * bh) + (2 * pad);
	int room = Math.max(UI.scale(120), on.sz.y - c.y - UI.scale(60));
	Widget host = m;
	int bw = w - (2 * pad);
	if(full > room) {
	    Scrollport sp = m.add(new Scrollport(Coord.of(w - (2 * pad), room - (2 * pad))), pad, pad);
	    host = sp.cont;
	    bw = sp.cont.sz.x - UI.scale(2);
	}
	int y = (host == m) ? pad : 0;
	int x = (host == m) ? pad : 0;
	for(int i = 0; i < opts.size(); i++) {
	    String o = opts.get(i);
	    Button b = host.add(new Button(bw, o, () -> {closepopup(); pick.accept(o);}), x, y);
	    if((tips != null) && (tips.get(i) != null))
		b.settip(tips.get(i));
	    y += bh;
	}
	m.resize(Coord.of(w, Math.min(full, room)));
	popup = on.add(m, c);
	popup.raise();
    }

    private void folderpopup(Areas.Area a, Button under) {
	if(popup != null) {
	    closepopup();
	    return;
	}
	List<String> opts = new ArrayList<>();
	opts.add("(none)");
	opts.addAll(areas.folders());
	opts.add("+ New folder");
	menu(right.c.add(under.c).add(0, under.sz.y), under.sz.x, opts, null, o -> {
		if(o.equals("(none)"))
		    areas.setfolder(a, "");
		else if(o.equals("+ New folder"))
		    areas.setfolder(a, areas.newfolder("New folder"));
		else
		    areas.setfolder(a, o);
		list.expand(a.folder, true);
		rebuild();
	    });
    }

    private void rolepopup() {
	Areas.Area a = selected();
	if(a == null) {
	    mgr.log("Select an area first");
	    return;
	}
	if(popup != null) {
	    closepopup();
	    return;
	}
	List<String> opts = new ArrayList<>(), tips = new ArrayList<>();
	for(int i = 0; i < ROLES.length; i++) {
	    if(!hasrole(a, ROLES[i])) {
		opts.add(pretty(ROLES[i]));
		tips.add(Areas.roletip(ROLES[i]));
	    }
	}
	if(opts.isEmpty())
	    return;
	menu(roles.c.add(UI.scale(40), 0), UI.scale(150), opts, tips, o -> addrole(a, roleid(o)));
    }

    /* Actions */

    /* The folder new things go in: the selected folder, or the selected area's folder. */
    private String curfolder() {
	Areas.Area a = selected();
	if(a != null)
	    return(a.folder);
	return((selfolder != null) ? selfolder : "");
    }

    private void newarea() {
	String folder = curfolder();
	mgr.newarea(areas.freename("New Area"), a -> {
		if(!folder.isEmpty())
		    areas.setfolder(a, folder);
		select(a);
	    });
    }

    private void newfolder() {
	select(areas.newfolder("New folder"));
	list.expand(selfolder, true);
    }

    /* Colors */

    private class Swatches extends Widget {
	final Areas.Area a;
	final int S = UI.scale(20), G = UI.scale(4);

	Swatches(Areas.Area a) {
	    super(Coord.z);
	    this.a = a;
	    resize(Coord.of(Areas.PALETTE.length * (S + G) - G, S));
	}

	public void draw(GOut g) {
	    for(int i = 0; i < Areas.PALETTE.length; i++) {
		Coord c = Coord.of(i * (S + G), 0);
		boolean on = Areas.PALETTE[i].getRGB() == a.color.getRGB();
		g.chcolor(on ? Color.WHITE : Theme.EDGELO);
		g.frect(c, Coord.of(S, S));
		g.chcolor(Areas.PALETTE[i]);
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

    /* Shared drawing */

    /* Dark inset box with a steel edge, used behind lists and panels. */
    private static void well(GOut g, Coord sz) {
	g.chcolor(10, 11, 13, 210);
	g.frect(Coord.z, sz);
	g.chcolor(Theme.EDGELO);
	g.rect(Coord.z, sz);
	g.chcolor();
    }

    private static void cross(GOut g, Coord c, int s, Color col) {
	g.chcolor(col);
	g.line(c, c.add(s, s), 2);
	g.line(c.add(s, 0), c.add(0, s), 2);
	g.chcolor();
    }

    private static void eye(GOut g, Coord c, int s, boolean open, Color col) {
	g.chcolor(col);
	int h = s / 2;
	g.line(c.add(0, h), c.add(h, h / 2), 1);
	g.line(c.add(h, h / 2), c.add(s, h), 1);
	g.line(c.add(0, h), c.add(h, s - h / 2), 1);
	g.line(c.add(h, s - h / 2), c.add(s, h), 1);
	if(open)
	    g.frect(c.add(h - 1, h - 1), Coord.of(3, 3));
	else
	    g.line(c.add(1, s - 1), c.add(s - 1, 1), 1);
	g.chcolor();
    }

    private final Map<String, Tex> tcache = new HashMap<>();
    private Tex text(Text.Foundry f, String s, Color c) {
	if(tcache.size() > 500)
	    tcache.clear();
	return(tcache.computeIfAbsent(c.getRGB() + "\0" + f.hashCode() + "\0" + s, k -> f.render(s, c).tex()));
    }

    /* Roles list (left, under the areas) */

    private class RoleList extends Widget {
	final int RH = UI.scale(22);
	private Coord mc = Coord.z;

	RoleList(Coord sz) {super(sz);}

	private List<String> specs() {
	    Areas.Area a = selected();
	    List<String> ret = new ArrayList<>();
	    if(a != null) {
		for(String s : a.specs) {
		    if(!FieldLinks.hidden(s))
			ret.add(s);
		}
	    }
	    return(ret);
	}

	public void draw(GOut g) {
	    well(g, sz);
	    List<String> sp = specs();
	    if(selected() == null) {
		g.image(text(dimf, "Select an area", Theme.TEXTDIM), Coord.of(UI.scale(6), UI.scale(5)));
		return;
	    }
	    if(sp.isEmpty()) {
		g.image(text(dimf, "No roles - add one with +", Theme.TEXTDIM), Coord.of(UI.scale(6), UI.scale(5)));
		return;
	    }
	    for(int i = 0; i < sp.size(); i++) {
		int y = i * RH;
		if(y + RH > sz.y)
		    break;
		String s = sp.get(i), r = rolename(s);
		String dt = detailtext(selected(), s);
		String label = pretty(r) + ((dt != null) ? "  (" + dt + ")" : "");
		boolean hov = mc.isect(Coord.of(0, y), Coord.of(sz.x, RH));
		if(hov) {
		    g.chcolor(255, 255, 255, 14);
		    g.frect(Coord.of(1, y + 1), Coord.of(sz.x - 2, RH - 2));
		    g.chcolor();
		}
		Tex t = text(rowf, label, Theme.TEXT);
		g.image(t, Coord.of(UI.scale(8), y + (RH - t.sz().y) / 2));
		int xs = UI.scale(8);
		cross(g, Coord.of(sz.x - xs - UI.scale(8), y + (RH - xs) / 2), xs, hov ? new Color(240, 120, 110) : Theme.TEXTDIM);
	    }
	}

	public void mousemove(MouseMoveEvent ev) {
	    mc = ev.c;
	    super.mousemove(ev);
	}

	public boolean mousedown(MouseDownEvent ev) {
	    Areas.Area a = selected();
	    if((a == null) || (ev.b != 1))
		return(super.mousedown(ev));
	    int i = ev.c.y / RH;
	    List<String> sp = specs();
	    if((i < sp.size()) && (ev.c.x >= sz.x - UI.scale(24))) {
		String rn = rolename(sp.get(i));
		boolean st = rn.equals(Areas.STORAGE) || rn.equals(Swill.ROLE) || rn.equals(Swill.CONSUMER) || rn.equals(Trees.COMPOST) || rn.equals(Swill.FTROUGH);
		a.specs.remove(sp.get(i));
		areas.save();
		if(st)
		    rebuild();	/* the settings row follows the roles left */
		return(true);
	    }
	    return(true);
	}

	public Object tooltip(Coord c, Widget prev) {
	    Areas.Area a = selected();
	    if(a == null)
		return(null);
	    int i = c.y / RH;
	    List<String> sp = specs();
	    if(i >= sp.size())
		return(null);
	    String t = Areas.roletip(rolename(sp.get(i)));
	    return((t.isEmpty() ? "" : t + ". ") + "Click the x to remove.");
	}
    }

    /* Take / Put item panels */

    /* Shown name and icon for an item entry: a resource path (dropped item) or typed text. */
    private static class ItemView {
	final String entry;
	final Indir<Resource> res;
	String name;
	Tex icon;

	final boolean group;

	ItemView(String entry) {
	    this.entry = entry;
	    String p = Areas.itempat(entry);
	    String ir = Areas.iconres(entry);
	    this.group = Areas.isgroup(entry);
	    this.res = ((ir != null) && ir.contains("/") && !ItemKind.kind(ir)) ? Resource.remote().load(ir) : null;
	    this.name = group ? Areas.grouplabel(entry) : ItemList.catalogname(p);
	    if(ItemKind.kind(ir))
		this.icon = ItemList.catalogicon(ir);
	}

	/* Loads the icon and proper name when the resource is ready. */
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
		icon = null;
	    }
	}
    }

    private class ItemPanel extends Widget implements DTarget {
	final Areas.Area a;
	final List<String> items;
	final String title, tip;
	final int CS = UI.scale(36), CG = UI.scale(4), TOP = UI.scale(24), BOT = UI.scale(30);
	final Map<String, ItemView> views = new HashMap<>();
	final TextEntry in;
	private Coord mc = Coord.of(-1, -1);

	ItemPanel(Areas.Area a, List<String> items, String title, String tip, Coord sz) {
	    super(sz);
	    this.a = a;
	    this.items = items;
	    this.title = title;
	    this.tip = tip;
	    in = add(new TextEntry(sz.x - UI.scale(64), "") {
		    public void activate(String text) {
			additem(text);
			settext("");
		    }
		}, UI.scale(4), sz.y - BOT + UI.scale(4));
	    in.settip("Type part of an item name (e.g. straw) and press Enter");
	    add(new Button(UI.scale(52), "Add", () -> {additem(in.text()); in.settext("");}), sz.x - UI.scale(56), sz.y - BOT + UI.scale(3));
	}

	private ItemView view(String e) {
	    return(views.computeIfAbsent(ItemList.viewkey(e), k -> new ItemView(e)));
	}

	private long lastclick = 0;
	private int lastidx = -1;

	/* Double-click: item entry i becomes its group, or a group its item again (options kept). */
	private boolean dbl(int i) {
	    long now = System.currentTimeMillis();
	    boolean ret = (i == lastidx) && (now - lastclick < ItemList.DOUBLE);
	    lastclick = ret ? 0 : now;
	    lastidx = i;
	    return(ret);
	}

	private void togglegroup(int i) {
	    String e = items.get(i), t = Areas.togglegroup(e);
	    if(t == null) {
		ui.error(Areas.isgroup(e) ? "This group wasn't made from an item, so there's nothing to turn it back into." : "This item has no group (no dash in its name).");
		return;
	    }
	    if((keepw != null) && (keepw.parent != null))
		keepw.reqdestroy();
	    items.set(i, t);
	    /* A barrels or stockpiles Storage area keeps Take the same as Put. */
	    String kind = Areas.storagekind(a);
	    if((items == a.put) && (Areas.KBARRELS.equals(kind) || Areas.KPILES.equals(kind))) {
		a.take.clear();
		a.take.add(Areas.itempat(t));
	    }
	    areas.save();
	}

	private int cols() {
	    return(Math.max(1, (sz.x - UI.scale(8) + CG) / (CS + CG)));
	}

	private Coord cellc(int i) {
	    int c = cols();
	    return(Coord.of(UI.scale(4) + (i % c) * (CS + CG), TOP + UI.scale(4) + (i / c) * (CS + CG)));
	}

	private int cellat(Coord c) {
	    for(int i = 0; i < items.size(); i++) {
		if(c.isect(cellc(i), Coord.of(CS, CS)))
		    return(i);
	    }
	    return(-1);
	}

	void additem(String entry) {
	    entry = entry.trim();
	    if(entry.isEmpty())
		return;
	    for(String s : items) {
		if(Areas.itempat(s).equalsIgnoreCase(entry))
		    return;
	    }
	    boolean first = a.put.isEmpty() && a.take.isEmpty();
	    /* A barrels or stockpiles Storage area holds one
	     * item, the same in Put and Take: setting Put sets Take to match. */
	    String kind = Areas.storagekind(a);
	    if(Areas.KBARRELS.equals(kind) || Areas.KPILES.equals(kind)) {
		List<String> np = new ArrayList<>(a.put), nt = new ArrayList<>(a.take);
		if(items == a.put) {
		    np.add(entry);
		    nt.clear();
		    nt.add(Areas.itempat(entry));
		} else {
		    nt.add(entry);
		}
		String prob = Areas.kindproblem(kind, np, nt);
		if(prob != null) {
		    ui.error("Not added: " + prob + ".");
		    return;
		}
		if(items == a.put) {
		    a.take.clear();
		    a.take.add(Areas.itempat(entry));
		}
	    }
	    items.add(entry);
	    /* An unnamed area takes the name of its first item. */
	    if(first && a.name.startsWith("New Area")) {
		ItemView v = view(entry);
		v.update();
		String nm = v.name;
		if(!nm.isEmpty() && (areas.byname(nm) == null))
		    a.name = nm;
	    }
	    areas.save();
	}

	public void draw(GOut g) {
	    well(g, sz);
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
		ItemView v = view(items.get(i));
		v.update();
		g.image(Inventory.invsq, c, Coord.of(CS, CS));
		if(v.icon != null) {
		    g.image(v.icon, c.add(UI.scale(2), UI.scale(2)), Coord.of(CS - UI.scale(4), CS - UI.scale(4)));
		} else {
		    /* Typed name: show its first letters. */
		    String ab = v.name.length() > 4 ? v.name.substring(0, 4) : v.name;
		    Tex t = text(dimf, ab, Theme.TEXT);
		    g.image(t, c.add((CS - t.sz().x) / 2, (CS - t.sz().y) / 2));
		}
		boolean pile = Areas.STOCKPILE.equals(Areas.storemode(items.get(i)));
		badge(g, c.add(0, CS - BS), pile, (i == hov) && onbadge(i, mc));
		if(Areas.isgroup(items.get(i)))
		    ItemList.anybadge(g, c, CS);
		int keep = Areas.keep(items.get(i));
		if(keep > 0) {
		    Tex kt = text(dimf, Integer.toString(keep), Theme.TEXT);
		    g.chcolor(0, 0, 0, 190);
		    g.frect(c, kt.sz().add(UI.scale(2), 0));
		    g.chcolor();
		    g.image(kt, c.add(UI.scale(1), 0));
		}
		if(i == hov) {
		    g.chcolor(255, 255, 255, 30);
		    g.frect(c, Coord.of(CS, CS));
		    g.chcolor(0, 0, 0, 190);
		    g.frect(c.add(CS - UI.scale(12), 0), Coord.of(UI.scale(12), UI.scale(12)));
		    cross(g, c.add(CS - UI.scale(10), UI.scale(2)), UI.scale(8), new Color(240, 120, 110));
		}
	    }
	    if(items.isEmpty()) {
		g.image(text(dimf, "Drop items here", Theme.TEXTDIM), Coord.of(UI.scale(8), TOP + UI.scale(8)));
		g.image(text(dimf, "or type a name below", Theme.TEXTDIM), Coord.of(UI.scale(8), TOP + UI.scale(24)));
	    }
	    g.chcolor(Theme.EDGELO);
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
	    if((i >= 0) && (ev.b == 1) && onbadge(i, ev.c)) {
		/* Switch between containers and a stockpile. */
		String e = items.get(i);
		boolean pile = Areas.STOCKPILE.equals(Areas.storemode(e));
		items.set(i, Areas.withmode(e, pile ? Areas.CONTAINER : Areas.STOCKPILE));
		areas.save();
		return(true);
	    }
	    if((i >= 0) && ((ev.b == 3) || ((ev.b == 1) && (ev.c.x >= cellc(i).x + CS - UI.scale(12)) && (ev.c.y <= cellc(i).y + UI.scale(12))))) {
		items.remove(i);
		areas.save();
		return(true);
	    }
	    if((i >= 0) && (ev.b == 1) && dbl(i)) {
		togglegroup(i);
		return(true);
	    }
	    if((i >= 0) && (ev.b == 1) && (items == a.put)) {
		/* Put items: set how many of it this area keeps (swill takes the rest). */
		keepwnd(i);
		return(true);
	    }
	    return(true);
	}

	private Window keepw = null;

	private String fmtq(double v) {return((v == Math.rint(v)) ? Long.toString((long)v) : Double.toString(v));}

	/* Options box for Put item i: keep amount, quality range, priority. */
	private void keepwnd(int i) {
	    if((keepw != null) && (keepw.parent != null))
		keepw.reqdestroy();
	    String e = items.get(i);
	    String nm = view(e).name;
	    Widget root = AreaWindow.this.parent;
	    Window w = new Window(Coord.z, nm + " in " + a.name, true) {
		    /* The click that opened it raises the Areas window afterwards,
		     * which hid this box behind it: come to the front once
		     * it has settled. */
		    int raises = 3;
		    public void tick(double dt) {
			super.tick(dt);
			if(raises > 0) {
			    raises--;
			    raise();
			}
		    }
		    public void wdgmsg(Widget sender, String msg, Object... args) {
			if((sender == this) && (msg == "close")) {
			    reqdestroy();
			    return;
			}
			super.wdgmsg(sender, msg, args);
		    }
		};
	    Widget prev = w.add(new Label("How many " + nm + " this area keeps."), 0, 0);
	    prev = w.add(new Label("Manage inventory moves the rest to a Storage area,"), prev.pos("bl").adds(0, 6));
	    prev = w.add(new Label("then swill, then the Dumping zone. Empty or 0: none taken."), prev.pos("bl").adds(0, 2));
	    int k = Areas.keep(e);
	    TextEntry in = w.add(new TextEntry(UI.scale(80), (k > 0) ? Integer.toString(k) : ""), prev.pos("bl").adds(0, 8));
	    Widget sw = in;
	    if(!SwillList.get().listed(Areas.itempat(e)))
		{Label nl = w.add(new Label("Not on the Swill list (Options > Custom settings)."), in.pos("bl").adds(0, 6)); nl.setcolor(Theme.TEXTDIM); sw = nl;}
	    /* The qualities this area takes of the item, and its priority among the areas that take them. */
	    prev = w.add(new Label("Qualities stored here (empty: no limit that way):"), sw.pos("bl").adds(0, 12));
	    double lo0 = Areas.qmin(e), hi0 = Areas.qmax(e);
	    Label fl = w.add(new Label("from"), prev.pos("bl").adds(0, 8));
	    TextEntry lo = w.add(new TextEntry(UI.scale(70), Double.isNaN(lo0) ? "" : fmtq(lo0)), fl.pos("ur").adds(6, -2));
	    Label tl = w.add(new Label("to"), lo.pos("ur").adds(8, 2));
	    TextEntry hi = w.add(new TextEntry(UI.scale(70), Double.isNaN(hi0) ? "" : fmtq(hi0)), tl.pos("ur").adds(6, -2));
	    prev = w.add(new Label("Priority (higher first when several areas take a copy; empty: 0):"), fl.pos("bl").adds(0, 12));
	    int p0 = Areas.pri(e);
	    TextEntry pr = w.add(new TextEntry(UI.scale(70), (p0 != 0) ? Integer.toString(p0) : ""), prev.pos("bl").adds(0, 6));
	    /* Storage areas' limits for the Manage inventory bot. */
	    String kind = Areas.storagekind(a);
	    TextEntry lim = null, mp = null;
	    Widget last = pr;
	    TextEntry shf = null;
	    if(Areas.KHOUSE.equals(kind)) {
		prev = w.add(new Label("Share: percent of all the house's container squares (empty: none):"), pr.pos("bl").adds(0, 12));
		int s0 = Areas.share(e);
		shf = w.add(new TextEntry(UI.scale(70), (s0 > 0) ? Integer.toString(s0) : ""), prev.pos("bl").adds(0, 6));
		Label other = w.add(new Label("Other items here have " + Areas.shares(a.put, Areas.itempat(e)) + "% between them."), shf.pos("bl").adds(0, 4));
		other.setcolor(Theme.TEXTDIM);
		last = other;
	    } else
	    if(kind != null) {
		if(Areas.KPILES.equals(kind)) {
		    prev = w.add(new Label("Most stockpiles of it here (more are cleared; empty: no limit):"), pr.pos("bl").adds(0, 12));
		    int m0 = Areas.maxpiles(e);
		    mp = w.add(new TextEntry(UI.scale(70), (m0 > 0) ? Integer.toString(m0) : ""), prev.pos("bl").adds(0, 6));
		    last = mp;
		} else {
		    prev = w.add(new Label("Limit: most kept here (over it, the lowest go; empty: no limit):"), pr.pos("bl").adds(0, 12));
		    int l0 = Areas.limit(e);
		    lim = w.add(new TextEntry(UI.scale(70), (l0 > 0) ? Integer.toString(l0) : ""), prev.pos("bl").adds(0, 6));
		    last = lim;
		}
	    }
	    final TextEntry flim = lim, fmp = mp, fsh = shf;
	    Label err = w.add(new Label(" "), last.pos("bl").adds(0, 6));
	    err.setcolor(new Color(240, 120, 110));
	    Runnable set = () -> {
		int n, p, l, m, sh = Areas.share(e);
		double qlo, qhi;
		try {
		    if(fsh != null)
			sh = fsh.text().trim().isEmpty() ? 0 : Math.max(0, Integer.parseInt(fsh.text().trim().replace("%", "").trim()));
		    n = in.text().trim().isEmpty() ? 0 : Math.max(0, Integer.parseInt(in.text().trim()));
		    qlo = lo.text().trim().isEmpty() ? Double.NaN : Double.parseDouble(lo.text().trim());
		    qhi = hi.text().trim().isEmpty() ? Double.NaN : Double.parseDouble(hi.text().trim());
		    p = pr.text().trim().isEmpty() ? 0 : Integer.parseInt(pr.text().trim());
		    l = ((flim == null) || flim.text().trim().isEmpty()) ? Areas.limit(e) : Math.max(0, Integer.parseInt(flim.text().trim()));
		    if((flim != null) && flim.text().trim().isEmpty()) l = 0;
		    m = ((fmp == null) || fmp.text().trim().isEmpty()) ? Areas.maxpiles(e) : Math.max(0, Integer.parseInt(fmp.text().trim()));
		    if((fmp != null) && fmp.text().trim().isEmpty()) m = 0;
		} catch(NumberFormatException ex) {
		    err.settext("Numbers only, please.");
		    return;
		}
		if(!Double.isNaN(qlo) && !Double.isNaN(qhi) && (qlo > qhi)) {
		    err.settext("\"From\" is above \"to\".");
		    return;
		}
		if((fsh != null) && (sh + Areas.shares(a.put, Areas.itempat(e)) > 100)) {
		    err.settext("The shares would add up to " + (sh + Areas.shares(a.put, Areas.itempat(e))) + "%: at most " + (100 - Areas.shares(a.put, Areas.itempat(e))) + "% is left.");
		    return;
		}
		int j = items.indexOf(e);
		if(j >= 0) {
		    items.set(j, Areas.withshare(Areas.withmaxpiles(Areas.withlimit(Areas.withpri(Areas.withrange(Areas.withkeep(e, n), qlo, qhi), p), l), m), sh));
		    areas.save();
		}
		w.reqdestroy();
	    };
	    w.add(new Button(UI.scale(60), "Set", set), in.pos("ur").adds(8, -2));
	    w.pack();
	    keepw = root.add(w, AreaWindow.this.c.add(UI.scale(40), UI.scale(80)));
	}

	final int BS = UI.scale(14);

	private boolean onbadge(int i, Coord c) {
	    Coord cc = cellc(i);
	    return((c.x < cc.x + BS) && (c.y >= cc.y + CS - BS));
	}

	/* Storage badge: a box (containers only) or a heap (containers first, then stockpiles allowed). */
	private void badge(GOut g, Coord c, boolean pile, boolean hot) {
	    g.chcolor(0, 0, 0, 200);
	    g.frect(c, Coord.of(BS, BS));
	    g.chcolor(hot ? Color.WHITE : (pile ? new Color(230, 190, 90) : new Color(150, 190, 235)));
	    int m = UI.scale(3), s = BS - 2 * m;
	    if(pile) {
		/* Three stacked logs, narrowing upward. */
		int h = Math.max(2, s / 3);
		g.frect(c.add(m, m + 2 * h), Coord.of(s, h - 1));
		g.frect(c.add(m + h / 2, m + h), Coord.of(s - h, h - 1));
		g.frect(c.add(m + h, m), Coord.of(Math.max(1, s - 2 * h), h - 1));
	    } else {
		/* A box with a lid line. */
		g.rect(c.add(m, m), Coord.of(s, s));
		g.line(c.add(m, m + s / 3), c.add(m + s - 1, m + s / 3), 1);
	    }
	    g.chcolor();
	}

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
		boolean pile = Areas.STOCKPILE.equals(Areas.storemode(items.get(i)));
		if(onbadge(i, c))
		    return(pile ? "Containers first, then stockpiles - click to allow containers only" : "Containers only - click to also allow stockpiles when the containers are full or missing");
		int keep = Areas.keep(items.get(i));
		String e0 = items.get(i);
		return((Areas.isgroup(e0) ? ItemList.grouptip(e0) : view(e0).name) + (pile ? " (containers, then stockpiles)" : " (containers only)") +
		       ((items == a.put) ? ((keep > 0) ? (", keeps " + keep) : "") + (Areas.rangetext(items.get(i)).isEmpty() ? "" : (", " + Areas.rangetext(items.get(i)))) + (Areas.limittext(items.get(i)).isEmpty() ? "" : (", " + Areas.limittext(items.get(i)))) + " - click to set how many to keep, which qualities and the priority" : "") +
		       " - double-click to switch between the item and its group (e.g. Any board); right-click or click the x to remove");
	    }
	    if(c.y < TOP)
		return(tip + ". Bots fill the containers here first; the corner badge says whether an item may also go in stockpiles (heap) or only in containers (box).");
	    return(super.tooltip(c, prev));
	}
    }

    /* The folder/area list */

    private class AreaList extends Widget {
	final int RH = UI.scale(22), IND = UI.scale(14), ICON = UI.scale(10);
	final Scrollbar sb;
	final Set<String> collapsed = new HashSet<>();
	List<Object> rows = new ArrayList<>();	/* String folder or Areas.Area */
	private UI.Grab grab = null;
	private Areas.Area dragging = null, pressed = null;
	private Coord pressc = null, mc = Coord.of(-1, -1);
	private int armed = -1;	/* area id whose delete x was clicked once */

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

	private boolean matches(Areas.Area a, String q) {
	    if(q.isEmpty())
		return(true);
	    if(a.name.toLowerCase().contains(q) || a.folder.toLowerCase().contains(q))
		return(true);
	    for(List<String> l : Arrays.asList(a.specs, a.put, a.take)) {
		for(String s : l)
		    if(s.toLowerCase().contains(q)) return(true);
	    }
	    return(false);
	}

	private void layoutrows() {
	    String q = search.text().trim().toLowerCase();
	    List<Object> r = new ArrayList<>();
	    List<Areas.Area> all = areas.all();
	    for(String f : areas.folders()) {
		List<Areas.Area> in = new ArrayList<>();
		for(Areas.Area a : all)
		    if(a.folder.equals(f) && matches(a, q)) in.add(a);
		if(!q.isEmpty() && in.isEmpty() && !f.toLowerCase().contains(q))
		    continue;
		r.add(f);
		if(!collapsed.contains(f) || !q.isEmpty())
		    r.addAll(in);
	    }
	    for(Areas.Area a : all)
		if(a.folder.isEmpty() && matches(a, q)) r.add(a);
	    rows = r;
	    sb.max = Math.max(0, rows.size() * RH - sz.y);
	    sb.val = Utils.clip(sb.val, 0, sb.max);
	    sb.show(sb.max > 0);
	}

	private int rowat(Coord c) {
	    if(!c.isect(Coord.z, sz))
		return(-1);
	    int i = (c.y + sb.val) / RH;
	    return((i < rows.size()) ? i : -2);	/* -2: empty space below the list */
	}

	private int width() {
	    return(sz.x - (sb.visible() ? UI.scale(12) : 0));
	}

	/* Hit areas of an area row's buttons, from the right: delete x, then the eye. */
	private boolean ondelete(Coord c) {return(c.x >= width() - UI.scale(22));}
	private boolean oneye(Coord c) {return(!ondelete(c) && (c.x >= width() - UI.scale(44)));}

	private int count(String folder) {
	    int n = 0;
	    for(Areas.Area a : areas.all())
		if(a.folder.equals(folder)) n++;
	    return(n);
	}

	public void draw(GOut g) {
	    layoutrows();
	    well(g, sz);
	    int w = width();
	    int hover = rowat(mc);
	    for(int i = sb.val / RH; i < rows.size(); i++) {
		int y = i * RH - sb.val;
		if(y >= sz.y)
		    break;
		Object r = rows.get(i);
		boolean sel = (r instanceof String) ? r.equals(selfolder) : (((Areas.Area)r).id == selarea);
		if(sel) {
		    g.chcolor(Theme.CTRLHI);
		    g.frect(Coord.of(1, y), Coord.of(w - 2, RH));
		    g.chcolor(Theme.EDGEHI);
		    g.line(Coord.of(1, y), Coord.of(w - 2, y), 1);
		} else if((dragging != null) && (i == hover) && (r instanceof String)) {
		    g.chcolor(90, 130, 200, 120);
		    g.frect(Coord.of(1, y), Coord.of(w - 2, RH));
		} else if(i == hover) {
		    g.chcolor(255, 255, 255, 14);
		    g.frect(Coord.of(1, y), Coord.of(w - 2, RH));
		}
		g.chcolor();
		if(r instanceof String) {
		    String f = (String)r;
		    boolean open = !collapsed.contains(f) || !search.text().trim().isEmpty();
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
		    g.image(n, Coord.of(w - n.sz().x - UI.scale(8), y + (RH - n.sz().y) / 2));
		} else {
		    Areas.Area a = (Areas.Area)r;
		    int x = a.folder.isEmpty() ? UI.scale(6) : IND + UI.scale(6);
		    g.chcolor(a.hidden ? Theme.EDGELO : a.color);
		    g.frect(Coord.of(x, y + (RH - ICON) / 2), Coord.of(ICON, ICON));
		    g.chcolor();
		    Tex t = text(rowf, a.name, a.hidden ? Theme.TEXTDIM : Theme.TEXT);
		    /* Long names are cut off before the row's buttons. */
		    int tx = x + ICON + UI.scale(6);
		    g.reclip(Coord.of(tx, y), Coord.of(Math.max(1, w - tx - UI.scale(48)), RH)).image(t, Coord.of(0, (RH - t.sz().y) / 2));
		    boolean rowhov = (i == hover);
		    int es = UI.scale(12);
		    eye(g, Coord.of(w - UI.scale(40), y + (RH - es) / 2), es, !a.hidden,
			(rowhov && oneye(mc)) ? Color.WHITE : (a.hidden ? Theme.EDGELO : Theme.TEXTDIM));
		    int xs = UI.scale(8);
		    Color dc = (armed == a.id) ? new Color(255, 90, 70) : (rowhov && ondelete(mc)) ? new Color(240, 120, 110) : Theme.TEXTDIM;
		    cross(g, Coord.of(w - UI.scale(16), y + (RH - xs) / 2), xs, dc);
		}
	    }
	    if((dragging != null) && (hover == -2)) {
		int y = rows.size() * RH - sb.val;
		g.chcolor(90, 130, 200, 90);
		g.frect(Coord.of(1, y), Coord.of(w - 2, sz.y - y - 1));
		g.chcolor();
	    }
	    if(rows.isEmpty()) {
		String m = search.text().trim().isEmpty() ? "No areas yet." : "Nothing matches.";
		g.image(text(dimf, m, Theme.TEXTDIM), Coord.of(UI.scale(8), UI.scale(6)));
	    }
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
		return(true);
	    int i = rowat(ev.c);
	    if(i < 0)
		return(true);
	    Object r = rows.get(i);
	    if(r instanceof String) {
		armed = -1;
		String f = (String)r;
		if((ev.c.x < UI.scale(20)) || f.equals(selfolder))
		    expand(f, collapsed.contains(f));
		select(f);
		return(true);
	    }
	    Areas.Area a = (Areas.Area)r;
	    if(ondelete(ev.c)) {
		if(armed == a.id) {
		    armed = -1;
		    areas.remove(a);
		    if(selarea == a.id) {
			selarea = -1;
			rebuild();
		    }
		} else {
		    armed = a.id;
		}
		return(true);
	    }
	    armed = -1;
	    if(oneye(ev.c)) {
		a.hidden = !a.hidden;
		areas.save();
		return(true);
	    }
	    select(a);
	    pressed = a;
	    pressc = ev.c;
	    grab = ui.grabmouse(this);
	    return(true);
	}

	public void mousemove(MouseMoveEvent ev) {
	    mc = ev.c;
	    if((pressed != null) && (dragging == null) && (pressc.dist(ev.c) > UI.scale(5)))
		dragging = pressed;
	    if(!ev.c.isect(Coord.z, sz))
		armed = -1;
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
	    Areas.Area a = (Areas.Area)rows.get(i);
	    if(ondelete(c))
		return((armed == a.id) ? "Click again to delete \"" + a.name + "\"" : "Delete area");
	    if(oneye(c))
		return(a.hidden ? "Show on the map" : "Hide on the map");
	    return(a.describe());
	}
    }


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
	    closesettings();
	    Utils.setprefc("wndc-botareas", this.c);
	    reqdestroy();
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate"))
	    return;
	super.wdgmsg(sender, msg, args);
    }
}
