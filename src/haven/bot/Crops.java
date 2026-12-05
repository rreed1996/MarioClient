package haven.bot;

import haven.Coord;
import java.util.*;

/**
 * Crop data for the farming engine, by group (the owner's groups, CROPS.md
 * "Crop groups for the farming engine"), and the inventory items each crop
 * gives, learned when harvested (their resource names are not known in
 * advance), kept in ~/.haven-bot/cropitems.txt:
 *   key<TAB>item resource
 * where key is the plant name for its main item (produce; seeds for seed
 * crops) and plant#seed for the seeds of a multi-stage crop.
 */
public class Crops {
    public static final String PRODUCE = "produce", SEEDS = "seeds", MULTI = "multi";

    public static class Crop {
	public final String group, title, plant;
	/** The harvest stage (produce; for seed crops, the seeds). */
	public final int stage;
	/** Multi-stage crops: the earlier stage that gives seeds; else -1. */
	public final int seedstage;
	/** Items it takes to plant one tile with its main item (5 seeds; 1 onion). */
	public final int pertile;
	/** Part of the name of the item a harvest drops on the ground (straw...), "" for any dropped item, null if none. */
	public final String ground;
	Crop(String group, String title, String plant, int stage, int seedstage, int pertile, String ground) {
	    /* Stages can be changed after a game update in gamefacts.txt (crop.PLANT.stage / seedstage). */
	    this.group = group; this.title = title; this.plant = plant; this.stage = GameFacts.i("crop." + plant + ".stage", stage);
	    this.seedstage = (seedstage < 0) ? seedstage : GameFacts.i("crop." + plant + ".seedstage", seedstage); this.pertile = pertile; this.ground = ground;
	}
	Crop(String group, String title, String plant, int stage, int pertile, String ground) {
	    this(group, title, plant, stage, -1, pertile, ground);
	}
	Crop(String group, String title, String plant, int stage) {
	    this(group, title, plant, stage, -1, 1, null);
	}
	/**
	 * Ground items that must be opened in the inventory to get the seeds
	 * (owner): their menu option ("Split" for a head of lettuce, "Slice"
	 * for a watermelon or pumpkin), and their size in squares. Null if none.
	 */
	public String proc = null;
	public Coord procsz = Coord.of(1, 1);
	/** Pick up (and open) the ground items before replanting: the seeds come from them. */
	public boolean collectfirst = false;

	/** The object lying on the ground that is picked up and opened (its exact name). */
	public String procgob = null;

	Crop process(String option, int w, int h, boolean first) {
	    proc = option; procsz = Coord.of(w, h); collectfirst = first;
	    return(this);
	}

	Crop opens(String gob) {
	    procgob = gob;
	    return(this);
	}

	public String gob() {return(GameFacts.s("dir.plants") + plant);}
	/** Items it takes to plant one tile with seeds (true) or its produce. */
	public int pertile(boolean seed) {return(seed ? 5 : 1);}
    }

    /*
     * Single-harvest produce (owner): one harvestable stage, giving a single
     * non-seed item that is also what is replanted. White Onion: harvestable
     * at stage 3, plant name whiteonion (both confirmed in game by the
     * owner).
     *
     * Seeds plus a ground item (owner): seeds into the inventory (stacks of
     * up to 50, 10-18 a tile, 5 to plant a tile), and one item dropped on the
     * ground (straw, flax fibres, pipeweed leaf) to pick up and store. Stages
     * from Nurgling's table. Pipeweed drops gfx/terobjs/items/tobacco-fresh
     * (owner; items on the ground are gfx/terobjs/items/...).
     *
     * Multi-stage (owner): a seed stage and a later produce stage (stages
     * confirmed by the owner); either can be replanted (seeds 5 a tile,
     * produce 1); nothing dropped. Leeks are 1x3 in the inventory.
     */
    public static final List<Crop> all = Arrays.asList(
	new Crop(PRODUCE, "Red Onion", "redonion", 3),
	new Crop(PRODUCE, "Yellow Onion", "yellowonion", 3),
	new Crop(PRODUCE, "Garlic", "garlic", 4),
	new Crop(PRODUCE, "White Onion", "whiteonion", 3),
	new Crop(SEEDS, "Wheat", "wheat", 3, 5, "straw"),
	new Crop(SEEDS, "Barley", "barley", 3, 5, "straw"),
	new Crop(SEEDS, "Millet", "millet", 3, 5, "straw"),
	new Crop(SEEDS, "Flax", "flax", 3, 5, "flaxfibre"),
	new Crop(SEEDS, "Hemp", "hemp", 4, 5, "hempfibre"),
	new Crop(SEEDS, "Pipeweed", "pipeweed", 4, 5, "tobacco-fresh"),
	/* Owner, 2026-12-03 (CROPS.md "Owner's harvest notes"). */
	new Crop(SEEDS, "Green Kale", "greenkale", 4, 5, "kale"),
	new Crop(SEEDS, "Poppy", "poppy", 4, 5, "poppy"),	/* flowers, and now and then a pod */
	new Crop(SEEDS, "Radish", "radish", 4, 5, null),	/* seeds and radishes into the inventory; only seeds replant */
	new Crop(SEEDS, "Lettuce", "lettuce", 4, 5, "lettuce").process(GameFacts.s("menu.split"), 2, 1, true).opens(GameFacts.s("obj.lettucehead")),
	new Crop(SEEDS, "Watermelon", "watermelon", 4, 5, "watermelon").process(GameFacts.s("menu.slice"), 2, 2, true).opens(GameFacts.s("obj.watermelon")),
	new Crop(SEEDS, "Pumpkin", "pumpkin", 4, 5, "pumpkin").process(GameFacts.s("menu.slice"), 3, 3, true).opens(GameFacts.s("obj.pumpkin")),
	new Crop(PRODUCE, "Beetroot", "beet", 3, 1, "beet"),	/* leaves on the ground */
	new Crop(MULTI, "Carrot", "carrot", 4, 3, 1, null),
	new Crop(MULTI, "Turnip", "turnip", 3, 1, 1, null),
	new Crop(MULTI, "Leek", "leek", 4, 2, 1, null));

