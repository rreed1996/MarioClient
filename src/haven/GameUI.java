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

import java.util.*;
import java.util.function.*;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.awt.image.WritableRaster;
import java.awt.image.BufferedImage;
import haven.render.Location;
import static haven.Inventory.invsq;
import static haven.PType.*;

public class GameUI extends ConsoleHost implements Console.Directory, UI.Notice.Handler {
    private static final int blpw = UI.scale(142), brpw = UI.scale(142);
    public final String chrid, genus;
    public final long plid;
    private final Hidepanel ulpanel, umpanel, urpanel, blpanel, mapmenupanel, brpanel, menupanel;
    public Widget portrait;
    public MenuGrid menu;
    public MapView map;
    public GobIcon.Settings iconconf;
    public MiniMap mmap;
    public Fightview fv;
    private List<Widget> meters = new LinkedList<Widget>();
    private Text lastmsg;
    private double msgtime;
    private Window invwnd, equwnd, makewnd, srchwnd, iconwnd;
    private Coord makewndc = Utils.getprefc("makewndc", new Coord(400, 200));
    public Inventory maininv;
    public CharWnd chrwdg;
    public MapWnd mapfile;
    private Widget qqview;
    public BuddyWnd buddies;
    private final Zergwnd zerg;
    public HelpWnd help;
    public OptWnd opts;
    public Collection<DraggedItem> hand = new LinkedList<DraggedItem>();
    public WItem vhand;
    public ChatUI chat;
    public ChatUI.Channel syslog;
    public Progress prog = null;
    private boolean afk = false;
    public BeltSlot[] belt = new BeltSlot[144];
    public Belt beltwdg;
    public final Map<Integer, String> polowners = new HashMap<Integer, String>();
    public Bufflist buffs;

    public static abstract class BeltSlot {
	public final int idx;

	public BeltSlot(int idx) {
	    this.idx = idx;
	}

	public abstract void draw(GOut g);
	public abstract void use(MenuGrid.Interaction iact);
    }

    private static final OwnerContext.ClassResolver<ResBeltSlot> beltctxr = new OwnerContext.ClassResolver<ResBeltSlot>()
	.add(GameUI.class, slot -> slot.wdg())
	.add(Glob.class, slot -> slot.wdg().ui.sess.glob)
	.add(Session.class, slot -> slot.wdg().ui.sess);
    public class ResBeltSlot extends BeltSlot implements GSprite.Owner, RandomSource {
	public final ResData rdt;

	public ResBeltSlot(int idx, ResData rdt) {
	    super(idx);
	    this.rdt = rdt;
	}

	private GSprite spr = null;
	public GSprite spr() {
	    GSprite ret = this.spr;
	    if(ret == null)
		ret = this.spr = GSprite.create(this, rdt.res.get(), new MessageBuf(rdt.sdt));
	    return(ret);
	}

	public void draw(GOut g) {
	    try {
		spr().draw(g);
	    } catch(Loading l) {}
	}

	public void use(MenuGrid.Interaction iact) {
	    Object[] args = {idx, iact.btn, iact.modflags};
	    if(iact.mc != null) {
		args = Utils.extend(args, iact.mc.floor(OCache.posres));
		if(iact.click != null)
		    args = Utils.extend(args, iact.click.clickargs());
	    }
	    GameUI.this.wdgmsg("belt", args);
	}

	public Resource getres() {return(rdt.res.get());}
	public Random mkrandoom() {return(new Random(System.identityHashCode(this)));}
	public <T> T context(Class<T> cl) {return(beltctxr.context(cl, this));}
	private GameUI wdg() {return(GameUI.this);}
    }

    public static class PagBeltSlot extends BeltSlot {
	public final MenuGrid.Pagina pag;

	public PagBeltSlot(int idx, MenuGrid.Pagina pag) {
	    super(idx);
	    this.pag = pag;
	}

	public void draw(GOut g) {
	    try {
		MenuGrid.PagButton btn = pag.button();
		btn.draw(g, btn.spr());
	    } catch(Loading l) {
	    }
	}

	public void use(MenuGrid.Interaction iact) {
	    try {
		pag.scm.use(pag.button(), iact, false);
	    } catch(Loading l) {
	    }
	}

	public static MenuGrid.Pagina resolve(MenuGrid scm, Indir<Resource> resid) {
	    Resource res = resid.get();
	    Resource.AButton act = res.layer(Resource.action);
	    /* XXX: This is quite a hack. Is there a better way? */
	    if((act != null) && (act.ad.length == 0))
		return(scm.paginafor(res.indir()));
	    return(scm.paginafor(resid));
	}
    }

    /*
     * MarioClient: bots dragged from the bot bar onto hotbar slots, kept by
     * the client per character (haven.bot.BeltBots), since the server only
     * keeps its own actions. A slot shows its server action if it has one,
     * else its bot.
     */
    private Map<Integer, String> botbelt = null;

    private Map<Integer, String> botbelt() {
	if(botbelt == null)
	    botbelt = haven.bot.BeltBots.load(chrid);
	return(botbelt);
    }

    private final Map<Integer, BotBeltSlot> botslots = new HashMap<>();

    /** What hotbar slot i holds: the server's action, else a bot put there, else null. */
    public BeltSlot beltat(int i) {
	if(belt[i] != null)
	    return(belt[i]);
	String id = botbelt().get(i);
	if(id == null)
	    return(null);
	BotBeltSlot s = botslots.get(i);
	if((s == null) || !s.entry.equals(id))
	    botslots.put(i, s = new BotBeltSlot(i, id));
	return(s);
    }

    /** Puts bot bar entry id on hotbar slot i (null clears it). */
    public void setbeltbot(int i, String id) {
	if(id == null) {
	    if(botbelt().remove(i) == null)
		return;
	} else {
	    botbelt().put(i, id);
	}
	haven.bot.BeltBots.save(chrid, botbelt());
    }

    public class BotBeltSlot extends BeltSlot {
	public final String entry;
	private Tex tex = null;
	private String texkey = null;

	public BotBeltSlot(int idx, String entry) {
	    super(idx);
	    this.entry = entry;
	}

	public void draw(GOut g) {
	    haven.bot.BotCatalog.Entry e = haven.bot.BotCatalog.byid(entry);
	    String icon = (e == null) ? "bot-stop" : e.icon;
	    String key = icon + "/" + g.sz().x;
	    if(!key.equals(texkey)) {
		tex = new TexI(HudIcons.get(icon, Math.max(g.sz().x, 8)));
		texkey = key;
	    }
	    g.image(tex, Coord.z);
	}

	public void use(MenuGrid.Interaction iact) {
	    haven.bot.BotCatalog.Entry e = haven.bot.BotCatalog.byid(entry);
	    if(e == null) {
		haven.bot.BotManager.get(GameUI.this).log("That bot isn't on the bot bar any more (right-click the slot to clear it)");
		return;
	    }
	    BotBar.run(GameUI.this, e);
	}
    }

    /* XXX: Remove me */
    public BeltSlot mkbeltslot(int idx, ResData rdt) {
	Resource res = rdt.res.get();
	Resource.AButton act = res.layer(Resource.action);
	if(act != null) {
	    if(act.ad.length == 0)
		return(new PagBeltSlot(idx, menu.paginafor(res.indir())));
	    return(new PagBeltSlot(idx, menu.paginafor(rdt.res)));
	}
	return(new ResBeltSlot(idx, rdt));
    }

    public abstract class Belt extends Widget implements DTarget, DropTarget, HudModule.Orientable {
	private final Coord hsz;
	/* Slots run downward instead of across (themed HUD only). */
	protected boolean vertical = false;

	public Belt(Coord sz) {
	    super(sz);
	    this.hsz = sz;
	}

	public void vertical(boolean v) {
	    if(!Theme.on)
		return;
	    vertical = v;
	    resize(v ? Coord.of(hsz.y, hsz.x) : hsz);
	}

	public void act(int idx, MenuGrid.Interaction iact) {
	    BeltSlot s = beltat(idx);
	    if(s != null)
		s.use(iact);
	}

	public void keyact(int slot) {
	    if(map != null) {
		BeltSlot si = beltat(slot);
		Coord mvc = map.rootxlate(ui.mc);
		if(mvc.isect(Coord.z, map.sz)) {
		    map.new Hittest(mvc) {
			    protected void hit(Coord pc, Coord2d mc, ClickData inf) {
				act(slot, new MenuGrid.Interaction(1, ui.modflags(), mc, inf));
			    }
			    
			    protected void nohit(Coord pc) {
				act(slot, new MenuGrid.Interaction(1, ui.modflags()));
			    }
			}.run();
		}
	    }
	}

	public abstract int beltslot(Coord c);

	public boolean mousedown(MouseDownEvent ev) {
	    int slot = beltslot(ev.c);
	    if(slot != -1) {
		if(ev.b == 1)
		    act(slot, new MenuGrid.Interaction(1, ui.modflags()));
		if(ev.b == 3) {
		    /* A bot put here by us is cleared here; the rest by the server. */
		    if((belt[slot] == null) && (beltat(slot) != null))
			setbeltbot(slot, null);
		    else
			GameUI.this.wdgmsg("setbelt", slot, null);
		}
		return(true);
	    }
	    return(super.mousedown(ev));
	}

	public boolean drop(Coord c, Coord ul) {
	    int slot = beltslot(c);
	    if(slot != -1) {
		GameUI.this.wdgmsg("setbelt", slot, 0);
		return(true);
	    }
	    return(false);
	}

	public boolean iteminteract(Coord c, Coord ul) {return(false);}

	public boolean dropthing(Coord c, Object thing) {
	    int slot = beltslot(c);
	    if(slot != -1) {
		if(thing instanceof haven.bot.BotCatalog.Entry) {
		    /* A bot dragged from the bot bar: kept by the client, in an
		     * empty slot only (a game action there would hide it). */
		    if(belt[slot] != null) {
			haven.bot.BotManager.get(GameUI.this).log("That hotbar slot is in use; right-click it to clear it first");
			return(true);
		    }
		    setbeltbot(slot, ((haven.bot.BotCatalog.Entry)thing).id);
		    return(true);
		}
		if(thing instanceof MenuGrid.Pagina) {
		    MenuGrid.Pagina pag = (MenuGrid.Pagina)thing;
		    try {
			if(pag.id instanceof Indir)
			    GameUI.this.wdgmsg("setbelt", slot, "res", pag.res().name);
			else
			    GameUI.this.wdgmsg("setbelt", slot, "pag", pag.id);
		    } catch(Loading l) {
		    }
		    return(true);
		}
	    }
	    return(false);
	}
    }
    
    @RName("gameui")
    public static class $_ implements Factory {
	public Widget create(UI ui, Object[] args) {
	    String chrid = (String)args[0];
	    long plid = Utils.uiv(args[1]);
	    String genus = "";
	    if(args.length > 2)
		genus = (String)args[2];
	    return(new GameUI(chrid, plid, genus));
	}
    }
    
