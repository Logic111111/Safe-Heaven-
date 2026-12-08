# Safe Heaven: premium redesign + reliable SOS (design)

Date: 2026-11-29. Status: approved in conversation (answers to the 4 questions were the go-ahead).

## Intent

Competition final (top 5). Today the app looks basic and fails at the moments that matter: contacts
never receive the SOS text, an active SOS is forgotten when the app is closed, and the alert has to be
triggered by typing a code. The goal is an app that feels premium, warm and safe for women, and that
behaves like a real safety product on a real phone.

## Goals

1. Premium "Midnight Rose" look across every screen (deep plum, rose, lavender, soft glow).
2. Contacts reliably get a text from her own phone (SIM) when an SOS fires, and again each time she
   triggers it again manually. No automatic repeats.
3. An active SOS (and an active trip, including its alarm state) survives closing / killing the app and
   a reboot. It ends only when she says she is safe.
4. Hardware triggers: power button pressed 3 times fast = silent SOS (works locked / in a bag);
   fingerprint answers "Are you OK?" instead of typing the PIN.
5. Map: planned route + her position + destination on the trip screen; her position on the SOS screen.
6. "DEMO" removed from the UI. Test tools still exist but are hidden.
7. Trip screen: keep "End trip"; add a small button beside it that simulates a wrong route.
8. New screens: **My Vault** (saved evidence, upload status, tamper check) and **Alerts I sent**
   (history with per-contact SMS status), plus an explanation of where helpers see the alert.

## Non-goals

- Safe-haven app or web dashboard (havens remain rows in Supabase `haven_alerts`; explained only).
- Server changes or redeploys. The server's Twilio path stays as is (dry-run).
- Play Store compliance (SEND_SMS and background tricks are fine for a sideloaded APK).
- Automatic periodic SMS updates (explicitly declined).

## Anti-goals

- An attacker must not be able to cancel an SOS from the phone: stopping needs fingerprint or the real PIN.
- No visible panic: the persistent notification stays the bland "Sync running".
- Never page everyone twice because the app restarted (restarts resume the same alert id, no re-text).

## Approaches considered (how SOS + power button are hosted)

| Option | Trade-off |
|---|---|
| **A. SosService becomes an always-on guard (chosen)** | One FGS that listens for power presses and hosts the SOS in-process. No background FGS-start problem when the power trigger fires. Costs a permanent bland notification. |
| B. Separate GuardService that starts SosService | Two services; starting a location FGS from the background on Android 12+ is restricted, so the power trigger could silently fail. |
| C. AccessibilityService / MediaSession volume tricks | Heavy setup for the user, unreliable with screen off, conflicts with music. |

Map: **osmdroid 6.1.20** with standard OpenStreetMap tiles (keyless; identifying User-Agent), colour-
filtered to a dark plum look. Rejected: Google Maps (needs a billing-enabled API key), CARTO dark tiles
(now require an API key), MapLibre (larger native libs, style hosting).

Fingerprint: platform `android.hardware.biometrics.BiometricPrompt` (minSdk 29 has it; no new dependency).
Icons: `androidx.compose.material:material-icons-extended` (version from the existing Compose BOM).

## Design

### SOS / guard (`sos/SosService`)
- Always running once onboarded: started on app open, after onboarding and on boot. FGS type
  location|connectedDevice, falling back to connectedDevice if location type is refused.
- Registers a runtime receiver for SCREEN_ON/SCREEN_OFF. `core/PressPattern` (pure, unit-tested) fires
  on 3 toggles within 3 s, then needs 3 fresh presses. One short vibration confirms.
- `trigger(source)`: not active -> new alert id persisted in Prefs, POST /alerts (existing AlertSender),
  SMS to every contact with a map link, band ACK, partial wake lock, live trail every 15 s.
  Already active -> "send again": fresh SMS + POST with current location; also un-hides a hidden SOS.
- `START_STICKY`; a restart with a persisted alert id resumes without texting again.
- Stop ("I'm safe now"): fingerprint or real PIN -> resolve on server, text "she is safe now", clear Prefs.
  Duress PIN at stop -> UI behaves as stopped (Prefs `sosHidden`), SOS keeps running silently.
