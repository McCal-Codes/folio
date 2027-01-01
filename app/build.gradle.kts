import java.io.ByteArrayOutputStream
import java.time.OffsetDateTime
import javax.inject.Inject
import org.gradle.process.ExecOperations
import com.android.build.api.variant.BuildConfigField

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

val releaseSigningVariables = listOf(
    "FOLIO_RELEASE_STORE_FILE",
    "FOLIO_RELEASE_STORE_PASSWORD",
    "FOLIO_RELEASE_KEY_ALIAS",
    "FOLIO_RELEASE_KEY_PASSWORD",
)
val releaseSigningValues = releaseSigningVariables.associateWith { name ->
    System.getenv(name)?.takeIf { it.isNotBlank() }
}
val suppliedReleaseSigningVariables = releaseSigningValues.filterValues { it != null }.keys
check(suppliedReleaseSigningVariables.isEmpty() || suppliedReleaseSigningVariables.size == releaseSigningVariables.size) {
    val missing = releaseSigningVariables.filterNot(suppliedReleaseSigningVariables::contains)
    "Release signing is only configured when all four FOLIO_RELEASE_* variables are set. Missing: ${missing.joinToString()}"
}

val releaseStoreFile = releaseSigningValues["FOLIO_RELEASE_STORE_FILE"]?.let { configuredPath ->
    rootProject.file(configuredPath).canonicalFile.also { storeFile ->
        val repositoryRoot = rootProject.projectDir.canonicalFile.toPath()
        check(!storeFile.toPath().startsWith(repositoryRoot)) {
            "FOLIO_RELEASE_STORE_FILE must point outside the repository."
        }
        check(storeFile.isFile && storeFile.canRead()) {
            "FOLIO_RELEASE_STORE_FILE does not point to a readable file."
        }
    }
}

val folioVersion = "0.7.0"

/** versionCode = (MAJOR * 10000 + MINOR * 100 + PATCH) * 10 + HOTFIX (REL-12); a pre-release and build metadata don't count. */
fun folioVersionCode(name: String): Int = name.substringBefore('+').substringBefore('-').split('.').map(String::toInt).let { parts ->
    require(parts.size in 3..4) { "a Folio version needs MAJOR.MINOR.PATCH, and may add .HOTFIX: was $name" }
    val hotfix = parts.getOrElse(3) { 0 }
    // 9 is reserved for a rollback build (REL-34), so a hotfix runs 1 to 8.
    require(hotfix in 1..8 || parts.size == 3) { "the hotfix digit runs 1 to 8: was $name" }
    (parts[0] * 10000 + parts[1] * 100 + parts[2]) * 10 + hotfix
}

/** One line of git output, or null when git is missing or the command fails. providers.exec keeps the configuration cache honest. */
fun gitLine(vararg args: String): String? = runCatching {
    val run = providers.exec { commandLine(listOf("git") + args); workingDir = rootDir; isIgnoreExitValue = true }
    if (run.result.get().exitValue == 0) run.standardOutput.asText.get().trim().takeIf { it.isNotEmpty() } else null
}.getOrNull()

/**
 * The build number (REL-11): the commits on HEAD, the same number Folio Dev's New build page shows. Null in a shallow clone
 * (the count would be wrong) or without git, and then no build shows one.
 */
val folioBuildNumber: Int? = if (gitLine("rev-parse", "--is-shallow-repository") != "false") null
    else gitLine("rev-list", "--count", "HEAD")?.toIntOrNull()

/**
 * The version Folio Dev is working toward (REL-11). folioVersion until its tag exists and HEAD has moved past it; then the next
 * beta of a beta, or the first beta of the version CHANGELOG.md holds as Unreleased (patch + 1 when it holds none).
 */
