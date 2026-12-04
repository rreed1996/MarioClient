package haven;

import java.util.*;
import haven.bot.*;

/**
 * MarioClient: the Run box of the bot bar. For a bot with declared settings
 * (BotParams) it shows a form: areas picked from a list (by role where the
 * bot wants one), choices stepped through with a button, yes/no boxes,
 * numbers and text. The job line below follows the form and can also be
 * edited directly. Run (or Enter) starts it; "Add to bar" keeps it as a
 * button of its own.
 */
public class BotRunWnd extends Window {
    private static BotRunWnd cur = null;
    private final BotManager mgr;
    private final BotCatalog.Entry src;
    private final String botid;
    private final Map<String, String> vals = new LinkedHashMap<>();
    private final TextEntry job, name;
    private Widget menu = null;

    public static void open(GameUI gui, BotManager mgr, BotCatalog.Entry e) {
	if((cur != null) && (cur.parent != null))
	    cur.reqdestroy();
	cur = gui.add(new BotRunWnd(mgr, e), Utils.getprefc("wndc-botrun", UI.scale(300, 200)));
	cur.raise();
    }

    private static boolean placeholder(String v) {
	return(v.matches("AREA|ITEM|PLACE|N"));
    }

    private BotRunWnd(BotManager mgr, BotCatalog.Entry e) {
	super(Coord.z, "Run: " + e.title, true);
	this.mgr = mgr;
	this.src = e;
	List<String> w0 = BotManager.words(e.job);
	this.botid = w0.isEmpty() ? "" : w0.get(0);
	Map<String, String> init = BotParams.values(e.job);
	if(init != null) {
	    for(Map.Entry<String, String> kv : init.entrySet())
		vals.put(kv.getKey(), placeholder(kv.getValue()) ? "" : kv.getValue());
	}
	int W = UI.scale(360), LX = UI.scale(130);
	Widget prev = null;
	int y = 0;
	BotParams.Bot b = BotParams.get(botid);
	if(b != null) {
	    for(BotParams.P p : b.params) {
		vals.putIfAbsent(p.name, p.def);
		Label l = add(new Label(p.label + (p.required ? " *" : "")), 0, y + UI.scale(3));
		l.settip(p.desc);
		Widget ctl = control(p, W - LX);
		add(ctl, LX, y);
		y += Math.max(ctl.sz.y, l.sz.y) + UI.scale(6);
	    }
	} else {
	    add(new Label("Replace the words in capitals, then Run."), 0, y);
	    y += UI.scale(20);
	}
	prev = add(new Label("Job:"), 0, y + UI.scale(4));
	job = add(new TextEntry(W - UI.scale(40), e.job) {
		public void activate(String text) {run();}
	    }, UI.scale(40), y);
	if(b != null)
	    job.settext(BotParams.job(botid, vals));
	prev = job;
	Widget run = add(new Button(UI.scale(100), "Run", false).action(this::run), 0, prev.pos("bl").adds(0, 10).y);
	add(new Button(UI.scale(100), "Cancel", false).action(this::reqdestroy), run.pos("ur").adds(UI.scale(8), 0).x, run.c.y);
	/* Save the filled-in job as a button of its own on the bar (owner). */
	prev = add(new Label("Or keep it as your own button:"), 0, run.pos("bl").adds(0, 12).y);
	name = add(new TextEntry(W - UI.scale(118), e.title), 0, prev.pos("bl").adds(0, 4).y);
	add(new Button(UI.scale(110), "Add to bar", false).action(this::addbar), W - UI.scale(110), name.c.y - UI.scale(2));
	pack();
	setfocus(job);
    }

    private void set(String k, String v) {
	vals.put(k, v);
	job.settext(BotParams.job(botid, vals));
    }

    /** The control for one setting. */
    private Widget control(BotParams.P p, int w) {
	String v = vals.getOrDefault(p.name, "");
	switch(p.kind) {
	case YESNO:
	    return(new CheckBox("") {
		    {a = v.toLowerCase().startsWith("y");}
		    public void set(boolean on) {a = on; BotRunWnd.this.set(p.name, on ? "yes" : "no");}
		});
	case CHOICE: {
	    Button bt = new Button(Math.min(w, UI.scale(160)), v.isEmpty() ? p.choices[0] : v, false);
	    bt.action(() -> {
		    List<String> cs = Arrays.asList(p.choices);
		    String nv = cs.get(Utils.floormod(cs.indexOf(vals.getOrDefault(p.name, p.choices[0])) + 1, cs.size()));
		    bt.change(nv);
		    set(p.name, nv);
		});
	    bt.settip(p.desc + " (click to change)");
	    return(bt);
	}
	case AREA:
	case SCENARIO: {
	    Button bt = new Button(Math.min(w, UI.scale(220)), v.isEmpty() ? "(choose)" : v, false);
	    bt.action(() -> pick(bt, p));
	    bt.settip(p.desc);
	    return(bt);
	}
	default: {
	    TextEntry te = new TextEntry((p.kind == BotParams.Kind.NUMBER) ? UI.scale(70) : Math.min(w, UI.scale(220)), v) {
		    protected void changed() {BotRunWnd.this.set(p.name, text());}
		};
	    te.settip(p.desc);
	    return(te);
	}
	}
    }

