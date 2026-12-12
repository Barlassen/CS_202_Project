-- MarketLab sample data (PostgreSQL). Run it once, right after marketlab_postgres.sql.
-- Every table gets rows. Dates are relative to the day of installation, so the
-- active promotions are still active when the demo is opened.
--
-- Money is in cents. For every order:
--   total_cents = sum of its lines (checked by the database)
--   paid        = total - loyalty discount - coupon discount - gift cards
-- The coupon discount applies to the coupon seller's lines, after the loyalty discount.

SET client_encoding = 'UTF8';
BEGIN;

-- Locations and tax
INSERT INTO countries(country_code, name) VALUES ('TR','Türkiye'), ('DE','Germany');
INSERT INTO cities(city_id, country_code, name) VALUES
  (1,'TR','Istanbul'), (2,'TR','Ankara'), (3,'TR','Izmir'), (4,'DE','Berlin');
INSERT INTO delivery_zones(delivery_zone_id, city_id, name) VALUES
  (1,1,'Kadıköy'), (2,2,'Çankaya'), (3,1,'Beşiktaş'), (4,3,'Konak');
INSERT INTO pickup_points(pickup_point_id, city_id, name, opening_hours) VALUES
  (1,1,'Kadıköy Locker','08:00-22:00'), (2,2,'Kızılay Store','10:00-20:00');
INSERT INTO tax_rates(tax_rate_id, country_code, name, rate_percent) VALUES
  (1,'TR','Standard VAT',20), (2,'TR','Reduced VAT',10), (3,'DE','Standard VAT',19);

-- People
INSERT INTO loyalty_tiers(tier_id, name, min_points, discount_percent) VALUES
  (1,'Bronze',0,0), (2,'Silver',500,5), (3,'Gold',1500,10);
INSERT INTO departments(department_id, name, budget_cents) VALUES
  (1,'Seller Operations',5000000), (2,'Warehouse Operations',8000000), (3,'Customer Support',3000000);
INSERT INTO vehicles(vehicle_id, fleet_code, vehicle_type, capacity_kg) VALUES
  (1,'BIKE-01','bicycle',20), (2,'VAN-01','van',800), (3,'MOTO-01','motorbike',40);
INSERT INTO accounts(account_id, email, full_name, role) VALUES
  (1,'deniz@example.test','Deniz Yılmaz','customer'),
  (2,'ece@example.test','Ece Demir','staff'),
  (3,'mert@example.test','Mert Kaya','staff'),
  (4,'asli@example.test','Aslı Çelik','courier'),
  (5,'selin@example.test','Selin Aydın','customer'),
  (6,'can@example.test','Can Arslan','customer'),
  (7,'zeynep@example.test','Zeynep Koç','staff'),
  (8,'burak@example.test','Burak Şahin','courier'),
  (9,'okan@example.test','Okan Er','staff');
INSERT INTO customers(account_id, joined_at, loyalty_points, tier_id) VALUES
  (1, CURRENT_TIMESTAMP - INTERVAL '200 days', 620, 2),
  (5, CURRENT_TIMESTAMP - INTERVAL '90 days', 120, 1),
  (6, CURRENT_TIMESTAMP - INTERVAL '60 days', 0, NULL);
INSERT INTO staff(account_id, title, department_id) VALUES
  (2,'Store manager',1), (3,'Store manager',3), (7,'Warehouse supervisor',2), (9,'Store manager',1);
UPDATE departments SET manager_id = CASE department_id WHEN 1 THEN 2 WHEN 2 THEN 7 ELSE 3 END;
INSERT INTO couriers(account_id, license_no, vehicle_id) VALUES (4,'TR-34-0001',1), (8,'TR-06-0002',2);
INSERT INTO courier_zones(courier_id, delivery_zone_id) VALUES (4,1), (4,3), (8,2), (8,4);
INSERT INTO addresses(address_id, account_id, city_id, label, street, postal_code) VALUES
  (1,1,1,'Home','Örnek Sokak 12, Kadıköy','34710'),
  (2,1,1,'Office','Deneme Caddesi 5, Beşiktaş','34353'),
  (3,5,2,'Home','Çınar Sokak 8, Çankaya','06680'),
  (4,6,3,'Home','Liman Caddesi 21, Konak','35250');
