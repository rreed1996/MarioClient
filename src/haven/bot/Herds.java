package haven.bot;

import haven.*;
import java.util.*;

/*
 * Herd ranking: settings per kind of animal, each animal's score from its roster
 * stats, and which animals to keep or cull.
 * File herds.txt, one "kind.key = value" per line (sheep.keepf = 4).
 */
public class Herds {
    public static final String FILE = "herds.txt";
    public static final String[] KINDS = {"sheep", "goat", "cattle", "pig", "horse"};
    public static final String[] KINDNAMES = {"Sheep", "Goats", "Cattle", "Pigs", "Horses"};

    /* Which stats each kind has beyond meat and hide: settings tagged with another are left out. */
    private static final Map<String, Set<String>> USES = new HashMap<>();
    static {
	USES.put("sheep", new HashSet<>(Arrays.asList("milk", "wool")));
	USES.put("goat", new HashSet<>(Arrays.asList("milk", "wool")));
	USES.put("cattle", new HashSet<>(Arrays.asList("milk")));
	USES.put("pig", new HashSet<>(Arrays.asList("truf")));
	USES.put("horse", new HashSet<>(Arrays.asList("stam", "end", "meta")));
    }

    public static boolean uses(String kind, String stat) {
	return((stat == null) || USES.getOrDefault(kind, Collections.emptySet()).contains(stat));
    }

    public static class Setting {
	public final String key, label, def, tip;
	public final boolean yesno;
	/* Free text (a tool's name), not a number. */
	public final boolean text;
	/* The stat it belongs to (milk, wool, truf, stam, end, meta), or null for every kind. */
	public final String stat;
	Setting(String key, String label, String def, boolean yesno, String tip) {
	    this(key, label, def, yesno, tip, null);
	}
	Setting(String key, String label, String def, boolean yesno, String tip, String stat) {
	    this(key, label, def, yesno, false, tip, stat);
	}
	Setting(String key, String label, String def, boolean yesno, boolean text, String tip, String stat) {
	    this.key = key; this.label = label; this.def = def; this.yesno = yesno; this.text = text; this.tip = tip; this.stat = stat;
	}
	public boolean applies(String kind) {return(uses(kind, stat));}
    }

