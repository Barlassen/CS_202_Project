package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import javax.swing.JTabbedPane;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.service.Account;
import marketlab.service.CartService;
import marketlab.service.NotificationService;
import marketlab.service.WishlistService;

/** What a customer keeps in their account: addresses, payment methods, wishlists and notifications. */
final class AccountScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final JTabbedPane tabs = new JTabbedPane();
    /** How each tab loads its data, in the order of the tabs. */
    private final transient List<Runnable> loading;

    AccountScreen(CrudService records, WishlistService wishlists, CartService cart, NotificationService notifications, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        CrudPanel addresses = new CrudPanel(records, Definitions.addresses(account.id()));
        CrudPanel methods = new CrudPanel(records, Definitions.paymentMethods(account.id()));
        WishlistPanel saved = new WishlistPanel(wishlists, cart, account);
        NotificationPanel messages = new NotificationPanel(notifications, account,
                unread -> tabs.setTitleAt(3, unread == 0 ? "Notifications" : "Notifications (" + unread + ")"));
        tabs.addTab("Addresses", addresses);
        tabs.addTab("Payment methods", methods);
        tabs.addTab("Wishlists", saved);
        tabs.addTab("Notifications", messages);
        loading = List.of(addresses::refresh, methods::refresh, saved::refresh, messages::refresh);
        tabs.addChangeListener(e -> loading.get(tabs.getSelectedIndex()).run());
        add(Ui.title("My account"), BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        loading.forEach(Runnable::run);
    }
}
