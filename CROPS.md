# Farming guide

Game facts about crops and how the farming bots use them. Some stage data comes from the Nurgling 2 client. Entries marked "?" are unverified.

## Setting up fields

Everything is set up in the **Areas** window (Bots > Areas).
- **New area:** the area button at the top, then drag a rectangle on the map.
- **Roles:** the **+** beside the role list. The x on a role removes it.
- **Role settings:** the gear at the end of the Color row.
- **Put and Take:** drop an item on the panel, or type its name. Put is what the area stores, Take what bots may take from it. Clicking a Put item sets its keep amount.

### Once for the whole base
1. **Swill area:** a trough and cisterns, role **Swill**. In its gear, **Min q** is the lowest quality poured in (e.g. 500).
2. **Dumping zone:** an empty spot, role **Dumping zone**. What can't be swilled is dropped there.
3. **Swill list and Dump list** (Options > Custom settings): add the seeds and produce you farm, with a quality cut-off on the Dump list if wanted.
4. **Extra stock (optional):** an area with role **Storage** (kind in its gear, e.g. Barrels) and the item under Put. What a seed area doesn't keep goes there first, then to swill, then to the Dumping zone.
   - Containers kind: **Fill %** in its gear (e.g. 80). Manage inventory counts every square of the area's containers and, when they are fuller than that, takes the lowest-quality stacks of its Put items out (swill, then the Dumping zone, else Overflow) until it is at or just below. Empty: no fill limit.

### A bulk field
1. Plow the field and draw an area over it. Role **Crop**; in its gear pick the crop from the **Crop** list, e.g. Barley.
2. Draw a seed area next to it with one or two chests in it. Role **Normal bulk seeds/produce**. Put and Take: the seeds (or the produce for onions, garlic, beetroot).
   - Room: 1800 barley seeds is about 36 stacks, so one large chest.
   - Leave the keep amount empty. The field sets it.
3. In the field's gear, **Seeds from:** pick the seed area.
   - The field stores its harvest in, and replants only from, that seed area. Other bulk seed areas for the same crop are left alone.
   - **Swill field** (tick it in the field's gear): what the seed area doesn't keep, and the field's produce and ground items, go to swill (the Dumping zone below every Swill area's Min q) instead of Storage areas. Manage inventory does the same for a seed area that feeds only Swill fields. A Swill field never takes excess quality seeds. The items must be on the Swill list.
4. For straw, fibres and the like: an area whose Put lists them. Click the box badge on the item to allow stockpiles.
5. Run **Farm a field** (right-click it on the bot bar), choosing the field.
   - The run counts the plowed tiles. From then on the seed area keeps exactly what the field needs: tiles x 5 seeds, or tiles x 1 produce, in whole stacks.
   - Two fields can pick the same seed area: their needs add up.
   - A keep amount typed on the Put item wins over the counted one.

### Several bulk fields of one crop
1. Set up each field as above, all picking the same seed area under **Seeds from**.
2. Run **Farm all fields**, choosing the seed area.
   - Each field is harvested and its harvest stored before the next field.
   - Then each field is replanted in full, one at a time, with the best seeds of all the harvests.
   - **Harvest when:** every field fully ripe (the default), only the fully ripe fields, or every ripe plant.

### A quality field
1. Lay out 1x1 plowed tiles separated by paving (see "Raising quality" below). Draw one area over them, role **Crop**, the crop picked in its gear.
2. Draw a Quality seeds area with chests. Role **Quality seeds**. Put and Take: the seeds or produce.
   - In its gear, **Fill %:** how full Manage inventory keeps the chests. Empty means half full.
3. In the field's gear, **Seeds from:** pick the Quality seeds area. Several quality fields of one plant can each have their own.
4. Optional: an area with role **Excess quality seeds** for what the quality chests hold over their Fill %. It feeds the bulk fields first.
5. Run **Farm for quality** from the Scheduler, at the interval you choose.

## General mechanics

**Plants.** Plants in a field are objects named `gfx/terobjs/plants/<crop>`. Their growth stage is the first byte of the sprite data (the client can show it as a coloured circle: Custom settings > Objects).

**Harvesting.**
- Right-click the plant and choose **Harvest**. The plant disappears when done.
- One Harvest can take several plants: the game carries on to neighbouring ripe plants by itself. The bots let it finish rather than click the next plant, but stop it when only 5 inventory squares are free, to store the harvest.
- **The stage you harvest at changes what you get.** Carrots give seeds at stage 3 and carrots at stage 4.
- Byproducts (straw, fibres, leaves, flowers) drop on the ground in the field.
- Harvested crops are never dropped on the ground by the bots: they are carried to storage when the inventory is nearly full, and harvesting carries on afterwards.

