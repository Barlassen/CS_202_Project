package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** What a seller offers and for how much. A listing is never deleted, because old orders refer to it. */
public final class ListingService {

    public static final int MAX_PRICE_CENTS = 1_000_000_00;

    public record Listing(int id, String product, String variant, String sku, int priceCents, int stock, boolean active) {
    }

    public record PriceChange(LocalDateTime at, int oldCents, int newCents) {
    }

    private final Db db;

    public ListingService(Db db) {
        this.db = db;
    }

    public List<Listing> ofSeller(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Listing(r.getInt(1), r.getString(2), r.getString(3), r.getString(4), r.getInt(5),
                    r.getInt(6), r.getBoolean(7)), """
                    SELECT l.listing_id, p.name, v.variant_name, v.sku, l.price_cents,
                           (SELECT COALESCE(SUM(sp.available_qty), 0) FROM stock_positions sp
                            WHERE sp.seller_id = l.seller_id AND sp.variant_id = l.variant_id),
                           l.active
                    FROM listings l JOIN variants v USING (variant_id) JOIN products p USING (product_id)
                    WHERE l.seller_id = ? ORDER BY p.name, v.variant_name""", sellerId);
        });
    }

    /** Newest change first. */
    public List<PriceChange> priceChanges(int staffId, int sellerId, int listingId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new PriceChange(r.getObject(1, LocalDateTime.class), r.getInt(2), r.getInt(3)), """
                    SELECT h.changed_at, h.old_price_cents, h.new_price_cents
                    FROM price_history h JOIN listings l USING (listing_id)
                    WHERE h.listing_id = ? AND l.seller_id = ? ORDER BY h.changed_at DESC, h.price_history_id DESC""",
                    listingId, sellerId);
        });
    }

    /** The products this seller doesn't offer yet. */
    public List<Option<Integer>> unlisted(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                    SELECT v.variant_id, p.name || ' (' || v.variant_name || '), ' || v.sku
                    FROM variants v JOIN products p USING (product_id)
                    WHERE NOT EXISTS (SELECT 1 FROM listings l WHERE l.variant_id = v.variant_id AND l.seller_id = ?)
                    ORDER BY p.name, v.variant_name""", sellerId);
        });
    }

    public int add(int staffId, int sellerId, Integer variantId, int priceCents) throws SQLException {
        if (variantId == null) {
            throw new UserException("Choose a product.");
        }
        checkPrice(priceCents);
        return db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            Integer id = Rows.first(c, r -> r.getInt(1), """
                    INSERT INTO listings(seller_id, variant_id, price_cents) VALUES (?, ?, ?)
                    ON CONFLICT (seller_id, variant_id) DO NOTHING RETURNING listing_id""", sellerId, variantId, priceCents);
            if (id == null) {
                throw new UserException("This seller already offers this product.");
            }
            return id;
        });
    }

    /** Orders keep the price they were placed with; carts show the new one. */
    public void changePrice(int staffId, int sellerId, int listingId, int priceCents) throws SQLException {
        checkPrice(priceCents);
        db.transaction(c -> {
            int old = lock(c, staffId, sellerId, listingId);
            if (old == priceCents) {
                throw new UserException("The price is already " + Money.format(priceCents) + ".");
            }
            Rows.update(c, "UPDATE listings SET price_cents = ? WHERE listing_id = ?", priceCents, listingId);
            Rows.update(c, "INSERT INTO price_history(listing_id, old_price_cents, new_price_cents) VALUES (?, ?, ?)",
                    listingId, old, priceCents);
            return null;
        });
    }

    /** Customers can't find or order a product that isn't active. Orders that were already placed don't change. */
    public void setActive(int staffId, int sellerId, int listingId, boolean active) throws SQLException {
        db.transaction(c -> {
            lock(c, staffId, sellerId, listingId);
            return Rows.update(c, "UPDATE listings SET active = ? WHERE listing_id = ?", active, listingId);
        });
    }

    /** Returns the price. A checkout also locks the listing, so its price can't change while an order is being saved. */
    private static int lock(Connection c, int staffId, int sellerId, int listingId) throws SQLException {
        SellerService.check(c, staffId, sellerId);
        Integer price = Rows.first(c, r -> r.getInt(1),
                "SELECT price_cents FROM listings WHERE listing_id = ? AND seller_id = ? FOR UPDATE", listingId, sellerId);
        if (price == null) {
            throw new UserException("This seller doesn't have this listing.");
        }
        return price;
    }

    private static void checkPrice(int cents) {
        if (cents < 1 || cents > MAX_PRICE_CENTS) {
            throw new UserException("Enter a price between " + Money.format(1) + " and " + Money.format(MAX_PRICE_CENTS) + ".");
        }
    }
}
