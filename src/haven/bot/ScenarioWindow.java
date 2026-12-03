package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;
import java.util.function.*;

/**
 * Creates and edits scenarios (see Scenarios): on the left the list of
 * scenarios, on the right the selected one's name, whether it keeps going
 * when a step fails, and its steps in order. Steps are added from the
 * bots' templates (click a bot, adjust the line, "Add step") and are
 * checked before they are added. "Run" starts the scenario in game.
 * Opened from the bot menu and Options > Custom settings.
 */
public class ScenarioWindow extends Window {
    private static ScenarioWindow open = null;
    private static final Text.Foundry rowf = new Text.Foundry(Theme.uifont, 12, Theme.TEXT).aa(true);
    private static final Text.Foundry dimf = new Text.Foundry(Theme.uifont, 11, Theme.TEXTDIM).aa(true);

    private final BotManager mgr;
    private final Scenarios sc = Scenarios.get();
    private final int LW = UI.scale(200), RW = UI.scale(420), GAP = UI.scale(10);
    private final Rows scenarios;
    private Widget right = null;
    private int selid = -1;

    /** A simple list of text rows with a selection and a scrollbar. */
    private static class Rows extends Widget {
	final int RH = UI.scale(22);
	final Scrollbar sb;
	final Supplier<List<String>> rows;
	final IntSupplier selected;
	final IntConsumer onpick;
	private final Map<String, Tex> tc = new HashMap<>();
	private Coord mc = Coord.of(-1, -1);
	String empty = "";

	Rows(Coord sz, Supplier<List<String>> rows, IntSupplier selected, IntConsumer onpick) {
	    super(sz);
	    this.rows = rows;
	    this.selected = selected;
	    this.onpick = onpick;
	    sb = add(new Scrollbar(sz.y, 0, 0), sz.x - UI.scale(2), 0);
	}

	private Tex tex(String s) {
	    if(tc.size() > 300)
		tc.clear();
	    return(tc.computeIfAbsent(s, k -> rowf.render(k).tex()));
	}

	public void draw(GOut g) {
	    List<String> r = rows.get();
	    sb.max = Math.max(0, r.size() * RH - sz.y);
	    sb.val = Utils.clip(sb.val, 0, sb.max);
	    sb.show(sb.max > 0);
	    g.chcolor(10, 11, 13, 210);
	    g.frect(Coord.z, sz);
	    int w = sz.x - (sb.visible() ? UI.scale(12) : 0);
	    int sel = selected.getAsInt();
	    int hov = mc.isect(Coord.z, sz) ? (mc.y + sb.val) / RH : -1;
	    for(int i = sb.val / RH; i < r.size(); i++) {
		int y = i * RH - sb.val;
		if(y >= sz.y)
		    break;
		if(i == sel) {
		    g.chcolor(Theme.CTRLHI);
		    g.frect(Coord.of(1, y), Coord.of(w - 2, RH));
		    g.chcolor(Theme.EDGEHI);
		    g.line(Coord.of(1, y), Coord.of(w - 2, y), 1);
		} else if(i == hov) {
		    g.chcolor(255, 255, 255, 14);
		    g.frect(Coord.of(1, y), Coord.of(w - 2, RH));
		}
		g.chcolor();
		Tex t = tex(r.get(i));
		g.reclip(Coord.of(UI.scale(6), y), Coord.of(w - UI.scale(10), RH)).image(t, Coord.of(0, (RH - t.sz().y) / 2));
	    }
	    if(r.isEmpty() && !empty.isEmpty())
		g.image(dimf.render(empty).tex(), Coord.of(UI.scale(6), UI.scale(5)));
	    g.chcolor(Theme.EDGELO);
	    g.rect(Coord.z, sz);
	    g.chcolor();
	    super.draw(g);
	}

	public void mousemove(MouseMoveEvent ev) {
	    mc = ev.c;
	    super.mousemove(ev);
	}

