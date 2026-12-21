"""
Physio Saathi backup server.

One job: hold one JSON backup per account and give it back -- to its owner, and read-only to
a caregiver or doctor the owner has linked with an invite code. A linked doctor may also
leave a plan proposal for the patient to accept or decline on the phone. It does not read
the backup, does not run any health logic, and has no idea what an exercise is -- all of
that stays on the phone, which is where it worked before any of this existed.

Deliberately small. There is no framework beyond FastAPI, no ORM, and no user interface. A
backup server for a rehabilitation app is not where cleverness belongs: it is where somebody's
medical history is kept, so the less of it there is, the less of it can be wrong.

Run it:
    pip install -r requirements.txt
    uvicorn main:app --reload
"""

import json
import os
import re
import secrets
import sqlite3
import time
import uuid
from contextlib import closing
from hashlib import pbkdf2_hmac, sha256
from hmac import compare_digest
from typing import Literal

from fastapi import FastAPI, Header, HTTPException, Request, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, ValidationError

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
# short enough that a token taken off a phone stops being useful. Refreshing exchanges a token
# for a new one and kills the old one (see /v1/token/refresh), so automatic backup can keep a
# sign-in alive -- but only up to an absolute cap measured from the original sign-in. Without
# the cap, one token taken off a phone and refreshed daily would work for ever; with it, every
# session ends within 90 days and the patient signs in by hand again, which is also the moment
# a stolen token finally stops being useful.
TOKEN_LIFETIME_SECONDS = 24 * 60 * 60
SESSION_LIFETIME_SECONDS = 90 * 24 * 60 * 60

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

# Registering is limited per client address too, counted the same way and over the same
# window, but under its own keys and counting every attempt, not just failures: the abuse is
# making accounts (and probing which addresses already have one, which /v1/register now
# answers plainly -- see there), and a successful registration is exactly what has to be
# slowed down. The number matches the per-client sign-in limit for the same reason that one
# is high: many phones share one public address, and a clinic signing a waiting room up
# should not be stopped. What it stops is one source creating or probing accounts by script.
MAX_REGISTRATIONS_PER_CLIENT = 50

# A snapshot of one person's plan and history. Generous, because a patient with three years of
# daily sessions should never be told their history is too big to keep.
MAX_BACKUP_BYTES = 8 * 1024 * 1024

# A caregiver invite: the patient reads an 8-character code to somebody they trust, who types
# it into their own account to get read-only access to the patient's backup. Seven days is
# long enough to get round to it, short enough that a code written on a fridge note stops
# working. The alphabet leaves out 0/O, 1/I and L, the characters people misread aloud or
# mistype from handwriting; 31 characters, 8 long, is about 850 billion codes, and wrong
# guesses are limited like wrong passwords (see redeem below).
INVITE_LIFETIME_SECONDS = 7 * 24 * 60 * 60
INVITE_CODE_LENGTH = 8
INVITE_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

# Who an invite or link is for. A caregiver only reads. A doctor reads the same way and may
# also propose plan changes, which the patient accepts or declines; the proposal itself
# changes nothing here. One active invite per patient per role, so handing a code to a
# doctor never cancels the one waiting for a daughter, or the other way round.
ROLES = ("CAREGIVER", "DOCTOR")
Role = Literal["CAREGIVER", "DOCTOR"]

# A doctor's plan proposal: a note and up to twenty exercise changes. Small on purpose --
# it is a suggestion typed on a phone, not a document -- and capped so the table cannot be
# used as free storage by anybody who talks a patient into a doctor link.
MAX_PROPOSAL_BYTES = 32 * 1024
MAX_PROPOSAL_EXERCISES = 20

# How many proposals one doctor may leave for one patient. Pending is the live one: ten
# unanswered suggestions is already more than a patient can act on, and a doctor who has
# reached it needs the patient to decide some, not an eleventh. Total is the storage bound:
# decided proposals are kept so both phones can show the history, but not for ever -- 200
# at 32 KB is about 6 MB for one pair, and at one a week it is nearly four years of them.
# Past either, proposing answers 429 until (for pending) the patient decides some.
MAX_PENDING_PROPOSALS_PER_PAIR = 10
MAX_PROPOSALS_PER_PAIR = 200

# Every other request body is credentials, an invite code or a Google id token (at most
# 8 KB by its field limit). 64 KB is far more than any of them and far less than anything
# worth sending to make the server hold it in memory. Enforced by the middleware below,
# before the body is read, not after: see BodySizeLimitMiddleware.
MAX_REQUEST_BYTES = 64 * 1024

DB_PATH = os.environ.get("PHYSIO_DB", "physio.db")

logs.configure()
log = logs.log

# No docs, no schema: /docs and /redoc were already off, and openapi_url=None turns
# /openapi.json off too. Nothing here needs a public map of the routes.
app = FastAPI(title="Physio Saathi backup", docs_url=None, redoc_url=None, openapi_url=None)


class _BodyTooLarge(Exception):
    """Raised into the app when a streamed body passes its limit; caught by the middleware."""


_PROPOSAL_PATH = re.compile(r"^/v1/doctor/patients/[^/]+/proposals$")


def _body_limit(method: str, path: str) -> tuple[int, str]:
    if method == "POST" and path == "/v1/backup":
        return MAX_BACKUP_BYTES, "backup too large"
    if method == "POST" and _PROPOSAL_PATH.match(path):
        return MAX_PROPOSAL_BYTES, "proposal too large"
    return MAX_REQUEST_BYTES, "request too large"


