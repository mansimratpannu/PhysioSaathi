# Physio Saathi backup server

Holds one JSON backup per account and gives it back. It never reads inside a backup and knows
nothing about exercises: all of that stays on the phone.

## Run it on your own machine

```
cd server
pip install -r requirements.txt
uvicorn main:app --reload
```

Then in the app: **Settings → Backup → Server address** → `http://10.0.2.2:8000` from an
emulator, or `http://localhost:8000` if you are running the app on the same machine. Plain
`http` is allowed for these two addresses only.

## Tests

```
pip install pytest
python -m pytest test_server.py -q
```

17 tests. The one to care about is `test_one_account_cannot_read_another_persons_backup`.

## Putting it online

Any host that runs Python will do. Two things to get right:

1. **https.** The app refuses plain `http` for any address that is not localhost, so a host
   that terminates TLS for you (Render, Railway, Fly.io, a reverse proxy) saves work.
2. **A disk that survives a restart.** The database is a single SQLite file, `physio.db`, and
   on most free tiers the filesystem is wiped on every deploy. Point `PHYSIO_DB` at a mounted
   persistent disk, or move to Postgres. **A backup server that silently loses backups is
   worse than no backup server**, because people stop keeping their own copies once they
   believe something else is.

Start command: `uvicorn main:app --host 0.0.0.0 --port $PORT`

## What this server does not do

- No password reset. Recovery is the security question, on the phone.
- No sharing between accounts, no clinician view, no admin page.
- No encryption of the backup at rest beyond whatever the disk provides. Somebody with the
  server's disk can read every snapshot on it. If that matters for your deployment, encrypt
  the volume.

## Deletion

`DELETE /v1/backup` removes a backup; `DELETE /v1/account` removes the account, its backup and
its tokens. Both are reachable from the app in Settings → Backup, so a patient can delete their
own data without asking anybody.

Google Play also wants a **web address** where somebody can request deletion without installing
the app. That is not code and is not in here: it needs to be a page you host and an inbox you
read.
