"""
Copies the server's SQLite database to a dated, compressed (and, if set up, encrypted) file.

    python backup.py           make one backup now and delete the oldest beyond BACKUP_KEEP
    python backup.py --loop    do that now and then every BACKUP_INTERVAL_HOURS, for ever
                               (this is what the "backup" service in docker-compose.yml runs)
    python backup.py --check   exit 1 if the newest backup is older than two intervals
                               (the backup service's healthcheck)

On your own computer (pip install -r requirements.txt first):

    python backup.py --new-key physio-backup-key.txt
                               make a key pair: the private key goes in that file, which never
                               leaves your computer; the public key is printed, for
                               BACKUP_AGE_RECIPIENT on the server
    python backup.py --restore physio-20261220T020000Z.db.gz.age --key physio-backup-key.txt --to physio.db
                               turn a backup back into a database file, and check it

Settings, all from the environment (see .env.example):

    PHYSIO_DB              the live database                          default physio.db
    BACKUP_DIR             where backups go                           default backups
    BACKUP_KEEP            how many backups to keep                   default 14
    BACKUP_INTERVAL_HOURS  hours between backups with --loop          default 24
    BACKUP_AGE_RECIPIENT   an age public key ("age1...") to encrypt every backup to.
                           The matching private key stays on your own computer, never on
                           the server, so a copy of the backups is useless to whoever takes
                           it -- including somebody who gets into the server itself. The files
                           are standard age files (https://age-encryption.org), so the `age`
                           command-line tool can decrypt them too.

The copy uses SQLite's own backup API, which gives a consistent snapshot while the server
keeps running. A plain file copy of a database that is being written to can be half of one
write and half of the next.

Restoring is described in README.md, under "Restoring a backup".
"""

import argparse
import gzip
import logging
import os
import shutil
import sqlite3
import sys
import tempfile
import time
from contextlib import closing

import pyrage

import logs

log = logging.getLogger("physio.backup")

PREFIX = "physio-"


def settings() -> dict:
    return {
        "db": os.environ.get("PHYSIO_DB", "physio.db"),
        "dir": os.environ.get("BACKUP_DIR", "backups"),
        "keep": max(1, int(os.environ.get("BACKUP_KEEP", "14"))),
        "interval_hours": float(os.environ.get("BACKUP_INTERVAL_HOURS", "24")),
        "recipient": os.environ.get("BACKUP_AGE_RECIPIENT", "").strip(),
    }


def backups_in(directory: str) -> list[str]:
    """Finished backups, oldest first. The names sort by time because the time is in them."""
    if not os.path.isdir(directory):
        return []
    return sorted(
        os.path.join(directory, name)
        for name in os.listdir(directory)
        if name.startswith(PREFIX) and (name.endswith(".db.gz") or name.endswith(".db.gz.age"))
    )


def make_backup(db_path: str, directory: str, recipient: str = "") -> str:
    """Writes one backup and returns its path. Raises if anything is wrong with it."""
    if not os.path.exists(db_path):
        raise FileNotFoundError("the database file does not exist yet")
    os.makedirs(directory, exist_ok=True)
    if not os.access(directory, os.W_OK):
        raise PermissionError(
            f"cannot write to {directory}. On the host, run: sudo chown 10001:10001 backups"
        )

    stamp = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime())
    final = os.path.join(directory, f"{PREFIX}{stamp}.db.gz" + (".age" if recipient else ""))

    # Work in a temporary folder inside the backup folder, so the last step is a rename on the
    # same disk: a backup either exists whole or not at all, never half-written.
    with tempfile.TemporaryDirectory(dir=directory, prefix=".work-") as work:
        snapshot = os.path.join(work, "physio.db")
        with closing(sqlite3.connect(db_path, timeout=30)) as source, closing(
            sqlite3.connect(snapshot)
        ) as target:
            source.backup(target)
            # A backup nobody has opened is a hope, not a backup.
            result = target.execute("PRAGMA integrity_check").fetchone()[0]
            if result != "ok":
                raise RuntimeError("the copied database failed its integrity check")
            # The live database is in WAL mode; a single self-contained file restores more
            # simply, so the copy is switched back.
            target.execute("PRAGMA journal_mode=DELETE")

        compressed = snapshot + ".gz"
        with open(snapshot, "rb") as raw, gzip.open(compressed, "wb", compresslevel=6) as packed:
            shutil.copyfileobj(raw, packed)

        if recipient:
            encrypted = compressed + ".age"
            pyrage.encrypt_file(compressed, encrypted, [pyrage.x25519.Recipient.from_str(recipient)])
            ready = encrypted
        else:
            ready = compressed

        os.chmod(ready, 0o600)
        os.replace(ready, final)
    return final


