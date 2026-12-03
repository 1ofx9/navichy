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
        versionCode = 3
        versionName = "1.0.2"
    }

    buildTypes {
        release {
            // Keep ModuleSide and NavidromeModule intact for mochypck DEX verification.
            isMinifyEnabled = false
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
