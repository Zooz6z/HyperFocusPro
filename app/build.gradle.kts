plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zeyad.hyperfocus"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zeyad.hyperfocus"
        minSdk = 31
        targetSdk = 35
        versionCode = 220
        versionName = "2.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
}
