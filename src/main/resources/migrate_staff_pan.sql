-- Add PAN number to staff profiles
-- Run on staging then prod (Hibernate ddl-auto=update also creates this on deploy)
-- Nullable: existing staff have no PAN captured; report shows '-' until filled.

ALTER TABLE staff_profiles
    ADD COLUMN pan_number VARCHAR(255);
