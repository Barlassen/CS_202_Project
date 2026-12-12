package marketlab.service;

/** The three subtypes of an account (ISA). */
public enum Role {
    CUSTOMER("customer", "Customer"),
    STAFF("staff", "Staff"),
    COURIER("courier", "Courier");

    /** The value stored in accounts.role. */
    public final String dbValue;
    private final String label;

    Role(String dbValue, String label) {
        this.dbValue = dbValue;
        this.label = label;
    }

    static Role fromDb(String value) {
        for (Role role : values()) {
            if (role.dbValue.equals(value)) {
                return role;
            }
        }
        throw new IllegalArgumentException("Unknown role: " + value);
    }

    @Override
    public String toString() {
        return label;
    }
}
