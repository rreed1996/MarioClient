package haven.bot;

import java.util.*;
import java.util.function.Consumer;

/*
 * Bot bar contents and layout, in botbar.txt:
 *   cat<TAB>id<TAB>title<TAB>icon
 *   bot<TAB>id<TAB>category id            ("" = not on the bar)
 *   custom<TAB>id<TAB>category id<TAB>title<TAB>icon<TAB>job
 * A job with words in capitals (AREA, ITEM, PLACE, N) opens the Run box.
 */
public class BotCatalog {
    private static final String FILE = "botbar.txt";

    public static class Cat {
	public final String id;
	public String title, icon;
	Cat(String id, String title, String icon) {this.id = id; this.title = title; this.icon = icon;}
    }

    public static class Entry {
	public final String id, desc, job, defcat;
	public final Consumer<BotManager> open;
	public final boolean custom;
	public String cat, title, icon;

	Entry(String id, String cat, String title, String desc, String icon, String job, Consumer<BotManager> open, boolean custom) {
	    this.id = id; this.defcat = cat; this.cat = cat; this.title = title; this.desc = desc;
	    this.icon = icon; this.job = job; this.open = open; this.custom = custom;
	}

	/* Does the job need details filled in before it can run? */
	public boolean asks() {
	    return((job != null) && asks(job));
	}

	public static boolean asks(String job) {
	    return(job.matches(".*\\b(AREA|ITEM|PLACE|N)\\b.*"));
	}
    }

    /* Icons that can be given to a category or custom button. */
    public static final String[] ICONS = {
	"cat-storage", "cat-farming", "cat-travel", "cat-tools",
	"bot-areas", "bot-blocks", "bot-boards", "bot-branches", "bot-build", "bot-calibrate", "bot-cattle", "bot-cattleadd",
	"bot-cattlecull", "bot-cattlemilk", "bot-cellar", "bot-clay", "bot-clear", "bot-construct", "bot-conttest", "bot-cookbook",
	"bot-cupboards", "bot-deposit", "bot-depositq", "bot-farmall", "bot-farmq", "bot-feed", "bot-fetch", "bot-footprint",
	"bot-forage", "bot-gamecheck", "bot-goat", "bot-goatadd", "bot-goatcull", "bot-goatmilk", "bot-goatshear", "bot-goto",
	"bot-harvest", "bot-honey", "bot-horse", "bot-horseadd", "bot-horsecull", "bot-landscape", "bot-liftdump", "bot-lighting",
	"bot-liquids", "bot-log", "bot-manage", "bot-market", "bot-mill", "bot-organize", "bot-pathtest", "bot-pave",
	"bot-pickitems", "bot-pig", "bot-pigadd", "bot-pigcull", "bot-piletest", "bot-plants", "bot-plow", "bot-pots",
	"bot-poultry", "bot-recipes", "bot-record", "bot-scenario", "bot-selftest", "bot-sheep", "bot-sheepadd", "bot-sheepcull",
	"bot-sheepmilk", "bot-sheepshear", "bot-sortq", "bot-stone", "bot-store", "bot-swill", "bot-tidy", "bot-trees",
	"bot-trellisq", "bot-walktest",
    };

    private static final List<Cat> DEFCATS = Arrays.asList(
	new Cat("storage", "Storage", "cat-storage"),
	new Cat("farming", "Farming", "cat-farming"),
	new Cat("travel", "Travel", "cat-travel"),
	new Cat("tools", "Tools", "cat-tools"));