class BodySizeLimitMiddleware:
    """
    Refuses an over-large body before it is read into memory, answering 413.

    Checking the length after `await request.body()` -- which is what the endpoints used to
    do on their own -- only decides whether to keep a body the server has already held
    whole, so anybody could make it hold as much as they cared to send. Two checks instead:
    a declared Content-Length over the limit is refused without reading a byte, and a body
    sent without one (chunked) is counted as it streams and cut off the moment it passes
    the limit, so at most one chunk over the limit is ever held.

    The limit depends on the route (see _body_limit): 8 MB for a backup, 32 KB for a
    proposal, 64 KB for everything else. The endpoints keep their own checks as well, so
    the limit holds even if this middleware is ever taken out.

    A proxy in front may refuse sooner -- Caddy is set to 10 MB (see Caddyfile), and Cloud
    Run has its own platform limit -- but both are coarser than these and neither knows
    which route is which, so the server does not rely on them.
    """

    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        limit, detail = _body_limit(scope.get("method", ""), scope.get("path", ""))
        for name, value in scope.get("headers", []):
            if name == b"content-length":
                try:
                    declared = int(value)
                except ValueError:
                    declared = None
                if declared is not None and declared > limit:
                    await JSONResponse(status_code=413, content={"detail": detail})(
                        scope, receive, send
                    )
                    return
                break

        received = 0

        async def counting_receive():
            nonlocal received
            message = await receive()
            if message["type"] == "http.request":
                received += len(message.get("body", b""))
                if received > limit:
                    raise _BodyTooLarge
            return message

        response_started = False

        async def tracking_send(message):
            nonlocal response_started
            if message["type"] == "http.response.start":
                response_started = True
            await send(message)

        try:
            await self.app(scope, counting_receive, tracking_send)
        except _BodyTooLarge:
            if response_started:  # pragma: no cover - no endpoint answers before reading
                raise
            await JSONResponse(status_code=413, content={"detail": detail})(
                scope, receive, send
            )


