package haven.sched;

import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import haven.bot.*;

/**
 * The Scheduler's schedule editor: account and character; what to run (a
 * BotForm: a bot with its settings as a form, or a scenario with a field
 * per $VARIABLE in its steps; the job line follows the form and can be
 * edited by hand); when; a time limit; recording; what to do when its
 * account is busy.
 */
public class SchedDialog extends JDialog {
    public SchedData.Schedule result = null;
    private final SchedData data;
    private final JComboBox<String> acct = new JComboBox<>(), chr = new JComboBox<>();
    /* What to run: the same form as a scenario step (owner). */
    private final BotForm what = new BotForm(false);
    private final JComboBox<String> wtype = new JComboBox<>(new String[] {"Every day at", "On these days at", "Every N hours", "Once at"});
    private final JTextField wtime = new JTextField("06:00", 6), whours = new JTextField("3", 4), wdate = new JTextField(10);
    private final JCheckBox[] wdays = new JCheckBox[7];
    private final JSpinner limit = new JSpinner(new SpinnerNumberModel(120, 5, 24 * 60, 5));
    private final JCheckBox on = new JCheckBox("On", true);
    private final JCheckBox record = new JCheckBox("Record runs (whole log and a screenshot; failures are always recorded)", true);
    /* Owner: what to do when its account is already running something. */
    private final JComboBox<String> busy = new JComboBox<>(new String[] {"Wait until the current run on that account is done", "Skip until the next scheduled time"});

    public SchedDialog(Frame owner, SchedData data, SchedData.Schedule s) {
	super(owner, (s == null) ? "Add schedule" : "Edit schedule", true);
	this.data = data;
	for(SchedData.Account a : data.accounts)
	    acct.addItem(a.name);
	chr.setEditable(true);
	acct.addActionListener(e -> fillchars());
	String[] dn = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
	for(int i = 0; i < 7; i++)
	    wdays[i] = new JCheckBox(dn[i], i < 5);
	wdate.setText(new java.text.SimpleDateFormat("yyyy-MM-dd").format(new Date()));

	JPanel top = new JPanel(new GridBagLayout());
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(3, 6, 3, 6);
	c.anchor = GridBagConstraints.WEST;
	int y = 0;
	row(top, c, y++, "Account:", acct);
	row(top, c, y++, "Character:", chr);
	c.gridx = 0; c.gridy = y++; c.gridwidth = 2; c.fill = GridBagConstraints.HORIZONTAL;
	top.add(what, c);
	c.gridwidth = 1; c.fill = GridBagConstraints.NONE;
	JPanel when = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
	when.add(wtype);
	when.add(wtime);
	for(JCheckBox d : wdays)
	    when.add(d);
	when.add(whours);
	when.add(new JLabel("date (YYYY-MM-DD):"));
	when.add(wdate);
	wtype.addActionListener(e -> showwhen());
	row(top, c, y++, "When:", when);
	JPanel lim = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
	lim.add(limit);
	lim.add(new JLabel("minutes at most"));
	lim.add(on);
	row(top, c, y++, "Time limit:", lim);
	row(top, c, y++, "Recording:", record);
	row(top, c, y++, "If its account is busy:", busy);

	JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
	JButton ok = new JButton("OK"), cancel = new JButton("Cancel");
	ok.addActionListener(e -> ok(s));
	cancel.addActionListener(e -> dispose());
	btns.add(ok);
	btns.add(cancel);
	/* The client's riveted steel frame (owner). */
	((JComponent)getContentPane()).setBorder(new javax.swing.border.CompoundBorder(new SteelLaf.Riveted(0), BorderFactory.createEmptyBorder(10, 12, 6, 12)));
	JScrollPane tsp = new JScrollPane(top);
	tsp.setBorder(BorderFactory.createEmptyBorder());
	getContentPane().add(tsp, BorderLayout.CENTER);
	getContentPane().add(btns, BorderLayout.SOUTH);

	load(s);
	showwhen();
	pack();
	setSize(Math.max(getWidth(), 760), Math.min(Math.max(getHeight(), 420), 720));
	setLocationRelativeTo(owner);
    }