    private static List<Entry> builtins() {
	return(new ArrayList<>(Arrays.asList(
	    new Entry("deposit", "storage", "Empty inventory", "Puts everything in the inventory into the areas set up for it: containers first, then stockpiles where allowed, overflow and dumping zones. Bulk: fast, whole kinds at once.",
		      "bot-deposit", "deposit mode=bulk", null, false),
	    new Entry("depositq", "storage", "Empty inventory (quality)", "Like Empty inventory, but lowest quality first with exact counts, so the best stay with you. Never uses barrels.",
		      "bot-depositq", "deposit mode=quality", null, false),
	    new Entry("fetch", "storage", "Fetch items", "Takes an item from the nearest area that lists it under Take: barrels, then containers, then stockpiles.",
		      "bot-fetch", "fetch item=ITEM count=N", null, false),
	    new Entry("store", "storage", "Store in area", "Moves inventory items into the containers of one area.",
		      "bot-store", "store storage=AREA", null, false),
	    new Entry("sortq", "storage", "Keep the best", "Keeps the N best of an item and stores the rest.",
		      "bot-sortq", "sortq item=ITEM keep=N storage=AREA", null, false),
	    new Entry("manage", "storage", "Manage inventory", "Raises the base's quality over time: what areas hold above their keep amounts goes to Storage areas (then swill, then the Dumping zone); Storage areas over their limits or Fill % lose their lowest quality to swill or the Dumping zone (barrels: the lowest emptied; stockpiles: piles over the most cleared); quality seed chests merged, brought down to half full (or their Fill %) and packed; troughs in Swill trough areas carried to the cisterns, emptied and put back. Replaces Surplus to swill. Right-click for a dry run.",
		      "bot-manage", "manage", null, false),
	    new Entry("tidy", "storage", "Tidy storage", "Walks every waypoint of a route network and finds a home for what is out of place. Containers first: items that don't belong in a Storage area's containers (not on its Put list, or outside its quality range), and everything in containers outside every area, go to the areas that take them. Then empty barrels standing outside every area are carried to a Storage area of the kind liftable objects that lists them. Nothing is ever dumped: what has no home, or no room, stays where it is. Right-click for its settings (the network) or a dry run.",
		      "bot-tidy", "tidy", null, false),
	    new Entry("liquids", "storage", "Fill liquid storage", "Fills the empty barrels of the Storage areas of the kind \"liquids\" (their \"Holds\" setting names the one content). Water barrels are filled at the well of the nearest Water source area. Milk: each empty barrel is lifted, carried to a Milk source cistern whose window names exactly that milk, filled there and set down where it stood. A barrel holding anything is never topped up, a cistern with less than a whole barrel is passed over, and kinds are never mixed: every filled barrel is read afterwards and the job stops if one holds something else.",
		      "bot-liquids", "liquids", null, false),
	    new Entry("mill", "farming", "Flour mill", "Keeps the granary's flour at the amounts you set. Areas: one with the Flour mill role round the milling machine and one empty barrel; one with the Granary role round the granary, with the barrels of each flour to hold (20 in all); and a barrels Storage area per grain with \"Feeds the mill\" ticked, where surplus wheat, barley or millet seed queues up. Each run: a mill still grinding is left alone; finished flour is carried to the granary by barrel and put into the slot naming that flour (else the first empty one); then, with the mill empty, just the seed the flour furthest below its amount is missing goes in, 50 seeds at a time, rounded down. A different grain never goes in while the mill holds anything. Schedule it once a day: it asks for its own follow-up run when a load should be ground, until every flour is at its amount or the queues are empty.",
		      "bot-mill", "mill", null, false),
	    new Entry("pots", "farming", "Garden pots", "Brings a number of garden pots to your Garden areas. It first carries the finished pots that are in the kilns to the garden (one at a time, onto the grid set on the Garden area), counts the pots still firing, shapes what is missing at the potter's wheel (10 clay each), loads the kilns (4 each), fuels them and lights them with the Lighting area's torch. It never waits for a kiln: it asks for its own follow-up run when the firing is over, until every pot is in the garden. Areas: Kiln (the kilns), Potter (the wheel, with clay stockpiles in it or clay listed under Take elsewhere), Fuel (stockpiles of the fuel chosen in its settings), Lighting (a brazier and a torch post) and Garden (plant, gaps and offsets). Run it with no number and it makes as many pots as the Garden areas have free spots; or give it a number, or order pots from the Garden area's settings. With no free spot in a Garden area the finished pots stay in the kiln and you are told.",
		      "bot-pots", "pots", null, false),
	    new Entry("lighting", "farming", "Brazier refill", "Goes round every Lighting area and fills each brazier with coal until it takes no more (a brazier holds 8); what it doesn't take goes back to the coal pile. A brazier found out is lit again with a firebrand made from 2 branches. Coal comes from a coal stockpile in the Lighting area, else from areas listing Coal under Take. Made to be one step of a daily scenario.",
		      "bot-lighting", "lighting", null, false),
	    new Entry("honey", "farming", "Collect honey", "Takes the honey from your beehives into barrels. Set up: tick \"Beehives here\" in the settings of each field that has hives in or right beside it, and make a liquids Storage area whose Holds is Domestic Honey with barrels in it. Each run takes a barrel from that area (one already part full of honey first, then empty ones), carries it to those fields and right-clicks every hive that shows honey (5 l each). A full barrel goes back where it stood and the next one is fetched. Hives still filling are passed over, so it can run every day.",
		      "bot-honey", "honey", null, false),
	    new Entry("press", "farming", "Press grapes", "Makes grape juice. Set up: an area with the Wine press role round the press, with a free tile or two for a barrel; a liquids Storage area whose Holds is Grapejuice with barrels in it; and the Grape juice feed role on each Storage area the grapes may come from (Grapes under Take). Each run carries a barrel (one already part full of juice first, then empty ones) to the press and sets it down there, presses grapes 25 at a time, takes the seeds out, and after two loads (10 l) draws the juice off with the barrel. Only as many grapes are pressed as the barrel has room for. At 100 l the barrel goes back where it stood and the next one is fetched, until every barrel is full or the feed areas have no grapes. The seeds go to storage, swill or the ground.",
		      "bot-liquids", "press", null, false),
	    new Entry("vinegar", "farming", "Make vinegar", "Turns grape juice into vinegar in buckets. Set up: an area with the Vinegar fermentation role round the containers the buckets are kept in, with a free tile or two for a barrel; a liquids Storage area whose Holds is Vinegar with barrels in it; and the liquids Storage area whose Holds is Grapejuice. Each run opens the containers and reads every bucket. Buckets of vinegar are poured into a vinegar barrel carried over for it, and the empty buckets put back. Buckets of juice still aging are left alone and counted as vinegar on its way. Then, while the vinegar barrels have room for 10 l more than is on its way, a juice barrel is carried over and empty buckets are filled from it, 10 l each, and put back to age. Both hands are emptied into the belt first: a filled bucket is carried in a hand. Run it on a schedule, such as once a day.",
		      "bot-liquids", "vinegar", null, false),
	    new Entry("poultry", "farming", "Chickens and ducks", "Looks after the chickens and ducks in your coops. Set up once: in the Areas window give the area your coops stand in the Coop role, open its role settings, press \"Set coop types...\", pick Chickens or Ducks and Shift+click each coop as Egg laying (hens only), Breeding (hens and one male) or Growing. Each run stores the eggs of the Egg laying and Growing coops, leaves a Breeding coop's eggs to hatch and moves its chicks and ducklings to a Growing coop, then lets layers at least 1 quality better trade places with the worst hens of a Breeding coop, then judges the grown birds in the Growing coops: a better hen takes the place of the worst hen of a Breeding coop, the one pushed out that of the worst layer, a better male that of the Breeding coop's male. The birds left over are butchered and every part stored (or only killed; right-click for its settings). Chickens and ducks are never mixed. Feeding and watering stay with Feed swill.",
		      "bot-poultry", "poultry", null, false),
	    new Entry("trees", "farming", "Tree farm", "Tree farming in the areas with the Tree farm role (set the tree kind and the gaps on the area). Plants sprouted pots from the herbalist tables into the empty spots of the grid, then fills as many new pots as there are spots, pots, table room, soil, seeds and water for (4 soil, 1 l of water, the best seed) and puts them in the tables, then sets a planting run for when they sprout; pots whose sapling died are emptied. Water comes from barrels, or a barrel filled at a well; mulch also straight from compost bins in a Tree soil area. Fully grown trees: the seeds first, and nothing else until a tree has given one, then every option but Chop; a tree is felled once it has given a seed (a side with a clear landing line first, else the farm's felling side), and seeds of its kind are in the Quality seeds storage; the stump is removed with the shovel, blocks are stored and the logs stacked tightly in the Logs area. By the farm's Logs setting, with no room for the logs the tree waits, or its logs are sawn into boards and dropped. Needs an axe and a shovel on the belt, and a saw to saw logs up. Right-click for its settings.",
		      "bot-trees", "trees", null, false),
	    new Entry("boards", "storage", "Saw boards", "Saws a number of boards from the logs in a Logs area (any wood, or one kind) and stores them where boards go. Puts on a saw first if none is worn. Each trip saws what fits in the inventory, one less, then stores them. Right-click for its settings.",
		      "bot-boards", "boards count=N", null, false),
	    new Entry("blocks", "storage", "Chop blocks", "Chops a number of wooden blocks from the logs in a Logs area (any wood, or one kind) and stores them where blocks go. Puts on an axe first if none is worn. Each trip chops what fits in the inventory, one less, then stores them; a splinter or other extra is stored too, else dropped. Right-click for its settings.",
		      "bot-blocks", "blocks count=N", null, false),
	    new Entry("branches", "storage", "Split blocks into branches", "Makes a number of branches from wooden blocks. Takes blocks from the areas that list them under Take, then Put (any wood, or one kind, and then only from areas naming that wood), splits each in the inventory and stores the branches where branches go. Each trip takes only as many blocks as their branches have room for; blocks left over are put back. Right-click for its settings.",
		      "bot-branches", "branches count=N", null, false),
	    new Entry("build", "storage", "Build signs", "Builds building signs: the ones found before, then those seen at each area named under Areas to visit. Each material is fetched from storage as chosen in the Scheduler's Orders tab, Construction groups, in its shares, one bag at a time, and put in with Build from the inventory only. A sign with a material that has nothing chosen is skipped; one storage runs out for is left unfinished. Both go to #information, and so does a finished building. Right-click for its settings.",
		      "bot-build", "build", null, false),
	    new Entry("construct", "storage", "Build Construction areas", "Builds what the Construction areas plan. Give an area the Construction role and, in its role settings, choose a building from your build menu, the gaps between buildings east-west and north-south and the offsets from the area's east and south sides (in the game's placement units, 11 to a tile, decimals allowed), and the way they face; the map shows an outline and a facing arrow for every building planned. Only buildings wholly inside the area are planned. The job places each building's sign, furthest spots first, and builds it with materials fetched from storage as chosen in the Scheduler's Orders tab, Construction groups. Spots that already hold something are left; a sign already there is built. Material quality in the role settings chooses the lowest or highest quality material first, with an optional allowed range (in chests each item is checked; for stockpiles the Storage areas' quality ranges are trusted). At the first sign, storage is counted for every building planned and what is missing of boards, blocks and stone is ordered by itself. A house that is built gets a waypoint outside its door, joined to the closest waypoint, and waypoints inside and on each floor with the steps between them. Buildings that couldn't be reached or placed are tried again at the end, and the last message counts those left unfinished. Stops when storage runs out. Right-click for its settings.",
		      "bot-construct", "construct", null, false),
	    new Entry("market", "travel", "Read a market", "Reads every barter stand of a market and saves its offers: item, quality, stats, the seller's written lines, how many left, and the price with the payment's mint and lowest quality. Starts in the market if a waypoint of its network is within 10 tiles, else travels there through gates, roads and thingwalls. Each stand within reach of the route is read once a run; one it can't reach keeps its last offers marked unreachable; one gone from its spot is deleted. Any failure on the way: home, a note, and the schedule is paused. Right-click for its settings.",
		      "bot-market", "market", null, false),
	    new Entry("forage", "travel", "Forage (danger test)", "Visits every waypoint of a route network, gathering nothing yet: a test of how bots keep away from dangerous animals and strangers. Waypoints animals keep it from are passed over for this run; with none left to reach it walks away. It ends by travelling home. Reports the share of waypoints visited and the dangerous animals seen. Right-click for its settings.",
		      "bot-forage", "forage", null, false),
	    new Entry("stone", "storage", "Dig stone", "Digs a number of stones in a Stone digging area (any stone, or one kind; it learns which tile gives which) and stores them where stone goes. Puts on a pickaxe from the belt or inventory first. Stops at 5 free squares to store. Right-click for its settings.",
		      "bot-stone", "stone count=N", null, false),
	    new Entry("clay", "storage", "Dig ball clay", "Digs ball clay on every shallow water tile of the areas with the Ball Clay role (or one area, or a number of clay) and stores it in the nearest Storage area whose Put list takes Ball Clay, stockpiling it where the badge allows. The clay and the storage may be in other route networks: to store it travels home to the hearth fire first and on from there, and back to the clay by walk links, roads or thingwall trips. Each dig is a Shift-click with Dig; the game digs on to the tiles near it. Dug tiles are skipped for a day. Stores at 4 free squares. Puts on a shovel from the belt or inventory first. Right-click for its settings.",
		      "bot-clay", "clay", null, false),
	    new Entry("cellar", "storage", "Dig a cellar", "Digs out the cellar of a house. Started outside, it asks for a Shift+left-click on the house and goes in through its door (stone mansions and log cabins so far); started inside, it works in that house. With no cellar door and no sign for one, it places the Cellar Door sign where that kind of house has it (stone mansion: at the foot of the stairs; log cabin: against the wall opposite the door). An unbuilt Cellar Door sign is built first, its boards, blocks and metal bar fetched as for any sign (choose the bars in the Scheduler's Orders tab, Construction groups). Then each dig is a right-click on the cellar door; the boulder that comes out is set down on an empty spot nearby and chipped with Chip stone, and every stone is dropped as it comes. A boulder left from an earlier run is chipped first. Done when a dig takes the character down into the cellar; the job ends there. With a Houses area named, every house standing in that area is done in turn: the missing cellar doors' boards and blocks are counted in storage first and what is short is ordered, then each house gets its door and its cellar dug. Puts on a pickaxe first. Right-click for its settings.",
		      "bot-cellar", "cellar", null, false),
	    new Entry("cupboards", "storage", "Fill a house with cupboards", "Fills every floor of a house, its cellar included, with as many cupboards as fit. Started outside, it asks for a Shift+left-click on the house and goes in through its door (stone mansions and log cabins so far); started on the ground floor, it works in that house. It first walks the house once, down into the cellar and up every flight of stairs, then lays out each room: the tiles in front of the door, the cellar door and where the stairs are used from stay free, a one-tile walkway joins them, and every cupboard has a free side to be opened from. Cupboards already there are kept. Each cupboard's sign is placed facing its free side and built with boards fetched from storage (the bot leaves the house for them). With a Houses area named, every house standing in that area is walked and laid out first, the boards for all of them are counted in storage and what is missing is ordered, then they are filled one after another; a house whose cellar isn't dug is left out. Set Only show the plan to see the layouts in the bot log without building. The cellar must be dug out first. Right-click for its settings.",
		      "bot-cupboards", "cupboards", null, false),
	    new Entry("clear", "storage", "Clear an area", "Empties a Clearing area of boulders (Chip stone), bushes, logs, trees of any kind or size and stumps, without replanting. Every option on a tree or bush but Chop is taken first; trees are felled from the side set on the area, or another side when something solid lies where it would land, and the bot remembers where the logs fell. Logs go to a Logs area for their wood, else are sawn into boards that are dropped; Mirkwood old trunks are chopped into blocks that are dropped, never carried. What it gathers is stored, else dropped. Something it can't reach is tried again in later rounds and given up after 5 tries. With no area named it clears every Clearing area, nearest first; characters running it together split each area into 31x31 sections. When everything is cleared it deletes the Clearing area; stopped early, the area is kept. Needs a pickaxe, an axe, a shovel and a saw on the belt. Right-click for its settings.",
		      "bot-clear", "clear", null, false),
	    new Entry("liftdump", "storage", "Move objects to dump", "Moves liftable objects (chests, barrels, logs, boulders, carcasses...) out of a rectangle you drag on the map, which isn't saved as an area. A big rectangle is worked in pieces of up to 31x31 tiles, as clearing does: the character first walks to each piece and counts what is there, then a window lists every kind of object with its count. Untick the kinds to leave alone and press Start. Each object, nearest first, is lifted and carried to the closest area with the Liftable Object Dump role that has room, and set down as tightly as it fits, filled from the side away from the area's open side. A kind that won't lift is left alone. When every dump area is full the object goes back and the job ends. Run it by hand: it needs the drag.",
		      "bot-liftdump", "liftdump", null, false),
	    new Entry("pickitems", "storage", "Pick up ground items", "Picks up items lying on the ground (straw, stone, blocks, seeds...) in a rectangle you drag on the map, which isn't saved as an area. A big rectangle is worked in pieces of up to 31x31 tiles: the character first walks to each piece and counts what lies there, then a window lists every kind of item with its count. Click one: every item of that kind in the rectangle is picked up and stored like Empty inventory does, in trips whenever the inventory fills. The list then comes back with the kinds left; click the next or Done. Items that can't be reached are passed over. What no area has room for stays in the inventory and the job ends; nothing is dropped. Run it by hand: it needs the drag.",
		      "bot-pickitems", "pickitems", null, false),
	    new Entry("landscape", "storage", "Level ground", "Levels a Landscaping area to the height of its Height reference area (chosen in its role settings; the reference must be flat). Clears the area first with the clearing job, then works it in pieces of up to 31x31 tiles: a land survey over each piece at the target height, Dig, and the survey removed once the piece is level. Anything dug up but soil is dropped at once. At 10 free squares the soil goes into surveys over ground that is only low elsewhere in the area, or, with none left, to a Dumping zone ticked For soil from landscaping. Pieces that are only low are filled last, with soil from Storage areas that give it if needed. Needs a shovel on the belt. Right-click for its settings.",
		      "bot-landscape", "landscape", null, false),
	    new Entry("pave", "storage", "Lay stone paving", "Paves every Paving area with the stone chosen in its role settings (gear button in the Areas window): every tile not already paved with that stone, grass, dirt and plowed ground first, then paving of other stone. The game walks each rectangle selected, one stone a tile; each rectangle holds only what the stamina left pays for, with a drink before it. Only that stone is carried (other stone is stored first); more is fetched only from Storage areas whose Take list names that stone, never Any stone. What storage doesn't have is ordered from the Scheduler at the end of the run. Tiles the game won't pave (forest floor) are hand-plowed once everything else is paved, then paved; tiles that don't change when plowed (under objects) are left alone. Stone left over is stored at the end. Needs no tool. Right-click for its settings.",
		      "bot-pave", "pave", null, false),
	    new Entry("farm", "farming", "Farm a field", "Harvests the ripe crop in a field (onions, garlic, beetroot, wheat, barley, millet, flax, hemp, pipeweed, green kale, poppy, radish, lettuce, watermelon, pumpkin, carrots, turnips, leeks; grapes, hops and peppercorn on trellises, a column at a time with the scythe in the hands), stores it in trips, replants the free plowed tiles (fetching what it needs), and picks up what drops on the ground (straw, fibres, leaves; lettuce heads are split and watermelons and pumpkins sliced for their seeds). Right-click for its settings.",
		      "bot-harvest", "farm area=AREA", null, false),
	    new Entry("farmall", "farming", "Farm all fields", "Farms every field that names one seed area (one crop): harvests each field and stores its harvest, field by field, then replants each field in full with the best seeds of all of it. Harvest when: every field fully ripe (the default), only fully ripe fields, or every ripe plant. Right-click for its settings.",
		      "bot-farmall", "farmall seeds=AREA", null, false),
	    new Entry("farmq", "farming", "Farm for quality", "Quality farming for any field crop: harvests the ripe tiles of a quality field, stores what can be replanted in the quality containers (seed piles each in a square of their own), then plants one empty tile with the best there is: the best seed pile (a best pile under 5 merged into the next best), or the best single onion, garlic, beetroot, carrot, turnip or leek, looked for inside stacks too. Lettuce, watermelons and pumpkins are picked up and Split or Sliced for their seeds. Meant to be scheduled every 2-4 hours. Right-click for its settings.",
		      "bot-farmq", "farmq field=AREA seeds=AREA", null, false),
	    new Entry("trellisq", "farming", "Farm trellis plants for quality", "Quality farming for grapes, hops and peppercorn on trellises: harvests each ripe plant on its own from beside a long side of its trellis (the scythe is moved into the main inventory first, as on the belt it is put on by itself and then harvests 3 rows, and goes back afterwards), records each plant's harvest quality (Inspect only shows what it was planted with), and stores the harvest in the quality containers. Then it plants one empty trellis with the best grape, hop cone or peppercorn there is, or, with none empty, destroys the plant whose harvests are the worst (never the trellis) and replants it, when the best stored one is better. Schedule it every few hours. Right-click for its settings.",
		      "bot-trellisq", "trellisq field=AREA seeds=AREA crop=grapes", null, false),
	    new Entry("feed", "farming", "Feed swill", "Fills the feeding troughs and coops in Swill consumer areas (200 l each) with swill from the lowest-quality cistern of the Swill area each one names, carrying that area's trough; then compost bins, only once every trough is full and the cisterns hold more than the threshold. Right-click for its settings.",
		      "bot-feed", "feed", null, false),
	    new Entry("sheep", "farming", "Tend sheep", "Looks after the sheep in the Sheep pen, in order: adds new sheep and lambs to the roster, milks the ewes in milk with the Milking barrel (up to 4 a trip, poured into Sheepsmilk cisterns first, then any-kind ones, never into a full one), shears every woolly sheep, then culls what the herd ranking marks CULL (shorn first) and butchers it, storing everything where it goes. Herd settings can leave out milking or shearing. Right-click for its settings.",
		      "bot-sheep", "herd kind=sheep do=all", null, false),
	    new Entry("sheepadd", "farming", "Add sheep to roster", "Memorizes every sheep and lamb in the Sheep pen that isn't in the roster yet, then gives every sheep its unique name and logs new lambs in the birth log.",
		      "bot-sheepadd", "herd kind=sheep do=add", null, false),
	    new Entry("sheepmilk", "farming", "Milk sheep", "Milks the ewes in milk with the Milking barrel, up to 4 a trip, and pours into the milk cisterns (Sheepsmilk first, then any kind). Stops when every cistern is full; the barrel goes back empty.",
		      "bot-sheepmilk", "herd kind=sheep do=milk", null, false),
	    new Entry("sheepshear", "farming", "Shear sheep", "Shears every sheep in the Sheep pen that has wool, storing the wool when the inventory fills and at the end.",
		      "bot-sheepshear", "herd kind=sheep do=shear", null, false),
	    new Entry("sheepcull", "farming", "Cull sheep", "Slaughters the sheep the herd ranking marks CULL (shorn first), butchers them in the pen or at the Butcher area (Herd settings), stores the products and takes them off the roster.",
		      "bot-sheepcull", "herd kind=sheep do=cull", null, false),
	    new Entry("goat", "farming", "Tend goats", "Looks after the goats in the Goat pen, in order: adds new goats and kids to the roster, milks the nannies in milk with the Milking barrel nearest the pen (up to 4 a trip, poured into Goatsmilk cisterns first, then any-kind ones, never into a full one), shears every woolly goat, then culls what the herd ranking marks CULL (shorn first) and butchers it, storing everything where it goes. Herd settings can leave out milking or shearing. Right-click for its settings.",
		      "bot-goat", "herd kind=goat do=all", null, false),
	    new Entry("goatadd", "farming", "Add goats to roster", "Memorizes every goat and kid in the Goat pen that isn't in the roster yet, then gives every goat its unique name and logs new kids in the birth log.",
		      "bot-goatadd", "herd kind=goat do=add", null, false),
	    new Entry("goatmilk", "farming", "Milk goats", "Milks the nannies in milk with the Milking barrel nearest the pen, up to 4 a trip, and pours into the milk cisterns (Goatsmilk first, then any kind). Stops when every cistern is full; the barrel goes back empty.",
		      "bot-goatmilk", "herd kind=goat do=milk", null, false),
	    new Entry("goatshear", "farming", "Shear goats", "Shears every goat in the Goat pen that has wool, storing the wool when the inventory fills and at the end.",
		      "bot-goatshear", "herd kind=goat do=shear", null, false),
	    new Entry("goatcull", "farming", "Cull goats", "Slaughters the goats the herd ranking marks CULL (shorn first), butchers them in the pen or at the Butcher area (Herd settings), stores the products and takes them off the roster.",
		      "bot-goatcull", "herd kind=goat do=cull", null, false),
	    new Entry("cattle", "farming", "Tend cattle", "Looks after the cattle in the Cattle pen, in order: adds new cattle and calves to the roster and names them, milks the cows in milk with the Milking barrel nearest the pen (up to 4 a trip, poured into Cowsmilk cisterns first, then any-kind ones, never into a full one), then culls what the herd ranking marks CULL and butchers it, storing everything where it goes. Herd settings can leave out milking. Right-click for its settings.",
		      "bot-cattle", "herd kind=cattle do=all", null, false),
	    new Entry("cattleadd", "farming", "Add cattle to roster", "Memorizes every cow and calf in the Cattle pen that isn't in the roster yet, then gives every animal its name and logs new calves in the birth log.",
		      "bot-cattleadd", "herd kind=cattle do=add", null, false),
	    new Entry("cattlemilk", "farming", "Milk cattle", "Milks the cows in milk with the Milking barrel nearest the pen, up to 4 a trip, and pours into the milk cisterns (Cowsmilk first, then any kind). Stops when every cistern is full; the barrel goes back empty.",
		      "bot-cattlemilk", "herd kind=cattle do=milk", null, false),
	    new Entry("cattlecull", "farming", "Cull cattle", "Slaughters the cattle the herd ranking marks CULL, butchers them in the pen or at the Butcher area (Herd settings), stores the products and takes them off the roster.",
		      "bot-cattlecull", "herd kind=cattle do=cull", null, false),
	    new Entry("pig", "farming", "Tend pigs", "Looks after the pigs in the Pig pen: adds new pigs and piglets to the roster and names them, then culls what the herd ranking marks CULL and butchers it, storing everything where it goes. Pigs are not milked or shorn. Right-click for its settings.",
		      "bot-pig", "herd kind=pig do=all", null, false),
	    new Entry("pigadd", "farming", "Add pigs to roster", "Memorizes every pig and piglet in the Pig pen that isn't in the roster yet, then gives every animal its name and logs new piglets in the birth log.",
		      "bot-pigadd", "herd kind=pig do=add", null, false),
	    new Entry("pigcull", "farming", "Cull pigs", "Slaughters the pigs the herd ranking marks CULL, butchers them in the pen or at the Butcher area (Herd settings), stores the products and takes them off the roster.",
		      "bot-pigcull", "herd kind=pig do=cull", null, false),
	    new Entry("horse", "farming", "Tend horses", "Looks after the horses in the Horse pen: adds new horses and foals to the roster and names them, then culls what the herd ranking marks CULL and butchers it, storing everything where it goes. Horses are not milked or shorn. Right-click for its settings.",
		      "bot-horse", "herd kind=horse do=all", null, false),
	    new Entry("horseadd", "farming", "Add horses to roster", "Memorizes every horse and foal in the Horse pen that isn't in the roster yet, then gives every animal its name and logs new foals in the birth log.",
		      "bot-horseadd", "herd kind=horse do=add", null, false),
	    new Entry("horsecull", "farming", "Cull horses", "Slaughters the horses the herd ranking marks CULL, butchers them in the pen or at the Butcher area (Herd settings), stores the products and takes them off the roster.",
		      "bot-horsecull", "herd kind=horse do=cull", null, false),
	    new Entry("plow", "farming", "Hand plow", "Hand-plows an area over and over until stopped (times=0), e.g. to test drinking.",
		      "bot-plow", "plow area=AREA times=0", null, false),
	    new Entry("goto", "travel", "Go to", "Travels to a saved place or area over the recorded routes.",
		      "bot-goto", "goto to=PLACE", null, false),
	    new Entry("walktest", "travel", "Walk test", "Walks about 10 tiles away and back to where it started: a short run to test scheduled runs and their recordings.",
		      "bot-walktest", "walktest", null, false),
	    new Entry("pathtest", "tools", "Pathing test", "Opens every container in the areas with the Pathing testing role one after another and times each one (walking there, opening it), with a total. Approach new, old or both to compare; order by rows or nearest first. Results in the bot log and #information. Right-click for its settings.",
		      "bot-pathtest", "pathtest", null, false),
	    new Entry("piletest", "tools", "Stockpile testing", "Takes an item out of the stockpiles in the areas with the Stockpile testing role and puts it all back, timing each part (piles visited, walking). Approach new, old or both to compare; the new one passes over piles buried in a block and takes from the outside in. Results in the bot log and #information. Right-click for its settings.",
		      "bot-piletest", "piletest item=ITEM", null, false),
	    new Entry("conttest", "tools", "Container testing", "Takes an item out of the cabinets and chests in the areas with the Container testing role and puts it all back, timing each part (containers visited, walking). Approach new, old or both to compare. Results in the bot log and #information. Right-click for its settings.",
		      "bot-conttest", "conttest item=ITEM", null, false),
	    new Entry("scenarios", "tools", "Scenarios", "Named lists of bot steps run in order; edit and run them here.",
		      "bot-scenario", null, m -> ScenarioWindow.open(m), false),
	    new Entry("footprint", "tools", "Map a footprint", "For objects that show no box (logs, some piles). Put one in the middle of a clear 10x10 area with the Hitbox measuring role, start this and Shift+left-click the object: the character walks into it from every side and its box is saved, drawn from then on and shared with the other computers. Run it once on an object that has a box (a chest) first: that measures the character.",
		      "bot-footprint", "footprint", null, false),
	    new Entry("calibrate", "tools", "Calibrate", "Re-learns how full and empty piles and containers look (after a game update).",
		      "bot-calibrate", "calibrate reset=yes", null, false),
	    new Entry("gamecheck", "tools", "Game check", "After a game update: checks the names, window titles, buttons, menu options and state numbers the bots rely on (the game facts list) and reports what changed, with the fix. Asks the game server about every object and crop name, then opens the nearest barrel, cistern, trough, compost bin and chicken coop and a few menus (nothing is changed). Results in #information; changes also as an alert. Right-click for its settings.",
		      "bot-gamecheck", "gamecheck", null, false),
	    new Entry("selftest", "tools", "Self test", "Tests the client's own features on a test character and says PASS, FAIL or SKIP for each: settings tabs, HUD pieces, the Sort button and sorting (inventory and a test container), container windows beside each other, study time on items, quick slots, an equip set, item drop protection, the world overlays shown for you to judge, and the sheep roster read and ranked. Everything taken is put back. Run it as a recorded scheduled run to review the video; report in selftest.txt and #information. Right-click for its settings.",
		      "bot-selftest", "selftest", null, false),
	    new Entry("record", "tools", "Record my actions", "Click to start, click again to stop. While on, the bot log records everything you do: clicks on objects and the map (named, with how each object looks), changes in the look of objects you clicked, menu options chosen, items taken, used or dropped, what you gain or lose in the inventory, what is on the cursor, items appearing on or vanishing from the ground near you, when the hourglass shows, starts over and goes, sounds played on objects, the game's own messages, and every window that opens. Paste Copy log afterwards to teach a bot a new job.",
		      "bot-record", null, m -> ActionLog.toggle(m), false),
	    new Entry("plants", "tools", "Scan plants", "Lists every plant loaded around you by kind, with the stages seen, and says which kinds the farming engine and the crop markers don't know yet. Moves nothing.",
		      "bot-plants", "plants", null, false),
	    new Entry("recipes", "tools", "Learn recipes", "Opens every recipe in your craft menu and records what its craft window shows: ingredients, optional ones, what it makes, tools and quality skills. Uses no materials. Then walks the Storage areas with craft windows open, opening each cupboard, chest and barrel (never stockpiles), and the barrels and cisterns of the Milk source and Drinking hub areas, and records which things in storage the game accepts for each ingredient (every onion that counts as an onion, every flour, every milk). Kinds already checked are skipped on later runs. The Scheduler's Recipes tab lists every recipe with the number of versions storage could make. Right-click for its settings.",
		      "bot-recipes", "recipes", null, false),
	    new Entry("cookbook", "tools", "Cookbook", "Every food recipe seen, with its FEPs at quality 10: search by name or ingredient, filter (str2>3, int>50%), sort, favourites and notes. Recipes are recorded by themselves whenever food is shown.",
		      "bot-cookbook", null, m -> CookbookWindow.open(m.gui), false),
	    new Entry("areas", "tools", "Areas", "Draw, organise and set up areas: roles, and items to put and take.",
		      "bot-areas", null, m -> m.openareas(), false),
	    new Entry("log", "tools", "Bot menu and log", "The full bot menu: what the bot is doing, its log, routes, places and schedules.",
		      "bot-log", null, m -> m.openwindow(), false),
	    new Entry("organize", "tools", "Organize bots", "Add, rename, reorder and delete categories; move and reorder bots; remove custom buttons.",
		      "bot-organize", null, m -> BotOrganizer.open(m), false))));
    }

