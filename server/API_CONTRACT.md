# Backup API contract

What the app expects from a backup server. `server/main.py` is one implementation; anything
that satisfies this will do.

All request and response bodies are JSON. The app refuses any address that is not `https://`,
except `localhost`, `127.0.0.1` and `10.0.2.2` for development.

## POST /v1/register

```json
{ "email": "someone@example.com", "password": "..." }
```

→ `200 { "token": "..." }`.

→ `409 { "detail": "account already exists" }` when the email already has an account here.
The app reads this as `ACCOUNT_EXISTS_ON_SERVER` and tells the patient that email already
has an account, so they should sign in instead (with the password they used before, or
Google). The existing account is not changed by the attempt.

**The enumeration trade-off, made on purpose.** A distinct 409 tells whoever is asking
which addresses have accounts on this server. That was weighed against the alternative
and accepted: with an indistinguishable failure, a patient whose sign-in has just failed
and whose register then fails the same way cannot tell whether they mistyped, already
have an account under a password they have forgotten, or the server is broken -- and it
is this app's patients, not an attacker, who pay for that secrecy every day. What bounds
the probing is the rate limit below, and what it reveals is only that an account exists:
`/v1/signin` still answers a wrong password and an unknown address identically, in the
answer and in how long it takes, so nothing here helps guess a password or read a backup.

→ `429` with a `Retry-After` header (seconds) once one client address has made too many
register attempts. The reference server allows 50 attempts per client address in any
15 minutes -- the same window and per-client number as the sign-in limit, counted
separately -- and counts every attempt, successful, already-registered and failed alike,
because making accounts and probing addresses are the abuse being slowed. It is per
client address only, never per email, so nobody can use it to stop a particular patient
registering; and it does not use up sign-in tries, or the other way round.

## POST /v1/signin

Same body. → `200 { "token": "..." }` or `401`. A wrong password and an unknown account must
be indistinguishable, in the answer and in how long the answer takes.

→ `429` with a `Retry-After` header (seconds) once there have been too many wrong tries. The
reference server allows 10 wrong passwords per email address and 50 per client address in any
15 minutes. While the limit stands, the right password is refused too. The count is kept for
any address that is tried, so an unknown address is stopped exactly like a real one. A right
password clears that address's count.

## POST /v1/signin/google

Signs in with a Google id token, creating the account if there is none.

```
{
  "id_token": "<the JWT from Credential Manager on the phone>",
  "password": "...",            // optional, see below
  "replace_existing": false     // optional, see below
}
```

Returns `{ "token": "..." }`, the same bearer token `/v1/signin` returns. Everything after
this point is identical for a Google account and a password one.

The server verifies the token's signature, issuer and audience against Google's published
keys, and requires `email_verified`. It needs `GOOGLE_CLIENT_ID` in the environment -- the
same "Web application" client id the app is built with -- and returns 503 without it rather
than skipping the audience check.

401 covers a bad or expired token, an unverified email, and an address whose Google subject
does not match the one already stored for it. The phone is not told which.

**When the address already has a password account.** `/v1/register` never proves that the
address belongs to whoever typed it, so a password account under someone's email may be theirs
from before, or may have been set up by somebody else to collect whatever they back up later.
The server never joins the two on its own:

- Without `password` or `replace_existing` → `409 { "detail": "password_account_exists" }`.
  (Here 409 means this, not "backup too new": the phone reads the detail.) Saying so is safe,
  because only the owner of the address can get a verified Google token for it.
- With that account's `password` → the Google account is joined to it, its backup is kept,
  and Google alone signs in from then on. A wrong password is `401` and counts towards the
  same limit as `/v1/signin`, so `429` can come back here too.
- With `"replace_existing": true` → the password account, its backup and all of its tokens are
  deleted and a fresh Google account takes the address. For the person who does not know that
  password. Nothing stored under the old account reaches their phone, and whoever held the old
  password or tokens is shut out.

The phone should ask the patient which one they want; it should never send
`replace_existing` without asking, because it deletes a backup.

**What the app does with it** (`sync/GoogleBackup.kt`). It asks Credential Manager for a fresh id
token each time it has no server token, because id tokens last about an hour. On 409 it keeps that
id token in memory and shows the choice; "join" resends it with `password`, "start fresh" with
`replace_existing: true` after a confirmation. It reads `detail` from the error body to tell this
409 from any other.

## POST /v1/token/refresh

Header `Authorization: Bearer <token>`. Returns `{ "token": "..." }`, a fresh token for
the same account, so automatic daily backup can stay signed in without the app storing
a password. An expired or unknown token gets `401`, like everywhere else.

