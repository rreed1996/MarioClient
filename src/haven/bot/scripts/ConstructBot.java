package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * construct area=AREA
 * Builds what the Construction areas plan: at every planned spot with nothing on
 * it, the building's sign is placed from the build menu (act.build and the building's name, then a
 * place at the spot with the area's facing), and the sign is built as the Build bot builds any sign,
 * its materials fetched from storage as chosen in the Construction groups. A spot that already holds
 * a sign has that sign built; one that holds the building, or anything else, is left.
 * The spots furthest from where the character arrives are done first, so it doesn't wall itself in.
 * Spots that couldn't be reached, placed or finished are tried again at the end, as long as that builds some.
 */
public class ConstructBot extends Bot {
    /* An object this near a spot's middle stands on it. */
    static final double ON = MCache.tilesz.x * 0.45;
    /* Objects are surely in view this near the character. */
    static final double SEE = 20 * MCache.tilesz.x;

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	List<Areas.Area> todo = areas(ctx, arg(args, "area", "").trim());
	int built = 0, placed = 0, blocked = 0, started = 0, unfinished = 0;
	String why = null;
	/* The area's spots still to be tried again. */
	List<Locator.Loc> missed = new ArrayList<>();
	outer:
	for(Areas.Area a : todo) {
	    ctx.check();
	    Construction.Plan p = Construction.plan(a);
	    if((p == null) || p.build.isEmpty()) {
		ctx.log("Construct: %s has no building chosen (Areas, its role settings)", a.name);
		continue;
	    }
	    Construction.Kind k = Construction.known(p.build);
	    String title = (k != null) ? k.title : p.build;
	    haven.Area tiles = ctx.arrive(a);
	    Coord2d from = ctx.mypos();
	    List<Coord2d> spots = Construction.spots(tiles, p);
	    spots.sort(Comparator.comparingDouble((Coord2d c) -> -c.dist(from)));
	    /*
	     * An area can reach beyond what is in view: the character walks it once, to within SEE of
	     * every spot, and notes the signs standing there. Signs already standing (an earlier run's,
	     * started or not) are gone on with first.
	     */
	    List<Coord2d> begun = new ArrayList<>();
	    int tobuild = 0;
	    {
		List<Coord2d> unseen = new ArrayList<>(spots), seenfrom = new ArrayList<>();
		seenfrom.add(from);
		while(!unseen.isEmpty()) {
		    ctx.check();
		    Coord2d me = ctx.mypos();
		    Coord2d c = Collections.min(unseen, Comparator.comparingDouble((Coord2d x) -> x.dist(me)));
		    unseen.remove(c);
		    boolean near = false;
		    for(Coord2d v : seenfrom)
			near |= (v.dist(c) <= SEE);
		    if(!near) {
			ctx.walk(c, 8 * MCache.tilesz.x);
			ctx.waitfor(() -> ctx.lc.loaded(c), 3000);
			Coord2d at = ctx.mypos();
			if(at != null)
			    seenfrom.add(at);
		    }
		    if(signat(ctx, c) != null)
			begun.add(c);
		    if((signat(ctx, c) != null) || (standing(ctx, c, p) == null))
			tobuild++;
		}
	    }
	    int left = tobuild;
	    spots.removeAll(begun);
	    spots.addAll(0, begun);
	    if(!begun.isEmpty())
		ctx.log("Construct: %d sign(s) already stand in %s; those are built first", begun.size(), a.name);
	    /* Spots are kept by place, not map numbers: a fetching trip can change the map's numbers. */
	    List<Locator.Loc> locs = new ArrayList<>();
	    for(Coord2d c : spots)
		locs.add(ctx.lc.loc(c));
	    ctx.log("Construct: %s plans %d %s", a.name, spots.size(), title);
	    boolean counted = false;
	    /* Materials storage is out of: the next buildings are still started with what there is. */
	    Set<String> isshort = new LinkedHashSet<>();
	    double[] box = Construction.box(p);
	    List<Locator.Loc> now = locs;
	    int before = built;
	    for(int pass = 0; !now.isEmpty(); pass++) {
		if(pass > 0) {
		    if((pass > 1) && (built == before))
			break;
		    before = built;
		    ctx.log("Construct: trying %d %s again that couldn't be finished", now.size(), title);
		    missed.clear();
		}
		for(Locator.Loc l : now) {
		    ctx.check();
		    Coord2d c = ctx.lc.resolve(l);
		    if(c == null) {
			ctx.arrive(a);
			c = ctx.lc.resolve(l);
			if(c == null) {
			    missed.add(l);
			    continue;
			}
		    }
		    /* From far off a sign there may not be in view yet: looked for from nearby. */
		    Coord2d me = ctx.mypos();
		    boolean reached = false;
		    if((me != null) && (me.dist(c) > 12 * MCache.tilesz.x)) {
			reached = Sites.go(ctx, l, box);
			c = ctx.lc.resolve(l);
			if(c == null) {
			    missed.add(l);
			    continue;
			}
		    }
		    Gob sign = signat(ctx, c);
		    if(sign == null) {
			Gob there = standing(ctx, c, p);
			if(there != null) {
			    if((k == null) || !k.res.equals(BotContext.resname(there)))
				blocked++;
			    continue;
			}
		    }
		    /* Within sight isn't enough: a wall can stand between. */
		    if(!reached && !Sites.go(ctx, l, box)) {
			ctx.log("Construct: the %s spot at %s can't be walked up to; going on", title, BotContext.tileof(c));
			missed.add(l);
			continue;
		    }
		    c = ctx.lc.resolve(l);
		    sign = (c == null) ? null : signat(ctx, c);
		    if(sign == null) {
			sign = (c == null) ? null : place(ctx, p, c, title);
			if(sign == null) {
			    missed.add(l);
			    continue;
			}
			placed++;
		    }
		    BuildBot.Opts o = new BuildBot.Opts();
		    o.isshort = isshort;
		    o.site = box;
		    /* An empty sign is gone when the character leaves for materials: it is placed again on the way back. */
		    o.replace = () -> {
			Coord2d c2 = ctx.lc.resolve(l);
			if(c2 == null)
			    return(null);
			Gob s2 = signat(ctx, c2);
			return((s2 != null) ? s2 : place(ctx, p, c2, title));
		    };
		    o.quality = new BuildBot.Quality(p.qorder, p.qmin, p.qmax);
		    /* The first sign of the area: storage is counted for every building still to come here. */
		    if(!counted) {
			counted = true;
			o.total = Math.max(1, left);
			o.what = title;
		    }
		    BuildBot.Result r = BuildBot.buildsign(ctx, sign, o);
		    if(r == BuildBot.Result.DONE) {
			/* A house: its waypoints and the steps through its door and stairs. */
			try {
			    Coord2d c3 = ctx.lc.resolve(l);
			    Gob shell = ((k == null) || (c3 == null)) ? null : ctx.nearest(ctx.gobs(g -> k.res.equals(BotContext.resname(g)) && (g.rc.dist(c3) < 3 * MCache.tilesz.x)));
			    String made = (shell == null) ? null : House.link(ctx, shell);
			    if(made != null) {
				ctx.log("Construct: %s", made);
				Notify.info("Construct: %s", made);
			    }
			} catch(BotContext.Stopped e) {
			    throw(e);
			} catch(RuntimeException e) {
			    ctx.log("Construct: the %s is built, but its waypoints couldn't be made: %s", title, e.getMessage());
			    Notify.info("Construct: the %s is built, but its waypoints couldn't be made: %s", title, e.getMessage());
			}
		    }
		    if(r == BuildBot.Result.DONE) {
			AutoRun.setmade(++built);
		    } else if((r == BuildBot.Result.SHORT) && (o.putin > 0)) {
			started++;
			ctx.log("Construct: the %s at %s is started; storage is out of some of its materials, going on to the next", title, BotContext.tileof(c));
		    } else if((r == BuildBot.Result.SHORT) || (r == BuildBot.Result.SKIPPED)) {
			/* #information already says what is missing. */
			why = (r == BuildBot.Result.SHORT) ? "storage ran out of materials" : "a material has no items chosen (Scheduler, Orders tab, Construction groups)";
			break outer;
		    } else {
			ctx.log("Construct: the %s sign at %s couldn't be built; going on", title, BotContext.tileof(c));
			missed.add(l);
		    }
		}
		now = new ArrayList<>(missed);
	    }
	    unfinished += missed.size();
	    missed.clear();
	}
	unfinished += missed.size();
	AutoRun.setmade(built);
	String line = String.format("Construct: %d built, %d sign(s) placed%s%s%s%s", built, placed,
				    (started > 0) ? (", " + started + " started and waiting for materials") : "",
				    (blocked > 0) ? (", " + blocked + " spot(s) taken by something else") : "",
				    (unfinished > 0) ? (", " + unfinished + " not finished (couldn't be reached or placed)") : "",
				    (why != null) ? ("; stopped: " + why) : "");
	ctx.log("%s", line);
	Notify.info("%s", line);
	if(why != null)
	    throw(new IllegalStateException("Built " + built + ": " + why));
	if(unfinished > 0)
	    throw(new IllegalStateException("Built " + built + ": " + unfinished + " couldn't be reached or placed"));
    }

    /* The Construction areas to build: the one named, else all of them, nearest first. */
    private static List<Areas.Area> areas(BotContext ctx, String name) {
	List<Areas.Area> ret = new ArrayList<>();
	if(!name.isEmpty()) {
	    Areas.Area a = ctx.areas.byname(name);
	    if(a == null)
		throw(new IllegalArgumentException("No area called \"" + name + "\""));
	    if(Construction.plan(a) == null)
		throw(new IllegalArgumentException(a.name + " doesn't have the Construction role"));
	    ret.add(a);
	    return(ret);
	}
	Set<Integer> ids = new LinkedHashSet<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(a.has(Construction.ROLE, null))
		ids.add(a.id);
	}
	if(ids.isEmpty())
	    throw(new IllegalStateException("No area has the Construction role (Bots > Areas)"));
	while(!ids.isEmpty()) {
	    Areas.Area n = Storing.nearest(ctx, ids);
	    if(n == null)
		break;
	    ret.add(n);
	    ids.remove(n.id);
	}
	return(ret);
    }

    /* The building sign standing on spot c, or null. */
    private static Gob signat(BotContext ctx, Coord2d c) {
	String sign = GameFacts.s("obj.consobj");
	return(ctx.nearest(ctx.gobs(g -> sign.equals(BotContext.resname(g)) && (g.rc.dist(c) < ON))));
    }

    /* Something solid standing in the building's footprint at c (items on the ground and the character aside), or null. */
    private static Gob standing(BotContext ctx, Coord2d c, Construction.Plan p) {
	double[] b = Construction.box(p);
	Gob pl = ctx.player();
	String items = "gfx/terobjs/items/";
	List<Gob> in = ctx.gobs(g -> {
		if(((pl != null) && (g.id == pl.id)) || (g.getattr(Following.class) != null))
		    return(false);
		String r = BotContext.resname(g);
		if((r == null) || r.startsWith(items) || !r.startsWith("gfx/terobjs/"))
		    return(false);
		double dx = g.rc.x - c.x, dy = g.rc.y - c.y, m = 1.0;
		return((dx > b[0] + m) && (dx < b[2] - m) && (dy > b[1] + m) && (dy < b[3] - m));
	    });
	return(ctx.nearest(in));
    }

    /* Places the building's sign at c: the sign once it stands, else null. */
    private static Gob place(BotContext ctx, Construction.Plan p, Coord2d c, String title) {
	try(Timing.Span t = Timing.begin("placing signs")) {
	    if(ctx.placing())
		ctx.cancelplace();
	    /*
	     * From a spot beside the footprint and clear of it: standing on the site itself the game
	     * answers that the site is occupied, and it walks there from here in a straight line.
	     */
	    if(!Sites.beside(ctx, c, Construction.box(p), Sites.CLEAR))
		return(null);
	    synchronized(ctx.ui) {ctx.gui.menu.wdgmsg("act", GameFacts.s("act.build"), p.build, 0);}
	    if(!ctx.waitfor(ctx::placing, 5000)) {
		ctx.log("Construct: %s can't be picked from the build menu", title);
		throw(new IllegalStateException(title + " can't be picked from the build menu (is it learned by this character?)"));
	    }
	    ctx.placeat(c, p.rad(), 0);
	    /* The cue: a sign standing on the spot. */
	    boolean up = ctx.waitfor(() -> signat(ctx, c) != null, 30000);
	    if(ctx.placing())
		ctx.cancelplace();
	    ctx.waitfor(() -> !ctx.placing(), 2000);
	    if(!up) {
		ctx.log("Construct: the game didn't put the %s sign down at %s", title, BotContext.tileof(c));
		return(null);
	    }
	    ctx.waitstopped(3000);
	    return(signat(ctx, c));
	}
    }
}
