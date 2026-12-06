package haven.community;

import haven.sched.Json;
import java.util.*;

/*
 * Bug reports (BUG-n) and suggestions (SUG-n): a form, a post in their forum with
 * staff buttons, a status tag, a DM to the person who sent it on every change,
 * and the known-issues list (confirmed and in-progress bugs).
 */
public class Reports {
    static final String UP = "%F0%9F%91%8D", DOWN = "%F0%9F%91%8E";

    static class Status {
	final String key, label, note;
	final int color;
	final boolean closed;
	Status(String key, String label, int color, boolean closed, String note) {
	    this.key = key; this.label = label; this.color = color; this.closed = closed; this.note = note;
	}
    }

    static final Status[] BUG = {
	new Status("new", "New", 0x8c949c, false, null),
	new Status("confirmed", "Confirmed", 0xc07a3a, false, "The bug is confirmed and on the list to fix."),
	new Status("info", "Needs info", 0x6f7f8e, false, null),
	new Status("progress", "In progress", 0x4f7fae, false, "A fix is being worked on."),
	new Status("fixed", "Fixed", 0x4a9a5a, true, "Fixed. It will be in the next update."),
	new Status("wontfix", "Won't fix", 0x8a4a4a, true, "This won't be changed."),
	new Status("dup", "Duplicate", 0x5c636a, true, null),
    };
    static final Status[] SUG = {
	new Status("review", "Under review", 0x8c949c, false, null),
	new Status("planned", "Planned", 0x6f7f8e, false, "This is planned."),
	new Status("progress", "In progress", 0x4f7fae, false, "This is being built."),
	new Status("done", "Done", 0x4a9a5a, true, "Done. It will be in the next update."),
	new Status("declined", "Declined", 0x8a4a4a, true, null),
    };

    private final MarioDiscord bot;

    public Reports(MarioDiscord bot) {this.bot = bot;}

    static Status status(Status[] l, String key) {
	for(Status s : l) {
	    if(s.key.equals(key))
		return(s);
	}
	return(l[0]);
    }

    public static boolean handles(String p) {
	return(Arrays.asList("bug", "sug", "dup", "decline", "ask", "newbug", "newsug").contains(p));
    }

    /* Forms */

    public void bugform(Map<String, Object> it) {
	if(!member(it))
	    return;
	bot.form(it, "newbug", "Report a bug",
		 MarioDiscord.input("title", "Short title", 1, true, 90, "e.g. Farm bot stops after harvesting"),
		 MarioDiscord.input("what", "What happened?", 2, true, 1500, "What you did, what you expected, what happened instead"),
		 MarioDiscord.input("steps", "Steps to make it happen again", 2, false, 1000, "1. ... 2. ... 3. ..."),
		 MarioDiscord.input("version", "Client version", 1, false, 40, "Leave empty if you don't know"));
    }

    public void suggestform(Map<String, Object> it) {
	if(!member(it))
	    return;
	bot.form(it, "newsug", "Suggest an addition",
		 MarioDiscord.input("title", "Short title", 1, true, 90, "e.g. A bot that waters crops"),
		 MarioDiscord.input("idea", "The idea", 2, true, 1500, "What it should do"),
		 MarioDiscord.input("why", "Why it would help", 2, false, 1000, null),
		 MarioDiscord.input("part", "Which part of the client", 1, false, 60, "e.g. bots, HUD, farming, inventory"));
    }

    private boolean member(Map<String, Object> it) {
	Object roles = Json.obj(it.get("member")).get("roles");
	if(bot.isstaff(it) || ((roles instanceof List) && ((List<?>)roles).contains(bot.state.role("member"))))
	    return(true);
	bot.tell(it, "Please read <#" + bot.state.chan("rules") + "> and press **I agree** first.");
	return(false);
    }

    /* Forms sent, staff buttons */

