# Crafting orders (owner's design, not built)

Started 2026-12-04. Its own bot, also ordered from the phone app. Build nothing until the owner says "build it".

## The idea
An order says "craft N of item X". The character fetches the materials from the areas if they are available, crafts them, and stores the results where they belong (the areas' Put lists, as `deposit` does).

## Decided
1. **Recipes: no guessing (owner).** A calibration step opens every crafting option in the menu grid and records what each recipe needs, from the craft window. Recipes come only from what the game showed.
2. **Orders list (owner).** The bot keeps a list of the orders that exist, and for each one shows what items are missing or still needed.
3. **Quality per order (owner):** highest quality, lowest quality, or doesn't matter.
4. **Stations (owner).** Each station kind will most likely have its own area role, and its own interaction steps:
   - **Oven:** open it; it has an inventory that takes cookable items, and a bar showing the fuel level. Using it includes fueling it with branches.
   - **Anvil:** right-click the anvil itself, not the hammer that hangs on it. When the character stands right against it, recipes that need an anvil can be crafted.

## Open questions
- Calibration: only the crafting part of the menu grid? Does the craft window say which station or tools a recipe needs, so the bot can learn that too?
- Missing materials that can themselves be crafted (boards for a chest): add them as orders of their own, or only report them?
- Oven: where branches come from (a "fuel" role?), the fuel level to refill at, and how the bot knows cooking is done.
- What happens with an order that is half done when materials run out: keep it open with the remainder?
- Other stations to describe: crucible, kiln, loom, spinning wheel, tanning tub, drying frame...
