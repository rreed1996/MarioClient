package haven.sched;

import haven.bot.BuildGroups;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;

/*
 * Construction groups: the materials building signs asked for (left) and the items the
 * build bot uses for the chosen one, each with its share (right). Shares add up to 100%.
 */
public class BuildGroupsDialog extends JDialog {
    private final DefaultListModel<BuildGroups.Group> gm = new DefaultListModel<>();
    private final JList<BuildGroups.Group> gl = new JList<>(gm);
    private BuildGroups.Group cur = null;
    private final List<String[]> rows = new ArrayList<>();
    private final JLabel total = new JLabel(" ");
    private final AbstractTableModel im = new AbstractTableModel() {
	    public int getRowCount() {return(rows.size());}
	    public int getColumnCount() {return(2);}
	    public String getColumnName(int c) {return((c == 0) ? "Item" : "Share %");}
	    public boolean isCellEditable(int r, int c) {return(c == 1);}
	    public Object getValueAt(int r, int c) {
		return((c == 0) ? LedgerTabs.itemname(rows.get(r)[0]) : rows.get(r)[1]);
	    }
	    public void setValueAt(Object v, int r, int c) {
		rows.get(r)[1] = String.valueOf(v).trim();
		showtotal();
	    }
	};

    public static void open(Component from) {
	BuildGroupsDialog d = new BuildGroupsDialog(SwingUtilities.getWindowAncestor(from));
	d.setLocationRelativeTo(from);
	d.setVisible(true);
    }

    private BuildGroupsDialog(Window owner) {
	super(owner, "Construction groups", ModalityType.MODELESS);
	gl.setCellRenderer(new DefaultListCellRenderer() {
		public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foc) {
		    BuildGroups.Group g = (BuildGroups.Group)v;
		    String st = g.items.isEmpty() ? "nothing chosen" : g.ready() ? (g.items.size() + " item" + ((g.items.size() == 1) ? "" : "s")) : ("adds up to " + g.total() + "%");
		    super.getListCellRendererComponent(l, g.name + " (" + st + ")", i, sel, foc);
		    return(this);
		}
	    });
	gl.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
	gl.addListSelectionListener(e -> {if(!e.getValueIsAdjusting()) show(gl.getSelectedValue());});
	JTable it = new JTable(im);
	SteelLaf.header(it);
	it.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

	JPanel ib = new JPanel(new FlowLayout(FlowLayout.LEFT));
	ib.add(button("Add item...", () -> {
		    if(cur == null)
			return;
		    String r = LedgerTabs.pickitem(this, false);
		    if(r == null)
			return;
		    for(String[] x : rows) {
			if(x[0].equals(r))
			    return;
		    }
		    rows.add(new String[] {r, rows.isEmpty() ? "100" : "0"});
		    im.fireTableDataChanged();
		    showtotal();
		}));
	ib.add(button("Add Any", () -> {
		    if(cur == null)
			return;
		    String r = BuildGroups.any(cur.res);
		    if(r == null) {
			JOptionPane.showMessageDialog(this, "No \"Any\" is known for " + cur.name + " yet: choose the items.");
			return;
		    }
		    for(String[] x : rows) {
			if(x[0].equals(r))
			    return;
		    }
		    rows.add(new String[] {r, rows.isEmpty() ? "100" : "0"});
		    im.fireTableDataChanged();
		    showtotal();
		}));
	ib.add(button("Remove item", () -> {
		    int r = it.getSelectedRow();
		    if(r >= 0) {
			rows.remove(r);
			im.fireTableDataChanged();
			showtotal();
		    }
		}));
	ib.add(button("Up", () -> {
		    int r = it.getSelectedRow();
		    if(r > 0) {
			Collections.swap(rows, r, r - 1);
			im.fireTableDataChanged();
			it.setRowSelectionInterval(r - 1, r - 1);
		    }
		}));
	ib.add(button("Save", () -> save(it)));
	ib.add(total);

