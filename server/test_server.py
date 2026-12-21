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
    assert client.post("/v1/register", json=GOOD).status_code == 409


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
    assert client.post("/v1/register", json=GOOD).status_code == 409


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


# ----- caregiver links --------------------------------------------------------------------
#
# A patient links a caregiver with a one-time code; the caregiver can then read that
# patient's backup and nothing else. The refusals matter as much as the happy path: this is
# the one place where one account is allowed anywhere near another's medical history.

PATIENT = {"email": "patient@example.com", "password": "chardikala7"}
CAREGIVER = {"email": "daughter@example.com", "password": "different99"}
OTHER_PATIENT = {"email": "neighbour@example.com", "password": "different99"}


def invite_code(client, patient_token, role=None):
    # No body at all when no role is asked for, exactly as the older app sends it.
    kwargs = {"json": {"role": role}} if role else {}
    answer = client.post("/v1/caregiver/invites", headers=auth(patient_token), **kwargs)
    assert answer.status_code == 200
    return answer.json()


def redeem(client, caregiver_token, code):
    return client.post("/v1/caregiver/redeem", json={"code": code}, headers=auth(caregiver_token))


def linked_pair(client):
    """A patient with a backup, and a caregiver linked to them. Returns both tokens."""
    patient = token_for(client, PATIENT)
    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["patient-plan"]},
                headers=auth(patient))
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]
    assert redeem(client, caregiver, code).status_code == 200
    return patient, caregiver


def test_a_caregiver_links_with_a_code_and_reads_the_backup(client):
    import time

    import main
    patient = token_for(client, PATIENT)
    stamped = client.post("/v1/backup", json={"formatVersion": 1, "plan": ["patient-plan"]},
                          headers=auth(patient)).json()["updatedAt"]
    caregiver = token_for(client, CAREGIVER)

    before = int(time.time())
    invite = invite_code(client, patient)
    assert len(invite["code"]) == main.INVITE_CODE_LENGTH
    assert set(invite["code"]) <= set(main.INVITE_CODE_ALPHABET)
    assert not set(invite["code"]) & set("0O1IL")
    assert before + main.INVITE_LIFETIME_SECONDS <= invite["expiresAt"] <= int(time.time()) + main.INVITE_LIFETIME_SECONDS

    # Before redeeming, the caregiver sees nobody.
    assert client.get("/v1/caregiver/patients", headers=auth(caregiver)).json() == {"patients": []}

    assert invite["role"] == "CAREGIVER"  # no role asked for, so a caregiver code
    linked = redeem(client, caregiver, invite["code"])
    assert linked.status_code == 200
    assert linked.json()["patientEmail"] == PATIENT["email"]
    assert linked.json()["role"] == "CAREGIVER"
    assert before <= linked.json()["linkedAt"] <= int(time.time())

    patients = client.get("/v1/caregiver/patients", headers=auth(caregiver)).json()["patients"]
    assert patients == [{
        "email": PATIENT["email"],
        "linkedAt": linked.json()["linkedAt"],
        "backupUpdatedAt": stamped,
        "role": "CAREGIVER",
    }]

    read = client.get(f"/v1/caregiver/patients/{PATIENT['email'].upper()}/backup",
                      headers=auth(caregiver))
    assert read.status_code == 200
    assert read.json()["plan"] == ["patient-plan"]
    assert read.json()["updatedAt"] == stamped

    # The patient sees who is linked, and no invite is left pending.
    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()
    assert links == {
        "links": [{"email": CAREGIVER["email"], "linkedAt": linked.json()["linkedAt"],
                   "role": "CAREGIVER"}],
        "pendingInvites": [],
    }


def test_the_code_is_never_stored_or_shown_again(client):
    # A copy of the database must not hand out working codes, and asking the server again
    # must not repeat one: the patient makes a new code instead.
    import main
    patient = token_for(client, PATIENT)
    invite = invite_code(client, patient)
    with main.closing(main.db()) as connection:
        row = connection.execute("SELECT * FROM caregiver_invites").fetchone()
    assert invite["code"] not in [str(value) for value in tuple(row)]
    assert row["code_hash"] == main._invite_code_hash(invite["code"])

    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()
    assert links["pendingInvites"] == [{"role": "CAREGIVER", "expiresAt": invite["expiresAt"]}]
    assert invite["code"] not in str(links)


def test_a_code_typed_the_way_people_type_it_still_works(client):
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]
    typed = f" {code[:4].lower()}-{code[4:].lower()} "
    assert redeem(client, caregiver, typed).status_code == 200


def test_a_wrong_expired_and_used_code_all_look_the_same(client):
    # Telling them apart would tell somebody guessing codes when they had found a real one
    # that had merely expired or been spent.
    import main
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]

    wrong = redeem(client, caregiver, "ZZZZZZZZ" if code != "ZZZZZZZZ" else "YYYYYYYY")
    assert redeem(client, caregiver, code).status_code == 200
    used = redeem(client, token_for(client, OTHER_PATIENT), code)

    second = invite_code(client, patient)["code"]
    with main.closing(main.db()) as connection, connection:
        connection.execute("UPDATE caregiver_invites SET expires_at = 1")
    expired = redeem(client, token_for(client, {"email": "son@example.com",
                                                "password": "different99"}), second)

    for answer in (wrong, used, expired):
        assert answer.status_code == 400
        assert answer.json()["detail"] == "invite code is not valid"
    # An expired invite is not shown as pending either.
    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()
    assert links["pendingInvites"] == []


