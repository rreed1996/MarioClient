package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/**
 * The cookbook window (owner): every recorded recipe, searchable by name or
 * ingredient and FEP filters (see Cookbook.search), sorted by total FEPs,
 * FEPs per hunger, or one FEP (+1, or +2 with the box ticked); a selected
 * recipe shows its ingredients, FEPs (at q10), energy and hunger, with a
 * favourite toggle and a note. Opened from the bot bar (Tools) and
 * Options > Custom settings.
 */
public class CookbookWindow extends Window {
    private static CookbookWindow open = null;
    private static final Text.Foundry rowf = new Text.Foundry(Theme.uifont, 12, Theme.TEXT).aa(true);
    private static final Text.Foundry dimf = new Text.Foundry(Theme.uifont, 11, Theme.TEXTDIM).aa(true);
    private static final Color FAV = new Color(230, 230, 236), SEL = new Color(70, 80, 94, 200), HOV = new Color(255, 255, 255, 18);
    private static final String[] STATS = {"str", "agi", "int", "con", "per", "cha", "dex", "wil", "psy"};

    private final TextEntry search, note;
    private final Scrollbar sb;
    private final CheckBox two, favonly;
    private final Label count, detail1, detail2, detail3;
    private final Button favbtn;
    private final Coord lul, lsz;
    private final int RH = UI.scale(34);
    private List<Cookbook.Recipe> shown = new ArrayList<>();
    private String sortby = "total", lastq = null;
    private Cookbook.Recipe sel = null;
    private int lastsize = -1;
    private Coord mc = Coord.of(-1, -1);
    private final Map<String, Tex> tc = new HashMap<>();

    private CookbookWindow() {
	super(Coord.z, "Cookbook", true);
	int w = UI.scale(600);
	add(new Label("Search:"), 0, UI.scale(4));
	search = add(new TextEntry(UI.scale(300), ""), UI.scale(54), 0);
	search.settip("Name or ingredient; from:carrot (ingredient only); str2>3 (FEP value); int>50% (share); fav");
	favonly = add(new CheckBox("Favourites only") {
		public void set(boolean v) {a = v; refilter();}
	    }, UI.scale(366), UI.scale(3));
	count = add(new Label(""), UI.scale(500), UI.scale(4));
	int y = UI.scale(28);
	add(new Label("Sort:"), 0, y + UI.scale(4));
	int x = UI.scale(40);
	x = sortbtn("Total", "total", x, y);
	x = sortbtn("Per hunger", "hunger", x, y);
	for(String s : STATS)
	    x = sortbtn(s.substring(0, 1).toUpperCase() + s.substring(1), s, x, y);
	two = add(new CheckBox("+2") {
		public void set(boolean v) {a = v; refilter();}
	    }, x + UI.scale(4), y + UI.scale(3));
	two.settip("Sort by the +2 FEP of the stat instead of +1");
	lul = Coord.of(0, y + UI.scale(30));
	lsz = Coord.of(w - UI.scale(16), RH * 9);
	sb = add(new Scrollbar(lsz.y, 0, 0), lul.x + lsz.x + UI.scale(2), lul.y);
	y = lul.y + lsz.y + UI.scale(8);
	detail1 = add(new Label(""), 0, y);
	detail2 = add(new Label(""), 0, y + UI.scale(18));
	detail3 = add(new Label(""), 0, y + UI.scale(36));
	y += UI.scale(60);
	favbtn = add(new Button(UI.scale(120), "Favourite", false).action(() -> {
		    if(sel != null) {
			Cookbook.setfav(sel, !sel.fav);
			showsel();
		    }
		}), 0, y);
	add(new Label("Note:"), UI.scale(130), y + UI.scale(4));
	note = add(new TextEntry(UI.scale(340), ""), UI.scale(170), y + UI.scale(1));
	add(new Button(UI.scale(70), "Save note", false).action(this::savenote), UI.scale(516), y);
	resize(Coord.of(w, y + UI.scale(30)));
	refilter();
	showsel();
    }

    private int sortbtn(String label, String key, int x, int y) {
	int bw = UI.scale(Math.max(34, label.length() * 7 + 12));
	add(new Button(bw, label, false).action(() -> {sortby = key; refilter();}), x, y);
	return(x + bw + UI.scale(2));
    }

    private void savenote() {
	if(sel != null) {
	    Cookbook.setnote(sel, note.text());
	    showsel();
	}
    }

    private void refilter() {
	String q = search.text() + (favonly.a ? " fav" : "");
	shown = Cookbook.search(q);
	String key = sortby;
	if(Arrays.asList(STATS).contains(key))
	    key = key + (two.a ? "2" : "1");
	Cookbook.sort(shown, key);
	sb.max = Math.max(0, shown.size() - lsz.y / RH);
	sb.val = Math.min(sb.val, sb.max);
	count.settext(shown.size() + " recipe" + ((shown.size() == 1) ? "" : "s"));
	lastq = search.text();
	lastsize = Cookbook.all().size();
    }