	JPanel gb = new JPanel(new FlowLayout(FlowLayout.LEFT));
	gb.add(button("Forget material", () -> {
		    BuildGroups.Group g = gl.getSelectedValue();
		    if((g != null) && (JOptionPane.showConfirmDialog(this, "Forget " + g.name + "? Signs add it again when opened.", "Forget", JOptionPane.YES_NO_OPTION) == 0)) {
			BuildGroups.forget(g.res);
			reload();
		    }
		}));

	JPanel left = new JPanel(new BorderLayout());
	left.add(new JLabel(" Materials from building signs"), BorderLayout.NORTH);
	left.add(new JScrollPane(gl), BorderLayout.CENTER);
	left.add(gb, BorderLayout.SOUTH);
	JPanel right = new JPanel(new BorderLayout());
	right.add(new JLabel(" Put: the items the build bot uses, in this order, with their shares"), BorderLayout.NORTH);
	right.add(new JScrollPane(it), BorderLayout.CENTER);
	right.add(ib, BorderLayout.SOUTH);
	JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
	sp.setResizeWeight(0.4);
	JLabel help = new JLabel("<html>A material shows up here the first time a building sign asking for it is opened in the game. "
				 + "Shares must add up to 100%: 50 straw and 50 tarsticks on 50 thatching gives 25 of each (an odd one goes to the item listed first). "
				 + "Add Any: any kind of the material, whatever storage has (Any board, Any stone). "
				 + "A sign is skipped while one of its materials has nothing chosen.</html>");
	help.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
	getContentPane().add(sp, BorderLayout.CENTER);
	getContentPane().add(help, BorderLayout.SOUTH);
	setSize(780, 460);
	reload();
    }

    private void reload() {
	String keep = (cur != null) ? cur.res : null;
	gm.clear();
	for(BuildGroups.Group g : BuildGroups.all())
	    gm.addElement(g);
	for(int i = 0; i < gm.size(); i++) {
	    if(gm.get(i).res.equals(keep))
		gl.setSelectedIndex(i);
	}
	if((gl.getSelectedIndex() < 0) && !gm.isEmpty())
	    gl.setSelectedIndex(0);
	if(gm.isEmpty())
	    show(null);
    }

    private void show(BuildGroups.Group g) {
	cur = g;
	rows.clear();
	if(g != null) {
	    for(Map.Entry<String, Integer> e : g.items.entrySet())
		rows.add(new String[] {e.getKey(), Integer.toString(e.getValue())});
	}
	im.fireTableDataChanged();
	showtotal();
    }

    private int sum() {
	int t = 0;
	for(String[] r : rows) {
	    try {
		t += Integer.parseInt(r[1]);
	    } catch(NumberFormatException e) {
		return(-1);
	    }
	}
	return(t);
    }

    private void showtotal() {
	int t = sum();
	total.setText((cur == null) ? " " : (t < 0) ? "A share is not a whole number" : ("Total " + t + "%" + ((t == 100) ? "" : " (must be 100)")));
    }

    private void save(JTable it) {
	if(it.isEditing())
	    it.getCellEditor().stopCellEditing();
	if(cur == null)
	    return;
	int t = sum();
	if(!rows.isEmpty() && (t != 100)) {
	    JOptionPane.showMessageDialog(this, "The shares add up to " + ((t < 0) ? "something that isn't a number" : (t + "%")) + "; they must add up to 100%.");
	    return;
	}
	BuildGroups.Group g = new BuildGroups.Group(cur.res, cur.name);
	for(String[] r : rows) {
	    int p = Integer.parseInt(r[1]);
	    if(p < 0) {
		JOptionPane.showMessageDialog(this, "A share can't be below 0.");
		return;
	    }
	    g.items.put(r[0], p);
	}
	BuildGroups.set(g);
	reload();
    }

    private static JButton button(String text, Runnable r) {
	JButton b = new JButton(text);
	b.addActionListener(e -> r.run());
	return(b);
    }
}
