package haven.community;

import haven.sched.Json;
import java.util.*;

/*
 * Builds the server: roles, categories, channels with their permissions and the standing
 * messages (welcome, rules with the agree button, download, complaints, known issues).
 * Safe to run again: whatever exists is kept, whatever is missing is made.
 * Needs the server's Community setting (announcement and forum channels).
 */
public class Setup {
    static final long VIEW = 1L << 10, SEND = 1L << 11, HISTORY = 1L << 16, REACT = 1L << 6, EMBED = 1L << 14, ATTACH = 1L << 15;
    static final long SENDTHREADS = 1L << 38, PUBTHREADS = 1L << 35, PRIVTHREADS = 1L << 36, MANAGEMSG = 1L << 13, MANAGETHREADS = 1L << 34;
    static final long KICK = 1L << 1, BAN = 1L << 2, AUDIT = 1L << 7, TIMEOUT = 1L << 40;

    static final long READ = VIEW | HISTORY;
    static final long CHAT = VIEW | SEND | HISTORY | REACT | EMBED | ATTACH | SENDTHREADS | PUBTHREADS;
    static final long NOPOST = SEND | SENDTHREADS | PUBTHREADS | PRIVTHREADS;

    /* Who can see and write: public read-only, members read-only, members chat, forum, complaints, staff. */
    enum Kind {PUBLIC, MEMBERREAD, MEMBERCHAT, FORUM, COMPLAINTS, STAFF}

    static class Chan {
	final String key, name, cat, topic;
	final int type;
	final Kind kind;
	Chan(String key, String name, String cat, int type, Kind kind, String topic) {
	    this.key = key; this.name = name; this.cat = cat; this.type = type; this.kind = kind; this.topic = topic;
	}
    }

    static final String[] CATS = {"Info", "Community", "Feedback", "Staff"};
    static final Chan[] CHANS = {
	new Chan("welcome", "welcome", "Info", 0, Kind.PUBLIC, "Start here"),
	new Chan("rules", "rules", "Info", 0, Kind.PUBLIC, "Read and press I agree to unlock the server"),
	new Chan("announcements", "announcements", "Info", 5, Kind.PUBLIC, "Client updates and what changed"),
	new Chan("known", "known-issues", "Info", 0, Kind.MEMBERREAD, "Confirmed bugs that aren't fixed yet"),
	new Chan("download", "download-and-install", "Info", 0, Kind.MEMBERREAD, "Getting the client"),
	new Chan("general", "general", "Community", 0, Kind.MEMBERCHAT, null),
	new Chan("help", "help", "Community", 0, Kind.MEMBERCHAT, "Questions about installing and using the client"),
	new Chan("screenshots", "screenshots", "Community", 0, Kind.MEMBERCHAT, null),
	new Chan("bugs", "bug-reports", "Feedback", 15, Kind.FORUM, "Use /bug to report a bug. Add screenshots as replies in your post."),
	new Chan("suggestions", "suggestions", "Feedback", 15, Kind.FORUM, "Use /suggest. Vote with the reactions on each post."),
	new Chan("complaints", "complaints", "Feedback", 0, Kind.COMPLAINTS, "Use /complaint: it goes privately to the server owner"),
	new Chan("queue", "staff-queue", "Staff", 0, Kind.STAFF, "New reports and suggestions"),
	new Chan("drafts", "announcement-drafts", "Staff", 0, Kind.STAFF, "Update announcements waiting for approval"),
	new Chan("modlog", "mod-log", "Staff", 0, Kind.STAFF, null),
    };

    static final String[][] BUGTAGS = {{"new", "New"}, {"confirmed", "Confirmed"}, {"info", "Needs info"}, {"progress", "In progress"},
				       {"fixed", "Fixed"}, {"wontfix", "Won't fix"}, {"dup", "Duplicate"}};
    static final String[][] SUGTAGS = {{"review", "Under review"}, {"planned", "Planned"}, {"progress", "In progress"},
				       {"done", "Done"}, {"declined", "Declined"}};

    private final MarioDiscord bot;
    private volatile boolean retrying = false;

    public Setup(MarioDiscord bot) {this.bot = bot;}

    private String gid() {return(bot.state.s("guild"));}

    public void run(Map<String, Object> gcreate) {
	Map<String, Object> g = Json.obj(bot.dc.api("GET", "/guilds/" + gid(), null));
	Object feats = g.get("features");
	if(!(feats instanceof List) || !((List<?>)feats).contains("COMMUNITY")) {
	    if(!"yes".equals(bot.state.s("toldcommunity"))) {
		bot.dm(bot.state.s("owner"), "Hi, I'm MarioDiscord. Before I can set up **" + Json.str(g.get("name")) + "**, turn on Community: "
		       + "Server Settings > Enable Community > Get Started, and accept what it suggests. I'll carry on by myself within a minute after that.");
		bot.state.put("toldcommunity", "yes");
		bot.state.save();
	    }
	    retrylater();
	    return;
	}
	roles();
	channels(g);
	messages();
	bot.reports.refreshknown();
	avatar();
	bot.state.save();
    }