INSERT INTO payment_methods(payment_method_id, customer_id, method_type, masked_number, expires_on) VALUES
  (1,1,'card','**** **** **** 4242','2029-12-31'),
  (2,5,'wallet','wallet ****17',NULL),
  (3,6,'bank_transfer','TR** **** 0093',NULL),
  (4,1,'wallet','wallet ****42',NULL);
INSERT INTO customer_notifications(notification_id, customer_id, message, created_at, read_at) VALUES
  (1,1,'Your return for order 1 was approved.', CURRENT_TIMESTAMP - INTERVAL '30 days', CURRENT_TIMESTAMP - INTERVAL '29 days'),
  (2,1,'Order 4 is on its way.', CURRENT_TIMESTAMP - INTERVAL '2 days', NULL),
  (3,6,'We could not deliver order 8. The courier will try again.', CURRENT_TIMESTAMP - INTERVAL '1 day', NULL);

-- Sellers
INSERT INTO commission_plans(plan_id, name, rate_percent) VALUES (1,'Standard',12.5), (2,'Premium',9);
INSERT INTO seller_organizations(seller_id, name, owner_account_id, plan_id) VALUES
  (1,'Nova Teknoloji',2,1), (2,'Ev & Yaşam',3,2), (3,'Kampüs Kırtasiye',9,1);
INSERT INTO seller_staff(seller_id, staff_account_id) VALUES (1,2), (2,3), (3,9), (1,7), (2,7), (3,7);
INSERT INTO seller_verifications(verification_id, seller_id, status, checked_by, checked_at) VALUES
  (1,1,'approved',3, CURRENT_TIMESTAMP - INTERVAL '180 days'),
  (2,2,'approved',2, CURRENT_TIMESTAMP - INTERVAL '170 days'),
  (3,3,'pending',NULL,NULL);
INSERT INTO seller_policies(policy_id, seller_id, policy_type, body, effective_at) VALUES
  (1,1,'returns','Electronics can be returned within 14 days of delivery.', CURRENT_DATE - 180),
  (2,2,'returns','Home products can be returned within 30 days of delivery.', CURRENT_DATE - 170),
  (3,3,'shipping','Orders placed before 14:00 ship the same day.', CURRENT_DATE - 60);
INSERT INTO seller_payout_accounts(payout_account_id, seller_id, masked_iban, status) VALUES
  (1,1,'TR** **** **** 1001','verified'), (2,2,'TR** **** **** 2002','verified'), (3,3,'TR** **** **** 3003','pending');
INSERT INTO seller_payouts(payout_id, payout_account_id, period_start, period_end, amount_cents, status, paid_at) VALUES
  (1,1,CURRENT_DATE - 60,CURRENT_DATE - 31,218662,'paid', CURRENT_TIMESTAMP - INTERVAL '28 days'),
  (2,1,CURRENT_DATE - 30,CURRENT_DATE - 1,157412,'scheduled',NULL);

-- Catalogue
INSERT INTO categories(category_id, name, parent_id) VALUES
  (1,'Electronics',NULL), (2,'Home',NULL), (3,'Stationery',NULL), (4,'Audio',1), (5,'Computer Accessories',1);
INSERT INTO brands(brand_id, name) VALUES (1,'Nova'), (2,'Rota'), (3,'Masa');
INSERT INTO products(product_id, category_id, brand_id, name, description) VALUES
  (1,4,1,'Wireless Headphones','Over-ear Bluetooth headphones.'),
  (2,5,1,'USB-C Hub','Six-port laptop hub.'),
  (3,3,2,'Notebook Set','Three recycled-paper notebooks.'),
  (4,2,3,'Desk Lamp','Adjustable LED desk lamp.'),
  (5,2,3,'Ceramic Mug','Handmade ceramic mug.'),
  (6,3,2,'Pen Set','Five refillable pens.'),
  (7,5,1,'Mechanical Keyboard','Compact keyboard with tactile switches.'),
  (8,2,2,'Canvas Backpack','Backpack with a padded laptop sleeve.');
INSERT INTO variants(variant_id, product_id, sku, variant_name) VALUES
  (1,1,'HEAD-BLK','Black'), (2,2,'HUB-SLV','Silver'), (3,3,'NOTE-A5','A5'), (4,4,'LAMP-WHT','White'),
  (5,5,'MUG-BLU','Blue'), (6,6,'PEN-5','Five pack'), (7,1,'HEAD-WHT','White'), (8,7,'KEYB-TRQ','Turkish Q'),
  (9,8,'BAG-GRY','Grey'), (10,3,'NOTE-A4','A4');
