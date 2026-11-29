import com.android.build.api.dsl.ApplicationExtension

plugins {
    id("com.android.application")
}

extensions.configure<ApplicationExtension> {
    namespace = "com.navichy.module.apk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.navichy.module.apk"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    val keystorePath = System.getenv("KEYSTORE_FILE") ?: providers.gradleProperty("KEYSTORE_FILE").orNull
    val keystorePassword = System.getenv("KEYSTORE_PASSWORD") ?: providers.gradleProperty("KEYSTORE_PASSWORD").orNull
    val keyAliasName = System.getenv("KEY_ALIAS") ?: providers.gradleProperty("KEY_ALIAS").orNull
    val keyPasswordValue = System.getenv("KEY_PASSWORD") ?: providers.gradleProperty("KEY_PASSWORD").orNull
    val hasSigning = !keystorePath.isNullOrBlank() &&
        !keystorePassword.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() &&
        !keyPasswordValue.isNullOrBlank() &&
        file(keystorePath).isFile

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            // Keep ModuleSide and NavidromeModule classes intact for Mochy's ClassLoader & mochypck
            isMinifyEnabled = false
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":module"))
    implementation("com.github.realidkroo.mochypck:bridge:main-SNAPSHOT")
}
