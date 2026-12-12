package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.ActionListener;
import java.sql.SQLException;
import java.util.List;
import java.util.Vector;
import java.util.function.Consumer;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.crud.TableDef;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.Checkout;
import marketlab.service.CheckoutService;
import marketlab.service.Money;
import marketlab.service.Option;

/** Delivery, billing and payment for the current cart. */
final class CheckoutDialog extends JDialog {
    private static final long serialVersionUID = 1L;

    private final transient CheckoutService checkout;
    private final transient CrudService records;
    private final transient Account account;
    private final JRadioButton ship = new JRadioButton("Deliver to an address", true);
    private final JRadioButton pickUp = new JRadioButton("Collect at a pickup point");
    private final JComboBox<Option<Integer>> shippingAddress = choices();
    private final JComboBox<Option<Integer>> pickupPoint = choices();
    private final JComboBox<Option<Integer>> billingAddress = choices();
    private final JComboBox<Option<Integer>> paymentMethod = choices();
    private final JTextField coupon = new JTextField(16);
    private final JTextField giftCard = new JTextField(16);
    private final JButton addCoupon = new JButton("Add coupon");
    private final JButton addGiftCard = new JButton("Add gift card");
    private final JPanel summary = new JPanel(new BorderLayout());
    private final JButton order = new JButton("Place order");
    private transient Checkout current;

    /** Loads the choices and opens the dialog. The result is passed to placed after a successful order. */
    static void open(Component parent, JButton button, CheckoutService checkout, CrudService records, Account account,
                     Consumer<Checkout.Placed> placed) {
        Ui.run(parent, button, () -> checkout.prepare(account.id()), prepared -> {
            CheckoutDialog dialog = new CheckoutDialog(Ui.windowOf(parent), checkout, records, account, placed);
            dialog.show(prepared);
            dialog.setLocationRelativeTo(parent);
            dialog.setVisible(true);
        });
    }

    private CheckoutDialog(Window owner, CheckoutService checkout, CrudService records, Account account,
                           Consumer<Checkout.Placed> placed) {
        super(owner, "Place order", ModalityType.APPLICATION_MODAL);
        this.checkout = checkout;
        this.records = records;
        this.account = account;

        ButtonGroup delivery = new ButtonGroup();
        delivery.add(ship);
        delivery.add(pickUp);
        ship.addActionListener(e -> updateDelivery());
        pickUp.addActionListener(e -> updateDelivery());

        JButton newAddress = new JButton("New address");
        newAddress.addActionListener(e -> add(newAddress, Definitions.addresses(account.id()), shippingAddress));
        JButton newMethod = new JButton("New payment method");
        newMethod.addActionListener(e -> add(newMethod, Definitions.paymentMethods(account.id()), paymentMethod));

        // With an action of its own, Enter adds the code instead of placing the order.
        ActionListener useCoupon = e -> use(addCoupon, coupon, checkout::addCoupon);
        coupon.addActionListener(useCoupon);
        addCoupon.addActionListener(useCoupon);
        ActionListener useGiftCard = e -> use(addGiftCard, giftCard, checkout::addGiftCard);
        giftCard.addActionListener(useGiftCard);
        addGiftCard.addActionListener(useGiftCard);

        Ui.Form form = new Ui.Form();
        form.add(ship, shippingAddress).add(pickUp, pickupPoint).add("Billing address", billingAddress)
                .addWide(Ui.buttons(newAddress))
                .add("Payment method", paymentMethod).addWide(Ui.buttons(newMethod))
                .add("Coupon code", code(coupon, addCoupon)).add("Gift card code", code(giftCard, addGiftCard))
                .addWide(new JSeparator())
                .addWide(summary)
                .addWide(new JLabel("This is a demo payment. No money is charged."));

        order.addActionListener(e -> place(placed));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setBorder(Ui.padding(16));
        body.add(form, BorderLayout.CENTER);
        body.add(Ui.buttons(cancel, order), BorderLayout.SOUTH);
        setContentPane(body);
        getRootPane().setDefaultButton(order);
    }

    private static JComboBox<Option<Integer>> choices() {
        JComboBox<Option<Integer>> list = new JComboBox<>();
        Ui.noHtml(list.getRenderer());
        return list;
    }

    private void show(Checkout loaded) {
        current = loaded;
        fill(shippingAddress, loaded.addresses(), "No address yet");
        fill(billingAddress, loaded.addresses(), "No address yet");
        fill(pickupPoint, loaded.pickupPoints(), "No pickup points");
        fill(paymentMethod, loaded.paymentMethods(), "No payment method yet");
        summary.removeAll();
        summary.add(summary(loaded.price()), BorderLayout.CENTER);
        updateDelivery();
        pack();
    }

