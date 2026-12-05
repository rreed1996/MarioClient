package haven;

import java.util.*;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import static haven.Inventory.invsq;

/**
 * MarioClient: our additions to the game screen (GameUI), kept in a class of
 * our own so the developers' GameUI.java carries only short hook lines (owner,
 * 2026-12-05: their monthly updates then merge with few conflicts). One per
 * GameUI, as gui.mc:
 *  - the movable HUD (themed): the HudModules, Edit HUD, the steel button
 *    bars (MainBar, MapBar), the meter column, extra hotbars;
 *  - bots put on hotbar slots (BotBeltSlot, kept by the client);
 *  - our key bindings (bot menu, Edit HUD, night vision, boxes, hiding).
 * GameUI's private windows and helpers are reached through its mc* methods.
 */
public class MarioHud {
    public final GameUI gui;

    MarioHud(GameUI gui) {
	this.gui = gui;
    }

    /* ---------------------------------------------------------------- */
    /* Bots on hotbar slots                                              */
    /* ---------------------------------------------------------------- */

    /*
     * Bots dragged from the bot bar onto hotbar slots, kept by the client per
     * character (haven.bot.BeltBots), since the server only keeps its own
     * actions. A slot shows its server action if it has one, else its bot.
     */
    private Map<Integer, String> botbelt = null;

    private Map<Integer, String> botbelt() {
	if(botbelt == null)
	    botbelt = haven.bot.BeltBots.load(gui.chrid);
	return(botbelt);
    }

    private final Map<Integer, BotBeltSlot> botslots = new HashMap<>();

    /** What hotbar slot i holds: the server's action, else a bot put there, else null. */
    public GameUI.BeltSlot beltat(int i) {
	if(gui.belt[i] != null)
	    return(gui.belt[i]);
	String id = botbelt().get(i);
	if(id == null)
	    return(null);
	BotBeltSlot s = botslots.get(i);
	if((s == null) || !s.entry.equals(id))
	    botslots.put(i, s = new BotBeltSlot(gui, i, id));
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
	haven.bot.BeltBots.save(gui.chrid, botbelt());
    }

    /**
     * Something dropped on hotbar slot: a bot from the bot bar is kept by the
     * client, in an empty slot only (a game action there would hide it).
     * False if it isn't a bot.
     */
    public boolean dropbot(int slot, Object thing) {
	if(!(thing instanceof haven.bot.BotCatalog.Entry))
	    return(false);
	if(gui.belt[slot] != null) {
	    haven.bot.BotManager.get(gui).log("That hotbar slot is in use; right-click it to clear it first");
	    return(true);
	}
	setbeltbot(slot, ((haven.bot.BotCatalog.Entry)thing).id);
	return(true);
    }

    /** Right-click on a hotbar slot: true if it held one of our bots, now cleared. */
    public boolean clearbot(int slot) {
	if((gui.belt[slot] == null) && (beltat(slot) != null)) {
	    setbeltbot(slot, null);
	    return(true);
	}
	return(false);
    }

    public static class BotBeltSlot extends GameUI.BeltSlot {
	public final GameUI gui;
	public final String entry;
	private Tex tex = null;
	private String texkey = null;

