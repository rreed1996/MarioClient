package haven;

import java.awt.Color;
import java.util.*;

/**
 * MarioClient world-view options, toggled from the Display window
 * (Options, ":view" or the HUD button) and saved in preferences:
 *
 *  - Night vision: the game's day/night (and cave) light is brightened
 *    toward daylight by a chosen amount, instead of being replaced, so
 *    a little of the time of day still shows. Applied in MapView.amblight.
 *  - Boxes: every object with a collision shape gets an outlined box
 *    showing that shape (GobBox).
 *  - Hiding: objects in the chosen categories (houses, walls, trees...)
 *    are not drawn; a filled box in their place shows where they stand,
 *    and clicking the box clicks the object. Gob checks hidden() when
 *    its model is attached, and the sweep re-checks every object twice a
 *    second, so toggling takes effect right away.
 */
public class GobView {
    public static boolean night = Utils.getprefb("mc-night", false);
    public static double nightlevel = Utils.getprefd("mc-night-level", 0.65);
    public static boolean boxes = Utils.getprefb("mc-boxes", false);
    /** Crops: a stage circle over each (owner; like Nurgling), and one plant per crop instead of a cluster. */
    public static boolean cropstage = Utils.getprefb("mc-cropstage", true);
    /** What each barrel holds, written over it (owner, like Nurgling). */
    public static boolean barrellabels = Utils.getprefb("mc-barrellabels", true);
    /* Bee hive and mound bed reach (RadiusMark). */
    public static boolean beeradius = Utils.getprefb("mc-beeradius", false), moundradius = Utils.getprefb("mc-moundradius", false);
    /** Show internal (resource) names on item and object tooltips, for telling bots what things are (owner). */
    public static boolean devnames = Utils.getprefb("mc-devnames", false);
    public static boolean simplecrops = Utils.getprefb("mc-simplecrops", false);
    public static boolean hide = Utils.getprefb("mc-hide", false);

    /** What can be hidden: a label, and a test on the object's resource name. */
    public static class Category {
	public final String id, label;
	private final java.util.function.Predicate<String> test;
	public boolean on;

	Category(String id, String label, boolean def, java.util.function.Predicate<String> test) {
	    this.id = id;
	    this.label = label;
	    this.test = test;
	    this.on = Utils.getprefb("mc-hide-" + id, def);
	}

	public void set(boolean on) {
	    this.on = on;
	    Utils.setprefb("mc-hide-" + id, on);
	}
    }

    private static boolean wallish(String n) {
	return(n.contains("wall") || n.contains("palisade") || n.contains("fence") || n.contains("gate") ||
	       n.contains("pole") || n.endsWith("cp"));
    }

    public static final List<Category> categories = Arrays.asList(
	new Category("houses", "Houses and buildings", true, n -> n.startsWith("gfx/terobjs/arch/") && !wallish(n)),
	new Category("walls", "Walls and fences", true, n -> n.startsWith("gfx/terobjs/arch/") && wallish(n)),
	new Category("trees", "Trees", false, n -> n.startsWith("gfx/terobjs/trees/")),
	new Category("bushes", "Bushes", false, n -> n.startsWith("gfx/terobjs/bushes/")),
	new Category("rocks", "Boulders", false, n -> n.startsWith("gfx/terobjs/bumlings/"))
    );

    /*
     * Performance options. The stock Video settings already cover frame-rate
     * limits, render scale, shadows, lighting and antialiasing; these add:
     *  - noflavor: don't build or draw ground clutter (grass tufts, pebbles,
     *    small plants scattered over the terrain);
     *  - noweather: no rain/snow particles or sky effects like cloud shadows;
     *  - viewdist: terrain draw distance in map cuts of 25 tiles around the
     *    player (1 near, 2 normal, 3 far).
     * Hiding trees and bushes as boxes (above) also saves a lot of drawing.
     */
    public static boolean noflavor = Utils.getprefb("mc-noflavor", false);
    public static boolean noweather = Utils.getprefb("mc-noweather", false);
    public static int viewdist = Utils.clip(Utils.getprefi("mc-viewdist", 2), 1, 3);

    public static void setnoflavor(boolean on) {noflavor = on; Utils.setprefb("mc-noflavor", on);}
    public static void setnoweather(boolean on) {noweather = on; Utils.setprefb("mc-noweather", on);}
    public static void setviewdist(int d) {viewdist = Utils.clip(d, 1, 3); Utils.setprefi("mc-viewdist", viewdist);}

