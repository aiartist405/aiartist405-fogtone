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
        versionCode = 16
        versionName = "1.16"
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