    public void handle(Map<String, Object> it, int type, String[] p) {
	if(p[0].equals("newbug")) {
	    newbug(it);
	} else if(p[0].equals("newsug")) {
	    newsug(it);
	} else {
	    if(!bot.isstaff(it)) {
		bot.tell(it, "Only staff can change the status.");
		return;
	    }
	    int n = State.num(p[1]);
	    if(type == 3) {
		/* Buttons that need a few words first open a small form. */
		if(p[0].equals("dup")) {
		    bot.form(it, "dup:" + n, "BUG-" + n + " is a duplicate", MarioDiscord.input("of", "Duplicate of bug number", 1, true, 8, "e.g. 12"));
		    return;
		}
		if(p[0].equals("decline")) {
		    bot.form(it, "decline:" + n, "Decline SUG-" + n, MarioDiscord.input("why", "Reason (shown to everyone)", 2, true, 500, null));
		    return;
		}
		if(p[0].equals("ask")) {
		    bot.form(it, "ask:" + n, "Ask about BUG-" + n, MarioDiscord.input("q", "What do you need to know?", 2, true, 800, null));
		    return;
		}
	    }
	    bot.defer(it);
	    String done;
	    if(p[0].equals("bug"))
		done = setbug(n, p[2], null);
	    else if(p[0].equals("dup")) {
		int of = State.num(MarioDiscord.field(it, "of").replaceAll("[^0-9]", ""));
		Map<String, Object> o = bot.state.find("bugs", of);
		if((o == null) || (of == n)) {
		    bot.followup(it, "There is no other bug numbered " + of + ".");
		    return;
		}
		done = setbug(n, "dup", "Duplicate of [BUG-" + of + "](" + bot.link(Json.str(o.get("thread"))) + ").");
	    } else if(p[0].equals("ask"))
		done = setbug(n, "info", MarioDiscord.field(it, "q"));
	    else if(p[0].equals("sug"))
		done = setsug(n, p[2], null);
	    else
		done = setsug(n, "declined", "Declined: " + MarioDiscord.field(it, "why"));
	    bot.followup(it, done);
	}
    }

    private void newbug(Map<String, Object> it) {
	bot.defer(it);
	int n;
	synchronized(bot.state) {
	    n = bot.state.next("bug");
	}
	Map<String, Object> r = Json.map("n", n, "title", MarioDiscord.field(it, "title"), "what", MarioDiscord.field(it, "what"),
					 "steps", MarioDiscord.field(it, "steps"), "version", MarioDiscord.field(it, "version"),
					 "user", MarioDiscord.userof(it), "status", "new", "time", System.currentTimeMillis());
	Map<String, Object> th = Json.obj(bot.dc.api("POST", "/channels/" + bot.state.chan("bugs") + "/threads", Json.map(
			"name", MarioDiscord.cut("BUG-" + n + ": " + r.get("title"), 100),
			"applied_tags", Arrays.asList(bot.state.id("tags.bugs", "new")),
			"message", Json.map("embeds", Arrays.asList(bugembed(r)), "components", bugbuttons(n), "allowed_mentions", MarioDiscord.nomentions()))));
	r.put("thread", Json.str(th.get("id")));
	r.put("msg", starter(th));
	bot.state.add("bugs", r);
	bot.state.save();
	String link = bot.link(Json.str(th.get("id")));
	bot.post(bot.state.chan("queue"), "🐞 New bug **BUG-" + n + "**: " + r.get("title") + " - " + link, null, null);
	bot.followup(it, "Thanks! Your report is **BUG-" + n + "**: " + link + "\nAdd screenshots as replies there. I'll message you when its status changes.");
    }

