package haven;

import haven.render.*;
import java.awt.Color;
import java.nio.*;
import java.util.*;

/**
 * A box drawn on an object from the collision shape in its resource (the
 * "obst" polygons): the outline of the footprint at the ground and at a
 * height, joined at the corners, and, for hidden objects, the block
 * filled with a see-through color so it is clear something stands there.
 * Attached as an overlay, so it follows the object's position and turn.
 */
public class GobBox extends Sprite {
    public static final float GROUND = 0.3f;
    private static final VertexArray.Layout fmt = new VertexArray.Layout(
	new VertexArray.Layout.Input(Homo3D.vertex, new VectorFormat(3, NumberFormat.FLOAT32), 0, 0, 12));
    private static final BlendMode alpha = new BlendMode(BlendMode.Function.ADD, BlendMode.Factor.SRC_ALPHA, BlendMode.Factor.INV_SRC_ALPHA,
							 BlendMode.Function.ADD, BlendMode.Factor.ONE, BlendMode.Factor.INV_SRC_ALPHA);

    public static final Color EDGE = new Color(255, 220, 90, 230);
    public static final Color HIDEFILL = new Color(160, 170, 185, 150);
    public static final Color HIDEEDGE = new Color(235, 240, 250, 240);

    public final boolean filled;
    private final Model lines, fill;
    private final Pipe.Op lmat, fmat;

    private GobBox(Coord2d[][] polys, float h, boolean filled) {
	super(null, null);
	this.filled = filled;
	/* Lines: per polygon, the bottom and top rings and the corner posts. */
	List<float[]> lv = new ArrayList<>();
	List<float[]> tv = new ArrayList<>();
	for(Coord2d[] p : polys) {
	    int n = p.length;
	    if(n < 2)
		continue;
	    for(int i = 0; i < n; i++) {
		Coord2d a = p[i], b = p[(i + 1) % n];
		float ax = (float)a.x, ay = (float)-a.y, bx = (float)b.x, by = (float)-b.y;
		lv.add(new float[] {ax, ay, GROUND}); lv.add(new float[] {bx, by, GROUND});
		lv.add(new float[] {ax, ay, h}); lv.add(new float[] {bx, by, h});
		lv.add(new float[] {ax, ay, GROUND}); lv.add(new float[] {ax, ay, h});
		/* Side wall as two triangles. */
		tv.add(new float[] {ax, ay, GROUND}); tv.add(new float[] {bx, by, GROUND}); tv.add(new float[] {bx, by, h});
		tv.add(new float[] {ax, ay, GROUND}); tv.add(new float[] {bx, by, h}); tv.add(new float[] {ax, ay, h});
	    }
	    /* Top as a fan (obstacle shapes are convex). */
	    for(int i = 1; i < n - 1; i++) {
		tv.add(new float[] {(float)p[0].x, (float)-p[0].y, h});
		tv.add(new float[] {(float)p[i].x, (float)-p[i].y, h});
		tv.add(new float[] {(float)p[i + 1].x, (float)-p[i + 1].y, h});
	    }
	}
	this.lines = model(Model.Mode.LINES, lv);
	this.fill = filled ? model(Model.Mode.TRIANGLES, tv) : null;
	Color ec = filled ? HIDEEDGE : EDGE;
	/* Plain outlines are drawn over everything: a collision box is often
	 * smaller than the object's model (chests, barrels), so with depth
	 * testing the model would hide it. Filled boxes stand in for a model
	 * that isn't drawn, so they keep normal depth. */
	this.lmat = filled ?
	    Pipe.Op.compose(new Rendered.Order.Default(6000), FragColor.blend(alpha),
			    new States.LineWidth(2), new BaseColor(ec)) :
	    Pipe.Op.compose(new Rendered.Order.Default(6001), FragColor.blend(alpha), States.Depthtest.none, States.maskdepth,
			    new States.LineWidth(2), new BaseColor(ec));
	this.fmat = Pipe.Op.compose(new Rendered.Order.Default(6000), FragColor.blend(alpha),
				    new States.Facecull(States.Facecull.Mode.NONE), new BaseColor(HIDEFILL));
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
     * footprint box of its "neg" layer (barrels, chests and many other
     * small objects only have that). Empty if it has neither.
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
		polys.add(new Coord2d[] {
			Coord2d.of(a.x, a.y), Coord2d.of(b.x, a.y), Coord2d.of(b.x, b.y), Coord2d.of(a.x, b.y)});
	    }
	}
	return(polys);
    }

    /** A box for gob, or null if its resource has no collision shape (or isn't loaded). */
    public static GobBox of(Gob gob, boolean filled) {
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
	if(polys.isEmpty())
	    return(null);
	/* Height: tall enough to stand in for a building, low for small things. */
	double ext = 0;
	for(Coord2d[] p : polys)
	    for(Coord2d c : p) ext = Math.max(ext, Math.max(Math.abs(c.x), Math.abs(c.y)));
	float h = (float)Utils.clip(ext * 0.9, 3, filled ? 22 : 12);
	return(new GobBox(polys.toArray(new Coord2d[0][]), h, filled));
    }

    public void added(RenderTree.Slot slot) {
	if(fill != null)
	    slot.add(fill, fmat);
	slot.add(lines, lmat);
    }
}
