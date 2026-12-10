package haven.bot;

import haven.*;
import java.util.*;

/*
 * One record per tree spot, in treelog.txt, tab separated: grid, tile in the grid, kind, planted
 * (ms, 0 = not planted by the bot), sapling quality, grown (ms first seen grown, 0 = not yet), seeds
 * taken, season planted, time grown without a seed outside winter (ms), last check (ms), reported (0/1).
 */
public class TreeLog {
    public static final String FILE = "treelog.txt";
    /* Records of felled trees the bot planted, same format. */
    public static final String HISTORY = "treehistory.txt";
    /* A grown tree that gave no seed for this long outside winter is reported. */
    public static final long NOSEED = 14L * 24 * 3600 * 1000;

    public static class Rec {
	public String grid, tile, kind, season = "";
	public long planted, grown, waited, checked;
	public double q = -1;
	public int seeds;
	public boolean reported;

	String line() {
	    return(String.join("\t", grid, tile, kind, Long.toString(planted), String.format(Locale.ROOT, "%.1f", q), Long.toString(grown),
			       Integer.toString(seeds), season, Long.toString(waited), Long.toString(checked), reported ? "1" : "0"));
	}
    }

    public static synchronized List<Rec> read() {
	return(parse(Store.read(FILE)));
    }

    private static List<Rec> parse(List<String> lines) {
	List<Rec> ret = new ArrayList<>();
	for(String ln : lines) {
	    String[] f = ln.split("\t", -1);
	    if(f.length < 7)
		continue;
	    try {
		Rec r = new Rec();
		r.grid = f[0]; r.tile = f[1]; r.kind = f[2];
		r.planted = Long.parseLong(f[3]);
		r.q = Double.parseDouble(f[4]);
		r.grown = Long.parseLong(f[5]);
		r.seeds = Integer.parseInt(f[6]);
		r.season = (f.length > 7) ? f[7] : "";
		r.waited = (f.length > 8) ? Long.parseLong(f[8]) : 0;
		r.checked = (f.length > 9) ? Long.parseLong(f[9]) : 0;
		r.reported = (f.length > 10) && f[10].equals("1");
		ret.add(r);
	    } catch(NumberFormatException e) {
	    }
	}
	return(ret);
    }

    private static void write(List<Rec> recs) {
	List<String> out = new ArrayList<>();
	for(Rec r : recs)
	    out.add(r.line());
	Store.write(FILE, out);
    }

    private static String[] addr(BotContext ctx, Coord tc) {
	try {
	    return(TileLog.address(ctx, tc));
	} catch(Loading l) {
	    return(null);
	}
    }

    /* A tree was planted on tile tc: starts its record, replacing an older one on the same tile. */
    public static synchronized void planted(BotContext ctx, Coord tc, String kind, double q) {
	String[] ad = addr(ctx, tc);
	if(ad == null)
	    return;
	List<Rec> recs = read();
	recs.removeIf(r -> r.grid.equals(ad[0]) && r.tile.equals(ad[1]));
	Rec r = new Rec();
	r.grid = ad[0]; r.tile = ad[1]; r.kind = kind;
	r.planted = System.currentTimeMillis();
	r.q = q;
	r.season = TileLog.season(ctx);
	recs.add(r);
	write(recs);
    }

    /* The record of tile tc, made if there is none (a tree the bot didn't plant). */
    public static synchronized Rec get(BotContext ctx, Coord tc, String kind) {
	String[] ad = addr(ctx, tc);
	if(ad == null)
	    return(null);
	for(Rec r : read()) {
	    if(r.grid.equals(ad[0]) && r.tile.equals(ad[1]))
		return(r);
	}
	Rec r = new Rec();
	r.grid = ad[0]; r.tile = ad[1]; r.kind = kind;
	return(r);
    }

    public static synchronized void put(Rec n) {
	List<Rec> recs = read();
	recs.removeIf(r -> r.grid.equals(n.grid) && r.tile.equals(n.tile));
	recs.add(n);
	write(recs);
    }

    /* The tree on tile tc was felled: its record ends, kept in HISTORY if the bot planted it. */
    public static synchronized void felled(BotContext ctx, Coord tc) {
	String[] ad = addr(ctx, tc);
	if(ad == null)
	    return;
	List<Rec> recs = read();
	List<String> h = null;
	for(Rec r : recs) {
	    if(r.grid.equals(ad[0]) && r.tile.equals(ad[1]) && (r.planted > 0)) {
		if(h == null)
		    h = Store.read(HISTORY);
		h.add(r.line());
	    }
	}
	if(h != null)
	    Store.write(HISTORY, h);
	if(recs.removeIf(r -> r.grid.equals(ad[0]) && r.tile.equals(ad[1])))
	    write(recs);
    }

    /* Every record, felled ones included: for the growth report. */
    public static synchronized List<Rec> all() {
	List<Rec> ret = read();
	ret.addAll(parse(Store.read(HISTORY)));
	return(ret);
    }

    /* A grown tree was seen on tile tc: the first time is noted. */
    public static synchronized void seengrown(BotContext ctx, Coord tc, String kind) {
	Rec r = get(ctx, tc, kind);
	if((r == null) || (r.grown != 0))
	    return;
	r.grown = System.currentTimeMillis();
	put(r);
    }

    /*
     * A grown tree was checked and gave no seed: counts the time since the last check unless it is
     * winter now. True when it has now waited two weeks and wasn't reported yet (reported is set).
     */
    public static boolean noseed(Rec r, boolean winter) {
	long now = System.currentTimeMillis();
	if(r.grown == 0)
	    r.grown = now;
	if((r.checked > 0) && !winter)
	    r.waited += Math.max(0, now - r.checked);
	r.checked = now;
	if((r.waited >= NOSEED) && !r.reported) {
	    r.reported = true;
	    return(true);
	}
	return(false);
    }
}
