import contextlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

from tools.ci import select_builds as ci


class SelectionTest(unittest.TestCase):
    def test_platform_boundaries(self):
        cases = {
            "app/src/main/java/com/kgs/calendar/MainActivity.kt": {"app", "integration", "release"},
            "app/src/main/res/values/strings.xml": ci.ALL,
            "app/src/main/res/values-de/strings.xml": ci.ALL,
            "app/src/debug/Activity.kt": {"app", "integration"},
            "core/data/src/main/Repo.kt": {"app", "data", "integration", "release"},
            "core/data/schemas/Database/19.json": {"data", "integration"},
            "app/src/test/WidgetTest.kt": {"app"},
            "core/data/src/test/Test.kt": {"data"},
            "app/src/androidTest/Test.kt": {"integration"},
            "core/data/src/androidTest/Test.kt": {"integration"},
            "core/data/src/testFixtures/FakeServer.kt": {"app", "data", "integration"},
            "desktopApp/src/jvmMain/Main.kt": {"desktop"},
            "desktopApp/msix/AppxManifest.xml": {"desktop"},
            "tools/ios/test_package_app.py": {"ios_tools"},
            "docs/app-store/listing.en.json": {"ios_tools"},
            "tools/ios/package_app.py": {"ios"},
            "iosApp/KgsCalendar/ContentView.swift": {"ios"},
            "iosApp/KgsCalendar.xcodeproj/project.pbxproj": {"ios"},
            "tools/build-apple-framework.sh": {"ios"},
            "tools/ios/upload-testflight.sh": {"ios_tools"},
            "tools/verify-port.sh": ci.ANDROID | ci.SHARED,
        }
        for path, expected in cases.items():
            with self.subTest(path=path):
                self.assertEqual(ci.select_builds([path]), expected)

    def test_shared_source_sets(self):
        cases = {
            "commonMain": ci.ALL,
            "jvmCommonMain": ci.ANDROID | ci.JVM,
            "androidMain": ci.ANDROID,
            "iosMain": {"ios"},
            "appleMain": {"ios"},
            "nativeMain": {"ios"},
            "iosArm64Main": {"ios"},
            "iosSimulatorArm64Main": {"ios"},
            "futureMain": ci.ALL,
        }
        for module in ci.SHARED_MODULES:
            for source, expected in cases.items():
                with self.subTest(module=module, source=source):
                    self.assertEqual(ci.select_builds([f"{module}src/{source}/Example.kt"]), expected)

    def test_only_the_affected_test_suites_run(self):
        for source, expected in {
            "core/shared/src/jvmMain": {"core", "ui", "desktop"},
            "shared/ui/src/jvmMain": {"ui", "desktop"},
            "core/shared/src/androidHostTest": ci.ALL,
            "core/shared/src/commonTest": {"core"},
            "core/shared/src/jvmTest": {"core"},
            "shared/ui/src/commonTest": {"ui", "host"},
            "shared/ui/src/androidHostTest": {"host"},
            "shared/ui/src/jvmTest": {"ui"},
        }.items():
            with self.subTest(source=source):
                self.assertEqual(ci.select_builds([f"{source}/Example.kt"]), expected)

    def test_all_build_configuration_including_android_modules_runs_both_platforms(self):
        for path in ["build.gradle.kts", "settings.gradle.kts", "gradle.properties",
                     "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.jar", "gradlew",
                     "gradlew.bat", "app/build.gradle.kts", "core/data/build.gradle.kts",
                     "core/shared/build.gradle.kts", "shared/ui/build.gradle.kts", "desktopApp/build.gradle.kts",
                     ".github/workflows/ci.yml", "tools/ci/select_builds.py"]:
            with self.subTest(path=path):
                self.assertEqual(ci.select_builds([path]), ci.ALL)

    def test_non_build_changes_need_no_platform_runner(self):
        self.assertEqual(ci.select_builds([
            "docs/testing.md", "logo/logo.png", "favicon.svg", "tools/play_publisher.py",
            "tools/microsoft_store.py", "tools/generate_microsoft_store_images.py",
            ".github/workflows/windows-store.yml", ".github/workflows/windows-flight-status.yml",
        ]), set())

    def test_unknown_paths_run_everything(self):
        self.assertEqual(ci.select_builds(["new-module/src/new.kt"]), ci.ALL)
        self.assertEqual(ci.select_builds(["tools/new-build-helper.py"]), ci.ALL)

    def test_mixed_changes_are_unioned(self):
        self.assertEqual(ci.select_builds(["README.md", "app/src/main/Test.kt",
                                           "iosApp/App.swift"]), ci.APP | {"ios"})
        self.assertEqual(ci.select_builds(["tools/ios/test_package_app.py", "iosApp/App.swift"]), {"ios"})
        self.assertEqual(ci.select_builds(["app/src/test/A.kt", "core/data/src/androidTest/B.kt"]),
                         {"app", "integration"})

    def test_empty_diff_runs_no_build(self):
        self.assertEqual(ci.select_builds([]), set())

    def test_manual_dispatch_does_not_need_a_diff(self):
        with mock.patch.object(ci, "changed_paths", side_effect=AssertionError("Should not diff")):
            for target, expected in [("all", ci.ALL), ("android", ci.ANDROID),
                                     ("shared", ci.SHARED), ("ios", {"ios"})]:
                self.assertEqual(ci.select_event("workflow_dispatch", "", "", target), expected)

    @mock.patch("builtins.print")
    def test_unavailable_diff_runs_everything(self, log):
        with mock.patch.object(ci, "changed_paths", side_effect=subprocess.CalledProcessError(1, "git")):
            self.assertEqual(ci.select_event("pull_request", "a" * 40, "b" * 40), ci.ALL)
        self.assertEqual(ci.select_event("push", "0" * 40, "a" * 40), ci.ALL)
        self.assertEqual(ci.select_event("merge_group", "", ""), ci.ALL)
        self.assertEqual(log.call_count, 2)

    @mock.patch("builtins.print")
    def test_invalid_revisions_are_not_passed_to_git(self, log):
        with mock.patch.object(ci.subprocess, "run") as run:
            self.assertEqual(ci.select_event("push", "--output=/tmp/file", "b" * 40), ci.ALL)
            run.assert_not_called()
        log.assert_called_once()

    def test_github_outputs_and_summary(self):
        with tempfile.TemporaryDirectory() as directory:
            output, summary = Path(directory) / "output", Path(directory) / "summary"
            with mock.patch.dict(os.environ, {
                "GITHUB_EVENT_NAME": "workflow_dispatch", "GITHUB_SHA": "a" * 40,
                "CI_TARGET": "ios", "GITHUB_OUTPUT": str(output), "GITHUB_STEP_SUMMARY": str(summary),
            }):
                ci.main()
            self.assertEqual(output.read_text(), "checks=\nintegration=false\nrelease=false\nios=true\nios_tools=false\n")
            self.assertIn("Selected builds: ios", summary.read_text())

    def test_github_outputs_split_host_checks_from_platform_jobs(self):
        cases = [
            (["app/src/androidTest/Test.kt"], "", {"integration"}),
            (["tools/ios/app_store_release.py"], "", {"ios_tools"}),
            (["core/data/src/main/Repo.kt", "shared/ui/src/jvmTest/Test.kt"],
             "app data ui", {"release", "integration"}),
            (["build.gradle.kts"], "app core data desktop host metadata ui", {"integration", "release", "ios"}),
            (["README.md"], "", set()),
        ]
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "output"
            for paths, checks, jobs in cases:
                output.write_text("")
                with self.subTest(paths=paths), mock.patch.object(ci, "changed_paths", return_value=paths), \
                        mock.patch.dict(os.environ, {"GITHUB_EVENT_NAME": "push", "GITHUB_SHA": "a" * 40,
                                                     "GITHUB_OUTPUT": str(output)}, clear=True):
                    ci.main()
                    result = dict(line.split("=", 1) for line in output.read_text().splitlines())
                    self.assertEqual(result.pop("checks"), checks)
                    self.assertEqual(result, {job: str(job in jobs).lower()
                                              for job in ("integration", "release", "ios", "ios_tools")})


class GitDiffTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.git("init", "-q", "-b", "main")
        self.git("config", "user.name", "CI Test")
        self.git("config", "user.email", "ci@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.write("README.md")
        self.commit()

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.root), *args], stderr=subprocess.PIPE).decode().strip()

    def write(self, path, content="test\n"):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content)

    def commit(self):
        self.git("add", ".")
        self.git("commit", "-qm", "test snapshot")
        return self.git("rev-parse", "HEAD")

    def paths(self, base, head):
        with contextlib.chdir(self.root):
            return ci.changed_paths(base, head)

    def test_whole_push_includes_earlier_commits_and_more_than_300_files(self):
        base = self.git("rev-parse", "HEAD")
        self.write("app/src/main/Changed.kt")
        self.commit()
        for i in range(310):
            self.write(f"docs/page-{i}.md")
        head = self.commit()
        paths = self.paths(base, head)
        self.assertEqual(len(paths), 311)
        self.assertEqual(ci.select_builds(paths), ci.APP)

    def test_rename_to_docs_preserves_the_removed_source_path(self):
        self.write("app/src/main/Old.kt")
        base = self.commit()
        (self.root / "docs").mkdir()
        self.git("mv", "app/src/main/Old.kt", "docs/Old.kt")
        head = self.commit()
        self.assertEqual(set(self.paths(base, head)), {"app/src/main/Old.kt", "docs/Old.kt"})
        self.assertEqual(ci.select_builds(self.paths(base, head)), ci.APP)

    def test_deleted_and_unusual_filenames_are_preserved(self):
        path = "iosApp/Space and\nnewline.swift"
        self.write(path)
        base = self.commit()
        (self.root / path).unlink()
        head = self.commit()
        self.assertEqual(self.paths(base, head), [path])
        self.assertEqual(ci.select_builds(self.paths(base, head)), {"ios"})

    def test_pr_merge_compares_against_current_base_not_stale_branch_point(self):
        self.git("checkout", "-qb", "feature")
        self.write("app/src/main/Changed.kt")
        self.commit()
        self.git("checkout", "-q", "main")
        self.write("iosApp/Unrelated.swift")
        base = self.commit()
        self.git("merge", "--no-ff", "-m", "PR merge", "feature")
        head = self.git("rev-parse", "HEAD")
        self.assertEqual(self.paths(base, head), ["app/src/main/Changed.kt"])

    def test_shallow_checkout_fetches_only_missing_base_snapshot(self):
        base = self.git("rev-parse", "HEAD")
        self.write("iosApp/Changed.swift")
        head = self.commit()
        with tempfile.TemporaryDirectory() as clone:
            subprocess.run(["git", "clone", "--quiet", "--depth=1", self.root.as_uri(), clone], check=True)
            with contextlib.chdir(clone):
                self.assertEqual(ci.changed_paths(base, head), ["iosApp/Changed.swift"])


class VerificationCommandTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        (root / "tools").mkdir()
        self.script = root / "tools/verify-port.sh"
        self.script.write_text((Path(__file__).resolve().parents[1] / "verify-port.sh").read_text())
        (root / "gradlew").write_text('printf "%s\\n" "$@"\n')

    def args(self, *selectors, checks="", workers="1"):
        return subprocess.check_output(
            ["bash", str(self.script), *selectors, "--console=plain", "-Pexample=two words"],
            env={**os.environ, "CI_CHECKS": checks, "KGS_GRADLE_WORKERS": workers},
            text=True, stderr=subprocess.PIPE,
        ).splitlines()

    def test_local_commands_and_argument_passthrough(self):
        shared = {":core:shared:jvmTest", ":shared:ui:jvmTest", ":shared:ui:testAndroidHostTest",
                  ":shared:ui:compileCommonMainKotlinMetadata", ":desktopApp:compileKotlinJvm"}
        android = {":app:assembleDebug", ":core:data:testDebugUnitTest", ":app:testDebugUnitTest"}
        for selector, tasks in [
            ([], android | shared), (["--android-only"], android), (["--shared-only"], shared),
            (["--release-only"], {":app:assembleRelease", ":app:lintRelease"}),
            (["--integration-only"], {":app:assembleDebug", ":core:data:connectedDebugAndroidTest",
                                       ":app:connectedDebugAndroidTest"}),
        ]:
            with self.subTest(selector=selector):
                args = self.args(*selector)
                self.assertEqual({arg for arg in args if arg.startswith(":")}, tasks)
                self.assertEqual("-PciSmoke" in args, selector == ["--integration-only"])
                self.assertIn("--max-workers=1", args)
                self.assertEqual(args[-2:], ["--console=plain", "-Pexample=two words"])

    def test_ci_selects_exact_tasks_and_leaves_debug_packaging_to_integration(self):
        targets = {
            "app": ":app:testDebugUnitTest", "data": ":core:data:testDebugUnitTest",
            "core": ":core:shared:jvmTest", "ui": ":shared:ui:jvmTest",
            "host": ":shared:ui:testAndroidHostTest", "metadata": ":shared:ui:compileCommonMainKotlinMetadata",
            "desktop": ":desktopApp:compileKotlinJvm",
        }
        self.assertEqual(targets.keys(), ci.LINUX)
        for group, task in targets.items():
            with self.subTest(group=group):
                args = self.args("--ci", checks=group, workers="2")
                self.assertIn("--max-workers=2", args)
                self.assertEqual([arg for arg in args if arg.startswith(":")], [task])

    def test_missing_and_unknown_ci_groups_fail_closed(self):
        for group in ("", "   ", "app typo"):
            with self.subTest(group=group), self.assertRaises(subprocess.CalledProcessError):
                self.args("--ci", checks=group)


if __name__ == "__main__":
    unittest.main()
