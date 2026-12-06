package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/* Field work shared by the farming bots. */
public class Farming {
    /* What one Harvest did. */
    public static class Harvested {
	/* Harvest was chosen from the plant's menu. */
	public boolean started;
	/* The plant is gone. */
	public boolean gone;
	/* Items the inventory holds more of than before. */
	public List<String> gained = new ArrayList<>();
    }

    /*
     * Walks to plant p and harvests it.
     * stop null: one plant. The plant gets 15 s to go, then the character
     * is given time to stand still.
     * stop given: the game carries on to neighbouring ripe plants by itself
     * and is left to, until the character stands idle or stop says the
     * inventory is short of room. A Harvest the game ignored (the character
     * idle for 2 s with the plant still there) ends the wait early.
     */
    public static Harvested harvest(BotContext ctx, Gob p, BooleanSupplier stop) {
	Harvested ret = new Harvested();
	Map<String, Integer> before = Inv.unitsbyname(ctx);
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x))
	    return(ret);
	ctx.rclick(p);
	if(!ctx.choose(GameFacts.s("menu.harvest"), 2500))
	    return(ret);
	ret.started = true;
	long id = p.id;
	if(stop == null) {
	    ctx.waitfor(() -> ctx.gobs(g -> g.id == id).isEmpty(), 15000);
	    ctx.sleep(300);
	    ctx.waitquiet(500, 15000);
	} else {
	    long t0 = System.currentTimeMillis(), idle = t0;
	    while(System.currentTimeMillis() - t0 < 15000) {
		if(ctx.gobs(g -> g.id == id).isEmpty())
		    break;
		ctx.sleep(150);
		long now = System.currentTimeMillis();
		if(ctx.busy())
		    idle = now;
		else if((now - idle >= 2000) && (now - t0 >= 2000))
		    break;
	    }
	    long since = System.currentTimeMillis(), end = since + (10 * 60 * 1000);
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(200);
		if(stop.getAsBoolean()) {
		    if(ctx.busy())
			ctx.stopaction();
		    break;
		}
		if(ctx.busy())
		    since = System.currentTimeMillis();
		else if(System.currentTimeMillis() - since >= 500)
		    break;
	    }
	}
	ret.gone = ctx.gobs(g -> g.id == id).isEmpty();
	for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
	    if(e.getValue() > before.getOrDefault(e.getKey(), 0))
		ret.gained.add(e.getKey());
	}
	return(ret);
    }
}
