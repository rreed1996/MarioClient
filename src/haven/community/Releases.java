package haven.community;

import haven.sched.Json;
import java.net.URI;
import java.net.http.*;
import java.util.*;

/*
 * Update announcements. /release in #announcement-drafts drafts one from the branch's commits
 * since the last announcement. Staff press Post, Edit or Skip. Post raises the version (1.1, 1.2...).
 * State: lastrelease (commit), version, release (the open draft).
 */
public class Releases {
    /* The commit of the public release (1.0), the base of the first announcement. */
    static final String FIRST = "71d61d1166d2d326167507d3e791b30b7dda9298";
    /* Commit subjects left out of drafts: notes on docs, comments and the server bot. */
    static final String[] SKIP = {"Comment", "Guide", "BOT.md", "CROPS.md", "README", "Deploy script", "MarioDiscord"};
    static final int MAXTEXT = 3900;

    private final MarioDiscord bot;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(20)).build();

    public Releases(MarioDiscord bot) {this.bot = bot;}

    public static boolean handles(String p) {
	return(p.equals("rel") || p.equals("reledit"));
    }

    public String version() {
	String v = bot.state.s("version");
	return(v.isEmpty() ? "1.0" : v);
    }

    static String nextversion(String v) {
	int dot = v.indexOf('.');
	try {
	    return(v.substring(0, dot + 1) + (Integer.parseInt(v.substring(dot + 1)) + 1));
	} catch(RuntimeException e) {
	    return(v + ".1");
	}
    }

    /* The GitHub owner/name from the repo setting. */
    private String reponame() {
	String repo = bot.conf("repo", "https://github.com/rreed1996/MarioClient");
	return(repo.replaceFirst("^https?://github\\.com/", "").replaceFirst("/+$", "").replaceFirst("\\.git$", ""));
    }

    private Object github(String path) {
	try {
	    HttpRequest rq = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + reponame() + path))
		.header("User-Agent", "MarioDiscord")
		.header("Accept", "application/vnd.github+json")
		.timeout(java.time.Duration.ofSeconds(30)).GET().build();
	    HttpResponse<String> r = http.send(rq, HttpResponse.BodyHandlers.ofString());
	    if(r.statusCode() / 100 != 2)
		throw(new IllegalStateException("GitHub said " + r.statusCode()));
	    return(Json.parse(r.body()));
	} catch(IllegalStateException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new IllegalStateException("GitHub: " + e.getMessage()));
	}
    }

    static boolean skipped(String subj) {
	for(String s : SKIP) {
	    if(subj.startsWith(s))
		return(true);
	}
	return(false);
    }

    /* One line per change; merges of the game's own updates become one line. */
    static List<String> lines(List<?> commits) {
	List<String> ret = new ArrayList<>();
	boolean game = false;
	for(Object o : commits) {
	    Map<String, Object> c = Json.obj(o);
	    String msg = Json.str(Json.obj(c.get("commit")).get("message"));
	    String subj = (msg == null) ? "" : msg.split("\n", 2)[0].trim();
	    Object parents = c.get("parents");
	    if((parents instanceof List) && (((List<?>)parents).size() > 1)) {
		game |= subj.contains("upstream");
		continue;
	    }
	    if(subj.isEmpty() || skipped(subj) || ret.contains(subj))
		continue;
	    ret.add(subj);
	}
	Collections.reverse(ret);
	if(game)
	    ret.add(0, "Brought in the latest game update.");
	return(ret);
    }

    static String text(List<String> lines) {
	StringBuilder b = new StringBuilder();
	int n = 0;
	for(String l : lines) {
	    String add = "- " + l + "\n";
	    if(b.length() + add.length() > MAXTEXT - 40)
		break;
	    b.append(add);
	    n++;
	}
	if(n < lines.size())
	    b.append("...and ").append(lines.size() - n).append(" more.\n");
	return(b.toString().trim());
    }

    /* /release */
    public void command(Map<String, Object> it) {
	if(!bot.isstaff(it)) {
	    bot.tell(it, "Only staff can draft an announcement.");
	    return;
	}
	String drafts = bot.state.chan("drafts");
	if(!drafts.equals(Json.str(it.get("channel_id")))) {
	    bot.tell(it, "Use /release in <#" + drafts + ">.");
	    return;
	}
	bot.defer(it);
	String base = bot.state.s("lastrelease");
	if(base.isEmpty())
	    base = FIRST;
	String branch = bot.conf("branch", "bot");
	Map<String, Object> cmp = Json.obj(github("/compare/" + base + "..." + branch));
	List<?> commits = (cmp.get("commits") instanceof List) ? (List<?>)cmp.get("commits") : Collections.emptyList();
	if(commits.isEmpty()) {
	    bot.followup(it, "Nothing new since the last announcement (" + version() + ").");
	    return;
	}
	String head = Json.str(Json.obj(commits.get(commits.size() - 1)).get("sha"));
	List<String> lines = lines(commits);
	String text = lines.isEmpty() ? "Small fixes." : text(lines);
	String ver = nextversion(version());
	String all = "https://github.com/" + reponame() + "/compare/" + base.substring(0, 12) + "..." + head.substring(0, 12);
	Map<String, Object> old;
	synchronized(bot.state) {
	    old = new LinkedHashMap<>(bot.state.sec("release"));
	}
	if(!Json.str(old.getOrDefault("msg", "")).isEmpty()) {
	    try {
		bot.edit(drafts, Json.str(old.get("msg")), "Replaced by a newer draft.", null, new ArrayList<>());
	    } catch(RuntimeException e) {
	    }
	}
	String msg = bot.post(drafts, draftnote(lines.size(), all), Arrays.asList(MarioDiscord.embed("MarioClient " + ver, text, MarioDiscord.STEEL)), buttons());
	synchronized(bot.state) {
	    Map<String, Object> r = bot.state.sec("release");
	    r.clear();
	    r.put("msg", msg);
	    r.put("head", head);
	    r.put("version", ver);
	    r.put("text", text);
	    r.put("note", draftnote(lines.size(), all));
	    bot.state.save();
	}
	bot.followup(it, "Draft for " + ver + " is below.");
    }

    static String draftnote(int n, String all) {
	return("Draft: " + n + " changes. All of them: <" + all + ">\nPost sends it to the announcements with an Updates ping.");
    }

    static List<Object> buttons() {
	return(Arrays.asList(MarioDiscord.row(MarioDiscord.button("rel:post", "Post", 3),
					      MarioDiscord.button("rel:edit", "Edit", 2),
					      MarioDiscord.button("rel:skip", "Skip", 4))));
    }

    /* Buttons and the edit form */
    public void handle(Map<String, Object> it, int type, String[] p) {
	if(!bot.isstaff(it)) {
	    bot.tell(it, "Only staff can do that.");
	    return;
	}
	Map<String, Object> r;
	synchronized(bot.state) {
	    r = new LinkedHashMap<>(bot.state.sec("release"));
	}
	String msg = Json.str(Json.obj(it.get("message")).get("id"));
	if(r.isEmpty() || (msg == null) || !msg.equals(Json.str(r.get("msg")))) {
	    bot.tell(it, "This draft is no longer open.");
	    return;
	}
	String drafts = bot.state.chan("drafts");
	String ver = Json.str(r.get("version"));
	if(p[0].equals("reledit")) {
	    bot.defer(it);
	    String text = MarioDiscord.field(it, "text");
	    synchronized(bot.state) {
		bot.state.sec("release").put("text", text);
		bot.state.save();
	    }
	    bot.edit(drafts, msg, null, Arrays.asList(MarioDiscord.embed("MarioClient " + ver, text, MarioDiscord.STEEL)), buttons());
	    bot.followup(it, "Draft updated.");
	} else if(p[1].equals("edit")) {
	    Map<String, Object> in = MarioDiscord.input("text", "What changed", 2, true, 4000, null);
	    in.put("value", Json.str(r.get("text")));
	    bot.form(it, "reledit", "MarioClient " + ver, in);
	} else if(p[1].equals("post")) {
	    bot.defer(it);
	    String ann = announce(ver, Json.str(r.get("text")));
	    finish(r, true);
	    bot.edit(drafts, msg, "Posted as " + ver + ": " + bot.link(bot.state.chan("announcements")) + "/" + ann, null, new ArrayList<>());
	    bot.followup(it, "Posted " + ver + ".");
	} else if(p[1].equals("skip")) {
	    bot.defer(it);
	    finish(r, false);
	    bot.edit(drafts, msg, "Skipped. These changes won't be in the next draft.", null, new ArrayList<>());
	    bot.followup(it, "Skipped.");
	}
    }

    private void finish(Map<String, Object> r, boolean posted) {
	synchronized(bot.state) {
	    bot.state.put("lastrelease", Json.str(r.get("head")));
	    if(posted)
		bot.state.put("version", Json.str(r.get("version")));
	    bot.state.sec("release").clear();
	    bot.state.save();
	}
    }

    /* Posts to #announcements, pings the Updates role and publishes to following servers. */
    private String announce(String ver, String text) {
	String ch = bot.state.chan("announcements"), role = bot.state.role("updates");
	String body = text + "\n\nGet it: run MarioClient.exe again, it updates by itself. New here? See <#" + bot.state.chan("download") + ">.";
	Map<String, Object> m = Json.map("content", role.isEmpty() ? "" : "<@&" + role + ">",
					 "embeds", Arrays.asList(MarioDiscord.embed("MarioClient " + ver, MarioDiscord.cut(body, 4096), MarioDiscord.STEEL)),
					 "allowed_mentions", Json.map("roles", role.isEmpty() ? new ArrayList<>() : Arrays.asList(role)));
	String id = Json.str(Json.obj(bot.dc.api("POST", "/channels/" + ch + "/messages", m)).get("id"));
	try {
	    bot.dc.api("POST", "/channels/" + ch + "/messages/" + id + "/crosspost", null);
	} catch(RuntimeException e) {
	}
	return(id);
    }
}
