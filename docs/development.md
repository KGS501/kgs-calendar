# Development

KGS Calendar for Android, iPhone, iPad and Windows is built from the same Kotlin code with Compose
Multiplatform. This page covers how the apps are put together, how to build and test them, and how
they are released. The project overview is in the [README](../README.md).

## Testing versions

Build the Android and Windows previews from the same pushed commit. Record its full SHA
with both uploads and verify the checked-out SHA on each machine before packaging.
Increment the suffix of `kgsAppVersion` in `gradle.properties` once per new testing iteration,
for example from `V.2.1.0-1` to `V.2.1.0-2`. Both packages use this value.
Increment Android's version code as well. Use the complete preview name in Play Console.
The release highlights always show the full base version, e.g. `V.2.1.0`. Remove the suffix
from `kgsAppVersion` when building for production.

## Windows app

The Windows app (`:desktopApp`) runs the same screens, view models, sync and database as the
Android and iOS apps, built from the same Kotlin code with Compose Multiplatform. `:core:shared`
and `:shared:ui` have a desktop (JVM) target for it; their `jvmMain` folders hold the Windows
parts:

- Passwords are encrypted with Windows' data protection (DPAPI) for the signed-in user.
- Reminders appear while the app runs. Closing the window keeps it in the notification area
  (Settings → General can turn that off); quit it from the tray icon's menu.
- Settings → General can open the app when Windows starts. That is Windows' own startup entry for
  the user, so it also appears in Windows' Settings → Apps → Startup and follows changes made there.
- The data lives in `%LOCALAPPDATA%\KGS501\KGS Calendar`, apart from the program folder, so
  installing an update keeps it. Previews before V.2.0.0 kept it in the program folder.
- The official way to get it is the Microsoft Store, built with `packageMsix`; see
  [docs/microsoft-store/README.md](microsoft-store/README.md). The `.msi` stays available on
  GitHub. A Store app can't write to the registry's startup list or its own folder, so it uses a
  startup task and keeps its data in its package.
- The packaged app brings a Java 25 runtime and a start cache (`kgs-calendar.aot`, `StartCache` in
  `desktopApp/build.gradle.kts`): its classes, ready to use, and which of its code is busy, so that
  it starts sooner and its first animations already run smoothly. Java fills it while
  `createDistributable` goes through the app once by itself (`TrainingRun`, about a minute, in a
  window of its own with made-up items). New screens that should be quick from the first use belong
  in there. It fails the build when something covers the calendar or its items can't be found.
- Frames are drawn in step with the monitor by `FramePacer`, in place of Skiko's own way, which
  stalls with some graphics drivers. It uses parts of Skiko that aren't public; `FramePacerTest`
  fails when an update of Compose changes them. While the monitor is off or doesn't tell when it
  shows a picture, 60 frames a second are drawn.
- Running the installer while the app is open closes it and starts the new version afterwards.
  Windows only installs over a lower version, so every build handed out needs a higher
  `kgsAppVersion` in `gradle.properties` (V.2.1.0-2 is installer version 2.1.3, V.2.1.0 is 2.1.99).

Windows at least 760 dp wide get the desktop layout (`ui/desktop`): a sidebar with the month and
the calendars, a toolbar with back/today/forward, search, views, create and tasks, a task pane
that can be pinned beside the calendar, and a desktop-only year view. The seams between sidebar,
calendar, task pane and the settings' two columns can be dragged (kept in `layout.properties`).
Cards, tasks' circles and calendars have right-click menus. Narrower windows use the phone layout.

Keyboard: Ctrl+N new event, Ctrl+Shift+N new task, Ctrl+F search, T today, Page Up/Down previous
and next range, ←/→ a day in the multi-day view (a range elsewhere), ↑/↓ a row in the month and
year views, D/W/M/Y/A day, multi-day, month, year and agenda, +/− days shown, F5 refresh,
Escape back. All but the arrows and Escape can be changed under Settings → Keyboard shortcuts.

Run it with JDK 17 from the repository root (the Android SDK is still needed to configure the
build). Use a separate profile and synthetic items for testing:

```
KGS_DESKTOP_DATA_DIR=<empty folder> KGS_DESKTOP_DEMO=1 ./gradlew :desktopApp:run
./gradlew :desktopApp:createDistributable   # portable app in desktopApp/build/compose/binaries
./gradlew :desktopApp:packageMsi            # installer; needs the WiX 3 toolset on PATH
```

Packaging (the last two, and `packageMsix`) also needs a JDK 25, which Gradle finds among the
installed ones or at `-Porg.gradle.java.installations.paths=<folder>`.

## iOS app

From V.2.0.0 the iOS app is the Android app's port: the same screens, gestures, animations, sync,
editors and settings, built from the same Kotlin code with Compose Multiplatform. It uses the
system font (SF) instead of Roboto.

- `:core:shared` (Kotlin Multiplatform) holds the data layer: Room database, CalDAV/Nextcloud and
  ICS sync, iCalendar parsing and writing, recurrence expansion, settings and reminders planning.
  All platforms share recurrence expansion and VTIMEZONE offset calculations. JVM tests check
  them against ical4j and Java time zone rules. Android and desktop use ical4j to validate
  calendars and export time zones. HTTP uses OkHttp on Android and NSURLSession on iOS.
