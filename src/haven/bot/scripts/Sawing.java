package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/* Sawing a log into boards with the saw worn: the board sawing job and clearing. */
public class Sawing {
    public static final Coord BOARD = Coord.of(1, 4);

    public static boolean issaw(String res) {
	String sh = Inv.shortname(res).toLowerCase();
	return(sh.contains(GameFacts.s("item.saw")) && !sh.contains("sawdust"));
    }

    public static boolean isboard(String nm) {
	return((nm != null) && nm.contains(GameFacts.s("item.board")));
    }

    public static String boardwood(String nm) {
	String b = GameFacts.s("item.board");
	int i = nm.indexOf(b);
	return((i < 0) ? Inv.shortname(nm) : nm.substring(i + b.length()));
    }

    /* Boards in the inventory that weren't in before. */
    public static int newboards(BotContext ctx, Set<WItem> before) {
	return(LogWork.newitems(ctx, before, Sawing::isboard));
    }

    /* Waits while the character saws log (LogWork.made). Returns how many boards arrived. */
    public static int sawn(BotContext ctx, Gob log, Set<WItem> before, int trip) {
	return(LogWork.made(ctx, log, before, trip, Sawing::isboard));
    }

    /*
     * Saws log g up where it lies, dropping the boards as the inventory fills. Returns the boards
     * made, or -1 when no saw could be worn or the log gave nothing three times.
     */
    public static int sawdrop(BotContext ctx, Gob g) {
	try(Timing.Span t = Timing.begin("sawing")) {
	    return(sawdrop0(ctx, g));
	}
    }

    private static int sawdrop0(BotContext ctx, Gob g) {
	String err = Tools.put(ctx, Sawing::issaw, "saw");
	if(err != null) {
	    ctx.log("Sawing: %s", err);
	    return(-1);
	}
	long id = g.id;
	int made = 0, fails = 0;
	while(fails < 3) {
	    ctx.check();
	    Gob log = ctx.ui.sess.glob.oc.getgob(id);
	    if(log == null)
		break;
	    if(ctx.freeslots(ctx.maininv()) < 4) {
		dropboards(ctx);
		if(ctx.fitcount(ctx.maininv(), BOARD) <= 0)
		    return((made > 0) ? made : -1);
	    }
	    if(!ctx.interact(log, GameFacts.s("menu.makeboards"))) {
		fails++;
		ctx.reset();
		ctx.sleep(1000);
		continue;
	    }
	    if(!ctx.workstarted(30000)) {
		ctx.log("Sawing: can't get to the %s at %s", Inv.shortname(BotContext.resname(log)), BotContext.tileof(log.rc));
		break;
	    }
	    int got = sawing(ctx, id);
	    if(got <= 0) {
		fails++;
		continue;
	    }
	    fails = 0;
	    made += got;
	}
	dropboards(ctx);
	return(((made == 0) && (fails >= 3)) ? -1 : made);
    }

    /*
     * Watches one "Make boards" pass, dropping each board as it comes in: dropping doesn't stop the
     * sawing (owner). Ends when the log is gone or nothing has happened for 5 s. Returns the boards made.
     */
    private static int sawing(BotContext ctx, long id) {
	/* Drinking doesn't stop this work: no step aside first. */
	/* Boards are dropped during a drink too. */
	try(Needs.Held h = Needs.inplace(() -> dropboards(ctx))) {
	    return(sawing0(ctx, id));
	}
    }

    private static int sawing0(BotContext ctx, long id) {
	long last = System.currentTimeMillis();
	int n = 0;
	/* Dropped once each: the drop takes a moment to show. */
	Set<WItem> sent = Collections.newSetFromMap(new IdentityHashMap<>());
	while(System.currentTimeMillis() - last < 15 * 60000L) {
	    ctx.check();
	    int c = 0;
	    for(WItem w : ctx.items(ctx.maininv())) {
		if(isboard(BotContext.itemname(w)) && sent.add(w)) {
		    ctx.drop(w);
		    c++;
		}
	    }
	    if(c > 0) {
		n += c;
		last = System.currentTimeMillis();
		ctx.sleep(150);
	    }
	    if(ctx.ui.sess.glob.oc.getgob(id) == null)
		break;
	    if(ctx.busy())
		last = Math.max(last, System.currentTimeMillis() - 3500);
	    else if(System.currentTimeMillis() - last > 5000)
		break;
	    ctx.sleep(200);
	}
	ctx.sleep(1500);
	dropboards(ctx);
	return(n);
    }

    /* Drops every carried board where the character stands. */
    public static void dropboards(BotContext ctx) {
	Set<String> names = new TreeSet<>();
	for(WItem w : ctx.items(ctx.maininv())) {
	    String nm = BotContext.itemname(w);
	    if(isboard(nm))
		names.add(nm);
	}
	for(String n : names)
	    Felling.dropall(ctx, n);
    }
}
