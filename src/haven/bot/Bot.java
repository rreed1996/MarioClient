package haven.bot;

import java.util.*;

/**
 * A bot script. Subclasses implement run() using the BotContext API.
 * run() is called on its own thread and should return when its work is
 * done. args are the key=value words after the bot's name in a job, e.g.
 * "harvest field=carrots storage=cellar". Stopping interrupts the thread,
 * which makes every BotContext wait throw BotContext.Stopped. Throwing any
 * other exception marks the step as failed.
 */
public abstract class Bot {
    public abstract void run(BotContext ctx, Map<String, String> args) throws Exception;

    public static String arg(Map<String, String> args, String key, String def) {
	String v = args.get(key);
	return(((v == null) || v.isEmpty()) ? def : v);
    }
}
