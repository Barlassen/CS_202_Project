package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.UserException;
import marketlab.service.Review.Kind;

/** Customers review products and sellers they received an order from, each of them once. */
public final class ReviewService {

    static final int MAX_PICTURES = 5;

    private final Db db;

    public ReviewService(Db db) {
        this.db = db;
    }

    /** What the customer can review or has reviewed, with what is missing a review first. */
    public List<Review> of(Kind kind, int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Review(r.getInt(1), r.getString(2), r.getObject(3, LocalDateTime.class),
                (Integer) r.getObject(4), r.getString(5), kind == Kind.PRODUCT && r.getObject(7) != null ? pictures(c, r.getInt(7)) : List.of(),
                r.getObject(6, LocalDateTime.class)), """
                SELECT s.%2$s, s.name, d.ordered_at, w.stars, w.body, w.created_at, %5$s
                FROM %4$s s
                LEFT JOIN (SELECT %3$s AS id, MAX(o.placed_at) AS ordered_at
                           FROM orders o JOIN order_lines ol USING (order_id) JOIN listings l USING (listing_id) JOIN variants v USING (variant_id)
                           WHERE o.customer_id = ? AND o.status = 'delivered' GROUP BY 1) d ON d.id = s.%2$s
                LEFT JOIN %1$s w ON w.%2$s = s.%2$s AND w.customer_id = ?
                WHERE d.id IS NOT NULL OR w.stars IS NOT NULL
                ORDER BY w.stars IS NOT NULL, d.ordered_at DESC, s.name""".formatted(kind.table, kind.column, kind.ordered, kind.subjects,
                        kind == Kind.PRODUCT ? "w.review_id" : "NULL"), customerId, customerId));
    }

    static List<String> pictures(Connection c, int reviewId) throws SQLException {
        return Rows.list(c, r -> r.getString(1), "SELECT image_url FROM review_images WHERE review_id = ? ORDER BY review_image_id", reviewId);
    }

    /** Explains before the customer starts to write why a review isn't possible. */
    public void check(Kind kind, int customerId, int subjectId) throws SQLException {
        db.read(c -> {
            check(c, kind, customerId, subjectId);
            return null;
        });
    }

    private static void check(Connection c, Kind kind, int customerId, int subjectId) throws SQLException {
        if (Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM " + kind.table + " WHERE customer_id = ? AND " + kind.column + " = ?",
                customerId, subjectId) != null) {
            throw alreadyReviewed(kind);
        }
        if (Rows.first(c, r -> r.getInt(1), """
                SELECT 1 FROM orders o JOIN order_lines ol USING (order_id) JOIN listings l USING (listing_id) JOIN variants v USING (variant_id)
                WHERE o.customer_id = ? AND o.status = 'delivered' AND %s = ?""".formatted(kind.ordered), customerId, subjectId) == null) {
            throw new UserException("You can review a " + kind.name + " after an order with it was delivered to you.");
        }
    }

    private static UserException alreadyReviewed(Kind kind) {
        return new UserException("You have already reviewed this " + kind.name + ". You can change your review under Reviews and questions.");
    }

    /** Pictures are links, one in each line. Sellers are reviewed without pictures. */
    public void write(Kind kind, int customerId, int subjectId, Integer stars, String body, String pictures) throws SQLException {
        String text = checked(stars, body);
        List<String> links = links(pictures);
        try {
            db.transaction(c -> {
                check(c, kind, customerId, subjectId);
                Rows.update(c, "INSERT INTO " + kind.table + "(" + kind.column + ", customer_id, stars, body) VALUES (?, ?, ?, ?)",
                        subjectId, customerId, stars, text);
                return savePictures(c, kind, customerId, subjectId, links);
            });
        } catch (SQLException e) {
            // The same review was sent twice at the same moment.
            if (DbErrors.isDuplicate(e)) {
                throw alreadyReviewed(kind);
            }
            throw e;
        }
    }

    public void change(Kind kind, int customerId, int subjectId, Integer stars, String body, String pictures) throws SQLException {
        String text = checked(stars, body);
        List<String> links = links(pictures);
        db.transaction(c -> {
            if (Rows.update(c, "UPDATE " + kind.table + " SET stars = ?, body = ? WHERE customer_id = ? AND " + kind.column + " = ?",
                    stars, text, customerId, subjectId) == 0) {
                throw gone();
            }
            return savePictures(c, kind, customerId, subjectId, links);
        });
    }

    public void delete(Kind kind, int customerId, int subjectId) throws SQLException {
        db.transaction(c -> {
            // The lock keeps a change at the same moment from adding pictures.
            if (Rows.first(c, r -> r.getInt(1), "SELECT 1 FROM " + kind.table + " WHERE customer_id = ? AND " + kind.column + " = ? FOR UPDATE",
                    customerId, subjectId) == null) {
                throw gone();
            }
            savePictures(c, kind, customerId, subjectId, List.of());
            return Rows.update(c, "DELETE FROM " + kind.table + " WHERE customer_id = ? AND " + kind.column + " = ?", customerId, subjectId);
        });
    }

    private static UserException gone() {
        return new UserException("This review no longer exists.");
    }

    private static Void savePictures(Connection c, Kind kind, int customerId, int subjectId, List<String> links) throws SQLException {
        if (kind == Kind.PRODUCT) {
            int id = Rows.first(c, r -> r.getInt(1), "SELECT review_id FROM reviews WHERE customer_id = ? AND product_id = ?", customerId, subjectId);
            Rows.update(c, "DELETE FROM review_images WHERE review_id = ?", id);
            for (String link : links) {
                Rows.update(c, "INSERT INTO review_images(review_id, image_url) VALUES (?, ?)", id, link);
            }
        }
        return null;
    }

    private static String checked(Integer stars, String body) {
        if (stars == null || stars < 1 || stars > 5) {
            throw new UserException("Choose a rating from 1 to 5.");
        }
        return Input.text(body, "Enter a review.", Input.MAX_LONG_TEXT);
    }

    private static List<String> links(String pictures) {
        List<String> links = pictures.lines().map(String::strip).filter(link -> !link.isEmpty()).distinct().toList();
        if (links.size() > MAX_PICTURES) {
            throw new UserException("Add at most " + MAX_PICTURES + " pictures.");
        }
        for (String link : links) {
            if (!link.matches("https?://\\S{1,490}")) {
                throw new UserException("Enter each picture as a link that starts with https://, one in each line.");
            }
        }
        return links;
    }
}
