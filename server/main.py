"""
Physio Saathi backup server.

One job: hold one JSON backup per account and give it back. It does not read the backup, does
not run any health logic, and has no idea what an exercise is -- all of that stays on the
phone, which is where it worked before any of this existed.

Deliberately small. There is no framework beyond FastAPI, no ORM, and no user interface. A
backup server for a rehabilitation app is not where cleverness belongs: it is where somebody's
medical history is kept, so the less of it there is, the less of it can be wrong.

Run it:
    pip install -r requirements.txt
    uvicorn main:app --reload
"""

import json
import os
import secrets
import sqlite3
import time
from contextlib import closing
from hashlib import pbkdf2_hmac
from hmac import compare_digest

from fastapi import FastAPI, Header, HTTPException, Request, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

import logs

def _load_env_file(path: str = ".env") -> None:
    """
    Reads KEY=value lines from a .env file beside this one, if there is one.

    Written by hand rather than with python-dotenv so the server keeps its short dependency
    list: a backup server holding medical histories is not the place to add a package for
    twelve lines of parsing.

    A real environment variable always wins over the file. That way a deployment that sets
    GOOGLE_CLIENT_ID properly is never quietly overridden by a stale file somebody copied
    onto the host.
    """
    try:
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), path), encoding="utf-8") as handle:
            for line in handle:
                line = line.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                key, _, value = line.partition("=")
                key = key.strip()
                value = value.strip().strip('"').strip("'")
                if key and key not in os.environ:
                    os.environ[key] = value
    except FileNotFoundError:
        pass


_load_env_file()

# The same cost the phone uses, for the same reason: expensive to guess, quick enough to wait for.
ITERATIONS = 120_000
SALT_BYTES = 16
TOKEN_BYTES = 32

# Tokens last a day. Long enough that a patient backing up twice in an evening signs in once;
# short enough that a token taken off a phone stops being useful.
TOKEN_LIFETIME_SECONDS = 24 * 60 * 60

# Wrong sign-in tries. Counted per email address and per client address, over a sliding window.
#
# Per account is the one that matters: ten guesses every fifteen minutes is about a thousand a
# day, which gets nowhere against even an ordinary password, while a patient who mistypes a few
# times is never stopped. The count is kept for any address that is tried, registered or not,
# so being stopped says nothing about whether an account exists.
#
# Per client stops one source from walking through many accounts a few guesses each. It is set
# much higher than the per-account limit because mobile networks in India put a great many
# phones behind one public address, and a whole village should not share ten tries.
SIGNIN_WINDOW_SECONDS = 15 * 60
MAX_FAILURES_PER_ACCOUNT = 10
MAX_FAILURES_PER_CLIENT = 50

# A snapshot of one person's plan and history. Generous, because a patient with three years of
# daily sessions should never be told their history is too big to keep.
MAX_BACKUP_BYTES = 8 * 1024 * 1024

DB_PATH = os.environ.get("PHYSIO_DB", "physio.db")

logs.configure()
log = logs.log

app = FastAPI(title="Physio Saathi backup", docs_url=None, redoc_url=None)


def db():
    # A request that finds the database busy (the nightly backup copying it, say) waits up to
    # five seconds for it instead of failing at once.
    connection = sqlite3.connect(DB_PATH, timeout=5)
    connection.row_factory = sqlite3.Row
    return connection


def journal_mode() -> str:
    # WAL by default: readers no longer wait for a writer, and backup.py can copy the
    # database while patients are backing up. But WAL needs a shared-memory file (-shm)
    # that network filesystems cannot provide -- on Cloud Run with the database on a
    # Cloud Storage bucket mount (see CLOUD_RUN.md) it fails, so that deployment sets
    # PHYSIO_JOURNAL_MODE=DELETE, the classic rollback journal. Anything else is refused
    # rather than passed through to the PRAGMA.
    mode = os.environ.get("PHYSIO_JOURNAL_MODE", "WAL").strip().upper()
    return mode if mode in ("WAL", "DELETE") else "WAL"


