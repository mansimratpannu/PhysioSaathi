"""
Tests for backup.py and for what the server writes to its log.

A backup is only worth anything if it can be restored, so the tests restore every backup they
make and look inside.
"""

import gzip
import importlib
import json
import logging
import os
import shutil
import sqlite3
import sys
import tempfile
from contextlib import closing

import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import backup  # noqa: E402


@pytest.fixture()
def server(tmp_path):
    os.environ["PHYSIO_DB"] = str(tmp_path / "physio.db")
    import main
    importlib.reload(main)
    yield main, TestClient(main.app)


def put_one_backup(client, email="mansi@example.com"):
    token = client.post(
        "/v1/register", json={"email": email, "password": "chardikala7"}
    ).json()["token"]
    client.post(
        "/v1/backup",
        json={"formatVersion": 1, "sessions": [{"id": 1, "reps": 12}]},
        headers={"Authorization": f"Bearer {token}"},
    )


def restore_plain(path: str, into: str) -> str:
    restored = os.path.join(into, "restored.db")
    with gzip.open(path, "rb") as packed, open(restored, "wb") as raw:
        shutil.copyfileobj(packed, raw)
    return restored


def emails_in(db_path: str) -> list[str]:
    with closing(sqlite3.connect(db_path)) as connection:
        return [row[0] for row in connection.execute("SELECT email FROM backups")]


def test_a_backup_restores_to_the_same_data(server, tmp_path):
    main, client = server
    put_one_backup(client)
    path = backup.make_backup(main.DB_PATH, str(tmp_path / "backups"))
    restored = restore_plain(path, str(tmp_path))
    assert emails_in(restored) == ["mansi@example.com"]
    with closing(sqlite3.connect(restored)) as connection:
        assert connection.execute("PRAGMA integrity_check").fetchone()[0] == "ok"


def test_a_backup_file_is_readable_only_by_its_owner(server, tmp_path):
    main, client = server
    put_one_backup(client)
    path = backup.make_backup(main.DB_PATH, str(tmp_path / "backups"))
    assert os.stat(path).st_mode & 0o077 == 0


def test_old_backups_are_pruned_and_the_newest_kept(tmp_path):
    folder = tmp_path / "backups"
    folder.mkdir()
    names = [f"physio-2026120{day}T020000Z.db.gz" for day in range(1, 6)]
    for name in names:
        (folder / name).write_bytes(b"x")
    (folder / "notes.txt").write_text("not a backup, never touched")
    removed = backup.prune(str(folder), keep=2)
    assert sorted(os.path.basename(p) for p in removed) == names[:3]
    assert sorted(os.listdir(folder)) == sorted(names[3:] + ["notes.txt"])


def test_a_missing_database_is_a_failure_not_an_empty_backup(tmp_path):
    with pytest.raises(FileNotFoundError):
        backup.make_backup(str(tmp_path / "nope.db"), str(tmp_path / "backups"))
    assert backup.backups_in(str(tmp_path / "backups")) == []


def test_check_says_stale_when_there_is_no_backup(tmp_path, monkeypatch):
    monkeypatch.setenv("BACKUP_DIR", str(tmp_path / "empty"))
    assert backup.main(["--check"]) == 1


def test_an_encrypted_backup_needs_the_private_key_and_restores_with_it(server, tmp_path):
    main, client = server
    put_one_backup(client)
    key = tmp_path / "key.txt"
    recipient = backup.new_key(str(key))
    assert recipient.startswith("age1")
    assert os.stat(key).st_mode & 0o077 == 0

    path = backup.make_backup(main.DB_PATH, str(tmp_path / "backups"), recipient)
    assert path.endswith(".db.gz.age")
    with open(path, "rb") as handle:
        # Not gzip, not SQLite: nothing readable without the key.
        content = handle.read()
    assert not content.startswith(b"\x1f\x8b")
    assert b"mansi@example.com" not in content

    with pytest.raises(ValueError):
        backup.restore(path, str(tmp_path / "no-key.db"))
    other_key = tmp_path / "other.txt"
    backup.new_key(str(other_key))
    with pytest.raises(Exception):
        backup.restore(path, str(tmp_path / "wrong-key.db"), str(other_key))

    backup.restore(path, str(tmp_path / "restored.db"), str(key))
    assert emails_in(str(tmp_path / "restored.db")) == ["mansi@example.com"]


def test_new_key_never_overwrites_an_existing_key(tmp_path):
    key = tmp_path / "key.txt"
    backup.new_key(str(key))
    with pytest.raises(FileExistsError):
        backup.new_key(str(key))


def test_restore_refuses_to_overwrite_a_database(server, tmp_path):
    main, client = server
    put_one_backup(client)
    path = backup.make_backup(main.DB_PATH, str(tmp_path / "backups"))
    with pytest.raises(FileExistsError):
        backup.restore(path, main.DB_PATH)


def test_the_log_holds_no_email_token_or_backup_content(server, caplog):
    # The log goes to whatever the host collects stdout with, which is not where somebody's
    # medical history or a working key to it belongs.
    main, client = server
    caplog.set_level(logging.INFO)
    email = "logcheck.patient@example.com"
    token = client.post(
        "/v1/register", json={"email": email, "password": "chardikala7"}
    ).json()["token"]
    client.post(
        "/v1/backup",
        json={"formatVersion": 1, "notes": "left knee, week 3"},
        headers={"Authorization": f"Bearer {token}"},
    )
    client.post("/v1/signin", json={"email": email, "password": "wrongpassword"})
    client.get("/v1/no-such-page?email=" + email)

    formatter = main.logs.JsonFormatter()
    # Only the server's own loggers: httpx here is the test's client, not the server.
    written = "\n".join(
        formatter.format(record)
        for record in caplog.records
        if record.name.startswith(("physio", "uvicorn"))
    )
    assert '"route": "/v1/backup"' in written
    assert '"route": "other"' in written
    for secret in (email, "logcheck", token, "left knee", "chardikala7", "wrongpassword"):
        assert secret not in written


def test_a_crash_is_logged_by_type_and_place_without_its_message(server, caplog):
    main, client = server

    @main.app.get("/v1/test-crash")
    def crash():
        raise ValueError("secret.patient@example.com did something")

    caplog.set_level(logging.INFO)
    response = client.get("/v1/test-crash")
    assert response.status_code == 500
    assert response.json()["request_id"] == response.headers["X-Request-ID"]

    formatter = main.logs.JsonFormatter()
    lines = [json.loads(formatter.format(record)) for record in caplog.records]
    crash_line = next(line for line in lines if line["message"] == "unhandled error")
    assert crash_line["error_type"] == "ValueError"
    assert any("in crash" in frame for frame in crash_line["where"])
    assert "secret.patient" not in json.dumps(lines)
