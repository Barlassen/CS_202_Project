package marketlab.crud;

import static marketlab.crud.FieldDef.of;
import static marketlab.crud.FieldDef.reference;
import static marketlab.crud.FieldDef.text;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

/** The form screens. */
public final class Definitions {

    private static final String ACCOUNT_NAME = "(SELECT a.full_name FROM accounts a WHERE a.account_id = r.account_id)";
    private static final String CATEGORY =
            "r.name || COALESCE(' (' || (SELECT c.name FROM categories c WHERE c.category_id = r.parent_id) || ')', '')";

    private Definitions() {
    }

    public static List<Section> locationsAndTax() {
        return Stream.of(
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
                        .orderBy("name_country_code, name").duplicate("This country already has a tax rate with that name.")).map(Section::of).toList();
    }

    /** The shared catalogue that every seller makes listings from. */
    public static List<Section> products() {
        TableDef products = TableDef.of("products", "Products", "product", List.of("product_id"),
                        text("name", "Name"),
                        reference("category_id", "Category", "categories", "category_id", CATEGORY), reference("brand_id", "Brand", "brands", "brand_id", "r.name"),
                        of(FieldType.LONG_TEXT, "description", "Description"))
                .orderBy("name, product_id");
        TableDef values = TableDef.of("variant_values", "Variant details", "variant detail", List.of("variant_id", "attribute_id"),
                        reference("variant_id", "Variant", "variants", "variant_id",
                                "(SELECT p.name FROM products p WHERE p.product_id = r.product_id) || ' (' || r.variant_name || ')'"),
                        reference("attribute_id", "Attribute", "attributes", "attribute_id", "r.name"), text("value", "Value"))
                .orderBy("name_variant_id, name_attribute_id").duplicate("This variant already has a value for that attribute.");
        TableDef categories = TableDef.of("categories", "Categories", "category", List.of("category_id"),
                        text("name", "Name"), reference("parent_id", "Part of", "categories", "category_id", "r.name").optional())
                .orderBy("name").duplicate("A category with that name already exists.")
                .refusedWhen("""
                        EXISTS (WITH RECURSIVE above AS (
                                  SELECT c.parent_id FROM categories c WHERE c.category_id = t.category_id
                                  UNION SELECT c.parent_id FROM categories c JOIN above ON c.category_id = above.parent_id)
                                SELECT 1 FROM above WHERE above.parent_id = t.category_id)""",
                        "A category can't be a part of itself or of one of its own subcategories.");
        return List.of(
                Section.of(products, product -> List.of(
                        TableDef.of("variants", "Variants", "variant", List.of("variant_id"),
                                        text("variant_name", "Name"),
                                        text("sku", "SKU").upperCase().matching("[A-Z0-9-]{3,30}", "Enter 3 to 30 letters (A-Z), digits or hyphens."))
                                .orderBy("variant_name, variant_id").duplicate("Another variant already has this SKU.").ownedBy("product_id", product),
                        TableDef.of("product_images", "Pictures", "picture", List.of("image_id"),
                                        text("alt_text", "Description"), link("image_url", "Link"),
                                        of(FieldType.INTEGER, "display_order", "Position").between(0, 999).startingWith(() -> 0))
                                .orderBy("display_order, image_id").ownedBy("product_id", product),
                        TableDef.of("product_documents", "Documents", "document", List.of("document_id"),
                                        text("document_type", "Type"), link("file_url", "Link"))
                                .orderBy("document_type, document_id").ownedBy("product_id", product))),
                Section.of(values),
                Section.of(categories),
                Section.of(TableDef.of("brands", "Brands", "brand", List.of("brand_id"), text("name", "Name"))
                        .orderBy("name").duplicate("A brand with that name already exists.")),
                Section.of(TableDef.of("attributes", "Attributes", "attribute", List.of("attribute_id"), text("name", "Name"))
                        .orderBy("name").duplicate("An attribute with that name already exists.")));
    }

