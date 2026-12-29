package haven.bot;

import haven.*;
import java.util.*;

/*
 * Debug aid: logs title, texts and buttons of every window that opens
 * (pref mc-winlog).
 */
public class WindowLog {
    public static boolean on = Utils.getprefb("mc-winlog", false);

    public static void seton(boolean v) {
	on = v;
	Utils.setprefb("mc-winlog", v);
    }

    /* Windows seen, and when they were first seen. */
    private final Map<Window, Double> seen = new WeakHashMap<>();
    private final Set<Window> logged = Collections.newSetFromMap(new WeakHashMap<>());
    private double t = 0, last = 0;

    /* From BotManager.tick on the UI thread. */
    void tick(BotManager m, double dt) {
	t += dt;
	/* Recording actions logs windows too. */
	if(!on && !ActionLog.on) {
	    seen.clear();
	    logged.clear();
	    pending.clear();
	    return;
	}
	if(t - last < 0.25)
	    return;
	last = t;
	Set<Window> open = Collections.newSetFromMap(new IdentityHashMap<>());
	for(Window w : m.gui.children(Window.class)) {
	    if(!w.visible() || (w.parent == null))
		continue;
	    open.add(w);
	    if(logged.contains(w))
		continue;
	    /* The latest look of a window not logged yet, in case it closes before 0.8 s. */
	    pending.put(w, describe(w));
	    Double first = seen.get(w);
	    if(first == null) {
		seen.put(w, t);
		continue;
	    }
	    /* Give its contents time to arrive. */
	    if((t - first >= 0.8) && logged.add(w))
		m.note(pending.remove(w));
	}
	/* Bots close windows within a second: those are logged as last seen. */
	for(Iterator<Map.Entry<Window, String>> i = pending.entrySet().iterator(); i.hasNext();) {
	    Map.Entry<Window, String> e = i.next();
	    if(!open.contains(e.getKey())) {
		logged.add(e.getKey());
		m.note(e.getValue() + " (closed within 0.8 s)");
		i.remove();
	    }
	}
    }

    private final Map<Window, String> pending = new WeakHashMap<>();

