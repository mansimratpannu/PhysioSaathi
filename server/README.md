> **LEGACY:** the app no longer uses this FastAPI server. Backup, accounts and
> family/doctor sharing moved to Firebase Auth + Firestore; see `../FIREBASE_SETUP.md`.
> Kept for reference; tests still run in CI. Do not deploy for new users.

# Physio Saathi backup server

Holds one JSON backup per account and gives it back -- to its owner, and read-only to a
caregiver or doctor the owner has linked. A linked doctor may also leave a plan proposal
for the patient to accept or decline. It never reads inside a backup and knows
nothing about exercises: all of that stays on the phone.

## Run it on your own machine

```
cd server
pip install -r requirements.txt
uvicorn main:app --reload
```

Or the whole deployed setup, HTTPS and backups included: put `DOMAIN=localhost` in `.env`
and run `docker compose up --build` (see *Putting it online*).

Then in the app: **Settings → Backup → Server address** → `http://10.0.2.2:8000` from an
emulator, or `http://localhost:8000` if you are running the app on the same machine. Plain
`http` is allowed for these two addresses only.

## Tests

```
pip install -r requirements-dev.txt
python -m pytest -q
```

98 tests. The ones to care about are `test_one_account_cannot_read_another_persons_backup`,
`test_somebody_who_registered_your_email_first_does_not_get_your_backups`,
`test_a_caregiver_cannot_read_a_patient_they_are_not_linked_to`,
`test_a_caregiver_cannot_propose_and_a_doctor_can_read`, and in
`test_backup.py`, `test_a_backup_restores_to_the_same_data` and
`test_the_log_holds_no_email_token_or_backup_content`.

CI runs them twice: once with plain Python, and once inside the Docker image that is actually
deployed, which is then started and checked from outside.

## What is in this folder

| File | What it is |
| --- | --- |
| `main.py` | The server. |
| `logs.py` | One JSON line per request and per error, never with emails, tokens, IP addresses or backup contents. |
| `backup.py` | Copies the database to a dated, compressed, encrypted file, keeps the last 14, and restores one. |
| `Dockerfile` | The image: Python 3.12, runs as a non-root user, healthcheck on `/v1/health`. |
| `docker-compose.yml` | The server, its nightly backup, and Caddy in front for HTTPS, together. |
| `Caddyfile` | Caddy's settings: HTTPS for `$DOMAIN`, certificates from Let's Encrypt. |
| `.env.example` | Every setting, explained. Copy to `.env`. |

## Putting it online

### Which host, and why

**Azure for Students**, with one small Linux virtual machine. For a student team it is the
cheapest setup that does not cut corners:

- **No credit card.** You sign up with your college email. It gives USD 100 of credit for 12
  months and renews every year while you are a full-time student. Small Linux VMs (B1s,
  B2ats v2, B2pts v2) are also free for 750 hours a month in the first 12 months, which is one
  VM running all month.
