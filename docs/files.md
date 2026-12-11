# Every file in Safe Heaven, explained

This guide explains every file in `F:\Safety Heaven\SafeHeaven`, one or two lines each, grouped by folder.
**(start here)** marks the files worth reading first.
For the big picture and the commands, see [handbook.md](handbook.md).

Not listed:
- generated folders that Gradle rebuilds by itself: `build/`, `.gradle/`, `.kotlin/` and `supabase/.temp/`;
- the `.git/` folder.

---

## Project root

| File | What it is |
|---|---|
| `README.md` | Feature list, setup steps and how to put the web pages online. |
| `settings.gradle.kts` | Says the project has two modules, `core` and `app`, and where libraries come from. |
| `build.gradle.kts` | The plugin versions for the whole project: Android Gradle Plugin 8.5.2, Kotlin 2.0.21 and Google Services 4.4.2. |
| `gradle.properties` | Build settings, such as giving Gradle 3 GB of memory. |
| `gradlew`, `gradlew.bat` | The Gradle launcher, for Mac/Linux and for Windows. You run `./gradlew.bat ...`. |
| `gradle/wrapper/gradle-wrapper.properties` | Pins Gradle 8.9 and tells the launcher where to download it. |
| `gradle/wrapper/gradle-wrapper.jar` | The small program behind `gradlew`. Never edit it. |
| `local.properties` | **Secret, not in git.** Holds the Supabase URL and key, the tracking page URL, the SMS gateway number and the Android SDK path. The app reads these at build time. |
| `local.properties.example` | An empty template of the file above, for a new computer. |
| `firebase-admin.json` | **Secret, not in git.** The Firebase service-account key the server uses to send pushes. It has already been uploaded to Supabase as `FIREBASE_SERVICE_ACCOUNT_B64`. |
| `.gitignore` | Files git must never commit: build output, secrets and APKs. |
| `.github/workflows/android.yml` | GitHub Actions. On every push it runs the `core` tests and builds the debug APK. |

---

## `core/`: the logic, with no Android code

Plain Kotlin, so it runs and is tested on any computer. The app calls into it.

| File | What it does |
|---|---|
| `core/build.gradle.kts` | Builds `core` as a plain Java 17 library and runs its tests with JUnit. |
| `Geo.kt` | The basic types: `LatLng` (a point), `Fix` (one GPS reading), distance in metres, and reading Google's encoded route lines. |
| `MeshPacket.kt` **(start here)** | The 27-byte Bluetooth SOS packet: its layout, AES-128-CTR encryption, the HMAC signature, and the delivery receipt (ACK). |
| `PanicStateMachine.kt` **(start here)** | The six trip states (IDLE, TRIP_ACTIVE, SAFETY_CHECK, SILENT_PANIC, ALERT_SENT, MESH_MODE) and what moves between them. |
| `TripWatcher.kt` | The three danger rules on a trip: off route 3 times, 50% past arrival time, not moving for 5 minutes. Also arrival within 150 m, and after she answers a late check, 5 more minutes before asking again. |
| `PinVault.kt` | Hashes the Real PIN and the Duress PIN (salted PBKDF2) and checks them in exactly the same time, so nobody can tell which one was typed. |
| `EvidenceChain.kt` | The tamper-proof chain: each audio or photo piece is hashed together with the one before it. |
| `ReceiptSignature.kt` | Checks the server's ECDSA signature on each evidence receipt. |
| `PlateNormalizer.kt` | Turns raw OCR text into a valid Sri Lankan plate, fixing O/0, I/1 and B/8 mix-ups. |
| `PressPattern.kt` | Power-button SOS: 3 presses within 3 seconds fires it, once. |
| `SmsRelayCode.kt` | Packs two Bluetooth packets into one SMS (`SH1:<code>:<code>`) for the server's SMS number, and unpacks them. |
| `SmsRetry.kt` | When to resend a failed text: 30 s, then 1, 2, 4 and 8 minutes, then every 10 minutes, up to a limit. |
| `FixFilter.kt` | Throws away bad GPS readings: vague cell-tower guesses and impossible jumps. |
| `FixSmoother.kt` | Holds her position steady while she stands still (GPS drifts a few metres). |
| `Navigator.kt` | Works out where she is along the route and what the next turn is. |
| `ArrivalCheck.kt` | The manual "I've arrived" button: only accepted if a fresh, accurate GPS reading is within 150 m. |

