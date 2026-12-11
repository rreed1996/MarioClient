package haven.bot;

import haven.sched.Json;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

/*
 * Uploads market offers to the public website's database: a second Supabase project, table stands
 * (key text primary key, market text, loc text, read_at timestamptz, unreachable boolean, slots jsonb).
 * Its URL and secret key are entered by the owner in the Market window and stay in market-site.properties
 * on this computer only. The website reads the table with the project's read-only key.
 */
public class MarketSite {
    static final String CONF = "market-site.properties";
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private static volatile String last = "not set up";

    static Path conf() {return(Store.dir().resolve(CONF));}

    public static Properties settings() {
	Properties p = new Properties();
	try(java.io.Reader r = Files.newBufferedReader(conf())) {
	    p.load(r);
	} catch(Exception e) {
	}
	return(p);
    }

    /* Saves the URL, and the key when one is given (empty keeps the saved one). */
    public static void setup(String url, String key) {
	Properties p = settings();
	p.setProperty("url", url.trim().replaceAll("/+$", ""));
	if(!key.trim().isEmpty())
	    p.setProperty("key", key.trim());
	try(java.io.Writer w = Files.newBufferedWriter(conf())) {
	    p.store(w, "Market website database: URL and secret key, this computer only");
	} catch(Exception e) {
	    last = "couldn't save the settings: " + e.getMessage();
	}
    }

    public static boolean on() {
	Properties p = settings();
	return(!p.getProperty("url", "").isEmpty() && !p.getProperty("key", "").isEmpty());
    }

    public static String status() {return(last);}

    private static HttpRequest.Builder req(String path) {
	Properties p = settings();
	String key = p.getProperty("key", "");
	return(HttpRequest.newBuilder(URI.create(p.getProperty("url", "") + "/rest/v1/" + path))
	       .header("apikey", key).header("Authorization", "Bearer " + key).timeout(Duration.ofSeconds(20)));
    }

    static Map<String, Object> row(String key, Map<String, Object> rec) {
	Object rd = rec.get("read");
	String at = (rd instanceof Number) ? java.time.Instant.ofEpochMilli(((Number)rd).longValue()).toString() : null;
	return(Json.map("key", key, "market", rec.get("market"), "loc", rec.get("loc"), "read_at", at,
			"unreachable", Boolean.TRUE.equals(rec.get("unreachable")), "slots", rec.get("slots")));
    }

    /* Sends stands (upsert). Returns null when done or not set up, else why it failed. */
    public static String put(Map<String, Map<String, Object>> recs) {
	if(!on())
	    return(null);
	if(recs.isEmpty()) {
	    last = "set up; no offers recorded yet (run Read a market)";
	    return(null);
	}
	List<Object> rows = new ArrayList<>();
	for(Map.Entry<String, Map<String, Object>> e : recs.entrySet())
	    rows.add(row(e.getKey(), e.getValue()));
	try {
	    HttpResponse<String> r = http.send(req("stands?on_conflict=key").header("Content-Type", "application/json")
					       .header("Prefer", "resolution=merge-duplicates,return=minimal")
					       .POST(HttpRequest.BodyPublishers.ofString(Json.write(rows))).build(), HttpResponse.BodyHandlers.ofString());
	    if(r.statusCode() / 100 != 2)
		return(fail("the website database said " + r.statusCode() + ": " + r.body()));
	    last = "sent " + rows.size() + " stand(s) at " + new java.text.SimpleDateFormat("HH:mm").format(new Date());
	    return(null);
	} catch(InterruptedException e) {
	    /* The job was stopped mid-send: not a failure; the next read or Save and send all sends it. */
	    Thread.currentThread().interrupt();
	    return(null);
	} catch(Exception e) {
	    return(fail("couldn't send to the website database: " + why(e)));
	}
    }

    /* An error with its kind and cause, as some carry no message of their own. */
    static String why(Throwable e) {
	StringBuilder b = new StringBuilder(e.getClass().getSimpleName());
	if(e.getMessage() != null)
	    b.append(": ").append(e.getMessage());
	if((e.getCause() != null) && (e.getCause() != e))
	    b.append(" (").append(why(e.getCause())).append(")");
	return(b.toString());
    }

    public static String put(String key, Map<String, Object> rec) {
	return(put(Collections.singletonMap(key, rec)));
    }

    /* Takes a stand gone from the market off the website. */
    public static String remove(String key) {
	if(!on())
	    return(null);
	try {
	    HttpResponse<String> r = http.send(req("stands?key=eq." + java.net.URLEncoder.encode(key, "UTF-8")).DELETE().build(), HttpResponse.BodyHandlers.ofString());
	    if(r.statusCode() / 100 != 2)
		return(fail("the website database said " + r.statusCode() + ": " + r.body()));
	    return(null);
	} catch(InterruptedException e) {
	    Thread.currentThread().interrupt();
	    return(null);
	} catch(Exception e) {
	    return(fail("couldn't reach the website database: " + why(e)));
	}
    }

    /* Every stand recorded so far, sent at once (the first time, or after a failure). */
    public static String all() {
	LinkedHashMap<String, Map<String, Object>> m = Market.all();
	return(put(m));
    }

    private static String fail(String why) {
	last = "failed: " + why;
	Notify.alert("market-site", "Market website: %s", why);
	return(why);
    }
}
