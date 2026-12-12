package marketlab.service;

import java.util.List;

/** What the customer chooses from and pays when placing an order. */
public record Checkout(List<CartLine> lines, List<Option<Integer>> addresses, List<Option<Integer>> pickupPoints,
                       List<Option<Integer>> paymentMethods, Price price) {

    /**
     * The order total is always the sum of its lines; discounts and gift cards only lower the payment.
     * The loyalty discount comes first, then the coupons, then the gift cards.
     */
    public record Price(long totalCents, String tier, int loyaltyPercent, List<Coupon> coupons, List<GiftCard> giftCards) {

        public long loyaltyCents() {
            return totalCents * loyaltyPercent / 100;
        }

        public long giftCardCents() {
            return giftCards.stream().mapToLong(GiftCard::cents).sum();
        }

        /** The amount for the payment method. */
        public long payCents() {
            return totalCents - loyaltyCents() - coupons.stream().mapToLong(Coupon::cents).sum() - giftCardCents();
        }

        List<String> couponCodes() {
            return coupons.stream().map(Coupon::code).toList();
        }

        List<String> giftCardCodes() {
            return giftCards.stream().map(GiftCard::code).toList();
        }
    }

    /** A coupon and what it takes off the products of its seller. */
    public record Coupon(int id, String code, int sellerId, String seller, int percent, long cents) {
    }

    /** A gift card and the part of it that this order uses. */
    public record GiftCard(int id, String code, long cents) {
    }

    /**
     * The customer's choices. Exactly one of shippingAddressId and pickupPointId is set.
     * agreed is the price that was on the screen, with its coupons and gift cards.
     */
    public record Request(Integer billingAddressId, Integer shippingAddressId, Integer pickupPointId,
                          Integer paymentMethodId, Price agreed) {
    }

    public record Placed(int orderId, long paidCents, long giftCardCents) {
    }
}
