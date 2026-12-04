package haven;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import haven.bot.*;

/**
 * MarioClient: unattended runs started by the Scheduler (owner's scheduler
 * plan, part 2). Started with these Java properties:
 *   mario.autorun=1            turns it on
 *   mario.tokenfile=PATH       two lines, account name and login token (hex),
 *                              read and deleted at once, so the token is
 *                              never on the command line
 *   mario.char=NAME            character to play
 *   mario.job=JOB              what to run, e.g. scenario name=Pumpkins AREA=x
 *   mario.result=PATH          where to write how it went
 *   mario.maxmin=N             time limit in minutes (default 120)
 *   mario.record=0             proven bot: successful runs keep only their result line
 * It logs in with the token, picks the character, waits for the world to
 * load, runs the job, writes the result (first line "OK" or "FAILED: why",
 * then the bot log), logs out and closes the client. If it can't get into
 * the game or the job runs past the limit, it writes why and closes too.
 */
public class AutoRun {
    public static final boolean on = Utils.getprop("mario.autorun", null) != null;
    /* mario.record=0: a proven bot (owner): successful runs keep only their result line, no log or screenshot. */
    public static final boolean record = !"0".equals(Utils.getprop("mario.record", "1"));
    private static final String chr = Utils.getprop("mario.char", null);
    private static final String job = Utils.getprop("mario.job", null);
    private static final String result = Utils.getprop("mario.result", null);
    private static final int maxmin = Integer.parseInt(Utils.getprop("mario.maxmin", "120"));
    private static volatile boolean ingame = false, picked = false, done = false;
    private static volatile GameUI gui = null;

    /** At startup, after the command line is read. */
    public static void init() {
	if(!on)
	    return;
	String tf = Utils.getprop("mario.tokenfile", null);
	if(tf != null) {
	    try {
		List<String> l = Files.readAllLines(Paths.get(tf));
		Files.deleteIfExists(Paths.get(tf));
		if(l.size() >= 2) {
		    Bootstrap.authuser.set(l.get(0).trim());
		    Bootstrap.authtoken.set(Utils.hex.dec(l.get(1).trim()));
		}
	    } catch(IOException | RuntimeException e) {
		finish(false, "couldn't read the login token: " + e);
		return;
	    }
	}
	Thread wd = new HackThread(() -> {
		try {
		    long start = System.currentTimeMillis();
		    while(!done) {
			Thread.sleep(5000);
			long min = (System.currentTimeMillis() - start) / 60000;
			if(!ingame && (min >= 5)) {
			    finish(false, picked ? "the game didn't load after picking the character"
				   : "couldn't log in or pick the character (token expired? character name right?)");
			} else if(min >= maxmin) {
			    BotManager m = (gui == null) ? null : BotManager.get(gui);
			    if(m != null)
				m.stop();
			    finish(false, "took longer than the " + maxmin + " minute limit");
			}
		    }
		} catch(InterruptedException e) {
		}
	    }, "Auto-run watchdog");
	wd.setDaemon(true);
	wd.start();
    }

    /** From the character list: play the wanted character once it is listed. */
    public static void pickchar(Charlist cl) {
	if(on)
	    lastui = cl.ui;
	if(!on || picked || (chr == null))
	    return;
	synchronized(cl.chars) {
	    for(Charlist.Char c : cl.chars) {
		if(c.name.equalsIgnoreCase(chr)) {
		    picked = true;
		    cl.wdgmsg("play", c.name);
		    return;
		}
	    }
	}
    }

    /** From GameUI once it is in place: run the job when the world has loaded. */
    public static void ingame(GameUI g) {
	if(!on || ingame)
	    return;
	ingame = true;
	gui = g;
	lastui = g.ui;
	Thread t = new HackThread(() -> {
		try {
		    /* Wait for the character and the map around it. */
		    BotManager m = BotManager.get(g);
		    long end = System.currentTimeMillis() + 180000;
		    while(System.currentTimeMillis() < end) {
			try {
			    if((g.map != null) && (g.map.player() != null) && (m.lc.here() != null))
				break;
			} catch(Loading l) {
			}
			Thread.sleep(1000);
		    }
		    Thread.sleep(5000);
		    if(job == null) {
			finish(true, "logged in (no job given)");
			return;
		    }
		    m.log("Auto-run: " + job);
		    m.onjobend.add(ok -> finish(ok, ok ? "finished" : "the job failed or was stopped"));
		    if(!m.startjob(job))
			finish(false, "couldn't start the job: " + job);
		} catch(InterruptedException e) {
		}
	    }, "Auto-run");
	t.setDaemon(true);
	t.start();
    }

    /* The last UI seen (character list or game), for the failure screenshot. */
    private static volatile UI lastui = null;

    /**
     * A picture of the client as it is now, saved next to the result as
     * PNG (owner: on failure, keep the bot log and a screenshot). From the
     * game's own drawing when there is a UI to ask, else a screen grab of
     * the client window. Waits at most 8 seconds.
     */
    private static void screenshot() {
	if(result == null)
	    return;
	grab(lastui, Paths.get(result.replaceFirst("\\.txt$", "") + ".png"));
    }

    /** A picture of the client (the game's own drawing through ui, else a screen grab of its window) saved as PNG at png. Waits at most 8 seconds. */
    public static void grab(UI ui, Path png) {
	java.awt.image.BufferedImage[] got = {null};
	if(ui != null) {
	    Object lock = new Object();
	    try {
		ui.drawafter(g -> g.getimage(Coord.z, g.sz(), img -> {
			    synchronized(lock) {
				got[0] = img;
				lock.notifyAll();
			    }
			}));
		synchronized(lock) {
		    long end = System.currentTimeMillis() + 8000;
		    while((got[0] == null) && (System.currentTimeMillis() < end))
			lock.wait(500);
		}
	    } catch(Exception e) {
	    }
	}
	try {
	    if(got[0] == null) {
		for(java.awt.Frame f : java.awt.Frame.getFrames()) {
		    if(f.isVisible() && (f.getWidth() > 50)) {
			got[0] = new java.awt.Robot().createScreenCapture(f.getBounds());
			break;
		    }
		}
	    }
	    if(got[0] != null)
		javax.imageio.ImageIO.write(got[0], "png", png.toFile());
	} catch(Exception e) {
	}
    }

    /** Writes the result, logs out and closes the client. */
    public static synchronized void finish(boolean ok, String why) {
	if(done)
	    return;
	done = true;
	/* Every recorded run gets a screenshot (owner: runs are reviewed afterwards); failures always. */
	if(!ok || record)
	    screenshot();
	try {
	    if(result != null) {
		StringBuilder sb = new StringBuilder();
		sb.append(ok ? "OK: " : "FAILED: ").append(why).append('\n');
		if((gui != null) && (!ok || record)) {
		    try {
			sb.append(BotManager.get(gui).recentlog());
		    } catch(RuntimeException e) {
		    }
		}
		Files.write(Paths.get(result), sb.toString().getBytes("UTF-8"));
	    }
	} catch(IOException e) {
	}
	new HackThread(() -> {
		try {
		    if(gui != null) {
			synchronized(gui.ui) {gui.act("lo");}
			Thread.sleep(4000);
		    }
		} catch(Throwable e) {
		}
		System.exit(ok ? 0 : 2);
	    }, "Auto-run exit").start();
    }
}
