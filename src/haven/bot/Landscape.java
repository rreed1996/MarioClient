package haven.bot;

import haven.*;
import java.lang.reflect.*;
import java.util.*;

/*
 * Levelling ground with the game's land survey. Roles: "landscape:ID" (ground to level, ID the Height
 * reference area it follows) and "heightref". "soildump" on a Dumping zone takes the soil left over.
 * Heights are in the survey's own steps (0.1 m): the ground height times the window's gran, rounded.
 */
public class Landscape {
    public static final String ROLE = "landscape", REF = "heightref", SOILDUMP = "soildump";

    /* Hidden specs, kept off the role list. */
    public static boolean isspec(String s) {
	return(s.equalsIgnoreCase(SOILDUMP));
    }

    public static boolean soildump(Areas.Area a) {
	return(a.has("dump", null) && a.specs.stream().anyMatch(s -> s.equalsIgnoreCase(SOILDUMP)));
    }

    public static List<String> withsoildump(List<String> specs, boolean on) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    if(!s.equalsIgnoreCase(SOILDUMP))
		ret.add(s);
	}
	if(on)
	    ret.add(SOILDUMP);
	return(ret);
    }

    /* The id of the Height reference area a landscaping area follows, 0 if none is chosen. */
    public static int refid(Areas.Area a) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && s.substring(0, c).equalsIgnoreCase(ROLE)) {
		try {
		    return(Integer.parseInt(s.substring(c + 1).trim()));
		} catch(NumberFormatException e) {
		    return(0);
		}
	    }
	}
	return(0);
    }

    /*
     * The reference a landscaping area follows: the one chosen, else (none chosen, or the chosen one
     * deleted or no longer a reference) the only one there is, else null.
     */
    public static Areas.Area ref(Areas areas, Areas.Area a) {
	int id = refid(a);
	if(id > 0) {
	    Areas.Area r = areas.get(id);
	    if((r != null) && r.has(REF, null))
		return(r);
	}
	Areas.Area only = null;
	for(Areas.Area r : areas.all()) {
	    if(r.has(REF, null)) {
		if(only != null)
		    return(null);
		only = r;
	    }
	}
	return(only);
    }

    /* Heights */

    /* The ground heights at the corners of tiles t, row by row from the north-west. Loading when not loaded. */
    public static double[] corners(MCache map, haven.Area t) {
	int w = t.sz().x + 1, h = t.sz().y + 1;
	double[] ret = new double[w * h];
	for(int y = 0; y < h; y++) {
	    for(int x = 0; x < w; x++)
		ret[(y * w) + x] = map.getfz(t.ul.add(x, y));
	}
	return(ret);
    }

    public static int steps(double z, float gran) {
	return(Math.round((float)z * gran));
    }

    /* What is still to dig in tiles t: every corner's steps above target, added up (the window's "soil to dig"). */
    public static int todig(MCache map, haven.Area t, float gran, int target) {
	int n = 0;
	for(double z : corners(map, t)) {
	    int s = steps(z, gran);
	    if(s > target)
		n += s - target;
	}
	return(n);
    }

    /* Corners above and below target, in survey steps. */
    public static int[] offlevel(MCache map, haven.Area t, float gran, int target) {
	int hi = 0, lo = 0;
	for(double z : corners(map, t)) {
	    int s = steps(z, gran);
	    if(s > target) hi++;
	    else if(s < target) lo++;
	}
	return(new int[] {hi, lo});
    }

    /*
     * A rectangle of tiles inside within, at most max tiles a side, around the lowest corner of grid
     * (steps, (within width + 1) wide, row by row), with no corner above target and at least one below:
     * a survey over it can only fill. Null when no corner is below target.
     */
    public static haven.Area fillrect(int[] grid, haven.Area within, int target, int max) {
	int w = within.sz().x + 1, h = within.sz().y + 1;
	int best = -1;
	for(int i = 0; i < grid.length; i++) {
	    if((grid[i] < target) && ((best < 0) || (grid[i] < grid[best])))
		best = i;
	}
	if(best < 0)
	    return(null);
	int bx = best % w, by = best / w;
	/* A tile with the corner on it: the corner's tile, or the one left of or above it at the far edges. */
	int tx = Math.min(bx, w - 2), ty = Math.min(by, h - 2);
	int[] r = {tx, ty, tx + 1, ty + 1};
	if(!fills(grid, w, r, target))
	    return(null);
	boolean grew = true;
	while(grew) {
	    grew = false;
	    for(int side = 0; side < 4; side++) {
		int[] n = r.clone();
		if(side == 0) n[0]--;
		else if(side == 1) n[1]--;
		else if(side == 2) n[2]++;
		else n[3]++;
		if((n[0] < 0) || (n[1] < 0) || (n[2] > w - 1) || (n[3] > h - 1))
		    continue;
		if((n[2] - n[0] > max) || (n[3] - n[1] > max))
		    continue;
		if(fills(grid, w, n, target)) {
		    r = n;
		    grew = true;
		}
	    }
	}
	return(haven.Area.corn(within.ul.add(r[0], r[1]), within.ul.add(r[2], r[3])));
    }

    /* No corner of the tile rectangle r (corner indices x0, y0, x1, y1) above target. */
    private static boolean fills(int[] grid, int w, int[] r, int target) {
	for(int y = r[1]; y <= r[3]; y++) {
	    for(int x = r[0]; x <= r[2]; x++) {
		if(grid[(y * w) + x] > target)
		    return(false);
	    }
	}
	return(true);
    }

    /* The survey window (its class comes from the game's own resource, so it is reached by its fields) */

    public static Window window(BotContext ctx) {
	return(ctx.window(GameFacts.s("win.survey")));
    }

    private static Object data(Window w) throws ReflectiveOperationException {
	return(w.getClass().getField("data").get(w));
    }

    /* Height steps per unit of ground height, or NaN when the window isn't the survey's. */
    public static float gran(Window w) {
	try {
	    return(data(w).getClass().getField("gran").getFloat(data(w)));
	} catch(ReflectiveOperationException | RuntimeException e) {
	    return(Float.NaN);
	}
    }

    /* Sets every corner of the survey's target to height target (steps) and sends it. */
    public static boolean settarget(BotContext ctx, Window w, int target) {
	try {
	    Object d = data(w);
	    int[] dz = (int[])d.getClass().getField("dz").get(d);
	    float[] wz = (float[])d.getClass().getField("wz").get(d);
	    Object[] enc;
	    synchronized(ctx.ui) {
		Arrays.fill(dz, target);
		Arrays.fill(wz, target);
		enc = (Object[])d.getClass().getMethod("encode").invoke(d);
		w.wdgmsg("data", enc);
	    }
	    return(true);
	} catch(ReflectiveOperationException | RuntimeException e) {
	    ctx.log("Survey: couldn't set the height (%s)", e);
	    return(false);
	}
    }

    /* Presses Dig (the window's "lvl") and Remove ("rm"). */
    public static void dig(BotContext ctx, Window w) {
	ctx.touch();
	synchronized(ctx.ui) {w.wdgmsg("lvl");}
    }

    public static void remove(BotContext ctx, Window w) {
	ctx.touch();
	synchronized(ctx.ui) {w.wdgmsg("rm");}
    }

    /*
     * Places a survey over tiles t: the Survey menu action and a selection sent to the map. The character
     * walks to its middle and the window opens. The window, or null when none came.
     */
    /*
     * place0, and when the game says the ground is already surveyed: the nearest survey flag (one an
     * earlier run left) is removed and the survey placed again, up to 3 times.
     */
    public static Window place(BotContext ctx, haven.Area t) {
	Coord2d mid = BotContext.tilecenter(t.ul.add(t.sz().div(2)));
	Set<Long> tried = new HashSet<>();
	for(int i = 0; i < 4; i++) {
	    long start = System.currentTimeMillis();
	    Window w = place0(ctx, t, start);
	    if((w != null) || !surveyed(ctx, start) || (i == 3))
		return(w);
	    Gob f = null;
	    for(Gob g : ctx.gobs(o -> GameFacts.s("obj.survobj").equals(BotContext.resname(o)) && !tried.contains(o.id))) {
		if((f == null) || (g.rc.dist(mid) < f.rc.dist(mid)))
		    f = g;
	    }
	    if((f == null) || (f.rc.dist(mid) > 2 * Sections.SIZE * MCache.tilesz.x))
		return(null);
	    tried.add(f.id);
	    ctx.note("Survey: the ground at %s is already surveyed; removing the survey at %s", t.ul, BotContext.tileof(f.rc));
	    Window ow = open(ctx, f);
	    if(ow != null)
		remove(ctx, ow);
	}
	return(null);
    }

    private static boolean surveyed(BotContext ctx, long since) {
	String m = ctx.gui.lastmsgtext;
	return((ctx.gui.lastmsgat > since) && (m != null) && m.startsWith(GameFacts.s("msg.surveyed")));
    }

    private static Window place0(BotContext ctx, haven.Area t, long start) {
	Window old = window(ctx);
	if(old != null) {
	    synchronized(ctx.ui) {old.wdgmsg("close");}
	    ctx.waitfor(() -> window(ctx) == null, 2000);
	}
	ctx.touch();
	synchronized(ctx.ui) {ctx.gui.wdgmsg("act", GameFacts.s("act.survey"), 0);}
	ctx.sleep(500);
	synchronized(ctx.ui) {ctx.gui.map.wdgmsg("sel", t.ul, t.br.sub(1, 1), 0);}
	if(!ctx.waitfor(() -> (window(ctx) != null) || surveyed(ctx, start), 20000) || (window(ctx) == null))
	    return(null);
	/* The new window sends its own flat target first: let it go before ours. */
	ctx.sleep(800);
	return(window(ctx));
    }

    /* Opens the window of the survey flag g with a right-click. */
    public static Window open(BotContext ctx, Gob g) {
	Window w = window(ctx);
	if(w != null)
	    return(w);
	ctx.closemenu();
	/* Soil left on the cursor would be used on the flag instead of opening it. */
	ctx.emptyhand(r -> (r != null) && r.equals(GameFacts.s("item.soil")));
	ctx.rclick(g);
	ctx.waitfor(() -> window(ctx) != null, 8000);
	return(window(ctx));
    }

    /* The survey flag nearest c, or null. */
    public static Gob flag(BotContext ctx, Coord2d c) {
	String res = GameFacts.s("obj.survobj");
	Gob best = null;
	for(Gob g : ctx.gobs(o -> res.equals(BotContext.resname(o)))) {
	    if((best == null) || (g.rc.dist(c) < best.rc.dist(c)))
		best = g;
	}
	return(best);
    }
}
