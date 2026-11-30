# Project Handover Document: UM JieSync (UM CleanRestroom)

> Source: [project-context.pdf](./project-context.pdf)

## 1. Project Overview & Context
- **Course:** WIA2007 Mobile Application Development (Group Project)
- **Target Institution:** Universiti Malaya (UM)
- **Primary SDG Focus:** SDG 6: Clean Water and Sanitation
  - **SDG Target 6.b:** Support and strengthen the participation of local communities in improving water and sanitation management.
  - **SDG Target 6.5:** Implement integrated water resources management at all levels.
- **Application Name:** UM JieSync (or UM CleanRestroom)
- **Core Concept:** A localized, smart facility management and water-saving mobile application for UM residential colleges (KKs) and faculty complexes. Replaces slow, manual complaint channels with an instant, photo-driven reporting system powered by AI computer vision, real-time ticket tracking for students, a contractor portal for maintenance teams, and a student verification step before tickets close.

## 2. Problem Statement & UM Campus Reality
Hostel residents across UM residential colleges (e.g., KK1, KK2, KK3, KK4, KK7, KK8, KK12) and faculty complexes face daily disruptions with shared bathroom facilities:
- **Frequent Sanitation Disruptions:** Clogged sinks, dry shower pipes (no water supply), broken bidet hoses, running flush valves, and overflowing toilets.
- **Flawed Reporting Channels:** Physical suggestion boxes, manual paper logbooks, or informal WhatsApp messages to college fellows that often get overlooked or delayed.
- **Unaddressed Water Waste:** Delays in reporting and dispatch lead to thousands of liters of clean water wasted daily, unsanitary living conditions, and high student dissatisfaction.

## 3. Key Differentiators (Mobile App vs. Static Forms)
1. **Instant Location & Context Tagging:** Rapid selection of building, block, floor, and cubicle (with optional door QR code quick-scanning) to eliminate manual entry errors.
2. **AI-Powered Photo Triage:** Auto-detects problem types (e.g., Clogged Sink, Broken Bidet Leak, Dry Shower Pipe, Flush Valve Fault) and assigns visual severity ratings (1–5) to prioritize high-waste emergencies.
3. **Closed-Loop Ticket Lifecycle:** Two-way status tracking (`Reported -> Dispatched -> In Repair -> Pending Verification -> Resolved`).
4. **Role-Based Maintenance Workflows:** Dedicated views for students (reporting & tracking) and maintenance staff/JPPHB contractors (accepting jobs & uploading photo proof-of-fix).
5. **Community Verification & Impact Quantifier:** Requires user/crowd confirmation before a ticket closes and calculates estimated liters of clean water saved based on repair speed.

## 4. System Architecture & Module Requirements (5 Modules, 15 FRs)

### Module 1: Authentication & User Profile Management
- **FR1.1:** User can register/log in securely using standard credentials or UM student/staff email authentication.
- **FR1.2:** System assigns role-based access control (Student, Maintenance Staff/JPPHB Contractor, Administrator).
- **FR1.3:** User can view their submission history, personal impact statistics (water saved), and saved default residential college/faculty.

### Module 2: Location-Aware Incident Reporting
- **FR2.1:** User can select their location (Faculty/KK, Block, Floor, Stall ID) manually or via optional door QR scan.
- **FR2.2:** User can attach high-resolution photos and select issue tags (e.g., clogged sink, no water, broken bidet) with optional voice notes/comments.
- **FR2.3:** System allows offline draft creation and auto-syncs reports when internet connectivity is restored.

### Module 3: AI Image Classification & Emergency Triage (AI Module)
- **FR3.1:** System sends uploaded issue photo to an AI Vision Model (e.g., Gemini Flash API / TensorFlow Lite).
- **FR3.2:** AI auto-classifies the leak/damage type and assigns an initial severity tag (Critical, High, Medium, Low).
- **FR3.3:** System auto-routes high-severity active water leaks to the urgent contractor dispatch queue.

### Module 4: Maintenance Dispatch & Real-Time Status Lifecycle
- **FR4.1:** Maintenance staff can view assigned tasks categorized by urgency, location, and status.
- **FR4.2:** Maintenance staff can update ticket status and upload photo proof-of-repair upon job completion.
- **FR4.3:** System sends push notifications to the original reporter when the ticket status changes.

### Module 5: Crowd Verification & SDG Impact Analytics
- **FR5.1:** Nearby users scanning or checking a recently repaired stall are prompted to verify the fix ("Is this facility fully functional? [Yes/No]").
- **FR5.2:** System automatically calculates clean water saved using:
  `Water Saved (Liters) = Average Leak Flow Rate (L/min) * Hours Saved by Rapid AI Dispatch`
- **FR5.3:** System generates campus-wide restroom health heatmaps and faculty/college leaderboard metrics for admins.

## 5. Non-Functional Requirements (NFRs)
1. **Performance & Peak Load Capacity:** The app backend shall load the main dashboard and submit reports within 3 seconds under a concurrent load of at least 100 UM users during morning peak hostel usage hours.
2. **Usability & Accessibility:** The interface must follow clean UI/UX guidelines, support light/dark modes, adhere to accessible contrast ratios, and require no more than 3 taps to complete a report.

## 6. Deliverable Checklist & Deadlines
- [x] **Group Registration:** Completed (Sunday, 21 October 2026)
- [ ] **Video Presentation (10–15 mins):** Due **Sunday, 3 January 2027 (12:00 PM)**
  - Must include: Project overview, system demo mapped to FRs, UI/UX rationale, technical & AI implementation, NFR verification, stakeholder validation, team member contributions (all 6 members presenting).
- [ ] **Final Report (max 15 pages, 2500 words):** Due **Sunday, 10 January 2027 (12:00 PM)**
  - Must include: Introduction, User Study findings, 5 Modules (15 FRs total), 2 NFRs, Architecture/DB diagram, Implementation snippets, AI usage log (Appendix 2b), Testing/Validation, Team roles & Git/Trello evidence.
- [ ] **Peer Evaluation Form:** Due immediately after project submission in Week 13.

## 7. Team Role Distribution (6 Members)
1. **Member 1 (Project Manager & Student Lead):** Project timeline, Trello/Git coordination, reporting UI & quick location tagging module.
2. **Member 2 (Software Architect & Full-Stack Developer):** System architecture, database schema, role-based access control (Student vs. Contractor views).
3. **Member 3 (Lead AI & Computer Vision Developer):** AI vision model integration (Gemini Flash API / TFLite) for automated fault classification and urgency scoring.
4. **Member 4 (Mobile UI/UX Developer):** UI wireframes, accessibility styling, status tracking dashboard, and restroom health heatmap.
5. **Member 5 (Backend API & Database Developer):** Database setup, backend services, real-time ticket status sync, push notification triggers.
6. **Member 6 (QA Engineer & Stakeholder Lead):** Stakeholder interviews (KK residents/fellows), user study documentation, NFR performance load testing.

## 8. Recommended Tech Stack (from Handover Doc)
- **Frontend Framework:** Flutter (Dart) or React Native (TypeScript) *(Note: current repository is native Android Java/Gradle)*
- **Backend / Database:** Firebase (Firestore, Authentication, Cloud Storage, Cloud Messaging) or Supabase
- **AI Integration:** Google Gemini API (Multimodal Vision API for photo classification & prompt-based triage)
- **Version Control & Task Tracking:** GitHub & Trello / GitHub Projects
