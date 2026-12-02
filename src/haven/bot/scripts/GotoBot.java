package haven.bot.scripts;

import haven.bot.*;
import java.util.*;

/** goto to=NAME : travel to a saved place or zone using the route graph. */
public class GotoBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	String to = arg(args, "to", null);
	if(to == null)
	    throw(new IllegalArgumentException("goto needs to=NAME"));
	if(!ctx.go(to))
	    throw(new IllegalStateException("Could not reach " + to));
    }
}
