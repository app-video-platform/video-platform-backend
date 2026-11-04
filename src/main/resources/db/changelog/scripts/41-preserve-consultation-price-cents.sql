--liquibase formatted sql
--changeset video-platform:41-preserve-consultation-price-cents
-- Preserve the full BIGINT range while adding two fractional EUR digits.
-- Previously rounded cents cannot be reconstructed from the stored integer.
ALTER TABLE consultation_products ALTER COLUMN price TYPE NUMERIC(21, 2);