# Added before the request-logging middleware at the bottom of this file, so logging wraps
# this one and a 413 is logged and carries an X-Request-ID like every other answer.
app.add_middleware(BodySizeLimitMiddleware)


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
                token_hash TEXT PRIMARY KEY,
                email TEXT NOT NULL REFERENCES accounts(email),
                expires_at INTEGER NOT NULL,
                session_started_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS signin_failures (
                key TEXT NOT NULL,
                at INTEGER NOT NULL
            );
            CREATE INDEX IF NOT EXISTS signin_failures_key ON signin_failures (key, at);
            CREATE TABLE IF NOT EXISTS caregiver_invites (
                patient_email TEXT NOT NULL REFERENCES accounts(email),
                role TEXT NOT NULL DEFAULT 'CAREGIVER',
                code_hash TEXT NOT NULL UNIQUE,
                created_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL,
                used_at INTEGER,
                PRIMARY KEY (patient_email, role)
            );
            CREATE TABLE IF NOT EXISTS caregiver_links (
                patient_email TEXT NOT NULL REFERENCES accounts(email),
                caregiver_email TEXT NOT NULL REFERENCES accounts(email),
                role TEXT NOT NULL DEFAULT 'CAREGIVER',
                created_at INTEGER NOT NULL,
                revoked_at INTEGER,
                PRIMARY KEY (patient_email, caregiver_email)
            );
            CREATE INDEX IF NOT EXISTS caregiver_links_caregiver
                ON caregiver_links (caregiver_email, revoked_at);
            CREATE TABLE IF NOT EXISTS doctor_proposals (
                id TEXT PRIMARY KEY,
                patient_email TEXT NOT NULL REFERENCES accounts(email),
                doctor_email TEXT NOT NULL REFERENCES accounts(email),
                payload TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'pending',
                created_at INTEGER NOT NULL,
                decided_at INTEGER
            );
            CREATE INDEX IF NOT EXISTS doctor_proposals_patient
                ON doctor_proposals (patient_email, status, created_at);
            CREATE INDEX IF NOT EXISTS doctor_proposals_doctor
                ON doctor_proposals (doctor_email, patient_email, created_at);
            """
        )
        # For a server that was already running before Google sign-in existed. SQLite has no
        # "ADD COLUMN IF NOT EXISTS", and the alternative to catching this is reading the
        # table definition back and parsing it.
        try:
            connection.execute("ALTER TABLE accounts ADD COLUMN google_subject TEXT")
        except sqlite3.OperationalError:
            pass
        _migrate_caregiver_roles(connection)
        _migrate_tokens(connection)


def _migrate_caregiver_roles(connection) -> None:
    """
    Brings a database made before roles existed up to the schema above.

    A deployed server from before caregiver links has neither table, so the CREATEs above
    already made them correctly and this does nothing. A database that has the caregiver
    tables without roles needs two things: the links table just gains the column (every
    existing link was a caregiver), but the invites table's primary key itself changes --
    one invite per patient becomes one per patient per role -- and SQLite cannot alter a
    primary key, so that table is rebuilt with its rows carried across.
    """
    link_columns = {row["name"] for row in connection.execute("PRAGMA table_info(caregiver_links)")}
    if link_columns and "role" not in link_columns:
        connection.execute(
            "ALTER TABLE caregiver_links ADD COLUMN role TEXT NOT NULL DEFAULT 'CAREGIVER'"
        )

    invite_info = list(connection.execute("PRAGMA table_info(caregiver_invites)"))
    if not invite_info:
        return
    primary_key = {row["name"] for row in invite_info if row["pk"]}
    if primary_key == {"patient_email", "role"}:
        return
    role = "role" if any(row["name"] == "role" for row in invite_info) else "'CAREGIVER'"
    # One statement at a time, not executescript: that commits first, and the rebuild
    # should happen inside setup's transaction or not at all.
    connection.execute(
        """
        CREATE TABLE caregiver_invites_new (
            patient_email TEXT NOT NULL REFERENCES accounts(email),
            role TEXT NOT NULL DEFAULT 'CAREGIVER',
            code_hash TEXT NOT NULL UNIQUE,
            created_at INTEGER NOT NULL,
            expires_at INTEGER NOT NULL,
            used_at INTEGER,
            PRIMARY KEY (patient_email, role)
        )
        """
    )
    connection.execute(
        f"""
        INSERT INTO caregiver_invites_new
            (patient_email, role, code_hash, created_at, expires_at, used_at)
            SELECT patient_email, {role}, code_hash, created_at, expires_at, used_at
            FROM caregiver_invites
        """
    )
    connection.execute("DROP TABLE caregiver_invites")
    connection.execute("ALTER TABLE caregiver_invites_new RENAME TO caregiver_invites")


def _migrate_tokens(connection) -> None:
    """
    Brings a database made before tokens were hashed up to the schema above.

    The old table held the token itself, so a copy of the database was a set of working
    keys to every backup. The new one holds only SHA-256 hashes (see _token_hash) and when
    the session began, for the absolute cap.

    The old rows are thrown away, not hashed in place. Hashing them would keep every
    existing sign-in working, but it would also keep working any token somebody had
    already copied out of the old database -- and a token copied out is exactly what
    hashing at rest is meant to make useless. Invalidating them costs each patient one
    sign-in by hand (automatic backup pauses until they do; the app records the failure
    and a manual backup or sign-in starts it again), and it is the only version that
    closes the hole rather than papering over it. API_CONTRACT.md says the same to
    whoever deploys this, so the re-login is expected, not a surprise.
    """
    columns = {row["name"] for row in connection.execute("PRAGMA table_info(tokens)")}
    if not columns or columns == {"token_hash", "email", "expires_at", "session_started_at"}:
        return
    connection.execute("DROP TABLE tokens")
    connection.execute(
        """
        CREATE TABLE tokens (
            token_hash TEXT PRIMARY KEY,
            email TEXT NOT NULL REFERENCES accounts(email),
            expires_at INTEGER NOT NULL,
            session_started_at INTEGER NOT NULL
        )
        """
    )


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


def _failure_keys(email: str, client: str, kind: str = "signin") -> list[tuple[str, int]]:
    # Sign-in keys keep their original shape so counts already in a running server's database
    # still count. Caregiver-code guesses get their own "redeem:" keys: guessing codes must
    # not lock somebody out of signing in, and wrong passwords must not use up code tries.
    prefix = "" if kind == "signin" else f"{kind}:"
    return [
        (f"{prefix}account:{email}", MAX_FAILURES_PER_ACCOUNT),
        (f"{prefix}client:{client}", MAX_FAILURES_PER_CLIENT),
    ]


def refuse_if_too_many_tries(email: str, client: str, kind: str = "signin") -> None:
    """
    429 with Retry-After when this address or this client has used up its wrong tries.

    Checked before the password (or invite code) is, and a right one is refused too while
    the limit stands: otherwise the limit only slows down wrong guesses and lets the right
    one through, which is no limit at all.
    """
    current = now()
    with closing(db()) as connection, connection:
        connection.execute(
            "DELETE FROM signin_failures WHERE at <= ?", (current - SIGNIN_WINDOW_SECONDS,)
        )
        for scope, (key, limit) in zip(("account", "client"), _failure_keys(email, client, kind)):
            wait = _wait_until_under_limit(connection, key, limit, current)
            if wait is not None:
                # Which limit, not whose: the key holds the email or the client's address.
                log.warning(
                    "refused, too many wrong tries",
                    extra={"event": f"{kind}_limited_{scope}"},
                )
                raise HTTPException(
                    status_code=429,
                    detail="too many tries, wait and try again",
                    headers={"Retry-After": str(wait)},
                )


def _wait_until_under_limit(connection, key: str, limit: int, current: int) -> int | None:
    """
    Seconds until this key is under its limit again, or None if it already is.

    The limit-th most recent try in the window is the one that has to leave it before the
    count drops under the limit, so that is exactly how long to wait.
    """
    row = connection.execute(
        "SELECT at FROM signin_failures WHERE key = ? AND at > ?"
        " ORDER BY at DESC LIMIT 1 OFFSET ?",
        (key, current - SIGNIN_WINDOW_SECONDS, limit - 1),
    ).fetchone()
    if row is None:
        return None
    return max(1, row["at"] + SIGNIN_WINDOW_SECONDS - current)


def record_registration_attempt(client: str) -> None:
    """
    Counts one /v1/register attempt from this client, or refuses it with 429.

    Counted before the account is looked at or the password hashed, and counted whether it
    succeeds, finds the address taken, or fails any other way: probing and account-making
    are the abuse, and both should cost the same. The check and the count happen in one
    immediate transaction so a burst sent in parallel cannot all pass the check before any
    of them is counted. Its own "register:" key, so registering never uses up sign-in
    tries and wrong passwords never use up registrations.
    """
    current = now()
    key = f"register:client:{client}"
    with closing(db()) as connection:
        connection.execute("BEGIN IMMEDIATE")
        try:
            connection.execute(
                "DELETE FROM signin_failures WHERE at <= ?",
                (current - SIGNIN_WINDOW_SECONDS,),
            )
            wait = _wait_until_under_limit(
                connection, key, MAX_REGISTRATIONS_PER_CLIENT, current
            )
            if wait is not None:
                connection.rollback()
                log.warning(
                    "refused, too many registrations",
                    extra={"event": "register_limited_client"},
                )
                raise HTTPException(
                    status_code=429,
                    detail="too many tries, wait and try again",
                    headers={"Retry-After": str(wait)},
                )
            connection.execute(
                "INSERT INTO signin_failures (key, at) VALUES (?, ?)", (key, current)
            )
            connection.commit()
        except HTTPException:
            raise
        except BaseException:
            connection.rollback()
            raise


def record_failure(email: str, client: str, kind: str = "signin") -> None:
    current = now()
    with closing(db()) as connection, connection:
        connection.executemany(
            "INSERT INTO signin_failures (key, at) VALUES (?, ?)",
            [(key, current) for key, _ in _failure_keys(email, client, kind)],
        )


def clear_failures(email: str, kind: str = "signin") -> None:
    # Only the account's count. The client's stays: one success between many failures on
    # other accounts should not reset the count for whoever is doing that.
    prefix = "" if kind == "signin" else f"{kind}:"
    with closing(db()) as connection, connection:
        connection.execute(
            "DELETE FROM signin_failures WHERE key = ?", (f"{prefix}account:{email}",)
        )


def _token_hash(token: str) -> str:
    # Only the hash is stored, so a copy of the database does not hand out working tokens.
    # Plain SHA-256 is enough here, as with invite codes: the token is 32 random bytes, not
    # chosen by a person, so there is nothing to guess slowly.
    return sha256(token.encode("utf-8")).hexdigest()


def _insert_token(connection, email: str, session_started_at: int) -> str:
    """A new token for this session, stored as its hash. The caller owns the transaction."""
    current = now()
    token = secrets.token_urlsafe(TOKEN_BYTES)
    expires_at = min(
        current + TOKEN_LIFETIME_SECONDS,
        session_started_at + SESSION_LIFETIME_SECONDS,
    )
    connection.execute("DELETE FROM tokens WHERE expires_at < ?", (current,))
    connection.execute(
        "INSERT INTO tokens (token_hash, email, expires_at, session_started_at)"
        " VALUES (?, ?, ?, ?)",
        (_token_hash(token), email, expires_at, session_started_at),
    )
    return token


def issue_token(email: str) -> str:
    """A token for a session starting now: a register, a sign-in, a Google sign-in."""
    with closing(db()) as connection, connection:
        return _insert_token(connection, email, now())


def _bearer_token(authorization: str | None) -> str:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="not signed in")
    return authorization[len("Bearer "):]


def _live_token_row(connection, token: str):
    """The token's row if it is still live -- unexpired and inside its session cap."""
    row = connection.execute(
        "SELECT email, expires_at, session_started_at FROM tokens WHERE token_hash = ?",
        (_token_hash(token),),
    ).fetchone()
    current = now()
    if (
        row is None
        or row["expires_at"] < current
        or row["session_started_at"] + SESSION_LIFETIME_SECONDS <= current
    ):
        return None
    return row


