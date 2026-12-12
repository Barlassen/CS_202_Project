package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Packs the orders of a seller and hands the packages to a carrier. */
public final class ShippingService {

    /** The part of an order that a seller still has to send from one warehouse. */
    public record Waiting(int orderId, int warehouseId, String warehouse, LocalDateTime placedAt, String customer,
                          String destination, int units) {
    }

    /** An order line with the quantity that isn't packed yet. */
    public record Line(int lineNo, String product, int quantity) {
    }

    public record CarrierService(int carrierId, String code) {
    }

    /** The warning says why a package may not arrive, or is empty. */
    public record Sent(int id, int orderId, String trackingCode, String carrier, String destination, String status,
                       LocalDateTime shippedAt, boolean pickup, String warning) {

        public boolean canBeCollected() {
            return pickup && status.equals("shipped");
        }
    }

    public static final int MAX_WEIGHT_GRAMS = 100_000;

    /** What reservation r still has to be packed. */
    private static final String UNPACKED = """
            (r.quantity - COALESCE((SELECT SUM(fl.quantity) FROM fulfillment_lines fl JOIN fulfillments f USING (fulfillment_id, order_id)
             WHERE f.order_id = r.order_id AND fl.line_no = r.line_no AND f.seller_id = r.seller_id
               AND f.warehouse_id = r.warehouse_id), 0))""";

    private static final String DESTINATION = """
            COALESCE(a.street || ', ' || a.postal_code || ' ' || ac.name, 'Pickup at ' || k.name || ', ' || kc.name)""";
    private static final String DESTINATION_TABLES = """

            LEFT JOIN addresses a ON a.address_id = o.shipping_address_id LEFT JOIN cities ac ON ac.city_id = a.city_id
            LEFT JOIN pickup_points k ON k.pickup_point_id = o.pickup_point_id LEFT JOIN cities kc ON kc.city_id = k.city_id
            """;

    private final Db db;

    public ShippingService(Db db) {
        this.db = db;
    }

