package haven.bot;

import haven.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/*
 * Alerts the notifications channel when a buff appears that the character
 * didn't have at the end of its last session (a realm buff like a broken
 * Thingpeace shows up this way at login), and when a buff's text changes
 * (numbers ignored, so a percentage or timer ticking doesn't count),
 * including a change since the last session. Buffs named in buffmute.txt
 * (set with !mutebuff) are not alerted when they appear; "text:NAME" lines
 * also silence their text changes.
 *
 * buffs.txt keeps, per character, when each buff was last seen and its text:
 * CHR TAB RES TAB NAME TAB LASTSEEN-MS TAB TEXT, with RES "*" for the login time.
 */
public class BuffWatch {
    public static final String SEEN = "buffs.txt", MUTE = "buffmute.txt", TEXTMUTE = "text:";
    /* A buff seen within this long before the last session ended counts as already there. */
    private static final long GAP = 3 * 60 * 1000;
    /* How often the times of buffs still present are written back. */
    private static final long SAVEMS = 60 * 1000;
    /* Buffs added within this long of each other go in one alert. */
    private static final double BATCH = 5;
    /* A buff's text is first compared this long after it appears (its tooltip comes a moment after it). */
    private static final double SETTLE = 10;
    private static final double TEXTEVERY = 5;

    private static class Seen {
	String name, text;
	long t;
	Seen(String name, long t, String text) {this.name = name; this.t = t; this.text = text;}
    }

