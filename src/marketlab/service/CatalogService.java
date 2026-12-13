package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** What customers can see of the products. Only active listings are offered. */
public final class CatalogService {

    /** Compares text without case and Turkish accents, so "kulaklik" finds "Kulaklık". */
    private static final String SIMPLE = "lower(translate(%s, 'İIıŞşĞğÜüÖöÇçÂâÎîÛû', 'iiissgguuooccaaiiuu'))";

    private final Db db;

    public CatalogService(Db db) {
        this.db = db;
    }

    /** All categories with their subcategories indented below them. */
    public List<Option<Integer>> categories() throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Option<>(r.getInt(1), "    ".repeat(r.getInt(3)) + r.getString(2)), """
                WITH RECURSIVE tree AS (
                  SELECT category_id, name, 0 AS depth, ARRAY[name] AS path
                  FROM categories WHERE parent_id IS NULL
                  UNION ALL
                  SELECT c.category_id, c.name, t.depth + 1, t.path || c.name
                  FROM categories c JOIN tree t ON c.parent_id = t.category_id
                  WHERE c.name <> ALL (t.path))
                SELECT category_id, name, depth FROM tree ORDER BY path"""));
    }

    /**
     * Finds products whose name, brand, category, description, variant or seller contains the text.
     * A category includes its subcategories; null means every category.
     */
    public List<Product.Summary> search(String text, Integer categoryId) throws SQLException {
        String searched = SIMPLE.formatted("concat_ws(' ', p.name, b.name, g.name, p.description, o.details)");
        return db.read(c -> Rows.list(c, r -> new Product.Summary(r.getInt(1), r.getString(2), r.getString(3), r.getString(4),
                r.getInt(5), r.getInt(6), r.getInt(7), r.getBigDecimal(8)), """
                WITH RECURSIVE chosen AS (
                  SELECT category_id FROM categories WHERE category_id = ?::int
                  UNION
                  SELECT c.category_id FROM categories c JOIN chosen ON c.parent_id = chosen.category_id),
                offers AS (
                  SELECT v.product_id, MIN(l.price_cents) AS lowest, COUNT(DISTINCT l.seller_id) AS sellers,
                         string_agg(v.variant_name || ' ' || s.name, ' ') AS details,
                         SUM((SELECT COALESCE(SUM(sp.available_qty), 0) FROM stock_positions sp
                              WHERE sp.seller_id = l.seller_id AND sp.variant_id = l.variant_id)) AS stock
                  FROM listings l JOIN variants v USING (variant_id) JOIN seller_organizations s USING (seller_id)
                  WHERE l.active GROUP BY v.product_id)
                SELECT p.product_id, p.name, b.name, g.name, o.lowest, o.sellers, o.stock,
                       (SELECT ROUND(AVG(stars), 1) FROM reviews WHERE product_id = p.product_id)
                FROM products p JOIN brands b USING (brand_id) JOIN categories g USING (category_id)
                JOIN offers o USING (product_id)
                WHERE position(%s IN %s) > 0 AND (?::int IS NULL OR p.category_id IN (SELECT category_id FROM chosen))
                ORDER BY p.name, p.product_id""".formatted(SIMPLE.formatted("?::text"), searched),
                categoryId, text.strip(), categoryId));
    }

    public Product product(int id) throws SQLException {
        return db.read(c -> {
            Product product = Rows.first(c, r -> new Product(id, r.getString(1), r.getString(2), r.getString(3),
                    r.getString(4), r.getBigDecimal(5), images(c, id), offers(c, id), reviews(c, id), sellerReviews(c, id),
                    questions(c, id), documents(c, id)), """
                    SELECT p.name, b.name, g.name, p.description,
                           (SELECT ROUND(AVG(stars), 1) FROM reviews WHERE product_id = p.product_id)
                    FROM products p JOIN brands b USING (brand_id) JOIN categories g USING (category_id)
                    WHERE p.product_id = ?""", id);
            if (product == null) {
                throw new UserException("This product no longer exists.");
            }
            return product;
        });
    }

    private static List<Product.Image> images(Connection c, int id) throws SQLException {
        return Rows.list(c, r -> new Product.Image(r.getString(1), r.getString(2)),
                "SELECT image_url, alt_text FROM product_images WHERE product_id = ? ORDER BY display_order, image_id", id);
    }

    private static List<Product.Offer> offers(Connection c, int id) throws SQLException {
        return Rows.list(c, r -> new Product.Offer(r.getInt(1), r.getString(2), r.getString(3), r.getString(4),
                r.getBigDecimal(7), r.getInt(5), r.getInt(6)), """
                SELECT l.listing_id, v.variant_name,
                       COALESCE((SELECT string_agg(a.name || ': ' || vv.value, ', ' ORDER BY a.name)
                                 FROM variant_values vv JOIN attributes a USING (attribute_id)
                                 WHERE vv.variant_id = v.variant_id), ''),
                       s.name, l.price_cents,
                       (SELECT COALESCE(SUM(sp.available_qty), 0) FROM stock_positions sp
                        WHERE sp.seller_id = l.seller_id AND sp.variant_id = l.variant_id),
                       (SELECT ROUND(AVG(stars), 1) FROM seller_reviews WHERE seller_id = l.seller_id)
                FROM listings l JOIN variants v USING (variant_id) JOIN seller_organizations s USING (seller_id)
                WHERE v.product_id = ? AND l.active ORDER BY v.variant_name, l.price_cents, l.listing_id""", id);
    }

    private static List<Product.Review> reviews(Connection c, int id) throws SQLException {
        return Rows.list(c, r -> new Product.Review(r.getInt(1), r.getString(2), r.getObject(3, LocalDateTime.class),
                r.getString(4), ReviewService.pictures(c, r.getInt(5))), """
                SELECT r.stars, a.full_name, r.created_at, r.body, r.review_id
                FROM reviews r JOIN accounts a ON a.account_id = r.customer_id
                WHERE r.product_id = ? ORDER BY r.created_at DESC, r.review_id DESC""", id);
    }

    /** What customers say about the sellers who offer this product. */
    private static List<Product.Review> sellerReviews(Connection c, int id) throws SQLException {
        return Rows.list(c, r -> new Product.Review(r.getInt(1), r.getString(2), r.getObject(3, LocalDateTime.class),
                r.getString(4), List.of()), """
                SELECT r.stars, a.full_name || ' about ' || s.name, r.created_at, r.body
                FROM seller_reviews r JOIN accounts a ON a.account_id = r.customer_id JOIN seller_organizations s USING (seller_id)
                WHERE EXISTS (SELECT 1 FROM listings l JOIN variants v USING (variant_id)
                              WHERE l.seller_id = r.seller_id AND v.product_id = ? AND l.active)
                ORDER BY r.created_at DESC, r.seller_review_id DESC""", id);
    }

    private static List<Product.Question> questions(Connection c, int id) throws SQLException {
        return Rows.list(c, r -> new Product.Question(r.getString(2), r.getObject(3, LocalDateTime.class), r.getString(4),
                QuestionService.answers(c, r.getInt(1))), """
                SELECT q.question_id, a.full_name, q.asked_at, q.body
                FROM product_questions q JOIN accounts a ON a.account_id = q.customer_id
                WHERE q.product_id = ? ORDER BY q.asked_at DESC, q.question_id DESC""", id);
    }

    private static List<Product.Document> documents(Connection c, int id) throws SQLException {
        return Rows.list(c, r -> new Product.Document(r.getString(1), r.getString(2)),
                "SELECT document_type, file_url FROM product_documents WHERE product_id = ? ORDER BY document_type", id);
    }
}
