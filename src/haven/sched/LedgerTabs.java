package haven.sched;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;
import haven.bot.*;

/* Characters, Items and Areas tabs, from the haven.bot.Ledger files. */
public class LedgerTabs {
    private static final Map<String, ImageIcon> iconcache = new HashMap<>();

    /* The item catalog, read once per refresh (it is used for every row and every paint). */
    static volatile Map<String, Map<String, Object>> cat = null;

    static Map<String, Map<String, Object>> cat() {
	Map<String, Map<String, Object>> c = cat;
	if(c == null)
	    cat = c = Ledger.items();
	return(c);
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
	if(res.equals(haven.bot.scripts.BuildBot.ORDER))
	    return("Buildings (building signs)");
	if(res.equals(haven.bot.Pottery.ORDER))
	    return(haven.bot.Pottery.ORDERLABEL);
	if(Areas.isgroup(res))
	    return(Areas.grouplabel(res));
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

    /* Characters */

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
	/* The same card as Discord !char (one good-looking sheet). */
	JLabel card = new JLabel(new ImageIcon(CharCard.draw(c)));
	card.setVerticalAlignment(JLabel.TOP);
	card.setHorizontalAlignment(JLabel.LEFT);
	JScrollPane sp = new JScrollPane(card);
	sp.setBorder(BorderFactory.createEmptyBorder());
	return(sp);
    }

    /* A character card as a PNG file (Discord !char). */
    public static java.nio.file.Path charpng(Map<String, Object> c) {
	return(CharCard.png(c));
    }

    /* Items */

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

    /* Areas */

    /* Every role the game has (Areas.ROLES), with its name; crop and seed take the crop's name. */
    static final String[][] ROLES = roles();

    private static String[][] roles() {
	String[][] ret = new String[Areas.ROLES.length][];
	for(int i = 0; i < ret.length; i++) {
	    String r = Areas.ROLES[i];
	    String nm = r.equals("crop") ? "Field (crop:NAME)" : r.equals("seed") ? "Seeds for a crop (seed:NAME)" : Areas.pretty(r);
	    ret[i] = new String[] {r, nm};
	}
	return(ret);
    }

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
		    /* Scrolls: every role the game has makes the form tall. */
		    JScrollPane fsp = new JScrollPane(areaform(owner, ar[0], ((AreaItem)o).area, fill));
		    fsp.setBorder(BorderFactory.createEmptyBorder());
		    fsp.getVerticalScrollBar().setUnitIncrement(16);
		    edit.add(fsp, BorderLayout.CENTER);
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

    private static String qtext(double v) {return((v == Math.rint(v)) ? Long.toString((long)v) : Double.toString(v));}

