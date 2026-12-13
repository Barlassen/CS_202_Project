package marketlab.ui;

import java.awt.BorderLayout;
import javax.swing.JTabbedPane;
import marketlab.service.Account;
import marketlab.service.QuestionService;
import marketlab.service.Review;
import marketlab.service.ReviewService;

/** The reviews a customer wrote or can write, and the questions they asked. */
final class ReviewsScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient QuestionService service;
    private final transient Account account;
    private final ReviewPanel products;
    private final ReviewPanel sellers;
    private final QuestionList questions = new QuestionList(false,
            "You haven't asked a question yet. You can ask one on the page of a product in the catalog.", q -> { });

    ReviewsScreen(ReviewService reviews, QuestionService service, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.account = account;
        products = new ReviewPanel(Review.Kind.PRODUCT, reviews, account);
        sellers = new ReviewPanel(Review.Kind.SELLER, reviews, account);
        questions.setBorder(Ui.padding(Ui.GAP));
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Product reviews", products);
        tabs.addTab("Seller reviews", sellers);
        tabs.addTab("My questions", questions);
        add(Ui.title("Reviews and questions"), BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        products.refresh();
        sellers.refresh();
        Ui.run(this, null, () -> service.ofCustomer(account.id()), questions::show);
    }
}
