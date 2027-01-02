"""Give a production update its own "What's new" in the Microsoft Store.

A new submission copies the text of the last one, and the msstore CLI can't change it. So
windows-store.yml lets the CLI upload the package without submitting it, and this does the rest:

    check       stop unless the text fits and no other production submission is pending
    whats-new   put the text into the draft's English listing and read it back
    submit      submit the draft to certification and wait until the Store has taken it

Up to `submit` nothing leaves the draft, so a run that stops before it doesn't touch production. A draft
is never deleted here. The text comes from WHATS_NEW and is never part of a command.
"""

import argparse
from http.client import HTTPException, HTTPSConnection
import json
import os
from pathlib import Path
import re
import sys
import time
from urllib.parse import urlencode, urlsplit


API = "manage.devcenter.microsoft.com"
TEXT_LIMIT = 1500
POLL_SECONDS = 30
POLL_LIMIT = 40


class StoreError(Exception):
    pass


def http(method, host, path, headers, body=None):
    connection = HTTPSConnection(host, timeout=120)
    try:
        connection.request(method, path, body, headers)
        response = connection.getresponse()
        return response.status, response.read()
    finally:
        connection.close()


class Store:
    """The app's submissions, through the Store submission API."""

    def __init__(self, app, token, send=http, sleep=time.sleep):
        self.base = f"/v1.0/my/applications/{app}"
        self.headers = {"Authorization": "Bearer " + token, "Accept": "application/json"}
        self.send = send
        self.sleep = sleep

    def call(self, method, path="", body=None):
        headers = dict(self.headers)
        data = None
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"
        # Only reading is safe to repeat.
        attempts = 3 if method == "GET" else 1
        for attempt in range(1, attempts + 1):
            try:
                status, content = self.send(method, API, self.base + path, headers, data)
            except (OSError, HTTPException) as error:
                status, content = None, type(error).__name__.encode()
            if status is not None and 200 <= status < 300:
                try:
                    return json.loads(content) if content else {}
                except ValueError:
                    raise StoreError(f"{method} {path or 'app'}: the answer isn't JSON") from None
            if attempt < attempts and (status is None or status == 429 or status >= 500):
                self.sleep(10 * attempt)
                continue
            # Not the whole answer: it could hold the upload address, which lets anyone write the package.
            raise StoreError(f"{method} {path or 'app'}: {status or content.decode()} {error_text(content)}".strip())

    def app(self):
        return self.call("GET")

    def submission(self, submission_id):
        return self.call("GET", f"/submissions/{submission_id}")


def error_text(content):
    try:
        answer = json.loads(content)
    except ValueError:
        return ""
    if not isinstance(answer, dict):
        return ""
    return without_links(" ".join(str(answer[key]) for key in ("code", "message") if answer.get(key)))[:300]


def without_links(text):
    return re.sub(r"https?://\S+", "<link>", text)


def sign_in(environment, send=http):
    tenant = environment["AZURE_AD_TENANT_ID"]
    if not re.fullmatch(r"[A-Za-z0-9.-]+", tenant):
        raise StoreError("Invalid tenant")
    status, content = send(
        "POST", "login.microsoftonline.com", f"/{tenant}/oauth2/token",
        {"Content-Type": "application/x-www-form-urlencoded", "Accept": "application/json"},
        urlencode({
            "grant_type": "client_credentials",
            "client_id": environment["AZURE_AD_APPLICATION_CLIENT_ID"],
            "client_secret": environment["AZURE_AD_APPLICATION_SECRET"],
            "resource": f"https://{API}",
        }),
    )
    if status != 200:
        raise StoreError(f"Signing in to Partner Center failed: HTTP {status}")
    return json.loads(content)["access_token"]


def lines(text):
    """The text with plain line ends, as the Store may give back others."""
    return "\n".join(line.rstrip() for line in str(text or "").replace("\r\n", "\n").replace("\r", "\n").split("\n")).strip()


def checked_text(raw):
    text = lines(raw)
    if not text:
        raise StoreError("WHATS_NEW is empty")
    # Counted as strictly as possible: a line end as two characters, an emoji as two as well.
    length = len(text.replace("\n", "\r\n").encode("utf-16-le")) // 2
    if length > TEXT_LIMIT:
        raise StoreError(f"\"What's new\" has {length} characters, the Store takes {TEXT_LIMIT}")
    return text


def submission_id(value):
    if not re.fullmatch(r"[0-9]{1,20}", str(value or "")):
        raise StoreError("Invalid submission ID")
    return str(value)


def english_listing(submission):
    listings = submission.get("listings") or {}
    english = [language for language in listings if language.lower().split("-")[0] == "en"]
    if len(english) != 1:
        raise StoreError(f"Expected one English listing, found these languages: {', '.join(sorted(listings)) or 'none'}")
    listing = listings[english[0]].get("baseListing")
    if not isinstance(listing, dict):
        raise StoreError("The English listing has no content")
    return english[0], listing


def packages(submission):
    return [
        f"{package.get('fileName')} ({package.get('version') or 'no version yet'}, {package.get('fileStatus')})"
        for package in submission.get("applicationPackages") or []
    ]


def with_text(submission, text):
    """A copy of the submission in which only the English "What's new" is different."""
    changed = json.loads(json.dumps(submission))
    english_listing(changed)[1]["releaseNotes"] = text
    return changed


