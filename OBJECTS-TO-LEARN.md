# Objects and things to learn for future scripts (2026-12-05)

Made by going through the source of the five clients surveyed in CLIENT-SURVEY.md (Hurricane, Ender, Nurgling 2, KamiClient, Ardennes) and listing every game object, window, menu option and state number their code works with, then marking what MarioClient's bots don't know yet.

**How to read it.** The "hints" are facts as the other clients' code has them. They are leads, not knowledge: by the owner's rule (no guesses), nothing here is used by a bot until it has been seen in our own game, and each then goes into `GameFacts` so the game check covers it. Hints can be out of date; Nurgling's public source is from February 2026, Ardennes' from June 2025.

**What I need for each object** (the same three things every time; one sitting per object):
1. **Window log** on (Custom settings > Bots > "Log every window that opens"), open the object, paste Copy log: gives the window title, its parts, buttons and bars.
2. **Record my actions** on (Tools), do the job by hand once from start to finish, paste Copy log: gives every click, menu option and item move in order.
3. **Its looks:** the state number in each state (empty, in use, done, full, lit...). With "Show internal names" on, hovering shows it; or the recording names it at each click.

Already known and in `GameFacts` (nothing needed): barrel, chest, cupboard, cistern, trough, compost bin, chicken coop, well, bee hive and mound bed (reach only), gates, stockpiles, crop plants, ground items.

---

## 1. Storage: more container kinds

The bots open containers by name (`chest, crate, cupboard, coffer, box, basket, cabinet`). The other clients list these, each with its own window title:

| Object (`gfx/terobjs/...`) | Window title (hint) | Need |
|---|---|---|
| `largechest`, `exquisitechest`, `bonechest`, `stonecasket`, `coffer` | Large Chest, Exquisite Chest, Bone Chest, Stone Casket, Coffer | window log each, so "full" can be learned per kind |
| `crate`, `linencrate`, `woodbox`, `metalcabinet` | Crate, Linen Crate, Woodbox, Metal Cabinet | same |
| `wbasket`, `thatchbasket`, `strawbasket`, `birchbasket`, `leatherbasket` | Basket, Basket, Straw Basket, Birch Basket, Leather Basket | same |
| `shed`, `granary` | Shed, (unknown) | window log; a shed is big: how its fullness shows |
| `htable` (herbalist table) | Herbalist Table | window log; how "done drying" shows on an item |
| `studydesk`, `studydesk-big`, `grandstudydesk` | Study Desk | window log; how curiosities sit in it |
| `furn/table-*`, `furn/cottagetable` | Table | window log (also needed for "keep tableware from breaking") |
| `producesack`, `iconsign`, `sign` | (labels in other clients) | what their overlay or text is, to write it over them |

Hint for chests and cupboards: marker 2 = open by someone/being used (Nurgling waits on it). Stockpile kinds seen: `-bark, -block, -board, -bone, -branch, -brick, -cavebulb, -cloth, -coal, -fish, -hide, -lemon, -metal, -nut, -oddtuber, -onion, -orange, -ore, -pipeleaves, -pumpkin, -soil, -trash, -wblock`: each new kind gets calibrated by `calibrate` once it exists in a storage area.

## 2. Workstations with a fire or a timer

These are where most of the other clients' automation is. Common pattern in their code: a "fuel" bit, a "lit" bit and a "done" bit in the state number, a window with a fuel bar, and a "Light" step with a held torch or a fire starter.

