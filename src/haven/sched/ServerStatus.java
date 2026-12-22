package haven.sched;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import haven.Http;
import haven.HttpStatus;
import haven.bot.GameFacts;

/*
 * The game servers' states, from the feed the login screen reads: "state NAME STATE" for each server
 * and "users N", then an empty line. States: up, shutdown, terminating, crashed. Read every 20 s.
 */
public class ServerStatus {
    private final Map<String, String> states = new TreeMap<>();
    private long read = 0;
    private int users = 0;

    void start() {
	Thread t = new Thread(() -> {
		while(true) {
		    try {
			fetch();
		    } catch(IOException | RuntimeException e) {
		    }
		    try {
			Thread.sleep(20000);
		    } catch(InterruptedException e) {
			return;
		    }
		}
	    }, "Server status");
	t.setDaemon(true);
	t.start();
    }

    /* The feed stays open and sends changes; the first full state is enough. */
    private void fetch() throws IOException {
	URI src = HttpStatus.mond.get();
	if(src == null)
	    return;
	URLConnection c = Http.open(src.toURL());
	c.setUseCaches(false);
	c.setConnectTimeout(10000);
	c.setReadTimeout(10000);
	Map<String, String> st = new TreeMap<>();
	int n = 0;
	try(InputStream in = c.getInputStream()) {
	    BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
	    for(String ln = r.readLine(); (ln != null) && !ln.trim().isEmpty(); ln = r.readLine()) {
		String[] w = ln.trim().split("\\s+");
		if(w[0].equals("state") && (w.length > 2))
		    st.put(w[1], w[2]);
		else if(w[0].equals("users") && (w.length > 1))
		    n = Integer.parseInt(w[1]);
	    }
	}
	if(st.isEmpty())
	    return;
	synchronized(this) {
	    states.clear();
	    states.putAll(st);
	    users = n;
	    read = System.currentTimeMillis();
	}
    }

    static boolean isdown(String s) {return(s.equals("shutdown") || s.equals("terminating") || s.equals("crashed"));}

    /* The feed's name for a world: "World 16.2" is alt-2; "World 16" and "" are the main one. */
    static String server(String world) {
	Matcher m = Pattern.compile("\\d+\\.(\\d+)").matcher(world);
	if(m.find() && (Integer.parseInt(m.group(1)) > 0))
	    return(GameFacts.s("srv.alt") + Integer.parseInt(m.group(1)));
	return(GameFacts.s("srv.main"));
    }

    static String worldname(String server) {
	String alt = GameFacts.s("srv.alt");
	if(server.equals(GameFacts.s("srv.main")))
	    return(GameFacts.s("srv.world"));
	return(server.startsWith(alt) ? (GameFacts.s("srv.world") + "." + server.substring(alt.length())) : server);
    }

    /* A server's state, "" if not known. While the feed can't be read, one last seen down counts as down for an hour, else for 2 minutes. */
    synchronized String state(String server) {
	String s = states.getOrDefault(server, "");
	return((System.currentTimeMillis() - read < (isdown(s) ? 3600000 : 120000)) ? s : "");
    }

    synchronized List<String> servers() {
	List<String> ret = new ArrayList<>(states.keySet());
	String main = GameFacts.s("srv.main");
	if(ret.remove(main))
	    ret.add(0, main);
	return(ret);
    }

    /* Playing on all servers together, -1 if not known. */
    synchronized int users() {return((System.currentTimeMillis() - read < 120000) ? users : -1);}

    static String text(String state) {
	switch(state) {
	case "shutdown": return("down");
	case "terminating": return("shutting down");
	case "": return("not known");
	default: return(state);
	}
    }

    /* "World 16 up, World 16.2 down; 142 playing" */
    String text() {
	List<String> l = new ArrayList<>();
	for(String s : servers())
	    l.add(worldname(s) + " " + text(state(s)));
	int n = users();
	return(l.isEmpty() ? "not known yet" : (String.join(", ", l) + ((n < 0) ? "" : ("; " + n + " playing"))));
    }
}
