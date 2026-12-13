package marketlab.service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Customers ask about products, and the staff of the sellers who offer a product answer. */
public final class QuestionService {

    private static final String QUESTIONS = """
            SELECT q.question_id, p.name, a.full_name, q.asked_at, q.body
            FROM product_questions q JOIN products p USING (product_id) JOIN accounts a ON a.account_id = q.customer_id
            """;
    /** Whether a seller offers the product of question q. Its value is the seller. */
    private static final String OFFERED = """
            EXISTS (SELECT 1 FROM listings l JOIN variants v USING (variant_id) WHERE v.product_id = q.product_id AND l.seller_id = ?)""";

    private final Db db;

    public QuestionService(Db db) {
        this.db = db;
    }

    /** The customer's own questions, newest first. */
    public List<Question> ofCustomer(int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> question(c, r),
                QUESTIONS + "WHERE q.customer_id = ? ORDER BY q.asked_at DESC, q.question_id DESC", customerId));
    }

    /** The questions about the products of one seller. Those without an answer come first. */
    public List<Question> ofSeller(int staffId, int sellerId) throws SQLException {
        return db.read(c -> {
            SellerService.check(c, staffId, sellerId);
            return Rows.list(c, r -> question(c, r), QUESTIONS + "WHERE " + OFFERED + """
                     ORDER BY EXISTS (SELECT 1 FROM product_answers n WHERE n.question_id = q.question_id), q.asked_at DESC, q.question_id DESC""",
                    sellerId);
        });
    }

    private static Question question(Connection c, ResultSet r) throws SQLException {
        return new Question(r.getInt(1), r.getString(2), r.getString(3), r.getObject(4, LocalDateTime.class), r.getString(5),
                answers(c, r.getInt(1)));
    }

    static List<String> answers(Connection c, int questionId) throws SQLException {
        return Rows.list(c, r -> r.getString(1) + ": " + r.getString(2), """
                SELECT s.full_name, n.body FROM product_answers n JOIN accounts s ON s.account_id = n.staff_id
                WHERE n.question_id = ? ORDER BY n.answered_at, n.answer_id""", questionId);
    }

    public void ask(int customerId, int productId, String question) throws SQLException {
        String body = Input.text(question, "Enter a question.", Input.MAX_LONG_TEXT);
        db.transaction(c -> Rows.update(c, "INSERT INTO product_questions(product_id, customer_id, body) VALUES (?, ?, ?)",
                productId, customerId, body));
    }

    /** A question can get several answers. */
    public void answer(int staffId, int sellerId, int questionId, String answer) throws SQLException {
        String body = Input.text(answer, "Enter an answer.", Input.MAX_LONG_TEXT);
        db.transaction(c -> {
            SellerService.check(c, staffId, sellerId);
            Integer customerId = Rows.first(c, r -> r.getInt(1),
                    "SELECT q.customer_id FROM product_questions q WHERE q.question_id = ? AND " + OFFERED, questionId, sellerId);
            if (customerId == null) {
                throw new UserException("This seller doesn't offer the product of this question.");
            }
            Rows.update(c, "INSERT INTO product_answers(question_id, staff_id, body) VALUES (?, ?, ?)", questionId, staffId, body);
            String product = Rows.first(c, r -> r.getString(1),
                    "SELECT p.name FROM products p JOIN product_questions q USING (product_id) WHERE q.question_id = ?", questionId);
            NotificationService.send(c, customerId, "Your question about " + product + " was answered.");
            return null;
        });
    }
}
