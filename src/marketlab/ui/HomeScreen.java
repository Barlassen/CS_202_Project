package marketlab.ui;

import java.awt.BorderLayout;
import java.util.Map;
import javax.swing.JPanel;
import marketlab.service.Account;
import marketlab.service.AccountService;

/** A short overview of the signed-in account. */
final class HomeScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient AccountService accounts;
    private final transient Account account;
    private final JPanel content = new JPanel(new BorderLayout());

    HomeScreen(AccountService accounts, Account account) {
        super(new BorderLayout(0, 16));
        this.accounts = accounts;
        this.account = account;
        add(Ui.title("Welcome, " + account.fullName()), BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        Ui.run(this, null, () -> accounts.summary(account), this::show);
    }

    private void show(Map<String, String> values) {
        Ui.Form form = new Ui.Form();
        values.forEach((label, value) -> form.add(label, Ui.plain(value)));
        content.removeAll();
        content.add(form, BorderLayout.NORTH);
        content.revalidate();
        content.repaint();
    }
}
