package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * trees area= do=plan
 * Tree farming in the areas with the Tree farm role. plan: what stands on each spot of the grid.
 */
public class TreeBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	String an = arg(args, "area", "");
	String what = arg(args, "do", "plan");
	List<Areas.Area> farms = new ArrayList<>();
	if(!an.isEmpty()) {
	    Areas.Area z = ctx.areas.byname(an);
	    if(z == null)
		throw(new IllegalStateException("No area named " + an));
	    if(Trees.farm(z) == null)
		throw(new IllegalStateException(an + " doesn't have the Tree farm role"));
	    farms.add(z);
	} else {
	    for(Areas.Area z : ctx.areas.all()) {
		if(Trees.farm(z) != null)
		    farms.add(z);
	    }
	    if(farms.isEmpty())
		throw(new IllegalStateException("No area with the Tree farm role. Open Bots > Areas and give an area that role."));
	}
	if(!what.equals("plan"))
	    throw(new IllegalStateException("trees do=" + what + " isn't built yet; do=plan shows the grid"));
	for(Areas.Area z : farms)
	    plan(ctx, z);
    }

    /* What stands on a spot of the grid. */
    public static class Spot {
	public final Coord tile;
	public Gob tree, stump;
	Spot(Coord tile) {this.tile = tile;}
	public boolean empty() {return((tree == null) && (stump == null));}
    }

    /* The grid of farm z with the trees and stumps standing on it. The area must be in view. */
    public static List<Spot> grid(BotContext ctx, haven.Area tiles, Trees.Farm f) {
	Map<Coord, Spot> at = new LinkedHashMap<>();
	for(Coord tc : Trees.spots(tiles, f.ew, f.ns))
	    at.put(tc, new Spot(tc));
	for(Gob g : ctx.gobs(BotContext.inarea(tiles))) {
	    String nm = BotContext.resname(g);
	    Spot s = at.get(BotContext.tileof(g.rc));
	    if(s == null)
		continue;
	    if(Trees.isstump(nm))
		s.stump = g;
	    else if(Trees.istree(nm))
		s.tree = g;
	}
	return(new ArrayList<>(at.values()));
    }

    private void plan(BotContext ctx, Areas.Area z) {
	Trees.Farm f = Trees.farm(z);
	haven.Area tiles = ctx.arrive(z);
	List<Spot> grid = grid(ctx, tiles, f);
	int empty = 0, grown = 0, growing = 0, other = 0, stumps = 0;
	for(Spot s : grid) {
	    if(s.stump != null)
		stumps++;
	    if(s.tree == null) {
		if(s.stump == null)
		    empty++;
	    } else if(!Trees.iskind(BotContext.resname(s.tree), f.kind)) {
		other++;
	    } else if(Trees.grown(s.tree)) {
		grown++;
	    } else {
		growing++;
	    }
	}
	int off = 0, logs = 0;
	Set<Coord> spots = new HashSet<>();
	for(Spot s : grid)
	    spots.add(s.tile);
	for(Gob g : ctx.gobs(BotContext.inarea(tiles))) {
	    String nm = BotContext.resname(g);
	    if(Trees.islog(nm))
		logs++;
	    else if((Trees.istree(nm) || Trees.isstump(nm)) && !spots.contains(BotContext.tileof(g.rc)))
		off++;
	}
	String s = String.format("Tree farm %s (%s, gaps %d east-west, %d north-south; %d x %d tiles): %d spots, %d empty, %d growing, %d fully grown, %d stumps%s%s%s",
				 z.name, f.kind.isEmpty() ? "no tree kind set" : f.kind, f.ew, f.ns, tiles.sz().x, tiles.sz().y,
				 grid.size(), empty, growing, grown, stumps,
				 (other > 0) ? (", " + other + " of another kind") : "",
				 (off > 0) ? (", " + off + " trees or stumps off the grid") : "",
				 (logs > 0) ? (", " + logs + " logs lying there") : "");
	ctx.log("%s", s);
	Notify.info("%s", s);
    }
}
