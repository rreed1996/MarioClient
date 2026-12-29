package haven.render.gl;

import java.io.PrintStream;

/*
 * A rolling record of the frames a hidden run hands to the graphics card, kept to find out what the
 * card was given when it stops answering: for each of the last frames when it began, how long the
 * game had drawn nothing before it, how much drawing it held and how long each stage took, and the
 * stage the frame being drawn is in right now. Nothing is written until something goes wrong
 * (haven.Hidden asks for it then). Only hidden runs turn it on; a game with a window pays nothing.
 */
public class FrameTrace {
    public static final int QUERIES = 0, PREP = 1, STATE = 2, DRAW = 3, ERRCHECK = 4, ANSWERS = 5, DISPOSE = 6, FINISH = 7, LATE = 8;
    private static final String[] STAGES = {
	"reading earlier answers", "loading (textures, buffers, programs)", "setting state", "drawing commands",
	"asking for errors", "reading answers", "freeing objects", "waiting for the card to finish (glFinish)",
	"waiting for a late answer",
    };
    private static final String[] SHORT = {"ans", "load", "state", "draw", "err", "ans2", "free", "finish", "late"};
    private static final int N = 300, M = 40;
    private static final long[] start = new long[N], idle = new long[N], total = new long[N];
    private static final int[] cmds = new int[N], loads = new int[N];
    private static final boolean[] failed = new boolean[N];
    private static final long[][] dur = new long[N][STAGES.length];
    private static final String[] msgs = new String[M];
    private static int head = 0, count = 0, mhead = 0, mcount = 0;
    private static long frameno = 0;

    private static volatile boolean active = false, inframe = false;
    private static volatile int stage = -1;
    private static volatile long since = 0;
    private static long curstart, curstartn, lastend = 0;
    private static int curcmds, curloads;
    private static final long[] curdur = new long[STAGES.length];

    public static boolean active() {return(active);}

    public static void begin() {
	active = true;
	curstart = System.currentTimeMillis();
	curstartn = System.nanoTime();
	curcmds = curloads = 0;
	for(int i = 0; i < curdur.length; i++)
	    curdur[i] = 0;
	stage = -1;
	since = curstartn;
	inframe = true;
    }

    public static void stage(int s) {
	if(!inframe)
	    return;
	long now = System.nanoTime();
	int p = stage;
	if(p >= 0)
	    curdur[p] += now - since;
	since = now;
	stage = s;
    }

    public static void cmds(int n) {
	if(inframe)
	    curcmds += n;
    }

    public static void loads(int n) {
	if(inframe)
	    curloads += n;
    }

    public static void end(boolean ok) {
	if(!inframe)
	    return;
	stage(-1);
	inframe = false;
	long now = System.nanoTime();
	synchronized(FrameTrace.class) {
	    int i = head;
	    start[i] = curstart;
	    idle[i] = (lastend == 0) ? 0 : (curstartn - lastend);
	    total[i] = now - curstartn;
	    cmds[i] = curcmds;
	    loads[i] = curloads;
	    failed[i] = !ok;
	    System.arraycopy(curdur, 0, dur[i], 0, curdur.length);
	    head = (head + 1) % N;
	    if(count < N)
		count++;
	    frameno++;
	}
	lastend = now;
    }

    /* What the frame being drawn is doing right now, for a frame that isn't coming back. */
    public static String where() {
	int s = stage;
	if(!inframe || (s < 0))
	    return("between stages");
	return(STAGES[s] + " for " + ((System.nanoTime() - since) / 1000000) + " ms; the frame holds " + curcmds + " drawing commands and " + curloads + " loading commands so far");
    }

    /* A message the graphics driver sent about this game's drawing (only with mario.gldebug=1). */
    public static void message(String msg) {
	synchronized(FrameTrace.class) {
	    msgs[mhead] = java.time.LocalTime.now().withNano(0) + " " + msg;
	    mhead = (mhead + 1) % M;
	    if(mcount < M)
		mcount++;
	}
    }

    private static String line(int i, long no) {
	StringBuilder buf = new StringBuilder();
	java.time.LocalTime t = java.time.Instant.ofEpochMilli(start[i]).atZone(java.time.ZoneId.systemDefault()).toLocalTime();
	buf.append(String.format("  frame %d at %s: %.1f ms after %d ms of no drawing, %d drawing and %d loading commands", no, t, total[i] / 1e6, idle[i] / 1000000, cmds[i], loads[i]));
	buf.append(" (");
	boolean f = true;
	for(int s = 0; s < SHORT.length; s++) {
	    if(dur[i][s] < 100000)
		continue;
	    if(!f)
		buf.append(", ");
	    f = false;
	    buf.append(String.format("%s %.1f", SHORT[s], dur[i][s] / 1e6));
	}
	buf.append(")");
	if(failed[i])
	    buf.append(" FAILED");
	return(buf.toString());
    }

    /* The newest frame on record, as one line. */
    public static String last() {
	synchronized(FrameTrace.class) {
	    if(count == 0)
		return("no frame on record");
	    return(line((head + N - 1) % N, frameno - 1).trim());
	}
    }

    /* Writes the newest n frames on record, oldest first, and the driver's latest messages. */
    public static void dump(PrintStream out, int n) {
	synchronized(FrameTrace.class) {
	    n = Math.min(n, count);
	    out.println("  graphics record, the last " + n + " frames (times in ms; ans = reading answers, load = textures/buffers/programs, finish = waiting for the card):");
	    for(int k = n; k > 0; k--)
		out.println(line((head + N - k) % N, frameno - k));
	    if(mcount > 0) {
		out.println("  the graphics driver's latest messages:");
		for(int k = mcount; k > 0; k--)
		    out.println("    " + msgs[(mhead + M - k) % M]);
	    }
	    out.flush();
	}
    }
}