    private final Coord minimapc;
    private final Coord menugridc;
    public GameUI(String chrid, long plid, String genus) {
	this.chrid = chrid;
	this.plid = plid;
	this.genus = genus;
	setcanfocus(true);
	setfocusctl(true);
	if(themedhud) {
	    /* Added to its HudModule by buildhud(). */
	    chat = new ChatUI();
	    chat.hudded = true;
	} else {
	    chat = add(new ChatUI());
	}
	chat.show(Utils.getprefb("chatvis", true));
	/* With the themed HUD the belt is only added later, into its HudModule. */
	if(beltwdg.parent != null)
	    beltwdg.raise();
	blpanel = add(new Hidepanel("gui-bl", null, new Coord(-1,  1)) {
		public void move(double a) {
		    super.move(a);
		    mapmenupanel.move();
		}
	    });
	mapmenupanel = add(new Hidepanel("mapmenu", new Indir<Coord>() {
		public Coord get() {
		    return(new Coord(0, Math.min(blpanel.c.y - mapmenupanel.sz.y + UI.scale(33), GameUI.this.sz.y - mapmenupanel.sz.y)));
		}
	    }, new Coord(-1, 0)));
	brpanel = add(new Hidepanel("gui-br", null, new Coord( 1,  1)) {
		public void move(double a) {
		    super.move(a);
		    menupanel.move();
		}
	    });
	menupanel = add(new Hidepanel("menu", new Indir<Coord>() {
		public Coord get() {
		    return(new Coord(GameUI.this.sz.x, Math.min(brpanel.c.y - UI.scale(79), GameUI.this.sz.y - menupanel.sz.y)));
		}
	    }, new Coord(1, 0)));
	ulpanel = add(new Hidepanel("gui-ul", null, new Coord(-1, -1)));
	umpanel = add(new Hidepanel("gui-um", null, new Coord( 0, -1)));
	urpanel = add(new Hidepanel("gui-ur", null, new Coord( 1, -1)));
	if(themedhud) {
	    minimapc = Coord.z;
	    menugridc = Coord.z;
	    buildhud();
	} else {
	mapmenupanel.add(new MapMenu(), 0, 0);
	blpanel.add(new Img(Resource.loadtex("gfx/hud/blframe")), 0, 0);
	minimapc = new Coord(UI.scale(4), UI.scale(34));
	Tex rbtnbg = Resource.loadtex("gfx/hud/csearch-bg");
	Img brframe = brpanel.add(new Img(Resource.loadtex("gfx/hud/brframe")), rbtnbg.sz().x - UI.scale(22), 0);
	menugridc = brframe.c.add(UI.scale(20), UI.scale(34));
	Img rbtnimg = brpanel.add(new Img(rbtnbg), 0, brpanel.sz.y - rbtnbg.sz().y);
	menupanel.add(new MainMenu(), 0, 0);
	menubuttons(rbtnimg);
	foldbuttons();
	portrait = ulpanel.add(Frame.with(new Avaview(Avaview.dasz, plid, "avacam"), false), UI.scale(10, 10));
	buffs = ulpanel.add(new Bufflist(), portrait.c.x + portrait.sz.x + UI.scale(10), portrait.c.y + ((IMeter.fsz.y + UI.scale(2)) * 2) + UI.scale(5 - 2));
	ulpanel.add(new Button(portrait.sz.x, "Bots", () -> haven.bot.BotManager.get(this).openwindow()), portrait.c.x, portrait.c.y + portrait.sz.y + UI.scale(5));
	umpanel.add(new Cal(), Coord.z);
	}
	syslog = chat.add(new ChatUI.Log("System"));
	opts = add(new OptWnd());
	opts.hide();
	zerg = add(new Zergwnd(), Utils.getprefc("wndc-zerg", UI.scale(new Coord(187, 50))));
	zerg.hide();
    }

    public void destroy() {
	haven.bot.BotManager.shutdown(this);
	super.destroy();
    }

    protected void attached() {
	iconconf = loadiconconf();
	super.attached();
	haven.bot.BotManager.get(this); /* starts the bot scheduler */
    }

    /* ---------------------------------------------------------------- */
    /* MarioClient movable HUD (used when the UI theme is on)            */
    /* ---------------------------------------------------------------- */

    public final boolean themedhud = Theme.on;
    public final List<HudModule> hudmods = new ArrayList<>();
    private HudModule hmap, hmapbtn, hmenu, hmainbtn, hchar, hbuffs, hcal, hbelt, hfight, hchat, hbelt2, hbelt3, hbeltinv, hbots;
    private Coord chatdefsz;
    private Widget charbox;

    private HudModule hudmod(String id, String title, boolean framed, double fx, double fy,
			     java.util.function.Function<HudModule, Coord> defpos) {
	HudModule m = add(new HudModule(id, title, framed, fx, fy));
	m.defpos = defpos;
	hudmods.add(m);
	return(m);
    }

    private void buildhud() {
	HudModule.editing = false;
	int gap = UI.scale(4);
	hmap = hudmod("minimap", "Minimap", true, 0, 1, m -> Coord.of(0, sz.y - m.sz.y))
	    .resizable(UI.scale(Coord.of(100, 100)), UI.scale(Coord.of(700, 700)));
	/* Map buttons stick to the minimap: slid along its edges, resized by button size. */
	hmapbtn = hudmod("mapbuttons", "Map buttons", true, 0, 1, null).attach(hmap, HudModule.TOP, 0, UI.scale(2));
	hmapbtn.rescalable(UI.scale(24), UI.scale(16), UI.scale(48), s -> hmapbtn.set(new MapBar(s)));
	hmenu = hudmod("menugrid", "Action menu", true, 1, 1, m -> sz.sub(m.sz));
	hmainbtn = hudmod("mainbuttons", "Main buttons", true, 1, 1, m -> nextto(m, hmenu, gap, true));
	hmainbtn.set(new MainBar());
	hchar = hudmod("character", "Character", false, 0, 0, m -> Coord.z);
	charbox = new Widget(Coord.z);
	portrait = charbox.add(Frame.with(new Avaview(Avaview.dasz, plid, "avacam"), false), UI.scale(10, 10));
	charbox.add(new Button(portrait.sz.x, "Bots", () -> haven.bot.BotManager.get(this).openwindow()), portrait.c.x, portrait.c.y + portrait.sz.y + UI.scale(5));
	charbox.pack();
	hchar.set(charbox);
	hbuffs = hudmod("buffs", "Buffs", false, 0, 0, m -> Coord.of(hchar.c.x + portrait.c.x + portrait.sz.x + UI.scale(4),
								   hchar.c.y + Math.max(meterbottom, portrait.c.y) + UI.scale(3)));
	buffs = hbuffs.set(new Bufflist());
	hcal = hudmod("calendar", "Calendar", false, 0.5, 0, m -> Coord.of((sz.x - m.sz.x) / 2, 0));
	hcal.set(new Cal());
	hfight = hudmod("fight", "Combat", false, 1, 0, m -> Coord.of(sz.x - m.sz.x, 0));
	hbelt = hudmod("belt", "Hotbar", false, 0.5, 1, m -> Coord.of(blpw + UI.scale(10), sz.y - m.sz.y - UI.scale(5)));
	hbelt.set(beltwdg);
	/* Extra hotbars, off until switched on in Edit HUD: by default to the
	 * right of the main one, the third above the second. */
	hbelt2 = hudmod("belt2", "Hotbar 2", false, 0.5, 1, m -> Coord.of(hbelt.c.x + hbelt.sz.x + gap, hbelt.c.y));
	hbelt2.set(new ExtraBelt(2));
	hbelt2.enable(Utils.getprefb("hud-belt2-on", false));
	hbelt3 = hudmod("belt3", "Hotbar 3", false, 0.5, 1, m -> Coord.of(hbelt2.c.x, hbelt2.c.y - m.sz.y - gap));
	hbelt3.set(new ExtraBelt(3));
	hbelt3.enable(Utils.getprefb("hud-belt3-on", false));
	/* The equipped belt's contents as one line of slots (owner), by default
	 * just above the hotbar, left end. */
	hbeltinv = hudmod("beltinv", "Belt", false, 0.5, 1, m -> Coord.of(hbelt.c.x, hbelt.c.y - m.sz.y - gap));
	hbeltinv.set(new BeltLine());
	/* The bot bar (owner; like Nurgling's): a column of category buttons at
	 * the left edge, middle. */
	hbots = hudmod("bots", "Bots", false, 0, 0.5, m -> Coord.of(0, (sz.y - m.sz.y) / 2)).vertdefault(true);
	hbots.set(new BotBar());
	/* Chat: by default just above the hotbar, right of the minimap. */
	chatdefsz = Coord.of(UI.scale(480), UI.scale(Math.max(111, Utils.getprefi("chatsize", 111))));
	hchat = hudmod("chat", "Chat", false, 0, 1, m -> Coord.of(hmap.c.x + hmap.sz.x + gap, hbelt.c.y - m.sz.y - gap))
	    .resizable(UI.scale(Coord.of(250, 111)), UI.scale(Coord.of(1600, 1000)));
	chat.resize(hchat.savedsize(chatdefsz));
	hchat.set(chat);
    }

    /**
     * Default spot for module m attached to module to: just above it
     * (below if there is no room above), aligned to its left edge, or to
     * its right edge if right is set.
     */
    private static Coord nextto(HudModule m, HudModule to, int gap, boolean right) {
	int x = right ? (to.c.x + to.sz.x - m.sz.x) : to.c.x;
	int y = to.c.y - m.sz.y - gap;
	if(y < 0)
	    y = to.c.y + to.sz.y + gap;
	return(Coord.of(x, y));
    }

    private void setbelt(Belt nb) {
	if(themedhud) {
	    beltwdg = hbelt.set(nb);
	} else {
	    beltwdg.destroy();
	    beltwdg = add(nb);
	}
	resize(sz);
    }

    /** Enters/leaves HUD edit mode (drag modules around, resize the minimap). */
    private HudEditWnd hudedit = null;
    public void edithud(boolean on) {
	if(!themedhud) {
	    error("The movable HUD needs the MarioClient UI theme (Options > Interface settings).");
	    return;
	}
	HudModule.editing = on;
	if(on) {
	    for(HudModule m : hudmods) {
		if(!m.enabled)
		    continue;
		m.show();
		m.raise();
	    }
	    if((hudedit == null) || (hudedit.parent == null))
		hudedit = add(new HudEditWnd(), Utils.getprefc("wndc-hudedit", UI.scale(300, 120)));
	    hudedit.raise();
	} else if(hudedit != null) {
	    Utils.setprefc("wndc-hudedit", hudedit.c);
	    hudedit.reqdestroy();
	    hudedit = null;
	}
    }

    public void resethud() {
	for(HudModule m : hudmods)
	    m.reset((m == hmap) ? UI.scale(new Coord(133, 133)) : (m == hchat) ? chatdefsz : null);
    }

    /**
     * Themed HUD: the character's meters as one tight column against the
     * portrait, each bar a little shorter than the one above. Other kinds of
     * meter widgets follow below the column.
     */
    private static final int METERGAP = UI.scale(2), METERSTEP = UI.scale(12);
    private void stackmeters() {
	int x = portrait.c.x + portrait.sz.x + UI.scale(4), y = portrait.c.y, i = 0;
	for(Widget m : meters) {
	    if(m instanceof IMeter) {
		m.resize(Coord.of(IMeter.tsz.x - (i++ * METERSTEP), IMeter.tsz.y));
		m.c = Coord.of(x, y);
		y += m.sz.y + METERGAP;
	    }
	}
	for(Widget m : meters) {
	    if(!(m instanceof IMeter)) {
		m.c = Coord.of(x, y);
		y += m.sz.y + METERGAP;
	    }
	}
	meterbottom = y;
	charbox.pack();
	/* The column can grow (riding adds two bars) without the character box
	 * changing size, so move the buffs below it explicitly. */
	if(hbuffs != null)
	    hbuffs.place();
    }
    private int meterbottom = 0;

    /** Switches extra hotbar n (2 or 3) on or off, and remembers it. */
    private void setxbelt(int n, boolean on) {
	HudModule m = (n == 2) ? hbelt2 : hbelt3;
	if(m == null)
	    return;
	m.enable(on);
	if(on)
	    m.raise();
	Utils.setprefb("hud-belt" + n + "-on", on);
    }