**Refreshing rotates: the token presented stops working the moment the new one is
issued.** The app must store the new token everywhere it kept the old one -- the
automatic-backup slot, the family-member session -- and forget the old one; a copy of
the old token kept anywhere (including a second place in the same app) is dead, and
refreshing it gets `401`. That is the point: a token copied off a phone is worth
nothing once the phone next refreshes, and two copies cannot both keep a session alive.

**A session also has an absolute cap.** Each token lasts 24 hours, and refreshing can
keep a session going for at most 90 days from the original sign-in (register, sign-in
or Google sign-in), however often it refreshes. A token issued near the cap expires at
the cap, not 24 hours later, and at the cap refresh answers `401` like an expired
token: the patient signs in by hand, automatic backup resumes from that sign-in, and a
token stolen at any point in the 90 days is finally useless.

The server stores only a SHA-256 hash of each token, never the token itself, so a copy
of the database does not hand out working tokens. (Upgrading a server whose database
still holds plain-text tokens invalidates all of them rather than hashing them in
place -- hashing would keep a token somebody had already copied working. Everybody
signs in once by hand after that upgrade, and automatic backup pauses until they do.)

## POST /v1/logout

Header `Authorization: Bearer <token>`. Revokes that token -- only that one; other
sessions for the same account (another phone, a family-member sign-in) are untouched.

→ `204`. A token that is unknown, expired or already revoked gets `401`.

The app calls this, best-effort, when the patient signs out or clears their data and
when a family member signs out, before forgetting the token on the phone. Best-effort:
signing out must not fail because the server could not be reached, and a token that
could not be revoked still expires within 24 hours and cannot be refreshed past its
session cap. A server that does not offer this endpoint answers a failure and the app
carries on the same way.

## GET /v1/backup/meta

`Authorization: Bearer <token>`.

→ `200 { "updatedAt": 1766000000000 }`, or `{ "updatedAt": null }` when the account has no
backup yet. Milliseconds since the epoch.

## POST /v1/backup

`Authorization: Bearer <token>`, body is the snapshot (see below).

→ `200 { "updatedAt": <server time in ms> }`.

**The server stamps `updatedAt` itself and overwrites whatever the app sent.** A phone with a
wrong clock would otherwise claim its backup is the newer one and win every comparison against
a backup that was really made later.

→ `413` when the body is over 8 MB. The limit is enforced before the body is read into
memory -- a declared `Content-Length` over the limit is refused unread, and a chunked
body is cut off as it streams past it -- not checked after the whole body has been held.
The same applies to every endpoint, with its own limit: 32 KB for a doctor proposal
(below) and 64 KB for everything else, which is far more than credentials, an invite
code or a Google id token ever need. A proxy in front may refuse sooner (the reference
Caddyfile caps bodies at 10 MB; Cloud Run has its own platform limit), but those are
coarser than the per-route limits and a server must not rely on them.

## GET /v1/backup

`Authorization: Bearer <token>`.

→ `200` with the snapshot exactly as stored, or `404` if there is none.

## Caregiver and doctor links

A patient can let somebody they trust read their backup from that person's own account. The
patient makes a one-time invite code and reads it out; the other person types it into their
own signed-in account; from then on they can fetch that patient's backup.

Every invite and link has a **role**: `CAREGIVER` or `DOCTOR`. A caregiver can read, and
that is all. A doctor can read the same way and may also propose plan changes for the
patient to accept or decline (see *Doctor plan proposals*). There is no route by which
either writes, deletes or changes anything of the patient's, and `POST /v1/backup` still
only ever writes the token's own account. The patient can revoke at any time and it takes
effect on the very next request.

One link per pair of people, with one role: somebody who is both family and the treating
doctor holds whichever role's code they redeemed most recently. Redeeming a code for the
other role while already linked changes the link's role and keeps its original `linkedAt`.

Both people need ordinary accounts on the same server. Nothing here creates an account or
signs anybody in.

### POST /v1/caregiver/invites

`Authorization: Bearer <token>` (the patient). Body optional:

```json
{ "role": "DOCTOR" }
```

No body, or `{}`, makes a `CAREGIVER` invite. Any other role value is `422`.

→ `200 { "code": "K7QX2M9P", "expiresAt": 1766604800, "role": "DOCTOR" }`. The code is 8
characters from an alphabet with no `0`/`O`, `1`/`I` or `L`, so it survives being read aloud
or copied off paper. `expiresAt` is **seconds** since the epoch, 7 days after the code was
made.

