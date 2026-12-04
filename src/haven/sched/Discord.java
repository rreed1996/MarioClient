package haven.sched;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * A Discord bot connection for the Scheduler (owner's Discord design): the
 * gateway (a websocket the bot opens itself, so nothing on this computer
 * has to be reachable from outside) delivers messages typed in the
 * server's channels, and the REST API posts messages and pictures. Only
 * what the Scheduler needs: no voice, no slash commands. Reconnects by
 * itself. The bot token is the owner's, kept in the Scheduler's settings.
 */
public class Discord {
    private static final String API = "https://discord.com/api/v10";
    private static final String GATEWAY = "wss://gateway.discord.gg/?v=10&encoding=json";
    /* GUILDS, GUILD_MESSAGES, MESSAGE_CONTENT (privileged: switched on in the developer portal). */
    private static final int INTENTS = (1 << 0) | (1 << 9) | (1 << 15);

    public static class Msg {
	public final String channel, author, authorname, content, time;
	public final boolean bot;
	Msg(String channel, String author, String authorname, String content, String time, boolean bot) {
	    this.channel = channel; this.author = author; this.authorname = authorname; this.content = content; this.time = time; this.bot = bot;
	}
    }

    private final String token;
    private final Consumer<Msg> onmsg;
    /* A server the bot is in (GUILD_CREATE: its id, name, owner and channels). */
    public volatile Consumer<Map<String, Object>> onguild = null;
    /* Slash commands and forms (INTERACTION_CREATE), and the application id (READY). */
    public volatile Consumer<Map<String, Object>> oninteraction = null;
    public volatile String appid = null;
    public volatile Runnable onready = null;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(20)).build();
    private volatile boolean stopped = false;
    private volatile String state = "not connected";
    private volatile Integer seq = null;
    private volatile WebSocket ws = null;
    private Thread thread = null;

    public Discord(String token, Consumer<Msg> onmsg) {
	this.token = token.trim();
	this.onmsg = onmsg;
    }

    /** How the connection is: "connected as NAME", "connecting", or what went wrong. */
    public String state() {return(state);}

    public void start() {
	thread = new Thread(this::loop, "Discord");
	thread.setDaemon(true);
	thread.start();
    }

    public void stop() {
	stopped = true;
	WebSocket w = ws;
	if(w != null)
	    w.abort();
	if(thread != null)
	    thread.interrupt();
    }

    private void loop() {
	while(!stopped) {
	    CountDownLatch closed = new CountDownLatch(1);
	    int[] code = {0};
	    try {
		state = "connecting";
		seq = null;
		StringBuilder buf = new StringBuilder();
		ws = http.newWebSocketBuilder().buildAsync(URI.create(GATEWAY), new WebSocket.Listener() {
			public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
			    buf.append(data);
			    if(last) {
				String s = buf.toString();
				buf.setLength(0);
				try {
				    handle(w, s);
				} catch(RuntimeException e) {
				    e.printStackTrace();
				}
			    }
			    w.request(1);
			    return(null);
			}
			public CompletionStage<?> onClose(WebSocket w, int status, String reason) {
			    code[0] = status;
			    if(status == 4004)
				state = "the bot token was refused (Settings > Discord)";
			    else if(status == 4014)
				state = "Discord refused the Message Content intent: switch it on for the bot in the Discord developer portal";
			    else
				state = "disconnected (" + status + (reason.isEmpty() ? "" : ": " + reason) + ")";
			    closed.countDown();
			    return(null);
			}
			public void onError(WebSocket w, Throwable e) {
			    state = "connection error: " + e.getMessage();
			    closed.countDown();
			}
		    }).get(30, TimeUnit.SECONDS);
		closed.await();
	    } catch(InterruptedException e) {
		return;
	    } catch(Exception e) {
		state = "couldn't connect: " + e.getMessage();
	    } finally {
		hb = false;
	    }
	    if(stopped || (code[0] == 4004) || (code[0] == 4014))
		return;
	    try {
		Thread.sleep(15000);
	    } catch(InterruptedException e) {
		return;
	    }
	}
    }

    private volatile boolean hb = false;

    private void handle(WebSocket w, String text) {
	Map<String, Object> m = Json.obj(Json.parse(text));
	Object s = m.get("s");
	if(s instanceof Double)
	    seq = ((Double)s).intValue();
	int op = ((Double)m.get("op")).intValue();
	Map<String, Object> d = Json.obj(m.get("d"));
	switch(op) {
	case 10: {	/* Hello: start the heartbeat, then identify. */
	    long iv = ((Double)d.get("heartbeat_interval")).longValue();
	    hb = true;
	    Thread h = new Thread(() -> {
		    try {
			Thread.sleep((long)(iv * Math.random()));
			while(hb && !stopped) {
			    w.sendText(Json.write(Json.map("op", 1, "d", seq)), true);
			    Thread.sleep(iv);
			}
		    } catch(InterruptedException e) {
		    } catch(RuntimeException e) {
		    }
		}, "Discord heartbeat");
	    h.setDaemon(true);
	    h.start();
	    w.sendText(Json.write(Json.map("op", 2, "d", Json.map(
					      "token", token, "intents", INTENTS,
					      "properties", Json.map("os", "windows", "browser", "MarioClient", "device", "MarioClient")))), true);
	    break;
	}
	case 1:		/* Heartbeat asked for now. */
	    w.sendText(Json.write(Json.map("op", 1, "d", seq)), true);
	    break;
	case 7:		/* Reconnect. */
	case 9:		/* Invalid session. */
	    w.sendClose(WebSocket.NORMAL_CLOSURE, "reconnect");
	    break;
	case 0: {
	    String t = Json.str(m.get("t"));
	    if("GUILD_CREATE".equals(t)) {
		Consumer<Map<String, Object>> og = onguild;
		if(og != null) {
		    Map<String, Object> gd = d;
		    CompletableFuture.runAsync(() -> {
			    try {
				og.accept(gd);
			    } catch(RuntimeException e) {
				e.printStackTrace();
			    }
			});
		}
	    } else if("READY".equals(t)) {
		state = "connected as " + Json.str(Json.obj(d.get("user")).get("username"));
		appid = Json.str(Json.obj(d.get("application")).get("id"));
		Runnable rd = onready;
		if(rd != null)
		    CompletableFuture.runAsync(rd);
	    } else if("INTERACTION_CREATE".equals(t)) {
		Consumer<Map<String, Object>> oi = oninteraction;
		if(oi != null) {
		    Map<String, Object> id = d;
		    CompletableFuture.runAsync(() -> {
			    try {
				oi.accept(id);
			    } catch(RuntimeException e) {
				e.printStackTrace();
			    }
			});
		}
	    } else if("MESSAGE_CREATE".equals(t)) {
		Map<String, Object> a = Json.obj(d.get("author"));
		Map<String, Object> mem = Json.obj(d.get("member"));
		String name = Json.str(mem.get("nick"));
		if(name == null) name = Json.str(a.get("global_name"));
		if(name == null) name = Json.str(a.get("username"));
		Msg msg = new Msg(Json.str(d.get("channel_id")), Json.str(a.get("id")), name, Json.str(d.get("content")),
				  Json.str(d.get("timestamp")), Boolean.TRUE.equals(a.get("bot")));
		/* Off the websocket's thread: commands may take a while. */
		CompletableFuture.runAsync(() -> {
			try {
			    onmsg.accept(msg);
			} catch(RuntimeException e) {
			    e.printStackTrace();
			}
		    });
	    }
	    break;
	}
	}
    }

    /* ---------------------------------------------------------------- */
    /* Posting                                                          */
    /* ---------------------------------------------------------------- */

    /** Posts text to a channel (split into 2000-character pieces). False if it failed. */
    public boolean send(String channel, String text) {
	if((channel == null) || channel.isEmpty() || (text == null) || text.isEmpty())
	    return(false);
	boolean ok = true;
	for(String part : split(text, 1990))
	    ok &= null != post(channel, Json.write(Json.map("content", part, "allowed_mentions", Json.map("parse", new ArrayList<>()))), null, null);
	return(ok);
    }

    /** Posts text with a picture attached. */
    public boolean sendfile(String channel, String text, Path file) {
	if((file == null) || !Files.exists(file))
	    return(send(channel, text));
	List<String> parts = split((text == null) ? "" : text, 1990);
	for(int i = 0; i < parts.size() - 1; i++)
	    send(channel, parts.get(i));
	String last = parts.isEmpty() ? "" : parts.get(parts.size() - 1);
	return(null != post(channel, Json.write(Json.map("content", last, "allowed_mentions", Json.map("parse", new ArrayList<>()))), file, null));
    }

    /** A REST call with a JSON body (null: none); the parsed answer. Throws with Discord's message on failure. */
    public Object api(String method, String path, Object body) {
	try {
	    HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(API + path))
		.header("Authorization", "Bot " + token)
		.header("User-Agent", "DiscordBot (MarioClient, 1)")
		.header("Content-Type", "application/json")
		.timeout(java.time.Duration.ofSeconds(30))
		.method(method, (body == null) ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8));
	    for(int i = 0; i < 2; i++) {
		HttpResponse<String> r = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
		if(r.statusCode() == 429) {
		    double after = 2;
		    try {
			after = (Double)Json.obj(Json.parse(r.body())).get("retry_after");
		    } catch(RuntimeException e) {
		    }
		    Thread.sleep((long)(after * 1000) + 250);
		    continue;
		}
		if(r.statusCode() / 100 != 2) {
		    String why = r.body();
		    try {
			why = Json.str(Json.obj(Json.parse(r.body())).get("message"));
		    } catch(RuntimeException e) {
		    }
		    throw(new IllegalStateException("Discord said " + r.statusCode() + ": " + why));
		}
		return(r.body().isEmpty() ? null : Json.parse(r.body()));
	    }
	    throw(new IllegalStateException("Discord kept asking to slow down"));
	} catch(IllegalStateException e) {
	    throw(e);
	} catch(Exception e) {
	    throw(new IllegalStateException("Discord: " + e.getMessage()));
	}
    }

    private static List<String> split(String text, int max) {
	List<String> ret = new ArrayList<>();
	while(text.length() > max) {
	    int cut = text.lastIndexOf('\n', max);
	    if(cut < max / 2)
		cut = max;
	    ret.add(text.substring(0, cut));
	    text = text.substring(cut).replaceFirst("^\n", "");
	}
	ret.add(text);
	return(ret);
    }

    /** Posts text (at most 2000 characters) with a file if any; the new message's id, or null. */
    public String postid(String channel, String text, Path file) {
	String body = post(channel, Json.write(Json.map("content", text, "allowed_mentions", Json.map("parse", new ArrayList<>()))), file, null);
	return((body == null) ? null : Json.str(Json.obj(Json.parse(body)).get("id")));
    }

    private String post(String channel, String json, Path file, Integer retry) {
	try {
	    HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(API + "/channels/" + channel + "/messages"))
		.header("Authorization", "Bot " + token)
		.header("User-Agent", "DiscordBot (MarioClient, 1)")
		.timeout(java.time.Duration.ofSeconds(60));
	    if(file == null) {
		rb.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
	    } else {
		String bnd = "----mario" + System.nanoTime();
		List<byte[]> body = new ArrayList<>();
		body.add(("--" + bnd + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\nContent-Type: application/json\r\n\r\n"
			  + json + "\r\n--" + bnd + "\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"" + file.getFileName()
			  + "\"\r\nContent-Type: " + (file.toString().endsWith(".mp4") ? "video/mp4" : "image/png") + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.add(Files.readAllBytes(file));
		body.add(("\r\n--" + bnd + "--\r\n").getBytes(StandardCharsets.UTF_8));
		rb.header("Content-Type", "multipart/form-data; boundary=" + bnd).POST(HttpRequest.BodyPublishers.ofByteArrays(body));
	    }
	    HttpResponse<String> r = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
	    if((r.statusCode() == 429) && (retry == null)) {
		double after = 2;
		try {
		    after = (Double)Json.obj(Json.parse(r.body())).get("retry_after");
		} catch(RuntimeException e) {
		}
		Thread.sleep((long)(after * 1000) + 250);
		return(post(channel, json, file, 1));
	    }
	    if(r.statusCode() / 100 != 2) {
		System.err.println("Discord: posting to " + channel + " failed: " + r.statusCode() + " " + r.body());
		return(null);
	    }
	    return(r.body());
	} catch(Exception e) {
	    System.err.println("Discord: posting failed: " + e);
	    return(null);
	}
    }
}