    private class HudEditWnd extends Window {
	HudEditWnd() {
	    super(Coord.z, "Edit HUD", true);
	    Widget prev = add(new Label("Drag HUD pieces to move them; they snap to screen edges."), 0, 0);
	    prev = add(new Label("Drag the bottom-right corner of the minimap, chat or map buttons to resize them."), prev.pos("bl").adds(0, 2));
	    prev = add(new Label("Right-click the main buttons or the hotbar to turn them vertical or back."), prev.pos("bl").adds(0, 2));
	    prev = add(new Label("Map buttons stay on the minimap's edges: drag them along or around a corner."), prev.pos("bl").adds(0, 2));
	    prev = add(new Label("Positions adapt to any screen size."), prev.pos("bl").adds(0, 2));
	    for(int n = 2; n <= 3; n++) {
		final int bn = n;
		HudModule m = (n == 2) ? hbelt2 : hbelt3;
		CheckBox cb = new CheckBox(String.format("Show hotbar %d (%s+1 to 0, scroll it to change page)", n, (n == 2) ? "Shift" : "Ctrl"));
		cb.a = (m != null) && m.enabled;
		cb.changed(on -> setxbelt(bn, on));
		prev = add(cb, prev.pos("bl").adds(0, (n == 2) ? 8 : 2));
	    }
	    Widget r = add(new Button(UI.scale(120), "Reset all", () -> resethud()), prev.pos("bl").adds(0, 10));
	    add(new Button(UI.scale(120), "Done", () -> edithud(false)), r.pos("ur").adds(UI.scale(10), 0));
	    pack();
	}
	public void wdgmsg(Widget sender, String msg, Object... args) {
	    if((sender == this) && (msg == "close")) {
		edithud(false);
		return;
	    }
	    super.wdgmsg(sender, msg, args);
	}
    }

    /** Square steel button images (s pixels) showing one of our own HudIcons. */
    private static BufferedImage[] iconbtns(String name, int s) {
	int margin = Math.max(UI.scale(4), s / 6);
	TexI ic = new TexI(HudIcons.get(name, s - margin));
	return(squarebtns(new TexI[] {ic, ic, ic, ic}, s, margin));
    }
    private static BufferedImage[] mainbtns(String name) {return(iconbtns(name, UI.scale(30)));}

    /**
     * Square steel button images with an icon fitted inside: states are
     * {up, down/on, hover, hover-on}. icons are the icon images per state.
     */
    private static BufferedImage[] squarebtns(TexI[] icons) {
	return(squarebtns(icons, UI.scale(30), UI.scale(6)));
    }

    private static BufferedImage[] squarebtns(TexI[] icons, int s, int margin) {
	int in = s - margin;
	BufferedImage[] ret = new BufferedImage[icons.length];
	for(int i = 0; i < icons.length; i++) {
	    boolean on = (i == 1) || (i == 3), hov = (i >= 2);
	    BufferedImage plate = on ?
		Theme.plate(s, s, hov ? Theme.CTRLHI : Theme.CTRL, Theme.CTRLDN, Color.WHITE) :
		Theme.plate(s, s, hov ? Theme.CTRLHI : Theme.CTRL, Theme.CTRLLO, hov ? Theme.EDGEHI : Theme.EDGE);
	    java.awt.Graphics2D g = plate.createGraphics();
	    g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
	    g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
	    BufferedImage ic = icons[i].back;
	    double sc = Math.min((double)in / ic.getWidth(), (double)in / ic.getHeight());
	    int w = (int)Math.round(ic.getWidth() * sc), h = (int)Math.round(ic.getHeight() * sc);
	    int o = on ? 1 : 0;
	    g.drawImage(ic, (s - w) / 2 + o, (s - h) / 2 + o, w, h, null);
	    g.dispose();
	    ret[i] = plate;
	}
	return(ret);
    }

    public static class HudCheck extends ICheckBox {
	private HudCheck(BufferedImage[] t, KeyBinding gkey, String tooltip) {
	    super(new TexI(t[0]), new TexI(t[1]), new TexI(t[2]), new TexI(t[3]));
	    if(gkey != null)
		setgkey(gkey);
	    settip(tooltip);
	}
    }

    /** A straight row (or, turned, column) of HUD buttons. */
    public static class HudRow extends Widget implements HudModule.Orientable {
	private boolean vertical = false;
	public HudRow() {super(Coord.z);}
	public <T extends Widget> T push(T w) {
	    add(w);
	    relayout();
	    return(w);
	}
	public void vertical(boolean v) {
	    vertical = v;
	    relayout();
	}
	private void relayout() {
	    int gap = UI.scale(3), across = 0, at = 0;
	    for(Widget ch = child; ch != null; ch = ch.next)
		across = Math.max(across, vertical ? ch.sz.x : ch.sz.y);
	    for(Widget ch = child; ch != null; ch = ch.next) {
		if(vertical) {
		    ch.c = Coord.of((across - ch.sz.x) / 2, at);
		    at += ch.sz.y + gap;
		} else {
		    ch.c = Coord.of(at, (across - ch.sz.y) / 2);
		    at += ch.sz.x + gap;
		}
	    }
	    pack();
	}
    }

    public class MainBar extends HudRow {
	public MainBar() {
	    push(new HudCheck(mainbtns("inventory"), kb_inv, "Inventory")).state(() -> wndstate(invwnd)).click(() -> togglewnd(invwnd));
	    push(new HudCheck(mainbtns("equipment"), kb_equ, "Equipment")).state(() -> wndstate(equwnd)).click(() -> togglewnd(equwnd));
	    push(new HudCheck(mainbtns("character"), kb_chr, "Character Sheet")).state(() -> wndstate(chrwdg)).click(() -> togglewnd(chrwdg));
	    push(new HudCheck(mainbtns("kin"), kb_bud, "Kith & Kin")).state(() -> wndstate(zerg)).click(() -> togglewnd(zerg));
	    push(new HudCheck(mainbtns("options"), kb_opt, "Options")).state(() -> wndstate(opts)).click(() -> togglewnd(opts));
	    BufferedImage[] s = mainbtns("search");
	    IButton srch = push(new IButton(s[0], s[1], s[2]) {
		    public void click() {
			if(srchwnd == null)
			    return;
			if(srchwnd.visible() && !srchwnd.hasfocus)
			    this.setfocus(srchwnd);
			else
			    togglewnd(srchwnd);
		    }
		});
	    srch.setgkey(kb_srch);
	    srch.settip("Search actions...");
	    /* Chat toggle, moved here from the stock hotbar artwork. Ctrl+C is
	     * handled in GameUI.keydown, so no key binding here. */
	    push(new HudCheck(mainbtns("chat"), null, "Chat (Ctrl+C)"))
		.state(() -> chat.targetshow)
		.click(() -> {
			if(chat.targetshow) {
			    chat.sshow(false);
			} else {
			    chat.sshow(true);
			    setfocus(chat);
			}
			Utils.setprefb("chatvis", chat.targetshow);
		    });
	}
    }

    /* Map overlays switched on from the map buttons; kept here so the
     * buttons can be rebuilt (resized) without losing their state. */
    private final Set<String> mapbarol = new HashSet<>();

    public class MapBar extends HudRow {
	private void toggleol(String tag) {
	    boolean a = !mapbarol.contains(tag);
	    if(a)
		mapbarol.add(tag);
	    else
		mapbarol.remove(tag);
	    if(map != null) {
		if(a)
		    map.enol(tag);
		else
		    map.disol(tag);
	    }
	}

	private HudCheck olbtn(String icon, int bsz, KeyBinding key, String tip, String tag) {
	    HudCheck b = new HudCheck(iconbtns(icon, bsz), key, tip);
	    b.state(() -> mapbarol.contains(tag)).click(() -> toggleol(tag));
	    return(b);
	}

	public MapBar(int bsz) {
	    push(olbtn("claim", bsz, kb_claim, "Display personal claims", "cplot"));
	    push(olbtn("village", bsz, kb_vil, "Display village claims", "vlg"));
	    push(olbtn("realm", bsz, kb_rlm, "Display provinces", "prov"));
	    push(new HudCheck(iconbtns("map", bsz), kb_map, "Map")).state(() -> wndstate(mapfile)).click(() -> {
		    togglewnd(mapfile);
		    if(mapfile != null)
			Utils.setprefb("wndvis-map", mapfile.visible());
		});
	    push(new HudCheck(iconbtns("icons", bsz), kb_ico, "Icon settings")).state(() -> wndstate(iconwnd)).click(() -> {
		    if(iconconf == null)
			return;
		    if(iconwnd == null) {
			iconwnd = new GobIcon.SettingsWindow(iconconf).reqclose(() -> {
			    if(iconwnd != null)
				iconwnd.reqdestroy();
			    iconwnd = null;
			});
			fitwdg(GameUI.this.add(iconwnd, Utils.getprefc("wndc-icon", new Coord(200, 200))));
		    } else {
			iconwnd.reqclose();
		    }
		});
	}
    }

    public static final KeyBinding kb_hudedit = KeyBinding.get("hud-edit", KeyMatch.forcode(KeyEvent.VK_H, KeyMatch.C | KeyMatch.S));

    public static final KeyBinding kb_srch = KeyBinding.get("scm-srch", KeyMatch.forchar('Z', KeyMatch.C));
    private void menubuttons(Widget bg) {
	brpanel.add(new MenuButton("csearch", kb_srch, "Search actions...") {
		public void click() {
		    if(srchwnd == null)
			return;
		    if(srchwnd.visible() && !srchwnd.hasfocus)
			this.setfocus(srchwnd);
		    else
			togglewnd(srchwnd);
		}
	    }, bg.c);
    }

    /* Ice cream */
    private final IButton[] fold_br = new IButton[4];
    private final IButton[] fold_bl = new IButton[4];
    private void updfold(boolean reset) {
	if(themedhud) {
	    /* The themed HUD has no fold buttons (foldbuttons() is never called). */
	    if(reset)
		resetui();
	    return;
	}
	int br;
	if(brpanel.tvis && menupanel.tvis)
	    br = 0;
	else if(brpanel.tvis && !menupanel.tvis)
	    br = 1;
	else if(!brpanel.tvis && !menupanel.tvis)
	    br = 2;
	else
	    br = 3;
	for(int i = 0; i < fold_br.length; i++)
	    fold_br[i].show(i == br);

	int bl;
	if(blpanel.tvis && mapmenupanel.tvis)
	    bl = 0;
	else if(blpanel.tvis && !mapmenupanel.tvis)
	    bl = 1;
	else if(!blpanel.tvis && !mapmenupanel.tvis)
	    bl = 2;
	else
	    bl = 3;
	for(int i = 0; i < fold_bl.length; i++)
	    fold_bl[i].show(i == bl);

	if(reset)
	    resetui();
    }

    private void foldbuttons() {
	final Tex rdnbg = Resource.loadtex("gfx/hud/rbtn-maindwn");
	final Tex rupbg = Resource.loadtex("gfx/hud/rbtn-upbg");
	fold_br[0] = new IButton("gfx/hud/rbtn-dwn", "", "-d", "-h") {
		public void draw(GOut g) {g.image(rdnbg, Coord.z); super.draw(g);}
		public void click() {
		    menupanel.cshow(false);
		    updfold(true);
		}
	    };
	fold_br[1] = new IButton("gfx/hud/rbtn-dwn", "", "-d", "-h") {
		public void draw(GOut g) {g.image(rdnbg, Coord.z); super.draw(g);}
		public void click() {
		    brpanel.cshow(false);
		    updfold(true);
		}
	    };
	fold_br[2] = new IButton("gfx/hud/rbtn-up", "", "-d", "-h") {
		public void draw(GOut g) {g.image(rupbg, Coord.z); super.draw(g);}
		public void click() {
		    menupanel.cshow(true);
		    updfold(true);
		}
		public void presize() {
		    this.c = parent.sz.sub(this.sz);
		}
	    };
	fold_br[3] = new IButton("gfx/hud/rbtn-dwn", "", "-d", "-h") {
		public void draw(GOut g) {g.image(rdnbg, Coord.z); super.draw(g);}
		public void click() {
		    brpanel.cshow(true);
		    updfold(true);
		}
	    };
	menupanel.add(fold_br[0], 0, 0);
	fold_br[0].lower();
	brpanel.adda(fold_br[1], brpanel.sz.x, UI.scale(32), 1, 1);
	adda(fold_br[2], 1, 1);
	fold_br[2].lower();
	menupanel.add(fold_br[3], 0, 0);
	fold_br[3].lower();

	final Tex ldnbg = Resource.loadtex("gfx/hud/lbtn-bgs");
	final Tex lupbg = Resource.loadtex("gfx/hud/lbtn-upbg");
	fold_bl[0] = new IButton("gfx/hud/lbtn-dwn", "", "-d", "-h") {
		public void click() {
		    mapmenupanel.cshow(false);
		    updfold(true);
		}
	    };
	fold_bl[1] = new IButton("gfx/hud/lbtn-dwn", "", "-d", "-h") {
		public void draw(GOut g) {g.image(ldnbg, Coord.z); super.draw(g);}
		public void click() {
		    blpanel.cshow(false);
		    updfold(true);
		}
	    };
	fold_bl[2] = new IButton("gfx/hud/lbtn-up", "", "-d", "-h") {
		public void draw(GOut g) {g.image(lupbg, Coord.z); super.draw(g);}
		public void click() {
		    mapmenupanel.cshow(true);
		    updfold(true);
		}
		public void presize() {
		    this.c = new Coord(0, parent.sz.y - sz.y);
		}
	    };
	fold_bl[3] = new IButton("gfx/hud/lbtn-dwn", "", "-d", "-h") {
		public void click() {
		    blpanel.cshow(true);
		    updfold(true);
		}
	    };
	mapmenupanel.add(fold_bl[0], 0, 0);
	blpanel.adda(fold_bl[1], 0, UI.scale(33), 0, 1);
	adda(fold_bl[2], 0, 1);
	fold_bl[2].lower();
	mapmenupanel.add(fold_bl[3], 0, 0);

	updfold(false);
    }