def prune(directory: str, keep: int) -> list[str]:
    """Deletes the oldest backups so that `keep` are left. Returns what it deleted."""
    existing = backups_in(directory)
    doomed = existing[:-keep] if len(existing) > keep else []
    for path in doomed:
        os.remove(path)
    return doomed


def run_once(config: dict) -> bool:
    try:
        path = make_backup(config["db"], config["dir"], config["recipient"])
    except Exception:
        log.error("backup failed", exc_info=True, extra={"event": "backup_failed"})
        return False
    removed = prune(config["dir"], config["keep"])
    if not config["recipient"]:
        log.warning(
            "backup is not encrypted; set BACKUP_AGE_RECIPIENT before copying backups anywhere",
            extra={"event": "backup_unencrypted"},
        )
    log.info(
        "backup written",
        extra={
            "event": "backup_written",
            "backup_file": os.path.basename(path),
            "bytes": os.path.getsize(path),
            "encrypted": bool(config["recipient"]),
            "kept": len(backups_in(config["dir"])),
            "removed": len(removed),
        },
    )
    return True


def new_key(path: str) -> str:
    """Writes a new private key to `path` (refusing to overwrite one) and returns the public key."""
    identity = pyrage.x25519.Identity.generate()
    public = str(identity.to_public())
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
        handle.write(f"# public key: {public}\n{identity}\n")
    return public


def restore(backup_path: str, out_path: str, key_path: str | None = None) -> None:
    """Turns a backup file back into a database at `out_path`, and checks it opens cleanly."""
    if os.path.exists(out_path):
        raise FileExistsError(f"{out_path} already exists; move it away first")
    with tempfile.TemporaryDirectory() as work:
        compressed = backup_path
        if backup_path.endswith(".age"):
            if not key_path:
                raise ValueError("this backup is encrypted; give the private key with --key")
            with open(key_path, encoding="utf-8") as handle:
                lines = [line.strip() for line in handle if line.strip().startswith("AGE-SECRET-KEY-")]
            if not lines:
                raise ValueError(f"no private key found in {key_path}")
            identity = pyrage.x25519.Identity.from_str(lines[0])
            compressed = os.path.join(work, "backup.db.gz")
            pyrage.decrypt_file(backup_path, compressed, [identity])
        restored = os.path.join(work, "physio.db")
        with gzip.open(compressed, "rb") as packed, open(restored, "wb") as raw:
            shutil.copyfileobj(packed, raw)
        with closing(sqlite3.connect(restored)) as connection:
            if connection.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
                raise RuntimeError("the restored database failed its integrity check")
            accounts = connection.execute("SELECT COUNT(*) FROM accounts").fetchone()[0]
            backups = connection.execute("SELECT COUNT(*) FROM backups").fetchone()[0]
        shutil.move(restored, out_path)
    print(f"restored {out_path}: {accounts} accounts, {backups} backups, integrity ok")


def is_fresh(config: dict) -> bool:
    existing = backups_in(config["dir"])
    if not existing:
        return False
    age_seconds = time.time() - os.path.getmtime(existing[-1])
    return age_seconds <= 2 * config["interval_hours"] * 3600


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Back up the Physio Saathi database.")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--loop", action="store_true", help="back up now and then on a schedule")
    mode.add_argument("--check", action="store_true", help="exit 1 if the newest backup is stale")
    mode.add_argument("--new-key", metavar="KEYFILE", help="make a key pair for encrypted backups")
    mode.add_argument("--restore", metavar="BACKUP", help="turn a backup back into a database")
    parser.add_argument("--key", metavar="KEYFILE", help="private key, for --restore")
    parser.add_argument("--to", metavar="DBFILE", default="physio.db", help="where --restore writes")
    args = parser.parse_args(argv)

    os.umask(0o077)

    if args.new_key:
        public = new_key(args.new_key)
        print(f"Private key written to {args.new_key}. Keep it on your computer and somewhere safe;")
        print("without it no encrypted backup can ever be opened. Never copy it to the server.")
        print(f"Put this line in the server's .env:\n\nBACKUP_AGE_RECIPIENT={public}")
        return 0

    if args.restore:
        restore(args.restore, args.to, args.key)
        return 0

    logs.configure()
    config = settings()

    if args.check:
        return 0 if is_fresh(config) else 1

    if not args.loop:
        return 0 if run_once(config) else 1

    log.info("backup schedule started", extra={"event": "backup_schedule_started"})
    while True:
        succeeded = run_once(config)
        # After a failure, try again in five minutes rather than leaving a day without one.
        wait = config["interval_hours"] * 3600 if succeeded else min(300, config["interval_hours"] * 3600)
        time.sleep(wait)


if __name__ == "__main__":
    sys.exit(main())
