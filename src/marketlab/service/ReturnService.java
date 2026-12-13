package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import marketlab.db.Db;
import marketlab.db.UserException;

/**
 * Customers ask to return products, the staff of the seller inspect them and approve or reject the return,
 * and an approved return is refunded.
 */
public final class ReturnService {

    public static final int MAX_TEXT = 200;

    private record Line(int lineNo, int sellerId, int quantity) {
    }

    private record Batch(int id, int quantity) {
    }

    private record Amounts(long total, long paid, long giftCards, long returned, long refunded, long refundedToGiftCards) {
    }

    /** The units of order line ol that aren't in a requested or approved return. */
    static final String RETURNABLE = """
            (ol.quantity - COALESCE((SELECT SUM(rl.quantity) FROM return_lines rl JOIN return_requests rr USING (return_id, order_id)
             WHERE rl.order_id = ol.order_id AND rl.line_no = ol.line_no AND rr.status <> 'rejected'), 0))""";

    /** The code of a gift card that was given for return r starts with this. */
    private static final String CODE_PREFIX = "'RETURN' || r.return_id || '-'";

    private static final String OF_SELLER = """
            EXISTS (SELECT 1 FROM return_lines rl JOIN order_lines ol USING (order_id, line_no) JOIN listings l USING (listing_id)
                    WHERE rl.return_id = r.return_id AND l.seller_id = ?)""";

    private final Db db;

    public ReturnService(Db db) {
        this.db = db;
    }

    /** The condition uses r for the return request. */
    static List<Return> list(Connection c, String condition, Object... values) throws SQLException {
        return Rows.list(c, r -> new Return(r.getInt(1), r.getInt(2), r.getString(3), r.getObject(4, LocalDateTime.class),
                r.getString(5), r.getString(6), r.getString(7), Rows.list(c, Shipments::event, """
                        SELECT inspected_at, 'inspected', condition FROM return_inspections
                        WHERE return_id = ? ORDER BY inspected_at, return_inspection_id""", r.getInt(1)),
                new Return.Refund(r.getLong(8), r.getLong(9))), """
                SELECT r.return_id, r.order_id, u.full_name, r.requested_at, r.status,
                       (SELECT string_agg(rl.quantity || ' x ' || p.name || ' (' || v.variant_name || ')', ', ' ORDER BY rl.line_no)
                        FROM return_lines rl JOIN order_lines ol USING (order_id, line_no) JOIN listings l USING (listing_id)
                        JOIN variants v USING (variant_id) JOIN products p USING (product_id) WHERE rl.return_id = r.return_id),
                       r.reason,
                       (SELECT COALESCE(SUM(t.amount_cents), 0) FROM payment_transactions t
                        WHERE t.return_id = r.return_id AND t.status = 'approved'),
                       (SELECT COALESCE(SUM(g.initial_cents), 0) FROM gift_cards g WHERE starts_with(g.code,""" + CODE_PREFIX + """
                ))
                FROM return_requests r JOIN orders o USING (order_id) JOIN accounts u ON u.account_id = o.customer_id
                WHERE\s""" + condition + " ORDER BY r.status = 'requested' DESC, r.requested_at DESC, r.return_id DESC", values);
    }

    /**
     * Asks to return the given units of each order line. Every seller decides about its own products,
     * so products of several sellers become several returns. Returns their numbers.
     */
    public List<Integer> request(int customerId, int orderId, Map<Integer, Integer> quantities, String reason) throws SQLException {
        String why = text(reason, "Enter why you are returning the products.");
        if (quantities.values().stream().mapToInt(Integer::intValue).sum() == 0) {
            throw new UserException("Choose at least one product to return.");
        }
        return db.transaction(c -> {
            // The lock keeps two requests from returning the same units.
            String status = Rows.first(c, r -> r.getString(1),
                    "SELECT status FROM orders WHERE order_id = ? AND customer_id = ? FOR UPDATE", orderId, customerId);
            if (status == null) {
                throw new UserException("This order isn't in your account.");
            }
            if (!status.equals("delivered")) {
                throw new UserException("You can return products after the whole order has been delivered.");
            }
            Map<Integer, Line> returnable = new TreeMap<>();
            for (Line line : Rows.list(c, r -> new Line(r.getInt(1), r.getInt(2), r.getInt(3)), "SELECT ol.line_no, l.seller_id, "
                    + RETURNABLE + " FROM order_lines ol JOIN listings l USING (listing_id) WHERE ol.order_id = ?", orderId)) {
                returnable.put(line.lineNo(), line);
            }
            Map<Integer, Integer> returns = new TreeMap<>();
            for (Map.Entry<Integer, Integer> wanted : new TreeMap<>(quantities).entrySet()) {
                Line line = returnable.get(wanted.getKey());
                int quantity = wanted.getValue();
                if (line == null || quantity < 0 || quantity > line.quantity()) {
                    throw new UserException("You can't return more than you received. Check what you have already returned.");
                }
                if (quantity == 0) {
                    continue;
                }
                Integer returnId = returns.get(line.sellerId());
                if (returnId == null) {
                    returnId = Rows.first(c, r -> r.getInt(1),
                            "INSERT INTO return_requests(order_id, reason, status) VALUES (?, ?, 'requested') RETURNING return_id", orderId, why);
                    returns.put(line.sellerId(), returnId);
                }
                Rows.update(c, "INSERT INTO return_lines(return_id, order_id, line_no, quantity) VALUES (?, ?, ?, ?)",
                        returnId, orderId, line.lineNo(), quantity);
            }
            return returns.values().stream().sorted().toList();
        });
    }

