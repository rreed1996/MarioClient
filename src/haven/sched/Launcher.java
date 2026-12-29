package haven.sched;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/*
 * Starts the client for a run with the mario.* properties (haven.AutoRun)
 * and waits for the result.
 */
public class Launcher {
    public static class Result {
	public final boolean ok;
	public final String log;
	public String msg;
	public String file = "";
	/* How many the run gathered for an order ("MADE: N" in the result), -1 if not said. */
	public int made = -1;
	/* What the run used up ("USED: logs=9 milk=12.40"), for an order's cost. */
	public final Map<String, Double> used = new TreeMap<>();
	/* How many more the item's storage takes ("ROOM: N"), 0 when it is full, -1 if not said. */
	public int room = -1;
	/* The bot asked for its schedule to be paused ("PAUSE: why"), else null. */
	public String pause = null;
	/* A long job that ended early to make way for another job ("YIELD:"): it starts again after. */
	public boolean yielded = false;
	Result(boolean ok, String msg, String log) {this.ok = ok; this.msg = msg; this.log = log;}
    }

    /* Is s a run of an order to fill the storage? */
    private static boolean fills(SchedData d, SchedData.Schedule s) {
	if(!s.tag.startsWith("order:"))
	    return(false);
	SchedData.Order o = d.order(Integer.parseInt(s.tag.split(":")[1]));
	return((o != null) && o.fill);
    }

