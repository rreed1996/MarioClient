package haven;

import java.awt.*;
import java.awt.geom.*;
import java.awt.geom.Area;
import static haven.HudIcons.*;

/* Bot bar icons, drawn in code on a 32x32 grid. Used through HudIcons. */
public class BotIcons {
    public static final String[] NAMES = {
	"cat-storage", "cat-farming", "cat-travel", "cat-tools",
	"bot-deposit", "bot-depositq", "bot-fetch", "bot-store", "bot-sortq", "bot-manage", "bot-tidy", "bot-boards", "bot-blocks", "bot-branches", "bot-build", "bot-market", "bot-forage", "bot-stone", "bot-clay", "bot-clear", "bot-landscape", "bot-pave",
	"bot-plow", "bot-harvest", "bot-farmall", "bot-farmq", "bot-swill", "bot-feed", "bot-sheep", "bot-sheepadd", "bot-sheepmilk", "bot-sheepshear", "bot-sheepcull",
	"bot-goat", "bot-goatadd", "bot-goatmilk", "bot-goatshear", "bot-goatcull",
	"bot-cattle", "bot-cattleadd", "bot-cattlemilk", "bot-cattlecull",
	"bot-pig", "bot-pigadd", "bot-pigcull",
	"bot-horse", "bot-horseadd", "bot-horsecull",
	"bot-goto", "bot-scenario", "bot-calibrate", "bot-gamecheck", "bot-footprint", "bot-trees",
	"bot-areas", "bot-log", "bot-cookbook", "bot-running", "bot-stop",
	"wp-walk", "wp-door",
    };

    private static final Color WOOD = new Color(176, 124, 72), WOODDK = new Color(122, 82, 46);
    private static final Color GREEN = new Color(96, 168, 76), WHEAT = new Color(226, 190, 92);
    private static final Color BLUE = new Color(78, 146, 222), RED = new Color(206, 58, 50);
    private static final Color GOLD = new Color(232, 186, 58), SOIL = new Color(124, 92, 64);

