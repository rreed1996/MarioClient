package haven.bot.scripts;

import haven.bot.*;
import java.util.*;

/*
 * goto to=NAME   place or area by name
 * goto area=ID   area by id
 * goto network=NAME [via=A;B;C]   onto another route network: the client's chain, or via= by hand
 */
public class GotoBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	/* Words after network=... without '=' are the rest of a name with spaces, as for to=. */
	String net = rest(args, "network").trim();
	/* Only the networks on the way given: the last one is where to go. */
	if(net.isEmpty() && !rest(args, "via").trim().isEmpty()) {
	    String[] v = rest(args, "via").split(";");
	    net = v[v.length - 1].trim();
	}
	if(!net.isEmpty()) {
	    Networks.go(ctx, net, rest(args, "via"));
	    return;
	}
	if(args.containsKey("area")) {
	    Areas.Area a = ctx.areas.get(Integer.parseInt(args.get("area")));
	    if(a == null)
		throw(new IllegalArgumentException("No such area"));
	    ctx.arrive(a);
	    return;
	}
	String to = arg(args, "to", null);
	if(to == null)
	    throw(new IllegalArgumentException("goto needs to=NAME or network=NAME"));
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
