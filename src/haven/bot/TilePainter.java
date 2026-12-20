package haven.bot;

import haven.*;
import haven.render.*;
import java.util.*;

/*
 * Paints an area tile by tile on the map. Left-drag adds the tiles the
 * mouse passes over, right-drag removes them; holding Shift when the drag
 * starts fills the dragged rectangle instead. Each finished stroke goes to
 * the callback. Stays on (the map's clicks go here) until stop().
 */
public class TilePainter implements MapView.Grabber {
    public interface Stroke {
	void done(Set<Coord> tiles, boolean add);
    }

    private static MCache.OverlayInfo info(int r, int g, int b) {
	Material fill = new Material(new BaseColor(r, g, b, 90), States.maskdepth);
	Material edge = new Material(new BaseColor(r, g, b, 230), States.maskdepth);
	return(new MCache.OverlayInfo() {
		public Collection<String> tags() {return(Arrays.asList("show"));}
		public Material mat() {return(fill);}
		public Material omat() {return(edge);}
	    });
    }
    private static final MCache.OverlayInfo ADD = info(80, 230, 90), DEL = info(240, 70, 60);

    private final MapView map;
    private final Stroke cb;
    private final MapView.GrabXL xl;
    private final Set<Coord> stroke = new LinkedHashSet<>();
    private boolean add, rect, down = false;
    private Coord sc, last;
    private MCache.RectOverlay ol;
    private UI.Grab mgrab;
    private boolean stopped = false;

    public TilePainter(MapView map, Stroke cb) {
	this.map = map;
	this.cb = cb;
	this.xl = map.new GrabXL(this) {
		public boolean mmousewheel(Coord cc, int amount) {
		    return(false);
		}
	    };
	map.grab(xl);
    }

    /* Still painting (not stopped, and nothing else took the map's clicks)? */
    public boolean active() {
	return(!stopped && map.grabbing(xl));
    }

    private MCache map() {return(map.ui.sess.glob.map);}

    private static Coord tile(Coord mc) {
	return(mc.div(MCache.tilesz2));
    }

    private haven.Area shape() {
	int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE;
	for(Coord c : stroke) {
	    x1 = Math.min(x1, c.x); y1 = Math.min(y1, c.y);
	    x2 = Math.max(x2, c.x); y2 = Math.max(y2, c.y);
	}
	haven.Area r = haven.Area.corn(Coord.of(x1, y1), Coord.of(x2 + 1, y2 + 1));
	boolean[] m = new boolean[r.rsz()];
	for(Coord c : stroke)
	    m[r.ri(c)] = true;
	return(new ShapedArea(r.ul, r.br, m));
    }

    private void show() {
	if(stroke.isEmpty())
	    return;
	haven.Area s = shape();
	if(ol == null) {
	    ol = map().new RectOverlay(add ? ADD : DEL, s);
	    map().add(ol);
	} else {
	    ol.update(s);
	}
    }

    /* Tiles on the line from a to b, so a fast drag leaves no gaps. */
    private void line(Coord a, Coord b) {
	int n = Math.max(Math.abs(b.x - a.x), Math.abs(b.y - a.y));
	for(int i = 0; i <= n; i++) {
	    double t = (n == 0) ? 0 : ((double)i / n);
	    stroke.add(Coord.of((int)Math.round(a.x + ((b.x - a.x) * t)), (int)Math.round(a.y + ((b.y - a.y) * t))));
	}
    }

    private void to(Coord tc) {
	if(rect) {
	    stroke.clear();
	    for(Coord c : haven.Area.corn(Coord.of(Math.min(sc.x, tc.x), Math.min(sc.y, tc.y)), Coord.of(Math.max(sc.x, tc.x) + 1, Math.max(sc.y, tc.y) + 1)))
		stroke.add(c);
	} else {
	    line(last, tc);
	}
	last = tc;
	show();
    }

    public boolean mmousedown(Coord mc, int button) {
	if(stopped || down || ((button != 1) && (button != 3)))
	    return(false);
	down = true;
	add = (button == 1);
	rect = (map.ui.modflags() & UI.MOD_SHIFT) != 0;
	sc = last = tile(mc);
	stroke.clear();
	stroke.add(sc);
	xl.mv = true;
	mgrab = map.ui.grabmouse(map);
	show();
	return(true);
    }

    public void mmousemove(Coord mc) {
	if(down)
	    to(tile(mc));
    }

    public boolean mmouseup(Coord mc, int button) {
	if(!down)
	    return(true);
	to(tile(mc));
	finish();
	Set<Coord> done = new LinkedHashSet<>(stroke);
	stroke.clear();
	if(!done.isEmpty())
	    cb.done(done, add);
	return(true);
    }

    public boolean mmousewheel(Coord mc, int amount) {
	return(false);
    }

    private void finish() {
	down = false;
	xl.mv = false;
	if(ol != null) {
	    map().remove(ol);
	    ol = null;
	}
	if(mgrab != null) {
	    mgrab.remove();
	    mgrab = null;
	}
    }

    public void stop() {
	if(stopped)
	    return;
	stopped = true;
	finish();
	map.release(xl);
    }
}
