#!/usr/bin/env node
/**
 * UM JieSync - NFR 1 Performance & Peak Load Test
 * "The app backend shall load the main dashboard and submit reports within 3 seconds
 *  under a concurrent load of at least 100 UM users."
 *
 * Zero dependencies (Node 18+, uses built-in fetch). Talks to Firestore/Auth over REST and
 * replays the exact queries the Android app runs on its dashboard (DataManager.java):
 *   1. users/{uid}                                  (profile listener)
 *   2. users orderBy xp DESC limit 60               (leaderboard listener)
 *   3. tickets where status IN [active statuses] limit 200   (active tickets listener, KI-03)
 *   4. tickets where reporterUid == uid limit 30    (personal history listener)
 * and the report-submit writes, as the app does them since the KI-03/KI-06 fixes:
 *   a. ticketPhotos/{id}  the photo thumbnail in its own document (Cloud Storage fallback)
 *   b. one batch: tickets/{id} (photoUrl = "fsphoto://{id}") + xpEvents ledger entry + users/{uid} xp/reportsCount
 * plus photo_view: reading one ticketPhotos document, as when a resident opens a ticket's photo.
 *
 * MODES
 *   --target emulator  (default) Firebase Local Emulator Suite (Auth :9099, Firestore :8080).
 *                      Creates N real test users, seeds tickets, measures dashboard + submit.
 *                      Uses the project's real firestore.rules, so rule evaluation cost is included.
 *   --target live      Real Firestore of the .firebaserc project (jiesync-yz) over the internet. READS ONLY (dashboard).
 *                      Needs one test account: set LOADTEST_EMAIL / LOADTEST_PASSWORD.
 *                      Writes are skipped because client rules forbid deleting tickets, so test
 *                      tickets would pollute the real Operations queue.
 *                      Cost: ~ users x rounds x (62 + active tickets) reads (Spark free tier = 50k/day).
 *
 * USAGE
 *   # Emulator (terminal 1):  firebase emulators:start --only auth,firestore
 *   # Emulator (terminal 2):  node loadtest/nfr1-load-test.mjs --users 100 --rounds 3
 *   # Live (PowerShell):      $env:LOADTEST_EMAIL="qa@test.com"; $env:LOADTEST_PASSWORD="..."
 *                             node loadtest/nfr1-load-test.mjs --target live --users 100 --rounds 1
 *
 * OUTPUT  loadtest/results/<timestamp>/{report.html, summary.md, samples.csv}
 */

import { readFileSync, mkdirSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { performance } from "node:perf_hooks";

const ROOT = join(dirname(fileURLToPath(import.meta.url)), "..");

// ---------- CLI ----------
const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, a, i, arr) => {
    if (a.startsWith("--")) acc.push([a.slice(2), arr[i + 1] && !arr[i + 1].startsWith("--") ? arr[i + 1] : "true"]);
    return acc;
  }, [])
);
const TARGET = (args.target || "emulator").toLowerCase();
const USERS = parseInt(args.users || "100", 10);
const ROUNDS = parseInt(args.rounds || (TARGET === "live" ? "1" : "3"), 10);
const SEED_TICKETS = parseInt(args.seed || "40", 10);
const PHOTO_KB = parseInt(args["photo-kb"] || "60", 10); // base64 thumbnail size in ticketPhotos/{id}
const ACTIVE_LIMIT = 200; // DataManager.ACTIVE_TICKETS_LIMIT
const THRESHOLD_MS = 3000;
const IS_LIVE = TARGET === "live";

const PROJECT_ID = JSON.parse(readFileSync(join(ROOT, ".firebaserc"), "utf8")).projects.default;
const FS_BASE = IS_LIVE ? "https://firestore.googleapis.com/v1" : `http://${args["fs-host"] || "127.0.0.1:8080"}/v1`;
const AUTH_BASE = IS_LIVE
  ? "https://identitytoolkit.googleapis.com/v1"
  : `http://${args["auth-host"] || "127.0.0.1:9099"}/identitytoolkit.googleapis.com/v1`;
const API_KEY = IS_LIVE
  ? JSON.parse(readFileSync(join(ROOT, "app", "google-services.json"), "utf8")).client[0].api_key[0].current_key
  : "emulator-fake-key";
const DOCS = `${FS_BASE}/projects/${PROJECT_ID}/databases/(default)/documents`;
const DOC_NAME = (path) => `projects/${PROJECT_ID}/databases/(default)/documents/${path}`;
const newId = () => Array.from({ length: 20 }, () => "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"[Math.floor(Math.random() * 62)]).join("");
const photoIds = []; // ticketPhotos written so far, for photo_view

