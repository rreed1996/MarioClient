package haven.sched;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.*;
import javax.swing.plaf.basic.*;
import javax.swing.plaf.metal.*;
import javax.swing.table.*;

/**
 * The Scheduler in the client's steel look (owner: black and steel-grey,
 * machined, straight lines, bevels, rivets; no gold or swirls): the same
 * palette as haven.Theme (copied, so the Scheduler doesn't load the game's
 * UI classes), on Swing's Metal look with steel buttons, tabs, table
 * headers and check boxes drawn here, and riveted frames around panels.
 */
public class SteelLaf {
    public static final Color BODY = new Color(16, 17, 19), BODY2 = new Color(24, 26, 29), FIELD = new Color(10, 11, 13);
    public static final Color EDGEOUT = new Color(0, 0, 0), EDGE = new Color(104, 110, 118), EDGEHI = new Color(176, 182, 190), EDGELO = new Color(54, 58, 63);
    public static final Color TEXT = new Color(222, 226, 232), TEXTDIM = new Color(140, 146, 154), ACCENT = new Color(214, 220, 228);
    public static final Color CTRL = new Color(58, 62, 68), CTRLLO = new Color(30, 32, 36), CTRLHI = new Color(80, 85, 92), CTRLDN = new Color(24, 26, 29);
    public static final Color TAB = new Color(62, 66, 72), TABLO = new Color(34, 36, 40), TABHI = new Color(82, 87, 94);
    public static final Color RIVET = new Color(128, 134, 142), RIVETHI = new Color(210, 215, 222);
    public static final Color SELECT = new Color(70, 80, 94), GRID = new Color(40, 43, 48);
    public static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 12), BOLD = FONT.deriveFont(Font.BOLD);

    static class Steel extends DefaultMetalTheme {
	public String getName() {return("MarioClient steel");}
	protected ColorUIResource getPrimary1() {return(new ColorUIResource(EDGE));}
	protected ColorUIResource getPrimary2() {return(new ColorUIResource(SELECT));}
	protected ColorUIResource getPrimary3() {return(new ColorUIResource(CTRLHI));}
	protected ColorUIResource getSecondary1() {return(new ColorUIResource(EDGELO));}
	protected ColorUIResource getSecondary2() {return(new ColorUIResource(CTRL));}
	protected ColorUIResource getSecondary3() {return(new ColorUIResource(BODY));}
	protected ColorUIResource getBlack() {return(new ColorUIResource(TEXT));}
	protected ColorUIResource getWhite() {return(new ColorUIResource(FIELD));}
	public ColorUIResource getControlTextColor() {return(new ColorUIResource(TEXT));}
	public ColorUIResource getSystemTextColor() {return(new ColorUIResource(TEXT));}
	public ColorUIResource getUserTextColor() {return(new ColorUIResource(TEXT));}
	public ColorUIResource getMenuForeground() {return(new ColorUIResource(TEXT));}
	public ColorUIResource getInactiveControlTextColor() {return(new ColorUIResource(TEXTDIM));}
	public FontUIResource getControlTextFont() {return(new FontUIResource(BOLD));}
	public FontUIResource getSystemTextFont() {return(new FontUIResource(FONT));}
	public FontUIResource getUserTextFont() {return(new FontUIResource(FONT));}
	public FontUIResource getMenuTextFont() {return(new FontUIResource(FONT));}
	public FontUIResource getWindowTitleFont() {return(new FontUIResource(BOLD));}
	public FontUIResource getSubTextFont() {return(new FontUIResource(FONT.deriveFont(11f)));}
    }

    public static void install() {
	try {
	    MetalLookAndFeel.setCurrentTheme(new Steel());
	    UIManager.setLookAndFeel(new MetalLookAndFeel());
	} catch(Exception e) {
	    return;
	}
	UIDefaults d = UIManager.getDefaults();
	Object body = new ColorUIResource(BODY), body2 = new ColorUIResource(BODY2), field = new ColorUIResource(FIELD), text = new ColorUIResource(TEXT);
	for(String k : new String[] {"Panel", "OptionPane", "TabbedPane", "ScrollPane", "Viewport", "CheckBox", "RadioButton", "Label", "Spinner", "SplitPane", "ToolBar"}) {
	    d.put(k + ".background", body);
	    d.put(k + ".foreground", text);
	}
	d.put("OptionPane.messageForeground", text);
	d.put("Viewport.background", body2);
	for(String k : new String[] {"TextField", "PasswordField", "TextArea", "FormattedTextField", "List", "Table", "ComboBox", "EditorPane"}) {
	    d.put(k + ".background", field);
	    d.put(k + ".foreground", text);
	    d.put(k + ".caretForeground", new ColorUIResource(ACCENT));
	    d.put(k + ".selectionBackground", new ColorUIResource(SELECT));
	    d.put(k + ".selectionForeground", new ColorUIResource(Color.WHITE));
	    d.put(k + ".inactiveForeground", new ColorUIResource(TEXTDIM));
	}
	d.put("Table.gridColor", new ColorUIResource(GRID));
	d.put("Table.focusCellHighlightBorder", new BorderUIResource(BorderFactory.createLineBorder(EDGE)));
	d.put("ComboBox.buttonBackground", new ColorUIResource(CTRL));
	d.put("ComboBox.selectionBackground", new ColorUIResource(SELECT));
	d.put("ComboBox.disabledBackground", body2);
	d.put("TextField.inactiveBackground", body2);
	d.put("ToolTip.background", new ColorUIResource(BODY2));
	d.put("ToolTip.foreground", text);
	d.put("ToolTip.border", new BorderUIResource(BorderFactory.createLineBorder(EDGE)));
	d.put("ScrollBar.background", body);
	d.put("ScrollBar.track", body);
	d.put("ScrollBar.thumb", new ColorUIResource(CTRL));
	d.put("ScrollBar.thumbHighlight", new ColorUIResource(EDGEHI));
	d.put("ScrollBar.thumbShadow", new ColorUIResource(EDGELO));
	d.put("ScrollBar.thumbDarkShadow", new ColorUIResource(EDGEOUT));
	d.put("TitledBorder.titleColor", text);
	d.put("Separator.foreground", new ColorUIResource(EDGE));
	Border inset = new BorderUIResource(new CompoundBorder(new Bevel(true), BorderFactory.createEmptyBorder(2, 4, 2, 4)));
	for(String k : new String[] {"TextField.border", "PasswordField.border", "FormattedTextField.border", "Spinner.border", "ComboBox.border"})
	    d.put(k, inset);
	d.put("ScrollPane.border", new BorderUIResource(new Bevel(true)));
	d.put("Table.scrollPaneBorder", new BorderUIResource(new Bevel(true)));
	d.put("ButtonUI", SteelButtonUI.class.getName());
	d.put("ToggleButtonUI", SteelButtonUI.class.getName());
	d.put("TabbedPaneUI", SteelTabsUI.class.getName());
	d.put("ComboBoxUI", SteelComboUI.class.getName());
	d.put("ComboBox.background", field);
	d.put("ComboBox.foreground", text);
	d.put("CheckBox.icon", new CheckIcon());
	d.put("TableHeader.cellBorder", new BorderUIResource(BorderFactory.createEmptyBorder()));
	d.put("Button.font", new FontUIResource(BOLD));
	d.put("Button.foreground", text);
	d.put("Label.font", new FontUIResource(FONT));
    }

    /* ---------------------------------------------------------------- */
    /* Drawing helpers                                                  */
    /* ---------------------------------------------------------------- */

    /** A brushed-steel plate (buttons, tabs, headers): gradient, faint brush lines, bevel. */
    static void plate(Graphics2D g, int x, int y, int w, int h, Color top, Color bot) {
	g.setPaint(new GradientPaint(x, y, top, x, y + h, bot));
	g.fillRect(x, y, w, h);
	g.setColor(new Color(255, 255, 255, 10));
	for(int yy = y + 3; yy < y + h - 2; yy += 2)
	    g.drawLine(x + 2, yy, x + w - 3, yy);
	g.setColor(EDGEOUT);
	g.drawRect(x, y, w - 1, h - 1);
	g.setColor(EDGE);
	g.drawRect(x + 1, y + 1, w - 3, h - 3);
	g.setColor(EDGEHI);
	g.drawLine(x + 2, y + 1, x + w - 3, y + 1);
	g.setColor(EDGELO);
	g.drawLine(x + 2, y + h - 2, x + w - 3, y + h - 2);
    }

    /** A small domed rivet centered at (x, y). */
    static void rivet(Graphics2D g, int x, int y) {
	Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
	g.setColor(EDGEOUT);
	g.fill(new Ellipse2D.Double(x - 3, y - 3, 6, 6));
	g.setColor(RIVET);
	g.fill(new Ellipse2D.Double(x - 2.5, y - 2.5, 5, 5));
	g.setColor(RIVETHI);
	g.fill(new Ellipse2D.Double(x - 1.8, y - 1.8, 2, 2));
	g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    /** A beveled steel edge: sunken (fields, lists) or raised. */
    public static class Bevel extends AbstractBorder implements UIResource {
	final boolean sunk;
	public Bevel(boolean sunk) {this.sunk = sunk;}
	public Insets getBorderInsets(Component c) {return(new Insets(2, 2, 2, 2));}
	public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
	    g.setColor(EDGEOUT);
	    g.drawRect(x, y, w - 1, h - 1);
	    g.setColor(sunk ? EDGELO : EDGEHI);
	    g.drawLine(x + 1, y + 1, x + w - 2, y + 1);
	    g.drawLine(x + 1, y + 1, x + 1, y + h - 2);
	    g.setColor(sunk ? EDGE : EDGELO);
	    g.drawLine(x + 1, y + h - 2, x + w - 2, y + h - 2);
	    g.drawLine(x + w - 2, y + 1, x + w - 2, y + h - 2);
	}
    }

    /** The machined frame of the client's windows: black line, steel band with bevel, rivets in the corners. */
    public static class Riveted extends AbstractBorder {
	final int pad;
	public Riveted(int pad) {this.pad = pad;}
	public Insets getBorderInsets(Component c) {return(new Insets(4 + pad, 4 + pad, 4 + pad, 4 + pad));}
	public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
	    Graphics2D g = (Graphics2D)g0.create();
	    g.setColor(EDGEOUT);
	    g.drawRect(x, y, w - 1, h - 1);
	    g.setColor(EDGE);
	    g.drawRect(x + 1, y + 1, w - 3, h - 3);
	    g.drawRect(x + 2, y + 2, w - 5, h - 5);
	    g.setColor(EDGEHI);
	    g.drawLine(x + 1, y + 1, x + w - 2, y + 1);
	    g.drawLine(x + 1, y + 1, x + 1, y + h - 2);
	    g.setColor(EDGELO);
	    g.drawLine(x + 1, y + h - 2, x + w - 2, y + h - 2);
	    g.drawLine(x + w - 2, y + 1, x + w - 2, y + h - 2);
	    g.setColor(EDGEOUT);
	    g.drawRect(x + 3, y + 3, w - 7, h - 7);
	    if((w > 60) && (h > 60)) {
		int o = 9;
		rivet(g, x + o, y + o);
		rivet(g, x + w - o - 1, y + o);
		rivet(g, x + o, y + h - o - 1);
		rivet(g, x + w - o - 1, y + h - o - 1);
	    }
	    g.dispose();
	}
    }

    /** A riveted panel around content, with room inside so the rivets stay clear of it. */
    public static JComponent framed(JComponent c) {
	c.setBorder(new CompoundBorder(new Riveted(0), BorderFactory.createEmptyBorder(10, 14, 10, 14)));
	return(c);
    }

    /* ---------------------------------------------------------------- */
    /* Parts                                                            */
    /* ---------------------------------------------------------------- */

    public static class SteelButtonUI extends BasicButtonUI {
	public static ComponentUI createUI(JComponent c) {return(new SteelButtonUI());}
	public void installDefaults(AbstractButton b) {
	    super.installDefaults(b);
	    b.setOpaque(false);
	    b.setRolloverEnabled(true);
	    b.setForeground(TEXT);
	    b.setFont(BOLD);
	    b.setBorder(BorderFactory.createEmptyBorder(5, 14, 5, 14));
	}
	public void paint(Graphics g0, JComponent c) {
	    AbstractButton b = (AbstractButton)c;
	    ButtonModel m = b.getModel();
	    Graphics2D g = (Graphics2D)g0;
	    if(m.isPressed() || m.isSelected())
		plate(g, 0, 0, c.getWidth(), c.getHeight(), CTRLDN, CTRLLO);
	    else if(m.isRollover())
		plate(g, 0, 0, c.getWidth(), c.getHeight(), CTRLHI, CTRL);
	    else
		plate(g, 0, 0, c.getWidth(), c.getHeight(), CTRL, CTRLLO);
	    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	    b.setForeground(b.isEnabled() ? TEXT : TEXTDIM);
	    super.paint(g, c);
	}
	protected void paintButtonPressed(Graphics g, AbstractButton b) {}
	protected void paintFocus(Graphics g, AbstractButton b, Rectangle vr, Rectangle tr, Rectangle ir) {}
    }

    public static class SteelTabsUI extends BasicTabbedPaneUI {
	public static ComponentUI createUI(JComponent c) {return(new SteelTabsUI());}
	protected void installDefaults() {
	    super.installDefaults();
	    tabInsets = new Insets(6, 16, 6, 16);
	    selectedTabPadInsets = new Insets(0, 0, 0, 0);
	    contentBorderInsets = new Insets(3, 3, 3, 3);
	    tabAreaInsets = new Insets(6, 6, 0, 6);
	    tabPane.setForeground(TEXT);
	    tabPane.setFont(BOLD);
	}
	protected void paintTabBackground(Graphics g, int place, int i, int x, int y, int w, int h, boolean sel) {
	    if(sel)
		plate((Graphics2D)g, x, y, w, h + 2, TABHI, TAB);
	    else
		plate((Graphics2D)g, x, y + 2, w, h - 2, TAB, TABLO);
	}
	protected void paintTabBorder(Graphics g, int place, int i, int x, int y, int w, int h, boolean sel) {}
	protected void paintFocusIndicator(Graphics g, int place, Rectangle[] r, int i, Rectangle ir, Rectangle tr, boolean sel) {}
	protected void paintText(Graphics g, int place, Font f, FontMetrics fm, int i, String title, Rectangle tr, boolean sel) {
	    ((Graphics2D)g).setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	    g.setFont(f);
	    g.setColor(sel ? TEXT : TEXTDIM);
	    g.drawString(title, tr.x, tr.y + fm.getAscent());
	}
	protected void paintContentBorder(Graphics g, int place, int sel) {
	    Rectangle r = new Rectangle(0, calculateTabAreaHeight(place, runCount, maxTabHeight), tabPane.getWidth(), 0);
	    r.height = tabPane.getHeight() - r.y;
	    g.setColor(EDGEOUT);
	    g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
	    g.setColor(EDGE);
	    g.drawRect(r.x + 1, r.y + 1, r.width - 3, r.height - 3);
	    g.setColor(EDGELO);
	    g.drawRect(r.x + 2, r.y + 2, r.width - 5, r.height - 5);
	}
    }

    /** Drop-down boxes: a sunken field with a small steel button and arrow. */
    public static class SteelComboUI extends BasicComboBoxUI {
	public static ComponentUI createUI(JComponent c) {return(new SteelComboUI());}
	protected void installDefaults() {
	    super.installDefaults();
	    comboBox.setBorder(new Bevel(true));
	    comboBox.setBackground(FIELD);
	    comboBox.setForeground(TEXT);
	    comboBox.setFont(FONT);
	}
	protected JButton createArrowButton() {
	    JButton b = new JButton() {
		    protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D)g0;
			plate(g, 0, 0, getWidth(), getHeight(), getModel().isRollover() ? CTRLHI : CTRL, CTRLLO);
			int cx = getWidth() / 2, cy = getHeight() / 2;
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(ACCENT);
			g.fillPolygon(new int[] {cx - 4, cx + 4, cx}, new int[] {cy - 2, cy - 2, cy + 3}, 3);
		    }
		};
	    b.setUI(new BasicButtonUI());
	    b.setBorder(BorderFactory.createEmptyBorder());
	    b.setRolloverEnabled(true);
	    b.setFocusable(false);
	    b.setPreferredSize(new Dimension(18, 18));
	    return(b);
	}
	public void paintCurrentValueBackground(Graphics g, Rectangle r, boolean focus) {
	    g.setColor(FIELD);
	    g.fillRect(r.x, r.y, r.width, r.height);
	}
	protected ListCellRenderer<Object> createRenderer() {
	    return(new BasicComboBoxRenderer.UIResource() {
		    public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foc) {
			super.getListCellRendererComponent(l, v, i, sel, foc);
			setBackground(sel ? SELECT : FIELD);
			setForeground(TEXT);
			setBorder(BorderFactory.createEmptyBorder(2, 5, 2, 5));
			return(this);
		    }
		});
	}
    }

    /** A steel check box: sunken square, a light check when ticked. */
    public static class CheckIcon implements Icon, UIResource {
	public int getIconWidth() {return(16);}
	public int getIconHeight() {return(16);}
	public void paintIcon(Component c, Graphics g0, int x, int y) {
	    Graphics2D g = (Graphics2D)g0.create();
	    ButtonModel m = ((AbstractButton)c).getModel();
	    g.setColor(FIELD);
	    g.fillRect(x + 1, y + 1, 14, 14);
	    new Bevel(true).paintBorder(c, g, x, y, 16, 16);
	    if(m.isSelected()) {
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setColor(ACCENT);
		g.drawPolyline(new int[] {x + 4, x + 7, x + 12}, new int[] {y + 8, y + 11, y + 4}, 3);
	    }
	    g.dispose();
	}
    }

    /** Table headers as steel plates. */
    public static void header(JTable t) {
	t.getTableHeader().setDefaultRenderer(new DefaultTableCellRenderer() {
		{setOpaque(false);}
		public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foc, int r, int c) {
		    super.getTableCellRendererComponent(tb, v, false, false, r, c);
		    setForeground(TEXT);
		    setFont(BOLD);
		    setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
		    return(this);
		}
		protected void paintComponent(Graphics g) {
		    plate((Graphics2D)g, 0, 0, getWidth(), getHeight(), TAB, TABLO);
		    super.paintComponent(g);
		}
	    });
	t.setRowHeight(22);
	t.setShowVerticalLines(false);
	t.setIntercellSpacing(new Dimension(0, 1));
	t.setFillsViewportHeight(true);
    }
}