def setup():
    with closing(db()) as connection:
        # The setting is stored in the file; asking again on every start is harmless and
        # is what moves an existing database if the deployment changes its mind.
        connection.execute(f"PRAGMA journal_mode={journal_mode()}")
    with closing(db()) as connection, connection:
        connection.executescript(
            """
            CREATE TABLE IF NOT EXISTS accounts (
                email TEXT PRIMARY KEY,
                password_hash BLOB NOT NULL,
                password_salt BLOB NOT NULL,
                iterations INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                google_subject TEXT
            );
            CREATE TABLE IF NOT EXISTS backups (
                email TEXT PRIMARY KEY REFERENCES accounts(email),
                payload TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS tokens (
                token TEXT PRIMARY KEY,
                email TEXT NOT NULL REFERENCES accounts(email),
                expires_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS signin_failures (
                key TEXT NOT NULL,
                at INTEGER NOT NULL
            );
            CREATE INDEX IF NOT EXISTS signin_failures_key ON signin_failures (key, at);
            """
        )
        # For a server that was already running before Google sign-in existed. SQLite has no
        # "ADD COLUMN IF NOT EXISTS", and the alternative to catching this is reading the
        # table definition back and parsing it.
        try:
            connection.execute("ALTER TABLE accounts ADD COLUMN google_subject TEXT")
        except sqlite3.OperationalError:
            pass


setup()


# ----- passwords -------------------------------------------------------------------------

def hash_password(password: str, salt: bytes, iterations: int = ITERATIONS) -> bytes:
    return pbkdf2_hmac("sha256", password.encode("utf-8"), salt, iterations)


# Hashed against when nobody has the address that was tried. Without it, an unknown address
# answers in a millisecond and a real one only after the full PBKDF2 cost, and the difference
# in time says which addresses have accounts just as plainly as a different message would.
_NOBODY_SALT = os.urandom(SALT_BYTES)


def check_password(password: str, row) -> bool:
    if row is None:
        hash_password(password, _NOBODY_SALT)
        return False
    candidate = hash_password(password, row["password_salt"], row["iterations"])
    # Constant time: a comparison that stops at the first wrong byte tells an attacker,
    # through its own timing, how much of their guess was right.
    return compare_digest(candidate, row["password_hash"])


# ----- the limit on wrong tries -----------------------------------------------------------

def now() -> int:
    """Seconds since the epoch. One place, so the tests can move the clock."""
    return int(time.time())


def client_address(request: Request) -> str:
    # Behind a proxy this is the proxy unless uvicorn is told to trust its forwarded header;
    # server/README.md says how.
    return request.client.host if request.client else "unknown"


def _failure_keys(email: str, client: str) -> list[tuple[str, int]]:
    return [
        (f"account:{email}", MAX_FAILURES_PER_ACCOUNT),
        (f"client:{client}", MAX_FAILURES_PER_CLIENT),
    ]


def refuse_if_too_many_tries(email: str, client: str) -> None:
    """
    429 with Retry-After when this address or this client has used up its wrong tries.

    Checked before the password is, and a right password is refused too while the limit
    stands: otherwise the limit only slows down wrong guesses and lets the right one through,
    which is no limit at all.
    """
    current = now()
    with closing(db()) as connection, connection:
        connection.execute(
            "DELETE FROM signin_failures WHERE at <= ?", (current - SIGNIN_WINDOW_SECONDS,)
        )
        for key, limit in _failure_keys(email, client):
            # The limit-th most recent failure. Once it leaves the window, the count is under
            # the limit again, so that is exactly how long to wait.
            row = connection.execute(
                "SELECT at FROM signin_failures WHERE key = ? ORDER BY at DESC LIMIT 1 OFFSET ?",
                (key, limit - 1),
            ).fetchone()
            if row is not None:
                wait = max(1, row["at"] + SIGNIN_WINDOW_SECONDS - current)
                # Which limit, not whose: the key holds the email or the client's address.
                log.warning(
                    "sign-in refused, too many wrong tries",
                    extra={"event": "signin_limited_" + key.split(":", 1)[0]},
                )
                raise HTTPException(
                    status_code=429,
                    detail="too many tries, wait and try again",
                    headers={"Retry-After": str(wait)},
                )


