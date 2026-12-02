package haven.bot;

import haven.*;
import java.util.*;

/**
 * Persistent positions.
 *
 * The coordinates the client sees (Gob.rc) are only meaningful for the
 * current session and instance. Map grids, however, have permanent IDs,
 * and the minimap file (MapFile) remembers where every grid it has seen
 * lies within its map segment. So a position is stored as Loc = grid ID
 * + offset inside that grid, which can be:
 *
 *  - turned back into session coordinates whenever any grid of the same
 *    segment is loaded, even if the Loc's own grid is far outside render
 *    range, and
 *  - compared with other Locs (distance) through segment coordinates,
 *    without anything being loaded at all.
 *
 * Different segments correspond to places that are not connected by
 * walking: house interiors, cellars, mine levels, or parts of the world the
 * minimap has not linked yet. Getting between them takes a portal (see
 * NavGraph).
 */
public class Locator {
    public static class Loc {
	public final long grid;
	public final Coord2d off;

	public Loc(long grid, Coord2d off) {
	    this.grid = grid;
	    this.off = off;
	}

	public String encode() {
	    return(String.format(Locale.ROOT, "%d:%.2f:%.2f", grid, off.x, off.y));
	}

	public static Loc decode(String s) {
	    String[] p = s.split(":");
	    return(new Loc(Long.parseLong(p[0]), Coord2d.of(Double.parseDouble(p[1]), Double.parseDouble(p[2]))));
	}

	public String toString() {return(encode());}
    }

    /** A position in a map segment's own coordinate system. */
    public static class SegPos {
	public final long seg;
	public final Coord2d c;
	public SegPos(long seg, Coord2d c) {this.seg = seg; this.c = c;}
    }

    private final GameUI gui;

    public Locator(GameUI gui) {
	this.gui = gui;
    }

    MCache map() {return(gui.ui.sess.glob.map);}

    MapFile file() {
	MapWnd wnd = gui.mapfile;
	return((wnd == null) ? null : wnd.file);
    }

    private MapFile.GridInfo info(long gridid) {
	MapFile file = file();
	if(file == null)
	    return(null);
	file.lock.readLock().lock();
	try {
	    return(file.gridinfo.get(gridid));
	} finally {
	    file.lock.readLock().unlock();
	}
    }

    private static Coord2d gridorigin(MCache.Grid g) {
	return(g.ul.mul(MCache.tilesz));
    }

    /** Persistent location of session coordinate rc. Throws Loading if the map there isn't loaded. */
    public Loc loc(Coord2d rc) {
	MCache.Grid g = map().getgridt(rc.floor(MCache.tilesz));
	return(new Loc(g.id, rc.sub(gridorigin(g))));
    }

    public Loc here() {
	Gob pl = gui.map.player();
	if(pl == null)
	    throw(new Loading("No player"));
	return(loc(pl.rc));
    }

    /** Segment the given grid belongs to according to the minimap, or -1. */
    public long segment(long gridid) {
	MapFile.GridInfo i = info(gridid);
	return((i == null) ? -1 : i.seg);
    }

    /** Segment the player is currently in, or -1 if the minimap doesn't know it (yet). */
    public long cursegment() {
	try {
	    return(segment(here().grid));
	} catch(Loading l) {
	    return(-1);
	}
    }

    public SegPos segpos(Loc l) {
	MapFile.GridInfo i = info(l.grid);
	if(i == null)
	    return(null);
	return(new SegPos(i.seg, i.sc.mul(MCache.cmaps).mul(MCache.tilesz).add(l.off)));
    }

    /** Distance between two Locs if they are in the same segment, else +inf. */
    public double dist(Loc a, Loc b) {
	if(a.grid == b.grid)
	    return(a.off.dist(b.off));
	SegPos pa = segpos(a), pb = segpos(b);
	if((pa == null) || (pb == null) || (pa.seg != pb.seg))
	    return(Double.POSITIVE_INFINITY);
	return(pa.c.dist(pb.c));
    }

    /**
     * Session coordinates of l, or null if l is not in the segment the
     * player is in now. l's own grid does not need to be loaded.
     */
    public Coord2d resolve(Loc l) {
	MCache map = map();
	MCache.Grid own = map.findgrid(l.grid);
	if(own != null)
	    return(gridorigin(own).add(l.off));
	MapFile.GridInfo ti = info(l.grid);
	if(ti == null)
	    return(null);
	for(MCache.Grid g : map.loadedgrids()) {
	    MapFile.GridInfo gi = info(g.id);
	    if((gi != null) && (gi.seg == ti.seg)) {
		Coord tul = g.ul.add(ti.sc.sub(gi.sc).mul(MCache.cmaps));
		return(tul.mul(MCache.tilesz).add(l.off));
	    }
	}
	return(null);
    }

    /** Whether the tiles around session coordinate rc are loaded. */
    public boolean loaded(Coord2d rc) {
	try {
	    map().getgridt(rc.floor(MCache.tilesz));
	    return(true);
	} catch(Loading l) {
	    return(false);
	}
    }
}