    public static List<Section> warehouses() {
        TableDef warehouses = TableDef.of("warehouses", "Warehouses", "warehouse", List.of("warehouse_id"), text("name", "Name"), city())
                .orderBy("name, warehouse_id");
        return List.of(Section.of(warehouses, warehouse -> List.of(
                TableDef.of("storage_bins", "Storage bins", "storage bin", List.of("bin_id"),
                                text("zone_code", "Zone").upperCase(), text("code", "Code").upperCase(),
                                FieldDef.computed(FieldType.INTEGER, "units", "Available units",
                                        "SELECT COALESCE(SUM(b.quantity), 0)::int FROM stock_batches b WHERE b.bin_id = t.bin_id"))
                        .orderBy("zone_code, code").duplicate("This zone already has a bin with that code.").ownedBy("warehouse_id", warehouse),
                TableDef.of("warehouse_inspections", "Inspections", "inspection", List.of("inspection_id"),
                                staff("staff_id", "Inspected by"), text("result", "Result"),
                                of(FieldType.DATE_TIME, "inspected_at", "Date").startingWith(Definitions::now))
                        .orderBy("inspected_at DESC, inspection_id DESC").ownedBy("warehouse_id", warehouse))));
    }

    public static List<Section> sellers() {
        TableDef sellers = TableDef.of("seller_organizations", "Sellers", "seller", List.of("seller_id"),
                        text("name", "Name"), reference("owner_account_id", "Owner", "accounts", "account_id", "r.full_name || ' (' || r.role || ')'"),
                        reference("plan_id", "Commission plan", "commission_plans", "plan_id", "r.name || ' (' || r.rate_percent || '%)'"),
                        FieldDef.computed(FieldType.TEXT, "verification", "Verification", """
                                COALESCE((SELECT v.status FROM seller_verifications v WHERE v.seller_id = t.seller_id
                                          ORDER BY v.verification_id DESC LIMIT 1), 'none')"""))
                .orderBy("name, seller_id");
        TableDef payouts = TableDef.of("seller_payouts", "Payouts", "payout", List.of("payout_id"),
                        reference("payout_account_id", "Payout account", "seller_payout_accounts", "payout_account_id",
                                "(SELECT s.name FROM seller_organizations s WHERE s.seller_id = r.seller_id) || ' (' || right(r.masked_iban, 4) || ')'"),
                        of(FieldType.DATE, "period_start", "From"), of(FieldType.DATE, "period_end", "To"),
                        of(FieldType.MONEY, "amount_cents", "Amount (TRY)").between(0, 20_000_000),
                        FieldDef.choice("status", "Status", "scheduled", "paid", "failed"), of(FieldType.DATE_TIME, "paid_at", "Paid at").optional())
                .orderBy("period_start DESC, payout_id DESC")
                .refusedWhen("(t.status = 'paid') <> (t.paid_at IS NOT NULL)",
                        "Enter when the payout was paid if its status is paid, and leave that empty otherwise.");
        return List.of(
                Section.of(sellers, seller -> List.of(
                        TableDef.of("seller_staff", "Staff", "staff member", List.of("seller_id", "staff_account_id"),
                                        staff("staff_account_id", "Name"), of(FieldType.DATE_TIME, "assigned_at", "Assigned").readOnly())
                                .orderBy("name_staff_account_id").duplicate("This person already works for the seller.").ownedBy("seller_id", seller),
                        TableDef.of("seller_verifications", "Verifications", "verification", List.of("verification_id"),
                                        FieldDef.choice("status", "Status", "pending", "approved", "rejected"),
                                        staff("checked_by", "Checked by").optional(), of(FieldType.DATE_TIME, "checked_at", "Checked at").optional())
                                .orderBy("verification_id DESC").ownedBy("seller_id", seller)
                                .refusedWhen("(t.status = 'pending') <> (t.checked_by IS NULL) OR (t.status = 'pending') <> (t.checked_at IS NULL)",
                                        "An approved or rejected verification needs who checked it and when. A pending one has neither."),
                        TableDef.of("seller_policies", "Policies", "policy", List.of("policy_id"),
                                        text("policy_type", "Type"), of(FieldType.LONG_TEXT, "body", "Text"),
                                        of(FieldType.DATE, "effective_at", "In effect from").startingWith(LocalDate::now))
                                .orderBy("policy_type, effective_at DESC, policy_id").ownedBy("seller_id", seller),
                        TableDef.of("seller_payout_accounts", "Payout accounts", "payout account", List.of("payout_account_id"),
                                        text("masked_iban", "IBAN (only the last 4 digits are saved)").masked().fixed(),
                                        FieldDef.choice("status", "Status", "pending", "verified", "disabled"))
                                .orderBy("payout_account_id").ownedBy("seller_id", seller))),
                Section.of(payouts),
                Section.of(TableDef.of("commission_plans", "Commission plans", "commission plan", List.of("plan_id"),
                                text("name", "Name"), of(FieldType.DECIMAL, "rate_percent", "Rate (%)").between(0, 50))
                        .orderBy("name").duplicate("A commission plan with that name already exists.")));
    }

