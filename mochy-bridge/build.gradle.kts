plugins {
    kotlin("jvm")
}

val mochy = rootProject.file(providers.gradleProperty("mochyDir").get())

kotlin {
    jvmToolchain(21)
    sourceSets.named("main") {
        kotlin.srcDir(mochy.resolve("modules/bridge/src/main/kotlin"))
    }
}

dependencies {
    implementation(project(":mochy-api"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}
