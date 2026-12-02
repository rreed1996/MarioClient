package haven.bot.scripts;

import haven.bot.*;
import java.util.*;

/**
 * goto to=NAME   travel to a saved place or area (names may contain spaces)
 * goto area=ID   travel to a saved area by its ID
 */
public class GotoBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	if(args.containsKey("area")) {
	    Areas.Area a = ctx.areas.get(Integer.parseInt(args.get("area")));
	    if(a == null)
		throw(new IllegalArgumentException("No such area"));
	    ctx.arrive(a);
	    return;
	}
	String to = arg(args, "to", null);
	if(to == null)
	    throw(new IllegalArgumentException("goto needs to=NAME"));
	/* Words after to=... without '=' are the rest of a name with spaces. */
	StringBuilder name = new StringBuilder(to);
	boolean after = false;
	for(Map.Entry<String, String> e : args.entrySet()) {
	    if(e.getKey().equals("to")) {after = true; continue;}
	    if(after && e.getValue().isEmpty())
		name.append(' ').append(e.getKey());
	}
	if(!ctx.go(name.toString()))
	    throw(new IllegalStateException("Could not reach " + name));
    }
}