	public boolean mousedown(MouseDownEvent ev) {
	    if(super.mousedown(ev))
		return(true);
	    int i = (ev.c.y + sb.val) / RH;
	    if((ev.b == 1) && (i < rows.get().size()))
		onpick.accept(i);
	    return(true);
	}

	public boolean mousewheel(MouseWheelEvent ev) {
	    sb.ch(ev.a * RH);
	    return(true);
	}
    }

    private ScenarioWindow(BotManager mgr) {
	super(Coord.z, "Scenarios", true);
	this.mgr = mgr;
	int bw = (LW - UI.scale(4)) / 2, y = 0;
	add(new Button(bw, "New", () -> {select(sc.create("New scenario"));}), 0, y);
	confirm(this, bw, "Delete", "Sure?", () -> {
		Scenarios.Scenario s = sc.get(selid);
		if(s != null) {
		    sc.remove(s);
		    selid = -1;
		    rebuild();
		}
	    }, bw + UI.scale(4), y);
	y += UI.scale(28);
	scenarios = add(new Rows(Coord.of(LW, UI.scale(300)), () -> {
		    List<String> r = new ArrayList<>();
		    for(Scenarios.Scenario s : sc.all())
			r.add(s.name + "  (" + s.steps.size() + ")");
		    return(r);
		}, () -> sc.all().indexOf(sc.get(selid)), i -> select(sc.all().get(i))), 0, y);
	scenarios.empty = "No scenarios yet - click New.";
	y += scenarios.sz.y + UI.scale(4);
	add(new Button(bw, "Move up", () -> {Scenarios.Scenario s = sc.get(selid); if(s != null) sc.move(s, -1);}), 0, y);
	add(new Button(bw, "Move down", () -> {Scenarios.Scenario s = sc.get(selid); if(s != null) sc.move(s, 1);}), bw + UI.scale(4), y);
	rebuild();
    }

    private void select(Scenarios.Scenario s) {
	selid = (s == null) ? -1 : s.id;
	rebuild();
    }

    private static void confirm(Widget p, int w, String text, String sure, Runnable action, int x, int y) {
	Button b = p.add(new Button(w, text, (Runnable)null), x, y);
	boolean[] armed = {false};
	b.action(() -> {
		if(armed[0]) {
		    armed[0] = false;
		    b.change(text);
		    action.run();
		} else {
		    armed[0] = true;
		    b.change(sure, new Color(255, 140, 120));
		}
	    });
    }

    private void rebuild() {
	if(right != null)
	    right.destroy();
	right = add(new Widget(Coord.of(RW, UI.scale(360))), Coord.of(LW + GAP, 0));
	Scenarios.Scenario s = sc.get(selid);
	if(s == null) {
	    int y = 0;
	    for(String l : new String[] {
		    "A scenario is a list of bot steps run in order,",
		    "e.g. empty the inventory, fetch seeds, farm, empty again.",
		    "",
		    "Click New, then add steps on the right.",
		    "Scenarios can be scheduled in game (bot menu, e.g.",
		    "\"daily 06:30 scenario id=1\") or by the Scheduler app.",
		}) {
		right.add(new Label(l), 0, y).setcolor(Theme.TEXTDIM);
		y += UI.scale(16);
	    }
	    pack();
	    return;
	}
	editor(right, s);
	pack();
    }

    private int selstep = -1;