    /* Tries the setup again every minute until Community is on. */
    private void retrylater() {
	if(retrying)
	    return;
	retrying = true;
	Thread t = new Thread(() -> {
		try {
		    Thread.sleep(60000);
		} catch(InterruptedException e) {
		    return;
		}
		retrying = false;
		try {
		    run(null);
		} catch(RuntimeException e) {
		    System.err.println("Setup retry failed: " + e.getMessage());
		    retrylater();
		}
	}, "Setup retry");
	t.setDaemon(true);
	t.start();
    }

    /* Roles */

    private void roles() {
	List<Map<String, Object>> have = new ArrayList<>();
	for(Object o : (List<?>)bot.dc.api("GET", "/guilds/" + gid() + "/roles", null))
	    have.add(Json.obj(o));
	role(have, "staff", "Staff", 0x9aa4ae, KICK | BAN | AUDIT | TIMEOUT | MANAGEMSG | MANAGETHREADS, true);
	role(have, "beta", "Beta tester", 0x6f7f8e, 0, false);
	role(have, "member", "Member", 0x5c636a, 0, false);
	role(have, "updates", "Updates", 0x4a5056, 0, false);
    }

    private void role(List<Map<String, Object>> have, String key, String name, int color, long perms, boolean hoist) {
	String id = bot.state.role(key);
	for(Map<String, Object> r : have) {
	    if(id.equals(Json.str(r.get("id"))))
		return;
	}
	for(Map<String, Object> r : have) {
	    if(name.equalsIgnoreCase(Json.str(r.get("name")))) {
		bot.state.setid("roles", key, Json.str(r.get("id")));
		return;
	    }
	}
	Object made = bot.dc.api("POST", "/guilds/" + gid() + "/roles",
				 Json.map("name", name, "color", color, "permissions", Long.toString(perms), "hoist", hoist, "mentionable", false));
	bot.state.setid("roles", key, Json.str(Json.obj(made).get("id")));
    }

    /* Channels */

    private void channels(Map<String, Object> g) {
	List<Map<String, Object>> have = new ArrayList<>();
	for(Object o : (List<?>)bot.dc.api("GET", "/guilds/" + gid() + "/channels", null))
	    have.add(Json.obj(o));
	Map<String, String> cats = new HashMap<>();
	int pos = 0;
	for(String c : CATS) {
	    String id = find(have, "cat:" + c, c, 4, null);
	    if(id == null) {
		id = Json.str(Json.obj(bot.dc.api("POST", "/guilds/" + gid() + "/channels", Json.map("name", c, "type", 4, "position", pos))).get("id"));
		bot.state.setid("channels", "cat:" + c, id);
	    }
	    cats.put(c, id);
	    pos++;
	}
	/* The rules channel Community made becomes ours. */
	String rules = Json.str(g.get("rules_channel_id"));
	if((rules != null) && bot.state.chan("rules").isEmpty())
	    adopt("rules", rules, "rules", cats.get("Info"), Kind.PUBLIC);
	String updates = Json.str(g.get("public_updates_channel_id"));
	if((updates != null) && bot.state.chan("discord").isEmpty() && !updates.equals(rules))
	    adopt("discord", updates, "discord-notices", cats.get("Staff"), Kind.STAFF);
	for(Chan c : CHANS) {
	    String id = find(have, c.key, c.name, c.type, cats.get(c.cat));
	    if(id != null)
		continue;
	    Map<String, Object> body = Json.map("name", c.name, "type", c.type, "parent_id", cats.get(c.cat), "permission_overwrites", overwrites(c.kind));
	    if(c.topic != null)
		body.put("topic", c.topic);
	    if(c.type == 15) {
		String[][] tags = c.key.equals("bugs") ? BUGTAGS : SUGTAGS;
		List<Object> tl = new ArrayList<>();
		for(String[] t : tags)
		    tl.add(Json.map("name", t[1], "moderated", true));
		body.put("available_tags", tl);
	    }
	    Map<String, Object> made = Json.obj(bot.dc.api("POST", "/guilds/" + gid() + "/channels", body));
	    bot.state.setid("channels", c.key, Json.str(made.get("id")));
	    if(c.type == 15)
		readtags(c.key, made);
	}
	/* Forums made earlier: their tag ids, if not known. */
	for(String f : new String[] {"bugs", "suggestions"}) {
	    if(bot.state.sec("tags." + f).isEmpty())
		readtags(f, Json.obj(bot.dc.api("GET", "/channels/" + bot.state.chan(f), null)));
	}
    }

