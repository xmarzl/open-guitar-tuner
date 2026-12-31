plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// CI passes the real version (-PappVersionCode / -PappVersionName); local builds are "dev".
val appVersionCode = (findProperty("appVersionCode") as String?)?.toInt() ?: 1
val appVersionName = (findProperty("appVersionName") as String?) ?: "1.0.0-dev"

// Release signing comes from the environment so the key never lives in the repository.
val signingKeystore: String? = System.getenv("SIGNING_KEYSTORE_FILE")
val signingPassword: String? = System.getenv("SIGNING_PASSWORD")

android {
    namespace = "io.github.xmarzl.openguitartuner"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.xmarzl.openguitartuner"
        minSdk = 28
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "UPDATE_REPO", "\"xmarzl/open-guitar-tuner\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (signingKeystore != null && signingPassword != null) {
            create("release") {
                storeFile = file(signingKeystore)
                storePassword = signingPassword
                keyAlias = "release"
                keyPassword = signingPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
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
    testImplementation("junit:junit:4.13.2")
}
