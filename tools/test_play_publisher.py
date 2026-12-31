from email.message import Message
import io
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest import mock
from urllib import request as urllib_request
from urllib.response import addinfourl

from tools import play_publisher


class PlayPublisherTest(unittest.TestCase):
    def test_base64url_omits_padding(self) -> None:
        self.assertEqual(play_publisher._base64url(b"test"), "dGVzdA")

    def test_load_config_rejects_another_package(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            credentials = root / "credentials.json"
            credentials.write_text("{}", encoding="utf-8")
            credentials.chmod(0o600)
            config = root / "publisher-config.json"
            config.write_text(
                json.dumps(
                    {
                        "package_name": "com.example.wrong",
                        "service_account_file": str(credentials),
                    }
                ),
                encoding="utf-8",
            )
            config.chmod(0o600)

            with self.assertRaisesRegex(play_publisher.PublisherError, "unexpected package"):
                play_publisher.load_config(config, require_signing=False)

    @unittest.skipUnless(shutil.which("openssl"), "OpenSSL is not installed")
    @mock.patch("tools.play_publisher._http_json", return_value={"access_token": "access-token"})
    def test_service_account_jwt_is_signed(self, http_json: mock.Mock) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            private_key = root / "private.pem"
            subprocess.run(
                ["openssl", "genpkey", "-algorithm", "RSA", "-out", str(private_key)],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                check=True,
            )
            credentials = root / "credentials.json"
            credentials.write_text(
                json.dumps(
                    {
                        "type": "service_account",
                        "client_email": "publisher@example.iam.gserviceaccount.com",
                        "private_key": private_key.read_text(encoding="utf-8"),
                        "token_uri": "https://oauth2.googleapis.com/token",
                    }
                ),
                encoding="utf-8",
            )

            token = play_publisher.service_account_access_token(credentials)

        self.assertEqual(token, "access-token")
        self.assertEqual(http_json.call_args.args[0], "https://oauth2.googleapis.com/token")
        _, kwargs = http_json.call_args
        token_request = kwargs["data"].decode("ascii")
        self.assertIn("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer", token_request)
        self.assertIn("assertion=", token_request)

    @mock.patch("tools.play_publisher._http_json")
    def test_service_account_rejects_unexpected_token_uri(self, http_json: mock.Mock) -> None:
        bad_uris = [
            "https://oauth2.googleapis.test/token",
            "http://oauth2.googleapis.com/token",
            "https://evil.example/token",
            "https://oauth2.googleapis.com/token?extra=1",
        ]
        for token_uri in bad_uris:
            with self.subTest(token_uri=token_uri), tempfile.TemporaryDirectory() as directory:
                credentials = Path(directory) / "credentials.json"
                credentials.write_text(
                    json.dumps(
                        {
                            "type": "service_account",
                            "client_email": "publisher@example.iam.gserviceaccount.com",
                            "private_key": "unused",
                            "token_uri": token_uri,
                        }
                    ),
                    encoding="utf-8",
                )
                with self.assertRaisesRegex(play_publisher.PublisherError, "token_uri"):
                    play_publisher.service_account_access_token(credentials)
        http_json.assert_not_called()

    def test_http_json_rejects_untrusted_scheme_and_hosts(self) -> None:
        bad_urls = [
            "http://oauth2.googleapis.com/token",
            "http://androidpublisher.googleapis.com/androidpublisher/v3/applications",
            "https://evil.example/token",
            "https://oauth2.googleapis.com.evil.example/token",
            "https://user@oauth2.googleapis.com/token",
            "https://oauth2.googleapis.com:8443/token",
            "file:///etc/passwd",
        ]
        with mock.patch("tools.play_publisher.request.build_opener") as build_opener:
            for url in bad_urls:
                with self.subTest(url=url):
                    with self.assertRaisesRegex(play_publisher.PublisherError, "outside Google Play APIs"):
                        play_publisher._http_json(url)
            build_opener.assert_not_called()

    def test_http_json_refuses_redirects(self) -> None:
        class RedirectingHttpsHandler(urllib_request.HTTPSHandler):
            def https_open(self, req):
                headers = Message()
                headers["Location"] = "https://evil.example/steal"
                response = addinfourl(io.BytesIO(b""), headers, req.full_url, code=302)
                response.msg = "Found"
                return response

        opener = urllib_request.build_opener(RedirectingHttpsHandler(), play_publisher.NoRedirect())
        with mock.patch("tools.play_publisher.request.build_opener", return_value=opener):
            with self.assertRaisesRegex(play_publisher.PublisherError, "Refusing to redirect"):
                play_publisher._http_json(
                    "https://androidpublisher.googleapis.com/androidpublisher/v3/applications",
                    headers={"Authorization": "Bearer secret"},
                )

    def test_http_json_allows_trusted_hosts_without_redirects(self) -> None:
        class FakeResponse(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

        fake_opener = mock.Mock()
        fake_opener.open.return_value = FakeResponse(b'{"ok":true}')
        with mock.patch("tools.play_publisher.request.build_opener", return_value=fake_opener) as build_opener:
            for url in (
                "https://oauth2.googleapis.com/token",
                "https://androidpublisher.googleapis.com/androidpublisher/v3/applications",
            ):
                with self.subTest(url=url):
                    fake_opener.open.return_value = FakeResponse(b'{"ok":true}')
                    self.assertEqual(play_publisher._http_json(url), {"ok": True})
        self.assertTrue(
            all(isinstance(call.args[0], play_publisher.NoRedirect) for call in build_opener.call_args_list)
        )

    @mock.patch("tools.play_publisher._http_json")
    def test_internal_track_is_completed(self, http_json: mock.Mock) -> None:
        edit = play_publisher.PlayEdit("token")
        edit.edit_id = "edit-1"

        edit.update_internal_track(
            24,
            "English release notes",
            "en-US",
            localized_notes=[("de-DE", "Deutsche Versionshinweise")],
            release_name="V.1.4.0-2",
        )

        _, kwargs = http_json.call_args
        payload = json.loads(kwargs["data"])
        self.assertEqual(payload["track"], "internal")
        self.assertEqual(payload["releases"][0]["name"], "V.1.4.0-2")
        self.assertEqual(payload["releases"][0]["status"], "completed")
        self.assertEqual(payload["releases"][0]["versionCodes"], ["24"])
        self.assertEqual(
            payload["releases"][0]["releaseNotes"],
            [
                {"language": "en-US", "text": "English release notes"},
                {"language": "de-DE", "text": "Deutsche Versionshinweise"},
            ],
        )

    @mock.patch("tools.play_publisher._http_json")
    def test_commit_refuses_to_cancel_an_existing_review(self, http_json: mock.Mock) -> None:
        edit = play_publisher.PlayEdit("token")
        edit.edit_id = "edit-1"

        edit.commit()

        url = http_json.call_args.args[0]
        self.assertIn("changesInReviewBehavior=ERROR_IF_IN_REVIEW", url)
        self.assertTrue(edit.committed)


if __name__ == "__main__":
    unittest.main()
