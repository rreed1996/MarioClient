package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * sortq item=NAME keep=N storage=ZONE
 *
 * Quality selection: keeps the N highest-quality items matching NAME in
 * the main inventory and stores the rest in the storage zone. Used to
 * keep only your best seeds/inputs so every cycle starts from the best
 * you have, which is how quality is raised over time.
 */
public class SortQualityBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	String item = arg(args, "item", null);
	if(item == null)
	    throw(new IllegalArgumentException("sortq needs item=NAME"));
	int keep = Math.max(0, Integer.parseInt(arg(args, "keep", "1")));
	String zone = arg(args, "storage", "storage");
	List<WItem> all = ctx.items(ctx.maininv(), item);
	all.sort(Comparator.comparingDouble(BotContext::q).reversed());
	if(all.size() <= keep) {
	    ctx.log("Only %d %s; nothing to sort", all.size(), item);
	    return;
	}
	Set<WItem> worse = new HashSet<>(all.subList(keep, all.size()));
	if(keep > 0)
	    ctx.log("Keeping %d %s (q >= %.1f), storing %d", keep, item, BotContext.q(all.get(keep - 1)), worse.size());
	int left = StoreBot.deposit(ctx, zone, worse::contains, StoreBot.DEFCONTAINERS);
	if(left > 0)
	    ctx.log("%d items could not be stored", left);
    }
}
