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

38 tests. The ones to care about are `test_one_account_cannot_read_another_persons_backup` and
`test_somebody_who_registered_your_email_first_does_not_get_your_backups`.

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

Behind a host's proxy, every request seems to come from the proxy unless uvicorn is told to
read the forwarded address, and then the limit of 50 wrong sign-ins per client is shared by
every patient at once. On a host whose proxy sets `X-Forwarded-For` (Render, Railway, Fly.io),
add `--proxy-headers --forwarded-allow-ips='*'` to the start command. Only do that behind such
a proxy: exposed directly, it lets a client claim any address it likes. The limit of 10 per
email address does not depend on this and holds either way.

## Sign-in limits

- 10 wrong passwords per email address, and 50 per client address, in any 15 minutes. Then
  `429` with `Retry-After` until enough of them are old enough. The right password is refused
  too while the limit stands. The counts live in the database, so a restart does not reset
  them.
- Somebody else can use this to keep one person out for 15 minutes at a time by guessing at
  their address. That is the price of the limit, and it is much smaller than letting the
  guessing run.
- A Google sign-in is never joined to a password account just because the address matches. See
  `API_CONTRACT.md`.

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