    private void readtags(String forum, Map<String, Object> ch) {
	String[][] tags = forum.equals("bugs") ? BUGTAGS : SUGTAGS;
	Object tl = ch.get("available_tags");
	if(!(tl instanceof List))
	    return;
	for(Object o : (List<?>)tl) {
	    Map<String, Object> t = Json.obj(o);
	    for(String[] k : tags) {
		if(k[1].equals(Json.str(t.get("name"))))
		    bot.state.setid("tags." + forum, k[0], Json.str(t.get("id")));
	    }
	}
    }

    /* A channel by its saved id, else by name (and category); saved when found. */
    private String find(List<Map<String, Object>> have, String key, String name, int type, String parent) {
	String id = bot.state.chan(key);
	for(Map<String, Object> c : have) {
	    if(id.equals(Json.str(c.get("id"))))
		return(id);
	}
	for(Map<String, Object> c : have) {
	    if(!name.equalsIgnoreCase(Json.str(c.get("name"))))
		continue;
	    if((parent != null) && !parent.equals(Json.str(c.get("parent_id"))))
		continue;
	    if(((Double)c.get("type")).intValue() != type)
		continue;
	    bot.state.setid("channels", key, Json.str(c.get("id")));
	    return(Json.str(c.get("id")));
	}
	return(null);
    }

    private void adopt(String key, String id, String name, String parent, Kind kind) {
	bot.dc.api("PATCH", "/channels/" + id, Json.map("name", name, "parent_id", parent, "permission_overwrites", overwrites(kind)));
	bot.state.setid("channels", key, id);
    }

    private List<Object> overwrites(Kind kind) {
	String every = gid(), member = bot.state.role("member"), staff = bot.state.role("staff");
	List<Object> l = new ArrayList<>();
	switch(kind) {
	case PUBLIC:
	    l.add(ow(every, READ | REACT, NOPOST));
	    l.add(ow(staff, MANAGEMSG, 0));
	    break;
	case MEMBERREAD:
	    l.add(ow(every, 0, VIEW));
	    l.add(ow(member, READ | REACT, NOPOST));
	    l.add(ow(staff, READ | REACT, 0));
	    break;
	case MEMBERCHAT:
	    l.add(ow(every, 0, VIEW));
	    l.add(ow(member, CHAT, 0));
	    l.add(ow(staff, CHAT | MANAGEMSG | MANAGETHREADS, 0));
	    break;
	case FORUM:
	    /* Posts are made by the bot from the forms; members reply inside them. */
	    l.add(ow(every, 0, VIEW));
	    l.add(ow(member, READ | REACT | EMBED | ATTACH | SENDTHREADS, SEND | PUBTHREADS));
	    l.add(ow(staff, READ | REACT | EMBED | ATTACH | SENDTHREADS | MANAGEMSG, SEND | PUBTHREADS));
	    break;
	case COMPLAINTS:
	    /* Private threads made by the bot. Staff can't manage threads here, so they can't see them. */
	    l.add(ow(every, 0, VIEW));
	    l.add(ow(member, READ | EMBED | ATTACH | SENDTHREADS, SEND | PUBTHREADS | PRIVTHREADS));
	    l.add(ow(staff, READ | EMBED | ATTACH | SENDTHREADS, SEND | PUBTHREADS | PRIVTHREADS | MANAGETHREADS | MANAGEMSG));
	    break;
	case STAFF:
	    l.add(ow(every, 0, VIEW));
	    l.add(ow(staff, CHAT, 0));
	    break;
	}
	return(l);
    }

    private static Map<String, Object> ow(String role, long allow, long deny) {
	return(Json.map("id", role, "type", 0, "allow", Long.toString(allow), "deny", Long.toString(deny)));
    }

    /* Standing messages */

    static final String RULES =
	"**Rules**\n" +
	"1. **Don't be a jerk.** No insults, harassment, slurs or personal attacks. Disagree with ideas, not people.\n" +
	"2. **Keep it clean and on topic.** No spam, scams, self-promotion or NSFW content. Use the right channel.\n" +
	"3. **No cheating talk or selling.** Don't ask for or share ways to break the game's rules, and don't sell accounts or items here.\n" +
	"4. **Bugs and ideas go in their channels.** Use `/bug` and `/suggest` so nothing gets lost.\n" +
	"5. **Problems with someone? Use `/complaint`.** It goes privately to the server owner. Don't start drama in public.\n" +
	"6. **The owner has the final say.** Breaking the rules gets a warning, then a timeout, then a ban.\n\n" +
	"Press **I agree** below to unlock the server.";

