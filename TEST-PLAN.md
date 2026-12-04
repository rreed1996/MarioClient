# MarioClient test plan (flax, bulk and quality)

One crop, flax, tests nearly everything: bulk farming, quality farming, seed
storage (sorted barrels, excess quality seeds), the ground item (fibres),
swill, the Scheduler with run videos, Discord, the shared setup and the new
screens. Go in order: each part sets up the next.

When a step goes wrong, don't stop to fix it: note it, and tell me
"review the runs" (I read the logs, frames and screenshots on the PC) or
paste **Copy log** from the bot menu.

---

## Part 1: Update and connect (at the PC, ~15 min)

1. Close the game and the Scheduler (tray icon > Quit the Scheduler).
2. Double-click **Update.bat**. When the game opens, close it again.
3. Double-click **Scheduler.bat**.
4. **Discord** tab: paste the bot token, tick **On**, **Save and connect**.
   - [ ] "Connection: connected as ..." appears.
   - [ ] Your server gets a **Haven** category with #scheduler-notifications,
     #commands, #information, #run-videos, and a hello in #commands.
   - [ ] **Send test messages**: one in each channel.
5. In #commands: `!help`, `!version`, `!status`.
   - [ ] Each answers. Typing `/login` shows the private form (cancel it).
6. Start the game. Options > Custom settings > **Shared setup...**: paste the
   Supabase URL and secret key, profile `Desktop`, **Connect and sync now**.
   - [ ] "Synced". Supabase > Table Editor > `kv` has rows.
