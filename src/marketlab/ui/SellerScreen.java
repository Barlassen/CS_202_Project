package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.List;
import java.util.Vector;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.SellerService;

/** A staff screen about one seller, who is chosen at the top. */
abstract class SellerScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient SellerService sellers;
    final transient Account account;
    private final JComboBox<Option<Integer>> seller = new JComboBox<>();
    private final JLabel noSeller = new JLabel("You aren't assigned to a seller.");
    private JComponent content;
    private boolean loading;

    SellerScreen(String title, SellerService sellers, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.sellers = sellers;
        this.account = account;

        Ui.noHtml(seller.getRenderer());
        seller.addActionListener(e -> {
            if (!loading) {
                showChosen();
            }
        });
        JLabel sellerLabel = new JLabel("Seller");
        sellerLabel.setLabelFor(seller);
        noSeller.setVisible(false);
        JPanel top = new JPanel(new BorderLayout());
        top.add(Ui.title(title), BorderLayout.LINE_START);
        top.add(Ui.row(FlowLayout.TRAILING, sellerLabel, seller), BorderLayout.LINE_END);
        top.add(noSeller, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
    }

    final void setContent(JComponent component) {
        content = component;
        content.setVisible(false);
        add(content, BorderLayout.CENTER);
    }

    /** Loads the records of this seller. Called when the screen is opened and when another seller is chosen. */
    abstract void showSeller(int sellerId);

    @Override
    final void refresh() {
        Ui.run(this, null, () -> sellers.ofStaff(account.id()), this::show);
    }

    private void show(List<Option<Integer>> list) {
        loading = true;
        Option<Integer> before = seller.getItemAt(seller.getSelectedIndex());
        seller.setModel(new DefaultComboBoxModel<>(new Vector<>(list)));
        if (list.contains(before)) {
            seller.setSelectedItem(before);
        }
        seller.setEnabled(list.size() > 1);
        loading = false;
        showChosen();
    }

    private void showChosen() {
        Option<Integer> chosen = seller.getItemAt(seller.getSelectedIndex());
        noSeller.setVisible(chosen == null);
        content.setVisible(chosen != null);
        if (chosen != null) {
            showSeller(chosen.id());
        }
    }
}
