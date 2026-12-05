plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fogtone.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fogtone.launcher"
        minSdk = 26
        targetSdk = 35
        versionCode = 52
        versionName = "1.52"
    }

    signingConfigs {
        // A fixed key kept in the repo, so every new build installs over the last one
        // (keeps your layout, sections and wallpapers).
        create("fogtone") {
            storeFile = file("fogtone.keystore")
            storePassword = "fogtone-app"
            keyAlias = "fogtone"
            keyPassword = "fogtone-app"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fogtone")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // On-phone person cut-out for the lock screen (works offline, nothing is uploaded).
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    implementation("androidx.webkit:webkit:1.12.1")
}
