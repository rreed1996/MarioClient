package haven.bot;

import haven.*;
import java.util.*;

/**
 * The Organize bots window (owner): arrange the bot bar. Left, the
 * categories in bar order (and "Not on the bar"); right, the bots of the
 * selected one. Categories: new, rename, icon, up/down, delete (its bots
 * go off the bar). Bots: up/down, move to another category or off the
 * bar; custom buttons (saved from the Run box) can also be renamed,
 * given another icon, or deleted. Changes show on the bar at once.
 */
public class BotOrganizer extends Window {
    private static BotOrganizer open = null;
    private final int LW = UI.scale(220), RW = UI.scale(260), GAP = UI.scale(12), LH = UI.scale(240);
    private int selcat = 0, selbot = -1;
    private final TextEntry catname, botname;
    private final IconPick caticon, boticon;
    private final Label bothead;
    private Widget menu = null;

    public static void open(BotManager mgr) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = mgr.gui.add(new BotOrganizer(), Utils.getprefc("wndc-botorg", UI.scale(280, 140)));
    }

    /** The category list: real categories, then "Not on the bar" (id ""). */
    private List<String> catids() {
	List<String> ret = new ArrayList<>();
	for(BotCatalog.Cat c : BotCatalog.cats())
	    ret.add(c.id);
	ret.add("");
	return(ret);
    }

    private String curcat() {
	List<String> ids = catids();
	return(ids.get(Utils.clip(selcat, 0, ids.size() - 1)));
    }

    private BotCatalog.Entry curbot() {
	List<BotCatalog.Entry> l = BotCatalog.of(curcat());
	return(((selbot >= 0) && (selbot < l.size())) ? l.get(selbot) : null);
    }

    private BotOrganizer() {
	super(Coord.z, "Organize bots", true);
	int bw = (LW - UI.scale(9)) / 4;
	/* Categories */
	Widget prev = add(new Label("Categories (top to bottom = the bar)"), 0, 0);
	prev = add(new ScenarioWindow.Rows(Coord.of(LW, LH), () -> {
		    List<String> r = new ArrayList<>();
		    for(BotCatalog.Cat c : BotCatalog.cats())
			r.add(c.title);
		    r.add("(Not on the bar)");
		    return(r);
		}, () -> selcat, i -> {selcat = i; selbot = -1; refresh();}), 0, prev.pos("bl").adds(0, 4).y);
	int y = prev.pos("bl").adds(0, 6).y;
	add(new Button(bw, "New", false).action(() -> {
		    BotCatalog.addcat("New category");
		    selcat = BotCatalog.cats().size() - 1;
		    selbot = -1;
		    refresh();
		}), 0, y);
	add(new Button(bw, "Up", false).action(() -> movecat(-1)), bw + UI.scale(3), y);
	add(new Button(bw, "Down", false).action(() -> movecat(1)), 2 * (bw + UI.scale(3)), y);
	prev = add(new Button(bw, "Delete", false).action(() -> {
		    BotCatalog.Cat c = BotCatalog.cat(curcat());
		    if(c != null) {
			BotCatalog.delcat(c);
			selcat = Math.max(0, selcat - 1);
			refresh();
		    }
		}), 3 * (bw + UI.scale(3)), y);
	y = prev.pos("bl").adds(0, 8).y;
	add(new Label("Name:"), 0, y + UI.scale(3));
	catname = add(new TextEntry(LW - UI.scale(110), "") {
		public void activate(String t) {setcatname();}
	    }, UI.scale(45), y);
	add(new Button(UI.scale(60), "Set", false).action(this::setcatname), LW - UI.scale(60), y);
	y = catname.pos("bl").adds(0, 8).y;
	add(new Label("Icon:"), 0, y + UI.scale(8));
	caticon = add(new IconPick(ic -> {
		    BotCatalog.Cat c = BotCatalog.cat(curcat());
		    if(c != null)
			BotCatalog.seticon(c, ic);
		}), UI.scale(45), y);
	/* Bots of the selected category */
	int rx = LW + GAP;
	bothead = add(new Label(""), rx, 0);
	prev = add(new ScenarioWindow.Rows(Coord.of(RW, LH), () -> {
		    List<String> r = new ArrayList<>();
		    for(BotCatalog.Entry e : BotCatalog.of(curcat()))
			r.add(e.title + (e.custom ? "  (yours)" : ""));
		    return(r);
		}, () -> selbot, i -> {selbot = i; refresh();}), rx, bothead.pos("bl").adds(0, 4).y);
	y = prev.pos("bl").adds(0, 6).y;
	int rbw = (RW - UI.scale(9)) / 4;
	add(new Button(rbw, "Up", false).action(() -> movebot(-1)), rx, y);
	add(new Button(rbw, "Down", false).action(() -> movebot(1)), rx + rbw + UI.scale(3), y);
	Button mv = add(new Button(rbw, "Move to", false), rx + 2 * (rbw + UI.scale(3)), y);
	mv.action(() -> moveto(mv));
	prev = add(new Button(rbw, "Remove", false).action(() -> {
		    BotCatalog.Entry e = curbot();
		    if(e == null)
			return;
		    if(e.custom)
			BotCatalog.delete(e);
		    else
			BotCatalog.setcat(e, "");
		    selbot = -1;
		    refresh();
		}), rx + 3 * (rbw + UI.scale(3)), y);
	prev.settip("Built-in bots go to \"Not on the bar\"; your own buttons are deleted.");
	y = prev.pos("bl").adds(0, 8).y;
	add(new Label("Name:"), rx, y + UI.scale(3));
	botname = add(new TextEntry(RW - UI.scale(110), "") {
		public void activate(String t) {setbotname();}
	    }, rx + UI.scale(45), y);
	add(new Button(UI.scale(60), "Set", false).action(this::setbotname), rx + RW - UI.scale(60), y);
	y = botname.pos("bl").adds(0, 8).y;
	add(new Label("Icon:"), rx, y + UI.scale(8));
	boticon = add(new IconPick(ic -> {
		    BotCatalog.Entry e = curbot();
		    if(e != null)
			BotCatalog.seticon(e, ic);
		}), rx + UI.scale(45), y);
	Label tip = add(new Label("Name and icon of built-in bots stay as they are; your own buttons come from \"Add to bar\" in a Run box."),
			0, boticon.pos("bl").adds(0, 10).y);
	tip.setcolor(Theme.TEXTDIM);
	pack();
	refresh();
    }

    private void refresh() {
	BotCatalog.Cat c = BotCatalog.cat(curcat());
	catname.settext((c == null) ? "" : c.title);
	caticon.set((c == null) ? null : c.icon);
	bothead.settext((c == null) ? "Not on the bar" : ("Bots in " + c.title));
	BotCatalog.Entry e = curbot();
	botname.settext((e == null) ? "" : e.title);
	boticon.set(((e == null) || !e.custom) ? null : e.icon);
    }

    private void setcatname() {
	BotCatalog.Cat c = BotCatalog.cat(curcat());
	String t = catname.text().trim();
	if((c != null) && !t.isEmpty())
	    BotCatalog.renamecat(c, t);
	refresh();
    }

    private void setbotname() {
	BotCatalog.Entry e = curbot();
	String t = botname.text().trim();
	if((e != null) && e.custom && !t.isEmpty())
	    BotCatalog.rename(e, t);
	refresh();
    }

    private void movecat(int dir) {
	BotCatalog.Cat c = BotCatalog.cat(curcat());
	if(c == null)
	    return;
	BotCatalog.movecat(c, dir);
	selcat = Utils.clip(selcat + dir, 0, BotCatalog.cats().size() - 1);
	refresh();
    }

    private void movebot(int dir) {
	BotCatalog.Entry e = curbot();
	if(e == null)
	    return;
	BotCatalog.move(e, dir);
	selbot = Utils.clip(selbot + dir, 0, BotCatalog.of(curcat()).size() - 1);
	refresh();
    }

    /** A little menu of categories under the Move to button. */
    private void moveto(Button b) {
	if(menu != null) {
	    menu.reqdestroy();
	    menu = null;
	    return;
	}
	BotCatalog.Entry e = curbot();
	if(e == null)
	    return;
	Widget m = new Widget(Coord.z) {
		public void draw(GOut g) {
		    Theme.panel(g, Coord.z, sz, Theme.BODY);
		    super.draw(g);
		}
	    };
	int y = UI.scale(4), w = UI.scale(150);
	List<String> ids = catids();
	for(String id : ids) {
	    BotCatalog.Cat c = BotCatalog.cat(id);
	    String t = (c == null) ? "Not on the bar" : c.title;
	    m.add(new Button(w - UI.scale(8), t, false).action(() -> {
			BotCatalog.setcat(e, id);
			menu.reqdestroy();
			menu = null;
			selcat = ids.indexOf(id);
			selbot = BotCatalog.of(id).indexOf(e);
			refresh();
		    }), UI.scale(4), y);
	    y += UI.scale(24);
	}
	m.resize(Coord.of(w, y + UI.scale(4)));
	menu = add(m, b.c.add(0, b.sz.y + UI.scale(2)));
	menu.raise();
    }

    /** An icon with arrows to step through the choices. */
    private static class IconPick extends Widget {
	private final java.util.function.Consumer<String> onset;
	private String icon = null;
	private Tex tex = null;
	private final int S = UI.scale(32);

	IconPick(java.util.function.Consumer<String> onset) {
	    super(Coord.of(UI.scale(32) + 2 * UI.scale(30) + UI.scale(8), UI.scale(32)));
	    this.onset = onset;
	    add(new Button(UI.scale(26), "<", false).action(() -> step(-1)), 0, UI.scale(4));
	    add(new Button(UI.scale(26), ">", false).action(() -> step(1)), UI.scale(30) + S + UI.scale(8), UI.scale(4));
	}

	void set(String ic) {
	    icon = ic;
	    tex = (ic == null) ? null : new TexI(HudIcons.get(ic, S));
	}

	private void step(int dir) {
	    if(icon == null)
		return;
	    List<String> l = Arrays.asList(BotCatalog.ICONS);
	    int i = Utils.floormod(l.indexOf(icon) + dir, l.size());
	    set(l.get(i));
	    onset.accept(icon);
	}

	public void draw(GOut g) {
	    Coord at = Coord.of(UI.scale(30) + UI.scale(4), 0);
	    g.chcolor(10, 11, 13, 210);
	    g.frect(at, Coord.of(S, S));
	    g.chcolor();
	    if(tex != null)
		g.image(tex, at);
	    super.draw(g);
	}
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-botorg", this.c);
	    reqdestroy();
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
