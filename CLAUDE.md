# MarioClient: project guide for Claude Code

A fork of the official Haven & Hearth client (upstream: github.com/dolda2000/hafen-client) with:
- a bot framework,
- a black and steel-grey "machine" UI theme,
- a movable HUD.

Work happens on the `bot` branch of github.com/rreed1996/MarioClient.

## Build and run
- Build: `ant`. Downloads go to `lib/ext` over HTTPS; see `ext-lib-base` in `build.xml`.
- Run: `java -jar bin/hafen.jar`, or double-click `Update.bat` (pulls, builds and launches; downloads Ant into `tools/` if missing).
- Installer: `installer/MarioClient.exe` (built from `installer/MarioClient.cs` by `installer/build.bat` with the .NET Framework 4 C# compiler that ships with Windows; C# 5 only). Run from any folder, it downloads a Temurin JDK 21 and Ant (any 1.10; dlcdn 1.10.18 first, then the archive) into `runtime`, each with .NET (TLS 1.2/1.3) and then Windows' curl.exe as a fallback, the `bot` branch source zip from GitHub into `client`, builds and launches; later runs update only when the branch's latest commit differs from `client.mario-commit`, keep `bin` and `lib` until the new build succeeds, and run a copy of the jar. Rebuild the exe after changing the .cs.
- Needs a Java 21 JDK. The jar manifest already carries the needed `--add-exports` flags.
- Preferences (window and HUD positions, theme toggle) are Java Preferences under the `haven/hafen` node.

## Owner's goals and preferences
- **Unattended play.** Bots that farm, put items in designated areas, and raise quality over time, with scheduled runs while away.
- **Look.** Black and steel-grey, machined: straight lines, bevels, rivets; no gold or swirls. The owner approved the current window, button, slider and checkbox styling.
- **HUD.** Every HUD piece movable and saved. Positions must adapt to different screen resolutions; Nurgling's top-left pixel anchoring is the thing to avoid.
- **Reference client.** Nurgling 2 (github.com/Katodiy/nurgling2) is the model. Use it for game facts and UX ideas only; don't copy its code or art.
- **Never ask for or handle the owner's game password.**

## Code map
**UI theme** (all toggled by pref `ui-theme`, default on, applies after restart):
- `src/haven/Theme.java`: palette, fonts, frame/rivet/plate drawing, generated close button.
- Themed paths are in the stock classes:
  - `Window.DefaultDeco`: `themed`, `drawtheme`;
  - `Button`, `TextEntry`, `CheckBox`, `HSlider`: a `Theme.on` branch in each.
- `src/haven/HudSkin.java`: recolors whitelisted `gfx/hud/...` artwork to a steel ramp at load time. Hooked in `Resource.Image`, keeping the original pixel format. Inventory slot colors are in `Inventory`'s static block.

**Movable HUD** (when the theme is on):
- `src/haven/HudModule.java`: draggable/resizable container. Position is saved as a fraction of free screen space in pref `hud-<id>` and flushed immediately.
- `GameUI.buildhud()` creates the modules: minimap, mapbuttons, menugrid, mainbuttons, character, buffs, calendar, fight, belt, belt2, belt3, chat.
- Extra hotbars (`GameUI.ExtraBelt`): off by default, switched on in the Edit HUD window (pref `hud-belt<N>-on`). Each shows its own page of the shared 144 belt slots (mouse wheel changes it, pref `belt<N>-page`); keys Shift+1..0 and Ctrl+1..0 (`kb_xbelt`), which `NKeyBelt` leaves alone while they are on.
- The `HudCheck` / `HudRow` / `MainBar` / `MapBar` classes build the square steel buttons. Their icons are our own, drawn in code in `src/haven/HudIcons.java` (map bar 24px by default, main bar 30px).
- Orientation: content implementing `HudModule.Orientable` (`HudRow`, `Belt`) can be turned vertical by right-clicking it in edit mode (pref `hud-<id>-vert`).
- Map buttons are attached to the minimap (`HudModule.attach`): they slide along its edges and switch sides past a corner (pref `hud-mapbuttons-att` = side,fraction). They are resized by button size (`HudModule.rescalable`, pref `hud-mapbuttons-size`, 16-48px), which rebuilds `MapBar`; overlay toggles live in `GameUI.mapbarol` so they survive that.
- Edit mode: `GameUI.edithud()`; Ctrl+Shift+H; `:hud`; the Edit HUD buttons.
- The stock HUD (Hidepanels) is still built when the theme is off.
- Chat is a resizable module too: `ChatUI.hudded` turns off its slide-up animation and top drag handle.

**World view** (`src/haven/GobView.java`; options in Options → **Custom settings** (`OptWnd.CustomPanel`, also `:view` and the bot menu's Display button); hotkeys Ctrl+Shift+N/X/V, listed under Keybindings → MarioClient with our other keys):
- Night vision brightens the game's light toward daylight by a level (`MapView.amblight`), with a plain light where the game gives none.
- `GobBox` draws an object's collision footprint flat on the ground, filled with a see-through color and outlined, over everything (owner prefers flat boxes, like most clients): `GobBox.shapes(res)` = the resource's `obst` polygons, or else its `neg` footprint box (`Resource.Neg.ac/bc`, e.g. logs). Yellow for "show boxes", grey for hidden objects. Players, animals and stockpiles have no shape in their resources: `GobBox.fallback(resname)` gives approximate footprints (stockpiles ±5, a few kinds ±3–4; via `creature()` for the rest) (players ±2; per-species rectangles for cattle, horses, pigs, sheep, goats, deer, sized after Nurgling's measurements; other animals ±3), turned with the animal. The bots' Pathfinder uses these for standing animals and players (moving ones still get predicted-path capsules). The bots' Pathfinder uses the same shapes. It is a gob overlay. Boxes over visible models let clicks through (`GobView.boxclickable`: the house box covered the door); only stand-ins for hidden non-house objects (trees to chop) take clicks.
- Performance (same page): hide ground clutter (`MapView.Terrain` drops its flavobjs layer, which also stops building it), no weather (`MapView.updweather` gets an empty list: no rain/snow, cloud shadows), terrain view distance 1-3 map cuts (`MapView.view`). The stock Video settings keep frame-rate limits, shadows, render scale, lighting and AA; the page links there.
- Hiding: `Gob` skips the model of objects in the ticked categories (houses, walls/fences/gates, trees, bushes, boulders; by resource folder) and `GobView.sweep` re-applies it twice a second. Objects without a collision shape are never hidden, nor are links to other places (`GobView.isdoor`: names with door, stairs, ladder, minehole, cellar, hatch, gate; e.g. the inside door `gfx/terobjs/arch/stonemansion-door`, upstairs, cellarstairs, polegate). A house's outside door is part of the house model (stone mansion: mesh part 16, the part id a door click sends): a hidden house keeps its numbered, currently shown mesh parts drawn straight under the gob (`Gob.KeepParts`, not an overlay, so the click goes out as a door click; owner wants doors visible and clickable with houses hidden).

**Bots** are in `src/haven/bot/`. See `BOT.md` for usage.
- `BotManager`: jobs, watchdog, scheduler, recorder; `:bot` console command. `log()` (chat) and `note()` (quiet progress steps, `BotContext.note`) both feed the bot menu's "Now:" line, its "Copy log" button (last 200 lines) and `~/.haven-bot/botlog.txt` (capped at 512 KB). Walker, Navigator, StoreBot, Stockpiles, Barrels and DepositBot note their steps.
- `BotWindow`: the bot menu. `AreaWindow`: the areas manager, laid out like Nurgling's: icon buttons and search on top; area list (folders, drag-to-folder, eye and delete per row) and roles list on the left; name/folder/color/crop and side-by-side Take and Put item panels (drop items, shown as icons) on the right.
- `BotContext`: the API scripts use.
- `Locator`: persistent locations as grid ID + offset, resolved through the minimap's `MapFile.gridinfo`.
- `Areas`: saved areas with roles (`crop:Carrot`, `seed:Carrot`, `trough`, `storage`), put/take item lists (entry `pattern`: containers only, or `pattern|pile`: containers first, then stockpiles allowed; bots ask `putmode`/`takemode`) and a folder, in `~/.haven-bot/areas.txt` (folders as `#folder` lines).
- `NavGraph` / `Recorder` / `Navigator`: the route graph, including doors and stairs. Portal edges save the exact clicked mesh/overlay.
- `Pathfinder` / `Walker` / `Hitboxes`: A* with stuck recovery, moving-animal avoidance and learned hitboxes.
- Scripts are in `src/haven/bot/scripts/`. `HarvestBot` plants the wrong way and is being replaced. `DepositBot` (`deposit`) empties the inventory into the areas set up for each item. Per area: fill its containers if it has any, then stockpile what is left of items allowed in stockpiles (`|pile`), else report what remains (owner's rule). Items with no area of their own, and items whose area is full or unreachable, go to the nearest area with the `overflow` role (containers), then the next nearest when full. Before overflow, items on the dump list (`DumpList`, `~/.haven-bot/dumplist.txt`, edited in `DumpWindow` from Options → Custom settings → Bots, built on the reusable `ItemList` widget) are dropped on the ground in the nearest area with the `dump` role ("Dumping zone"), where they despawn; with no dumping zone they stay in the inventory. A dump-list entry can carry a quality cut-off (`pattern|q10`, set in the Dump list window): copies below it are dumped and never stored, even if the item has an area; better copies are stored as usual; unknown quality is never dumped by a cut-off. It uses `StoreBot.deposit` for containers and `Stockpiles` (bulk Shift+Ctrl fill of one exact item, or quality one-by-one; new piles packed edge to edge by `Packing`, using the ghost's footprint and every object's footprint, never on plowed tiles) for piles.
- `Barrels`: barrels for bulk items (anything with an amount, e.g. seeds). **A barrel averages the quality of everything poured into it (owner), so quality work never uses barrels**: `deposit mode=quality` skips them, `fetch mode=quality` skips them and takes the best from containers first; future quality farming must keep seeds in containers like Nurgling's `*FarmerQ` bots. Pour in: Shift item-act with one stack held, then Shift+Ctrl for the rest of that kind; a barrel that refuses a kind (other contents or full) is skipped for it. Take: open it and click "Take" per item, or Shift+Ctrl right-click for all. `deposit` fills barrels before chests in each area and in overflow. `FetchBot` (`fetch item=NAME count=N`) takes an item from the nearest area that lists it under Take: barrels, then containers, then stockpiles (pile window `xfer2 -1` per item).
- Full from the outside (no walking/opening): `BotContext.marker(gob)` = the sprite-data number that also changes an object's look. **No guesses (owner)**: everything is learned by opening objects, in `FullLooks` (`~/.haven-bot/fulllooks.txt`). Owner's rule: a kind is **calibrated** only when the bot has seen a completely empty one and a completely full one, with different looks; only then is a look that was only ever seen full used to skip an object unopened. Full = pile window x/x, or container with no free squares (never inferred from items left over or a container that took nothing). Empty = container with no items; for piles (an empty pile disappears) a pile the bot just placed with only the held item. Any look seen with room is never a full look ("room wins"), so kinds whose look doesn't show fullness are never skipped. No per-start re-check (owner's design: run `calibrate` after a game update). Uncalibrated pile kinds are calibrated during deposit (place with the held item only, `Stockpiles.check(...placed=true)` = empty; Shift+Ctrl fill; open again, full only at x/x). The `calibrate` bot (`CalibrateBot`, reset=yes by default) opens every pile and container in every storage area (quick=yes: one per kind and look), e.g. after a game update, then runs the owner's cycles for kinds still not calibrated: an empty container is filled to the last square from the nearest "Filling material" area (role `filler`) and emptied back; one item from a full pile is put down as a one-item pile in the nearest "Stockpile calibration zone" (role `pilecal`, `Stockpiles.placeone`), then taken out and put back (`Stockpiles.takeone`/`putone`). `BotContext.pilefull`/`containerfull` (Nurgling's values) are no longer used for skipping. Chest/cupboard marker bits from Nurgling, for reference: `& 28 == 28` full, `& ~3 == 0` empty; pile 31 full.
- `Needs` (owner: characters can starve; never run out unattended): `BotContext.check()` calls `Needs.tick`, so every bot pauses at its next step to drink when stamina < threshold (pref `mc-drink-at`, default 50; `mc-drink-on`), skipping while holding an item or placing. Drinks are containers whose contents name (`ItemInfo.Contents` > `ItemInfo.Name`) has "milk" (owner prefers milk), then "water" if `mc-drink-water`; from the main inventory and anything under `Equipory` (belt contents, hands); right-click + "Drink", wait while stamina rises. The game's own Drink button (hotbelt) can't choose milk, so it isn't used. Next: eating for energy.
- `Scenarios` (`scenarios.txt`, shared) are named ordered lists of job lines, edited in `ScenarioWindow` (bot menu, Options → Custom settings → Bots) and run by `ScenarioBot` (`scenario id=N`) through `BotManager.runstep`, which every step now goes through (logging, watchdog timing, cleanup on failure). `BotManager.lastok`/`onjobend` report how a job ended (for auto-run). Part 1 of the owner's scheduler plan; next: auto-run launch mode (token login, character, scenario, exit), then a standalone Scheduler app (accounts with tokens the owner enters, characters, scenarios, schedules).

**Game facts:** `CROPS.md` has crop stages, harvest results and planting mechanics. Planting: right-click the seed item, which gives an area-select cursor, then `sel` a rectangle; 5 seeds per tile.

**Stockpiles** (from the owner): pick the item up onto the cursor, then right-click the ground to start a stockpile there, and left-click to place it. Hold Shift on that left-click to move all matching items from the inventory into the pile at once, until it is full (the fastest way). While the ghost is up, Ctrl+left-click walks without placing it. The client sends every click during placement as `place` (with the modifiers), not `click`; a plain `click` message is ignored then, so bots walk with `place` + Ctrl (`BotContext.clickmap`). Items stack (e.g. 3 intestines): a right-click on a pile puts in one item and leaves the rest of the stack on the cursor, so bots judge success by the pile window's count, not by an empty cursor. **Shift+Ctrl** does the same but only for that exact item; plain Shift also moves other kinds a shared pile accepts (e.g. entrails and intestines share a pile), so bots use Shift+Ctrl. Adding to an existing pile: hold the same item and right-click the pile (the player walks to it first); Shift+right-click moves all matching items in (Shift+Ctrl+right-click: only that exact item). Taking out: right-click the pile with an empty cursor to open its window, which has a Take button; Shift+right-click takes as many as fit into the main inventory. Never right-click plowed ground while holding a plantable item: that plants it instead. Every item fits in a container; only some items can be stockpiled, and an area says per item which to use (`Areas.putmode`).

How Nurgling does it (ideas only, no code taken), worth copying for exact counts and quality control:
- Make: hold the item, item-act on the ground to get the placement ghost (`map.placing`), use the ghost's hitbox to find a free spot inside the area, walk next to it, `map.wdgmsg("place", pos, 0, 1, 0)` (no Shift), wait for a `stockpile` gob there and its window.
- The pile window is the stock `ISBox`: label `count/capacity`, so free space = capacity - count. Messages: `xfer2` with -1 takes one, with +1 puts one; `drop` puts the held item; Shift+click sends `xfer`.
- Our bulk fill (owner's question): window closed, hold one item and Shift+Ctrl right-click the pile (`Stockpiles.quickfill`), judged by how many of that kind leave the inventory; only when every copy of the kind is to be stored (dump cut-offs). If nothing moves it falls back to the window way below. The early failures with right-clicking came from doing it with the window open and judging by the cursor.
- Fill: skip full piles, fill existing piles of the right kind in the area first, then make new ones. Do it through the open pile window (`xfer2 +1` per item, or hold and `drop` on the window), never by right-clicking the pile while its window is open; our `Stockpiles.fill` does this and only falls back to the right-click. Stackable items go one at a time by holding and `drop`, lowest quality first, so the best stay in the inventory.
- Take: open the window and take exactly the number needed with `xfer2 -1`.
- Pile objects differ by item: `gfx/terobjs/stockpile-soil`, `-board`, `-brick`, `-metal`, `-coal`, `-bone`, `-cloth`, `-onion`, `-pumpkin`, `-trash`, `-pipeleaves`, otherwise a name containing `stockpile`.
- Owner's decision: keep both methods. **Bulk** (quantity only, e.g. harvesting big fields for resources): the Shift+Ctrl shortcuts, fast, one exact item kind at a time. **Quality** (when quality matters): exact counts, lowest quality first into storage, best kept. Each job should say which it wants.

**Developer preview:** `-Dhaven.devhook=CLASS` calls `CLASS.install(UI)` at the login screen, to preview UI pieces without a server.

## Verified in game by the owner
- Going to a saved place.
- Recording and replaying routes through house doors.
- The steel HUD, movable/resizable modules (chat, map buttons on the minimap, vertical bars, extra hotbars), numeric meters and speed buttons.
- The areas window, and `deposit` emptying the inventory into stockpiles (Entrails and Intestines areas): filling a partly full pile through its window, and placing new piles packed beside it, walking with the ghost up (`place`+Ctrl) and around piles.

Not yet verified in game: `deposit` into containers and quality mode, any farming.

## Next steps (in the owner's order)
1. Owner checks the new HUD in game: real minimap, menu grid, meters, buffs, calendar, hotbar and combat in their frames; minimap resize; button tooltips and hotkeys.
2. Possibly: restyle fonts and text colors for labels and chat.
3. Bot menu redesign à la Nurgling: categories with icon buttons, a running-bot gear with a stop button, drag bots onto the belt.
4. Areas: the window (folders, role picker, put/take tags filled by dropping items) is done but not yet verified in game. Still to do: area names drawn on the ground.
5. Per-crop farming bots: one shared engine plus a profile per crop from `CROPS.md`, using the area roles. Harvest by stage, clear weeds, collect byproducts to put-areas, plant via iact+sel with the best-quality seeds.

## Conventions
- Keep stock behavior intact when the theme is off; add themed branches instead of replacing code.
- Build after every change (`ant`). Test pure logic offline where possible.
- Commit to `bot` and push. Commit messages explain why.
