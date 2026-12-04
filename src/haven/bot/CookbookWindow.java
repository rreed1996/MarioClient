package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/**
 * The cookbook window (owner): every recorded recipe as a table row: the
 * food, a column for each FEP (Str+1, Str+2, Agi+1, ... at q10), the total,
 * FEPs per hunger, and a bar showing the mix by stat in the game's colours
 * (each stat weighted as its +1 FEPs plus twice its +2 FEPs, owner). Click
 * a column heading to sort by it. Search by name or ingredient and FEP
 * filters (Cookbook.search). A selected recipe shows its ingredients,
 * energy and hunger, with a favourite toggle and a note. Opened from the bot
 * bar (Tools) and Options > Custom settings.
 */
public class CookbookWindow extends Window {
    private static CookbookWindow open = null;
    private static final Text.Foundry rowf = new Text.Foundry(Theme.uifont, 12, Theme.TEXT).aa(true);
    private static final Text.Foundry numf = new Text.Foundry(Theme.uifont, 11, Theme.TEXT).aa(true);
    private static final Text.Foundry headf = new Text.Foundry(Theme.uifont, 11, Theme.TEXT).aa(true);
    private static final Color SEL = new Color(70, 80, 94, 200), HOV = new Color(255, 255, 255, 18), GRIDC = new Color(40, 43, 48);

    /* Columns: key (sort), heading, width. Split: +1 and +2 apart; combined (owner's toggle): one per stat, +1 plus twice +2. */
    private static final List<String[]> SPLIT = new ArrayList<>(), COMB = new ArrayList<>();
    static {
	for(List<String[]> l : Arrays.asList(SPLIT, COMB))
	    l.add(new String[] {"name", "Food", "150"});
	for(String s : Cookbook.STATS) {
	    String h = s.substring(0, 1).toUpperCase() + s.substring(1);
	    SPLIT.add(new String[] {s + "1", h + "+1", "38"});
	    COMB.add(new String[] {"sum:" + s, h, "76"});
	    SPLIT.add(new String[] {s + "2", h + "+2", "38"});
	}
	for(List<String[]> l : Arrays.asList(SPLIT, COMB)) {
	    l.add(new String[] {"total", "Total", "44"});
	    l.add(new String[] {"hunger", "/Hunger", "50"});
	    l.add(new String[] {"bar", "Mix by stat", "160"});
	}
    }

    private final TextEntry search, note;
    private final Scrollbar sb;
    private final CheckBox favonly;
    private final Label count, detail1, detail2;
    private final Button favbtn;
    private final Coord lul, lsz;
    private final int RH = UI.scale(20), HH = UI.scale(20);
    private final int[] colx, colw;
    private List<Cookbook.Recipe> shown = new ArrayList<>();
    private String sortby = "total", lastq = null;
    private Cookbook.Recipe sel = null;
    private int lastsize = -1;
    private Coord mc = Coord.of(-1, -1);
    private final Map<String, Tex> tc = new HashMap<>();

    private CookbookWindow() {
	super(Coord.z, "Cookbook", true);
	colx = new int[SPLIT.size()];
	colw = new int[SPLIT.size()];
	setcols(Utils.getprefb("mc-cookbook-combined", false));
	int x = colx[cols.size() - 1] + colw[cols.size() - 1];
	int w = x + UI.scale(16);
	add(new Label("Search:"), 0, UI.scale(4));
	search = add(new TextEntry(UI.scale(300), ""), UI.scale(54), 0);
	search.settip("Name or ingredient; from:carrot (ingredient only); str2>3 (FEP value); int>50% (share); fav");
	favonly = add(new CheckBox("Favourites only") {
		public void set(boolean v) {a = v; refilter();}
	    }, UI.scale(366), UI.scale(3));
	add(new CheckBox("Combine +1/+2") {
		{a = Utils.getprefb("mc-cookbook-combined", false);}
		public void set(boolean v) {
		    a = v;
		    Utils.setprefb("mc-cookbook-combined", v);
		    setcols(v);
		    refilter();
		}
	    }, UI.scale(486), UI.scale(3)).settip("One column per stat: its +1 FEPs plus twice its +2 FEPs");
	count = add(new Label(""), UI.scale(612), UI.scale(4));
	add(new Label("Click a heading to sort. FEPs are at quality 10."), UI.scale(700), UI.scale(4)).setcolor(Theme.TEXTDIM);
	lul = Coord.of(0, UI.scale(28));
	lsz = Coord.of(x, HH + RH * 16);
	sb = add(new Scrollbar(lsz.y - HH, 0, 0), lul.x + lsz.x + UI.scale(2), lul.y + HH);
	int y = lul.y + lsz.y + UI.scale(8);
	detail1 = add(new Label(""), 0, y);
	detail2 = add(new Label(""), 0, y + UI.scale(18));
	y += UI.scale(42);
	favbtn = add(new Button(UI.scale(120), "Favourite", false).action(() -> {
		    if(sel != null) {
			Cookbook.setfav(sel, !sel.fav);
			showsel();
		    }
		}), 0, y);
	add(new Label("Note:"), UI.scale(130), y + UI.scale(4));
	note = add(new TextEntry(UI.scale(420), ""), UI.scale(170), y + UI.scale(1));
	add(new Button(UI.scale(80), "Save note", false).action(this::savenote), UI.scale(598), y);
	resize(Coord.of(w, y + UI.scale(30)));
	refilter();
	showsel();
    }

