// POST raw 27-byte packet (application/octet-stream) or { packet: base64 }.
// Header X-Device-Id identifies the relaying phone. Auth = the packet's own HMAC (see _shared/relay.ts).
import { admin, CORS, json, unb64 } from "../_shared/common.ts";
import { relayPacket } from "../_shared/relay.ts";

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  let raw: Uint8Array;
  if ((req.headers.get("content-type") ?? "").includes("json")) {
    raw = unb64((await req.json()).packet ?? "");
  } else {
    raw = new Uint8Array(await req.arrayBuffer());
  }
  const device = (req.headers.get("x-device-id") ?? "unknown").slice(0, 64);
  // "sms" when the gateway-phone edition forwarded her text (X-Relay-Via: sms), else a Bluetooth relay.
  const via = req.headers.get("x-relay-via") === "sms" ? "sms" : "mesh";
  const r = await relayPacket(admin(), raw, device, via);
  return json(r.body, r.status);
});