def test_making_a_new_code_cancels_the_old_one(client):
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    first = invite_code(client, patient)["code"]
    second = invite_code(client, patient)

    assert redeem(client, caregiver, first).status_code == 400
    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()
    assert links["pendingInvites"] == [{"role": "CAREGIVER", "expiresAt": second["expiresAt"]}]
    assert redeem(client, caregiver, second["code"]).status_code == 200


def test_a_pending_invite_can_be_cancelled(client):
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]

    assert client.delete("/v1/caregiver/invites", headers=auth(patient)).status_code == 204
    assert redeem(client, caregiver, code).status_code == 400
    assert client.get("/v1/caregiver/links", headers=auth(patient)).json()["pendingInvites"] == []
    # Cancelling nothing is the same outcome, not an error.
    assert client.delete("/v1/caregiver/invites", headers=auth(patient)).status_code == 204


def test_a_patient_cannot_link_to_themselves(client):
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]

    assert redeem(client, patient, code).status_code == 400
    # The code is not spent by the mistake: the person it was for can still use it.
    assert redeem(client, caregiver, code).status_code == 200


def test_redeeming_again_when_already_linked_is_the_same_link(client):
    # A caregiver who is not sure whether it worked tries again with a fresh code from the
    # patient. Same link, same date, and the fresh code is spent so nobody else can use it.
    patient, caregiver = linked_pair(client)
    linked_at = client.get("/v1/caregiver/patients",
                           headers=auth(caregiver)).json()["patients"][0]["linkedAt"]

    code = invite_code(client, patient)["code"]
    again = redeem(client, caregiver, code)
    assert again.status_code == 200
    assert again.json() == {"patientEmail": PATIENT["email"], "linkedAt": linked_at,
                            "role": "CAREGIVER"}
    assert len(client.get("/v1/caregiver/patients",
                          headers=auth(caregiver)).json()["patients"]) == 1
    assert redeem(client, token_for(client, OTHER_PATIENT), code).status_code == 400


def test_a_caregiver_cannot_read_a_patient_they_are_not_linked_to(client):
    _, caregiver = linked_pair(client)
    neighbour = token_for(client, OTHER_PATIENT)
    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["neighbour-plan"]},
                headers=auth(neighbour))

    answer = client.get(f"/v1/caregiver/patients/{OTHER_PATIENT['email']}/backup",
                        headers=auth(caregiver))
    assert answer.status_code == 404
    assert "neighbour-plan" not in answer.text
    # An address with no account at all answers exactly the same way.
    ghost = client.get("/v1/caregiver/patients/ghost@example.com/backup",
                       headers=auth(caregiver))
    assert ghost.status_code == 404
    assert ghost.json() == answer.json()


def test_a_linked_patient_with_no_backup_yet(client):
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    redeem(client, caregiver, invite_code(client, patient)["code"])

    patients = client.get("/v1/caregiver/patients", headers=auth(caregiver)).json()["patients"]
    assert patients[0]["backupUpdatedAt"] is None
    assert client.get(f"/v1/caregiver/patients/{PATIENT['email']}/backup",
                      headers=auth(caregiver)).status_code == 404


def test_a_caregiver_cannot_write_the_patients_backup(client):
    # Read-only means read-only: there is no write route for a patient's backup, and the
    # ordinary one still writes only the token's own account.
    patient, caregiver = linked_pair(client)
    path = f"/v1/caregiver/patients/{PATIENT['email']}/backup"
    assert client.post(path, json={"plan": ["tampered"]}, headers=auth(caregiver)).status_code == 405
    assert client.put(path, json={"plan": ["tampered"]}, headers=auth(caregiver)).status_code == 405
    assert client.delete(path, headers=auth(caregiver)).status_code == 405

    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["caregivers-own"]},
                headers=auth(caregiver))
    assert client.get("/v1/backup", headers=auth(patient)).json()["plan"] == ["patient-plan"]
    assert client.get(path, headers=auth(caregiver)).json()["plan"] == ["patient-plan"]


def test_revoking_a_caregiver_takes_effect_at_once(client):
    patient, caregiver = linked_pair(client)
    path = f"/v1/caregiver/patients/{PATIENT['email']}/backup"
    assert client.get(path, headers=auth(caregiver)).status_code == 200

    assert client.delete(f"/v1/caregiver/links/{CAREGIVER['email']}",
                         headers=auth(patient)).status_code == 204
    assert client.get(path, headers=auth(caregiver)).status_code == 404
    assert client.get("/v1/caregiver/patients", headers=auth(caregiver)).json() == {"patients": []}
    assert client.get("/v1/caregiver/links", headers=auth(patient)).json()["links"] == []
    # Revoking somebody who is not linked is the same outcome, not an error.
    assert client.delete(f"/v1/caregiver/links/{CAREGIVER['email']}",
                         headers=auth(patient)).status_code == 204

    # And a revoked caregiver can be linked again with a new code, if the patient chooses.
    code = invite_code(client, patient)["code"]
    assert redeem(client, caregiver, code).status_code == 200
    assert client.get(path, headers=auth(caregiver)).status_code == 200


def test_one_caregiver_can_follow_two_patients(client):
    patient, caregiver = linked_pair(client)
    neighbour = token_for(client, OTHER_PATIENT)
    redeem(client, caregiver, invite_code(client, neighbour)["code"])
    emails = [p["email"] for p in
              client.get("/v1/caregiver/patients", headers=auth(caregiver)).json()["patients"]]
    assert sorted(emails) == sorted([PATIENT["email"], OTHER_PATIENT["email"]])
    # Revoking one leaves the other standing.
    client.delete(f"/v1/caregiver/links/{CAREGIVER['email']}", headers=auth(patient))
    emails = [p["email"] for p in
              client.get("/v1/caregiver/patients", headers=auth(caregiver)).json()["patients"]]
    assert emails == [OTHER_PATIENT["email"]]


