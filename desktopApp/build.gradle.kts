import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.Properties
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractCheckNativeDistributionRuntime
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJvmToolOperationTask

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Every testing build increments the visible suffix. Production drops it.
val appVersionName = providers.gradleProperty("kgsAppVersion").get()

// Windows needs MAJOR.MINOR.BUILD: V.x.y.z-n becomes x.y.(z*100+n), and the final V.x.y.z takes the
// last slot, x.y.(z*100+99), above all its previews. The first two 2.1.0 flights both displayed -1,
// so the 2.1.0 previews are one higher (V.2.1.0-5 is 2.1.6) until V.2.1.0. windows-versions.txt
// lists every version Windows already has.
val installerVersion: String = run {
    val match = Regex("""V\.(\d+)\.(\d+)\.(\d+)(?:-(\d+))?""").matchEntire(appVersionName)
        ?: error("Unexpected version name $appVersionName")
    val (major, minor, patch, build) = match.destructured
    val offset = if (appVersionName.startsWith("V.2.1.0-")) 1 else 0
    val rebuild = if (build.isEmpty()) 99 else (build.toInt() + offset).also {
        check(it in 1..98) { "Preview exceeds the available installer version range" }
    }
    "$major.$minor.${patch.toInt() * 100 + rebuild}"
}

kotlin {
    jvm()
    jvmToolchain(libs.versions.jvmTarget.get().toInt())

    sourceSets {
        jvmMain.dependencies {
            implementation(project(":shared:ui"))
            implementation(compose.desktop.currentOs)
            implementation(libs.jna.platform)
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.kgs.calendar.desktop.MainKt"
        jvmArgs += listOf("-Dkgs.version=$appVersionName", "-Xss2m")
        // Without this, Java's hidden toolkit window starts Java's own shutdown when Windows asks to end the
        // session and then never answers, so Windows says the app keeps it from shutting down. With it that
        // window just agrees, and SessionEnd saves and ends the app.
        jvmArgs += "-Xrs"
        // Development runs: `KGS_DESKTOP_DATA_DIR=<folder> KGS_DESKTOP_DEMO=1 gradlew :desktopApp:run`.
        System.getenv("KGS_DESKTOP_DATA_DIR")?.let { args += listOf("--data-dir", it) }
        if (System.getenv("KGS_DESKTOP_DEMO") == "1") args += "--demo"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "KGS Calendar"
            // Windows installers need a plain MAJOR.MINOR.BUILD version.
            packageVersion = installerVersion
            // Windows shows this as the program's name (Task Manager, "Open with").
            description = "KGS Calendar"
            vendor = "KGS501"
            copyright = "KGS501"
            // From suggestRuntimeModules, plus what is only used at runtime: TLS key exchange for
            // servers, localized month and day names, logging, JNDI for ical4j and screen readers.
            modules(
                "java.instrument", "java.sql", "jdk.unsupported", "java.logging", "java.naming",
                "java.management", "jdk.management", "jdk.crypto.ec", "jdk.localedata", "jdk.charsets",
                "jdk.accessibility",
            )
            windows {
                iconFile.set(project.file("icons/kgs_calendar.ico"))
                menu = true
                // Straight into the Start menu's list, not into a folder (jpackage's default is one called "Unknown").
                menuGroup = ""
                shortcut = true
                perUserInstall = true
                dirChooser = false
                // Keeps updates installing over the previous version; never change it (UpdateWatcher knows it too).
                upgradeUuid = "e37ae039-a4f6-46a7-a7fd-14f524e68795"
            }
        }
    }
}

val packagedApp = layout.buildDirectory.dir("compose/binaries/main/app/KGS Calendar")

// The packaged app brings its own Java, a newer one than it is built with: 25 is the first that can keep
// what it learned about the app's code (see StartCache).
val packagedJava = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
    .map { it.metadata.installationPath.asFile.absolutePath }

// After the plugin's own settings for these tasks, which it makes late.
afterEvaluate {
    tasks.withType<AbstractJvmToolOperationTask>().configureEach { javaHome.set(packagedJava) }
    tasks.withType<AbstractCheckNativeDistributionRuntime>().configureEach { jdkHome.set(packagedJava) }
}

/**
 * Java's cache for the packaged app in [image]: the app's classes, ready to use instead of read and checked
 * one by one from the jars, and how its code was used, so that the busy parts of it run at full speed
 * soon after the start instead of after a few minutes of use. Java notes both while the app goes through
 * itself once with made-up items (TrainingRun), in its own window and with its own data folder.
 *
 * Java only takes a cache whose jars it finds as they were, by their sizes and times. Windows gives the
 * files of an installed app new times, so those are left out of it. Without a cache it takes, the app
 * still runs, only slower at first: [check] makes sure of it here.
 */
