// Tests for firestore.rules: share IDs, finding a patient by email, doctors' requests to patients, and the plans they send.
//
// Runs against the Firestore emulator on this computer, never the live project:
//   npx firebase-tools emulators:exec --only firestore --project demo-physiosaathi "node --test firestore-tests/rules.test.mjs"
// (needs Java 21 or newer). Nothing to install: it talks to the emulator's REST API directly.

import { test, beforeEach } from 'node:test'
import assert from 'node:assert/strict'

const HOST = process.env.FIRESTORE_EMULATOR_HOST
const PROJECT = process.env.GCLOUD_PROJECT ?? 'demo-physiosaathi'
if (!HOST) throw new Error('Run this through "firebase emulators:exec", as the top of the file says.')

const ROOT = `projects/${PROJECT}/databases/(default)/documents`
const API = `http://${HOST}/v1/${ROOT}`
const NOW = { now: true }
const DAY = 24 * 60 * 60 * 1000

// ----- people --------------------------------------------------------------------------

const person = (uid, role, name, shareId, verified = true) =>
  ({ uid, role, name, shareId, verified, email: `${uid}@example.com` })
const mansi = person('mansi', 'PATIENT', 'Mansi', 'PT-2345-6789')
const gurpreet = person('gurpreet', 'PATIENT', 'Gurpreet', 'PT-AAAA-BBBB')
const singh = person('singh', 'DOCTOR', 'Dr Singh', 'DR-CCCC-DDDD')
const kaur = person('kaur', 'DOCTOR', 'Dr Kaur', 'DR-EEEE-FFFF')
const ADMIN = 'owner'

