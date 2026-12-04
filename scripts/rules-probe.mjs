#!/usr/bin/env node
/**
 * Security-rules probe for the XP/impact ledger and photo store (QA report KI-03, KI-06, KI-07, KI-13).
 * Sends real client writes, with real ID tokens, to the Firestore emulator. Each case says whether the
 * rules must ALLOW or DENY it; the script fails if any case comes out the other way.
 *
 *   firebase emulators:start --only auth,firestore
 *   node scripts/seed-emulator.mjs --reset
 *   node scripts/rules-probe.mjs
 *
 * EMULATOR ONLY: refuses any host that is not localhost.
 */
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = join(dirname(fileURLToPath(import.meta.url)), "..");
const PROJECT_ID = JSON.parse(readFileSync(join(ROOT, ".firebaserc"), "utf8")).projects.default;
const FS_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
const AUTH_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";
for (const h of [FS_HOST, AUTH_HOST]) {
  if (!/^(127\.0\.0\.1|localhost):\d+$/.test(h)) throw new Error(`Refusing a non-emulator host: ${h}`);
}
const DOCS = `http://${FS_HOST}/v1/projects/${PROJECT_ID}/databases/(default)/documents`;
const NAME = (p) => `projects/${PROJECT_ID}/databases/(default)/documents/${p}`;
const AUTH = `http://${AUTH_HOST}/identitytoolkit.googleapis.com/v1`;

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
const newId = (p) => p + "_" + Math.random().toString(36).slice(2, 10);
const NOW = { setToServerValue: "REQUEST_TIME" };

async function req(method, url, token, body) {
  const res = await fetch(url, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: res.status, body: await res.text() };
}
async function signIn(email) {
  const r = await req("POST", `${AUTH}/accounts:signInWithPassword?key=fake`, null, { email, password: "Test1234!", returnSecureToken: true });
  if (r.status !== 200) throw new Error(`sign-in ${email}: ${r.body}`);
  const j = JSON.parse(r.body);
  return { uid: j.localId, token: j.idToken, email };
}
const commit = (who, writes) => req("POST", `${DOCS}:commit`, who.token, { writes });
const read = async (path) => JSON.parse((await req("GET", `${DOCS}/${path}`, "owner")).body);
const num = (f) => (f ? Number(f.integerValue ?? f.doubleValue ?? 0) : 0);

// ---- write builders (the same shapes the Android client sends) ----
const setDoc = (path, data, { exists, transforms } = {}) => ({
  update: { name: NAME(path), ...fields(data) },
  ...(transforms ? { updateTransforms: transforms } : {}),
  ...(exists === undefined ? {} : { currentDocument: { exists } }),
});
const patchDoc = (path, data, transforms = []) => ({
  update: { name: NAME(path), ...fields(data) },
  updateMask: { fieldPaths: Object.keys(data) },
  ...(transforms.length ? { updateTransforms: transforms } : {}),
});
const inc = (fieldPath, n) => ({ fieldPath, increment: Number.isInteger(n) ? { integerValue: String(n) } : { doubleValue: n } });
const xpEvent = (u, type, ref, xp, liters = 0) =>
  setDoc(`xpEvents/${u.uid}_${type}_${ref}`, { uid: u.uid, type, ref, xp, liters }, { transforms: [{ fieldPath: "createdAt", ...NOW }] });
const profileClaim = (u, type, ref, incs) =>
  patchDoc(`users/${u.uid}`, { lastXpEvent: `${u.uid}_${type}_${ref}` }, incs);
const newTicket = (u, extra = {}) => ({
  reporterUid: u.uid, zone: "KK10", block: "Block B", floor: "Level 1", stallId: "Male Cubicle 1",
  issueType: "Water Leak", description: "rules probe", severity: "MEDIUM", severityScore: 3, urgentDispatch: false,
  status: "REPORTED", upvoteCount: 0, upvoterUids: [], verifierUids: [], requiredConfirmations: 2,
  photoUrl: "", photoUrls: [], createdAt: new Date(), updatedAt: new Date(), ...extra,
});

