package marketlab.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.List;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.JComponent;
import javax.swing.ToolTipManager;

/** Horizontal bars drawn with AWT, each with its name on the left and its value at the end. */
final class BarChart extends JComponent {
    private static final long serialVersionUID = 1L;

    /** The mark is a value to compare the bar with, or null for none. The details are shown for the bar under the mouse. */
    record Bar(String name, long value, Long mark, String text, String details) {
    }

    static final int MAX_BARS = 8;

    private static final Color BAR = new Color(0x257DE0);
    private static final Color TEXT = new Color(0x191919);
    private static final Color QUIET_TEXT = new Color(0x666666);
    private static final Color BASELINE = new Color(0xC2C2C2);
    private static final int THICKEST = 20;
    private static final int ROUNDING = 4;

    private String title = "";
    private String note = "";
    private transient List<Bar> bars = List.of();

    BarChart() {
        setOpaque(true);
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(600, 240));
        setMinimumSize(new Dimension(200, 180));
        ToolTipManager.sharedInstance().registerComponent(this);
    }

    /** Shows the first bars of the list. The note explains the marks or the missing bars. */
    void show(String newTitle, String newNote, List<Bar> list) {
        title = newTitle;
        note = newNote;
        bars = List.copyOf(list.subList(0, Math.min(MAX_BARS, list.size())));
        StringBuilder spoken = new StringBuilder(title);
        bars.forEach(bar -> spoken.append("; ").append(bar.name()).append(": ").append(bar.text()));
        getAccessibleContext().setAccessibleName(spoken.toString());
        repaint();
    }

    private int top() {
        return getFontMetrics(getFont()).getHeight() + 2 * Ui.GAP;
    }

    /** The height for one bar with the space around it. */
    private double band() {
        return Math.min(THICKEST * 1.7, (getHeight() - top() - Ui.GAP) / (double) Math.max(1, bars.size()));
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        int row = (int) Math.floor((e.getY() - top()) / band());
        // The space keeps the tooltip from reading the text as HTML.
        return row < 0 || row >= bars.size() ? null : " " + bars.get(row).name() + ": " + bars.get(row).details();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont());
        FontMetrics font = g.getFontMetrics();

        int padding = 2 * Ui.GAP;
        int heading = Ui.GAP + font.getAscent();
        g.setColor(TEXT);
        g.drawString(title, padding, heading);
        g.setColor(QUIET_TEXT);
        g.drawString(note, getWidth() - padding - font.stringWidth(note), heading);
        if (bars.isEmpty()) {
            g.drawString("Nothing to show.", padding, top() + font.getAscent());
            g.dispose();
            return;
        }

        int names = Math.min(getWidth() / 3, bars.stream().mapToInt(bar -> font.stringWidth(bar.name())).max().orElse(0));
        int values = bars.stream().mapToInt(bar -> font.stringWidth(bar.text())).max().orElse(0);
        int left = padding + names + Ui.GAP;
        int width = Math.max(1, getWidth() - left - values - Ui.GAP - padding);
        long largest = Math.max(1, bars.stream().mapToLong(bar -> bar.mark() == null ? bar.value() : Math.max(bar.value(), bar.mark())).max().orElse(1));
        double band = band();
        double thickness = Math.min(THICKEST, band * 0.65);
        for (int i = 0; i < bars.size(); i++) {
            Bar bar = bars.get(i);
            double y = top() + i * band + (band - thickness) / 2;
            double length = (double) bar.value() / largest * width;
            g.setColor(BAR);
            g.fill(bar(left, y, length, thickness));
            double end = length;
            if (bar.mark() != null) {
                double at = (double) bar.mark() / largest * width;
                g.setColor(QUIET_TEXT);
                g.fillRect((int) Math.round(left + at) - 1, (int) Math.round(y) - 2, 2, (int) Math.round(thickness) + 4);
                end = Math.max(end, at);
            }
            int baseline = (int) Math.round(y + (thickness - font.getHeight()) / 2) + font.getAscent();
            g.setColor(TEXT);
            g.drawString(bar.text(), (int) Math.round(left + end) + Ui.GAP, baseline);
            String name = shortened(bar.name(), font, names);
            g.drawString(name, left - Ui.GAP - font.stringWidth(name), baseline);
        }
        g.setColor(BASELINE);
        g.fillRect(left - 1, top(), 1, (int) Math.round(band * bars.size()));
        g.dispose();
    }

    /** Square where the bar starts and rounded where it ends. */
    private static Shape bar(double x, double y, double length, double thickness) {
        double r = Math.min(ROUNDING, Math.min(length, thickness / 2));
        Path2D path = new Path2D.Double();
        path.moveTo(x, y);
        path.lineTo(x + length - r, y);
        path.quadTo(x + length, y, x + length, y + r);
        path.lineTo(x + length, y + thickness - r);
        path.quadTo(x + length, y + thickness, x + length - r, y + thickness);
        path.lineTo(x, y + thickness);
        path.closePath();
        return path;
    }

    private static String shortened(String text, FontMetrics font, int width) {
        if (font.stringWidth(text) <= width) {
            return text;
        }
        int length = text.length();
        while (length > 0 && font.stringWidth(text.substring(0, length) + "…") > width) {
            length--;
        }
        return text.substring(0, length) + "…";
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                private static final long serialVersionUID = 1L;

                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.ICON;
                }
            };
        }
        return accessibleContext;
    }
}