function bearer(who) {
  if (who === ADMIN) return 'owner'
  const part = (o) => Buffer.from(JSON.stringify(o)).toString('base64url')
  const seconds = Math.floor(Date.now() / 1000)
  return `${part({ alg: 'none', typ: 'JWT' })}.${part({
    sub: who.uid, user_id: who.uid, email: who.email, email_verified: who.verified,
    iss: `https://securetoken.google.com/${PROJECT}`, aud: PROJECT,
    iat: seconds, exp: seconds + 3600, firebase: { sign_in_provider: 'password', identities: {} },
  })}.`
}

// ----- the REST API, made short --------------------------------------------------------

const value = (v) =>
  v === null ? { nullValue: null }
    : v instanceof Date ? { timestampValue: v.toISOString() }
      : typeof v === 'number' ? { integerValue: String(v) }
      : { stringValue: v }

function fieldsOf(data) {
  const plain = Object.entries(data).filter(([, v]) => v !== NOW)
  const stamped = Object.entries(data).filter(([, v]) => v === NOW)
  return {
    fields: Object.fromEntries(plain.map(([k, v]) => [k, value(v)])),
    mask: plain.map(([k]) => k),
    updateTransforms: stamped.map(([fieldPath]) => ({ fieldPath, setToServerValue: 'REQUEST_TIME' })),
  }
}

const set = (path, data) => {
  const { fields, updateTransforms } = fieldsOf(data)
  return { update: { name: `${ROOT}/${path}`, fields }, updateTransforms }
}
const update = (path, data) => {
  const { fields, mask, updateTransforms } = fieldsOf(data)
  return {
    update: { name: `${ROOT}/${path}`, fields }, updateMask: { fieldPaths: mask },
    updateTransforms, currentDocument: { exists: true },
  }
}
const del = (path) => ({ delete: `${ROOT}/${path}` })

async function call(who, url, body) {
  const response = await fetch(url, {
    method: body ? 'POST' : 'GET',
    headers: { Authorization: `Bearer ${bearer(who)}`, 'Content-Type': 'application/json' },
    body: body && JSON.stringify(body),
  })
  return { status: response.status, body: await response.json() }
}
const commit = (who, ...writes) => call(who, `${API}:commit`, { writes })
const get = (who, path) => call(who, `${API}/${path}`)
const query = (who, parent, collectionId, field, equals, allDescendants = false) =>
  call(who, `${API}${parent ? `/${parent}` : ''}:runQuery`, {
    structuredQuery: {
      from: [{ collectionId, allDescendants }],
      ...(field && { where: { fieldFilter: { field: { fieldPath: field }, op: 'EQUAL', value: value(equals) } } }),
    },
  })

const statusOf = (r) => (Array.isArray(r.body) ? r.body[0]?.error?.code : null) ?? r.status
async function allowed(promise) {
  const r = await promise
  assert.equal(statusOf(r), 200, `should be allowed: ${JSON.stringify(r.body)}`)
  return r
}
async function refused(promise) {
  const r = await promise
  assert.equal(statusOf(r), 403, `should be refused, was ${statusOf(r)}: ${JSON.stringify(r.body)}`)
}
const exists = async (path) => (await get(ADMIN, path)).status === 200

// ----- what the app writes (keep in step with FirebaseServer.kt) -------------------------

const entry = (who, extra = {}) =>
  ({ email: who.email, name: who.name, role: who.role, createdAt: NOW, updatedAt: NOW, ...extra })

const takeId = (who, id = who.shareId, role = who.role) => [
  set(`shareIds/${id}`, { uid: who.uid, role, createdAt: NOW }),
  update(`users/${who.uid}`, { shareId: id, email: who.email, updatedAt: NOW }),
]

const emailPath = (who) => `patientEmails/${who.email.toLowerCase()}`
const listEmail = (who, extra = {}) =>
  set(emailPath(who), { uid: who.uid, shareId: who.shareId, createdAt: NOW, ...extra })

const requestPath = (doctor, patient) => `users/${patient.uid}/requests/${doctor.uid}`
const ask = (doctor, patient, extra = {}) => set(requestPath(doctor, patient), {
  doctorUid: doctor.uid, doctorShareId: doctor.shareId, doctorName: doctor.name, doctorEmail: doctor.email,
  patientUid: patient.uid, patientShareId: patient.shareId, status: 'PENDING', createdAt: NOW, decidedAt: null,
  ...extra,
})
const stamp = (who) => set(`users/${who.uid}/throttle/request`, { at: NOW })

const member = (doctor, patient, extra = {}) => set(`users/${patient.uid}/members/${doctor.uid}`, {
  role: 'DOCTOR', memberEmail: doctor.email, memberName: doctor.name, memberShareId: doctor.shareId,
  createdAt: NOW, ...extra,
})
const mirror = (doctor, patient, extra = {}) => set(`users/${doctor.uid}/patients/${patient.uid}`, {
  role: 'DOCTOR', patientEmail: patient.email, patientName: patient.name, patientShareId: patient.shareId,
  createdAt: NOW, ...extra,
})
const accept = (doctor, patient) =>
  [del(requestPath(doctor, patient)), member(doctor, patient), mirror(doctor, patient)]
const decline = (doctor, patient) =>
  update(requestPath(doctor, patient), { status: 'DECLINED', decidedAt: NOW })
const declinedAgo = (doctor, patient, millis) => commit(ADMIN,
  update(requestPath(doctor, patient), { status: 'DECLINED', decidedAt: new Date(Date.now() - millis) }))

beforeEach(async () => {
  await fetch(`http://${HOST}/emulator/v1/${ROOT}`, { method: 'DELETE' })
  for (const who of [mansi, gurpreet, singh, kaur]) {
    await allowed(commit(who, set(`users/${who.uid}`, entry(who))))
    await allowed(commit(who, ...takeId(who)))
  }
  await allowed(commit(ADMIN, set('users/mansi/backup/current', { encoding: 'records-v1' }),
    set('users/mansi/records/profile', { patientName: 'Mansi' })))
})

// ----- share IDs -------------------------------------------------------------------------

test('an account cannot be made with an ID already in it, or take one without registering it', async () => {
  const fresh = person('fresh', 'PATIENT', 'Fresh', 'PT-9999-9999')
  await refused(commit(fresh, set('users/fresh', entry(fresh, { shareId: fresh.shareId }))))
  await allowed(commit(fresh, set('users/fresh', entry(fresh))))
  await refused(commit(fresh, takeId(fresh)[0]))
  await refused(commit(fresh, takeId(fresh)[1]))
  await allowed(commit(fresh, ...takeId(fresh)))
})

test('an ID somebody has cannot be taken by anybody else', async () => {
  const fresh = person('fresh', 'PATIENT', 'Fresh')
  await allowed(commit(fresh, set('users/fresh', entry(fresh))))
  await refused(commit(fresh, ...takeId(fresh, mansi.shareId)))
  await refused(commit(fresh, update('users/fresh', { shareId: mansi.shareId, email: fresh.email, updatedAt: NOW })))
})

