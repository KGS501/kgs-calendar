# Android home screen widgets

All five providers use RemoteViews. Each widget ID has one running render and at most one waiting render. A merged request retains every completion callback. A batch captures versions for the five widget kinds before loading data. Navigation, expansion and resizing also advance a version for the individual widget. The updater checks both versions before loading data, after preparing the model and just before publication. Month and Multi check the selected month again when publishing.

## Refresh and recovery

Room invalidation, settings changes and application startup feed a shared refresh coordinator. Event-only changes skip Tasks. The settings observer compares the same effective settings that each renderer reads, so a change to the sort order in Tasks updates only Tasks. The coordinator skips uninstalled providers. The first change starts a refresh immediately. During a burst, the next pass reads the latest state. The published revision advances only after the scheduled updates succeed. WorkManager retries outstanding changes. A startup refresh covers process death before Room delivered its callback.

Routine refreshes run with two slots. An interaction can enter its widget's queue without waiting for either slot. Incoming task writes and navigation commands each run in receipt order off the main thread. The task queue releases the next write as soon as the local change completes. The tapped widget gets an immediate render request while the Room observer covers the other widgets. The checkmark sends the requested checked state on Android 12 and newer. Earlier releases send a toggle. Both retain the recurrence ID.

Each refresh batch shares an immutable preferences snapshot, identical range queries and prepared calendar data. Events and tasks can load concurrently. Failed reads leave the cache so a later request can retry. Month preloading checks the selected month, next, previous, two ahead and two behind in that order. It waits for a quiet interval and stops when the screen turns off, battery saver starts or the data changes.

## Visible weeks

Month and Multi each have a slider for two, three or four weeks and a calendar button at the full-month end. A long range title fades at the trailing edge. Full month keeps the five or six row calendar. Two, three or four weeks starts at the configured first day of this week. The arrows page through consecutive ranges and Today resumes following the current week. The size is shared by widgets of the same kind. The displayed date is saved separately per widget. Compact pages query the exact visible range and skip speculative full-month preloading.

## Rendering

Tasks, Agenda and Multi share native card layouts with a 38 dp minimum label height and 4 dp between rows. Long titles and scaled fonts can expand the row. When motion is enabled, paired one-child ViewFlippers animate the whole card and its glow. The highest priority also shakes horizontally. Each of three priority levels has two timings selected by stable item identity. Unchanged signatures skip publication to avoid restarting motion. AndroidX supplies inline collections from Android 12L and a scrolling compatibility service on earlier releases.

Day uses reusable native grid slots, labels and controls on Android 12 and newer. A TextClock updates the time between renders. Its position on the timeline changes on the next widget refresh. Earlier releases retain the legacy timeline bitmap. Day compares the immutable model and sizes directly to avoid building a string for every hour and task.

Month, Multi and Day use launcher-reported dimensions. When multiple sizes are available, the provider sends narrow and wide variants to bound the combined payload. Without these sizes it uses the host's minimum width and maximum height. The foreground activity's orientation has no role in this choice.

New renders do not write Day grid PNGs. Keep the image provider for at least one release so cached launcher views can still resolve old URIs.

## Verification

Run the Android unit tests with the widget, task coordinator and sync filters.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest --tests 'com.kgs.calendar.widget.*' --tests 'com.kgs.calendar.reminder.TaskMutationCoordinatorTest' --tests 'com.kgs.calendar.sync.*'
```

Robolectric extracts native libraries for several SDKs. If the system temporary directory has a small quota, the test worker can fail to load SQLite or commit preferences. To use the build directory, pass `-I` with a local Gradle init script containing the following Groovy code.

```groovy
allprojects {
    tasks.withType(Test).configureEach {
        systemProperty 'java.io.tmpdir', temporaryDir.absolutePath
    }
}
```

The host tests write card images under `app/build/reports/widget-screenshots`. Debug builds also provide a widget named KGS Widget Spike. The debug link `kgs-widget-debug://pin` opens pin buttons for it and the production providers. The spike has synthetic tasks and never writes calendar data.

Debug logs under `KgsWidget` include task receipt-to-result time and rolling median and p95 queue-to-publication times by widget kind and cause. They end at the Android widget manager. Measure the next visible launcher frame separately. Compare one installed widget with fifteen, both cold and warm. The proposed targets are under 50 ms for checkbox feedback, 100 ms for warm month navigation, 150 ms for sorting, 300 ms for a local calendar edit and 500 ms for a cold interaction. Check for any obsolete frames during rapid edits.

On a launcher, compare both timings at each priority with the static row, scroll away and back, and check that motion resumes and taps reach the correct row. Switch light and dark mode with the calendar process stopped. Check theme overrides separately. With real widgets, edit a recurring task, rotate another app during sync, resize Multi, navigate months during an edit, and check midnight and time zone changes. Compare a recording with the previous release before signing off on motion.
