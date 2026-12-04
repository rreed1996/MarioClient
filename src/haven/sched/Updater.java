package haven.sched;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Updates the client from the Scheduler (owner: "!update" in Discord, so
 * changes pushed from Claude Code can be tested without being at the
 * computer): git pull, build with Ant, and restart the Scheduler on the new
 * build. Scheduled runs pick up the new build by themselves (Launcher
 * copies bin\hafen.jar before each run). A failed build leaves everything
 * as it was. Only for a git checkout of the client.
 */
public class Updater {
    public static class Result {
	public final boolean ok, changed;
	public final String msg;
	Result(boolean ok, boolean changed, String msg) {this.ok = ok; this.changed = changed; this.msg = msg;}
    }

    private static String run(Path dir, Map<String, String> env, long mins, String... cmd) throws IOException, InterruptedException {
	ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
	if(env != null)
	    pb.environment().putAll(env);
	Process p = pb.start();
	ByteArrayOutputStream out = new ByteArrayOutputStream();
	Thread rd = new Thread(() -> {
		try(InputStream in = p.getInputStream()) {
		    in.transferTo(out);
		} catch(IOException e) {
		}
	    });
	rd.start();
	if(!p.waitFor(mins, TimeUnit.MINUTES)) {
	    p.destroyForcibly();
	    throw(new IOException(String.join(" ", cmd) + " took too long"));
	}
	rd.join(5000);
	String s = out.toString(StandardCharsets.UTF_8);
	if(p.exitValue() != 0)
	    throw(new IOException(String.join(" ", cmd) + " failed:\n" + last(s, 25)));
	return(s.trim());
    }

    private static String last(String s, int lines) {
	String[] l = s.split("\r?\n");
	return(String.join("\n", Arrays.copyOfRange(l, Math.max(0, l.length - lines), l.length)));
    }

    /** Ant: on the PATH, in the client's tools\ (Update.bat), or the installer's runtime\. */
    static String ant(Path dir) {
	for(Path base : new Path[] {dir.resolve("tools"), dir.resolve("runtime"), dir.getParent().resolve("runtime")}) {
	    try(DirectoryStream<Path> ds = Files.newDirectoryStream(base, "*ant*")) {
		for(Path p : ds) {
		    Path bat = p.resolve("bin").resolve("ant.bat");
		    if(Files.exists(bat))
			return(bat.toString());
		}
	    } catch(IOException | RuntimeException e) {
	    }
	}
	return("ant");
    }

    /** A JDK for Ant: the one running the Scheduler if it can compile, else the installer's, else JAVA_HOME as it is. */
    static Map<String, String> javaenv(Path dir) {
	Map<String, String> env = new HashMap<>();
	List<Path> cands = new ArrayList<>(Arrays.asList(Paths.get(System.getProperty("java.home")),
							 dir.resolve("runtime").resolve("jdk"), dir.getParent().resolve("runtime").resolve("jdk")));
	for(Path h : cands) {
	    if(Files.exists(h.resolve("bin").resolve("javac.exe")) || Files.exists(h.resolve("bin").resolve("javac"))) {
		env.put("JAVA_HOME", h.toString());
		break;
	    }
	}
	return(env);
    }

    public static Result update(SchedData d) {
	Path dir = Launcher.clientdir(d);
	if(!Files.isDirectory(dir.resolve(".git")))
	    return(new Result(false, false, dir + " isn't a git checkout; update it with MarioClient.exe or Update.bat instead"));
	try {
	    String before = run(dir, null, 1, "git", "rev-parse", "--short", "HEAD");
	    run(dir, null, 5, "git", "pull", "--ff-only");
	    String after = run(dir, null, 1, "git", "rev-parse", "--short", "HEAD");
	    String what = before.equals(after) ? "" : run(dir, null, 1, "git", "log", "--format=%h %s", before + ".." + after);
	    run(dir, javaenv(dir), 15, "cmd", "/c", ant(dir), "-q");
	    if(before.equals(after))
		return(new Result(true, false, "Already up to date (" + after + "); rebuilt."));
	    return(new Result(true, true, "Updated " + before + " -> " + after + ":\n" + what));
	} catch(Exception e) {
	    return(new Result(false, false, e.getMessage()));
	}
    }

    /**
     * Starts the Scheduler again on the new build and ends this one: the
     * new one starts a few seconds after this one has let go of its jar
     * (Scheduler.bat copies the build over it).
     */
    public static void restart(SchedData d, String note) {
	Path dir = Launcher.clientdir(d);
	try {
	    Files.write(SchedData.dir().resolve("restarted.txt"), note.getBytes(StandardCharsets.UTF_8));
	    new ProcessBuilder("cmd", "/c", "start", "\"\"", "/min", "cmd", "/c",
			       "ping -n 6 127.0.0.1 >nul & call Scheduler.bat --minimized")
		.directory(dir.toFile()).start();
	} catch(IOException e) {
	    return;
	}
	System.exit(0);
    }

    /** The build's commit, e.g. "4f732b8 Discord bot makes its own channels", or "?". */
    public static String version(SchedData d) {
	try {
	    return(run(Launcher.clientdir(d), null, 1, "git", "log", "-1", "--format=%h %s (%cr)"));
	} catch(Exception e) {
	    return("?");
	}
    }

    /** What the previous Scheduler said before restarting (once), or null. */
    public static String restarted() {
	Path p = SchedData.dir().resolve("restarted.txt");
	try {
	    if(!Files.exists(p))
		return(null);
	    String s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
	    Files.delete(p);
	    return(s);
	} catch(IOException e) {
	    return(null);
	}
    }
}
