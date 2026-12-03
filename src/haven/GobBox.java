package haven;

import haven.render.*;
import java.awt.Color;
import java.nio.*;
import java.util.*;

/**
 * An object's collision footprint drawn flat on the ground, the way most
 * clients show hitboxes: the shape filled with a see-through color and
 * outlined. Attached as an overlay, so it follows the object's position
 * and turn, and drawn over everything, since a footprint is often smaller
 * than the object's model (chests, barrels) and would otherwise be hidden
 * under it.
 *
 * Two looks: "show boxes" (yellow) and stand-ins for hidden objects
 * (grey, a little more solid, as their model isn't drawn).
 */
public class GobBox extends Sprite {
    /* Just above the ground under the object's center. */
    public static final float GROUND = 0.6f;
    private static final VertexArray.Layout fmt = new VertexArray.Layout(
	new VertexArray.Layout.Input(Homo3D.vertex, new VectorFormat(3, NumberFormat.FLOAT32), 0, 0, 12));
    private static final BlendMode alpha = new BlendMode(BlendMode.Function.ADD, BlendMode.Factor.SRC_ALPHA, BlendMode.Factor.INV_SRC_ALPHA,
							 BlendMode.Function.ADD, BlendMode.Factor.ONE, BlendMode.Factor.INV_SRC_ALPHA);

    public static final Color FILL = new Color(255, 210, 60, 95);
    public static final Color EDGE = new Color(255, 225, 100, 235);
    public static final Color HIDEFILL = new Color(150, 160, 175, 165);
    public static final Color HIDEEDGE = new Color(235, 240, 250, 240);

    /* Players have no collision shape in their resource: an approximate square footprint. */
    public static final double PLAYERHALF = 2.0;

    /*
     * Animals have no collision shape in their resources either. Approximate
     * footprints per species, as x1,y1,x2,y2 in world units around the
     * animal's center with x along the way it faces (the numbers follow the
     * sizes Nurgling uses; they are measurements, not code). Other animals
     * get a small square.
     */
    private static final Map<String, double[]> CRITTERS = new HashMap<>();
    static {
	CRITTERS.put("gfx/kritter/cattle/cattle", new double[] {-12, -4, 12, 4});
	CRITTERS.put("gfx/kritter/cattle/calf", new double[] {-9, -3, 9, 3});
	CRITTERS.put("gfx/kritter/horse/stallion", new double[] {-9, -4, 9, 4});
	CRITTERS.put("gfx/kritter/horse/mare", new double[] {-9, -4, 9, 4});
	CRITTERS.put("gfx/kritter/horse/foal", new double[] {-8, -4, 8, 4});
	CRITTERS.put("gfx/kritter/pig/hog", new double[] {-6, -3, 6, 3});
	CRITTERS.put("gfx/kritter/pig/sow", new double[] {-6, -3, 6, 3});
	CRITTERS.put("gfx/kritter/pig/piglet", new double[] {-6, -3, 6, 3});
	CRITTERS.put("gfx/kritter/boar/boar", new double[] {-10, -4, 7, 4});
	CRITTERS.put("gfx/kritter/sheep/sheep", new double[] {-5, -2, 5, 2});
	CRITTERS.put("gfx/kritter/sheep/lamb", new double[] {-5, -2, 5, 2});
	CRITTERS.put("gfx/kritter/goat/billy", new double[] {-5, -2, 5, 2});
	CRITTERS.put("gfx/kritter/goat/nanny", new double[] {-4, -2, 5, 2});
	CRITTERS.put("gfx/kritter/goat/kid", new double[] {-5, -2, 5, 2});
	CRITTERS.put("gfx/kritter/reindeer/reindeer", new double[] {-12, -2, 6, 2});
	CRITTERS.put("gfx/kritter/reindeer/teimdeercow", new double[] {-12, -2, 6, 2});
	CRITTERS.put("gfx/kritter/reindeer/teimdeerbull", new double[] {-12, -2, 6, 2});
	CRITTERS.put("gfx/kritter/reindeer/teimdeerkid", new double[] {-12, -2, 6, 2});
	CRITTERS.put("gfx/kritter/reddeer/reddeer", new double[] {-10, -4, 7, 4});
    }
    public static final double CRITTERHALF = 3.0;

    /*
     * Stockpiles have no collision shape in their resources either: about a
     * tile, a little less for some kinds (sizes as Nurgling uses them).
     */
    private static final Map<String, Double> PILES = new HashMap<>();
    static {
	PILES.put("gfx/terobjs/stockpile-lemon", 4.0);
	PILES.put("gfx/terobjs/stockpile-nut", 4.0);
	PILES.put("gfx/terobjs/stockpile-cavebulb", 4.0);
	PILES.put("gfx/terobjs/stockpile-orange", 4.0);
	PILES.put("gfx/terobjs/stockpile-bark", 3.0);
    }
    public static final double PILEHALF = 5.0;

    /**
     * Approximate footprint of something whose resource has no collision
     * shape: players, animals and stockpiles; null for anything else.
     */
    public static Coord2d[] fallback(String resname) {
	Coord2d[] cr = creature(resname);
	if(cr != null)
	    return(cr);
	if((resname != null) && resname.startsWith("gfx/terobjs/stockpile")) {
	    double h = PILES.getOrDefault(resname, PILEHALF);
	    return(rect(-h, -h, h, h));
	}
	return(null);
    }

