package haven;

import haven.render.*;
import java.awt.Color;
import java.nio.*;
import java.util.*;

/**
 * MarioClient: the area a bee hive or a mound bed works on, drawn on the
 * ground around it (owner; Nurgling shows the same circles). The game counts
 * a tile as inside only when the tile's center is within the radius (owner),
 * so the mark is the set of those tiles: filled see-through and outlined
 * along its edge, following the ground's height. Radii are Nurgling's
 * measurements: bee hive 150 units, mound bed 220 units (a tile is 11).
 * Options: GobView.beeradius, GobView.moundradius.
 */
public class RadiusMark extends Sprite {
    public static final String HIVE = haven.bot.GameFacts.s("obj.beehive"), MOUND = haven.bot.GameFacts.s("obj.moundbed");
    public static final double HIVER = 150, MOUNDR = 220;
    private static final float LIFT = 0.6f;
    private static final VertexArray.Layout fmt = new VertexArray.Layout(
	new VertexArray.Layout.Input(Homo3D.vertex, new VectorFormat(3, NumberFormat.FLOAT32), 0, 0, 12));
    private static final BlendMode alpha = new BlendMode(BlendMode.Function.ADD, BlendMode.Factor.SRC_ALPHA, BlendMode.Factor.INV_SRC_ALPHA,
							 BlendMode.Function.ADD, BlendMode.Factor.ONE, BlendMode.Factor.INV_SRC_ALPHA);

    private final Gob gob;
    private final double r;
    private final Pipe.Op fmat, lmat;
    private Collection<RenderTree.Slot> slots = new ArrayList<>();
    private Model fill, lines;
    private Coord2d builtat = null;

    public RadiusMark(Gob gob, double r, Color col) {
	super(gob, null);
	this.gob = gob;
	this.r = r;
	Pipe.Op noclick = p -> p.put(Clickable.slot, null);
	this.fmat = Pipe.Op.compose(new Rendered.Order.Default(5990), FragColor.blend(alpha), States.Depthtest.none, States.maskdepth,
				    new States.Facecull(States.Facecull.Mode.NONE), new BaseColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 38)), noclick);
	this.lmat = Pipe.Op.compose(new Rendered.Order.Default(5991), FragColor.blend(alpha), States.Depthtest.none, States.maskdepth,
				    new States.LineWidth(2), new BaseColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 220)), noclick);
    }

    /** The radius of the kind of object res is, or 0 if it has none. */
    public static double radius(String res) {
	if(HIVE.equals(res))
	    return(HIVER);
	if(MOUND.equals(res))
	    return(MOUNDR);
	return(0);
    }

    /** The mark for gob if its kind is shown, or null. */
    public static RadiusMark of(Gob gob) {
	String res = GobView.resname(gob);
	if(HIVE.equals(res) && GobView.beeradius)
	    return(new RadiusMark(gob, HIVER, new Color(255, 200, 60)));
	if(MOUND.equals(res) && GobView.moundradius)
	    return(new RadiusMark(gob, MOUNDR, new Color(80, 220, 90)));
	return(null);
    }

    /** Whether tile tc is inside the radius r around c: its center must be within it (owner). */
    public static boolean inside(Coord2d c, double r, Coord tc) {
	return(tc.mul(MCache.tilesz).add(MCache.tilesz.div(2)).dist(c) <= r);
    }

    /** The tiles inside the radius r around c. */
    public static Set<Coord> tiles(Coord2d c, double r) {
	Set<Coord> ret = new HashSet<>();
	Coord lo = c.sub(r, r).floor(MCache.tilesz), hi = c.add(r, r).floor(MCache.tilesz);
	for(int y = lo.y; y <= hi.y; y++) {
	    for(int x = lo.x; x <= hi.x; x++) {
		Coord tc = Coord.of(x, y);
		if(inside(c, r, tc))
		    ret.add(tc);
	    }
	}
	return(ret);
    }

    private boolean build() {
	Coord2d c = gob.rc;
	MCache map = gob.glob.map;
	double gz;
	Set<Coord> in = tiles(c, r);
	Map<Coord, Float> zs = new HashMap<>();
	try {
	    gz = map.getcz(c);
	    for(Coord tc : in) {
		for(Coord d : new Coord[] {Coord.z, Coord.of(1, 0), Coord.of(0, 1), Coord.of(1, 1)}) {
		    Coord k = tc.add(d);
		    if(!zs.containsKey(k))
			zs.put(k, (float)(map.getcz(k.mul(MCache.tilesz)) - gz));
		}
	    }
	} catch(Loading l) {
	    return(false);
	}
	List<float[]> tv = new ArrayList<>(), lv = new ArrayList<>();
	Coord[] cn = {Coord.z, Coord.of(1, 0), Coord.of(1, 1), Coord.of(0, 1)};
	for(Coord tc : in) {
	    float[][] p = new float[4][];
	    for(int i = 0; i < 4; i++) {
		Coord k = tc.add(cn[i]);
		Coord2d w = k.mul(MCache.tilesz);
		p[i] = new float[] {(float)(w.x - c.x), (float)-(w.y - c.y), zs.get(k) + LIFT};
	    }
	    tv.add(p[0]); tv.add(p[1]); tv.add(p[2]);
	    tv.add(p[0]); tv.add(p[2]); tv.add(p[3]);
	    /* Edges toward tiles outside: up, right, down, left. */
	    Coord[] nb = {tc.add(0, -1), tc.add(1, 0), tc.add(0, 1), tc.add(-1, 0)};
	    for(int i = 0; i < 4; i++) {
		if(!in.contains(nb[i])) {
		    lv.add(p[i]);
		    lv.add(p[(i + 1) % 4]);
		}
	    }
	}
	fill = tv.isEmpty() ? null : model(Model.Mode.TRIANGLES, tv);
	lines = lv.isEmpty() ? null : model(Model.Mode.LINES, lv);
	builtat = c;
	return(true);
    }

    private static Model model(Model.Mode mode, List<float[]> v) {
	ByteBuffer buf = ByteBuffer.allocate(v.size() * 12).order(ByteOrder.nativeOrder());
	for(float[] p : v)
	    buf.putFloat(p[0]).putFloat(p[1]).putFloat(p[2]);
	buf.flip();
	return(new Model(mode, new VertexArray(fmt, new VertexArray.Buffer(buf, DataBuffer.Usage.STATIC)), null));
    }

    private void addto(RenderTree.Slot slot) {
	if(fill != null)
	    slot.add(fill, fmat);
	if(lines != null)
	    slot.add(lines, lmat);
    }

    public void added(RenderTree.Slot slot) {
	/* Placed by the object's position only, not its turn: the tiles are the map's. */
	slot.ostate(Location.goback("gobx"));
	synchronized(this) {
	    slots.add(slot);
	    if(builtat != null)
		addto(slot);
	}
    }

    public void removed(RenderTree.Slot slot) {
	synchronized(this) {
	    slots.remove(slot);
	}
    }

    public boolean tick(double dt) {
	/* Built once the ground has loaded, and again if the object is moved. */
	if((builtat == null) || !builtat.equals(gob.rc)) {
	    synchronized(this) {
		if(build()) {
		    for(RenderTree.Slot s : slots) {
			s.clear();
			addto(s);
		    }
		}
	    }
	}
	return(false);
    }
}