INSERT INTO attributes(attribute_id, name) VALUES (1,'Color'), (2,'Size'), (3,'Layout');
INSERT INTO variant_values(variant_id, attribute_id, value) VALUES
  (1,1,'Black'), (2,1,'Silver'), (3,2,'A5'), (4,1,'White'), (5,1,'Blue'), (6,2,'Five pack'),
  (7,1,'White'), (8,3,'Turkish Q'), (9,1,'Grey'), (10,2,'A4');
INSERT INTO product_images(image_id, product_id, image_url, alt_text, display_order) VALUES
  (1,1,'https://example.test/images/headphones-front.jpg','Headphones, front view',0),
  (2,1,'https://example.test/images/headphones-side.jpg','Headphones, side view',1),
  (3,4,'https://example.test/images/desk-lamp.jpg','Desk lamp on a table',0),
  (4,7,'https://example.test/images/keyboard.jpg','Keyboard from above',0);
INSERT INTO product_documents(document_id, product_id, document_type, file_url) VALUES
  (1,1,'User manual','https://example.test/docs/headphones-manual.pdf'),
  (2,4,'Energy label','https://example.test/docs/desk-lamp-label.pdf');
INSERT INTO listings(listing_id, seller_id, variant_id, price_cents, active) VALUES
  (1,1,1,249900,TRUE), (2,1,2,89900,TRUE), (3,3,3,34900,TRUE), (4,2,4,129900,TRUE),
  (5,2,5,44900,TRUE), (6,3,6,29900,TRUE), (7,1,7,259900,TRUE), (8,1,8,179900,TRUE),
  (9,2,9,99900,TRUE), (10,3,10,39900,TRUE),
  (11,2,3,36900,TRUE),    -- the same variant as listing 3, from another seller
  (12,1,9,94900,FALSE);
INSERT INTO price_history(price_history_id, listing_id, old_price_cents, new_price_cents, changed_at) VALUES
  (1,1,269900,249900, CURRENT_TIMESTAMP - INTERVAL '50 days'),
  (2,4,119900,129900, CURRENT_TIMESTAMP - INTERVAL '45 days');

-- Shopping and marketing
INSERT INTO carts(cart_id, customer_id) VALUES (1,1), (2,5), (3,6);
INSERT INTO cart_lines(cart_id, listing_id, quantity) VALUES (1,5,1), (2,3,2);
INSERT INTO wishlists(wishlist_id, customer_id, name) VALUES (1,1,'Favorites'), (2,5,'Dorm room');
INSERT INTO wishlist_items(wishlist_id, listing_id) VALUES (1,8), (1,9), (2,4);
INSERT INTO promotions(promotion_id, seller_id, name, starts_at, ends_at, discount_percent) VALUES
  (1,1,'Winter Tech Weeks', CURRENT_TIMESTAMP - INTERVAL '30 days', CURRENT_TIMESTAMP + INTERVAL '60 days',10),
  (2,3,'Back to Campus', CURRENT_TIMESTAMP - INTERVAL '30 days', CURRENT_TIMESTAMP + INTERVAL '60 days',15),
  (3,2,'Autumn Home Sale', CURRENT_TIMESTAMP - INTERVAL '90 days', CURRENT_TIMESTAMP - INTERVAL '20 days',20);
INSERT INTO coupons(coupon_id, promotion_id, code, max_uses) VALUES
  (1,1,'NOVA10',100),
  (2,2,'CAMPUS15',50),
  (3,1,'LASTONE',1),      -- already used by order 4
  (4,3,'AUTUMN20',100);   -- its promotion has ended
-- The use of GIFT-1001 in order 3 reduces its balance (trigger).
INSERT INTO gift_cards(gift_card_id, buyer_customer_id, code, initial_cents, balance_cents) VALUES
  (1,1,'GIFT-1001',100000,100000), (2,5,'GIFT-1002',25000,25000);

-- Warehouses and stock
INSERT INTO warehouses(warehouse_id, name, city_id) VALUES
  (1,'Istanbul Fulfillment Center',1), (2,'Ankara Fulfillment Center',2);
INSERT INTO storage_bins(bin_id, warehouse_id, zone_code, code) VALUES
  (1,1,'A','A-01'), (2,1,'B','B-01'), (3,2,'A','A-01'), (4,2,'B','B-01');
