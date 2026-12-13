package marketlab.service;

import java.time.LocalDateTime;
import java.util.List;

/** An order that a seller placed with a supplier. The cost is for all ordered units. */
public record PurchaseOrder(int id, String supplier, int warehouseId, String warehouse, LocalDateTime orderedAt, String status,
                            int ordered, int received, long costCents) {

    public record Line(int lineNo, int variantId, String product, int quantity, int received, int unitCostCents) {
        public int missing() {
            return quantity - received;
        }

        public long costCents() {
            return (long) unitCostCents * quantity;
        }
    }

    /** One delivery. A purchase order can arrive in several deliveries. */
    public record Receipt(int id, LocalDateTime at, String contents) {
    }

    public record Details(List<Line> lines, List<Receipt> receipts) {
    }

    /** A line of an order that isn't placed yet. */
    public record NewLine(int variantId, String product, int quantity, int unitCostCents) {
        public long costCents() {
            return (long) unitCostCents * quantity;
        }
    }

    /** Units that arrived for an order line, and the storage bin they go into. */
    public record Arrival(int lineNo, int quantity, Integer binId) {
    }

    public boolean canBeReceived() {
        return status.equals("ordered") || status.equals("partially_received");
    }

    public boolean canBeCancelled() {
        return status.equals("ordered");
    }
}
