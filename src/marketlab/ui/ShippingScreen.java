package marketlab.ui;

import java.awt.BorderLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.Order;
import marketlab.service.SellerService;
import marketlab.service.ShippingService;

/** What a seller still has to send, and the packages that were sent. */
final class ShippingScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;
    /** A guess to start with; staff enter the real weight. */
    private static final int GRAMS_PER_UNIT = 500;

    /** Both lists are loaded together, so that a package moves from one to the other. */
    private record Loaded(List<ShippingService.Waiting> waiting, List<ShippingService.Sent> sent) {
    }

    private record Form(List<ShippingService.Line> lines, List<Option<ShippingService.CarrierService>> services) {
    }

    private final transient ShippingService shipping;
    private final Grid<ShippingService.Waiting> waiting = new Grid<ShippingService.Waiting>(w -> w.orderId() + "/" + w.warehouseId())
            .number("Order", 60, ShippingService.Waiting::orderId)
            .text("Date", 120, w -> Ui.dateTime(w.placedAt()))
            .text("Customer", 120, ShippingService.Waiting::customer)
            .text("Destination", 260, ShippingService.Waiting::destination)
            .text("Warehouse", 180, ShippingService.Waiting::warehouse)
            .number("Units", 60, ShippingService.Waiting::units);
    private final Grid<ShippingService.Sent> sent = new Grid<>(ShippingService.Sent::id)
            .number("Order", 50, ShippingService.Sent::orderId)
            .text("Tracking code", 110, ShippingService.Sent::trackingCode)
            .text("Carrier", 150, ShippingService.Sent::carrier)
            .text("Destination", 220, ShippingService.Sent::destination)
            .text("Shipped", 120, s -> Ui.dateTime(s.shippedAt()))
            .text("Status", 80, s -> Ui.capitalize(s.status()))
            .text("Note", 120, ShippingService.Sent::warning);
    private final JButton ship = new JButton("Ship");
    private final JButton collected = new JButton("Mark as collected");
    private final JTextArea details = Ui.text("");
    private final JTabbedPane tabs = new JTabbedPane();
    private int seller;

    ShippingScreen(ShippingService shipping, SellerService sellers, Account account) {
        super("Shipping", sellers, account);
        this.shipping = shipping;

        waiting.onSelect(w -> ship.setEnabled(w != null)).onDoubleClick(w -> openForm());
        ship.setEnabled(false);
        ship.addActionListener(e -> openForm());
        JPanel waitingTab = new JPanel(new BorderLayout(0, Ui.GAP));
        waitingTab.setBorder(Ui.padding(Ui.GAP));
        waitingTab.add(new JScrollPane(waiting), BorderLayout.CENTER);
        waitingTab.add(Ui.buttons(ship), BorderLayout.SOUTH);

        sent.onSelect(this::showDetails);
        collected.setEnabled(false);
        collected.addActionListener(e -> collected());
        details.setBorder(Ui.padding(Ui.GAP));
        JScrollPane detailsPane = new JScrollPane(details);
        detailsPane.setBorder(BorderFactory.createEmptyBorder());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(sent), detailsPane);
        split.setResizeWeight(0.7);
        split.setDividerLocation(330);
        split.setBorder(BorderFactory.createEmptyBorder());
        JPanel sentTab = new JPanel(new BorderLayout(0, Ui.GAP));
        sentTab.setBorder(Ui.padding(Ui.GAP));
        sentTab.add(split, BorderLayout.CENTER);
        sentTab.add(Ui.buttons(collected), BorderLayout.SOUTH);

        tabs.addTab("To ship", waitingTab);
        tabs.addTab("Packages", sentTab);
        setContent(tabs);
    }

    @Override
    void showSeller(int sellerId) {
        seller = sellerId;
        Ui.run(this, null, () -> new Loaded(shipping.waiting(account.id(), sellerId), shipping.sent(account.id(), sellerId)), loaded -> {
            // Another seller may have been chosen while this one was loading.
            if (seller == sellerId) {
                waiting.show(loaded.waiting());
                sent.show(loaded.sent());
                tabs.setTitleAt(0, "To ship (" + loaded.waiting().size() + ")");
                tabs.setTitleAt(1, "Packages (" + loaded.sent().size() + ")");
            }
        });
    }

    private void openForm() {
        ShippingService.Waiting order = waiting.selected();
        int sellerId = seller;
        Ui.run(this, ship, () -> new Form(shipping.lines(account.id(), sellerId, order.orderId(), order.warehouseId()),
                shipping.carrierServices()), form -> {
            if (form.lines().isEmpty()) {
                showSeller(sellerId);
                return;
            }
            openForm(order, sellerId, form);
        });
    }

    private void openForm(ShippingService.Waiting order, int sellerId, Form loaded) {
        Map<Integer, JSpinner> quantities = new LinkedHashMap<>();
        Ui.Form form = new Ui.Form();
        form.add("From", Ui.plain(order.warehouse())).add("To", Ui.plain(order.customer() + ", " + order.destination()))
                .addWide(new JSeparator());
        for (ShippingService.Line line : loaded.lines()) {
            JSpinner quantity = new JSpinner(new SpinnerNumberModel(line.quantity(), 0, line.quantity(), 1));
            quantities.put(line.lineNo(), quantity);
            form.add(Ui.plain(line.product() + ", " + line.quantity() + " to ship"), quantity);
        }
        form.addWide(new JSeparator());
        int guess = Math.min(order.units() * GRAMS_PER_UNIT, ShippingService.MAX_WEIGHT_GRAMS);
        JSpinner weight = new JSpinner(new SpinnerNumberModel(guess, 1, ShippingService.MAX_WEIGHT_GRAMS, 100));
        JComboBox<Option<ShippingService.CarrierService>> service = new JComboBox<>(new Vector<>(loaded.services()));
        Ui.noHtml(service.getRenderer());
        form.add("Weight in grams", weight).add("Carrier", service);

        ActionDialog.open(this, "Ship order " + order.orderId(), form, "Ship package", () -> {
            Map<Integer, Integer> units = new LinkedHashMap<>();
            quantities.forEach((lineNo, quantity) -> units.put(lineNo, Ui.value(quantity, "Enter how many units are in the package.")));
            int grams = Ui.value(weight, "Enter a weight between 1 and " + ShippingService.MAX_WEIGHT_GRAMS + " grams.");
            Option<ShippingService.CarrierService> chosen = service.getItemAt(service.getSelectedIndex());
            return () -> shipping.ship(account.id(), sellerId, order.orderId(), order.warehouseId(), units, grams,
                    chosen == null ? null : chosen.id());
        }, trackingCode -> JOptionPane.showMessageDialog(this, Ui.wrap("The package is on its way.\nTracking code: " + trackingCode),
                "Package shipped", JOptionPane.INFORMATION_MESSAGE));
        // After an error too: someone else may have shipped a part of the order.
        showSeller(sellerId);
    }

    private void showDetails(ShippingService.Sent chosen) {
        collected.setEnabled(chosen != null && chosen.canBeCollected());
        if (chosen == null) {
            details.setText("Select a package to see what is in it and where it is.");
            return;
        }
        int sellerId = seller;
        Ui.run(this, null, () -> shipping.tracking(account.id(), sellerId, chosen.id()), (Order.Shipment shipment) -> {
            if (chosen.equals(sent.selected())) {
                details.setText(OrdersScreen.shipment(shipment));
                details.setCaretPosition(0);
            }
        });
    }

    private void collected() {
        ShippingService.Sent chosen = sent.selected();
        int sellerId = seller;
        Object[] answers = {"Mark as collected", "Cancel"};
        JLabel question = Ui.wrap("Did the customer collect package " + chosen.trackingCode() + "?\n" + chosen.destination());
        int answer = JOptionPane.showOptionDialog(this, question, "Package collected", JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, answers, answers[0]);
        if (answer == 0) {
            Ui.run(this, collected, () -> {
                shipping.collected(account.id(), sellerId, chosen.id());
                return null;
            }, nothing -> showSeller(sellerId), e -> {
                Ui.showError(this, e);
                showSeller(sellerId);
            });
        }
    }
}