    /* One line: the window's title, its parts with their text, its buttons. */
    public static String describe(Window w) {
	StringBuilder sb = new StringBuilder();
	sb.append("Window \"").append(w.cap).append("\"");
	List<String> parts = new ArrayList<>(), buttons = new ArrayList<>();
	boolean roster = GameFacts.s("win.roster").equals(w.cap);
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
	    String vals = roster ? fieldvals(c) : shop(c);
	    if(c instanceof GItem)
		vals += ActionLog.progress((GItem)c);
	    parts.add(cn + (tx.isEmpty() ? "" : (" " + tx)) + ((q >= 0) ? String.format(" (quality %.1f)", q) : "") + vals + slot(c));
	}
	sb.append(": parts ").append(parts);
	if(!buttons.isEmpty())
	    sb.append("; buttons ").append(buttons);
	return(sb.toString());
    }

    /*
     * A barter stand slot (Shopbox, code the server sends): each field with its value, resources by name,
     * so the item asked in payment (shown only as a picture) is in the log.
     */
    private static Session cursess = null;

    private static String shop(Widget c) {
	if(!c.getClass().getName().endsWith("Shopbox"))
	    return("");
	cursess = (c.ui == null) ? null : c.ui.sess;
	List<String> vals = new ArrayList<>();
	for(Class<?> cl = c.getClass(); (cl != null) && (cl != Widget.class); cl = cl.getSuperclass()) {
	    for(java.lang.reflect.Field f : cl.getDeclaredFields()) {
		if(java.lang.reflect.Modifier.isStatic(f.getModifiers()))
		    continue;
		try {
		    f.setAccessible(true);
		    Object o = f.get(c);
		    /* The sold item's info as the game sent it: every line of its hover (a note's text, what a present holds). */
		    if((o instanceof Object[]) && f.getName().equals("info")) {
			vals.add("info=" + ActionLog.rawdesc(cursess, (Object[])o));
			continue;
		    }
		    String v = fieldtext(o, 0);
		    if((v == null) && (o != null))
			v = inner(o);
		    if(v != null)
			vals.add(f.getName() + "=" + v);
		} catch(Exception e) {
		}
	    }
	}
	String r = vals.toString();
	return(" " + ((r.length() > 1500) ? (r.substring(0, 1500) + "...") : r));
    }

    /* An object of another kind: its class, and the resources and texts in its own fields ("Spec{res=...}"). */
    private static String inner(Object o) {
	List<String> l = new ArrayList<>();
	for(Class<?> cl = o.getClass(); (cl != null) && (cl != Object.class) && (cl != Widget.class); cl = cl.getSuperclass()) {
	    for(java.lang.reflect.Field f : cl.getDeclaredFields()) {
		if(java.lang.reflect.Modifier.isStatic(f.getModifiers()))
		    continue;
		try {
		    f.setAccessible(true);
		    String v = fieldtext(f.get(o), 1);
		    if(v != null)
			l.add(f.getName() + "=" + v);
		} catch(Exception e) {
		}
	    }
	}
	String cn = o.getClass().getName();
	return(cn.substring(cn.lastIndexOf('.') + 1) + "{" + String.join(", ", l) + "}");
    }

    /* A field's value for the log: numbers and texts as they are, resources by name, items by name and quality. */
    private static String fieldtext(Object o, int depth) {
	try {
	    if(o == null)
		return(null);
	    if((o instanceof Number) || (o instanceof Boolean) || (o instanceof String))
		return(o.toString());
	    if(o instanceof Text)
		return(((Text)o).text);
	    if(o instanceof Resource)
		return(((Resource)o).name);
	    if(o instanceof Indir) {
		Object x = ((Indir<?>)o).get();
		return((x instanceof Resource) ? ((Resource)x).name : null);
	    }
	    if(o instanceof ResData)
		return(fieldtext(((ResData)o).res, depth));
	    if(o instanceof ItemSpec) {
		/* An item asked in payment: its resource and the texts of its info (name, mint). */
		ItemSpec sp = (ItemSpec)o;
		List<String> tx = new ArrayList<>();
		for(ItemInfo inf : sp.info()) {
		    if(inf instanceof ItemInfo.Name)
			tx.add(((ItemInfo.Name)inf).str.text);
		    else if(inf instanceof ItemInfo.AdHoc)
			tx.add(((ItemInfo.AdHoc)inf).str.text);
		}
		return(fieldtext(sp.res, depth) + (tx.isEmpty() ? "" : (" " + tx)) + " raw " + ActionLog.rawdesc(cursess, sp.info));
	    }
	    if(o instanceof GItem)
		return(fieldtext(((GItem)o).res, depth));
	    if((o instanceof List) && (depth == 0)) {
		List<String> l = new ArrayList<>();
		for(Object x : (List<?>)o) {
		    String t = (x instanceof ItemInfo.Name) ? ((ItemInfo.Name)x).str.text : fieldtext(x, depth + 1);
		    if(t != null)
			l.add(t);
		}
		return(l.isEmpty() ? null : l.toString());
	    }
	    if((o instanceof Object[]) && (depth == 0)) {
		List<String> l = new ArrayList<>();
		for(Object x : (Object[])o) {
		    String t = fieldtext(x, depth + 1);
		    if(t != null)
			l.add(t);
		}
		return(l.isEmpty() ? null : l.toString());
	    }
	} catch(Loading l) {
	    return("loading");
	} catch(RuntimeException e) {
	}
	return(null);
    }

    /* A craft input or a construction slot: its place, name and resource ("" for other parts). */
    private static String slot(Widget c) {
	try {
	    if(c instanceof Makewindow.SpecWidget) {
		Makewindow.Spec sp = ((Makewindow.SpecWidget)c).spec;
		String pl = (c instanceof Makewindow.Input) ? ("#" + ((Makewindow.Input)c).idx + " ") : "";
		ItemInfo.Name nm = ItemInfo.find(ItemInfo.Name.class, sp.info());
		String r = (sp.item == null) ? "?" : sp.item.res.get().name;
		return(" {" + pl + ((nm != null) ? nm.str.text : "?") + " (" + r + ") x" + sp.num + "}");
	    }
	    if(c instanceof ISBox) {
		Resource r = ((ISBox)c).itemres().get();
		Resource.Tooltip tt = r.layer(Resource.tooltip);
		return(" {" + ((tt != null) ? tt.t : "?") + " (" + r.name + ")}");
	    }
	} catch(Loading l) {
	    return(" {loading}");
	} catch(RuntimeException e) {
	}
	return("");
    }

    /* A roster row's numbers and flags: the public fields of its own classes (the ones the
     * game sends), stopping at the client's base classes. Empty if it has none. */
    private static String fieldvals(Widget c) {
	List<String> vals = new ArrayList<>();
	for(Class<?> cl = c.getClass(); (cl != null) && !cl.getPackageName().equals("haven"); cl = cl.getSuperclass()) {
	    for(java.lang.reflect.Field f : cl.getDeclaredFields()) {
		int mod = f.getModifiers();
		Class<?> t = f.getType();
		if(!java.lang.reflect.Modifier.isPublic(mod) || java.lang.reflect.Modifier.isStatic(mod))
		    continue;
		if(!t.isPrimitive() && (t != String.class))
		    continue;
		try {
		    vals.add(f.getName() + "=" + f.get(c));
		} catch(IllegalAccessException e) {
		}
	    }
	}
	return(vals.isEmpty() ? "" : (" " + vals));
    }
}