def test_caregiver_endpoints_need_a_token(client):
    patient, _ = linked_pair(client)
    assert client.post("/v1/caregiver/invites").status_code == 401
    assert client.delete("/v1/caregiver/invites").status_code == 401
    assert client.post("/v1/caregiver/redeem", json={"code": "ABCDEFGH"}).status_code == 401
    assert client.get("/v1/caregiver/patients").status_code == 401
    assert client.get(f"/v1/caregiver/patients/{PATIENT['email']}/backup").status_code == 401
    assert client.get("/v1/caregiver/links").status_code == 401
    assert client.delete(f"/v1/caregiver/links/{CAREGIVER['email']}").status_code == 401
    assert client.get("/v1/caregiver/links", headers=auth("made-up-token")).status_code == 401
    assert patient  # the pair really was linked; the 401s are not an empty database


def test_too_many_wrong_codes_stop_the_caregiver_for_a_while(client, monkeypatch):
    # Eight characters is a lot of codes, but only if guessing them is slowed down.
    import main
    monkeypatch.setattr(main, "MAX_FAILURES_PER_ACCOUNT", 3)
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]

    for _ in range(3):
        assert redeem(client, caregiver, "ZZZZZZZZ" if code != "ZZZZZZZZ" else "YYYYYYYY").status_code == 400
    stopped = redeem(client, caregiver, code)
    assert stopped.status_code == 429
    assert 0 < int(stopped.headers["Retry-After"]) <= main.SIGNIN_WINDOW_SECONDS
    # The counts are the code's own: wrong codes do not lock the caregiver out of signing in.
    assert client.post("/v1/signin", json=CAREGIVER).status_code == 200


def test_deleting_the_patients_account_ends_the_link(client):
    patient, caregiver = linked_pair(client)
    code = invite_code(client, patient)["code"]
    client.delete("/v1/account", headers=auth(patient))

    assert client.get("/v1/caregiver/patients", headers=auth(caregiver)).json() == {"patients": []}
    assert client.get(f"/v1/caregiver/patients/{PATIENT['email']}/backup",
                      headers=auth(caregiver)).status_code == 404
    assert redeem(client, caregiver, code).status_code == 400
    # The address registering again inherits neither the caregiver nor the old code.
    fresh = token_for(client, PATIENT)
    assert client.get("/v1/caregiver/links", headers=auth(fresh)).json() == {
        "links": [], "pendingInvites": [],
    }


def test_deleting_the_caregivers_account_ends_the_link(client):
    patient, caregiver = linked_pair(client)
    client.delete("/v1/account", headers=auth(caregiver))
    assert client.get("/v1/caregiver/links", headers=auth(patient)).json()["links"] == []
    # The address registering again can read nobody.
    fresh = token_for(client, CAREGIVER)
    assert client.get("/v1/caregiver/patients", headers=auth(fresh)).json() == {"patients": []}
    assert client.get(f"/v1/caregiver/patients/{PATIENT['email']}/backup",
                      headers=auth(fresh)).status_code == 404


def test_starting_fresh_with_google_ends_caregiver_links(client, google):
    # replace_existing throws the old account away. Its caregiver links and invites must go
    # with it, in both directions, or whoever set that account up keeps a view of the new
    # one -- and the new one keeps a view of whoever the old one could read.
    patient, caregiver = linked_pair(client)
    code = invite_code(client, patient)["code"]
    # The other direction too: this account is itself a caregiver for a neighbour.
    neighbour = token_for(client, OTHER_PATIENT)
    redeem(client, patient, invite_code(client, neighbour)["code"])
    google[VICTIM_GOOGLE] = {"email": PATIENT["email"], "email_verified": True, "sub": "g-patient"}

    fresh = google_signin(client, replace_existing=True)
    assert fresh.status_code == 200
    assert client.get("/v1/caregiver/links",
                      headers=auth(fresh.json()["token"])).json() == {
        "links": [], "pendingInvites": [],
    }
    assert client.get("/v1/caregiver/patients",
                      headers=auth(fresh.json()["token"])).json() == {"patients": []}
    assert client.get("/v1/caregiver/patients", headers=auth(caregiver)).json() == {"patients": []}
    assert client.get("/v1/caregiver/links", headers=auth(neighbour)).json()["links"] == []
    assert redeem(client, caregiver, code).status_code == 400
    assert patient  # the old account really existed and was linked


# ----- doctor links and plan proposals ----------------------------------------------------
#
# A doctor link is a caregiver link plus one thing: the doctor may propose plan changes
# and the patient accepts or declines them. The role must not leak: a caregiver code must
# never quietly make somebody a doctor, and a doctor of one patient is a stranger to
# every other.

DOCTOR = {"email": "doctor@example.com", "password": "different99"}

PROPOSAL = {
    "note": "Knee is stronger; add heel slides, drop the straight leg raise for now.",
    "exercises": [
        {"exerciseId": "heel-slides", "action": "add", "sets": 3, "reps": 10,
         "timesPerDay": 2, "side": "left"},
        {"exerciseId": "straight-leg-raise", "action": "remove"},
        {"exerciseId": "quad-sets", "action": "change", "sets": 2, "reps": 15},
    ],
}


