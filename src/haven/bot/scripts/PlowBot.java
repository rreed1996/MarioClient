package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * plow area=NAME times=N
 *
 * Hand-plows a saved area over and over (the game's Hand plow action, then
 * the area), e.g. to use up stamina when testing drinking (owner). times=0
 * (default) repeats until stopped. The drinking watcher (Needs) still
 * pauses it to drink when stamina gets low.
 */
public class PlowBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	String name = arg(args, "area", "");
	if(name.isEmpty())
	    throw(new IllegalArgumentException("Give the area to plow: plow area=NAME"));
	int times = Integer.parseInt(arg(args, "times", "0"));
	Area a = ctx.zone(name);
	for(int i = 1; (times <= 0) || (i <= times); i++) {
	    ctx.check();
	    double s0 = ctx.stamina();
	    if(!ctx.menuact(GameFacts.s("act.handplow"))) {
		ctx.log("Plow: there is no Hand plow action in your menu");
		return;
	    }
	    if(!ctx.selectarea(a)) {
		ctx.log("Plow: the game didn't ask for an area after Hand plow");
		return;
	    }
	    ctx.note("Plowing %s, pass %d (stamina %d%%)", name, i, Math.round(s0 * 100));
	    /* Plowing goes tile by tile; it's over when the character has been
	     * idle for a few seconds. */
	    ctx.sleep(1500);
	    ctx.waitquiet(3000, 30 * 60 * 1000);
	    double s1 = ctx.stamina();
	    ctx.log("Plow: pass %d over %s done, stamina %d%% -> %d%%", i, name, Math.round(s0 * 100), Math.round(s1 * 100));
	}
    }
}
