plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

kotlin {
    jvmToolchain(21)
    if (findProject(":mochy-api") == null) {
        sourceSets.named("main") {
            kotlin.srcDir("src/v4/kotlin")
        }
        sourceSets.named("test") {
            kotlin.srcDir("src/testV4/kotlin")
        }
    }
}

dependencies {
    if (findProject(":mochy-api") != null) {
        api(project(":mochy-api"))
    } else {
        api("com.github.realidkroo.mochypck:api:main-SNAPSHOT")
    }
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}