def linked_doctor(client):
    """A patient with a backup, and a doctor linked to them. Returns both tokens."""
    patient = token_for(client, PATIENT)
    client.post("/v1/backup", json={"formatVersion": 1, "plan": ["patient-plan"]},
                headers=auth(patient))
    doctor = token_for(client, DOCTOR)
    code = invite_code(client, patient, role="DOCTOR")["code"]
    assert redeem(client, doctor, code).status_code == 200
    return patient, doctor


def propose(client, doctor_token, proposal=PROPOSAL, patient_email=PATIENT["email"]):
    return client.post(f"/v1/doctor/patients/{patient_email}/proposals",
                       json={"proposal": proposal}, headers=auth(doctor_token))


def test_invites_are_independent_per_role(client):
    # One pending code per role: making, replacing or cancelling one must not touch the
    # other, or a patient could not have a daughter and a doctor waiting at the same time.
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    doctor = token_for(client, DOCTOR)

    caregiver_code = invite_code(client, patient)
    doctor_invite = invite_code(client, patient, role="DOCTOR")
    assert doctor_invite["role"] == "DOCTOR"
    pending = client.get("/v1/caregiver/links", headers=auth(patient)).json()["pendingInvites"]
    assert pending == [
        {"role": "CAREGIVER", "expiresAt": caregiver_code["expiresAt"]},
        {"role": "DOCTOR", "expiresAt": doctor_invite["expiresAt"]},
    ]

    # A fresh doctor code cancels the old doctor code only.
    second_doctor = invite_code(client, patient, role="DOCTOR")
    assert redeem(client, doctor, doctor_invite["code"]).status_code == 400
    assert redeem(client, caregiver, caregiver_code["code"]).json()["role"] == "CAREGIVER"

    # Cancelling names its role; the default is the caregiver invite.
    assert client.delete("/v1/caregiver/invites?role=DOCTOR",
                         headers=auth(patient)).status_code == 204
    assert redeem(client, doctor, second_doctor["code"]).status_code == 400
    assert client.get("/v1/caregiver/links",
                      headers=auth(patient)).json()["pendingInvites"] == []

    # And a role that is neither is refused, on both routes.
    assert client.post("/v1/caregiver/invites", json={"role": "ADMIN"},
                       headers=auth(patient)).status_code == 422
    assert client.post("/v1/caregiver/invites", json={"role": "doctor"},
                       headers=auth(patient)).status_code == 422
    assert client.delete("/v1/caregiver/invites?role=ADMIN",
                         headers=auth(patient)).status_code == 422

    # An empty body object is a caregiver invite, like no body at all.
    empty = client.post("/v1/caregiver/invites", json={}, headers=auth(patient))
    assert empty.status_code == 200
    assert empty.json()["role"] == "CAREGIVER"


def test_a_caregiver_cannot_propose_and_a_doctor_can_read(client):
    # The whole point of the role: a caregiver link reads, and that is all. Proposing
    # with one answers the same 404 as proposing to a patient who does not exist.
    patient, caregiver = linked_pair(client)
    assert propose(client, caregiver).status_code == 404
    assert client.get(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                      headers=auth(caregiver)).status_code == 404
    ghost = propose(client, caregiver, patient_email="ghost@example.com")
    assert ghost.status_code == 404
    assert ghost.json() == propose(client, caregiver).json()
    # Nothing was stored for the patient to see.
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {"proposals": []}

    # A doctor reads the backup exactly as a caregiver does, and is listed as a doctor.
    doctor = token_for(client, DOCTOR)
    linked = redeem(client, doctor, invite_code(client, patient, role="DOCTOR")["code"])
    assert linked.json()["role"] == "DOCTOR"
    read = client.get(f"/v1/caregiver/patients/{PATIENT['email']}/backup",
                      headers=auth(doctor))
    assert read.status_code == 200
    assert read.json()["plan"] == ["patient-plan"]
    patients = client.get("/v1/caregiver/patients", headers=auth(doctor)).json()["patients"]
    assert [(p["email"], p["role"]) for p in patients] == [(PATIENT["email"], "DOCTOR")]
    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()["links"]
    assert sorted((link["email"], link["role"]) for link in links) == sorted([
        (CAREGIVER["email"], "CAREGIVER"), (DOCTOR["email"], "DOCTOR"),
    ])


def test_redeeming_the_other_roles_code_changes_the_role(client):
    # One link per pair of people. A caregiver the patient later wants as their doctor
    # redeems a doctor code: same link, same date, new role -- and proposing works.
    patient, caregiver = linked_pair(client)
    linked_at = client.get("/v1/caregiver/patients",
                           headers=auth(caregiver)).json()["patients"][0]["linkedAt"]
    assert propose(client, caregiver).status_code == 404

    code = invite_code(client, patient, role="DOCTOR")["code"]
    again = redeem(client, caregiver, code)
    assert again.json() == {"patientEmail": PATIENT["email"], "linkedAt": linked_at,
                            "role": "DOCTOR"}
    assert propose(client, caregiver).status_code == 200
    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()["links"]
    assert links == [{"email": CAREGIVER["email"], "linkedAt": linked_at, "role": "DOCTOR"}]