**Tests** (`core/src/test/kotlin/lk/safeheaven/core/`): each file tests the file with the same name. The counts are:

| Test file | Tests |
|---|---|
| `PanicStateMachineTest` | 16 |
| `MeshPacketTest` | 15 |
| `PlateNormalizerTest` | 15 |
| `PinVaultTest` | 9 |
| `TripWatcherTest` | 7 |
| `EvidenceChainTest` | 6 |
| `NavigatorTest` | 6 |
| `SmsRetryTest` | 6 |
| `ArrivalCheckTest` | 5 |
| `FixFilterTest` | 5 |
| `FixSmootherTest` | 4 |
| `PressPatternTest` | 4 |
| `ReceiptSignatureTest` | 4 |
| `GeoTest` | 3 |
| `SmsRelayCodeTest` | 3 |

That is 108 tests in total. Run them with the VS Code task "App: run unit tests".

---

## `app/`: the Android app

### Build and setup files

| File | What it is |
|---|---|
| `app/build.gradle.kts` **(start here)** | The app's build: SDK versions (min 29, target 34), libraries, the values copied from `local.properties`, and the three editions (debug, release, gateway). |
| `app/google-services.json` | Firebase settings for push notifications. It is safe to commit because it has no secret in it. |
| `app/proguard-rules.pro` | What the release build must keep when it shrinks the code. |
| `app/src/main/AndroidManifest.xml` **(start here)** | Lists every screen, service and receiver, and every permission (location, Bluetooth, SMS, microphone and more). |
| `app/src/gateway/AndroidManifest.xml` | Added only in the gateway edition: permission to receive SMS, plus the `SmsGatewayReceiver`. |
| `app/src/main/assets/demo_route.gpx` | A recorded drive from Galle Face to Bambalapitiya, used to demo a trip without moving. |
| `app/src/main/assets/demo_deviation.gpx` | The same demo, but the car leaves the route (triggers "off route"). |
| `app/src/main/assets/demo_stationary.gpx` | The same demo, but the car stops for a long time (triggers "not moving"). |

### Entry points (`app/src/main/java/lk/safeheaven/`)

| File | What it does |
|---|---|
| `SafeHeavenApp.kt` | Runs once when the app process starts. It sets the language, map settings and the reconnect listener, and starts the Bluetooth relay scanner, so every phone helps strangers. |
| `MainActivity.kt` **(start here)** | The one Activity. It picks which screen to show (13 screens, listed in `enum class Screen`). It always comes back to an active SOS or trip, and opens the SOS screen when the power button or wristband fires one. |

### `sos/`: the SOS itself

| File | What it does |
|---|---|
| `SosService.kt` **(start here)** | The SOS engine. It runs in the background and survives the app closing or the phone rebooting. It texts her contacts, sends her live trail, falls back to Bluetooth, watches the power button, and sends the low-battery text at 10%. The SOS text is built around line 257. |
| `Alarms.kt` | Exact alarms that fire even in deep sleep. Used by the check-in timer ("check on me in N minutes"). |
| `Volunteer.kt` | Volunteer mode: checks in with the server (every 30 s with the screen on, 3 minutes with it off) and lists SOS alerts within 1 km. |
| `PushService.kt` | Receives the "SOS nearby" push from Firebase and shows the alert. |
| `Help.kt` | Small data types: who is coming to help, a nearby SOS, a nearby haven. |
| `Siren.kt` | A loud siren on full volume, with the torch flashing once a second. |
| `Emergency.kt` | Sri Lanka's emergency numbers (Police 119, women's helpline 1938) and calling them. |

### `trip/`: Trip Guard, and sending alerts

