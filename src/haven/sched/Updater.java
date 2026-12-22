package haven.sched;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/*
 * git pull, Ant build and restart of the Scheduler. A copy made by the
 * installer is updated by running it with --update --no-launch.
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

    /* Ant: on the PATH, in the client's tools\ (Update.bat), or the installer's runtime\. */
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

    /* JDK for Ant: the running one if it has a compiler, else the installer's, else JAVA_HOME. */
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
	if(!Files.isDirectory(dir.resolve(".git"))) {
	    if(Files.exists(installer(dir)))
		return(viainstaller(dir));
	    return(new Result(false, false, dir + " isn't a git checkout and has no MarioClient.exe beside it; update it with Update.bat instead"));
	}
	return(gitupdate(dir));
    }

    /* The beta checkout (setting "betaclient"): it must be a git checkout on the beta branch. */
    public static Result betaupdate(Path dir) {
	if(!Files.isDirectory(dir.resolve(".git")) || !Files.exists(dir.resolve("Scheduler.bat")))
	    return(new Result(false, false, dir + " isn't a git checkout of the client"));
	try {
	    String br = run(dir, null, 1, "git", "rev-parse", "--abbrev-ref", "HEAD");
	    if(!br.equals("beta"))
		return(new Result(false, false, dir + " is on the branch " + br + ", not beta"));
	} catch(Exception e) {
	    return(new Result(false, false, e.getMessage()));
	}
	return(gitupdate(dir));
    }

    /* The stable folder (setting "stableclient"): an installer copy, or a git checkout on the bot branch. */
    public static Result stableupdate(Path dir) {
	if(!Files.exists(dir.resolve("Scheduler.bat")))
	    return(new Result(false, false, dir + " isn't a client folder"));
	if(!Files.isDirectory(dir.resolve(".git"))) {
	    if(Files.exists(installer(dir)))
		return(viainstaller(dir));
	    return(new Result(false, false, dir + " isn't a git checkout and has no MarioClient.exe beside it"));
	}
	try {
	    String br = run(dir, null, 1, "git", "rev-parse", "--abbrev-ref", "HEAD");
	    if(!br.equals("bot"))
		return(new Result(false, false, dir + " is on the branch " + br + ", not bot"));
	} catch(Exception e) {
	    return(new Result(false, false, e.getMessage()));
	}
	return(gitupdate(dir));
    }

    private static Result gitupdate(Path dir) {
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

    static Path installer(Path dir) {
	return(dir.toAbsolutePath().getParent().resolve("MarioClient.exe"));
    }

    /* The commit the installer last built (client\.mario-commit), or null. */
    static String stamp(Path dir) {
	try {
	    String s = new String(Files.readAllBytes(dir.resolve(".mario-commit")), StandardCharsets.US_ASCII).trim();
	    return(s.isEmpty() ? null : s);
	} catch(IOException e) {
	    return(null);
	}
    }

    private static String shortid(String sha) {
	return((sha == null) ? "?" : sha.substring(0, Math.min(7, sha.length())));
    }

    /*
     * An installer copy: MarioClient.exe --update --no-launch replaces the
     * source with the branch's latest commit and builds it, keeping bin and
     * lib if the build fails. Its input is closed, so an error doesn't wait
     * for Enter. The commit stamp is written only after a good build.
     */
    private static Result viainstaller(Path dir) {
	String before = stamp(dir);
	String out;
	try {
	    Process p = new ProcessBuilder(installer(dir).toString(), "--update", "--no-launch")
		.directory(dir.toAbsolutePath().getParent().toFile()).redirectErrorStream(true).start();
	    p.getOutputStream().close();
	    ByteArrayOutputStream buf = new ByteArrayOutputStream();
	    Thread rd = new Thread(() -> {
		    try(InputStream in = p.getInputStream()) {
			in.transferTo(buf);
		    } catch(IOException e) {
		    }
		});
	    rd.start();
	    if(!p.waitFor(20, TimeUnit.MINUTES)) {
		p.destroyForcibly();
		return(new Result(false, false, "MarioClient.exe took too long"));
	    }
	    rd.join(5000);
	    out = buf.toString(StandardCharsets.UTF_8).trim();
	    if(p.exitValue() != 0)
		return(new Result(false, false, "MarioClient.exe failed:\n" + last(out, 15)));
	} catch(Exception e) {
	    return(new Result(false, false, "MarioClient.exe: " + e.getMessage()));
	}
	String after = stamp(dir);
	if(out.contains("build failed") || out.contains("Could not check for updates"))
	    return(new Result(false, false, last(out, 15)));
	if((after == null) || after.equals(before))
	    return(new Result(true, false, "Already up to date (" + shortid(after) + "); rebuilt."));
	return(new Result(true, true, "Updated " + shortid(before) + " -> " + shortid(after) + " (installed copy)."));
    }

    /*
     * Starts the Scheduler again on the new build and ends this one: the
     * new one starts a few seconds after this one has let go of its jar
     * (Scheduler.bat copies the build over it).
     */
    /*
     * Runs dir's Scheduler.bat a few seconds from now, by its full path, from a cmd that outlives
     * this process. A "start" chain does not run the script when started from Java.
     */
    private static void startlater(Path dir) throws IOException {
	String bat = dir.toAbsolutePath().resolve("Scheduler.bat").toString();
	new ProcessBuilder("cmd", "/c", "ping -n 6 127.0.0.1 >nul & call \"" + bat + "\" --minimized")
	    .directory(dir.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
	    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    public static void restart(SchedData d, String note) {
	Path dir = Launcher.clientdir(d);
	try {
	    Files.write(SchedData.dir().resolve("restarted.txt"), note.getBytes(StandardCharsets.UTF_8));
	    startlater(dir);
	} catch(IOException e) {
	    return;
	}
	System.exit(0);
    }

    /*
     * Ends every other Scheduler on this PC, whichever folder it runs from, starts the one in
     * dir a few seconds later, and ends this one. False if the new one couldn't be started.
     */
    public static boolean switchto(Path dir, String note) {
	long me = ProcessHandle.current().pid();
	/* Encoded, so no quoting reaches the command line. */
	String ps = "Get-CimInstance Win32_Process -Filter \"Name like 'java%'\" | Where-Object { $_.CommandLine -like '*haven.sched.SchedulerApp*' -and $_.ProcessId -ne " + me + " }"
	    + " | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }";
	try {
	    run(dir, null, 2, "powershell", "-NoProfile", "-EncodedCommand",
		Base64.getEncoder().encodeToString(ps.getBytes(StandardCharsets.UTF_16LE)));
	} catch(Exception e) {
	}
	try {
	    Files.write(SchedData.dir().resolve("restarted.txt"), note.getBytes(StandardCharsets.UTF_8));
	    startlater(dir);
	} catch(IOException e) {
	    return(false);
	}
	System.exit(0);
	return(true);
    }

    /* Which version this Scheduler runs: "beta", "stable", or "" for another branch. */
    static String kind(SchedData d) {
	Path dir = Launcher.clientdir(d);
	try {
	    String h = new String(Files.readAllBytes(dir.resolve(".git").resolve("HEAD")), StandardCharsets.UTF_8).trim();
	    return(h.endsWith("/beta") ? "beta" : h.endsWith("/bot") ? "stable" : "");
	} catch(IOException e) {
	    return((stamp(dir) != null) ? "stable" : "");
	}
    }

    /* Does the build in dir have the phone remote? */
    static boolean hasphone(Path dir) {
	try(java.util.zip.ZipFile z = new java.util.zip.ZipFile(dir.resolve("bin").resolve("hafen.jar").toFile())) {
	    return(z.getEntry("haven/sched/PhoneRemote.class") != null);
	} catch(IOException e) {
	    return(false);
	}
    }

    /* The build's commit, e.g. "4f732b8 Discord bot makes its own channels", or "?". */
    public static String version(SchedData d) {
	return(version(Launcher.clientdir(d)));
    }

    public static String version(Path dir) {
	if(!Files.isDirectory(dir.resolve(".git"))) {
	    String sha = stamp(dir);
	    return((sha == null) ? "?" : shortid(sha) + " (installed copy)");
	}
	try {
	    return(run(dir, null, 1, "git", "log", "-1", "--format=%h %s (%cr)"));
	} catch(Exception e) {
	    return("?");
	}
    }

    /* What the previous Scheduler said before restarting (once), or null. */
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