    public static final List<Setting> SETTINGS = Arrays.asList(
	new Setting("keepf", "Adult females to keep", "4", false, "The best this many adult females are kept"),
	new Setting("keepm", "Adult males to keep", "1", false, "The best this many adult males are kept"),
	new Setting("gap", "Breeding gap", "10", false, "Taken off breeding quality before it is blended with quality"),
	new Setting("blend", "Pull up from breeding", "0", false,
		    "When quality is below breeding quality minus the gap: how far (0-1) toward it the breeding value goes"),
	new Setting("wmeat", "Meat quality weight", "0", false, "Points per meat quality %"),
	new Setting("wmilk", "Milk quality weight", "1.5", false, "Points per milk quality %", "milk"),
	new Setting("wwool", "Wool quality weight", "0.33", false, "Points per wool quality %", "wool"),
	new Setting("whide", "Hide quality weight", "0", false, "Points per hide quality %"),
	new Setting("meat1", "Meat amount weight", "0", false, "Points per unit of meat quantity"),
	new Setting("meat2", "Meat amount weight above", "0", false, "Points per unit of meat quantity above the next number"),
	new Setting("meatat", "Meat amount threshold", "0", false, "Meat quantity where the second weight starts"),
	new Setting("milk1", "Milk amount weight", "0", false, "Points per unit of milk quantity", "milk"),
	new Setting("milk2", "Milk amount weight above", "0", false, "Points per unit of milk quantity above the next number", "milk"),
	new Setting("milkat", "Milk amount threshold", "0", false, "Milk quantity where the second weight starts", "milk"),
	new Setting("wool1", "Wool amount weight", "0", false, "Points per unit of wool quantity", "wool"),
	new Setting("wool2", "Wool amount weight above", "0", false, "Points per unit of wool quantity above the next number", "wool"),
	new Setting("woolat", "Wool amount threshold", "0", false, "Wool quantity where the second weight starts", "wool"),
	new Setting("truf1", "Truffle finding weight", "0", false, "Points per point of truffle finding", "truf"),
	new Setting("truf2", "Truffle finding weight above", "0", false, "Points per point of truffle finding above the next number", "truf"),
	new Setting("trufat", "Truffle finding threshold", "0", false, "Truffle finding where the second weight starts", "truf"),
	new Setting("stam1", "Stamina weight", "1.5", false, "Points per point of stamina", "stam"),
	new Setting("stam2", "Stamina weight above", "0", false, "Points per point of stamina above the next number", "stam"),
	new Setting("stamat", "Stamina threshold", "32", false, "Stamina where the second weight starts", "stam"),
	new Setting("wend", "Endurance weight", "0", false, "Points per point of endurance", "end"),
	new Setting("wmeta", "Metabolism weight", "0", false, "Points per point of metabolism", "meta"),
	new Setting("maleonly", "Breeding counts for males only", "no", true, "Females are valued on their own quality"),
	new Setting("rawpct", "Weights use the % alone", "no", true, "Quality weights ignore the animal's quality"),
	new Setting("spareyoung", "Never cull young animals", "no", true, "Young ones are left until they are adults"),
	new Setting("nocull", "Rank only, never cull", "no", true, "Scores are shown, nothing is marked to cull"),
	new Setting("skipmilk", "Skip milking", "no", true, "The herd bot leaves milking out", "milk"),
	new Setting("skipshear", "Skip shearing", "no", true, "The herd bot leaves shearing out (animals to cull are still shorn first)", "wool"),
	new Setting("atbutcher", "Butcher at the Butcher area", "no", true, "Carry each carcass to the nearest Butcher area; else butcher it where it fell"),
	tool("tslaughter", "Slaughter tool", "Put on to slaughter", null),
	tool("tbutcher", "Butcher tool", "Put on to skin, clean, butcher and collect bones", null),
	tool("tshear", "Shearing tool", "Put on to shear", "wool"));

    private static Setting tool(String key, String label, String tip, String stat) {
	return(new Setting(key, label, "", false, true,
			   tip + ": part of the tool's name (e.g. stone axe). Empty: the hands are left as they are", stat));
    }

    private static Map<String, String> vals = null;

    private static synchronized Map<String, String> vals() {
	if(vals == null) {
	    vals = new HashMap<>();
	    for(String ln : Store.read(FILE)) {
		int i = ln.indexOf('=');
		if(i > 0)
		    vals.put(ln.substring(0, i).trim(), ln.substring(i + 1).trim());
	    }
	}
	return(vals);
    }

    private static Setting setting(String key) {
	for(Setting s : SETTINGS) {
	    if(s.key.equals(key))
		return(s);
	}
	throw(new IllegalArgumentException("No herd setting " + key));
    }

    public static synchronized String get(String kind, String key) {
	String v = vals().get(kind + "." + key);
	return((v == null) ? setting(key).def : v);
    }

    public static double num(String kind, String key) {
	try {
	    return(Double.parseDouble(get(kind, key)));
	} catch(NumberFormatException e) {
	    return(Double.parseDouble(setting(key).def));
	}
    }

    public static boolean yes(String kind, String key) {
	return(get(kind, key).equals("yes"));
    }

