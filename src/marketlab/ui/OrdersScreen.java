package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import marketlab.service.Account;
import marketlab.service.Money;
import marketlab.service.Order;
import marketlab.service.OrderService;
import marketlab.service.ReturnService;

/** The customer's orders. Opening one replaces the list with its details. */
final class OrdersScreen extends Screen {
    private static final long serialVersionUID = 1L;
    private static final String LIST = "list";
    private static final String DETAILS = "details";
    private static final int RETURNS_TAB = 3;

    private final transient OrderService service;
    private final transient ReturnService returns;
    private final transient Account account;
    private final CardLayout cards = new CardLayout();
    private final Grid<Order.Summary> orders = new Grid<>(Order.Summary::id)
            .number("Order", 60, Order.Summary::id)
            .text("Date", 130, o -> Ui.dateTime(o.placedAt()))
            .text("Status", 90, o -> Ui.capitalize(o.status()))
            .number("Items", 60, Order.Summary::items)
            .money("Total", 120, Order.Summary::totalCents)
            .money("Paid", 120, o -> o.status().equals("cancelled") ? 0 : o.paidCents());
    private final JLabel count = new JLabel();
    private final JButton view = new JButton("View order");
    private final JButton cancel = new JButton("Cancel order");
    private final JButton sendBack = new JButton("Return products");
    private final JPanel facts = new JPanel(new BorderLayout(0, Ui.GAP));
    private final JTabbedPane tabs = new JTabbedPane();
    /** The order whose details are open, or null while the list is shown. */
    private Integer openOrder;
    private transient Order shown;

    OrdersScreen(OrderService service, ReturnService returns, Account account) {
        super(null);
        this.service = service;
        this.returns = returns;
        this.account = account;
        setLayout(cards);
        add(listPanel(), LIST);
        add(detailsPanel(), DETAILS);
    }

