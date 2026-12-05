-- DỮ LIỆU DEMO cho profile dev. Mô tả tự viết ngắn để test, KHÔNG phải nội dung bán hàng thật.
-- Thay bằng nội dung bạn tự viết + ảnh tự chụp trước khi go-live.
INSERT INTO brands(name, slug, country) VALUES
 ('Dior', 'dior', 'Pháp'), ('Chanel', 'chanel', 'Pháp'), ('Le Labo', 'le-labo', 'Mỹ'), ('Jo Malone London', 'jo-malone-london', 'Anh'),
 ('Yves Saint Laurent', 'yves-saint-laurent', 'Pháp'), ('Giorgio Armani', 'giorgio-armani', 'Ý'), ('Versace', 'versace', 'Ý'), ('Maison Margiela', 'maison-margiela', 'Pháp')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO categories(name, slug) VALUES ('Nước hoa nam', 'nuoc-hoa-nam'), ('Nước hoa nữ', 'nuoc-hoa-nu'), ('Unisex', 'unisex')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO fragrance_notes(name, slug) VALUES
 ('Cam bergamot', 'cam-bergamot'), ('Tiêu', 'tieu'), ('Hổ phách', 'ho-phach'), ('Oải hương', 'oai-huong'),
 ('Hoa hồng', 'hoa-hong'), ('Hoa nhài', 'hoa-nhai'), ('Xạ hương', 'xa-huong'), ('Gỗ đàn hương', 'go-dan-huong'),
 ('Vani', 'vani'), ('Quả lê', 'qua-le'), ('Hoắc hương', 'hoac-huong'), ('Gỗ tuyết tùng', 'go-tuyet-tung')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO products(brand_id, category_id, name, slug, concentration, gender, launch_year, description, status, seo_title, seo_description)
SELECT b.id, c.id, x.name, x.slug, x.conc, x.gender, x.yr, x.descr, 'PUBLISHED', x.seo_title, x.seo_desc
FROM (VALUES
 ('dior', 'nuoc-hoa-nam', 'Sauvage', 'dior-sauvage-edp', 'EDP', 'MALE', 2018,
  'Mở đầu tươi mát với cam bergamot và tiêu, lớp nền hổ phách ấm. Hợp đi làm và dạo phố, lưu hương khá tốt trong thời tiết nóng.',
  'Dior Sauvage EDP chính hãng – chiết 10ml & full', 'Dior Sauvage EDP: tươi, cay nhẹ, nền hổ phách. Có bản chiết 10ml để thử trước khi mua chai full.'),
 ('chanel', 'nuoc-hoa-nu', 'Coco Mademoiselle', 'chanel-coco-mademoiselle-edp', 'EDP', 'FEMALE', 2001,
  'Hoa hồng và hoa nhài trên nền hoắc hương, vừa thanh lịch vừa nữ tính. Phù hợp văn phòng và buổi tối.',
  'Chanel Coco Mademoiselle EDP – chiết & full', 'Coco Mademoiselle EDP: hồng, nhài, hoắc hương. Nữ tính, thanh lịch.'),
 ('le-labo', 'unisex', 'Santal 33', 'le-labo-santal-33-edp', 'EDP', 'UNISEX', 2011,
  'Gỗ đàn hương khô, hơi da thuộc, rất dễ nhận ra. Unisex, hợp thời tiết mát.',
  'Le Labo Santal 33 EDP – chiết 10ml', 'Santal 33: gỗ đàn hương, tuyết tùng, unisex.'),
 ('jo-malone-london', 'unisex', 'English Pear & Freesia', 'jo-malone-english-pear-freesia-edc', 'EDC', 'UNISEX', 2010,
  'Quả lê chín mọng và hoa lan Nam Phi, nhẹ nhàng, dễ dùng hằng ngày. Độ lưu hương vừa phải.',
  'Jo Malone English Pear & Freesia Cologne', 'English Pear & Freesia: lê, hoa, xạ hương nhẹ.')
) AS x(brand_slug, cat_slug, name, slug, conc, gender, yr, descr, seo_title, seo_desc)
JOIN brands b ON b.slug = x.brand_slug JOIN categories c ON c.slug = x.cat_slug
ON CONFLICT (slug) DO NOTHING;

