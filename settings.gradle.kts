pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "visual-pakku"

include(":core")
include(":desktop")
include(":studio-api")

// Pakku is consumed from source via a composite build (it is only published to GitHub Packages,
// which requires a token). The publication's artifactId differs from the project name, so we
// declare the substitution explicitly.
includeBuild("pakku") {
    dependencySubstitution {
        substitute(module("teksturepako.pakku:pakku-core")).using(project(":pakku-core"))
    }
}
