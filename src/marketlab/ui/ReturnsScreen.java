package marketlab.ui;

import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import marketlab.service.Account;
import marketlab.service.Money;
import marketlab.service.Return;
import marketlab.service.ReturnService;
import marketlab.service.SellerService;

/** The returns of a seller's products: staff inspect them, then approve or reject them. */
final class ReturnsScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;

    private final transient ReturnService service;
    private final Grid<Return> returns = new Grid<>(Return::id)
            .number("Return", 55, Return::id)
            .number("Order", 55, Return::orderId)
            .text("Requested", 120, r -> Ui.dateTime(r.requestedAt()))
            .text("Customer", 120, Return::customer)
            .text("Products", 260, Return::contents)
            .text("Status", 90, r -> Ui.capitalize(r.status()))
            .money("Refund", 110, r -> r.status().equals("approved") ? r.refund().totalCents() : null);
    private final JTextArea details = Ui.text("");
    private final JButton inspect = new JButton("Inspect");
    private final JButton reject = new JButton("Reject");
    private final JButton approve = new JButton("Approve");
    private int seller;

    ReturnsScreen(ReturnService service, SellerService sellers, Account account) {
        super("Returns", sellers, account);
        this.service = service;

        returns.onSelect(this::showDetails);
        inspect.addActionListener(e -> inspect(returns.selected()));
        reject.addActionListener(e -> reject(returns.selected()));
        approve.addActionListener(e -> approve(returns.selected()));
        showDetails(null);

        details.setBorder(Ui.padding(Ui.GAP));
        JScrollPane detailsPane = new JScrollPane(details);
        detailsPane.setBorder(BorderFactory.createEmptyBorder());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(returns), detailsPane);
        split.setResizeWeight(0.7);
        split.setDividerLocation(350);
        split.setBorder(BorderFactory.createEmptyBorder());
        JPanel content = new JPanel(new BorderLayout(0, Ui.GAP));
        content.add(split, BorderLayout.CENTER);
        content.add(Ui.buttons(inspect, reject, approve), BorderLayout.SOUTH);
        setContent(content);
    }

    @Override
    void showSeller(int sellerId) {
        seller = sellerId;
        Ui.run(this, null, () -> service.ofSeller(account.id(), sellerId), list -> {
            // Another seller may have been chosen while this one was loading.
            if (seller == sellerId) {
                returns.show(list);
            }
        });
    }

    private void showDetails(Return chosen) {
        boolean open = chosen != null && chosen.open();
        inspect.setEnabled(open);
        reject.setEnabled(open);
        approve.setEnabled(open && chosen.inspected());
        details.setText(chosen == null ? "Select a return to see its reason and inspections."
                : text(chosen) + (open && !chosen.inspected() ? "\n\nInspect the products before you approve this return." : ""));
        details.setCaretPosition(0);
    }

    /** Customers see the same text. */
    static String text(Return r) {
        List<String> lines = new ArrayList<>();
        lines.add("Return " + r.id() + " · " + Ui.capitalize(r.status()));
        lines.add(r.contents());
        lines.add("Reason: " + r.reason());
        lines.add("    " + Ui.dateTime(r.requestedAt()) + "   Requested");
        if (r.inspected()) {
            lines.add(r.inspections().stream().map(i -> "    " + Ui.dateTime(i.at()) + "   Inspected · " + i.detail())
                    .collect(Collectors.joining("\n")));
        }
        if (r.refund().totalCents() > 0) {
            lines.add("Refund: " + text(r.refund()));
        }
        return String.join("\n", lines);
    }

    private static String text(Return.Refund refund) {
        String card = Money.format(refund.cardCents()) + " to the payment method";
        String giftCard = Money.format(refund.giftCardCents()) + " as a new gift card";
        if (refund.giftCardCents() == 0) {
            return card;
        }
        return refund.cardCents() == 0 ? giftCard : card + " and " + giftCard;
    }

    private void inspect(Return chosen) {
        JTextField condition = new JTextField(28);
        Ui.Form form = new Ui.Form();
        form.add("Products", Ui.plain(chosen.contents())).add("Condition", condition);
        int sellerId = seller;
        ActionDialog.open(this, "Inspect return " + chosen.id(), form, "Save inspection", () -> {
            String text = condition.getText();
            return () -> {
                service.inspect(account.id(), sellerId, chosen.id(), text);
                return null;
            };
        }, nothing -> { });
        showSeller(sellerId);
    }

    private void reject(Return chosen) {
        JTextField reason = new JTextField(28);
        Ui.Form form = new Ui.Form();
        form.add("Products", Ui.plain(chosen.contents())).add("Message to the customer", reason);
        int sellerId = seller;
        ActionDialog.open(this, "Reject return " + chosen.id(), form, "Reject return", () -> {
            String text = reason.getText();
            return () -> {
                service.reject(account.id(), sellerId, chosen.id(), text);
                return null;
            };
        }, nothing -> { });
        showSeller(sellerId);
    }

    private void approve(Return chosen) {
        int sellerId = seller;
        Ui.run(this, approve, () -> service.refund(account.id(), sellerId, chosen.id()), refund -> {
            JCheckBox restock = new JCheckBox("Put the products back into stock");
            Ui.Form form = new Ui.Form();
            form.add("Products", Ui.plain(chosen.contents()))
                    .add("Condition", Ui.plain(chosen.inspections().get(chosen.inspections().size() - 1).detail()))
                    .add("Refund", Ui.plain(text(refund)))
                    .addWide(restock);
            ActionDialog.open(this, "Approve return " + chosen.id(), form, "Approve and refund", () -> {
                boolean putBack = restock.isSelected();
                return () -> {
                    service.approve(account.id(), sellerId, chosen.id(), putBack, refund);
                    return null;
                };
            }, nothing -> { });
            showSeller(sellerId);
        }, e -> {
            Ui.showError(this, e);
            showSeller(sellerId);
        });
    }
}