const ACTIVE_STATUSES = ["REPORTED", "DISPATCHED", "IN_REPAIR", "PENDING_VERIFICATION"];
const ZONES = ["KK1", "KK4", "KK8", "KK12", "FSKTM", "ENG", "LIBRARY"];
const ISSUES = [
  ["Toilet Overflow", "CRITICAL", 5, true],
  ["Broken Bidet Leak", "HIGH", 4, true],
  ["Clogged Sink", "MEDIUM", 3, false],
  ["Dry Shower / No Water", "HIGH", 4, false],
];

// ---------- helpers ----------
// The live Firebase API key is restricted to the Android app (package + signing SHA-1), so live sign-in
// sends the same identity headers the app does. Default: the shared team debug key (not secret).
const ANDROID_HEADERS = IS_LIVE
  ? { "X-Android-Package": "my.edu.um.jiesync",
      "X-Android-Cert": process.env.LOADTEST_ANDROID_CERT || "8354073126C7C74868909DFC40D1C724EB2B969C" }
  : {};

async function http(method, url, token, body) {
  const res = await fetch(url, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}),
               ...(url.includes("key=") ? ANDROID_HEADERS : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${url.replace(API_KEY, "***")} -> ${res.status} ${text.slice(0, 200)}`);
  return text ? JSON.parse(text) : {};
}

const v = (x) =>
  typeof x === "string" ? { stringValue: x }
  : typeof x === "boolean" ? { booleanValue: x }
  : Number.isInteger(x) ? { integerValue: String(x) }
  : typeof x === "number" ? { doubleValue: x }
  : x instanceof Date ? { timestampValue: x.toISOString() }
  : Array.isArray(x) ? { arrayValue: { values: x.map(v) } }
  : { nullValue: null };
const fields = (o) => ({ fields: Object.fromEntries(Object.entries(o).map(([k, x]) => [k, v(x)])) });

const runQuery = (token, structuredQuery) => http("POST", `${DOCS}:runQuery`, token, { structuredQuery });

async function signUp(i) {
  const r = await http("POST", `${AUTH_BASE}/accounts:signUp?key=${API_KEY}`, null, {
    email: `loadtest.user${i}.${Date.now()}@siswa.um.edu.my`, password: "LoadTest#2026", returnSecureToken: true,
  });
  return { uid: r.localId, token: r.idToken };
}

async function signIn(email, password) {
  const r = await http("POST", `${AUTH_BASE}/accounts:signInWithPassword?key=${API_KEY}`, null, {
    email, password, returnSecureToken: true,
  });
  return { uid: r.localId, token: r.idToken };
}

function ticketDoc(uid, i, photoRef) {
  const [issue, severity, score, urgent] = ISSUES[i % ISSUES.length];
  const now = new Date();
  return fields({
    reporterUid: uid, zone: ZONES[i % ZONES.length], block: "Block A", floor: "Level 1",
    stallId: `Cubicle ${1 + (i % 6)}`, issueType: issue, severity, severityScore: score, urgentDispatch: urgent,
    description: "NFR1 load test report", status: "REPORTED", upvoteCount: 0, upvoterUids: [],
    verifierUids: [], requiredConfirmations: 2, loadTest: true,
    photoUrl: photoRef, photoUrls: [photoRef],
    createdAt: now, updatedAt: now,
  });
}

// One "dashboard load" = all 4 dashboard queries in parallel, timed until the last one returns
async function dashboardLoad(u) {
  const t0 = performance.now();
  await Promise.all([
    http("GET", `${DOCS}/users/${u.uid}`, u.token).catch((e) => { if (!String(e).includes("404")) throw e; }),
    runQuery(u.token, { from: [{ collectionId: "users" }], orderBy: [{ field: { fieldPath: "xp" }, direction: "DESCENDING" }], limit: 60 }),
    runQuery(u.token, {
      from: [{ collectionId: "tickets" }],
      where: { fieldFilter: { field: { fieldPath: "status" }, op: "IN", value: v(ACTIVE_STATUSES) } },
      limit: ACTIVE_LIMIT,
    }),
    runQuery(u.token, {
      from: [{ collectionId: "tickets" }],
      where: { fieldFilter: { field: { fieldPath: "reporterUid" }, op: "EQUAL", value: v(u.uid) } },
      limit: 30,
    }),
  ]);
  return performance.now() - t0;
}

async function submitReport(u, i) {
  const t0 = performance.now();
  // a. photo document (PhotoStore.saveFallback)
  const photoId = newId();
  await http("POST", `${DOCS}:commit`, u.token, { writes: [{
    update: { name: DOC_NAME(`ticketPhotos/${photoId}`), ...fields({ ownerUid: u.uid, dataUri: "data:image/jpeg;base64," + "A".repeat(PHOTO_KB * 1024) }) },
    updateTransforms: [{ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" }],
    currentDocument: { exists: false },
  }] });
  photoIds.push(photoId);
  // b. ticket + XP ledger entry + profile counters in one batch (DataManager.writeIncidentTicketToFirestore)
  const ticketId = newId();
  const eventId = `${u.uid}_report_${ticketId}`;
  await http("POST", `${DOCS}:commit`, u.token, { writes: [
    { update: { name: DOC_NAME(`tickets/${ticketId}`), ...ticketDoc(u.uid, i, `fsphoto://${photoId}`) }, currentDocument: { exists: false } },
    { update: { name: DOC_NAME(`xpEvents/${eventId}`), ...fields({ uid: u.uid, type: "report", ref: ticketId, xp: 10, liters: 0 }) },
      updateTransforms: [{ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" }], currentDocument: { exists: false } },
    { update: { name: DOC_NAME(`users/${u.uid}`), ...fields({ lastXpEvent: eventId }) }, updateMask: { fieldPaths: ["lastXpEvent"] },
      updateTransforms: [{ fieldPath: "xp", increment: { integerValue: "10" } }, { fieldPath: "reportsCount", increment: { integerValue: "1" } }],
      currentDocument: { exists: true } },
  ] });
  return performance.now() - t0;
}

