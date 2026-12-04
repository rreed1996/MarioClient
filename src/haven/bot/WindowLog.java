package haven.bot;

import haven.*;
import java.util.*;

/**
 * Troubleshooting (owner: "log what you see when I open a cistern"):
 * while switched on (Options > Custom settings > Bots, pref mc-winlog),
 * every window that opens is written to the bot log once its contents
 * have arrived: its title, each part with the text it holds, and its
 * buttons. The owner opens an object's window by hand and pastes the log
 * (bot menu > Copy log), so a bot can be taught to read it without test
 * runs.
 */
public class WindowLog {
    public static boolean on = Utils.getprefb("mc-winlog", false);

    public static void seton(boolean v) {
	on = v;
	Utils.setprefb("mc-winlog", v);
    }

    /** Windows seen, and when they were first seen. */
    private final Map<Window, Double> seen = new WeakHashMap<>();
    private final Set<Window> logged = Collections.newSetFromMap(new WeakHashMap<>());
    private double t = 0, last = 0;

    /** From BotManager.tick on the UI thread. */
    void tick(BotManager m, double dt) {
	t += dt;
	if(!on) {
	    seen.clear();
	    logged.clear();
	    return;
	}
	if(t - last < 0.25)
	    return;
	last = t;
	for(Window w : m.gui.children(Window.class)) {
	    if(!w.visible() || (w.parent == null))
		continue;
	    Double first = seen.get(w);
	    if(first == null) {
		seen.put(w, t);
		continue;
	    }
	    /* Give its contents time to arrive. */
	    if((t - first >= 0.8) && logged.add(w))
		m.note(describe(w));
	}
    }

    /** One line: the window's title, its parts with their text, its buttons. */
    public static String describe(Window w) {
	StringBuilder sb = new StringBuilder();
	sb.append("Window \"").append(w.cap).append("\"");
	List<String> parts = new ArrayList<>(), buttons = new ArrayList<>();
	for(Widget c : w.children(Widget.class)) {
	    if(c instanceof Button) {
		Button b = (Button)c;
		buttons.add((b.text != null) ? b.text.text : "?");
		continue;
	    }
	    List<String> tx;
	    if(c instanceof LayerMeter) {
		/* Fill bars (compost bin, chicken coop): each layer's fill and
		 * colour, and the text of its tooltip. */
		LayerMeter lm = (LayerMeter)c;
		List<String> ls = new ArrayList<>();
		for(LayerMeter.Meter m : lm.meters())
		    ls.add(String.format("%.0f%% rgb(%d,%d,%d)", m.a * 100, m.c.getRed(), m.c.getGreen(), m.c.getBlue()));
		try {
		    lm.info();
		} catch(RuntimeException e) {
		}
		String cn = c.getClass().getName();
		parts.add(cn.substring(cn.lastIndexOf('.') + 1) + " " + ls + " " + BotContext.fieldtexts(c));
		continue;
	    }
	    if(c instanceof Label)
		tx = (((Label)c).texts != null) ? Collections.singletonList(((Label)c).texts) : Collections.emptyList();
	    else
		tx = BotContext.fieldtexts(c);
	    String cn = c.getClass().getName();
	    cn = cn.substring(cn.lastIndexOf('.') + 1);
	    double q = -1;
	    for(List<ItemInfo> info : BotContext.infolists(c)) {
		double x = Quality.find(info);
		if(x >= 0)
		    q = x;
	    }
	    parts.add(cn + (tx.isEmpty() ? "" : (" " + tx)) + ((q >= 0) ? String.format(" (quality %.1f)", q) : ""));
	}
	sb.append(": parts ").append(parts);
	if(!buttons.isEmpty())
	    sb.append("; buttons ").append(buttons);
	return(sb.toString());
    }
}
