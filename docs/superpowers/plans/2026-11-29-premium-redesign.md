# Premium Redesign + Reliable SOS Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Midnight Rose redesign, phone-sent SMS with per-contact status, power x3 SOS, fingerprint check, SOS/trip persistence, route map, My Vault and Alerts screens, no "DEMO".

**Architecture:** `SosService` becomes an always-on guard FGS that listens for SCREEN_ON/OFF toggles (`core/PressPattern`) and hosts the SOS in-process. All contact texts go out through `SmsFallback` from the phone SIM and are tracked in `data/AlertLog`. Compose screens share a new token set and components; osmdroid renders maps.

**Tech Stack:** Kotlin 2.0.21, Compose BOM 2024.09.00, AGP 8.5.2, minSdk 29 / target 34, osmdroid 6.1.20, platform BiometricPrompt, material-icons-extended (BOM version).

**Spec:** `docs/superpowers/specs/2026-11-29-premium-redesign-design.md`

## Global Constraints

- No commits or pushes unless the user asks; never add Claude co-author lines.
- No server changes or redeploys.
- Persistent notifications stay `Notifications.sync` ("Sync running").
- Palette: bg `#170F1F`, rose `#F2789F`, lavender `#B9A3F5`, text `#FBEFF4`.
- Power trigger: 3 screen toggles within 3000 ms.
- SOS button: hold 1500 ms.
- SMS: at SOS start and on every manual re-trigger, plus "safe now" on stop. No timed repeats.
- No user-visible "Demo"/"DEMO" text. Testing tools appear after 7 taps on the version label.

## Review Focus

1. **App killed during an active SOS:** reopening shows the SOS screen, and contacts are not texted a second time for the same alert. Manual test in Task 11.
2. **Power x3 while an SOS is already active:** sends again on the same alert id, never a new alert. Covered by the `SosService.trigger` branch and the manual test.
3. **No SIM or SMS permission denied:** each contact shows "Failed", and the cloud alert still goes out. Manual test.
4. **Fingerprint unavailable or the prompt errors over the lock screen:** the PIN pad appears; the check never hangs. Manual test.
5. **Normal screen on/off use must not fire an SOS:** 2 toggles, or 3 spread over more than 3 s, do nothing. `PressPatternTest`.

---

### Task 1: Pure logic in core (PressPattern, chain verification)

**Files:**
- Create: `core/src/main/kotlin/lk/safeheaven/core/PressPattern.kt`
- Modify: `core/src/main/kotlin/lk/safeheaven/core/EvidenceChain.kt`
- Test: `core/src/test/kotlin/lk/safeheaven/core/PressPatternTest.kt`, `EvidenceChainTest.kt`

**Interfaces:**
- Produces `class PressPattern(presses: Int = 3, windowMs: Long = 3_000) { fun onPress(tMs: Long): Boolean }`. It returns true exactly once per completed pattern, then clears its history.
- Produces `data class ChainItem(val seq: Int, val bytes: ByteArray, val tsMs: Long, val lat: Double, val lon: Double, val sha256: String, val prev: String?)`.
- Produces `fun EvidenceChain.firstBroken(items: List<ChainItem>, caseId: String): Int?`. It returns null when the chain is intact, otherwise the seq of the first bad item. An item is bad if its hash is wrong, its prev link doesn't match, or its seq is out of order.

- [ ] Write the tests:
  - `three presses inside window fire`: 0, 900, 1800 → the third returns true.
  - `two presses do not fire`.
  - `spread presses do not fire`: 0, 2000, 4000 → all false.
  - `needs fresh presses after firing`: presses at 0, 500, 1000 fire; a 4th press at 1200 returns false.
  - `intact chain returns null`.
  - `tampered bytes at seq 2 returns 2`.
  - `wrong prev link returns that seq`.
- [ ] Run `./gradlew :core:test`. Expected: FAIL (unresolved references).
- [ ] Implement both pieces. PressPattern is a sliding window over an ArrayDeque.
- [ ] Run `./gradlew :core:test`. Expected: all pass.

### Task 2: Theme, components, icon

**Files:**
- Modify: `ui/theme/Theme.kt`, `ui/components/Common.kt`, `res/values/colors.xml`, `res/values/themes.xml`, `res/drawable/ic_launcher_foreground.xml`, `app/build.gradle.kts` (icons-extended, osmdroid)
- Create: `ui/components/Premium.kt`
- Modify (token renames): every `Sh.Teal` / `Sh.TealDeep` / `Sh.Purple` / `Sh.Amber` user in the `ui/` and `safety/` packages

