#!/usr/bin/env node
/**
 * Seeds the Firebase Local Emulator Suite with the QA accounts (QA report, Appendix C) and realistic
 * UM demo data. Replaces the old in-app UmDemoSeeder, which the security rules (correctly) block
 * because it wrote other users' profiles from the phone.
 *
 * EMULATOR ONLY. It uses the emulator's "Bearer owner" admin bypass and refuses any other host.
 *
 *   firebase emulators:start --only auth,firestore
 *   node scripts/seed-emulator.mjs            # add or refresh accounts and demo data
 *   node scripts/seed-emulator.mjs --reset    # wipe the emulator first
 *
 * Every account's password is Test1234!
 * Demo tickets carry the realistic fault photos in docs/qa/sample-photos (stored as ticketPhotos docs,
 * the same way the app stores photos when Cloud Storage is not available).
 */
import { readFileSync, existsSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = join(dirname(fileURLToPath(import.meta.url)), "..");
const PROJECT_ID = JSON.parse(readFileSync(join(ROOT, ".firebaserc"), "utf8")).projects.default;
const FS_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
const AUTH_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";
for (const h of [FS_HOST, AUTH_HOST]) {
  if (!/^(127\.0\.0\.1|localhost):\d+$/.test(h)) throw new Error(`Refusing to seed a non-emulator host: ${h}`);
}
const DOCS = `http://${FS_HOST}/v1/projects/${PROJECT_ID}/databases/(default)/documents`;
const AUTH = `http://${AUTH_HOST}/identitytoolkit.googleapis.com/v1`;
const PASSWORD = "Test1234!";
const RESET = process.argv.includes("--reset");

const v = (x) =>
  x === null ? { nullValue: null }
  : typeof x === "string" ? { stringValue: x }
  : typeof x === "boolean" ? { booleanValue: x }
  : Number.isInteger(x) ? { integerValue: String(x) }
  : typeof x === "number" ? { doubleValue: x }
  : x instanceof Date ? { timestampValue: x.toISOString() }
  : Array.isArray(x) ? { arrayValue: { values: x.map(v) } }
  : { mapValue: { fields: Object.fromEntries(Object.entries(x).map(([k, y]) => [k, v(y)])) } };
const fields = (o) => ({ fields: Object.fromEntries(Object.entries(o).map(([k, x]) => [k, v(x)])) });

async function call(method, url, body, token = "owner") {
  const res = await fetch(url, {
    method,
    headers: token ? { "Content-Type": "application/json", Authorization: `Bearer ${token}` } : { "Content-Type": "application/json" },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${url} -> ${res.status} ${text.slice(0, 300)}`);
  return text ? JSON.parse(text) : {};
}
const put = (path, data) => call("PATCH", `${DOCS}/${path}`, fields(data));

async function ensureAccount(email, displayName) {
  try {
    const r = await call("POST", `${AUTH}/accounts:signUp?key=fake-key`, { email, password: PASSWORD, displayName, returnSecureToken: true }, null);
    return r.localId;
  } catch (e) {
    if (!String(e).includes("EMAIL_EXISTS")) throw e;
    const r = await call("POST", `${AUTH}/accounts:signInWithPassword?key=fake-key`, { email, password: PASSWORD, returnSecureToken: true }, null);
    return r.localId;
  }
}

const now = Date.now();
const H = 3600_000, D = 24 * H;
const ago = (ms) => new Date(now - ms);

// ---- QA accounts (Appendix C) ----
const QA_ACCOUNTS = [
  { email: "qa.admin@um.edu.my", name: "QA Admin", role: "ADMIN", faculty: "FSKTM", college: "OFF_CAMPUS", zone: "FSKTM" },
  { email: "qa.staff1@um.edu.my", name: "Aziz (JPPHB Plumbing)", role: "STAFF", faculty: "JPPHB", college: "OFF_CAMPUS", zone: "KK10" },
  { email: "qa.staff2@um.edu.my", name: "Mei Ling (JPPHB Contractor)", role: "STAFF", faculty: "JPPHB", college: "OFF_CAMPUS", zone: "KK8" },
  { email: "qa.newhire@um.edu.my", name: "New Hire", role: "STUDENT", faculty: "FSKTM", college: "OFF_CAMPUS", zone: "FSKTM" },
  { email: "qa.resident1@siswa.um.edu.my", name: "Resident One", role: "STUDENT", faculty: "FSKTM", college: "KK10", zone: "KK10" },
  { email: "qa.resident2@siswa.um.edu.my", name: "Resident Two", role: "STUDENT", faculty: "ENG", college: "KK10", zone: "KK10" },
  { email: "qa.resident3@siswa.um.edu.my", name: "Resident Three", role: "STUDENT", faculty: "SCIENCE", college: "KK8", zone: "KK8" },
  { email: "qa.resident4@siswa.um.edu.my", name: "Resident Four", role: "STUDENT", faculty: "MED", college: "KK8", zone: "KK8" },
];

// ---- Community leaderboard profiles (no login; from the former UmDemoSeeder) ----
const DEMO_USERS = [
  ["demo_um_alex", "Alex Tan Wei Ming", "FSKTM", "KK12", 520, 1540, 22, 16],
  ["demo_um_sarah", "Sarah Lim Jia Xin", "ENG", "KK10", 410, 1210, 18, 12],
  ["demo_um_aiman", "Aiman Hakim", "SCIENCE", "KK8", 345, 980, 15, 9],
  ["demo_um_meiling", "Chong Mei Ling", "FSKTM", "OFF_CAMPUS", 310, 870, 14, 8],
  ["demo_um_daniel", "Daniel Raj", "FPE", "KK7", 275, 740, 11, 7],
  ["demo_um_nurul", "Nurul Izzah", "MED", "KK4", 230, 620, 9, 6],
  ["demo_um_jason", "Jason Chong", "LAW", "KK1", 185, 490, 8, 5],
  ["demo_um_farah", "Farah Nadia", "ENG", "KK6", 120, 340, 5, 4],
  ["demo_um_kevin", "Kevin Wong", "SCIENCE", "OFF_CAMPUS", 75, 210, 3, 2],
];

// ---- Demo tickets with realistic photos ----
const DEMO_TICKETS = [
  { id: "demo_ticket_01", reporter: "demo_um_sarah", zone: "KK10", block: "Block B", floor: "Ground Floor", stall: "Male Cubicle 2",
    issue: "Toilet Overflow", desc: "Flush valve jammed; water overflowing the bowl onto the cubicle floor.", sev: "CRITICAL", score: 5, urgent: true,
    status: "PENDING_VERIFICATION", photo: "1_toilet_overflow.jpg", staff: "Aziz (JPPHB Plumbing)", created: 3 * H, updated: 15 * 60_000, water: 0 },
  { id: "demo_ticket_02", reporter: "demo_um_alex", zone: "FSKTM", block: "Block A", floor: "Level 1", stall: "Male Cubicle 3",
    issue: "Broken Bidet Leak", desc: "Bidet hose connector burst and keeps spraying water onto the floor.", sev: "HIGH", score: 4, urgent: true,
    status: "IN_REPAIR", photo: "2_bidet_leak.jpg", staff: "Mei Ling (JPPHB Contractor)", created: 5 * H, updated: 35 * 60_000, water: 0 },
  { id: "demo_ticket_03", reporter: "demo_um_jason", zone: "KK1", block: "Block C", floor: "Level 1", stall: "Washbasin / Sink Area",
    issue: "Clogged Sink", desc: "Washbasin drain completely blocked with standing grey water.", sev: "MEDIUM", score: 3, urgent: false,
    status: "REPORTED", photo: "3_clogged_sink.jpg", staff: null, created: 50 * 60_000, updated: 50 * 60_000, water: 0 },
  { id: "demo_ticket_04", reporter: "demo_um_aiman", zone: "KK8", block: "Block A", floor: "Ground Floor", stall: "Female Cubicle 1",
    issue: "Dry Shower / No Water", desc: "Shower has had no water since morning; tap turns but nothing comes out.", sev: "HIGH", score: 4, urgent: false,
    status: "DISPATCHED", photo: "4_dry_shower.jpg", staff: "Aziz (JPPHB Plumbing)", created: 4 * H, updated: 40 * 60_000, water: 0 },
  { id: "demo_ticket_05", reporter: "demo_um_daniel", zone: "ENG", block: "Block E", floor: "Level 2", stall: "Washbasin / Sink Area",
    issue: "Burst Pipe Flooding", desc: "Pipe under the washbasins burst; water flooding the restroom floor.", sev: "CRITICAL", score: 5, urgent: true,
    status: "REPORTED", photo: "5_burst_pipe.jpg", staff: null, created: 25 * 60_000, updated: 25 * 60_000, water: 0 },
  { id: "demo_ticket_06", reporter: "demo_um_meiling", zone: "SCIENCE", block: "Block B", floor: "Ground Floor", stall: "Male Cubicle 1",
    issue: "Toilet Overflow", desc: "Cistern kept running after flush; repaired and verified.", sev: "HIGH", score: 4, urgent: false,
    status: "RESOLVED", photo: "1_toilet_overflow.jpg", staff: "Mei Ling (JPPHB Contractor)", created: 26 * H, updated: 18 * H, water: 1920 },
];

async function main() {
  console.log(`Seeding emulator project ${PROJECT_ID} at ${FS_HOST} / ${AUTH_HOST}`);
  if (RESET) {
    await call("DELETE", `http://${FS_HOST}/emulator/v1/projects/${PROJECT_ID}/databases/(default)/documents`);
    await call("DELETE", `http://${AUTH_HOST}/emulator/v1/projects/${PROJECT_ID}/accounts`);
    console.log("Emulator data cleared.");
  }

  const uidByName = {};
  for (const a of QA_ACCOUNTS) {
    const uid = await ensureAccount(a.email, a.name);
    uidByName[a.name] = uid;
    await put(`users/${uid}`, {
      uid, email: a.email, fullName: a.name, role: a.role, faculty: a.faculty, residentialCollege: a.college,
      defaultZone: a.zone, xp: 0, waterSavedLiters: 0, reportsCount: 0, verificationsCount: 0, createdAt: ago(7 * D),
    });
    console.log(`  account ${a.email.padEnd(32)} ${a.role.padEnd(8)} uid=${uid}`);
  }

  for (const [uid, name, faculty, college, xp, water, reports, verifs] of DEMO_USERS) {
    await put(`users/${uid}`, {
      uid, fullName: name, email: `${uid.replace("demo_um_", "")}@siswa.um.edu.my`, role: "STUDENT", faculty,
      residentialCollege: college, defaultZone: college === "OFF_CAMPUS" ? faculty : college,
      xp, waterSavedLiters: water, reportsCount: reports, verificationsCount: verifs,
      unlockedBadges: ["first_drop", ...(reports >= 5 ? ["quick_reporter"] : []), ...(water >= 500 ? ["water_saver"] : [])],
      createdAt: ago(10 * D),
    });
  }
  console.log(`  ${DEMO_USERS.length} community leaderboard profiles`);

  for (const t of DEMO_TICKETS) {
    const photoPath = join(ROOT, "docs", "qa", "sample-photos", t.photo);
    let photoRef = "";
    if (existsSync(photoPath)) {
      const photoId = `demo_photo_${t.id}`;
      await put(`ticketPhotos/${photoId}`, {
        ownerUid: t.reporter, dataUri: "data:image/jpeg;base64," + readFileSync(photoPath).toString("base64"), createdAt: ago(t.created),
      });
      photoRef = `fsphoto://${photoId}`;
    }
    const history = [{ status: "REPORTED", changedBy: t.reporter, changedAt: ago(t.created) }];
    if (t.status !== "REPORTED") history.push({ status: t.status, changedBy: t.staff || t.reporter, changedAt: ago(t.updated) });
    const doc = {
      reporterUid: t.reporter, zone: t.zone, block: t.block, floor: t.floor, stallId: t.stall, issueType: t.issue,
      description: t.desc, photoUrl: photoRef, photoUrls: photoRef ? [photoRef] : [], severity: t.sev, severityScore: t.score,
      urgentDispatch: t.urgent, status: t.status, upvoteCount: 0, upvoterUids: [], verifierUids: [], requiredConfirmations: 2,
      estimatedWaterSavedLiters: t.water, createdAt: ago(t.created), updatedAt: ago(t.updated), statusHistory: history,
      aiEngine: "Gemini 2.5 Flash Vision", aiPhotoVerified: true, aiConfidence: 92,
    };
    if (t.staff) { doc.assignedStaffName = t.staff; doc.assignedStaffUid = uidByName[t.staff] || null; }
    if (["DISPATCHED", "IN_REPAIR", "PENDING_VERIFICATION", "RESOLVED"].includes(t.status)) doc.dispatchedAt = ago(t.updated + H);
    if (["PENDING_VERIFICATION", "RESOLVED"].includes(t.status)) doc.completedAt = ago(t.updated);
    if (t.status === "RESOLVED") { doc.resolvedAt = ago(t.updated); doc.resolutionType = "VERIFIED_FIX"; }
    await put(`tickets/${t.id}`, doc);
  }
  console.log(`  ${DEMO_TICKETS.length} demo tickets with realistic fault photos`);
  console.log(`Done. Password for every account: ${PASSWORD}`);
}

main().catch((e) => { console.error(e); process.exit(1); });
