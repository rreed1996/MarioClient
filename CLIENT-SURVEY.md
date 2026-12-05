# What the other clients changed (survey, 2026-12-05)

For going over with the owner: which of these to add or try. Ideas only; no code or art is to be copied.

## Which clients

From loftar's client statistics page (havenandhearth.com/portal/cltrack/, linked from the forum thread "Custom-client leaderboard"). The page has no dates on its axis, so the shares below are measured from the last third of the "Daily use" chart (roughly the last year, if the chart starts when counting began in February 2024). Client names are self-reported.

| Client | Share | Source read | Last commit read |
|---|---|---|---|
| Hurricane | about 26% | github.com/Nightdawg/Hurricane | 2026-11-22 |
| Ender (ender + ender-steam + ender-beta) | about 27% | github.com/EnderWiggin/hafen-client | 2026-09-29 |
| Nurgling 2 | about 6% | github.com/Katodiy/nurgling2 | 2026-02-13 |
| KamiClient (a fork of Ender) | about 6% | github.com/DerKamii/KamiClient | 2026-09-07 |
| Ardennes (ArdClient) | about 1% | github.com/Cediner/ArdClient | 2025-06-22 |

Left out: "unknown" (about 17%, clients that set no name), "default" (the stock client, about 8.5%), and three small clients at 1.2-1.5% whose source I could not find ("Not Really Stable", "hafen-replica", "Meow"). Ardennes is the next one with public source. The Nurgling 2 repository's last commit is from February; its author says GitHub is mostly a backup, so newer features may be missing here.

**How it was read:** each client's changelog (Ender, Kami), every option in its settings windows, and the list of files it adds to the stock client (bots, overlays, windows). Not a line-by-line comparison of every changed stock file, so small unlisted tweaks can be missing.

Letters after an item say who has it: **H** Hurricane, **E** Ender, **K** Kami, **N** Nurgling 2, **A** Ardennes. **[have]** = MarioClient already has it or something close.

---

## 1. Inventory and items

- Quality number on items, with corner, size, colors by quality, rounding (all) **[have]**
- Average quality on stacks (E, K) **[have]**
- Inventory sort button (E, K, H, A) — *designed, not built*
- "Stack all" / "Unstack all" actions (H); auto-stack toggle at login (H)
- Extra list view of an inventory: items grouped by name with counts, sortable, with mass transfer from the list (E, K)
- "Repeat" mode: a right-click menu choice is applied to every item of the same kind (E, K, H as Ctrl+Shift auto-repeat)
- Item filter / search window that highlights matching items in all open inventories, with queries by name, FEP, hunger, energy, materials (E, K); search highlight of objects in the world (H, N)
- Mass transfer shortcuts: Alt+click variants for "all similar", for stockpiles too (E, H, A)
- Auto-drop list for the main inventory (E, H, A; A has "drop mined stone/ore" boxes); auto-drop leeches and ticks (H, N, A)
- Item drop protection: the held item drops only with Ctrl; never drop into water (E, H, A)
- Wear/durability bars, armor values, broken-item highlight on items (E, A)
- Item progress as a number or bar; curio study time on the item, in real hours (E, A, N)
- Hover-contents of stacks only while holding Shift (E, H, A)
- Container windows spread out or stack when opened (E, K, H, A)
- Drop an item on the portrait to equip it (E)
- Quick slots near the portrait: hands, pouches, belt, backpack, cape (E, H, A); second floating equipment widget (E)
- Equipment presets / one-key equips: bow, spear, sword and shield, traveller's sacks, slippers vs armor boots (E, K, H, N, A)
- Keep tableware from breaking (E, H, N, A)
- "Salt all" and sort-food buttons on tables (E)
- Belt shown as a line of slots (N) **[have]**

## 2. Information shown on objects in the world