**Weeds.** Weeds (`gfx/terobjs/plants/fallowplant`) are harvested with Harvest too, to clear the tile.

**Planting.**
- Right-click the seed item in the inventory (Shift for a stack). The cursor becomes an area selector; select the field tiles. Every free tile in the selection is planted.
- Seeds plant **5 per tile**, all from one stack. Crops replanted from the produce itself (onions, garlic, beetroot, carrots...) use **1 item per tile**.
- After the area is selected, the game walks the character from tile to tile in straight lines; an object in the way leaves that tile empty. The farm bot then plants the tiles left over one at a time, walking to each with its own pathfinder.
- **Produce comes in stacks.** A stack of onions doesn't plant when Shift+right-clicked; hover it until its contents show, then Shift+right-click a single onion. The bots do this themselves.
- Only plowed tiles free of other objects can be planted. Never right-click plowed ground while holding a plantable item: that plants it.

**Seeds.** Seed piles hold up to 50. One tile gives 10-18. A seed pile's quality is the average of what went into it, so merging piles averages their quality. Shift+clicking a seed pile into a container never merges it with others: it goes into a free square. Holding a pile and left-clicking another swaps them; only a right-click with a held pile merges.

## Raising quality

The developers do not publish how most mechanics work. What is written here about the quality roll comes from players' experience and data, not from a known rule.

- **The roll:** by experience, a planted tile comes out about -2 to +5 from the quality of what was planted.
- **Fresh rolls take time:** nobody knows for sure how the roll works. Players' experience is that planting the same crop again too soon gives the same roll. The general consensus is that 2 hours between plantings is enough. Some find 1.5 hours enough, and some find 2 hours too short. It seems to be per crop, over a large region: two different crops planted side by side each get their own roll.
- **Layout:** quality fields are 1x1 plowed tiles separated by paved tiles, so a Harvest takes just one tile. Give each crop 2 or more.
- **Keep quality seeds in containers, never in barrels:** a barrel averages the quality of everything poured into it.
- When putting items back, put produce before seeds, or "Carrot" may stack into "Carrot Seeds".

### Quality run