    private JPanel listPanel() {
        view.addActionListener(e -> view(orders.selected()));
        view.setEnabled(false);
        orders.onDoubleClick(this::view).onSelect(order -> view.setEnabled(order != null));
        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(Ui.title("My orders"), BorderLayout.NORTH);
        top.add(count, BorderLayout.CENTER);
        JPanel panel = new JPanel(new BorderLayout(0, Ui.GAP));
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(orders), BorderLayout.CENTER);
        panel.add(Ui.buttons(view), BorderLayout.SOUTH);
        return panel;
    }

    private JPanel detailsPanel() {
        JButton back = new JButton("Back to orders");
        back.addActionListener(e -> {
            openOrder = null;
            refresh();
        });
        cancel.addActionListener(e -> cancel());
        sendBack.addActionListener(e -> sendBack());
        JPanel navigation = new JPanel(new BorderLayout());
        navigation.add(back, BorderLayout.LINE_START);
        navigation.add(Ui.buttons(sendBack, cancel), BorderLayout.LINE_END);
        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(navigation, BorderLayout.NORTH);
        top.add(facts, BorderLayout.CENTER);
        JPanel panel = new JPanel(new BorderLayout(0, Ui.GAP));
        panel.add(top, BorderLayout.NORTH);
        panel.add(tabs, BorderLayout.CENTER);
        return panel;
    }

    /** The details appear the next time the screen is opened. */
    void showOrder(int orderId) {
        openOrder = orderId;
    }

    private void view(Order.Summary order) {
        if (order != null) {
            openOrder = order.id();
            refresh();
        }
    }

    @Override
    void refresh() {
        Integer wanted = openOrder;
        if (wanted == null) {
            cards.show(this, LIST);
            Ui.run(this, null, () -> service.all(account.id()), list -> {
                orders.show(list);
                count.setText(list.isEmpty() ? "You haven't placed an order yet."
                        : list.size() + (list.size() == 1 ? " order" : " orders"));
            });
            return;
        }
        Ui.run(this, null, () -> service.order(account.id(), wanted), order -> {
            // The customer may have gone back to the list in the meantime.
            if (wanted.equals(openOrder)) {
                show(order);
                cards.show(this, DETAILS);
            }
        });
    }

    private void cancel() {
        Order.Summary order = shown.summary();
        Object[] answers = {"Cancel order", "Keep order"};
        int answer = JOptionPane.showOptionDialog(this, Ui.wrap("Cancel order " + order.id() + "?\nYour payment of "
                        + Money.format(order.paidCents()) + " is voided. Coupons and gift cards can be used again."),
                "Cancel order", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, answers, answers[1]);
        if (answer == 0) {
            Ui.run(this, cancel, () -> {
                service.cancel(account.id(), order.id());
                return null;
            }, nothing -> refresh(), e -> {
                Ui.showError(this, e);
                refresh();
            });
        }
    }

    /** Asks which products to return and why. */
    private void sendBack() {
        Order order = shown;
        Map<Integer, JSpinner> quantities = new LinkedHashMap<>();
        Ui.Form form = new Ui.Form();
        for (Order.Line line : order.lines()) {
            if (line.returnable() > 0) {
                JSpinner quantity = new JSpinner(new SpinnerNumberModel(0, 0, line.returnable(), 1));
                quantities.put(line.lineNo(), quantity);
                form.add(Ui.plain(line.product() + " (" + line.variant() + "), up to " + line.returnable()), quantity);
            }
        }
        JTextField reason = new JTextField(28);
        form.add("Reason", reason);
        form.addWide(Ui.wrap("The seller inspects the products first. If the return is approved, you get back what you paid for them after discounts."));
        ActionDialog.open(this, "Return products of order " + order.summary().id(), form, "Request return", () -> {
            Map<Integer, Integer> units = new LinkedHashMap<>();
            quantities.forEach((lineNo, quantity) -> units.put(lineNo, Ui.value(quantity, "Enter how many products you want to return.")));
            String why = reason.getText();
            return () -> returns.request(account.id(), order.summary().id(), units, why);
        }, numbers -> tabs.setSelectedIndex(RETURNS_TAB));
        // After an error too: the units may have been returned from another window.
        refresh();
    }

    private void show(Order order) {
        shown = order;
        Order.Summary summary = order.summary();
        boolean cancelled = summary.status().equals("cancelled");
        cancel.setVisible(summary.canBeCancelled());
        cancel.setEnabled(true);
        sendBack.setVisible(order.canBeReturned());

        Ui.Form left = new Ui.Form();
        left.add("Placed", Ui.plain(Ui.dateTime(summary.placedAt())));
        left.add("Delivery", Ui.plain(order.delivery()));
        left.add("Billing address", Ui.plain(order.billingAddress()));
        left.add("Payment", Ui.plain(order.paymentMethod() + " · " + Ui.capitalize(order.paymentStatus())));
        Ui.Form right = new Ui.Form();
        right.add("Items", new JLabel(Money.format(summary.totalCents())));
        // A cancelled order gave its gift card amount back, so the difference isn't a discount any more.
        if (!cancelled && order.discountCents() > 0) {
            right.add(Ui.plain(order.coupons().isEmpty() ? "Discount" : "Discounts, including " + order.coupons()),
                    new JLabel("-" + Money.format(order.discountCents())));
        }
        if (order.giftCardCents() > 0) {
            right.add("Gift card", new JLabel("-" + Money.format(order.giftCardCents())));
        }
        right.add("Paid", new JLabel(Money.format(cancelled ? 0 : summary.paidCents())));
        if (order.refundedCents() > 0) {
            right.add("Refunded", new JLabel(Money.format(order.refundedCents())));
        }
        facts.removeAll();
        facts.add(Ui.title("Order " + summary.id() + " · " + Ui.capitalize(summary.status())), BorderLayout.NORTH);
        facts.add(top(left), BorderLayout.CENTER);
        facts.add(top(right), BorderLayout.LINE_END);
        facts.revalidate();
        facts.repaint();

        int tab = Math.max(0, tabs.getSelectedIndex());
        tabs.removeAll();
        tabs.addTab("Items", new JScrollPane(items(order.lines())));
        tabs.addTab("History", text(history(order.history(), ""), "No history."));
        tabs.addTab("Shipments (" + order.shipments().size() + ")", text(order.shipments().stream()
                .map(OrdersScreen::shipment).collect(Collectors.joining("\n\n")), cancelled ? "This order was cancelled." : "Not shipped yet."));
        tabs.addTab("Returns (" + order.returns().size() + ")", text(order.returns().stream()
                .map(ReturnsScreen::text).collect(Collectors.joining("\n\n")), cancelled ? "This order was cancelled."
                : order.canBeReturned() ? "You haven't returned anything." : "You can return products after the whole order has been delivered."));
        tabs.addTab("Invoice", invoice(order.invoice()));
        tabs.setSelectedIndex(tab);
    }

    private static JPanel top(JComponent component) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(component, BorderLayout.NORTH);
        return panel;
    }

    private static Grid<Order.Line> items(List<Order.Line> lines) {
        Grid<Order.Line> grid = new Grid<Order.Line>(Order.Line::lineNo)
                .text("Product", 190, Order.Line::product)
                .text("Variant", 100, Order.Line::variant)
                .text("Seller", 150, Order.Line::seller)
                .number("Quantity", 70, Order.Line::quantity)
                .money("Price", 110, Order.Line::priceCents)
                .money("Total", 110, Order.Line::totalCents);
        grid.show(lines);
        return grid;
    }

    private static String history(List<Order.Event> events, String indent) {
        return events.stream().map(e -> indent + Ui.dateTime(e.at()) + "   " + Ui.capitalize(e.status())
                + (e.detail().isEmpty() ? "" : " · " + e.detail())).collect(Collectors.joining("\n"));
    }

    static String shipment(Order.Shipment s) {
        return s.trackingCode() + " · " + s.carrier() + " · " + Ui.capitalize(s.status()) + "\n" + s.contents() + "\n"
                + history(s.events(), "    ");
    }

    private static JComponent text(String text, String empty) {
        JTextArea area = Ui.text(text.isEmpty() ? empty : text);
        area.setBorder(Ui.padding(Ui.GAP));
        area.setCaretPosition(0);
        JScrollPane pane = new JScrollPane(area);
        pane.setBorder(BorderFactory.createEmptyBorder());
        return pane;
    }

    private static JComponent invoice(Order.Invoice invoice) {
        if (invoice == null) {
            return text("", "No invoice.");
        }
        Grid<Order.InvoiceLine> grid = new Grid<Order.InvoiceLine>(Order.InvoiceLine::lineNo)
                .text("Product", 220, Order.InvoiceLine::product)
                .money("Amount", 110, Order.InvoiceLine::amountCents)
                .text("Tax", 120, l -> l.taxName() == null ? "None" : l.taxName() + " " + l.taxRate().stripTrailingZeros().toPlainString() + "%")
                .money("Tax included", 110, Order.InvoiceLine::taxCents);
        grid.show(invoice.lines());
        long total = invoice.lines().stream().mapToLong(Order.InvoiceLine::amountCents).sum();
        long tax = invoice.lines().stream().mapToLong(Order.InvoiceLine::taxCents).sum();
        JPanel panel = new JPanel(new BorderLayout(0, Ui.GAP));
        panel.setBorder(Ui.padding(Ui.GAP));
        panel.add(new JLabel("Invoice " + invoice.id() + " · " + Ui.date(invoice.issuedAt())), BorderLayout.NORTH);
        panel.add(new JScrollPane(grid), BorderLayout.CENTER);
        panel.add(new JLabel("Total before discounts " + Money.format(total) + ", including " + Money.format(tax) + " tax"),
                BorderLayout.SOUTH);
        return panel;
    }
}
