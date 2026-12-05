package haven.sched;

import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import haven.bot.*;

/**
 * The Scheduler's Scenarios tab (owner, 2026-12-04): make and change
 * scenarios here as in the game's Scenarios window. A step is added or
 * changed with the same bot form as a schedule (BotForm), where any field
 * may hold a $VARIABLE filled in when the scenario is scheduled. Saved in
 * the shared scenarios.txt (re-read before every change, so the game's
 * edits aren't lost); a game started afterwards uses them, and the next
 * game start sends them to the shared database.
 */
public class ScenarioTab extends JPanel {
    private final DefaultListModel<String> snames = new DefaultListModel<>(), steps = new DefaultListModel<>();
    private final JList<String> slist = new JList<>(snames), steplist = new JList<>(steps);
    private final JCheckBox stop = new JCheckBox("Stop at the first step that fails (else go on with the next)");
    private final JLabel title = new JLabel(" ");
    private List<Integer> ids = new ArrayList<>();
    private boolean filling = false;

    public ScenarioTab() {
	super(new BorderLayout(8, 8));
	setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
	slist.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
	steplist.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
	slist.addListSelectionListener(e -> {if(!e.getValueIsAdjusting() && !filling) showsteps();});
	steplist.addMouseListener(new java.awt.event.MouseAdapter() {
		public void mouseClicked(java.awt.event.MouseEvent e) {
		    if(e.getClickCount() == 2)
			editstep(false);
		}
	    });

	JPanel left = new JPanel(new BorderLayout(4, 4));
	left.add(new JLabel("Scenarios"), BorderLayout.NORTH);
	left.add(new JScrollPane(slist), BorderLayout.CENTER);
	JPanel lb = new JPanel(new GridLayout(0, 2, 4, 4));
	lb.add(button("New", this::newscen));
	lb.add(button("Rename", this::rename));
	lb.add(button("Delete", this::delscen));
	lb.add(button("Copy", this::copyscen));
	left.add(lb, BorderLayout.SOUTH);
	left.setPreferredSize(new Dimension(260, 300));

	JPanel right = new JPanel(new BorderLayout(4, 4));
	JPanel rt = new JPanel(new GridLayout(0, 1));
	title.setFont(title.getFont().deriveFont(Font.BOLD));
	rt.add(title);
	rt.add(stop);
	stop.addActionListener(e -> change(s -> s.stoponfail = stop.isSelected()));
	right.add(rt, BorderLayout.NORTH);
	right.add(new JScrollPane(steplist), BorderLayout.CENTER);
	JPanel rb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
	rb.add(button("Add step", () -> editstep(true)));
	rb.add(button("Change step", () -> editstep(false)));
	rb.add(button("Remove step", this::delstep));
	rb.add(button("Up", () -> movestep(-1)));
	rb.add(button("Down", () -> movestep(1)));
	JPanel rs = new JPanel(new BorderLayout());
	rs.add(rb, BorderLayout.NORTH);
	rs.add(new JLabel("<html><font color=gray>Steps run first to last. Use $NAME in a step for a value given when the scenario is scheduled (e.g. field=$FIELD); "
			  + "the schedule window then asks for it. Games that are running see changes when they next start.</font></html>"), BorderLayout.SOUTH);
	right.add(rs, BorderLayout.SOUTH);

	add(left, BorderLayout.WEST);
	add(right, BorderLayout.CENTER);
	refresh(-1);
    }

    private static JButton button(String text, Runnable r) {
	JButton b = new JButton(text);
	b.addActionListener(e -> r.run());
	return(b);
    }

    private Scenarios.Scenario cur(Scenarios sc) {
	int i = slist.getSelectedIndex();
	return((i < 0) || (i >= ids.size()) ? null : sc.get(ids.get(i)));
    }

    /** The list again from the file; keeps scenario id selected (-1: the first). */
    private void refresh(int id) {
	filling = true;
	Scenarios sc = Scenarios.reload();
	snames.clear();
	ids = new ArrayList<>();
	for(Scenarios.Scenario s : sc.all()) {
	    snames.addElement(s.name + "  (" + s.steps.size() + " step" + ((s.steps.size() == 1) ? "" : "s") + ")");
	    ids.add(s.id);
	}
	int i = ids.indexOf(id);
	if((i < 0) && !ids.isEmpty())
	    i = 0;
	if(i >= 0)
	    slist.setSelectedIndex(i);
	filling = false;
	showsteps();
    }

    private void showsteps() {
	int sel = steplist.getSelectedIndex();
	steps.clear();
	Scenarios.Scenario s = cur(Scenarios.get());
	title.setText((s == null) ? "No scenario chosen" : s.name);
	stop.setEnabled(s != null);
	if(s != null) {
	    stop.setSelected(s.stoponfail);
	    int n = 1;
	    for(String st : s.steps)
		steps.addElement((n++) + ".  " + st);
	}
	if((sel >= 0) && (sel < steps.size()))
	    steplist.setSelectedIndex(sel);
    }

