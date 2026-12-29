package haven.sched;

import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import haven.bot.*;

/* Schedule editor dialog. */
public class SchedDialog extends JDialog {
    public SchedData.Schedule result = null;
    private final SchedData data;
    private final JComboBox<String> acct = new JComboBox<>(), chr = new JComboBox<>();
    /* What to run: the same form as a scenario step. */
    private final BotForm what = new BotForm(false);
    private final JComboBox<String> wtype = new JComboBox<>(new String[] {"Every day at", "On these days at", "Every N hours", "Once at"});
    private final JTextField wtime = new JTextField("06:00", 6), whours = new JTextField("3", 4), wdate = new JTextField(10);
    private final JCheckBox[] wdays = new JCheckBox[7];
    private final JSpinner limit = new JSpinner(new SpinnerNumberModel(120, 5, 24 * 60, 5));
    private final JCheckBox on = new JCheckBox("On", true);
    private final JCheckBox record = new JCheckBox("Record runs (whole log and a screenshot; failures are always recorded)", true);
    /* What to do when its account is already running something. */
    private final JComboBox<String> busy = new JComboBox<>(new String[] {"Wait until the current run on that account is done", "Skip until the next scheduled time"});
    /* A long job makes way for the other jobs of its characters and starts again after them. */
    private final JCheckBox longjob = new JCheckBox("Runs whenever this character is free, and gets clear for its scheduled jobs (When isn't used)", false);
    /* Other characters running the same job at the same time. */
    private final JPanel helpers = new JPanel(new GridLayout(0, 3, 8, 0));
    /* One tick box per Account/Character the Scheduler knows. */
    private final Map<String, JCheckBox> helperboxes = new LinkedHashMap<>();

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
	longjob.setToolTipText("<html>What the character does when it has nothing else to do, such as landscaping or a scenario. The characters ticked under<br>" +
			       "Also run by get the same default job. Ten minutes before one of a character's scheduled jobs it gets clear (a landscaper dumps<br>" +
			       "its soil, a scenario ends after the step it is on) and logs out; when that job is over it starts again.</html>");
	row(top, c, y++, "Default job:", longjob);
	for(SchedData.Account a : data.accounts) {
	    for(String n : a.chars)
		helperbox(a.name, n);
	}
	JScrollPane hsp = new JScrollPane(helpers);
	hsp.setBorder(BorderFactory.createEmptyBorder());
	hsp.setPreferredSize(new Dimension(520, Math.min(120, Math.max(30, helpers.getPreferredSize().height + 6))));
	hsp.setToolTipText("<html>Tick other characters to run this same job at the same time, to get it done quicker.<br>" +
			   "One character per account. Landscaping and clearing split their 31x31 pieces between them. None ticked: this character alone.</html>");
	row(top, c, y++, "Also run by:", hsp);

	JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
	JButton ok = new JButton("OK"), cancel = new JButton("Cancel");
	ok.addActionListener(e -> ok(s));
	cancel.addActionListener(e -> dispose());
	btns.add(ok);
	btns.add(cancel);
	/* The client's riveted steel frame. */
	((JComponent)getContentPane()).setBorder(new javax.swing.border.CompoundBorder(new SteelLaf.Riveted(0), BorderFactory.createEmptyBorder(10, 12, 6, 12)));
	JScrollPane tsp = new JScrollPane(top);
	tsp.setBorder(BorderFactory.createEmptyBorder());
	getContentPane().add(tsp, BorderLayout.CENTER);
	getContentPane().add(btns, BorderLayout.SOUTH);

	load(s);
	showwhen();
	setLocationRelativeTo(owner);
	Sizes.fit(this, 760, 420);
    }

    /* The tick box for account a's character n, made when missing. Ticking it unticks the account's other characters. */
    private JCheckBox helperbox(String a, String n) {
	String k = a + "/" + n;
	JCheckBox b = helperboxes.get(k);
	if(b != null)
	    return(b);
	b = new JCheckBox(k);
	b.setOpaque(false);
	JCheckBox fb = b;
	b.addActionListener(e -> {
		if(fb.isSelected()) {
		    for(Map.Entry<String, JCheckBox> o : helperboxes.entrySet()) {
			if((o.getValue() != fb) && o.getKey().startsWith(a + "/"))
			    o.getValue().setSelected(false);
		    }
		}
	    });
	helperboxes.put(k, b);
	helpers.add(b);
	return(b);
    }

    /* The ticked helpers as the schedule keeps them: "Account/Character, ...". */
    private String helpertext() {
	List<String> ret = new ArrayList<>();
	for(Map.Entry<String, JCheckBox> e : helperboxes.entrySet()) {
	    if(e.getValue().isSelected())
		ret.add(e.getKey());
	}
	return(String.join(", ", ret));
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
	longjob.setSelected(s.longjob);
	for(String[] h : SchedData.helpers(s.helpers)) {
	    if(!h[1].isEmpty())
		helperbox(h[0], h[1]).setSelected(true);
	}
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
	problems.addAll(data.checkhelpers(a, helpertext()));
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
	r.longjob = longjob.isSelected();
	r.helpers = helpertext();
	SchedData.Account acc = data.account(a);
	if((acc != null) && !acc.chars.contains(ch))
	    acc.chars.add(ch);
	result = r;
	dispose();
    }
}
