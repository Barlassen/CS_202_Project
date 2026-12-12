package marketlab.ui;

import java.awt.LayoutManager;
import javax.swing.JPanel;

/** One entry of the main window's menu. */
abstract class Screen extends JPanel {
    private static final long serialVersionUID = 1L;

    Screen(LayoutManager layout) {
        super(layout);
        setBorder(Ui.padding(16));
    }

    /** Loads the data again. Called every time the screen is opened. */
    abstract void refresh();
}
