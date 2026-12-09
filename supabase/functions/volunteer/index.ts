// Volunteer community. Called by volunteers' phones only.
// POST { lat, lon }           -> { alerts: [{ ref, lat, lon, distance_m, started_at, exact }], community }
// POST { ref, respond: true } -> "I'm on my way": she sees "<first name>, a volunteer near you, is on the way"
// POST { off: true }          -> leaves the community (the row stays only as long as the ping limits need it)
//
// A volunteer learns as little as possible: an opaque per-volunteer ref (never the alert id, which unlocks her
// tracking page), and her position only to ~100 m until answering "I'm on my way", which she sees with the name.
// shortcut: anyone can sign in anonymously and volunteer; verify volunteers (phone OTP, ID) before a public launch.
import { admin, caller, CORS, hex, json, metres, wkt } from "../_shared/common.ts";

const RADIUS_M = 1000;
const MIN_GAP_MS = 5_000; // one ping per volunteer per 5 s
const MAX_SPEED = 60; // m/s (~216 km/h) between pings; faster means scanning the map, not moving
// ~100 m: enough to match a volunteer to an SOS, too rough to follow anyone around.
const rough = (x: number) => Math.round(x * 1000) / 1000;
const isCoord = (lat: unknown, lon: unknown) =>
  typeof lat === "number" && typeof lon === "number" && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;

const refOf = async (alertId: string, me: string) =>
  hex(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${alertId}|${me}`)))).slice(0, 32);

type Near = { alert_id: string; alert_lat: number; alert_lon: number; distance_m: number; started_at: string };

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  const db = admin();
  const me = await caller(req, db);
  if (!me) return json({ error: "unauthorized" }, 401);
  const b = await req.json();

  if (b.off === true) {
    // Marked, not deleted: deleting would let leave-and-rejoin skip the rate limit and the jump check.
    await db.from("volunteers").update({ left_at: new Date().toISOString(), push_token: null }).eq("user_id", me.id);
    return json({ ok: true });
  }
  const { data: prev } = await db.from("volunteers").select("lat, lon, seen_at, left_at").eq("user_id", me.id).maybeSingle();

  if (b.respond === true) {
    if (typeof b.ref !== "string") return json({ error: "ref required" }, 400);
    // Matched from the server's own record of where she is, not from what the phone claims now.
    if (prev?.lat == null || prev.left_at || Date.now() - Date.parse(prev.seen_at) > 10 * 60_000) return json({ error: "share your position first" }, 403);
    const { data: near } = await db.rpc("sos_near", { lat: prev.lat, lon: prev.lon, me: me.id, radius_m: RADIUS_M * 2 });
    let alertId: string | null = null;
    for (const a of (near ?? []) as Near[]) if ((await refOf(a.alert_id, me.id)) === b.ref) alertId = a.alert_id;
    if (!alertId) return json({ error: "not near this alert" }, 403);
    const { data: u } = await db.from("users").select("name").eq("id", me.id).maybeSingle();
    const first = (u?.name ?? "").trim().split(/\s+/)[0].slice(0, 40) || "A volunteer";
    const { error } = await db.from("alert_responses").insert({ alert_id: alertId, kind: "volunteer", name: first, responder: me.id });
    if (error && error.code !== "23505") return json({ error: error.message }, 500); // 23505: already answered
    return json({ ok: true });
  }

  if (!isCoord(b.lat, b.lon)) return json({ error: "lat, lon required" }, 400);
  const lat = rough(b.lat), lon = rough(b.lon);
  if (prev) {
    const dt = (Date.now() - Date.parse(prev.seen_at)) / 1000;
    if (dt * 1000 < MIN_GAP_MS) return json({ error: "too many requests" }, 429);
    if (prev.lat != null && dt < 600 && metres(prev.lat, prev.lon, lat, lon) > 300 + MAX_SPEED * dt) {
      return json({ error: "position jumped" }, 403);
    }
  }
  const row: Record<string, unknown> = { user_id: me.id, lat, lon, location: wkt(lat, lon), seen_at: new Date().toISOString(), left_at: null };
  // Where to push an SOS nearby (Firebase token). Older apps send none; their stored token, if any, is kept.
  const pushToken = typeof b.push_token === "string" && b.push_token.length <= 4096 ? b.push_token : null;
  if (pushToken) {
    row.push_token = pushToken;
    // The same phone under an earlier account must not get every alert twice.
    await db.from("volunteers").update({ push_token: null }).eq("push_token", pushToken).neq("user_id", me.id);
  }
  let { error } = await db.from("volunteers").upsert(row);
  if (error?.code === "23503") {
    // The account has no profile yet (its sign-in was renewed into a new account): create a bare one and retry.
    await db.from("users").upsert({ id: me.id }, { onConflict: "id", ignoreDuplicates: true });
    ({ error } = await db.from("volunteers").upsert(row));
  }
  if (error) return json({ error: error.message }, 500);
  if (Math.random() < 0.05) {
    // Left volunteers only need keeping while the 10-minute jump window lasts; the rest after a week of silence.
    await db.from("volunteers").delete().not("left_at", "is", null).lt("seen_at", new Date(Date.now() - 600_000).toISOString());
    await db.from("volunteers").delete().lt("seen_at", new Date(Date.now() - 7 * 86400_000).toISOString());
  }

  const [near, community] = await Promise.all([
    // Matched from the stored ~100 m position, never the raw coordinates the phone sent.
    db.rpc("sos_near", { lat, lon, me: me.id, radius_m: RADIUS_M }),
    db.from("volunteers").select("*", { count: "exact", head: true }).is("left_at", null)
      .gte("seen_at", new Date(Date.now() - 86400_000).toISOString()),
  ]);
  const list = (near.data ?? []) as Near[];
  const { data: mine } = list.length
    ? await db.from("alert_responses").select("alert_id").eq("responder", me.id).in("alert_id", list.map((a) => a.alert_id))
    : { data: [] };
  const answered = new Set((mine ?? []).map((r: { alert_id: string }) => r.alert_id));
  return json({
    community: community.count ?? 0,
    alerts: await Promise.all(list.map(async (a) => {
      const exact = answered.has(a.alert_id);
      return {
        ref: await refOf(a.alert_id, me.id),
        lat: exact ? a.alert_lat : rough(a.alert_lat),
        lon: exact ? a.alert_lon : rough(a.alert_lon),
        distance_m: exact ? Math.round(a.distance_m) : Math.max(50, Math.round(a.distance_m / 50) * 50),
        started_at: a.started_at,
        exact,
      };
    })),
  });
});
