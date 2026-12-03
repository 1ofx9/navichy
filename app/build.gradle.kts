import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension

plugins {
    id("com.android.application")
}

extensions.configure<ApplicationExtension> {
    namespace = "com.navichy.module.apk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.navichy.module.apk"
        minSdk = 24
        targetSdk = 36
        versionCode = 4
        versionName = "1.0.3"
    }

    signingConfigs {
        getByName("debug") {
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storePassword = "android"
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
        }
    }

    buildTypes {
        release {
            // Keep ModuleSide and NavidromeModule intact for mochypck DEX verification.
            isMinifyEnabled = false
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
        if (variant.buildType == "debug") {
            tasks.register<Zip>("moduleZipDebug") {
                group = "build"
                description = "Packages the debug module APK into navichy-debug.mochyymodule.zip"
                from(variant.artifacts.get(SingleArtifact.APK)) {
                    include("*.apk")
                    rename { "module.apk" }
                }
                from("manifest.json", "../assets/icon.png")
                archiveFileName.set("navichy-debug.mochyymodule.zip")
                destinationDirectory.set(layout.buildDirectory.dir("outputs/module"))
                isPreserveFileTimestamps = false
                isReproducibleFileOrder = true
            }
        }
    }
}
