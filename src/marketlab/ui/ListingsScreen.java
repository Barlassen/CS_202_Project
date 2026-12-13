package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import marketlab.crud.FieldType;
import marketlab.service.Account;
import marketlab.service.ListingService;
import marketlab.service.Money;
import marketlab.service.Option;
import marketlab.service.SellerService;

/** The products a seller offers, with their prices and old prices. */
final class ListingsScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;

    private final transient ListingService service;
    private final Grid<ListingService.Listing> listings = new Grid<>(ListingService.Listing::id)
            .text("Product", 200, ListingService.Listing::product)
            .text("Variant", 120, ListingService.Listing::variant)
            .text("SKU", 110, ListingService.Listing::sku)
            .money("Price", 120, ListingService.Listing::priceCents)
            .number("In stock", 80, ListingService.Listing::stock)
            .text("Status", 90, l -> l.active() ? "On sale" : "Not on sale");
    private final JTextArea details = Ui.text("");
    private final JButton add = new JButton("New listing");
    private final JButton onOff = new JButton("Take off sale");
    private final JButton price = new JButton("Change price");
    private int seller;

    ListingsScreen(ListingService service, SellerService sellers, Account account) {
        super("Listings", sellers, account);
        this.service = service;

        listings.onSelect(this::showDetails).onDoubleClick(this::changePrice);
        add.addActionListener(e -> add());
        onOff.addActionListener(e -> onOff(listings.selected()));
        price.addActionListener(e -> changePrice(listings.selected()));
        showDetails(null);

        details.setBorder(Ui.padding(Ui.GAP));
        JScrollPane detailsPane = new JScrollPane(details);
        detailsPane.setBorder(BorderFactory.createEmptyBorder());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(listings), detailsPane);
        split.setResizeWeight(0.7);
        split.setDividerLocation(350);
        split.setBorder(BorderFactory.createEmptyBorder());
        JPanel content = new JPanel(new BorderLayout(0, Ui.GAP));
        content.add(split, BorderLayout.CENTER);
        content.add(Ui.buttons(add, onOff, price), BorderLayout.SOUTH);
        setContent(content);
    }

    @Override
    void showSeller(int sellerId) {
        seller = sellerId;
        Ui.run(this, null, () -> service.ofSeller(account.id(), sellerId), list -> {
            // Another seller may have been chosen while this one was loading.
            if (seller == sellerId) {
                listings.show(list);
            }
        });
    }

    private void showDetails(ListingService.Listing chosen) {
        onOff.setEnabled(chosen != null);
        onOff.setText(chosen == null || chosen.active() ? "Take off sale" : "Put on sale");
        price.setEnabled(chosen != null);
        if (chosen == null) {
            details.setText("Select a listing to see its old prices.");
            return;
        }
        int sellerId = seller;
        Ui.run(this, null, () -> service.priceChanges(account.id(), sellerId, chosen.id()), changes -> {
            if (chosen.equals(listings.selected())) {
                details.setText(name(chosen) + "\n" + (changes.isEmpty() ? "The price hasn't changed yet." : changes.stream()
                        .map(h -> "    " + Ui.dateTime(h.at()) + "   " + Money.format(h.oldCents()) + " → " + Money.format(h.newCents()))
                        .collect(Collectors.joining("\n"))));
                details.setCaretPosition(0);
            }
        });
    }

    private static String name(ListingService.Listing listing) {
        return listing.product() + " (" + listing.variant() + ")";
    }

    private void add() {
        int sellerId = seller;
        Ui.run(this, add, () -> service.unlisted(account.id(), sellerId), (List<Option<Integer>> products) -> {
            JComboBox<Option<Integer>> product = Ui.combo(products);
            JTextField amount = new JTextField(12);
            Ui.Form form = new Ui.Form();
            form.add("Product", product).add("Price (TRY)", amount);
            ActionDialog.open(this, "New listing", form, "Put on sale", () -> {
                Integer variantId = Ui.chosen(product);
                int cents = cents(amount);
                return () -> service.add(account.id(), sellerId, variantId, cents);
            }, id -> { });
            showSeller(sellerId);
        });
    }

    private void changePrice(ListingService.Listing listing) {
        int sellerId = seller;
        JTextField amount = new JTextField(FieldType.MONEY.format(listing.priceCents()), 12);
        Ui.Form form = new Ui.Form();
        form.add("Product", Ui.plain(name(listing)))
                .add("Current price", Ui.plain(Money.format(listing.priceCents())))
                .add("New price (TRY)", amount);
        ActionDialog.open(this, "Change price", form, "Change price", () -> {
            int cents = cents(amount);
            return () -> {
                service.changePrice(account.id(), sellerId, listing.id(), cents);
                return null;
            };
        }, nothing -> { });
        // After an error too: someone else may have changed the price.
        showSeller(sellerId);
    }

    private void onOff(ListingService.Listing listing) {
        int sellerId = seller;
        Ui.run(this, onOff, () -> {
            service.setActive(account.id(), sellerId, listing.id(), !listing.active());
            return null;
        }, nothing -> showSeller(sellerId), e -> {
            Ui.showError(this, e);
            showSeller(sellerId);
        });
    }

    private static int cents(JTextField amount) {
        return (Integer) FieldType.MONEY.parse(amount.getText().strip());
    }
}
