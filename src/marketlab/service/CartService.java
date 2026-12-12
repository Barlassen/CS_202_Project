package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** The customer's saved cart. It doesn't hold stock: that happens when the order is placed. */
public final class CartService {

    private record Listing(boolean active, int stock) {
    }

    private final Db db;

    public CartService(Db db) {
        this.db = db;
    }

    public List<CartLine> lines(int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new CartLine(r.getInt(1), r.getString(2), r.getString(3), r.getString(4),
                r.getInt(5), r.getInt(6), r.getInt(7), r.getBoolean(8)), """
                SELECT l.listing_id, p.name, v.variant_name, s.name, l.price_cents, cl.quantity,
                       (SELECT COALESCE(SUM(sp.available_qty), 0) FROM stock_positions sp
                        WHERE sp.seller_id = l.seller_id AND sp.variant_id = l.variant_id),
                       l.active
                FROM carts k JOIN cart_lines cl USING (cart_id) JOIN listings l USING (listing_id)
                JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                JOIN seller_organizations s USING (seller_id)
                WHERE k.customer_id = ? ORDER BY s.name, p.name, v.variant_name, l.listing_id""", customerId));
    }

    /** Adds to what is already in the cart and returns the new quantity of this listing. */
    public int add(int customerId, int listingId, int quantity) throws SQLException {
        checkQuantity(quantity);
        return db.transaction(c -> {
            int cart = lockCart(c, customerId);
            Integer inCart = Rows.first(c, r -> r.getInt(1),
                    "SELECT quantity FROM cart_lines WHERE cart_id = ? AND listing_id = ?", cart, listingId);
            int before = inCart == null ? 0 : inCart;
            checkStock(c, listingId, (long) before + quantity, before);
            Rows.update(c, """
                    INSERT INTO cart_lines(cart_id, listing_id, quantity) VALUES (?, ?, ?)
                    ON CONFLICT (cart_id, listing_id) DO UPDATE SET quantity = EXCLUDED.quantity""",
                    cart, listingId, before + quantity);
            return before + quantity;
        });
    }

    public void changeQuantity(int customerId, int listingId, int quantity) throws SQLException {
        checkQuantity(quantity);
        db.transaction(c -> {
            int cart = lockCart(c, customerId);
            checkStock(c, listingId, quantity, 0);
            if (Rows.update(c, "UPDATE cart_lines SET quantity = ? WHERE cart_id = ? AND listing_id = ?",
                    quantity, cart, listingId) == 0) {
                throw new UserException("This product is no longer in your cart.");
            }
            return null;
        });
    }

    /** Removing a line that is already gone isn't an error. */
    public void remove(int customerId, int listingId) throws SQLException {
        db.transaction(c -> Rows.update(c, "DELETE FROM cart_lines WHERE cart_id = ? AND listing_id = ?",
                lockCart(c, customerId), listingId));
    }

    /** Creates the cart if needed. The row stays locked, so two windows can't change one cart at the same time. */
    private static int lockCart(Connection c, int customerId) throws SQLException {
        return Rows.first(c, r -> r.getInt(1), """
                INSERT INTO carts(customer_id) VALUES (?)
                ON CONFLICT (customer_id) DO UPDATE SET updated_at = CURRENT_TIMESTAMP RETURNING cart_id""", customerId);
    }

    private static void checkQuantity(int quantity) {
        if (quantity < 1) {
            throw new UserException("Enter a quantity of 1 or more.");
        }
    }

    private static void checkStock(Connection c, int listingId, long wanted, int inCart) throws SQLException {
        Listing listing = Rows.first(c, r -> new Listing(r.getBoolean(1), r.getInt(2)), """
                SELECT l.active, (SELECT COALESCE(SUM(sp.available_qty), 0) FROM stock_positions sp
                                  WHERE sp.seller_id = l.seller_id AND sp.variant_id = l.variant_id)
                FROM listings l WHERE l.listing_id = ?""", listingId);
        if (listing == null || !listing.active()) {
            throw new UserException("This seller no longer offers the product.");
        }
        if (listing.stock() == 0) {
            throw new UserException("This product is out of stock.");
        }
        if (wanted > listing.stock()) {
            throw new UserException("Only " + listing.stock() + " left in stock."
                    + (inCart > 0 ? " Your cart already has " + inCart + "." : ""));
        }
    }
}