    private static List<Cat> cats = null;
    private static List<Entry> order = null;
    private static int version = 0;

    private static void load() {
	if(cats != null)
	    return;
	cats = new ArrayList<>();
	order = new ArrayList<>();
	Map<String, Entry> bi = new LinkedHashMap<>();
	for(Entry e : builtins()) {
	    if(!Unfinished.hiddenentry(e.id))
		bi.put(e.id, e);
	}
	List<String> lines = Store.read(FILE);
	for(String ln : lines) {
	    String[] p = ln.split("\t", -1);
	    try {
		if(p[0].equals("cat") && (p.length >= 4)) {
		    cats.add(new Cat(p[1], p[2], p[3]));
		} else if(p[0].equals("bot") && (p.length >= 3)) {
		    Entry e = bi.remove(p[1]);
		    if(e != null) {
			e.cat = p[2];
			order.add(e);
		    }
		} else if(p[0].equals("custom") && (p.length >= 6)) {
		    Entry e = new Entry(p[1], p[2], p[3], "Your saved job: " + p[5], p[4], p[5], null, true);
		    order.add(e);
		}
	    } catch(RuntimeException ex) {
	    }
	}
	if(cats.isEmpty()) {
	    for(Cat c : DEFCATS)
		cats.add(new Cat(c.id, c.title, c.icon));
	}
	/* Bots not in the file yet (first start, or added by an update). */
	for(Entry e : bi.values()) {
	    if(cat(e.defcat) == null)
		e.cat = cats.isEmpty() ? "" : cats.get(0).id;
	    order.add(e);
	}
    }