test('an ID is for good: not changed, not dropped, not a second one', async () => {
  await refused(commit(mansi, ...takeId(mansi, 'PT-7777-7777')))
  await refused(commit(mansi, del(`shareIds/${mansi.shareId}`)))
  await refused(commit(mansi, set('users/mansi', entry(mansi))))
  // Everything else about the entry can still be saved, as older versions of the app do.
  await allowed(commit(mansi, update('users/mansi', {
    name: 'Mansi K', email: mansi.email, role: 'PATIENT', updatedAt: NOW,
  })))
})

test('the prefix and the role have to be the real ones, and family get no ID', async () => {
  const fresh = person('fresh', 'PATIENT', 'Fresh')
  await allowed(commit(fresh, set('users/fresh', entry(fresh))))
  await refused(commit(fresh, ...takeId(fresh, 'DR-9999-9999', 'DOCTOR')))
  await refused(commit(fresh, ...takeId(fresh, 'DR-9999-9999', 'PATIENT')))
  for (const bad of ['PT-0000-1111', 'PT-99999999', 'pt-9999-9999', 'PT-9999-99999']) {
    await refused(commit(fresh, ...takeId(fresh, bad)))
  }
  const aunt = person('aunt', 'FAMILY', 'Aunt')
  await allowed(commit(aunt, set('users/aunt', entry(aunt))))
  await refused(commit(aunt, ...takeId(aunt, 'PT-9999-9999', 'PATIENT')))
  await refused(commit(aunt, ...takeId(aunt, 'PT-9999-9999', 'FAMILY')))
})

test('an ID can be looked up by a verified person who has it, and never listed', async () => {
  await allowed(get(singh, `shareIds/${mansi.shareId}`))
  await refused(get({ ...singh, verified: false }, `shareIds/${mansi.shareId}`))
  await refused(query(singh, '', 'shareIds'))
  // It says whose it is and nothing about them.
  const { body } = await get(singh, `shareIds/${mansi.shareId}`)
  assert.deepEqual(Object.keys(body.fields).sort(), ['createdAt', 'role', 'uid'])
})

// ----- finding a patient by email ------------------------------------------------------------

test('a patient lists their own verified address, and it gives a doctor the ID and nothing more', async () => {
  await allowed(commit(mansi, listEmail(mansi)))
  await allowed(commit(mansi, listEmail(mansi)))
  const { body } = await allowed(get(singh, emailPath(mansi)))
  assert.deepEqual(Object.keys(body.fields).sort(), ['createdAt', 'shareId', 'uid'])
  assert.equal(body.fields.shareId.stringValue, mansi.shareId)
  await refused(get(singh, 'users/mansi'))
  // An address nobody listed is a plain "no", not a refusal.
  assert.equal((await get(singh, emailPath(gurpreet))).status, 404)
})

test('an address signed up with in capitals is listed in small letters', async () => {
  const capitals = { ...mansi, email: 'Mansi@Example.com' }
  await allowed(commit(capitals, listEmail(capitals)))
  await refused(commit(capitals, set('patientEmails/Mansi@Example.com',
    { uid: capitals.uid, shareId: capitals.shareId, createdAt: NOW })))
})

test('addresses cannot be listed out, or looked up without a verified one', async () => {
  await allowed(commit(mansi, listEmail(mansi)))
  await refused(query(singh, '', 'patientEmails'))
  await refused(query(singh, '', 'patientEmails', 'uid', 'mansi'))
  await refused(get({ ...singh, verified: false }, emailPath(mansi)))
})

test('nobody can stand in for somebody else', async () => {
  await refused(commit({ ...mansi, verified: false }, listEmail(mansi)))
  await refused(commit(gurpreet, set(emailPath(mansi), { uid: 'gurpreet', shareId: gurpreet.shareId, createdAt: NOW })))
  await refused(commit(mansi, listEmail(mansi, { shareId: gurpreet.shareId })))
  await refused(commit(mansi, listEmail(mansi, { uid: 'gurpreet' })))
  await refused(commit(mansi, listEmail(mansi, { name: 'Mansi' })))
  await refused(commit(mansi, listEmail(mansi, { createdAt: new Date(0) })))
  await refused(commit(singh, listEmail(singh)))
  await allowed(commit(mansi, listEmail(mansi)))
  await refused(commit(gurpreet, del(emailPath(mansi))))
  await refused(commit(singh, del(emailPath(mansi))))
})

