package haven.bot;

import haven.*;
import java.util.*;

/* The item groups learned from craft windows: groups on the left, the chosen group's items on the right. */
public class ItemGroupsWindow extends Window {
    private static ItemGroupsWindow open = null;
    private static final int ROWS = 18;
    private final Widget body;
    private String sel = null;
    private int gtop = 0, mtop = 0;

    public static void open(Widget from) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.fit(from.ui.root.add(new ItemGroupsWindow(), Utils.getprefc("wndc-itemgroups", UI.scale(340, 160))));
    }

    private ItemGroupsWindow() {
	super(Coord.z, "Item groups", true);
	Widget prev = add(new Label("Groups the game uses in recipes (Any String...), learned when a craft window"), 0, 0);
	prev = add(new Label("is open: each item it marks joins the group. Use them in Put and Take lists."), prev.pos("bl").adds(0, 2));
	body = add(new Widget(UI.scale(560, 26 * ROWS + 40)), prev.pos("bl").adds(0, 10));
	rebuild();
	pack();
    }

    private void rebuild() {
	for(Widget w : new ArrayList<>(body.children(Widget.class))) {
	    if(w.parent == body)
		w.reqdestroy();
	}
	List<RecipeGroups.Group> gs = RecipeGroups.all();
	if((sel == null) && !gs.isEmpty())
	    sel = gs.get(0).res;
	int rh = UI.scale(26), lw = UI.scale(220), rx = lw + UI.scale(20);
	body.add(new Label("Groups", Theme.capf), 0, 0);
	if(gs.isEmpty())
	    body.add(new Label("None yet: open a recipe that asks for \"Any ...\" with such items carried."), 0, UI.scale(24));
	int y = UI.scale(24);
	for(int i = gtop; (i < gs.size()) && (i < gtop + ROWS); i++) {
	    RecipeGroups.Group g = gs.get(i);
	    String t = "Any " + g.name + " (" + g.members.size() + ")";
	    body.add(new Button(lw, (g.res.equals(sel) ? "> " : "") + t, false).action(() -> {sel = g.res; mtop = 0; rebuild();}), 0, y);
	    y += rh;
	}
	if(gs.size() > ROWS)
	    pager(0, y, () -> {gtop = Math.max(0, gtop - ROWS); rebuild();}, () -> {if(gtop + ROWS < gs.size()) gtop += ROWS; rebuild();});
	RecipeGroups.Group g = (sel == null) ? null : RecipeGroups.get(sel);
	if(g == null)
	    return;
	body.add(new Label("Items in Any " + g.name, Theme.capf), rx, 0);
	List<String> ms = new ArrayList<>(g.members);
	y = UI.scale(24);
	for(int i = mtop; (i < ms.size()) && (i < mtop + ROWS - 1); i++) {
	    String m = ms.get(i);
	    body.add(new Label(itemname(m)), rx, y + UI.scale(4)).settip(m);
	    body.add(new Button(UI.scale(80), "Remove", false).action(() -> {
			RecipeGroups.remove(g.res, m);
			rebuild();
		    }), rx + UI.scale(190), y);
	    y += rh;
	}
	if(ms.size() > ROWS - 1)
	    pager(rx, y, () -> {mtop = Math.max(0, mtop - (ROWS - 1)); rebuild();}, () -> {if(mtop + ROWS - 1 < ms.size()) mtop += ROWS - 1; rebuild();});
	body.add(new Button(UI.scale(160), "Forget this group", false).action(() -> {
		    RecipeGroups.forget(g.res);
		    sel = null;
		    rebuild();
		}), rx, UI.scale(26 * ROWS + 14));
    }

    private void pager(int x, int y, Runnable up, Runnable down) {
	body.add(new Button(UI.scale(60), "Up", false).action(up), x, y);
	body.add(new Button(UI.scale(60), "Down", false).action(down), x + UI.scale(66), y);
    }

    /* The item's name from the catalog, else its short resource name. */
    static String itemname(String res) {
	try {
	    Map<String, Object> e = Ledger.items().get(res);
	    if((e != null) && (e.get("name") instanceof String))
		return((String)e.get("name"));
	} catch(RuntimeException e) {
	}
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-itemgroups", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