    private void messages() {
	standing("welcome", "welcome", Arrays.asList(MarioDiscord.embed("Welcome to MarioClient",
	    "MarioClient is a Haven & Hearth client with a steel interface, a movable HUD and bots that farm and store for you.\n\n" +
	    "Read <#" + bot.state.chan("rules") + "> and press **I agree** to see the rest of the server.\n\n" +
	    "**Commands**\n" +
	    "`/bug` report a bug\n`/suggest` suggest an addition\n`/complaint` a private message to the owner\n`/top-suggestions` the most wanted ideas",
	    MarioDiscord.STEEL)), null);
	standing("roles", "welcome", Arrays.asList(MarioDiscord.embed("Update pings",
	    "Press the button to be pinged when a new client update is announced. Press it again to stop.", MarioDiscord.STEEL)),
		 Arrays.asList(MarioDiscord.row(MarioDiscord.button("role:updates", "Update pings on/off", 2))));
	standing("rules", "rules", Arrays.asList(MarioDiscord.embed("Server rules", RULES, MarioDiscord.STEEL)),
		 Arrays.asList(MarioDiscord.row(MarioDiscord.button("agree", "I agree", 3))));
	String dl = bot.conf("download", "https://github.com/rreed1996/MarioClient/raw/bot/installer/MarioClient.exe");
	String repo = bot.conf("repo", "https://github.com/rreed1996/MarioClient");
	standing("download", "download", Arrays.asList(MarioDiscord.embed("Download and install",
	    "**Windows:** download [MarioClient.exe](" + dl + ") and run it from any folder. It fetches Java and the client, builds it and starts it. " +
	    "Run it again whenever you like: it updates only when there is something new.\n\n" +
	    "Source code: " + repo + "\n\nStuck? Ask in <#" + bot.state.chan("help") + ">.", MarioDiscord.STEEL)), null);
	standing("complaints", "complaints", Arrays.asList(MarioDiscord.embed("Complaints",
	    "Type `/complaint` anywhere in the server. It opens a private thread that only you and the server owner can see.", MarioDiscord.STEEL)), null);
	standing("queue", "queue", Arrays.asList(MarioDiscord.embed("Staff queue",
	    "New bug reports and suggestions are listed here. Change their status with the buttons on each post.", MarioDiscord.STEEL)), null);
    }

    /* Posts a message once and keeps its id; posts it again if it was deleted. */
    private void standing(String key, String chan, List<Object> embeds, List<Object> comps) {
	String ch = bot.state.chan(chan), id = bot.state.msg(key);
	if(!id.isEmpty()) {
	    try {
		bot.dc.api("GET", "/channels/" + ch + "/messages/" + id, null);
		return;
	    } catch(RuntimeException e) {
		if(!e.getMessage().contains("404"))
		    return;
	    }
	}
	bot.state.setid("msgs", key, bot.post(ch, null, embeds, comps));
    }

    /* Buttons */

    public void button(Map<String, Object> it, String[] p) {
	String user = MarioDiscord.userof(it);
	Object roles = Json.obj(it.get("member")).get("roles");
	List<?> has = (roles instanceof List) ? (List<?>)roles : Collections.emptyList();
	if(p[0].equals("agree")) {
	    String member = bot.state.role("member");
	    if(has.contains(member)) {
		bot.tell(it, "You've already agreed. Welcome back!");
		return;
	    }
	    bot.dc.api("PUT", "/guilds/" + gid() + "/members/" + user + "/roles/" + member, null);
	    bot.tell(it, "Welcome! The rest of the server is open to you now. Start with <#" + bot.state.chan("download") + ">.");
	} else if(p[0].equals("role") && (p.length > 1) && p[1].equals("updates")) {
	    String r = bot.state.role("updates");
	    if(has.contains(r)) {
		bot.dc.api("DELETE", "/guilds/" + gid() + "/members/" + user + "/roles/" + r, null);
		bot.tell(it, "Update pings are off.");
	    } else {
		bot.dc.api("PUT", "/guilds/" + gid() + "/members/" + user + "/roles/" + r, null);
		bot.tell(it, "Update pings are on. You'll be pinged when an update is announced.");
	    }
	}
    }

    /* The bot's picture, set once. */
    private void avatar() {
	if(Avatar.VERSION.equals(bot.state.s("avatar")))
	    return;
	try {
	    bot.dc.api("PATCH", "/users/@me", Json.map("avatar", "data:image/png;base64," + Base64.getEncoder().encodeToString(Avatar.png(512))));
	    bot.state.put("avatar", Avatar.VERSION);
	} catch(RuntimeException e) {
	    System.err.println("Couldn't set the avatar: " + e.getMessage());
	}
    }
}