// Opening one ticket photo (RemoteImageLoader fetches ticketPhotos/{id} on demand)
async function photoView(u, i) {
  const id = photoIds[i % photoIds.length];
  const t0 = performance.now();
  await http("GET", `${DOCS}/ticketPhotos/${id}`, u.token);
  return performance.now() - t0;
}

function stats(arr) {
  const s = [...arr].sort((a, b) => a - b);
  const p = (q) => (s.length ? s[Math.min(s.length - 1, Math.ceil(q * s.length) - 1)] : NaN);
  return {
    n: s.length, min: s[0], p50: p(0.5), p90: p(0.9), p95: p(0.95), p99: p(0.99), max: s[s.length - 1],
    avg: s.reduce((a, b) => a + b, 0) / (s.length || 1),
    under: s.length ? (100 * s.filter((x) => x < THRESHOLD_MS).length) / s.length : 0,
  };
}

// ---------- main ----------
async function main() {
  console.log(`UM JieSync NFR1 load test | target=${TARGET} project=${PROJECT_ID} users=${USERS} rounds=${ROUNDS}`);
  if (IS_LIVE && (!process.env.LOADTEST_EMAIL || !process.env.LOADTEST_PASSWORD)) {
    console.error("Live mode needs LOADTEST_EMAIL and LOADTEST_PASSWORD (a normal test account).");
    process.exit(1);
  }

  // 1. Virtual users
  let users;
  if (IS_LIVE) {
    const one = await signIn(process.env.LOADTEST_EMAIL, process.env.LOADTEST_PASSWORD);
    users = Array.from({ length: USERS }, () => one); // one signed-in account, 100 concurrent sessions
  } else {
    // Start from an empty emulator database so runs are comparable
    const emuHost = args["fs-host"] || "127.0.0.1:8080";
    await fetch(`http://${emuHost}/emulator/v1/projects/${PROJECT_ID}/databases/(default)/documents`, { method: "DELETE" });
    console.log(`Creating ${USERS} emulator users...`);
    users = await Promise.all(Array.from({ length: USERS }, (_, i) => signUp(i)));
    await Promise.all(users.map((u, i) =>
      http("PATCH", `${DOCS}/users/${u.uid}`, u.token, fields({
        name: `Load Tester ${i}`, email: `loadtest${i}@siswa.um.edu.my`, role: "STUDENT", xp: 0,
        defaultZone: ZONES[i % ZONES.length], waterSavedLiters: 0, reportsCount: 0, verificationsCount: 0,
      }))));
    console.log(`Seeding ${SEED_TICKETS} active tickets...`);
    await Promise.all(Array.from({ length: SEED_TICKETS }, (_, i) => submitReport(users[i % USERS], i)));
  }

  // 2. Warm-up (connection setup, not measured)
  await dashboardLoad(users[0]);

  // 3. Measured rounds: all users fire at the same instant
  const samples = []; // {round, vu, op, ms, ok, err}
  for (let r = 1; r <= ROUNDS; r++) {
    console.log(`Round ${r}/${ROUNDS}: ${USERS} concurrent users...`);
    await Promise.all(users.map(async (u, vu) => {
      try {
        samples.push({ round: r, vu, op: "dashboard_load", ms: await dashboardLoad(u), ok: true });
      } catch (e) {
        samples.push({ round: r, vu, op: "dashboard_load", ms: NaN, ok: false, err: String(e.message || e) });
      }
      if (!IS_LIVE) {
        try {
          samples.push({ round: r, vu, op: "submit_report", ms: await submitReport(u, r * 1000 + vu), ok: true });
        } catch (e) {
          samples.push({ round: r, vu, op: "submit_report", ms: NaN, ok: false, err: String(e.message || e) });
        }
        try {
          samples.push({ round: r, vu, op: "photo_view", ms: await photoView(u, r * 1000 + vu), ok: true });
        } catch (e) {
          samples.push({ round: r, vu, op: "photo_view", ms: NaN, ok: false, err: String(e.message || e) });
        }
      }
    }));
  }

  // 4. Report
  const ops = [...new Set(samples.map((s) => s.op))];
  const rows = ops.map((op) => {
    const all = samples.filter((s) => s.op === op);
    const ok = all.filter((s) => s.ok).map((s) => s.ms);
    return { op, errors: all.length - ok.length, ...stats(ok) };
  });
  const pass = rows.every((r) => r.errors === 0 && r.p95 < THRESHOLD_MS);
  const f = (x) => (Number.isFinite(x) ? Math.round(x).toString() : "-");

  const table = [
    "| Operation | Requests | Errors | Min | Avg | p50 | p90 | p95 | p99 | Max | % < 3s |",
    "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ...rows.map((r) => `| ${r.op} | ${r.n + r.errors} | ${r.errors} | ${f(r.min)} | ${f(r.avg)} | ${f(r.p50)} | ${f(r.p90)} | ${f(r.p95)} | ${f(r.p99)} | ${f(r.max)} | ${r.under.toFixed(1)}% |`),
  ].join("\n");

  const stamp = new Date().toISOString().replace(/[:.]/g, "-").slice(0, 19);
  const outDir = join(ROOT, "loadtest", "results", `${stamp}_${TARGET}`);
  mkdirSync(outDir, { recursive: true });

  const meta = `- Date: ${new Date().toString()}\n- Target: ${TARGET} (${IS_LIVE ? "Cloud Firestore, internet" : "Firebase Local Emulator Suite"})\n- Project: ${PROJECT_ID}\n- Concurrent virtual users: ${USERS}\n- Rounds: ${ROUNDS}\n- Photo thumbnail per submit: ${IS_LIVE ? "n/a (reads only)" : PHOTO_KB + " KB, stored in ticketPhotos (not in the ticket)"}
- Active-ticket query limit: ${ACTIVE_LIMIT}\n- Node ${process.version}, ${process.platform}`;
  const verdict = pass ? "PASS: p95 < 3000 ms, 0 errors" : "FAIL: p95 >= 3000 ms or errors occurred";
  const errorsList = samples.filter((s) => !s.ok).slice(0, 10).map((s) => `- ${s.op} (vu ${s.vu}): ${s.err}`).join("\n");

  const md = `# UM JieSync NFR 1 Load Test Results\n\n${meta}\n\n## Latency (ms)\n\n${table}\n\n**Verdict:** ${verdict}\n${errorsList ? `\n## First errors\n\n${errorsList}\n` : ""}`;
  writeFileSync(join(outDir, "summary.md"), md);
  writeFileSync(join(outDir, "samples.csv"),
    "round,vu,operation,latency_ms,ok,error\n" +
    samples.map((s) => `${s.round},${s.vu},${s.op},${Number.isFinite(s.ms) ? s.ms.toFixed(1) : ""},${s.ok},"${(s.err || "").replace(/"/g, "'")}"`).join("\n"));
  writeFileSync(join(outDir, "report.html"), htmlReport(rows, samples, meta, verdict, pass));

  console.log("\n" + table + "\n\n" + verdict);
  if (errorsList) console.log("\nFirst errors:\n" + errorsList);
  console.log(`\nSaved: ${outDir}`);
  process.exit(pass ? 0 : 2);
}

