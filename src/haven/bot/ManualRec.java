package haven.bot;

import haven.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/*
 * Pictures of Robert playing by hand, while Tools > Record my actions is on
 * (outside scheduled runs, which record themselves): a still each time an
 * action is logged and every 2 s, stamped with the newest action and log
 * line, into the client folder's run-reviews\manual-...\. Stopping the
 * recording lays them out as numbered review sheets (sched.Review) next to
 * log.txt, the whole bot log of the session, so Claude can see what was
 * done and not only read it.
 */
public class ManualRec {
    public static final double EVERY = 2.0;
    public static final int MAXSTILLS = 5000;
    private static Path dir = null;
    private static Writer log = null;
    private static volatile String act = "", lastln = null;
    private static volatile long seq = 0;
    private static volatile boolean going = false;
    private static Thread thread = null;
    private static long start;

    /* The client folder (the one holding bin\hafen.jar). */
    public static Path clientdir() {
	try {
	    Path jar = Paths.get(ManualRec.class.getProtectionDomain().getCodeSource().getLocation().toURI());
	    Path bin = Files.isDirectory(jar) ? jar : jar.getParent();
	    return(bin.getParent());
	} catch(Exception e) {
	    return(Paths.get(".").toAbsolutePath());
	}
    }

    public static synchronized void start(BotManager m) {
	stopthread();
	start = System.currentTimeMillis();
	dir = clientdir().resolve("run-reviews").resolve(new java.text.SimpleDateFormat("'manual-'yyyyMMdd-HHmmss").format(new Date(start)));
	Path fr = dir.resolve("frames");
	try {
	    Files.createDirectories(fr);
	    log = Files.newBufferedWriter(dir.resolve("log.txt"), StandardCharsets.UTF_8);
	} catch(IOException e) {
	    dir = null;
	    return;
	}
	act = "started recording";
	going = true;
	Thread t = thread = new HackThread(() -> {
		long n = 0, seen = -1, last = 0;
		try(Writer index = Files.newBufferedWriter(fr.resolve("index.txt"), StandardCharsets.UTF_8)) {
		    while(going && (n < MAXSTILLS)) {
			Thread.sleep(250);
			long now = System.currentTimeMillis();
			long s = seq;
			/* Give the game a moment to show what the action did. */
			boolean acted = (s != seen) && (now - last >= 400);
			if(!acted && (now - last < EVERY * 1000))
			    continue;
			seen = s;
			last = now;
			GameUI gui = m.gui;
			java.awt.image.BufferedImage img = AutoRun.image((gui == null) ? null : gui.ui, 3000);
			if(img == null)
			    continue;
			String a = act, l = lastln;
			img = AutoRun.stamp(img, now - start, a, l);
			String name = String.format("f%05d.jpg", n++);
			javax.imageio.ImageIO.write(img, "jpg", fr.resolve(name).toFile());
			index.write(name + "\t" + (now - start) + "\t" + now + "\t" + clean(a) + "\t" + clean(l) + "\n");
			index.flush();
		    }
		} catch(InterruptedException e) {
		} catch(Exception e) {
		    e.printStackTrace();
		}
	    }, "Manual recording");
	t.setDaemon(true);
	t.start();
    }

    private static String clean(String s) {return((s == null) ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));}

    /* Every bot log line while recording ("HH:mm:ss text"); "REC ..." lines are the player's actions. */
    public static void line(String ln) {
	if(!going)
	    return;
	lastln = ln;
	int sp = ln.indexOf(' ');
	String txt = (sp >= 0) ? ln.substring(sp + 1) : ln;
	if(txt.startsWith("REC ")) {
	    act = txt.substring(4);
	    seq++;
	}
	Writer w = log;
	if(w != null) {
	    try {
		synchronized(w) {
		    w.write(ln + "\n");
		    w.flush();
		}
	    } catch(IOException e) {
	    }
	}
    }

    private static void stopthread() {
	going = false;
	Thread t = thread;
	thread = null;
	if(t != null) {
	    try {
		t.join(5000);
	    } catch(InterruptedException e) {
	    }
	}
    }

    /* Ends the recording and builds its sheets (in the background); says in chat where they are. */
    public static synchronized void stop(BotManager m) {
	if(dir == null)
	    return;
	stopthread();
	Path d = dir;
	dir = null;
	try {
	    if(log != null)
		log.close();
	} catch(IOException e) {
	}
	log = null;
	Thread t = new HackThread(() -> {
		List<Path> got = haven.sched.Review.build(d, d.resolve("frames"), null, null, null,
							  "The whole bot log of this recording is log.txt here; every still is in frames\\.",
							  "your recording " + d.getFileName());
		m.log(got.isEmpty() ? "No pictures were taken of that recording" :
		      String.format("Saved %d picture(s) of what you did in %s (review.txt lists them)", got.size(), d));
	    }, "Manual recording sheets");
	t.setDaemon(true);
	t.start();
    }
}
