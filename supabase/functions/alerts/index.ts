// POST /alerts — idempotent create + trail append. Called by the app with retries until it gets an answer.
// { alert_id, trip_id?, source?, started_at, lat?, lon?, accuracy_m?, points?: [{t, lat, lon, accuracy_m?}] }
// An INSERT on `alerts` (or the first location arriving later) fires the PostGIS haven trigger, which fills
// haven_alerts and pushes Realtime.
import { admin, caller, CORS, json, wkt } from "../_shared/common.ts";
import { mapsLink, smsContacts } from "../_shared/sms.ts";
import { afterResponse, pushSosNearby } from "../_shared/push.ts";

// A real position: numbers in range, and not 0,0 (what an app with no GPS fix used to send).
const isFix = (lat: unknown, lon: unknown): boolean =>
  typeof lat === "number" && typeof lon === "number" && Number.isFinite(lat) && Number.isFinite(lon) &&
  Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && !(lat === 0 && lon === 0);

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  const db = admin();
  const me = await caller(req, db);
  if (!me) return json({ error: "unauthorized" }, 401);

  const b = await req.json();
  if (b.alert_id && b.resolve === true) {
    const { error } = await db.from("alerts").update({ status: "resolved" }).eq("id", b.alert_id).eq("user_id", me.id);
    // Relays (Bluetooth, SMS gateway) open her SOS under a server-made id her phone never learns: close those copies
    // too, or havens keep seeing "needs help". A broadcast still running reopens one with its next packet.
    if (!error) {
      await db.from("alerts").update({ status: "resolved" }).eq("user_id", me.id)
        .in("source", ["mesh", "sms"]).is("trip_id", null).in("status", ["silent", "active"]);
    }
    if (b.trip_id) await db.from("trips").update({ status: "cancelled" }).eq("id", b.trip_id).eq("user_id", me.id);
    return error ? json({ error: error.message }, 500) : json({ alert_id: b.alert_id, resolved: true });
  }
  if (typeof b.alert_id !== "string" || !b.alert_id) return json({ error: "alert_id required" }, 400);

  // No GPS fix yet (indoors, phone just woke up): the alert is still created, and safe havens are paged
  // by the DB trigger as soon as a later call brings the first real position.
  const hasFix = isFix(b.lat, b.lon);
  // Only her own trip, and only one the server knows: a trip started offline must not block the alert.
  let tripId: string | null = null;
  if (typeof b.trip_id === "string") {
    const { data: t } = await db.from("trips").select("id").eq("id", b.trip_id).eq("user_id", me.id).maybeSingle();
    tripId = t?.id ?? null;
  }

  let { data: existing } = await db.from("alerts").select("id, user_id, location").eq("id", b.alert_id).maybeSingle();
  let created = false;
  if (!existing) {
    // A phone whose sign-in was renewed into a new account may not have registered it yet: give the account a
    // bare profile so the alert is never refused (the app fills in her name and circle when it re-registers).
    await db.from("users").upsert({ id: me.id }, { onConflict: "id", ignoreDuplicates: true });
    const { error } = await db.from("alerts").insert({
      id: b.alert_id,
      user_id: me.id,
      trip_id: tripId,
      status: "silent",
      source: b.source ?? "direct",
      started_at: b.started_at ?? new Date().toISOString(),
      location: hasFix ? wkt(b.lat, b.lon) : null,
    });
    if (error?.code === "23505") {
      // A retry raced the first attempt, which already created it: carry on as an update.
      ({ data: existing } = await db.from("alerts").select("id, user_id, location").eq("id", b.alert_id).maybeSingle());
    } else if (error) {
      return json({ error: error.message }, 500);
    } else {
      created = true;
      if (tripId) await db.from("trips").update({ status: "alert" }).eq("id", tripId).eq("user_id", me.id);
    }
  }
  if (existing && existing.user_id !== me.id) return json({ error: "forbidden" }, 403);
  if (existing && !existing.location && hasFix) {
    // First real position for an alert raised without one: this update pages the havens (DB trigger).
    await db.from("alerts").update({ location: wkt(b.lat, b.lon) }).eq("id", b.alert_id);
  }
  // Volunteers within 1 km are pushed the moment the SOS has a position (once: when it is created with one, or
  // when its first one arrives).
  if (hasFix && (created || (existing && !existing.location))) afterResponse(pushSosNearby(db, me.id, b.lat, b.lon));

  const points = [
    ...(hasFix ? [{ t: b.started_at ?? new Date().toISOString(), lat: b.lat, lon: b.lon, accuracy_m: b.accuracy_m }] : []),
    ...(Array.isArray(b.points) ? b.points : []),
  ].filter((p: { lat: unknown; lon: unknown; t: unknown }) => isFix(p.lat, p.lon) && !Number.isNaN(new Date(p.t as string).getTime()));
  if (points.length) {
    await db.from("location_points").upsert(
      points.map((p: { t: string | number; lat: number; lon: number; accuracy_m?: number }) => ({
        alert_id: b.alert_id,
        recorded_at: new Date(p.t).toISOString(),
        location: wkt(p.lat, p.lon),
        accuracy_m: p.accuracy_m ?? null,
        source: "gps",
      })),
      { onConflict: "alert_id,recorded_at,source", ignoreDuplicates: true },
    );
  }

  if (created) {
    // Trusted contacts (the phone texts them itself too). Safe havens were already paged by the DB trigger.
    const { data: user } = await db.from("users").select("name").eq("id", me.id).single();
    const { data: trip } = tripId
      ? await db.from("trips").select("plate").eq("id", tripId).maybeSingle()
      : { data: null };
    await smsContacts(
      db, me.id,
      `SAFE HEAVEN ALERT: ${user?.name || "Your contact"} may be in danger.` +
        (trip?.plate ? ` Vehicle ${trip.plate}.` : "") + (hasFix ? ` Last location ${mapsLink(b.lat, b.lon)}` : ""),
    );
  }
  const [{ count }, responses, nearest] = await Promise.all([
    db.from("haven_alerts").select("*", { count: "exact", head: true }).eq("alert_id", b.alert_id),
    db.from("alert_responses").select("kind, name, created_at").eq("alert_id", b.alert_id).order("created_at"),
    hasFix ? db.rpc("nearest_havens", { lat: b.lat, lon: b.lon, n: 3 }) : Promise.resolve({ data: [] }),
  ]);
  return json({
    alert_id: b.alert_id, created, located: hasFix || !!existing?.location, havens_notified: count ?? 0,
    server_received_at: new Date().toISOString(),
    // Shown on her SOS screen: who is coming, and where the closest help is.
    responders: (responses.data ?? []).map((r: { kind: string; name: string; created_at: string }) => ({ kind: r.kind, name: r.name, at: r.created_at })),
    nearest: (nearest.data ?? []).map((h: { name: string; type: string; haven_lat: number; haven_lon: number; distance_m: number; open: boolean }) => ({
      name: h.name, type: h.type, lat: h.haven_lat, lon: h.haven_lon, distance_m: Math.round(h.distance_m), open: h.open,
    })),
  });
});
