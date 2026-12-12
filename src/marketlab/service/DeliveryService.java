package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** The packages a courier delivers: those on their way to an address in a city of the courier's zones. */
public final class DeliveryService {

    public record Delivery(int shipmentId, int orderId, String trackingCode, String recipient, String address, String contents,
                           int weightGrams, LocalDate due, int failedAttempts) {
    }

    public record Attempt(int id, LocalDateTime at, String trackingCode, int orderId, String outcome, String detail) {
    }

    private static final String IN_ZONES = """
            a.city_id IN (SELECT z.city_id FROM courier_zones cz JOIN delivery_zones z USING (delivery_zone_id)
                          WHERE cz.courier_id = ?)""";

    private final Db db;

    public DeliveryService(Db db) {
        this.db = db;
    }

    /** The most urgent package first. */
    public List<Delivery> open(int courierId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Delivery(r.getInt(1), r.getInt(2), r.getString(3), r.getString(4), r.getString(5),
                r.getString(6), r.getInt(7), r.getObject(8, LocalDate.class), r.getInt(9)),
                "SELECT s.shipment_id, o.order_id, s.tracking_code, u.full_name, a.street || ', ' || a.postal_code || ' ' || t.name, "
                + Shipments.CONTENTS + """
                , p.weight_grams, (s.shipped_at + cs.max_delivery_days * INTERVAL '1 day')::date AS due,
                       (SELECT COUNT(*) FROM delivery_attempts d WHERE d.shipment_id = s.shipment_id)
                FROM shipments s JOIN packages p USING (package_id) JOIN fulfillments f USING (fulfillment_id)
                JOIN carrier_services cs USING (carrier_id, service_code) JOIN orders o USING (order_id)
                JOIN accounts u ON u.account_id = o.customer_id JOIN addresses a ON a.address_id = o.shipping_address_id
                JOIN cities t USING (city_id)
                WHERE s.status = 'shipped' AND\s""" + IN_ZONES + " ORDER BY due, s.shipment_id", courierId));
    }

    /** What this courier has done, newest first. */
    public List<Attempt> attempts(int courierId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Attempt(r.getInt(1), r.getObject(2, LocalDateTime.class), r.getString(3), r.getInt(4),
                r.getString(5), r.getString(6)), """
                SELECT d.attempt_id, d.attempted_at, s.tracking_code, f.order_id, d.outcome,
                       COALESCE('Received by ' || d.recipient_name, d.notes, '')
                FROM delivery_attempts d JOIN shipments s USING (shipment_id) JOIN packages p USING (package_id)
                JOIN fulfillments f USING (fulfillment_id)
                WHERE d.courier_id = ? ORDER BY d.attempted_at DESC, d.attempt_id DESC""", courierId));
    }

    /** The link to a photo can be empty. */
    public void delivered(int courierId, int shipmentId, String recipient, String photoLink) throws SQLException {
        String name = recipient.strip();
        String link = photoLink.strip();
        if (name.isEmpty()) {
            throw new UserException("Enter who received the package.");
        }
        if (!link.isEmpty() && !link.matches("https?://\\S+")) {
            throw new UserException("The link to the photo has to start with https://.");
        }
        db.transaction(c -> {
            int orderId = check(c, courierId, shipmentId);
            Rows.update(c, """
                    INSERT INTO delivery_attempts(shipment_id, courier_id, outcome, recipient_name, evidence_url)
                    VALUES (?, ?, 'delivered', ?, NULLIF(?, ''))""", shipmentId, courierId, name, link);
            Shipments.deliver(c, orderId, shipmentId, "Customer address");
            Shipments.notify(c, orderId, "A package of order " + orderId + " was delivered to " + name + ".");
            return null;
        });
    }

    /** The package stays in the courier's list for another attempt. */
    public void failed(int courierId, int shipmentId, String reason) throws SQLException {
        String notes = reason.strip();
        if (notes.isEmpty()) {
            throw new UserException("Enter why the package couldn't be delivered.");
        }
        db.transaction(c -> {
            int orderId = check(c, courierId, shipmentId);
            Rows.update(c, "INSERT INTO delivery_attempts(shipment_id, courier_id, outcome, notes) VALUES (?, ?, 'failed', ?)",
                    shipmentId, courierId, notes);
            Shipments.notify(c, orderId, "We couldn't deliver a package of order " + orderId + ". The courier will try again.");
            return null;
        });
    }

    private static int check(Connection c, int courierId, int shipmentId) throws SQLException {
        int orderId = Shipments.lock(c, shipmentId);
        if (Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM orders o JOIN addresses a ON a.address_id = o.shipping_address_id"
                + " WHERE o.order_id = ? AND " + IN_ZONES, orderId, courierId) == null) {
            throw new UserException("This package isn't in your delivery zones.");
        }
        return orderId;
    }
}
