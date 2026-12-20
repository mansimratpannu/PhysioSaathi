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


def test_a_valid_token_refreshes_and_an_expired_one_does_not(client):
    import main
    token = token_for(client)
    refreshed = client.post("/v1/token/refresh", headers=auth(token))
    assert refreshed.status_code == 200
    new_token = refreshed.json()["token"]
    assert client.get("/v1/backup/meta", headers=auth(new_token)).status_code == 200
    # Once every token has expired, refresh is refused like anything else: automatic
    # backup then waits for the patient to sign in by hand.
    with main.closing(main.db()) as connection, connection:
        connection.execute("UPDATE tokens SET expires_at = 1")
    assert client.post("/v1/token/refresh", headers=auth(new_token)).status_code == 401
    assert client.post("/v1/token/refresh").status_code == 401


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


# ----- the limit on wrong sign-in tries ---------------------------------------------------

def wrong(email=GOOD["email"]):
    return {"email": email, "password": "notmypassword"}


def test_too_many_wrong_passwords_stop_the_account_for_a_while(client, monkeypatch):
    # Without a limit, anybody can guess a patient's password as fast as the server answers.
    import main
    clock = [1_800_000_000]
    monkeypatch.setattr(main, "now", lambda: clock[0])
    token_for(client)

    for _ in range(main.MAX_FAILURES_PER_ACCOUNT):
        assert client.post("/v1/signin", json=wrong()).status_code == 401

    stopped = client.post("/v1/signin", json=wrong())
    assert stopped.status_code == 429
    assert 0 < int(stopped.headers["Retry-After"]) <= main.SIGNIN_WINDOW_SECONDS

    # The right password is refused too while the limit stands, or the limit would only slow
    # wrong guesses down and wave the right one through.
    assert client.post("/v1/signin", json=GOOD).status_code == 429

    clock[0] += main.SIGNIN_WINDOW_SECONDS + 1
    assert client.post("/v1/signin", json=GOOD).status_code == 200


def test_an_unknown_address_is_stopped_the_same_way(client):
    # If only real accounts were ever stopped, being stopped would say the account exists.
    import main
    for _ in range(main.MAX_FAILURES_PER_ACCOUNT):
        assert client.post("/v1/signin", json=wrong("nobody@example.com")).status_code == 401
    assert client.post("/v1/signin", json=wrong("nobody@example.com")).status_code == 429


def test_a_right_password_clears_the_accounts_count(client):
    # A patient who mistypes a few times on each of several days is never stopped.
    import main
    token_for(client)
    for _ in range(2):
        for _ in range(main.MAX_FAILURES_PER_ACCOUNT - 1):
            assert client.post("/v1/signin", json=wrong()).status_code == 401
        assert client.post("/v1/signin", json=GOOD).status_code == 200


def test_stopping_one_account_leaves_the_others_alone(client):
    import main
    token_for(client)
    other = {"email": "other@example.com", "password": "chardikala7"}
    token_for(client, other)
    for _ in range(main.MAX_FAILURES_PER_ACCOUNT + 1):
        client.post("/v1/signin", json=wrong())
    assert client.post("/v1/signin", json=other).status_code == 200


def test_one_client_cannot_walk_through_many_accounts(client, monkeypatch):
    # A few guesses at each of many accounts stays under every per-account limit.
    import main
    monkeypatch.setattr(main, "MAX_FAILURES_PER_CLIENT", 5)
    for n in range(5):
        assert client.post("/v1/signin", json=wrong(f"patient{n}@example.com")).status_code == 401
    assert client.post("/v1/signin", json=wrong("patient99@example.com")).status_code == 429


def test_an_unknown_address_takes_as_long_to_refuse_as_a_real_one(client, monkeypatch):
    # A quick "no" for unknown addresses and a slow one for real ones says which are real.
    import main
    token_for(client)
    calls = []
    real = main.hash_password
    monkeypatch.setattr(main, "hash_password", lambda *a, **k: calls.append(1) or real(*a, **k))
    client.post("/v1/signin", json=wrong("nobody@example.com"))
    client.post("/v1/signin", json=wrong())
    assert len(calls) == 2


# ----- Google sign-in ---------------------------------------------------------------------

