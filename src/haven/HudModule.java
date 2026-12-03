package haven;

import java.awt.Color;
import java.util.*;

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
 * In edit mode (see HudModule.editing) modules show their outline and
 * name, can be dragged (snapping to edges), and resizable ones (the
 * minimap) can be resized from the bottom-right grip. Outside edit mode
 * they behave like the normal HUD.
 *
 * Saved in the client's preferences as "hud-ID" = "fx,fy[,w,h]".
 */
public class HudModule extends Widget {
    public static boolean editing = false;
    public static final List<HudModule> all = new ArrayList<>();

    public final String id, title;
    public final boolean framed;
    public Widget content;
    public Coord minsz = null, maxsz = null;   /* non-null: content is resizable */
    private double fx, fy;
    private final double dfx, dfy;
    /* Until the user moves a module it sits at its default spot, which can
     * depend on other modules (e.g. map buttons above the minimap). */
    public java.util.function.Function<HudModule, Coord> defpos = null;
    private boolean custom = false;
    private final int pad;
    private boolean usershow = true;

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
	synchronized(all) {all.add(this);}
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

    /** Puts w in this module (replacing any previous content). */
    public <T extends Widget> T set(T w) {
	if((content != null) && (content.parent == this))
	    content.reqdestroy();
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

    /** Position from the saved fractions and the current screen size. */
    public void place() {
	if(parent == null)
	    return;
	Coord free = parent.sz.sub(sz);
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

    /** Re-places modules still at their default spot (they may depend on this one). */
    private void placedeps() {
	synchronized(all) {
	    for(HudModule m : all) {
		if((m != this) && (m.parent == parent) && !m.custom)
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
	flushprefs();
    }

    /* Write preferences to disk right away, so a layout survives a crash. */
    private static void flushprefs() {
	try {
	    Utils.prefs().flush();
	} catch(Exception e) {
	}
    }

    /** Puts this module back at its default place and size. */
    public void reset(Coord defsz) {
	fx = dfx; fy = dfy;
	custom = false;
	Utils.setpref("hud-" + id, null);
	flushprefs();
	if((minsz != null) && (content != null) && (defsz != null))
	    content.resize(defsz);
	fit();
    }

    /** Shows/hides with the HUD visibility toggle, remembering the user's own choice. */
    public void hudshow(boolean v) {
	show(v && usershow);
    }

    /* ---------------------------------------------------------------- */
    /* Drawing                                                           */
    /* ---------------------------------------------------------------- */

    private Text ttl = null;
    private static final Color EDITFILL = new Color(120, 170, 255, 40);
    private static final Color EDITLINE = new Color(150, 190, 255, 230);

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
	    if(ttl == null)
		ttl = Theme.capf.render(title);
	    Coord tc = sz.sub(ttl.sz()).div(2);
	    g.chcolor(0, 0, 0, 170);
	    g.frect(tc.sub(UI.scale(4), UI.scale(2)), ttl.sz().add(UI.scale(8), UI.scale(4)));
	    g.chcolor();
	    g.image(ttl.tex(), tc);
	    if(minsz != null)
		Theme.sizer(g, sz);
	}
    }

    /* ---------------------------------------------------------------- */
    /* Edit mode: drag and resize                                        */
    /* ---------------------------------------------------------------- */

    private UI.Grab drag = null;
    private boolean sizing = false;
    private Coord dragoff, sizeorig, dragorig;
    private static final int SNAP = UI.scale(16);

    private boolean ingrip(Coord c) {
	int s = UI.scale(16);
	return((minsz != null) && (c.x >= sz.x - s) && (c.y >= sz.y - s));
    }

    public boolean mousedown(MouseDownEvent ev) {
	if(!editing)
	    return(super.mousedown(ev));
	if(ev.b != 1)
	    return(true);
	raise();
	sizing = ingrip(ev.c);
	dragoff = ev.c;
	dragorig = ui.mc;
	sizeorig = (content != null) ? content.sz : Coord.z;
	drag = ui.grabmouse(this);
	return(true);
    }

    public void mousemove(MouseMoveEvent ev) {
	if(drag == null) {
	    super.mousemove(ev);
	    return;
	}
	if(sizing) {
	    Coord nsz = sizeorig.add(ui.mc.sub(dragorig));
	    nsz = Coord.of(Utils.clip(nsz.x, minsz.x, maxsz.x), Utils.clip(nsz.y, minsz.y, maxsz.y));
	    if(content != null)
		content.resize(nsz);
	    fit();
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
	if(editing)
	    return((minsz != null) ? (title + " - drag to move, drag the corner to resize") : (title + " - drag to move"));
	return(super.tooltip(c, prev));
    }

    public void destroy() {
	synchronized(all) {all.remove(this);}
	super.destroy();
    }
}
