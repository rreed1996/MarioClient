package haven.bot;

import haven.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/*
 * Per-tile records of quality planting: what a tile was planted with, its
 * stages as seen, and what it gave. hist-tiles.txt, one record per line:
 *   id TAB key=value TAB ...
 * Keys: grid, tile, crop, field, char, planted, seed, interval, season, hive, mound,
 * stages (stage@time,...), harvested, harvest, result (higher, lower, same, lost).
 */
public class TileLog {
    public static final String FILE = "hist-tiles.txt";
    public static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /* Two qualities this close count as the same. */
    public static final double SAME = 0.1;
    /* The schedule's interval in minutes (mario.every), empty for a run started by hand. */
    public static final String EVERY = Utils.getprop("mario.every", "");
    private static final Random rnd = new Random();

    public static class Rec {
	public final String id;
	public final LinkedHashMap<String, String> f = new LinkedHashMap<>();
	Rec(String id) {this.id = id;}

	public String get(String k) {return(f.getOrDefault(k, ""));}
	public boolean open() {return(get("result").isEmpty());}

	public long time(String k) {return(parsetime(get(k)));}

	public double num(String k) {
	    try {
		return(Double.parseDouble(get(k)));
	    } catch(NumberFormatException e) {
		return(Double.NaN);
	    }
	}

	/* Stage -> when first seen, in the order seen. */
	public LinkedHashMap<Integer, Long> stages() {
	    LinkedHashMap<Integer, Long> ret = new LinkedHashMap<>();
	    for(String s : get("stages").split(",")) {
		int at = s.indexOf('@');
		if(at < 0)
		    continue;
		try {
		    ret.put(Integer.parseInt(s.substring(0, at).trim()), parsetime(s.substring(at + 1)));
		} catch(NumberFormatException e) {
		}
	    }
	    return(ret);
	}

	String line() {
	    StringBuilder b = new StringBuilder(id);
	    for(Map.Entry<String, String> e : f.entrySet())
		b.append('\t').append(e.getKey()).append('=').append(clean(e.getValue()));
	    return(b.toString());
	}
    }

    private static String clean(String s) {return((s == null) ? "" : s.replace('\t', ' ').replace('\n', ' ').trim());}

