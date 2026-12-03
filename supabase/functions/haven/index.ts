// Safe-haven dashboard backend (verify_jwt = false; the haven's 12-character access code authenticates).
// POST { code }                 -> { haven, alerts: [{ alert_id, started_at, name, plate, distance_m, accepted, points, responders }] }
// POST { code, accept: alertId } -> { ok }   (marks the haven as coming; shows on her SOS screen)
import { admin, CORS, json } from "../_shared/common.ts";

// 8-char codes from the first migration still work until 20261129000100_haven_code_hardening.sql is applied.
const CODE = /^[0-9A-F]{8}([0-9A-F]{4})?$/;
const MAX_FAILS = 20; // wrong codes per IP per 10 minutes
const MAX_FAILS_ALL = 500; // wrong codes from all clients together per 10 minutes

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "POST only" }, 405);
  const b = await req.json().catch(() => ({}));
  const code = String(b.code ?? "").trim().toUpperCase();

  const db = admin();
  // Brute-force guard: failed sign-ins are counted per client IP (stored in relay_attempts as "haven:<ip>").
  const ip = (req.headers.get("x-forwarded-for") ?? "unknown").split(",")[0].trim().slice(0, 64);
  const key = `haven:${ip}`;
  const since = new Date(Date.now() - 600_000).toISOString();
  const { count: fails } = await db.from("relay_attempts").select("*", { count: "exact", head: true })
    .eq("device", key).gte("at", since);
  // X-Forwarded-For can be forged, so also cap wrong codes from everyone together. That bounds guessing
  // whatever the header says (500 per 10 min = 72k a day against a 4-billion code space).
  // shortcut: a flood of wrong codes can pause dashboard sign-in for 10 minutes; use staff accounts in production.
  const { count: allFails } = await db.from("relay_attempts").select("*", { count: "exact", head: true })
    .like("device", "haven:%").gte("at", since);
  if ((fails ?? 0) >= MAX_FAILS || (allFails ?? 0) >= MAX_FAILS_ALL) {
    return json({ error: "too many wrong codes, wait 10 minutes" }, 429);
  }

  const { data: found } = CODE.test(code) ? await db.rpc("haven_by_code", { code }) : { data: null };
  const haven = found?.[0];
  if (!haven) {
    await db.from("relay_attempts").insert({ device: key });
    return json({ error: "wrong code" }, 403);
  }

  if (b.accept !== undefined) {
    const alertId = String(b.accept);
    // Only alerts this haven was actually paged for.
    const { data: link } = await db.from("haven_alerts").select("status").eq("alert_id", alertId).eq("haven_id", haven.haven_id).maybeSingle();
    if (!link) return json({ error: "not found" }, 404);
    if (link.status !== "acknowledged") {
      await db.from("haven_alerts").update({ status: "acknowledged", responded_at: new Date().toISOString() })
        .eq("alert_id", alertId).eq("haven_id", haven.haven_id);
      await db.from("alert_responses").insert({ alert_id: alertId, kind: "haven", name: haven.name, haven_id: haven.haven_id });
    }
    return json({ ok: true });
  }

  const { data: rows } = await db.rpc("haven_active_alerts", { h: haven.haven_id });
  const alerts = await Promise.all((rows ?? []).map(async (r: {
    alert_id: string; started_at: string; distance_m: number; haven_status: string; user_name: string | null; plate: string | null;
  }) => {
    const [trail, responses] = await Promise.all([
      db.rpc("alert_trail", { a: r.alert_id, n: 120 }),
      db.from("alert_responses").select("kind, name, created_at").eq("alert_id", r.alert_id).order("created_at"),
    ]);
    return {
      alert_id: r.alert_id,
      started_at: r.started_at,
      name: String(r.user_name ?? "").trim().split(/\s+/)[0] || "Someone",
      plate: r.plate,
      distance_m: Math.round(r.distance_m),
      accepted: r.haven_status === "acknowledged",
      points: (trail.data ?? []).map((p: { t: string; lat: number; lon: number }) => ({ t: p.t, lat: p.lat, lon: p.lon })),
      responders: (responses.data ?? []).map((x: { kind: string; name: string; created_at: string }) => ({ kind: x.kind, name: x.name, at: x.created_at })),
    };
  }));
  return json({ haven: { id: haven.haven_id, name: haven.name, type: haven.type, lat: haven.lat, lon: haven.lon }, alerts });
});
