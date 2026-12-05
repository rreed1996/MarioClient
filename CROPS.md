# Crop reference

Facts about crops, collected by reading the farming bots in the open-source Nurgling 2 client (github.com/Katodiy/nurgling2, `CropRegistry.java`, `HarvestCrop.java`, `SeedCrop.java`, `TransferToBarrel.java`, `actions/bots/*Farmer*.java`; re-checked 2026-12-03). These are game facts used to configure our own bots; no code was copied. Anything marked "?" still needs checking in game.

## General mechanics

**Plants.** Plants in a field are gobs named `gfx/terobjs/plants/<crop>`. Their growth stage is the first byte of the sprite data.

**Harvesting.**
- Right-click the plant and pick **"Harvest"** from the flower menu. The plant disappears when done.
- One "Harvest" can take several plants (owner's test: a whole 2x2 onion field): the game carries on to neighbouring ripe plants by itself. Bots let it finish (wait until the character is idle) instead of clicking the next plant, but stop it when only 5 inventory squares are free, to store the harvest.
- **The stage you harvest at changes what you get**, so each crop has a list of (stage → result item) pairs. Example: carrots give Carrot Seeds at stage 3 and Carrots at stage 4.
- Byproducts (straw, fibres, leaves, flowers) end up on the ground in the field and are collected into a stockpile afterwards.

**Weeds.** Weeds (`gfx/terobjs/plants/fallowplant`, stage 0) grow on fields. They are harvested with "Harvest" too, to clear the tile.

**Planting.**
- You don't click the ground with a held seed. Right-click the seed item in your inventory (`iact`). The cursor turns into an area selector (cursor `harvest`).
- Then send a rectangle selection (`sel ul br 1`) of field tiles. Every free tile in it is planted in one action.
- Seeds plant **5 per tile** from a stack. Crops replanted from the produce itself (carrots, onions, beetroot…) use **1 item per tile**.
- **The planting walk** (owner): after the area is selected, the game walks the character tile to tile in straight lines; an object in the way gets it stuck and that tile stays empty. Our farm bot then plants the tiles left over one at a time, walking to each with its own pathfinder (around objects) and selecting just that tile.
- **How Nurgling plants** (`SeedCrop`, checked 2026-12-03): Shift+`iact` (`iact`, modifier 1) on the inventory item itself (a stack too; its farmers switch the game's item stacking on for the run, `NUtils.stackSwitch`), waits for the cursor to become `harvest`, then sends `sel ul br 1` for the field (with Shift). It does not wait for a selection box. Our bots accept either the box or the `harvest` cursor (`BotContext.selectarea(a, mods, timeout)`), try a single item from the stack first (owner's way), then the stack itself (Nurgling's), and select with Shift.
- **Produce comes in stacks** (owner, checked in game): harvested onions land in the inventory as one stacked item holding several onions. Shift+right-click on the stack does not plant. Hover it until its contents show (the single onions, to the bottom right of the stack), then Shift+right-click one single onion: that gives the planting (harvest) cursor, then select the area. Bots do this by sending Shift+`iact` to a single item from the stack's contents (`BotContext.single`, `iactshift`), and count a stack by what is in it (`BotContext.units`).
- Only `field` tiles (tilled ground) can be planted, and the tile must be free of other objects. Straw left on a tile can optionally be ignored.

**Raising quality.**

How the owner raises quality by hand (the model for the quality routines):
- **The roll:** a planted tile gets a quality roll of **-2 to +5** on the quality of what was planted. Quality 10 seeds give a plant whose harvest (seeds or produce) is quality 8-15.
- **Fresh rolls take time:** planting again within about **3 hours** gives the same roll; waiting about 3 hours between plantings gives a new one. To get as many different rolls as possible, plantings are spaced about 3 hours apart.
- **The 3 hours are per crop, over a large region** (owner): planting red onions on the other side of the base within the window gets the same roll, but red onions and white onions planted side by side at the same moment each get their own roll. So every crop keeps its own 3-hour clock, and different crops can be planted in the same visit.
- **Timing comes from the schedule** (owner, as Nurgling does it): the quality job is run by the Scheduler every 3 hours, so each run is a new window and the bot keeps no record of when it planted. Running it by hand in between would plant into the same window (a repeated roll).
- **Layout:** quality fields are **1x1 plowed tiles separated by paved tiles**, so a Harvest (which carries on to adjacent tiles) takes just that one tile. Each crop has **2 or more** such tiles.
- **One tile at a time:** plant one tile, wait about 3 hours, plant the next, and so on. Harvest each tile on its own when it is ready, and replant it with the **highest-quality** seed (or produce) on hand. Repeat.

- Keep seeds and produce together in **containers** in a "seed" area, **never in barrels**: a barrel averages the quality of everything poured into it (see Barrels below).
- Each cycle, take the **highest-quality** items to plant with, and plant those first.
- Nurgling's quality mode plants small patches (default 1×4 tiles) from the very best seeds.
- When putting items back, return crops before seeds. Otherwise "Carrot" tries to stack into "Carrot Seeds".

**Quality routine for seed crops** (seeds-plus-ground-item group only; owner, flax as the example; built as `farmq`, see below):
1. Harvesting one quality tile gives **10-18 seeds, all of the same quality**.
2. Take them to the container where quality seeds are kept and put them in **without stacking them onto any other seeds**: stacking averages the quality and can lose some.
3. Look through the container for the **highest-quality** seeds. The best stack may be small, e.g. only 3 seeds, which is not enough for a tile (5 seeds).
4. Take the best seeds and plant them on **one empty plowed tile** in the area designated for quality crops. From a stack of 18, 13 are left over, and these go back into the container. Over time a stack is used down to a remainder (e.g. 3) that can't plant a tile without help from another stack.
5. Then the script **ends**: no new quality roll for that crop is possible for another 2-4 hours. The next run comes from the Scheduler.

How Nurgling handles small stacks (from reading its `SeedCrop` quality mode): it takes the highest-quality seeds from the container and counts only whole fives per stack (a stack of 3 counts for nothing; 18 counts for 3 tiles). It plants each tile from a single stack that still has 5 or more. Stacks under 5 are skipped, never combined, so a top-quality stub of 3 just sits in the container.

**Decided quality run, for the seeds-plus-ground-item group only (owner, 2026-12-03: wheat, barley, millet, flax, pipeweed; the other groups get their own quality routines, still to be described; built as `QualityFarmBot`, job `farmq`, not yet verified in game):**
1. Log in (Scheduler, through AutoRun).
2. Go to the area with the quality field.
3. Harvest **every** harvestable plant in it.
4. Put the harvest in the storage container **without mixing stacks**. Harvests of different quality never merge in the inventory (owner), so all ripe tiles are harvested first and stored in one trip.
5. Pick **at least 5** of the highest-quality seeds and plant them on **one** empty tile.
   - **Top stack too small (owner):** if the best stack has fewer than 5 seeds (e.g. 3), add it to the next-best stack that still has room. A stack holds at most 50, so a stub of 3 can only go onto a stack of 47 or fewer. Then plant from the combined stack. Why: stacking averages quality, so the combined stack comes out above the next-best stack's own quality, and seeds that couldn't plant a tile alone aren't wasted.
   - **Keeping harvests apart (step 4)**, as Nurgling does it: seeds are moved into the container with the game's plain transfer (Shift+click), which puts each pile in a free square. Nurgling only merges on purpose: it drops one pile onto another (item-act), and it does that only for stackable produce (onions, carrots: a stack where each item keeps its own quality) and for its stub cleanup. Seeds aren't in its list of stackable kinds, so for them it always uses the plain transfer. Confirmed in game (owner): Shift+clicking a seed pile into a chest that already holds the same seeds does not merge them; the pile goes into an empty square.6. **Everything else the harvest gives** that isn't used for replanting (flax fibres, straw, pipeweed leaves; produce of a seed-replanted crop) is either stored in the nearest storage area that takes it (as `deposit` does), or left on the ground to decay (owner). Planned as a bot setting: store or leave.
7. Log out. The Scheduler repeats the run every 2-4 hours.

Nurgling's whole quality run (one bot per crop, e.g. `FlaxFarmerQ`; read for ideas, no code taken):
- Areas: a "Crop Quality" field and a "Seeds of crop quality" area with containers (only the first container found is used). A trough area is optional, and flax also needs a Put area for its fibres.
- First it switches on the game's item-combining toggle (menu action `paginae/act/itemcomb`), and puts it back as it was at the end.
- **Harvest:** every ripe plant in the quality field, plus weeds (`fallowplant`), walking the field in strips. Harvested seeds or produce go into the seed container whenever 7 or fewer inventory squares are free, and again at the end. In quality mode it never uses barrels, a trough or the ground.
- **Ground items:** flax fibres (and straw etc.) are picked up from the field and stockpiled in their Put area.
- **Plant:** it finds the first patch of free field tiles in the quality field, 1x4 by default (a setting; either orientation). It takes the highest-quality seeds from the container, plants each tile on its own from a stack with at least 5, then puts everything back (produce before seeds). If the container can't fill the whole patch, it stops with "Not enough seeds".
- **Cleanup** (optional setting, needs the trough area): first it merges stacks under 5 with each other into stacks of 5 or more (never into big stacks). Then, while seeds fill more than half the container's squares, it takes the lowest-quality ones out and feeds them into the trough.
- It drinks when stamina falls below 35% (to 90%), and runs again from the scheduler.

**Stamina.** Below about 35%, drink to about 90% (waterskins), refilling waterskins if needed.

**Work pattern.** The field is worked in strips about 2–3 tiles wide, walking down one side and back up the other.

## Crop groups for the farming engine (from the owner)

The farming engine works by group: one way of farming per group, each crop a set of values within it. Groups are the owner's, added as they are decided. Order (owner): the bulk routine of every group first; the quality routines come after, built from what the groups share.

**Group: single-harvest produce.** One harvestable stage; harvesting gives a single non-seed item into the inventory, which is also what is replanted.

| Crop | Plant gob | Harvest stage | Item |
|---|---|---|---|
| Red Onion | `redonion` | 3 | Red Onion |
| Yellow Onion | `yellowonion` | 3 | Yellow Onion |
| Garlic | `garlic` | 4 | Garlic |
| White Onion | `whiteonion` | 3 | White Onion |

White Onion is not in Nurgling's crop table; its plant name and stage were confirmed in the owner's game. A harvest can also give a "crying" white onion (`gfx/invobjs/whiteonion-crying`), which is stored with the others.

Bulk routine for this group (owner), done by the `farm` bot:
1. Pick an area designated as one of these crops (Crop role with the crop's name).
2. Go to the area.
3. Harvest the field. How much per trip depends on the character's inventory and the field's size.
4. When the inventory is close to full, stockpile what was harvested into its storage area (only the harvest; other items stay); this may take several trips.
5. After all harvestable crops are harvested, keep the crop's own items still carried for replanting (owner: a 10x10 field with 1 plant gives 1-4 onions, and all of them are replanted, so the field fills up over runs); count the plowed tiles in the area (those without a plant).
6. Fetch only what is still missing, as many as there are (if there is nothing to fetch, plant what is carried).
7. Replant (right-click the item, select the area; 1 per tile). If the field needs more than the inventory holds, repeat 5-7 in trips until every plowed tile is planted (owner). Then store anything left over.

A freshly plowed field with nothing planted (owner): nothing to harvest, so it goes straight to planting: it gets the crop's item from storage (an area listing it under Take, or else the area storing it under Put), as many as are needed or as many as there are, and plants them. If the crop was never harvested, its item is found in the areas' Put/Take lists by the crop's name.

Quality routine for this group (owner, 2026-12-05; onions, garlic, beetroot; built into `farmq` with the multi-stage and Split/Slice crops below, not yet verified in game; as built, with "store" the crying onions, leaves and slices are stored straight from the inventory instead of being dropped and picked up again, with "leave" they are dropped):
1. Harvest the quality field; **every replantable item** goes to the quality storage, into its container.
2. After storing, check the field for empty plowed tiles. If there are any: find the **best-quality single item** in the container, looking inside stacks too (each item in a stack keeps its own quality), take just that item and plant it.
3. Setting: leave what the harvest dropped on the ground, or store it. Leave: post the run's information to Discord and end. Store: pick the items up, store them, then post and end.
- **Decided (owner, 2026-12-05):** one tile planted per run, as with flax. Every kind of onion can give a "crying" one: the bot drops those on the ground at harvest, and the leave/store setting then deals with them like other ground items (never planted, never put in the quality container). Discord line: "Quality farm CROP: harvested N tiles (qA-qB); planted 1 tile with qX; best left in storage qY".
- **Multi-stage crops (carrot, turnip, leek; owner, 2026-12-05):** the same steps, but a harvest may give seeds or produce by stage. When choosing what to plant, the quality storage is checked for both the seeds (a stack of at least 5) and the produce (single items, inside stacks too); whichever is the highest quality of all is planted.
- **Lettuce, watermelon, pumpkin (owner, 2026-12-05):** the seed routine, with the head / melon / pumpkin picked up and Split or Sliced to get the seeds. What the split leaves in the inventory besides seeds (lettuce leaves, watermelon and pumpkin slices) is dropped on the ground right after, and the leave/store setting then deals with it like other ground items. The seeds go to the quality container unmerged.
- **Multi-stage, decided (owner, 2026-12-05):** a setting says which stage is preferred (seeds or produce), but a plant at its final stage is always harvested: if the Scheduler was offline and the turnips are fully grown, a bot fixed to the seed stage would harvest nothing and the loop would stall. **The preferred stage is a number the player types in and saves** (owner, 2026-12-05, replacing a seeds/produce choice: some crops have several seed stages or several produce stages, like leeks). Plants at exactly that stage and plants at the final stage are harvested; a plant in between waits for the final stage (owner). The number is a `farmq` setting, so it is saved per field (its bar button or schedule; owner: lets one setting be tested against another for quality grinding); empty = final stage only. A best seed stack under 5 is merged onto the next best as with flax, and the merged stack's quality is what is compared with the best produce. Seeds and produce tied: plant the seeds.

**Group: seeds plus a ground item** (owner). Harvesting puts seeds into the inventory and drops a single item on the ground. Members (owner): wheat, barley, millet (straw), flax (fibres), hemp (fibres; added 2026-12-03), pipeweed (fresh leaf). Not in it: poppy, hemp, lettuce, green kale; pumpkin, string grass, wild kale are not in it either.
- **Seeds:** stack up to 50 in the inventory; one tile gives 10-18; replanting takes 5 per tile. Shift+right-click on a seed stack gives the planting cursor (unlike onions, the stack itself works).
- **Storage (bulk):** barrels (most efficient) or containers. Taking from a barrel: right-click it, press Take in its window: one press gives 50 seeds (a stack), or what is left if fewer.
- **Ground item:** straw, flax fibres, fresh leaf of pipeweed (on the ground: `gfx/terobjs/items/tobacco-fresh`, owner) are valuable: picked up and stored, between harvesting and planting or after planting (either works; they take hours to despawn).
- Bulk routine: as the first group's, with seeds instead of produce, plus picking up and storing the ground items.
- Quality routine (owner): the "Decided quality run" under Raising quality above.

**Group: multi-stage crops** (owner): carrot, turnip, leek. Several harvestable stages; at least one gives stockpilable produce instead of seeds. Nothing is dropped on the ground. They differ only in which stages are harvestable, and in size: a leek is 1 wide and 3 tall in the inventory, carrots and turnips 1x1. Stages (confirmed by the owner): carrot 3 seeds, 4 carrot; turnip 1 seeds, 3 turnip; leek 2 seeds, 4 leek. Which stage to harvest is a setting: seeds, produce or any (owner). All three can be replanted with either seeds (5 a tile) or the produce (1 a tile); with "any", seeds are preferred (owner: the produce has other uses, seeds few). Storage: produce in its stockpiles or any container; seeds in barrels or containers.

**Owner's decision:** harvested crops are never dropped on the ground. They are carried to storage when the inventory is close to full (5 free squares left), and harvesting continues afterwards. This applies to every group.

**How Nurgling decides when to store while harvesting** (`HarvestCrop.processHarvestedItems`, checked 2026-12-03). It checks the inventory before and after every single plant it harvests. What it does depends on how the harvested item is stored:
- **Produce kept in stockpiles** (onions, garlic, beetroot, carrots...): dropped on the ground right away (Ctrl-drop, all of that exact item) after every plant, so the inventory never fills. After the whole field is harvested, the bulk farmers (e.g. `GarlicFarmer`) optionally equip traveller's sacks for more room, then `CollectItemsToPile` picks the dropped items up off the field and piles them in the "as seed" area, and `SeedCrop` replants from there.
- **Seeds kept in barrels:** carried until fewer than 3 free inventory squares are left, then poured into the barrels (the next barrel when one is full), the rest into a trough or cistern. Whatever is left is stored once more after the field is done.
- **Quality mode:** carried until 7 or fewer free squares are left, then stored in the containers of the seed area.
- An option can skip the harvest entirely unless every plant in the field is ready (`ValidateAllCropsReady`).

## Per-crop data

Columns:
- **Plant gob** is under `gfx/terobjs/plants/`.
- **Harvest stage → result** lists each harvestable stage and the item it gives.
- **Replant with** is the item used to plant.
- **Byproduct** is what to collect to a stockpile.
- **Storage** is where Nurgling's bots keep each harvest result: seeds in **barrels**, produce in **stockpiles**, peppercorns in **containers** (see Barrels below).

| Crop | Plant gob | Harvest stage → result | Replant with | Byproduct | Storage |
|---|---|---|---|---|---|
| Carrot | `carrot` | 3 → Carrot Seeds; 4 → Carrot | Carrot (seeds or the carrot) | — | seeds: barrel; carrots: stockpile |
| Turnip | `turnip` | 1 → Turnip Seeds; 3 → Turnip | Turnip | — | seeds: barrel; turnips: stockpile |
| Beetroot | `beet` | 3 → Beetroot | Beetroot | Beetroot Leaves | stockpile |
| Red Onion | `redonion` | 3 → Red Onion | Red Onion | — | stockpile |
| Yellow Onion | `yellowonion` | 3 → Yellow Onion | Yellow Onion | — | stockpile |
| Garlic | `garlic` | 4 → Garlic | Garlic | — | stockpile |
| Leek | `leek` | 2 → Leek Seeds; 4 → Leek | Leek | Leek (to pile) | seeds: barrel; leeks: stockpile |
| Lettuce | `lettuce` | 4 → Lettuce Seeds | Lettuce | Lettuce Leaf | seeds: barrel |
| Green Kale | `greenkale` | 4 → Green Kale Seeds | Green Kale | Green Kale | seeds: barrel |
| Pumpkin | `pumpkin` | 4 → Pumpkin Seeds | Pumpkin | — | seeds: barrel |
| Flax | `flax` | 3 → Flax Seeds | Flax | Flax Fibres | seeds: barrel |
| Hemp | `hemp` | 4 → Hemp Seeds | Hemp | Hemp Fibres | seeds: barrel |
| Wheat | `wheat` | 3 → Wheat Seeds | Wheat | Straw | seeds: barrel |
| Barley | `barley` | 3 → Barley Seeds | Barley | Straw | seeds: barrel |
| Millet | `millet` | 3 → Millet Seeds | Millet | Straw | seeds: barrel |
| Poppy | `poppy` | 4 → Poppy Seeds | Poppy | Poppy Flower | seeds: barrel |
| Pipeweed | `pipeweed` | 4 → Pipeweed Seeds | Pipeweed | Fresh Leaf of Pipeweed | seeds: barrel |
| String Grass | `stringgrass` | 3 → String Grass Seeds | ? | ? | seeds: barrel |
| Wild Kale | `wildbrassica` | 3 → Wild Kale Seeds | ? | ? | seeds: barrel |
| Wild Onion | `wildonion` | 3 → Wild Onion | ? | ? | stockpile |
| Wild Tuber | `tuber` | 3 → Wild Tuber | ? | ? | stockpile |
| Wild Flower | `wildflower` | 3 → Wild Flower Seeds | ? | ? | seeds: barrel |

"Replant with" matches item names by fragment, so "Carrot" matches both "Carrot" and "Carrot Seeds". The bot picks the best-quality match.

## Trellis crops (different mechanics: planted on trellises, not field tiles)

| Crop | Plant gob | Harvest stage → result | Notes | Storage |
|---|---|---|---|---|
| Grape | `wine` | 6 → Grapes | perennial | stockpile |
| Hops | `hops` | 6 → Hop Cones, Unusually Large Hop Cone | | stockpile |
| Peppercorn | `pepper` | 6 → Peppercorn | | container |
| Pea | `pea` | 4 → Peapods | plant disappears after harvest | stockpile |
| Cucumber | `cucumber` | 4 → Seeds of Cucumber + Cucumbers | plant disappears after harvest | seeds: barrel; cucumbers: stockpile |
| Wild Gourd | `wildgourd` | 4 → Wild Gourd Seeds + Wild Gourd | plant disappears after harvest | seeds: barrel; gourds: stockpile |
| Wild Gourd (wild plant) | `gourd` | 3 → Wild Gourd | plant disappears after harvest; separate from `wildgourd` in Nurgling's table | stockpile |

## Barrels (where seeds are kept)

From Nurgling's `TransferToBarrel` / `TakeFromBarrel`; to be checked in game before our bots rely on it.
- **Quality is averaged in a barrel** (from the owner): seeds poured in take on the average quality of everything in the barrel. So barrels are for bulk only, never when quality matters; Nurgling's quality farmers (`*FarmerQ`) keep their seeds in containers in a "seed Q" area and never use barrels. Our `deposit mode=quality` and `fetch mode=quality` leave barrels alone.
- A barrel holds **one kind** of bulk item, e.g. seeds. Its window is titled **"Barrel"** and shows the contents as text like "1234 seeds of Flax" (note: "seeds of Flax", not "Flax Seeds").
- **Put in:** hold one seed stack and **Shift+Ctrl** right-click the barrel: every stack of that seed in the inventory goes in at once (owner). (Nurgling also uses Shift alone, which pours just the held stack.)
- Nurgling stops filling a barrel at **9000**, so the usual capacity is a little above that.
- **Take out:** open the barrel's window and use its take button.
- Seed stacks carry an amount (the number of seeds), not a count of items, so how much fits is measured in seeds.
- **Barrel window** (owner's screenshot, 2026-12-03): titled "Barrel"; shows e.g. "3730 seeds of Wheat" (the amount, then the item's name in a different order from the item's own "Wheat Seeds") and "Quality: 516"; buttons **Take** and **Empty**. Bots never press a barrel's Empty. The text isn't a plain label, so bots read it from whatever widget draws it.
- Our bots handle barrels in `src/haven/bot/Barrels.java` (pouring in for `deposit`, taking out for `fetch`); not yet verified in game.

## Swill: farming surplus (owner's design; built as `SwillBot` (`swill`), `Swill`, `SwillList`; not yet verified in game)

**Goal (owner):** all farming, bulk and quality, overflows into swill. Keep a set amount of each seed and produce in storage at all times; anything above that becomes swill. Swill feeds animals and compost bins, is always in high demand, and almost everything that makes it comes from farming.

**How the owner does it by hand:**
1. Lift the barrel that holds the spare seeds and right-click a **trough** with it: everything in the barrel goes into the trough at once.
2. Put the barrel back down where it came from.
3. Lift the trough and carry it to mass storage, the **cisterns**; it is emptied into a cistern there.
4. Put the trough back where it came from.

**How Nurgling does it** (read for facts, no code taken):
- Its farmers put leftover seeds into a trough from the inventory: hold one and item-act the trough with Shift+Ctrl, which moves every item of that kind.
- A full trough shows it in its look (model attribute 7). Nurgling then lifts it (the `carry` action, then a click on the trough), walks to the cistern, right-clicks the cistern with the trough held to empty it, and places the trough back at the same spot and angle.
- Its quality cleanup sends the lowest-quality seeds to the trough once they fill more than half the quality container.
- Nurgling doesn't lift barrels; it pours seeds into the trough from the inventory.

**Owner's decisions (2026-12-03):**
1. **Amount to keep:** set in the Areas window, per area, for each item. It counts only what is in that area (owner): two areas each set to keep 500 flax seeds keep 500 each.
2. **When:** a swill bot of its own, which can be scheduled.
3. **Moving surplus:** carried in the inventory (taken out of barrels, chests and stockpiles), not by lifting barrels.
4. **Quality seeds:** surplus goes to swill too, the lowest quality first, much as Nurgling does.
5. **Where:** one area holding the trough and the cistern(s).
6. **Full cisterns (owner, revised):** when every cistern in the swill area is full, the bot empties the one with the **lowest-quality** swill (its Empty button) and pours into that one. This replaces the earlier idea of a separate "dump cistern" area: low-quality swill is thrown away, so the swill's quality rises along with the crops'. If that doesn't work either, the bot stops and reports.
7. **Quality seeds:** keep the quality chest at most half full; the lowest-quality piles above that go to swill (owner).
8. **Which items:** a **Swill list** window (like the Dump list, built on the same `ItemList` widget): the owner adds the items that can be made into swill. Only items on that list ever go to swill, and only the part above the area's keep amount.
9. **Emptying a cistern:** its window has an **Empty** button, and the swill just disappears (owner). Used only on the lowest-quality cistern, and only when all of them are full.
10. **Trough full partway:** empty it into a cistern, come back, and carry on until all the surplus is in (owner).
11. **On the Swill list but no keep amount set in an area:** nothing in that area goes to swill while it still has room. Only what can no longer be put there goes to swill: there's no free spot for a new stockpile and the piles are full, or the containers are full (owner). In practice that means harvest left in the inventory after storing, because its area is full. **Swill comes first** (owner): a Swill-listed item that doesn't fit its area goes to swill, never to Overflow.

**The cistern, as seen in game (owner's screenshot, 2026-12-03):**
- Object `gfx/terobjs/cistern`. Right-click opens a window titled "Cistern".
- The window shows the contents, e.g. "1050.46 l of Swill", and their quality ("Quality: 547.9"; swill has a quality of its own).
- It has an **Empty** button, which throws the contents away (owner).
- A cistern is **full at 2000 l** (owner). So: room = 2000 - the litres shown.
12. **Amount over quality (owner):** having enough swill matters more than its quality, so the trough's swill is never thrown away; only the lowest-quality cistern is emptied when all are full (6).
13. **Quality cut-off on the Swill list (owner):** low-quality feed lowers the quality of the animals that eat it. For example, watermelons are only q100 while the owner's pumpkins are q600, so watermelon surplus never goes to swill; its seeds and produce are dumped instead. Each Swill-list entry can carry a minimum quality, like the Dump list's cut-off: copies below it don't go to swill but are handled like dump-list surplus (dropped in the Dumping zone). A crop left off the Swill list entirely and put on the Dump list (watermelon) is never swilled.
14. **Accepted by the owner after the first real run:** a barrel's Take button always gives 50, so up to 49 more than the surplus can go (130 to go took 150). Swill pours every carried pile of a kind, including any the character already carried; the inventory is meant to be emptied before the swill bot starts, so this is fine.
15. **Empty the trough after every trip** (owner), not only when it is full. A pour into a cistern counts only if the cistern's litres went up when it is reopened, not by the trough's look. A cistern is only ever emptied once every cistern has been read as full; a cistern with room that took nothing means the trough was already empty.

**From the owner's window log (2026-12-03):**
- Cistern window "Cistern": a `TipLabel` part shows "1250.46 l of Swill" and "Quality"; the number itself is item info (read like an item's quality). Button: Empty.
- Trough window "Food trough": the same kind of part, e.g. "4.00 l of Swill" and "Quality"; it also has an **Empty** button. Bots never press the trough's Empty.
16. **Full cisterns, worse trough (owner):** the trough can be emptied too (its Empty button). When every cistern is full and the trough's swill is of lower quality than the worst cistern, empty the trough instead of a cistern. Otherwise empty the worst cistern and pour, as before. (Revises 12: the trough's swill may be thrown away in this one case.) Built: `Swill.empty` reads the trough window ("Food trough") and presses its Empty when it is worse.
- From the second window log: an empty cistern shows "Contents: Empty." and has no Empty button. A barrel can hold swill too ("65.23 l of Swill", with Quality and an Empty button). The quality reader returns the trough's and the barrel's quality (516, 550).
- First full trip (owner's run, 2026-12-03): 500 wheat seeds made about 10 l of swill (the trough already held 4 l; the empty cistern went 0 -> 14 l). The bot read both cisterns (1250 l q552.2, and the empty one), carried the trough to the empty one, and put it back.

## Feeding swill (owner's design; built as `FeedBot` (`feed`); not yet verified in game)

**Goal (owner):** a bot that takes swill from the cisterns and fills feeding troughs, chicken coops, rabbit hutches and compost bins. Compost bins are only filled while the total stored swill is above a threshold.

**How Nurgling does it** (read for facts, no code taken):
- It lifts a **barrel** from the swill area and right-clicks a cistern with it, so the barrel fills with swill (the barrel then shows a swill overlay). It carries the barrel to each target and right-clicks the target with it until the target looks full. When the barrel runs dry it refills at the cistern. At the end it puts the barrel back.
- "Full" is judged from the target's sprite-data bits: chicken coop swill bit 2, rabbit hutch swill bit 32 (water bit 4), compost bin 7 ("half way full", as Nurgling says).
- Objects: `gfx/terobjs/chickencoop`, `gfx/terobjs/rabbithutch`, `gfx/terobjs/compostbin`, `gfx/terobjs/trough`.
- Swill values per item (Nurgling's table): seeds 0.02 l each (matches the owner's run: 500 wheat seeds made about 10 l); most produce 0.1 l; lettuce head 0.33 l; giant pumpkin 1.6 l.

**Owner's design (2026-12-03):**
- Two new area roles: **Swill consumers** (areas with animals' feeding troughs) and **Compost** (compost bins). Chicken coops (and rabbit hutches) come later.
- The bot checks every Swill-consumer area for troughs that aren't full.
- If any trough needs swill: lift the trough in the Swill area, fill it from the cisterns (right-click a cistern while carrying it), carry it to the first not-full trough in that consumer area, and pour into it.
- If the carried trough still has swill, go on to the next not-full trough.
- When the carried trough is empty: refill it at the cisterns if more troughs need filling, else put it back where it came from in the Swill area.

**Owner's answers (2026-12-03):**
1. A trough is full at **200 l**.
2. Fill the carried trough from the **lowest-quality** cistern in the Swill area.
3. If the cisterns run dry partway through, put the trough back and report the troughs that couldn't be filled.
4. **Compost** is filled only when every Swill-consumer trough is full **and** the total swill stored in the cisterns is above a threshold, set in the bot's settings. The threshold is checked again on every trip back to the cisterns.
5. Consumer troughs and the Swill-area trough are the same object; the area tells them apart.
6. **Filling (owner):** feeding troughs, compost bins and chicken coops are all filled the same way: carry a trough holding swill and right-click the target; if the target isn't already full, swill goes in.
7. **Fill levels (owner's window log):** the compost bin's window ("Compost Bin") has an inventory and one fill bar (`VMeter`); the chicken coop's ("Chicken Coop") has an inventory (hens, eggs) and two fill bars, presumably swill and water (water handled later, owner). A bar is a fraction from 0 to 1, so the compost bin's own units (not litres, owner) don't matter: full = the bar at the top. The window log now shows each bar's fill and colour, to tell the coop's two bars apart.
8. **Chicken coop bars (owner's window log):** "Fodder" (orange, rgb 255,128,0) is the swill bar and "Drink" (blue, rgb 64,64,255) the water bar; the bars are told apart by their tooltip names Fodder and Drink. Both read 73% in the log.
9. **Chicken coops built in (owner, 2026-12-03):** coops in Swill-consumer areas are fed too; full = Fodder bar at the top. A coop shows no litres, so each coop not full gets one pour per round after the troughs, and the next round's reading decides whether it needs more (up to 5 rounds). Water (Drink bar) later.
10. **Verified by the owner (2026-12-03):** filling consumer troughs works: the carried trough fills at the cistern and pours into the troughs. Chicken coops work too: one 200 l trough poured into 12 coops (45-76% fodder) took every one to 100%.
11. **Trough marker (owner, 2026-12-03):** a trough's stage/marker is **0 when empty** and **7 when full** (as Nurgling has it). Consumer troughs at 7 are taken as full without opening them. Checked on the carried trough after every pour: not 0 means swill is left, so the target just poured into is full and is marked off (owner); 0 means it ran dry, so the bot goes back to refill and the target is read again next round. After filling at a cistern, still 0 means the cistern gave nothing.
12. **Compost bin marker (owner):** a full compost bin's marker is **31**; bins at 31 are taken as full without opening them.
13. **Chicken coop marker (to confirm):** the owner believes 1 = water and fodder both empty, 2 = water empty and fodder full, 3 = both full. Nurgling treats it as flags: fodder full adds 2, water full adds 1 (it fills swill until the 2 flag is set and water until the 1 flag is set), which gives 0 = both empty, 1 = water full only, 2 = fodder full only, 3 = both full. They agree on 2 and 3; check a coop with water but no fodder (Nurgling: 1). Not used yet: feeding reads the Fodder bar. Useful for the coop water step later.
14. **Chicken coop marker, checked in game (owner, 2026-12-03):** coops full on both water and fodder show **3**; coops full on fodder with no water show **2**. No completely empty coop to check 0 or 1 yet. Both readings agree on what matters for feeding: fodder is full exactly when the marker includes 2 (2 or 3). Built (owner said add it): coops whose marker includes 2 are skipped without opening, and a coop whose fodder flag comes on after a pour is marked full even if the trough ran dry.

## Watering chicken coops (owner's design, 2026-12-03; built into `feed`, not yet verified in game)
- **Water source** area role (the existing `water` role, now shown as "Water source"): a well (`gfx/terobjs/well`) and a barrel. The player can also bring their own vessels there to fill at the well.
- The feed bot checks which coops need water (marker 3 = water full, owner; otherwise the coop's Drink bar) and logs them.
- At the Water source: if the barrel holds anything but water, empty it first (its window's Empty button) and wait until it is empty. Lift the barrel and right-click the well. The well shows marker **2** when ready, **1** while it fills the barrel, and **2** again when done; the barrel then holds 100 l (full) of water (owner).
- A barrel holding water shows a plaque with a water droplet (owner). The bot takes that plaque (the barrel's contents overlay naming water) to mean "has water": still there after a pour = the coop took all it could; gone = the barrel is empty, so it goes back to the well, then on to the coops left. At the end the barrel goes back where it stood, facing the same way.
- A barrel that already holds water is carried out as it is (not emptied).
- Owner's first watering run (2026-12-03): 4 coops short of water (47-48%) were all filled from a barrel that already held water, with water left over each time, so each was marked full. Filling the barrel at the well wasn't needed yet, so it is still untested. Putting the barrel back failed: the character stood on the far side of the well. Fixed: the character stands just clear of the spot and tries all 8 sides if the game refuses.
15. **Leftover swill (owner):** at the end of the swill part of a feed run, any swill left in the Swill-area trough is poured back into a cistern, the lowest-quality one with room (it came from there), and the trough is put back. Run order now: troughs and coops, then compost, then the leftover back, then water for the coops.

## Plant scan (owner's farm, 2026-12-03)
The `plants` scan found 22 kinds. In the farming engine already: barley, carrot, flax, garlic, leek, millet, pipeweed, red onion, turnip, wheat, white onion, yellow onion (stages agree with what was seen).
- **Not in the farming engine yet:** beet, green kale, hemp, lettuce, poppy, pumpkin (323 plants: the big field), radish, trellis (24, all stage 0: likely the trellises themselves), watermelon, wine (22 grapevines at stage 6, a trellis crop).
- **Stages unknown to the crop markers:** radish, watermelon, trellis.
- Stage data agreed everywhere: no plant was seen above its known final stage.

### Owner's harvest notes (2026-12-03)
- **Poppy** (`poppy`): ripe at **4**. Harvest puts **seeds** into the inventory and drops **Poppy Flowers** on the ground; sometimes (low chance) also **poppy pods** on the ground. Fits the seeds-plus-ground-item group, but with two kinds of ground item.
- **Beetroot** (`beet`): ripe at **3**. Harvest puts **Beetroot** (produce) into the inventory, which is also what is replanted, and drops **Beetroot Leaves** on the ground. Like the single-harvest produce group (onions), plus a ground item.
- **Replanting rule (owner):** as a general rule, one produce plants one tile, and seeds take 5 per tile. Beetroot: 1 per tile (confirmed). The owner will say when a crop differs.
- **Radish** (`radish`): ripe at **4**. Harvest puts both **Radish** (produce) and **radish seeds** into the inventory. The radish itself **can't be planted**; replant with seeds, 5 per tile. **Nothing drops on the ground** (owner). A group of its own so far: seeds and produce from the same harvest, seeds only for replanting.
- **Green Kale** (`greenkale`): ripe at **4**. Harvest puts **seeds** into the inventory and drops **Green Kale** on the ground; replant with seeds, 5 per tile. Same as the seeds-plus-ground-item group (wheat, flax...).
- **Lettuce** (`lettuce`): ripe at **4**. Harvest puts **seeds** into the inventory and drops a **Head of Lettuce** on the ground; replant with seeds, 5 per tile. The head is a **2x1** item (2 wide, 1 tall). Right-click it in the inventory and choose **Split** from its menu: it turns into more lettuce seeds and some **Lettuce Leaves**. (Nurgling's swill table: a head is worth 0.33 l of swill, a leaf 0.05 l.) Seeds-plus-ground-item group, with the extra Split step.
  - **Owner's decision:** split every head of lettuce (Split in its menu) and store the leaves; the seeds from the split join the others.
- **Watermelon** (`watermelon`): ripe at **4**. Harvest puts nothing in the inventory: it drops **2-4 whole watermelons** on the ground. Picked up, a watermelon is **2x2** in the inventory. Right-click it there and choose **Slice**: it gives **3 Watermelon Slices** (1x1) and **seeds**. Replant with seeds, 5 per tile. (Owner, earlier: watermelons are only q100, so their surplus is dumped, never swilled.)
  - **Owner's decision:** slice every watermelon. Store the **slices** in containers (3 slices stack in one inventory square, so slices store more efficiently than whole melons). The **seeds** are stored, and once their stock passes a threshold the owner chooses, the extra is **dumped**. (Like the swill keep amount, but dumped instead of swilled; the keep amount on a Put item could serve for both: above it, swill if the item is on the Swill list, else dump if it is on the Dump list. To decide when built.)
- **Pumpkin** (`pumpkin`): ripe at **4**. Harvest drops **one pumpkin** on the ground. Picked up, it is a **3x3** item. It has to be **Sliced** (right-click in the inventory, Slice): that gives **seeds** and **8 Pumpkin Slices**. Slices don't stack; they usually go to stockpiles, as the areas' Put lists say. Replant with seeds, 5 per tile (the general rule). Taken as: slice every pumpkin (they must be sliced to get seeds). A 3x3 pumpkin becomes 8 slices plus seeds, so slicing saves no room: a big field (the owner's has 323 plants) means many storage trips.
- **Hemp** (`hemp`): ripe at **4**, exactly like flax: seeds into the inventory, Hemp Fibres on the ground, 5 seeds a tile. At **stage 3** a harvest drops **1 hemp bud** on the ground but gives **no seeds**, so the bud stage is **not used in farming** (owner). Seeds-plus-ground-item group.
- **Grapes** (`wine`) and **trellis**: left out for now (owner).
- **Built (2026-12-03, owner said "build the rest"), not yet verified in game:** green kale (ground "kale"), poppy (ground "poppy": flowers and pods), radish (seeds group, no ground item; the radishes are stored), lettuce, watermelon, pumpkin (seeds group; ground item picked up first and opened: Split / Slice, seeds learned from what it gives, kept for replanting), beetroot (produce group, leaves on the ground). Seed crops now only learn items with "seed" in the name as what to replant. Quality farming (`farmq`) also takes green kale, poppy and radish; not the crops opened from the ground.
- **From the owner's recording (2026-12-03, Record my actions):** lettuce harvest gives 29 `gfx/invobjs/seed-lettuce` and drops `gfx/terobjs/items/lettucehead`; the head (`gfx/invobjs/lettucehead`, 2x1) has menu options **Eat** and **Split**; Split gave 3 `lettuceleaf` + 11 seeds. Watermelon drops `gfx/terobjs/items/watermelon`; the melon (2x2) Sliced gave 3 `watermelonslice` + 46 `seed-watermelon`. Pumpkin drops `gfx/terobjs/items/pumpkin`; the pumpkin (3x3) Sliced gave 8 `pumpkinflesh` + 40 `seed-pumpkin`. **Shift+right-click on a ground item picks up every nearby one of that kind**, but on a large field it stops short of the farther items (owner), so the farm bot picks up one at a time, nearest first.
- **Second recording (2026-12-03):** radish harvest gave 7 `gfx/invobjs/radish` and 72 `gfx/invobjs/seed-radish` (the seeds carry "seed": the bot will learn them as what to replant; radishes are stored). Beetroot gave 16 `gfx/invobjs/beet` into the inventory and dropped `gfx/terobjs/items/beetleaves` (picked up as `gfx/invobjs/beetleaves`, 1x1). Green kale gave 72 `gfx/invobjs/seed-greenkale` and dropped `gfx/terobjs/items/greenkale` (picked up as `gfx/invobjs/greenkale`, 1x1). All match the bot's ground-item matches ("beet", "kale"). Poppy: 60 `gfx/invobjs/seed-poppy` into the inventory; on the ground `gfx/terobjs/items/flower-poppy` and (this time two) `gfx/terobjs/items/poppypod`, picked up as `flower-poppy` and `poppypod` (1x1); both match the bot's "poppy". Hemp (owner dropped and picked up his own): seeds `gfx/invobjs/seed-hemp`, fibres `gfx/invobjs/hempfibre` (`gfx/terobjs/items/hempfibre` on the ground; the bot now matches "hempfibre", so buds are left alone). Dropped seeds lie on the ground as a generic `gfx/terobjs/items/seeds`.
- **Picking up ground items (owner, 2026-12-03):** no room check beforehand. The bot just picks the item up; if it lands on the cursor (no room), it drops it back on the ground, empties the inventory, seeds included (owner: so the big items fit; replanting fetches seeds back from storage), and comes back for it. Seeds still carried when picking up ends are kept for replanting. Applies to every crop's ground items.
- **Stacking to save room (owner's idea, 2026-12-03; to confirm, not built):** the owner believes that holding an item on the cursor and Shift+Ctrl right-clicking another of the same kind in the inventory stacks every item of that kind. Useful after splitting and slicing (watermelon slices stack 3 to a square; pumpkin flesh doesn't stack, owner).
  - The owner also thinks items picked up off the ground stack on their own. To record tomorrow: stacking by Shift+Ctrl and on pick-up, for slices, leaves, radishes and the like.

## Growth times by region (owner's idea, 2026-12-04; design in progress, not built)
- **Game fact (owner):** how long a crop takes to grow depends on where it is on the map; white onions may grow faster in one place than another.
- **Goal:** learn real growth times per crop and place from what the client sees, so there are no guessed crop tables ("no guesses" rule), and quality runs can be scheduled for when a field is actually ripe.
- **What the client can see:** a plant's stage (first byte of its sprite data) whenever it is loaded, i.e. while a character is near it. Bots know exactly when they planted a tile. When nobody is near, only bounds are known: "stage 2 at 10:00, stage 3 at 13:00" means the change happened somewhere in between.
- **Proposed:** a quiet recorder in every session (bots or play): each plant tile (grid ID + tile, as `Locator`) gets its planting time when we plant it, and each stage change with the time it was first seen and the last time the old stage was seen. Per crop and region, the times are summed up as "planted to ripe: between X and Y hours, N fields seen". Shown in a window, and the Scheduler / `farmq` could use them.
- **Open questions for the owner:** what a "region" is in the game (the same large area as the 3-hour quality roll? a map grid? a named region?); whether growth continues while nobody is logged in (real time) or only while the area is loaded; whether anything else changes growth speed (season, fertiliser, tile, weather); and whether to also record when plants first appear, for fields planted by hand.
- **Owner's answers (2026-12-04):**
  1. Growth speed comes from a hidden noise map: no named regions, and nobody knows how fast it changes from place to place. So times are kept **per field** (its exact place), and nearby fields can be compared to see how much the speed changes over distance.
  2. Crops keep growing while nobody is logged in (real time).
  3. **Bee hives** speed up growth within a radius (not straw-giving crops). **Winter** stops all growth, except near a **mound bed** supplied with mulch (also a radius). So each sample notes the season (the client's calendar knows it, `Astronomy.is`) and any bee hives or mound beds seen near the field, and samples are only compared like with like.
  4. Only crops planted by bots and scripts are recorded (exact planting time); fields planted by hand are not.
- **Still open:** the object names and radii of bee hives and mound beds; which crops give straw (not sped up by hives); whether a winter pause counts against the timer or the clock simply stops (the recorder would subtract winter time if it stops).
- **Owner (2026-12-04):** no hard-coded effects: the recorded numbers should show whether bee hives (or anything else) speed up a crop. Most bases build mound beds, so winter usually doesn't stop crops. A bot that fills mound beds with mulch is planned (owner; designed later).
- **Nurgling's facts (ideas only):** bee hive object `gfx/terobjs/beehive` (hitbox ±4), with a "Show beehive radius" circle of 150 units (about 13.6 tiles). Mound bed `gfx/terobjs/moundbed` (about 31 x 21 units, sits on field tiles and is skipped when seeding), with a "Show mound bed radius" circle of 220 units (Nurgling's note: about 20 tiles). Mulch is the item. Nurgling uses these only to draw the circles; it has nothing on growth times or on filling mound beds.
- **So each sample records,** besides crop, place and season: the distance to the nearest bee hive and mound bed (and the mound bed's marker, in case it shows mulch), and the analysis compares fields with and without them. The radii above are only for showing circles.
- **Mound beds (owner, 2026-12-04):** a tile is inside a hive's or mound bed's radius only if the tile's **center** is within it. The client now shows both reaches as those tiles (`RadiusMark`, Custom settings). The mulch bot must fill the mound beds **in autumn, every in-game year** (before winter); how a mound bed shows it needs mulch is still to be logged (window log, one full and one low).
- **Bee hives may not be a flat boost (owner, 2026-12-04):** the owner believes a hive has "charges" that it hands out every so often to eligible plants in its reach, each charge speeding up one plant. With one hive on a large field, only some plants grow faster even though all are in reach. So the recorder keeps times **per tile**, not just per field: plants in a hive's reach that finish early show up as a spread (fastest, slowest, median per field), while the slowest tiles of a field show the base speed of that spot. Comparing with fields out of reach will show whether that is right.
- **Owner (2026-12-04):** because nobody knows exactly how hives work, players over-cover their fields with hives so every plant gets enough charges and they all grow at the same rate. So a well-covered field should show a narrow spread; a wide spread flags a field that is under-covered (worth reporting as a hint to add hives).
- **Mound bed facts (owner, 2026-12-04):** no window; a flat object you walk over without colliding. Its marker changes between full and not full. A fill lasts about a month (real time); the owner just refilled all of them, so the empty marker is learned later. To read the full marker: Record my actions on, then click the mound bed (map clicks on objects are logged with their marker; standing on it logs nothing).
- **Filling a mound bed (owner, 2026-12-04):** fill the inventory with mulch, hold one mulch on the cursor and Shift+right-click the mound bed; the player walks to it and it takes as much mulch as it needs (maybe the same number each time, unknown). The recorder will show the count (Inventory -N mulch) and the markers before and after when the owner records a refill.

## Excess quality seeds feed the bulk fields (owner's design, 2026-12-04; built, not yet verified in game)
- Instead of going to swill (Swill step 7, "quality chest at most half full"), excess quality seeds and produce (whatever replants a tile) are **bled into bulk farming**.
- A new area role for excess quality seeds/produce. When the bulk `farm` replants a crop and such an area holds that crop's seeds/produce, it takes **all** of it from there first, and plants the rest of the field with the usual bulk seeds/produce (its own harvest, then storage).
- **Decided (owner, 2026-12-04):**
  1. Same system as now (quality chest kept at most half full, lowest piles out), but if an area with the excess role lists the item in both Put and Take, the excess goes there instead of to swill; otherwise to swill as before.
  2. The Put/Take lists decide what each excess area holds (only wheat seeds listed = only wheat seeds there), so one area for everything or one per crop both work.
  3. Containers only: no stockpiles, no barrels (a barrel averages quality).
  4. Mixing excess and bulk seeds in one field is fine.
- **Swill from bulk storage takes the lowest quality first (owner):** newer harvests are better than the oldest in storage, so the worst goes to swill. Today `SwillBot.fromcontainers` goes container by container (nearest first) and takes the lowest within each; to be right across the area it should read all containers first and take from wherever the lowest copies are.
- **After the excess, the best of bulk storage (owner, 2026-12-04):** when the excess runs out, the bulk farm fetches the highest quality the storage area has (`fetch mode=best`: every container read, the best taken, then barrels and piles).
- **Built (2026-12-04):** role `excess` ("Excess quality seeds"); `SwillBot.halve` sends quality-chest excess that has an excess area there (`SwillBot.toexcess`), the rest to swill as before, anything with nowhere to go back to the quality chests. Ordinary `deposit` and `fetch` leave excess areas alone. `FarmBot.fromexcess`: before replanting with an item that has an excess area, the carried copies are stored and the excess taken (best first); `fetch ... mode=best` for the rest. Swill from bulk storage: `SwillBot.stock` notes what each container holds and `plan` picks the area's lowest copies.
- **Where replanting seeds/produce come from (owner, 2026-12-04; built as `BulkSource` and the roles `qseeds`, `bulkseed`; not yet verified in game):**
  1. Every area with the role "Excess quality seeds" that lists the crop's seed/produce (Put/Take): take all it can from all of them.
  2. Still short: every **bulk storage** area that lists it: areas with the new role "Normal bulk seeds/produce" and areas with "Bulk seed sorting". Among all of them, the highest quality first, wherever it is (not the nearest area).
  3. Seeds and produce alike.
  - With it, the new role "Quality seeds" (owner approved): bulk bots (farm, fetch, deposit, overflow, swill) never use it even if its Put/Take list items; `farmq` lists it first for its seeds area; Surplus to swill uses every Quality seeds area by default.
  - **Decided (owner, 2026-12-04):** (1) "lists it" = under Take; (2) areas with neither bulk role are ignored for replanting; (3) stockpiles (quality unknown) only when the containers and barrels don't have enough; (4) readings of containers and barrels from the last hour are reused, older ones read again.
- **Always the best (owner, 2026-12-04):** the bulk farm always replants with the best seeds/produce there are: after the harvest, the replant item is stored with the rest of the stock, then excess quality seeds are taken, then the best of all bulk storage (`BulkSource.fetch`). Costs a storage trip before replanting. Barrels average what is poured in, so seeds kept in barrels only count as their barrel's average.

## Quality-sorted seed barrels (owner's design, 2026-12-04; built as `SeedSort`, not yet verified in game)
- A bulk seed area with 5-10 barrels in which the bot keeps seeds apart by quality, so barrels can be used for bulk seeds without losing the best. When storing, it reads every barrel's quality and decides per stack which barrel to pour it into, to keep quality as high as possible.
- Proposed rule (to be confirmed): pour each stack into the best barrel that is not better than the stack (it raises that barrel and never lowers a better one); better than every barrel: an empty barrel if there is one (a new top), else the top barrel; worse than every barrel: the lowest barrel. Replanting takes from the top barrel; swill takes from the lowest.
- Open: pouring a single stack (the Shift+Ctrl item-act pours every stack of the kind: to be recorded); one crop per area or several; how many barrels each crop gets.
- **Decided (owner, 2026-12-04):**
  1. The proposed rule above.
  2. Pouring one stack: hold the stack and right-click a barrel that isn't full; it takes the stack, or part of it if there isn't room (the rest stays on the cursor: next barrel by the rule). The owner may record it to confirm.
  3. One crop per area: a new role ("Bulk seed sorting"), the seed in its Put and Take lists. `deposit` sends that seed there with the sorting rule, the bulk farm replants from its top barrel (after excess quality seeds), swill takes from its lowest barrel.
- **Built (2026-12-04):** role `seedsort` ("Bulk seed sorting"). `SeedSort.put` (from `deposit`): opens every barrel in the area and reads it (amount by the item's name in the window text, quality from the window), then pours stacks best first, each with a plain right-click while held; what stays on the cursor marks the barrel full and goes back; the barrel is read again after each pour. `fetch` from such an area (the farm's replanting) takes from the top barrel down; swill takes from the lowest barrel up (`SeedSort.take`, `Barrels.take` with an order).