def record_failure(email: str, client: str) -> None:
    current = now()
    with closing(db()) as connection, connection:
        connection.executemany(
            "INSERT INTO signin_failures (key, at) VALUES (?, ?)",
            [(key, current) for key, _ in _failure_keys(email, client)],
        )


def clear_failures(email: str) -> None:
    # Only the account's count. The client's stays: one success between many failures on
    # other accounts should not reset the count for whoever is doing that.
    with closing(db()) as connection, connection:
        connection.execute("DELETE FROM signin_failures WHERE key = ?", (f"account:{email}",))


def issue_token(email: str) -> str:
    token = secrets.token_urlsafe(TOKEN_BYTES)
    with closing(db()) as connection, connection:
        connection.execute("DELETE FROM tokens WHERE expires_at < ?", (int(time.time()),))
        connection.execute(
            "INSERT INTO tokens (token, email, expires_at) VALUES (?, ?, ?)",
            (token, email, int(time.time()) + TOKEN_LIFETIME_SECONDS),
        )
    return token


def account_for(authorization: str | None) -> str:
    """The email behind a bearer token, or 401."""
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="not signed in")
    token = authorization[len("Bearer "):]
    with closing(db()) as connection:
        row = connection.execute(
            "SELECT email, expires_at FROM tokens WHERE token = ?", (token,)
        ).fetchone()
    if row is None or row["expires_at"] < int(time.time()):
        raise HTTPException(status_code=401, detail="not signed in")
    return row["email"]


# ----- the endpoints ----------------------------------------------------------------------

class Credentials(BaseModel):
    email: str = Field(min_length=3, max_length=320)
    password: str = Field(min_length=8, max_length=1024)


@app.post("/v1/register")
def register(credentials: Credentials):
    email = credentials.email.strip().lower()
    salt = os.urandom(SALT_BYTES)
    with closing(db()) as connection, connection:
        existing = connection.execute(
            "SELECT email FROM accounts WHERE email = ?", (email,)
        ).fetchone()
        if existing is not None:
            # Not "this email is taken": on a server, that answer tells whoever is asking
            # which addresses are registered. The phone tries signing in first anyway.
            raise HTTPException(status_code=401, detail="could not register")
        connection.execute(
            "INSERT INTO accounts (email, password_hash, password_salt, iterations, created_at)"
            " VALUES (?, ?, ?, ?, ?)",
            (email, hash_password(credentials.password, salt), salt, ITERATIONS, int(time.time())),
        )
    log.info("account created", extra={"event": "account_created"})
    return {"token": issue_token(email)}


@app.post("/v1/signin")
def signin(credentials: Credentials, request: Request):
    email = credentials.email.strip().lower()
    client = client_address(request)
    refuse_if_too_many_tries(email, client)
    with closing(db()) as connection:
        row = connection.execute("SELECT * FROM accounts WHERE email = ?", (email,)).fetchone()
    if not check_password(credentials.password, row):
        record_failure(email, client)
        raise HTTPException(status_code=401, detail="email or password is wrong")
    clear_failures(email)
    return {"token": issue_token(email)}


class GoogleToken(BaseModel):
    id_token: str = Field(min_length=16, max_length=8192)
    # Only for an address that already has a password account here; see below.
    password: str | None = Field(default=None, max_length=1024)
    replace_existing: bool = False


def _create_google_account(connection, email: str, subject: str) -> None:
    # No password column to fill: a Google account has none here. The columns are NOT NULL, so
    # they get random bytes that no password can ever hash to.
    connection.execute(
        "INSERT INTO accounts (email, password_hash, password_salt, iterations,"
        " created_at, google_subject) VALUES (?, ?, ?, ?, ?, ?)",
        (email, os.urandom(32), os.urandom(SALT_BYTES), ITERATIONS, int(time.time()), subject),
    )


