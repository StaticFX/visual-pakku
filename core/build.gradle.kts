plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-library`
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // Pakku is an implementation detail of core: the UI must never see its types.
    implementation(libs.pakku.core)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

// The app version, readable at runtime (AppVersion.current).
val generateVersion by tasks.registering {
    val version = project.version.toString()
    val out = layout.buildDirectory.dir("generated/version")
    inputs.property("version", version)
    outputs.dir(out)
    doLast { out.get().file("dev/visualpakku/core/version.properties").asFile.apply { parentFile.mkdirs(); writeText("version=$version\n") } }
}
sourceSets.main { resources.srcDir(generateVersion) }

tasks.test {
    useJUnitPlatform()
}
