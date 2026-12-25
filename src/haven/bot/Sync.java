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
	Base(String hash, long time) {this.hash = hash; this.time = time;}
    }

    /* A change waiting to be sent. */
    static class Row {
	final String scope, profile, key, value;
	final boolean deleted;
	final long time;
	Row(String scope, String profile, String key, String value, boolean deleted, long time) {
	    this.scope = scope; this.profile = profile; this.key = key; this.value = value; this.deleted = deleted; this.time = time;
	}
	String id() {return(scope + "\u0001" + profile + "\u0001" + key);}
    }

    private static final Map<String, Base> base = new HashMap<>();
    private static final Map<String, Row> queue = new LinkedHashMap<>();
    private static volatile boolean on = false, applying = false;
    private static volatile String status = "not set up";
    private static String url, secret, profile = "", me = "";
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public static String status() {return(status);}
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

    private static void loadstate() {
	base.clear();
	try {
	    for(String ln : Files.readAllLines(statefile(), StandardCharsets.UTF_8)) {
		String[] p = ln.split("\t", -1);
		if(p.length >= 3)
		    base.put(p[0].replace('\u0002', '\t'), new Base(p[1].isEmpty() ? null : p[1], Long.parseLong(p[2])));
	    }
	} catch(Exception e) {
	}
	queue.clear();
	try {
	    for(String ln : Files.readAllLines(queuefile(), StandardCharsets.UTF_8)) {
		Map<String, Object> m = Json.obj(Json.parse(ln));
		Row r = new Row(Json.str(m.get("s")), Json.str(m.get("p")), Json.str(m.get("k")), Json.str(m.get("v")),
				Boolean.TRUE.equals(m.get("d")), ((Double)m.get("t")).longValue());
		queue.put(r.id(), r);
	    }
	} catch(Exception e) {
	}
    }

    private static synchronized void savestate() {
	try {
	    List<String> out = new ArrayList<>();
	    for(Map.Entry<String, Base> e : base.entrySet())
		out.add(e.getKey().replace('\t', '\u0002') + "\t" + ((e.getValue().hash == null) ? "" : e.getValue().hash) + "\t" + e.getValue().time);
	    Files.write(statefile(), out, StandardCharsets.UTF_8);
	    List<String> q = new ArrayList<>();
	    for(Row r : queue.values())
		q.add(Json.write(Json.map("s", r.scope, "p", r.profile, "k", r.key, "v", r.value, "d", r.deleted, "t", (double)r.time)));
	    Files.write(queuefile(), q, StandardCharsets.UTF_8);
	} catch(Exception e) {
	}
    }

    /* The database */

    private static HttpRequest.Builder req(String path) {
	return(HttpRequest.newBuilder(URI.create(url + "/rest/v1/" + path)).header("apikey", secret).timeout(Duration.ofSeconds(20)));
    }

    /* Every row in the database. */
    static List<Row> fetch() throws Exception {
	List<Row> ret = new ArrayList<>();
	for(int off = 0; ; off += 1000) {
	    HttpResponse<String> r = http.send(req("kv?select=scope,profile,key,value,deleted,updated_at&order=scope,profile,key&offset=" + off + "&limit=1000")
					       .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofString());
	    if(r.statusCode() / 100 != 2)
		throw(new IllegalStateException("the database said " + r.statusCode() + ": " + r.body()));
	    List<?> rows = (List<?>)Json.parse(r.body());
	    for(Object o : rows) {
		Map<String, Object> m = Json.obj(o);
		Object v = m.get("value");
		ret.add(new Row(Json.str(m.get("scope")), Json.str(m.get("profile")), Json.str(m.get("key")), (v == null) ? null : v.toString(),
				Boolean.TRUE.equals(m.get("deleted")), OffsetDateTime.parse(Json.str(m.get("updated_at"))).toInstant().toEpochMilli()));
	    }
	    if(rows.size() < 1000)
		return(ret);
	}
    }

    /* Sends the queued changes; true if all went. */
    static boolean flush() {
	List<Row> rows;
	synchronized(Sync.class) {
	    rows = new ArrayList<>(queue.values());
	}
	if(rows.isEmpty() || !on)
	    return(true);
	try {
	    for(int i = 0; i < rows.size(); i += 500) {
		List<Object> body = new ArrayList<>();
		for(Row r : rows.subList(i, Math.min(rows.size(), i + 500)))
		    body.add(Json.map("scope", r.scope, "profile", r.profile, "key", r.key, "value", r.value, "deleted", r.deleted,
				      "updated_at", Instant.ofEpochMilli(r.time).toString(), "updated_by", me));
		HttpResponse<String> resp = http.send(req("kv?on_conflict=scope,profile,key").header("Content-Type", "application/json")
						      .header("Prefer", "resolution=merge-duplicates,return=minimal")
						      .POST(HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8)).build(),
						      HttpResponse.BodyHandlers.ofString());
		if(resp.statusCode() / 100 != 2)
		    throw(new IllegalStateException("the database said " + resp.statusCode() + ": " + resp.body()));
	    }
	    synchronized(Sync.class) {
		for(Row r : rows) {
		    if(queue.get(r.id()) == r)
			queue.remove(r.id());
		}
		savestate();
	    }
	    status = "connected (" + profile + "), up to date";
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
	queue.put(r.id(), r);
	base.put(r.id(), new Base(r.deleted ? null : hash(r.value), r.time));
    }

    /* Start: merge both ways */

    /* Fetch and merge at start, before anything reads the files. Never throws. */
    public static void start() {
	if(start0())
	    keep();
    }

    /*
     * The Scheduler at start: other computers' changes fetched and merged into the files, and this
     * computer's waiting changes sent, without watching options or retrying afterwards. Never throws.
     */
    public static String pull() {
	start0();
	return(status);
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
	loadstate();
	on = true;
	try {
	    merge(fetch());
	    flush();
	    if(queue.isEmpty())
		status = "connected (" + profile + "), up to date";
	} catch(Exception e) {
	    status = "offline (" + ((e.getMessage() == null) ? "no connection" : e.getMessage()) + "); working on this computer's copy";
	    failed("couldn't read", e);
	}
	return(true);
    }

    private static void keep() {
	listen();
	Runtime.getRuntime().addShutdownHook(new Thread(Sync::flush, "Sync at exit"));
	Thread t = new Thread(() -> {
		while(true) {
		    try {
			Thread.sleep(60000);
			if(!queue.isEmpty())
			    flush();
		    } catch(InterruptedException e) {
			return;
		    }
		}
	    }, "Sync retry");
	t.setDaemon(true);
	t.start();
    }

    static String fscope(String file) {return("file:" + file);}

    /* Merges the database's rows with the local files and options; queues what is newer here. */
    static synchronized void merge(List<Row> remote) throws Exception {
	Map<String, Row> rem = new HashMap<>();
	Set<String> files = new TreeSet<>();
	for(Row r : remote) {
	    if(!r.profile.isEmpty() && !r.profile.equals(profile) && !r.scope.equals("pref"))
		continue;
	    if(r.scope.equals("pref") && !r.profile.isEmpty() && !r.profile.equals(profile))
		continue;
	    rem.put(r.id(), r);
	    if(r.scope.startsWith("file:"))
		files.add(r.scope.substring(5));
	}
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(Store.dir(), "*.txt")) {
	    for(Path f : ds) {
		if(synced(f.getFileName().toString()))
		    files.add(f.getFileName().toString());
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
	    List<String> setaside = new ArrayList<>();
	    for(String k : keys) {
		String id = fscope(file) + "\u0001\u0001" + k;
		String lv = local.get(k);
		Row r = rem.get(id);
		Base b = base.get(id);
		String rv = ((r == null) || r.deleted) ? null : r.value;
		String bh = (b == null) ? null : b.hash;
		boolean lch = !Objects.equals(hash(lv), bh) && !((b == null) && (lv == null));
		boolean rch = (r != null) && ((b == null) || (r.time > b.time));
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
		if(rch && (!lch || oldroute || (r.time >= mtime))) {
		    /* Theirs: newer, only changed there, or this computer's copy is an old one. */
		    if(rv == null)
			out.remove(k);
		    else
			out.put(k, rv);
		    changed |= !Objects.equals(lv, rv);
		    if((lv == null) && (rv != null) && file.startsWith("nav-") && (mtime > 0))
			newroutes++;
		    base.put(id, new Base(hash(rv), r.time));
		} else if(lch) {
		    long t = Math.max(mtime, System.currentTimeMillis() - 1000);
		    send(new Row(fscope(file), "", k, lv, lv == null, t));
		} else if((r != null) && (b == null)) {
		    base.put(id, new Base(hash(rv), r.time));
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
	Set<String> pkeys = new TreeSet<>(Arrays.asList(pr.keys()));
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
		boolean rch = (r != null) && ((b == null) || (r.time > b.time));
		if(rch && !lch) {
		    if(rv == null)
			pr.remove(k);
		    else
			pr.put(k, rv);
		    base.put(id, new Base(hash(rv), r.time));
		} else if(lch) {
		    send(new Row("pref", prof, k, lv, lv == null, System.currentTimeMillis() - 1000));
		}
	    }
	    pr.flush();
	} finally {
	    applying = false;
	}
	savestate();
    }

    /* While running */

    /* Called from Store.write: queue the file's changed records and send them. */
    static void written(String file, List<String> lines) {
	if(!on || applying || !synced(file))
	    return;
	synchronized(Sync.class) {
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
	}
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
		synchronized(Sync.class) {
		    Base b = base.get(id);
		    if(Objects.equals(hash(v), (b == null) ? null : b.hash))
			return;
		    send(new Row("pref", prof, k, v, v == null, System.currentTimeMillis()));
		    savestate();
		}
		later();
	    });
    }

    /* "Sync now" (Shared setup page): fetch and merge again, then send. */
    public static String now() {
	if(!on)
	    start();
	if(!on)
	    return(status);
	try {
	    merge(fetch());
	    flush();
	    Cookbook.reload();
	    Herds.reload();
	    Danger.reload();
	    Footprints.load();
	    Trees.reload();
	    ToolLib.reload();
	    FullLooks.reload();
	    Ledger.reload();
	    BotManager.hitboxes().reload();
	    return("Synced. Areas, routes and lists from other computers show after restarting the client; recipes and learned things at once.");
	} catch(Exception e) {
	    return("Couldn't sync: " + e.getMessage());
	}
    }
}