- `:shared:ui` holds the whole UI and its view models; `androidMain`/`iosMain` provide the platform
  parts (permissions, pickers, maps, haptics, window and fold layout, file export).
- `:core:data` and `:app` keep what only Android has: the calendar provider, encrypted
  preferences, widgets, WorkManager and AlarmManager.

iOS specifics:

- Passwords are stored in the iOS Keychain for this device only.
- Reminders are local notifications with Snooze and, for tasks, Mark done. iOS keeps at most 64
  pending notifications, so the earliest reminders of the next three weeks are scheduled and
  re-planned after every sync, edit and app start.
- Changes upload right away; while the app is open it refreshes every minute, in the background
  through `BGTaskScheduler` (`com.kgs501.kgscalendar.refresh`) when iOS allows it.
- iPhone calendars (iCloud, Google, Exchange accounts of the Calendar app) come from EventKit.
- `.ics` files opened with the app (Files, Mail, the share sheet) can be imported.
- The `KgsShare` share extension creates an event from shared text, like Android's share target;
  it opens the app through the `kgscalendar://share` URL.
- Home-screen widgets are not available on iOS yet.

### Building the iOS app on macOS

Requires an Apple Silicon Mac, Xcode 26.0.x with an iOS Simulator runtime, JDK 17 and Android SDK 36
(the root build still includes the Android application). Set `JAVA_HOME` and `ANDROID_HOME`,
or configure the SDK in local, untracked `local.properties`. Open
`iosApp/KgsCalendar.xcodeproj`, select the `KgsCalendar` scheme and an iPhone simulator, and
build/run. The Xcode build phase compiles the Kotlin framework automatically through
`tools/build-apple-framework.sh`, which locates JDK 17 when `JAVA_HOME` is unset and limits
the build to one worker, two JVM processors and a 6 GiB heap (`KGS_APPLE_FRAMEWORK_HEAP` overrides it) for Native release optimization. Simulator
builds need no development team; physical devices need your own signing configuration.

Shared tests on an Apple Silicon simulator: `bash gradlew :core:shared:iosSimulatorArm64Test
:shared:ui:iosSimulatorArm64Test --max-workers=1` (one command). Intel Macs use the `iosX64`
target: build with `ARCHS=x86_64` for an Intel simulator. The `iOS device archive` job in the `CI` workflow builds an unsigned Release
archive for physical iPhone/iPad devices on an Apple Silicon macOS runner using Xcode 26.0.1.
It validates the packaged icon, privacy manifest, device support and app identity. It is a build
and packaging gate, not a visual or interaction test. Check that workflow before merging;
local Apple compilation and runtime validation remain unavailable on this Linux machine.
Linux cannot run Apple's iOS Simulator; installing another Android emulator does not solve this.

### TestFlight development builds

The [TestFlight workflow](../.github/workflows/testflight.yml) uploads the **KGS Calendar**
iOS app for internal testing on iPhone and iPad. The app record and bundle IDs `com.kgs501.kgscalendar` and `com.kgs501.kgscalendar.share` (share extension) are also used for
the eventual App Store release. Uploads use standard App Store Connect distribution, so a
tested release candidate can later be submitted to App Review. This workflow only distributes
to the internal tester group; it does not submit for review or publish an App Store release.
Builds are manually triggered from `main` via **Actions → TestFlight →
Run workflow**; PRs and ordinary pushes do not trigger signing or uploads. The workflow assigns
build numbers from its run number and attempt, verifies API and uploader access before compiling, exports
the signed IPA with Xcode and uploads it with Apple's `altool` on macOS, then checks Apple's processing
and internal tester availability on Linux. If Apple processing times out, rerun only the failed
availability job to avoid rebuilding or uploading again.

One-time account setup requires an Apple Developer membership and an App Store Connect **team**
API key with Admin access, including its Key ID, Issuer ID and downloaded `.p8` file. Keep the key
and signing files outside the repository. With Python 3.12+ and
`python3 -m pip install -r tools/ios/requirements.txt`, set `ASC_KEY_PATH`, `ASC_KEY_ID` and
`ASC_ISSUER_ID`, then:

1. Run `python3 tools/ios/app_store.py register-bundle` to register
   `com.kgs501.kgscalendar` and the share extension's `com.kgs501.kgscalendar.share`.