    /** Re-reads the file, applies f to the chosen scenario and saves (so the game's changes in between are kept). */
    private void change(java.util.function.Consumer<Scenarios.Scenario> f) {
	if(filling)
	    return;
	int i = slist.getSelectedIndex();
	if((i < 0) || (i >= ids.size()))
	    return;
	int id = ids.get(i);
	Scenarios sc = Scenarios.reload();
	Scenarios.Scenario s = sc.get(id);
	if(s == null) {
	    JOptionPane.showMessageDialog(this, "That scenario is gone (deleted in the game?).");
	    refresh(-1);
	    return;
	}
	f.accept(s);
	sc.save();
	refresh(id);
    }

    private void newscen() {
	String n = JOptionPane.showInputDialog(this, "Name of the new scenario:", "Scenario");
	if((n == null) || n.trim().isEmpty())
	    return;
	Scenarios.Scenario s = Scenarios.reload().create(n.trim());
	refresh(s.id);
    }

    private void copyscen() {
	Scenarios sc = Scenarios.reload();
	Scenarios.Scenario s = cur(sc);
	if(s == null)
	    return;
	Scenarios.Scenario c = sc.create(s.name + " copy");
	c.stoponfail = s.stoponfail;
	c.steps.addAll(s.steps);
	sc.save();
	refresh(c.id);
    }

    private void rename() {
	Scenarios.Scenario s = cur(Scenarios.get());
	if(s == null)
	    return;
	String n = JOptionPane.showInputDialog(this, "New name (schedules that run it by its old name need changing too):", s.name);
	if((n == null) || n.trim().isEmpty())
	    return;
	Scenarios.Scenario other = Scenarios.reload().byname(n.trim());
	if((other != null) && (other.id != s.id)) {
	    JOptionPane.showMessageDialog(this, "There is a scenario called " + other.name + " already.");
	    return;
	}
	change(x -> x.name = n.trim());
    }

    private void delscen() {
	Scenarios sc = Scenarios.reload();
	Scenarios.Scenario s = cur(sc);
	if(s == null)
	    return;
	if(JOptionPane.showConfirmDialog(this, "Delete the scenario " + s.name + " and its " + s.steps.size() + " step(s)?", "Delete", JOptionPane.YES_NO_OPTION) != 0)
	    return;
	sc.remove(s);
	refresh(-1);
    }

    private void editstep(boolean add) {
	Scenarios.Scenario s = cur(Scenarios.get());
	if(s == null) {
	    JOptionPane.showMessageDialog(this, "Choose or make a scenario first.");
	    return;
	}
	int at = steplist.getSelectedIndex();
	if(!add && ((at < 0) || (at >= s.steps.size())))
	    return;
	String old = add ? null : s.steps.get(at);
	String j = StepDialog.ask(this, add ? "Add a step to " + s.name : "Change step " + (at + 1) + " of " + s.name, old);
	if(j == null)
	    return;
	change(x -> {
		if(add) {
		    int p = ((at >= 0) && (at < x.steps.size())) ? at + 1 : x.steps.size();
		    x.steps.add(p, j);
		} else if(at < x.steps.size()) {
		    x.steps.set(at, j);
		}
	    });
	steplist.setSelectedIndex(add ? Math.min(steps.size() - 1, (at >= 0) ? at + 1 : steps.size() - 1) : at);
    }

    private void delstep() {
	int at = steplist.getSelectedIndex();
	if(at < 0)
	    return;
	change(x -> {if(at < x.steps.size()) x.steps.remove(at);});
    }

    private void movestep(int dir) {
	int at = steplist.getSelectedIndex(), to = at + dir;
	if((at < 0) || (to < 0) || (to >= steps.size()))
	    return;
	change(x -> {if((at < x.steps.size()) && (to < x.steps.size())) Collections.swap(x.steps, at, to);});
	steplist.setSelectedIndex(to);
    }

    /** A step's editor: the schedule window's bot form (owner). */
    static class StepDialog extends JDialog {
	private final BotForm form = new BotForm(true);
	private String result = null;

	private StepDialog(Component owner, String title, String job) {
	    super(SwingUtilities.getWindowAncestor(owner), title, ModalityType.APPLICATION_MODAL);
	    if(job != null)
		form.setjob(job);
	    JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
	    JButton ok = new JButton("OK"), cancel = new JButton("Cancel");
	    ok.addActionListener(e -> {
		    List<String> p = form.problems();
		    if(!p.isEmpty()) {
			JOptionPane.showMessageDialog(this, "Please " + String.join(", ", p) + ".");
			return;
		    }
		    result = form.job();
		    dispose();
		});
	    cancel.addActionListener(e -> dispose());
	    btns.add(ok);
	    btns.add(cancel);
	    ((JComponent)getContentPane()).setBorder(new javax.swing.border.CompoundBorder(new SteelLaf.Riveted(0), BorderFactory.createEmptyBorder(10, 12, 6, 12)));
	    JScrollPane sp = new JScrollPane(form);
	    sp.setBorder(BorderFactory.createEmptyBorder());
	    getContentPane().add(sp, BorderLayout.CENTER);
	    getContentPane().add(btns, BorderLayout.SOUTH);
	    pack();
	    setSize(Math.max(getWidth(), 760), Math.min(Math.max(getHeight(), 320), 680));
	    setLocationRelativeTo(owner);
	}

	/** The step's job line, or null if cancelled. */
	static String ask(Component owner, String title, String job) {
	    StepDialog d = new StepDialog(owner, title, job);
	    d.setVisible(true);
	    return(d.result);
	}
    }
}