    private static void save() {
	List<String> out = new ArrayList<>();
	for(Cat c : cats)
	    out.add(String.join("\t", "cat", c.id, clean(c.title), c.icon));
	for(Entry e : order) {
	    if(e.custom)
		out.add(String.join("\t", "custom", e.id, e.cat, clean(e.title), e.icon, clean(e.job)));
	    else
		out.add(String.join("\t", "bot", e.id, e.cat));
	}
	Store.write(FILE, out);
	version++;
    }

    private static String clean(String s) {
	return(s.replace('\t', ' ').replace('\n', ' '));
    }

    /* Changes with every edit, so the bar knows to rebuild. */
    public static synchronized int version() {load(); return(version);}

    public static synchronized List<Cat> cats() {load(); return(new ArrayList<>(cats));}

    public static synchronized Cat cat(String id) {
	load();
	for(Cat c : cats) {
	    if(c.id.equals(id))
		return(c);
	}
	return(null);
    }

    /* The bots of a category, in order ("" = the ones not on the bar). */
    public static synchronized List<Entry> of(String cat) {
	load();
	List<Entry> ret = new ArrayList<>();
	for(Entry e : order) {
	    if(e.cat.equals(cat) || (cat.isEmpty() && (cat(e.cat) == null)))
		ret.add(e);
	}
	return(ret);
    }