| File | What it does |
|---|---|
| `TripService.kt` **(start here for trips)** | The background service for a trip. It reads GPS, runs `TripWatcher`, shows "Are you OK?", and keeps a neutral notification so an alarm never shows on screen. |
| `AlertSender.kt` **(start here for delivery)** | Delivers one alert. It posts to the server every 5 s with only the new trail points. If the internet fails, it switches to Bluetooth and SMS and retries the internet every 15 s. The SOS and trips both use it. |
| `PanicController.kt` | What happens when a trip turns into a silent alarm: starts `AlertSender`, the audio recording and the evidence chain. |
| `SmsFallback.kt` | Texts every contact from her own SIM, adds the map and tracking links, and resends failed texts. |
| `SmsSentReceiver.kt` | Hears back from the phone network whether each text was sent or delivered, and updates "Alerts I sent". |
| `LocationHub.kt` | The single source of GPS for the whole app, every 5 s. A demo GPX replay feeds into the same place. |
| `TripSession.kt` | The data of one trip: destination, route, arrival time, plate. |
| `TripBus.kt` | Lets the screens and the trip service talk to each other. It also holds the debug log shown in Testing tools. |
| `Notifications.kt` | Every notification: the trip progress, "Are you OK?", the fake incoming call, the check-in prompt, "SOS nearby". |
| `NavDisplay.kt` | Turn text, distances, arrival time and a small route picture for the trip screen and its notification. |
| `Gpx.kt` | Reads `.gpx` route files. |
| `ReplayController.kt` | Plays a demo GPX route as if she were driving it (for stage demos). |

### `mesh/`: the Bluetooth network

| File | What it does |
|---|---|
| `MeshBroadcaster.kt` | On her phone during an offline SOS: makes a new signed packet every second, alternating location and plate. |
| `MeshAdvertiser.kt` | Sends those packets over Bluetooth, on normal Bluetooth and on long-range Bluetooth (Coded PHY) where the phone supports it. |
| `MeshScanner.kt` | On every phone: a low-power background scan that wakes the app only for Safe Heaven packets, even with the screen off. |
| `MeshScanReceiver.kt` **(start here for Bluetooth)** | Gets woken for each packet heard. With internet, it uploads the packet to `mesh-relay` and broadcasts the receipt back. Without internet, it passes the packet on (up to 5 hops) and keeps it to upload later. |
| `MeshAcks.kt` | On her phone: notices a valid receipt for her current SOS and marks it "delivered". |
| `SeenCache.kt` | Remembers packets for 10 minutes so they don't bounce around forever. |
| `SmsGatewayReceiver.kt` | Gateway edition only: receives `SH1:` SOS texts and forwards their packets to `mesh-relay`, marked as SMS. |
| `BootReceiver.kt` | After a reboot or an app update, it restarts the relay scanner and the wristband link. |
| `BluetoothSelfTest.kt` | A one-off check that this phone can broadcast over Bluetooth. Used in onboarding and Testing tools. |

### `net/`: talking to the internet

| File | What it does |
|---|---|
| `SupabaseApi.kt` **(start here for server calls)** | Every call to the server: sign-in, register, alerts, evidence upload, volunteer, mesh relay, restore. Each call has its own timeout. |
| `Reconnect.kt` | Fires the moment the internet or phone signal comes back, so waiting SOS work goes out at once. |
| `RouteClient.kt` | Gets a driving route, arrival time and turns from OSRM, a free routing service with no API key. |

### `data/`: what is stored on the phone

| File | What it does |
|---|---|
| `Prefs.kt` | All settings: profile, contacts, PIN hashes, volunteer on/off, gateway number, Bluetooth ID, demo switches. |
| `KeyVault.kt` | Creates her Bluetooth packet keys and locks them with the Android Keystore. |
| `AlertLog.kt` | The history behind "Alerts I sent": every alert, each contact's text result, and the queue of texts to resend. |

### `blackbox/`: evidence

| File | What it does |
|---|---|
| `BlackBoxService.kt` | Records audio in 5-second pieces and uploads each one when it is ready. |
| `AudioChunker.kt` | The recorder itself: 5-second AAC files with no gap between them. |
| `EvidenceStore.kt` | The offline evidence queue. It builds the hash chain, uploads in order, keeps the signed receipts, and includes the tamper demo. |
| `CloudCopy.kt` | Downloads her evidence from the cloud into Downloads/SafeHeaven, checking every file against its chain. A recovery code restores her data on a new phone. |

### `safety/`: screens that work over the lock screen

