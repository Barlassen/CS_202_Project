package marketlab.crud;

import static marketlab.crud.FieldDef.of;
import static marketlab.crud.FieldDef.reference;
import static marketlab.crud.FieldDef.text;

import java.util.List;

/** The form screens. */
public final class Definitions {

    private Definitions() {
    }

    public static List<TableDef> locationsAndTax() {
        return List.of(
                TableDef.of("countries", "Countries", "country", List.of("country_code"),
                                text("country_code", "Code").upperCase().matching("[A-Z]{2}", "Enter two letters, like TR."),
                                text("name", "Name"))
                        .orderBy("name").duplicate("A country with that code or name already exists."),
                TableDef.of("cities", "Cities", "city", List.of("city_id"),
                                country(), text("name", "Name"))
                        .orderBy("name_country_code, name").duplicate("This country already has a city with that name."),
                TableDef.of("delivery_zones", "Delivery zones", "delivery zone", List.of("delivery_zone_id"),
                                city(), text("name", "Name"))
                        .orderBy("name_city_id, name").duplicate("This city already has a delivery zone with that name."),
                TableDef.of("pickup_points", "Pickup points", "pickup point", List.of("pickup_point_id"),
                                city(), text("name", "Name"), text("opening_hours", "Opening hours"))
                        .orderBy("name_city_id, name"),
                TableDef.of("tax_rates", "Tax rates", "tax rate", List.of("tax_rate_id"),
                                country(), text("name", "Name"),
                                of(FieldType.DECIMAL, "rate_percent", "Rate (%)").between(0, 100))
                        .orderBy("name_country_code, name").duplicate("This country already has a tax rate with that name."));
    }

    public static TableDef addresses(int accountId) {
        return TableDef.of("addresses", "Addresses", "address", List.of("address_id"),
                        text("label", "Label"), text("street", "Street and number"), text("postal_code", "Postal code"), city())
                .orderBy("label").ownedBy("account_id", accountId)
                .fixedWhen("EXISTS (SELECT 1 FROM orders o WHERE t.address_id IN (o.address_id, o.shipping_address_id))",
                        "This address belongs to an order, so it can't be changed. Add a new address instead.");
    }

    public static TableDef paymentMethods(int customerId) {
        return TableDef.of("payment_methods", "Payment methods", "payment method", List.of("payment_method_id"),
                        FieldDef.choice("method_type", "Type", "card", "wallet", "bank_transfer"),
                        text("masked_number", "Number (only the last 4 digits are saved)").masked(),
                        of(FieldType.DATE, "expires_on", "Expiry date").optional())
                .orderBy("method_type, masked_number").ownedBy("customer_id", customerId)
                .fixedWhen("EXISTS (SELECT 1 FROM payments p WHERE p.payment_method_id = t.payment_method_id)",
                        "An order was paid with this payment method, so it can't be changed. Add a new one instead.");
    }

    public static TableDef promotions(int sellerId) {
        return TableDef.of("promotions", "Promotions", "promotion", List.of("promotion_id"),
                        text("name", "Name"), of(FieldType.INTEGER, "discount_percent", "Discount (%)").between(1, 100),
                        of(FieldType.DATE_TIME, "starts_at", "Starts"), of(FieldType.DATE_TIME, "ends_at", "Ends"),
                        FieldDef.computed(FieldType.TEXT, "state", "Status", """
                                CASE WHEN LOCALTIMESTAMP < t.starts_at THEN 'Planned'
                                     WHEN LOCALTIMESTAMP > t.ends_at THEN 'Ended' ELSE 'Active' END"""))
                .orderBy("ends_at DESC, promotion_id").ownedBy("seller_id", sellerId);
    }

    public static TableDef coupons(int promotionId) {
        return TableDef.of("coupons", "Coupons", "coupon", List.of("coupon_id"),
                        text("code", "Code").upperCase()
                                .matching("[A-Z0-9-]{3,20}", "Enter 3 to 20 letters (A-Z), digits or hyphens."),
                        of(FieldType.INTEGER, "max_uses", "Maximum uses").between(1, 1_000_000),
                        FieldDef.computed(FieldType.INTEGER, "used", "Used",
                                "SELECT COUNT(*)::int FROM coupon_redemptions r WHERE r.coupon_id = t.coupon_id"))
                .orderBy("code").duplicate("This coupon code is already in use. Choose another one.")
                .ownedBy("promotion_id", promotionId);
    }

    public static TableDef suppliers(int sellerId) {
        return TableDef.of("suppliers", "Suppliers", "supplier", List.of("supplier_id"),
                        text("name", "Name"),
                        text("contact_email", "Contact email").matching("[^@\\s]+@[^@\\s]+\\.[^@\\s]+", "Enter an email address like name@example.com."))
                .orderBy("name, supplier_id").ownedBy("seller_id", sellerId);
    }

    private static FieldDef country() {
        return reference("country_code", "Country", "countries", "country_code", "r.name");
    }

    private static FieldDef city() {
        return reference("city_id", "City", "cities", "city_id", "r.name || ' (' || r.country_code || ')'");
    }
}
