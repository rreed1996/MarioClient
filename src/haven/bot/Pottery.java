package haven.bot;

import haven.*;
import java.util.*;

/*
 * Garden pot making: the areas and game names the Garden pots and Brazier refill jobs share.
 *
 *  Kiln area      round the kilns.
 *  Potter area    round the potter's wheel the pots are shaped at (its quality goes into the unfired pot).
 *  Lighting area  round a brazier and a torch post: fires are lit there with the torch.
 *  Fuel area      round stockpiles of one fuel, named on the role as "fuel:TYPE" (branch, coal, block).
 *  Garden area    where finished pots are set down, on a grid like a Construction area's:
 *                 "garden:PLANT,GAPEW,GAPNS,OFFEAST,OFFSOUTH". PLANT is for the gardening job; the pot
 *                 job only reads the grid. Pots ordered from an area's settings are kept as the hidden
 *                 "potsowed:N", so they are brought to that area first.
 */
public class Pottery {
    public static final String KILN = "kiln", POTTER = "potter", LIGHTING = "lighting", FUEL = "fuel", GARDEN = "garden";
    public static final String OWED = "potsowed";
    /* What an order for garden pots is placed for. */
    public static final String ORDER = "gfx/invobjs/gardenpot";
    public static final String ORDERLABEL = "Garden pots";

    public static final String KILNOBJ = GameFacts.s("obj.kiln"), WHEEL = GameFacts.s("obj.potterswheel"), BRAZIER = GameFacts.s("obj.brazier"),
	TORCHPOST = GameFacts.s("obj.torchpost"), POTOBJ = GameFacts.s("obj.gardenpot");
    public static final String POT = "gfx/invobjs/gardenpot", UNFIRED = "gfx/invobjs/gardenpot-u";

    /* A fuel a Fuel area can hold: its key on the role, its name, part of its items' names, and the share of a kiln's fuel bar one is planned to give (learned once seen). */
    public static class Fuel {
	public final String key, label, item;
	public final double per;
	Fuel(String key, String label, String item, double per) {this.key = key; this.label = label; this.item = item; this.per = per;}

	public boolean is(String res) {
	    return((res != null) && res.toLowerCase().contains(item));
	}

	/* The share of a kiln's fuel bar one item gave when last measured, else the planned one. */
	public double share() {
	    try {
		double v = Double.parseDouble(Utils.getpref("mc-kiln-fuel-" + key, ""));
		if((v > 0.001) && (v <= 1))
		    return(v);
	    } catch(RuntimeException e) {
	    }
	    return(per);
	}

	public void learn(double v) {
	    if((v > 0.001) && (v <= 1))
		Utils.setpref("mc-kiln-fuel-" + key, String.format(Locale.ROOT, "%.4f", v));
	}
    }

    /* Branches: 23 took a kiln from 0 to 77% (owner's recording). The others are guesses until a kiln has been fed with them. */
    public static final Fuel[] FUELS = {
	new Fuel("branch", "Branches", "/branch", 0.0335),
	new Fuel("coal", "Coal", "/coal", 0.10),
	new Fuel("block", "Blocks of wood", "/wblock-", 0.15),
    };

    public static Fuel fuel(String key) {
	for(Fuel f : FUELS) {
	    if(f.key.equalsIgnoreCase(key) || f.label.equalsIgnoreCase(key))
		return(f);
	}
	return(null);
    }

