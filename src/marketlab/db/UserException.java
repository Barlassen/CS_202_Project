package marketlab.db;

/** A problem the user can fix. Its message is shown as it is. */
public final class UserException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public UserException(String message) {
        super(message);
    }
}
