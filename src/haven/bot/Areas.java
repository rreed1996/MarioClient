package haven.bot;

import haven.*;
import haven.bot.Locator.Loc;
import java.awt.Color;
import java.nio.file.*;
import java.util.*;

/*
 * Saved areas, in ~/.haven-bot/areas.txt. An area is a named rectangle of
 * tiles with roles (crop:Carrot, storage, ...) and put/take item lists.
 * Bots find areas by role or item, not by name. Stored as grid ID + offset.
 */
public class Areas {
    /* Every role an area can have, in the order the Areas window offers them. */
    public static final String[] ROLES = {"crop", "seed", "trough", "storage", "water", "overflow", "dump", "filler", "pilecal", "milk", "drinkhub", "swill", "consumer", "compost", "excess", "seedsort", "qseeds", "bulkseed", "pathtest", "piletest", "conttest", "selftest", "logs", "stonedig", "lowtraffic", "sheeppen", "milkbarrel", "butcher", "goatpen", "cattlepen", "pigpen", "horsepen", "hitbox", "treefarm", "treepots", "treesoil", "treewater", "htable", "logrecovery", "clearing", "thingwall", "bed", "landscape", "heightref", "paving", "tools", "ballclay", "construction", "liftdump", "swilltrough", "mill", "granary", "coops", "kiln", "potter", "lighting", "fuel", "garden", "winepress", "pressfeed", "vinegarferm"};
    public static final List<String> KNOWNSPECS = Arrays.asList(ROLES);

    /* A role's name as shown to players. */
    public static String pretty(String s) {
	if(s.equals("dump"))
	    return("Dumping zone");
	if(s.equals("filler"))
	    return("Filling material");
	if(s.equals("pilecal"))
	    return("Stockpile calibration zone");
	if(s.equals("milk"))
	    return("Milk source");
	if(s.equals("mill"))
	    return("Flour mill");
	if(s.equals("granary"))
	    return("Granary");
	if(s.equals("coops"))
	    return("Coop");
	if(s.equals("kiln"))
	    return("Kiln");
	if(s.equals("potter"))
	    return("Potter");
	if(s.equals("lighting"))
	    return("Lighting");
	if(s.equals("fuel"))
	    return("Fuel");
	if(s.equals("garden"))
	    return("Garden");
	if(s.equals("winepress"))
	    return("Wine press");
	if(s.equals("pressfeed"))
	    return("Grape juice feed");
	if(s.equals("vinegarferm"))
	    return("Vinegar fermentation");
	if(s.equals("drinkhub"))
	    return("Drinking hub");
	if(s.equals("swill"))
	    return("Swill (trough and cisterns)");
	if(s.equals("water"))
	    return("Water source");
	if(s.equals("consumer"))
	    return("Swill consumers");
	if(s.equals("seedsort"))
	    return("Bulk seed sorting");
	if(s.equals("excess"))
	    return("Excess quality seeds");
	if(s.equals("qseeds"))
	    return("Quality seeds");
	if(s.equals("bulkseed"))
	    return("Normal bulk seeds/produce");
	if(s.equals("compost"))
	    return("Compost");
	if(s.equals("pathtest"))
	    return("Pathing testing");
	if(s.equals("piletest"))
	    return("Stockpile testing");
	if(s.equals("conttest"))
	    return("Container testing");
	if(s.equals("treefarm"))
	    return("Tree farm");
	if(s.equals("treepots"))
	    return("Tree pots");
	if(s.equals("treesoil"))
	    return("Tree soil");
	if(s.equals("treewater"))
	    return("Tree water");
	if(s.equals("htable"))
	    return("Herbalist tables");
	if(s.equals("logrecovery"))
	    return("Log recovery");
	if(s.equals("hitbox"))
	    return("Hitbox measuring");
	if(s.equals("stonedig"))
	    return("Stone digging");
	if(s.equals("sheeppen"))
	    return("Sheep pen");
	if(s.equals("goatpen"))
	    return("Goat pen");
	if(s.equals("cattlepen"))
	    return("Cattle pen");
	if(s.equals("pigpen"))
	    return("Pig pen");
	if(s.equals("horsepen"))
	    return("Horse pen");
	if(s.equals("milkbarrel"))
	    return("Milking barrel");
	if(s.equals("butcher"))
	    return("Butcher area");
	if(s.equals("tools"))
	    return("Tool storage");
	if(s.equals("lowtraffic"))
	    return("Low traffic");
	if(s.equals("selftest"))
	    return("Self test");
	if(s.equals("landscape"))
	    return("Landscaping");
	if(s.equals("heightref"))
	    return("Height reference");
	if(s.equals("paving"))
	    return("Paving");
	if(s.equals("ballclay"))
	    return("Ball Clay");
	if(s.equals("construction"))
	    return("Construction");
	if(s.equals("liftdump"))
	    return("Liftable Object Dump");
	if(s.equals("swilltrough"))
	    return("Swill trough");
	return(s.isEmpty() ? s : (Character.toUpperCase(s.charAt(0)) + s.substring(1)));
    }

