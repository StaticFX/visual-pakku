// The public API Studio modules are written against: built-in modules and third-party module jars.
// Kotlin, Compose and coroutines come from the app at runtime: modules declare them compileOnly
// (at most the versions here), and bundle nothing of them.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    `java-library`
    `maven-publish`
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(compose.runtime)
    api(compose.foundation)
    api(compose.material3)
    api(libs.kotlinx.coroutines.core)
}

java {
    withSourcesJar()
}

publishing {
    publications {
        create<MavenPublication>("studioApi") {
            groupId = "dev.visualpakku"
            artifactId = "studio-api"
            from(components["java"])
        }
    }
}
