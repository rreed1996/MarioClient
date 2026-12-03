/*
 *  This file is part of the Haven & Hearth game client.
 *  Copyright (C) 2009 Fredrik Tolf <fredrik@dolda2000.com>, and
 *                     Björn Johannessen <johannessen.bjorn@gmail.com>
 *
 *  Redistribution and/or modification of this file is subject to the
 *  terms of the GNU Lesser General Public License, version 3, as
 *  published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  Other parts of this source tree adhere to other copying
 *  rights. Please see the file `COPYING' in the root directory of the
 *  source tree for details.
 *
 *  A copy the GNU Lesser General Public License is distributed along
 *  with the source tree of which this file is a part in the file
 *  `doc/LPGL-3'. If it is missing for any reason, please see the Free
 *  Software Foundation's website at <http://www.fsf.org/>, or write
 *  to the Free Software Foundation, Inc., 59 Temple Place, Suite 330,
 *  Boston, MA 02111-1307 USA
 */

package haven;

import java.awt.Color;
import java.util.*;

public class IMeter extends LayerMeter {
    public static final Coord off = UI.scale(22, 7);
    public static final Coord fsz = UI.scale(101, 24);
    public static final Coord msz = UI.scale(75, 10);
    public final Indir<Resource> bg;

    @RName("im")
    public static class $_ implements Factory {
	public Widget create(UI ui, Object[] args) {
	    Indir<Resource> bg = ui.sess.getresv(args[0]);
	    List<Meter> meters = decmeters(args, 1);
	    return(new IMeter(bg, meters));
	}
    }

    public IMeter(Indir<Resource> bg, List<Meter> meters) {
	super(Theme.on ? tsz : fsz);
	this.bg = bg;
	set(meters);
    }

    public void draw(GOut g) {
	if(Theme.on) {
	    try {
		tdraw(g, bg.get().name);
	    } catch(Loading l) {
	    }
	    return;
	}
	try {
	    Tex bg = this.bg.get().flayer(Resource.imgc).tex();
	    g.chcolor(0, 0, 0, 255);
	    g.frect(off, msz);
	    g.chcolor();
	    for(Meter m : meters) {
		int w = msz.x;
		w = (int)Math.ceil(w * m.a);
		g.chcolor(m.c);
		g.frect(off, new Coord(w, msz.y));
	    }
	    g.chcolor();
	    g.image(bg, Coord.z);
	} catch(Loading l) {
	}
    }

    /* ---------------------------------------------------------------- */
    /* MarioClient theme: slim flat bar with the name and numbers        */
    /* ---------------------------------------------------------------- */

    /** Size of a themed meter. */
    public static final Coord tsz = UI.scale(170, 17);
    private static final Text.Foundry tlf = new Text.Foundry(Theme.uifont, 11, Theme.TEXT).aa(true);
    private static final Color TRACK = new Color(12, 13, 15, 235);
    private String ttext = null;
    private Tex tlabel, tvalue;
    private boolean logged = false;

    /** Short names for the meters we know, by resource name. */
    private static String knownname(String res) {
	if(res.contains("hp")) return("Health");
	if(res.contains("stam")) return("Stamina");
	if(res.contains("nrj")) return("Energy");
	int p = res.lastIndexOf('/');
	String n = (p >= 0) ? res.substring(p + 1) : res;
	return(n.isEmpty() ? "?" : (Character.toUpperCase(n.charAt(0)) + n.substring(1)));
    }

    /** The tooltip as plain text, from its text parts (or raw strings), or null. */
    private String tiptext() {
	if(rawinfo == null)
	    return(null);
	StringBuilder buf = new StringBuilder();
	try {
	    for(ItemInfo inf : info()) {
		Text t = null;
		if(inf instanceof ItemInfo.Name) t = ((ItemInfo.Name)inf).str;
		else if(inf instanceof ItemInfo.AdHoc) t = ((ItemInfo.AdHoc)inf).str;
		if(t != null) {
		    if(buf.length() > 0) buf.append(' ');
		    buf.append(t.text);
		}
	    }
	} catch(Loading l) {
	    return(null);
	} catch(RuntimeException e) {
	}
	if(buf.length() == 0)
	    rawstrings(rawinfo.data, buf);
	String s = buf.toString().replaceAll("\\$\\w+\\[[^\\]]*\\]\\{([^}]*)\\}", "$1").trim();
	return(s.isEmpty() ? null : s);
    }

