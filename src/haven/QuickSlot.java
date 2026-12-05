package haven;

/**
 * MarioClient: one equipment slot shown on the HUD (owner, 2026-12-05:
 * quick slots as the other clients have, every slot its own piece that can
 * be switched on and moved). It shows what is worn in slot ep of the
 * character's Equipory; clicks, tooltips and item use go to that item, and
 * a held item clicked onto it is put on in that slot. Modules "eq<ep>" in
 * MarioHud; switches on Options > Custom settings > Items.
 */
public class QuickSlot extends Widget implements DTarget {
    public final int ep;

    public QuickSlot(int ep) {
	super(Inventory.invsq.sz());
	this.ep = ep;
    }

    /** The slot's name as the equipment window shows it. */
    public static String name(int ep) {
	if((ep < Equipory.etts.length) && (Equipory.etts[ep] != null))
	    return(Equipory.etts[ep].text);
	return("Slot " + ep);
    }

    private Equipory equ() {
	GameUI gui = getparent(GameUI.class);
	return((gui == null) ? null : haven.bot.EquipSets.own(gui));
    }

    private WItem item() {
	Equipory e = equ();
	if(e == null)
	    return(null);
	Coord at = Equipory.ecoords[ep].add(1, 1);
	for(Widget w = e.child; w != null; w = w.next) {
	    if((w instanceof WItem) && w.c.equals(at))
		return((WItem)w);
	}
	return(null);
    }

    public void draw(GOut g) {
	g.image(Inventory.invsq, Coord.z);
	WItem w = item();
	if(w != null) {
	    w.draw(g.reclip(Coord.of(1, 1), w.sz));
	} else if(Equipory.ebgs[ep] != null) {
	    g.image(Equipory.ebgs[ep], Coord.z);
	}
    }

    public boolean mousedown(MouseDownEvent ev) {
	WItem w = item();
	if(w != null)
	    return(w.mousedown(ev.derive(ev.c.sub(1, 1))));
	return(super.mousedown(ev));
    }

    public Object tooltip(Coord c, Widget prev) {
	WItem w = item();
	if(w != null)
	    return(w.tooltip(c.sub(1, 1), prev));
	return(name(ep));
    }

    public boolean drop(Coord cc, Coord ul) {
	Equipory e = equ();
	if(e == null)
	    return(false);
	e.wdgmsg("drop", ep);
	return(true);
    }

    public boolean iteminteract(Coord cc, Coord ul) {
	WItem w = item();
	if(w != null)
	    return(w.iteminteract(cc.sub(1, 1), ul));
	return(false);
    }
}
