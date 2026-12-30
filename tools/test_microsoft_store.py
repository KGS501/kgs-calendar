import copy
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest import mock

from tools import microsoft_store
from tools.microsoft_store import Store, StoreError


PACKAGE = "KGS-Calendar-2.1.103.0-x64.msix"
UPLOAD = "https://ingestion.example.net/ingestion/blob-1?se=2026-12-31&sig=SECRET"
DRAFT = "1152921505702999999"

# Shaped like the answers of the Store submission API.
SUBMISSION = {
    "id": DRAFT,
    "applicationCategory": "Productivity",
    "pricing": {"trialPeriod": "NoFreeTrial", "marketSpecificPricings": {}, "sales": [], "priceId": "Free"},
    "visibility": "Public",
    "targetPublishMode": "Immediate",
    "targetPublishDate": "1601-01-01T00:00:00Z",
    "listings": {
        "en-us": {
            "baseListing": {
                "title": "KGS Calendar",
                "description": "Your events – and tasks",
                "keywords": ["calendar", "tasks"],
                "releaseNotes": "Dragging events works again.",
                "images": [{"fileName": "a.png", "fileStatus": "Uploaded", "id": "1", "imageType": "Screenshot"}],
            },
            "platformOverrides": {},
        },
    },
    "applicationPackages": [
        {"fileName": "KGS-Calendar-2.0.202.0-x64.msix", "fileStatus": "PendingDelete", "version": "2.0.202.0"},
        {"fileName": PACKAGE, "fileStatus": "PendingUpload", "version": None},
    ],
    "packageDeliveryOptions": {"packageRollout": {"isPackageRollout": False}},
    "fileUploadUrl": UPLOAD,
    "status": "PendingCommit",
    "statusDetails": {"errors": [], "warnings": []},
}


class FakeStore:
    """Answers like the API and keeps what it was sent."""

    def __init__(self, pending=DRAFT, submission=SUBMISSION, statuses=("CommitStarted", "PreProcessing")):
        self.pending = pending
        self.submission = copy.deepcopy(submission)
        self.statuses = list(statuses)
        self.calls = []
        self.failures = []
        self.after_put = lambda submission: None

    def send(self, method, host, path, headers, body=None):
        path = path.removeprefix("/v1.0/my/applications/APP")
        self.calls.append((method, path))
        if self.failures:
            failure = self.failures.pop(0)
            if isinstance(failure, Exception):
                raise failure
            return failure
        if (method, path) == ("GET", ""):
            answer = {"lastPublishedApplicationSubmission": {"id": "1152921505702437250"}}
            if self.pending:
                answer["pendingApplicationSubmission"] = {"id": self.pending}
        elif path.endswith("/status"):
            answer = {"status": self.statuses.pop(0), "statusDetails": {
                "errors": [{"code": "InvalidPackage", "details": f"see {UPLOAD}"}], "warnings": []}}
        elif path.endswith("/commit"):
            answer = {"status": "CommitStarted"}
        else:
            if method == "PUT":
                self.submission = json.loads(body)
                self.after_put(self.submission)
            answer = self.submission
        return 200, json.dumps(answer).encode()

    def writes(self):
        return [call for call in self.calls if call[0] != "GET"]


