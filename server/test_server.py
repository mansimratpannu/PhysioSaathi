"""
Tests for the backup server.

Run with:  pytest   (or:  python -m pytest server/test_server.py)

The point of each test is written out rather than left to the name: this is the only part of
Physio Saathi that holds somebody's medical history away from their own phone, so what it
refuses matters as much as what it accepts.
"""

import importlib
import os
import sys
import tempfile

import pytest
from fastapi.testclient import TestClient


@pytest.fixture()
def client():
    # A fresh database per test, so one test's account cannot pass another test.
    handle, path = tempfile.mkstemp(suffix=".db")
    os.close(handle)
    os.environ["PHYSIO_DB"] = path
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import main
    importlib.reload(main)
    yield TestClient(main.app)
    os.unlink(path)


GOOD = {"email": "mansi@example.com", "password": "chardikala7"}


def token_for(client, credentials=GOOD):
    return client.post("/v1/register", json=credentials).json()["token"]


def auth(token):
    return {"Authorization": f"Bearer {token}"}


def test_health_needs_no_account(client):
    # So a deploy can be checked before anybody has signed up.
    assert client.get("/v1/health").json()["ok"] is True


def test_register_then_sign_in(client):
    assert "token" in client.post("/v1/register", json=GOOD).json()
    assert "token" in client.post("/v1/signin", json=GOOD).json()


def test_a_wrong_password_is_refused(client):
    token_for(client)
    wrong = {"email": GOOD["email"], "password": "chardikala8"}
    assert client.post("/v1/signin", json=wrong).status_code == 401


def test_an_unknown_account_and_a_wrong_password_look_the_same(client):
    # Otherwise the server tells whoever is asking which addresses are registered.
    token_for(client)
    unknown = client.post("/v1/signin", json={"email": "nobody@example.com", "password": "chardikala7"})
    wrong = client.post("/v1/signin", json={"email": GOOD["email"], "password": "wrongpassword"})
    assert unknown.status_code == wrong.status_code == 401


def test_the_password_is_never_stored(client):
    import main
    token_for(client)
    with main.closing(main.db()) as connection:
        row = connection.execute("SELECT * FROM accounts").fetchone()
    stored = bytes(row["password_hash"])
    assert GOOD["password"].encode() not in stored
    assert stored != GOOD["password"].encode()
    assert len(bytes(row["password_salt"])) == main.SALT_BYTES


def test_two_accounts_with_the_same_password_get_different_hashes(client):
    import main
    token_for(client)
    token_for(client, {"email": "other@example.com", "password": GOOD["password"]})
    with main.closing(main.db()) as connection:
        rows = connection.execute("SELECT password_hash, password_salt FROM accounts").fetchall()
    assert len(rows) == 2
    assert rows[0]["password_salt"] != rows[1]["password_salt"]
    assert rows[0]["password_hash"] != rows[1]["password_hash"]


def test_a_backup_goes_up_and_comes_back(client):
    token = token_for(client)
    payload = {"formatVersion": 1, "sessions": [{"id": 1, "reps": 12}], "walks": []}
    put = client.post("/v1/backup", json=payload, headers=auth(token))
    assert put.status_code == 200
    got = client.get("/v1/backup", headers=auth(token)).json()
    assert got["sessions"] == [{"id": 1, "reps": 12}]


def test_the_server_stamps_the_time_not_the_phone(client):
    # A phone with a wrong clock would otherwise claim its backup is the newer one and win
    # every comparison against a backup actually made later.
    token = token_for(client)
    lying = {"formatVersion": 1, "updatedAt": 99_999_999_999_999, "sessions": []}
    stamped = client.post("/v1/backup", json=lying, headers=auth(token)).json()["updatedAt"]
    assert stamped != 99_999_999_999_999
    assert client.get("/v1/backup", headers=auth(token)).json()["updatedAt"] == stamped


def test_meta_says_there_is_nothing_before_the_first_backup(client):
    token = token_for(client)
    assert client.get("/v1/backup/meta", headers=auth(token)).json()["updatedAt"] is None
    client.post("/v1/backup", json={"formatVersion": 1}, headers=auth(token))
    assert client.get("/v1/backup/meta", headers=auth(token)).json()["updatedAt"] is not None


def test_a_second_backup_replaces_the_first(client):
    token = token_for(client)
    client.post("/v1/backup", json={"formatVersion": 1, "sessions": [1, 2, 3]}, headers=auth(token))
    client.post("/v1/backup", json={"formatVersion": 1, "sessions": [9]}, headers=auth(token))
    assert client.get("/v1/backup", headers=auth(token)).json()["sessions"] == [9]


def test_nobody_reaches_a_backup_without_a_token(client):
    token = token_for(client)
    client.post("/v1/backup", json={"formatVersion": 1}, headers=auth(token))
    assert client.get("/v1/backup").status_code == 401
    assert client.get("/v1/backup", headers=auth("made-up-token")).status_code == 401
    assert client.get("/v1/backup", headers={"Authorization": token}).status_code == 401


