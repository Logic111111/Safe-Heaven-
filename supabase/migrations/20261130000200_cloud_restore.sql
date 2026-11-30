-- Cloud restore: evidence comes back to the phone, and a recovery code (only its SHA-256 is stored)
-- lets a new phone download the evidence and circle of the account that created it.
alter table public.users add column recovery_hash text unique;

-- Every evidence item of one account, coordinates as plain numbers, in chain order (newest case first).
create or replace function public.evidence_of(u uuid)
returns table (alert_id uuid, status text, trip_id uuid, seq int, kind text, storage_path text, sha256 text, prev_hash text,
               client_ts timestamptz, server_received_at timestamptz, device_id text, lat double precision, lon double precision)
language sql stable security definer set search_path = public, extensions as $$
  select c.alert_id, a.status, a.trip_id, c.seq, c.kind, c.storage_path, c.sha256, c.prev_hash, c.client_ts,
         c.server_received_at, c.device_id, coalesce(st_y(c.location::geometry), 0), coalesce(st_x(c.location::geometry), 0)
  from public.evidence_chunks c
  join public.alerts a on a.id = c.alert_id
  where a.user_id = u
  order by a.started_at desc, c.alert_id, c.seq
  limit 2000
$$;
revoke execute on function public.evidence_of(uuid) from public, anon, authenticated;
grant execute on function public.evidence_of(uuid) to service_role;
