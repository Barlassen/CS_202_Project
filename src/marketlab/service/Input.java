package marketlab.service;

import marketlab.db.UserException;

/** Checks text that a user typed. */
final class Input {

    static final int MAX_TEXT = 200;
    /** For messages, reviews and questions. */
    static final int MAX_LONG_TEXT = 2000;

    private Input() {
    }

    /** The text without spaces around it. The message says what to enter when there is none. */
    static String text(String typed, String missing) {
        return text(typed, missing, MAX_TEXT);
    }

    static String text(String typed, String missing, int longest) {
        String text = typed.strip();
        if (text.isEmpty()) {
            throw new UserException(missing);
        }
        if (text.length() > longest) {
            throw new UserException("Use at most " + longest + " characters.");
        }
        return text;
    }
}