    private static void row(JPanel p, GridBagConstraints c, int y, String label, JComponent comp) {
	c.gridx = 0; c.gridy = y;
	p.add(new JLabel(label), c);
	c.gridx = 1;
	p.add(comp, c);
    }

    private void fillchars() {
	Object cur = chr.getEditor().getItem();
	chr.removeAllItems();
	SchedData.Account a = data.account((String)acct.getSelectedItem());
	if(a != null) {
	    for(String n : a.chars)
		chr.addItem(n);
	}
	if((cur != null) && !cur.toString().isEmpty() && (a != null) && a.chars.contains(cur.toString()))
	    chr.setSelectedItem(cur);
    }

    private void showwhen() {
	int t = wtype.getSelectedIndex();
	wtime.setVisible(t != 2);
	for(JCheckBox d : wdays)
	    d.setVisible(t == 1);
	whours.setVisible(t == 2);
	wdate.setVisible(t == 3);
	for(Component c : wdate.getParent().getComponents()) {
	    if((c instanceof JLabel) && ((JLabel)c).getText().startsWith("date"))
		c.setVisible(t == 3);
	}
	validate();
    }

    private String whentext() {
	switch(wtype.getSelectedIndex()) {
	case 0: return("daily " + wtime.getText().trim());
	case 1: {
	    String[] dn = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
	    List<String> ds = new ArrayList<>();
	    for(int i = 0; i < 7; i++)
		if(wdays[i].isSelected()) ds.add(dn[i]);
	    return("days " + String.join(",", ds) + " " + wtime.getText().trim());
	}
	case 2: return("every " + whours.getText().trim());
	default: return("once " + wdate.getText().trim() + " " + wtime.getText().trim());
	}
    }

    private void load(SchedData.Schedule s) {
	if(s == null) {
	    fillchars();
	    return;
	}
	acct.setSelectedItem(s.account);
	fillchars();
	chr.setSelectedItem(s.chr);
	what.setjob(s.job);
	String[] ww = s.when.trim().split("\\s+");
	switch(ww[0]) {
	case "days":
	    wtype.setSelectedIndex(1);
	    for(int i = 0; i < 7; i++)
		wdays[i].setSelected(ww[1].toLowerCase().contains(new String[] {"mon", "tue", "wed", "thu", "fri", "sat", "sun"}[i]));
	    wtime.setText(ww[2]);
	    break;
	case "every":
	    wtype.setSelectedIndex(2);
	    whours.setText(ww[1]);
	    break;
	case "once":
	    wtype.setSelectedIndex(3);
	    wdate.setText(ww[1]);
	    wtime.setText(ww[2]);
	    break;
	default:
	    wtype.setSelectedIndex(0);
	    if(ww.length > 1)
		wtime.setText(ww[1]);
	}
	limit.setValue(s.limit);
	on.setSelected(s.on);
	record.setSelected(s.record);
	busy.setSelectedIndex(s.waitbusy ? 0 : 1);
    }

    private void ok(SchedData.Schedule s) {
	String a = (String)acct.getSelectedItem();
	Object co = chr.getEditor().getItem();
	String ch = (co == null) ? "" : co.toString().trim();
	String j = what.job();
	String w = whentext();
	String bad = SchedData.checkwhen(w);
	List<String> problems = new ArrayList<>();
	if((a == null) || a.isEmpty()) problems.add("choose an account");
	if(ch.isEmpty()) problems.add("give a character");
	problems.addAll(what.problems());
	if(bad != null) problems.add("when: " + bad);
	if(!problems.isEmpty()) {
	    JOptionPane.showMessageDialog(this, "Please " + String.join(", ", problems) + ".");
	    return;
	}
	SchedData.Schedule r = (s != null) ? s : new SchedData.Schedule();
	r.account = a;
	r.chr = ch;
	r.job = j;
	r.when = w;
	r.limit = (Integer)limit.getValue();
	r.on = on.isSelected();
	r.record = record.isSelected();
	r.waitbusy = (busy.getSelectedIndex() == 0);
	SchedData.Account acc = data.account(a);
	if((acc != null) && !acc.chars.contains(ch))
	    acc.chars.add(ch);
	result = r;
	dispose();
    }
}
