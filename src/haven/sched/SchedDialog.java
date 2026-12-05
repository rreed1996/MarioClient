package haven.sched;

import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import haven.bot.*;
import haven.bot.scripts.ScenarioBot;

/**
 * The Scheduler's schedule editor: account and character; what to run, a
 * bot with its settings as a form (BotParams: areas from the saved areas,
 * with the bot's role first, choices, yes/no, numbers, text) or a scenario
 * with a field per $VARIABLE in its steps; when; a time limit. The job line
 * follows the form and can be edited by hand.
 */
public class SchedDialog extends JDialog {
    public SchedData.Schedule result = null;
    private final SchedData data;
    private final JComboBox<String> acct = new JComboBox<>(), chr = new JComboBox<>(), bot = new JComboBox<>();
    private final JPanel form = new JPanel(new GridBagLayout());
    private final JTextField job = new JTextField(50);
    private final Map<String, java.util.function.Supplier<String>> getters = new LinkedHashMap<>();
    private final List<BotParams.Bot> bots = new ArrayList<>();
    private final List<Areas.Area> areas;
    private final JComboBox<String> wtype = new JComboBox<>(new String[] {"Every day at", "On these days at", "Every N hours", "Once at"});
    private final JTextField wtime = new JTextField("06:00", 6), whours = new JTextField("3", 4), wdate = new JTextField(10);
    private final JCheckBox[] wdays = new JCheckBox[7];
    private final JSpinner limit = new JSpinner(new SpinnerNumberModel(120, 5, 24 * 60, 5));
    private final JCheckBox on = new JCheckBox("On", true);
    private final JCheckBox record = new JCheckBox("Record runs (whole log and a screenshot; failures are always recorded)", true);
    /* Owner: what to do when its account is already running something. */
    private final JComboBox<String> busy = new JComboBox<>(new String[] {"Wait until the current run on that account is done", "Skip until the next scheduled time"});
    private boolean building = false;

