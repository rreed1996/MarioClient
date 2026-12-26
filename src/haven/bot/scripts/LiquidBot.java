package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * liquids area=NAME dry=yes
 * Fills the empty barrels of the liquids Storage areas (area=NAME for one). Milk only so far: each
 * empty barrel is lifted, carried to a Milk source cistern whose window names exactly what the area
 * holds, filled with a right-click while carried, and set down where it stood. Rules:
 *  - Only a completely empty barrel is taken; one holding anything is never topped up.
 *  - Kinds are never mixed: a cistern is used only when its window names the area's content, and a
 *    cistern holding less than a whole barrel is passed over, so no barrel ends up part full.
 *  - A cistern can't be read while a barrel is carried (the click would fill), so each is read once
 *    before the first barrel is lifted. Every filled barrel is read after it is set down; one holding
 *    something else stops the job.
 * Empty barrels stay in their area when nothing can fill them.
 */
public class LiquidBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean dry = arg(args, "dry", "no").toLowerCase().startsWith("y");
	String only = arg(args, "area", "").trim();
	if(ctx.holding())
	    ctx.putback();
	List<Areas.Area> todo = new ArrayList<>();
	for(Areas.Area a : ctx.areas.all()) {
	    if(!Areas.KLIQ.equals(Areas.storagekind(a)))
		continue;
	    if(!only.isEmpty() && !a.name.equalsIgnoreCase(only))
		continue;
	    if(Areas.liquid(a).isEmpty()) {
		ctx.log("Liquids: %s has no content set (its \"Holds\" setting); skipped", a.name);
		continue;
	    }
	    todo.add(a);
	}
	if(todo.isEmpty())
	    throw(new IllegalStateException(only.isEmpty() ? "No liquids Storage area with its content set" : ("No liquids Storage area named " + only + " with its content set")));
	String was = HubFill.TAG;
	HubFill.TAG = "Liquids";
	int filled = 0;
	List<String> lines = new ArrayList<>();
	try {
	    List<HubFill.Src> srcs = null;
	    while(!todo.isEmpty()) {
		ctx.check();
		Areas.Area a = ctx.areas.nearest(ctx.lc, todo);
		if(a == null)
		    a = todo.get(0);
		todo.remove(a);
		String holds = Areas.liquid(a);
		if(!Needs.ismilk(holds)) {
		    ctx.log("Liquids: %s holds %s; only milk can be filled so far", a.name, holds);
		    lines.add(a.name + ": " + holds + " can't be filled yet (milk only so far)");
		    continue;
		}
		Area tiles = ctx.arrive(a);
		List<Long> empty = new ArrayList<>();
		int other = 0;
		for(Gob b : Barrels.inarea(ctx, tiles)) {
		    ctx.waitfor(() -> Barrels.loaded(b), 2000);
		    if(!Barrels.filled(b))
			empty.add(b.id);
		    else
			other++;
		}
		ctx.log("Liquids: %s (%s) has %d empty barrel(s) and %d holding something", a.name, holds, empty.size(), other);
		if(empty.isEmpty())
		    continue;
		if(srcs == null) {
		    srcs = HubFill.sources(ctx);
		    ctx.arrive(a);
		}
		/* Only cisterns naming exactly this content, with a whole barrel left. */
		List<HubFill.Src> mine = new ArrayList<>();
		double part = 0;
		for(HubFill.Src s : srcs) {
		    if(!s.name.equalsIgnoreCase(holds))
			continue;
		    if(s.l >= HubFill.BARREL_L)
			mine.add(s);
		    else
			part += s.l;
		}
		if(mine.isEmpty()) {
		    ctx.log("Liquids: no Milk source cistern holds a whole barrel of %s%s; the barrels of %s stay empty", holds,
			    (part > 0.5) ? String.format(" (%.0f l in all)", part) : "", a.name);
		    lines.add(a.name + ": no cistern with a whole barrel of " + holds);
		    continue;
		}
		if(dry) {
		    double l = 0;
		    for(HubFill.Src s : mine)
			l += s.l;
		    int n = (int)Math.min(empty.size(), Math.floor(l / HubFill.BARREL_L));
		    ctx.log("Liquids: would fill %d of %d empty barrel(s) in %s with %s", n, empty.size(), a.name, holds);
		    continue;
		}
		int here = 0;
		for(long id : empty) {
		    ctx.check();
		    mine.removeIf(s -> s.l < HubFill.BARREL_L);
		    if(mine.isEmpty()) {
			ctx.log("Liquids: no cistern has a whole barrel of %s left; stopping in %s", holds, a.name);
			break;
		    }
		    ctx.note("Liquids: filling a barrel of %s with %s", a.name, holds);
		    if(HubFill.fillone(ctx, a, id, mine) <= 0)
			continue;
		    /* What went in, read from the barrel now that it stands again. */
		    Gob b = Animals.byid(ctx, id);
		    String got = (b == null) ? "" : barrelname(ctx, b);
		    if(!got.isEmpty() && !got.equalsIgnoreCase(holds)) {
			Notify.alert("liquids-mix-" + a.id, "A barrel in %s was filled with %s, but the area holds %s. The job stopped; check that barrel and the Milk source cisterns", a.name, got, holds);
			throw(new IllegalStateException("A barrel in " + a.name + " was filled with " + got + " instead of " + holds));
		    }
		    here++;
		    filled++;
		}
		if(here > 0)
		    lines.add(String.format("%s: %d barrel%s filled with %s", a.name, here, (here == 1) ? "" : "s", holds));
	    }
	} finally {
	    HubFill.TAG = was;
	}
	if(dry) {
	    ctx.log("Liquids: plan only, nothing moved");
	    return;
	}
	ctx.log("Liquids: done; %d barrel(s) filled", filled);
	if(!lines.isEmpty()) {
	    lines.add(0, String.format("🛢️ **Liquid storage**: %d barrel%s filled", filled, (filled == 1) ? "" : "s"));
	    Notify.post("liquids", lines);
	}
    }

    /* What barrel b's window says it holds; "" if empty or it won't open. */
    private static String barrelname(BotContext ctx, Gob b) {
	Window w = Swill.openwnd(ctx, b, GameFacts.s("win.barrel"));
	if(w == null)
	    return("");
	List<String> tx = ctx.texts(w);
	String nm = (Swill.readcistern(tx)[0] > 0) ? RecipeBot.liquidname(tx) : "";
	ctx.closewait(w);
	return(nm);
    }
}