function htmlReport(rows, samples, meta, verdict, pass) {
  const W = 900, H = 340, PAD = 50;
  const ok = samples.filter((s) => s.ok);
  const maxY = Math.max(THRESHOLD_MS * 1.15, ...ok.map((s) => s.ms));
  const colors = { dashboard_load: "#2563EB", submit_report: "#047857", photo_view: "#B45309" };
  const x = (i, n) => PAD + ((W - 2 * PAD) * i) / Math.max(1, n - 1);
  const y = (ms) => H - PAD - ((H - 2 * PAD) * ms) / maxY;
  const pts = Object.keys(colors).map((op) => {
    const list = ok.filter((s) => s.op === op);
    return list.map((s, i) => `<circle cx="${x(i, list.length).toFixed(1)}" cy="${y(s.ms).toFixed(1)}" r="3" fill="${colors[op]}" opacity="0.75"><title>${op} round ${s.round} vu ${s.vu}: ${Math.round(s.ms)} ms</title></circle>`).join("");
  }).join("");
  const ticks = [0, 0.25, 0.5, 0.75, 1].map((t) => {
    const ms = Math.round(maxY * t);
    return `<line x1="${PAD}" x2="${W - PAD}" y1="${y(ms)}" y2="${y(ms)}" stroke="#E2E8F0"/><text x="${PAD - 6}" y="${y(ms) + 4}" text-anchor="end" font-size="11" fill="#64748B">${ms}</text>`;
  }).join("");
  const svg = `<svg viewBox="0 0 ${W} ${H}" width="100%" role="img" aria-label="Latency per request">
    ${ticks}
    <line x1="${PAD}" x2="${W - PAD}" y1="${y(THRESHOLD_MS)}" y2="${y(THRESHOLD_MS)}" stroke="#DC2626" stroke-width="2" stroke-dasharray="6 4"/>
    <text x="${W - PAD}" y="${y(THRESHOLD_MS) - 6}" text-anchor="end" font-size="12" fill="#DC2626">3 s NFR threshold</text>
    ${pts}
    <text x="${W / 2}" y="${H - 12}" text-anchor="middle" font-size="12" fill="#475569">Requests (all virtual users, all rounds)</text>
    <text x="14" y="${H / 2}" transform="rotate(-90 14 ${H / 2})" text-anchor="middle" font-size="12" fill="#475569">Latency (ms)</text>
  </svg>`;
  const f = (n) => (Number.isFinite(n) ? Math.round(n) : "-");
  const tr = rows.map((r) => `<tr><td>${r.op}</td><td>${r.n + r.errors}</td><td>${r.errors}</td><td>${f(r.min)}</td><td>${f(r.avg)}</td><td>${f(r.p50)}</td><td>${f(r.p90)}</td><td>${f(r.p95)}</td><td>${f(r.p99)}</td><td>${f(r.max)}</td><td>${r.under.toFixed(1)}%</td></tr>`).join("");
  return `<!DOCTYPE html><html><head><meta charset="utf-8"><title>UM JieSync NFR1 Load Test</title>
<style>body{font-family:Segoe UI,Arial,sans-serif;max-width:960px;margin:32px auto;color:#0F172A;padding:0 16px}
table{border-collapse:collapse;width:100%;font-size:14px}th,td{border:1px solid #CBD5E1;padding:6px 8px;text-align:right}
th:first-child,td:first-child{text-align:left}th{background:#F1F5F9}.v{font-weight:600;padding:10px 14px;border-radius:8px;
background:${pass ? "#DCFCE7" : "#FEE2E2"};color:${pass ? "#166534" : "#991B1B"};display:inline-block}
.legend span{display:inline-block;margin-right:16px;font-size:13px}.legend i{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:6px}</style></head>
<body><h1>UM JieSync: NFR 1 Load Test (100 concurrent users, &lt; 3 s)</h1>
<pre>${meta}</pre><p class="v">${verdict}</p><h2>Latency summary (ms)</h2>
<table><tr><th>Operation</th><th>Requests</th><th>Errors</th><th>Min</th><th>Avg</th><th>p50</th><th>p90</th><th>p95</th><th>p99</th><th>Max</th><th>% &lt; 3 s</th></tr>${tr}</table>
<h2>Every request</h2><div class="legend"><span><i style="background:#2563EB"></i>dashboard_load</span><span><i style="background:#047857"></i>submit_report</span><span><i style="background:#B45309"></i>photo_view</span></div>
${svg}</body></html>`;
}

main().catch((e) => { console.error(e); process.exit(1); });
