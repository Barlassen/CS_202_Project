package marketlab.service;

import java.time.LocalDateTime;
import java.util.List;

/** Products that a customer wants to send back. The refund is zero until the return is approved. */
public record Return(int id, int orderId, String customer, LocalDateTime requestedAt, String status, String contents,
                     String reason, List<Order.Event> inspections, Refund refund) {

    /** The parts go back the way they were paid. */
    public record Refund(long cardCents, long giftCardCents) {
        public long totalCents() {
            return cardCents + giftCardCents;
        }
    }

    public boolean open() {
        return status.equals("requested");
    }

    public boolean inspected() {
        return !inspections.isEmpty();
    }
}
