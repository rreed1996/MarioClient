package haven;

import haven.render.*;
import haven.render.gl.FrameTrace;
import haven.iosys.tk.*;

/* Hidden scheduled runs (mario.hidden=1): no window and no sound. The game ticks HZ times a second but
 * draws its picture, offscreen, only DRAWHZ times a second, or at once when a picture is asked for (a
 * screenshot, a still, the run video) or a click or a placement is waiting on the next frame. */
public class Hidden {
    public static final boolean on = AutoRun.on && "1".equals(Utils.getprop("mario.hidden", "0"));
    /* Ticks a second when hidden: enough for the run video (AutoRun.RECFPS) when one is recorded. */
    private static final double HZ = 20;
    /*
     * Pictures drawn a second when nothing asks for one (mario.hiddenhz). Drawing also sends the map
     * requests and loads the view, so it never stops altogether; 20 draws as before.
     */
    private static final double DRAWHZ = drawhz();

    private static double drawhz() {
	try {
	    return(Math.max(0.2, Math.min(HZ, Double.parseDouble(Utils.getprop("mario.hiddenhz", "2")))));
	} catch(NumberFormatException e) {
	    return(2);
	}
    }

    private static class Loop extends UILoop {
	private final FragColor<Texture.Image<Texture2D>> col;
	private final DepthBuffer<Texture.Image<Texture2D>> dpt;

	Loop(Coord sz, Environment env) {
	    super(DummyToolkit.DummyWindow.of(sz, env, null));
	    col = new FragColor<>(new Texture2D(sz, DataBuffer.Usage.STATIC, new VectorFormat(4, NumberFormat.UNORM8), null).image(0));
	    dpt = new DepthBuffer<>(new Texture2D(sz, DataBuffer.Usage.STATIC, Texture.DEPTH, new VectorFormat(1, NumberFormat.FLOAT32), null).image(0));
	}

	protected Pipe basestate() {
	    Pipe base = super.basestate();
	    base.prep(col).prep(dpt);
	    return(base);
	}

	/* No input, and UILoop's own sound output is the silent one. */
	protected void dispatch(UI ui) {}
	protected void drawcursor(UI ui, GOut g) {}

	protected double framedur() {
	    return(Math.max(super.framedur(), 1.0 / HZ));
	}

	private double lastdraw = 0;
	private long drawn = 0, skipped = 0;

	/* Before the game itself is up (login, character list) every frame is drawn, as that is short. */
	protected boolean drawframe(UI ui) {
	    double now = Utils.rtime();
	    boolean want = (now - lastdraw >= (1.0 / DRAWHZ)) || ui.drawpending();
	    if(!want) {
		GameUI gui = ui.root.findchild(GameUI.class);
		want = (gui == null) || (gui.map == null) || gui.map.drawpending();
	    }
	    if(want) {
		lastdraw = now;
		drawn++;
	    } else {
		skipped++;
	    }
	    if(((drawn + skipped) % 72000) == 0)
		note("pictures drawn " + drawn + ", frames left undrawn " + skipped);
	    return(want);
	}
    }

    /* Hands each submitted frame to the offscreen GL. JOGLOffscreen's own processor
     * isn't woken by later submissions, so frames would stall after the first. */
    private static class Pump extends Environment.Proxy {
	private final JOGLOffscreen gl;
	private final Environment back;
	private final java.util.concurrent.Semaphore work = new java.util.concurrent.Semaphore(0);

	Pump(JOGLOffscreen gl) {
	    this.gl = gl;
	    this.back = gl.env();
	    try {
		final int[] st = {0};
		gl.ask(d -> {
			int[] buf = {0};
			d.getGL().glGetIntegerv(com.jogamp.opengl.GL2ES2.GL_RESET_NOTIFICATION_STRATEGY, buf, 0);
			d.getGL().glGetError();
			st[0] = buf[0];
			return(true);
		    });
		tells = (st[0] == com.jogamp.opengl.GL2ES2.GL_LOSE_CONTEXT_ON_RESET);
		note("the graphics driver " + (tells ? "tells this game about resets and who caused them" : "isn't set to tell this game who caused a reset (it is asked anyway)"));
	    } catch(Throwable e) {
		note("couldn't ask how the graphics driver reports resets: " + cause(e));
	    }
	    Thread th = new HackThread(this::loop, "Hidden run drawing");
	    th.setDaemon(true);
	    th.start();
	}

	private boolean tells = false;
	private boolean closing = false;
	private int asked = 0, dumps = 0;
	private long lastdump = 0, lastpulse = System.currentTimeMillis();
	private volatile Thread drawer = null;

