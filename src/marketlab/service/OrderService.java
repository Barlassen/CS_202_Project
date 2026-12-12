package marketlab.service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** A customer's own orders and their cancellation. */
public final class OrderService {

    private static final String SUMMARY = """
            SELECT o.order_id, o.placed_at, o.status,
                   (SELECT SUM(quantity) FROM order_lines l WHERE l.order_id = o.order_id),
                   o.total_cents, p.amount_cents
            FROM orders o JOIN payments p USING (order_id)""";

    private final Db db;

    public OrderService(Db db) {
        this.db = db;
    }

    public List<Order.Summary> all(int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, OrderService::summary,
                SUMMARY + " WHERE o.customer_id = ? ORDER BY o.placed_at DESC, o.order_id DESC", customerId));
    }

    private static Order.Summary summary(ResultSet r) throws SQLException {
        return new Order.Summary(r.getInt(1), r.getObject(2, LocalDateTime.class), r.getString(3), r.getInt(4),
                r.getLong(5), r.getLong(6));
    }

    public Order order(int customerId, int orderId) throws SQLException {
        return db.read(c -> {
            Order.Summary summary = Rows.first(c, OrderService::summary,
                    SUMMARY + " WHERE o.customer_id = ? AND o.order_id = ?", customerId, orderId);
            if (summary == null) {
                throw new UserException("This order isn't in your account.");
            }
            return Rows.first(c, r -> new Order(summary, r.getString(1), r.getString(2), r.getString(3), r.getString(4),
                    r.getLong(5), r.getLong(6), r.getString(7), lines(c, orderId), history(c, orderId), invoice(c, orderId),
                    shipments(c, orderId)), """
                    SELECT b.label || ': ' || b.street || ', ' || b.postal_code || ' ' || bc.name,
                           COALESCE(s.label || ': ' || s.street || ', ' || s.postal_code || ' ' || sc.name,
                                    'Pickup at ' || k.name || ', ' || kc.name || ' (' || k.opening_hours || ')'),
                           initcap(replace(m.method_type, '_', ' ')) || ' ' || m.masked_number, p.status,
                           (SELECT COALESCE(SUM(amount_cents), 0) FROM gift_card_uses u WHERE u.order_id = o.order_id),
                           (SELECT COALESCE(SUM(amount_cents), 0) FROM payment_transactions t
                            WHERE t.order_id = o.order_id AND t.kind = 'refund' AND t.status = 'approved'),
                           COALESCE((SELECT string_agg(q.code, ', ' ORDER BY q.code) FROM coupon_redemptions d
                                     JOIN coupons q USING (coupon_id) WHERE d.order_id = o.order_id), '')
                    FROM orders o JOIN payments p USING (order_id) JOIN payment_methods m USING (payment_method_id)
                    JOIN addresses b ON b.address_id = o.address_id JOIN cities bc ON bc.city_id = b.city_id
                    LEFT JOIN addresses s ON s.address_id = o.shipping_address_id LEFT JOIN cities sc ON sc.city_id = s.city_id
                    LEFT JOIN pickup_points k ON k.pickup_point_id = o.pickup_point_id LEFT JOIN cities kc ON kc.city_id = k.city_id
                    WHERE o.order_id = ?""", orderId);
        });
    }

    private static List<Order.Line> lines(Connection c, int orderId) throws SQLException {
        return Rows.list(c, r -> new Order.Line(r.getInt(1), r.getString(2), r.getString(3), r.getString(4), r.getInt(5), r.getInt(6)), """
                SELECT ol.line_no, p.name, v.variant_name, s.name, ol.quantity, ol.unit_price_cents
                FROM order_lines ol JOIN listings l USING (listing_id) JOIN variants v USING (variant_id)
                JOIN products p USING (product_id) JOIN seller_organizations s USING (seller_id)
                WHERE ol.order_id = ? ORDER BY ol.line_no""", orderId);
    }

    private static Order.Event event(ResultSet r) throws SQLException {
        return new Order.Event(r.getObject(1, LocalDateTime.class), r.getString(2), r.getString(3));
    }

    private static List<Order.Event> history(Connection c, int orderId) throws SQLException {
        return Rows.list(c, OrderService::event,
                "SELECT event_at, status, '' FROM order_status_events WHERE order_id = ? ORDER BY event_at, event_id", orderId);
    }

    /** An order has one invoice. It is null only for an order that was added without the application. */
    private static Order.Invoice invoice(Connection c, int orderId) throws SQLException {
        return Rows.first(c, r -> new Order.Invoice(r.getInt(1), r.getObject(2, LocalDateTime.class), Rows.list(c,
                l -> new Order.InvoiceLine(l.getInt(1), l.getString(2), l.getLong(3), l.getString(4), l.getBigDecimal(5), l.getLong(6)), """
                        SELECT i.line_no, p.name || ' (' || v.variant_name || ')', i.amount_cents, t.name, t.rate_percent,
                               COALESCE(ROUND(i.amount_cents * t.rate_percent / (100 + t.rate_percent)), 0)
                        FROM invoice_lines i JOIN order_lines ol ON ol.order_id = i.order_id AND ol.line_no = i.order_line_no
                        JOIN listings l USING (listing_id) JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                        LEFT JOIN tax_rates t USING (tax_rate_id)
                        WHERE i.invoice_id = ? ORDER BY i.line_no""", r.getInt(1))),
                "SELECT invoice_id, issued_at FROM invoices WHERE order_id = ?", orderId);
    }

    private static List<Order.Shipment> shipments(Connection c, int orderId) throws SQLException {
        return Rows.list(c, r -> new Order.Shipment(r.getString(2), r.getString(3), r.getString(4), r.getString(5),
                Rows.list(c, OrderService::event, """
                        SELECT event_at, status, location FROM tracking_events WHERE shipment_id = ?
                        UNION ALL
                        SELECT attempted_at, 'delivery failed', COALESCE(notes, '') FROM delivery_attempts
                        WHERE shipment_id = ? AND outcome = 'failed'
                        ORDER BY 1""", r.getInt(1), r.getInt(1))), """
                SELECT s.shipment_id, s.tracking_code, c.name || ' ' || cs.name, s.status,
                       (SELECT string_agg(fl.quantity || ' x ' || p.name || ' (' || v.variant_name || ')', ', ' ORDER BY fl.line_no)
                        FROM fulfillment_lines fl JOIN order_lines ol USING (order_id, line_no) JOIN listings l USING (listing_id)
                        JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                        WHERE fl.fulfillment_id = f.fulfillment_id)
                FROM shipments s JOIN packages k USING (package_id) JOIN fulfillments f USING (fulfillment_id)
                JOIN carrier_services cs USING (carrier_id, service_code) JOIN carriers c USING (carrier_id)
                WHERE f.order_id = ? ORDER BY s.shipment_id""", orderId);
    }

    /**
     * Cancels an order that hasn't been shipped. In one transaction the stock goes back to the batches it
     * came from, the payment is voided, and coupons and gift cards can be used again.
     */
    public void cancel(int customerId, int orderId) throws SQLException {
        db.transaction(c -> {
            // Shipping locks the same row, so an order can't be cancelled and shipped at the same time.
            String status = Rows.first(c, r -> r.getString(1),
                    "SELECT status FROM orders WHERE order_id = ? AND customer_id = ? FOR UPDATE", orderId, customerId);
            if (status == null) {
                throw new UserException("This order isn't in your account.");
            }
            if (status.equals("cancelled")) {
                throw new UserException("This order is already cancelled.");
            }
            if (!status.equals("placed") || Rows.first(c, r -> r.getInt(1),
                    "SELECT 1 FROM fulfillments WHERE order_id = ? LIMIT 1", orderId) != null) {
                throw new UserException("The seller has already started shipping this order, so it can't be cancelled.");
            }
            returnStock(c, orderId);
            returnMoney(c, orderId);
            Rows.update(c, "UPDATE orders SET status = 'cancelled' WHERE order_id = ?", orderId);
            Rows.update(c, "INSERT INTO order_status_events(order_id, status) VALUES (?, 'cancelled')", orderId);
            return null;
        });
    }

    /** What an order line took from each batch; the checkout writes the order line into the reason. */
    private static final String TAKEN = """
            SELECT m.batch_id, m.reason, -SUM(m.quantity_delta) AS quantity
            FROM stock_movements m JOIN order_lines l ON m.reason = 'order ' || l.order_id || ' line ' || l.line_no
            WHERE l.order_id = ? GROUP BY m.batch_id, m.reason""";

    private static void returnStock(Connection c, int orderId) throws SQLException {
        // The same order of locks as the checkout.
        Rows.list(c, r -> r.getInt(1), """
                SELECT 1 FROM stock_positions s
                WHERE EXISTS (SELECT 1 FROM stock_reservations r WHERE r.order_id = ? AND r.seller_id = s.seller_id
                              AND r.variant_id = s.variant_id AND r.warehouse_id = s.warehouse_id)
                ORDER BY s.seller_id, s.variant_id, s.warehouse_id FOR UPDATE OF s""", orderId);
        Integer mismatch = Rows.first(c, r -> r.getInt(1), "WITH taken AS (" + TAKEN + """
                ), by_warehouse AS (
                  SELECT b.seller_id, b.variant_id, b.warehouse_id, SUM(t.quantity) AS quantity
                  FROM taken t JOIN stock_batches b USING (batch_id) GROUP BY 1, 2, 3)
                SELECT 1 FROM by_warehouse t
                FULL JOIN (SELECT seller_id, variant_id, warehouse_id, SUM(quantity) AS quantity FROM stock_reservations
                           WHERE order_id = ? GROUP BY 1, 2, 3) r USING (seller_id, variant_id, warehouse_id)
                WHERE t.quantity IS DISTINCT FROM r.quantity LIMIT 1""", orderId, orderId);
        if (mismatch != null) {
            throw new UserException("The stock records of this order don't match. The order wasn't cancelled.");
        }
        Rows.update(c, "UPDATE stock_batches b SET quantity = b.quantity + t.quantity FROM (SELECT batch_id, SUM(quantity) AS quantity FROM ("
                + TAKEN + ") x GROUP BY batch_id) t WHERE b.batch_id = t.batch_id", orderId);
        Rows.update(c, "INSERT INTO stock_movements(batch_id, quantity_delta, reason) SELECT batch_id, quantity, reason || ' cancelled' FROM ("
                + TAKEN + ") t", orderId);
        // The reserved_stock trigger adds the quantities to stock_positions.available_qty again.
        Rows.update(c, "DELETE FROM stock_reservations WHERE order_id = ?", orderId);
    }

    private static void returnMoney(Connection c, int orderId) throws SQLException {
        Rows.update(c, "DELETE FROM coupon_redemptions WHERE order_id = ?", orderId);
        Rows.list(c, r -> r.getInt(1), """
                SELECT g.gift_card_id FROM gift_cards g JOIN gift_card_uses u USING (gift_card_id)
                WHERE u.order_id = ? ORDER BY g.gift_card_id FOR UPDATE OF g""", orderId);
        // The gift_card_balance trigger gives the amounts back to the cards.
        Rows.update(c, "DELETE FROM gift_card_uses WHERE order_id = ?", orderId);
        Rows.update(c, "UPDATE payment_transactions SET status = 'voided' WHERE order_id = ? AND kind = 'capture'", orderId);
        Rows.update(c, "UPDATE payments SET status = 'voided' WHERE order_id = ?", orderId);
    }
}
