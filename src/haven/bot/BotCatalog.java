package haven.bot;

import java.util.*;
import java.util.function.Consumer;

/**
 * What the bot bar offers (owner: a screen to pick bots from, with icons,
 * like Nurgling's): categories, and per entry a title, description, icon
 * (BotIcons) and either a job to run or a window to open.
 *
 * A job with words in capitals (AREA, ITEM, PLACE, N) needs details: the
 * bar opens a small Run box with the job filled in, to finish and run.
 * A job without them runs at once.
 */
public class BotCatalog {
    public static class Cat {
	public final String id, title, icon;
	Cat(String id, String title, String icon) {this.id = id; this.title = title; this.icon = icon;}
    }

    public static class Entry {
	public final String cat, title, desc, icon, job;
	public final Consumer<BotManager> open;

	Entry(String cat, String title, String desc, String icon, String job, Consumer<BotManager> open) {
	    this.cat = cat; this.title = title; this.desc = desc; this.icon = icon; this.job = job; this.open = open;
	}

	/** Does the job need details filled in before it can run? */
	public boolean asks() {
	    return((job != null) && job.matches(".*\\b(AREA|ITEM|PLACE|N)\\b.*"));
	}
    }

    public static final List<Cat> cats = Arrays.asList(
	new Cat("storage", "Storage", "cat-storage"),
	new Cat("farming", "Farming", "cat-farming"),
	new Cat("travel", "Travel", "cat-travel"),
	new Cat("tools", "Tools", "cat-tools"));

    public static final List<Entry> entries = Arrays.asList(
	new Entry("storage", "Empty inventory", "Puts everything in the inventory into the areas set up for it: containers first, then stockpiles where allowed, overflow and dumping zones. Bulk: fast, whole kinds at once.",
		  "bot-deposit", "deposit mode=bulk", null),
	new Entry("storage", "Empty inventory (quality)", "Like Empty inventory, but lowest quality first with exact counts, so the best stay with you. Never uses barrels.",
		  "bot-depositq", "deposit mode=quality", null),
	new Entry("storage", "Fetch items", "Takes an item from the nearest area that lists it under Take: barrels, then containers, then stockpiles.",
		  "bot-fetch", "fetch item=ITEM count=N", null),
	new Entry("storage", "Store in area", "Moves inventory items into the containers of one area.",
		  "bot-store", "store storage=AREA", null),
	new Entry("storage", "Keep the best", "Keeps the N best of an item and stores the rest.",
		  "bot-sortq", "sortq item=ITEM keep=N storage=AREA", null),
	new Entry("farming", "Hand plow", "Hand-plows an area over and over until stopped (times=0), e.g. to test drinking.",
		  "bot-plow", "plow area=AREA times=0", null),
	new Entry("farming", "Harvest (old)", "The old harvest bot; being replaced by per-crop farming bots.",
		  "bot-harvest", "harvest field=AREA storage=AREA", null),
	new Entry("travel", "Go to", "Travels to a saved place or area over the recorded routes.",
		  "bot-goto", "goto to=PLACE", null),
	new Entry("tools", "Scenarios", "Named lists of bot steps run in order; edit and run them here.",
		  "bot-scenario", null, m -> ScenarioWindow.open(m)),
	new Entry("tools", "Calibrate", "Re-learns how full and empty piles and containers look (after a game update).",
		  "bot-calibrate", "calibrate reset=yes", null),
	new Entry("tools", "Areas", "Draw, organise and set up areas: roles, and items to put and take.",
		  "bot-areas", null, m -> m.openareas()),
	new Entry("tools", "Bot menu and log", "The full bot menu: what the bot is doing, its log, routes, places and schedules.",
		  "bot-log", null, m -> m.openwindow()));

    public static List<Entry> of(String cat) {
	List<Entry> ret = new ArrayList<>();
	for(Entry e : entries) {
	    if(e.cat.equals(cat))
		ret.add(e);
	}
	return(ret);
    }
}
