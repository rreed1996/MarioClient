package haven;

import java.awt.image.BufferedImage;

/**
 * Recolors the stock HUD artwork (minimap/menu frames, HUD buttons, hotbar,
 * chat border...) into the black and steel-grey theme as it is loaded.
 *
 * Shapes, edges and transparency are kept exactly; only colors change:
 * each pixel's brightness is mapped onto a dark-to-light steel ramp. This
 * restyles the HUD without redrawing artwork whose layout we must match.
 * Images whose colors carry meaning (buffs, combat, meters, calendar,
 * character sheet) are left alone.
 *
 * Kept free of other theme dependencies because it runs during resource
 * loading, possibly very early.
 */
public class HudSkin {
    public static final boolean on = Utils.getprefb("ui-theme", true);

    private static final String[] RECOLOR = {
	"gfx/hud/blframe", "gfx/hud/brframe",
	"gfx/hud/csearch",
	"gfx/hud/lbtn-", "gfx/hud/rbtn-",
	"gfx/hud/hb-",
	"gfx/hud/chat-", "gfx/hud/chantex",
	"gfx/hud/mmap/ptex",
	"gfx/hud/equip/bg", "gfx/hud/bosq",
	"gfx/hud/wnd/tl", "gfx/hud/wnd/tr", "gfx/hud/wnd/bl", "gfx/hud/wnd/br",
	"gfx/hud/wnd/ext",
	"gfx/hud/vm-",
	"gfx/hud/sc-",
    };

    public static boolean recolors(String resname) {
	if(!on || (resname == null))
	    return(false);
	for(String p : RECOLOR) {
	    if(resname.startsWith(p))
		return(true);
	}
	return(false);
    }

    /* Steel ramp: brightness 0..1 -> color. */
    private static final int[][] RAMP = {
	{  6,   7,   9},	/* 0.00 */
	{ 24,  26,  29},	/* 0.25 */
	{ 66,  70,  76},	/* 0.50 */
	{124, 130, 138},	/* 0.75 */
	{212, 217, 224},	/* 1.00 */
    };

    static int steel(int argb) {
	int a = (argb >>> 24) & 0xff;
	if(a == 0)
	    return(argb);
	int r = (argb >> 16) & 0xff, g = (argb >> 8) & 0xff, b = argb & 0xff;
	double l = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
	/* Slight contrast curve so frames stay dark and edges still read. */
	l = Math.pow(l, 1.1);
	double p = l * (RAMP.length - 1);
	int i = Math.min((int)p, RAMP.length - 2);
	double f = p - i;
	int nr = (int)Math.round(RAMP[i][0] + (RAMP[i + 1][0] - RAMP[i][0]) * f);
	int ng = (int)Math.round(RAMP[i][1] + (RAMP[i + 1][1] - RAMP[i][1]) * f);
	int nb = (int)Math.round(RAMP[i][2] + (RAMP[i + 1][2] - RAMP[i][2]) * f);
	return((a << 24) | (nr << 16) | (ng << 8) | nb);
    }

    /** Returns img recolored to steel if resname is HUD artwork we restyle, else img unchanged. */
    public static BufferedImage filter(String resname, BufferedImage img) {
	if((img == null) || !recolors(resname))
	    return(img);
	int w = img.getWidth(), h = img.getHeight();
	/* Keep the original pixel format: the client builds textures from it. */
	BufferedImage ret = new BufferedImage(img.getColorModel(), img.copyData(null), img.isAlphaPremultiplied(), null);
	int[] px = img.getRGB(0, 0, w, h, null, 0, w);
	for(int i = 0; i < px.length; i++)
	    px[i] = steel(px[i]);
	ret.setRGB(0, 0, w, h, px, 0, w);
	return(ret);
    }
}
