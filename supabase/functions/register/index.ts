// POST { name, phone, mesh_sender_id?, mesh_key: base64(16B AES || 16B HMAC), contacts: [{name, phone, priority}] }
// -> { mesh_sender_id }
import { admin, caller, CORS, json, openKeys, sealKeys, unb64 } from "../_shared/common.ts";

/**
 * True when another account holds [id] with this very mesh key: the same phone under an earlier account (its
 * session was lost). That account gives the id up. Only someone holding the key can prove this, and anyone holding
 * it can already sign packets for that id, so nothing new is exposed.
 */
// deno-lint-ignore no-explicit-any
async function sameKey(db: any, id: number, key: Uint8Array): Promise<boolean> {
  const { data: holder } = await db.from("users").select("id, mesh_key_encrypted").eq("mesh_sender_id", id).maybeSingle();
  if (!holder?.mesh_key_encrypted) return false;
  const theirs = await openKeys(holder.mesh_key_encrypted).catch(() => null);
  if (!theirs || ![...theirs.aes, ...theirs.hmac].every((b, i) => b === key[i])) return false;
  const { error } = await db.from("users").update({ mesh_sender_id: null }).eq("id", holder.id);
  return !error;
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  const db = admin();
  const me = await caller(req, db);
  if (!me) return json({ error: "unauthorized" }, 401);

  const body = await req.json();
  const key = unb64(body.mesh_key ?? "");
  if (key.length !== 32) return json({ error: "mesh_key must be 32 bytes (16 AES + 16 HMAC)" }, 400);

  const { data: existing } = await db.from("users").select("mesh_sender_id").eq("id", me.id).maybeSingle();
  // The phone's own id wins: it is what the phone has been broadcasting, maybe offline before it could register,
  // and relays hold those packets for 10 minutes. Swapping it for another id made every earlier packet "unknown".
  const proposed = Number(body.mesh_sender_id);
  const phoneId = Number.isInteger(proposed) && proposed > 0 && proposed <= 0xFFFFFFFF ? proposed : null;
  let senderId: number | null = phoneId ?? existing?.mesh_sender_id ?? null;
  const sealed = await sealKeys(key.slice(0, 16), key.slice(16, 32));

  for (let attempt = 0; attempt < 5; attempt++) {
    if (senderId === null) senderId = crypto.getRandomValues(new Uint32Array(1))[0];
    const { error } = await db.from("users").upsert({
      id: me.id, name: body.name ?? "", phone: body.phone ?? "", mesh_sender_id: senderId, mesh_key_encrypted: sealed,
    });
    if (!error) break;
    if (!`${error.message}`.includes("mesh_sender_id")) return json({ error: error.message }, 500);
    if (attempt === 0 && senderId === phoneId && await sameKey(db, senderId, key)) continue; // released: retry it
    // Someone else holds it: fall back to the stored id, then to a random one (the phone adopts the answer).
    senderId = senderId !== existing?.mesh_sender_id ? existing?.mesh_sender_id ?? null : null;
  }
  if (senderId === null) return json({ error: "could not allocate sender id" }, 500);

  if (Array.isArray(body.contacts)) {
    await db.from("trusted_contacts").delete().eq("user_id", me.id);
    if (body.contacts.length) {
      await db.from("trusted_contacts").insert(
        body.contacts.map((c: { name: string; phone: string; priority?: number }, i: number) => ({
          user_id: me.id, name: c.name, phone: c.phone, priority: c.priority ?? i + 1,
        })),
      );
    }
  }
  return json({ mesh_sender_id: senderId });
});
