-- Final integration review (2026-12-10): indexes for foreign keys that are used in lookups, filters or
-- parent-row checks but had no supporting index. Additive only; no table or data changes.
-- Actor columns (recorded_by, uploaded_by, ...) and optional file links stay unindexed on purpose: they are
-- never filtered on and their parent rows are never deleted.
create index if not exists ix_cart_items_variant on cart_items (variant_id);
create index if not exists ix_product_images_variant on product_images (variant_id);
create index if not exists ix_deliveries_courier on deliveries (courier_id);
create index if not exists ix_outsourced_jobs_provider on outsourced_jobs (provider_id);
create index if not exists ix_quotations_customer on quotations (customer_id);
create index if not exists ix_quotation_decisions_customer on quotation_decisions (customer_id);
create index if not exists ix_tracking_tokens_order on tracking_tokens (order_id);
create index if not exists ix_stock_receipt_items_purchase_item on stock_receipt_items (purchase_item_id);
