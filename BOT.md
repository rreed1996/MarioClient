# MarioClient

## Installing and launching
1. Install the **Java 21 JDK** (https://adoptium.net; tick "Add to PATH" and "Set JAVA_HOME") and **Git** (https://git-scm.com).
2. Get the client once:

       git clone https://github.com/rreed1996/MarioClient.git

3. From then on, double-click **`Update.bat`** in the `MarioClient` folder (Linux/macOS: run `./update.sh`). Each time, it:
   - downloads the latest code,
   - rebuilds the client,
   - launches the game.

   Apache Ant is downloaded automatically into `tools\` if you don't have it. If the update or build fails, the updater launches your previous build instead.

# Bot framework

Bot code lives in `src/haven/bot/`. Scripts are in `src/haven/bot/scripts/`.

## Opening the menu
- Click the **Bots** button under your character portrait, or
- press **Ctrl+Shift+B**, or
- type `:bot` in the console.

## First-time setup for a base
1. **Turn on route recording** (menu → "Record routes"). Then walk your usual paths: between fields, storage, houses, cellars and mine levels.
   - Waypoints are dropped every few tiles. Paths that cross get joined into one network.
   - Going through a door, stairs, ladder or mine hole is recorded as a portal. The recorder uses the object you clicked and any right-click menu option you picked.
2. **Save places:** type a name and press "Save place" (e.g. `home`, `cellar`).
3. **Mark zones:** type a name (no spaces) and press "Mark zone", then drag a rectangle on the map (e.g. `field`, `storage`).

Places and zones are tied to permanent map-grid IDs through the minimap's saved data. That means they still work after relogging and when they're far outside render range. **The minimap must be enabled.**

## Jobs
A job is one or more bot steps separated by `;`:

    harvest field=field storage=storage ; sortq item=seed- keep=1

| Bot | Arguments |
|---|---|
| `goto` | `to=NAME` (place or zone) |
| `harvest` | `field=ZONE storage=ZONE crop=NAME replant=yes/no seed=NAME` |
| `store` | `storage=ZONE items=a,b keep=x,y containers=chest,crate` |
| `sortq` | `item=NAME keep=N storage=ZONE`: keep the N best, store the rest |

Add `continue` to a step to keep going to the next step if it fails.

## Scheduling
In the menu's Schedule box, or with `:bot sched ...`:

    every 60 harvest field=field storage=storage
    daily 06:30 harvest ; store

- Schedules are saved and survive restarts.
- A job that comes due while another is running waits for it to finish.
- Each step is limited to 90 minutes, and is stopped if it does nothing for 5 minutes. Both limits are in `BotManager.steplimit` and `BotManager.stalllimit`.
- The client must stay logged in. There is no auto-relogin.

## Pathfinding
- **Obstacle data:** A* over the loaded map, using object hitboxes from the `obst` resource layer. Blocked tiles are listed in `Pathfinder.blocktiles`.
- **Stuck recovery:** marks the spot blocked, sidesteps and replans. After repeated failures it tries a narrower clearance. It gives up after a hard limit rather than stalling.
- **Learned hitboxes:** objects without hitbox data that the walker gets stuck on get a learned hitbox, saved in `~/.haven-bot/hitboxes.txt`.
- **Moving animals and players:** their server-sent movement is projected about 1.5 s ahead and treated as an obstacle. The path ahead is re-checked several times a second. If something keeps crossing it, the walker waits briefly.

## Files
Everything is under `~/.haven-bot/`:
- `nav-CHR.txt`: routes and places
- `zones-CHR.txt`: zones
- `schedule-CHR.txt`: schedules
- `hitboxes.txt`: learned hitboxes

## Writing a bot
1. Extend `haven.bot.Bot`.
2. Use `BotContext` for:
   - movement: `go`, `zone`, `approach`, `interact`
   - waiting: `waitidle`
   - inventory: `items`, `take`, `transfer`, `freeslot`
   - item quality: `q`
3. Register the bot in `BotManager.registry`, and optionally add a template in `BotWindow.templates`.
