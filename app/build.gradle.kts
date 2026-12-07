import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import java.util.Properties

plugins {
    id("com.android.application")
}

val mochyDirProp = providers.gradleProperty("mochyDir").orNull
val mochy = mochyDirProp?.let { rootProject.file(it) }?.takeIf { it.resolve("modules/bridge").isDirectory }
val releaseKeystore = mochy?.resolve("app/keystore/release.keystore")
val mochyProperties = Properties().apply {
    mochy?.resolve("local.properties")?.takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun releaseSecret(name: String): String? = mochyProperties.getProperty(name) ?: System.getenv(name)
val hasMochyReleaseSigning = releaseKeystore != null &&
    releaseKeystore.exists() &&
    listOf("STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD").all { releaseSecret(it) != null }

extensions.configure<ApplicationExtension> {
    namespace = "com.navichy.module.apk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.navichy.module.apk"
        minSdk = 24
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.9"
    }

    signingConfigs {
        if (hasMochyReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseSecret("STORE_PASSWORD")
                keyAlias = releaseSecret("KEY_ALIAS")
                keyPassword = releaseSecret("KEY_PASSWORD")
            }
        }
        val userDebugKeystore = file("${System.getProperty("user.home")}/.android/debug.keystore")
        if (userDebugKeystore.isFile) {
            getByName("debug") {
                keyAlias = "androiddebugkey"
                keyPassword = "android"
                storePassword = "android"
                storeFile = userDebugKeystore
            }
        }
    }

    buildTypes {
        release {
            // Keep ModuleSide and NavidromeModule intact for Mochy ClassLoader & mochypck DEX verification.
            isMinifyEnabled = false
            if (hasMochyReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":module"))
    if (findProject(":mochy-bridge") != null) {
        implementation(project(":mochy-bridge"))
    } else {
        implementation("com.github.realidkroo.mochypck:bridge:main-SNAPSHOT")
    }
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        tasks.register<Zip>("moduleZip$name") {
            group = "build"
            description = "Packages the module APK into a .mochyymodule.zip for Mochy 8.x"
            from(variant.artifacts.get(SingleArtifact.APK)) {
                include("*.apk")
                rename { "module.apk" }
            }
            from("manifest.json", "../assets/icon.png")
            archiveFileName.set(
                if (variant.buildType == "release") "navichy.mochyymodule.zip" else "navichy-${variant.name}.mochyymodule.zip",
            )
            destinationDirectory.set(layout.buildDirectory.dir("outputs/module"))
            isPreserveFileTimestamps = false
            isReproducibleFileOrder = true
        }
    }
}