    public static void setnight(boolean on) {night = on; Utils.setprefb("mc-night", on);}
    public static void setnightlevel(double l) {nightlevel = Utils.clip(l, 0, 1); Utils.setprefd("mc-night-level", nightlevel);}
    public static void setboxes(boolean on) {boxes = on; Utils.setprefb("mc-boxes", on);}
    public static void setcropstage(boolean on) {cropstage = on; Utils.setprefb("mc-cropstage", on);}
    public static void setbarrellabels(boolean on) {barrellabels = on; Utils.setprefb("mc-barrellabels", on);}
    public static void setbeeradius(boolean on) {beeradius = on; Utils.setprefb("mc-beeradius", on);}
    public static void setmoundradius(boolean on) {moundradius = on; Utils.setprefb("mc-moundradius", on);}
    public static void setdevnames(boolean on) {devnames = on; Utils.setprefb("mc-devnames", on);}
    public static void setsimplecrops(boolean on) {simplecrops = on; Utils.setprefb("mc-simplecrops", on);}
    public static void sethide(boolean on) {hide = on; Utils.setprefb("mc-hide", on);}

    /* ---------------------------------------------------------------- */
    /* Night vision                                                     */
    /* ---------------------------------------------------------------- */

    /** c brightened toward white by the night-vision level (unchanged when off). */
    public static Color bright(Color c) {
	if(!night || (c == null))
	    return(c);
	double k = nightlevel;
	return(new Color((int)Math.round(c.getRed() + (255 - c.getRed()) * k),
			 (int)Math.round(c.getGreen() + (255 - c.getGreen()) * k),
			 (int)Math.round(c.getBlue() + (255 - c.getBlue()) * k),
			 c.getAlpha()));
    }

    /** Light to use where the game gives none (some caves), when night vision is on. */
    public static Color fallback(double k) {
	int v = (int)Math.round(255 * k);
	return(new Color(v, v, v));
    }

    /* ---------------------------------------------------------------- */
    /* Objects                                                          */
    /* ---------------------------------------------------------------- */

    /** Resource name of a gob's model, or null if not known yet. */
    public static String resname(Gob gob) {
	try {
	    Drawable d = gob.getattr(Drawable.class);
	    if(d == null)
		return(null);
	    Resource res = d.getres();
	    return((res == null) ? null : res.name);
	} catch(Loading l) {
	    return(null);
	}
    }

    /** Should this object's model be hidden? */
    public static boolean hidden(Gob gob) {
	if(!hide)
	    return(false);
	String n = resname(gob);
	if(n == null)
	    return(false);
	/* Doors stay visible and clickable when houses are hidden (owner): the
	 * door is an object of its own, e.g. gfx/terobjs/arch/stonemansion-door. */
	if(isdoor(n))
	    return(false);
	for(Category c : categories) {
	    if(c.on && c.test.test(n))
		return(true);
	}
	return(false);
    }

    /** Does this hidden object keep its numbered parts (a house: its door)? */
    public static boolean keepparts(Gob gob) {
	String n = resname(gob);
	return((n != null) && categories.get(0).test.test(n));
    }

    /**
     * Links to another place (owner: never hidden): doors, stairs, cellar
     * doors and stairs, ladders, mine holes, gates.
     */
    public static boolean isdoor(String n) {
	for(String h : LINKS) {
	    if(n.contains(h))
		return(true);
	}
	return(false);
    }

    private static final String[] LINKS = {"door", "stairs", "ladder", "minehole", "cellar", "hatch", "gate"};

    /**
     * Should this object's box take clicks? Only when it stands in for a
     * hidden object you may want to use (a tree to chop). A box shown over
     * a visible model must not: it covered the house door, so right-clicks
     * on the door missed (owner). A hidden house's box neither: its door
     * stays visible and is clicked instead.
     */
    public static boolean boxclickable(Gob gob, boolean hid) {
	if(!hid)
	    return(false);
	String n = resname(gob);
	return((n != null) && !categories.get(0).test.test(n));
    }

    /** Re-applies hiding and boxes to every object; called from MapView about twice a second. */
    public static void sweep(Glob glob) {
	List<Gob> all = new ArrayList<>();
	synchronized(glob.oc) {
	    for(Gob g : glob.oc)
		all.add(g);
	}
	for(Gob g : all) {
	    try {
		g.refreshview();
	    } catch(RuntimeException e) {
		/* Never let display options break the game. */
	    }
	}
    }
}