    /** A list of areas (with the bot's role first) or scenarios to pick from, under the button. */
    private void pick(Button bt, BotParams.P p) {
	if(menu != null) {
	    closemenu();
	    return;
	}
	List<String> names = new ArrayList<>();
	if(p.kind == BotParams.Kind.SCENARIO) {
	    for(Scenarios.Scenario s : Scenarios.get().all())
		names.add(s.name);
	} else {
	    List<String> withrole = new ArrayList<>(), rest = new ArrayList<>();
	    for(Areas.Area a : mgr.areas.all())
		(((p.role != null) && a.has(p.role, null)) ? withrole : rest).add(a.name);
	    Collections.sort(withrole, String.CASE_INSENSITIVE_ORDER);
	    Collections.sort(rest, String.CASE_INSENSITIVE_ORDER);
	    names.addAll(withrole);
	    names.addAll(rest);
	}
	if(names.isEmpty()) {
	    mgr.log((p.kind == BotParams.Kind.SCENARIO) ? "No scenarios yet" : "No areas yet: draw them in Bots > Areas");
	    return;
	}
	/* Owner: the list was cut off by the window and showed only 12. It now
	 * goes on the screen itself (not clipped by this window), every name
	 * in it, with a scroll bar (and the mouse wheel) past 12 rows. */
	int w = UI.scale(220), pad = UI.scale(4), bh = UI.scale(24);
	Widget root = ui.root;
	Coord at = bt.rootpos();
	int below = root.sz.y - (at.y + bt.sz.y + UI.scale(2)) - pad, above = at.y - UI.scale(2) - pad;
	int full = (names.size() * bh) + (2 * pad);
	int room = Math.min(Math.max(below, above), (12 * bh) + (2 * pad));
	int h = Math.min(full, Math.max(room, bh + (2 * pad)));
	Widget m = new Widget(Coord.of(w, h)) {
		public void draw(GOut g) {
		    Theme.panel(g, Coord.z, sz, Theme.BODY);
		    super.draw(g);
		}
	    };
	Widget host = m;
	int bw = w - (2 * pad), x = pad, y = pad;
	if(full > h) {
	    Scrollport sp = m.add(new Scrollport(Coord.of(w - (2 * pad), h - (2 * pad))), pad, pad);
	    host = sp.cont;
	    bw = sp.cont.sz.x - UI.scale(2);
	    x = y = 0;
	}
	for(String n : names) {
	    host.add(new Button(bw, n, false).action(() -> {
			bt.change(n);
			set(p.name, n);
			closemenu();
		    }), x, y);
	    y += bh;
	}
	int my = ((full <= below) || (below >= above)) ? at.y + bt.sz.y + UI.scale(2) : at.y - UI.scale(2) - h;
	int mx = Math.max(0, Math.min(at.x, root.sz.x - w));
	menu = root.add(m, Coord.of(mx, my));
	menu.raise();
    }

    private void closemenu() {
	if(menu != null) {
	    menu.reqdestroy();
	    menu = null;
	}
    }

    public void destroy() {
	closemenu();
	Utils.setprefc("wndc-botrun", c);
	super.destroy();
    }

    private boolean ready(String t) {
	if(BotCatalog.Entry.asks(t)) {
	    mgr.log("Fill in the words in capitals first: " + t);
	    return(false);
	}
	Map<String, String> v = BotParams.values(t);
	List<String> miss = (v == null) ? Collections.emptyList() : BotParams.missing(botid, v);
	if(!miss.isEmpty()) {
	    mgr.log("Fill in first: " + String.join(", ", miss));
	    return(false);
	}
	return(true);
    }

    /** Saves the job as a custom bar button, in the same category, with the same icon. */
    private void addbar() {
	String t = job.text().trim();
	String n = name.text().trim();
	if(!ready(t))
	    return;
	if(n.isEmpty())
	    n = t;
	BotCatalog.addcustom(n, t, src.icon, src.cat);
	mgr.log("Added \"" + n + "\" to the bot bar");
	reqdestroy();
    }

    private void run() {
	String t = job.text().trim();
	if(!ready(t))
	    return;
	if(mgr.startjob(t))
	    reqdestroy();
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    reqdestroy();
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }

}