    private List<String[]> cols = SPLIT;

    /** Split or combined FEP columns (both fill the same width). */
    private void setcols(boolean combined) {
	cols = combined ? COMB : SPLIT;
	int x = 0;
	for(int i = 0; i < cols.size(); i++) {
	    colx[i] = x;
	    colw[i] = UI.scale(Integer.parseInt(cols.get(i)[2]));
	    x += colw[i];
	}
	/* A sort key of the other layout becomes its counterpart. */
	if(combined && sortby.matches("[a-z]{3}[12]"))
	    sortby = "sum:" + sortby.substring(0, 3);
	else if(!combined && sortby.startsWith("sum:"))
	    sortby = sortby.substring(4) + "1";
    }

    private void savenote() {
	if(sel != null) {
	    Cookbook.setnote(sel, note.text());
	    showsel();
	}
    }

    private void refilter() {
	shown = Cookbook.search(search.text() + (favonly.a ? " fav" : ""));
	if(sortby.equals("bar"))
	    sortby = "total";
	Cookbook.sort(shown, sortby);
	sb.max = Math.max(0, shown.size() - (lsz.y - HH) / RH);
	sb.val = Math.min(sb.val, sb.max);
	count.settext(shown.size() + " recipe" + ((shown.size() == 1) ? "" : "s"));
	lastq = search.text();
	lastsize = Cookbook.all().size();
    }

    private void showsel() {
	if(sel == null) {
	    detail1.settext("Click a recipe for its ingredients, favourite mark and note.");
	    detail2.settext("");
	    note.settext("");
	    return;
	}
	detail1.settext(trim(String.format("%s%s: energy %.0f%%, hunger %.2f‰ (q10), %.2f FEPs.  Ingredients: %s", sel.fav ? "★ " : "",
					   sel.name, sel.energy, sel.hunger, sel.total(), sel.ingline()), 170));
	detail2.settext(sel.note.isEmpty() ? "" : ("Note: " + sel.note));
	favbtn.change(sel.fav ? "Unfavourite" : "Favourite");
	note.settext(sel.note);
    }

    private static String trim(String s, int n) {return((s.length() > n) ? (s.substring(0, n - 3) + "...") : s);}

    private Tex text(Text.Foundry f, String s, Color c) {
	if(tc.size() > 1500)
	    tc.clear();
	return(tc.computeIfAbsent(c.getRGB() + "\0" + f.hashCode() + "\0" + s, k -> f.render(s, c).tex()));
    }

    public void tick(double dt) {
	super.tick(dt);
	if(!search.text().equals(lastq) || (Cookbook.all().size() != lastsize))
	    refilter();
    }

    private String cell(Cookbook.Recipe r, String key) {
	switch(key) {
	case "total": return(String.format("%.2f", r.total()));
	case "hunger": return((r.hunger > 0) ? String.format("%.2f", r.total() / r.hunger) : "");
	default:
	    double v = key.startsWith("sum:") ? r.statsum(key.substring(4)) : r.fep(key);
	    return((v > 0) ? String.format("%.2f", v) : "");
	}
    }

