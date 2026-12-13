package marketlab.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** An order as its customer sees it. */
public record Order(Summary summary, String billingAddress, String delivery, String paymentMethod, String paymentStatus,
                    long giftCardCents, String coupons, List<Line> lines, List<Event> history,
                    Invoice invoice, List<Shipment> shipments, List<Return> returns) {

    public record Summary(int id, LocalDateTime placedAt, String status, int items, long totalCents, long paidCents,
                          boolean packed) {

        /** An order stays placed until its last package has left, but the first package ends the time to cancel. */
        public boolean canBeCancelled() {
            return status.equals("placed") && !packed;
        }
    }

    /** The customer can still return the returnable units after the delivery. */
    public record Line(int lineNo, String product, String variant, String seller, int quantity, int priceCents, int returnable) {
        public long totalCents() {
            return (long) priceCents * quantity;
        }
    }

    /** A dated step of the order or of a shipment. */
    public record Event(LocalDateTime at, String status, String detail) {
    }

    public record Invoice(int id, LocalDateTime issuedAt, List<InvoiceLine> lines) {
    }

    /** The amount includes the tax. The rate is null when the country has no tax rate. */
    public record InvoiceLine(int lineNo, String product, long amountCents, String taxName, BigDecimal taxRate, long taxCents) {
    }

    public record Shipment(String trackingCode, String carrier, String status, String contents, List<Event> events) {
    }

    /** What the customer didn't pay because of loyalty and coupons. */
    public long discountCents() {
        return summary.totalCents() - giftCardCents - summary.paidCents();
    }

    public long refundedCents() {
        return returns.stream().mapToLong(r -> r.refund().totalCents()).sum();
    }

    public boolean canBeReturned() {
        return summary.status().equals("delivered") && lines.stream().anyMatch(line -> line.returnable() > 0);
    }
}
