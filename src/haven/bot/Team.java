package haven.bot;

import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.*;

/*
 * Several characters on one job, each client its own process on this computer: they share a work
 * list in .haven-bot/team/KEY.txt. Each piece of the work is held by one character at a time and
 * marked done when finished. A character that goes quiet (its client closed, crashed or hung)
 * loses what it held after QUIET, so the others take it over.
 *
 * Also the queue for spots only one character uses at a time (a Drinking hub, a soil Dumping
 * zone, a storage area): a character gets in line, waits near the spot, and has its turn once
 * the ones before it have left.
 *
 * Every client beats a file team/alive-WHO while it is in a team or a queue; a character whose
 * file is older than QUIET counts as gone.
 */
public class Team implements AutoCloseable {
    /* A character not heard from for this long is gone: what it held is free again. */
    public static final long QUIET = 10 * 60000L;
    static final long BEAT = 60000L;
    /* Waiting for others re-reads the list at least this often (a quiet character's work freed). */
    static final long REREAD = 60000L;

    public static final String HELD = "held", DONE = "done", RETRY = "retry", LOW = "low", GAVE = "gave";

    public final String key, who;
    private final Path file, lockfile;

    private Team(String key, String who) {
	this.key = key;
	this.who = who;
	this.file = dir().resolve(Store.safe(key) + ".txt");
	this.lockfile = dir().resolve(Store.safe(key) + ".lock");
    }