    public static synchronized Entry byid(String id) {
	load();
	for(Entry e : order) {
	    if(e.id.equals(id))
		return(e);
	}
	return(null);
    }

    /* Editing (the Organize window and the Run box) */

    public static synchronized Cat addcat(String title) {
	load();
	int n = 1;
	while(cat("c" + n) != null)
	    n++;
	Cat c = new Cat("c" + n, title, "cat-tools");
	cats.add(c);
	save();
	return(c);
    }

    public static synchronized void renamecat(Cat c, String title) {
	c.title = title;
	save();
    }

    public static synchronized void seticon(Cat c, String icon) {
	c.icon = icon;
	save();
    }

    public static synchronized void movecat(Cat c, int dir) {
	int i = cats.indexOf(c), j = i + dir;
	if((i < 0) || (j < 0) || (j >= cats.size()))
	    return;
	Collections.swap(cats, i, j);
	save();
    }

    /* Deletes a category; its bots go off the bar (they can be put back). */
    public static synchronized void delcat(Cat c) {
	cats.remove(c);
	for(Entry e : order) {
	    if(e.cat.equals(c.id))
		e.cat = "";
	}
	save();
    }

    /* Moves a bot to another category ("" = off the bar), at its end. */
    public static synchronized void setcat(Entry e, String cat) {
	order.remove(e);
	order.add(e);
	e.cat = cat;
	save();
    }

