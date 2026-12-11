<div align="center">

# 💧 UM JieSync

**Snap it. Sync it. Save water.**

AI-powered restroom and water-facility reporting for Universiti Malaya residential colleges and faculties.

![Android](https://img.shields.io/badge/Android-Java%20%2B%20XML-3DDC84?logo=android&logoColor=white)
![Firebase](https://img.shields.io/badge/Firebase-Auth%20%7C%20Firestore%20%7C%20FCM%20%7C%20Hosting-FFCA28?logo=firebase&logoColor=black)
![Gemini](https://img.shields.io/badge/AI-Gemini%203.5%20Flash-4285F4?logo=googlegemini&logoColor=white)
![SDG 6](https://img.shields.io/badge/UN%20SDG-6%20Clean%20Water-26BDE2)
![minSdk](https://img.shields.io/badge/minSdk-24-blue)

</div>

---

## 🚩 The Problem

Every day, students in UM's residential colleges (KKs) run into the same problems: clogged sinks, dry showers, broken bidet hoses, running flush valves and overflowing toilets. They report them through suggestion boxes, paper logbooks or WhatsApp messages to college fellows. Reports get lost, nobody knows which fault is most urgent, and a leaking pipe can waste **thousands of litres of clean water** before anyone fixes it.

## 💡 Our Solution

UM JieSync turns a 10-minute complaint into a **few-second report**:

1. **Snap.** A resident scans the floor's QR sticker with the phone camera (or picks building, block and floor) and takes a photo.
2. **Triage.** Gemini Vision identifies the fault and assigns a severity. Active leaks go straight to the urgent queue.
3. **Dispatch.** The admin sees the reports ranked P1 to P4 by severity and SLA and dispatches each one to a maintenance staff member, who repairs it and uploads photo proof.
4. **Verify.** The ticket closes only after the reporter, or two other residents, confirm the fix. No more "marked fixed but still broken".
5. **Impact.** Every repair adds to the litres of water saved, shown on a live campus heatmap and on college leaderboards.

> Built for **UN SDG 6: Clean Water and Sanitation**, targets **6.b** (community participation) and **6.5** (integrated water management).

---

## 📸 Screenshots

<p align="center">
  <img src="docs/screenshots/1_home.jpg" width="24%" alt="Resident home with live campus heatmap">
  <img src="docs/screenshots/2_ai_triage.jpg" width="24%" alt="Gemini 3.5 Flash triage result: Toilet Overflow, Critical 5/5">
  <img src="docs/screenshots/3_dispatch.jpg" width="24%" alt="Admin priority dispatch queue">
  <img src="docs/screenshots/4_verify.jpg" width="24%" alt="Before and after repair verification">
</p>
<p align="center"><sub>Resident home with live heatmap · Gemini AI triage · Priority dispatch · Fix verification</sub></p>
<p align="center">
  <img src="docs/screenshots/5_leaderboard.jpg" width="24%" alt="Profile with XP and campus leaderboard">
  <img src="docs/screenshots/6_admin.jpg" width="24%" alt="Admin console with SDG 6 analytics and staff roles">
  <img src="docs/screenshots/7_door_qr.jpg" width="24%" alt="Door QR sticker generator">
</p>
<p align="center"><sub>Profile and leaderboard · Admin console · Door QR sticker generator</sub></p>
<p align="center"><sub>Captured from the current debug build on an Android emulator with the seeded demo data (<code>scripts/seed-emulator.mjs</code>).</sub></p>

---

## ✨ Features

| Module | What it does |
|---|---|
| 🔐 **Auth and Profiles** | UM email sign-in with role-based routing (Resident, Maintenance Staff, Admin); XP, badges and personal water-saved statistics; live **My Active Reports** tracker |
| 📍 **Location-Aware Reporting** | Building, block and floor pickers (block and floor are remembered per building), or a **Door QR** floor sticker: scanned with the phone camera it opens the app with the location filled in, or scanned inside the app; up to 3 photos; **voice notes** by speech-to-text; one **Analyze & Submit** button; **Duplicate Guard** turns a repeat report into an upvote (+3 XP), and 3 upvotes escalate the ticket automatically; **offline drafts** sync automatically when the connection returns |
| 🤖 **AI Triage** | **Gemini 3.5 Flash** (Flash-Lite as backup) classifies the fault (overflow, bidet leak, clogged sink, dry shower and more) and returns a severity with a confidence score; non-restroom photos are rejected; urgent leaks are sent to the top of the dispatch queue. Without Gemini, an on-device estimate is used and labelled "photo not verified" for staff to confirm |
| 🛠️ **Dispatch and Lifecycle** | Priority Dispatch (P1 to P4 by severity and SLA); the **admin dispatches** each new report to a staff member and can **reassign** it; staff see an **Assigned to Me** filter and work only on their own tickets: Start Repair, Upload Proof with contractor note, Release; Dismiss Invalid / Duplicate; campus map of open tickets; **push notifications** to the reporter, plus a 15-minute background check while the app is closed; printable **Door QR sticker** generator (one sticker per floor) |
| ✅ **Verification and Impact** | The reporter confirms the fix in one tap, or two other residents confirm it; **Still Broken** reopens the ticket as urgent and sends it back to the admin to dispatch again; calculates litres of water saved; XP and water-saved totals are recorded in a tamper-proof ledger; campus **restroom health heatmap**; individual and hostel leaderboards; **Admin Console** with SDG 6 analytics and staff management |

### Ticket lifecycle

```mermaid
stateDiagram-v2
    direction LR
    [*] --> Reported: Resident submits
    Reported --> Dispatched: Admin dispatches to staff
    Dispatched --> Dispatched: Admin reassigns
    Dispatched --> InRepair: Staff starts repair
    InRepair --> PendingVerification: Upload proof
    PendingVerification --> Resolved: Reporter, or 2 residents, confirm
    PendingVerification --> Reported: "Still broken" (reopened as urgent)
    Reported --> Resolved: Dismissed as invalid
    Dispatched --> Reported: Released
```

### Water-saved formula

```
Water Saved (L) = Leak Flow Rate (L/min) × 60 × Hours Saved by Rapid Dispatch
```

The flow rate depends on the fault type: an overflow is 2.0 L/min, a bidet leak 1.2 L/min, a running tap or flush 1.0 L/min, and a clogged sink 0.3 L/min. Dry or no-water faults count as **0 L**, because no water is lost.

Hours saved are measured against a 24-hour manual-repair baseline: `24 − actual repair hours`, at least 0.25 h. An overflow fixed 30 minutes after it was reported therefore saves 2.0 × 60 × 23.5 = 2,820 L. The security rules cap one ticket at 2,880 L (2 L/min for 24 hours).

---

## 🧱 Tech Stack

| Layer | Technology |
|---|---|
| **Mobile app** | Native Android: **Java 11 + XML layouts**, AndroidX, Material Components 1.14 |
| **Build** | Gradle with AGP 9.4, version catalog (`libs.versions.toml`); compileSdk 35, targetSdk 34, minSdk 24 (Android 7.0+) |
| **Authentication** | Firebase Authentication (email and password, restricted to UM domains) |
| **Database** | Cloud Firestore with real-time listeners and role-aware **security rules** (`firestore.rules`), including an append-only XP ledger (`xpEvents`) |
| **File storage** | Report and repair-proof photos are stored compressed in Firestore (`ticketPhotos`, one document per photo). Firebase Cloud Storage is used instead when the project has it (Blaze plan) |
| **Push notifications** | Firebase Cloud Messaging, plus an in-app ticket status watcher and a 15-minute background check (`JobScheduler`) |
| **AI** | Google **Gemini 3.5 Flash** (multimodal vision), through a Cloud Function proxy when deployed, otherwise directly with each developer's own key; on-device fallback when offline |
| **Serverless** | Cloud Functions for Firebase (Node.js 22, `asia-southeast1`, Blaze plan only): AI triage proxy, status-change notifications, and a scheduled job that closes tickets left unverified for 48 hours |
| **Web links** | Firebase Hosting (`jiesync-yz.web.app`): the Door QR landing page and the `assetlinks.json` that lets QR links open the app directly (Android App Links) |
| **Maps** | Leaflet.js with OpenStreetMap tiles, in a WebView; 24 geo-verified UM zones |
| **QR** | ZXing (`zxing-android-embedded`) for scanning Door QR stickers and generating printable ones |
| **Voice** | Android `RecognizerIntent` (speech-to-text) |
| **Testing** | JUnit 4 unit tests, a custom Node.js 100-user load tester, and the Firebase Local Emulator Suite |

---

## 🏗️ Architecture

```mermaid
flowchart LR
    subgraph App["📱 Android app (Java + XML)"]
        UI["UI fragments<br/>Report · Heatmap · Ops · Verify · Profile"]
        DM["DataManager<br/>(real-time cache)"]
        AI["AiTriageService"]
        OQ["OfflineReportQueue"]
        UI --> DM
        UI --> AI
        UI --> OQ
    end

    subgraph Firebase["🔥 Firebase"]
        AUTH["Authentication"]
        FS[("Cloud Firestore<br/>users · tickets · xpEvents · ticketPhotos")]
        ST[("Cloud Storage<br/>photos")]
        FCM["Cloud Messaging"]
        CF["Cloud Functions<br/>asia-southeast1"]
        HOST["Hosting<br/>door page · assetlinks.json"]
    end

    GEM["✨ Gemini 3.5 Flash"]
    QR["🏷️ Door QR sticker"]

    DM <-->|real-time listeners| FS
    UI --> AUTH
    UI --> ST
    OQ -->|sync on reconnect| FS
    AI -->|ID token| CF
    AI -.->|own API key| GEM
    CF --> GEM
    FS -->|status change trigger| CF
    CF --> FCM
    FCM -->|push notification| UI
    QR -->|camera scan| HOST
    HOST -->|App Link| UI
```

The AI fallback chain is: **Cloud Function proxy** (when deployed), then **direct Gemini** (if a key is set in `local.properties`; it tries Gemini 3.5 Flash, then Flash-Lite), then the **on-device estimate**. A resident can always submit a report, even offline.

---

## 🚀 Getting Started

### Prerequisites
- **Android Studio** (recent version, with its bundled JDK)
- Android SDK **35**
- An emulator or a physical device running **Android 7.0+**

### Run the app
```bash
git clone https://github.com/JunBin05/JieSync.git
cd JieSync
git config core.hooksPath .githooks   # recommended: blocks committing keys by accident
```
1. Open the folder in Android Studio and let Gradle sync.
2. *(Optional, for Gemini photo checks)* Add your own key to `local.properties`. Create it in [Google AI Studio](https://aistudio.google.com/apikey); a valid key starts with `AIza`. Without a key the app uses the on-device estimate. All supported settings are listed in [`local.properties.example`](local.properties.example).
   ```properties
   GEMINI_API_KEY=your_key_here
   ```
3. Plug in your phone over USB (USB debugging on) and press **Run ▶**.
   - If an older JieSync is on the phone, **uninstall it first**: builds signed with a different key cannot install over it.
4. Register an account in the app. New accounts are Residents; an admin sets `users/{uid}.role` to `STAFF` or `ADMIN` in the Firestore console.

`app/google-services.json` is included and points to the team's **`jiesync-yz`** Firebase project.

### Door QR links
Floor stickers encode `https://jiesync-yz.web.app/door?zone=…&block=…&floor=…`. Scanning one with the phone camera opens JieSync on the Report screen with the location filled in.

- All debug builds are signed with the shared team key `app/jiesync-debug.keystore`. Its SHA-256 is listed in `hosting/public/.well-known/assetlinks.json`, so Android opens the link straight in the app on every teammate's phone.
- On a phone that hasn't verified the link yet, the web page opens briefly and then hands over to the app. To skip the page: **Settings → Apps → JieSync → Open by default → Open supported links**.
- Another Firebase project can set its own sticker host with `DOOR_LINK_HOST=…` in `local.properties`.

### Deploy the backend *(optional, project owner)*
```bash
npx firebase-tools login
npx firebase-tools deploy --only firestore:rules,hosting   # deploy rules together with the matching app build

# Cloud Storage and Cloud Functions need the Blaze plan
npx firebase-tools deploy --only storage
cd functions && npm install
echo "GEMINI_API_KEY=your_key_here" > .env   # do not commit this file
npx firebase-tools deploy --only functions
```
After changing the signing key, add the new SHA-256 to `assetlinks.json` and deploy `hosting` again.

### Keys and security
| File | In Git? | Why |
|---|---|---|
| `app/google-services.json`, `.firebaserc` | ✅ Yes | Firebase client config. The key in it is public by design. It is restricted in Google Cloud to this app (package + shared debug SHA-1) and to the Firebase APIs only; Firestore security rules protect the data |
| `app/jiesync-debug.keystore` | ✅ Yes | Shared debug signing key (password `android`). Not a secret; it gives every build the same signature |
| `local.properties` | ❌ Never | Your SDK path, your Gemini key and release-signing passwords |
| Release keystore, `.env`, service-account JSON | ❌ Never | Real secrets; keep them outside the repo |

The pre-commit check in `.githooks/pre-commit` blocks these files and anything that looks like an API key or private key. The Gemini key is sent in a request header together with the app's package and signing fingerprint, so it can be restricted to this app as well.

### Test locally with the Firebase Emulator *(no production data touched)*
```bash
npx firebase-tools emulators:start --only auth,firestore
node scripts/seed-emulator.mjs --reset      # QA accounts (password Test1234!) and demo data; emulator only
node scripts/rules-probe.mjs                # optional: 30 allow/deny checks of the security rules
./gradlew installDebug -PuseEmulator=true   # QA build pointing at 10.0.2.2
```

Debug builds include five sample fault photos (**Sample Photo** button on the Report screen) and matching after-repair photos that the Verify screen shows for seeded demo tickets. They are AI-generated pictures for demos, not photos of UM facilities, and release builds leave them out.

---

## 🧪 Testing and Quality

| Check | Result |
|---|---|
| Unit tests (`./gradlew testDebugUnitTest`) | ✅ 47 / 47 passing: lifecycle, sorting, campus directory, water formula, fault-note classifier, XP ledger, Door QR format |
| 100-user load test, NFR 1 (`loadtest/nfr1-load-test.mjs`, 11 Dec 2026) | ✅ 100 users × 3 rounds against the current jiesync-yz rules, 0 errors, 100% under 3 s: dashboard p95 **1.79 s**, submit p95 **1.03 s**, photo view p95 **0.20 s**. [Report](loadtest/results/2026-12-11T06-16-09_emulator/report.html) |
| AI photo triage (Gemini 3.5 Flash) | ✅ Live and working: a restroom photo was graded Toilet Overflow, Critical 5/5, 98% confidence, in about 2.2 s. If Flash is busy, the app falls back to Flash Lite, then to the on-device estimate |
| Security-rules probe (`scripts/rules-probe.mjs`) | ✅ 30 / 30 allow/deny cases as expected (run 4 Dec 2026, before the admin-dispatch rule change) |
| End-to-end manual run (QA v1.1) | 54 test cases, 46 passing; 117 screenshots: see [`docs/qa/`](docs/qa/) |

**NFR 1 load test, 11 Dec 2026** (100 concurrent users × 3 rounds, Firebase Local Emulator Suite with the jiesync-yz rules):

| Operation | Requests | Errors | Avg (ms) | p50 | p95 | Max | % < 3 s |
|---|---|---|---|---|---|---|---|
| dashboard_load | 300 | 0 | 1068 | 924 | 1792 | 1846 | 100% |
| submit_report | 300 | 0 | 505 | 470 | 1030 | 1103 | 100% |
| photo_view | 300 | 0 | 69 | 59 | 202 | 213 | 100% |

<img src="docs/screenshots/nfr1_load_test.png" width="720" alt="NFR 1 load test report: PASS, every request under the 3 s threshold">

Open items from QA v1.1: the AI photo checks (TC-21, TC-23) failed then because the Gemini key was invalid. The key is now fixed, and TC-21 (restroom photo triage) passes with live Gemini 3.5 Flash (see the AI triage screenshot above). TC-23 (a non-restroom photo is rejected) still needs a re-run. The rules probe also needs a re-run against the new admin-dispatch rules. Since stickers are now one per floor, the 3-tap report target (scan, photo, submit) is met with any Door QR sticker.

Full QA report: [`docs/qa/UM-JieSync-QA-Test-Report.pdf`](docs/qa/UM-JieSync-QA-Test-Report.pdf)

---

## 📁 Project Structure

```
JieSync/
├── app/src/main/java/my/edu/um/jiesync/
│   ├── ai/              # AiTriageService: Gemini vision and fallback chain
│   ├── data/            # DataManager, Ticket model, repositories, sorter, XP ledger, photo store
│   ├── model/           # UserProfile, CampusDirectory, WaterSavingsCalculator
│   ├── notifications/   # FCM service, push tokens, status watcher, background status check
│   ├── ui/              # Report, Heatmap, Operations, Verify, Profile screens
│   └── util/            # Door QR codec, offline queue, image compressor
├── app/src/main/assets/um_map.html   # Leaflet campus heatmap
├── app/src/debug/assets/   # Debug only: sample fault photos (sample_faults/) and demo after-repair photos (demo_after/)
├── app/jiesync-debug.keystore        # Shared team debug signing key (not secret)
├── functions/           # Cloud Functions: AI proxy, push, 48 h auto-resolve
├── hosting/public/      # Door QR landing page and assetlinks.json (Firebase Hosting)
├── loadtest/            # NFR 1: 100-concurrent-user load test
├── scripts/             # Emulator seeder and security-rules probe
├── docs/                # Requirements, role distribution, QA report, README screenshots (docs/screenshots/)
├── .githooks/           # Pre-commit check that blocks keys and private files
├── firestore.rules      # Role-based security rules
└── storage.rules
```

---

## 👥 Team

| Member | Role | Focus |
|---|---|---|
| **Jun Bin** | Project Manager and Reporting Lead | Module 2: location-aware reporting, GitHub |
| **Yong Jiang** | System Architect and Auth/DB Lead | Module 1: authentication, roles, database schema |
| **Edrian** | Lead AI and Computer Vision Developer | Module 3: Gemini triage |
| **Wuey Yong** | Mobile UI/UX and Analytics Developer | UI/UX, heatmap, leaderboard |
| **Kean Hong** | Backend and Maintenance Dispatch Lead | Module 4: dispatch queue, push notifications |
| **Yong Zhun** | QA Engineer and Verification Lead | Module 5: verification, user study, load testing |

<div align="center">

---

Built with 💙 for **WIA2007 Mobile Application Development** · Universiti Malaya

*Every drop counts. Report it, fix it, verify it.*

</div>