| File | What it does |
|---|---|
| `SafetyCheckActivity.kt` | The "Are you OK?" screen with a 30-second countdown. Fingerprint or Real PIN means OK. The Duress PIN, or no answer, starts a silent alarm. |
| `FakeShutdownActivity.kt` | A fake "phone is off" black screen while the alarm keeps running. To exit, hold both volume buttons for 5 s and enter the Real PIN. |
| `FakeCallActivity.kt` | A believable incoming-call screen with her real ringtone, to get out of a bad situation. |
| `Biometric.kt` | Shows the phone's own fingerprint or face prompt, with the PIN pad as a fallback. |
| `PinVerifier.kt` | Checks a typed PIN against both stored PINs, on the phone only. |
| `RouteMatcher.kt` | Answers "Is she within 150 m of the route?" |

### `band/` and `ocr/`

| File | What it does |
|---|---|
| `band/BandService.kt` | Keeps the SafeBand wristband connected. Holding its button sends an SOS, and the phone buzzes the band for alerts and confirmations. |
| `ocr/PlateScanner.kt` | Reads the plate from a photo, on the phone, with ML Kit. |
| `ocr/ImageUtil.kt` | Turns and crops the camera photo to the plate area. |

### `ui/`: everything on screen

| File | What it does |
|---|---|
| `ui/theme/Theme.kt` **(start here for the look)** | All app colours in the `Sh` object ("Midnight Rose": plum, rose, lavender), plus the background gradients. |
| `ui/theme/Type.kt` | Fonts and text sizes: Outfit and Montserrat for headings, Inter for body text. |
| `ui/Lang.kt` | Switches the language between English, Sinhala, Tamil and the phone's default. |
| `ui/Perms.kt` | Which permissions are asked for, and when. |
| `ui/components/Premium.kt` | The main building blocks: `GlassCard`, `ScreenHeader`, `FeatureTile`, `PulseRings`, and `SosHoldButton` (hold for 1.5 s). |
| `ui/components/Common.kt` | Basic pieces: `ShCard`, `PrimaryButton`, `GhostButton`, `ToggleRow`, `StatusPill`. |
| `ui/components/PinPad.kt` | The number pad. Real and Duress PINs look and feel identical on it. |
| `ui/components/VerifySheet.kt` | "Prove it's you": fingerprint first, PIN pad always available. |
| `ui/components/SafeMap.kt` | The OpenStreetMap map (no API key): route, her dot, destination, havens. It works offline once the area has been seen. |

**Screens** (`ui/screens/`), one per screen:

| File | Screen |
|---|---|
| `OnboardingScreen.kt` | First run, in this order: welcome, profile, contacts, PINs, permissions, volunteer choice, Bluetooth test. |
| `HomeScreen.kt` **(start here)** | The main screen: SOS orb, tiles for every feature, Black Box status. |
| `SosActiveScreen.kt` | The red SOS screen: who is coming, who was texted, nearest havens, 119/1938, siren. It also warns her if Bluetooth is off. |
| `TripSetupScreen.kt` | Plan a trip: destination, route, plate photo, start. |
| `TripActiveScreen.kt` | The live trip map with turn-by-turn directions. Neutral on purpose, so an alarm never shows. |
| `TaxiPhotoScreen.kt` | Scan a plate. The photo goes into the vault, and she can text the plate to her contacts. |
| `CheckInScreen.kt` | "Check on me in N minutes." If she doesn't confirm in time, the SOS goes out. |
| `VaultScreen.kt` | My Vault: every captured case, its upload status, and the tamper check. |
| `AlertsScreen.kt` | Alerts I sent: each alert and each contact's text result, plus "who sees your alert". |
| `CloudScreen.kt` | Cloud copy and the recovery code. The Duress PIN opens it empty. |
| `HelperScreen.kt` | The volunteer's view of a nearby SOS: where she is, "I'm on my way", directions. |
| `FakeCallScreen.kt` | Sets up a fake call, now or after a delay. |
| `SettingsScreen.kt` | Settings, including the offline SMS card (`GatewayCard`: where this phone texts its SOS). Tap the version line 7 times for Testing tools (the debug log, Bluetooth test, demo switches). |

### `app/src/main/res/`: resources

