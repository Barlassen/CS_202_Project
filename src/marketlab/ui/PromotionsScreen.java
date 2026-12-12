package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.List;
import java.util.Vector;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.crud.Row;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.SellerService;

/** The promotions of one seller, and the coupons of the selected promotion below them. */
final class PromotionsScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient SellerService sellers;
    private final transient CrudService records;
    private final transient Account account;
    private final JComboBox<Option<Integer>> seller = new JComboBox<>();
    private final JPanel promotionArea = new JPanel(new BorderLayout());
    private final JPanel couponArea = new JPanel(new BorderLayout(0, Ui.GAP));
    private CrudPanel promotions;
    private CrudPanel coupons;
    private Integer shownSeller;
    private Object shownPromotion;
    private boolean loading;

    PromotionsScreen(SellerService sellers, CrudService records, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.sellers = sellers;
        this.records = records;
        this.account = account;

        Ui.noHtml(seller.getRenderer());
        seller.addActionListener(e -> {
            if (!loading) {
                showSeller();
            }
        });
        JLabel sellerLabel = new JLabel("Seller");
        sellerLabel.setLabelFor(seller);
        JPanel top = new JPanel(new BorderLayout());
        top.add(Ui.title("Promotions"), BorderLayout.LINE_START);
        top.add(Ui.row(FlowLayout.TRAILING, sellerLabel, seller), BorderLayout.LINE_END);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, promotionArea, couponArea);
        split.setResizeWeight(0.5);
        split.setDividerLocation(260);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(top, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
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
        showSeller();
    }

    private void showSeller() {
        Option<Integer> chosen = seller.getItemAt(seller.getSelectedIndex());
        if (chosen == null) {
            shownSeller = null;
            replace(promotionArea, new JLabel("You aren't assigned to a seller."));
            showCoupons(null);
            return;
        }
        if (!chosen.id().equals(shownSeller)) {
            shownSeller = chosen.id();
            promotions = new CrudPanel(records, Definitions.promotions(chosen.id()));
            promotions.onSelect(this::showCoupons);
            replace(promotionArea, promotions);
            showCoupons(null);
        }
        promotions.refresh();
    }

    private void showCoupons(Row promotion) {
        if (promotion == null) {
            shownPromotion = null;
            replace(couponArea, new JLabel(shownSeller == null ? "" : "Select a promotion to see its coupons."));
            return;
        }
        Object id = promotion.key().get("promotion_id");
        if (!id.equals(shownPromotion)) {
            shownPromotion = id;
            coupons = new CrudPanel(records, Definitions.coupons((Integer) id));
            replace(couponArea, coupons);
            couponArea.add(Ui.plain("Coupons of " + promotion.values().get("name")), BorderLayout.NORTH);
        }
        coupons.refresh();
    }

    private static void replace(JPanel area, Component content) {
        area.removeAll();
        area.add(content, content instanceof JLabel ? BorderLayout.NORTH : BorderLayout.CENTER);
        area.revalidate();
        area.repaint();
    }
}
