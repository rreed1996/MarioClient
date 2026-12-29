package haven.bot;

import java.util.*;

/*
 * Game names and numbers the bots depend on (resources, window titles,
 * menu options, state numbers), with defaults. Overrides are read at start
 * from gamefacts.txt, one "key = value" per line.
 */
public class GameFacts {
    public static final String FILE = "gamefacts.txt";

    public enum Kind {
	OBJECT("Object"), FOLDER("Object folder"), TILE("Ground"), ACTION("Action"), WINDOW("Window title"),
	BUTTON("Button"), MENU("Menu option"), BAR("Window bar"), MARKER("State number"), NUMBER("Amount"), INFO("Item info"),
	ROSTER("Roster field");
	public final String title;
	Kind(String title) {this.title = title;}
    }

    public static class Fact {
	public final String key, def, note;
	public final Kind kind;
	/* A resource the server must have for this fact to hold (null: not checkable that way). */
	public final String probe;
	/* For window, button and number facts: the object fact whose window shows it. */
	public final String obj;

	Fact(String key, Kind kind, String def, String probe, String obj, String note) {
	    this.key = key; this.kind = kind; this.def = def; this.probe = probe; this.obj = obj; this.note = note;
	}

	public String value() {return(s(key));}
	public boolean changed() {return(!value().equals(def));}
    }

    private static final LinkedHashMap<String, Fact> facts = new LinkedHashMap<>();

    private static void f(String key, Kind kind, String def, String probe, String obj, String note) {
	facts.put(key, new Fact(key, kind, def, probe, obj, note));
    }
    private static void obj(String key, String res, String note) {f(key, Kind.OBJECT, res, res, null, note);}