class MicrosoftStoreTest(unittest.TestCase):
    def setUp(self):
        self.said = []

    def store(self, fake):
        return Store("APP", "token", send=fake.send, sleep=lambda seconds: None)

    def set_text(self, fake, text="NEW\n- Focus mode"):
        return microsoft_store.set_whats_new(self.store(fake), text, PACKAGE, say=self.said.append)

    def submit(self, fake, text="Dragging events works again."):
        microsoft_store.submit(self.store(fake), DRAFT, text, PACKAGE, say=self.said.append)

    def test_the_text_may_have_1500_characters_with_each_line_end_as_two(self):
        self.assertEqual(microsoft_store.checked_text("x" * 1500), "x" * 1500)
        self.assertEqual(len(microsoft_store.checked_text("x\n" * 499 + "xyz")), 1001)
        for text in ("x" * 1501, "x\n" * 499 + "xyzz", "😀" * 751):
            with self.assertRaisesRegex(StoreError, "1501|1502"):
                microsoft_store.checked_text(text)
        for text in (None, "", " \r\n "):
            with self.assertRaisesRegex(StoreError, "empty"):
                microsoft_store.checked_text(text)

    def test_only_the_english_text_changes(self):
        changed = microsoft_store.with_text(SUBMISSION, "New")
        self.assertEqual(changed["listings"]["en-us"]["baseListing"].pop("releaseNotes"), "New")
        expected = copy.deepcopy(SUBMISSION)
        del expected["listings"]["en-us"]["baseListing"]["releaseNotes"]
        self.assertEqual(changed, expected)
        self.assertEqual(SUBMISSION["listings"]["en-us"]["baseListing"]["releaseNotes"], "Dragging events works again.")

    def test_there_must_be_exactly_one_english_listing(self):
        for languages in ([], ["de-de"], ["en-us", "en-gb"]):
            listings = {language: {"baseListing": {}} for language in languages}
            with self.assertRaisesRegex(StoreError, "one English listing"):
                microsoft_store.english_listing({"listings": listings})

    def test_the_check_passes_without_a_pending_submission_and_only_reads(self):
        fake = FakeStore(pending=None)
        microsoft_store.check(self.store(fake), "Text", say=self.said.append)
        self.assertEqual(fake.writes(), [])

    def test_a_pending_submission_is_shown_and_left_alone(self):
        for status in ("PendingCommit", "Certification"):
            fake = FakeStore(submission={**SUBMISSION, "status": status})
            with self.assertRaisesRegex(StoreError, f"{DRAFT}, status {status}, packages: .*2.1.103.0"):
                microsoft_store.check(self.store(fake), "Text", say=self.said.append)
            self.assertEqual(fake.writes(), [])

    def test_the_text_is_set_and_read_back_without_submitting(self):
        fake = FakeStore()
        # The Store may give back other line ends.
        fake.after_put = lambda s: s["listings"]["en-us"]["baseListing"].update(
            releaseNotes=s["listings"]["en-us"]["baseListing"]["releaseNotes"].replace("\n", "\r\n") + "\r\n")
        self.assertEqual(self.set_text(fake), DRAFT)
        self.assertEqual(fake.writes(), [("PUT", f"/submissions/{DRAFT}")])
        self.assertNotIn("sig=", "\n".join(self.said))

    def test_it_stops_when_the_store_kept_something_else(self):
        changes = {
            "doesn't have the new text": lambda s: s["listings"]["en-us"]["baseListing"].update(releaseNotes="Old"),
            "also changed: pricing": lambda s: s["pricing"].update(priceId="Tier1012"),
            "also changed: listings": lambda s: s["listings"]["en-us"]["baseListing"].update(title="Other"),
            "uploaded one is lost": lambda s: s.update(fileUploadUrl=UPLOAD.replace("blob-1", "blob-2")),
            "should bring": lambda s: s["applicationPackages"].pop(),
        }
        for message, change in changes.items():
            fake = FakeStore()
            fake.after_put = change
            with self.assertRaisesRegex(StoreError, message):
                self.set_text(fake)
            self.assertNotIn(("POST", f"/submissions/{DRAFT}/commit"), fake.calls)

    def test_it_only_touches_an_open_draft_with_this_package(self):
        other = copy.deepcopy(SUBMISSION)
        other["applicationPackages"][1]["fileName"] = "Other.msix"
        for submission in (other, {**SUBMISSION, "status": "Certification"}):
            fake = FakeStore(submission=submission)
            with self.assertRaises(StoreError):
                self.set_text(fake)
            with self.assertRaises(StoreError):
                self.submit(fake)
            self.assertEqual(fake.writes(), [])
        with self.assertRaisesRegex(StoreError, "no draft"):
            self.set_text(FakeStore(pending=None))

    def test_submitting_waits_until_the_store_has_taken_it(self):
        fake = FakeStore(statuses=("PendingCommit", "CommitStarted", "PreProcessing"))
        self.submit(fake)
        self.assertEqual(fake.writes(), [("POST", f"/submissions/{DRAFT}/commit")])
        self.assertEqual(fake.statuses, [])

    def test_submitting_needs_the_text_and_reports_a_refusal(self):
        fake = FakeStore()
        with self.assertRaisesRegex(StoreError, "new text"):
            self.submit(fake, "Another text")
        self.assertEqual(fake.writes(), [])
        with self.assertRaisesRegex(StoreError, "CommitFailed"):
            self.submit(FakeStore(statuses=("CommitFailed",)))
        self.assertIn("errors: InvalidPackage: see <link>", self.said)
        with self.assertRaisesRegex(StoreError, "still processing"):
            self.submit(FakeStore(statuses=["CommitStarted"] * microsoft_store.POLL_LIMIT))

    def test_reading_is_repeated_and_writing_is_not(self):
        fake = FakeStore(pending=None)
        fake.failures = [(503, b""), TimeoutError()]
        microsoft_store.check(self.store(fake), "Text", say=self.said.append)
        self.assertEqual(len(fake.calls), 3)
        for failure in ((500, b""), TimeoutError()):
            fake = FakeStore()
            with self.assertRaisesRegex(StoreError, "PUT .*: (500|TimeoutError)$"):
                fake.failures = [failure]
                self.store(fake).call("PUT", f"/submissions/{DRAFT}", {})
            self.assertEqual(len(fake.calls), 1)

    def test_errors_never_carry_the_upload_address(self):
        fake = FakeStore()
        fake.failures = [(400, json.dumps({"code": "Bad", "message": UPLOAD, "fileUploadUrl": UPLOAD}).encode())]
        with self.assertRaises(StoreError) as raised:
            self.store(fake).app()
        self.assertTrue(str(raised.exception).endswith("400 Bad <link>"))

    def test_the_steps_pass_the_draft_on(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / PACKAGE).touch()
            output = root / "output"
            environment = {"STORE_APP_ID": "APP", "WHATS_NEW": "New", "GITHUB_OUTPUT": str(output)}
            fake = FakeStore()
            with mock.patch.object(microsoft_store, "sign_in", return_value="token"), \
                    mock.patch.object(microsoft_store, "Store", lambda app, token: self.store(fake)), \
                    mock.patch("sys.stdout", new_callable=io.StringIO) as printed:
                self.assertEqual(microsoft_store.main(["check"], environment), 1)
                self.assertIn("::error::Production already has a pending submission", printed.getvalue())
                self.assertEqual(microsoft_store.main(["whats-new", "--package", directory], environment), 0)
                self.assertEqual(output.read_text(encoding="utf-8"), f"submission={DRAFT}\n")
                self.assertEqual(
                    microsoft_store.main(["submit", "--package", directory, "--submission", DRAFT], environment), 0)
            self.assertEqual([call[0] for call in fake.writes()], ["PUT", "POST"])


if __name__ == "__main__":
    unittest.main()
