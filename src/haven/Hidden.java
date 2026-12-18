package haven;

import haven.render.*;
import haven.iosys.tk.*;

/* Hidden scheduled runs (mario.hidden=1): no window and no sound. The game still draws, offscreen,
 * so run videos and screenshots keep their pictures. */
public class Hidden {
    public static final boolean on = AutoRun.on && "1".equals(Utils.getprop("mario.hidden", "0"));
    /* Frames a second when hidden: enough for the run video (AutoRun.RECFPS). */
    private static final double HZ = 20;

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
	    Thread th = new HackThread(this::loop, "Hidden run drawing");
	    th.setDaemon(true);
	    th.start();
	}

	public Environment back() {return(back);}

	public void submit(Render cmd) {
	    super.submit(cmd);
	    work.release();
	}

	/* A frame that fails to draw is reported and the next one drawn: with this thread gone the
	 * game's menus, placing and window closing stop working. */
	private void loop() {
	    int failed = 0;
	    try {
		while(true) {
		    work.acquire();
		    work.drainPermits();
		    try {
			gl.buf.display();
		    } catch(RuntimeException | AssertionError e) {
			if(failed++ < 5)
			    new Warning(e, "hidden run: a frame failed to draw; going on").issue();
		    }
		}
	    } catch(InterruptedException e) {
	    }
	}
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