    private void showsel() {
	if(sel == null) {
	    detail1.settext("Click a recipe for its details.");
	    detail2.settext("");
	    detail3.settext("");
	    note.settext("");
	    return;
	}
	detail1.settext(String.format("%s%s: energy %.0f%%, hunger %.2f‰ (at q10), FEPs %.2f in all", sel.fav ? "★ " : "", sel.name, sel.energy, sel.hunger, sel.total()));
	detail2.settext(trim("Ingredients: " + sel.ingline(), 110));
	detail3.settext(trim("FEPs at q10: " + sel.fepline(), 110));
	favbtn.change(sel.fav ? "Unfavourite" : "Favourite");
	note.settext(sel.note);
    }

    private static String trim(String s, int n) {return((s.length() > n) ? (s.substring(0, n - 3) + "...") : s);}

    private Tex text(Text.Foundry f, String s, Color c) {
	if(tc.size() > 400)
	    tc.clear();
	return(tc.computeIfAbsent(c.getRGB() + "\0" + f.hashCode() + "\0" + s, k -> f.render(s, c).tex()));
    }

    public void tick(double dt) {
	super.tick(dt);
	if(!search.text().equals(lastq) || (Cookbook.all().size() != lastsize))
	    refilter();
    }

    public void cdraw(GOut g) {
	super.cdraw(g);
	GOut lg = g.reclip(lul, lsz);
	lg.chcolor(10, 11, 13, 220);
	lg.frect(Coord.z, lsz);
	lg.chcolor();
	int hov = rowat(mc);
	for(int i = 0; (i * RH) < lsz.y; i++) {
	    int n = sb.val + i;
	    if(n >= shown.size())
		break;
	    Cookbook.Recipe r = shown.get(n);
	    Coord c = Coord.of(0, i * RH);
	    if(r == sel) {
		lg.chcolor(SEL);
		lg.frect(c, Coord.of(lsz.x, RH));
		lg.chcolor();
	    } else if(n == hov) {
		lg.chcolor(HOV);
		lg.frect(c, Coord.of(lsz.x, RH));
		lg.chcolor();
	    }
	    String top = String.format("%s%s  —  %.2f FEPs, %.2f per ‰ hunger, %.0f%% energy", r.fav ? "★ " : "", r.name, r.total(),
				       (r.hunger > 0) ? (r.total() / r.hunger) : 0, r.energy);
	    lg.image(text(rowf, trim(top, 95), r.fav ? FAV : Theme.TEXT), c.add(UI.scale(6), UI.scale(2)));
	    lg.image(text(dimf, trim(r.fepline() + "   |   " + r.ingline(), 120), Theme.TEXTDIM), c.add(UI.scale(6), UI.scale(18)));
	    lg.chcolor(40, 43, 48, 255);
	    lg.line(c.add(0, RH - 1), c.add(lsz.x, RH - 1), 1);
	    lg.chcolor();
	}
	if(shown.isEmpty())
	    lg.image(text(dimf, Cookbook.all().isEmpty() ? "No recipes yet: they are recorded as you see food (inventory, containers)." : "Nothing matches.", Theme.TEXTDIM),
		     Coord.of(UI.scale(8), UI.scale(8)));
    }

    private int rowat(Coord c) {
	if(!c.isect(lul, lsz))
	    return(-1);
	int n = sb.val + (c.y - lul.y) / RH;
	return((n < shown.size()) ? n : -1);
    }

    public void mousemove(MouseMoveEvent ev) {
	mc = xlate(ev.c, false);
	super.mousemove(ev);
    }

    public boolean mousedown(MouseDownEvent ev) {
	int n = rowat(xlate(ev.c, false));
	if((n >= 0) && (ev.b == 1)) {
	    sel = shown.get(n);
	    showsel();
	    return(true);
	}
	return(super.mousedown(ev));
    }

    public boolean mousewheel(MouseWheelEvent ev) {
	if(xlate(ev.c, false).isect(lul, lsz)) {
	    sb.ch(ev.a * 3);
	    return(true);
	}
	return(super.mousewheel(ev));
    }

    /** Opens the window, or brings it to the front. */
    public static void open(Widget from) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	Cookbook.reload();
	open = from.ui.root.add(new CookbookWindow(), Utils.getprefc("wndc-cookbook", UI.scale(200, 120)));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-cookbook", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	if((sender == note) && (msg == "activate")) {
	    savenote();
	    return;
	}
	if((sender == search) && (msg == "activate"))
	    return;
	super.wdgmsg(sender, msg, args);
    }
}
