package marketlab.ui;

import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import marketlab.service.Question;

/** A list of questions with the selected question and its answers below it. */
final class QuestionList extends JSplitPane {
    private static final long serialVersionUID = 1L;

    private final Grid<Question> questions = new Grid<>(Question::id);
    private final JTextArea text = Ui.text("");
    private final String empty;

    /** The empty text is shown when there are no questions. */
    QuestionList(boolean showAuthor, String empty, Consumer<Question> onSelect) {
        super(VERTICAL_SPLIT);
        this.empty = empty;
        questions.text("Product", 170, Question::product);
        if (showAuthor) {
            questions.text("Customer", 120, Question::author);
        }
        questions.text("Asked", 125, q -> Ui.dateTime(q.at()))
                .text("Question", 320, q -> q.body().replace('\n', ' '))
                .text("Status", 100, Question::status);
        questions.onSelect(q -> {
            show(q);
            onSelect.accept(q);
        });
        text.setBorder(Ui.padding(Ui.GAP));
        JScrollPane lower = new JScrollPane(text);
        lower.setBorder(BorderFactory.createEmptyBorder());
        setTopComponent(new JScrollPane(questions));
        setBottomComponent(lower);
        setResizeWeight(0.6);
        setDividerLocation(260);
        setBorder(BorderFactory.createEmptyBorder());
    }

    void show(List<Question> list) {
        questions.show(list);
    }

    Question selected() {
        return questions.selected();
    }

    private void show(Question q) {
        if (q == null) {
            text.setText(questions.getRowCount() == 0 ? empty : "Select a question to read its answers.");
        } else {
            text.setText(q.body() + "\n\n" + (q.answers().isEmpty() ? "Not answered yet." : String.join("\n\n", q.answers())));
        }
        text.setCaretPosition(0);
    }
}