INSERT INTO warehouse_inspections(inspection_id, warehouse_id, staff_id, result, inspected_at) VALUES
  (1,1,7,'Passed', CURRENT_TIMESTAMP - INTERVAL '20 days'),
  (2,2,7,'Passed, one damaged mug removed', CURRENT_TIMESTAMP - INTERVAL '12 days');
-- Stock before the orders below. Their reservations reduce available_qty (trigger).
INSERT INTO stock_positions(seller_id, variant_id, warehouse_id, available_qty, reorder_point) VALUES
  (1,1,1,12,3), (1,1,2,5,2), (1,2,1,10,4), (1,2,2,8,3), (1,7,1,6,2), (1,8,1,5,5), (1,9,1,3,1),
  (2,4,2,9,3), (2,5,2,13,3), (2,9,1,7,2), (2,3,2,10,3),
  (3,3,2,24,5), (3,6,2,18,4), (3,10,2,3,3), (3,3,1,6,2);
-- Batches start with the received quantity; the movements below bring them up to date.
INSERT INTO stock_batches(batch_id, seller_id, variant_id, warehouse_id, bin_id, received_at, quantity) VALUES
  (1,1,1,1,1, CURRENT_TIMESTAMP - INTERVAL '70 days',12),
  (2,1,1,2,3, CURRENT_TIMESTAMP - INTERVAL '70 days',5),
  (3,1,2,1,1, CURRENT_TIMESTAMP - INTERVAL '55 days',10),
  (4,1,2,2,3, CURRENT_TIMESTAMP - INTERVAL '70 days',8),
  (5,1,7,1,1, CURRENT_TIMESTAMP - INTERVAL '70 days',6),
  (6,1,8,1,2, CURRENT_TIMESTAMP - INTERVAL '55 days',5),
  (7,1,9,1,2, CURRENT_TIMESTAMP - INTERVAL '70 days',3),
  (8,2,4,2,4, CURRENT_TIMESTAMP - INTERVAL '70 days',9),
  (9,2,5,2,4, CURRENT_TIMESTAMP - INTERVAL '70 days',14),
  (10,2,9,1,2, CURRENT_TIMESTAMP - INTERVAL '70 days',7),
  (11,2,3,2,4, CURRENT_TIMESTAMP - INTERVAL '70 days',10),
  (12,3,3,2,3, CURRENT_TIMESTAMP - INTERVAL '70 days',14),
  (13,3,3,2,3, CURRENT_TIMESTAMP - INTERVAL '8 days',10),
  (14,3,6,2,4, CURRENT_TIMESTAMP - INTERVAL '70 days',18),
  (15,3,10,2,3, CURRENT_TIMESTAMP - INTERVAL '70 days',3),
  (16,3,3,1,1, CURRENT_TIMESTAMP - INTERVAL '70 days',6);

-- Procurement. Batches 3 and 6 came from receipt 1, batch 13 from receipt 2.
INSERT INTO suppliers(supplier_id, seller_id, name, contact_email) VALUES
  (1,1,'Nova Wholesale','supply@nova.example.test'),
  (2,2,'Home Goods Supply','supply@home.example.test'),
  (3,3,'Paper Mill Co.','orders@paper.example.test');
INSERT INTO purchase_orders(purchase_order_id, supplier_id, warehouse_id, ordered_at, status) VALUES
  (1,1,1, CURRENT_TIMESTAMP - INTERVAL '62 days','received'),
  (2,3,2, CURRENT_TIMESTAMP - INTERVAL '15 days','partially_received'),
  (3,2,2, CURRENT_TIMESTAMP - INTERVAL '2 days','ordered');
INSERT INTO purchase_order_lines(purchase_order_id, line_no, variant_id, quantity, unit_cost_cents) VALUES
  (1,1,2,10,52000), (1,2,8,5,110000), (2,1,3,20,17500), (3,1,5,10,21000);
INSERT INTO goods_receipts(receipt_id, purchase_order_id, received_at) VALUES
  (1,1, CURRENT_TIMESTAMP - INTERVAL '55 days'), (2,2, CURRENT_TIMESTAMP - INTERVAL '8 days');
INSERT INTO goods_receipt_lines(receipt_id, purchase_order_id, line_no, received_qty) VALUES
  (1,1,1,10), (1,1,2,5), (2,2,1,10);