    protected void added() {
	resize(parent.sz);
	AutoRun.ingame(this);
	ui.cons.out = new java.io.PrintWriter(new java.io.Writer() {
		StringBuilder buf = new StringBuilder();
		
		public void write(char[] src, int off, int len) {
		    List<String> lines = new ArrayList<String>();
		    synchronized(this) {
			buf.append(src, off, len);
			int p;
			while((p = buf.indexOf("\n")) >= 0) {
			    String ln = buf.substring(0, p).replace("\t", "        ");
			    lines.add(ln);
			    buf.delete(0, p + 1);
			}
		    }
		    for(String ln : lines) {
			syslog.append(ln, Color.WHITE);
		    }
		}
		
		public void close() {}
		public void flush() {}
	    });
	Debug.log = ui.cons.out;
	opts.c = sz.sub(opts.sz).div(2);
    }

    public void dispose() {
	savewndpos();
	Debug.log = new java.io.PrintWriter(System.err);
	ui.cons.clearout();
	super.dispose();
    }
    
    public class Hidepanel extends Widget {
	public final String id;
	public final Coord g;
	public final Indir<Coord> base;
	public boolean tvis;
	private double cur;

	public Hidepanel(String id, Indir<Coord> base, Coord g) {
	    this.id = id;
	    this.base = base;
	    this.g = g;
	    cur = show(tvis = Utils.getprefb(id + "-visible", true))?0:1;
	}

	public <T extends Widget> T add(T child) {
	    super.add(child);
	    pack();
	    if(parent != null)
		move();
	    return(child);
	}

	public Coord base() {
	    if(base != null) return(base.get());
	    return(new Coord((g.x > 0)?parent.sz.x:(g.x < 0)?0:((parent.sz.x - this.sz.x) / 2),
			     (g.y > 0)?parent.sz.y:(g.y < 0)?0:((parent.sz.y - this.sz.y) / 2)));
	}

	public void move(double a) {
	    cur = a;
	    Coord c = new Coord(base());
	    if(g.x < 0)
		c.x -= (int)(sz.x * a);
	    else if(g.x > 0)
		c.x -= (int)(sz.x * (1 - a));
	    if(g.y < 0)
		c.y -= (int)(sz.y * a);
	    else if(g.y > 0)
		c.y -= (int)(sz.y * (1 - a));
	    this.c = c;
	}

	public void move() {
	    move(cur);
	}

	public void presize() {
	    move();
	}

	public void cresize(Widget ch) {
	    sz = contentsz();
	}

	public boolean mshow(final boolean vis) {
	    clearanims(Anim.class);
	    if(vis)
		show();
	    new NormAnim(0.25) {
		final double st = cur, f = vis?0:1;

		public void ntick(double a) {
		    if((a == 1.0) && !vis)
			hide();
		    move(st + (Utils.smoothstep(a) * (f - st)));
		}
	    };
	    tvis = vis;
	    updfold(false);
	    return(vis);
	}

	public boolean mshow() {
	    return(mshow(Utils.getprefb(id + "-visible", true)));
	}

	public boolean cshow(boolean vis) {
	    Utils.setprefb(id + "-visible", vis);
	    if(vis != tvis)
		mshow(vis);
	    return(vis);
	}

	public void cdestroy(Widget w) {
	    parent.cdestroy(w);
	}
    }

    public static class Hidewnd extends Window {
	public Hidewnd(Coord sz, String cap, boolean lg) {
	    super(sz, cap, lg);
	}

	public Hidewnd(Coord sz, String cap) {
	    super(sz, cap);
	}

	public void reqclose() {
	    hide();
	}
    }

    public static class Zergwnd extends Hidewnd {
	public final Tabs tabs = new Tabs(Coord.z, Coord.z, this);
	public final TButton kin;
	public final Collection<PTab<Category>> types = new ArrayList<>();

	public static class Category extends Widget {
	    public final String id;
	    public final List<Polity> pols = new ArrayList<>();
	    public final Widget cap;
	    public Widget sel = null;
	    private Coord polc = Coord.z;

	    public Category(String id, String name) {
		this.id = id;
		cap = add(new Img(CharWnd.catf.render(name).tex()));
	    }

	    public class Selector extends SDropBox<Polity, Widget> {
		public Selector() {
		    super(BuddyWnd.width, UI.scale(75), Polity.nmf.height());
		    for(Widget ch : Category.this.children()) {
			if((ch instanceof Polity) && ch.visible()) {
			    super.change((Polity)ch);
			    break;
			}
		    }
		}

		protected List<Polity> items() {return(pols);}
		protected Widget makeitem(Polity pol, int idx, Coord sz) {
		    return(TextItem.of(sz, Polity.nmf, () -> pol.name));
		}

		public void change(Polity pol) {
		    super.change(pol);
		    select(pol);
		}
	    }

	    private void updsel() {
		if(sel != null)
		    sel.destroy();
		if(pols.isEmpty()) {
		    sel = null;
		} else if(pols.size() == 1) {
		    sel = new Label(pols.get(0).name, Polity.nmf);
		} else {
		    sel = new Selector();
		}
		Coord c = cap.pos("bl").adds(0, 2);
		if(sel != null)
		    c = add(sel, c).pos("bl").adds(0, 5);
		if(!Utils.eq(c, polc)) {
		    polc = c;
		    for(Polity pol : pols)
			pol.move(polc);
		    pack();
		}
	    }

	    public void select(Polity sel) {
		for(Polity pol : pols)
		    pol.show(pol == sel);
		pack();
	    }

	    public void cresize(Widget ch) {
		pack();
	    }

	    public void addpol(Polity p) {
		pols.add(add(p));
		if(sel != null)
		    p.move(polc);
		select(p);
		updsel();
	    }

	    public void cdestroy(Widget w) {
		if(pols.contains(w)) {
		    pols.remove(w);
		    updsel();
		    if(pols.isEmpty()) {
			destroy();
		    } else {
			if(w.visible) {
			    if(pols.size() > 1)
				((Selector)sel).change(pols.get(0));
			    else
				pols.get(0).show(true);
			}
		    }
		}
	    }
	}

	class PTab<W extends Widget> extends Tabs.Tab {
	    public final W main;
	    public final TButton tb;

	    public PTab(W main, TButton tb) {
		tabs.super();
		this.main = main;
		this.tb = tb;
	    }

	    public void cdestroy(Widget w) {
		if(w == main) {
		    destroy();
		    tb.destroy();
		    Zergwnd.this.types.remove(this);
		    repack();
		    if(tabs.curtab == this) {
			tabs.showtab(kin.tab);
			repack();
		    }
		}
	    }

	    public void cresize(Widget ch) {
		repack();
	    }
	}

	class TButton extends IButton {
	    public final Resource.Image upimg;
	    public PTab tab = null;

	    TButton(String nm) {
		super("gfx/hud/buttons/" + nm, "u", "d", null);
		upimg = Resource.loadrimg("gfx/hud/buttons/" + nm + "u");
		Resource.Tooltip tt = upimg.getres().layer(Resource.tooltip);
		if(tt != null)
		    settip(tt.t);
	    }

	    public void click() {
		if(tab != null) {
		    tabs.showtab(tab);
		    repack();
		}
	    }

	    protected void depress() {
		ui.sfx(Button.clbtdown.stream());
	    }

	    protected void unpress() {
		ui.sfx(Button.clbtup.stream());
	    }
	}

	Zergwnd() {
	    super(Coord.z, "Kith & Kin", true);
	    kin = add(new TButton("kin"));
	    kin.tooltip = Text.render("Kin");
	}

	private void repack() {
	    tabs.indpack();
	    kin.move(Coord.of(0, tabs.curtab.contentsz().y + UI.scale(20)));
	    List<TButton> pbtns = new ArrayList<>();
	    for(Widget ch : children()) {
		if((ch instanceof TButton) && (ch != kin))
		    pbtns.add((TButton)ch);
	    }
	    pbtns.sort((a, b) -> a.upimg.z - b.upimg.z);
	    Widget lf = kin, prev = lf;
	    int x = 1;
	    for(TButton pbtn : pbtns) {
		if(x < 3) {
		    pbtn.move(prev.pos("ur").adds(10, 0));
		    prev = pbtn;
		    x++;
		} else {
		    pbtn.move(lf.pos("bl").adds(0, 10));
		    lf = prev = pbtn;
		    x = 0;
		}
	    }
	    this.pack();
	}

	public <W extends Widget> PTab<W> ntab(W ch, TButton tb) {
	    PTab<W> tab = add(new PTab<>(ch, tb), tabs.c);
	    tab.add(ch, Coord.z);
	    tb.tab = tab;
	    repack();
	    return(tab);
	}

	private PTab<Category> getptab(String name) {
	    PTab<Category> tab = null;
	    for(PTab<Category> cur : types) {
		if(Utils.eq(cur.main.id, name)) {
		    tab = cur;
		    break;
		}
	    }
	    if(tab == null) {
		TButton tb = add(new TButton(name));
		tab = ntab(new Category(name, tb.upimg.getres().flayer(Resource.tooltip).t), tb);
		types.add(tab);
	    }
	    return(tab);
	}

	public void addpol(Polity p) {
	    getptab(p.type()).main.addpol(p);
	}
    }

    static class DraggedItem {
	final GItem item;
	final Coord dc;

	DraggedItem(GItem item, Coord dc) {
	    this.item = item; this.dc = dc;
	}
    }

    private void updhand() {
	if((hand.isEmpty() && (vhand != null)) || ((vhand != null) && !hand.contains(vhand.item))) {
	    ui.destroy(vhand);
	    vhand = null;
	}
	if(!hand.isEmpty() && (vhand == null)) {
	    DraggedItem fi = hand.iterator().next();
	    vhand = add(new ItemDrag(fi.dc, fi.item));
	}
    }

    private String mapfilename() {
	StringBuilder buf = new StringBuilder();
	buf.append(genus);
	String chrid = Utils.getpref("mapfile/" + this.chrid, "");
	if(!chrid.equals("")) {
	    if(buf.length() > 0) buf.append('/');
	    buf.append(chrid);
	}
	return(buf.toString());
    }

