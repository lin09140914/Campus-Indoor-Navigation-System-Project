pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "CampusIndoorNavigation"
include(":app")
include(":sensor-team")
include(":fingerprint-localization")
project(":fingerprint-localization").projectDir = file("sensor-team/fingerprint-localization")