| Object | Hints from the other clients | Need |
|---|---|---|
| `oven` | fed with 4 branches; state bits for fuel and lit | window log; recording of: load, add branches, light, take out; state numbers empty/loaded/lit/done |
| `kiln` | container window "Kiln"; fuel + light | same |
| `smelter`, `primsmelter`, `fineryforge`, `steelcrucible`, `crucible` | smelter fed 9 or 12 coal; windows "Ore Smelter" / "Smith's Smelter" told apart by state bit 128; finery forge has a smelt timer; steel crucibles are refuelled over days | window log each; recording of a full smelt; where the timer or progress shows |
| `smokeshed` | window "Smoke shed"; state bit 16 = smoking; wood blocks as fuel, the wood kind matters | window log; recording; state numbers |
| `tarkiln` | state bit 4 = burning; "Collect coal" afterwards | window log; recording of load, light, collect |
| `cauldron` | state bits: 1 fuel, 2 lit, 4 water, 8 boiling; window "Cauldron" | window log; recording of filling with water, lighting, a boil recipe |
| `fireplace`, `pow` (fire), `brazier`, `candelabrum` | fire: marker 17 = burning; candelabrum 3 = lit | only if a bot needs light or a cooking fire |
| `roastspit` | Hurricane has a roasting-spit bot ("Turn") | recording of one roast |
| `ttub` (tanning tub) | state: 0,1,4,5 = not prepared; 6 = tanning; 8,9,10 = done | window log; recording of water + bark + hides in, leather out |
| `dframe` (drying frame) | no state number: what hangs on it is an overlay; names ending `-blood`, `-windweed`, `-fishraw` = still drying | recording of hanging a hide and taking a dried one; overlay names seen |
| `cheeserack` | holds cheese trays; Hurricane writes the tier over it | window log; recording of tray in/out; how a tray's stage shows |
| `curdingtub` | Nurgling unloads curd from it | window log; recording |
| `churn`, `quern`, `loom`, `ropewalk`, `swheel` (spinning wheel), `potterswheel`, `anvil`, `meatgrinder` | crafting stations: a recipe needs to be near them | which recipes need which; whether they have a window of their own |
| `gardenpot` | states: needs soil, needs water, planted, ready (shown as icons by Kami, Nurgling) | recording of soil, water, plant, harvest; state numbers; overlay names |
| `beehive` | "Harvest wax"; honey taken with a bucket; Hurricane shows a "ready" icon | window log; recording of taking wax and honey; state numbers |
| `rabbithutch`, `dovecote` | hutch has food and water like the coop | window log; recording of feeding; state numbers (as done for the coop) |
| `well` | known for barrels; also `Check water` quality | nothing new |
| `saltbasin`, `claypit`, `lobsterpot`, `fishingnet` | gathering spots | later, with gathering |

## 3. Farming beyond fields

| Thing | Hints | Need |
|---|---|---|
| Trellis crops (grape, hops, pea, peppercorn, cucumber) | plants under `gfx/terobjs/plants/` on a `trellis`; harvested without replanting; "destroy plant" to clear | plant names and stages per crop (the `plants` scan bot does this standing next to them); recording of one harvest |
| Trees (`gfx/terobjs/trees/...`, 160+ names) | growth is in the tree's data, shown as a percent by four clients; "Take bough", "Take bark", "Pick leaf", fruit and seeds per kind; "Chop", then log: "Chop into blocks", "Make boards"; stump: remove | recording of each of those on one tree; where the growth number sits |
| Bushes (`gfx/terobjs/bushes/...`) | berries and leaves, same percent idea | recording of one pick |
| Planting trees | "Plant tree" from a treeplanter's pot; garden pot first | recording of the whole pot-to-ground sequence |
| Boulders (`gfx/terobjs/bumlings/...`, 60+ kinds) | "Chip stone" with a pickaxe; stone drops into the inventory | recording; how a used-up boulder shows |
| Forageables (`gfx/terobjs/herbs/...`, 45 kinds) | "Pick"; Ender has "Pick all" | names seen around your base are enough |
| Plowing with a `vehicle/plow` | Nurgling plows with the metal plow | recording of hitching and plowing a strip |
| Compost and soil | `stockpile-soil`; "Collect To Pile" | recording of emptying a compost bin |

## 4. Animals

| Thing | Hints | Need |
|---|---|---|
| Tamed animals: `gfx/kritter/cattle`, `sheep`, `goat`, `pig`, `horse`, `reindeer` | the game's own **Cattle Roster** window lists every animal with its stats and has per-animal buttons; the herd bots read it and mark animals to slaughter | window log of the roster for each kind; recording of: opening it, naming/branding, "Slaughter"; which stats you select on |
| Milking, shearing | "Shear wool"; milk into a bucket by using the bucket on the animal | recording of each |
| Butchering a carcass | options in order: "Skin", "Clean", "Butcher", "Collect bones"; the carcass is lifted to a butcher's spot first in some setups | recording of one animal from kill to bones |
| Chickens | "Wring neck", "Pluck", "Clean"; eggs and feathers from the coop window | recording; coop window already known |
| Rabbits | "Clean Rabbit Carcass"; hutch | recording |
| Bees, silkworms | silk: eggs, feeding cupboards, cocoons ("Kill"), moths paired | only if wanted; a long chain |
| Wild animals (90+ kinds seen) | the other clients keep lists of aggressive ones and per-kind sizes | our pathfinder already has footprints; an alarm list would need your pick of which are dangerous |

## 5. Vehicles and carrying