    public static String fmt(long t) {
	return(LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault()).format(TIME));
    }

    public static long parsetime(String s) {
	try {
	    return(LocalDateTime.parse(s.trim(), TIME).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
	} catch(RuntimeException e) {
	    return(0);
	}
    }

    static String q(double v) {return(String.format(Locale.ROOT, "%.1f", v));}

    public static synchronized List<Rec> read() {
	List<Rec> ret = new ArrayList<>();
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t", -1);
	    if(p[0].trim().isEmpty())
		continue;
	    Rec r = new Rec(p[0]);
	    for(int i = 1; i < p.length; i++) {
		int eq = p[i].indexOf('=');
		if(eq > 0)
		    r.f.put(p[i].substring(0, eq), p[i].substring(eq + 1));
	    }
	    ret.add(r);
	}
	return(ret);
    }

    static synchronized void write(List<Rec> recs) {
	List<String> lines = new ArrayList<>();
	for(Rec r : recs)
	    lines.add(r.line());
	Store.write(FILE, lines);
    }

    /* higher, lower or same: harvest against seed. */
    public static String result(double seed, double harvest) {
	if(Math.abs(harvest - seed) < SAME - 1e-9)
	    return("same");
	return((harvest > seed) ? "higher" : "lower");
    }

    /* The record's tile in this session's coordinates, or null if its grid isn't known here. */
    static Coord tile(BotContext ctx, Rec r) {
	return(tileat(ctx, r.get("grid"), r.get("tile")));
    }

    /* A tile's lasting address: {grid ID, "x,y" inside the grid}. Throws Loading if the map isn't loaded. */
    public static String[] address(BotContext ctx, Coord tc) {
	Locator.Loc loc = ctx.lc.loc(BotContext.tilecenter(tc));
	Coord in = loc.off.floor(MCache.tilesz);
	return(new String[] {Long.toString(loc.grid), in.x + "," + in.y});
    }

    /* The tile at an address in this session's coordinates, or null. */
    public static Coord tileat(BotContext ctx, String grid, String tile) {
	try {
	    String[] t = tile.split(",");
	    Coord tc = Coord.of(Integer.parseInt(t[0].trim()), Integer.parseInt(t[1].trim()));
	    Coord2d c = ctx.lc.resolve(new Locator.Loc(Long.parseLong(grid), BotContext.tilecenter(tc)));
	    return((c == null) ? null : BotContext.tileof(c));
	} catch(RuntimeException e) {
	    return(null);
	}
    }

    /* Open records of this crop in this field, by their tile here. */
    static Map<Coord, Rec> openin(BotContext ctx, List<Rec> recs, String crop, String field) {
	Map<Coord, Rec> ret = new HashMap<>();
	for(Rec r : recs) {
	    if(!r.open() || !r.get("crop").equals(crop) || !r.get("field").equals(field))
		continue;
	    Coord tc = tile(ctx, r);
	    if(tc != null)
		ret.put(tc, r);
	}
	return(ret);
    }

    /* Distance in whole tiles from tc to the nearest object named res, or "none". */
    static String nearest(BotContext ctx, String res, Coord tc) {
	Coord2d c = BotContext.tilecenter(tc);
	double best = Double.MAX_VALUE;
	for(Gob g : ctx.gobs(g -> res.equals(BotContext.resname(g))))
	    best = Math.min(best, g.rc.dist(c));
	return((best == Double.MAX_VALUE) ? "none" : Long.toString(Math.round(best / MCache.tilesz.x)));
    }

    public static String season(BotContext ctx) {
	try {
	    int is = ctx.gui.ui.sess.glob.ast.is;
	    List<String> names = GameFacts.list("cal.seasons");
	    return((is >= 0) && (is < names.size()) ? names.get(is) : Integer.toString(is));
	} catch(RuntimeException e) {
	    return("");
	}
    }

    /* "Summer, day 12 of 105, 14:35 game time", or "" before the server has sent the calendar. */
    public static String calendar(BotContext ctx) {
	try {
	    Astronomy a = ctx.gui.ui.sess.glob.ast;
	    if(a == null)
		return("");
	    String name = season(ctx);
	    name = name.isEmpty() ? name : (Character.toUpperCase(name.charAt(0)) + name.substring(1));
	    int mins = (int)Math.floor(a.dt * 24 * 60) % (24 * 60);
	    String time = String.format("%02d:%02d game time", mins / 60, mins % 60);
	    List<String> days = GameFacts.list("cal.seasondays");
	    if((a.is >= 0) && (a.is < days.size())) {
		int len = Integer.parseInt(days.get(a.is).trim());
		int day = Math.min(len, (int)Math.floor(a.sp * len) + 1);
		return(String.format("%s, day %d of %d, %s", name, day, len, time));
	    }
	    return(name + ", " + time);
	} catch(RuntimeException e) {
	    return("");
	}
    }

    /*
     * The bot planted tile tc of field with seed quality q. Starts its record;
     * an open record left on the same tile is closed as lost.
     */
    public static void planted(BotContext ctx, String crop, String field, Coord tc, double q) {
	try {
	    String[] ad = address(ctx, tc);
	    List<Rec> recs = read();
	    for(Rec r : recs) {
		if(r.open() && r.get("grid").equals(ad[0]) && r.get("tile").equals(ad[1]))
		    r.f.put("result", "lost");
	    }
	    long now = System.currentTimeMillis();
	    Rec r = new Rec(now + "-" + Integer.toHexString(rnd.nextInt(0x10000)));
	    r.f.put("grid", ad[0]);
	    r.f.put("tile", ad[1]);
	    r.f.put("crop", crop);
	    r.f.put("field", field);
	    r.f.put("char", ctx.gui.chrid);
	    r.f.put("planted", fmt(now));
	    r.f.put("seed", q(q));
	    r.f.put("interval", EVERY);
	    r.f.put("season", season(ctx));
	    r.f.put("hive", nearest(ctx, GameFacts.s("obj.beehive"), tc));
	    r.f.put("mound", nearest(ctx, GameFacts.s("obj.moundbed"), tc));
	    r.f.put("stages", "");
	    r.f.put("harvested", "");
	    r.f.put("harvest", "");
	    r.f.put("result", "");
	    recs.add(r);
	    write(recs);
	} catch(RuntimeException e) {
	    /* A missing record is better than a bot failing over it. */
	}
    }

    /*
     * Looks over the field: each recorded tile's new stage is noted, and a
     * recorded tile found empty or holding another crop is closed as lost.
     */
    public static void observe(BotContext ctx, String crop, String plantres, String field, Area tiles) {
	try {
	    List<Rec> recs = read();
	    Map<Coord, Rec> open = openin(ctx, recs, crop, field);
	    if(open.isEmpty())
		return;
	    Map<Coord, Gob> plants = new HashMap<>();
	    for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(GameFacts.s("dir.plants")))))
		plants.put(BotContext.tileof(g.rc), g);
	    String now = fmt(System.currentTimeMillis());
	    boolean changed = false;
	    for(Map.Entry<Coord, Rec> e : open.entrySet()) {
		if(!tiles.contains(e.getKey()))
		    continue;
		Rec r = e.getValue();
		Gob g = plants.get(e.getKey());
		if((g == null) || !plantres.equals(BotContext.resname(g))) {
		    /* Empty only counts on plowed ground the map has loaded. */
		    if((g != null) || ctx.plowed(e.getKey())) {
			r.f.put("result", "lost");
			changed = true;
		    }
		    continue;
		}
		int st = CropMarker.stage(g);
		LinkedHashMap<Integer, Long> seen = r.stages();
		int last = 0;
		for(int s : seen.keySet())
		    last = Math.max(last, s);
		if(st > last) {
		    String was = r.get("stages");
		    r.f.put("stages", (was.isEmpty() ? "" : (was + ",")) + st + "@" + now);
		    changed = true;
		}
	    }
	    if(changed)
		write(recs);
	} catch(RuntimeException e) {
	}
    }

    /*
     * Tile tc of field was harvested and gave quality q (NaN: not known yet,
     * the record stays open). Its stage at harvest is noted first.
     */
    public static void harvested(BotContext ctx, String crop, String field, Coord tc, int stage, double q) {
	try {
	    List<Rec> recs = read();
	    Rec r = openin(ctx, recs, crop, field).get(tc);
	    if(r == null)
		return;
	    long now = System.currentTimeMillis();
	    int last = 0;
	    for(int s : r.stages().keySet())
		last = Math.max(last, s);
	    if(stage > last) {
		String was = r.get("stages");
		r.f.put("stages", (was.isEmpty() ? "" : (was + ",")) + stage + "@" + fmt(now));
	    }
	    r.f.put("harvested", fmt(now));
	    if(!Double.isNaN(q)) {
		r.f.put("harvest", q(q));
		r.f.put("result", result(r.num("seed"), q));
	    }
	    write(recs);
	} catch(RuntimeException e) {
	}
    }

    /* A harvested tile whose quality came later (a head opened in the inventory). */
    public static void gave(BotContext ctx, String crop, String field, Coord tc, double q) {
	try {
	    List<Rec> recs = read();
	    Rec r = openin(ctx, recs, crop, field).get(tc);
	    if((r == null) || r.get("harvested").isEmpty() || Double.isNaN(q))
		return;
	    r.f.put("harvest", q(q));
	    r.f.put("result", result(r.num("seed"), q));
	    write(recs);
	} catch(RuntimeException e) {
	}
    }

    /* Recorded tiles of field harvested this run but still waiting for their quality. */
    public static List<Coord> waiting(BotContext ctx, String crop, String field) {
	List<Coord> ret = new ArrayList<>();
	try {
	    for(Map.Entry<Coord, Rec> e : openin(ctx, read(), crop, field).entrySet()) {
		if(!e.getValue().get("harvested").isEmpty())
		    ret.add(e.getKey());
	    }
	} catch(RuntimeException e) {
	}
	return(ret);
    }
}
