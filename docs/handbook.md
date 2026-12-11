# Safe Heaven handbook: how it fits together and how to change it

This handbook covers how the app, server, database and websites fit together, where things live, and the exact commands to change, build, deploy and debug them.
Secrets are never written here. They live in `local.properties` (the app) and in Supabase, under Edge Functions and then Secrets (the server).

---

## 1. The one-minute picture

```
 Her phone (Android app)                          Supabase project ytivpinepzggxheabuun
 ----------------------                           -------------------------------------
 SOS button / power x3 / wristband               Edge Functions (Deno, TypeScript)
      |                                             alerts      <- POST every 5 s while an SOS runs
      |--(internet)------ POST /alerts ---------->  mesh-relay  <- packets forwarded by phones nearby
      |--(SMS, own SIM)-- text + map link --> her contacts
      |--(SMS, own SIM)-- coded "SH1:" text --> gateway phone --> mesh-relay
      |                                         (or an SMS provider --> sms-inbound)
      |--(no signal)----- Bluetooth packet --> phone nearby with the app --> mesh-relay
      |                                         <-- receipt back over Bluetooth
      |                                       Postgres + PostGIS (12 tables, row-level security on all)
      |                                       Firebase push --> volunteers within 1 km
 Contacts open track.html (web/), havens open haven.html (web/), the public site is site/
```

Every route ends at the same function, `relayPacket` in `supabase/functions/_shared/relay.ts`, or at the `alerts` function. Both write to the same `alerts` and `location_points` tables. So however the SOS arrives, contacts and havens see one alert.

---

## 2. Folder map (`F:\Safety Heaven\SafeHeaven`)

