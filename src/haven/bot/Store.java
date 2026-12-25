package haven.bot;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/* Text files under ~/.haven-bot/. */
public class Store {
    public static Path dir() {
	Path d = Paths.get(System.getProperty("user.home"), ".haven-bot");
	try {
	    Files.createDirectories(d);
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
	return(d);
    }

    public static String safe(String name) {
	return(name.replaceAll("[^A-Za-z0-9_.-]", "_"));
    }

    public static List<String> read(String file) {
	List<String> ret = rawread(file);
	if(Sync.synced(file) || Sync.learned(file)) {
	    synchronized(known) {
		Map<String, String> kn = known.computeIfAbsent(file, k -> new HashMap<>());
		if(Sync.learned(file))
		    kn.clear();
		kn.putAll(Sync.split(file, ret));
	    }
	}
	return(ret);
    }

    static List<String> rawread(String file) {
	Path p = dir().resolve(file);
	if(!Files.exists(p))
	    return(new ArrayList<>());
	try {
	    return(new ArrayList<>(Files.readAllLines(p, StandardCharsets.UTF_8)));
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
    }

    /*
     * Records of each synced or learned file as this process last saw them. A record it never saw
     * was added by another program and must survive the next save. A learned one it still has as it
     * was, but the file no longer, was deleted or changed by another program: the file's is kept.
     */
    private static final Map<String, Map<String, String>> known = new HashMap<>();

    /* Atomic write. Synced files are also passed to Sync. */
    public static void write(String file, List<String> lines) {
	boolean learned = Sync.learned(file);
	if(Sync.synced(file) || learned) {
	    LinkedHashMap<String, String> now = Sync.split(file, lines);
	    Map<String, String> mine = new HashMap<>(now);
	    LinkedHashMap<String, String> was = Sync.split(file, rawread(file));
	    List<String> keep = new ArrayList<>(lines);
	    synchronized(known) {
		Map<String, String> kn = known.computeIfAbsent(file, k -> new HashMap<>());
		if(learned && !was.isEmpty()) {
		    now.entrySet().removeIf(e -> !was.containsKey(e.getKey()) && e.getValue().equals(kn.get(e.getKey())));
		    now.replaceAll((k, v) -> (was.containsKey(k) && v.equals(kn.get(k))) ? was.get(k) : v);
		    keep = Sync.join(now);
		}
		for(Map.Entry<String, String> e : was.entrySet()) {
		    if(!now.containsKey(e.getKey()) && !kn.containsKey(e.getKey()))
			keep.addAll(Arrays.asList(e.getValue().split("\n", -1)));
		}
		if(learned)
		    kn.clear();
		kn.putAll(mine);
	    }
	    lines = keep;
	}
	rawwrite(file, lines);
	Sync.written(file, lines);
    }

    /* Writes without telling Sync (Sync itself, applying another computer's changes). */
    static void rawwrite(String file, List<String> lines) {
	Path p = dir().resolve(file);
	Path tmp = dir().resolve(file + ".tmp");
	try {
	    Files.write(tmp, lines, StandardCharsets.UTF_8);
	    Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
    }
}
