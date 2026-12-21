# Hosting the backup server on Google Cloud Run

This deploys the existing server (`main.py`, one SQLite file) to Cloud Run,
with the database on a Cloud Storage bucket mounted at `/data`. HTTPS is
provided by Cloud Run, so Caddy and a domain are not needed. The app then
uses the `https://…run.app` address as its server address.

Read the limits first, because they shape everything below:

- **One instance only.** SQLite on a bucket mount (Cloud Storage FUSE) is
  safe with a single writer. The deploy script sets `--max-instances=1`;
  do not raise it. If the app outgrows one small instance, the database
  must move to Cloud SQL (Postgres) — that is a code change, not a flag.
- **Journal mode is DELETE, not WAL.** WAL needs a shared-memory file that
  FUSE cannot provide, so the service sets `PHYSIO_JOURNAL_MODE=DELETE`.
- **Cold starts.** With `--min-instances=0` the first request after a quiet
  period takes a few seconds while the container starts. Fine for a daily
  backup; if it ever annoys, `--min-instances=1` removes it at a small
  always-on cost.
- **You now hold patients' backups.** They are one JSON snapshot per
  account. The privacy policy and Play data-safety answers must say so.
- **Body-size limits are the server's, not the platform's.** Cloud Run has
  its own request-size limit, but it is coarser than the app's caps and
  does not know one route from another. The server enforces 8 MB for a
  backup, 32 KB for a proposal and 64 KB for anything else before reading
  the body, so nothing needs configuring here -- and nothing here should
  be relied on instead.

## Prerequisites

1. A Google Cloud project with **billing enabled** (Cloud Run's free tier
   should cover this scale, but Google requires a billing account anyway).
