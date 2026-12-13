package marketlab.service;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;

/**
 * Figures about the whole marketplace. Sales are counted at the price in the order, before coupons, loyalty
 * discounts and gift cards, which is also what sellers are paid for. Cancelled orders don't count.
 * A return belongs to the period of its order, so that more is never returned than was sold.
 */
public final class ReportService {

    public record SellerSales(int sellerId, String seller, int orders, long units, long soldCents, long returnedCents, long commissionCents) {
        public long netCents() {
            return soldCents - returnedCents;
        }

        public long earnedCents() {
            return netCents() - commissionCents;
        }
    }

    public record ProductSales(int productId, String product, String category, long units, long returned, long netCents) {
        public long netUnits() {
            return units - returned;
        }
    }

    public record LowStock(String product, String seller, String warehouse, int available, int reorderPoint, long onOrder) {
    }

    /** The rate is the approved part of the delivered units, or null when nothing was delivered. */
    public record ProductReturns(int productId, String product, long delivered, long approved, long rejected, long waiting, BigDecimal ratePercent) {
    }

    public record Refunds(int requests, long refundedCents) {
    }

    /** The lines of orders that count, with the units that came back. Its two values are the number of days or null. */
    private static final String SOLD = """
            sold AS (
              SELECT o.order_id, o.status, ol.line_no, l.seller_id, v.product_id, ol.quantity, ol.unit_price_cents::bigint AS price,
                     COALESCE((SELECT SUM(rl.quantity) FROM return_lines rl JOIN return_requests r USING (return_id, order_id)
                               WHERE rl.order_id = ol.order_id AND rl.line_no = ol.line_no AND r.status = 'approved'), 0) AS returned
              FROM orders o JOIN order_lines ol USING (order_id) JOIN listings l USING (listing_id) JOIN variants v USING (variant_id)
              WHERE o.status <> 'cancelled' AND (?::int IS NULL OR o.placed_at >= LOCALTIMESTAMP - make_interval(days => ?::int)))
            """;

    private final Db db;

    public ReportService(Db db) {
        this.db = db;
    }

    /** Every seller, also those without a sale. The commission is taken from what wasn't returned. */
    public List<SellerSales> sellers(Integer days) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new SellerSales(r.getInt(1), r.getString(2), r.getInt(3), r.getLong(4), r.getLong(5),
                r.getLong(6), r.getLong(7)), "WITH " + SOLD + """
                SELECT s.seller_id, s.name, COUNT(DISTINCT x.order_id), COALESCE(SUM(x.quantity), 0), COALESCE(SUM(x.quantity * x.price), 0),
                       COALESCE(SUM(x.returned * x.price), 0),
                       ROUND(COALESCE(SUM((x.quantity - x.returned) * x.price), 0) * p.rate_percent / 100)
                FROM seller_organizations s JOIN commission_plans p USING (plan_id) LEFT JOIN sold x USING (seller_id)
                GROUP BY s.seller_id, s.name, p.rate_percent
                ORDER BY SUM((x.quantity - x.returned) * x.price) DESC NULLS LAST, s.name, s.seller_id""", days, days));
    }

    /** The products that were sold, the most sold first. Returned units don't count. */
    public List<ProductSales> products(Integer days) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new ProductSales(r.getInt(1), r.getString(2), r.getString(3), r.getLong(4), r.getLong(5), r.getLong(6)),
                "WITH " + SOLD + """
                SELECT p.product_id, p.name, g.name, SUM(x.quantity), SUM(x.returned), SUM((x.quantity - x.returned) * x.price)
                FROM sold x JOIN products p USING (product_id) JOIN categories g USING (category_id)
                GROUP BY p.product_id, p.name, g.name
                ORDER BY SUM(x.quantity - x.returned) DESC, SUM((x.quantity - x.returned) * x.price) DESC, p.name, p.product_id""", days, days));
    }

    /** Stock at or below its reorder point, as it is now. What is furthest below comes first. */
    public List<LowStock> lowStock() throws SQLException {
        return db.read(c -> Rows.list(c, r -> new LowStock(r.getString(1), r.getString(2), r.getString(3), r.getInt(4), r.getInt(5), r.getLong(6)), """
                SELECT p.name || ' (' || v.variant_name || ')', s.name, w.name, sp.available_qty, sp.reorder_point,
                       (SELECT COALESCE(SUM(pl.quantity - COALESCE((SELECT SUM(g.received_qty) FROM goods_receipt_lines g
                                WHERE g.purchase_order_id = pl.purchase_order_id AND g.line_no = pl.line_no), 0)), 0)
                        FROM purchase_orders po JOIN purchase_order_lines pl USING (purchase_order_id) JOIN suppliers u USING (supplier_id)
                        WHERE po.status <> 'cancelled' AND u.seller_id = sp.seller_id AND pl.variant_id = sp.variant_id
                          AND po.warehouse_id = sp.warehouse_id)
                FROM stock_positions sp JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                JOIN seller_organizations s USING (seller_id) JOIN warehouses w USING (warehouse_id)
                WHERE sp.available_qty <= sp.reorder_point
                ORDER BY sp.available_qty - sp.reorder_point, p.name, v.variant_name, s.name, w.name"""));
    }

    /** The products that customers wanted to return, the most returned first. */
    public List<ProductReturns> returns(Integer days) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new ProductReturns(r.getInt(1), r.getString(2), r.getLong(3), r.getLong(4), r.getLong(5),
                r.getLong(6), r.getBigDecimal(7)), "WITH " + SOLD + """
                , asked AS (
                  SELECT x.product_id, SUM(rl.quantity) FILTER (WHERE r.status = 'rejected') AS rejected,
                         SUM(rl.quantity) FILTER (WHERE r.status = 'requested') AS waiting
                  FROM sold x JOIN return_lines rl USING (order_id, line_no) JOIN return_requests r USING (return_id, order_id)
                  GROUP BY x.product_id),
                delivered AS (
                  SELECT product_id, SUM(quantity) FILTER (WHERE status = 'delivered') AS units, SUM(returned) AS returned
                  FROM sold GROUP BY product_id)
                SELECT p.product_id, p.name, COALESCE(d.units, 0), d.returned, COALESCE(a.rejected, 0), COALESCE(a.waiting, 0),
                       ROUND(100 * d.returned / NULLIF(d.units, 0), 1)
                FROM asked a JOIN delivered d USING (product_id) JOIN products p USING (product_id)
                ORDER BY d.returned DESC, COALESCE(a.waiting, 0) DESC, p.name, p.product_id""", days, days));
    }

    /** What was paid back for the returns of the period, to the payment method or as a new gift card. */
    public Refunds refunds(Integer days) throws SQLException {
        return db.read(c -> Rows.first(c, r -> new Refunds(r.getInt(1), r.getLong(2)), """
                SELECT COUNT(*), COALESCE(SUM(
                         (SELECT COALESCE(SUM(t.amount_cents), 0) FROM payment_transactions t
                          WHERE t.return_id = r.return_id AND t.kind = 'refund' AND t.status = 'approved')
                         + (SELECT COALESCE(SUM(g.initial_cents), 0) FROM gift_cards g WHERE starts_with(g.code,\s""" + ReturnService.CODE_PREFIX + """
                ))), 0)
                FROM return_requests r JOIN orders o USING (order_id)
                WHERE ?::int IS NULL OR o.placed_at >= LOCALTIMESTAMP - make_interval(days => ?::int)""", days, days));
    }
}
