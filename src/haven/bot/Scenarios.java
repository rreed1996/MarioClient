package haven.bot;

import java.util.*;

/**
 * Scenarios: named, ordered lists of bot steps, run first to last by
 * the "scenario" bot (in game, from the scheduler, or by the external
 * scheduler app through auto-run). Each step is a job line as typed in
 * the bot menu, e.g. "deposit mode=bulk" or "fetch item=seed-flax count=10".
 *
 * A scenario either stops at the first step that fails (the default) or
 * goes on with the next one.
 *
 * Shared by all characters, in ~/.haven-bot/scenarios.txt:
 *   scenario<TAB>id<TAB>name<TAB>stop|continue
 *   step<TAB>job line
 */
public class Scenarios {
    private static final String FILE = "scenarios.txt";
    private static Scenarios instance = null;

    public static class Scenario {
	public final int id;
	public String name;
	public boolean stoponfail = true;
	public final List<String> steps = new ArrayList<>();

	Scenario(int id, String name) {
	    this.id = id;
	    this.name = name;
	}
    }

    private final List<Scenario> list = new ArrayList<>();
    private int nextid = 1;

    private Scenarios() {
	Scenario cur = null;
	for(String ln : Store.read(FILE)) {
	    String[] p = ln.split("\t", -1);
	    try {
		if(p[0].equals("scenario")) {
		    cur = new Scenario(Integer.parseInt(p[1]), p[2]);
		    cur.stoponfail = !((p.length > 3) && p[3].equals("continue"));
		    list.add(cur);
		    nextid = Math.max(nextid, cur.id + 1);
		} else if(p[0].equals("step") && (cur != null) && (p.length > 1) && !p[1].trim().isEmpty()) {
		    cur.steps.add(p[1].trim());
		}
	    } catch(RuntimeException e) {
	    }
	}
    }

    public static synchronized Scenarios get() {
	if(instance == null)
	    instance = new Scenarios();
	return(instance);
    }

    /** Reads the file again (the Scheduler's Scenarios tab, before each change: the game may have changed it). */
    public static synchronized Scenarios reload() {
	instance = new Scenarios();
	return(instance);
    }

    public synchronized void save() {
	List<String> out = new ArrayList<>();
	for(Scenario s : list) {
	    out.add(String.join("\t", "scenario", String.valueOf(s.id), s.name.replace('\t', ' '), s.stoponfail ? "stop" : "continue"));
	    for(String st : s.steps)
		out.add("step\t" + st.replace('\t', ' '));
	}
	Store.write(FILE, out);
    }

    public synchronized List<Scenario> all() {return(new ArrayList<>(list));}

    public synchronized Scenario get(int id) {
	for(Scenario s : list) {
	    if(s.id == id)
		return(s);
	}
	return(null);
    }

    public synchronized Scenario byname(String name) {
	for(Scenario s : list) {
	    if(s.name.equalsIgnoreCase(name.trim()))
		return(s);
	}
	return(null);
    }

    /** A new, empty scenario with a free name based on name. */
    public synchronized Scenario create(String name) {
	String n = name;
	for(int i = 2; byname(n) != null; i++)
	    n = name + " " + i;
	int sid = nextid + new Random().nextInt(10000);	/* unlikely to clash with another computer's (shared setup) */
	nextid = sid + 1;
	Scenario s = new Scenario(sid, n);
	list.add(s);
	save();
	return(s);
    }

    public synchronized void remove(Scenario s) {
	list.remove(s);
	save();
    }

    /** Moves a scenario up (-1) or down (1) in the list. */
    public synchronized void move(Scenario s, int dir) {
	int i = list.indexOf(s), j = i + dir;
	if((i < 0) || (j < 0) || (j >= list.size()))
	    return;
	Collections.swap(list, i, j);
	save();
    }
}