@pytest.fixture()
def google(monkeypatch):
    """Stands in for Google: an id token is just a key into this table of claims."""
    import google.oauth2.id_token
    monkeypatch.setenv("GOOGLE_CLIENT_ID", "test-client.apps.googleusercontent.com")
    claims = {}

    def verify(token, request, audience):
        if token not in claims:
            raise ValueError("bad token")
        return claims[token]

    monkeypatch.setattr(google.oauth2.id_token, "verify_oauth2_token", verify)
    return claims


VICTIM_GOOGLE = "victim-google-token-0001"


def google_signin(client, token=VICTIM_GOOGLE, **extra):
    return client.post("/v1/signin/google", json={"id_token": token, **extra})


def test_google_sign_in_makes_an_account_the_first_time(client, google):
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}
    first = google_signin(client)
    assert first.status_code == 200
    assert client.get("/v1/backup/meta", headers=auth(first.json()["token"])).status_code == 200
    assert google_signin(client).status_code == 200


def test_an_unverified_google_email_is_refused(client, google):
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": False, "sub": "g-1"}
    assert google_signin(client).status_code == 401


def test_somebody_who_registered_your_email_first_does_not_get_your_backups(client, google):
    # The hole this guards: register a patient's email with a password of your choosing, wait
    # for them to sign in with Google, then read everything they back up. Registering never
    # proved the address was the registrant's; Google's sign-in does.
    attacker_token = token_for(client)  # GOOD is the patient's email, the password the attacker's
    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["planted"]},
                headers=auth(attacker_token))
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-victim"}

    # Not joined silently: the phone is told a password account is already there.
    refused = google_signin(client)
    assert refused.status_code == 409
    assert refused.json()["detail"] == "password_account_exists"

    # The patient, who does not know that password, starts fresh instead.
    fresh = google_signin(client, replace_existing=True)
    assert fresh.status_code == 200
    patient = auth(fresh.json()["token"])

    # Nothing the attacker planted comes back to the patient's phone ...
    assert client.get("/v1/backup", headers=patient).status_code == 404
    # ... and the attacker's way in is gone: the old token and the old password.
    assert client.get("/v1/backup/meta", headers=auth(attacker_token)).status_code == 401
    assert client.post("/v1/signin", json=GOOD).status_code == 401

    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["real"]}, headers=patient)
    assert client.post("/v1/register", json=GOOD).status_code == 401


def test_the_owner_can_join_google_to_their_own_password_account(client, google):
    token = token_for(client)
    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["mine"]}, headers=auth(token))
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-owner"}

    joined = google_signin(client, password=GOOD["password"])
    assert joined.status_code == 200
    kept = client.get("/v1/backup", headers=auth(joined.json()["token"])).json()
    assert kept["plan"] == ["mine"]

    # Joined once, Google alone is enough after that, and the password still works.
    assert google_signin(client).status_code == 200
    assert client.post("/v1/signin", json=GOOD).status_code == 200


def test_a_wrong_password_while_joining_is_refused_and_counted(client, google):
    import main
    token_for(client)
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}
    for _ in range(main.MAX_FAILURES_PER_ACCOUNT):
        assert google_signin(client, password="notmypassword").status_code == 401
    assert google_signin(client, password=GOOD["password"]).status_code == 429
    assert client.post("/v1/signin", json=GOOD).status_code == 429


def test_a_different_google_account_on_a_reused_address_is_refused(client, google):
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-first"}
    assert google_signin(client).status_code == 200
    google["second-owner-token-01"] = {"email": GOOD["email"], "email_verified": True, "sub": "g-second"}
    assert google_signin(client, token="second-owner-token-01").status_code == 401
    assert google_signin(client, token="second-owner-token-01", replace_existing=True).status_code == 401


def test_google_sign_in_without_a_client_id_says_so(client, monkeypatch):
    # The app shows "this server is not set up for Google sign-in" for a 503 from this endpoint,
    # rather than a generic server error, so the owner knows what to set.
    monkeypatch.delenv("GOOGLE_CLIENT_ID", raising=False)
    answer = google_signin(client)
    assert answer.status_code == 503
    assert answer.json()["detail"] == "google sign-in is not configured"


def test_an_expired_or_foreign_google_token_is_a_plain_401(client, google):
    # The app reads a 401 here as "Google was refused", not as a wrong password, when it sent
    # no password; nothing in the answer says which of the reasons it was.
    answer = google_signin(client, token="not-a-token-google-knows")
    assert answer.status_code == 401
    assert answer.json()["detail"] == "could not sign in with google"


