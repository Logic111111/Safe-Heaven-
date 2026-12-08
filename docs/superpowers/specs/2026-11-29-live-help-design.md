# Safe Heaven: live help, safety extras, polish (design)

Date: 2026-11-29. Status: approved in conversation (answers: Netlify Drop, Claude deploys the backend,
low-battery text only while active, phone-OTP login skipped).

## Intent
Final-round polish. Close the "who actually receives the alert?" gap with two web pages, add the
common safety tools judges expect, localise for Sri Lanka, and have answers ready for production questions.

## Goals
1. **Live tracking page** for contacts (link in the SOS / trip-alarm text): live trail on a map, her
   name, plate, havens alerted, and an "I'm on my way" button that shows on her SOS screen.
2. **Safe-haven dashboard**: sign in with a per-haven access code, see active alerts near the haven on a
   map with the live trail and distance, press Accept (shows on her SOS screen).
3. **Nearest safe havens** on the SOS screen (3, with "Walk there" walking directions and map dots).
4. **SOS records audio** when started from the app (Black Box auto-start; stops when she is safe).
5. **Tamper demo**: testing tool flips one byte of the newest vault item (press again to undo).
6. **Check-in timer**: 10/20/30/60 min; at the deadline a full-screen "Are you safe?" with 2 minutes to
   confirm (fingerprint/PIN), else the SOS fires. Exact alarms, so it works in Doze.
7. **Fake incoming call** after now/10 s/30 s/1 min, generic call screen, ringtone + vibration.
8. **Emergency calls**: Police 119 and Women's Helpline 1938 (verified in 2025-26 Sri Lanka police
   notices), on Home and the SOS screen.
9. **Siren**: loud alarm-stream siren plus torch strobe, explicit toggle only.
10. **Low battery**: at 10% while an SOS, trip or check-in is active, text the circle her last location once.
11. **Sinhala and Tamil** with an in-app language picker (system per-app language on Android 13+).
    SMS texts stay English (UCS-2 Sinhala/Tamil SMS split into many more parts).
12. **Phonebook picker** for contacts and a **Send test text** button.
13. **Release build**: R8 shrinking + resource shrinking, Android 12+ splash screen, VS Code task.
14. **Signed evidence receipts** (ECDSA P-256, server secret) verified in My Vault; **rate limit** on
    `mesh-relay` (120 packets/min per relaying device).

## Non-goals
Phone-OTP login (needs a paid SMS provider), haven staff accounts, push notifications to contacts,
translated SMS bodies.

## Approaches
- Web hosting: static pages on Netlify Drop calling new JSON Edge Functions (`track`, `haven`) with
  `verify_jwt = false`. Rejected: Supabase Storage / Edge Functions (serve HTML as text/plain without a
  custom domain), GitHub Pages (Actions locked by billing).
- Tracking link capability = the alert UUID (122 random bits); sharing stops once resolved.
- Haven auth = 12-character access code per haven (48 random bits) with 20 wrong tries per IP per 10 min (prototype; production = staff accounts).
- Receipt key: generated locally, stored as `RECEIPT_SIGNING_JWK` secret; the app pins the public key
  on first fetch (trust on first use).

## Calls made without asking
- Tracking page stops showing location once the alert is resolved.
- "I'm on my way" needs no login (anyone with the link); limited to 20 responses per alert.
- Siren is never automatic.
- On a Duress-hidden SOS, the Home Black Box tile hides its recording status.
