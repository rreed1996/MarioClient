package haven.bot;

import haven.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/*
 * Follows Pathfinder paths. On getting stuck it blocks the spot, sidesteps
 * and replans, then retries with less clearance. Replans around moving
 * gobs and as more map loads. Has a hard deadline.
 */
public class Walker {
    public enum Outcome {ARRIVED, FAILED}

    public static final double ARRIVE = 1.5;
    public static final double[] CLEARANCES = {2.5, 2.5, 1.8, 1.2};
    public static final int MAXSTUCK = 10;

    private final BotContext ctx;
    private final Pathfinder pf;
    private final Hitboxes learned;

    public Walker(BotContext ctx, Pathfinder pf, Hitboxes learned) {
	this.ctx = ctx;
	this.pf = pf;
	this.learned = learned;
    }

    /* Set while a walk may stop early, as soon as it holds (see the walk below). */
    private BooleanSupplier until = null;

    /* Walks as walk() does, but stops (ARRIVED) as soon as until holds; checked every step. */
    public Outcome walk(Coord2d goal, double tol, Set<Long> ignore, long timeout, BooleanSupplier until) {
	this.until = until;
	try {
	    return(walk(goal, tol, ignore, timeout));
	} finally {
	    this.until = null;
	}
    }

    private boolean stop() {
	try {
	    return((until != null) && until.getAsBoolean());
	} catch(Loading l) {
	    return(false);
	}
    }

    public Outcome walk(Coord2d goal, double tol, Set<Long> ignore, long timeout) {
	try {
	    Outcome r = walk0(goal, tol, ignore, timeout);
	    if(r == Outcome.ARRIVED)
		ctx.walkok();
	    else
		ctx.walkstuck();
	    return(r);
	} finally {
	    BotAim.walked();
	}
    }

    private Outcome walk0(Coord2d goal, double tol, Set<Long> ignore, long timeout) {
	ctx.note("Walking to %s", goal);
	ctx.dropactioncursor();
	long deadline = System.currentTimeMillis() + timeout;
	int stuck = 0, replans = 0, side = 1;
	double bestgoal = Double.MAX_VALUE;
	int noprogress = 0;
	while(System.currentTimeMillis() < deadline) {
	    ctx.check();
	    if(stop())
		return(Outcome.ARRIVED);
	    Coord2d me = ctx.mypos();
	    if(me == null) {
		ctx.sleep(200);
		continue;
	    }
	    double gd = me.dist(goal);
	    if(gd <= tol)
		return(Outcome.ARRIVED);
	    /* Fail if repeated planning isn't getting us any closer. */
	    if(gd < bestgoal - MCache.tilesz.x) {
		bestgoal = gd;
		noprogress = 0;
	    } else if(++noprogress > 12) {
		ctx.log("Walker: no progress toward goal (%.0f away)", gd);
		return(Outcome.FAILED);
	    }

	    double clr = CLEARANCES[Math.min(stuck / 3, CLEARANCES.length - 1)];
	    Pathfinder.Result res;
	    try {
		res = pf.find(me, goal, tol, ignore, clr);
	    } catch(Loading l) {
		ctx.sleep(300);
		continue;
	    }
	    if(res == null) {
		ctx.note("Walking: no path from %s to %s (%d of %d), stepping aside", me, goal, stuck + 1, MAXSTUCK);
		if(ctx.walkstuck())
		    return(fail("stuck too long; went home and back"));
		if(++stuck >= MAXSTUCK)
		    return(fail("no path"));
		side = -side;
		sidestep(me, goal, side);
		continue;
	    }
	    BotAim.path(goal, res.path);
	    switch(follow(res.path, goal, tol, ignore, deadline)) {
	    case DONE:
		break;
	    case STUCK:
		ctx.note("Walking: stuck (%d of %d), stepping aside and re-planning", stuck + 1, MAXSTUCK);
		ctx.dropactioncursor();
		if(ctx.walkstuck())
		    return(fail("stuck too long; went home and back"));
		if(++stuck >= MAXSTUCK)
		    return(fail("stuck too many times"));
		side = -side;
		Coord2d at = ctx.mypos();
		if(at != null)
		    sidestep(at, goal, side);
		break;
	    case REPLAN:
		Pathfinder.Sweep lb = pf.lastblock;
		ctx.note("Walking: something crossed the path (%s); re-planning (%d)", ((lb == null) || lb.nm.isEmpty()) ? "?" : lb.nm, replans + 1);
		if(++replans % 4 == 0)
		    ctx.sleep(1500); /* Something keeps crossing our path: let it pass. */
		break;
	    }
	}
	return(fail("timed out"));
    }