    /** Oldest order first. */
    public List<Waiting> waiting(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Waiting(r.getInt(1), r.getInt(2), r.getString(3), r.getObject(4, LocalDateTime.class),
                    r.getString(5), r.getString(6), r.getInt(7)),
                    "SELECT o.order_id, w.warehouse_id, w.name, o.placed_at, u.full_name, " + DESTINATION + ", x.units FROM ("
                    + "SELECT r.order_id, r.warehouse_id, SUM(" + UNPACKED + ") AS units FROM stock_reservations r"
                    + " WHERE r.seller_id = ? GROUP BY r.order_id, r.warehouse_id) x"
                    + " JOIN orders o USING (order_id) JOIN warehouses w USING (warehouse_id) JOIN accounts u ON u.account_id = o.customer_id"
                    + DESTINATION_TABLES + "WHERE x.units > 0 AND o.status = 'placed' ORDER BY o.placed_at, o.order_id, w.warehouse_id", sellerId);
        });
    }

    public List<Line> lines(int staffId, int sellerId, int orderId, int warehouseId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return lines(c, sellerId, orderId, warehouseId);
        });
    }

    private static List<Line> lines(Connection c, int sellerId, int orderId, int warehouseId) throws SQLException {
        return Rows.list(c, r -> new Line(r.getInt(1), r.getString(2), r.getInt(3)),
                "SELECT * FROM (SELECT r.line_no, p.name || ' (' || v.variant_name || ')', " + UNPACKED + " AS unpacked"
                + " FROM stock_reservations r JOIN variants v USING (variant_id) JOIN products p USING (product_id)"
                + " WHERE r.order_id = ? AND r.seller_id = ? AND r.warehouse_id = ?) x WHERE unpacked > 0 ORDER BY line_no",
                orderId, sellerId, warehouseId);
    }

    public List<Option<CarrierService>> carrierServices() throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Option<>(new CarrierService(r.getInt(1), r.getString(2)), r.getString(3)), """
                SELECT s.carrier_id, s.service_code, c.name || ' ' || s.name || ' (up to ' || s.max_delivery_days
                       || CASE s.max_delivery_days WHEN 1 THEN ' day)' ELSE ' days)' END
                FROM carrier_services s JOIN carriers c USING (carrier_id) ORDER BY c.name, s.max_delivery_days, s.name"""));
    }

    /**
     * Sends one package and returns its tracking code. quantities holds the units of each order line.
     * The order is shipped when all sellers have sent everything.
     */
    public String ship(int staffId, int sellerId, int orderId, int warehouseId, Map<Integer, Integer> quantities,
                       int weightGrams, CarrierService service) throws SQLException {
        if (service == null) {
            throw new UserException("Choose a carrier.");
        }
        if (weightGrams < 1 || weightGrams > MAX_WEIGHT_GRAMS) {
            throw new UserException("Enter a weight between 1 and " + MAX_WEIGHT_GRAMS + " grams.");
        }
        if (quantities.values().stream().mapToInt(Integer::intValue).sum() == 0) {
            throw new UserException("Put at least one product into the package.");
        }
        return db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            // A cancellation locks the same row, so an order can't be cancelled and shipped at the same time.
            String status = Rows.first(c, r -> r.getString(1), "SELECT status FROM orders WHERE order_id = ? FOR UPDATE", orderId);
            if (status == null || status.equals("cancelled")) {
                throw new UserException("This order was cancelled.");
            }
            checkQuantities(lines(c, sellerId, orderId, warehouseId), quantities);

            int fulfillmentId = Rows.first(c, r -> r.getInt(1),
                    "INSERT INTO fulfillments(order_id, seller_id, warehouse_id) VALUES (?, ?, ?) RETURNING fulfillment_id",
                    orderId, sellerId, warehouseId);
            for (Map.Entry<Integer, Integer> line : quantities.entrySet()) {
                if (line.getValue() > 0) {
                    Rows.update(c, "INSERT INTO fulfillment_lines(fulfillment_id, order_id, line_no, quantity) VALUES (?, ?, ?, ?)",
                            fulfillmentId, orderId, line.getKey(), line.getValue());
                }
            }
            int packageId = Rows.first(c, r -> r.getInt(1),
                    "INSERT INTO packages(fulfillment_id, weight_grams) VALUES (?, ?) RETURNING package_id", fulfillmentId, weightGrams);
            String trackingCode = String.format(Locale.ROOT, "ML-%08d", packageId);
            int shipmentId = Rows.first(c, r -> r.getInt(1), """
                    INSERT INTO shipments(package_id, carrier_id, service_code, tracking_code, status)
                    VALUES (?, ?, ?, ?, 'shipped') RETURNING shipment_id""", packageId, service.carrierId(), service.code(), trackingCode);
            Rows.update(c, """
                    INSERT INTO tracking_events(shipment_id, status, location)
                    SELECT ?, 'shipped', name FROM warehouses WHERE warehouse_id = ?""", shipmentId, warehouseId);
            int changed = Rows.update(c, "UPDATE orders SET status = 'shipped' WHERE order_id = ? AND NOT EXISTS ("
                    + "SELECT 1 FROM stock_reservations r WHERE r.order_id = orders.order_id AND " + UNPACKED + " > 0)", orderId);
            if (changed > 0) {
                Rows.update(c, "INSERT INTO order_status_events(order_id, status) VALUES (?, 'shipped')", orderId);
            }
            Shipments.notify(c, orderId, "A package of order " + orderId + " is on its way. Tracking code: " + trackingCode + ".");
            return trackingCode;
        });
    }

    private static void checkQuantities(List<Line> lines, Map<Integer, Integer> quantities) {
        for (Map.Entry<Integer, Integer> wanted : quantities.entrySet()) {
            int left = lines.stream().filter(line -> line.lineNo() == wanted.getKey()).mapToInt(Line::quantity).sum();
            if (wanted.getValue() < 0 || wanted.getValue() > left) {
                throw new UserException("Someone else has already packed a part of this order. Check what is left to ship.");
            }
        }
    }

    /** Newest package first. */
    public List<Sent> sent(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Sent(r.getInt(1), r.getInt(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6),
                    r.getObject(7, LocalDateTime.class), r.getBoolean(8), r.getString(9)),
                    "SELECT s.shipment_id, o.order_id, s.tracking_code, c.name || ' ' || cs.name, " + DESTINATION + """
                    , s.status, s.shipped_at, o.pickup_point_id IS NOT NULL,
                           CASE WHEN s.status = 'shipped' AND o.pickup_point_id IS NULL AND NOT EXISTS (
                                  SELECT 1 FROM courier_zones cz JOIN delivery_zones z USING (delivery_zone_id) WHERE z.city_id = a.city_id)
                                THEN 'No courier in ' || ac.name ELSE '' END
                    FROM shipments s JOIN packages p USING (package_id) JOIN fulfillments f USING (fulfillment_id)
                    JOIN orders o USING (order_id) JOIN carrier_services cs USING (carrier_id, service_code) JOIN carriers c USING (carrier_id)
                    """ + DESTINATION_TABLES + "WHERE f.seller_id = ? ORDER BY s.shipped_at DESC, s.shipment_id DESC", sellerId);
        });
    }

    /** One package with its contents and everything that happened to it. */
    public Order.Shipment tracking(int staffId, int sellerId, int shipmentId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Shipments.list(c, "s.shipment_id = ? AND f.seller_id = ?", shipmentId, sellerId).get(0);
        });
    }

    /** A pickup point has no courier, so staff finish these orders. */
    public void collected(int staffId, int sellerId, int shipmentId) throws SQLException {
        db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            int orderId = Shipments.lock(c, shipmentId);
            String pickupPoint = Rows.first(c, r -> r.getString(1), """
                    SELECT k.name FROM shipments s JOIN packages p USING (package_id) JOIN fulfillments f USING (fulfillment_id)
                    JOIN orders o USING (order_id) JOIN pickup_points k USING (pickup_point_id)
                    WHERE s.shipment_id = ? AND f.seller_id = ?""", shipmentId, sellerId);
            if (pickupPoint == null) {
                throw new UserException("Only a package for a pickup point can be marked as collected.");
            }
            Shipments.deliver(c, orderId, shipmentId, pickupPoint);
            Shipments.notify(c, orderId, "A package of order " + orderId + " was collected at " + pickupPoint + ".");
            return null;
        });
    }
}
