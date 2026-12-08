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

rootProject.name = "16-Bit Den"

include(":app")
// The bsnes emulator core (GPLv3), built as its own native library. See core-bsnes/README.txt.
include(":core-bsnes")
