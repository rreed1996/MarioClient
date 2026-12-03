package haven.bot;

import java.util.*;

/**
 * Crop data for the farming engine, by group (the owner's groups, CROPS.md
 * "Crop groups for the farming engine"), and the inventory item each crop
 * gives, learned when it is first harvested (the item's resource name is
 * not known in advance), kept in ~/.haven-bot/cropitems.txt:
 *   plant<TAB>item resource
 */
public class Crops {
    public static final String PRODUCE = "produce", SEEDS = "seeds";

    public static class Crop {
	public final String group, title, plant;
	public final int stage;
	/** Items it takes to plant one tile (5 seeds; 1 onion). */
	public final int pertile;
	/** Part of the name of the item a harvest drops on the ground (straw...), "" for any dropped item, null if none. */
	public final String ground;
	Crop(String group, String title, String plant, int stage, int pertile, String ground) {
	    this.group = group; this.title = title; this.plant = plant; this.stage = stage;
	    this.pertile = pertile; this.ground = ground;
	}
	Crop(String group, String title, String plant, int stage) {
	    this(group, title, plant, stage, 1, null);
	}
	public String gob() {return("gfx/terobjs/plants/" + plant);}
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
	new Crop(SEEDS, "Pipeweed", "pipeweed", 4, 5, "tobacco-fresh"));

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

    /** The item crop c gives (learned), or null. */
    public static synchronized String item(Crop c) {
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t");
	    if((p.length >= 2) && p[0].equals(c.plant))
		return(p[1]);
	}
	return(null);
    }

    /**
     * The crop's item from the areas' Put and Take lists, for a crop never
     * harvested yet (owner: a freshly plowed field is planted from storage):
     * an entry whose name has every word of the crop's name ("Red Onion" ->
     * red and onion): seeds for a seed crop, else not seeds. Null if none.
     */
    public static String guessitem(Crop c, Areas areas) {
	String[] words = c.title.toLowerCase().split("\\s+");
	for(Areas.Area a : areas.all()) {
	    List<String> es = new ArrayList<>(a.put);
	    es.addAll(a.take);
	    for(String e : es) {
		String p = Areas.itempat(e).toLowerCase();
		/* Produce is replanted with the crop itself, seed crops with seeds. */
		if(p.isEmpty() || (p.contains("seed") != c.group.equals(SEEDS)))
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

    public static synchronized void learnitem(Crop c, String item) {
	List<String> out = new ArrayList<>();
	for(String ln : Store.read(FILE)) {
	    if(!ln.startsWith(c.plant + "\t"))
		out.add(ln);
	}
	out.add(c.plant + "\t" + item);
	Store.write(FILE, out);
    }
}
