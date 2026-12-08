package haven.bot;

import haven.*;
import java.util.*;

/*
 * One record per tree the bot planted, in treelog.txt, tab separated:
 * grid, tile in the grid, kind, planted (ms), sapling quality, grown (ms, 0 = not yet), seeds taken, season planted.
 */
public class TreeLog {
    public static final String FILE = "treelog.txt";

    public static class Rec {
	public String grid, tile, kind, season;
	public long planted, grown;
	public double q;
	public int seeds;

	String line() {
	    return(String.join("\t", grid, tile, kind, Long.toString(planted), String.format(Locale.ROOT, "%.1f", q), Long.toString(grown), Integer.toString(seeds), season));
	}
    }

    public static synchronized List<Rec> read() {
	List<Rec> ret = new ArrayList<>();
	for(String ln : Store.read(FILE)) {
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

    /* A tree was planted on tile tc: starts its record, replacing an older one on the same tile. */
    public static synchronized void planted(BotContext ctx, Coord tc, String kind, double q) {
	String[] ad;
	try {
	    ad = TileLog.address(ctx, tc);
	} catch(Loading l) {
	    return;
	}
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
}
