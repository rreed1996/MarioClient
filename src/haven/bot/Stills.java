package haven.bot;

import haven.*;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.util.*;

/*
 * The stills of recordings (scheduled runs: AutoRun; playing by hand:
 * ManualRec). Each is the game's picture at most 1280 wide with, at the
 * bottom, time and activity, and above it what else was going on: the
 * bot's aim (BotAim), the game's latest message, the character's state
 * (CharState) and the newest log line; a small top-down map sits in the
 * top right corner. The same facts go into the frames folder's index.txt,
 * one line per still:
 * file, ms into the recording, epoch ms, activity, log line, state, game message, aim
 * (tab separated), which review sheets (sched.Review) caption from.
 */
public class Stills {
    public static final int LOG = 0, STATE = 1, MSG = 2, AIM = 3, N = 4;
    static final String[] TAG = {"log: ", "", "game: ", "aim: "};
    static final Color[] COL = {new Color(255, 230, 150), new Color(170, 240, 170), new Color(255, 170, 90), new Color(120, 225, 255)};
    /* Game messages older than this aren't shown. */
    static final long MSGKEEP = 15_000;

    /* What else is going on now, by index above; entries may be "". */
    public static String[] extras(GameUI gui, BotManager m) {
	String[] ret = new String[N];
	Arrays.fill(ret, "");
	try {
	    String l = (m == null) ? null : m.lastline();
	    ret[LOG] = (l == null) ? "" : l;
	    ret[STATE] = CharState.line(gui);
	    String msg = CharState.recentmsg(gui, MSGKEEP);
	    ret[MSG] = (msg == null) ? "" : msg;
	    ret[AIM] = BotAim.line(gui);
	} catch(RuntimeException e) {
	}
	return(ret);
    }

    public static String clean(String s) {return((s == null) ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));}

    public static String indexline(String name, long ms, long at, String act, String[] ex) {
	StringBuilder b = new StringBuilder();
	b.append(name).append('\t').append(ms).append('\t').append(at).append('\t').append(clean(act));
	for(int i = 0; i < N; i++)
	    b.append('\t').append(clean((ex == null) ? "" : ex[i]));
	return(b.append('\n').toString());
    }

    /* The still: src scaled, the bars, and the inset map (may be null). */
    public static BufferedImage make(BufferedImage src, long ms, String act, String[] ex, BufferedImage inset) {return(make(src, ms, act, ex, inset, null));}

    /*
     * With mouse (the pointer in the game's own pixels, or null) drawn as a
     * ring and cross: the game's picture is taken before the pointer is drawn.
     */
    public static BufferedImage make(BufferedImage src, long ms, String act, String[] ex, BufferedImage inset, Coord mouse) {
	int sw = src.getWidth();
	int w = src.getWidth(), h = src.getHeight();
	if(w > 1280) {
	    h = h * 1280 / w;
	    w = 1280;
	}
	w &= ~1;
	h &= ~1;
	BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
	java.awt.Graphics2D gr = out.createGraphics();
	gr.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
	gr.drawImage(src, 0, 0, w, h, null);
	gr.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	if(inset != null)
	    gr.drawImage(inset, w - inset.getWidth() - 6, 6, null);
	if(mouse != null) {
	    int mx = mouse.x * w / sw, my = mouse.y * w / sw;
	    gr.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
	    gr.setStroke(new java.awt.BasicStroke(5));
	    gr.setColor(Color.BLACK);
	    gr.drawOval(mx - 18, my - 18, 36, 36);
	    gr.setStroke(new java.awt.BasicStroke(3));
	    gr.setColor(new Color(255, 60, 220));
	    gr.drawOval(mx - 18, my - 18, 36, 36);
	    gr.drawLine(mx - 28, my, mx - 8, my);
	    gr.drawLine(mx + 8, my, mx + 28, my);
	    gr.drawLine(mx, my - 28, mx, my - 8);
	    gr.drawLine(mx, my + 8, mx, my + 28);
	}
	gr.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
	String text = String.format("%d:%02d  %s", ms / 60000, (ms / 1000) % 60, (act == null) ? "" : act);
	gr.setColor(new Color(0, 0, 0, 170));
	gr.fillRect(0, h - 26, w, 26);
	gr.setColor(Color.WHITE);
	gr.drawString(text, 8, h - 8);
	int y = h - 26;
	gr.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
	if(ex != null) {
	    for(int i = 0; i < N; i++) {
		String s = ex[i];
		if((s == null) || s.isEmpty())
		    continue;
		/* The log line that only repeats the activity says nothing new. */
		if((i == LOG) && (act != null) && s.endsWith(" " + act))
		    continue;
		gr.setColor(new Color(0, 0, 0, 150));
		gr.fillRect(0, y - 20, w, 20);
		gr.setColor(COL[i]);
		gr.drawString(TAG[i] + s, 8, y - 5);
		y -= 20;
	    }
	}
	gr.dispose();
	return(out);
    }
}