    private void newsug(Map<String, Object> it) {
	bot.defer(it);
	int n;
	synchronized(bot.state) {
	    n = bot.state.next("sug");
	}
	Map<String, Object> r = Json.map("n", n, "title", MarioDiscord.field(it, "title"), "idea", MarioDiscord.field(it, "idea"),
					 "why", MarioDiscord.field(it, "why"), "part", MarioDiscord.field(it, "part"),
					 "user", MarioDiscord.userof(it), "status", "review", "time", System.currentTimeMillis());
	Map<String, Object> th = Json.obj(bot.dc.api("POST", "/channels/" + bot.state.chan("suggestions") + "/threads", Json.map(
			"name", MarioDiscord.cut("SUG-" + n + ": " + r.get("title"), 100),
			"applied_tags", Arrays.asList(bot.state.id("tags.suggestions", "review")),
			"message", Json.map("embeds", Arrays.asList(sugembed(r)), "components", sugbuttons(n), "allowed_mentions", MarioDiscord.nomentions()))));
	String thread = Json.str(th.get("id")), msg = starter(th);
	r.put("thread", thread);
	r.put("msg", msg);
	bot.state.add("sugs", r);
	bot.state.save();
	for(String e : new String[] {UP, DOWN}) {
	    try {
		bot.dc.api("PUT", "/channels/" + thread + "/messages/" + msg + "/reactions/" + e + "/@me", null);
	    } catch(RuntimeException ex) {
	    }
	}
	String link = bot.link(thread);
	bot.post(bot.state.chan("queue"), "💡 New suggestion **SUG-" + n + "**: " + r.get("title") + " - " + link, null, null);
	bot.followup(it, "Thanks! Your suggestion is **SUG-" + n + "**: " + link + "\nOthers can vote on it there. I'll message you when its status changes.");
    }

    /* A forum post's first message: its id is the thread's own. */
    private static String starter(Map<String, Object> th) {
	String id = Json.str(Json.obj(th.get("message")).get("id"));
	return((id == null) ? Json.str(th.get("id")) : id);
    }

    /* Status changes */

    private String setbug(int n, String key, String note) {
	Map<String, Object> r = bot.state.find("bugs", n);
	if(r == null)
	    return("There is no BUG-" + n + ".");
	Status s = status(BUG, key);
	r.put("status", s.key);
	r.put("changed", System.currentTimeMillis());
	if(s.key.equals("fixed"))
	    r.put("released", false);
	String text = (note != null) ? note : s.note;
	if(note != null)
	    r.put("note", note);
	bot.state.save();
	String thread = Json.str(r.get("thread"));
	update(thread, Json.str(r.get("msg")), bot.state.id("tags.bugs", s.key), bugembed(r), s.closed ? null : bugbuttons(n),
	       "**Status: " + s.label + "**" + ((text == null) ? "" : "\n" + text), s.key.equals("info") ? Json.str(r.get("user")) : null, s.closed);
	bot.dm(Json.str(r.get("user")), "Your bug report **BUG-" + n + "** (" + r.get("title") + ") is now **" + s.label + "**."
	       + ((text == null) ? "" : "\n" + text) + "\n" + bot.link(thread));
	refreshknown();
	return("BUG-" + n + " is now " + s.label + ".");
    }

    private String setsug(int n, String key, String note) {
	Map<String, Object> r = bot.state.find("sugs", n);
	if(r == null)
	    return("There is no SUG-" + n + ".");
	Status s = status(SUG, key);
	r.put("status", s.key);
	r.put("changed", System.currentTimeMillis());
	if(s.key.equals("done"))
	    r.put("released", false);
	String text = (note != null) ? note : s.note;
	if(note != null)
	    r.put("note", note);
	bot.state.save();
	String thread = Json.str(r.get("thread"));
	update(thread, Json.str(r.get("msg")), bot.state.id("tags.suggestions", s.key), sugembed(r), s.closed ? null : sugbuttons(n),
	       "**Status: " + s.label + "**" + ((text == null) ? "" : "\n" + text), null, s.closed);
	bot.dm(Json.str(r.get("user")), "Your suggestion **SUG-" + n + "** (" + r.get("title") + ") is now **" + s.label + "**."
	       + ((text == null) ? "" : "\n" + text) + "\n" + bot.link(thread));
	return("SUG-" + n + " is now " + s.label + ".");
    }