    public Coord optplacement(Widget child, Coord org) {
	Set<Window> closed = new HashSet<>();
	Set<Coord> open = new HashSet<>();
	open.add(org);
	Coord opt = null;
	double optscore = Double.NEGATIVE_INFINITY;
	Coord plc = null;
	{
	    Gob pl = map.player();
	    if(pl != null) {
		Coord3f raw = pl.placed.getc();
		if(raw != null)
		    plc = map.screenxf(raw).round2();
	    }
	}
	Area parea = Area.sized(Coord.z, sz);
	while(!open.isEmpty()) {
	    Coord cur = Utils.take(open);
	    double score = 0;
	    Area tarea = Area.sized(cur, child.sz);
	    if(parea.isects(tarea)) {
		double outside = 1.0 - (((double)parea.overlap(tarea).area()) / ((double)tarea.area()));
		if((outside > 0.75) && !cur.equals(org))
		    continue;
		score -= Math.pow(outside, 2) * 100;
	    } else {
		if(!cur.equals(org))
		    continue;
		score -= 100;
	    }
	    {
		boolean any = false;
		for(Widget wdg = this.child; wdg != null; wdg = wdg.next) {
		    if(!(wdg instanceof Window))
			continue;
		    Window wnd = (Window)wdg;
		    if(!wnd.visible())
			continue;
		    Area warea = wnd.parentarea(this);
		    if(warea.isects(tarea)) {
			any = true;
			score -= ((double)warea.overlap(tarea).area()) / ((double)tarea.area());
			if(!closed.contains(wnd)) {
			    open.add(new Coord(wnd.c.x - child.sz.x, cur.y));
			    open.add(new Coord(cur.x, wnd.c.y - child.sz.y));
			    open.add(new Coord(wnd.c.x + wnd.sz.x, cur.y));
			    open.add(new Coord(cur.x, wnd.c.y + wnd.sz.y));
			    closed.add(wnd);
			}
		    }
		}
		if(!any)
		    score += 10;
	    }
	    if(plc != null) {
		if(tarea.contains(plc))
		    score -= 100;
		else
		    score -= (1 - Math.pow(tarea.closest(plc).dist(plc) / sz.dist(Coord.z), 0.5)) * 1.5;
	    }
	    score -= (cur.dist(org) / sz.dist(Coord.z)) * 0.75;
	    if(score > optscore) {
		optscore = score;
		opt = cur;
	    }
	}
	return(opt);
    }

    private void savewndpos() {
	if(invwnd != null)
	    Utils.setprefc("wndc-inv", invwnd.c);
	if(equwnd != null)
	    Utils.setprefc("wndc-equ", equwnd.c);
	if(chrwdg != null)
	    Utils.setprefc("wndc-chr", chrwdg.c);
	if(zerg != null)
	    Utils.setprefc("wndc-zerg", zerg.c);
	if(mapfile != null) {
	    Utils.setprefc("wndc-map", mapfile.c);
	    Utils.setprefc("wndsz-map", mapfile.csz());
	}
    }

    private final BMap<String, Window> wndids = new HashBMap<String, Window>();

    public void addchild(Widget child, Object... args) {
	String place = ((String)args[0]).intern();
	if(place == "mapview") {
	    child.resize(sz);
	    map = add((MapView)child, Coord.z);
	    map.lower();
	    if(mmap != null)
		ui.destroy(mmap);
	    if(mapfile != null) {
		ui.destroy(mapfile);
		mapfile = null;
	    }
	    ResCache mapstore = ResCache.global;
	    if(MapFile.mapbase.get() != null)
		mapstore = HashDirCache.get(MapFile.mapbase.get());
	    if(mapstore != null) {
		MapFile file;
		try {
		    file = MapFile.load(mapstore, mapfilename());
		} catch(java.io.IOException e) {
		    /* XXX: Not quite sure what to do here. It's
		     * certainly not obvious that overwriting the
		     * existing mapfile with a new one is better. */
		    throw(new RuntimeException("failed to load mapfile", e));
		}
		if(themedhud) {
		    mmap = hmap.set(new CornerMap(hmap.savedsize(UI.scale(new Coord(133, 133))), file));
		} else {
		    mmap = blpanel.add(new CornerMap(UI.scale(new Coord(133, 133)), file), minimapc);
		    mmap.lower();
		}
		mapfile = new MapWnd(file, map, Utils.getprefc("wndsz-map", UI.scale(new Coord(700, 500))), "Map");
		mapfile.reqclose(() -> {
		    Utils.setprefb("wndvis-map", false);
		    mapfile.hide();
		});
		mapfile.show(Utils.getprefb("wndvis-map", false));
		add(mapfile, Utils.getprefc("wndc-map", new Coord(50, 50)));
	    }
	} else if(place == "menu") {
	    menu = (MenuGrid)(themedhud ? hmenu.set(child) : brpanel.add(child, menugridc));
	    fitwdg(srchwnd = GameUI.this.add(new MenuSearch.Main(menu), Utils.getprefc("wndc-srch", UI.scale(200, 200))));
	    srchwnd.reqclose(srchwnd::hide).hide();
	} else if(place == "fight") {
	    fv = themedhud ? hfight.set((Fightview)child) : urpanel.add((Fightview)child, 0, 0);
	} else if(place == "fsess") {
	    add(child, Coord.z);
	} else if(place == "inv") {
	    invwnd = new Hidewnd(Coord.z, "Inventory") {
		    public void cresize(Widget ch) {
			pack();
		    }
		};
	    invwnd.add(maininv = (Inventory)child, Coord.z);
	    invwnd.pack();
	    invwnd.hide();
	    add(invwnd, Utils.getprefc("wndc-inv", new Coord(100, 100)));
	} else if(place == "equ") {
	    equwnd = new Hidewnd(Coord.z, "Equipment");
	    equwnd.add(child, Coord.z);
	    equwnd.pack();
	    equwnd.hide();
	    add(equwnd, Utils.getprefc("wndc-equ", new Coord(400, 10)));
	} else if(place == "hand") {
	    GItem g = add((GItem)child);
	    Coord lc = (Coord)args[1];
	    hand.add(new DraggedItem(g, lc));
	    updhand();
	} else if(place == "chr") {
	    chrwdg = add((CharWnd)child, Utils.getprefc("wndc-chr", new Coord(300, 50)));
	    chrwdg.reqclose(chrwdg::hide).hide();
	} else if(place == "craft") {
	    String cap = "";
	    Widget mkwdg = child;
	    if(mkwdg instanceof Makewindow)
		cap = ((Makewindow)mkwdg).rcpnm;
	    if(cap.equals(""))
		cap = "Crafting";
	    makewnd = new Window(Coord.z, cap, true) {
		    public void wdgmsg(Widget sender, String msg, Object... args) {
			if((sender == this) && msg.equals("close")) {
			    mkwdg.wdgmsg("close");
			    return;
			}
			super.wdgmsg(sender, msg, args);
		    }
		    public void cdestroy(Widget w) {
			if(w == mkwdg) {
			    ui.destroy(this);
			    makewnd = null;
			}
		    }
		    public void destroy() {
			Utils.setprefc("makewndc", makewndc = this.c);
			super.destroy();
		    }
		};
	    makewnd.add(mkwdg, Coord.z);
	    makewnd.pack();
	    fitwdg(add(makewnd, makewndc));
	} else if(place == "buddy") {
	    zerg.ntab(buddies = (BuddyWnd)child, zerg.kin);
	} else if(place == "pol") {
	    zerg.addpol((Polity)child);
	} else if(place == "chat") {
	    chat.addchild(child);
	} else if(place == "party") {
	    add(child, portrait.pos("bl").adds(0, 10));
	} else if(place == "meter") {
	    int x = (meters.size() % 3) * (IMeter.fsz.x + UI.scale(5));
	    int y = (meters.size() / 3) * (IMeter.fsz.y + UI.scale(2));
	    if(themedhud) {
		charbox.add(child, portrait.c.x + portrait.sz.x + UI.scale(10) + x, portrait.c.y + y);
	    } else {
		ulpanel.add(child, portrait.c.x + portrait.sz.x + UI.scale(10) + x, portrait.c.y + y);
	    }
	    meters.add(child);
	    if(themedhud)
		stackmeters();
	} else if(place == "buff") {
	    buffs.addchild(child);
	} else if(place == "qq") {
	    if(qqview != null)
		qqview.reqdestroy();
	    final Widget cref = qqview = child;
	    add(new AlignPanel() {
		    {add(cref);}

		    protected Coord getc() {
			return(new Coord(10, mapmenupanel.c.y - this.sz.y - 10));
		    }

		    public void cdestroy(Widget ch) {
			qqview = null;
			destroy();
		    }
		});
	} else if(place == "misc") {
	    Coord c;
	    int a = 1;
	    if(args[a] instanceof Coord) {
		c = (Coord)args[a++];
	    } else if(args[a] instanceof Coord2d) {
		c = ((Coord2d)args[a++]).mul(new Coord2d(this.sz.sub(child.sz))).round();
		c = optplacement(child, c);
	    } else if(args[a] instanceof String) {
		c = relpos((String)args[a++], child, (args.length > a) ? ((Object[])args[a++]) : new Object[] {}, 0);
	    } else {
		throw(new UI.UIException("Illegal gameui child", place, args));
	    }
	    while(a < args.length) {
		Object opt = args[a++];
		if(opt instanceof Object[]) {
		    Object[] opta = (Object[])opt;
		    switch((String)opta[0]) {
		    case "id":
			String wndid = (String)opta[1];
			if(child instanceof Window) {
			    c = Utils.getprefc(String.format("wndc-misc/%s", (String)opta[1]), c);
			    if(!wndids.containsKey(wndid)) {
				c = fitwdg(child, c);
				wndids.put(wndid, (Window)child);
			    } else {
				c = optplacement(child, c);
			    }
			}
			break;
		    case "obj":
			if(child instanceof Window) {
			    ((Window)child).settrans(new GobTrans(map, Utils.uiv(opta[1])));
			}
			break;
		    }
		}
	    }
	    add(child, c);
	} else if(place == "abt") {
	    add(child, Coord.z);
	} else {
	    throw(new UI.UIException("Illegal gameui child", place, args));
	}
    }

    public static class GobTrans implements Window.Transition<GobTrans.Anim, GobTrans.Anim> {
	public static final double time = 0.1;
	public final MapView map;
	public final long gobid;

	public GobTrans(MapView map, long gobid) {
	    this.map = map;
	    this.gobid = gobid;
	}

	private Coord oc() {
	    Gob gob = map.ui.sess.glob.oc.getgob(gobid);
	    if(gob == null)
		return(null);
	    Location.Chain loc = Utils.el(gob.getloc());
	    if(loc == null)
		return(null);
	    return(map.screenxf(loc.fin(Matrix4f.id).mul4(Coord3f.o).invy()).round2());
	}

	public class Anim extends Window.NormAnim {
	    public final Window wnd;
	    private Coord oc;

	    public Anim(Window wnd, boolean hide, Anim from) {
		super(time, from, hide);
		this.wnd = wnd;
		this.oc = wnd.c.add(wnd.sz.div(2));
	    }

	    public void draw(GOut g, Tex tex) {
		GOut pg = g.reclipl(wnd.c.inv(), wnd.parent.sz);
		Coord cur = oc();
		if(cur != null)
		    this.oc = cur;
		Coord sz = tex.sz();
		double na = Utils.smoothstep(this.na);
		pg.chcolor(255, 255, 255, (int)(na * 255));
		double fac = 1.0 - na;
		Coord c = this.oc.sub(sz.div(2)).mul(1.0 - na).add(wnd.c.mul(na));
		pg.image(tex, c.add((int)(sz.x * fac * 0.5), (int)(sz.y * fac * 0.5)),
			 Coord.of((int)(sz.x * (1.0 - fac)), (int)(sz.y * (1.0 - fac))));
	    }
	}

	public Anim show(Window wnd, Anim hide) {return(new Anim(wnd, false, hide));}
	public Anim hide(Window wnd, Anim show) {return(new Anim(wnd, true,  show));}
    }

