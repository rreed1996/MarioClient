package haven.sched;

import java.awt.*;
import java.awt.event.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;

/* Reports tab. */
public class ReportTab extends JPanel {
    private static final SimpleDateFormat DF = new SimpleDateFormat("EEE d MMM HH:mm");
    private final JFrame owner;
    private final SchedData data;
    private final DiscordHub hub;
    private final Model model = new Model();

    private class Model extends AbstractTableModel {
	final String[] cols = {"On", "Report", "What", "Days", "Channel", "When", "Next", "Last"};
	public int getRowCount() {return(data.reports.size());}
	public int getColumnCount() {return(cols.length);}
	public String getColumnName(int c) {return(cols[c]);}
	public Class<?> getColumnClass(int c) {return((c == 0) ? Boolean.class : String.class);}
	public boolean isCellEditable(int r, int c) {return(c == 0);}
	public Object getValueAt(int r, int c) {
	    SchedData.Report s = data.reports.get(r);
	    switch(c) {
	    case 0: return(s.on);
	    case 1: return(Reports.title(Reports.kind(s.kind)));
	    case 2: return(s.what);
	    case 3: return(Integer.toString(s.days));
	    case 4: return(DiscordHub.channame(s.channel));
	    case 5: return(s.when);
	    case 6: {
		try {
		    long n = SchedData.next(s.when, s.last, System.currentTimeMillis());
		    return((n == Long.MAX_VALUE) ? "-" : DF.format(new Date(Math.max(n, System.currentTimeMillis()))));
		} catch(RuntimeException e) {
		    return("?");
		}
	    }
	    default: return((s.last <= 0) ? "never" : DF.format(new Date(s.last)));
	    }
	}
	public void setValueAt(Object v, int r, int c) {
	    if(c == 0) {
		synchronized(data) {
		    data.reports.get(r).on = (Boolean)v;
		    data.save();
		}
	    }
	}
    }

