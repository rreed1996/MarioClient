package haven.sched;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.regex.*;

/*
 * Review sheets: a run's stills (run-....frames\) laid out a few to a
 * picture, each captioned with its number, time, what the bot was doing
 * and its newest log line, so a whole run can be looked over in a handful
 * of pictures (on a phone, or by a tool that reads pictures but not
 * video). Picked: every change of activity, the thread comments'
 * times, the last minute closely, and evenly spread stills between.
 *
 * Written to the client folder's run-reviews\run-...\ (next to the
 * client, where they are easy to find): sheet-01.jpg, ...,
 * review.txt, which lists each still and the run's events and comments,
 * and a copy of the run's log (run.txt). The video and every still stay
 * in the Scheduler's runs folder.
 */
public class Review {
    public static final int COLS = 2, ROWS = 3, PER = COLS * ROWS;
    public static final int MAXSHEETS = 8, MAX = PER * MAXSHEETS;
    public static final int CELLW = 760;
    /* The last stretch before the end is where failures show: kept closely. */
    public static final long ENDMS = 60_000;

    public static Path root(SchedData d) {return(Launcher.clientdir(d).resolve("run-reviews"));}
    public static Path dir(Path root, Path result) {return(root.resolve(result.getFileName().toString().replaceFirst("\\.txt$", "")));}

    public static class Still {
	public final Path file;
	public final long ms, at;
	public final String act, log, state, msg, aim;
	public Still(Path file, long ms, long at, String act, String log, String state, String msg, String aim) {
	    this.file = file; this.ms = ms; this.at = at; this.act = act; this.log = log;
	    this.state = state; this.msg = msg; this.aim = aim;
	}
	public Still(Path file, long ms, long at, String act, String log) {this(file, ms, at, act, log, "", "", "");}
    }

