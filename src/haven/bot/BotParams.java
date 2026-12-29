package haven.bot;

import java.util.*;

/*
 * Declared settings of each bot. The Run box, scenario editor and Scheduler
 * build forms from these and turn them into job lines. No UI here.
 */
public class BotParams {
    public enum Kind {
	AREA,	/* one of the saved areas (optionally with a role) */
	CHOICE,	/* one of a few words */
	YESNO,	/* yes or no */
	NUMBER,	/* a whole number */
	TEXT,	/* free text, e.g. an item name */
	SCENARIO, /* a saved scenario's name */
	WOOD,	/* "any" or a kind of tree seen in the game (Trees.kindnames) */
	STONE,	/* a kind of stone (Paving.stonenames) */
	TOOL,	/* a kind of tool from the tool library (ToolLib), or empty */
    }

    public static class P {
	public final String name, label, desc, def, role;
	public final Kind kind;
	public final String[] choices;
	public final boolean required;

	P(String name, Kind kind, String label, String def, boolean required, String role, String desc, String... choices) {
	    this.name = name; this.kind = kind; this.label = label; this.def = def; this.required = required;
	    this.role = role; this.desc = desc; this.choices = choices;
	}
    }

    public static class Bot {
	public final String id, title, desc;
	public final List<P> params;
	Bot(String id, String title, String desc, P... params) {
	    this.id = id; this.title = title; this.desc = desc;
	    /* Every job can be kept to one route network. */
	    List<P> l = new ArrayList<>(Arrays.asList(params));
	    /* Bots that put tools on: a switch, off by default, and a tool for each kind they use. */
	    String[] kinds = TOOLKINDS.get(id);
	    if(kinds != null) {
		l.add(new P("tools", Kind.YESNO, "Choose tools", "no", false, null,
			    "Off: the bot uses the tools it always has. On: the tools picked here, the best one if several are carried"));
		for(String k : kinds) {
		    l.add(new P("t" + k, Kind.TOOL, Character.toUpperCase(k.charAt(0)) + k.substring(1) + " to use", "", false, null,
				"With Choose tools on: the kind used wherever the bot puts on a " + k + ". Empty: any " + k));
		}
	    }
	    /* Every job can end in bed (owner, 2026-12-18); the bed job itself is the exception. */
	    if(!id.equals("bed")) {
		l.add(new P("bed", Kind.YESNO, "Go to bed when finished", BEDON.contains(id) ? "yes" : "no", false, null,
			    "When the job ends (a failure too, not a stop by hand) the character walks to its bed and sleeps, which heals and clears Travel Weariness, and logs out. Away from home: it travels home first. Its own bed is a Bed area listing its name, else a shared one (Bed area with no names)"));
	    }
	    l.add(new P("net", Kind.TEXT, "Route network", "", false, null, "Keep to this network's routes and areas (Waypoints window). Empty: every network"));
	    this.params = Collections.unmodifiableList(l);
	}
    }

    private static final Map<String, Bot> bots = new LinkedHashMap<>();

    /* Bots whose "Go to bed when finished" is on unless turned off: the forager (owner, 2026-12-18). */
    static final Set<String> BEDON = new HashSet<>(Arrays.asList("forage"));

    /* The kinds of tool each bot puts on (EquipSets titles); herd picks its own per step. */
    public static final Map<String, String[]> TOOLKINDS = new HashMap<>();
    static {
	TOOLKINDS.put("boards", new String[] {"saw"});
	TOOLKINDS.put("blocks", new String[] {"axe"});
	TOOLKINDS.put("stone", new String[] {"pickaxe"});
	TOOLKINDS.put("clay", new String[] {"shovel"});
	TOOLKINDS.put("cellar", new String[] {"pickaxe"});
	TOOLKINDS.put("clear", new String[] {"axe", "shovel", "pickaxe", "saw"});
	TOOLKINDS.put("landscape", new String[] {"shovel", "axe", "pickaxe", "saw"});
	TOOLKINDS.put("trees", new String[] {"axe", "shovel"});
	TOOLKINDS.put("herd", new String[0]);
    }

    private static void bot(String id, String title, String desc, P... ps) {
	bots.put(id, new Bot(id, title, desc, ps));
    }