@app.post("/v1/signin/google")
def signin_google(body: GoogleToken, request: Request):
    """
    Signs in with a Google id token.

    This is where the token is actually checked. The phone reads the email out of it to decide
    which local row to open, but nothing the phone says about who it is reaches this database
    without Google's signature being verified here first.

    GOOGLE_CLIENT_ID must be set in the environment -- the same "Web application" client id the
    app is built with. Without it this endpoint refuses every request rather than accepting
    tokens meant for somebody else's project, which is what skipping the audience check would
    amount to.
    """
    client_id = os.environ.get("GOOGLE_CLIENT_ID", "").strip()
    if not client_id:
        raise HTTPException(status_code=503, detail="google sign-in is not configured")

    try:
        from google.auth.transport import requests as google_requests
        from google.oauth2 import id_token as google_id_token
    except ImportError:  # pragma: no cover - a deployment that skipped the dependency
        raise HTTPException(status_code=503, detail="google sign-in is not configured")

    try:
        claims = google_id_token.verify_oauth2_token(
            body.id_token, google_requests.Request(), client_id
        )
    except ValueError:
        # Covers a bad signature, the wrong audience, and an expired token alike. The phone
        # is told no more than that it did not work: which of the three it was is only useful
        # to somebody trying them in turn.
        raise HTTPException(status_code=401, detail="could not sign in with google")

    # verify_oauth2_token already checks the issuer and the audience. What is left is the
    # thing it cannot know: that Google actually says this address belongs to this person.
    if not claims.get("email_verified"):
        raise HTTPException(status_code=401, detail="could not sign in with google")

    email = (claims.get("email") or "").strip().lower()
    subject = claims.get("sub") or ""
    if not email or not subject:
        raise HTTPException(status_code=401, detail="could not sign in with google")

    with closing(db()) as connection:
        row = connection.execute("SELECT * FROM accounts WHERE email = ?", (email,)).fetchone()

    if row is None:
        try:
            with closing(db()) as connection, connection:
                _create_google_account(connection, email, subject)
            log.info("account created", extra={"event": "account_created_google"})
        except sqlite3.IntegrityError:
            # Somebody registered the same address in the moment between the look and the
            # insert. Refuse rather than guess whose it is; trying again takes the path below.
            raise HTTPException(status_code=401, detail="could not sign in with google")
        return {"token": issue_token(email)}

    if row["google_subject"] is not None:
        if row["google_subject"] != subject:
            # Same address, different Google account. Google does reuse addresses after a
            # deletion, and handing the backup to the new owner would be the wrong answer.
            raise HTTPException(status_code=401, detail="could not sign in with google")
        return {"token": issue_token(email)}

    # An account made here with a password, under the address Google has just proved belongs
    # to this person. Registering never proved the address -- anybody can type anybody's
    # email -- so the account may be theirs from before, or somebody else's set up in their
    # name to collect whatever they back up later. Joining the two silently would hand the
    # second case a key to this person's medical history. So the account is joined only when
    # this person shows they hold its password too; otherwise they may throw it away and start
    # fresh, which Google's proof of the address entitles them to.
    if body.replace_existing:
        with closing(db()) as connection, connection:
            connection.execute("DELETE FROM backups WHERE email = ?", (email,))
            connection.execute("DELETE FROM tokens WHERE email = ?", (email,))
            connection.execute("DELETE FROM accounts WHERE email = ?", (email,))
            _create_google_account(connection, email, subject)
        clear_failures(email)
        return {"token": issue_token(email)}

    if body.password is None:
        # Not 401: the phone needs to know to ask for the password. Telling it is safe here,
        # because only the owner of the address can have got this far.
        raise HTTPException(status_code=409, detail="password_account_exists")

    client = client_address(request)
    refuse_if_too_many_tries(email, client)
    if not check_password(body.password, row):
        record_failure(email, client)
        raise HTTPException(status_code=401, detail="could not sign in with google")
    clear_failures(email)
    with closing(db()) as connection, connection:
        connection.execute(
            "UPDATE accounts SET google_subject = ? WHERE email = ?", (subject, email)
        )
    return {"token": issue_token(email)}


@app.post("/v1/token/refresh")
def refresh_token(authorization: str | None = Header(default=None)):
    """A fresh token for a still-valid one.

    Automatic daily backup keeps its sign-in alive this way instead of storing the
    patient's password. An expired token refreshes nothing: the patient signs in
    again by hand, which is also the moment a stolen token stops being useful.
    """
    email = account_for(authorization)
    return {"token": issue_token(email)}


