plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Kunci rilis dibaca dari environment (diisi dari GitHub Secrets).
// Kalau tidak ada, build lokal memakai kunci debug.
val releaseKeystorePath: String? = System.getenv("LANCHAT_KS_PATH")

android {
    namespace = "com.example.lanchat"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.lanchat"
        minSdk = 24
        targetSdk = 34
        versionCode = 5
        versionName = "5.0"
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("LANCHAT_KS_PASS")
                keyAlias = System.getenv("LANCHAT_KEY_ALIAS")
                keyPassword = System.getenv("LANCHAT_KEY_PASS")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (releaseKeystorePath != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
}
