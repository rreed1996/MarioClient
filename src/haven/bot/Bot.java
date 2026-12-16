package haven.bot;

import java.util.*;

/*
 * A bot script. run() is called on its own thread with the job's key=value
 * args. Stopping interrupts the thread; any other exception fails the step.
 */
public abstract class Bot {
    public abstract void run(BotContext ctx, Map<String, String> args) throws Exception;

    /* The value of key with the words after it that carry no '=' (a name with spaces typed unquoted). */
    public static String rest(Map<String, String> args, String key) {
	if(!args.containsKey(key))
	    return("");
	StringBuilder sb = new StringBuilder(args.get(key));
	boolean after = false;
	for(Map.Entry<String, String> e : args.entrySet()) {
	    if(e.getKey().equals(key)) {after = true; continue;}
	    if(!after)
		continue;
	    if(!e.getValue().isEmpty())
		break;
	    sb.append(' ').append(e.getKey());
	}
	return(sb.toString());
    }

    public static String arg(Map<String, String> args, String key, String def) {
	String v = args.get(key);
	return(((v == null) || v.isEmpty()) ? def : v);
    }
}
