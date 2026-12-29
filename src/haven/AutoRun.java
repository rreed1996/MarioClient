package haven;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import haven.bot.*;

/*
 * Unattended runs started by the Scheduler. Properties:
 *   mario.autorun=1        on
 *   mario.tokenfile=PATH   account name and login token, deleted once read
 *   mario.char=NAME        character
 *   mario.job=JOB          job line (mario.job64: the same, URL-safe base64)
 *   mario.result=PATH      result file: "OK" or "FAILED: why", then the bot log
 *   mario.maxmin=N         time limit in minutes (default 120)
 *   mario.record=0         keep only the result line of successful runs
 *   mario.until=MS         end of the order window (epoch ms): bots stop in time to empty the inventory
 *   mario.order=N          the order an order run works on: its items never go to Overflow
 *   mario.fill=1           that order has no amount: it goes on until the item's storage is full
 *   mario.every=N          the schedule's interval in minutes, for the quality tile records (TileLog)
 */
public class AutoRun {
    public static final boolean on = Utils.getprop("mario.autorun", null) != null;
    /* mario.record=0: a proven bot: successful runs keep only their result line, no log or screenshot. */
    public static final boolean record = !"0".equals(Utils.getprop("mario.record", "1"));
    private static final String chr = Utils.getprop("mario.char", null);
    private static final String job = (Utils.getprop("mario.job64", null) != null)
	? new String(java.util.Base64.getUrlDecoder().decode(Utils.getprop("mario.job64", "")), java.nio.charset.StandardCharsets.UTF_8)
	: Utils.getprop("mario.job", null);
    private static final String result = Utils.getprop("mario.result", null);
    private static final int maxmin = Integer.parseInt(Utils.getprop("mario.maxmin", "120"));
    /* End of the order window (epoch ms), 0 for none. */
    public static final long until = Long.parseLong(Utils.getprop("mario.until", "0"));
    /* Why the bot asks for its schedule to be paused until looked into (any failure on the market's way); null if not. */
    public static volatile String pause = null;
    /* The job ended early to make way for another job; the Scheduler starts it again after ("YIELD:" in the result). */
    public static volatile boolean yielded = false;

    /* How many items the run gathered and stored, for an order; -1 if the bot doesn't say. */
    public static volatile int made = -1;
    /* The order an order run works on (mario.order), "" otherwise. */
    public static final String order = Utils.getprop("mario.order", "");

    /* An order to fill the storage (mario.fill): no amount, done once room is 0. */
    public static final boolean fill = !order.isEmpty() && "1".equals(Utils.getprop("mario.fill", "0"));
    /* How many more the item's storage takes, as last read; 0 once it is full, -1 while not known. */
    public static volatile int room = -1;

    /* Files the Scheduler reads order runs' progress from: order-progress-ORDER.txt, "ORDER<TAB>stored so far<TAB>used<TAB>room". */
    public static final String PROGRESS = "order-progress-";

    /* What the run has gathered and stored so far; order runs also tell the Scheduler at once. */
    public static void setmade(int n) {
	made = n;
	progress();
    }

    /* The room left in the storage; order runs also tell the Scheduler at once. */
    public static void setroom(int n) {
	room = n;
	progress();
    }

    private static void progress() {
	if(order.isEmpty())
	    return;
	try {
	    Path f = Store.dir().resolve(PROGRESS + order + ".txt"), tmp = Store.dir().resolve(PROGRESS + order + ".tmp");
	    Files.write(tmp, (order + "\t" + Math.max(0, made) + "\t" + usedtext() + "\t" + room + "\n").getBytes("UTF-8"));
	    Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	}
    }

    /* What the run used up (milk drunk in litres, logs sawn up...), for an order's cost. */
    public static final Map<String, Double> used = new java.util.concurrent.ConcurrentHashMap<>();

    public static void use(String what, double n) {
	if(n > 0)
	    used.merge(what, n, Double::sum);
    }

    /* "logs=9 milk=12.40", or "" when nothing was used. */
    public static String usedtext() {
	StringBuilder b = new StringBuilder();
	for(Map.Entry<String, Double> e : new TreeMap<>(used).entrySet())
	    b.append((b.length() > 0) ? " " : "").append(e.getKey()).append('=').append(String.format(Locale.ROOT, "%.2f", e.getValue()));
	return(b.toString());
    }
    private static volatile boolean ingame = false, picked = false, done = false;
    private static volatile GameUI gui = null;
    /* The run's bot manager (kept: after going to bed the character is logged out and its GameUI gone). */
    private static volatile BotManager mgr = null;
    /* The run ended in bed: the character snapshot was taken before sleeping, and it is already logged out. */
    private static volatile boolean asleep = false;

