package haven.bot;

import java.nio.file.*;
import java.util.*;

/*
 * Bots still being built. They exist only where the file unfinished-bots.on sits in the client
 * folder (above bin/) or the working folder. The file is never committed.
 */
public class Unfinished {
    public static final String MARKER = "unfinished-bots.on";
    /* Whole bots, by job name. */
    static final Set<String> BOTS = new HashSet<>(Arrays.asList("tidy"));
    /* Herd kinds, and their bot menu entries (kind, kindadd, kindmilk...). */
    static final Set<String> KINDS = new HashSet<>(Arrays.asList("cattle", "pig", "horse"));

    private static Boolean on = null;

    public static synchronized boolean on() {
	if(on == null) {
	    boolean f = Files.exists(Paths.get(MARKER));
	    try {
		Path jar = Paths.get(Unfinished.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		Path dir = jar.getParent();
		f |= (dir != null) && ((dir.getParent() != null && Files.exists(dir.getParent().resolve(MARKER))) || Files.exists(dir.resolve(MARKER)));
	    } catch(Exception e) {
	    }
	    on = f;
	}
	return(on);
    }

    /* Is this job step hidden here? */
    public static boolean hidden(String bot, Map<String, String> args) {
	if(on())
	    return(false);
	if(BOTS.contains(bot))
	    return(true);
	return(bot.equals("herd") && (args != null) && KINDS.contains(args.getOrDefault("kind", "")));
    }

    /* Is this bot menu entry hidden here? */
    public static boolean hiddenentry(String id) {
	if(on())
	    return(false);
	if(BOTS.contains(id))
	    return(true);
	for(String k : KINDS) {
	    if(id.startsWith(k))
		return(true);
	}
	return(false);
    }

    /* Herd kinds offered in forms. */
    public static String[] kinds(String... all) {
	if(on())
	    return(all);
	List<String> ret = new ArrayList<>();
	for(String k : all) {
	    if(!KINDS.contains(k))
		ret.add(k);
	}
	return(ret.toArray(new String[0]));
    }
}
