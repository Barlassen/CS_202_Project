package marketlab.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Everything the product page shows. */
public record Product(int id, String name, String brand, String category, String description,
                      BigDecimal rating, List<Image> images, List<Offer> offers, List<Review> reviews,
                      List<Review> sellerReviews, List<Question> questions, List<Document> documents) {

    /** A line of the catalog. The rating is null when nobody has reviewed the product. */
    public record Summary(int id, String name, String brand, String category, int lowestPriceCents,
                          int sellers, int stock, BigDecimal rating) {
    }

    public record Image(String url, String altText) {
    }

    /** One seller's price for one variant. */
    public record Offer(int listingId, String variant, String attributes, String seller, BigDecimal sellerRating, int priceCents, int stock) {
    }

    public record Review(int stars, String author, LocalDateTime at, String body, List<String> pictures) {
    }

    /** Answers are ready to show, as in "Ece Demir: Yes.". */
    public record Question(String author, LocalDateTime at, String body, List<String> answers) {
    }

    public record Document(String type, String url) {
    }
}