    /* The run's stills in order, from index.txt or (older runs) the file names alone. */
    public static List<Still> stills(Path fr) {
	List<Still> ret = new ArrayList<>();
	Path idx = fr.resolve("index.txt");
	if(Files.isRegularFile(idx)) {
	    try {
		for(String ln : Files.readAllLines(idx, StandardCharsets.UTF_8)) {
		    String[] p = ln.split("\t", -1);
		    if((p.length < 5) || !Files.isRegularFile(fr.resolve(p[0])))
			continue;
		    /* Older index lines stop after the log line. */
		    ret.add(new Still(fr.resolve(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2]), p[3], p[4],
				      (p.length > 5) ? p[5] : "", (p.length > 6) ? p[6] : "", (p.length > 7) ? p[7] : ""));
		}
	    } catch(IOException | RuntimeException e) {
	    }
	    if(!ret.isEmpty())
		return(ret);
	}
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(fr, "f*.jpg")) {
	    List<Path> all = new ArrayList<>();
	    for(Path p : ds)
		all.add(p);
	    Collections.sort(all);
	    /* No times: the picture's own bar shows them. */
	    for(Path p : all)
		ret.add(new Still(p, -1, -1, "", ""));
	} catch(IOException | RuntimeException e) {
	}
	return(ret);
    }

    private static final Pattern CTIME = Pattern.compile("(?<![\\d:])(\\d{1,2}:\\d{2}(?::\\d{2})?)(?![\\d:])");

    /* Times (ms into the run) mentioned in the thread's comments, e.g. "1:20 it walked past the chest". */
    public static List<Long> commenttimes(Path f) {
	List<Long> ret = new ArrayList<>();
	if((f == null) || !Files.isRegularFile(f))
	    return(ret);
	try {
	    for(String ln : Files.readAllLines(f, StandardCharsets.UTF_8)) {
		/* "time author: text": only the text's times. */
		int c = ln.indexOf(": ");
		Matcher m = CTIME.matcher((c >= 0) ? ln.substring(c + 2) : ln);
		while(m.find()) {
		    double s = Video.parsetime(m.group(1));
		    if(s >= 0)
			ret.add((long)(s * 1000));
		}
	    }
	} catch(IOException | RuntimeException e) {
	}
	return(ret);
    }

    /* Which stills to show, in order. */
    public static List<Integer> pick(List<Still> all, List<Long> marks) {
	int n = all.size();
	TreeSet<Integer> must = new TreeSet<>();
	if(n == 0)
	    return(new ArrayList<>());
	boolean timed = all.get(0).ms >= 0;
	must.add(0);
	must.add(n - 1);
	if(timed) {
	    long end = all.get(n - 1).ms;
	    /* Every change of activity: the first still showing the new one. */
	    for(int i = 1; i < n; i++) {
		if(!all.get(i).act.equals(all.get(i - 1).act))
		    must.add(i);
	    }
	    /* The nearest still to each time named in a comment, and the one before it. */
	    for(long t : marks) {
		int best = nearest(all, t);
		must.add(best);
		if(best > 0)
		    must.add(best - 1);
	    }
	    /* The last minute. */
	    for(int i = n - 1; (i >= 0) && (end - all.get(i).ms <= ENDMS); i--)
		must.add(i);
	}
	List<Integer> ret = new ArrayList<>(must);
	if(ret.size() > MAX) {
	    /* Too many: keep the last 2 sheets' worth as they are, spread the rest evenly. */
	    int tail = PER * 2;
	    List<Integer> head = ret.subList(0, ret.size() - tail), keep = new ArrayList<>();
	    int room = MAX - tail;
	    for(int k = 0; k < room; k++)
		keep.add(head.get((int)((long)k * head.size() / room)));
	    keep.addAll(ret.subList(ret.size() - tail, ret.size()));
	    ret = keep;
	} else {
	    /* Room left: fill the widest gaps (in time, or in stills) first. */
	    int want = Math.min(MAX, n);
	    while((must.size() < want) && (must.size() < n)) {
		int a = -1, b = -1;
		double gap = -1;
		Integer prev = null;
		for(int i : must) {
		    if((prev != null) && (i - prev > 1)) {
			double g = timed ? (all.get(i).ms - all.get(prev).ms) : (i - prev);
			if(g > gap) {
			    gap = g; a = prev; b = i;
			}
		    }
		    prev = i;
		}
		if(a < 0)
		    break;
		must.add((a + b) / 2);
	    }
	    ret = new ArrayList<>(must);
	}
	return(ret);
    }

    private static int nearest(List<Still> all, long t) {
	int best = 0;
	for(int i = 1; i < all.size(); i++) {
	    if(Math.abs(all.get(i).ms - t) < Math.abs(all.get(best).ms - t))
		best = i;
	}
	return(best);
    }

    private static String time(long ms) {return((ms < 0) ? "" : Video.time(ms / 1000.0));}

    /* Wraps text into at most `lines` lines that fit `w` pixels. */
    private static List<String> wrap(FontMetrics fm, String text, int w, int lines) {
	List<String> ret = new ArrayList<>();
	String rest = text.trim();
	while(!rest.isEmpty() && (ret.size() < lines)) {
	    int cut = rest.length();
	    while((cut > 1) && (fm.stringWidth(rest.substring(0, cut)) > w)) {
		int sp = rest.lastIndexOf(' ', cut - 1);
		cut = (sp > 0) ? sp : (cut - 1);
	    }
	    String ln = rest.substring(0, cut);
	    rest = rest.substring(cut).trim();
	    if(!rest.isEmpty() && (ret.size() == lines - 1)) {
		while((ln.length() > 1) && (fm.stringWidth(ln + "...") > w))
		    ln = ln.substring(0, ln.length() - 1);
		ln = ln + "...";
	    }
	    ret.add(ln);
	}
	return(ret);
    }

    private static final Font NUMF = new Font(Font.SANS_SERIF, Font.BOLD, 22);
    private static final Font ACTF = new Font(Font.SANS_SERIF, Font.BOLD, 19);
    private static final Font LOGF = new Font(Font.SANS_SERIF, Font.PLAIN, 17);
    private static final int CAPH = 132, PAD = 8;
    private static final Color LOGC = new Color(255, 225, 140), STATEC = new Color(170, 240, 170), MSGC = new Color(255, 170, 90), AIMC = new Color(120, 225, 255);

    private static BufferedImage sheet(List<Still> all, List<Integer> sel, int from, int sheetno, int sheets, String title) throws IOException {
	int cnt = Math.min(PER, sel.size() - from);
	int rows = (cnt + COLS - 1) / COLS;
	/* Cells keep the stills' shape; the first still sets it. */
	BufferedImage probe = javax.imageio.ImageIO.read(all.get(sel.get(from)).file.toFile());
	int cellh = (probe == null) ? (CELLW * 9 / 16) : (CELLW * probe.getHeight() / probe.getWidth());
	int headh = 34;
	int w = COLS * CELLW + (COLS + 1) * PAD, h = headh + rows * (cellh + CAPH + PAD) + PAD;
	BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
	Graphics2D g = out.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
	g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
	g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	g.setColor(new Color(24, 24, 28));
	g.fillRect(0, 0, w, h);
	g.setFont(ACTF);
	g.setColor(Color.WHITE);
	g.drawString(String.format("%s   sheet %d of %d", title, sheetno, sheets), PAD + 2, 24);
	for(int k = 0; k < cnt; k++) {
	    int idx = sel.get(from + k);
	    Still s = all.get(idx);
	    int x = PAD + (k % COLS) * (CELLW + PAD), y = headh + (k / COLS) * (cellh + CAPH + PAD);
	    BufferedImage img = (k == 0) ? probe : javax.imageio.ImageIO.read(s.file.toFile());
	    if(img != null)
		g.drawImage(img, x, y, CELLW, cellh, null);
	    /* Big still number in the corner, to point at ("still 14"). */
	    String num = "#" + (from + k + 1);
	    g.setFont(NUMF);
	    int nw = g.getFontMetrics().stringWidth(num) + 14;
	    g.setColor(new Color(200, 30, 30));
	    g.fillRect(x, y, nw, 30);
	    g.setColor(Color.WHITE);
	    g.drawString(num, x + 7, y + 23);
	    /* Caption under the picture. */
	    int cy = y + cellh;
	    g.setColor(new Color(40, 40, 48));
	    g.fillRect(x, cy, CELLW, CAPH);
	    g.setFont(ACTF);
	    FontMetrics fm = g.getFontMetrics();
	    String head = (s.ms >= 0) ? (time(s.ms) + "  " + s.act) : "(time and activity: see the bar on the picture)";
	    g.setColor(Color.WHITE);
	    int ty = cy + 22;
	    for(String ln : wrap(fm, head, CELLW - 12, 2)) {
		g.drawString(ln, x + 6, ty);
		ty += 22;
	    }
	    /* Most telling first, while there is room. */
	    g.setFont(LOGF);
	    String[][] more = {{"aim: ", s.aim}, {"game: ", s.msg}, {"log: ", (s.log.endsWith(" " + s.act) ? "" : s.log)}, {"", s.state}};
	    Color[] mc = {AIMC, MSGC, LOGC, STATEC};
	    for(int i = 0; i < more.length; i++) {
		if(more[i][1].isEmpty())
		    continue;
		g.setColor(mc[i]);
		for(String ln : wrap(g.getFontMetrics(), more[i][0] + more[i][1], CELLW - 12, (i == 2) ? 2 : 1)) {
		    if(ty > cy + CAPH - 4)
			break;
		    g.drawString(ln, x + 6, ty);
		    ty += 20;
		}
	    }
	}
	g.dispose();
	return(out);
    }

    private static void writejpg(BufferedImage img, Path to) throws IOException {
	javax.imageio.ImageWriter wr = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next();
	javax.imageio.ImageWriteParam p = wr.getDefaultWriteParam();
	p.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
	p.setCompressionQuality(0.85f);
	try(javax.imageio.stream.ImageOutputStream out = javax.imageio.ImageIO.createImageOutputStream(to.toFile())) {
	    wr.setOutput(out);
	    wr.write(null, new javax.imageio.IIOImage(img, null, null), p);
	} finally {
	    wr.dispose();
	}
    }

    /*
     * Builds (again) the run's review sheets; returns them in order, empty
     * if the run has no stills.
     */
    public static List<Path> build(SchedData d, Path result, String title) {return(build(root(d), result, title));}

    public static List<Path> build(Path root, Path result, String title) {
	String base = result.getFileName().toString().replaceFirst("\\.txt$", "");
	List<Path> ret = build(dir(root, result), Video.frames(result), Video.events(result), result.resolveSibling(base + ".comments.txt"), result,
		     "The run's full bot log is run.txt here. In " + result.getParent() + ": the video is " + Video.recording(result).getFileName() +
		     " and all stills are in " + Video.frames(result).getFileName() + "\\.", title);
	errors(dir(root, result), result.resolveSibling(base + ".err.txt"));
	return(ret);
    }

    /*
     * The client's error output (Launcher keeps it as run-....err.txt):
     * copied as errors.txt, its exception lines added to review.txt.
     */
    private static void errors(Path dir, Path err) {
	try {
	    if(!Files.isRegularFile(err) || !Files.isDirectory(dir))
		return;
	    Files.copy(err, dir.resolve("errors.txt"), StandardCopyOption.REPLACE_EXISTING);
	    List<String> hits = new ArrayList<>();
	    for(String ln : Files.readAllLines(err, StandardCharsets.ISO_8859_1)) {
		if(ln.matches(".*(Exception|Error)\\b.*") && !ln.trim().startsWith("at ") && (hits.size() < 30))
		    hits.add(ln.trim());
	    }
	    String txt = hits.isEmpty() ? "\nThe client's error output is errors.txt here (no exceptions in it).\n" :
		("\nThe client reported " + hits.size() + ((hits.size() >= 30) ? "+" : "") + " exception line(s) (all of it in errors.txt here):\n" + String.join("\n", hits) + "\n");
	    Path rv = dir.resolve("review.txt");
	    if(Files.isRegularFile(rv))
		Files.write(rv, txt.getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
	} catch(IOException | RuntimeException e) {
	}
    }

    /*
     * Sheets and review.txt into dir from the stills in frames; events,
     * comments and log (copied as run.txt) may be null. A run, or one
     * of the player's own recordings (bot.ManualRec).
     */
    public static List<Path> build(Path dir, Path frames, Path events, Path comments, Path log, String where, String title) {
	List<Path> ret = new ArrayList<>();
	List<Still> all = stills(frames);
	if(all.isEmpty())
	    return(ret);
	List<Long> marks = commenttimes(comments);
	List<Integer> sel = pick(all, marks);
	try {
	    Files.createDirectories(dir);
	    try(DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "sheet-*.jpg")) {
		for(Path p : ds)
		    Files.deleteIfExists(p);
	    }
	    if((log != null) && Files.isRegularFile(log) && !log.equals(dir.resolve("run.txt")))
		Files.copy(log, dir.resolve("run.txt"), StandardCopyOption.REPLACE_EXISTING);
	    int sheets = (sel.size() + PER - 1) / PER;
	    for(int i = 0; i < sheets; i++) {
		Path to = dir.resolve(String.format("sheet-%02d.jpg", i + 1));
		writejpg(sheet(all, sel, i * PER, i + 1, sheets, title), to);
		ret.add(to);
	    }
	    StringBuilder b = new StringBuilder();
	    b.append("Review: ").append(title).append('\n');
	    b.append(all.size()).append(" stills taken, ").append(sel.size()).append(" shown on ").append(sheets).append(" sheet(s), ")
		.append(COLS).append(" across and ").append(ROWS).append(" down, numbered #1 on.\n");
	    b.append("Stills: one at every change of activity, at times named in thread comments, all of the last ")
		.append(ENDMS / 1000).append(" s, and evenly spread between.\n\n");
	    b.append("#  sheet  time  still  activity | newest log line | aim | game message | character\n");
	    for(int k = 0; k < sel.size(); k++) {
		Still s = all.get(sel.get(k));
		b.append(String.format("#%d  %d  %s  %s  %s | %s | %s | %s | %s\n", k + 1, k / PER + 1, time(s.ms), s.file.getFileName(), s.act, s.log, s.aim, s.msg, s.state));
	    }
	    List<String> ev = (events == null) ? Collections.emptyList() : Video.eventfile(events);
	    if(!ev.isEmpty()) {
		b.append("\nEvents (time into the run, activity):\n");
		for(String e : ev)
		    b.append(e).append('\n');
	    }
	    Path cm = comments;
	    if((cm != null) && Files.isRegularFile(cm)) {
		b.append("\nComments from the run's Discord thread:\n");
		for(String ln : Files.readAllLines(cm, StandardCharsets.UTF_8))
		    b.append(ln).append('\n');
	    }
	    if(where != null)
		b.append('\n').append(where).append('\n');
	    Files.write(dir.resolve("review.txt"), b.toString().getBytes(StandardCharsets.UTF_8));
	} catch(IOException | RuntimeException e) {
	    System.err.println("Review sheets in " + dir + ": " + e);
	}
	return(ret);
    }

    /* Deletes a run's review folder; true if there was one. */
    public static boolean delete(Path dir) throws IOException {
	if(!Files.isDirectory(dir))
	    return(false);
	try(DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
	    for(Path p : ds)
		Files.deleteIfExists(p);
	}
	Files.deleteIfExists(dir);
	return(true);
    }

    /* For trying it by hand: java -cp hafen.jar haven.sched.Review OUTDIR runs\run-123.txt ... */
    public static void main(String[] args) {
	Path root = Paths.get(args[0]);
	for(int i = 1; i < args.length; i++) {
	    Path r = Paths.get(args[i]);
	    List<Path> got = build(root, r, r.getFileName().toString());
	    System.out.println(r + ": " + got.size() + " sheet(s) in " + dir(root, r));
	}
    }
}
