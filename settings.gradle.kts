@file:Suppress("UnstableApiUsage")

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
        maven("https://jitpack.io")
    }
}

rootProject.name = "navichy"

val mochyDir = providers.gradleProperty("mochyDir").orNull?.let(::file)
if (mochyDir != null && File(mochyDir, "modules/bridge").isDirectory) {
    include(":mochy-api")
    include(":mochy-bridge")
}

include(":module")
include(":app")
