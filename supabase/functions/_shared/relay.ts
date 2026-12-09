// One signed 27-byte SOS packet from a relay: a phone that heard it over Bluetooth (mesh-relay) or her own text
// to the SMS number (sms-inbound). Auth = the packet's own HMAC under her key.
import { b64, openKeys, wkt } from "./common.ts";
import { ackPacket, decode, parseHeader, TYPE_ACK } from "./mesh.ts";
import { afterResponse, pushSosNearby } from "./push.ts";

export interface RelayResult { status: number; body: Record<string, unknown> }

// deno-lint-ignore no-explicit-any
export async function relayPacket(db: any, raw: Uint8Array, device: string, via: "mesh" | "sms"): Promise<RelayResult> {
  const receivedAt = new Date();
  const header = parseHeader(raw);
  if (!header) return { status: 400, body: { error: "not a Safe Heaven packet" } };
  // A receipt is for her phone only; older apps forwarded them like an SOS. Say ok so they stop retrying.
  if (header.type === TYPE_ACK) return { status: 200, body: { ok: true, receipt: true } };

  // Rate limit: 120 requests a minute per relaying phone or texting number (a real phone sends ~1 per second at most).
  // shortcut: keyed on the self-reported X-Device-Id for Bluetooth relays; add an IP-based limit before a public launch.
  const { count } = await db.from("relay_attempts").select("*", { count: "exact", head: true })
    .eq("device", device).gte("at", new Date(Date.now() - 60_000).toISOString());
  if ((count ?? 0) >= 120) return { status: 429, body: { error: "rate limited" } };
  await db.from("relay_attempts").insert({ device });
  if (Math.random() < 0.01) await db.from("relay_attempts").delete().lt("at", new Date(Date.now() - 3600_000).toISOString());
  const { data: user } = await db.from("users").select("id, mesh_key_encrypted").eq("mesh_sender_id", header.senderId).maybeSingle();
  if (!user?.mesh_key_encrypted) {
    console.log(`unknown sender ${header.senderId} ctr ${header.counter} via ${device}`); // which phone is unregistered
    return { status: 404, body: { error: "unknown sender" } };
  }

  const keys = await openKeys(user.mesh_key_encrypted);
  const decoded = await decode(raw, keys);
  if (!decoded) return { status: 403, body: { error: "bad mac" } };
  // Handed back to the relaying phone, which broadcasts it so her phone knows the SOS arrived.
  const ack = b64(await ackPacket(header, keys));

  // First copy wins; later duplicates (other relays) are acknowledged but not re-processed.
  const { error: dupe } = await db.from("mesh_packets").insert({
    sender_id: header.senderId,
    counter: header.counter,
    hops: Math.min(Math.max(header.hops, 0), 5),
    relay_device: device,
    received_at: receivedAt.toISOString(),
  });
  if (dupe) return { status: 200, body: { ok: true, duplicate: true, ack } };

  // Reuse the user's open SOS / trip alarm (≤ 12 h old) or open a mesh-sourced one. Never a Black Box / vault
  // case ('vault' status): havens and volunteers only see silent/active alerts, so the SOS would be lost there.
  const since = new Date(Date.now() - 12 * 3600_000).toISOString();
  let { data: alert } = await db.from("alerts").select("id, location").eq("user_id", user.id)
    .in("status", ["silent", "active"]).gte("started_at", since).order("started_at", { ascending: false }).limit(1).maybeSingle();

  if (decoded.body.kind === "location") {
    const loc = decoded.body;
    // No GPS fix on her phone yet: the packet carries 0,0. Keep the alert unlocated so the first real position
    // (from a later packet or her own phone) still pages the havens through the DB trigger.
    const hasFix = !(loc.lat === 0 && loc.lon === 0) && Math.abs(loc.lat) <= 90 && Math.abs(loc.lon) <= 180;
    const startedAt = new Date(receivedAt.getTime() - loc.secondsSincePanic * 1000);
    if (!alert) {
      const id = crypto.randomUUID();
      const { error } = await db.from("alerts").insert({
        id, user_id: user.id, status: "silent", source: via,
        started_at: startedAt.toISOString(),
        location: hasFix ? wkt(loc.lat, loc.lon) : null,
      });
      if (error) return { status: 500, body: { error: error.message } };
      alert = { id, location: null };
      if (hasFix) afterResponse(pushSosNearby(db, user.id, loc.lat, loc.lon)); // volunteers within 1 km, now
    } else if (!alert.location && hasFix) {
      await db.from("alerts").update({ location: wkt(loc.lat, loc.lon) }).eq("id", alert.id);
      afterResponse(pushSosNearby(db, user.id, loc.lat, loc.lon));
    }
    if (hasFix) {
      await db.from("location_points").upsert({
        alert_id: alert.id, recorded_at: receivedAt.toISOString(), location: wkt(loc.lat, loc.lon),
        accuracy_m: loc.accuracyM, source: "mesh",
      }, { onConflict: "alert_id,recorded_at,source", ignoreDuplicates: true });
    }
  } else if (alert) {
    await db.from("alerts").update({ plate_hint: decoded.body.plate }).eq("id", alert.id);
  }
  return { status: 200, body: { ok: true, type: decoded.body.kind, hops: header.hops, ack } };
}
