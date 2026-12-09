package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;
import java.util.function.*;

/* Field work shared by the farming bots. */
public class Farming {
    /* What one Harvest did. */
    public static class Harvested {
	/* Harvest was chosen from the plant's menu. */
	public boolean started;
	/* The plant is gone. */
	public boolean gone;
	/* Items the inventory holds more of than before. */
	public List<String> gained = new ArrayList<>();
    }

    /*
     * Walks to plant p and harvests it.
     * stop null: one plant. The plant gets 15 s to go, then the character
     * is given time to stand still.
     * stop given: the game carries on to neighbouring ripe plants by itself
     * and is left to, until the character stands idle or stop says the
     * inventory is short of room. A Harvest the game ignored (the character
     * idle for 2 s with the plant still there) ends the wait early.
     */
    public static Harvested harvest(BotContext ctx, Gob p, BooleanSupplier stop) {
	return(harvest(ctx, p, stop, false));
    }

    /* side: first stand on a tile beside the plant's tile, in its row or column (sidetile). */
    public static Harvested harvest(BotContext ctx, Gob p, BooleanSupplier stop, boolean side) {
    	try(Timing.Span t = Timing.begin("harvesting")) {
    	    return(harvest0(ctx, p, stop, side));
    	}
    }

    private static Harvested harvest0(BotContext ctx, Gob p, BooleanSupplier stop, boolean side) {
	Harvested ret = new Harvested();
	Map<String, Integer> before = Inv.unitsbyname(ctx);
	if(side)
	    sidetile(ctx, p);
	if(!ctx.approach(p, 1.5 * MCache.tilesz.x))
	    return(ret);
	ctx.rclick(p);
	if(!ctx.choose(GameFacts.s("menu.harvest"), 2500))
	    return(ret);
	ret.started = true;
	long id = p.id;
	if(stop == null) {
	    ctx.waitfor(() -> ctx.gobs(g -> g.id == id).isEmpty(), 15000);
	    ctx.sleep(300);
	    ctx.waitquiet(500, 15000);
	} else {
	    long t0 = System.currentTimeMillis(), idle = t0;
	    while(System.currentTimeMillis() - t0 < 15000) {
		if(ctx.gobs(g -> g.id == id).isEmpty())
		    break;
		ctx.sleep(150);
		long now = System.currentTimeMillis();
		if(ctx.busy())
		    idle = now;
		else if((now - idle >= 2000) && (now - t0 >= 2000))
		    break;
	    }
	    long since = System.currentTimeMillis(), end = since + (10 * 60 * 1000);
	    while(System.currentTimeMillis() < end) {
		ctx.sleep(200);
		if(stop.getAsBoolean()) {
		    if(ctx.busy())
			ctx.stopaction();
		    break;
		}
		if(ctx.busy())
		    since = System.currentTimeMillis();
		else if(System.currentTimeMillis() - since >= 500)
		    break;
	    }
	}
	ret.gone = ctx.gobs(g -> g.id == id).isEmpty();
	for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
	    if(e.getValue() > before.getOrDefault(e.getKey(), 0))
		ret.gained.add(e.getKey());
	}
	return(ret);
    }

    /* Tries per side tile, and how close to its center counts as there. */
    public static final int SIDETRIES = 5;
    public static final double SIDENEAR = MCache.tilesz.x / 4;

    /*
     * Walks to the center of the nearest of the 4 tiles beside p's tile (not the diagonal ones).
     * A tile with no path: the next nearest. False if none worked; the caller then approaches as usual.
     */
    public static boolean sidetile(BotContext ctx, Gob p) {
    	try(Timing.Span t = Timing.begin("walking to a side tile")) {
	    Coord pt = BotContext.tileof(p.rc);
	    List<Coord2d> sides = new ArrayList<>();
	    for(Coord d : Coord.uecw)
		sides.add(BotContext.tilecenter(pt.add(d)));
	    Coord2d me0 = ctx.mypos();
	    if(me0 == null)
		return(false);
	    sides.sort(Comparator.comparingDouble(me0::dist));
	    tiles: for(Coord2d c : sides) {
		if(!haspath(ctx, c))
		    continue;
		for(int i = 0; i < SIDETRIES; i++) {
		    ctx.check();
		    boolean ok = ctx.walk(c, SIDENEAR);
		    /* Judge the spot only once the character has come to rest. */
		    ctx.waitfor(() -> !ctx.moving(), 5000);
		    ctx.sleep(150);
		    Coord2d me = ctx.mypos();
		    if((me != null) && (me.dist(c) <= SIDENEAR))
			return(true);
		    if(!ok && !haspath(ctx, c))
			continue tiles;
		}
		ctx.note("Side tile at %s not reached in %d tries; approaching the plant as usual", c, SIDETRIES);
		return(false);
	    }
	    ctx.note("No side tile of the plant at %s can be reached; approaching it as usual", p.rc);
	    return(false);
	}
    }

    private static boolean haspath(BotContext ctx, Coord2d c) {
	Coord2d me = ctx.mypos();
	if(me == null)
	    return(false);
	try {
	    Pathfinder.Result r = ctx.pf.find(me, c, SIDENEAR, Collections.emptySet(), ctx.pf.clearance);
	    return((r != null) && !r.partial);
	} catch(Loading l) {
	    return(false);
	}
    }

    /*
     * Picks up the items the harvest dropped on the ground in the field
     * (straw, fibres...; valuable, hours before they despawn) and
     * stores them, in trips at 5 free squares like the harvest.
     */
    public static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop) throws Exception {
	collect(ctx, area, crop, false);
    }

    public static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepseeds) throws Exception {
	collect(ctx, area, crop, keepseeds, g -> ground(g, crop), 0, true);
    }

    /* Ground names of the extras dropped this run (see dropextras). */
    public static final Set<String> dropped = new LinkedHashSet<>();

    public static Set<Long> groundnear(BotContext ctx) {
	Set<Long> ret = new HashSet<>();
	Coord2d me = ctx.mypos();
	for(Gob g : ctx.gobs(g -> {String r = BotContext.resname(g); return((r != null) && r.contains("/items/"));})) {
	    if((me != null) && (g.rc.dist(me) <= 4 * MCache.tilesz.x))
		ret.add(g.id);
	}
	return(ret);
    }

    /*
     * Drops the carried extras (what a harvest or opening gave that isn't
     * replanted) and notes what they are called on the ground, so they can
     * be picked up at the end. Returns how many were dropped.
     */
    public static int dropextras(BotContext ctx, Set<String> names) {
	if(names.isEmpty() || (Inv.units(ctx, names) == 0))
	    return(0);
	Set<Long> was = groundnear(ctx);
	int n = dropall(ctx, names);
	if(n == 0)
	    return(0);
	ctx.waitfor(() -> !was.containsAll(groundnear(ctx)), 2000);
	ctx.sleep(200);
	Set<Long> now = groundnear(ctx);
	now.removeAll(was);
	for(Gob g : ctx.gobs(g -> now.contains(g.id))) {
	    String r = BotContext.resname(g);
	    if((r != null) && dropped.add(r))
		ctx.note("Extras on the ground: %s", Inv.shortname(r));
	}
	return(n);
    }

    /* Picks up the extras dropped this run, which stack as they come in, and stores them. */
    public static void pickextras(BotContext ctx, Areas.Area area, Crops.Crop crop) throws Exception {
	if(dropped.isEmpty())
	    return;
	ctx.note("Picking up the extras dropped during the run (%s)", String.join(", ", Inv.shortnames(dropped)));
	collect(ctx, area, crop, false, g -> dropped.contains(BotContext.resname(g)), 2, false);
    }

    /*
     * Drops every carried item named in names on the ground where the
     * character stands. Returns how many.
     */
    public static int dropall(BotContext ctx, Set<String> names) {
	int n = 0;
	if(names.isEmpty())
	    return(0);
	for(WItem w : ctx.items(ctx.maininv())) {
	    if(names.contains(BotContext.itemname(w))) {
		ctx.drop(w);
		ctx.sleep(150);
		n++;
	    }
	}
	if(n > 0)
	    ctx.note("Dropped %d item(s) that aren't replanted", n);
	return(n);
    }

    /* What opening gave that isn't seeds (leaves, slices). */
    public static Set<String> notseeds(Set<String> got) {
	Set<String> ret = new LinkedHashSet<>();
	for(String nm : got) {
	    if(!nm.contains("seed"))
		ret.add(nm);
	}
	return(ret);
    }

    /*
     * Picks up the ground items matching what, in the area widened by
     * margin tiles, and stores them in trips. open: items that must be
     * opened for seeds are opened as they come in, and what that gives
     * besides seeds is dropped at once. keepseeds: seeds stay for replanting.
     */
    public static void collect(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepseeds, Predicate<Gob> what, int margin, boolean open) throws Exception {
    	try(Timing.Span t = Timing.begin("picking up from the ground")) {
    	    collect0(ctx, area, crop, keepseeds, what, margin, open);
    	}
    }

    private static void collect0(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepseeds, Predicate<Gob> what, int margin, boolean open) throws Exception {
	Set<String> names = new LinkedHashSet<>(), picked = new LinkedHashSet<>(), noproc = new HashSet<>();
	Set<Long> skip = new HashSet<>();
	int n = 0;
	for(int i = 0; i < 5000; i++) {
	    ctx.check();
	    Area t = ctx.arrive(area);
	    if(margin > 0)
		t = t.margin(margin);
	    List<Gob> items = ctx.gobs(BotContext.inarea(t).and(g -> !skip.contains(g.id) && what.test(g)));
	    if(items.isEmpty())
		break;
	    Gob g = ctx.nearest(items);
	    ctx.note("Picking up %s from the field with Shift+right-click (%d left)", Inv.shortname(BotContext.resname(g)), items.size());
	    if(!ctx.approach(g, 1.0 * MCache.tilesz.x)) {
		skip.add(g.id);
		continue;
	    }
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    Set<Long> was = new HashSet<>();
	    for(Gob x : items)
		was.add(x.id);
	    int free0 = ctx.freeslots(ctx.maininv());
	    int got = shiftpick(ctx, g, t, was);
	    if((got == 0) && !ctx.holding()) {
		/* Nothing picked up: no room left (the game stops picking up when
		 * the inventory is full), else this one can't be had. */
		if(ctx.freeslots(ctx.maininv()) == 0) {
		    ctx.note("The inventory is full: storing first");
		    store(ctx, names);
		    if(ctx.freeslots(ctx.maininv()) <= free0) {
			ctx.log("Farm: storing made no room; leaving the rest on the ground");
			break;
		    }
		} else {
		    skip.add(g.id);
		}
		continue;
	    }
	    /* No checking for room first. An item that doesn't fit lands
	     * on the cursor: drop it back on the ground, empty the inventory,
	     * and come back for it. */
	    if(ctx.holding()) {
		ctx.dropheld();
		ctx.waitfor(() -> !ctx.holding(), 3000);
		n += got;
		for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
		    if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
			names.add(e.getKey());
			picked.add(e.getKey());
		    }
		}
		int free = ctx.freeslots(ctx.maininv());
		/* Open what did fit first: its extras are dropped, which may make the room. */
		if(open && (crop.proc != null)) {
		    Set<String> out = process(ctx, crop, picked, noproc);
		    names.addAll(out);
		    dropextras(ctx, notseeds(out));
		    if(ctx.freeslots(ctx.maininv()) > free) {
			ctx.note("No room for %s: dropped it again, opened what was picked up", Inv.shortname(BotContext.resname(g)));
			continue;
		    }
		}
		ctx.note("No room for %s: dropped it again, storing first", Inv.shortname(BotContext.resname(g)));
		/* Every storage trip takes the seeds too, so there is room
		 * for the big items (pumpkins, melons); replanting fetches seeds
		 * back from storage as needed. */
		store(ctx, names);
		if(ctx.freeslots(ctx.maininv()) <= free) {
		    ctx.log("Farm: storing made no room; leaving the rest on the ground");
		    break;
		}
		continue;
	    }
	    n += got;
	    for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    names.add(e.getKey());
		    picked.add(e.getKey());
		}
	    }
	    if(open && (crop.proc != null)) {
		Set<String> out = process(ctx, crop, picked, noproc);
		names.addAll(out);
		dropextras(ctx, notseeds(out));
	    }
	}
	if(n > 0)
	    ctx.log("Farm: picked up %d item(s) from the field (%s)", n, String.join(", ", Inv.shortnames(names)));
	if(open && (crop.proc != null)) {
	    Set<String> out = process(ctx, crop, picked, noproc);
	    names.addAll(out);
	    dropextras(ctx, notseeds(out));
	}
	storepicked(ctx, names, keepseeds);
    }

    /*
     * Shift+right-click on g picks up nearby items of its kind. It may stop short or lead out of
     * the field t, so the character is stopped there. Returns how many of was are gone.
     */
    private static int shiftpick(BotContext ctx, Gob g, Area t, Set<Long> was) {
	ctx.clickgob(g, 3, UI.MOD_SHIFT);
	Area near = t.margin(1);
	boolean left = false;
	long since = System.currentTimeMillis(), end = since + (10 * 60 * 1000);
	ctx.waitfor(ctx::busy, 2000);
	while(System.currentTimeMillis() < end) {
	    ctx.sleep(200);
	    if(ctx.holding())
		break;
	    Coord2d me = ctx.mypos();
	    if((me != null) && !near.contains(BotContext.tileof(me))) {
		ctx.stopaction();
		left = true;
		break;
	    }
	    if(ctx.busy())
		since = System.currentTimeMillis();
	    else if(System.currentTimeMillis() - since >= 700)
		break;
	}
	if(left)
	    ctx.note("Left the field while picking up; going back to look for what is left");
	ctx.sleep(200);
	int got = 0;
	for(long id : was) {
	    if(ctx.gobs(x -> x.id == id).isEmpty())
		got++;
	}
	return(got);
    }

    /*
     * Bulk lettuce, watermelon, pumpkin, in trips: pick up as many heads as fit, open them all,
     * store the seeds and then the rest, and come back until none lie in the field.
     * keepextras false: what opening gives besides seeds is dropped right after each opening.
     */
    public static void opentrips(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepextras) throws Exception {
	try(Timing.Span t = Timing.begin("picking up from the ground")) {
	    opentrips0(ctx, area, crop, keepextras);
	}
    }

    private static void opentrips0(BotContext ctx, Areas.Area area, Crops.Crop crop, boolean keepextras) throws Exception {
	Set<String> picked = new LinkedHashSet<>(), noproc = new HashSet<>();
	Set<Long> skip = new HashSet<>();
	boolean full = false;
	int n = 0, trips = 0;
	for(int i = 0; i < 5000; i++) {
	    ctx.check();
	    Area t = ctx.arrive(area);
	    List<Gob> items = ctx.gobs(BotContext.inarea(t).and(g -> !skip.contains(g.id) && ground(g, crop)));
	    if(full || items.isEmpty()) {
		int free = ctx.freeslots(ctx.maininv());
		boolean any = !picked.isEmpty() && (Inv.units(ctx, picked) > 0);
		if(any) {
		    trips++;
		    if(!opentrip(ctx, crop, picked, noproc, keepextras))
			break;
		}
		if(items.isEmpty())
		    break;
		if(ctx.freeslots(ctx.maininv()) <= free) {
		    ctx.log("Farm: storing made no room; leaving the rest on the ground");
		    break;
		}
		full = false;
		picked.clear();
		continue;
	    }
	    Gob g = ctx.nearest(items);
	    ctx.note("Picking up %s from the field with Shift+right-click (%d left)", Inv.shortname(BotContext.resname(g)), items.size());
	    if(!ctx.approach(g, 1.0 * MCache.tilesz.x)) {
		skip.add(g.id);
		continue;
	    }
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    Set<Long> was = new HashSet<>();
	    for(Gob x : items)
		was.add(x.id);
	    int got = shiftpick(ctx, g, t, was);
	    n += got;
	    for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0))
		    picked.add(e.getKey());
	    }
	    /* One that doesn't fit lands on the cursor: the bag is full for this trip. */
	    if(ctx.holding()) {
		ctx.dropheld();
		ctx.waitfor(() -> !ctx.holding(), 3000);
		full = true;
	    } else if(got == 0) {
		if(ctx.freeslots(ctx.maininv()) == 0)
		    full = true;
		else
		    skip.add(g.id);
	    }
	}
	if(n > 0)
	    ctx.log("Farm: picked up and opened %d %s in %d trip(s)", n, Inv.shortname(crop.procgob), trips);
    }

    /* One trip's load: open it all, store the seeds, then the rest. False if some could not be opened. */
    private static boolean opentrip(BotContext ctx, Crops.Crop crop, Set<String> picked, Set<String> noproc, boolean keepextras) throws Exception {
	Set<String> out = process(ctx, crop, picked, noproc);
	Set<String> extras = notseeds(out);
	if(!keepextras)
	    dropextras(ctx, extras);
	Set<String> seeds = new LinkedHashSet<>(out);
	seeds.removeAll(extras);
	/* Seeds picked up loose (lettuce) are stored with the rest. */
	for(String nm : picked) {
	    if(nm.contains("seed"))
		seeds.add(nm);
	}
	/* Never store a head unopened: drop it back and stop picking up. */
	Set<String> unopened = new LinkedHashSet<>();
	for(String nm : picked) {
	    if(noproc.contains(nm) && !nm.contains("seed"))
		unopened.add(nm);
	}
	if(!unopened.isEmpty() && (Inv.units(ctx, unopened) > 0)) {
	    dropall(ctx, unopened);
	    ctx.log("Farm: couldn't %s %s; dropped it in the field and stopped picking up", crop.proc, String.join(", ", Inv.shortnames(unopened)));
	}
	ctx.note("Storing the seeds, then the rest");
	if(Inv.units(ctx, seeds) > 0)
	    store(ctx, seeds, KEEPALL);
	if(keepextras && (Inv.units(ctx, extras) > 0))
	    store(ctx, extras);
	return(unopened.isEmpty());
    }

    /* Stores what was picked up (and what opening it gave); seeds stay when keepseeds. */
    public static void storepicked(BotContext ctx, Set<String> names, boolean keepseeds) throws Exception {
	Set<String> s = new LinkedHashSet<>();
	for(String nm : names) {
	    if(!(keepseeds && nm.contains("seed")))
		s.add(nm);
	}
	if(!s.isEmpty() && (Inv.units(ctx, s) > 0))
	    store(ctx, s);
    }

    /*
     * Opens every picked-up item that offers the crop's option ("Split",
     * "Slice") in its menu, one by one. Items whose menu lacks it (a slice,
     * the seeds) are remembered in noproc and left alone. Returns what the
     * opening gave; seeds among it are learned as the crop's seeds.
     */
    public static Set<String> process(BotContext ctx, Crops.Crop crop, Set<String> picked, Set<String> noproc) {
    	try(Timing.Span t = Timing.begin("opening picked-up items")) {
    	    return(process0(ctx, crop, picked, noproc));
    	}
    }

    private static Set<String> process0(BotContext ctx, Crops.Crop crop, Set<String> picked, Set<String> noproc) {
	Set<String> got = new LinkedHashSet<>();
	for(int i = 0; i < 100; i++) {
	    ctx.check();
	    WItem w = null;
	    for(WItem o : ctx.items(ctx.maininv())) {
		String nm = BotContext.itemname(o);
		if((nm != null) && picked.contains(nm) && !noproc.contains(nm) && !nm.contains("seed")) {
		    w = o;
		    break;
		}
	    }
	    if(w == null)
		break;
	    String nm = BotContext.itemname(w);
	    Map<String, Integer> before = Inv.unitsbyname(ctx);
	    if(!openmenu(ctx, w, crop.proc)) {
		noproc.add(nm);
		continue;
	    }
	    final GItem gi = w.item;
	    ctx.waitfor(() -> {
		    for(WItem o : ctx.items(ctx.maininv()))
			if(o.item == gi) return(false);
		    return(true);
		}, 6000);
	    ctx.sleep(400);
	    ctx.note("%s: %s", crop.proc, Inv.shortname(nm));
	    for(Map.Entry<String, Integer> e : Inv.unitsbyname(ctx).entrySet()) {
		if(e.getValue() > before.getOrDefault(e.getKey(), 0)) {
		    got.add(e.getKey());
		    if(e.getKey().contains("seed") && !e.getKey().equals(Crops.item(crop, true))) {
			ctx.log("Farm: %s gives %s (remembered)", crop.title, e.getKey());
			Crops.learnitem(crop, true, e.getKey());
		    }
		}
	    }
	}
	return(got);
    }

    /*
     * Right-clicks item w and picks opt from its menu. The menu can be slow after the last
     * opening, so the character is let finish first, and a menu that never came is asked for
     * again (3 tries). False only when no menu came or it lacks opt.
     */
    private static boolean openmenu(BotContext ctx, WItem w, String opt) {
	for(int a = 0; a < 3; a++) {
	    ctx.waitquiet(300, 8000);
	    ctx.iact(w);
	    if(ctx.waitfor(() -> {FlowerMenu m = ctx.flowermenu(); return((m != null) && (m.opts != null));}, 6000))
		return(ctx.choose(opt, 500));
	    ctx.note("No menu on %s yet; trying again", Inv.shortname(BotContext.itemname(w)));
	}
	return(false);
    }

    /* Is g an item the crop's harvest dropped on the ground? */
    public static boolean ground(Gob g, Crops.Crop crop) {
	String r = BotContext.resname(g);
	if((r == null) || r.contains("stockpile") || r.contains("barrel") || r.startsWith(GameFacts.s("dir.plants")))
	    return(false);
	/* Lettuce, watermelon, pumpkin (as farmq): only the thing to
	 * open, by its exact name; leaves and slices lie there too. */
	if((crop.proc != null) && (crop.procgob != null))
	    return(r.equals(crop.procgob));
	if(!crop.ground.isEmpty())
	    return(r.contains(crop.ground));
	return(r.startsWith(GameFacts.s("dir.invitems")) || r.contains("/items/"));
    }

    /* Plowed tiles in the area with no plant on them, less those the game refused this run. */
    public static int freetiles(BotContext ctx, Area tiles) {
	List<Coord> l = freelist(ctx, tiles);
	l.removeAll(failed);
	return(l.size());
    }

    /* Tiles the game refused to plant this run; not retried. */
    public static final Set<Coord> failed = new HashSet<>();

    /* The plowed tiles in the area with no plant on them. */
    public static List<Coord> freelist(BotContext ctx, Area tiles) {
	Set<Coord> taken = new HashSet<>();
	for(Gob g : ctx.gobs(BotContext.inarea(tiles).and(BotContext.named(GameFacts.s("dir.plants")))))
	    taken.add(g.rc.floor(MCache.tilesz));
	List<Coord> free = new ArrayList<>();
	for(Coord t : tiles) {
	    if(ctx.plowed(t) && !taken.contains(t))
		free.add(t);
	}
	return(free);
    }

    /* Stores just these items in their areas (deposit only=...). */
    public static void store(BotContext ctx, Set<String> names) throws Exception {
	store(ctx, names, 0);
    }

    /* A reserve that stores every copy below the Dump list cut-off. */
    public static final int KEEPALL = Integer.MAX_VALUE;

    /* Stores names. reserve: units below the Dump list cut-off to keep (KEEPALL: all of them). */
    public static void store(BotContext ctx, Set<String> names, int reserve) throws Exception {
	if(names.isEmpty())
	    return;
	String r = (reserve == KEEPALL) ? " reserve=all" : (reserve > 0) ? (" reserve=" + reserve) : "";
	for(BotManager.Step st : ctx.mgr().parsejob("deposit mode=bulk only=" + String.join(",", names) + r))
	    ctx.mgr().runstep(st);
    }

    /* Fully grown, or for multi-stage crops exactly at the set stage. */
    public static boolean ripe(Crops.Crop c, int pref, int stage) {
	return((stage >= c.stage) || ((pref >= 0) && (stage == pref)));
    }
}