-- Orders
--   1 Deniz  delivered, two sellers, one item returned and refunded
--   2 Selin  delivered, coupon CAMPUS15, return waiting for a decision
--   3 Can    delivered, partly paid with a gift card, return rejected
--   4 Deniz  shipped, one line split across two warehouses, coupon LASTONE
--   5 Selin  placed, collected at a pickup point
--   6 Can    cancelled, so it holds no stock
--   7 Deniz  placed, billed to the home address and shipped to the office
--   8 Can    shipped, the first delivery attempt failed
INSERT INTO orders(order_id, customer_id, address_id, shipping_address_id, pickup_point_id, placed_at, status, total_cents) VALUES
  (1,1,1,1,NULL, CURRENT_TIMESTAMP - INTERVAL '40 days','delivered',379800),
  (2,5,3,3,NULL, CURRENT_TIMESTAMP - INTERVAL '25 days','delivered',199400),
  (3,6,4,4,NULL, CURRENT_TIMESTAMP - INTERVAL '15 days','delivered',179900),
  (4,1,1,1,NULL, CURRENT_TIMESTAMP - INTERVAL '3 days','shipped',449500),
  (5,5,3,NULL,2, CURRENT_TIMESTAMP - INTERVAL '1 day','placed',189700),
  (6,6,4,4,NULL, CURRENT_TIMESTAMP - INTERVAL '10 days','cancelled',259900),
  (7,1,1,2,NULL, CURRENT_TIMESTAMP - INTERVAL '3 hours','placed',116700),
  (8,6,4,4,NULL, CURRENT_TIMESTAMP - INTERVAL '5 days','shipped',129900);
INSERT INTO order_lines(order_id, line_no, listing_id, quantity, unit_price_cents) VALUES
  (1,1,1,1,249900), (1,2,4,1,129900),
  (2,1,3,4,34900), (2,2,6,2,29900),
  (3,1,8,1,179900),
  (4,1,2,5,89900),
  (5,1,5,2,44900), (5,2,9,1,99900),
  (6,1,7,1,259900),
  (7,1,10,2,39900), (7,2,11,1,36900),
  (8,1,4,1,129900);
INSERT INTO stock_reservations(order_id, line_no, seller_id, variant_id, warehouse_id, quantity) VALUES
  (1,1,1,1,1,1), (1,2,2,4,2,1),
  (2,1,3,3,2,4), (2,2,3,6,2,2),
  (3,1,1,8,1,1),
  (4,1,1,2,1,3), (4,1,1,2,2,2),
  (5,1,2,5,2,2), (5,2,2,9,1,1),
  (7,1,3,10,2,2), (7,2,2,3,2,1),
  (8,1,2,4,2,1);
INSERT INTO order_status_events(event_id, order_id, status, event_at) VALUES
  (1,1,'placed', CURRENT_TIMESTAMP - INTERVAL '40 days'),
  (2,1,'shipped', CURRENT_TIMESTAMP - INTERVAL '39 days'),
  (3,1,'delivered', CURRENT_TIMESTAMP - INTERVAL '37 days'),
  (4,2,'placed', CURRENT_TIMESTAMP - INTERVAL '25 days'),
  (5,2,'shipped', CURRENT_TIMESTAMP - INTERVAL '24 days'),
  (6,2,'delivered', CURRENT_TIMESTAMP - INTERVAL '22 days'),
  (7,3,'placed', CURRENT_TIMESTAMP - INTERVAL '15 days'),
  (8,3,'shipped', CURRENT_TIMESTAMP - INTERVAL '14 days'),
  (9,3,'delivered', CURRENT_TIMESTAMP - INTERVAL '12 days'),
  (10,4,'placed', CURRENT_TIMESTAMP - INTERVAL '3 days'),
  (11,4,'shipped', CURRENT_TIMESTAMP - INTERVAL '2 days'),
  (12,5,'placed', CURRENT_TIMESTAMP - INTERVAL '1 day'),
  (13,6,'placed', CURRENT_TIMESTAMP - INTERVAL '10 days'),
  (14,6,'cancelled', CURRENT_TIMESTAMP - INTERVAL '9 days'),
  (15,7,'placed', CURRENT_TIMESTAMP - INTERVAL '3 hours'),
  (16,8,'placed', CURRENT_TIMESTAMP - INTERVAL '5 days'),
  (17,8,'shipped', CURRENT_TIMESTAMP - INTERVAL '4 days');

