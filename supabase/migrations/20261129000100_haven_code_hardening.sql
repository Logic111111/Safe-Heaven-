-- Haven dashboard codes: 48 random bits from the CSPRNG (12 hex chars) instead of 32 bits from md5(uuid).
-- Guessing is also rate limited per IP in the haven function (failed attempts logged in relay_attempts).
-- shortcut: codes are stored in plain text so they can be handed out; use per-staff accounts in production.
update public.safe_havens set access_code = upper(encode(extensions.gen_random_bytes(6), 'hex'));
alter table public.safe_havens alter column access_code set default upper(encode(extensions.gen_random_bytes(6), 'hex'));