    /* At startup, after the command line is read. */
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
	/* Adding an account from Discord (/login): user name and
	 * password in a one-time file, read and deleted at once; the password
	 * is used for this one login only (the client saves a login token). */
	/* List mode: log in with the token, report the characters, close. */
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
	/* A scheduled run's own limit covers its steps too: one long step (clearing a large area) isn't cut at the default. */
	BotManager.steplimit = Math.max(BotManager.steplimit, maxmin * 60000L);
	Thread wd = new HackThread(() -> {
		try {
		    long start = System.currentTimeMillis();
		    while(!done) {
			Thread.sleep(5000);
			long min = (System.currentTimeMillis() - start) / 60000;
			if(!ingame && (min >= 5)) {
			    finish(false, picked ? "the game didn't load after picking the character"
				   : "couldn't log in or pick the character (token expired? character name right?)");
			} else if(ingame && !asleep && sessionlost()) {
			    /*
			     * The game session ended under the run (the character was logged in by hand
			     * elsewhere, or the connection dropped): end the run now instead of sitting
			     * at the login screen until the time limit, where !stop can't reach it.
			     */
			    BotManager m = mgr;
			    if(m != null)
				m.stop();
			    lost = true;
			    finish(false, "the game session ended (the character was logged in elsewhere, or the connection dropped)");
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

    /* From the character list: play the wanted character once it is listed. */
    /* A one-time password login (mario.loginfile). */
    public static volatile boolean loginmode = false;
    private static AuthClient.Credentials login = null;
    private static volatile boolean listing = false;

    /* One-time login for Bootstrap, or null. */
    public static synchronized AuthClient.Credentials takelogin() {
	AuthClient.Credentials c = login;
	login = null;
	return(c);
    }

    /* The login screen of a hidden run, so a failed login still gets a screenshot. */
    static void loginui(UI ui) {
	if(on && (lastui == null))
	    lastui = ui;
    }

    public static void pickchar(Charlist cl) {
	if(on)
	    lastui = cl.ui;
	/* Login mode: report the characters once the list has settled, then close. */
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

    /* From GameUI once it is in place: run the job when the world has loaded. */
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
		    /* Beta builds record every action and window into the run's log, for reviewing test runs. */
		    if(beta)
			ActionLog.set(m, true);
		    startrec(g);
		    frames(g);
		    mgr = m;
		    m.onlogout.add(() -> {
			    try {
				synchronized(g.ui) {Ledger.snapshot(m, true);}
			    } catch(RuntimeException e) {
			    }
			    asleep = true;
			});
		    m.onjobend.add(ok -> {
			    yielded = m.yielded;
			    finish(ok, m.yielded ? "stepped aside for another job" : ok ? "finished" : "the job failed or was stopped");
			});
		    if(!m.startjob(job))
			finish(false, "couldn't start the job: " + job);
		} catch(InterruptedException e) {
		}
	    }, "Auto-run");
	t.setDaemon(true);
	t.start();
    }

    /* Running from a git checkout on the beta branch: the folder above the jar's bin\ has .git\HEAD on beta. */
    public static final boolean beta = betabuild();

    private static boolean betabuild() {
	try {
	    Path jar = Paths.get(AutoRun.class.getProtectionDomain().getCodeSource().getLocation().toURI());
	    Path head = jar.getParent().getParent().resolve(".git").resolve("HEAD");
	    return(Files.exists(head) && new String(Files.readAllBytes(head)).trim().endsWith("refs/heads/beta"));
	} catch(Exception e) {
	    return(false);
	}
    }

    /* The last UI seen (character list or game), for the failure screenshot. */
    private static volatile UI lastui = null;

    /*
     * Saves a PNG of the client: the game's own frame if there is a UI, else a
     * grab of the window. Waits at most 8 seconds.
     */
    private static void screenshot() {
	if(result == null)
	    return;
	grab(lastui, Paths.get(result.replaceFirst("\\.txt$", "") + ".png"));
    }

    /* Saves a PNG of the client at png. Waits at most 8 seconds. */
    public static void grab(UI ui, Path png) {
	java.awt.image.BufferedImage img = image(ui, 8000);
	try {
	    if(img != null)
		javax.imageio.ImageIO.write(img, "png", png.toFile());
	} catch(Exception e) {
	}
    }

    /* The client's picture now (see grab), or null; waits at most wait ms. */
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

    /* Start zoom for scheduled runs, saved per camera type. Default 400. */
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
     * Run recording: frames go to ffmpeg as raw RGBA on stdin, about RECFPS a
     * second, into run-....mkv. Reading the game's own frames instead of the
     * screen keeps it working on a locked desktop. Timestamps follow the wall
     * clock at a constant rate; if drawing stops the last frame is repeated.
     * run-....events.txt has "ms<TAB>activity" per change, and stills go to
     * run-....frames\ every 2 s and at each change, listed in its index.txt
     * (see bot.Stills for its columns)
     * (the Scheduler builds review sheets from them, see sched.Review).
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
	/* Hidden runs keep their stills and screenshots but make no video (owner): its 20 pictures a second were most of a bot's drawing. */
	if(Hidden.on)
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
					     /* veryfast at 1280 wide; ultrafast at full size made files far too large. */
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
	/* One frame request at a time; the newest waits in latest. */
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

    /* Stops the recording cleanly: closing ffmpeg's input ends the file. */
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
		    Writer index = Files.newBufferedWriter(dir.resolve("index.txt"));
		    long last = 0, msgat = g.lastmsgat;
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
			/* A new game message ("You have no room", ...): noted and shown. */
			boolean said = (g.lastmsgat != msgat) && (g.lastmsgtext != null) && !g.lastmsgtext.startsWith("[bot]");
			if(g.lastmsgat != msgat)
			    msgat = g.lastmsgat;
			if(said) {
			    event("(game says: " + g.lastmsgtext + ")");
			}
			if(!changed && !said && (now - last < FRAMEEVERY * 1000))
			    continue;
			lastact = (act != null) ? act : lastact;
			last = now;
			java.awt.image.BufferedImage img = image(g.ui, 3000);
			if(img == null)
			    continue;
			String[] ex = Stills.extras(g, m);
			img = Stills.make(img, now - recstart, lastact, ex, BotAim.inset(g, 180, 25));
			String name = String.format("f%05d.jpg", n++);
			javax.imageio.ImageIO.write(img, "jpg", dir.resolve(name).toFile());
			index.write(Stills.indexline(name, now - recstart, now, lastact, ex));
			index.flush();
		    }
		    index.close();
		} catch(InterruptedException e) {
		} catch(Exception e) {
		    e.printStackTrace();
		}
	    }, "Run frames");
	t.setDaemon(true);
	t.start();
    }

    /* A still with the time and activity (see bot.Stills for the full one). */
    public static java.awt.image.BufferedImage stamp(java.awt.image.BufferedImage src, long ms, String act) {return(Stills.make(src, ms, act, null, null));}

    /* Set when the run ended because its game session was lost: there is no world left to log out of. */
    private static volatile boolean lost = false;

    /* Has the run's game session ended without the run ending it (not going to bed)? */
    private static boolean sessionlost() {
	GameUI g = gui;
	if(g == null)
	    return(false);
	BotManager m = mgr;
	if((m != null) && m.gone)
	    return(true);
	UI ui = g.ui;
	if(ui == null)
	    return(true);
	Session s = ui.sess;
	return((s != null) && s.isclosed());
    }

    /* Writes the result, logs out and closes the client. */
    public static synchronized void finish(boolean ok, String why) {
	if(done)
	    return;
	done = true;
	/*
	 * The client always closes: with the graphics driver reset under it, the screenshot, the video's
	 * end or the exit itself can wait on the graphics for good, and the Scheduler would keep the run
	 * as going. Closed by force when the orderly way hasn't ended it in time.
	 */
	Thread hard = new HackThread(() -> {
		try {
		    Thread.sleep(Hidden.glost ? 20000 : 300000);
		} catch(InterruptedException e) {
		    return;
		}
		System.err.println(java.time.LocalTime.now().withNano(0) + " auto-run: the client didn't close by itself; closing it by force");
		try {
		    if((result != null) && !Files.exists(Paths.get(result)))
			Files.write(Paths.get(result), ((ok ? "OK: " : "FAILED: ") + why + "\n").getBytes("UTF-8"));
		} catch(Exception e) {
		}
		Runtime.getRuntime().halt(ok ? 0 : 2);
	    }, "Auto-run forced exit");
	hard.setDaemon(true);
	hard.start();
	/* The character as it ends the run (Characters tab, !char). */
	if((gui != null) && !loginmode && !asleep && !lost) {
	    try {
		synchronized(gui.ui) {
		    Ledger.snapshot(BotManager.get(gui), true);
		}
	    } catch(RuntimeException e) {
	    }
	}
	/* Recorded runs always get a screenshot, failures too. */
	if((!ok || record) && !Hidden.glost)
	    screenshot();
	try {
	    if(result != null) {
		StringBuilder sb = new StringBuilder();
		sb.append(ok ? "OK: " : "FAILED: ").append(why).append('\n');
		if(made >= 0)
		    sb.append("MADE: ").append(made).append('\n');
		if(room >= 0)
		    sb.append("ROOM: ").append(room).append('\n');
		if(!used.isEmpty())
		    sb.append("USED: ").append(usedtext()).append('\n');
		if(yielded)
		    sb.append("YIELD: 1\n");
		if(pause != null)
		    sb.append("PAUSE: ").append(pause.replace('\n', ' ')).append('\n');
		if((gui != null) && (!ok || record || beta)) {
		    try {
			sb.append(((mgr != null) ? mgr : BotManager.get(gui)).recentlog());
		    } catch(RuntimeException e) {
		    }
		}
		Files.write(Paths.get(result), sb.toString().getBytes("UTF-8"));
	    }
	} catch(IOException e) {
	}
	new HackThread(() -> {
		try {
		    if((gui != null) && !asleep && !lost) {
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
