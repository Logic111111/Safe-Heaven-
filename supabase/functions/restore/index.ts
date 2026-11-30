// Cloud copy: lets the phone download what the cloud holds.
// POST {}                 -> { cases } this account stored, each item with a 15-minute download link
// POST { new_code: true } -> { code } a new recovery code for this account (the previous one stops working)
// POST { code }           -> { cases, profile: { name, phone, contacts } } of the account that created the code (new phone)
// Read-only for evidence: it never writes or signs anything; uploading stays with the evidence function.
// The code is the only key to another account's data: ~98 random bits, and only its SHA-256 is stored.
import { admin, caller, CORS, hex, json } from "../_shared/common.ts";

const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I/L
const sha = async (s: string) => hex(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s))));
const normal = (code: string) => code.toUpperCase().replace(/[^A-Z0-9]/g, "");

function newCode(): string {
  let out = "";
  while (out.length < 20) {
    for (const b of crypto.getRandomValues(new Uint8Array(32))) {
      if (b < 248 && out.length < 20) out += ALPHABET[b % 31]; // 248 = 8 x 31: no modulo bias
    }
  }
  return out.match(/.{5}/g)!.join("-");
}

type Row = {
  alert_id: string; status: string; trip_id: string | null; seq: number; kind: string; storage_path: string;
  sha256: string; prev_hash: string | null; client_ts: string; server_received_at: string; device_id: string | null; lat: number; lon: number;
};

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  const db = admin();
  const me = await caller(req, db);
  if (!me) return json({ error: "unauthorized" }, 401);
  const b = await req.json().catch(() => ({}));

  if (b.new_code === true) {
    const code = newCode();
    const { data, error } = await db.from("users").update({ recovery_hash: await sha(normal(code)) }).eq("id", me.id).select("id");
    if (error) return json({ error: error.message }, 500);
    if (!data?.length) return json({ error: "set up the app first" }, 409);
    return json({ code });
  }

  let owner = me.id;
  let profile = null;
  if (typeof b.code === "string") {
    const n = normal(b.code);
    const { data: u } = n.length === 20
      ? await db.from("users").select("id, name, phone").eq("recovery_hash", await sha(n)).maybeSingle()
      : { data: null };
    if (!u) return json({ error: "wrong code" }, 404);
    owner = u.id;
    const { data: contacts } = await db.from("trusted_contacts").select("name, phone").eq("user_id", u.id).order("priority");
    profile = { name: u.name, phone: u.phone, contacts: contacts ?? [] };
  }

  const { data, error } = await db.rpc("evidence_of", { u: owner });
  if (error) return json({ error: error.message }, 500);
  const rows = (data ?? []) as Row[];
  const signed = rows.length
    ? await db.storage.from("evidence").createSignedUrls(rows.map((r) => r.storage_path), 900)
    : { data: [] };
  const urls = new Map((signed.data ?? []).map((s: { path: string | null; signedUrl: string }) => [s.path, s.signedUrl]));

  const cases = new Map<string, { case_id: string; status: string; trip: boolean; items: unknown[] }>();
  for (const r of rows) {
    const c = cases.get(r.alert_id) ?? { case_id: r.alert_id, status: r.status, trip: r.trip_id !== null, items: [] };
    cases.set(r.alert_id, c);
    c.items.push({
      seq: r.seq, kind: r.kind, ext: r.storage_path.split(".").pop(), sha256: r.sha256, prev: r.prev_hash,
      ts: Date.parse(r.client_ts), lat: r.lat, lon: r.lon, stored_at: r.server_received_at, url: urls.get(r.storage_path) ?? null,
    });
  }
  return json({ cases: [...cases.values()], profile });
});