    static {
	f("srv.main", Kind.INFO, "hafen", null, null, "The main world's name in the server status feed");
	f("srv.alt", Kind.INFO, "alt-", null, null, "The other worlds' names in the server status feed, before their number (alt-2 is World 16.2)");
	f("srv.world", Kind.INFO, "World 16", null, null, "The main world's name for players");
	/* Objects (probed on the server by name). */
	obj("obj.barrel", "gfx/terobjs/barrel", "Barrels (bulk storage, water, milk)");
	obj("obj.chest", "gfx/terobjs/chest", "Chests");
	obj("obj.cupboard", "gfx/terobjs/cupboard", "Cupboards");
	obj("obj.cistern", "gfx/terobjs/cistern", "Swill cisterns");
	obj("obj.beehive", "gfx/terobjs/beehive", "Beehives");
	obj("obj.mill", "gfx/terobjs/arch/machinemill", "The milling machine inside a windmill");
	obj("obj.kiln", "gfx/terobjs/kiln", "A kiln: window Kiln with an inventory and a Fuel bar; state 1 and smoke while burning, 0 unlit and when done");
	obj("obj.potterswheel", "gfx/terobjs/potterswheel", "A potter's wheel: garden pots are shaped beside it");
	obj("obj.brazier", "gfx/terobjs/brazier", "A brazier: holds 8 coal and burns for days; state 0 empty, 7 with coal unlit, 56 and a flame while burning");
	obj("obj.torchpost", "gfx/terobjs/torchpost", "A torch post; a right-click takes the torch it holds onto the cursor");
	obj("obj.gardenpot", "gfx/terobjs/gardenpot", "A garden pot standing on the ground (lifted and put down like a barrel)");
	f("num.gardenpot.half", Kind.NUMBER, "2.75", null, null, "Half the width of the square a garden pot gets on a Garden area's grid, in placement units (half a tile wide in all; the pot's own hitbox is only 1.8 units)");
	f("num.kiln.fuel", Kind.NUMBER, "0.77", null, null, "How full (0-1) a kiln's fuel bar is made before a firing of garden pots: 23 branches gave 0.77 and finished the pots; 22 (0.73) left them a little short");
	f("num.kiln.minutes", Kind.NUMBER, "110", null, null, "Minutes a kiln takes to fire garden pots (seen: about 107)");
	f("num.bucket.litres", Kind.NUMBER, "10", null, null, "Litres a bucket holds");
	f("num.brazier.coal", Kind.NUMBER, "8", null, null, "Coal a brazier holds");
	obj("obj.winepress", "gfx/terobjs/winepress", "Wine presses (grapes pressed into grape juice)");
	obj("obj.granary", "gfx/terobjs/granary", "Granaries (flour and seed, ten slots)");
	obj("obj.trough", "gfx/terobjs/trough", "Swill and feeding troughs");
	obj("obj.compostbin", "gfx/terobjs/compostbin", "Compost bins");
	obj("obj.chickencoop", "gfx/terobjs/chickencoop", "Chicken coops");
	obj("obj.well", "gfx/terobjs/well", "Wells (watering)");
	obj("obj.beehive", "gfx/terobjs/beehive", "Bee hives (reach overlay)");
	obj("obj.moundbed", "gfx/terobjs/moundbed", "Mound beds (reach overlay)");
	obj("obj.lettucehead", "gfx/terobjs/items/lettucehead", "A head of lettuce on the ground (picked up and Split for seeds)");
	obj("obj.watermelon", "gfx/terobjs/items/watermelon", "A watermelon on the ground (picked up and Sliced for seeds)");
	obj("obj.pumpkin", "gfx/terobjs/items/pumpkin", "A pumpkin on the ground (picked up and Sliced for seeds)");
	obj("obj.larchlog", "gfx/terobjs/trees/larchlog", "A larch log (logs are gfx/terobjs/trees/WOODlog; sawn into boards)");
	f("dir.logs", Kind.FOLDER, "gfx/terobjs/trees/", null, null, "Logs lying on the ground: a name in this folder ending in the next fact");
	f("item.logend", Kind.OBJECT, "log", null, null, "How a log's name ends (larchlog, cherrylog)");
	f("item.board", Kind.OBJECT, "/board-", null, null, "Part of every board's name; the wood comes after the dash (board-larch)");
	obj("obj.boardpile", "gfx/terobjs/stockpile-board", "A pile of boards (every wood shares it)");
	f("item.wblock", Kind.OBJECT, "/wblock-", null, null, "Part of every wooden block's name; the wood comes after the dash (wblock-maple, 2x1)");
	obj("obj.blockpile", "gfx/terobjs/stockpile-wblock", "A pile of wooden blocks, 80 a pile (every wood shares it)");
	obj("item.branch", "gfx/invobjs/branch", "A branch (1x1): taken off trees, and what a wooden block splits into");
	obj("obj.branchpile", "gfx/terobjs/stockpile-branch", "A pile of branches, 60 a pile");
	f("branch.perblock", Kind.NUMBER, "5", null, null, "Branches one wooden block is planned to give when split; the job counts what really comes");
	f("item.layered", Kind.INFO, "gfx/invobjs/meat", null, null, "Items the game sends as one item whose kind is in its picture's layers (every meat); each kind is named and listed by itself");
	f("group.names", Kind.INFO, "wblock=block", null, null, "Item groups shown by another word: Any wblock reads Any block");
	obj("obj.stonepile", "gfx/terobjs/stockpile-stone", "A pile of stone (every kind of stone shares it)");
	f("group.words", Kind.INFO, "hide-blood=fresh hide=rawhide", null, null, "Item groups by how the item's name ends: ending=words=the game's own item for the group (Any fresh hide)");
	f("pilegroup.stockpile-stone", Kind.OBJECT, "granite,soapstone", null, null, "Stones known to go into stone piles (Any stone); more are learned as bots stockpile them");
	obj("obj.survobj", "gfx/terobjs/survobj", "A land survey's flag; a right-click opens its window");
	f("act.survey", Kind.ACTION, "survey", null, null, "The Survey Land action (menu), then a rectangle selected on the map");
	f("win.survey", Kind.WINDOW, "Land survey", null, "obj.survobj", "A land survey's window: target height, Dig, Remove");
	f("item.soil", Kind.OBJECT, "gfx/invobjs/soil", null, null, "Soil, as dug (1x1, stacks)");
	f("msg.surveyed", Kind.INFO, "This area is already being surveyed", null, null, "The game's message when a new survey overlaps one already out");
	f("msg.needsoil", Kind.INFO, "You need soil to fill this up", null, null, "How the game's message begins when a survey has no soil left to fill with");
	f("num.land.free", Kind.NUMBER, "10", null, null, "Free inventory squares at which landscaping stops digging to take the soil away (owner)");
	f("act.pave", Kind.ACTION, "pave,stone", null, null, "The Lay Stone Paving action (menu), then a rectangle selected on the map; the game walks it laying one stone a tile");
	f("num.pave.floor", Kind.NUMBER, "25", null, null, "Stamina % paving is sized to stop at: the game stops it with too tired near 20% (owner, 2026-12-12)");
	f("dir.paving", Kind.FOLDER, "gfx/tiles/paving/", null, null, "Stone paving tiles: a name in this folder ending in the stone's name (a run learns the real one)");
	f("act.dig", Kind.ACTION, "paginae/act/dig", "paginae/act/dig", null, "The Dig action (menu), then a click on the ground");
	f("tile.ballclay", Kind.TILE, "gfx/tiles/water,gfx/tiles/owater", null, null, "Shallow water tiles: where ball clay is dug (owner, 2026-12-18)");
	f("item.ballclay", Kind.OBJECT, "gfx/invobjs/clay-ball", null, null, "Ball clay as dug (1x1, stacks)");
	obj("obj.claypile", "gfx/terobjs/stockpile-clay", "A pile of clay (a guess until a bot sees one)");
	f("num.travel.eye", Kind.NUMBER, "30", null, null, "Road and thingwall trips: not confirmed when a dangerous animal is this many tiles or less from where the other side's view lands (owner, 2026-12-18)");
	f("win.outcold", Kind.WINDOW, "Out cold", null, null, "The window when the character faints (knocked out): what to do before waking up");
	f("win.outcold.home", Kind.INFO, "hearth fire", null, null, "Part of that window's choice that travels home (Travel back to your hearth fire)");
	f("msg.dugout", Kind.INFO, "already been dug out", null, null, "Part of the game's message on a tile dug already (clay)");
	f("curs.dig", Kind.INFO, "dig", null, null, "Part of the Dig action cursor's name (a guess; the wait for it is capped at 2 s)");
	f("num.clay.regrow", Kind.NUMBER, "24", null, null, "Hours before a dug-out clay tile is tried again (a guess)");
	f("item.pickaxe", Kind.OBJECT, "pickaxe", null, null, "Part of a pickaxe's name (put on to dig and to chip stone)");
	f("item.dig.drop", Kind.INFO, "snow", null, null, "What digging gives that isn't stone (short item names): dropped where it was dug");
	f("item.saw", Kind.OBJECT, "saw", null, null, "Part of a saw's name (worn in a hand to make boards)");
	f("menu.makeboards", Kind.MENU, "Make boards", null, null, "Right-clicking a log");
	f("menu.chopblocks", Kind.MENU, "Chop into blocks", null, null, "Right-clicking a log, with an axe worn (without one the game says it needs an axe)");
	f("log.standin", Kind.OBJECT, "gfx/terobjs/trees/planetreelog", null, null, "The measured log whose size stands in for logs not measured (the owner: all logs are the same size but Mirkwood)");
	f("log.mirk", Kind.OBJECT, "gfx/terobjs/trees/oldtrunk", "gfx/terobjs/trees/oldtrunk", null, "The old Mirkwood trunk: not a tree, never given the stand-in size, never sawn; its menu offers Open and Chop into blocks (wblock-mirkwood into the inventory)");
	f("dir.trees", Kind.FOLDER, "gfx/terobjs/trees/", "gfx/terobjs/trees/planetree", null, "Trees, their stumps and logs");
	f("dir.bushes", Kind.FOLDER, "gfx/terobjs/bushes/", "gfx/terobjs/bushes/blackthorn", null, "Bushes");
	f("dir.boulders", Kind.FOLDER, "gfx/terobjs/bumlings/", "gfx/terobjs/bumlings/limestone2", null, "Boulders (the number on the end shrinks as one is chipped)");
	f("item.stumpend", Kind.OBJECT, "stump", "gfx/terobjs/trees/planetreestump", null, "How a stump's name ends (planetreestump)");
	f("tree.grownsize", Kind.MARKER, "100", null, null, "A tree's size byte (second state byte) when fully grown; a grown tree usually has none, 10 is just planted");
	f("item.treepot", Kind.OBJECT, "gfx/invobjs/treepot", "gfx/invobjs/treepot", null, "A treeplanter's pot: every state's name starts with this (treepot empty, treepot-s filled, treepot-t sprouted)");
	f("info.pot.soil", Kind.INFO, "Soil:", null, null, "A pot's info line while it is filled: Soil: 2/4, Water: 0.00/1 l");
	f("info.pot.water", Kind.INFO, "Water:", null, null, "The water part of that line");
	f("info.pot.planted", Kind.INFO, "Planted ", null, null, "A pot's info once the seed is in: Planted Plane");
	f("info.pot.sprouted", Kind.INFO, "Sprouted ", null, null, "A pot's info once it has sprouted: Sprouted Plane");
	f("info.pot.dead", Kind.INFO, "Dead", null, null, "A pot's info when its sapling has died");
	f("num.pot.soil", Kind.NUMBER, "4", null, null, "Soil or mulch a pot takes");
	f("num.fall.logs", Kind.NUMBER, "4", null, null, "Logs a felled tree gives at most (owner), for its landing strip until the kind is seen falling");
	f("num.pot.water", Kind.NUMBER, "1", null, null, "Litres of water a pot takes");
	f("num.pot.sprout", Kind.NUMBER, "85", null, null, "Minutes after seeding a pot was found sprouted in a herbalist table");
	f("item.earthworm", Kind.OBJECT, "gfx/invobjs/earthworm", null, null, "An earthworm, made in compost bins");
	f("tree.soil", Kind.OBJECT, "gfx/invobjs/mulch", "gfx/invobjs/mulch", null, "Items that fill a pot as soil, comma separated");
	obj("obj.htable", "gfx/terobjs/htable", "A herbalist table (pots sprout in it, 4 to a table)");
	f("menu.planttree", Kind.MENU, "Plant tree", null, null, "Right-clicking a sprouted pot");
	f("menu.emptypot", Kind.MENU, "Empty", null, null, "Right-clicking a pot with anything in it");
	f("btn.okay", Kind.BUTTON, "Okay!", null, null, "The button on the game's pop-up windows (experience gained)");
	f("tree.seen", Kind.INFO, "seed:Plane:gfx/invobjs/seed-planetree,tree:Plane:planetree", null, null, "Planting items and tree names seen in game, before the client has learned its own (seed:POT NAME:ITEM, tree:POT NAME:TREE)");
	f("menu.treeseed", Kind.MENU, "planetree:Pick seedpods", null, null, "Tree options seen giving seeds, before the client has learned its own (TREE:OPTION)");
	f("menu.chop", Kind.MENU, "Chop", null, null, "Right-clicking a tree or bush: fells it (always the last option taken)");
	f("act.destroy", Kind.ACTION, "destroy", null, null, "The Destroy action, then a click on the stump");
	f("act.carry", Kind.ACTION, "carry", null, null, "The Carry action, then a click on a log");
	f("act.inspect", Kind.ACTION, "inspect", null, null, "The Inspect action, then a click on a placed object: the game answers with its quality");
	f("msg.quality", Kind.INFO, "Quality: ", null, null, "How the game's message after Inspect on a placed object begins (Quality: 405)");
	f("item.axe", Kind.OBJECT, "axe", null, null, "Part of an axe's name (not a pickaxe), put on to chop, chop blocks and destroy caches");
	f("item.shovel", Kind.OBJECT, "shovel", null, null, "Part of a shovel's name, put on to remove stumps");
	f("item.scythe", Kind.OBJECT, "scythe", null, null, "Part of a scythe's name: kept in the main inventory for trellis quality harvests (on the belt it is put on by itself, and then harvests 3 rows)");
	obj("obj.trellis", "gfx/terobjs/plants/trellis", "A trellis: the plant (grapes, hops, peppercorn) stands at the same spot; harvested from the tile beside a long side");
	f("item.yester", Kind.OBJECT, "-yester", null, null, "Part of the name of a tree's winter fruit (sorbapple-yester, cherry-yester): a seed, never dropped");
	f("item.seed", Kind.OBJECT, "seed-", null, null, "How the name of many tree and bush seeds begins (seed-planetree, seed-juniper): never dropped");
	f("item.block", Kind.OBJECT, "wblock-", null, null, "Wood blocks: gfx/terobjs/items/wblock-WOOD on the ground, gfx/invobjs/wblock-WOOD carried");
	f("msg.tired", Kind.INFO, "too tired", null, null, "Part of the game's message when stamina runs out (chop, chip stones)");
	f("menu.chipstone", Kind.MENU, "Chip stone", null, null, "Right-clicking a boulder: the pickaxe chips stone off it until it is gone");
	obj("obj.squirrelcache", "gfx/terobjs/map/squirrelcache", "A squirrel cache: emptied and destroyed by the clearing job");
	f("win.cache", Kind.WINDOW, "Cache", null, "obj.squirrelcache", "A squirrel cache's window");
	f("item.crying", Kind.OBJECT, "-crying", null, null, "Part of the name of a crying onion (never planted; quality farming treats it as an extra)");
	/* Folders: every object of a kind starts with these. */
	f("dir.plants", Kind.FOLDER, "gfx/terobjs/plants/", null, null, "Crops in fields (each crop's plant is checked too)");
	f("dir.grounditems", Kind.FOLDER, "gfx/terobjs/items/", "gfx/terobjs/items/tobacco-fresh", null, "Items lying on the ground (straw, fibres...)");
	f("dir.arch", Kind.FOLDER, "gfx/terobjs/arch/", "gfx/terobjs/arch/stonemansion-door", null, "Buildings, walls, gates, doors (a house is KIND here; its door seen from inside is KIND and name.housedoor)");
	f("dir.players", Kind.FOLDER, "gfx/borka/", null, null, "Players");
	f("walk.nohitbox", Kind.OBJECT, "gfx/kritter/earthworm,gfx/terobjs/arch/cellardoor,gfx/kritter/chicken,gfx/kritter/duck", null, null, "Objects walked over though the game gives them a shape (comma separated): a dropped earthworm, a house's cellar door, chickens and ducks on the ground (dead or alive)");
	f("dir.animals", Kind.FOLDER, "gfx/kritter/", null, null, "Animals");
	/* The dangerous animal list's defaults (Danger), until it is changed in its window. */
	obj("danger.bat", "gfx/kritter/bat/bat", "A dangerous animal: bat");
	obj("danger.boar", "gfx/kritter/boar/boar", "A dangerous animal: boar");
	obj("danger.bear", "gfx/kritter/bear/bear", "A dangerous animal: bear");
	obj("danger.adder", "gfx/kritter/adder/adder", "A dangerous animal: adder");
	obj("danger.badger", "gfx/kritter/badger/badger", "A dangerous animal: badger");
	obj("danger.lynx", "gfx/kritter/lynx/lynx", "A dangerous animal: lynx");
	obj("danger.mammoth", "gfx/kritter/mammoth/mammoth", "A dangerous animal: mammoth");
	obj("danger.moose", "gfx/kritter/moose/moose", "A dangerous animal: moose");
	obj("danger.wolf", "gfx/kritter/wolf/wolf", "A dangerous animal: wolf");
	obj("danger.walrus", "gfx/kritter/walrus/walrus", "A dangerous animal: walrus");
	obj("danger.orca", "gfx/kritter/orca/orca", "A dangerous animal: orca");
	obj("danger.wolverine", "gfx/kritter/wolverine/wolverine", "A dangerous animal: wolverine");
	obj("danger.eagleowl", "gfx/kritter/eagleowl/eagleowl", "A dangerous animal: eagleowl");
	obj("danger.goldeneagle", "gfx/kritter/goldeneagle/goldeneagle", "A dangerous animal: goldeneagle");
	obj("danger.goat", "gfx/kritter/goat/goat", "A dangerous animal: goat");
	obj("danger.troll", "gfx/kritter/troll/troll", "A dangerous animal: troll");
	obj("danger.cavelouse", "gfx/kritter/cavelouse/cavelouse", "A dangerous animal: cavelouse");
	obj("danger.boreworm", "gfx/kritter/boreworm/boreworm", "A dangerous animal: boreworm");
	f("dir.invitems", Kind.FOLDER, "gfx/invobjs/", null, null, "Inventory items");
	/* Ground. */
	f("tile.field", Kind.TILE, "gfx/tiles/field", "gfx/tiles/field", null, "Plowed ground");
	f("tile.blocked", Kind.TILE, "gfx/tiles/nil,gfx/tiles/deep,gfx/tiles/odeep,gfx/tiles/cave,gfx/tiles/rocks", null, null,
	  "Ground that can't be walked on (comma separated, parts of names)");
	/* Actions. */
	f("act.handplow", Kind.ACTION, "paginae/act/handplow", "paginae/act/handplow", null, "The Plow action (menu)");
	f("act.carry", Kind.ACTION, "carry", null, null, "The Lift action's command");
	/* Windows (checked by opening the object named in obj). */
	f("win.barrel", Kind.WINDOW, "Barrel", null, "obj.barrel", "A barrel's window");
	f("win.stockpile", Kind.WINDOW, "", null, null, "A stockpile's window. Empty until a bot opens a pile and learns it");
	f("win.cistern", Kind.WINDOW, "Cistern", null, "obj.cistern", "A cistern's window");
	f("win.winepress", Kind.WINDOW, "Extraction Press", null, "obj.winepress", "A wine press's window: an inventory of 25, the Pressed bar and the Press button");
	f("btn.press", Kind.BUTTON, "Press", null, "obj.winepress", "The wine press window's button that starts pressing");
	f("mark.winepress.items", Kind.MARKER, "4", null, "obj.winepress", "Bit set on a wine press with grapes or seeds in its inventory");
	f("mark.winepress.juice", Kind.MARKER, "2", null, "obj.winepress", "Bit set on a wine press holding juice to draw off");
	f("item.grapes", Kind.OBJECT, "gfx/invobjs/grapes", null, null, "Grapes (1x1, stack of 3)");
	f("item.bucket", Kind.OBJECT, "gfx/invobjs/bucket", null, null, "An empty bucket; filled, its name gains the liquid (bucket-grapejuice)");
	f("item.bucket.vinegar", Kind.OBJECT, "gfx/invobjs/bucket-vinegar", null, null, "A bucket of vinegar");
	f("item.grapeseed", Kind.OBJECT, "gfx/invobjs/seed-grape", null, null, "Grape seeds, 5 left in the press by each grape");
	f("win.granary", Kind.WINDOW, "Granary", null, "obj.granary", "A granary's window");
	f("mark.beehive.honey", Kind.MARKER, "33", null, "obj.beehive", "Bits set on a beehive holding honey to take");
	f("mark.mill.flour", Kind.MARKER, "4", null, "obj.mill", "Bit set on a milling machine holding flour to take");
	f("mark.mill.grain", Kind.MARKER, "3", null, "obj.mill", "Bits set on a milling machine with grain still to grind");
	f("win.roster", Kind.WINDOW, "Cattle Roster", null, null, "The animal roster (menu action croster), one tab per kind of animal");
	f("win.trough", Kind.WINDOW, "Food trough", null, "obj.trough", "A trough's window");
	f("win.compostbin", Kind.WINDOW, "Compost Bin", null, "obj.compostbin", "A compost bin's window");
	f("win.chickencoop", Kind.WINDOW, "Chicken Coop", null, "obj.chickencoop", "A chicken coop's window");
	/* Buttons. */
	f("btn.take", Kind.BUTTON, "Take", null, "obj.barrel", "Take button in a barrel holding something");
	f("btn.empty", Kind.BUTTON, "Empty", null, "obj.cistern", "Empty button of cisterns, troughs and barrels");
	/* Menu options. */
	f("menu.harvest", Kind.MENU, "Harvest", null, null, "Right-clicking a ripe crop");
	f("menu.drink", Kind.MENU, "Drink", null, null, "Right-clicking a drink container");
	f("menu.emptydrink", Kind.MENU, "Empty", null, null, "Right-clicking a drink container with anything in it: pours it out");
	f("menu.sip", Kind.MENU, "Sip", null, null, "Right-clicking a drink: one mouthful; chosen while drinking it ends the drink without stopping other work");
	f("menu.split", Kind.MENU, "Split", null, null, "Right-clicking a head of lettuce; on a wooden block it makes branches");
	f("menu.slice", Kind.MENU, "Slice", null, null, "Right-clicking a watermelon or pumpkin");
	/* Window bars (part of the bar's name). */
	f("bar.fodder", Kind.BAR, "fodder", null, "obj.chickencoop", "A coop window's food bar");
	f("bar.drink", Kind.BAR, "drink", null, "obj.chickencoop", "A coop window's water bar");
	/* State numbers (the number that also changes an object's look). */
	f("mark.trough.full", Kind.MARKER, "7", null, "obj.trough", "A full trough (used until its looks are learned)");
	f("mark.coop.fodder", Kind.MARKER, "2", null, "obj.chickencoop", "Coop flag: food full");
	f("mark.coop.water", Kind.MARKER, "1", null, "obj.chickencoop", "Coop flag: water full");
	f("mark.bin.full", Kind.MARKER, "31", null, "obj.compostbin", "A full compost bin (used until its looks are learned)");
	f("mark.well.ready", Kind.MARKER, "2", null, "obj.well", "A well ready to fill a barrel");
	f("mark.well.filling", Kind.MARKER, "1", null, "obj.well", "A well filling a barrel");
	f("mark.gate.open", Kind.MARKER, "1", null, null, "An open gate");
	f("mark.gate.closed", Kind.MARKER, "2", null, null, "A closed gate (route legs open it with the key carried, then close it)");
	f("msg.nokey", Kind.INFO, "You lack the key", null, null, "The game's message at a gate the character has no key for");
	f("mark.pile.full", Kind.MARKER, "31", null, null, "A full stockpile (old rule; full looks are learned now)");
	/* Amounts. */
	f("num.cistern.litres", Kind.NUMBER, "2000", null, "obj.cistern", "Litres a cistern holds");
	f("num.trough.litres", Kind.NUMBER, "200", null, "obj.trough", "Litres a trough holds");
	/* Item infos. */
	f("info.quality", Kind.INFO, "Quality", null, null, "Part of the name of an item's quality info");
	f("info.curio", Kind.INFO, "Curio", null, null, "Part of the name of a curiosity's item info (study time on items)");
	f("info.curio.time", Kind.INFO, "time", null, null, "The field of that info holding the study time in game seconds");
	f("cal.seasons", Kind.INFO, "spring,summer,autumn,winter", null, null, "Season names by the calendar's season number (0 first)");
	f("cal.seasondays", Kind.INFO, "30,105,30,15", null, null, "Game days in each season, in the order of cal.seasons (Manage inventory posts the day of the season out of these)");
	f("num.timeratio", Kind.NUMBER, "3.29", null, null, "Game seconds per real second (study time in real hours)");
	f("tile.water", Kind.TILE, "gfx/tiles/water,gfx/tiles/deep,gfx/tiles/owater,gfx/tiles/odeep,gfx/tiles/odeeper", "gfx/tiles/water", null, "Water tiles (item drop protection)");
	/* Animal roster (Cattle Roster window). Row and field names are the game's own classes. */
	f("dir.kritter", Kind.FOLDER, "gfx/kritter/", "gfx/kritter/sheep/sheep", null, "Animals (herd scores are drawn over tamed ones)");
	obj("obj.sheep", "gfx/kritter/sheep/sheep", "An adult sheep (ram or ewe)");
	obj("obj.lamb", "gfx/kritter/sheep/lamb", "A lamb");
	f("roster.sheep", Kind.ROSTER, "Sheep", "gfx/hud/rosters/sheep", "win.roster", "A sheep row in the roster");
	f("roster.goat", Kind.ROSTER, "Goat", "gfx/hud/rosters/goat", "win.roster", "A goat row in the roster");
	f("rf.sheep.male", Kind.ROSTER, "ram", null, "win.roster", "Sheep row: male flag");
	f("rf.sheep.young", Kind.ROSTER, "lamb", null, "win.roster", "Sheep row: young flag");
	f("rf.goat.male", Kind.ROSTER, "billy", null, "win.roster", "Goat row: male flag");
	f("rf.goat.young", Kind.ROSTER, "kid", null, "win.roster", "Goat row: young flag");
	f("roster.cattle", Kind.ROSTER, "Ochs", "gfx/hud/rosters/cow", "win.roster", "A cattle row in the roster");
	f("roster.pig", Kind.ROSTER, "Pig", "gfx/hud/rosters/pig", "win.roster", "A pig row in the roster");
	f("roster.horse", Kind.ROSTER, "Horse", "gfx/hud/rosters/horse", "win.roster", "A horse row in the roster");
	f("rf.cattle.male", Kind.ROSTER, "bull", null, "win.roster", "Cattle row: male flag");
	f("rf.cattle.young", Kind.ROSTER, "calf", null, "win.roster", "Cattle row: young flag");
	f("rf.pig.male", Kind.ROSTER, "hog", null, "win.roster", "Pig row: male flag");
	f("rf.pig.young", Kind.ROSTER, "piglet", null, "win.roster", "Pig row: young flag");
	f("rf.horse.male", Kind.ROSTER, "stallion", null, "win.roster", "Horse row: male flag");
	f("rf.horse.young", Kind.ROSTER, "foal", null, "win.roster", "Horse row: young flag");
	f("rf.prc", Kind.ROSTER, "prc", null, "win.roster", "Pig row: truffle finding");
	f("rf.stam", Kind.ROSTER, "stam", null, "win.roster", "Horse row: stamina");
	f("rf.end", Kind.ROSTER, "end", null, "win.roster", "Horse row: endurance");
	f("rf.mb", Kind.ROSTER, "mb", null, "win.roster", "Horse row: metabolism");
	f("rf.id", Kind.ROSTER, "id", null, "win.roster", "Row and animal tag: the animal's id");
	f("rf.q", Kind.ROSTER, "q", null, "win.roster", "Row: quality");
	f("rf.dead", Kind.ROSTER, "dead", null, "win.roster", "Row: dead flag");
	f("rf.lactate", Kind.ROSTER, "lactate", null, "win.roster", "Row: lactating flag");
	f("rf.pregnant", Kind.ROSTER, "pregnant", null, "win.roster", "Row: pregnant flag");
	f("rf.name", Kind.ROSTER, "name", null, "win.roster", "Row: the animal's name");
	f("rf.meat", Kind.ROSTER, "meat", null, "win.roster", "Row: meat quantity");
	f("rf.milk", Kind.ROSTER, "milk", null, "win.roster", "Row: milk quantity");
	f("rf.wool", Kind.ROSTER, "wool", null, "win.roster", "Row: wool quantity");
	f("rf.meatq", Kind.ROSTER, "meatq", null, "win.roster", "Row: meat quality %");
	f("rf.milkq", Kind.ROSTER, "milkq", null, "win.roster", "Row: milk quality %");
	f("rf.woolq", Kind.ROSTER, "woolq", null, "win.roster", "Row: wool quality %");
	f("rf.hideq", Kind.ROSTER, "hideq", null, "win.roster", "Row: hide quality %");
	f("rf.seedq", Kind.ROSTER, "seedq", null, "win.roster", "Row: breeding quality");
	f("rf.cols", Kind.ROSTER, "cols", null, "win.roster", "A roster tab's list of columns (its first is the name)");
	f("rf.colx", Kind.ROSTER, "x", null, "win.roster", "A column's left edge");
	f("rf.colw", Kind.ROSTER, "w", null, "win.roster", "A column's width");
	f("rf.tag", Kind.ROSTER, "CattleId", null, null, "The tag on a tamed animal that links it to its roster row");
	/* Sheep, goats, cattle, pigs and horses (herd bots). */
	f("dir.footsteps", Kind.FOLDER, "sfx/tiles/", null, null, "Footstep sounds (left out of the action recording)");
	f("dir.sheep", Kind.FOLDER, "gfx/kritter/sheep/", "gfx/kritter/sheep/lamb", null, "Sheep and lambs: a name in this folder");
	f("dir.goat", Kind.FOLDER, "gfx/kritter/goat/", "gfx/kritter/goat/kid", null, "Goats and kids: a name in this folder");
	obj("obj.nanny", "gfx/kritter/goat/nanny", "A nanny goat");
	obj("obj.billy", "gfx/kritter/goat/billy", "A billy goat");
	f("roster.goat.tab", Kind.ROSTER, "GoatRoster", null, "win.roster", "The goat tab of the roster");
	f("dir.cattle", Kind.FOLDER, "gfx/kritter/cattle/", "gfx/kritter/cattle/calf", null, "Cattle and calves: a name in this folder");
	obj("obj.cattle", "gfx/kritter/cattle/cattle", "A grown cow or bull");
	f("roster.cattle.tab", Kind.ROSTER, "CowRoster", null, "win.roster", "The cattle tab of the roster");
	f("dir.pig", Kind.FOLDER, "gfx/kritter/pig/", "gfx/kritter/pig/piglet", null, "Pigs and piglets: a name in this folder");
	obj("obj.sow", "gfx/kritter/pig/sow", "A sow");
	f("roster.pig.tab", Kind.ROSTER, "PigRoster", null, "win.roster", "The pig tab of the roster");
	f("dir.horse", Kind.FOLDER, "gfx/kritter/horse/", "gfx/kritter/horse/foal", null, "Horses and foals: a name in this folder");
	obj("obj.mare", "gfx/kritter/horse/mare", "A mare");
	f("roster.horse.tab", Kind.ROSTER, "HorseRoster", null, "win.roster", "The horse tab of the roster");
	f("part.fleece", Kind.OBJECT, "-fleece", null, null, "An animal body part ending in this is its wool (ewe-fleece); gone once shorn");
	f("pose.dead", Kind.OBJECT, "/knock,/dead", null, null, "Animal poses ending in one of these mean it is dead or knocked out (sheep, goats, cattle, pigs, horses: knock; bats: dead, 2026-12-18)");
	f("pose.lift", Kind.OBJECT, "/banzai", null, null, "The character's pose while lifting and carrying an object over its head (a log); a pose ending in this");
	f("act.roster", Kind.ACTION, "croster", null, null, "Opens the Cattle Roster");
	f("roster.sheep.tab", Kind.ROSTER, "SheepRoster", null, "win.roster", "The sheep tab of the roster");
	f("roster.rm", Kind.ROSTER, "rm", null, "win.roster", "Message to a roster tab removing an animal by its id");
	f("item.hen", Kind.OBJECT, "gfx/invobjs/hen", null, null, "A live hen as an item (2x2), in a coop or carried");
	f("item.rooster", Kind.OBJECT, "gfx/invobjs/rooster", null, null, "A live cock as an item (2x2)");
	f("item.chick", Kind.OBJECT, "gfx/invobjs/chick", null, null, "A chick (1x1); it grows into a hen or a cock in the coop");
	f("item.egg.chicken", Kind.OBJECT, "gfx/invobjs/egg-chicken", null, null, "A chicken egg");
	f("item.duckhen", Kind.OBJECT, "gfx/invobjs/duckhen", null, null, "A live duck hen as an item (2x2)");
	f("item.duckdrake", Kind.OBJECT, "gfx/invobjs/duckdrake", null, null, "A live duck drake as an item (2x2)");
	f("item.duckling", Kind.OBJECT, "gfx/invobjs/duckling", null, null, "A duckling (1x1)");
	f("item.egg.duck", Kind.OBJECT, "gfx/invobjs/egg-duck", null, null, "A duck egg");
	f("menu.wringneck", Kind.MENU, "Wring neck", null, null, "Right-clicking a live hen, cock or duck as an item (also inside a coop): gives its dead body, named with -dead (owner's recording, 2026-12-27)");
	f("menu.poultry", Kind.MENU, "Pluck,Clean,Butcher", null, null, "Butchering a dead bird in the inventory, in this order: Pluck gives feathers and a -plucked body, Clean entrails (now and then a tiny brain) and a -cleaned body, Butcher bone and meat (rarely a wishbone)");
	f("item.poultry.parts", Kind.INFO, "-dead,-plucked,-cleaned,feather-chicken,feather-duck,entrails,bone,brain-tiny,wishbone,meat-chicken-,meat-duck-", null, null, "What the Poultry job stores besides eggs, by short item name: -x how it ends, x- how it begins, else the whole name");
	f("menu.memorize", Kind.MENU, "Memorize", null, null, "Right-clicking a tamed animal not in the roster");
	f("menu.slaughter", Kind.MENU, "Slaughter", null, null, "Right-clicking a tamed animal");
	f("menu.shear", Kind.MENU, "Shear wool", null, null, "Right-clicking a sheep with wool");
	f("menu.butcher", Kind.MENU, "Skin,Clean,Butcher,Collect bones", null, null, "Butchering a carcass, in this order; the menu shows the next ones left");
	f("menu.inspect", Kind.MENU, "Inspect", null, null, "Right-clicking a tamed animal: its window with a name box and its stats");
	f("insp.born", Kind.INFO, "Born to ", null, null, "An animal's Inspect window: the line naming its parents, father first");
	f("insp.and", Kind.INFO, " and ", null, null, "Between the father's and the mother's name in the Born to line");
	f("sfx.liquid", Kind.OBJECT, "sfx/fx/water", null, null, "Sound of liquid going in or out: milking into a barrel, pouring a barrel into a cistern; none from a dry animal");
	f("num.hidesize", Kind.NUMBER, "2", null, null, "Squares each way a hide can take (some are 2x2); skinning needs that much room");
	f("herd.products", Kind.OBJECT, "gfx/invobjs/sheephide-blood,gfx/invobjs/intestines,gfx/invobjs/entrails,gfx/invobjs/brain-tiny,gfx/invobjs/meat,gfx/invobjs/bone,gfx/invobjs/foetus,gfx/invobjs/suckmaw,gfx/invobjs/wool-sheep,gfx/invobjs/goathide-blood,gfx/invobjs/wool-goat,gfx/invobjs/billygoathorn,gfx/invobjs/cowhide-blood,gfx/invobjs/animalfat,gfx/invobjs/pighide-blood,gfx/invobjs/horsehide-blood,gfx/invobjs/brain", null, null, "Items the herd bot stores as animal products, also from earlier runs; more are learned in herdproducts.txt");
	f("milk.sheep", Kind.INFO, "Sheepsmilk", null, null, "Sheep milk in a cistern or barrel window");
	f("milk.goat", Kind.INFO, "Goatsmilk", null, null, "Goat milk in a cistern or barrel window");
	f("milk.cattle", Kind.INFO, "Cowsmilk", null, null, "Cow milk in a cistern or barrel window");
	f("info.craftprep", Kind.INFO, "ui/tt/craftprep", "ui/tt/craftprep", null, "Item info the game adds to each item that fits an open recipe; its number is the input's place (0 first)");
	f("info.reserved", Kind.INFO, "ui/tt/reserved", "ui/tt/reserved", null, "Item info on an item being used up by building");
	obj("obj.consobj", "gfx/terobjs/consobj", "A building sign (its window is titled with the building's name)");
	obj("obj.cellardoor", "gfx/terobjs/arch/cellardoor", "A built cellar door in a house: right-clicked, it digs out a boulder until the cellar is done (then it takes the character down)");
	f("name.housedoor", Kind.INFO, "-door", null, null, "End of the name of a house's door seen from inside (stonemansion-door)");
	f("act.build", Kind.INFO, "bp", null, null, "The menu action that starts placing a building (bp, cellardoor)");
	f("house.stonemansion", Kind.INFO, "54,0,16,-60.5,38.5,0", null, null, "Stone mansion: where to stand outside its door (x,y from its middle, turned with it), the door's part number, and the cellar door's place inside (x,y from the inside door, turned with it, and its facing in degrees)");
	f("house.logcabin", Kind.INFO, "27,0,16,-38.5,5.5,0", null, null, "Log cabin: as house.stonemansion (the door part number is the stone mansion's)");
	f("win.cupboard", Kind.WINDOW, "Cupboard", null, "obj.consobj", "A cupboard sign's window: 8 boards");
	f("name.upstairs", Kind.INFO, "upstairs", null, null, "Part of the name of stairs going up inside a house (under dir.arch; gfx/terobjs/arch/upstairs and downstairs)");
	f("name.downstairs", Kind.INFO, "downstairs", null, null, "Part of the name of stairs going down inside a house (under dir.arch; gfx/terobjs/arch/upstairs and downstairs)");
	f("name.cellarstairs", Kind.INFO, "cellarstairs", null, null, "Part of the name of the stairs in a cellar that lead back up into the house (gfx/terobjs/arch/cellarstairs)");
	f("item.travsack", Kind.INFO, "travellerssack", null, null, "The end of a traveller's sack's name: gfx/invobjs/travellerssack in the inventory, gfx/invobjs/small/travellerssack on the belt. Worn in a hand it adds a row and a column to the inventory");
	f("build.orderable", Kind.INFO, "board,wblock,block,stone", null, null, "Building materials a shortage of is ordered by itself (boards, blocks, stone): parts of the item's or its group's name, comma separated");
	f("win.cellardoor", Kind.WINDOW, "Cellar Door", null, "obj.consobj", "A cellar door sign's window: 5 boards, 20 blocks of wood, 1 metal bar");
	f("win.keep", Kind.WINDOW, "Inventory,Belt,Equipment", null, null, "Windows with items that stay open while building (container and craft windows are closed)");
	f("btn.build", Kind.BUTTON, "Build", null, "obj.consobj", "The button on a building sign's window");
	/* "Any" for a sign's material (build.any. and the material's short name): the item group it takes. */
	f("build.any.board", Kind.OBJECT, "gfx/invobjs/board-", null, null, "Any board on a sign: every board's name starts with this (board-kingsoak went into Board)");
	f("build.any.wblock", Kind.OBJECT, "gfx/invobjs/wblock-", null, null, "Any block on a sign: every block's name starts with this (wblock-kingsoak went into Block of Wood)");
	f("build.any.bar-metal", Kind.OBJECT, "gfx/invobjs/bar-", null, null, "Any metal bar on a sign (recording 2026-12-18: bar-tin went into the cellar door's Bar of Any Metal)");
	f("build.any.stone", Kind.OBJECT, "@stockpile-stone", null, null, "Any stone on a sign: the stones known to go into stone piles");
	f("build.any.thatching", Kind.OBJECT, "gfx/invobjs/straw", null, null, "Any thatching on a sign: straw is the only one seen going in");
	obj("obj.thingwall", "gfx/terobjs/thingwall", "A thingwall: fast travel to any village by its Charter Secret");
	f("dir.milestone", Kind.FOLDER, "gfx/terobjs/road/milestone", "gfx/terobjs/road/milestone-stone-e", null, "Road milestones (Travel goes to the road's other end)");
	f("win.milestone", Kind.WINDOW, "Milestone", null, null, "A milestone's window");
	f("btn.travel", Kind.BUTTON, "Travel", null, null, "The milestone window's button that teleports to the road's other end");
	f("win.charter", Kind.WINDOW, "Charter Stone", null, "obj.thingwall", "A thingwall's window: a box for the destination and known destinations");
	f("btn.charter", Kind.BUTTON, "Travel!", null, "obj.thingwall", "The thingwall window's button");
	f("msg.inactive", Kind.INFO, "The destination is inactive", null, null, "The game's message for a wrong Charter Secret");
	f("win.travel", Kind.WINDOW, "Travel", null, null, "Shown with the other side after a trip: its weariness cost; left-click goes, right-click stays");
	f("buff.travelwear", Kind.INFO, "travelwear", "gfx/hud/buffs/travelwear", null, "The Travel Weariness buff (hover: used/maximum (percent))");
	f("act.home", Kind.ACTION, "travel,hearth", null, null, "The action that travels home to the hearth fire");
	f("dir.beds", Kind.FOLDER, "gfx/terobjs/furn/bed-", "gfx/terobjs/furn/bed-sturdy", null, "Beds: a name starting with this (a sturdy bed is bed-sturdy, recorded 2026-12-18)");
	f("menu.sleep", Kind.MENU, "Sleep", null, null, "Right-clicking a bed; the game logs the character out to the character screen at once");
	obj("obj.barterstand", "gfx/terobjs/barterstand", "A barter stand (the market bot reads its offers)");
	f("win.barter", Kind.WINDOW, "Barter Stand", null, "obj.barterstand", "A barter stand's window: 5 slots");
	f("widget.shopbox", Kind.INFO, "Shopbox", null, null, "The slot widget of a barter stand (code the server sends): fields res, num, price, pnum, pq, info, cinfo");
	f("info.written", Kind.INFO, "ui/tt/cn,ui/tt/name", null, null, "Item info lines holding a seller's own text: a present's label, a bill's line");
	f("info.qline", Kind.INFO, "ui/tt/q/quality", null, null, "The item info line holding an item's quality, as the game sends it");
	f("info.coin", Kind.INFO, "ui/tt/coin", null, null, "A coin's mint line in its info (Leaf)");
	f("info.attrmod", Kind.INFO, "ui/tt/attrmod", null, null, "An item's attribute changes: pairs of attribute and value");
	f("market.names", Kind.INFO, "gfx/invobjs/gametime=Token", null, null, "Items shown by the name players use (RES=NAME)");
	f("milk.kinds", Kind.INFO, "Sheepsmilk,Goatsmilk,Cowsmilk", null, null, "Milk kinds a Milk source area can be set to");
    }

