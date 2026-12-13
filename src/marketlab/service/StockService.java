package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/**
 * The stock of a seller in each warehouse. available_qty is always the sum of the batches, and every change
 * of a batch has a movement. No trigger does this for corrections, so all three are written together here.
 */
public final class StockService {

    public static final int MAX_UNITS = 100_000;

    /** Reserved units are sold but still in the warehouse. They aren't part of the available units. */
    public record Position(int variantId, int warehouseId, String product, String warehouse, int available, int reserved,
                           int reorderPoint) {
        public boolean low() {
            return available <= reorderPoint;
        }
    }

    public record Batch(int id, String bin, LocalDateTime receivedAt, int quantity) {
    }

    public record Reservation(int orderId, int lineNo, String customer, LocalDateTime placedAt, String status, int quantity,
                              int toShip) {
    }

    /** The staff name is empty for changes that came from an order. */
    public record Movement(int id, LocalDateTime at, int batchId, int change, String reason, String staff) {
    }

    public record Details(List<Batch> batches, List<Reservation> reservations, List<Movement> movements) {
    }

    private record BatchPlace(int variantId, int warehouseId) {
    }

    private final Db db;

    public StockService(Db db) {
        this.db = db;
    }

    public List<Position> positions(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Position(r.getInt(1), r.getInt(2), r.getString(3), r.getString(4), r.getInt(5),
                    r.getInt(6), r.getInt(7)), "SELECT s.variant_id, s.warehouse_id, p.name || ' (' || v.variant_name || ')', w.name,"
                    + " s.available_qty, (SELECT COALESCE(SUM(" + ShippingService.UNPACKED + "), 0) FROM stock_reservations r"
                    + """
                     WHERE r.seller_id = s.seller_id AND r.variant_id = s.variant_id AND r.warehouse_id = s.warehouse_id),
                           s.reorder_point
                    FROM stock_positions s JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                    JOIN warehouses w USING (warehouse_id)
                    WHERE s.seller_id = ? ORDER BY p.name, v.variant_name, w.name""", sellerId);
        });
    }

    public Details details(int staffId, int sellerId, int variantId, int warehouseId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return new Details(Rows.list(c, r -> new Batch(r.getInt(1), r.getString(2), r.getObject(3, LocalDateTime.class), r.getInt(4)), """
                    SELECT b.batch_id, i.zone_code || ' / ' || i.code, b.received_at, b.quantity
                    FROM stock_batches b JOIN storage_bins i USING (bin_id)
                    WHERE b.seller_id = ? AND b.variant_id = ? AND b.warehouse_id = ? ORDER BY b.received_at, b.batch_id""",
                    sellerId, variantId, warehouseId),
                    Rows.list(c, r -> new Reservation(r.getInt(1), r.getInt(2), r.getString(3), r.getObject(4, LocalDateTime.class),
                            r.getString(5), r.getInt(6), r.getInt(7)),
                            "SELECT r.order_id, r.line_no, a.full_name, o.placed_at, o.status, r.quantity, " + ShippingService.UNPACKED + """

                            FROM stock_reservations r JOIN orders o USING (order_id) JOIN accounts a ON a.account_id = o.customer_id
                            WHERE r.seller_id = ? AND r.variant_id = ? AND r.warehouse_id = ?
                            ORDER BY o.placed_at DESC, r.order_id DESC, r.line_no""", sellerId, variantId, warehouseId),
                    Rows.list(c, r -> new Movement(r.getInt(1), r.getObject(2, LocalDateTime.class), r.getInt(3), r.getInt(4),
                            r.getString(5), r.getString(6)), """
                            SELECT m.movement_id, m.moved_at, m.batch_id, m.quantity_delta, m.reason, COALESCE(a.full_name, '')
                            FROM stock_movements m JOIN stock_batches b USING (batch_id) LEFT JOIN accounts a ON a.account_id = m.staff_id
                            WHERE b.seller_id = ? AND b.variant_id = ? AND b.warehouse_id = ?
                            ORDER BY m.moved_at DESC, m.movement_id DESC""", sellerId, variantId, warehouseId));
        });
    }

    /** The products this seller offers. */
    public List<Option<Integer>> products(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                    SELECT v.variant_id, p.name || ' (' || v.variant_name || ')'
                    FROM listings l JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                    WHERE l.seller_id = ? ORDER BY p.name, v.variant_name""", sellerId);
        });
    }

    public List<Option<Integer>> warehouses() throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)),
                "SELECT warehouse_id, name FROM warehouses ORDER BY name"));
    }

    public List<Option<Integer>> bins(int warehouseId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)),
                "SELECT bin_id, zone_code || ' / ' || code FROM storage_bins WHERE warehouse_id = ? ORDER BY zone_code, code", warehouseId));
    }

    /** Lets a seller keep a product in a warehouse. The stock starts at zero. */
    public void addPosition(int staffId, int sellerId, Integer variantId, Integer warehouseId, int reorderPoint) throws SQLException {
        if (variantId == null) {
            throw new UserException("Choose a product.");
        }
        if (warehouseId == null) {
            throw new UserException("Choose a warehouse.");
        }
        checkReorderPoint(reorderPoint);
        db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            if (Rows.update(c, """
                    INSERT INTO stock_positions(seller_id, variant_id, warehouse_id, reorder_point) VALUES (?, ?, ?, ?)
                    ON CONFLICT DO NOTHING""", sellerId, variantId, warehouseId, reorderPoint) == 0) {
                throw new UserException("This seller already keeps this product in this warehouse.");
            }
            return null;
        });
    }

    public void changeReorderPoint(int staffId, int sellerId, int variantId, int warehouseId, int reorderPoint) throws SQLException {
        checkReorderPoint(reorderPoint);
        db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            lock(c, sellerId, variantId, warehouseId);
            return Rows.update(c, "UPDATE stock_positions SET reorder_point = ? WHERE seller_id = ? AND variant_id = ? AND warehouse_id = ?",
                    reorderPoint, sellerId, variantId, warehouseId);
        });
    }

    /**
     * Records how many units a batch really has. shown is the quantity on the screen: if an order took units
     * from the batch in the meantime, the count is out of date and nothing is changed.
     */
    public void correct(int staffId, int sellerId, int batchId, int shown, int counted, String reason) throws SQLException {
        if (counted < 0 || counted > MAX_UNITS) {
            throw new UserException("Enter a quantity between 0 and " + MAX_UNITS + ".");
        }
        String why = Input.text(reason, "Enter why the quantity is different.");
        if (counted == shown) {
            throw new UserException("The batch already has " + counted + " units.");
        }
        db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            BatchPlace place = Rows.first(c, r -> new BatchPlace(r.getInt(1), r.getInt(2)),
                    "SELECT variant_id, warehouse_id FROM stock_batches WHERE batch_id = ? AND seller_id = ?", batchId, sellerId);
            if (place == null) {
                throw new UserException("This batch isn't from this seller.");
            }
            lock(c, sellerId, place.variantId(), place.warehouseId());
            int current = Rows.first(c, r -> r.getInt(1), "SELECT quantity FROM stock_batches WHERE batch_id = ? FOR UPDATE", batchId);
            if (current != shown) {
                throw new UserException("The batch now has " + current + " units, because the stock changed in the meantime. Count again.");
            }
            Rows.update(c, "UPDATE stock_batches SET quantity = ? WHERE batch_id = ?", counted, batchId);
            move(c, staffId, batchId, sellerId, place.variantId(), place.warehouseId(), counted - current, "correction: " + why);
            return null;
        });
    }

    /** Adds units that were found or brought in without a purchase order. */
    public void addBatch(int staffId, int sellerId, int variantId, int warehouseId, Integer binId, int quantity, String reason)
            throws SQLException {
        if (binId == null) {
            throw new UserException("Choose a storage bin.");
        }
        if (quantity < 1 || quantity > MAX_UNITS) {
            throw new UserException("Enter a quantity between 1 and " + MAX_UNITS + ".");
        }
        String why = Input.text(reason, "Enter where the units come from.");
        db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            return receive(c, staffId, sellerId, variantId, warehouseId, binId, quantity, "correction: " + why);
        });
    }

    /** Puts new units into a bin and returns the batch. */
    static int receive(Connection c, int staffId, int sellerId, int variantId, int warehouseId, int binId, int quantity, String reason)
            throws SQLException {
        lock(c, sellerId, variantId, warehouseId);
        int batchId = Rows.first(c, r -> r.getInt(1), """
                INSERT INTO stock_batches(seller_id, variant_id, warehouse_id, bin_id, quantity) VALUES (?, ?, ?, ?, ?)
                RETURNING batch_id""", sellerId, variantId, warehouseId, binId, quantity);
        move(c, staffId, batchId, sellerId, variantId, warehouseId, quantity, reason);
        return batchId;
    }

    private static void move(Connection c, int staffId, int batchId, int sellerId, int variantId, int warehouseId, int change,
                             String reason) throws SQLException {
        Rows.update(c, "INSERT INTO stock_movements(batch_id, staff_id, quantity_delta, reason) VALUES (?, ?, ?, ?)",
                batchId, staffId, change, reason);
        Rows.update(c, """
                UPDATE stock_positions SET available_qty = available_qty + ?
                WHERE seller_id = ? AND variant_id = ? AND warehouse_id = ?""", change, sellerId, variantId, warehouseId);
    }

    /** Orders lock the same row before they change its batches. */
    private static void lock(Connection c, int sellerId, int variantId, int warehouseId) throws SQLException {
        if (Rows.first(c, r -> r.getInt(1),
                "SELECT 1 FROM stock_positions WHERE seller_id = ? AND variant_id = ? AND warehouse_id = ? FOR UPDATE",
                sellerId, variantId, warehouseId) == null) {
            throw new UserException("This seller doesn't keep this product in this warehouse.");
        }
    }

    private static void checkReorderPoint(int reorderPoint) {
        if (reorderPoint < 0 || reorderPoint > MAX_UNITS) {
            throw new UserException("Enter a reorder point between 0 and " + MAX_UNITS + ".");
        }
    }
}