    public void cdestroy(Widget w) {
	if(w instanceof Window) {
	    String wndid = wndids.reverse().get((Window)w);
	    if(wndid != null) {
		wndids.remove(wndid);
		Utils.setprefc(String.format("wndc-misc/%s", wndid), w.c);
	    }
	}
	if(w instanceof GItem) {
	    for(Iterator<DraggedItem> i = hand.iterator(); i.hasNext();) {
		DraggedItem di = i.next();
		if(di.item == w) {
		    i.remove();
		    updhand();
		}
	    }
	} else if(w == chrwdg) {
	    chrwdg = null;
	}
	if(meters.remove(w) && themedhud)
	    stackmeters();
    }

    public static class Progress extends Widget {
	private static final Resource.Anim progt = Resource.local().loadwait("gfx/hud/prog").layer(Resource.animc);
	public double prog;
	private TexI curi;

	public Progress(double prog) {
	    super(progt.f[0][0].ssz);
	    set(prog);
	}

	public void set(double prog) {
	    int fr = Utils.clip((int)Math.floor(prog * progt.f.length), 0, progt.f.length - 2);
	    int bf = Utils.clip((int)(((prog * progt.f.length) - fr) * 255), 0, 255);
	    WritableRaster buf = PUtils.imgraster(progt.f[fr][0].ssz);
	    PUtils.blit(buf, progt.f[fr][0].scaled().getRaster(), Coord.z);
	    PUtils.blendblit(buf, progt.f[fr + 1][0].scaled().getRaster(), Coord.z, bf);
	    if(this.curi != null)
		this.curi.dispose();
	    this.curi = new TexI(PUtils.rasterimg(buf));

	    double d = Math.abs(prog - this.prog);
	    int dec = Math.max(0, (int)Math.round(-Math.log10(d)) - 2);
	    this.tooltip = String.format("%." + dec + "f%%", prog * 100);
	    this.prog = prog;
	}

	public void draw(GOut g) {
	    g.image(curi, Coord.z);
	}

	public boolean checkhit(Coord c) {
	    return(Utils.checkhit(curi.back, c, 10));
	}
    }

    public void draw(GOut g) {
	if(!themedhud)
	    beltwdg.c = new Coord(chat.c.x, Math.min(chat.c.y - beltwdg.sz.y, sz.y - beltwdg.sz.y));
	super.draw(g);
	int by = sz.y, bx = blpw + UI.scale(10);
	if(themedhud) {
	    /* Console line and messages go just above the chat, wherever it is
	     * (below it when it sits at the top of the screen). */
	    if(chat.visible() && hchat.visible()) {
		bx = hchat.c.x + UI.scale(10);
		by = (hchat.c.y > UI.scale(60)) ? hchat.c.y : (hchat.c.y + hchat.sz.y + UI.scale(25));
	    }
	} else {
	    if(chat.visible())
		by = Math.min(by, chat.c.y);
	    if(beltwdg.visible())
		by = Math.min(by, beltwdg.c.y);
	}
	if(cmdline != null) {
	    drawcmd(g, new Coord(bx, by -= UI.scale(20)));
	} else if(lastmsg != null) {
	    if((Utils.rtime() - msgtime) > 3.0) {
		lastmsg = null;
	    } else {
		g.chcolor(0, 0, 0, 192);
		g.frect(new Coord(bx - UI.scale(2), by - UI.scale(22)), lastmsg.sz().add(UI.scale(4), UI.scale(4)));
		g.chcolor();
		g.image(lastmsg.tex(), new Coord(bx, by -= UI.scale(20)));
	    }
	}
	if(!chat.visible()) {
	    chat.drawsmall(g, new Coord(bx, by), UI.scale(100));
	}
    }
    
    private String iconconfname() {
	StringBuilder buf = new StringBuilder();
	buf.append("data/mm-icons-2");
	if(genus != null)
	    buf.append("/" + genus);
	if(ui.sess != null)
	    buf.append("/" + ui.sess.user.prsname());
	return(buf.toString());
    }

    private GobIcon.Settings loadiconconf() {
	String nm = iconconfname();
	try {
	    return(GobIcon.Settings.load(ui, nm));
	} catch(Exception e) {
	    new Warning(e, "could not load icon-conf").issue();
	}
	return(new GobIcon.Settings(ui, nm));
    }

    public class CornerMap extends MiniMap implements Console.Directory {
	public CornerMap(Coord sz, MapFile file) {
	    super(sz, file);
	    follow(new MapLocator(map));
	}

	public boolean dragp(int button) {
	    return(false);
	}

	public boolean clickmarker(DisplayMarker mark, Location loc, int button, boolean press) {
	    if(mark.m instanceof MapFile.SMarker) {
		Gob gob = MarkerID.find(ui.sess.glob.oc, (MapFile.SMarker)mark.m);
		if(gob != null)
		    mvclick(map, null, loc, gob, button);
	    }
	    return(false);
	}

	public boolean clickicon(DisplayIcon icon, Location loc, int button, boolean press) {
	    if(press) {
		mvclick(map, null, loc, icon.gob, button);
		return(true);
	    }
	    return(false);
	}

	public boolean clickloc(Location loc, int button, boolean press) {
	    if(press) {
		mvclick(map, null, loc, null, button);
		return(true);
	    }
	    return(false);
	}

	public void draw(GOut g) {
	    g.image(bg, Coord.z, UI.scale(bg.sz()));
	    super.draw(g);
	}

	protected boolean allowzoomout() {
	    /* XXX? The corner-map has the property that its size
	     * makes it so that the one center grid will very commonly
	     * touch at least one border, making indefinite zoom-out
	     * possible. That will likely cause more problems than
	     * it's worth given the resulting workload in generating
	     * zoomgrids for very high zoom levels, especially when
	     * done by mistake, so lock to an arbitrary five levels of
	     * zoom, at least for now. */
	    if(zoomlevel >= 5)
		return(false);
	    return(super.allowzoomout());
	}
	private Map<String, Console.Command> cmdmap = new TreeMap<String, Console.Command>();
	{
	    cmdmap.put("rmseg", (cons, args) -> {
		MiniMap.Location loc = curloc;
		if(loc != null) {
		    try(Locked lk = new Locked(file.lock.writeLock())) {
			file.segments.remove(loc.seg.id);
		    }
		}
	    });
	}
	public Map<String, Console.Command> findcmds() {
	    return(cmdmap);
	}
    }

    private Coord lastsavegrid = null;
    private int lastsaveseq = -1;
    private void mapfiletick() {
	MapView map = this.map;
	MiniMap mmap = this.mmap;
	if((map == null) || (mmap == null))
	    return;
	Gob pl = ui.sess.glob.oc.getgob(map.plgob);
	Coord gc;
	if(pl == null)
	    gc = map.cc.floor(MCache.tilesz).div(MCache.cmaps);
	else
	    gc = pl.rc.floor(MCache.tilesz).div(MCache.cmaps);
	try {
	    MCache.Grid grid = ui.sess.glob.map.getgrid(gc);
	    if((grid != null) && (!Utils.eq(gc, lastsavegrid) || (lastsaveseq != grid.seq))) {
		mmap.file.update(ui.sess.glob.map, gc);
		lastsavegrid = gc;
		lastsaveseq = grid.seq;
	    }
	} catch(Loading l) {
	}
    }

    private double lastwndsave = 0;
    public void tick(double dt) {
	super.tick(dt);
	haven.bot.BotManager.get(this).tick(dt);
	double now = Utils.rtime();
	if(now - lastwndsave > 60) {
	    savewndpos();
	    lastwndsave = now;
	}
	double idle = now - ui.lastevent;
	if(!afk && (idle > 300)) {
	    afk = true;
	    wdgmsg("afk");
	} else if(afk && (idle <= 300)) {
	    afk = false;
	}
	mapfiletick();
    }
    
    public void uimsg(String msg, Object... args) {
	if(msg == "err") {
	    String err = (String)args[0];
	    ui.error(err);
	} else if(msg == "msg") {
	    String text = (String)args[0];
	    ui.msg(text);
	} else if(msg == "prog") {
	    if(args.length > 0) {
		double p = Utils.dv(args[0]) / 100.0;
		if(prog == null)
		    prog = adda(new Progress(p), 0.5, 0.35);
		else
		    prog.set(p);
	    } else {
		if(prog != null) {
		    prog.reqdestroy();
		    prog = null;
		}
	    }
	} else if(msg == "setbelt") {
	    int slot = Utils.iv(args[0]);
	    if(args.length < 2) {
		belt[slot] = null;
	    } else {
		setbeltbot(slot, null);	/* The server's own action replaces a bot here. */
		Indir<Resource> res = ui.sess.getresv(args[1]);
		Message sdt = Message.nil;
		if(args.length > 2)
		    sdt = new MessageBuf((byte[])args[2]);
		ResData rdt = new ResData(res, sdt);
		ui.sess.glob.loader.defer(() -> {
			belt[slot] = mkbeltslot(slot, rdt);
		    }, null);
	    }
	} else if(msg == "setbelt2") {
	    int slot = Utils.iv(args[0]);
	    if(args.length < 2) {
		belt[slot] = null;
	    } else {
		setbeltbot(slot, null);	/* The server's own action replaces a bot here. */
		switch((String)args[1]) {
		case "p": {
		    Object id = args[2];
		    belt[slot] = new PagBeltSlot(slot, menu.paginafor(id, null));
		    break;
		}
		case "r": {
		    Indir<Resource> res = ui.sess.getresv(args[2]);
		    ui.sess.glob.loader.defer(() -> {
			    belt[slot] = new PagBeltSlot(slot, PagBeltSlot.resolve(menu, res));
			}, null);
		    break;
		}
		case "d": {
		    Indir<Resource> res = ui.sess.getresv(args[2]);
		    Message sdt = Message.nil;
		    if(args.length > 2)
			sdt = new MessageBuf((byte[])args[3]);
		    belt[slot] = new ResBeltSlot(slot, new ResData(res, sdt));
		    break;
		}
		}
	    }
	} else if(msg == "polowner") {
	    int id = Utils.iv(args[0]);
	    String o = (String)args[1];
	    boolean n = Utils.bv(args[2]);
	    if(o != null)
		o = o.intern();
	    String cur = polowners.get(id);
	    if(map != null) {
		if((o != null) && (cur == null)) {
		    if(n)
			map.setpoltext(id, "Entering " + o);
		} else if((o == null) && (cur != null)) {
		    map.setpoltext(id, "Leaving " + cur);
		}
	    }
	    polowners.put(id, o);
	} else if(msg == "showhelp") {
	    Indir<Resource> res = ui.sess.getresv(args[0]);
	    if(help == null) {
		(help = adda(new HelpWnd(res), 0.5, 0.25)).reqclose(() -> {
		    if(help != null)
		        help.reqdestroy();
		    help = null;
		});
	    } else {
		help.set(res);
	    }
	} else if(msg == "map-mark") {
	    long gobid = UINT.of(args[0]);
	    UID oid = UNIQID.of(args[1]);
	    Indir<Resource> res = ui.sess.getresv(args[2]);
	    String nm = STR.of(args[3]);
	    byte[] data = BYTES.opt(args, 4).or(new byte[0]);
	    if(mapfile != null)
		mapfile.markobj(gobid, oid, res, data, nm);
	} else if(msg == "map-icons") {
	    GobIcon.Settings conf = this.iconconf;
	    int tag = Utils.iv(args[0]);
	    if(args.length < 2) {
		if(conf.tag != tag)
		    wdgmsg("map-icons", conf.tag);
	    } else {
		conf.receive(args);
	    }
	} else {
	    super.uimsg(msg, args);
	}
    }

    private static final int fitmarg = UI.scale(100);
    private Coord fitwdg(Widget wdg, Coord c) {
	Coord ret = new Coord(c);
	ret.x = Math.max(ret.x, Math.min(0, fitmarg - wdg.sz.x));
	ret.y = Math.max(ret.y, Math.min(0, fitmarg - wdg.sz.y));
	ret.x = Math.min(ret.x, sz.x - Math.min(fitmarg, wdg.sz.x));
	ret.y = Math.min(ret.y, sz.y - Math.min(fitmarg, wdg.sz.y));
	return(ret);
    }