    /* Values */

    private static volatile Map<String, String> over = null;

    /* Read once (bots look facts up often); changed only under the class lock. */
    private static Map<String, String> over() {
	Map<String, String> o = over;
	if(o != null)
	    return(o);
	synchronized(GameFacts.class) {
	    if(over == null)
		over = readfile();
	    return(over);
	}
    }

    private static Map<String, String> readfile() {
	Map<String, String> n = new LinkedHashMap<>();
	try {
	    for(String ln : Store.read(FILE)) {
		String[] kv = parse(ln);
		if(kv != null)
		    n.put(kv[0], kv[1]);
	    }
	} catch(RuntimeException e) {
	    /* No file or unreadable: the defaults. */
	}
	return(n);
    }

    /* "key = value" -> {key, value}; null for comments and blank lines. */
    static String[] parse(String ln) {
	ln = ln.trim();
	if(ln.isEmpty() || ln.startsWith("#"))
	    return(null);
	int i = ln.indexOf('=');
	if(i <= 0)
	    return(null);
	return(new String[] {ln.substring(0, i).trim(), ln.substring(i + 1).trim()});
    }

    /* The record key of a gamefacts.txt line, for Sync. */
    static String synckey(String ln) {
	String[] kv = parse(ln);
	return((kv == null) ? ln : kv[0]);
    }

