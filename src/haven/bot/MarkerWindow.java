package haven.bot;

import haven.*;
import java.util.*;

/**
 * State numbers and amounts the bots rely on, shown and changed in the
 * game (owner, 2026-12-05: objects like chicken coops, whose one state
 * number says several things at once, are not learned like containers and
 * piles; their numbers are settings, so they can be put right if a game
 * update changes them). Lists the game facts of kind "State number" and
 * "Amount" (GameFacts), each with what it means, its value and a Default
 * button. The same values as `!fact` in Discord and gamefacts.txt; a change
 * takes effect at the game's next start. Opened from Options > Custom
 * settings > Bots.
 */
public class MarkerWindow extends Window {
    private static MarkerWindow open = null;
    private final Label status;

    public static void open(Widget from) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = from.ui.root.add(new MarkerWindow(), Utils.getprefc("wndc-markers", UI.scale(320, 140)));
    }

    private MarkerWindow() {
	super(Coord.z, "State numbers", true);
	Widget prev = add(new Label("What the bots take each object's state number to mean. Change one only"), 0, 0);
	prev = add(new Label("if a game update changed it (the bot log and Discord say when one disagrees"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("with what an opened window shows). Changes apply after the game restarts."), prev.pos("bl").adds(0, 2));
	int y = prev.pos("bl").adds(0, 10).y;
	int vx = UI.scale(330), bx = vx + UI.scale(70);
	GameFacts.Kind last = null;
	for(GameFacts.Fact f : GameFacts.all()) {
	    if((f.kind != GameFacts.Kind.MARKER) && (f.kind != GameFacts.Kind.NUMBER))
		continue;
	    if(f.kind != last) {
		last = f.kind;
		Label h = add(new Label((f.kind == GameFacts.Kind.MARKER) ? "State numbers" : "Amounts", Theme.capf), 0, y + UI.scale(6));
		y = h.pos("bl").adds(0, 4).y;
	    }
	    Label name = add(new Label(f.note), UI.scale(10), y + UI.scale(3));
	    name.settip(f.key + " (default " + f.def + ")");
	    final TextEntry val = add(new TextEntry(UI.scale(60), f.value()) {
		    public void activate(String text) {
			save(f, text, this);
		    }
		}, vx, y);
	    add(new Button(UI.scale(60), "Set", false).action(() -> save(f, val.text(), val)), bx, y - UI.scale(1));
	    add(new Button(UI.scale(70), "Default", false).action(() -> save(f, null, val)), bx + UI.scale(64), y - UI.scale(1));
	    y += val.sz.y + UI.scale(5);
	}
	status = add(new Label(""), 0, y + UI.scale(6));
	status.setcolor(Theme.TEXTDIM);
	pack();
    }

    private void save(GameFacts.Fact f, String text, TextEntry val) {
	if(text != null) {
	    text = text.trim();
	    try {
		Double.parseDouble(text);
	    } catch(NumberFormatException e) {
		status.settext("\"" + text + "\" is not a number; nothing changed.");
		return;
	    }
	}
	try {
	    GameFacts.set(f.key, text);
	} catch(RuntimeException e) {
	    status.settext("Could not save: " + e.getMessage());
	    return;
	}
	val.settext(f.value());
	status.settext(f.note + ": " + f.value() + (f.changed() ? (" (default " + f.def + ")") : " (the default)") + ". Applies after the game restarts.");
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-markers", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
