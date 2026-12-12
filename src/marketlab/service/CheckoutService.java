package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Turns a cart into a paid order. Everything happens in one transaction, so a failure leaves no trace. */
public final class CheckoutService {

    /** A cart line with the identity of its stock. */
    private record Item(int listingId, int sellerId, int variantId, String name, int quantity, int priceCents, boolean active) {
    }

    private record Position(int sellerId, int variantId, int warehouseId, int available) {
    }

    private record Part(int warehouseId, int quantity) {
    }

    private record Batch(int id, int quantity) {
    }

    private record Method(boolean expired) {
    }

    private final Db db;
    private final CartService cart;

    public CheckoutService(Db db) {
        this.db = db;
        this.cart = new CartService(db);
    }

    /** The cart, the choices and the price, for the form. Nothing is reserved yet. */
    public Checkout prepare(int customerId) throws SQLException {
        return prepare(customerId, List.of(), List.of(), List.of());
    }

    /** Loads everything again and keeps the coupons and gift cards that can still be used. */
    public Checkout reload(int customerId, Checkout.Price before) throws SQLException {
        return prepare(customerId, before.couponCodes(), before.giftCardCodes(), List.of());
    }

    public Checkout addCoupon(int customerId, Checkout.Price before, String typed) throws SQLException {
        String code = code(typed);
        return prepare(customerId, Pricing.with(before.couponCodes(), code), before.giftCardCodes(), List.of(code));
    }

    public Checkout addGiftCard(int customerId, Checkout.Price before, String typed) throws SQLException {
        String code = code(typed);
        return prepare(customerId, before.couponCodes(), Pricing.with(before.giftCardCodes(), code), List.of(code));
    }

    /** Removes a coupon or a gift card. */
    public Checkout remove(int customerId, Checkout.Price before, String code) throws SQLException {
        return prepare(customerId, before.couponCodes().stream().filter(other -> !other.equals(code)).toList(),
                before.giftCardCodes().stream().filter(other -> !other.equals(code)).toList(), List.of());
    }

