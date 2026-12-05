package haven.bot;

import java.util.*;

/*
 * A bot script. run() is called on its own thread with the job's key=value
 * args. Stopping interrupts the thread; any other exception fails the step.
 */
public abstract class Bot {
    public abstract void run(BotContext ctx, Map<String, String> args) throws Exception;

    public static String arg(Map<String, String> args, String key, String def) {
	String v = args.get(key);
	return(((v == null) || v.isEmpty()) ? def : v);
    }
}
