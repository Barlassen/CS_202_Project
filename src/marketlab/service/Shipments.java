package marketlab.service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.UserException;

/** What customers, staff and couriers share about packages on their way. */
final class Shipments {

    /** The products in fulfillment f, as in "2 x Ceramic Mug (Blue)". */
    static final String CONTENTS = """
            (SELECT string_agg(fl.quantity || ' x ' || p.name || ' (' || v.variant_name || ')', ', ' ORDER BY fl.line_no)
             FROM fulfillment_lines fl JOIN order_lines ol USING (order_id, line_no) JOIN listings l USING (listing_id)
             JOIN variants v USING (variant_id) JOIN products p USING (product_id)
             WHERE fl.fulfillment_id = f.fulfillment_id)""";

    private Shipments() {
    }

    /** The condition uses s for the shipment and f for its fulfillment. */
    static List<Order.Shipment> list(Connection c, String condition, Object... values) throws SQLException {
        return Rows.list(c, r -> new Order.Shipment(r.getString(2), r.getString(3), r.getString(4), r.getString(5),
                Rows.list(c, Shipments::event, """
                        SELECT event_at, status, location FROM tracking_events WHERE shipment_id = ?
                        UNION ALL
                        SELECT attempted_at, 'delivery failed', COALESCE(notes, '') FROM delivery_attempts
                        WHERE shipment_id = ? AND outcome = 'failed'
                        ORDER BY 1""", r.getInt(1), r.getInt(1))),
                "SELECT s.shipment_id, s.tracking_code, c.name || ' ' || cs.name, s.status, " + CONTENTS + """

                FROM shipments s JOIN packages k USING (package_id) JOIN fulfillments f USING (fulfillment_id)
                JOIN carrier_services cs USING (carrier_id, service_code) JOIN carriers c USING (carrier_id)
                WHERE\s""" + condition + " ORDER BY s.shipment_id", values);
    }

    static Order.Event event(ResultSet r) throws SQLException {
        return new Order.Event(r.getObject(1, LocalDateTime.class), r.getString(2), r.getString(3));
    }

    /** Locks the order before the shipment, like every other change of an order, and returns the order. */
    static int lock(Connection c, int shipmentId) throws SQLException {
        Integer orderId = Rows.first(c, r -> r.getInt(1), """
                SELECT o.order_id FROM orders o JOIN fulfillments f USING (order_id) JOIN packages p USING (fulfillment_id)
                JOIN shipments s USING (package_id) WHERE s.shipment_id = ? FOR UPDATE OF o""", shipmentId);
        String status = orderId == null ? null : Rows.first(c, r -> r.getString(1),
                "SELECT status FROM shipments WHERE shipment_id = ? FOR UPDATE", shipmentId);
        if (status == null) {
            throw new UserException("This package no longer exists.");
        }
        if (status.equals("delivered")) {
            throw new UserException("This package has already been delivered.");
        }
        return orderId;
    }

    /** The order is delivered when everything was shipped and the last package has arrived. */
    static void deliver(Connection c, int orderId, int shipmentId, String location) throws SQLException {
        Rows.update(c, "UPDATE shipments SET status = 'delivered', delivered_at = CURRENT_TIMESTAMP WHERE shipment_id = ?", shipmentId);
        Rows.update(c, "INSERT INTO tracking_events(shipment_id, status, location) VALUES (?, 'delivered', ?)", shipmentId, location);
        int changed = Rows.update(c, """
                UPDATE orders SET status = 'delivered' WHERE order_id = ? AND status = 'shipped' AND NOT EXISTS (
                  SELECT 1 FROM shipments s JOIN packages p USING (package_id) JOIN fulfillments f USING (fulfillment_id)
                  WHERE f.order_id = orders.order_id AND s.status <> 'delivered')""", orderId);
        if (changed > 0) {
            Rows.update(c, "INSERT INTO order_status_events(order_id, status) VALUES (?, 'delivered')", orderId);
        }
    }

    static void notify(Connection c, int orderId, String message) throws SQLException {
        Rows.update(c, "INSERT INTO customer_notifications(customer_id, message) SELECT customer_id, ? FROM orders WHERE order_id = ?",
                message, orderId);
    }
}
