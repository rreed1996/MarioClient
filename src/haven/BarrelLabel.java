package haven;

import java.awt.Color;
import java.util.*;
import haven.render.*;

/**
 * MarioClient: the name of what a barrel holds, written over it (owner;
 * Nurgling shows the same). A filled barrel carries a contents plaque, an
 * overlay whose resource is named after its contents, e.g.
 * gfx/terobjs/barrel-water; the part after "barrel-" is shown ("water").
 * Empty barrels show nothing. Option: GobView.barrellabels.
 */
public class BarrelLabel extends Sprite implements PView.Render2D {
    public static final String BARREL = haven.bot.GameFacts.s("obj.barrel");
    private static final Text.Foundry fnd = new Text.Foundry(Text.sans.deriveFont(java.awt.Font.BOLD), 11, Color.WHITE).aa(true);
    private static final Map<String, Tex> texs = new HashMap<>();

    private final Gob gob;

    public BarrelLabel(Gob gob) {
	super(gob, null);
	this.gob = gob;
    }

    public static boolean barrel(String res) {
	return(BARREL.equals(res));
    }

    /** What the barrel holds, from its contents plaque ("water", "seed wheat"), or null. */
    public static String contents(Gob gob) {
	synchronized(gob) {
	    for(Gob.Overlay ol : gob.ols) {
		if((ol.spr == null) || (ol.spr.res == null))
		    continue;
		String n = ol.spr.res.name;
		int i = n.lastIndexOf("barrel-");
		if(i >= 0)
		    return(n.substring(i + 7).replace('-', ' '));
		return(n.substring(n.lastIndexOf('/') + 1).replace('-', ' '));
	    }
	}
	return(null);
    }

    private static Tex tex(String text) {
	synchronized(texs) {
	    Tex t = texs.get(text);
	    if(t == null) {
		Text.Line l = fnd.render(text);
		/* A dark backing so it reads over any ground. */
		Coord sz = l.sz().add(UI.scale(6), UI.scale(2));
		java.awt.image.BufferedImage bi = TexI.mkbuf(sz);
		java.awt.Graphics2D g = bi.createGraphics();
		g.setColor(new Color(10, 10, 12, 190));
		g.fillRect(0, 0, sz.x, sz.y);
		g.drawImage(l.img, UI.scale(3), UI.scale(1), null);
		g.dispose();
		t = new TexI(bi);
		texs.put(text, t);
	    }
	    return(t);
	}
    }

    public void draw(GOut g, Pipe state) {
	if(!GobView.barrellabels)
	    return;
	String c = contents(gob);
	if(c == null)
	    return;
	Coord sc = Homo3D.obj2view(new Coord3f(0, 0, 14), state, Area.sized(g.sz())).round2();
	g.aimage(tex(c), sc, 0.5, 1.0);
    }
}
