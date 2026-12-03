package haven;

import java.util.*;
import haven.bot.*;

/**
 * MarioClient: the small Run box the bot bar opens for a bot that needs
 * details. The job is filled in; the words in capitals (AREA, ITEM, PLACE,
 * N) are to be replaced. Clicking an area name below puts it in place of
 * the next AREA (or PLACE). Run (or Enter) starts it.
 */
public class BotRunWnd extends Window {
    private static BotRunWnd cur = null;
    private final BotManager mgr;
    private final TextEntry job;
    private final TextEntry name;
    private final BotCatalog.Entry src;

    public static void open(GameUI gui, BotManager mgr, BotCatalog.Entry e) {
	if((cur != null) && (cur.parent != null))
	    cur.reqdestroy();
	cur = gui.add(new BotRunWnd(mgr, e), Utils.getprefc("wndc-botrun", UI.scale(300, 200)));
	cur.raise();
    }

    private BotRunWnd(BotManager mgr, BotCatalog.Entry e) {
	super(Coord.z, "Run: " + e.title, true);
	this.mgr = mgr;
	this.src = e;
	int w = UI.scale(340);
	Widget prev = add(new Label("Replace the words in capitals, then Run."), 0, 0);
	job = add(new TextEntry(w, e.job) {
		public void activate(String text) {run();}
	    }, 0, prev.pos("bl").adds(0, 6).y);
	prev = job;
	/* Area names to click in. */
	List<String> names = new ArrayList<>();
	for(Areas.Area a : mgr.areas.all())
	    names.add(a.name);
	Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
	if(!names.isEmpty()) {
	    prev = add(new Label("Areas (click to fill in):"), 0, prev.pos("bl").adds(0, 8).y);
	    int x = 0, y = prev.pos("bl").adds(0, 4).y, rowh = 0;
	    for(String nm : names) {
		Button b = new Button(Math.max(UI.scale(50), Text.std.strsize(nm).x + UI.scale(16)), nm, false).action(() -> fill(nm));
		if((x > 0) && (x + b.sz.x > w)) {
		    x = 0;
		    y += rowh + UI.scale(3);
		    rowh = 0;
		}
		add(b, x, y);
		x += b.sz.x + UI.scale(3);
		rowh = Math.max(rowh, b.sz.y);
	    }
	    prev = add(new Widget(Coord.of(1, 1)), 0, y + rowh);
	}
	Widget run = add(new Button(UI.scale(100), "Run", false).action(this::run), 0, prev.pos("bl").adds(0, 10).y);
	add(new Button(UI.scale(100), "Cancel", false).action(this::reqdestroy), run.pos("ur").adds(UI.scale(8), 0).x, run.c.y);
	/* Save the filled-in job as a button of its own on the bar (owner). */
	prev = add(new Label("Or keep it as your own button:"), 0, run.pos("bl").adds(0, 12).y);
	name = add(new TextEntry(w - UI.scale(118), e.title), 0, prev.pos("bl").adds(0, 4).y);
	add(new Button(UI.scale(110), "Add to bar", false).action(this::addbar), w - UI.scale(110), name.c.y - UI.scale(2));
	pack();
	setfocus(job);
    }

    /** Puts name in place of the next AREA (or PLACE) in the job. */
    private void fill(String name) {
	String t = job.text();
	String v = name.contains(" ") ? ("\"" + name + "\"") : name;
	for(String ph : new String[] {"AREA", "PLACE"}) {
	    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + ph + "\\b").matcher(t);
	    if(m.find()) {
		job.settext(t.substring(0, m.start()) + v + t.substring(m.end()));
		return;
	    }
	}
    }

    /** Saves the job as a custom bar button, in the same category, with the same icon. */
    private void addbar() {
	String t = job.text().trim();
	String n = name.text().trim();
	if(BotCatalog.Entry.asks(t)) {
	    mgr.log("Fill in the words in capitals first: " + t);
	    return;
	}
	if(n.isEmpty())
	    n = t;
	BotCatalog.addcustom(n, t, src.icon, src.cat);
	mgr.log("Added \"" + n + "\" to the bot bar");
	reqdestroy();
    }

    private void run() {
	String t = job.text().trim();
	if(t.matches(".*\\b(AREA|ITEM|PLACE|N)\\b.*")) {
	    mgr.log("Fill in the words in capitals first: " + t);
	    return;
	}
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

    public void destroy() {
	Utils.setprefc("wndc-botrun", c);
	super.destroy();
    }
}
