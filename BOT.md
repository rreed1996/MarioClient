# MarioClient

A Haven & Hearth client based on the official one, with a steel UI theme, a movable HUD and a bot framework.

## Installing

**Windows, nothing installed:** put `MarioClient.exe` (from the `installer` folder) in an empty folder and run it. It downloads Java 21, Apache Ant and the client source, builds and starts the game. Later runs update only when there is a new version.

- `--update` forces a rebuild.
- `--no-launch` doesn't start the game.
- If GitHub can't be reached, the installed client starts. If a build fails, the previous one starts.

**With git:**

1. Install a Java 21 JDK (https://adoptium.net) and Git.
2. `git clone https://github.com/rreed1996/MarioClient.git`
3. Run `Update.bat` (Linux/macOS: `./update.sh`). It pulls, builds with Ant (downloaded into `tools\` if missing) and launches.

# Interface

**Theme.** Black and steel-grey windows, buttons, text fields, checkboxes and sliders, with the HUD artwork recolored to match. Turn it off under Options > Interface settings > "MarioClient UI theme" and restart.

**Movable HUD.** With the theme on, each HUD piece is a module: minimap, map buttons, action menu, main buttons, character, buffs, calendar, hotbars, belt contents, combat view, chat, bot bar.

- Edit mode: Ctrl+Shift+H, `:hud`, or the Edit HUD button.
- Drag a module to move it. Modules snap to screen edges.
- Drag the bottom-right corner of the minimap or chat to resize.
- Right-click a button row or hotbar in edit mode to turn it vertical.
- "Reset all" restores the default layout.

Positions are saved as fractions of the screen, so the layout holds when the resolution changes.

**Saved accounts.** The login screen lists every account saved with "Remember me" at the left edge.

- Click a name to log in as that account.
- The x beside a name forgets that account's saved login.
- Eight names show, the rest scroll.

**Custom settings** (Options > Custom settings, or `:view`):

| Setting | Key | Notes |
|---|---|---|
| Night vision | Ctrl+Shift+N | brightness slider |
| Object boxes | Ctrl+Shift+X | collision footprints on the ground |
| Hide objects | Ctrl+Shift+V | houses, walls, trees, bushes, boulders as flat boxes |
| Crop stages | | circle per crop, see below |
| Simple crops | | one plant per tile |
| Item numbers | | count and quality: corner, size, color, color rules |
| Performance | | no ground clutter, no weather, view distance |

Keys can be changed under Options > Keybindings > MarioClient.

Crop stage colors: red = just planted, yellow to lime = growing, blue = seed stage (carrot 3, turnip 1, leek 2), green = ripe, grey = final stage unknown.

# Bots

Source is in `src/haven/bot/`, scripts in `src/haven/bot/scripts/`.

## Bot bar

A column of buttons at the left edge, one per category (Storage, Farming, Travel, Tools). A category opens a row of its bots.

Every bot and category has its own pixel art icon (`src/haven/boticons/NAME.png`, made with PixelLab). An icon name with no picture there is drawn in code.

- Bots without settings start at once. Others open a Run box with the job line; replace the words in capitals or click an area name, then Run.
- Right-click a bot for its settings form.
- "Add to bar" in the Run box saves the job as a button of its own.
- While a bot runs, a gear shows at the end of the bar. Hover for status, click to stop.
- Drag a bot onto an empty hotbar slot to run it from there. Right-click the slot to clear it.
- Tools > Organize bots rearranges categories and bots. Layout is in `~/.haven-bot/botbar.txt`.

The full bot menu opens with the Bots button under the portrait, Ctrl+Shift+B, or `:bot`.

## Setting up a base

1. Open Waypoints... in the bot menu, tick "Record a route" and walk your usual paths, including through doors, stairs and mine holes. A new waypoint is dropped every 5 tiles, linked to the one before. Separate routes don't join by themselves: link them by hand (see "Waypoints by hand" below).
2. Save places: type a name, press "Save place".
3. Draw areas: Areas..., new-area button, drag a rectangle on the map. For each area set:
   - **Roles**: Crop (with the crop name), Storage, Overflow, Dumping zone, Swill, Water source and so on.
   - **Put**: items brought here. **Take**: items fetched from here. Drop items on the panel or type names.
   - The badge on a Put item switches between containers only and containers plus stockpiles.
   - Double-click an item to turn it into its item group and back: a whitebeam board becomes **Any board**, which takes boards of every wood. The group is the item's name up to the last dash; the tooltip lists the items seen so far that it takes. Items without a dash are grouped by the pile they go into instead: granite and soapstone become **Any stone** (stone kinds come from a game fact and are learned as bots stockpile and dig them). Items with neither have no group. The same works in the Dump and Swill lists, the Scheduler's Areas tab and Discord (`put `herd kind=sheep|goat|cattle|pig|horse do=all|add|milk|shear|cull pen=AREA` looks after the sheep in a Sheep pen area, the goats in a Goat pen area, the cattle in a Cattle pen area, the pigs in a Pig pen area or the horses in a Horse pen area (the nearest, or `pen=`). The bot menu has a button for every job together (Tend sheep, Tend goats, Tend cattle, Tend pigs, Tend horses) and one for each job. They all work the same as sheep, except that cattle, pigs and horses have no wool, so they are never shorn, and pigs and horses are not milked; below, "sheep" stands for any of them. any board`).

   - Groups from recipes: when a craft window is open, the game marks each carried item that fits an "Any ..." input (Any String). The client learns those items into that group. Type `any string` in a Put or Take list to use it. Bots tab of Custom settings, **Item groups...**, lists what each group has learned and removes a wrong item. A recipe group with the same name as a pile group (Any stone) is the same group.
   - The game sends every meat as one item. Here each kind is an item of its own (Raw Horse, Horse Bollock, Raw Beef), listed once the client has seen it. Double-click turns one into **Any horse meat**. Plain meat, as in lists made earlier, is **Any meat** and takes every kind; remove it from a list to keep only the kinds named there.
   - **Any fresh hide** takes every fresh hide and skin (cattle, sheep, goat, pig, horse, wild animals), not dried ones. It counts as one item, so a stockpile Storage area can hold them all. Double-click a fresh hide to turn it into the group.
   - A list never holds a group and its own items: adding Any board removes the single boards from that list, and an item learned into a group later is removed from every list holding the group.

Areas are shared by all characters and work out of render range. The minimap must be enabled.

## Jobs

A job is one or more steps separated by `;`:

    farm area=field ; deposit

Add `continue` to a step to go on if it fails.

| Bot | Arguments |
|---|---|
| `goto` | `to=NAME` |
| `deposit` | `mode=bulk/quality keep=a,b only=a,b dry=yes` |
| `fetch` | `item=NAME count=N mode=bulk/quality` |
| `store` | `storage=AREA items=a,b keep=x,y containers=chest,crate` |
| `sortq` | `item=NAME keep=N storage=AREA` |
| `farm` | `area=NAME crop=NAME stage=N replant=seeds/produce/any extras=store/leave whole=yes/no recheck=60` |
| `farmall` | `seeds=AREA ripe=all/field/any extras=store/leave recheck=60` |
| `farmq` | `field=AREA seeds=AREA crop=NAME extras=store/leave stage=N` |
| `manage` | `quality=AREA,AREA dry=yes` |
| `tidy` | `net=NAME dry=yes` |
| `boards` | `count=N wood=any/NAME logs=AREA` |
| `stone` | `count=N stone=any/NAME area=AREA` |
| `clear` | `area=AREA drop=no/yes` |
| `trees` | `area=NAME do=all/harvest/plant/prepare/plan` |
| `feed` | `threshold=LITRES water=yes/no` |
| `calibrate` | `reset=yes/no quick=yes/no cycle=yes/no` |
| `gamecheck` | `open=yes/no range=40 fix=no/yes` |
| `scenario` | `id=N` or `name=NAME` |
| `plants` | |
| `recipes` | `do=all/learn/walk/new area=NAME only=TEXT relearn=yes/no thorough=yes/no` |
| `plow` | `area=NAME times=N` |
| `selftest` | `only= pause=3 area=` |
| `footprint` | |
| `harvest` | old harvest bot, use `farm` |

### deposit

Empties the inventory into the areas whose Put list matches each item.

- Order in an area: barrels (bulk items), containers, then stockpiles if the badge allows.
- Every container opened to store in has its loose items and part stacks combined into full stacks, before and after storing. Each item keeps its quality. Seeds are never combined. How many of an item fit in a stack is learned by one try and kept in `stacksizes.txt`, so no later run tries that item again. `manage` does the same in every container it opens, and `tidy` in every container of the area once the strays are out.
- No area, or area full: nearest Overflow area.
- Items on the dump list (Custom settings > Bots) go to the nearest Dumping zone. A dump entry can have a quality cut-off; copies below it are always dumped.
- Swill-list items that don't fit go to the swill trough before overflow.
- `mode=quality` stores lowest quality first and skips barrels.
- `only=` limits it to some items, `dry=yes` only prints the plan.

### fetch

Takes an item from the nearest area listing it under Take (or Put if none): barrels, containers, then stockpiles. No count means as many as fit. `mode=quality` skips barrels and takes the best first.

### farm

Bulk farming for field crops. See CROPS.md for the crop groups.

- Harvests ripe plants, storing in trips when 5 inventory squares are left.
- Picks up and stores ground items (straw, fibres), or leaves them with `extras=leave`.
- Extras (what a harvest gives that is not replanted: radishes, crying onions) are dropped at once so they take no room. With `extras=store` they are picked up at the end, which stacks them, and stored.
- Lettuce, watermelon, pumpkin go in trips: as many heads as fit are picked up, all Split or Sliced, the seeds stored, then the leaves, slices or flesh. With `extras=leave` those are dropped right after each Split or Slice.
- Replants every free plowed tile, fetching what is missing, until the field is full.
- `whole=yes` (default) waits until the whole field is ripe. In a scheduled run it then asks the Scheduler to check again after `recheck` minutes.
- `stage=N` adds a harvest stage for carrots, turnips and leeks.
- The crop comes from the area's Crop role or `crop=`.

### farmall

Bulk farming of several fields of one crop. The fields are every field that names the seed area (`seeds=`) under Seeds from.

1. Field by field: harvest it, store the harvest and everything it gave (straw, fibres, slices).
2. Then replant one field at a time, each in full, with the best seeds in storage. The seed area keeps the best of every field's harvest.

- `ripe=all` (default): no field is harvested until every field is fully ripe. Empty tiles are still replanted. In a scheduled run it asks the Scheduler to check again after `recheck` minutes.
- `ripe=field`: only the fields that are fully ripe are harvested.
- `ripe=any`: every ripe plant in every field.
- A field that can't be fully replanted is reported, and the next field is still replanted.

### farmq

Quality farming, meant to run on a schedule at the interval set in the Scheduler (commonly about 2 hours, see CROPS.md). Harvests the ripe tiles of a quality field, stores the seeds unmerged in containers, and plants one tile from the best. Details in CROPS.md.

### manage

Storage upkeep. `swill` is an alias.

1. Put items above their keep amount are moved, lowest quality first, to a Storage area, else swill (if on the Swill list), else the Dumping zone (if on the dump list), else Overflow.
   - A bulk area with no typed keep amount keeps what the fields that name it under Seeds from need (plowed tiles x 5 seeds or 1 produce).
   - A bulk area with chests keeps the best of the item in its chests instead, the barrels included, and empties the barrels (see "Best kept in chests" in CROPS.md).
2. Storage areas over an item's limit are trimmed the same way. Barrel areas empty their lowest-quality barrel; stockpile areas are cut down to their pile limit.
3. Quality seed chests (`quality=`, default all): close piles are merged, each chest is brought down to half full (or the area's Fill %) and packed.
4. Empty barrels in the Drinking hubs are filled with milk, nearest hub first.
   - First the hub's milk is put into as few barrels as possible, any kind together: the barrel holding least is carried to the fullest one with room and poured, the rest into the next one. A carried barrel is never clicked on another once empty, as it would take that barrel's milk.
   - Each barrel is carried to the Milk source cistern holding the most milk, filled there and put back where it stood. The next barrel goes to whichever cistern holds the most then, so they go down evenly.
   - Only an empty barrel is ever taken to a cistern. It is checked before lifting and again just before the cistern, so nothing pours into the cistern's milk. A barrel holding anything is left alone.
   - Water barrels and barrels already holding milk are not touched.

`dry=yes` reports without moving anything.

Stockpile areas are counted without opening every pile, so packed areas work too:

- Once the pile's looks are learned (by storing, or the calibrate bot), piles are judged as full, empty (one item) or partly full by how they look. Only partly full piles on the edge are opened, plus one full one the first time, to learn how much a pile holds.
- The log and #information show the range the area holds, for example "Boards: 120–140 boards in 12 piles (11 full)" (one line in the run's Manage inventory post). While the looks or the pile size are still unknown, only the number of piles is given.
- Piles it can't reach are listed as not reached, never counted as empty.
- With a keep amount, nothing is cleared while only the number of piles is known.

At the end the log lists what went to swill and what went to the dump: each item with how many and its lowest and highest quality. The same list is posted in #information as one post per run (with the pile counts and the cisterns' total), headed by the items moved out and the season, its day out of its length and the game time ("📅 Summer, day 12 of 105, 14:35 game time"; posted on every run, also when nothing moved). Season lengths are the game fact `cal.seasondays` (30,105,30,15).

### tidy

Still being built: it is not in the client yet.

Walks every waypoint of one route network (`net=NAME`, else the network the character stands in) and finds a home for what is out of place around each, up to 40 tiles from the waypoint.

- Containers first. In a containers Storage area: the items not on its Put list, or outside its quality range. In containers outside every area: every item. Containers inside any other area are left alone.
- An item is taken out only when an area of the network takes it at its quality. It is stored the way `deposit` stores it, in its own areas only.
- Then liftable objects: an empty one of a known kind standing outside every area is carried to the nearest Storage area of the kind "liftable objects" that lists it, and set down as tightly as it fits (from the side away from the open side). The first kind is Empty barrels; a barrel holding anything is never moved. The kinds an area keeps are tick boxes under its Storage kind.
- Storage areas of the kind "liquids" (barrels and cisterns of one liquid or flour, named in the area's "Holds" setting) are left alone: nothing is stored in them and their barrels are not reported.

### Garden pots (`pots count=N`) and Brazier refill (`lighting`)
- Areas: Kiln (the kilns), Potter (the potter's wheel; clay stockpiles in it are used first, else areas listing clay under Take), Fuel (stockpiles of one fuel, chosen in its settings: Branches, Coal, Blocks of wood; only branches are tested), Lighting (a brazier and a torch post), Garden (plant, gaps and offsets like a Construction area, drawn on the map while its settings are open).
- `pots count=N`: N is the pots still to set down in the Garden areas; with no count the job walks to every Garden area first and wants as many pots as they have free spots (recounted every run, follow-ups too). A run opens every kiln; finished pots are carried to a Garden area one at a time (a click on a pot in the Kiln window lifts it) and set down on a free grid spot, far side first; areas pots were ordered for come first. No free spot: they stay in the kiln and an alert is sent. What is still missing after the pots in the kilns is shaped at the wheel (10 clay each, one craft at a time) and loaded 4 to a kiln that isn't burning. Each loaded kiln is fuelled to 75% (23 branches; with too few branches in storage the `branches` job is run inside the pot job for what this kiln and the kilns still to feed are missing; no more tries once one brought nothing) and lit with the torch: off its post, lit on the brazier (firebrand from 2 branches only if the brazier is out), used on each kiln, put out in the inventory, hung back.
- On arriving at a Garden area, pots standing in it more than 1 unit off a grid spot are lifted and set down on the nearest free spot (planted ones too).
- It never waits for a kiln. With pots firing it asks for a follow-up run when the firing should be over (read off the pots' progress, else 110 minutes); the follow-up brings them and refills the kilns, until the count is reached. A follow-up of an order run runs as the same order (recheck.req sixth column), so its pots count.
- Orders: the Garden area's settings have "Produce N garden pots" (item Garden pots, `gfx/invobjs/gardenpot`). The Scheduler needs an order script for Garden pots with job `pots`.
- `lighting relight=yes`: every Lighting area's brazier gets coal until it takes no more (8 carried, leftover back on its pile); one found out is lit with a firebrand. A plain job for a daily scenario.

### Flour mill (`mill dry=yes`)
- Areas: Flour mill role (the milling machine and one empty barrel), Granary role (the granary; its settings hold the barrels of Wheat, Barley and Millet Flour to keep, 20 in all), and one barrels Storage area per grain with "Feeds the mill" ticked (the queue; its Put item is the seed).
- Surplus seed goes into a queue like into any Storage area while its barrels have room. Quality seed jobs and the quality chest trimming never store in a queue.
- A run never waits. Mill still grinding: nothing is touched and a follow-up run is asked for in 15 minutes (8 in a row at most, then an alert).
- Mill with finished flour: the Mill area's barrel is filled at the mill (right-click while carried), carried to the granary and put into the slot naming that flour, else the first empty slot, until the mill is empty; the barrel goes back where it stood. A slot's Empty button is never pressed.
- Mill empty: the granary is read; for the flour furthest below its amount whose queue exists, the missing seed is taken from the queue barrel and put into the mill one stack at a time (50 seeds make 5 kg), rounded down so the amount is never passed. A follow-up run is asked for when the load should be ground (7 minutes per 100 kg, plus 5).
- A different grain never goes in while the mill holds flour or grain.
- After a click on the mill or the granary the answer is waited for while the character walks and 6 s more once it stands still. A flour run that stops with flour still in the mill asks for a follow-up in 15 minutes, unless the granary had no room.

### Collect honey (`honey dry=yes`)
- Fields with "Beehives here" ticked are visited; hives inside the field or within 3 tiles of it count. A hive has honey when its marker has the honey bits (39 full, 6 taken).
- The barrel comes from a liquids Storage area whose Holds names honey: one part full of honey first, then empty ones. It is carried, each hive right-clicked (5 l), the hive's look changing is the cue, waited for as long as the character is still walking to it. Standing still with the hive unchanged means the barrel is full: it goes back where it stood and the next is fetched.
- Wax is left in the hives.

### Press grapes (`press dry=yes`)
- Areas: the Wine press role round the press (with a free tile for a barrel), a liquids Storage area whose Holds is Grapejuice, and the Grape juice feed role on each Storage area the grapes come from (Grapes under Take).
- A barrel with room is carried from the juice storage to the press and set down beside it: one part full of juice first (fullest first), then empty ones. A barrel within 0.2 l of 100 l is never lifted.
- Grapes are taken only from Grape juice feed areas, nearest first, leaving inventory squares for a load's seeds.
- A load is up to 25 grapes, moved into the press window one at a time, then the Press button. Each grape takes about 2 s and leaves "5 seeds of Grape" in the press; everything but grapes is taken out before the next load.
- After two loads (50 grapes, 10 l) the barrel is lifted, the press right-clicked with it and the barrel set down and read. Only as many grapes are pressed as the barrel has room for, at 0.2 l a grape.
- At 100 l the barrel goes back where it stood and the next is fetched. Juice the press keeps because the barrel filled up goes into the next barrel first.
- It stops when every barrel is full or the feed areas give no grapes. Seeds go to Storage, swill or the dump as usual; what nothing takes is dropped.
- The press's state number: 4 items inside, 2 juice to draw, 1 pressing.

### Make vinegar (`vinegar dry=yes`)
- Areas: the Vinegar fermentation role round the containers the buckets are kept in (with a free tile for a barrel), a liquids Storage area whose Holds is Vinegar, and the one whose Holds is Grapejuice.
- Every container of the fermentation areas is opened and its buckets read: empty (`bucket`), vinegar (`bucket-vinegar`), anything else is still aging. A filled bucket's info names its litres.
- Vinegar: a vinegar barrel with room (fullest first) is carried over and set down two tiles or more from the container. Each bucket of vinegar is taken on the cursor and used on the barrel; the bucket turning empty is the cue. A bucket holding more than the barrel has room for is not poured into it.
- Juice: buckets are filled only for the room the vinegar barrels have beyond the vinegar and juice already in buckets, 10 l a bucket. The least full juice barrel holding 10 l or more is carried over; an empty bucket used on it fills up, and is laid back to age.
- A filled bucket can't lie in the character's inventory. After its use on the barrel the bucket goes into a hand slot, the container is opened, and it is laid back in the square it came from. Both hands are emptied into the belt before the first bucket.
- Barrels go back where they stood. Never uses an empty bucket on a vinegar barrel (it would take vinegar out).

### Fill liquid storage (`liquids area=NAME dry=yes`)
- Works through every Storage area of the kind "liquids" whose "Holds" is set (one area with `area=`). Milk and water so far.
- Water: each empty barrel is carried to the well of the nearest Water source area, held to it until the well is ready again, and set down where it stood. The Water source's own barrel is left alone.
- The recipe walk also visits Granary areas: one stack is taken from each slot (Take with nothing carried), shown to the recipes from the inventory, and put back by right-clicking the slot with the stack held.
- Each completely empty barrel is lifted, carried to a Milk source cistern whose window names exactly the area's content, filled with a right-click while carried, and set down where it stood.
- A barrel holding anything is never taken. A cistern holding less than a whole barrel (100 l) is passed over. Cisterns are read once, before the first barrel is lifted (a click while carrying would fill).
- Every filled barrel is read after it is set down; if it holds something else than the area does, an alert goes out and the job stops.
- Nothing is ever dumped: no Dumping zone, dump list, swill or Overflow. What has no home stays where it is. What turns out to have no room goes back where it came from, and that kind is left alone for the rest of the run.
- Loose items on the ground are ignored. Filled barrels that don't belong in a Storage area are only reported.
- Water skins and the like are never moved. `dry=yes` lists what would move where.

### boards

Saws `count` new boards from the logs in a Logs area (the nearest, or `logs=`) and stores them.

- `wood=any` saws every log; `wood=larch` only larch logs (logs are named `WOODlog`, boards `board-WOOD`). In the Run box and the Scheduler's form, Wood is a list of the kinds the client has seen in the game.
- Puts on a saw from the belt or inventory if none is worn.
- Each trip saws as many boards as fit in the inventory (1x4 each), one less as a margin for lag, then stores them like `deposit`.
- Boards of different woods share a pile: when every board carried is to be stored, one Shift click puts them all in.
- A log is sawn until it is gone; only then does it move to the nearest next log.
- In an order run it never saws more than the board storage takes: per Storage area listing boards, the free space in its piles plus new piles up to its most stockpiles and only as many as fit on its free ground, and no more than its Limit (whichever is less), one less for lag. The piles are read at the start and after each storing; when full it stops ("the board storage is full") and the order waits for the next window. Areas without either setting don't cap it.
- Stops at `count`, or when the logs run out; a summary goes to #information, ending with the logs left in the Logs area as last seen ("Logs left in LogArea: 6 (4 pine, 2 larch)").
- Order runs report what they have stored after each storing trip: the Orders tab and `!orders` show "35 (+14 this run)" while it runs.
- Anything else that comes in while sawing (a Wondrous Woodshaving and the like) is stored like `deposit`, Overflow included, and dropped only if nothing takes it.

### trees

Tree farming in areas with the Tree farm role.

- Give an area the Tree farm role. In its role settings (the gear button in the Areas window), pick its tree kind from the Tree menu, set two gaps, and the side trees are felled from (the N/E/S/W button; north if not set). The Logs button says what happens to a felled tree's logs:
  - Store, else drop (the default): stacked in a Logs area while one has room, else sawn into boards where they lie and the boards dropped.
  - Store (wait for room): a tree is felled only when a Logs area has room for its logs. For trees grown for their wood.
  - Drop: always sawn into boards and dropped, the blocks left on the ground. For trees grown for what they give (leaves, fruit), so the spot is replanted without waiting for log room. Needs a saw on the belt.
- The Tree menu, and the Wood menu of Logs and Log recovery areas, list the kinds of tree and bush the client has seen in the game. A kind not in the list yet: walk near one and it is added. The Wood menu also has "Any wood".
- A gap is the number of empty tiles between two trees: one for east-west, one for north-south. The gap across the felling side is at least 1, so the tile the character chops from stays free.
- The edge tiles of the area always stay empty. An area one tile wide is planted along its length, without its two end tiles.
- `trees do=plan` reports the grid: how many spots, and which are empty, growing, fully grown or hold a stump.
- `trees` (the same as `do=all`) harvests, plants, then prepares:
  - Harvest: every fully grown tree of the kind, nearest the falling side first. Until a tree has given a seed, only its seed option is taken (Pick seedpods on a plane); a tree with no seed to take is left alone. For a kind other than plane, pick its seeds or fruit by hand once from a grown tree, after a pot has been planted with them, so the bot learns which option gives them. After that every option on its menu but Chop is taken (branches, bark, seeds...). Seeds go to the Quality seeds areas that list them, the rest is stored like `deposit`. What no area takes, Overflow included, is dropped where the character stands, except seeds: the run stops instead. Seeds are the items the bot learned to plant a tree with, winter fruit, and items named like seeds.
  - A tree is felled only when it has given at least one seed and seeds of its kind are in the Quality seeds storage. With Logs set to Store (wait for room), a Logs area must also have room for its logs. Otherwise it is only gathered from.
  - It is felled with the character touching the trunk, so it falls the other way. First a side whose landing line is clear of anything solid, the farm's felling side first. With wide gaps (5x5) most trees fall clear. If none is clear, it is felled from the farm's side as before, the farm's own trees not counted. A tree whose line still holds something solid (a wall, a pile, a container, a log) is not felled, and the summary says why. The trees nearest the falling side go first. The stump is removed with a shovel (put on from the belt), the blocks are picked up and stored, and the logs are stacked in a Logs area.
  - Logs: in a Logs area set to the kind, else one set to any wood. They are laid touching, in rows from the side away from the farm, facing whichever way fits more. A log kind not measured with `footprint` takes the plane log's size (logs are all one size), except the Mirkwood log, which needs its own.
  - The bot remembers where each felled tree's logs came to lie, and collects them from there. No fallen logs area is needed.
  - Logs and blocks of the kind are also collected from the other Log recovery areas (set to the kind, or any).
  - Stumps on the grid are removed even without felling, so the spot can be replanted.
  - A grown tree that gives no seed for two weeks outside winter is reported on Discord.
  - Plant: sprouted pots of the area's kind are taken from the herbalist tables and planted on the empty spots, from the north-west. Empty pots go back to the Tree pots containers.
  - Prepare: one pot per spot still empty and not already on its way in a table. Each pot gets 4 soil or mulch, 1 l of water and one seed, then goes into a table (4 pots to a table).
  - It prepares only as many pots as there are spots, empty pots, table room, soil, seeds and water for, and says which of these held it back.
  - Soil and seeds are used best quality first, from containers and compost bins alike.
  - A pot whose sapling has died is emptied and used again.
- Pots sprout in about 85 minutes and die after about a day in the table. After preparing pots, a planting run (`trees area=NAME do=plant`) is set for when they sprout:
  - In a scheduled run, the Scheduler gets a one-time run (said on Discord, deleted after it runs).
  - Started by hand, a one-time entry goes in the bot menu's schedule. The client must stay on for it.
  - If the pots haven't sprouted yet, it tries again every 15 minutes, for up to 12 hours after seeding. Then a Discord alert.
  - After planting, it fills new pots for the spots still empty, with the table room and pots it just freed, and sets the next planting run.
- What it needs: Tree pots (containers with the empty pots), Tree soil (containers with mulch), Tree water (a barrel of water, or a well with a barrel), Herbalist tables, and a Quality seeds area that lists the seed in Put or Take.
- Water: barrels of water in the Tree water areas first. When they run dry and a Tree water area has a well, a barrel there (empty or holding water) is carried to the well, filled and put back.
- Compost bins: an area with both the Compost and the Tree soil role is a mulch source. The pots take mulch straight from its bins.
  - The Compost role has a Worms field in the role settings (gear button in the Areas window): the earthworms left in each bin. The rest are taken out and stored like `deposit`, or dropped if nothing has room. Empty: worms are left alone.
  - After the pots, more mulch is taken out of the bins only as far as an area (not Overflow) whose Put takes mulch has free squares, in as many trips as it takes. Mulch can't go back into a bin.
    - To keep the bins producing, make an area over containers with the Tree soil role (not Compost) and mulch in Put. The pots take from it too.
- `!report trees` charts the days from planting until each tree was first seen fully grown, per kind. A tree is seen grown on a `trees` run (harvest or plan).
- It learns which item plants which tree from the pots themselves. For a new kind, fill and plant one pot by hand first.
- Needs an axe and a shovel on the belt. The bot puts the right tool in the hand itself before each job (axe to chop, shovel for stumps) and puts the other back in the belt.

### Arrival waypoint of an area

Every route into an area ends at its arrival waypoint, from wherever the bot starts.

- It is saved by itself the first time the area is loaded: the waypoint its yellow line goes to.
- To choose it yourself, stand where routes should end and press "Set waypoint" in the area's gear window (Arrival). A waypoint set this way is never replaced by the automatic one.
- Set waypoint links the new waypoint to the closest waypoint within 4 tiles, only that one. If there is none, the gear window says so in red: set it from another spot, or link it by hand in the Waypoints window. If it picked the wrong one, remove it and set it again.

### Waypoints by hand

The Waypoints window (bot menu, Waypoints...) holds Record a route, Show routes and Clear routes, and:

- **Add waypoint**: a new waypoint where you stand, with no links.
- **Link from here**, then walk to the other waypoint and **Link to here**: a link between the waypoint closest to you at each end (within 5 tiles). The first one turns blue on the map until it is used or you press Cancel.
- **Unlink from here** and **Unlink to here**: the same, taking a link away.
- **Remove closest**: two clicks. Removes the waypoint closest to you (within 5 tiles) and its links. Doors, stairs and ladders are kept. A route through it comes apart.
- Only links (white lines) join waypoints. Waypoints close together aren't joined unless linked.

### Route networks

Waypoints are grouped in networks: the main base one, another base another, the wild and the market others again. All routes recorded before networks are in **Home**.

- The drop-down at the top of the Waypoints window picks the network every button works on: recording, Add, Link, Unlink, Remove closest and Clear routes (which empties only that network).
- **+** makes a network, **Rename** renames it, **Delete** (two clicks) removes it and everything in it. The last network can't be deleted.
- **Show routes** draws the chosen network. Tick **all** to see the others too, dimmer.
- **Charter Secret**: the secret a thingwall takes to reach this network (its village's). Set it on the network you travel *to*. Empty: not reached by thingwall.
- Every job has a **Route network** setting (`net=Home`): it then plans only over that network's routes and uses only its areas. An area belongs to the network of its arrival waypoint, else of the nearest waypoint.
- Networks are joined by links (through a gate), roads and thingwalls:
  - **Gates**: a closed gate standing across a route leg is opened with the key the character carries, walked through and closed behind. "You lack the key" stops the job.
    - A gate up to 2.5 tiles off the leg counts, so a gate built after the route was recorded is used without recording it again.
    - Two gates on one leg (an airlock) are passed one after the other.
  - **Roads**: while recording, use the milestone's Travel. The road is saved like a door, the way it was travelled.
  - **Thingwalls**: give the area around a thingwall the **Thingwall** role. From that network a job can travel to any network with a Charter Secret.
- **Go to** with **Onto network** (`goto network=Market`) travels there: the client works out the way, or list your own in **Networks on the way** (`via=Home;A;B;Market`). Before each road or thingwall trip it reads the cost from the game's window and cancels if it would use up the Travel Weariness. Any failure on the way: the character travels home and #information says what failed.
- A trip home or a thingwall jump during recording isn't saved as a step: stop recording, pick the next network, and record on from where you landed.

### Open side of a storage area

Areas that hold piles or set-down things (Storage, Overflow, Dumping zone, Logs, Butcher area) have an "Open side" button in their gear window.

- Set it to the edge things are brought in from (N, E, S or W). New piles and logs then fill the area from the far edge toward that side, placed from it, so the area stays neat whichever way a job comes from. Logs lie with their long way across the way in.
- "-" (not set): the side the character comes in from at that moment.
- With areas shown on the map, small arrows along the open edge point into the area.

### blocks

Chops `count` new wooden blocks from the logs in a Logs area (the nearest, or `logs=`) and stores them.

- `wood=any` chops every log; `wood=maple` only maple logs (blocks are named `wblock-WOOD`). Wood is the same list as for `boards`.
- Puts on an axe from the belt or inventory if none is worn.
- Each trip chops as many blocks as fit in the inventory (2x1 each), one less as a margin for lag, then stores them like `deposit`. A log gives about 39 blocks.
- Blocks of every wood share a pile (80 blocks a pile). In an area's Put list, double-click a block for "Any block".
- A log is chopped until it is gone; only then does it move to the nearest next log.
- In an order run it never chops more than the block storage takes, the same way as `boards`. Order "Any block" or one wood ("Block of Maple") and set the order's job to `blocks`.
- A Cruel Splinter or anything else that comes in while chopping is stored like `deposit`, Overflow included, and dropped only if nothing takes it.
- Stops at `count`, or when the logs run out; a summary goes to #information with the logs left.

### branches

Makes `count` new branches from wooden blocks and stores them.

- Blocks are taken from the areas that list them under Take, nearest first, then from those that list them under Put: containers first, then stockpiles.
- `wood=any` takes any block. `wood=maple` takes only maple blocks, and only from areas whose list names that block itself, never from an "Any block" area.
- Each block is split from its item menu (Split) in the inventory. No tool is put on.
- Each trip takes only as many blocks as their branches have room for (5 squares a block, one kept free), then stores the branches like `deposit`.
- A block gives several branches, so the run may end a few over `count`.
- Blocks that were fetched but not split are put back where blocks go at the end.
- In an order run it never makes more than the branch storage takes, the same way as `boards`. Order "Branch" and set the order's job to `branches`. An order to fill the storage works too.
- Stops at `count`, when storage has no more blocks, or when no branches came from a block three times in a row; a summary goes to #information.

### build

Builds the building signs it finds, from the materials chosen for them.

- Choose the materials first: Scheduler, Orders tab, **Construction groups...**. Every material a building sign has asked for when opened (Board, Block of Wood, Thatching Material...) is listed on the left. On the right, add the items to use for it, each with a share. The shares must add up to 100%.
- 50% straw and 50% tarsticks on a sign needing 50 thatching gives 25 of each. An odd one goes to the item listed first. The shares set the building's colours.
- **Add Any** instead takes any kind of that material storage has: Any board, Any block, Any stone, and straw for thatching. The colours then come from whatever kinds it finds. Metal bars have no Any yet.
- The bot goes to the signs it found before, then to each area in `stops=` (names separated by `;`) and builds the signs it sees there. New signs are remembered (`buildsigns.txt`) with what it has put in.
- Signs are placed by hand. The bot only builds signs it finds.
- For each sign it fetches what is still missing, in the sign's order of materials, as much as one bag holds, from the nearest areas listing each item (Take, then Put). Then it presses Build and waits until the bag holds nothing more the sign takes, and goes for more.
- Before building it puts away what the sign shouldn't take: more of a chosen item than planned, and other items of the same kind (spruce boards when king's oak is chosen). It closes craft windows (an open recipe holds back the items it needs) and container windows, so only the inventory is used.
- A sign with a material that has nothing chosen is skipped. When storage runs out of an item, what there is goes in and the sign is left unfinished. Both send a message to #information, and so does a finished building.
- `count=N` stops after N finished buildings. Order "Buildings" with an order script running `build`.
- `patrol=NETWORK` (Network to patrol) visits every waypoint of that route network, nearest next along the links, and builds the signs it sees at each.

### market

Reads every barter stand of a market and saves its offers.

- Set up the market's route network first (Waypoints window): waypoints along every row of stands, and the Charter Secret if it is reached by thingwall. See Route networks.
- `market=NETWORK` (Market network): if a waypoint of that network is within 10 tiles, the character is already there. Otherwise it travels there through gates, roads and thingwalls (`via=` for your own way).
- It visits every waypoint of the market's network and reads each stand within `reach` tiles (default 5) once a run.
- Each slot saved: the item, its quality, stats, the seller's written lines (a present's label, a bill's line), how many are left, and the price: payment item with its mint, how many, and the lowest quality accepted. A sold-out slot keeps its price and when it was last in stock. The Token is shown as Token.
- A stand it can't get to keeps its last offers with "Not able to reach for updated information" and goes on the list of stands not reachable. A stand gone from its spot is deleted with its offers.
- Any failure on the way: the character travels home, #information says what failed, and the schedule is paused (`!resume N` turns it back on).
- The character stays at the market: schedule it in the Scheduler, and the next run starts there.
- Results: `!market ITEM` in Discord, `!market unreachable`, and Bots tab of Custom settings, Market... Offers are kept in `market.txt`, part of the shared setup.

#### The market website

A public page listing the offers, served free by GitHub Pages from this repo's `docs/market` folder. Its data comes from a second, separate Supabase project (not the shared-setup one), which anyone can read and only your client can write.

1. Make a new free Supabase project for the market. In its SQL editor run:
   ```sql
   create table public.stands (key text primary key, market text not null, loc text, read_at timestamptz,
                               unreachable boolean default false, slots jsonb);
   alter table public.stands enable row level security;
   create policy "anyone can read" on public.stands for select to anon using (true);
   grant usage on schema public to anon, service_role;
   grant select on public.stands to anon;
   grant all on public.stands to service_role;
   ```
2. In the client: Bots tab of Custom settings, Market..., Website: paste the project URL and its **secret** key (sb_secret_...), then Save and send all. The key stays on this computer. From then on every stand the bot reads is sent, and a stand gone from its spot is taken off.
3. On GitHub, edit `docs/market/config.js`: put in the project URL and its **publishable** key (sb_publishable_..., read-only). Never the secret key.
4. On GitHub: Settings, Pages, Deploy from a branch, the branch and the `/docs` folder. The page is then at `https://USER.github.io/MarioClient/market/`.

The page lists the offers with search on the item, the payment and the quality, and a market choice, in stock first and cheapest first. Sold-out slots show when they were last in stock; stands the bot couldn't reach keep their offers with "Not able to reach for updated information", and are listed on their own page.

### forage

Visits every waypoint of a route network. It gathers nothing yet: it tests how bots keep away from dangerous animals and strangers (see Dangerous animals).

- `network=NETWORK`: the network to walk. Flag it **Dangerous animals here** in the Waypoints window, or nothing is watched for.
- If a waypoint of that network is within 10 tiles it starts there, otherwise it travels there first (`via=` for your own way).
- Waypoints are visited nearest next along the links, as `build patrol=` does.
- A waypoint the animals keep it from is passed over for this run. The next run tries every waypoint again.
- A waypoint within the distance of an animal, in sight or remembered, is passed over without going there. It goes on to the next one past the animal, round it on the way.
- When only blocked waypoints are left, it walks away along the route until the animals are out of sight and travels home.
- Every run ends with the character travelling home (walking away first if an animal is in sight).
- A stranger cancels the run (see Dangerous animals).
- #information: the share of waypoints visited, how many were blocked, and the dangerous animals seen, counted once each, by kind.

### stone

Digs `count` stones in a Stone digging area (the nearest, or `area=`) and stores them.

- Puts on a pickaxe from the belt or inventory before digging; the tool it replaces goes into the belt.
- Dig: the Dig action, a click on a tile, a right-click once it has started (drops the Dig cursor, the digging goes on). At 5 free squares a click at the feet stops it and the stone is stored like `deposit`.
- Which stone each tile gives is learned (`digtiles.txt`). `stone=granite` digs only tiles known to give granite (and tries new ones); `stone=any` digs any. A tile that gives nothing is left for the rest of the run.
- A stone kind not known yet joins Any stone the first time it is dug.
- Snow that digging gives is not stone: it is dropped where it was dug, and the bot digs on at the same tile.
- Order runs: the same as boards (room left in the stone storage, no Overflow, progress after each storing, window end).

### clear

Empties a Clearing area (the nearest, or `area=`) of everything, without replanting, then deletes the area.

- Give an area the Clearing role. In its gear window, set the side trees are felled from (N/E/S/W; north if not set).
- When everything is cleared it deletes the Clearing area. A run that stops early (time limit, stopped) keeps it, so the next run carries on.
- A large area is worked in sections of 31x31 tiles, one at a time. The character walks into each section first, so everything in it is loaded, and the job is done only when every section is clear.
- Each round, section by section, in this order, so it makes fewer trips to storage:
  - Gathering: every option but Chop is taken from all trees and bushes. It stores what it carries when only a 2x2 space is left, then comes back.
  - Trees of any kind and size, the ones nearest the falling side first: each is felled and its logs are taken away before the next tree. The stumps are left for later.
  - A tree falls from the set side if its landing line is clear of anything solid (walls, fences, buildings, piles, containers, trees, stumps, boulders, logs, bushes; crops don't count). Otherwise it uses the first other side that is clear. With no clear side it waits for a later round; one still blocked at the end is named in the summary.
  - The bot learns how far each kind of tree's logs land and checks that far next time. Until a kind is seen, it checks four logs' length.
  - Stumps and bushes: removed one after another with the shovel and the axe, and what they drop (blocks, branches) is picked up. It stores when only a 2x2 space is left, and on coming back it first picks up what it couldn't carry.
  - Boulders: "Chip stone" until each is gone.
  - Squirrel caches: everything in them is taken out and put away like the rest, then the empty cache is destroyed with the axe, which the bot puts on first.
  - Logs in the area, and the logs its trees dropped outside it (the bot remembers where they fell): carried to a Logs area for their wood. With no room, a log is sawn into boards where it lies, and those boards are dropped. An old Mirkwood trunk can't be sawn: it is chopped into blocks instead (with the axe), as is any log that gives no boards. Old stumps are removed with the shovel like any stump.
- There is no one-seed rule: every tree is felled.
- Anything else solid in the area that the job has no step for (an anthill, a fence, a chest...) is asked about in #scheduler-notifications, once per kind and run, with a picture: "should this object be destroyed?". Answer `!yes N` or `!no N` in #commands. Yes: every object of that kind in the area is destroyed for the rest of the run. No: that kind is left and named in the summary. No answer within 5 minutes counts as No, and a later answer is ignored for that run. The job goes on meanwhile; with questions still open at the end it waits for them.
- What it gathers is stored like `deposit` (seeds go to Quality seeds areas that list them). What nothing takes, Overflow included, is dropped where the character stands.
- `drop=yes`: no gathering: trees and bushes are chopped straight away. Everything it gathers, chips or chops (branches, bark, boughs, seeds, stone, what came out of caches) is dropped where it comes in, never stored; what falls to the ground is left lying; every log is sawn into boards on the spot. Stone, boards and blocks are dropped one by one as they come in, without stopping the work.
- Something it can't reach or remove is tried again next round. After 5 tries it is given up and named in the summary. Up to 12 rounds.
- Items carried when the job starts are never stored or dropped.
- Needs a pickaxe, an axe, a shovel and a saw on the belt.

### landscape

Levels a Landscaping area (the nearest, or `area=`) to the height of a Height reference area, with land surveys.

- `ref=NAME` ("Or every area on" in the run settings) levels every Landscaping area that uses Height reference NAME as one shape: each area is cleared in turn (in name order), then the whole is levelled in one snake. The areas should border each other. A piece that crosses a border is split at it, so ground outside the areas is never touched.

- Give the ground to level the Landscaping role, and a flat patch (a village centre, say) the Height reference role. With several Height reference areas, choose one in the Landscaping area's role settings (gear button). The reference must be flat: if its corners are not all at one height, the job stops and says so.
- Tick "For soil from landscaping" on a Dumping zone: soil nothing low is left to take goes there.
- `clear=yes` (the default) runs the clearing job on the area first; `drop=` is passed to it.
- The area is worked in pieces of up to 31x31 tiles. For each piece: the best shovel is put on, a survey is placed over it at the target height, and Dig is pressed. The survey digs the high corners and moves that soil straight into its low corners.
- Anything dug up but soil (earthworms, odd tubers, strange roots) is dropped where the character stands at once.
- At 10 free squares the digging stops and the soil is carried into a survey over ground in the area that is only low, which fills from it. With no such ground left, it goes to the soil Dumping zone. Then the piece is dug on.
- Drinking does not stop the survey's digging.
- A piece is done when every corner is at the target height; its survey is removed. A piece whose high corners stop going down (under something, out of reach) is given up after 3 tries and named in the summary.
- Pieces that are only low are filled at the end, from the soil carried, then from Storage areas whose Take list has soil. Out of soil: named in the summary.
- The summary in #information: pieces level, fill surveys, soil dumped.
- Needs a shovel on the belt (and what the clearing job needs, when it clears first).

### feed

Fills feeding troughs and chicken coops in Swill consumers areas from the cisterns of the Swill area each one names (Swill from, in the area's role settings: the gear button in Bots > Areas), using that area's trough. An area with no Swill area chosen is not fed. If more than `threshold` litres remain (default 1000), compost bins are filled too. Coops are also watered from a Water source area (`water=no` to skip).

### herd

`herd kind=sheep|goat|cattle|pig|horse do=all|add|milk|shear|cull pen=AREA` looks after the sheep in a Sheep pen area, the goats in a Goat pen area, the cattle in a Cattle pen area, the pigs in a Pig pen area or the horses in a Horse pen area (the nearest, or `pen=`). The bot menu has a button for every job together (Tend sheep, Tend goats, Tend cattle, Tend pigs, Tend horses) and one for each job. They all work the same as sheep, except that cattle, pigs and horses have no wool, so they are never shorn, and pigs and horses are not milked; below, "sheep" stands for any of them.

Areas it uses (Bots > Areas):
- Sheep pen, Goat pen, Cattle pen, Pig pen or Horse pen: the pen. Give it Low traffic too, so other walks go around it.
- Milking barrel: one barrel, kept empty. Several pens can share one: each uses the Milking barrel nearest it.
- Milk source with cisterns: set its Milk button to Sheepsmilk (Goatsmilk for goats, Cowsmilk for cattle), or Any kind. Milk goes to cisterns of its own kind first, then Any kind ones; kinds never mix.
- Butcher area (only if Herd settings say to butcher there).
- Tool storage: containers of tools, for a tool chosen in the job's settings that isn't on the character.

Jobs, in the order `do=all` runs them:
- add: memorizes every sheep and lamb in the pen that isn't in the roster yet. Then every sheep in the pen whose name isn't in the name database gets the next name, typed into its Inspect window: a letter for the kind (S sheep, G goats) and a number counting up from 0 (S0, S1, G0). Names already in the database are left alone; if two living animals ever share one, the newer gets a new name. Each lamb not logged yet is written to the birth log with its parents (see below).
- milk: the ewes in milk (the roster's flag), each once. The Milking barrel is emptied and lifted, up to 4 ewes are milked, then it is poured into a cistern with room. Every cistern is read first; a full one is never poured into. When all are full, milking stops. The barrel goes back to its spot, emptied.
- shear: every sheep with wool. Needs 2 free squares; at 1 free square it stops, stores the wool and carries on.
- cull: every sheep the herd ranking marks CULL. It is shorn first (skinning loses the wool), slaughtered and butchered: Skin, Clean, Butcher, Collect bones. Before and during each step it keeps a free 2x2 space: with none left it stops, stores and carries on. The sheep is then taken off the roster. Sheep already dead in the pen are butchered too.
- Reaching an animal: whenever the character stands still with a clear path to the animal (a rectangle as wide as the character from its middle to the animal's, with no other hitbox in it), the bot right-clicks and picks the option (the game walks the rest). Otherwise it walks toward a free spot inside the pen, up to 1 tile from the animal's edge, checking the path all the way: the moment it is clear, a left-click at the character's feet stops the walk and the animal is right-clicked. If something steps in the way after all, it tries again. Still blocked at the spot means another spot. Standing still for half a second without the step starting means another spot too. Carcasses being butchered and the milk cistern are reached the same way, also with up to 2 minutes each: a carcass that can't be reached is left for the next run, and a cistern is only taken as full when the character stood at it and the milk stayed in the barrel.
- A sheep that can't be reached for 2 minutes is skipped for the run; the run's problems go to #information as one post after the herd summary (kind `herdwarn`).
- Everything gained is stored where it goes, whenever room runs short and at the end. So are animal products left from earlier runs (hides, organs, meat, bones, wool, and anything a herd job has brought before); your other items stay. If storing finds no room at all (the Overflow is full), from then on the animal products are dropped at the character's feet instead, while shearing, while butchering and at the end of the run, with a line in the run's problems post in #information, so the herd is still looked after; the next run stores again.

Herd settings can leave out milking or shearing from `do=all`, and can send carcasses to the Butcher area.

#### Tools
With the job's Choose tools setting on (off by default), its settings (Run box, Scheduler) pick a tool for each step from the tool library: Slaughter tool, Butcher tool and Shearing tool. Off, or a step left empty, leaves the hands as they are.
- The tool library learns every kind of item put in the character's hands, by the player or a bot, and whether it takes one hand or both. Put a tool in the hand once and it can be picked. Saved in `toollib.txt`, shared by Shared setup.
- A tool typed in instead of picked matches any item whose name contains it.
- Before the step the tool is put on. One on the belt or in the inventory comes first, the best quality if there are several.
- None on the character: the bot walks to the Tool storage areas, opens every container and takes the best quality one there.
- Only one hand is freed, so a sack in the other stays on. A tool that takes both hands gets both.
- A sack that won't come off because its extra squares are full: the products are stored first and the swap is tried again.
- No such tool anywhere: that step is skipped for the run, with a line in the problems post. A sheep with wool is not slaughtered without its shearing tool.
- At the end of the run tools from Tool storage go back there. Tools already on the character stay on it. What the hands held at the start is put back on.

#### Choose tools on other bots
Saw boards, Chop blocks, Dig stone, Clear an area, Level ground and Tree farm have the same Choose tools setting, off by default, and a tool for each kind they use (Axe to use, Shovel to use, Pickaxe to use, Saw to use).
- Off: the bot puts on any tool of the kind it needs, as before.
- On: wherever the bot needs that kind, it puts on the tool picked, found and put back as for the herd above. A kind left empty is any tool of that kind.

### calibrate

Rebuilds the learned "looks full" data, for example after a game update. Opens every pile and container in the storage areas (`quick=yes`: one per kind and look). A kind is only skipped by look once full, partly full and empty looks have each been seen.

With `cycle=yes` it also fills an empty container from a Filling material area, and makes a one-item pile in a Stockpile calibration zone, to get the looks it is missing.

### gamecheck

Checks the names, window titles, menu options and state numbers the bots depend on. Resource names are checked against the server; with `open=yes` nearby barrels, cisterns, troughs, bins and coops are opened. Each fact is reported as OK, CHANGED or not checked. `fix=yes` writes the unambiguous fixes to `gamefacts.txt`. Report in `~/.haven-bot/gamecheck.txt`.

### selftest

Runs checks of client features on a test character and reports PASS, FAIL or SKIP: settings tabs, HUD modules, inventory sorting, quick slots, equip sets, drop protection. Use a character you don't mind losing items on. `only=sort,equip` runs matching checks. Report in `~/.haven-bot/selftest.txt`.

### footprint

Measures the footprint of an object that shows no box, such as a log.

- Mark a clear area of about 10x10 tiles and give it the Hitbox measuring role. Put the object in its middle, with nothing else in the area. Crops and items lying on the ground may stay.
- Start `footprint`, then Shift+left-click the object. The character walks into it from every side and notes where it is stopped.
- The first time, click an object that already has a box, such as a chest. That measures the character itself, which the other measurements need.
- The result is saved in `footprints.txt`. The box is drawn from then on, and the bots walk around the object by it.
- Logs share one size: a log kind not measured takes the plane log's, and the log says so the first time. The Mirkwood log never does.
- It is most exact when the object faces north, east, south or west.

### Others

- `approach`: a test for how the herd bots reach an animal. Turn on "Approach test" in the bot menu, then Shift+right-click an animal: the character reaches it the way the herd bots do (staying inside the pen it stands in) and Inspects it. The log says how it went and how long it took. Shift+right-click on other things is unchanged.
- `plants`: lists the plant kinds loaded nearby with their stages. Report in `plantscan.txt`.
- `plow`: hand-plows an area repeatedly.
- `recipes`: learns the craft recipes and what in storage fits them. Tools > Learn recipes, or from the Scheduler.
  - First it opens every recipe in the character's craft menu and records what the craft window shows: ingredients and how many, which are optional, what it makes, tools and quality skills. No materials are used. Recipes already recorded are skipped (`relearn=yes` reads them again). Only recipes the character knows are in its menu; run it on other characters to add theirs.
  - Then it walks every Storage area set to containers, barrels or liquids (`area=` for one area), opening each cupboard, chest and barrel, and the barrels and cisterns of the Milk source and Drinking hub areas. Stockpiles are never opened. A container holding several kinds is checked kind by kind: the game marks only the first thing that fits, so each other kind is taken into the inventory, checked with the container closed and put back. With a craft window open the game marks the items that fit an ingredient, and an ingredient's count rises while a barrel that fits is open; both are recorded, so every onion that counts as an onion is listed, and every flour and milk.
  - A kind of item is shown to the recipes once; later runs only check kinds that are new. Ingredients that are an item by themselves are taken as that item; `thorough=yes` tries every ingredient against storage, which takes much longer. `only=Food` keeps the walk to recipes with that text in their menu page or name.
  - Every kind of item the client sees for the first time, anywhere, is on the list of items to check until a walk has shown it to the recipes (Scheduler, Recipes tab, **Items to check...**, with the areas it was last seen in). `do=new` reads any new recipes and then goes only to the containers that held such an item when they were last opened, skipping the rest of the base.
  - The Scheduler's Recipes tab lists every recipe with its ingredients, tools, the number of versions storage could make (the kinds that fit each ingredient multiplied, an optional one adding "left out"), how many of them the cookbook has, and the ingredients storage has nothing for. Double-click a recipe for what fits each ingredient.
- `scenario`: runs a saved scenario (bot menu > Scenarios). Steps may use `$NAME` variables, filled from the job: `scenario name=Pumpkins AREA="Pumpkin field"`.

## Drinking

A running bot pauses to drink when stamina or energy is low. It drinks milk first, from the inventory, belt or hands, and water only for stamina. Levels are under Custom settings > Bots.

Refilling happens only at areas with the **Drinking hub** role, never at a Milk source:
- With no milk left, the bot goes to the nearest Drinking hub and fills its waterskins, jugs and buckets from barrels or cisterns of milk there.
- It takes from the one holding the least milk first, so a barrel is emptied before the next is started. `manage` fills the empty barrels again.
- When that hub runs out, it moves on to the next nearest.
- Only when no hub has milk, and water is allowed, it fills them from barrels of water in the hubs.
- Each refill also reads how much milk is left in the hub.
- With no Drinking hub set, it doesn't refill and an alert says so.

- It first stops what it is doing with a short step aside, then drinks, then the bot carries on.
- Low stamina: it drinks until stamina is back to its level, even if energy is not full.
- Low energy: it drinks milk until energy is back to its level.

Playing by hand, with no bot running, the character drinks the same way at the same levels ("Drink while I play" under Custom settings > Bots, on by default):
- It drinks where it stands, also while an hourglass is going, and ends with a Sip so the work goes on.
- It waits while an item is on the cursor, a pile ghost is up or a menu is open, and for a second after a click.
- It drinks while walking too, when the spot clicked is more than 10 tiles away: click far off and it drinks on the way. A new click ends the drink, and it tries again after.
- The drink's own menu is hidden and ignores clicks, so a click meant for the map can't empty the flask.
- A drink cut short by a short hourglass is started again at once (bots too).
- It never walks to a Drinking hub. With no milk carried, an alert says so (water is still drunk for stamina if allowed).

## Dangerous animals

Jobs in a route network flagged **Dangerous animals here** (Waypoints window) watch for the animals on the Dangerous animals list and for strangers.

- The list: Bots menu or Bots tab of Custom settings, **Dangerous animals...**. It starts with about 20 wild animals (bear, boar, wolf, lynx, badger, adder, moose, troll and others).
  - **Add by Shift+click**, then Shift+left-click an animal in the world. The x takes one off.
  - **Keep away (tiles)**: one distance for every animal, 20 by default.
- A dead or knocked-out animal is passed over. Shift+click a dead one to see whether the bots take it for dead.
- The character keeps the distance from every listed animal at all times. Animals in sight are tracked, with the way they are walking. One out of sight is remembered where it was last seen for about 5 minutes, or until that spot is back in view without it.
- Travelling: each stretch of route is walked by a way that stays the distance from every animal (and a little more), and no farther than 50 tiles from a waypoint.
  - An animal standing or walking into the rest of the way: the way is planned again.
  - Waypoints within the distance of an animal are passed over; the way goes on to the first one past it.
  - The character is never sent straight away from an animal: it moves sideways, toward where it is going, out of the distance.
  - No way round yet while an animal is wandering: it waits up to 30 seconds for it to move off.
  - An animal walking toward the character within 15 tiles: fastest speed out to 30 tiles, then the speed it had, and round again. Over 2 minutes of running in all: home, and the job is cancelled.
  - Still no way round: the job gives up. `forage` passes over those waypoints for this run and goes on with the rest.
- Working: an animal comes within the distance. The character steps out of its way and waits up to 30 seconds for it to move off, then goes back and carries on. If it doesn't, the job gives up.
- Giving up: the character walks back to the route and along it away from the animal until it is out of sight (at most 2 minutes), travels home, and the job is cancelled with a message in #information.
- A stranger: anyone not on the kin list. The character switches to its fastest speed and runs away until it no longer sees them (at most 2 minutes), travels home, and the job is cancelled.
- Fighting is not done: gathering characters are not built for it.

## Herd scores

With the Cattle Roster open, every sheep, goat, cow, pig and horse gets a score worked out from its roster stats. Each roster row shows the score and a tag at the right of the name column, and the same text is written under the animal's name in the world.

- KEEP (green row): one of the best adults of its sex, up to the number to keep. These are never culled, so the herd never drops below that number of adults.
- CULL (red row): an adult beyond the number to keep (the worst first), or a young animal that wouldn't make the best of the herd.
- YOUNG: a young animal that ranks among the best of the herd (adults and young together, up to the number to keep). It will replace an adult once grown; the worst adult is culled then.
- DEAD: already dead.

Custom settings > Bots > Herd settings sets, for each kind separately (each page shows only the stats that kind has):
- How many adult females and males to keep.
- The breeding gap and pull: the starting value is the animal's quality blended with its breeding quality less the gap.
- A weight for each product quality (meat, milk, wool, hide). It adds weight x quality % x starting value / 100.
- A weight for each amount (meat, milk, wool; pigs: truffle finding; horses: stamina), with a second weight above a threshold.
- Horses: a weight each for endurance and metabolism.
- Breeding counted for males only, weights on the % alone, never cull young, or rank only.
- For the herd bot: skip milking, skip shearing, and butcher at the Butcher area.
- With every weight at 0 the score is the starting value alone. Saved in `herds.txt`, shared by Shared setup.

### Birth log

For working out how stats pass from parents to young.
- Every time the herd bot reads the roster, each animal's stats are saved in `herdstats.txt`, so a parent culled later is still known.
- The add job logs each young animal once in `herdbirths.txt`: its stats, its father's and its mother's, one line per young animal, with column names on the first line (opens in a spreadsheet).
- Parents come from the "Born to" line of the young's Inspect window, father first. The "found by" column says how each was found:
  - name: the parent has a name from the name database. Its stats are logged.
  - unknown: the name is not in the database (a default one such as Dolly). Only that name is kept, with no stats.
- Young born after their parents got their names are always found by name.
- The name database, `herdnames.txt`, is shared by Shared setup, so every computer counts on from the same number. Run the add job on one computer at a time. The stats and the birth log stay on the computer that ran the bot.

## Troubleshooting

- Custom settings > Show internal names adds resource names to tooltips. On objects it also lists plaques (a barrel's contents), and for animals their body parts and poses.
- Custom settings > Show the bots' path check: while it is on, hold Shift over an object to see the rectangle the bots check before acting on it, from the character's middle to the object's, as wide as the character plus 5%. Green: nothing else's hitbox is in it. Red: something is, and those hitboxes are outlined in red.
- `:bot near [TILES]` lists nearby objects with resource names and stages.
- "Now:" in the bot menu shows the current step. "Copy log" copies the recent bot log, which is also in `~/.haven-bot/botlog.txt`.
- When a job ends, the log gets a line saying where its time went, longest first: "Time: 14m02s in all; harvesting 4m20s (360x); walking up to objects 3m10s (212x); ...". Time inside a nested step counts for the inner step only.

## Scheduler

`Scheduler.bat` starts a separate program that launches the game at set times, logs in, runs a job and closes the game. `--minimized` starts it in the tray.
It starts itself in the tray when signing in to Windows (Settings tab, "Start the Scheduler when signing in to Windows"). Only one Scheduler runs at a time.
Runs are hidden: no game window and no sound (Settings tab, "Hidden runs", on by default). Videos and screenshots still show the game. Launch game always opens the normal window.

1. Accounts: add an account with a login token. The easiest way is to log in once in the game with the login saved, then use "Use a login saved in the client".
2. Schedules: account, character, bot or scenario, when (daily, days, every N hours, once) and a time limit.
3. History lists the runs with their logs. Failed runs keep a screenshot.

Runs of different accounts can go on at the same time (Settings, default 2). The game must not be logged in on the account when a run starts. Data is in `~/.haven-bot/scheduler/`.

Reports: charts made from the runs, posted to Discord on a schedule (Reports tab, or `!report`). Kinds: quality, bulk, rolls, growth, trees, swill, milk, items, runs, herd. Trees comes from the tree farm records (`!report trees plane 60`). Rolls and growth come from the quality tile records (CROPS.md, "Tile records"): `!report rolls flax 14`. The herd report shows the average herd score of the living animals after each herd run (whole herd, adults, males, females) and how each stat changed over the span. Subject a kind (`sheep`) or `all`, with a stat after it to chart that stat for the same four groups (`!report herd sheep quality 30`). Stats: quality, breeding, meatq, meat#, milkq, milk#, woolq, wool#, hide, truffle, endurance, stamina, metabolism. The charted stat is boxed in the changes above the chart.

#information posts: each kind of post can be muted from Discord. `!mutes` lists the kinds (farm, ripe, charts, stone, boards, feed, manage, herd, herdwarn, trees, forage, danger, orders, tests) with 🔇 by the muted ones; `!mute KIND` stops that kind, `!unmute KIND` brings it back. The Scheduler keeps the list in postmute.txt, so it covers every character. Every post starts with an emoji and a bold title, then one short line per fact; zero counts are left out. Scheduled reports are not muted this way: pause them with `!pause N`.

Buff alerts: when a buff appears on a character that it didn't have at the end of its last session, or that it lost and got back while playing (a realm buff such as a broken Thingpeace, a disease, a wound), #scheduler-notifications gets an alert with the buff's name, description and resource. Buffs that appear within 5 seconds of each other share one alert. A character's first login alerts every buff it has. A buff whose text changes is alerted too, with the old and new text, also when it changed between sessions (a realm buff such as A Fair Realm, whose text says what is going on in the realm). Numbers are ignored when comparing, so a percentage or timer ticking doesn't count. `!buffs` lists the buffs seen with their text and the muted ones. `!mutebuff NAME` stops alerts for one appearing (a name, a resource or part of one) but still alerts its text changes; `!mutebuff NAME all` silences both. `!unmutebuff NAME` turns them back on.

The bot menu also has simple in-game schedules (`every 60 JOB`, `daily 06:30 JOB`), which need the client to stay logged in.

- While a character's game server is down its runs wait. They start once it is back up. Settings has a switch for it.
- The states come from the feed the login screen reads. A character's world is learned from the character list at login; until then it counts as the main world.

### Orders

An order is an item (or item group) and an amount, e.g. 50 Any board. The Orders tab has three lists:

- **Orders**: placed with "New order...", or `!order 50 any board` in Discord. Each shows how many are gathered and still to go.
- **Order scripts**: which bot gathers an item, with its settings, account and character. The amount still needed goes in as `count=`, so the bot needs a count setting (Saw boards has one).
- **Order windows**: when a character works on orders, e.g. daily 18:00-22:00 (a window may run past midnight). Its other schedules wait until the window ends; adding one inside it gives a warning.

Orders to fill a storage have no amount: tick "No amount: until its Storage area is full" in "New order...", or `!order fill any board, any block`. An area's name works too (`!order fill granite storage`).

- Full is the Most stockpiles or Limit on the area's Put entry. With neither set, it is when no more piles fit on the ground.
- It needs a Storage area for stockpiles with the item in its Put list, and an order script running the boards, blocks, branches, stone or clay bot.
- The orders list shows how much room the storage had when the bot last looked.
- Orders with an amount go first. When the logs or stone run out, the order stays open and goes on in the next window.

Milk: at the start of every order run the character reads the milk in every Drinking hub (barrels and cisterns). With a milk amount set and no Drinking hub, the run ends at once. Below the Orders tab's "Orders need at least N l of milk" the run ends at once and the order waits for the next window; a refill mid-run that finds it below ends the run after storing. `!milk` shows the last reading, `!report milk` charts it, and an alert says when it goes under.

When an order is complete, #information gets its cost over all its runs: "✅ Order #3 done: 500 Any stone", then "74 min · 12.4 l milk" (boards add "· 9 logs"; milk is left out when none was drunk). `!orders` shows the cost so far. Time is the runs' length; milk is what the character drank; logs are the logs sawn up (a part-sawn log counts once it is finished).

Building orders: order "Buildings (building signs)" with an amount of buildings to finish, and an order script running `build` with its areas to visit. **Construction groups...** sets the items for each building material (see `build`).

Order runs never put anything in Overflow: what its own area can't take stays carried and the run stops, leaving the rest of the order open (also `deposit overflow=no`).

In a window, the character takes the oldest open order it has a script for. Orders to fill a storage come after the ones with an amount. The bot stops in time to store what it carries before the window ends. An order that comes up short (materials ran out) keeps the rest open and waits for the next window; the next order starts if there is time. "Run now" (`!order run N`) runs one outside its window. Order news goes to #scheduler-notifications. Files: `orders.txt`, `makers.txt`, `orderwin.txt`.

## Pathfinding

- A* over the loaded map with hitboxes from the `obst` resource layer.
- When stuck, the spot is blocked, the walker sidesteps and replans, then tries less clearance.
- Objects without hitbox data that block the walker get a learned one (`hitboxes.txt`).
- Walks that keep failing within 5 tiles of one spot for 2 minutes: the character travels home to the hearth fire, then back to the area it was working in by its routes (to its arrival waypoint), and the job carries on.
- Every trip home to the hearth fire waits until the character stands still with no hourglass before casting, and a cast that doesn't move the character is tried once more before the bot gives up.
- After a drink refill the bot goes back through the work area's arrival waypoint (or that of the area it stood in), on every refill of a run.
- A bot that gives up getting somewhere (no route or walk worked after its replans), or shows no progress for 10 minutes, sends #scheduler-notifications an alert with a picture of the game at that moment, named for the character. Each kind at most once per 30 minutes per client. The client and the Scheduler both need this version for the picture to show.
- Moving animals and players are projected about 1.5 s ahead.
- An open gate is passable. A closed gate is opened only on a route leg (see Gates under networks).
- In a network flagged for dangerous animals, a route leg goes round an animal near it (see Dangerous animals).
- Areas with the Low traffic role (pens, busy yards) are walked around unless the walk starts or ends inside one. Any way around is taken, however long; with no way around, the walk goes through.
- Routes end, for a destination that is loaded, at the nearest waypoint (of up to 8 within 30 tiles) the pathfinder can walk from into it; otherwise any within 30 tiles by the straight distance.
- Routes: the way onto the recorded routes is the nearest loaded waypoint (of up to 8 tried) the pathfinder can really walk to, by that walk's length, so one behind a fence or wall is passed over. Only links join waypoints: legs recorded separately are joined with Link in the Waypoints window.
- Objects within 3 tiles with a clear straight line to them are right-clicked from where the character stands; the game walks there itself. Otherwise the bot walks to a clear side first. A container whose window doesn't open that way is tried again from a side.
- New stockpiles are placed from where the character stands when it is clear of the spot with a clear line to it (up to 8 tiles); otherwise it stands beside the spot first.

## Files

Under `~/.haven-bot/`:

- `nav-shared.txt`: routes and places, shared by every character (Waypoints window: Show routes draws them on the map within 60 tiles: a running figure per waypoint, a door at doors, stairs, ladders and mine holes, a white line per link, a yellow line from each area's middle to the waypoint its routes end at (solid once saved as the area's arrival waypoint, dashed while only worked out), and a red cross on an area no route reaches; Clear routes, two clicks, empties it for all characters; best with no other game running, which would save its routes back) (the old per-character `nav-NAME.txt` files are merged into it once and left as they are)
- `areas.txt`: areas
- `schedule-CHR.txt`: in-game schedules
- `hitboxes.txt`, `fulllooks.txt`: learned data, safe to delete
- `footprints.txt`: footprints measured with `footprint`, and the character's own width
- `gamefacts.txt`: overrides for game names and numbers
- `herds.txt`: herd score settings
- `herdproducts.txt`: items the herd bot has learned to store as animal products
- `herdnames.txt`: every name the herd bot has given (shared by Shared setup)
- `herdstats.txt`, `herdbirths.txt`: every herd animal's last roster stats, and the birth log
- `treekinds.txt`: which item plants which tree, learned from the pots
- `treelog.txt`: every tree the tree farm planted, with when and its quality
- `treehistory.txt`: the records of trees the tree farm planted and later felled, for `!report trees`
- `buffs.txt`: every buff seen per character with when it was last there and its text, for buff alerts
- `recipes.txt`, `recipefits.txt`, `recipeseen.txt`, `recipeliquids.txt`: the craft recipes read by `recipes`, what in storage fits each ingredient, which kinds were already checked, and what each barrel held
- `danger.txt`: the dangerous animal list and the distance kept (shared by Shared setup)
- `postmute.txt`: kinds of #information post not posted (`!mute`)
- `buffmute.txt`: buffs not alerted (`!mutebuff`; `text:NAME` lines silence text changes)
- `botlog.txt`: bot log; each line has the time and the character's name, e.g. `18:27:25 [Mario] ...` (every client on the computer writes to it)

## Writing a bot

1. Extend `haven.bot.Bot` and implement `run()` with `BotContext`.
2. Register it in `BotManager.registry`.
3. Declare its settings in `BotParams` and add an entry to `BotCatalog`.
4. Use the shared actions instead of writing a step again:

| Class | For |
|---|---|
| `BotContext` | Walking up to objects, clicks, menus, opening containers, item moves |
| `Inv` | Counting what is carried |
| `Storing` | Putting items in containers, Storage areas and Dumping zones. Sending items away: Storage, swill, dump |
| `Taking` | Taking items from containers and stockpiles |
| `Stockpiles`, `Barrels` | Piles and barrels |
| `Farming` | Harvesting, picking up from the ground, extras, free plowed tiles |
| `Surplus` | What an area holds beyond its keep amount or limit. Quality chests |
| `KeepBest` | The best keep amount in a bulk area's chests |
| `Swill` | Troughs, cisterns, lifting and putting down |
| `Navigator`, `Needs` | Travel between places. Drinking |

5. A shared action that takes time opens a `Timing` span, so it shows in the job's time line.

## Shared setup

Custom settings > Shared setup syncs the bot files and options through a Supabase table, for playing from several computers. Each computer needs the project URL, the service role key and a profile name. They are stored in `~/.haven-bot/sync.properties`.

Create the table once in the SQL editor:

```sql
create table public.kv (
  scope text not null,
  profile text not null default '',
  key text not null,
  value text,
  deleted boolean not null default false,
  updated_at timestamptz not null,
  updated_by text,
  primary key (scope, profile, key)
);
grant usage on schema public to service_role;
grant select, insert, update, delete on table public.kv to service_role;
```

### Live sync

Run `etc/sync/setup.sql` once in Supabase's SQL editor (after `etc/phone/setup.sql`). From then on:

- Every open game and Scheduler asks the database for changes every 20 seconds and sends its own within seconds. Areas, waypoints, scenarios and lists changed elsewhere show in the open program without a restart. The status line says when it last checked.
- The database numbers each change in the order it arrived and stamps its time, so the computers' clocks don't matter.
- The game and the Scheduler on one computer take turns on the files (`sync.lock`), so **Sync now** never waits for a game to close. It only asks at once instead of at the next 20 seconds.
- Where two places change the same record before either knew of the other, the later one is kept and the other is saved in the `kv_clashes` table for 30 days, with a line in `botlog.txt`.
- A client older than the shared setup's record format says so in its status and syncs nothing until it is updated.
- The phone apps reach the same records through `sync_pull` and `sync_push` with their pairing token. Charter Secrets stay on the computers.

Without the script everything works as before: changes are fetched when a program starts and on **Sync now**.

A running game that saves a file keeps what other computers, the phone or the Scheduler added, changed or removed in it since the game read it, record by record. Where both changed the same record, the game's own change is saved.

## Phone app

The phone app shows and changes the Scheduler of any computer that is on. It goes through the Supabase project of the shared setup, so no port is opened.

1. Set up the shared setup above on each computer.
2. Run `etc/phone/setup.sql` once in Supabase's SQL editor.
3. Restart the Scheduler. Settings shows "Phone app: ready".
4. Type `!pair` in Discord, or press Pair a phone under Settings, and type the code in the app. One code is enough for all computers.

- The app needs the project URL and the publishable key. The secret key stays on the computers.
- A command that no computer picks up within 2 minutes is dropped. It never runs late.
- Update and Switch to beta or stable do what `!update`, `!betaupdate` and `!stableupdate` do. They wait for the runs going on.
- Scenarios can be made, changed and deleted. Renaming one renames it in this computer's schedules too.
- A schedule can have more characters (Also run by). They run the same job at the same time, one per account.
- Orders, order scripts, order windows and the milk orders need can be managed as on the Orders tab. An open order's amount can be changed too. Construction groups are under the bot settings.
- Areas can be changed as in the Areas window: name, folder, color, shown on the map, roles with their settings, and the Put and Take lists. Folders too. Drawing an area, its tiles and its waypoint are only in the game. A building can be chosen for a Construction area once it has been chosen in the game on that computer.
- Bot settings can be changed as in the Bots tab of Custom settings: the swill and dump lists, drinking, dangerous animals, herd settings, item groups, looks and state numbers, and also the construction groups and how much swill feeding leaves before it fills compost (`threshold`, for each schedule and scenario that feeds). Bots use a change from their next run. Which networks are flagged dangerous, and the zoom of scheduled runs, are only set in the game.
- What the client learned from play (items, tools, trees, seeds, crops, looks, sizes, recipes and more) can be looked through and deleted. The shared setup passes a deletion on to the other computers. A deleted thing is learned again when it is seen again. A game that is open may use it until it closes.
- Characters and what they carry come from the last time each one played with this client. Storage comes from the last time each container, stockpile or barrel in an area was opened. A stockpile whose looks are learned is also told full or nearly empty when a character passes it.
- `!phones` lists the paired phones. `!phones remove N` shuts one out.
- Game logins are never sent to the database.