    private static String code(String typed) {
        String code = typed.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            throw new UserException("Enter a code first.");
        }
        return code;
    }

    private Checkout prepare(int customerId, List<String> coupons, List<String> giftCards, List<String> required) throws SQLException {
        List<CartLine> lines = cart.lines(customerId);
        return db.read(c -> new Checkout(lines, addresses(c, customerId), pickupPoints(c), paymentMethods(c, customerId),
                Pricing.price(c, customerId, coupons, giftCards, required)));
    }

    private static List<Option<Integer>> addresses(Connection c, int customerId) throws SQLException {
        return Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                SELECT a.address_id, a.label || ': ' || a.street || ', ' || a.postal_code || ' ' || t.name
                FROM addresses a JOIN cities t USING (city_id) WHERE a.account_id = ? ORDER BY a.address_id""", customerId);
    }

    private static List<Option<Integer>> pickupPoints(Connection c) throws SQLException {
        return Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                SELECT p.pickup_point_id, p.name || ', ' || t.name || ' (' || p.opening_hours || ')'
                FROM pickup_points p JOIN cities t USING (city_id) ORDER BY t.name, p.name""");
    }

    private static List<Option<Integer>> paymentMethods(Connection c, int customerId) throws SQLException {
        return Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                SELECT payment_method_id, initcap(replace(method_type, '_', ' ')) || ' ' || masked_number
                       || CASE WHEN expires_on < CURRENT_DATE THEN ' (expired)' ELSE '' END
                FROM payment_methods WHERE customer_id = ? ORDER BY payment_method_id""", customerId);
    }

    public Checkout.Placed place(int customerId, Checkout.Request request) throws SQLException {
        checkRequest(request);
        return db.transaction(c -> {
            // The cart stays locked, so pressing the button in two windows places one order.
            int cartId = CartService.lockCart(c, customerId);
            List<Item> items = items(c, cartId);
            checkOwnRecords(c, customerId, request);
            List<Position> stock = lockStock(c, cartId);

            Checkout.Price agreed = request.agreed();
            Pricing.lock(c, agreed);
            Checkout.Price price = Pricing.price(c, customerId, agreed.couponCodes(), agreed.giftCardCodes(),
                    Stream.concat(agreed.couponCodes().stream(), agreed.giftCardCodes().stream()).toList());
            if (price.totalCents() > Integer.MAX_VALUE) {
                throw new UserException("This order is too large. Split it into smaller orders.");
            }
            if (!price.equals(agreed)) {
                throw new UserException("The price has changed. The new amount is " + Money.format(price.payCents())
                        + ". Check your cart before you order.");
            }

            int orderId = insertOrder(c, customerId, request, price.totalCents());
            for (int i = 0; i < items.size(); i++) {
                Item item = items.get(i);
                int lineNo = i + 1;
                Rows.update(c, "INSERT INTO order_lines(order_id, line_no, listing_id, quantity, unit_price_cents) VALUES (?, ?, ?, ?, ?)",
                        orderId, lineNo, item.listingId(), item.quantity(), item.priceCents());
                for (Part part : allocate(item, stock)) {
                    reserve(c, orderId, lineNo, item, part);
                }
            }
            Rows.update(c, "INSERT INTO order_status_events(order_id, status) VALUES (?, 'placed')", orderId);
            pay(c, customerId, orderId, request.paymentMethodId(), price.payCents());
            useCodes(c, orderId, price);
            invoice(c, orderId);
            Rows.update(c, "DELETE FROM cart_lines WHERE cart_id = ?", cartId);
            return new Checkout.Placed(orderId, price.payCents(), price.giftCardCents());
        });
    }

    private static void checkRequest(Checkout.Request request) {
        if ((request.shippingAddressId() == null) == (request.pickupPointId() == null)) {
            throw new UserException("Choose a delivery address or a pickup point.");
        }
        if (request.billingAddressId() == null) {
            throw new UserException("Choose a billing address.");
        }
        if (request.paymentMethodId() == null) {
            throw new UserException("Choose a payment method.");
        }
    }

    /** The lines in a fixed order. FOR SHARE keeps sellers from changing a price until the order is saved. */
    private static List<Item> items(Connection c, int cartId) throws SQLException {
        List<Item> items = Rows.list(c, r -> new Item(r.getInt(1), r.getInt(2), r.getInt(3), r.getString(4), r.getInt(5),
                r.getInt(6), r.getBoolean(7)), """
                SELECT l.listing_id, l.seller_id, l.variant_id, p.name || ' (' || v.variant_name || ')', cl.quantity,
                       l.price_cents, l.active
                FROM cart_lines cl JOIN listings l USING (listing_id) JOIN variants v USING (variant_id)
                JOIN products p USING (product_id)
                WHERE cl.cart_id = ? ORDER BY l.listing_id FOR SHARE OF l""", cartId);
        if (items.isEmpty()) {
            throw new UserException("Your cart is empty.");
        }
        for (Item item : items) {
            if (!item.active()) {
                throw new UserException(item.name() + " is no longer sold. Remove it from your cart.");
            }
        }
        return items;
    }

    /** The database also rejects another customer's records; here the customer gets a clear message. */
    private static void checkOwnRecords(Connection c, int customerId, Checkout.Request request) throws SQLException {
        for (Integer addressId : new Integer[] {request.billingAddressId(), request.shippingAddressId()}) {
            if (addressId != null && Rows.first(c, r -> r.getInt(1),
                    "SELECT 1 FROM addresses WHERE address_id = ? AND account_id = ?", addressId, customerId) == null) {
                throw new UserException("This address is no longer in your account.");
            }
        }
        Method method = Rows.first(c, r -> new Method(r.getBoolean(1)), """
                SELECT COALESCE(expires_on < CURRENT_DATE, FALSE) FROM payment_methods
                WHERE payment_method_id = ? AND customer_id = ?""", request.paymentMethodId(), customerId);
        if (method == null) {
            throw new UserException("This payment method is no longer in your account.");
        }
        if (method.expired()) {
            throw new UserException("This payment method has expired. Choose another one.");
        }
    }

    /**
     * Locks the stock of the whole cart at once and always in the same order. A second order for the
     * same products waits here, then sees what is left; two orders can't block each other.
     */
    private static List<Position> lockStock(Connection c, int cartId) throws SQLException {
        return Rows.list(c, r -> new Position(r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4)), """
                SELECT s.seller_id, s.variant_id, s.warehouse_id, s.available_qty
                FROM stock_positions s
                WHERE EXISTS (SELECT 1 FROM cart_lines cl JOIN listings l USING (listing_id)
                              WHERE cl.cart_id = ? AND l.seller_id = s.seller_id AND l.variant_id = s.variant_id)
                ORDER BY s.seller_id, s.variant_id, s.warehouse_id FOR UPDATE OF s""", cartId);
    }

    /** Takes the fullest warehouse first, which gives the fewest packages. */
    private static List<Part> allocate(Item item, List<Position> stock) {
        List<Position> own = stock.stream()
                .filter(p -> p.sellerId() == item.sellerId() && p.variantId() == item.variantId() && p.available() > 0)
                .sorted(Comparator.comparingInt(Position::available).reversed().thenComparingInt(Position::warehouseId)).toList();
        List<Part> parts = new ArrayList<>();
        int missing = item.quantity();
        for (Position position : own) {
            int taken = Math.min(missing, position.available());
            if (taken > 0) {
                parts.add(new Part(position.warehouseId(), taken));
                missing -= taken;
            }
        }
        if (missing > 0) {
            int left = item.quantity() - missing;
            throw new UserException(left == 0 ? item.name() + " is out of stock. Remove it from your cart."
                    : "Only " + left + " of " + item.name() + " left in stock. Change the quantity in your cart.");
        }
        return parts;
    }

    private static int insertOrder(Connection c, int customerId, Checkout.Request request, long total) throws SQLException {
        return Rows.first(c, r -> r.getInt(1), """
                INSERT INTO orders(customer_id, address_id, shipping_address_id, pickup_point_id, status, total_cents)
                VALUES (?, ?, ?::int, ?::int, 'placed', ?) RETURNING order_id""", customerId, request.billingAddressId(),
                request.shippingAddressId(), request.pickupPointId(), (int) total);
    }

    /**
     * The reserved_stock trigger lowers stock_positions.available_qty. Only the batches are updated here,
     * oldest first. The reason names the order line, so that a cancellation can find its batches again.
     */
    private static void reserve(Connection c, int orderId, int lineNo, Item item, Part part) throws SQLException {
        Rows.update(c, """
                INSERT INTO stock_reservations(order_id, line_no, seller_id, variant_id, warehouse_id, quantity)
                VALUES (?, ?, ?, ?, ?, ?)""", orderId, lineNo, item.sellerId(), item.variantId(), part.warehouseId(), part.quantity());
        List<Batch> batches = Rows.list(c, r -> new Batch(r.getInt(1), r.getInt(2)), """
                SELECT batch_id, quantity FROM stock_batches
                WHERE seller_id = ? AND variant_id = ? AND warehouse_id = ? AND quantity > 0
                ORDER BY received_at, batch_id FOR UPDATE""", item.sellerId(), item.variantId(), part.warehouseId());
        int missing = part.quantity();
        for (Batch batch : batches) {
            int taken = Math.min(missing, batch.quantity());
            if (taken > 0) {
                Rows.update(c, "UPDATE stock_batches SET quantity = quantity - ? WHERE batch_id = ?", taken, batch.id());
                Rows.update(c, "INSERT INTO stock_movements(batch_id, quantity_delta, reason) VALUES (?, ?, ?)",
                        batch.id(), -taken, "order " + orderId + " line " + lineNo);
                missing -= taken;
            }
        }
        if (missing > 0) {
            throw new UserException("The stock records of " + item.name() + " don't match. The order wasn't placed.");
        }
    }

    /** A simulated payment that always succeeds. */
    private static void pay(Connection c, int customerId, int orderId, int methodId, long amount) throws SQLException {
        int paymentId = Rows.first(c, r -> r.getInt(1), """
                INSERT INTO payments(order_id, payment_method_id, customer_id, status, amount_cents)
                VALUES (?, ?, ?, 'paid', ?) RETURNING payment_id""", orderId, methodId, customerId, (int) amount);
        Rows.update(c, """
                INSERT INTO payment_transactions(payment_id, order_id, kind, status, amount_cents)
                VALUES (?, ?, 'capture', 'approved', ?)""", paymentId, orderId, (int) amount);
    }

    /** The gift_card_balance trigger lowers the balance of the cards. */
    private static void useCodes(Connection c, int orderId, Checkout.Price price) throws SQLException {
        for (Checkout.Coupon coupon : price.coupons()) {
            Rows.update(c, "INSERT INTO coupon_redemptions(coupon_id, order_id) VALUES (?, ?)", coupon.id(), orderId);
        }
        for (Checkout.GiftCard card : price.giftCards()) {
            Rows.update(c, "INSERT INTO gift_card_uses(gift_card_id, order_id, amount_cents) VALUES (?, ?, ?)",
                    card.id(), orderId, (int) card.cents());
        }
    }

    /** The VAT rate is the standard rate of the country of the billing address. Prices include it. */
    private static void invoice(Connection c, int orderId) throws SQLException {
        Rows.update(c, "INSERT INTO invoices(order_id, total_cents) SELECT order_id, total_cents FROM orders WHERE order_id = ?", orderId);
        Rows.update(c, """
                INSERT INTO invoice_lines(invoice_id, line_no, order_id, order_line_no, amount_cents, tax_rate_id)
                SELECT i.invoice_id, l.line_no, l.order_id, l.line_no, l.quantity * l.unit_price_cents,
                       (SELECT t.tax_rate_id FROM orders o JOIN addresses a USING (address_id) JOIN cities y USING (city_id)
                        JOIN tax_rates t USING (country_code) WHERE o.order_id = l.order_id
                        ORDER BY (t.name = 'Standard VAT') DESC, t.rate_percent DESC LIMIT 1)
                FROM order_lines l JOIN invoices i USING (order_id) WHERE l.order_id = ?""", orderId);
    }
}
