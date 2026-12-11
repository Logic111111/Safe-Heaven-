# Safe Heaven database: check queries

Paste any query into the Supabase **SQL Editor**:
https://supabase.com/dashboard/project/ytivpinepzggxheabuun/sql/new

- Replace `ALERT-ID` with an alert's `id` (copy it from the first query) and `CODE` with a haven's dashboard code.
- The SQL Editor runs as the database owner, so every function works there, including the ones the app cannot call.
- Location columns are PostGIS `geography`. `st_y(location::geometry)` is the latitude, `st_x(location::geometry)` the longitude.
- Every query below was run against the live database on 2026-12-10.

> **Never run `supabase db push` or `supabase db reset` on this project.** The live migration history uses different
> version numbers from the files in `supabase/migrations/`, and two migrations (`vault_cases`, `cloud_restore`) were
> applied without being recorded. A push would try to recreate everything and fail on `create table users`.
> To change the schema: run the SQL in the SQL Editor, then save the same SQL as a new file in `supabase/migrations/`.
>
> `20261129000100_haven_code_hardening.sql` is **not applied**: haven codes are still 8 characters. Applying it gives
> every haven a new 12-character code and signs out every open dashboard.

---

## Alerts

### Open alerts right now (what havens and volunteers can see)
```sql
select a.id, a.status, a.source, a.started_at, u.name,
       st_y(a.location::geometry) as lat, st_x(a.location::geometry) as lon,
       (select count(*) from haven_alerts ha where ha.alert_id = a.id) as havens_paged,
       (select max(recorded_at) from location_points p where p.alert_id = a.id) as last_position
from alerts a join users u on u.id = a.user_id
where a.status in ('silent','active')
order by a.started_at desc;
```
`status`: `silent`/`active` = open, `resolved` = she pressed "I'm safe", `vault` = evidence case (never pages anyone).
`source`: `direct` = from her phone, `mesh` = Bluetooth relay or her phone after reconnecting, `sms` = SMS gateway.

### Latest alerts of every kind
```sql
select a.id, a.status, a.source, a.started_at, u.name, a.trip_id is not null as on_trip,
       (select count(*) from location_points p where p.alert_id = a.id) as points
from alerts a join users u on u.id = a.user_id
order by a.started_at desc
limit 30;
```

### One alert's trail (newest first)
```sql
select * from alert_trail('ALERT-ID', 50);
```

### Which havens were paged for an alert, and did they accept
```sql
select h.name, ha.distance_m, ha.status, ha.responded_at
from haven_alerts ha join safe_havens h on h.id = ha.haven_id
where ha.alert_id = 'ALERT-ID';
```

### Why was no haven paged?
Re-runs the paging lookup at the alert's first position. Empty = no verified, open haven within 1 km.
If the alert's `location` is null, no position has arrived yet (havens are paged when the first one does).
```sql
select n.*
from alerts a, nearby_havens(st_y(a.location::geometry), st_x(a.location::geometry), 300) n
where a.id = 'ALERT-ID';
```

### Who is coming to help
```sql
select kind, name, created_at from alert_responses where alert_id = 'ALERT-ID' order by created_at;
```

### Relay-made alerts still open
Alerts opened by a Bluetooth relay or the SMS gateway. Look at `last_position` first: a recent one means an SOS is
live right now, so do not close it.
```sql
select id, user_id, started_at,
       (select max(recorded_at) from location_points p where p.alert_id = a.id) as last_position
from alerts a
where source in ('mesh','sms') and trip_id is null and status in ('silent','active')
order by started_at desc;
```

### Close one alert by hand
```sql
update alerts set status = 'resolved' where id = 'ALERT-ID';
```

---

## Safe havens

### Add a new safe haven
1. Get the position: in Google Maps, right-click the exact door of the place and click the first line (two numbers,
   e.g. `6.92710, 79.86120`). It is copied as **latitude, longitude**.
2. Paste into the query below. `st_makepoint` takes **longitude first**, so the numbers swap places.
3. Run it. It returns the haven's dashboard **code**: give it to the staff, who sign in at
   https://safeheavenlk.netlify.app/haven.
