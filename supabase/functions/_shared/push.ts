// Instant "SOS nearby" pushes to volunteers (Firebase Cloud Messaging HTTP v1). The service-account key is the
// secret FIREBASE_SERVICE_ACCOUNT_B64 (base64 of firebase-admin.json). Without it nothing is pushed, and volunteers'
// phones still find the SOS by polling (30 s screen on, 3 min screen off).
import { metres } from "./common.ts";

const RADIUS_M = 1000;
const SEEN_WITHIN_MS = 6 * 3600_000; // her last check-in; older positions are too stale to call her "near"

interface ServiceAccount { project_id: string; client_email: string; private_key: string }
let account: ServiceAccount | null | undefined;
let cached: { token: string; until: number } | null = null;

function serviceAccount(): ServiceAccount | null {
  if (account === undefined) {
    const b64 = Deno.env.get("FIREBASE_SERVICE_ACCOUNT_B64");
    try {
      account = b64 ? JSON.parse(atob(b64)) : null;
    } catch {
      account = null;
      console.log("FIREBASE_SERVICE_ACCOUNT_B64 is not base64 JSON; pushes are off");
    }
  }
  return account ?? null;
}

const b64url = (s: string) => btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

/** OAuth token for FCM from the service account (signed JWT), reused until a minute before it expires. */
async function accessToken(sa: ServiceAccount): Promise<string> {
  if (cached && cached.until > Date.now() + 60_000) return cached.token;
  const now = Math.floor(Date.now() / 1000);
  const unsigned = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" })) + "." + b64url(JSON.stringify({
    iss: sa.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600,
  }));
  const der = Uint8Array.from(atob(sa.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "")), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned)));
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${unsigned}.${b64url(String.fromCharCode(...sig))}`,
    }),
  });
  if (!res.ok) throw new Error(`google token ${res.status}: ${await res.text()}`);
  const j = await res.json();
  cached = { token: j.access_token, until: Date.now() + j.expires_in * 1000 };
  return cached.token;
}

/**
 * Pushes to every volunteer whose last check-in was within 1 km of her position. The push carries no alert id or
 * position (the alert id unlocks her tracking page): the phone shows a generic alert in its own language, and the
 * volunteer's own check then fetches the rough place and distance as before. Returns how many were pushed.
 */
// deno-lint-ignore no-explicit-any
export async function pushSosNearby(db: any, userId: string, lat: number, lon: number): Promise<number> {
  const sa = serviceAccount();
  if (!sa) return 0;
  const d = 0.012; // ~1.3 km box for the query; the exact distance check follows
  const { data } = await db.from("volunteers").select("user_id, lat, lon, push_token")
    .is("left_at", null).not("push_token", "is", null).neq("user_id", userId)
    .gte("seen_at", new Date(Date.now() - SEEN_WITHIN_MS).toISOString())
    .gte("lat", lat - d).lte("lat", lat + d).gte("lon", lon - d).lte("lon", lon + d);
  const near = ((data ?? []) as { user_id: string; lat: number; lon: number; push_token: string }[])
    .filter((v) => metres(lat, lon, v.lat, v.lon) <= RADIUS_M);
  if (!near.length) return 0;
  const token = await accessToken(sa);
  const sent = await Promise.all(near.map(async (v) => {
    const res = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: JSON.stringify({
        message: {
          token: v.push_token,
          data: { type: "sos_nearby" },
          android: {
            priority: "HIGH",
            ttl: "600s", // an SOS alert older than 10 minutes is no longer "right now"
            notification: {
              channel_id: "nearby_sos",
              title_loc_key: "vol_notif_title",
              body_loc_key: "vol_push_text",
              notification_priority: "PRIORITY_MAX",
              visibility: "PUBLIC",
              default_sound: true,
              default_vibrate_timings: true,
            },
          },
        },
      }),
    });
    if (res.ok) return true;
    const err = await res.text();
    // The app was uninstalled or its token replaced: stop pushing to it.
    if (res.status === 404 || err.includes("UNREGISTERED")) {
      await db.from("volunteers").update({ push_token: null }).eq("user_id", v.user_id);
    } else {
      console.log(`push to volunteer failed ${res.status}: ${err.slice(0, 200)}`);
    }
    return false;
  }));
  const n = sent.filter(Boolean).length;
  console.log(`SOS nearby pushed to ${n} of ${near.length} volunteers`);
  return n;
}

/** Runs [task] after the response has gone out, so the SOS answer never waits for Google. */
export function afterResponse(task: Promise<unknown>) {
  const p = task.catch((e) => console.log(`push failed: ${e}`));
  // deno-lint-ignore no-explicit-any
  (globalThis as any).EdgeRuntime?.waitUntil?.(p);
}
