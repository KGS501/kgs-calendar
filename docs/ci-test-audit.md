# CI and test audit

The baseline is [f1a0cee](https://github.com/KGS501/kgs-calendar/commit/f1a0cee628160f9c406389e7322a2fe58d854db3).
See [development](development.md#continuous-integration) for the current commands and selection rules.

## Where the time went

Across 14 recent, non-cancelled runs of the main CI workflow, 13 ran the platform jobs.
The median iOS archive job took 30m 20s, the Linux host checks 20m 18s, the release job
8m 06s and the emulator job 7m 47s. Jobs overlap. Adding these times would overstate
the time a contributor waits.

Replaying the last 30 first-parent diffs ending at the baseline through both selectors gave
the following counts. Each comparison uses the full tree diff against the previous first
parent, including deleted paths.

| Platform job | Previous rules | Revised rules |
| --- | ---: | ---: |
| Android and shared host checks | 27 | 16 |
| Android release and lint | 27 | 15 |
| Android integration | 27 | 15 |
| iOS archive | 28 | 15 |
| Total | 109 | 61 |

This estimates scheduling only. The sample includes a cluster of publishing workflow changes.
A series of common Kotlin changes would still run every platform. These counts exclude the
selector, final status check, and separate Store workflows. The revised selector also **adds**
coverage for Android string resources used to generate shared UI code and for desktop UI JVM tests.

## Reliability and test value

- The sidebar rename test timed out on two consecutive main pushes
  ([first run](https://github.com/KGS501/kgs-calendar/actions/runs/52654203280),
  [second run](https://github.com/KGS501/kgs-calendar/actions/runs/53012537805)).
  The previous test failed twice in eight local repetitions. Waiting for the account rename and
  the removal of the sidebar override on the existing view-model subscription passed 100
  consecutive repetitions. A separate assertion checks the stored value.
- A second full run caught a 30-second timeout while deleting a local calendar. The test
  now waits for each action's coroutine scope to finish before checking the persisted flag,
  account and collection. This removes two races with DataStore and two polling loops.
- The recurrence comparison spent most of its time asking ical4j to find a leap day in a
  series that can never reach a leap year. Direct calendar expectations now cover matching
  and impossible seeds through 2028. The remaining 960 comparisons all assert their results.
  A separate spring-forward case checks the actual times before, during and after the gap.
  VTIMEZONE offsets are checked against Java zone rules. The previous reference delegated
  to the function under test.
- The app and data host suites keep the widget API-level matrix, real Room queries and
  isolated preference stores. Mocking those operations would lose the behavior under test.
  The device suite checks each exported migration step and opens a version 19 database with
  current Room code. Two shorter overlapping upgrade chains were removed.
- The full local device suite still covers scrolling and rotation. Gestures now check exact
  resulting times and view changes. The drag fixture opens at 08:00 so the timed cards are
  on screen. Search selection uses the menu row’s accessibility action while the keyboard
  closes. The Webcal test looks up the imported event by collection and verifies its UID,
  since generated resource filenames now carry a suffix.
- The foreground sync test waits for the worker started
  by its own launch and makes the next timer tick eligible after the simulated server edit.
  It retains real WorkManager retries.
- Ordinary data tests exclude the live Nextcloud classes. The [live runner](nextcloud-testing.md)
  uses the checked-in wrapper and disables test result reuse for disposable servers.
  The bulk sync case now sends 101 events to exercise two full batches and a partial one.
  A complementary offline test checks all 301 requested paths, the seven batch sizes, and
  the exact set of persisted event IDs.

## Local checks and limits

These are observations from JDK 17 on one shared Linux host. The baseline and revised
verification runs forced the test tasks to execute with existing build outputs. The revised
run used two workers, included UI JVM tests and left debug packaging to the device job.
Compilation work and CPU contention differed, so the times cannot predict a hosted run.

| Measurement | Before | After |
| --- | ---: | ---: |
| Host verification, elapsed | 3m 37s | 2m 37s |
| Recurrence and VTIMEZONE test class, JUnit time | 73.4s | 5.1s |
| Bulk sync on disposable Nextcloud 34.0.5, JUnit time | 117.0s | 48.6s |

Both host runs in the table calculated the task graph. A further run with Gradle’s
configuration cache warm and all five test tasks forced took 1m 35s. The recurrence
class took 5.9s in that run.

The full live suite took 419s and 414s of test time respectively. Other tests ran more
slowly during the second run, which overlapped local compilation. Both runs passed all
20 tests on fresh servers. The final host run passed 1,284 test executions across five
tasks. Shared UI tests execute on both supported host targets. Each repaired timeout
passed 100 consecutive isolated runs. The unsigned release build and lint passed.
On an Android 10 device, all six migrations, five app smoke tests and 15 additional
instrumented tests passed. The latter group covered Webcal, search, orientation, the
editor, agenda navigation, timeline gestures and WorkManager sync.

The macOS archive is still the largest cost for changes that affect iOS. The Windows Store
workflow builds separate test and production identities, so its two packages serve distinct
purposes. The Android UI suite still uses the older Compose test rules. Migrating those
changes coroutine scheduling and needs a full device pass.