**Interfaces:**
- Produces tokens `Sh.Ink, Surface, SurfaceHigh, Outline, Rose, RoseDeep, Lavender, Mint, Gold, Bone, Muted, Danger` and `Sh.background: Brush`.
- Produces components:
  - `GlassCard(modifier, onClick: (() -> Unit)? = null, content)`
  - `ScreenHeader(title, subtitle: String? = null, onBack: (() -> Unit)? = null)`
  - `FeatureTile(icon: ImageVector, title, subtitle, accent: Color, modifier, onClick)`
  - `SosHoldButton(holdMs: Long = 1500, label: String, sublabel: String, onTriggered: () -> Unit)`
  - `PulseRings(color: Color, modifier)`
  - `Avatar(name: String, color: Color)`
- Keeps `PrimaryButton`, `GhostButton`, `ToggleRow`, `StatusPill` and `ShCard`, with existing signatures (restyled: pill shape, rose default).

- [ ] Add `implementation("androidx.compose.material:material-icons-extended")` and `implementation("org.osmdroid:osmdroid-android:6.1.20")`.
- [ ] Rename the tokens and update the files that use them. Set the window background, status bar and navigation bar to `#170F1F`. Recolour the launcher icon to rose/lavender on plum.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: BUILD SUCCESSFUL.

### Task 3: SMS with per-contact status + AlertLog

**Files:**
- Create: `data/AlertLog.kt`, `trip/SmsSentReceiver.kt`
- Modify: `trip/SmsFallback.kt`, `AndroidManifest.xml` (receiver, not exported)

**Interfaces:**
- Produces:
  - `object AlertLog { val entries: StateFlow<List<Entry>>; fun init(ctx); fun add(ctx, kind: String, lat: Double?, lon: Double?, contacts: List<Contact>): String; fun setContact(ctx, id, phone, status: String); fun setHavens(ctx, id, n: Int) }`
  - `data class Entry(id, kind, timeMs, lat, lon, havens: Int?, contacts: List<ContactStatus>)`
  - `data class ContactStatus(name, phone, status)`. Status is "Sending…", "Sent", or a string starting "Failed".
- Produces `SmsFallback.text(context, kind: String, body: String, lat: Double?, lon: Double?): String`. It creates the log entry, sends to `Prefs.contacts`, and returns the entry id.
  - Every part carries a sentIntent to `SmsSentReceiver` with extras `log_id` and `phone`.
  - Once a contact is marked Failed it stays Failed, even if a later part reports success.
- Produces `SmsFallback.mapLink(lat, lon): String`.
- Storage: `filesDir/alerts.json`, keeping at most 100 entries, newest first. `init` is called from `SafeHeavenApp.onCreate`.

- [ ] Implement it. A missing SEND_SMS permission sets every contact to "Failed: SMS permission off".
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 4: SosService guard, power trigger, persistence

**Files:**
- Modify: `sos/SosService.kt`, `trip/AlertSender.kt`, `band/BandService.kt`, `mesh/BootReceiver.kt`, `data/Prefs.kt`

**Interfaces:**
- Consumes `PressPattern` and `SmsFallback.text`.
- Produces Prefs fields: `sosAlertId: String?`, `sosStartMs: Long`, `sosHidden: Boolean`.
- Produces on `SosService.Companion`:
  - `guard(ctx)` starts the idle guard.
  - `trigger(ctx, source: String)` runs in-process if the service is running, otherwise via ACTION_TRIGGER.
  - `stop(ctx, hidden: Boolean)`: hidden = duress, so the SOS keeps running.
  - `status: StateFlow<String?>` is null when there is no visible SOS.
  - `startedAt: StateFlow<Long>`.
  - `lastLogId: StateFlow<String?>`.
- Changes `AlertSender`: `startMesh` no longer texts. Add `onDelivered` havens reporting into AlertLog via `logId`.

- [ ] Guard mode:
  - Start foreground with `location|connectedDevice`. If that throws, fall back to `connectedDevice`.
  - Register a SCREEN_ON/OFF receiver feeding `PressPattern`. A match vibrates once (120 ms) and calls `trigger("power")`.
  - Return START_STICKY.
- [ ] Trigger, first time:
  1. Persist a new alert id and the start time.
  2. Acquire a partial wake lock.
  3. Collect location.
  4. Get a fix with `LocationHub.lastKnown`, then text: `"SOS from <name>: I need help. My location: <link>"`.
  5. Deliver via AlertSender, with the mesh as fallback.
- [ ] Trigger while active:
  - Text `"<name> sent her SOS again. Current location: <link>"`, then `post("direct")`, then `BandService.send(ACK)`.
  - Clear `sosHidden`.
