-- Volunteer community: members who chose at sign-up to be alerted when someone near them raises an SOS.

-- One row per volunteer: a rough position (rounded to ~100 m by the function) used only for matching and counting.
create table public.volunteers (
  user_id  uuid primary key references public.users (id) on delete cascade,
  location geography(Point, 4326) not null,
  seen_at  timestamptz not null default now()
);
create index on public.volunteers using gist (location);
create index on public.volunteers (seen_at);
alter table public.volunteers enable row level security;
create policy volunteers_no_client_access on public.volunteers for all to anon, authenticated using (false) with check (false);

-- A volunteer pressing "I'm on my way" shows on her SOS screen next to contacts and havens.
alter table public.alert_responses drop constraint alert_responses_kind_check;
alter table public.alert_responses add constraint alert_responses_kind_check check (kind in ('contact', 'haven', 'volunteer'));
alter table public.alert_responses add column responder uuid references public.users (id) on delete cascade;
create unique index on public.alert_responses (alert_id, responder) where responder is not null;

-- Open SOS alerts from the last 2 hours whose latest position is within radius_m of (lat, lon), never the caller's own.
create or replace function public.sos_near(lat double precision, lon double precision, me uuid, radius_m int default 1000)
returns table (alert_id uuid, started_at timestamptz, alert_lat double precision, alert_lon double precision, distance_m double precision)
language sql stable security definer set search_path = public, extensions as $$
  with here as (select st_setsrid(st_makepoint(lon, lat), 4326)::geography as g),
  live as (
    select a.id, a.started_at,
           coalesce((select p.location from public.location_points p where p.alert_id = a.id order by p.recorded_at desc limit 1), a.location) as loc
    from public.alerts a
    where a.status in ('silent', 'active') and a.started_at > now() - interval '2 hours' and a.user_id <> me
  )
  select l.id, l.started_at, st_y(l.loc::geometry), st_x(l.loc::geometry), st_distance(l.loc, here.g)
  from live l, here
  where l.loc is not null and st_dwithin(l.loc, here.g, least(greatest(radius_m, 1), 5000))
  order by 5
  limit 5
$$;
revoke execute on function public.sos_near(double precision, double precision, uuid, int) from public, anon, authenticated;
grant execute on function public.sos_near(double precision, double precision, uuid, int) to service_role;
