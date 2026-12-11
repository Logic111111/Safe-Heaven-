# Safe Heaven: judges' Q&A sheet

Each answer takes about 30 seconds to say out loud. Learn the **bold line** by heart; the rest is there to back it up.
"Who answers" names a role: write your teammate's name next to it.

If you don't know: *"Good question. We haven't solved that yet, but here's our plan: ..."* and give the "Plan" line.

---

## 1. How does your architecture scale to thousands of users?

**Who answers:** backend owner

**Say:** "**Most of the work runs on the phone, so the server only does a little.** Texts to her contacts go from her own SIM. Bluetooth relaying goes straight from phone to phone. The plate is read on the phone itself. Our server is Supabase: stateless Edge Functions that add more copies automatically under load, on Postgres with PostGIS. The busy lookups have indexes: alerts by user, location points by alert, and a map index so 'volunteers within 1 km' stays fast. An active SOS sends one small update every 5 seconds. So a thousand SOS at once is about 200 requests a second, and a single Postgres handles that."

**If pushed:**
- *Has it been load tested?* No. That is next: a load-test script against a copy of the database.
- *Which part breaks first?* The `location_points` table grows fastest. Plan: split it by month and delete old trails.
- *Can someone flood the server?* Each relaying phone or texting number is limited to 120 requests a minute (`relay_attempts`). Every packet must also carry a valid signature, or it is dropped.

**Plan:** "Load test, split the location table by month, and add a limit per IP address before a public launch."

---

## 2. How do you protect user data and privacy?

**Who answers:** backend owner (security)

**Say:** "**Every table in our database has row-level security, so a user can only read her own rows.** Bluetooth packets, relay logs and volunteer locations can't be read by any app at all; only our server code can. Her live trail reaches the server only once an alert starts, and her tracking link stops working when she's safe. Over Bluetooth her packet is encrypted with AES and signed with her own key. A stranger's phone can forward it but can't read it, and it can't fake one. Her PINs never leave the phone: they're stored as salted hashes, and the keys sit in the Android Keystore."

**If pushed:**
- *Volunteers get pushes, so can they track her?* The push carries no alert ID and no position. A volunteer only gets a rough place and distance.
- *Can evidence be changed afterwards?* Audio and photos are chained with SHA-256 hashes. The evidence table only accepts new rows, and the server signs each receipt (ECDSA P-256). "My Vault" re-checks the chain and turns red if anything was altered.
- *What if she is forced to unlock?* The duress PIN looks like it stops the SOS, but it keeps the alert going silently. It takes exactly as long to check as the real PIN, so nobody can tell them apart.

**Plan:** "Delete trails automatically after a set time, and run a review against Sri Lanka's Personal Data Protection Act before launch."

---

## 3. Why did you use AI, and what if it's wrong?

**Who answers:** Android owner

**Say:** "**We use AI only where a mistake is cheap and she can check it.** On-device machine learning (Google ML Kit) reads the taxi's number plate. It works offline and nothing is uploaded. Our own Sri Lankan plate rules then fix the usual mistakes, such as O for 0 or B for 8. She sees the plate and can edit it before it's sent, and the photo is always saved as evidence, so a misread loses nothing. Danger detection on a trip is deliberately *not* a black box. It uses three rules: off the route three times in a row, 50% past the expected arrival time, or no movement for 5 minutes."

**If pushed:**
- *What if the rules raise a false alarm?* She gets a 30-second "Are you OK?" and clears it with her fingerprint. Nobody is alerted.
- *What if they miss real danger?* She can still start an SOS herself: hold the button, press the power button 3 times, or use the wristband.
- *Why not a trained model?* We have no labelled data on real incidents. Rules can be explained to a user and to a court, and they're tested: there are 108 unit tests in `core/`.

**Plan:** "Once we have opted-in trip data, tune the thresholds per route and time of day. Rules come first, models later."

---

## 4. What happens with no internet or low battery?

**Who answers:** Android or mesh owner

**Say:** "**No internet is our main case, not an edge case.** With phone signal but no data, the SOS goes by SMS from her own SIM to her contacts, with a map link. It also sends a coded SMS to our server's number, which rebuilds the full alert. With no signal at all, the phone broadcasts a small encrypted Bluetooth packet, on normal and long-range Bluetooth. Any nearby phone with the app forwards it to the server, and the server sends a receipt back through that phone, so she knows it arrived. When signal returns, everything is resent automatically. On battery: at 10%, during an SOS, trip or check-in, it texts her contacts her last location once."

**If pushed:**
- *Does it survive the app being closed or the phone rebooting?* Yes. The SOS runs as a foreground service, and a boot receiver restarts it after a reboot.
- *What's the Bluetooth range?* Usually tens of metres. Long-range Bluetooth (Coded PHY) reaches up to about four times further on phones that support it.
- *What if nobody nearby has the app?* That is the weak spot of any mesh. The SMS routes don't depend on it.

**Plan:** "Make volunteers' phones and safe havens' phones permanent relays, so coverage grows with every haven that signs up."

---

## 5. How will users find your app?

**Who answers:** product or pitch lead. *Fill in your team's real plan; the lines below are a starting point, not commitments that exist yet.*

**Say:** "**Through the places women already trust: universities, workplaces and the safe havens themselves.** Every pharmacy or shop that becomes a safe haven puts up a sticker and becomes a sign-up point. Every volunteer also widens the Bluetooth network, so each new user makes the app more useful for the next. We start with one university area as a pilot. The landing page has a direct download today, and the app speaks Sinhala, Tamil and English."

**Plan:** "Pilot in one area, measure sign-ups per haven, then approach groups like women's hostels and ride-hailing driver networks."

---

## 6. What's next after the hackathon?

**Who answers:** product or pitch lead

**Say:** "**Three things: a real pilot, the Play Store, and trust in volunteers.** First, a pilot with one community, to measure how fast help actually arrives. Second, the Play Store. Google restricts apps that send SMS, so we'll apply for the safety exception or move those texts to our server number. Third, verify volunteers' identity before they receive alerts, so nobody can sign up to stalk. Behind that: a dedicated SMS number instead of a phone used as a gateway, a load test, and producing the wristband."

**Plan:** "Pilot, Play Store, verified volunteers, in that order."

---

## Tough follow-ups to rehearse

| Question | Short answer |
|---|---|
| Why not just share your location on WhatsApp? | That needs data, needs her to open an app and press buttons, and nobody nearby is alerted. Ours works with three presses of the power button, without data, and alerts havens and volunteers within 1 km. |
| What if the attacker takes her phone? | The SOS has already gone and keeps running. An SOS started in the app also records audio, uploaded in 5-second pieces, so the evidence up to that moment is safe. Stopping the SOS needs her fingerprint or real PIN, and the duress PIN only fakes a stop. |
| Do you call the police automatically? | No, to avoid false reports. Her contacts, nearby havens and volunteers get the alert. Police 119 and the women's helpline 1938 are one tap away on her SOS screen. |
| Who pays for the SMS? | Texts to her contacts use her own SIM. Texts to our server's number go to a gateway phone today, or to an SMS provider later. |
| Can a stranger send a fake SOS through the Bluetooth network? | No. Every packet is signed (HMAC-SHA256) with that user's own key, and the server checks it. A forged or altered packet is rejected. |
| Is it only Android? | Yes, for now. Most phones in Sri Lanka run Android, and an iPhone app can't run Bluetooth relaying in the background the same way. |