7. Scheduler > **Accounts**: Add... > "Use a login saved in the client" >
   pick your login; **Find characters** (or type your flax character's name).

## Part 2: Areas for flax (in game, ~20 min)

Make these areas (bot bar > Tools > Areas). Names are suggestions; keep them
for the commands below.

| Area | What's in it | Role | Put | Take |
|---|---|---|---|---|
| **Flax bulk** | a plowed field, any size | Field, crop Flax | | |
| **Flax Q** | a few plowed tiles (quality field) | Field, crop Flax | | |
| **Flax barrels** | 3-5 barrels, 2 empty | Bulk seed sorting | Flax seeds | Flax seeds |
| **Flax Q seeds** | 1 chest with a few piles of flax seeds | Quality seeds | (optional: Flax seeds) | (optional: Flax seeds) |
| **Flax bulk chest** (optional) | a chest with some flax seeds | Normal bulk seeds/produce | Flax seeds | Flax seeds |
| **Flax excess** | 1 empty chest | Excess quality seeds | Flax seeds | Flax seeds |
| **Fibres** | chests and/or free ground | Storage | Flax fibres (Options: stockpiles allowed) | |
| **Dump** | free ground | Dumping zone | | |

Put some flax seeds in the barrels to start. Replanting takes the best
seeds from the barrels and the bulk chest together; areas with neither
bulk role are never used for replanting. If you have a Swill area
(trough and cisterns), keep it; part 6 uses it.

- [ ] Scheduler > **Areas** tab shows them all; change Flax barrels' colour
  there and Save: the game's Areas window shows the new colour within seconds.

## Part 3: Look around (in game, ~5 min)

1. Open each chest and barrel once, hover over some food, wear your belt.
2. Wait a minute.
   - [ ] Scheduler > **Items**: flax seeds and fibres with pictures, quality
     range, counts and where ("Flax barrels ...", "on NAME ...").
   - [ ] Scheduler > **Characters**: your character card (portrait,
     meters, attributes, equipment in its slots, inventory, belt).
   - [ ] Bot bar > Tools > **Cookbook**: the food you hovered, with its FEPs.
     If a recipe says "(no ingredients listed)" but the food has
     ingredients, tell me.
   - [ ] Discord: `!char NAME` posts the card, `!item flax` the counts,
     `!area Flax barrels` its settings.

## Part 4: Bulk farming by hand (in game, ~15 min)

Wait until some of **Flax bulk** is ripe (or test on an empty field: it then
only plants).

1. Bot bar > Farming > right-click **Farm a field**: area Flax bulk, Run.
   - [ ] It harvests the ripe flax.
   - [ ] It stores the harvested seeds before replanting ("Storing the
     harvested seeds, to replant with the best in storage").
   - [ ] Into the barrels by quality: the log lists every barrel
     ("Seed sorting: N barrel(s): ...") and each pour. Check one barrel's
     quality before and after in its window.
   - [ ] Replanting takes the best seeds of all bulk storage first ("the
     best seed-flax in bulk storage: q... in ..."), reading each area once
     and reusing that for an hour ("Using the reading of ... from N min ago").
   - [ ] Run it again within the hour: no barrels or chests are opened just
     to read them.
   - [ ] The fibres are picked up and stored in **Fibres** (chests, then
     piles).
   - [ ] #information gets "Farm Flax bulk: harvested N Flax; seed-flax q..."
2. Copy log, or tell me, if anything looked wrong.

## Part 5: Quality farming by hand (in game, ~10 min)

Needs at least one ripe tile or one empty tile in **Flax Q**.

1. Bot bar > Farming > right-click **Farm for quality**: Quality field
   Flax Q, Quality seeds Flax Q seeds (or leave it empty: it finds the
   Quality seeds area), rest of the harvest: store. Run.
   - [ ] Ripe tiles harvested; each harvest's seeds go into the chest in a
     square of their own (never on top of other seeds).
   - [ ] One empty tile planted from the best pile of 5+ ("planting from
     ...").
   - [ ] #information: "Quality farm Flax Q: harvested ..." and "planting
     from ...; best Flax in storage q...".

## Part 6: Excess seeds and swill (in game, ~10 min)

The swill bot needs your **Swill** area (trough and cisterns) and something
on the **Swill list** (Options > Custom settings > Swill list): add Flax
seeds there, with no minimum quality.

1. Fill the **Flax Q seeds** chest more than half full of flax seed piles.
2. Bot bar > Farming > right-click **Surplus to swill**: quality areas: empty
   (it uses every Quality seeds area), or
   Flax Q seeds. Run.
   - [ ] The lowest piles above half full go to **Flax excess**, not to
     swill ("N seed-flax to the excess area Flax excess").
   - [ ] #information gets the cisterns' total at the end.
3. Run **Farm a field** on Flax bulk again.
   - [ ] It takes the excess first ("N excess quality seed-flax taken"),
     then the best of the barrels and the bulk chest.
4. Set a keep amount on Flax seeds in **Flax barrels** (Scheduler > Areas >
   Flax barrels > select Flax seeds > Options... > Keep, e.g. 100; Save),
   then run Surplus to swill again.
   - [ ] It counts every barrel, keeps 100, and takes the rest from the
     lowest-quality barrel first ("taking from the lowest barrel first").

## Part 7: The Scheduler, unattended (set up ~10 min, then wait)

1. Scheduler > **Schedules** > Add...:
   - Farm for quality, Flax Q / Flax Q seeds / store, **every 3** hours,
     Record runs on.
   - Farm a field, Flax bulk, **daily** at a time 30 min from now, Record
     runs on.
2. Select the quality schedule, **Run now**, and watch once.
   - [ ] It logs in, farms, logs out.
   - [ ] #scheduler-notifications: "Started #N", then "OK #N ..., 3 min 12 s"
     with a screenshot.
   - [ ] #run-videos: the video, with a thread under it. Reply in the
     thread, e.g. "0:40 it walked past the chest".
   - [ ] Scheduler > History: the run; double-click shows the log.
3. Leave it running. Later, from your phone:
   - [ ] `!runs`, `!log`, `!shot` (during a run), `!schedules`.
   - [ ] `!edit N limit=45`, `!pause N`, `!resume N`.
   - [ ] The daily summary arrives (Discord tab: set a time).

## Part 8: Updating from away (from your phone)

1. When I've pushed a change: `!update` in #commands.
   - [ ] "Updated ...", "Restarting the Scheduler...", then "Scheduler
     restarted after !update".
2. `!run N` and watch the result arrive.

## Part 9: Second computer (when you're at the laptop)

1. Update the laptop's client, Shared setup with profile `Laptop`, restart
   the game.
   - [ ] Your areas, routes, bot bar, lists, scenarios and cookbook are
     there; window places are the laptop's own.
2. Change an area on the laptop.
   - [ ] The desktop's next scheduled run uses it.

## Part 10: Recordings I still need (whenever convenient)

Bot bar > Tools > **Record my actions**, do the thing, click it again, paste
Copy log:

- [ ] Picking up items from the ground that stack (e.g. slices, leaves).
- [ ] Shift+Ctrl on a stack; taking one item out of a stack; putting one
  item onto a stack; dropping onto a full stack.
- [ ] Clicking a full mound bed; later, refilling a low one with mulch.

---

**Afterwards:** tell me "review the runs". I'll go through the run logs,
frames, your thread comments and this checklist's results, and fix what
needs fixing.
