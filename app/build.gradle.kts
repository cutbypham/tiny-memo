plugins {
    id("com.android.application")
}

android {
    namespace = "com.cutbypham.tinymemo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cutbypham.tinymemo"
        minSdk = 24
        targetSdk = 35
        versionCode = 10
        versionName = "0.1.9"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Sign with debug key so the release APK installs directly if no keystore is configured
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/**",
                "kotlin/**",
                "DebugProbesKt.bin"
            )
        }
    }
}

dependencies {
    // Intentionally empty: zero external dependencies for tiny size and instant startup.
}