    private final Bufflist list;
    private final List<Buff> pending = new ArrayList<>();
    /* Buffs present, with when they appeared. */
    private final Map<Buff, Double> known = new HashMap<>();
    /* The settled text of each present buff (absent until settled). */
    private final Map<Buff, String> texts = new HashMap<>();
    private final List<String> fresh = new ArrayList<>();
    private double since = -1, now = 0, lasttext = 0;
    private long lastsave = 0;
    /* The character's last login time and buff texts from the previous session, read once. */
    private Long prevalive = null;
    private Map<String, Seen> prev = null;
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
		prev = load();
		Seen a = prev.get(chr + "\t*");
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
		known.put(b, now);
		check(res);
	    }
	    if(!fresh.isEmpty() && (now - since > BATCH)) {
		Notify.alert("buff-" + chr + "-" + String.join(",", fresh),
			     "New buff%s on %s: %s. Mute one with `!mutebuff NAME`, list them with `!buffs`.",
			     (fresh.size() == 1) ? "" : "s", chr, String.join("; ", fresh));
		fresh.clear();
	    }
	    if(now - lasttext > TEXTEVERY) {
		lasttext = now;
		checktexts();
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
	Seen s = load().get(chr + "\t" + res.name);
	/* There at the end of the last session, or seen earlier in this one and not gone since. */
	boolean was = (s != null) && ((Math.abs(s.t - prevalive) <= GAP) || (s.t >= System.currentTimeMillis() - SAVEMS - GAP));
	save();
	if(was || muted(res.name, name))
	    return;
	String line = "**" + name + "**";
	Resource.Pagina pag = res.layer(Resource.pagina);
	if((pag != null) && !pag.text.isEmpty())
	    line += " (" + clip(pag.text.replaceAll("\\$[a-z]+(\\[[^\\]]*\\])?\\{|\\}", "")) + ")";
	if(fresh.isEmpty())
	    since = now;
	fresh.add(line + " `" + res.name + "`");
    }

    private static String clip(String s) {
	s = s.replaceAll("\\s+", " ").trim();
	return((s.length() > 200) ? (s.substring(0, 197) + "...") : s);
    }

    /* The words of a buff's tooltip info (not its fixed description), or null while it loads. */
    public static String text(Buff b) {
	try {
	    StringBuilder buf = new StringBuilder();
	    for(ItemInfo i : b.info())
		text(i, buf);
	    return(buf.toString().replaceAll("\\s+", " ").replaceAll("[; ]+$", "").trim());
	} catch(Loading l) {
	    return(null);
	} catch(Exception e) {
	    return(null);
	}
    }

    private static void text(ItemInfo i, StringBuilder buf) {
	if(i instanceof ItemInfo.Pagina)
	    return;
	if(i instanceof ItemInfo.Name) {
	    buf.append(((ItemInfo.Name)i).str.text).append("; ");
	} else if(i instanceof ItemInfo.AdHoc) {
	    buf.append(((ItemInfo.AdHoc)i).str.text).append("; ");
	} else if(i instanceof ItemInfo.Contents) {
	    for(ItemInfo s : ((ItemInfo.Contents)i).sub)
		text(s, buf);
	} else {
	    /* Info from the server's own classes: their public words and numbers. */
	    StringBuilder part = new StringBuilder();
	    for(java.lang.reflect.Field f : i.getClass().getFields()) {
		if(java.lang.reflect.Modifier.isStatic(f.getModifiers()))
		    continue;
		try {
		    Object v = f.get(i);
		    if(v instanceof String)
			part.append(v).append(' ');
		    else if(v instanceof Text)
			part.append(((Text)v).text).append(' ');
		    else if(v instanceof Number)
			part.append(v).append(' ');
		} catch(Exception e) {
		}
	    }
	    if(part.length() > 0)
		buf.append(part.toString().trim()).append("; ");
	}
    }

    /* Text with the numbers taken out, for comparing. */
    public static String norm(String text) {
	return(text.replaceAll("[0-9]+([.,:][0-9]+)*", "#").replaceAll("\\s+", " ").trim());
    }

    private void checktexts() {
	for(Map.Entry<Buff, Double> e : known.entrySet()) {
	    Buff b = e.getKey();
	    if((b.parent != list) || (now - e.getValue() < SETTLE))
		continue;
	    Resource res;
	    try {
		res = b.res.get();
	    } catch(Loading l) {
		continue;
	    }
	    String t = text(b);
	    if((t == null) || t.isEmpty())
		continue;
	    String old;
	    if(texts.containsKey(b)) {
		old = texts.get(b);
	    } else {
		/* First settled text: compare with the last session's, if the buff was there then. */
		Seen s = prev.get(chr + "\t" + res.name);
		old = ((s != null) && (Math.abs(s.t - prevalive) <= GAP)) ? s.text : null;
	    }
	    texts.put(b, t);
	    if((old == null) || old.isEmpty() || norm(old).equals(norm(t)))
		continue;
	    String name = name(res);
	    if(textmuted(res.name, name))
		continue;
	    Notify.alert("bufftext-" + chr + "-" + res.name + "-" + norm(t),
			 "Buff changed on %s: **%s** now says \"%s\" (was \"%s\"). `!mutebuff %s all` silences its changes.",
			 chr, name, clip(t), clip(old), name);
	    lastsave = 0;
	}
    }

    /* Buffs present now, written with the current time so the next session knows they were there. */
    private void save() {
	lastsave = System.currentTimeMillis();
	if(chr == null)
	    return;
	known.keySet().removeIf(b -> b.parent != list);
	texts.keySet().removeIf(b -> !known.containsKey(b));
	Map<String, Seen> present = new HashMap<>();
	long t = System.currentTimeMillis();
	for(Buff b : known.keySet()) {
	    try {
		Resource r = b.res.get();
		present.put(r.name, new Seen(name(r), t, texts.get(b)));
	    } catch(Loading l) {
	    }
	}
	synchronized(BuffWatch.class) {
	    Map<String, Seen> seen = load();
	    seen.put(chr + "\t*", new Seen("", t, ""));
	    for(Map.Entry<String, Seen> e : present.entrySet()) {
		Seen n = e.getValue(), o = seen.get(chr + "\t" + e.getKey());
		/* Not settled yet: keep the text saved before. */
		if(n.text == null)
		    n.text = (o == null) ? "" : o.text;
		seen.put(chr + "\t" + e.getKey(), n);
	    }
	    StringBuilder buf = new StringBuilder();
	    for(Map.Entry<String, Seen> e : seen.entrySet()) {
		Seen s = e.getValue();
		buf.append(e.getKey()).append('\t').append(s.name.replace('\t', ' ')).append('\t').append(s.t)
		    .append('\t').append(s.text.replace('\t', ' ').replace('\n', ' ')).append('\n');
	    }
	    try {
		Path f = Store.dir().resolve(SEEN), tmp = Store.dir().resolve(SEEN + ".tmp");
		Files.write(tmp, buf.toString().getBytes(StandardCharsets.UTF_8));
		Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
	    } catch(Exception e) {
	    }
	}
    }

    /* CHR TAB RES -> name, last seen and text, in file order. */
    private static Map<String, Seen> load() {
	Map<String, Seen> ret = new LinkedHashMap<>();
	for(String[] r : seenlines())
	    ret.put(r[0] + "\t" + r[1], new Seen(r[2], Long.parseLong(r[3]), r[4]));
	return(ret);
    }

    /* Every line of buffs.txt as CHR, RES, NAME, LASTSEEN, TEXT. */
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
		    ret.add(new String[] {p[0], p[1], p[2], p[3], (p.length > 4) ? p[4] : ""});
		} catch(NumberFormatException e) {
		}
	    }
	} catch(Exception e) {
	}
	return(ret);
    }

    /* The muted names and resources, lower case; "text:NAME" silences text changes too. */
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
	StringBuilder buf = new StringBuilder("# Buffs not alerted when they appear (name or resource, one per line); text:NAME also silences its text changes. Set with !mutebuff / !unmutebuff.\n");
	for(String s : m)
	    buf.append(s).append('\n');
	Files.write(Store.dir().resolve(MUTE), buf.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static boolean muted(String res, String name) {
	Set<String> m = mutes();
	return(m.contains(res.toLowerCase()) || m.contains(name.toLowerCase()));
    }

    public static boolean textmuted(String res, String name) {
	Set<String> m = mutes();
	return(m.contains(TEXTMUTE + res.toLowerCase()) || m.contains(TEXTMUTE + name.toLowerCase()));
    }
}
