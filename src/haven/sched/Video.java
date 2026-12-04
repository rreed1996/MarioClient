package haven.sched;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Videos of recorded runs (owner): the client saves stamped frames every 2
 * seconds (haven.AutoRun.frames, run-....frames\); after the run the
 * Scheduler makes, with ffmpeg:
 *  - run-....mp4: every frame at 4 a second (8x speed), kept on this PC;
 *  - run-....discord.mp4: sped up to at most 2 minutes and under Discord's
 *    upload limit, posted in #run-videos.
 * The frames stay for Claude to review.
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

    private static int count(Path dir) {
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "f*.jpg")) {
	    int n = 0;
	    for(Path p : ds) n++;
	    return(n);
	} catch(IOException e) {
	    return(0);
	}
    }

    private static boolean encode(String ff, Path dir, double fps, String bitrate, Path out) {
	List<String> cmd = new ArrayList<>(Arrays.asList(ff, "-y", "-hide_banner", "-loglevel", "error",
							 "-framerate", String.format(Locale.ROOT, "%.3f", fps), "-i", dir.resolve("f%05d.jpg").toString(),
							 "-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "veryfast", "-movflags", "+faststart"));
	if(bitrate != null)
	    cmd.addAll(Arrays.asList("-vf", "scale='min(960,iw)':-2", "-b:v", bitrate, "-maxrate", bitrate, "-bufsize", bitrate));
	else
	    cmd.addAll(Arrays.asList("-crf", "23"));
	cmd.add(out.toString());
	try {
	    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(dir.resolveSibling("ffmpeg-log.txt").toFile()).start();
	    if(!p.waitFor(20, TimeUnit.MINUTES)) {
		p.destroyForcibly();
		return(false);
	    }
	    return((p.exitValue() == 0) && Files.exists(out));
	} catch(Exception e) {
	    return(false);
	}
    }

    /** Makes both videos for a run; returns the Discord one, or null (no frames, no ffmpeg, or it failed). */
    public static Path make(SchedData d, Path result) {
	Path dir = frames(result);
	int n = count(dir);
	if(n < 2)
	    return(null);
	String ff = ffmpeg(d);
	if(ff == null)
	    return(null);
	String base = result.getFileName().toString().replaceFirst("\\.txt$", "");
	encode(ff, dir, 4, null, result.resolveSibling(base + ".mp4"));
	/* For Discord: at most 2 minutes, bit rate to stay under the limit. */
	double secs = Math.min(120, Math.max(5, n / 4.0));
	double fps = Math.max(4, n / secs);
	secs = n / fps;
	Path out = result.resolveSibling(base + ".discord.mp4");
	for(double share = 0.85; share > 0.3; share -= 0.2) {
	    long kbps = Math.max(150, Math.min(2500, (long)(DISCORDMAX * 8 * share / secs / 1000)));
	    if(!encode(ff, dir, fps, kbps + "k", out))
		return(null);
	    try {
		if(Files.size(out) <= DISCORDMAX)
		    return(out);
	    } catch(IOException e) {
		return(null);
	    }
	}
	return(null);
    }
}
