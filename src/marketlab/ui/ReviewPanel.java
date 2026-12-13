package marketlab.ui;

import java.awt.BorderLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import marketlab.service.Account;
import marketlab.service.Review;
import marketlab.service.ReviewService;

/** The products or sellers a customer can review, with the reviews they wrote. */
final class ReviewPanel extends JPanel {
    private static final long serialVersionUID = 1L;

    private final transient ReviewService service;
    private final transient Account account;
    private final Review.Kind kind;
    private final Grid<Review> reviews = new Grid<>(Review::subjectId);
    private final JTextArea text = Ui.text("");
    private final JButton delete = new JButton("Delete review");
    private final JButton write = new JButton("Write review");

    ReviewPanel(Review.Kind kind, ReviewService service, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.kind = kind;
        this.service = service;
        this.account = account;
        setBorder(Ui.padding(Ui.GAP));
        reviews.text(Ui.capitalize(kind.name), 190, Review::subject)
                .text("Last ordered", 100, r -> r.orderedAt() == null ? "" : Ui.date(r.orderedAt()))
                .number("Your rating", 80, Review::stars)
                .text("Your review", 350, r -> r.written() ? r.body().replace('\n', ' ') : "");
        reviews.onSelect(this::show);
        write.addActionListener(e -> {
            Review chosen = reviews.selected();
            ReviewForm.open(this, service, account, kind, chosen.subjectId(), chosen.subject(), chosen.written() ? chosen : null,
                    this::refresh);
        });
        delete.addActionListener(e -> delete(reviews.selected()));

        text.setBorder(Ui.padding(Ui.GAP));
        JScrollPane lower = new JScrollPane(text);
        lower.setBorder(BorderFactory.createEmptyBorder());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(reviews), lower);
        split.setResizeWeight(0.6);
        split.setDividerLocation(260);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(split, BorderLayout.CENTER);
        add(Ui.buttons(delete, write), BorderLayout.SOUTH);
    }

    void refresh() {
        Ui.run(this, null, () -> service.of(kind, account.id()), reviews::show);
    }

    private void show(Review chosen) {
        boolean written = chosen != null && chosen.written();
        write.setEnabled(chosen != null);
        write.setText(written ? "Edit review" : "Write review");
        delete.setEnabled(written);
        if (reviews.getRowCount() == 0) {
            text.setText("You can review a " + kind.name + " after an order with it was delivered to you.");
        } else if (chosen == null) {
            text.setText("Select a " + kind.name + " to write or read your review.");
        } else if (written) {
            text.setText(chosen.stars() + " out of 5 · " + Ui.date(chosen.writtenAt()) + "\n" + chosen.body()
                    + Ui.pictureLinks(chosen.pictures()));
        } else {
            text.setText("You haven't reviewed this " + kind.name + " yet.");
        }
        text.setCaretPosition(0);
    }

    private void delete(Review chosen) {
        Object[] answers = {"Delete", "Cancel"};
        int answer = JOptionPane.showOptionDialog(this, Ui.wrap("Delete your review of " + chosen.subject() + "?"),
                "Delete review", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, answers, answers[1]);
        if (answer == 0) {
            Ui.run(this, delete, () -> {
                service.delete(kind, account.id(), chosen.subjectId());
                return null;
            }, nothing -> refresh(), e -> {
                Ui.showError(this, e);
                refresh();
            });
        }
    }
}
