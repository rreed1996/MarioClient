package haven;

import java.util.*;
import java.util.function.*;

/*
 * Options > Custom settings, as tabs. Each setting is a check() with its
 * own options indented under it (ind).
 */
public class CustomSettings extends Widget {
    /* The tab shown last, so the page reopens where it was left. */
    static int last = 0;
    private static final int TABW = UI.scale(130), GAP = UI.scale(16), ind = UI.scale(20);
    private final List<Page> pages = new ArrayList<>();
    private final List<Button> btns = new ArrayList<>();
    private final List<Scrollport> ports = new ArrayList<>();
    private static final int MAXH = UI.scale(360);
    private int cur = -1;

    public CustomSettings() {
	items(page("Items"));
	objects(page("Objects"));
	look(page("World look"));
	performance(page("Performance"));
	map(page("Map"));
	iface(page("Interface"));
	controls(page("Controls"));
	combat(page("Combat & safety"));
	bots(page("Bots"));

	/* Every page as wide as the widest, and no taller than MAXH: a longer
	 * page scrolls (keeps the window's height down). */
	Coord max = Coord.z;
	for(Page p : pages) {
	    p.pack();
	    max = Coord.of(Math.max(max.x, p.sz.x), Math.max(max.y, p.sz.y));
	}
	int y = 0;
	for(int i = 0; i < pages.size(); i++) {
	    final int idx = i;
	    Button b = add(new Button(TABW, pages.get(i).title, false).action(() -> show(idx)), UI.scale(8), y);
	    btns.add(b);
	    y = b.pos("bl").adds(0, 4).y;
	}
	Coord view = Coord.of(max.x + UI.scale(22), Math.max(y, Math.min(max.y, MAXH)));
	for(Page p : pages) {
	    p.resize(Coord.of(max.x, p.sz.y));
	    Scrollport sp = add(new Scrollport(view), UI.scale(8) + TABW + GAP, 0);
	    sp.cont.add(p, Coord.z);
	    ports.add(sp);
	    sp.hide();
	}
	resize(Coord.of(UI.scale(8) + TABW + GAP + view.x, view.y));
	show(Math.min(last, pages.size() - 1));
    }

    /* Tab names in order, and showing one (also for the self-test bot). */
    public int tabs() {return(pages.size());}
    public String tabname(int i) {return(pages.get(i).title);}
    public void show(int i) {
	if(cur >= 0)
	    ports.get(cur).hide();
	ports.get(cur = last = i).show();
    }

    public void draw(GOut g) {
	super.draw(g);
	/* A bar beside the open tab's button. */
	if(cur >= 0) {
	    Button b = btns.get(cur);
	    g.chcolor(Theme.ACCENT);
	    g.frect(Coord.of(0, b.c.y + UI.scale(2)), Coord.of(UI.scale(4), b.sz.y - UI.scale(4)));
	    g.chcolor();
	}
    }

    private Page page(String title) {
	Page p = new Page(title);
	pages.add(p);
	return(p);
    }

    /* One tab's contents, filled top to bottom. */
    public static class Page extends Widget {
	public final String title;
	private int y = 0;
	private static final int W = UI.scale(330);

	public Page(String title) {
	    this.title = title;
	    Label l = add(new Label(title, Theme.capf), 0, 0);
	    y = l.pos("bl").adds(0, 10).y;
	}

	private <T extends Widget> T put(T w, int x, int gap) {
	    add(w, x, y + UI.scale(gap));
	    y = w.c.y + w.sz.y;
	    return(w);
	}

	/* A heading for a group of related settings. */
	public Label head(String text) {
	    return(put(new Label(text), 0, 12));
	}

	/* A dim line of explanation. */
	public Label note(String text, int x) {
	    Label l = put(new Label(text), x, 4);
	    l.setcolor(Theme.TEXTDIM);
	    return(l);
	}

	public CheckBox check(String label, boolean on, Consumer<Boolean> set, int x) {
	    CheckBox cb = new CheckBox(label);
	    cb.a = on;
	    cb.changed(set);
	    return(put(cb, x, 6));
	}

