package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.IntConsumer;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import marketlab.crud.CrudService;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.CartLine;
import marketlab.service.CartService;
import marketlab.service.Checkout;
import marketlab.service.CheckoutService;
import marketlab.service.Money;

/** The customer's cart with current prices. */
final class CartScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient CartService cart;
    private final transient Account account;
    private final Grid<CartLine> lines = new Grid<>(CartLine::listingId)
            .text("Product", 170, CartLine::product)
            .text("Variant", 90, CartLine::variant)
            .text("Seller", 130, CartLine::seller)
            .money("Price", 100, CartLine::priceCents)
            .number("Quantity", 70, CartLine::quantity)
            .money("Total", 110, CartLine::totalCents)
            .text("Note", 110, CartLine::problem);
    private final JSpinner quantity = Ui.quantity();
    private final JButton change = new JButton("Change quantity");
    private final JButton remove = new JButton("Remove");
    private final JLabel total = new JLabel();
    private final JButton order = new JButton("Place order");

    CartScreen(CartService cart, CheckoutService checkout, CrudService records, Account account, Runnable openCatalog,
               IntConsumer openOrder) {
        super(new BorderLayout(0, Ui.GAP));
        this.cart = cart;
        this.account = account;

        JButton shop = new JButton("Continue shopping");
        shop.addActionListener(e -> openCatalog.run());
        JPanel top = new JPanel(new BorderLayout());
        top.add(Ui.title("Cart"), BorderLayout.LINE_START);
        top.add(shop, BorderLayout.LINE_END);

        lines.onSelect(line -> {
            change.setEnabled(line != null);
            remove.setEnabled(line != null);
            quantity.setEnabled(line != null);
            if (line != null) {
                quantity.setValue(line.quantity());
            }
        });
        change.addActionListener(e -> change());
        remove.addActionListener(e -> {
            CartLine line = lines.selected();
            if (line != null) {
                update(remove, () -> {
                    cart.remove(account.id(), line.listingId());
                    return null;
                });
            }
        });

        JLabel quantityLabel = new JLabel("Quantity");
        quantityLabel.setLabelFor(quantity);
        total.setFont(total.getFont().deriveFont(Font.BOLD, total.getFont().getSize2D() * 1.2f));
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(Ui.row(FlowLayout.LEADING, quantityLabel, quantity, change, remove), BorderLayout.LINE_START);
        bottom.add(Ui.buttons(total, order), BorderLayout.LINE_END);
        order.addActionListener(e -> CheckoutDialog.open(this, order, checkout, records, account,
                result -> placed(result, openOrder)));

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(lines), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        show(List.of());
    }

    private void change() {
        CartLine line = lines.selected();
        if (line == null) {
            return;
        }
        int amount;
        try {
            amount = Ui.value(quantity);
        } catch (UserException e) {
            Ui.showError(this, e);
            return;
        }
        update(change, () -> {
            cart.changeQuantity(account.id(), line.listingId(), amount);
            return null;
        });
    }

    /** The list is loaded again after an error too, because stock or prices may have changed. */
    private void update(JButton button, Callable<Void> work) {
        Ui.run(this, button, work, nothing -> refresh(), e -> {
            Ui.showError(this, e);
            refresh();
        });
    }

    @Override
    void refresh() {
        Ui.run(this, null, () -> cart.lines(account.id()), this::show);
    }

    private void placed(Checkout.Placed result, IntConsumer openOrder) {
        refresh();
        Object[] answers = {"View order", "Close"};
        int answer = JOptionPane.showOptionDialog(this, Ui.wrap("Order " + result.orderId() + " is placed. You paid "
                        + Money.format(result.paidCents()) + (result.giftCardCents() == 0 ? ""
                        : " and " + Money.format(result.giftCardCents()) + " with gift cards") + "."), "Order placed", JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE, null, answers, answers[0]);
        if (answer == 0) {
            openOrder.accept(result.orderId());
        }
    }

    private void show(List<CartLine> list) {
        lines.show(list);
        boolean problem = list.stream().anyMatch(line -> !line.problem().isEmpty());
        order.setEnabled(!list.isEmpty() && !problem);
        order.setToolTipText(problem ? "Change or remove the lines with a note first." : null);
        total.setText(list.isEmpty() ? "Your cart is empty."
                : "Total " + Money.format(list.stream().mapToLong(CartLine::totalCents).sum()));
    }
}