-- The reason names the order line, so a cancellation can return units to their batches.
INSERT INTO stock_movements(batch_id, quantity_delta, reason, moved_at)
  SELECT batch_id, quantity,
         CASE WHEN batch_id IN (3,6) THEN 'receipt 1' WHEN batch_id = 13 THEN 'receipt 2' ELSE 'opening stock' END,
         received_at
  FROM stock_batches ORDER BY batch_id;
INSERT INTO stock_movements(batch_id, staff_id, quantity_delta, reason, moved_at) VALUES
  (1,NULL,-1,'order 1 line 1', CURRENT_TIMESTAMP - INTERVAL '40 days'),
  (8,NULL,-1,'order 1 line 2', CURRENT_TIMESTAMP - INTERVAL '40 days'),
  (12,NULL,-4,'order 2 line 1', CURRENT_TIMESTAMP - INTERVAL '25 days'),
  (14,NULL,-2,'order 2 line 2', CURRENT_TIMESTAMP - INTERVAL '25 days'),
  (6,NULL,-1,'order 3 line 1', CURRENT_TIMESTAMP - INTERVAL '15 days'),
  (9,7,-1,'damaged in warehouse', CURRENT_TIMESTAMP - INTERVAL '12 days'),
  (5,NULL,-1,'order 6 line 1', CURRENT_TIMESTAMP - INTERVAL '10 days'),
  (5,NULL,1,'order 6 line 1 cancelled', CURRENT_TIMESTAMP - INTERVAL '9 days'),
  (8,NULL,-1,'order 8 line 1', CURRENT_TIMESTAMP - INTERVAL '5 days'),
  (3,NULL,-3,'order 4 line 1', CURRENT_TIMESTAMP - INTERVAL '3 days'),
  (4,NULL,-2,'order 4 line 1', CURRENT_TIMESTAMP - INTERVAL '3 days'),
  (9,NULL,-2,'order 5 line 1', CURRENT_TIMESTAMP - INTERVAL '1 day'),
  (10,NULL,-1,'order 5 line 2', CURRENT_TIMESTAMP - INTERVAL '1 day'),
  (15,NULL,-2,'order 7 line 1', CURRENT_TIMESTAMP - INTERVAL '3 hours'),
  (11,NULL,-1,'order 7 line 2', CURRENT_TIMESTAMP - INTERVAL '3 hours');
UPDATE stock_batches b SET quantity =
  (SELECT SUM(m.quantity_delta) FROM stock_movements m WHERE m.batch_id = b.batch_id);

-- Payment
INSERT INTO coupon_redemptions(coupon_id, order_id, redeemed_at) VALUES
  (2,2, CURRENT_TIMESTAMP - INTERVAL '25 days'), (3,4, CURRENT_TIMESTAMP - INTERVAL '3 days');
INSERT INTO gift_card_uses(gift_card_id, order_id, amount_cents) VALUES (1,3,50000);
INSERT INTO payments(payment_id, order_id, payment_method_id, customer_id, status, amount_cents) VALUES
  (1,1,1,1,'paid',360810),    -- 379800 - 5% Silver
  (2,2,2,5,'paid',169490),    -- 199400 - 15% CAMPUS15
  (3,3,3,6,'paid',129900),    -- 179900 - 50000 gift card
  (4,4,1,1,'paid',384323),    -- 449500 - 5% Silver - 10% LASTONE
  (5,5,2,5,'paid',189700),
  (6,6,3,6,'voided',259900),
  (7,7,4,1,'paid',110865),    -- 116700 - 5% Silver
  (8,8,3,6,'paid',129900);
INSERT INTO payment_transactions(payment_id, order_id, kind, status, amount_cents, created_at)
  SELECT p.payment_id, p.order_id, 'capture', CASE p.status WHEN 'voided' THEN 'voided' ELSE 'approved' END,
         p.amount_cents, o.placed_at
  FROM payments p JOIN orders o USING (order_id) ORDER BY p.payment_id;
INSERT INTO invoices(invoice_id, order_id, issued_at, total_cents)
  SELECT order_id, order_id, placed_at, total_cents FROM orders ORDER BY order_id;
INSERT INTO invoice_lines(invoice_id, line_no, order_id, order_line_no, amount_cents, tax_rate_id)
  SELECT order_id, line_no, order_id, line_no, quantity * unit_price_cents, 1 FROM order_lines;