    private static void rawstrings(Object[] data, StringBuilder buf) {
	for(Object o : data) {
	    if(o instanceof String) {
		if(buf.length() > 0) buf.append(' ');
		buf.append((String)o);
	    } else if(o instanceof Object[]) {
		rawstrings((Object[])o, buf);
	    }
	}
    }

    /** Label and value to show: "Name: values" from the tooltip, else our name and a percentage. */
    private void tupdate(String res) {
	String tip = tiptext();
	String label, value;
	int colon = (tip == null) ? -1 : tip.indexOf(':');
	if(colon > 0) {
	    label = tip.substring(0, colon).trim();
	    value = tip.substring(colon + 1).trim().replaceAll("\\s*/\\s*", " / ");
	} else {
	    label = knownname(res);
	    value = meters.isEmpty() ? "" : String.format("%d%%", Math.round(meters.get(0).a * 100));
	}
	if(!logged && (tip != null)) {
	    /* One line per meter, so the tooltip formats can be checked in client.log. */
	    System.err.println("meter " + res + ": tooltip \"" + tip + "\"");
	    logged = true;
	}
	String key = label + "\0" + value;
	if(!key.equals(ttext)) {
	    ttext = key;
	    tlabel = tlf.render(label, Theme.TEXT).tex();
	    tvalue = tlf.render(value, Theme.TEXT).tex();
	}
    }

    /* Brightness of each pixel row of the fill: light top, darker bottom (glossy tube). */
    private static double shade(double f) {
	if(f < 0.18) return(1.45);
	if(f < 0.45) return(1.15 - (f - 0.18) * 0.5);
	if(f < 0.80) return(1.0);
	return(0.70);
    }

    private static Color shaded(Color c, double k, int a) {
	return(new Color(Utils.clip((int)(c.getRed() * k), 0, 255), Utils.clip((int)(c.getGreen() * k), 0, 255),
			 Utils.clip((int)(c.getBlue() * k), 0, 255), a));
    }

    /** Width of row y of the bar: the right end is cut at an angle (bottom shorter). */
    private int roww(int y) {
	int slant = sz.y - 2;
	return(sz.x - (int)Math.round((double)slant * (y + 1) / sz.y));
    }

    private void tdraw(GOut g, String res) {
	int h = sz.y, slant = h - 2;
	/* Track and fill, row by row so the angled end stays straight-edged. */
	for(int y = 1; y < h - 1; y++) {
	    int rw = roww(y) - 1;
	    g.chcolor(TRACK);
	    g.frect(Coord.of(1, y), Coord.of(rw - 1, 1));
	    double sh = shade((double)(y - 1) / (h - 2));
	    for(Meter m : meters) {
		int w = (int)Math.ceil((sz.x - 2) * Utils.clip(m.a, 0, 1));
		w = Math.min(w, rw - 1);
		if(w <= 0)
		    continue;
		g.chcolor(shaded(m.c, sh, 230));
		g.frect(Coord.of(1, y), Coord.of(w, 1));
	    }
	}
	/* Beveled steel edge: light top, dark bottom, the angled end in between. */
	int tr = roww(0) - 1, br = roww(h - 1) - 1;
	g.chcolor(Theme.EDGEOUT);
	g.line(Coord.of(0, 0), Coord.of(0, h - 1), 1);
	g.chcolor(Theme.EDGEHI);
	g.line(Coord.of(0, 0), Coord.of(tr, 0), 1);
	g.chcolor(Theme.EDGE);
	g.line(Coord.of(tr, 0), Coord.of(br, h - 1), 1);
	g.chcolor(Theme.EDGELO);
	g.line(Coord.of(0, h - 1), Coord.of(br, h - 1), 1);
	g.chcolor();
	tupdate(res);
	int ty = (h - tvalue.sz().y) / 2;
	int lx = UI.scale(5), vx = sz.x - slant / 2 - UI.scale(6) - tvalue.sz().x;
	g.chcolor(0, 0, 0, 200);
	g.image(tlabel, Coord.of(lx + 1, ty + 1));
	g.image(tvalue, Coord.of(vx + 1, ty + 1));
	g.chcolor();
	if(lx + tlabel.sz().x + UI.scale(6) <= vx)
	    g.image(tlabel, Coord.of(lx, ty));
	g.image(tvalue, Coord.of(vx, ty));
    }
}
