-- Firebase Cloud Messaging token of each volunteer's phone: the server pushes "SOS nearby" the moment an SOS within
-- 1 km gets a position, instead of waiting for the phone's next check (up to 3 minutes with the screen off).
-- Server-only like the rest of the table (service role); cleared when she leaves the community or the token dies.
alter table public.volunteers add column if not exists push_token text;