The code is returned this once and never again: the server stores only a hash of it, so a
copy of the database does not hand out working codes. One invite is active per patient
**per role** — making a new caregiver code cancels the previous unused caregiver code (which
is also how a patient kills a code that went to the wrong person) and leaves a pending
doctor code untouched, and the other way round. A code is single-use.

### DELETE /v1/caregiver/invites

`Authorization: Bearer <token>` (the patient). Cancels the pending invite for one role:
`DELETE /v1/caregiver/invites?role=DOCTOR`, defaulting to `CAREGIVER`. The other role's
invite is left standing. An unknown role is `422`.

→ `204`, whether or not an invite was pending. `401` without a valid token.

### POST /v1/caregiver/redeem

`Authorization: Bearer <token>` (the caregiver or doctor).

```json
{ "code": "K7QX2M9P" }
```

The code is normalised before it is checked — case does not matter, and spaces and hyphens
are ignored — because that is how people copy a code off a note. The role comes from the
code, never from the person redeeming it.

→ `200 { "patientEmail": "patient@example.com", "linkedAt": 1766000000, "role": "DOCTOR" }`
(`linkedAt` in **seconds** since the epoch). Redeeming a fresh code from a patient the
person is already linked to answers the same `200` with the original `linkedAt`, and still
uses the code up, so trying again after an uncertain first attempt is safe. If that code is
for the other role, the link's role becomes the code's role.

→ `400 { "detail": "invite code is not valid" }` for a wrong, expired, cancelled or
already-used code. The four are deliberately indistinguishable: telling them apart would
tell somebody guessing codes when they had found a real one that had merely expired.
Redeeming your own code into your own account is `400` with a different detail, and does
not use the code up.

→ `429` with `Retry-After` after too many wrong codes, limited like wrong passwords (10 per
account and 50 per client address in any 15 minutes in the reference server) but counted
separately, so wrong codes never lock anybody out of signing in and wrong passwords never
use up code tries. While the limit stands, the right code is refused too.

### GET /v1/caregiver/patients

`Authorization: Bearer <token>` (the caregiver or doctor).

→ `200 { "patients": [ { "email": "patient@example.com", "linkedAt": 1766000000,
"backupUpdatedAt": 1766000000000, "role": "DOCTOR" } ] }`, one entry per patient who has
linked this person and not revoked, caregivers and doctors together with the role saying
which. `linkedAt` is seconds; `backupUpdatedAt` is **milliseconds**, the same value as that
backup's `updatedAt`, or `null` when the patient has never backed up. An account linked to
nobody gets `{ "patients": [] }`.

### GET /v1/caregiver/patients/{patient_email}/backup

`Authorization: Bearer <token>` (the caregiver or doctor). The email is URL-encoded as
usual.

→ `200` with that patient's snapshot exactly as stored, the same answer `GET /v1/backup`
gives the patient, provided an active link exists in either role. The server still does not
read inside it.

→ `404 { "detail": "no backup yet" }` when the patient has no backup, **and the same `404`
with the same detail when there is no active link** (never linked, or revoked). The two are
indistinguishable on purpose, so this cannot be used to find out which addresses have
accounts or backups. There is no `POST`, `PUT` or `DELETE` on this path: reading a
patient's backup is read-only in both roles.

### GET /v1/caregiver/links

`Authorization: Bearer <token>` (the patient).

→ `200 { "links": [ { "email": "daughter@example.com", "linkedAt": 1766000000,
"role": "CAREGIVER" } ], "pendingInvites": [ { "role": "DOCTOR",
"expiresAt": 1766604800 } ] }`. `pendingInvites` holds at most one entry per role and is
empty when no unused, unexpired invite is outstanding. It never contains a code — only the
role and when it stops working.

### DELETE /v1/caregiver/links/{caregiver_email}

`Authorization: Bearer <token>` (the patient). Revokes that person's access, whichever role
they hold, effective on their very next request. For a doctor this also ends proposing and
makes their still-pending proposals disappear from the patient's list (below).

→ `204`, whether or not that person was linked. `401` without a valid token. A revoked
person can be linked again later with a new invite code, if the patient chooses.

Every caregiver endpoint answers `401` without a valid token, like the rest of the API.
Deleting an account (below), or replacing one through Google sign-in's `replace_existing`,
deletes its invites, its links and its doctor proposals in both directions, so the next
person to register the same address inherits neither somebody who can read them nor
patients.

## Doctor plan proposals

The one thing a `DOCTOR` link adds: the doctor may propose changes to the patient's plan,
and the patient accepts or declines on their own phone, where the plan actually lives. A
proposal is a message, not an edit — it never touches the backup, and accepting only records
the decision so both phones can show it. Applying an accepted proposal to the plan is the
app's job.