    /* A listed fact's value. */
    public static String s(String key) {
	Fact f = facts.get(key);
	if(f == null)
	    throw(new IllegalArgumentException("No game fact " + key));
	return(s(key, f.def));
    }

    /* Any fact's value, with its default (crop stages: crop.PLANT.stage). */
    public static String s(String key, String def) {
	String v = over().get(key);
	return(((v == null) || v.isEmpty()) ? def : v);
    }

    public static long i(String key) {
	return(Long.parseLong(s(key).trim()));
    }

    public static int i(String key, int def) {
	try {
	    return(Integer.parseInt(s(key, Integer.toString(def)).trim()));
	} catch(NumberFormatException e) {
	    return(def);
	}
    }

    public static double d(String key) {
	return(Double.parseDouble(s(key).trim()));
    }

    /* A comma separated fact as a list. */
    /* Every fact key. */
    public static List<String> keys() {return(new ArrayList<>(facts.keySet()));}

    public static List<String> list(String key) {
	List<String> ret = new ArrayList<>();
	for(String p : (facts.containsKey(key) ? s(key) : s(key, "")).split(","))
	    if(!p.trim().isEmpty())
		ret.add(p.trim());
	return(ret);
    }

    public static Collection<Fact> all() {return(Collections.unmodifiableCollection(facts.values()));}
    public static Fact get(String key) {return(facts.get(key));}

