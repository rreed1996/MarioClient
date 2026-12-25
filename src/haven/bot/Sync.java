package haven.bot;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.prefs.*;
import haven.sched.Json;

/*
 * Optional sync of the bot files and preferences through a Supabase table
 * (kv: scope, profile, key, value, deleted, updated_at). Each record has
 * its own change time and the later change wins; deletions are kept as
 * markers. Fetched and merged at start, writes are queued while offline.
 * Settings are in sync.properties and are not synced, nor are login tokens.
 *
 * Live sync, once etc/sync/setup.sql has been run in the database: the
 * database numbers every change in the order it arrived (rev) and stamps
 * its time. Every game and Scheduler asks for the changes after the last
 * number it has, every 20 seconds, and the files that changed are read again
 * in the running program. The programs on one computer share the state and
 * the queue files under a lock file.
 */
public class Sync {
    /* What is synced */

    /* Bot files synced (by name or prefix). */
    static boolean synced(String file) {
	return(file.equals("areas.txt") || file.startsWith("nav-") || file.equals("scenarios.txt") || file.equals("dumplist.txt")
	       || file.equals("swilllist.txt") || file.equals("cropitems.txt") || file.equals("fulllooks.txt") || file.equals("hitboxes.txt")
	       || file.equals("botbar.txt") || file.startsWith("beltbots-") || file.startsWith("equipsets-") || file.startsWith("schedule")
	       || file.equals(Cookbook.FILE) || file.equals(Cookbook.NOTES) || file.equals(GameFacts.FILE)
	       || file.equals(Ledger.ITEMS) || file.equals(Ledger.ICONS) || file.equals(Ledger.STOCK) || file.equals(PileWatch.FILE) || file.equals(Ledger.CHARS)
	       || file.startsWith("hist-") || file.equals(Herds.FILE) || file.equals(Lineage.NAMES) || file.equals(Footprints.FILE) || file.equals(Trees.FILE)
	       || file.equals(RecipeGroups.FILE) || file.equals(BuildGroups.FILE) || file.equals(Market.FILE)
	       || file.equals(Danger.FILE) || file.equals(ToolLib.FILE));
    }

    /* Files of what the client learned from play, which the phone app can delete from. */
    private static final Set<String> LEARNED = new HashSet<>(Arrays.asList(Trees.FILE, ToolLib.FILE, Crops.FILE, FullLooks.FILE, Hitboxes.FILE, Footprints.FILE,
	RecipeGroups.FILE, BuildGroups.FILE, Cookbook.FILE, Ledger.ITEMS, Ledger.ICONS, Construction.FILE, TreeFall.FILE, Travel.COSTS, haven.bot.scripts.Animals.PRODUCTS));

    static boolean learned(String file) {return(LEARNED.contains(file));}

    /* Options never synced: logins and machine-specific things. */
    static final String[] PREFSKIP = {"savedtoken-", "lasttoken-", "saved-tokens", "loginname", "token-id", "mapfile", "newsfeed-seen", "sync-"};
    /* Options per profile (computer kind): window places, HUD, display. */
    static final String[] PREFPROFILE = {"hud-", "wndc-", "wndsz-", "wndvis-", "mainwnd", "uiscale", "chatsize", "chatvis", "compact-map", "camargs",
					 "defcam", "mc-night", "mc-viewdist", "dynres-pv", "audiobuf", "sfxvol", "bgmen", "makewndc", "mc-wheelinv", "mc-runzoom-"};

    static boolean prefsynced(String k) {
	for(String s : PREFSKIP)
	    if(k.startsWith(s)) return(false);
	return(true);
    }

    static boolean prefprofile(String k) {
	for(String s : PREFPROFILE)
	    if(k.startsWith(s)) return(true);
	return(false);
    }

    /* Records */

    /* Record key of a file line. null: belongs to the previous record. "*": the file is one record. */
    static String key(String file, String ln) {
	if(file.equals("areas.txt")) {
	    String[] p = ln.split("\t", -1);
	    return(p[0].equals("#folder") ? ("folder:" + ((p.length > 1) ? p[1] : "")) : ("area:" + p[0]));
	}
	if(file.startsWith("nav-")) {
	    String[] p = ln.split(" ", -1);
	    if(p[0].equals("N") && (p.length > 1)) return("N:" + p[1]);
	    if(ln.startsWith("S\t")) {
		String[] f = ln.split("\t", -1);
		return("S:" + ((f.length > 1) ? f[1] : ""));
	    }
	    if(ln.startsWith("D\t")) return("D:" + ln.substring(2));
	    if(p[0].equals("M") && (p.length > 1)) return("M:" + p[1]);
	    if(p[0].equals("K") && (p.length > 1)) return("K:" + ln.substring(2));
	    if((p[0].equals("W") || p[0].equals("P") || p[0].equals("Q")) && (p.length > 2)) return("E:" + p[1] + ":" + p[2] + ":" + (p[0].equals("W") ? "w" : "p"));
	    return("L:" + ln);
	}
	if(file.equals("scenarios.txt")) {
	    String[] p = ln.split("\t", -1);
	    if(p[0].equals("scenario") && (p.length > 1)) return("S:" + p[1]);
	    return(null);
	}
	if(file.equals("dumplist.txt") || file.equals("swilllist.txt")) {
	    int i = ln.indexOf('|');
	    return((i < 0) ? ln : ln.substring(0, i));
	}
	if(file.equals("cropitems.txt") || file.startsWith("beltbots-") || file.startsWith("equipsets-") || file.equals(Cookbook.FILE) || file.equals(Cookbook.NOTES)
	   || file.equals(Ledger.ITEMS) || file.equals(Ledger.ICONS) || file.equals(Ledger.STOCK) || file.equals(PileWatch.FILE) || file.equals(Ledger.CHARS) || file.startsWith("hist-")
	   || file.equals(Lineage.NAMES) || file.equals(Trees.FILE) || file.equals(RecipeGroups.FILE) || file.equals(BuildGroups.FILE) || file.equals(Market.FILE)
	   || file.equals(ToolLib.FILE) || file.equals(Construction.FILE) || file.equals(Travel.COSTS) || file.equals(haven.bot.scripts.Animals.PRODUCTS)) {
	    int i = ln.indexOf('\t');
	    return((i < 0) ? ln : ln.substring(0, i));
	}
	if(file.equals("hitboxes.txt") || file.equals(Footprints.FILE) || file.equals(TreeFall.FILE) || file.startsWith("schedule")) {
	    int i = ln.indexOf(' ');
	    return((i < 0) ? ln : ln.substring(0, i));
	}
	if(file.equals("fulllooks.txt")) {
	    /* State, kind and look; the times seen (a fourth field) is the record's value. */
	    String[] f = ln.split("\t");
	    return((f.length < 3) ? ln : (f[0] + "\t" + f[1] + "\t" + f[2]));
	}
	if(file.equals(Herds.FILE)) {
	    int i = ln.indexOf('=');
	    return((i < 0) ? ln : ln.substring(0, i).trim());
	}
	if(file.equals(GameFacts.FILE))
	    return(GameFacts.synckey(ln));
	return("*");
    }

