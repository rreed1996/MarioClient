package haven.bot;

import haven.*;
import java.util.*;

/*
 * Keeps a window on the screen. A window bigger than the screen gets its
 * contents in a scrolling part instead, so nothing is cut off.
 */
public class Fit {
    /* Room left around a window on each side. */
    private static final int MARGIN = UI.scale(20);

    /* A minimized window reports 0x0. The game keeps its last size then, as views
     * of zero size can't be drawn and stop the client. */
    public static boolean usable(Coord sz) {
	return((sz.x > 0) && (sz.y > 0));
    }

    /* Fits w, already added, to the screen it is on. Returns w. */
    public static <T extends Window> T fit(T w) {
	if((w == null) || (w.parent == null))
	    return(w);
	Coord scr = w.parent.sz;
	/* The window's frame around its contents. */
	Coord frame = w.sz.sub(w.csz());
	Coord room = scr.sub(frame).sub(MARGIN * 2, MARGIN * 2);
	Coord in = w.contentsz();
	if((in.x > room.x) || (in.y > room.y))
	    scroll(w, Coord.of(Math.min(in.x, room.x), Math.min(in.y, room.y)));
	onscreen(w);
	return(w);
    }

    /* For a window that redraws its own contents: only kept on the screen. Returns w. */
    public static <T extends Window> T place(T w) {
	if((w != null) && (w.parent != null))
	    onscreen(w);
	return(w);
    }

    /* Moves w back inside the screen, top-left first. */
    public static void onscreen(Widget w) {
	if(w.parent == null)
	    return;
	Coord scr = w.parent.sz;
	int x = Math.max(0, Math.min(w.c.x, scr.x - w.sz.x));
	int y = Math.max(0, Math.min(w.c.y, scr.y - w.sz.y));
	w.c = Coord.of(x, y);
    }

    /* Puts every part of w's contents into a scrolling part of size sz. */
    private static void scroll(Window w, Coord sz) {
	List<Widget> kids = new ArrayList<>();
	for(Widget ch = w.child; ch != null; ch = ch.next) {
	    if(ch != w.deco)
		kids.add(ch);
	}
	Coord bar = Coord.of(UI.scale(16), 0);
	Scrollport sp = new Scrollport(sz.add(bar));
	for(Widget ch : kids) {
	    ch.unlink();
	    ch.parent = sp.cont;
	    ch.link();
	}
	w.add(sp, Coord.z);
	sp.cont.update();
	w.resize(sp.sz);
    }
}