    public SchedDialog(Frame owner, SchedData data, SchedData.Schedule s) {
	super(owner, (s == null) ? "Add schedule" : "Edit schedule", true);
	this.data = data;
	List<Areas.Area> al;
	try {
	    al = new Areas("Scheduler").all();
	} catch(RuntimeException e) {
	    al = new ArrayList<>();
	}
	this.areas = al;
	for(SchedData.Account a : data.accounts)
	    acct.addItem(a.name);
	chr.setEditable(true);
	acct.addActionListener(e -> fillchars());
	for(BotParams.Bot b : BotParams.all()) {
	    bots.add(b);
	    bot.addItem(b.title);
	}
	bot.addActionListener(e -> buildform(null));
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
	row(top, c, y++, "Run:", bot);
	c.gridx = 0; c.gridy = y++; c.gridwidth = 2; c.fill = GridBagConstraints.HORIZONTAL;
	form.setBorder(BorderFactory.createTitledBorder("Settings"));
	top.add(form, c);
	c.gridwidth = 1; c.fill = GridBagConstraints.NONE;
	row(top, c, y++, "Job:", job);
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

    private BotParams.Bot curbot() {
	int i = bot.getSelectedIndex();
	return((i < 0) ? null : bots.get(i));
    }

    /** Area names, the ones with role first. */
    private String[] areanames(String role) {
	List<String> a = new ArrayList<>(), b = new ArrayList<>();
	for(Areas.Area ar : areas)
	    (((role != null) && ar.has(role, null)) ? a : b).add(ar.name);
	a.sort(String.CASE_INSENSITIVE_ORDER);
	b.sort(String.CASE_INSENSITIVE_ORDER);
	a.addAll(b);
	return(a.toArray(new String[0]));
    }

    /** Rebuilds the settings form for the chosen bot, filled from vals if given. */
    private void buildform(Map<String, String> vals) {
	building = true;
	form.removeAll();
	getters.clear();
	BotParams.Bot b = curbot();
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(2, 4, 2, 4);
	c.anchor = GridBagConstraints.WEST;
	int y = 0;
	if(b != null) {
	    for(BotParams.P p : b.params) {
		String v = (vals != null) ? vals.getOrDefault(p.name, p.def) : p.def;
		JComponent ctl;
		java.util.function.Supplier<String> get;
		switch(p.kind) {
		case YESNO: {
		    JCheckBox cb = new JCheckBox("", v.toLowerCase().startsWith("y"));
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> cb.isSelected() ? "yes" : "no";
		    break;
		}
		case CHOICE: {
		    JComboBox<String> cb = new JComboBox<>(p.choices);
		    if(!v.isEmpty())
			cb.setSelectedItem(v);
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> (String)cb.getSelectedItem();
		    break;
		}
		case AREA:
		case SCENARIO: {
		    String[] names = (p.kind == BotParams.Kind.AREA) ? areanames(p.role) : scenarionames();
		    JComboBox<String> cb = new JComboBox<>(names);
		    cb.setEditable(true);
		    cb.setSelectedItem(v);
		    cb.addActionListener(e -> {if(p.kind == BotParams.Kind.SCENARIO) buildvars(cb, vals); updjob();});
		    ctl = cb;
		    get = () -> {Object o = cb.getEditor().getItem(); return((o == null) ? "" : o.toString().trim());};
		    break;
		}
		default: {
		    JTextField tf = new JTextField(v, (p.kind == BotParams.Kind.NUMBER) ? 6 : 24);
		    tf.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			    public void insertUpdate(javax.swing.event.DocumentEvent e) {updjob();}
			    public void removeUpdate(javax.swing.event.DocumentEvent e) {updjob();}
			    public void changedUpdate(javax.swing.event.DocumentEvent e) {updjob();}
			});
		    ctl = tf;
		    get = () -> tf.getText().trim();
		}
		}
		JLabel l = new JLabel(p.label + (p.required ? " *" : "") + ":");
		l.setToolTipText(p.desc);
		ctl.setToolTipText(p.desc);
		c.gridx = 0; c.gridy = y; form.add(l, c);
		c.gridx = 1; form.add(ctl, c);
		c.gridx = 2; form.add(new JLabel("<html><font color=gray>" + p.desc + "</font></html>"), c);
		y++;
		getters.put(p.name, get);
	    }
	}
	building = false;
	if((b != null) && b.id.equals("scenario"))
	    for(Component cc : form.getComponents()) {
		if(cc instanceof JComboBox) {
		    buildvars((JComboBox<?>)cc, vals);
		    break;
		}
	    }
	updjob();
	form.revalidate();
	form.repaint();
    }

    private String[] scenarionames() {
	List<String> ret = new ArrayList<>();
	try {
	    for(Scenarios.Scenario s : Scenarios.get().all())
		ret.add(s.name);
	} catch(RuntimeException e) {
	}
	return(ret.toArray(new String[0]));
    }

    /* Scenario variables: one field per $NAME in the chosen scenario's steps. */
    private final List<Component> varcomps = new ArrayList<>();

    private void buildvars(JComboBox<?> sc, Map<String, String> vals) {
	for(Component c : varcomps)
	    form.remove(c);
	varcomps.clear();
	getters.keySet().removeIf(k -> !k.equals("name"));
	Object o = sc.getEditor().getItem();
	Scenarios.Scenario s = null;
	try {
	    s = (o == null) ? null : Scenarios.get().byname(o.toString().trim());
	} catch(RuntimeException e) {
	}
	if(s == null) {
	    form.revalidate();
	    return;
	}
	Set<String> vars = new TreeSet<>();
	for(String st : s.steps)
	    vars.addAll(ScenarioBot.variables(st));
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(2, 4, 2, 4);
	c.anchor = GridBagConstraints.WEST;
	int y = 10;
	for(String v : vars) {
	    String cur = (vals != null) ? vals.getOrDefault(v, "") : "";
	    JComponent ctl;
	    java.util.function.Supplier<String> get;
	    if(v.toUpperCase().contains("AREA") || v.toUpperCase().contains("FIELD")) {
		JComboBox<String> cb = new JComboBox<>(areanames(null));
		cb.setEditable(true);
		cb.setSelectedItem(cur);
		cb.addActionListener(e -> updjob());
		ctl = cb;
		get = () -> {Object x = cb.getEditor().getItem(); return((x == null) ? "" : x.toString().trim());};
	    } else if(v.toUpperCase().contains("MODE")) {
		JComboBox<String> cb = new JComboBox<>(new String[] {"bulk", "quality"});
		cb.setEditable(true);
		if(!cur.isEmpty())
		    cb.setSelectedItem(cur);
		cb.addActionListener(e -> updjob());
		ctl = cb;
		get = () -> {Object x = cb.getEditor().getItem(); return((x == null) ? "" : x.toString().trim());};
	    } else {
		JTextField tf = new JTextField(cur, 20);
		tf.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			public void insertUpdate(javax.swing.event.DocumentEvent e) {updjob();}
			public void removeUpdate(javax.swing.event.DocumentEvent e) {updjob();}
			public void changedUpdate(javax.swing.event.DocumentEvent e) {updjob();}
		    });
		ctl = tf;
		get = () -> tf.getText().trim();
	    }
	    JLabel l = new JLabel("$" + v + " *:");
	    c.gridx = 0; c.gridy = y; form.add(l, c); varcomps.add(l);
	    c.gridx = 1; form.add(ctl, c); varcomps.add(ctl);
	    JLabel h = new JLabel("<html><font color=gray>used in the scenario's steps</font></html>");
	    c.gridx = 2; form.add(h, c); varcomps.add(h);
	    y++;
	    getters.put(v, get);
	}
	form.revalidate();
	form.repaint();
    }

    private void updjob() {
	if(building)
	    return;
	BotParams.Bot b = curbot();
	if(b == null)
	    return;
	Map<String, String> v = new LinkedHashMap<>();
	for(Map.Entry<String, java.util.function.Supplier<String>> e : getters.entrySet())
	    v.put(e.getKey(), e.getValue().get());
	job.setText(BotParams.job(b.id, v));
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
	    buildform(null);
	    return;
	}
	acct.setSelectedItem(s.account);
	fillchars();
	chr.setSelectedItem(s.chr);
	Map<String, String> vals = BotParams.values(s.job);
	List<String> w = BotManager.words(s.job);
	String id = w.isEmpty() ? "" : w.get(0);
	for(int i = 0; i < bots.size(); i++) {
	    if(bots.get(i).id.equals(id)) {
		building = true;
		bot.setSelectedIndex(i);
		building = false;
	    }
	}
	buildform(vals);
	job.setText(s.job);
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
	String j = job.getText().trim();
	String w = whentext();
	String bad = SchedData.checkwhen(w);
	List<String> problems = new ArrayList<>();
	if((a == null) || a.isEmpty()) problems.add("choose an account");
	if(ch.isEmpty()) problems.add("give a character");
	if(j.isEmpty()) problems.add("choose what to run");
	if(bad != null) problems.add("when: " + bad);
	BotParams.Bot b = curbot();
	Map<String, String> v = BotParams.values(j);
	if((b != null) && (v != null))
	    for(String m : BotParams.missing(b.id, v)) problems.add("fill in " + m);
	for(Map.Entry<String, java.util.function.Supplier<String>> e : getters.entrySet())
	    if(!e.getKey().equals("name") && Character.isUpperCase(e.getKey().charAt(0)) && e.getValue().get().isEmpty())
		problems.add("fill in $" + e.getKey());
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