    private static P area(String name, String label, String role, boolean req, String desc) {
	return(new P(name, Kind.AREA, label, "", req, role, desc));
    }
    private static P choice(String name, String label, String def, String desc, String... choices) {
	return(new P(name, Kind.CHOICE, label, def, false, null, desc, choices));
    }
    private static P yesno(String name, String label, String def, String desc) {
	return(new P(name, Kind.YESNO, label, def, false, null, desc));
    }
    private static P number(String name, String label, String def, boolean req, String desc) {
	return(new P(name, Kind.NUMBER, label, def, req, null, desc));
    }
    private static P wood(String name, String label, String def, String desc) {
	return(new P(name, Kind.WOOD, label, def, false, null, desc));
    }
    private static P tool(String name, String label, String desc) {
	return(new P(name, Kind.TOOL, label, "", false, null, "With Choose tools on: " + desc + ". Empty: the hands are left as they are"));
    }
    private static P text(String name, String label, String def, boolean req, String desc) {
	return(new P(name, Kind.TEXT, label, def, req, null, desc));
    }

    static {
	bot("deposit", "Empty inventory", "Puts the inventory into the areas set up for each item.",
	    choice("mode", "How", "bulk", "Bulk: fast, whole kinds at once. Quality: lowest quality first, best kept.", "bulk", "quality"),
	    text("keep", "Never store", "", false, "Item name fragments to keep in the inventory, comma separated"),
	    yesno("dry", "Only show the plan", "no", "List what would go where without moving anything"));
	bot("fetch", "Fetch items", "Takes an item from the nearest area that lists it under Take.",
	    text("item", "Item", "", true, "Item name, e.g. seed-carrot"),
	    number("count", "How many", "", false, "Empty: as many as fit"),
	    choice("mode", "How", "bulk", "Quality: skip barrels, take the area's best first. Best: the area's best from containers, then barrels and piles", "bulk", "quality", "best"));
	bot("store", "Store in area", "Moves inventory items into the containers of one area.",
	    area("storage", "Area", null, true, "Where to store"),
	    text("items", "Only these", "", false, "Item name fragments, comma separated; empty: everything"),
	    text("keep", "Never store", "", false, "Item name fragments to keep"));
	bot("sortq", "Keep the best", "Keeps the N best of an item and stores the rest.",
	    text("item", "Item", "", true, "Item name"),
	    number("keep", "Keep", "1", true, "How many of the best to keep"),
	    area("storage", "Store the rest in", null, false, "Area for the rest"));
	bot("plow", "Hand plow", "Hand-plows an area over and over.",
	    area("area", "Area", null, true, "The area to plow"),
	    number("times", "Passes", "0", false, "0: until stopped"));
	bot("farm", "Farm", "Harvests a field, stores the harvest in trips, then fetches exactly enough to replant the free plowed tiles and replants.",
	    area("area", "Field", "crop", true, "An area with a Crop role (its crop name says what grows there)"),
	    new P("crop", Kind.CHOICE, "Crop", "", false, null, "Empty: from the area's Crop role",
		  "", "redonion", "yellowonion", "whiteonion", "garlic", "wheat", "barley", "millet", "flax", "hemp", "pipeweed", "greenkale", "poppy", "radish", "lettuce", "watermelon", "pumpkin", "beet",
		  "carrot", "turnip", "leek", "grapes", "hops", "peppercorn"),
	    choice("mode", "How", "bulk", "Bulk; for quality use the Farm for quality bot (farmq)", "bulk"),
	    number("stage", "Harvest at stage", "", false, "Carrots, turnips, leeks: also harvest plants at exactly this growth stage (the number in the crop circle; seeds: carrot 3, turnip 1, leek 2); fully grown plants are always harvested, plants in between wait. Empty: fully grown only"),
	    choice("replant", "Replant with", "any", "Carrots, turnips, leeks: seeds (5 a tile), the produce (1 a tile), or any (what is carried first)",
		   "any", "seeds", "produce"),
	    text("item", "Replant item", "", false, "Only before the first harvest of a crop: the item's resource name"),
	    choice("extras", "The rest of the harvest", "store", "Straw, fibres, leaves: pick them up and store them in their areas, or leave them on the ground to decay", "store", "leave"),
	    yesno("whole", "Only harvest when the whole field is ripe", "yes", "No harvest while any of the crop's plants in the field isn't ripe yet (a harvest a run left half done is finished anyway); empty tiles are still replanted"),
	    number("recheck", "Check again after (minutes)", "60", false, "A partly ripe field: its percentage goes to #information and, in a scheduled run, a one-time re-check of just this step is scheduled this many minutes later (0: only post); gives up after 24 hours"));
	bot("farmall", "Farm all fields", "Every field that names the seed area under Seeds from (one crop): each field harvested and its harvest stored in turn, then each field replanted in full with the best seeds there are.",
	    area("seeds", "Seed area", Areas.BULKSEED, true, "The Normal bulk seeds/produce (or Bulk seed sorting) area the fields name under Seeds from"),
	    choice("ripe", "Harvest when", "all", "all: only when every field is fully ripe; field: only the fields that are fully ripe; any: every ripe plant in every field", "all", "field", "any"),
	    choice("extras", "The rest of the harvest", "store", "Straw, fibres, leaves, slices: store them in their areas, or leave them on the ground to decay", "store", "leave"),
	    number("recheck", "Check again after (minutes)", "60", false, "Harvest when \"all\" and a field isn't fully ripe: the percentages go to #information and, in a scheduled run, a one-time re-check is scheduled this many minutes later (0: only post); gives up after 24 hours"));
	bot("farmq", "Farm for quality", "Any field crop: harvests the ripe tiles of the quality field, stores everything that can be replanted in the quality containers (seed piles apart), then plants one empty tile with the best there is: the best seed pile, or the best single onion, garlic, beetroot, carrot... (inside stacks too). Schedule it every 2-4 hours.",
	    area("field", "Quality field", null, true, "The quality field: 1x1 plowed tiles between paved ones"),
	    area("seeds", "Quality seeds", Areas.QSEEDS, false, "The area with the container(s) the quality seeds are kept in (never barrels). Empty: the area with the Quality seeds role that lists this crop's seeds"),
	    new P("crop", Kind.CHOICE, "Crop", "", false, null, "Empty: from the field's Crop role",
		  "", "redonion", "yellowonion", "whiteonion", "garlic", "beet", "wheat", "barley", "millet", "flax", "hemp", "pipeweed", "greenkale", "poppy", "radish", "lettuce", "watermelon", "pumpkin",
		  "carrot", "turnip", "leek"),
	    choice("extras", "The rest of the harvest", "store", "Straw, fibres, leaves, crying onions, slices: store them in their areas, or leave them on the ground to decay", "store", "leave"),
	    number("stage", "Harvest at stage", "", false, "Carrots, turnips, leeks: also harvest plants at exactly this growth stage (the number in the crop circle); fully grown plants are always harvested, plants in between wait. Empty: fully grown only"));
	bot("trellisq", "Farm trellis plants for quality", "Grapes, hops, peppercorn: harvests each ripe plant on its own (scythe kept in the inventory), records each plant's harvest quality, stores the harvest in the quality containers, then plants one empty trellis with the best, or replaces the worst plant when the best stored one is better. Schedule it every few hours.",
	    area("field", "Trellis field", null, true, "The area with the quality trellises (each needs a free tile beside a long side, or another trellis there)"),
	    area("seeds", "Quality seeds", Areas.QSEEDS, false, "The area with the container(s) the quality grapes, hop cones or peppercorns are kept in. Empty: the area with the Quality seeds role that lists them"),
	    new P("crop", Kind.CHOICE, "Crop", "", false, null, "Empty: from the field's Crop role", "", "grapes", "hops", "peppercorn"));
	bot("manage", "Manage inventory", "Above keep amounts into Storage areas (then swill, the Dumping zone for Dump-list items, else Overflow); Storage areas over their limits, Fill % or most piles trimmed, lowest quality first (barrels: the lowest emptied); quality seed chests merged, down to half full (or their Fill %) and packed. Replaces Surplus to swill.",
	    text("quality", "Quality seed areas", "", false, "Names of the quality seed areas, comma separated (empty: every area with the Quality seeds role): their chests are kept at most half full, or their Fill %"),
	    yesno("dry", "Only show the plan", "no", "Read every area and say what would move where, without moving anything"));
	bot("tidy", "Tidy storage", "Walks every waypoint of a route network (Route network below; empty: the one the character stands in) and finds a home for what is out of place: items in containers that belong in another area, and empty barrels outside every area, which go to a liftable objects Storage area. Nothing is ever dumped; what has no home stays where it is.",
	    yesno("dry", "Only show the plan", "no", "Open the containers and say what would move where, without moving anything"));
	bot("liquids", "Fill liquid storage", "Fills the empty barrels of the liquids Storage areas. Water barrels are filled at the well of the nearest Water source area. Milk: each empty barrel is carried to a Milk source cistern holding exactly what the area holds, filled and set back. A barrel holding anything is never topped up, and kinds are never mixed.",
	    text("area", "Area", "", false, "Name of one liquids Storage area (empty: every one)"),
	    yesno("dry", "Only show the plan", "no", "Read the areas and cisterns and say what would be filled, without lifting anything"));
	bot("mill", "Flour mill", "Keeps the granary's flour at the amounts set on the Granary area: carries finished flour from the mill to the granary by barrel, then puts just the missing seed from the mill's queue barrels into the mill, 50 seeds at a time. It never waits at the mill; it asks for its own follow-up run when the load should be ground.",
	    yesno("dry", "Only show the plan", "no", "Read the mill and the granary and say what would be done, without carrying anything"));
	bot("pots", "Garden pots", "Brings garden pots to the Garden areas: finished pots from the kilns first, then new ones are shaped, loaded, fuelled and lit. It asks for its own follow-up run after each firing until the number is reached.",
	    number("count", "Pots to bring", "", false, "Empty: as many as the Garden areas have free spots, counted at the start of each run. A number: that many are still to be set down in the Garden areas. Pots already in the kilns, finished or firing, count toward it either way"),
	    yesno("dry", "Only show the plan", "no", "Open the kilns and say what would be carried and made, without doing it"));
	bot("lighting", "Brazier refill", "Fills the brazier of every Lighting area with coal until it takes no more and puts the leftover back. A brazier found out is lit again with a firebrand.",
	    yesno("relight", "Light braziers that are out", "yes", "A brazier found out gets coal and is lit with a firebrand made from 2 branches. No: it is only filled and reported"),
	    yesno("dry", "Only show the plan", "no", "Look at the braziers and say what would be done, without carrying anything"));
	bot("honey", "Collect honey", "Carries a barrel from the liquids Storage area that holds Domestic Honey to every field with \"Beehives here\" ticked, takes the honey of each hive that has some, and puts the barrel back where it stood when it is full or the hives are done.",
	    yesno("dry", "Only show the plan", "no", "Walk the fields and say how many hives have honey, without lifting a barrel"));
	bot("press", "Press grapes", "Fills the barrels of the liquids Storage area that holds Grapejuice: carries a barrel to the Wine press area, presses grapes taken from the Grape juice feed areas (25 a load, two loads before the juice is drawn off) and puts the barrel back when it holds 100 l. Stops when every barrel is full or the grapes are gone.",
	    yesno("dry", "Only show the plan", "no", "Read the juice barrels and the press and say what would be done, without lifting or pressing anything"));
	bot("vinegar", "Make vinegar", "Looks through the buckets in the Vinegar fermentation area. Buckets that have turned to vinegar are poured into the barrels of the liquids Storage area that holds Vinegar. Then, while those barrels have room for more than is already aging, empty buckets are filled with grape juice (10 l each) and put back to age. Run it on a schedule.",
	    yesno("dry", "Only show the plan", "no", "Read the buckets and the barrels and say what would be done, without lifting or pouring anything"));
	bot("poultry", "Chickens and ducks", "Stores the eggs of the Egg laying and Growing coops, moves a Breeding coop's young to a Growing coop, swaps better grown birds into the Breeding and Egg laying coops and processes the rest. Coop types are set in the role settings of the area with the Coop role.",
	    choice("process", "Birds left over", "butcher", "butcher: wring neck, pluck, clean and butcher, every part stored. body: killed and the whole body stored. drop: killed and the body dropped. leave: no bird is swapped or killed (eggs and young only)", "butcher", "body", "drop", "leave"),
	    number("breedhens", "Hens a Breeding coop", "9", false, "A Breeding coop with fewer hens than this is filled from the Growing coops before any hen is swapped (the breeding layout: nine hens staggered so each has a free square under it, and the male at the bottom)"),
	    number("layhens", "Hens an Egg laying coop", "8", false, "An Egg laying coop with fewer hens than this is filled before any hen is swapped (the laying layout: two rows of four hens, each with a 2x2 space for its eggs under it; hens off it are moved onto it)"),
	    yesno("dry", "Only show the plan", "no", "Open every coop and say which birds would move and which would be processed, without taking or moving anything"));
	bot("boards", "Saw boards", "Saws boards from the logs in a Logs area and stores them where boards go.",
	    number("count", "Boards to saw", "", true, "How many new boards to saw and store this run"),
	    wood("wood", "Wood", "any", "any, or one kind of wood (larch, cherry...): only those logs are sawn"),
	    area("logs", "Logs area", "logs", false, "The area with the logs. Empty: the nearest area with the Logs role"));
	bot("blocks", "Chop blocks", "Chops wooden blocks from the logs in a Logs area with the axe and stores them where blocks go.",
	    number("count", "Blocks to chop", "", true, "How many new blocks to chop and store this run"),
	    wood("wood", "Wood", "any", "any, or one kind of wood (larch, maple...): only those logs are chopped"),
	    area("logs", "Logs area", "logs", false, "The area with the logs. Empty: the nearest area with the Logs role"));
	bot("branches", "Split blocks into branches", "Takes wooden blocks from storage, splits them into branches and stores the branches where branches go.",
	    number("count", "Branches to make", "", true, "How many new branches to make and store this run; a block gives several, so the last block may bring a few more"),
	    wood("wood", "Wood", "any", "any, or one kind of wood (larch, maple...): only blocks of it are split, taken from areas that name that block"));
	bot("build", "Build signs", "Builds building signs: those found before, then the ones seen at each area named. Materials are fetched as chosen in the Scheduler's Orders tab, Construction groups.",
	    number("count", "Buildings to finish", "", false, "Empty or 0: every sign found"),
	    text("stops", "Areas to visit", "", false, "Area names separated by ; (signs seen on arriving are built)"),
	    text("patrol", "Network to patrol", "", false, "Visits every waypoint of this route network and builds the signs seen there"));
	bot("construct", "Build Construction areas", "Places the building chosen on each Construction area at every planned spot (the outlines shown in its role settings) and builds each sign with materials from storage.",
	    area("area", "Construction area", Construction.ROLE, false, "One area to build. Empty: every area with the Construction role, nearest first"));
	bot("market", "Read a market", "Reads the barter stands of a market: travels there if not already in it, then visits every waypoint of the market's route network and records each stand within reach once.",
	    text("market", "Market network", "", true, "The market's route network (Waypoints window)"),
	    number("reach", "Stand distance (tiles)", "5", false, "Stands this close to the route are read"),
	    text("via", "Networks on the way", "", false, "Your own way there, network names separated by ; (empty: the client decides)"));
	bot("forage", "Forage (danger test)", "Visits every waypoint of a route network, keeping away from dangerous animals (flag the network in the Waypoints window). Gathers nothing yet.",
	    text("network", "Network", "", true, "The route network to walk (Waypoints window)"),
	    text("via", "Networks on the way", "", false, "Your own way there, network names separated by ; (empty: the client decides)"));
	bot("trees", "Tree farm", "Tree farming in the Tree farm areas: gathers from fully grown trees and fells them, removes stumps, stores blocks, stacks logs; plants sprouted pots on the empty spots; fills new pots, puts them in the herbalist tables and sets a planting run for when they sprout.",
	    area("area", "Tree farm area", Trees.FARM, false, "The Tree farm area. Empty: every area with the Tree farm role"),
	    choice("do", "Job", "all", "all: harvest, plant, then prepare new pots; or one of them. plan: only report what stands on the grid", "all", "harvest", "plant", "prepare", "plan"));
	bot("footprint", "Map a footprint", "Measures the footprint of an object that shows no box: Shift+left-click it in a Hitbox measuring area and the character walks into it from every side. An object with a box (a chest) measures the character instead, which is needed once first.");
	bot("clear", "Clear an area", "Empties a Clearing area of boulders, bushes, logs, trees and stumps, then deletes the area.",
	    area("area", "Clearing area", Trees.CLEARING, false, "The area to clear. Empty: every area with the Clearing role, nearest first; a character with no free section left goes on to the next area"),
	    yesno("drop", "Drop at once", "no", "Everything gathered, chipped or chopped is dropped where it comes in, never stored; what falls is left lying, and every log is sawn into boards on the spot"),
	    yesno("logsonly", "Only logs from trees", "no", "Nothing is taken off trees and bushes (no seeds, bark, branches) and what falls from them, stumps and bushes is left on the ground; logs still go to the Logs area"));
	bot("liftdump", "Move objects to dump", "Drag a rectangle on the map; the character walks through it to list the kinds of object there, you untick the ones to leave alone, and the rest are lifted and carried to the closest Liftable Object Dump area with room.");
	bot("pickitems", "Pick up ground items", "Drag a rectangle on the map; the character walks through it to list the items lying on the ground, and the one you click is picked up and stored where it belongs. The list comes back for the next one until Done.");
	bot("landscape", "Level ground", "Levels a Landscaping area, or every area on one Height reference as one shape, to the reference's height with land surveys, clearing first.",
	    area("area", "Landscaping area", Landscape.ROLE, false, "The area to level. Empty: the nearest area with the Landscaping role"),
	    area("ref", "Or every area on", Landscape.REF, false, "A Height reference: every Landscaping area using it is levelled as one shape, all cleared first. Takes the place of Landscaping area"),
	    yesno("clear", "Clear area first?", "yes", "Run the clearing job on the area first (trees, stumps, bushes, boulders, logs)"),
	    yesno("drop", "Clearing drops at once", "yes", "For the clearing first: everything it gathers is dropped where it comes in and every log sawn on the spot"),
	    yesno("logsonly", "Clearing: only logs from trees", "no", "For the clearing first: nothing is taken off trees and bushes and what falls from them is left on the ground; logs still go to the Logs area (turn Clearing drops at once off)"));
	bot("pave", "Lay stone paving", "Paves every Paving area with the stone chosen in its settings, fetching it from storage and ordering it when there is none.",
	    area("area", "Paving area", Paving.ROLE, false, "One area to pave. Empty: every area with the Paving role"),
	    new P("stone", Kind.STONE, "Stone", "", false, null, "Pave with this stone instead of the one chosen in the area's settings"));
	bot("stone", "Dig stone", "Digs stone in a Stone digging area and stores it where stone goes.",
	    number("count", "Stones to dig", "", true, "How many stones to dig and store this run"),
	    text("stone", "Stone", "", false, "any, or one kind (granite, soapstone...): only tiles known to give it are dug. Empty: the stone set on the Stone digging area (any if none); with a kind and no area, the nearest area set to it"),
	    area("area", "Stone digging area", "stonedig", false, "The area to dig in. Empty: the nearest area with the Stone digging role"));
	bot("clay", "Dig ball clay", "Digs ball clay on every shallow water tile of the Ball Clay areas and stores it in the nearest Storage area that takes it, travelling between networks.",
	    area("area", "Ball Clay area", "ballclay", false, "The area to dig. Empty: every area with the Ball Clay role, nearest first"),
	    number("count", "Clay to dig", "", false, "Stop after this much clay. Empty: dig every shallow water tile not dug lately"));
	bot("cellar", "Dig a cellar", "Started outside: Shift+left-click the house and the bot goes in. Places the Cellar Door sign if the house has none, builds it, then digs boulders out of the cellar door, sets each down on an empty spot, chips it and drops the stone, until a dig takes the character down into the finished cellar.",
	    area("houses", "Houses area", null, false, "An area with houses in it (a Construction area of log cabins, say): every house there gets its cellar door and its cellar dug, the doors' boards and blocks counted in storage first and what is missing ordered. Empty: one house"),
	    area("area", "Area in the house", null, false, "An area drawn inside the house: the bot goes there first. Empty: start the job in the house, or outside it and Shift+left-click the house"),
	    choice("quality", "Material quality", "lowest", "Lowest: the lowest quality material first. Highest: the best first. Any: the nearest storage. In chests each item's quality is read; for stockpiles the Storage areas' quality ranges are trusted", "lowest", "highest", "any"),
	    number("qmin", "Min quality", "", false, "Only material of this quality or better. Empty: no limit"),
	    number("qmax", "Max quality", "", false, "Only material of this quality or lower. Empty: no limit"));
	bot("cupboards", "Fill a house with cupboards", "Started outside: Shift+left-click the house and the bot goes in (or start it on the house's ground floor). Walks every floor and the cellar, works out the layout with the most cupboards for each room, then places and builds every cupboard, fetching boards from storage.",
	    area("houses", "Houses area", null, false, "An area with houses in it (a Construction area of log cabins, say): every house there is filled, the boards for all of them counted in storage first and what is missing ordered. Empty: one house, clicked or stood in"),
	    yesno("plan", "Only show the plan", "no", "Yes: nothing is built; the layout of every room is written to the bot log"),
	    choice("quality", "Material quality", "lowest", "Lowest: the lowest quality material first. Highest: the best first. Any: the nearest storage. In chests each item's quality is read; for stockpiles the Storage areas' quality ranges are trusted", "lowest", "highest", "any"),
	    number("qmin", "Min quality", "", false, "Only material of this quality or better. Empty: no limit"),
	    number("qmax", "Max quality", "", false, "Only material of this quality or lower. Empty: no limit"));
	/* Old jobs and scenario steps naming swill run Manage inventory. */
	bot("swill", "Manage inventory (old name: Surplus to swill)", "Runs Manage inventory: keep amounts, Storage limits and quality seed chests.",
	    text("quality", "Quality seed areas", "", false, "Names of the quality seed areas, comma separated (empty: every area with the Quality seeds role): their chests are kept at most half full, or their Fill %"),
	    yesno("dry", "Only show the plan", "no", "Read every area and say what would move where, without moving anything"));
	bot("feed", "Feed swill", "Fills the feeding troughs in Swill consumer areas from the Swill area each names, then compost bins above the threshold.",
	    number("threshold", "Compost only above (litres)", "1000", false, "Compost bins are filled only while all cisterns together hold more than this"),
	    yesno("water", "Water the chicken coops", "yes", "Fill coops short of water from the well in the Water source area, carrying its barrel"));
	bot("herd", "Look after a herd", "Adds new animals to the roster, milks, shears, culls by the herd ranking and butchers, in the pen.",
	    choice("kind", "Animals", "sheep", "Which herd", Unfinished.kinds("sheep", "goat", "cattle", "pig", "horse")),
	    choice("do", "Job", "all", "all: every job in order (Herd settings can leave out milking or shearing); or one job", "all", "add", "milk", "shear", "cull"),
	    yesno("topup", "Top off the Drinking hub before milking", "no", "Before milking, fill the Drinking hub's empty barrels from the Milk source cisterns (as Manage inventory does), which also makes room in the cisterns for the new milk"),
	    area("pen", "Pen", "sheeppen", false, "The pen. Empty: the nearest area with the pen role of the kind (Sheep pen, Goat pen, Cattle pen, Pig pen, Horse pen)"),
	    tool("tslaughter", "Slaughter tool", "Put on to slaughter"),
	    tool("tbutcher", "Butcher tool", "Put on to skin, clean, butcher and collect bones"),
	    tool("tshear", "Shearing tool", "Put on to shear"));
	bot("recipes", "Learn recipes", "Reads every recipe of the craft menu from its craft window (no materials used), then walks the Storage areas and records what in cupboards, chests and barrels counts as each ingredient. Stockpiles are never opened.",
	    choice("do", "What to do", "all", "All: read the recipes, then walk storage. Learn: only read the recipes. Walk: only walk storage with the recipes already read. New: read new recipes, then go only to the containers that held an item not checked yet when they were last opened.", "all", "learn", "walk", "new"),
	    area("area", "Only this area", null, false, "Walk only this area. Empty: every Storage area with containers or barrels"),
	    text("only", "Only recipes with", "", false, "Walk storage only for recipes whose menu page or name has this text, e.g. Food. Empty: every recipe"),
	    yesno("relearn", "Read known recipes again", "no", "Off: recipes already recorded are skipped. On: every craft window is opened and recorded again"),
	    yesno("thorough", "Try every ingredient", "no", "Off: only ingredients that aren't an item by themselves (Milk, Block of Wood) are tried against storage. On: every ingredient is, which takes much longer"));
	bot("plants", "Scan plants", "Lists every plant around you and what the crop data is missing for each kind.");
	bot("goto", "Go to", "Travels to a saved place or area, or onto another route network (through gates, roads and thingwalls).",
	    text("to", "Place or area", "", false, "Name of a saved place or area"),
	    text("network", "Onto network", "", false, "A route network to travel to; the client works out the way"),
	    text("via", "Networks on the way", "", false, "Your own way, network names separated by ; (empty: the client decides)"));
	bot("selftest", "Self test", "Tests the client's own features on a test character (settings, HUD, sorting, quick slots, equip sets, drop protection, overlays) and says PASS, FAIL or SKIP for each; for recorded runs.",
	    text("only", "Only these checks", "", false, "Words from the checks' names, comma separated (e.g. sort, equip); empty: all of them"),
	    number("pause", "Seconds to show each thing", "3", false, "How long things that are judged by eye stay on screen for the video (0-30)"),
	    area("area", "Test area", "selftest", false, "Empty: the area with the Self test role, else the containers within 15 tiles"));
	bot("walktest", "Walk test", "Walks about that many tiles away and back to where it started (to test scheduled runs and recordings).",
	    number("tiles", "Tiles", "10", false, "How far to walk before coming back (1-50)"));
	bot("approach", "Approach test", "Reaches an animal the way the herd bots do and picks an option on it (Shift+right-click with the Approach test on in the bot menu).",
	    text("id", "Animal", "", true, "The animal's object number (set by Shift+right-click)"),
	    text("opt", "Option", "Inspect", false, "The menu option to pick"));
	bot("pathtest", "Pathing test", "Opens every container in the Pathing testing areas one after another and times each (walking there, opening), to tune how bots approach objects in rows.",
	    area("area", "Area", "pathtest", false, "Empty: every area with the Pathing testing role"),
	    choice("approach", "Approach", "new", "New: rows, the side that worked for the row, row order, real footprints. Old: what the other bots use now. Both: old (nearest first) then new, from the same start, to compare",
		   "new", "old", "both"),
	    choice("order", "Order", "rows", "Rows: each line of containers end to end. Nearest: nearest first, each time from the last one", "rows", "nearest"),
	    number("rounds", "Rounds", "1", false, "Repeat the whole test this many times (1-20)"));
	bot("piletest", "Stockpile testing", "Takes an item out of the stockpiles in the Stockpile testing areas and puts it all back, timing both, to improve how bots use piles.",
	    text("item", "Item", "", true, "Part of the item's name, e.g. straw"),
	    number("count", "How many", "", false, "Empty: as many as fit"),
	    area("area", "Area", "piletest", false, "Empty: every area with the Stockpile testing role"),
	    choice("approach", "Approach", "new", "New: rows, real footprints, buried piles passed over (taking from the outside in). Old: what the other bots use now. Both: old then new from the same start",
		   "new", "old", "both"),
	    number("rounds", "Rounds", "1", false, "Repeat the whole test this many times (1-20)"));
	bot("conttest", "Container testing", "Takes an item out of the cabinets and chests in the Container testing areas and puts it all back, timing both, to improve how bots use containers.",
	    text("item", "Item", "", true, "Part of the item's name"),
	    number("count", "How many", "", false, "Empty: as many as fit"),
	    area("area", "Area", "conttest", false, "Empty: every area with the Container testing role"),
	    choice("approach", "Approach", "new", "New: rows, the side that worked for the row, real footprints. Old: what the other bots use now. Both: old then new from the same start",
		   "new", "old", "both"),
	    number("rounds", "Rounds", "1", false, "Repeat the whole test this many times (1-20)"));
	bot("gamecheck", "Game check", "After a game update: checks the game facts the bots rely on and reports what changed, with the fix.",
	    yesno("open", "Open nearby objects and menus", "yes", "Open the nearest barrel, cistern, trough, compost bin and chicken coop, a drink and a ripe crop's menu (nothing is changed); no: only ask the server about names"),
	    number("range", "How far to go (tiles)", "40", false, "Objects and crops further than this are left out (1-100)"),
	    yesno("fix", "Write the clear fixes", "no", "Write new window titles, menu options and crop stages it is sure of to gamefacts.txt (used from the next start)"));
	bot("calibrate", "Calibrate", "Re-learns how full and empty piles and containers look.",
	    yesno("reset", "Start over", "yes", "Forget what was learned first"),
	    yesno("quick", "Quick", "no", "Open one of each kind and look instead of all"),
	    yesno("cycle", "Fill and empty to learn", "yes", "Use the Filling material and Stockpile calibration zone areas"));
	bot("scenario", "Scenario", "Runs a saved scenario's steps in order.",
	    new P("name", Kind.SCENARIO, "Scenario", "", true, null, "Which scenario"));
	bot("bed", "Go to bed", "Walks to a bed in a Bed area and sleeps: heals, clears Travel Weariness and logs the character out, so it is always the last step. Its own bed first (a Bed area listing its name), else a shared one; away from home it travels home first. No free bed: #information says so and it logs out where it stands.");
	if(!Unfinished.on())
	    bots.keySet().removeAll(Unfinished.BOTS);
    }

