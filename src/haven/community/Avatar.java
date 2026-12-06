package haven.community;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;

/* The bot's picture, drawn in code: a riveted steel plate with a bevelled M on black. */
public class Avatar {
    public static final String VERSION = "1";

    public static BufferedImage draw(int sz) {
	BufferedImage img = new BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB);
	Graphics2D g = img.createGraphics();
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	g.setColor(new Color(10, 11, 12));
	g.fillRect(0, 0, sz, sz);
	float u = sz / 64f;
	/* Plate: steel gradient with a light top-left bevel and a dark bottom-right one. */
	float m = 7 * u, w = sz - 2 * m;
	g.setPaint(new GradientPaint(m, m, new Color(150, 158, 166), m + w, m + w, new Color(78, 84, 90)));
	g.fill(new Rectangle2D.Float(m, m, w, w));
	float b = 2.5f * u;
	g.setColor(new Color(205, 212, 218));
	g.fill(poly(m, m, m + w, m, m + w - b, m + b, m + b, m + b, m + b, m + w - b, m, m + w));
	g.setColor(new Color(42, 45, 48));
	g.fill(poly(m + w, m + w, m, m + w, m + b, m + w - b, m + w - b, m + w - b, m + w - b, m + b, m + w, m));
	/* Rivets in the corners. */
	float r = 2.6f * u, in = m + 5.5f * u;
	for(float[] c : new float[][] {{in, in}, {sz - in, in}, {in, sz - in}, {sz - in, sz - in}}) {
	    g.setPaint(new GradientPaint(c[0] - r, c[1] - r, new Color(225, 230, 234), c[0] + r, c[1] + r, new Color(60, 64, 68)));
	    g.fill(new Ellipse2D.Float(c[0] - r, c[1] - r, 2 * r, 2 * r));
	}
	/* The letter: a dark engraving with a light lower edge. */
	Font f = new Font(Font.SANS_SERIF, Font.BOLD, Math.round(34 * u));
	g.setFont(f);
	FontMetrics fm = g.getFontMetrics();
	String t = "M";
	float tx = (sz - fm.stringWidth(t)) / 2f, ty = (sz - fm.getHeight()) / 2f + fm.getAscent();
	g.setColor(new Color(215, 220, 225));
	g.drawString(t, tx + 0.8f * u, ty + 0.8f * u);
	g.setColor(new Color(24, 26, 28));
	g.drawString(t, tx, ty);
	g.dispose();
	return(img);
    }

    private static Shape poly(float... xy) {
	Path2D.Float p = new Path2D.Float();
	p.moveTo(xy[0], xy[1]);
	for(int i = 2; i < xy.length; i += 2)
	    p.lineTo(xy[i], xy[i + 1]);
	p.closePath();
	return(p);
    }

    public static byte[] png(int sz) {
	try {
	    ByteArrayOutputStream out = new ByteArrayOutputStream();
	    ImageIO.write(draw(sz), "png", out);
	    return(out.toByteArray());
	} catch(IOException e) {
	    throw(new RuntimeException(e));
	}
    }

    /* Writes the picture to a file, to look at it: java -cp mariodiscord.jar haven.community.Avatar out.png */
    public static void main(String[] args) throws IOException {
	ImageIO.write(draw(512), "png", new File((args.length > 0) ? args[0] : "avatar.png"));
    }
}
