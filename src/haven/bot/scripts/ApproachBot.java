package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/*
 * approach id=GOB opt=OPTION
 * Test for the herd approach: reaches the animal the way the herd bots do (staying inside the pen
 * it stands in, if any) and picks the option on it, Inspect by default. Started by ApproachTest.
 */
public class ApproachBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	long id;
	try {
	    id = Long.parseLong(arg(args, "id", ""));
	} catch(NumberFormatException e) {
	    throw(new IllegalArgumentException("id= must be the object's number"));
	}
	String opt = arg(args, "opt", GameFacts.s("menu.inspect"));
	Gob g = Animals.byid(ctx, id);
	if(g == null)
	    throw(new IllegalStateException("The animal is no longer in sight"));
	/* The pen it stands in: approach spots stay inside it. */
	Areas.Area pen = null;
	Coord tc = g.rc.floor(MCache.tilesz);
	for(Areas.Area a : ctx.areas.all()) {
	    for(String k : HerdBot.KINDS) {
		haven.Area t = a.has(k + "pen", null) ? a.tiles(ctx.lc) : null;
		if((t != null) && t.contains(tc))
		    pen = a;
	    }
	}
	Animals.Herd h = new Animals.Herd(ctx, "test", pen);
	Set<Window> before = Animals.namewnds(ctx);
	BooleanSupplier started = opt.equals(GameFacts.s("menu.inspect")) ? () -> Animals.newwnd(ctx, before) != null
	    : () -> (ctx.gui.prog != null);
	long t0 = System.currentTimeMillis();
	int r = Animals.act(ctx, h, id, opt, started, 5000);
	String how = (r == Animals.STARTED) ? "started" : (r == Animals.GONE) ? "the animal went out of sight"
	    : (r == Animals.NOOPTION) ? "no such option" : "gave up after 2 minutes";
	ctx.log("Approach test: %s %s after %.1f s (pen: %s)", opt, how, (System.currentTimeMillis() - t0) / 1000.0,
		(pen == null) ? "none" : pen.name);
    }
}