def test_one_account_cannot_read_another_persons_backup(client):
    # The thing that would end the project if it were wrong.
    mine = token_for(client)
    client.post("/v1/backup", json={"formatVersion": 1, "sessions": ["mine"]}, headers=auth(mine))
    theirs = token_for(client, {"email": "someone@example.com", "password": "different99"})
    assert client.get("/v1/backup", headers=auth(theirs)).status_code == 404
    client.post("/v1/backup", json={"formatVersion": 1, "sessions": ["theirs"]}, headers=auth(theirs))
    assert client.get("/v1/backup", headers=auth(mine)).json()["sessions"] == ["mine"]


def test_an_expired_token_stops_working(client):
    import main
    token = token_for(client)
    with main.closing(main.db()) as connection, connection:
        connection.execute("UPDATE tokens SET expires_at = 1")
    assert client.get("/v1/backup/meta", headers=auth(token)).status_code == 401


def test_a_short_password_is_refused_by_the_server_too(client):
    # The phone checks this, but the phone is not the only thing that can call the server.
    assert client.post("/v1/register", json={"email": "a@b.com", "password": "short"}).status_code == 422


def test_rubbish_instead_of_a_backup_is_refused(client):
    token = token_for(client)
    assert client.post(
        "/v1/backup", content=b"not json at all",
        headers={**auth(token), "Content-Type": "application/json"},
    ).status_code == 400
    assert client.post("/v1/backup", json=[1, 2, 3], headers=auth(token)).status_code == 400


def test_an_enormous_backup_is_refused(client):
    import main
    token = token_for(client)
    huge = b'{"formatVersion":1,"pad":"' + b"x" * (main.MAX_BACKUP_BYTES + 10) + b'"}'
    response = client.post(
        "/v1/backup", content=huge,
        headers={**auth(token), "Content-Type": "application/json"},
    )
    assert response.status_code == 413


def test_the_email_is_not_case_sensitive(client):
    token_for(client, {"email": "Mansi@Example.COM", "password": "chardikala7"})
    assert client.post("/v1/signin", json=GOOD).status_code == 200


# ----- deleting ---------------------------------------------------------------------------


def test_a_backup_can_be_deleted_and_the_account_still_works(client):
    token = token_for(client, {"email": "deleter@example.com", "password": "chardikala7"})
    client.post("/v1/backup", json={"plan": []}, headers=auth(token))
    assert client.get("/v1/backup", headers=auth(token)).status_code == 200

    assert client.delete("/v1/backup", headers=auth(token)).status_code == 204
    assert client.get("/v1/backup", headers=auth(token)).status_code == 404

    # The account survives, and can back up again.
    assert client.post("/v1/backup", json={"plan": []}, headers=auth(token)).status_code == 200


def test_deleting_a_backup_that_is_not_there_is_not_an_error(client):
    # "Nothing to delete" and "deleted" are the same outcome to the person asking, and telling
    # them apart would let a token probe for whether somebody has a backup.
    token = token_for(client, {"email": "empty@example.com", "password": "chardikala7"})
    assert client.delete("/v1/backup", headers=auth(token)).status_code == 204


def test_deleting_an_account_removes_the_account_and_its_backup(client):
    token = token_for(client, {"email": "gone@example.com", "password": "a-good-password"})
    client.post("/v1/backup", json={"plan": []}, headers=auth(token))

    assert client.delete("/v1/account", headers=auth(token)).status_code == 204

    # The password no longer signs in, because the account is not there.
    again = client.post("/v1/signin", json={"email": "gone@example.com", "password": "a-good-password"})
    assert again.status_code == 401


def test_deleting_an_account_invalidates_its_tokens(client):
    # The most important one. A token that still worked after deletion would be a key to an
    # account that no longer exists, and the next person to register that email would inherit it.
    token = token_for(client, {"email": "revoked@example.com", "password": "chardikala7"})
    client.delete("/v1/account", headers=auth(token))

    assert client.get("/v1/backup", headers=auth(token)).status_code == 401
    assert client.get("/v1/backup/meta", headers=auth(token)).status_code == 401
    assert client.post("/v1/backup", json={"plan": []}, headers=auth(token)).status_code == 401


def test_a_deleted_email_can_register_again_and_sees_no_old_backup(client):
    token = token_for(client, {"email": "returning@example.com", "password": "the-first-password"})
    client.post("/v1/backup", json={"secret": "the old history"}, headers=auth(token))
    client.delete("/v1/account", headers=auth(token))

    fresh = token_for(client, {"email": "returning@example.com", "password": "a-different-password"})
    # Nothing of the previous account comes back with the email.
    assert client.get("/v1/backup", headers=auth(fresh)).status_code == 404


def test_one_account_cannot_delete_another_persons_backup(client):
    mine = token_for(client, {"email": "mine@example.com", "password": "chardikala7"})
    theirs = token_for(client, {"email": "theirs@example.com", "password": "chardikala7"})
    client.post("/v1/backup", json={"plan": ["mine"]}, headers=auth(mine))

    client.delete("/v1/backup", headers=auth(theirs))

    # Still there. Deleting is scoped to the token's own account, like every other endpoint.
    assert client.get("/v1/backup", headers=auth(mine)).status_code == 200


def test_deleting_without_a_token_is_refused(client):
    assert client.delete("/v1/backup").status_code == 401
    assert client.delete("/v1/account").status_code == 401
    assert client.delete("/v1/account", headers=auth("not-a-real-token")).status_code == 401