    private static String norm(String s) {
	return(s.toLowerCase().replaceAll("[^a-z]", ""));
    }

    /** The crop called s ("Red Onion", "redonion", "red onion"...), or null. */
    public static Crop find(String s) {
	if((s == null) || s.isEmpty())
	    return(null);
	String n = norm(s);
	for(Crop c : all) {
	    if(norm(c.title).equals(n) || c.plant.equals(n))
		return(c);
	}
	return(null);
    }

    public static List<String> names() {
	List<String> ret = new ArrayList<>();
	for(Crop c : all)
	    ret.add(c.plant);
	return(ret);
    }

    private static final String FILE = "cropitems.txt";

    /** Is this the crop's seeds (true) or produce: seed crops' main item is seeds. */
    private static String key(Crop c, boolean seed) {
	if(c.group.equals(SEEDS) || !seed)
	    return(c.plant);
	return(c.plant + "#seed");
    }

    /** The crop's main item (learned), or null. */
    public static String item(Crop c) {
	return(item(c, c.group.equals(SEEDS)));
    }

    /** The crop's seeds (true) or produce (learned), or null. */
    public static synchronized String item(Crop c, boolean seed) {
	String k = key(c, seed);
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t");
	    if((p.length >= 2) && p[0].equals(k))
		return(p[1]);
	}
	return(null);
    }

    /** The crop's main item from the areas' lists (see below). */
    public static String guessitem(Crop c, Areas areas) {
	return(guessitem(c, areas, c.group.equals(SEEDS)));
    }

    /**
     * The crop's seeds or produce from the areas' Put and Take lists, for a
     * crop never harvested yet (owner: a freshly plowed field is planted from
     * storage): an entry whose name has every word of the crop's name ("Red
     * Onion" -> red and onion), with "seed" in it for seeds, without for
     * produce. Null if none.
     */
    public static String guessitem(Crop c, Areas areas, boolean seed) {
	String[] words = c.title.toLowerCase().split(" +");
	for(Areas.Area a : areas.all()) {
	    List<String> es = new ArrayList<>(a.put);
	    es.addAll(a.take);
	    for(String e : es) {
		String p = Areas.itempat(e).toLowerCase();
		if(p.isEmpty() || (p.contains("seed") != seed))
		    continue;
		boolean all = true;
		for(String w : words)
		    all &= p.contains(w);
		if(all)
		    return(Areas.itempat(e));
	    }
	}
	return(null);
    }

    /** Remembers the crop's main item. */
    public static void learnitem(Crop c, String item) {
	learnitem(c, c.group.equals(SEEDS), item);
    }

    /** Remembers the crop's seeds (true) or produce. */
    public static synchronized void learnitem(Crop c, boolean seed, String item) {
	String k = key(c, seed);
	List<String> out = new ArrayList<>();
	for(String ln : Store.read(FILE)) {
	    if(!ln.startsWith(k + "\t"))
		out.add(ln);
	}
	out.add(k + "\t" + item);
	Store.write(FILE, out);
    }
}
