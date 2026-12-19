package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * herd kind=sheep|goat|cattle|pig|horse do=all|add|milk|shear|cull pen=AREA tools=no tslaughter= tbutcher= tshear=
 * Looks after a herd in its pen: adds new animals to the roster, milks, shears,
 * culls by the herd ranking and butchers. do=all runs every job in that order,
 * leaving out milking or shearing when the herd settings say so.
 */
public class HerdBot extends Bot {
    static final List<String> JOBS = Arrays.asList("all", "add", "milk", "shear", "cull");
    /* Kinds the herd jobs have been taught (game facts seen for them). */
    static final List<String> KINDS = Arrays.asList("sheep", "goat", "cattle", "pig", "horse");

    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	String kind = arg(args, "kind", "sheep").toLowerCase();
	if(!KINDS.contains(kind))
	    throw(new IllegalArgumentException("kind= must be one of " + String.join(", ", KINDS)));
	String job = arg(args, "do", "all").toLowerCase();
	if(!JOBS.contains(job))
	    throw(new IllegalArgumentException("do= must be one of " + String.join(", ", JOBS)));
	boolean wool = Herds.uses(kind, "wool");
	if(job.equals("shear") && !wool)
	    throw(new IllegalArgumentException(kind + " have no wool to shear"));
	boolean milks = Herds.uses(kind, "milk");
	if(job.equals("milk") && !milks)
	    throw(new IllegalArgumentException(kind + " are not milked"));
	String role = kind + "pen";
	String pn = arg(args, "pen", "");
	Areas.Area pen = pn.isEmpty() ? ctx.role(role, null) : ctx.areas.byname(pn);
	if(pen == null)
	    throw(new IllegalStateException("No area named " + pn));
	Animals.Herd h = new Animals.Herd(ctx, kind, pen);
	String topup = null;
	/* Choose tools off: the hands are left as they are. */
	if(arg(args, "tools", "no").toLowerCase().startsWith("y")) {
	    for(String k : Arrays.asList("tslaughter", "tbutcher", "tshear"))
		h.toolset.put(k, arg(args, k, ""));
	}
	ctx.log("Herd: %s in %s, %s", kind, pen.name, job.equals("all") ? "every job" : job);
	boolean all = job.equals("all");
	/* The roster first: it takes a while to come, and stays open and up to date for the jobs. */
	Animals.roster(ctx);
	try {
	    if(all || job.equals("add")) {
		Animals.memorize(ctx, h);
		/* New rows reach the roster a moment after Memorize. */
		if(h.memorized > 0)
		    ctx.sleep(2000);
		Animals.names(ctx, h);
	    }
	    if(job.equals("milk") || (all && milks && !Herds.yes(kind, "skipmilk"))) {
		/* Optional: the hub topped off from the Milk source cisterns first, freeing room in them too. */
		if(arg(args, "topup", "no").toLowerCase().startsWith("y")) {
		    ctx.note("Topping off the Drinking hub before milking");
		    int before = ManageBot.notes.size();
		    try {
			HubFill.run(ctx, false);
		    } catch(RuntimeException e) {
			if(e instanceof BotContext.Stopped)
			    throw(e);
			/* A failed top-off doesn't stop the milking. */
			ctx.log("Herd: couldn't top off the Drinking hub (%s); milking anyway", e.getMessage());
			h.warns.add("Couldn't top off the Drinking hub before milking: " + e.getMessage());
		    }
		    /* HubFill's line goes in this herd post, not the next Manage inventory post. */
		    while(ManageBot.notes.size() > before)
			topup = ManageBot.notes.remove(before);
		}
		Animals.milk(ctx, h);
	    }
	    if(job.equals("shear") || (all && wool && !Herds.yes(kind, "skipshear")))
		Animals.shear(ctx, h);
	    if(all || job.equals("cull"))
		Animals.cull(ctx, h);
	} finally {
	    try {
		Animals.endrun(ctx, h);
	    } finally {
		Tools.finish(ctx, h.tools);
	    }
	}
	/* The living herd's averages, for the Herds report. */
	String herd = Animals.record(ctx, h);
	String line = String.format("Herd (%s, %s): %d added to the roster, %d named, %d births logged, %d milked, %d shorn, %d culled, %d butchered%s%s",
				    kind, pen.name, h.memorized, h.named, h.logged, h.milked, h.shorn, h.culled, h.butchered,
				    (h.skipped > 0) ? String.format("; %d skipped (couldn't be reached)", h.skipped) : "", herd.isEmpty() ? "" : ("; " + herd));
	ctx.log("%s", line);
	String done = Notify.counts(h.memorized, "added to the roster", h.named, "named", h.logged, "births logged", h.milked, "milked",
				    h.shorn, "shorn", h.culled, "culled", h.butchered, "butchered", h.skipped, "skipped");
	Notify.post("herd", "🐄 **" + pen.name + " (" + kind + ")**", done.isEmpty() ? "Nothing to do" : done, herd, topup);
	if(!h.warns.isEmpty()) {
	    List<String> w = new ArrayList<>();
	    w.add("🐄 **" + pen.name + " (" + kind + "): problems**");
	    w.addAll(new LinkedHashSet<>(h.warns));
	    Notify.post("herdwarn", w);
	}
    }
}