```sql
insert into safe_havens (name, type, location, opening_hours, verified)
values (
  'Pharmacy, Duplication Road',                                  -- shown to her and on the dashboard
  'pharmacy',                                                    -- pharmacy, hospital, police, shop ...
  st_setsrid(st_makepoint(79.86120, 6.92710), 4326)::geography,  -- (LONGITUDE, LATITUDE)
  '{"always": true}',                                            -- or set hours, see below
  true                                                           -- only verified havens are ever used
)
returning id, name, access_code;
```
It works at once: no app rebuild and no deploy. Every SOS raised from then on pages it if it is **open** and within
300 m (1 km when nothing is closer), and her SOS screen lists it among the nearest havens within 5 km.

**Opening hours.** Day keys are `mon tue wed thu fri sat sun`, Sri Lanka time. A day can have several slots (a lunch
break), `"24:00"` means midnight, and a day that is missing counts as closed. For a place open past midnight, put the
early hours on the next day, as Saturday and Sunday show here:
```json
{"tz":"Asia/Colombo",
 "mon":[["08:00","20:00"]], "tue":[["08:00","20:00"]], "wed":[["08:00","20:00"]], "thu":[["08:00","20:00"]],
 "fri":[["08:00","12:00"],["14:00","22:00"]],
 "sat":[["09:00","24:00"]], "sun":[["00:00","02:00"]]}
```

**Check it** (open now? would an SOS at its own door page it?):
```sql
select name, haven_is_open(opening_hours) as open_now from safe_havens where name = 'Pharmacy, Duplication Road';
select * from nearby_havens(6.92710, 79.86120, 300);   -- (LATITUDE, LONGITUDE) here, the usual order
```

**Change or remove one.** Switch it off rather than deleting it, so past alerts keep their record:
```sql
update safe_havens set opening_hours = '{"always": true}' where name = 'Pharmacy, Duplication Road';
update safe_havens set verified = false where name = 'Pharmacy, Duplication Road';     -- no longer used
update safe_havens set access_code = upper(substr(md5(gen_random_uuid()::text), 1, 8))
where name = 'Pharmacy, Duplication Road' returning access_code;                       -- new code, old one stops working
```

### All havens: open now, code, position, hours
```sql
select name, type, verified, haven_is_open(opening_hours) as open_now, access_code,
       st_y(location::geometry) as lat, st_x(location::geometry) as lon, opening_hours
from safe_havens
order by name;
```
Only `verified` havens are ever paged. `opening_hours` looks like `{"always": true}` or
`{"tz":"Asia/Colombo","mon":[["08:00","20:00"]]}`.

### Exactly what one haven's dashboard shows
```sql
select * from haven_active_alerts((select id from safe_havens where access_code = 'CODE'));
```

### Test the opening-hours logic
First is Monday 10:00 (returns true), second is Tuesday 10:00 (returns false).
```sql
select haven_is_open('{"tz":"Asia/Colombo","mon":[["08:00","20:00"]]}', '2026-12-14 10:00+05:30') as monday,
       haven_is_open('{"tz":"Asia/Colombo","mon":[["08:00","20:00"]]}', '2026-12-15 10:00+05:30') as tuesday;
```

### Havens near a point
```sql
-- open + verified within 300 m (widens to 1 km): what an SOS here would page
select * from nearby_havens(6.9271, 79.8612, 300);
-- 3 closest verified within 5 km, open or not: what her SOS screen lists
select * from nearest_havens(6.9271, 79.8612, 3);
```

### Wrong-code attempts on the haven dashboard (last 10 min; sign-in locks at 20 per IP, 500 in total)
```sql
select device, count(*) from relay_attempts
where device like 'haven:%' and at > now() - interval '10 minutes'
group by device order by 2 desc;
```

---

## People

### Accounts with their circle and alert counts
```sql
select u.id, u.name, u.phone, u.mesh_sender_id, u.created_at,
       (select count(*) from trusted_contacts c where c.user_id = u.id) as contacts,
       (select count(*) from alerts a where a.user_id = u.id) as alerts
from users u
order by u.created_at desc;
```

### One account's trusted contacts
```sql
select name, phone, priority from trusted_contacts where user_id = 'USER-ID' order by priority;
```