- Crop growth stage (all) **[have]**; tree and bush growth percent (E, H, N, A)
- Barrel contents text (H, N, A) **[have]**; icon-sign text, display-sign text, produce-sack text (H, E, A)
- Radius of bee skeps, troughs, mound beds (all) **[have]**; mine support radius or covered tiles, colored by support health (E, H, N)
- Containers tinted by fullness: full / partial / empty (E, H, A); sheds by contents (A)
- Workstation progress: drying racks, tanning tubs, cheese racks finished / in progress / ready / unprepared (E, H, A); cheese rack contents or tier text (E, H); finery forge smelt timer (E)
- Coops and hutches colored by food/water need (A, K); trough fill level text (H, K); garden pot state: needs soil/water, empty, ready (K, N, A)
- Tree contents: seeds, leaves, boughs, bark available; harvest icons on trees, bushes and bee skeps (E, H, A)
- Object health / durability percent and crack texture (E, H, A, N)
- Object quality remembered after inspecting it, until it unloads (H, A)
- Animals that can be sheared marked (E); cattle mark rings (N)
- Collision boxes (all) **[have]**; hidden objects as boxes (all) **[have]**
- Speed of moving objects (H, A); movement paths of players and animals, your queued path (E, H, A)
- Critter auras you can click, speed-buff auras, midges, dangerous-animal radii (E, K, H)
- Damage numbers over fighters, incl. armor and wounds (E, H, N, A)
- Kin names always shown; rings under kin, party, quest givers (E, H, N, A)
- Area names drawn on the ground (N) — *on our list*
- Alt+click highlights an object for everyone in the chat using the client (E); permanent highlight with Alt+middle click (H); object "ping" (H)
- Inspect mode: tooltip with the resource name of what the mouse is over (E, H dev option)

## 3. World look and visibility

- Night vision / brightness (all) **[have]**
- Hide trees, bushes, boulders, walls, houses (all) **[have]**; also stockpiles, crops, trellises, logs, stumps (H, A); don't hide trees whose map icon is on (E, H)
- Simple crops (all) **[have]**; simple forageables (H, A)
- Flat world, no tile smoothing / blending / transitions (E, H, N, A)
- Flat or short cupboards, shorter palisades and brick walls, flat cave walls, straight cliff edges (E, K, H, N, A)
- Scaled-down trees and bushes; no swaying (H, A)
- Same look for cupboards, chests, cabinets regardless of material (E, H)
- Cupboard decals on top instead of on the door; click through decals (E, H, N, A)
- Cliffs / ridges colored (E, H, A); deep ocean darkened (E, N)
- Tile highlight: pick ground types (clay, ore rock...) to color in the world and on the map (E, K, N, A)
- Tile grid (E, A)
- Skybox (H, A)
- No seasonal ground colors, no wet ground, no cloud shadows, rain or snow (H; N, A partly) **[have: weather off]**
- No drug / drunk / Valhalla / screen-shake effects (H, N)
- No industrial or scent smoke (H); no yule lights (K)
- Hide ground clutter (all) **[have]**; hide earthworms (N); hide domestic animals (K)
- Claims shown: personal, village, realm toggles and on the map (N, E hotkeys)

## 4. Performance

- Terrain view distance (H) **[have]**
- Only draw objects the camera can see (H, experimental)
- Camera and jitter smoothing, rotation smoothing (K)
- Switch off parallel tick processing; different garbage collector (ZGC) in the launcher (K)
- Resource-cache purge button (K); SQLite resource cache (A)
- Background-window frame rate limit and UI timeout (stock has the limit; A adds more)
- Crash handling: many crash guards, crash logs in a folder, opt-in crash reports (K)
- Headless mode: the client without a window, for bots (N)

## 5. Map and minimap

- Automatic mapping to your own web map server: tiles, live position, markers (E, K, H, N, A)
- Map zoom with the wheel, closer zoom, zoom speed (E, H)
- Many more minimap icons, in categories, with "toggle all", presets, icon size (E, K, H); custom icons you make yourself (N)
- Tooltips for objects on the minimap; party names; circles under players (white friendly, red other) (E, H, N)
- Automatic markers: caves, mineholes, ladders, tar pits, wellsprings, amber and flint, quest givers, thingwalls (E, K, N)
- New marker named after the thing it is placed on (K)
- "Track" on a marker: a pointer leads you there, with distance (E); track an object you lost sight of, e.g. your boat (E)
- Pointer triangulation: two tracking readings give the spot (H); tracking vectors drawn on the map (N)
- Prospecting window "Mark" button (E, N)
- Biome name on the minimap; no biome borders; simplified map colors (E, K, H)
- View-distance box and grid on the minimap (E)
- Queued movement shown on the minimap; click-to-walk queue on the big map (E, N)
- Explored-area ("fog of war") overlay (N, A)
- Saved locations of fish, trees, terrain types with search windows (N)
- Timers for localized resources (N); general timers window (E)
- Compact map lock (K)
- Map export / import incl. marker and minesweeper data (E)

## 6. Interface

