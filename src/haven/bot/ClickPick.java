package haven.bot;

import haven.*;

/* Lets a bot ask the player to point at an object: the next Shift+left-click on one is taken. */
public class ClickPick {
    private static volatile boolean waiting = false;
    private static volatile Gob picked = null;

    /* Called from the map's click (through ApproachTest.click): true when the click was taken. */
    static boolean click(MapView map, ClickData inf, int button) {
	if(!waiting || (button != 1) || !map.ui.modshift || (inf == null))
	    return(false);
	Gob g = null;
	if(inf.ci instanceof Gob.GobClick)
	    g = ((Gob.GobClick)inf.ci).gob;
	else if(inf.ci instanceof Composited.CompositeClick)
	    g = ((Composited.CompositeClick)inf.ci).gi.gob;
	if(g == null)
	    return(false);
	picked = g;
	waiting = false;
	return(true);
    }

    /* For a window: the next Shift+left-click on an object is taken, read with take(). */
    public static void arm() {
	picked = null;
	waiting = true;
    }

    public static void disarm() {waiting = false;}

    public static boolean armed() {return(waiting);}

    /* The object picked since arm(), once; null if none yet. */
    public static Gob take() {
	Gob g = picked;
	picked = null;
	return(g);
    }

    /* Waits up to timeout ms for the player's Shift+left-click on an object. null if none came. */
    public static Gob await(BotContext ctx, long timeout) {
	picked = null;
	waiting = true;
	try {
	    long end = System.currentTimeMillis() + timeout;
	    while((picked == null) && (System.currentTimeMillis() < end)) {
		ctx.check();
		ctx.touch();
		ctx.sleep(100);
	    }
	    return(picked);
	} finally {
	    waiting = false;
	}
    }
}
