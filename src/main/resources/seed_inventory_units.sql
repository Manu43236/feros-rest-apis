-- Inventory / Material Units of Measure Seed
-- Expands the shared global `units` master (also used by Orders UOM) with
-- count, length, volume and weight units for the inventory invoice entry dropdown.
-- Safe to re-run (INSERT IGNORE; `name` is UNIQUE).

INSERT IGNORE INTO units (name, is_active, created_at, updated_at) VALUES
-- Count
('Pieces',       1, NOW(), NOW()),
('Numbers',      1, NOW(), NOW()),
('Pairs',        1, NOW(), NOW()),
('Sets',         1, NOW(), NOW()),
('Dozen',        1, NOW(), NOW()),
('Box',          1, NOW(), NOW()),
('Packet',       1, NOW(), NOW()),
('Bundle',       1, NOW(), NOW()),
('Roll',         1, NOW(), NOW()),
('Sheet',        1, NOW(), NOW()),
('Bag',          1, NOW(), NOW()),
('Can',          1, NOW(), NOW()),
('Bottle',       1, NOW(), NOW()),
('Drum',         1, NOW(), NOW()),
-- Length
('Metre',        1, NOW(), NOW()),
('Centimetre',   1, NOW(), NOW()),
('Foot',         1, NOW(), NOW()),
('Inch',         1, NOW(), NOW()),
-- Area / Volume
('Square Metre', 1, NOW(), NOW()),
('Cubic Metre',  1, NOW(), NOW()),
('Brass',        1, NOW(), NOW()),
-- Liquid volume
('Litre',        1, NOW(), NOW()),
('Millilitre',   1, NOW(), NOW()),
-- Weight
('Gram',         1, NOW(), NOW()),
('Kilogram',     1, NOW(), NOW()),
('Quintal',      1, NOW(), NOW()),
('Metric Ton',   1, NOW(), NOW());
pa