    /* A file's records in order: key -> its lines (joined with \n). */
    static LinkedHashMap<String, String> split(String file, List<String> lines) {
	LinkedHashMap<String, String> ret = new LinkedHashMap<>();
	String cur = null;
	for(String ln : lines) {
	    if(ln.isEmpty())
		continue;
	    String k = key(file, ln);
	    if(k == null) {
		if(cur == null)
		    continue;
		ret.put(cur, ret.get(cur) + "\n" + ln);
		continue;
	    }
	    if(k.equals("*")) {
		cur = "*";
		ret.merge("*", ln, (a, b) -> a + "\n" + b);
		continue;
	    }
	    cur = k;
	    ret.put(k, ret.containsKey(k) ? (ret.get(k) + "\n" + ln) : ln);
	}
	return(ret);
    }

    static List<String> join(Map<String, String> recs) {
	List<String> ret = new ArrayList<>();
	for(String v : recs.values())
	    ret.addAll(Arrays.asList(v.split("\n", -1)));
	return(ret);
    }

    /* State */

    /* Last state agreed with the database: text hash (null if deleted) and change time. */
    static class Base {
	String hash;
	long time;
	/* The record's number in the database when last agreed; 0 before live sync. */
	long rev;
	Base(String hash, long time) {this(hash, time, 0);}
	Base(String hash, long time, long rev) {this.hash = hash; this.time = time; this.rev = rev;}
    }

    /* A change waiting to be sent. */
    static class Row {
	final String scope, profile, key, value;
	final boolean deleted;
	final long time;
	/* From the database: its number and who sent it. Waiting to be sent: the number this computer had for it. */
	long rev = 0, seen = 0;
	String by = null;
	Row(String scope, String profile, String key, String value, boolean deleted, long time) {
	    this.scope = scope; this.profile = profile; this.key = key; this.value = value; this.deleted = deleted; this.time = time;
	}
	String id() {return(scope + "\u0001" + profile + "\u0001" + key);}
	boolean same(Row o) {return((o != null) && (time == o.time) && (deleted == o.deleted) && Objects.equals(value, o.value));}
    }

    private static final Map<String, Base> base = new HashMap<>();
    private static final Map<String, Row> queue = new LinkedHashMap<>();
    private static volatile boolean on = false, applying = false;
    private static volatile String status = "not set up";
    /* The format of the shared records this client writes. A database marked with a higher one is left alone. */
    static final int FORMAT = 1;
    /* The database numbers its changes (etc/sync/setup.sql was run). */
    private static volatile boolean live = false;
    /* The database is of a newer client: nothing is sent or taken. */
    private static volatile boolean stale = false;
    /* Shared by the programs on this computer (state file): the last number merged, when changes were last asked for, when all rows were last read, the database's format. */
    private static long cursor = 0, fullat = 0;
    private static volatile long pulledat = 0;
    private static int dbformat = 0;
    /* The database's clock minus this computer's, from its answers. */
    private static volatile long offset = 0;
    /* Unsent changes of this computer that a later change from elsewhere replaced. */
    private static final List<Map<String, Object>> clashes = new ArrayList<>();
    private static String url, secret, profile = "", me = "";
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public static String status() {
	String st = status;
	long at = pulledat;
	if(on && live && (at > 0) && st.startsWith("connected"))
	    st += ", checked " + Math.max(0, (System.currentTimeMillis() - at) / 1000) + " s ago";
	return(st);
    }
    public static boolean live() {return(on && live);}
    public static long checkedat() {return(pulledat);}
    public static boolean connected() {return(on);}

    static Path conf() {return(Store.dir().resolve("sync.properties"));}
    static Path statefile() {return(Store.dir().resolve("sync-state.txt"));}
    static Path queuefile() {return(Store.dir().resolve("sync-queue.txt"));}

    public static Properties settings() {
	Properties p = new Properties();
	try(java.io.Reader r = Files.newBufferedReader(conf(), StandardCharsets.UTF_8)) {
	    p.load(r);
	} catch(Exception e) {
	}
	return(p);
    }