# ----- Google sign-in: the cases around the edges ----------------------------------------

def test_the_token_is_checked_against_this_servers_own_client_id(client, google, monkeypatch):
    # Skipping the audience would accept a token Google signed for somebody else's app.
    from google.oauth2 import id_token as google_id_token
    audiences = []
    checker = google_id_token.verify_oauth2_token

    def verify(token, request, audience):
        audiences.append(audience)
        return checker(token, request, audience)

    monkeypatch.setattr(google_id_token, "verify_oauth2_token", verify)
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}
    assert google_signin(client).status_code == 200
    assert audiences == ["test-client.apps.googleusercontent.com"]


def test_a_google_token_with_no_email_or_no_subject_is_refused(client, google):
    google["no-email-token-000001"] = {"email_verified": True, "sub": "g-1"}
    google["no-subject-token-00001"] = {"email": GOOD["email"], "email_verified": True}
    google["blank-subject-token-01"] = {"email": GOOD["email"], "email_verified": True, "sub": ""}
    for token in google:
        assert google_signin(client, token=token).status_code == 401
    # And nothing was made on the way: the address is still free to register.
    assert client.post("/v1/register", json=GOOD).status_code == 200


def test_a_token_that_is_too_short_or_too_long_never_reaches_google(client, google, monkeypatch):
    from google.oauth2 import id_token as google_id_token
    asked = []
    monkeypatch.setattr(google_id_token, "verify_oauth2_token",
                        lambda *a, **k: asked.append(1) or {})
    assert google_signin(client, token="short").status_code == 422
    assert google_signin(client, token="x" * 9000).status_code == 422
    assert asked == []


def test_capitals_in_the_google_address_find_the_same_account(client, google):
    # Google may hand back the address as the person typed it. It is still their one account,
    # so it must meet the password account under it, not quietly start a second one.
    token_for(client)
    google[VICTIM_GOOGLE] = {"email": "  Mansi@Example.COM ", "email_verified": True, "sub": "g-1"}
    assert google_signin(client).status_code == 409
    joined = google_signin(client, password=GOOD["password"])
    assert joined.status_code == 200
    assert client.post("/v1/signin", json=GOOD).status_code == 200


def test_an_account_made_by_google_has_no_password_anybody_can_use(client, google):
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}
    assert google_signin(client).status_code == 200
    # Nobody can sign in to it with a password, or take the address over by registering it.
    assert client.post("/v1/signin", json=GOOD).status_code == 401
    assert client.post("/v1/register", json=GOOD).status_code == 401


def test_starting_fresh_on_a_new_address_just_makes_the_account(client, google):
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}
    fresh = google_signin(client, replace_existing=True)
    assert fresh.status_code == 200
    assert client.get("/v1/backup/meta", headers=auth(fresh.json()["token"])).status_code == 200
    assert google_signin(client).status_code == 200


def test_starting_fresh_touches_nobody_elses_account(client, google):
    other = {"email": "other@example.com", "password": "chardikala7"}
    other_token = token_for(client, other)
    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["theirs"]}, headers=auth(other_token))
    token_for(client)  # the address the Google account is about to replace
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}

    assert google_signin(client, replace_existing=True).status_code == 200

    assert client.get("/v1/backup", headers=auth(other_token)).json()["plan"] == ["theirs"]
    assert client.post("/v1/signin", json=other).status_code == 200


def test_wrong_join_passwords_do_not_stop_the_owner_starting_fresh(client, google):
    # Google has proved the address is theirs; the limit is on guessing the old password, not on
    # them. Somebody locked out of an account they never made can still throw it away.
    import main
    token_for(client)
    google[VICTIM_GOOGLE] = {"email": GOOD["email"], "email_verified": True, "sub": "g-1"}
    for _ in range(main.MAX_FAILURES_PER_ACCOUNT):
        google_signin(client, password="notmypassword")
    assert google_signin(client, password=GOOD["password"]).status_code == 429

    assert google_signin(client, replace_existing=True).status_code == 200
    # Starting fresh clears the count, so the next ordinary Google sign-in is not held up.
    assert google_signin(client).status_code == 200
