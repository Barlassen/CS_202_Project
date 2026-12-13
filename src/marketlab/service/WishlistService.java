package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Named lists in which a customer saves offers for later. */
public final class WishlistService {

    /** A saved offer. The seller may have stopped selling it. */
    public record Item(int listingId, String product, String variant, String seller, int priceCents, int stock, boolean active) {
        public String availability() {
            return !active ? "No longer sold" : stock == 0 ? "Out of stock" : stock + " in stock";
        }
    }

    private final Db db;

    public WishlistService(Db db) {
        this.db = db;
    }

    public List<Option<Integer>> lists(int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)),
                "SELECT wishlist_id, name FROM wishlists WHERE customer_id = ? ORDER BY name, wishlist_id", customerId));
    }

    public List<Item> items(int customerId, int wishlistId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Item(r.getInt(1), r.getString(2), r.getString(3), r.getString(4), r.getInt(5),
                r.getInt(6), r.getBoolean(7)), """
                SELECT l.listing_id, p.name, v.variant_name, s.name, l.price_cents,
                       (SELECT COALESCE(SUM(sp.available_qty), 0) FROM stock_positions sp
                        WHERE sp.seller_id = l.seller_id AND sp.variant_id = l.variant_id),
                       l.active
                FROM wishlists w JOIN wishlist_items i USING (wishlist_id) JOIN listings l USING (listing_id)
                JOIN variants v USING (variant_id) JOIN products p USING (product_id) JOIN seller_organizations s USING (seller_id)
                WHERE w.wishlist_id = ? AND w.customer_id = ? ORDER BY p.name, v.variant_name, s.name, l.listing_id""", wishlistId, customerId));
    }

    /** Returns the number of the new list. */
    public int create(int customerId, String name) throws SQLException {
        return db.transaction(c -> create(c, customerId, name));
    }

    private static int create(Connection c, int customerId, String name) throws SQLException {
        String checked = freeName(c, customerId, null, name);
        return Rows.first(c, r -> r.getInt(1), "INSERT INTO wishlists(customer_id, name) VALUES (?, ?) RETURNING wishlist_id",
                customerId, checked);
    }

    public void rename(int customerId, int wishlistId, String name) throws SQLException {
        db.transaction(c -> {
            String checked = freeName(c, customerId, wishlistId, name);
            lock(c, customerId, wishlistId);
            return Rows.update(c, "UPDATE wishlists SET name = ? WHERE wishlist_id = ?", checked, wishlistId);
        });
    }

    /** Deletes the list together with what is saved in it. */
    public void delete(int customerId, int wishlistId) throws SQLException {
        db.transaction(c -> {
            lock(c, customerId, wishlistId);
            Rows.update(c, "DELETE FROM wishlist_items WHERE wishlist_id = ?", wishlistId);
            return Rows.update(c, "DELETE FROM wishlists WHERE wishlist_id = ?", wishlistId);
        });
    }

    /** Saves an offer in a list. Without a list, a new one with this name is made. */
    public void save(int customerId, Integer wishlistId, String newName, int listingId) throws SQLException {
        db.transaction(c -> {
            int list = wishlistId == null ? create(c, customerId, newName) : wishlistId;
            lock(c, customerId, list);
            if (Rows.update(c, "INSERT INTO wishlist_items(wishlist_id, listing_id) VALUES (?, ?) ON CONFLICT DO NOTHING", list, listingId) == 0) {
                throw new UserException("This offer is already in that wishlist.");
            }
            return null;
        });
    }

    public void remove(int customerId, int wishlistId, int listingId) throws SQLException {
        db.transaction(c -> {
            lock(c, customerId, wishlistId);
            return Rows.update(c, "DELETE FROM wishlist_items WHERE wishlist_id = ? AND listing_id = ?", wishlistId, listingId);
        });
    }

    private static void lock(Connection c, int customerId, int wishlistId) throws SQLException {
        if (Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM wishlists WHERE wishlist_id = ? AND customer_id = ? FOR UPDATE",
                wishlistId, customerId) == null) {
            throw new UserException("This wishlist no longer exists.");
        }
    }

    /** Two lists of a customer can't have the same name. The lock on the customer keeps that true for simultaneous changes. */
    private static String freeName(Connection c, int customerId, Integer except, String name) throws SQLException {
        String checked = Input.text(name, "Enter a name for the wishlist.");
        Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM customers WHERE account_id = ? FOR NO KEY UPDATE", customerId);
        if (Rows.first(c, r -> r.getInt(1), """
                SELECT 1 FROM wishlists WHERE customer_id = ? AND lower(name) = lower(?) AND wishlist_id IS DISTINCT FROM ?::int""",
                customerId, checked, except) != null) {
            throw new UserException("You already have a wishlist with this name.");
        }
        return checked;
    }
}
