package haven.bot;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/* The world each character is in, as the character list says it. charworlds.txt: user TAB character TAB world. */
public class CharWorlds {
    static final String FILE = "charworlds.txt";

    private static List<String> read() {
	try {
	    return(Files.readAllLines(Store.dir().resolve(FILE), StandardCharsets.UTF_8));
	} catch(Exception e) {
	    return(new ArrayList<>());
	}
    }

    /* From the character list (Charlist). */
    public static synchronized void saw(String user, String chr, String world) {
	if((world == null) || world.trim().isEmpty())
	    return;
	String key = user + "\t" + chr + "\t", ln = key + world.trim();
	List<String> l = read();
	if(l.contains(ln))
	    return;
	l.removeIf(o -> o.startsWith(key));
	l.add(ln);
	try {
	    Path f = Store.dir().resolve(FILE), tmp = Store.dir().resolve(FILE + "." + ProcessHandle.current().pid() + ".tmp");
	    Files.write(tmp, l, StandardCharsets.UTF_8);
	    Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
	} catch(Exception e) {
	}
    }

    /* A character's world as the game says it, "" if not seen yet. */
    public static String of(String user, String chr) {
	for(String ln : read()) {
	    String[] p = ln.split("\t", -1);
	    if((p.length >= 3) && p[0].equalsIgnoreCase(user) && p[1].equalsIgnoreCase(chr))
		return(p[2]);
	}
	return("");
    }
}
