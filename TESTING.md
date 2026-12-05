# In-game checks

Everything built but not yet tried in the game. Tick a box when it works; if it doesn't, send the bot log (bot menu → **Copy log**) and say what you saw. Already confirmed things are listed in CLAUDE.md under "Verified in game by the owner".

Many bots show what they are doing in the bot menu's **Now:** line and in the log; the expected log lines are quoted below.

## Scheduler
Start `Scheduler.bat` (in the `client` folder with MarioClient.exe).
- [ ] The Scheduler window opens with Schedules, Accounts, History and Settings tabs; closing it leaves a tray icon (Open / Quit).
- [ ] Accounts → Add → **Use a login saved in the client** lists your saved login and fills the user name and token.
- [ ] **Find characters** in the same form: about a minute later the Characters box is filled with the account's characters (the client logs in with the token, lists them and closes).
- [ ] **Launch game** (top right of the Scheduler): the game opens with the latest build; `!update` while it is open still rebuilds.
- [ ] Options > Custom settings > **Invert mouse wheel**: camera zoom, scroll lists and hotbar pages all turn the other way; stays after a restart; not copied to the laptop.
- [ ] Bot Run box (right-click a bar bot): the area / scenario list shows every area, with a scroll bar when there are more than 12, and is never cut off by the window (it opens above the button near the bottom of the screen).
- [ ] `farm` with only small seed stacks left (3-4 each): "Merging a stack of 3 seed-flax onto the stack of 4", then the last tiles are planted.
- [ ] Areas: roles **Quality seeds** and **Normal bulk seeds/produce** in the role list (game and Scheduler). A Quality seeds area with Flax seeds under Put and Take is never fetched from or stored into by `farm`, `fetch` or `deposit`.
- [ ] `farm` replanting, still to see: a second run within the hour says "Using the reading of …" and opens nothing just to read; with barrels and bulk chests together, the best first across both; piles only when containers and barrels run short.
- [ ] `farmq` with Quality seeds left empty finds the Quality seeds area; `swill` with no quality areas uses every Quality seeds area.
- [ ] Schedules → Add: choosing a bot shows its settings as a form; choosing a scenario with `$AREA`/`$MODE` steps shows a field for each; the Job line follows.
- [ ] **Run now:** the game starts by itself, logs in, picks the character, runs the job, logs out and closes.
- [ ] History shows the run as OK (or FAILED with why); double-clicking shows its bot log.
- [ ] A failed run also has a screenshot of the game (Open screenshot in its log window).
- [ ] A schedule set a few minutes ahead (Every day at HH:MM) starts by itself on time.
- [ ] Running it twice in a row works (the login token keeps working after the first run).
- [ ] A wrong character name: the run ends after about 5 minutes with "couldn't log in or pick the character".
- [ ] A scenario missing a variable value fails with "needs a value for AREA".

## Bot settings forms
- [ ] Right-clicking a bot on the bot bar opens its Run box as a form (e.g. Empty inventory: How = bulk/quality; Hand plow: Area list).
- [ ] The area list puts areas with the bot's role first; the Job line updates as you change the form; Run starts it.
- [ ] An area name with spaces works (it is put in quotes).

## Bot bar
- [ ] A column of four steel buttons (Storage, Farming, Travel, Tools) at the left edge, halfway down.
- [ ] Clicking a category opens a strip of its bots beside it; clicking it again closes it.
- [ ] Hovering a bot shows its name and what it does.
- [ ] Empty inventory starts at once; Hand plow opens a **Run** box with `plow area=AREA times=0`.
- [ ] In the Run box, clicking an area name fills in AREA; Run (or Enter) starts the bot.
- [ ] While a bot runs, a gold gear shows at the end of the bar; hovering it shows the job and what it's doing; clicking it stops the bot.
- [ ] In Edit HUD mode (Ctrl+Shift+H) the bar can be dragged, and right-clicked to turn into a row.

### Organize bots (Tools → Organize bots)
- [ ] The window lays out properly: categories on the left, bots on the right, buttons and name/icon fields below each.
- [ ] New category, rename (Name + Set), icon (◀ ▶), Up/Down and Delete all show on the bar straight away.
- [ ] Deleting a category puts its bots under "Not on the bar"; Move to puts one back.
- [ ] Bot Up/Down and Move to change the order and category on the bar.

### Your own buttons
- [ ] In a Run box, fill in the job (e.g. `plow area=field times=0`), name it, press **Add to bar**: a new button appears in the same category.
- [ ] Clicking it runs the job straight away, without a Run box.
- [ ] In Organize bots it shows as "(yours)" and can be renamed, re-iconed and deleted.

### Bots on the hotbar
- [ ] Dragging a bot from the bar's strip onto an empty hotbar slot (any of the three hotbars) shows its icon there.
- [ ] Clicking the slot, or pressing its key, runs the bot.
- [ ] Right-clicking the slot clears it.
- [ ] Dropping a bot on a slot with a game action says "That hotbar slot is in use".
- [ ] After relogging, the bot is still in its slot.

## Belt as a line
- [ ] The equipped belt shows as one line of slots above the hotbar; no box window opens for it (also not when hovering the belt in the equipment).
- [ ] The slots match the belt's items; left-click picks up, dropping a held item puts it in that slot, right-click gives the item's menu, tooltips show.
- [ ] In Edit HUD mode the line can be dragged and right-clicked to turn vertical.

