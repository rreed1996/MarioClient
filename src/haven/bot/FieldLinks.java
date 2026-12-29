package haven.bot;

import haven.*;
import java.util.*;

/*
 * A field's seed area ("seedsfrom:ID") and its plowed tiles as last counted
 * ("plowed:N"), kept with the field's roles but not shown as roles. A Quality
 * seeds area's fill percentage rides on its role ("qseeds:60").
 */
public class FieldLinks {
    public static final String LINK = "seedsfrom", PLOWED = "plowed", SWILL = "swillfield", TROUGH = "troughat", HIVES = "beehives";
    public static final int QPCT = 50;

    /* Specs that are settings, not roles. */
    public static boolean hidden(String spec) {
	String r = name(spec);
	return(r.equalsIgnoreCase(LINK) || r.equalsIgnoreCase(PLOWED) || r.equalsIgnoreCase(SWILL) || r.equalsIgnoreCase(HIVES) || r.equalsIgnoreCase(TROUGH) || r.equalsIgnoreCase(Areas.STOREFILL) || r.equalsIgnoreCase(Areas.LIQUID) || Mill.isspec(spec) || Liftables.isspec(spec) || OpenSide.isspec(spec) || Arrival.isspec(spec) || Landscape.isspec(spec) || Coops.isspec(spec) || Pottery.isspec(spec));
    }

    private static String name(String spec) {
	int c = spec.indexOf(':');
	return((c < 0) ? spec : spec.substring(0, c));
    }

