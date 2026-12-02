package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.util.*;

/**
 * Named rectangular tile areas ("field", "storage", "field:flax", ...)
 * that bots work in, saved per character in ~/.haven-bot/zones-CHR.txt.
 *
 * A zone is stored as the persistent location of its top-left tile plus
 * its size, so it can be found again in later sessions and while it is
 * outside render range (Navigator gets the bot there first).
 */
public class Zones {
    public static class Zone {
	public final String name;
	public final Loc ul;
	public final Coord sz;

	public Zone(String name, Loc ul, Coord sz) {
	    this.name = name; this.ul = ul; this.sz = sz;
	}

	/** Current tile area, or null if the zone isn't in the current map segment. */
	public Area area(Locator lc) {
	    Coord2d c = lc.resolve(ul);
	    if(c == null)
		return(null);
	    return(Area.sized(c.add(MCache.tilesz.div(2)).floor(MCache.tilesz), sz));
	}

	/** Location of the zone's center, for navigating to it. */
	public Loc center() {
	    return(new Loc(ul.grid, ul.off.add(Coord2d.of(sz).mul(MCache.tilesz).div(2))));
	}
    }

    private final String file;
    private final Map<String, Zone> zones = new TreeMap<>();

    public Zones(String chrid) {
	this.file = "zones-" + Store.safe(chrid) + ".txt";
	for(String ln : Store.read(file)) {
	    String[] p = ln.split(" ");
	    try {
		zones.put(p[0], new Zone(p[0], Loc.decode(p[1]), Coord.of(Integer.parseInt(p[2]), Integer.parseInt(p[3]))));
	    } catch(RuntimeException e) {
	    }
	}
    }

    public synchronized Zone get(String name) {return(zones.get(name));}
    public synchronized Collection<Zone> all() {return(new ArrayList<>(zones.values()));}

    /** Saves tile area a under name (no spaces). Throws Loading if the map there isn't loaded. */
    public synchronized Zone set(Locator lc, String name, Area a) {
	Loc ul = lc.loc(Coord2d.of(a.ul).mul(MCache.tilesz));
	Zone z = new Zone(name, ul, a.sz());
	zones.put(name, z);
	save();
	return(z);
    }

    public synchronized void remove(String name) {
	zones.remove(name);
	save();
    }

    private void save() {
	List<String> out = new ArrayList<>();
	for(Zone z : zones.values())
	    out.add(String.format("%s %s %d %d", z.name, z.ul.encode(), z.sz.x, z.sz.y));
	Store.write(file, out);
    }
}
