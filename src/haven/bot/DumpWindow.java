package haven.bot;

import haven.*;

/**
 * Edits the dump list (DumpList): items that, rather than going to
 * overflow storage, are dropped on the ground in the nearest Dumping
 * zone by the deposit bot. Opened from Options > Custom settings.
 */
public class DumpWindow extends Window {
    private static DumpWindow open = null;

    private DumpWindow() {
	super(Coord.z, "Dump list", true);
	int w = UI.scale(330);
	Widget prev = add(new Label("Items here are dropped on the ground in the nearest"), 0, 0);
	prev = add(new Label("Dumping zone instead of going to overflow storage,"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("when they have no area of their own or it is full."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Give an area the Dumping zone role in Bots > Areas."), prev.pos("bl").adds(0, 2));
	((Label)prev).setcolor(Theme.TEXTDIM);
	DumpList dl = DumpList.get();
	add(new ItemList(dl.items, "Dump", Coord.of(w, UI.scale(220)), dl::save), prev.pos("bl").adds(0, 10));
	pack();
    }

    /** Opens the window in gui, or brings it to the front. */
    public static void open(GameUI gui) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = gui.add(new DumpWindow(), Utils.getprefc("wndc-dumplist", UI.scale(320, 180)));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-dumplist", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate"))
	    return;
	super.wdgmsg(sender, msg, args);
    }
}
