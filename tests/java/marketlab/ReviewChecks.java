package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;

import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.CatalogService;
import marketlab.service.Product;
import marketlab.service.Question;
import marketlab.service.QuestionService;
import marketlab.service.Review;
import marketlab.service.Review.Kind;
import marketlab.service.ReviewService;

/** Reviews, questions and answers. Starts with fresh sample data. */
final class ReviewChecks {

    private static final int DENIZ = 1;
    private static final int ECE = 2;
    private static final int SELIN = 5;
    private static final int CAN = 6;
    private static final int ZEYNEP = 7;
    private static final int HEADPHONES = 1;
    private static final int NOTEBOOK = 3;
    private static final int LAMP = 4;
    private static final int BACKPACK = 8;
    private static final int NOVA = 1;
    private static final int EV = 2;
    private static final int KAMPUS = 3;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        products(db);
        sellers(db);
        simultaneous(db);
        questions(db);
    }

    private static void products(Db db) throws Exception {
        ReviewService reviews = new ReviewService(db);
        CatalogService catalog = new CatalogService(db);
        List<Review> mine = reviews.of(Kind.PRODUCT, DENIZ);
        check(mine.size() == 2 && mine.get(0).subject().equals("Desk Lamp") && !mine.get(0).written()
                && mine.get(1).subject().equals("Wireless Headphones") && mine.get(1).stars() == 5 && mine.get(1).pictures().size() == 1,
                "received products, the ones without a review first");
        check(reviews.of(Kind.PRODUCT, SELIN).size() == 2 && reviews.of(Kind.PRODUCT, CAN).size() == 1, "placed, shipped and cancelled orders don't count");

        String before = opinions(db);
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, HEADPHONES, 4, "Again", ""), "You have already reviewed this product.");
        message(() -> reviews.check(Kind.PRODUCT, DENIZ, HEADPHONES), "You have already reviewed this product.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, NOTEBOOK, 4, "Nice", ""), "You can review a product after an order with it was delivered to you.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, 2, 4, "Still on its way", ""), "You can review a product after an order with it was delivered to you.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, LAMP, null, "Nice", ""), "Choose a rating from 1 to 5.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, LAMP, 6, "Nice", ""), "Choose a rating from 1 to 5.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, LAMP, 4, "  ", ""), "Enter a review.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, LAMP, 4, "x".repeat(2001), ""), "Use at most 2000 characters.");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, LAMP, 4, "Nice", "C:\\lamp.jpg"), "Enter each picture as a link");
        message(() -> reviews.write(Kind.PRODUCT, DENIZ, LAMP, 4, "Nice", "https://a.test/1\nhttps://a.test/2\nhttps://a.test/3\nhttps://a.test/4\n"
                + "https://a.test/5\nhttps://a.test/6"), "Add at most 5 pictures.");
        message(() -> reviews.change(Kind.PRODUCT, DENIZ, LAMP, 4, "Nice", ""), "This review no longer exists.");
        message(() -> reviews.delete(Kind.PRODUCT, DENIZ, LAMP), "This review no longer exists.");
        check(opinions(db).equals(before), "a rejected review leaves no trace");

        reviews.check(Kind.PRODUCT, DENIZ, LAMP);
        reviews.write(Kind.PRODUCT, DENIZ, LAMP, 4, " Bright.\nThe cable is short. ", "\n https://a.test/1.jpg \nhttps://a.test/2.jpg\nhttps://a.test/1.jpg\n");
        Product lamp = catalog.product(LAMP);
        check(lamp.rating().toString().equals("4.0") && lamp.reviews().size() == 1 && lamp.reviews().get(0).body().equals("Bright.\nThe cable is short.")
                && lamp.reviews().get(0).pictures().equals(List.of("https://a.test/1.jpg", "https://a.test/2.jpg")), "a new review with two pictures");
        check(reviews.of(Kind.PRODUCT, DENIZ).stream().allMatch(Review::written), "nothing is left to review");
        reviews.change(Kind.PRODUCT, DENIZ, LAMP, 2, "It broke.", "https://a.test/3.jpg");
        lamp = catalog.product(LAMP);
        check(lamp.rating().toString().equals("2.0") && lamp.reviews().get(0).body().equals("It broke.")
                && lamp.reviews().get(0).pictures().equals(List.of("https://a.test/3.jpg")), "the review was changed");
        reviews.delete(Kind.PRODUCT, DENIZ, LAMP);
        check(catalog.product(LAMP).rating() == null && count(db, "review_images") == 1, "the review was deleted with its pictures");
    }

    private static void sellers(Db db) throws Exception {
        ReviewService reviews = new ReviewService(db);
        List<Review> mine = reviews.of(Kind.SELLER, DENIZ);
        check(mine.size() == 2 && mine.get(0).subjectId() == EV && !mine.get(0).written() && mine.get(1).subjectId() == NOVA && mine.get(1).stars() == 5,
                "sellers of received orders");
        message(() -> reviews.write(Kind.SELLER, DENIZ, NOVA, 1, "Again", ""), "You have already reviewed this seller.");
        message(() -> reviews.write(Kind.SELLER, DENIZ, KAMPUS, 1, "Never bought here", ""), "You can review a seller after");
        reviews.write(Kind.SELLER, DENIZ, EV, 3, "Slow.", "");
        reviews.change(Kind.SELLER, DENIZ, EV, 4, "Slow, but friendly.", "");
        Product lamp = new CatalogService(db).product(LAMP);
        check(lamp.offers().get(0).sellerRating().toString().equals("4.0") && lamp.sellerReviews().size() == 1
                && lamp.sellerReviews().get(0).author().equals("Deniz Yılmaz about Ev & Yaşam"), "the product page shows what customers say about its sellers");
        reviews.delete(Kind.SELLER, DENIZ, EV);
        check(new CatalogService(db).product(LAMP).offers().get(0).sellerRating() == null, "a seller without reviews has no rating");
    }

    private static void simultaneous(Db db) throws Exception {
        ReviewService reviews = new ReviewService(db);
        for (int round = 0; round < 5; round++) {
            ShippingChecks.Work write = () -> {
                reviews.write(Kind.PRODUCT, DENIZ, LAMP, 4, "Twice", "https://a.test/1.jpg");
                return "";
            };
            List<String> answers = ShippingChecks.together(write, write, write);
            if (answers.stream().filter("done"::equals).count() != 1
                    || answers.stream().filter(a -> a.contains("You have already reviewed this product.")).count() != 2) {
                throw new AssertionError(answers);
            }
            answers = ShippingChecks.together(() -> {
                reviews.change(Kind.PRODUCT, DENIZ, LAMP, 1, "Changed", "https://a.test/2.jpg\nhttps://a.test/3.jpg");
                return "";
            }, () -> {
                reviews.delete(Kind.PRODUCT, DENIZ, LAMP);
                return "";
            });
            if (!answers.get(1).equals("done") || count(db, "review_images") != 1) {
                throw new AssertionError(answers);
            }
        }
        check(true, "the same review sent three times is saved once, and a change can't stop its deletion");
    }

    private static void questions(Db db) throws Exception {
        QuestionService questions = new QuestionService(db);
        AccountService accounts = new AccountService(db);
        Account ece = accounts.all().get(1);
        check(questions.ofCustomer(CAN).size() == 1 && questions.ofCustomer(CAN).get(0).status().equals("Not answered")
                && questions.ofCustomer(DENIZ).isEmpty(), "customers see their own questions");
        check(questions.ofSeller(ECE, NOVA).stream().map(Question::id).toList().equals(List.of(2, 1)), "staff see questions about their products, unanswered first");
        check(questions.ofSeller(ZEYNEP, KAMPUS).isEmpty(), "a seller without questions");
        message(() -> questions.ofSeller(ECE, EV), "You no longer work for this seller.");
        message(() -> questions.ask(DENIZ, BACKPACK, " "), "Enter a question.");
        message(() -> questions.answer(ECE, NOVA, 2, ""), "Enter an answer.");
        message(() -> questions.answer(ECE, EV, 2, "Yes"), "You no longer work for this seller.");
        message(() -> questions.answer(ZEYNEP, KAMPUS, 2, "Yes"), "This seller doesn't offer the product of this question.");
        check(toAnswer(accounts, ece).equals("1"), "one question waits for an answer");

        questions.ask(DENIZ, NOTEBOOK, "Is the paper lined?\nOr blank?");
        Question asked = questions.ofCustomer(DENIZ).get(0);
        check(asked.product().equals("Notebook Set") && questions.ofSeller(ZEYNEP, KAMPUS).size() == 1 && questions.ofSeller(ZEYNEP, EV).size() == 2
                && questions.ofSeller(ECE, NOVA).size() == 2, "a question reaches every seller of the product, and only them");
        questions.answer(ZEYNEP, KAMPUS, asked.id(), "Lined.");
        questions.answer(ZEYNEP, EV, asked.id(), "Our set is lined too.");
        check(questions.ofCustomer(DENIZ).get(0).answers().equals(List.of("Zeynep Koç: Lined.", "Zeynep Koç: Our set is lined too."))
                && new CatalogService(db).product(NOTEBOOK).questions().get(0).answers().size() == 2, "a question can get several answers");
        check(count(db, "customer_notifications WHERE customer_id = 1 AND message = 'Your question about Notebook Set was answered.'") == 2, "the customer is told");
        questions.answer(ECE, NOVA, 2, "Yes, up to 16 inches.");
        check(toAnswer(accounts, ece).equals("0"), "no question waits any more");
    }

    private static String toAnswer(AccountService accounts, Account staff) throws SQLException {
        return accounts.summary(staff).get("Questions to answer");
    }

    private static String opinions(Db db) throws SQLException {
        return OrderChecks.text(db, """
                SELECT string_agg(x, '|' ORDER BY x) FROM (SELECT r::text AS x FROM reviews r UNION ALL SELECT i::text FROM review_images i
                  UNION ALL SELECT s::text FROM seller_reviews s) y""");
    }
}