def account_for(authorization: str | None) -> str:
    """The email behind a bearer token, or 401."""
    token = _bearer_token(authorization)
    with closing(db()) as connection:
        row = _live_token_row(connection, token)
    if row is None:
        raise HTTPException(status_code=401, detail="not signed in")
    return row["email"]


# ----- the endpoints ----------------------------------------------------------------------

class Credentials(BaseModel):
    email: str = Field(min_length=3, max_length=320)
    password: str = Field(min_length=8, max_length=1024)


@app.post("/v1/register")
def register(credentials: Credentials, request: Request):
    # Counted first, before the address is looked up: see record_registration_attempt.
    record_registration_attempt(client_address(request))
    email = credentials.email.strip().lower()
    salt = os.urandom(SALT_BYTES)
    try:
        with closing(db()) as connection, connection:
            existing = connection.execute(
                "SELECT email FROM accounts WHERE email = ?", (email,)
            ).fetchone()
            if existing is not None:
                # Plainly "already registered", which the app turns into "that email
                # already has an account -- sign in instead". This does tell whoever is
                # asking that the address has an account here. That trade is made on
                # purpose, and API_CONTRACT.md records it: without it, a patient whose
                # sign-in fails and whose register then fails the same way has no idea
                # whether they mistyped, already have an account, or the server is
                # broken -- and this app's patients are the ones who pay for the secrecy.
                # What bounds the probing is the per-client limit above, and what an
                # address having an account reveals is only that: sign-in still answers
                # a wrong password and an unknown address identically.
                raise HTTPException(status_code=409, detail="account already exists")
            connection.execute(
                "INSERT INTO accounts (email, password_hash, password_salt, iterations, created_at)"
                " VALUES (?, ?, ?, ?, ?)",
                (email, hash_password(credentials.password, salt), salt, ITERATIONS, int(time.time())),
            )
    except sqlite3.IntegrityError:
        # Registered by somebody else between the look and the insert. The same answer as
        # finding it there, not a 500.
        raise HTTPException(status_code=409, detail="account already exists")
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
            # Invites, links and doctor proposals go too, in both directions: whoever set
            # the old account up must not keep a view of the new one, and a patient the
            # old account could read must not become readable by the new one.
            _delete_sharing_rows(connection, email)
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
    """A fresh token for a still-valid one, and the old one stops working.

    Automatic daily backup keeps its sign-in alive this way instead of storing the
    patient's password. Rotating -- killing the token that was presented -- means a token
    copied off the phone is worth nothing once the phone next refreshes, and two copies
    cannot both keep a session alive: whichever refreshes first wins and the other is
    signed out. The app stores the new token wherever it kept the old one (see
    API_CONTRACT.md), which is what makes rotation safe to do.

    The session's start carries across, so refreshing never extends a session past
    SESSION_LIFETIME_SECONDS from the original sign-in. An expired token, and one whose
    session has reached the cap, refresh nothing: the patient signs in again by hand.
    """
    token = _bearer_token(authorization)
    with closing(db()) as connection:
        # One immediate transaction, so two refreshes of the same token sent together
        # cannot both succeed: the second finds the old row already gone.
        connection.execute("BEGIN IMMEDIATE")
        try:
            row = _live_token_row(connection, token)
            if row is None:
                connection.rollback()
                raise HTTPException(status_code=401, detail="not signed in")
            connection.execute(
                "DELETE FROM tokens WHERE token_hash = ?", (_token_hash(token),)
            )
            fresh = _insert_token(connection, row["email"], row["session_started_at"])
            connection.commit()
        except HTTPException:
            raise
        except BaseException:
            connection.rollback()
            raise
    return {"token": fresh}


