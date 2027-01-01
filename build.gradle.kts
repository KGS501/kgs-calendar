plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.multiplatform.library) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

// A test run that is out of memory ends at once and leaves a snapshot of its memory in the module's
// build/heap-dumps. Left alone it can hang until CI's time limit, with nothing to find the cause in.
subprojects {
    tasks.withType<Test>().configureEach {
        // Java doesn't create the folder itself. Its path is relative so that build caches stay shareable.
        val heapDumps = workingDir.resolve("build/heap-dumps")
        doFirst { heapDumps.mkdirs() }
        jvmArgs(
            "-XX:+HeapDumpOnOutOfMemoryError",
            "-XX:HeapDumpPath=build/heap-dumps",
            "-XX:+ExitOnOutOfMemoryError",
        )
    }
}