The quality farm bot (`farmq field= seeds= crop= extras=store|leave stage=`) is meant to run from the Scheduler, at the interval set there (see above for how long to wait between plantings):
1. Go to the quality field and harvest every ripe plant (multi-stage crops: also plants at exactly `stage=`; a fully grown plant is always harvested, so the cycle can't stall).
   - Before each harvest the character walks to the center of the nearest tile beside the plant's tile, in its row or column (never a diagonal one), and waits to stand still there.
   - It gets 5 tries to stop within a quarter tile of that center. A side tile with no way to it: the next nearest. If none works, the plant is harvested from wherever the character is.
2. Lettuce, watermelon, pumpkin: pick up each head / melon / pumpkin and Split or Slice it for its seeds.
3. Store everything replantable in the quality seed area's containers, one pile per square, never merged.
4. Plant **one** empty tile with the best there is: the best seed pile of at least 5 (a best pile under 5 is merged onto the next-best one with room, 50 at most), or the best single produce item, looked for inside stacks too. For carrots, turnips and leeks, whichever of the two is better, seeds on a tie. The rest goes back.
5. The rest of the harvest is dropped as it comes (leaves, crying onions, slices, radishes) or already lies on the ground (straw, fibres). At the end it is picked up and stored, or with `extras=leave` left to decay.
6. If anything was harvested, two pictures go to #information for that crop, last 30 days: its quality chart and its rolls chart (the rolls chart once it has harvested tile records, see below). The title names the crop and the field. A run that harvested nothing posts nothing there. The summary line stays in the run log.

### Tile records

Each tile the quality farm bot plants gets a record in `~/.haven-bot/hist-tiles.txt`, one line per tile:
- When planted: the tile's place, crop, field, character, time, seed quality, the schedule's interval in minutes (empty for a run started by hand), the season, and the distance in tiles to the nearest bee hive and mound bed in view.
- On each run: the stage of every recorded tile, with the time it was first seen.
- When harvested: the time and the harvest's quality. The result is `higher`, `lower` or `same` (less than 0.1 apart).
- A recorded tile found empty or holding another crop before the bot harvests it is closed as `lost`.
- Plants that were not planted by the bot have no record, and their harvest is not counted.
- Lettuce, watermelon and pumpkin give their quality when the head is opened. It goes to the recorded tile the head lies on or next to.

Two reports come from these records (`!report rolls`, `!report growth`):
- Rolls: per crop and interval, how many harvested tiles came out different from their seed, higher, lower, and the same (within 0.1).
- Growth: per crop and field, hours from planting until each stage was first seen. A run only sees a stage when it looks, so a stage was reached up to one interval earlier.

## Crop groups

The farm bot (`farm`) works by group: one way of farming per group.

**Single-harvest produce.** One harvestable stage; the harvest is one non-seed item, which is also what is replanted (1 per tile).

| Crop | Plant | Stage | Item |
|---|---|---|---|
| Red Onion | `redonion` | 3 | Red Onion |
| Yellow Onion | `yellowonion` | 3 | Yellow Onion |
| White Onion | `whiteonion` | 3 | White Onion |
| Garlic | `garlic` | 4 | Garlic |
| Beetroot | `beet` | 3 | Beetroot (leaves drop on the ground) |

Any onion can come out "crying"; crying onions are never replanted.

**Seeds plus a ground item.** Seeds into the inventory, one item dropped on the ground: wheat, barley, millet (straw), flax, hemp (fibres), pipeweed (fresh leaf), green kale (kale), poppy (flowers, sometimes pods). Shift+right-click on the seed pile itself gives the planting cursor. The ground items are valuable and take hours to despawn; the bots pick them up (Shift+right-click picks up the nearby ones of a kind) and store them, or leave them with `extras=leave`. Hemp at stage 3 gives a bud and no seeds, so that stage isn't used.

**Multi-stage crops.** Carrot (seeds 3, carrot 4), turnip (seeds 1, turnip 3), leek (seeds 2, leek 4; a leek is 1x3 in the inventory). Replanted with seeds (5 a tile) or produce (1 a tile); `stage=N` harvests at exactly that stage as well as fully grown, plants in between wait. `replant=seeds|produce|any`: with any, seeds first, produce only when no seeds can be had.

**Opened for seeds.** Lettuce (stage 4; seeds plus a 2x1 head on the ground, which Splits into seeds and leaves), watermelon (stage 4; 2-4 melons on the ground, 2x2, each Slices into 3 slices and seeds), pumpkin (stage 4; one 3x3 pumpkin, Slices into 8 slices and seeds). Replanted with seeds.

**Radish.** Stage 4; radishes and seeds into the inventory, nothing on the ground. The radish can't be planted; replant with seeds.

### Bulk farming

`farm area= crop= stage= replant= extras=store|leave whole=yes|no recheck=60`:
1. Go to the field (an area with a Crop role, or `crop=`).
2. Harvest the ripe plants, nearest first, storing in trips when 5 inventory squares are left. With "Only harvest when the whole field is ripe" (`whole=yes`, the default) nothing is harvested until every plant is ripe; in a scheduled run the bot posts the field's ripe percentage and asks the Scheduler to check again later (`recheck=` minutes).
3. Pick up and store (or leave) what dropped on the ground.
   - Lettuce, watermelon, pumpkin: in trips. As many heads as fit are picked up and all Split or Sliced; the leaves, slices or flesh are dropped on the field at once and the seeds stored. Back for more until none are left.
   - The dropped leaves, slices or flesh (and radishes, crying onions) are picked up and stored after the replanting, or left with `extras=leave`.
4. Replant every free plowed tile with the best seeds or produce there are: excess quality seeds first, then the best of all bulk storage (see below), in trips until the field is full.
5. Store what is left, and post to #information: harvest quality and tiles, replanted quality and tiles, then where it all went. "Stored in" lines name each storage area with the items left there (count and quality range); "Taken from" lines name what came out of one (seeds fetched to replant, or the worse ones the seed area sent on). Swilled, Dropped in the Dumping zone and Left on the field (extras=leave) lines are only there when something went there. A farmall run posts one such list for all its fields.

Keeping the best seeds or produce:
- During the harvest every copy of the replant item goes to bulk storage, also those below their Dump list cut-off, so they can all be compared.
- A farm run puts the harvest straight into the field's seed area during the harvest (keeping the best only when the chests are full). Once harvesting and picking up are done, the seed area keeps the best and the rest leaves in one trip, then the bot goes back to replant.
- A bulk area with chests and a keep amount (the Put entry's keep) holds only the best of the item in its chests, the keep amount in whole stacks. See "Best kept in chests" below.
- What is not kept leaves: to a Storage area that takes it, else swill (at or above the Swill area's Min q), else the Dumping zone.
- Storage full mid-harvest: the lowest there are, carried or stored, leave the same way, and the harvest carries on. Chests that keep the best are never taken from.
- A barrel counts at its average quality, so the lowest are taken out barrel by barrel, lowest barrel first.

A freshly plowed empty field is planted from storage straight away. The item to replant with is learned at the first harvest; before that, it is found in the areas' Put/Take lists by the crop's name.

### Where replanting seeds/produce come from

1. Areas with the **Excess quality seeds** role that list the item under Take: all of it, best first.
2. Still short: every area with the **Normal bulk seeds/produce** or **Bulk seed sorting** role that lists it under Take: the highest quality first, wherever it is. Stockpiles (quality unknown) only when containers and barrels don't have enough. Readings of containers and barrels are reused for an hour, unless something was stored in the area since, or the reading found none.

After replanting, unused seeds or produce that came from an Excess area go back into it. The rest goes to bulk storage.

**Quality seeds** areas are never used by bulk bots, whatever their lists say.

## Per-crop data

| Crop | Plant | Stage -> result | Replant with | On the ground |
|---|---|---|---|---|
| Carrot | `carrot` | 3 -> seeds; 4 -> carrot | seeds or carrot | - |
| Turnip | `turnip` | 1 -> seeds; 3 -> turnip | seeds or turnip | - |
| Leek | `leek` | 2 -> seeds; 4 -> leek | seeds or leek | - |
| Beetroot | `beet` | 3 -> beetroot | beetroot | leaves |
| Red / Yellow / White Onion | `redonion` ... | 3 -> onion | onion | - |
| Garlic | `garlic` | 4 -> garlic | garlic | - |
| Lettuce | `lettuce` | 4 -> seeds | seeds | head (Split) |
| Green Kale | `greenkale` | 4 -> seeds | seeds | kale |
| Pumpkin | `pumpkin` | 4 -> (ground) | seeds | pumpkin (Slice) |
| Watermelon | `watermelon` | 4 -> (ground) | seeds | melons (Slice) |
| Radish | `radish` | 4 -> seeds + radish | seeds | - |
| Flax | `flax` | 3 -> seeds | seeds | fibres |
| Hemp | `hemp` | 4 -> seeds | seeds | fibres |
| Wheat / Barley / Millet | `wheat` ... | 3 -> seeds | seeds | straw |
| Poppy | `poppy` | 4 -> seeds | seeds | flowers, pods |
| Pipeweed | `pipeweed` | 4 -> seeds | seeds | fresh leaf |
| String Grass | `stringgrass` | 3 -> seeds | ? | ? |
| Wild Kale | `wildbrassica` | 3 -> seeds | ? | ? |
| Wild Onion | `wildonion` | 3 -> wild onion | ? | ? |
| Wild Tuber | `tuber` | 3 -> wild tuber | ? | ? |

Trellis crops (grapes `wine`, hops, peppercorn `pepper`, peas, cucumber, wild gourd) are planted on trellises and aren't farmed by the bots yet.

## Barrels

- A barrel holds one kind of bulk item. Its window ("Barrel") shows e.g. "3730 seeds of Wheat" and the quality, with **Take** and **Empty** buttons. The bots never press a barrel's Empty except in Manage inventory's barrel Storage areas.
- **A barrel averages the quality of everything poured into it**, so barrels are for bulk only; quality work keeps seeds in containers.
- **Pouring in:** hold one stack and Shift+Ctrl right-click the barrel: every stack of that kind goes in, but only if the barrel already holds that item. Into an empty barrel only the held stack goes; the next pour fills the rest.
- **Taking out:** Take gives a stack (50 seeds) per press.

### Best kept in chests

A bulk area (**Normal bulk seeds/produce** or **Bulk seed sorting**) with chests and a keep amount, for seeds or produce. The keep amount is the one typed on the item's Put entry, or else what the fields that name the area under **Seeds from** need (see "Setting up fields"):
- The chests hold the best of the item, the keep amount. Whole stacks, so a little over when the stacks don't add up exactly. Each stack keeps its own quality.
- At every storing trip the carried copies and the chests are compared: the worse chest stacks come out, the better carried ones go in, and everything not kept leaves the area (Storage area, swill, Dumping zone).
- Barrels in such an area are not filled. Manage inventory moves their better seeds into the chests and empties the rest out, lowest barrel first.
- For extra stock, put barrels in a Storage area that lists the item: what leaves goes there first.

### Quality-sorted seed barrels

An area with the **Bulk seed sorting** role and no chests holds one crop's seeds in several barrels kept apart by quality. Each stack goes into the best barrel that is not better than it (raising that barrel, never lowering a better one); better than every barrel: an empty barrel, else the top one; worse than every barrel: the lowest. Stacks of one quality, or all bound for the same barrel, go in with one Shift+Ctrl pour. Replanting takes from the top barrel, swill from the lowest.

## Swill

Farming surplus becomes swill, which feeds animals and compost bins.
- **Swill list** (Options > Custom settings): only items on it ever go to swill.
- **Min q** on each Swill area (role settings, the gear button in Bots > Areas): a copy goes to the Swill area with the highest Min q it meets. Below every one it is dumped instead (low-quality feed lowers the animals' quality).
- **Keep amounts:** a Put item in an area can carry a keep amount. Manage inventory (`manage`) moves what an area holds above it to a Storage area, then swill, then the Dumping zone (Dump-list items only), else Overflow.
- **Quality seed chests** are kept at most half full, or at the Quality seeds area's **Fill %**: close piles are merged first, then the lowest piles go to their Excess quality seeds area, else swill.
- **The Swill area** holds the trough and the cisterns. Items are poured into the trough (hold one, Shift+Ctrl right-click it). After every trip the trough is lifted, emptied into the cistern with the most room (right-click the cistern while carrying it) and put back where it stood, facing the same way.
- **Cisterns** (`gfx/terobjs/cistern`, window "Cistern": litres and quality, an Empty button) are full at 2000 l. When every cistern is full, the one with the lowest-quality swill is emptied and used; if the trough's swill is worse than every cistern's, the trough's is thrown away instead.
- Swill per item: seeds about 0.02 l each (500 wheat seeds make about 10 l), most produce 0.1 l.

## Swill troughs by the fields

- An area with the **Swill trough** role holds one or more troughs next to a field. In its gear, **Swill from** names the Swill area it is emptied into (none: the nearest).
- In the field's gear, **Swill trough** picks it. During a farm run on that field, what goes to swill is poured into those troughs instead of walking to the Swill area: the fullest trough that isn't full first, then the next. Only copies that Swill area's Min q takes go there; what doesn't fit goes to the Swill area as usual.
- **Manage inventory** reads every trough in every Swill trough area. Each one with anything in it is carried to its Swill area and poured into that area's trough (emptied first if it held anything). It is set down close by while the area's trough is emptied into the cisterns the usual way (the worst cistern emptied when all are full), poured again while anything is left, then carried back to the spot it stood on, facing the same way.

## Feeding swill

`feed threshold=LITRES water=yes|no`:
- Areas with the **Swill consumers** role hold feeding troughs (full at 200 l, window "Food trough") and chicken coops; **Compost** areas hold compost bins.
- Each consumer and compost area names the Swill area it is fed from (**Swill from** in the area's role settings, the gear button in Bots > Areas). An area with none is not fed, and #information says so.
- Each Swill area's consumers are fed in turn. The Swill area's trough is filled from the lowest-quality cistern holding any (right-click the cistern while carrying the trough) and carried to each trough or coop that isn't full; a right-click with the carried trough pours. A trough reads 0 when empty and 7 when full; a compost bin 31 when full.
- A coop's state number is two flags: fodder full adds 2, water full adds 1 (3 = both full). A coop is ticked off only when its own number says so.
- Compost bins are filled only when every consumer trough is full and the cisterns hold more than the threshold.
- Leftover swill goes back into the lowest-quality cistern with room. One line goes to #information: swill used and what the cisterns hold.

## Watering chicken coops

- A **Water source** area holds a well (`gfx/terobjs/well`) and a barrel.
- A barrel holding anything but water is emptied first. It is lifted and held against the well, which reads 1 while filling and 2 when done; the barrel then shows a water plaque.
- The barrel is carried to the coops that need water and poured into each; the plaque gone means the barrel is empty: back to the well. At the end it goes back where it stood.

## Bee hives and mound beds

- Bee hives (`gfx/terobjs/beehive`, reach 150 units) speed up growth within their reach; mound beds (`gfx/terobjs/moundbed`, reach 220 units) supplied with mulch keep crops growing in winter. A tile counts only if its centre is within the reach. The client can show both (Custom settings > Objects).
- Growth speed differs from place to place, and crops keep growing while nobody is logged in.