@app.post("/v1/logout")
def logout(authorization: str | None = Header(default=None)):
    """
    Revokes the token presented, and only that one. 204; 401 if it was not a live token.

    Signing out on the phone used to only forget the token there, leaving it working for
    whoever had copied it until it expired. Now the phone asks the server to kill it.
    Other tokens for the same account -- another phone, a caregiver sign-in -- are
    separate sessions and are untouched.
    """
    token = _bearer_token(authorization)
    with closing(db()) as connection, connection:
        if _live_token_row(connection, token) is None:
            raise HTTPException(status_code=401, detail="not signed in")
        connection.execute("DELETE FROM tokens WHERE token_hash = ?", (_token_hash(token),))
    log.info("signed out", extra={"event": "logout"})
    return Response(status_code=204)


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


# ----- caregiver and doctor links ---------------------------------------------------------
#
# A patient can let somebody they trust -- a son, a daughter, a spouse, their doctor -- read
# their backup from that person's own account. The patient makes an invite code for a role
# (CAREGIVER or DOCTOR) and reads it out; the other person types it in once; from then on
# they can fetch the patient's backup. That is all a caregiver can do. A doctor may also
# leave a plan proposal (see the doctor section below), which changes nothing until the
# patient accepts it on their own phone. There is no route by which either writes, deletes
# or changes anything of the patient's: POST /v1/backup still only ever writes the token's
# own account. The patient can revoke at any time and it takes effect on the very next
# request, because every read checks the link again rather than trusting a token issued
# while it stood.
#
# One link row per pair of people, with one role: somebody who is both family and the
# treating doctor is one or the other here, whichever code they redeemed most recently.

def _invite_code_hash(code: str) -> str:
    # Only the hash is stored, so a copy of the database does not hand out working codes.
    # Plain SHA-256 is enough here, unlike a password: the code is machine-made from about
    # 850 billion possibilities, not chosen by a person, so there is nothing to guess slowly.
    return sha256(code.encode("utf-8")).hexdigest()


def _delete_sharing_rows(connection, email: str) -> None:
    """Every invite, link and doctor proposal touching this account, in either direction.

    Used when an account is deleted (and when a Google sign-in replaces one): a link left
    behind would give the next person to register the same address the previous owner's
    caregiver, or hand a caregiver the new owner's backup, and a proposal left behind
    would be a plan suggestion from (or to) somebody who is no longer that account.
    """
    connection.execute("DELETE FROM caregiver_invites WHERE patient_email = ?", (email,))
    connection.execute(
        "DELETE FROM caregiver_links WHERE patient_email = ? OR caregiver_email = ?",
        (email, email),
    )
    connection.execute(
        "DELETE FROM doctor_proposals WHERE patient_email = ? OR doctor_email = ?",
        (email, email),
    )


class InviteRequest(BaseModel):
    # Optional body, optional field: no body at all, {}, and {"role": "DOCTOR"} are all
    # ordinary requests. Anything that is not one of the two roles is a 422.
    role: Role = "CAREGIVER"


@app.post("/v1/caregiver/invites")
def create_caregiver_invite(
    body: InviteRequest | None = None, authorization: str | None = Header(default=None)
):
    """
    A fresh invite code for the patient, for one role, replacing any unused one for it.

    One active invite per patient per role: making a second caregiver code cancels the
    first, so a code read out to the wrong person, or written down somewhere it should not
    be, can be killed by simply making another -- and the doctor code waiting alongside it
    is untouched. The code is returned this once and never again -- only its hash is kept
    -- so the phone must show it now or the patient makes a new one.
    """
    email = account_for(authorization)
    role = body.role if body else "CAREGIVER"
    created_at = now()
    expires_at = created_at + INVITE_LIFETIME_SECONDS
    for _ in range(5):
        code = "".join(secrets.choice(INVITE_CODE_ALPHABET) for _ in range(INVITE_CODE_LENGTH))
        try:
            with closing(db()) as connection, connection:
                connection.execute(
                    "INSERT INTO caregiver_invites"
                    " (patient_email, role, code_hash, created_at, expires_at, used_at)"
                    " VALUES (?, ?, ?, ?, ?, NULL)"
                    " ON CONFLICT(patient_email, role) DO UPDATE SET"
                    " code_hash = excluded.code_hash, created_at = excluded.created_at,"
                    " expires_at = excluded.expires_at, used_at = NULL",
                    (email, role, _invite_code_hash(code), created_at, expires_at),
                )
            break
        except sqlite3.IntegrityError:
            # The hash collided with another patient's live code. Vanishingly unlikely at
            # this alphabet and length, but a 500 for the patient would be worse than a retry.
            continue
    else:  # pragma: no cover - five collisions in a row does not happen
        raise HTTPException(status_code=500, detail="could not make an invite code")
    log.info("caregiver invite created", extra={"event": "caregiver_invite_created"})
    return {"code": code, "expiresAt": expires_at, "role": role}


@app.delete("/v1/caregiver/invites")
def cancel_caregiver_invite(
    role: Role = "CAREGIVER", authorization: str | None = Header(default=None)
):
    """
    Cancels the pending invite for one role, if there is one. 204 either way, like
    deleting a backup. The other role's invite is left standing.
    """
    email = account_for(authorization)
    with closing(db()) as connection, connection:
        cancelled = connection.execute(
            "DELETE FROM caregiver_invites"
            " WHERE patient_email = ? AND role = ? AND used_at IS NULL",
            (email, role),
        ).rowcount
    if cancelled:
        log.info("caregiver invite cancelled", extra={"event": "caregiver_invite_cancelled"})
    return Response(status_code=204)


class InviteCode(BaseModel):
    code: str = Field(min_length=1, max_length=64)