| File | What it is |
|---|---|
| `values/strings.xml` **(start here for text)** | Every English piece of text the user sees (465 of them). |
| `values-si/strings.xml` | The same keys in Sinhala. |
| `values-ta/strings.xml` | The same keys in Tamil. |
| `values/colors.xml` | The few colours Android needs outside Compose, such as the icon background. |
| `values/themes.xml` | The Android window theme: dark, with no title bar. |
| `values-v31/themes.xml` | The splash screen for Android 12 and newer. |
| `xml/locales_config.xml` | Tells Android 13+ that the app offers English, Sinhala and Tamil. |
| `mipmap-anydpi-v26/ic_launcher.xml` | The app icon: the logo on a dark background. |
| `drawable-*dpi/ic_launcher_foreground.png` | The logo at five sizes, one for each screen density. |
| `drawable/ic_stat_sync.xml` | The small neutral icon in the status bar. |
| `font/*.ttf` | Inter, Montserrat and Outfit, regular and bold. |

---

## `supabase/`: the server

| File | What it is |
|---|---|
| `config.toml` | Supabase settings. It turns on anonymous sign-in and says which functions require a signed-in user. |
| `seed.sql` | Demo safe havens around Galle Face and Colombo 03. Replace them with real places before a pilot. |

### Shared server code (`functions/_shared/`)

| File | What it does |
|---|---|
| `relay.ts` **(start here)** | Handles one packet that arrived by Bluetooth relay or SMS. It checks the signature, applies the rate limit (120 a minute), finds or opens her alert (`openAlertFor`), saves the position, pushes to volunteers and makes the receipt. |
| `mesh.ts` | The server's copy of `MeshPacket.kt`: decrypts packets, checks them, builds receipts. |
| `common.ts` | Helpers: CORS headers, JSON replies, the admin database client, finding who is calling, and the encryption of the stored keys. |
| `push.ts` | Sends "SOS nearby" to volunteers within 1 km through Firebase. The push contains no alert ID and no location. |
| `receipt.ts` | Signs evidence receipts (ECDSA P-256). |
| `chain.ts` | The server's copy of `EvidenceChain.kt`. |
| `sms.ts` | Texts contacts through Twilio if it is set up; otherwise it only logs. |
| `parity.test.ts` | Proves the server and the phone build the exact same bytes for packets and the evidence chain. |

### Functions (`functions/<name>/index.ts`): each is one web address on the server

| Function | What it does |
|---|---|
| `register` | First start: saves her profile, contacts and packet key, and gives her a Bluetooth ID. If the same phone comes back under a new account, it takes over the old ID. |
| `alerts` **(start here)** | Creates or updates an SOS and adds trail points. It is safe to call many times. The first position pages havens and pushes to volunteers. |
| `mesh-relay` | Receives a packet from a phone that heard it over Bluetooth, or from the gateway phone that received it by SMS, and passes it to `relay.ts`. |
| `sms-inbound` | Receives texts that an SMS provider (Text.lk) forwards from the server's SMS number, and passes them to `relay.ts`. It is protected by a secret key in the URL. The gateway phone uses `mesh-relay` instead. |
| `evidence` | Receives audio and photo pieces, re-checks the chain, stores them, and returns a signed receipt. |
| `track` | Feeds the contacts' tracking page: her trail, plate and helpers, and "I'm on my way". The alert ID in the link is the password. |
| `haven` | Feeds the haven dashboard: sign in with a code, see the alerts, press Accept. Wrong codes are limited. |
| `volunteer` | Volunteer check-in, "I'm on my way", and leaving. Volunteers only ever see a rough position. |
| `notify` | Texts contacts "trip started" or "arrived" from the server. |
| `restore` | Cloud copy: lists her stored evidence, and makes or uses a recovery code for a new phone. |

### Database changes (`migrations/`), in the order they were run