    /** Returns that wait for a decision come first. */
    public List<Return> ofSeller(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return list(c, OF_SELLER, sellerId);
        });
    }

    /** Records the condition of the products that came back. */
    public void inspect(int staffId, int sellerId, int returnId, String condition) throws SQLException {
        String found = text(condition, "Describe the condition of the products.");
        db.transaction(c -> {
            lockOpen(c, staffId, sellerId, returnId);
            Rows.update(c, "INSERT INTO return_inspections(return_id, staff_id, condition) VALUES (?, ?, ?)", returnId, staffId, found);
            return null;
        });
    }

    /** What the customer gets back if the return is approved now. */
    public Return.Refund refund(int staffId, int sellerId, int returnId) throws SQLException {
        return db.transaction(c -> refund(c, lockOpen(c, staffId, sellerId, returnId), returnId));
    }

    /**
     * Approves the return and refunds it. The refund must still be the agreed one. With restock the
     * products go back to the batches they came from.
     */
    public void approve(int staffId, int sellerId, int returnId, boolean restock, Return.Refund agreed) throws SQLException {
        db.transaction(c -> {
            int orderId = lockOpen(c, staffId, sellerId, returnId);
            if (Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM return_inspections WHERE return_id = ? LIMIT 1", returnId) == null) {
                throw new UserException("Inspect the products before you approve the return.");
            }
            Return.Refund refund = refund(c, orderId, returnId);
            if (!refund.equals(agreed)) {
                throw new UserException("Another return of this order was approved in the meantime and changed the refund. Check the amount again.");
            }
            Rows.update(c, "UPDATE return_requests SET status = 'approved' WHERE return_id = ?", returnId);
            if (refund.cardCents() > 0) {
                Rows.update(c, """
                        INSERT INTO payment_transactions(payment_id, order_id, return_id, kind, status, amount_cents)
                        SELECT payment_id, order_id, ?, 'refund', 'approved', ? FROM payments WHERE order_id = ?""",
                        returnId, refund.cardCents(), orderId);
            }
            if (refund.giftCardCents() > 0) {
                // The card that paid may belong to someone else, so the customer gets a new one.
                Rows.update(c, """
                        INSERT INTO gift_cards(buyer_customer_id, code, initial_cents, balance_cents)
                        SELECT customer_id, ?, ?, ? FROM orders WHERE order_id = ?""",
                        GiftCardService.newCode("RETURN" + returnId), refund.giftCardCents(), refund.giftCardCents(), orderId);
            }
            if (restock) {
                restock(c, staffId, orderId, returnId);
            }
            Shipments.notify(c, orderId, "Your return " + returnId + " of order " + orderId + " was approved. Refund: "
                    + Money.format(refund.totalCents())
                    + (refund.giftCardCents() == 0 ? "." : ", of which " + Money.format(refund.giftCardCents()) + " as a new gift card."));
            return null;
        });
    }

    /** The customer is told why. Products that never arrived can be rejected without an inspection. */
    public void reject(int staffId, int sellerId, int returnId, String reason) throws SQLException {
        String why = text(reason, "Enter why the return is rejected.");
        db.transaction(c -> {
            int orderId = lockOpen(c, staffId, sellerId, returnId);
            Rows.update(c, "UPDATE return_requests SET status = 'rejected' WHERE return_id = ?", returnId);
            Shipments.notify(c, orderId, "Your return " + returnId + " of order " + orderId + " was rejected: " + why);
            return null;
        });
    }

    private static String text(String typed, String missing) {
        String text = typed.strip();
        if (text.isEmpty()) {
            throw new UserException(missing);
        }
        if (text.length() > MAX_TEXT) {
            throw new UserException("Use at most " + MAX_TEXT + " characters.");
        }
        return text;
    }

    /** Locks the order before the return, like every other change of an order, and returns the order. */
    private static int lockOpen(Connection c, int staffId, int sellerId, int returnId) throws SQLException {
        SellerService.check(c, staffId, sellerId);
        Integer orderId = Rows.first(c, r -> r.getInt(1), "SELECT o.order_id FROM orders o JOIN return_requests r USING (order_id)"
                + " WHERE r.return_id = ? AND " + OF_SELLER + " FOR UPDATE OF o", returnId, sellerId);
        String status = orderId == null ? null : Rows.first(c, r -> r.getString(1),
                "SELECT status FROM return_requests WHERE return_id = ? FOR UPDATE", returnId);
        if (status == null) {
            throw new UserException("This return isn't for the products of this seller.");
        }
        if (!status.equals("requested")) {
            throw new UserException("This return has already been " + status + ".");
        }
        return orderId;
    }

    /**
     * The customer gets back the share of the price that was really paid: of an order of 500 that cost 400
     * after discounts, a product of 100 is refunded with 80. Shares are rounded down for everything returned
     * so far, so when the whole order has come back, the refunds add up to exactly the amount paid.
     */
    private static Return.Refund refund(Connection c, int orderId, int returnId) throws SQLException {
        Amounts a = Rows.first(c, r -> new Amounts(r.getLong(1), r.getLong(2), r.getLong(3), r.getLong(4), r.getLong(5), r.getLong(6)), """
                SELECT o.total_cents,
                       (SELECT COALESCE(SUM(amount_cents), 0) FROM payment_transactions t
                        WHERE t.order_id = o.order_id AND t.kind = 'capture' AND t.status = 'approved'),
                       (SELECT COALESCE(SUM(amount_cents), 0) FROM gift_card_uses u WHERE u.order_id = o.order_id),
                       (SELECT COALESCE(SUM(rl.quantity::bigint * ol.unit_price_cents), 0)
                        FROM return_lines rl JOIN order_lines ol USING (order_id, line_no) JOIN return_requests r USING (return_id, order_id)
                        WHERE rl.order_id = o.order_id AND (r.status = 'approved' OR r.return_id = ?)),
                       (SELECT COALESCE(SUM(amount_cents), 0) FROM payment_transactions t
                        WHERE t.order_id = o.order_id AND t.kind = 'refund' AND t.status = 'approved'),
                       (SELECT COALESCE(SUM(g.initial_cents), 0) FROM gift_cards g JOIN return_requests r
                        ON starts_with(g.code,""" + CODE_PREFIX + """
                ) WHERE r.order_id = o.order_id)
                FROM orders o WHERE o.order_id = ?""", returnId, orderId);
        return new Return.Refund(Math.max(0, share(a.paid(), a) - a.refunded()),
                Math.max(0, share(a.giftCards(), a) - a.refundedToGiftCards()));
    }

    private static long share(long amount, Amounts a) {
        return a.total() == 0 ? 0 : amount * a.returned() / a.total();
    }

    /** No trigger changes the stock here, so the position, the batch and the movement are written together. */
    private static void restock(Connection c, int staffId, int orderId, int returnId) throws SQLException {
        List<Line> lines = Rows.list(c, r -> new Line(r.getInt(1), 0, r.getInt(2)),
                "SELECT line_no, quantity FROM return_lines WHERE return_id = ? ORDER BY line_no", returnId);
        // The same order of locks as the checkout.
        Rows.list(c, r -> r.getInt(1), """
                SELECT 1 FROM stock_positions s
                WHERE EXISTS (SELECT 1 FROM stock_reservations x JOIN return_lines rl USING (order_id, line_no)
                              WHERE rl.return_id = ? AND x.seller_id = s.seller_id AND x.variant_id = s.variant_id
                                AND x.warehouse_id = s.warehouse_id)
                ORDER BY s.seller_id, s.variant_id, s.warehouse_id FOR UPDATE OF s""", returnId);
        for (Line line : lines) {
            String taken = "order " + orderId + " line " + line.lineNo();
            int left = line.quantity();
            // What the line took from each batch, without the units that are already back.
            for (Batch batch : Rows.list(c, r -> new Batch(r.getInt(1), r.getInt(2)), """
                    SELECT batch_id, -SUM(quantity_delta) FROM stock_movements WHERE reason IN (?, ?)
                    GROUP BY batch_id HAVING SUM(quantity_delta) < 0 ORDER BY batch_id""", taken, taken + " returned")) {
                int units = Math.min(left, batch.quantity());
                if (units > 0) {
                    Rows.update(c, "UPDATE stock_batches SET quantity = quantity + ? WHERE batch_id = ?", units, batch.id());
                    Rows.update(c, "INSERT INTO stock_movements(batch_id, staff_id, quantity_delta, reason) VALUES (?, ?, ?, ?)",
                            batch.id(), staffId, units, taken + " returned");
                    Rows.update(c, """
                            UPDATE stock_positions s SET available_qty = available_qty + ? FROM stock_batches b
                            WHERE b.batch_id = ? AND s.seller_id = b.seller_id AND s.variant_id = b.variant_id
                              AND s.warehouse_id = b.warehouse_id""", units, batch.id());
                    left -= units;
                }
            }
            if (left > 0) {
                throw new UserException("The stock records of this order don't match. Approve the return without putting the products back into stock.");
            }
        }
    }
}