    /** Staff and couriers register themselves, so here they can only be edited. */
    public static List<Section> organization() {
        TableDef carriers = TableDef.of("carriers", "Carriers", "carrier", List.of("carrier_id"), text("name", "Name"))
                .orderBy("name").duplicate("A carrier with that name already exists.");
        return List.of(
                Section.of(TableDef.of("departments", "Departments", "department", List.of("department_id"),
                                text("name", "Name"), of(FieldType.MONEY, "budget_cents", "Budget (TRY)").between(0, 20_000_000).startingWith(() -> 0),
                                staff("manager_id", "Manager").optional())
                        .orderBy("name").duplicate("A department with that name already exists.")),
                Section.of(TableDef.of("staff", "Staff", "staff member", List.of("account_id"),
                                person(), text("title", "Job title"),
                                reference("department_id", "Department", "departments", "department_id", "r.name"))
                        .orderBy("full_name, key_account_id").editOnly()),
                Section.of(TableDef.of("couriers", "Couriers", "courier", List.of("account_id"),
                                person(), text("license_no", "Licence number").upperCase(),
                                reference("vehicle_id", "Vehicle", "vehicles", "vehicle_id", "r.fleet_code || ' (' || r.vehicle_type || ')'").optional())
                        .orderBy("full_name, key_account_id").duplicate("Another courier already has this licence number or vehicle.").editOnly()),
                Section.of(TableDef.of("courier_zones", "Courier zones", "courier zone", List.of("courier_id", "delivery_zone_id"),
                                reference("courier_id", "Courier", "couriers", "account_id", ACCOUNT_NAME),
                                reference("delivery_zone_id", "Delivery zone", "delivery_zones", "delivery_zone_id",
                                        "r.name || ' (' || (SELECT c.name FROM cities c WHERE c.city_id = r.city_id) || ')'"),
                                of(FieldType.DATE_TIME, "since", "Since").readOnly())
                        .orderBy("name_courier_id, name_delivery_zone_id").duplicate("This courier already works in that delivery zone.")),
                Section.of(TableDef.of("vehicles", "Vehicles", "vehicle", List.of("vehicle_id"),
                                text("fleet_code", "Fleet code").upperCase(), FieldDef.choice("vehicle_type", "Type", "bicycle", "motorbike", "van"),
                                of(FieldType.INTEGER, "capacity_kg", "Capacity (kg)").between(1, 100_000))
                        .orderBy("fleet_code").duplicate("A vehicle with that fleet code already exists.")),
                Section.of(carriers, carrier -> List.of(
                        TableDef.of("carrier_services", "Services", "service", List.of("carrier_id", "service_code"),
                                        text("service_code", "Code").upperCase().matching("[A-Z0-9]{2,10}", "Enter 2 to 10 letters (A-Z) or digits."),
                                        text("name", "Name"), of(FieldType.INTEGER, "max_delivery_days", "Delivery within (days)").between(1, 365))
                                .orderBy("max_delivery_days, service_code").duplicate("This carrier already has a service with that code.")
                                .ownedBy("carrier_id", carrier))),
                Section.of(TableDef.of("loyalty_tiers", "Loyalty tiers", "loyalty tier", List.of("tier_id"),
                                text("name", "Name"), of(FieldType.INTEGER, "min_points", "From (points)").between(0, 1_000_000),
                                of(FieldType.INTEGER, "discount_percent", "Discount (%)").between(0, 50))
                        .orderBy("min_points, tier_id").duplicate("A loyalty tier with that name already exists.")));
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

    private static FieldDef staff(String column, String label) {
        return reference(column, label, "staff", "account_id", ACCOUNT_NAME);
    }

    /** The name of a staff member or courier, which is kept with the account. */
    private static FieldDef person() {
        return FieldDef.computed(FieldType.TEXT, "full_name", "Name", "SELECT a.full_name FROM accounts a WHERE a.account_id = t.account_id");
    }

    private static FieldDef link(String column, String label) {
        return text(column, label).matching("https?://\\S+", "Enter a link that starts with https://.");
    }

    private static Object now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);
    }
}