| File | What it changed |
|---|---|
| `20260101000000_safe_heaven_schema.sql` **(start here)** | The base: the first 9 tables, PostGIS, row-level security on every table, the `nearby_havens` lookup, and the trigger that pages havens when an alert gets a position. |
| `20260101000100_lock_down_nearby_havens.sql` | Only the server may call `nearby_havens` or read `mesh_packets`. |
| `20261102000000_vault_cases.sql` | Lets Black Box, Taxi Photo and file cases live in `alerts` with status `vault`, so they never page anyone. |
| `20261129000000_live_help.sql` | Adds `alert_responses` ("I'm on my way"), haven access codes, `relay_attempts` (rate limits), and functions for the nearest havens and trail reads. |
| `20261129000100_haven_code_hardening.sql` | Replaces every haven code with a stronger 12-character random one. |
| `20261130000000_volunteers.sql` | Adds the `volunteers` table and `sos_near` (open SOS alerts near a point). |
| `20261130000100_volunteer_hardening.sql` | Rejects impossible jumps between volunteer check-ins. Leaving keeps the row, so the limits can't be reset. |
| `20261130000200_cloud_restore.sql` | Adds recovery codes (only their hash is stored) and the list of a user's evidence. |
| `20261130000400_sos_near_live.sql` | An SOS stays visible to volunteers while it keeps sending positions, not only for its first 2 hours. |
| `20261130000500_volunteer_push.sql` | Adds each volunteer's push token. |

---

## `web/`: the pages at safeheavenlk.netlify.app

| File | What it is |
|---|---|
| `index.html` | The landing page: "open the link in your text", plus a haven sign-in button. |
| `track.html` | What her contacts open from the SOS text: her live trail on a map, the plate, the havens alerted, and an "I'm on my way" button. |
| `haven.html` | The safe-haven dashboard: sign in with the code, see alerts on a map, press Accept. |
| `app.css` | Shared styles for the three pages. |
| `config.js` | The server address. It is not a secret. |

---

## `site/`: the new public download site

| File | What it is |
|---|---|
| `index.html` **(start here)** | The whole page, top to bottom: hero, sky tear, routes, lock, heat map, havens, features, wristband, download, footer with photo credits. |
| `css/site.css` | All styles. The colours are at the top (`--night`, `--gold`, `--rose` ...). |
| `js/main.js` | Starts every effect. If one effect fails, the others still run. |
| `js/util.js` | Shared helpers: `progress()` (how far a section has scrolled, with sizes measured once rather than every frame), `whileVisible()` (runs an animation only while it is on screen), and the reduced-motion check. |
| `js/fx/beforeafter.js` | The hero's before/after slider between the night city and the safe city. |
| `js/fx/scene.js` | Draws the city pictures (SVG) that the hero and the parallax use. |
| `js/fx/skytear.js` | The sky tearing open on scroll, revealing the "heaven" and the logo made of particles. |
| `js/fx/particles.js` | The logo drawn as thousands of dots that react to the mouse. |
| `js/fx/liquid.js` | The liquid wobble on headings (SVG filter). |
| `js/fx/accordion.js` | The five photo panels, one per way the SOS travels. |
| `js/fx/ascii.js` | The text-art lock that opens. |
| `js/fx/heatmap.js` | The coverage heat map that grows as phones join. |
| `js/fx/parallax.js` | The layered havens scene that moves at different speeds. |
| `js/fx/spiral.js` | The 3D spiral of feature cards. |
| `js/fx/exploded.js` | The wristband pulled apart into labelled parts. |
| `js/fx/venom.js` | The download buttons' gooey tendrils. |
| `assets/icon.png`, `assets/emblem.png` | The app icon and the logo crop. |
| `assets/photos/*.jpg` | The five route photos, from Unsplash and credited in the footer. |
| `downloads/safe-heaven.apk` | The app people download (release build). Not in git. |
| `downloads/.gitignore` | Keeps that APK out of git. |

---

## `wristband/`

| File | What it is |
|---|---|
| `README.md` | Parts list, wiring, and how to flash the band. |
| `SafeBand/SafeBand.ino` | The band's firmware for an ESP32-C3. Holding the button for 2 s sends `S` (SOS) to the phone. It buzzes for `A` (route problem, 3 long), `K` (SOS press received, 3 short) and `D` (SOS delivered, 1 very long). |

---

## `docs/`

| File | What it is |
|---|---|
| `handbook.md` | How everything fits together, and the commands to change, build, deploy and debug. |
| `judges-qa.md` | 30-second answers to the judges' questions. |
| `files.md` | This file. |
| `superpowers/specs/*.md` | Design notes written before building the premium redesign and the live-help features. |
| `superpowers/plans/*.md` | The step-by-step build plans for those two features. |