- Movable HUD pieces (H middle-drag, N, E partly) **[have, fuller]**
- Up to 6 extra action bars with their own keys, horizontal or vertical (H; E 2; A F-key / numpad / number belts) **[have: extra hotbars]**
- UI themes (E, H) **[have: our own]**
- Rebindable keys for almost everything (E, H) **[have for ours]**; turn off menu-grid letter keys (H, K, N, A)
- Extended craft window: search, favourites, history, filter by material, "how many to craft" (E, K); craft/build history toolbar (A)
- Quest helper: all open quest tasks in one list, sorted, with pointers (E, K, H, N)
- Study: lock the study window, report history, "curio finished" sound, auto-refill a finished curio from the inventory (E, H, N, A); study desk planner (N)
- Character sheet: base + bonus shown apart, detection / sneak / mining strength figures (E, A)
- Food tooltips: FEP categories, satiation, hunger, energy, q10 values, colored FEP count (E, K, A)
- Gilding window with chances (E, A); weapon damage tooltip (E)
- Full tooltips at once (E, A)
- Buff-style icons for swimming / tracking / criminal acts, and set them at login (E, K, H, N, A)
- Default walking speed at login, separate for horse (E, H, N, A)
- Calendar tooltip with season and days left (E, N)
- Drink meter: how much water/tea you carry (E, N); hunger / FEP meters (A); numeric meters **[have]**
- Hourglass percent (E, A)
- Chat: timestamps, bigger font, logs saved, sounds per channel, kin online/offline messages (E, H, A)
- Login: saved accounts with tokens (E, H, N, A) **[have via Scheduler]**; server status on the login screen (E); logout button at character select (E)
- Charter stone / hearth secret address book (E, K)
- Windows: snap back on screen, Esc doesn't close, no open animation (H, K)
- Console command history kept between sessions (K)
- Localization of the whole client (E, N)
- Encyclopedia / in-client help (N, E help buttons)
- Alchemy window: known ingredients, recipes, tested combinations (E, K)
- Cookbook (N, H and A via an external food-book server) **[have: our own]**
- Livestock manager: table of all animals with their stats (A; N in animal bots)
- Wound treatment info (E, K)

## 7. Camera and controls

- More cameras: free ortho, unlocked ortho, zoom limits, speeds, sensitivity, inverted axes, lock at 45°, snapping to north/east/south/west (E, K, H, A)
- Invert mouse wheel **[have]**
- Queued movement with Alt+click (E, H); walk with pathfinder on Ctrl+Shift+click, route drawn on the ground (H, A)
- Keep walking while the left button is held (H)
- Tile centering for clicks (E, H, A)
- Fine placement steps for position and angle; place without Ctrl (H, A)
- "Interact with nearest" key: gates, doors, forageables, critters, caves, ladders; and "lift nearest" (H, E gate key, N quick actions, A)
- Mount nearest horse / enter nearest vehicle key (E, H)
- Auto-choose a right-click menu option, with a per-option priority list and a key to skip it (E, H, N, A); "Pick all" (E)
- Menu grid extras: toggles as buttons, recent actions panel (E, N)
- Decal pickup protection (E, H)

## 8. Combat and safety

- Alternate combat UI: movable, health and stamina bars, openings as colored letters, move hotkeys shown, damage prediction, target's estimated agility (E, K, H, A)
- Info above fighters: openings, stance, coins/IP, cooldown (E, H, A)
- Highlights and rings for party, foes, current target; chase vectors; party member numbers (E, H)
- Combat range circles, archery radius and aim line, distance tools (H, K, N)
- Aggro keys: nearest, nearest to cursor, all in range, with kin colors / village excluded (E, H, N, A); re-aggro (N)
- Auto-peace animals when a fight starts; toggle peace on target (E, H)
- Alarms: sounds for unknown or red players, dangerous animals, chosen objects (custom alarm manager with your own sound files) (E, H, N, A)
- Auto-hearth or auto-logout when an unknown player appears (N, A)
- Starvation alerts: popup, screen vignette, repeating sound by energy level (N, A)
- Siege engine check, party permissions at login (H)
- Loot knocked-out players / auto-loot chosen gear (H); steal and drop buttons on another's equipment (E)
- Block attacking tame horses (K)
- Mining safety: minesweeper overlay from falling dust, safe/danger markers, mining safety assistant, support danger threshold, ore and stone counter (E, K, H, N)

## 9. Small automations (one key, one job)

- Auto-drink below a stamina threshold (H, K, N, A) **[have, with milk]**; refill water containers from nearby water (E, H)
- Add fuel: branches to oven, coal to smelter, wood to smoke shed, steel refuel (E, H, A)
- Fill cheese trays, place / take trays, slice cheese, open racks (H, A)
- Harvest nearest dreamcatcher, destroy trellis plant, harvest trellis (H, A)
- Clover feeding (taming), leash animal, shoo animals (H, N, A)
- Coracle / skis: put down and get in, pick up when out (H, A)
- Light with torch, split logs, butcher fish, open oysters, pick mussels and clay (A)
- Equip from belt (H, N)
- Wagon: load nearest liftable (H)
- Cleanup of an area, destroy area (H, A)
- Count objects (A); zone measure tool (N)

