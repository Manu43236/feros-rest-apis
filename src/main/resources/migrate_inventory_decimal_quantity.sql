-- Widen inventory quantity columns from INT to DECIMAL(12,3) so stock can be
-- held in fractional units (e.g. 0.5 ton, 2.250 L). Hibernate ddl-auto=update
-- does NOT alter existing column types, so run this once per environment
-- (staging first, then prod). Safe & non-destructive: INT values widen cleanly.

ALTER TABLE spare_parts_inventory
    MODIFY COLUMN quantity DECIMAL(12,3) NOT NULL DEFAULT 0;

ALTER TABLE spare_parts_transactions
    MODIFY COLUMN quantity DECIMAL(12,3) NOT NULL;

ALTER TABLE service_parts
    MODIFY COLUMN quantity_requested DECIMAL(12,3) NOT NULL,
    MODIFY COLUMN quantity_approved  DECIMAL(12,3) NULL;

ALTER TABLE equipment_service_parts
    MODIFY COLUMN quantity_requested DECIMAL(12,3) NOT NULL,
    MODIFY COLUMN quantity_approved  DECIMAL(12,3) NULL;

ALTER TABLE consumable_issue_requests
    MODIFY COLUMN quantity_issued DECIMAL(12,3) NULL;
