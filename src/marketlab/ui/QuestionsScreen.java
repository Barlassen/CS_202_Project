package marketlab.ui;

import java.awt.BorderLayout;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import marketlab.service.Account;
import marketlab.service.Question;
import marketlab.service.QuestionService;
import marketlab.service.SellerService;

/** The questions about the products of one seller, for the staff who answer them. */
final class QuestionsScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;

    private final transient QuestionService service;
    private final JButton answer = new JButton("Answer");
    private final QuestionList questions = new QuestionList(true, "There are no questions about the products of this seller.",
            q -> answer.setEnabled(q != null));
    private int shownSeller;

    QuestionsScreen(QuestionService service, SellerService sellers, Account account) {
        super("Questions", sellers, account);
        this.service = service;
        answer.addActionListener(e -> answer(questions.selected()));
        JPanel content = new JPanel(new BorderLayout(0, Ui.GAP));
        content.add(questions, BorderLayout.CENTER);
        content.add(Ui.buttons(answer), BorderLayout.SOUTH);
        setContent(content);
    }

    @Override
    void showSeller(int sellerId) {
        shownSeller = sellerId;
        Ui.run(this, null, () -> service.ofSeller(account.id(), sellerId), list -> {
            if (sellerId == shownSeller) {
                questions.show(list);
            }
        });
    }

    private void answer(Question question) {
        int sellerId = shownSeller;
        JTextArea asked = Ui.text(question.body());
        asked.setColumns(36);
        // Typing starts in the answer.
        asked.setFocusable(false);
        JTextArea text = Ui.typing(6);
        Ui.Form form = new Ui.Form().add("Product", Ui.plain(question.product())).add("Question", asked).addArea("Answer", text);
        ActionDialog.open(this, "Answer question", form, "Send answer", () -> {
            String body = text.getText();
            return () -> {
                service.answer(account.id(), sellerId, question.id(), body);
                return null;
            };
        }, nothing -> showSeller(sellerId));
    }
}
