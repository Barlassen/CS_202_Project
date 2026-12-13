package marketlab.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Accounts and their customer, staff and courier subtypes. */
public final class AccountService {

    private final Db db;

    public AccountService(Db db) {
        this.db = db;
    }

    public List<Account> all() throws SQLException {
        return db.read(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT account_id, email, full_name, role FROM accounts ORDER BY account_id");
                 ResultSet r = s.executeQuery()) {
                List<Account> accounts = new ArrayList<>();
                while (r.next()) {
                    accounts.add(new Account(r.getInt(1), r.getString(2), r.getString(3), Role.fromDb(r.getString(4))));
                }
                return accounts;
            }
        });
    }

    public List<Option<Integer>> departments() throws SQLException {
        return options("SELECT department_id, name FROM departments ORDER BY name");
    }

    /** Vehicles that no courier uses yet. */
    public List<Option<Integer>> freeVehicles() throws SQLException {
        return options("""
                SELECT v.vehicle_id, v.fleet_code || ' (' || v.vehicle_type || ')'
                FROM vehicles v LEFT JOIN couriers c USING (vehicle_id)
                WHERE c.account_id IS NULL ORDER BY v.fleet_code""");
    }

    private List<Option<Integer>> options(String sql) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement s = c.prepareStatement(sql); ResultSet r = s.executeQuery()) {
                List<Option<Integer>> options = new ArrayList<>();
                while (r.next()) {
                    options.add(new Option<>(r.getInt(1), r.getString(2)));
                }
                return options;
            }
        });
    }

    /**
     * Adds the account and its subtype row in one transaction. The database can't require that
     * every account has a subtype (covering), so the application has to guarantee it here.
     */
    public Account register(NewAccount form) throws SQLException {
        String fullName = required(form.fullName(), "Enter a full name.");
        String email = required(form.email(), "Enter an email address.").toLowerCase(Locale.ROOT);
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new UserException("Enter an email address like name@example.com.");
        }
        String title = form.role() == Role.STAFF ? required(form.title(), "Enter a job title.") : null;
        if (form.role() == Role.STAFF && form.departmentId() == null) {
            throw new UserException("Choose a department.");
        }
        String license = form.role() == Role.COURIER ? required(form.licenseNo(), "Enter a licence number.") : null;

        return db.transaction(c -> {
            int id = insertAccount(c, email, fullName, form.role());
            switch (form.role()) {
                case CUSTOMER -> {
                    update(c, "INSERT INTO customers(account_id, tier_id) VALUES (?, "
                            + "(SELECT tier_id FROM loyalty_tiers WHERE min_points = 0 ORDER BY tier_id LIMIT 1))", id);
                    update(c, "INSERT INTO carts(customer_id) VALUES (?)", id);
                }
                case STAFF -> update(c, "INSERT INTO staff(account_id, title, department_id) VALUES (?, ?, ?)",
                        id, title, form.departmentId());
                case COURIER -> update(c, "INSERT INTO couriers(account_id, license_no, vehicle_id) VALUES (?, ?, ?)",
                        id, license, form.vehicleId());
            }
            return new Account(id, email, fullName, form.role());
        });
    }

    private static int insertAccount(Connection c, String email, String fullName, Role role) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(
                "INSERT INTO accounts(email, full_name, role) VALUES (?, ?, ?) RETURNING account_id")) {
            s.setString(1, email);
            s.setString(2, fullName);
            s.setString(3, role.dbValue);
            try (ResultSet r = s.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    private static void update(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                if (values[i] == null) {
                    s.setNull(i + 1, Types.INTEGER);
                } else {
                    s.setObject(i + 1, values[i]);
                }
            }
            s.executeUpdate();
        }
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new UserException(message);
        }
        return value.strip();
    }

    /** The figures on the home screen, in display order. */
    public Map<String, String> summary(Account account) throws SQLException {
        return switch (account.role()) {
            case CUSTOMER -> row(account.id(), """
                    SELECT COALESCE(t.name || ' (' || t.discount_percent || '% off)', 'None') AS "Loyalty tier",
                           c.loyalty_points AS "Loyalty points",
                           (SELECT COALESCE(SUM(l.quantity), 0) FROM carts k JOIN cart_lines l USING (cart_id)
                            WHERE k.customer_id = c.account_id) AS "Items in the cart",
                           (SELECT COUNT(*) FROM orders o WHERE o.customer_id = c.account_id
                            AND o.status IN ('placed', 'shipped')) AS "Open orders",
                           (SELECT COUNT(*) FROM customer_notifications n WHERE n.customer_id = c.account_id
                            AND n.read_at IS NULL) AS "Unread notifications"
                    FROM customers c LEFT JOIN loyalty_tiers t USING (tier_id) WHERE c.account_id = ?""");
            case STAFF -> row(account.id(), """
                    SELECT s.title AS "Job title", d.name AS "Department",
                           COALESCE((SELECT string_agg(o.name, ', ' ORDER BY o.name) FROM seller_staff ss
                             JOIN seller_organizations o USING (seller_id)
                             WHERE ss.staff_account_id = s.account_id), 'None') AS "Sellers",
                           (SELECT COUNT(DISTINCT o.order_id) FROM orders o JOIN stock_reservations r USING (order_id)
                             JOIN seller_staff ss USING (seller_id)
                             WHERE o.status = 'placed' AND ss.staff_account_id = s.account_id AND r.quantity > (
                               SELECT COALESCE(SUM(fl.quantity), 0) FROM fulfillment_lines fl JOIN fulfillments f USING (fulfillment_id, order_id)
                               WHERE f.order_id = r.order_id AND fl.line_no = r.line_no AND f.seller_id = r.seller_id
                                 AND f.warehouse_id = r.warehouse_id)) AS "Orders to ship",
                           (SELECT COUNT(DISTINCT r.return_id) FROM return_requests r JOIN return_lines rl USING (return_id, order_id)
                             JOIN order_lines ol USING (order_id, line_no) JOIN listings l USING (listing_id)
                             JOIN seller_staff ss USING (seller_id)
                             WHERE r.status = 'requested' AND ss.staff_account_id = s.account_id) AS "Returns to decide",
                           (SELECT COUNT(*) FROM support_tickets t WHERE t.status = 'open' AND\s""" + SupportService.WAITS_FOR_STAFF + """
                            ) AS "Tickets to answer",
                           (SELECT COUNT(*) FROM product_questions q
                             WHERE NOT EXISTS (SELECT 1 FROM product_answers n WHERE n.question_id = q.question_id)
                               AND EXISTS (SELECT 1 FROM listings l JOIN variants v USING (variant_id) JOIN seller_staff ss USING (seller_id)
                                           WHERE v.product_id = q.product_id AND ss.staff_account_id = s.account_id)) AS "Questions to answer"
                    FROM staff s JOIN departments d USING (department_id) WHERE s.account_id = ?""");
            case COURIER -> row(account.id(), """
                    SELECT c.license_no AS "Licence number",
                           COALESCE(v.fleet_code || ' (' || v.vehicle_type || ')', 'None') AS "Vehicle",
                           COALESCE((SELECT string_agg(z.name, ', ' ORDER BY z.name) FROM courier_zones cz
                             JOIN delivery_zones z USING (delivery_zone_id)
                             WHERE cz.courier_id = c.account_id), 'None') AS "Delivery zones",
                           (SELECT COUNT(*) FROM shipments s JOIN packages p USING (package_id)
                             JOIN fulfillments f USING (fulfillment_id) JOIN orders o USING (order_id)
                             JOIN addresses a ON a.address_id = o.shipping_address_id
                             WHERE s.status = 'shipped' AND a.city_id IN (
                               SELECT z.city_id FROM courier_zones cz JOIN delivery_zones z USING (delivery_zone_id)
                               WHERE cz.courier_id = c.account_id)) AS "Packages to deliver"
                    FROM couriers c LEFT JOIN vehicles v USING (vehicle_id) WHERE c.account_id = ?""");
        };
    }

    private Map<String, String> row(int accountId, String sql) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setInt(1, accountId);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) {
                        throw new UserException("This account no longer exists.");
                    }
                    Map<String, String> values = new LinkedHashMap<>();
                    for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) {
                        values.put(r.getMetaData().getColumnLabel(i), r.getString(i));
                    }
                    return values;
                }
            }
        });
    }
}
