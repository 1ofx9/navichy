plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

val mochy = rootProject.file(providers.gradleProperty("mochyDir").get())

kotlin {
    jvmToolchain(21)
    sourceSets.named("main") {
        kotlin.srcDir(mochy.resolve("modules/api/src/main/kotlin"))
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
}