class StartCache(private val image: File, private val jdkHome: File, private val work: File) {
    private val app = File(image, "app")
    private val cache = File(app, FILE)
    private val java = File(image, "runtime/bin/java.exe")
    private val launcher = File(app, "KGS Calendar.cfg").readLines()

    private fun classPath(folder: File) =
        launcher.filter { it.startsWith("app.classpath=") }.joinToString(File.pathSeparator) { it.substringAfter('=').replace("\$APPDIR", folder.path) }

    private val options = launcher.filter { it.startsWith("java-options=") && "AOTCache" !in it }
        .map { it.substringAfter('=').replace("\$APPDIR", app.path) }

    fun create() {
        work.deleteRecursively()
        work.mkdirs()
        // The runtime comes without a launcher of its own, as the app has one.
        File(jdkHome, "bin/java.exe").copyTo(java, overwrite = true)
        try {
            val notes = File(work, "training.aotconf")
            val mainClass = launcher.single { it.startsWith("app.mainclass=") }.substringAfter('=')
            run(
                "training", options + listOf("-XX:AOTMode=record", "-XX:AOTConfiguration=$notes", "-cp", classPath(app), mainClass) +
                    listOf("--data-dir", File(work, "profile").path, "--demo", "--training"),
            )
            run("assembly", options + listOf("-XX:AOTMode=create", "-XX:AOTConfiguration=$notes", "-XX:AOTCache=$cache", "-cp", classPath(app)))
            forgetFileTimes()
            check()
        } finally {
            java.delete()
        }
    }

    /** A jar in the cache: the lengths of its path and of its manifest, whether to check its time, its kind and place, its time and size, its path. */
    private fun forgetFileTimes() {
        val bytes = cache.readBytes()
        val jars = File(app.path).listFiles { file -> file.extension == "jar" }.orEmpty()
        for (jar in jars) {
            val path = jar.path.toByteArray() + 0
            var at = bytes.indexOf(path, 0)
            var found = false
            while (at >= 0) {
                val entry = at - ENTRY_BYTES
                if (entry >= 0 && bytes.long(entry) == path.size - 1L && bytes.long(entry + 40) == jar.length() && bytes[entry + 16] == 1.toByte()) {
                    bytes[entry + 16] = 0
                    found = true
                }
                at = bytes.indexOf(path, at + 1)
            }
            check(found) { "${jar.name} is not in the start cache as expected: this Java may keep it differently" }
        }
        cache.writeBytes(bytes)
    }

    /** As after an installation: in another folder, and with new times. */
    private fun check() {
        val installed = File(work, "installed").apply { mkdirs() }
        for (jar in app.listFiles { file -> file.extension == "jar" }.orEmpty()) {
            jar.copyTo(File(installed, jar.name)).setLastModified(System.currentTimeMillis() - 86_400_000L)
        }
        run("check", options + listOf("-XX:AOTMode=on", "-XX:AOTCache=$cache", "-cp", classPath(installed), "-version"))
        work.deleteRecursively()
    }

    private fun run(step: String, arguments: List<String>) {
        val log = File(work, "$step.log")
        val process = ProcessBuilder(listOf(java.path) + arguments).redirectErrorStream(true).redirectOutput(log).start()
        val ended = process.waitFor(MINUTES, TimeUnit.MINUTES)
        if (!ended) process.destroyForcibly().waitFor()
        check(ended && process.exitValue() == 0) {
            "The start cache's $step ${if (ended) "failed" else "took too long"}:\n" + log.readLines().takeLast(40).joinToString("\n") { it.take(400) }
        }
    }

    private fun ByteArray.long(at: Int): Long = (7 downTo 0).fold(0L) { value, index -> (value shl 8) or (this[at + index].toLong() and 0xFF) }

    private fun ByteArray.indexOf(part: ByteArray, from: Int): Int {
        var at = from
        while (at <= size - part.size) {
            var same = 0
            while (same < part.size && this[at + same] == part[same]) same++
            if (same == part.size) return at
            at++
        }
        return -1
    }

    companion object {
        const val FILE = "kgs-calendar.aot"
        private const val ENTRY_BYTES = 48
        private const val MINUTES = 5L
    }
}