	/* A labelled slider with its value written after it. */
	public HSlider slider(String label, int min, int max, int val, IntConsumer set, IntFunction<String> text, int x) {
	    Label l = put(new Label(label), x, 6);
	    Label v = new Label("");
	    HSlider s = new HSlider(UI.scale(90), min, max, val) {
		    public void changed() {
			set.accept(this.val);
			if(text != null)
			    v.settext(text.apply(this.val));
		    }
		};
	    add(s, x + UI.scale(150), l.c.y + UI.scale(2));
	    add(v, x + UI.scale(250), l.c.y);
	    if(text != null)
		v.settext(text.apply(val));
	    return(s);
	}

	public Button button(String label, Runnable act, int x) {
	    return(put(new Button(UI.scale(260), label, false).action(act), x, 6));
	}

	/* Check boxes in columns, filled row by row. */
	public void grid(List<CheckBox> boxes, int cols, int x) {
	    int cw = 0, rh = 0;
	    for(CheckBox cb : boxes) {
		cw = Math.max(cw, cb.sz.x + UI.scale(12));
		rh = Math.max(rh, cb.sz.y + UI.scale(4));
	    }
	    int y0 = y + UI.scale(6);
	    for(int i = 0; i < boxes.size(); i++)
		add(boxes.get(i), x + ((i % cols) * cw), y0 + ((i / cols) * rh));
	    y = y0 + (((boxes.size() + cols - 1) / cols) * rh);
	}

	public void pack() {
	    super.pack();
	    resize(Coord.of(Math.max(sz.x, W), sz.y));
	}
    }

    private Widget betabtn, betanote;

    protected void attached() {
	super.attached();
	boolean ok = BetaInstall.allowed(ui);
	betabtn.show(ok);
	betanote.show(ok);
    }

    private GameUI gui() {
	return(getparent(GameUI.class));
    }

    /* Inventories and the items in them. */
    private void items(Page p) {
	p.head("Item numbers");
	p.button("Item numbers (count and quality)...", () -> ItemLabelWnd.open(this), ind);
	p.note("Where and how the stack count and quality show on items.", ind);

	p.head("Inventories");
	p.check("Sort button on inventory windows", ItemTweaks.sortbtn, ItemTweaks::setsortbtn, ind);
	p.note("By name, best quality first; bigger items stay put.", 2 * ind);
	p.check("Open container windows beside each other", ItemTweaks.spread, ItemTweaks::setspread, ind);
	p.note("Instead of on top of one already open at that spot.", 2 * ind);
	p.check("Show a stack's contents only while Shift is held", ItemTweaks.stackshift, ItemTweaks::setstackshift, ind);

	p.head("On items");
	p.check("Progress as a number", ItemTweaks.meternum, ItemTweaks::setmeternum, ind);
	p.check("Study time left on curiosities, in real time", ItemTweaks.studytime, ItemTweaks::setstudytime, ind);

	p.head("Item drop protection");
	p.check("Never drop the held item into water", ItemTweaks.nodropwater, ItemTweaks::setnodropwater, ind);
	p.check("Never drop the held item anywhere", ItemTweaks.nodrop, ItemTweaks::setnodrop, ind);
	p.note("Holding Ctrl always drops it.", 2 * ind);

	p.head("Equip sets");
	p.button("Equip sets (items to put on with one key)...", () -> {
		GameUI gui = gui();
		if(gui != null)
		    EquipSetWnd.open(gui);
	    }, ind);

	p.head("Quick slots");
	p.note("Equipment slots shown on the HUD; move them with Edit HUD.", ind);
	List<CheckBox> slots = new ArrayList<>();
	for(int i = 0; i < Equipory.ecoords.length; i++) {
	    if((i >= Equipory.etts.length) || (Equipory.etts[i] == null))
		continue;	/* not a slot the game names */
	    final int ep = i;
	    CheckBox cb = new CheckBox(QuickSlot.name(i));
	    cb.a = MarioHud.eqslot(i);
	    cb.changed(on -> MarioHud.seteqslot(gui(), ep, on));
	    slots.add(cb);
	}
	/* By name, so a slot is easy to find. */
	slots.sort((a, b) -> a.lbl.text.compareToIgnoreCase(b.lbl.text));
	p.grid(slots, 3, ind);
    }

