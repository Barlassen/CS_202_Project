package marketlab.ui;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.Border;
import marketlab.db.DbErrors;

/** Small helpers shared by the screens. */
final class Ui {

    static final int GAP = 8;

    private Ui() {
    }

    /**
     * Runs database work in the background so the window doesn't freeze. The button that started
     * it can't be used twice in the meantime, and an error is shown in a dialog.
     */
    static <T> void run(Component owner, JButton button, Callable<T> work, Consumer<T> done) {
        run(owner, button, work, done, e -> showError(owner, e));
    }

    static <T> void run(Component owner, JButton button, Callable<T> work, Consumer<T> done, Consumer<Throwable> failed) {
        if (button != null) {
            button.setEnabled(false);
        }
        owner.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                if (button != null) {
                    button.setEnabled(true);
                }
                owner.setCursor(Cursor.getDefaultCursor());
                T result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException e) {
                    failed.accept(e.getCause());
                    return;
                }
                done.accept(result);
            }
        }.execute();
    }

    static void showError(Component owner, Throwable error) {
        JOptionPane.showMessageDialog(owner, wrap(DbErrors.message(error)), "MarketLab", JOptionPane.ERROR_MESSAGE);
    }

    /** Dialog text doesn't wrap by itself. */
    static JLabel wrap(String text) {
        return new JLabel("<html><body style='width:280px'>" + escape(text).replace("\n", "<br>") + "</body></html>");
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static JLabel title(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() * 1.5f));
        // A name typed by a user must not be read as HTML.
        label.putClientProperty("html.disable", Boolean.TRUE);
        return label;
    }

    static JLabel plain(String text) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(text);
        return label;
    }

    /** Lists and tables draw their cells with labels, which would read text starting with a tag as HTML. */
    static void noHtml(Object renderer) {
        if (renderer instanceof JComponent c) {
            c.putClientProperty("html.disable", Boolean.TRUE);
        }
    }

    static Window windowOf(Component component) {
        return SwingUtilities.getWindowAncestor(component);
    }

    static Border padding(int size) {
        return BorderFactory.createEmptyBorder(size, size, size, size);
    }

    /** A form with the labels in the left column and the fields in the right one. */
    static final class Form extends JPanel {
        private static final long serialVersionUID = 1L;
        private int row;

        Form() {
            super(new GridBagLayout());
        }

        Form add(String label, JComponent field) {
            JLabel text = new JLabel(label);
            text.setLabelFor(field);
            add(text, at(0, 1, 0));
            add(field, at(1, 1, 1));
            row++;
            return this;
        }

        Form addWide(JComponent component) {
            add(component, at(0, 2, 1));
            row++;
            return this;
        }

        private GridBagConstraints at(int column, int width, double weight) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = column;
            c.gridy = row;
            c.gridwidth = width;
            c.weightx = weight;
            c.anchor = GridBagConstraints.LINE_START;
            c.fill = weight > 0 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            c.insets = new Insets(4, 0, 4, column == 0 && width == 1 ? 12 : 0);
            return c;
        }
    }
}
