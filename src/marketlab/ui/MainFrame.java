package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.db.Db;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.CartService;
import marketlab.service.CatalogService;
import marketlab.service.CheckoutService;

/** The main window: a menu on the left that depends on the account's role, and the open screen. */
final class MainFrame extends JFrame {
    private static final long serialVersionUID = 1L;

    private final transient Map<String, Supplier<Screen>> menu = new LinkedHashMap<>();
    private final transient Map<String, Screen> opened = new HashMap<>();
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JList<String> menuList;

    MainFrame(Db db, Account account, Runnable switchAccount) {
        super("MarketLab");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        fillMenu(db, account);

        menuList = new JList<>(menu.keySet().toArray(new String[0]));
        menuList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        menuList.setFixedCellHeight(menuList.getFontMetrics(menuList.getFont()).getHeight() + 12);
        menuList.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        menuList.getAccessibleContext().setAccessibleName("Menu");
        menuList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && menuList.getSelectedValue() != null) {
                open(menuList.getSelectedValue());
            }
        });
        JScrollPane menuPane = new JScrollPane(menuList);
        menuPane.setPreferredSize(new Dimension(190, 0));
        menuPane.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, UIManager.getColor("Separator.foreground")));

        JButton switchButton = new JButton("Switch account");
        switchButton.addActionListener(e -> {
            dispose();
            switchAccount.run();
        });
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(Ui.GAP, 16, Ui.GAP, 16));
        header.add(Ui.plain(account.fullName() + " · " + account.role()), BorderLayout.CENTER);
        header.add(switchButton, BorderLayout.LINE_END);

        add(header, BorderLayout.NORTH);
        add(menuPane, BorderLayout.LINE_START);
        add(content, BorderLayout.CENTER);
        setMinimumSize(new Dimension(800, 500));
        setSize(1100, 700);
        setLocationRelativeTo(null);
        menuList.setSelectedIndex(0);
    }

    private void fillMenu(Db db, Account account) {
        menu.put("Home", () -> new HomeScreen(new AccountService(db), account));
        switch (account.role()) {
            case CUSTOMER -> {
                CartService cart = new CartService(db);
                menu.put("Catalog", () -> new CatalogScreen(new CatalogService(db), cart, account, () -> choose("Cart")));
                menu.put("Cart", () -> new CartScreen(cart, new CheckoutService(db), new CrudService(db), account, () -> choose("Catalog")));
                pending("My orders", "B3");
                pending("Gift cards", "B5");
                pending("My account", "C6");
                pending("Reviews and questions", "C6");
                pending("Support", "C5");
            }
            case STAFF -> {
                pending("Listings", "C3");
                pending("Promotions", "B5");
                pending("Stock", "C3");
                pending("Procurement", "C4");
                pending("Shipping", "C1");
                pending("Returns", "C2");
                pending("Questions", "C6");
                pending("Support", "C5");
                pending("Reports", "D1");
                pending("Products", "C7");
                pending("Warehouses", "C7");
                pending("Sellers", "C7");
                menu.put("Locations and tax",
                        () -> new CrudScreen("Locations and tax", new CrudService(db), Definitions.locationsAndTax()));
                pending("Organization", "C7");
            }
            case COURIER -> pending("My deliveries", "C1");
        }
    }

    private void pending(String title, String step) {
        menu.put(title, () -> new PendingScreen(title, step));
    }

    /** Opens another screen from a button inside a screen. */
    private void choose(String title) {
        menuList.setSelectedValue(title, true);
    }

    private void open(String title) {
        Screen screen = opened.computeIfAbsent(title, t -> {
            Screen created = menu.get(t).get();
            content.add(created, t);
            return created;
        });
        cards.show(content, title);
        screen.refresh();
    }
}