    /* What is written or drawn on objects in the world. */
    private void objects(Page p) {
	p.check("Show object boxes (Ctrl+Shift+X)", GobView.boxes, GobView::setboxes, 0);
	p.note("The footprint of every object, flat on the ground.", ind);
	p.check("Show crop stages", GobView.cropstage, GobView::setcropstage, 0);
	p.note("A circle over each crop; green = ready.", ind);
	p.check("Show what barrels hold", GobView.barrellabels, GobView::setbarrellabels, 0);
	p.note("Written over each barrel; empty barrels show nothing.", ind);
	p.check("Show bee hive reach", GobView.beeradius, GobView::setbeeradius, 0);
	p.note("Tiles whose center is within 150 units.", ind);
	p.check("Show mound bed reach", GobView.moundradius, GobView::setmoundradius, 0);
	p.note("Tiles whose center is within 220 units.", ind);
	p.check("Show internal names", GobView.devnames, GobView::setdevnames, 0);
	p.note("In item and object tooltips; to tell the bots what things are.", ind);
	p.check("Show the bots' path check (hold Shift)", haven.bot.PathCheckView.on, haven.bot.PathCheckView::seton, 0);
	p.note("Hold Shift over an object: the path from the character, green when clear, red when blocked.", ind);
    }

    /* How the world itself is drawn. */
    private void look(Page p) {
	p.check("Night vision (Ctrl+Shift+N)", GobView.night, GobView::setnight, 0);
	p.slider("Brightness:", 0, 100, (int)Math.round(GobView.nightlevel * 100),
		 v -> GobView.setnightlevel(v / 100.0), v -> v + "%", ind);
	p.check("Simple crops", GobView.simplecrops, GobView::setsimplecrops, 0);
	p.note("One plant per crop; for crops loaded from now on.", ind);
	p.check("Hide objects as boxes (Ctrl+Shift+V)", GobView.hide, GobView::sethide, 0);
	for(GobView.Category c : GobView.categories)
	    p.check(c.label, c.on, c::set, ind);
    }

    private void performance(Page p) {
	p.check("Hide ground clutter (grass tufts, pebbles)", GobView.noflavor, GobView::setnoflavor, 0);
	p.check("No weather (rain, snow, cloud shadows)", GobView.noweather, GobView::setnoweather, 0);
	p.slider("Terrain view distance:", 1, 3, GobView.viewdist, GobView::setviewdist,
		 d -> (d == 1) ? "Near" : (d == 2) ? "Normal" : "Far", 0);
	p.note("Hiding trees and bushes as boxes (World look) also helps a lot.", 0);
	p.note("Frame rate, shadows and render scale: Video settings, below.", 0);
    }

    private void map(Page p) {
	p.note("No map settings yet.", 0);
    }

    private void iface(Page p) {
	p.head("HUD");
	p.button("Edit HUD (move and resize the pieces)", () -> {
		GameUI gui = gui();
		if(gui != null)
		    gui.mc.edithud(true);
	    }, ind);
	p.note("Also Ctrl+Shift+H.", ind);
	p.head("Windows");
	p.button("Cookbook (every food recipe seen)...", () -> haven.bot.CookbookWindow.open(this), ind);
	p.head("This computer and the others");
	p.button("Shared setup (same on every computer)...", () -> haven.bot.SyncWindow.open(this), ind);
	/* Only for the owner's accounts (whitelist in BetaInstall); hidden
	 * until attached() knows who is logged in. */
	betabtn = p.button("Install beta (for testing)...", () -> BetaInstall.open(this), ind);
	betanote = p.note("A second copy beside this one that follows the beta version.", ind);
	betabtn.hide();
	betanote.hide();
    }

    private void controls(Page p) {
	p.check("Zoom buttons on screen (+ and -)", MarioHud.zoombtns(), on -> MarioHud.setzoombtns(gui(), on), 0);
	p.note("For zooming without a mouse wheel (Remote Desktop); hold one to keep", ind);
	p.note("zooming. Move them with Edit HUD.", ind);
	p.check("Invert mouse wheel", UI.wheelinv,
		v -> {UI.wheelinv = v; Utils.setprefb("mc-wheelinv", v);}, 0);
	p.note("Zoom, scrolling lists, hotbar pages.", ind);
	p.note("Hotkeys can be changed under Keybindings.", 0);
    }

