// POST raw chunk bytes. Headers: X-Alert-Id, X-Seq, X-Kind (photo|audio), X-Sha256 (chain hash hex),
// X-Prev-Hash (hex, absent for seq 0), X-Client-Ts (epoch ms), X-Lat, X-Lon, X-Device-Id,
// X-Vault: 1 (standalone case: seq 0 creates it instead of needing POST /alerts first).
// The server recomputes the chain hash from the bytes and refuses anything that does not link.
import { admin, caller, CORS, json, wkt } from "../_shared/common.ts";
import { chainNext, h0 } from "../_shared/chain.ts";
import { receiptMessage, receiptPublicKey, signReceipt } from "../_shared/receipt.ts";

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  // The phone pins this key once and checks every receipt signature with it.
  if (req.method === "GET") return json({ spki: await receiptPublicKey() });
  const db = admin();
  const me = await caller(req, db);
  if (!me) return json({ error: "unauthorized" }, 401);

  const h = req.headers;
  const alertId = h.get("x-alert-id") ?? "";
  const seq = Number(h.get("x-seq"));
  const kind = h.get("x-kind");
  const claimed = (h.get("x-sha256") ?? "").toLowerCase();
  const prev = h.get("x-prev-hash")?.toLowerCase() ?? null;
  const clientTs = Number(h.get("x-client-ts"));
  const lat = Number(h.get("x-lat") ?? 0);
  const lon = Number(h.get("x-lon") ?? 0);
  if (!alertId || !Number.isInteger(seq) || seq < 0 || !["photo", "audio", "file"].includes(kind ?? "") || !claimed) {
    return json({ error: "bad headers" }, 400);
  }
  // "file" = evidence picked from the phone (screenshot, video, PDF…). Only known media types keep
  // their type; anything else (html, svg, js…) is stored as a download so it can never run in a browser.
  const SAFE: Record<string, string> = {
    jpg: "image/jpeg", jpeg: "image/jpeg", png: "image/png", webp: "image/webp", heic: "image/heic", gif: "image/gif",
    mp4: "video/mp4", mov: "video/quicktime", "3gp": "video/3gpp", webm: "video/webm",
    m4a: "audio/mp4", mp3: "audio/mpeg", aac: "audio/aac", ogg: "audio/ogg", wav: "audio/wav", amr: "audio/amr",
    pdf: "application/pdf", txt: "text/plain",
  };
  const rawExt = (h.get("x-file-ext") ?? "").toLowerCase().replace(/[^a-z0-9]/g, "").slice(0, 5);
  const fileExt = rawExt in SAFE ? rawExt : "bin";
  const fileMime = SAFE[fileExt] ?? "application/octet-stream";
  const ext = kind === "photo" ? "jpg" : kind === "audio" ? "m4a" : fileExt;
  const contentType = kind === "photo" ? "image/jpeg" : kind === "audio" ? "audio/mp4" : fileMime;

  let { data: alert } = await db.from("alerts").select("user_id").eq("id", alertId).maybeSingle();
  if (!alert && seq === 0 && h.get("x-vault") === "1") {
    // Standalone Black Box / Taxi Photo case. No location, so the haven trigger pages nobody.
    await db.from("users").upsert({ id: me.id }, { onConflict: "id", ignoreDuplicates: true }); // bare profile if missing
    const { error } = await db.from("alerts").insert({ id: alertId, user_id: me.id, status: "vault" });
    if (error && error.code !== "23505") return json({ error: error.message }, 500);
    ({ data: alert } = await db.from("alerts").select("user_id").eq("id", alertId).maybeSingle());
  }
  if (!alert) return json({ error: "unknown alert, POST /alerts first" }, 409);
  if (alert.user_id !== me.id) return json({ error: "forbidden" }, 403);

  const { data: dup } = await db.from("evidence_chunks").select("sha256, server_received_at").eq("alert_id", alertId).eq("seq", seq).maybeSingle();
  if (dup) {
    return dup.sha256 === claimed
      ? json({
        seq, sha256: dup.sha256, server_received_at: dup.server_received_at, duplicate: true,
        sig: await signReceipt(receiptMessage(alertId, seq, dup.sha256, dup.server_received_at)),
      })
      : json({ error: "seq already stored with a different hash" }, 409);
  }

  const bytes = new Uint8Array(await req.arrayBuffer());
  let expected: string;
  if (seq === 0) {
    // Chain root: the plate photo on a trip, or the first photo / audio clip of a vault case.
    expected = await h0(bytes);
  } else {
    const { data: before } = await db.from("evidence_chunks").select("sha256").eq("alert_id", alertId).eq("seq", seq - 1).maybeSingle();
    if (!before) return json({ error: "previous chunk missing, upload in order" }, 409);
    if (prev !== before.sha256) return json({ error: "prev_hash does not match stored chain" }, 422);
    expected = await chainNext(before.sha256, bytes, seq, clientTs, lat, lon, alertId);
  }
  if (expected !== claimed) return json({ error: "hash mismatch" }, 422);

  const path = `${alertId}/${String(seq).padStart(6, "0")}.${ext}`;
  const up = await db.storage.from("evidence").upload(path, bytes, { contentType, upsert: false });
  if (up.error && !`${up.error.message}`.includes("already exists")) return json({ error: up.error.message }, 500);

  const { data: row, error } = await db.from("evidence_chunks").insert({
    alert_id: alertId, seq, kind, storage_path: path, sha256: claimed, prev_hash: seq === 0 ? null : prev,
    client_ts: new Date(clientTs || Date.now()).toISOString(), device_id: h.get("x-device-id"),
    location: lat || lon ? wkt(lat, lon) : null,
  }).select("server_received_at").single();
  if (error) return json({ error: error.message }, 500);
  return json({
    seq, sha256: claimed, server_received_at: row.server_received_at,
    sig: await signReceipt(receiptMessage(alertId, seq, claimed, row.server_received_at)),
  });
});