def check_draft(submission, package):
    status = submission.get("status")
    if status != "PendingCommit":
        raise StoreError(f"Submission {submission.get('id')} isn't an open draft, its status is {status}")
    uploaded = [p for p in submission.get("applicationPackages") or [] if p.get("fileStatus") == "PendingUpload"]
    if [p.get("fileName") for p in uploaded] != [package]:
        raise StoreError(f"The draft should bring {package}, but has: {', '.join(packages(submission)) or 'no package'}")


def rest(submission):
    """What has to stay the same when the text changes."""
    copy = with_text(submission, "")
    return {key: copy.get(key) for key in ("applicationPackages", "listings", "pricing", "visibility",
                                          "targetPublishMode", "targetPublishDate", "packageDeliveryOptions")}


def upload_blob(submission):
    # Without the query: that part is the permission to write, and is new every time.
    return urlsplit(submission.get("fileUploadUrl") or "").path


def check(store, text, say=print):
    checked_text(text)
    app = store.app()
    pending = app.get("pendingApplicationSubmission")
    if pending:
        number = submission_id(pending.get("id"))
        submission = store.submission(number)
        raise StoreError(
            f"Production already has a pending submission, which this run leaves alone: {number}, "
            f"status {submission.get('status')}, packages: {', '.join(packages(submission)) or 'none'}")
    published = app.get("lastPublishedApplicationSubmission")
    if not published:
        raise StoreError("The app has no published submission to update")
    say(f"No production submission is pending. Last published: {submission_id(published.get('id'))}")


def set_whats_new(store, text, package, say=print):
    """Returns the draft's ID. The check before the upload made sure that it is this run's own."""
    text = checked_text(text)
    pending = store.app().get("pendingApplicationSubmission")
    if not pending:
        raise StoreError("The upload left no draft")
    number = submission_id(pending.get("id"))
    before = store.submission(number)
    check_draft(before, package)
    language, listing = english_listing(before)
    say(f"Draft {number}, packages: {', '.join(packages(before))}")
    say(f"Listings: {', '.join(sorted(before['listings']))}. Old text ({language}):\n{lines(listing.get('releaseNotes')) or '(none)'}")
    store.call("PUT", f"/submissions/{number}", with_text(before, text))
    after = store.submission(number)
    check_text(after, text, package)
    if rest(after) != rest(before):
        changed = [key for key in rest(before) if rest(after)[key] != rest(before)[key]]
        raise StoreError(f"Setting the text also changed: {', '.join(changed)}")
    if not upload_blob(after) or upload_blob(after) != upload_blob(before):
        raise StoreError("The draft expects its package at another address now, so the uploaded one is lost")
    say(f"New text ({language}), read back from the Store:\n{lines(english_listing(after)[1].get('releaseNotes'))}")
    return number


def check_text(submission, text, package):
    check_draft(submission, package)
    if lines(english_listing(submission)[1].get("releaseNotes")) != text:
        raise StoreError("The draft doesn't have the new text")


def submit(store, number, text, package, say=print):
    number = submission_id(number)
    check_text(store.submission(number), checked_text(text), package)
    say(f"Submitting {number} to certification")
    try:
        store.call("POST", f"/submissions/{number}/commit")
    except StoreError as error:
        raise StoreError(f"{error}. The Store may have taken it all the same: look at {number} in Partner Center") from None
    for _ in range(POLL_LIMIT):
        store.sleep(POLL_SECONDS)
        answer = store.call("GET", f"/submissions/{number}/status")
        status = answer.get("status")
        say(f"Status: {status}")
        if status in ("PendingCommit", "CommitStarted"):
            continue
        details = answer.get("statusDetails") or {}
        for kind in ("errors", "warnings"):
            for entry in details.get(kind) or []:
                say(without_links(f"{kind}: {entry.get('code')}: {entry.get('details')}"))
        if status in ("CommitFailed", "Canceled"):
            raise StoreError(f"The Store refused submission {number}: {status}")
        say(f"Submission {number} is with the Store")
        return
    raise StoreError(f"The Store is still processing submission {number}: look at it in Partner Center")


def main(arguments=None, environment=os.environ):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("step", choices=("check", "whats-new", "submit"))
    parser.add_argument("--package", type=Path, help="folder with the uploaded .msix")
    parser.add_argument("--submission", help="the draft's ID, for submit")
    options = parser.parse_args(arguments)
    try:
        text = checked_text(environment.get("WHATS_NEW"))
        name = None
        if options.step != "check":
            found = sorted(path.name for path in options.package.glob("*.msix")) if options.package else []
            if len(found) != 1:
                raise StoreError(f"Expected one package, found: {', '.join(found) or 'none'}")
            name = found[0]
        store = Store(environment["STORE_APP_ID"], sign_in(environment))
        if options.step == "check":
            check(store, text)
        elif options.step == "whats-new":
            number = set_whats_new(store, text, name)
            with open(environment["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
                print(f"submission={number}", file=output)
        else:
            submit(store, options.submission, text, name)
    except StoreError as error:
        print(f"::error::{error}")
        if options.step != "submit":
            print("Nothing was submitted, production stays as it is.")
        return 1
    return 0


if __name__ == "__main__":
    # The runner's console is not UTF-8 by itself.
    sys.stdout.reconfigure(encoding="utf-8", line_buffering=True)
    sys.exit(main())
