package haven.sched;

import java.util.*;
import haven.bot.*;

/* The Orders tab for the phone app: orders, the scripts that gather them and the order windows. */
class PhoneOrders {
    private final SchedulerApp app;
    private final SchedData data;
    private final DiscordHub hub;

    PhoneOrders(SchedulerApp app, SchedData data, DiscordHub hub) {
	this.app = app;
	this.data = data;
	this.hub = hub;
    }

    /* What can be ordered: groups first, each item with the group it belongs to and the areas an order to fill would fill. */
    Object items() {
	List<Object> ret = new ArrayList<>();
	List<Areas.Area> all = new ArrayList<>(new Areas("").all());
	for(String r : LedgerTabs.pickable(true)) {
	    if(r.equals(haven.bot.scripts.BuildBot.ORDER))
		continue;
	    String g = Areas.isgroup(r) ? null : Areas.groupof(r);
	    List<String> fills = new ArrayList<>();
	    for(Areas.Area a : SchedulerApp.fillareas(r, all))
		fills.add(a.name);
	    ret.add(Json.map("res", r, "name", LedgerTabs.itemname(r), "any", Areas.isgroup(r), "group", (g == null) ? "" : g, "fills", fills));
	}
	return(ret);
    }

    Object orders() {
	List<Object> os = new ArrayList<>(), ms = new ArrayList<>(), ws = new ArrayList<>();
	synchronized(data) {
	    for(SchedData.Order o : data.orders) {
		SchedData.Maker m = data.makerfor(o.item);
		os.add(Json.map("id", o.id, "item", o.item, "label", o.label, "amount", o.fill ? Math.max(1, o.got + o.togo()) : o.amount, "fill", o.fill, "space", o.space, "got", o.got, "running", o.running, "togo", o.togo(),
				"status", o.status, "short", !o.shortwin.isEmpty(), "placed", o.placed, "script", (m == null) ? 0 : m.id,
				"cost", (o.spent > 0) ? o.costshort() : ""));
	    }
	    for(SchedData.Maker m : data.makers) {
		List<String> w = BotManager.words(m.job);
		Map<String, String> v = BotParams.values(m.job);
		ms.add(Json.map("id", m.id, "item", m.item, "label", m.label, "account", m.account, "chr", m.chr, "title", DiscordHub.shortjob(m.job, 60),
				"bot", w.isEmpty() ? "" : w.get(0), "values", (v == null) ? new HashMap<>() : v, "record", m.record));
	    }
	    for(SchedData.OrderWindow w : data.windows)
		ws.add(Json.map("key", key(w), "account", w.account, "chr", w.chr, "days", w.days, "from", w.from, "to", w.to,
				"open", SchedData.windowat(w, System.currentTimeMillis()) != null));
	    return(Json.map("orders", os, "scripts", ms, "windows", ws, "milk", milk()));
	}
    }

    private int milk() {
	try {
	    return(Integer.parseInt(data.settings.getProperty("milkmin", "0").trim()));
	} catch(NumberFormatException e) {
	    return(0);
	}
    }

    /* Windows have no number: one is known by what it says. */
    private static String key(SchedData.OrderWindow w) {
	return(String.join("|", w.account, w.chr, w.days, w.from, w.to));
    }

    private SchedData.OrderWindow window(String key) {
	for(SchedData.OrderWindow w : data.windows) {
	    if(key(w).equals(key))
		return(w);
	}
	throw(new IllegalStateException("That order window was changed or deleted on the computer meanwhile"));
    }

    private SchedData.Maker script(int id) {
	for(SchedData.Maker m : data.makers) {
	    if(m.id == id)
		return(m);
	}
	throw(new IllegalStateException("That order script is gone: it was deleted on the computer"));
    }

    private String item(String res) {
	if(res.isEmpty())
	    throw(new IllegalArgumentException("Choose an item"));
	boolean known = LedgerTabs.pickable(true).contains(res);
	synchronized(data) {
	    for(SchedData.Maker m : data.makers)
		known |= m.item.equals(res);
	}
	if(!known)
	    throw(new IllegalArgumentException("This computer doesn't know the item " + res));
	return(res);
    }

    private static int amount(String s) {
	if(!s.matches("\\d{1,7}") || (Integer.parseInt(s) < 1) || (Integer.parseInt(s) > 1000000))
	    throw(new IllegalArgumentException("The amount is a whole number, 1 to 1000000"));
	return(Integer.parseInt(s));
    }

    /* An amount, or "fill" to go on until the storage is full. */
    String place(String res, String amt) {
	String ret = amt.equals("fill") ? hub.placefill(item(res)) : hub.placeorder(item(res), amount(amt));
	hub.ordernote(ret);
	return(ret);
    }