    private JPanel summary(Checkout.Price price) {
        Ui.Form form = new Ui.Form();
        form.add("Items", new JLabel(Money.format(price.totalCents())));
        if (price.loyaltyCents() > 0) {
            form.add(Ui.plain("Loyalty discount (" + price.tier() + ", " + price.loyaltyPercent() + "%)"), minus(price.loyaltyCents()));
        }
        for (Checkout.Coupon used : price.coupons()) {
            form.add(Ui.plain("Coupon " + used.code() + " (" + used.seller() + ", " + used.percent() + "%)"),
                    removable(used.cents(), used.code()));
        }
        for (Checkout.GiftCard used : price.giftCards()) {
            form.add(Ui.plain("Gift card " + used.code()), removable(used.cents(), used.code()));
        }
        JLabel pay = new JLabel(Money.format(price.payCents()));
        pay.setFont(pay.getFont().deriveFont(Font.BOLD, pay.getFont().getSize2D() * 1.2f));
        return form.add("To pay", pay);
    }

    private static JLabel minus(long cents) {
        return new JLabel("-" + Money.format(cents));
    }

    private JPanel removable(long cents, String code) {
        JButton remove = new JButton("Remove");
        remove.getAccessibleContext().setAccessibleName("Remove " + code);
        remove.addActionListener(e -> Ui.run(this, remove, () -> checkout.remove(account.id(), current.price(), code), this::show));
        return code(minus(cents), remove);
    }

    private static JPanel code(JComponent field, JButton button) {
        JPanel panel = new JPanel(new BorderLayout(Ui.GAP, 0));
        panel.add(field, BorderLayout.CENTER);
        panel.add(button, BorderLayout.LINE_END);
        return panel;
    }

    private interface CodeAction {
        Checkout add(int customerId, Checkout.Price before, String code) throws SQLException;
    }

    private void use(JButton button, JTextField field, CodeAction action) {
        Ui.run(this, button, () -> action.add(account.id(), current.price(), field.getText()), loaded -> {
            field.setText("");
            show(loaded);
        });
    }

    private static void fill(JComboBox<Option<Integer>> list, List<Option<Integer>> options, String empty) {
        Integer chosen = chosen(list);
        list.setModel(new DefaultComboBoxModel<>(new Vector<>(options.isEmpty() ? List.of(new Option<>(null, empty)) : options)));
        choose(list, chosen);
    }

    private static Integer chosen(JComboBox<Option<Integer>> list) {
        Option<Integer> option = list.getItemAt(list.getSelectedIndex());
        return option == null ? null : option.id();
    }

    private static void choose(JComboBox<Option<Integer>> list, Object id) {
        for (int i = 0; id != null && i < list.getItemCount(); i++) {
            if (id.equals(list.getItemAt(i).id())) {
                list.setSelectedIndex(i);
            }
        }
    }

    private void updateDelivery() {
        shippingAddress.setEnabled(ship.isSelected());
        pickupPoint.setEnabled(pickUp.isSelected());
    }

    /** Adds a record without leaving the order and selects it in the list. */
    private void add(JButton button, TableDef def, JComboBox<Option<Integer>> list) {
        RecordDialog.open(this, button, records, def, null, key ->
                Ui.run(this, button, () -> checkout.reload(account.id(), current.price()), loaded -> {
                    show(loaded);
                    choose(list, key.values().iterator().next());
                }));
    }

    private void place(Consumer<Checkout.Placed> placed) {
        if (!coupon.getText().isBlank() || !giftCard.getText().isBlank()) {
            Ui.showError(this, new UserException("You typed a code but didn't add it. Add the code or clear the field."));
            return;
        }
        Checkout.Request request = new Checkout.Request(chosen(billingAddress),
                ship.isSelected() ? chosen(shippingAddress) : null, pickUp.isSelected() ? chosen(pickupPoint) : null,
                chosen(paymentMethod), current.price());
        Ui.run(this, order, () -> checkout.place(account.id(), request), result -> {
            dispose();
            placed.accept(result);
        }, problem -> {
            Ui.showError(this, problem);
            // Prices, stock or saved records may have changed in the meantime.
            Ui.run(this, order, () -> checkout.reload(account.id(), current.price()), this::show);
        });
    }
}