    /* Sets values for one kind and saves; a value equal to its default is not written. */
    public static synchronized void set(String kind, Map<String, String> nv) {
	for(Map.Entry<String, String> e : nv.entrySet()) {
	    if(e.getValue().equals(setting(e.getKey()).def))
		vals().remove(kind + "." + e.getKey());
	    else
		vals().put(kind + "." + e.getKey(), e.getValue());
	}
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, String> e : new TreeMap<>(vals()).entrySet())
	    out.add(e.getKey() + " = " + e.getValue());
	Store.write(FILE, out);
	seq++;
    }

    /* Bumped on every change, so rankings are worked out again. */
    public static volatile int seq = 0;

    /* Reloads after Shared setup brought a newer file. */
    public static synchronized void reload() {
	vals = null;
	seq++;
    }

    public enum Verdict {
	KEEP("KEEP"), CULL("CULL"), YOUNG("YOUNG"), DEAD("DEAD"), RANK("");
	public final String tag;
	Verdict(String tag) {this.tag = tag;}
    }

    public static class Animal {
	public final Object id;
	public final String kind;
	public double q, score;
	public int meat, milk, wool, meatq, milkq, woolq, hideq, seedq;
	/* Pigs: truffle finding. Horses: stamina, endurance, metabolism. */
	public int prc, stam, end, mb;
	public boolean male, young, dead, lactate, pregnant;
	public String name = "";
	public Verdict verdict = Verdict.RANK;
	Animal(Object id, String kind) {this.id = id; this.kind = kind;}
    }

    /* A stat as the Inspect window names it, and its value on an animal. */
    public static class Stat {
	public final String name;
	public final java.util.function.ToDoubleFunction<Animal> f;
	Stat(String name, java.util.function.ToDoubleFunction<Animal> f) {this.name = name; this.f = f;}
    }

    /* The stats a kind's roster rows hold, for the Herds report. */
    public static List<Stat> stats(String kind) {
	List<Stat> r = new ArrayList<>();
	r.add(new Stat("Quality", a -> a.q));
	r.add(new Stat("Breeding quality", a -> a.seedq));
	r.add(new Stat("Meat quantity", a -> a.meat));
	r.add(new Stat("Milk quantity", a -> a.milk));
	if(uses(kind, "wool"))
	    r.add(new Stat("Wool quantity", a -> a.wool));
	r.add(new Stat("Meat quality", a -> a.meatq));
	r.add(new Stat("Milk quality", a -> a.milkq));
	if(uses(kind, "wool"))
	    r.add(new Stat("Wool quality", a -> a.woolq));
	r.add(new Stat("Hide quality", a -> a.hideq));
	if(uses(kind, "truf"))
	    r.add(new Stat("Truffle snout", a -> a.prc));
	if(uses(kind, "stam")) {
	    r.add(new Stat("Endurance", a -> a.end));
	    r.add(new Stat("Stamina", a -> a.stam));
	    r.add(new Stat("Metabolism", a -> a.mb));
	}
	return(r);
    }

    /* The kind ("sheep") of a roster row, by its class name, or null. */
    public static String kindof(Object row) {
	String cn = row.getClass().getSimpleName();
	for(String k : KINDS) {
	    if(cn.equals(GameFacts.s("roster." + k)))
		return(k);
	}
	return(null);
    }

    private static Object field(Object o, String fact) throws ReflectiveOperationException {
	return(o.getClass().getField(GameFacts.s(fact)).get(o));
    }

    private static int inum(Object o, String fact) throws ReflectiveOperationException {
	return(((Number)field(o, fact)).intValue());
    }

    private static boolean flag(Object o, String fact) throws ReflectiveOperationException {
	return((Boolean)field(o, fact));
    }

    /* An animal from its roster row, or null if the row isn't a known kind or a field is missing. */
    public static Animal read(Object row) {
	String kind = kindof(row);
	if(kind == null)
	    return(null);
	try {
	    Animal a = new Animal(field(row, "rf.id"), kind);
	    a.q = ((Number)field(row, "rf.q")).doubleValue();
	    a.meat = inum(row, "rf.meat");
	    a.milk = inum(row, "rf.milk");
	    if(uses(kind, "wool")) {
		a.wool = inum(row, "rf.wool");
		a.woolq = inum(row, "rf.woolq");
	    }
	    if(uses(kind, "truf"))
		a.prc = inum(row, "rf.prc");
	    if(uses(kind, "stam")) {
		a.stam = inum(row, "rf.stam");
		a.end = inum(row, "rf.end");
		a.mb = inum(row, "rf.mb");
	    }
	    a.meatq = inum(row, "rf.meatq");
	    a.milkq = inum(row, "rf.milkq");
	    a.hideq = inum(row, "rf.hideq");
	    a.seedq = inum(row, "rf.seedq");
	    a.male = flag(row, "rf." + kind + ".male");
	    a.young = flag(row, "rf." + kind + ".young");
	    a.dead = flag(row, "rf.dead");
	    a.lactate = flag(row, "rf.lactate");
	    a.pregnant = flag(row, "rf.pregnant");
	    Object n = field(row, "rf.name");
	    a.name = (n == null) ? "" : n.toString();
	    return(a);
	} catch(ReflectiveOperationException | ClassCastException | NullPointerException e) {
	    return(null);
	}
    }

    /* Amount points: one weight up to the threshold, the second weight above it. */
    private static double amount(String kind, int n, String p) {
	double at = num(kind, p + "at"), w1 = num(kind, p + "1"), w2 = num(kind, p + "2");
	return((n * w1) + ((n > at) ? ((n - at) * (w2 - w1)) : 0));
    }

    /* Quality points: weight x product quality %, times the breeding value / 100 unless "% alone". */
    private static double qual(String kind, double base, int pct, String w) {
	double wt = num(kind, w);
	return(yes(kind, "rawpct") ? (wt * pct) : (base * wt * pct / 100.0));
    }

    /*
     * The breeding value: quality blended with breeding quality less the gap (their average
     * when quality is above it, else pulled up by "blend"); the kind's products and stats add to it.
     */
    public static double score(Animal a) {
	String k = a.kind;
	double base = a.q;
	if(!yes(k, "maleonly") || a.male) {
	    double sq = a.seedq - num(k, "gap");
	    base = (a.q > sq) ? ((a.q + sq) / 2) : (a.q + ((sq - a.q) * num(k, "blend")));
	}
	double sum = qual(k, base, a.meatq, "wmeat") + qual(k, base, a.hideq, "whide") + amount(k, a.meat, "meat");
	if(uses(k, "milk"))
	    sum += qual(k, base, a.milkq, "wmilk") + amount(k, a.milk, "milk");
	if(uses(k, "wool"))
	    sum += qual(k, base, a.woolq, "wwool") + amount(k, a.wool, "wool");
	if(uses(k, "truf"))
	    sum += amount(k, a.prc, "truf");
	if(uses(k, "stam"))
	    sum += amount(k, a.stam, "stam") + (num(k, "wend") * a.end) + (num(k, "wmeta") * a.mb);
	return((sum == 0) ? base : (Math.round(sum * 10) / 10.0));
    }

    /*
     * Scores every animal and gives each a verdict, per kind and sex with keep count N:
     * adults never go below N, the worst above it are culled; a young one is kept only if
     * it ranks in the top N of adults and young together, else culled.
     */
    public static void rank(List<Animal> all) {
	for(Animal a : all)
	    a.score = score(a);
	for(String kind : KINDS) {
	    boolean nocull = yes(kind, "nocull"), spare = yes(kind, "spareyoung");
	    for(boolean male : new boolean[] {false, true}) {
		List<Animal> grp = new ArrayList<>(), adults = new ArrayList<>();
		for(Animal a : all) {
		    if(a.kind.equals(kind) && (a.male == male)) {
			if(a.dead) {
			    a.verdict = Verdict.DEAD;
			} else {
			    grp.add(a);
			    if(!a.young)
				adults.add(a);
			}
		    }
		}
		Comparator<Animal> best = (x, y) -> Double.compare(y.score, x.score);
		grp.sort(best);
		adults.sort(best);
		int want = (int)num(kind, male ? "keepm" : "keepf");
		/* The herd to end up with: the top N of adults and young together. */
		Set<Animal> top = new HashSet<>(grp.subList(0, Math.min(want, grp.size())));
		/* The floor: the best N adults stay whatever the young are like. */
		Set<Animal> floor = new HashSet<>(adults.subList(0, Math.min(want, adults.size())));
		for(Animal a : grp) {
		    if(a.young)
			a.verdict = (nocull || spare || top.contains(a)) ? Verdict.YOUNG : Verdict.CULL;
		    else if(floor.contains(a))
			a.verdict = Verdict.KEEP;
		    else
			a.verdict = nocull ? Verdict.RANK : Verdict.CULL;
		}
	    }
	}
    }

    /* The roster as last ranked (RosterMarks): animal id -> animal. Empty while it is closed. */
    public static volatile Map<Object, Animal> ranked = Collections.emptyMap();
}