-- Shipping
INSERT INTO carriers(carrier_id, name) VALUES (1,'Demo Carrier'), (2,'Hızlı Kargo');
INSERT INTO carrier_services(carrier_id, service_code, name, max_delivery_days) VALUES
  (1,'STD','Standard',3), (1,'EXP','Express',1), (2,'STD','Economy',5);
INSERT INTO fulfillments(fulfillment_id, order_id, seller_id, warehouse_id, created_at) VALUES
  (1,1,1,1, CURRENT_TIMESTAMP - INTERVAL '39 days'),
  (2,1,2,2, CURRENT_TIMESTAMP - INTERVAL '39 days'),
  (3,2,3,2, CURRENT_TIMESTAMP - INTERVAL '24 days'),
  (4,3,1,1, CURRENT_TIMESTAMP - INTERVAL '14 days'),
  (5,4,1,1, CURRENT_TIMESTAMP - INTERVAL '2 days'),
  (6,4,1,2, CURRENT_TIMESTAMP - INTERVAL '2 days'),
  (7,8,2,2, CURRENT_TIMESTAMP - INTERVAL '4 days');
INSERT INTO fulfillment_lines(fulfillment_id, order_id, line_no, quantity) VALUES
  (1,1,1,1), (2,1,2,1), (3,2,1,4), (3,2,2,2), (4,3,1,1), (5,4,1,3), (6,4,1,2), (7,8,1,1);
INSERT INTO packages(package_id, fulfillment_id, weight_grams) VALUES
  (1,1,500), (2,2,1500), (3,3,2400), (4,4,900), (5,5,600), (6,6,400), (7,7,1500);
INSERT INTO shipments(shipment_id, package_id, carrier_id, service_code, tracking_code, status, shipped_at, delivered_at) VALUES
  (1,1,1,'STD','DEMO-0001','delivered', CURRENT_TIMESTAMP - INTERVAL '39 days', CURRENT_TIMESTAMP - INTERVAL '37 days'),
  (2,2,1,'STD','DEMO-0002','delivered', CURRENT_TIMESTAMP - INTERVAL '39 days', CURRENT_TIMESTAMP - INTERVAL '37 days'),
  (3,3,2,'STD','DEMO-0003','delivered', CURRENT_TIMESTAMP - INTERVAL '24 days', CURRENT_TIMESTAMP - INTERVAL '22 days'),
  (4,4,1,'STD','DEMO-0004','delivered', CURRENT_TIMESTAMP - INTERVAL '14 days', CURRENT_TIMESTAMP - INTERVAL '12 days'),
  (5,5,1,'EXP','DEMO-0005','shipped', CURRENT_TIMESTAMP - INTERVAL '2 days',NULL),
  (6,6,1,'STD','DEMO-0006','shipped', CURRENT_TIMESTAMP - INTERVAL '2 days',NULL),
  (7,7,1,'STD','DEMO-0007','shipped', CURRENT_TIMESTAMP - INTERVAL '4 days',NULL);
INSERT INTO tracking_events(shipment_id, status, location, event_at)
  SELECT s.shipment_id, 'shipped', w.name, s.shipped_at
  FROM shipments s JOIN packages p USING (package_id) JOIN fulfillments f USING (fulfillment_id)
  JOIN warehouses w USING (warehouse_id) ORDER BY s.shipment_id;
INSERT INTO tracking_events(shipment_id, status, location, event_at)
  SELECT shipment_id, 'delivered', 'Customer address', delivered_at
  FROM shipments WHERE status = 'delivered' ORDER BY shipment_id;
INSERT INTO delivery_attempts(attempt_id, shipment_id, courier_id, attempted_at, outcome, recipient_name, notes) VALUES
  (1,1,4, CURRENT_TIMESTAMP - INTERVAL '37 days','delivered','Deniz Yılmaz',NULL),
  (2,2,4, CURRENT_TIMESTAMP - INTERVAL '37 days','delivered','Deniz Yılmaz',NULL),
  (3,3,8, CURRENT_TIMESTAMP - INTERVAL '22 days','delivered','Selin Aydın',NULL),
  (4,4,8, CURRENT_TIMESTAMP - INTERVAL '12 days','delivered','Can Arslan',NULL),
  (5,7,8, CURRENT_TIMESTAMP - INTERVAL '1 day','failed',NULL,'Nobody at the address');

