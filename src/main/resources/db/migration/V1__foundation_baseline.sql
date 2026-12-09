-- Foundation baseline (Issue #1). Intentionally creates no business tables.
--
-- Naming rule for module migrations (avoids version clashes between members):
--   V{yyyyMMddHHmm}__{module}_{short_description}.sql
--   e.g. V202612151030__catalog_create_categories.sql
--
-- Each module creates and changes only its own tables. Never edit a migration
-- that has been merged into dev; add a new one instead.
SELECT 1;