Every endpoint here checks the link again. Without an active `DOCTOR` link — never linked,
linked only as a caregiver, or revoked — the answer is the same `404` as for a patient who
does not exist, so these routes cannot be used to probe who has an account or who treats
whom. A revoked doctor's still-pending proposals are not listed for the patient and cannot
be accepted or declined; if the patient links that doctor again, they become visible again.

### POST /v1/doctor/patients/{patient_email}/proposals

`Authorization: Bearer <token>` (the doctor).

```json
{
  "proposal": {
    "note": "Knee is stronger; add heel slides.",
    "exercises": [
      { "exerciseId": "heel-slides", "action": "add", "sets": 3, "reps": 10,
        "timesPerDay": 2, "side": "left" },
      { "exerciseId": "straight-leg-raise", "action": "remove" },
      { "exerciseId": "quad-sets", "action": "change", "sets": 2, "reps": 15 }
    ]
  }
}
```

`note` is optional. Each exercise needs `exerciseId` and an `action` of `add`, `remove` or
`change`; `sets`, `reps`, `timesPerDay` and `side` are optional. The server checks the
shape and then stores the proposal as sent — what an `exerciseId` means is the app's
business, as with the backup, and fields a newer app adds are kept, not dropped.

→ `200 { "id": "...", "createdAt": 1766000000 }` (`createdAt` in **seconds**).

→ `422` for a proposal of the wrong shape: more than 20 exercises, an unknown `action`,
`sets` outside 1–10, `reps` outside 1–100 or `timesPerDay` outside 1–6 when present, a
`note` over 1000 characters, an `exerciseId` that is missing, empty or over 80 characters,
or a body that is not this shape at all. → `413` when the body is over 32 KB. → `404`
without an active doctor link to that patient, a caregiver link included.

→ `429 { "detail": "too many proposals" }` past this doctor's quota for this patient:
at most 10 proposals waiting undecided, and at most 200 in total counting decided ones,
per doctor-patient pair in the reference server. Ten unanswered suggestions is already
more than a patient can act on -- deciding some frees places -- and the total bounds
the storage a link can use, since decided proposals are kept as history. There is no
`Retry-After`: a pending place frees when the patient decides, not when a clock runs
out, and a total-quota refusal does not free at all.

### GET /v1/doctor/patients/{patient_email}/proposals

`Authorization: Bearer <token>` (the doctor). This doctor's own proposals for that patient,
oldest first — another doctor's proposals for the same patient are not shown.

→ `200 { "proposals": [ { "id": "...", "doctorEmail": "doctor@example.com",
"createdAt": 1766000000, "proposal": { ... }, "status": "pending",
"decidedAt": null } ] }`. `status` is `pending`, `accepted` or `declined`; `decidedAt` is
seconds, `null` while pending. → `404` without an active doctor link.

### GET /v1/doctor/proposals

`Authorization: Bearer <token>` (the patient). The pending proposals addressed to this
patient, oldest first, only from doctors whose link is still active.

→ `200 { "proposals": [ { "id": "...", "doctorEmail": "doctor@example.com",
"createdAt": 1766000000, "proposal": { ... } } ] }`, or `{ "proposals": [] }`.

### POST /v1/doctor/proposals/{id}/accept and /decline

`Authorization: Bearer <token>` (the patient). No body. Records the decision.

→ `200 { "id": "...", "status": "accepted" }` (or `"declined"`).

→ `404` when there is no such proposal for this patient, or its doctor's link is no longer
active — the two look the same. → `409` when the proposal was already decided and the
doctor is still linked, so a second tap is told the decision already stands.

## GET /v1/health

→ `200 { "ok": true }`, no token needed, so a deploy can be checked.
`503` if the server cannot read its database (a missing or broken data disk), so a
container healthcheck catches it.

There is no API documentation or schema endpoint: `/docs`, `/redoc` and `/openapi.json`
all answer `404`. Nothing here needs a public map of the routes.

Every response carries an `X-Request-ID` header, also in the server's log line for that request,
so a failure somebody reports can be found in the log without logging who they are.

## Status codes the app understands

| Code | What the app shows |
|---|---|
| 200–299 | Success |
| 401, 403 | "The server did not accept that email and password" |
| 409 | "That backup was made by a newer version of the app" |
| 429 | "Too many wrong passwords for this email. Wait 15 minutes and try again." |
| anything else | "Something went wrong on the server. Nothing was changed." |