// The Microsoft Store package: the same app as the installer's, in the Store's format. `packageMsix` needs
// makeappx and makepri from the Windows SDK: the folder WINDOWS_SDK_BIN names, or an installed SDK.
// `-PmsixTest` makes a package with a test identity, for signing with a test certificate and trying it
// out (see docs/microsoft-store.md). The Store signs the real one itself and only takes one without it.
/**
 * Windows only ever takes a higher version, and a version once used belongs to that build: refuses
 * a version listed in windows-versions.txt under another name, or an unlisted one that isn't higher
 * than every listed version.
 */
abstract class CheckWindowsVersionTask : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val versionName: Property<String>
    @get:InputFile abstract val usedVersions: RegularFileProperty

    @TaskAction
    fun check() {
        val used = usedVersions.get().asFile.readLines()
            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
            .map { line -> line.split(Regex("""\s+""")).let { it[0] to it[1] } }
        fun parts(value: String) = value.split('.').map { it.toInt() }
        val byVersion = compareBy<List<Int>>({ it[0] }, { it[1] }, { it[2] })
        val current = version.get()
        val name = versionName.get()
        val sameVersion = used.filter { it.first == current }
        if (sameVersion.isNotEmpty()) {
            if (sameVersion.none { it.second == name }) {
                throw GradleException("Windows version $current already belongs to ${sameVersion.first().second}, not $name")
            }
            return
        }
        val highest = used.maxWithOrNull(compareBy(byVersion) { parts(it.first) }) ?: return
        if (byVersion.compare(parts(current), parts(highest.first)) <= 0) {
            throw GradleException(
                "Windows version $current ($name) is not above ${highest.first} (${highest.second}), " +
                    "which Windows already has. See windows-versions.txt.",
            )
        }
    }
}

abstract class PackageMsixTask : DefaultTask() {
    @get:InputDirectory abstract val app: DirectoryProperty
    @get:InputDirectory abstract val template: DirectoryProperty
    @get:InputFile abstract val logo: RegularFileProperty
    @get:Input abstract val version: Property<String>
    @get:Input abstract val testPackage: Property<Boolean>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    /** Logo sizes in the names Windows looks for; each is the logo, centred, in that size. */
    private val logos = buildMap<String, Pair<Pair<Int, Int>, Double>> {
        for ((scale, percent) in listOf(100 to 1.0, 125 to 1.25, 150 to 1.5, 200 to 2.0, 400 to 4.0)) {
            fun add(name: String, width: Int, height: Int, fill: Double) {
                put("$name.scale-$scale.png", ((width * percent).toInt() to (height * percent).toInt()) to fill)
            }
            add("Square44x44Logo", 44, 44, 0.84)
            add("Square71x71Logo", 71, 71, 0.6)
            add("Square150x150Logo", 150, 150, 0.6)
            add("Square310x310Logo", 310, 310, 0.6)
            add("Wide310x150Logo", 310, 150, 0.6)
            add("StoreLogo", 50, 50, 0.84)
        }
        for (size in listOf(16, 20, 24, 30, 32, 36, 40, 48, 60, 64, 72, 80, 96, 256)) {
            val single = (size to size) to 0.92
            put("Square44x44Logo.targetsize-$size.png", single)
            put("Square44x44Logo.targetsize-${size}_altform-unplated.png", single)
            put("Square44x44Logo.targetsize-${size}_altform-lightunplated.png", single)
        }
    }

    @TaskAction
    fun pack() {
        val output = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val stage = File(output, "stage")
        app.get().asFile.copyRecursively(stage)
        writeLogos(File(stage, "Assets"))

        val identity = Properties().apply { File(template.get().asFile, "store-identity.properties").inputStream().use(::load) }
        val test = testPackage.get()
        val identityName = identity.getProperty("identityName") + if (test) ".Test" else ""
        val publisher = if (test) "CN=KGS501 Test" else identity.getProperty("publisher")
        File(stage, "AppxManifest.xml").writeText(
            File(template.get().asFile, "AppxManifest.xml").readText()
                .replace("@IDENTITY_NAME@", identityName)
                .replace("@PUBLISHER@", publisher)
                .replace("@PUBLISHER_DISPLAY_NAME@", identity.getProperty("publisherDisplayName"))
                .replace("@DISPLAY_NAME@", "KGS Calendar")
                .replace("@VERSION@", version.get() + ".0"),
        )

        val tools = sdkTools()
        val config = File(output, "priconfig.xml")
        run(File(tools, "makepri.exe"), "createconfig", "/cf", config.path, "/dq", "en-US_de-DE", "/pv", "10.0.0", "/o")
        run(File(tools, "makepri.exe"), "new", "/pr", stage.path, "/cf", config.path, "/of", File(stage, "resources.pri").path, "/mn", File(stage, "AppxManifest.xml").path, "/o")
        val name = "KGS-Calendar-${version.get()}.0-x64" + if (test) "-test" else ""
        run(File(tools, "makeappx.exe"), "pack", "/d", stage.path, "/p", File(output, "$name.msix").path, "/o")
        logger.lifecycle("Store package: ${File(output, "$name.msix")}")
    }

