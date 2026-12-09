package haven.bot;

import haven.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/*
 * Alerts the notifications channel when a buff appears that the character
 * didn't have at the end of its last session (a realm buff like a broken
 * Thingpeace shows up this way at login). Buffs named in buffmute.txt (one
 * name or resource per line, set with !mutebuff) are not alerted.
 *
 * buffs.txt keeps, per character, when each buff was last seen and when the
 * character was last logged in: CHR TAB RES TAB NAME TAB LASTSEEN-MS, with
 * RES "*" for the login time.
 */
public class BuffWatch {
    public static final String SEEN = "buffs.txt", MUTE = "buffmute.txt";
    /* A buff seen within this long before the last session ended counts as already there. */
    private static final long GAP = 3 * 60 * 1000;
    /* How often the times of buffs still present are written back. */
    private static final long SAVEMS = 60 * 1000;
    /* Buffs added within this long of each other go in one alert. */
    private static final double BATCH = 5;

    private static class Seen {
	String name;
	long t;
	Seen(String name, long t) {this.name = name; this.t = t;}
    }

    private final Bufflist list;
    private final List<Buff> pending = new ArrayList<>();
    private final Set<Buff> known = new HashSet<>();
    private final List<String> fresh = new ArrayList<>();
    private double since = -1, now = 0;
    private long lastsave = 0;
    /* The character's last login time from the previous session, read once. */
    private Long prevalive = null;
    private String chr = null;

    public BuffWatch(Bufflist list) {
	this.list = list;
    }

    public void added(Widget child) {
	if(child instanceof Buff)
	    pending.add((Buff)child);
    }

    private String chr() {
	GameUI gui = list.getparent(GameUI.class);
	return(((gui == null) || (gui.chrid == null)) ? "" : gui.chrid);
    }

    public void tick(double dt) {
	now += dt;
	try {
	    if(chr == null) {
		String c = chr();
		if(c.isEmpty())
		    return;
		chr = c;
		Seen a = load().get(chr + "\t*");
		prevalive = (a == null) ? 0L : a.t;
	    }
	    for(Iterator<Buff> i = pending.iterator(); i.hasNext();) {
		Buff b = i.next();
		i.remove();
		if(b.parent == null)
		    continue;
		Resource res;
		try {
		    res = b.res.get();
		} catch(Loading l) {
		    pending.add(0, b);
		    break;
		}
		known.add(b);
		check(res);
	    }
	    if(!fresh.isEmpty() && (now - since > BATCH)) {
		Notify.alert("buff-" + chr + "-" + String.join(",", fresh),
			     "New buff%s on %s: %s. Mute one with `!mutebuff NAME`, list them with `!buffs`.",
			     (fresh.size() == 1) ? "" : "s", chr, String.join("; ", fresh));
		fresh.clear();
	    }
	    if(System.currentTimeMillis() - lastsave > SAVEMS)
		save();
	} catch(Exception e) {
	}
    }

    public static String name(Resource res) {
	Resource.Tooltip tt = res.layer(Resource.tooltip);
	return((tt != null) ? tt.t : res.name.substring(res.name.lastIndexOf('/') + 1));
    }

    private void check(Resource res) {
	String name = name(res);
	Map<String, Seen> seen = load();
	Seen s = seen.get(chr + "\t" + res.name);
	/* There at the end of the last session, or seen earlier in this one and not gone since. */
	boolean was = (s != null) && ((Math.abs(s.t - prevalive) <= GAP) || (s.t >= System.currentTimeMillis() - SAVEMS - GAP));
	save();
	if(was || muted(res.name, name))
	    return;
	String line = "**" + name + "**";
	Resource.Pagina pag = res.layer(Resource.pagina);
	if((pag != null) && !pag.text.isEmpty()) {
	    String d = pag.text.replaceAll("\\$[a-z]+(\\[[^\\]]*\\])?\\{|\\}", "").replaceAll("\\s+", " ").trim();
	    if(d.length() > 200)
		d = d.substring(0, 197) + "...";
	    line += " (" + d + ")";
	}
	if(fresh.isEmpty())
	    since = now;
	fresh.add(line + " `" + res.name + "`");
    }

    /* Buffs present now, written with the current time so the next session knows they were there. */
    private void save() {
	lastsave = System.currentTimeMillis();
	if(chr == null)
	    return;
	Map<String, String> present = new HashMap<>();
	for(Buff b : known) {
	    if(b.parent != list)
		continue;
	    try {
		Resource r = b.res.get();
		present.put(r.name, name(r));
	    } catch(Loading l) {
	    }
	}
	known.removeIf(b -> b.parent != list);
	synchronized(BuffWatch.class) {
	    Map<String, Seen> seen = load();
	    long t = System.currentTimeMillis();
	    seen.put(chr + "\t*", new Seen("", t));
	    for(Map.Entry<String, String> e : present.entrySet())
		seen.put(chr + "\t" + e.getKey(), new Seen(e.getValue(), t));
	    StringBuilder buf = new StringBuilder();
	    for(Map.Entry<String, Seen> e : seen.entrySet())
		buf.append(e.getKey()).append('\t').append(e.getValue().name.replace('\t', ' ')).append('\t').append(e.getValue().t).append('\n');
	    try {
		Path f = Store.dir().resolve(SEEN), tmp = Store.dir().resolve(SEEN + ".tmp");
		Files.write(tmp, buf.toString().getBytes(StandardCharsets.UTF_8));
		Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
	    } catch(Exception e) {
	    }
	}
    }

    /* CHR TAB RES -> name and last seen, in file order. */
    private static Map<String, Seen> load() {
	Map<String, Seen> ret = new LinkedHashMap<>();
	for(String[] r : seenlines())
	    ret.put(r[0] + "\t" + r[1], new Seen(r[2], Long.parseLong(r[3])));
	return(ret);
    }

    /* Every line of buffs.txt as CHR, RES, NAME, LASTSEEN. */
    public static List<String[]> seenlines() {
	List<String[]> ret = new ArrayList<>();
	try {
	    Path f = Store.dir().resolve(SEEN);
	    if(!Files.exists(f))
		return(ret);
	    for(String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
		String[] p = l.split("\t", -1);
		if(p.length < 4)
		    continue;
		try {
		    Long.parseLong(p[3]);
		    ret.add(p);
		} catch(NumberFormatException e) {
		}
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    /* The muted names and resources, lower case. */
    public static Set<String> mutes() {
	Set<String> ret = new LinkedHashSet<>();
	try {
	    Path f = Store.dir().resolve(MUTE);
	    if(Files.exists(f)) {
		for(String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
		    l = l.trim();
		    if(!l.isEmpty() && !l.startsWith("#"))
			ret.add(l.toLowerCase());
		}
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    public static void setmutes(Collection<String> m) throws java.io.IOException {
	StringBuilder buf = new StringBuilder("# Buffs not alerted when they appear (name or resource, one per line). Set with !mutebuff / !unmutebuff.\n");
	for(String s : m)
	    buf.append(s).append('\n');
	Files.write(Store.dir().resolve(MUTE), buf.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static boolean muted(String res, String name) {
	Set<String> m = mutes();
	return(m.contains(res.toLowerCase()) || m.contains(name.toLowerCase()));
    }
}
