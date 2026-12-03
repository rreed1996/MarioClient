package haven;

import java.awt.Color;
import java.util.*;
import java.util.function.IntConsumer;

/**
 * A movable piece of the MarioClient HUD (minimap, menu grid, buttons,
 * hotbar...), drawn with a straight steel frame.
 *
 * Positions are saved as fractions of the free screen space rather than
 * pixels: fx = 0 means against the left edge, fx = 1 against the right
 * edge, 0.5 centered, and the same for fy vertically. So when the client
 * moves to a screen with another resolution, every module keeps its
 * place relative to the screen edges instead of bunching up toward the
 * top-left, and it can never end up off-screen.
 *
 * A module can instead be attached to another one (the map buttons to the
 * minimap): it then sits just outside one of that module's sides, at a
 * fraction of the way along it, and follows it around. Dragging slides it
 * along the side and, past a corner, onto the next side.
 *
 * In edit mode (see HudModule.editing) modules show their outline and
 * name, can be dragged (snapping to edges), and resizable ones (the
 * minimap, chat) or rescalable ones (the map buttons) can be resized from
 * the bottom-right grip. Rows of buttons and hotbars can be switched
 * between horizontal and vertical with a right-click. Outside edit mode
 * they behave like the normal HUD.
 *
 * Saved in the client's preferences as "hud-ID" = "fx,fy[,w,h]", plus
 * "hud-ID-vert", "hud-ID-att" = "side,t" and "hud-ID-size" where used.
 */
public class HudModule extends Widget {
    public static boolean editing = false;
    public static final List<HudModule> all = new ArrayList<>();

    /** Content that can be laid out horizontally or vertically. */
    public interface Orientable {
	public void vertical(boolean v);
    }

    public static final int TOP = 0, RIGHT = 1, BOTTOM = 2, LEFT = 3;

    public final String id, title;
    public final boolean framed;
    public Widget content;
    public Coord minsz = null, maxsz = null;   /* non-null: content is resizable */
    private double fx, fy;
    private final double dfx, dfy;
    /* Until the user moves a module it sits at its default spot, which can
     * depend on other modules (e.g. the hotbar above the chat). */
    public java.util.function.Function<HudModule, Coord> defpos = null;
    private boolean custom = false;
    private final int pad;
    private boolean usershow = true;
    private boolean vertical;

    /* Attachment to another module, if any. */
    private HudModule anchor = null;
    private int side = TOP, dside = TOP;
    private double along = 0, dalong = 0;
    private int agap = 0;

    /* Rescaling (map buttons): the content is rebuilt at a new size. */
    private IntConsumer rescale = null;
    private int size, dsize, smin, smax;

    public HudModule(String id, String title, boolean framed, double dfx, double dfy) {
	super(Coord.z);
	this.id = id;
	this.title = title;
	this.framed = framed;
	this.dfx = dfx;
	this.dfy = dfy;
	this.pad = framed ? (Theme.BORDER + UI.scale(2)) : 0;
	this.fx = dfx;
	this.fy = dfy;
	String saved = Utils.getpref("hud-" + id, null);
	if(saved != null) {
	    try {
		String[] p = saved.split(",");
		fx = Utils.clip(Double.parseDouble(p[0]), 0, 1);
		fy = Utils.clip(Double.parseDouble(p[1]), 0, 1);
		custom = true;
	    } catch(RuntimeException e) {
	    }
	}
	vertical = Utils.getprefb("hud-" + id + "-vert", false);
	synchronized(all) {all.add(this);}
    }

    /* Orientation when nothing is saved (and after Reset). */
    private boolean dvert = false;

    /** Starts out vertical unless the user turned it; call before set(). */
    public HudModule vertdefault(boolean v) {
	dvert = v;
	if(Utils.getpref("hud-" + id + "-vert", null) == null)
	    vertical = v;
	return(this);
    }

