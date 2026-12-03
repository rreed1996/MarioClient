package haven;

import java.awt.image.BufferedImage;
import java.util.*;
import haven.bot.*;

/**
 * MarioClient: the bot bar (owner: a screen to pick bots from, with icons;
 * laid out like Nurgling's). A HUD module with one steel button per
 * category; clicking one opens a row of that category's bots next to it.
 * Hovering a bot shows what it does. A bot that needs details (an area, an
 * item) opens a small Run box with its job filled in; the others start at
 * once. While a bot runs, a gear shows at the end of the bar: hover it to
 * see what it is doing, click it to stop. Right-click the bar in Edit HUD
 * mode to turn it between a column and a row.
 */
public class BotBar extends Widget implements HudModule.Orientable {
    private static final int BS = UI.scale(30), GAP = UI.scale(3);
    private boolean vertical = true;
    private final Map<IButton, BotCatalog.Cat> catbtns = new LinkedHashMap<>();
    private final IButton runbtn;
    private Popup popup = null;

    public BotBar() {
	super(Coord.z);
	for(BotCatalog.Cat cat : BotCatalog.cats) {
	    IButton[] b = {null};
	    b[0] = add(button(cat.icon, cat.title, () -> toggle(b[0])));
	    catbtns.put(b[0], cat);
	}
	BufferedImage[] gear = HudIcons.button("bot-running", BS), stop = HudIcons.button("bot-stop", BS);
	runbtn = add(new IButton(gear[0], stop[1], stop[2], () -> {
		    BotManager m = mgr();
		    if(m != null)
			m.stop();
		}) {
		public Object tooltip(Coord c, Widget prev) {
		    BotManager m = mgr();
		    String job = (m == null) ? null : m.currentjob();
		    if(job == null)
			return(null);
		    return(RichText.render(String.format("$b{Running:} %s\n%s\n$col[200,200,200]{Click to stop.}",
							 RichText.Parser.quote(job), RichText.Parser.quote(m.activity())), UI.scale(300)));
		}
	    });
	runbtn.hide();
	relayout();
    }

    private static IButton button(String icon, String tip, Runnable action) {
	BufferedImage[] im = HudIcons.button(icon, BS);
	IButton b = new IButton(im[0], im[1], im[2], action);
	b.settip(tip);
	return(b);
    }

    private BotManager mgr() {
	GameUI gui = getparent(GameUI.class);
	return((gui == null) ? null : BotManager.get(gui));
    }

    public void vertical(boolean v) {
	vertical = v;
	relayout();
	closepopup();
    }

    private void relayout() {
	int at = 0;
	for(Widget ch = child; ch != null; ch = ch.next) {
	    if(!ch.visible)
		continue;
	    ch.c = vertical ? Coord.of(0, at) : Coord.of(at, 0);
	    at += BS + GAP;
	}
	int len = Math.max(at - GAP, BS);
	resize(vertical ? Coord.of(BS, len) : Coord.of(len, BS));
    }

    public void tick(double dt) {
	super.tick(dt);
	BotManager m = mgr();
	boolean run = (m != null) && m.running();
	if(run != runbtn.visible) {
	    runbtn.show(run);
	    relayout();
	}
	if((popup != null) && (popup.parent == null))
	    popup = null;
    }

    public void destroy() {
	closepopup();
	super.destroy();
    }

    private void closepopup() {
	if(popup != null) {
	    popup.reqdestroy();
	    popup = null;
	}
    }

    /** Opens (or closes, if it is open) the row of bots for the category of button b. */
    private void toggle(IButton b) {
	BotCatalog.Cat cat = catbtns.get(b);
	boolean same = (popup != null) && (popup.cat == cat);
	closepopup();
	if(same || (cat == null))
	    return;
	GameUI gui = getparent(GameUI.class);
	if(gui == null)
	    return;
	popup = gui.add(new Popup(cat));
	popup.place(b.parentpos(gui), b.sz, gui.sz, vertical);
	popup.raise();
    }

    /** A steel strip with the bots of one category, next to the bar. */
    private class Popup extends Widget {
	final BotCatalog.Cat cat;
	private final int pad = UI.scale(4);

	Popup(BotCatalog.Cat cat) {
	    super(Coord.z);
	    this.cat = cat;
	    int at = 0;
	    List<BotCatalog.Entry> es = BotCatalog.of(cat.id);
	    for(BotCatalog.Entry e : es) {
		IButton b = add(button(e.icon, null, () -> pick(e)), vertical ? Coord.of(pad + at, pad) : Coord.of(pad, pad + at));
		b.tooltip = RichText.render(String.format("$b{%s}\n%s", RichText.Parser.quote(e.title), RichText.Parser.quote(e.desc)), UI.scale(260));
		at += BS + GAP;
	    }
	    int len = Math.max(at - GAP, BS) + (2 * pad);
	    resize(vertical ? Coord.of(len, BS + 2 * pad) : Coord.of(BS + 2 * pad, len));
	}

	/* Beside the category button: to the right of a column (left if there
	 * is no room), above a row (below if there is no room). */
	void place(Coord bc, Coord bsz, Coord scr, boolean col) {
	    Coord p;
	    if(col) {
		int x = bc.x + bsz.x + GAP;
		if(x + sz.x > scr.x)
		    x = bc.x - GAP - sz.x;
		p = Coord.of(x, bc.y - pad);
	    } else {
		int y = bc.y - GAP - sz.y;
		if(y < 0)
		    y = bc.y + bsz.y + GAP;
		p = Coord.of(bc.x - pad, y);
	    }
	    c = Coord.of(Utils.clip(p.x, 0, Math.max(scr.x - sz.x, 0)), Utils.clip(p.y, 0, Math.max(scr.y - sz.y, 0)));
	}

	public void draw(GOut g) {
	    Theme.panel(g, Coord.z, sz, Theme.BODY);
	    super.draw(g);
	}

	private void pick(BotCatalog.Entry e) {
	    BotManager m = mgr();
	    GameUI gui = getparent(GameUI.class);
	    closepopup();
	    if((m == null) || (gui == null))
		return;
	    if(e.open != null)
		e.open.accept(m);
	    else if(e.asks())
		BotRunWnd.open(gui, m, e);
	    else
		m.startjob(e.job);
	}
    }
}