    private static String detail(Areas.Area a, String role) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if(((c < 0) ? s : s.substring(0, c)).equalsIgnoreCase(role))
		return((c < 0) ? "" : s.substring(c + 1));
	}
	return(null);
    }

    /* The fuel a Fuel area holds; branches until one is chosen. Null if it isn't a Fuel area. */
    public static Fuel fuelof(Areas.Area a) {
	String d = detail(a, FUEL);
	if(d == null)
	    return(null);
	Fuel f = fuel(d.trim());
	return((f != null) ? f : FUELS[0]);
    }

    /* Garden plants: {key, name}. The plants a garden pot grows (the wiki's list). */
    public static final String[][] PLANTS = {
	{"chives", "Chives"}, {"nettle", "Stinging Nettle"}, {"clover", "Clover"}, {"strawberry", "Strawberry"}, {"blueberry", "Blueberry"},
	{"kvann", "Kvann"}, {"bloodstern", "Bloodstern"}, {"tansy", "Tansy"}, {"cavebulb", "Cavebulb"}, {"dill", "Dill"}, {"sage", "Sage"},
	{"thyme", "Thyme"}, {"parasol", "Parasol Mushroom"}, {"chantrelle", "Chantrelles"}, {"libertycap", "Liberty Caps"},
	{"stalagoom", "Stalagoom"}, {"trollmushroom", "Troll Mushrooms"}, {"dandelion", "Dandelion"}, {"henbane", "Henbane"},
	{"crocus", "Crocus"}, {"yarrow", "Yarrow"}, {"lupine", "Lupine"}, {"heartsease", "Heartsease"}, {"ladysmantle", "Lady's Mantle"},
	{"snapdragon", "Snapdragon"}, {"bluebell", "Bluebell"},
    };

    public static String plantname(String key) {
	for(String[] p : PLANTS) {
	    if(p[0].equalsIgnoreCase(key))
		return(p[1]);
	}
	return(key);
    }

    /* The plant a Garden area is set to (its key), "" when none is. */
    public static String plantof(Areas.Area a) {
	String d = detail(a, GARDEN);
	if(d == null)
	    return("");
	return(d.split(",", -1)[0].trim());
    }

    /*
     * The square a pot is given on a Garden grid, about its middle: half a tile wide. Not its hitbox, which
     * is far smaller than the pot looks (1.8 units; planned by it, pots stood inside each other).
     */
    public static double[] potbox() {
	double h = GameFacts.d("num.gardenpot.half");
	return(new double[] {-h, -h, h, h});
    }

    /* A Garden area's grid as a Construction plan with a pot's footprint; null if it isn't a Garden area. */
    public static Construction.Plan plan(Areas.Area a) {
	String d = detail(a, GARDEN);
	if(d == null)
	    return(null);
	String[] p = d.split(",", -1);
	double[] n = new double[4];
	for(int i = 0; i < 4; i++) {
	    try {
		if(p.length > i + 1)
		    n[i] = Double.parseDouble(p[i + 1].trim());
	    } catch(NumberFormatException e) {
	    }
	}
	Construction.Plan ret = new Construction.Plan("", n[0], n[1], n[2], n[3], 0);
	ret.fixed = potbox();
	return(ret);
    }

    public static String gardendetail(String plant, double gew, double gns, double oe, double os) {
	return(plant + "," + Construction.num(Math.max(0, gew)) + "," + Construction.num(Math.max(0, gns)) + "," +
	       Construction.num(Math.max(0, oe)) + "," + Construction.num(Math.max(0, os)));
    }

    public static boolean isspec(String spec) {
	int c = spec.indexOf(':');
	return(((c < 0) ? spec : spec.substring(0, c)).equalsIgnoreCase(OWED));
    }

    /* Pots ordered for this Garden area and not brought yet. */
    public static int owed(Areas.Area a) {
	String d = detail(a, OWED);
	try {
	    return((d == null) ? 0 : Math.max(0, Integer.parseInt(d.trim())));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    public static void setowed(Areas.Area a, int n) {
	List<String> ns = new ArrayList<>();
	for(String s : a.specs) {
	    if(!isspec(s))
		ns.add(s);
	}
	if(n > 0)
	    ns.add(OWED + ":" + n);
	a.setspecs(ns);
    }

    /*
     * The grid spots of a Garden area nothing stands on, in world units (the pots' middles). Only what is
     * in sight counts, so the character must be at the area. skip: an object that doesn't count (the pot carried).
     */
    public static List<Coord2d> freespots(BotContext ctx, haven.Area tiles, Construction.Plan p, Gob skip) {
	List<Coord2d> ret = new ArrayList<>();
	double[] b = Construction.box(p);
	List<Packing.Box> taken = new ArrayList<>();
	haven.Area near = haven.Area.corn(tiles.ul.sub(2, 2), tiles.br.add(2, 2));
	Gob pl = ctx.player();
	for(Gob g : ctx.gobs(BotContext.inarea(near))) {
	    if((g == skip) || (g == pl) || BotContext.carried(g))
		continue;
	    for(Coord2d[] poly : ClearPath.hitboxes(g))
		taken.add(Packing.Box.of(poly));
	}
	/* Pots count by where they stand too, should the game give them no hitbox. */
	List<Gob> pots = ctx.gobs(BotContext.inarea(near).and(BotContext.named(POTOBJ)).and(g -> (g != skip) && !BotContext.carried(g)));
	double close = Math.max(1.0, Math.min(b[2] - b[0], b[3] - b[1]) * 0.6);
	for(Coord2d c : Construction.spots(tiles, p)) {
	    Packing.Box mine = new Packing.Box(c.x + b[0], c.y + b[1], c.x + b[2], c.y + b[3]);
	    boolean free = true;
	    for(Gob g : pots) {
		if(g.rc.dist(c) < close) {
		    free = false;
		    break;
		}
	    }
	    for(Packing.Box t : taken) {
		if(mine.overlaps(t, -0.05)) {
		    free = false;
		    break;
		}
	    }
	    if(free)
		ret.add(c);
	}
	return(ret);
    }
}