	/* After a failed frame: what the driver says about a reset (caused by this game, by another program, or unknown). */
	private void resetstatus() {
	    if(asked++ >= 3)
		return;
	    try {
		final int[] st = {-1};
		gl.ask(d -> {
			st[0] = d.getGL().getGL2ES2().glGetGraphicsResetStatus();
			return(true);
		    });
		String say;
		if(st[0] == com.jogamp.opengl.GL2ES2.GL_GUILTY_CONTEXT_RESET)
		    say = "the driver was reset and BLAMES THIS GAME's own drawing (guilty)";
		else if(st[0] == com.jogamp.opengl.GL2ES2.GL_INNOCENT_CONTEXT_RESET)
		    say = "the driver was reset and blames ANOTHER PROGRAM's work, not this game (innocent)";
		else if(st[0] == com.jogamp.opengl.GL2ES2.GL_UNKNOWN_CONTEXT_RESET)
		    say = "the driver was reset and doesn't know what caused it (unknown)";
		else if(st[0] == 0)
		    say = "the driver reports no reset" + (tells ? "" : " (it isn't set to tell this game)");
		else
		    say = "unexpected answer " + st[0];
		note("asked the graphics driver about a reset: " + say);
	    } catch(Throwable e) {
		note("couldn't ask the graphics driver about a reset: " + cause(e));
	    }
	}

	/* The graphics record, written at most once a minute and twelve times a run. */
	private void record(int n) {
	    long now = System.currentTimeMillis();
	    synchronized(this) {
		if((dumps >= 12) || (now - lastdump < 60000))
		    return;
		dumps++;
		lastdump = now;
	    }
	    FrameTrace.dump(System.err, n);
	}

	/* Once a minute: what the game holds on the graphics card, so a slow build-up before a hang shows. */
	private void pulse() {
	    long now = System.currentTimeMillis();
	    if(now - lastpulse < 60000)
		return;
	    lastpulse = now;
	    try {
		java.util.List<String> buf = new java.util.ArrayList<>();
		back.stats(buf);
		if(!buf.isEmpty())
		    note("held on the graphics card after " + frames + " frames: " + String.join("; ", buf));
	    } catch(RuntimeException e) {
	    }
	}

	public Environment back() {return(back);}

	public void submit(Render cmd) {
	    super.submit(cmd);
	    work.release();
	}

	/* When the frame being drawn was handed to the graphics card (0 when none is), and frames drawn so far. */
	private volatile long drawing = 0;
	private long frames = 0, lasthung = 0;

	/*
	 * A frame that fails to draw is reported and the next one drawn: with this thread gone the
	 * game's menus, placing and window closing stop working. A lost graphics context (the driver was
	 * reset under the game) never comes back, though: the run is ended, so the Scheduler sees it at once.
	 */
	private void loop() {
	    int failed = 0, row = 0;
	    Thread wd = new HackThread(this::watch, "Hidden run drawing watch");
	    wd.setDaemon(true);
	    wd.start();
	    drawer = Thread.currentThread();
	    try {
		while(true) {
		    work.acquire();
		    work.drainPermits();
		    long t0 = System.currentTimeMillis();
		    drawing = t0;
		    boolean ok = false;
		    FrameTrace.begin();
		    try {
			gl.buf.display();
			row = 0;
			ok = true;
		    } catch(RuntimeException | AssertionError e) {
			/* The client taking its drawing surface down at the end of a run fails the frame in hand: not a fault. */
			if(AutoRun.ending()) {
			    if(!closing) {
				closing = true;
				note("the client is closing; a frame that could no longer be drawn was left out (" + cause(e) + ")");
			    }
			    continue;
			}
			row++;
			note("frame " + frames + " failed to draw (" + row + " in a row): " + cause(e) + "; it was " + FrameTrace.where());
			FrameTrace.end(false);
			if(row <= 3) {
			    resetstatus();
			    record(120);
			}
			if(failed++ < 5)
			    new Warning(e, "hidden run: a frame failed to draw; going on").issue();
			/*
			 * After a driver reset not every game is told its context is lost (seen: one of three got
			 * GL error 1282 from the buffer tracking instead, drew no more and worked on blind). A frame
			 * that fails right after the card held one for seconds is taken as the same loss.
			 */
			long fnow = System.currentTimeMillis();
			boolean hung = ((fnow - t0) >= HUNG) || ((fnow - lasthung) < 30000);
			if(contextlost(e) || hung || (row >= 200)) {
			    lost("the graphics were lost (the graphics driver was reset): the game can't draw any more");
			    return;
			}
		    } finally {
			FrameTrace.end(ok);
			drawing = 0;
			frames++;
		    }
		    long took = System.currentTimeMillis() - t0;
		    if(took >= HUNG) {
			lasthung = System.currentTimeMillis();
			record(120);
		    }
		    if(took >= SLOW)
			note("frame " + frames + " took " + took + " ms to draw: " + FrameTrace.last());
		    pulse();
		}
	    } catch(InterruptedException e) {
	    }
	}

