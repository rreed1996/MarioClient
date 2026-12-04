package haven.sched;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;
import haven.bot.*;

/**
 * The Scheduler's Characters, Items and Areas tabs (owner's design, CLAUDE.md
 * "Characters, areas and items screens"), from what the clients record
 * (haven.bot.Ledger: chars.txt, items.txt, icons.txt, stock.txt) and the
 * areas file. Areas can be changed (name, folder, roles, crop, colour,
 * Put/Take items and their options), not added, deleted or redrawn (owner);
 * a running game reads the change within seconds (Areas.refresh).
 */
public class LedgerTabs {
    private static final Map<String, ImageIcon> iconcache = new HashMap<>();

    /* The item catalog, read once per refresh (it is used for every row and every paint). */
    private static Map<String, Map<String, Object>> cat = null;

    static Map<String, Map<String, Object>> cat() {
	if(cat == null)
	    cat = Ledger.items();
	return(cat);
    }

    static class AreaItem {
	final Areas.Area area;
	AreaItem(Areas.Area a) {this.area = a;}
	public String toString() {return((area.folder.isEmpty() ? "" : (area.folder + " / ")) + area.name);}
    }

    static ImageIcon icon(String res, int size) {
	String k = res + "@" + size;
	if(iconcache.containsKey(k))
	    return(iconcache.get(k));
	ImageIcon ret = null;
	String b64 = Ledger.icon(res);
	if(b64 != null) {
	    try {
		BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(b64)));
		if(img != null)
		    ret = new ImageIcon((size > 0) ? img.getScaledInstance(size, size * img.getHeight() / Math.max(1, img.getWidth()), Image.SCALE_SMOOTH) : img);
	    } catch(Exception e) {
	    }
	}
	iconcache.put(k, ret);
	return(ret);
    }

    static String itemname(String res) {
	Map<String, Object> e = cat().get(res);
	if((e != null) && (e.get("name") != null))
	    return(Json.str(e.get("name")));
	return(res.substring(res.lastIndexOf('/') + 1));
    }

    static String ago(Object at) {
	if(!(at instanceof Double))
	    return("never");
	long s = (System.currentTimeMillis() - ((Double)at).longValue()) / 1000;
	if(s < 90) return("just now");
	if(s < 5400) return((s / 60) + " min ago");
	if(s < 129600) return((s / 3600) + " h ago");
	return((s / 86400) + " days ago");
    }

    static JLabel dim(String s) {
	JLabel l = new JLabel(s);
	l.setForeground(SteelLaf.TEXTDIM);
	return(l);
    }

    static JLabel head(String s) {
	JLabel l = new JLabel(s);
	l.setFont(SteelLaf.BOLD.deriveFont(13f));
	l.setBorder(BorderFactory.createEmptyBorder(8, 0, 4, 0));
	return(l);
    }

    /* ---------------------------------------------------------------- */
    /* Characters                                                       */
    /* ---------------------------------------------------------------- */

    static final String[][] ATTRS = {{"str", "Strength"}, {"agi", "Agility"}, {"int", "Intelligence"}, {"con", "Constitution"}, {"prc", "Perception"},
				     {"csm", "Charisma"}, {"dex", "Dexterity"}, {"wil", "Will"}, {"psy", "Psyche"}};
    static final String[][] SKILLS = {{"unarmed", "Unarmed Combat"}, {"melee", "Melee Combat"}, {"ranged", "Marksmanship"}, {"explore", "Exploration"},
				      {"stealth", "Stealth"}, {"sewing", "Sewing"}, {"smithing", "Smithing"}, {"masonry", "Masonry"}, {"carpentry", "Carpentry"},
				      {"cooking", "Cooking"}, {"farming", "Farming"}, {"survive", "Survival"}, {"lore", "Lore"}};

    public static JComponent characters() {
	DefaultListModel<String> names = new DefaultListModel<>();
	JList<String> list = new JList<>(names);
	JPanel view = new JPanel(new BorderLayout());
	Runnable fill = () -> {
	    Ledger.reload();
	    cat = null;
	    String sel = list.getSelectedValue();
	    names.clear();
	    for(String n : Ledger.chars().keySet())
		names.addElement(n);
	    if((sel != null) && names.contains(sel))
		list.setSelectedValue(sel, true);
	    else if(!names.isEmpty())
		list.setSelectedIndex(0);
	};
	list.addListSelectionListener(e -> {
		if(e.getValueIsAdjusting())
		    return;
		view.removeAll();
		String n = list.getSelectedValue();
		Map<String, Object> c = (n == null) ? null : Ledger.chars().get(n);
		view.add((c == null) ? dim("  Characters appear here after they have played with this client.") : charview(c), BorderLayout.CENTER);
		view.revalidate();
		view.repaint();
	    });
	JPanel left = new JPanel(new BorderLayout());
	left.add(new JScrollPane(list), BorderLayout.CENTER);
	JButton ref = new JButton("Refresh");
	ref.addActionListener(e -> fill.run());
	left.add(ref, BorderLayout.SOUTH);
	left.setPreferredSize(new Dimension(170, 100));
	JPanel p = new JPanel(new BorderLayout(8, 0));
	p.add(left, BorderLayout.WEST);
	p.add(view, BorderLayout.CENTER);
	fill.run();
	return(p);
    }

    static JComponent charview(Map<String, Object> c) {
	JScrollPane sp = new JScrollPane(charpanel(c));
	sp.setBorder(BorderFactory.createEmptyBorder());
	return(sp);
    }

    /** A character sheet: portrait, meters, attributes and skills, equipment, inventory, belt. */
    static JPanel charpanel(Map<String, Object> c) {
	JPanel p = new JPanel();
	p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
	/* Top: portrait, name, meters. */
	JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
	Object pb = c.get("portrait");
	if(pb != null) {
	    try {
		BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(Json.str(pb))));
		if(img != null)
		    top.add(new JLabel(new ImageIcon(img)));
	    } catch(Exception e) {
	    }
	}
	JPanel nm = new JPanel(new GridLayout(0, 1, 0, 3));
	JLabel name = new JLabel(Json.str(c.get("name")));
	name.setFont(SteelLaf.BOLD.deriveFont(16f));
	nm.add(name);
	nm.add(dim("Updated " + ago(c.get("at"))));
	Map<String, Object> m = Json.obj(c.get("meters"));
	for(Map.Entry<String, Object> e : m.entrySet())
	    nm.add(meter(e.getKey(), (e.getValue() instanceof Double) ? (Double)e.getValue() : 0));
	top.add(nm);
	top.setAlignmentX(0);
	top.setMaximumSize(new Dimension(Integer.MAX_VALUE, top.getPreferredSize().height));
	p.add(top);
	/* Attributes and skills. */
	JPanel at = new JPanel(new GridLayout(0, 6, 14, 2));
	Map<String, Object> a = Json.obj(c.get("attrs"));
	for(String[][] set : new String[][][] {ATTRS, SKILLS}) {
	    for(String[] an : set) {
		Object v = a.get(an[0]);
		if(!(v instanceof List))
		    continue;
		List<?> bc = (List<?>)v;
		long base = Math.round((Double)bc.get(0)), comp = Math.round((Double)bc.get(1));
		at.add(new JLabel(an[1] + ":"));
		at.add(new JLabel((comp != base) ? (base + " (" + comp + ")") : String.valueOf(base)));
	    }
	}
	JLabel ah = head("Attributes and skills (base, with gear and buffs in brackets)");
	ah.setAlignmentX(0);
	p.add(ah);
	/* At its own size, not stretched over the whole width. */
	JPanel atw = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
	atw.add(at);
	atw.setAlignmentX(0);
	atw.setMaximumSize(new Dimension(Integer.MAX_VALUE, at.getPreferredSize().height));
	p.add(atw);
	/* Equipment, inventory, belt: side by side, tops lined up. */
	JPanel row = new JPanel();
	row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
	row.setAlignmentX(0);
	for(JComponent s : new JComponent[] {section("Equipment", itemlist(c.get("equip"), true)), section("Inventory", invgrid(c)),
					     section("Belt and bags", itemlist(c.get("carried"), false))}) {
	    s.setAlignmentY(0);
	    s.setMaximumSize(s.getPreferredSize());
	    row.add(s);
	    row.add(Box.createHorizontalStrut(24));
	}
	row.add(Box.createHorizontalGlue());
	p.add(row);
	return(p);
    }

    /** A character sheet as a PNG file (Discord !char), drawn like the Characters tab; null if it couldn't be made. */
    public static java.nio.file.Path charpng(Map<String, Object> c) {
	java.nio.file.Path[] out = {null};
	Runnable draw = () -> {
	    try {
		JPanel p = charpanel(c);
		JPanel frame = new JPanel(new BorderLayout());
		frame.setBorder(new javax.swing.border.CompoundBorder(new SteelLaf.Riveted(0), BorderFactory.createEmptyBorder(14, 16, 12, 16)));
		frame.add(p, BorderLayout.CENTER);
		Dimension d = frame.getPreferredSize();
		d.width = Math.max(d.width, 760);
		frame.setSize(d);
		layoutall(frame);
		BufferedImage img = new BufferedImage(d.width, d.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(SteelLaf.BODY);
		g.fillRect(0, 0, d.width, d.height);
		SwingUtilities.paintComponent(g, frame, new JPanel(), 0, 0, d.width, d.height);
		g.dispose();
		java.nio.file.Path f = SchedData.dir().resolve("char-" + Json.str(c.get("name")).replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
		javax.imageio.ImageIO.write(img, "png", f.toFile());
		out[0] = f;
	    } catch(Exception e) {
		e.printStackTrace();
	    }
	};
	try {
	    if(SwingUtilities.isEventDispatchThread())
		draw.run();
	    else
		SwingUtilities.invokeAndWait(draw);
	} catch(Exception e) {
	}
	return(out[0]);
    }

    static void layoutall(Component c) {
	synchronized(c.getTreeLock()) {
	    c.doLayout();
	    if(c instanceof Container) {
		for(Component k : ((Container)c).getComponents())
		    layoutall(k);
	    }
	}
    }

    static JComponent section(String title, JComponent body) {
	JPanel p = new JPanel(new BorderLayout());
	p.add(head(title), BorderLayout.NORTH);
	p.add(body, BorderLayout.CENTER);
	return(p);
    }

    static JComponent meter(String name, double pct) {
	Color col = name.contains("hp") ? new Color(200, 60, 52) : name.contains("stam") ? new Color(70, 130, 220) : name.contains("nrj") ? new Color(220, 190, 70) : SteelLaf.EDGE;
	String label = name.contains("hp") ? "Health" : name.contains("stam") ? "Stamina" : name.contains("nrj") ? "Energy" : name;
	return(new JComponent() {
		{setPreferredSize(new Dimension(240, 18));}
		protected void paintComponent(Graphics g0) {
		    Graphics2D g = (Graphics2D)g0;
		    g.setColor(Color.BLACK);
		    g.fillRect(0, 0, getWidth(), getHeight());
		    g.setColor(col);
		    g.fillRect(1, 1, (int)((getWidth() - 2) * Math.max(0, Math.min(100, pct)) / 100), getHeight() - 2);
		    g.setColor(Color.WHITE);
		    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		    g.drawString(String.format("%s %.0f%%", label, pct), 6, getHeight() - 5);
		}
	    });
    }

    static JComponent itemlist(Object items, boolean slots) {
	JPanel p = new JPanel(new GridLayout(0, 1, 0, 2));
	if(items instanceof List) {
	    for(Object o : (List<?>)items) {
		Map<String, Object> it = Json.obj(o);
		String res = Json.str(it.get("res"));
		if(res == null)
		    continue;
		StringBuilder t = new StringBuilder();
		if(slots && (it.get("in") != null) && !Json.str(it.get("in")).isEmpty())
		    t.append(Json.str(it.get("in"))).append(": ");
		t.append(itemname(res));
		if(it.get("n") instanceof Double)
		    t.append(" x").append(Math.round((Double)it.get("n")));
		if(it.get("q") instanceof Double)
		    t.append(String.format("  q%.1f", (Double)it.get("q")));
		JLabel l = new JLabel(t.toString(), icon(res, 24), JLabel.LEFT);
		p.add(l);
	    }
	}
	if(p.getComponentCount() == 0)
	    p.add(dim("(nothing)"));
	return(p);
    }

    /** The inventory as the game shows it: a grid with each item's picture at its place, quality in the corner. */
    static JComponent invgrid(Map<String, Object> c) {
	List<?> isz = (c.get("invsz") instanceof List) ? (List<?>)c.get("invsz") : Arrays.asList(4.0, 4.0);
	int w = (int)Math.round((Double)isz.get(0)), h = (int)Math.round((Double)isz.get(1)), cs = 34;
	List<?> items = (c.get("inv") instanceof List) ? (List<?>)c.get("inv") : new ArrayList<>();
	return(new JComponent() {
		{setPreferredSize(new Dimension(w * cs + 1, h * cs + 1));}
		protected void paintComponent(Graphics g0) {
		    Graphics2D g = (Graphics2D)g0;
		    g.setColor(SteelLaf.FIELD);
		    g.fillRect(0, 0, w * cs, h * cs);
		    g.setColor(SteelLaf.GRID);
		    for(int x = 0; x <= w; x++) g.drawLine(x * cs, 0, x * cs, h * cs);
		    for(int y = 0; y <= h; y++) g.drawLine(0, y * cs, w * cs, y * cs);
		    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		    g.setFont(SteelLaf.BOLD.deriveFont(10f));
		    for(Object o : items) {
			Map<String, Object> it = Json.obj(o);
			String res = Json.str(it.get("res"));
			if(res == null) continue;
			int x = (int)Math.round((Double)it.get("x")) * cs, y = (int)Math.round((Double)it.get("y")) * cs;
			Map<String, Object> e = cat().get(res);
			int iw = ((e != null) && (e.get("w") instanceof Double)) ? (int)Math.round((Double)e.get("w")) : 1;
			int ih = ((e != null) && (e.get("h") instanceof Double)) ? (int)Math.round((Double)e.get("h")) : 1;
			ImageIcon ic = icon(res, 0);
			if(ic != null)
			    g.drawImage(ic.getImage(), x + 1, y + 1, iw * cs - 2, ih * cs - 2, null);
			if(it.get("q") instanceof Double) {
			    String q = String.valueOf(Math.round((Double)it.get("q")));
			    g.setColor(new Color(0, 0, 0, 170));
			    g.fillRect(x + iw * cs - g.getFontMetrics().stringWidth(q) - 4, y + 1, g.getFontMetrics().stringWidth(q) + 3, 12);
			    g.setColor(Color.WHITE);
			    g.drawString(q, x + iw * cs - g.getFontMetrics().stringWidth(q) - 2, y + 11);
			}
			if(it.get("n") instanceof Double) {
			    String n = String.valueOf(Math.round((Double)it.get("n")));
			    g.setColor(Color.WHITE);
			    g.drawString(n, x + 3, y + ih * cs - 4);
			}
		    }
		}
	    });
    }

    /* ---------------------------------------------------------------- */
    /* Items                                                            */
    /* ---------------------------------------------------------------- */

    public static JComponent items() {
	String[] cols = {"", "Item", "Size", "Quality seen", "Owned", "Where", "Areas: put / take"};
	DefaultTableModel m = new DefaultTableModel(cols, 0) {
		public boolean isCellEditable(int r, int c) {return(false);}
		public Class<?> getColumnClass(int c) {return((c == 0) ? Icon.class : (c == 4) ? Double.class : String.class);}
	    };
	JTable t = new JTable(m);
	SteelLaf.header(t);
	t.setRowHeight(28);
	t.setAutoCreateRowSorter(true);
	t.getColumnModel().getColumn(0).setMaxWidth(32);
	t.getColumnModel().getColumn(1).setPreferredWidth(170);
	t.getColumnModel().getColumn(2).setMaxWidth(50);
	t.getColumnModel().getColumn(3).setPreferredWidth(90);
	t.getColumnModel().getColumn(4).setMaxWidth(70);
	t.getColumnModel().getColumn(5).setPreferredWidth(300);
	t.getColumnModel().getColumn(6).setPreferredWidth(260);
	t.setDefaultRenderer(Double.class, new DefaultTableCellRenderer() {
		{setHorizontalAlignment(RIGHT);}
		protected void setValue(Object v) {setText(((v instanceof Double) && ((Double)v > 0)) ? String.valueOf(Math.round((Double)v)) : "");}
	    });
	JTextField q = new JTextField(24);
	JLabel n = new JLabel(" ");
	Runnable fill = () -> {
	    Ledger.reload();
	    cat = null;
	    Areas ar = new Areas("");
	    String s = q.getText().trim().toLowerCase();
	    m.setRowCount(0);
	    for(Map.Entry<String, Map<String, Object>> e : Ledger.items().entrySet()) {
		String res = e.getKey();
		Map<String, Object> it = e.getValue();
		String name = (it.get("name") != null) ? Json.str(it.get("name")) : res;
		if(!s.isEmpty() && !name.toLowerCase().contains(s) && !res.toLowerCase().contains(s))
		    continue;
		String size = (it.get("w") instanceof Double) ? (Math.round((Double)it.get("w")) + "x" + Math.round((Double)it.get("h"))) : "";
		String qs = (it.get("qmin") instanceof Double) ? String.format("q%.1f - q%.1f", (Double)it.get("qmin"), (Double)it.get("qmax")) : "";
		Map<String, Double> wh = Ledger.where(res);
		double total = 0;
		List<String> ws = new ArrayList<>();
		for(Map.Entry<String, Double> w : wh.entrySet()) {
		    total += w.getValue();
		    ws.add(w.getKey() + " " + Math.round(w.getValue()));
		}
		List<String> put = new ArrayList<>(), take = new ArrayList<>();
		for(Areas.Area a : ar.all()) {
		    if(a.puts(res)) put.add(a.name);
		    if(a.takes(res)) take.add(a.name);
		}
		String areas = (put.isEmpty() ? "-" : String.join(", ", put)) + " / " + (take.isEmpty() ? "-" : String.join(", ", take));
		m.addRow(new Object[] {icon(res, 24), name, size, qs, total, String.join(", ", ws), areas});
	    }
	    n.setText(m.getRowCount() + " item(s)");
	};
	q.addActionListener(e -> fill.run());
	JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
	top.add(new JLabel("Search:"));
	top.add(q);
	JButton go = new JButton("Search / refresh");
	go.addActionListener(e -> fill.run());
	top.add(go);
	top.add(n);
	JPanel p = new JPanel(new BorderLayout());
	p.add(top, BorderLayout.NORTH);
	p.add(new JScrollPane(t), BorderLayout.CENTER);
	p.add(dim("Owned counts what containers held the last time they were opened, plus what the characters carry. Click a heading to sort."), BorderLayout.SOUTH);
	fill.run();
	return(p);
    }

    /* ---------------------------------------------------------------- */
    /* Areas                                                            */
    /* ---------------------------------------------------------------- */

    static final String[][] ROLES = {{"storage", "Storage"}, {"crop", "Field (crop:NAME)"}, {"seed", "Seeds for a crop (seed:NAME)"}, {"overflow", "Overflow"},
				     {"dump", "Dumping zone"}, {"swill", "Swill (trough and cisterns)"}, {"consumer", "Swill consumers"}, {"compost", "Compost"},
				     {"water", "Water source"}, {"milk", "Milk source"}, {"excess", "Excess quality seeds"}, {"seedsort", "Bulk seed sorting"},
				     {"filler", "Filling material"}, {"pilecal", "Stockpile calibration zone"}, {"trough", "Trough"}};

    public static JComponent areas(Component owner) {
	DefaultListModel<Object> lm = new DefaultListModel<>();
	JList<Object> list = new JList<>(lm);
	JPanel edit = new JPanel(new BorderLayout());
	Areas[] ar = {new Areas("")};
	Runnable fill = () -> {
	    ar[0] = new Areas("");
	    Object sel = list.getSelectedValue();
	    lm.clear();
	    List<Areas.Area> all = new ArrayList<>(ar[0].all());
	    all.sort(Comparator.comparing((Areas.Area a) -> a.folder.toLowerCase()).thenComparing(a -> a.name.toLowerCase()));
	    for(Areas.Area a : all)
		lm.addElement(new AreaItem(a));
	    for(int i = 0; i < lm.size(); i++) {
		if((sel != null) && sel.toString().equals(lm.get(i).toString()))
		    list.setSelectedIndex(i);
	    }
	    if((list.getSelectedIndex() < 0) && !lm.isEmpty())
		list.setSelectedIndex(0);
	};
	list.addListSelectionListener(e -> {
		if(e.getValueIsAdjusting())
		    return;
		edit.removeAll();
		Object o = list.getSelectedValue();
		if(o != null) {
		    edit.add(areaform(owner, ar[0], ((AreaItem)o).area, fill), BorderLayout.CENTER);
		}
		edit.revalidate();
		edit.repaint();
	    });
	JPanel left = new JPanel(new BorderLayout());
	left.add(new JScrollPane(list), BorderLayout.CENTER);
	JButton ref = new JButton("Refresh");
	ref.addActionListener(e -> fill.run());
	left.add(ref, BorderLayout.SOUTH);
	left.setPreferredSize(new Dimension(220, 100));
	JPanel p = new JPanel(new BorderLayout(8, 0));
	p.add(left, BorderLayout.WEST);
	p.add(edit, BorderLayout.CENTER);
	p.add(dim("Areas are drawn, added and deleted in the game. Changes here reach a running game within seconds."), BorderLayout.SOUTH);
	fill.run();
	return(p);
    }

    static String entrytext(String e) {
	String res = Areas.itempat(e);
	StringBuilder b = new StringBuilder(res.contains("/") ? itemname(res) : ("\"" + res + "\""));
	if(Areas.STOCKPILE.equals(Areas.storemode(e)))
	    b.append(" - stockpiles allowed");
	int k = Areas.keep(e);
	if(k > 0)
	    b.append(" - keep ").append(k);
	return(b.toString());
    }

    static JComponent areaform(Component owner, Areas ar, Areas.Area a, Runnable refill) {
	JPanel p = new JPanel(new GridBagLayout());
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(3, 4, 3, 4);
	c.anchor = GridBagConstraints.NORTHWEST;
	c.fill = GridBagConstraints.HORIZONTAL;
	int[] y = {0};
	java.util.function.BiConsumer<String, JComponent> row = (l, w) -> {
	    c.gridy = y[0]++;
	    c.gridx = 0; c.weightx = 0;
	    p.add(new JLabel(l), c);
	    c.gridx = 1; c.weightx = 1;
	    p.add(w, c);
	};
	JTextField name = new JTextField(a.name, 24);
	JTextField folder = new JTextField(a.folder, 24);
	row.accept("Name:", name);
	row.accept("Folder:", folder);
	/* Roles: tick boxes; crop and seed take the crop's name. */
	JPanel roles = new JPanel(new GridLayout(0, 3, 6, 0));
	Map<String, JCheckBox> boxes = new LinkedHashMap<>();
	String crop = "";
	for(String s : a.specs) {
	    if((s.startsWith("crop:") || s.startsWith("seed:")) && crop.isEmpty())
		crop = s.substring(5);
	}
	for(String[] r : ROLES) {
	    boolean has = false;
	    for(String s : a.specs)
		has |= s.equals(r[0]) || s.startsWith(r[0] + ":");
	    JCheckBox cb = new JCheckBox(r[1], has);
	    boxes.put(r[0], cb);
	    roles.add(cb);
	}
	row.accept("Roles:", roles);
	JTextField cropf = new JTextField(crop, 16);
	row.accept("Crop (for field/seeds):", cropf);
	Color[] col = {a.color};
	/* A swatch of the colour; click it to choose another. */
	JComponent colb = new JComponent() {
		{
		    setPreferredSize(new Dimension(60, 20));
		    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		    setToolTipText("Click to choose the area's colour");
		}
		protected void paintComponent(Graphics g) {
		    g.setColor(Color.BLACK);
		    g.fillRect(0, 0, getWidth(), getHeight());
		    g.setColor(new Color(col[0].getRed(), col[0].getGreen(), col[0].getBlue()));
		    g.fillRect(2, 2, getWidth() - 4, getHeight() - 4);
		}
	    };
	colb.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    Color ch = JColorChooser.showDialog(owner, "Area colour", col[0]);
		    if(ch != null) {
			col[0] = new Color(ch.getRed(), ch.getGreen(), ch.getBlue(), a.color.getAlpha());
			colb.repaint();
		    }
		}
	    });
	JPanel cp = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
	cp.add(colb);
	row.accept("Colour:", cp);
	/* Put and Take lists. */
	DefaultListModel<String> put = new DefaultListModel<>(), take = new DefaultListModel<>();
	a.put.forEach(put::addElement);
	a.take.forEach(take::addElement);
	JPanel lists = new JPanel(new GridLayout(1, 2, 10, 0));
	lists.add(entrylist(owner, "Put (stored here)", put, true));
	lists.add(entrylist(owner, "Take (fetched from here)", take, false));
	c.gridy = y[0]++;
	c.gridx = 0; c.gridwidth = 2; c.weighty = 1; c.fill = GridBagConstraints.BOTH;
	p.add(lists, c);
	c.gridwidth = 1; c.weighty = 0; c.fill = GridBagConstraints.HORIZONTAL;
	JButton save = new JButton("Save changes");
	JLabel saved = dim(" ");
	save.addActionListener(e -> {
		List<String> specs = new ArrayList<>();
		for(Map.Entry<String, JCheckBox> b : boxes.entrySet()) {
		    if(!b.getValue().isSelected())
			continue;
		    String k = b.getKey();
		    if((k.equals("crop") || k.equals("seed")) && !cropf.getText().trim().isEmpty())
			specs.add(k + ":" + cropf.getText().trim());
		    else
			specs.add(k);
		}
		/* Roles the form doesn't know stay as they were. */
		for(String s : a.specs) {
		    String base = s.contains(":") ? s.substring(0, s.indexOf(':')) : s;
		    if(!boxes.containsKey(base))
			specs.add(s);
		}
		a.color = col[0];
		ar.edit(a, name.getText(), String.join(",", specs), String.join(",", Collections.list(put.elements())), String.join(",", Collections.list(take.elements())));
		ar.setfolder(a, folder.getText().trim());
		saved.setText("Saved.");
		refill.run();
	    });
	JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT));
	b.add(save);
	b.add(saved);
	c.gridy = y[0]++;
	c.gridx = 1;
	p.add(b, c);
	return(new JScrollPane(p));
    }

    static JComponent entrylist(Component owner, String title, DefaultListModel<String> m, boolean isput) {
	JList<String> l = new JList<>(m);
	l.setCellRenderer(new DefaultListCellRenderer() {
		public Component getListCellRendererComponent(JList<?> ls, Object v, int i, boolean sel, boolean foc) {
		    super.getListCellRendererComponent(ls, entrytext((String)v), i, sel, foc);
		    String res = Areas.itempat((String)v);
		    setIcon(res.contains("/") ? icon(res, 22) : null);
		    return(this);
		}
	    });
	l.setVisibleRowCount(8);
	JButton add = new JButton("Add..."), opt = new JButton("Options..."), rm = new JButton("Remove");
	add.addActionListener(e -> {
		String pick = pickitem(owner);
		if((pick != null) && !Collections.list(m.elements()).stream().anyMatch(x -> Areas.itempat(x).equals(pick)))
		    m.addElement(pick);
	    });
	opt.addActionListener(e -> {
		int i = l.getSelectedIndex();
		if(i < 0)
		    return;
		String en = m.get(i);
		JCheckBox pile = new JCheckBox("Stockpiles allowed (containers first, then piles)", Areas.STOCKPILE.equals(Areas.storemode(en)));
		JTextField keep = new JTextField((Areas.keep(en) > 0) ? String.valueOf(Areas.keep(en)) : "", 8);
		JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
		p.add(new JLabel(entrytext(en)));
		p.add(pile);
		if(isput) {
		    p.add(new JLabel("Keep in this area (swill takes the rest; empty: none):"));
		    p.add(keep);
		}
		if(JOptionPane.showConfirmDialog(owner, p, "Item options", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
		    return;
		String ne = Areas.withmode(en, pile.isSelected() ? Areas.STOCKPILE : Areas.CONTAINER);
		if(isput) {
		    int k = 0;
		    try {
			k = keep.getText().trim().isEmpty() ? 0 : Integer.parseInt(keep.getText().trim());
		    } catch(NumberFormatException ex) {
		    }
		    ne = Areas.withkeep(ne, k);
		}
		m.set(i, ne);
	    });
	rm.addActionListener(e -> {
		int i = l.getSelectedIndex();
		if(i >= 0)
		    m.remove(i);
	    });
	JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
	btns.add(add);
	btns.add(opt);
	btns.add(rm);
	JPanel p = new JPanel(new BorderLayout());
	p.add(head(title), BorderLayout.NORTH);
	p.add(new JScrollPane(l), BorderLayout.CENTER);
	p.add(btns, BorderLayout.SOUTH);
	return(p);
    }

    /** Picks an item from the catalog (with a search), or a typed name part; null if cancelled. */
    static String pickitem(Component owner) {
	List<String> res = new ArrayList<>(Ledger.items().keySet());
	res.sort(Comparator.comparing(r -> itemname(r).toLowerCase()));
	DefaultListModel<String> m = new DefaultListModel<>();
	res.forEach(m::addElement);
	JList<String> l = new JList<>(m);
	l.setCellRenderer(new DefaultListCellRenderer() {
		public Component getListCellRendererComponent(JList<?> ls, Object v, int i, boolean sel, boolean foc) {
		    super.getListCellRendererComponent(ls, itemname((String)v), i, sel, foc);
		    setIcon(icon((String)v, 22));
		    return(this);
		}
	    });
	l.setVisibleRowCount(14);
	JTextField q = new JTextField(24);
	q.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
		void upd() {
		    String s = q.getText().trim().toLowerCase();
		    m.clear();
		    for(String r : res) {
			if(s.isEmpty() || itemname(r).toLowerCase().contains(s) || r.contains(s))
			    m.addElement(r);
		    }
		}
		public void insertUpdate(javax.swing.event.DocumentEvent e) {upd();}
		public void removeUpdate(javax.swing.event.DocumentEvent e) {upd();}
		public void changedUpdate(javax.swing.event.DocumentEvent e) {upd();}
	    });
	JPanel p = new JPanel(new BorderLayout(0, 6));
	p.add(q, BorderLayout.NORTH);
	p.add(new JScrollPane(l), BorderLayout.CENTER);
	p.add(dim("Items the game has shown. Nothing picked: what you typed is used as a name part (e.g. entrails)."), BorderLayout.SOUTH);
	if(JOptionPane.showConfirmDialog(owner, p, "Add an item", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
	    return(null);
	if(l.getSelectedValue() != null)
	    return(l.getSelectedValue());
	String t = q.getText().trim();
	return(t.isEmpty() ? null : t);
    }
}
