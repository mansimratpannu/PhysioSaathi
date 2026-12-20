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

# A snapshot of one person's plan and history. Generous, because a patient with three years of
# daily sessions should never be told their history is too big to keep.
MAX_BACKUP_BYTES = 8 * 1024 * 1024

DB_PATH = os.environ.get("PHYSIO_DB", "physio.db")

app = FastAPI(title="Physio Saathi backup", docs_url=None, redoc_url=None)


def db():
    connection = sqlite3.connect(DB_PATH)
    connection.row_factory = sqlite3.Row
    return connection


def setup():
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


def check_password(password: str, row) -> bool:
    candidate = hash_password(password, row["password_salt"], row["iterations"])
    # Constant time: a comparison that stops at the first wrong byte tells an attacker,
    # through its own timing, how much of their guess was right.
    return compare_digest(candidate, row["password_hash"])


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
    return {"token": issue_token(email)}


@app.post("/v1/signin")
def signin(credentials: Credentials):
    email = credentials.email.strip().lower()
    with closing(db()) as connection:
        row = connection.execute("SELECT * FROM accounts WHERE email = ?", (email,)).fetchone()
    if row is None or not check_password(credentials.password, row):
        raise HTTPException(status_code=401, detail="email or password is wrong")
    return {"token": issue_token(email)}


class GoogleToken(BaseModel):
    id_token: str = Field(min_length=16, max_length=8192)


@app.post("/v1/signin/google")
def signin_google(body: GoogleToken):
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

    with closing(db()) as connection, connection:
        row = connection.execute(
            "SELECT email, google_subject FROM accounts WHERE email = ?", (email,)
        ).fetchone()
        if row is None:
            # No password column to fill: a Google account has none here either. The columns
            # are NOT NULL, so they get random bytes that no password can ever hash to.
            connection.execute(
                "INSERT INTO accounts (email, password_hash, password_salt, iterations,"
                " created_at, google_subject) VALUES (?, ?, ?, ?, ?, ?)",
                (
                    email,
                    os.urandom(32),
                    os.urandom(SALT_BYTES),
                    ITERATIONS,
                    int(time.time()),
                    subject,
                ),
            )
        elif row["google_subject"] is None:
            # An account registered here with the same address, now signing in with Google.
            connection.execute(
                "UPDATE accounts SET google_subject = ? WHERE email = ?", (subject, email)
            )
        elif row["google_subject"] != subject:
            # Same address, different Google account. Google does reuse addresses after a
            # deletion, and handing the backup to the new owner would be the wrong answer.
            raise HTTPException(status_code=401, detail="could not sign in with google")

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
    return Response(status_code=204)


@app.get("/v1/health")
def health():
    """So a deploy can be checked without an account."""
    return {"ok": True, "service": "physio-saathi-backup"}
