package haven.bot;

import haven.*;
import java.util.*;

/* Edits the herd ranking settings (Herds), one kind of animal at a time, showing only its stats. */
public class HerdWindow extends Window {
    private static HerdWindow open = null;
    private final Map<String, TextEntry> nums = new HashMap<>();
    private final Map<String, CheckBox> checks = new HashMap<>();
    private final Map<String, TextEntry> texts = new HashMap<>();
    private final List<Button> kindbtns = new ArrayList<>();
    private final int top;
    private Widget rows = null, foot = null;
    private Label status;
    private String kind = Herds.KINDS[0];

    private HerdWindow() {
	super(Coord.z, "Herd settings", true);
	int y = 0;
	Widget prev = add(new Label("Each animal's score comes from these. Open the Cattle Roster"), 0, y);
	prev = add(new Label("to see scores and KEEP / CULL on the rows and over the animals."), prev.pos("bl").adds(0, 2));
	y = prev.pos("bl").y + UI.scale(8);
	int x = 0;
	for(int i = 0; i < Herds.KINDS.length; i++) {
	    String k = Herds.KINDS[i];
	    Button b = add(new Button(UI.scale(80), Herds.KINDNAMES[i], () -> show(k)), x, y);
	    kindbtns.add(b);
	    x += UI.scale(86);
	}
	top = y + UI.scale(32);
	show(kind);
    }

    /* Builds the rows for kind k: number settings on the left, yes/no ones on the right. */
    private void show(String k) {
	kind = k;
	for(int i = 0; i < kindbtns.size(); i++)
	    kindbtns.get(i).change(Herds.KINDNAMES[i] + (Herds.KINDS[i].equals(k) ? " <" : ""));
	if(rows != null)
	    rows.destroy();
	if(foot != null)
	    foot.destroy();
	nums.clear();
	checks.clear();
	texts.clear();
	rows = add(new Widget(Coord.z), 0, top);
	int lw = UI.scale(210), rx = UI.scale(290), ly = 0, ry = 0;
	for(Herds.Setting s : Herds.SETTINGS) {
	    if(!s.applies(k))
		continue;
	    if(s.text) {
		rows.add(new Label(s.label + ":"), rx, ry + UI.scale(4)).settip(s.tip);
		TextEntry t = rows.add(new TextEntry(UI.scale(130), Herds.get(k, s.key)), rx + UI.scale(100), ry + UI.scale(1));
		t.settip(s.tip);
		texts.put(s.key, t);
		ry += UI.scale(22);
	    } else if(s.yesno) {
		CheckBox c = rows.add(new CheckBox(s.label), rx, ry + UI.scale(2));
		c.settip(s.tip);
		c.a = Herds.yes(k, s.key);
		checks.put(s.key, c);
		ry += UI.scale(22);
	    } else {
		rows.add(new Label(s.label + ":"), 0, ly + UI.scale(4)).settip(s.tip);
		TextEntry t = rows.add(new TextEntry(UI.scale(60), Herds.get(k, s.key)), lw, ly + UI.scale(1));
		t.settip(s.tip);
		nums.put(s.key, t);
		ly += UI.scale(22);
	    }
	}
	rows.pack();
	foot = add(new Widget(Coord.z), 0, top + Math.max(ly, ry) + UI.scale(6));
	foot.add(new Button(UI.scale(80), "Save", this::save), 0, 0);
	foot.add(new Button(UI.scale(110), "Defaults", this::defaults), UI.scale(86), 0)
	    .settip("Puts this kind's default values in the boxes; Save keeps them");
	status = foot.add(new Label(""), 0, UI.scale(30));
	foot.pack();
	pack();
    }

    private void defaults() {
	for(Herds.Setting s : Herds.SETTINGS) {
	    if(checks.containsKey(s.key))
		checks.get(s.key).a = s.def.equals("yes");
	    else if(texts.containsKey(s.key))
		texts.get(s.key).settext(s.def);
	    else if(nums.containsKey(s.key))
		nums.get(s.key).settext(s.def);
	}
	status.settext("Defaults shown. Press Save to keep them.");
    }

    private void save() {
	Map<String, String> nv = new HashMap<>();
	for(Herds.Setting s : Herds.SETTINGS) {
	    if(checks.containsKey(s.key)) {
		nv.put(s.key, checks.get(s.key).a ? "yes" : "no");
	    } else if(texts.containsKey(s.key)) {
		nv.put(s.key, texts.get(s.key).text().trim());
	    } else if(nums.containsKey(s.key)) {
		String t = nums.get(s.key).text().trim();
		try {
		    double v = Double.parseDouble(t);
		    if(v < 0)
			throw(new NumberFormatException());
		} catch(NumberFormatException e) {
		    status.settext(s.label + ": not a number (0 or more)");
		    return;
		}
		nv.put(s.key, t);
	    }
	}
	Herds.set(kind, nv);
	status.settext("Saved.");
    }

    /* Opens the window in gui, or brings it to the front. */
    public static void open(GameUI gui) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.fit(gui.add(new HerdWindow(), Utils.getprefc("wndc-herds", UI.scale(320, 140))));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-herds", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate")) {
	    save();
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
