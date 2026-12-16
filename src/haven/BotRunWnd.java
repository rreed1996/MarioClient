package haven;

import java.util.*;
import haven.bot.*;

/* Run box of the bot bar: a form built from BotParams plus the editable job line. */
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
	cur = haven.bot.Fit.fit(gui.add(new BotRunWnd(mgr, e), Utils.getprefc("wndc-botrun", UI.scale(300, 200))));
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
	    /* The label column is as wide as the longest label. Tick boxes carry their own text. */
	    for(BotParams.P p : b.params) {
		if(p.kind != BotParams.Kind.YESNO)
		    LX = Math.max(LX, Text.render(p.label + (p.required ? " *" : "")).sz().x + UI.scale(10));
	    }
	    W = Math.max(W, LX + UI.scale(230));
	    for(BotParams.P p : b.params) {
		vals.putIfAbsent(p.name, p.def);
		if(p.kind == BotParams.Kind.YESNO) {
		    Widget cb = add(control(p, W), 0, y);
		    y += cb.sz.y + UI.scale(6);
		    continue;
		}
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
	/* Save the filled-in job as a button of its own on the bar. */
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

    /* The control for one setting. */
    private Widget control(BotParams.P p, int w) {
	String v = vals.getOrDefault(p.name, "");
	switch(p.kind) {
	case YESNO:
	    CheckBox cb = new CheckBox(p.label) {
		    {a = v.toLowerCase().startsWith("y");}
		    public void set(boolean on) {a = on; BotRunWnd.this.set(p.name, on ? "yes" : "no");}
		};
	    cb.settip(p.desc);
	    return(cb);
	case CHOICE: {
	    /* A drop-down list, like the areas. */
	    /* An empty choice is shown as "(not set)": the bot works it out (e.g. the crop from the area). */
	    final String UNSET = "(not set)";
	    String v0 = v.isEmpty() ? p.choices[0] : v;
	    Button bt = new Button(Math.min(w, UI.scale(220)), v0.isEmpty() ? UNSET : v0, false);
	    List<String> shown = new ArrayList<>();
	    for(String c : p.choices)
		shown.add(c.isEmpty() ? UNSET : c);
	    bt.action(() -> list(bt, shown, n -> {bt.change(n); set(p.name, n.equals(UNSET) ? "" : n);}));
	    bt.settip(p.desc);
	    return(bt);
	}
	case AREA:
	case SCENARIO:
	case WOOD:
	case STONE:
	case TOOL: {
	    String none = (p.kind == BotParams.Kind.TOOL) ? "(none)" : (p.kind == BotParams.Kind.WOOD) ? p.def : "(choose)";
	    Button bt = new Button(Math.min(w, UI.scale(220)), v.isEmpty() ? none : v, false);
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

    /* Areas (only those with the setting's role, if it has one) or scenarios to pick from, under the button. */
    private void pick(Button bt, BotParams.P p) {
	if(menu != null) {
	    closemenu();
	    return;
	}
	List<String> names = new ArrayList<>();
	if(p.kind == BotParams.Kind.SCENARIO) {
	    for(Scenarios.Scenario s : Scenarios.get().all())
		names.add(s.name);
	} else if(p.kind == BotParams.Kind.WOOD) {
	    names.add(p.def);
	    names.addAll(haven.bot.Trees.kindnames());
	} else if(p.kind == BotParams.Kind.TOOL) {
	    names.add("(none)");
	    names.addAll(haven.bot.ToolLib.names());
	    if(names.size() == 1)
		mgr.log("No tools known yet: put a tool in the character's hand once and it is added");
	    list(bt, names, n -> {bt.change(n); set(p.name, n.equals("(none)") ? "" : n);});
	    return;
	} else if(p.kind == BotParams.Kind.STONE) {
	    names.addAll(haven.bot.Paving.stonenames(mgr.areas.all()));
	    names.addAll(haven.bot.Paving.inventoryoffers(mgr.gui, new ArrayList<>(names)));
	    if(names.isEmpty()) {
		mgr.log("No stone known yet: carry one in your inventory and pick it here");
		return;
	    }
	    list(bt, names, n -> {String k = haven.bot.Paving.picked(mgr.gui, n); bt.change(k); set(p.name, k);});
	    return;
	} else {
	    for(Areas.Area a : mgr.areas.all()) {
		if((p.role == null) || a.has(p.role, null))
		    names.add(a.name);
	    }
	    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
	}
	if(names.isEmpty()) {
	    if(p.kind == BotParams.Kind.SCENARIO)
		mgr.log("No scenarios yet");
	    else if(p.role != null)
		mgr.log("No area has the " + Areas.pretty(rolename(p.role)) + " role: give one that role in Bots > Areas");
	    else
		mgr.log("No areas yet: draw them in Bots > Areas");
	    return;
	}
	list(bt, names, n -> {bt.change(n); set(p.name, n);});
    }

    private static String rolename(String role) {
	int c = role.indexOf(':');
	return(((c < 0) ? role : role.substring(0, c)).toLowerCase());
    }

    /* A drop-down list under bt, on the screen itself (not clipped by this window), scrolling past 12 rows. */
    private void list(Button bt, List<String> names, java.util.function.Consumer<String> pick) {
	if(menu != null) {
	    closemenu();
	    return;
	}
	int w = Math.max(bt.sz.x, UI.scale(220)), pad = UI.scale(4), bh = UI.scale(24);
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
			closemenu();
			pick.accept(n);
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

    /* Saves the job as a custom bar button, in the same category, with the same icon. */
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