-- Returns. The refund is the returned line's share of what was paid: 129900 - 5%.
INSERT INTO return_requests(return_id, order_id, reason, status, requested_at) VALUES
  (1,1,'The lamp arrived with a cracked base','approved', CURRENT_TIMESTAMP - INTERVAL '35 days'),
  (2,2,'One notebook set too many','requested', CURRENT_TIMESTAMP - INTERVAL '2 days'),
  (3,3,'Changed my mind','rejected', CURRENT_TIMESTAMP - INTERVAL '8 days');
INSERT INTO return_lines(return_id, order_id, line_no, quantity) VALUES (1,1,2,1), (2,2,1,1), (3,3,1,1);
INSERT INTO return_inspections(return_inspection_id, return_id, staff_id, condition, inspected_at) VALUES
  (1,1,7,'Damaged, not restocked', CURRENT_TIMESTAMP - INTERVAL '31 days'),
  (2,3,7,'Used, two key caps missing', CURRENT_TIMESTAMP - INTERVAL '6 days');
INSERT INTO payment_transactions(payment_id, order_id, return_id, kind, status, amount_cents, created_at) VALUES
  (1,1,1,'refund','approved',123405, CURRENT_TIMESTAMP - INTERVAL '30 days');

-- Reviews, questions and support
INSERT INTO reviews(review_id, product_id, customer_id, stars, body, created_at) VALUES
  (1,1,1,5,'Clear sound and a long battery life.', CURRENT_TIMESTAMP - INTERVAL '33 days'),
  (2,3,5,4,'Good paper. The covers bend easily.', CURRENT_TIMESTAMP - INTERVAL '20 days'),
  (3,7,6,2,'Too loud for a shared room.', CURRENT_TIMESTAMP - INTERVAL '9 days');
INSERT INTO review_images(review_image_id, review_id, image_url) VALUES
  (1,1,'https://example.test/reviews/headphones-desk.jpg');
INSERT INTO seller_reviews(seller_review_id, seller_id, customer_id, stars, body, created_at) VALUES
  (1,1,1,5,'Fast shipping.', CURRENT_TIMESTAMP - INTERVAL '33 days'),
  (2,3,5,4,'Well packed.', CURRENT_TIMESTAMP - INTERVAL '20 days');
INSERT INTO product_questions(question_id, product_id, customer_id, body, asked_at) VALUES
  (1,2,5,'Does the hub charge the laptop?', CURRENT_TIMESTAMP - INTERVAL '18 days'),
  (2,8,6,'Does a 16-inch laptop fit?', CURRENT_TIMESTAMP - INTERVAL '1 day');
INSERT INTO product_answers(answer_id, question_id, staff_id, body, answered_at) VALUES
  (1,1,2,'Yes, up to 85 W through the USB-C port.', CURRENT_TIMESTAMP - INTERVAL '17 days');
INSERT INTO support_tickets(ticket_id, customer_id, order_id, subject, status, created_at) VALUES
  (1,1,4,'When will the second package arrive?','open', CURRENT_TIMESTAMP - INTERVAL '1 day'),
  (2,6,3,'Why was my return rejected?','closed', CURRENT_TIMESTAMP - INTERVAL '6 days');
INSERT INTO ticket_messages(message_id, ticket_id, author_account_id, body, sent_at) VALUES
  (1,1,1,'I see two tracking codes for order 4. Are both on the way?', CURRENT_TIMESTAMP - INTERVAL '1 day'),
  (2,2,6,'Why was my keyboard return rejected?', CURRENT_TIMESTAMP - INTERVAL '6 days'),
  (3,2,3,'Two key caps were missing when we inspected it.', CURRENT_TIMESTAMP - INTERVAL '5 days');

-- The rows above use fixed ids. Move every identity counter past them.
DO $$
DECLARE c record; next_id bigint;
BEGIN
  FOR c IN SELECT table_name, column_name FROM information_schema.columns
           WHERE table_schema = current_schema() AND is_identity = 'YES' LOOP
    EXECUTE format('SELECT COALESCE(MAX(%I), 0) + 1 FROM %I', c.column_name, c.table_name) INTO next_id;
    PERFORM setval(pg_get_serial_sequence(quote_ident(c.table_name), c.column_name), next_id, false);
  END LOOP;
END $$;

COMMIT;