INSERT INTO product_variants(product_id, sku, volume_ml, type, price, compare_at_price, cost_price, stock_qty, low_stock_threshold)
SELECT p.id, v.sku, v.ml, v.type, v.price, v.cmp, v.cost, v.stock, v.th
FROM (VALUES
 ('dior-sauvage-edp', 'DIOR-SAUVAGE-EDP-10', 10, 'DECANT', 390000, NULL::bigint, 250000, 20, 5),
 ('dior-sauvage-edp', 'DIOR-SAUVAGE-EDP-100', 100, 'FULL', 3450000, 3800000, 2700000, 5, 2),
 ('chanel-coco-mademoiselle-edp', 'CHANEL-COCO-MLLE-EDP-10', 10, 'DECANT', 420000, NULL, 270000, 15, 5),
 ('chanel-coco-mademoiselle-edp', 'CHANEL-COCO-MLLE-EDP-100', 100, 'FULL', 4200000, NULL, 3300000, 3, 1),
 ('le-labo-santal-33-edp', 'LELABO-SANTAL33-EDP-10', 10, 'DECANT', 650000, NULL, 420000, 10, 3),
 ('jo-malone-english-pear-freesia-edc', 'JOMALONE-PEAR-EDC-30', 30, 'FULL', 1850000, NULL, 1400000, 4, 1),
 ('jo-malone-english-pear-freesia-edc', 'JOMALONE-PEAR-EDC-100', 100, 'FULL', 3600000, NULL, 2800000, 0, 1)
) AS v(pslug, sku, ml, type, price, cmp, cost, stock, th)
JOIN products p ON p.slug = v.pslug
ON CONFLICT (sku) DO NOTHING;

INSERT INTO product_notes(product_id, note_id, layer)
SELECT p.id, n.id, x.layer
FROM (VALUES
 ('dior-sauvage-edp', 'cam-bergamot', 'TOP'), ('dior-sauvage-edp', 'tieu', 'TOP'), ('dior-sauvage-edp', 'oai-huong', 'MIDDLE'), ('dior-sauvage-edp', 'ho-phach', 'BASE'),
 ('chanel-coco-mademoiselle-edp', 'cam-bergamot', 'TOP'), ('chanel-coco-mademoiselle-edp', 'hoa-hong', 'MIDDLE'), ('chanel-coco-mademoiselle-edp', 'hoa-nhai', 'MIDDLE'), ('chanel-coco-mademoiselle-edp', 'hoac-huong', 'BASE'),
 ('le-labo-santal-33-edp', 'go-dan-huong', 'MIDDLE'), ('le-labo-santal-33-edp', 'go-tuyet-tung', 'BASE'),
 ('jo-malone-english-pear-freesia-edc', 'qua-le', 'TOP'), ('jo-malone-english-pear-freesia-edc', 'xa-huong', 'BASE')
) AS x(pslug, nslug, layer)
JOIN products p ON p.slug = x.pslug JOIN fragrance_notes n ON n.slug = x.nslug
ON CONFLICT DO NOTHING;

