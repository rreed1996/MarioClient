package haven.bot;

import haven.*;

/**
 * Edits the swill list (SwillList): farming surplus that the swill bot and
 * deposit pour into the trough of the Swill area (owner). Opened from
 * Options > Custom settings.
 *
 * Each item can have a minimum quality (click it, type a number, Set):
 * copies below it never go to swill and are dumped instead (low-quality
 * feed lowers the animals' quality).
 */
public class SwillWindow extends Window {
    private static SwillWindow open = null;
    private final ItemList list;
    private final Label selname;
    private final TextEntry qin;

    private SwillWindow() {
	super(Coord.z, "Swill list", true);
	int w = UI.scale(330);
	Widget prev = add(new Label("Surplus of these items goes into the trough of the"), 0, 0);
	prev = add(new Label("nearest Swill area: what is above an area's keep amount,"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("and what no longer fits its area (before overflow)."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Click an item to set a minimum quality: copies below it"), prev.pos("bl").adds(0, 8));
	prev = add(new Label("never go to swill and are dumped instead."), prev.pos("bl").adds(0, 2));
	prev = add(new Label("Give an area with the trough and cisterns the Swill role."), prev.pos("bl").adds(0, 8));
	((Label)prev).setcolor(Theme.TEXTDIM);
	SwillList dl = SwillList.get();
	list = add(new ItemList(dl.items, "Swill", Coord.of(w, UI.scale(220)), dl::save) {
		protected String badge(String entry) {
		    int c = SwillList.minq(entry);
		    return((c > 0) ? (">=" + c) : null);
		}
		protected void selected(int i) {
		    showsel();
		}
	    }, prev.pos("bl").adds(0, 10));
	int y = list.c.y + list.sz.y + UI.scale(8);
	selname = add(new Label("Click an item above to set its minimum quality."), 0, y + UI.scale(4));
	y += UI.scale(24);
	add(new Label("Swill from quality:"), 0, y + UI.scale(4));
	qin = add(new TextEntry(UI.scale(50), ""), UI.scale(130), y + UI.scale(1));
	add(new Button(UI.scale(60), "Set", () -> setcut(parse(qin.text()))), UI.scale(190), y);
	add(new Button(UI.scale(70), "Clear", () -> setcut(0)), UI.scale(256), y)
	    .settip("No minimum: any quality of this item goes to swill");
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
	    selname.settext("Click an item above to set its minimum quality.");
	    qin.settext("");
	    return;
	}
	String e = list.items.get(i);
	int c = SwillList.minq(e);
	String p = Areas.itempat(e);
	selname.settext(p.substring(p.lastIndexOf('/') + 1) + ": " +
			((c > 0) ? ("only q" + c + " and up goes to swill, the rest is dumped") : "any quality goes to swill"));
	qin.settext((c > 0) ? Integer.toString(c) : "");
    }

    private void setcut(int q) {
	int i = list.sel;
	if((i < 0) || (i >= list.items.size()) || (q < 0))
	    return;
	list.items.set(i, SwillList.withminq(list.items.get(i), q));
	SwillList.get().save();
	showsel();
    }

    /** Opens the window in gui, or brings it to the front. */
    public static void open(GameUI gui) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = gui.add(new SwillWindow(), Utils.getprefc("wndc-swilllist", UI.scale(320, 180)));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-swilllist", this.c);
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
