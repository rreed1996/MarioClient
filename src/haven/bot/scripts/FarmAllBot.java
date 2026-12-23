package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * farmall seeds=AREA ripe=all|field|any extras=store|leave recheck=60
 * Bulk farming of every field that names one seed area: each field harvested and stored in
 * turn, then each replanted in full from the best. See CROPS.md.
 */
public class FarmAllBot extends Bot {
    /* One post for the whole run: what was stored, swilled and dropped over every field. */
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	boolean own = Tally.startstore();
	try {
	    run0(ctx, args);
	} finally {
	    if(own) {
		try {
		    if(!arg(args, "extras", "store").equalsIgnoreCase("leave"))
			Tally.forget(Tally.FIELD);
		    List<String> lines = Tally.postlines(ctx);
		    if(!lines.isEmpty()) {
			List<String> post = new ArrayList<>();
			post.add("🌾 **Farm all: " + arg(args, "seeds", "") + " fields, where it all went**");
			post.addAll(lines);
			Notify.post("farm", post);
		    }
		} catch(RuntimeException e) {
		    /* A stopped run still ends its count. */
		} finally {
		    Tally.stopstore();
		}
	    }
	}
    }

    private void run0(BotContext ctx, Map<String, String> args) throws Exception {
	String sn = arg(args, "seeds", "");
	Areas.Area sa = ctx.areas.byname(sn);
	if(sa == null)
	    throw(new IllegalArgumentException("No area called \"" + sn + "\""));
	if(!sa.has(Areas.BULKSEED, null) && !sa.has("seedsort", null))
	    throw(new IllegalArgumentException(sa.name + " is not a Normal bulk seeds/produce or Bulk seed sorting area"));
	List<Areas.Area> fields = new ArrayList<>();
	for(Areas.Area f : ctx.areas.all()) {
	    if(FieldLinks.source(ctx.areas, f) == sa)
		fields.add(f);
	}
	if(fields.isEmpty())
	    throw(new IllegalArgumentException("No field names " + sa.name + " under Seeds from (the field's role settings)"));
	Crops.Crop crop = null;
	for(Areas.Area f : fields) {
	    Crops.Crop c = Crops.find(FieldLinks.crop(f));
	    if(c == null)
		throw(new IllegalArgumentException("Field " + f.name + " has no crop picked in its Crop role"));
	    if((crop != null) && (c != crop))
		throw(new IllegalArgumentException("One crop per run: " + fields.get(0).name + " grows " + crop.title + ", " + f.name + " grows " + c.title));
	    crop = c;
	}
	String ripe = arg(args, "ripe", "all").toLowerCase();
	boolean keepextras = !arg(args, "extras", "store").equalsIgnoreCase("leave");
	List<String> names = new ArrayList<>();
	for(Areas.Area f : fields)
	    names.add(f.name);
	ctx.log("Farm all: %d %s field(s) seeded from %s: %s", fields.size(), crop.title, sa.name, String.join(", ", names));

	/* all: no field is harvested until every field is fully ripe (a half-done harvest is finished). */
	boolean harvest = true;
	if(ripe.equals("all"))
	    harvest = allripe(ctx, args, sa, fields, crop);

	Map<Areas.Area, FarmBot.Result> res = new LinkedHashMap<>();
	for(Areas.Area f : fields)
	    res.put(f, new FarmBot.Result());
	if(harvest) {
	    for(Areas.Area f : fields) {
		ctx.check();
		ctx.log("Farm all: harvesting %s", f.name);
		FarmBot.field(ctx, fieldargs(f.name, ripe, keepextras), FarmBot.HARVEST, res.get(f));
	    }
	}
	/* Every harvest is stored: the seed area holds the best of all of it. One field at a time, each in full. */
	Exception failed = null;
	for(Areas.Area f : fields) {
	    ctx.check();
	    ctx.log("Farm all: replanting %s", f.name);
	    try {
		FarmBot.field(ctx, fieldargs(f.name, ripe, keepextras), FarmBot.REPLANT, res.get(f));
	    } catch(BotContext.Stopped e) {
		throw(e);
	    } catch(Exception e) {
		ctx.log("Farm all: %s not fully replanted (%s); going on with the next field", f.name, e.getMessage());
		if(failed == null)
		    failed = e;
	    }
	}
	if(failed != null)
	    throw(failed);
    }

    /* The farm job for one field: whole=yes for ripe=field, so a field not fully ripe is skipped. */
    static Map<String, String> fieldargs(String field, String ripe, boolean keepextras) {
	Map<String, String> a = new HashMap<>();
	a.put("area", field);
	a.put("extras", keepextras ? "store" : "leave");
	a.put("whole", ripe.equals("field") ? "yes" : "no");
	a.put("recheck", "0");
	return(a);
    }

    /*
     * Visits every field and counts its ripe plants. True when all are fully ripe, or a harvest
     * here was left half done. Otherwise the percentages are posted and a re-check asked for.
     */
    private static boolean allripe(BotContext ctx, Map<String, String> args, Areas.Area sa, List<Areas.Area> fields, Crops.Crop crop) {
	int ripen = 0, total = 0;
	List<String> partly = new ArrayList<>();
	boolean unfinished = false;
	try(Timing.Span t = Timing.begin("checking the fields are ripe")) {
	    for(Areas.Area f : fields) {
		ctx.check();
		unfinished |= FarmBot.unfinished(f);
		ctx.note("Checking %s is ripe", f.name);
		Area tiles = ctx.arrive(f);
		int r = 0, n = 0;
		for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(g -> crop.gob().equals(BotContext.resname(g))))) {
		    n++;
		    if(Farming.ripe(crop, -1, CropMarker.stage(g)))
			r++;
		}
		ripen += r;
		total += n;
		if(r < n)
		    partly.add(String.format("%s %d%%", f.name, (int)Math.floor(100.0 * r / n)));
	    }
	}
	if(partly.isEmpty())
	    return(true);
	if(unfinished) {
	    ctx.log("Farm all: not every field is ripe (%s), but a harvest was left half done: finishing it", String.join(", ", partly));
	    return(true);
	}
	ctx.log("Farm all: waiting until every field is fully ripe (%s); empty tiles are still replanted", String.join(", ", partly));
	FarmBot.recheck(ctx, args, sa, sa.name + " fields", ripen, total, "farmall");
	return(false);
    }
}
