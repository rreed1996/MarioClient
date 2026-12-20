package haven.bot;

import haven.*;
import java.util.*;

/*
 * An area's tiles when it was painted tile by tile: the bounding rectangle
 * (ul, br) plus which of its tiles are painted. contains(), iteration and
 * area() only count painted tiles, so code asking "is this tile/object in the
 * area?" or walking "every tile of the area" follows the painted shape.
 * Rectangle math (overlap, margin, ri, rsz) still uses the bounding box.
 */
public class ShapedArea extends haven.Area {
    /* Painted tiles, row-major over the bounding box (index ri). */
    public final boolean[] on;

    public ShapedArea(Coord ul, Coord br, boolean[] on) {
	super(ul, br);
	if(on.length != rsz())
	    throw(new IllegalArgumentException("mask size"));
	this.on = on;
    }

    /* tiles cut down to mask, or tiles itself when mask is null (or doesn't fit). */
    public static haven.Area of(haven.Area tiles, boolean[] mask) {
	if((mask == null) || (mask.length != tiles.rsz()))
	    return(tiles);
	return(new ShapedArea(tiles.ul, tiles.br, mask));
    }

    public boolean contains(Coord c) {
	return(super.contains(c) && on[ri(c)]);
    }

    /* Is the whole of o painted? */
    public boolean contains(haven.Area o) {
	if(!super.contains(o))
	    return(false);
	for(Coord c : haven.Area.corn(o.ul, o.br)) {
	    if(!on[ri(c)])
		return(false);
	}
	return(true);
    }

    public int area() {
	int n = 0;
	for(boolean b : on)
	    if(b) n++;
	return(n);
    }

    public Coord closest(Coord p) {
	if(contains(p))
	    return(p);
	Coord best = null;
	long bd = Long.MAX_VALUE;
	for(Coord c : this) {
	    long dx = c.x - p.x, dy = c.y - p.y, d = (dx * dx) + (dy * dy);
	    if(d < bd) {bd = d; best = c;}
	}
	return((best != null) ? best : super.closest(p));
    }

    public Iterator<Coord> iterator() {
	List<Coord> l = new ArrayList<>();
	for(int y = ul.y; y < br.y; y++) {
	    for(int x = ul.x; x < br.x; x++) {
		if(on[(x - ul.x) + ((y - ul.y) * (br.x - ul.x))])
		    l.add(Coord.of(x, y));
	    }
	}
	return(l.iterator());
    }

    public int hashCode() {
	return((super.hashCode() * 31) + Arrays.hashCode(on));
    }

    public boolean equals(Object o) {
	if(!super.equals(o))
	    return(false);
	boolean[] oo = (o instanceof ShapedArea) ? ((ShapedArea)o).on : null;
	return((oo == null) ? false : Arrays.equals(on, oo));
    }

    /* Painted tiles split into rectangles that are fully painted: rows of runs merged downward. */
    public List<haven.Area> rects() {
	List<haven.Area> out = new ArrayList<>();
	int w = br.x - ul.x, h = br.y - ul.y;
	boolean[] used = new boolean[on.length];
	for(int y = 0; y < h; y++) {
	    for(int x = 0; x < w; x++) {
		int i = x + (y * w);
		if(!on[i] || used[i])
		    continue;
		int x2 = x;
		while((x2 + 1 < w) && on[(x2 + 1) + (y * w)] && !used[(x2 + 1) + (y * w)])
		    x2++;
		int y2 = y;
		down: while(y2 + 1 < h) {
		    for(int xx = x; xx <= x2; xx++) {
			int j = xx + ((y2 + 1) * w);
			if(!on[j] || used[j])
			    break down;
		    }
		    y2++;
		}
		for(int yy = y; yy <= y2; yy++)
		    for(int xx = x; xx <= x2; xx++)
			used[xx + (yy * w)] = true;
		out.add(haven.Area.corn(Coord.of(ul.x + x, ul.y + y), Coord.of(ul.x + x2 + 1, ul.y + y2 + 1)));
	    }
	}
	return(out);
    }

    /* rect cut down to shape's painted tiles (rect itself if shape is a plain rectangle). */
    public static haven.Area clip(haven.Area rect, haven.Area shape) {
	if(!(shape instanceof ShapedArea))
	    return(rect);
	boolean[] m = new boolean[rect.rsz()];
	for(Coord c : haven.Area.corn(rect.ul, rect.br))
	    m[rect.ri(c)] = shape.contains(c);
	return(new ShapedArea(rect.ul, rect.br, m));
    }

    /* Rectangles covering an area: its painted pieces, or the area itself. */
    public static List<haven.Area> rects(haven.Area a) {
	return((a instanceof ShapedArea) ? ((ShapedArea)a).rects() : Collections.singletonList(a));
    }

    /* Mask encoding for areas.txt: run lengths, alternating painted/unpainted, starting with painted. */
    public static String encode(boolean[] m) {
	if(m == null)
	    return("");
	StringBuilder b = new StringBuilder();
	boolean cur = true;
	int run = 0;
	for(boolean v : m) {
	    if(v == cur) {
		run++;
	    } else {
		b.append(run).append('.');
		cur = v;
		run = 1;
	    }
	}
	b.append(run);
	return(b.toString());
    }

    /* Decodes encode(); null if s is empty or doesn't make n tiles. */
    public static boolean[] decode(String s, int n) {
	if((s == null) || s.trim().isEmpty())
	    return(null);
	boolean[] m = new boolean[n];
	int i = 0;
	boolean cur = true;
	try {
	    for(String r : s.trim().split("\\.")) {
		int k = Integer.parseInt(r);
		for(int j = 0; j < k; j++)
		    m[i++] = cur;
		cur = !cur;
	    }
	} catch(RuntimeException e) {
	    return(null);
	}
	return((i == n) ? m : null);
    }
}
