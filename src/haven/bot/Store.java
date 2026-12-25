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
		known.put(file, Sync.split(file, ret));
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
     * Each synced or learned file's records as this process last read or saved them. A record it saves
     * unchanged since then is no change of its own: if the file holds another value by now, or no
     * longer has the record, that came from another program or computer and is kept.
     */
    private static final Map<String, Map<String, String>> known = new HashMap<>();

    /* Atomic write. Synced files are also passed to Sync. */
    public static void write(String file, List<String> lines) {
	if(!Sync.synced(file) && !Sync.learned(file)) {
	    rawwrite(file, lines);
	    return;
	}
	/* Not while Sync merges the same files. */
	synchronized(Sync.class) {
	    lines = merged(file, lines);
	    rawwrite(file, lines);
	    Sync.written(file, lines);
	}
    }

    /* The lines to save: the caller's, with what others changed in the file since it was read. */
    private static List<String> merged(String file, List<String> lines) {
	LinkedHashMap<String, String> now = Sync.split(file, lines);
	List<String> raw = rawread(file);
	/* An empty, missing or damaged file (a power loss) says nothing about what others removed. */
	boolean whole = !raw.isEmpty();
	for(String ln : raw)
	    whole &= (ln.indexOf('\0') < 0);
	raw.removeIf(ln -> ln.indexOf('\0') >= 0);
	LinkedHashMap<String, String> disk = Sync.split(file, raw);
	Map<String, String> kn;
	synchronized(known) {
	    kn = known.getOrDefault(file, Collections.emptyMap());
	    /* What the caller holds, not what is saved: it may still hold the old values next time. */
	    known.put(file, now);
	}
	LinkedHashMap<String, String> out = new LinkedHashMap<>(now);
	boolean changed = false;
	for(Map.Entry<String, String> e : now.entrySet()) {
	    String k = e.getKey(), d = disk.get(k);
	    if(!e.getValue().equals(kn.get(k)) || e.getValue().equals(d))
		continue;
	    if(d != null) {
		out.put(k, d);
		changed = true;
	    } else if(whole) {
		out.remove(k);
		changed = true;
	    }
	}
	/* Added by others: never seen here. */
	for(Map.Entry<String, String> e : disk.entrySet()) {
	    if(!now.containsKey(e.getKey()) && !kn.containsKey(e.getKey())) {
		out.put(e.getKey(), e.getValue());
		changed = true;
	    }
	}
	return(changed ? Sync.join(out) : lines);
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
