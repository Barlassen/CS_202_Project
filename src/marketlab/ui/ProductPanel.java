package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.CartService;
import marketlab.service.CatalogService;
import marketlab.service.Product;
import marketlab.service.QuestionService;
import marketlab.service.Review;
import marketlab.service.ReviewService;
import marketlab.service.WishlistService;

/** The page of one product: what it is, who sells it, and what customers say about it. */
final class ProductPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final int REVIEWS = 0;
    private static final int QUESTIONS = 2;

    private final transient CatalogService catalog;
    private final JPanel summary = new JPanel(new BorderLayout(0, Ui.GAP));
    private final Grid<Product.Offer> offers = new Grid<>(Product.Offer::listingId)
            .text("Variant", 110, Product.Offer::variant)
            .text("Details", 170, Product.Offer::attributes)
            .text("Seller", 150, Product.Offer::seller)
            .number("Seller rating", 80, Product.Offer::sellerRating)
            .money("Price", 110, Product.Offer::priceCents)
            .number("In stock", 70, Product.Offer::stock);
    private final JButton backButton = new JButton("Back to catalog");
    private final JSpinner quantity = Ui.quantity();
    private final JButton addToCart = new JButton("Add to cart");
    private final JButton save = new JButton("Save to wishlist");
    private final JLabel status = Ui.plain("");
    private final JTabbedPane tabs = new JTabbedPane();
    private int productId;
    private String productName;

    ProductPanel(CatalogService catalog, CartService cart, WishlistService wishlists, ReviewService reviews, QuestionService questions,
                 Account account, Runnable openCart) {
        super(new BorderLayout(0, Ui.GAP));
        this.catalog = catalog;

        JButton cartButton = new JButton("Open cart");
        cartButton.addActionListener(e -> openCart.run());
        addToCart.addActionListener(e -> add(cart, account));
        save.addActionListener(e -> {
            status.setText("");
            WishlistPanel.save(this, save, wishlists, account, offers.selected().listingId(),
                    () -> status.setText("Saved. You can find it under My account."));
        });
        offers.onSelect(offer -> {
            addToCart.setEnabled(offer != null && offer.stock() > 0);
            save.setEnabled(offer != null);
        });
        JButton ask = new JButton("Ask a question");
        ask.addActionListener(e -> ask(questions, account));
        JButton write = new JButton("Write a review");
        write.addActionListener(e -> {
            int id = productId;
            Ui.run(this, write, () -> {
                reviews.check(Review.Kind.PRODUCT, account.id(), id);
                return null;
            }, nothing -> ReviewForm.open(this, reviews, account, Review.Kind.PRODUCT, id, productName, null, () -> showTab(REVIEWS)));
        });

        JPanel navigation = new JPanel(new BorderLayout());
        navigation.add(backButton, BorderLayout.LINE_START);
        navigation.add(cartButton, BorderLayout.LINE_END);
        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(navigation, BorderLayout.NORTH);
        top.add(summary, BorderLayout.CENTER);

        JLabel quantityLabel = new JLabel("Quantity");
        quantityLabel.setLabelFor(quantity);
        JPanel order = new JPanel(new BorderLayout());
        order.add(status, BorderLayout.CENTER);
        order.add(Ui.row(FlowLayout.TRAILING, save, quantityLabel, quantity, addToCart), BorderLayout.LINE_END);
        JPanel selling = new JPanel(new BorderLayout(0, Ui.GAP));
        selling.add(new JScrollPane(offers), BorderLayout.CENTER);
        selling.add(order, BorderLayout.SOUTH);

        JPanel halves = new JPanel(new GridLayout(2, 1, 0, Ui.GAP));
        halves.add(selling);
        JPanel opinions = new JPanel(new BorderLayout(0, Ui.GAP));
        opinions.add(tabs, BorderLayout.CENTER);
        opinions.add(Ui.buttons(ask, write), BorderLayout.SOUTH);
        halves.add(opinions);
        add(top, BorderLayout.NORTH);
        add(halves, BorderLayout.CENTER);
    }

    void onBack(Runnable action) {
        backButton.addActionListener(e -> action.run());
    }

    /** Loads the product first, so that an error leaves the list on the screen. */
    void open(int id, JButton button, Runnable loaded) {
        Ui.run(this, button, () -> catalog.product(id), product -> {
            productId = id;
            status.setText("");
            quantity.setValue(1);
            tabs.setSelectedIndex(-1);
            offers.clearSelection();
            show(product);
            loaded.run();
        });
    }

    void refresh() {
        int id = productId;
        Ui.run(this, null, () -> catalog.product(id), product -> {
            if (id == productId) {
                show(product);
            }
        });
    }

    private void ask(QuestionService questions, Account account) {
        int id = productId;
        JTextArea question = Ui.typing(6);
        Ui.Form form = new Ui.Form().add("Product", Ui.plain(productName)).addArea("Question", question);
        ActionDialog.open(this, "Ask a question", form, "Send question", () -> {
            String body = question.getText();
            return () -> {
                questions.ask(account.id(), id, body);
                return null;
            };
        }, nothing -> showTab(QUESTIONS));
    }

    /** Shows what the customer just wrote. */
    private void showTab(int tab) {
        tabs.setSelectedIndex(tab);
        refresh();
    }

    private void add(CartService cart, Account account) {
        Product.Offer offer = offers.selected();
        if (offer == null) {
            return;
        }
        status.setText("");
        int amount;
        try {
            amount = Ui.value(quantity);
        } catch (UserException e) {
            Ui.showError(this, e);
            return;
        }
        Ui.run(this, addToCart, () -> cart.add(account.id(), offer.listingId(), amount), inCart -> {
            status.setText("Added. Your cart has " + inCart + " of " + offer.variant() + " from " + offer.seller() + ".");
            quantity.setValue(1);
        }, e -> {
            Ui.showError(this, e);
            refresh();
        });
    }

    private void show(Product product) {
        productName = product.name();
        JPanel pictures = new JPanel(new FlowLayout(FlowLayout.LEADING, Ui.GAP, 0));
        for (Product.Image image : product.images()) {
            pictures.add(PicturePlaceholder.of(image.altText()));
        }
        if (product.images().isEmpty()) {
            pictures.add(PicturePlaceholder.of("No picture"));
        }
        JPanel names = new JPanel(new BorderLayout(0, 4));
        names.add(Ui.title(product.name()), BorderLayout.NORTH);
        names.add(Ui.plain(product.brand() + " · " + product.category() + " · "
                + (product.rating() == null ? "No ratings yet" : product.rating() + " out of 5")), BorderLayout.CENTER);
        names.add(Ui.text(product.description()), BorderLayout.SOUTH);
        JPanel namesTop = new JPanel(new BorderLayout());
        namesTop.add(names, BorderLayout.NORTH);
        summary.removeAll();
        summary.add(pictures, BorderLayout.LINE_START);
        summary.add(namesTop, BorderLayout.CENTER);
        summary.revalidate();
        summary.repaint();

        offers.show(product.offers());
        if (offers.selected() == null && !product.offers().isEmpty()) {
            offers.setRowSelectionInterval(0, 0);
        }

        int tab = Math.max(0, tabs.getSelectedIndex());
        tabs.removeAll();
        tab("Reviews", product.reviews(), "No reviews yet.", ProductPanel::review);
        tab("Seller reviews", product.sellerReviews(), "No reviews of these sellers yet.", ProductPanel::review);
        tab("Questions", product.questions(), "No questions yet.", ProductPanel::question);
        tab("Documents", product.documents(), "No documents.", d -> d.type() + "\n" + d.url());
        tabs.setSelectedIndex(tab);
    }

    private <T> void tab(String title, List<T> entries, String empty, Function<T, String> text) {
        JTextArea area = Ui.text(entries.isEmpty() ? empty
                : entries.stream().map(text).collect(Collectors.joining("\n\n")));
        area.setBorder(Ui.padding(Ui.GAP));
        area.setCaretPosition(0);
        JScrollPane pane = new JScrollPane(area);
        pane.setBorder(BorderFactory.createEmptyBorder());
        tabs.addTab(title + " (" + entries.size() + ")", pane);
    }

    private static String review(Product.Review r) {
        return r.stars() + " out of 5 · " + r.author() + " · " + Ui.date(r.at()) + "\n" + r.body() + Ui.pictureLinks(r.pictures());
    }

    private static String question(Product.Question q) {
        String answers = q.answers().isEmpty() ? "Not answered yet." : String.join("\n", q.answers());
        return q.author() + " · " + Ui.date(q.at()) + "\n" + q.body() + "\n    " + answers.replace("\n", "\n    ");
    }
}
