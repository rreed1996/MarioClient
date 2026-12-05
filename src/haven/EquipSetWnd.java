package haven;

import haven.bot.EquipSets;

/**
 * MarioClient: the Equip sets window (Options > Custom settings > Items):
 * per set a name, two boxes to drop items on (the held item stays on the
 * cursor; the box only remembers what it is; right-click empties a box),
 * its key and an Equip button. See haven.bot.EquipSets.
 */
public class EquipSetWnd extends Window {
    private final GameUI gui;
    private final EquipSets.Set[] sets;

    public static void open(GameUI gui) {
	for(EquipSetWnd w : gui.children(EquipSetWnd.class)) {
	    w.raise();
	    return;
	}
	gui.add(new EquipSetWnd(gui), Utils.getprefc("wndc-equipsets", UI.scale(300, 150)));
    }

    private EquipSetWnd(GameUI gui) {
	super(Coord.z, "Equip sets", true);
	this.gui = gui;
	this.sets = EquipSets.load(gui.chrid);
	Widget prev = add(new Label("Hold an item and click a box: the set remembers it (one or two items)."), 0, 0);
	prev = add(new Label("Right-click a box to empty it. A set's key puts its items on from the belt"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("or inventory; what they replace goes where they were."), prev.pos("bl").adds(0, 2));
	int y = prev.pos("bl").adds(0, 10).y;
	for(int i = 0; i < sets.length; i++) {
	    final int idx = i;
	    TextEntry name = add(new TextEntry(UI.scale(110), sets[i].name) {
		    protected void changed() {
			sets[idx].name = text();
			save();
		    }
		}, 0, y + UI.scale(6));
	    int x = name.pos("ur").adds(8, 0).x;
	    for(int k = 0; k < EquipSets.ITEMS; k++) {
		add(new Box(idx, k), x, y);
		x += Inventory.sqsz.x + UI.scale(4);
	    }
	    Button b = add(new Button(UI.scale(60), "Equip", false).action(() -> EquipSets.equip(gui, idx)), x + UI.scale(6), y + UI.scale(5));
	    Label key = add(new Label("") {
		    public void tick(double dt) {
			super.tick(dt);
			String t = "Key: " + MarioHud.kb_equip[idx].key().name();
			if(!t.equals(texts))
			    settext(t);
		    }
		}, b.pos("ur").adds(8, 4));
	    y += Inventory.sqsz.y + UI.scale(6);
	}
	Label note = add(new Label("Keys are set under Options > Keybindings > MarioClient."), 0, y + UI.scale(4));
	note.setcolor(Theme.TEXTDIM);
	pack();
    }

    private void save() {
	EquipSets.save(gui.chrid, sets);
    }

    private class Box extends Widget implements DTarget {
	final int set, k;
	private String shown = null;
	private Indir<Resource> res = null;

	Box(int set, int k) {
	    super(Inventory.sqsz.add(1, 1));
	    this.set = set;
	    this.k = k;
	}

	public void draw(GOut g) {
	    g.image(Inventory.invsq, Coord.z);
	    String r = sets[set].res[k];
	    if(r == null)
		return;
	    if(!r.equals(shown)) {
		shown = r;
		res = Resource.remote().load(r);
	    }
	    try {
		Resource.Image img = res.get().layer(Resource.imgc);
		if(img != null)
		    g.image(img.tex(), Coord.of(1, 1), Inventory.sqsz.sub(1, 1));
	    } catch(Loading l) {
	    } catch(RuntimeException e) {
	    }
	}

	public boolean drop(Coord cc, Coord ul) {
	    WItem h = gui.vhand;
	    if(h == null)
		return(false);
	    try {
		sets[set].res[k] = h.item.resource().name;
		ItemInfo.Name n = ItemInfo.find(ItemInfo.Name.class, h.item.info());
		sets[set].title[k] = ((n != null) && (n.str != null)) ? n.str.text : null;
		save();
	    } catch(Loading l) {
		gui.ui.msg("That item is still loading; try again.");
	    }
	    return(true);
	}

	public boolean iteminteract(Coord cc, Coord ul) {
	    return(true);
	}

	public boolean mousedown(MouseDownEvent ev) {
	    if(ev.b == 3) {
		sets[set].res[k] = null;
		sets[set].title[k] = null;
		save();
		return(true);
	    }
	    return(super.mousedown(ev));
	}

	public Object tooltip(Coord c, Widget prev) {
	    String r = sets[set].res[k];
	    if(r == null)
		return("Empty: hold an item and click here");
	    return((sets[set].title[k] != null) ? sets[set].title[k] : r);
	}
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-equipsets", c);
	    reqdestroy();
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