    static boolean draw(String name, Graphics2D g) {
	switch(name) {
	case "cat-storage":   crate(g); return(true);
	case "wp-walk":       wpwalk(g); return(true);
	case "wp-door":       wpdoor(g); return(true);
	case "cat-farming":   sprout(g); return(true);
	case "cat-travel":    compass(g); return(true);
	case "cat-tools":     wrench(g); return(true);
	case "bot-deposit":   crate(g, 0); return(true);
	case "bot-depositq":  crate(g, 0); star(g, 24, 8, 6); return(true);
	case "bot-fetch":     crate(g, 1); return(true);
	case "bot-store":     chest(g); return(true);
	case "bot-sortq":     sortq(g); return(true);
	case "bot-manage":    crate(g, 0); line(g, RED, 2.2f, 22, 26, 30, 18); line(g, RED, 2.2f, 30, 18, 30, 24); line(g, RED, 2.2f, 30, 18, 24, 18); return(true);
	case "bot-tidy":      chest(g); line(g, BLUE, 2.2f, 20, 20, 30, 10); line(g, BLUE, 2.2f, 30, 10, 30, 16); line(g, BLUE, 2.2f, 30, 10, 24, 10); return(true);
	case "bot-boards":    planks(g); return(true);
	case "bot-blocks":    blocks(g); return(true);
	case "bot-branches":  branches(g); return(true);
	case "bot-build":     house(g); return(true);
	case "bot-market":    stall(g); return(true);
	case "bot-forage":    forage(g); return(true);
	case "bot-stone":     rocks(g); return(true);
	case "bot-clay":      clay(g); return(true);
	case "bot-clear":     clearing(g); return(true);
	case "bot-landscape": landscape(g); return(true);
	case "bot-pave":      paving(g); return(true);
	case "bot-plow":      plow(g); return(true);
	case "bot-harvest":   wheat(g); return(true);
	case "bot-farmq":     wheat(g); star(g, 24, 8, 6); return(true);
	case "bot-farmall":   wheat(g); line(g, GREEN, 2.4f, 25, 3, 25, 13); line(g, GREEN, 2.4f, 20, 8, 30, 8); return(true);
	case "bot-swill":     swill(g); return(true);
	case "bot-feed":      swill(g); line(g, RED, 2.2f, 27, 18, 31, 12); return(true);
	case "bot-sheep":     sheep(g); return(true);
	case "bot-sheepadd":  sheep(g); line(g, GREEN, 2.4f, 26, 3, 26, 11); line(g, GREEN, 2.4f, 22, 7, 30, 7); return(true);
	case "bot-sheepmilk": sheep(g); shape(g, poly(26, 2, 30, 9, 22, 9), BLUE); shape(g, new Ellipse2D.Double(22, 6, 8, 7), BLUE); return(true);
	case "bot-sheepshear": sheep(g); shears(g); return(true);
	case "bot-sheepcull": sheep(g); line(g, RED, 2.6f, 22, 2, 30, 10); line(g, RED, 2.6f, 30, 2, 22, 10); return(true);
	case "bot-goat":      goat(g); return(true);
	case "bot-goatadd":   goat(g); line(g, GREEN, 2.4f, 26, 3, 26, 11); line(g, GREEN, 2.4f, 22, 7, 30, 7); return(true);
	case "bot-goatmilk":  goat(g); shape(g, poly(26, 2, 30, 9, 22, 9), BLUE); shape(g, new Ellipse2D.Double(22, 6, 8, 7), BLUE); return(true);
	case "bot-goatshear": goat(g); shears(g); return(true);
	case "bot-goatcull":  goat(g); line(g, RED, 2.6f, 22, 2, 30, 10); line(g, RED, 2.6f, 30, 2, 22, 10); return(true);
	case "bot-cattle":    cow(g); return(true);
	case "bot-cattleadd": cow(g); line(g, GREEN, 2.4f, 26, 3, 26, 11); line(g, GREEN, 2.4f, 22, 7, 30, 7); return(true);
	case "bot-cattlemilk": cow(g); shape(g, poly(26, 2, 30, 9, 22, 9), BLUE); shape(g, new Ellipse2D.Double(22, 6, 8, 7), BLUE); return(true);
	case "bot-cattlecull": cow(g); line(g, RED, 2.6f, 22, 2, 30, 10); line(g, RED, 2.6f, 30, 2, 22, 10); return(true);
	case "bot-pig":       pig(g); return(true);
	case "bot-pigadd":    pig(g); line(g, GREEN, 2.4f, 26, 3, 26, 11); line(g, GREEN, 2.4f, 22, 7, 30, 7); return(true);
	case "bot-pigcull":   pig(g); line(g, RED, 2.6f, 22, 2, 30, 10); line(g, RED, 2.6f, 30, 2, 22, 10); return(true);
	case "bot-horse":     horse(g); return(true);
	case "bot-horseadd":  horse(g); line(g, GREEN, 2.4f, 26, 3, 26, 11); line(g, GREEN, 2.4f, 22, 7, 30, 7); return(true);
	case "bot-horsecull": horse(g); line(g, RED, 2.6f, 22, 2, 30, 10); line(g, RED, 2.6f, 30, 2, 22, 10); return(true);
	case "bot-goto":      flag(g); return(true);
	case "bot-scenario":  scenario(g); return(true);
	case "bot-calibrate": gauge(g); return(true);
	case "bot-gamecheck": checklist(g); return(true);
	case "bot-footprint": footprint(g); return(true);
	case "bot-trees":     trees(g); return(true);
	case "bot-areas":     areas(g); return(true);
	case "bot-log":       scroll(g); return(true);
	case "bot-cookbook":  book(g); return(true);
	case "bot-running":   gear(g); return(true);
	case "bot-stop":      stop(g); return(true);
	}
	return(false);
    }

    /* A heap of grey stones. */
    /* Ball clay: grey-brown balls over a line of shallow water. */
    private static void clay(Graphics2D g) {
	line(g, BLUE, 2.4f, 3, 27, 29, 27);
	Color cl = new Color(168, 140, 116), dk = new Color(110, 88, 70);
	double[][] r = {{5, 14, 10, 10}, {16, 14, 10, 10}, {10, 5, 10, 10}};
	for(double[] s : r) {
	    java.awt.geom.Ellipse2D e = new java.awt.geom.Ellipse2D.Double(s[0], s[1], s[2], s[3]);
	    shape(g, e, cl);
	    g.setColor(dk);
	    g.draw(e);
	}
    }