val folioDevVersion: String = run {
    val tag = gitLine("rev-parse", "-q", "--verify", "refs/tags/v$folioVersion^{commit}")
    if (tag == null || tag == gitLine("rev-parse", "HEAD")) return@run folioVersion
    Regex("""^(.*-beta\.)(\d+)$""").matchEntire(folioVersion)?.let { return@run it.groupValues[1] + (it.groupValues[2].toInt() + 1) }
    val core = folioVersion.substringBefore('-')
    val changelog = providers.fileContents(rootProject.layout.projectDirectory.file("CHANGELOG.md")).asText.getOrElse("")
    val unreleased = Regex("""^## \[(\d+\.\d+\.\d+(?:\.\d+)?)[^\]]*] - Unreleased""", RegexOption.MULTILINE).find(changelog)?.groupValues?.get(1)
    val next = unreleased?.takeIf { folioVersionCode(it) > folioVersionCode(core) }
        ?: core.split('.').let { "${it[0]}.${it[1]}.${it[2].toInt() + 1}" }
    "$next-beta.1"
}

// True only in the last beta of a version, its release candidate (REL-49): set in that beta's bump, back to false in the
// stable's. FeatureGateTest then fails while a gate for the version is still shut, before the stable bump rather than in it.
val folioReleaseCandidate = false

/**
 * Bundles the changelog so Folio can show What's New after an update: CHANGELOG.md with the notes still waiting in
 * changelog.d/ folded into its Unreleased section (ADR 0014), so a dev build from a branch shows that branch's note
 * before anyone collects it. Same rule as `tools/changelog.py collect`, which tools/test_changelog.py pins: notes in
 * file-name order, each heading's lines straight under that heading, a missing heading added at the section's end
 * (Added, Changed, Fixed first). The tests read this generated file too, so they see what the phone sees.
 */
abstract class BundleChangelogTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val changelog: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val fragments: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun write() {
        val wanted = linkedMapOf<String, MutableList<String>>()
        fragments.files.filter { it.isFile && it.name.endsWith(".md") && it.name != "README.md" }.sortedBy { it.name }.forEach { note ->
            var heading: String? = null
            note.readText().replace("\r\n", "\n").split("\n").map { it.trimEnd() }.forEach { line ->
                if (line.startsWith("### ")) heading = line.removePrefix("### ").trim()
                else if (line.startsWith("- ")) heading?.let { wanted.getOrPut(it) { mutableListOf() } += line }
            }
        }
        val lines = changelog.get().asFile.readText().replace("\r\n", "\n").split("\n").toMutableList()
        val start = lines.indexOfFirst { Regex("""^## \[[^\]]+\] - Unreleased""").containsMatchIn(it) }
        if (start >= 0 && wanted.isNotEmpty()) {
            var end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("## ") } ?: lines.size
            val known = listOf("Added", "Changed", "Fixed")
            for (heading in known.filter { it in wanted } + wanted.keys.filter { it !in known }) {
                val bullets = wanted.getValue(heading)
                val at = (start + 1 until end).firstOrNull { lines[it].trim() == "### $heading" }
                if (at != null) {
                    lines.addAll(at + 1, bullets); end += bullets.size
                } else {
                    var tail = end
                    while (tail > start + 1 && lines[tail - 1].isBlank()) tail--
                    val block = listOf("", "### $heading") + bullets
                    lines.addAll(tail, block); end += block.size
                }
            }
        }
        outputDir.get().asFile.also { it.mkdirs() }.resolve("CHANGELOG.md").writeText(lines.joinToString("\n"))
    }
}
val bundleChangelog = tasks.register<BundleChangelogTask>("bundleChangelog") {
    changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
    fragments.from(rootProject.fileTree("changelog.d") { include("*.md") })
    outputDir.set(layout.buildDirectory.dir("generated/changelog"))
}
tasks.named("preBuild") { dependsOn(bundleChangelog) }