    private Outcome fail(String why) {
	ctx.log("Walker failed: %s", why);
	return(Outcome.FAILED);
    }

    private enum Step {DONE, STUCK, REPLAN}

    private Step follow(List<Coord2d> path, Coord2d goal, double tol, Set<Long> ignore, long deadline) {
	for(int i = 0; i < path.size(); i++) {
	    Coord2d wp = path.get(i);
	    List<Coord2d> rest = path.subList(i, path.size());
	    ctx.clickmap(wp);
	    long start = System.currentTimeMillis(), lastprog = start, lastdyn = 0;
	    double best = Double.MAX_VALUE;
	    boolean started = false;
	    while(true) {
		ctx.sleep(100);
		if(stop())
		    return(Step.DONE);
		long now = System.currentTimeMillis();
		if(now > deadline)
		    return(Step.DONE);
		Coord2d me = ctx.mypos();
		if(me == null)
		    continue;
		if(me.dist(goal) <= tol)
		    return(Step.DONE);
		double d = me.dist(wp);
		boolean moving = ctx.moving();
		started |= moving;
		if(d <= ARRIVE)
		    break;
		if(d < best - 0.3) {
		    best = d;
		    lastprog = now;
		}
		/* Server stopped us short of the waypoint: collision. */
		if(started && !moving) {
		    ctx.sleep(150);
		    Coord2d m2 = ctx.mypos();
		    if(!ctx.moving() && (m2 != null) && (m2.dist(wp) > ARRIVE)) {
			blocked(me, wp);
			return(Step.STUCK);
		    }
		}
		/* Never started moving, or moving without getting closer. */
		if((!started && (now - start > 1500)) || (now - lastprog > 2000)) {
		    blocked(me, wp);
		    return(Step.STUCK);
		}
		/* Moving gobs about to cross the rest of the path. */
		if(now - lastdyn > 300) {
		    lastdyn = now;
		    List<Pathfinder.Sweep> sw = pf.sweeps(me, 60);
		    if(!sw.isEmpty() && pf.pathblocked(me, rest, sw, ignore, 40))
			return(Step.REPLAN);
		}
	    }
	}
	return(Step.DONE);
    }

    /* Records what we got stuck on so the next plan avoids it. */
    private void blocked(Coord2d me, Coord2d toward) {
	Coord2d dir = toward.sub(me);
	if(dir.abs() < 0.01)
	    return;
	dir = dir.norm();
	Coord2d ahead = me.add(dir.mul(pf.clearance + Pathfinder.CELL));
	synchronized(pf.tempblocks) {
	    pf.tempblocks.add(new Pathfinder.Circle(ahead, 2.0, Utils.rtime() + 60));
	}
	/* A static gob right in front with no obstacle data: learn a hitbox for it. */
	Gob pl = ctx.player();
	Gob blk = null;
	double bd = Double.MAX_VALUE;
	for(Gob g : ctx.gobs(g -> true)) {
	    if((pl != null) && (g.id == pl.id))
		continue;
	    /* Items lying on the ground never block: look past them for the real obstacle. */
	    Resource gr = Pathfinder.gobres(g);
	    if((gr != null) && Pathfinder.grounditem(gr.name))
		continue;
	    Coord2d rel = g.rc.sub(me);
	    double d = rel.abs();
	    if((d > 12) || (d < 0.01) || (rel.norm().dmul(dir) < 0.3))
		continue;
	    if(d < bd) {bd = d; blk = g;}
	}
	if(blk != null) {
	    Resource res = Pathfinder.gobres(blk);
	    if((res != null) && (blk.getattr(Moving.class) == null) && !Pathfinder.creature(res.name) && !Pathfinder.grounditem(res.name)) {
		boolean hasobst = false;
		try {
		    hasobst = !res.layers(Resource.Obstacle.class).isEmpty();
		} catch(Loading l) {
		}
		if(!hasobst) {
		    learned.learn(res.name, Math.max(1.5, bd - 2.0));
		    ctx.log("Learned hitbox for %s", res.name);
		}
	    }
	}
    }

    private void sidestep(Coord2d me, Coord2d goal, int side) {
	Coord2d dir = goal.sub(me);
	if(dir.abs() < 0.01)
	    return;
	Coord2d step = me.add(dir.norm().perp().mul(side * MCache.tilesz.x)).add(dir.norm().mul(-3));
	ctx.clickmap(step);
	/* The move starts a moment after the click: wait for it to start, then to end,
	 * so the next plan starts from where the character came to rest. */
	ctx.waitfor(ctx::moving, 800);
	ctx.waitfor(() -> !ctx.moving(), 3000);
	ctx.sleep(150);
    }
}