    /* Another amount for an open order; a fill order given one becomes an order for that many. */
    String change(int id, String amt) {
	int n = amount(amt);
	synchronized(data) {
	    SchedData.Order o = data.order(id);
	    if((o == null) || !o.status.equals("open"))
		throw(new IllegalArgumentException("No open order #" + id));
	    int have = o.got + Math.max(0, o.running);
	    if(n <= have)
		throw(new IllegalArgumentException(have + " are gathered already: cancel the order instead, or ask for more than that"));
	    o.amount = n;
	    o.fill = false;
	    data.save();
	    app.changed();
	    return("Order #" + id + " is now for " + n + " " + o.label + ((o.running >= 0) ? "; the run going on still gathers what it was started for" : ""));
	}
    }

    String cancel(int id) {
	SchedData.Order o = data.cancelorder(id);
	app.changed();
	return("Cancelled order #" + id + ": " + o.title() + " (" + o.oftext() + ")" +
	       ((o.running >= 0) ? ". Its run goes on until it ends: stop it under Now" : ""));
    }

    String clear() {
	data.clearorders();
	app.changed();
	return("Removed the finished orders");
    }

    String run(int id) {
	if(hub.updating())
	    throw(new IllegalStateException("Not started: an update is waiting for the runs to end"));
	String why = app.runorder(id);
	if(why != null)
	    throw(new IllegalStateException("Not started: " + why));
	return("Starting order #" + id);
    }

    /* A script, new (id 0) or changed. s: its account, character, job and recording, checked as a schedule's. */
    String savescript(int id, String res, SchedData.Schedule s) {
	if(s.chr.isEmpty())
	    throw(new IllegalArgumentException("Choose a character"));
	if(s.job.isEmpty())
	    throw(new IllegalArgumentException("Choose a bot"));
	item(res);
	synchronized(data) {
	    SchedData.Maker m = (id == 0) ? new SchedData.Maker() : script(id);
	    if(id == 0) {
		m.id = data.newmakerid();
		data.makers.add(m);
	    }
	    m.item = res;
	    m.label = LedgerTabs.itemname(res);
	    m.account = s.account;
	    m.chr = s.chr;
	    m.job = s.job;
	    m.record = s.record;
	    data.save();
	    app.changed();
	    return("Saved the order script for " + m.label + (counts(BotManager.words(m.job).get(0)) ? "" : ". This bot has no count setting, so it may not stop at the amount ordered"));
	}
    }

    private static boolean counts(String bot) {
	BotParams.Bot b = BotParams.get(bot);
	return((b != null) && b.params.stream().anyMatch(p -> p.name.equals("count")));
    }

    /* A script's values with a count, which each run replaces with what is still needed. */
    static Map<String, Object> counted(String bot, Map<String, Object> values) {
	Map<String, Object> ret = new LinkedHashMap<>(values);
	if(counts(bot))
	    ret.put("count", "1");
	return(ret);
    }

    /* The script's schedule-like part, to change. */
    SchedData.Schedule scriptrun(int id) {
	SchedData.Schedule s = new SchedData.Schedule();
	s.record = false;
	if(id != 0) {
	    synchronized(data) {
		SchedData.Maker m = script(id);
		s.account = m.account;
		s.chr = m.chr;
		s.job = m.job;
		s.record = m.record;
	    }
	}
	return(s);
    }

    String deletescript(int id) {
	synchronized(data) {
	    SchedData.Maker m = script(id);
	    data.makers.remove(m);
	    data.save();
	    app.changed();
	    return("Deleted the order script for " + m.label);
	}
    }

    /* A window, new (no key) or changed. */
    String savewindow(String key, SchedData.OrderWindow n) {
	if(n.chr.isEmpty())
	    throw(new IllegalArgumentException("Choose a character"));
	String bad = SchedData.checkwindow(n);
	if(bad != null)
	    throw(new IllegalArgumentException(bad));
	synchronized(data) {
	    if(key.isEmpty()) {
		data.windows.add(n);
	    } else {
		SchedData.OrderWindow w = window(key);
		w.account = n.account; w.chr = n.chr; w.days = n.days; w.from = n.from; w.to = n.to;
	    }
	    data.save();
	}
	app.changed();
	return("Saved the order window of " + n.chr);
    }

    String deletewindow(String key) {
	synchronized(data) {
	    SchedData.OrderWindow w = window(key);
	    data.windows.remove(w);
	    data.save();
	    app.changed();
	    return("Deleted the order window of " + w.chr);
	}
    }

    String setmilk(String l) {
	if(!l.matches("\\d{1,7}"))
	    throw(new IllegalArgumentException("A whole number of litres (0: no check)"));
	synchronized(data) {
	    data.settings.setProperty("milkmin", Integer.toString(Integer.parseInt(l)));
	    data.save();
	}
	return((Integer.parseInt(l) == 0) ? "Orders no longer check the milk" : ("Orders need at least " + Integer.parseInt(l) + " l of milk"));
    }
}
