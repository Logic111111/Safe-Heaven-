-- An SOS is live for nearby volunteers while it keeps sending positions, not only for 2 hours after it started.
-- Before, an SOS still running after 2 h (an abduction, or one resumed after a restart) vanished from every
-- volunteer while she was still broadcasting. One that went quiet for 2 h still drops out, as before.
create or replace function public.sos_near(lat double precision, lon double precision, me uuid, radius_m int default 1000)
returns table (alert_id uuid, started_at timestamptz, alert_lat double precision, alert_lon double precision, distance_m double precision)
language sql stable security definer set search_path = public, extensions as $$
  with here as (select st_setsrid(st_makepoint(lon, lat), 4326)::geography as g),
  live as (
    select a.id, a.started_at,
           coalesce((select p.location from public.location_points p where p.alert_id = a.id order by p.recorded_at desc limit 1), a.location) as loc
    from public.alerts a
    where a.status in ('silent', 'active') and a.user_id <> me
      and (a.started_at > now() - interval '2 hours'
           or exists (select 1 from public.location_points p where p.alert_id = a.id and p.recorded_at > now() - interval '2 hours'))
  )
  select l.id, l.started_at, st_y(l.loc::geometry), st_x(l.loc::geometry), st_distance(l.loc, here.g)
  from live l, here
  where l.loc is not null and st_dwithin(l.loc, here.g, least(greatest(radius_m, 1), 5000))
  order by 5
  limit 5
$$;

revoke execute on function public.sos_near(double precision, double precision, uuid, int) from public, anon, authenticated;
grant execute on function public.sos_near(double precision, double precision, uuid, int) to service_role;