    private void editor(Widget p, Scenarios.Scenario s) {
	int y = 0, lw = UI.scale(50);
	p.add(new Label("Name:"), 0, y + UI.scale(3));
	p.add(new TextEntry(RW - lw, s.name) {
		protected void changed() {
		    super.changed();
		    String nm = text().trim();
		    Scenarios.Scenario o = sc.byname(nm);
		    if(!nm.isEmpty() && ((o == null) || (o == s))) {
			s.name = nm;
			sc.save();
		    }
		}
	    }, lw, y);
	y += UI.scale(28);
	CheckBox keep = new CheckBox("Keep going when a step fails (otherwise stop there)");
	keep.a = !s.stoponfail;
	keep.changed(on -> {s.stoponfail = !on; sc.save();});
	p.add(keep, 0, y);
	y += UI.scale(24);
	p.add(new Label(String.format("Run it: \"scenario id=%d\"", s.id)), 0, y).setcolor(Theme.TEXTDIM);
	y += UI.scale(20);
	Rows steps = p.add(new Rows(Coord.of(RW, UI.scale(140)), () -> {
		    List<String> r = new ArrayList<>();
		    for(int i = 0; i < s.steps.size(); i++)
			r.add((i + 1) + ". " + s.steps.get(i));
		    return(r);
		}, () -> selstep, i -> selstep = i), 0, y);
	steps.empty = "No steps yet - add one below.";
	y += steps.sz.y + UI.scale(4);
	int bw = (RW - UI.scale(8)) / 3;
	p.add(new Button(bw, "Step up", () -> movestep(s, -1)), 0, y);
	p.add(new Button(bw, "Step down", () -> movestep(s, 1)), bw + UI.scale(4), y);
	p.add(new Button(bw, "Remove step", () -> {
		    if((selstep >= 0) && (selstep < s.steps.size())) {
			s.steps.remove(selstep);
			selstep = Math.min(selstep, s.steps.size() - 1);
			sc.save();
		    }
		}), (bw + UI.scale(4)) * 2, y);
	y += UI.scale(32);
	/* Adding a step: pick a bot to get its template, adjust, add. */
	p.add(new Label("Add a step:"), 0, y);
	y += UI.scale(18);
	TextEntry line = new TextEntry(RW - UI.scale(94), "");
	int x = 0, tbw = UI.scale(66);
	for(String b : BotManager.registry.keySet()) {
	    if(b.equals("scenario"))
		continue;
	    String tmpl = BotWindow.templates.getOrDefault(b, b);
	    p.add(new Button(tbw, b, () -> line.settext(tmpl)), x, y);
	    x += tbw + UI.scale(4);
	    if(x + tbw > RW) {
		x = 0;
		y += UI.scale(26);
	    }
	}
	if(x > 0)
	    y += UI.scale(26);
	p.add(line, 0, y + UI.scale(1));
	p.add(new Button(UI.scale(90), "Add step", () -> {
		    String l = line.text().trim();
		    if(l.isEmpty())
			return;
		    try {
			for(BotManager.Step st : mgr.parsejob(l)) {
			    if(st.bot.equals("scenario"))
				throw(new IllegalArgumentException("A scenario can't run another scenario"));
			}
		    } catch(IllegalArgumentException e) {
			mgr.log(e.getMessage());
			return;
		    }
		    s.steps.add(l);
		    selstep = s.steps.size() - 1;
		    line.settext("");
		    sc.save();
		}), RW - UI.scale(90), y);
	y += UI.scale(34);
	int rbw = (RW - UI.scale(4)) / 2;
	p.add(new Button(rbw, "Run scenario", () -> mgr.startjob("scenario id=" + s.id)), 0, y);
	p.add(new Button(rbw, "Stop", mgr::stop), rbw + UI.scale(4), y);
	p.pack();
	p.resize(Coord.of(RW, p.sz.y));
    }

    private void movestep(Scenarios.Scenario s, int dir) {
	int i = selstep, j = i + dir;
	if((i < 0) || (j < 0) || (i >= s.steps.size()) || (j >= s.steps.size()))
	    return;
	Collections.swap(s.steps, i, j);
	selstep = j;
	sc.save();
    }

    /** Opens the window in gui, or brings it to the front. */
    public static void open(BotManager mgr) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = mgr.gui.add(new ScenarioWindow(mgr), Utils.getprefc("wndc-scenarios", UI.scale(260, 140)));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-scenarios", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate"))
	    return;
	super.wdgmsg(sender, msg, args);
    }
}