    private static void rocks(Graphics2D g) {
	Color st = new Color(150, 152, 158), dk = new Color(96, 98, 104);
	double[][] r = {{5, 17, 11, 9}, {15, 16, 12, 10}, {9, 9, 11, 9}, {19, 8, 8, 8}};
	for(double[] s : r) {
	    java.awt.geom.Ellipse2D e = new java.awt.geom.Ellipse2D.Double(s[0], s[1], s[2], s[3]);
	    shape(g, e, st);
	    g.setColor(dk);
	    g.draw(e);
	}
    }

    /* Cleared ground: a cut stump and a boulder on a flat line. */
    private static void clearing(Graphics2D g) {
	g.setColor(WOODDK);
	g.setStroke(new BasicStroke(1.6f));
	g.draw(new Line2D.Double(3, 26, 29, 26));
	shape(g, new Rectangle2D.Double(6, 17, 9, 9), WOOD);
	shape(g, new Ellipse2D.Double(6, 15, 9, 4), WOODDK);
	Ellipse2D r = new Ellipse2D.Double(17, 15, 11, 11);
	shape(g, r, new Color(150, 152, 158));
	g.setColor(new Color(96, 98, 104));
	g.draw(r);
    }

    /* Levelled ground: a hill cut down to a flat line, a shovel standing in it. */
    private static void landscape(Graphics2D g) {
	shape(g, poly(3, 26, 10, 14, 17, 20, 22, 12, 29, 26), SOIL);
	g.setColor(GOLD);
	g.setStroke(new BasicStroke(1.8f));
	g.draw(new Line2D.Double(3, 20, 29, 20));
	line(g, WOODDK, 2.0f, 24, 4, 24, 16);
	shape(g, poly(21, 15, 27, 15, 24, 21), new Color(150, 152, 158));
    }

    /* Paving: a grid of grey stones on soil, the last one going down. */
    private static void paving(Graphics2D g) {
	shape(g, new Rectangle2D.Double(3, 18, 26, 10), SOIL);
	Color st = new Color(150, 152, 158), dk = new Color(96, 98, 104);
	for(int i = 0; i < 3; i++) {
	    Rectangle2D r = new Rectangle2D.Double(4 + (i * 8.5), 19, 7.5, 8);
	    shape(g, r, st);
	    g.setColor(dk);
	    g.draw(r);
	}
	Rectangle2D up = new Rectangle2D.Double(12, 4, 9, 9);
	shape(g, up, st);
	g.setColor(dk);
	g.draw(up);
	line(g, GOLD, 1.8f, 16.5, 14, 16.5, 17);
    }

    /* A round tree on a trunk. */
    private static void trees(Graphics2D g) {
	shape(g, new Rectangle2D.Double(14, 18, 4, 10), WOOD);
	shape(g, new Ellipse2D.Double(6, 3, 20, 18), GREEN);
	g.setColor(WOODDK);
	g.draw(new Line2D.Double(9, 28, 23, 28));
    }

    /* A measured box: a log's outline with a size arrow along it. */
    private static void footprint(Graphics2D g) {
	Rectangle2D box = new Rectangle2D.Double(5, 9, 22, 9);
	shape(g, box, WOOD);
	g.setColor(GOLD);
	g.setStroke(new BasicStroke(1.6f));
	g.draw(box);
	line(g, BLUE, 2.0f, 5, 25, 27, 25);
	line(g, BLUE, 2.0f, 5, 22, 5, 28);
	line(g, BLUE, 2.0f, 27, 22, 27, 28);
    }

    static final Color WPPINK = new Color(255, 105, 180), WPRIM = new Color(150, 40, 100);

    /* Route waypoint on the map: a pink disc with a running figure. */
    private static void wpwalk(Graphics2D g) {
	g.setColor(WPRIM);
	g.fill(new Ellipse2D.Double(1, 1, 30, 30));
	g.setColor(WPPINK);
	g.fill(new Ellipse2D.Double(3, 3, 26, 26));
	/* Head, body, arms and legs as one figure: the outline drawn first, then the white over it. */
	double[][] limbs = {
	    {19, 12, 15, 19}, {18, 13, 13, 14}, {13, 14, 10, 18}, {18, 13, 22, 16}, {22, 16, 25, 13},
	    {15, 19, 20, 21}, {20, 21, 20, 27}, {15, 19, 12, 23}, {12, 23, 7, 23},
	};
	for(int pass = 0; pass < 2; pass++) {
	    g.setColor((pass == 0) ? OUTLINE : Color.WHITE);
	    float w = (pass == 0) ? 4.6f : 2.6f;
	    g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	    for(double[] l : limbs)
		g.draw(new Line2D.Double(l[0], l[1], l[2], l[3]));
	    double r = (pass == 0) ? 3.8 : 2.8;
	    g.fill(new Ellipse2D.Double(21 - r, 8 - r, 2 * r, 2 * r));
	}
    }

