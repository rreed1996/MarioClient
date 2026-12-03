package haven;

import java.awt.Color;
import java.util.*;
import java.util.function.*;

/**
 * MarioClient: the Item numbers window (Options > Custom settings): where
 * and how the stack count and quality show on items, with quality colors
 * by level. A preview at the top shows sample items as they will look.
 * Changes apply at once. See ItemLabels.
 */
public class ItemLabelWnd extends Window {
    private static ItemLabelWnd open = null;
    private static final Color[] PAL = {
	Color.WHITE, new Color(190, 190, 190), new Color(120, 120, 120), new Color(235, 70, 60),
	new Color(255, 150, 40), new Color(255, 235, 60), new Color(255, 200, 40), new Color(90, 220, 90),
	new Color(170, 255, 90), new Color(120, 220, 240), new Color(80, 160, 255), new Color(130, 150, 240),
	new Color(200, 110, 255), new Color(255, 130, 200),
    };
    private final int W = UI.scale(380);
    private Widget rulebox;

    public static void open(Widget parent) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	GameUI gui = parent.getparent(GameUI.class);
	Widget host = (gui != null) ? gui : parent.ui.root;
	open = host.add(new ItemLabelWnd(), Utils.getprefc("wndc-itemlabels", UI.scale(300, 100)));
	open.raise();
    }

    /** A row of color swatches; the current one is outlined. */
    private static class Palette extends Widget {
	final Supplier<Color> get;
	final Consumer<Color> set;
	final int S = UI.scale(16), G = UI.scale(3);

	Palette(Supplier<Color> get, Consumer<Color> set) {
	    super(Coord.of(PAL.length * (UI.scale(16) + UI.scale(3)), UI.scale(16)));
	    this.get = get;
	    this.set = set;
	}

	public void draw(GOut g) {
	    Color cur = get.get();
	    for(int i = 0; i < PAL.length; i++) {
		Coord c = Coord.of(i * (S + G), 0);
		g.chcolor(PAL[i]);
		g.frect(c.add(2, 2), Coord.of(S - 4, S - 4));
		g.chcolor(PAL[i].equals(cur) ? Color.WHITE : Theme.EDGELO);
		g.rect(c, Coord.of(S, S));
		if(PAL[i].equals(cur))
		    g.rect(c.add(1, 1), Coord.of(S - 2, S - 2));
	    }
	    g.chcolor();
	}

	public boolean mousedown(MouseDownEvent ev) {
	    int i = ev.c.x / (S + G);
	    if((ev.b == 1) && (i >= 0) && (i < PAL.length)) {
		set.accept(PAL[i]);
		return(true);
	    }
	    return(super.mousedown(ev));
	}
    }

    /** One swatch that steps through the palette (left click forward, right click back). */
    private static class Swatch extends Widget {
	final Supplier<Color> get;
	final Consumer<Color> set;

	Swatch(Supplier<Color> get, Consumer<Color> set) {
	    super(UI.scale(Coord.of(22, 18)));
	    this.get = get;
	    this.set = set;
	    settip("Click for the next color, right-click for the previous one");
	}

	public void draw(GOut g) {
	    g.chcolor(get.get());
	    g.frect(Coord.of(2, 2), sz.sub(4, 4));
	    g.chcolor(Theme.EDGEHI);
	    g.rect(Coord.z, sz);
	    g.chcolor();
	}

	public boolean mousedown(MouseDownEvent ev) {
	    if((ev.b != 1) && (ev.b != 3))
		return(super.mousedown(ev));
	    int i = Arrays.asList(PAL).indexOf(get.get());
	    i = Utils.floormod(i + ((ev.b == 1) ? 1 : -1), PAL.length);
	    set.accept(PAL[i]);
	    return(true);
	}
    }

    /** Sample items, drawn with the current settings. */
    private static class Preview extends Widget {
	private final double[][] samples = {{3, 8, 0}, {-1, 27.4, 0}, {12, 64, 0}, {-1, 133, 0}, {-1, 41, 1}};

	Preview() {super(Coord.of(5 * (Inventory.sqsz.x + UI.scale(8)), Inventory.sqsz.y + 1));}

	public void draw(GOut g) {
	    for(int i = 0; i < samples.length; i++) {
		Coord c = Coord.of(i * (Inventory.sqsz.x + UI.scale(8)), 0);
		g.image(Inventory.invsq, c);
		Coord isz = Inventory.sqsz.sub(1, 1);
		g.chcolor(96, 88, 70, 255);
		g.frect(c.add(UI.scale(6), UI.scale(6)), isz.sub(UI.scale(11), UI.scale(11)));
		g.chcolor();
		double[] s = samples[i];
		ItemLabels.draw(g.reclip(c.add(1, 1), isz), isz, (int)s[0], s[1], s[2] > 0);
	    }
	}
    }

    private ItemLabelWnd() {
	super(Coord.z, "Item numbers", true);
	Widget prev = add(new CheckBox("Custom item numbers (stack count and quality)") {
		{a = ItemLabels.on;}
		public void set(boolean v) {ItemLabels.seton(v); a = v;}
	    }, 0, 0);
	prev = add(new Label("Preview (count 3 / 12, quality 8, 27.4, 64, 133; the last is a bucket's contents):"), 0, prev.pos("bl").adds(0, 8).y);
	prev = add(new Preview(), 0, prev.pos("bl").adds(0, 4).y);
	prev = section("Stack count", ItemLabels.count, prev.pos("bl").adds(0, 12).y);
	prev = section("Quality", ItemLabels.q, prev.pos("bl").adds(0, 14).y);
	prev = add(new CheckBox("Show one decimal") {
		{a = ItemLabels.qdec;}
		public void set(boolean v) {ItemLabels.qdec = v; a = v; ItemLabels.saverules();}
	    }, UI.scale(10), prev.pos("bl").adds(0, 6).y);
	prev = add(new Label("Contents' quality (e.g. a bucket of water):"), UI.scale(10), prev.pos("bl").adds(0, 8).y);
	prev = add(new Palette(() -> ItemLabels.qcont, c -> {ItemLabels.qcont = c; ItemLabels.saverules();}), UI.scale(10), prev.pos("bl").adds(0, 4).y);
	prev = add(new CheckBox("Color quality by level (the rules below; else the quality color above)") {
		{a = ItemLabels.qrules;}
		public void set(boolean v) {ItemLabels.qrules = v; a = v; ItemLabels.saverules();}
	    }, UI.scale(10), prev.pos("bl").adds(0, 10).y);
	rulebox = add(new Widget(Coord.of(W, 1)), UI.scale(10), prev.pos("bl").adds(0, 6).y);
	rules();
    }

    /** Show, corner, size, backing and color for one label. */
    private Widget section(String title, ItemLabels.Label l, int y) {
	Widget prev = add(new Label(title), 0, y);
	prev = add(new CheckBox("Show") {
		{a = l.show;}
		public void set(boolean v) {l.show = v; a = v; l.save();}
	    }, UI.scale(10), prev.pos("bl").adds(0, 4).y);
	Button corner = add(new Button(UI.scale(150), "Corner: " + ItemLabels.CORNERS[l.corner], false), UI.scale(90), prev.c.y - UI.scale(3));
	corner.action(() -> {
		l.corner = (l.corner + 1) % 4;
		l.save();
		corner.change("Corner: " + ItemLabels.CORNERS[l.corner]);
	    });
	add(new CheckBox("Dark backing") {
		{a = l.back;}
		public void set(boolean v) {l.back = v; a = v; l.save();}
	    }, UI.scale(255), prev.c.y);
	Label sl = new Label("");
	prev = add(new Label("Size:"), UI.scale(10), prev.pos("bl").adds(0, 8).y);
	add(new HSlider(UI.scale(120), 8, 18, l.size) {
		public void changed() {l.size = val; l.save(); sl.settext(val + "");}
	    }, UI.scale(60), prev.c.y + UI.scale(2));
	add(sl, UI.scale(190), prev.c.y);
	sl.settext(l.size + "");
	prev = add(new Label("Color:"), UI.scale(10), prev.pos("bl").adds(0, 8).y);
	add(new Palette(() -> l.color, c -> {l.color = c; l.save();}), UI.scale(60), prev.c.y);
	return(prev);
    }

    /** The quality color rules: from Q (edit + Set), color, delete; Add rule. */
    private void rules() {
	for(Widget ch = rulebox.child; ch != null; ) {
	    Widget n = ch.next;
	    ch.reqdestroy();
	    ch = n;
	}
	int y = 0;
	for(ItemLabels.Rule r : new ArrayList<>(ItemLabels.rules)) {
	    rulebox.add(new Label("From quality"), 0, y + UI.scale(2));
	    TextEntry e = rulebox.add(new TextEntry(UI.scale(50), Integer.toString(r.min)) {
		    public void activate(String t) {
			try {
			    r.min = Math.max(0, Integer.parseInt(t.trim()));
			    ItemLabels.saverules();
			    rules();
			} catch(NumberFormatException ex) {
			}
		    }
		}, UI.scale(85), y);
	    e.settip("Type a number and press Enter");
	    rulebox.add(new Swatch(() -> r.c, c -> {r.c = c; ItemLabels.saverules();}), UI.scale(145), y);
	    rulebox.add(new Label("up"), UI.scale(175), y + UI.scale(2));
	    rulebox.add(new Button(UI.scale(26), "x", false).action(() -> {
			ItemLabels.rules.remove(r);
			ItemLabels.saverules();
			rules();
		    }), UI.scale(210), y - UI.scale(2));
	    y += UI.scale(24);
	}
	rulebox.add(new Button(UI.scale(110), "Add rule", false).action(() -> {
		    int top = 0;
		    for(ItemLabels.Rule r : ItemLabels.rules)
			top = Math.max(top, r.min);
		    ItemLabels.rules.add(new ItemLabels.Rule(top + 10, Color.WHITE));
		    ItemLabels.saverules();
		    rules();
		}), 0, y + UI.scale(4));
	rulebox.resize(Coord.of(W, y + UI.scale(32)));
	pack();
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-itemlabels", this.c);
	    reqdestroy();
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
