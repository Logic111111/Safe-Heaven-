-- The rough position as plain numbers too, so the volunteer function can refuse impossible jumps between pings
-- (someone scanning the map for SOS alerts rather than a volunteer moving around).
alter table public.volunteers add column lat double precision, add column lon double precision;
-- Leaving marks the row instead of deleting it, so leaving and rejoining cannot reset the ping limits.
alter table public.volunteers add column left_at timestamptz;
