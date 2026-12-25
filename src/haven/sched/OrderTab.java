package haven.sched;

import haven.bot.Areas;
import java.awt.*;
import java.awt.event.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;

/*
 * Orders tab: orders (an item and an amount), the order scripts that gather
 * each item and who runs them, and each character's order window.
 */
public class OrderTab extends JPanel {
    private static final SimpleDateFormat DF = new SimpleDateFormat("EEE d MMM HH:mm");
    private final SchedulerApp app;
    private final SchedData data;

    private abstract class Model extends AbstractTableModel {
	final String[] cols;
	Model(String... cols) {this.cols = cols;}
	public int getColumnCount() {return(cols.length);}
	public String getColumnName(int c) {return(cols[c]);}
	public boolean isCellEditable(int r, int c) {return(false);}
    }

    private final Model orders = new Model("#", "Item", "Amount", "Gathered", "Still to go", "Status", "Placed") {
	    public int getRowCount() {return(data.orders.size());}
	    public Object getValueAt(int r, int c) {
		SchedData.Order o = data.orders.get(r);
		switch(c) {
		case 0: return(Integer.toString(o.id));
		case 1: return(o.label);
		case 2: return(o.fill ? "Until full" : Integer.toString(o.amount));
		case 3: return(o.gotext());
		case 4: return(o.fill ? o.togotext() : Integer.toString(o.togo()));
		case 5: return(o.status.equals("open") ? ((data.makerfor(o.item) == null) ? "open: no order script for it" :
							   o.shortwin.isEmpty() ? "open" : "open: short, waits for the next window") : o.status);
		default: return(DF.format(new Date(o.placed)));
		}
	    }
	};

    private final Model makers = new Model("Makes", "Account / character", "Bot job (count filled in)") {
	    public int getRowCount() {return(data.makers.size());}
	    public Object getValueAt(int r, int c) {
		SchedData.Maker m = data.makers.get(r);
		switch(c) {
		case 0: return(m.label);
		case 1: return(m.account + " / " + m.chr);
		default: return(m.job);
		}
	    }
	};

    private final Model windows = new Model("Account / character", "Days", "From", "To", "Now") {
	    public int getRowCount() {return(data.windows.size());}
	    public Object getValueAt(int r, int c) {
		SchedData.OrderWindow w = data.windows.get(r);
		switch(c) {
		case 0: return(w.account + " / " + w.chr);
		case 1: return(w.days);
		case 2: return(w.from);
		case 3: return(w.to);
		default: return((SchedData.windowat(w, System.currentTimeMillis()) != null) ? "open now" : "");
		}
	    }
	};