| Folder | What it is | Language |
|---|---|---|
| `core/` | Pure logic with no Android in it: packets, PINs, trip rules, plate rules, hash chain. It has 108 unit tests. | Kotlin |
| `app/src/main/java/lk/safeheaven/` | The Android app. | Kotlin + Jetpack Compose |
| `app/src/main/res/values*/strings.xml` | Every piece of text the user sees, in English, Sinhala (`-si`) and Tamil (`-ta`). | XML |
| `app/src/gateway/` | Extra code that goes only into the gateway-phone edition (it receives the `SH1:` texts). | Kotlin |
| `supabase/functions/` | The server: one folder per Edge Function, with shared code in `_shared/`. | TypeScript (Deno) |
| `supabase/migrations/` | Every database change, in order. | SQL |
| `web/` | `track.html` (her contacts' live map) and `haven.html` (safe-haven dashboard). This folder is hosted at safeheavenlk.netlify.app. | HTML + JS |
| `site/` | The new public download site, with all the effects. | HTML + CSS + JS modules |
| `wristband/` | The SafeBand firmware and hardware notes. | ESP32 (Arduino) |

### Inside the app (`app/src/main/java/lk/safeheaven/`)

| Package | Main files | Job |
|---|---|---|
| `ui/screens/` | `HomeScreen`, `SosActiveScreen`, `TripSetupScreen`, `TripActiveScreen`, `VaultScreen`, `SettingsScreen`, `OnboardingScreen`, `CheckInScreen`, `AlertsScreen`, `TaxiPhotoScreen`, `HelperScreen`, `CloudScreen`, `FakeCallScreen` | One file per screen |
| `ui/components/` | `Common.kt`, `Premium.kt` (buttons, cards), `PinPad.kt`, `SafeMap.kt`, `VerifySheet.kt` | Shared building blocks |
| `ui/theme/` | `Theme.kt` (colours, in the `Sh` object), `Type.kt` (fonts and text sizes) | The look |
| `sos/` | `SosService` (the SOS itself), `Alarms`, `Siren`, `Volunteer`, `PushService`, `Help`, `Emergency` | SOS engine and volunteer mode |
| `trip/` | `TripService`, `PanicController`, `AlertSender`, `SmsFallback`, `SmsSentReceiver`, `LocationHub`, `Notifications` | Trip Guard, plus sending alerts by internet or SMS |
| `mesh/` | `MeshAdvertiser`, `MeshScanner`, `MeshScanReceiver`, `MeshBroadcaster`, `MeshAcks`, `BluetoothSelfTest`, `BootReceiver` | The Bluetooth network |
| `net/` | `SupabaseApi` (every server call), `Reconnect` (notices when signal or data returns), `RouteClient` | Talking to the server |
| `data/` | `Prefs` (settings), `KeyVault` (Android Keystore), `AlertLog` | What's stored on the phone |
| `blackbox/` | `BlackBoxService`, `AudioChunker`, `EvidenceStore`, `CloudCopy` | Audio evidence and the vault |
| `safety/` | `SafetyCheckActivity` ("Are you OK?", 30 s), `FakeShutdownActivity`, `FakeCallActivity`, `PinVerifier`, `Biometric` | Screens that appear over the lock screen |
| `ocr/` | `PlateScanner` | ML Kit plate reading |
| `band/` | `BandService` | Wristband connection |

### Server functions (`supabase/functions/`)

| Function | Called by | Does |
|---|---|---|
| `register` | the app on first start | Creates her user row, her Bluetooth ID and her packet key |
| `alerts` | the app during an SOS | Opens or updates the alert, stores trail points, pages havens and pushes to volunteers |
| `mesh-relay` | any phone that heard a Bluetooth packet, and the gateway phone for `SH1:` texts | Checks the packet's signature, stores it, and returns the receipt |
| `sms-inbound` | an SMS provider's webhook (Text.lk), if you use one instead of a gateway phone | Decodes the `SH1:` text and passes it to the same relay code |
| `track` | `web/track.html` | Her live trail for contacts; "I'm on my way" |
| `haven` | `web/haven.html` | Haven sign-in with a code; Accept |
| `volunteer` | the app in volunteer mode | Check-in (position and push token), respond, leave |
| `evidence` | the Black Box upload | Stores audio and photo pieces, and signs receipts |
| `notify`, `restore` | the app | Texts contacts through the server; cloud restore by recovery code |
| `_shared/` | all of the above | `relay.ts`, `mesh.ts` (packet crypto), `push.ts` (Firebase), `receipt.ts`, `common.ts`, `sms.ts`, `chain.ts` |

---

## 3. How an SOS travels (the four routes)

1. **Internet:** `SosService` goes to `AlertSender`, which calls `SupabaseApi.postAlert` and reaches the `alerts` function. Every 5 seconds it sends only the new trail points.
2. **SMS to her contacts:** `SmsFallback` sends from her SIM. `SmsSentReceiver` records Sent or Failed, which you see under "Alerts I sent". `SmsRetry` resends when signal comes back.
3. **Coded SMS to the server number:** `SmsFallback` sends `Safe Heaven SOS relay SH1:<code>:<code>`. On the gateway phone, `SmsGatewayReceiver` (gateway edition only) forwards the packets to `mesh-relay`, marked as SMS. With an SMS provider instead, the provider posts the text to `sms-inbound`. The number comes from `SMS_GATEWAY_NUMBER` in `local.properties`.
4. **Bluetooth:** `MeshBroadcaster` builds a 27-byte packet (`core/MeshPacket`: AES-128-CTR plus an HMAC-SHA256 tag) and `MeshAdvertiser` broadcasts it on normal and long-range Bluetooth. On another phone, `MeshScanner` and `MeshScanReceiver` hear it and send it to `mesh-relay`. The receipt (packet type 2) is broadcast back, and `MeshAcks` marks it as delivered on her phone.

An alert stays one alert: `openAlertFor` in `relay.ts` reuses the alert that is already open for the same SOS.

---

## 4. "I want to change ..." (where to look)

| Change | File |
|---|---|
| Any text on screen | `app/src/main/res/values/strings.xml`, then the same key in `values-si/` and `values-ta/` (section 6) |
| Colours | `app/src/main/java/lk/safeheaven/ui/theme/Theme.kt`, the `Sh` object (for example `Rose`, `Lavender`, `Gold`, `Danger`) |
| Font sizes | `ui/theme/Type.kt` |
| Home screen layout or tiles | `ui/screens/HomeScreen.kt` |
| The red SOS screen (help, havens, 119/1938, siren) | `ui/screens/SosActiveScreen.kt` |
| Buttons and cards used everywhere | `ui/components/Premium.kt`, `Common.kt` |
| How long to hold SOS (1.5 s) | `ui/components/Premium.kt`, `SosHoldButton(holdMs = 1500)` |
| Power-button SOS (3 presses within 3 s) | `core/PressPattern.kt` |
| Trip danger rules (off route, late, not moving) | `core/TripWatcher.kt` (the constructor defaults) |
| "Are you OK?" countdown | `safety/SafetyCheckActivity.kt` (30 s) |
| Low-battery text (10%) | `sos/SosService.kt`, the `battery` receiver |
| The SOS text her contacts get ("SOS from ...: I need help.") | `sos/SosService.kt` (around line 257); links are added in `trip/SmsFallback.kt`. Texts to contacts stay in English. |
| Volunteer push radius (1 km) | `supabase/functions/_shared/push.ts`, `RADIUS_M` |
| Rate limit (120 a minute) | `supabase/functions/_shared/relay.ts` |
| Public site text and sections | `site/index.html`; colours in `site/css/site.css` (`--gold`, `--rose` ...); each effect in `site/js/fx/*.js` |
| Contacts' tracking page | `web/track.html`, `web/app.css` |

---

## 5. Change the app UI and see it on the phone

1. Plug in the phone with USB debugging on.
2. Edit the file in VS Code and save it.
3. In VS Code, open **Terminal, Run Task, "App: install and open on phone"**. That runs:
   ```powershell
   cd "F:\Safety Heaven\SafeHeaven"
   ./gradlew.bat :app:installDebug; F:/Android/Sdk/platform-tools/adb.exe shell am start -n lk.safeheaven/.MainActivity
   ```
4. Wait for `BUILD SUCCESSFUL`. The app restarts with your change.

If the build fails, the first error line names the file and line. Common causes are a missing `import`, a missing closing `}`, or a string key that exists in `values/` but not in `values-si/` or `values-ta/`.

**Live on stage:** change only strings or colours. They are the safest edits, and if anything breaks you can undo the file and rebuild.

**Other VS Code tasks:**
- "App: build APK for testers" builds the debug APK.
- "App: build small release APK" builds the release APK.
- "App: run unit tests" runs `:core:test`.
- "Phone: allow SMS for Safe Heaven (USB)" grants the SMS permission without going through Settings.

**Gateway edition** (only on the phone that holds the server's SIM):
```powershell
./gradlew.bat :app:installGateway
```

**The download on the site:** build with `./gradlew.bat :app:assembleRelease`, then copy `app/build/outputs/apk/release/*.apk` to `site/downloads/safe-heaven.apk`. APKs are gitignored on purpose.

---

## 6. Text and languages

Every user-facing string has the same key in three files. Right now each file has 465 keys.

```xml
<!-- values/strings.xml -->
<string name="home_check_idle">Walk-home timer</string>
<!-- values-si/strings.xml and values-ta/strings.xml: same name, translated text -->
```

In Compose you use it as `stringResource(R.string.home_check_idle)`. If you add a key, add it to all three files. `%1$s` is a placeholder and must stay in the translation. Sinhala and Tamil still need a check by a native speaker.

---

## 7. Server: edit, deploy, read logs

Deploy one function after editing it (or after editing anything in `_shared/` that it uses):
```powershell
cd "F:\Safety Heaven\SafeHeaven"
npx supabase functions deploy alerts --project-ref ytivpinepzggxheabuun --use-api --yes
```
If you change a file in `_shared/`, redeploy every function that imports it. For example, `relay.ts` is used by `mesh-relay` and `sms-inbound`, and `push.ts` by `alerts`, `mesh-relay` and `sms-inbound`.

**Logs:** in the Supabase dashboard, open Edge Functions, pick the function, then Logs. Errors there show the line in the `.ts` file.

**Secrets** (set them in the dashboard under Edge Functions, then Secrets, or with `npx supabase secrets set NAME=value --project-ref ...`):
- `MESH_KEY_SECRET`
- `SMS_WEBHOOK_SECRET`
- `FIREBASE_SERVICE_ACCOUNT_B64`
- `RECEIPT_SIGNING_JWK`
- `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM` (optional; only the `notify` function uses them)

Never paste their values into chat, commits or slides.

---

## 8. Database

Open the Supabase dashboard and pick the project. **Table Editor** lets you browse tables, and **SQL Editor** runs queries.

| Table | Holds | Who can read it from the app |
|---|---|---|
| `users` | Name, phone, Bluetooth ID, her packet key (encrypted on the server) | Only that user |
| `trusted_contacts` | Her contacts | Only that user |
| `trips` | Trip Guard trips (status `active`, `arrived`, `cancelled` or `alert`) | Only that user |
| `alerts` | One row per SOS (status `silent`, `active` or `resolved`; source `direct`, `mesh` or `sms`) | Only that user |
| `location_points` | Her trail during an alert (source `gps`, `mesh` or `sms`) | Only that user |
| `evidence_chunks` | Audio and photo pieces with their hash chain; rows can only be added | Only that user |
| `safe_havens` | Pharmacies, police and shops on the map, with opening hours | Signed-in users, verified havens only |
| `haven_alerts` | Which haven was paged for which alert, and whether it accepted | Only the alert owner |
| `alert_responses` | "I'm on my way" from contacts and volunteers | Only the alert owner |
| `mesh_packets` | Every Bluetooth or SMS packet received | Nobody (server only) |
| `relay_attempts` | The rate-limit counter | Nobody (server only) |
| `volunteers` | Volunteer position, last check-in and push token | Nobody (server only) |

**Read-only queries you can run safely:**
```sql
-- Alerts that are still open
select id, status, source, started_at from alerts where status <> 'resolved' order by started_at desc limit 20;

-- The last points of one alert
select recorded_at, source, st_y(location::geometry) lat, st_x(location::geometry) lon
from location_points where alert_id = '<alert id>' order by recorded_at desc limit 20;

-- Volunteers who checked in during the last hour
select count(*) from volunteers where seen_at > now() - interval '1 hour';

-- Haven codes for the dashboard
select name, access_code from safe_havens;
```

**Changing the schema:** add a new file in `supabase/migrations/` named with the next timestamp (for example `20261210000000_what_it_does.sql`). Run it in the SQL Editor, and keep the file so the history stays complete. Never edit a migration that has already been run. Write a new one instead.

**Careful:** `delete` and `update` in the SQL Editor run immediately, with no undo. Run a `select` with the same `where` first.

---

## 9. Websites

- **`site/`** (the new download site): `cd site` then `python -m http.server 8080`, and open http://localhost:8080. Each effect is its own file in `js/fx/` and starts from `js/main.js`. If one effect throws an error, the rest still run. Photos are in `assets/photos/` and are credited in the footer.
- **`web/`** (the tracking page and haven dashboard): this is what runs at safeheavenlk.netlify.app. To update it, drag the `web` folder onto Netlify Drop for that site.

---

## 10. When something breaks

| Symptom | Look at | Usual fix |
|---|---|---|
| SOS sent but nothing on the server | The function logs for `alerts` or `mesh-relay`; Testing tools in the app | Check the phone has data; check `SUPABASE_URL` in `local.properties` |
| A Bluetooth relay returns 404 | `register` | The phone's ID changed. Open the app once with internet so it registers again |
| Phone nearby doesn't relay | That phone: is Bluetooth on, is Location on, does it have the app, and is internet on? | Run the Bluetooth self-test in Testing tools |
| No push to a volunteer | The `volunteers` row has a push token and a recent `seen_at` | Volunteer mode on, notifications allowed, within 1 km |
| SMS shows Failed | "Alerts I sent" | SIM credit or signal; the SMS permission task |
| Two alerts for one SOS | `openAlertFor` in `relay.ts` | Already fixed; if it comes back, check the `started_at` values |
| Build stuck | | `./gradlew.bat --stop`, then build again |

**Testing tools:** open Settings and tap the version line 7 times.

**Phone log:**
```powershell
F:/Android/Sdk/platform-tools/adb.exe logcat --pid=$(F:/Android/Sdk/platform-tools/adb.exe shell pidof lk.safeheaven)
```

---

## 11. Git

- `SafeHeaven/` is the working folder.
- `Safe-Heaven-repo/` is the clone that is pushed to GitHub. Commits c3c3eb6 and 868b8b5 live there.
- To publish work, copy the changed files from `SafeHeaven/` into `Safe-Heaven-repo/` at the same paths, then `git add`, `git commit` and `git push` from `Safe-Heaven-repo/`.
- Never commit `local.properties`, `firebase-admin.json` or `*.apk`. They are already in `.gitignore`.
