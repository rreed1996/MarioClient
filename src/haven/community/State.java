package haven.community;

import haven.sched.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/*
 * Everything the bot keeps: the server's ids (roles, channels, messages, tags), counters,
 * bug reports, suggestions and complaints. One JSON file, written whole on every change.
 */
public class State {
    private final Path file;
    private Map<String, Object> m;

    public State(Path file) throws IOException {
	this.file = file;
	if(Files.exists(file))
	    m = new LinkedHashMap<>(Json.obj(Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8))));
	else
	    m = new LinkedHashMap<>();
    }

    public synchronized void save() {
	try {
	    Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
	    Files.write(tmp, Json.write(m).getBytes(StandardCharsets.UTF_8));
	    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	} catch(IOException e) {
	    System.err.println("Couldn't save the bot's state: " + e);
	}
    }

    public synchronized String s(String key) {
	Object v = m.get(key);
	return((v == null) ? "" : Json.str(v));
    }

    public synchronized void put(String key, Object v) {
	m.put(key, v);
    }

    /* A named section of ids (roles, channels, msgs, tags.FORUM). */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> sec(String name) {
	Object v = m.get(name);
	if(!(v instanceof Map)) {
	    v = new LinkedHashMap<String, Object>();
	    m.put(name, v);
	} else if(!(v instanceof LinkedHashMap)) {
	    v = new LinkedHashMap<String, Object>((Map<String, Object>)v);
	    m.put(name, v);
	}
	return((Map<String, Object>)v);
    }

    public String role(String key) {return(id("roles", key));}
    public String chan(String key) {return(id("channels", key));}
    public String msg(String key) {return(id("msgs", key));}

    public synchronized String id(String sec, String key) {
	Object v = sec(sec).get(key);
	return((v == null) ? "" : Json.str(v));
    }

    public synchronized void setid(String sec, String key, String id) {
	sec(sec).put(key, id);
    }

    /* The next number of a counter (bug, sug, cmp), starting at 1. */
    public synchronized int next(String counter) {
	int n = 1;
	Object v = sec("counters").get(counter);
	if(v instanceof Double)
	    n = ((Double)v).intValue() + 1;
	else if(v instanceof Integer)
	    n = (Integer)v + 1;
	sec("counters").put(counter, n);
	return(n);
    }

    /* Record lists (bugs, sugs, cmps), each record a map with a number "n". */
    @SuppressWarnings("unchecked")
    public synchronized List<Map<String, Object>> list(String name) {
	Object v = m.get(name);
	if(!(v instanceof List)) {
	    v = new ArrayList<Object>();
	    m.put(name, v);
	}
	List<Object> l = (List<Object>)v;
	List<Map<String, Object>> ret = new ArrayList<>();
	for(int i = 0; i < l.size(); i++) {
	    Object o = l.get(i);
	    if(!(o instanceof LinkedHashMap)) {
		o = new LinkedHashMap<String, Object>(Json.obj(o));
		l.set(i, o);
	    }
	    ret.add((Map<String, Object>)o);
	}
	return(ret);
    }

    @SuppressWarnings("unchecked")
    public synchronized void add(String name, Map<String, Object> rec) {
	list(name);
	((List<Object>)m.get(name)).add(rec);
    }

    public synchronized Map<String, Object> find(String name, int n) {
	for(Map<String, Object> r : list(name)) {
	    if(num(r.get("n")) == n)
		return(r);
	}
	return(null);
    }

    public static int num(Object o) {
	if(o instanceof Number)
	    return(((Number)o).intValue());
	try {
	    return(Integer.parseInt(Json.str(o)));
	} catch(RuntimeException e) {
	    return(-1);
	}
    }
}
