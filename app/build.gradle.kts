plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.factcheck.overlay"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.factcheck.overlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // A fixed key, so every new build installs as an update over the previous one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("factcheck.keystore")
            storePassword = "factcheck"
            keyAlias = "factcheck"
            keyPassword = "factcheck"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

// No third-party libraries: only the Android framework and the Kotlin standard library.
dependencies {
}