    /* Opens the post if archived, sets its tag, redraws the first message, posts the change, and closes it if done. */
    private void update(String thread, String msg, String tag, Map<String, Object> embed, List<Object> buttons, String text, String ping, boolean close) {
	Map<String, Object> ch = Json.map("archived", false, "locked", false);
	if(!tag.isEmpty())
	    ch.put("applied_tags", Arrays.asList(tag));
	bot.dc.api("PATCH", "/channels/" + thread, ch);
	bot.dc.api("PATCH", "/channels/" + thread + "/messages/" + msg,
		   Json.map("embeds", Arrays.asList(embed), "components", (buttons == null) ? new ArrayList<>() : buttons));
	Map<String, Object> body = Json.map("content", ((ping != null) ? "<@" + ping + "> " : "") + text);
	body.put("allowed_mentions", (ping != null) ? Json.map("users", Arrays.asList(ping)) : MarioDiscord.nomentions());
	bot.dc.api("POST", "/channels/" + thread + "/messages", body);
	if(close)
	    bot.dc.api("PATCH", "/channels/" + thread, Json.map("archived", true));
    }

    /* Drawing the posts */

    private Map<String, Object> bugembed(Map<String, Object> r) {
	Status s = status(BUG, Json.str(r.get("status")));
	Map<String, Object> e = MarioDiscord.embed("BUG-" + State.num(r.get("n")) + ": " + r.get("title"), Json.str(r.get("what")), s.color);
	List<Object> f = new ArrayList<>();
	String steps = Json.str(r.get("steps"));
	if((steps != null) && !steps.isEmpty())
	    f.add(Json.map("name", "Steps", "value", MarioDiscord.cut(steps, 1024)));
	String ver = Json.str(r.get("version"));
	f.add(Json.map("name", "Version", "value", ((ver == null) || ver.isEmpty()) ? "not given" : ver, "inline", true));
	f.add(Json.map("name", "Status", "value", s.label, "inline", true));
	f.add(Json.map("name", "Reported by", "value", "<@" + r.get("user") + ">", "inline", true));
	e.put("fields", f);
	return(e);
    }

    private Map<String, Object> sugembed(Map<String, Object> r) {
	Status s = status(SUG, Json.str(r.get("status")));
	Map<String, Object> e = MarioDiscord.embed("SUG-" + State.num(r.get("n")) + ": " + r.get("title"), Json.str(r.get("idea")), s.color);
	List<Object> f = new ArrayList<>();
	String why = Json.str(r.get("why"));
	if((why != null) && !why.isEmpty())
	    f.add(Json.map("name", "Why", "value", MarioDiscord.cut(why, 1024)));
	String part = Json.str(r.get("part"));
	if((part != null) && !part.isEmpty())
	    f.add(Json.map("name", "Part", "value", part, "inline", true));
	f.add(Json.map("name", "Status", "value", s.label, "inline", true));
	f.add(Json.map("name", "Suggested by", "value", "<@" + r.get("user") + ">", "inline", true));
	e.put("fields", f);
	e.put("footer", Json.map("text", "Vote with 👍 or 👎 below"));
	return(e);
    }

    private static List<Object> bugbuttons(int n) {
	return(Arrays.asList(
		   MarioDiscord.row(MarioDiscord.button("bug:" + n + ":confirmed", "Confirm", 1), MarioDiscord.button("ask:" + n, "Ask for info", 2),
				    MarioDiscord.button("bug:" + n + ":progress", "In progress", 2), MarioDiscord.button("bug:" + n + ":fixed", "Fixed", 3)),
		   MarioDiscord.row(MarioDiscord.button("dup:" + n, "Duplicate", 2), MarioDiscord.button("bug:" + n + ":wontfix", "Won't fix", 4))));
    }

