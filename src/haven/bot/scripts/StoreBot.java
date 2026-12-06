package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;
import static haven.bot.scripts.Storing.*;

/*
 * store storage=ZONE items=a,b keep=x,y containers=chest,crate
 * Moves inventory items into containers in a zone.
 */
public class StoreBot extends Bot {

    public void run(BotContext ctx, Map<String, String> args) {
	String zone = arg(args, "storage", "storage");
	String[] items = split(arg(args, "items", ""));
	String[] keep = args.containsKey("keep") ? split(args.get("keep")) : DEFKEEP;
	String[] conts = args.containsKey("containers") ? split(args.get("containers")) : DEFCONTAINERS;
	int left = deposit(ctx, zone, filter(items, keep), conts);
	if(left > 0)
	    ctx.log("%d items could not be stored (containers full?)", left);
    }

}
