package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/**
 * Manage saved areas: draw new ones on the map, give them roles and
 * item lists, redraw, hide, recolor, delete, or travel to them.
 * Opened from the bot menu's "Areas" button or ":bot areas".
 */
public class AreaWindow extends Window {
    private static final int ROWS = 10;
    private static final Color[] COLORS = {
	new Color(230, 200, 60), new Color(80, 200, 90), new Color(70, 150, 230), new Color(220, 90, 70),
	new Color(170, 100, 220), new Color(60, 200, 200), new Color(230, 140, 40), new Color(200, 200, 200),
    };

    private final BotManager mgr;
    private final int W = UI.scale(400);
    private final TextEntry newname;
    private final Button showbtn;
    private Widget list, editor;
    private final Coord listc;
    private int page = 0;
    private Areas.Area sel = null;
    private int seenver = -1;
    private int confirmdel = -1;

    public AreaWindow(BotManager mgr) {
	super(Coord.z, "Areas", true);
	this.mgr = mgr;
	int bw = UI.scale(90), y = 0;
	add(new Label("New area name:"), 0, y + UI.scale(3));
	newname = add(new TextEntry(UI.scale(150), ""), UI.scale(95), y);
	add(new Button(bw, "Draw new", () -> mgr.newarea(newname.text().trim(), a -> {select(a); newname.settext("");})),
	    UI.scale(95) + UI.scale(155), y - UI.scale(2));
	y += UI.scale(28);
	showbtn = add(new Button(UI.scale(160), "", () -> mgr.overlays.setenabled(!mgr.overlays.enabled)), 0, y);
	add(new Label("Roles: crop:Name  seed:Name  trough  storage  water"), UI.scale(170), y + UI.scale(4));
	y += UI.scale(30);
	listc = Coord.of(0, y);
	rebuild();
    }

    private void select(Areas.Area a) {
	sel = a;
	confirmdel = -1;
	seenver = -1;
    }

    private static String trunc(String s, int n) {
	return((s.length() > n) ? (s.substring(0, n - 1) + "…") : s);
    }

    private void rebuild() {
	if(list != null) list.destroy();
	if(editor != null) editor.destroy();
	List<Areas.Area> all = mgr.areas.all();
	if((sel != null) && (mgr.areas.get(sel.id) == null))
	    sel = null;
	int pages = Math.max(1, (all.size() + ROWS - 1) / ROWS);
	page = Utils.clip(page, 0, pages - 1);

	list = add(new Widget(Coord.of(W, 0)), listc);
	int y = 0, bw = UI.scale(44);
	if(all.isEmpty()) {
	    list.add(new Label("No areas yet. Type a name above and click \"Draw new\"."), 0, y);
	    y += UI.scale(18);
	}
	for(int i = page * ROWS; i < Math.min(all.size(), (page + 1) * ROWS); i++) {
	    Areas.Area a = all.get(i);
	    String mark = (sel != null) && (sel.id == a.id) ? "▶ " : "";
	    Label l = list.add(new Label(trunc(mark + a.describe() + (a.hidden ? " (hidden)" : ""), 46)), 0, y + UI.scale(4));
	    l.setcolor(a.color);
	    list.add(new Button(bw, "Edit", () -> select(a)), W - 3 * (bw + 2), y);
	    list.add(new Button(bw, "Go", () -> mgr.startjob("goto area=" + a.id)), W - 2 * (bw + 2), y);
	    list.add(new Button(bw, (confirmdel == a.id) ? "Sure?" : "Del", () -> {
			if(confirmdel == a.id) {
			    mgr.areas.remove(a);
			    confirmdel = -1;
			} else {
			    confirmdel = a.id;
			    seenver = -1;
			}
		}), W - (bw + 2), y);
	    y += UI.scale(24);
	}
	if(pages > 1) {
	    list.add(new Button(UI.scale(30), "<", () -> {page--; seenver = -1;}), 0, y);
	    list.add(new Label(String.format("Page %d/%d", page + 1, pages)), UI.scale(40), y + UI.scale(4));
	    list.add(new Button(UI.scale(30), ">", () -> {page++; seenver = -1;}), UI.scale(110), y);
	    y += UI.scale(26);
	}
	list.resize(Coord.of(W, y));

	editor = add(new Widget(Coord.of(W, 0)), listc.add(0, y + UI.scale(6)));
	if(sel != null)
	    buildeditor(editor, sel);
	editor.pack();
	editor.resize(Coord.of(W, editor.sz.y));
	pack();
    }

    private void buildeditor(Widget ed, Areas.Area a) {
	int y = 0, lw = UI.scale(80), ew = W - lw;
	ed.add(new Label("Editing: " + trunc(a.name, 40)), 0, y);
	y += UI.scale(20);
	ed.add(new Label("Name:"), 0, y + UI.scale(3));
	TextEntry name = ed.add(new TextEntry(ew, a.name), lw, y);
	y += UI.scale(24);
	ed.add(new Label("Roles:"), 0, y + UI.scale(3));
	TextEntry specs = ed.add(new TextEntry(ew, String.join(" ", a.specs)), lw, y);
	y += UI.scale(24);
	ed.add(new Label("Put items:"), 0, y + UI.scale(3));
	TextEntry put = ed.add(new TextEntry(ew, String.join(", ", a.put)), lw, y);
	y += UI.scale(24);
	ed.add(new Label("Take items:"), 0, y + UI.scale(3));
	TextEntry take = ed.add(new TextEntry(ew, String.join(", ", a.take)), lw, y);
	y += UI.scale(22);
	ed.add(new Label("e.g. roles \"crop:Carrot\"; put \"Straw, Flax Fibres\" (comma-separated)"), 0, y);
	y += UI.scale(20);
	int bw = UI.scale(76), x = 0;
	ed.add(new Button(bw, "Save", () -> {
		    mgr.areas.edit(a, name.text(), specs.text(), put.text(), take.text());
		    mgr.log("Saved area " + a.describe());
	    }), x, y); x += bw + 4;
	ed.add(new Button(bw, "Redraw", () -> mgr.redrawarea(a)), x, y); x += bw + 4;
	ed.add(new Button(bw, a.hidden ? "Show" : "Hide", () -> {a.hidden = !a.hidden; mgr.areas.save();}), x, y); x += bw + 4;
	ed.add(new Button(bw, "Color", () -> {
		    int i = 0;
		    for(; i < COLORS.length; i++) if(COLORS[i].equals(a.color)) break;
		    a.color = COLORS[(i + 1) % COLORS.length];
		    mgr.areas.save();
	    }), x, y); x += bw + 4;
	ed.add(new Button(bw, "Close", () -> {sel = null; seenver = -1;}), x, y);
    }

    private double lastupd = 0;
    public void tick(double dt) {
	super.tick(dt);
	showbtn.change(mgr.overlays.enabled ? "Show on map: ON" : "Show on map: off");
	if((lastupd += dt) < 0.3)
	    return;
	lastupd = 0;
	int v = mgr.areas.version();
	if(v != seenver) {
	    seenver = v;
	    rebuild();
	}
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-botareas", this.c);
	    reqdestroy();
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate"))
	    return;
	super.wdgmsg(sender, msg, args);
    }
}