    private static List<Object> sugbuttons(int n) {
	return(Arrays.asList(
		   MarioDiscord.row(MarioDiscord.button("sug:" + n + ":planned", "Planned", 1), MarioDiscord.button("sug:" + n + ":progress", "In progress", 2),
				    MarioDiscord.button("sug:" + n + ":done", "Done", 3), MarioDiscord.button("decline:" + n, "Decline", 4))));
    }

    /* Known issues: one message, rewritten whenever a bug changes. */
    public void refreshknown() {
	String ch = bot.state.chan("known");
	if(ch.isEmpty())
	    return;
	StringBuilder b = new StringBuilder();
	int count = 0;
	for(Map<String, Object> r : bot.state.list("bugs")) {
	    String st = Json.str(r.get("status"));
	    if(!st.equals("confirmed") && !st.equals("progress"))
		continue;
	    String line = "**BUG-" + State.num(r.get("n")) + "** [" + r.get("title") + "](" + bot.link(Json.str(r.get("thread"))) + ") - "
		+ status(BUG, st).label + "\n";
	    if(b.length() + line.length() > 3900) {
		b.append("...and more in the bug reports.");
		break;
	    }
	    b.append(line);
	    count++;
	}
	if(count == 0)
	    b.append("No known issues right now. Found one? Use `/bug`.");
	else
	    b.append("\nCheck here before reporting. Found something else? Use `/bug`.");
	List<Object> em = Arrays.asList(MarioDiscord.embed("Known issues (" + count + ")", b.toString(), MarioDiscord.STEEL));
	String id = bot.state.msg("known");
	if(!id.isEmpty()) {
	    try {
		bot.edit(ch, id, null, em, null);
		return;
	    } catch(RuntimeException e) {
		if(!e.getMessage().contains("404"))
		    return;
	    }
	}
	bot.state.setid("msgs", "known", bot.post(ch, null, em, null));
	bot.state.save();
    }

    /* /top-suggestions: open suggestions by votes (thumbs up less thumbs down, the bot's own left out). */
    public void top(Map<String, Object> it) {
	bot.defer(it);
	List<Object[]> scored = new ArrayList<>();
	for(Map<String, Object> r : bot.state.list("sugs")) {
	    if(status(SUG, Json.str(r.get("status"))).closed)
		continue;
	    int score = 0;
	    try {
		Map<String, Object> m = Json.obj(bot.dc.api("GET", "/channels/" + r.get("thread") + "/messages/" + r.get("msg"), null));
		Object rs = m.get("reactions");
		if(rs instanceof List) {
		    for(Object o : (List<?>)rs) {
			Map<String, Object> re = Json.obj(o);
			String em = Json.str(Json.obj(re.get("emoji")).get("name"));
			int c = State.num(re.get("count")) - (Boolean.TRUE.equals(re.get("me")) ? 1 : 0);
			if("👍".equals(em)) score += c;
			if("👎".equals(em)) score -= c;
		    }
		}
	    } catch(RuntimeException e) {
		continue;
	    }
	    scored.add(new Object[] {score, r});
	}
	scored.sort((a, b) -> Integer.compare((Integer)b[0], (Integer)a[0]));
	if(scored.isEmpty()) {
	    bot.followup(it, "No open suggestions yet. Use `/suggest` to add one.");
	    return;
	}
	StringBuilder b = new StringBuilder("**Most wanted open suggestions**\n");
	for(int i = 0; i < Math.min(10, scored.size()); i++) {
	    @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>)scored.get(i)[1];
	    int sc = (Integer)scored.get(i)[0];
	    b.append(String.format("%d. **SUG-%d** %s (%s%d, %s) %s\n", i + 1, State.num(r.get("n")), r.get("title"), (sc > 0) ? "+" : "", sc,
				   status(SUG, Json.str(r.get("status"))).label, bot.link(Json.str(r.get("thread")))));
	}
	bot.followup(it, MarioDiscord.cut(b.toString(), 1990));
    }
}