def test_a_doctor_proposes_and_the_patient_accepts(client):
    import time
    patient, doctor = linked_doctor(client)

    before = int(time.time())
    made = propose(client, doctor)
    assert made.status_code == 200
    proposal_id = made.json()["id"]
    assert before <= made.json()["createdAt"] <= int(time.time())

    # The patient sees it pending, exactly as sent; the doctor sees it pending too.
    pending = client.get("/v1/doctor/proposals", headers=auth(patient)).json()["proposals"]
    assert pending == [{
        "id": proposal_id,
        "doctorEmail": DOCTOR["email"],
        "createdAt": made.json()["createdAt"],
        "proposal": PROPOSAL,
    }]
    own = client.get(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                      headers=auth(doctor)).json()["proposals"]
    assert own[0]["status"] == "pending"
    assert own[0]["decidedAt"] is None

    accepted = client.post(f"/v1/doctor/proposals/{proposal_id}/accept",
                           headers=auth(patient))
    assert accepted.json() == {"id": proposal_id, "status": "accepted"}
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {"proposals": []}
    own = client.get(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                      headers=auth(doctor)).json()["proposals"]
    assert own[0]["status"] == "accepted"
    assert own[0]["decidedAt"] >= made.json()["createdAt"]

    # Deciding twice is a 409, whichever way the second decision goes.
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/accept",
                       headers=auth(patient)).status_code == 409
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/decline",
                       headers=auth(patient)).status_code == 409


def test_the_patient_can_decline_a_proposal(client):
    patient, doctor = linked_doctor(client)
    proposal_id = propose(client, doctor).json()["id"]

    declined = client.post(f"/v1/doctor/proposals/{proposal_id}/decline",
                           headers=auth(patient))
    assert declined.json() == {"id": proposal_id, "status": "declined"}
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {"proposals": []}
    own = client.get(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                      headers=auth(doctor)).json()["proposals"]
    assert own[0]["status"] == "declined"
    assert own[0]["decidedAt"] is not None


def test_a_revoked_doctor_cannot_propose_or_be_acted_on(client):
    # Revoking ends everything at once: no new proposals, no reading their own list, and
    # a proposal still pending disappears from the patient's list and cannot be decided.
    patient, doctor = linked_doctor(client)
    proposal_id = propose(client, doctor).json()["id"]
    assert client.delete(f"/v1/caregiver/links/{DOCTOR['email']}",
                         headers=auth(patient)).status_code == 204

    assert propose(client, doctor).status_code == 404
    assert client.get(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                      headers=auth(doctor)).status_code == 404
    assert client.get(f"/v1/caregiver/patients/{PATIENT['email']}/backup",
                      headers=auth(doctor)).status_code == 404
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {"proposals": []}
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/accept",
                       headers=auth(patient)).status_code == 404
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/decline",
                       headers=auth(patient)).status_code == 404


def test_a_doctor_of_one_patient_is_a_stranger_to_another(client):
    patient, doctor = linked_doctor(client)
    neighbour = token_for(client, OTHER_PATIENT)
    proposal_id = propose(client, doctor).json()["id"]

    # Proposing to, or listing proposals for, a patient they are not linked to: 404,
    # the same as an address with no account.
    assert propose(client, doctor, patient_email=OTHER_PATIENT["email"]).status_code == 404
    assert client.get(f"/v1/doctor/patients/{OTHER_PATIENT['email']}/proposals",
                      headers=auth(doctor)).status_code == 404
    # The neighbour cannot decide a proposal that was not addressed to them, nor see it.
    assert client.get("/v1/doctor/proposals", headers=auth(neighbour)).json() == {"proposals": []}
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/accept",
                       headers=auth(neighbour)).status_code == 404
    # Nor can the doctor decide their own proposal, or anybody invent one.
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/accept",
                       headers=auth(doctor)).status_code == 404
    assert client.post("/v1/doctor/proposals/no-such-id/accept",
                       headers=auth(patient)).status_code == 404
    # Still pending for the patient it belongs to.
    pending = client.get("/v1/doctor/proposals", headers=auth(patient)).json()["proposals"]
    assert [p["id"] for p in pending] == [proposal_id]


def test_invalid_proposals_are_refused(client):
    patient, doctor = linked_doctor(client)
    good = {"exerciseId": "heel-slides", "action": "add", "sets": 3, "reps": 10,
            "timesPerDay": 2}
    bad_proposals = [
        {"exercises": [{**good, "action": "double"}]},          # action not in the enum
        {"exercises": [{**good, "sets": 0}]},
        {"exercises": [{**good, "sets": 11}]},
        {"exercises": [{**good, "reps": 0}]},
        {"exercises": [{**good, "reps": 101}]},
        {"exercises": [{**good, "timesPerDay": 0}]},
        {"exercises": [{**good, "timesPerDay": 7}]},
        {"exercises": [{**good, "sets": "three"}]},
        {"exercises": [{**good, "sets": True}]},                # a bool is not a count
        {"exercises": [{"action": "add"}]},                     # no exerciseId
        {"exercises": [{**good, "exerciseId": "x" * 81}]},
        {"exercises": [{**good, "exerciseId": ""}]},
        {"note": "n" * 1001, "exercises": [good]},
        {"exercises": [good] * 21},                             # too many exercises
        {"note": "just a note"},                                # no exercises at all
        {"exercises": "heel-slides"},                           # not a list
        {"exercises": [None]},
    ]
    for proposal in bad_proposals:
        assert propose(client, doctor, proposal=proposal).status_code == 422, proposal
    # No proposal wrapper, and a body that is not JSON, are the same refusal.
    assert client.post(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                       json=PROPOSAL, headers=auth(doctor)).status_code == 422
    assert client.post(f"/v1/doctor/patients/{PATIENT['email']}/proposals",
                       content=b"not json", headers=auth(doctor)).status_code == 422
    # Over 32 KB is a 413, however well shaped.
    big = {"note": "n" * 1000, "exercises": [good], "padding": "p" * (33 * 1024)}
    assert propose(client, doctor, proposal=big).status_code == 413
    # None of that reached the patient.
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {"proposals": []}

    # The edges of the ranges are fine: 20 exercises, the largest numbers, a long note.
    edge = {"note": "n" * 1000,
            "exercises": [{**good, "sets": 10, "reps": 100, "timesPerDay": 6}] * 20}
    assert propose(client, doctor, proposal=edge).status_code == 200


