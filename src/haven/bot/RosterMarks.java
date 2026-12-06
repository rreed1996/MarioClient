package haven.bot;

import haven.*;
import java.awt.Color;
import java.util.*;

/*
 * Herd scores in the Cattle Roster: each sheep and goat row gets its score and verdict at
 * the right of the name column, and rows to cull are tinted red. Also fills Herds.ranked
 * for the labels over the animals.
 */
public class RosterMarks extends Widget {
    private static final Color CULL = new Color(200, 40, 40, 90), KEEP = new Color(60, 170, 80, 45);
    private static final Text.Foundry fnd = new Text.Foundry(Text.sans.deriveFont(java.awt.Font.BOLD), 11).aa(true);
    private static double at = 0;
    private static int seen = -1;

    private final Window wnd;
    private final Map<Widget, Herds.Animal> rows = new HashMap<>();
    private final Map<String, Tex> texs = new HashMap<>();

    private RosterMarks(Window wnd) {
	super(wnd.sz);
	this.wnd = wnd;
    }

    private static Window roster(GameUI gui) {
	String title = GameFacts.s("win.roster");
	for(Window w : gui.children(Window.class)) {
	    if(title.equals(w.cap) && (w.parent != null))
		return(w);
	}
	return(null);
    }

    /* From BotManager.tick: adds the marks to an open roster and ranks it twice a second. */
    static void tick(GameUI gui, double dt) {
	at += dt;
	Window w = roster(gui);
	if((w == null) || !w.visible()) {
	    Herds.ranked = Collections.emptyMap();
	    return;
	}
	RosterMarks m = w.getchild(RosterMarks.class);
	if(m == null)
	    m = w.add(new RosterMarks(w), Coord.z);
	if((at < 0.5) && (seen == Herds.seq) && !m.rows.isEmpty())
	    return;
	at = 0;
	seen = Herds.seq;
	m.rank();
    }

    private void rank() {
	rows.clear();
	List<Herds.Animal> all = new ArrayList<>();
	for(Widget c : wnd.children(Widget.class)) {
	    Herds.Animal a = Herds.read(c);
	    if(a != null) {
		rows.put(c, a);
		all.add(a);
	    }
	}
	Herds.rank(all);
	Map<Object, Herds.Animal> by = new HashMap<>();
	for(Herds.Animal a : all)
	    by.put(a.id, a);
	Herds.ranked = by;
    }

    private Tex tex(String s, Color col) {
	return(texs.computeIfAbsent(s + col.getRGB(), k -> new TexI(Utils.outline2(fnd.render(s, col).img, Color.BLACK))));
    }

    /* Shown on screen: visible up to the window and inside its scrolling parent. */
    private boolean shown(Widget row) {
	for(Widget p = row; (p != null) && (p != wnd); p = p.parent) {
	    if(!p.visible())
		return(false);
	}
	Widget p = row.parent;
	return((p != null) && (row.c.y >= 0) && (row.c.y + row.sz.y <= p.sz.y));
    }

    /* Right edge of the name column, from the roster tab's own column list. */
    private static int nameright(Widget row) {
	for(Widget p = row.parent; p != null; p = p.parent) {
	    try {
		List<?> cols = (List<?>)p.getClass().getField(GameFacts.s("rf.cols")).get(null);
		Object c = cols.get(0);
		int x = c.getClass().getField(GameFacts.s("rf.colx")).getInt(c), w = c.getClass().getField(GameFacts.s("rf.colw")).getInt(c);
		return(x + w);
	    } catch(ReflectiveOperationException | RuntimeException e) {
	    }
	}
	return(UI.scale(200));
    }

    public static String verdict(Herds.Animal a) {
	String s = String.format("%.1f", a.score);
	return(a.verdict.tag.isEmpty() ? s : (s + " " + a.verdict.tag));
    }

    public static Color colour(Herds.Verdict v) {
	switch(v) {
	case CULL: return(new Color(255, 110, 100));
	case KEEP: return(new Color(140, 230, 140));
	default: return(new Color(220, 220, 225));
	}
    }

    public void draw(GOut g) {
	if(sz.x != wnd.sz.x || sz.y != wnd.sz.y)
	    resize(wnd.sz);
	Coord me = rootpos();
	for(Map.Entry<Widget, Herds.Animal> e : rows.entrySet()) {
	    Widget row = e.getKey();
	    Herds.Animal a = e.getValue();
	    if((row.parent == null) || !shown(row))
		continue;
	    Coord rc = row.rootpos().sub(me);
	    if(a.verdict == Herds.Verdict.CULL || a.verdict == Herds.Verdict.KEEP) {
		g.chcolor((a.verdict == Herds.Verdict.CULL) ? CULL : KEEP);
		g.frect(rc, row.sz);
		g.chcolor();
	    }
	    Tex t = tex(verdict(a), colour(a.verdict));
	    g.aimage(t, rc.add(nameright(row) - UI.scale(4), row.sz.y / 2), 1.0, 0.5);
	}
    }
}
