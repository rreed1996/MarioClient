package haven.bot;

import haven.*;

/* Edits the swill list. */
public class SwillWindow extends Window {
    private static SwillWindow open = null;

    private SwillWindow() {
	super(Coord.z, "Swill list", true);
	int w = UI.scale(330);
	Widget prev = add(new Label("Surplus of these items goes to swill: what is above an"), 0, 0);
	prev = add(new Label("area's keep amount, and what no longer fits its area."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Each Swill area has a Min q (Bots > Areas). A copy goes to"), prev.pos("bl").adds(0, 8));
	prev = add(new Label("the Swill area with the highest Min q it meets, and is"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("dumped below every one."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Give an area with the trough and cisterns the Swill role."), prev.pos("bl").adds(0, 8));
	((Label)prev).setcolor(Theme.TEXTDIM);
	SwillList dl = SwillList.get();
	add(new ItemList(dl.items, "Swill", Coord.of(w, UI.scale(220)), dl::save), prev.pos("bl").adds(0, 10));
	pack();
    }

    /* Opens the window in gui, or brings it to the front. */
    public static void open(GameUI gui) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.fit(gui.add(new SwillWindow(), Utils.getprefc("wndc-swilllist", UI.scale(320, 180))));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-swilllist", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