    static Path dir() {
	Path d = Store.dir().resolve("team");
	try {
	    Files.createDirectories(d);
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
	return(d);
    }

    /* The character this client plays. */
    public static String me(BotContext ctx) {
	String w = null;
	try {
	    w = ctx.gui.chrid;
	} catch(RuntimeException e) {
	}
	if((w == null) || w.isEmpty())
	    w = BotManager.logwho();
	return(((w == null) || w.isEmpty()) ? "?" : w);
    }

    /* Being alive */

    private static int beating = 0;
    private static Thread beater = null;
    private static String beatwho = null;

    private static Path alivefile(String who) {
	return(dir().resolve("alive-" + Store.safe(who)));
    }

    private static void beatnow(String who) {
	Path p = alivefile(who);
	try {
	    if(!Files.exists(p))
		Files.write(p, new byte[0]);
	    Files.setLastModifiedTime(p, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
	} catch(IOException e) {
	}
    }

    static synchronized void startbeat(String who) {
	beatwho = who;
	beatnow(who);
	if(beating++ > 0)
	    return;
	beater = new Thread(() -> {
		while(true) {
		    try {
			Thread.sleep(BEAT);
		    } catch(InterruptedException e) {
			return;
		    }
		    synchronized(Team.class) {
			if(beating <= 0)
			    return;
			beatnow(beatwho);
		    }
		}
	}, "Team beat");
	beater.setDaemon(true);
	beater.start();
    }

    static synchronized void stopbeat() {
	if(--beating > 0)
	    return;
	beating = 0;
	if(beater != null)
	    beater.interrupt();
	beater = null;
    }

    /* Heard from within QUIET. */
    public static boolean alive(String who) {
	try {
	    Path p = alivefile(who);
	    return(Files.exists(p) && (System.currentTimeMillis() - Files.getLastModifiedTime(p).toMillis() < QUIET));
	} catch(IOException e) {
	    return(false);
	}
    }

    /* Locking: one client at a time reads and changes a file */

    /* Threads of this client; the file lock is for the other clients. */
    private static final ReentrantLock inproc = new ReentrantLock();

    static <T> T withlock(Path lockfile, Supplier<T> f) {
	inproc.lock();
	try(FileChannel ch = FileChannel.open(lockfile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
	    FileLock l = ch.lock()) {
	    return(f.get());
	} catch(FileLockInterruptionException | ClosedByInterruptException e) {
	    /* The job was stopped while waiting for the lock: a stop, not a failure. */
	    throw(new BotContext.Stopped());
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	} finally {
	    inproc.unlock();
	}
    }

    /*
     * Runs f, which gives something back (a place in line, held pieces), to its end also on a stopped job's
     * thread: file locks refuse an interrupted thread. The thread is left interrupted if it was.
     */
    static <T> T always(Supplier<T> f) {
	boolean stopped = Thread.interrupted();
	try {
	    while(true) {
		try {
		    return(f.get());
		} catch(RuntimeException e) {
		    /* Stopped in the middle: once more. */
		    if(!Thread.interrupted())
			throw(e);
		    stopped = true;
		}
	    }
	} finally {
	    if(stopped)
		Thread.currentThread().interrupt();
	}
    }

    static List<String> readlines(Path p) {
	try {
	    return(Files.exists(p) ? new ArrayList<>(Files.readAllLines(p, StandardCharsets.UTF_8)) : new ArrayList<>());
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
    }

    static void writelines(Path p, List<String> lines) {
	try {
	    if(lines.isEmpty()) {
		Files.deleteIfExists(p);
		return;
	    }
	    Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
	    Files.write(tmp, lines, StandardCharsets.UTF_8);
	    Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
    }

    static long mtime(Path p) {
	try {
	    return(Files.exists(p) ? Files.getLastModifiedTime(p).toMillis() : 0);
	} catch(IOException e) {
	    return(0);
	}
    }

    /* The shared list */

    public static class Piece {
	public final String id;
	public String state = "", who = "";
	public int tries = 0;
	Piece(String id) {this.id = id;}
	/* Held by a character still heard from. */
	public boolean held() {return(state.equals(HELD) && alive(who));}
	public boolean finished() {return(state.equals(DONE) || state.equals(GAVE));}
    }

    public static class State {
	/* Members in the order they joined, and whether each has left. */
	public final Map<String, Boolean> members = new LinkedHashMap<>();
	public final Map<String, Piece> pieces = new LinkedHashMap<>();
	public final Map<String, String> kv = new LinkedHashMap<>();

	public Piece piece(String id) {return(pieces.computeIfAbsent(id, Piece::new));}
	public Piece get(String id) {return(pieces.get(id));}
	public String state(String id) {
	    Piece p = pieces.get(id);
	    if(p == null)
		return("");
	    if(p.state.equals(HELD) && !alive(p.who))
		return("");
	    return(p.state);
	}

	/* Members still in the job and heard from. */
	public List<String> active() {
	    List<String> ret = new ArrayList<>();
	    for(Map.Entry<String, Boolean> e : members.entrySet()) {
		if(!e.getValue() && alive(e.getKey()))
		    ret.add(e.getKey());
	    }
	    return(ret);
	}

	public int count(String k) {
	    try {
		return(Integer.parseInt(kv.getOrDefault(k, "0")));
	    } catch(NumberFormatException e) {
		return(0);
	    }
	}

	public void add(String k, int n) {kv.put(k, Integer.toString(count(k) + n));}
    }

    private State read() {
	State s = new State();
	for(String ln : readlines(file)) {
	    String[] p = ln.split("\t", -1);
	    try {
		if(p[0].equals("m")) {
		    s.members.put(p[1], p[2].equals("1"));
		} else if(p[0].equals("p")) {
		    Piece pc = s.piece(p[1]);
		    pc.state = p[2];
		    pc.who = p[3];
		    pc.tries = Integer.parseInt(p[4]);
		} else if(p[0].equals("k")) {
		    s.kv.put(p[1], p[2]);
		}
	    } catch(RuntimeException e) {
	    }
	}
	return(s);
    }

    private static String clean(String s) {
	return((s == null) ? "" : s.replace('\t', ' ').replace('\n', ' '));
    }

    private void write(State s) {
	List<String> out = lines(s);
	/* Unchanged: not written, so the others waiting for a change aren't woken for nothing. */
	if(out.equals(readlines(file)))
	    return;
	writelines(file, out);
    }

    private static List<String> lines(State s) {
	List<String> out = new ArrayList<>();
	for(Map.Entry<String, Boolean> e : s.members.entrySet())
	    out.add(String.join("\t", "m", clean(e.getKey()), e.getValue() ? "1" : "0"));
	for(Piece p : s.pieces.values()) {
	    if(p.state.isEmpty() && (p.tries == 0))
		continue;
	    out.add(String.join("\t", "p", clean(p.id), clean(p.state), clean(p.who), Integer.toString(p.tries)));
	}
	for(Map.Entry<String, String> e : s.kv.entrySet())
	    out.add(String.join("\t", "k", clean(e.getKey()), clean(e.getValue())));
	return(out);
    }

    /* Reads the list, lets f change it, and writes it back, with no other client in between. */
    public <T> T change(Function<State, T> f) {
	return(withlock(lockfile, () -> {
		    State s = read();
		    T ret = f.apply(s);
		    write(s);
		    return(ret);
	}));
    }

    /* Reads the list (no change). */
    public State look() {
	return(withlock(lockfile, this::read));
    }

    /* Joining and leaving */

    private boolean open = true;

    /* Joins the team working key (made when nobody works it). */
    public static Team join(BotContext ctx, String key) {
	Team t = new Team(key, me(ctx));
	startbeat(t.who);
	t.change(s -> {
		/* A team file whose members are all gone is an earlier run's: its finished pieces stay, what they held is free. */
		s.members.put(t.who, false);
		return(null);
	    });
	return(t);
    }

    /*
     * Leaves the team: what it holds is free again. Returns the state as it left, and whether it
     * was the last character still working (the one that sums up).
     */
    public boolean leave(Consumer<State> last) {
	if(!open)
	    return(false);
	open = false;
	try {
	    return(always(() -> change(s -> {
			for(Piece p : s.pieces.values()) {
			    if(p.state.equals(HELD) && p.who.equals(who)) {
				p.state = "";
				p.who = "";
			    }
			}
			s.members.put(who, true);
			List<String> others = s.active();
			others.remove(who);
			if(others.isEmpty()) {
			    if(last != null)
				last.accept(s);
			    /*
			     * The run is over: only what is finished stays for the next run (pieces done, and
			     * dug pieces still low); counts, questions, tries and given-up pieces start afresh.
			     */
			    s.members.clear();
			    s.kv.clear();
			    for(Piece p : s.pieces.values()) {
				if(!p.state.equals(DONE) && !p.state.equals(LOW))
				    p.state = "";
				p.who = "";
				p.tries = 0;
			    }
			    return(true);
			}
			return(false);
		    })));
	} finally {
	    stopbeat();
	}
    }

    public void close() {
	leave(null);
    }

    /* Removes the team's list (the job is finished). */
    public void forget() {
	withlock(lockfile, () -> {
		writelines(file, Collections.emptyList());
		return(null);
	    });
    }

    /* Taking work */

    /*
     * Takes the nearest piece of ids that nobody holds, isn't finished, has had fewer than maxtries
     * tries and for which ok holds (given the list as it is), and marks it held. Null when none.
     */
    public String take(List<String> ids, ToDoubleFunction<String> dist, BiPredicate<State, String> ok, int maxtries) {
	return(change(s -> {
		    String best = null;
		    double bd = Double.MAX_VALUE;
		    int bt = Integer.MAX_VALUE;
		    for(String id : ids) {
			Piece p = s.get(id);
			if(p != null) {
			    if(p.held() && !p.who.equals(who))
				continue;
			    if(p.finished() || p.state.equals(LOW))
				continue;
			    if(p.tries >= maxtries)
				continue;
			}
			if((ok != null) && !ok.test(s, id))
			    continue;
			int t = (p == null) ? 0 : p.tries;
			double d = dist.applyAsDouble(id);
			/* Fewest tries first: a piece tried before waits for the ones not yet tried. */
			if((t < bt) || ((t == bt) && (d < bd))) {
			    best = id;
			    bd = d;
			    bt = t;
			}
		    }
		    if(best != null) {
			Piece p = s.piece(best);
			p.state = HELD;
			p.who = who;
		    }
		    return(best);
	}));
    }

    /* Takes the given piece if nobody else holds it and its state is one of from; true if taken. */
    public boolean takeif(String id, String... from) {
	return(takeif(id, null, from));
    }

    /* The same, not when busy (given the list as it is) says the piece is in the way of another character's. */
    public boolean takeif(String id, BiPredicate<State, String> busy, String... from) {
	return(change(s -> {
		    Piece p = s.piece(id);
		    if(p.held() && !p.who.equals(who))
			return(false);
		    if((busy != null) && busy.test(s, id))
			return(false);
		    String st = s.state(id);
		    if(!Arrays.asList(from).contains(st))
			return(false);
		    p.state = HELD;
		    p.who = who;
		    return(true);
	}));
    }

    /* Ends work on a piece: DONE, GAVE, LOW, or RETRY (free again, one more try counted). counter, if not null, is added to. */
    public void finish(String id, String state, String counter) {
	finish(id, state, counter, 1);
    }

    /* The same, a RETRY counting as tries tries (a pass where nothing moved counts more). */
    public void finish(String id, String state, String counter, int tries) {
	change(s -> {
		Piece p = s.piece(id);
		p.who = who;
		if(state.equals(RETRY)) {
		    p.tries += tries;
		    p.state = "";
		} else {
		    p.state = state;
		}
		if(counter != null)
		    s.add(counter + "|" + who, 1);
		return(null);
	    });
    }

    /* Hands a piece back untouched (free again, no try counted). */
    public void release(String id) {
	always(() -> change(s -> {
		Piece p = s.piece(id);
		if(p.state.equals(HELD) && p.who.equals(who)) {
		    p.state = "";
		    p.who = "";
		}
		return(null);
	    }));
    }

    /* Done pieces among ids made free again (something new may lie there); held ones are left. */
    public void reopen(Collection<String> ids) {
	change(s -> {
		for(String id : ids) {
		    Piece p = s.get(id);
		    if((p != null) && p.state.equals(DONE)) {
			p.state = "";
			p.who = "";
		    }
		}
		return(null);
	    });
    }

    /* True the first time any member asks for k (under the lock): that member does the thing. */
    public boolean once(String k) {
	return(change(s -> {
		    if(s.kv.containsKey("once|" + k))
			return(false);
		    s.kv.put("once|" + k, who);
		    return(true);
	}));
    }

    public String get(String k) {
	return(look().kv.get(k));
    }

    public void put(String k, String v) {
	change(s -> {
		s.kv.put(k, v);
		return(null);
	    });
    }

    /*
     * Waits for the list to change (another character took or finished a piece), REREAD at most,
     * so a quiet character's pieces are seen freed. The job counts as working meanwhile.
     * A place in line at a storage area or dumping zone is given up first: the character it waits for
     * may need that very area to finish its piece, and the two would wait for each other for good.
     */
    public void waitchange(BotContext ctx) {
	checkout();
	waitfile(ctx, file, REREAD);
    }

    static void waitfile(BotContext ctx, Path f, long max) {
	long was = mtime(f), end = System.currentTimeMillis() + max;
	while((mtime(f) == was) && (System.currentTimeMillis() < end)) {
	    ctx.check();
	    ctx.touch();
	    ctx.sleep(1000);
	}
    }

    /* Queues: one character at a time at a spot */

    public static class Turn implements AutoCloseable {
	private final Path file, lockfile;
	private final String who;
	private boolean open = true;

	private Turn(Path file, Path lockfile, String who) {
	    this.file = file;
	    this.lockfile = lockfile;
	    this.who = who;
	}

	/* Steps out of the line: the next one has its turn. */
	public void close() {
	    if(!open)
		return;
	    open = false;
	    try {
		always(() -> withlock(lockfile, () -> {
			stepout(file, who);
			return(null);
		    }));
	    } finally {
		stopbeat();
	    }
	}
    }

    private static void stepout(Path file, String who) {
	List<String> q = readlines(file);
	if(q.removeIf(ln -> ln.split("\t", -1)[0].equals(who)))
	    writelines(file, q);
    }

    /*
     * Takes who out of every line: a client that was closed or crashed at a spot leaves its place behind,
     * and the character's later visits elsewhere would keep that place alive.
     */
    private static void stepoutall(String who) {
	List<Path> lines = new ArrayList<>();
	try(DirectoryStream<Path> d = Files.newDirectoryStream(dir(), "queue-*.txt")) {
	    for(Path p : d)
		lines.add(p);
	} catch(IOException | DirectoryIteratorException e) {
	    return;
	}
	for(Path p : lines) {
	    String nm = p.getFileName().toString();
	    Path lock = p.resolveSibling(nm.substring(0, nm.length() - 4) + ".lock");
	    withlock(lock, () -> {
		    stepout(p, who);
		    return(null);
		});
	}
    }

    /*
     * Gets in line for spot and returns once it is this character's turn. While others are ahead,
     * goto is run once (walk up to the spot and wait there) and the character waits for those ahead
     * to step out. Characters gone quiet are passed over. Close the Turn once done at the spot.
     */
    public static Turn turn(BotContext ctx, String spot, String what, Runnable goto_) {
	String who = me(ctx);
	Path file = dir().resolve("queue-" + Store.safe(spot) + ".txt");
	Path lockfile = dir().resolve("queue-" + Store.safe(spot) + ".lock");
	startbeat(who);
	Turn t = new Turn(file, lockfile, who);
	try {
	    boolean walked = false;
	    String ahead0 = null;
	    while(true) {
		ctx.check();
		String ahead = withlock(lockfile, () -> {
			List<String> q = readlines(file);
			boolean in = false;
			for(String ln : q)
			    in |= ln.split("\t", -1)[0].equals(who);
			if(!in)
			    q.add(who + "\t" + System.currentTimeMillis());
			/* The first one still heard from, before this character, has the turn. */
			String first = null;
			for(String ln : q) {
			    String w = ln.split("\t", -1)[0];
			    if(w.equals(who))
				break;
			    if(alive(w)) {
				first = w;
				break;
			    }
			}
			/* Those gone quiet ahead of this character are taken out of the line. */
			int mine = indexof(q, who);
			List<String> nq = new ArrayList<>();
			for(int i = 0; i < q.size(); i++) {
			    if((i < mine) && !alive(q.get(i).split("\t", -1)[0]))
				continue;
			    nq.add(q.get(i));
			}
			writelines(file, nq);
			return(first);
		    });
		if(ahead == null)
		    return(t);
		if(!ahead.equals(ahead0)) {
		    ctx.log("%s: %s is there first; waiting for my turn", what, ahead);
		    ctx.note("Waiting for %s to finish at %s", ahead, what);
		    ahead0 = ahead;
		}
		if(!walked && (goto_ != null)) {
		    walked = true;
		    goto_.run();
		}
		waitfile(ctx, file, REREAD);
	    }
	} catch(RuntimeException e) {
	    t.close();
	    throw(e);
	}
    }

    private static int indexof(List<String> q, String who) {
	for(int i = 0; i < q.size(); i++) {
	    if(q.get(i).split("\t", -1)[0].equals(who))
		return(i);
	}
	return(q.size());
    }

    /*
     * The usual wait spot for an area: its arrival waypoint, just outside it, where routes into it end.
     * Nothing when it has none (the character waits where it is).
     */
    public static Runnable nearby(BotContext ctx, Areas.Area z) {
	return(nearby(ctx, z, "Walking to %s to wait for my turn"));
    }

    static Runnable nearby(BotContext ctx, Areas.Area z, String note) {
	return(() -> {
		NavGraph.Node n = ctx.graph.node(Arrival.node(z));
		if(n == null)
		    return;
		ctx.note(note, z.name);
		ctx.nav.go(n.loc, 1.5 * haven.MCache.tilesz.x);
	    });
    }

    /* A turn at area z, waiting at its arrival waypoint. */
    public static Turn at(BotContext ctx, Areas.Area z) {
	return(turn(ctx, "area-" + z.id, z.name, nearby(ctx, z)));
    }

    /* Checking in at storage: one character at a time in a storage area */

    /* Roles whose areas are worked by one character at a time. */
    static final List<String> QUEUED = Arrays.asList(Areas.STORAGE, "overflow", "dump", "drinkhub", "logs", "tools");

    public static boolean queued(Areas.Area z) {
	for(String r : QUEUED) {
	    if(z.has(r, null))
		return(true);
	}
	return(false);
    }

    /* The area this client is checked in at, its turn, and whether the character has been at it since. */
    private static Turn visit = null;
    private static int visitid = -1;
    private static boolean visited = false;
    private static long lasttick = 0;
    /* Within this many tiles of an area's edge counts as at it; beyond LEFT, once there, as gone from it. */
    static final int AT = 2, LEFT = 5;

    /*
     * Before a bot travels to area z (BotContext.arrive): a storage-like area is checked in at. The
     * character walks to its arrival waypoint first and gets in line there, so the first to arrive goes
     * first; the next waits at the waypoint until the one inside has left. Checked out on leaving it,
     * on checking in elsewhere, and when the job step ends.
     */
    public static void checkin(BotContext ctx, Areas.Area z, boolean far) {
	if((visit != null) && (visitid == z.id))
	    return;
	checkout();
	if(!queued(z))
	    return;
	/* One place in line at a time: any other is left from a client that was closed. */
	stepoutall(me(ctx));
	if(far)
	    nearby(ctx, z, "Going to %s's arrival waypoint to check in").run();
	Turn t = turn(ctx, "area-" + z.id, z.name, nearby(ctx, z));
	synchronized(Team.class) {
	    visit = t;
	    visitid = z.id;
	    visited = false;
	}
    }

    /* Leaves the area checked in at: the next one in line goes in. */
    public static void checkout() {
	Turn t;
	synchronized(Team.class) {
	    t = visit;
	    visit = null;
	    visitid = -1;
	    visited = false;
	}
	if(t != null)
	    t.close();
    }

    /* From the bot's checks: checked out once the character has been at the area and gone away from it. */
    public static void tick(BotContext ctx) {
	if(visit == null)
	    return;
	long now = System.currentTimeMillis();
	if(now - lasttick < 2000)
	    return;
	lasttick = now;
	try {
	    Areas.Area z = null;
	    for(Areas.Area a : ctx.areas.all()) {
		if(a.id == visitid)
		    z = a;
	    }
	    if(z == null) {
		checkout();
		return;
	    }
	    haven.Area t = z.tiles(ctx.lc);
	    haven.Coord2d me = ctx.mypos();
	    if(me == null)
		return;
	    haven.Coord tc = BotContext.tileof(me);
	    boolean at = (t != null) && haven.Area.corn(t.ul.sub(AT, AT), t.br.add(AT, AT)).contains(tc);
	    boolean gone = (t == null) || !haven.Area.corn(t.ul.sub(LEFT, LEFT), t.br.add(LEFT, LEFT)).contains(tc);
	    if(at)
		visited = true;
	    else if(visited && gone)
		checkout();
	} catch(haven.Loading l) {
	}
    }
}
