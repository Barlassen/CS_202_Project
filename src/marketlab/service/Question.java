package marketlab.service;

import java.time.LocalDateTime;
import java.util.List;

/** A public question about a product. Answers are ready to show, as in "Ece Demir: Yes.". */
public record Question(int id, String product, String author, LocalDateTime at, String body, List<String> answers) {

    public String status() {
        return answers.isEmpty() ? "Not answered" : answers.size() == 1 ? "1 answer" : answers.size() + " answers";
    }
}
