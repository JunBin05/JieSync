# UM JieSync — Team Handover, Role Distribution & Development Guide

> Source: [role-distribution.pdf](./role-distribution.pdf)

## 1. Tech Stack & Repository
- **Mobile App:** Native Android (Java + XML)
- **Package Name:** `my.edu.um.jiesync`
- **GitHub Repository:** `JunBin05/JieSync`
- **Backend & Database:** Firebase (Firestore, Authentication, Cloud Storage, Cloud Messaging) or Supabase (to be finalized by Yong Jiang)
- **AI Integration:** Google Gemini Flash Vision API (or TensorFlow Lite)
- **Task & Contribution Tracking:** GitHub commit logs (required for Final Report; Trello optional / GitHub Projects)

## 2. Screen-by-Screen Ownership
Base UI layouts and Java screen files are in `app/src/main/java/my/edu/um/jiesync/ui/` (created by Wuey Yong). Each member implements backend/logic for their assigned files:

| Member | Role | Assigned File(s) | Core Focus |
| :--- | :--- | :--- | :--- |
| **Jun Bin** (Member 1) | Project Manager & Reporting Lead | `ReportIncidentScreen.java`, `fragment_report_incident.xml` | Module 2 (Incident Reporting), GitHub management, 3-tap flow |
| **Yong Jiang** (Member 2) | System Architect & Auth/DB Lead | `LoginScreen.java`, `fragment_login.xml` + Database Setup | Module 1 (Login, Roles, DB Schema, Architecture Diagram) |
| **Edrian** (Member 3) | Lead AI & Computer Vision Developer | New file: `AiTriageService.java` (plugs into `ReportIncidentScreen.java`) | Module 3 (AI Photo Classification & Urgency Triage) |
| **Wuey Yong** (Member 4) | Mobile UI/UX & Analytics Developer | `HeatmapScreen.java` (`fragment_heatmap.xml`), `ProfileLeaderboardScreen.java` (`fragment_profile.xml`) | UI/UX polish, Module 5 (Heatmap, Leaderboard, Water-Saved stats) |
| **Kean Hong** (Member 5) | Backend & Maintenance Dispatch Lead | `OperationsQueueScreen.java`, `fragment_operations_queue.xml` | Module 4 (Contractor Queue, Status Updates, Proof-of-Fix, Push Notifications) |
| **Yong Zhun** (Member 6) | QA Engineer, Research & Verification Lead | `VerifyFixScreen.java`, `fragment_verify_fix.xml` + Testing & User Study | Module 5 (Crowd Verification), User Study, Bug & 100-User Load Testing |

## 3. Detailed Responsibilities by Member

### Member 1: Jun Bin — Project Manager & Incident Reporting Lead (Module 2)
- **Files:** `app/src/main/java/my/edu/um/jiesync/ui/ReportIncidentScreen.java`, `app/src/main/res/layout/fragment_report_incident.xml`
- **Do Right Now:**
  - Set up clean GitHub branches for each team member on `JunBin05/JieSync`.
  - **FR2.1:** Quick location selectors (Faculty/KK, Block, Floor, Stall ID) + optional door QR code scanning.
  - **FR2.2:** High-resolution photo capture/upload, issue tags (clogged sink, no water, broken bidet, etc.), optional voice notes/comments.
  - **FR2.3:** Offline draft saving (local storage/SQLite/SharedPreferences) that auto-syncs when internet returns.
- **Do Next (Integration & Submission):**
  - Connect Edrian's `AiTriageService.java` into the photo upload flow so reports carry AI-detected issue tags and severity levels.
  - Verify the reporting flow takes **3 taps or fewer (NFR 2)**.
  - Coordinate code merges, oversee the **3 January 2027** video recording (all 6 members present), and compile the **10 January 2027** final report.

### Member 2: Yong Jiang — System Architect, Database & Auth Lead (Module 1)
- **Files:** `LoginScreen.java`, `fragment_login.xml`, Database & Auth config
- **Tasks:** Finalize DB schema (Users, Reports/Tickets, Locations, Verifications), set up Firebase/Supabase, share config/keys (`google-services.json` or Supabase keys), wire **FR1.1** (login/register) & **FR1.2** (RBAC: Student, Maintenance Staff/JPPHB Contractor, Admin), expose **FR1.3** profile data for Wuey Yong, and create System Architecture & DB Schema diagrams.

### Member 3: Edrian — Lead AI & Computer Vision Developer (Module 3)
- **File:** `app/src/main/java/my/edu/um/jiesync/ai/AiTriageService.java`
- **Tasks:** Set up Gemini Flash Vision API (or TFLite) (**FR3.1**), implement `analyzeRestroomPhoto(Bitmap photo, Callback callback)` returning damage type + severity (`Critical`, `High`, `Medium`, `Low`, 1–5 score) + `urgent_dispatch` boolean (**FR3.2**), test accuracy/error-handling, integrate with Jun Bin & Kean Hong (**FR3.3**), and document AI data flow & Appendix 2b.

### Member 4: Wuey Yong — Mobile UI/UX & Analytics Developer (Module 5)
- **Files:** `HeatmapScreen.java` (`fragment_heatmap.xml`), `ProfileLeaderboardScreen.java` (`fragment_profile.xml`)
- **Tasks:** Verify Light/Dark mode & contrast across all 6 screens (**NFR 2**), wire **FR1.3 & FR5.3** (submission history, personal impact stats, default KK/faculty, leaderboard), wire **FR5.2 & FR5.3** (restroom health heatmap + water saved formula), and prepare Design & Usability Considerations for the video.

### Member 5: Kean Hong — Backend, Maintenance Dispatch & Notifications Lead (Module 4)
- **Files:** `OperationsQueueScreen.java`, `fragment_operations_queue.xml`
- **Tasks:** Wire **FR4.1** (fetch/sort tickets by urgency, location, status), **FR4.2** (update status `Reported -> Dispatched -> In Repair -> Pending Verification -> Resolved` + upload proof-of-repair photo), **FR4.3** (FCM push notifications on status change), optimize queries/compression for **3s load (NFR 1)**, and assist 100-user load test.

### Member 6: Yong Zhun — QA Engineer, Stakeholder Research & Verification Lead (Module 5)
- **Files:** `VerifyFixScreen.java`, `fragment_verify_fix.xml` + Testing & User Study
- **Tasks:** Summarize user study findings, prepare 15-FR test case checklist, wire **FR5.1** (crowd verification: load `Pending Verification` tickets, show proof-of-repair, `[Yes/No]` prompt to close as `Resolved` or reopen), run end-to-end bug testing across 6 screens, and run 100-concurrent-user load test (**NFR 1**).

## 4. Team Execution Timeline
- **Stage 1: Unblock Backend (Next 2–3 Days):** Yong Jiang (DB schema & Firebase/Supabase keys), Edrian (`AiTriageService.java`), Yong Zhun (User Study findings).
- **Stage 2: Parallel Module Build (Next 2–3 Weeks):** Yong Jiang (`LoginScreen.java`), Jun Bin (`ReportIncidentScreen.java` + AI integration), Kean Hong (`OperationsQueueScreen.java` + push notifications).
- **Stage 3: Analytics, Verification & Testing (Mid-to-Late Dec):** Wuey Yong (Heatmap & Leaderboard), Yong Zhun (`VerifyFixScreen.java`, 15-FR bug tests, 100-user load test).
- **Stage 4: Final Submissions (Late Dec – Jan 10):** Video Presentation (Sun, 3 Jan 2027, 12:00 PM), Final Report + AI Log (Sun, 10 Jan 2027, 12:00 PM), Peer Evaluation Form (Week 13).