-- ===== Demo khuyến mãi / banner =====
INSERT INTO coupons(code, description, type, value, min_subtotal, max_discount, usage_limit, once_per_customer)
VALUES ('CHAO10', 'Giảm 10% tối đa 100k cho đơn từ 500k', 'PERCENT', 10, 500000, 100000, 1000, TRUE),
       ('GIAM50K', 'Giảm 50k cho đơn từ 1 triệu', 'FIXED', 50000, 1000000, NULL, NULL, FALSE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO banners(title, subtitle, link_url, bg_color, sort_order)
SELECT * FROM (VALUES
 ('Thử trước – mua sau', 'Bản chiết 10ml cho mọi mùi hương, giá từ 390k', '/tim-kiem?type=DECANT', '#4a1d3f', 1),
 ('Nhập mã CHAO10', 'Giảm 10% cho đơn đầu tiên từ 500k', '/tim-kiem', '#7a2e3b', 2),
 ('Hương gỗ cho mùa lạnh', 'Santal 33 và các mùi gỗ ấm', '/tim-kiem?note=go-dan-huong', '#3b3226', 3)
) AS b(title, subtitle, link_url, bg_color, sort_order)
WHERE NOT EXISTS (SELECT 1 FROM banners);

-- Flash sale demo luôn đang chạy (dời thời gian mỗi lần Flyway chạy lại file này)
INSERT INTO flash_sales(name, starts_at, ends_at)
SELECT 'Flash sale cuối tuần', now() - interval '1 hour', now() + interval '3 days'
WHERE NOT EXISTS (SELECT 1 FROM flash_sales);

INSERT INTO flash_sale_items(flash_sale_id, variant_id, sale_price, quota)
SELECT fs.id, v.id, x.price, x.quota
FROM (VALUES ('DIOR-SAUVAGE-EDP-10', 329000, 10), ('CHANEL-COCO-MLLE-EDP-10', 359000, 10)) AS x(sku, price, quota)
JOIN product_variants v ON v.sku = x.sku
CROSS JOIN (SELECT id FROM flash_sales ORDER BY id LIMIT 1) fs
ON CONFLICT DO NOTHING;


-- ===== Thêm sản phẩm demo để trang chủ đủ dày =====
INSERT INTO products(brand_id, category_id, name, slug, concentration, gender, launch_year, description, status)
SELECT b.id, c.id, x.name, x.slug, x.conc, x.gender, x.yr, x.descr, 'PUBLISHED'
FROM (VALUES
 ('yves-saint-laurent', 'nuoc-hoa-nu', 'Libre', 'ysl-libre-edp', 'EDP', 'FEMALE', 2019, 'Oải hương và hoa cam trên nền vani, ấm và tự tin. Hợp buổi tối và mùa lạnh.'),
 ('yves-saint-laurent', 'nuoc-hoa-nam', 'Y', 'ysl-y-edp', 'EDP', 'MALE', 2018, 'Táo xanh, gừng và gỗ tuyết tùng: sạch sẽ, trẻ trung, dễ dùng đi làm.'),
 ('giorgio-armani', 'nuoc-hoa-nam', 'Acqua di Giò', 'armani-acqua-di-gio-edt', 'EDT', 'MALE', 1996, 'Hương biển và cam chanh mát lạnh, rất hợp mùa hè nóng ẩm.'),
 ('giorgio-armani', 'nuoc-hoa-nu', 'Sì', 'armani-si-edp', 'EDP', 'FEMALE', 2013, 'Lý đen ngọt, hoa hồng và vani, nữ tính và sang trọng.'),
 ('versace', 'nuoc-hoa-nam', 'Eros', 'versace-eros-edt', 'EDT', 'MALE', 2012, 'Bạc hà, táo xanh và vani: ngọt mát, nổi bật, hợp đi chơi tối.'),
 ('versace', 'nuoc-hoa-nu', 'Bright Crystal', 'versace-bright-crystal-edt', 'EDT', 'FEMALE', 2006, 'Lựu, mẫu đơn và xạ hương: nhẹ, trong trẻo, dùng hằng ngày.'),
 ('maison-margiela', 'unisex', 'Replica Jazz Club', 'margiela-jazz-club-edt', 'EDT', 'UNISEX', 2013, 'Rượu rum, thuốc lá và vani: ấm, ngọt khói, hợp trời lạnh.'),
 ('maison-margiela', 'unisex', 'Replica Lazy Sunday Morning', 'margiela-lazy-sunday-morning-edt', 'EDT', 'UNISEX', 2013, 'Xạ hương sạch như ga giường mới giặt, rất dễ chịu.')
) AS x(brand_slug, cat_slug, name, slug, conc, gender, yr, descr)
JOIN brands b ON b.slug = x.brand_slug JOIN categories c ON c.slug = x.cat_slug
ON CONFLICT (slug) DO NOTHING;

INSERT INTO product_variants(product_id, sku, volume_ml, type, price, compare_at_price, cost_price, stock_qty, low_stock_threshold)
SELECT p.id, v.sku, v.ml, v.type, v.price, v.cmp, v.cost, v.stock, v.th
FROM (VALUES
 ('ysl-libre-edp', 'YSL-LIBRE-EDP-10', 10, 'DECANT', 450000, NULL::bigint, 290000, 12, 3),
 ('ysl-libre-edp', 'YSL-LIBRE-EDP-90', 90, 'FULL', 3650000, 3990000, 2900000, 4, 1),
 ('ysl-y-edp', 'YSL-Y-EDP-10', 10, 'DECANT', 380000, NULL, 240000, 15, 3),
 ('ysl-y-edp', 'YSL-Y-EDP-100', 100, 'FULL', 2950000, NULL, 2300000, 6, 2),
 ('armani-acqua-di-gio-edt', 'ARMANI-ADG-EDT-10', 10, 'DECANT', 320000, NULL, 200000, 25, 5),
 ('armani-acqua-di-gio-edt', 'ARMANI-ADG-EDT-100', 100, 'FULL', 2450000, 2800000, 1900000, 8, 2),
 ('armani-si-edp', 'ARMANI-SI-EDP-10', 10, 'DECANT', 390000, NULL, 250000, 10, 3),
 ('armani-si-edp', 'ARMANI-SI-EDP-100', 100, 'FULL', 3300000, NULL, 2600000, 3, 1),
 ('versace-eros-edt', 'VERSACE-EROS-EDT-10', 10, 'DECANT', 290000, NULL, 180000, 30, 5),
 ('versace-eros-edt', 'VERSACE-EROS-EDT-100', 100, 'FULL', 1950000, 2300000, 1500000, 10, 2),
 ('versace-bright-crystal-edt', 'VERSACE-BC-EDT-90', 90, 'FULL', 1850000, NULL, 1400000, 7, 2),
 ('margiela-jazz-club-edt', 'MARGIELA-JAZZ-EDT-10', 10, 'DECANT', 420000, NULL, 270000, 14, 3),
 ('margiela-jazz-club-edt', 'MARGIELA-JAZZ-EDT-100', 100, 'FULL', 3400000, NULL, 2700000, 2, 1),
 ('margiela-lazy-sunday-morning-edt', 'MARGIELA-LSM-EDT-10', 10, 'DECANT', 420000, NULL, 270000, 0, 3)
) AS v(pslug, sku, ml, type, price, cmp, cost, stock, th)
JOIN products p ON p.slug = v.pslug
ON CONFLICT (sku) DO NOTHING;

INSERT INTO fragrance_notes(name, slug) VALUES ('Bạc hà', 'bac-ha'), ('Táo xanh', 'tao-xanh'), ('Hương biển', 'huong-bien'), ('Thuốc lá', 'thuoc-la')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO product_notes(product_id, note_id, layer)
SELECT p.id, n.id, x.layer
FROM (VALUES
 ('ysl-libre-edp', 'oai-huong', 'TOP'), ('ysl-libre-edp', 'vani', 'BASE'),
 ('ysl-y-edp', 'tao-xanh', 'TOP'), ('ysl-y-edp', 'go-tuyet-tung', 'BASE'),
 ('armani-acqua-di-gio-edt', 'cam-bergamot', 'TOP'), ('armani-acqua-di-gio-edt', 'huong-bien', 'MIDDLE'), ('armani-acqua-di-gio-edt', 'hoac-huong', 'BASE'),
 ('armani-si-edp', 'hoa-hong', 'MIDDLE'), ('armani-si-edp', 'vani', 'BASE'),
 ('versace-eros-edt', 'bac-ha', 'TOP'), ('versace-eros-edt', 'tao-xanh', 'TOP'), ('versace-eros-edt', 'vani', 'BASE'),
 ('versace-bright-crystal-edt', 'xa-huong', 'BASE'),
 ('margiela-jazz-club-edt', 'thuoc-la', 'MIDDLE'), ('margiela-jazz-club-edt', 'vani', 'BASE'),
 ('margiela-lazy-sunday-morning-edt', 'xa-huong', 'BASE')
) AS x(pslug, nslug, layer)
JOIN products p ON p.slug = x.pslug JOIN fragrance_notes n ON n.slug = x.nslug
ON CONFLICT DO NOTHING;

INSERT INTO flash_sale_items(flash_sale_id, variant_id, sale_price, quota)
SELECT fs.id, v.id, x.price, x.quota
FROM (VALUES ('VERSACE-EROS-EDT-100', 1690000, 5), ('ARMANI-ADG-EDT-10', 269000, 15), ('YSL-Y-EDP-10', 319000, 10)) AS x(sku, price, quota)
JOIN product_variants v ON v.sku = x.sku
CROSS JOIN (SELECT id FROM flash_sales ORDER BY id LIMIT 1) fs
ON CONFLICT DO NOTHING;

-- ===== Ảnh minh họa (ảnh có giấy phép mở, xem frontend/public/images/CREDITS.md) =====
-- Đây KHÔNG phải ảnh chai thật của từng SKU. Thay bằng ảnh tự chụp trước khi go-live.
INSERT INTO product_images(product_id, url, alt_text, sort_order, width, height)
SELECT p.id, '/images/products/' || p.slug || '-' || n || '.jpg',
       'Ảnh minh họa – ' || b.name || ' ' || p.name, n - 1, 800, 800
FROM products p JOIN brands b ON b.id = p.brand_id
CROSS JOIN generate_series(1, 2) AS n
WHERE p.slug IN ('armani-acqua-di-gio-edt','armani-si-edp','chanel-coco-mademoiselle-edp','dior-sauvage-edp',
                 'jo-malone-english-pear-freesia-edc','le-labo-santal-33-edp','margiela-jazz-club-edt',
                 'margiela-lazy-sunday-morning-edt','versace-bright-crystal-edt','versace-eros-edt','ysl-libre-edp','ysl-y-edp')
  AND NOT EXISTS (SELECT 1 FROM product_images pi WHERE pi.product_id = p.id);

UPDATE banners SET image_url = '/images/banners/banner-' || sort_order || '.jpg'
WHERE image_url IS NULL AND sort_order BETWEEN 1 AND 3;