// Bundle Folio's own source (docs/sdk/source) so the built-in themes and tweaks are real packages, read from the same
// files the SDK documents and the tests check. One copy, not two.
// Sync, not Copy: a file removed from the source (or newly excluded) has to leave the APK as well.
val bundleFolioSource = tasks.register<Sync>("bundleFolioSource") {
    from(rootProject.file("docs/sdk/source")) {
        // The drawings and the script that rasterises them are build sources, not something the phone reads.
        exclude("README.md", "**/*.svg", "**/generate.py")
    }
    into(layout.buildDirectory.dir("generated/market/market/source"))
}
// Write the list of files beside them: an APK's assets can't be listed reliably (and Robolectric can't at all), so the
// source says what it contains instead of Folio guessing from folder names.
val indexFolioSource = tasks.register("indexFolioSource") {
    dependsOn(bundleFolioSource)
    val sourceDir = layout.buildDirectory.dir("generated/market/market/source")
    // Without this the task is "up to date" after a file is added to the source, and files.json quietly stops
    // listing everything that's actually there.
    inputs.dir(rootProject.file("docs/sdk/source")).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(sourceDir)
    doLast {
        val root = sourceDir.get().asFile
        val paths = root.walkTopDown().filter { it.isFile && it.name != "files.json" }
            .map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList()
        File(root, "files.json").writeText(paths.joinToString(",", "[", "]") { "\"" + it + "\"" })
    }
}
tasks.named("preBuild") { dependsOn(indexFolioSource) }

/**
 * Folio Dev's "welcome back" page (docs/release-0.6.9-plan.md, G4). Writes dev-build.json for the debug and fast builds only:
 * the branch, commit, time, the last commits and, if the branch has one, the steps in docs/dev-notes.md, and the changelog lines of the beta being worked on. A release build
 * never gets the file, so the page has nothing to show there. Always runs, so the commit and time are never stale.
 */
