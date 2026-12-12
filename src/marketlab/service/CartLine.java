package marketlab.service;

/** One listing in a cart, with the current price and stock. */
public record CartLine(int listingId, String product, String variant, String seller, int priceCents, int quantity,
                       int stock, boolean active) {

    public long totalCents() {
        return (long) priceCents * quantity;
    }

    /** Why this line can't be ordered at the moment, or an empty text. */
    public String problem() {
        if (!active) {
            return "No longer sold";
        }
        if (stock == 0) {
            return "Out of stock";
        }
        return quantity > stock ? "Only " + stock + " left" : "";
    }
}
