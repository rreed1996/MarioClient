package haven.community;

import haven.sched.Discord;
import haven.sched.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/*
 * The community server's bot. Runs on its own (java -jar mariodiscord.jar [settings file]),
 * apart from the Scheduler, and works only through slash commands, forms and buttons.
 * Settings: mariodiscord.properties (token, download, repo, branch). State: data/state.json.
 */
public class MarioDiscord {
    public static final int STEEL = 0x8c949c;
    public final Properties conf = new Properties();
    public final Path dir;
    public final State state;
    public Discord dc;
    public final Setup setup = new Setup(this);
    public final Reports reports = new Reports(this);
    public final Complaints complaints = new Complaints(this);
    public final Releases releases = new Releases(this);

    public MarioDiscord(Path conffile) throws IOException {
	try(Reader r = Files.newBufferedReader(conffile, StandardCharsets.UTF_8)) {
	    conf.load(r);
	}
	Path d = conffile.toAbsolutePath().getParent();
	this.dir = d.resolve("data");
	Files.createDirectories(dir);
	this.state = new State(dir.resolve("state.json"));
    }

    public String conf(String key, String def) {
	String v = conf.getProperty(key);
	return(((v == null) || v.trim().isEmpty()) ? def : v.trim());
    }

    public void start() {
	String token = conf("token", "");
	if(token.isEmpty())
	    throw(new IllegalStateException("No bot token in the settings file (token=...)"));
	dc = new Discord(token, Discord.GUILDSONLY, m -> {});
	dc.onguild = this::guild;
	dc.oninteraction = this::interaction;
	dc.start();
    }

    public static void main(String[] args) throws Exception {
	Path conffile = Paths.get((args.length > 0) ? args[0] : "mariodiscord.properties");
	MarioDiscord bot = new MarioDiscord(conffile);
	bot.start();
	String last = "";
	while(true) {
	    Thread.sleep(5000);
	    String st = bot.dc.state();
	    if(!st.equals(last))
		System.out.println("Discord: " + st);
	    last = st;
	}
    }

    /* The first server seen becomes the community server; others are ignored. */
    private void guild(Map<String, Object> g) {
	String gid = Json.str(g.get("id"));
	synchronized(state) {
	    String have = state.s("guild");
	    if(!have.isEmpty() && !have.equals(gid)) {
		System.out.println("Ignoring server " + Json.str(g.get("name")) + ": already set up in " + have);
		return;
	    }
	    state.put("guild", gid);
	    state.put("owner", Json.str(g.get("owner_id")));
	    state.save();
	}
	try {
	    setup.run(g);
	    registercommands(gid);
	    System.out.println("Set up in " + Json.str(g.get("name")));
	} catch(RuntimeException e) {
	    System.err.println("Setting up the server failed: " + e.getMessage());
	    e.printStackTrace();
	}
    }

    private void registercommands(String gid) {
	List<Object> cmds = new ArrayList<>();
	cmds.add(cmd("bug", "Report a bug in the client"));
	cmds.add(cmd("suggest", "Suggest a new feature or change"));
	cmds.add(cmd("complaint", "Send a private complaint to the server owner"));
	cmds.add(cmd("top-suggestions", "The most wanted open suggestions"));
	cmds.add(cmd("release", "Staff: draft an update announcement"));
	dc.api("PUT", "/applications/" + dc.appid + "/guilds/" + gid + "/commands", cmds);
    }

    private static Map<String, Object> cmd(String name, String desc) {
	return(Json.map("name", name, "type", 1, "description", desc));
    }

    /* Interactions */

    private void interaction(Map<String, Object> it) {
	int type = ((Double)it.get("type")).intValue();
	Map<String, Object> data = Json.obj(it.get("data"));
	try {
	    if(type == 2) {
		String name = Json.str(data.get("name"));
		if("bug".equals(name)) reports.bugform(it);
		else if("suggest".equals(name)) reports.suggestform(it);
		else if("complaint".equals(name)) complaints.form(it);
		else if("top-suggestions".equals(name)) reports.top(it);
		else if("release".equals(name)) releases.command(it);
	    } else if((type == 3) || (type == 5)) {
		String id = Json.str(data.get("custom_id"));
		String[] p = id.split(":");
		if(p[0].equals("agree") || p[0].equals("role"))
		    setup.button(it, p);
		else if(Reports.handles(p[0]))
		    reports.handle(it, type, p);
		else if(Releases.handles(p[0]))
		    releases.handle(it, type, p);
		else if(p[0].startsWith("cmp"))
		    complaints.handle(it, type, p);
	    }
	} catch(RuntimeException e) {
	    System.err.println("Interaction failed: " + e.getMessage());
	    e.printStackTrace();
	    try {
		followup(it, "Something went wrong: " + e.getMessage());
	    } catch(RuntimeException e2) {
	    }
	}
    }

    /* Helpers used by the parts */

    public static String userof(Map<String, Object> it) {
	Map<String, Object> u = Json.obj(Json.obj(it.get("member")).get("user"));
	if(u.isEmpty())
	    u = Json.obj(it.get("user"));
	return(Json.str(u.get("id")));
    }

