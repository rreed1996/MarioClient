package haven.bot;

import haven.*;
import java.util.*;

/*
 * The character's state in one short line, for recordings' stills:
 * stamina, energy and HP meters and the poses the character shows now
 * (the cues bots wait for), e.g. "stam 84% nrj 71% hp 100% | pose idle".
 */
public class CharState {
    public static String line(GameUI gui) {
	if(gui == null)
	    return("");
	StringBuilder b = new StringBuilder();
	try {
	    meter(b, gui, "stam", "stam");
	    meter(b, gui, "nrj", "nrj");
	    meter(b, gui, "hp", "/hp");
	    Gob pl = (gui.map == null) ? null : gui.map.player();
	    Drawable d = (pl == null) ? null : pl.getattr(Drawable.class);
	    if(d instanceof Composite) {
		List<String> ps = new ArrayList<>();
		for(ResData r : new ArrayList<>(((Composite)d).seenposes)) {
		    try {
			String nm = r.res.get().name;
			ps.add(nm.substring(nm.lastIndexOf('/') + 1));
		    } catch(Loading l) {
		    }
		}
		if(!ps.isEmpty())
		    b.append(b.length() > 0 ? " | " : "").append("pose ").append(String.join(", ", ps));
	    }
	} catch(RuntimeException e) {
	}
	return(b.toString());
    }

    private static void meter(StringBuilder b, GameUI gui, String label, String key) {
	double v = BotContext.meter(gui, key);
	if(v >= 0)
	    b.append(b.length() > 0 ? " " : "").append(label).append(' ').append(Math.round(v * 100)).append('%');
    }

    /* The game's newest message if it came within the last `ms`, else null. */
    public static String recentmsg(GameUI gui, long ms) {
	/* The bots' own chat lines ("[bot] ...") use the same slot. */
	if((gui == null) || (gui.lastmsgtext == null) || gui.lastmsgtext.startsWith("[bot]") || (System.currentTimeMillis() - gui.lastmsgat > ms))
	    return(null);
	return(gui.lastmsgtext);
    }
}
