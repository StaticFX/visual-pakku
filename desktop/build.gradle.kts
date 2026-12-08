import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        // build lambdas and string templates as plain classes at compile time; by default the JVM spins
        // them up on first use, on the UI thread, which made opening a pack stall for half a second
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":studio-api"))
    implementation(libs.kotlinx.serialization.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jna.platform)
}

compose.desktop {
    application {
        mainClass = "dev.visualpakku.desktop.MainKt"
        // macOS shows the app as "java" when run unpackaged; name it like the packaged app.
        // -Xdock is a macOS-only JVM option: anywhere else the JVM refuses to start (that broke the 1.0.0 Windows build).
        // Each installer is built on its own OS, so the host decides.
        if (System.getProperty("os.name").lowercase().contains("mac")) {
            jvmArgs += listOf("-Xdock:name=Visual Pakku", "-Dapple.awt.application.name=Visual Pakku")
        }

        nativeDistributions {
            // Each is built on its own OS by the release workflow. Windows also gets an Inno Setup .exe
            // (desktop/packaging/windows), Linux an AppImage (tools/linux/make_appimage.sh).
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "Visual Pakku"
            packageVersion = project.version.toString() // from gradle.properties; jpackage requires MAJOR.MINOR.PATCH with MAJOR > 0
            description = "Visual Pakku: Minecraft modpack manager built on Pakku"
            // Bundled runtime: keep it lean but include what ktor/okhttp/jgit need.
            // Check with ./gradlew :desktop:suggestRuntimeModules after adding libraries. java.management is
            // needed by JGit's file cache: without it every clone/fetch failed in the installed app (1.0.1).
            // The --smoke-test the release workflow runs exercises JGit and TLS to catch this.
            modules(
                "java.net.http", "java.sql", "jdk.crypto.ec", "java.naming", "jdk.unsupported",
                "java.management", "java.instrument", "java.security.jgss", "jdk.charsets",
            )

            // Icons are generated from the logo grid: python3 tools/icons/make_icons.py
            macOS {
                bundleID = "dev.visualpakku.desktop"
                iconFile.set(project.file("packaging/icon.icns"))
                // Signing/notarization will be configured here later (see README).
            }
            windows {
                menuGroup = "Visual Pakku"
                iconFile.set(project.file("packaging/icon.ico"))
                // Fixed upgrade UUID so newer MSIs replace older installs.
                upgradeUuid = "8f1d6c2a-3b7e-4e55-9a51-2c7d0e4b9f13"
            }
            linux {
                iconFile.set(project.file("packaging/icon.png"))
                packageName = "visual-pakku"
                debMaintainer = "visual-pakku@users.noreply.github.com"
                menuGroup = "Game"
                appCategory = "Game"
                shortcut = true
                rpmLicenseType = "EUPL-1.2"
            }
        }
    }
}

dependencies {
    testImplementation(libs.kotlin.test)
    testImplementation(libs.pakku.core) // JGit for test repos
    // clicks in tests: find nodes by text, click them, check what shows (runComposeUiTest)
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
}

tasks.test {
    useJUnitPlatform()
    // one JVM per test class: an ImageComposeScene test (screenshots) leaves Compose's global snapshot
    // notifications broken for later runComposeUiTest tests, so state set off the UI thread never recomposes
    forkEvery = 1
    // macOS: test JVMs (GradleWorkerMain) must not show a Dock icon or take focus from other apps
    systemProperty("apple.awt.UIElement", "true")
    systemProperty("java.awt.headless", "true")
    // -PscreenshotScale=2 renders the screenshots at 2x into build/screenshots-2x (for trailers and the README)
    val shotScale = providers.gradleProperty("screenshotScale").orNull
    shotScale?.let { systemProperty("screenshotScale", it) }
    // -PscreenshotChrome=1: screens that tests render on their own get the app's rail and top bar
    providers.gradleProperty("screenshotChrome").orNull?.let { systemProperty("screenshotChrome", it) }
    systemProperty("screenshotDir", layout.buildDirectory.dir(if (shotScale == null) "screenshots" else "screenshots-${shotScale}x").get().asFile.absolutePath)
    systemProperty("coreFixturesDir", rootProject.file("core/src/test/resources/packs").absolutePath)
    systemProperty("samplesDir", rootProject.file("samples").absolutePath)
    systemProperty("readmeShotsDir", rootProject.file("docs/screenshots").absolutePath)
}
