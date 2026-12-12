package marketlab.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JLabel;

/**
 * Stands for a product image. The sample data has image addresses but no image files,
 * so nothing is loaded from the internet.
 */
final class PicturePlaceholder implements Icon {

    static JLabel of(String altText) {
        JLabel label = new JLabel(new PicturePlaceholder());
        // The space keeps the tooltip from reading the text as HTML.
        label.setToolTipText(" " + altText);
        label.getAccessibleContext().setAccessibleName(altText);
        return label;
    }

    @Override
    public int getIconWidth() {
        return 112;
    }

    @Override
    public int getIconHeight() {
        return 84;
    }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.translate(x, y);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getIconWidth();
        int h = getIconHeight();
        g.setColor(new Color(0xE3E9F0));
        g.fillRoundRect(0, 0, w, h, 10, 10);
        g.setColor(new Color(0x7A8CA3));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawOval(w * 2 / 3, h / 5, h / 6, h / 6);
        g.drawPolyline(new int[] {w / 8, w * 3 / 8, w / 2, w * 5 / 8, w * 7 / 8},
                new int[] {h * 4 / 5, h * 2 / 5, h * 3 / 5, h / 2, h * 4 / 5}, 5);
        g.dispose();
    }
}
