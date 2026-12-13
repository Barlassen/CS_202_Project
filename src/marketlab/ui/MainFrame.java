package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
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
import marketlab.crud.Section;
import marketlab.db.Db;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.CartService;
import marketlab.service.CatalogService;
import marketlab.service.CheckoutService;
import marketlab.service.DeliveryService;
import marketlab.service.GiftCardService;
import marketlab.service.ListingService;
import marketlab.service.NotificationService;
import marketlab.service.OrderService;
import marketlab.service.ProcurementService;
import marketlab.service.QuestionService;
import marketlab.service.ReturnService;
import marketlab.service.ReviewService;
import marketlab.service.SellerService;
import marketlab.service.ShippingService;
import marketlab.service.StockService;
import marketlab.service.SupportService;
import marketlab.service.WishlistService;

/** The main window: a menu on the left that depends on the account's role, and the open screen. */
final class MainFrame extends JFrame {
    private static final long serialVersionUID = 1L;

    private static final String MY_ORDERS = "My orders";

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
                menu.put("Catalog", () -> new CatalogScreen(new CatalogService(db), new ProductPanel(new CatalogService(db), cart,
                        new WishlistService(db), new ReviewService(db), new QuestionService(db), account, () -> choose("Cart"))));
                menu.put("Cart", () -> new CartScreen(cart, new CheckoutService(db), new CrudService(db), account,
                        () -> choose("Catalog"), this::showOrder));
                menu.put(MY_ORDERS, () -> new OrdersScreen(new OrderService(db), new ReturnService(db), account));
                menu.put("Gift cards", () -> new GiftCardScreen(new GiftCardService(db), account));
                menu.put("My account", () -> new AccountScreen(new CrudService(db), new WishlistService(db), cart,
                        new NotificationService(db), account));
                menu.put("Reviews and questions", () -> new ReviewsScreen(new ReviewService(db), new QuestionService(db), account));
                menu.put("Support", () -> new SupportScreen(new SupportService(db), account));
            }
            case STAFF -> {
                menu.put("Listings", () -> new ListingsScreen(new ListingService(db), new SellerService(db), account));
                menu.put("Promotions", () -> new PromotionsScreen(new SellerService(db), new CrudService(db), account));
                menu.put("Stock", () -> new StockScreen(new StockService(db), new SellerService(db), account));
                menu.put("Procurement", () -> new ProcurementScreen(new ProcurementService(db), new StockService(db),
                        new SellerService(db), new CrudService(db), account));
                menu.put("Shipping", () -> new ShippingScreen(new ShippingService(db), new SellerService(db), account));
                menu.put("Returns", () -> new ReturnsScreen(new ReturnService(db), new SellerService(db), account));
                menu.put("Questions", () -> new QuestionsScreen(new QuestionService(db), new SellerService(db), account));
                menu.put("Support", () -> new SupportScreen(new SupportService(db), account));
                pending("Reports", "D1");
                form("Products", db, Definitions.products());
                form("Warehouses", db, Definitions.warehouses());
                form("Sellers", db, Definitions.sellers());
                form("Locations and tax", db, Definitions.locationsAndTax());
                form("Organization", db, Definitions.organization());
            }
            case COURIER -> menu.put("My deliveries", () -> new DeliveriesScreen(new DeliveryService(db), account));
        }
    }

    private void form(String title, Db db, List<Section> sections) {
        menu.put(title, () -> new CrudScreen(title, new CrudService(db), sections));
    }

    private void pending(String title, String step) {
        menu.put(title, () -> new PendingScreen(title, step));
    }

    /** Opens another screen from a button inside a screen. */
    private void choose(String title) {
        menuList.setSelectedValue(title, true);
    }

    private void showOrder(int orderId) {
        ((OrdersScreen) screen(MY_ORDERS)).showOrder(orderId);
        choose(MY_ORDERS);
    }

    private Screen screen(String title) {
        return opened.computeIfAbsent(title, t -> {
            Screen created = menu.get(t).get();
            content.add(created, t);
            return created;
        });
    }

    private void open(String title) {
        Screen screen = screen(title);
        cards.show(content, title);
        screen.refresh();
    }
}