2. Create an iOS app record in [App Store Connect](https://appstoreconnect.apple.com/apps) using
   that bundle ID, the name **KGS Calendar**, English (U.S.), and SKU
   `kgs-calendar-ios`. Apple's public API cannot create the initial app record.
3. Run `python3 tools/ios/app_store.py prepare-signing --directory /private/path/kgs-signing`.
   This creates one distribution certificate and App Store provisioning profiles for the app and
   its share extension (`profile.mobileprovision`, `share-profile.mobileprovision`), and reuses
   that identity on subsequent runs; rerunning it on an existing setup only adds what is missing. It does not revoke existing certificates. The directory
   contains the private key, encrypted `.p12`, password, profile and non-secret signing metadata.
4. Run `python3 tools/ios/app_store.py configure-testflight --email your-apple-account-email`.
   The email must belong to an eligible App Store Connect user with access to this app. If
   omitted, the unique account holder is selected. This creates/reuses the internal
   **KGS iOS Development** group and adds that user as a tester.
5. Create a GitHub environment named `testflight`, restrict deployments to `main`, and configure:

   | Environment variables | Value |
   | --- | --- |
   | `ASC_KEY_ID`, `ASC_ISSUER_ID` | From the App Store Connect team key page |
   | `APPLE_TEAM_ID` | `team_id` from the signing directory's `signing.json` |
   | `ASC_APP_ID`, `TESTFLIGHT_GROUP_ID` | `app_id`, `group_id` from tester setup |

   | Environment secrets | Value |
   | --- | --- |
   | `ASC_PRIVATE_KEY` | Contents of the `.p8` file |
   | `APPLE_DISTRIBUTION_P12_BASE64` | Base64-encoded `distribution.p12` |
   | `APPLE_P12_PASSWORD` | Contents of `p12-password` |
   | `APPLE_PROFILE_BASE64` | Base64-encoded `profile.mobileprovision` |
   | `APPLE_SHARE_PROFILE_BASE64` | Optional: base64-encoded `share-profile.mobileprovision`. Without it the upload creates or reuses the share extension's profile through the API key. |

Pass secret values via GitHub's encrypted secret UI or CLI standard input, not command-line
arguments, commits or logs. Signing uses a temporary macOS keychain and removes signing files
after the job. Only failure logs are retained as artifacts. Renew expired certificates/profiles
before future uploads and update the environment secrets together.

After successful delivery, accept Apple's invitation on the iPad and install the build in
[TestFlight](https://testflight.apple.com/). Internal builds are available for 90 days and do not
require an external beta review. Tooling tests can run without Apple credentials or Xcode:
`python3 -m unittest discover -s tools/ios -p 'test_*.py' -v`.

## Continuous integration

The [CI workflow](../.github/workflows/ci.yml) runs on pull requests and pushes to `main`.
Every run tests the selector, verification commands, and Play and Microsoft Store tools on
Linux. The [selector](../tools/ci/select_builds.py) checks the complete Git diff before
scheduling additional work.

| Changed files | Additional checks |
| --- | --- |
| App or data unit tests | Only that module’s debug unit tests |
| Android instrumented tests | Build the debug and test APKs and run the device smoke suite |
| Room schema history | Data unit tests and the device suite |
| App production code | App unit tests, device suite, minified release and lint |
| Data production code | Same as the app, plus data unit tests |
| Common production code or either shared Android strings file | All platforms, including desktop compilation, shared tests, metadata and the unsigned iOS archive |
| Shared test sources | Their JVM or Android host suite, both for common UI tests |
| Desktop or JVM production code | Desktop compilation and affected JVM suites |
| Swift, Xcode, Apple Kotlin sources or archive tooling | iOS Release device archive, packaging validation and Apple tooling tests |
| Standalone Apple publishing scripts, Apple tooling tests or the App Store listing JSON | Apple tooling tests on Linux |
| Gradle scripts, CI selector, main workflow or unknown paths | All platforms |
| Documentation, logos and known standalone tools | No platform jobs |

Mixed changes run the union. Renames include both paths, pushes include the whole push and
an unavailable diff runs all builds. Update [the selector tests](../tools/ci/test_select_builds.py)
when build inputs change. Require **CI result** in branch protection. It checks every selected
job and accepts intentional skips. Use **Actions → CI → Run workflow** to force `all`,
`android`, `shared` or `ios`. Superseded runs are cancelled.

### Reproduce checks locally

Use JDK 17 and Android SDK 36. Run these commands from the repository root.

| Command | Scope |
| --- | --- |
| `bash tools/verify-port.sh` | Both groups below, including the debug APK |
| `bash tools/verify-port.sh --android-only` | App and data unit tests, debug APK |
| `bash tools/verify-port.sh --shared-only` | Core and UI JVM tests, Android UI host tests, common metadata, desktop compilation |
| `bash tools/verify-port.sh --release-only` | Unsigned minified release and lint |
| `bash tools/verify-port.sh --integration-only` | Room upgrades, incoming intents, reminder launches, editor recreation and the day widget's list on a connected device or emulator |
| `bash gradlew :app:connectedDebugAndroidTest` | Full app device suite, including gestures and background sync |
| `python3 -m unittest discover -s tools/ci -p 'test_*.py' -v` | Selector and command tests without an SDK |

The verification script defaults to one Gradle worker. Set `KGS_GRADLE_WORKERS=2` to match
the CI host and integration jobs. The connected suites share a device and run in sequence.
CI builds the debug APK in the device job. Live server tests are opt-in and use a
[disposable Nextcloud instance](nextcloud-testing.md).

A test run that is out of memory ends at once and leaves a snapshot of its memory in the module's
`build/heap-dumps`, which opens in VisualVM or Eclipse's Memory Analyzer. CI uploads it as
`test-memory-snapshots` and keeps it for 14 days.