- **A disk that survives.** It is an ordinary VM, so the database stays put across restarts and
  redeploys. Most free app hosts (Render's free tier, for one) wipe the filesystem on every
  deploy, which for a backup server means silently losing everybody's backups.
- **Encrypted at rest by Azure.** Managed disks are encrypted by the platform by default.
- **A free web address with HTTPS.** Azure gives the VM a name like
  `physiosaathi.centralindia.cloudapp.azure.com`, and Caddy gets a real certificate for it
  from Let's Encrypt. No domain to buy.
- **Region in India** (Central India, Pune), so patients' data stays in the country and the
  app answers quickly.

Checked on 20 December 2026 at azure.microsoft.com/free/students. Offers change, so look again
before you sign up. Any other VM with Docker works the same way (Oracle Cloud's free tier, a
DigitalOcean droplet, a Raspberry Pi with a public address); only step 1 changes. Oracle's free
tier reclaims VMs that look idle, and a backup server is idle most of the time, which is why it
is not the first choice here.

### Steps

**1. Make the VM** (Azure portal, about 15 minutes).

- Sign up at azure.microsoft.com/free/students with your college email.
- Create a virtual machine: image **Ubuntu Server 24.04 LTS**, size **B2ats v2** (or B1s),
  region **Central India**, authentication **SSH public key**. Under inbound ports allow
  **SSH (22), HTTP (80) and HTTPS (443)**. 80 is needed: Let's Encrypt checks the domain on it.
- When it is made, open its **Public IP address**, then **Configuration**, set a **DNS name
  label** such as `physiosaathi`, and save. Your domain is now
  `physiosaathi.centralindia.cloudapp.azure.com`. Keep the IP **Static**.

**2. Install Docker on it.**

```
ssh azureuser@physiosaathi.centralindia.cloudapp.azure.com
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER      # then log out and back in
```

**3. Get the code and fill in the settings.**

```
git clone https://github.com/mansimratpannu/PhysioSaathi.git
cd PhysioSaathi/server
cp .env.example .env
nano .env                          # DOMAIN and GOOGLE_CLIENT_ID; BACKUP_AGE_RECIPIENT in step 4
mkdir -p backups && sudo chown 10001:10001 backups
```

**4. Make the backup key, on your own computer, not the server.**

```
cd server
pip install -r requirements.txt
python backup.py --new-key physio-backup-key.txt
```

It prints a line `BACKUP_AGE_RECIPIENT=age1...`. Put that line in the server's `.env`. Keep
`physio-backup-key.txt` on your computer and a second copy somewhere safe (a password manager,
a USB stick in a drawer). Without it no backup can ever be opened; with it, anybody can. It
never goes on the server.

**5. Start it.**

```
docker compose up -d --build
docker compose ps                  # app and backup should say (healthy) within a minute
curl https://physiosaathi.centralindia.cloudapp.azure.com/v1/health
```

**6. Point the app at it.** In the app: **Settings → Backup → Server address** →
`https://physiosaathi.centralindia.cloudapp.azure.com`. Make an account and back up once, then
check the server saw it: `docker compose logs app | tail`.

### Running it

- **Logs:** `docker compose logs -f app`. One JSON line per request, with a `request_id`;
  every response carries the same id in its `X-Request-ID` header, so a failure somebody reports
  can be found without anybody's email being in the log. Docker keeps the last 50 MB per
  service and throws the rest away.
- **Update to the latest code:** `git pull && docker compose up -d --build`. The database is on
  its own volume and is not touched.
- **Never run `docker compose down -v`** on the server. The `-v` deletes the database volume.
- **Copy the backups off the server, every week or so.** Backups on the same machine do not help
  if the machine is lost. From your computer:
  `scp -r azureuser@physiosaathi.centralindia.cloudapp.azure.com:PhysioSaathi/server/backups ./physio-backups`.
  They are encrypted, so a cloud drive is a fine place for them too.
- **Check the backups are happening:** `docker compose ps` shows the backup service as
  `unhealthy` once the newest backup is more than two days old.

### Restoring a backup

On your computer, where the private key is:

```
python backup.py --restore physio-20261220T020000Z.db.gz.age --key physio-backup-key.txt --to physio.db
```

It decrypts, unpacks and checks the database, and prints how many accounts are in it. The files
are standard [age](https://age-encryption.org) files, so `age --decrypt -i physio-backup-key.txt`
followed by `gunzip` also works. Then put it back on the server:

```
scp physio.db azureuser@physiosaathi.centralindia.cloudapp.azure.com:
ssh azureuser@physiosaathi.centralindia.cloudapp.azure.com
cd PhysioSaathi/server
chmod 644 ~/physio.db
docker compose stop app backup
docker compose run --rm --no-deps -v ~/physio.db:/restore/physio.db:ro --entrypoint sh app \
  -c "umask 077 && cp /restore/physio.db /data/physio.db && rm -f /data/physio.db-wal /data/physio.db-shm"
docker compose up -d
rm ~/physio.db
```

Try this once before you need it, with a backup of a test account.

### What protects the data, and what does not

- **On the server:** the database is readable only by the server's own user (not root, file
  mode 600), inside a container with a read-only filesystem, on a disk Azure encrypts. That
  protects against a stolen or recycled disk. It does not protect against somebody who gets into
  the running server, because the server has to read the data to hand it back.
- **Backups:** encrypted to a key that never touches the server, so a copy, wherever it ends up,
  is unreadable without your private key, even to somebody who has broken into the server.
- **Not chosen: an encrypted database (SQLCipher).** It needs a specially built SQLite, and the
  key would have to live on the same server as the database to open it, so it protects against
  little that the disk encryption does not already, and it is one more thing to break.
- **What would protect against everything:** encrypting the snapshot on the phone, with a key
  made from the patient's password, before it is sent. Then the server would only ever hold data
  it cannot read. It is the right next step for the privacy story, but it means a forgotten
  password loses the backup for good, so it is an app decision, not a server one.

### Should it stay on SQLite?

Yes, for now. There is one server, one row per patient, and a write only when somebody backs up.
SQLite in WAL mode (switched on by this server) handles that for many thousands of patients, and
it keeps backups to one file. Move to Postgres only when you need to run more than one copy of
the server at once, or want a host that has no persistent disk. Neither is true yet.

### Without Docker

Any host that runs Python will do: `uvicorn main:app --host 0.0.0.0 --port $PORT`, with
`PHYSIO_DB` pointing at a disk that survives restarts. Behind a host's own proxy (Render,
Railway, Fly.io) set `FORWARDED_ALLOW_IPS='*'` so the sign-in limit per client sees each
patient's address rather than the proxy's; exposed directly, leave it alone, or a client can
claim any address it likes. The limit of 10 per email address does not depend on this.

