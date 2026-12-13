package marketlab.ui;

import java.awt.Component;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JTextArea;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.Review;
import marketlab.service.ReviewService;

/** The dialog in which a customer writes or changes a review. */
final class ReviewForm {

    private ReviewForm() {
    }

    /** before is the review to change, or null for a new one. */
    static void open(Component parent, ReviewService service, Account account, Review.Kind kind, int subjectId, String subject,
                     Review before, Runnable saved) {
        JComboBox<Option<Integer>> stars = Ui.combo(List.of(new Option<>(null, "Choose a rating"), new Option<>(5, "5 - Excellent"),
                new Option<>(4, "4 - Good"), new Option<>(3, "3 - Average"), new Option<>(2, "2 - Poor"), new Option<>(1, "1 - Very poor")));
        JTextArea body = Ui.typing(6);
        JTextArea pictures = Ui.typing(3);
        if (before != null) {
            stars.setSelectedIndex(6 - before.stars());
            body.setText(before.body());
            pictures.setText(String.join("\n", before.pictures()));
        }
        Ui.Form form = new Ui.Form().add(Ui.capitalize(kind.name), Ui.plain(subject)).add("Rating", stars).addArea("Review", body);
        if (kind == Review.Kind.PRODUCT) {
            form.addArea("Picture links (one per line)", pictures);
        }
        ActionDialog.open(parent, before == null ? "Write review" : "Edit review", form, "Save review", () -> {
            Integer rating = Ui.chosen(stars);
            String text = body.getText();
            String links = pictures.getText();
            return () -> {
                if (before == null) {
                    service.write(kind, account.id(), subjectId, rating, text, links);
                } else {
                    service.change(kind, account.id(), subjectId, rating, text, links);
                }
                return null;
            };
        }, nothing -> saved.run());
    }
}
