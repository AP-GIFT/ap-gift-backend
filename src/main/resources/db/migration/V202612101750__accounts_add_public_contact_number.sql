-- Approved public contact details for the storefront. Preserve any number the owner
-- has already configured in a deployed environment.
update business_settings
set contact_phone = coalesce(contact_phone, '+94760399105'),
    whatsapp_number = coalesce(whatsapp_number, '+94760399105'),
    updated_at = now(),
    updated_by = 'system'
where id = 1;
