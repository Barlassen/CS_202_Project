package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import marketlab.db.Db;
import marketlab.db.Installer;
import marketlab.db.Settings;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.Option;

/** The start window: connect to PostgreSQL (and set it up if needed), then choose an account. */
public final class LoginFrame extends JFrame {
    private static final long serialVersionUID = 1L;
    private static final String CONNECT = "connect";
    private static final String ACCOUNTS = "accounts";

    private final transient Path home;
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);

    private final JTextField host;
    private final JTextField port;
    private final JTextField database;
    private final JTextField user;
    private final JPasswordField password = new JPasswordField(20);
    private final JButton connect = new JButton("Connect");
    private final JButton setUp = new JButton("Set up database");

    private final Grid<Account> accountTable = new Grid<>(Account::id)
            .text("Name", 200, Account::fullName).text("Account type", 120, a -> a.role().toString()).text("Email", 220, Account::email);
    private final JButton open = new JButton("Open");
    private final JButton newAccount = new JButton("New account");

    private transient Db db;

    public LoginFrame(Settings defaults, Path home) {
        super("MarketLab");
        this.home = home;
        host = new JTextField(defaults.host(), 20);
        port = new JTextField(String.valueOf(defaults.port()), 20);
        database = new JTextField(defaults.database(), 20);
        user = new JTextField(defaults.user(), 20);

        setDefaultCloseOperation(EXIT_ON_CLOSE);
        content.add(connectPanel(), CONNECT);
        content.add(accountsPanel(), ACCOUNTS);
        setContentPane(content);
        getRootPane().setDefaultButton(connect);
        setSize(620, 440);
        setMinimumSize(new Dimension(520, 400));
        setLocationRelativeTo(null);
    }

    // Connection

    private JPanel connectPanel() {
        connect.addActionListener(e -> connect());
        setUp.addActionListener(e -> setUp());

        Ui.Form form = new Ui.Form();
        form.addWide(Ui.title("Connect to PostgreSQL"));
        form.add("Server", host).add("Port", port).add("Database", database).add("User", user).add("Password", password);
        form.addWide(Ui.buttons(setUp, connect));
        form.addWide(new JLabel("First time here? \"Set up database\" creates the tables and the sample data."));

        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(Ui.padding(24));
        panel.add(form, BorderLayout.NORTH);
        return panel;
    }

    private Db fromForm() {
        int portNumber;
        try {
            portNumber = Integer.parseInt(port.getText().strip());
        } catch (NumberFormatException e) {
            portNumber = 0;
        }
        if (portNumber < 1 || portNumber > 65535) {
            throw new UserException("Enter a port number between 1 and 65535. PostgreSQL normally uses 5432.");
        }
        if (host.getText().isBlank() || database.getText().isBlank() || user.getText().isBlank()) {
            throw new UserException("Enter the server, database and user.");
        }
        return new Db(new Settings(host.getText().strip(), portNumber, database.getText().strip(),
                user.getText().strip()), new String(password.getPassword()));
    }

    private void connect() {
        Db candidate;
        try {
            candidate = fromForm();
        } catch (UserException e) {
            Ui.showError(this, e);
            return;
        }
        Ui.run(this, connect, () -> new Installer(candidate, home).status(), status -> {
            if (status == Installer.Status.READY) {
                db = candidate;
                showAccounts();
            } else {
                JOptionPane.showMessageDialog(this, Ui.wrap(status == Installer.Status.NO_DATABASE
                                ? "The connection works, but the database doesn't exist yet. Choose \"Set up database\" to create it."
                                : "The connection works, but the MarketLab tables are missing. Choose \"Set up database\" to create them."),
                        "MarketLab", JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }

    private void setUp() {
        Db candidate;
        try {
            candidate = fromForm();
        } catch (UserException e) {
            Ui.showError(this, e);
            return;
        }
        Installer installer = new Installer(candidate, home);
        Ui.run(this, setUp, installer::status, status -> {
            if (confirmSetUp(status, candidate.settings().database())) {
                Ui.run(this, setUp, () -> {
                    installer.install();
                    return null;
                }, nothing -> {
                    db = candidate;
                    showAccounts();
                });
            }
        });
    }

    private boolean confirmSetUp(Installer.Status status, String name) {
        boolean replaces = status == Installer.Status.READY;
        String question = switch (status) {
            case NO_DATABASE -> "Create the database \"" + name + "\" with the MarketLab tables and sample data?";
            case NO_TABLES -> "Create the MarketLab tables and sample data in \"" + name + "\"?";
            case READY -> "\"" + name + "\" already has MarketLab tables.\n"
                    + "Setting it up again deletes all of their data and restores the sample data.";
        };
        Object[] answers = {replaces ? "Delete and set up" : "Set up", "Cancel"};
        int answer = JOptionPane.showOptionDialog(this, Ui.wrap(question), "Set up database",
                JOptionPane.DEFAULT_OPTION, replaces ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE,
                null, answers, replaces ? answers[1] : answers[0]);
        return answer == 0;
    }

    // Accounts

    private JPanel accountsPanel() {
        accountTable.onDoubleClick(account -> openSelected());
        open.addActionListener(e -> openSelected());
        newAccount.addActionListener(e -> register());
        JButton back = new JButton("Back");
        back.addActionListener(e -> {
            cards.show(content, CONNECT);
            getRootPane().setDefaultButton(connect);
        });

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(Ui.title("Choose an account"), BorderLayout.NORTH);
        top.add(new JLabel("This is a demo sign-in without passwords. The menu depends on the account type."),
                BorderLayout.CENTER);
        JPanel panel = new JPanel(new BorderLayout(0, Ui.GAP));
        panel.setBorder(Ui.padding(24));
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(accountTable), BorderLayout.CENTER);
        panel.add(Ui.buttons(back, newAccount, open), BorderLayout.SOUTH);
        return panel;
    }

    private void showAccounts() {
        Ui.run(this, open, () -> new AccountService(db).all(), accounts -> {
            accountTable.show(accounts);
            if (accountTable.selected() == null && !accounts.isEmpty()) {
                accountTable.setRowSelectionInterval(0, 0);
            }
            cards.show(content, ACCOUNTS);
            getRootPane().setDefaultButton(open);
            accountTable.requestFocusInWindow();
        });
    }

    private void openSelected() {
        Account account = accountTable.selected();
        if (account == null) {
            Ui.showError(this, new UserException("Choose an account from the list."));
            return;
        }
        openMain(account);
    }

    private void openMain(Account account) {
        setVisible(false);
        new MainFrame(db, account, () -> {
            setVisible(true);
            showAccounts();
        }).setVisible(true);
    }

    private void register() {
        AccountService accounts = new AccountService(db);
        record Choices(List<Option<Integer>> departments, List<Option<Integer>> vehicles) {
        }
        Ui.run(this, newAccount, () -> new Choices(accounts.departments(), accounts.freeVehicles()), choices ->
                new RegisterDialog(this, accounts, choices.departments(), choices.vehicles(), this::openMain)
                        .setVisible(true));
    }
}
