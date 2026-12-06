package haven.bot;

import haven.*;
import java.util.*;

/*
 * The milk kept in the Milk source area (barrels and cisterns), read from
 * their windows. Each reading goes to hist-milk.txt (time, litres in all,
 * containers, details) for !milk and the milk chart. Order runs get a
 * setpoint (mario.milkmin): below it they don't start, and stop after a
 * refill.
 */
public class Milk {
    public static final String HIST = "hist-milk.txt";
    /* Litres order runs need in the Milk source (0: no check). */
    public static final int min = parse(Utils.getprop("mario.milkmin", "0"));
    /* The last reading was below the setpoint. */
    public static volatile boolean low = false;

    private static int parse(String s) {
	try {
	    return(Math.max(0, Integer.parseInt(s.trim())));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    public static class Src {
	public final Gob g;
	public final boolean cistern;
	public final double l;
	/* Which milk (Milk, Cowsmilk, Sheepsmilk, Goatsmilk...), from the window text; "" if not shown. */
	public final String kind;
	Src(Gob g, boolean cistern, double l, String kind) {this.g = g; this.cistern = cistern; this.l = l; this.kind = kind;}
	public String toString() {return(String.format("%s %.0f l%s", cistern ? "cistern" : "barrel", l, kind.isEmpty() ? "" : (" " + kind)));}
    }

    /* Walks to the nearest Milk source and reads every barrel and cistern of milk there; null if there is none. */
    public static List<Src> read(BotContext ctx) {
	Areas.Area src = Needs.milksource(ctx);
	if(src == null)
	    return(null);
	Area tiles = ctx.arrive(src);
	List<Src> ret = new ArrayList<>();
	for(Gob b : Barrels.inarea(ctx, tiles)) {
	    ctx.check();
	    if(!Barrels.filled(b) || !Needs.ismilk(Barrels.contents(b)))
		continue;
	    Window w = Swill.openwnd(ctx, b, GameFacts.s("win.barrel"));
	    if(w == null) {
		ctx.log("Milk: the barrel at %s didn't open; not counted", b.rc);
		continue;
	    }
	    List<String> btx = ctx.texts(w);
	    double l = Swill.readcistern(btx)[0];
	    ret.add(new Src(b, false, l, kind(btx)));
	    ctx.closewindow(w);
	    ctx.sleep(300);
	}
	for(Gob c : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(Swill.CISTERN)))) {
	    ctx.check();
	    Window w = Swill.openwnd(ctx, c, Swill.CISTERNWND);
	    if(w == null) {
		ctx.log("Milk: the cistern at %s didn't open; not counted", c.rc);
		continue;
	    }
	    List<String> tx = ctx.texts(w);
	    boolean milk = false;
	    for(String t : tx)
		milk |= Needs.ismilk(t);
	    if(milk)
		ret.add(new Src(c, true, Swill.readcistern(tx)[0], kind(tx)));
	    ctx.closewindow(w);
	    ctx.sleep(300);
	}
	double total = total(ret);
	List<String> d = new ArrayList<>();
	for(Src s : ret)
	    d.add(s.toString());
	History.add(HIST, History.num(total), Integer.toString(ret.size()), src.name, String.join("; ", d));
	ctx.log("Milk: %s holds %.0f l (%s)", src.name, total, d.isEmpty() ? "no milk" : String.join(", ", d));
	boolean was = low;
	low = (min > 0) && (total < min);
	if(low && !was)
	    Notify.alert("milklow", "Milk source %s holds %.0f l, below the %d l orders need: orders wait until it is topped up", src.name, total, min);
	return(ret);
    }

    /* The kind of milk a window names ("300 l of Cowsmilk" -> Cowsmilk), "" if none. */
    static String kind(List<String> tx) {
	for(String t : tx) {
	    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\bof\\s+(\\S*milk\\S*)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(t);
	    if(m.find())
		return(m.group(1));
	}
	return("");
    }

    public static double total(List<Src> s) {
	double t = 0;
	for(Src x : s)
	    t += Math.max(0, x.l);
	return(t);
    }

    /*
     * Order runs with a setpoint: reads the milk first. Null if the run may go
     * on, else why not (milk below the setpoint, or nowhere to read it).
     */
    public static String ordercheck(BotContext ctx) {
	if(AutoRun.order.isEmpty() || (min <= 0))
	    return(null);
	ctx.note("Checking the milk before the order");
	List<Src> s;
	try {
	    s = read(ctx);
	} catch(RuntimeException e) {
	    if(e instanceof BotContext.Stopped)
		throw(e);
	    Areas.Area src = Needs.milksource(ctx);
	    return("couldn't get to the Milk source " + ((src == null) ? "" : src.name) + " to check the milk (" + e.getMessage()
		   + "); record a route there with Record routes in the bot menu");
	}
	if(s == null)
	    return("no area has the Milk source role, so the milk can't be checked (orders need " + min + " l)");
	double t = total(s);
	if(t < min)
	    return(String.format("milk is low: %.0f l, orders need %d l", t, min));
	return(null);
    }
}