    /* Door waypoint (doors, stairs, ladders, mine holes): a red-rimmed disc with a door. */
    private static void wpdoor(Graphics2D g) {
	g.setColor(RED);
	g.fill(new Ellipse2D.Double(1, 1, 30, 30));
	g.setColor(WPPINK);
	g.fill(new Ellipse2D.Double(4, 4, 24, 24));
	Path2D d = new Path2D.Double();
	d.moveTo(10, 25);
	d.lineTo(10, 12);
	d.quadTo(10, 7, 16, 7);
	d.quadTo(22, 7, 22, 12);
	d.lineTo(22, 25);
	d.closePath();
	shape(g, d, WOOD);
	line(g, WOODDK, 1.2f, 16, 9, 16, 24);
	g.setColor(GOLD);
	g.fill(new Ellipse2D.Double(18, 16, 2.6, 2.6));
    }

    /* Three planks, stacked a little apart. */
    private static void planks(Graphics2D g) {
	for(int i = 0; i < 3; i++) {
	    Rectangle2D p = new Rectangle2D.Double(4 + i * 2, 8 + i * 6, 22, 5);
	    shape(g, p, WOOD);
	    g.setColor(WOODDK);
	    g.draw(new Line2D.Double(8 + i * 2, 10.5 + i * 6, 22 + i * 2, 10.5 + i * 6));
	}
    }

    /* Three stacked wooden blocks. */
    private static void blocks(Graphics2D g) {
	double[][] b = {{5, 18, 11, 8}, {17, 18, 11, 8}, {11, 9, 11, 8}};
	for(double[] r : b) {
	    Rectangle2D p = new Rectangle2D.Double(r[0], r[1], r[2], r[3]);
	    shape(g, p, WOOD);
	    g.setColor(WOODDK);
	    g.draw(new Line2D.Double(r[0] + 2, r[1] + 4, r[0] + r[2] - 2, r[1] + 4));
	}
    }