    /* What each of ROLES is for, in the same order. */
    private static final String[] ROLETIPS = {
	"Field where the crop grows", "Where seeds for replanting the crop are kept",
	"Where surplus seeds go", "Storage: the Manage inventory bot's storage, filled with what bulk areas hold above their keep amounts and trimmed to the limits set on its Put items, and containers to its Fill % (lowest quality out first); one kind of storage (containers, barrels or stockpiles: chosen beside the colour), barrels and stockpiles holding one item", "Water source: a well and a barrel; the feeding bot fills the barrel at the well to water the chicken coops (bring your own vessels here to fill them)",
	"Overflow storage: items with no area of their own, or whose area is full, go to the nearest overflow area's containers (the next nearest when full; the Dumping zone when all are full)",
	"Dumping zone: items on the dump list (Options > Custom settings) that would go to overflow are dropped on the ground here; so is any other item when every overflow area is full (never tools)",
	"Filling material: containers of spare items the calibrate bot uses to fill an empty container completely, to learn how a full one looks; it takes them back afterwards",
	"Stockpile calibration zone: free ground where the calibrate bot puts a one-item pile, to learn how an almost empty pile looks; it puts the item back afterwards",
	"Milk source: barrels and cisterns where the herd bot keeps its milk. Bots don't drink from it",
	"Drinking hub: barrels and cisterns of milk, and barrels of water. A bot out of milk fills its waterskins, jugs and buckets here (nearest hub first, the next when one runs out); water only when no hub has milk. Order runs check the milk here",
	"Swill: the trough and the cisterns. Surplus on the Swill list goes into the trough of the Swill area with the highest Min q it meets; below every Min q it is dumped. A full trough is carried to a cistern and put back",
	"Swill consumers: feeding troughs and chicken coops; the feeding bot fills them with swill from the Swill area chosen under Swill from (none chosen: not fed)",
	"Compost: compost bins; the feeding bot fills them with swill from the Swill area chosen under From, once every consumer trough is full and enough swill is stored. Worms: the earthworms the tree farm leaves in each bin",
	"Excess quality seeds: chests for what the quality seed chests have too much of (items in both its Put and Take lists); the bulk farm replants with it first. Ordinary storing and fetching leave it alone",
	"Bulk seed sorting: barrels for one crop's seeds (in its Put and Take lists), kept apart by quality: each stack goes into the best barrel not better than it (better than all: an empty barrel); replanting takes from the top barrel, swill from the lowest",
	"Quality seeds: containers of seeds kept apart by quality for the quality run (farmq). Bulk farming, storing, fetching and overflow never use it, whatever its Put and Take lists say; Manage inventory keeps its chests at most half full, or the Fill % in its role settings",
	"Normal bulk seeds/produce: containers (and barrels, piles) of seeds or produce for the bulk fields (in its Take list). Replanting takes the best quality from all of these and the Bulk seed sorting areas, after the excess quality seeds",
	"Pathing testing: containers the path test bot (pathtest) opens one by one, timing how long it takes to reach and open each",
	"Stockpile testing: piles the pile test bot (piletest) takes an item from and puts it back into, timed",
	"Container testing: containers the container test bot (conttest) takes an item from and puts it back into, timed",
	"Self test: the test character's fenced area; the self test bot uses the containers here (anything in it may be lost)",
	"Logs: logs lying here are sawn into boards by the board sawing bot",
	"Stone digging: ground the stone digging bot digs stone from (it learns which tile gives which stone). Set the stone dug here in its settings (any by default)",
	"Low traffic: walks keep out of this area unless the job starts or ends inside it. Any way around is taken, however long; only with no way around does a walk go through. For pens and other busy places",
	"Sheep pen: the sheep the herd bot looks after (memorizing, milking, shearing, culling); give it Low traffic too so other walks go around",
	"Milking barrel: one barrel, kept empty, that the herd bot carries to milk the animals",
	"Butcher area: where carcasses are carried and butchered, when the herd setting says so",
	"Goat pen: the goats the herd bot looks after (memorizing, milking, shearing, culling); give it Low traffic too so other walks go around",
	"Cattle pen: the cattle the herd bot looks after (memorizing, milking, culling); give it Low traffic too so other walks go around",
	"Pig pen: the pigs the herd bot looks after (memorizing, culling); give it Low traffic too so other walks go around",
	"Horse pen: the horses the herd bot looks after (memorizing, culling); give it Low traffic too so other walks go around",
	"Hitbox measuring: a clear area of about 10x10 tiles with one object in its middle; the footprint job walks into the object from every side to measure it",
	"Tree farm: trees are planted here on a grid, one kind of tree; set the kind and the gaps (empty tiles between trees) on the area. The edge tiles stay empty",
	"Tree pots: containers holding the empty treeplanter's pots",
	"Tree soil: containers of soil or mulch for the pots (4 each), best quality first. With the Compost role too, mulch is taken from its compost bins",
	"Tree water: water for the pots (1 l each): barrels first, then a well",
	"Herbalist tables: where filled pots sprout, 4 pots to a table",
	"Log recovery: ground where felled trees land outside the Tree farm; logs and blocks of its wood (or any) are collected here too",
	"Clearing: an area the clearing job empties of boulders, bushes, trees, stumps and logs, without replanting; set the side trees are felled from. The job deletes the area once everything is cleared",
	"Thingwall: around a thingwall; trips by Charter Secret start here",
	"Bed: beds the Go to bed job sleeps in. List the characters it is for in its settings; with none listed it is shared by any character",
	"Landscaping: ground the landscaping job levels to the height of its Height reference (chosen in its settings), clearing it first",
	"Height reference: flat ground whose height Landscaping areas are levelled to (a village centre, say)",
	"Paving: ground the paving job lays stone paving over, with the stone chosen in its settings. Tiles already paved with that stone are left; other paving is replaced",
	"Tool storage: containers of tools. A bot needing a tool that isn't on the character takes the best one here and puts it back after the job",
	"Ball Clay: shallow water the ball clay job digs",
	"Construction: buildings the construct job places and builds here, set in its settings",
	"Liftable Object Dump: where the Move objects to dump job sets down the objects it lifts out of a dragged rectangle, packed as tightly as they fit from the side away from the open side. The closest one with room fills first",
	"Swill trough: one or more troughs next to a field (pick it under Swill trough in the field's settings); the farm bot pours its swill here, fullest trough first, and Manage inventory carries every trough with anything in it to this area's Swill area, empties it into the cisterns and brings it back",
	"Flour mill: the milling machine and one empty barrel; the Flour mill job grinds seed here",
	"Granary: the granary the Flour mill job keeps stocked with flour, at the amounts set in its settings",
	"Coop: the chicken coops the Chickens and ducks job looks after. In its settings, Set coop types says which coop is for chickens or ducks, and whether it is Egg laying, Breeding or Growing. Give the area Swill consumers too for the feeding bot to fill the coops",
	"Kiln: the kilns the Garden pots job loads, fuels, lights and empties",
	"Potter: the potter's wheel the Garden pots job shapes pots at (a better wheel gives better unfired pots). Clay stockpiles standing in the area are used first",
	"Lighting: a brazier and a torch post. Jobs that light a fire take the torch here, light it on the brazier and hang it back put out. The Brazier refill job keeps every Lighting area's brazier full of coal",
	"Fuel: stockpiles of one fuel for kilns; its settings say which (branches, coal, blocks). Give the area the Storage role too (stockpiles, the fuel on Put) for bots to store that fuel here",
	"Garden: where garden pots stand. Its settings give the plant grown here and the grid the pots are set down on, and place an order for pots",
	"Wine press: the wine press. The Press grapes job presses grapes here and sets the juice barrel it is filling down in this area, so leave a free tile or two",
	"Grape juice feed: give this to a Storage area listing Grapes under Take; the Press grapes job takes its grapes only from such areas",
	"Vinegar fermentation: the containers the buckets are kept in while grape juice turns to vinegar. The Make vinegar job fills empty buckets here with juice and pours the finished vinegar off, and sets a barrel down in this area while it works, so leave a free tile or two",
    };

    /* What a role is for; "" for one without a text. */
    public static String roletip(String role) {
	int i = KNOWNSPECS.indexOf(role);
	return(((i >= 0) && (i < ROLETIPS.length)) ? ROLETIPS[i] : "");
    }

    /* Roles are stored as specs, some with a setting: "crop:Carrot", "milk:Goatsmilk". */

    public static String rolename(String spec) {
	int c = spec.indexOf(':');
	return(((c < 0) ? spec : spec.substring(0, c)).toLowerCase());
    }

    private static boolean croprole(String role) {return(role.equals("crop") || role.equals("seed"));}

