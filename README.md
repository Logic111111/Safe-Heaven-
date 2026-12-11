# Safe Heaven — Android prototype

Kotlin + Jetpack Compose (minSdk 29, targetSdk 34) with a Supabase backend (Postgres + PostGIS, Auth,
Storage, Realtime, Edge Functions). No cross-platform wrappers.

```
core/        pure-Kotlin logic, unit-tested on the JVM (63 tests)
  PanicStateMachine   6 states: IDLE, TRIP_ACTIVE, SAFETY_CHECK, SILENT_PANIC, ALERT_SENT, MESH_MODE
  TripWatcher         off-route x3 / ETA +50% / stationary 5 min / arrival <150 m
  PlateNormalizer     Sri Lankan plate rules + OCR O/0 I/1 B/8 fixes
  MeshPacket          27-byte BLE packet, AES-128-CTR + HMAC-SHA256[0..3]
  EvidenceChain       h0 = SHA256(photo), hn = SHA256(h(n-1)||chunk||n||t||GPS||alertId)
  PinVault            salted PBKDF2 for Real + Duress PIN, constant-work verify
app/         Android app
  trip/TripService    foreground service (location|microphone|connectedDevice), "Sync running"
  trip/PanicController  POST /alerts 5 s x 2, audio chunks, GPS trail, mesh, SMS fallback
  safety/             SafetyCheckActivity (PIN pad over lock screen), FakeShutdownActivity
  mesh/               advertiser, PendingIntent background scanner, relay receiver, 10-min dedupe
  blackbox/           5 s AAC chunker (setNextOutputFile), offline hash-chained upload queue
  ocr/ ui/ net/ data/ CameraX + ML Kit bundled OCR, Compose UI, Supabase client, Keystore vault
supabase/    migrations (9 tables, PostGIS, RLS, append-only evidence, haven trigger) + 5 Edge Functions
```

## Features (each works on its own)

| Feature | What it does | Code |
|---|---|---|
| **Safe Community SOS** | Hold the SOS button 1.5 s, or press the power button 3× fast (works locked / in a bag; ignored during calls). Texts every trusted contact **from the phone's own SIM** with a map link, pages nearby safe havens with a live GPS trail; offline it also goes out over the BLE mesh. Survives closing the app, a kill or a reboot until "I'm safe now" (fingerprint or Real PIN; the Duress PIN fakes the stop). "Send again" re-texts with the current location. | `sos/SosService` |
| **Black Box** | Records 5 s audio clips into a hash-chained vault case and uploads each one automatically. | `blackbox/BlackBoxService` |
| **My Vault** | Every case on the phone (Black Box, taxi photos, trip alarms, files she adds from the phone, 25 MB max each) with cloud status and a local tamper check that re-hashes the chain. | `ui/screens/VaultScreen` |
| **Alerts I sent** | History of every SOS / trip text with each contact's SMS result (Sent / Failed) and how many safe havens were alerted, plus "who sees your alert". | `ui/screens/AlertsScreen`, `data/AlertLog` |
| **Taxi Photo** | Scan a plate; the photo goes straight into the vault, then optionally text the plate + location to contacts. | `ui/screens/TaxiPhotoScreen` |
| **Trip Guard** | The original trip flow on a live map (route, position, destination): route watching, "Are you OK?" answered by fingerprint (PIN pad as backup), silent alarm. An alarm survives the app being killed. | `trip/TripService` |
| **Wristband** | Paired SafeBand buzzes on a Trip Guard safety check; holding its button 2 s starts the SOS (with the plate if a trip is running). Hardware + firmware: [wristband/](wristband/README.md). | `band/BandService` |

Shared pieces: `trip/AlertSender` (POST /alerts, mesh + SMS fallback) and `blackbox/EvidenceStore` (hash chain,
ordered upload, retry of anything captured offline when the app is opened).

**Backend change to deploy** for Black Box, Evidence Vault and Taxi Photo uploads:
1. Supabase dashboard → SQL Editor → run `supabase/migrations/20261102000000_vault_cases.sql`.
2. From this folder: `npx supabase login`, then `npx supabase functions deploy evidence --project-ref ytivpinepzggxheabuun`.

