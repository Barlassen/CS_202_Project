package marketlab;

import java.nio.file.Path;
import java.util.Locale;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import marketlab.db.Settings;
import marketlab.ui.LoginFrame;

/** Starts the application. Run it from the project folder, where the SQL files are. */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        // The interface is in English on every computer, including the standard dialogs.
        Locale.setDefault(Locale.ENGLISH);
        Path home = Path.of("");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException e) {
                System.err.println("Using the default look and feel: " + e);
            }
            new LoginFrame(Settings.load(home.resolve("db.properties")), home).setVisible(true);
        });
    }
}
