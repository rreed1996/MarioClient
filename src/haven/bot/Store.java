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
	Path p = dir().resolve(file);
	if(!Files.exists(p))
	    return(new ArrayList<>());
	try {
	    return(new ArrayList<>(Files.readAllLines(p, StandardCharsets.UTF_8)));
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
    }

    /** Writes atomically so a crash never leaves a half-written file; synced files also go to the shared setup (Sync). */
    public static void write(String file, List<String> lines) {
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
