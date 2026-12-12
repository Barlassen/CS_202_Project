package marketlab.ui;

import java.awt.BorderLayout;
import javax.swing.JLabel;
import javax.swing.SwingConstants;

/** Holds the place of a screen that isn't built yet. It must be unused in the submission. */
final class PendingScreen extends Screen {
    private static final long serialVersionUID = 1L;

    PendingScreen(String title, String step) {
        super(new BorderLayout());
        add(Ui.title(title), BorderLayout.NORTH);
        add(new JLabel("This screen is added in step " + step + ".", SwingConstants.CENTER), BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        // Nothing to load.
    }
}