    public static String nameof(Map<String, Object> it) {
	Map<String, Object> mem = Json.obj(it.get("member"));
	Map<String, Object> u = Json.obj(mem.get("user"));
	String n = Json.str(mem.get("nick"));
	if(n == null) n = Json.str(u.get("global_name"));
	if(n == null) n = Json.str(u.get("username"));
	return((n == null) ? "someone" : n);
    }

    public boolean isowner(Map<String, Object> it) {
	return(userof(it).equals(state.s("owner")));
    }

    /* Staff: the server owner or anyone with the Staff role. */
    public boolean isstaff(Map<String, Object> it) {
	if(isowner(it))
	    return(true);
	Object roles = Json.obj(it.get("member")).get("roles");
	return((roles instanceof List) && ((List<?>)roles).contains(state.role("staff")));
    }

    /* The text a form field was filled with ("" if none). */
    public static String field(Map<String, Object> it, String id) {
	Object rows = Json.obj(it.get("data")).get("components");
	if(!(rows instanceof List))
	    return("");
	for(Object row : (List<?>)rows) {
	    Object cs = Json.obj(row).get("components");
	    if(!(cs instanceof List))
		continue;
	    for(Object c : (List<?>)cs) {
		Map<String, Object> cm = Json.obj(c);
		if(id.equals(Json.str(cm.get("custom_id")))) {
		    String v = Json.str(cm.get("value"));
		    return((v == null) ? "" : v.trim());
		}
	    }
	}
	return("");
    }

    public void respond(Map<String, Object> it, Object body) {
	dc.api("POST", "/interactions/" + Json.str(it.get("id")) + "/" + Json.str(it.get("token")) + "/callback", body);
    }

    /* A private answer right away. */
    public void tell(Map<String, Object> it, String text) {
	respond(it, Json.map("type", 4, "data", Json.map("content", text, "flags", 64, "allowed_mentions", nomentions())));
    }

    /* "Thinking...", privately; the answer follows with followup(). */
    public void defer(Map<String, Object> it) {
	respond(it, Json.map("type", 5, "data", Json.map("flags", 64)));
    }

    public void followup(Map<String, Object> it, String text) {
	dc.api("PATCH", "/webhooks/" + dc.appid + "/" + Json.str(it.get("token")) + "/messages/@original",
	       Json.map("content", text, "allowed_mentions", nomentions()));
    }

    public void form(Map<String, Object> it, String id, String title, Object... inputs) {
	List<Object> rows = new ArrayList<>();
	for(Object in : inputs)
	    rows.add(Json.map("type", 1, "components", Arrays.asList(in)));
	respond(it, Json.map("type", 9, "data", Json.map("custom_id", id, "title", title, "components", rows)));
    }

    /* A form field: style 1 = one line, 2 = paragraph. */
    public static Map<String, Object> input(String id, String label, int style, boolean required, int max, String hint) {
	Map<String, Object> m = Json.map("type", 4, "custom_id", id, "label", label, "style", style, "required", required, "max_length", max);
	if(hint != null)
	    m.put("placeholder", hint);
	return(m);
    }

    /* A button: style 1 primary, 2 grey, 3 green, 4 red. */
    public static Map<String, Object> button(String id, String label, int style) {
	return(Json.map("type", 2, "custom_id", id, "label", label, "style", style));
    }

    public static Map<String, Object> row(Object... buttons) {
	return(Json.map("type", 1, "components", Arrays.asList(buttons)));
    }

    public static Map<String, Object> nomentions() {
	return(Json.map("parse", new ArrayList<>()));
    }

    /* Posts a message (embeds and components optional); the message id. */
    public String post(String channel, String text, List<Object> embeds, List<Object> comps) {
	Map<String, Object> body = Json.map("allowed_mentions", nomentions());
	if(text != null) body.put("content", text);
	if(embeds != null) body.put("embeds", embeds);
	if(comps != null) body.put("components", comps);
	return(Json.str(Json.obj(dc.api("POST", "/channels/" + channel + "/messages", body)).get("id")));
    }

    public void edit(String channel, String msg, String text, List<Object> embeds, List<Object> comps) {
	Map<String, Object> body = Json.map();
	if(text != null) body.put("content", text);
	if(embeds != null) body.put("embeds", embeds);
	if(comps != null) body.put("components", comps);
	dc.api("PATCH", "/channels/" + channel + "/messages/" + msg, body);
    }

    /* A direct message; false if the member doesn't take DMs from the server. */
    public boolean dm(String user, String text) {
	try {
	    String ch = Json.str(Json.obj(dc.api("POST", "/users/@me/channels", Json.map("recipient_id", user))).get("id"));
	    post(ch, text, null, null);
	    return(true);
	} catch(RuntimeException e) {
	    return(false);
	}
    }

    public String link(String channel) {
	return("https://discord.com/channels/" + state.s("guild") + "/" + channel);
    }

    public static Map<String, Object> embed(String title, String text, int color) {
	Map<String, Object> e = Json.map("title", title, "color", color);
	if((text != null) && !text.isEmpty())
	    e.put("description", text);
	return(e);
    }

    public static String cut(String s, int max) {
	return((s.length() <= max) ? s : s.substring(0, max - 3) + "...");
    }
}