    public ReportTab(JFrame owner, SchedData data, DiscordHub hub) {
	super(new BorderLayout());
	this.owner = owner;
	this.data = data;
	this.hub = hub;
	JTable t = new JTable(model);
	SteelLaf.header(t);
	t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
	t.getColumnModel().getColumn(0).setMaxWidth(40);
	t.getColumnModel().getColumn(3).setMaxWidth(50);
	t.addMouseListener(new MouseAdapter() {
		public void mouseClicked(MouseEvent e) {
		    if((e.getClickCount() == 2) && (t.getSelectedRow() >= 0))
			edit(data.reports.get(t.getSelectedRow()));
		}
	    });
	JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
	btns.add(button("Add...", () -> edit(null)));
	btns.add(button("Edit...", () -> {if(t.getSelectedRow() >= 0) edit(data.reports.get(t.getSelectedRow()));}));
	btns.add(button("Delete", () -> {
		    int r = t.getSelectedRow();
		    if((r >= 0) && (JOptionPane.showConfirmDialog(owner, "Delete this report schedule?", "Delete", JOptionPane.YES_NO_OPTION) == 0)) {
			synchronized(data) {
			    data.reports.remove(r);
			    data.save();
			}
			fire();
		    }
		}));
	btns.add(button("Post now", () -> {
		    int r = t.getSelectedRow();
		    if(r < 0)
			return;
		    SchedData.Report s = data.reports.get(r);
		    new Thread(() -> {
			    String why = hub.postreport(s.kind, s.what, s.days, s.channel);
			    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(owner, (why == null) ? ("Posted in " + DiscordHub.channame(s.channel) + ".") : ("Not posted: " + why)));
		    }, "Report now").start();
		}));
	btns.add(button("Preview...", () -> {
		    int r = t.getSelectedRow();
		    if(r >= 0) {
			SchedData.Report s = data.reports.get(r);
			preview(s.kind, s.what, s.days);
		    } else {
			SchedData.Report s = ask(null);
			if(s != null)
			    preview(s.kind, s.what, s.days);
		    }
		}));
	add(new JScrollPane(t), BorderLayout.CENTER);
	JLabel help = new JLabel("<html>Reports are pictures made from what the bots recorded; no game runs for them. "
				 + "Discord: <b>!report quality flax 90</b> makes one now, <b>!addreport daily 20:00 | quality all 30</b> schedules one.</html>");
	help.setForeground(SteelLaf.TEXTDIM);
	help.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
	JPanel south = new JPanel(new BorderLayout());
	south.add(btns, BorderLayout.NORTH);
	south.add(help, BorderLayout.SOUTH);
	add(south, BorderLayout.SOUTH);
    }

    public void fire() {model.fireTableDataChanged();}

    private static JButton button(String text, Runnable r) {
	JButton b = new JButton(text);
	b.addActionListener(e -> r.run());
	return(b);
    }

    /* Report form, starting from s if given. Null if cancelled. */
    private SchedData.Report ask(SchedData.Report s) {
	String[] kinds = new String[Reports.KINDS.length];
	for(int i = 0; i < kinds.length; i++)
	    kinds[i] = Reports.KINDS[i][1];
	JComboBox<String> kind = new JComboBox<>(kinds);
	/* Herds: the stat is kept at the end of what, shown in its own box. */
	String[] hs = (s == null) ? new String[] {"all", null} : Reports.kind(s.kind).equals("herd") ? Reports.herdsplit(s.what) : new String[] {s.what, null};
	JTextField what = new JTextField(hs[0], 24);
	String[] stats = new String[Reports.HERDSTATS.length + 1];
	stats[0] = "Herd score";
	for(int i = 0; i < Reports.HERDSTATS.length; i++)
	    stats[i + 1] = Reports.HERDSTATS[i][1];
	JComboBox<String> stat = new JComboBox<>(stats);
	if(hs[1] != null)
	    stat.setSelectedItem(hs[1]);
	JSpinner days = new JSpinner(new SpinnerNumberModel((s == null) ? 30 : s.days, 1, 3650, 1));
	String[] chans = new String[DiscordHub.REPORTCHANS.length];
	for(int i = 0; i < chans.length; i++)
	    chans[i] = DiscordHub.REPORTCHANS[i][1];
	JComboBox<String> chan = new JComboBox<>(chans);
	JTextField when = new JTextField((s == null) ? "daily 20:00" : s.when, 24);
	if(s != null) {
	    for(int i = 0; i < Reports.KINDS.length; i++)
		if(Reports.KINDS[i][0].equals(Reports.kind(s.kind))) kind.setSelectedIndex(i);
	    for(int i = 0; i < chans.length; i++)
		if(DiscordHub.REPORTCHANS[i][0].equals(s.channel)) chan.setSelectedIndex(i);
	}
	JLabel about = new JLabel();
	about.setForeground(SteelLaf.TEXTDIM);
	Runnable upd = () -> {
	    about.setText("<html><div style='width:330px'>" + Reports.KINDS[kind.getSelectedIndex()][2].replace("`", "") + "</div></html>");
	    stat.setEnabled(Reports.KINDS[kind.getSelectedIndex()][0].equals("herd"));
	};
	kind.addActionListener(e -> upd.run());
	upd.run();
	JPanel p = new JPanel(new GridBagLayout());
	GridBagConstraints c = new GridBagConstraints();
	c.anchor = GridBagConstraints.WEST;
	c.insets = new Insets(3, 4, 3, 4);
	Object[][] rows = {{"Report:", kind}, {"", about}, {"What (crops, items or animals, commas; or all):", what}, {"Stat (Herds only):", stat}, {"Days back:", days},
			   {"Channel:", chan}, {"When (daily 20:00 / days Mon,Fri 08:00 / every 12 / once 2026-12-24 08:00):", when}};
	for(int i = 0; i < rows.length; i++) {
	    c.gridx = 0; c.gridy = i; c.fill = GridBagConstraints.NONE;
	    p.add(new JLabel((String)rows[i][0]), c);
	    c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL;
	    p.add((Component)rows[i][1], c);
	}
	while(true) {
	    if(JOptionPane.showConfirmDialog(owner, p, (s == null) ? "New report" : "Report #" + s.id, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != 0)
		return(null);
	    String err = SchedData.checkwhen(when.getText().trim());
	    if(err != null) {
		JOptionPane.showMessageDialog(owner, "When: " + err);
		continue;
	    }
	    SchedData.Report r = new SchedData.Report();
	    r.kind = Reports.KINDS[kind.getSelectedIndex()][0];
	    r.what = what.getText().trim().isEmpty() ? "all" : what.getText().trim();
	    if(r.kind.equals("herd") && (stat.getSelectedIndex() > 0))
		r.what = r.what + " " + Reports.HERDSTATS[stat.getSelectedIndex() - 1][0];
	    r.days = (Integer)days.getValue();
	    r.channel = DiscordHub.REPORTCHANS[chan.getSelectedIndex()][0];
	    r.when = when.getText().trim();
	    return(r);
	}
    }

    private void edit(SchedData.Report s) {
	SchedData.Report r = ask(s);
	if(r == null)
	    return;
	synchronized(data) {
	    if(s == null) {
		r.id = data.newid();
		r.last = System.currentTimeMillis();	/* due at the next time, not at once */
		data.reports.add(r);
	    } else {
		s.kind = r.kind; s.what = r.what; s.days = r.days; s.channel = r.channel; s.when = r.when;
	    }
	    data.save();
	}
	fire();
    }

    /* Shows a report in a window, without posting it. */
    private void preview(String kind, String what, int days) {
	new Thread(() -> {
		try {
		    Reports.Made m = Reports.make(kind, what, days, data);
		    ImageIcon ic = new ImageIcon(javax.imageio.ImageIO.read(m.png.toFile()));
		    SwingUtilities.invokeLater(() -> {
			    JDialog d = new JDialog(owner, Reports.title(Reports.kind(kind)), false);
			    JScrollPane sp = new JScrollPane(new JLabel(ic));
			    sp.getVerticalScrollBar().setUnitIncrement(24);
			    d.add(sp);
			    d.setSize(Math.min(ic.getIconWidth() + 40, 820), Math.min(ic.getIconHeight() + 60, 900));
			    d.setLocationRelativeTo(owner);
			    d.setVisible(true);
			});
		} catch(Exception e) {
		    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(owner, "No report: " + e.getMessage()));
		}
	}, "Report preview").start();
    }
}
