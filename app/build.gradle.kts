plugins {
    id("com.android.application")
}

android {
    namespace = "dev.lcs.torautobridge"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.lcs.torautobridge"
        minSdk = 26
        targetSdk = 34
        versionCode = 8
        versionName = "1.8"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}