    /* A bundle of branches: three sticks with a twig each. */
    private static void branches(Graphics2D g) {
	double[][] b = {{5, 25, 25, 9, 14, 20, 12, 13}, {4, 19, 27, 16, 16, 18, 20, 23}, {7, 13, 24, 22, 13, 16, 11, 21}};
	Stroke st = g.getStroke();
	for(double[] r : b) {
	    g.setStroke(new BasicStroke(4.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	    g.setColor(WOODDK);
	    g.draw(new Line2D.Double(r[0], r[1], r[2], r[3]));
	    g.draw(new Line2D.Double(r[4], r[5], r[6], r[7]));
	    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	    g.setColor(WOOD);
	    g.draw(new Line2D.Double(r[0], r[1], r[2], r[3]));
	    g.draw(new Line2D.Double(r[4], r[5], r[6], r[7]));
	}
	g.setStroke(st);
    }

    /* A market stall: a striped awning over a counter. */
    private static void stall(Graphics2D g) {
	Rectangle2D counter = new Rectangle2D.Double(6, 18, 20, 9);
	shape(g, counter, WOOD);
	for(int i = 0; i < 4; i++) {
	    Rectangle2D st = new Rectangle2D.Double(4 + i * 6, 7, 6, 7);
	    shape(g, st, (i % 2 == 0) ? RED : WHEAT);
	}
	g.setColor(WOODDK);
	g.draw(new Line2D.Double(7, 14, 7, 18));
	g.draw(new Line2D.Double(25, 14, 25, 18));
    }

    /* A mushroom with a red warning mark beside it. */
    private static void forage(Graphics2D g) {
	shape(g, new Rectangle2D.Double(10, 16, 6, 12), new Color(222, 210, 168));
	Arc2D cap = new Arc2D.Double(3, 6, 20, 18, 0, 180, Arc2D.CHORD);
	shape(g, cap, WOOD);
	g.setColor(WOODDK);
	g.draw(cap);
	shape(g, poly(26, 4, 31, 14, 21, 14), RED);
	line(g, WHEAT, 1.6f, 26, 7, 26, 11);
    }

    /* A log house: a thatched roof over a wall of logs. */
    private static void house(Graphics2D g) {
	for(int i = 0; i < 3; i++) {
	    Rectangle2D p = new Rectangle2D.Double(7, 16 + i * 4, 18, 4);
	    shape(g, p, WOOD);
	}
	g.setColor(WOODDK);
	g.draw(new Line2D.Double(16, 20, 16, 28));
	Path2D r = new Path2D.Double();
	r.moveTo(4, 17);
	r.lineTo(16, 5);
	r.lineTo(28, 17);
	r.closePath();
	shape(g, r, WHEAT);
    }

    /* A wooden crate. */
    private static void crate(Graphics2D g) {
	Rectangle2D box = new Rectangle2D.Double(5, 9, 22, 18);
	shape(g, box, WOOD);
	g.setColor(WOODDK);
	g.draw(new Line2D.Double(5, 15, 27, 15));
	g.draw(new Line2D.Double(5, 21, 27, 21));
	g.draw(new Line2D.Double(5, 9, 27, 27));
	g.setColor(OUTLINE);
	g.draw(box);
    }

    /* A crate with an arrow: dir 0 = into it (deposit), 1 = out of it (fetch). */
    private static void crate(Graphics2D g, int dir) {
	Rectangle2D box = new Rectangle2D.Double(5, 15, 22, 13);
	shape(g, box, WOOD);
	g.setColor(WOODDK);
	g.draw(new Line2D.Double(5, 21, 27, 21));
	g.setColor(OUTLINE);
	g.draw(box);
	Path2D arrow = (dir == 0) ? poly(12, 2, 20, 2, 20, 9, 24, 9, 16, 17, 8, 9, 12, 9)
	                          : poly(16, 1, 24, 9, 20, 9, 20, 16, 12, 16, 12, 9, 8, 9);
	shape(g, arrow, (dir == 0) ? GREEN : BLUE);
    }

    /* A chest with a lid and a lock. */
    private static void chest(Graphics2D g) {
	shape(g, new Rectangle2D.Double(4, 14, 24, 14), WOOD);
	Path2D lid = new Path2D.Double();
	lid.moveTo(4, 14);
	lid.lineTo(4, 10);
	lid.quadTo(16, 2, 28, 10);
	lid.lineTo(28, 14);
	lid.closePath();
	shape(g, lid, WOODDK);
	shape(g, new Rectangle2D.Double(13.5, 12, 5, 6), GOLD);
    }

    /* Bars getting taller, the tallest starred: keep the best. */
    private static void sortq(Graphics2D g) {
	shape(g, new Rectangle2D.Double(4, 20, 6, 8), STEELDK);
	shape(g, new Rectangle2D.Double(13, 15, 6, 13), STEEL);
	shape(g, new Rectangle2D.Double(22, 10, 6, 18), GOLD);
	star(g, 25, 5.5, 4.5);
    }

    /* Five-pointed star centered at (cx, cy) with outer radius r. */
    private static void star(Graphics2D g, double cx, double cy, double r) {
	Path2D p = new Path2D.Double();
	for(int i = 0; i < 10; i++) {
	    double a = -Math.PI / 2 + i * Math.PI / 5;
	    double rr = ((i % 2) == 0) ? r : r * 0.45;
	    double x = cx + Math.cos(a) * rr, y = cy + Math.sin(a) * rr;
	    if(i == 0) p.moveTo(x, y); else p.lineTo(x, y);
	}
	p.closePath();
	shape(g, p, GOLD);
    }

    /* A sprout from a mound of soil. */
    private static void sprout(Graphics2D g) {
	Path2D mound = new Path2D.Double();
	mound.moveTo(3, 28);
	mound.quadTo(16, 16, 29, 28);
	mound.closePath();
	shape(g, mound, SOIL);
	line(g, GREEN, 2.2f, 16, 22, 16, 11);
	Path2D l1 = new Path2D.Double();
	l1.moveTo(16, 14); l1.quadTo(8, 13, 6, 6); l1.quadTo(14, 6, 16, 14);
	shape(g, l1, GREEN);
	Path2D l2 = new Path2D.Double();
	l2.moveTo(16, 12); l2.quadTo(22, 4, 28, 5); l2.quadTo(26, 13, 16, 12);
	shape(g, l2, GREEN);
    }

    /* A compass rose. */
    private static void compass(Graphics2D g) {
	shape(g, new Ellipse2D.Double(3, 3, 26, 26), STEEL);
	shape(g, poly(16, 5, 19.5, 16, 12.5, 16), RED);
	shape(g, poly(16, 27, 12.5, 16, 19.5, 16), WHITE);
	shape(g, new Ellipse2D.Double(14, 14, 4, 4), STEELDK);
    }

    /* A wrench. */
    private static void wrench(Graphics2D g) {
	Area w = new Area(new RoundRectangle2D.Double(13, 10, 6, 21, 4, 4));
	w.transform(AffineTransform.getRotateInstance(Math.toRadians(-45), 16, 16));
	Area head = new Area(new Ellipse2D.Double(3, 3, 13, 13));
	head.subtract(new Area(new Rectangle2D.Double(8, 1, 5, 9)));
	w.add(head);
	shape(g, w, STEEL);
    }

    /* Plowed furrows with a hand plow's blade. */
    private static void plow(Graphics2D g) {
	shape(g, poly(2, 30, 30, 30, 26, 20, 6, 20), SOIL);
	g.setColor(new Color(84, 60, 40));
	for(double x : new double[] {9, 16, 23})
	    g.draw(new Line2D.Double(x, 21, x - 2 + (x - 16) * 0.3, 29));
	line(g, WOOD, 2.4f, 24, 3, 14, 17);
	shape(g, poly(10, 14, 17, 17, 13, 22, 7, 19), STEEL);
    }

    /* Three ears of wheat. */
    private static void wheat(Graphics2D g) {
	for(int i = -1; i <= 1; i++) {
	    double bx = 16 + i * 6, tx = 16 + i * 9;
	    line(g, WHEAT, 1.6f, bx, 29, tx, 12);
	    for(int k = 0; k < 3; k++) {
		double y = 5 + k * 4.5, x = tx - (tx - bx) * (k * 4.5 / 17.0);
		shape(g, new Ellipse2D.Double(x - 2.2, y, 4.4, 5), WHEAT);
	    }
	}
    }

    /* Open shears, blades to the right, ring handles to the left. */
    private static void shears(Graphics2D g) {
	Color steel = new Color(176, 180, 188);
	line(g, steel, 2.0f, 23, 7, 31, 2);
	line(g, steel, 2.0f, 23, 7, 31, 11);
	g.setColor(RED);
	g.setStroke(new BasicStroke(1.8f));
	g.draw(new Ellipse2D.Double(17, 1, 5, 5));
	g.draw(new Ellipse2D.Double(17, 8, 5, 5));
    }

    /* A sheep side on: a woolly body of puffs, a dark head and legs. */
    private static void sheep(Graphics2D g) {
	Color wool = new Color(232, 230, 222), woolsh = new Color(186, 184, 176), dark = new Color(58, 54, 52);
	line(g, dark, 2.2f, 9, 22, 9, 29);
	line(g, dark, 2.2f, 21, 22, 21, 29);
	double[][] puffs = {{4, 14, 9, 9}, {9, 11, 10, 10}, {15, 11, 10, 10}, {19, 14, 8, 9}, {7, 17, 18, 8}};
	for(double[] p : puffs)
	    shape(g, new Ellipse2D.Double(p[0], p[1], p[2], p[3]), wool);
	g.setColor(woolsh);
	g.draw(new Ellipse2D.Double(4, 11, 23, 14));
	shape(g, new Ellipse2D.Double(1, 10, 7, 8), dark);
    }

    /* A goat side on: a lean brown body, horns curving back and a beard. */
    private static void goat(Graphics2D g) {
	Color coat = new Color(158, 124, 86), coatdk = new Color(98, 74, 52), horn = new Color(206, 198, 176);
	line(g, coatdk, 2.0f, 11, 20, 11, 29);
	line(g, coatdk, 2.0f, 23, 20, 23, 29);
	shape(g, new Ellipse2D.Double(7, 12, 21, 10), coat);
	line(g, coatdk, 1.8f, 27, 14, 29, 10);
	shape(g, poly(7, 16, 12, 14, 9, 7, 5, 8), coat);
	shape(g, new Ellipse2D.Double(1, 6, 9, 5.5), coatdk);
	g.setColor(horn);
	g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.draw(new java.awt.geom.QuadCurve2D.Double(6, 7, 8, 1, 13, 4));
	line(g, coatdk, 1.6f, 2, 11, 2, 15);
    }

    /* A cow side on: a white body with dark patches, short horns and an udder. */
    private static void cow(Graphics2D g) {
	Color white = new Color(236, 232, 224), patch = new Color(52, 46, 44), horn = new Color(214, 206, 186);
	line(g, patch, 2.4f, 10, 21, 10, 29);
	line(g, patch, 2.4f, 23, 21, 23, 29);
	shape(g, new RoundRectangle2D.Double(6, 11, 22, 12, 6, 6), white);
	shape(g, new Ellipse2D.Double(13, 12, 7, 6), patch);
	shape(g, new Ellipse2D.Double(21, 15, 5, 5), patch);
	shape(g, new Ellipse2D.Double(16, 21, 5, 3.5), new Color(232, 168, 168));
	line(g, white, 1.8f, 27, 13, 30, 19);
	shape(g, new RoundRectangle2D.Double(1, 8, 8, 9, 4, 4), white);
	shape(g, new Ellipse2D.Double(1, 13, 5, 4), new Color(222, 180, 170));
	line(g, horn, 1.6f, 3, 8, 2, 5);
	line(g, horn, 1.6f, 7, 8, 8, 5);
    }

    /* A pig side on: a round pink body, a snout, an ear and a curly tail. */
    private static void pig(Graphics2D g) {
	Color pink = new Color(236, 170, 170), pinkdk = new Color(196, 120, 124);
	line(g, pinkdk, 2.4f, 11, 21, 11, 28);
	line(g, pinkdk, 2.4f, 22, 21, 22, 28);
	shape(g, new Ellipse2D.Double(6, 11, 22, 13), pink);
	shape(g, new Ellipse2D.Double(1, 12, 9, 9), pink);
	shape(g, new Ellipse2D.Double(0, 15, 4, 4), pinkdk);
	shape(g, poly(5, 12, 8, 8, 9, 13), pinkdk);
	g.setColor(pinkdk);
	g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.draw(new Arc2D.Double(26, 11, 5, 5, 200, 300, Arc2D.OPEN));
    }

    /* A horse side on: a brown body on long legs, an arched neck, a dark mane and tail. */
    private static void horse(Graphics2D g) {
	Color coat = new Color(150, 96, 56), dark = new Color(60, 40, 28);
	line(g, coat, 2.2f, 11, 19, 11, 30);
	line(g, coat, 2.2f, 24, 19, 24, 30);
	shape(g, new Ellipse2D.Double(8, 12, 20, 9), coat);
	shape(g, poly(9, 15, 14, 13, 8, 4, 4, 6), coat);
	shape(g, new RoundRectangle2D.Double(0, 3, 9, 5, 3, 3), coat);
	line(g, dark, 2.0f, 8, 4, 13, 12);
	line(g, dark, 2.2f, 28, 14, 30, 22);
    }

    /* A wooden trough with swill in it, and a seed falling in. */
    private static void swill(Graphics2D g) {
	shape(g, poly(3, 14, 29, 14, 25, 27, 7, 27), WOOD);
	shape(g, new Ellipse2D.Double(6, 13, 20, 4), new Color(150, 120, 60));
	line(g, WOODDK, 1.4f, 6, 21, 26, 21);
	shape(g, new Ellipse2D.Double(14, 3, 4.5, 6), WHEAT);
	shape(g, new Ellipse2D.Double(21, 6, 3.5, 4.5), GREEN);
    }

    /* A flag on a pole with a dotted path. */
    private static void flag(Graphics2D g) {
	g.setColor(STEELDK);
	for(double[] d : new double[][] {{4, 27}, {8, 24}, {12, 26}})
	    g.fill(new Ellipse2D.Double(d[0] - 1.3, d[1] - 1.3, 2.6, 2.6));
	line(g, STEEL, 2f, 18, 4, 18, 28);
	shape(g, poly(19, 4, 29, 8, 19, 13), RED);
    }

    /* A list with numbered steps. */
    private static void scenario(Graphics2D g) {
	shape(g, new RoundRectangle2D.Double(5, 3, 22, 26, 3, 3), new Color(222, 210, 168));
	for(int i = 0; i < 3; i++) {
	    double y = 9 + i * 7;
	    shape(g, new Ellipse2D.Double(8, y - 2, 4, 4), BLUE);
	    g.setColor(new Color(90, 80, 60));
	    g.draw(new Line2D.Double(14, y, 23, y));
	}
    }

    /* A gauge with a needle. */
    private static void gauge(Graphics2D g) {
	Arc2D dial = new Arc2D.Double(3, 6, 26, 26, 0, 180, Arc2D.CHORD);
	shape(g, dial, STEEL);
	g.setColor(GREEN);
	g.setStroke(new BasicStroke(2.5f));
	g.draw(new Arc2D.Double(6, 9, 20, 20, 120, 60, Arc2D.OPEN));
	g.setColor(RED);
	g.draw(new Arc2D.Double(6, 9, 20, 20, 0, 50, Arc2D.OPEN));
	g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	line(g, WHITE, 1.8f, 16, 19, 23, 11);
	shape(g, new Ellipse2D.Double(14, 17, 4, 4), STEELDK);
    }

    /* A clipboard with a tick: the game check. */
    private static void checklist(Graphics2D g) {
	shape(g, new RoundRectangle2D.Double(6, 5, 20, 24, 3, 3), WOOD);
	shape(g, new Rectangle2D.Double(9, 9, 14, 17), new Color(232, 228, 214));
	shape(g, new RoundRectangle2D.Double(12, 3, 8, 5, 2, 2), STEEL);
	g.setColor(new Color(150, 146, 136));
	for(int i = 0; i < 3; i++)
	    g.fill(new Rectangle2D.Double(11, 12 + (i * 4), 6, 1.5));
	g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	g.setColor(GREEN);
	g.draw(new Path2D.Double() {{moveTo(14, 21); lineTo(18, 25); lineTo(28, 13);}});
    }

    /* Two overlapping marked areas. */
    private static void areas(Graphics2D g) {
	shape(g, new Rectangle2D.Double(4, 4, 16, 14), new Color(78, 146, 222, 200));
	shape(g, new Rectangle2D.Double(12, 13, 16, 14), new Color(96, 168, 76, 220));
    }

    /* A scroll: the bot log. */
    private static void scroll(Graphics2D g) {
	shape(g, new Rectangle2D.Double(7, 5, 18, 22), new Color(222, 210, 168));
	shape(g, new RoundRectangle2D.Double(5, 3, 22, 5, 4, 4), WOOD);
	shape(g, new RoundRectangle2D.Double(5, 25, 22, 5, 4, 4), WOOD);
	g.setColor(new Color(90, 80, 60));
	for(int i = 0; i < 3; i++)
	    g.draw(new Line2D.Double(10, 12 + i * 4.5, 22, 12 + i * 4.5));
    }

    /* A closed book with a spoon on its cover: the cookbook. */
    private static void book(Graphics2D g) {
	shape(g, new Rectangle2D.Double(7, 4, 19, 24), RED.darker());
	shape(g, new Rectangle2D.Double(7, 4, 4, 24), new Color(120, 34, 30));
	shape(g, new Rectangle2D.Double(24, 6, 3, 21), new Color(232, 226, 206));
	shape(g, new Ellipse2D.Double(15, 8, 6, 7), new Color(214, 220, 228));
	line(g, new Color(214, 220, 228), 2f, 18, 14, 18, 24);
    }

    /* A cog: a bot is running. */
    private static void gear(Graphics2D g) {
	Area cog = new Area(new Ellipse2D.Double(7, 7, 18, 18));
	for(int i = 0; i < 8; i++) {
	    Area t = new Area(new Rectangle2D.Double(14, 2, 4, 7));
	    t.transform(AffineTransform.getRotateInstance(i * Math.PI / 4, 16, 16));
	    cog.add(t);
	}
	cog.subtract(new Area(new Ellipse2D.Double(12, 12, 8, 8)));
	shape(g, cog, GOLD);
    }

    /* A stop sign: red octagon with a white bar. */
    private static void stop(Graphics2D g) {
	Path2D o = new Path2D.Double();
	for(int i = 0; i < 8; i++) {
	    double a = Math.PI / 8 + i * Math.PI / 4;
	    double x = 16 + Math.cos(a) * 13, y = 16 + Math.sin(a) * 13;
	    if(i == 0) o.moveTo(x, y); else o.lineTo(x, y);
	}
	o.closePath();
	shape(g, o, RED);
	shape(g, new Rectangle2D.Double(9, 14, 14, 4), WHITE);
    }
}
