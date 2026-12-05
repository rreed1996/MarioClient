package haven;

import java.awt.Color;
import java.awt.image.BufferedImage;

/**
 * MarioClient: zoom buttons on the screen (owner, 2026-12-05: over Remote
 * Desktop there is no mouse wheel to zoom with, so zooming must work by
 * clicking). A "+" (closer) and a "-" (further out) button; holding one
 * keeps zooming. HUD module "zoom" (MarioHud.hzoom), off until switched on
 * in Custom settings > Controls (pref hud-zoom-on); moved with Edit HUD,
 * and turned upright or sideways by right-clicking it there.
 */
public class ZoomBar extends Widget implements HudModule.Orientable {
    private static final int S = UI.scale(30);
    private static final float STEP = 1.12f;
    private final Btn in, out;

    public ZoomBar() {
	in = add(new Btn(-1), Coord.z);
	out = add(new Btn(1), Coord.z);
	vertical(true);
    }

    public void vertical(boolean v) {
	out.move(v ? Coord.of(0, S + UI.scale(2)) : Coord.of(S + UI.scale(2), 0));
	pack();
    }

    /* dir > 0: further out. */
    private void step(int dir) {
	GameUI gui = getparent(GameUI.class);
	if((gui == null) || (gui.map == null))
	    return;
	MapView.Camera c = gui.map.camera;
	float z = c.zoom();
	if(Float.isNaN(z)) {
	    ui.msg("This camera has no zoom; pick another under Options > Video settings.");
	    return;
	}
	c.zoom((dir > 0) ? (z * STEP) : (z / STEP));
    }

    private static Tex face(boolean plus, boolean down) {
	BufferedImage img = down ? Theme.plate(S, S, Theme.CTRL, Theme.CTRLDN, Color.WHITE) : Theme.plate(S, S, Theme.CTRL, Theme.CTRLLO, Theme.EDGE);
	java.awt.Graphics2D g = img.createGraphics();
	g.setColor(Theme.ACCENT);
	int m = S / 4, t = Math.max(2, S / 10), o = down ? 1 : 0;
	g.fillRect(m + o, (S - t) / 2 + o, S - (2 * m), t);
	if(plus)
	    g.fillRect((S - t) / 2 + o, m + o, t, S - (2 * m));
	g.dispose();
	return(new TexI(img));
    }

    private class Btn extends Widget {
	final int dir;
	final Tex up, down;
	UI.Grab grab = null;
	double next = 0;

	Btn(int dir) {
	    super(Coord.of(S, S));
	    this.dir = dir;
	    up = face(dir < 0, false);
	    down = face(dir < 0, true);
	    settip((dir < 0) ? "Zoom in (hold to keep zooming)" : "Zoom out (hold to keep zooming)");
	}

	public void draw(GOut g) {
	    g.image((grab != null) ? down : up, Coord.z);
	}

	public boolean mousedown(MouseDownEvent ev) {
	    if((ev.b != 1) || HudModule.editing)
		return(super.mousedown(ev));
	    step(dir);
	    grab = ui.grabmouse(this);
	    next = 0.35;
	    return(true);
	}

	public boolean mouseup(MouseUpEvent ev) {
	    if((ev.b == 1) && (grab != null)) {
		grab.remove();
		grab = null;
		return(true);
	    }
	    return(super.mouseup(ev));
	}

	public void tick(double dt) {
	    super.tick(dt);
	    if(grab != null) {
		next -= dt;
		if(next <= 0) {
		    step(dir);
		    next = 0.08;
		}
	    }
	}
    }
}
