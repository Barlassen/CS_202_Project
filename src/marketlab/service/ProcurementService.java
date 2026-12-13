package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Buys products from suppliers. The stock grows when the goods arrive, not when they are ordered. */
public final class ProcurementService {

    /** What order line l received in all deliveries so far. */
    private static final String RECEIVED = """
            COALESCE((SELECT SUM(g.received_qty) FROM goods_receipt_lines g
                      WHERE g.purchase_order_id = l.purchase_order_id AND g.line_no = l.line_no), 0)""";

    private record Order(int warehouseId, String status) {
    }

    private final Db db;

    public ProcurementService(Db db) {
        this.db = db;
    }

    /** Newest order first. */
    public List<PurchaseOrder> orders(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new PurchaseOrder(r.getInt(1), r.getString(2), r.getInt(3), r.getString(4),
                    r.getObject(5, LocalDateTime.class), r.getString(6), r.getInt(7), r.getInt(8), r.getLong(9)),
                    "SELECT o.purchase_order_id, s.name, w.warehouse_id, w.name, o.ordered_at, o.status, SUM(l.quantity), SUM(" + RECEIVED + """
                    ), SUM(l.quantity::bigint * l.unit_cost_cents)
                    FROM purchase_orders o JOIN suppliers s USING (supplier_id) JOIN warehouses w USING (warehouse_id)
                    JOIN purchase_order_lines l USING (purchase_order_id)
                    WHERE s.seller_id = ? GROUP BY o.purchase_order_id, s.name, w.warehouse_id, w.name
                    ORDER BY o.ordered_at DESC, o.purchase_order_id DESC""", sellerId);
        });
    }

    public PurchaseOrder.Details details(int staffId, int sellerId, int purchaseOrderId) throws SQLException {
        return db.read(c -> {
            check(c, staffId, sellerId, purchaseOrderId, "");
            return new PurchaseOrder.Details(lines(c, purchaseOrderId), Rows.list(c,
                    r -> new PurchaseOrder.Receipt(r.getInt(1), r.getObject(2, LocalDateTime.class), r.getString(3)), """
                    SELECT g.receipt_id, g.received_at,
                           (SELECT string_agg(x.received_qty || ' x ' || p.name || ' (' || v.variant_name || ')', ', ' ORDER BY x.line_no)
                            FROM goods_receipt_lines x JOIN purchase_order_lines l USING (purchase_order_id, line_no)
                            JOIN variants v USING (variant_id) JOIN products p USING (product_id) WHERE x.receipt_id = g.receipt_id)
                    FROM goods_receipts g WHERE g.purchase_order_id = ? ORDER BY g.received_at, g.receipt_id""", purchaseOrderId));
        });
    }

    private static List<PurchaseOrder.Line> lines(Connection c, int purchaseOrderId) throws SQLException {
        return Rows.list(c, r -> new PurchaseOrder.Line(r.getInt(1), r.getInt(2), r.getString(3), r.getInt(4), r.getInt(5), r.getInt(6)),
                "SELECT l.line_no, l.variant_id, p.name || ' (' || v.variant_name || ')', l.quantity, " + RECEIVED + """
                , l.unit_cost_cents
                FROM purchase_order_lines l JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                WHERE l.purchase_order_id = ? ORDER BY l.line_no""", purchaseOrderId);
    }

    public List<Option<Integer>> suppliers(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)),
                    "SELECT supplier_id, name FROM suppliers WHERE seller_id = ? ORDER BY name, supplier_id", sellerId);
        });
    }

    /** Places an order for products that the seller offers and returns its number. */
    public int order(int staffId, int sellerId, Integer supplierId, Integer warehouseId, List<PurchaseOrder.NewLine> lines)
            throws SQLException {
        if (supplierId == null) {
            throw new UserException("Choose a supplier. You can add one on the Suppliers tab.");
        }
        if (warehouseId == null) {
            throw new UserException("Choose a warehouse.");
        }
        if (lines.isEmpty()) {
            throw new UserException("Add at least one product to the order.");
        }
        Set<Integer> variants = new HashSet<>();
        for (PurchaseOrder.NewLine line : lines) {
            checkLine(line);
            if (!variants.add(line.variantId())) {
                throw new UserException(line.product() + " is in the order twice.");
            }
        }
        return db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            if (Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM suppliers WHERE supplier_id = ? AND seller_id = ?", supplierId, sellerId) == null) {
                throw new UserException("This supplier isn't from this seller.");
            }
            int id = Rows.first(c, r -> r.getInt(1), """
                    INSERT INTO purchase_orders(supplier_id, warehouse_id, status) VALUES (?, ?, 'ordered')
                    RETURNING purchase_order_id""", supplierId, warehouseId);
            int lineNo = 1;
            for (PurchaseOrder.NewLine line : lines) {
                if (Rows.update(c, """
                        INSERT INTO purchase_order_lines(purchase_order_id, line_no, variant_id, quantity, unit_cost_cents)
                        SELECT ?, ?, variant_id, ?, ? FROM listings WHERE seller_id = ? AND variant_id = ?""",
                        id, lineNo++, line.quantity(), line.unitCostCents(), sellerId, line.variantId()) == 0) {
                    throw new UserException("This seller doesn't offer " + line.product() + ". Add a listing first.");
                }
            }
            return id;
        });
    }

    /** Also used when a line is added to the form, so a mistake is shown at once. */
    public static void checkLine(PurchaseOrder.NewLine line) {
        if (line.quantity() < 1 || line.quantity() > StockService.MAX_UNITS) {
            throw new UserException("Enter a quantity between 1 and " + StockService.MAX_UNITS + ".");
        }
        if (line.unitCostCents() < 0 || line.unitCostCents() > ListingService.MAX_PRICE_CENTS) {
            throw new UserException("Enter a unit cost between " + Money.format(0) + " and " + Money.format(ListingService.MAX_PRICE_CENTS) + ".");
        }
    }

    /**
     * Records a delivery: every arrival becomes a batch in its bin and can be sold. More than what was
     * ordered is never accepted. Returns the number of the receipt.
     */
    public int receive(int staffId, int sellerId, int purchaseOrderId, List<PurchaseOrder.Arrival> arrivals) throws SQLException {
        if (arrivals.stream().mapToLong(PurchaseOrder.Arrival::quantity).sum() == 0) {
            throw new UserException("Enter how many units arrived.");
        }
        return db.transaction(c -> {
            // The lock keeps two people from receiving the same units.
            Order order = check(c, staffId, sellerId, purchaseOrderId, " FOR UPDATE OF o");
            if (order.status().equals("cancelled")) {
                throw new UserException("This purchase order was cancelled.");
            }
            Map<Integer, PurchaseOrder.Line> lines = new HashMap<>();
            for (PurchaseOrder.Line line : lines(c, purchaseOrderId)) {
                lines.put(line.lineNo(), line);
            }
            List<PurchaseOrder.Arrival> accepted = new ArrayList<>();
            for (PurchaseOrder.Arrival arrival : arrivals) {
                PurchaseOrder.Line line = lines.get(arrival.lineNo());
                if (line == null || arrival.quantity() < 0 || arrival.quantity() > line.missing()) {
                    throw new UserException("You can't receive more than what is still missing"
                            + (line == null ? "." : ": " + line.missing() + " x " + line.product() + "."));
                }
                if (arrival.quantity() > 0) {
                    if (arrival.binId() == null) {
                        throw new UserException("Choose a storage bin for " + line.product() + ".");
                    }
                    accepted.add(arrival);
                }
            }
            // Orders lock the stock in the same order.
            accepted.sort(Comparator.comparingInt(a -> lines.get(a.lineNo()).variantId()));

            int receiptId = Rows.first(c, r -> r.getInt(1),
                    "INSERT INTO goods_receipts(purchase_order_id) VALUES (?) RETURNING receipt_id", purchaseOrderId);
            for (PurchaseOrder.Arrival arrival : accepted) {
                int variantId = lines.get(arrival.lineNo()).variantId();
                Rows.update(c, "INSERT INTO goods_receipt_lines(receipt_id, purchase_order_id, line_no, received_qty) VALUES (?, ?, ?, ?)",
                        receiptId, purchaseOrderId, arrival.lineNo(), arrival.quantity());
                Rows.update(c, "INSERT INTO stock_positions(seller_id, variant_id, warehouse_id) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                        sellerId, variantId, order.warehouseId());
                StockService.receive(c, staffId, sellerId, variantId, order.warehouseId(), arrival.binId(), arrival.quantity(),
                        "receipt " + receiptId);
            }
            boolean complete = lines(c, purchaseOrderId).stream().allMatch(line -> line.missing() == 0);
            Rows.update(c, "UPDATE purchase_orders SET status = ? WHERE purchase_order_id = ?",
                    complete ? "received" : "partially_received", purchaseOrderId);
            return receiptId;
        });
    }

    public void cancel(int staffId, int sellerId, int purchaseOrderId) throws SQLException {
        db.transaction(c -> {
            Order order = check(c, staffId, sellerId, purchaseOrderId, " FOR UPDATE OF o");
            if (order.status().equals("cancelled")) {
                throw new UserException("This purchase order is already cancelled.");
            }
            if (!order.status().equals("ordered")) {
                throw new UserException("Goods have already arrived for this purchase order, so it can't be cancelled.");
            }
            return Rows.update(c, "UPDATE purchase_orders SET status = 'cancelled' WHERE purchase_order_id = ?", purchaseOrderId);
        });
    }

    private static Order check(Connection c, int staffId, int sellerId, int purchaseOrderId, String lock) throws SQLException {
        SellerService.check(c, staffId, sellerId);
        Order order = Rows.first(c, r -> new Order(r.getInt(1), r.getString(2)), """
                SELECT o.warehouse_id, o.status FROM purchase_orders o JOIN suppliers s USING (supplier_id)
                WHERE o.purchase_order_id = ? AND s.seller_id = ?""" + lock, purchaseOrderId, sellerId);
        if (order == null) {
            throw new UserException("This purchase order isn't from this seller.");
        }
        return order;
    }
}