def test_doctor_endpoints_need_a_token(client):
    patient, doctor = linked_doctor(client)
    proposal_id = propose(client, doctor).json()["id"]
    assert propose(client, "made-up-token").status_code == 401
    assert client.get(f"/v1/doctor/patients/{PATIENT['email']}/proposals").status_code == 401
    assert client.get("/v1/doctor/proposals").status_code == 401
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/accept").status_code == 401
    assert client.post(f"/v1/doctor/proposals/{proposal_id}/decline").status_code == 401
    assert patient  # the pair really was linked; the 401s are not an empty database


def test_deleting_an_account_deletes_its_proposals(client):
    # Both directions: a deleted doctor's proposals go, and a deleted patient's do, so
    # the next person to register either address inherits none of them.
    import main
    patient, doctor = linked_doctor(client)
    propose(client, doctor)
    client.delete("/v1/account", headers=auth(doctor))
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {"proposals": []}
    with main.closing(main.db()) as connection:
        assert connection.execute("SELECT COUNT(*) FROM doctor_proposals").fetchone()[0] == 0

    # The same doctor address registering again is a stranger: no link, no proposals.
    fresh_doctor = token_for(client, DOCTOR)
    assert propose(client, fresh_doctor).status_code == 404
    assert client.get("/v1/caregiver/patients", headers=auth(fresh_doctor)).json() == {
        "patients": [],
    }

    # And the patient's side: proposals addressed to a deleted patient are deleted too.
    code = invite_code(client, patient, role="DOCTOR")["code"]
    assert redeem(client, fresh_doctor, code).status_code == 200
    propose(client, fresh_doctor)
    client.delete("/v1/account", headers=auth(patient))
    with main.closing(main.db()) as connection:
        assert connection.execute("SELECT COUNT(*) FROM doctor_proposals").fetchone()[0] == 0
    assert propose(client, fresh_doctor).status_code == 404


def test_a_database_from_before_roles_is_migrated(client):
    # A server that ran the caregiver-only version has invites keyed by patient alone and
    # links with no role. Starting this version on it must keep the rows, call them
    # caregiver rows, and allow a doctor invite alongside.
    import main
    patient = token_for(client, PATIENT)
    caregiver = token_for(client, CAREGIVER)
    code = invite_code(client, patient)["code"]
    assert redeem(client, caregiver, code).status_code == 200
    invite_code(client, patient)  # a pending caregiver invite, to be carried across

    with main.closing(main.db()) as connection, connection:
        connection.execute("ALTER TABLE caregiver_invites RENAME TO invites_new")
        connection.execute("ALTER TABLE caregiver_links RENAME TO links_new")
        connection.executescript(
            """
            CREATE TABLE caregiver_invites (
                patient_email TEXT PRIMARY KEY REFERENCES accounts(email),
                code_hash TEXT NOT NULL UNIQUE,
                created_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL,
                used_at INTEGER
            );
            CREATE TABLE caregiver_links (
                patient_email TEXT NOT NULL REFERENCES accounts(email),
                caregiver_email TEXT NOT NULL REFERENCES accounts(email),
                created_at INTEGER NOT NULL,
                revoked_at INTEGER,
                PRIMARY KEY (patient_email, caregiver_email)
            );
            INSERT INTO caregiver_invites
                SELECT patient_email, code_hash, created_at, expires_at, used_at
                FROM invites_new;
            INSERT INTO caregiver_links
                SELECT patient_email, caregiver_email, created_at, revoked_at FROM links_new;
            DROP TABLE invites_new;
            DROP TABLE links_new;
            """
        )

    main.setup()

    links = client.get("/v1/caregiver/links", headers=auth(patient)).json()
    assert [(link["email"], link["role"]) for link in links["links"]] == [
        (CAREGIVER["email"], "CAREGIVER"),
    ]
    assert [invite["role"] for invite in links["pendingInvites"]] == ["CAREGIVER"]
    # The migrated table takes a doctor invite beside the caregiver one.
    doctor_invite = invite_code(client, patient, role="DOCTOR")
    doctor = token_for(client, DOCTOR)
    assert redeem(client, doctor, doctor_invite["code"]).json()["role"] == "DOCTOR"
    # Running setup again (every restart) changes nothing.
    main.setup()
    assert len(client.get("/v1/caregiver/links",
                          headers=auth(patient)).json()["links"]) == 2


# ----- hardening: register answers, limits, tokens, body size ------------------------------
#
# The refusals that keep one source from making accounts by script, a doctor link from
# filling the disk, a copied database from being a set of working keys, and a huge body
# from being held in memory before anybody decides it is too huge.

def test_registering_an_existing_email_is_a_409(client):
    # The app reads 409 here as "that email already has an account" and tells the patient
    # to sign in instead. It does reveal the address is registered; API_CONTRACT.md records
    # that trade and what bounds it. The existing account is untouched either way.
    token_for(client)
    again = client.post(
        "/v1/register",
        json={"email": GOOD["email"].upper(), "password": "a-different-password"},
    )
    assert again.status_code == 409
    assert again.json()["detail"] == "account already exists"
    assert "token" not in again.json()
    assert client.post("/v1/signin", json=GOOD).status_code == 200
    assert client.post(
        "/v1/signin",
        json={"email": GOOD["email"], "password": "a-different-password"},
    ).status_code == 401