    /* Saves the connection settings (Options > Custom settings > Shared setup). */
    public static void setup(String url, String secret, String profile) {
	Properties p = settings();
	p.setProperty("url", url.trim().replaceAll("/+$", ""));
	if((secret != null) && !secret.trim().isEmpty())
	    p.setProperty("secret", secret.trim());
	p.setProperty("profile", profile.trim());
	try(java.io.Writer w = Files.newBufferedWriter(conf(), StandardCharsets.UTF_8)) {
	    p.store(w, "MarioClient shared setup (this computer only; never synced)");
	} catch(Exception e) {
	}
	/* Takes effect at once. */
	if(on) {
	    Sync.url = p.getProperty("url", "").trim();
	    Sync.secret = p.getProperty("secret", "").trim();
	    String pr = p.getProperty("profile", "").trim();
	    if(!pr.isEmpty())
		Sync.profile = pr;
	}
    }

    static String hash(String s) {
	if(s == null)
	    return(null);
	try {
	    byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
	    return(haven.Utils.hex.enc(d).substring(0, 16));
	} catch(Exception e) {
	    return(Integer.toHexString(s.hashCode()));
	}
    }

    /* The lock file the programs on this computer take turns on. */
    private static int depth = 0;
    private static java.nio.channels.FileChannel lockch = null;
    private static java.nio.channels.FileLock flock = null;

    interface Work<T> {T run() throws Exception;}

