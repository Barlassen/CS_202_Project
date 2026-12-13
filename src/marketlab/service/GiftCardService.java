package marketlab.service;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

public final class GiftCardService {

    public static final int MIN_CENTS = 10_00;
    public static final int MAX_CENTS = 10_000_00;
    /** Without characters that are easily confused, such as 0 and O. */
    private static final String CODE_CHARACTERS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Db db;

    public GiftCardService(Db db) {
        this.db = db;
    }

    /** The cards this customer bought, newest first. */
    public List<GiftCard> all(int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new GiftCard(r.getInt(1), r.getString(2), r.getInt(3), r.getInt(4)), """
                SELECT gift_card_id, code, initial_cents, balance_cents FROM gift_cards
                WHERE buyer_customer_id = ? ORDER BY gift_card_id DESC""", customerId));
    }

    public GiftCard buy(int customerId, int cents) throws SQLException {
        if (cents < MIN_CENTS || cents > MAX_CENTS) {
            throw new UserException("Choose an amount between " + Money.format(MIN_CENTS) + " and " + Money.format(MAX_CENTS) + ".");
        }
        String code = newCode("GIFT");
        return db.transaction(c -> Rows.first(c, r -> new GiftCard(r.getInt(1), code, cents, cents), """
                INSERT INTO gift_cards(buyer_customer_id, code, initial_cents, balance_cents) VALUES (?, ?, ?, ?)
                RETURNING gift_card_id""", customerId, code, cents, cents));
    }

    /** The code works like money, so it must not be possible to guess it. */
    static String newCode(String prefix) {
        StringBuilder code = new StringBuilder(prefix);
        for (int i = 0; i < 12; i++) {
            if (i % 4 == 0) {
                code.append('-');
            }
            code.append(CODE_CHARACTERS.charAt(RANDOM.nextInt(CODE_CHARACTERS.length())));
        }
        return code.toString();
    }
}