def test_registering_is_limited_per_client(client, monkeypatch):
    # Every attempt counts -- successes and probes of taken addresses alike -- or the
    # limit would only slow down the half of the abuse that fails. Sign-in tries are a
    # separate count: hitting this limit must not lock anybody out of their account.
    import main
    clock = [1_800_000_000]
    monkeypatch.setattr(main, "now", lambda: clock[0])
    monkeypatch.setattr(main, "MAX_REGISTRATIONS_PER_CLIENT", 3)

    assert client.post("/v1/register", json=GOOD).status_code == 200
    assert client.post("/v1/register", json=GOOD).status_code == 409
    other = {"email": "other@example.com", "password": "chardikala7"}
    assert client.post("/v1/register", json=other).status_code == 200

    stopped = client.post(
        "/v1/register", json={"email": "third@example.com", "password": "chardikala7"}
    )
    assert stopped.status_code == 429
    assert 0 < int(stopped.headers["Retry-After"]) <= main.SIGNIN_WINDOW_SECONDS
    assert client.post("/v1/signin", json=GOOD).status_code == 200

    clock[0] += main.SIGNIN_WINDOW_SECONDS + 1
    assert client.post(
        "/v1/register", json={"email": "third@example.com", "password": "chardikala7"}
    ).status_code == 200


def test_a_doctor_cannot_leave_unbounded_pending_proposals(client, monkeypatch):
    import main
    monkeypatch.setattr(main, "MAX_PENDING_PROPOSALS_PER_PAIR", 2)
    patient, doctor = linked_doctor(client)

    first = propose(client, doctor).json()["id"]
    assert propose(client, doctor).status_code == 200
    assert propose(client, doctor).status_code == 429

    # Deciding one frees a place: the quota is on what is waiting, not on the doctor.
    assert client.post(f"/v1/doctor/proposals/{first}/accept",
                       headers=auth(patient)).status_code == 200
    assert propose(client, doctor).status_code == 200


def test_decided_proposals_still_count_towards_the_total_quota(client, monkeypatch):
    # Kept history is storage too. Past the total, even with nothing pending, no more.
    import main
    monkeypatch.setattr(main, "MAX_PROPOSALS_PER_PAIR", 2)
    patient, doctor = linked_doctor(client)

    for decision in ("accept", "decline"):
        proposal_id = propose(client, doctor).json()["id"]
        assert client.post(f"/v1/doctor/proposals/{proposal_id}/{decision}",
                           headers=auth(patient)).status_code == 200
    assert propose(client, doctor).status_code == 429
    assert client.get("/v1/doctor/proposals", headers=auth(patient)).json() == {
        "proposals": []
    }


def test_an_oversized_body_is_refused_before_it_is_read(client):
    # A declared length over the limit, on an ordinary endpoint as well as the big ones:
    # refused by size, not parsed and then refused for its shape.
    import main
    huge_credentials = b'{"email":"a@b.com","password":"' + b"x" * main.MAX_REQUEST_BYTES + b'"}'
    answer = client.post(
        "/v1/register", content=huge_credentials,
        headers={"Content-Type": "application/json"},
    )
    assert answer.status_code == 413
    # Refused by the middleware, but still logged and identified like any answer.
    assert answer.headers["X-Request-ID"]

    # Sent chunked, with no declared length to check, it is still a 413.
    _, doctor = linked_doctor(client)

    def chunks():
        yield b'{"proposal":{"exercises":[],"pad":"' + b"x" * (20 * 1024)
        yield b"y" * (20 * 1024)
        yield b'"}}'

    answer = client.post(
        f"/v1/doctor/patients/{PATIENT['email']}/proposals",
        content=chunks(),
        headers={**auth(doctor), "Content-Type": "application/json"},
    )
    assert answer.status_code == 413
    assert answer.json()["detail"] == "proposal too large"

    # And the cut-off is as it streams, not after the whole body arrives: driven
    # directly, the middleware stops asking for chunks once the limit is passed.
    # (Through TestClient this cannot be seen -- it gathers the body first.)
    import asyncio

    consumed = []
    pieces = [b"x" * (20 * 1024), b"y" * (20 * 1024), b"z" * (20 * 1024)]

    async def receive():
        piece = pieces[len(consumed)]
        consumed.append(piece)
        return {"type": "http.request", "body": piece, "more_body": True}

    async def reading_app(scope, receive, send):
        while True:
            message = await receive()
            if not message.get("more_body"):
                break

    sent_messages = []

    async def send(message):
        sent_messages.append(message)

    scope = {
        "type": "http",
        "method": "POST",
        "path": f"/v1/doctor/patients/{PATIENT['email']}/proposals",
        "headers": [],
    }
    asyncio.run(main.BodySizeLimitMiddleware(reading_app)(scope, receive, send))
    assert len(consumed) == 2
    assert sent_messages[0]["status"] == 413


def test_a_backup_at_exactly_the_limit_is_accepted(client):
    # 8 MB means 8 MB: at the cap is a large history, over it is refused (see
    # test_an_enormous_backup_is_refused).
    import main
    token = token_for(client)
    skeleton = b'{"formatVersion":1,"pad":""}'
    body = b'{"formatVersion":1,"pad":"' + b"x" * (main.MAX_BACKUP_BYTES - len(skeleton)) + b'"}'
    assert len(body) == main.MAX_BACKUP_BYTES
    answer = client.post(
        "/v1/backup", content=body,
        headers={**auth(token), "Content-Type": "application/json"},
    )
    assert answer.status_code == 200


