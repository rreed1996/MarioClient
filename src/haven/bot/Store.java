package haven.bot;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Plain-text files under ~/.haven-bot/ for routes, schedules, learned data. */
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
	if(Sync.synced(file)) {
	    synchronized(known) {
		known.computeIfAbsent(file, k -> new HashSet<>()).addAll(Sync.split(file, ret).keySet());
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
     * The records of each synced file this program has read or written. A
     * record in the file that it never saw came from another computer
     * while it was running (Sync now): the program's own copy doesn't have
     * it, so its next save must keep it rather than drop it (and the
     * shared setup must not take that as a deletion).
     */
    private static final Map<String, Set<String>> known = new HashMap<>();

    /** Writes atomically so a crash never leaves a half-written file; synced files also go to the shared setup (Sync). */
    public static void write(String file, List<String> lines) {
	if(Sync.synced(file)) {
	    LinkedHashMap<String, String> now = Sync.split(file, lines);
	    LinkedHashMap<String, String> was = Sync.split(file, rawread(file));
	    List<String> keep = new ArrayList<>(lines);
	    synchronized(known) {
		Set<String> kn = known.computeIfAbsent(file, k -> new HashSet<>());
		for(Map.Entry<String, String> e : was.entrySet()) {
		    if(!now.containsKey(e.getKey()) && !kn.contains(e.getKey()))
			keep.addAll(Arrays.asList(e.getValue().split("\n", -1)));
		}
		kn.addAll(now.keySet());
	    }
	    lines = keep;
	}
	rawwrite(file, lines);
	Sync.written(file, lines);
    }

    /** Writes without telling Sync (Sync itself, applying another computer's changes). */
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