    /* Moves a bot up (-1) or down (+1) among the bots of its category. */
    public static synchronized void move(Entry e, int dir) {
	List<Entry> same = of(e.cat);
	int i = same.indexOf(e), j = i + dir;
	if((i < 0) || (j < 0) || (j >= same.size()))
	    return;
	Entry o = same.get(j);
	Collections.swap(order, order.indexOf(e), order.indexOf(o));
	save();
    }

    public static synchronized void rename(Entry e, String title) {
	if(!e.custom)
	    return;
	e.title = title;
	save();
    }

    public static synchronized void seticon(Entry e, String icon) {
	if(!e.custom)
	    return;
	e.icon = icon;
	save();
    }

    /* Saves a filled-in job as a button of its own. */
    public static synchronized Entry addcustom(String title, String job, String icon, String cat) {
	load();
	int n = 1;
	while(byid("u" + n) != null)
	    n++;
	Entry e = new Entry("u" + n, (cat(cat) != null) ? cat : (cats.isEmpty() ? "" : cats.get(0).id),
			    title, "Your saved job: " + job, icon, job, null, true);
	order.add(e);
	save();
	return(e);
    }

    /* Deletes a custom button (built-in bots can only be taken off the bar). */
    public static synchronized void delete(Entry e) {
	if(!e.custom)
	    return;
	order.remove(e);
	save();
    }
}