    /* The crop the Crop and Seed roles are for, or "". */
    public static String croptype(List<String> specs) {
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && croprole(rolename(s)))
		return(s.substring(c + 1));
	}
	return("");
    }

    private static String cropspec(String role, String type) {
	return((croprole(role) && !type.isEmpty()) ? (role + ":" + type) : role);
    }

    public static List<String> withcrop(List<String> specs, String type) {
	List<String> ret = new ArrayList<>();
	for(String s : specs)
	    ret.add(croprole(rolename(s)) ? cropspec(rolename(s), type) : s);
	return(ret);
    }

    /* specs with a role added, if missing. Crop and Seed share their crop. */
    public static List<String> withrole(List<String> specs, String role) {
	List<String> ret = new ArrayList<>(specs);
	for(String s : specs) {
	    if(rolename(s).equals(role))
		return(ret);
	}
	ret.add(cropspec(role, croptype(specs)));
	return(ret);
    }

    /* A Milk source's kind ("Sheepsmilk"), or "" for any kind. */
    public static String milkkind(List<String> specs) {
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && rolename(s).equals(MILK))
		return(s.substring(c + 1));
	}
	return("");
    }

    public static List<String> withmilk(List<String> specs, String kind) {
	List<String> ret = new ArrayList<>();
	for(String s : specs)
	    ret.add(!rolename(s).equals(MILK) ? s : kind.isEmpty() ? MILK : (MILK + ":" + kind));
	return(ret);
    }


    /*
     * Put/take entries are an item name pattern (or resource path), and
     * optionally "|pile" when the item may also be stockpiled in the area:
     * bots fill the area's containers first and stockpile what is left. Without
     * it (the default) the item only goes in containers.
     */
    public static final String CONTAINER = "container", STOCKPILE = "stockpile";

    /* The item name pattern of an entry, without its storage mode. */
    public static String itempat(String entry) {
	int i = entry.indexOf('|');
	return((i < 0) ? entry : entry.substring(0, i));
    }

    /* The entry's options after its item pattern ("pile", "keep500"). */
    private static List<String> opts(String entry) {
	List<String> ret = new ArrayList<>();
	String[] p = entry.split("[|]");
	for(int i = 1; i < p.length; i++) {
	    if(!p[i].trim().isEmpty())
		ret.add(p[i].trim());
	}
	return(ret);
    }

    private static String join(String entry, List<String> opts) {
	StringBuilder sb = new StringBuilder(itempat(entry));
	for(String o : opts)
	    sb.append('|').append(o);
	return(sb.toString());
    }

    /* CONTAINER or STOCKPILE. */
    public static String storemode(String entry) {
	return(opts(entry).contains("pile") ? STOCKPILE : CONTAINER);
    }

    /* The entry with its storage mode set (its other options kept). */
    public static String withmode(String entry, String mode) {
	List<String> o = opts(entry);
	o.remove("pile");
	if(STOCKPILE.equals(mode))
	    o.add(0, "pile");
	return(join(entry, o));
    }

    /*
     * "|keep500" on a Put entry: amount to keep in this area; the rest may be
     * moved out. Counted per area.
     */

    /* The entry's keep amount, or 0 if it has none. */
    public static int keep(String entry) {
	for(String o : opts(entry)) {
	    if(o.startsWith("keep")) {
		try {
		    return(Math.max(0, Integer.parseInt(o.substring(4).trim())));
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(0);
    }

    /* The entry with keep amount n (0 removes it). */
    public static String withkeep(String entry, int n) {
	List<String> o = opts(entry);
	o.removeIf(s -> s.startsWith("keep"));
	if(n > 0)
	    o.add("keep" + n);
	return(join(entry, o));
    }

    /*
     * "|qmin420", "|qmax500", "|pri2" on a Put entry: quality range and
     * priority. Items go to the highest priority area whose range fits, then
     * the nearest.
     */

    private static double optnum(String entry, String key) {
	for(String o : opts(entry)) {
	    if(o.startsWith(key)) {
		try {
		    return(Double.parseDouble(o.substring(key.length()).trim()));
		} catch(NumberFormatException e) {
		}
	    }
	}
	return(Double.NaN);
    }

    /* The entry's lowest quality taken, NaN if no lower limit. */
    public static double qmin(String entry) {return(optnum(entry, "qmin"));}
    /* The entry's highest quality taken, NaN if no upper limit. */
    public static double qmax(String entry) {return(optnum(entry, "qmax"));}
    /* The entry's priority (higher goes first), 0 if none. */
    public static int pri(String entry) {
	double p = optnum(entry, "pri");
	return(Double.isNaN(p) ? 0 : (int)p);
    }

    private static String fmt(double v) {
	return((v == Math.rint(v)) ? Long.toString((long)v) : Double.toString(v));
    }

    /* The entry with its quality range set (NaN: no limit that way). */
    public static String withrange(String entry, double min, double max) {
	List<String> o = opts(entry);
	o.removeIf(s -> s.startsWith("qmin") || s.startsWith("qmax"));
	if(!Double.isNaN(min))
	    o.add("qmin" + fmt(min));
	if(!Double.isNaN(max))
	    o.add("qmax" + fmt(max));
	return(join(entry, o));
    }

    /* The entry with priority p (0 removes it). */
    public static String withpri(String entry, int p) {
	List<String> o = opts(entry);
	o.removeIf(s -> s.startsWith("pri"));
	if(p != 0)
	    o.add("pri" + p);
	return(join(entry, o));
    }

    /* "q420-q500", "q420 and up", "up to q500", "" if no range; plus " priority N". */
    public static String rangetext(String entry) {
	double lo = qmin(entry), hi = qmax(entry);
	String r = Double.isNaN(lo) ? (Double.isNaN(hi) ? "" : ("up to q" + fmt(hi)))
	    : (Double.isNaN(hi) ? ("q" + fmt(lo) + " and up") : ("q" + fmt(lo) + "-q" + fmt(hi)));
	int p = pri(entry);
	return((r + ((p != 0) ? ((r.isEmpty() ? "" : ", ") + "priority " + p) : "")).trim());
    }

    /*
     * Storage areas: "|lim3000" is the most of an item to keep (the excess is
     * trimmed by manage, storing is never refused), "|piles4" the most piles.
     */

    /* The entry's limit (most kept in a Storage area), or 0 if none. */
    public static int limit(String entry) {
	double v = optnum(entry, "lim");
	return(Double.isNaN(v) ? 0 : Math.max(0, (int)v));
    }

    /* The entry's most number of stockpiles, or 0 if none. */
    public static int maxpiles(String entry) {
	double v = optnum(entry, "piles");
	return(Double.isNaN(v) ? 0 : Math.max(0, (int)v));
    }

    /* "|pct20" on a house Storage area's Put entry: the item's share, in percent of all the house's container squares; 0 if none. */
    public static int share(String entry) {
	double v = optnum(entry, "pct");
	return(Double.isNaN(v) ? 0 : Math.max(0, Math.min(100, (int)v)));
    }

    /* The entry with share n percent (0 removes it). */
    public static String withshare(String entry, int n) {
	List<String> o = opts(entry);
	o.removeIf(s -> s.startsWith("pct"));
	if(n > 0)
	    o.add("pct" + Math.min(100, n));
	return(join(entry, o));
    }

    /* The shares of a Put list added up, leaving out the entry for item pattern except (null: none left out). */
    public static int shares(List<String> put, String except) {
	int sum = 0;
	for(String e : put) {
	    if((except == null) || !itempat(e).equalsIgnoreCase(except))
		sum += share(e);
	}
	return(sum);
    }

    /* The entry with limit n (0 removes it). */
    public static String withlimit(String entry, int n) {
	List<String> o = opts(entry);
	o.removeIf(s -> s.startsWith("lim"));
	if(n > 0)
	    o.add("lim" + n);
	return(join(entry, o));
    }

    /* The entry with most piles n (0 removes it). */
    public static String withmaxpiles(String entry, int n) {
	List<String> o = opts(entry);
	o.removeIf(s -> s.startsWith("piles"));
	if(n > 0)
	    o.add("piles" + n);
	return(join(entry, o));
    }

    /* "limit 3000, at most 4 piles", "" if neither. */
    public static String limittext(String entry) {
	List<String> l = new ArrayList<>();
	if(limit(entry) > 0)
	    l.add("limit " + limit(entry));
	if(maxpiles(entry) > 0)
	    l.add("at most " + maxpiles(entry) + " piles");
	if(share(entry) > 0)
	    l.add(share(entry) + "% of the house");
	return(String.join(", ", l));
    }

    /* Storage role; its detail is the storage kind ("storage:barrels"). */
    public static final String STORAGE = "storage";
    /* Walks keep out of these areas unless they start or end in one (Pathfinder). */
    public static final String LOWTRAFFIC = "lowtraffic";
    /* Herd bot roles, and the Milk source role (its detail: the milk kind, none = any kind). */
    public static final String SHEEPPEN = "sheeppen", GOATPEN = "goatpen", CATTLEPEN = "cattlepen", PIGPEN = "pigpen", HORSEPEN = "horsepen", MILKBARREL = "milkbarrel", BUTCHER = "butcher", MILK = "milk", TOOLS = "tools";
    /* Where bots refill their drinking vessels, and where the order milk check reads. */
    public static final String DRINKHUB = "drinkhub";
    public static final String KCONTAINERS = "containers", KBARRELS = "barrels", KPILES = "piles";
    /* Liftable objects themselves are kept here (empty barrels); which kinds is a setting (Liftables). Items are never stored in it. */
    public static final String KLIFT = "liftables";
    /*
     * Barrels and cisterns holding a liquid or flour, one content per area ("liquid:Water"). The content only
     * moves by carrying the whole barrel, so items are never stored in it and it has no Put or Take list.
     */
    public static final String KLIQ = "liquids";
    /*
     * A house: the area is drawn outside around it, and every container on every floor of the house standing in
     * it (cellar included) belongs to the area. Each Put item can have a share, in percent of all the
     * house's container squares; Manage inventory takes the lowest quality out of what is over its share.
     * Bots work in it through its floors (floors, below), which they see as containers Storage areas.
     */
    public static final String KHOUSE = "house";
    public static final List<String> KINDS = Arrays.asList(KCONTAINERS, KBARRELS, KPILES, KLIFT, KLIQ, KHOUSE);
    public static final List<String> KINDTIPS = Arrays.asList("Chests, cupboards and the like; any number of items", "Barrels; one item, the same in Put and Take",
							      "Stockpiles; one item, the same in Put and Take", "Liftable objects themselves, such as empty barrels; the Tidy job brings them here",
							      "Barrels and cisterns of one liquid or flour (water, honey, milk, flour); moved by carrying the barrel",
							      "A house: draw the area outside around it; every container on every floor (and the cellar) is this area's. Each Put item can have a share of all its squares");

    /* The content a liquids Storage area holds, as its barrels' windows name it ("Water"); "" if not set. A setting, not a role. */
    public static final String LIQUID = "liquid";
    public static String liquid(Area a) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && s.substring(0, c).equalsIgnoreCase(LIQUID))
		return(s.substring(c + 1).trim());
	}
	return("");
    }

    /* The contents offered for a liquids area: the usual ones, those the storage walk has read from barrels, and those areas already name. */
    public List<String> liquidnames() {
	Set<String> ret = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	ret.addAll(Arrays.asList("Water", "Domestic Honey", "Honey", "Grapejuice", "Vinegar", "Milk", "Cowsmilk", "Goatsmilk", "Sheepsmilk", "Wheat Flour", "Barley Flour", "Millet Flour"));
	ret.addAll(Recipes.liquids());
	for(Area a : all()) {
	    if(!liquid(a).isEmpty())
		ret.add(liquid(a));
	}
	return(new ArrayList<>(ret));
    }

    /* specs with the liquids content set ("" removes it). */
    public static List<String> withliquid(List<String> specs, String name) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(!((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(LIQUID))
		ret.add(s);
	}
	name = name.trim().replaceAll("[,;:|]", " ").trim();
	if(!name.isEmpty())
	    ret.add(LIQUID + ":" + name);
	return(ret);
    }

    /* A Storage area's kind of storage (containers if not set); null if it isn't a Storage area. */
    public static String storagekind(Area a) {return(storagekind0(a.specs));}

    public static String storagekind0(List<String> specs) {
	String ret = null;
	for(String s : specs) {
	    int c = s.indexOf(':');
	    String sn = (c < 0) ? s : s.substring(0, c);
	    if(!sn.equalsIgnoreCase(STORAGE))
		continue;
	    String k = (c < 0) ? "" : s.substring(c + 1).trim().toLowerCase();
	    ret = KINDS.contains(k) ? k : KCONTAINERS;
	}
	return(ret);
    }

    /*
     * A containers Storage area's Fill %: Manage inventory keeps its
     * containers' squares at most this full, taking the lowest quality out.
     * 0: no fill limit. Kept as a setting ("storefill:80"), not a role.
     */
    public static final String STOREFILL = "storefill";
    public static int storefill(Area a) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && s.substring(0, c).equalsIgnoreCase(STOREFILL)) {
		try {
		    return(Math.max(0, Math.min(100, Integer.parseInt(s.substring(c + 1).trim()))));
		} catch(NumberFormatException e) {
		    return(0);
		}
	    }
	}
	return(0);
    }

    /* specs with the Storage Fill % set (0 removes it). */
    public static List<String> withstorefill(List<String> specs, int p) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(!((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(STOREFILL))
		ret.add(s);
	}
	if(p > 0)
	    ret.add(STOREFILL + ":" + Math.min(100, p));
	return(ret);
    }

    /* The specs with the Storage role's kind set (the role added if missing). */
    public static List<String> withkind(List<String> specs, String kind) {
	List<String> ret = new ArrayList<>();
	for(String s : specs) {
	    int c = s.indexOf(':');
	    if(!((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(STORAGE))
		ret.add(s);
	}
	ret.add(STORAGE + ":" + kind);
	return(ret);
    }

    /*
     * Barrel and stockpile Storage areas hold one item, the same in Put and
     * Take. Returns why the lists don't fit kind, or null.
     */
    public static String kindproblem(String kind, List<String> put, List<String> take) {
	if(!KBARRELS.equals(kind) && !KPILES.equals(kind))
	    return(null);
	Set<String> items = new LinkedHashSet<>();
	for(String e : put) items.add(itempat(e).toLowerCase());
	if(items.size() > 1)
	    return("a " + kind + " Storage area holds one item; its Put list has " + items.size());
	Set<String> ti = new LinkedHashSet<>();
	for(String e : take) ti.add(itempat(e).toLowerCase());
	if(ti.size() > 1)
	    return("a " + kind + " Storage area holds one item; its Take list has " + ti.size());
	if(!items.isEmpty() && !ti.isEmpty() && !items.equals(ti))
	    return("a " + kind + " Storage area has the same item in Put and Take");
	return(null);
    }

    /*
     * Item groups: "gfx/invobjs/board-" takes every board, as entries match by
     * "name contains". The group of an item is its name up to the last dash of
     * its last part. "|fromwhitebeam" remembers the item it was made from.
     */

    /*
     * Items whose names have no dash (granite, soapstone) are grouped by the
     * pile they go into instead: "@stockpile-stone" takes every item known to
     * go into stone piles (learned by the bots, seeded by the pilegroup facts).
     */
    public static final String PILEGROUP = "@";

    /*
     * Items whose names end alike (cowhide-blood, goathide-blood) are one group too; its entry is
     * that ending ("hide-blood"). The fact group.words has each: ending=words=the game's own name.
     */
    private static String[] wordgroup(String item) {
	String sh = item.substring(item.lastIndexOf('/') + 1);
	for(String s : GameFacts.list("group.words")) {
	    String[] g = s.trim().split("=");
	    if((g.length == 3) && (sh.toLowerCase().endsWith(g[0]) || sh.equalsIgnoreCase(g[2])))
		return(g);
	}
	return(null);
    }

    /* The entry of the word group item is in ("hide-blood"), or null. */
    public static String wordgroupof(String item) {
	String[] g = wordgroup(item);
	return((g == null) ? null : g[0]);
    }

    private static boolean iswordgroup(String p) {
	return((p.indexOf('/') < 0) && p.equalsIgnoreCase(wordgroupof(p)));
    }

    /* The entries of every word group. */
    public static List<String> wordgroups() {
	List<String> ret = new ArrayList<>();
	for(String s : GameFacts.list("group.words"))
	    ret.add(s.trim().split("=")[0]);
	return(ret);
    }

    /* Does pattern pat take the item (resource name)? "Name contains", or a pile group. */
    public static boolean matchpat(String pat, String item) {
	if((pat == null) || (item == null) || pat.isEmpty())
	    return(false);
	if(pat.startsWith(RecipeGroups.PREFIX))
	    return(RecipeGroups.takes(pat.substring(RecipeGroups.PREFIX.length()), item));
	if(pat.startsWith(PILEGROUP))
	    return(inpilegroup(pat.substring(PILEGROUP.length()), item) || RecipeGroups.takeslabel(grouplabel(pat), item));
	if(iswordgroup(pat))
	    return(pat.equalsIgnoreCase(wordgroupof(item)));
	/* One kind of meat isn't every kind its name begins. */
	if(ItemKind.kind(pat))
	    return(pat.equalsIgnoreCase(item));
	String it = item.toLowerCase(), p = pat.toLowerCase();
	int at = it.indexOf(p);
	if(at < 0)
	    return(false);
	/* A whole item name ("gfx/invobjs/beet") is that item, not every longer
	 * name it begins (beetleaves, strawhat); groups end in "-" or "/". */
	if(p.contains("/") && !p.endsWith("-") && !p.endsWith("/")) {
	    int end = at + p.length();
	    if((end < it.length()) && Character.isLetterOrDigit(it.charAt(end)))
		return(it.indexOf(p, at + 1) >= 0 && matchpat(pat, it.substring(at + 1)));
	}
	return(true);
    }

    /* Does the item go into piles named pile (e.g. stockpile-stone)? */
    public static boolean inpilegroup(String pile, String item) {
	String sh = item.substring(item.lastIndexOf('/') + 1).toLowerCase();
	for(String s : GameFacts.list("pilegroup." + pile)) {
	    if(s.trim().equalsIgnoreCase(sh))
		return(true);
	}
	String pr = FullLooks.pileres(item);
	return((pr != null) && pr.substring(pr.lastIndexOf('/') + 1).equalsIgnoreCase(pile));
    }

    /* The pile group of an item (its pile's short name), or null if not known. */
    private static String pilegroupof(String item) {
	String pr = FullLooks.pileres(item);
	if(pr != null)
	    return(pr.substring(pr.lastIndexOf('/') + 1));
	String sh = item.substring(item.lastIndexOf('/') + 1).toLowerCase();
	for(String k : GameFacts.keys()) {
	    if(!k.startsWith("pilegroup."))
		continue;
	    for(String s : GameFacts.list(k)) {
		if(s.trim().equalsIgnoreCase(sh))
		    return(k.substring("pilegroup.".length()));
	    }
	}
	return(null);
    }

    /* The group pattern of an item pattern, or null if it has none (or is one). */
    public static String groupof(String pat) {
	if(isgroup(pat))
	    return(null);
	String wg = wordgroupof(pat);
	if(wg != null)
	    return(wg);
	String sh = pat.substring(pat.lastIndexOf('/') + 1);
	int d = sh.lastIndexOf('-');
	if(d > 0)
	    return(pat.substring(0, pat.length() - sh.length() + d + 1));
	String pg = pilegroupof(pat);
	return((pg == null) ? null : (PILEGROUP + pg));
    }

    public static boolean isgroup(String entry) {
	String p = itempat(entry);
	return(p.endsWith("-") || iswordgroup(p) || p.startsWith(PILEGROUP) || p.startsWith(RecipeGroups.PREFIX) || ItemKind.any(p));
    }

    /* "Any board" or "Any stone" for a group entry, else null. */
    public static String grouplabel(String entry) {
	String p = itempat(entry);
	if(p.startsWith(RecipeGroups.PREFIX))
	    return(RecipeGroups.label(p.substring(RecipeGroups.PREFIX.length())));
	if(p.startsWith(PILEGROUP)) {
	    String k = p.substring(PILEGROUP.length());
	    return("Any " + (k.startsWith("stockpile-") ? k.substring("stockpile-".length()) : k));
	}
	if(iswordgroup(p))
	    return("Any " + wordgroup(p)[1]);
	if(ItemKind.any(p))
	    return("Any " + Inv.shortname(p));
	if(!p.endsWith("-"))
	    return(null);
	String b = ItemKind.base(p);
	if((b != null) && (p.length() > b.length() + 1))	/* "Any horse meat" */
	    return("Any " + p.substring(b.length() + 1, p.length() - 1).replace('-', ' ') + " " + Inv.shortname(b));
	String sh = p.substring(p.lastIndexOf('/') + 1);
	sh = sh.substring(0, sh.length() - 1);
	/* A group with a plainer word (Any wblock -> Any block). */
	for(String n : GameFacts.list("group.names")) {
	    int e = n.indexOf('=');
	    if((e > 0) && n.substring(0, e).trim().equalsIgnoreCase(sh))
		return("Any " + n.substring(e + 1).trim());
	}
	return("Any " + sh);
    }

    /* Groups whose entry isn't the start of the item's name: "|from" has the whole name. */
    private static boolean wholefrom(String g) {
	return(g.startsWith(PILEGROUP) || iswordgroup(g));
    }

    /* The item a group entry was made from (its pattern), or null. */
    public static String groupfrom(String entry) {
	if(!isgroup(entry))
	    return(null);
	for(String o : opts(entry)) {
	    if(o.startsWith("from") && (o.length() > 4))
		return(wholefrom(itempat(entry)) ? o.substring(4) : (itempat(entry) + o.substring(4)));
	}
	return(null);
    }

    /* An item entry turned into its group, or a group back into its item (options kept); null if neither can be done. */
    public static String togglegroup(String entry) {
	List<String> o = opts(entry);
	if(isgroup(entry)) {
	    String from = groupfrom(entry);
	    if(from == null)
		return(null);
	    o.removeIf(s -> s.startsWith("from"));
	    return(join(from, o));
	}
	String p = itempat(entry), g = groupof(p);
	if(g == null)
	    return(null);
	o.removeIf(s -> s.startsWith("from"));
	o.add("from" + (wholefrom(g) ? p : p.substring(g.length())));
	return(join(g, o));
    }

    /* Item names (resource paths) seen so far that a pattern takes, from the item catalog. */
    private static final Map<String, List<String>> memcache = new HashMap<>();
    private static long memtime = 0;

    public static List<String> members(String pat) {
	synchronized(memcache) {
	    if(System.currentTimeMillis() - memtime > 10000) {
		memcache.clear();
		memtime = System.currentTimeMillis();
	    }
	    List<String> c = memcache.get(pat);
	    if(c == null)
		memcache.put(pat, c = members0(pat));
	    return(c);
	}
    }

    private static List<String> members0(String pat) {
	List<String> ret = new ArrayList<>();
	try {
	    for(Map.Entry<String, Map<String, Object>> e : Ledger.items().entrySet()) {
		if(matchpat(pat, e.getKey())) {
		    Object n = e.getValue().get("name");
		    ret.add((n instanceof String) ? (String)n : e.getKey().substring(e.getKey().lastIndexOf('/') + 1));
		}
	    }
	} catch(RuntimeException e) {
	}
	return(ret);
    }

    /* A resource to show for an entry: the item itself, or for a group the item it came from or one seen in it. */
    public static String iconres(String entry) {
	if(!isgroup(entry))
	    return(itempat(entry));
	String from = groupfrom(entry);
	if(from != null)
	    return(from);
	String p = itempat(entry);
	/* A recipe group has an icon of its own (gfx/invobjs/string). */
	if(p.startsWith(RecipeGroups.PREFIX))
	    return(p.substring(RecipeGroups.PREFIX.length()));
	try {
	    for(String k : Ledger.items().keySet()) {
		if(matchpat(p, k))
		    return(k);
	    }
	} catch(RuntimeException e) {
	}
	if(iswordgroup(p))
	    return("gfx/invobjs/" + wordgroup(p)[2]);
	return(null);
    }

    /* Does the entry take quality q? Unknown quality (q < 0) is always taken. */
    public static boolean inrange(String entry, double q) {
	if(q < 0)
	    return(true);
	double lo = qmin(entry), hi = qmax(entry);
	return((Double.isNaN(lo) || (q >= lo)) && (Double.isNaN(hi) || (q <= hi)));
    }

    public static class Area {
	public final int id;
	public String name;
	public Loc ul;
	public Coord sz;
	public Color color;
	public final List<String> specs = new ArrayList<>();
	public final List<String> put = new ArrayList<>();
	public final List<String> take = new ArrayList<>();
	public boolean hidden = false;
	/* Folder this area is filed under in the areas window; "" for none. */
	public String folder = "";
	/* Painted tiles (row-major over ul/sz), or null for the whole rectangle. */
	public boolean[] mask = null;
	/* A floor of a house Storage area: that area's number (0: an ordinary area), and which floor (0 ground, -1 the cellar). */
	public int parent = 0, floor = 0;

	Area(int id, String name, Loc ul, Coord sz, Color color) {
	    this.id = id; this.name = name; this.ul = ul; this.sz = sz; this.color = color;
	}

	/* Current tile area, or null if not in the current map segment. */
	public haven.Area tiles(Locator lc) {
	    Coord2d c = lc.resolve(ul);
	    if(c == null)
		return(null);
	    return(ShapedArea.of(haven.Area.sized(c.add(MCache.tilesz.div(2)).floor(MCache.tilesz), sz), mask));
	}

	public void setspecs(List<String> to) {
	    List<String> n = new ArrayList<>(to);
	    specs.clear();
	    specs.addAll(n);
	}

	/* Painted tile by tile (not a plain rectangle)? */
	public boolean shaped() {
	    return((mask != null) && (mask.length == sz.x * sz.y));
	}

	/* Number of tiles in the area (painted ones for a painted area). */
	public int ntiles() {
	    if(!shaped())
		return(sz.x * sz.y);
	    int n = 0;
	    for(boolean b : mask)
		if(b) n++;
	    return(n);
	}

	public Loc center() {
	    return(new Loc(ul.grid, ul.off.add(Coord2d.of(sz).mul(MCache.tilesz).div(2))));
	}

	/* Has role spec, for sub if given ("crop", "Carrot"); case-insensitive. */
	public boolean has(String spec, String sub) {
	    for(String s : specs) {
		int c = s.indexOf(':');
		String sn = (c < 0) ? s : s.substring(0, c);
		String ss = (c < 0) ? null : s.substring(c + 1);
		if(!sn.equalsIgnoreCase(spec))
		    continue;
		if((sub == null) || ((ss != null) && ss.equalsIgnoreCase(sub)))
		    return(true);
	    }
	    return(false);
	}

	/* The entry in list matching item, or null. */
	static String entryfor(List<String> list, String item) {
	    for(String e : list) {
		String p = itempat(e);
		if(matchpat(p, item))
		    return(e);
	    }
	    return(null);
	}

	static boolean matches(List<String> list, String item) {
	    return(entryfor(list, item) != null);
	}

	public boolean puts(String item) {return(matches(put, item));}
	/* The Put entry that takes item, or null. */
	public String putentry(String item) {return(entryfor(put, item));}
	public boolean takes(String item) {return(matches(take, item));}

	/* Is item itself on the Take list (an entry that isn't an Any group)? Only such areas are searched for one kind (owner). */
	public boolean takesexact(String item) {
	    for(String e : take) {
		if(!isgroup(e) && matchpat(itempat(e), item))
		    return(true);
	    }
	    return(false);
	}

	/* Is a copy of item at quality q stored here (listed under Put, its range takes q)? */
	public boolean putsq(String item, double q) {
	    String e = entryfor(put, item);
	    return((e != null) && inrange(e, q));
	}

	/* The priority of item's Put entry here (0 if none). */
	public int putpri(String item) {
	    String e = entryfor(put, item);
	    return((e == null) ? 0 : pri(e));
	}

	/* CONTAINER or STOCKPILE for item brought here; null if it doesn't go here. */
	public String putmode(String item) {
	    String e = entryfor(put, item);
	    return((e == null) ? null : storemode(e));
	}

	/* CONTAINER or STOCKPILE (also stockpiles) for item fetched here; null if it isn't fetched here. */
	public String takemode(String item) {
	    String e = entryfor(take, item);
	    return((e == null) ? null : storemode(e));
	}

	private static String pretty(List<String> l) {
	    List<String> out = new ArrayList<>();
	    for(String e : l) {
		String p = itempat(e);
		out.add(p.substring(p.lastIndexOf('/') + 1) + (STOCKPILE.equals(storemode(e)) ? " (stockpile)" : ""));
	    }
	    return(String.join(", ", out));
	}

	public String describe() {
	    StringBuilder b = new StringBuilder(String.format("%s %dx%d", name, sz.x, sz.y));
	    if(!specs.isEmpty()) b.append(" [").append(String.join(", ", specs)).append("]");
	    if(!put.isEmpty()) b.append(" put: ").append(pretty(put));
	    if(!take.isEmpty()) b.append(" take: ").append(pretty(take));
	    return(b.toString());
	}
    }

    private static final String FILE = "areas.txt";
    public static final Color[] PALETTE = {
	new Color(230, 200, 60), new Color(80, 200, 90), new Color(70, 150, 230), new Color(220, 90, 70),
	new Color(170, 100, 220), new Color(60, 200, 200), new Color(230, 140, 40), new Color(200, 200, 200),
    };

    private final Map<Integer, Area> areas = new LinkedHashMap<>();
    /* Folder names in display order, including empty folders. Saved as
     * "#folder<TAB>name" lines, which older versions skip. */
    private final List<String> folders = new ArrayList<>();
    private int nextid = 1;
    private int version = 0;

    public Areas(String chrid) {
	read();
	migrate(chrid);
	readfloors();
	floorssaved = floorstext();
    }

    /* Time the file was last read or written here. */
    private long filetime = 0;

    private long mtime() {
	try {
	    java.nio.file.Path p = Store.dir().resolve(FILE);
	    return(Files.exists(p) ? Files.getLastModifiedTime(p).toMillis() : 0);
	} catch(java.io.IOException e) {
	    return(0);
	}
    }

    /*
     * Reloads the file if it changed on disk (the Scheduler edits it too).
     * Area objects are updated in place.
     */
    public synchronized void refresh() {
	if(mtime() <= filetime)
	    return;
	Map<Integer, Area> old = new LinkedHashMap<>(areas);
	areas.clear();
	folders.clear();
	read();
	for(Map.Entry<Integer, Area> e : new ArrayList<>(areas.entrySet())) {
	    Area o = old.get(e.getKey());
	    if(o == null)
		continue;
	    Area n = e.getValue();
	    o.name = n.name; o.ul = n.ul; o.sz = n.sz; o.color = n.color; o.hidden = n.hidden; o.folder = n.folder; o.mask = n.mask;
	    o.specs.clear(); o.specs.addAll(n.specs);
	    o.put.clear(); o.put.addAll(n.put);
	    o.take.clear(); o.take.addAll(n.take);
	    areas.put(o.id, o);
	}
	version++;
	floorsver = -1;
    }

    private void read() {
	filetime = mtime();
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t", -1);
	    if(p[0].equals("#folder")) {
		if((p.length > 1) && !p[1].trim().isEmpty() && !folders.contains(p[1].trim()))
		    folders.add(p[1].trim());
		continue;
	    }
	    try {
		Area a = new Area(Integer.parseInt(p[0]), p[1], Loc.decode(p[2]),
				  Coord.of(Integer.parseInt(p[3]), Integer.parseInt(p[4])),
				  new Color((int)Long.parseLong(p[5], 16), true));
		list(a.specs, p[6]);
		list(a.put, p[7]);
		list(a.take, p[8]);
		a.hidden = p[9].equals("1");
		if(p.length > 10)
		    a.folder = p[10].trim();
		if(p.length > 11)
		    a.mask = ShapedArea.decode(p[11], a.sz.x * a.sz.y);
		if(!a.folder.isEmpty() && !folders.contains(a.folder))
		    folders.add(a.folder);
		areas.put(a.id, a);
		nextid = Math.max(nextid, a.id + 1);
	    } catch(RuntimeException e) {
	    }
	}
    }

    private static void list(List<String> dst, String s) {
	for(String x : s.split(";")) {
	    if(!x.trim().isEmpty())
		dst.add(x.trim());
	}
    }

    /* Imports zones saved by the earlier version of this client. */
    private void migrate(String chrid) {
	String old = "zones-" + Store.safe(chrid) + ".txt";
	if(!Files.exists(Store.dir().resolve(old)))
	    return;
	for(String ln : Store.read(old)) {
	    String[] p = ln.split(" ");
	    try {
		if(byname(p[0]) == null)
		    add(p[0], Loc.decode(p[1]), Coord.of(Integer.parseInt(p[2]), Integer.parseInt(p[3])));
	    } catch(RuntimeException e) {
	    }
	}
	try {
	    Files.move(Store.dir().resolve(old), Store.dir().resolve(old + ".imported"), StandardCopyOption.REPLACE_EXISTING);
	} catch(java.io.IOException e) {
	}
    }

    public synchronized void save() {
	for(Area a : areas.values()) {
	    tidygroups(a.put);
	    tidygroups(a.take);
	}
	List<String> out = new ArrayList<>();
	for(String f : folders)
	    out.add("#folder\t" + f);
	for(Area a : areas.values()) {
	    out.add(String.join("\t", String.valueOf(a.id), a.name.replace('\t', ' '), a.ul.encode(),
				String.valueOf(a.sz.x), String.valueOf(a.sz.y),
				Integer.toHexString(a.color.getRGB()),
				String.join(";", a.specs), String.join(";", a.put), String.join(";", a.take),
				a.hidden ? "1" : "0", a.folder.replace('\t', ' '), a.shaped() ? ShapedArea.encode(a.mask) : ""));
	}
	Store.write(FILE, out);
	filetime = mtime();
	version++;
	/* A house area removed, or no longer a house, loses its floors; a floor's arrival waypoint is kept with it. */
	syncfloors();
	savefloors();
    }

    /* A list holding a group never also holds the group's own items: those lines are removed. True if any was. */
    public static boolean tidygroups(List<String> list) {
	List<String> groups = new ArrayList<>();
	for(String e : list) {
	    if(isgroup(e))
		groups.add(itempat(e));
	}
	if(groups.isEmpty())
	    return(false);
	return(list.removeIf(e -> {
		    if(isgroup(e) || !itempat(e).contains("/"))
			return(false);
		    for(String g : groups) {
			if(matchpat(g, itempat(e)))
			    return(true);
		    }
		    return(false);
		}));
    }

    /* Tidies every area's lists after a group member was learned; saves if one changed. */
    public synchronized void tidyall() {
	boolean ch = false;
	for(Area a : areas.values())
	    ch |= tidygroups(a.put) | tidygroups(a.take);
	if(ch)
	    save();
    }

    /* Folders */

    public synchronized List<String> folders() {return(new ArrayList<>(folders));}

    /* Adds a folder with a free name based on name; returns the name used. */
    public synchronized String newfolder(String name) {
	String n = name;
	for(int i = 2; folders.contains(n); i++)
	    n = name + " " + i;
	folders.add(n);
	save();
	return(n);
    }

    /* Renames a folder and moves its areas along; false if the new name is taken or empty. */
    public synchronized boolean renamefolder(String from, String to) {
	to = to.trim().replace('\t', ' ');
	int i = folders.indexOf(from);
	if((i < 0) || to.isEmpty() || (!to.equals(from) && folders.contains(to)))
	    return(false);
	folders.set(i, to);
	for(Area a : areas.values()) {
	    if(a.folder.equals(from))
		a.folder = to;
	}
	save();
	return(true);
    }

    /* Removes a folder; its areas are kept and move out of it. */
    public synchronized void removefolder(String name) {
	folders.remove(name);
	for(Area a : areas.values()) {
	    if(a.folder.equals(name))
		a.folder = "";
	}
	save();
    }

    /* Files an area under folder ("" for none), creating the folder if needed. */
    public synchronized void setfolder(Area a, String folder) {
	folder = folder.trim().replace('\t', ' ');
	if(!folder.isEmpty() && !folders.contains(folder))
	    folders.add(folder);
	a.folder = folder;
	save();
    }

    /* Moves a folder one place up (-1) or down (1) in the list. */
    public synchronized void movefolder(String name, int dir) {
	int i = folders.indexOf(name), j = i + dir;
	if((i < 0) || (j < 0) || (j >= folders.size()))
	    return;
	Collections.swap(folders, i, j);
	save();
    }

    /* A name not used by any area, based on base ("Area" -> "Area 3"). */
    public synchronized String freename(String base) {
	for(int i = 1; ; i++) {
	    String n = base + " " + i;
	    if(byname(n) == null)
		return(n);
	}
    }

    /* Bumped on every change, so displays know to refresh. */
    public synchronized int version() {return(version);}

    public synchronized List<Area> all() {
	List<Area> ret = new ArrayList<>(areas.values());
	if(working())
	    ret = worklist(ret);
	java.util.function.Predicate<Area> sc = scope;
	if((sc != null) && (Thread.currentThread() == scopet))
	    ret.removeIf(x -> !sc.test(x));
	return(ret);
    }

    /* A job kept to its networks sees only their areas, on its own thread only (windows see every area). */
    private volatile java.util.function.Predicate<Area> scope = null;
    private volatile Thread scopet = null;

    public void scope(java.util.function.Predicate<Area> sc) {
	scope = sc;
	scopet = (sc == null) ? null : Thread.currentThread();
    }

    public java.util.function.Predicate<Area> scope() {return(scope);}

    /* Every area, whatever network the job keeps to (finding a thingwall to leave by). */
    public synchronized List<Area> allunscoped() {return(new ArrayList<>(areas.values()));}
    public synchronized Area get(int id) {
	if(id < 0) {
	    for(List<Area> l : floors.values()) {
		for(Area f : l) {
		    if(f.id == id) {
			syncfloors();
			return(f);
		    }
		}
	    }
	    return(null);
	}
	return(areas.get(id));
    }

    /*
     * House Storage areas (KHOUSE). The area itself lies outside, around the house; what bots work in is its
     * floors: one rectangle per floor inside the house, found by walking through it once (HouseStore.learn)
     * and kept in housefloors.txt on this computer. A job's own thread sees each floor in place of the house
     * area, as a containers Storage area with the house area's Put and Take lists, so storing and taking need
     * to know nothing about houses; windows and editors see only the house area. A floor's number is negative
     * and made from its house area's.
     */
    private static final String FLOORFILE = "housefloors.txt";
    private final Map<Integer, List<Area>> floors = new LinkedHashMap<>();
    private int floorsver = -1;

    /* Is this a job's own thread (BotManager names them "Bot: ...")? */
    public static boolean working() {
	return(Thread.currentThread().getName().startsWith("Bot: "));
    }

    public static boolean ishouse(Area a) {
	return((a.parent == 0) && KHOUSE.equals(storagekind(a)));
    }

    private static int floorid(Area house, int floor) {
	return(-((house.id * 10) + (floor + 2)));
    }

    public static String floorname(int f) {
	return((f < 0) ? "cellar" : (f == 0) ? "ground floor" : ("floor " + (f + 1)));
    }

    /* The areas a job sees: each house area gives way to its floors (none when it hasn't been walked through yet). */
    private List<Area> worklist(List<Area> in) {
	syncfloors();
	List<Area> ret = new ArrayList<>();
	for(Area a : in) {
	    if(!ishouse(a))
		ret.add(a);
	    else
		ret.addAll(floors.getOrDefault(a.id, Collections.emptyList()));
	}
	return(ret);
    }

    /* Every house Storage area a job may work in (its networks' only, like all()). */
    public synchronized List<Area> houses() {
	List<Area> ret = new ArrayList<>();
	java.util.function.Predicate<Area> sc = scope;
	boolean scoped = (sc != null) && (Thread.currentThread() == scopet);
	for(Area a : areas.values()) {
	    if(ishouse(a) && (!scoped || sc.test(a)))
		ret.add(a);
	}
	return(ret);
    }

    /* A house area's floors, ground floor first, then up, the cellar last; empty until it has been walked through. */
    public synchronized List<Area> floors(Area house) {
	syncfloors();
	return(new ArrayList<>(floors.getOrDefault(house.id, Collections.emptyList())));
    }

    /* The house area a floor belongs to, or null. */
    public synchronized Area house(Area floor) {
	return((floor.parent == 0) ? null : areas.get(floor.parent));
    }

    /* Sets a house area's floors as just found: floor numbers with each one's corner and size. Their arrival waypoints are kept. */
    public synchronized void setfloors(Area house, List<Integer> nums, List<Loc> uls, List<Coord> szs) {
	List<Area> old = floors.getOrDefault(house.id, Collections.emptyList()), now = new ArrayList<>();
	for(int i = 0; i < nums.size(); i++) {
	    Area f = null;
	    for(Area o : old) {
		if(o.floor == nums.get(i))
		    f = o;
	    }
	    if(f == null) {
		f = new Area(floorid(house, nums.get(i)), house.name, uls.get(i), szs.get(i), house.color);
		f.parent = house.id;
		f.floor = nums.get(i);
	    } else {
		f.ul = uls.get(i);
		f.sz = szs.get(i);
	    }
	    now.add(f);
	}
	now.sort(Comparator.comparingInt(f -> (f.floor < 0) ? 100 : f.floor));
	floors.put(house.id, now);
	floorsver = -1;
	save();
    }

    /* Forgets a house area's floors: the next job that needs them walks through the house again. */
    public synchronized void clearfloors(Area house) {
	if(floors.remove(house.id) != null)
	    save();
    }

    /* Floors follow their house area: its name, colour, folder and lists (shares and limits are the whole house's, not a floor's). */
    private void syncfloors() {
	if(floorsver == version)
	    return;
	floorsver = version;
	for(Iterator<Map.Entry<Integer, List<Area>>> it = floors.entrySet().iterator(); it.hasNext();) {
	    Map.Entry<Integer, List<Area>> en = it.next();
	    Area h = areas.get(en.getKey());
	    if((h == null) || !ishouse(h)) {
		it.remove();
		continue;
	    }
	    for(Area f : en.getValue()) {
		f.name = h.name + " (" + floorname(f.floor) + ")";
		f.color = h.color;
		f.folder = h.folder;
		f.hidden = true;
		List<String> sp = new ArrayList<>();
		sp.add(STORAGE + ":" + KCONTAINERS);
		for(String x : h.specs) {
		    int c = x.indexOf(':');
		    String n = (c < 0) ? x : x.substring(0, c);
		    if(!n.equalsIgnoreCase(STORAGE) && !n.equalsIgnoreCase(STOREFILL) && !Arrival.isspec(x) && !OpenSide.isspec(x))
			sp.add(x);
		}
		for(String x : f.specs) {
		    if(Arrival.isspec(x))
			sp.add(x);
		}
		f.specs.clear();
		f.specs.addAll(sp);
		f.put.clear();
		for(String e : h.put)
		    f.put.add(withlimit(withshare(e, 0), 0));
		f.take.clear();
		f.take.addAll(h.take);
	    }
	}
    }

    private void readfloors() {
	floors.clear();
	for(String ln : Store.read(FLOORFILE)) {
	    String[] p = ln.split("\t", -1);
	    try {
		Area h = areas.get(Integer.parseInt(p[0]));
		if(h == null)
		    continue;
		int fl = Integer.parseInt(p[1]);
		Area f = new Area(floorid(h, fl), h.name, Loc.decode(p[2]), Coord.of(Integer.parseInt(p[3]), Integer.parseInt(p[4])), h.color);
		f.parent = h.id;
		f.floor = fl;
		if(p.length > 5)
		    list(f.specs, p[5]);
		floors.computeIfAbsent(h.id, k -> new ArrayList<>()).add(f);
	    } catch(RuntimeException e) {
	    }
	}
	floorsver = -1;
    }

    private String floorstext() {
	StringBuilder sb = new StringBuilder();
	for(List<Area> l : floors.values()) {
	    for(Area f : l) {
		List<String> arr = new ArrayList<>();
		for(String x : f.specs) {
		    if(Arrival.isspec(x))
			arr.add(x);
		}
		sb.append(String.join("\t", String.valueOf(f.parent), String.valueOf(f.floor), f.ul.encode(), String.valueOf(f.sz.x), String.valueOf(f.sz.y), String.join(";", arr))).append('\n');
	    }
	}
	return(sb.toString());
    }
    private String floorssaved = "";

    private void savefloors() {
	String t = floorstext();
	if(t.equals(floorssaved))
	    return;
	floorssaved = t;
	Store.write(FLOORFILE, t.isEmpty() ? new ArrayList<>() : Arrays.asList(t.split("\n")));
    }

    public synchronized Area byname(String name) {
	for(Area a : areas.values()) {
	    if(a.name.equalsIgnoreCase(name))
		return(a);
	}
	return(null);
    }

    private Area add(String name, Loc ul, Coord sz) {
	/* A number unlikely to be taken on another computer too (shared setup merges areas by number). */
	int id = nextid + new Random().nextInt(10000);
	nextid = id + 1;
	Area a = new Area(id, name, ul, sz, PALETTE[areas.size() % PALETTE.length]);
	areas.put(a.id, a);
	save();
	return(a);
    }

    /* Creates an area from a tile rectangle. Throws Loading if the map there isn't loaded. */
    public synchronized Area create(Locator lc, String name, haven.Area tiles) {
	return(add(name, lc.loc(Coord2d.of(tiles.ul).mul(MCache.tilesz)), tiles.sz()));
    }

    /* Moves/resizes an existing area to a new tile rectangle. */
    public synchronized void redraw(Locator lc, Area a, haven.Area tiles) {
	a.ul = lc.loc(Coord2d.of(tiles.ul).mul(MCache.tilesz));
	a.sz = tiles.sz();
	a.mask = null;
	save();
    }

    /*
     * Adds (on) or removes painted tiles. The bounding rectangle grows to
     * take new tiles and shrinks to the painted ones; a mask that covers its
     * whole rectangle is dropped (plain rectangle again). Returns false if
     * the area isn't on the loaded map or would be left with no tiles.
     */
    public synchronized boolean paint(Locator lc, Area a, Collection<Coord> tiles, boolean on) {
	haven.Area cur = a.tiles(lc);
	if(cur == null)
	    return(false);
	Set<Coord> set = new HashSet<>();
	for(Coord c : cur)
	    set.add(c);
	if(on)
	    set.addAll(tiles);
	else
	    set.removeAll(tiles);
	if(set.isEmpty())
	    return(false);
	int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE;
	for(Coord c : set) {
	    x1 = Math.min(x1, c.x); y1 = Math.min(y1, c.y);
	    x2 = Math.max(x2, c.x); y2 = Math.max(y2, c.y);
	}
	haven.Area r = haven.Area.corn(Coord.of(x1, y1), Coord.of(x2 + 1, y2 + 1));
	boolean[] m = new boolean[r.rsz()];
	boolean full = true;
	for(Coord c : r) {
	    m[r.ri(c)] = set.contains(c);
	    full &= m[r.ri(c)];
	}
	a.ul = lc.loc(Coord2d.of(r.ul).mul(MCache.tilesz));
	a.sz = r.sz();
	a.mask = full ? null : m;
	save();
	return(true);
    }

    public synchronized void remove(Area a) {
	areas.remove(a.id);
	save();
    }

    /* Sets an area's name, roles and item lists. */
    public synchronized void edit(Area a, String name, List<String> specs, List<String> put, List<String> take) {
	if(!name.trim().isEmpty())
	    a.name = name.trim();
	List<String> np = new ArrayList<>(put), nt = new ArrayList<>(take);
	a.setspecs(specs);
	a.put.clear(); a.put.addAll(np);
	a.take.clear(); a.take.addAll(nt);
	save();
    }

    /* Lookup */

    public Area nearest(Locator lc, List<Area> cands) {
	if(cands.isEmpty())
	    return(null);
	Loc here;
	try {
	    here = lc.here();
	} catch(Loading l) {
	    return(cands.get(0));
	}
	Area best = cands.get(0);
	double bd = Double.MAX_VALUE;
	for(Area a : cands) {
	    double d = lc.dist(here, a.center());
	    if(d < bd) {bd = d; best = a;}
	}
	return(best);
    }

    /* Nearest area with a role, e.g. spec(lc, "crop", "Carrot"); null if none. */
    public Area spec(Locator lc, String spec, String sub) {
	List<Area> c = new ArrayList<>();
	for(Area a : all()) {
	    if(a.has(spec, sub))
		c.add(a);
	}
	return(nearest(lc, c));
    }

    /* Nearest area that items named item should be taken to; null if none. */
    public Area putfor(Locator lc, String item) {
	List<Area> c = new ArrayList<>();
	for(Area a : all()) {
	    /* Excess quality seed areas are filled only from the quality chests. */
	    if(a.puts(item) && !a.has(EXCESS, null) && !a.has(QSEEDS, null))
		c.add(a);
	}
	return(nearest(lc, c));
    }

    /* Areas storing item at quality q: highest priority first, then nearest. */
    public List<Area> putareas(Locator lc, String item, double q) {
	List<Area> c = new ArrayList<>();
	for(Area a : all()) {
	    /* A liftable objects or liquids Storage area never takes items. */
	    if(a.putsq(item, q) && !a.has(EXCESS, null) && !a.has(QSEEDS, null) && !KLIFT.equals(storagekind(a)) && !KLIQ.equals(storagekind(a)))
		c.add(a);
	}
	List<Area> ret = new ArrayList<>();
	while(!c.isEmpty()) {
	    /* Storage areas only once no other area takes it
	     * (the bulk areas fill first; the inventory bot moves what is above
	     * their keep amounts into Storage). */
	    List<Area> pool = new ArrayList<>();
	    for(Area a : c) {
		if(!a.has(STORAGE, null))
		    pool.add(a);
	    }
	    if(pool.isEmpty())
		pool = c;
	    int best = Integer.MIN_VALUE;
	    for(Area a : pool)
		best = Math.max(best, a.putpri(item));
	    List<Area> top = new ArrayList<>();
	    for(Area a : pool) {
		if(a.putpri(item) == best)
		    top.add(a);
	    }
	    Area n = nearest(lc, top);
	    ret.add(n);
	    c.remove(n);
	}
	return(ret);
    }

    /* Storage areas taking item at quality q: highest priority first, then nearest. */
    public List<Area> storageareas(Locator lc, String item, double q) {
	List<Area> ret = new ArrayList<>();
	for(Area a : putareas(lc, item, q)) {
	    if(a.has(STORAGE, null))
		ret.add(a);
	}
	return(ret);
    }

    /* Quality seed areas. Bulk bots skip them. */
    public static final String QSEEDS = "qseeds";
    /* Bulk seed/produce storage, searched for replanting. */
    public static final String BULKSEED = "bulkseed";

    /* Role of areas holding excess quality seeds/produce for the bulk fields. */
    public static final String EXCESS = "excess";

    /* Excess areas for item (role excess, item in both Put and Take), nearest first. */
    public List<Area> excessfor(Locator lc, String item) {
	List<Area> c = new ArrayList<>();
	for(Area a : all()) {
	    if(a.has(EXCESS, null) && a.puts(item) && a.takes(item))
		c.add(a);
	}
	List<Area> ret = new ArrayList<>();
	while(!c.isEmpty()) {
	    Area n = nearest(lc, c);
	    ret.add(n);
	    c.remove(n);
	}
	return(ret);
    }

    /* Nearest area items named item can be fetched from; null if none. */
    public Area takefrom(Locator lc, String item) {
	List<Area> c = new ArrayList<>();
	for(Area a : all()) {
	    if(a.takes(item) && !a.has(QSEEDS, null) && !a.has(EXCESS, null))
		c.add(a);
	}
	return(nearest(lc, c));
    }
}