test('an address goes with its account, listed or not, and whoever has it next can list it', async () => {
  await allowed(commit({ ...gurpreet, verified: false }, del(emailPath(gurpreet))))
  await allowed(commit(mansi, listEmail(mansi)))
  await allowed(commit(mansi, del(emailPath(mansi))))
  await commit(ADMIN, set(emailPath(mansi), { uid: 'an-account-that-is-gone', shareId: 'PT-9999-9999' }))
  await allowed(commit(mansi, listEmail(mansi)))
})

test('a request may say which address found the patient, if it did', async () => {
  await refused(commit(singh, ask(singh, mansi, { patientEmail: mansi.email }), stamp(singh)))
  await allowed(commit(mansi, listEmail(mansi)))
  await allowed(commit(gurpreet, listEmail(gurpreet)))
  await refused(commit(singh, ask(singh, mansi, { patientEmail: gurpreet.email }), stamp(singh)))
  await allowed(commit(singh, ask(singh, mansi, { patientEmail: mansi.email }), stamp(singh)))
  await allowed(commit(mansi, ...accept(singh, mansi)))
})

// ----- asking ------------------------------------------------------------------------------

test('a doctor asks, and is shown nothing by asking', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(get(singh, 'users/mansi'))
  await refused(get(singh, 'users/mansi/backup/current'))
  await refused(get(singh, 'users/mansi/records/profile'))
})

test('a request must be honest about who is asking whom', async () => {
  const cases = {
    'somebody else\'s doctor ID': { doctorShareId: kaur.shareId },
    'somebody else\'s email': { doctorEmail: kaur.email },
    'somebody else\'s uid': { doctorUid: kaur.uid },
    'another patient\'s ID': { patientShareId: gurpreet.shareId },
    'an ID nobody has': { patientShareId: 'PT-9999-9999' },
    'no name': { doctorName: '' },
    'a very long name': { doctorName: 'x'.repeat(101) },
    'already accepted': { status: 'ACCEPTED' },
    'an extra field': { note: 'hello' },
  }
  for (const [what, extra] of Object.entries(cases)) {
    await test(what, () => refused(commit(singh, ask(singh, mansi, extra), stamp(singh))))
  }
  await refused(commit(singh, set(requestPath(kaur, mansi), { status: 'PENDING' }), stamp(singh)))
})

test('patients, unverified doctors and strangers cannot ask', async () => {
  await refused(commit(gurpreet, ask(gurpreet, mansi), stamp(gurpreet)))
  const unverified = { ...singh, verified: false }
  await refused(commit(unverified, ask(unverified, mansi), stamp(unverified)))
})

test('requests are rate limited', async () => {
  await refused(commit(singh, ask(singh, mansi)))
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(singh, ask(singh, gurpreet), stamp(singh)))
  await refused(commit(singh, del('users/singh/throttle/request')))
})

test('each side sees its own requests and nobody else\'s', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  const waiting = await allowed(query(mansi, 'users/mansi', 'requests', 'status', 'PENDING'))
  assert.equal(waiting.body.filter((r) => r.document).length, 1)
  const sent = await allowed(query(singh, '', 'requests', 'doctorUid', 'singh', true))
  assert.equal(sent.body.filter((r) => r.document).length, 1)

  await refused(query(kaur, 'users/mansi', 'requests', 'status', 'PENDING'))
  await refused(query(kaur, '', 'requests', 'doctorUid', 'singh', true))
  await refused(get(kaur, requestPath(singh, mansi)))
  // Looking for one of their own that is not there is a plain "no", not a refusal.
  assert.equal((await get(kaur, requestPath(kaur, mansi))).status, 404)
})

test('a doctor can take a request back', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(kaur, del(requestPath(singh, mansi))))
  await allowed(commit(singh, del(requestPath(singh, mansi))))
})

// ----- accepting -----------------------------------------------------------------------------

test('accepting links the two, and only then can the doctor read', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await allowed(commit(mansi, ...accept(singh, mansi)))

  assert.equal(await exists(requestPath(singh, mansi)), false)
  await allowed(get(singh, 'users/mansi/backup/current'))
  await allowed(get(singh, 'users/mansi/records/profile'))
  await refused(get(kaur, 'users/mansi/records/profile'))
  await refused(commit(singh, set('users/mansi/records/profile', { patientName: 'Changed' })))

  // The same link an invite code makes: the doctor may send a plan, the patient may remove them.
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await allowed(commit(mansi, del('users/mansi/members/singh'), del('users/singh/patients/mansi')))
  await refused(get(singh, 'users/mansi/records/profile'))
})