### Volunteers
```sql
select u.name, v.seen_at, v.left_at, v.push_token is not null as can_push, v.lat, v.lon
from volunteers v join users u on u.id = v.user_id
order by v.seen_at desc;
```
`left_at` set = left the community. `can_push` false = no Firebase token, so the phone only finds SOSes by polling.

### What a volunteer standing at a point would see
```sql
select * from sos_near(6.9271, 79.8612, '00000000-0000-0000-0000-000000000000'::uuid, 1000);
```

### Trips
```sql
select t.id, u.name, t.plate, t.status, t.eta, t.started_at
from trips t join users u on u.id = t.user_id
order by t.started_at desc;
```

---

## Bluetooth / SMS relay

### Who broadcast in the last 24 h, and how far it hopped
```sql
select u.name, m.sender_id, count(*) as packets, max(m.hops) as max_hops, max(m.received_at) as last
from mesh_packets m left join users u on u.mesh_sender_id = m.sender_id
where m.received_at > now() - interval '24 hours'
group by 1, 2
order by last desc;
```
A `sender_id` with no name = a phone the server does not know (not registered).

### Which phones relayed
```sql
select relay_device, count(*) as packets, max(received_at) as last
from mesh_packets
where received_at > now() - interval '24 hours'
group by relay_device
order by last desc;
```

---

## Evidence

### Evidence pieces of one case
```sql
select seq, kind, storage_path, sha256, prev_hash, client_ts, server_received_at
from evidence_chunks where alert_id = 'ALERT-ID' order by seq;
```

### Chain links
Each `prev_hash` must equal the previous piece's `sha256`. `links_ok` is null on the first piece (the photo).
```sql
select seq, kind, sha256, prev_hash = lag(sha256) over (order by seq) as links_ok
from evidence_chunks where alert_id = 'ALERT-ID' order by seq;
```

### All evidence of one account (what Cloud restore downloads)
```sql
select * from evidence_of('USER-ID');
```

### Prove evidence cannot be changed
Must fail with `evidence_chunks is append-only`, even here as the database owner. The trigger fires before the
change, so nothing is modified; the transaction is there as a second guard.
```sql
begin;
update evidence_chunks set kind = kind where alert_id = 'ALERT-ID' and seq = 0;
rollback;
```

---

## Schema checks

### Row counts
```sql
select (select count(*) from users) as users, (select count(*) from trusted_contacts) as contacts,
       (select count(*) from trips) as trips, (select count(*) from alerts) as alerts,
       (select count(*) from location_points) as points, (select count(*) from evidence_chunks) as evidence,
       (select count(*) from safe_havens) as havens, (select count(*) from haven_alerts) as haven_alerts,
       (select count(*) from alert_responses) as responses, (select count(*) from volunteers) as volunteers,
       (select count(*) from mesh_packets) as mesh_packets, (select count(*) from relay_attempts) as relay_attempts;
```

### Source code of a function
```sql
select pg_get_functiondef('public.nearby_havens(double precision,double precision,double precision)'::regprocedure);
select pg_get_functiondef('public.haven_active_alerts(uuid)'::regprocedure);
select pg_get_functiondef('public.sos_near(double precision,double precision,uuid,integer)'::regprocedure);
```

### List every function, trigger and applied migration
```sql
select p.proname, pg_get_function_identity_arguments(p.oid) as args, p.prosecdef as security_definer
from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' order by 1;

select t.tgname, c.relname as on_table
from pg_trigger t join pg_class c on c.oid = t.tgrelid join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public' and not t.tgisinternal;

select version, name from supabase_migrations.schema_migrations order by version;
```

### Access rules (row-level security)
```sql
select tablename, policyname, cmd, roles, qual from pg_policies where schemaname = 'public' order by tablename;
```

### Tables sent live to apps (Realtime) and storage buckets
```sql
select tablename from pg_publication_tables where pubname = 'supabase_realtime';
select id, public from storage.buckets;
```

### Is the haven-code hardening applied?
`upper(substr(md5(...` = not applied (8-character codes). `gen_random_bytes(6)` = applied (12 characters).
```sql
select column_default from information_schema.columns
where table_schema = 'public' and table_name = 'safe_havens' and column_name = 'access_code';
```