    /*
     * Runs f while no other thread or program on this computer works on the synced files or the
     * state. The state another program saved meanwhile is read first. Nothing slow belongs in here.
     */
    static <T> T locked(Work<T> f) throws Exception {
	synchronized(Sync.class) {
	    if(depth++ == 0) {
		try {
		    if(lockch == null)
			lockch = java.nio.channels.FileChannel.open(Store.dir().resolve("sync.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
		    for(int i = 0; (i < 200) && ((flock = lockch.tryLock()) == null); i++)
			Thread.sleep(10);
		} catch(Exception e) {
		    flock = null;
		}
		if(on && !Arrays.equals(stamp, stamp()))
		    loadstate();
	    }
	    try {
		return(f.run());
	    } finally {
		if(--depth == 0) {
		    try {
			if(flock != null)
			    flock.release();
		    } catch(Exception e) {
		    }
		    flock = null;
		}
	    }
	}
    }

    static void lockedrun(Runnable f) {
	try {
	    locked(() -> {f.run(); return(null);});
	} catch(RuntimeException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new RuntimeException(e));
	}
    }

    /* The state and queue files as last read or saved here: another program's save shows as a difference. */
    private static long[] stamp = null;

    private static long[] stamp() {
	long[] ret = new long[4];
	Path[] fs = {statefile(), queuefile()};
	for(int i = 0; i < 2; i++) {
	    try {
		ret[i * 2] = Files.getLastModifiedTime(fs[i]).to(java.util.concurrent.TimeUnit.MICROSECONDS);
		ret[i * 2 + 1] = Files.size(fs[i]);
	    } catch(Exception e) {
	    }
	}
	return(ret);
    }

    private static void loadstate() {
	base.clear();
	cursor = 0; fullat = 0; dbformat = 0;
	long pulled = 0;
	try {
	    for(String ln : Files.readAllLines(statefile(), StandardCharsets.UTF_8)) {
		String[] p = ln.split("\t", -1);
		if(ln.startsWith("#")) {
		    if(p.length < 2)
			continue;
		    switch(p[0]) {
		    case "#rev": cursor = Long.parseLong(p[1]); break;
		    case "#pulled": pulled = Long.parseLong(p[1]); break;
		    case "#full": fullat = Long.parseLong(p[1]); break;
		    case "#format": dbformat = Integer.parseInt(p[1]); break;
		    }
		    continue;
		}
		if(p.length >= 3)
		    base.put(p[0].replace('\u0002', '\t'), new Base(p[1].isEmpty() ? null : p[1], Long.parseLong(p[2]), (p.length > 3) ? Long.parseLong(p[3]) : 0));
	    }
	} catch(Exception e) {
	}
	pulledat = Math.max(Math.max(pulledat, pulled), pulled());
	queue.clear();
	try {
	    for(String ln : Files.readAllLines(queuefile(), StandardCharsets.UTF_8)) {
		Map<String, Object> m = Json.obj(Json.parse(ln));
		Row r = new Row(Json.str(m.get("s")), Json.str(m.get("p")), Json.str(m.get("k")), Json.str(m.get("v")),
				Boolean.TRUE.equals(m.get("d")), ((Double)m.get("t")).longValue());
		if(m.get("n") instanceof Double)
		    r.seen = ((Double)m.get("n")).longValue();
		queue.put(r.id(), r);
	    }
	} catch(Exception e) {
	}
	stamp = stamp();
    }

    /* When a program on this computer last asked the database for changes: its own small file, written at every check. */
    static Path pulledfile() {return(Store.dir().resolve("sync-checked.txt"));}

    private static long pulled() {
	try {
	    return(Long.parseLong(new String(Files.readAllBytes(pulledfile()), StandardCharsets.UTF_8).trim()));
	} catch(Exception e) {
	    return(0);
	}
    }

    private static void savefile(Path f, List<String> lines) throws java.io.IOException {
	Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
	Files.write(tmp, lines, StandardCharsets.UTF_8);
	try {
	    Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	} catch(java.io.IOException e) {
	    Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
	}
    }

    /* Within locked(). */
    private static synchronized void savestate() {
	try {
	    List<String> out = new ArrayList<>();
	    out.add("#rev\t" + cursor);
	    out.add("#pulled\t" + pulledat);
	    out.add("#full\t" + fullat);
	    out.add("#format\t" + dbformat);
	    for(Map.Entry<String, Base> e : base.entrySet())
		out.add(e.getKey().replace('\t', '\u0002') + "\t" + ((e.getValue().hash == null) ? "" : e.getValue().hash) + "\t" + e.getValue().time + "\t" + e.getValue().rev);
	    savefile(statefile(), out);
	    List<String> q = new ArrayList<>();
	    for(Row r : queue.values())
		q.add(Json.write(Json.map("s", r.scope, "p", r.profile, "k", r.key, "v", r.value, "d", r.deleted, "t", (double)r.time, "n", (double)r.seen)));
	    savefile(queuefile(), q);
	} catch(Exception e) {
	}
	stamp = stamp();
    }

    /* The database */

    private static HttpRequest.Builder req(String path) {
	return(HttpRequest.newBuilder(URI.create(url + "/rest/v1/" + path)).header("apikey", secret).timeout(Duration.ofSeconds(20)));
    }

    private static Row row(Object o) {
	Map<String, Object> m = Json.obj(o);
	Object v = m.get("value");
	Row r = new Row(Json.str(m.get("scope")), Json.str(m.get("profile")), Json.str(m.get("key")), (v == null) ? null : v.toString(),
			Boolean.TRUE.equals(m.get("deleted")), OffsetDateTime.parse(Json.str(m.get("updated_at"))).toInstant().toEpochMilli());
	if(m.get("rev") instanceof Double)
	    r.rev = ((Double)m.get("rev")).longValue();
	if(m.get("updated_by") != null)
	    r.by = Json.str(m.get("updated_by"));
	return(r);
    }

    private static HttpResponse<String> get(String path) throws Exception {
	HttpResponse<String> r = http.send(req(path).header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofString());
	try {
	    String d = r.headers().firstValue("date").orElse(null);
	    if(d != null)
		offset = ZonedDateTime.parse(d, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - System.currentTimeMillis();
	} catch(Exception e) {
	}
	if(r.statusCode() / 100 != 2)
	    throw(new IllegalStateException("the database said " + r.statusCode() + ": " + r.body()));
	return(r);
    }

    /* Every row in the database (one without the live sync script). */
    static List<Row> fetch() throws Exception {
	List<Row> ret = new ArrayList<>();
	for(int off = 0; ; off += 1000) {
	    List<?> rows = (List<?>)Json.parse(get("kv?select=scope,profile,key,value,deleted,updated_at&order=scope,profile,key&offset=" + off + "&limit=1000").body());
	    for(Object o : rows)
		ret.add(row(o));
	    if(rows.size() < 1000)
		return(ret);
	}
    }

    /* The rows changed after number since (0: every row), in the order they were changed. Throws NoRev on a database without the script. */
    static List<Row> fetch(long since) throws Exception {
	List<Row> ret = new ArrayList<>();
	while(true) {
	    List<?> rows;
	    try {
		rows = (List<?>)Json.parse(get("kv?select=scope,profile,key,value,deleted,updated_at,updated_by,rev&order=rev&rev=gt." + since + "&limit=1000").body());
	    } catch(IllegalStateException e) {
		if(String.valueOf(e.getMessage()).contains("42703"))
		    throw(new NoRev());
		throw(e);
	    }
	    for(Object o : rows) {
		Row r = row(o);
		ret.add(r);
		since = Math.max(since, r.rev);
	    }
	    if(rows.size() < 1000)
		return(ret);
	}
    }

    static class NoRev extends Exception {}
    /* A damaged file needs every row of the database to be put right. */
    static class NeedAll extends Exception {}

    private static int queued() {
	try {
	    return(locked(() -> queue.size()));
	} catch(Exception e) {
	    return(queue.size());
	}
    }

    /* Sends the queued changes; true if all went. */
    static boolean flush() {
	if(!on || stale)
	    return(true);
	List<Row> rows;
	try {
	    rows = locked(() -> new ArrayList<>(queue.values()));
	} catch(Exception e) {
	    return(false);
	}
	if(rows.isEmpty())
	    return(true);
	try {
	    Map<String, long[]> got = new HashMap<>();
	    for(int i = 0; i < rows.size(); i += 500) {
		List<Object> body = new ArrayList<>();
		for(Row r : rows.subList(i, Math.min(rows.size(), i + 500))) {
		    Map<String, Object> m = Json.map("scope", r.scope, "profile", r.profile, "key", r.key, "value", r.value, "deleted", r.deleted,
						     "updated_at", Instant.ofEpochMilli(r.time).toString(), "updated_by", me);
		    if(live)
			m.put("seen", (double)r.seen);
		    body.add(m);
		}
		HttpResponse<String> resp = http.send(req("kv?on_conflict=scope,profile,key" + (live ? "&select=scope,profile,key,rev,updated_at" : ""))
						      .header("Content-Type", "application/json")
						      .header("Prefer", "resolution=merge-duplicates,return=" + (live ? "representation" : "minimal"))
						      .POST(HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8)).build(),
						      HttpResponse.BodyHandlers.ofString());
		if(resp.statusCode() / 100 != 2)
		    throw(new IllegalStateException("the database said " + resp.statusCode() + ": " + resp.body()));
		if(live) {
		    try {
			for(Object o : (List<?>)Json.parse(resp.body())) {
			    Map<String, Object> m = Json.obj(o);
			    got.put(Json.str(m.get("scope")) + "\u0001" + Json.str(m.get("profile")) + "\u0001" + Json.str(m.get("key")),
				    new long[] {((Double)m.get("rev")).longValue(), OffsetDateTime.parse(Json.str(m.get("updated_at"))).toInstant().toEpochMilli()});
			}
		    } catch(RuntimeException e) {
			/* Sent; the numbers come with the next changes asked for. */
		    }
		}
	    }
	    int left = locked(() -> {
		    for(Row r : rows) {
			Row q = queue.get(r.id());
			long[] g = got.get(r.id());
			if(r.same(q)) {
			    queue.remove(r.id());
			    Base b = base.get(r.id());
			    if((g != null) && (b != null) && Objects.equals(b.hash, r.deleted ? null : hash(r.value))) {
				b.rev = g[0];
				b.time = g[1];
			    }
			} else if((q != null) && (g != null)) {
			    /* Changed again meanwhile: that change knows this one. */
			    q.seen = Math.max(q.seen, g[0]);
			}
		    }
		    savestate();
		    return(queue.size());
		});
	    if(left == 0)
		status = "connected (" + profile + "), up to date" + (live ? "" : "; live sync is off until etc/sync/setup.sql is run in Supabase");
	    recovered(rows.size());
	    return(true);
	} catch(Exception e) {
	    status = "offline, " + queue.size() + " change(s) waiting: " + e.getMessage();
	    failed("couldn't send " + queue.size() + " change(s)", e);
	    return(false);
	}
    }

    /*
     * Failures are logged when the reason changes, else hourly, and sent as an
     * alert at most every 30 minutes.
     */
    private static String lastfail = null;
    private static long lastfailat = 0, failsince = 0;

    private static synchronized void failed(String what, Exception e) {
	String why = (e.getMessage() != null) ? e.getMessage() : e.getClass().getSimpleName();
	long now = System.currentTimeMillis();
	if(failsince == 0)
	    failsince = now;
	if(why.equals(lastfail) && (now - lastfailat < 3600000))
	    return;
	lastfail = why;
	lastfailat = now;
	String msg = String.format("Sync: %s to the shared database (failing since %tR): %s. %s", what, new Date(failsince), why, hint(why, e));
	BotManager.filelog(msg);
	Notify.alert("sync", "%s", msg);
    }

    private static synchronized void recovered(int sent) {
	if(failsince == 0)
	    return;
	BotManager.filelog(String.format("Sync: the shared database works again (failing since %tR); %d change(s) sent", new Date(failsince), sent));
	Notify.alert("sync-ok", "Sync works again; %d waiting change(s) sent", sent);
	failsince = 0;
	lastfail = null;
    }

    private static String hint(String why, Exception e) {
	if(why.contains(" 401"))
	    return("The key was refused (regenerated, deleted or switched off in Supabase?): paste a current secret key in Options > Custom settings > Shared setup");
	if(why.contains(" 403") || why.contains("42501"))
	    return("The key works but may not use the table: run the grant lines for the kv table (see BOT.md, Shared setup) in Supabase's SQL editor");
	if(why.contains(" 404") || why.contains("42P01"))
	    return("No kv table at that address: check the project URL in Shared setup, or create the table");
	if((e instanceof java.io.IOException) || (e instanceof java.net.http.HttpTimeoutException))
	    return("No connection to Supabase (internet down, or the project paused?); it retries every minute");
	return("Changes wait on this computer and are sent when it works again");
    }

    /* Queues a row. The caller saves the state once it has queued them all. */
    private static synchronized void send(Row r) {
	Row q = queue.get(r.id());
	Base b = base.get(r.id());
	long rev = (b == null) ? 0 : b.rev;
	r.seen = (q != null) ? q.seen : rev;
	queue.put(r.id(), r);
	base.put(r.id(), new Base(r.deleted ? null : hash(r.value), r.time, rev));
    }

    /* Start: merge both ways */

    /* Fetch and merge at start, before anything reads the files. Never throws. */
    public static void start() {
	if(start0())
	    keep(true);
    }

    /*
     * The Scheduler at start: other computers' changes fetched and merged into the files, and this
     * computer's waiting changes sent. Never throws.
     */
    public static String pull() {
	boolean was = on;
	if(start0() && !was)
	    keep(false);
	return(status());
    }

    private static boolean start0() {
	Properties p = settings();
	url = p.getProperty("url", "").trim();
	secret = p.getProperty("secret", "").trim();
	profile = p.getProperty("profile", "").trim();
	if(url.isEmpty() || secret.isEmpty()) {
	    status = "not set up";
	    return(false);
	}
	try {
	    me = java.net.InetAddress.getLocalHost().getHostName();
	} catch(Exception e) {
	    me = "?";
	}
	if(profile.isEmpty())
	    profile = me;
	lockedrun(Sync::loadstate);
	on = true;
	stale = false;
	check(true, true);
	return(true);
    }

    /* A synced file cut off by a power loss (runs of zero bytes). */
    private static boolean damaged() {
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(Store.dir(), "*.txt")) {
	    for(Path f : ds) {
		if(!synced(f.getFileName().toString()))
		    continue;
		for(String ln : Store.rawread(f.getFileName().toString())) {
		    if(ln.indexOf('\0') >= 0)
			return(true);
		}
	    }
	} catch(Exception e) {
	}
	return(false);
    }