    /** Saved content size, if the user resized this module; else def. */
    public Coord savedsize(Coord def) {
	String saved = Utils.getpref("hud-" + id, null);
	if(saved != null) {
	    String[] p = saved.split(",");
	    if(p.length >= 4) {
		try {
		    return(Coord.of(Integer.parseInt(p[2]), Integer.parseInt(p[3])));
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(def);
    }

    public HudModule resizable(Coord min, Coord max) {
	this.minsz = min;
	this.maxsz = max;
	return(this);
    }

    /**
     * Attaches this module to the outside of to: by default on side dside
     * at fraction dalong along it, gap pixels away.
     */
    public HudModule attach(HudModule to, int dside, double dalong, int gap) {
	this.anchor = to;
	this.dside = this.side = dside;
	this.dalong = this.along = dalong;
	this.agap = gap;
	String saved = Utils.getpref("hud-" + id + "-att", null);
	if(saved != null) {
	    try {
		String[] p = saved.split(",");
		side = Utils.clip(Integer.parseInt(p[0]), 0, 3);
		along = Utils.clip(Double.parseDouble(p[1]), 0, 1);
	    } catch(RuntimeException e) {
	    }
	}
	vertical = (side == LEFT) || (side == RIGHT);
	return(this);
    }

    /**
     * Makes the content rescalable: build is called with a size (between
     * min and max, default def) and must put new content in this module.
     * Returns the saved size, which build has already been called with.
     */
    public int rescalable(int def, int min, int max, IntConsumer build) {
	this.rescale = build;
	this.dsize = def;
	this.smin = min;
	this.smax = max;
	this.size = Utils.clip(Utils.getprefi("hud-" + id + "-size", def), min, max);
	build.accept(size);
	return(size);
    }

    public boolean vertical() {return(vertical);}

    /** Puts w in this module (replacing any previous content). */
    public <T extends Widget> T set(T w) {
	if((content != null) && (content.parent == this))
	    content.reqdestroy();
	if(w instanceof Orientable)
	    ((Orientable)w).vertical(vertical);
	content = add(w, Coord.of(pad, pad));
	fit();
	return(w);
    }

    public void fit() {
	if(content != null) {
	    content.c = Coord.of(pad, pad);
	    resize(content.sz.add(pad * 2, pad * 2));
	}
	place();
	placedeps();
    }

    public void cresize(Widget ch) {
	if(ch == content)
	    fit();
    }

    public void cdestroy(Widget ch) {
	if(ch == content) {
	    content = null;
	    resize(Coord.z);
	}
    }

    private void setvertical(boolean v) {
	if(v == vertical)
	    return;
	vertical = v;
	if(content instanceof Orientable)
	    ((Orientable)content).vertical(v);
	fit();
    }

    /** Position from the saved fractions (or attachment) and the current screen size. */
    public void place() {
	if(parent == null)
	    return;
	Coord free = parent.sz.sub(sz);
	if(anchor != null) {
	    Coord a = anchor.c, as = anchor.sz;
	    int x, y;
	    if((side == TOP) || (side == BOTTOM)) {
		x = a.x + (int)Math.round((as.x - sz.x) * along);
		y = (side == TOP) ? (a.y - sz.y - agap) : (a.y + as.y + agap);
	    } else {
		y = a.y + (int)Math.round((as.y - sz.y) * along);
		x = (side == LEFT) ? (a.x - sz.x - agap) : (a.x + as.x + agap);
	    }
	    c = Coord.of(Utils.clip(x, 0, Math.max(0, free.x)), Utils.clip(y, 0, Math.max(0, free.y)));
	    return;
	}
	if(!custom && (defpos != null)) {
	    Coord d;
	    try {
		d = defpos.apply(this);
	    } catch(RuntimeException e) {
		d = null;
	    }
	    if(d != null) {
		c = Coord.of(Utils.clip(d.x, 0, Math.max(0, free.x)), Utils.clip(d.y, 0, Math.max(0, free.y)));
		return;
	    }
	}
	c = Coord.of((int)Math.round(Math.max(0, free.x) * fx), (int)Math.round(Math.max(0, free.y) * fy));
    }

    /** Re-places modules that depend on this one (default spots and attachments). */
    private void placedeps() {
	synchronized(all) {
	    for(HudModule m : all) {
		if((m != this) && (m.parent == parent) && (!m.custom || (m.anchor == this)))
		    m.place();
	    }
	}
    }

    protected void added() {
	super.added();
	place();
    }

    public void presize() {
	place();
    }

    private void save() {
	custom = true;
	String v = String.format(Locale.ROOT, "%.4f,%.4f", fx, fy);
	if((minsz != null) && (content != null))
	    v += "," + content.sz.x + "," + content.sz.y;
	Utils.setpref("hud-" + id, v);
	Utils.setprefb("hud-" + id + "-vert", vertical);
	if(anchor != null)
	    Utils.setpref("hud-" + id + "-att", String.format(Locale.ROOT, "%d,%.4f", side, along));
	if(rescale != null)
	    Utils.setprefi("hud-" + id + "-size", size);
	flushprefs();
    }

    /* Write preferences to disk right away, so a layout survives a crash. */
    private static void flushprefs() {
	try {
	    Utils.prefs().flush();
	} catch(Exception e) {
	}
    }

    /** Puts this module back at its default place, size and orientation. */
    public void reset(Coord defsz) {
	fx = dfx; fy = dfy;
	custom = false;
	for(String k : new String[] {"", "-vert", "-att", "-size"})
	    Utils.setpref("hud-" + id + k, null);
	flushprefs();
	if(anchor != null) {
	    side = dside;
	    along = dalong;
	}
	boolean v = (anchor != null) ? ((side == LEFT) || (side == RIGHT)) : dvert;
	if(rescale != null) {
	    vertical = v;
	    size = dsize;
	    rescale.accept(size);
	} else {
	    setvertical(v);
	}
	if((minsz != null) && (content != null) && (defsz != null))
	    content.resize(defsz);
	fit();
    }

    /** Shows/hides with the HUD visibility toggle, remembering the user's own choice. */
    public void hudshow(boolean v) {
	show(v && usershow && enabled);
    }

    /* Optional modules (the extra hotbars) can be switched off entirely. */
    public boolean enabled = true;
    public void enable(boolean on) {
	enabled = on;
	show(on);
    }

    /* ---------------------------------------------------------------- */
    /* Drawing                                                           */
    /* ---------------------------------------------------------------- */

    private Text ttl = null;
    private static final Color EDITFILL = new Color(120, 170, 255, 40);
    private static final Color EDITLINE = new Color(150, 190, 255, 230);

    private boolean hasgrip() {
	return((minsz != null) || (rescale != null));
    }

    public void draw(GOut g) {
	if(framed && (content != null))
	    Theme.panel(g, Coord.z, sz, Theme.BODY);
	super.draw(g);
	if(editing) {
	    g.chcolor(EDITFILL);
	    g.frect(Coord.z, sz);
	    g.chcolor(EDITLINE);
	    g.rect(Coord.z, sz);
	    g.chcolor();
	    if((ttl == null) && (sz.x > UI.scale(60)) && (sz.y > UI.scale(20)))
		ttl = Theme.capf.render(title);
	    if((ttl != null) && (ttl.sz().x + UI.scale(8) <= sz.x)) {
		Coord tc = sz.sub(ttl.sz()).div(2);
		g.chcolor(0, 0, 0, 170);
		g.frect(tc.sub(UI.scale(4), UI.scale(2)), ttl.sz().add(UI.scale(8), UI.scale(4)));
		g.chcolor();
		g.image(ttl.tex(), tc);
	    }
	    if(hasgrip())
		Theme.sizer(g, sz);
	}
    }

    /* ---------------------------------------------------------------- */
    /* Edit mode: drag, resize, turn                                     */
    /* ---------------------------------------------------------------- */

    private UI.Grab drag = null;
    private boolean sizing = false;
    private Coord dragoff, sizeorig, dragorig;
    private int sizeorigs, sizeorigl;
    private static final int SNAP = UI.scale(16);

    private boolean ingrip(Coord c) {
	int s = UI.scale(16);
	return(hasgrip() && (c.x >= sz.x - s) && (c.y >= sz.y - s));
    }

    public boolean mousedown(MouseDownEvent ev) {
	if(!editing)
	    return(super.mousedown(ev));
	if(ev.b == 3) {
	    /* Right-click turns rows of buttons and hotbars; attached ones follow their side instead. */
	    if((anchor == null) && (content instanceof Orientable)) {
		setvertical(!vertical);
		save();
	    }
	    return(true);
	}
	if(ev.b != 1)
	    return(true);
	raise();
	sizing = ingrip(ev.c);
	dragoff = ev.c;
	dragorig = ui.mc;
	sizeorig = (content != null) ? content.sz : Coord.z;
	sizeorigs = size;
	sizeorigl = vertical ? sz.y : sz.x;
	drag = ui.grabmouse(this);
	return(true);
    }

    /** Sizing by the grip of a rescalable module: the far end follows the mouse. */
    private void rescaleto(Coord d) {
	int dl = vertical ? d.y : d.x;
	int ns = (int)Math.round(sizeorigs * (double)Math.max(1, sizeorigl + dl) / Math.max(1, sizeorigl));
	ns = Utils.clip(ns, smin, smax);
	if(ns != size) {
	    size = ns;
	    rescale.accept(size);
	}
    }

    /** Dragging an attached module: pick the side of the anchor nearest the mouse and slide along it. */
    private void slideto(Coord pc) {
	Coord a = anchor.c, as = anchor.sz;
	double rx = (pc.x - (a.x + as.x / 2.0)) / Math.max(1, as.x / 2.0);
	double ry = (pc.y - (a.y + as.y / 2.0)) / Math.max(1, as.y / 2.0);
	int ns;
	if(Math.abs(rx) > Math.abs(ry))
	    ns = (rx > 0) ? RIGHT : LEFT;
	else
	    ns = (ry > 0) ? BOTTOM : TOP;
	if(ns != side) {
	    side = ns;
	    setvertical((side == LEFT) || (side == RIGHT));
	}
	double room, pos;
	if((side == TOP) || (side == BOTTOM)) {
	    room = as.x - sz.x;
	    pos = pc.x - (sz.x / 2.0) - a.x;
	} else {
	    room = as.y - sz.y;
	    pos = pc.y - (sz.y / 2.0) - a.y;
	}
	if(room <= 0) {
	    along = 0;
	} else {
	    if(pos <= SNAP) pos = 0;
	    if(room - pos <= SNAP) pos = room;
	    along = Utils.clip(pos / room, 0, 1);
	}
	place();
    }

    public void mousemove(MouseMoveEvent ev) {
	if(drag == null) {
	    super.mousemove(ev);
	    return;
	}
	if(sizing) {
	    if(rescale != null) {
		rescaleto(ui.mc.sub(dragorig));
	    } else {
		Coord nsz = sizeorig.add(ui.mc.sub(dragorig));
		nsz = Coord.of(Utils.clip(nsz.x, minsz.x, maxsz.x), Utils.clip(nsz.y, minsz.y, maxsz.y));
		if(content != null)
		    content.resize(nsz);
		fit();
	    }
	} else if(anchor != null) {
	    slideto(parent.rootxlate(ui.mc));
	} else {
	    Coord pc = parent.rootxlate(ui.mc).sub(dragoff);
	    Coord free = parent.sz.sub(sz);
	    int x = Utils.clip(pc.x, 0, Math.max(0, free.x));
	    int y = Utils.clip(pc.y, 0, Math.max(0, free.y));
	    if(x <= SNAP) x = 0;
	    if(y <= SNAP) y = 0;
	    if(free.x - x <= SNAP) x = free.x;
	    if(free.y - y <= SNAP) y = free.y;
	    fx = (free.x > 0) ? ((double)x / free.x) : 0;
	    fy = (free.y > 0) ? ((double)y / free.y) : 0;
	    custom = true;
	    place();
	    placedeps();
	}
    }

    public boolean mouseup(MouseUpEvent ev) {
	if(drag != null) {
	    drag.remove();
	    drag = null;
	    save();
	    return(true);
	}
	return(super.mouseup(ev));
    }

    /* In edit mode the whole module is a drag handle; children get no input. */
    public boolean mousewheel(MouseWheelEvent ev) {
	return(editing || super.mousewheel(ev));
    }

    public Object tooltip(Coord c, Widget prev) {
	if(editing) {
	    StringBuilder buf = new StringBuilder(title);
	    if(anchor != null)
		buf.append(" - drag along the edges of the ").append(anchor.title.toLowerCase());
	    else
		buf.append(" - drag to move");
	    if(hasgrip())
		buf.append(", drag the corner to resize");
	    if((anchor == null) && (content instanceof Orientable))
		buf.append(", right-click to turn ").append(vertical ? "horizontal" : "vertical");
	    return(buf.toString());
	}
	return(super.tooltip(c, prev));
    }

    public void destroy() {
	synchronized(all) {all.remove(this);}
	super.destroy();
    }
}