test('a doctor cannot accept for the patient', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(singh, ...accept(singh, mansi)))
  await refused(commit(singh, member(singh, mansi)))
  await refused(commit(singh, mirror(singh, mansi)))
})

test('nobody can be linked who did not ask', async () => {
  await refused(commit(mansi, ...accept(singh, mansi)))
  await refused(commit(mansi, mirror(singh, mansi)))
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(gurpreet, ...accept(singh, gurpreet)))
  await refused(commit(mansi, ...accept(kaur, mansi)))
})

test('accepting is all three writes or none', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  const [gone, theirs, ours] = accept(singh, mansi)
  await refused(commit(mansi, theirs, ours))
  await refused(commit(mansi, gone, theirs))
  await refused(commit(mansi, gone, ours))
  await refused(commit({ ...mansi, verified: false }, gone, theirs, ours))
  await allowed(commit(mansi, gone, theirs, ours))
})

test('accepting records what the patient was shown, and no greater role', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  const [gone, theirs, ours] = accept(singh, mansi)
  await refused(commit(mansi, gone, member(singh, mansi, { memberEmail: kaur.email }), ours))
  await refused(commit(mansi, gone, member(singh, mansi, { memberName: 'Dr Else' }), ours))
  await refused(commit(mansi, gone, member(singh, mansi, { role: 'CAREGIVER' }), ours))
  await refused(commit(mansi, gone, theirs, mirror(singh, mansi, { patientEmail: gurpreet.email })))
  await refused(commit(mansi, gone, theirs, mirror(singh, mansi, { patientShareId: gurpreet.shareId })))
})

test('a doctor already linked cannot ask again', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await allowed(commit(mansi, ...accept(singh, mansi)))
  await commit(ADMIN, del('users/singh/throttle/request'))
  await refused(commit(singh, ask(singh, mansi), stamp(singh)))
})

// ----- declining -------------------------------------------------------------------------------

test('declining links nobody, and the answer stands for a day', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(singh, decline(singh, mansi)))
  // It works before the email address is verified: "no" must never have to wait.
  await allowed(commit({ ...mansi, verified: false }, decline(singh, mansi)))
  await refused(get(singh, 'users/mansi/records/profile'))
  await refused(commit(mansi, ...accept(singh, mansi)))

  await commit(ADMIN, del('users/singh/throttle/request'))
  await refused(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(singh, del(requestPath(singh, mansi))))

  await declinedAgo(singh, mansi, DAY + 60_000)
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await allowed(commit(mansi, ...accept(singh, mansi)))
})

test('a declined request cannot be turned back into a waiting one by editing it', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await allowed(commit(mansi, decline(singh, mansi)))
  await refused(commit(singh, update(requestPath(singh, mansi), { status: 'PENDING', decidedAt: null })))
  await refused(commit(mansi, update(requestPath(singh, mansi), { status: 'PENDING', decidedAt: null })))
})

// ----- deleting an account, and what was there before --------------------------------------------

test('deleting an account takes its ID and requests with it', async () => {
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await allowed(commit(mansi, decline(singh, mansi)))
  await allowed(commit(singh, del(requestPath(singh, mansi)), del('users/singh/throttle/request'),
    del(`shareIds/${singh.shareId}`), del('users/singh')))
  await allowed(commit(mansi, del(`shareIds/${mansi.shareId}`), del('users/mansi')))
})

test('invite codes still link a family member, and still need the code', async () => {
  const aunt = person('aunt', 'FAMILY', 'Aunt')
  const hash = 'a'.repeat(64)
  const redeem = [
    update(`invites/${hash}`, { usedBy: 'aunt', usedAt: NOW }),
    set('users/mansi/members/aunt', { role: 'CAREGIVER', inviteHash: hash, memberEmail: aunt.email, createdAt: NOW }),
    set('users/aunt/patients/mansi', { role: 'CAREGIVER', inviteHash: hash, patientEmail: mansi.email, createdAt: NOW }),
  ]
  await refused(commit(aunt, ...redeem))
  await allowed(commit(mansi,
    set(`invites/${hash}`, {
      patientUid: 'mansi', patientEmail: mansi.email, role: 'CAREGIVER', createdAt: NOW,
      expiresAt: new Date(Date.now() + DAY), usedBy: null, usedAt: null,
    }),
    set('users/mansi/throttle/invite', { at: NOW })))
  await allowed(commit(aunt, ...redeem))
  await allowed(get(aunt, 'users/mansi/records/profile'))
})

