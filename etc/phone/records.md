# The phone app and the shared records

The phone app reads and changes the shared setup's records itself, through two database functions
(`etc/sync/setup.sql`), with its pairing token like the `remote_` functions. No computer has to be on.
Starting runs, pictures and updates still go through a computer.

## Reading: sync_pull(p_token, p_since)

Returns `{rev, more, rows, format}`. Each row is `{file, key, value, rev, at, by}`; a null value means
the record was deleted. Start with `p_since` 0, keep `rev` and pass it next time, and ask again at once
while `more` is true. Ask about every 20 seconds while the app is open. Keep the records on the phone
between launches (some, like icons, are large). If `format` is above 1 the app is older than the shared
setup: it stops writing and says so.

## Writing: sync_push(p_token, p_rows)

Rows of `{file, key, value, seen}`, at most 500 a call. A null value deletes. `seen` is the `rev` the app
last had for that record, 0 if none. Returns `{rev}`. After a push, pull again and show what the
database has.

A record is one or more whole lines of the file, joined with a line feed, and its key is what
`Sync.key` in `src/haven/bot/Sync.java` gives for its first line. To take one line out of a record of
several, push the record with the lines that stay; push null when none stays.
The app never works a key out: it changes records it pulled, under the key they came with.

## Learned things

The kinds below are made from the records alone. `fixtures/learned-fixture.json` holds records, the
entries each kind must show for them (in order), and for a number of deletions the exact records to
push (compare without regard to order; a push carries `seen` as well). `fixtures/learned-facts.json`
holds what comes with the client: `treebuiltin` (lines of treekinds.txt that can't be deleted), `crops`
(plant to title) and `names` (items shown by another name).

Entries are sorted by name without regard to case, then by detail. An entry's key names it within its
kind. `short(x)` is the text after the last `/`. `tiles(u)` is u / 11 rounded to 2 decimals, written
without a decimal part when whole and with 2 decimals otherwise. `item(res)` gives the name from
`names`, else the `name` in the JSON after the tab of the items.txt record with that key, else
`short(res)`; its icon is res, or empty when res is in `names`. Fields are split at tabs unless said.
A line that doesn't fit its kind is left out and left alone.

| id | title | file | a line becomes |
|---|---|---|---|
| items | Items | items.txt | key res; item(res); detail res. Deleting also deletes the icons.txt record with that key, if there is one |
| tools | Tools | toollib.txt | key the line; name field 1; detail "Two hands" if field 3 is 2, else "One hand"; icon field 2 |
| trees | Trees and bushes | treekinds.txt | lines starting `kind:`; k is field 1 after the prefix; key the line; name kindname(k); detail k |
| seeds | Seeds for pots | treekinds.txt | lines starting `seed:`; k splits at its first `:` into tree and res; key the line; item(res); detail "Grows " + tree |
| pots | Trees from pots | treekinds.txt | lines starting `tree:`; key the line; name k + " pot"; detail "Grows into " + field 2 |
| picks | Picking seeds | treekinds.txt | lines starting `pick:`; key the line; name kindname(k); detail field 2 |
| crops | Crop items | cropitems.txt | p is field 1 without a trailing `#seed`; key the line; item(field 2); detail the crops title of short(p), else short(p), then ", seeds" if field 1 ends in `#seed` |
| groups | Item groups | recipegroups.txt | fields: res, name, members split at commas. One entry for each member: key res + tab + member; item(member); detail "In Any " + name. Deleting pushes the line without that member (three fields always) |
| materials | Construction materials | buildgroups.txt | fields: res, name, list of item=number split at commas. Key res; name field 2; detail "Nothing chosen", "1 item chosen" or "N items chosen" |
| looks | Full and empty looks | fulllooks.txt | field 1 is full, part, empty or room ("Full", "Partly full", "Empty", "Has room"); key fields 1 to 3 joined with tabs; name short(field 2); detail state + ", look " + field 3, then ", seen " + field 4 + "x" if there is a field 4 |
| piles | Stockpile kinds | fulllooks.txt | field 1 is pile; key the line; item(field 2); detail short(field 3) |
| caps | Sizes of storage | fulllooks.txt | field 1 is cap: name short(field 2), detail "Holds " + field 3. Field 1 is grid: name short(field 2), detail field 3 + " squares". Key the line |
| footprints | Measured objects | footprints.txt | split at spaces. Fewer than 5 parts: name "The character", detail "Half width " + tiles(part 2) + " tiles". Else name short(part 1), detail tiles(abs(part 4 - part 2)) + " x " + tiles(abs(part 5 - part 3)) + " tiles". Key the line |
| hitboxes | Objects bumped into | hitboxes.txt | split at the last space; name short(the first part); detail tiles(the number) + " tiles from its middle". Key the line |
| windows | Window titles | gamefacts.txt | lines `win.of.NAME = TITLE` (NAME of a to z, 0 to 9, `_`, `-`); key `win.of.NAME`; name NAME; detail TITLE |
| recipes | Food recipes | cookbook.txt | field 1 is the key, the rest JSON; name its `name`; detail the keys of its `ings` in order, joined with ", "; icon its `res` |

kindname(k) is k without a trailing "tree" when k is longer than 4 letters. The treekinds.txt entries
whose line is in `treebuiltin` are fixed. Descriptions of the kinds are in the fixture.

The kinds Buildings, Where logs land, Travel costs and Animal products are kept on one computer only,
so they still come from that computer's Scheduler (`learnedlist`, `forgetlearned`).
