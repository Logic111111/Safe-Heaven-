// Safe Heaven's SMS number: the SMS provider (Text.lk) POSTs each text it receives here as JSON
// { from, to, message, received_at }. An SOS text carries her signed packets ("... SH1:<b64>:<b64>"), relayed exactly
// as from a Bluetooth relay. Webhook URL: .../functions/v1/sms-inbound?key=<SMS_WEBHOOK_SECRET>. The provider sends
// no signature, so the key keeps strangers out; a forged SOS would fail the packet HMAC anyway.
import { admin, json } from "../_shared/common.ts";
import { smsPackets } from "../_shared/mesh.ts";
import { relayPacket } from "../_shared/relay.ts";

function sameText(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ success: false, message: "POST only" }, 405);
  const secret = Deno.env.get("SMS_WEBHOOK_SECRET") ?? "";
  if (!secret || !sameText(new URL(req.url).searchParams.get("key") ?? "", secret)) {
    return json({ success: false, message: "unauthorized" }, 401);
  }
  const body = await req.json().catch(() => null);
  const from = String(body?.from ?? "").replace(/\D/g, "").slice(0, 15);
  const packets = smsPackets(String(body?.message ?? ""));
  // Any other text (or a cut one) is accepted and dropped, so the provider does not keep re-sending it.
  if (!from || packets.length === 0) return json({ success: true, ignored: true });

  const db = admin();
  const results = [];
  for (const p of packets) {
    const r = await relayPacket(db, p, `sms:${from}`, "sms");
    // Only a server fault is worth the provider trying again; a bad or unknown packet will never succeed.
    if (r.status >= 500) return json({ success: false, message: "try again" }, 500);
    results.push(r.body.type ?? r.body.error ?? "ok");
  }
  console.log(`sms from ${from.slice(0, -4).replace(/\d/g, "*")}${from.slice(-4)}: ${results.join(", ")}`);
  return json({ success: true });
});