// ----- the doctor's plan ---------------------------------------------------------------

const planPath = (patient) => `users/${patient.uid}/plan/current`
const planStamp = (doctor) => set(`users/${doctor.uid}/throttle/plan`, { at: NOW })
function plan(doctor, patient, rev, extra = {}) {
  const data = {
    rev, planJson: '{"note":"Walk"}', doctorUid: doctor.uid, doctorName: doctor.name, updatedAt: NOW,
    ...(rev === 1 && { receivedRev: 0, receivedAt: null }), ...extra,
  }
  return [rev === 1 ? set(planPath(patient), data) : update(planPath(patient), data), planStamp(doctor)]
}
const received = (patient, rev, extra = {}) =>
  update(planPath(patient), { receivedRev: rev, receivedAt: NOW, ...extra })

async function link(doctor, patient) {
  await allowed(commit(doctor, ask(doctor, patient), stamp(doctor)))
  await allowed(commit(patient, ...accept(doctor, patient)))
}
/** As if the last plan had gone out a minute ago. */
const letTimePass = (doctor) =>
  allowed(commit(ADMIN, set(`users/${doctor.uid}/throttle/plan`, { at: new Date(Date.now() - 60_000) })))

test('a linked doctor sends a plan, and only the two of them can read it', async () => {
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await allowed(get(singh, planPath(mansi)))
  await allowed(get(mansi, planPath(mansi)))
  await refused(get(kaur, planPath(mansi)))
  await refused(get(gurpreet, planPath(mansi)))
})

test('nobody but a doctor the patient accepted can send one', async () => {
  await refused(commit(singh, ...plan(singh, mansi, 1)))
  await allowed(commit(singh, ask(singh, mansi), stamp(singh)))
  await refused(commit(singh, ...plan(singh, mansi, 1)))
  await refused(commit(gurpreet, ...plan(gurpreet, mansi, 1)))
  await refused(commit(mansi, ...plan(mansi, mansi, 1)))
  assert.equal(await exists(planPath(mansi)), false)
})

test('a family member cannot send or read one', async () => {
  await allowed(commit(ADMIN, set('users/mansi/members/gurpreet', { role: 'CAREGIVER' })))
  await refused(commit(gurpreet, ...plan(gurpreet, mansi, 1)))
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await refused(get(gurpreet, planPath(mansi)))
})

test('a removed doctor cannot change the plan, which stays', async () => {
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await allowed(commit(mansi, del('users/mansi/members/singh'), del('users/singh/patients/mansi')))
  await letTimePass(singh)
  await refused(commit(singh, ...plan(singh, mansi, 2)))
  await refused(get(singh, planPath(mansi)))
  await allowed(get(mansi, planPath(mansi)))
})

