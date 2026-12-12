package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import marketlab.service.Account;
import marketlab.service.DeliveryService;

/** The packages a courier has to deliver, and the courier's past attempts. */
final class DeliveriesScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private record Loaded(List<DeliveryService.Delivery> open, List<DeliveryService.Attempt> attempts) {
    }

    private final transient DeliveryService service;
    private final transient Account account;
    private final Grid<DeliveryService.Delivery> open = new Grid<>(DeliveryService.Delivery::shipmentId)
            .text("Deliver by", 80, d -> d.due().toString())
            .text("Tracking code", 100, DeliveryService.Delivery::trackingCode)
            .text("Recipient", 110, DeliveryService.Delivery::recipient)
            .text("Address", 250, DeliveryService.Delivery::address)
            .text("Contents", 190, DeliveryService.Delivery::contents)
            .number("Grams", 60, DeliveryService.Delivery::weightGrams)
            .number("Failed", 50, DeliveryService.Delivery::failedAttempts);
    private final Grid<DeliveryService.Attempt> attempts = new Grid<>(DeliveryService.Attempt::id)
            .text("Date", 120, a -> Ui.dateTime(a.at()))
            .text("Tracking code", 120, DeliveryService.Attempt::trackingCode)
            .number("Order", 60, DeliveryService.Attempt::orderId)
            .text("Result", 90, a -> Ui.capitalize(a.outcome()))
            .text("Details", 300, DeliveryService.Attempt::detail);
    private final JButton delivered = new JButton("Delivered");
    private final JButton failed = new JButton("Couldn't deliver");
    private final JTabbedPane tabs = new JTabbedPane();

    DeliveriesScreen(DeliveryService service, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.account = account;

        open.onSelect(d -> {
            delivered.setEnabled(d != null);
            failed.setEnabled(d != null);
        });
        delivered.setEnabled(false);
        failed.setEnabled(false);
        delivered.addActionListener(e -> delivered(open.selected()));
        failed.addActionListener(e -> failed(open.selected()));
        JPanel openTab = new JPanel(new BorderLayout(0, Ui.GAP));
        openTab.setBorder(Ui.padding(Ui.GAP));
        openTab.add(new JScrollPane(open), BorderLayout.CENTER);
        openTab.add(Ui.buttons(failed, delivered), BorderLayout.SOUTH);
        JPanel attemptsTab = new JPanel(new BorderLayout());
        attemptsTab.setBorder(Ui.padding(Ui.GAP));
        attemptsTab.add(new JScrollPane(attempts), BorderLayout.CENTER);
        tabs.addTab("To deliver", openTab);
        tabs.addTab("My attempts", attemptsTab);
        add(Ui.title("My deliveries"), BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        Ui.run(this, null, () -> new Loaded(service.open(account.id()), service.attempts(account.id())), loaded -> {
            open.show(loaded.open());
            attempts.show(loaded.attempts());
            tabs.setTitleAt(0, "To deliver (" + loaded.open().size() + ")");
            tabs.setTitleAt(1, "My attempts (" + loaded.attempts().size() + ")");
        });
    }

    private void delivered(DeliveryService.Delivery delivery) {
        JTextField recipient = new JTextField(delivery.recipient(), 24);
        JTextField photo = new JTextField(24);
        Ui.Form form = new Ui.Form();
        form.add("Received by", recipient).add("Link to a photo (optional)", photo);
        ActionDialog.open(this, "Package " + delivery.trackingCode(), form, "Mark as delivered", () -> {
            String name = recipient.getText();
            String link = photo.getText();
            return () -> {
                service.delivered(account.id(), delivery.shipmentId(), name, link);
                return null;
            };
        }, nothing -> { });
        // After an error too: another courier may have delivered the package.
        refresh();
    }

    private void failed(DeliveryService.Delivery delivery) {
        JTextField reason = new JTextField(24);
        Ui.Form form = new Ui.Form();
        form.add("Reason", reason);
        ActionDialog.open(this, "Package " + delivery.trackingCode(), form, "Save attempt", () -> {
            String text = reason.getText();
            return () -> {
                service.failed(account.id(), delivery.shipmentId(), text);
                return null;
            };
        }, nothing -> { });
        // After an error too: another courier may have delivered the package.
        refresh();
    }
}
