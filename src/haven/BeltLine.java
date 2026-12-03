package haven;

/**
 * MarioClient: the equipped belt's contents, always shown, as one line of
 * slots (owner; Nurgling shows it like this too) instead of the game's box
 * shaped window. It is a HUD module, so it can be moved, and turned
 * vertical by right-clicking it in Edit HUD mode.
 *
 * The belt's real inventory stays where the game keeps it (in its own,
 * usually hidden, contents window); this only shows it differently. Slot i
 * of the line is the belt's square (i % width, i / width). Clicks, item
 * use and tooltips go to the item in that square, and a held item dropped
 * on a slot goes into that square.
 */
public class BeltLine extends Widget implements DTarget, HudModule.Orientable {
    private boolean vertical = false;
    private Inventory inv = null;
    private int n = 0;

    public BeltLine() {
	super(Inventory.sqsz.add(1, 1));
    }

    public void vertical(boolean v) {
	vertical = v;
	relayout();
    }

    /** The equipped belt's inventory, or null. */
    private Inventory find() {
	GameUI gui = getparent(GameUI.class);
	if(gui == null)
	    return(null);
	for(GItem.ContentsWindow cw : gui.children(GItem.ContentsWindow.class)) {
	    if(!(cw.inv instanceof Inventory) || (cw.cont.getparent(Equipory.class) == null))
		continue;
	    try {
		if(cw.cont.resource().name.contains("belt"))
		    return((Inventory)cw.inv);
	    } catch(Loading l) {
	    }
	}
	return(null);
    }

    private void relayout() {
	int k = Math.max(n, 1);
	Coord step = Inventory.sqsz;
	resize(vertical ? Coord.of(step.x + 1, (step.y * k) + 1) : Coord.of((step.x * k) + 1, step.y + 1));
    }

    public void tick(double dt) {
	super.tick(dt);
	Inventory ni = find();
	int nn = ((ni == null) || (ni.isz == null)) ? 0 : (ni.isz.x * ni.isz.y);
	inv = ni;
	if(nn != n) {
	    n = nn;
	    relayout();
	}
    }

    private Coord pos(int i) {
	return(vertical ? Coord.of(0, i * Inventory.sqsz.y) : Coord.of(i * Inventory.sqsz.x, 0));
    }

    private int slotat(Coord c) {
	int i = vertical ? (c.y / Inventory.sqsz.y) : (c.x / Inventory.sqsz.x);
	return(((i >= 0) && (i < n) && c.isect(Coord.z, sz)) ? i : -1);
    }

    private Coord grid(int i) {
	return(Coord.of(i % inv.isz.x, i / inv.isz.x));
    }

    private int index(WItem w) {
	Coord g = w.c.sub(1, 1).div(Inventory.sqsz);
	return((g.y * inv.isz.x) + g.x);
    }

    private WItem itemat(int i) {
	if((inv == null) || (i < 0))
	    return(null);
	for(WItem w : inv.children(WItem.class)) {
	    if(index(w) == i)
		return(w);
	}
	return(null);
    }

    public void draw(GOut g) {
	if(inv == null) {
	    /* No belt on: one dim slot, so the module can still be found and moved. */
	    g.chcolor(255, 255, 255, 96);
	    g.image(Inventory.invsq, Coord.z);
	    g.chcolor();
	    return;
	}
	for(int i = 0; i < n; i++)
	    g.image(Inventory.invsq, pos(i));
	for(WItem w : inv.children(WItem.class)) {
	    int i = index(w);
	    if((i >= 0) && (i < n))
		w.draw(g.reclip(pos(i).add(1, 1), w.sz));
	}
    }

    public boolean mousedown(MouseDownEvent ev) {
	int i = slotat(ev.c);
	WItem w = itemat(i);
	if(w != null)
	    return(w.mousedown(ev.derive(ev.c.sub(pos(i).add(1, 1)))));
	return(super.mousedown(ev));
    }

    public Object tooltip(Coord c, Widget prev) {
	int i = slotat(c);
	WItem w = itemat(i);
	if(w != null)
	    return(w.tooltip(c.sub(pos(i).add(1, 1)), prev));
	return(super.tooltip(c, prev));
    }

    public boolean drop(Coord cc, Coord ul) {
	int i = slotat(cc);
	if((inv == null) || (i < 0))
	    return(false);
	inv.wdgmsg("drop", grid(i));
	return(true);
    }

    public boolean iteminteract(Coord cc, Coord ul) {
	int i = slotat(cc);
	WItem w = itemat(i);
	if(w != null)
	    return(w.iteminteract(cc.sub(pos(i).add(1, 1)), ul));
	return(false);
    }
}
