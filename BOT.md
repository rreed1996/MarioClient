# MarioClient

## Installing and launching

**Easiest (any Windows PC, nothing to install first):** put **`MarioClient.exe`** (from the `installer` folder of the repository) in an empty folder and double-click it. Into that folder it downloads Java 21 and Apache Ant (first run only) and the client's latest code, builds it and starts the game. Run it again any time to start the game; it first checks GitHub and updates and rebuilds only when there is a new version. `--update` forces a rebuild, `--no-launch` skips starting the game. If GitHub can't be reached it starts the installed client; if a build fails it starts the previous one.

**For development (with git):**
1. Install the **Java 21 JDK** (https://adoptium.net; tick "Add to PATH" and "Set JAVA_HOME") and **Git** (https://git-scm.com).
2. Get the client once:

       git clone https://github.com/rreed1996/MarioClient.git

3. From then on, double-click **`Update.bat`** in the `MarioClient` folder (Linux/macOS: run `./update.sh`). Each time, it:
   - downloads the latest code,
   - rebuilds the client,
   - launches the game.

   Apache Ant is downloaded automatically into `tools\` if you don't have it. If the update or build fails, the updater launches your previous build instead.

# Interface

**Theme.** A black and steel-grey theme covers the parts of the UI drawn in code: windows, buttons, text fields, checkboxes and sliders. The HUD artwork is recolored to steel to match. To switch back to the stock look, untick **Options → Interface settings → "MarioClient UI theme"** and restart.

**Movable HUD.** With the theme on, the HUD is a set of straight steel modules you can rearrange:
- minimap
- map buttons
- action menu
- main buttons
- character portrait and meters
- buffs
- calendar
- hotbar
- belt contents (one line of slots, always open; right-click it in edit mode to turn it vertical)
- combat view

How to rearrange them:
- Open edit mode with **Ctrl+Shift+H**, the **Edit HUD** button in the bot menu, Options → Interface settings, or `:hud`.
- Drag any module to move it. Modules snap to the screen edges.
- Drag the minimap's bottom-right corner to resize it.
- **Reset all** restores the default layout.

**Display options.** Options → **Custom settings** (or `:view`, or the bot menu's **Display...**): **night vision** (Ctrl+Shift+N) with a brightness slider, **object boxes** (Ctrl+Shift+X): every object's footprint, players and animals included, as a flat filled box on the ground, and **hide objects** (Ctrl+Shift+V): houses, walls, trees, bushes or boulders you tick are drawn as flat grey boxes on the ground instead, still clickable. The hotkeys, and the bot menu, HUD-edit and extra-hotbar keys, can be changed under Options → Keybindings → MarioClient.

**Crops.** Options → Custom settings: **Show crop stages** puts a small circle over each crop: red = just planted, yellow to lime with the stage number = growing, blue with the number = the seed stage (carrots 3, turnips 1, leeks 2), green = ready to harvest, grey with the number = a crop whose final stage isn't known. **Simple crops** draws one plant per crop instead of a cluster (crops loaded after switching it on; walk away and back to refresh a field).

**Item numbers.** Options → Custom settings → **Item numbers (count and quality)**: choose the corner, size, color and a dark backing for the stack count and for quality on items, show quality with one decimal, give the quality of contents (a bucket of water) its own color, and color quality by level with your own rules ("from quality 30 up: green"). A preview shows sample items. Untick "Custom item numbers" for the game's own look.

**Performance.** Options → **Custom settings** → Performance: hide ground clutter (grass tufts, pebbles), no weather (rain, snow, cloud shadows), and terrain view distance (near, normal, far). Hiding trees and bushes as boxes helps a lot too. Frame-rate limits, shadows and render scale are in Video settings (linked from the same page).

**Saved layout.** Positions are saved as fractions of the screen, not pixels, so the layout adapts when you move to a monitor with another resolution. A module in the top-right corner stays in the top-right corner. The map buttons and main buttons stay attached to the minimap and action menu until you move them yourself.

# Bot framework

Bot code lives in `src/haven/bot/`. Scripts are in `src/haven/bot/scripts/`.

## Bot bar
A column of steel buttons at the left edge of the screen, one per category: **Storage**, **Farming**, **Travel**, **Tools**. Click one and a row of that category's bots opens beside it; hover a bot to see what it does. Bots that need nothing more (Empty inventory, Calibrate) start at once; the others open a small **Run** box with the job filled in: replace the words in capitals (AREA, ITEM, PLACE, N), or click an area name to fill in the next AREA, then **Run** (or Enter). Tools also opens the Scenarios, Areas and full bot menu windows. While a bot runs, a gold gear shows at the end of the bar: hover it to see what it is doing, click it to stop. The bar is a HUD module: move it in Edit HUD mode, and right-click it there to turn it into a row.

**Organizing.** Tools → **Organize bots**: categories on the left, in bar order (plus "Not on the bar"), the selected category's bots on the right. Add, rename, re-icon, move up/down and delete categories (a deleted category's bots go to "Not on the bar"); move bots up/down or to another category, or take them off the bar. **Your own buttons:** in a Run box, fill in the job and press **Add to bar** to keep it as a button of its own (e.g. "plow area=field" as "Plow field"); these can be renamed, given another icon or deleted in Organize bots. The layout is saved in `.haven-bot/botbar.txt`, shared by all characters.

**On the hotbar.** Drag a bot from the bar onto an empty hotbar slot (any of the three hotbars); its icon shows there, and clicking the slot or pressing its key runs it, like clicking it on the bar. Right-click the slot to clear it. These slots are kept by the client per character (`.haven-bot/beltbots-NAME.txt`), since the game only keeps its own actions on the hotbar; putting a game action in that slot replaces the bot.

## Opening the menu
- Click the **Bots** button under your character portrait, or
- press **Ctrl+Shift+B**, or
- type `:bot` in the console.

## First-time setup for a base
1. **Turn on route recording** (menu → "Record routes"). Then walk your usual paths: between fields, storage, houses, cellars and mine levels.
   - Waypoints are dropped every few tiles. Paths that cross get joined into one network.
   - Going through a door, stairs or mine hole is recorded when you right-click it.
2. **Save places:** type a name and press "Save place" (e.g. `home`, `cellar`).
3. **Draw areas:** menu → **Areas...**, click the new-area button (top left) and drag a rectangle on the map. With the area selected:
   - **Roles** (the + under the list): what bots look for, e.g. Crop with crop "Carrot" (the field), Seed (where its seeds are kept), Trough, Storage, Water, Overflow (takes items that have no area of their own), Dumping zone, Filling material and Stockpile calibration zone (both used by `calibrate`).
   - **Put**: drop items (or type names) that should be brought here. **Take**: items that can be fetched from here.
   - Each item's corner badge: a box means containers only (default); a heap means stockpiles are allowed too. Bots always fill the area's containers first and stockpile what's left only where the heap is set. Click the badge to switch.
   - Folders, colors, show/hide, redraw and delete are all in the same window.

Areas are drawn on the map in their color (toggle with "Show on map"). They're shared by all your characters, and they still work after relogging and when out of render range. **The minimap must be enabled.**

## Jobs
A job is one or more bot steps separated by `;`:

    harvest field=field storage=storage ; sortq item=seed- keep=1

| Bot | Arguments |
|---|---|
| `goto` | `to=NAME` (place or area) |
| `harvest` | `field=AREA storage=AREA crop=NAME replant=yes/no seed=NAME` (being replaced by per-crop farming bots) |
| `store` | `storage=AREA items=a,b keep=x,y containers=chest,crate` |
| `sortq` | `item=NAME keep=N storage=AREA`: keep the N best, store the rest |
| `scenario` | `id=N`: run a saved scenario, its steps in order (bot menu → **Scenarios...** or Options → Custom settings → Bots). Stops at a failed step unless the scenario is set to keep going. Schedule it like any job, e.g. `daily 06:30 scenario id=1`. |
| `fetch` | `item=NAME count=N mode=bulk/quality`: take an item from the nearest area that lists it under **Take** (if none does, from the area that stores it under **Put**): its barrels first, then containers, then stockpiles. No count = as many as fit. `mode=quality` skips barrels (a barrel averages the quality of its contents) and takes the best items from containers first. Be specific if several areas match, e.g. `item=seed-flax` rather than `flax`. |
| `deposit` | `mode=bulk/quality keep=a,b only=a,b dry=yes`: (`only`: store just these items, e.g. a farming bot's harvest) empty the inventory into the areas whose **Put** list matches each item: each area's barrels (seeds and other bulk items) and containers first, then stockpiles for items whose badge allows them. Items with no area of their own, and items whose area is full, go to the nearest **Overflow** area's containers (role + in Areas), then the next nearest if it is full. Items on the **dump list** (Options → Custom settings → Bots → Dump list) go instead to the nearest **Dumping zone** (role in Areas) and are dropped on the ground there, where they despawn. Click an item in the dump list to give it a **quality cut-off** (e.g. 10): copies below it are always dumped, even if the item has an area; better ones are stored as usual. Bulk is fast (Shift+Ctrl transfers: all of one exact item at once); quality stores lowest quality first, exact counts. `dry=yes` only lists the plan. Also the **Empty inventory** buttons in the menu. |

| `calibrate` | `reset=yes/no quick=yes/no cycle=yes/no`: re-learn how piles and containers look when full and when empty, e.g. **after a game update**. It forgets what was learned (unless `reset=no`), visits every storage area (Put or Take items, or the Storage, Overflow or Seed role) and opens every pile and container there (`quick=yes`: one of each kind and look). A kind counts as **calibrated** only once a completely empty one and a completely full one have been seen and they look different; only then are full-looking ones skipped without opening. No built-in guesses. Then, for kinds still not calibrated (`cycle=no` skips this): **containers**: an empty one it found is filled to the last square with items from the nearest area with the **Filling material** role (containers of spare 1x1 items), its full look recorded, and the items taken back; **piles**: one item is taken out of a full pile it found, put down as a one-item pile in the nearest area with the **Stockpile calibration zone** role (free unplowed ground), that look recorded as empty (an empty pile disappears, so one item is as empty as a pile gets), then the item is put back into the full pile. The log ends with each kind's empty, full and partly full looks, and why a kind isn't calibrated yet. |
| `gamecheck` | `open=yes/no range=40 fix=no/yes`: **after a game update**, checks the names, window titles, buttons, menu options and state numbers the bots rely on (the game facts list) and reports what changed. It asks the game's server about every object and crop name, then (with `open=yes`) opens and closes the nearest barrel, cistern, trough, compost bin and chicken coop within `range` tiles and opens and cancels a drink's and a ripe crop's menu; nothing is drunk, harvested or moved. Each fact comes out OK, CHANGED with its fix (e.g. `!fact win.cistern Water Cistern` in Discord) or "not checked" with why. A change fails the run and posts an alert; the summary goes to #information and the whole report to `gamecheck.txt`. `fix=yes` writes the clear fixes (window titles, menu options, crop stages) itself; they take effect at the next start. Run `calibrate` too after an update. |
| `farm` | `area=NAME crop=NAME mode=bulk item=RES`: farms a field (onions and garlic; wheat, barley, millet, flax and pipeweed, which give seeds and drop straw, fibres or leaves on the ground; carrots, turnips and leeks, with `stage=N` for an extra stage to harvest at besides fully grown (the seed stage: carrot 3, turnip 1, leek 2; plants in between wait), as `farmq`, and `replant=seeds/produce/any` for what to replant with (seeds 5 a tile, produce 1; any = seeds first, carried or fetched, and the produce only when there are no seeds, since produce has other uses); the owner's groups in CROPS.md; for seed crops it also picks up what was dropped and stores it (`extras=leave`: left on the ground; radishes, crying onions, lettuce leaves and melon slices are then dropped right after each harvest or opening), and plants 5 seeds a tile, fetching seeds from barrels or containers): harvests the ripe plants, stores the harvest in trips when only 5 inventory squares are free (only the harvest), then replants in trips: it keeps the onions it just harvested and plants those first, fetches only what is still missing (as many as there are), and repeats until the field is full, so a mostly empty field fills up a little more with every run. A freshly plowed empty field skips the harvest and is planted from storage straight away. The crop comes from the area's Crop role (e.g. "Red Onion") or `crop=`. The item to replant with is learned at the first harvest; before that, give `item=`. For quality, use `farmq`. Also on the bot bar: Farming → Farm a field. |
| `farmq` | `field=AREA seeds=AREA crop=NAME extras=store/leave stage=N`: quality farming for every field crop (CROPS.md "Decided quality run" and the groups' quality routines). Onions, garlic, beetroot: the harvest goes into the quality container and one empty tile is planted with the best single item there, looked for inside stacks too; crying onions are extras. Carrots, turnips, leeks: harvested fully grown, and also at exactly the stage typed in as `stage=` (plants in between wait); seeds and produce both go to the container, and the tile is planted with the best seed pile of 5 or more or the best single produce, whichever is better (seeds on a tie). Lettuce, watermelon, pumpkin: each head, melon or pumpkin is picked up and Split or Sliced for its seeds; the leaves and slices are extras. One line goes to #information at the end. For the seed crops: Harvests every ripe tile of the quality field (1x1 plowed tiles between paved ones) and stores each harvest's seeds in the seed area's containers, each pile in a square of its own (Shift+click, never merged; never barrels). Then it plants **one** empty tile from the best pile of 5 or more; if the best pile has fewer than 5, that pile is dropped onto the next-best pile with room (50 at most), then the next, until there are 5. The rest goes back. Straw, fibres and leaves are stored (`extras=store`) or left to decay (`leave`). Schedule it every 2-4 hours: a crop only gets a new quality roll after about 3 hours. Bot bar: Farming → Farm for quality. |
| `swill` | `quality=AREA,AREA dry=yes`: farming surplus to swill (CROPS.md "Swill"). Only items on the **Swill list** (Options → Custom settings; each can have a minimum quality, below which copies are dumped in the Dumping zone instead). For every area, each Put item with a **keep amount** (click the item in the Areas window) is counted in that area (containers, barrels, stockpiles); what is above the amount is taken out (lowest quality first) and carried to the trough of the nearest area with the **Swill** role, Shift+Ctrl poured. Quality seed areas named in `quality=` have each chest brought down to half full, lowest quality first. A full trough is lifted, emptied into the cistern with the most room (cistern window: litres, quality; full at 2000 l) and put back where it stood; when every cistern is full, the lowest-quality one is emptied (its Empty button) and used. `deposit` sends Swill-list items that don't fit their area to the trough before Overflow. Bot bar: Farming → Surplus to swill. |
| `feed` | `threshold=LITRES` (default 1000): feeds swill (CROPS.md "Feeding swill"). Reads every feeding trough in areas with the **Swill consumers** role (full at 200 l). Trips: the Swill area's trough is read where it stands; if it still holds swill that is carried, else it is lifted and filled at the lowest-quality cistern; it is carried to the troughs that need swill and poured into each (right-click) until it runs dry, then back to refill, and put back where it stood. Then, only if every consumer trough is full and the cisterns hold more than the threshold in all (checked every trip), compost bins in **Compost** areas whose bar isn't at the top. If the cisterns run dry, it reports the troughs left unfilled. Bot bar: Farming → Feed swill. |
| `plants` | Scans every plant loaded around you (`gfx/terobjs/plants/...`), by kind: how many, the stages seen, whether the farming engine (`Crops`) and the crop stage markers (`CropMarker.STAGES`) know it, and a warning when a stage is above the known final one. Lists the kinds still needing data. Moves nothing; also saved to `~/.haven-bot/plantscan.txt`. Bot bar: Tools → Scan plants. |
| `plow` | `area=NAME times=N`: hand-plows a saved area over and over (the game's Hand plow action, then the area), e.g. to use up stamina to test drinking. `times=0` (default) repeats until stopped; the drink watcher still pauses it to drink. |

Add `continue` to a step to keep going to the next step if it fails.

## Staying alive while bots run
While any bot runs, it pauses to **drink** when stamina or energy drops below its set level, then carries on where it was. Milk raises both stamina and energy, so there is no eating: low energy is answered with milk too. It drinks **milk first**, from containers in the inventory, on the belt or in the hands (right-click → Drink), and water only for stamina, when there is no milk, if allowed. It keeps drinking, container after container (empty ones are skipped), until both are back at their "drink up to" levels, then stops the drinking itself (milk never stops by itself) and the job carries on. Settings: Options → Custom settings → Bots: "Bots drink when stamina or energy is low", "Drink below stamina" (default 50%), "Drink up to stamina" (95%), "Drink milk below energy" (50%), "Drink milk up to energy" (90%), "Drink water when there is no milk". It never interrupts while an item is on the cursor or a pile ghost is up; it drinks at the next step instead. **Out of milk:** give an area of milk barrels the **Milk source** role (Areas → roles). With no milk left, the bot goes to the nearest Milk source, fills its empty (or part-milk) waterskins, jugs and buckets from a barrel of milk there, puts each back where it was (inventory slot, belt, hands), walks back and drinks. With nothing to drink it says so and tries again a minute later.

## Troubleshooting
**What is this?** Options → Custom settings → **Show internal names**: hovering an item (inventory, belt, containers) adds its internal name to its tooltip, and hovering an object in the world (a plant, a chest, a pile) shows its internal name and stage/marker number. Or type `:bot near` (or `:bot near 5` for 5 tiles) to list the objects around your character in the bot log, nearest first, with their internal names and stage numbers, and the item on your cursor; handy for a crop the bots don't know yet.

Under the status in the bot menu, **Now:** shows what the bot is doing and for how long (e.g. "Walking: stuck (3 of 10)"); if that time keeps growing, it is stuck on that step. **Copy log** copies the last 200 bot log lines, with times, to paste into a message. The same lines are kept in `.haven-botbotlog.txt` (trimmed automatically).

## Scheduler (runs while you're away)
The **Scheduler** is a window of its own that starts the game for you at set times, logs in, runs a scenario or bot with the settings you chose, logs out and closes the game. Start it with **`Scheduler.bat`** in the client folder (with MarioClient.exe: in the `client` folder). Closing its window keeps it running in the system tray (right-click the tray icon to quit); `Scheduler.bat --minimized` starts it in the tray.

1. **Accounts** tab → Add: a name for you, the login user name, and a login token. Easiest: log in once in the game with the login saved ("Login saved" on the login screen), then press **Use a login saved in the client** and pick it. Add the character names, comma separated. Tokens stay in the Scheduler's files on this computer and reach the game only through a one-time file it deletes at once.
2. **Schedules** tab → Add: account, character, what to run, when, and a time limit.
   - **What to run:** any bot, with its settings as a form (areas from your saved areas, bulk or quality, numbers...), or a **Scenario**. If the scenario's steps use variables like `$AREA` or `$MODE`, a field appears for each, so one scenario ("farm pumpkins") can be scheduled for different fields and modes. The job line below shows what will run.
   - **When:** every day at a time, on chosen days at a time, every N hours, or once at a date and time.
   - **Time limit:** the run is ended after that many minutes.
3. It checks every 20 seconds; due schedules run one at a time. **Run now** runs one straight away. A schedule missed while the computer was off runs once when the Scheduler is next running.
4. **History** lists every run with its result; double-click one to see its bot log. A failed run also saves a **screenshot** of the game at the moment it failed (Open screenshot).

Notes: the game must not already be logged in to the same account when a run starts. The computer must be on (not asleep) and the Scheduler running. Data, tokens and run logs are in `.haven-bot\scheduler\` in your user folder.

**Scenario variables.** In a scenario step, `$NAME` is filled in by whoever runs it: `scenario name=Pumpkins AREA="Pumpkin field" MODE=quality` with the step `farm area=$AREA mode=$MODE`. Values with spaces go in quotes. A scenario run without a value it needs says which one is missing.

**Bot settings.** Right-click a bot on the bot bar (or one that opens a Run box) for a form of its settings: area lists (areas with the bot's role first), choices like bulk/quality, yes/no boxes, numbers.

### In-game schedules (the old way)
In the bot menu's Schedule box, or with `:bot sched ...` (the client must stay logged in; no auto-login):

    every 60 harvest field=field storage=storage
    daily 06:30 harvest ; store

- Schedules are saved and survive restarts.
- A job that comes due while another is running waits for it to finish.
- Each step is limited to 90 minutes, and is stopped if it does nothing for 5 minutes. Both limits are in `BotManager.steplimit` and `BotManager.stalllimit`.

## Pathfinding
- **Obstacle data:** A* over the loaded map, using object hitboxes from the `obst` resource layer. Blocked tiles are listed in `Pathfinder.blocktiles`.
- **Stuck recovery:** marks the spot blocked, sidesteps and replans. After repeated failures it tries a narrower clearance. It gives up after a hard limit rather than stalling.
- **Learned hitboxes:** objects without hitbox data that the walker gets stuck on get a learned hitbox, saved in `~/.haven-bot/hitboxes.txt`.
- **Moving animals and players:** their server-sent movement is projected about 1.5 s ahead and treated as an obstacle. The path ahead is re-checked several times a second. If something keeps crossing it, the walker waits briefly.

## Files
Everything is under `~/.haven-bot/`:
- `nav-CHR.txt`: routes and places
- `areas.txt`: areas (shared by all characters)
- `schedule-CHR.txt`: schedules
- `hitboxes.txt`: learned hitboxes
- `fulllooks.txt`: how full containers look (learned; delete it to start over)

## Writing a bot
1. Extend `haven.bot.Bot`.
2. Use `BotContext` for:
   - movement: `go`, `zone`, `approach`, `interact`
   - waiting: `waitidle`
   - inventory: `items`, `take`, `transfer`, `freeslot`
   - item quality: `q`
3. Register the bot in `BotManager.registry`, and optionally add a template in `BotWindow.templates`.

## Self test (`selftest`)

`selftest only= pause=3 area=` checks the client's own features on a test character and says PASS, FAIL or SKIP for each: the settings tabs, the HUD pieces, the Sort button, sorting the inventory and a test container (it mixes them up first, then checks the order and that nothing went missing), container windows beside each other, study time on items, quick slots, an equip set (takes a worn item off and lets a set put it back on), item drop protection, and the world overlays, which are only shown for you to judge.

- Use a test character kept in a fenced test area (bots never open gates). Give the area the **Self test** role, or leave it without: the bot then uses the containers within 15 tiles.
- In the area: two chests or cupboards next to each other with a handful of one-square items of a few kinds and qualities, and a curiosity. On the character: something in a hand, a few one-square items, one free inventory square.
- Run it as a scheduled run with "Record runs" on (or `!run N` from Discord): each check is a line in the video's events list, so `!clip` can jump to it. The report is `~/.haven-bot/selftest.txt`; the totals go to #information; a run with a failed check ends FAILED.
- `only=sort,equip` runs just the checks whose names have those words; `pause` is how many seconds things judged by eye stay on screen.