    private void fitwdg(Widget wdg) {
	wdg.c = fitwdg(wdg, wdg.c);
    }

    private boolean wndstate(Window wnd) {
	if(wnd == null)
	    return(false);
	return(wnd.visible());
    }

    private void togglewnd(Window wnd) {
	if(wnd != null) {
	    if(wnd.show(!wnd.visible())) {
		wnd.raise();
		fitwdg(wnd);
		setfocus(wnd);
	    }
	}
    }

    public static class MenuButton extends IButton {
	MenuButton(String base, KeyBinding gkey, String tooltip) {
	    super("gfx/hud/" + base, "", "-d", "-h");
	    setgkey(gkey);
	    settip(tooltip);
	}
    }

    public static class MenuCheckBox extends ICheckBox {
	MenuCheckBox(String base, KeyBinding gkey, String tooltip) {
	    super("gfx/hud/" + base, "", "-d", "-h", "-dh");
	    setgkey(gkey);
	    settip(tooltip);
	}
    }

    public static final KeyBinding kb_inv = KeyBinding.get("inv", KeyMatch.forcode(KeyEvent.VK_TAB, 0));
    public static final KeyBinding kb_equ = KeyBinding.get("equ", KeyMatch.forchar('E', KeyMatch.C));
    public static final KeyBinding kb_chr = KeyBinding.get("chr", KeyMatch.forchar('T', KeyMatch.C));
    public static final KeyBinding kb_bud = KeyBinding.get("bud", KeyMatch.forchar('B', KeyMatch.C));
    public static final KeyBinding kb_opt = KeyBinding.get("opt", KeyMatch.forchar('O', KeyMatch.C));
    private static final Tex menubg = Resource.loadtex("gfx/hud/rbtn-bg");
    public class MainMenu extends Widget {
	public MainMenu() {
	    super(menubg.sz());
	    add(new MenuCheckBox("rbtn-inv", kb_inv, "Inventory"), 0, 0).state(() -> wndstate(invwnd)).click(() -> togglewnd(invwnd));
	    add(new MenuCheckBox("rbtn-equ", kb_equ, "Equipment"), 0, 0).state(() -> wndstate(equwnd)).click(() -> togglewnd(equwnd));
	    add(new MenuCheckBox("rbtn-chr", kb_chr, "Character Sheet"), 0, 0).state(() -> wndstate(chrwdg)).click(() -> togglewnd(chrwdg));
	    add(new MenuCheckBox("rbtn-bud", kb_bud, "Kith & Kin"), 0, 0).state(() -> wndstate(zerg)).click(() -> togglewnd(zerg));
	    add(new MenuCheckBox("rbtn-opt", kb_opt, "Options"), 0, 0).state(() -> wndstate(opts)).click(() -> togglewnd(opts));
	}

	public void draw(GOut g) {
	    g.image(menubg, Coord.z);
	    super.draw(g);
	}
    }

    public static final KeyBinding kb_map = KeyBinding.get("map", KeyMatch.forchar('A', KeyMatch.C));
    public static final KeyBinding kb_claim = KeyBinding.get("ol-claim", KeyMatch.nil);
    public static final KeyBinding kb_vil = KeyBinding.get("ol-vil", KeyMatch.nil);
    public static final KeyBinding kb_rlm = KeyBinding.get("ol-rlm", KeyMatch.nil);
    public static final KeyBinding kb_ico = KeyBinding.get("map-icons", KeyMatch.nil);
    private static final Tex mapmenubg = Resource.loadtex("gfx/hud/lbtn-bg");
    public class MapMenu extends Widget {
	private void toggleol(String tag, boolean a) {
	    if(map != null) {
		if(a)
		    map.enol(tag);
		else
		    map.disol(tag);
	    }
	}

	public MapMenu() {
	    super(mapmenubg.sz());
	    add(new MenuCheckBox("lbtn-claim", kb_claim, "Display personal claims"), 0, 0).changed(a -> toggleol("cplot", a));
	    add(new MenuCheckBox("lbtn-vil", kb_vil, "Display village claims"), 0, 0).changed(a -> toggleol("vlg", a));
	    add(new MenuCheckBox("lbtn-rlm", kb_rlm, "Display provinces"), 0, 0).changed(a -> toggleol("prov", a));
	    add(new MenuCheckBox("lbtn-map", kb_map, "Map")).state(() -> wndstate(mapfile)).click(() -> {
		    togglewnd(mapfile);
		    if(mapfile != null)
			Utils.setprefb("wndvis-map", mapfile.visible());
		});
	    add(new MenuCheckBox("lbtn-ico", kb_ico, "Icon settings"), 0, 0).state(() -> wndstate(iconwnd)).click(() -> {
		    if(iconconf == null)
			return;
		    if(iconwnd == null) {
			iconwnd = new GobIcon.SettingsWindow(iconconf).reqclose(() -> {
			    if(iconwnd != null)
				iconwnd.reqdestroy();
			    iconwnd = null;
			});
			fitwdg(GameUI.this.add(iconwnd, Utils.getprefc("wndc-icon", new Coord(200, 200))));
		    } else {
			iconwnd.reqclose();
		    }
		});
	}

	public void draw(GOut g) {
	    g.image(mapmenubg, Coord.z);
	    super.draw(g);
	}
    }

