-- Module 8: owner-configurable Sunday and public-holiday deliveries.
-- Additive only. Both default to false, so existing behaviour (no Sunday or holiday deliveries) is unchanged
-- until the owner turns them on. Saved orders keep their confirmed dates; settings affect new checks only.
alter table delivery_settings
    add column sunday_deliveries         boolean not null default false,
    add column public_holiday_deliveries boolean not null default false;
