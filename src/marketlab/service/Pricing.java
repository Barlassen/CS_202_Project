package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import marketlab.db.UserException;

/** Calculates what a cart costs. The form and the order use the same rules. */
final class Pricing {

    private record SellerTotal(int sellerId, long cents) {
    }

    private record Tier(String name, int percent) {
    }

    private record StoredCoupon(int id, int sellerId, String seller, int percent, String startsOn, String endsOn,
                                boolean early, boolean late, boolean usedUp) {
    }

    private record StoredCard(int id, long balanceCents) {
    }

    private Pricing() {
    }

    /**
     * Keeps coupons and gift cards as they are until the order is saved. A second order for the last
     * use of a coupon waits here. The locks are always taken in the same order.
     */
    static void lock(Connection c, Checkout.Price price) throws SQLException {
        Rows.list(c, r -> r.getInt(1), """
                SELECT c.coupon_id FROM coupons c JOIN promotions p USING (promotion_id)
                WHERE c.code = ANY(?) ORDER BY c.coupon_id FOR UPDATE OF c FOR SHARE OF p""",
                (Object) price.couponCodes().toArray(new String[0]));
        Rows.list(c, r -> r.getInt(1), "SELECT gift_card_id FROM gift_cards WHERE code = ANY(?) ORDER BY gift_card_id FOR UPDATE",
                (Object) price.giftCardCodes().toArray(new String[0]));
    }

    /**
     * The price of the customer's cart. A code in required that can't be used is an error;
     * any other code that can't be used is left out.
     */
    static Checkout.Price price(Connection c, int customerId, List<String> couponCodes, List<String> giftCardCodes,
                                Collection<String> required) throws SQLException {
        Map<Integer, Long> sellers = Rows.list(c, r -> new SellerTotal(r.getInt(1), r.getLong(2)), """
                SELECT l.seller_id, SUM(cl.quantity::bigint * l.price_cents)
                FROM carts JOIN cart_lines cl USING (cart_id) JOIN listings l USING (listing_id)
                WHERE carts.customer_id = ? GROUP BY l.seller_id""", customerId)
                .stream().collect(Collectors.toMap(SellerTotal::sellerId, SellerTotal::cents));
        Tier tier = Rows.first(c, r -> new Tier(r.getString(1), r.getInt(2)), """
                SELECT t.name, COALESCE(t.discount_percent, 0)
                FROM customers c LEFT JOIN loyalty_tiers t USING (tier_id) WHERE c.account_id = ?""", customerId);
        long total = sellers.values().stream().mapToLong(Long::longValue).sum();
        Checkout.Price price = new Checkout.Price(total, tier.name(), tier.percent(), List.of(), List.of());

        for (String code : couponCodes) {
            try {
                Checkout.Coupon coupon = coupon(c, code, price, sellers);
                price = new Checkout.Price(total, tier.name(), tier.percent(), with(price.coupons(), coupon), List.of());
            } catch (UserException e) {
                throwIfRequired(e, code, required);
            }
        }
        for (String code : giftCardCodes) {
            try {
                Checkout.GiftCard card = giftCard(c, code, price);
                price = new Checkout.Price(total, tier.name(), tier.percent(), price.coupons(), with(price.giftCards(), card));
            } catch (UserException e) {
                throwIfRequired(e, code, required);
            }
        }
        return price;
    }

    private static void throwIfRequired(UserException e, String code, Collection<String> required) {
        if (required.contains(code)) {
            throw e;
        }
    }

    static <T> List<T> with(List<T> list, T added) {
        List<T> longer = new ArrayList<>(list);
        longer.add(added);
        return List.copyOf(longer);
    }

    /** A coupon lowers only the products of the seller who issued it, after the loyalty discount. */
    private static Checkout.Coupon coupon(Connection c, String code, Checkout.Price price, Map<Integer, Long> sellers) throws SQLException {
        StoredCoupon coupon = Rows.first(c, r -> new StoredCoupon(r.getInt(1), r.getInt(2), r.getString(3), r.getInt(4),
                r.getString(5), r.getString(6), r.getBoolean(7), r.getBoolean(8), r.getBoolean(9)), """
                SELECT c.coupon_id, s.seller_id, s.name, p.discount_percent,
                       to_char(p.starts_at, 'YYYY-MM-DD HH24:MI'), to_char(p.ends_at, 'YYYY-MM-DD HH24:MI'),
                       LOCALTIMESTAMP < p.starts_at, LOCALTIMESTAMP > p.ends_at,
                       (SELECT COUNT(*) FROM coupon_redemptions r WHERE r.coupon_id = c.coupon_id) >= c.max_uses
                FROM coupons c JOIN promotions p USING (promotion_id) JOIN seller_organizations s USING (seller_id)
                WHERE c.code = ?""", code);
        if (coupon == null) {
            throw new UserException("There's no coupon with the code " + code + ".");
        }
        if (coupon.early()) {
            throw new UserException("Coupon " + code + " can be used from " + coupon.startsOn() + ".");
        }
        if (coupon.late()) {
            throw new UserException("Coupon " + code + " ended on " + coupon.endsOn() + ".");
        }
        if (coupon.usedUp()) {
            throw new UserException("Coupon " + code + " has been used up.");
        }
        Long sellerTotal = sellers.get(coupon.sellerId());
        if (sellerTotal == null) {
            throw new UserException("Coupon " + code + " is for products of " + coupon.seller() + ". There are none in your cart.");
        }
        for (Checkout.Coupon used : price.coupons()) {
            if (used.sellerId() == coupon.sellerId()) {
                throw new UserException("You can use one coupon per seller. " + used.code() + " is already used for " + coupon.seller() + ".");
            }
        }
        long afterLoyalty = sellerTotal - sellerTotal * price.loyaltyPercent() / 100;
        // The rounding of several sellers can differ by a cent from the rounding of the whole order.
        long cents = Math.min(afterLoyalty * coupon.percent() / 100, price.payCents());
        return new Checkout.Coupon(coupon.id(), code, coupon.sellerId(), coupon.seller(), coupon.percent(), cents);
    }

    private static Checkout.GiftCard giftCard(Connection c, String code, Checkout.Price price) throws SQLException {
        StoredCard card = Rows.first(c, r -> new StoredCard(r.getInt(1), r.getLong(2)),
                "SELECT gift_card_id, balance_cents FROM gift_cards WHERE code = ?", code);
        if (card == null) {
            throw new UserException("There's no gift card with the code " + code + ".");
        }
        if (price.giftCardCodes().contains(code)) {
            throw new UserException("Gift card " + code + " is already added.");
        }
        if (card.balanceCents() == 0) {
            throw new UserException("Gift card " + code + " has no balance left.");
        }
        if (price.payCents() == 0) {
            throw new UserException("Gift card " + code + " isn't needed. There's nothing left to pay.");
        }
        return new Checkout.GiftCard(card.id(), code, Math.min(card.balanceCents(), price.payCents()));
    }
}
