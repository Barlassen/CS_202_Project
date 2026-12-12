package marketlab.service;

/** A record shown by name in a drop-down list. An id of null means "none". */
public record Option<K>(K id, String label) {
    @Override
    public String toString() {
        return label;
    }
}
