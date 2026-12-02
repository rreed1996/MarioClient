package haven.bot;

import haven.*;
import haven.render.*;
import java.awt.Color;
import java.util.*;

/**
 * Draws saved areas on the map as colored rectangles. Runs on the UI
 * thread from GameUI.tick(); refreshes about once a second, so areas
 * appear as their part of the map loads and follow edits immediately.
 */
public class AreaOverlays {
    private final GameUI gui;
    private final Areas areas;
    private final Locator lc;
    private final Map<Integer, MCache.RectOverlay> shown = new HashMap<>();
    private final Map<Integer, Color> shownc = new HashMap<>();
    public boolean enabled = Utils.getprefb("bot-showareas", true);
    private double last = 0;

    public AreaOverlays(GameUI gui, Areas areas, Locator lc) {
	this.gui = gui; this.areas = areas; this.lc = lc;
    }

    private static MCache.OverlayInfo info(Color c) {
	Material fill = new Material(new BaseColor(c.getRed(), c.getGreen(), c.getBlue(), 48), States.maskdepth);
	Material edge = new Material(new BaseColor(c.getRed(), c.getGreen(), c.getBlue(), 220), States.maskdepth);
	return(new MCache.OverlayInfo() {
		public Collection<String> tags() {return(Arrays.asList("show"));}
		public Material mat() {return(fill);}
		public Material omat() {return(edge);}
	    });
    }

    public void setenabled(boolean on) {
	enabled = on;
	Utils.setprefb("bot-showareas", on);
	last = 0;
    }

    public void tick(double dt) {
	double now = Utils.rtime();
	if(now - last < 1.0)
	    return;
	last = now;
	MCache map = gui.ui.sess.glob.map;
	Set<Integer> keep = new HashSet<>();
	if(enabled) {
	    for(Areas.Area a : areas.all()) {
		if(a.hidden)
		    continue;
		haven.Area t;
		try {
		    t = a.tiles(lc);
		} catch(Loading l) {
		    t = null;
		}
		if(t == null)
		    continue;
		keep.add(a.id);
		MCache.RectOverlay ol = shown.get(a.id);
		if((ol != null) && !a.color.equals(shownc.get(a.id))) {
		    map.remove(ol);
		    ol = null;
		}
		if(ol == null) {
		    ol = map.new RectOverlay(info(a.color), t);
		    map.add(ol);
		    shown.put(a.id, ol);
		    shownc.put(a.id, a.color);
		} else {
		    ol.update(t);
		}
	    }
	}
	for(Iterator<Map.Entry<Integer, MCache.RectOverlay>> i = shown.entrySet().iterator(); i.hasNext();) {
	    Map.Entry<Integer, MCache.RectOverlay> e = i.next();
	    if(!keep.contains(e.getKey())) {
		map.remove(e.getValue());
		shownc.remove(e.getKey());
		i.remove();
	    }
	}
    }

    public void clear() {
	MCache map = gui.ui.sess.glob.map;
	for(MCache.RectOverlay ol : shown.values())
	    map.remove(ol);
	shown.clear();
	shownc.clear();
    }
}