- [ ] Restart with a persisted id: resume on the same id with no text.
- [ ] `stop(hidden = false)`:
  - Text `"<name> is safe now."`, then resolve.
  - Clear the prefs and release the wake lock. The service stays in guard mode.
- [ ] `stop(hidden = true)`: set `sosHidden` only.
- [ ] Update callers:
  - `BandService.pressed` calls `SosService.trigger(ctx, "band")`.
  - `BootReceiver` calls `SosService.guard` (runCatching) when onboarded.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 5: Fingerprint

**Files:**
- Create: `safety/Biometric.kt`, `ui/components/VerifySheet.kt`
- Modify: `safety/SafetyCheckActivity.kt`, `AndroidManifest.xml` (`USE_BIOMETRIC`)

**Interfaces:**
- Produces `Biometric.available(ctx): Boolean`.
  - API 30+: `canAuthenticate(BIOMETRIC_WEAK) == SUCCESS`.
  - API 29: `canAuthenticate()`.
- Produces `Biometric.prompt(ctx, title, subtitle, onSuccess: () -> Unit, onFallback: () -> Unit)`.
  - The negative button reads "Use PIN".
  - Any error calls `onFallback`.
- Produces `@Composable VerifySheet(title: String, onResult: (PinVault.Match) -> Unit, onDismiss: () -> Unit)`.
  - It tries the fingerprint first; success gives `REAL`.
  - On fallback it shows the PIN pad and checks the entry through `PinVerifier`.

- [ ] SafetyCheckActivity:
  - Entering ENTRY phase auto-prompts once if `Biometric.available`.
  - Success runs the same path as a REAL PIN: send `RealPinEntered`, wait `CANCEL_MS`, then show REAL_DONE.
  - The PIN pad stays visible below a "Use fingerprint" button.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 6: Trip persistence + trip SMS

**Files:**
- Modify: `trip/TripService.kt`, `trip/PanicController.kt`, `ui/screens/TripSetupScreen.kt`, `ui/screens/TaxiPhotoScreen.kt`

**Interfaces:**
- Produces `TripService.resume(ctx)`, which starts the FGS if `prefs.activeTripJson != null`.
- Produces `PanicController.onEnterSilentPanic(session, resumed: Boolean = false)`.

- [ ] Restore the machine from `prefs.panicStateName`:
  - SAFETY_CHECK, SILENT_PANIC, ALERT_SENT or MESH_MODE → initial state `SILENT_PANIC`, then `panic.onEnterSilentPanic(s, resumed = true)` after the session loads.
  - Anything else → resume normally.
- [ ] `enterForeground`: if `startForeground` with the microphone type throws, retry without it.
- [ ] `onEnterSilentPanic`:
  - Add the plate photo only when `store.counts().first == 0`.
  - When not resumed, text `"SAFE HEAVEN ALERT: <name> may be in danger. Vehicle <plate>. Location: <link>"` (kind "Trip alarm").
- [ ] Replace the `notifyContacts` calls with `SmsFallback.text`:
  - Trip start: kind "Trip started", text `"<name> started a trip in vehicle <plate>. <link>"`.
  - Arrival: kind "Arrived safely", text `"<name> arrived safely."`.
  - Taxi Photo: kind "Taxi plate", text `"<name> is getting into vehicle <plate>. <link>"`.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 7: SafeMap

**Files:**
- Create: `ui/components/SafeMap.kt`
- Modify: `SafeHeavenApp.kt`, for the osmdroid Configuration (user agent = package name; base path and tile cache under `cacheDir/osm`)

**Interfaces:**
- Produces `@Composable SafeMap(modifier, route: List<LatLng> = emptyList(), me: LatLng?, destination: LatLng? = null, follow: Boolean = false)`.

- [ ] MapView setup:
  - MAPNIK tiles, multitouch on, zoom buttons hidden.
  - Colour filter: desaturate, invert, then scale toward plum. Set the loading background to `Sh.Surface`.
  - `CopyrightOverlay`.
- [ ] Overlays:
  - Route polyline in rose, 10 px wide.
  - Marker dots built from `GradientDrawable`: "me" in rose, destination in lavender.
- [ ] Viewport:
  - On first layout, fit to the bounding box of the route + me + destination, with a 60 px border.
  - When `follow` is set, recentre on `me`.
- [ ] Lifecycle: tie onResume/onPause to the lifecycle owner, and call onDetach on dispose.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 8: Navigation, Home, SOS screen, Trip screen

**Files:**
- Modify: `MainActivity.kt`, `ui/screens/HomeScreen.kt`, `ui/screens/TripActiveScreen.kt`
- Create: `ui/screens/SosActiveScreen.kt`

