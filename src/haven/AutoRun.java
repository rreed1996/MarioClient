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
 *   mario.job64=B64            the same, URL-safe base64 (the Scheduler uses this: quotes in a job broke the Windows command line)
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
    private static final String job = (Utils.getprop("mario.job64", null) != null)
	? new String(java.util.Base64.getUrlDecoder().decode(Utils.getprop("mario.job64", "")), java.nio.charset.StandardCharsets.UTF_8)
	: Utils.getprop("mario.job", null);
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
	/* Adding an account from Discord (/login, owner): user name and
	 * password in a one-time file, read and deleted at once; the password
	 * is used for this one login only (the client saves a login token). */
	/* Listing an account's characters with its token (Scheduler's "Find characters"): log in, report, close. */
	if(Utils.getprop("mario.list", null) != null)
	    loginmode = true;
	String lf = Utils.getprop("mario.loginfile", null);
	if(lf != null) {
	    try {
		List<String> l = Files.readAllLines(Paths.get(lf));
		Files.deleteIfExists(Paths.get(lf));
		if(l.size() >= 2) {
		    loginmode = true;
		    login = new AuthClient.NativeCred(l.get(0).trim(), l.get(1));
		}
	    } catch(IOException | RuntimeException e) {
		finish(false, "couldn't read the login file: " + e);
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
    /* A one-time password login (mario.loginfile). */
    public static volatile boolean loginmode = false;
    private static AuthClient.Credentials login = null;
    private static volatile boolean listing = false;

    /** For Bootstrap: the one-time login, once; null if none. */
    public static synchronized AuthClient.Credentials takelogin() {
	AuthClient.Credentials c = login;
	login = null;
	return(c);
    }

    public static void pickchar(Charlist cl) {
	if(on)
	    lastui = cl.ui;
	/* Login mode: logged in (the token is saved); report the characters once the list has settled, then close. */
	if(on && loginmode && !listing) {
	    listing = true;
	    new HackThread(() -> {
		    try {
			Thread.sleep(4000);
		    } catch(InterruptedException e) {
		    }
		    List<String> names = new ArrayList<>();
		    synchronized(cl.chars) {
			for(Charlist.Char c : cl.chars)
			    names.add(c.name);
		    }
		    try {
			Utils.prefs().flush();	/* the saved login token */
		    } catch(Exception e) {
		    }
		    finish(true, "characters: " + String.join(", ", names));
		}, "Login: characters").start();
	    return;
	}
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
		    runzoom(g);
		    m.log("Auto-run: " + job);
		    startrec(g);
		    frames(g);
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
	java.awt.image.BufferedImage img = image(ui, 8000);
	try {
	    if(img != null)
		javax.imageio.ImageIO.write(img, "png", png.toFile());
	} catch(Exception e) {
	}
    }

    /** The client's picture now (see grab), or null; waits at most wait ms. */
    public static java.awt.image.BufferedImage image(UI ui, long wait) {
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
		    long end = System.currentTimeMillis() + wait;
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
	} catch(Exception e) {
	}
	return(got[0]);
    }

    /*
     * Scheduled runs start zoomed out (owner: every run began close in and
     * had to be zoomed out with the wheel). The zoom is kept per kind of
     * camera (Custom settings > Bots > "Use this zoom for scheduled runs");
     * never set: a wide default (the free cameras start at 50).
     */
    private static String zoomkey(MapView.Camera c) {return("mc-runzoom-" + c.getClass().getSimpleName());}

    public static boolean savezoom(MapView mv) {
	float z = mv.camera.zoom();
	if(Float.isNaN(z))
	    return(false);
	Utils.setpref(zoomkey(mv.camera), Float.toString(z));
	return(true);
    }

    public static void runzoom(GameUI g) {
	try {
	    MapView.Camera c = g.map.camera;
	    if(Float.isNaN(c.zoom()))
		return;
	    /* The orthographic camera limits itself to its widest view. */
	    String def = (c instanceof MapView.SOrthoCam) ? "100000" : "400";
	    float z = Float.parseFloat(Utils.getpref(zoomkey(c), def));
	    synchronized(g.ui) {
		c.zoom(z);
	    }
	} catch(RuntimeException e) {
	}
    }

    /*
     * Recorded runs (owner: a real video of the whole run, not a few
     * frames a second, and it must work with the PC locked): the game
     * hands its own pictures to ffmpeg (raw RGBA on its stdin), about
     * RECFPS a second, into run-....mkv (mkv stays playable even if the
     * client is ended mid-run; capped at the time limit). Filming the
     * screen (gdigrab, the first version) records black on a locked
     * screen; the game's own pictures don't depend on the screen.
     * Timestamps are the wall clock, written out at a constant rate, so
     * the video keeps real time even when pictures come unevenly; if the
     * game stops drawing (perhaps while locked), the last picture is
     * repeated and the events list says so.
     * Time 0 of the video is when the job starts; run-....events.txt lists
     * "ms<TAB>activity" for each change of what the bot is doing, which
     * the Scheduler posts in the run's thread so the owner can ask for a
     * clip from a time (!clip). Separately, stills stamped with the time
     * and activity every 2 s and at each change (run-....frames\) stay for
     * Claude's reviews.
     */
    public static final double FRAMEEVERY = 2.0;
    public static final int RECFPS = 20;
    private static final String ffmpeg = Utils.getprop("mario.ffmpeg", "");
    private static Process rec = null;
    private static long recstart = 0;
    private static Writer events = null;

    private static String base() {return(result.replaceFirst("\\.txt$", ""));}

    private static synchronized void event(String what) {
	try {
	    if(events == null)
		events = Files.newBufferedWriter(Paths.get(base() + ".events.txt"));
	    events.write((System.currentTimeMillis() - recstart) + "\t" + what.replace('\t', ' ').replace('\n', ' ') + "\n");
	    events.flush();
	} catch(IOException e) {
	}
    }

    private static void startrec(GameUI g) {
	recstart = System.currentTimeMillis();
	if(!record || (result == null) || ffmpeg.isEmpty())
	    return;
	/* The first picture gives the size; ffmpeg's raw input has one fixed size. */
	java.awt.image.BufferedImage first = image(g.ui, 5000);
	if((first == null) || !(first.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferByte))
	    return;
	int w = first.getWidth(), h = first.getHeight();
	Process p;
	try {
	    List<String> cmd = Arrays.asList(ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
					     "-f", "rawvideo", "-pix_fmt", "rgba", "-s", w + "x" + h, "-use_wallclock_as_timestamps", "1", "-i", "-",
					     "-t", Integer.toString(maxmin * 60 + 120),
					     /* 1280 wide (the clips' width) and veryfast: ultrafast at full size was 28 Mbit/s, 4 GB for a 20-minute run (owner's walk test); this is about 1/8 and still encodes ~10x faster than real time. */
					     "-vf", "crop=trunc(iw/2)*2:trunc(ih/2)*2,scale='min(1280,iw)':-2", "-fps_mode", "cfr", "-r", Integer.toString(RECFPS),
					     "-c:v", "libx264", "-preset", "veryfast", "-crf", "24", "-pix_fmt", "yuv420p",
					     base() + ".mkv");
	    p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(new File(base() + ".rec-log.txt")).start();
	} catch(Exception e) {
	    e.printStackTrace();
	    return;
	}
	rec = p;
	recstart = System.currentTimeMillis();
	/* Pictures are asked for one at a time (never piling up if the game stops drawing); the newest waits in latest. */
	java.util.concurrent.atomic.AtomicReference<byte[]> latest = new java.util.concurrent.atomic.AtomicReference<>(
	    ((java.awt.image.DataBufferByte)first.getRaster().getDataBuffer()).getData());
	java.util.concurrent.atomic.AtomicBoolean asked = new java.util.concurrent.atomic.AtomicBoolean(false);
	Thread t = new HackThread(() -> {
		byte[] last = null;
		long lastnew = System.currentTimeMillis(), lastsent = 0;
		boolean stalled = false;
		try(OutputStream out = new BufferedOutputStream(p.getOutputStream(), 1 << 20)) {
		    while(!done && (rec == p)) {
			long now = System.currentTimeMillis();
			if(asked.compareAndSet(false, true)) {
			    try {
				g.ui.drawafter(gg -> gg.getimage(Coord.z, gg.sz(), img -> {
					    if((img.getWidth() == w) && (img.getHeight() == h) && (img.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferByte))
						latest.set(((java.awt.image.DataBufferByte)img.getRaster().getDataBuffer()).getData());
					    asked.set(false);
					}));
			    } catch(RuntimeException e) {
				asked.set(false);
			    }
			}
			byte[] img = latest.getAndSet(null);
			if(img != null) {
			    last = img;
			    lastnew = now;
			    if(stalled) {
				event("(the game is drawing again)");
				stalled = false;
			    }
			} else if(!stalled && (now - lastnew > 3000)) {
			    event("(the game stopped drawing; the video shows its last picture)");
			    stalled = true;
			}
			/* A new picture, or the last one again once a second to keep the video's clock going. */
			if((last != null) && ((img != null) || (now - lastsent >= 1000))) {
			    out.write(last);
			    out.flush();
			    lastsent = now;
			}
			Thread.sleep(Math.max(1, (1000 / RECFPS) - (System.currentTimeMillis() - now)));
		    }
		} catch(InterruptedException e) {
		} catch(IOException e) {
		    /* ffmpeg ended (time cap) or was stopped. */
		}
	    }, "Run recording");
	t.setDaemon(true);
	t.start();
    }

    /** Stops the recording cleanly: closing ffmpeg's input ends the file. */
    private static void stoprec() {
	Process p = rec;
	rec = null;
	if(p == null)
	    return;
	try {
	    if(!p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
		p.destroy();
	} catch(Exception e) {
	    p.destroy();
	}
    }

    private static void frames(GameUI g) {
	if(!record || (result == null))
	    return;
	Path dir = Paths.get(base() + ".frames");
	Thread t = new HackThread(() -> {
		try {
		    Files.createDirectories(dir);
		    BotManager m = BotManager.get(g);
		    long last = 0;
		    String lastact = null;
		    int n = 0;
		    while(!done && (n < 20000)) {
			Thread.sleep(250);
			String act = m.activity();
			if(act != null)
			    act = act.replaceFirst(" \\(\\d+s ago\\)$", "");
			long now = System.currentTimeMillis();
			boolean changed = (act != null) && !act.equals(lastact);
			if(changed)
			    event(act);
			if(!changed && (now - last < FRAMEEVERY * 1000))
			    continue;
			lastact = (act != null) ? act : lastact;
			last = now;
			java.awt.image.BufferedImage img = image(g.ui, 3000);
			if(img == null)
			    continue;
			img = stamp(img, now - recstart, lastact);
			javax.imageio.ImageIO.write(img, "jpg", dir.resolve(String.format("f%05d.jpg", n++)).toFile());
		    }
		} catch(InterruptedException e) {
		} catch(Exception e) {
		    e.printStackTrace();
		}
	    }, "Run frames");
	t.setDaemon(true);
	t.start();
    }

    /** A frame scaled to at most 1280 wide, with a bar at the bottom: time into the run, what the bot is doing. */
    public static java.awt.image.BufferedImage stamp(java.awt.image.BufferedImage src, long ms, String act) {
	int w = src.getWidth(), h = src.getHeight();
	if(w > 1280) {
	    h = h * 1280 / w;
	    w = 1280;
	}
	w &= ~1;
	h &= ~1;
	java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
	java.awt.Graphics2D gr = out.createGraphics();
	gr.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
	gr.drawImage(src, 0, 0, w, h, null);
	gr.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	gr.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 16));
	String text = String.format("%d:%02d  %s", ms / 60000, (ms / 1000) % 60, (act == null) ? "" : act);
	gr.setColor(new java.awt.Color(0, 0, 0, 170));
	gr.fillRect(0, h - 26, w, 26);
	gr.setColor(java.awt.Color.WHITE);
	gr.drawString(text, 8, h - 8);
	gr.dispose();
	return(out);
    }

    /** Writes the result, logs out and closes the client. */
    public static synchronized void finish(boolean ok, String why) {
	if(done)
	    return;
	done = true;
	/* The character as it ends the run (owner: Characters tab, !char). */
	if((gui != null) && !loginmode) {
	    try {
		synchronized(gui.ui) {
		    Ledger.snapshot(BotManager.get(gui), true);
		}
	    } catch(RuntimeException e) {
	    }
	}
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
		stoprec();
		System.exit(ok ? 0 : 2);
	    }, "Auto-run exit").start();
    }
}