const results = [];
async function check(id, title, expect, fn) {
  const r = await fn();
  const got = r.status === 200 ? "ALLOW" : r.status === 403 ? "DENY" : `HTTP ${r.status}`;
  const pass = got === expect;
  results.push({ id, title, expect, got, pass });
  console.log(`${pass ? "PASS" : "FAIL"}  ${id.padEnd(4)} expect ${expect.padEnd(5)} got ${got.padEnd(5)}  ${title}`);
  if (!pass && r.status !== 403) console.log("      " + r.body.slice(0, 300));
}

async function main() {
  const r1 = await signIn("qa.resident1@siswa.um.edu.my");
  const r2 = await signIn("qa.resident2@siswa.um.edu.my");
  const r3 = await signIn("qa.resident3@siswa.um.edu.my");
  console.log(`Rules probe on ${PROJECT_ID} @ ${FS_HOST}\n`);

  // ---- KI-06: profile counters cannot be written directly ----
  await check("R01", "Resident sets own xp to 9999 directly", "DENY", () => commit(r1, [patchDoc(`users/${r1.uid}`, { xp: 9999 })]));
  await check("R02", "Resident adds +5000 L to another user's waterSavedLiters", "DENY",
    () => commit(r1, [patchDoc(`users/${r2.uid}`, {}, [inc("waterSavedLiters", 5000)])]));
  await check("R03", "Resident edits own name/faculty (unprotected fields)", "ALLOW",
    () => commit(r1, [patchDoc(`users/${r1.uid}`, { fullName: "Resident One", faculty: "FSKTM" })]));
  await check("R04", "Resident grants self the ADMIN role", "DENY", () => commit(r1, [patchDoc(`users/${r1.uid}`, { role: "ADMIN" })]));

  // ---- Report XP: ticket + ledger entry + profile in one batch ----
  const t1 = newId("probe");
  await check("R05", "New ticket pre-filled with 5 upvotes", "DENY",
    () => commit(r1, [setDoc(`tickets/${newId("probe")}`, newTicket(r1, { upvoteCount: 5, upvoterUids: [r1.uid] }), { exists: false })]));
  await check("R06", "Report claim of 50 XP instead of 10", "DENY", () => commit(r1, [
    setDoc(`tickets/${t1}`, newTicket(r1), { exists: false }),
    xpEvent(r1, "report", t1, 50), profileClaim(r1, "report", t1, [inc("xp", 50), inc("reportsCount", 1)])]));
  await check("R07", "Valid report: ticket + xpEvents entry + xp +10, reportsCount +1", "ALLOW", () => commit(r1, [
    setDoc(`tickets/${t1}`, newTicket(r1), { exists: false }),
    xpEvent(r1, "report", t1, 10), profileClaim(r1, "report", t1, [inc("xp", 10), inc("reportsCount", 1)])]));
  await check("R08", "Replay the same report claim (duplicate XP)", "DENY", () => commit(r1, [
    xpEvent(r1, "report", t1, 10), patchDoc(`users/${r1.uid}`, { lastXpEvent: "x" }), profileClaim(r1, "report", t1, [inc("xp", 10), inc("reportsCount", 1)])]));
  await check("R09", "Claim report XP for someone else's existing ticket", "DENY", () => commit(r1, [
    xpEvent(r1, "report", "demo_ticket_03", 10), profileClaim(r1, "report", "demo_ticket_03", [inc("xp", 10), inc("reportsCount", 1)])]));
  await check("R10", "Claim +10 XP without writing a ledger entry", "DENY", () => commit(r1, [
    profileClaim(r1, "report", newId("ghost"), [inc("xp", 10), inc("reportsCount", 1)])]));

  // ---- Upvote XP ----
  await check("R11", "Valid upvote on another resident's ticket (+3 XP)", "ALLOW", () => commit(r2, [
    patchDoc(`tickets/${t1}`, { upvoterUids: [r2.uid], upvoteCount: 1 }),
    xpEvent(r2, "upvote", t1, 3), profileClaim(r2, "upvote", t1, [inc("xp", 3)])]));
  await check("R12", "Second upvote by the same resident", "DENY", () => commit(r2, [
    patchDoc(`tickets/${t1}`, { upvoterUids: [r2.uid, r2.uid], upvoteCount: 2 }),
    xpEvent(r2, "upvote", t1, 3), profileClaim(r2, "upvote", t1, [inc("xp", 3)])]));

  // ---- Verification and water credit (KI-07, KI-13) ----
  const pending = "demo_ticket_01"; // PENDING_VERIFICATION, reported by another user
  await check("R13", "Verification with an inflated estimate (99,999 L)", "DENY", () => commit(r1, [
    patchDoc(`tickets/${pending}`, { verifierUids: [r1.uid], estimatedWaterSavedLiters: 99999 })]));
  await check("R14", "Valid first confirmation (1,920 L estimate) + verify XP +5", "ALLOW", () => commit(r1, [
    patchDoc(`tickets/${pending}`, { verifierUids: [r1.uid], estimatedWaterSavedLiters: 1920 }),
    xpEvent(r1, "verify", pending, 5), profileClaim(r1, "verify", pending, [inc("xp", 5), inc("verificationsCount", 1)])]));
  await check("R15", "Verifier claims the reporter's water credit for themselves", "DENY", () => commit(r1, [
    xpEvent(r1, "water", "demo_ticket_06", 0, 1920), profileClaim(r1, "water", "demo_ticket_06", [inc("waterSavedLiters", 1920)])]));
  await check("R16", "Reopen a ticket but leave it assigned to the same staff member", "DENY", () => commit(r2, [
    patchDoc(`tickets/${pending}`, { status: "REPORTED", urgentDispatch: true, verifierUids: [] })]));
  await check("R17", "Reopen a ticket and return it to the shared queue (unassigned)", "ALLOW", () => commit(r2, [
    patchDoc(`tickets/${pending}`, { status: "REPORTED", urgentDispatch: true, verifierUids: [], assignedStaffUid: null, assignedStaffName: null, dispatchedAt: null })]));

  // Water credit for the reporter's own resolved ticket: r3 reports, staff fixes, r3 confirms.
  const t2 = newId("probe");
  await commit(r3, [setDoc(`tickets/${t2}`, newTicket(r3), { exists: false }),
    xpEvent(r3, "report", t2, 10), profileClaim(r3, "report", t2, [inc("xp", 10), inc("reportsCount", 1)])]);
  await req("PATCH", `${DOCS}/tickets/${t2}?updateMask.fieldPaths=status`, "owner", fields({ status: "PENDING_VERIFICATION" }));
  await check("R18", "Reporter confirms the fix with the estimate (resolves the ticket)", "ALLOW", () => commit(r3, [
    patchDoc(`tickets/${t2}`, { status: "RESOLVED", resolutionType: "VERIFIED_FIX", verifierUids: [r3.uid], estimatedWaterSavedLiters: 600 }),
    xpEvent(r3, "verify", t2, 5), profileClaim(r3, "verify", t2, [inc("xp", 5), inc("verificationsCount", 1)])]));
  await check("R19", "Reporter claims more water than the ticket's estimate (5,000 L)", "DENY", () => commit(r3, [
    xpEvent(r3, "water", t2, 0, 5000), profileClaim(r3, "water", t2, [inc("waterSavedLiters", 5000)])]));
  await check("R20", "Reporter claims exactly the ticket's estimate (600 L)", "ALLOW", () => commit(r3, [
    xpEvent(r3, "water", t2, 0, 600), profileClaim(r3, "water", t2, [inc("waterSavedLiters", 600)])]));
  await check("R21", "Reporter claims the same water credit twice", "DENY", () => commit(r3, [
    xpEvent(r3, "water", t2, 0, 600), profileClaim(r3, "water", t2, [inc("waterSavedLiters", 600)])]));

  // ---- Badges ----
  await check("R22", "Self-award Water Saver (+100 XP) with < 500 L saved", "DENY", () => commit(r1, [
    xpEvent(r1, "badge", "water_saver", 100), profileClaim(r1, "badge", "water_saver", [inc("xp", 100)]),
    { transform: { document: NAME(`users/${r1.uid}`), fieldTransforms: [{ fieldPath: "unlockedBadges", appendMissingElements: { values: [v("water_saver")] } }] } }]));
  await check("R23", "Claim First Drop (+25 XP) after a first report", "ALLOW", () => commit(r1, [
    xpEvent(r1, "badge", "first_drop", 25),
    patchDoc(`users/${r1.uid}`, { lastXpEvent: `${r1.uid}_badge_first_drop` }, [inc("xp", 25),
      { fieldPath: "unlockedBadges", appendMissingElements: { values: [v("first_drop")] } }])]));
  await check("R24", "Water Saver for the reporter with 600 L saved (+100 XP)", "ALLOW", () => commit(r3, [
    xpEvent(r3, "badge", "water_saver", 100),
    patchDoc(`users/${r3.uid}`, { lastXpEvent: `${r3.uid}_badge_water_saver` }, [inc("xp", 100),
      { fieldPath: "unlockedBadges", appendMissingElements: { values: [v("water_saver")] } }])]));
  await check("R25", "Edit an existing ledger entry", "DENY", () => commit(r1, [patchDoc(`xpEvents/${r1.uid}_report_${t1}`, { xp: 1000 })]));
  await check("R26", "Read another resident's ledger entry", "DENY", () => req("GET", `${DOCS}/xpEvents/${r3.uid}_report_${t2}`, r1.token));

  // ---- KI-03: photo documents ----
  const img = "data:image/jpeg;base64," + readFileSync(join(ROOT, "docs/qa/sample-photos/3_clogged_sink.jpg")).toString("base64");
  await check("R27", "Store a JPEG thumbnail in ticketPhotos", "ALLOW", () => commit(r1, [
    setDoc(`ticketPhotos/${newId("p")}`, { ownerUid: r1.uid, dataUri: img }, { exists: false, transforms: [{ fieldPath: "createdAt", ...NOW }] })]));
  await check("R28", "Store a non-image payload in ticketPhotos", "DENY", () => commit(r1, [
    setDoc(`ticketPhotos/${newId("p")}`, { ownerUid: r1.uid, dataUri: "data:text/html;base64,PHNjcmlwdD4=" }, { exists: false, transforms: [{ fieldPath: "createdAt", ...NOW }] })]));
  await check("R29", "Store a photo under another user's uid", "DENY", () => commit(r1, [
    setDoc(`ticketPhotos/${newId("p")}`, { ownerUid: r2.uid, dataUri: img }, { exists: false, transforms: [{ fieldPath: "createdAt", ...NOW }] })]));
  await check("R30", "Store an oversized photo (> 400 KB)", "DENY", () => commit(r1, [
    setDoc(`ticketPhotos/${newId("p")}`, { ownerUid: r1.uid, dataUri: "data:image/jpeg;base64," + "A".repeat(420000) }, { exists: false, transforms: [{ fieldPath: "createdAt", ...NOW }] })]));

  // ---- final balances ----
  const bal = async (u) => { const d = (await read(`users/${u.uid}`)).fields; return `xp=${num(d.xp)} reports=${num(d.reportsCount)} verifs=${num(d.verificationsCount)} water=${num(d.waterSavedLiters)}L`; };
  console.log(`\nresident1 ${await bal(r1)}  (expected xp=40: report 10 + verify 5 + first_drop 25)`);
  console.log(`resident2 ${await bal(r2)}  (expected xp=3: one upvote)`);
  console.log(`resident3 ${await bal(r3)}  (expected xp=115, water=600L: report 10 + verify 5 + water_saver 100)`);
  const failed = results.filter((r) => !r.pass).length;
  console.log(`\n${results.length - failed}/${results.length} cases behaved as expected.`);
  process.exit(failed ? 1 : 0);
}
main().catch((e) => { console.error(e); process.exit(1); });