2. The [Google Cloud CLI](https://cloud.google.com/sdk/docs/install)
   installed, then:

   ```
   gcloud auth login
   gcloud config set project YOUR_PROJECT_ID
   ```

3. For Google sign-in in the app: an OAuth **Web application** client ID
   (next section). Email-and-password accounts work without it.

## Google OAuth client ID (for "Continue with Google")

The server checks that every Google id token was issued for this client ID,
and the app must be built with the same value (`googleWebClientId` in
`local.properties`).

1. Google Cloud Console → **APIs & Services → Credentials → Create
   credentials → OAuth client ID → Web application**. Name it e.g.
   "Physio Saathi server". No redirect URIs are needed for id-token checks.
2. If asked, configure the OAuth consent screen first (External, app name,
   support email; add the `openid`, `email`, `profile` scopes).
3. Copy the client ID (`…apps.googleusercontent.com`). It is not a secret,
   but treat it as configuration, not something to commit casually.
4. Also make sure the Android OAuth client (package name + SHA-1 of the
   signing key) exists in the same project, or Google sign-in on the phone
   will fail before it ever reaches the server.

## Deploy

From this folder:

```
export GOOGLE_CLIENT_ID="1234567890-abc....apps.googleusercontent.com"
./deploy-cloudrun.sh YOUR_PROJECT_ID asia-south1
```

The script is idempotent — re-running it is how you deploy a new version.
It enables the APIs, creates the Artifact Registry repo, the data bucket
(with versioning on), a dedicated service account that can touch only that
bucket, builds the image with Cloud Build (no local Docker needed), and
deploys the service. It prints the service URL and runs a health check.

Verify by hand too:

```
curl https://YOUR-SERVICE-URL.run.app/v1/health
# {"ok":true,...}
```

Then in the app: **Settings → Backup → Server address** → the URL. Sign up,
run a backup, sign out, restore. Only after that works should the address
be baked into the app as the default for users.

## Costs

At student/small scale this should sit inside or near the free tiers:
Cloud Run (2M requests/month free, scale-to-zero), Cloud Build (120
build-minutes/day free), Artifact Registry (0.5 GB free), Cloud Storage
(a few GB of database + versions is paise). The realistic bill is
₹0–a few hundred/month. Set a budget alert anyway:
Console → **Billing → Budgets & alerts** → create one at a small amount.
`--min-instances=1` is the one setting that turns this into a fixed
monthly cost, so it stays 0.

## Backups of the database

Bucket versioning (switched on by the script) keeps previous versions of
`physio.db`, which protects against a bad overwrite — but it is not a
backup: delete the bucket and everything goes together. Run `backup.py`
nightly as a Cloud Run **job** writing encrypted backups to a second
bucket, triggered by Cloud Scheduler:

```
# One-time: make the age key ON YOUR OWN COMPUTER and keep the private half there.
python backup.py --new-key physio-backup-key.txt     # prints the public "age1..." key

gcloud storage buckets create gs://YOUR_PROJECT_ID-physio-backups \
  --location asia-south1 --uniform-bucket-level-access
gcloud storage buckets add-iam-policy-binding gs://YOUR_PROJECT_ID-physio-backups \
  --member="serviceAccount:physiosaathi-backup@YOUR_PROJECT_ID.iam.gserviceaccount.com" \
  --role="roles/storage.objectAdmin"

gcloud run jobs create physiosaathi-backup-nightly \
  --image asia-south1-docker.pkg.dev/YOUR_PROJECT_ID/physiosaathi/backup-server:latest \
  --region asia-south1 \
  --service-account physiosaathi-backup@YOUR_PROJECT_ID.iam.gserviceaccount.com \
  --add-volume name=data,type=cloud-storage,bucket=physiosaathi-backup-data-YOUR_PROJECT_ID \
  --add-volume-mount volume=data,mount-path=/data \
  --add-volume name=backups,type=cloud-storage,bucket=YOUR_PROJECT_ID-physio-backups \
  --add-volume-mount volume=backups,mount-path=/backups \
  --set-env-vars PHYSIO_DB=/data/physio.db,BACKUP_DIR=/backups,BACKUP_AGE_RECIPIENT=age1... \
  --command python --args backup.py

gcloud scheduler jobs create http physiosaathi-backup-nightly \
  --location asia-south1 --schedule "30 2 * * *" --time-zone Asia/Kolkata \
  --uri "https://asia-south1-run.googleapis.com/apis/run.googleapis.com/v1/namespaces/YOUR_PROJECT_ID/jobs/physiosaathi-backup-nightly:run" \
  --http-method POST \
  --oauth-service-account-email physiosaathi-backup@YOUR_PROJECT_ID.iam.gserviceaccount.com
```

Notes: the job image tag above says `latest`, but the deploy script tags
images by timestamp — use the current tag, or re-point the job after each
deploy (`gcloud run jobs update … --image …`). The scheduler's service
account also needs `roles/run.invoker` on the job. Test once by hand with
`gcloud run jobs execute physiosaathi-backup-nightly --region asia-south1`
and check a `physio-*.db.gz.age` file lands in the backups bucket. A backup
you have never restored is a hope, not a backup: rehearse the restore
(`python backup.py --restore … --key physio-backup-key.txt --to physio.db`,
see README) before real patients depend on it.

## Updating and rolling back

- **Update:** change the code, run `./deploy-cloudrun.sh` again. Each run
  builds a new timestamped image and creates a new Cloud Run revision;
  traffic moves to it automatically. One update is not invisible: the
  first version that stores tokens only as hashes invalidates every
  existing token (rather than hashing plain-text tokens in place, which
  would keep a copied token working), so everybody signs in once by hand
  afterwards and automatic backup pauses until they do. Accounts and
  backups in the bucket are untouched.
- **Roll back:** Console → Cloud Run → `physiosaathi-backup` → Revisions →
  pick the previous revision → "Manage traffic" → send 100% to it. Or:
  `gcloud run services update-traffic physiosaathi-backup --region asia-south1 --to-revisions REVISION=100`.
  The database in the bucket is untouched by rollbacks either way.
- **Logs:** `gcloud run services logs read physiosaathi-backup --region asia-south1`.
  The server logs one JSON line per request and never logs emails, tokens
  or backup contents.

## If something is wrong

- **Health check fails / 503s:** check the logs. The usual causes are the
  bucket mount (service account missing `storage.objectAdmin` on the data
  bucket) or a bad `GOOGLE_CLIENT_ID` (that only breaks Google sign-in,
  not health).
- **"database is locked" in logs:** something else is writing — most
  likely `--max-instances` was raised, or the nightly job ran a restore
  against the live file. Back to 1 instance.
- **Google sign-in refused:** server `GOOGLE_CLIENT_ID` and the app's
  `googleWebClientId` must be the same Web client ID, and the Android
  OAuth client must match the app's signing key.
- **Slow first backup of the day:** cold start; expected with
  scale-to-zero.
