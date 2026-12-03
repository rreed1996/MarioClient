package haven.bot;

import java.util.*;

/**
 * Bots put on hotbar slots (owner: drag bots onto the belt). The game's
 * server only keeps its own actions in belt slots, so these are kept by the
 * client, per character, in ~/.haven-bot/beltbots-CHR.txt:
 *   slot<TAB>bot bar entry id
 * A slot the server fills with something of its own drops its bot.
 */
public class BeltBots {
    private static String file(String chr) {
	return("beltbots-" + chr.replaceAll("[^A-Za-z0-9_-]", "_") + ".txt");
    }

    public static Map<Integer, String> load(String chr) {
	Map<Integer, String> ret = new TreeMap<>();
	for(String ln : Store.read(file(chr))) {
	    String[] p = ln.split("\t");
	    if(p.length < 2)
		continue;
	    try {
		ret.put(Integer.parseInt(p[0]), p[1]);
	    } catch(NumberFormatException e) {
	    }
	}
	return(ret);
    }

    public static void save(String chr, Map<Integer, String> slots) {
	List<String> out = new ArrayList<>();
	for(Map.Entry<Integer, String> e : new TreeMap<>(slots).entrySet())
	    out.add(e.getKey() + "\t" + e.getValue());
	Store.write(file(chr), out);
    }
}