    public OrderTab(SchedulerApp app, SchedData data) {
	super(new BorderLayout());
	this.app = app;
	this.data = data;
	JTable ot = table(orders), mt = table(makers), wt = table(windows);
	ot.getColumnModel().getColumn(0).setMaxWidth(40);

	JPanel ob = new JPanel(new FlowLayout(FlowLayout.LEFT));
	ob.add(button("New order...", () -> neworder()));
	ob.add(button("Run now", () -> {
		    int r = ot.getSelectedRow();
		    if(r < 0)
			return;
		    String why = app.runorder(data.orders.get(r).id);
		    JOptionPane.showMessageDialog(this, (why == null) ? "Started." : ("Not started: " + why));
		}));
	ob.add(button("Cancel order", () -> {
		    int r = ot.getSelectedRow();
		    if((r < 0) || (JOptionPane.showConfirmDialog(this, "Cancel this order?", "Cancel", JOptionPane.YES_NO_OPTION) != 0))
			return;
		    synchronized(data) {
			data.orders.get(r).status = "cancelled";
			data.save();
		    }
		    fire();
		}));
	ob.add(button("Construction groups...", () -> BuildGroupsDialog.open(this)));
	ob.add(button("Remove finished", () -> {
		    data.clearorders();
		    fire();
		}));

	JPanel mb = new JPanel(new FlowLayout(FlowLayout.LEFT));
	mb.add(button("Add...", () -> editmaker(null)));
	mb.add(button("Edit...", () -> {if(mt.getSelectedRow() >= 0) editmaker(data.makers.get(mt.getSelectedRow()));}));
	mb.add(button("Delete", () -> {
		    int r = mt.getSelectedRow();
		    if((r >= 0) && (JOptionPane.showConfirmDialog(this, "Delete this order script?", "Delete", JOptionPane.YES_NO_OPTION) == 0)) {
			synchronized(data) {
			    data.makers.remove(r);
			    data.save();
			}
			fire();
		    }
		}));
	mt.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    if((e.getClickCount() == 2) && (mt.getSelectedRow() >= 0))
			editmaker(data.makers.get(mt.getSelectedRow()));
		}
	    });

	JPanel wb = new JPanel(new FlowLayout(FlowLayout.LEFT));
	wb.add(button("Add...", () -> editwindow(null)));
	wb.add(button("Edit...", () -> {if(wt.getSelectedRow() >= 0) editwindow(data.windows.get(wt.getSelectedRow()));}));
	wb.add(button("Delete", () -> {
		    int r = wt.getSelectedRow();
		    if((r >= 0) && (JOptionPane.showConfirmDialog(this, "Delete this order window?", "Delete", JOptionPane.YES_NO_OPTION) == 0)) {
			synchronized(data) {
			    data.windows.remove(r);
			    data.save();
			}
			fire();
		    }
		}));
	wt.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    if((e.getClickCount() == 2) && (wt.getSelectedRow() >= 0))
			editwindow(data.windows.get(wt.getSelectedRow()));
		}
	    });

	JPanel top = section("Orders", ot, ob);
	/* The milk the Drinking hubs must hold for an order run to start (and go on after a refill). */
	JPanel milk = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
	JTextField mf = new JTextField(data.settings.getProperty("milkmin", "0"), 6);
	milk.add(new JLabel("Orders need at least"));
	milk.add(mf);
	milk.add(new JLabel("l of milk in the Drinking hubs (0: no check)"));
	milk.add(button("Save", () -> {
		    try {
			int v = Math.max(0, Integer.parseInt(mf.getText().trim()));
			synchronized(data) {
			    data.settings.setProperty("milkmin", Integer.toString(v));
			    data.save();
			}
			mf.setText(Integer.toString(v));
		    } catch(NumberFormatException ex) {
			JOptionPane.showMessageDialog(this, "A whole number of litres, please.");
		    }
		}));
	add(milk, BorderLayout.NORTH);
	JPanel low = new JPanel(new GridLayout(1, 2, 8, 0));
	low.add(section("Order scripts", mt, mb));
	low.add(section("Order windows (other schedules for the character wait meanwhile)", wt, wb));
	JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, low);
	sp.setResizeWeight(0.55);
	add(sp, BorderLayout.CENTER);
	JLabel help = new JLabel("<html>In its window, a character works on the oldest open order it has a script for, for what is still needed, and stops in time to store everything. "
				 + "An order that comes up short waits for the next window. Orders to fill a storage come after the ones with an amount. Discord: <b>!order 50 any board</b>, <b>!order fill any board</b>, <b>!orders</b>, <b>!order cancel N</b>, <b>!order run N</b>.</html>");
	help.setForeground(SteelLaf.TEXTDIM);
	help.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
	add(help, BorderLayout.SOUTH);
	new javax.swing.Timer(15000, e -> fire()).start();
    }

    public void fire() {
	orders.fireTableDataChanged();
	makers.fireTableDataChanged();
	windows.fireTableDataChanged();
    }

    private static JTable table(TableModel m) {
	JTable t = new JTable(m);
	SteelLaf.header(t);
	t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
	return(t);
    }

    private static JPanel section(String title, JTable t, JPanel buttons) {
	JPanel p = new JPanel(new BorderLayout());
	JLabel l = new JLabel(title);
	l.setBorder(BorderFactory.createEmptyBorder(4, 4, 2, 4));
	p.add(l, BorderLayout.NORTH);
	p.add(new JScrollPane(t), BorderLayout.CENTER);
	p.add(buttons, BorderLayout.SOUTH);
	return(p);
    }

    private static JButton button(String text, Runnable r) {
	JButton b = new JButton(text);
	b.addActionListener(e -> r.run());
	return(b);
    }

    /* An item picker with an "Any" box for its group: {pattern, label} in pick[0..1]. */
    private JPanel itempick(String[] pick) {
	JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
	JLabel shown = new JLabel(pick[1].isEmpty() ? "(none)" : pick[1]);
	JCheckBox any = new JCheckBox("Any (its group)", Areas.isgroup(pick[0]));
	/* The item chosen; with Any ticked, the order or script is for its group. */
	String[] base = {pick[0]};
	Runnable upd = () -> {
	    String b = base[0];
	    if(any.isSelected() && !b.isEmpty() && !Areas.isgroup(b)) {
		String g = Areas.groupof(b);
		pick[0] = (g != null) ? g : b;
		if(g == null)
		    shown.setToolTipText("This item has no group (no dash in its name)");
	    } else {
		pick[0] = b;
	    }
	    pick[1] = pick[0].isEmpty() ? "" : LedgerTabs.itemname(pick[0]);
	    shown.setText(pick[1].isEmpty() ? "(none)" : pick[1]);
	};
	JButton b = button("Choose...", () -> {
		String r = LedgerTabs.pickitem(this, true);
		if(r != null) {
		    base[0] = r;
		    if(Areas.isgroup(r))
			any.setSelected(true);
		    upd.run();
		}
	    });
	any.setToolTipText("Every item of its kind, e.g. a whitebeam board becomes Any board (tick it before or after choosing; the list also has \"Any ...\" at the top)");
	any.addActionListener(e -> {
		if(!any.isSelected() && Areas.isgroup(base[0])) {
		    any.setSelected(true);
		    JOptionPane.showMessageDialog(this, "This is a group from the list: choose a single item to switch back.");
		    return;
		}
		upd.run();
	    });
	p.add(shown);
	p.add(b);
	p.add(any);
	return(p);
    }

    private static void row(JPanel p, GridBagConstraints c, int y, String label, Component comp) {
	c.gridx = 0; c.gridy = y; c.weightx = 0;
	p.add(new JLabel(label), c);
	c.gridx = 1; c.weightx = 1;
	p.add(comp, c);
    }

    private static JPanel form() {return(new JPanel(new GridBagLayout()));}

    private static GridBagConstraints gbc() {
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(3, 6, 3, 6);
	c.anchor = GridBagConstraints.WEST;
	c.fill = GridBagConstraints.HORIZONTAL;
	return(c);
    }

    /*
     * A form taller than the screen made Swing shrink every field to its
     * minimum (slivers, words wrapped one per line): it scrolls instead.
     */
    private static JComponent fitscreen(JPanel p) {
	JScrollPane sp = new JScrollPane(p, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
	sp.setBorder(BorderFactory.createEmptyBorder());
	sp.getVerticalScrollBar().setUnitIncrement(16);
	Dimension d = p.getPreferredSize();
	Rectangle scr = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
	sp.setPreferredSize(new Dimension(Math.min(d.width + 30, scr.width - 80), Math.min(d.height + 10, scr.height - 200)));
	return(sp);
    }

    private void neworder() {
	String[] pick = {"", ""};
	JSpinner amt = new JSpinner(new SpinnerNumberModel(50, 1, 1000000, 1));
	JPanel p = form();
	GridBagConstraints c = gbc();
	row(p, c, 0, "Item:", itempick(pick));
	row(p, c, 1, "Amount:", amt);
	JCheckBox fill = new JCheckBox("No amount: until its Storage area is full");
	fill.setToolTipText("Full is the area's Most stockpiles or Limit, or its free ground when neither is set");
	fill.addActionListener(e -> amt.setEnabled(!fill.isSelected()));
	row(p, c, 2, "", fill);
	if(JOptionPane.showConfirmDialog(this, p, "New order", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
	    return;
	if(pick[0].isEmpty()) {
	    JOptionPane.showMessageDialog(this, "No item chosen.");
	    return;
	}
	if(fill.isSelected()) {
	    try {
		String said = app.hub.placefill(pick[0]);
		app.hub.ordernote(said);
		JOptionPane.showMessageDialog(this, said);
	    } catch(IllegalArgumentException e) {
		JOptionPane.showMessageDialog(this, e.getMessage());
	    }
	    fire();
	    return;
	}
	SchedData.Order o = data.addorder(pick[0], pick[1], (Integer)amt.getValue());
	app.hub.ordernote(String.format("Order #%d placed: %d %s.", o.id, o.amount, o.label));
	if(data.makerfor(o.item) == null)
	    JOptionPane.showMessageDialog(this, "No order script makes " + o.label + " yet: add one below, or the order just waits.");
	fire();
    }

    private void editmaker(SchedData.Maker m) {
	String[] pick = {(m == null) ? "" : m.item, (m == null) ? "" : m.label};
	JComboBox<String> acct = new JComboBox<>();
	for(SchedData.Account a : data.accounts)
	    acct.addItem(a.name);
	JComboBox<String> chr = new JComboBox<>();
	chr.setEditable(true);
	Runnable fillchars = () -> {
	    Object keep = chr.getEditor().getItem();
	    chr.removeAllItems();
	    SchedData.Account a = data.account((String)acct.getSelectedItem());
	    if(a != null)
		for(String ch : a.chars) chr.addItem(ch);
	    if((keep != null) && !keep.toString().isEmpty())
		chr.setSelectedItem(keep);
	};
	acct.addActionListener(e -> fillchars.run());
	BotForm job = new BotForm(false);
	JCheckBox record = new JCheckBox("Record runs (whole log and a screenshot; failures are always recorded)", (m != null) && m.record);
	if(m != null) {
	    acct.setSelectedItem(m.account);
	    fillchars.run();
	    chr.setSelectedItem(m.chr);
	    job.setjob(m.job);
	} else {
	    fillchars.run();
	}
	JPanel p = form();
	GridBagConstraints c = gbc();
	row(p, c, 0, "Makes:", itempick(pick));
	row(p, c, 1, "Account:", acct);
	row(p, c, 2, "Character:", chr);
	c.gridx = 0; c.gridy = 3; c.gridwidth = 2;
	p.add(job, c);
	c.gridy = 4;
	JLabel note = new JLabel("The amount still needed is filled in as count= when it runs (the bot needs a count setting, e.g. Saw boards).");
	note.setForeground(SteelLaf.TEXTDIM);
	p.add(note, c);
	c.gridy = 5;
	p.add(record, c);
	c.gridwidth = 1;
	while(true) {
	    if(JOptionPane.showConfirmDialog(this, fitscreen(p), (m == null) ? "Add order script" : "Edit order script", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
		return;
	    String ch = (chr.getEditor().getItem() == null) ? "" : chr.getEditor().getItem().toString().trim();
	    String err = pick[0].isEmpty() ? "No item chosen." : (acct.getSelectedItem() == null) ? "No account (add one on the Accounts tab)." :
		ch.isEmpty() ? "No character." : job.job().isEmpty() ? "No bot chosen." : null;
	    if(err != null) {
		JOptionPane.showMessageDialog(this, err);
		continue;
	    }
	    synchronized(data) {
		SchedData.Maker x = (m != null) ? m : new SchedData.Maker();
		if(m == null) {
		    x.id = data.newmakerid();
		    data.makers.add(x);
		}
		x.item = pick[0];
		x.label = pick[1];
		x.account = (String)acct.getSelectedItem();
		x.chr = ch;
		x.job = job.job();
		x.record = record.isSelected();
		data.save();
	    }
	    fire();
	    return;
	}
    }

    private void editwindow(SchedData.OrderWindow w) {
	JComboBox<String> acct = new JComboBox<>();
	for(SchedData.Account a : data.accounts)
	    acct.addItem(a.name);
	JComboBox<String> chr = new JComboBox<>();
	chr.setEditable(true);
	Runnable fillchars = () -> {
	    chr.removeAllItems();
	    SchedData.Account a = data.account((String)acct.getSelectedItem());
	    if(a != null)
		for(String ch : a.chars) chr.addItem(ch);
	};
	acct.addActionListener(e -> fillchars.run());
	JTextField days = new JTextField((w == null) ? "daily" : w.days, 20);
	JTextField from = new JTextField((w == null) ? "18:00" : w.from, 6), to = new JTextField((w == null) ? "22:00" : w.to, 6);
	if(w != null) {
	    acct.setSelectedItem(w.account);
	    fillchars.run();
	    chr.setSelectedItem(w.chr);
	} else {
	    fillchars.run();
	}
	JPanel p = form();
	GridBagConstraints c = gbc();
	row(p, c, 0, "Account:", acct);
	row(p, c, 1, "Character:", chr);
	row(p, c, 2, "Days (daily, or Mon,Wed,Fri):", days);
	row(p, c, 3, "From (HH:MM):", from);
	row(p, c, 4, "To (HH:MM):", to);
	while(true) {
	    if(JOptionPane.showConfirmDialog(this, p, (w == null) ? "Add order window" : "Edit order window", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
		return;
	    SchedData.OrderWindow x = new SchedData.OrderWindow();
	    x.account = (acct.getSelectedItem() == null) ? "" : (String)acct.getSelectedItem();
	    x.chr = (chr.getEditor().getItem() == null) ? "" : chr.getEditor().getItem().toString().trim();
	    x.days = days.getText().trim();
	    x.from = from.getText().trim();
	    x.to = to.getText().trim();
	    String err = x.account.isEmpty() ? "No account." : x.chr.isEmpty() ? "No character." : SchedData.checkwindow(x);
	    if(err != null) {
		JOptionPane.showMessageDialog(this, err);
		continue;
	    }
	    synchronized(data) {
		if(w != null) {
		    w.account = x.account; w.chr = x.chr; w.days = x.days; w.from = x.from; w.to = x.to;
		} else {
		    data.windows.add(x);
		}
		data.save();
	    }
	    fire();
	    return;
	}
    }
}
