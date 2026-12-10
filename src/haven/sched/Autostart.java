package haven.sched;

import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/*
 * Starting the Scheduler at Windows sign-in (a starter file in the user's Startup folder),
 * and the lock that keeps a second Scheduler from running beside the first.
 */
public class Autostart {
    static final String FILE = "MarioClient Scheduler.cmd";

    static Path startup() {
	String ad = System.getenv("APPDATA");
	if(ad == null)
	    return(null);
	return(Paths.get(ad, "Microsoft", "Windows", "Start Menu", "Programs", "Startup"));
    }

    /* Setting "autostart", on unless set to "off". */
    public static boolean wanted(SchedData d) {
	return(!"off".equals(d.settings.getProperty("autostart", "on").trim()));
    }

    /* Writes or removes the starter file to match the setting. Null when done, else why not. */
    public static String apply(SchedData d) {
	return(pointto(d, Launcher.clientdir(d)));
    }

    /* As apply, for the Scheduler in the client folder client. */
    public static String pointto(SchedData d, Path client) {
	Path dir = startup();
	if((dir == null) || !Files.isDirectory(dir))
	    return("no Windows Startup folder found");
	Path f = dir.resolve(FILE);
	try {
	    if(!wanted(d)) {
		Files.deleteIfExists(f);
		return(null);
	    }
	    Path bat = client.toAbsolutePath().resolve("Scheduler.bat");
	    if(!Files.exists(bat))
		return(bat + " not found");
	    String text = "@echo off\r\ncall \"" + bat + "\" --minimized\r\n";
	    /* Rewritten only when it changed, so the folder follows a switch to another client. */
	    if(!Files.exists(f) || !text.equals(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)))
		Files.write(f, text.getBytes(StandardCharsets.UTF_8));
	    return(null);
	} catch(IOException e) {
	    return(e.getMessage());
	}
    }

    private static FileChannel lockch;
    private static FileLock lock;

    /*
     * Takes the one-Scheduler lock, waiting up to secs for a Scheduler that is closing
     * (a restart after an update). False if another one still holds it.
     */
    public static boolean lock(int secs) {
	try {
	    Files.createDirectories(SchedData.dir());
	    lockch = FileChannel.open(SchedData.dir().resolve("scheduler.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
	    for(int i = 0; i <= secs; i++) {
		try {
		    lock = lockch.tryLock();
		} catch(OverlappingFileLockException e) {
		    lock = null;
		}
		if(lock != null)
		    return(true);
		Thread.sleep(1000);
	    }
	    return(false);
	} catch(IOException | InterruptedException e) {
	    /* A lock that can't be made never stops the Scheduler. */
	    return(true);
	}
    }
}
