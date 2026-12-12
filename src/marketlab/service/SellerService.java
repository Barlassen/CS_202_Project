package marketlab.service;

import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;

public final class SellerService {

    private final Db db;

    public SellerService(Db db) {
        this.db = db;
    }

    /** The sellers a staff member works for or owns. */
    public List<Option<Integer>> ofStaff(int staffId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                SELECT s.seller_id, s.name FROM seller_organizations s
                WHERE s.owner_account_id = ?
                   OR EXISTS (SELECT 1 FROM seller_staff f WHERE f.seller_id = s.seller_id AND f.staff_account_id = ?)
                ORDER BY s.name""", staffId, staffId));
    }
}
