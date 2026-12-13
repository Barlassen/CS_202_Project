package marketlab.service;

import marketlab.db.UserException;

/** Checks text that a user typed. */
final class Input {

    static final int MAX_TEXT = 200;

    private Input() {
    }

    /** The text without spaces around it. The message says what to enter when there is none. */
    static String text(String typed, String missing) {
        String text = typed.strip();
        if (text.isEmpty()) {
            throw new UserException(missing);
        }
        if (text.length() > MAX_TEXT) {
            throw new UserException("Use at most " + MAX_TEXT + " characters.");
        }
        return text;
    }
}
