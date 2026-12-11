package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * forage network=NAME [via=A;B]
 * Visits every waypoint of a network. Gathers nothing yet: a test of the danger watch (Danger). Waypoints
 * animals keep it from are passed over for this run; none left to reach, it backs off. It ends at home.
 */
public class ForageBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	String net = rest(args, "network").trim();
	if(net.isEmpty() || !ctx.graph.networks().contains(net))
	    throw(new IllegalArgumentException("network= must name a route network (Waypoints window)"));
	if(!ctx.graph.dangerous(net))
	    ctx.log("Forage: %s is not flagged for dangerous animals; they are not watched for there", net);
	Danger.Watch w = ctx.watch;
	if(w != null)
	    w.skip = true;
	int total = ctx.graph.nodes(net).size();
	int[] visited = {0};
	Set<Integer> blocked = new LinkedHashSet<>();
	String end = "";
	try {
	    if(!net.equals(Networks.here(ctx, 10 * MCache.tilesz.x)))
		Networks.go(ctx, net, rest(args, "via"));
	    ctx.nets.clear();
	    ctx.nets.add(net);
	    Networks.patrol(ctx, net, n -> visited[0]++, blocked);
	    if(!blocked.isEmpty()) {
		ctx.log("Forage: no waypoint left to reach; backing off and travelling home");
		Danger.backoff(ctx);
		end = " Went home: the rest were blocked by animals.";
	    } else {
		ctx.log("Forage: every waypoint tried; travelling home");
		Danger.backoff(ctx);
	    }
	} catch(Danger.Cancelled e) {
	    end = " " + e.getMessage();
	    throw(e);
	} finally {
	    int pct = (total == 0) ? 0 : (int)Math.round(100.0 * visited[0] / total);
	    String sum = String.format("Forage %s: %d of %d waypoints visited (%d%%), %d blocked by animals. Dangerous animals spotted: %s.%s",
				       net, visited[0], total, pct, blocked.size(), (w == null) ? "0" : w.tally(), end);
	    ctx.log("%s", sum);
	    Notify.post("forage", "🍄 **Forage " + net + "**",
			String.format("%d of %d waypoints visited (%d%%)", visited[0], total, pct),
			blocked.isEmpty() ? "" : (blocked.size() + " blocked by animals"),
			"Dangerous animals spotted: " + ((w == null) ? "0" : w.tally()),
			end.trim());
	}
    }
}