@app.get("/v1/backup/meta")
def backup_meta(authorization: str | None = Header(default=None)):
    email = account_for(authorization)
    with closing(db()) as connection:
        row = connection.execute(
            "SELECT updated_at FROM backups WHERE email = ?", (email,)
        ).fetchone()
    return {"updatedAt": row["updated_at"] if row else None}


@app.post("/v1/backup")
async def put_backup(request: Request, authorization: str | None = Header(default=None)):
    email = account_for(authorization)
    raw = await request.body()
    if len(raw) > MAX_BACKUP_BYTES:
        raise HTTPException(status_code=413, detail="backup too large")
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        raise HTTPException(status_code=400, detail="not json")
    if not isinstance(payload, dict):
        raise HTTPException(status_code=400, detail="not a backup")

    # The server stamps the time, not the phone. A phone with a wrong clock would otherwise
    # claim its backup is newer than one made afterwards, and quietly win every comparison.
    updated_at = int(time.time() * 1000)
    payload["updatedAt"] = updated_at
    with closing(db()) as connection, connection:
        connection.execute(
            "INSERT INTO backups (email, payload, updated_at) VALUES (?, ?, ?)"
            " ON CONFLICT(email) DO UPDATE SET payload = excluded.payload,"
            " updated_at = excluded.updated_at",
            (email, json.dumps(payload), updated_at),
        )
    log.info("backup saved", extra={"event": "backup_saved", "bytes": len(raw)})
    return {"updatedAt": updated_at}


@app.get("/v1/backup")
def get_backup(authorization: str | None = Header(default=None)):
    email = account_for(authorization)
    with closing(db()) as connection:
        row = connection.execute(
            "SELECT payload FROM backups WHERE email = ?", (email,)
        ).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="no backup yet")
    return JSONResponse(content=json.loads(row["payload"]))


@app.delete("/v1/backup")
def delete_backup(authorization: str | None = Header(default=None)):
    """
    Throws the backup away and keeps the account.

    For somebody who wants the copy on the server gone but still wants to sign in. Answering
    204 whether or not a backup was there is deliberate: "there was nothing to delete" and "it
    is deleted" are the same thing to the person asking, and telling them apart would let
    anybody with a token probe for whether a backup exists.
    """
    email = account_for(authorization)
    with closing(db()) as connection:
        with connection:
            connection.execute("DELETE FROM backups WHERE email = ?", (email,))
    log.info("backup deleted", extra={"event": "backup_deleted"})
    return Response(status_code=204)


@app.delete("/v1/account")
def delete_account(authorization: str | None = Header(default=None)):
    """
    Deletes the account, its backup and every token it has.

    Google Play requires an app that creates accounts to let people delete them, and a
    rehabilitation app holding somebody's medical history had better honour that properly.
    This is not a flag or a grace period: the rows go.

    The tokens go last, so a crash halfway through cannot leave a usable token pointing at an
    account whose data is gone. All three in one transaction, so a crash leaves the account
    whole instead of in pieces.
    """
    email = account_for(authorization)
    with closing(db()) as connection:
        with connection:
            connection.execute("DELETE FROM backups WHERE email = ?", (email,))
            connection.execute("DELETE FROM accounts WHERE email = ?", (email,))
            connection.execute("DELETE FROM tokens WHERE email = ?", (email,))
    log.info("account deleted", extra={"event": "account_deleted"})
    return Response(status_code=204)


@app.get("/v1/health")
def health():
    """
    So a deploy can be checked without an account. Opens the database too, so a container
    whose data disk has gone missing or unreadable shows as unhealthy instead of answering
    every patient with a 500.
    """
    try:
        with closing(db()) as connection:
            connection.execute("SELECT 1 FROM accounts LIMIT 1").fetchall()
    except sqlite3.Error:
        log.error("health check could not read the database", exc_info=True)
        raise HTTPException(status_code=503, detail="database unavailable")
    return {"ok": True, "service": "physio-saathi-backup"}


# Registered after the routes so it knows their paths: a path that is not one of these is
# logged as "other", whatever it was.
app.middleware("http")(logs.request_logging({route.path for route in app.routes}))
