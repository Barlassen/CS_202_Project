package marketlab.ui;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.text.ParseException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.Border;
import marketlab.db.DbErrors;
import marketlab.db.UserException;
import marketlab.service.Option;

/** Small helpers shared by the screens. */
final class Ui {

    static final int GAP = 8;
    static final Border CELL_PADDING = BorderFactory.createEmptyBorder(0, 5, 0, 5);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm");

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
        JLabel label = plain(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() * 1.5f));
        return label;
    }

    /** A name typed by a user must not be read as HTML. */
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

    static JPanel buttons(Component... components) {
        return row(FlowLayout.TRAILING, components);
    }

    static JPanel row(int alignment, Component... components) {
        JPanel panel = new JPanel(new FlowLayout(alignment, GAP, 0));
        for (Component component : components) {
            panel.add(component);
        }
        return panel;
    }

    /** Text to read, which wraps and can be selected and copied. */
    static JTextArea text(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFont(UIManager.getFont("Label.font"));
        return area;
    }

    /** A field for several lines, in which Tab moves to the next field like in the other fields. */
    static JTextArea typing(int rows) {
        JTextArea area = new JTextArea(rows, 36);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(UIManager.getFont("TextField.font"));
        area.setMargin(UIManager.getInsets("TextField.margin"));
        area.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        area.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        return area;
    }

    /** The links of a review's pictures, each in its own line after the text. */
    static String pictureLinks(List<String> links) {
        return links.stream().map(link -> "\nPicture: " + link).collect(Collectors.joining());
    }

    static <K> JComboBox<Option<K>> combo(List<Option<K>> options) {
        JComboBox<Option<K>> combo = new JComboBox<>(new Vector<>(options));
        noHtml(combo.getRenderer());
        return combo;
    }

    /** The id of the chosen option, or null when there is nothing to choose. */
    static <K> K chosen(JComboBox<Option<K>> combo) {
        Option<K> option = combo.getItemAt(combo.getSelectedIndex());
        return option == null ? null : option.id();
    }

    static JSpinner quantity() {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(1, 1, 9999, 1));
        spinner.getAccessibleContext().setAccessibleName("Quantity");
        return spinner;
    }

    static int value(JSpinner quantity) {
        return value(quantity, "Enter a quantity between 1 and 9999.");
    }

    /** Includes a number that was typed but not confirmed with Enter. */
    static int value(JSpinner spinner, String error) {
        try {
            spinner.commitEdit();
        } catch (ParseException e) {
            throw new UserException(error);
        }
        return (Integer) spinner.getValue();
    }

    static String date(LocalDateTime at) {
        return at.toLocalDate().toString();
    }

    /** Sorts correctly as text. */
    static String dateTime(LocalDateTime at) {
        return DATE_TIME.format(at);
    }

    /** "placed" becomes "Placed". */
    static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    static void comfortable(JTable table) {
        table.setFillsViewportHeight(true);
        table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + 8);
    }

    static Window windowOf(Component component) {
        return component instanceof Window window ? window : SwingUtilities.getWindowAncestor(component);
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
            return add(text, field);
        }

        Form add(JComponent label, JComponent field) {
            add(label, at(0, 1, 0));
            add(field, at(1, 1, 1));
            row++;
            return this;
        }

        /** A field for several lines. The label belongs to the field, not to the scroll pane around it. */
        Form addArea(String label, JTextArea area) {
            JLabel text = new JLabel(label);
            text.setLabelFor(area);
            return add(text, new JScrollPane(area));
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