## Sign-in limits

- 10 wrong passwords per email address, and 50 per client address, in any 15 minutes. Then
  `429` with `Retry-After` until enough of them are old enough. The right password is refused
  too while the limit stands. The counts live in the database, so a restart does not reset
  them.
- Somebody else can use this to keep one person out for 15 minutes at a time by guessing at
  their address. That is the price of the limit, and it is much smaller than letting the
  guessing run.
- Registering is limited per client address the same way -- 50 attempts in any 15 minutes,
  counting successes and already-registered answers as well as failures, under its own
  count so it never locks anybody out of signing in. Registering an address that already
  has an account answers `409` plainly, so the app can tell the patient to sign in
  instead; that does reveal the address is registered, and `API_CONTRACT.md` records why
  that trade was made and what bounds it.
- A doctor may leave at most 10 undecided proposals, and 200 in total, for one patient.
  Past that, proposing answers `429`.
- Request bodies are capped before they are read into memory: 8 MB for a backup, 32 KB
  for a proposal, 64 KB for anything else, answering `413`. Caddy's 10 MB cap in front
  (and Cloud Run's platform limit, where that is the host) are only outer guards; the
  per-route limits are the server's own and do not depend on the proxy.
- Tokens are stored only as SHA-256 hashes. Each lasts 24 hours; refreshing rotates it
  (the old one stops working) and can keep a session alive for at most 90 days from the
  original sign-in, after which the patient signs in by hand again. `POST /v1/logout`
  revokes the token presented, and the app calls it when somebody signs out.
  **Upgrading from a version that stored tokens in plain text invalidates every existing
  token** rather than hashing them in place, so a token copied out of the old database
  stops working too. Everybody signs in once by hand after that upgrade and automatic
  backup pauses until they do. Accounts and backups are untouched.
- A Google sign-in is never joined to a password account just because the address matches. See
  `API_CONTRACT.md`.

## What this server does not do

- No password reset. Recovery is the security question, on the phone.
- No admin page. Sharing is by link only: a patient makes a one-time invite code for a
  caregiver or a doctor, and whoever redeems it from their own account can read that
  patient's backup -- read-only, revocable by the patient at any time. A doctor may also
  propose plan changes, which do nothing until the patient accepts them on their phone.
  See `API_CONTRACT.md`.
- No encryption of the live database beyond the disk's own. See *What protects the data, and
  what does not* above for why, and what would be better.

## Deletion

`DELETE /v1/backup` removes a backup; `DELETE /v1/account` removes the account, its backup,
its tokens and its invites, links and doctor proposals. Both are reachable from the app in Settings → Backup, so a patient can delete their
own data without asking anybody.

Google Play also wants a **web address** where somebody can request deletion without installing
the app. That is not code and is not in here: it needs to be a page you host and an inbox you
read.
