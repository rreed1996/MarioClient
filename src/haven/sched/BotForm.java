package haven.sched;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;
import haven.bot.*;
import haven.bot.scripts.ScenarioBot;

/* Bot and settings form shared by the schedule editor and scenario steps. */
public class BotForm extends JPanel {
    private final JComboBox<String> bot = new JComboBox<>();
    private final JPanel form = new JPanel(new GridBagLayout());
    private final JTextField job = new JTextField(50);
    private final Map<String, Supplier<String>> getters = new LinkedHashMap<>();
    private final List<BotParams.Bot> bots = new ArrayList<>();
    private final List<Areas.Area> areas;
    private final boolean steps;
    private boolean building = false;

    public BotForm(boolean steps) {
	super(new GridBagLayout());
	this.steps = steps;
	List<Areas.Area> al;
	try {
	    al = new Areas("Scheduler").all();
	} catch(RuntimeException e) {
	    al = new ArrayList<>();
	}
	this.areas = al;
	for(BotParams.Bot b : BotParams.all()) {
	    if(steps && b.id.equals("scenario"))
		continue;
	    bots.add(b);
	    bot.addItem(b.title);
	}
	bot.addActionListener(e -> {if(!building) buildform(null);});
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(3, 6, 3, 6);
	c.anchor = GridBagConstraints.WEST;
	c.gridx = 0; c.gridy = 0; add(new JLabel("Run:"), c);
	c.gridx = 1; add(bot, c);
	c.gridx = 0; c.gridy = 1; c.gridwidth = 2; c.fill = GridBagConstraints.HORIZONTAL;
	form.setBorder(BorderFactory.createTitledBorder("Settings" + (steps ? " (any field may be a $VARIABLE, filled in when the scenario is scheduled)" : "")));
	add(form, c);
	c.gridwidth = 1; c.fill = GridBagConstraints.NONE;
	c.gridx = 0; c.gridy = 2; add(new JLabel(steps ? "Step:" : "Job:"), c);
	c.gridx = 1; add(job, c);
	buildform(null);
    }

    /* The job line. */
    public String job() {return(job.getText().trim());}

    /* Shows a job line: its bot chosen and its settings filled in. */
    public void setjob(String j) {
	Map<String, String> vals = BotParams.values(j);
	List<String> w = BotManager.words(j);
	String id = w.isEmpty() ? "" : w.get(0);
	for(int i = 0; i < bots.size(); i++) {
	    if(bots.get(i).id.equals(id)) {
		building = true;
		bot.setSelectedIndex(i);
		building = false;
	    }
	}
	buildform(vals);
	job.setText(j);
    }

    /* What still needs filling in (empty if fine). */
    public List<String> problems() {
	List<String> ret = new ArrayList<>();
	String j = job();
	if(j.isEmpty()) {
	    ret.add("choose what to run");
	    return(ret);
	}
	BotParams.Bot b = curbot();
	Map<String, String> v = BotParams.values(j);
	if((b != null) && (v != null))
	    for(String m : BotParams.missing(b.id, v)) ret.add("fill in " + m);
	for(Map.Entry<String, Supplier<String>> e : getters.entrySet())
	    if(!e.getKey().equals("name") && Character.isUpperCase(e.getKey().charAt(0)) && e.getValue().get().isEmpty())
		ret.add("fill in $" + e.getKey());
	return(ret);
    }

    private BotParams.Bot curbot() {
	int i = bot.getSelectedIndex();
	return((i < 0) ? null : bots.get(i));
    }

    /* Area names: only the areas with role, every area when it has none. */
    private String[] areanames(String role) {
	List<String> a = new ArrayList<>();
	for(Areas.Area ar : areas) {
	    if((role == null) || ar.has(role, null))
		a.add(ar.name);
	}
	a.sort(String.CASE_INSENSITIVE_ORDER);
	return(a.toArray(new String[0]));
    }

    /* "No area has the Sheep pen role ...", or null when one has. */
    private String norole(String role) {
	if((role == null) || (areanames(role).length > 0))
	    return(null);
	int c = role.indexOf(':');
	String r = ((c < 0) ? role : role.substring(0, c)).toLowerCase();
	return("No area has the " + Areas.pretty(r) + " role: give one that role in the game (Bots > Areas) or in the Areas tab.");
    }

