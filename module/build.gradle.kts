plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

val mochyDirProp = providers.gradleProperty("mochyDir").orNull
val hasV4Api = findProject(":mochy-api") == null ||
    mochyDirProp?.let { rootProject.file(it).resolve("modules/api/src/main/kotlin/com/mochyy/mochymusic/module/ByosInterfaces.kt").isFile } == true

kotlin {
    jvmToolchain(21)
    if (hasV4Api) {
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
