#!/usr/bin/env bash
# Deploy the Physio Saathi backup server to Google Cloud Run.
#
#   ./deploy-cloudrun.sh PROJECT_ID [REGION]
#   PROJECT_ID=my-project REGION=asia-south1 ./deploy-cloudrun.sh
#
# Optional environment:
#   GOOGLE_CLIENT_ID       OAuth "Web application" client id; without it Google
#                          sign-in is refused and only email+password works.
#   SERVICE                Cloud Run service name   (default physiosaathi-backup)
#   BUCKET                 data bucket name         (default physiosaathi-backup-data-PROJECT_ID)
#   AR_REPO                Artifact Registry repo   (default physiosaathi)
#
# Safe to re-run: every create step checks first, and re-running is also how
# you deploy a new version of the server. See CLOUD_RUN.md for the full guide.
#
# Why it looks the way it does:
#   * The server keeps everything in one SQLite file. Cloud Run containers have
#     a throwaway filesystem, so /data is a Cloud Storage bucket mounted with
#     Cloud Storage FUSE (needs the gen2 execution environment).
#   * SQLite on a bucket mount is only safe with ONE writer, so
#     --max-instances=1 is not a tuning knob, it is correctness. Do not raise
#     it. If this outgrows one instance, move the database to Cloud SQL.
#   * WAL journal mode needs a shared-memory file FUSE cannot provide, so the
#     service runs with PHYSIO_JOURNAL_MODE=DELETE (see journal_mode() in
#     main.py). Slightly slower, correct on this filesystem.
#   * Bucket versioning is switched on: every overwrite of physio.db keeps the
#     previous version, which is a cheap safety net under the database.
#   * --allow-unauthenticated: patients' phones call this directly; the app
#     itself checks account tokens on every request. Cloud Run IAM in front
#     would just break the app.
#   * FORWARDED_ALLOW_IPS=*: Cloud Run's proxy is the only way in, and the
#     sign-in rate limiter needs the real client address from X-Forwarded-For.
set -euo pipefail

PROJECT_ID="${1:-${PROJECT_ID:-}}"
REGION="${2:-${REGION:-asia-south1}}"
SERVICE="${SERVICE:-physiosaathi-backup}"
AR_REPO="${AR_REPO:-physiosaathi}"
GOOGLE_CLIENT_ID="${GOOGLE_CLIENT_ID:-}"

if [[ -z "$PROJECT_ID" ]]; then
  echo "Usage: $0 PROJECT_ID [REGION]   (or set PROJECT_ID in the environment)" >&2
  exit 1
fi
BUCKET="${BUCKET:-physiosaathi-backup-data-${PROJECT_ID}}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IMAGE="${REGION}-docker.pkg.dev/${PROJECT_ID}/${AR_REPO}/backup-server"
TAG="$(date -u +%Y%m%d%H%M%S)"
SERVICE_ACCOUNT="physiosaathi-backup@${PROJECT_ID}.iam.gserviceaccount.com"

command -v gcloud >/dev/null || { echo "gcloud not found. Install the Google Cloud CLI first (see CLOUD_RUN.md)." >&2; exit 1; }

echo "Project: $PROJECT_ID   Region: $REGION   Service: $SERVICE   Bucket: gs://$BUCKET"
gcloud config set project "$PROJECT_ID" >/dev/null

echo "==> Enabling APIs (run, artifactregistry, cloudbuild, storage)"
gcloud services enable run.googleapis.com artifactregistry.googleapis.com \
  cloudbuild.googleapis.com storage.googleapis.com --project "$PROJECT_ID"

echo "==> Artifact Registry repository '$AR_REPO'"
if ! gcloud artifacts repositories describe "$AR_REPO" --location "$REGION" --project "$PROJECT_ID" >/dev/null 2>&1; then
  gcloud artifacts repositories create "$AR_REPO" --repository-format=docker \
    --location "$REGION" --project "$PROJECT_ID" \
    --description="Physio Saathi server images"
fi

echo "==> Data bucket gs://$BUCKET"
if ! gcloud storage buckets describe "gs://$BUCKET" --project "$PROJECT_ID" >/dev/null 2>&1; then
  gcloud storage buckets create "gs://$BUCKET" --project "$PROJECT_ID" \
    --location "$REGION" --uniform-bucket-level-access
fi
# Previous versions of physio.db are kept: a safety net if a write goes wrong.
gcloud storage buckets update "gs://$BUCKET" --versioning --project "$PROJECT_ID" >/dev/null

echo "==> Service account $SERVICE_ACCOUNT"
if ! gcloud iam service-accounts describe "$SERVICE_ACCOUNT" --project "$PROJECT_ID" >/dev/null 2>&1; then
  gcloud iam service-accounts create physiosaathi-backup --project "$PROJECT_ID" \
    --display-name="Physio Saathi backup server"
fi
# It may touch this one bucket and nothing else.
gcloud storage buckets add-iam-policy-binding "gs://$BUCKET" \
  --member="serviceAccount:${SERVICE_ACCOUNT}" \
  --role="roles/storage.objectAdmin" --project "$PROJECT_ID" >/dev/null

echo "==> Building image ${IMAGE}:${TAG} (Cloud Build; no local Docker needed)"
gcloud builds submit "$SCRIPT_DIR" --tag "${IMAGE}:${TAG}" --project "$PROJECT_ID"

ENV_VARS="PHYSIO_DB=/data/physio.db,PHYSIO_JOURNAL_MODE=DELETE,FORWARDED_ALLOW_IPS=*"
if [[ -n "$GOOGLE_CLIENT_ID" ]]; then
  ENV_VARS="${ENV_VARS},GOOGLE_CLIENT_ID=${GOOGLE_CLIENT_ID}"
else
  echo "WARNING: GOOGLE_CLIENT_ID is not set -- Google sign-in will be refused" >&2
  echo "         until you redeploy with it (see CLOUD_RUN.md). Email+password works." >&2
fi

echo "==> Deploying Cloud Run service '$SERVICE'"
gcloud run deploy "$SERVICE" \
  --image "${IMAGE}:${TAG}" \
  --region "$REGION" \
  --project "$PROJECT_ID" \
  --service-account "$SERVICE_ACCOUNT" \
  --execution-environment gen2 \
  --add-volume "name=data,type=cloud-storage,bucket=${BUCKET}" \
  --add-volume-mount "volume=data,mount-path=/data" \
  --allow-unauthenticated \
  --max-instances 1 \
  --min-instances 0 \
  --memory 512Mi \
  --cpu 1 \
  --timeout 60 \
  --set-env-vars "$ENV_VARS"

URL="$(gcloud run services describe "$SERVICE" --region "$REGION" --project "$PROJECT_ID" \
  --format='value(status.url)')"

echo
echo "Deployed: $URL"
if command -v curl >/dev/null; then
  echo "Health check: $URL/v1/health"
  for attempt in 1 2 3 4 5; do
    if curl -fsS --max-time 30 "$URL/v1/health"; then echo; break; fi
    echo "  (attempt $attempt failed; first start can be slow, retrying)"
    sleep 5
  done
fi
cat <<EOF

Next steps:
  1. In the app: Settings -> Backup -> Server address -> $URL
     (or bake it in as the default server address in a new app build).
  2. Sign up / sign in once and run a backup, then check it restores.
  3. Set up the nightly encrypted backup job -- see CLOUD_RUN.md,
     "Backups of the database". Bucket versioning alone is not a backup.
  4. To deploy a new server version later: just run this script again.
EOF
