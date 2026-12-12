package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Window;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import marketlab.db.UserException;

/** A form for one action. It stays open after an error, so nothing has to be typed again. */
final class ActionDialog extends JDialog {
    private static final long serialVersionUID = 1L;

    /**
     * When the button is pressed, action reads the form and returns the database work.
     * The result of the work is passed to done.
     */
    static <T> void open(Component parent, String title, JComponent form, String button, Supplier<Callable<T>> action,
                         Consumer<T> done) {
        new ActionDialog(Ui.windowOf(parent), title, form, button, action, done).setVisible(true);
    }

    private <T> ActionDialog(Window owner, String title, JComponent form, String button, Supplier<Callable<T>> action,
                             Consumer<T> done) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        JButton ok = new JButton(button);
        ok.addActionListener(e -> {
            Callable<T> work;
            try {
                work = action.get();
            } catch (UserException problem) {
                Ui.showError(this, problem);
                return;
            }
            Ui.run(this, ok, work, result -> {
                dispose();
                done.accept(result);
            });
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setBorder(Ui.padding(16));
        body.add(form, BorderLayout.CENTER);
        body.add(Ui.buttons(cancel, ok), BorderLayout.SOUTH);
        setContentPane(body);
        getRootPane().setDefaultButton(ok);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }
}