    /*
     * Asks the database for changes and merges them, then sends this computer's. whole: every synced
     * file is compared with the last agreed state (at start), else only the files with changes.
     * force: also when another program on this computer asked a moment ago.
     */
    private static void check(boolean whole, boolean force) {
	if(!on || stale)
	    return;
	try {
	    long now = System.currentTimeMillis();
	    long[] st = locked(() -> new long[] {cursor, pulledat = Math.max(pulledat, pulled()), fullat});
	    if(whole || force || (now - st[1] >= 15000)) {
		boolean all = (st[0] == 0) || (whole && ((now - st[2] > 86400000L) || damaged()));
		List<Row> rows;
		try {
		    rows = fetch(all ? 0 : st[0]);
		    live = true;
		} catch(NoRev e) {
		    live = false;
		    if(!whole)
			return;
		    rows = fetch();
		    all = true;
		}
		try {
		    merged(rows, whole, all);
		} catch(NeedAll e) {
		    merged(fetch(0), true, true);
		}
		if(stale)
		    return;
		clashed();
	    }
	    flush();
	    if(queued() == 0)
		status = "connected (" + profile + "), up to date" + (live ? "" : "; live sync is off until etc/sync/setup.sql is run in Supabase");
	} catch(Exception e) {
	    status = "offline (" + ((e.getMessage() == null) ? "no connection" : e.getMessage()) + "); working on this computer's copy";
	    failed("couldn't read", e);
	}
    }