	public BotBeltSlot(GameUI gui, int idx, String entry) {
	    super(idx);
	    this.gui = gui;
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
		haven.bot.BotManager.get(gui).log("That bot isn't on the bot bar any more (right-click the slot to clear it)");
		return;
	    }
	    BotBar.run(gui, e);
	}
    }

    /* ---------------------------------------------------------------- */
    /* Movable HUD (used when the UI theme is on)                        */
    /* ---------------------------------------------------------------- */

    public final List<HudModule> hudmods = new ArrayList<>();
    public HudModule hmap, hmapbtn, hmenu, hmainbtn, hchar, hbuffs, hcal, hbelt, hfight, hchat, hbelt2, hbelt3, hbeltinv, hbots;
    private Coord chatdefsz;
    public Widget charbox;

    private HudModule hudmod(String id, String title, boolean framed, double fx, double fy,
			     java.util.function.Function<HudModule, Coord> defpos) {
	HudModule m = gui.add(new HudModule(id, title, framed, fx, fy));
	m.defpos = defpos;
	hudmods.add(m);
	return(m);
    }

    /** Builds the themed HUD (from GameUI's constructor, in place of the stock panels). */
    void buildhud() {
	HudModule.editing = false;
	int gap = UI.scale(4);
	hmap = hudmod("minimap", "Minimap", true, 0, 1, m -> Coord.of(0, gui.sz.y - m.sz.y))
	    .resizable(UI.scale(Coord.of(100, 100)), UI.scale(Coord.of(700, 700)));
	/* Map buttons stick to the minimap: slid along its edges, resized by button size. */
	hmapbtn = hudmod("mapbuttons", "Map buttons", true, 0, 1, null).attach(hmap, HudModule.TOP, 0, UI.scale(2));
	hmapbtn.rescalable(UI.scale(24), UI.scale(16), UI.scale(48), s -> hmapbtn.set(new MapBar(s)));
	hmenu = hudmod("menugrid", "Action menu", true, 1, 1, m -> gui.sz.sub(m.sz));
	hmainbtn = hudmod("mainbuttons", "Main buttons", true, 1, 1, m -> nextto(m, hmenu, gap, true));
	hmainbtn.set(new MainBar());
	hchar = hudmod("character", "Character", false, 0, 0, m -> Coord.z);
	charbox = new Widget(Coord.z);
	gui.portrait = charbox.add(Frame.with(new Avaview(Avaview.dasz, gui.plid, "avacam"), false), UI.scale(10, 10));
	charbox.add(new Button(gui.portrait.sz.x, "Bots", () -> haven.bot.BotManager.get(gui).openwindow()), gui.portrait.c.x, gui.portrait.c.y + gui.portrait.sz.y + UI.scale(5));
	charbox.pack();
	hchar.set(charbox);
	hbuffs = hudmod("buffs", "Buffs", false, 0, 0, m -> Coord.of(hchar.c.x + gui.portrait.c.x + gui.portrait.sz.x + UI.scale(4),
								   hchar.c.y + Math.max(meterbottom, gui.portrait.c.y) + UI.scale(3)));
	gui.buffs = hbuffs.set(new Bufflist());
	hcal = hudmod("calendar", "Calendar", false, 0.5, 0, m -> Coord.of((gui.sz.x - m.sz.x) / 2, 0));
	hcal.set(new Cal());
	hfight = hudmod("fight", "Combat", false, 1, 0, m -> Coord.of(gui.sz.x - m.sz.x, 0));
	hbelt = hudmod("belt", "Hotbar", false, 0.5, 1, m -> Coord.of(GameUI.mcblpw() + UI.scale(10), gui.sz.y - m.sz.y - UI.scale(5)));
	hbelt.set(gui.beltwdg);
	/* Extra hotbars, off until switched on in Edit HUD: by default to the
	 * right of the main one, the third above the second. */
	hbelt2 = hudmod("belt2", "Hotbar 2", false, 0.5, 1, m -> Coord.of(hbelt.c.x + hbelt.sz.x + gap, hbelt.c.y));
	hbelt2.set(new ExtraBelt(gui, 2));
	hbelt2.enable(Utils.getprefb("hud-belt2-on", false));
	hbelt3 = hudmod("belt3", "Hotbar 3", false, 0.5, 1, m -> Coord.of(hbelt2.c.x, hbelt2.c.y - m.sz.y - gap));
	hbelt3.set(new ExtraBelt(gui, 3));
	hbelt3.enable(Utils.getprefb("hud-belt3-on", false));
	/* The equipped belt's contents as one line of slots (owner), by default
	 * just above the hotbar, left end. */
	hbeltinv = hudmod("beltinv", "Belt", false, 0.5, 1, m -> Coord.of(hbelt.c.x, hbelt.c.y - m.sz.y - gap));
	hbeltinv.set(new BeltLine());
	/* Zoom buttons (owner: no mouse wheel over Remote Desktop), off until
	 * switched on; by default at the right edge, middle. */
	hzoom = hudmod("zoom", "Zoom buttons", false, 1, 0.5, m -> Coord.of(gui.sz.x - m.sz.x - UI.scale(4), (gui.sz.y - m.sz.y) / 2)).vertdefault(true);
	hzoom.set(new ZoomBar());
	hzoom.enable(zoombtns());
	/* Quick slots (owner): each equipment slot its own piece, off until
	 * switched on (Custom settings > Items); by default in a row under
	 * the character box. */
	heq = new HudModule[Equipory.ecoords.length];
	for(int i = 0; i < heq.length; i++) {
	    final int ep = i;
	    heq[i] = hudmod("eq" + i, QuickSlot.name(i), false, 0, 0,
			    m -> Coord.of(hchar.c.x + UI.scale(10) + (eqorder(ep) * (m.sz.x + UI.scale(2))), hchar.c.y + hchar.sz.y + gap));
	    heq[i].set(new QuickSlot(i));
	    heq[i].enable(eqslot(i));
	}
	/* The bot bar (owner; like Nurgling's): a column of category buttons at
	 * the left edge, middle. */
	hbots = hudmod("bots", "Bots", false, 0, 0.5, m -> Coord.of(0, (gui.sz.y - m.sz.y) / 2)).vertdefault(true);
	hbots.set(new BotBar());
	/* Chat: by default just above the hotbar, right of the minimap. */
	chatdefsz = Coord.of(UI.scale(480), UI.scale(Math.max(111, Utils.getprefi("chatsize", 111))));
	hchat = hudmod("chat", "Chat", false, 0, 1, m -> Coord.of(hmap.c.x + hmap.sz.x + gap, hbelt.c.y - m.sz.y - gap))
	    .resizable(UI.scale(Coord.of(250, 111)), UI.scale(Coord.of(1600, 1000)));
	gui.chat.resize(hchat.savedsize(chatdefsz));
	hchat.set(gui.chat);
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

    /* ---- Zoom buttons ---- */
    public HudModule hzoom;

    public static boolean zoombtns() {
	return(Utils.getprefb("hud-zoom-on", false));
    }

    /** Switches the on-screen zoom buttons on or off (from the settings page; gui may be null there). */
    public static void setzoombtns(GameUI gui, boolean on) {
	Utils.setprefb("hud-zoom-on", on);
	if((gui != null) && (gui.mc.hzoom != null)) {
	    gui.mc.hzoom.enable(on);
	    if(on) {
		gui.mc.hzoom.place();
		gui.mc.hzoom.raise();
	    }
	}
    }

    /* ---- Quick slots: equipment slots as HUD pieces ---- */
    public HudModule[] heq;

    /** Is the quick slot for equipment slot ep switched on? All are off to begin with. */
    public static boolean eqslot(int ep) {
	return(Utils.getprefb("hud-eq" + ep + "-on", false));
    }

    /* Where a slot comes in the default row: counted among the slots switched on. */
    private static int eqorder(int ep) {
	int n = 0;
	for(int i = 0; i < ep; i++) {
	    if(eqslot(i))
		n++;
	}
	return(n);
    }

    /** Switches a quick slot on or off (from the settings page; gui may be null there). */
    public static void seteqslot(GameUI gui, int ep, boolean on) {
	Utils.setprefb("hud-eq" + ep + "-on", on);
	if((gui != null) && (gui.mc.heq != null) && (ep < gui.mc.heq.length)) {
	    HudModule m = gui.mc.heq[ep];
	    m.enable(on);
	    if(on) {
		m.place();
		m.raise();
	    }
	}
    }

    /* Equip sets (haven.bot.EquipSets): one key each, none set to begin with. */
    public static final KeyBinding[] kb_equip = new KeyBinding[haven.bot.EquipSets.SETS];
    static {
	for(int i = 0; i < kb_equip.length; i++)
	    kb_equip[i] = KeyBinding.get("equipset/" + i, KeyMatch.nil);
    }

    /** Enters/leaves HUD edit mode (drag modules around, resize the minimap). */
    private HudEditWnd hudedit = null;
    public void edithud(boolean on) {
	if(!gui.themedhud) {
	    gui.error("The movable HUD needs the MarioClient UI theme (Options > Interface settings).");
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
		hudedit = gui.add(new HudEditWnd(), Utils.getprefc("wndc-hudedit", UI.scale(300, 120)));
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

    /** Shows or hides the HUD (the game's hide-UI toggle). */
    void hudshow(boolean show) {
	for(HudModule m : hudmods)
	    m.hudshow(show);
    }

    /**
     * Themed HUD: the character's meters as one tight column against the
     * portrait, each bar a little shorter than the one above. Other kinds of
     * meter widgets follow below the column.
     */
    private static final int METERGAP = UI.scale(2), METERSTEP = UI.scale(12);
    void stackmeters() {
	Widget portrait = gui.portrait;
	int x = portrait.c.x + portrait.sz.x + UI.scale(4), y = portrait.c.y, i = 0;
	for(Widget m : gui.mcmeters()) {
	    if(m instanceof IMeter) {
		m.resize(Coord.of(IMeter.tsz.x - (i++ * METERSTEP), IMeter.tsz.y));
		m.c = Coord.of(x, y);
		y += m.sz.y + METERGAP;
	    }
	}
	for(Widget m : gui.mcmeters()) {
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

    /** Is extra hotbar n (2 or 3) switched on? */
    public boolean xbelton(int n) {
	HudModule m = (n == 2) ? hbelt2 : hbelt3;
	return((m != null) && m.enabled);
    }

    /**
     * Where the console line and messages go (bottom-left of their text):
     * just above the chat, wherever it is (below it when it sits at the top
     * of the screen); null to leave them where the game puts them.
     */
    Coord msgpos() {
	if(gui.chat.visible() && (hchat != null) && hchat.visible())
	    return(Coord.of(hchat.c.x + UI.scale(10), (hchat.c.y > UI.scale(60)) ? hchat.c.y : (hchat.c.y + hchat.sz.y + UI.scale(25))));
	return(null);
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

    /* ---- Steel HUD buttons ---- */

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
    static BufferedImage[] squarebtns(TexI[] icons) {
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
	    push(new HudCheck(mainbtns("inventory"), GameUI.kb_inv, "Inventory")).state(() -> gui.mcwndstate(gui.mcwnd("inv"))).click(() -> gui.mctogglewnd(gui.mcwnd("inv")));
	    push(new HudCheck(mainbtns("equipment"), GameUI.kb_equ, "Equipment")).state(() -> gui.mcwndstate(gui.mcwnd("equ"))).click(() -> gui.mctogglewnd(gui.mcwnd("equ")));
	    push(new HudCheck(mainbtns("character"), GameUI.kb_chr, "Character Sheet")).state(() -> gui.mcwndstate(gui.chrwdg)).click(() -> gui.mctogglewnd(gui.chrwdg));
	    push(new HudCheck(mainbtns("kin"), GameUI.kb_bud, "Kith & Kin")).state(() -> gui.mcwndstate(gui.mcwnd("zerg"))).click(() -> gui.mctogglewnd(gui.mcwnd("zerg")));
	    push(new HudCheck(mainbtns("options"), GameUI.kb_opt, "Options")).state(() -> gui.mcwndstate(gui.opts)).click(() -> gui.mctogglewnd(gui.opts));
	    BufferedImage[] s = mainbtns("search");
	    IButton srch = push(new IButton(s[0], s[1], s[2]) {
		    public void click() {
			Window srchwnd = gui.mcwnd("srch");
			if(srchwnd == null)
			    return;
			if(srchwnd.visible() && !srchwnd.hasfocus)
			    this.setfocus(srchwnd);
			else
			    gui.mctogglewnd(srchwnd);
		    }
		});
	    srch.setgkey(GameUI.kb_srch);
	    srch.settip("Search actions...");
	    /* Chat toggle, moved here from the stock hotbar artwork. Ctrl+C is
	     * handled in GameUI.keydown, so no key binding here. */
	    push(new HudCheck(mainbtns("chat"), null, "Chat (Ctrl+C)"))
		.state(() -> gui.chat.targetshow)
		.click(() -> {
			if(gui.chat.targetshow) {
			    gui.chat.sshow(false);
			} else {
			    gui.chat.sshow(true);
			    gui.setfocus(gui.chat);
			}
			Utils.setprefb("chatvis", gui.chat.targetshow);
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
	    if(gui.map != null) {
		if(a)
		    gui.map.enol(tag);
		else
		    gui.map.disol(tag);
	    }
	}

	private HudCheck olbtn(String icon, int bsz, KeyBinding key, String tip, String tag) {
	    HudCheck b = new HudCheck(iconbtns(icon, bsz), key, tip);
	    b.state(() -> mapbarol.contains(tag)).click(() -> toggleol(tag));
	    return(b);
	}

	public MapBar(int bsz) {
	    push(olbtn("claim", bsz, GameUI.kb_claim, "Display personal claims", "cplot"));
	    push(olbtn("village", bsz, GameUI.kb_vil, "Display village claims", "vlg"));
	    push(olbtn("realm", bsz, GameUI.kb_rlm, "Display provinces", "prov"));
	    push(new HudCheck(iconbtns("map", bsz), GameUI.kb_map, "Map")).state(() -> gui.mcwndstate(gui.mapfile)).click(() -> {
		    gui.mctogglewnd(gui.mapfile);
		    if(gui.mapfile != null)
			Utils.setprefb("wndvis-map", gui.mapfile.visible());
		});
	    push(new HudCheck(iconbtns("icons", bsz), GameUI.kb_ico, "Icon settings")).state(() -> gui.mcwndstate(gui.mcwnd("icon"))).click(() -> {
		    if(gui.iconconf == null)
			return;
		    if(gui.mcwnd("icon") == null) {
			Window w = new GobIcon.SettingsWindow(gui.iconconf).reqclose(() -> {
				Window cur = gui.mcwnd("icon");
				if(cur != null)
				    cur.reqdestroy();
				gui.mcseticonwnd(null);
			    });
			gui.mcseticonwnd(w);
			gui.mcfitwdg(gui.add(w, Utils.getprefc("wndc-icon", new Coord(200, 200))));
		    } else {
			gui.mcwnd("icon").reqclose();
		    }
		});
	}
    }

    /* ---------------------------------------------------------------- */
    /* Key bindings                                                      */
    /* ---------------------------------------------------------------- */

    public static final KeyBinding kb_hudedit = KeyBinding.get("hud-edit", KeyMatch.forcode(KeyEvent.VK_H, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_bot = KeyBinding.get("bot-menu", KeyMatch.forcode(KeyEvent.VK_B, KeyMatch.C | KeyMatch.S));
    /* Display toggles (see GobView). */
    public static final KeyBinding kb_night = KeyBinding.get("mc-night", KeyMatch.forcode(KeyEvent.VK_N, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_boxes = KeyBinding.get("mc-boxes", KeyMatch.forcode(KeyEvent.VK_X, KeyMatch.C | KeyMatch.S));
    public static final KeyBinding kb_hideobj = KeyBinding.get("mc-hide", KeyMatch.forcode(KeyEvent.VK_V, KeyMatch.C | KeyMatch.S));

    /** Our global keys, from GameUI.globtype; true if one was used. */
    boolean globtype(Widget.GlobKeyEvent ev) {
	if(kb_bot.key().match(ev)) {
	    haven.bot.BotManager.get(gui).openwindow();
	    return(true);
	} else if(kb_hudedit.key().match(ev)) {
	    edithud(!HudModule.editing);
	    return(true);
	} else if(kb_night.key().match(ev)) {
	    GobView.setnight(!GobView.night);
	    gui.ui.msg("Night vision " + (GobView.night ? "on" : "off"));
	    return(true);
	} else if(kb_boxes.key().match(ev)) {
	    GobView.setboxes(!GobView.boxes);
	    gui.ui.msg("Object boxes " + (GobView.boxes ? "shown" : "hidden"));
	    return(true);
	} else if(kb_hideobj.key().match(ev)) {
	    GobView.sethide(!GobView.hide);
	    gui.ui.msg("Hiding objects " + (GobView.hide ? "on" : "off"));
	    return(true);
	}
	for(int i = 0; i < kb_equip.length; i++) {
	    if(kb_equip[i].key().match(ev)) {
		haven.bot.EquipSets.equip(gui, i);
		return(true);
	    }
	}
	return(false);
    }

    /** One of the game's own windows ("inv", "equ"), for bots and the self test. */
    public Window wnd(String which) {return(gui.mcwnd(which));}

    /** Opens the Options window on its Custom settings page (night vision, boxes, hiding). */
    public void viewwindow() {
	if(gui.opts != null)
	    gui.opts.showcustom();
    }

    /** Our console commands (:view, :hud, :bot), added to GameUI's. */
    void commands(Map<String, Console.Command> cmdmap) {
	cmdmap.put("view", (cons, args) -> viewwindow());
	cmdmap.put("hud", (cons, args) -> {
	    if((args.length > 1) && args[1].equals("reset"))
		resethud();
	    else
		edithud(!HudModule.editing);
	});
	cmdmap.put("bot", (cons, args) -> {
	    haven.bot.BotManager.get(gui).console(args);
	});
    }

    /* ---------------------------------------------------------------- */
    /* Extra hotbars                                                     */
    /* ---------------------------------------------------------------- */

    /*
     * Up to two extra number hotbars (themed HUD). Each shows its own page
     * of the same 144 server-side belt slots the main bar uses (12 pages of
     * 12), so skills and items are dragged onto them, used and cleared
     * exactly like on the main bar. Bar 2 answers to Shift+1..0 and bar 3
     * to Ctrl+1..0 by default (rebindable as "belt2/N" and "belt3/N"); the
     * mouse wheel over a bar changes its page.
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

    public static class ExtraBelt extends GameUI.Belt {
	public final int n;
	public int page;
	private final GameUI gui;

	public ExtraBelt(GameUI gui, int n) {
	    gui.super(GameUI.tbeltsz());
	    this.gui = gui;
	    this.n = n;
	    this.page = Utils.clip(Utils.getprefi("belt" + n + "-page", n - 1), 0, 11);
	}

	private Coord beltc(int i) {
	    int a = GameUI.TBELTM + UI.scale((36 * i) + (10 * (i / 5)));
	    return(vertical ? Coord.of(GameUI.TBELTM, a) : Coord.of(a, GameUI.TBELTM));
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
		    if(gui.beltat(slot) != null)
			gui.beltat(slot).draw(g.reclip(c.add(UI.scale(1), UI.scale(1)), invsq.sz().sub(UI.scale(2), UI.scale(2))));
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
	    if(gui.mc.xbelton(n)) {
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
}