def test_only_the_hash_of_a_token_is_stored(client):
    # A copy of the database must not be a set of working keys, as it was when the token
    # itself was the row.
    import hashlib
    import time

    import main
    before = int(time.time())
    token = token_for(client)
    with main.closing(main.db()) as connection:
        row = connection.execute("SELECT * FROM tokens").fetchone()
    assert token not in [str(value) for value in tuple(row)]
    assert row["token_hash"] == hashlib.sha256(token.encode("utf-8")).hexdigest()
    assert before <= row["session_started_at"] <= int(time.time())
    assert row["expires_at"] == row["session_started_at"] + main.TOKEN_LIFETIME_SECONDS


def test_logout_revokes_only_the_token_presented(client):
    first = token_for(client)
    second = client.post("/v1/signin", json=GOOD).json()["token"]

    assert client.post("/v1/logout", headers=auth(first)).status_code == 204
    assert client.get("/v1/backup/meta", headers=auth(first)).status_code == 401
    # The other session -- another phone, say -- is untouched.
    assert client.get("/v1/backup/meta", headers=auth(second)).status_code == 200
    # Logging out with a token that is already dead, or none, is a plain 401.
    assert client.post("/v1/logout", headers=auth(first)).status_code == 401
    assert client.post("/v1/logout").status_code == 401


def test_refreshing_rotates_the_token(client):
    # The old token dies the moment the new one is issued: a copy taken off the phone is
    # worth nothing once the phone refreshes, and the copy cannot refresh itself back.
    import main
    token = token_for(client)
    with main.closing(main.db()) as connection:
        started = connection.execute(
            "SELECT session_started_at FROM tokens"
        ).fetchone()["session_started_at"]

    fresh = client.post("/v1/token/refresh", headers=auth(token)).json()["token"]
    assert fresh != token
    assert client.get("/v1/backup/meta", headers=auth(token)).status_code == 401
    assert client.post("/v1/token/refresh", headers=auth(token)).status_code == 401
    assert client.get("/v1/backup/meta", headers=auth(fresh)).status_code == 200
    # Same session, new token: the start the cap is measured from does not move.
    with main.closing(main.db()) as connection:
        rows = connection.execute("SELECT session_started_at FROM tokens").fetchall()
    assert [row["session_started_at"] for row in rows] == [started]


def test_a_session_cannot_be_refreshed_past_its_absolute_cap(client, monkeypatch):
    # Automatic backup refreshes daily and the sign-in stays alive -- for 90 days from
    # the original sign-in, and not a day longer, however faithfully it refreshes.
    import main
    clock = [1_800_000_000]
    monkeypatch.setattr(main, "now", lambda: clock[0])
    token = token_for(client)
    cap = clock[0] + main.SESSION_LIFETIME_SECONDS

    for _ in range(89):
        clock[0] += 24 * 60 * 60
        answer = client.post("/v1/token/refresh", headers=auth(token))
        assert answer.status_code == 200
        token = answer.json()["token"]

    # The token issued a day before the cap expires at the cap, not a day after it.
    with main.closing(main.db()) as connection:
        row = connection.execute("SELECT expires_at FROM tokens").fetchone()
    assert row["expires_at"] == cap
    assert client.get("/v1/backup/meta", headers=auth(token)).status_code == 200

    clock[0] = cap
    assert client.get("/v1/backup/meta", headers=auth(token)).status_code == 401
    assert client.post("/v1/token/refresh", headers=auth(token)).status_code == 401
    # Signing in by hand starts a new session, as it should.
    fresh = client.post("/v1/signin", json=GOOD).json()["token"]
    assert client.get("/v1/backup/meta", headers=auth(fresh)).status_code == 200


def test_tokens_from_before_hashing_are_invalidated_not_kept(client):
    # A database from the old version holds working tokens in plain text. Starting this
    # version on it throws them away rather than hashing them in place -- hashing would
    # keep a token somebody already copied working. One sign-in by hand is the cost.
    import time

    import main
    token_for(client)
    with main.closing(main.db()) as connection, connection:
        connection.execute("DROP TABLE tokens")
        connection.execute(
            "CREATE TABLE tokens (token TEXT PRIMARY KEY,"
            " email TEXT NOT NULL, expires_at INTEGER NOT NULL)"
        )
        connection.execute(
            "INSERT INTO tokens VALUES (?, ?, ?)",
            ("a-plaintext-token-from-before", GOOD["email"], int(time.time()) + 3600),
        )

    main.setup()

    assert client.get(
        "/v1/backup/meta", headers=auth("a-plaintext-token-from-before")
    ).status_code == 401
    with main.closing(main.db()) as connection:
        assert connection.execute("SELECT COUNT(*) FROM tokens").fetchone()[0] == 0
    # The account itself is untouched, and signing in again works at once.
    fresh = client.post("/v1/signin", json=GOOD).json()["token"]
    assert client.get("/v1/backup/meta", headers=auth(fresh)).status_code == 200
    # Running setup again (every restart) does not invalidate the new tokens.
    main.setup()
    assert client.get("/v1/backup/meta", headers=auth(fresh)).status_code == 200


def test_the_api_schema_and_docs_are_not_served(client):
    # No public map of the routes: not the docs pages, not the schema behind them.
    assert client.get("/openapi.json").status_code == 404
    assert client.get("/docs").status_code == 404
    assert client.get("/redoc").status_code == 404
