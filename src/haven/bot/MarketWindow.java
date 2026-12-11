package haven.bot;

import haven.*;
import haven.sched.Json;
import java.util.*;

/*
 * The offers the market bot recorded: search on the item sold, the payment and the lowest quality, in stock first
 * and cheapest first. Below, the stands it couldn't get to.
 */
public class MarketWindow extends Window {
    private static MarketWindow open = null;
    private static final int ROWS = 18;
    private final TextEntry item, pay, minq;
    private final Widget list;
    private int top = 0;
    private TextEntry surl, skey;
    private Label sstat;

    public static void open(Widget from) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = Fit.fit(from.ui.root.add(new MarketWindow(), Utils.getprefc("wndc-market", UI.scale(300, 120))));
    }

    private MarketWindow() {
	super(Coord.z, "Market", true);
	int x = 0, y = 0;
	add(new Label("Item:"), x, y + UI.scale(4));
	item = add(new TextEntry(UI.scale(150), "") {public void activate(String t) {top = 0; fill();}}, x + UI.scale(40), y);
	add(new Label("Paid in:"), x + UI.scale(200), y + UI.scale(4));
	pay = add(new TextEntry(UI.scale(110), "") {public void activate(String t) {top = 0; fill();}}, x + UI.scale(250), y);
	add(new Label("Min q:"), x + UI.scale(370), y + UI.scale(4));
	minq = add(new TextEntry(UI.scale(50), "") {public void activate(String t) {top = 0; fill();}}, x + UI.scale(415), y);
	add(new Button(UI.scale(60), "Search", false).action(() -> {top = 0; fill();}), x + UI.scale(475), y - UI.scale(1));
	y += UI.scale(28);
	list = add(new Widget(UI.scale(700, 20 * (ROWS + 8))), 0, y);
	y += list.sz.y + UI.scale(6);
	/* The public website: its own database, entered here and kept on this computer only. */
	add(new Label("Website", Theme.capf), 0, y);
	y += UI.scale(22);
	java.util.Properties p = MarketSite.settings();
	add(new Label("Project URL:"), 0, y + UI.scale(3));
	surl = add(new TextEntry(UI.scale(300), p.getProperty("url", "")), UI.scale(90), y);
	y += UI.scale(26);
	add(new Label("Secret key:"), 0, y + UI.scale(3));
	skey = add(new TextEntry(UI.scale(300), ""), UI.scale(90), y);
	skey.pw = true;
	add(new Button(UI.scale(150), "Save and send all", false).action(this::site), UI.scale(400), y - UI.scale(1));
	y += UI.scale(26);
	sstat = add(new Label((p.getProperty("key", "").isEmpty() ? "Paste the website project's sb_secret_ key; it stays on this computer. " : "A key is saved; leave it empty to keep it. ") + "Status: " + MarketSite.status()), 0, y);
	sstat.setcolor(Theme.TEXTDIM);
	fill();
	pack();
    }

    private void fill() {
	for(Widget w : new ArrayList<>(list.children(Widget.class))) {
	    if(w.parent == list)
		w.reqdestroy();
	}
	String iq = item.text().trim().toLowerCase(), pq = pay.text().trim().toLowerCase();
	double mq = -1;
	try {
	    if(!minq.text().trim().isEmpty())
		mq = Double.parseDouble(minq.text().trim());
	} catch(NumberFormatException e) {
	}
	List<Object[]> rows = new ArrayList<>();
	List<String> unreach = new ArrayList<>();
	for(Map<String, Object> st : Market.all().values()) {
	    boolean un = Boolean.TRUE.equals(st.get("unreachable"));
	    if(un)
		unreach.add(Json.str(st.get("market")) + " - stand at " + Json.str(st.get("loc")));
	    if(!(st.get("slots") instanceof List))
		continue;
	    for(Object o : (List<?>)st.get("slots")) {
		Map<String, Object> s = Json.obj(o);
		if(s.get("name") == null)
		    continue;
		String hay = (s.get("name") + " " + s.get("lines") + " " + s.get("res")).toLowerCase();
		if(!iq.isEmpty() && !hay.contains(iq))
		    continue;
		if(!pq.isEmpty() && !(s.get("price") + " " + s.get("pmint") + " " + s.get("pres")).toLowerCase().contains(pq))
		    continue;
		if((mq >= 0) && (!(s.get("q") instanceof Number) || (((Number)s.get("q")).doubleValue() < mq)))
		    continue;
		boolean out = Boolean.TRUE.equals(s.get("soldout"));
		rows.add(new Object[] {out ? 1 : 0, Market.num(s.get("pnum")),
				       Json.str(st.get("market")) + ": " + Market.offer(s) + (un ? "  (Not able to reach for updated information)" : "")});
	    }
	}
	rows.sort(Comparator.comparingInt((Object[] h) -> (Integer)h[0]).thenComparingInt(h -> (Integer)h[1]));
	int y = 0, rh = UI.scale(20);
	list.add(new Label(rows.size() + " offer(s)", Theme.capf), 0, y);
	y += UI.scale(24);
	for(int i = top; (i < rows.size()) && (i < top + ROWS); i++) {
	    list.add(new Label((String)rows.get(i)[2]), 0, y);
	    y += rh;
	}
	if(rows.size() > ROWS) {
	    final int n = rows.size();
	    list.add(new Button(UI.scale(60), "Up", false).action(() -> {top = Math.max(0, top - ROWS); fill();}), 0, y);
	    list.add(new Button(UI.scale(60), "Down", false).action(() -> {if(top + ROWS < n) top += ROWS; fill();}), UI.scale(66), y);
	    y += UI.scale(28);
	}
	y += UI.scale(8);
	list.add(new Label("Stands not reachable", Theme.capf), 0, y);
	y += UI.scale(22);
	if(unreach.isEmpty())
	    list.add(new Label("None on the last runs."), 0, y);
	for(int i = 0; (i < unreach.size()) && (i < 5); i++) {
	    list.add(new Label(unreach.get(i)), 0, y);
	    y += rh;
	}
    }

    private void site() {
	if(!surl.text().trim().startsWith("https://")) {
	    sstat.settext("The project URL starts with https:// (e.g. https://abcd.supabase.co).");
	    return;
	}
	MarketSite.setup(surl.text(), skey.text());
	skey.settext("");
	sstat.settext("Sending every stand...");
	new HackThread(() -> {
		String why = MarketSite.all();
		sstat.settext((why == null) ? ("Status: " + MarketSite.status()) : ("Failed: " + (why.length() > 90 ? why.substring(0, 90) + "..." : why)));
	    }, "Market website").start();
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-market", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
