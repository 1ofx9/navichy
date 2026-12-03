plugins {
    kotlin("jvm")
}

val mochy = rootProject.file(providers.gradleProperty("mochyDir").get())

kotlin {
    jvmToolchain(21)
    sourceSets.named("main") {
        kotlin.srcDir(mochy.resolve("modules/api/src/main/kotlin"))
    }
}
