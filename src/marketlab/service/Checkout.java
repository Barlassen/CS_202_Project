package marketlab.service;

import java.util.List;

/** What the customer chooses from and pays when placing an order. */
public record Checkout(List<CartLine> lines, List<Option<Integer>> addresses, List<Option<Integer>> pickupPoints,
                       List<Option<Integer>> paymentMethods, Price price) {

    /** The order total is always the sum of its lines; a discount only lowers the payment. */
    public record Price(long totalCents, String tier, int discountPercent) {

        public long discountCents() {
            return totalCents * discountPercent / 100;
        }

        public long payCents() {
            return totalCents - discountCents();
        }
    }

    /**
     * The customer's choices. Exactly one of shippingAddressId and pickupPointId is set.
     * agreedCents is the amount that was on the screen.
     */
    public record Request(Integer billingAddressId, Integer shippingAddressId, Integer pickupPointId,
                          Integer paymentMethodId, long agreedCents) {
    }

    public record Placed(int orderId, long paidCents) {
    }
}
