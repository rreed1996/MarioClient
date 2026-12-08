package haven.sched;

import java.awt.*;

/* Scheduler windows sized to what they show, never past the screen, and resizable. */
public class Sizes {
    /* The usable screen (without the task bar). */
    static Rectangle screen() {
	return(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
    }

    /* Packs w to its contents, at least minw x minh, at most the screen, and keeps it on the screen. */
    public static void fit(Window w, int minw, int minh) {
	w.pack();
	size(w, Math.max(w.getWidth(), minw), Math.max(w.getHeight(), minh));
    }

    /* Grows w to what its contents now want (never shrinks it), within the screen. */
    public static void grow(Window w) {
	Dimension p = w.getPreferredSize();
	size(w, Math.max(w.getWidth(), p.width), Math.max(w.getHeight(), p.height));
    }

    private static void size(Window w, int wd, int ht) {
	Rectangle s = screen();
	wd = Math.min(wd, s.width - 20);
	ht = Math.min(ht, s.height - 20);
	w.setSize(wd, ht);
	if(w instanceof Dialog)
	    ((Dialog)w).setResizable(true);
	if(w instanceof Frame)
	    ((Frame)w).setResizable(true);
	int x = Math.max(s.x, Math.min(w.getX(), s.x + s.width - wd));
	int y = Math.max(s.y, Math.min(w.getY(), s.y + s.height - ht));
	w.setLocation(x, y);
	w.validate();
    }
}