| Object | Hints | Need |
|---|---|---|
| `vehicle/cart`, `wagon`, `wheelbarrow` | windows "Wagon" etc. with "Cargo"; liftables loaded by carrying onto them | window log; recording of loading and unloading a liftable and an item |
| `vehicle/rowboat`, `dugout`, `coracle`, `snekkja`, `knarr` | "Snekkja" window; coracle carried on the back | only if a bot should cross water |
| `vehicle/plow`, `primsled`, `sleigh`, `skis` | | later |
| Horses | "Giddyup!" to mount; speed settings separate | recording of mounting and dismounting |
| Lifting objects | `act("carry")` then click (we use it for troughs and barrels) | known |

## 6. Mining

| Thing | Hints | Need |
|---|---|---|
| `minesupport`, `column`, `minebeam`, `ladder`, `minehole` | supports cover a radius (differs by kind) and have health; the other clients colour them by it | radius per kind; where the health number is |
| Mining a tile | the mine cursor from `paginae/act/mine`; dust falling warns of a cave-in (the "minesweeper" numbers) | recording of mining a few tiles; what the dust looks like in the object list |
| Ore and stone | `stockpile-ore`, `-coal`, stone kinds; ore names for tile highlight | which you mine |

## 7. Buildings, doors and travel

| Thing | Hints | Need |
|---|---|---|
| Houses and their doors: `arch/logcabin`, `timberhouse`, `stonestead`, `stonemansion`, `greathall`, `stonetower`, `windmill`, `primitivetent`, each with `-door` inside | the outside door is part of the house model (we handle stone mansion: mesh part 16) | the door part number for each house kind you use (one recorded walk through each) |
| `arch/cellardoor`, `cellarstairs`, `upstairs`, `downstairs`, `ladder`, `minehole` | portals | recorded as routes already; nothing unless a new kind fails |
| Walls and gates: `palisade*`, `brickwall*`, `drystonewall*`, `pole*` with `seg`, `cp`, `gate`, `biggate` | gate marker 1 = open (matches ours) | brick wall and pole gates not yet seen by us: one recording each, only to confirm 1/2 |
| `road/milestone-*`, `charterstone`, `thingwall`, `villageidol`, hearth fire | fast travel; charter secrets | only if bots should travel far |
| `barterstand`, `barterarea` | window "Barter Stand" | only if trading is wanted |

## 8. Items and inventory actions

| Thing | Hints | Need |
|---|---|---|
| Item menu options | seen in the others: Split, Slice / Slice up, Empty, Open, Eat, Drink, Scale (fish), Peel, Crack open, Squeeze, Grind | recording when a job needs one |
| Tools needed for a job | axe, pickaxe, shovel, scythe, saw, bucket, butcher's knife... the others equip the right one first | which tool each job needs: falls out of the recordings; equip sets now exist for this |
| Curiosities | study window, "LP/h", time (now read by fact `info.curio`) | window log of the study window |
| Food | FEP info is read (Cookbook); eating: "Eat" | only if a bot should eat |
| Wounds and treatment | Ender lists treatments per wound | not for bots |
| Crafting window | the "make" window: inputs, outputs, Craft / Craft All buttons; Nurgling's autocraft reads the recipe's inputs from it | window log of the craft window on two or three recipes; recording of one craft; this is the base of CRAFTING.md |

## 9. Game windows and status the other clients read

| Thing | Hints | Need |
|---|---|---|
| Swimming / tracking / criminal acts toggles | `paginae/act/swim`, `tracking`, `crime`, `nopeace` | nothing: menu actions by name |
| Party, kin list, village and realm chat | player colours by kin group for alarms | only for alarms |
| Quest log | quest helper in four clients | window log of the quest window |
| Prospecting, land survey | windows "Land survey" | later |
| Fishing | a "This is bait" window and a fishing menu with fish chances | window log; recording of one cast |

---

## What I'd ask for first

In the order that opens up the most scripts for unattended play:

1. **Crafting window** (window log + one craft recorded): unlocks the crafting orders bot.
2. **Cattle Roster** for the animals you keep, and **one butchering** recorded: unlocks herd bots.
3. **Drying frame, tanning tub, smoke shed, oven**: one job each recorded with the window log: unlocks the hides, leather and food chains.
4. **Trellis crop names and one harvest**, **garden pot** sequence: unlocks the remaining farming.
5. **Tree: bough, bark, leaf, chop, blocks, boards** on one tree: unlocks wood gathering.
6. **The other container kinds you actually use** (window log each): makes storage bots work with them.

Everything else can wait until you want that script.