    private static int num(Areas.Area a, String key) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && name(s).equalsIgnoreCase(key)) {
		try {
		    return(Integer.parseInt(s.substring(c + 1).trim()));
		} catch(NumberFormatException e) {
		    return(0);
		}
	    }
	}
	return(0);
    }

    /* specs with key set to n (0 removes it). */
    private static List<String> withnum(List<String> specs, String key, int n) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    if(!name(s).equalsIgnoreCase(key))
		ret.add(s);
	}
	if(n > 0)
	    ret.add(key + ":" + n);
	return(ret);
    }

    public static boolean seedarea(Areas.Area a) {
	return(a.has(Areas.BULKSEED, null) || a.has("seedsort", null) || a.has(Areas.QSEEDS, null));
    }

    /* The seed area field f names, or null if none or gone. */
    public static Areas.Area source(Areas areas, Areas.Area f) {
	int id = num(f, LINK);
	Areas.Area s = (id > 0) ? areas.get(id) : null;
	return(((s != null) && seedarea(s)) ? s : null);
    }

    public static List<String> withsource(List<String> specs, int id) {
	return(withnum(specs, LINK, id));
    }

    public static int plowed(Areas.Area f) {
	return(num(f, PLOWED));
    }

    /* The crop a field's Crop role names ("crop:Barley"), or "". */
    public static String crop(Areas.Area f) {
	for(String s : f.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && name(s).equalsIgnoreCase("crop"))
		return(s.substring(c + 1).trim());
	}
	return("");
    }

    /* Counts the field's plowed tiles (the character is there) and keeps the number if it changed. */
    public static int count(BotContext ctx, Areas.Area f, Area tiles) {
	int n = 0;
	for(Coord c : tiles) {
	    if(ctx.plowed(c))
		n++;
	}
	if(n != plowed(f)) {
	    List<String> sp = withnum(f.specs, PLOWED, n);
	    f.specs.clear();
	    f.specs.addAll(sp);
	    ctx.areas.save();
	}
	return(n);
    }

    /*
     * Units of item the fields linked to seed area a take to replant: plowed
     * tiles x per tile, summed. A field with no crop named counts the item by
     * its kind (seeds or produce). 0 when no linked field was counted.
     */
    public static int need(Areas areas, Areas.Area a, String item) {
	int n = 0;
	for(Areas.Area f : areas.all()) {
	    if((source(areas, f) != a) || (plowed(f) <= 0))
		continue;
	    Crops.Crop c = Crops.find(crop(f));
	    if(c == null) {
		n += plowed(f) * Crops.pertileof(item.contains("seed"));
		continue;
	    }
	    for(boolean seed : new boolean[] {true, false}) {
		String it = Crops.item(c, seed);
		if((it != null) && Areas.matchpat(item, it)) {
		    n += plowed(f) * (c.group.equals(Crops.MULTI) ? c.pertile(seed) : c.pertile);
		    break;
		}
	    }
	}
	return(n);
    }

    /* How full a Quality seeds area's chests are kept, in percent of their squares. */
    public static int qpct(Areas.Area a) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && name(s).equalsIgnoreCase(Areas.QSEEDS)) {
		try {
		    int p = Integer.parseInt(s.substring(c + 1).trim());
		    return(Math.max(0, Math.min(100, p)));
		} catch(NumberFormatException e) {
		    return(QPCT);
		}
	    }
	}
	return(QPCT);
    }

    /* specs with the Quality seeds role's percentage set (0 or the default: none written). */
    public static List<String> withqpct(List<String> specs, int p) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    if(name(s).equalsIgnoreCase(Areas.QSEEDS))
		ret.add(((p > 0) && (p != QPCT)) ? (Areas.QSEEDS + ":" + p) : Areas.QSEEDS);
	    else
		ret.add(s);
	}
	return(ret);
    }

    /* A Swill field: what its seed area doesn't keep, and its other produce, go to swill instead of Storage. */
    public static boolean swill(Areas.Area f) {
	return(num(f, SWILL) > 0);
    }

    public static List<String> withswill(List<String> specs, boolean on) {
	return(withnum(specs, SWILL, on ? 1 : 0));
    }

    /* A field with beehives standing in or beside it: the honey job visits it. */
    public static boolean hives(Areas.Area f) {
	return(num(f, HIVES) > 0);
    }

    public static List<String> withhives(List<String> specs, boolean on) {
	return(withnum(specs, HIVES, on ? 1 : 0));
    }

    /* The Swill trough area field f pours its swill into, or null if none or gone. */
    public static Areas.Area trough(Areas areas, Areas.Area f) {
	int id = num(f, TROUGH);
	Areas.Area t = (id > 0) ? areas.get(id) : null;
	return(((t != null) && t.has(Swill.FTROUGH, null)) ? t : null);
    }

    public static List<String> withtrough(List<String> specs, int id) {
	return(withnum(specs, TROUGH, id));
    }

    /* Seed area a feeds only Swill fields (at least one). */
    public static boolean swillseeds(Areas areas, Areas.Area a) {
	boolean any = false;
	for(Areas.Area f : areas.all()) {
	    if(source(areas, f) != a)
		continue;
	    if(!swill(f))
		return(false);
	    any = true;
	}
	return(any);
    }

    /*
     * The field a farm run is working on (this thread), so storing and
     * fetching keep to its own Seeds from area, and a Swill field's surplus
     * goes to swill. Also set by Manage inventory for a Swill field's seed area.
     */
    private static final ThreadLocal<Areas.Area> CURFIELD = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> CURSWILL = new ThreadLocal<>();

    public static Areas.Area current() {return(CURFIELD.get());}

    /* The current field's Seeds from area, or null (no field, or none set). */
    public static Areas.Area cursource(Areas areas) {
	Areas.Area f = CURFIELD.get();
	return((f == null) ? null : source(areas, f));
    }

    /* Surplus goes to swill, not Storage areas. */
    public static boolean toswill() {
	Boolean b = CURSWILL.get();
	if((b != null) && b)
	    return(true);
	Areas.Area f = CURFIELD.get();
	return((f != null) && swill(f));
    }

    public static class Scope implements AutoCloseable {
	private final Areas.Area pf;
	private final Boolean ps;
	Scope(Areas.Area f, Boolean sw) {
	    pf = CURFIELD.get(); ps = CURSWILL.get();
	    CURFIELD.set(f); CURSWILL.set(sw);
	}
	public void close() {
	    CURFIELD.set(pf); CURSWILL.set(ps);
	}
    }

    /* Within a farm run on field f. */
    public static Scope field(Areas.Area f) {return(new Scope(f, null));}
    /* Surplus to swill (Manage inventory on a Swill field's seed area). */
    public static Scope swillonly(boolean on) {return(new Scope(CURFIELD.get(), on));}
}
