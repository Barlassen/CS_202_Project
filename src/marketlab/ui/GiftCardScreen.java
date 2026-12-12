package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.GiftCard;
import marketlab.service.GiftCardService;
import marketlab.service.Money;

/** The gift cards a customer bought, with their balance. */
final class GiftCardScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient GiftCardService service;
    private final transient Account account;
    private final Grid<GiftCard> cards = new Grid<>(GiftCard::id)
            .text("Code", 220, GiftCard::code)
            .money("Amount", 120, GiftCard::initialCents)
            .money("Used", 120, GiftCard::usedCents)
            .money("Balance", 120, GiftCard::balanceCents);
    private final JLabel hint = new JLabel();
    private final JButton copy = new JButton("Copy code");
    private final JButton buy = new JButton("Buy gift card");

    GiftCardScreen(GiftCardService service, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.account = account;

        cards.onSelect(card -> copy.setEnabled(card != null));
        copy.setEnabled(false);
        copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(cards.selected().code()), null));
        buy.addActionListener(e -> buy());

        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(Ui.title("Gift cards"), BorderLayout.NORTH);
        top.add(hint, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(cards), BorderLayout.CENTER);
        add(Ui.buttons(copy, buy), BorderLayout.SOUTH);
    }

    @Override
    void refresh() {
        Ui.run(this, null, () -> service.all(account.id()), list -> {
            cards.show(list);
            hint.setText(list.isEmpty() ? "You haven't bought a gift card yet."
                    : "Enter the code when you place an order, or give it to someone else.");
        });
    }

    private void buy() {
        JSpinner amount = new JSpinner(new SpinnerNumberModel(500, GiftCardService.MIN_CENTS / 100, GiftCardService.MAX_CENTS / 100, 50));
        Ui.Form form = new Ui.Form();
        form.add("Amount (TRY)", amount).addWide(new JLabel("This is a demo payment. No money is charged."));
        Object[] answers = {"Buy gift card", "Cancel"};
        int answer = JOptionPane.showOptionDialog(this, form, "Buy gift card", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, answers, answers[0]);
        if (answer != 0) {
            return;
        }
        int lira;
        try {
            lira = Ui.value(amount, "Enter a whole amount between " + GiftCardService.MIN_CENTS / 100 + " and "
                    + GiftCardService.MAX_CENTS / 100 + ".");
        } catch (UserException e) {
            Ui.showError(this, e);
            return;
        }
        Ui.run(this, buy, () -> service.buy(account.id(), lira * 100), card -> {
            refresh();
            JOptionPane.showMessageDialog(this, Ui.wrap("Your gift card of " + Money.format(card.initialCents())
                    + " is ready.\nCode: " + card.code()), "Gift card", JOptionPane.INFORMATION_MESSAGE);
        });
    }
}