    /* The facts changed from their defaults, as written in the file. */
    public static synchronized Map<String, String> overrides() {
	return(readfile());
    }

    /*
     * Sets a fact (null or its default removes the change). Takes effect for
     * new readers at once in this program, and in the game at its next
     * start.
     */
    /* Window titles learned per object kind by bots (Reach): win.of.SHORTNAME, e.g. win.of.chest. */
    public static final String LEARNEDWIN = "win\\.of\\.[a-z0-9_-]+";

    public static synchronized void set(String key, String value) {
	Fact f = facts.get(key);
	if((f == null) && !key.matches("crop\\.[a-z]+\\.(stage|seedstage)") && !key.matches(LEARNEDWIN))
	    throw(new IllegalArgumentException("No game fact called " + key + " (`!facts` lists them)"));
	/* From the file as it is now (another program, e.g. the Scheduler's
	 * !fact or a game's check, may have changed it), and a fresh map, so
	 * readers never see one being changed. */
	Map<String, String> o = readfile();
	if((value == null) || value.trim().isEmpty() || ((f != null) && value.trim().equals(f.def)))
	    o.remove(key);
	else
	    o.put(key, value.trim());
	over = o;
	List<String> lines = new ArrayList<>();
	lines.add("# Game facts changed after a game update (key = value). Defaults: haven.bot.GameFacts. Read at the game's start.");
	for(Map.Entry<String, String> e : o.entrySet())
	    lines.add(e.getKey() + " = " + e.getValue());
	Store.write(FILE, lines);
    }

    /* Forget the values read, so the next use reads the file again. */
    public static synchronized void reload() {
	over = null;
    }
}