	/* A frame the graphics card never finishes holds the drawing thread for good: the run is ended then too. */
	private void watch() {
	    long marked = 0;
	    int marks = 0;
	    try {
		while(true) {
		    Thread.sleep(250);
		    long t = drawing;
		    if(t != marked) {
			marked = t;
			marks = 0;
		    }
		    /*
		     * A frame the card is holding: where it is and the call the drawing thread is inside, written
		     * while it is still held (2, 5 and 15 seconds in), before a driver reset clears the scene.
		     */
		    if((t != 0) && (marks < HELD.length) && (System.currentTimeMillis() - t >= HELD[marks])) {
			marks++;
			StringBuilder buf = new StringBuilder();
			buf.append("frame " + frames + " has been held for " + (System.currentTimeMillis() - t) + " ms, " + FrameTrace.where());
			Thread th = drawer;
			if(th != null) {
			    StackTraceElement[] st = th.getStackTrace();
			    buf.append("; the drawing thread is in:");
			    for(int i = 0; (i < st.length) && (i < 24); i++)
				buf.append("\n      " + st[i]);
			}
			note(buf.toString());
			if(marks == 2)
			    record(120);
		    }
		    if((t != 0) && (System.currentTimeMillis() - t >= STUCK)) {
			note("frame " + frames + " has been drawing for " + (System.currentTimeMillis() - t) + " ms; giving up on the graphics");
			lost("the graphics stopped answering (a frame never finished drawing)");
			return;
		    }
		}
	    } catch(InterruptedException e) {
	    }
	}
    }

    /* A frame the card held this long (milliseconds) and a failed frame within half a minute of it: the driver was reset. Loading frames reach about 8 s but don't fail. */
    private static final long HUNG = 5000;
    /* How long into a held frame its whereabouts are written (milliseconds). */
    private static final long[] HELD = {2000, 5000, 15000};
    /* A frame slower than this is noted in the client's error file (milliseconds). */
    private static final long SLOW = 1000;
    /* A frame still drawing after this long means the graphics card isn't coming back (milliseconds). */
    private static final long STUCK = 60000;
    /* Set once the graphics are gone: nothing that needs a picture is tried any more. */
    public static volatile boolean glost = false;

    private static void note(String msg) {
	System.err.println(java.time.LocalTime.now().withNano(0) + " hidden run: " + msg);
    }

    private static String cause(Throwable e) {
	Throwable c = e;
	while(c.getCause() != null)
	    c = c.getCause();
	return(String.valueOf(c));
    }

    /* GL error 1287 is GL_CONTEXT_LOST: the driver was reset and this context is dead. */
    private static boolean contextlost(Throwable e) {
	for(Throwable c = e; c != null; c = c.getCause()) {
	    String m = c.getMessage();
	    if((m != null) && m.contains("GL Error: 1287"))
		return(true);
	}
	return(false);
    }

    private static void lost(String why) {
	if(glost)
	    return;
	glost = true;
	note(why);
	AutoRun.finish(false, why);
    }

    /* Runs the game hidden until it ends. False when not a hidden run, or offscreen drawing
     * isn't available: the game then opens its window as usual. */
    public static boolean run() {
	if(!on)
	    return(false);
	Acephal ac;
	try {
	    ac = Acephal.instance();
	} catch(Throwable e) {
	    System.err.println("hidden run: offscreen drawing unavailable, showing the window: " + e);
	    return(false);
	}
	Coord sz = Utils.getprefc("mainwnd/size", Coord.of(1024, 768));
	Environment env = (ac instanceof JOGLOffscreen) ? new Pump((JOGLOffscreen)ac) : ac.env();
	try {
	    Environment.Caps caps = env.caps();
	    note("drawing with " + caps.vendor() + ", " + caps.device() + ", " + caps.driver());
	} catch(Throwable e) {
	}
	UILoop loop = new Loop(sz, env);
	loop.start();
	try {
	    try {
		UI.Runner fun = null;
		while(true) {
		    if(fun == null)
			fun = new Bootstrap();
		    UI ui = loop.newui(fun);
		    AutoRun.loginui(ui);
		    fun = fun.run(ui);
		}
	    } catch(InterruptedException e) {
	    } finally {
		loop.newui(null);
	    }
	} finally {
	    loop.dispose();
	    ac.dispose();
	}
	return(true);
    }
}
