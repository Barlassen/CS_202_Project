package marketlab.service;

import java.time.LocalDateTime;
import java.util.List;

/** Something a customer received and can review. The stars are empty until they do. */
public record Review(int subjectId, String subject, LocalDateTime orderedAt, Integer stars, String body, List<String> pictures,
                     LocalDateTime writtenAt) {

    public enum Kind {
        PRODUCT("reviews", "product_id", "v.product_id", "products", "product"),
        SELLER("seller_reviews", "seller_id", "l.seller_id", "seller_organizations", "seller");

        final String table;
        final String column;
        /** Where an order line l with variant v keeps the subject. */
        final String ordered;
        final String subjects;
        public final String name;

        Kind(String table, String column, String ordered, String subjects, String name) {
            this.table = table;
            this.column = column;
            this.ordered = ordered;
            this.subjects = subjects;
            this.name = name;
        }
    }

    public boolean written() {
        return stars != null;
    }
}