    public static Bot get(String id) {return(bots.get(id));}
    public static Collection<Bot> all() {return(bots.values());}

    /*
     * The job line for bot id with these values: empty values and values
     * equal to the default are left out (the bot uses its default).
     */
    public static String job(String id, Map<String, String> vals) {
	StringBuilder sb = new StringBuilder(id);
	Bot b = bots.get(id);
	for(Map.Entry<String, String> e : vals.entrySet()) {
	    String v = (e.getValue() == null) ? "" : e.getValue().trim();
	    if(v.isEmpty())
		continue;
	    P p = null;
	    if(b != null) {
		for(P q : b.params) {
		    if(q.name.equals(e.getKey()))
			p = q;
		}
	    }
	    if((p != null) && !p.required && v.equals(p.def))
		continue;
	    sb.append(' ').append(e.getKey()).append('=').append(BotManager.quote(v));
	}
	return(sb.toString());
    }

    /* The values in a job line for one bot ("plow area=x" -> {area=x}); null if it isn't that bot. */
    public static Map<String, String> values(String job) {
	List<String> w = BotManager.words(job);
	if(w.isEmpty())
	    return(null);
	Map<String, String> ret = new LinkedHashMap<>();
	for(int i = 1; i < w.size(); i++) {
	    int eq = w.get(i).indexOf('=');
	    if(eq > 0)
		ret.put(w.get(i).substring(0, eq), w.get(i).substring(eq + 1));
	}
	return(ret);
    }

    /* What is missing before the job can run: required values left empty. */
    public static List<String> missing(String id, Map<String, String> vals) {
	List<String> ret = new ArrayList<>();
	Bot b = bots.get(id);
	if(b == null)
	    return(ret);
	for(P p : b.params) {
	    String v = vals.getOrDefault(p.name, "");
	    if(p.required && ((v == null) || v.trim().isEmpty()))
		ret.add(p.label);
	}
	return(ret);
    }
}