**Interfaces:**
- Consumes the Task 2 components, `SosService` (Task 4), `VerifySheet` (Task 5) and `SafeMap` (Task 7).
- Screens: ONBOARDING, HOME, SOS, TRIP_SETUP, TRIP_ACTIVE, TAXI_PHOTO, VAULT, ALERTS, SETTINGS.

- [ ] Root:
  - Start screen: ONBOARDING, else SOS (`sosAlertId != null && !sosHidden`), else TRIP_ACTIVE (`activeTripJson != null`), else HOME.
  - When onboarded: `SosService.guard` + `TripService.resume`.
  - Navigate to SOS when `SosService.status` becomes non-null.
  - `BackHandler` returns to HOME on every non-HOME screen.
- [ ] Home:
  - Greeting ("Good morning/afternoon/evening, <first name>") and the protected chip.
  - `SosHoldButton`, or an SOS-active banner when one is running.
  - 2x2 tiles: Trip Guard, Black Box (start/stop inline), Taxi Photo, My Vault.
  - Rows: Alerts I sent, Wristband card (restyled, no demo button).
  - Trusted circle avatars and permission warnings.
- [ ] SosActiveScreen:
  - `PulseRings`, then "Your SOS is active", elapsed mm:ss and the status line.
  - Per-contact chips from the `AlertLog` entry `lastLogId`.
  - `SafeMap(me, follow = true)`.
  - "Send again" calls `trigger("manual")`.
  - "I'm safe now" opens `VerifySheet`: REAL → `stop(false)`; DURESS → `stop(true)`, then go to HOME.
- [ ] TripActiveScreen:
  - `SafeMap(route, me, destination)`, then the trip card.
  - A row with `GhostButton("End trip")` (weight 1) and a small `OutlinedButton("Test alert")`, which sends `AnomalyDetected(OFF_ROUTE)`.
  - Remove the stage controls card.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 9: My Vault + Alerts I sent

**Files:**
- Create: `ui/screens/VaultScreen.kt`, `ui/screens/AlertsScreen.kt`
- Modify: `blackbox/EvidenceStore.kt` (label, items, verify, cases); BlackBoxService, TaxiPhotoScreen and PanicController pass labels

**Interfaces:**
- Consumes `EvidenceChain.firstBroken`.
- Produces from `EvidenceStore`:
  - Constructor `(context, caseId, vault = false, label: String? = null)`. It writes `.label` if one is given and not already present.
  - `val label: String`. Defaults are "Trip alarm" for non-vault cases and "Evidence" for vault cases.
  - `fun items(): List<JSONObject>`
  - `suspend fun verify(): Int?`
  - `fun createdMs(): Long`
  - `companion fun cases(ctx): List<EvidenceStore>`, newest first.
- Case labels: "Black Box recording", "Taxi photo", "Added from phone", "Trip alarm".

- [ ] VaultScreen:
  - "Add evidence from phone": the picker plus `secureFiles` moved from Home, labelled "Added from phone".
  - Case cards, each with: label, date, "n of m in the cloud", the tamper check result, an expandable item list (kind, time, size, first 12 hex characters of the hash, server time), and "Upload now" (`flushPending`).
- [ ] AlertsScreen: the entries list and the "Who sees your alert" card (copy from the spec).
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 10: Settings, Onboarding, Taxi/Setup restyle, copy

**Files:**
- Modify: `ui/screens/SettingsScreen.kt`, `ui/screens/OnboardingScreen.kt`, `ui/screens/TripSetupScreen.kt`, `ui/screens/TaxiPhotoScreen.kt`, `ui/Perms.kt`, `README.md`

- [ ] Settings:
  - Duress disguise card and an About card with the version label. Seven taps set `prefs.demoMode = true` and show "Testing tools".
  - Testing tools contains: test mode, gateway, route replay, simulate wristband press, BT test, telemetry, and "Hide testing tools".
- [ ] Onboarding:
  - Progress dots; remove the Demo toggle; SMS becomes required in `Perms.tripReady`, with the copy changed.
  - The welcome step mentions power x3 and fingerprint.
- [ ] Copy: rename "demo GPX" to "test route". Grep `-i "demo"` across `ui/` strings; no visible hits should remain.
- [ ] README: update the feature table and the testing steps.
- [ ] Run `./gradlew :app:compileDebugKotlin`. Expected: success.

### Task 11: Verify

- [ ] Run `./gradlew :core:test :app:assembleDebug :app:lintDebug`. Expected: tests pass, the APK builds, and the only lint errors are the 3 known `FakeShutdownActivity` RestrictedApi ones.
- [ ] Write the phone test steps covering the Review Focus items 1 to 4, to hand to the user.