## 10. Full bots

- **Farming:** quality farmers per crop (N: 20+ crops), trellis crops (grape, hops, pea, peppercorn, cucumber), garden pots (fill, plant, harvest), tree planting by blueprint, plowing (N); flax and pepper bots (A) **[have: farm, farmq for our groups; trellis, pots, trees not]**
- **Animals:** cows, goats, sheep, pigs, horses, deer herd management (keep the best, butcher the rest), shearing, rabbits, chickens ("KFC"), bees (honey and wax, bough bee), silk production (N) **[have: feeding, watering]**
- **Processing:** butcher, hides to drying frames and leather, fish on frames, smoking, cheese production with orders, pickling, baking, frying fish, gelatin, lye, bone ash, block ash, bricks, tar kiln, steel, smelting, tobacco, wrapping, curding tubs, compost unloading (N); roasting spit, tar kiln cleaner (H)
- **Gathering:** chopper, chipper (boulders), boards and blocks, bark / bough / leaf collection, clay digger, forager along a route, fishing, catching bugs, quicksilver, dreams (N); fishing bot, grub-grub, ocean scout (H); miner with supports, tunneling (N, A)
- **Building:** place rows of barrels, chests, cupboards, crates, drying frames, kilns, cheese racks, tubs, trellises, cellar, with ghost previews (N); cellar digging (H)
- **Hauling and storage:** move liftables between areas, load/unload wagons and carts, free containers, fetch from storage, maintain stock levels, soil piles, swill collection to trough (N) **[have: deposit, fetch, swill]**
- **Crafting:** autocraft with presets, taking ingredients from areas (N) — *ours being designed in CRAFTING.md*
- **Needs:** eater (N) **[have: drinking; eating judged not needed]**; equipment bot (N)
- **Exploring:** world explorer, scanner (N); ocean scout (H)
- **Framework:** areas with roles (N) **[have]**; scenarios (N) **[have]**; route graph across map chunks with portals (N) **[have: NavGraph]**; bots interrupt widget (N) **[have: running gear]**; Discord webhook messages (N, A) **[have, fuller]**; database for recipes and storage contents (N, Postgres/SQLite) **[have: Ledger, Cookbook, Supabase sync]**; Python scripting for user bots (A); headless running (N)

## 11. Sound

- Separate volume sliders for annoying sounds: cauldron, quern, butchering, mining, chipping, creaks, splashes, instruments, weather (H)
- Custom client music; legacy background music on triggers (H, K)
- Better instrument window, MIDI playback (H)

---

## Suggestions for where to start (mine, for the talk)

Things that fit "unattended play" and are missing here:
1. Containers tinted by fullness and workstation progress (drying racks, tubs, cheese racks): the same looks our `FullLooks` already learns, shown to you.
2. Safety while away: alarm, then auto-hearth or logout when an unknown player appears; starvation alerts into Discord.
3. Mine support coverage and health, if mining bots are coming.
4. Animal herd bots and the processing chain (butcher, hides, cheese): the biggest block of automation Nurgling has that we don't.
5. Trellis and garden-pot farming.

Quality of life for when you play by hand:
6. Extended craft window (search, favourites, amount).
7. Item filter / search across open inventories.
8. Auto-choose right-click options and "interact with nearest" key.
9. More minimap icons, automatic markers, "Track" pointer.
10. Flat / short cupboards and walls, tile highlight, tree growth percent.

---

## Owner's choices

**2026-12-05:** go over the changes three or more clients share, automation left for later. Chosen so far: **all nine of "Inventory and items"** (inventory sort button, container windows spread or stack, quick slots, one-key equips, mass transfer shortcuts, item drop protection, keep tableware from breaking, progress and study time on items, stack contents only with Shift). First, Custom settings was reorganized into tabs by these groups (`haven.CustomSettings`, done); each of the nine gets its switch and settings on the Items tab (one-key equips and drop protection may sit under Controls). Details of each are being settled with the owner before building.

**2026-12-05, answers on the nine:** built (not yet verified in game; checks in TESTING.md): inventory sort (first step: whole items and stacks; between stacks later), container windows beside each other, stack contents only with Shift, progress number and study time on items, item drop protection (two switches, off by default), equip sets (per character, one or two items dragged into each set's boxes, a key per set), quick slots (every equipment slot can be switched on and moved on its own). Skipped for now: mass transfer shortcuts (owner will look at why the others have them). Waiting on the owner: keep tableware from breaking (a window log of a table with a nearly worn-out piece).