    private static void merged(List<Row> rows, boolean whole, boolean all) throws Exception {
	long now = System.currentTimeMillis();
	locked(() -> {
		long was = cursor;
		int wasf = dbformat;
		merge(rows, whole, all);
		for(Row r : rows)
		    cursor = Math.max(cursor, r.rev);
		pulledat = now;
		try {
		    Files.write(pulledfile(), Long.toString(now).getBytes(StandardCharsets.UTF_8));
		} catch(Exception e) {
		}
		/* Nothing new: the state is as it was saved. */
		if(!whole && !all && rows.isEmpty() && (cursor == was) && (dbformat == wasf) && (dbformat == FORMAT))
		    return(null);
		if(all)
		    fullat = now;
		if(dbformat > FORMAT) {
		    stale = true;
		} else if(live && (dbformat < FORMAT)) {
		    dbformat = FORMAT;
		    send(new Row("meta", "", "format", Integer.toString(FORMAT), false, now));
		}
		savestate();
		return(null);
	    });
	if(stale) {
	    status = "this client is older than the shared setup: update it (!betaupdate). Nothing is synced until then";
	    BotManager.filelog("Sync: " + status);
	    Notify.alert("sync-old", "Sync on %s: this client is older than the shared setup. Update it (!betaupdate); nothing is synced from it until then", me);
	}
    }

    /* Tells the database of this computer's unsent changes that later ones from elsewhere replaced. */
    private static void clashed() {
	List<Map<String, Object>> out;
	synchronized(clashes) {
	    if(clashes.isEmpty())
		return;
	    out = new ArrayList<>(clashes);
	    clashes.clear();
	}
	if(!live)
	    return;
	try {
	    http.send(req("kv_clashes").header("Content-Type", "application/json").header("Prefer", "return=minimal")
		      .POST(HttpRequest.BodyPublishers.ofString(Json.write(new ArrayList<Object>(out)), StandardCharsets.UTF_8)).build(), HttpResponse.BodyHandlers.ofString());
	} catch(Exception e) {
	}
    }

    private static boolean kept = false;

    /* Every 20 seconds: changes asked for and sent, and the files that changed read again. */
    private static synchronized void keep(boolean prefs) {
	if(prefs)
	    listen();
	if(kept)
	    return;
	kept = true;
	Runtime.getRuntime().addShutdownHook(new Thread(Sync::flush, "Sync at exit"));
	Thread t = new Thread(() -> {
		while(true) {
		    try {
			Thread.sleep(20000);
			if(live)
			    check(false, false);
			else if(queued() > 0)
			    flush();
			reread();
		    } catch(InterruptedException e) {
			return;
		    } catch(Throwable e) {
			BotManager.filelog("Sync: " + e);
		    }
		}
	    }, "Sync");
	t.setDaemon(true);
	t.start();
    }

    /* Reading again what changed */

    private static final List<java.util.function.Consumer<String>> watchers = new java.util.concurrent.CopyOnWriteArrayList<>();

    /* f is called with each synced file another program or computer changed, after the client's own lists were read again. */
    public static void onchange(java.util.function.Consumer<String> f) {watchers.add(f);}

    /* The files changed on disk since this program read them (a sync, the Scheduler, another game) are read again. */
    public static void reread() {
	for(String file : Store.changed()) {
	    try {
		reread(file);
		for(java.util.function.Consumer<String> w : watchers)
		    w.accept(file);
	    } catch(Throwable e) {
		BotManager.filelog("Sync: reading " + file + " again: " + e);
	    }
	}
    }

    /* Areas read their file again by themselves (Areas.refresh), as do the lists that keep no copy. */
    private static void reread(String file) {
	if(file.startsWith("nav-")) NavGraph.reloadall();
	else if(file.equals("scenarios.txt")) Scenarios.reload();
	else if(file.equals("dumplist.txt")) DumpList.reload();
	else if(file.equals("swilllist.txt")) SwillList.reload();
	else if(file.equals(Cookbook.FILE) || file.equals(Cookbook.NOTES)) Cookbook.reload();
	else if(file.equals(Herds.FILE)) Herds.reload();
	else if(file.equals(Danger.FILE)) Danger.reload();
	else if(file.equals(Footprints.FILE)) Footprints.load();
	else if(file.equals(Trees.FILE)) Trees.reload();
	else if(file.equals(ToolLib.FILE)) ToolLib.reload();
	else if(file.equals(FullLooks.FILE)) FullLooks.reload();
	else if(file.equals(Ledger.ITEMS) || file.equals(Ledger.ICONS) || file.equals(Ledger.STOCK) || file.equals(Ledger.CHARS)) Ledger.reload();
	else if(file.equals(Hitboxes.FILE)) BotManager.hitboxes().reload();
	else if(file.equals(GameFacts.FILE)) GameFacts.reload();
    }

    static String fscope(String file) {return("file:" + file);}