@app.post("/v1/caregiver/redeem")
def redeem_caregiver_invite(
    body: InviteCode, request: Request, authorization: str | None = Header(default=None)
):
    """
    Links the signed-in person to the patient whose code this is, in the code's role.

    Wrong, expired and already-used codes all answer the same 400: telling them apart would
    tell somebody guessing codes when they had found a real one that had merely expired.
    Guesses are limited like wrong passwords, under their own keys, per account and per
    client. Somebody already linked who redeems a code for the other role keeps the one
    link, with its original date, and its role becomes the new code's role: that is how a
    caregiver is made a doctor (or the other way round) without unlinking first.
    """
    caregiver = account_for(authorization)
    client = client_address(request)
    refuse_if_too_many_tries(caregiver, client, kind="redeem")

    # How a person copies a code off a note or a message: any case, with the spaces or
    # hyphens they may have put in to read it. None of that is part of the code.
    code = "".join(body.code.split()).replace("-", "").upper()
    current = now()
    with closing(db()) as connection:
        invite = connection.execute(
            "SELECT patient_email, role FROM caregiver_invites"
            " WHERE code_hash = ? AND used_at IS NULL AND expires_at > ?",
            (_invite_code_hash(code), current),
        ).fetchone()

    if invite is None:
        record_failure(caregiver, client, kind="redeem")
        log.warning("caregiver invite refused", extra={"event": "caregiver_redeem_failed"})
        raise HTTPException(status_code=400, detail="invite code is not valid")

    patient = invite["patient_email"]
    role = invite["role"]
    if patient == caregiver:
        # Their own code typed into their own account. Not counted as a wrong try and not
        # used up: they made the code, and it should still work for the person it was for.
        raise HTTPException(status_code=400, detail="you cannot link to your own account")

    with closing(db()) as connection, connection:
        # Claiming the code is the conditional update, not the look above: two caregivers
        # redeeming the same code at the same moment cannot both win, because only one
        # update finds used_at still empty.
        claimed = connection.execute(
            "UPDATE caregiver_invites SET used_at = ?"
            " WHERE code_hash = ? AND used_at IS NULL AND expires_at > ?",
            (current, _invite_code_hash(code), current),
        ).rowcount
        linked_at = None
        if claimed:
            link = connection.execute(
                "SELECT created_at, revoked_at FROM caregiver_links"
                " WHERE patient_email = ? AND caregiver_email = ?",
                (patient, caregiver),
            ).fetchone()
            if link is None:
                connection.execute(
                    "INSERT INTO caregiver_links"
                    " (patient_email, caregiver_email, role, created_at)"
                    " VALUES (?, ?, ?, ?)",
                    (patient, caregiver, role, current),
                )
                linked_at = current
            elif link["revoked_at"] is not None:
                # Linked before and revoked since: this code makes a new link, dated now,
                # in this code's role whatever the old link's was.
                connection.execute(
                    "UPDATE caregiver_links SET created_at = ?, revoked_at = NULL, role = ?"
                    " WHERE patient_email = ? AND caregiver_email = ?",
                    (current, role, patient, caregiver),
                )
                linked_at = current
            else:
                # Already linked. The code is still used up -- it was handed out to be
                # spent -- but the link keeps the date it first began, and the answer is
                # the same 200, so somebody who is not sure whether it worked can simply
                # try again. The role becomes this code's role (see the docstring).
                connection.execute(
                    "UPDATE caregiver_links SET role = ?"
                    " WHERE patient_email = ? AND caregiver_email = ?",
                    (role, patient, caregiver),
                )
                linked_at = link["created_at"]

    if linked_at is None:
        # Somebody else spent the code between the look and the claim. Recorded here, after
        # the transaction above has closed: recording opens its own connection, which would
        # have waited on the write lock that transaction was holding.
        record_failure(caregiver, client, kind="redeem")
        log.warning("caregiver invite refused", extra={"event": "caregiver_redeem_failed"})
        raise HTTPException(status_code=400, detail="invite code is not valid")

    clear_failures(caregiver, kind="redeem")
    log.info("caregiver linked", extra={"event": "caregiver_linked"})
    return {"patientEmail": patient, "linkedAt": linked_at, "role": role}


@app.get("/v1/caregiver/patients")
def caregiver_patients(authorization: str | None = Header(default=None)):
    """
    The patients this person may read, in which role, and when each last backed up
    (null: never). Caregivers and doctors are listed together; the role says which.
    """
    caregiver = account_for(authorization)
    with closing(db()) as connection:
        rows = connection.execute(
            "SELECT links.patient_email AS email, links.created_at AS linked_at,"
            " links.role AS role, backups.updated_at AS backup_updated_at"
            " FROM caregiver_links AS links"
            " LEFT JOIN backups ON backups.email = links.patient_email"
            " WHERE links.caregiver_email = ? AND links.revoked_at IS NULL"
            " ORDER BY links.created_at, links.patient_email",
            (caregiver,),
        ).fetchall()
    return {
        "patients": [
            {
                "email": row["email"],
                "linkedAt": row["linked_at"],
                "backupUpdatedAt": row["backup_updated_at"],
                "role": row["role"],
            }
            for row in rows
        ]
    }


@app.get("/v1/caregiver/patients/{patient_email}/backup")
def caregiver_patient_backup(
    patient_email: str, authorization: str | None = Header(default=None)
):
    """
    One linked patient's backup, exactly as stored -- the same answer GET /v1/backup gives
    the patient. Either role may read. Read-only: there is no matching write route.

    Not linked and no backup yet are the same 404 with the same words, so this cannot be
    used to find out which addresses have accounts or backups.
    """
    caregiver = account_for(authorization)
    patient = patient_email.strip().lower()
    with closing(db()) as connection:
        row = connection.execute(
            "SELECT backups.payload AS payload"
            " FROM caregiver_links AS links"
            " JOIN backups ON backups.email = links.patient_email"
            " WHERE links.patient_email = ? AND links.caregiver_email = ?"
            " AND links.revoked_at IS NULL",
            (patient, caregiver),
        ).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="no backup yet")
    return JSONResponse(content=json.loads(row["payload"]))