    public void cdraw(GOut g) {
	super.cdraw(g);
	GOut lg = g.reclip(lul, lsz);
	lg.chcolor(10, 11, 13, 220);
	lg.frect(Coord.z, lsz);
	/* Headings: steel strip; the sorted column lit. */
	lg.chcolor(Theme.TAB);
	lg.frect(Coord.z, Coord.of(lsz.x, HH));
	for(int i = 0; i < cols.size(); i++) {
	    String[] c = cols.get(i);
	    if(c[0].equals(sortby)) {
		lg.chcolor(Theme.TABHI);
		lg.frect(Coord.of(colx[i], 0), Coord.of(colw[i], HH));
	    }
	    lg.chcolor();
	    Color hc = Color.WHITE;
	    if(c[0].startsWith("sum:"))
		hc = Utils.blendcol(Cookbook.color(c[0].substring(4)), Color.WHITE, 0.45);
	    else if((c[0].length() == 4) && Character.isDigit(c[0].charAt(3)))
		hc = Utils.blendcol(Cookbook.color(c[0].substring(0, 3)), Color.WHITE, 0.45);
	    Tex t = text(headf, c[1], hc);
	    int tx = (i == 0) ? UI.scale(6) : colx[i] + (colw[i] - t.sz().x) / 2;
	    lg.image(t, Coord.of(tx, (HH - t.sz().y) / 2));
	}
	lg.chcolor();
	int hov = rowat(mc);
	for(int i = 0; HH + (i * RH) < lsz.y; i++) {
	    int n = sb.val + i;
	    if(n >= shown.size())
		break;
	    Cookbook.Recipe r = shown.get(n);
	    int y = HH + i * RH;
	    if(r == sel) {
		lg.chcolor(SEL);
		lg.frect(Coord.of(0, y), Coord.of(lsz.x, RH));
	    } else if(n == hov) {
		lg.chcolor(HOV);
		lg.frect(Coord.of(0, y), Coord.of(lsz.x, RH));
	    } else if((n % 2) == 1) {
		lg.chcolor(255, 255, 255, 6);
		lg.frect(Coord.of(0, y), Coord.of(lsz.x, RH));
	    }
	    lg.chcolor();
	    for(int k = 0; k < cols.size(); k++) {
		String key = cols.get(k)[0];
		if(key.equals("name")) {
		    Tex t = text(rowf, trim((r.fav ? "★ " : "") + r.name, 22), Theme.TEXT);
		    lg.image(t, Coord.of(UI.scale(6), y + (RH - t.sz().y) / 2));
		} else if(key.equals("bar")) {
		    bar(lg, r, Coord.of(colx[k] + UI.scale(4), y + UI.scale(4)), Coord.of(colw[k] - UI.scale(8), RH - UI.scale(8)));
		} else {
		    String s = cell(r, key);
		    if(!s.isEmpty()) {
			Tex t = text(numf, s, Theme.TEXT);
			lg.image(t, Coord.of(colx[k] + colw[k] - t.sz().x - UI.scale(4), y + (RH - t.sz().y) / 2));
		    }
		}
	    }
	}
	/* Column lines. */
	lg.chcolor(GRIDC);
	for(int k = 1; k < cols.size(); k++)
	    lg.line(Coord.of(colx[k], 0), Coord.of(colx[k], lsz.y), 1);
	lg.chcolor();
	if(shown.isEmpty())
	    lg.image(text(rowf, Cookbook.all().isEmpty() ? "No recipes yet: they are recorded as you see food (inventory, containers)." : "Nothing matches.", Theme.TEXTDIM),
		     Coord.of(UI.scale(8), HH + UI.scale(8)));
    }

    /** The mix of a recipe's FEPs by stat: one coloured piece per stat, its width by +1 plus twice +2 (owner). */
    private static void bar(GOut g, Cookbook.Recipe r, Coord ul, Coord sz) {
	double sum = 0;
	for(String s : Cookbook.STATS)
	    sum += r.statsum(s);
	g.chcolor(0, 0, 0, 255);
	g.frect(ul.sub(1, 1), sz.add(2, 2));
	if(sum <= 0) {
	    g.chcolor();
	    return;
	}
	double x = 0;
	for(String s : Cookbook.STATS) {
	    double v = r.statsum(s);
	    if(v <= 0)
		continue;
	    int x0 = (int)Math.round(x / sum * sz.x);
	    x += v;
	    int x1 = (int)Math.round(x / sum * sz.x);
	    if(x1 > x0) {
		g.chcolor(Cookbook.color(s));
		g.frect(ul.add(x0, 0), Coord.of(x1 - x0, sz.y));
	    }
	}
	g.chcolor();
    }

    private int rowat(Coord c) {
	if(!c.isect(lul.add(0, HH), lsz.sub(0, HH)))
	    return(-1);
	int n = sb.val + (c.y - lul.y - HH) / RH;
	return((n < shown.size()) ? n : -1);
    }

    private int colat(Coord c) {
	if(!c.isect(lul, Coord.of(lsz.x, HH)))
	    return(-1);
	for(int k = 0; k < cols.size(); k++) {
	    if((c.x - lul.x >= colx[k]) && (c.x - lul.x < colx[k] + colw[k]))
		return(k);
	}
	return(-1);
    }

    public void mousemove(MouseMoveEvent ev) {
	mc = xlate(ev.c, false);
	super.mousemove(ev);
    }

    public boolean mousedown(MouseDownEvent ev) {
	Coord c = xlate(ev.c, false);
	int col = colat(c);
	if((col >= 0) && (ev.b == 1)) {
	    sortby = cols.get(col)[0];
	    refilter();
	    return(true);
	}
	int n = rowat(c);
	if((n >= 0) && (ev.b == 1)) {
	    sel = shown.get(n);
	    showsel();
	    return(true);
	}
	return(super.mousedown(ev));
    }

    public Object tooltip(Coord c, Widget prev) {
	int n = rowat(xlate(c, false));
	if(n >= 0) {
	    Cookbook.Recipe r = shown.get(n);
	    StringBuilder b = new StringBuilder(r.name + "\nIngredients: " + r.ingline());
	    for(int i = 0; i < Cookbook.STATS.length; i++) {
		double v = r.statsum(Cookbook.STATS[i]);
		if(v > 0)
		    b.append(String.format("\n%s: %.2f (+1 plus twice +2)", Cookbook.STATNAMES[i], v));
	    }
	    return(b.toString());
	}
	return(super.tooltip(c, prev));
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
	open = from.ui.root.add(new CookbookWindow(), Utils.getprefc("wndc-cookbook", UI.scale(120, 100)));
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