- In-app SOS button: press and hold 1.5 s with a progress ring (prevents pocket triggers now that real
  texts go out).

### SMS from the phone (`trip/SmsFallback` generalised)
- Sends to every trusted contact with `sentIntent` -> `SmsSentReceiver` updates the AlertLog entry per
  contact: Sending / Sent / Failed. Missing permission is recorded as failed.
- Used by: SOS start, SOS send-again, SOS safe, Trip Guard alarm (fresh panic only), trip started,
  arrived safely, Taxi Photo "Text the plate". The mesh path no longer texts separately.
- SMS permission becomes required in setup.

### Alert history (`data/AlertLog`)
- JSON file in app storage, newest first, max 100 entries, exposed as a StateFlow.
- Entry: id, kind, time, lat/lon, havens notified (filled when the server answers), contacts with status.

### Persistence and navigation (`MainActivity`)
- Start screen: Onboarding, else SOS screen if an SOS is active and not hidden, else Trip screen if a trip
  is saved, else Home. Opening the app re-starts the guard and resumes a saved trip service.
- System Back returns to Home from sub-screens instead of closing the app.
- TripService restores the panic state machine from Prefs: a trip killed during a check or an alarm
  resumes as SILENT_PANIC with the same alert id (evidence chain continues; plate photo not re-added; no
  re-text). Microphone FGS type is dropped if Android refuses it on a background restart.

### Fingerprint
- Safety check: opens the fingerprint prompt automatically; success = Real PIN path (same 1.8 s
  "Cancelling..." timing). "Use PIN" (prompt's negative button or any error) shows the existing PIN pad,
  where Real / Duress work as before. No answer in 30 s = alarm, unchanged.

### Map (`ui/components/SafeMap`)
- osmdroid MapView in Compose: rose route polyline, rose "me" dot, lavender destination dot,
  OSM attribution overlay, dark plum colour filter, fit-to-route on first layout, follow "me" on SOS.

### Screens
- **Theme**: tokens renamed to meaning (Rose, RoseDeep, Lavender, Mint, Gold...), plum gradient
  background, 24 dp glass cards, pill buttons, launcher icon recoloured.
- **Home**: time-of-day greeting + name, "Protected" status (power button ready), big hold-for-SOS orb,
  "SOS active" banner when running, 2x2 tiles (Trip Guard, Black Box, Taxi Photo, My Vault), rows for
  Alerts I sent and Wristband, trusted-circle avatars, permission warnings.
- **SOS active**: rose gradient, pulsing rings, elapsed time, per-contact SMS status, havens alerted,
  live map, "Send again", "I'm safe now".
- **Trip active**: map on top, trip card, "End trip" + small "Test alert" button.
- **My Vault**: add files from phone (moved from Home), cases newest first with label, item count,
  "x of y in cloud", local chain verification ("Tamper check passed" / "Changed at item n"), item list
  with short hash and server receipt time, "Upload now".
- **Alerts I sent**: history list + "Who sees your alert" card (contacts: SMS with map link; safe
  havens: cloud alert with live location; nearby Safe Heaven phones: Bluetooth relay when offline).
- **Settings**: duress disguise, about/version. Tapping the version 7 times reveals Testing tools
  (test mode = 9999 duress PIN allowed, gateway phone, route replay, simulate wristband press, BT test,
  telemetry).
- **Onboarding**: restyled, Demo toggle removed, SMS required, mentions power x3 and fingerprint.

## Left to the builder
- Exact spacing, copy and animation curves within the palette above.
- Case labels are written by each capture path (Black Box, Taxi Photo, Added from phone, Trip alarm).

## Calls made without asking (check these)
- Contacts also get an "I'm safe now" text when the SOS is stopped.
- SOS hold-to-send (1.5 s) instead of a single tap.
- Duress PIN on SOS stop fakes the stop.
- Phone-side texts replace the app's calls to the server `notify` function, so a later Twilio setup
  would not double-text trip start / arrival. The server `alerts` function would still text via Twilio
  if configured.
- One short vibration confirms the power-button SOS.