    /**
     * Approximate footprint of a player or animal (resource gfx/borka/ or
     * gfx/kritter/), or null for anything else.
     */
    public static Coord2d[] creature(String resname) {
	if(resname == null)
	    return(null);
	double[] b = CRITTERS.get(resname);
	if(b != null)
	    return(rect(b[0], b[1], b[2], b[3]));
	if(resname.startsWith("gfx/borka/"))
	    return(rect(-PLAYERHALF, -PLAYERHALF, PLAYERHALF, PLAYERHALF));
	if(resname.startsWith("gfx/kritter/"))
	    return(rect(-CRITTERHALF, -CRITTERHALF, CRITTERHALF, CRITTERHALF));
	return(null);
    }

    public final boolean hidden;
    private final Model lines, fill;
    private final Pipe.Op lmat, fmat;

    private GobBox(Coord2d[][] polys, boolean hidden, boolean clickable) {
	super(null, null);
	this.hidden = hidden;
	/* Not clickable: drop the click id, as the stock Composited does for
	 * parts it keeps out of clicks, so clicks reach what is under the box. */
	Pipe.Op noclick = clickable ? null : (p -> p.put(Clickable.slot, null));
	List<float[]> lv = new ArrayList<>();
	List<float[]> tv = new ArrayList<>();
	for(Coord2d[] p : polys) {
	    int n = p.length;
	    if(n < 2)
		continue;
	    /* Outline: each edge as a line. */
	    for(int i = 0; i < n; i++) {
		Coord2d a = p[i], b = p[(i + 1) % n];
		lv.add(new float[] {(float)a.x, (float)-a.y, GROUND});
		lv.add(new float[] {(float)b.x, (float)-b.y, GROUND});
	    }
	    /* Fill: a fan of triangles (collision shapes are convex). */
	    for(int i = 1; i < n - 1; i++) {
		tv.add(new float[] {(float)p[0].x, (float)-p[0].y, GROUND});
		tv.add(new float[] {(float)p[i].x, (float)-p[i].y, GROUND});
		tv.add(new float[] {(float)p[i + 1].x, (float)-p[i + 1].y, GROUND});
	    }
	}
	this.lines = model(Model.Mode.LINES, lv);
	this.fill = tv.isEmpty() ? null : model(Model.Mode.TRIANGLES, tv);
	this.fmat = Pipe.Op.compose(new Rendered.Order.Default(6000), FragColor.blend(alpha), States.Depthtest.none, States.maskdepth,
				    new States.Facecull(States.Facecull.Mode.NONE), new BaseColor(hidden ? HIDEFILL : FILL), noclick);
	this.lmat = Pipe.Op.compose(new Rendered.Order.Default(6001), FragColor.blend(alpha), States.Depthtest.none, States.maskdepth,
				    new States.LineWidth(2), new BaseColor(hidden ? HIDEEDGE : EDGE), noclick);
    }

    private static Model model(Model.Mode mode, List<float[]> v) {
	ByteBuffer buf = ByteBuffer.allocate(v.size() * 12).order(ByteOrder.nativeOrder());
	for(float[] p : v)
	    buf.putFloat(p[0]).putFloat(p[1]).putFloat(p[2]);
	buf.flip();
	return(new Model(mode, new VertexArray(fmt, new VertexArray.Buffer(buf, DataBuffer.Usage.STATIC)), null));
    }

    /**
     * The collision shape of objects made from res, in world units around
     * the object's center: the polygons of its "obst" layers, or else the
     * footprint box of its "neg" layer (logs and other objects only have
     * that). Empty if it has neither.
     */
    public static List<Coord2d[]> shapes(Resource res) {
	List<Coord2d[]> polys = new ArrayList<>();
	for(Resource.Obstacle ob : res.layers(Resource.Obstacle.class))
	    polys.addAll(Arrays.asList(ob.p));
	if(polys.isEmpty()) {
	    for(Resource.Neg neg : res.layers(Resource.Neg.class)) {
		Coord a = neg.ac, b = neg.bc;
		if((a == null) || (b == null) || (a.x == b.x) || (a.y == b.y))
		    continue;
		polys.add(rect(a.x, a.y, b.x, b.y));
	    }
	}
	return(polys);
    }

    private static Coord2d[] rect(double x1, double y1, double x2, double y2) {
	return(new Coord2d[] {Coord2d.of(x1, y1), Coord2d.of(x2, y1), Coord2d.of(x2, y2), Coord2d.of(x1, y2)});
    }

    /** A box for gob, or null if it has no collision shape (or isn't loaded yet). */
    public static GobBox of(Gob gob, boolean hidden, boolean clickable) {
	Resource res;
	try {
	    Drawable d = gob.getattr(Drawable.class);
	    res = (d == null) ? null : d.getres();
	} catch(Loading l) {
	    return(null);
	}
	if(res == null)
	    return(null);
	List<Coord2d[]> polys = shapes(res);
	if(polys.isEmpty()) {
	    Coord2d[] cr = fallback(res.name);
	    if(cr != null)
		polys.add(cr);
	}
	if(polys.isEmpty())
	    return(null);
	return(new GobBox(polys.toArray(new Coord2d[0][]), hidden, clickable));
    }

    public void added(RenderTree.Slot slot) {
	if(fill != null)
	    slot.add(fill, fmat);
	slot.add(lines, lmat);
    }
}
