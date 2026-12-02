package haven.bot;

import java.util.*;

/**
 * Collision radii learned for gob types that have no obstacle data in
 * their resource. The walker adds an entry when it gets stuck next to
 * such a gob, so later paths go around it. Shared by all characters.
 */
public class Hitboxes {
    private static final String FILE = "hitboxes.txt";
    private static final double MAXR = 8.0;
    private final Map<String, Double> radii = new HashMap<>();

    public Hitboxes() {
	for(String ln : Store.read(FILE)) {
	    int sp = ln.lastIndexOf(' ');
	    if(sp > 0) {
		try {
		    radii.put(ln.substring(0, sp), Double.parseDouble(ln.substring(sp + 1)));
		} catch(NumberFormatException e) {
		}
	    }
	}
    }

    public synchronized double radius(String resname) {
	Double r = radii.get(resname);
	return((r == null) ? 0 : r);
    }

    /** Grows the radius for resname to at least r (capped), and saves. */
    public synchronized void learn(String resname, double r) {
	r = Math.min(r, MAXR);
	if(r <= radius(resname))
	    return;
	radii.put(resname, r);
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Double> e : new TreeMap<>(radii).entrySet())
	    out.add(String.format(Locale.ROOT, "%s %.2f", e.getKey(), e.getValue()));
	Store.write(FILE, out);
    }
}