    /* Merges the database's rows with the local files and options; queues what is newer here. */
    /*
     * whole: every synced file and option is compared (a start), else only those remote has rows for.
     * all: remote is every row of the database, else the rows changed since the last time.
     */
    static synchronized void merge(List<Row> remote, boolean whole, boolean all) throws Exception {
	Map<String, Row> rem = new HashMap<>();
	Set<String> files = new TreeSet<>();
	for(Row r : remote) {
	    if(r.scope.equals("meta") && r.profile.isEmpty() && r.key.equals("format") && !r.deleted) {
		try {
		    dbformat = Integer.parseInt(r.value.trim());
		} catch(RuntimeException e) {
		}
	    }
	}
	if(dbformat > FORMAT)
	    return;
	for(Row r : remote) {
	    if(!r.profile.isEmpty() && !r.profile.equals(profile) && !r.scope.equals("pref"))
		continue;
	    if(r.scope.equals("pref") && !r.profile.isEmpty() && !r.profile.equals(profile))
		continue;
	    rem.put(r.id(), r);
	    if(r.scope.startsWith("file:"))
		files.add(r.scope.substring(5));
	}
	if(whole) {
	    try(DirectoryStream<Path> ds = Files.newDirectoryStream(Store.dir(), "*.txt")) {
		for(Path f : ds) {
		    if(synced(f.getFileName().toString()))
			files.add(f.getFileName().toString());
		}
	    }
	}
	for(String file : files) {
	    if(!synced(file))
		continue;
	    Path fp = Store.dir().resolve(file);
	    long mtime = Files.exists(fp) ? Files.getLastModifiedTime(fp).toMillis() : 0;
	    List<String> raw = Store.rawread(file);
	    /* A file cut off by a power loss holds runs of zero bytes: those lines are dropped, and
	     * records missing from it are taken from the database, never sent as deleted. */
	    boolean damaged = raw.removeIf(ln -> ln.indexOf('\0') >= 0);
	    if(damaged && !all)
		throw(new NeedAll());
	    if(damaged)
		BotManager.filelog("Sync: " + file + " was damaged (zero bytes, e.g. after a power loss); its records are taken from the shared database");
	    LinkedHashMap<String, String> local = split(file, raw);
	    LinkedHashMap<String, String> out = new LinkedHashMap<>(local);
	    Set<String> keys = new LinkedHashSet<>(local.keySet());
	    for(Row r : rem.values()) {
		if(r.scope.equals(fscope(file)))
		    keys.add(r.key);
	    }
	    for(String k : new ArrayList<>(base.keySet())) {
		String[] id = k.split("\u0001", -1);
		if((id.length == 3) && id[0].equals(fscope(file)))
		    keys.add(id[2]);
	    }
	    boolean changed = damaged;
	    int newroutes = 0;
	    /* Does the database already hold routes for this file (another computer shares them)? */
	    boolean shared = false;
	    for(Row r : rem.values()) {
		if(r.scope.equals(fscope(file)) && !r.deleted) {
		    shared = true;
		    break;
		}
	    }
	    if(!all && !shared) {
		for(Map.Entry<String, Base> e : base.entrySet()) {
		    if((e.getValue().hash != null) && e.getKey().startsWith(fscope(file) + "\u0001")) {
			shared = true;
			break;
		    }
		}
	    }
	    List<String> setaside = new ArrayList<>();
	    for(String k : keys) {
		String id = fscope(file) + "\u0001\u0001" + k;
		String lv = local.get(k);
		Row r = rem.get(id);
		Base b = base.get(id);
		String rv = ((r == null) || r.deleted) ? null : r.value;
		String bh = (b == null) ? null : b.hash;
		/* A change still waiting to be sent is this computer's change too. */
		Row q = queue.get(id);
		boolean lch = (!Objects.equals(hash(lv), bh) && !((b == null) && (lv == null))) || (q != null);
		boolean rch = newer(r, b);
		if(damaged && (lv == null)) {
		    lch = false;
		    rch = (rv != null);
		}
		/*
		 * A route record this computer never synced (it has no agreed state for it) is
		 * from an old copy of the routes: the shared database wins, so an old computer
		 * pulls the newer routes instead of sending its old ones over them.
		 */
		boolean oldroute = file.startsWith("nav-") && (b == null);
		if(oldroute && (r == null) && (lv != null) && shared) {
		    /* Only on this computer and never synced: kept aside, not sent. */
		    out.remove(k);
		    setaside.addAll(Arrays.asList(lv.split("\n", -1)));
		    changed = true;
		    continue;
		}
		/* When this computer's change was made, by the database's clock. */
		long lt = ((q != null) ? q.time : mtime) + offset;
		if(rch && (!lch || oldroute || (r.time >= lt))) {
		    /* Theirs: newer, only changed there, or this computer's copy is an old one. */
		    if(lch && !oldroute && !Objects.equals(lv, rv))
			clash(file, k, lv, r);
		    queue.remove(id);
		    if(rv == null)
			out.remove(k);
		    else
			out.put(k, rv);
		    changed |= !Objects.equals(lv, rv);
		    if((lv == null) && (rv != null) && file.startsWith("nav-") && (mtime > 0))
			newroutes++;
		    base.put(id, new Base(hash(rv), r.time, r.rev));
		} else if(lch) {
		    /* Ours. One already waiting is sent as it is. */
		    if((q == null) || !Objects.equals(q.value, lv)) {
			long t = Math.max(mtime, System.currentTimeMillis() - 1000);
			send(new Row(fscope(file), "", k, lv, lv == null, t));
		    }
		} else if((r != null) && (b == null)) {
		    base.put(id, new Base(hash(rv), r.time, r.rev));
		}
	    }
	    if(changed) {
		applying = true;
		try {
		    Store.rawwrite(file, join(out));
		} finally {
		    applying = false;
		}
	    }
	    /* Newer route records pulled from the shared database: logged only, nothing to act on. */
	    if(newroutes > 0)
		BotManager.filelog(String.format("Sync: %d newer route record(s) pulled from the shared database into %s", newroutes, file));
	    if(!setaside.isEmpty()) {
		Path old = Store.dir().resolve(file + ".old");
		try {
		    Files.write(old, setaside, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch(Exception e) {
		}
		BotManager.filelog(String.format("Sync: %s held old route lines the shared routes don't have; they were not sent and were moved to %s",
						 file, old.getFileName()));
	    }
	}
	/* Options. */
	Preferences pr = haven.Utils.prefs();
	Set<String> pkeys = new TreeSet<>();
	if(whole)
	    pkeys.addAll(Arrays.asList(pr.keys()));
	for(Row r : rem.values()) {
	    if(r.scope.equals("pref"))
		pkeys.add(r.key);
	}
	applying = true;
	try {
	    for(String k : pkeys) {
		if(!prefsynced(k))
		    continue;
		String prof = prefprofile(k) ? profile : "";
		String id = "pref\u0001" + prof + "\u0001" + k;
		String lv = pr.get(k, null);
		Row r = rem.get(id);
		Base b = base.get(id);
		String rv = ((r == null) || r.deleted) ? null : r.value;
		String bh = (b == null) ? null : b.hash;
		boolean lch = !Objects.equals(hash(lv), bh) && !((b == null) && (lv == null));
		boolean rch = newer(r, b);
		if(rch && !lch) {
		    if(rv == null)
			pr.remove(k);
		    else
			pr.put(k, rv);
		    queue.remove(id);
		    base.put(id, new Base(hash(rv), r.time, r.rev));
		} else if(lch) {
		    send(new Row("pref", prof, k, lv, lv == null, System.currentTimeMillis() - 1000));
		}
	    }
	    pr.flush();
	} finally {
	    applying = false;
	}
    }

    /* Has the database a change of this record that this computer hasn't agreed to yet? */
    private static boolean newer(Row r, Base b) {
	if(r == null)
	    return(false);
	if(b == null)
	    return(true);
	if((r.rev > 0) && (b.rev > 0))
	    return(r.rev > b.rev);
	return(r.time > b.time);
    }

    /* This computer's unsent change lost to a later one from elsewhere: logged, and kept in the database's clash list. */
    private static void clash(String file, String key, String lost, Row kept) {
	BotManager.filelog(String.format("Sync: %s, %s was changed here and on %s before either knew of the other; the later one (from %s) is kept",
					 file, key, (kept.by == null) ? "another computer" : kept.by, (kept.by == null) ? "there" : kept.by));
	synchronized(clashes) {
	    clashes.add(Json.map("scope", fscope(file), "profile", "", "key", key, "lost", lost, "lost_by", me,
				 "kept", kept.deleted ? null : kept.value, "kept_by", kept.by));
	}
    }

    /* While running */

    /* Called from Store.write: queue the file's changed records and send them. */
    static void written(String file, List<String> lines) {
	if(!on || stale || applying || !synced(file))
	    return;
	lockedrun(() -> {
	    LinkedHashMap<String, String> now = split(file, lines);
	    long t = System.currentTimeMillis();
	    Set<String> keys = new HashSet<>(now.keySet());
	    for(String k : base.keySet()) {
		String[] id = k.split("\u0001", -1);
		if((id.length == 3) && id[0].equals(fscope(file)))
		    keys.add(id[2]);
	    }
	    for(String k : keys) {
		String id = fscope(file) + "\u0001\u0001" + k;
		String v = now.get(k);
		Base b = base.get(id);
		if(Objects.equals(hash(v), (b == null) ? null : b.hash))
		    continue;
		if((v == null) && (b == null))
		    continue;
		send(new Row(fscope(file), "", k, v, v == null, t));
	    }
	    savestate();
	});
	later();
    }

    private static volatile boolean pending = false;

    /* Sends soon (changes come in bursts). */
    private static void later() {
	if(pending)
	    return;
	pending = true;
	Thread t = new Thread(() -> {
		try {
		    Thread.sleep(2000);
		} catch(InterruptedException e) {
		}
		pending = false;
		flush();
	    }, "Sync send");
	t.setDaemon(true);
	t.start();
    }

    private static void listen() {
	haven.Utils.prefs().addPreferenceChangeListener(ev -> {
		if(applying)
		    return;
		String k = ev.getKey();
		if(!prefsynced(k))
		    return;
		String prof = prefprofile(k) ? profile : "";
		String id = "pref\u0001" + prof + "\u0001" + k;
		String v = ev.getNewValue();
		if(!on || stale)
		    return;
		boolean[] sent = {false};
		lockedrun(() -> {
		    Base b = base.get(id);
		    if(Objects.equals(hash(v), (b == null) ? null : b.hash))
			return;
		    send(new Row("pref", prof, k, v, v == null, System.currentTimeMillis()));
		    savestate();
		    sent[0] = true;
		});
		if(sent[0])
		    later();
	    });
    }

    /* "Sync now" (Shared setup page, the Scheduler, the phone): asks for the changes at once, sends, and reads again what changed. */
    public static String now() {
	if(!on)
	    start();
	if(!on)
	    return(status);
	if(stale)
	    return(status);
	check(!live, true);
	reread();
	if(status.startsWith("offline"))
	    return("Couldn't sync: " + status);
	if(live)
	    return("Synced. Changes made elsewhere arrive by themselves within half a minute.");
	Cookbook.reload();
	Herds.reload();
	Danger.reload();
	Footprints.load();
	Trees.reload();
	ToolLib.reload();
	FullLooks.reload();
	Ledger.reload();
	BotManager.hitboxes().reload();
	return("Synced. Live sync is off until etc/sync/setup.sql is run in Supabase.");
    }
}