Until then those items stay queued on the phone and upload automatically the next time the app is opened.

**Install from VS Code:** plug in the phone (USB debugging on), Terminal → Run Task → *App: install and open on phone*
(needs the Android SDK at `F:/Android/Sdk` and `sdk.dir=F:/Android/Sdk` in `local.properties`).

## Live help and safety extras

| Feature | What it does | Code |
|---|---|---|
| **Live tracking page** | SOS / trip-alarm texts carry a link (`track.html?a=<alert id>`). Contacts see her live trail, plate and the havens alerted, and can press "I'm on my way". Sharing stops when she is safe. | `web/track.html`, `functions/track` |
| **Safe-haven dashboard** | Havens sign in with their access code (8 characters; 12 after the optional hardening migration), see alerts they were paged for on a map (trail, distance) and press Accept. | `web/haven.html`, `functions/haven` |
| **Help on her SOS screen** | "Amma is on the way", "Pharmacy, Galle Road is ready to help", nearest 3 havens with "Walk there", Police 119 / Women's helpline 1938, siren + torch. | `ui/screens/SosActiveScreen` |
| **SOS records audio** | An SOS started in the app also starts a Black Box recording ("SOS recording"); it stops when she is safe. | `HomeScreen.startSosRecording` |
| **Check-in timer** | 10 min to 2 h. At the deadline "Are you safe?" with 2 minutes to confirm (fingerprint / PIN), else the SOS goes out. Exact alarms, works in Doze and after a reboot. Duress PIN fires a hidden SOS. | `sos/Alarms.kt`, `ui/screens/CheckInScreen` |
| **Fake call** | Generic incoming-call screen with her real ringtone, now or after 10 s to 5 min. | `safety/FakeCallActivity` |
| **Low battery** | At 10% while an SOS, trip or check-in runs, texts the circle her last location once. | `sos/SosService` |
| **Sinhala / Tamil** | Settings, Language (or Android 13+ per-app language). Texts to contacts stay English. Translations need a native speaker's check. | `res/values-si`, `res/values-ta` |
| **Signed receipts** | The `evidence` function signs every receipt (ECDSA P-256); My Vault shows "Server-signed receipts verified". | `_shared/receipt.ts`, `core/ReceiptSignature` |
| **Verify arrival** | Testing tools / trip screen: ends a normal trip as arrived ("arrived safely" text) only when a fresh GPS fix (under 60 s old, accurate to 100 m) is within 150 m of the destination; otherwise says how far away she is. | `core/ArrivalCheck`, `TripService.verifyArrival` |
| **End trip during an alarm** | On the trip screen, while a safety check or an alarm runs, "End trip" asks for her PIN (or fingerprint). Real PIN: the check is answered or the alarm resolved, and the trip ends. Duress PIN: the screen closes just the same, but the alarm keeps running (a check becomes the silent alarm). Wrong PIN: try again. | `PanicStateMachine.endTripEvents`, `TripActiveScreen` |
| **Force end trip** | Testing tools (and a small button on the trip screen while they're unlocked): ends a trip from any state, even mid-alarm, without the "arrived safely" text. Resolves the alert on the server. | `PanicEvent.ForceEnded`, `TripService.forceEnd` |
| **Tamper demo** | Testing tools: "Alter the newest vault item" flips one byte; My Vault turns red ("Changed at item n"). Press again to undo. | `EvidenceStore.tamperToggle` |

**Put the two web pages online (Netlify Drop, about 2 minutes):**
1. Sign up free at netlify.com, then open https://app.netlify.com/drop.
2. Drag the `web` folder onto the page. Netlify shows a link like `https://random-name-123.netlify.app`.
3. Optional: Site configuration, Change site name, e.g. `safe-heaven-lk` → `https://safe-heaven-lk.netlify.app`.
4. Add `TRACK_URL=https://safe-heaven-lk.netlify.app` to `local.properties` and rebuild the app (VS Code task *App: install and open on phone*).
   Without it the texts contain only a Google Maps link.

**Haven dashboard codes** (open `https://<your site>/haven.html`): run
`select name, access_code from safe_havens;` in Supabase, SQL Editor. Optional, stronger codes: run `supabase/migrations/20261129000100_haven_code_hardening.sql` there too (it replaces every code; wrong guesses are already limited to 20 per IP and 500 overall per 10 minutes).

**Signed receipts:** Supabase dashboard, Edge Functions, Secrets, add `RECEIPT_SIGNING_JWK` with the one-line JSON key
generated for you (`node -e "console.log(JSON.stringify(require('crypto').generateKeyPairSync('ec',{namedCurve:'P-256'}).privateKey.export({format:'jwk'})))"`
makes a new one). Until then receipts are just unsigned.

**Small release APK:** VS Code task *App: build small release APK* (R8 shrinking). Test it on the phone before the final;
the debug build is the safe fallback.

### Answers for judges
- **Login:** prototype uses anonymous accounts. Production: phone number + one-time SMS code (Supabase Auth with an SMS
  provider), so an account is tied to her SIM.
- **Can evidence be faked or changed?** Every item is hash-chained on the phone, re-checked by the server on upload
  (append-only table, no updates or deletes even for admins), and the server signs a receipt with its private key. My Vault
  re-verifies both. Next step: anchor daily chain heads publicly (e.g. OpenTimestamps).
- **Abuse of the open relay endpoint:** packets need a valid per-user HMAC; replays are dropped; 120 requests a minute per
  relaying phone (`relay_attempts`).
- **Why SMS from her phone?** It works with no data and no server, cannot be switched off remotely, and costs her normal
  SMS rate. The cloud alert and the tracking page add live location on top.

## 1. One-time setup you must do yourself

### A. Supabase — already deployed to project `ytivpinepzggxheabuun`
Done for you: the 9 tables + PostGIS + RLS + append-only evidence + haven trigger + storage buckets, the 5 Edge Functions
(`register`, `alerts`, `evidence`, `notify`, `mesh-relay`) and 4 demo havens near Galle Face.

Two things only you can do (Supabase dashboard):
1. **Edge Functions → Secrets → add `MESH_KEY_SECRET`** = output of `openssl rand -base64 32`
   (without it `register` and `mesh-relay` return 500).
2. **Authentication → Sign In / Providers → turn on “Allow anonymous sign-ins”.**
3. Optional, for real SMS to contacts: secrets `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM`
   (otherwise the functions log “[sms:dry-run]” in Edge Functions → Logs).

### B. Get an APK onto your phone (pick one)
**Option 1 – no Android Studio (GitHub Actions builds it):**
1. Push this folder to a new GitHub repo.
2. Repo → Settings → Secrets and variables → Actions → add `SUPABASE_URL` and `SUPABASE_ANON_KEY`.
3. Actions tab → “Build Safe Heaven APK” → Run workflow → download artifact `safe-heaven-debug-apk`.
4. Copy `app-debug.apk` to the phone, tap it, allow “install unknown apps”.

**Option 2 – Android Studio:** open this folder, copy `local.properties.example` to `local.properties`
and fill in the two values (Project URL + anon key from Supabase → Project Settings → API), plug in the phone (USB debugging on), press Run.

## 2. How to test on your phone

Use a real phone on Android 10+ (Android 14 to test the full-screen-intent rule). Emulators have no BLE
advertising and no real lock screen.

**Smoke test (1 phone, 10 min)**
1. Open the app → onboarding. Add yourself + one contact (a second phone you hold), set PINs (e.g. Real `2580`,
   Duress `1357`; `9999` is only accepted after unlocking Testing tools: Settings → tap the version line 7 times). Grant every permission, choose **Allow all the time** for location,
   and on Android 14 tap **Open setting** and allow full-screen notifications.
2. Bluetooth step: switch Airplane Mode on, turn Bluetooth back on from Quick Settings, press **Run one-time test**
   → “Passed”.
3. Settings → tap the version line 7 times → **Testing tools** → **Test route instead of GPS** on, scenario
   **Veers off route**, speed **10×**.
4. Home → **Start a trip** → point at any plate (or a printed one) → Capture → fix the text → Start.
   Notification reads “Sync running”. In Supabase → Table editor: `trips` has your row; `plate-photos` bucket has the photo.
5. Lock the phone. Within ~1 min the replay leaves the route; after 3 bad fixes (~15 s virtual) the lock-screen
   **“Are you OK?”** appears with vibration, a fingerprint prompt and a 30 s countdown. (Or tap the small
   **Test alert** button next to End trip to show it at once.)
   - Touch the fingerprint sensor (or enter the **Real PIN**) → “Cancelling…” → “Alarm cancelled” → trip continues.
   - Next time enter the **Duress PIN** (or let the 30 s run out) → same “Cancelling…” → power-off animation →
     black dead screen. No sound/vibration/notification. In Supabase: `alerts`, `location_points`,
     `haven_alerts` (if seed.sql loaded) and `evidence_chunks` (seq 0 photo, then 5 s audio chunks) fill up.
   - Press the power button and wake it: it is still the black screen. To leave: hold **Volume Up + Down for 5 s**,
     then type the **Real PIN**.
6. Other scenarios: *Stops mid-route* (stationary 5 min virtual), *Clean drive* (arrives → “Arrived safely” text).
   Disable Replay and walk/drive for real GPS.

**Mesh SOS test (2–3 phones)**
- Phone A (victim): internet OFF (Airplane + Bluetooth on, no Wi-Fi). Trigger the Duress PIN. After ~10 s the state
  machine enters MESH_MODE (Testing tools → Telemetry shows it) and alternates Type A/B packets.
- Phone B (relay, also offline): just have the app installed and onboarded. It re-advertises with TTL−1 for 60 s.
- Phone C (gateway, online): Settings → **Gateway phone** ON. It ignores direct packets and uploads only relayed ones
  to `mesh-relay`. Check `mesh_packets` (hops ≥ 1) and a new `alerts` row with `source = mesh`.
- Skip B and leave Gateway OFF on C to test the direct path.

**Backend-only checks**
- `evidence_chunks` is append-only: `update`/`delete` from the SQL editor raises “append-only”.
- `select * from nearby_havens(6.9271, 79.8449, 300);` returns open + verified havens, widening to 1000 m if none.

## 3. Known limits (read before demoing)
- Power-button SOS counts screen on/off toggles (3 within 3 s). Phones that open the camera on a double press
  (Pixel, Samsung) can swallow a press: press at a steady pace, or turn off "quick launch camera".
- Texts go out from her SIM at normal SMS cost. Google Play restricts SEND_SMS to default SMS apps, so this
  build is for sideloading. If Twilio secrets are added, the `alerts` function texts too (contacts get two).
- Maps use OpenStreetMap tiles (no key). Fine for testing; a public release needs its own tile provider.
- Builds with AGP 8.5.2 / SDK 34 and runs on the Android 14 emulator. The emulator has no BLE advertising and only a
  simulated camera, so the mesh and real plate OCR still need a physical phone.
- Spec said `PolyUtil.isLocationOnEdge`; the app uses `isLocationOnPath` (same args) because `isLocationOnEdge` treats the route as a
  closed polygon. Tell me if you want the literal call.
- BLE: advertising restarts every second (stop/start) to swap payloads; some phones throttle this. Max range is a few tens of metres.
  The scan filter is hardware-offloaded, but OEM battery savers can still kill background work — set the app to *Unrestricted*.
- A user can always leave the black screen with Home/Recents on some OEMs; Android does not allow an app to block the Home button.
- Anonymous auth is for the prototype. Production needs phone/OTP login, haven staff auth and a signed evidence receipt.
- `mesh-relay` is unauthenticated by design (the packet HMAC is the proof); add rate limiting before any public deployment.
- Safe-haven clients (the app that receives `haven_alerts` via Realtime) are not part of this prototype.