    public static final KeyBinding kb_shoot = KeyBinding.get("screenshot", KeyMatch.forchar('S', KeyMatch.M));
    public static final KeyBinding kb_chat = KeyBinding.get("chat-toggle", KeyMatch.forchar('C', KeyMatch.C));
    public static final KeyBinding kb_hide = KeyBinding.get("ui-toggle", KeyMatch.nil);
    public static final KeyBinding kb_logout = KeyBinding.get("logout", KeyMatch.nil);
    public static final KeyBinding kb_switchchr = KeyBinding.get("logout-cs", KeyMatch.nil);
    public static final KeyBinding kb_bot = KeyBinding.get("bot-menu", KeyMatch.forcode(KeyEvent.VK_B, KeyMatch.C | KeyMatch.S));
    /* MarioClient display toggles (see GobView). */
    public static final KeyBinding kb_night = KeyBinding.get("mc-night", KeyMatch.forcode(KeyEvent.VK_N, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_boxes = KeyBinding.get("mc-boxes", KeyMatch.forcode(KeyEvent.VK_X, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_hideobj = KeyBinding.get("mc-hide", KeyMatch.forcode(KeyEvent.VK_V, KeyMatch.C | KeyMatch.S));

    /** Opens the Options window on its Custom settings page (night vision, boxes, hiding). */
    public void viewwindow() {
	if(opts != null)
	    opts.showcustom();
    }
    public boolean globtype(GlobKeyEvent ev) {
	if(ev.c == ':') {
	    entercmd();
	    return(true);
	} else if(kb_bot.key().match(ev)) {
	    haven.bot.BotManager.get(this).openwindow();
	    return(true);
	} else if(kb_hudedit.key().match(ev)) {
	    edithud(!HudModule.editing);
	    return(true);
	} else if(kb_night.key().match(ev)) {
	    GobView.setnight(!GobView.night);
	    ui.msg("Night vision " + (GobView.night ? "on" : "off"));
	    return(true);
	} else if(kb_boxes.key().match(ev)) {
	    GobView.setboxes(!GobView.boxes);
	    ui.msg("Object boxes " + (GobView.boxes ? "shown" : "hidden"));
	    return(true);
	} else if(kb_hideobj.key().match(ev)) {
	    GobView.sethide(!GobView.hide);
	    ui.msg("Hiding objects " + (GobView.hide ? "on" : "off"));
	    return(true);
	} else if(kb_shoot.key().match(ev) && (Screenshooter.screenurl.get() != null)) {
	    Screenshooter.take(this, Screenshooter.screenurl.get());
	    return(true);
	} else if(kb_hide.key().match(ev)) {
	    toggleui();
	    return(true);
	} else if(kb_logout.key().match(ev)) {
	    act("lo");
	    return(true);
	} else if(kb_switchchr.key().match(ev)) {
	    act("lo", "cs");
	    return(true);
	} else if(kb_chat.key().match(ev)) {
	    if(chat.visible() && !chat.hasfocus) {
		setfocus(chat);
	    } else {
		if(chat.targetshow) {
		    chat.sshow(false);
		} else {
		    chat.sshow(true);
		    setfocus(chat);
		}
	    }
	    Utils.setprefb("chatvis", chat.targetshow);
	    return(true);
	} else if((ev.c == 27) && (map != null) && !map.hasfocus) {
	    setfocus(map);
	    return(true);
	}
	return(super.globtype(ev));
    }

    private int uimode = 1;
    public void toggleui(int mode) {
	Hidepanel[] panels = {blpanel, brpanel, ulpanel, umpanel, urpanel, menupanel, mapmenupanel};
	if(themedhud) {
	    for(HudModule m : hudmods)
		m.hudshow(mode != 2);
	}
	switch(uimode = mode) {
	case 0:
	    for(Hidepanel p : panels)
		p.mshow(true);
	    break;
	case 1:
	    for(Hidepanel p : panels)
		p.mshow();
	    break;
	case 2:
	    for(Hidepanel p : panels)
		p.mshow(false);
	    break;
	}
    }

    public void resetui() {
	Hidepanel[] panels = {blpanel, brpanel, ulpanel, umpanel, urpanel, menupanel, mapmenupanel};
	for(Hidepanel p : panels)
	    p.cshow(p.tvis);
	uimode = 1;
    }

    public void toggleui() {
	toggleui((uimode + 1) % 3);
    }

    public void resize(Coord sz) {
	super.resize(sz);
	if(!themedhud) {
	    chat.resize(sz.x - blpw - brpw);
	    chat.move(new Coord(blpw, sz.y));
	}
	if(map != null)
	    map.resize(sz);
	if(prog != null)
	    prog.move(sz.sub(prog.sz).mul(0.5, 0.35));
	if(!themedhud)
	    beltwdg.c = new Coord(blpw + UI.scale(10), sz.y - beltwdg.sz.y - UI.scale(5));
    }
    
    public void presize() {
	resize(parent.sz);
    }
    
    public static interface LogMessage extends UI.Notice {
	public ChatUI.Channel.Message logmessage();
    }

    public boolean msg(UI.Notice msg) {
	if(msg.handler(this))
	    return(true);
	ChatUI.Channel.Message logged;
	if(msg instanceof LogMessage)
	    logged = ((LogMessage)msg).logmessage();
	else
	    logged = new ChatUI.Channel.SimpleMessage(msg.message(), msg.color());
	msgtime = Utils.rtime();
	/* MarioClient: the game's last message, for bots to say why something was refused. */
	lastmsgtext = msg.message();
	lastmsgat = System.currentTimeMillis();
	lastmsg = RootWidget.msgfoundry.render(msg.message(), msg.color());
	syslog.append(logged);
	ui.sfxrl(msg.sfx());
	return(true);
    }

    public void error(String msg) {
	ui.error(msg);
    }

    public volatile String lastmsgtext = null;
    public volatile long lastmsgat = 0;
    
    public void act(String... args) {
	wdgmsg("act", (Object[])args);
    }

    public void act(int mods, Coord mc, Gob gob, String... args) {
	int n = args.length;
	Object[] al = new Object[n];
	System.arraycopy(args, 0, al, 0, n);
	if(mc != null) {
	    al = Utils.extend(al, al.length + 2);
	    al[n++] = mods;
	    al[n++] = mc;
	    if(gob != null) {
		al = Utils.extend(al, al.length + 2);
		al[n++] = (int)gob.id;
		al[n++] = gob.rc;
	    }
	}
	wdgmsg("act", al);
    }

    public class FKeyBelt extends Belt implements DTarget, DropTarget {
	public final int beltkeys[] = {KeyEvent.VK_F1, KeyEvent.VK_F2, KeyEvent.VK_F3, KeyEvent.VK_F4,
				       KeyEvent.VK_F5, KeyEvent.VK_F6, KeyEvent.VK_F7, KeyEvent.VK_F8,
				       KeyEvent.VK_F9, KeyEvent.VK_F10, KeyEvent.VK_F11, KeyEvent.VK_F12};
	public int curbelt = 0;

	public FKeyBelt() {
	    super(UI.scale(new Coord(450, 34)));
	}

	private Coord beltc(int i) {
	    int a = ((invsq.sz().x + UI.scale(2)) * i) + (10 * (i / 4));
	    return(vertical ? Coord.of(0, a) : Coord.of(a, 0));
	}
    
	public int beltslot(Coord c) {
	    for(int i = 0; i < 12; i++) {
		if(c.isect(beltc(i), invsq.sz()))
		    return(i + (curbelt * 12));
	    }
	    return(-1);
	}
    
	public void draw(GOut g) {
	    for(int i = 0; i < 12; i++) {
		int slot = i + (curbelt * 12);
		Coord c = beltc(i);
		g.image(invsq, beltc(i));
		try {
		    if(beltat(slot) != null)
			beltat(slot).draw(g.reclip(c.add(UI.scale(1), UI.scale(1)), invsq.sz().sub(UI.scale(2), UI.scale(2))));
		} catch(Loading e) {}
		g.chcolor(156, 180, 158, 255);
		FastText.aprintf(g, c.add(invsq.sz().sub(UI.scale(2), 0)), 1, 1, "F%d", i + 1);
		g.chcolor();
	    }
	}
	
	public boolean globtype(GlobKeyEvent ev) {
	    boolean M = (ev.mods & KeyMatch.M) != 0;
	    for(int i = 0; i < beltkeys.length; i++) {
		if(ev.code == beltkeys[i]) {
		    if(M) {
			curbelt = i;
			return(true);
		    } else {
			keyact(i + (curbelt * 12));
			return(true);
		    }
		}
	    }
	    return(super.globtype(ev));
	}
    }
    
    private static final Tex nkeybg = Resource.loadtex("gfx/hud/hb-main");
    /* Themed number-key hotbar: ten slots in a plain steel box. */
    private static final int TBELTM = Theme.BORDER + UI.scale(8);
    private static Coord tbeltsz() {
	return(Coord.of(UI.scale((36 * 9) + 10) + invsq.sz().x + (TBELTM * 2), invsq.sz().y + (TBELTM * 2)));
    }
    public class NKeyBelt extends Belt {
	public int curbelt = 0;
	final Coord pagoff = UI.scale(new Coord(5, 25));

	public NKeyBelt() {
	    super(Theme.on ? tbeltsz() : nkeybg.sz());
	    /* Themed HUD: the chat button is on the main button bar instead. */
	    if(!Theme.on)
	    adda(new IButton("gfx/hud/hb-btn-chat", "", "-d", "-h") {
		    Tex glow;
		    {
			this.tooltip = RichText.render("Chat ($col[255,255,0]{Ctrl+C})", 0);
			glow = new TexI(PUtils.rasterimg(PUtils.blurmask(up.getRaster(), UI.scale(2), UI.scale(2), Color.WHITE)));
		    }

		    public void click() {
			if(chat.targetshow) {
			    chat.sshow(false);
			} else {
			    chat.sshow(true);
			    setfocus(chat);
			}
			Utils.setprefb("chatvis", chat.targetshow);
		    }

		    public void draw(GOut g) {
			super.draw(g);
			Color urg = chat.urgcols[chat.urgency];
			if(urg != null) {
			    GOut g2 = g.reclipl2(UI.scale(-4, -4), g.sz().add(UI.scale(4, 4)));
			    g2.chcolor(urg.getRed(), urg.getGreen(), urg.getBlue(), 128);
			    g2.image(glow, Coord.z);
			}
		    }
		}, sz, 1, 1);
	}
	
	private Coord beltc(int i) {
	    if(Theme.on)
		return(vertical ? Coord.of(TBELTM, TBELTM + UI.scale((36 * i) + (10 * (i / 5)))) : Coord.of(TBELTM + UI.scale((36 * i) + (10 * (i / 5))), TBELTM));
	    return(pagoff.add(UI.scale((36 * i) + (10 * (i / 5))), 0));
	}

	public int beltslot(Coord c) {
	    for(int i = 0; i < 10; i++) {
		if(c.isect(beltc(i), invsq.sz()))
		    return(i + (curbelt * 12));
	    }
	    return(-1);
	}
    
	public void draw(GOut g) {
	    if(Theme.on)
		Theme.panel(g, Coord.z, sz, Theme.BODY);	/* plain steel box, no ornament */
	    else
		g.image(nkeybg, Coord.z);
	    for(int i = 0; i < 10; i++) {
		int slot = i + (curbelt * 12);
		Coord c = beltc(i);
		g.image(invsq, beltc(i));
		try {
		    if(beltat(slot) != null) {
			beltat(slot).draw(g.reclip(c.add(UI.scale(1), UI.scale(1)), invsq.sz().sub(UI.scale(2), UI.scale(2))));
		    }
		} catch(Loading e) {}
		if(Theme.on)
		    g.chcolor(Theme.TEXTDIM);
		else
		    g.chcolor(156, 180, 158, 255);
		FastText.aprintf(g, c.add(invsq.sz().sub(UI.scale(2), 0)), 1, 1, "%d", (i + 1) % 10);
		g.chcolor();
	    }
	    super.draw(g);
	}
	
	public boolean globtype(GlobKeyEvent ev) {
	    if((ev.code < KeyEvent.VK_0) || (ev.code > KeyEvent.VK_9))
		return(super.globtype(ev));
	    /* Leave Shift/Ctrl+number to the extra hotbars while they are on. */
	    if((((ev.mods & KeyMatch.S) != 0) && xbelton(2)) || (((ev.mods & KeyMatch.C) != 0) && xbelton(3)))
		return(super.globtype(ev));
	    int i = Utils.floormod(ev.code - KeyEvent.VK_0 - 1, 10);
	    boolean M = (ev.mods & KeyMatch.M) != 0;
	    if(M) {
		curbelt = i;
	    } else {
		keyact(i + (curbelt * 12));
	    }
	    return(true);
	}
    }

    /*
     * MarioClient: up to two extra number hotbars (themed HUD). Each shows
     * its own page of the same 144 server-side belt slots the main bar
     * uses (12 pages of 12), so skills and items are dragged onto them,
     * used and cleared exactly like on the main bar. Bar 2 answers to
     * Shift+1..0 and bar 3 to Ctrl+1..0 by default (rebindable as
     * "belt2/N" and "belt3/N"); the mouse wheel over a bar changes its page.
     */
    public static final KeyBinding[][] kb_xbelt = new KeyBinding[2][10];
    static {
	for(int b = 0; b < 2; b++) {
	    for(int i = 0; i < 10; i++) {
		int code = KeyEvent.VK_0 + ((i + 1) % 10);
		kb_xbelt[b][i] = KeyBinding.get("belt" + (b + 2) + "/" + i, KeyMatch.forcode(code, (b == 0) ? KeyMatch.S : KeyMatch.C));
	    }
	}
    }

    /** Is extra hotbar n (2 or 3) switched on? */
    private boolean xbelton(int n) {
	HudModule m = (n == 2) ? hbelt2 : hbelt3;
	return((m != null) && m.enabled);
    }

    public class ExtraBelt extends Belt {
	public final int n;
	public int page;

	public ExtraBelt(int n) {
	    super(tbeltsz());
	    this.n = n;
	    this.page = Utils.clip(Utils.getprefi("belt" + n + "-page", n - 1), 0, 11);
	}

	private Coord beltc(int i) {
	    int a = TBELTM + UI.scale((36 * i) + (10 * (i / 5)));
	    return(vertical ? Coord.of(TBELTM, a) : Coord.of(a, TBELTM));
	}

	public int beltslot(Coord c) {
	    for(int i = 0; i < 10; i++) {
		if(c.isect(beltc(i), invsq.sz()))
		    return(i + (page * 12));
	    }
	    return(-1);
	}

	public void draw(GOut g) {
	    Theme.panel(g, Coord.z, sz, Theme.BODY);
	    for(int i = 0; i < 10; i++) {
		int slot = i + (page * 12);
		Coord c = beltc(i);
		g.image(invsq, c);
		try {
		    if(beltat(slot) != null)
			beltat(slot).draw(g.reclip(c.add(UI.scale(1), UI.scale(1)), invsq.sz().sub(UI.scale(2), UI.scale(2))));
		} catch(Loading e) {}
		g.chcolor(Theme.TEXTDIM);
		FastText.aprintf(g, c.add(invsq.sz().sub(UI.scale(2), 0)), 1, 1, "%d", (i + 1) % 10);
		g.chcolor();
	    }
	    /* Page number in the top-left corner of the frame. */
	    g.chcolor(Theme.TEXT);
	    FastText.aprintf(g, Coord.of(Theme.BORDER + UI.scale(1), Theme.BORDER), 0, 0, "%d", page + 1);
	    g.chcolor();
	    super.draw(g);
	}

	public boolean mousewheel(MouseWheelEvent ev) {
	    page = Utils.clip(page + ev.a, 0, 11);
	    Utils.setprefi("belt" + n + "-page", page);
	    return(true);
	}

	public Object tooltip(Coord c, Widget prev) {
	    return(String.format("Hotbar %d, page %d. Scroll to change page. Keys: %s+1 to 0.",
				 n, page + 1, (n == 2) ? "Shift" : "Ctrl"));
	}

	public boolean globtype(GlobKeyEvent ev) {
	    if(xbelton(n)) {
		KeyBinding[] keys = kb_xbelt[n - 2];
		for(int i = 0; i < keys.length; i++) {
		    if(keys[i].key().match(ev)) {
			keyact(i + (page * 12));
			return(true);
		    }
		}
	    }
	    return(super.globtype(ev));
	}
    }
    
    {
	String val = Utils.getpref("belttype", "n");
	Belt nb = val.equals("f") ? new FKeyBelt() : new NKeyBelt();
	beltwdg = Theme.on ? nb : add(nb);
    }
    
    private Map<String, Console.Command> cmdmap = new TreeMap<String, Console.Command>();
    {
	cmdmap.put("afk", (cons, args) -> {
	    afk = true;
	    wdgmsg("afk");
	});
	cmdmap.put("act", (cons, args) -> {
		Object[] ad = new Object[args.length - 1];
		System.arraycopy(args, 1, ad, 0, ad.length);
		wdgmsg("act", ad);
	});
	cmdmap.put("belt", (cons, args) -> {
	    if(args[1].equals("f")) {
		setbelt(new FKeyBelt());
		Utils.setpref("belttype", "f");
		resize(sz);
	    } else if(args[1].equals("n")) {
		setbelt(new NKeyBelt());
		Utils.setpref("belttype", "n");
		resize(sz);
	    }
	});
	cmdmap.put("view", (cons, args) -> viewwindow());
	cmdmap.put("hud", (cons, args) -> {
	    if((args.length > 1) && args[1].equals("reset"))
		resethud();
	    else
		edithud(!HudModule.editing);
	});
	cmdmap.put("bot", (cons, args) -> {
	    haven.bot.BotManager.get(this).console(args);
	});
	cmdmap.put("chrmap", (cons, args) -> {
	    Utils.setpref("mapfile/" + GameUI.this.chrid, args[1]);
	});
	cmdmap.put("tool", (cons, args) -> {
	    try {
		Object[] wargs = new Object[args.length - 2];
		for(int i = 0; i < wargs.length; i++)
		    wargs[i] = args[i + 2];
		add(gettype(args[1]).create(ui, wargs), 200, 200);
	    } catch(RuntimeException e) {
		e.printStackTrace(Debug.log);
	    }
	});
    }
    public Map<String, Console.Command> findcmds() {
	return(cmdmap);
    }
}
