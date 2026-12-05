package haven;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.*;
import haven.render.*;

/**
 * MarioClient: a small circle over each crop showing its growth stage
 * (owner; Nurgling shows the same kind of marker). Drawn flat on the screen
 * above the plant:
 *  - red: just planted (stage 0);
 *  - blue: the crop's seed stage, where it can be harvested early for seeds
 *    (e.g. carrots at 3, turnips at 1, leeks at 2);
 *  - green: fully grown, ready to harvest;
 *  - otherwise a yellow-to-lime circle with the stage number;
 *  - grey with the number: a crop whose final stage isn't known.
 * The stage is the first number of the plant's sprite data; final and seed
 * stages are from CROPS.md.
 */
public class CropMarker extends Sprite implements PView.Render2D {
    /** Plant resource basename -> {final stage, seed stage or -1} (CROPS.md). */
    public static final Map<String, int[]> STAGES = new HashMap<>();
    static {
	Object[][] t = {
	    {"carrot", 4, 3}, {"turnip", 3, 1}, {"beet", 3, -1}, {"redonion", 3, -1}, {"yellowonion", 3, -1}, {"whiteonion", 3, -1},
	    {"garlic", 4, -1}, {"leek", 4, 2}, {"lettuce", 4, -1}, {"greenkale", 4, -1}, {"pumpkin", 4, -1},
	    {"flax", 3, -1}, {"hemp", 4, -1}, {"wheat", 3, -1}, {"barley", 3, -1}, {"millet", 3, -1},
	    {"poppy", 4, -1}, {"pipeweed", 4, -1}, {"stringgrass", 3, -1}, {"wildbrassica", 3, -1},
	    {"wildonion", 3, -1}, {"tuber", 3, -1}, {"wildflower", 3, -1}, {"wine", 6, -1}, {"hops", 6, -1},
	    {"pepper", 6, -1}, {"pea", 4, -1}, {"cucumber", 4, -1}, {"wildgourd", 4, -1}, {"gourd", 3, -1},
	    {"radish", 4, -1}, {"watermelon", 4, -1},	/* owner, 2026-12-03 */
	};
	for(Object[] r : t)
	    /* Changed after a game update in gamefacts.txt: crop.PLANT.stage / seedstage. */
	    STAGES.put((String)r[0], new int[] {haven.bot.GameFacts.i("crop." + r[0] + ".stage", (Integer)r[1]),
						 ((Integer)r[2] < 0) ? -1 : haven.bot.GameFacts.i("crop." + r[0] + ".seedstage", (Integer)r[2])});
    }

    /** Is res a crop (a plant in a field)? */
    public static boolean crop(String res) {
	return((res != null) && res.startsWith(haven.bot.GameFacts.s("dir.plants")));
    }

    private final Gob gob;

    public CropMarker(Gob gob) {
	super(gob, null);
	this.gob = gob;
    }

    /** The plant's stage, or -1 if not known. */
    public static int stage(Gob gob) {
	ResDrawable d = gob.getattr(ResDrawable.class);
	if(d == null)
	    return(-1);
	MessageBuf m = d.sdt();
	return(m.eom() ? 0 : m.uint8());
    }

    private static final Map<String, Tex> texs = new HashMap<>();

    private static Tex tex(Color c, String text) {
	String key = c.getRGB() + "|" + text;
	synchronized(texs) {
	    Tex t = texs.get(key);
	    if(t != null)
		return(t);
	}
	int s = UI.scale(15);
	BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
	Graphics2D g = img.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setColor(new Color(10, 10, 12, 220));
	g.fillOval(0, 0, s - 1, s - 1);
	g.setColor(c);
	int b = Math.max(2, s / 7);
	g.fillOval(b, b, s - 1 - 2 * b, s - 1 - 2 * b);
	if(!text.isEmpty()) {
	    g.setFont(Text.sans.deriveFont(java.awt.Font.BOLD, (float)UI.scale(10)));
	    java.awt.FontMetrics fm = g.getFontMetrics();
	    int x = (s - fm.stringWidth(text)) / 2, y = (s - fm.getHeight()) / 2 + fm.getAscent();
	    g.setColor(new Color(0, 0, 0, 200));
	    g.drawString(text, x + 1, y + 1);
	    g.setColor(Color.WHITE);
	    g.drawString(text, x, y);
	}
	g.dispose();
	Tex t = new TexI(img);
	synchronized(texs) {texs.put(key, t);}
	return(t);
    }

    private static final Color RED = new Color(220, 60, 50), BLUE = new Color(70, 140, 235), GREEN = new Color(70, 200, 70);
    private static final Color GREY = new Color(140, 140, 140);

    /** The marker for a crop at stage st, or null to show none. */
    public static Tex marker(String res, int st) {
	if(st < 0)
	    return(null);
	int[] inf = STAGES.get(res.substring(res.lastIndexOf('/') + 1));
	if(inf == null)
	    return(tex(GREY, Integer.toString(st)));
	if(st >= inf[0])
	    return(tex(GREEN, ""));
	if(st == 0)
	    return(tex(RED, ""));
	if(st == inf[1])
	    return(tex(BLUE, Integer.toString(st)));
	/* Growing: from yellow toward lime as it nears the end. */
	float f = (float)st / inf[0];
	Color c = new Color((int)(235 - 90 * f), (int)(200 + 30 * f), 60);
	return(tex(c, Integer.toString(st)));
    }

    public void draw(GOut g, Pipe state) {
	if(!GobView.cropstage)
	    return;
	String res = GobView.resname(gob);
	if(!crop(res))
	    return;
	Tex t = marker(res, stage(gob));
	if(t == null)
	    return;
	Coord sc = Homo3D.obj2view(new Coord3f(0, 0, 2), state, Area.sized(g.sz())).round2();
	g.aimage(t, sc, 0.5, 0.5);
    }
}
