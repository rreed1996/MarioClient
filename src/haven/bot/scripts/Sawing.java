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
	int n = 0;
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(!before.contains(w) && isboard(BotContext.itemname(w)))
		n++;
	}
	return(n);
    }

    /*
     * Waits while the character saws log; stops it once trip boards have come, or when the log is
     * gone or nothing has come for a while. Returns how many boards arrived.
     */
    public static int sawn(BotContext ctx, Gob log, Set<WItem> before, int trip) {
	long start = System.currentTimeMillis(), last = start;
	int n = 0;
	while(System.currentTimeMillis() - start < 15 * 60000L) {
	    ctx.check();
	    int c = newboards(ctx, before);
	    if(c != n) {
		n = c;
		last = System.currentTimeMillis();
	    }
	    if(n >= trip) {
		ctx.stopaction();
		break;
	    }
	    if(ctx.gobs(g -> g.id == log.id).isEmpty())
		break;
	    /* Nothing for a while and not walking or working: done or refused. */
	    if((System.currentTimeMillis() - last > 5000) && !ctx.busy())
		break;
	    ctx.sleep(200);
	}
	/* A board still on its way when the sawing stopped. */
	ctx.sleep(1500);
	return(newboards(ctx, before));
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
	String err = EquipSets.wear(ctx, Sawing::issaw, "saw");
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
	    int room = ctx.fitcount(ctx.maininv(), BOARD) - 1;
	    if(room <= 0) {
		dropboards(ctx);
		room = ctx.fitcount(ctx.maininv(), BOARD) - 1;
		if(room <= 0)
		    return((made > 0) ? made : -1);
	    }
	    Set<WItem> before = Collections.newSetFromMap(new IdentityHashMap<>());
	    before.addAll(ctx.items(ctx.maininv()));
	    if(!ctx.interact(log, GameFacts.s("menu.makeboards"))) {
		fails++;
		ctx.reset();
		ctx.sleep(1000);
		continue;
	    }
	    int got = sawn(ctx, log, before, room);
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
