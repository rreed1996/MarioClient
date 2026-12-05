package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * walktest tiles=10   walks about that many tiles away and back to where it
 * started (owner: a short bot to test scheduled runs and their recordings,
 * which the quality farm is too long for). Tries east, north, west, south,
 * then the diagonals, until one can be walked; fails only if none can.
 */
public class WalkTestBot extends Bot {
    private static final String[] NAMES = {"east", "north", "west", "south", "north-east", "north-west", "south-west", "south-east"};
    private static final int[][] DIRS = {{1, 0}, {0, -1}, {-1, 0}, {0, 1}, {1, -1}, {-1, -1}, {-1, 1}, {1, 1}};

    public void run(BotContext ctx, Map<String, String> args) {
	int tiles = Math.max(1, Math.min(50, Integer.parseInt(arg(args, "tiles", "10"))));
	Gob pl = ctx.player();
	if(pl == null)
	    throw(new IllegalStateException("No player"));
	Coord2d home = pl.rc;
	double d = tiles * MCache.tilesz.x;
	ctx.log("Walk test: %d tiles out and back", tiles);
	String went = null;
	for(int i = 0; i < DIRS.length; i++) {
	    ctx.check();
	    double s = ((DIRS[i][0] != 0) && (DIRS[i][1] != 0)) ? Math.sqrt(0.5) : 1;
	    Coord2d to = home.add(DIRS[i][0] * d * s, DIRS[i][1] * d * s);
	    ctx.note("Walking %d tiles %s", tiles, NAMES[i]);
	    if(ctx.walker.walk(to, MCache.tilesz.x, Collections.emptySet(), 60000) == Walker.Outcome.ARRIVED) {
		went = NAMES[i];
		break;
	    }
	    ctx.log("Walk test: couldn't walk %s, trying another way", NAMES[i]);
	    /* Back home before the next try, so each try starts from the same spot. */
	    ctx.walker.walk(home, 2, Collections.emptySet(), 60000);
	}
	if(went == null)
	    throw(new IllegalStateException("Couldn't walk " + tiles + " tiles in any direction"));
	ctx.note("Walking back to where it started");
	if(ctx.walker.walk(home, 2, Collections.emptySet(), 120000) != Walker.Outcome.ARRIVED)
	    throw(new IllegalStateException("Couldn't get back to where it started"));
	ctx.log("Walk test: walked %d tiles %s and back", tiles, went);
    }
}
