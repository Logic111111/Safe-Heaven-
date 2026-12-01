-- Live help: who answered an alert, haven dashboard access, nearest havens, trail reads, relay rate limit.

-- A contact pressing "I'm on my way" on the tracking page, or a safe haven accepting the alert.
create table public.alert_responses (
  id         bigserial primary key,
  alert_id   uuid not null references public.alerts (id) on delete cascade,
  kind       text not null check (kind in ('contact', 'haven')),
  name       text not null check (length(name) between 1 and 80),
  haven_id   uuid references public.safe_havens (id) on delete set null,
  created_at timestamptz not null default now()
);
create index on public.alert_responses (alert_id, created_at);
alter table public.alert_responses enable row level security;
create policy responses_owner_select on public.alert_responses for select
  using (exists (select 1 from public.alerts a where a.id = alert_id and a.user_id = (select auth.uid())));

-- Haven dashboard sign-in (prototype). shortcut: one shared code per haven; use staff accounts in production.
alter table public.safe_havens add column access_code text unique;
update public.safe_havens set access_code = upper(substr(md5(gen_random_uuid()::text), 1, 8)) where access_code is null;
alter table public.safe_havens alter column access_code set default upper(substr(md5(gen_random_uuid()::text), 1, 8));

-- Seed havens read as real places on stage, not "Demo ...".
update public.safe_havens set name = 'Police post, Galle Face' where name = 'Demo Police Post – Galle Face';
update public.safe_havens set name = 'Pharmacy, Galle Road' where name = 'Demo Pharmacy – Galle Road';
update public.safe_havens set name = 'Hospital, Colombo South' where name = 'Demo Hospital – Colombo South';
update public.safe_havens set name = 'Corner shop (Mondays)' where name = 'Demo Corner Shop (Mon only)';

-- Closest verified havens within 5 km, open or not (the phone shows which are open).
create or replace function public.nearest_havens(lat double precision, lon double precision, n int default 3)
returns table (haven_id uuid, name text, type text, haven_lat double precision, haven_lon double precision, distance_m double precision, open boolean)
language sql stable security definer set search_path = public, extensions as $$
  select h.id, h.name, h.type, st_y(h.location::geometry), st_x(h.location::geometry),
         st_distance(h.location, st_setsrid(st_makepoint(lon, lat), 4326)::geography),
         public.haven_is_open(h.opening_hours, now())
  from public.safe_havens h
  where h.verified and st_dwithin(h.location, st_setsrid(st_makepoint(lon, lat), 4326)::geography, 5000)
  order by h.location <-> st_setsrid(st_makepoint(lon, lat), 4326)::geography
  limit greatest(1, least(n, 10))
$$;

-- Newest-first GPS trail of one alert as plain numbers (geography columns are opaque over REST).
create or replace function public.alert_trail(a uuid, n int default 300)
returns table (t timestamptz, lat double precision, lon double precision, accuracy_m real)
language sql stable security definer set search_path = public, extensions as $$
  select p.recorded_at, st_y(p.location::geometry), st_x(p.location::geometry), p.accuracy_m
  from public.location_points p where p.alert_id = a
  order by p.recorded_at desc limit greatest(1, least(n, 1000))
$$;

create or replace function public.haven_by_code(code text)
returns table (haven_id uuid, name text, type text, lat double precision, lon double precision)
language sql stable security definer set search_path = public, extensions as $$
  select h.id, h.name, h.type, st_y(h.location::geometry), st_x(h.location::geometry)
  from public.safe_havens h where h.access_code = code
$$;

-- Alerts this haven was paged for, still open, from the last 12 hours.
create or replace function public.haven_active_alerts(h uuid)
returns table (alert_id uuid, started_at timestamptz, alert_status text, distance_m real, haven_status text, user_name text, plate text)
language sql stable security definer set search_path = public as $$
  select a.id, a.started_at, a.status, ha.distance_m, ha.status, u.name, coalesce(t.plate, a.plate_hint)
  from public.haven_alerts ha
  join public.alerts a on a.id = ha.alert_id
  join public.users u on u.id = a.user_id
  left join public.trips t on t.id = a.trip_id
  where ha.haven_id = h and a.status in ('silent', 'active') and a.started_at > now() - interval '12 hours'
  order by a.started_at desc
  limit 10
$$;

revoke execute on function public.nearest_havens(double precision, double precision, int) from public, anon, authenticated;
revoke execute on function public.alert_trail(uuid, int) from public, anon, authenticated;
revoke execute on function public.haven_by_code(text) from public, anon, authenticated;
revoke execute on function public.haven_active_alerts(uuid) from public, anon, authenticated;
grant execute on function public.nearest_havens(double precision, double precision, int) to service_role;
grant execute on function public.alert_trail(uuid, int) to service_role;
grant execute on function public.haven_by_code(text) to service_role;
grant execute on function public.haven_active_alerts(uuid) to service_role;

-- mesh-relay is unauthenticated by design: count every request per relaying device.
create table public.relay_attempts (
  device text not null,
  at     timestamptz not null default now()
);
create index on public.relay_attempts (device, at);
alter table public.relay_attempts enable row level security;
create policy relay_attempts_no_client_access on public.relay_attempts for all to anon, authenticated using (false) with check (false);