@app.get("/v1/caregiver/links")
def caregiver_links(authorization: str | None = Header(default=None)):
    """
    Who may read this patient's backup, in which role, and which invites are outstanding.

    A pending invite's code is never returned -- only its hash exists here -- just its
    role and when it stops working, so the phone can say "a doctor code is waiting, it
    expires on ...". At most one pending invite per role.
    """
    email = account_for(authorization)
    with closing(db()) as connection:
        links = connection.execute(
            "SELECT caregiver_email, created_at, role FROM caregiver_links"
            " WHERE patient_email = ? AND revoked_at IS NULL"
            " ORDER BY created_at, caregiver_email",
            (email,),
        ).fetchall()
        invites = connection.execute(
            "SELECT role, expires_at FROM caregiver_invites"
            " WHERE patient_email = ? AND used_at IS NULL AND expires_at > ?"
            " ORDER BY role",
            (email, now()),
        ).fetchall()
    return {
        "links": [
            {
                "email": row["caregiver_email"],
                "linkedAt": row["created_at"],
                "role": row["role"],
            }
            for row in links
        ],
        "pendingInvites": [
            {"role": row["role"], "expiresAt": row["expires_at"]} for row in invites
        ],
    }


@app.delete("/v1/caregiver/links/{caregiver_email}")
def revoke_caregiver_link(
    caregiver_email: str, authorization: str | None = Header(default=None)
):
    """
    The patient ends somebody's access, whichever role they hold. Immediate: the next read
    checks the link again, and a revoked doctor's pending proposals stop being listed or
    actionable at the same moment.

    204 whether or not that person was linked, like deleting a backup: "not linked" and
    "no longer linked" are the same outcome to the patient asking.
    """
    email = account_for(authorization)
    with closing(db()) as connection, connection:
        revoked = connection.execute(
            "UPDATE caregiver_links SET revoked_at = ?"
            " WHERE patient_email = ? AND caregiver_email = ? AND revoked_at IS NULL",
            (now(), email, caregiver_email.strip().lower()),
        ).rowcount
    if revoked:
        log.info("caregiver link revoked", extra={"event": "caregiver_link_revoked"})
    return Response(status_code=204)


# ----- doctor plan proposals --------------------------------------------------------------
#
# The one thing a doctor link adds over a caregiver link: the doctor may propose changes to
# the patient's plan -- add this exercise, drop that one, change the sets -- and the patient
# accepts or declines on their own phone, where the plan actually lives. A proposal is a
# message, not an edit: nothing here touches the backup, and accepting only records the
# decision so both phones can show it. The server checks the proposal's shape and size and
# then stores it as sent; what an exerciseId means is the app's business, as with the backup.
#
# Every endpoint checks the link again, like the backup read. No active DOCTOR link -- never
# linked, linked only as a caregiver, or revoked -- is the same 404 as a patient who does
# not exist, so these routes cannot be used to probe who has an account or who treats whom.
# A revoked doctor's still-pending proposals vanish from the patient's list and can no
# longer be accepted or declined; the rows stay, so re-linking the same doctor makes them
# visible again, and the doctor can still see what they proposed once re-linked.

class ProposalExercise(BaseModel):
    # Extra fields are allowed and kept (the payload is stored as sent): a newer app may
    # add a field this server does not know, and dropping it would silently change what
    # the patient is asked to accept. What is checked is checked strictly.
    model_config = ConfigDict(extra="allow")

    exerciseId: str = Field(min_length=1, max_length=80)
    action: Literal["add", "remove", "change"]
    sets: int | None = Field(default=None, ge=1, le=10, strict=True)
    reps: int | None = Field(default=None, ge=1, le=100, strict=True)
    timesPerDay: int | None = Field(default=None, ge=1, le=6, strict=True)
    side: str | None = Field(default=None, max_length=32)


class Proposal(BaseModel):
    model_config = ConfigDict(extra="allow")

    note: str | None = Field(default=None, max_length=1000)
    exercises: list[ProposalExercise] = Field(max_length=MAX_PROPOSAL_EXERCISES)


class ProposalRequest(BaseModel):
    proposal: Proposal


def _require_doctor_link(doctor: str, patient: str) -> None:
    """404 unless doctor holds an active DOCTOR link to patient. See the section note."""
    with closing(db()) as connection:
        row = connection.execute(
            "SELECT 1 FROM caregiver_links"
            " WHERE patient_email = ? AND caregiver_email = ?"
            " AND role = 'DOCTOR' AND revoked_at IS NULL",
            (patient, doctor),
        ).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="no such patient")


@app.post("/v1/doctor/patients/{patient_email}/proposals")
async def create_proposal(
    patient_email: str, request: Request, authorization: str | None = Header(default=None)
):
    """
    Leaves a plan proposal for a patient this doctor is linked to.

    413 over 32 KB, 422 for a proposal of the wrong shape (too many exercises, an action
    that is not add/remove/change, sets/reps/timesPerDay out of range, an over-long note
    or exerciseId), 404 without an active doctor link -- a caregiver link included -- and
    429 past this doctor's quota for this patient (see MAX_PENDING_PROPOSALS_PER_PAIR).
    """
    doctor = account_for(authorization)
    patient = patient_email.strip().lower()
    _require_doctor_link(doctor, patient)

    raw = await request.body()
    if len(raw) > MAX_PROPOSAL_BYTES:
        raise HTTPException(status_code=413, detail="proposal too large")
    try:
        body = json.loads(raw)
        ProposalRequest.model_validate(body)
    except (json.JSONDecodeError, ValidationError):
        raise HTTPException(status_code=422, detail="invalid proposal")

    proposal_id = str(uuid.uuid4())
    created_at = now()
    with closing(db()) as connection:
        # Counted and inserted in one immediate transaction, so proposals sent in parallel
        # cannot all pass the count before any of them lands.
        connection.execute("BEGIN IMMEDIATE")
        try:
            counts = connection.execute(
                "SELECT COUNT(*) AS total,"
                " SUM(status = 'pending') AS pending FROM doctor_proposals"
                " WHERE patient_email = ? AND doctor_email = ?",
                (patient, doctor),
            ).fetchone()
            if (
                (counts["pending"] or 0) >= MAX_PENDING_PROPOSALS_PER_PAIR
                or counts["total"] >= MAX_PROPOSALS_PER_PAIR
            ):
                connection.rollback()
                log.warning(
                    "refused, too many proposals",
                    extra={"event": "doctor_proposal_quota"},
                )
                raise HTTPException(status_code=429, detail="too many proposals")
            connection.execute(
                "INSERT INTO doctor_proposals"
                " (id, patient_email, doctor_email, payload, status, created_at, decided_at)"
                " VALUES (?, ?, ?, ?, 'pending', ?, NULL)",
                (proposal_id, patient, doctor, json.dumps(body["proposal"]), created_at),
            )
            connection.commit()
        except HTTPException:
            raise
        except BaseException:
            connection.rollback()
            raise
    log.info("doctor proposal created", extra={"event": "doctor_proposal_created"})
    return {"id": proposal_id, "createdAt": created_at}