test('a doctor who has not seen the latest plan cannot overwrite it', async () => {
  await link(singh, mansi)
  await link(kaur, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await refused(commit(kaur, ...plan(kaur, mansi, 1)))
  await allowed(commit(kaur, ...plan(kaur, mansi, 2)))
  await letTimePass(singh)
  await refused(commit(singh, ...plan(singh, mansi, 2)))
  await refused(commit(singh, ...plan(singh, mansi, 4)))
  await allowed(commit(singh, ...plan(singh, mansi, 3)))
})

test('a plan must be honest about who sent it and when, and of a sane size', async (t) => {
  await link(singh, mansi)
  const wrong = {
    'another doctor\'s uid': { doctorUid: 'kaur' },
    'another name': { doctorName: 'Dr Kaur' },
    'a made-up time': { updatedAt: new Date(Date.now() - DAY) },
    'already received': { receivedRev: 1 },
    'a field nobody knows': { extra: 'x' },
    'an enormous plan': { planJson: 'x'.repeat(32769) },
    'a plan that is not text': { planJson: 5 },
  }
  for (const [what, extra] of Object.entries(wrong)) {
    await t.test(what, () => refused(commit(singh, ...plan(singh, mansi, 1, extra))))
  }
  await refused(commit(singh, plan(singh, mansi, 1)[0]))
  await refused(commit(singh, set('users/mansi/plan/other', { rev: 1 }), planStamp(singh)))
})

test('plans are rate limited', async () => {
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await refused(commit(singh, ...plan(singh, mansi, 2)))
  await letTimePass(singh)
  await allowed(commit(singh, ...plan(singh, mansi, 2)))
})

test('the patient\'s phone can say it has the plan, and cannot change it', async () => {
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await refused(commit(singh, received(mansi, 1)))
  await refused(commit(mansi, received(mansi, 2)))
  await refused(commit(mansi, received(mansi, 1, { planJson: '{}' })))
  await allowed(commit(mansi, received(mansi, 1)))

  // A new version keeps the old receipt: the doctor cannot claim it has arrived.
  await letTimePass(singh)
  await refused(commit(singh, ...plan(singh, mansi, 2, { receivedRev: 2, receivedAt: NOW })))
  await allowed(commit(singh, ...plan(singh, mansi, 2)))
})

test('only the patient can delete the plan', async () => {
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await refused(commit(singh, del(planPath(mansi))))
  await allowed(commit(mansi, del(planPath(mansi))))
})

// ----- a doctor or family member deleting their account -------------------------------------
//
// The writes FirebaseServer.deleteAllData makes, in its order. The other person's document goes
// before one's own, which is how it is found again if the deletion stops in between.

const throttles = ['plan', 'request']
const unlinkFrom = (who, patient) =>
  [del(`users/${patient.uid}/members/${who.uid}`), del(`users/${who.uid}/patients/${patient.uid}`)]
const deleteLinks = (who, patients, asked = []) => [
  del(`users/${who.uid}/backup/current`), ...patients.flatMap((patient) => unlinkFrom(who, patient)),
  del(`users/${who.uid}/plan/current`), ...asked.map((patient) => del(requestPath(who, patient))),
]
const deleteEntry = (who, declined = []) => [
  ...throttles.map((kind) => del(`users/${who.uid}/throttle/${kind}`)),
  ...declined.map((patient) => del(requestPath(who, patient))),
  ...(who.shareId ? [del(`shareIds/${who.shareId}`)] : []), del(`users/${who.uid}`),
]
const found = async (promise) => (await allowed(promise)).body.filter((r) => r.document).length

test('a doctor deletes their account, and the patient keeps the plan', async () => {
  await link(singh, mansi)
  await allowed(commit(singh, ...plan(singh, mansi, 1)))
  await commit(ADMIN, del('users/singh/throttle/request'))
  await allowed(commit(singh, ask(singh, gurpreet), stamp(singh)))

  // Everything the app looks up first, which must work without a verified address too.
  const unverified = { ...singh, verified: false }
  await allowed(commit(unverified, del(emailPath(singh))))
  for (const mine of ['records', 'members', 'patients', 'proposals', 'requests', 'throttle']) {
    await allowed(query(unverified, 'users/singh', mine))
  }
  await allowed(query(unverified, 'users/singh/backup/current', 'chunks'))
  await allowed(query(unverified, '', 'invites', 'patientUid', 'singh'))
  await allowed(query(unverified, '', 'proposals', 'doctorUid', 'singh', true))
  assert.equal(await found(query(unverified, '', 'requests', 'doctorUid', 'singh', true)), 1)

  await allowed(commit(unverified, ...deleteLinks(singh, [mansi], [gurpreet])))
  await allowed(commit(unverified, ...deleteEntry(singh)))

  for (const gone of ['users/singh', `shareIds/${singh.shareId}`, 'users/mansi/members/singh',
    'users/singh/patients/mansi', requestPath(singh, gurpreet), 'users/singh/throttle/plan']) {
    assert.equal(await exists(gone), false, gone)
  }
  // The plan is the patient's: still theirs to read and to say they have, and nobody else's.
  await allowed(get(mansi, planPath(mansi)))
  await allowed(commit(mansi, received(mansi, 1)))
  await refused(get(singh, planPath(mansi)))
  await refused(get(singh, 'users/mansi/records/profile'))
  // The next doctor carries on from it.
  await link(kaur, mansi)
  await allowed(commit(kaur, ...plan(kaur, mansi, 2)))
})

test('a deletion that stopped can be done again from the start', async () => {
  await link(singh, mansi)
  // Between the two halves of a link: the doctor's own half still says where to look.
  await allowed(commit(singh, unlinkFrom(singh, mansi)[0]))
  assert.equal(await found(query(singh, 'users/singh', 'patients')), 1)
  await allowed(commit(singh, ...deleteLinks(singh, [mansi])))
  await allowed(commit(singh, ...deleteEntry(singh)))
  // Everything has gone but the login itself. Nothing left to delete is not a refusal.
  assert.equal((await get(singh, 'users/singh')).status, 404)
  await allowed(commit(singh, del(emailPath(singh))))
  await allowed(commit(singh, ...deleteLinks(singh, [])))
  await allowed(commit(singh, del('users/singh')))
})

test('a doctor with many patients and many answers of no can still delete everything', async () => {
  const many = Array.from({ length: 60 }, (_, i) => ({ uid: `patient${i}` }))
  const fresh = { status: 'DECLINED', doctorUid: 'singh', decidedAt: new Date() }
  await allowed(commit(ADMIN, ...many.flatMap((patient) => [
    set(`users/${patient.uid}/members/singh`, { role: 'DOCTOR' }),
    set(`users/singh/patients/${patient.uid}`, { role: 'DOCTOR' }),
    set(requestPath(singh, patient), fresh),
  ])))
  // Rules may look up only a few documents for one commit, however long it is.
  await allowed(commit(singh, ...deleteLinks(singh, many)))
  await refused(commit(singh, del(requestPath(singh, many[0]))))
  await allowed(commit(singh, ...deleteEntry(singh, many)))
  assert.equal(await exists(requestPath(singh, many[59])), false)
})

test('nobody can delete somebody else\'s account or links', async () => {
  await link(singh, mansi)
  await refused(commit(kaur, del('users/singh')))
  await refused(commit(kaur, del('users/mansi/members/singh')))
  await refused(commit(kaur, del('users/singh/patients/mansi')))
  await refused(commit(kaur, del(`shareIds/${singh.shareId}`)))
})

test('a family member deletes their account, and their code does not work again', async () => {
  const aunt = person('aunt', 'FAMILY', 'Aunt')
  const uncle = person('uncle', 'FAMILY', 'Uncle')
  const hash = 'b'.repeat(64)
  const redeem = (who) => [
    update(`invites/${hash}`, { usedBy: who.uid, usedAt: NOW }),
    set(`users/mansi/members/${who.uid}`, { role: 'CAREGIVER', inviteHash: hash, memberEmail: who.email, createdAt: NOW }),
    set(`users/${who.uid}/patients/mansi`, { role: 'CAREGIVER', inviteHash: hash, patientEmail: mansi.email, createdAt: NOW }),
  ]
  await allowed(commit(aunt, set('users/aunt', entry(aunt))))
  await allowed(commit(mansi,
    set(`invites/${hash}`, {
      patientUid: 'mansi', patientEmail: mansi.email, role: 'CAREGIVER', createdAt: NOW,
      expiresAt: new Date(Date.now() + DAY), usedBy: null, usedAt: null,
    }),
    set('users/mansi/throttle/invite', { at: NOW })))
  await allowed(commit(aunt, ...redeem(aunt)))

  await allowed(commit(aunt, ...deleteLinks(aunt, [mansi])))
  await allowed(commit(aunt, del('users/aunt')))
  assert.equal(await exists('users/mansi/members/aunt'), false)
  await refused(get(aunt, 'users/mansi/records/profile'))
  await refused(commit(uncle, ...redeem(uncle)))
  await allowed(get(mansi, 'users/mansi/records/profile'))
})

test('the old suggestions can be cleared away, and no new ones made', async () => {
  await link(singh, mansi)
  const old = { doctorUid: 'singh', status: 'PENDING' }
  await refused(commit(singh, set('users/mansi/proposals/p1', old)))
  await allowed(commit(ADMIN, set('users/mansi/proposals/p1', old), set('users/mansi/proposals/p2', old)))
  await refused(commit(mansi, update('users/mansi/proposals/p1', { status: 'ACCEPTED' })))
  await allowed(query(singh, '', 'proposals', 'doctorUid', 'singh', true))
  await allowed(commit(singh, del('users/mansi/proposals/p1')))
  await allowed(commit(mansi, del('users/mansi/proposals/p2')))
})
