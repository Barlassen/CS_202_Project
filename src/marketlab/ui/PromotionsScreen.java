package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.crud.Row;
import marketlab.service.Account;
import marketlab.service.SellerService;

/** The promotions of one seller, and the coupons of the selected promotion below them. */
final class PromotionsScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;

    private final transient CrudService records;
    private final JPanel promotionArea = new JPanel(new BorderLayout());
    private final JPanel couponArea = new JPanel(new BorderLayout(0, Ui.GAP));
    private CrudPanel promotions;
    private CrudPanel coupons;
    private Integer shownSeller;
    private Object shownPromotion;

    PromotionsScreen(SellerService sellers, CrudService records, Account account) {
        super("Promotions", sellers, account);
        this.records = records;
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, promotionArea, couponArea);
        split.setResizeWeight(0.5);
        split.setDividerLocation(260);
        split.setBorder(BorderFactory.createEmptyBorder());
        setContent(split);
    }

    @Override
    void showSeller(int sellerId) {
        if (shownSeller == null || shownSeller != sellerId) {
            shownSeller = sellerId;
            promotions = new CrudPanel(records, Definitions.promotions(sellerId));
            promotions.onSelect(this::showCoupons);
            replace(promotionArea, promotions);
            showCoupons(null);
        }
        promotions.refresh();
    }

    private void showCoupons(Row promotion) {
        if (promotion == null) {
            shownPromotion = null;
            replace(couponArea, new JLabel("Select a promotion to see its coupons."));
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