@app.get("/v1/doctor/patients/{patient_email}/proposals")
def doctor_proposals_for_patient(
    patient_email: str, authorization: str | None = Header(default=None)
):
    """
    This doctor's own proposals for one patient, newest last, with how each was decided
    (status pending/accepted/declined, decidedAt null while pending). Another doctor's
    proposals for the same patient are not shown: they are between that doctor and the
    patient. 404 without an active doctor link, revoked included.
    """
    doctor = account_for(authorization)
    patient = patient_email.strip().lower()
    _require_doctor_link(doctor, patient)
    with closing(db()) as connection:
        rows = connection.execute(
            "SELECT id, payload, status, created_at, decided_at FROM doctor_proposals"
            " WHERE patient_email = ? AND doctor_email = ?"
            " ORDER BY created_at, rowid",
            (patient, doctor),
        ).fetchall()
    return {
        "proposals": [
            {
                "id": row["id"],
                "doctorEmail": doctor,
                "createdAt": row["created_at"],
                "proposal": json.loads(row["payload"]),
                "status": row["status"],
                "decidedAt": row["decided_at"],
            }
            for row in rows
        ]
    }


@app.get("/v1/doctor/proposals")
def pending_proposals_for_patient(authorization: str | None = Header(default=None)):
    """
    The pending proposals addressed to this patient, oldest first -- only from doctors
    whose link is still active. A revoked doctor's proposals are not listed and cannot be
    acted on, so revoking is also how a patient makes a proposal go away.
    """
    patient = account_for(authorization)
    with closing(db()) as connection:
        rows = connection.execute(
            "SELECT proposals.id AS id, proposals.doctor_email AS doctor_email,"
            " proposals.payload AS payload, proposals.created_at AS created_at"
            " FROM doctor_proposals AS proposals"
            " JOIN caregiver_links AS links"
            " ON links.patient_email = proposals.patient_email"
            " AND links.caregiver_email = proposals.doctor_email"
            " AND links.role = 'DOCTOR' AND links.revoked_at IS NULL"
            " WHERE proposals.patient_email = ? AND proposals.status = 'pending'"
            " ORDER BY proposals.created_at, proposals.rowid",
            (patient,),
        ).fetchall()
    return {
        "proposals": [
            {
                "id": row["id"],
                "doctorEmail": row["doctor_email"],
                "createdAt": row["created_at"],
                "proposal": json.loads(row["payload"]),
            }
            for row in rows
        ]
    }


def _decide_proposal(proposal_id: str, patient: str, status: str):
    """
    The patient accepts or declines one pending proposal.

    404 when there is no such proposal for this patient, or its doctor's link is no longer
    active -- the two look the same, as everywhere else here. 409 when it was already
    decided (and the doctor is still linked): a second tap, or a stale screen, should be
    told the decision already stands rather than that the proposal never existed.
    Accepting records the decision only; applying it to the plan is the phone's job.
    """
    with closing(db()) as connection, connection:
        row = connection.execute(
            "SELECT proposals.status AS status"
            " FROM doctor_proposals AS proposals"
            " JOIN caregiver_links AS links"
            " ON links.patient_email = proposals.patient_email"
            " AND links.caregiver_email = proposals.doctor_email"
            " AND links.role = 'DOCTOR' AND links.revoked_at IS NULL"
            " WHERE proposals.id = ? AND proposals.patient_email = ?",
            (proposal_id, patient),
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="no such proposal")
        if row["status"] != "pending":
            raise HTTPException(status_code=409, detail="proposal already decided")
        # The conditional update is the decision, not the look above: an accept and a
        # decline racing each other cannot both land.
        decided = connection.execute(
            "UPDATE doctor_proposals SET status = ?, decided_at = ?"
            " WHERE id = ? AND patient_email = ? AND status = 'pending'",
            (status, now(), proposal_id, patient),
        ).rowcount
    if not decided:  # pragma: no cover - the race above, lost between look and update
        raise HTTPException(status_code=409, detail="proposal already decided")
    log.info(f"doctor proposal {status}", extra={"event": f"doctor_proposal_{status}"})
    return {"id": proposal_id, "status": status}


@app.post("/v1/doctor/proposals/{proposal_id}/accept")
def accept_proposal(proposal_id: str, authorization: str | None = Header(default=None)):
    return _decide_proposal(proposal_id, account_for(authorization), "accepted")


@app.post("/v1/doctor/proposals/{proposal_id}/decline")
def decline_proposal(proposal_id: str, authorization: str | None = Header(default=None)):
    return _decide_proposal(proposal_id, account_for(authorization), "declined")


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
    This is not a flag or a grace period: the rows go. Invites, links and doctor proposals
    go too, in both directions, so the next person to register this address inherits
    neither somebody who can read them nor patients they can read or propose to.

    The tokens go last, so a crash halfway through cannot leave a usable token pointing at an
    account whose data is gone. All of it in one transaction, so a crash leaves the account
    whole instead of in pieces.
    """
    email = account_for(authorization)
    with closing(db()) as connection:
        with connection:
            connection.execute("DELETE FROM backups WHERE email = ?", (email,))
            _delete_sharing_rows(connection, email)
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
