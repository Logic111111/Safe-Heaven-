// Signed evidence receipts: ECDSA P-256 over "alertId|seq|sha256|server_received_at".
// RECEIPT_SIGNING_JWK = private JWK {kty, crv, x, y, d}. Without it receipts are simply unsigned.
import { b64 } from "./common.ts";

const ALG = { name: "ECDSA", namedCurve: "P-256" };
let keys: Promise<{ priv: CryptoKey; spki: string } | null> | null = null;

function load() {
  keys ??= (async () => {
    const raw = Deno.env.get("RECEIPT_SIGNING_JWK");
    if (!raw) return null;
    const jwk = JSON.parse(raw);
    const priv = await crypto.subtle.importKey("jwk", jwk, ALG, false, ["sign"]);
    const pub = await crypto.subtle.importKey("jwk", { kty: jwk.kty, crv: jwk.crv, x: jwk.x, y: jwk.y }, ALG, true, ["verify"]);
    return { priv, spki: b64(new Uint8Array(await crypto.subtle.exportKey("spki", pub))) };
  })().catch((e) => {
    console.error("receipt key", e);
    return null;
  });
  return keys;
}

export const receiptMessage = (alertId: string, seq: number, sha256: string, serverTs: string) =>
  `${alertId}|${seq}|${sha256}|${serverTs}`;

/** Base64 raw r||s signature, or null when no signing key is configured. */
export async function signReceipt(message: string): Promise<string | null> {
  const k = await load();
  if (!k) return null;
  const sig = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, k.priv, new TextEncoder().encode(message));
  return b64(new Uint8Array(sig));
}

/** Base64 SPKI public key the phone pins to check receipts. */
export async function receiptPublicKey(): Promise<string | null> {
  return (await load())?.spki ?? null;
}
