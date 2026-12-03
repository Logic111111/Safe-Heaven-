// Live tracking page backend (public, verify_jwt = false). The alert UUID in the SMS link is the
// capability: 122 random bits, and location sharing stops as soon as the alert is resolved.
// POST { alert }                    -> { name, status, started_at, plate, points, responders, havens }
// POST { alert, on_my_way: "Amma" } -> { ok }   (shows on her SOS screen)
import { admin, CORS, json } from "../_shared/common.ts";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "POST only" }, 405);
  const b = await req.json().catch(() => ({}));
  const id = String(b.alert ?? "");
  if (!UUID.test(id)) return json({ error: "not found" }, 404);

  const db = admin();
  const { data: alert } = await db.from("alerts").select("id, user_id, trip_id, status, started_at, plate_hint").eq("id", id).maybeSingle();
  if (!alert || alert.status === "vault") return json({ error: "not found" }, 404);
  const { data: user } = await db.from("users").select("name").eq("id", alert.user_id).maybeSingle();
  const name = String(user?.name ?? "").trim().split(/\s+/)[0] || "Your contact";
  if (alert.status === "resolved") return json({ name, status: "resolved", started_at: alert.started_at });

  if (b.on_my_way !== undefined) {
    const who = String(b.on_my_way).trim().slice(0, 40);
    if (!who) return json({ error: "name required" }, 400);
    const { count } = await db.from("alert_responses").select("*", { count: "exact", head: true }).eq("alert_id", id);
    if ((count ?? 0) >= 20) return json({ error: "too many responses" }, 429);
    const { error } = await db.from("alert_responses").insert({ alert_id: id, kind: "contact", name: who });
    return error ? json({ error: error.message }, 500) : json({ ok: true });
  }

  const [trail, responses, havens, trip] = await Promise.all([
    db.rpc("alert_trail", { a: id, n: 300 }),
    db.from("alert_responses").select("kind, name, created_at").eq("alert_id", id).order("created_at"),
    db.from("haven_alerts").select("distance_m, status, safe_havens(name, type)").eq("alert_id", id).order("distance_m"),
    alert.trip_id ? db.from("trips").select("plate").eq("id", alert.trip_id).maybeSingle() : Promise.resolve({ data: null }),
  ]);
  return json({
    name,
    status: alert.status,
    started_at: alert.started_at,
    plate: trip.data?.plate ?? alert.plate_hint ?? null,
    points: (trail.data ?? []).map((p: { t: string; lat: number; lon: number; accuracy_m: number | null }) => ({
      t: p.t, lat: p.lat, lon: p.lon, acc: p.accuracy_m,
    })),
    responders: (responses.data ?? []).map((r: { kind: string; name: string; created_at: string }) => ({ kind: r.kind, name: r.name, at: r.created_at })),
    // deno-lint-ignore no-explicit-any
    havens: (havens.data ?? []).map((h: any) => ({ name: h.safe_havens?.name, type: h.safe_havens?.type, distance_m: Math.round(h.distance_m), status: h.status })),
  });
});
