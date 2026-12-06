package haven;

import java.awt.Color;
import haven.render.*;
import haven.bot.GameFacts;
import haven.bot.Herds;
import haven.bot.RosterMarks;

/*
 * Herd score and verdict under a tamed animal's name, while the Cattle Roster is open.
 * The animal is matched to its row by the id on its roster tag.
 */
public class HerdLabel extends Sprite implements PView.Render2D {
    private static final Text.Foundry fnd = new Text.Foundry(Text.sans.deriveFont(java.awt.Font.BOLD), 11).aa(true);
    private final Gob gob;
    private String last = null;
    private Tex tex = null;

    public HerdLabel(Gob gob) {
	super(gob, null);
	this.gob = gob;
    }

    public static boolean animal(String res) {
	return((res != null) && res.startsWith(GameFacts.s("dir.kritter")));
    }

    private Object tagid() {
	return(tagid(gob));
    }

    /* The id on an animal's roster tag, or null if it has none (not in the roster). */
    public static Object tagid(Gob gob) {
	String tag = GameFacts.s("rf.tag");
	synchronized(gob) {
	    for(GAttrib a : gob.attr.values()) {
		if(a.getClass().getSimpleName().equals(tag)) {
		    try {
			return(a.getClass().getField(GameFacts.s("rf.id")).get(a));
		    } catch(ReflectiveOperationException e) {
			return(null);
		    }
		}
	    }
	}
	return(null);
    }

    public void draw(GOut g, Pipe state) {
	if(Herds.ranked.isEmpty())
	    return;
	Object id = tagid();
	Herds.Animal a = (id == null) ? null : Herds.ranked.get(id);
	if(a == null)
	    return;
	String s = RosterMarks.verdict(a);
	if(!s.equals(last)) {
	    if(tex != null)
		tex.dispose();
	    tex = new TexI(Utils.outline2(fnd.render(s, RosterMarks.colour(a.verdict)).img, Color.BLACK));
	    last = s;
	}
	/* The game draws the name at this height, one line down; this goes on the line below it. */
	Coord sc = Homo3D.obj2view(new Coord3f(0, 0, 25), state, Area.sized(g.sz())).round2();
	g.aimage(tex, sc.add(0, UI.scale(34)), 0.5, 0.0);
    }
}