## Drinking (any bot)
Run **Hand plow** to use up stamina, with milk in a flask or waterskin.
- [ ] Below the "Drink below stamina" level the bot pauses: "stamina N%: drinking milk" (the log shows the liquid's name).
- [ ] It drinks from a flask **in the belt**, not only in the inventory.
- [ ] It stops drinking at the "Drink up to stamina" level (default 95%) and carries on: "Back to stamina …; carrying on".
- [ ] With two part-full flasks: "That one is empty; moving on to the next", until the level is reached.
- [ ] Energy: below "Drink milk below energy" it drinks milk until "Drink milk up to energy"; water is not used for energy.
- [ ] It never drinks while holding an item on the cursor or with a pile ghost up.
- [ ] **Milk source:** with an area of milk barrels given the Milk source role and empty flasks, it goes there ("Out of milk: getting more from …"), fills them ("Filled N container(s) with milk"), comes back and drinks.

## Hand plow bot
- [ ] `plow area=NAME` uses the game's Hand plow on the area, pass after pass, logging "stamina A% -> B%".
- [ ] Stamina keeps dropping on already plowed ground (if not, say so).

## Farming: onions and garlic (bulk)
Needs: a field area with a Crop role named after the crop (e.g. "Red Onion"), and a storage area whose Put list has the onions (a Take area is optional: without one, it fetches from the storage area).
- [x] Bot bar → Farming → **Farm a field** (or `farm area=NAME`): it goes to the field and harvests only the ripe plants (green circles).
- [x] With a nearly full inventory it stores the harvest ("Inventory nearly full: storing the harvest"), comes back and carries on; your other items stay in the inventory.
- [x] The first harvest of a crop logs "… gives gfx/invobjs/… (remembered)".
- [x] After the harvest: "N tiles to replant (trip 1) …", it replants the field (Shift+right-click a single onion, area), fetching only what is missing.
- [x] With the latest update: the log says "harvested N" counting plants (not Harvest clicks), and each Harvest is left to finish before the next plant is clicked.
- [x] A field bigger than the inventory holds: it goes back for more ("trip 2", "trip 3"…) until "the field is fully planted".
- [x] A tile the game's planting walk can't reach (an object in the way): "planted N more one at a time (the planting walk didn't reach them)", walking around the object.
- [x] On a computer without calibration: after the first storage trip finds full cabinets, later trips skip them ("Skipping N container(s) that look full").
- [x] A plowed field with only one plant: it harvests it and replants all the onions it got ("… carried"), even with nothing to fetch; running it again plants more.
- [x] A freshly plowed field with nothing planted: "nothing ripe …; going straight to planting", then it fetches onions from your storage area and plants them (also before the crop was ever harvested, if the onion is in an area's Put or Take list).
- [x] Leftovers are stored after replanting.
- [ ] A crop-role name the bot doesn't know gives a clear message listing the crops it knows.

## Farming: wheat, barley, millet, flax, pipeweed (bulk)
- [ ] Hemp (`farm`, crop hemp): harvested at stage 4 like flax, seeds stored or replanted 5 a tile, the hemp fibres on the ground picked up and stored. (Stage 3 buds aren't harvested.)
Needs: a field with a Crop role (e.g. "Wheat"), a seed storage area whose Put list has the seeds (barrels or containers), and an area whose Put list has the straw / fibres (stockpiles or containers).
- [x] It harvests the ripe plants; the seeds go into the inventory and the log remembers them ("Wheat gives gfx/invobjs/seed-…").
- [x] At 5 free squares the seeds go to storage (barrels first, all stacks poured with one Shift+Ctrl right-click) and it comes back; at the end no seed stacks are left over.
- [x] After replanting and storing the leftover seeds: "Picking up … from the field", then "picked up N item(s) from the field (straw)", and they are stored.
- [x] Replanting: "N tiles to replant … fetching up to N×5 more", seeds taken from a barrel (Take, 50 at a time), and it plants pass after pass (a 50-seed stack plants 10 tiles) until "the field is fully planted".
- [ ] Pipeweed (not yet: no ripe pipeweed): it picks up the fresh tobacco leaves (gfx/terobjs/items/tobacco-fresh) it dropped.
- [ ] A new fibre or straw pile placed with the character standing clear of it (or, if the game refuses the spot, the ghost cancelled and the item put back, no hang). Not yet seen: so far the fibres fitted in existing piles.

## Farming: the crops added on 2026-12-03 (bulk)
- [ ] Green kale, poppy: like flax; the kale / poppy flowers (and any pods) on the ground picked up and stored.
- [ ] Radish: seeds and radishes into the inventory; radishes stored, seeds replanted 5 a tile ("Radish gives …seed…"). With extras=leave: the radishes dropped right after each harvest ("Dropped N item(s) that aren't replanted").
- [ ] Red, yellow or white onion: a crying onion is never learned as the crop's item nor replanted; stored ("store") or dropped right after the harvest ("leave").
- [ ] Beetroot: like the onions (1 a tile), leaves picked up afterwards.
- [ ] Lettuce: after the harvest it picks up every head, Splits each one in the inventory (seeds and leaves), stores the leaves, replants with the seeds. Only heads are picked up, never leaves left from before. With extras=leave the leaves are dropped right after each Split.
- [ ] Watermelon: picks up the melons (2x2), Slices each (3 slices and seeds), stores the slices, replants with the seeds. Only melons are picked up, never old slices; with extras=leave the slices are dropped right after each Slice.
- [ ] Pumpkin: picks up each pumpkin (3x3; if it lands on the cursor for lack of room, it drops it, stores, and comes back for it), Slices it (8 slices and seeds), stores the slices, replants with the seeds.

## Farming: carrots, turnips, leeks (bulk)
Right-click Farming → Farm a field for the settings: **Harvest at stage** (a number, as in farm for quality) and **Replant with** (any / seeds / produce).
- [ ] Harvest at stage empty: only fully grown plants. With the seed stage typed (carrot 3, turnip 1, leek 2): those and fully grown ones; plants in between wait (also for "Only harvest when the whole field is ripe"). The log's first line says "harvested at stage N or fully grown".
- [ ] Seeds and produce are remembered separately ("Carrot gives gfx/invobjs/seed-…" and "… gives gfx/invobjs/carrot").
- [ ] Replant with "seeds" uses 5 seeds a tile, "produce" 1 a tile; "any" uses seeds first (carried, or fetched from storage) and the produce only when there are no seeds.
- [ ] Leeks (1x3): it goes to storage before the inventory can't take two more leeks, not only at 5 free squares.
- [ ] Produce goes to its stockpiles or containers, seeds to barrels or containers, as the areas' Put lists say.

## Farming for quality: wheat, barley, millet, flax, pipeweed
Bot bar → Farming → **Farm for quality** (right-click for its settings): **Quality field**, **Quality seeds** (the area with the seed chest), Crop (empty: the field's Crop role), **The rest of the harvest** (store / leave). Or `farmq field=NAME seeds=NAME`.
- [ ] It harvests every ripe plant in the quality field, and stores each harvest's seeds in the chest in a square of its own (never on top of other seeds).
- [ ] With two ripe tiles, both are harvested in one go (their seeds stay separate piles in the inventory), then stored in one trip, each pile in its own square.
- [ ] It plants one empty tile with the best pile of 5 or more, and puts the rest back in a square of its own. The log says which pile ("planting from 18 at q20.0").
- [x] Best pile under 5 (e.g. 3): it takes that pile and the next-best pile with room into the inventory, drops the small one onto the other (log: "planting from [3 at q…, 15 at q…]"), plants one tile, and puts the rest back. Seen 2026-12-05 in the scheduled scenario: carrot [3 at q500.0, 13 at q500.0] and radish [4 at q113.0, 18 at q113.0] merged and planted.
- [ ] Not enough seeds for a tile: the log says so and nothing is planted.
- [ ] Extras "store": the straw, fibres or leaves on the ground are picked up and stored. "leave": they stay on the ground.
- [ ] Scheduled every 2-4 hours through the Scheduler: it logs in, does one run, logs out.

## Farming for quality: the other crops (2026-12-05)
Same bot (Farming -> **Farm for quality**); the quality container must be in the Quality seeds area (or named under Quality seeds).
- [ ] Onion, garlic or beetroot: every ripe tile harvested, the onions put in the quality container, then "planting with the best single ..., q..." and one empty tile planted. Check in the container that the one taken was the best, also when it sat inside a stack (the stack is one smaller). (Seen 2026-12-05: red onion q522.0 and yellow onion q508.0 harvested, stored and the best single planted; whether it was the best, and from inside a stack, not checked yet.)
- [ ] A crying onion from the harvest: with "store" it goes to its own area, with "leave" it is dropped on the ground right after that plant's harvest; never into the quality container, never planted.
- [x] Radish with "leave" (2026-12-05 scenario run): the radish dropped right after the harvest ("Dropped 1 item(s) that aren't replanted"), seeds stored, the tile planted from seed piles.
- [ ] Radish with "store": the radishes go to the area that lists them under Put.
- [x] Carrot with stage=3 (owner, 2026-12-05): the stage 3 plant (seeds) and the fully grown one (carrot) harvested, a plant below stage 3 left, seeds and carrot stored apart; seeds q500.0 against carrot q500.0: seeds planted (tie), #information line posted.
- [x] Turnip with stage=1 (owner, 2026-12-05): both stage 1 plants harvested for seeds, a stage 0 plant left, piles stored apart, one tile planted from the best pile (13 at q484.0), #information line posted.
- [ ] A plant in between (e.g. turnip stage 2 with stage=1, leek stage 3 with stage=2) is left until fully grown.
- [ ] Multi-stage planting the produce: a carrot (turnip, leek) better than every seed pile gets planted instead of seeds.
- [ ] Carrot, turnip or leek with **Harvest at stage** empty: only fully grown plants are harvested. With a number (e.g. leek 2): plants at exactly that stage and fully grown ones; a plant in between is left.
- [ ] Carrot, turnip or leek planting: the log says "seeds [...] (q... together) against the best ... q...: planting the seeds/produce" and the better one is planted; equal: seeds. Fewer than 5 seeds in all: the best single produce.
- [x] Lettuce with "leave" (owner, 2026-12-05): 3 heads picked up and Split, seed piles stored in squares of their own, one tile planted from the best pile (18 at q508.0), the rest put back, leaves left on the ground. (Splitting merges seeds of the same quality in the inventory: fine, owner.)
- [ ] Lettuce with "store": the leaves go to their area.
- [x] Watermelon with "leave" (owner, 2026-12-05): both watermelons from the ripe tile picked up and Sliced, seed piles stored apart, one tile planted from the best pile (31 at q198.0), slices left on the ground, #information line posted.
- [ ] Pumpkin the same with Slice; a pumpkin needs a free 3x3 in the inventory ("No room for a pumpkin: storing first").
- [x] #information after a run: "Quality farm Lettuce (Lettuce Quality Field): harvested 3 tile(s) (q505.0-q508.0); planted 1 tile with seeds q508.0; best left in storage q508.0".
- [ ] #information with no empty tile: "no empty tile, nothing planted".
- [ ] The seed crops (flax, wheat...) still work as before.

- [ ] `swill` on a quality chest with gaps: after it is down to half full (or if it already was), the log says "packed the quality chest ... to the top, best first (N moved)" and the chest shows its piles from the top-left with no gaps, grouped by item, best quality first; no seed piles merged except those within 0.5 quality of each other (below).
- [ ] Merging close piles: a quality chest with piles of the same seed at e.g. q508.9, q508.5 and q508.1 (each under 25): after `swill`, the log says "merged 1 seed pile(s) ... (within 0.5) before counting", and the chest's count ("holds N item(s)") is taken after that merge, so less goes to swill; 508.9 and 508.5 are now one pile (about q508.7), 508.1 is still its own pile; no pile over 50; the chest is packed again with no gaps. `swill dry=yes` merges nothing.

## Storage
### Empty inventory into containers
- [ ] Bulk: items go into the area's chests or cabinets in one Shift+Ctrl move per kind (a few seconds, not one by one).
- [ ] Quality mode (`deposit mode=quality`): lowest quality first, best kept in the inventory.
- [ ] A container with free squares but no room for a big (e.g. 2x2) item: "has N free square(s), but none of our items fits there", and the bot moves on.
- [ ] A full container: "has no free squares; trying the next one", without trying an item.

### Overflow, dumping zone, cut-offs
- [ ] Items with no area of their own, or whose area is full, go to the nearest Overflow area's containers, then the next one when full.
- [ ] Items on the dump list are dropped on the ground in the Dumping zone.
- [ ] A dump-list quality cut-off (e.g. q10): copies below it are dumped even if they have an area; better copies are stored.

### Barrels and fetch
- [ ] Seeds and other bulk items are poured into the area's barrels before chests (bulk mode only).
- [ ] `fetch item=NAME count=N` takes them from the nearest area that lists the item under Take: barrels, then containers, then stockpiles.
- [ ] `fetch … mode=quality` skips barrels and takes the best from containers.

### Full piles and containers by their look
- [ ] After `calibrate`, full piles and full cabinets are skipped without walking over: "Skipping N pile(s) that look full", "Skipping N container(s) that look full".
- [ ] A new pile of a calibrated kind is placed with Shift+Ctrl and the log says "the new pile at … took N".
- [ ] A kind that isn't calibrated: the first new pile gets one item, is opened ("calibrating …: new pile holds 3/80"), then filled.

### Calibrate
- [ ] `calibrate reset=yes`: the pile cycle takes one item out of a full pile, puts it down alone in the Stockpile calibration zone, **takes it back out** (the one-item pile disappears) and **puts it back**: "put the item back into the stockpile-trash".
- [ ] The container cycle empties the cabinet completely again; the log does not end with "some filling material is still in the metalcabinet".
- [ ] The summary ends with both kinds "calibrated".

## Item numbers
- [ ] A stack of items (e.g. onions, carrots) shows a quality: the average of the items in it (hover the stack's contents to compare).
Options → Custom settings → **Item numbers (count and quality)**.
- [ ] Items in the inventory show quality in the chosen corner (default top right, on a dark backing) and stacks show their count (default bottom right); the game's own count is gone.
- [ ] Changing a corner, size, color or backing changes the items straight away.
- [ ] Quality colors follow the rules (default: under 10 grey, 10 white, 30 green, 60 blue, 100 purple, 150 gold); editing a number (Enter), clicking a swatch, Add rule and x work.
- [ ] A bucket or waterskin shows its contents' quality in the contents color.
- [ ] "Show one decimal" shows e.g. 27.4.
- [ ] Unticking "Custom item numbers" brings back the game's own look.
- [ ] Settings are kept after restarting the client.

## Crops
- [ ] Barrels show what they hold written over them ("water", seeds…); empty barrels show nothing; Options → Custom settings → "Show what barrels hold" turns it off.
Options → Custom settings.
- [ ] "Show crop stages": a circle over each crop in a field; red when just planted, yellow/lime with the stage number while growing, green when ready to harvest.
- [ ] Carrots show blue at stage 3, turnips at 1, leeks at 2 (their seed stage).
- [ ] The stage shown matches what you know of the crop (if a crop turns green too early or never, say which crop and what stage it showed).
- [ ] Wild plants and crops not in the table show a grey circle with their stage number.
- [ ] "Simple crops": after walking away and back, each crop is a single plant in the middle of its tile; fields look much lighter.
- [ ] The game runs smoother over big fields with Simple crops on.

## Show internal names
- [ ] Options → Custom settings → "Show internal names": hovering an item shows its internal name (e.g. gfx/invobjs/whiteonion) under its normal tooltip.
- [ ] Hovering a plant, chest or pile in the world shows its internal name and stage/marker number.

## Display
- [ ] Hidden houses: the outside door stays standing on the grey box and right-clicking it takes you in; opening and closing the door looks right.
- [ ] Other house types keep their doors too; nothing else of the house stays visible (if it does, say which house).
- [ ] Stairs, cellar doors and stairs, ladders, mine holes and gates stay visible when houses or walls are hidden.
- [ ] With boxes shown, right-clicking a door through the house's yellow box works.
- [ ] Hidden trees and boulders: their grey boxes can still be clicked (e.g. to chop).

## Areas window
- [ ] The roles menu (+) has a scroll bar when it doesn't fit, reaching every role down to Milk source; the scroll bar looks right in the steel style.
- [ ] Folders, roles, and Put/Take items filled by dropping items work as before.

## Scenarios (in game)
- [ ] A scenario with two or three steps runs them in order (`scenario id=N`), stops at a failed step unless "keep going" is set.

## HUD (from the original list)
- [ ] Minimap, menu grid, meters, buffs, calendar, hotbar and combat view sit properly in their frames; the minimap can be resized; button tooltips and hotkeys work.

## Swill
Set up: Options → Custom settings → **Swill list** (drop items; click one for a minimum quality). In Bots → Areas: give the area with the trough and cisterns the **Swill (trough and cisterns)** role; click a Put item to set how many the area keeps (the number shows in the item's corner).
- [ ] Keep amount: clicking a Put item opens a small "Keep in …" box; Set saves it and the number shows on the item. The box/heap badge still switches and keeps the number.
- [ ] Bot bar → Farming → **Surplus to swill** (`swill`, right-click for settings; "Only show the plan" first): the log lists each area's count against its keep amount ("holds 800 seed-flax, keeps 500: 300 to swill").
- [x] It takes the surplus out (containers lowest quality first, then barrels, then piles), carries it to the trough and pours it in with Shift+Ctrl (all of a kind at once).
- [x] Barrels: every barrel with something in it is opened, and its window decides what it holds and how much (log: "Barrel at …: <window text> -> 500 Flax Seed" or "-> not Flax Seed"); all matching barrels are added up. Works best with items dropped into the Put list (the game's item name is known), not typed.
- [x] After every trip (and when the trough is full): it opens each cistern (log: "cisterns in …: 1050 l q547.9, …"), lifts the trough, right-clicks the cistern with the most room, puts the trough back where it was facing the same way, and reopens that cistern (log: "emptied the trough into the cistern at … (1050 l -> 1180 l)").
- [ ] Every cistern full: if the trough's swill is worse than the worst cistern's, it presses the trough's Empty (log: "the trough's swill (… q…) is worse than the worst cistern"); otherwise it presses Empty on the lowest-quality cistern and pours there.
- [ ] Quality seed areas (setting): a chest more than half full gives its lowest-quality seeds until it is half full.
- [ ] Items below their Swill-list minimum quality go to the Dumping zone, not the trough.
- [ ] `deposit` (and the farm bots' storing): a Swill-list item that doesn't fit its area goes to the trough, before Overflow.

## Window log
- [x] Options → Custom settings → Bots → tick "Log every window that opens". Open a cistern by hand, then bot menu → Copy log: a line like `Window "Cistern": parts [...1050.46 l of Swill..., ...Quality...]; buttons [Empty]`.

## Feeding swill
Set up: Bots → Areas: **Swill consumers** role on areas with feeding troughs, **Compost** role on areas with compost bins. Bot bar → Farming → **Feed swill** (right-click: compost threshold in litres).
- [x] It opens every consumer trough and logs its litres; troughs below 200 l need swill. It also opens every chicken coop in those areas and logs its Fodder bar ("fodder 73%"); coops below the top need swill. Troughs are filled first, then each coop gets a pour; it reads them all again and does another round until all are full.
- [x] It lifts the Swill-area trough, right-clicks the lowest-quality cistern with swill (log: "filling the trough from the cistern at …"), carries it to the troughs that need swill and pours into each, comes back to refill while any still need it.
- [ ] Between trips the trough is put back at its spot and read; leftover swill is carried out first next time. At the end it stands where it was, facing the same way.
- [ ] Compost: only once every consumer trough is full and the cisterns hold more than the threshold (log says the stored litres each trip); bins whose bar is at the top are skipped.
- [ ] Cisterns dry: it puts the trough back and lists the troughs left unfilled.
- [ ] Water: give the area with the well and a barrel the **Water source** role. The bot logs which coops need water, empties the barrel if it holds something else, lifts it, right-clicks the well (it waits for the well's marker 2 -> 1 -> 2), carries it to the coops and pours into each. When the barrel's water plaque goes, it goes back to the well and carries on; at the end the barrel stands where it was. The log names the barrel's contents ("The barrel is full of water (…)"): tell me what it says.

## Scan plants
- [ ] Bot bar → Tools → **Scan plants** with all your crops on screen: one line per kind (count, stages seen, farming engine and marker data), then the kinds not in the farming engine and those with unknown stages. Paste the log for the missing crop data.

## Record my actions
- [x] Bot bar → Tools → **Record my actions** (click again to stop). Harvest something, pick it up, split or slice it: the bot log (Copy log) shows REC lines for each click (with the object's name and marker), the menu option chosen, items gained and lost in the inventory with their sizes, the cursor, and items appearing on or vanishing from the ground.

## Bee hive and mound bed reach
- [ ] Options → Custom settings: tick **Show bee hive reach** and **Show mound bed reach**. Each hive gets a yellow patch of tiles and each mound bed a green one, outlined along the tile edges, lying on the ground on slopes too. Untick: they go away.

## Excess quality seeds and best-first fetching
- [ ] Bots → Areas: make an area with chests, role **Excess quality seeds**, the seed in both Put and Take. Run Swill with your quality seed area: the quality chest's excess above half full goes into the excess chests ("N seed-… to the excess area …"), not to swill; items without an excess area go to swill as before.
- [ ] `deposit` never puts bulk harvest into the excess area; `fetch` never takes from it.
- [ ] Bulk `farm` on any crop: after harvesting, it stores the harvested seeds/produce first, then replants with the best in storage (the fresh harvest included). With an excess area: it, takes the excess ("N excess quality … taken"), plants with it, and gets the rest from bulk storage, best quality first ("no more there; the rest comes from bulk storage").
- [ ] With seeds in several chests of a storage area, the farm's fetch takes the highest-quality ones wherever they are; the swill bot takes the lowest-quality ones wherever they are.

## Bulk seed sorting (quality-sorted barrels)
- [ ] Bots → Areas: an area with 5-10 barrels, role **Bulk seed sorting**, one seed in its Put and Take lists. `deposit` (or a farm's storing): the log lists every barrel ("N barrel(s): 3730 at q12.0; empty; …"), then each stack goes in on its own: into the best barrel not better than it; better than all: an empty barrel; worse than all: the lowest. Check one barrel's quality before and after a pour.
- [ ] A barrel that gets full mid-pour: the rest of the stack goes to the next barrel by the rule.
- [ ] Bulk `farm` replanting that crop: "taking from the top barrel first (q…)".
- [ ] Swill (with a keep amount on the seed in that area): "taking from the lowest barrel first".

## Discord (Scheduler)
- [ ] **Send test messages** on the Discord tab: one in each channel.
- [ ] In the commands channel: `!help`, `!help add`, `!schedules`, `!bots`, `!bots farmq`, `!status`, `!runs`, `!log`.
- [ ] `!add Mario | every 3 | farmq field="…" seeds="…"` appears in the Scheduler window; `!edit N when=every 4 | limit=90`, `!pause N`, `!resume N`, `!delete N` then `!delete N yes`. A wrong bot name or time is refused with the reason.
- [ ] `!run N`: notifications get "▶ Started #N"; at the end "✅ OK #N …, 14 min 32 s" with the screenshot (❌ FAILED with why).
- [ ] `!shot` while a client runs: a picture of the game. `!stop` during a run: the bot stops and the run ends.
- [ ] Information channel: a `farm` run posts "Farm …: harvested N …; seed-… qX (qA-qB, n)"; `farmq` its pile qualities; `swill` the cistern total.
- [ ] Notifications: a bot with no progress for 10 minutes posts "⚠ A bot may be stuck"; nothing to drink posts a warning. The daily summary arrives at its time.
- [ ] Someone else typing a command: "Only the owner's account can give commands."
- [ ] `!update`: "Updating…", then "✅ Updated abc -> def: …" (or "Already up to date; rebuilt"), "Restarting the Scheduler…", and after a few seconds "Scheduler restarted after `!update`. Build: …". `!version` shows the same build. During a run it waits for the run to end. A broken build: "❌ Update failed …" with the error, and the Scheduler keeps working.
- [x] After an update, the next scheduled run uses the new build (2026-12-04: after `!update`, `!run 1` ran with the job-quoting fix).
- [x] (2026-12-04, walk test) Run recordings: a recorded run (Record runs on) posts in #run-videos with a thread; the thread gives the recording's length and the list "0:07  Planting..." of what the bot did. Reply in the thread ("1:20 it walked past the chest"): the reply is saved in `~/.haven-bot/scheduler/runs/run-….comments.txt`. A run with Record runs off posts nothing there.
- [x] (2026-12-04, walk test) `!clip 0:05` in that thread: "Cutting...", then a normal-speed, smooth video from 0:05 to as far as fits (the end time and the next `!clip` time are given when it doesn't reach the end). `!clip 0:05 0:20` stops at 0:20. A time past the end says how long the recording is.
- [x] (2026-12-04, walk test while locked: the walk recorded, the game kept drawing, 2.7 MB) Recording with the PC locked: add a schedule `walktest` (Walk test, under Travel on the bot bar: walks about 10 tiles away and back), lock the PC (Windows+L) before it starts, and `!clip 0:00` afterwards: the clip shows the walk, not black. If the thread lists "(the game stopped drawing…)", the game pauses its drawing while locked: tell Claude.
- [x] (2026-12-04, scheduled) Walk test: walks about 10 tiles (east, else another way) and back to where it started; "Walk test: walked 10 tiles east and back".
- [ ] Scheduled runs start zoomed out. Zoom where you like, Options > Custom settings > Bots > "Use this zoom for scheduled runs" ("Scheduled runs will start at this zoom."): the next run starts at that zoom.
- [ ] `!videos` lists the run videos with links. `!delvideo 2` removes that video and its thread from Discord (the PC keeps the files); `!delvideo older 7` removes those older than a week; `!delvideo 1 everything` also deletes its mp4s, frames and comments on the PC. `!delete` typed inside a run's thread deletes that thread and the recording on the PC (log and screenshot stay).
- [x] (2026-12-04) `!delvideo everything`: deletes every run thread in #run-videos and the recordings on the PC, also those whose threads were deleted earlier ("Also deleted the recordings of N run(s) whose threads were already gone"); the run logs and screenshots stay.
- [ ] `/login` (in the server or a DM with the bot): a form asks for the game user name and password; after sending, "thinking…", then (only you see it) "✅ Added account X; characters: A, B". The account shows in the Scheduler's Accounts tab and in `!accounts`; `!add A | …` works with it. A wrong password: "❌ Couldn't log in as X: the login was refused …". Nothing of the password shows in the chat.

## Shared setup (Supabase)
- [ ] Options > Custom settings > **Shared setup...**: Project URL, the sb_secret_ key, profile "Desktop", **Connect and sync now**: "Synced". In Supabase's Table Editor, table kv fills with rows (file:areas.txt, file:nav-…, pref …).
- [ ] On a second computer (profile "Laptop"): same URL and key; after Connect and a client restart, the areas, routes, bot bar, lists and scenarios are the desktop's; window places and HUD are its own.
- [ ] Change an area on the laptop while the desktop's Scheduler runs: the next scheduled run (a fresh client) has the change. Add an area on each computer: both exist everywhere afterwards. Delete one on one computer: it stays deleted on the other.
- [ ] Unplug the network, change something, plug it back: the status shows changes waiting, then up to date within a minute.

## Cookbook
- [ ] Hover or open containers with food (the item's details must load): bot bar Tools > **Cookbook** lists each recipe once, with its FEPs at q10, FEPs per hunger, energy and ingredients with percentages. Smoked food lists "Smoked with …". If ingredients show "(no ingredients listed)" for food that has them, tell me (the game's ingredient info has other field names).
- [ ] Search "pie", "from:carrot", "str2>3", "int>50%"; sort buttons (Str with +2 ticked sorts by Strength +2); Favourite and Save note on a selected recipe.
- [ ] Scheduler > Cookbook tab: the same recipes (after a client has started on that PC); double-click to favourite or note.
- [ ] Discord: `!recipe pie`, `!best str2`, `!best hunger 5`, `!fav`.
- [ ] With the shared setup on: a recipe seen on one computer is in the other's cookbook after its client starts.

## Characters and items (data)
- [ ] Play a minute, open a few chests in storage areas: `~/.haven-bot/items.txt` lists the items seen (name, size, quality range), `stock.txt` one line per chest opened (with its area), `chars.txt` your character (meters, attributes, equipment, inventory, belt contents, portrait). (Screens to view them come next.)
- [ ] Scheduler > **Characters**: each character played with this client: portrait, health/stamina/energy, attributes and skills, equipment, the inventory grid with pictures and qualities, belt contents. "Updated … ago".
- [ ] Scheduler > **Items**: every item seen, with picture, size, quality range, how many you own and where (areas, containers, characters), and which areas put/take it. Search works.
- [ ] Scheduler > **Areas**: pick an area, change its name, a role, its colour, add an item to Put (picked from the list) and set "stockpiles allowed" / "keep 500" in Options, Save. With the game running, the in-game Areas window shows the change within a few seconds, and a bot run uses it.
- [ ] Discord: `!char` lists characters with health/stamina/energy; `!char Mario` posts a picture of the sheet. `!item flax` shows owned counts, where, quality range and areas. `!area` lists areas; `!area Flax storage` shows it; `!area Flax storage | put add flax fibres pile keep 500` changes it, and the game's Areas window shows the change within seconds.
- [ ] Sync failure is reported: with a wrong key, the bot log has "Sync: couldn't send N change(s) to the shared database (failing since HH:MM): the database said 401 … The key was refused …" and #scheduler-notifications gets the same; after pasting a good key, "Sync: the shared database works again … change(s) sent" in the log and Discord.
- [ ] `farm` with "The rest of the harvest" = leave (`extras=leave`, wheat): harvests and replants as usual, logs "Farm: leaving the straw on the field (extras=leave)" and picks none up; with store (default) the straw is picked up and stored in its area (e.g. a straw stockpile area). With Straw on the Swill list and a keep amount on that area, `swill` takes the straw above the keep from the piles and pours it in the trough.
- [ ] Swill with a Swill list minimum (e.g. `Straw|q10`) and straw piles of mixed quality: after taking from the piles, the bot first drops the straw below the minimum in the nearest Dumping zone, then Shift+Ctrl-pours the rest into the trough in one go (no low straw goes in). With no Dumping zone: "low-quality straw still carried, so none of it is poured".
- [~] (2026-12-04: open gate walked through by `swill dry=yes`, one stuck-and-recover at the opening; closed gate not tried yet) Gates: with the gate between the wheat area and Qual Flax Seeds open, a bot walks through it (e.g. `swill dry=yes`); with it closed, the bot does not touch it and reports it can't reach the area. No bot ever opens or closes a gate.
- [ ] Runs side by side: two schedules on different accounts due at the same time both start (two game windows); `!status` lists both; `!stop N` stops only that one; `!shot N` shows that one's game. With "Most runs at once" = 1 (Settings) the second waits until the first ends.
- [ ] Same account busy: a schedule due while its account runs something else. "Wait": the table says "waiting for #N" and it starts when that run ends. "Skip" (`!edit N busy=skip`): "⏭ Skipped #N … the account is busy with #M" in #scheduler-notifications, and its next time is the next scheduled one.
- [ ] `!update` while runs go on: "no new runs start; I'll update when they have ended"; due schedules wait meanwhile; the update happens after the last run ends. Find characters on an account that is in a run refuses ("would throw its character out").
- [x] (2026-12-04, barley restart: "… Quality of harvest was - (nothing harvested). Total tiles harvested was 0. Quality of replanted field was 513.0 (513.0 / 513.0). Total tiles replanted was 360.") #information after a bulk `farm` run: "Bulk farming completed for Wheat. Quality of harvest was x (low / high). Total tiles harvested was N. Quality of replanted field was x (low / high). Total tiles replanted was N." The replanted quality matches the barrel(s) it took from (e.g. q516.0 if all came from that barrel); a run with nothing ripe says "- (nothing harvested)".
- [x] (2026-12-04, barley: first Shift+right-click took 75 straw; left the field 3 times after straw the owner put outside, stopped and came back each time; full inventory: stored and came back) Straw pickup after a wheat harvest: the bot Shift+right-clicks a straw and picks up the nearby ones in one go; when it stops, it does it again on whatever is left until the field is clear; if it walks out of the field after straw it stops, walks back and carries on; with a full inventory it stores and comes back. Faster than before, and no straw left in the field.
- [ ] Seed sorting storing: one quality carried: "Pouring all N stacks of seed-barley … at once", one pour. Mixed qualities: single stacks of the qualities with the fewest stacks go first, each into its barrel by the rule, without reopening the barrel after each; once one quality is left, one Shift+Ctrl pour. The barrels' qualities afterwards match what the rule gives (none averaged with a better one). A barrel that fills mid-pour is marked full and the rest go on by the rule.
- [ ] Dump cut-off with storing: carrying straw with a few below the Dump list cut-off, `deposit` (or the farm's storing) goes to the Dumping zone first ("Dropped N items in dumping zone"), then stores the rest with the fast Shift+Ctrl fill; no low straw in the piles. With no Dumping zone, the low ones stay in the inventory and the rest go in one by one.
- [ ] Scheduler Scenarios tab: New makes a scenario; Add step opens the schedule window's bot form (Run, Settings, Step line); OK adds the step after the chosen one; Change step / double-click edits it with the form filled in; Up/Down/Remove; "Stop at the first step that fails"; Rename/Copy/Delete. A step with `field=$FIELD`: scheduling the scenario asks for $FIELD. The game's Scenarios window shows the new scenario after a restart, and `!schedules` runs of it work.
- [ ] Farm with seeds below the Dump list cut-off and too few seeds in storage: "Farm: the field takes N …; storage has M …: storing up to K below the cut-off too", deposit "Storing K below the quality cut-off too, to replant with" and dumps only the rest; the inventory empties on each trip (no low seeds carried around); once storage holds enough for the field, later trips dump all low ones. Replanting takes the best from storage and plants the best stack first. With enough seeds in storage, all low copies are dumped as before.
- [ ] Area quality ranges: two straw areas, "Straw crafting" (Put Straw, to 419.9) and "Straw swill" (Put Straw, from 420, no top). Carrying straw of both kinds, `deposit` (or a farm's storing) puts each straw in the area its quality fits; the log lists both areas. A copy no range takes: "No area's quality range takes N straw", then swill / Dumping zone / Overflow as for items with no area.
- [ ] Priority: two areas whose ranges both take q500 straw (q400-q600 priority 1, q450-q550 priority 2): q500 straw goes to the priority-2 area first; when it is full, the rest to the other. Same priority: the nearer first.
- [ ] Editing ranges: in the game (Areas, click a Put item: keep, from/to, priority; its tooltip shows "q420 and up, priority 2"), in the Scheduler Areas tab (Options… on a Put item), and Discord `!area Straw swill | put add straw pile min 420 priority 2`. All three show the same.
- [x] (2026-12-04: 497 straw, keep 25: 270 with one Shift+right-click, then exactly 202 through the window, 472 poured) Swill taking straw from piles: a pile wholly surplus is emptied with one Shift+right-click; the last pile, where the keep amount stays, gives exactly the rest through its window (fast, 20 at a time); the area ends at its keep amount; straw below the Swill list minimum goes to the Dumping zone, the rest to the trough.
- [x] (2026-12-04: both read "it reads full (marker 7)") Feed, two troughs side by side needing swill: each is poured until it reads full (marker 7) — "it reads full" in the log for both; if one does not take it: "isn't full yet; pouring again", and failing that "didn't take swill … trying it again next round". No trough is called full while its marker isn't 7.
- [x] (2026-12-04: "it reads water full (marker 3)") Watering coops: a coop is ticked off only when it reads water full ("it reads water full (marker 3)"); with water left in the barrel but the coop not full: "pouring again", and failing that "didn't take water … next round".
- [ ] Feed, water check: after the swill, the character goes straight to the coop area to check water; it no longer walks back to a trough-only area (Animal Feed) first.
- [ ] Putting the barrel (watering) or trough (swill) back: it goes back exactly where it was picked up; the character stands on the side with the most room (not against the well) and does not get stuck; the log never says it is down while its ghost is still up.
- [x] (2026-12-04: both troughs opened and filled; then the trough put down cleanly with the 3-unit tolerance) Approaching from a side: two troughs side by side are both opened and filled (the second no longer "didn't open"); the character walks to a clear side of each object, not into a neighbour, and after closing a window steps back to where it stood. Storage trips (chests, barrels, piles) still work as before.
- [x] (2026-12-04: "Feed: 30 l of swill used (0 trough(s), 1 coop(s) filled); cisterns now 1197 l (117 l q515.5, 1079 l q557.9)") #information after a feed run: "Feed: N l of swill used (2 trough(s), 1 coop(s) filled; 1 coop(s) watered); cisterns now X l (…)"; a run where nothing needed swill: "Feed: no swill needed (…); cisterns now X l (…)".
- [ ] Farm "Only harvest when the whole field is ripe" (on): a field with some plants not ripe logs "N of M plants ripe …; waiting until all are ripe" and harvests nothing; fully ripe: harvests as usual. Stop a run mid-harvest, run again with half the field still unripe: "a harvest here was left half done: finishing it". Off: harvests the ripe ones as before.
- [ ] Re-check of a partly ripe field: in a scheduled run (e.g. the 4:00 AM scenario) a partly ripe field posts "Barley Bulk Field: 62% ripe (223 of 360); checking again at 05:10" in #information and "Re-check of Barley Bulk Field scheduled" in #scheduler-notifications; `!schedules` shows the one-time re-check; it runs only that farm step, deletes itself afterwards, and repeats until the field is all ripe, then harvests. Started by hand: only the percentage. "Check again after" 0: only the percentage.
- [ ] `!status` posts a picture card (steel, like the character card) with: the Scheduler build it runs (and "newer build pulled" after a `git pull` without restart), runs going on with the Now line, "Games open" (your own game shows "played by hand", a scheduled one "run #N"), storage used with its parts and free space, and a "Next scheduled" table (ID, Event, Starts) that fits on the phone without wrapping.
- [ ] Pathing test (`pathtest`, Tools > Pathing test): give an area with containers the "Pathing testing" role; the bot opens every container there one after another and logs each ("#3 cupboard: walking 2.1 s (side +y (row, remembered), room 3.4), opening 0.6 s") and a summary in #information ("Pathing test AREA (new approach, rows order): 10 containers in 41.3 s …"). Approach "both" runs the old way (nearest first) then the new one from the same start, for comparison. In a row of cabinets the new way should pick the front for every cabinet and walk the row end to end.
- [ ] Stockpile testing (`piletest item=straw`, Tools > Stockpile testing): in an area with the "Stockpile testing" role, takes the item out of the piles and puts it all back; #information: "Stockpile testing AREA (new approach): took 248 straw in 12.3 s (2 piles, walking 6.1 s), put 248 back in 9.8 s (…)". In a tightly packed block, the new approach never walks toward a pile in the middle of 8 others ("N buried pile(s) passed over") and empties the outer piles first; a middle pile is used once a neighbour is gone. Approach "both" compares with the old way.
- [ ] Container testing (`conttest item=NAME`, Tools > Container testing): the same with the cabinets/chests of an area with the "Container testing" role; everything taken ends up back in the containers.

## After a game update (game facts and game check)
- [ ] Game check (`gamecheck`, Tools > Game check), standing near your barrel, cistern, trough, compost bin and chicken coops with a drink carried and a ripe field in sight: it opens each object once and closes it, opens the drink's menu and a ripe crop's menu and cancels them (nothing drunk, harvested or moved). #information: "Game check: N OK, 0 changed, M not checked (report in gamecheck.txt)". The bot log lists every fact; "not checked" ones say why (e.g. "the nearest trough isn't full").
- [ ] A changed fact is reported: e.g. type `!fact win.cistern Cisternx` in Discord, restart the game, run the check: it reports "CHANGED win.cistern … the cistern's window is now called "Cistern", not "Cisternx"" with "-> !fact win.cistern Cistern", an alert in #scheduler-notifications, and the run ends FAILED. `!fact win.cistern default` puts it back.
- [ ] `!facts` shows the last check and the facts changed from their defaults; `!facts trough` lists the trough facts; `!facts all` every one.
- [ ] Quick check: once a day at the game's start, in the background, the names are asked of the server (`gamecheck-quick.txt` in `.haven-bot` appears); nothing posted while all are there.
- [ ] Nothing else changed: farm, swill, feed, deposit and fetch work as before (they now read their names and numbers from the facts list).

## HUD after the GameUI move (2026-12-05)
- [ ] The movable HUD is exactly as before: every module where it was, Edit HUD (Ctrl+Shift+H, `:hud`, the buttons), extra hotbars with Shift/Ctrl+number and page scrolling, bots on hotbar slots, map buttons and resizing, the meter column, console messages above the chat, Ctrl+Shift+B/N/X/V, `:view`, `:bot`.
- [ ] With the theme off (Options > Interface settings, restart): the stock HUD as before.

## Custom settings in tabs (2026-12-05)
- [ ] Options > Custom settings shows tabs down the left (Items, Objects, World look, Performance, Map, Interface, Controls, Combat & safety, Bots) with a bar beside the open one; the window keeps its size between tabs.
- [ ] Every earlier setting is still there and still works: Items (Item numbers), Objects (boxes, crop stages, barrels, bee hive and mound bed reach, internal names), World look (night vision and brightness, simple crops, hiding objects and its kinds), Performance (ground clutter, weather, view distance), Interface (Cookbook, Shared setup, new: Edit HUD), Controls (invert mouse wheel), Bots (dump and swill lists, scenarios, drinking levels, zoom for scheduled runs, window log).
- [ ] Closing and reopening the page returns to the tab last open; Back and Video settings work from every tab.
- [ ] `:view` and the bot menu's Display button now open the Custom settings page itself (they used to land on the main Options page).

## Inventory and item changes from the other clients (2026-12-05)
All on Options > Custom settings > Items.
- [ ] **Sort button**: every window with an inventory (your own, chests, cupboards) has a Sort button under the inventory (to its right if something is in the way); the window grows to fit it; the belt's and stacks' pop-ups have none. Unticking "Sort button on inventory windows" hides them.
- [ ] Sort: one-square items and stacks end up grouped by name, best quality first, from the top-left; bigger items don't move; "Sorted (N moved)" or "Already sorted" is shown; nothing is left on the cursor. Watch what happens when an item is dropped on a stack of its own kind that has room (it may join the stack instead of swapping).
- [ ] Sort refuses while a bot runs and with an item on the cursor; closing the window mid-sort stops it cleanly.
- [ ] **Container windows beside each other**: with it on, opening a second chest puts its window beside the first, not on top; off: as before.
- [ ] **Stack contents only with Shift**: on: hovering a stack shows nothing until Shift is held; off: as before.
- [ ] **Progress as a number**: items with a progress pie (curiosities being studied, things drying) show a percentage in the middle.
- [ ] **Study time**: curiosities show the real time left along the bottom ("5h 12m"); in the study window it counts down. If nothing shows, the game names that info differently: paste the item's window-log lines (facts `info.curio`, `info.curio.time`).
- [ ] **Drop protection**: "into water": standing in water, clicking the map with an item held does not drop it and says why; Ctrl+click drops it; on land it drops as usual. "anywhere": never drops without Ctrl. Placing stockpiles and using a held item on objects still work.
- [ ] **Equip sets**: the window opens from the Items tab; clicking a box with an item held remembers it (the item stays on the cursor) and shows its picture; right-click empties the box; names can be changed; all kept after a restart, per character.
- [ ] Equip: the Equip button, and a key set under Keybindings > MarioClient > Equip set N, put the set's items on from the belt or inventory; what they replace goes into the squares they came from; "already on", "not in the belt or inventory: X" are said when so. Try: sword and shield from the belt; back to a two-handed weapon (does the game take both off?); two traveller's sacks.
- [ ] **Quick slots**: ticking a slot (Left Hand, Belt, Cape...) shows it on the HUD under the character box; Edit HUD moves each one on its own and the place is kept; clicks, right-clicks and tooltips work like in the equipment window; clicking it with an item held puts the item on; unticking removes it.
- [ ] Custom settings: a long tab (Items, Bots) scrolls with the mouse wheel or its bar instead of making the window taller; short tabs show no bar; the window is the same size on every tab.

## Self test bot (2026-12-05)
- [ ] Tools > Self test (or a scheduled `selftest`) runs every check in turn on the test character and ends with "Self test: N passed, N failed, N skipped"; `selftest.txt` lists each check with its time; the summary reaches #information; a failed check makes the run FAILED.
- [ ] The run's video shows each check, and its events list has a "TEST PASS/FAIL/SKIP: name" line per check to clip at.
- [ ] After the run everything is as before: the same items in the inventory and the containers, the same things worn, the same settings (quick slots, overlays, switches), nothing on the cursor, no windows left open that weren't.
- [ ] `selftest only=sort` runs only the sorting checks; the Self test role can be given to an area in the Areas window.

## Looks learned from what you open (2026-12-05)
Custom settings > Bots > "Learn them from what I open" (on by default). What it learns shows in the bot log as lines starting "Looks:".
- [ ] Right-click a cupboard or chest the bots haven't calibrated: a few seconds after its window opens the bot log says "Looks: learned cupboard look N = has room / full / empty". Opening a full one and an empty one of a kind ends with "… is now calibrated", and bots then skip full ones of that kind unopened.
- [ ] Fill a container by hand and close it: about 2 seconds later its new (closed) look is learned as full; the same after emptying one.
- [ ] A kind whose look is the same full and not full: the log says the look doesn't show fullness, and bots keep opening that kind.
- [ ] Stockpiles: opening a pile at x/x teaches "full"; a pile with room "has room"; a one-item pile "empty".
- [ ] Trough, cistern, compost bin, chicken coop: opening one teaches its look the same way; nothing else is said while the looks agree with the game facts (full trough 7, full bin 31, coop flags 2 and 1). If one disagrees, the bot log and a Discord alert say so with the `!fact` line.
- [ ] With the switch off, opening things teaches nothing.

## Skipping by look only when confirmed (2026-12-05)
- [ ] `calibrate` (or its report in the bot log) lists each kind with its empty, partly full and full looks and says which can be skipped; metal cabinets and straw and flax fibre piles are still calibrated after the update; trash piles say "still to be seen: a partly full one".
- [ ] A new kind (e.g. crates) with only a full one seen: `deposit` still opens every crate. After an empty and a partly full crate have been opened too (by hand or by a bot), full crates are passed over unopened ("N look full" in the log).
- [ ] A kind whose full and partly full looks are the same: every one is opened each run, a full one is found full from its window and the next is tried; nothing is stored wrongly.
- [ ] Taking out (`fetch`, replanting from storage, `swill`): containers of a calibrated kind that look empty are not opened; partly full and full ones are; with a kind not calibrated all are opened as before.
- [ ] Looks need repeated sightings: opening one full crate says "seen full, 1 of the 3 times needed"; crates are only skipped after a full, a partly full and an empty look have each been seen 3 times (Custom settings > Bots > "Sightings to rely on a look" changes the 3). The calibrate report shows each look with "(seen Nx)" and what is still needed.
- [ ] The owner's cases, as the calibrate report words them: one look for everything = "always opened"; partly full sharing the full look = "all are opened when putting in", empty ones still skipped when taking out; sharing the empty look = the other way round; no partly full seen = "never skipped; still needed"; three looks of their own = skipped both ways.
- [ ] A container a bot opened and found full is not opened again in the same run (while it looks the same), even for a kind that is not calibrated; the next run opens it again.
- (dropped 2026-12-05: coops are settings, not learned.)
- [ ] Taking out: a container a bot opened and found empty is not opened again for the rest of that job (e.g. a farm run fetching seeds several times), even for a kind that is not calibrated; the next job opens it again. A container found full while storing, then taken from in the same job, is opened again the next time it stores.
- [ ] Custom settings > Bots > "State numbers": lists each state number and amount the bots use (full trough 7, full bin 31, coop food 2 and water 1, well, gate, litres) with its value; Set changes one, Default puts it back, and the status line says it applies after a restart; the same change shows in `!facts`.
- [ ] Opening a chicken coop by hand teaches nothing (no "Looks:" line, no chickencoop kinds in the calibrate report) but still alerts if its state number disagrees with the settings. Opening troughs and compost bins does teach their looks.
- [ ] `feed` after the switch to learned looks: runs as before (full troughs and bins passed over, the rest read and filled, each poured trough confirmed full). The calibrate report lists "trough" and "compostbin" with the looks seen and their counts growing run by run; once a full, a partly full and an empty one have each been seen 3 times it says full ones are skipped by their look.

## Routes after the cleanup (2026-12-05)
- [ ] The Bulk Farming schedule runs through again: feed carries the trough to the animal troughs and back to the swill area the long way round (not through the mansion), and puts it down.
- [ ] After the next game start on this PC, the 11 removed route records stay gone (they don't come back from the shared setup), also after the other computer has started the game once.
- [ ] Going through a recorded door still works (house, cellar, stairs): no "did not lead where the recorded route says" for the good routes.
- [ ] If route records arrive from another computer, the bot log and Discord say "N route record(s) from another computer were added".

## Zoom buttons (2026-12-05)
- [ ] Custom settings > Controls > "Zoom buttons on screen": a "+" and a "-" appear at the right edge; a click on "-" zooms out a step, "+" zooms in; holding one keeps zooming; works over Remote Desktop. Edit HUD moves them (right-click there turns them sideways); the place and the switch are kept after a restart; unticking removes them.
