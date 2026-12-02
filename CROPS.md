# Crop reference

Facts about crops, collected by reading the farming bots in the open-source Nurgling 2 client (github.com/Katodiy/nurgling2, `CropRegistry.java`, `HarvestCrop.java`, `SeedCrop.java`, `actions/bots/*Farmer*.java`). These are game facts used to configure our own bots; no code was copied. Anything marked "?" still needs checking in game.

## General mechanics

**Plants.** Plants in a field are gobs named `gfx/terobjs/plants/<crop>`. Their growth stage is the first byte of the sprite data.

**Harvesting.**
- Right-click the plant and pick **"Harvest"** from the flower menu. The plant disappears when done.
- **The stage you harvest at changes what you get**, so each crop has a list of (stage → result item) pairs. Example: carrots give Carrot Seeds at stage 3 and Carrots at stage 4.
- Byproducts (straw, fibres, leaves, flowers) end up on the ground in the field and are collected into a stockpile afterwards.

**Weeds.** Weeds (`gfx/terobjs/plants/fallowplant`, stage 0) grow on fields. They are harvested with "Harvest" too, to clear the tile.

**Planting.**
- You don't click the ground with a held seed. Right-click the seed item in your inventory (`iact`). The cursor turns into an area selector (cursor `harvest`).
- Then send a rectangle selection (`sel ul br 1`) of field tiles. Every free tile in it is planted in one action.
- Seeds plant **5 per tile** from a stack. Crops replanted from the produce itself (carrots, onions, beetroot…) use **1 item per tile**.
- Only `field` tiles (tilled ground) can be planted, and the tile must be free of other objects. Straw left on a tile can optionally be ignored.

**Raising quality.**
- Keep seeds and produce together in containers in a "seed" area.
- Each cycle, take the **highest-quality** items to plant with, and plant those first.
- Nurgling's quality mode plants small patches (default 1×4 tiles) from the very best seeds.
- When putting items back, return crops before seeds. Otherwise "Carrot" tries to stack into "Carrot Seeds".

**Stamina.** Below about 35%, drink to about 90% (waterskins), refilling waterskins if needed.

**Work pattern.** The field is worked in strips about 2–3 tiles wide, walking down one side and back up the other.

## Per-crop data

Columns:
- **Plant gob** is under `gfx/terobjs/plants/`.
- **Harvest stage → result** lists each harvestable stage and the item it gives.
- **Replant with** is the item used to plant.
- **Byproduct** is what to collect to a stockpile.

| Crop | Plant gob | Harvest stage → result | Replant with | Byproduct |
|---|---|---|---|---|
| Carrot | `carrot` | 3 → Carrot Seeds; 4 → Carrot | Carrot (seeds or the carrot) | — |
| Turnip | `turnip` | 1 → Turnip Seeds; 3 → Turnip | Turnip | — |
| Beetroot | `beet` | 3 → Beetroot | Beetroot | Beetroot Leaves |
| Red Onion | `redonion` | 3 → Red Onion | Red Onion | — |
| Yellow Onion | `yellowonion` | 3 → Yellow Onion | Yellow Onion | — |
| Garlic | `garlic` | 4 → Garlic | Garlic | — |
| Leek | `leek` | 2 → Leek Seeds; 4 → Leek | Leek | Leek (to pile) |
| Lettuce | `lettuce` | 4 → Lettuce Seeds | Lettuce | Lettuce Leaf |
| Green Kale | `greenkale` | 4 → Green Kale Seeds | Green Kale | Green Kale |
| Pumpkin | `pumpkin` | 4 → Pumpkin Seeds | Pumpkin | — |
| Flax | `flax` | 3 → Flax Seeds | Flax | Flax Fibres |
| Hemp | `hemp` | 4 → Hemp Seeds | Hemp | Hemp Fibres |
| Wheat | `wheat` | 3 → Wheat Seeds | Wheat | Straw |
| Barley | `barley` | 3 → Barley Seeds | Barley | Straw |
| Millet | `millet` | 3 → Millet Seeds | Millet | Straw |
| Poppy | `poppy` | 4 → Poppy Seeds | Poppy | Poppy Flower |
| Pipeweed | `pipeweed` | 4 → Pipeweed Seeds | Pipeweed | Fresh Leaf of Pipeweed |
| String Grass | `stringgrass` | 3 → String Grass Seeds | ? | ? |
| Wild Kale | `wildbrassica` | 3 → Wild Kale Seeds | ? | ? |
| Wild Onion | `wildonion` | 3 → Wild Onion | ? | ? |
| Wild Tuber | `tuber` | 3 → Wild Tuber | ? | ? |
| Wild Flower | `wildflower` | 3 → Wild Flower Seeds | ? | ? |

"Replant with" matches item names by fragment, so "Carrot" matches both "Carrot" and "Carrot Seeds". The bot picks the best-quality match.

## Trellis crops (different mechanics: planted on trellises, not field tiles)

| Crop | Plant gob | Harvest stage → result | Notes |
|---|---|---|---|
| Grape | `wine` | 6 → Grapes | perennial |
| Hops | `hops` | 6 → Hop Cones, Unusually Large Hop Cone | |
| Peppercorn | `pepper` | 6 → Peppercorn | goes to container |
| Pea | `pea` | 4 → Peapods | plant disappears after harvest |
| Cucumber | `cucumber` | 4 → Seeds of Cucumber + Cucumbers | plant disappears after harvest |
| Wild Gourd | `wildgourd` | 4 → Wild Gourd Seeds + Wild Gourd | plant disappears after harvest |