On `/v1/register`, `409` means something else: the email already has an account
(`ACCOUNT_EXISTS_ON_SERVER` in the app -- see *POST /v1/register*), and `429` means too
many register attempts from this client address, with the same wait-and-retry message.

On `/v1/signin/google` some of these mean something else:

| Code | What the app shows |
|---|---|
| 401, 403 | "The backup server did not accept this Google sign-in" -- or, when a `password` was sent, "The server did not accept that email and password" |
| 409 with `detail: password_account_exists` | The join-or-start-fresh choice above. Any other 409 is treated as a server problem. |
| 429 | The same "too many wrong passwords" message |
| 503 | "This backup server is not set up for Google sign-in yet." |

A connection that cannot be made at all becomes "no internet connection" or "could not reach
that address", which is why `/v1/health` is worth having.

On the caregiver endpoints, `400` from `/v1/caregiver/redeem` means the code was not accepted
(the detail says whether it was the patient's own code), `404` from a patient's backup means
"nothing to show" without saying why, `422` means a role that is neither `CAREGIVER` nor
`DOCTOR`, and `429` means too many wrong codes. See *Caregiver and doctor links* above.

On the doctor endpoints, `404` means "no such patient/proposal for you" without saying why
(no link, a caregiver link, a revoked link, or no such account), `422` means the proposal
was the wrong shape, `413` that it was too large, `429` that this doctor has reached
their proposal quota for this patient, and `409` from accept/decline that the
proposal was already decided. See *Doctor plan proposals* above.

## The snapshot

One object per account, replaced whole. The app sends and expects:

```json
{
  "formatVersion": 1,
  "updatedAt": 1766000000000,
  "plan": [...], "medicines": [...], "sessions": [...],
  "doses": [...], "walks": [...], "daySteps": [...]
}
```

**The server must not read inside it.** It is held and handed back, and nothing else. Every
field in it is defined by `app/src/main/java/com/physiosaathi/sync/BackupJson.kt`, which is the
only place the format is written down.

It does **not** contain the password, the password hash, the security question's answer, or
anything from the camera. A backup is not a way to sign in.

## What a server must do

- **Hash passwords.** PBKDF2-HMAC-SHA256, a per-account random salt, and a constant-time
  comparison. Never store the password.
- **Limit wrong sign-in tries,** per email address whether or not it has an account, and per
  client. See `/v1/signin`. **Limit registering per client** the same way, counting every
  attempt. See `/v1/register`.
- **Never join a Google sign-in to a password account by email alone.** See
  `/v1/signin/google`.
- **Scope every backup to its token's account.** The test that matters is
  `test_one_account_cannot_read_another_persons_backup`. The one exception is a caregiver
  or doctor reading a linked patient's backup; check the link (and, for proposals, the
  `DOCTOR` role) on every request, never let either write the patient's anything, and
  store invite codes only as hashes. See *Caregiver and doctor links* and *Doctor plan
  proposals*.
- **Expire tokens, hash them at rest, and let them be revoked.** The reference server
  uses 24 hours per token, a 90-day absolute cap per session that refreshing cannot
  extend, rotation on refresh (the old token dies), `POST /v1/logout` to revoke the
  current token, and stores only SHA-256 hashes. See `/v1/token/refresh`.
- **Cap the body size before reading it.** The reference server allows 8 MB for a
  backup, 32 KB for a proposal and 64 KB for anything else, enforced from the declared
  length or as the body streams, and answers `413` above that. Cap stored proposals per
  doctor-patient pair too (10 pending, 200 total). See `/v1/backup` and *Doctor plan
  proposals*.
- **Serve https.** The app will not send health records in the clear.

## `DELETE /v1/backup`

Deletes the backup and keeps the account.

- **Headers:** `Authorization: Bearer <token>`
- **204** with no body, whether or not a backup was there. "Nothing to delete" and "deleted" are
  the same outcome to the person asking, and distinguishing them would let a token probe for
  whether an account has a backup.
- **401** without a valid token.

## `DELETE /v1/account`

Deletes the account, its backup, all of its tokens and its invites, links and doctor
proposals (in both directions), in one transaction.

- **Headers:** `Authorization: Bearer <token>`
- **204** with no body.
- **401** without a valid token, and for every later request made with a token that belonged to
  the deleted account.

No grace period and no soft-delete flag: the rows go. Google Play requires an app that creates
accounts to offer this, and a server holding somebody's medical history should offer it anyway.

A token issued before the deletion must stop working immediately. If it did not, it would be a
key to whatever the next person to register the same email address stored
(`test_deleting_an_account_invalidates_its_tokens`).
