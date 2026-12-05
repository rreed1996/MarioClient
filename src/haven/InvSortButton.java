package haven;

/**
 * MarioClient: the Sort button on a window that holds an inventory (owner:
 * one on each inventory window, sorting only that inventory; see
 * haven.bot.InvSort). Added beside the inventory when it joins a window
 * (Inventory.added); it sits under the inventory's left end, or to its
 * right if something else is there, and the window grows to hold it.
 * Switch: Options > Custom settings > Items (pref mc-sortbtn).
 */
public class InvSortButton extends Button {
    private final Inventory inv;
    private Coord lastc = null, lastsz = null;
    private boolean lastshow = true;
    private int packs = 0;

    /** Called when inv has been added to its parent. */
    public static void attach(Inventory inv) {
	Widget p = inv.parent;
	/* Only plain windows: not the pop-up contents of a belt or a stack. */
	if(!(p instanceof Window) || (p instanceof GItem.ContentsWindow))
	    return;
	p.add(new InvSortButton(inv), spot(inv, false));
    }

    private InvSortButton(Inventory inv) {
	super(UI.scale(44), "Sort", false);
	this.inv = inv;
	settip("Sort this inventory: by name, best quality first, from the top-left.\nBigger items stay where they are.");
    }

    private static Coord spot(Inventory inv, boolean right) {
	return(right ? inv.c.add(inv.sz.x + UI.scale(3), 0) : inv.c.add(0, inv.sz.y + UI.scale(3)));
    }

    private boolean blocked(Coord c) {
	for(Widget w = parent.child; w != null; w = w.next) {
	    if((w == this) || (w == inv) || !w.visible() || (w instanceof Window.Deco))
		continue;
	    if((c.x < w.c.x + w.sz.x) && (w.c.x < c.x + sz.x) && (c.y < w.c.y + w.sz.y) && (w.c.y < c.y + sz.y))
		return(true);
	}
	return(false);
    }

    public void click() {
	GameUI gui = getparent(GameUI.class);
	if(gui != null)
	    haven.bot.InvSort.start(gui, inv);
    }

    public void tick(double dt) {
	super.tick(dt);
	if(inv.parent != parent) {
	    reqdestroy();
	    return;
	}
	boolean show = ItemTweaks.sortbtn;
	if(!inv.c.equals(lastc) || !inv.sz.equals(lastsz) || (show != lastshow)) {
	    lastc = inv.c;
	    lastsz = inv.sz;
	    lastshow = show;
	    Coord c = spot(inv, false);
	    if(blocked(c))
		c = spot(inv, true);
	    if(blocked(c))
		show = false;
	    move(c);
	    show(show);
	    packs = 0;
	}
	/* Grow the window if the button sticks out of it. */
	if(visible() && (packs < 3) && (parent instanceof Window)) {
	    Coord in = ((Window)parent).csz();
	    if((c.x + sz.x > in.x) || (c.y + sz.y > in.y)) {
		packs++;
		parent.pack();
	    }
	}
    }
}