    private void combat(Page p) {
	p.note("No combat or safety settings yet.", 0);
    }

    private void bots(Page p) {
	p.head("Lists");
	p.button("Dump list (items to drop in Dumping zones)...", () -> {
		GameUI gui = gui();
		if(gui != null)
		    haven.bot.DumpWindow.open(gui);
	    }, ind);
	p.button("Swill list (surplus that goes to the trough)...", () -> {
		GameUI gui = gui();
		if(gui != null)
		    haven.bot.SwillWindow.open(gui);
	    }, ind);
	p.button("Herd settings (animal scores, how many to keep)...", () -> {
		GameUI gui = gui();
		if(gui != null)
		    haven.bot.HerdWindow.open(gui);
	    }, ind);
	p.button("Dangerous animals (kept away from in flagged networks)...", () -> {
		GameUI gui = gui();
		if(gui != null)
		    haven.bot.DangerWindow.open(gui);
	    }, ind);
	p.button("Item groups (learned from craft windows)...", () -> haven.bot.ItemGroupsWindow.open(this), ind);
	p.button("Market (offers the market bot recorded)...", () -> haven.bot.MarketWindow.open(this), ind);
	p.button("Scenarios (bot steps run in order)...", () -> {
		GameUI gui = gui();
		if(gui != null)
		    haven.bot.ScenarioWindow.open(haven.bot.BotManager.get(gui));
	    }, ind);

	/* While any bot runs, and while playing by hand: drink when stamina is low (haven.bot.Needs). */
	p.check("Bots drink when stamina or energy is low", haven.bot.Needs.drinkon, haven.bot.Needs::setdrinkon, 0);
	p.slider("Drink below stamina:", 5, 95, haven.bot.Needs.drinkat, haven.bot.Needs::setdrinkat, v -> v + "%", ind);
	/* Milk can be drunk on and on, so drinking is stopped at this level. */
	p.slider("Drink up to stamina:", 10, 100, haven.bot.Needs.drinkto, haven.bot.Needs::setdrinkto, v -> v + "%", ind);
	/* Milk raises energy too: low energy is answered with milk. */
	p.slider("Drink milk below energy:", 5, 95, haven.bot.Needs.energyat, haven.bot.Needs::setenergyat, v -> v + "%", ind);
	p.slider("Drink milk up to energy:", 10, 100, haven.bot.Needs.energyto, haven.bot.Needs::setenergyto, v -> v + "%", ind);
	p.check("Drink water when there is no milk", haven.bot.Needs.water, haven.bot.Needs::setwater, ind);
	p.check("Drink while I play (no bot running)", haven.bot.Needs.handon, haven.bot.Needs::sethandon, ind);
	p.note("Milk first, from the inventory, belt or hands.", ind);

	p.head("Scheduled runs");
	/* Scheduled runs start at this zoom (haven.AutoRun.runzoom; runs began zoomed in). */
	p.button("Use this zoom for scheduled runs", () -> {
		GameUI gui = gui();
		if((gui != null) && (gui.map != null))
		    gui.ui.msg(AutoRun.savezoom(gui.map) ? "Scheduled runs will start at this zoom." : "This camera has no zoom to save.");
	    }, ind);

	p.head("Coops and other set state numbers");
	p.button("State numbers (what each one means)...", () -> haven.bot.MarkerWindow.open(this), ind);
	p.note("For objects whose looks are not learned (coops, wells, gates):", ind);
	p.note("change one if a game update changed it.", ind);

	p.head("Troubleshooting");
	p.head("Full and empty looks");
	p.check("Learn them from what I open", haven.bot.LookWatch.on, haven.bot.LookWatch::seton, ind);
	p.note("Opening a container, pile, trough, cistern, compost bin or coop", 2 * ind);
	p.note("teaches the bots how a full, partly full or empty one looks.", 2 * ind);
	p.slider("Sightings to rely on a look:", 1, 10, haven.bot.FullLooks.need, haven.bot.FullLooks::setneed, v -> v + "x", ind);
	p.note("A look is trusted for full, partly full or empty only after", 2 * ind);
	p.note("being seen that many times in that state and never in another.", 2 * ind);

	p.check("Log every window that opens", haven.bot.WindowLog.on, haven.bot.WindowLog::seton, ind);
    }
}