    static String entrytext(String e) {
	String res = Areas.itempat(e);
	StringBuilder b = new StringBuilder(res.contains("/") ? itemname(res) : ("\"" + res + "\""));
	if(Areas.STOCKPILE.equals(Areas.storemode(e)))
	    b.append(" - stockpiles allowed");
	int k = Areas.keep(e);
	if(k > 0)
	    b.append(" - keep ").append(k);
	String rq = Areas.rangetext(e);
	if(!rq.isEmpty())
	    b.append(" - ").append(rq);
	String lt = Areas.limittext(e);
	if(!lt.isEmpty())
	    b.append(" - ").append(lt);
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
	/* The crops the bots know, as a drop-down; a name typed earlier stays as it was. */
	List<String> cropnames = new ArrayList<>(Collections.singletonList(""));
	for(haven.bot.Crops.Crop cc : haven.bot.Crops.all)
	    cropnames.add(cc.title);
	cropnames.addAll(haven.bot.Crops.TRELLIS);
	haven.bot.Crops.Crop cur = haven.bot.Crops.find(crop);
	String shown = (cur != null) ? cur.title : crop;
	if(!cropnames.contains(shown))
	    cropnames.add(shown);
	JComboBox<String> cropf = new JComboBox<>(cropnames.toArray(new String[0]));
	cropf.setSelectedItem(shown);
	row.accept("Crop (for field/seeds):", cropf);
	/* A Storage area holds one kind of storage. */
	String k0 = Areas.storagekind(a);
	JComboBox<String> kindf = new JComboBox<>(Areas.KINDS.toArray(new String[0]));
	kindf.setSelectedItem((k0 == null) ? Areas.KCONTAINERS : k0);
	kindf.setToolTipText("Storage role only: containers (any number of items), barrels or stockpiles (one item, the same in Put and Take), liftables (empty barrels and the like, brought by the Tidy job), or liquids (barrels and cisterns of one liquid or flour)");
	row.accept("Storage kind (Storage role):", kindf);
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
		    String cn = (cropf.getSelectedItem() == null) ? "" : cropf.getSelectedItem().toString().trim();
		    if((k.equals("crop") || k.equals("seed")) && !cn.isEmpty())
			specs.add(k + ":" + cn);
		    else if(k.equals(Areas.STORAGE))
			specs.add(Areas.STORAGE + ":" + kindf.getSelectedItem());
		    else
			specs.add(kept(a.specs, k));
		}
		/* Roles the form doesn't know stay as they were. */
		for(String s : a.specs) {
		    String base = s.contains(":") ? s.substring(0, s.indexOf(':')) : s;
		    if(!boxes.containsKey(base))
			specs.add(s);
		}
		if(boxes.get(Areas.STORAGE).isSelected()) {
		    String prob = Areas.kindproblem((String)kindf.getSelectedItem(), Collections.list(put.elements()), Collections.list(take.elements()));
		    if(prob != null) {
			JOptionPane.showMessageDialog(owner, "Not saved: " + prob + ".");
			return;
		    }
		}
		a.color = col[0];
		ar.edit(a, name.getText(), specs, Collections.list(put.elements()), Collections.list(take.elements()));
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
		    String res = Areas.iconres((String)v);
		    setIcon(((res != null) && res.contains("/")) ? icon(res, 22) : null);
		    return(this);
		}
	    });
	l.setVisibleRowCount(8);
	l.setToolTipText("Double-click an item to switch it to its group (e.g. Any board) and back");
	/* Double-click: the item becomes its group, or the group its item again. */
	l.addMouseListener(new java.awt.event.MouseAdapter() {
		public void mouseClicked(java.awt.event.MouseEvent ev) {
		    if(ev.getClickCount() != 2)
			return;
		    int i = l.locationToIndex(ev.getPoint());
		    if(i < 0)
			return;
		    String t = Areas.togglegroup(m.get(i));
		    if(t == null)
			JOptionPane.showMessageDialog(owner, Areas.isgroup(m.get(i)) ? "This group wasn't made from an item." : "This item has no group (no dash in its name).");
		    else
			m.set(i, t);
		}
	    });
	JButton add = new JButton("Add..."), opt = new JButton("Options..."), rm = new JButton("Remove");
	add.addActionListener(e -> {
		String pick = pickitem(owner, true);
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
		/* Qualities stored here (empty: no limit) and priority among the areas that take them. */
		double lo0 = Areas.qmin(en), hi0 = Areas.qmax(en);
		JTextField qlo = new JTextField(Double.isNaN(lo0) ? "" : qtext(lo0), 8), qhi = new JTextField(Double.isNaN(hi0) ? "" : qtext(hi0), 8);
		JTextField pri = new JTextField((Areas.pri(en) != 0) ? String.valueOf(Areas.pri(en)) : "", 8);
		JTextField lim = new JTextField((Areas.limit(en) > 0) ? String.valueOf(Areas.limit(en)) : "", 8);
		JTextField mpl = new JTextField((Areas.maxpiles(en) > 0) ? String.valueOf(Areas.maxpiles(en)) : "", 8);
		JTextField shr = new JTextField((Areas.share(en) > 0) ? String.valueOf(Areas.share(en)) : "", 8);
		JPanel p = new JPanel(new GridLayout(0, 1, 4, 4));
		p.add(new JLabel(entrytext(en)));
		p.add(pile);
		if(isput) {
		    p.add(new JLabel("Keep in this area (Manage inventory moves the rest to Storage, then swill, then the Dumping zone; empty: none):"));
		    p.add(keep);
		    p.add(new JLabel("Qualities stored here, from / to (empty: no limit that way):"));
		    JPanel qr = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		    qr.add(qlo);
		    qr.add(new JLabel("to"));
		    qr.add(qhi);
		    p.add(qr);
		    p.add(new JLabel("Priority (higher first when several areas take a copy; empty: 0):"));
		    p.add(pri);
		    p.add(new JLabel("Storage areas: limit, the most kept here (Manage inventory trims the lowest; empty: none):"));
		    p.add(lim);
		    p.add(new JLabel("Storage areas of stockpiles: most piles of it (more are cleared; empty: none):"));
		    p.add(mpl);
		    p.add(new JLabel("House Storage areas: share, percent of all the house's container squares (Manage inventory trims the lowest over it; empty: none):"));
		    p.add(shr);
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
		    try {
			double lo = qlo.getText().trim().isEmpty() ? Double.NaN : Double.parseDouble(qlo.getText().trim());
			double hi = qhi.getText().trim().isEmpty() ? Double.NaN : Double.parseDouble(qhi.getText().trim());
			if(!Double.isNaN(lo) && !Double.isNaN(hi) && (lo > hi)) {
			    JOptionPane.showMessageDialog(owner, "\"From\" is above \"to\"; quality range not changed.");
			} else {
			    ne = Areas.withrange(ne, lo, hi);
			}
			ne = Areas.withpri(ne, pri.getText().trim().isEmpty() ? 0 : Integer.parseInt(pri.getText().trim()));
			ne = Areas.withlimit(ne, lim.getText().trim().isEmpty() ? 0 : Integer.parseInt(lim.getText().trim()));
			ne = Areas.withmaxpiles(ne, mpl.getText().trim().isEmpty() ? 0 : Integer.parseInt(mpl.getText().trim()));
			int sh = shr.getText().trim().isEmpty() ? 0 : Integer.parseInt(shr.getText().trim().replace("%", "").trim());
			int others = Areas.shares(Collections.list(m.elements()), Areas.itempat(en));
			if(sh + others > 100)
			    JOptionPane.showMessageDialog(owner, "The shares would add up to " + (sh + others) + "%; share not changed (at most " + (100 - others) + "% is left).");
			else
			    ne = Areas.withshare(ne, sh);
		    } catch(NumberFormatException ex) {
			JOptionPane.showMessageDialog(owner, "Quality, priority and limits take numbers only; those were not changed.");
		    }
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

    /* Picks an item from the catalog (with a search), or a typed name part; null if cancelled. */
    static String pickitem(Component owner) {return(pickitem(owner, false));}

    /* Every item seen, by name; with groups the item groups ("Any board") first. */
    static List<String> pickable(boolean groups) {
	List<String> res = new ArrayList<>(Ledger.items().keySet());
	res.sort(Comparator.comparing(r -> itemname(r).toLowerCase()));
	if(groups) {
	    Set<String> gs = new TreeSet<>(Comparator.comparing((String g) -> itemname(g).toLowerCase()).thenComparing(g -> g));
	    for(String r : res) {
		String g = Areas.groupof(r);
		if(g != null)
		    gs.add(g);
		if(haven.bot.ItemKind.base(r) != null)
		    gs.add(haven.bot.ItemKind.base(r));
	    }
	    res.removeIf(haven.bot.ItemKind::any);
	    gs.addAll(Areas.wordgroups());
	    for(haven.bot.RecipeGroups.Group rg : haven.bot.RecipeGroups.all()) {
		if(Areas.wordgroupof(rg.res) == null)
		    gs.add(haven.bot.RecipeGroups.PREFIX + rg.res);
	    }
	    gs.add(haven.bot.scripts.BuildBot.ORDER);
	    res.remove(haven.bot.Pottery.ORDER);
	    gs.add(haven.bot.Pottery.ORDER);
	    res.addAll(0, gs);
	}
	return(res);
    }

    /* With groups: item groups ("Any board") are listed too, first. */
    static String pickitem(Component owner, boolean groups) {
	List<String> res = pickable(groups);
	DefaultListModel<String> m = new DefaultListModel<>();
	res.forEach(m::addElement);
	JList<String> l = new JList<>(m);
	l.setCellRenderer(new DefaultListCellRenderer() {
		public Component getListCellRendererComponent(JList<?> ls, Object v, int i, boolean sel, boolean foc) {
		    super.getListCellRendererComponent(ls, itemname((String)v), i, sel, foc);
		    String ir = Areas.iconres((String)v);
		    setIcon((ir == null) ? null : icon(ir, 22));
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

    /* The area's spec for role k as it was, settings kept ("milk:Goatsmilk", "consumer:12"), else plain k. */
    private static String kept(List<String> specs, String k) {
	for(String s : specs) {
	    if(s.equals(k) || s.startsWith(k + ":"))
		return(s);
	}
	return(k);
    }
}
