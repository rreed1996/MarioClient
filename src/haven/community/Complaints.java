package haven.community;

import haven.sched.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;

/*
 * Complaints: a private thread in #complaints with only the sender and the server owner
 * (never staff). Closing saves a transcript in data/transcripts and asks the sender
 * whether it was resolved.
 */
public class Complaints {
    private final MarioDiscord bot;

    public Complaints(MarioDiscord bot) {this.bot = bot;}

    public void form(Map<String, Object> it) {
	bot.form(it, "cmpnew", "Private complaint to the owner",
		 MarioDiscord.input("subject", "Subject", 1, true, 90, null),
		 MarioDiscord.input("details", "What happened?", 2, true, 2000, "Only you and the server owner will see this"));
    }

    public void handle(Map<String, Object> it, int type, String[] p) {
	if(p[0].equals("cmpnew")) {
	    open(it);
	    return;
	}
	Map<String, Object> r = bot.state.find("cmps", State.num(p[1]));
	if(r == null) {
	    bot.tell(it, "That complaint is no longer known.");
	    return;
	}
	if(p[0].equals("cmpclose")) {
	    if(!bot.isowner(it) && !MarioDiscord.userof(it).equals(Json.str(r.get("user")))) {
		bot.tell(it, "Only the person who opened it or the owner can close it.");
		return;
	    }
	    close(it, r);
	} else if(p[0].equals("cmpyes") || p[0].equals("cmpno")) {
	    if(!MarioDiscord.userof(it).equals(Json.str(r.get("user")))) {
		bot.tell(it, "Only the person who opened it can answer.");
		return;
	    }
	    boolean yes = p[0].equals("cmpyes");
	    r.put("resolved", yes);
	    bot.state.save();
	    bot.respond(it, Json.map("type", 7, "data", Json.map("content", yes ? "Marked as resolved. Thanks!" : "Marked as not resolved. The owner has been told.",
								   "components", new ArrayList<>())));
	    bot.dm(bot.state.s("owner"), "Complaint #" + State.num(r.get("n")) + " (" + r.get("subject") + "): the sender says it was "
		   + (yes ? "resolved." : "**not** resolved.") + "\n" + bot.link(Json.str(r.get("thread"))));
	}
    }

    private void open(Map<String, Object> it) {
	bot.defer(it);
	String user = MarioDiscord.userof(it), owner = bot.state.s("owner");
	int n;
	synchronized(bot.state) {
	    n = bot.state.next("cmp");
	}
	String subject = MarioDiscord.field(it, "subject"), details = MarioDiscord.field(it, "details");
	String thread = Json.str(Json.obj(bot.dc.api("POST", "/channels/" + bot.state.chan("complaints") + "/threads",
						     Json.map("name", "complaint-" + n, "type", 12, "invitable", false, "auto_archive_duration", 10080))).get("id"));
	for(String u : new String[] {user, owner})
	    bot.dc.api("PUT", "/channels/" + thread + "/thread-members/" + u, null);
	Map<String, Object> e = MarioDiscord.embed("Complaint #" + n + ": " + subject, details, MarioDiscord.STEEL);
	e.put("fields", Arrays.asList(Json.map("name", "From", "value", "<@" + user + ">", "inline", true)));
	bot.post(thread, "Only you and the server owner can see this thread. Add anything else here.", Arrays.asList(e),
		 Arrays.asList(MarioDiscord.row(MarioDiscord.button("cmpclose:" + n, "Close", 4))));
	bot.state.add("cmps", Json.map("n", n, "user", user, "subject", subject, "thread", thread, "open", true, "time", System.currentTimeMillis()));
	bot.state.save();
	bot.dm(owner, "📨 New complaint #" + n + " from " + MarioDiscord.nameof(it) + ": " + subject + "\n" + bot.link(thread));
	bot.followup(it, "Sent privately to the owner: " + bot.link(thread));
    }

    private void close(Map<String, Object> it, Map<String, Object> r) {
	bot.defer(it);
	String thread = Json.str(r.get("thread"));
	int n = State.num(r.get("n"));
	try {
	    transcript(n, thread);
	} catch(RuntimeException | IOException e) {
	    System.err.println("Couldn't save the transcript of complaint " + n + ": " + e);
	}
	r.put("open", false);
	r.put("closed", System.currentTimeMillis());
	bot.state.save();
	String user = Json.str(r.get("user"));
	Map<String, Object> body = Json.map("content", "<@" + user + "> Closed by " + MarioDiscord.nameof(it) + ". Was this resolved?",
					    "allowed_mentions", Json.map("users", Arrays.asList(user)),
					    "components", Arrays.asList(MarioDiscord.row(MarioDiscord.button("cmpyes:" + n, "Yes", 3),
											MarioDiscord.button("cmpno:" + n, "No", 4))));
	bot.dc.api("POST", "/channels/" + thread + "/messages", body);
	bot.dc.api("PATCH", "/channels/" + thread, Json.map("locked", true, "archived", true));
	bot.followup(it, "Closed. The transcript is saved.");
    }

    /* Every message of the thread, oldest first, as plain text. */
    private void transcript(int n, String thread) throws IOException {
	List<Map<String, Object>> all = new ArrayList<>();
	String before = null;
	while(true) {
	    Object got = bot.dc.api("GET", "/channels/" + thread + "/messages?limit=100" + ((before == null) ? "" : "&before=" + before), null);
	    if(!(got instanceof List) || ((List<?>)got).isEmpty())
		break;
	    for(Object o : (List<?>)got)
		all.add(Json.obj(o));
	    before = Json.str(all.get(all.size() - 1).get("id"));
	    if(((List<?>)got).size() < 100)
		break;
	}
	Collections.reverse(all);
	StringBuilder b = new StringBuilder("Complaint #" + n + "\n\n");
	SimpleDateFormat out = new SimpleDateFormat("yyyy-MM-dd HH:mm");
	for(Map<String, Object> m : all) {
	    Map<String, Object> a = Json.obj(m.get("author"));
	    String when = Json.str(m.get("timestamp"));
	    try {
		when = out.format(Date.from(java.time.OffsetDateTime.parse(when).toInstant()));
	    } catch(RuntimeException e) {
	    }
	    b.append("[").append(when).append("] ").append(a.get("username")).append(": ").append(Json.str(m.get("content")));
	    Object em = m.get("embeds");
	    if(em instanceof List) {
		for(Object o : (List<?>)em) {
		    Map<String, Object> e = Json.obj(o);
		    b.append("\n  ").append(Json.str(e.get("title"))).append(": ").append(Json.str(e.get("description")));
		}
	    }
	    Object at = m.get("attachments");
	    if(at instanceof List) {
		for(Object o : (List<?>)at)
		    b.append("\n  attachment: ").append(Json.str(Json.obj(o).get("url")));
	    }
	    b.append("\n");
	}
	Path dir = bot.dir.resolve("transcripts");
	Files.createDirectories(dir);
	Files.write(dir.resolve("complaint-" + n + ".txt"), b.toString().getBytes(StandardCharsets.UTF_8));
    }
}