    /* The client's errors kept with this run (client-err-N.txt is written over by the schedule's next run). */
    private static void keeperr(Path runs, SchedData.Schedule s, Path result) {
	try {
	    Path err = runs.resolve("client-err-" + s.id + ".txt");
	    if(Files.isRegularFile(err) && (Files.size(err) > 0))
		Files.copy(err, runs.resolve(result.getFileName().toString().replaceFirst("\\.txt$", "") + ".err.txt"), StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	}
    }

    /* The client folder: the one holding bin\hafen.jar (setting "client", else found from this jar). */
    public static Path clientdir(SchedData d) {
	String s = d.settings.getProperty("client", "");
	if(!s.isEmpty())
	    return(Paths.get(s));
	try {
	    Path jar = Paths.get(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
	    Path bin = Files.isDirectory(jar) ? jar : jar.getParent();
	    return(bin.getParent());
	} catch(Exception e) {
	    return(Paths.get(".").toAbsolutePath());
	}
    }

    /* Setting "hidden" (on unless "off"): background games open no window and play no sound. */
    public static boolean hidden(SchedData d) {
	return(!"off".equals(d.settings.getProperty("hidden", "on").trim()));
    }

    /*
     * Hidden runs get Windows' "below normal" priority: a game being played, or anything else in use, gets
     * the processor first and the bots take what is left. Setting "priority" = normal turns it off.
     */
    static void lowprio(SchedData d, Process p) {
	if(!hidden(d) || "normal".equals(d.settings.getProperty("priority", "low").trim()))
	    return;
	if(!System.getProperty("os.name", "").toLowerCase().contains("win"))
	    return;
	try {
	    new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command",
			       "(Get-Process -Id " + p.pid() + ").PriorityClass = 'BelowNormal'")
		.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
	} catch(IOException | RuntimeException e) {
	}
    }

    private static long laststart = 0;

    /*
     * A client works the processor hard for its first minute (logging in, loading the map). Runs due at the
     * same moment are started one after the other, "startgap" seconds apart (setting, 60; 0 for none), so
     * those bursts don't pile up; each waits its turn in the order it asked.
     */
    static void stagger(SchedData d) throws InterruptedException {
	long gap;
	try {
	    gap = Math.max(0, Math.min(600, Long.parseLong(d.settings.getProperty("startgap", "60").trim()))) * 1000;
	} catch(NumberFormatException e) {
	    gap = 60000;
	}
	long wait;
	synchronized(Launcher.class) {
	    long now = System.currentTimeMillis();
	    long at = Math.max(now, laststart + gap);
	    laststart = at;
	    wait = at - now;
	}
	if(wait > 0)
	    Thread.sleep(wait);
    }

    /* The Java to start the client with: setting "java", else the one running the Scheduler. */
    public static String java(SchedData d) {
	String s = d.settings.getProperty("java", "");
	if(!s.isEmpty())
	    return(s);
	Path home = Paths.get(System.getProperty("java.home"), "bin");
	Path jw = home.resolve("javaw.exe"), j = home.resolve("java.exe"), u = home.resolve("java");
	return(Files.exists(jw) ? jw.toString() : Files.exists(j) ? j.toString() : u.toString());
    }

    /*
     * Starts the game for playing by hand (Launch button), as
     * Update.bat does: from a copy, bin\hafen-run.jar, so a rebuild can't
     * break the running game; output to client.log / client-error.log.
     * Returns null when started, else why not.
     */
    public static String play(SchedData d) {
	Path dir = clientdir(d);
	Path built = dir.resolve("bin").resolve("hafen.jar");
	Path jar = dir.resolve("bin").resolve("hafen-run.jar");
	if(!Files.exists(built))
	    return("client not found in " + dir + " (set it under Settings)");
	try {
	    Files.copy(built, jar, StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	    /* In use by a game already open: start another from the same copy. */
	    if(!Files.exists(jar))
		jar = built;
	}
	try {
	    ProcessBuilder pb = new ProcessBuilder(java(d), "-Xmx2g", "-Dsun.java2d.uiScale.enabled=false", "-jar", jar.toString()).directory(dir.toFile());
	    pb.redirectOutput(dir.resolve("client.log").toFile());
	    pb.redirectError(dir.resolve("client-error.log").toFile());
	    pb.start();
	    return(null);
	} catch(IOException e) {
	    return("couldn't start the client: " + e.getMessage());
	}
    }

    /*
     * A test of drawing through Direct3D (Mesa) instead of the graphics card's OpenGL driver: the file
     * gldir.txt in the Scheduler's folder names the folder holding Mesa's opengl32.dll on its first line;
     * a second line may list the schedule numbers it is for (commas), else every scheduled run. Read at
     * each start, so removing the file ends the test. Games played by hand never use it.
     */
    static String gldir(SchedData.Schedule s) {
	try {
	    Path f = SchedData.dir().resolve("gldir.txt");
	    if(!Files.exists(f))
		return(null);
	    List<String> ls = Files.readAllLines(f);
	    if(ls.isEmpty() || ls.get(0).trim().isEmpty())
		return(null);
	    Path dir = Paths.get(ls.get(0).trim());
	    if(!Files.exists(dir.resolve("opengl32.dll")))
		return(null);
	    if((ls.size() > 1) && !ls.get(1).trim().isEmpty()) {
		boolean mine = false;
		for(String id : ls.get(1).split(","))
		    mine |= id.trim().equals(Integer.toString(s.id));
		if(!mine)
		    return(null);
	    }
	    return(dir.toAbsolutePath().toString());
	} catch(Exception e) {
	    return(null);
	}
    }

    public static Result run(SchedData d, SchedData.Schedule s) {
	SchedData.Account a = d.account(s.account);
	if(a == null)
	    return(new Result(false, "no account called " + s.account, ""));
	if((a.token == null) || a.token.isEmpty())
	    return(new Result(false, "account " + a.name + " has no login token", ""));
	Path dir = clientdir(d);
	/*
	 * Each run uses a fresh copy of the latest build, so a rebuild can't break
	 * a running game.
	 */
	Path built = dir.resolve("bin").resolve("hafen.jar");
	if(!Files.exists(built))
	    return(new Result(false, "client not found in " + dir + " (set it under Settings)", ""));
	/* One jar copy per schedule, since a copy in use can't be replaced. */
	Path jar = dir.resolve("bin").resolve("hafen-auto-" + s.id + ".jar");
	try {
	    Files.copy(built, jar, StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	    if(!Files.exists(jar))
		jar = built;
	}
	Path runs = SchedData.dir().resolve("runs");
	Path result = runs.resolve("run-" + System.currentTimeMillis() + ".txt");
	Path tok = null;
	try {
	    stagger(d);
	    /* A request to step aside left from an earlier run of this number isn't for this one. */
	    Files.deleteIfExists(haven.bot.Store.dir().resolve(haven.bot.Notify.forrun(haven.bot.Notify.YIELDREQ, Integer.toString(s.id))));
	    tok = Files.createTempFile(runs, "t", ".tmp");
	    Files.write(tok, Arrays.asList(a.user, a.token));
	    List<String> cmd = new ArrayList<>(Arrays.asList(java(d), "-Xmx2g",
							     /* Java sizes its memory-cleaning threads for every processor thread (13 on a 16-thread PC);
							      * a bot's 2 GB needs two. Fewer short bursts on all cores while several bots and a game run. */
							     "-XX:+IgnoreUnrecognizedVMOptions", "-XX:ParallelGCThreads=2", "-XX:ConcGCThreads=1",
							     /* The game's tick hands its work out to a pool of one thread per processor thread; measured on a
							      * bot, waking those 14 cost more than the work itself (a quarter of the bot's processor time). */
							     "-Djava.util.concurrent.ForkJoinPool.common.parallelism=2",
							     "-Dsun.java2d.uiScale.enabled=false",
							     "-Dmario.autorun=1",
							     "-Dmario.tokenfile=" + tok,
							     "-Dmario.char=" + s.chr,
							     /* Schedule id, for its own stop and screenshot requests (Notify.forrun). */
							     "-Dmario.sched=" + s.id,
							     /* Base64: quotes in a job (field="Qual Flax Field") broke the Windows command line. */
							     "-Dmario.job64=" + Base64.getUrlEncoder().encodeToString(s.job.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
							     "-Dmario.result=" + result,
							     "-Dmario.maxmin=" + s.limit,
							     /* Order runs: the bot stops in time to store everything before the window ends. */
							     "-Dmario.until=" + s.until,
							     /* Order runs: the order number (their items never go to Overflow). */
							     "-Dmario.order=" + (s.tag.startsWith("order:") ? s.tag.split(":")[1] : ""),
							     /* An order to fill the storage: the bot goes on until it is full. */
							     "-Dmario.fill=" + (fills(d, s) ? "1" : "0"),
							     /* Order runs: the milk the Drinking hubs must hold (Orders tab), 0 for no check. */
							     "-Dmario.milkmin=" + (s.tag.startsWith("order:") ? d.settings.getProperty("milkmin", "0").trim() : "0"),
							     /* The schedule's interval in minutes, kept with each quality tile record (TileLog). */
							     "-Dmario.every=" + ((s.temp || (SchedData.everymin(s.when) <= 0)) ? "" : Long.toString(SchedData.everymin(s.when))),
							     "-Dmario.record=" + (s.record ? "1" : "0"),
							     "-Dmario.hidden=" + (hidden(d) ? "1" : "0"),
							     /* Recorded runs: the client records its window with ffmpeg (AutoRun.startrec). */
							     "-Dmario.ffmpeg=" + ((s.record && (Video.ffmpeg(d) != null)) ? Video.ffmpeg(d) : ""),
							     "-jar", jar.toString()));
	    String gl = gldir(s);
	    if(gl != null)
		cmd.add(1, "-Dmario.gldir=" + gl);
	    /* A file gldebug.txt in the Scheduler's folder: the runs also ask the graphics driver for its own messages. */
	    if(Files.exists(SchedData.dir().resolve("gldebug.txt")))
		cmd.add(1, "-Dmario.gldebug=1");
	    ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile());
	    if(gl != null)
		pb.environment().put("GALLIUM_DRIVER", "d3d12");
	    pb.redirectOutput(runs.resolve("client-out-" + s.id + ".txt").toFile());
	    pb.redirectError(runs.resolve("client-err-" + s.id + ".txt").toFile());
	    Process p = pb.start();
	    lowprio(d, p);
	    /* The client ends itself; give it the limit plus a margin. */
	    if(!p.waitFor(s.limit + 10, TimeUnit.MINUTES)) {
		p.destroyForcibly();
		p.waitFor(10, TimeUnit.SECONDS);
		keeperr(runs, s, result);
		return(new Result(false, "the client didn't close in time and was ended", readlog(result)));
	    }
	    keeperr(runs, s, result);
	    Path closed = runs.resolve("closed-" + s.id + ".txt");
	    if(!Files.exists(result) && Files.exists(closed)) {
		Files.deleteIfExists(closed);
		return(new Result(false, "closed from Discord (!close)", ""));
	    }
	    Files.deleteIfExists(closed);
	    if(!Files.exists(result))
		return(new Result(false, "the client closed without a result (exit code " + p.exitValue() + "; see runs/client-err-" + s.id + ".txt)", ""));
	    String log = readlog(result);
	    String first = log.split("\n", 2)[0];
	    Result r = new Result(first.startsWith("OK"), first.replaceFirst("^(OK|FAILED): ?", ""), log);
	    r.file = result.getFileName().toString();
	    java.util.regex.Matcher mm = java.util.regex.Pattern.compile("(?m)^MADE: (\\d+)\\s*$").matcher(log);
	    if(mm.find())
		r.made = Integer.parseInt(mm.group(1));
	    java.util.regex.Matcher rm = java.util.regex.Pattern.compile("(?m)^ROOM: (\\d+)\\s*$").matcher(log);
	    if(rm.find())
		r.room = Integer.parseInt(rm.group(1));
	    java.util.regex.Matcher pm = java.util.regex.Pattern.compile("(?m)^PAUSE: (.*)$").matcher(log);
	    if(pm.find())
		r.pause = pm.group(1).trim();
	    r.yielded = java.util.regex.Pattern.compile("(?m)^YIELD: ").matcher(log).find();
	    java.util.regex.Matcher um = java.util.regex.Pattern.compile("(?m)^USED: (.*)$").matcher(log);
	    if(um.find())
		SchedData.Order.parseused(um.group(1), r.used);
	    return(r);
	} catch(IOException e) {
	    return(new Result(false, "couldn't start the client: " + e.getMessage(), ""));
	} catch(InterruptedException e) {
	    return(new Result(false, "the Scheduler was closed during the run", ""));
	} finally {
	    if(tok != null) {
		try {
		    Files.deleteIfExists(tok);
		} catch(IOException e) {
		}
	    }
	}
    }

    /*
     * One-time login with user name and password, passed in a file the client
     * deletes. The client saves its token and reports the characters.
     */
    public static Result login(SchedData d, String user, String pass) {
	return(oneshot(d, "-Dmario.loginfile=", Arrays.asList(user, pass), false));
    }

    /*
     * Lists an account's characters with its login token (the Scheduler's
     * "Find characters"): the client logs in, reports the characters and
     * closes. Result message: "characters: A, B" on success.
     */
    public static Result listchars(SchedData d, String user, String token) {
	return(oneshot(d, "-Dmario.tokenfile=", Arrays.asList(user, token), true));
    }

    private static Result oneshot(SchedData d, String fileprop, List<String> lines, boolean list) {
	Path dir = clientdir(d);
	Path built = dir.resolve("bin").resolve("hafen.jar");
	if(!Files.exists(built))
	    return(new Result(false, "client not found in " + dir, ""));
	Path jar = dir.resolve("bin").resolve("hafen-login.jar");
	try {
	    Files.copy(built, jar, StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	    jar = built;
	}
	Path runs = SchedData.dir().resolve("runs");
	Path result = runs.resolve("login-" + System.currentTimeMillis() + ".txt");
	Path lf = null;
	try {
	    lf = Files.createTempFile(runs, "l", ".tmp");
	    Files.write(lf, lines);
	    List<String> cmd = new ArrayList<>(Arrays.asList(java(d), "-Xmx1g", "-Dsun.java2d.uiScale.enabled=false", "-Dmario.autorun=1",
							     fileprop + lf, "-Dmario.result=" + result, "-Dmario.record=0", "-Dmario.maxmin=5",
							     "-Dmario.hidden=" + (hidden(d) ? "1" : "0")));
	    if(list)
		cmd.add("-Dmario.list=1");
	    cmd.addAll(Arrays.asList("-jar", jar.toString()));
	    ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile());
	    pb.redirectOutput(runs.resolve("login-out.txt").toFile());
	    pb.redirectError(runs.resolve("login-err.txt").toFile());
	    Process p = pb.start();
	    if(!p.waitFor(8, TimeUnit.MINUTES)) {
		p.destroyForcibly();
		return(new Result(false, "the client didn't finish logging in", ""));
	    }
	    if(!Files.exists(result))
		return(new Result(false, "the client closed without a result (see runs/login-err.txt)", ""));
	    String first = readlog(result).split("\n", 2)[0];
	    Files.deleteIfExists(result);
	    Files.deleteIfExists(Paths.get(result.toString().replaceFirst("\\.txt$", "") + ".png"));
	    return(new Result(first.startsWith("OK"), first.replaceFirst("^(OK|FAILED): ?", ""), ""));
	} catch(IOException e) {
	    return(new Result(false, "couldn't start the client: " + e.getMessage(), ""));
	} catch(InterruptedException e) {
	    return(new Result(false, "interrupted", ""));
	} finally {
	    if(lf != null) {
		try {
		    Files.deleteIfExists(lf);
		} catch(IOException e) {
		}
	    }
	}
    }

    private static String readlog(Path p) {
	try {
	    return(new String(Files.readAllBytes(p), "UTF-8"));
	} catch(IOException e) {
	    return("");
	}
    }
}
