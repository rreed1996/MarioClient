package haven.bot;

import haven.*;
import java.util.*;

/* Reading a treeplanter's pot: what state it is in, from the info line the game sends with it. */
public class Pots {
    public enum State {EMPTY, FILLING, PLANTED, SPROUTED, DEAD, UNKNOWN}

    public static boolean ispot(String res) {
	return((res != null) && res.startsWith(GameFacts.s("item.treepot")));
    }

    public static boolean ispot(WItem w) {
	return(ispot(BotContext.itemname(w)));
    }

    /* The pot's own info line ("Soil: 2/4, Water: 0.00/1 l", "Planted Plane", "Dead"), or "". */
    public static String line(GItem it) {
	String soil = GameFacts.s("info.pot.soil"), pl = GameFacts.s("info.pot.planted"), sp = GameFacts.s("info.pot.sprouted"), dead = GameFacts.s("info.pot.dead");
	for(String t : Inv.texts(it)) {
	    if(t.startsWith(soil) || t.startsWith(pl) || t.startsWith(sp) || t.equals(dead))
		return(t);
	}
	return("");
    }

    public static State state(String line) {
	if(line.isEmpty())
	    return(State.UNKNOWN);
	if(line.equals(GameFacts.s("info.pot.dead")))
	    return(State.DEAD);
	if(line.startsWith(GameFacts.s("info.pot.sprouted")))
	    return(State.SPROUTED);
	if(line.startsWith(GameFacts.s("info.pot.planted")))
	    return(State.PLANTED);
	if(line.startsWith(GameFacts.s("info.pot.soil")))
	    return(((soil(line) == 0) && (water(line) <= 0)) ? State.EMPTY : State.FILLING);
	return(State.UNKNOWN);
    }

    public static State state(WItem w) {
	return(state(line(w.item)));
    }

    /* The first number after key in a line ("Soil: 2/4" -> 2), -1 if none. */
    private static double after(String line, String key) {
	int i = line.indexOf(key);
	if(i < 0)
	    return(-1);
	java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9]+(?:\\.[0-9]+)?)").matcher(line.substring(i + key.length()));
	return(m.find() ? Double.parseDouble(m.group(1)) : -1);
    }

    public static int soil(String line) {
	return((int)after(line, GameFacts.s("info.pot.soil")));
    }

    public static double water(String line) {
	return(after(line, GameFacts.s("info.pot.water")));
    }

    /* The tree a planted or sprouted pot names ("Planted Plane" -> "Plane"), or "". */
    public static String tree(String line) {
	for(String k : new String[] {GameFacts.s("info.pot.sprouted"), GameFacts.s("info.pot.planted")}) {
	    if(line.startsWith(k))
		return(line.substring(k.length()).trim());
	}
	return("");
    }

    /* The quality of the sapling in a sprouted pot, -1 if not known. */
    public static double saplingq(GItem it) {
	List<Double> n = Inv.numbersafter(it, GameFacts.s("info.pot.sprouted"));
	return(n.isEmpty() ? -1 : n.get(0));
    }
}
