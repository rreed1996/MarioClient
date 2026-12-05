package haven.sched;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

/**
 * Videos of recorded runs (owner): the client records its window at 30
 * frames a second into run-....mkv (haven.AutoRun.startrec) and lists what
 * the bot was doing and when in run-....events.txt. After the run the
 * Scheduler posts that list in the run's thread in #run-videos; the owner
 * asks for a part with !clip TIME, and gets a normal-speed clip from that
 * time, as long as fits under Discord's upload limit (no sped-up videos:
 * owner). The stills in run-....frames\ are for Claude's reviews.
 */
public class Video {
    public static final long DISCORDMAX = 9_500_000;

    /** ffmpeg: on the PATH, from winget, or in the client's tools\ffmpeg; null if none. */
    public static String ffmpeg(SchedData d) {
	String set = d.settings.getProperty("ffmpeg", "").trim();
	if(!set.isEmpty())
	    return(set);
	List<Path> c = new ArrayList<>();
	String la = System.getenv("LOCALAPPDATA");
	if(la != null)
	    c.add(Paths.get(la, "Microsoft", "WinGet", "Links", "ffmpeg.exe"));
	c.add(Launcher.clientdir(d).resolve("tools").resolve("ffmpeg").resolve("bin").resolve("ffmpeg.exe"));
	String path = System.getenv("PATH");
	if(path != null) {
	    for(String p : path.split(File.pathSeparator))
		c.add(Paths.get(p.trim(), "ffmpeg.exe"));
	}
	for(Path p : c) {
	    try {
		if(Files.isRegularFile(p))
		    return(p.toString());
	    } catch(RuntimeException e) {
	    }
	}
	return(null);
    }

    public static Path frames(Path result) {return(result.resolveSibling(result.getFileName().toString().replaceFirst("\\.txt$", "") + ".frames"));}

    private static String base(Path result) {return(result.getFileName().toString().replaceFirst("\\.txt$", ""));}
    public static Path recording(Path result) {return(result.resolveSibling(base(result) + ".mkv"));}
    public static Path events(Path result) {return(result.resolveSibling(base(result) + ".events.txt"));}
    public static Path reclog(Path result) {return(result.resolveSibling(base(result) + ".rec-log.txt"));}

    public static String time(double secs) {
	long s = (long)Math.floor(secs);
	return((s >= 3600) ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60));
    }

    /** "3:20", "1:02:03", "200" (seconds): seconds, or -1. */
    public static double parsetime(String t) {
	try {
	    double v = 0;
	    for(String p : t.trim().split(":"))
		v = v * 60 + Double.parseDouble(p);
	    return((v >= 0) ? v : -1);
	} catch(RuntimeException e) {
	    return(-1);
	}
    }

    /** "m:ss  what the bot was doing", one line per change. */
    public static List<String> eventlines(Path result) {
	List<String> ret = new ArrayList<>();
	try {
	    for(String ln : Files.readAllLines(events(result), java.nio.charset.StandardCharsets.UTF_8)) {
		int t = ln.indexOf('\t');
		if(t < 0)
		    continue;
		ret.add(time(Math.max(0, Long.parseLong(ln.substring(0, t))) / 1000.0) + "  " + ln.substring(t + 1));
	    }
	} catch(IOException | RuntimeException e) {
	}
	return(ret);
    }

    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d+):(\\d+(?:\\.\\d+)?)");
    private static final Pattern TIME = Pattern.compile("time=(\\d+):(\\d+):(\\d+(?:\\.\\d+)?)");

    private static double last(Pattern p, String s) {
	Matcher m = p.matcher(s);
	double ret = -1;
	while(m.find())
	    ret = Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60 + Double.parseDouble(m.group(3));
	return(ret);
    }

    private static String run(List<String> cmd, int minutes) throws IOException, InterruptedException {
	Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
	ByteArrayOutputStream buf = new ByteArrayOutputStream();
	Thread rd = new Thread(() -> {
		try(InputStream in = p.getInputStream()) {
		    byte[] b = new byte[8192];
		    for(int n; (n = in.read(b)) > 0;) buf.write(b, 0, n);
		} catch(IOException e) {
		}
	});
	rd.start();
	if(!p.waitFor(minutes, TimeUnit.MINUTES)) {
	    p.destroyForcibly();
	    throw(new IOException("ffmpeg took too long"));
	}
	rd.join(5000);
	return(buf.toString("UTF-8"));
    }

    /** The recording's length in seconds, or -1. */
    public static double length(String ff, Path mkv) {
	try {
	    return(last(DURATION, run(Arrays.asList(ff, "-hide_banner", "-i", mkv.toString()), 1)));
	} catch(Exception e) {
	    return(-1);
	}
    }

    public static class Clip {
	public Path file;
	public double from, to, length;
	public String error;
    }

    /*
     * A normal-speed clip of the recording from `from` (seconds) to `to`
     * (or as far as fits, to < 0), cut off at Discord's upload limit
     * (ffmpeg -fs); scaled to at most 1280 wide.
     */
    public static Clip clip(SchedData d, Path result, double from, double to) {
	Clip c = new Clip();
	c.from = from;
	String ff = ffmpeg(d);
	Path mkv = recording(result);
	if(ff == null) {
	    c.error = "ffmpeg isn't installed on the PC";
	    return(c);
	}
	if(!Files.isRegularFile(mkv)) {
	    c.error = "this run has no recording" + (Files.isRegularFile(reclog(result)) ? " (see " + reclog(result).getFileName() + ")" : "");
	    return(c);
	}
	c.length = length(ff, mkv);
	if((c.length > 0) && (from >= c.length)) {
	    c.error = "the recording is only " + time(c.length) + " long";
	    return(c);
	}
	Path out = result.resolveSibling(base(result) + ".clip.mp4");
	/* ffmpeg finishes the frames it has in hand after -fs, so the file can come out a little bigger: margin, then smaller tries. */
	for(long limit = DISCORDMAX - 800_000; limit > 4_000_000; limit -= 1_000_000) {
	    List<String> cmd = new ArrayList<>(Arrays.asList(ff, "-y", "-hide_banner", "-ss", String.format(Locale.ROOT, "%.2f", from), "-i", mkv.toString()));
	    if(to > from)
		cmd.addAll(Arrays.asList("-t", String.format(Locale.ROOT, "%.2f", to - from)));
	    cmd.addAll(Arrays.asList("-an", "-vf", "scale='min(1280,iw)':-2", "-c:v", "libx264", "-preset", "veryfast", "-crf", "27",
				     "-maxrate", "2500k", "-bufsize", "5000k", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
				     "-fs", Long.toString(limit), out.toString()));
	    try {
		String log = run(cmd, 20);
		if(!Files.isRegularFile(out) || (Files.size(out) < 1000)) {
		    c.error = "ffmpeg made no clip";
		    return(c);
		}
		if(Files.size(out) > DISCORDMAX)
		    continue;
		double got = last(TIME, log);
		c.to = from + Math.max(0, got);
		c.file = out;
		return(c);
	    } catch(Exception e) {
		c.error = "ffmpeg failed: " + e.getMessage();
		return(c);
	    }
	}
	c.error = "the clip came out too big for Discord";
	return(c);
    }
}