@UntrackedTask(because = "It records the commit and time of this build, so it has to run every time")
abstract class DevBuildInfoTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal abstract val repoDir: DirectoryProperty
    @get:Internal abstract val notesFile: RegularFileProperty
    @get:Internal abstract val changelogFile: RegularFileProperty
    /** The build number (folioBuildNumber), absent in a shallow clone. */
    @get:Internal abstract val buildNumber: Property<Int>
    /** Folio Dev's versionName, so tools/dev-builds.py names a kept build for the version it holds. */
    @get:Internal abstract val versionName: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    private fun git(vararg args: String): String = runCatching {
        val out = ByteArrayOutputStream()
        exec.exec { commandLine(listOf("git") + args); workingDir = repoDir.get().asFile; standardOutput = out; errorOutput = ByteArrayOutputStream(); isIgnoreExitValue = true }
        out.toString(Charsets.UTF_8).trim()
    }.getOrDefault("")

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ").replace("\t", " ") + "\""

    /**
     * The highest beta number tagged on the bullets of a changelog's top section, and one short line per bullet of that beta, in file order.
     * A line is the bold lead-in without its asterisks and trailing colon, or else the first sentence cut to about 90 characters.
     * (0, empty) when no bullet is tagged.
     */
    private fun betaLines(changelog: List<String>): Pair<Int, List<String>> {
        val tag = Regex("""<!--\s*beta\s+(\d+)\s*-->""")
        val top = changelog.dropWhile { !it.startsWith("## ") }.drop(1).takeWhile { !it.startsWith("## ") }
        val bullets = top.filter { it.startsWith("- ") }.mapNotNull { line -> tag.find(line)?.let { it.groupValues[1].toInt() to line.removePrefix("- ").replace(tag, "").trim() } }
        val beta = bullets.maxOfOrNull { it.first } ?: 0
        fun plain(t: String) = t.replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1").replace("*", "").replace("`", "").replace(Regex("""\s+"""), " ").trim()
        fun short(text: String): String {
            Regex("""^\*\*(.+?)\*\*""").find(text)?.let { return plain(it.groupValues[1]).trimEnd(':').trim() }
            val p = plain(text)
            val first = Regex("""^.*?[.!?](?=\s|$)""").find(p)?.value ?: p
            return if (first.length <= 90) first else first.take(91).substringBeforeLast(' ', first.take(90)).trimEnd(',', ';', ':', ' ')
        }
        return beta to bullets.filter { it.first == beta }.map { short(it.second) }.filter { it.isNotEmpty() }
    }

    @TaskAction fun write() {
        val (beta, betaLines) = betaLines(changelogFile.get().asFile.takeIf { it.isFile }?.readLines().orEmpty())
        val commits = git("log", "-15", "--abbrev=8", "--format=%h%x09%s").lines().filter { it.contains('\t') }.map { it.substringBefore('\t') to it.substringAfter('\t') }
        val written = notesFile.get().asFile.takeIf { it.isFile }?.readLines().orEmpty().map { it.trim() }.filter { it.startsWith("- ") }.map { it.removePrefix("- ").trim() }
        // Only the steps added since the release this build comes from, so a released version's list drops off by itself:
        // after 0.7.0 the page kept offering its 27 steps. With no tag to compare with (a shallow clone), every line shows.
        val lastRelease = git("describe", "--tags", "--abbrev=0", "--match", "v*")
        val notesPath = notesFile.get().asFile.relativeTo(repoDir.get().asFile).invariantSeparatorsPath
        val notes = if (lastRelease.isEmpty()) written else {
            val added = git("diff", "--unified=0", lastRelease, "--", notesPath).lines().filter { it.startsWith("+- ") }.map { it.removePrefix("+- ").trim() }.toSet()
            written.filter { it in added }
        }
        val json = buildString {
            append("{")
            append("\"branch\":").append(q(git("rev-parse", "--abbrev-ref", "HEAD").ifEmpty { "unknown" })).append(",")
            append("\"sha\":").append(q(git("rev-parse", "--short=8", "HEAD").ifEmpty { "unknown" })).append(",")
            append("\"build\":").append(buildNumber.getOrElse(0)).append(",")
            append("\"version\":").append(q(versionName.get())).append(",")
            append("\"dirty\":").append(git("status", "--porcelain", "--untracked-files=no").isNotEmpty()).append(",")
            append("\"builtAt\":").append(q(OffsetDateTime.now().toString())).append(",")
            append("\"commits\":[").append(commits.joinToString(",") { "{\"sha\":${q(it.first)},\"subject\":${q(it.second)}}" }).append("],")
            append("\"notes\":[").append(notes.joinToString(",") { q(it) }).append("],")
            append("\"beta\":").append(beta).append(",")
            append("\"betaLines\":[").append(betaLines.joinToString(",") { q(it) }).append("]")
            append("}")
        }
        outputDir.get().asFile.also { it.mkdirs() }.resolve("dev-build.json").writeText(json)
    }
}
val generateDevBuildInfo = tasks.register<DevBuildInfoTask>("generateDevBuildInfo") {
    repoDir.set(rootProject.layout.projectDirectory)
    folioBuildNumber?.let { buildNumber.set(it) }
    versionName.set(folioDevVersion + (folioBuildNumber?.let { "+$it" } ?: ""))
    notesFile.set(rootProject.layout.projectDirectory.file("docs/dev-notes.md"))
    // The bundled changelog, with the notes waiting in changelog.d/ folded in (ADR 0014). CHANGELOG.md alone holds none of
    // the current beta's lines, so the page showed no "In beta" list at all.
    changelogFile.set(bundleChangelog.flatMap { it.outputDir.file("CHANGELOG.md") })
    dependsOn(bundleChangelog)
    outputDir.set(layout.buildDirectory.dir("generated/devbuild"))
}
/**
 * The profile is recorded from the "fast" build ("Folio Dev", debug-signed) because the release APK can't be
 * installed over the signed Folio on a test phone, and merged into main so the release build ships it.
 */
baselineProfile {
    mergeIntoMain = true
}

/**
 * The two build types the baseline profile plugin adds get their own application id so they install beside the
 * real Folio instead of trying to replace it: the phone used for recording runs a release-signed Folio, which a
 * locally signed build of the same id can't update. A profile is a list of classes and methods, so recording it
 * under another id changes nothing about what ends up in the release APK.
 */
androidComponents {
    onVariants { variant ->
        // Only the two Folio Dev build types get dev-build.json; a release build never sees the folder. Registered through the
        // variant API so everything that reads assets (merge, lint) depends on the task that writes it.
        if (variant.buildType == "debug" || variant.buildType == "fast") {
            variant.sources.assets?.addGeneratedSourceDirectory(generateDevBuildInfo, DevBuildInfoTask::outputDir)
            // Named for the version it is working toward, with the build number as SemVer build metadata: 0.7.1-beta.1+1425
            // (REL-11). A release keeps folioVersion exactly.
            variant.outputs.forEach { output ->
                output.versionName.set(generateDevBuildInfo.flatMap { it.versionName })
                output.versionCode.set(folioVersionCode(folioDevVersion))
            }
        }
        // Every build knows its number, a release too, for Settings › Software Update: "0.7.1-beta.1 (1425)". 0 when unknown.
        variant.buildConfigFields?.put("FOLIO_BUILD", BuildConfigField("int", (folioBuildNumber ?: 0).toString(), "Commits on HEAD when built (REL-11), 0 when unknown"))
        if (variant.buildType == "nonMinifiedRelease" || variant.buildType == "benchmarkRelease") {
            variant.applicationId.set("com.mccal.folio.profile")
        }
    }
}

android {
    namespace = "com.mccal.folio"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.mccal.folio"
        minSdk = 31
        targetSdk = 36
        // Semantic version; see CHANGELOG.md and docs/adr/0007-release-trains.md.
        //   versionCode = (MAJOR * 10000 + MINOR * 100 + PATCH) * 10 + HOTFIX
        // The last digit is why a fix on top of a release can exist at all: 0.6.7 is 6070 and 0.6.7.1 is 6071, so a
        // fix never has to take the number the next feature release wanted, which is what went wrong on 23 Sep 2026.
        // A pre-release (0.7.0-beta.1) shares its release's code, and the release installs over it because
        // SoftwareUpdate.isNewer orders by the version name. Codes only ever rise, so the older formula's 607 is
        // still below this one's 6070.
        // Folio Dev (debug and fast) is renamed per variant in androidComponents above (REL-11).
        versionName = folioVersion
        versionCode = folioVersionCode(folioVersion)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseSigningValues.getValue("FOLIO_RELEASE_STORE_PASSWORD")
                keyAlias = releaseSigningValues.getValue("FOLIO_RELEASE_KEY_ALIAS")
                keyPassword = releaseSigningValues.getValue("FOLIO_RELEASE_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseStoreFile != null) signingConfig = signingConfigs.getByName("release")
            manifestPlaceholders["appLabel"] = "Folio"
        }
        // Optimized like release (R8, no debuggable JIT slowdown) but signed with the local debug key, so it
        // installs over a debug build and keeps Folio's data. Use this to judge real smoothness on the phone.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // Its own app ("Folio Dev") so test builds install next to the signed release instead of over it.
            applicationIdSuffix = ".dev"
            manifestPlaceholders["appLabel"] = "Folio Dev"
        }
        // Same app id as "fast", so one build installs over the other and Folio Dev keeps its layout and settings.
        // Only the name differs, because that is the one place you can tell them apart on the phone, and it matters:
        // a debug build is far slower, so frame numbers taken on one mean nothing next to numbers from the other.
        getByName("debug") {
            applicationIdSuffix = ".dev"
            manifestPlaceholders["appLabel"] = "Folio Debug"
            // Android's pseudolocales: en-XA (accented, about 30% longer) and ar-XB (right-to-left), so any debug build can
            // be checked for long text and mirrored layout from system settings. Debug only; release and fast never get them.
            isPseudoLocalesEnabled = true
        }
    }
    // "fast" uses release's no-op tracing/diagnostic sources.
    sourceSets {
        getByName("fast") { kotlin.directories.add("src/release/java"); kotlin.directories.add("src/dev/java"); res.directories.add("src/dev/res") }
        // Folio Dev (debug and fast builds) gets an amber icon so it's easy to tell apart from the release.
        getByName("debug") { kotlin.directories.add("src/dev/java"); res.directories.add("src/dev/res") }
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/changelog").get().asFile)
            assets.srcDir(layout.buildDirectory.dir("generated/market").get().asFile)
        }
    }
    // aidl: the one typed call Folio's Shizuku user service answers (IFolioShellService, ADR 0011). buildConfig: FOLIO_BUILD only.
    buildFeatures { compose = true; aidl = true; buildConfig = true }
    // Robolectric needs the app's resources and manifest in unit tests.
    testOptions.unitTests.isIncludeAndroidResources = true
    // Gradle's own limit is 512 MB, and over 4,000 tests keeping a pretend Android per version ran out of it.
    testOptions.unitTests.all { it.maxHeapSize = "1g" }
    // The Mockup Lab parity tests find the lab's own clone through this (MockupLab in the unit tests says more).
    providers.gradleProperty("folio.labDir").orNull?.let { lab ->
        testOptions.unitTests.all { it.systemProperty("folio.labDir", lab) }
    }
    // Page effect clips (PageEffectClipsTest) are written only when asked: -Pfolio.clipsDir=<folder>.
    providers.gradleProperty("folio.clipsDir").orNull?.let { dir ->
        testOptions.unitTests.all { it.systemProperty("folio.clipsDir", dir) }
    }
    // The UI matrix writes its PNGs only when asked: ./gradlew :app:testDebugUnitTest --tests "*UiMatrix*" -Pfolio.captureUi
    // (CI does, and uploads them). Without it Roborazzi's capture is a no-op, so the normal run stays fast.
    if (providers.gradleProperty("folio.captureUi").isPresent) {
        testOptions.unitTests.all { it.systemProperty("roborazzi.test.record", "true") }
    }
    // Android 13's per-app language picker: AGP builds locales_config.xml from the values-* folders a translation adds.
    androidResources { generateLocaleConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(project(":market"))
    baselineProfile(project(":baselineprofile"))
    implementation("androidx.window:window:1.5.1")
    // Installs the baseline profiles that Compose and AndroidX ship, so hot paths are compiled ahead of time.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // Named trace sections (PRF-13). Other AndroidX libraries already bring it; declared because Folio calls it.
    implementation("androidx.tracing:tracing:2.0.5")
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Images from sources the user added (Apache-2.0). Only coil3 core and the Compose binding: the bytes come from
    // Folio's own HTTPS client, so there is no second network stack in the APK and no second set of rules.
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    // Shizuku (Apache-2.0): the API and its provider, so a person who runs Shizuku can let Folio read one thing as the shell
    // user (ShizukuDeviceState.kt). Nothing is asked of Shizuku unless they tap the action that uses it.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814") // real org.json for StatusStyle round-trip tests
    // Renders Compose on the JVM, so a screen can be checked without a phone attached.
    testImplementation("org.robolectric:robolectric:4.17")
    // runTest, so the Market's network calls can be tested without a real dispatcher.
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
    // The UI matrix (UiMatrix.kt): Roborazzi saves each configuration as a PNG under Robolectric. Images are only written
    // when -Pfolio.captureUi is set; nothing is compared against goldens.
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
    testImplementation(platform("androidx.compose:compose-bom:2025.06.01"))
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

composeCompiler {
    // What Folio promises never changes after it's made; see the file for each type and why.
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

// Compose compiler reports, off unless asked for: `./gradlew :app:compileDebugKotlin -PcomposeReports --rerun-tasks`
// writes app/build/compose-reports/, which says which composables can skip and which classes Compose treats as
// unstable (so anything reading them redraws whenever its parent does). Nothing changes in a normal build.
if (providers.gradleProperty("composeReports").isPresent) {
    composeCompiler {
        reportsDestination = layout.buildDirectory.dir("compose-reports")
        metricsDestination = layout.buildDirectory.dir("compose-reports")
    }
}