    private fun sdkTools(): File {
        val fromEnvironment = System.getenv("WINDOWS_SDK_BIN")?.let(::File)
        val installed = File("C:/Program Files (x86)/Windows Kits/10/bin").listFiles().orEmpty()
            .filter { File(it, "x64/makeappx.exe").isFile }.maxByOrNull { it.name }?.let { File(it, "x64") }
        return listOfNotNull(fromEnvironment, installed).firstOrNull { File(it, "makeappx.exe").isFile }
            ?: error("makeappx.exe not found: install the Windows SDK or set WINDOWS_SDK_BIN to its folder")
    }

    private fun run(tool: File, vararg arguments: String) {
        val process = ProcessBuilder(tool.path, *arguments).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "${tool.name} failed:\n$log" }
    }

    private fun writeLogos(assets: File) {
        assets.mkdirs()
        val source = croppedToLogo(ImageIO.read(logo.get().asFile))
        for ((name, spec) in logos) {
            val (size, fill) = spec
            val (width, height) = size
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val side = (minOf(width, height) * fill).toInt().coerceAtLeast(1)
            image.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                drawImage(scaledDown(source, side), (width - side) / 2, (height - side) / 2, null)
                dispose()
            }
            ImageIO.write(image, "png", File(assets, name))
        }
    }

    /** The drawn part of [image], centred in a square, so the logo fills the sizes above as they say. */
    private fun croppedToLogo(image: BufferedImage): BufferedImage {
        val drawn = (0 until image.height).flatMap { y -> (0 until image.width).filter { x -> (image.getRGB(x, y) ushr 24) > 20 }.map { x -> x to y } }
        val left = drawn.minOf { it.first }
        val top = drawn.minOf { it.second }
        val width = drawn.maxOf { it.first } - left + 1
        val height = drawn.maxOf { it.second } - top + 1
        val side = maxOf(width, height)
        return BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB).also { square ->
            square.createGraphics().apply {
                drawImage(image, (side - width) / 2 - left, (side - height) / 2 - top, null)
                dispose()
            }
        }
    }

    /** Halves the logo step by step, which stays smooth where one big step wouldn't. */
    private fun scaledDown(image: BufferedImage, size: Int): BufferedImage {
        fun resized(from: BufferedImage, side: Int) = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB).also { to ->
            to.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                drawImage(from, 0, 0, side, side, null)
                dispose()
            }
        }
        var current = image
        while (current.width / 2 >= size * 2) current = resized(current, current.width / 2)
        return resized(current, size)
    }
}

val checkWindowsVersion = tasks.register<CheckWindowsVersionTask>("checkWindowsVersion") {
    group = "verification"
    description = "Checks that the Windows version is new (see windows-versions.txt)."
    version.set(installerVersion)
    versionName.set(appVersionName)
    usedVersions.set(layout.projectDirectory.file("windows-versions.txt"))
}

tasks.register<PackageMsixTask>("packageMsix") {
    group = "compose desktop"
    description = "Builds the Microsoft Store package (.msix)."
    app.set(packagedApp)
    template.set(layout.projectDirectory.dir("msix"))
    logo.set(layout.projectDirectory.file("src/jvmMain/resources/kgs_logo.png"))
    version.set(installerVersion)
    testPackage.set(providers.gradleProperty("msixTest").isPresent)
    outputDir.set(layout.buildDirectory.dir("msix"))
    dependsOn("createDistributable", checkWindowsVersion)
}

// The installers carry the same version as the Store package.
tasks.matching { it.name.matches(Regex("package(Release)?(Msi|Exe)")) }.configureEach {
    dependsOn(checkWindowsVersion)
}

// The app itself gets its start cache; the installers and the Store package take it as it is then.
tasks.withType<AbstractJPackageTask>().configureEach {
    when (name) {
        "createDistributable" -> {
            freeArgs.addAll("--java-options", "-XX:AOTCache=\$APPDIR\\${StartCache.FILE}")
            val image = packagedApp
            val jdk = packagedJava
            val work = layout.buildDirectory.dir("start-cache")
            doLast { StartCache(image.get().asFile, File(jdk.get()), work.get().asFile).create() }
        }
        "packageMsi", "packageExe" -> {
            dependsOn("createDistributable")
            appImage.set(packagedApp)
        }
    }
}