    private static void ondoc(JTextField tf, Runnable r) {
	tf.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
		public void insertUpdate(javax.swing.event.DocumentEvent e) {r.run();}
		public void removeUpdate(javax.swing.event.DocumentEvent e) {r.run();}
		public void changedUpdate(javax.swing.event.DocumentEvent e) {r.run();}
	    });
    }

    /* Rebuilds the settings form for the chosen bot, filled from vals if given. */
    private void buildform(Map<String, String> vals) {
	building = true;
	form.removeAll();
	getters.clear();
	varcomps.clear();
	varnames.clear();
	BotParams.Bot b = curbot();
	GridBagConstraints c = new GridBagConstraints();
	c.insets = new Insets(2, 4, 2, 4);
	c.anchor = GridBagConstraints.WEST;
	int y = 0;
	JComboBox<?> scen = null;
	if(b != null) {
	    for(BotParams.P p : b.params) {
		String v = (vals != null) ? vals.getOrDefault(p.name, p.def) : p.def;
		JComponent ctl;
		Supplier<String> get;
		/* In a scenario step a $VARIABLE may stand for any value: such fields are typed in. */
		boolean var = steps && v.startsWith("$");
		switch(var ? BotParams.Kind.TEXT : p.kind) {
		case YESNO: {
		    JCheckBox cb = new JCheckBox("", v.toLowerCase().startsWith("y"));
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> cb.isSelected() ? "yes" : "no";
		    break;
		}
		case CHOICE: {
		    JComboBox<String> cb = new JComboBox<>(p.choices);
		    if(steps)
			cb.setEditable(true);
		    if(!v.isEmpty())
			cb.setSelectedItem(v);
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> {Object o = steps ? cb.getEditor().getItem() : cb.getSelectedItem(); return((o == null) ? "" : o.toString().trim());};
		    break;
		}
		case STONE: {
		    JComboBox<String> cb = new JComboBox<>(haven.bot.Paving.stonenames(areas).toArray(new String[0]));
		    cb.setEditable(true);
		    cb.setSelectedItem(v);
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> {Object o = cb.getEditor().getItem(); return((o == null) ? "" : o.toString().trim());};
		    break;
		}
		case TOOL: {
		    haven.bot.ToolLib.reload();
		    List<String> ts = new ArrayList<>(Collections.singletonList(""));
		    ts.addAll(haven.bot.ToolLib.names());
		    JComboBox<String> cb = new JComboBox<>(ts.toArray(new String[0]));
		    cb.setEditable(true);
		    cb.setSelectedItem(v);
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> {Object o = cb.getEditor().getItem(); return((o == null) ? "" : o.toString().trim());};
		    break;
		}
		case WOOD: {
		    haven.bot.Trees.reload();
		    List<String> ws = new ArrayList<>(Collections.singletonList(p.def));
		    ws.addAll(haven.bot.Trees.kindnames());
		    JComboBox<String> cb = new JComboBox<>(ws.toArray(new String[0]));
		    cb.setEditable(true);
		    cb.setSelectedItem(v.isEmpty() ? p.def : v);
		    cb.addActionListener(e -> updjob());
		    ctl = cb;
		    get = () -> {Object o = cb.getEditor().getItem(); return((o == null) ? "" : o.toString().trim());};
		    break;
		}
		case AREA:
		case SCENARIO: {
		    String[] names = (p.kind == BotParams.Kind.AREA) ? areanames(p.role) : scenarionames();
		    JComboBox<String> cb = new JComboBox<>(names);
		    cb.setEditable(true);
		    cb.setSelectedItem(v);
		    if(p.kind == BotParams.Kind.SCENARIO)
			scen = cb;
		    cb.addActionListener(e -> {if((p.kind == BotParams.Kind.SCENARIO) && !building) buildvars(cb, null); updjob();});
		    ctl = cb;
		    get = () -> {Object o = cb.getEditor().getItem(); return((o == null) ? "" : o.toString().trim());};
		    break;
		}
		default: {
		    JTextField tf = new JTextField(v, (!var && (p.kind == BotParams.Kind.NUMBER)) ? 6 : 24);
		    ondoc(tf, this::updjob);
		    ctl = tf;
		    get = () -> tf.getText().trim();
		}
		}
		JLabel l = new JLabel(p.label + (p.required ? " *" : "") + ":");
		l.setToolTipText(p.desc);
		ctl.setToolTipText(p.desc);
		c.gridx = 0; c.gridy = y; form.add(l, c);
		c.gridx = 1; form.add(ctl, c);
		/* Wrapped, so a long description doesn't push the form past the screen. */
		String warn = (p.kind == BotParams.Kind.AREA) ? norole(p.role) : null;
		c.gridx = 2; form.add(new JLabel("<html><body style='width:260px'>" + ((warn != null) ? ("<font color=#e07060>" + warn + "</font>") : ("<font color=gray>" + p.desc + "</font>")) + "</body></html>"), c);
		y++;
		getters.put(p.name, get);
	    }
	}
	if(scen != null)
	    buildvars(scen, vals);
	building = false;
	updjob();
	form.revalidate();
	form.repaint();
	/* A bot with more settings: the window grows to show them all, within the screen. */
	Window w = SwingUtilities.getWindowAncestor(this);
	if((w != null) && w.isShowing() && !(w instanceof Frame))
	    Sizes.grow(w);
	else if(w != null)
	    w.validate();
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
    /* The variables' names, so only their fields are dropped when another scenario is chosen (not Go to bed, network). */
    private final Set<String> varnames = new HashSet<>();

    private void buildvars(JComboBox<?> sc, Map<String, String> vals) {
	for(Component c : varcomps)
	    form.remove(c);
	varcomps.clear();
	getters.keySet().removeAll(varnames);
	varnames.clear();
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
	    Supplier<String> get;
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
		ondoc(tf, this::updjob);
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
	    varnames.add(v);
	}
	form.revalidate();
	form.repaint();
	updjob();
    }

    private void updjob() {
	if(building)
	    return;
	BotParams.Bot b = curbot();
	if(b == null)
	    return;
	Map<String, String> v = new LinkedHashMap<>();
	for(Map.Entry<String, Supplier<String>> e : getters.entrySet())
	    v.put(e.getKey(), e.getValue().get());
	job.setText(BotParams.job(b.id, v));
    }
}
