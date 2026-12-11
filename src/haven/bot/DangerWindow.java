package haven.bot;

import haven.*;
import java.util.*;

/* The dangerous animal list (Danger): the distance, animals added by Shift+click, each removable. */
public class DangerWindow extends Window {
    private static DangerWindow open = null;
    private final TextEntry dist;
    private final Button pick;
    private final Label msg;
    private Widget rows = null;
    private final Coord rowc;
    private List<String> shown = Collections.emptyList();

    public static void open(GameUI gui) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.fit(gui.add(new DangerWindow(), Utils.getprefc("wndc-danger", UI.scale(320, 160))));
    }

    private DangerWindow() {
	super(Coord.z, "Dangerous animals", true);
	Widget prev = add(new Label("Jobs in a network flagged in the Waypoints window watch for these"), 0, 0);
	prev = add(new Label("animals and keep this far from them, and run from strangers."), prev.pos("bl").adds(0, 2));
	int y = prev.pos("bl").adds(0, 10).y;
	add(new Label("Keep away (tiles):"), 0, y + UI.scale(4));
	dist = add(new TextEntry(UI.scale(50), Integer.toString(Danger.tiles())) {
		public void activate(String text) {setdist(text);}
	    }, UI.scale(120), y);
	add(new Button(UI.scale(50), "Set", () -> setdist(dist.text())), UI.scale(176), y - UI.scale(1));
	y += UI.scale(30);
	pick = add(new Button(UI.scale(230), "Add by Shift+click", this::arm), 0, y);
	pick.settip("Then Shift+left-click an animal in the world. A dead one shows whether the bots see it as dead");
	y += UI.scale(28);
	msg = add(new Label(""), 0, y);
	msg.setcolor(Theme.TEXTDIM);
	y += UI.scale(20);
	rowc = Coord.of(0, y);
	rebuild();
    }

    private void setdist(String text) {
	try {
	    Danger.settiles(Integer.parseInt(text.trim()));
	    msg.settext("Keeping " + Danger.tiles() + " tiles away.");
	} catch(NumberFormatException e) {
	    msg.settext("\"" + text + "\" is not a number of tiles.");
	}
	dist.settext(Integer.toString(Danger.tiles()));
    }

    private void arm() {
	if(ClickPick.armed()) {
	    ClickPick.disarm();
	    pick.change("Add by Shift+click");
	    msg.settext("");
	    return;
	}
	ClickPick.arm();
	pick.change("Cancel");
	msg.settext("Shift+left-click an animal.");
    }

    /* Two columns: the animal's short name and a button taking it off. */
    private void rebuild() {
	if(rows != null)
	    rows.destroy();
	shown = Danger.animals();
	rows = add(new Widget(Coord.z), rowc);
	int cw = UI.scale(170), rh = UI.scale(24);
	for(int i = 0; i < shown.size(); i++) {
	    String a = shown.get(i);
	    int x = (i % 2) * cw, y = (i / 2) * rh;
	    rows.add(new Button(UI.scale(24), "x", () -> {Danger.remove(a); rebuild();}), x, y).settip("Take " + a + " off the list");
	    rows.add(new Label(Danger.kind(a)), x + UI.scale(30), y + UI.scale(4)).settip(a);
	}
	if(shown.isEmpty())
	    rows.add(new Label("No animals: none are watched for."), 0, 0);
	rows.pack();
	pack();
    }

    public void tick(double dt) {
	super.tick(dt);
	Gob g = ClickPick.take();
	if(g != null) {
	    picked(g);
	    pick.change("Add by Shift+click");
	}
	if(!shown.equals(Danger.animals()))
	    rebuild();
    }

    private void picked(Gob g) {
	String nm = BotContext.resname(g);
	GameUI gui = getparent(GameUI.class);
	if(gui != null)
	    BotManager.get(gui).log("Dangerous animals: picked " + nm + ", " + BotContext.looks(g));
	if((nm == null) || !nm.startsWith(GameFacts.s("dir.animals"))) {
	    msg.settext("Not an animal: " + ((nm == null) ? "unknown" : nm));
	    return;
	}
	if(BotContext.dead(g)) {
	    msg.settext("This " + Danger.kind(nm) + " is dead: the bots pass over it.");
	    return;
	}
	if(Danger.add(nm))
	    msg.settext("Added " + Danger.kind(nm) + " (" + nm + "). If it is dead, its look isn't known as dead yet.");
	else
	    msg.settext(Danger.kind(nm) + " is already on the list (alive by its look).");
	rebuild();
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    ClickPick.disarm();
	    Utils.setprefc("wndc-danger", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
