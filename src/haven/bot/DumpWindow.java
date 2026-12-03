package haven.bot;

import haven.*;

/**
 * Edits the dump list (DumpList): items that are dropped on the ground in
 * the nearest Dumping zone by the deposit bot instead of being stored.
 * Opened from Options > Custom settings.
 *
 * Each item can have a quality cut-off (click it, type a number, Set):
 * copies below it are dumped first, even if the item has an area of its
 * own; better ones are stored as usual. Without a cut-off the item is
 * dumped only when it would otherwise go to overflow.
 */
public class DumpWindow extends Window {
    private static DumpWindow open = null;
    private final ItemList list;
    private final Label selname;
    private final TextEntry qin;

    private DumpWindow() {
	super(Coord.z, "Dump list", true);
	int w = UI.scale(330);
	Widget prev = add(new Label("Items here are dropped on the ground in the nearest"), 0, 0);
	prev = add(new Label("Dumping zone instead of going to overflow storage,"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("when they have no area of their own or it is full."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Click an item to set a quality cut-off: copies below it"), prev.pos("bl").adds(0, 8));
	prev = add(new Label("are always dumped, better ones are stored as usual."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Give an area the Dumping zone role in Bots > Areas."), prev.pos("bl").adds(0, 8));
	((Label)prev).setcolor(Theme.TEXTDIM);
	DumpList dl = DumpList.get();
	list = add(new ItemList(dl.items, "Dump", Coord.of(w, UI.scale(220)), dl::save) {
		protected String badge(String entry) {
		    int c = DumpList.cutoff(entry);
		    return((c > 0) ? ("<" + c) : null);
		}
		protected void selected(int i) {
		    showsel();
		}
	    }, prev.pos("bl").adds(0, 10));
	int y = list.c.y + list.sz.y + UI.scale(8);
	selname = add(new Label("Click an item above to set its cut-off."), 0, y + UI.scale(4));
	y += UI.scale(24);
	add(new Label("Dump below quality:"), 0, y + UI.scale(4));
	qin = add(new TextEntry(UI.scale(50), ""), UI.scale(130), y + UI.scale(1));
	add(new Button(UI.scale(60), "Set", () -> setcut(parse(qin.text()))), UI.scale(190), y);
	add(new Button(UI.scale(70), "Clear", () -> setcut(0)), UI.scale(256), y)
	    .settip("No cut-off: dump this item only when it would otherwise go to overflow");
	pack();
    }

    private static int parse(String s) {
	try {
	    return(Math.max(0, Integer.parseInt(s.trim())));
	} catch(NumberFormatException e) {
	    return(-1);
	}
    }

    private void showsel() {
	int i = list.sel;
	if((i < 0) || (i >= list.items.size())) {
	    selname.settext("Click an item above to set its cut-off.");
	    qin.settext("");
	    return;
	}
	String e = list.items.get(i);
	int c = DumpList.cutoff(e);
	String p = Areas.itempat(e);
	selname.settext(p.substring(p.lastIndexOf('/') + 1) + ": " +
			((c > 0) ? ("copies below q" + c + " are always dumped") : "dumped only when it would go to overflow"));
	qin.settext((c > 0) ? Integer.toString(c) : "");
    }

    private void setcut(int q) {
	int i = list.sel;
	if((i < 0) || (i >= list.items.size()) || (q < 0))
	    return;
	list.items.set(i, DumpList.withcutoff(list.items.get(i), q));
	DumpList.get().save();
	showsel();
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
	if((sender instanceof TextEntry) && (msg == "activate")) {
	    if(sender == qin)
		setcut(parse(qin.text()));
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
